package shama.addon.util;

import java.util.function.LongConsumer;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos.Mutable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.LightType;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.chunk.light.ChunkLightingView;
import net.minecraft.world.dimension.DimensionTypes;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.BitSet;
import java.util.Iterator;
import net.minecraft.block.Block;
import net.minecraft.network.packet.s2c.play.LightData;
import net.minecraft.world.chunk.light.LightingProvider;

/** Amethyst geode scanning from the old client, used by geode-finder++ amethyst bypass: the light-pattern reader for geodes hidden by anti-xray, the glow scan, and a loaded-chunk check. */
public final class Geodes {
    private Geodes() {
    }

    public static final class AmethystLight {
        public static final int SMALL_BUD = 1;
        public static final int MEDIUM_BUD = 2;
        public static final int LARGE_BUD = 4;
        public static final int CLUSTER = 5;
        private static final Direction[] SIDES = Direction.values();

        private AmethystLight() {
        }

        public static void scan(ClientWorld level, WorldChunk chunk, AmethystLight.Sink out) {
            ChunkSection[] sections = chunk.getSectionArray();
            int minSectionY = chunk.getBottomSectionCoord();
            ChunkPos pos = chunk.getPos();
            Mutable cursor = new Mutable();

            for (int i = 0; i < sections.length; i++) {
                ChunkSection section = sections[i];
                if (section != null && !section.isEmpty() && section.getBlockStateContainer().hasAny(AmethystLight::isLining)) {
                    int baseY = (minSectionY + i) * 16;

                    for (int y = 0; y < 16; y++) {
                        for (int z = 0; z < 16; z++) {
                            for (int x = 0; x < 16; x++) {
                                if (section.getBlockState(x, y, z).getLuminance() <= 0) {
                                    cursor.set(pos.getStartX() + x, baseY + y, pos.getStartZ() + z);
                                    int light = level.getLightLevel(LightType.BLOCK, cursor);
                                    if (isGrowthLight(light) && touchesLining(level, cursor) && isLocalMaximum(level, cursor, light)) {
                                        out.accept(cursor.asLong(), light);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        public static void scanSources(ClientWorld level, WorldChunk chunk, AmethystLight.Sink out) {
            ChunkSection[] sections = chunk.getSectionArray();
            int minSectionY = chunk.getBottomSectionCoord();
            ChunkPos pos = chunk.getPos();
            AmethystLight.LightCache light = new AmethystLight.LightCache(level, pos.x, pos.z, minSectionY, sections.length);
            Mutable cursor = new Mutable();

            for (int i = 0; i < sections.length; i++) {
                ChunkSection section = sections[i];
                if (section != null && !section.isEmpty() && !light.quiet(i) && section.getBlockStateContainer().hasAny(AmethystLight::isLining)) {
                    int baseY = (minSectionY + i) * 16;

                    for (int y = 0; y < 16; y++) {
                        for (int z = 0; z < 16; z++) {
                            for (int x = 0; x < 16; x++) {
                                BlockState state = section.getBlockState(x, y, z);
                                if (state.getLuminance() <= 0) {
                                    int wx = pos.getStartX() + x;
                                    int wy = baseY + y;
                                    int wz = pos.getStartZ() + z;
                                    int value = light.get(wx, wy, wz);
                                    int brightest = light.brightestAround(wx, wy, wz);
                                    int source;
                                    if (value == 0) {
                                        if (brightest != 4 && brightest != 3 || !isOpen(state)) {
                                            continue;
                                        }

                                        cursor.set(wx, wy, wz);
                                        if (!touchesLining(level, cursor) || !litOpening(level, light, cursor, brightest)) {
                                            continue;
                                        }

                                        source = brightest == 4 ? 5 : 4;
                                    } else {
                                        if (!isGrowthLight(value) || brightest >= value) {
                                            continue;
                                        }

                                        cursor.set(wx, wy, wz);
                                        if (!touchesLining(level, cursor) || value == 4 && besideDarkOpening(level, light, cursor)) {
                                            continue;
                                        }

                                        source = value;
                                    }

                                    out.accept(cursor.asLong(), source);
                                }
                            }
                        }
                    }
                }
            }
        }

        private static boolean litOpening(ClientWorld level, AmethystLight.LightCache light, BlockPos pos, int brightest) {
            Mutable next = new Mutable();

            for (Direction direction : SIDES) {
                next.set(pos, direction);
                if (light.get(next.getX(), next.getY(), next.getZ()) == brightest && isOpen(level.getBlockState(next))) {
                    return true;
                }
            }

            return false;
        }

        private static boolean besideDarkOpening(ClientWorld level, AmethystLight.LightCache light, BlockPos pos) {
            Mutable next = new Mutable();

            for (Direction direction : SIDES) {
                next.set(pos, direction);
                if (light.get(next.getX(), next.getY(), next.getZ()) == 0) {
                    BlockState state = level.getBlockState(next);
                    if (isOpen(state) && !state.isOf(Blocks.VOID_AIR)) {
                        return true;
                    }
                }
            }

            return false;
        }

        private static boolean isOpen(BlockState state) {
            return state.isAir() || state.isOf(Blocks.AMETHYST_CLUSTER) || state.isOf(Blocks.WATER);
        }

        public static boolean isGrowthLight(int light) {
            return light == 1 || light == 2 || light == 4 || light == 5;
        }

        public static boolean touchesLining(ClientWorld level, BlockPos pos) {
            for (Direction direction : SIDES) {
                if (isLining(level.getBlockState(pos.offset(direction)))) {
                    return true;
                }
            }

            return false;
        }

        public static boolean isLining(BlockState state) {
            return state.isOf(Blocks.AMETHYST_BLOCK) || state.isOf(Blocks.BUDDING_AMETHYST);
        }

        private static boolean isLocalMaximum(ClientWorld level, BlockPos pos, int light) {
            for (Direction direction : SIDES) {
                if (level.getLightLevel(LightType.BLOCK, pos.offset(direction)) >= light) {
                    return false;
                }
            }

            return true;
        }
        private static final class LightCache {
            private final ChunkLightingView listener;
            private final int chunkX;
            private final int chunkZ;
            private final int minSectionY;
            private final int sectionCount;
            private final ChunkNibbleArray[] layers;
            private final boolean[] fetched;

            private LightCache(ClientWorld level, int chunkX, int chunkZ, int minSectionY, int sectionCount) {
                this.listener = level.getLightingProvider().get(LightType.BLOCK);
                this.chunkX = chunkX;
                this.chunkZ = chunkZ;
                this.minSectionY = minSectionY - 1;
                this.sectionCount = sectionCount + 2;
                this.layers = new ChunkNibbleArray[9 * this.sectionCount];
                this.fetched = new boolean[this.layers.length];
            }

            private ChunkNibbleArray layer(int dx, int dz, int section) {
                int slot = ((dx + 1) * 3 + dz + 1) * this.sectionCount + section;
                if (!this.fetched[slot]) {
                    this.fetched[slot] = true;
                    ChunkNibbleArray data = this.listener.getLightSection(ChunkSectionPos.from(this.chunkX + dx, this.minSectionY + section, this.chunkZ + dz));
                    this.layers[slot] = data != null && !data.isUninitialized() ? data : null;
                }

                return this.layers[slot];
            }

            public int get(int x, int y, int z) {
                int dx = (x >> 4) - this.chunkX;
                int dz = (z >> 4) - this.chunkZ;
                int section = (y >> 4) - this.minSectionY;
                if (dx >= -1 && dx <= 1 && dz >= -1 && dz <= 1 && section >= 0 && section < this.sectionCount) {
                    ChunkNibbleArray data = this.layer(dx, dz, section);
                    return data == null ? 0 : data.get(x & 15, y & 15, z & 15);
                } else {
                    return 0;
                }
            }

            public int brightestAround(int x, int y, int z) {
                int best = this.get(x + 1, y, z);
                best = Math.max(best, this.get(x - 1, y, z));
                best = Math.max(best, this.get(x, y + 1, z));
                best = Math.max(best, this.get(x, y - 1, z));
                best = Math.max(best, this.get(x, y, z + 1));
                return Math.max(best, this.get(x, y, z - 1));
            }

            public boolean quiet(int sectionIndex) {
                int section = sectionIndex + 1;
                return this.layer(0, 0, section) == null
                    && this.layer(0, 0, section - 1) == null
                    && this.layer(0, 0, section + 1) == null
                    && this.layer(-1, 0, section) == null
                    && this.layer(1, 0, section) == null
                    && this.layer(0, -1, section) == null
                    && this.layer(0, 1, section) == null;
            }
        }

        @FunctionalInterface
        public interface Sink {
            public void accept(long var1, int var3);
        }
    }

    public static final class GeodeGlowScan {
        public static final int MIN_Y = -58;
        public static final int MAX_Y = 30;
        private static final int EDGE_LIGHT = 4;
        private static final int LOW_SECTION = -4;
        private static final int HIGH_SECTION = 1;
        private static final int FIRST_CACHED = -5;
        private static final int CACHED = 8;
        private static final Direction[] SIDES = Direction.values();
        private final ChunkNibbleArray[] layers = new ChunkNibbleArray[72];
        private final Mutable cursor = new Mutable();
        private int chunkX;
        private int chunkZ;

        public int scan(ClientWorld level, WorldChunk chunk, LongConsumer hit) {
            this.chunkX = chunk.getPos().x;
            this.chunkZ = chunk.getPos().z;
            if (!this.cacheLight(level)) {
                return 0;
            } else {
                ChunkSection[] sections = chunk.getSectionArray();
                int minX = this.chunkX << 4;
                int minZ = this.chunkZ << 4;
                int count = 0;

                for (int sy = -4; sy <= 1; sy++) {
                    int index = chunk.sectionCoordToIndex(sy);
                    if (index >= 0 && index < sections.length && sections[index] != null && this.nearLight(sy)) {
                        ChunkSection section = sections[index];
                        int from = Math.max(-58, sy << 4);
                        int to = Math.min(30, (sy << 4) + 15);

                        for (int y = from; y <= to; y++) {
                            for (int z = 0; z < 16; z++) {
                                for (int x = 0; x < 16; x++) {
                                    if (open(section.getBlockState(x, y & 15, z))) {
                                        int wx = minX + x;
                                        int wz = minZ + z;
                                        if (this.lightAt(wx, y, wz) == 0 && this.edge(level, wx, y, wz)) {
                                            count++;
                                            if (hit != null) {
                                                hit.accept(BlockPos.asLong(wx, y, wz));
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                return count;
            }
        }

        private boolean cacheLight(ClientWorld level) {
            ChunkLightingView light = level.getLightingProvider().get(LightType.BLOCK);
            boolean any = false;

            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int s = 0; s < 8; s++) {
                        ChunkNibbleArray layer = light.getLightSection(ChunkSectionPos.from(this.chunkX + dx, -5 + s, this.chunkZ + dz));
                        if (layer != null && layer.isUninitialized()) {
                            layer = null;
                        }

                        this.layers[slot(dx, dz, s)] = layer;
                        any |= layer != null;
                    }
                }
            }

            return any;
        }

        private boolean nearLight(int sy) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int s = sy - 1; s <= sy + 1; s++) {
                        if (this.layers[slot(dx, dz, s - -5)] != null) {
                            return true;
                        }
                    }
                }
            }

            return false;
        }

        private boolean edge(ClientWorld level, int x, int y, int z) {
            boolean litOpening = false;
            int brightest = 0;

            for (Direction side : SIDES) {
                int nx = x + side.getOffsetX();
                int ny = y + side.getOffsetY();
                int nz = z + side.getOffsetZ();
                int value = this.lightAt(nx, ny, nz);
                if (value > 4) {
                    return false;
                }

                brightest = Math.max(brightest, value);
                if (value == 4 && !litOpening && open(level.getBlockState(this.cursor.set(nx, ny, nz)))) {
                    litOpening = true;
                }
            }

            return brightest == 4 && litOpening;
        }

        private int lightAt(int x, int y, int z) {
            int s = (y >> 4) - -5;
            if (s >= 0 && s < 8) {
                ChunkNibbleArray layer = this.layers[slot((x >> 4) - this.chunkX, (z >> 4) - this.chunkZ, s)];
                return layer == null ? 0 : layer.get(x & 15, y & 15, z & 15);
            } else {
                return 0;
            }
        }

        private static int slot(int dx, int dz, int s) {
            return ((dx + 1) * 3 + dz + 1) * 8 + s;
        }

        private static boolean open(BlockState state) {
            return state.isAir() || state.isOf(Blocks.AMETHYST_CLUSTER);
        }
    }

    public static final class LevelUtil {
        private LevelUtil() {
        }

        public static boolean isOverworld(ClientWorld level) {
            return level.getRegistryKey() == World.OVERWORLD || level.getDimensionEntry().matchesKey(DimensionTypes.OVERWORLD);
        }

        public static boolean isLoaded(ClientWorld level, int chunkX, int chunkZ) {
            return level.getChunkManager().isChunkLoaded(chunkX, chunkZ);
        }
    }

    public static final class HiddenAmethyst {
        private static final int TOP_SECTION = 2;
        private static final int RING_LIGHT = 4;
        private static final int CLUSTER_LIGHT = 5;
        private static final int BRIGHT_NEIGHBOUR = 2;
        private static final int UNKNOWN_BLOCKER = 15;
        private static final Direction[] SIDES = Direction.values();
        private static final BlockState VOID = Blocks.VOID_AIR.getDefaultState();

        private HiddenAmethyst() {
        }

        public static HiddenAmethyst.Reading read(ClientWorld level, WorldChunk chunk, ServerBlockLight light, Boolean hiddenSolids) {
            int minSection = chunk.getBottomSectionCoord();
            int topSection = Math.min(2, chunk.getTopSectionCoord());
            if (topSection < minSection) {
                return HiddenAmethyst.Reading.NONE;
            } else {
                boolean[] own = geodeSections(chunk, minSection, topSection);
                boolean found = false;

                for (boolean section : own) {
                    found |= section;
                }

                return !found ? HiddenAmethyst.Reading.NONE : new HiddenAmethyst.Scan(level, chunk, light, hiddenSolids).run(own, minSection, topSection);
            }
        }

        private static boolean[] geodeSections(WorldChunk chunk, int minSection, int topSection) {
            boolean[] out = new boolean[topSection - minSection + 1];
            if (chunk == null) {
                return out;
            } else {
                ChunkSection[] sections = chunk.getSectionArray();

                for (int sectionY = minSection; sectionY <= topSection; sectionY++) {
                    ChunkSection section = sections[chunk.sectionCoordToIndex(sectionY)];
                    out[sectionY - minSection] = section != null && !section.isEmpty() && section.hasAny(HiddenAmethyst::isAmethyst);
                }

                return out;
            }
        }

        private static boolean isLining(BlockState state) {
            Block block = state.getBlock();
            return block == Blocks.AMETHYST_BLOCK || block == Blocks.BUDDING_AMETHYST;
        }

        private static boolean isCrystal(BlockState state) {
            Block block = state.getBlock();
            return block == Blocks.SMALL_AMETHYST_BUD
                || block == Blocks.MEDIUM_AMETHYST_BUD
                || block == Blocks.LARGE_AMETHYST_BUD
                || block == Blocks.AMETHYST_CLUSTER;
        }

        private static boolean isAmethyst(BlockState state) {
            return isLining(state) || isCrystal(state);
        }

        private static boolean isOpen(BlockState state) {
            return state.isAir() && state != VOID || state.isOf(Blocks.WATER);
        }

        private static boolean isGrowthLight(int light) {
            return light == 1 || light == 2 || light == 4 || light == 5;
        }
        public record Reading(int buds, int clusters, int darkVotes, int glowVotes) {
            public static final HiddenAmethyst.Reading NONE = new HiddenAmethyst.Reading(0, 0, 0, 0);
        }
        private static final class Scan {
            private final WorldChunk[] chunks = new WorldChunk[9];
            private final ServerBlockLight.Column[] columns = new ServerBlockLight.Column[9];
            private final int chunkX;
            private final int chunkZ;
            private final ClientWorld level;
            private final boolean solidsPass;
            private final boolean solidRing;
            private final Long2ByteOpenHashMap darkClusters = new Long2ByteOpenHashMap();

            private Scan(ClientWorld level, WorldChunk chunk, ServerBlockLight light, Boolean hiddenSolids) {
                this.level = level;
                this.chunkX = chunk.getPos().x;
                this.chunkZ = chunk.getPos().z;
                this.solidsPass = Boolean.TRUE.equals(hiddenSolids);
                this.solidRing = !Boolean.FALSE.equals(hiddenSolids);

                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int slot = (dx + 1) * 3 + dz + 1;
                        this.chunks[slot] = dx == 0 && dz == 0 ? chunk : level.getChunkManager().getWorldChunk(this.chunkX + dx, this.chunkZ + dz, false);
                        this.columns[slot] = light.column(level, this.chunkX + dx, this.chunkZ + dz);
                    }
                }

                this.darkClusters.defaultReturnValue((byte)-1);
            }

            private HiddenAmethyst.Reading run(boolean[] own, int minSection, int topSection) {
                boolean[][] sides = new boolean[][]{
                    HiddenAmethyst.geodeSections(this.chunks[this.slot(1, 0)], minSection, topSection),
                    HiddenAmethyst.geodeSections(this.chunks[this.slot(-1, 0)], minSection, topSection),
                    HiddenAmethyst.geodeSections(this.chunks[this.slot(0, 1)], minSection, topSection),
                    HiddenAmethyst.geodeSections(this.chunks[this.slot(0, -1)], minSection, topSection)
                };
                int buds = 0;
                int clusters = 0;
                int darkVotes = 0;
                int glowVotes = 0;
                int minX = this.chunkX << 4;
                int minZ = this.chunkZ << 4;

                for (int sectionY = minSection; sectionY <= topSection; sectionY++) {
                    int index = sectionY - minSection;
                    boolean near = own[index] || index > 0 && own[index - 1] || index + 1 < own.length && own[index + 1];

                    for (boolean[] side : sides) {
                        near |= side[index];
                    }

                    if (near) {
                        int baseY = sectionY << 4;

                        for (int y = baseY; y < baseY + 16; y++) {
                            for (int z = minZ; z < minZ + 16; z++) {
                                for (int x = minX; x < minX + 16; x++) {
                                    BlockState state = this.state(x, y, z);
                                    if (!HiddenAmethyst.isCrystal(state)) {
                                        int value = this.light(x, y, z);
                                        if (value == 0) {
                                            if (this.brightestStored(x, y, z) >= 2 && this.darkCandidate(x, y, z, state)) {
                                                if (this.darkNextToGlow(x, y, z, state)) {
                                                    darkVotes++;
                                                }

                                                if (this.darkCluster(x, y, z)) {
                                                    clusters++;
                                                }
                                            }
                                        } else if (value >= 0
                                            && this.passesLight(x, y, z, state, value)
                                            && this.touchesLining(x, y, z)
                                            && value >= this.brightestAround(x, y, z)
                                            && (value != 4 || !this.besideDarkCluster(x, y, z) && (!this.solidRing || !this.besideDarkSolid(x, y, z)))
                                            && HiddenAmethyst.isGrowthLight(value)
                                            && this.fadesEvenly(x, y, z, value)) {
                                            if (value == 5) {
                                                glowVotes++;
                                                clusters++;
                                            } else {
                                                buds++;
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                return new HiddenAmethyst.Reading(buds, clusters, darkVotes, glowVotes);
            }

            private int slot(int dx, int dz) {
                return (dx + 1) * 3 + dz + 1;
            }

            private int slotOf(int x, int z) {
                int dx = (x >> 4) - this.chunkX;
                int dz = (z >> 4) - this.chunkZ;
                return dx >= -1 && dx <= 1 && dz >= -1 && dz <= 1 ? this.slot(dx, dz) : -1;
            }

            private BlockState state(int x, int y, int z) {
                if (this.level.isOutOfHeightLimit(y)) {
                    return HiddenAmethyst.VOID;
                } else {
                    int slot = this.slotOf(x, z);
                    if (slot < 0) {
                        return this.level.getBlockState(new BlockPos(x, y, z));
                    } else {
                        WorldChunk chunk = this.chunks[slot];
                        if (chunk == null) {
                            return HiddenAmethyst.VOID;
                        } else {
                            ChunkSection section = chunk.getSectionArray()[chunk.getSectionIndex(y)];
                            return section == null ? HiddenAmethyst.VOID : section.getBlockState(x & 15, y & 15, z & 15);
                        }
                    }
                }
            }

            private int light(int x, int y, int z) {
                int slot = this.slotOf(x, z);
                ServerBlockLight.Column column = slot < 0 ? null : this.columns[slot];
                return column == null ? -1 : column.get(x, y, z);
            }

            private boolean touchesLining(int x, int y, int z) {
                for (Direction side : HiddenAmethyst.SIDES) {
                    if (HiddenAmethyst.isLining(this.state(x + side.getOffsetX(), y + side.getOffsetY(), z + side.getOffsetZ()))) {
                        return true;
                    }
                }

                return false;
            }

            private boolean hiddenSolid(int x, int y, int z, BlockState state) {
                return state != HiddenAmethyst.VOID
                    && !HiddenAmethyst.isOpen(state)
                    && !HiddenAmethyst.isAmethyst(state)
                    && state.getLuminance() == 0
                    && this.touchesLining(x, y, z);
            }

            private boolean solidPasses(int x, int y, int z, BlockState state) {
                return this.solidsPass && this.hiddenSolid(x, y, z, state);
            }

            private boolean passesLight(int x, int y, int z, BlockState state, int value) {
                return HiddenAmethyst.isOpen(state) || value > 0 && this.solidPasses(x, y, z, state);
            }

            private boolean passesLight(int x, int y, int z) {
                BlockState state = this.state(x, y, z);
                return HiddenAmethyst.isOpen(state) || this.solidPasses(x, y, z, state) && this.light(x, y, z) > 0;
            }

            private boolean darkCandidate(int x, int y, int z, BlockState state) {
                return (HiddenAmethyst.isOpen(state) || this.solidPasses(x, y, z, state)) && this.touchesLining(x, y, z);
            }

            private boolean darkNextToGlow(int x, int y, int z, BlockState state) {
                if (HiddenAmethyst.isOpen(state) && this.light(x, y, z) == 0) {
                    for (Direction side : HiddenAmethyst.SIDES) {
                        int nx = x + side.getOffsetX();
                        int ny = y + side.getOffsetY();
                        int nz = z + side.getOffsetZ();
                        if (this.passesLight(nx, ny, nz) && this.light(nx, ny, nz) >= 2) {
                            return true;
                        }
                    }

                    return false;
                } else {
                    return false;
                }
            }

            private boolean countsAsNeighbour(int x, int y, int z) {
                return this.passesLight(x, y, z) && !this.darkNextToGlow(x, y, z, this.state(x, y, z));
            }

            private boolean darkCluster(int x, int y, int z) {
                long key = BlockPos.asLong(x, y, z);
                byte known = this.darkClusters.get(key);
                if (known >= 0) {
                    return known == 1;
                } else {
                    boolean cluster = false;
                    BlockState state = this.state(x, y, z);
                    if (this.light(x, y, z) == 0 && this.darkCandidate(x, y, z, state)) {
                        int strong = 0;
                        boolean weak = false;

                        for (Direction side : HiddenAmethyst.SIDES) {
                            int nx = x + side.getOffsetX();
                            int ny = y + side.getOffsetY();
                            int nz = z + side.getOffsetZ();
                            if (this.countsAsNeighbour(nx, ny, nz)) {
                                int around = this.light(nx, ny, nz);
                                if (around != -1) {
                                    if (around >= 4) {
                                        strong++;
                                    } else {
                                        weak = true;
                                    }
                                }
                            }
                        }

                        cluster = !weak && strong >= (HiddenAmethyst.isOpen(state) ? 1 : 2);
                    }

                    this.darkClusters.put(key, (byte)(cluster ? 1 : 0));
                    return cluster;
                }
            }

            private boolean besideDarkCluster(int x, int y, int z) {
                for (Direction side : HiddenAmethyst.SIDES) {
                    if (this.darkCluster(x + side.getOffsetX(), y + side.getOffsetY(), z + side.getOffsetZ())) {
                        return true;
                    }
                }

                return false;
            }

            private boolean besideDarkSolid(int x, int y, int z) {
                for (Direction side : HiddenAmethyst.SIDES) {
                    int nx = x + side.getOffsetX();
                    int ny = y + side.getOffsetY();
                    int nz = z + side.getOffsetZ();
                    if (this.light(nx, ny, nz) == 0 && this.hiddenSolid(nx, ny, nz, this.state(nx, ny, nz))) {
                        return true;
                    }
                }

                return false;
            }

            private int seenLight(int x, int y, int z) {
                int value = this.light(x, y, z);
                if (value != -1) {
                    return value;
                } else {
                    BlockState state = this.state(x, y, z);
                    boolean blocks = state != HiddenAmethyst.VOID
                        && !HiddenAmethyst.isOpen(state)
                        && !this.solidPasses(x, y, z, state)
                        && state.getLuminance() == 0;
                    return blocks ? 0 : 15;
                }
            }

            private int brightestStored(int x, int y, int z) {
                int best = -1;

                for (Direction side : HiddenAmethyst.SIDES) {
                    best = Math.max(best, this.light(x + side.getOffsetX(), y + side.getOffsetY(), z + side.getOffsetZ()));
                }

                return best;
            }

            private int brightestAround(int x, int y, int z) {
                int best = 0;

                for (Direction side : HiddenAmethyst.SIDES) {
                    best = Math.max(best, this.seenLight(x + side.getOffsetX(), y + side.getOffsetY(), z + side.getOffsetZ()));
                }

                return best;
            }

            private boolean fadesEvenly(int x, int y, int z, int value) {
                for (Direction side : HiddenAmethyst.SIDES) {
                    int nx = x + side.getOffsetX();
                    int ny = y + side.getOffsetY();
                    int nz = z + side.getOffsetZ();
                    if (this.countsAsNeighbour(nx, ny, nz)) {
                        int around = this.light(nx, ny, nz);
                        if (around != -1 && around < value - 1) {
                            return false;
                        }
                    }
                }

                return true;
            }
        }
    }

    public static final class ServerBlockLight {
        public static final int UNKNOWN = -1;
        public static final int TOP_SECTION = 3;
        public static final int TOP_Y = 63;
        private static final byte[] DARK = new byte[0];
        private final Long2ObjectOpenHashMap<ServerBlockLight.Column> columns = new Long2ObjectOpenHashMap();

        public void onChunk(ClientWorld level, int chunkX, int chunkZ, LightData data) {
            this.columns.put(ChunkPos.toLong(chunkX, chunkZ), apply(level, null, data));
        }

        public void onLight(ClientWorld level, int chunkX, int chunkZ, LightData data) {
            long key = ChunkPos.toLong(chunkX, chunkZ);
            this.columns.put(key, apply(level, (ServerBlockLight.Column)this.columns.get(key), data));
        }

        public void onBlockChanged(BlockPos pos) {
            if (pos.getY() <= 63) {
                ServerBlockLight.Column column = (ServerBlockLight.Column)this.columns.get(ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4));
                if (column != null) {
                    if (column.touched == null) {
                        column.touched = new LongOpenHashSet();
                    }

                    column.touched.add(pos.asLong());
                }
            }
        }

        public ServerBlockLight.Column column(ClientWorld level, int chunkX, int chunkZ) {
            long key = ChunkPos.toLong(chunkX, chunkZ);
            ServerBlockLight.Column column = (ServerBlockLight.Column)this.columns.get(key);
            if (column == null && LevelUtil.isLoaded(level, chunkX, chunkZ)) {
                column = fromClient(level, chunkX, chunkZ);
                this.columns.put(key, column);
            }

            return column;
        }

        public void forgetUnloaded(ClientWorld level) {
            this.columns.keySet().removeIf(key -> !LevelUtil.isLoaded(level, ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key)));
        }

        public void clear() {
            this.columns.clear();
        }

        private static ServerBlockLight.Column apply(ClientWorld level, ServerBlockLight.Column previous, LightData data) {
            LightingProvider engine = level.getLightingProvider();
            int minSection = engine.getBottomY();
            int count = engine.getHeight();
            byte[][] sections = previous != null && previous.minSection == minSection && previous.sections.length == count
                ? (byte[][])previous.sections.clone()
                : new byte[count][];
            BitSet sent = data.getInitedBlock();
            BitSet cleared = data.getUninitedBlock();
            Iterator<byte[]> updates = data.getBlockNibbles().iterator();

            for (int i = 0; i < count; i++) {
                boolean kept = minSection + i <= 3;
                if (sent.get(i)) {
                    byte[] bytes = updates.hasNext() ? updates.next() : null;
                    sections[i] = kept && bytes != null && bytes.length == 2048 ? (byte[])bytes.clone() : null;
                } else if (cleared.get(i)) {
                    sections[i] = kept ? DARK : null;
                }
            }

            return new ServerBlockLight.Column(minSection, sections);
        }

        private static ServerBlockLight.Column fromClient(ClientWorld level, int chunkX, int chunkZ) {
            LightingProvider engine = level.getLightingProvider();
            ChunkLightingView listener = engine.get(LightType.BLOCK);
            int minSection = engine.getBottomY();
            byte[][] sections = new byte[engine.getHeight()][];

            for (int i = 0; i < sections.length && minSection + i <= 3; i++) {
                ChunkNibbleArray layer = listener.getLightSection(ChunkSectionPos.from(chunkX, minSection + i, chunkZ));
                if (layer != null) {
                    sections[i] = layer.isUninitialized() ? DARK : (byte[])layer.asByteArray().clone();
                }
            }

            return new ServerBlockLight.Column(minSection, sections);
        }
        public static final class Column {
            private final int minSection;
            private final byte[][] sections;
            private LongOpenHashSet touched;

            private Column(int minSection, byte[][] sections) {
                this.minSection = minSection;
                this.sections = sections;
            }

            public int get(int x, int y, int z) {
                int index = (y >> 4) - this.minSection;
                if (index >= 0 && index < this.sections.length) {
                    byte[] data = this.sections[index];
                    if (data == null) {
                        return -1;
                    } else if (this.touched != null && this.touched.contains(BlockPos.asLong(x, y, z))) {
                        return -1;
                    } else if (data == ServerBlockLight.DARK) {
                        return 0;
                    } else {
                        int cell = (y & 15) << 8 | (z & 15) << 4 | x & 15;
                        return data[cell >> 1] >> ((cell & 1) << 2) & 15;
                    }
                } else {
                    return -1;
                }
            }
        }
    }
}
