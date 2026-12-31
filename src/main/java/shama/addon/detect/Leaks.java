package shama.addon.detect;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import net.minecraft.block.Block;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockEventS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkData;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.GameJoinS2CPacket;
import net.minecraft.network.packet.s2c.play.LightUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRespawnS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldEventS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.chunk.light.ChunkLightingView;
import shama.addon.modules.Performance;
import shama.addon.util.Geodes.LevelUtil;
import shama.addon.modules.Performance.PerformanceBudget;
import shama.addon.util.SelfActivity;

/** Block-entity leak tracking, used by anti-anti-esp++ leak ESP: every block entity the server lets slip (chunk data, updates, block events, sounds) and hidden blocks given away by their light. */
public final class Leaks {
    private Leaks() {
    }

    public static final class BlockEntityLeakTracker {
        private static final double ON_EDGE = 0.07;
        private static final Map<BlockPos, BlockEntityLeakTracker.Entry> FOUND = new ConcurrentHashMap<>();
        private static final ConcurrentLinkedQueue<BlockPos> ADDED = new ConcurrentLinkedQueue<>();
        private static final AtomicInteger GENERATION = new AtomicInteger();
        private static final AtomicIntegerArray COUNTS = new AtomicIntegerArray(BlockEntityLeakTracker.Source.values().length);
        private static volatile boolean recordAdditions;
        /** Where a block was just broken, which the server announces separately from the block changing. */
        private static final Map<BlockPos, Long> BROKEN = new ConcurrentHashMap<>();
        private static final int BLOCK_BROKEN = 2001;

        private BlockEntityLeakTracker() {
        }

        public static Map<BlockPos, BlockEntityLeakTracker.Entry> view() {
            return FOUND;
        }

        public static boolean contains(BlockPos pos) {
            return FOUND.containsKey(pos);
        }

        public static boolean containsReal(BlockPos pos) {
            BlockEntityLeakTracker.Entry entry = FOUND.get(pos);
            return entry != null && entry.real();
        }

        /** True when the block here was broken a moment ago, by you or by somebody near, rather than hidden. */
        public static boolean brokenHere(BlockPos pos) {
            Long at = BROKEN.get(pos);
            return at != null && System.currentTimeMillis() - at < 3000L || SelfActivity.INSTANCE.brokenByMe(pos.getX(), pos.getY(), pos.getZ());
        }

        public static int count(BlockEntityLeakTracker.Source source) {
            return COUNTS.get(source.ordinal());
        }

        public static void clear() {
            FOUND.clear();
            ADDED.clear();
            BROKEN.clear();
            LIGHT_HINTS.clear();

            for (int i = 0; i < COUNTS.length(); i++) {
                COUNTS.set(i, 0);
            }

            GENERATION.incrementAndGet();
        }

        public static int generation() {
            return GENERATION.get();
        }

        public static void recordAdditions(boolean on) {
            recordAdditions = on;
            if (!on) {
                ADDED.clear();
            }
        }

        public static BlockPos pollAdded() {
            return ADDED.poll();
        }

        public static void ingest(Packet<?> packet) {
            if (packet instanceof ChunkDataS2CPacket chunkPacket) {
                ChunkData data = chunkPacket.getChunkData();

                try {
                    data.getBlockEntities(chunkPacket.getChunkX(), chunkPacket.getChunkZ()).accept((pos, type, tag) -> {
                        if (type != null) {
                            put(pos, type, tag, BlockEntityLeakTracker.Source.CHUNK);
                        }
                    });
                } catch (Throwable var9) {
                }
            } else if (packet instanceof BlockEntityUpdateS2CPacket bePacket) {
                put(bePacket.getPos(), bePacket.getBlockEntityType(), bePacket.getNbt(), BlockEntityLeakTracker.Source.DATA);
            } else if (packet instanceof BlockEventS2CPacket event) {
                if (event.getBlock() instanceof BlockEntityProvider) {
                    hint(event.getPos(), event.getBlock(), BlockEntityLeakTracker.Source.EVENT);
                }
            } else if (packet instanceof WorldEventS2CPacket eventx) {
                if (eventx.getEventId() == BLOCK_BROKEN) {
                    if (BROKEN.size() > 2000) BROKEN.clear();
                    BROKEN.put(eventx.getPos().toImmutable(), System.currentTimeMillis());
                }
                Block block = eventBlock(eventx.getEventId());
                if (block != null && !eventx.isGlobal()) {
                    hint(eventx.getPos(), block, BlockEntityLeakTracker.Source.EVENT);
                }
            } else if (packet instanceof PlaySoundS2CPacket sound) {
                Block block = soundBlock(sound.getSound());
                if (block != null) {
                    hintAt(sound.getX(), sound.getY(), sound.getZ(), block);
                }
            } else if (packet instanceof BlockUpdateS2CPacket update) {
                dropRevealedHint(update.getPos(), update.getState());
            } else if (packet instanceof GameJoinS2CPacket || packet instanceof PlayerRespawnS2CPacket) {
                clear();
            }
        }

