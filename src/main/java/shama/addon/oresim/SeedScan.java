package shama.addon.oresim;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2ByteMap;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.shorts.ShortArrayList;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Function;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.DynamicRegistryManager.ImmutableImpl;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryBuilder;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper.WrapperLookup;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.structure.processor.StructureProcessorLists;
import net.minecraft.structure.rule.RuleTest;
import net.minecraft.util.collection.IndexedIterable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.CheckedRandom;
import net.minecraft.util.math.random.ChunkRandom;
import net.minecraft.util.math.random.RandomSeed;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap.Type;
import net.minecraft.world.WorldAccess;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.BuiltinBiomes;
import net.minecraft.world.biome.GenerationSettings;
import net.minecraft.world.biome.source.BiomeAccess;
import net.minecraft.world.biome.source.BiomeCoords;
import net.minecraft.world.biome.source.MultiNoiseBiomeSource;
import net.minecraft.world.biome.source.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.biome.source.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.PaletteProvider;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.PalettesFactory;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.gen.GenerationStep.Feature;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.HeightContext;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.carver.CarverContext;
import net.minecraft.world.gen.carver.CarvingMask;
import net.minecraft.world.gen.carver.ConfiguredCarver;
import net.minecraft.world.gen.carver.ConfiguredCarvers;
import net.minecraft.world.gen.chunk.AquiferSampler;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.densityfunction.DensityFunctions;
import net.minecraft.world.gen.feature.ConfiguredFeature;
import net.minecraft.world.gen.feature.ConfiguredFeatures;
import net.minecraft.world.gen.feature.OreFeatureConfig.Target;
import net.minecraft.world.gen.feature.OreFeatureConfig;
import net.minecraft.world.gen.feature.PlacedFeature;
import net.minecraft.world.gen.feature.PlacedFeatures;
import net.minecraft.world.gen.feature.util.PlacedFeatureIndexer.IndexedFeatures;
import net.minecraft.world.gen.feature.util.PlacedFeatureIndexer;
import net.minecraft.world.gen.noise.BuiltinNoiseParameters;
import net.minecraft.world.gen.noise.NoiseConfig;
import net.minecraft.world.gen.placementmodifier.PlacementModifier;

/** The old client's seed scanner, used by chunk-finder++ chunk scanner: it rebuilds the terrain, ores and decorations a chunk should have from the world seed, so blocks that differ from it stand out as player-made. */
public final class SeedScan {
    private SeedScan() {
    }

    public static final class AdvancedScanner implements AutoCloseable {
        public static final int MAX_RADIUS = 8;
        public static final int WORLD_LIMIT = 250000;
        private static final int SETTLE_TICKS = 20;
        private static final int SEED_CHECK_AFTER = 40;
        private static final double SEED_CHECK_FAIL = 0.5;
        private static final int HIDDEN_AFTER = 10;
        private static final int GROUND_CHECK_AFTER = 20;
        private final long seed;
        private final Thread worker;
        private volatile boolean closed;
        private volatile boolean stopped;
        private final ConcurrentLinkedQueue<Object> inbox = new ConcurrentLinkedQueue<>();
        private final ConcurrentLinkedQueue<Object> outbox = new ConcurrentLinkedQueue<>();
        private final Long2ObjectOpenHashMap<List<BlobJudge.Cluster>> clusters = new Long2ObjectOpenHashMap();
        private final Long2ObjectOpenHashMap<AdvancedScanner.ChunkResult> results = new Long2ObjectOpenHashMap();
        private final LongOpenHashSet shownSent = new LongOpenHashSet();
        private final LongArrayFIFOQueue toJudge = new LongArrayFIFOQueue();
        private final LongOpenHashSet judgeQueued = new LongOpenHashSet();
        private final Long2LongOpenHashMap settling = new Long2LongOpenHashMap();
        private final LongOpenHashSet counted = new LongOpenHashSet();
        private final List<String> notices = new ArrayList<>();
        private LongOpenHashSet area = new LongOpenHashSet();
        private int areaX = Integer.MIN_VALUE;
        private int areaZ = Integer.MIN_VALUE;
        private int areaRadius = -1;
        private boolean areaStale;
        private long ticks;
        private int trusted;
        private int mispredicted;
        private int hidden;
        private boolean hashChecked;
        private boolean seedWarned;
        private boolean hiddenWarned;
        private boolean distrusted;
        private boolean wrongHeight;
        private boolean released;

        private AdvancedScanner(long seed) {
            this.seed = seed;
            this.worker = new Thread(this::work, "Shama Advanced Scanner");
            this.worker.setDaemon(true);
            this.worker.setPriority(2);
            this.worker.start();
        }

        public static AdvancedScanner start(long seed) {
            return new AdvancedScanner(seed);
        }

        public long seed() {
            return this.seed;
        }

        @Override
        public void close() {
            this.closed = true;
            LockSupport.unpark(this.worker);
        }

        public static boolean matchesHashedSeed(long seed, long hashedSeed) {
            return BiomeAccess.hashSeed(seed) == hashedSeed;
        }

        public static OptionalLong hashedSeed(ClientWorld level) {
            try {
                Field found = null;

                for (Field field : BiomeAccess.class.getDeclaredFields()) {
                    if (field.getType() == long.class && !Modifier.isStatic(field.getModifiers())) {
                        if (found != null) {
                            return OptionalLong.empty();
                        }

                        found = field;
                    }
                }

                if (found == null) {
                    return OptionalLong.empty();
                } else {
                    found.setAccessible(true);
                    return OptionalLong.of(found.getLong(level.getBiomeAccess()));
                }
            } catch (RuntimeException | ReflectiveOperationException var6) {
                return OptionalLong.empty();
            }
        }

        public List<String> drainNotices() {
            List<String> out = new ArrayList<>(this.notices);
            this.notices.clear();
            return out;
        }

        public List<AdvancedScanner.ChunkResult> tick(ClientWorld level, long deadline) {
            this.ticks++;

            Object message;
            while ((message = this.outbox.poll()) != null) {
                if (message instanceof PredictionArea.ChunkClusters found) {
                    if (found.clusters() == null) {
                        this.clusters.remove(found.chunk());
                    } else {
                        this.clusters.put(found.chunk(), found.clusters());
                        this.queueJudge(found.chunk());
                    }
                } else if (message instanceof String notice) {
                    this.notices.add(notice);
                }
            }

            if (this.stopped) {
                this.release();
                return List.of();
            } else if (level.getBottomY() == -64 && level.getHeight() == 384) {
                if (!this.hashChecked) {
                    this.hashChecked = true;
                    OptionalLong hashed = hashedSeed(level);
                    if (hashed.isPresent() && !matchesHashedSeed(this.seed, hashed.getAsLong())) {
                        this.notices.add("Seed " + this.seed + " does not match this server. Check the seed.");
                    }
                }

                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc.player != null) {
                    this.updateArea(level, mc.player.getChunkPos(), Math.min(mc.options.getViewDistance().getValue(), 8));
                }

                this.copyArrived(level, deadline);
                List<AdvancedScanner.ChunkResult> judged = new ArrayList<>();
                BlobJudge.Client client = clientView(level);
                int rounds = this.toJudge.size();

                while (rounds-- > 0 && !this.toJudge.isEmpty() && System.nanoTime() < deadline) {
                    long key = this.toJudge.dequeueLong();
                    this.judgeQueued.remove(key);
                    if (this.settling.containsKey(key)) {
                        if (this.settling.get(key) > this.ticks) {
                            this.queueJudge(key);
                            continue;
                        }

                        this.settling.remove(key);
                    }

                    List<BlobJudge.Cluster> foundx = (List<BlobJudge.Cluster>)this.clusters.get(key);
                    if (foundx != null && this.area.contains(key)) {
                        AdvancedScanner.ChunkResult result = this.judge(key, foundx, client);
                        if (result != null) {
                            this.results.put(key, result);
                            judged.add(result);
                        }
                    }
                }

                return judged;
            } else {
                if (!this.wrongHeight) {
                    this.wrongHeight = true;
                    this.notices.add("Advanced Scanner only works with vanilla world height.");
                }

                return List.of();
            }
        }

        private AdvancedScanner.ChunkResult judge(long key, List<BlobJudge.Cluster> found, BlobJudge.Client client) {
            List<BlobJudge.Verdict> verdicts = new ArrayList<>(found.size());

            for (BlobJudge.Cluster cluster : found) {
                BlobJudge.Verdict verdict = BlobJudge.judge(cluster, client, 1);
                verdicts.add(verdict);
                this.count(verdict);
            }

            return this.distrusted
                ? new AdvancedScanner.ChunkResult(key, 0, new long[0], List.of())
                : decide(key, (AdvancedScanner.ChunkResult)this.results.get(key), verdicts);
        }

        public static AdvancedScanner.ChunkResult decide(long chunk, AdvancedScanner.ChunkResult before, List<BlobJudge.Verdict> now) {
            Map<Long, BlobJudge.Verdict> last = new HashMap<>();
            if (before != null) {
                for (BlobJudge.Verdict verdict : before.verdicts()) {
                    if (verdict.status() != BlobJudge.Status.INCOMPLETE) {
                        last.put(clusterKey(verdict.owner(), verdict.kind()), verdict);
                    }
                }
            }

            boolean undecided = false;
            List<BlobJudge.Verdict> verdicts = new ArrayList<>(now.size());
            LongArrayList blocks = new LongArrayList();
            LongArrayList anchors = new LongArrayList();

            for (BlobJudge.Verdict verdictx : now) {
                if (verdictx.status() == BlobJudge.Status.INCOMPLETE) {
                    BlobJudge.Verdict earlier = last.get(clusterKey(verdictx.owner(), verdictx.kind()));
                    if (earlier != null) {
                        verdictx = earlier;
                    } else {
                        undecided = true;
                    }
                }

                verdicts.add(verdictx);
                if (verdictx.alert()) {
                    anchors.add(verdictx.changes()[0]);
                    blocks.addElements(blocks.size(), verdictx.changes());
                }
            }

            if (undecided && anchors.isEmpty()) {
                return null;
            } else {
                long[] sorted = blocks.toLongArray();
                Arrays.sort(sorted);
                int n = 0;

                for (long pos : sorted) {
                    if (n == 0 || sorted[n - 1] != pos) {
                        sorted[n++] = pos;
                    }
                }

                return new AdvancedScanner.ChunkResult(chunk, n, anchors.toLongArray(), List.copyOf(verdicts));
            }
        }

        public static void dropOutside(Long2ObjectOpenHashMap<AdvancedScanner.ChunkResult> results, LongOpenHashSet area) {
            ObjectIterator<Long2ObjectMap.Entry<AdvancedScanner.ChunkResult>> it = results.long2ObjectEntrySet().fastIterator();

            while (it.hasNext()) {
                Long2ObjectMap.Entry<AdvancedScanner.ChunkResult> entry = (Long2ObjectMap.Entry<AdvancedScanner.ChunkResult>)it.next();
                if (!area.contains(entry.getLongKey()) && !((AdvancedScanner.ChunkResult)entry.getValue()).flagged()) {
                    it.remove();
                }
            }
        }

        private static long clusterKey(long owner, byte kind) {
            return owner * 31L + kind;
        }

        public void blockChanged(BlockPos pos) {
            if (!this.stopped) {
                if (pos.getY() >= -17 && pos.getY() <= 64) {
                    int cx = pos.getX() >> 4;
                    int cz = pos.getZ() >> 4;

                    for (int dx = -2; dx <= 2; dx++) {
                        for (int dz = -2; dz <= 2; dz++) {
                            long key = ChunkPos.toLong(cx + dx, cz + dz);
                            if (this.clusters.containsKey(key)) {
                                this.settling.put(key, this.ticks + 20L);
                                this.queueJudge(key);
                            }
                        }
                    }
                }
            }
        }

