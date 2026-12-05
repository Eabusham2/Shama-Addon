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
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.PendingUpdateManager;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket.Action;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkData;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDeltaUpdateS2CPacket;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import shama.addon.mixin.AccessorAntiGhostClientWorld;
import shama.addon.util.Bridge.ModuleChat;
import shama.addon.util.Glyphs.FoglessLines;
import shama.addon.util.Glyphs.GlyphCanvas;
import shama.addon.util.Glyphs.GlyphShapes;
import shama.addon.util.Glyphs.GlyphSwarm;
import shama.addon.util.Glyphs.GlyphTint;
import shama.addon.util.Glyphs.TracerEngine;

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

    public static final class HiddenDebrisScanner {
        private static final int BLOCK_VALUES = 4096;
        private static final int BIOME_VALUES = 64;
        private static final int BLOCK_PALETTE_BITS = 8;
        private static final int BIOME_PALETTE_BITS = 3;

        private HiddenDebrisScanner() {
        }

        public static List<Integer> findHiddenSections(ChunkData data, int sectionCount, int minSectionY, int targetStateId) {
            Objects.requireNonNull(data, "data");
            if (targetStateId < 0) {
                throw new IllegalArgumentException("targetStateId must be non-negative");
            } else {
                PacketByteBuf buf = data.getSectionsDataBuf();

                List var6;
                try {
                    List<Integer> sections = scanSections(buf, sectionCount, minSectionY, targetStateId);
                    return buf.readableBytes() == 0 ? sections : List.of();
                } catch (RuntimeException var10) {
                    var6 = List.of();
                } finally {
                    buf.release();
                }

                return var6;
            }
        }

        static List<Integer> scanSections(PacketByteBuf buf, int sectionCount, int minSectionY, int targetStateId) {
            Objects.requireNonNull(buf, "buf");
            if (sectionCount >= 0 && targetStateId >= 0) {
                List<Integer> hidden = new ArrayList<>();

                for (int i = 0; i < sectionCount; i++) {
                    int nonEmptyBlocks = buf.readUnsignedShort();
                    HiddenDebrisScanner.PaletteRead blocks = readPalette(buf, 4096, 8, 4, targetStateId);
                    readPalette(buf, 64, 3, 1, -1);
                    if (nonEmptyBlocks > 0 && blocks.hiddenTarget()) {
                        hidden.add(minSectionY + i);
                    }
                }

                return List.copyOf(hidden);
            } else {
                throw new IllegalArgumentException("invalid section scan arguments");
            }
        }

        private static HiddenDebrisScanner.PaletteRead readPalette(PacketByteBuf buf, int valueCount, int maxPaletteBits, int minBits, int target) {
            int bits = buf.readUnsignedByte();
            int storageBits;
            int[] palette;
            if (bits == 0) {
                storageBits = 0;
                palette = new int[]{buf.readVarInt()};
            } else if (bits <= maxPaletteBits) {
                storageBits = Math.max(minBits, bits);
                int size = buf.readVarInt();
                if (size <= 0 || size > 1 << storageBits) {
                    throw new IllegalArgumentException("invalid local palette size");
                }

                palette = new int[size];

                for (int i = 0; i < size; i++) {
                    palette[i] = buf.readVarInt();
                }
            } else {
                storageBits = bits;
                if (bits > 30) {
                    throw new IllegalArgumentException("direct palette is too wide");
                }

                palette = null;
            }

            int valuesPerLong = storageBits == 0 ? 0 : 64 / storageBits;
            if (storageBits > 0 && valuesPerLong == 0) {
                throw new IllegalArgumentException("invalid palette storage width");
            } else {
                int longs = storageBits == 0 ? 0 : (valueCount + valuesPerLong - 1) / valuesPerLong;
                long bytes = longs * 8L;
                if (bytes > buf.readableBytes()) {
                    throw new IndexOutOfBoundsException("truncated palette data");
                } else {
                    boolean paletteHasTarget = palette != null && contains(palette, target);
                    if (!paletteHasTarget) {
                        buf.skipBytes((int)bytes);
                        return new HiddenDebrisScanner.PaletteRead(false, true);
                    } else {
                        int used = 0;
                        if (storageBits == 0) {
                            if (palette[0] == target) {
                                used = valueCount;
                            }
                        } else {
                            int start = buf.readerIndex();
                            long mask = (1L << storageBits) - 1L;

                            for (int i = 0; i < valueCount; i++) {
                                int longIndex = i / valuesPerLong;
                                int bitIndex = i - longIndex * valuesPerLong;
                                int raw = (int)(buf.getLong(start + longIndex * 8) >>> bitIndex * storageBits & mask);
                                int value = palette == null ? raw : paletteValue(palette, raw);
                                if (value == target) {
                                    used++;
                                }
                            }
                        }

                        buf.skipBytes((int)bytes);
                        return new HiddenDebrisScanner.PaletteRead(paletteHasTarget, used == 0);
                    }
                }
            }
        }

        private static int paletteValue(int[] palette, int index) {
            if (index >= 0 && index < palette.length) {
                return palette[index];
            } else {
                throw new IllegalArgumentException("packed palette index is invalid");
            }
        }

        private static boolean contains(int[] values, int target) {
            for (int value : values) {
                if (value == target) {
                    return true;
                }
            }

            return false;
        }
        private record PaletteRead(boolean paletteHasTarget, boolean targetUnused) {
            boolean hiddenTarget() {
                return this.paletteHasTarget && this.targetUnused;
            }
        }
    }

    public static final class NetheriteChunkTracker {
        static final int MAXIMUM_CANDIDATES = 512;
        private static final int ANCIENT_STATE_ID = Block.getRawIdFromState(Blocks.ANCIENT_DEBRIS.getDefaultState());
        private static final RegistryKey<World> DONUT_NETHER = RegistryKey.of(RegistryKeys.WORLD, Identifier.of("worlds", "smp_nether"));
        private static final Set<NetheriteChunkTracker.Candidate> CANDIDATES = new LinkedHashSet<>();
        private static WeakReference<ClientWorld> lastLevel = new WeakReference<>(null);
        private static RegistryKey<World> lastDimension;
        private static NetheriteChunkTracker.CandidateListener listener;
        private static NetheriteChunkTracker.RevealListener revealListener;

        private NetheriteChunkTracker() {
        }

        public static void onPacketApplied(Packet<?> packet) {
            ClientWorld level = MinecraftClient.getInstance().world;
            if (level != null && isNether(level)) {
                if (packet instanceof ChunkDataS2CPacket chunk) {
                    trackLevel(level);

                    for (int sectionY : HiddenDebrisScanner.findHiddenSections(
                        chunk.getChunkData(), level.countVerticalSections(), level.getBottomSectionCoord(), ANCIENT_STATE_ID
                    )) {
                        add(new NetheriteChunkTracker.Candidate(chunk.getChunkX(), chunk.getChunkZ(), sectionY));
                    }
                } else if (packet instanceof BlockUpdateS2CPacket update) {
                    onBlockUpdate(update.getPos(), update.getState());
                } else if (packet instanceof ChunkDeltaUpdateS2CPacket sectionUpdate) {
                    sectionUpdate.visitUpdates(NetheriteChunkTracker::onBlockUpdate);
                }
            }
        }

        private static void onBlockUpdate(BlockPos pos, BlockState state) {
            if (Block.getRawIdFromState(state) == ANCIENT_STATE_ID) {
                if (revealListener != null) {
                    revealListener.onRevealed(pos.toImmutable());
                }

                CANDIDATES.remove(new NetheriteChunkTracker.Candidate(pos.getX() >> 4, pos.getZ() >> 4, pos.getY() >> 4));
            }
        }

        private static void add(NetheriteChunkTracker.Candidate candidate) {
            if (!CANDIDATES.contains(candidate)) {
                if (CANDIDATES.size() >= 512) {
                    Iterator<NetheriteChunkTracker.Candidate> oldest = CANDIDATES.iterator();
                    oldest.next();
                    oldest.remove();
                }

                CANDIDATES.add(candidate);
                if (listener != null) {
                    listener.onCandidate(candidate);
                }
            }
        }

        private static void trackLevel(ClientWorld level) {
            RegistryKey<World> dimension = level.getRegistryKey();
            if (level != lastLevel.get() || !dimension.equals(lastDimension)) {
                CANDIDATES.clear();
                lastLevel = new WeakReference<>(level);
                lastDimension = dimension;
            }
        }

        public static boolean isNether(ClientWorld level) {
            RegistryKey<World> dimension = level.getRegistryKey();
            return dimension == World.NETHER || DONUT_NETHER.equals(dimension) || level.getDimensionEntry().matchesKey(DimensionTypes.THE_NETHER);
        }

        public static List<NetheriteChunkTracker.Candidate> snapshot() {
            return MinecraftClient.getInstance().world != lastLevel.get() ? List.of() : List.copyOf(CANDIDATES);
        }

        public static void setListener(NetheriteChunkTracker.CandidateListener candidateListener) {
            listener = candidateListener;
        }

        public static void setRevealListener(NetheriteChunkTracker.RevealListener debrisListener) {
            revealListener = debrisListener;
        }
        public record Candidate(int chunkX, int chunkZ, int sectionY) {
        }

        @FunctionalInterface
        public interface CandidateListener {
            void onCandidate(NetheriteChunkTracker.Candidate var1);
        }

        @FunctionalInterface
        public interface RevealListener {
            void onRevealed(BlockPos var1);
        }
    }

    public static final class AdvancedFinder {
        private static final double REACH = 5.0;
        private static final double PROBES_PER_TICK = 18.0;
        private static final double BURST = 600.0;
        private static final int RECOUNT_INTERVAL_TICKS = 10;
        private static final int MAX_REVEALED = 256;
        private final meteordevelopment.meteorclient.systems.modules.Module module;
        private final Map<NetheriteChunkTracker.Candidate, AdvancedFinder.Scan> scans = new HashMap<>();
        private final Set<NetheriteChunkTracker.Candidate> done = new HashSet<>();
        private final Set<BlockPos> revealed = new LinkedHashSet<>();
        private boolean armed;
        private int ticks;
        private double budget;
        private int recountCooldown;
        private static final int MISSING_REFRESH_TICKS = 10;
        private int handWarning;
        private String lastReason = "";
        private ClientWorld level;

        public AdvancedFinder(meteordevelopment.meteorclient.systems.modules.Module module) {
            this.module = module;
        }

        public boolean armed() {
            return this.armed;
        }

        public Collection<BlockPos> revealed() {
            return this.revealed;
        }

        public boolean isDone(NetheriteChunkTracker.Candidate section) {
            return this.done.contains(section);
        }

        public float progress(NetheriteChunkTracker.Candidate section) {
            AdvancedFinder.Scan scan = this.armed ? this.scans.get(section) : null;
            return scan == null ? -1.0F : fraction(scan);
        }

        private static float fraction(AdvancedFinder.Scan scan) {
            return scan.total == 0 ? 1.0F : Math.min(1.0F, (float)scan.sent / scan.total);
        }

        public void forEachProbe(Vec3d eye, double radius, int limit, float missingFrom, AdvancedFinder.ProbeVisitor visitor) {
            if (this.armed) {
                double radiusSq = radius * radius;
                int emitted = 0;

                for (AdvancedFinder.Scan scan : this.scans.values()) {
                    if (!(fraction(scan) >= missingFrom)) {
                        int baseX = scan.section.chunkX() << 4;
                        int baseY = scan.section.sectionY() << 4;
                        int baseZ = scan.section.chunkZ() << 4;

                        for (int index = 0; index < 4096; index++) {
                            int at = scan.stamp[index];
                            if (at != 0) {
                                int x = baseX + (index & 15);
                                int y = baseY + (index >> 8);
                                int z = baseZ + (index >> 4 & 15);
                                double dx = x + 0.5 - eye.x;
                                double dy = y + 0.5 - eye.y;
                                double dz = z + 0.5 - eye.z;
                                if (!(dx * dx + dy * dy + dz * dz > radiusSq)) {
                                    visitor.visit(x, y, z, this.ticks - at + 1);
                                    if (++emitted >= limit) {
                                        return;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        public void forEachMissing(Vec3d eye, double radius, int limit, float missingFrom, AdvancedFinder.MissingVisitor visitor) {
            if (this.armed) {
                double radiusSq = radius * radius;
                int emitted = 0;

                for (AdvancedFinder.Scan scan : this.scans.values()) {
                    if (!(fraction(scan) < missingFrom)) {
                        this.refreshMissing(scan);
                        int baseX = scan.section.chunkX() << 4;
                        int baseY = scan.section.sectionY() << 4;
                        int baseZ = scan.section.chunkZ() << 4;

                        for (int i = 0; i < scan.missingCount; i++) {
                            int index = scan.missing[i];
                            if (!scan.probed.get(index)) {
                                int x = baseX + (index & 15);
                                int y = baseY + (index >> 8);
                                int z = baseZ + (index >> 4 & 15);
                                double dx = x + 0.5 - eye.x;
                                double dy = y + 0.5 - eye.y;
                                double dz = z + 0.5 - eye.z;
                                if (!(dx * dx + dy * dy + dz * dz > radiusSq)) {
                                    visitor.visit(x, y, z);
                                    if (++emitted >= limit) {
                                        return;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        private void refreshMissing(AdvancedFinder.Scan scan) {
            if (this.level != null && this.ticks - scan.missingAt >= 10) {
                scan.missingAt = this.ticks;
                int baseX = scan.section.chunkX() << 4;
                int baseY = scan.section.sectionY() << 4;
                int baseZ = scan.section.chunkZ() << 4;
                Mutable cursor = new Mutable();
                int count = 0;

                for (int index = scan.probed.nextClearBit(0); index < 4096; index = scan.probed.nextClearBit(index + 1)) {
                    cursor.set(baseX + (index & 15), baseY + (index >> 8), baseZ + (index >> 4 & 15));
                    if (worthProbing(this.level, cursor)) {
                        scan.missing[count++] = index;
                    }
                }

                scan.missingCount = count;
            }
        }

        public void arm() {
            this.armed = true;
            this.lastReason = "";
        }

        public void disarm(MinecraftClient mc) {
            this.armed = false;
            this.lastReason = "";
        }

        public void reset(MinecraftClient mc) {
            this.disarm(mc);
            this.scans.clear();
            this.done.clear();
            this.revealed.clear();
            this.budget = 0.0;
            this.level = null;
        }

        public boolean onRevealed(BlockPos pos) {
            NetheriteChunkTracker.Candidate section = new NetheriteChunkTracker.Candidate(pos.getX() >> 4, pos.getZ() >> 4, pos.getY() >> 4);
            if (!this.revealed.add(pos)) {
                return false;
            } else {
                if (this.revealed.size() > 256) {
                    Iterator<BlockPos> oldest = this.revealed.iterator();
                    oldest.next();
                    oldest.remove();
                }

                if (this.armed && this.scans.remove(section) != null) {
                    this.done.add(section);
                    ModuleChat.send(this.module, ModuleChat.body().text("Ancient debris ").good("found").text(" at ").coords(pos.getX(), pos.getY(), pos.getZ()));
                }

                return true;
            }
        }

        public void maintain(MinecraftClient mc) {
            ClientWorld world = mc.world;
            if (world == this.level) {
                if (world != null) {
                    this.revealed.removeIf(pos -> !world.getBlockState(pos).isOf(Blocks.ANCIENT_DEBRIS));
                }
            } else {
                this.scans.clear();
                this.done.clear();
                this.revealed.clear();
                this.level = world;
            }
        }

        public void tick(MinecraftClient mc) {
            if (this.armed) {
                ClientPlayerEntity player = mc.player;
                ClientWorld world = mc.world;
                if (player != null && world != null && player.networkHandler != null && mc.interactionManager != null) {
                    this.ticks++;
                    this.budget = Math.min(600.0, this.budget + 18.0);
                    if (this.handWarning > 0) {
                        this.handWarning--;
                    }

                    if (!NetheriteChunkTracker.isNether(world)) {
                        this.hold("Not in the Nether");
                    } else {
                        this.lastReason = "";
                        if (mc.currentScreen == null && !player.isUsingItem() && !mc.interactionManager.isBreakingBlock()) {
                            Vec3d eye = player.getEyePos();
                            this.refreshScans(world, eye);
                            if (!this.scans.isEmpty() && !(this.budget < 1.0)) {
                                List<AdvancedFinder.Probe> probes = this.collect(world, eye);
                                if (!probes.isEmpty()) {
                                    int selected = player.getInventory().getSelectedSlot();
                                    int slot = probeSlot(player, selected);
                                    if (slot < 0) {
                                        if (this.handWarning <= 0) {
                                            this.handWarning = 200;
                                            ModuleChat.send(this.module, ModuleChat.body().text("Hotbar needs an empty or non-tool slot"));
                                        }
                                    } else {
                                        if (slot != selected) {
                                            player.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(slot));
                                        }

                                        BlockPos last = null;

                                        for (AdvancedFinder.Probe probe : probes) {
                                            if (this.budget < 1.0) {
                                                break;
                                            }

                                            sendAction(player, world, Action.START_DESTROY_BLOCK, probe.pos());
                                            probe.scan().probed.set(probe.index());
                                            probe.scan().sent++;
                                            probe.scan().stamp[probe.index()] = this.ticks;
                                            probe.scan().dirty = true;
                                            this.budget--;
                                            last = probe.pos();
                                        }

                                        if (last != null) {
                                            sendAction(player, world, Action.ABORT_DESTROY_BLOCK, last);
                                        }

                                        if (slot != selected) {
                                            player.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(selected));
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        private void refreshScans(ClientWorld world, Vec3d eye) {
            Set<NetheriteChunkTracker.Candidate> live = new HashSet<>(NetheriteChunkTracker.snapshot());
            this.scans.keySet().retainAll(live);

            for (NetheriteChunkTracker.Candidate candidate : live) {
                if (!this.done.contains(candidate) && !this.scans.containsKey(candidate) && distanceToSectionSq(eye, candidate) <= 25.0) {
                    this.scans.put(candidate, new AdvancedFinder.Scan(candidate, countProbeable(world, candidate)));
                }
            }

            if (this.recountCooldown-- <= 0) {
                this.recountCooldown = 10;
                Iterator<AdvancedFinder.Scan> iterator = this.scans.values().iterator();

                while (iterator.hasNext()) {
                    AdvancedFinder.Scan scan = iterator.next();
                    if (scan.dirty) {
                        scan.dirty = false;
                        if (!hasUnprobed(world, scan)) {
                            iterator.remove();
                            this.done.add(scan.section);
                            NetheriteChunkTracker.Candidate s = scan.section;
                            ModuleChat.send(
                                this.module,
                                ModuleChat.body()
                                    .text("Section ")
                                    .good("clean")
                                    .text(" at ")
                                    .coords(s.chunkX() * 16 + 8, s.sectionY() * 16 + 8, s.chunkZ() * 16 + 8)
                            );
                        }
                    }
                }
            }
        }

        private List<AdvancedFinder.Probe> collect(ClientWorld world, Vec3d eye) {
            List<AdvancedFinder.Probe> coarse = new ArrayList<>();
            List<AdvancedFinder.Probe> fine = new ArrayList<>();
            int span = (int)Math.ceil(5.0);
            int cx = (int)Math.floor(eye.x);
            int cy = (int)Math.floor(eye.y);
            int cz = (int)Math.floor(eye.z);
            Mutable cursor = new Mutable();

            for (AdvancedFinder.Scan scan : this.scans.values()) {
                int baseX = scan.section.chunkX() << 4;
                int baseY = scan.section.sectionY() << 4;
                int baseZ = scan.section.chunkZ() << 4;
                int minX = Math.max(baseX, cx - span);
                int maxX = Math.min(baseX + 15, cx + span);
                int minY = Math.max(baseY, cy - span);
                int maxY = Math.min(baseY + 15, cy + span);
                int minZ = Math.max(baseZ, cz - span);
                int maxZ = Math.min(baseZ + 15, cz + span);

                for (int x = minX; x <= maxX; x++) {
                    for (int y = minY; y <= maxY; y++) {
                        for (int z = minZ; z <= maxZ; z++) {
                            int lx = x & 15;
                            int ly = y & 15;
                            int lz = z & 15;
                            int index = ly << 8 | lz << 4 | lx;
                            if (!scan.probed.get(index)) {
                                cursor.set(x, y, z);
                                double distanceSq = distanceToBlockSq(eye, cursor);
                                if (!(distanceSq > 25.0)) {
                                    if (!worthProbing(world, cursor)) {
                                        scan.probed.set(index);
                                    } else {
                                        AdvancedFinder.Probe probe = new AdvancedFinder.Probe(scan, index, cursor.toImmutable(), distanceSq);
                                        if (lx % 3 == 1 && ly % 3 == 1 && lz % 3 == 1) {
                                            coarse.add(probe);
                                        } else {
                                            fine.add(probe);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            coarse.sort(Comparator.comparingDouble(AdvancedFinder.Probe::distanceSq));
            fine.sort(Comparator.comparingDouble(AdvancedFinder.Probe::distanceSq));
            coarse.addAll(fine);
            return coarse;
        }

        private static int countProbeable(ClientWorld world, NetheriteChunkTracker.Candidate section) {
            int baseX = section.chunkX() << 4;
            int baseY = section.sectionY() << 4;
            int baseZ = section.chunkZ() << 4;
            Mutable cursor = new Mutable();
            int count = 0;

            for (int index = 0; index < 4096; index++) {
                cursor.set(baseX + (index & 15), baseY + (index >> 8), baseZ + (index >> 4 & 15));
                if (worthProbing(world, cursor)) {
                    count++;
                }
            }

            return count;
        }

        private static boolean hasUnprobed(ClientWorld world, AdvancedFinder.Scan scan) {
            int baseX = scan.section.chunkX() << 4;
            int baseY = scan.section.sectionY() << 4;
            int baseZ = scan.section.chunkZ() << 4;
            Mutable cursor = new Mutable();

            for (int index = scan.probed.nextClearBit(0); index < 4096; index = scan.probed.nextClearBit(index + 1)) {
                cursor.set(baseX + (index & 15), baseY + (index >> 8), baseZ + (index >> 4 & 15));
                if (worthProbing(world, cursor)) {
                    return true;
                }
            }

            return false;
        }

        private static boolean worthProbing(ClientWorld world, BlockPos pos) {
            BlockState state = world.getBlockState(pos);
            return !state.isAir() && state.getFluidState().isEmpty() && !state.isOf(Blocks.ANCIENT_DEBRIS)
                ? state.isOpaqueFullCube() && state.getHardness(world, pos) > 0.0F
                : false;
        }

        private void hold(String reason) {
            if (!reason.equals(this.lastReason)) {
                this.lastReason = reason;
                ModuleChat.send(this.module, ModuleChat.body().text(reason));
            }
        }

        private static void sendAction(ClientPlayerEntity player, ClientWorld world, Action action, BlockPos pos) {
            PendingUpdateManager handler = ((AccessorAntiGhostClientWorld)world).shama$blockStatePredictionHandler();

            try (PendingUpdateManager sequence = handler.incrementSequence()) {
                player.networkHandler.sendPacket(new PlayerActionC2SPacket(action, pos, Direction.UP, sequence.getSequence()));
            }
        }

        private static double distanceToSectionSq(Vec3d from, NetheriteChunkTracker.Candidate section) {
            double minX = section.chunkX() * 16.0;
            double minY = section.sectionY() * 16.0;
            double minZ = section.chunkZ() * 16.0;
            double dx = Math.max(0.0, Math.max(minX - from.x, from.x - (minX + 16.0)));
            double dy = Math.max(0.0, Math.max(minY - from.y, from.y - (minY + 16.0)));
            double dz = Math.max(0.0, Math.max(minZ - from.z, from.z - (minZ + 16.0)));
            return dx * dx + dy * dy + dz * dz;
        }

        private static double distanceToBlockSq(Vec3d from, BlockPos pos) {
            double dx = Math.max(0.0, Math.max(pos.getX() - from.x, from.x - (pos.getX() + 1.0)));
            double dy = Math.max(0.0, Math.max(pos.getY() - from.y, from.y - (pos.getY() + 1.0)));
            double dz = Math.max(0.0, Math.max(pos.getZ() - from.z, from.z - (pos.getZ() + 1.0)));
            return dx * dx + dy * dy + dz * dz;
        }

        private static int probeSlot(ClientPlayerEntity player, int selected) {
            if (!isTool(player.getInventory().getStack(selected))) {
                return selected;
            } else {
                for (int slot = 0; slot < 9; slot++) {
                    if (player.getInventory().getStack(slot).isEmpty()) {
                        return slot;
                    }
                }

                for (int slotx = 0; slotx < 9; slotx++) {
                    if (!isTool(player.getInventory().getStack(slotx))) {
                        return slotx;
                    }
                }

                return -1;
            }
        }

        private static boolean isTool(ItemStack stack) {
            return stack.contains(DataComponentTypes.TOOL);
        }

        @FunctionalInterface
        public interface MissingVisitor {
            void visit(int var1, int var2, int var3);
        }
        private record Probe(AdvancedFinder.Scan scan, int index, BlockPos pos, double distanceSq) {
        }

        @FunctionalInterface
        public interface ProbeVisitor {
            void visit(int var1, int var2, int var3, int var4);
        }
        private static final class Scan {
            final NetheriteChunkTracker.Candidate section;
            final BitSet probed = new BitSet(4096);
            final int[] stamp = new int[4096];
            final int total;
            final int[] missing = new int[4096];
            int missingCount;
            int missingAt = -1000;
            int sent;
            boolean dirty;

            Scan(NetheriteChunkTracker.Candidate section, int total) {
                this.section = section;
                this.total = total;
            }
        }
    }

    public static final class NetheriteVisuals {
        static final String DOTS = "Dots";
        static final String CUBES = "Cubes";
        static final String PULSES = "Pulses";
        private static final long PULSE_NANOS = 1400000000L;
        private static final float WAVE_SECONDS = 0.9F;
        private static final int MAX_WAVES = 12;
        private static final int GLOW_LIMIT = 32;
        private static final int DEBRIS_TRACERS = 3;
        private static final int LABEL_LIMIT = 8;
        private static final double PROBE_RADIUS = 12.0;
        private static final int DOT_LIMIT = 1800;
        private static final int CUBE_LIMIT = 450;
        private static final double MISSING_RADIUS = 32.0;
        private static final int MISSING_LIMIT = 1600;
        private static final float PROBE_FRESH_TICKS = 14.0F;
        private static final float[] SHELL_INFLATE = new float[]{0.06F, 0.16F, 0.3F};
        private static final float[] SHELL_ALPHA = new float[]{0.16F, 0.08F, 0.04F};
        private final GlyphCanvas canvas = new GlyphCanvas();
        private final GlyphSwarm swarm = new GlyphSwarm(128);
        private final Random random = Random.create();
        private final List<NetheriteVisuals.Wave> waves = new ArrayList<>();
        private final List<NetheriteVisuals.Label> labels = new ArrayList<>();
        private long lastFrame;
        private double pixel;

        public void clear() {
            this.swarm.clear();
            this.waves.clear();
            this.labels.clear();
            this.lastFrame = 0L;
        }

        public void burst(BlockPos pos, int rgb) {
            double x = pos.getX() + 0.5;
            double y = pos.getY() + 0.5;
            double z = pos.getZ() + 0.5;
            if (this.waves.size() >= 12) {
                this.waves.removeFirst();
            }

            this.waves.add(new NetheriteVisuals.Wave(x, y, z, System.nanoTime()));
            int light = GlyphTint.lift(rgb, 0.55F);

            for (int i = 0; i < 2; i++) {
                this.swarm
                    .spawn(
                        (byte)0,
                        x + this.jitter(0.3F),
                        y + 0.6,
                        z + this.jitter(0.3F),
                        this.jitter(0.2F),
                        1.1F,
                        this.jitter(0.2F),
                        1.8F,
                        0.22F,
                        this.jitter(0.3F),
                        this.jitter(0.5F),
                        this.random.nextFloat(),
                        light,
                        128
                    );
            }

            for (int i = 0; i < 10; i++) {
                float angle = this.random.nextFloat() * (float) (Math.PI * 2);
                float speed = 2.2F + this.random.nextFloat() * 1.6F;
                int color = GlyphTint.mix(rgb, -1, this.random.nextFloat() * 0.5F);
                this.swarm
                    .spawn(
                        (byte)3,
                        x,
                        y,
                        z,
                        MathHelper.cos(angle) * speed,
                        1.2F + this.random.nextFloat() * 1.5F,
                        MathHelper.sin(angle) * speed,
                        0.8F,
                        0.09F,
                        angle,
                        2.8F,
                        this.random.nextFloat(),
                        color,
                        128
                    );
            }

            MinecraftClient.getInstance().getSoundManager().play(PositionedSoundInstance.master(SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, 1.3F, 0.9F));
        }

        public void render(
            MinecraftClient mc,
            float partialTick,
            Vec3d eye,
            List<NetheriteVisuals.Section> sections,
            List<BlockPos> revealed,
            AdvancedFinder finder,
            NetheriteVisuals.Options options
        ) {
            long now = System.nanoTime();
            float dt = this.lastFrame == 0L ? 0.0F : Math.min(0.1F, (float)(now - this.lastFrame) / 1.0E9F);
            this.lastFrame = now;
            this.swarm.step(dt);
            this.canvas.begin(mc.gameRenderer.getCamera());
            this.pixel = FoglessLines.pixelScale(partialTick);
            int accent = GlyphTint.alpha(options.near(), 1.0F);
            int light = GlyphTint.lift(accent, 0.55F);
            float pulse = 0.5F + 0.5F * MathHelper.sin((float)(now % 1400000000L) / 1.4E9F * (float) (Math.PI * 2));
            this.labels.clear();
            this.drawRevealed(eye, revealed, options, accent, light, pulse);
            this.drawWaves(now, accent, light);
            if (options.showProbes()) {
                this.drawProbes(eye, finder, options, accent, light, pulse);
            }

            this.drawSections(sections, options, light, pulse);
            this.drawTracers(sections, options);
            this.swarm.draw(this.canvas, 1.0F, true);
            this.canvas.submit(true);
        }

        /** The labels, drawn with Meteor's 2D text in place of the old client's ImGui overlay. */
        public void overlay(meteordevelopment.meteorclient.events.render.Render2DEvent event) {
            meteordevelopment.meteorclient.renderer.text.TextRenderer text = meteordevelopment.meteorclient.renderer.text.TextRenderer.get();

            for (NetheriteVisuals.Label label : this.labels) {
                org.joml.Vector3d at = new org.joml.Vector3d(label.pos().x, label.pos().y, label.pos().z);
                if (meteordevelopment.meteorclient.utils.render.NametagUtils.to2D(at, 1.0)) {
                    double w1 = text.getWidth(label.primary(), true);
                    double w2 = label.secondary() == null ? 0.0 : text.getWidth(label.secondary(), true) + 6.0;
                    double x = at.x - (w1 + w2) / 2.0;
                    double y = at.y - text.getHeight(true) - 5.0;
                    text.begin(1.0, false, true);
                    text.render(label.primary(), x, y, new meteordevelopment.meteorclient.utils.render.color.Color(255, 255, 255, 255), true);
                    if (label.secondary() != null) {
                        text.render(label.secondary(), x + w1 + 6.0, y, new meteordevelopment.meteorclient.utils.render.color.Color(235, 235, 235, 255), true);
                    }
                    text.end();
                }
            }
        }

        public boolean hasLabels() {
            return !this.labels.isEmpty();
        }

        private static int tint(NetheriteVisuals.Options options, double distance) {
            float t = (float)MathHelper.clamp(distance / options.fade(), 0.0, 1.0);
            return GlyphTint.alpha(GlyphTint.mix(options.near(), options.far(), t), 1.0F);
        }

        private void drawSections(List<NetheriteVisuals.Section> sections, NetheriteVisuals.Options options, int light, float pulse) {
            for (NetheriteVisuals.Section section : sections) {
                if (section.progress() >= 0.0F) {
                    this.drawScanning(section, light, pulse);
                }
            }

            for (NetheriteVisuals.Section sectionx : sections) {
                if (sectionx.progress() < 0.0F) {
                    this.drawCandidate(sectionx, options);
                }
            }
        }

        private void drawCandidate(NetheriteVisuals.Section section, NetheriteVisuals.Options options) {
            double far = MathHelper.clamp(section.distance() / options.fade(), 0.0, 1.0);
            int base = tint(options, section.distance());
            this.box(section.box(), GlyphTint.alpha(base, (float)(0.95 - 0.3 * far)), (float)(2.4 - 0.8 * far));
            this.faces(section.box(), GlyphTint.alpha(base, (float)(0.07 - 0.03 * far)));
        }

        private void drawScanning(NetheriteVisuals.Section section, int light, float pulse) {
            Box box = section.box();
            this.box(box, GlyphTint.alpha(light, 0.6F + 0.4F * pulse), 3.2F);
            this.faces(box, GlyphTint.alpha(light, 0.05F));
            double y = box.minY + (box.maxY - box.minY) * section.progress();
            int plane = GlyphTint.alpha(light, 0.2F);
            this.canvas.quad(box.minX, y, box.minZ, box.maxX, y, box.minZ, box.maxX, y, box.maxZ, box.minX, y, box.maxZ, plane);
            this.canvas.quad(box.minX, y, box.minZ, box.minX, y, box.maxZ, box.maxX, y, box.maxZ, box.maxX, y, box.minZ, plane);
            int rim = GlyphTint.alpha(light, 0.95F);
            this.line(box.minX, y, box.minZ, box.maxX, y, box.minZ, rim, 2.4F);
            this.line(box.maxX, y, box.minZ, box.maxX, y, box.maxZ, rim, 2.4F);
            this.line(box.maxX, y, box.maxZ, box.minX, y, box.maxZ, rim, 2.4F);
            this.line(box.minX, y, box.maxZ, box.minX, y, box.minZ, rim, 2.4F);
        }

        private void drawTracers(List<NetheriteVisuals.Section> sections, NetheriteVisuals.Options options) {
            int drawn = 0;

            for (NetheriteVisuals.Section section : sections) {
                if (drawn >= options.tracerCount()) {
                    break;
                }

                if (!(section.distance() < 1.0)) {
                    Vec3d center = section.box().getCenter();
                    TracerEngine.draw(center, GlyphTint.alpha(tint(options, section.distance()), 0.85F));
                    String pct = section.progress() >= 0.0F ? Math.round(section.progress() * 100.0F) + "%" : null;
                    this.labels.add(new NetheriteVisuals.Label(center, String.format(Locale.ROOT, "%.0fm", section.distance()), pct));
                    drawn++;
                }
            }
        }

        private void drawProbes(Vec3d eye, AdvancedFinder finder, NetheriteVisuals.Options options, int accent, int light, float pulse) {
            int missing = GlyphTint.mix(light, -1, 0.5F);
            finder.forEachMissing(
                eye,
                32.0,
                1600,
                options.missingFrom(),
                (x, y, z) -> this.canvas
                    .sprite(GlyphShapes.DIAMOND, x + 0.5, y + 0.5, z + 0.5, 0.11F + 0.05F * pulse, 0.0F, GlyphTint.alpha(missing, 0.5F + 0.45F * pulse))
            );
            int fresh = GlyphTint.mix(light, -1, 0.6F);
            String style = options.probeStyle();
            int limit = "Cubes".equals(style) ? 450 : 1800;
            finder.forEachProbe(eye, 12.0, limit, options.missingFrom(), (x, y, z, age) -> {
                float t = Math.min(1.0F, age / 14.0F);
                int color = GlyphTint.mix(fresh, accent, t);
                double cx = x + 0.5;
                double cy = y + 0.5;
                double cz = z + 0.5;
                if ("Cubes".equals(style)) {
                    double half = 0.2 - 0.1 * t;
                    this.faces(new Box(cx - half, cy - half, cz - half, cx + half, cy + half, cz + half), GlyphTint.alpha(color, 0.65F - 0.3F * t));
                } else {
                    this.canvas.sprite(GlyphShapes.DIAMOND, cx, cy, cz, 0.13F - 0.06F * t, 0.0F, GlyphTint.alpha(color, 0.95F - 0.5F * t));
                    if ("Pulses".equals(style) && t < 1.0F) {
                        this.canvas.sprite(GlyphShapes.HALO, cx, cy, cz, 0.15F + 0.55F * t, 0.0F, GlyphTint.alpha(fresh, 0.55F * (1.0F - t) * (1.0F - t)));
                    }
                }
            });
        }

        private void drawRevealed(Vec3d eye, List<BlockPos> revealed, NetheriteVisuals.Options options, int accent, int light, float pulse) {
            List<BlockPos> sorted = new ArrayList<>(revealed);
            sorted.sort(Comparator.comparingDouble(posx -> posx.getSquaredDistance(eye)));

            for (int i = 0; i < sorted.size(); i++) {
                BlockPos pos = sorted.get(i);
                double distance = Math.sqrt(pos.getSquaredDistance(eye));
                if (distance > options.range()) {
                    break;
                }

                Box box = new Box(pos);
                if (i < 32) {
                    for (int s = 0; s < SHELL_INFLATE.length; s++) {
                        this.faces(box.expand(SHELL_INFLATE[s]), GlyphTint.alpha(accent, SHELL_ALPHA[s] * (0.7F + 0.3F * pulse)));
                    }
                }

                this.faces(box, GlyphTint.alpha(accent, 0.3F));
                this.box(box, GlyphTint.alpha(light, 0.95F), 2.6F);
                Vec3d center = box.getCenter();
                if (i < 3) {
                    TracerEngine.draw(center, GlyphTint.alpha(accent, 0.8F));
                }

                if (i < 8) {
                    this.labels.add(new NetheriteVisuals.Label(center.add(0.0, 0.9, 0.0), String.format(Locale.ROOT, "%.0fm", distance), null));
                }
            }
        }

        private void drawWaves(long now, int accent, int light) {
            Iterator<NetheriteVisuals.Wave> iterator = this.waves.iterator();

            while (iterator.hasNext()) {
                NetheriteVisuals.Wave wave = iterator.next();
                float t = (float)(now - wave.born()) / 1.0E9F / 0.9F;
                if (t >= 1.0F) {
                    iterator.remove();
                } else {
                    float ease = 1.0F - (1.0F - t) * (1.0F - t) * (1.0F - t);
                    float radius = 0.4F + 2.6F * ease;
                    float fade = (1.0F - t) * (1.0F - t);
                    this.canvas.ring(wave.x(), wave.y(), wave.z(), radius * 0.86F, radius, 48, GlyphTint.alpha(light, fade * 0.9F));
                    this.canvas.ring(wave.x(), wave.y(), wave.z(), radius, radius * 1.25F, 48, GlyphTint.alpha(accent, fade * 0.3F));
                }
            }
        }

        private void line(double ax, double ay, double az, double bx, double by, double bz, int argb, float width) {
            this.canvas.ribbon(ax, ay, az, bx, by, bz, argb, width, this.pixel);
        }

        private void box(Box b, int argb, float width) {
            this.line(b.minX, b.minY, b.minZ, b.maxX, b.minY, b.minZ, argb, width);
            this.line(b.maxX, b.minY, b.minZ, b.maxX, b.minY, b.maxZ, argb, width);
            this.line(b.maxX, b.minY, b.maxZ, b.minX, b.minY, b.maxZ, argb, width);
            this.line(b.minX, b.minY, b.maxZ, b.minX, b.minY, b.minZ, argb, width);
            this.line(b.minX, b.maxY, b.minZ, b.maxX, b.maxY, b.minZ, argb, width);
            this.line(b.maxX, b.maxY, b.minZ, b.maxX, b.maxY, b.maxZ, argb, width);
            this.line(b.maxX, b.maxY, b.maxZ, b.minX, b.maxY, b.maxZ, argb, width);
            this.line(b.minX, b.maxY, b.maxZ, b.minX, b.maxY, b.minZ, argb, width);
            this.line(b.minX, b.minY, b.minZ, b.minX, b.maxY, b.minZ, argb, width);
            this.line(b.maxX, b.minY, b.minZ, b.maxX, b.maxY, b.minZ, argb, width);
            this.line(b.maxX, b.minY, b.maxZ, b.maxX, b.maxY, b.maxZ, argb, width);
            this.line(b.minX, b.minY, b.maxZ, b.minX, b.maxY, b.maxZ, argb, width);
        }

        private void faces(Box b, int argb) {
            this.face(b.minX, b.minY, b.minZ, b.maxX, b.minY, b.minZ, b.maxX, b.minY, b.maxZ, b.minX, b.minY, b.maxZ, argb);
            this.face(b.minX, b.maxY, b.minZ, b.maxX, b.maxY, b.minZ, b.maxX, b.maxY, b.maxZ, b.minX, b.maxY, b.maxZ, argb);
            this.face(b.minX, b.minY, b.minZ, b.maxX, b.minY, b.minZ, b.maxX, b.maxY, b.minZ, b.minX, b.maxY, b.minZ, argb);
            this.face(b.minX, b.minY, b.maxZ, b.maxX, b.minY, b.maxZ, b.maxX, b.maxY, b.maxZ, b.minX, b.maxY, b.maxZ, argb);
            this.face(b.minX, b.minY, b.minZ, b.minX, b.minY, b.maxZ, b.minX, b.maxY, b.maxZ, b.minX, b.maxY, b.minZ, argb);
            this.face(b.maxX, b.minY, b.minZ, b.maxX, b.minY, b.maxZ, b.maxX, b.maxY, b.maxZ, b.maxX, b.maxY, b.minZ, argb);
        }

        private void face(
            double ax, double ay, double az, double bx, double by, double bz, double cx, double cy, double cz, double dx, double dy, double dz, int argb
        ) {
            this.canvas.quad(ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz, argb);
            this.canvas.quad(ax, ay, az, dx, dy, dz, cx, cy, cz, bx, by, bz, argb);
        }

        private float jitter(float amount) {
            return (this.random.nextFloat() * 2.0F - 1.0F) * amount;
        }
        private record Label(Vec3d pos, String primary, String secondary) {
        }
        public record Options(int near, int far, double fade, double range, String probeStyle, float missingFrom, int tracerCount, boolean showProbes) {
        }
        public record Section(Box box, double distance, float progress) {
        }
        private record Wave(double x, double y, double z, long born) {
        }
    }

    /** Feeds every chunk and block packet to the netherite chunk tracker, as the old client did, so sections are known before the finder is turned on. */
    public static final class NetheriteHook {
        public static final NetheriteHook INSTANCE = new NetheriteHook();
        private final Bridge.Inbox inbox = new Bridge.Inbox();

        private NetheriteHook() {
        }

        @meteordevelopment.orbit.EventHandler
        private void onReceive(meteordevelopment.meteorclient.events.packets.PacketEvent.Receive event) {
            if (event.packet instanceof net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket
                || event.packet instanceof net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket
                || event.packet instanceof net.minecraft.network.packet.s2c.play.ChunkDeltaUpdateS2CPacket) {
                this.inbox.offer(event.packet);
            }
        }

        @meteordevelopment.orbit.EventHandler
        private void onTick(meteordevelopment.meteorclient.events.world.TickEvent.Pre event) {
            this.inbox.drain(NetheriteChunkTracker::onPacketApplied);
        }
    }
}