        public static void hint(BlockPos pos, Block block, BlockEntityLeakTracker.Source source) {
            BlockPos key = pos.toImmutable();
            BlockEntityLeakTracker.Entry old = FOUND.get(key);
            if (old == null || !old.real() && old.block() == Blocks.AIR && block != Blocks.AIR) {
                FOUND.put(key, new BlockEntityLeakTracker.Entry(block, null, source));
                COUNTS.incrementAndGet(source.ordinal());
                if (recordAdditions) {
                    ADDED.add(key);
                }
            }
        }

        private static void put(BlockPos pos, BlockEntityType<?> type, NbtCompound tag, BlockEntityLeakTracker.Source source) {
            if (!Performance.optimizationsEnabled() || !containsReal(pos)) {
                BlockPos key = pos.toImmutable();
                NbtCompound data = tag != null && !tag.isEmpty() ? tag : null;
                BlockEntityLeakTracker.Entry old = FOUND.get(key);
                if (old == null || !old.real()) {
                    FOUND.put(key, new BlockEntityLeakTracker.Entry(blockFromType(type), data, source));
                    COUNTS.incrementAndGet(source.ordinal());
                    if (recordAdditions) {
                        ADDED.add(key);
                    }
                } else if (data != null && !data.equals(old.tag())) {
                    FOUND.replace(key, old, new BlockEntityLeakTracker.Entry(old.block(), data, old.source()));
                }
            }
        }

        private static void dropRevealedHint(BlockPos pos, BlockState state) {
            BlockEntityLeakTracker.Entry old = FOUND.get(pos);
            if (old != null && old.real()) {
                // broken for real, so stop showing it
                if (!(state.getBlock() instanceof BlockEntityProvider) && brokenHere(pos) && FOUND.remove(pos, old)) {
                    GENERATION.incrementAndGet();
                }
            } else if (old != null) {
                if (!state.isAir() && !state.isOf(Blocks.STONE) && !state.isOf(Blocks.DEEPSLATE) && !(state.getBlock() instanceof BlockEntityProvider)) {
                    if (FOUND.remove(pos, old)) {
                        GENERATION.incrementAndGet();
                    }
                }
            }
        }

        /** Chunk -> the light hints found in it last time, so ones that stop holding up are dropped. */
        private static final Map<Long, LongArrayList> LIGHT_HINTS = new ConcurrentHashMap<>();

        static void lightHints(long chunk, LongArrayList now) {
            LongArrayList before = now.isEmpty() ? LIGHT_HINTS.remove(chunk) : LIGHT_HINTS.put(chunk, now);
            boolean dropped = false;
            if (before != null) {
                for (int i = 0; i < before.size(); i++) {
                    if (now.contains(before.getLong(i))) continue;
                    BlockPos pos = BlockPos.fromLong(before.getLong(i));
                    BlockEntityLeakTracker.Entry old = FOUND.get(pos);
                    if (old != null && old.source() == Source.LIGHT) dropped |= FOUND.remove(pos, old);
                }
            }
            if (dropped) GENERATION.incrementAndGet();
            for (int i = 0; i < now.size(); i++) hint(BlockPos.fromLong(now.getLong(i)), Blocks.AIR, Source.LIGHT);
        }

        private static void hintAt(double x, double y, double z, Block block) {
            int bx = (int)Math.floor(x);
            int by = (int)Math.floor(y);
            int bz = (int)Math.floor(z);
            double fx = x - bx;
            double fy = y - by;
            double fz = z - bz;
            if (!(Math.abs(fy - 0.5) > 0.07)) {
                boolean seamX = fx < 0.07;
                boolean seamZ = fz < 0.07;
                if ((seamX || !(Math.abs(fx - 0.5) > 0.07)) && (seamZ || !(Math.abs(fz - 0.5) > 0.07)) && (!seamX || !seamZ)) {
                    hint(new BlockPos(bx, by, bz), block, BlockEntityLeakTracker.Source.SOUND);
                    if (seamX) {
                        hint(new BlockPos(bx - 1, by, bz), block, BlockEntityLeakTracker.Source.SOUND);
                    }

                    if (seamZ) {
                        hint(new BlockPos(bx, by, bz - 1), block, BlockEntityLeakTracker.Source.SOUND);
                    }
                }
            }
        }