        public void chunkArrived(int chunkX, int chunkZ) {
            if (!this.stopped) {
                this.areaStale = true;

                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        this.queueJudge(ChunkPos.toLong(chunkX + dx, chunkZ + dz));
                    }
                }
            }
        }

        public static boolean insideWorldLimit(int chunkX, int chunkZ) {
            int chunks = 15625;
            return chunkX >= -chunks && chunkX < chunks && chunkZ >= -chunks && chunkZ < chunks;
        }

        private void queueJudge(long key) {
            if (this.judgeQueued.add(key)) {
                this.toJudge.enqueue(key);
            }
        }

        private void updateArea(ClientWorld level, ChunkPos center, int radius) {
            boolean moved = center.x != this.areaX || center.z != this.areaZ || radius != this.areaRadius;
            if (moved || this.areaStale && this.ticks % 20L == 0L) {
                this.areaStale = false;
                this.areaX = center.x;
                this.areaZ = center.z;
                this.areaRadius = radius;
                LongOpenHashSet chunks = new LongOpenHashSet();

                for (int x = center.x - radius; x <= center.x + radius; x++) {
                    for (int z = center.z - radius; z <= center.z + radius; z++) {
                        if (insideWorldLimit(x, z) && level.getChunkManager().getWorldChunk(x, z) != null) {
                            chunks.add(ChunkPos.toLong(x, z));
                        }
                    }
                }

                this.area = chunks;
                this.clusters.keySet().retainAll(chunks);
                dropOutside(this.results, chunks);
                int reach = radius + 1 + 1 + 1;
                this.shownSent.removeIf(key -> Math.max(Math.abs(ChunkPos.getPackedX(key) - center.x), Math.abs(ChunkPos.getPackedZ(key) - center.z)) > reach);
                this.send(new AdvancedScanner.Want(chunks, center.x, center.z));
            }
        }

        private void copyArrived(ClientWorld level, long deadline) {
            if (this.areaRadius >= 0) {
                int reach = this.areaRadius + 1 + 1 + 1;

                for (int ring = 0; ring <= reach; ring++) {
                    if (System.nanoTime() >= deadline) {
                        return;
                    }

                    for (int x = this.areaX - ring; x <= this.areaX + ring; x++) {
                        for (int z = this.areaZ - ring; z <= this.areaZ + ring; z++) {
                            if (Math.max(Math.abs(x - this.areaX), Math.abs(z - this.areaZ)) == ring) {
                                long key = ChunkPos.toLong(x, z);
                                if (!this.shownSent.contains(key)) {
                                    WorldChunk chunk = level.getChunkManager().getWorldChunk(x, z);
                                    if (chunk != null) {
                                        ChunkSection[] sections = chunk.getSectionArray();
                                        PalettedContainer<BlockState>[] copies = new PalettedContainer[sections.length];

                                        for (int i = 0; i < sections.length; i++) {
                                            if (sections[i] != null && !sections[i].isEmpty()) {
                                                copies[i] = sections[i].getBlockStateContainer().copy();
                                            }
                                        }

                                        this.shownSent.add(key);
                                        this.send(new AdvancedScanner.Copied(x, z, copies));
                                        if (System.nanoTime() >= deadline) {
                                            return;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        private static BlobJudge.Client clientView(ClientWorld level) {
            return new BlobJudge.Client() {
                private int lastX = Integer.MIN_VALUE;
                private int lastZ = Integer.MIN_VALUE;
                private WorldChunk last;

                @Override
                public BlockState state(int x, int y, int z) {
                    int cx = x >> 4;
                    int cz = z >> 4;
                    if (cx != this.lastX || cz != this.lastZ) {
                        this.lastX = cx;
                        this.lastZ = cz;
                        this.last = level.getChunkManager().getWorldChunk(cx, cz);
                    }

                    if (this.last == null) {
                        return null;
                    } else {
                        int index = this.last.getSectionIndex(y);
                        return index >= 0 && index < this.last.countVerticalSections()
                            ? this.last.getSection(index).getBlockState(x & 15, y & 15, z & 15)
                            : Blocks.VOID_AIR.getDefaultState();
                    }
                }
            };
        }

        private void count(BlobJudge.Verdict verdict) {
            switch (verdict.status()) {
                case CLEAN:
                case ALERT:
                case MISPREDICTED:
                case HIDDEN:
                    if (!this.counted.add(clusterKey(verdict.owner(), verdict.kind()))) {
                        return;
                    }

                    switch (verdict.status()) {
                        case CLEAN:
                        case ALERT:
                            this.trusted++;
                            break;
                        case MISPREDICTED:
                            this.mispredicted++;
                            break;
                        default:
                            this.hidden++;
                    }

                    int seen = this.trusted + this.mispredicted;
                    if (!this.seedWarned && seen >= 40 && this.mispredicted > 0.5 * seen) {
                        this.seedWarned = true;
                        this.distrusted = true;
                        this.notices.add("Ores do not match seed " + this.seed + ". Advanced alerts are off until you change the seed.");
                    }

                    if (!this.hiddenWarned && this.hidden >= 10 && this.hidden > seen) {
                        this.hiddenWarned = true;
                        this.notices.add("This server hides ores with anti-xray. Advanced Scanner can't check them.");
                    }

                    return;
            }
        }

        private void send(Object message) {
            if (!this.stopped && !this.closed) {
                this.inbox.add(message);
                LockSupport.unpark(this.worker);
            }
        }

        private void release() {
            this.inbox.clear();
            if (!this.released) {
                this.released = true;
                this.clusters.clear();
                this.toJudge.clear();
                this.judgeQueued.clear();
                this.settling.clear();
                this.shownSent.clear();
                this.area = new LongOpenHashSet();
            }
        }

        private void work() {
            SeedWorldgen world = null;
            Throwable failure = null;

            try {
                world = SeedWorldgen.create(this.seed);
                this.predict(world);
            } catch (Throwable var9) {
                failure = var9;
            } finally {
                this.stopped = true;
                this.inbox.clear();
            }

            if (failure != null) {
                try {
                    this.outbox.add((world == null ? "Advanced Scanner can't work out this world: " : "Advanced Scanner stopped: ") + failure);
                } catch (Throwable var8) {
                }
            }
        }

        private void predict(SeedWorldgen world) {
            PredictionArea prediction = new PredictionArea(world);
            boolean groundChecked = false;

            while (!this.closed) {
                Object message;
                while ((message = this.inbox.poll()) != null) {
                    if (message instanceof AdvancedScanner.Want want) {
                        prediction.want(want.chunks(), want.x(), want.z());
                    } else if (message instanceof AdvancedScanner.Copied copied) {
                        prediction.offer(ShownChunk.of(copied.x(), copied.z(), copied.sections()));
                    }
                }

                if (prediction.idle()) {
                    LockSupport.parkNanos(50000000L);
                } else {
                    PredictionArea.ChunkClusters found = prediction.step();
                    if (found != null) {
                        this.outbox.add(found);
                    }

                    if (!groundChecked && prediction.compared() >= 20) {
                        groundChecked = true;
                        if (prediction.mismatched() * 2 > prediction.compared()) {
                            this.outbox.add("The terrain here does not match seed " + this.seed + ". Check the seed.");
                        }
                    }
                }
            }
        }
        public record ChunkResult(long chunk, int blocks, long[] anchors, List<BlobJudge.Verdict> verdicts) {
            public boolean flagged() {
                return this.anchors.length > 0;
            }
        }
        private record Copied(int x, int z, PalettedContainer<BlockState>[] sections) {
        }
        private record Want(LongOpenHashSet chunks, int x, int z) {
        }
    }

    public static final class BlobJudge {
        public static final int JUDGED_MIN_Y = 0;
        public static final int JUDGED_MAX_Y = 30;
        public static final double MIN_MATCH = 0.6;
        public static final int MIN_JUDGED = 8;
        public static final int MAX_FILLED = 3;
        public static final int MAX_CLUSTER = 20000;
        public static final int SHELL_MODEL_CAVE = 16;
        public static final int SHELL_JUDGED = 32;
        public static final int SHELL_STONE = 64;
        private static final Set<Block> NATURAL = set(
            Blocks.CALCITE,
            Blocks.SMOOTH_BASALT,
            Blocks.AMETHYST_BLOCK,
            Blocks.BUDDING_AMETHYST,
            Blocks.DRIPSTONE_BLOCK,
            Blocks.POINTED_DRIPSTONE,
            Blocks.MOSS_BLOCK,
            Blocks.MOSS_CARPET,
            Blocks.ROOTED_DIRT,
            Blocks.CLAY,
            Blocks.SCULK,
            Blocks.SCULK_VEIN,
            Blocks.SCULK_CATALYST,
            Blocks.SCULK_SENSOR,
            Blocks.SCULK_SHRIEKER,
            Blocks.MAGMA_BLOCK,
            Blocks.NETHERRACK,
            Blocks.CRYING_OBSIDIAN
        );
        private static final Set<Block> FAKES = set(
            Blocks.COAL_ORE,
            Blocks.DEEPSLATE_COAL_ORE,
            Blocks.IRON_ORE,
            Blocks.DEEPSLATE_IRON_ORE,
            Blocks.COPPER_ORE,
            Blocks.DEEPSLATE_COPPER_ORE,
            Blocks.GOLD_ORE,
            Blocks.DEEPSLATE_GOLD_ORE,
            Blocks.REDSTONE_ORE,
            Blocks.DEEPSLATE_REDSTONE_ORE,
            Blocks.LAPIS_ORE,
            Blocks.DEEPSLATE_LAPIS_ORE,
            Blocks.DIAMOND_ORE,
            Blocks.DEEPSLATE_DIAMOND_ORE,
            Blocks.EMERALD_ORE,
            Blocks.DEEPSLATE_EMERALD_ORE,
            Blocks.RAW_IRON_BLOCK,
            Blocks.RAW_COPPER_BLOCK,
            Blocks.INFESTED_STONE,
            Blocks.INFESTED_DEEPSLATE,
            Blocks.MOSSY_COBBLESTONE,
            Blocks.OBSIDIAN,
            Blocks.CHEST,
            Blocks.ENDER_CHEST
        );
        private static final Map<Block, Boolean> STRUCTURE = new ConcurrentHashMap<>();

        private BlobJudge() {
        }

        public static List<BlobJudge.Cluster> clusters(int chunkX, int chunkZ, BlobJudge.Vanilla vanilla) {
            List<BlobJudge.Cluster> clusters = new ArrayList<>();
            VanillaBand band = vanilla.band(chunkX, chunkZ);
            if (band == null) {
                return clusters;
            } else {
                BlobJudge.Bands bands = new BlobJudge.Bands(vanilla);

                for (byte kind : new byte[]{4, 5, 6, 8}) {
                    int bit = VBlock.familyBit(kind);
                    LongOpenHashSet seen = new LongOpenHashSet();

                    for (int y = 0; y <= 30; y++) {
                        for (int z = chunkZ << 4; z < (chunkZ << 4) + 16; z++) {
                            for (int x = chunkX << 4; x < (chunkX << 4) + 16; x++) {
                                if ((band.families(x, y, z) & bit) != 0) {
                                    long start = BlockPos.asLong(x, y, z);
                                    if (!seen.contains(start)) {
                                        BlobJudge.Cluster cluster = cluster(start, kind, bands, seen);
                                        if (BlockPos.unpackLongX(cluster.owner()) >> 4 == chunkX && BlockPos.unpackLongZ(cluster.owner()) >> 4 == chunkZ) {
                                            clusters.add(cluster);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                return clusters;
            }
        }

        private static BlobJudge.Cluster cluster(long start, byte kind, BlobJudge.Bands vanilla, LongOpenHashSet seen) {
            int bit = VBlock.familyBit(kind);
            LongArrayList cells = new LongArrayList();
            LongOpenHashSet in = new LongOpenHashSet();
            LongArrayFIFOQueue open = new LongArrayFIFOQueue();
            open.enqueue(start);
            in.add(start);
            boolean incomplete = false;
            boolean outOfBand = false;
            boolean judgedLayers = false;
            long owner = start;

            while (!open.isEmpty()) {
                long pos = open.dequeueLong();
                cells.add(pos);
                int cy = BlockPos.unpackLongY(pos);
                if (cy >= 0 && cy <= 30) {
                    if (!judgedLayers || before(pos, owner)) {
                        owner = pos;
                    }

                    judgedLayers = true;
                }

                if (cells.size() > 20000) {
                    outOfBand = true;
                    break;
                }

                int px = BlockPos.unpackLongX(pos);
                int py = BlockPos.unpackLongY(pos);
                int pz = BlockPos.unpackLongZ(pos);

                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            if (dx != 0 || dy != 0 || dz != 0) {
                                int x = px + dx;
                                int y = py + dy;
                                int z = pz + dz;
                                long next = BlockPos.asLong(x, y, z);
                                if (!in.contains(next)) {
                                    if (!VanillaBand.inBand(y)) {
                                        outOfBand = true;
                                    } else {
                                        VanillaBand band = vanilla.at(x, z);
                                        if (band == null) {
                                            incomplete = true;
                                        } else if ((band.families(x, y, z) & bit) != 0) {
                                            in.add(next);
                                            open.enqueue(next);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            seen.addAll(in);
            long[] none = new long[0];
            if (outOfBand) {
                return new BlobJudge.Cluster(kind, owner, BlobJudge.Status.OUT_OF_BAND, none, none, none, new byte[0]);
            } else if (incomplete) {
                return new BlobJudge.Cluster(kind, owner, BlobJudge.Status.INCOMPLETE, none, none, none, new byte[0]);
            } else {
                LongArrayList judged = new LongArrayList();
                LongOpenHashSet shell = new LongOpenHashSet();

                for (int i = 0; i < cells.size(); i++) {
                    long posx = cells.getLong(i);
                    int px = BlockPos.unpackLongX(posx);
                    int py = BlockPos.unpackLongY(posx);
                    int pz = BlockPos.unpackLongZ(posx);
                    if (py >= 0 && py <= 30 && vanilla.at(px, pz).certain(px, py, pz) == kind) {
                        judged.add(posx);
                    }

                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dy = -1; dy <= 1; dy++) {
                            for (int dzx = -1; dzx <= 1; dzx++) {
                                long next = BlockPos.asLong(px + dx, py + dy, pz + dzx);
                                if (!in.contains(next)) {
                                    shell.add(next);
                                }
                            }
                        }
                    }
                }

                long[] shellCells = shell.toLongArray();
                ByteArrayList flags = new ByteArrayList(shellCells.length);

                for (long posx : shellCells) {
                    int x = BlockPos.unpackLongX(posx);
                    int y = BlockPos.unpackLongY(posx);
                    int z = BlockPos.unpackLongZ(posx);
                    int flag = 0;
                    VanillaBand band = vanilla.at(x, z);
                    if (band != null && VanillaBand.inBand(y)) {
                        flag = band.families(x, y, z);
                        byte certain = band.certain(x, y, z);
                        if (VBlock.isOpen(certain)) {
                            flag |= 16;
                        }

                        if (certain == 3) {
                            flag |= 64;
                        }

                        if (y >= 0 && y <= 30) {
                            flag |= 32;
                        }
                    }

                    flags.add((byte)flag);
                }

                return new BlobJudge.Cluster(kind, owner, null, cells.toLongArray(), judged.toLongArray(), shellCells, flags.toByteArray());
            }
        }

        public static BlobJudge.Verdict judge(BlobJudge.Cluster cluster, BlobJudge.Client client, int minChanges) {
            byte kind = cluster.kind();
            long owner = cluster.owner();
            if (cluster.unfinished() != null) {
                return verdict(cluster.unfinished(), kind, owner);
            } else {
                boolean structure = false;

                for (long pos : cluster.cells()) {
                    BlockState state = client.state(BlockPos.unpackLongX(pos), BlockPos.unpackLongY(pos), BlockPos.unpackLongZ(pos));
                    if (state == null) {
                        return verdict(BlobJudge.Status.INCOMPLETE, kind, owner);
                    }

                    if (open(state)) {
                        return verdict(BlobJudge.Status.OPEN, kind, owner);
                    }

                    structure |= isStructure(state.getBlock());
                }

                long[] shell = cluster.shell();
                byte[] flags = cluster.shellFlags();
                int filled = 0;

                for (int i = 0; i < shell.length; i++) {
                    BlockState statex = client.state(BlockPos.unpackLongX(shell[i]), BlockPos.unpackLongY(shell[i]), BlockPos.unpackLongZ(shell[i]));
                    if (statex == null) {
                        return verdict(BlobJudge.Status.INCOMPLETE, kind, owner);
                    }

                    if (open(statex)) {
                        return verdict(BlobJudge.Status.OPEN, kind, owner);
                    }

                    structure |= isStructure(statex.getBlock());
                    if ((flags[i] & 16) != 0) {
                        filled++;
                    }
                }

                if (structure) {
                    return verdict(BlobJudge.Status.STRUCTURE, kind, owner);
                } else if (filled > 3) {
                    return verdict(BlobJudge.Status.TERRAIN, kind, owner);
                } else {
                    Block block = VBlock.familyBlock(kind);
                    int judged = 0;
                    int matches = 0;
                    int fakes = 0;
                    LongArrayList inside = new LongArrayList();
                    LongArrayList outside = new LongArrayList();

                    for (long pos : cluster.judged()) {
                        Block shown = client.state(BlockPos.unpackLongX(pos), BlockPos.unpackLongY(pos), BlockPos.unpackLongZ(pos)).getBlock();
                        if (shown == block) {
                            judged++;
                            matches++;
                        } else if (FAKES.contains(shown)) {
                            fakes++;
                        } else if (!NATURAL.contains(shown)) {
                            judged++;
                            inside.add(pos);
                        }
                    }

                    for (int i = 0; i < shell.length; i++) {
                        if ((flags[i] & 32) != 0 && (flags[i] & 16) == 0) {
                            int x = BlockPos.unpackLongX(shell[i]);
                            int y = BlockPos.unpackLongY(shell[i]);
                            int z = BlockPos.unpackLongZ(shell[i]);
                            BlockState statexx = client.state(x, y, z);
                            byte shown = VBlock.of(statexx);
                            int shownBit = VBlock.familyBit(shown);
                            if (shownBit != 0) {
                                if ((flags[i] & shownBit) == 0 && (shown != 8 || !nearOpen(client, x, y, z))) {
                                    outside.add(shell[i]);
                                }
                            } else if ((flags[i] & 64) != 0
                                && shown != 3
                                && !FAKES.contains(statexx.getBlock())
                                && !NATURAL.contains(statexx.getBlock())
                                && !nearOpen(client, x, y, z)) {
                                outside.add(shell[i]);
                            }
                        }
                    }

                    if (judged + fakes > 0 && fakes * 10 > (judged + fakes) * 3) {
                        return verdict(BlobJudge.Status.HIDDEN, kind, owner);
                    } else if (judged < 8) {
                        return verdict(BlobJudge.Status.TOO_FEW, kind, owner);
                    } else if (matches < 0.6 * judged) {
                        return verdict(BlobJudge.Status.MISPREDICTED, kind, owner);
                    } else {
                        long[] changes = new long[inside.size() + outside.size()];

                        for (int ix = 0; ix < inside.size(); ix++) {
                            changes[ix] = inside.getLong(ix);
                        }

                        for (int ix = 0; ix < outside.size(); ix++) {
                            changes[inside.size() + ix] = outside.getLong(ix);
                        }

                        BlobJudge.Status status = changes.length >= Math.max(1, minChanges) ? BlobJudge.Status.ALERT : BlobJudge.Status.CLEAN;
                        return new BlobJudge.Verdict(status, kind, owner, changes);
                    }
                }
            }
        }

        private static BlobJudge.Verdict verdict(BlobJudge.Status status, byte kind, long owner) {
            return new BlobJudge.Verdict(status, kind, owner, new long[0]);
        }

        public static boolean open(BlockState state) {
            return state.isAir() || !state.getFluidState().isEmpty();
        }

        private static boolean nearOpen(BlobJudge.Client client, int x, int y, int z) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockState state = client.state(x + dx, y + dy, z + dz);
                        if (state == null || open(state)) {
                            return true;
                        }
                    }
                }
            }

            return false;
        }

        private static boolean before(long a, long b) {
            if (BlockPos.unpackLongY(a) != BlockPos.unpackLongY(b)) {
                return BlockPos.unpackLongY(a) < BlockPos.unpackLongY(b);
            } else {
                return BlockPos.unpackLongZ(a) != BlockPos.unpackLongZ(b)
                    ? BlockPos.unpackLongZ(a) < BlockPos.unpackLongZ(b)
                    : BlockPos.unpackLongX(a) < BlockPos.unpackLongX(b);
            }
        }

        public static boolean isStructure(Block block) {
            Boolean known = STRUCTURE.get(block);
            return known != null ? known : STRUCTURE.computeIfAbsent(block, BlobJudge::structureBlock);
        }

        private static boolean structureBlock(Block block) {
            if (block != Blocks.BONE_BLOCK
                && block != Blocks.SPAWNER
                && block != Blocks.TRIAL_SPAWNER
                && block != Blocks.VAULT
                && block != Blocks.END_PORTAL_FRAME
                && block != Blocks.REINFORCED_DEEPSLATE
                && block != Blocks.SEA_LANTERN) {
                String path = Registries.BLOCK.getId(block).getPath();
                return path.contains("stone_brick")
                    || path.contains("tuff") && !path.equals("tuff")
                    || path.contains("copper") && !path.contains("ore") && !path.equals("raw_copper_block")
                    || path.startsWith("deepslate_brick")
                    || path.startsWith("deepslate_tile")
                    || path.startsWith("cracked_deepslate")
                    || path.startsWith("polished_deepslate")
                    || path.equals("chiseled_deepslate")
                    || path.startsWith("suspicious_")
                    || path.contains("prismarine")
                    || path.endsWith("sponge")
                    || path.contains("terracotta")
                    || path.startsWith("mud_brick");
            } else {
                return true;
            }
        }

        private static Set<Block> set(Block... blocks) {
            Set<Block> set = Collections.newSetFromMap(new IdentityHashMap<>());
            Collections.addAll(set, blocks);
            return set;
        }
        private static final class Bands implements BlobJudge.Vanilla {
            private final BlobJudge.Vanilla vanilla;
            private int lastX = Integer.MIN_VALUE;
            private int lastZ = Integer.MIN_VALUE;
            private VanillaBand last;

            public Bands(BlobJudge.Vanilla vanilla) {
                this.vanilla = vanilla;
            }

            public VanillaBand at(int x, int z) {
                return this.band(x >> 4, z >> 4);
            }

            @Override
            public VanillaBand band(int chunkX, int chunkZ) {
                if (chunkX != this.lastX || chunkZ != this.lastZ) {
                    this.lastX = chunkX;
                    this.lastZ = chunkZ;
                    this.last = this.vanilla.band(chunkX, chunkZ);
                }

                return this.last;
            }
        }
        public interface Client {
            public BlockState state(int var1, int var2, int var3);
        }
        public record Cluster(byte kind, long owner, BlobJudge.Status unfinished, long[] cells, long[] judged, long[] shell, byte[] shellFlags) {
        }
        public static enum Status {
            ALERT,
            CLEAN,
            OPEN,
            STRUCTURE,
            TERRAIN,
            MISPREDICTED,
            HIDDEN,
            TOO_FEW,
            INCOMPLETE,
            OUT_OF_BAND;
        }
        public interface Vanilla {
            public VanillaBand band(int var1, int var2);
        }
        public record Verdict(BlobJudge.Status status, byte kind, long owner, long[] changes) {
            public boolean alert() {
                return this.status == BlobJudge.Status.ALERT;
            }
        }
    }

    public static final class ChunkDecoration {
        public final int chunkX;
        public final int chunkZ;
        private final long[] keys;
        private final int[] first;
        private final short[] writes;
        private final ChunkDecoration.Fog[] fogs;

        private ChunkDecoration(int chunkX, int chunkZ, long[] keys, int[] first, short[] writes, ChunkDecoration.Fog[] fogs) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.keys = keys;
            this.first = first;
            this.writes = writes;
            this.fogs = fogs;
        }

        public static short pack(int order, byte kind, boolean possible) {
            return (short)(order << 5 | kind << 1 | (possible ? 1 : 0));
        }

        public static byte kind(short write) {
            return (byte)(write >> 1 & 15);
        }

        public static boolean possible(short write) {
            return (write & 1) != 0;
        }

        public int find(long pos) {
            return Arrays.binarySearch(this.keys, pos);
        }

        public int writeCount(int index) {
            return this.first[index + 1] - this.first[index];
        }

        public short write(int index, int n) {
            return this.writes[this.first[index] + n];
        }

        public List<ChunkDecoration.Fog> fogs() {
            return Arrays.asList(this.fogs);
        }

        public int size() {
            return this.keys.length;
        }

        public long key(int index) {
            return this.keys[index];
        }

        public ChunkDecoration trimmed(int minY, int maxY, boolean all) {
            ChunkDecoration.Builder builder = new ChunkDecoration.Builder(this.chunkX, this.chunkZ);

            for (int i = 0; i < this.keys.length; i++) {
                int y = BlockPos.unpackLongY(this.keys[i]);
                boolean inBand = y >= minY && y <= maxY;

                for (int n = this.first[i]; n < this.first[i + 1]; n++) {
                    if (inBand || !all && !VBlock.isBase(kind(this.writes[n]))) {
                        builder.add(this.keys[i], this.writes[n]);
                    }
                }
            }

            for (ChunkDecoration.Fog fog : this.fogs) {
                builder.fog(fog);
            }

            return builder.build();
        }
        public static final class Builder {
            public final int chunkX;
            public final int chunkZ;
            private final Long2ObjectOpenHashMap<ShortArrayList> byPos = new Long2ObjectOpenHashMap();
            private final ArrayList<ChunkDecoration.Fog> fogs = new ArrayList<>();

            public Builder(int chunkX, int chunkZ) {
                this.chunkX = chunkX;
                this.chunkZ = chunkZ;
            }

            public void add(long pos, short write) {
                ((ShortArrayList)this.byPos.computeIfAbsent(pos, k -> new ShortArrayList(2))).add(write);
            }

            public ShortArrayList at(long pos) {
                return (ShortArrayList)this.byPos.get(pos);
            }

            public void fog(ChunkDecoration.Fog fog) {
                this.fogs.add(fog);
            }

            public List<ChunkDecoration.Fog> fogList() {
                return this.fogs;
            }

            public ChunkDecoration build() {
                long[] keys = this.byPos.keySet().toLongArray();
                Arrays.sort(keys);
                int[] first = new int[keys.length + 1];
                int total = 0;
                ObjectIterator writes = this.byPos.long2ObjectEntrySet().iterator();

                while (writes.hasNext()) {
                    Long2ObjectMap.Entry<ShortArrayList> entry = (Long2ObjectMap.Entry<ShortArrayList>)writes.next();
                    total += ((ShortArrayList)entry.getValue()).size();
                }

                short[] writesx = new short[total];
                int at = 0;

                for (int i = 0; i < keys.length; i++) {
                    first[i] = at;
                    ShortArrayList list = (ShortArrayList)this.byPos.get(keys[i]);

                    for (int n = 0; n < list.size(); n++) {
                        writesx[at++] = list.getShort(n);
                    }
                }

                first[keys.length] = at;
                return new ChunkDecoration(this.chunkX, this.chunkZ, keys, first, writesx, this.fogs.toArray(new ChunkDecoration.Fog[0]));
            }
        }
        public record Fog(int order, byte kind, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            public boolean contains(int x, int y, int z) {
                return x >= this.minX && x <= this.maxX && y >= this.minY && y <= this.maxY && z >= this.minZ && z <= this.maxZ;
            }
        }
    }

    public static final class DecorationOrder {
        public static final int MIN_VOTES = 3;
        private final Map<DecorationOrder.Pair, int[]> votes = new HashMap<>();
        private final Long2ObjectOpenHashMap<Map<DecorationOrder.Pair, int[]>> bySource = new Long2ObjectOpenHashMap();

        public int compare(long a, long b) {
            if (a == b) {
                return 0;
            } else {
                int[] v = this.votes.get(DecorationOrder.Pair.of(a, b));
                if (v == null) {
                    return 0;
                } else {
                    boolean aIsFirst = a < b;
                    if (v[0] >= 3 && v[1] == 0) {
                        return aIsFirst ? 1 : -1;
                    } else if (v[1] >= 3 && v[0] == 0) {
                        return aIsFirst ? -1 : 1;
                    } else {
                        return 0;
                    }
                }
            }
        }

        public boolean after(long a, long b) {
            return this.compare(a, b) > 0;
        }

        public Set<long[]> collect(
            ChunkDecoration own, Long2ObjectMap<ChunkDecoration> decorations, DecorationOrder.TerrainLookup terrain, DecorationOrder.Shown shown
        ) {
            long ownKey = ChunkPos.toLong(own.chunkX, own.chunkZ);
            Map<DecorationOrder.Pair, int[]> fresh = new HashMap<>();

            for (int i = 0; i < own.size(); i++) {
                long pos = own.key(i);
                byte ownKind = lastStone(own, i);
                if (ownKind >= 0) {
                    int x = BlockPos.unpackLongX(pos);
                    int y = BlockPos.unpackLongY(pos);
                    int z = BlockPos.unpackLongZ(pos);
                    byte otherKind = -1;
                    long other = 0L;
                    boolean usable = true;
                    boolean found = false;

                    for (int dx = -1; dx <= 1 && usable; dx++) {
                        for (int dz = -1; dz <= 1 && usable; dz++) {
                            long key = ChunkPos.toLong((x >> 4) + dx, (z >> 4) + dz);
                            ChunkDecoration d = (ChunkDecoration)decorations.get(key);
                            if (d != null) {
                                for (ChunkDecoration.Fog fog : d.fogs()) {
                                    if (fog.contains(x, y, z)) {
                                        usable = false;
                                    }
                                }

                                if (key != ownKey) {
                                    int index = d.find(pos);
                                    if (index >= 0) {
                                        if (found) {
                                            usable = false;
                                        } else {
                                            found = true;
                                            otherKind = lastStone(d, index);
                                            other = key;
                                            if (otherKind < 0) {
                                                usable = false;
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (usable && found && otherKind != ownKind && other >= ownKey) {
                        TerrainChunk chunk = terrain.terrain(x >> 4, z >> 4);
                        if (chunk != null && VBlock.isBase(chunk.kind(x, y, z))) {
                            byte kind = shown.kind(x, y, z);
                            int[] v = fresh.computeIfAbsent(DecorationOrder.Pair.of(ownKey, other), k -> new int[2]);
                            if (kind == ownKind) {
                                v[0]++;
                            } else if (kind == otherKind) {
                                v[1]++;
                            }
                        }
                    }
                }
            }

            Set<DecorationOrder.Pair> touched = new HashSet<>(fresh.keySet());
            Map<DecorationOrder.Pair, int[]> old = (Map<DecorationOrder.Pair, int[]>)this.bySource.put(ownKey, fresh);
            if (old != null) {
                touched.addAll(old.keySet());
            }

            Set<long[]> changed = new HashSet<>();

            for (DecorationOrder.Pair pair : touched) {
                int before = this.compare(pair.first(), pair.second());
                int[] total = this.votes.computeIfAbsent(pair, k -> new int[2]);
                int[] was = old == null ? null : old.get(pair);
                int[] now = fresh.get(pair);
                if (was != null) {
                    total[0] -= was[0];
                    total[1] -= was[1];
                }

                if (now != null) {
                    total[0] += now[0];
                    total[1] += now[1];
                }

                if (total[0] == 0 && total[1] == 0) {
                    this.votes.remove(pair);
                }

                if (this.compare(pair.first(), pair.second()) != before) {
                    changed.add(new long[]{pair.first(), pair.second()});
                }
            }

            return changed;
        }

        public static long evidenceSignature(ChunkDecoration d) {
            long hash = 1125899906842597L;

            for (int i = 0; i < d.size(); i++) {
                byte kind = lastStone(d, i);
                if (kind >= 0) {
                    hash = 31L * hash + d.key(i);
                    hash = 31L * hash + kind;
                }
            }

            return 31L * hash + d.fogs().hashCode();
        }

        private static byte lastStone(ChunkDecoration d, int index) {
            byte last = -1;

            for (int n = 0; n < d.writeCount(index); n++) {
                short write = d.write(index, n);
                byte kind = ChunkDecoration.kind(write);
                if (ChunkDecoration.possible(write) || !VBlock.isBase(kind)) {
                    return -1;
                }

                last = kind;
            }

            return last;
        }
        private record Pair(long first, long second) {
            public static DecorationOrder.Pair of(long a, long b) {
                return a < b ? new DecorationOrder.Pair(a, b) : new DecorationOrder.Pair(b, a);
            }
        }
        public interface Shown {
            public byte kind(int var1, int var2, int var3);
        }
        public interface TerrainLookup {
            public TerrainChunk terrain(int var1, int var2);
        }
    }

    public static final class GateHeights {
        public static final int TREE_ALLOWANCE = Integer.getInteger("shama.treeAllowance", 20);
        public static final int TALL_TREE_ALLOWANCE = Integer.getInteger("shama.tallTreeAllowance", 34);
        public static final int LAND_FLOOR = Integer.getInteger("shama.landFloor", 57);
        public static final int UNSEEN_BELOW = 8;
        public static final int UNSEEN_ABOVE = 40;
        private final short[] low = new short[256];
        private final short[] high = new short[256];

        private GateHeights() {
        }

        public static GateHeights of(TerrainChunk terrain, ShownChunk shown, int doubt, int allowance) {
            GateHeights heights = new GateHeights();

            for (int column = 0; column < 256; column++) {
                int x = column & 15;
                int z = column >> 4;
                int model = terrain.oceanFloor(x, z);
                int low;
                int high;
                if (shown == null) {
                    low = model - 8;
                    high = model + 40;
                } else {
                    int now = shown.motionTop(x, z);
                    low = Math.min(model, now);
                    high = Math.max(model, now);
                    if (model >= LAND_FLOOR) {
                        high = Math.max(high, model + allowance);
                    }
                }

                heights.low[column] = (short)Math.max(low - doubt, -32768);
                heights.high[column] = (short)Math.min(high + doubt, 32767);
            }

            return heights;
        }

        public int low(int x, int z) {
            return this.low[(x & 15) + 16 * (z & 15)];
        }

        public int high(int x, int z) {
            return this.high[(x & 15) + 16 * (z & 15)];
        }
    }

    public static final class OrePredictor {
        private static final ThreadLocal<OrePredictor.Answers> ANSWERS = ThreadLocal.withInitial(OrePredictor.Answers::new);

        private OrePredictor() {
        }

        public static boolean baseish(byte kind) {
            return VBlock.isBase(kind) || kind == 11;
        }

        public static boolean disagreesOnBase(OrePredictor.Inputs inputs, byte model, int x, int y, int z) {
            byte shown = inputs.shown(x, y, z);
            if (shown == 15) {
                return true;
            } else {
                boolean modelBase = baseish(model);
                return shown != 11 ? modelBase != VBlock.isBase(shown) : !modelBase || model != 11 && !inputs.predictedOre(x, y, z);
            }
        }

        public static boolean disagreesOnAir(OrePredictor.Inputs inputs, byte model, int x, int y, int z) {
            byte shown = inputs.shown(x, y, z);
            return shown == 15 ? true : model == 0 != (shown == 0) || disagreesOnBase(inputs, model, x, y, z);
        }

        public static ChunkDecoration predict(SeedWorldgen world, int chunkX, int chunkZ, OrePredictor.Inputs inputs) {
            OrePredictor.View view = new OrePredictor.View(world, chunkX, chunkZ, inputs);

            for (OreSpec spec : world.specs()) {
                view.spec = spec;
                OreSim.Chain chain = OreSim.run(spec, chunkX, chunkZ, view);
                ObjectIterator<Long2ByteMap.Entry> it = chain.writes.long2ByteEntrySet().fastIterator();

                while (it.hasNext()) {
                    Long2ByteMap.Entry entry = (Long2ByteMap.Entry)it.next();
                    view.builder.add(entry.getLongKey(), ChunkDecoration.pack(spec.order(), spec.kind(), entry.getByteValue() == 2));
                }

                if (chain.fogged()) {
                    int[] box = chain.fogBox();
                    view.builder.fog(new ChunkDecoration.Fog(spec.order(), spec.kind(), box[0], box[1], box[2], box[3], box[4], box[5]));
                }
            }

            return view.builder.build();
        }
        private static final class Answers {
            public static final int SIZE = 884736;
            public final int[] stamp = new int[884736];
            public final byte[] answer = new byte[884736];
            public int generation;
        }
        public interface Inputs {
            public TerrainChunk terrain(int var1, int var2);

            public GateHeights gateHeights(int var1, int var2);

            public boolean othersMayWrite(int var1, int var2, int var3);

            public byte shown(int var1, int var2, int var3);

            public boolean predictedOre(int var1, int var2, int var3);
        }
        private static final class View implements OreSim.World {
            public final SeedWorldgen world;
            public final int chunkX;
            public final int chunkZ;
            public final OrePredictor.Inputs inputs;
            public final TerrainChunk[] terrains = new TerrainChunk[9];
            public final GateHeights[] heights = new GateHeights[9];
            public final ChunkDecoration.Builder builder;
            public final OrePredictor.Answers answers = OrePredictor.ANSWERS.get();
            public final int generation;
            public final int minX;
            public final int minZ;
            public OreSpec spec;

            public View(SeedWorldgen world, int chunkX, int chunkZ, OrePredictor.Inputs inputs) {
                this.world = world;
                this.chunkX = chunkX;
                this.chunkZ = chunkZ;
                this.inputs = inputs;
                this.builder = new ChunkDecoration.Builder(chunkX, chunkZ);

                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        this.terrains[(dx + 1) * 3 + dz + 1] = inputs.terrain(chunkX + dx, chunkZ + dz);
                        this.heights[(dx + 1) * 3 + dz + 1] = inputs.gateHeights(chunkX + dx, chunkZ + dz);
                    }
                }

                this.generation = ++this.answers.generation;
                this.minX = chunkX - 1 << 4;
                this.minZ = chunkZ - 1 << 4;
            }

            private int around(int x, int z) {
                int dx = (x >> 4) - this.chunkX;
                int dz = (z >> 4) - this.chunkZ;
                if (dx >= -1 && dx <= 1 && dz >= -1 && dz <= 1) {
                    return (dx + 1) * 3 + dz + 1;
                } else {
                    throw new IllegalStateException("read outside the 3x3 chunks at " + x + ", " + z);
                }
            }

            private TerrainChunk terrain(int x, int z) {
                return this.terrains[this.around(x, z)];
            }

            private byte answers(int x, int y, int z) {
                int lx = x - this.minX;
                int lz = z - this.minZ;
                int index = ((y - -64) * 48 + lz) * 48 + lx;
                if (this.answers.stamp[index] == this.generation) {
                    return this.answers.answer[index];
                } else {
                    byte model = this.terrain(x, z).kind(x, y, z);
                    byte base = (byte)(VBlock.isBase(model) ? 1 : 0);
                    boolean disagrees = OrePredictor.disagreesOnBase(this.inputs, model, x, y, z);
                    byte forAir = disagrees ? 2 : base;
                    byte forDraws = forAir;
                    if (forAir == 1 && this.inputs.othersMayWrite(x, y, z)) {
                        forDraws = 2;
                    }

                    byte air = (byte)(OrePredictor.disagreesOnAir(this.inputs, model, x, y, z) ? 2 : (model == 0 ? 1 : 0));
                    byte packed = (byte)(forDraws | forAir << 2 | air << 4);
                    this.answers.stamp[index] = this.generation;
                    this.answers.answer[index] = packed;
                    return packed;
                }
            }

            @Override
            public long seed() {
                return this.world.seed;
            }

            @Override
            public int gateLow(int x, int z) {
                return this.heights[this.around(x, z)].low(x, z);
            }

            @Override
            public int gateHigh(int x, int z) {
                return this.heights[this.around(x, z)].high(x, z);
            }

            @Override
            public byte base(int x, int y, int z) {
                byte base;
                if (this.spec.drawsOnTerrain()) {
                    base = (byte)(this.answers(x, y, z) & 3);
                    if (base == 1 && this.ownFogCovers(x, y, z)) {
                        base = 2;
                    }
                } else if (this.spec.discard() > 0.0F) {
                    base = (byte)(this.answers(x, y, z) >> 2 & 3);
                } else {
                    base = (byte)(VBlock.isBase(this.terrain(x, z).kind(x, y, z)) ? 1 : 0);
                }

                ShortArrayList own = this.builder.at(BlockPos.asLong(x, y, z));
                if (own != null) {
                    for (int n = 0; n < own.size(); n++) {
                        short write = own.getShort(n);
                        if (!VBlock.isBase(ChunkDecoration.kind(write))) {
                            base = (byte)(ChunkDecoration.possible(write) && base != 0 ? 2 : 0);
                        }
                    }
                }

                return base;
            }

            private boolean ownFogCovers(int x, int y, int z) {
                for (ChunkDecoration.Fog fog : this.builder.fogList()) {
                    if (!VBlock.isBase(fog.kind()) && fog.contains(x, y, z)) {
                        return true;
                    }
                }

                return false;
            }

            @Override
            public byte air(int x, int y, int z) {
                if (y >= -64 && y <= 319) {
                    if (this.spec.discard() > 0.0F) {
                        return (byte)(this.answers(x, y, z) >> 4 & 3);
                    } else {
                        return (byte)(this.terrain(x, z).kind(x, y, z) == 0 ? 1 : 0);
                    }
                } else {
                    return 1;
                }
            }

            @Override
            public boolean inBiome(OreSpec spec, int x, int y, int z) {
                return spec.biomes() == null || spec.inBiome(this.world.biomeAt(x, y, z));
            }
        }
    }

    public static final class OreSim {
        public static final byte NO = 0;
        public static final byte YES = 1;
        public static final byte MAYBE = 2;
        public static final byte CERTAIN = 1;
        public static final byte POSSIBLE = 2;
        public static final int MAX_STATES = Integer.getInteger("shama.oreStates", 1024);
        public static final int MAX_WORK = Integer.getInteger("shama.oreWork", 30000);
        public static final int MIN_Y = -64;
        public static final int MAX_Y = 319;
        private static final int[][] SIDES = new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

        private OreSim() {
        }

        public static OreSim.Chain run(OreSpec spec, int chunkX, int chunkZ, OreSim.World world) {
            WgRandom random = new WgRandom();
            long decoration = random.setDecorationSeed(world.seed(), chunkX << 4, chunkZ << 4);
            random.setFeatureSeed(decoration, spec.index(), spec.step());
            OreSim.Chain chain = new OreSim.Chain(spec, chunkX, chunkZ);
            int count = spec.sampleCount(random);
            List<WgRandom> states = new ArrayList<>();
            states.add(random);
            Long2ByteOpenHashMap written = chain.writes;
            Long2ByteOpenHashMap mine = new Long2ByteOpenHashMap();
            int work = 0;

            for (int a = 0; a < count; a++) {
                List<WgRandom> next = new ArrayList<>(states.size() + 2);
                Long2ByteOpenHashMap attemptWrites = new Long2ByteOpenHashMap();
                LongOpenHashSet everywhere = null;

                for (WgRandom state : states) {
                    mine.clear();
                    attempt(spec, chunkX, chunkZ, world, state, written, mine, next);
                    LongOpenHashSet certainHere = new LongOpenHashSet();
                    ObjectIterator<Long2ByteMap.Entry> it = mine.long2ByteEntrySet().fastIterator();

                    while (it.hasNext()) {
                        Long2ByteMap.Entry entry = (Long2ByteMap.Entry)it.next();
                        attemptWrites.put(entry.getLongKey(), (byte)2);
                        if (entry.getByteValue() == 1) {
                            certainHere.add(entry.getLongKey());
                        }
                    }

                    if (everywhere == null) {
                        everywhere = certainHere;
                    } else {
                        everywhere.retainAll(certainHere);
                    }
                }

                ObjectIterator<Long2ByteMap.Entry> it = attemptWrites.long2ByteEntrySet().fastIterator();

                while (it.hasNext()) {
                    long key = ((Long2ByteMap.Entry)it.next()).getLongKey();
                    if (written.get(key) != 1) {
                        written.put(key, (byte)2);
                    }
                }

                if (everywhere != null) {
                    LongIterator var23 = everywhere.iterator();

                    while (var23.hasNext()) {
                        long key = (Long)var23.next();
                        written.put(key, (byte)1);
                    }
                }

                work += states.size();
                states = distinct(next);
                if ((states.size() > MAX_STATES || work > MAX_WORK) && a + 1 < count) {
                    chain.fogFrom = a + 1;
                    break;
                }
            }

            return chain;
        }

        private static void attempt(
            OreSpec spec, int chunkX, int chunkZ, OreSim.World world, WgRandom random, Long2ByteOpenHashMap written, Long2ByteOpenHashMap mine, List<WgRandom> next
        ) {
            int x = random.nextInt(16) + (chunkX << 4);
            int z = random.nextInt(16) + (chunkZ << 4);
            int y = spec.sampleY(random);
            if (!world.inBiome(spec, x, y, z)) {
                next.add(random);
            } else {
                int size = spec.size();
                float f = random.nextFloat() * (float) Math.PI;
                float g = size / 8.0F;
                int i = MathHelper.ceil((size / 16.0F * 2.0F + 1.0F) / 2.0F);
                double d = x + Math.sin(f) * g;
                double e = x - Math.sin(f) * g;
                double h = z + Math.cos(f) * g;
                double j = z - Math.cos(f) * g;
                double l = y + random.nextInt(3) - 2;
                double m = y + random.nextInt(3) - 2;
                int n = x - MathHelper.ceil(g) - i;
                int o = y - 2 - i;
                int p = z - MathHelper.ceil(g) - i;
                int q = 2 * (MathHelper.ceil(g) + i);
                int r = 2 * (2 + i);
                byte gate = gate(world, o, n, p, q);
                if (gate == 0) {
                    next.add(random);
                } else {
                    if (gate == 2) {
                        next.add(random.copy());
                    }

                    doPlace(spec, chunkX, chunkZ, world, random, written, mine, gate == 2, d, e, h, j, l, m, n, o, p, q, r, next);
                }
            }
        }

        private static byte gate(OreSim.World world, int o, int n, int p, int q) {
            boolean maybe = false;

            for (int s = n; s <= n + q; s++) {
                for (int t = p; t <= p + q; t++) {
                    if (o <= world.gateLow(s, t)) {
                        return 1;
                    }

                    if (o <= world.gateHigh(s, t)) {
                        maybe = true;
                    }
                }
            }

            return (byte)(maybe ? 2 : 0);
        }

        private static void doPlace(
            OreSpec spec,
            int chunkX,
            int chunkZ,
            OreSim.World world,
            WgRandom random,
            Long2ByteOpenHashMap written,
            Long2ByteOpenHashMap mine,
            boolean onlyIfPassed,
            double d,
            double e,
            double h,
            double j,
            double l,
            double m,
            int n,
            int o,
            int p,
            int q,
            int r,
            List<WgRandom> next
        ) {
            int size = spec.size();
            double[] ds = new double[size * 4];

            for (int k = 0; k < size; k++) {
                float t = (float)k / size;
                double sx = MathHelper.lerp((double)t, d, e);
                double sy = MathHelper.lerp((double)t, l, m);
                double sz = MathHelper.lerp((double)t, h, j);
                double v = random.nextDouble() * size / 16.0;
                double w = ((MathHelper.sin((float) Math.PI * t) + 1.0F) * v + 1.0) / 2.0;
                ds[k * 4] = sx;
                ds[k * 4 + 1] = sy;
                ds[k * 4 + 2] = sz;
                ds[k * 4 + 3] = w;
            }

            for (int a = 0; a < size - 1; a++) {
                if (!(ds[a * 4 + 3] <= 0.0)) {
                    for (int b = a + 1; b < size; b++) {
                        if (!(ds[b * 4 + 3] <= 0.0)) {
                            double sx = ds[a * 4] - ds[b * 4];
                            double sy = ds[a * 4 + 1] - ds[b * 4 + 1];
                            double sz = ds[a * 4 + 2] - ds[b * 4 + 2];
                            double sr = ds[a * 4 + 3] - ds[b * 4 + 3];
                            if (sr * sr > sx * sx + sy * sy + sz * sz) {
                                if (sr > 0.0) {
                                    ds[b * 4 + 3] = -1.0;
                                } else {
                                    ds[a * 4 + 3] = -1.0;
                                }
                            }
                        }
                    }
                }
            }

            boolean draws = spec.drawsOnTerrain();
            float discard = spec.discard();
            boolean baseKind = VBlock.isBase(spec.kind());
            WgRandom afterShape = draws ? random.copy() : null;
            int sure = 0;
            int open = 0;
            boolean diverged = false;
            BitSet bits = new BitSet(q * r * q);

            for (int k = 0; k < size; k++) {
                double s = ds[k * 4 + 3];
                if (!(s < 0.0)) {
                    double t = ds[k * 4];
                    double u = ds[k * 4 + 1];
                    double v = ds[k * 4 + 2];
                    int x0 = Math.max(MathHelper.floor(t - s), n);
                    int y0 = Math.max(MathHelper.floor(u - s), o);
                    int z0 = Math.max(MathHelper.floor(v - s), p);
                    int x1 = Math.max(MathHelper.floor(t + s), x0);
                    int y1 = Math.max(MathHelper.floor(u + s), y0);
                    int z1 = Math.max(MathHelper.floor(v + s), z0);

                    for (int ae = x0; ae <= x1; ae++) {
                        double af = (ae + 0.5 - t) / s;
                        if (!(af * af >= 1.0)) {
                            for (int ag = y0; ag <= y1; ag++) {
                                double ah = (ag + 0.5 - u) / s;
                                if (!(af * af + ah * ah >= 1.0)) {
                                    for (int ai = z0; ai <= z1; ai++) {
                                        double aj = (ai + 0.5 - v) / s;
                                        if (!(af * af + ah * ah + aj * aj >= 1.0) && ag >= -64 && ag <= 319) {
                                            int ak = ae - n + (ag - o) * q + (ai - p) * q * r;
                                            if (!bits.get(ak)) {
                                                bits.set(ak);
                                                if (Math.abs((ae >> 4) - chunkX) <= 1 && Math.abs((ai >> 4) - chunkZ) <= 1) {
                                                    long key = BlockPos.asLong(ae, ag, ai);
                                                    byte base = baseNow(world, written, baseKind, ae, ag, ai, key);
                                                    if (base != 0) {
                                                        if (base == 2) {
                                                            if (draws) {
                                                                open++;
                                                                diverged = true;
                                                            }

                                                            mine.put(key, (byte)2);
                                                        } else {
                                                            byte place;
                                                            if (discard <= 0.0F) {
                                                                place = 1;
                                                            } else if (discard >= 1.0F) {
                                                                place = clearOfAir(world, written, ae, ag, ai);
                                                            } else {
                                                                sure++;
                                                                if (!diverged) {
                                                                    place = random.nextFloat() >= discard ? 1 : clearOfAir(world, written, ae, ag, ai);
                                                                } else {
                                                                    place = (byte)(clearOfAir(world, written, ae, ag, ai) == 1 ? 1 : 2);
                                                                }
                                                            }

                                                            if (place == 1) {
                                                                mine.put(key, (byte)(onlyIfPassed ? 2 : 1));
                                                            } else if (place == 2) {
                                                                mine.put(key, (byte)2);
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!draws) {
                next.add(random);
            } else {
                for (int kx = 0; kx <= open; kx++) {
                    WgRandom state = kx == open ? afterShape : afterShape.copy();
                    state.skip(sure + kx);
                    next.add(state);
                }
            }
        }

        private static byte baseNow(OreSim.World world, Long2ByteOpenHashMap written, boolean baseKind, int x, int y, int z, long key) {
            byte before = written.get(key);
            if (before != 0 && !baseKind) {
                return (byte)(before == 1 ? 0 : 2);
            } else {
                return world.base(x, y, z);
            }
        }

        private static byte clearOfAir(OreSim.World world, Long2ByteOpenHashMap written, int x, int y, int z) {
            byte result = 1;

            for (int[] side : SIDES) {
                int nx = x + side[0];
                int ny = y + side[1];
                int nz = z + side[2];
                if (ny < -64 || ny > 319) {
                    return 0;
                }

                if (written.get(BlockPos.asLong(nx, ny, nz)) != 1) {
                    byte air = world.air(nx, ny, nz);
                    if (air == 1) {
                        return 0;
                    }

                    if (air == 2) {
                        result = 2;
                    }
                }
            }

            return result;
        }

        private static List<WgRandom> distinct(List<WgRandom> states) {
            if (states.size() <= 1) {
                return states;
            } else {
                Map<Long, List<WgRandom>> byHash = new HashMap<>();
                List<WgRandom> out = new ArrayList<>(states.size());

                for (WgRandom state : states) {
                    List<WgRandom> same = byHash.computeIfAbsent(state.stateHash(), k -> new ArrayList<>(1));
                    boolean seen = false;

                    for (WgRandom other : same) {
                        if (other.sameState(state)) {
                            seen = true;
                            break;
                        }
                    }

                    if (!seen) {
                        same.add(state);
                        out.add(state);
                    }
                }

                return out;
            }
        }
        public static final class Chain {
            public final OreSpec spec;
            public final int chunkX;
            public final int chunkZ;
            public final Long2ByteOpenHashMap writes = new Long2ByteOpenHashMap();
            public int fogFrom = -1;

            public Chain(OreSpec spec, int chunkX, int chunkZ) {
                this.spec = spec;
                this.chunkX = chunkX;
                this.chunkZ = chunkZ;
            }

            public boolean fogged() {
                return this.fogFrom >= 0;
            }

            public int[] fogBox() {
                int half = this.spec.halfWidth();
                int reach = this.spec.reach();
                int x0 = this.chunkX << 4;
                int z0 = this.chunkZ << 4;
                return new int[]{
                    Math.max(x0 - half, x0 - 16),
                    Math.max(Math.min(this.spec.yMin(), this.spec.yMax()) - 2 - reach, -64),
                    Math.max(z0 - half, z0 - 16),
                    Math.min(x0 + 15 + half, x0 + 31),
                    Math.min(Math.max(this.spec.yMin(), this.spec.yMax()) + 2 + reach, 319),
                    Math.min(z0 + 15 + half, z0 + 31)
                };
            }
        }
        public interface World {
            public long seed();

            public int gateLow(int var1, int var2);

            public int gateHigh(int var1, int var2);

            public byte base(int var1, int var2, int var3);

            public byte air(int var1, int var2, int var3);

            public boolean inBiome(OreSpec var1, int var2, int var3, int var4);
        }
    }

    public record OreSpec(
        String id,
        int step,
        int index,
        int order,
        int countMin,
        int countMax,
        int rarity,
        boolean trapezoid,
        int yMin,
        int yMax,
        int plateau,
        int size,
        float discard,
        byte kind,
        Set<RegistryEntry<Biome>> biomes
    ) {
        private static final int[] STEPS = new int[]{Feature.UNDERGROUND_ORES.ordinal(), Feature.UNDERGROUND_DECORATION.ordinal()};

        public int reach() {
            return MathHelper.ceil((this.size / 16.0F * 2.0F + 1.0F) / 2.0F);
        }

        public int halfWidth() {
            return MathHelper.ceil(this.size / 8.0F) + this.reach();
        }

        public boolean drawsOnTerrain() {
            return this.discard > 0.0F && this.discard < 1.0F;
        }

        public int sampleCount(WgRandom random) {
            if (this.rarity > 0) {
                return random.nextFloat() < 1.0F / this.rarity ? 1 : 0;
            } else {
                return this.countMin == this.countMax ? this.countMin : random.between(this.countMin, this.countMax);
            }
        }

        public int sampleY(WgRandom random) {
            if (this.yMin > this.yMax) {
                return this.yMin;
            } else if (!this.trapezoid) {
                return random.between(this.yMin, this.yMax);
            } else {
                int k = this.yMax - this.yMin;
                if (this.plateau >= k) {
                    return random.between(this.yMin, this.yMax);
                } else {
                    int l = (k - this.plateau) / 2;
                    int m = k - l;
                    return this.yMin + random.between(0, m) + random.between(0, l);
                }
            }
        }

        public boolean inBiome(RegistryEntry<Biome> biome) {
            return this.biomes == null || this.biomes.contains(biome);
        }

        @Override
        public String toString() {
            return this.id + "(" + this.step + ":" + this.index + ")";
        }

        public static List<OreSpec> derive(
            List<IndexedFeatures> steps, List<RegistryEntry<Biome>> biomes, ChunkGenerator generator, Function<PlacedFeature, String> names, int minY, int maxY
        ) {
            checkTags();
            List<OreSpec> specs = new ArrayList<>();

            for (int step : STEPS) {
                if (step < steps.size()) {
                    List<PlacedFeature> features = steps.get(step).comp_303();

                    for (int index = 0; index < features.size(); index++) {
                        PlacedFeature placed = features.get(index);
                        ConfiguredFeature<?, ?> configured = placed.feature().comp_349();
                        if (configured.feature() == net.minecraft.world.gen.feature.Feature.ORE) {
                            OreFeatureConfig config = (OreFeatureConfig)configured.config();
                            String id = names.apply(placed);
                            Set<RegistryEntry<Biome>> carriers = Collections.newSetFromMap(new IdentityHashMap<>());

                            for (RegistryEntry<Biome> biome : biomes) {
                                if (generator.getGenerationSettings(biome).isFeatureAllowed(placed)) {
                                    carriers.add(biome);
                                }
                            }

                            specs.add(
                                read(id, step, index, specs.size(), placed, config, carriers.size() == biomes.size() ? null : Set.copyOf(carriers), minY, maxY)
                            );
                        }
                    }
                }
            }

            return List.copyOf(specs);
        }

        private static OreSpec read(
            String id, int step, int index, int order, PlacedFeature placed, OreFeatureConfig config, Set<RegistryEntry<Biome>> biomes, int minY, int maxY
        ) {
            List<PlacementModifier> mods = placed.placementModifiers();
            if (mods.size() != 4) {
                throw unsupported(id, "placement " + mods.size() + " modifiers");
            } else {
                JsonObject first = json(id, mods.get(0));
                int rarity = 0;
                String range = type(first);
                int countMin;
                int countMax;
                switch (range) {
                    case "minecraft:count":
                        JsonElement count = first.get("count");
                        if (count.isJsonPrimitive()) {
                            countMin = countMax = count.getAsInt();
                        } else {
                            JsonObject provider = count.getAsJsonObject();
                            if (!type(provider).equals("minecraft:uniform")) {
                                throw unsupported(id, "count " + provider);
                            }

                            countMin = provider.get("min_inclusive").getAsInt();
                            countMax = provider.get("max_inclusive").getAsInt();
                        }
                        break;
                    case "minecraft:rarity_filter":
                        countMax = 1;
                        countMin = 1;
                        rarity = first.get("chance").getAsInt();
                        break;
                    default:
                        throw unsupported(id, "first modifier " + first);
                }

                if (!type(json(id, mods.get(1))).equals("minecraft:in_square")) {
                    throw unsupported(id, "second modifier");
                } else {
                    JsonObject heightRange = json(id, mods.get(2));
                    if (!type(heightRange).equals("minecraft:height_range")) {
                        throw unsupported(id, "third modifier");
                    } else if (!type(json(id, mods.get(3))).equals("minecraft:biome")) {
                        throw unsupported(id, "fourth modifier");
                    } else {
                        JsonObject height = heightRange.getAsJsonObject("height");
                        String var23 = type(height);

                        boolean trapezoid = switch (var23) {
                            case "minecraft:uniform" -> false;
                            case "minecraft:trapezoid" -> true;
                            default -> throw unsupported(id, "height " + height);
                        };
                        int plateau = height.has("plateau") ? height.get("plateau").getAsInt() : 0;
                        int yMin = anchor(id, height.getAsJsonObject("min_inclusive"), minY, maxY);
                        int yMax = anchor(id, height.getAsJsonObject("max_inclusive"), minY, maxY);
                        return new OreSpec(
                            id,
                            step,
                            index,
                            order,
                            countMin,
                            countMax,
                            rarity,
                            trapezoid,
                            yMin,
                            yMax,
                            plateau,
                            config.size,
                            config.discardOnAirChance,
                            kindOf(id, config),
                            biomes
                        );
                    }
                }
            }
        }

        private static int anchor(String id, JsonObject anchor, int minY, int maxY) {
            if (anchor.has("absolute")) {
                return anchor.get("absolute").getAsInt();
            } else if (anchor.has("above_bottom")) {
                return minY + anchor.get("above_bottom").getAsInt();
            } else if (anchor.has("below_top")) {
                return maxY - anchor.get("below_top").getAsInt();
            } else {
                throw unsupported(id, "anchor " + anchor);
            }
        }

        private static byte kindOf(String id, OreFeatureConfig config) {
            Set<String> tags = new HashSet<>();
            byte kind = -1;

            for (Target target : config.targets) {
                JsonObject test = ((JsonElement)RuleTest.TYPE_CODEC.encodeStart(JsonOps.INSTANCE, target.target).getOrThrow()).getAsJsonObject();
                if (!test.get("predicate_type").getAsString().equals("minecraft:tag_match")) {
                    throw unsupported(id, "target " + test);
                }

                tags.add(test.get("tag").getAsString());
                byte written = VBlock.of(target.state);
                if (written == 12 || written == 0 || kind != -1 && kind != written) {
                    throw unsupported(id, "writes " + target.state);
                }

                kind = written;
            }

            boolean covered = tags.equals(Set.of("minecraft:base_stone_overworld"))
                || tags.equals(Set.of("minecraft:stone_ore_replaceables", "minecraft:deepslate_ore_replaceables"));
            if (covered && kind != -1) {
                return kind;
            } else {
                throw unsupported(id, "targets " + tags);
            }
        }

        public static void checkTags() {
            expect(BlockTags.BASE_STONE_OVERWORLD, Blocks.STONE, Blocks.GRANITE, Blocks.DIORITE, Blocks.ANDESITE, Blocks.TUFF, Blocks.DEEPSLATE);
            expect(BlockTags.STONE_ORE_REPLACEABLES, Blocks.STONE, Blocks.GRANITE, Blocks.DIORITE, Blocks.ANDESITE);
            expect(BlockTags.DEEPSLATE_ORE_REPLACEABLES, Blocks.DEEPSLATE, Blocks.TUFF);
        }

        private static void expect(TagKey<Block> tag, Block... blocks) {
            Set<Block> want = Collections.newSetFromMap(new IdentityHashMap<>());
            Collections.addAll(want, blocks);
            Set<Block> have = Collections.newSetFromMap(new IdentityHashMap<>());

            for (RegistryEntry<Block> holder : Registries.BLOCK.iterateEntries(tag)) {
                have.add(holder.comp_349());
            }

            if (!have.equals(want)) {
                throw new IllegalStateException("block tag " + tag + " is not vanilla's: " + have);
            }
        }

        private static JsonObject json(String id, PlacementModifier modifier) {
            try {
                return ((JsonElement)PlacementModifier.CODEC.encodeStart(JsonOps.INSTANCE, modifier).getOrThrow()).getAsJsonObject();
            } catch (RuntimeException var3) {
                throw unsupported(id, "modifier " + modifier + ": " + var3.getMessage());
            }
        }

        private static String type(JsonObject object) {
            JsonElement type = object.get("type");
            return type == null ? "" : type.getAsString();
        }

        private static IllegalStateException unsupported(String id, String what) {
            return new IllegalStateException("feature " + id + " is not placed like a vanilla ore: " + what);
        }
    }

    public static final class PredictionArea {
        public static final int MARGIN = 1;
        public static final int DOUBT_MISMATCH = 8;
        public static final int MISMATCH_COLUMNS = 26;
        private final SeedWorldgen world;
        private final Long2ObjectOpenHashMap<TerrainChunk> terrains = new Long2ObjectOpenHashMap();
        private final Long2ObjectOpenHashMap<ShownChunk> shown = new Long2ObjectOpenHashMap();
        private final Long2ObjectOpenHashMap<ChunkDecoration> decorations = new Long2ObjectOpenHashMap();
        private final Long2ObjectOpenHashMap<PredictionArea.MayWrite> may = new Long2ObjectOpenHashMap();
        private final Long2ObjectOpenHashMap<GateHeights> gateHeights = new Long2ObjectOpenHashMap();
        private final DecorationOrder order = new DecorationOrder();
        private final Long2IntOpenHashMap doubt = new Long2IntOpenHashMap();
        private LongOpenHashSet bandChunks = new LongOpenHashSet();
        private LongOpenHashSet decorationChunks = new LongOpenHashSet();
        private final LongOpenHashSet dirty = new LongOpenHashSet();
        private final LongOpenHashSet built = new LongOpenHashSet();
        private final Long2ObjectOpenHashMap<VanillaBand> bands = new Long2ObjectOpenHashMap();
        private final LongOpenHashSet clustersDue = new LongOpenHashSet();
        private final LongOpenHashSet clustersSent = new LongOpenHashSet();
        private final ArrayDeque<PredictionArea.ChunkClusters> out = new ArrayDeque<>();
        private final LongOpenHashSet collected = new LongOpenHashSet();
        private final Long2LongOpenHashMap signatures = new Long2LongOpenHashMap();
        private int focusX;
        private int focusZ;
        private int compared;
        private int mismatched;

        public PredictionArea(SeedWorldgen world) {
            this.world = world;
            this.doubt.defaultReturnValue(-1);
        }

        public void want(LongCollection judged, int focusChunkX, int focusChunkZ) {
            this.focusX = focusChunkX;
            this.focusZ = focusChunkZ;
            LongOpenHashSet wanted = new LongOpenHashSet(judged);
            LongOpenHashSet decos = new LongOpenHashSet();
            int reach = 2;
            LongIterator it = wanted.iterator();

            while (it.hasNext()) {
                long key = it.nextLong();
                int x = ChunkPos.getPackedX(key);
                int z = ChunkPos.getPackedZ(key);

                for (int dx = -reach; dx <= reach; dx++) {
                    for (int dz = -reach; dz <= reach; dz++) {
                        decos.add(ChunkPos.toLong(x + dx, z + dz));
                    }
                }
            }

            it = decos.iterator();

            while (it.hasNext()) {
                long key = it.nextLong();
                if (!this.decorations.containsKey(key)) {
                    this.dirty.add(key);
                }
            }

            this.bandChunks = wanted;
            this.decorationChunks = decos;
            this.built.retainAll(wanted);
            this.bands.keySet().retainAll(wanted);
            this.clustersDue.retainAll(wanted);
            this.clustersSent.retainAll(wanted);
            this.dirty.retainAll(decos);
            this.forgetOutside(decos);
        }

        private void forgetOutside(LongOpenHashSet decos) {
            LongOpenHashSet near = new LongOpenHashSet();
            LongIterator it = decos.iterator();

            while (it.hasNext()) {
                long key = it.nextLong();
                int x = ChunkPos.getPackedX(key);
                int z = ChunkPos.getPackedZ(key);

                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        near.add(ChunkPos.toLong(x + dx, z + dz));
                    }
                }
            }

            this.terrains.keySet().retainAll(near);
            this.shown.keySet().retainAll(near);
            this.gateHeights.keySet().retainAll(near);
            this.doubt.keySet().retainAll(near);
            this.decorations.keySet().retainAll(decos);
            this.may.keySet().retainAll(decos);
            this.collected.retainAll(decos);
            this.signatures.keySet().retainAll(decos);
        }

        public void offer(ShownChunk chunk) {
            long key = ChunkPos.toLong(chunk.chunkX, chunk.chunkZ);
            this.shown.put(key, chunk);
            this.doubt.remove(key);
            this.gateHeights.remove(key);

            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    this.collected.remove(ChunkPos.toLong(chunk.chunkX + dx, chunk.chunkZ + dz));
                }
            }

            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    long near = ChunkPos.toLong(chunk.chunkX + dx, chunk.chunkZ + dz);
                    if (this.decorationChunks.contains(near)) {
                        this.markDirty(near);
                    }
                }
            }
        }

        public boolean idle() {
            if (this.dirty.isEmpty() && this.out.isEmpty() && this.clustersDue.isEmpty()) {
                LongIterator it = this.bandChunks.iterator();

                while (it.hasNext()) {
                    if (!this.built.contains(it.nextLong())) {
                        return false;
                    }
                }

                return true;
            } else {
                return false;
            }
        }

        public int compared() {
            return this.compared;
        }

        public int mismatched() {
            return this.mismatched;
        }

        public PredictionArea.ChunkClusters step() {
            if (!this.out.isEmpty()) {
                return this.out.poll();
            } else {
                LongOpenHashSet firstTime = new LongOpenHashSet();
                LongIterator it = this.dirty.iterator();

                while (it.hasNext()) {
                    long key = it.nextLong();
                    if (!this.decorations.containsKey(key)) {
                        firstTime.add(key);
                    }
                }

                long next = this.nearest(firstTime.isEmpty() ? this.dirty : firstTime);
                if (next != Long.MIN_VALUE) {
                    int x = ChunkPos.getPackedX(next);
                    int z = ChunkPos.getPackedZ(next);

                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            long key = ChunkPos.toLong(x + dx, z + dz);
                            if (!this.terrains.containsKey(key)) {
                                this.terrains.put(key, this.world.terrain(x + dx, z + dz));
                                return null;
                            }
                        }
                    }

                    this.predict(next);
                    return null;
                } else {
                    LongOpenHashSet waiting = new LongOpenHashSet();
                    LongIterator itx = this.bandChunks.iterator();

                    while (itx.hasNext()) {
                        long key = itx.nextLong();
                        if (!this.built.contains(key)) {
                            waiting.add(key);
                        }
                    }

                    while (!waiting.isEmpty()) {
                        long key = this.nearest(waiting);
                        waiting.remove(key);
                        if (this.ready(key)) {
                            int x = ChunkPos.getPackedX(key);
                            int z = ChunkPos.getPackedZ(key);
                            ChunkDecoration[] around = new ChunkDecoration[9];

                            for (int dx = -1; dx <= 1; dx++) {
                                for (int dzx = -1; dzx <= 1; dzx++) {
                                    around[(dx + 1) * 3 + dzx + 1] = (ChunkDecoration)this.decorations.get(ChunkPos.toLong(x + dx, z + dzx));
                                }
                            }

                            VanillaBand band = VanillaBand.of((TerrainChunk)this.terrains.get(key), around, this.order);
                            this.built.add(key);
                            this.bands.put(key, band);

                            for (int dx = -2; dx <= 2; dx++) {
                                for (int dzx = -2; dzx <= 2; dzx++) {
                                    long near = ChunkPos.toLong(x + dx, z + dzx);
                                    if (this.bandChunks.contains(near)) {
                                        this.clustersDue.add(near);
                                    }
                                }
                            }

                            return null;
                        }
                    }

                    LongOpenHashSet due = new LongOpenHashSet(this.clustersDue);

                    while (!due.isEmpty()) {
                        long key = this.nearest(due);
                        due.remove(key);
                        if (this.clustersReady(key)) {
                            this.clustersDue.remove(key);
                            this.clustersSent.add(key);
                            return new PredictionArea.ChunkClusters(
                                key,
                                List.copyOf(
                                    BlobJudge.clusters(
                                        ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key), (cx, cz) -> (VanillaBand)this.bands.get(ChunkPos.toLong(cx, cz))
                                    )
                                )
                            );
                        }
                    }

                    return null;
                }
            }
        }

        private boolean clustersReady(long key) {
            if (!this.bands.containsKey(key)) {
                return false;
            } else {
                int x = ChunkPos.getPackedX(key);
                int z = ChunkPos.getPackedZ(key);

                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        long near = ChunkPos.toLong(x + dx, z + dz);
                        if (this.bandChunks.contains(near) && !this.bands.containsKey(near)) {
                            return false;
                        }
                    }
                }

                return true;
            }
        }

        private void unbuild(long key) {
            if (this.built.remove(key)) {
                this.bands.remove(key);
                int x = ChunkPos.getPackedX(key);
                int z = ChunkPos.getPackedZ(key);

                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        long near = ChunkPos.toLong(x + dx, z + dz);
                        if (this.clustersSent.remove(near)) {
                            this.out.add(new PredictionArea.ChunkClusters(near, null));
                        }

                        if (this.bandChunks.contains(near)) {
                            this.clustersDue.add(near);
                        }
                    }
                }
            }
        }

        private boolean ready(long key) {
            int x = ChunkPos.getPackedX(key);
            int z = ChunkPos.getPackedZ(key);

            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (!this.decorations.containsKey(ChunkPos.toLong(x + dx, z + dz))) {
                        return false;
                    }
                }
            }

            if (!this.terrains.containsKey(key)) {
                return false;
            } else {
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dzx = -3; dzx <= 3; dzx++) {
                        if (this.dirty.contains(ChunkPos.toLong(x + dx, z + dzx))) {
                            return false;
                        }
                    }
                }

                return true;
            }
        }

        private void markDirty(long key) {
            if (this.decorationChunks.contains(key)) {
                this.dirty.add(key);
                int x = ChunkPos.getPackedX(key);
                int z = ChunkPos.getPackedZ(key);

                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        this.unbuild(ChunkPos.toLong(x + dx, z + dz));
                    }
                }
            }
        }

        private void predict(long key) {
            int x = ChunkPos.getPackedX(key);
            int z = ChunkPos.getPackedZ(key);
            ChunkDecoration full = OrePredictor.predict(this.world, x, z, this.inputs(x, z));
            this.dirty.remove(key);
            ChunkDecoration decoration = full.trimmed(-16, 63, true);
            ChunkDecoration before = (ChunkDecoration)this.decorations.put(key, decoration);

            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    this.unbuild(ChunkPos.toLong(x + dx, z + dz));
                }
            }

            PredictionArea.MayWrite own = (PredictionArea.MayWrite)this.may.computeIfAbsent(key, k -> new PredictionArea.MayWrite(x, z));
            if (own.absorb(full)) {
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        if (dx != 0 || dz != 0) {
                            this.markDirty(ChunkPos.toLong(x + dx, z + dz));
                        }
                    }
                }
            }

            long signature = DecorationOrder.evidenceSignature(decoration);
            boolean evidenceChanged = before == null || this.signatures.get(key) != signature || !this.collected.contains(key);
            this.signatures.put(key, signature);
            List<long[]> changed = new ArrayList<>();

            for (int dx = -2; dx <= 2; dx++) {
                for (int dzx = -2; dzx <= 2; dzx++) {
                    long near = ChunkPos.toLong(x + dx, z + dzx);
                    ChunkDecoration d = (ChunkDecoration)this.decorations.get(near);
                    if (d != null && this.neighbourhoodGuessed(near) && (evidenceChanged || !this.collected.contains(near))) {
                        changed.addAll(this.order.collect(d, this.decorations, this::terrainOrNull, this::shownKind));
                        this.collected.add(near);
                    }
                }
            }

            for (long[] pair : changed) {
                for (long end : pair) {
                    int ex = ChunkPos.getPackedX(end);
                    int ez = ChunkPos.getPackedZ(end);

                    for (int dx = -2; dx <= 2; dx++) {
                        for (int dzxx = -2; dzxx <= 2; dzxx++) {
                            this.markDirty(ChunkPos.toLong(ex + dx, ez + dzxx));
                        }
                    }
                }
            }
        }

        private boolean neighbourhoodGuessed(long key) {
            int x = ChunkPos.getPackedX(key);
            int z = ChunkPos.getPackedZ(key);

            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    long near = ChunkPos.toLong(x + dx, z + dz);
                    if (this.decorationChunks.contains(near) && !this.decorations.containsKey(near)) {
                        return false;
                    }
                }
            }

            return true;
        }

        private TerrainChunk terrainOrNull(int chunkX, int chunkZ) {
            return (TerrainChunk)this.terrains.get(ChunkPos.toLong(chunkX, chunkZ));
        }

        private byte shownKind(int x, int y, int z) {
            ShownChunk chunk = (ShownChunk)this.shown.get(ChunkPos.toLong(x >> 4, z >> 4));
            return chunk == null ? 15 : chunk.kind(x, y, z);
        }

        private int heightDoubt(long key, TerrainChunk model, ShownChunk seen) {
            int known = this.doubt.get(key);
            if (known != -1) {
                return known;
            } else {
                int off = 0;
                int columns = 0;
                int chunkX = ChunkPos.getPackedX(key);
                int chunkZ = ChunkPos.getPackedZ(key);

                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        int wx = (chunkX << 4) + x;
                        int wz = (chunkZ << 4) + z;
                        int top = seen.terrainTop(wx, wz);
                        if (top != Integer.MIN_VALUE) {
                            columns++;
                            if (Math.abs(top - model.oceanFloor(wx, wz)) > 2) {
                                off++;
                            }
                        }
                    }
                }

                int result = columns >= 64 && off * 256 > 26 * columns ? 8 : 0;
                this.doubt.put(key, result);
                if (columns >= 64) {
                    this.compared++;
                    if (result == 8) {
                        this.mismatched++;
                    }
                }

                return result;
            }
        }

        private GateHeights gateHeights(int chunkX, int chunkZ) {
            long key = ChunkPos.toLong(chunkX, chunkZ);
            GateHeights heights = (GateHeights)this.gateHeights.get(key);
            if (heights != null) {
                return heights;
            } else {
                TerrainChunk model = (TerrainChunk)this.terrains.get(key);
                ShownChunk seen = (ShownChunk)this.shown.get(key);
                heights = GateHeights.of(model, seen, seen == null ? 0 : this.heightDoubt(key, model, seen), this.world.treeAllowance(chunkX, chunkZ));
                this.gateHeights.put(key, heights);
                return heights;
            }
        }

        private OrePredictor.Inputs inputs(int chunkX, int chunkZ) {
            final long self = ChunkPos.toLong(chunkX, chunkZ);
            return new OrePredictor.Inputs() {
                @Override
                public TerrainChunk terrain(int x, int z) {
                    return (TerrainChunk)PredictionArea.this.terrains.get(ChunkPos.toLong(x, z));
                }

                @Override
                public GateHeights gateHeights(int x, int z) {
                    return PredictionArea.this.gateHeights(x, z);
                }

                @Override
                public boolean othersMayWrite(int x, int y, int z) {
                    int px = x >> 4;
                    int pz = z >> 4;

                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            long writer = ChunkPos.toLong(px + dx, pz + dz);
                            if (writer != self && !PredictionArea.this.order.after(writer, self)) {
                                if (!PredictionArea.this.decorationChunks.contains(writer)) {
                                    return true;
                                }

                                PredictionArea.MayWrite w = (PredictionArea.MayWrite)PredictionArea.this.may.get(writer);
                                if (w != null && w.nonBase(x, y, z)) {
                                    return true;
                                }
                            }
                        }
                    }

                    return false;
                }

                @Override
                public byte shown(int x, int y, int z) {
                    return PredictionArea.this.shownKind(x, y, z);
                }

                @Override
                public boolean predictedOre(int x, int y, int z) {
                    int px = x >> 4;
                    int pz = z >> 4;

                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            PredictionArea.MayWrite w = (PredictionArea.MayWrite)PredictionArea.this.may.get(ChunkPos.toLong(px + dx, pz + dz));
                            if (w != null && w.ore(x, y, z)) {
                                return true;
                            }
                        }
                    }

                    return false;
                }
            };
        }

        private long nearest(LongOpenHashSet keys) {
            long best = Long.MIN_VALUE;
            int bestDistance = Integer.MAX_VALUE;
            LongIterator it = keys.iterator();

            while (it.hasNext()) {
                long key = it.nextLong();
                int distance = Math.max(Math.abs(ChunkPos.getPackedX(key) - this.focusX), Math.abs(ChunkPos.getPackedZ(key) - this.focusZ));
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = key;
                }
            }

            return best;
        }
        public record ChunkClusters(long chunk, List<BlobJudge.Cluster> clusters) {
        }
        public static final class MayWrite {
            public static final int TOP = 200;
            private final int originX;
            private final int originZ;
            private int[] nonBase = new int[0];
            private int[] ores = new int[0];
            private final List<ChunkDecoration.Fog> fogs = new ArrayList<>();

            public MayWrite(int chunkX, int chunkZ) {
                this.originX = chunkX - 1 << 4;
                this.originZ = chunkZ - 1 << 4;
            }

            private int index(int x, int y, int z) {
                int lx = x - this.originX;
                int lz = z - this.originZ;
                return lx >= 0 && lx < 48 && lz >= 0 && lz < 48 && y >= -64 && y <= 200 ? ((y - -64) * 48 + lz) * 48 + lx : -1;
            }

            public boolean absorb(ChunkDecoration d) {
                IntOpenHashSet addNonBase = new IntOpenHashSet();
                IntOpenHashSet addOres = new IntOpenHashSet();

                for (int i = 0; i < d.size(); i++) {
                    long pos = d.key(i);
                    int index = this.index(BlockPos.unpackLongX(pos), BlockPos.unpackLongY(pos), BlockPos.unpackLongZ(pos));
                    if (index >= 0) {
                        for (int n = 0; n < d.writeCount(i); n++) {
                            byte kind = ChunkDecoration.kind(d.write(i, n));
                            if (!VBlock.isBase(kind)) {
                                if (Arrays.binarySearch(this.nonBase, index) < 0) {
                                    addNonBase.add(index);
                                }

                                if (kind == 11 && Arrays.binarySearch(this.ores, index) < 0) {
                                    addOres.add(index);
                                }
                            }
                        }
                    }
                }

                boolean grew = !addNonBase.isEmpty() || !addOres.isEmpty();
                this.nonBase = merged(this.nonBase, addNonBase);
                this.ores = merged(this.ores, addOres);

                for (ChunkDecoration.Fog fog : d.fogs()) {
                    if (!VBlock.isBase(fog.kind()) && !this.fogs.contains(fog)) {
                        this.fogs.add(fog);
                        grew = true;
                    }
                }

                return grew;
            }

            private static int[] merged(int[] sorted, IntOpenHashSet more) {
                if (more.isEmpty()) {
                    return sorted;
                } else {
                    int[] out = Arrays.copyOf(sorted, sorted.length + more.size());
                    int at = sorted.length;
                    IntIterator it = more.iterator();

                    while (it.hasNext()) {
                        out[at++] = it.nextInt();
                    }

                    Arrays.sort(out);
                    return out;
                }
            }

            public boolean nonBase(int x, int y, int z) {
                int index = this.index(x, y, z);
                if (index >= 0 && Arrays.binarySearch(this.nonBase, index) >= 0) {
                    return true;
                } else {
                    for (ChunkDecoration.Fog fog : this.fogs) {
                        if (fog.contains(x, y, z)) {
                            return true;
                        }
                    }

                    return false;
                }
            }

            public boolean ore(int x, int y, int z) {
                int index = this.index(x, y, z);
                if (index >= 0 && Arrays.binarySearch(this.ores, index) >= 0) {
                    return true;
                } else {
                    for (ChunkDecoration.Fog fog : this.fogs) {
                        if (fog.kind() == 11 && fog.contains(x, y, z)) {
                            return true;
                        }
                    }

                    return false;
                }
            }
        }
    }

    public static final class SeedWorldgen {
        public static final int MIN_Y = -64;
        public static final int HEIGHT = 384;
        public static final int MAX_Y = 319;
        public final long seed;
        public final NoiseChunkGenerator generator;
        public final NoiseConfig randomState;
        public final MultiNoiseBiomeSource biomeSource;
        public final ChunkGeneratorSettings settings;
        private final List<OreSpec> specs;
        private final PalettesFactory containers;
        private final StructureAccessor noStructures;
        private final HeightLimitView height = HeightLimitView.create(-64, 384);
        private final long zoomSeed;
        private final Map<Long, GenerationSettings> carverBiomes = new ConcurrentHashMap<>();
        private final Map<Long, short[]> storedBiomes = new ConcurrentHashMap<>();
        private final List<RegistryEntry<Biome>> biomeIds;
        private final Map<RegistryEntry<Biome>, Integer> biomeIndex = new IdentityHashMap<>();
        private static final int MIN_QUART = -16;
        private static final int QUARTS_Y = 96;
        private static final int MAX_STORED_BIOMES = 4096;
        private static final int MAX_CARVER_BIOMES = 65536;
        private final BiomeAccess biomeManager;
        private static final DynamicRegistryManager CARVER_REGISTRIES = new ImmutableImpl(
            List.of(new SimpleRegistry<>(RegistryKeys.BIOME, Lifecycle.stable()).freeze())
        );
        private static final Set<RegistryKey<Biome>> TALL_TREES = Set.of(
            BiomeKeys.JUNGLE,
            BiomeKeys.BAMBOO_JUNGLE,
            BiomeKeys.SPARSE_JUNGLE,
            BiomeKeys.OLD_GROWTH_PINE_TAIGA,
            BiomeKeys.OLD_GROWTH_SPRUCE_TAIGA,
            BiomeKeys.MANGROVE_SWAMP
        );

        private SeedWorldgen(long seed) {
            this.seed = seed;
            WrapperLookup lookup = new RegistryBuilder()
                .addRegistry(RegistryKeys.CONFIGURED_CARVER, ConfiguredCarvers::bootstrap)
                .addRegistry(RegistryKeys.PROCESSOR_LIST, StructureProcessorLists::bootstrap)
                .addRegistry(RegistryKeys.CONFIGURED_FEATURE, ConfiguredFeatures::bootstrap)
                .addRegistry(RegistryKeys.PLACED_FEATURE, PlacedFeatures::bootstrap)
                .addRegistry(RegistryKeys.BIOME, BuiltinBiomes::bootstrap)
                .addRegistry(RegistryKeys.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST, MultiNoiseBiomeSourceParameterLists::bootstrap)
                .addRegistry(RegistryKeys.NOISE_PARAMETERS, BuiltinNoiseParameters::bootstrap)
                .addRegistry(RegistryKeys.DENSITY_FUNCTION, DensityFunctions::bootstrap)
                .addRegistry(RegistryKeys.CHUNK_GENERATOR_SETTINGS, ChunkGeneratorSettings::bootstrap)
                .createWrapperLookup(DynamicRegistryManager.of(Registries.REGISTRIES));
            RegistryEntry<ChunkGeneratorSettings> settingsHolder = lookup.getOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS)
                .getOrThrow(ChunkGeneratorSettings.OVERWORLD);
            this.settings = settingsHolder.comp_349();
            this.randomState = NoiseConfig.create(this.settings, lookup.getOrThrow(RegistryKeys.NOISE_PARAMETERS), seed);
            RegistryEntry<MultiNoiseBiomeSourceParameterList> parameters = lookup.getOrThrow(RegistryKeys.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD);
            this.biomeSource = MultiNoiseBiomeSource.create(parameters);
            this.generator = new NoiseChunkGenerator(this.biomeSource, settingsHolder);
            List<RegistryEntry<Biome>> biomes = List.copyOf(this.biomeSource.getBiomes());
            List<IndexedFeatures> steps = PlacedFeatureIndexer.collectIndexedFeatures(
                biomes, holder -> this.generator.getGenerationSettings(holder).getFeatures(), true
            );
            Map<PlacedFeature, String> names = new IdentityHashMap<>();
            lookup.getOrThrow(RegistryKeys.PLACED_FEATURE)
                .streamEntries()
                .forEach(reference -> names.put(reference.comp_349(), reference.registryKey().getValue().getPath()));
            this.specs = OreSpec.derive(steps, biomes, this.generator, placed -> names.getOrDefault(placed, "?"), -64, 319);
            RegistryEntry<Biome> plains = lookup.getOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS);
            List<RegistryEntry<Biome>> ids = new ArrayList<>(biomes);
            if (!ids.contains(plains)) {
                ids.add(plains);
            }

            this.biomeIds = List.copyOf(ids);

            for (int i = 0; i < this.biomeIds.size(); i++) {
                this.biomeIndex.put(this.biomeIds.get(i), i);
            }

            this.containers = new PalettesFactory(
                PaletteProvider.forBlockStates(Block.STATE_IDS), Blocks.AIR.getDefaultState(), null, PaletteProvider.forBiomes(listIds(ids)), plains, null
            );
            this.noStructures = new StructureAccessor(emptyLevel(this.containers, this.height), new GeneratorOptions(seed, false, false), null);
            this.zoomSeed = BiomeAccess.hashSeed(seed);
            this.biomeManager = new BiomeAccess(this::storedBiome, this.zoomSeed);
        }

        public static SeedWorldgen create(long seed) {
            return new SeedWorldgen(seed);
        }

        public List<OreSpec> specs() {
            return this.specs;
        }

        public int treeAllowance(int chunkX, int chunkZ) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int x = (chunkX + dx << 4) + 8;
                    int z = (chunkZ + dz << 4) + 8;

                    for (int y = 60; y <= 130; y += 10) {
                        if (this.biomeAt(x, y, z).getKey().filter(TALL_TREES::contains).isPresent()) {
                            return GateHeights.TALL_TREE_ALLOWANCE;
                        }
                    }
                }
            }

            return GateHeights.TREE_ALLOWANCE;
        }

        public RegistryEntry<Biome> biomeAt(int x, int y, int z) {
            return this.biomeManager.getBiome(new BlockPos(x, y, z));
        }

        public RegistryEntry<Biome> storedBiome(int qx, int qy, int qz) {
            int clamped = Math.max(-16, Math.min(qy, 79));
            short[] quarts = this.storedBiomes(BiomeCoords.toChunk(qx), BiomeCoords.toChunk(qz));
            return this.biomeIds.get(quarts[((clamped - -16) * 4 + (qz & 3)) * 4 + (qx & 3)]);
        }

        private short[] storedBiomes(int chunkX, int chunkZ) {
            long key = ChunkPos.toLong(chunkX, chunkZ);
            short[] quarts = this.storedBiomes.get(key);
            if (quarts != null) {
                return quarts;
            } else {
                ProtoChunk chunk = new ProtoChunk(new ChunkPos(chunkX, chunkZ), UpgradeData.NO_UPGRADE_DATA, this.height, this.containers, null);
                return this.fillBiomes(chunk);
            }
        }

        private short[] fillBiomes(ProtoChunk chunk) {
            this.generator.populateBiomes(this.randomState, Blender.getNoBlending(), this.noStructures, chunk).join();
            chunk.setStatus(ChunkStatus.BIOMES);
            int x0 = BiomeCoords.fromBlock(chunk.getPos().getStartX());
            int z0 = BiomeCoords.fromBlock(chunk.getPos().getStartZ());
            short[] quarts = new short[1536];

            for (int qy = 0; qy < 96; qy++) {
                for (int qz = 0; qz < 4; qz++) {
                    for (int qx = 0; qx < 4; qx++) {
                        Integer id = this.biomeIndex.get(chunk.getBiomeForNoiseGen(x0 + qx, -16 + qy, z0 + qz));
                        quarts[(qy * 4 + qz) * 4 + qx] = (short)(id == null ? 0 : id);
                    }
                }
            }

            if (this.storedBiomes.size() > 4096) {
                this.storedBiomes.clear();
            }

            this.storedBiomes.put(chunk.getPos().toLong(), quarts);
            return quarts;
        }

        public ProtoChunk generateTerrain(int chunkX, int chunkZ) {
            ProtoChunk chunk = new ProtoChunk(new ChunkPos(chunkX, chunkZ), UpgradeData.NO_UPGRADE_DATA, this.height, this.containers, null);
            this.fillBiomes(chunk);
            this.generator.populateNoise(Blender.getNoBlending(), this.randomState, this.noStructures, chunk).join();
            chunk.setStatus(ChunkStatus.NOISE);
            this.generator
                .buildSurface(
                    chunk, new HeightContext(this.generator, chunk), this.randomState, this.noStructures, this.biomeManager, null, Blender.getNoBlending()
                );
            chunk.setStatus(ChunkStatus.SURFACE);
            this.carve(chunk);
            chunk.setStatus(ChunkStatus.CARVERS);
            return chunk;
        }

        public TerrainChunk terrain(int chunkX, int chunkZ) {
            return TerrainChunk.of(this.generateTerrain(chunkX, chunkZ));
        }

        public void carve(ProtoChunk chunk) {
            if (this.carverBiomes.size() > 65536) {
                this.carverBiomes.clear();
            }

            BiomeAccess carverBiomeManager = new BiomeAccess(
                (x, y, z) -> this.biomeSource.getBiome(x, y, z, this.randomState.getMultiNoiseSampler()), this.zoomSeed
            );
            ChunkRandom random = new ChunkRandom(new CheckedRandom(RandomSeed.getSeed()));
            ChunkPos pos = chunk.getPos();
            ChunkNoiseSampler noise = chunk.getOrCreateChunkNoiseSampler(c -> {
                throw new IllegalStateException("carving before the noise fill");
            });
            AquiferSampler aquifer = noise.getAquiferSampler();
            CarverContext context = new CarverContext(
                this.generator, CARVER_REGISTRIES, chunk.getHeightLimitView(), noise, this.randomState, this.settings.surfaceRule()
            );
            CarvingMask mask = chunk.getOrCreateCarvingMask();

            for (int dx = -8; dx <= 8; dx++) {
                for (int dz = -8; dz <= 8; dz++) {
                    ChunkPos from = new ChunkPos(pos.x + dx, pos.z + dz);
                    GenerationSettings biome = this.carverBiomes
                        .computeIfAbsent(
                            from.toLong(),
                            k -> this.generator
                                .getGenerationSettings(
                                    this.biomeSource
                                        .getBiome(
                                            BiomeCoords.fromBlock(from.getStartX()),
                                            0,
                                            BiomeCoords.fromBlock(from.getStartZ()),
                                            this.randomState.getMultiNoiseSampler()
                                        )
                                )
                        );
                    int index = 0;

                    for (RegistryEntry<ConfiguredCarver<?>> holder : biome.getCarversForStep()) {
                        random.setCarverSeed(this.seed + index, from.x, from.z);
                        if (holder.comp_349().shouldCarve(random)) {
                            holder.comp_349().carve(context, chunk, carverBiomeManager::getBiome, random, aquifer, from, mask);
                        }

                        index++;
                    }
                }
            }
        }

        private static IndexedIterable<RegistryEntry<Biome>> listIds(List<RegistryEntry<Biome>> list) {
            final Map<RegistryEntry<Biome>, Integer> ids = new IdentityHashMap<>();

            for (int i = 0; i < list.size(); i++) {
                ids.put(list.get(i), i);
            }

            return new IndexedIterable<RegistryEntry<Biome>>() {
                @Override
                public int getRawId(RegistryEntry<Biome> biome) {
                    Integer id = ids.get(biome);
                    return id == null ? -1 : id;
                }

                @Override
                public RegistryEntry<Biome> get(int id) {
                    return id >= 0 && id < list.size() ? list.get(id) : null;
                }

                @Override
                public int size() {
                    return list.size();
                }

                @Override
                public Iterator<RegistryEntry<Biome>> iterator() {
                    return list.iterator();
                }
            };
        }

        private static WorldAccess emptyLevel(PalettesFactory containers, HeightLimitView height) {
            ProtoChunk empty = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.NO_UPGRADE_DATA, height, containers, null);
            InvocationHandler handler = (proxy, method, args) -> {
                if (method.getDeclaringClass() == Object.class) {
                    return switch (method.getName()) {
                        case "equals" -> proxy == args[0];
                        case "hashCode" -> System.identityHashCode(proxy);
                        default -> "SeedWorldgen.emptyLevel";
                    };
                } else if (Chunk.class.isAssignableFrom(method.getReturnType()) && method.getParameterCount() == 4) {
                    return empty;
                } else if (method.isDefault()) {
                    return InvocationHandler.invokeDefault(proxy, method, args);
                } else {
                    throw new UnsupportedOperationException("structure-free level: " + method);
                }
            };
            return (WorldAccess)Proxy.newProxyInstance(WorldAccess.class.getClassLoader(), new Class[]{WorldAccess.class}, handler);
        }
    }

    public static final class ShownChunk {
        public static final int KEEP_TOP = 207;
        public final int chunkX;
        public final int chunkZ;
        private final byte[][] nibbles = new byte[24][];
        private final byte[] uniform = new byte[24];
        private final short[] terrainTop = new short[256];
        private final boolean[] iceTop = new boolean[256];
        private final short[] motionTop = new short[256];

        private ShownChunk(int chunkX, int chunkZ) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            Arrays.fill(this.terrainTop, (short)-64);
            Arrays.fill(this.motionTop, (short)-64);
        }

        public static ShownChunk of(int chunkX, int chunkZ, PalettedContainer<BlockState>[] sections) {
            ShownChunk shown = new ShownChunk(chunkX, chunkZ);

            for (int i = 0; i < 24; i++) {
                PalettedContainer<BlockState> states = i < sections.length ? sections[i] : null;
                if (states == null) {
                    shown.uniform[i] = 0;
                } else {
                    boolean keep = -64 + (i << 4) <= 207;
                    byte first = VBlock.of(states.get(0, 0, 0));
                    byte[] packed = null;

                    for (int index = 0; index < 4096; index++) {
                        int x = index & 15;
                        int y = index >> 8;
                        int z = index >> 4 & 15;
                        BlockState state = states.get(x, y, z);
                        byte kind = VBlock.of(state);
                        int top = -64 + (i << 4) + y + 1;
                        int column = x + 16 * z;
                        if (kind != 0 && state.blocksMovement() && top > shown.motionTop[column]) {
                            shown.motionTop[column] = (short)top;
                        }

                        if (isTerrain(state, kind) && top > shown.terrainTop[column]) {
                            shown.terrainTop[column] = (short)top;
                            shown.iceTop[column] = isIce(state);
                        }

                        if (keep) {
                            if (packed == null) {
                                if (kind == first) {
                                    continue;
                                }

                                packed = new byte[2048];

                                for (int before = 0; before < index; before++) {
                                    put(packed, before, first);
                                }
                            }

                            put(packed, index, kind);
                        }
                    }

                    shown.uniform[i] = keep ? first : 15;
                    shown.nibbles[i] = packed;
                }
            }

            return shown;
        }

        public static boolean isTerrain(BlockState state, byte kind) {
            if (kind == 0 || kind == 1 || kind == 2) {
                return false;
            } else if (kind != 12) {
                return true;
            } else if (!state.blocksMovement()) {
                return false;
            } else {
                String path = Registries.BLOCK.getId(state.getBlock()).getPath();
                return path.endsWith("dirt")
                    || path.equals("grass_block")
                    || path.equals("podzol")
                    || path.equals("mycelium")
                    || path.endsWith("sand")
                    || path.endsWith("sandstone")
                    || path.endsWith("terracotta")
                    || path.equals("snow_block")
                    || path.equals("packed_ice")
                    || path.equals("blue_ice")
                    || path.equals("mud")
                    || path.equals("calcite")
                    || path.equals("powder_snow")
                    || path.equals("moss_block")
                    || path.equals("clay")
                    || path.equals("dripstone_block")
                    || path.equals("magma_block")
                    || path.equals("smooth_basalt");
            }
        }

        public static boolean isIce(BlockState state) {
            return state.isOf(Blocks.PACKED_ICE) || state.isOf(Blocks.BLUE_ICE) || state.isOf(Blocks.SNOW_BLOCK);
        }

        private static void put(byte[] packed, int index, byte kind) {
            int b = index >> 1;
            packed[b] = (index & 1) == 0 ? (byte)(packed[b] & 240 | kind) : (byte)(packed[b] & 15 | kind << 4);
        }

        public byte kind(int x, int y, int z) {
            if (y >= -64 && y < 320) {
                int section = y - -64 >> 4;
                byte[] packed = this.nibbles[section];
                if (packed == null) {
                    return this.uniform[section];
                } else {
                    int index = (y & 15) << 8 | (z & 15) << 4 | x & 15;
                    int b = packed[index >> 1];
                    return (byte)((index & 1) == 0 ? b & 15 : b >> 4 & 15);
                }
            } else {
                return 0;
            }
        }

        public int terrainTop(int x, int z) {
            int column = (x & 15) + 16 * (z & 15);
            return this.iceTop[column] ? Integer.MIN_VALUE : this.terrainTop[column];
        }

        public int motionTop(int x, int z) {
            return this.motionTop[(x & 15) + 16 * (z & 15)];
        }
    }

    public static final class TerrainChunk {
        public static final int MIN_Y = -64;
        public static final int HEIGHT = 384;
        public static final int SECTIONS = 24;
        public final int chunkX;
        public final int chunkZ;
        private final byte[][] nibbles = new byte[24][];
        private final byte[] uniform = new byte[24];
        private final short[] oceanFloor = new short[256];

        private TerrainChunk(int chunkX, int chunkZ) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
        }

        public static TerrainChunk of(ProtoChunk chunk) {
            TerrainChunk terrain = new TerrainChunk(chunk.getPos().x, chunk.getPos().z);

            for (int i = 0; i < 24; i++) {
                ChunkSection section = chunk.getSection(i);
                if (section.isEmpty()) {
                    terrain.uniform[i] = 0;
                } else {
                    byte first = VBlock.of(section.getBlockState(0, 0, 0));
                    byte[] packed = null;

                    for (int index = 0; index < 4096; index++) {
                        BlockState state = section.getBlockState(index & 15, index >> 8, index >> 4 & 15);
                        byte kind = VBlock.of(state);
                        if (packed == null) {
                            if (kind == first) {
                                continue;
                            }

                            packed = new byte[2048];

                            for (int before = 0; before < index; before++) {
                                put(packed, before, first);
                            }
                        }

                        put(packed, index, kind);
                    }

                    terrain.uniform[i] = first;
                    terrain.nibbles[i] = packed;
                }
            }

            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    terrain.oceanFloor[x + 16 * z] = (short)(chunk.sampleHeightmap(Type.OCEAN_FLOOR_WG, x, z) + 1);
                }
            }

            return terrain;
        }

        private static void put(byte[] packed, int index, byte kind) {
            int b = index >> 1;
            packed[b] = (index & 1) == 0 ? (byte)(packed[b] & 240 | kind) : (byte)(packed[b] & 15 | kind << 4);
        }

        public byte kind(int x, int y, int z) {
            if (y >= -64 && y < 320) {
                int section = y - -64 >> 4;
                byte[] packed = this.nibbles[section];
                if (packed == null) {
                    return this.uniform[section];
                } else {
                    int index = (y & 15) << 8 | (z & 15) << 4 | x & 15;
                    int b = packed[index >> 1];
                    return (byte)((index & 1) == 0 ? b & 15 : b >> 4 & 15);
                }
            } else {
                return 0;
            }
        }

        public int oceanFloor(int x, int z) {
            return this.oceanFloor[(x & 15) + 16 * (z & 15)];
        }
    }

    public static final class VBlock {
        public static final byte AIR = 0;
        public static final byte WATER = 1;
        public static final byte LAVA = 2;
        public static final byte STONE = 3;
        public static final byte GRANITE = 4;
        public static final byte DIORITE = 5;
        public static final byte ANDESITE = 6;
        public static final byte TUFF = 7;
        public static final byte GRAVEL = 8;
        public static final byte DIRT = 9;
        public static final byte CLAY = 10;
        public static final byte ORE = 11;
        public static final byte OTHER = 12;
        public static final byte UNKNOWN = 15;
        public static final int FAMILY_GRANITE = 1;
        public static final int FAMILY_DIORITE = 2;
        public static final int FAMILY_ANDESITE = 4;
        public static final int FAMILY_GRAVEL = 8;
        private static volatile Map<Block, Byte> kinds;

        private VBlock() {
        }

        public static boolean isBase(byte kind) {
            return kind >= 3 && kind <= 7;
        }

        public static boolean isOpen(byte kind) {
            return kind == 0 || kind == 1 || kind == 2;
        }

        public static int familyBit(byte kind) {
            return switch (kind) {
                case 4 -> 1;
                case 5 -> 2;
                case 6 -> 4;
                default -> 0;
                case 8 -> 8;
            };
        }

        public static Block familyBlock(byte kind) {
            return switch (kind) {
                case 4 -> Blocks.GRANITE;
                case 5 -> Blocks.DIORITE;
                case 6 -> Blocks.ANDESITE;
                default -> throw new IllegalArgumentException("not a blob kind: " + kind);
                case 8 -> Blocks.GRAVEL;
            };
        }

        public static byte of(BlockState state) {
            if (state.isAir()) {
                return 0;
            } else {
                Byte kind = kinds().get(state.getBlock());
                return kind != null ? kind : 12;
            }
        }

        private static Map<Block, Byte> kinds() {
            Map<Block, Byte> map = kinds;
            if (map != null) {
                return map;
            } else {
                Map<Block, Byte> var5 = new IdentityHashMap();
                var5.put(Blocks.STONE, (byte)3);
                var5.put(Blocks.DEEPSLATE, (byte)3);
                var5.put(Blocks.GRANITE, (byte)4);
                var5.put(Blocks.DIORITE, (byte)5);
                var5.put(Blocks.ANDESITE, (byte)6);
                var5.put(Blocks.TUFF, (byte)7);
                var5.put(Blocks.GRAVEL, (byte)8);
                var5.put(Blocks.DIRT, (byte)9);
                var5.put(Blocks.CLAY, (byte)10);
                var5.put(Blocks.WATER, (byte)1);
                var5.put(Blocks.LAVA, (byte)2);

                for (Block ore : new Block[]{
                    Blocks.COAL_ORE,
                    Blocks.DEEPSLATE_COAL_ORE,
                    Blocks.IRON_ORE,
                    Blocks.DEEPSLATE_IRON_ORE,
                    Blocks.COPPER_ORE,
                    Blocks.DEEPSLATE_COPPER_ORE,
                    Blocks.GOLD_ORE,
                    Blocks.DEEPSLATE_GOLD_ORE,
                    Blocks.REDSTONE_ORE,
                    Blocks.DEEPSLATE_REDSTONE_ORE,
                    Blocks.LAPIS_ORE,
                    Blocks.DEEPSLATE_LAPIS_ORE,
                    Blocks.DIAMOND_ORE,
                    Blocks.DEEPSLATE_DIAMOND_ORE,
                    Blocks.EMERALD_ORE,
                    Blocks.DEEPSLATE_EMERALD_ORE,
                    Blocks.RAW_IRON_BLOCK,
                    Blocks.RAW_COPPER_BLOCK,
                    Blocks.INFESTED_STONE,
                    Blocks.INFESTED_DEEPSLATE
                }) {
                    var5.put(ore, (byte)11);
                }

                kinds = var5;
                return var5;
            }
        }
    }

    public static final class VanillaBand {
        public static final int MIN_Y = -16;
        public static final int MAX_Y = 63;
        public static final int LAYERS = 80;
        private static final int MAX_CHUNKS = 4;
        private static final int MAX_POSSIBLE = 10;
        private static final int[][][] PERMUTATIONS = permutations(4);
        public final int chunkX;
        public final int chunkZ;
        private final byte[] cells;

        private VanillaBand(int chunkX, int chunkZ, byte[] cells) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.cells = cells;
        }

        private static int index(int x, int y, int z) {
            return y - -16 << 8 | (z & 15) << 4 | x & 15;
        }

        public static boolean inBand(int y) {
            return y >= -16 && y <= 63;
        }

        public byte certain(int x, int y, int z) {
            return (byte)(this.cells[index(x, y, z)] & 15);
        }

        public int families(int x, int y, int z) {
            return this.cells[index(x, y, z)] >> 4 & 15;
        }

        public static VanillaBand of(TerrainChunk terrain, ChunkDecoration[] around, DecorationOrder order) {
            byte[] cells = new byte[20480];
            List<short[]> sequences = new ArrayList<>(9);
            long[] writers = new long[9];
            int x0 = terrain.chunkX << 4;
            int z0 = terrain.chunkZ << 4;

            for (int y = -16; y <= 63; y++) {
                for (int z = z0; z < z0 + 16; z++) {
                    for (int x = x0; x < x0 + 16; x++) {
                        byte model = terrain.kind(x, y, z);
                        sequences.clear();
                        long key = BlockPos.asLong(x, y, z);

                        for (ChunkDecoration decoration : around) {
                            if (decoration != null) {
                                short[] sequence = sequence(decoration, key, x, y, z);
                                if (sequence != null) {
                                    writers[sequences.size()] = ChunkPos.toLong(decoration.chunkX, decoration.chunkZ);
                                    sequences.add(sequence);
                                }
                            }
                        }

                        cells[index(x, y, z)] = play(model, sequences, writers, order);
                    }
                }
            }

            return new VanillaBand(terrain.chunkX, terrain.chunkZ, cells);
        }

        private static short[] sequence(ChunkDecoration decoration, long key, int x, int y, int z) {
            int index = decoration.find(key);
            int count = index >= 0 ? decoration.writeCount(index) : 0;
            List<ChunkDecoration.Fog> fogs = null;

            for (ChunkDecoration.Fog fog : decoration.fogs()) {
                if (fog.contains(x, y, z)) {
                    if (fogs == null) {
                        fogs = new ArrayList<>(2);
                    }

                    fogs.add(fog);
                }
            }

            if (count == 0 && fogs == null) {
                return null;
            } else {
                short[] out = new short[count + (fogs == null ? 0 : fogs.size())];

                for (int n = 0; n < count; n++) {
                    out[n] = decoration.write(index, n);
                }

                if (fogs != null) {
                    int at = count;

                    for (ChunkDecoration.Fog fogx : fogs) {
                        out[at++] = ChunkDecoration.pack(fogx.order(), fogx.kind(), true);
                    }

                    Arrays.sort(out, 0, out.length);
                }

                return out;
            }
        }

        private static byte play(byte model, List<short[]> sequences, long[] writers, DecorationOrder known) {
            if (sequences.isEmpty()) {
                return (byte)(VBlock.familyBit(model) << 4 | model);
            } else {
                int possible = 0;

                for (short[] sequence : sequences) {
                    for (short write : sequence) {
                        if (ChunkDecoration.possible(write)) {
                            possible++;
                        }
                    }
                }

                if (sequences.size() <= 4 && possible <= 10) {
                    int ends = 0;

                    for (int[] order : PERMUTATIONS[sequences.size()]) {
                        if (known == null || fits(order, writers, known)) {
                            for (int choice = 0; choice < 1 << possible; choice++) {
                                byte state = model;
                                int bit = 0;

                                for (int c : order) {
                                    for (short writex : sequences.get(c)) {
                                        boolean taken = true;
                                        if (ChunkDecoration.possible(writex)) {
                                            taken = (choice >> bit++ & 1) != 0;
                                        }

                                        if (taken && VBlock.isBase(state)) {
                                            state = ChunkDecoration.kind(writex);
                                        }
                                    }
                                }

                                ends |= 1 << state;
                            }
                        }
                    }

                    if (ends == 0) {
                        return play(model, sequences, writers, null);
                    } else {
                        int families = 0;

                        for (byte kind = 0; kind < 16; kind++) {
                            if ((ends >> kind & 1) != 0) {
                                families |= VBlock.familyBit(kind);
                            }
                        }

                        byte certain = Integer.bitCount(ends) == 1 ? (byte)Integer.numberOfTrailingZeros(ends) : 15;
                        return (byte)(families << 4 | certain);
                    }
                } else {
                    int families = VBlock.familyBit(model);

                    for (short[] sequence : sequences) {
                        for (short writex : sequence) {
                            families |= VBlock.familyBit(ChunkDecoration.kind(writex));
                        }
                    }

                    return (byte)(families << 4 | 15);
                }
            }
        }

        private static boolean fits(int[] order, long[] writers, DecorationOrder known) {
            for (int i = 0; i < order.length; i++) {
                for (int j = i + 1; j < order.length; j++) {
                    if (known.after(writers[order[i]], writers[order[j]])) {
                        return false;
                    }
                }
            }

            return true;
        }

        private static int[][][] permutations(int max) {
            int[][][] all = new int[max + 1][][];

            for (int n = 0; n <= max; n++) {
                List<int[]> list = new ArrayList<>();
                permute(new int[n], new boolean[n], 0, list);
                all[n] = list.toArray(new int[0][]);
            }

            return all;
        }

        private static void permute(int[] current, boolean[] used, int depth, List<int[]> out) {
            if (depth == current.length) {
                out.add((int[])current.clone());
            } else {
                for (int i = 0; i < current.length; i++) {
                    if (!used[i]) {
                        used[i] = true;
                        current[depth] = i;
                        permute(current, used, depth + 1, out);
                        used[i] = false;
                    }
                }
            }
        }
    }

    public static final class WgRandom {
        private long lo;
        private long hi;

        public WgRandom() {
        }

        private WgRandom(long lo, long hi) {
            this.lo = lo;
            this.hi = hi;
        }

        public WgRandom copy() {
            return new WgRandom(this.lo, this.hi);
        }

        public boolean sameState(WgRandom other) {
            return this.lo == other.lo && this.hi == other.hi;
        }

        public long stateHash() {
            return this.lo * 31L + this.hi;
        }

        private static long mix(long l) {
            l = (l ^ l >>> 30) * -4658895280553007687L;
            l = (l ^ l >>> 27) * -7723592293110705685L;
            return l ^ l >>> 31;
        }

        public void setSeed(long seed) {
            long m = seed ^ 7640891576956012809L;
            long n = m + -7046029254386353131L;
            this.lo = mix(m);
            this.hi = mix(n);
            if ((this.lo | this.hi) == 0L) {
                this.lo = -7046029254386353131L;
                this.hi = 7640891576956012809L;
            }
        }

        private long step() {
            long l = this.lo;
            long m = this.hi;
            long n = Long.rotateLeft(l + m, 17) + l;
            m ^= l;
            this.lo = Long.rotateLeft(l, 49) ^ m ^ m << 21;
            this.hi = Long.rotateLeft(m, 28);
            return n;
        }

        public void skip(int steps) {
            for (int i = 0; i < steps; i++) {
                this.step();
            }
        }

        public int next(int bits) {
            return (int)(this.step() >>> 64 - bits);
        }

        public int nextInt(int bound) {
            if ((bound & bound - 1) == 0) {
                return (int)((long)bound * this.next(31) >> 31);
            } else {
                int j;
                int k;
                do {
                    j = this.next(31);
                    k = j % bound;
                } while (j - k + (bound - 1) < 0);

                return k;
            }
        }

        public int between(int min, int max) {
            return this.nextInt(max - min + 1) + min;
        }

        public long nextLong() {
            int i = this.next(32);
            int j = this.next(32);
            return ((long)i << 32) + j;
        }

        public float nextFloat() {
            return this.next(24) * 5.9604645E-8F;
        }

        public double nextDouble() {
            int i = this.next(26);
            int j = this.next(27);
            return (((long)i << 27) + j) * 1.110223E-16F;
        }

        public long setDecorationSeed(long worldSeed, int blockX, int blockZ) {
            this.setSeed(worldSeed);
            long m = this.nextLong() | 1L;
            long n = this.nextLong() | 1L;
            long seed = blockX * m + blockZ * n ^ worldSeed;
            this.setSeed(seed);
            return seed;
        }

        public void setFeatureSeed(long decorationSeed, int index, int step) {
            this.setSeed(decorationSeed + index + 10000L * step);
        }
    }
}