        private static Block eventBlock(int type) {
            return switch (type) {
                case 1000, 1001, 1002, 2000 -> Blocks.DISPENSER;
                case 1035 -> Blocks.BREWING_STAND;
                case 1049, 1050, 2010 -> Blocks.CRAFTER;
                default -> null;
            };
        }

        private static Block soundBlock(RegistryEntry<SoundEvent> sound) {
            Identifier id = sound.comp_349().id();
            if (!id.getNamespace().equals("minecraft")) {
                return null;
            } else {
                String path = id.getPath();
                if (!path.startsWith("block.")) {
                    return null;
                } else {
                    String name = path.substring("block.".length());
                    int dot = name.indexOf(46);
                    if (dot < 0) {
                        return null;
                    } else {
                        String kind = name.substring(0, dot);

                        return switch (kind) {
                            case "chest" -> Blocks.CHEST;
                            case "ender_chest" -> Blocks.ENDER_CHEST;
                            case "barrel" -> Blocks.BARREL;
                            case "shulker_box" -> Blocks.SHULKER_BOX;
                            case "beacon" -> Blocks.BEACON;
                            case "vault" -> Blocks.VAULT;
                            case "trial_spawner" -> Blocks.TRIAL_SPAWNER;
                            case "chiseled_bookshelf" -> Blocks.CHISELED_BOOKSHELF;
                            case "copper_chest" -> (Block)Registries.BLOCK.get(Identifier.ofVanilla("copper_chest"));
                            default -> null;
                        };
                    }
                }
            }
        }

        public static Block blockFromType(BlockEntityType<?> type) {
            Identifier id = Registries.BLOCK_ENTITY_TYPE.getId(type);
            if (id == null) {
                return Blocks.AIR;
            } else {
                String path = id.getPath();

                Block mapped = switch (path) {
                    case "mob_spawner" -> Blocks.SPAWNER;
                    case "piston" -> Blocks.MOVING_PISTON;
                    case "sign" -> Blocks.OAK_SIGN;
                    case "hanging_sign" -> Blocks.OAK_HANGING_SIGN;
                    case "skull" -> Blocks.SKELETON_SKULL;
                    case "banner" -> Blocks.WHITE_BANNER;
                    case "bed" -> Blocks.RED_BED;
                    case "brushable_block" -> Blocks.SUSPICIOUS_SAND;
                    default -> null;
                };
                return mapped != null ? mapped : Registries.BLOCK.getEntry(id).map(RegistryEntry::comp_349).orElse(Blocks.AIR);
            }
        }
        public record Entry(Block block, NbtCompound tag, BlockEntityLeakTracker.Source source) {
            public boolean real() {
                return this.source == BlockEntityLeakTracker.Source.CHUNK || this.source == BlockEntityLeakTracker.Source.DATA;
            }
        }
        public static enum Source {
            CHUNK,
            DATA,
            EVENT,
            SOUND,
            LIGHT;
        }
    }

    public static final class LightLeakScanner {
        private static final int MIN_INSIDE = 2;
        private static final int DARK_GAP = 3;
        private static final long BUDGET_NANOS = 1500000L;
        private static final int NOISY_CHUNK = 512;
        private final LongLinkedOpenHashSet queue = new LongLinkedOpenHashSet();

        public void clear() {
            this.queue.clear();
        }

        public void queueLoaded(ClientWorld level, BlockPos around, int radius) {
            int px = around.getX() >> 4;
            int pz = around.getZ() >> 4;
            LongArrayList found = new LongArrayList();

            for (int ring = 0; ring <= radius; ring++) {
                for (int dx = -ring; dx <= ring; dx++) {
                    for (int dz = -ring; dz <= ring; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) == ring && LevelUtil.isLoaded(level, px + dx, pz + dz)) {
                            found.add(ChunkPos.toLong(px + dx, pz + dz));
                        }
                    }
                }
            }

            for (int i = 0; i < found.size(); i++) {
                this.queue.add(found.getLong(i));
            }
        }

        public void onPacketApplied(Packet<?> packet) {
            if (packet instanceof ChunkDataS2CPacket chunk) {
                this.queue.add(ChunkPos.toLong(chunk.getChunkX(), chunk.getChunkZ()));
            } else if (packet instanceof LightUpdateS2CPacket light) {
                this.queue.add(ChunkPos.toLong(light.getChunkX(), light.getChunkZ()));
            }
        }

        public void tick(ClientWorld level) {
            if (!this.queue.isEmpty()) {
                boolean optimized = Performance.optimizationsEnabled();
                long started = System.nanoTime();
                long deadline = optimized ? PerformanceBudget.acquire(1500000L) : started + 1500000L;

                while (!this.queue.isEmpty() && System.nanoTime() < deadline) {
                    long key = this.queue.removeFirstLong();
                    scan(level, ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key));
                }

                if (optimized) {
                    PerformanceBudget.record(started);
                }
            }
        }

        private static void scan(ClientWorld level, int chunkX, int chunkZ) {
            WorldChunk chunk = level.getChunkManager().getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
            if (chunk != null) {
                ChunkSection[] sections = chunk.getSectionArray();
                ChunkLightingView light = level.getLightingProvider().get(LightType.BLOCK);
                LongArrayList found = new LongArrayList();

                for (int i = 0; i < sections.length; i++) {
                    ChunkSection section = sections[i];
                    if (!section.isEmpty()) {
                        int sectionY = chunk.sectionIndexToCoord(i);
                        ChunkNibbleArray data = light.getLightSection(ChunkSectionPos.from(chunkX, sectionY, chunkZ));
                        if (data != null && !data.isUninitialized() && anyLight(data)) {
                            scanSection(level, section, data, chunkX << 4, sectionY << 4, chunkZ << 4, found);
                            if (found.size() > 512) {
                                return;
                            }
                        }
                    }
                }

                BlockEntityLeakTracker.lightHints(ChunkPos.toLong(chunkX, chunkZ), found);
            }
        }

        private static void scanSection(ClientWorld level, ChunkSection section, ChunkNibbleArray data, int baseX, int baseY, int baseZ, LongArrayList found) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        int inside = data.get(x, y, z);
                        if (state.getOpacity() >= 15) {
                            // light fades with every block, so the brightest spot is the hidden light itself;
                            // the lit rock around it is only what it shines on
                            if (inside >= 2 && inside > state.getLuminance()) {
                                BlockPos pos = new BlockPos(baseX + x, baseY + y, baseZ + z);
                                if (brightest(level, pos, inside)) found.add(pos.asLong());
                            }
                        } else if (state.isAir() && inside <= 12 && brightestAir(section, data, x, y, z) - inside >= DARK_GAP) {
                            BlockPos pos = new BlockPos(baseX + x, baseY + y, baseZ + z);
                            if (!nextToGeode(level, pos)) {
                                found.add(pos.asLong());
                            }
                        }
                    }
                }
            }
        }

        private static boolean brightest(ClientWorld level, BlockPos pos, int inside) {
            for (Direction d : Direction.values()) {
                if (level.getLightLevel(LightType.BLOCK, pos.offset(d)) >= inside) return false;
            }
            return true;
        }

        /** The brightest open neighbour. Two touching air blocks never differ by more than one; slabs, stairs and the like do. */
        private static int brightestAir(ChunkSection section, ChunkNibbleArray data, int x, int y, int z) {
            int best = 0;
            for (Direction d : Direction.values()) {
                int nx = x + d.getOffsetX(), ny = y + d.getOffsetY(), nz = z + d.getOffsetZ();
                if (((nx | ny | nz) & ~15) == 0 && section.getBlockState(nx, ny, nz).isAir()) best = Math.max(best, data.get(nx, ny, nz));
            }
            return best;
        }

        private static boolean anyLight(ChunkNibbleArray data) {
            byte[] raw = data.asByteArray();

            for (byte value : raw) {
                if (value != 0) {
                    return true;
                }
            }

            return false;
        }

        private static boolean nextToGeode(ClientWorld level, BlockPos pos) {
            for (BlockPos next : new BlockPos[]{pos.up(), pos.down(), pos.north(), pos.south(), pos.east(), pos.west()}) {
                BlockState state = level.getBlockState(next);
                if (state.isOf(Blocks.BUDDING_AMETHYST) || state.isOf(Blocks.AMETHYST_BLOCK)) {
                    return true;
                }
            }

            return false;
        }
    }

    /** Feeds every received packet to the leak tracker, all the time, so leaks from before the module was turned on are known too. */
    public static final class Capture {
        public static final Capture INSTANCE = new Capture();

        private Capture() {
        }

        @meteordevelopment.orbit.EventHandler
        private void onReceive(meteordevelopment.meteorclient.events.packets.PacketEvent.Receive event) {
            BlockEntityLeakTracker.ingest(event.packet);
        }
    }
}
