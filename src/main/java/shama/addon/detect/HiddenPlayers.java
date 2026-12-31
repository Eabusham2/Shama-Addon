package shama.addon.detect;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import com.mojang.authlib.GameProfile;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.ints.Int2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap.Entry;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer.Form;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongConsumer;
import java.util.function.LongPredicate;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.AbstractBlock.AbstractBlockState;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.Oxidizable;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.toast.Toast.Visibility;
import net.minecraft.client.toast.Toast;
import net.minecraft.client.toast.ToastManager;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.FallingBlockEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LazyEntityReference;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.Tameable;
import net.minecraft.entity.damage.DamageType;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.mob.ShulkerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.ChatCommandSignedC2SPacket;
import net.minecraft.network.packet.c2s.play.CommandExecutionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket.Handler;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDeltaUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityDamageS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityEquipmentUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityPositionSyncS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitySetHeadYawS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityTrackerUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.ItemPickupAnimationS2CPacket;
import net.minecraft.network.packet.s2c.play.LightData;
import net.minecraft.network.packet.s2c.play.LightUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.property.Properties;
import net.minecraft.text.OrderedText;
import net.minecraft.text.StringVisitable;
import net.minecraft.text.Text;
import net.minecraft.text.TextColor;
import net.minecraft.util.Hand;
import net.minecraft.util.Language;
import net.minecraft.util.Util;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import shama.addon.util.Bridge.ModuleChat;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.orbit.EventHandler;
import shama.addon.util.Bridge;
import shama.addon.util.Reveals;

/** Finding hidden players: chunk light data, chunks that keep ticking past your simulation distance, the RTP loop that hunts with them, and the vanish heuristics. */
public final class HiddenPlayers {
    private HiddenPlayers() {
    }

    public enum LightSectionStatus {
        NORMAL,
        EMPTY_MASK,
        ZEROED_PRESENT,
        UNIFORM_MAX,
        UNKNOWN;
    }

    public static final class ChunkLightSnapshot {
        public static final int BASE_DETECT_CEILING_Y = 62;
        public final int sectionCount;
        public final int bottomSectionY;
        public final LightSectionStatus[] sky;

        public ChunkLightSnapshot(int sectionCount, int bottomSectionY) {
            this.sectionCount = sectionCount;
            this.bottomSectionY = bottomSectionY;
            this.sky = new LightSectionStatus[sectionCount + 2];
            Arrays.fill(this.sky, LightSectionStatus.UNKNOWN);
        }

        public boolean hasBaseSignal() {
            for (int i = 1; i < this.sectionCount + 1; i++) {
                if (candidate(i, this.bottomSectionY) && this.sky[i] == LightSectionStatus.ZEROED_PRESENT) {
                    return true;
                }
            }

            return false;
        }

        public static boolean candidate(int index, int bottomSectionY) {
            return (bottomSectionY + index - 1) * 16 + 15 < 62;
        }
    }

    public static final class DarkSectionCheck {
        private static final int[][] SIDES = new int[][]{{0, 1, 0}, {0, -1, 0}, {0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0}};

        private DarkSectionCheck() {
        }

        public static boolean airlessAround(ClientWorld level, int chunkX, int sectionY, int chunkZ) {
            if (!airless(level, chunkX, sectionY, chunkZ)) {
                return false;
            } else {
                for (int[] side : SIDES) {
                    if (!airless(level, chunkX + side[0], sectionY + side[1], chunkZ + side[2])) {
                        return false;
                    }
                }

                return true;
            }
        }

        private static boolean airless(ClientWorld level, int chunkX, int sectionY, int chunkZ) {
            if (sectionY >= level.getBottomSectionCoord() && sectionY <= level.getTopSectionCoord()) {
                WorldChunk chunk = level.getChunkManager().getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
                if (chunk == null) {
                    return false;
                } else {
                    ChunkSection section = chunk.getSection(chunk.sectionCoordToIndex(sectionY));
                    if (section.isEmpty()) {
                        return false;
                    } else if (!section.getBlockStateContainer().hasAny(AbstractBlockState::isAir)) {
                        return true;
                    } else {
                        for (int y = 0; y < 16; y++) {
                            for (int z = 0; z < 16; z++) {
                                for (int x = 0; x < 16; x++) {
                                    if (section.getBlockState(x, y, z).isAir()) {
                                        return false;
                                    }
                                }
                            }
                        }

                        return true;
                    }
                }
            } else {
                return true;
            }
        }
    }

    public static final class LightDataClassifier {
        private static final int NIBBLES_PER_SECTION = 2048;

        private LightDataClassifier() {
        }

        public static LightSectionStatus classifyPayload(byte[] payload) {
            if (payload != null && payload.length == 2048) {
                boolean allZero = true;
                boolean allMax = true;

                for (byte b : payload) {
                    if (b != 0) {
                        allZero = false;
                    }

                    if (b != -1) {
                        allMax = false;
                    }

                    if (!allZero && !allMax) {
                        return LightSectionStatus.NORMAL;
                    }
                }

                if (allZero) {
                    return LightSectionStatus.ZEROED_PRESENT;
                } else {
                    return allMax ? LightSectionStatus.UNIFORM_MAX : LightSectionStatus.NORMAL;
                }
            } else {
                return LightSectionStatus.UNKNOWN;
            }
        }

        public static void apply(LightData data, ChunkLightSnapshot snapshot) {
            applyTrack(data.getInitedSky(), data.getUninitedSky(), data.getSkyNibbles(), snapshot.sky);
        }

        public static int sentNotDark(LightData data, int sectionCount, int bottomSectionY) {
            BitSet mask = data.getInitedSky();
            BitSet empty = data.getUninitedSky();
            List<byte[]> updates = data.getSkyNibbles();
            int bits = 0;
            int next = 0;

            for (int i = 0; i < sectionCount + 2; i++) {
                boolean sent = mask.get(i);
                byte[] payload = sent && next < updates.size() ? updates.get(next) : null;
                if (sent) {
                    next++;
                }

                if (i >= 1 && i <= sectionCount && i < 32 && ChunkLightSnapshot.candidate(i, bottomSectionY)) {
                    if (sent) {
                        LightSectionStatus status = classifyPayload(payload);
                        if (status == LightSectionStatus.NORMAL || status == LightSectionStatus.UNIFORM_MAX) {
                            bits |= 1 << i;
                        }
                    } else if (empty.get(i)) {
                        bits |= 1 << i;
                    }
                }
            }

            return bits;
        }

        public static void applyTrack(BitSet mask, BitSet emptyMask, List<byte[]> updates, LightSectionStatus[] out) {
            int next = 0;

            for (int i = 0; i < out.length; i++) {
                if (mask.get(i)) {
                    byte[] payload = next < updates.size() ? updates.get(next) : null;
                    next++;
                    out[i] = classifyPayload(payload);
                } else if (emptyMask.get(i)) {
                    out[i] = LightSectionStatus.EMPTY_MASK;
                }
            }
        }
    }

    public static final class ChunkEntryGuard {
        private final LongOpenHashSet waiting = new LongOpenHashSet();
        private boolean inChunk;
        private long chunk;
        private boolean entryPending;

        public void reset() {
            this.inChunk = false;
            this.entryPending = false;
            this.waiting.clear();
        }

        public void update(long playerChunk, LongPredicate arrived, LongPredicate flagged, ProtectedChunkStore store) {
            if (!this.inChunk || playerChunk != this.chunk) {
                this.inChunk = true;
                this.chunk = playerChunk;
                this.entryPending = true;
                this.waiting.clear();
            }

            if (this.entryPending) {
                if (arrived.test(playerChunk)) {
                    this.entryPending = false;
                    if (!flagged.test(playerChunk)) {
                        ProtectedChunkStore.forEachInArea(ProtectedChunkStore.chunkX(playerChunk), ProtectedChunkStore.chunkZ(playerChunk), keyx -> {
                            if (!arrived.test(keyx)) {
                                this.waiting.add(keyx);
                            } else if (!flagged.test(keyx)) {
                                store.protect(keyx);
                            }
                        });
                    }
                }
            } else if (!this.waiting.isEmpty()) {
                LongIterator keys = this.waiting.iterator();

                while (keys.hasNext()) {
                    long key = keys.nextLong();
                    if (arrived.test(key)) {
                        keys.remove();
                        if (!flagged.test(key)) {
                            store.protect(key);
                        }
                    }
                }
            }
        }
    }

    public static final class VisibleChunkCache {
        private final int radius;
        private final LongOpenHashSet bases = new LongOpenHashSet();
        private final LongOpenHashSet suspects = new LongOpenHashSet();
        private final LongOpenHashSet nextBases = new LongOpenHashSet();
        private final LongOpenHashSet nextSuspects = new LongOpenHashSet();
        private boolean valid;
        private long revision;
        private int centerX;
        private int centerZ;

        public VisibleChunkCache(int radius) {
            if (radius >= 0 && radius <= 512) {
                this.radius = radius;
            } else {
                throw new IllegalArgumentException("Invalid chunk radius");
            }
        }

        public boolean update(
            long revision, int centerX, int centerZ, Long2ObjectMap<ChunkLightSnapshot> snapshots, VisibleChunkCache.Flagged flagged, LongPredicate suspect
        ) {
            if (this.valid && this.revision == revision && this.centerX == centerX && this.centerZ == centerZ) {
                return false;
            } else {
                this.nextBases.clear();
                this.nextSuspects.clear();
                int side = this.radius * 2 + 1;
                if (snapshots.size() <= side * side) {
                    ObjectIterator changed = snapshots.long2ObjectEntrySet().iterator();

                    while (changed.hasNext()) {
                        Entry<ChunkLightSnapshot> entry = (Entry<ChunkLightSnapshot>)changed.next();
                        long key = entry.getLongKey();
                        if (Math.abs((long)((int)key) - centerX) <= this.radius && Math.abs((long)((int)(key >>> 32)) - centerZ) <= this.radius) {
                            this.accept(key, (ChunkLightSnapshot)entry.getValue(), flagged, suspect);
                        }
                    }
                } else {
                    for (int dx = -this.radius; dx <= this.radius; dx++) {
                        for (int dz = -this.radius; dz <= this.radius; dz++) {
                            long key = centerX + dx & 4294967295L | (long)(centerZ + dz) << 32;
                            ChunkLightSnapshot snapshot = (ChunkLightSnapshot)snapshots.get(key);
                            if (snapshot != null) {
                                this.accept(key, snapshot, flagged, suspect);
                            }
                        }
                    }
                }

                boolean changed = !this.valid || !this.bases.equals(this.nextBases) || !this.suspects.equals(this.nextSuspects);
                if (changed) {
                    this.bases.clear();
                    this.bases.addAll(this.nextBases);
                    this.suspects.clear();
                    this.suspects.addAll(this.nextSuspects);
                }

                this.revision = revision;
                this.centerX = centerX;
                this.centerZ = centerZ;
                this.valid = true;
                return changed;
            }
        }

        private void accept(long key, ChunkLightSnapshot snapshot, VisibleChunkCache.Flagged flagged, LongPredicate suspect) {
            if (flagged.test(key, snapshot)) {
                (suspect.test(key) ? this.nextSuspects : this.nextBases).add(key);
            }
        }

        public LongOpenHashSet bases() {
            return this.bases;
        }

        public LongOpenHashSet suspects() {
            return this.suspects;
        }

        public void invalidate() {
            this.valid = false;
        }

        @FunctionalInterface
        public interface Flagged {
            boolean test(long var1, ChunkLightSnapshot var3);
        }
    }

    public static final class ProtectedChunkStore {
        public static final int RADIUS = 2;
        static final int CONFIG_VERSION = 1;
        static final long SAVE_DELAY_NANOS = 10000000000L;
        private static final long STOP_WAIT_SECONDS = 10L;
        private static final String DEFAULT_PORT_SUFFIX = ":25565";
        private static final int NAME_PART_LENGTH = 40;
        private static final long NOT_AN_INT = Long.MIN_VALUE;
        private static final Logger LOGGER = LoggerFactory.getLogger("Shama");
        private static final ProtectedChunkStore INSTANCE = new ProtectedChunkStore();
        private final Map<String, ProtectedChunkStore.Bucket> buckets = new HashMap<>();
        private final Executor writer = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "Shama Player Bypass saves");
            thread.setDaemon(true);
            return thread;
        });
        private final ConcurrentHashMap<Path, long[]> queued = new ConcurrentHashMap<>();
        private CompletableFuture<Void> lastWrite = CompletableFuture.completedFuture(null);
        private volatile boolean writeFailed;
        private ProtectedChunkStore.Bucket active;
        private boolean dirty;
        private long dirtySince;

        private ProtectedChunkStore() {
        }

        public static ProtectedChunkStore get() {
            return INSTANCE;
        }

        public static long key(int chunkX, int chunkZ) {
            return chunkX & 4294967295L | (chunkZ & 4294967295L) << 32;
        }

        public static int chunkX(long key) {
            return (int)key;
        }

        public static int chunkZ(long key) {
            return (int)(key >>> 32);
        }

        public static String serverKey(String address) {
            String key = address == null ? "" : address.trim().toLowerCase(Locale.ROOT);
            if (key.endsWith(":25565")) {
                key = key.substring(0, key.length() - ":25565".length());
            }

            return key.isEmpty() ? "unknown" : key;
        }

        public static String singleplayerKey(String worldFolder) {
            return "singleplayer/" + worldFolder;
        }

        public static void forEachInArea(int centerX, int centerZ, LongConsumer action) {
            for (int x = centerX - 2; x <= centerX + 2; x++) {
                for (int z = centerZ - 2; z <= centerZ + 2; z++) {
                    action.accept(key(x, z));
                }
            }
        }

        public static String fileName(String server, String dimension) {
            try {
                byte[] digest = MessageDigest.getInstance("SHA-256").digest((server + "\n" + dimension).getBytes(StandardCharsets.UTF_8));
                String hash = HexFormat.of().formatHex(digest, 0, 8);
                return readable(server) + "_" + readable(dimension) + "-" + hash + ".json";
            } catch (NoSuchAlgorithmException var4) {
                throw new IllegalStateException("SHA-256 is always available", var4);
            }
        }

        public void select(String server, String dimension) {
            if (server != null && dimension != null) {
                String name = fileName(server, dimension);
                ProtectedChunkStore.Bucket bucket = this.buckets.get(name);
                if (bucket == null) {
                    bucket = new ProtectedChunkStore.Bucket(this.directory().resolve(name), server, dimension);
                    load(bucket);
                    this.buckets.put(name, bucket);
                }

                this.active = bucket;
            } else {
                this.active = null;
            }
        }

        public boolean isProtected(long chunk) {
            return this.active != null && this.active.chunks.contains(chunk);
        }

        public boolean protect(long chunk) {
            if (this.active != null && this.active.chunks.add(chunk)) {
                this.changed(this.active);
                return true;
            } else {
                return false;
            }
        }

        public boolean flagAllowed(long chunk, boolean alreadyFlagged) {
            return alreadyFlagged || !this.isProtected(chunk);
        }

        public void tickAutosave() {
            this.retryFailedWrites();
            if (this.dirty && System.nanoTime() - this.dirtySince >= 10000000000L) {
                this.saveChanged();
            }
        }

        public void flush() {
            this.retryFailedWrites();
            if (this.dirty) {
                this.saveChanged();
            }
        }

        public void flushAndWait() {
            this.flush();

            try {
                this.lastWrite.get(10L, TimeUnit.SECONDS);
            } catch (InterruptedException var2) {
                Thread.currentThread().interrupt();
            } catch (TimeoutException | ExecutionException var3) {
                LOGGER.warn("[Shama] Player Bypass protected chunks may not all be saved", var3);
            }
        }

        private void changed(ProtectedChunkStore.Bucket bucket) {
            if (!bucket.readOnly) {
                bucket.dirty = true;
                if (!this.dirty) {
                    this.dirty = true;
                    this.dirtySince = System.nanoTime();
                }
            }
        }

        private void retryFailedWrites() {
            if (this.writeFailed) {
                this.writeFailed = false;

                for (ProtectedChunkStore.Bucket bucket : this.buckets.values()) {
                    if (bucket.writeFailed) {
                        bucket.writeFailed = false;
                        this.changed(bucket);
                    }
                }
            }
        }

        private void saveChanged() {
            this.dirty = false;

            for (ProtectedChunkStore.Bucket bucket : this.buckets.values()) {
                if (bucket.dirty) {
                    bucket.dirty = false;
                    this.save(bucket);
                }
            }
        }

        private void save(ProtectedChunkStore.Bucket bucket) {
            if (this.queued.put(bucket.file, bucket.chunks.toLongArray()) == null) {
                this.lastWrite = CompletableFuture.runAsync(() -> this.writeQueued(bucket), this.writer);
            }
        }

        private void writeQueued(ProtectedChunkStore.Bucket bucket) {
            long[] chunks = this.queued.remove(bucket.file);
            if (chunks != null) {
                try {
                    write(bucket, chunks);
                } catch (RuntimeException | IOException var4) {
                    LOGGER.warn("[Shama] Failed to save Player Bypass protected chunks to {}", bucket.file, var4);
                    bucket.writeFailed = true;
                    this.writeFailed = true;
                }
            }
        }

        private static void write(ProtectedChunkStore.Bucket bucket, long[] chunks) throws IOException {
            Files.createDirectories(bucket.file.getParent());
            Path tmp = bucket.file.resolveSibling(bucket.file.getFileName() + ".tmp");
            JsonWriter json = new JsonWriter(Files.newBufferedWriter(tmp));

            try {
                json.beginObject();
                json.name("version").value(1L);
                json.name("server").value(bucket.server);
                json.name("dimension").value(bucket.dimension);
                json.name("count").value(chunks.length);
                json.name("chunks").beginArray();

                for (long chunk : chunks) {
                    json.value(chunkX(chunk)).value(chunkZ(chunk));
                }

                json.endArray();
                json.endObject();
            } catch (Throwable var11) {
                try {
                    json.close();
                } catch (Throwable var9) {
                    var11.addSuppressed(var9);
                }

                throw var11;
            }

            json.close();

            try {
                Files.move(tmp, bucket.file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException var10) {
                Files.move(tmp, bucket.file, StandardCopyOption.REPLACE_EXISTING);
            }
        }

        private static void load(ProtectedChunkStore.Bucket bucket) {
            if (Files.isRegularFile(bucket.file)) {
                int version = 0;

                try {
                    JsonReader json = new JsonReader(Files.newBufferedReader(bucket.file));

                    try {
                        long maxChunks = Files.size(bucket.file) / 4L;
                        json.beginObject();

                        while (json.hasNext()) {
                            String var5 = json.nextName();
                            switch (var5) {
                                case "version":
                                    version = json.nextInt();
                                    break;
                                case "count":
                                    long count = wholeInt(json);
                                    if (count > 0L) {
                                        bucket.chunks.ensureCapacity((int)Math.min(count, maxChunks));
                                    }
                                    break;
                                case "chunks":
                                    if (json.peek() == JsonToken.BEGIN_ARRAY) {
                                        readChunks(json, bucket.chunks);
                                    } else {
                                        json.skipValue();
                                    }
                                    break;
                                default:
                                    json.skipValue();
                            }
                        }

                        json.endObject();
                    } catch (Throwable var10) {
                        try {
                            json.close();
                        } catch (Throwable var9) {
                            var10.addSuppressed(var9);
                        }

                        throw var10;
                    }

                    json.close();
                } catch (RuntimeException | IOException var11) {
                    LOGGER.warn("[Shama] Failed to load Player Bypass protected chunks from {}; preserving the file", bucket.file, var11);
                    bucket.chunks.clear();
                    bucket.readOnly = true;
                    return;
                }

                if (version > 1) {
                    LOGGER.warn(
                        "[Shama] Player Bypass protected chunks file {} is version {}, newer than supported {}; skipping load",
                        new Object[]{bucket.file, version, 1}
                    );
                    bucket.chunks.clear();
                    bucket.readOnly = true;
                }
            }
        }

        private static void readChunks(JsonReader json, LongOpenHashSet into) throws IOException {
            json.beginArray();
            int index = 0;
            long x = Long.MIN_VALUE;

            while (json.hasNext()) {
                long value = wholeInt(json);
                if ((index++ & 1) == 0) {
                    x = value;
                } else if (x != Long.MIN_VALUE && value != Long.MIN_VALUE) {
                    into.add(key((int)x, (int)value));
                }
            }

            json.endArray();
        }

        private static long wholeInt(JsonReader json) throws IOException {
            if (json.peek() != JsonToken.NUMBER) {
                json.skipValue();
                return Long.MIN_VALUE;
            } else {
                double value = json.nextDouble();
                return value == Math.rint(value) && !(value < -2.1474836E9F) && !(value > 2.147483647E9) ? (long)value : Long.MIN_VALUE;
            }
        }

        private static String readable(String key) {
            StringBuilder out = new StringBuilder(Math.min(key.length(), 40));

            for (int i = 0; i < key.length() && out.length() < 40; i++) {
                char c = Character.toLowerCase(key.charAt(i));
                out.append((c < 'a' || c > 'z') && (c < '0' || c > '9') && c != '.' && c != '-' ? '_' : c);
            }

            return out.toString();
        }

        private Path directory() {
            return FabricLoader.getInstance().getConfigDir().resolve("shama-addon").resolve("playerbypass-protected");
        }
        private static final class Bucket {
            final Path file;
            final String server;
            final String dimension;
            final LongOpenHashSet chunks = new LongOpenHashSet();
            boolean readOnly;
            boolean dirty;
            volatile boolean writeFailed;

            Bucket(Path file, String server, String dimension) {
                this.file = file;
                this.server = server;
                this.dimension = dimension;
            }
        }
    }

    public static final class PlayerBypassLightTracker {
        private static final Logger LOGGER = LoggerFactory.getLogger("Shama");
        private static final Long2ObjectOpenHashMap<ChunkLightSnapshot> SNAPSHOTS = new Long2ObjectOpenHashMap();
        private static final LongOpenHashSet ALERTED = new LongOpenHashSet();
        private static final LongOpenHashSet SUSPECT = new LongOpenHashSet();
        static final int SUSPECT_TURNED_DARK = 1;
        static final int SUSPECT_AIRLESS = 2;
        private static final Long2IntOpenHashMap SENT_NOT_DARK = new Long2IntOpenHashMap();
        private static final int MAX_REMEMBERED_CHUNKS = 250000;
        private static String sentPlace;
        private static final Long2ObjectOpenHashMap<ChunkLightSnapshot> HELD = new Long2ObjectOpenHashMap();
        private static final ChunkEntryGuard ENTRY_GUARD = new ChunkEntryGuard();
        private static final ProtectedChunkStore PROTECTED_CHUNKS = ProtectedChunkStore.get();
        private static ClientWorld lastLevel;
        private static PlayerBypassLightTracker.SpottedListener spottedListener;
        private static long visibilityRevision;

        private PlayerBypassLightTracker() {
        }

        public static void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            syncLevel(mc);
            ClientPlayerEntity player = mc.player;
            if (lastLevel != null && player != null) {
                ENTRY_GUARD.update(player.getChunkPos().toLong(), PlayerBypassLightTracker::isLoaded, PlayerBypassLightTracker::isFlaggedOrHeld, PROTECTED_CHUNKS);
            }

            PROTECTED_CHUNKS.tickAutosave();
        }

        public static void onPacketApplied(Packet<?> packet) {
            int chunkX;
            int chunkZ;
            LightData data;
            if (packet instanceof ChunkDataS2CPacket chunk) {
                chunkX = chunk.getChunkX();
                chunkZ = chunk.getChunkZ();
                data = chunk.getLightData();
            } else {
                if (!(packet instanceof LightUpdateS2CPacket light)) {
                    return;
                }

                chunkX = light.getChunkX();
                chunkZ = light.getChunkZ();
                data = light.getData();
            }

            MinecraftClient mc = MinecraftClient.getInstance();
            ClientWorld level = mc.world;
            syncLevel(mc);
            if (level != null && data != null) {
                if (mc.player != null && mc.player.getY() < 0.0) {
                    hold(chunkX, chunkZ, data, level.countVerticalSections(), level.getBottomSectionCoord());
                } else {
                    ingest(chunkX, chunkZ, data, level.countVerticalSections(), level.getBottomSectionCoord());
                }

                rememberNotDark(chunkX, chunkZ, data, level.countVerticalSections(), level.getBottomSectionCoord());
                visibilityRevision++;
            }
        }

        private static void rememberNotDark(int chunkX, int chunkZ, LightData data, int sectionCount, int bottomSectionY) {
            int bits = LightDataClassifier.sentNotDark(data, sectionCount, bottomSectionY);
            if (bits != 0) {
                if (SENT_NOT_DARK.size() >= 250000) {
                    SENT_NOT_DARK.clear();
                }

                long key = ChunkPos.toLong(chunkX, chunkZ);
                SENT_NOT_DARK.put(key, SENT_NOT_DARK.get(key) | bits);
            }
        }

        private static void syncLevel(MinecraftClient mc) {
            ClientWorld level = mc.world;
            if (level != lastLevel) {
                visibilityRevision++;
                SNAPSHOTS.clear();
                ALERTED.clear();
                SUSPECT.clear();
                HELD.clear();
                ENTRY_GUARD.reset();
                lastLevel = level;
                PROTECTED_CHUNKS.flush();
                if (level == null) {
                    PROTECTED_CHUNKS.select(null, null);
                } else {
                    String world = worldKey(mc);
                    String dimension = level.getRegistryKey().getValue().toString();
                    String place = world + "\n" + dimension;
                    if (!place.equals(sentPlace)) {
                        SENT_NOT_DARK.clear();
                        sentPlace = place;
                    }

                    PROTECTED_CHUNKS.select(world, dimension);
                }
            }
        }

        private static String worldKey(MinecraftClient mc) {
            IntegratedServer local = mc.getServer();
            if (local != null) {
                Path folder = local.getSavePath(WorldSavePath.ROOT).normalize().getFileName();
                return ProtectedChunkStore.singleplayerKey(folder == null ? "world" : folder.toString());
            } else {
                ServerInfo server = mc.getCurrentServerEntry();
                return ProtectedChunkStore.serverKey(server == null ? null : server.address);
            }
        }

        private static void ingest(int chunkX, int chunkZ, LightData data, int sectionCount, int bottomSectionY) {
            long key = ChunkPos.toLong(chunkX, chunkZ);
            if (HELD.containsKey(key)) {
                hold(chunkX, chunkZ, data, sectionCount, bottomSectionY);
            }

            ChunkLightSnapshot snapshot = (ChunkLightSnapshot)SNAPSHOTS.get(key);
            boolean wasFlagged = snapshot != null && isFlagged(key, snapshot);
            if (snapshot == null || snapshot.sectionCount != sectionCount || snapshot.bottomSectionY != bottomSectionY) {
                snapshot = new ChunkLightSnapshot(sectionCount, bottomSectionY);
                SNAPSHOTS.put(key, snapshot);
            }

            try {
                LightDataClassifier.apply(data, snapshot);
            } catch (Throwable var11) {
                LOGGER.error("Player Bypass light ingest failed for chunk {}, {}", new Object[]{chunkX, chunkZ, var11});
                return;
            }

            boolean flagged = snapshot.hasBaseSignal();
            if (flagged && !PROTECTED_CHUNKS.flagAllowed(key, wasFlagged)) {
                SNAPSHOTS.remove(key);
            } else {
                int suspect = flagged ? suspicion(key, chunkX, chunkZ, snapshot) : 0;
                if (flagged && suspect != 0) {
                    SUSPECT.add(key);
                } else if (flagged) {
                    SUSPECT.remove(key);
                    if (spottedListener != null && ALERTED.add(key)) {
                        spottedListener.onChunkSpotted(chunkX, chunkZ);
                    }
                } else if (!ALERTED.contains(key)) {
                    SNAPSHOTS.remove(key);
                    SUSPECT.remove(key);
                }
            }
        }

        private static int suspicion(long key, int chunkX, int chunkZ, ChunkLightSnapshot snapshot) {
            int sentNotDark = SENT_NOT_DARK.get(key);
            int why = 0;

            for (int i = 1; i < snapshot.sectionCount + 1; i++) {
                if (ChunkLightSnapshot.candidate(i, snapshot.bottomSectionY) && snapshot.sky[i] == LightSectionStatus.ZEROED_PRESENT) {
                    if (i < 32 && (sentNotDark >>> i & 1) != 0) {
                        why |= 1;
                    } else {
                        if (lastLevel == null || !DarkSectionCheck.airlessAround(lastLevel, chunkX, snapshot.bottomSectionY + i - 1, chunkZ)) {
                            return 0;
                        }

                        why |= 2;
                    }
                }
            }

            return why;
        }

        private static void hold(int chunkX, int chunkZ, LightData data, int sectionCount, int bottomSectionY) {
            long key = ChunkPos.toLong(chunkX, chunkZ);
            ChunkLightSnapshot snapshot = (ChunkLightSnapshot)HELD.get(key);
            if (snapshot == null || snapshot.sectionCount != sectionCount || snapshot.bottomSectionY != bottomSectionY) {
                snapshot = new ChunkLightSnapshot(sectionCount, bottomSectionY);
            }

            try {
                LightDataClassifier.apply(data, snapshot);
            } catch (Throwable var9) {
                LOGGER.error("Player Bypass light hold failed for chunk {}, {}", new Object[]{chunkX, chunkZ, var9});
                return;
            }

            if (snapshot.hasBaseSignal() && PROTECTED_CHUNKS.flagAllowed(key, false)) {
                HELD.put(key, snapshot);
            } else {
                HELD.remove(key);
            }
        }

        public static void setSpottedListener(PlayerBypassLightTracker.SpottedListener listener) {
            spottedListener = listener;
        }

        public static Long2ObjectMap<ChunkLightSnapshot> snapshots() {
            return SNAPSHOTS;
        }

        public static long visibilityRevision() {
            return visibilityRevision;
        }

        public static boolean isSuspect(long chunkKey) {
            return SUSPECT.contains(chunkKey);
        }

        public static boolean isFlagged(long chunkKey, ChunkLightSnapshot snapshot) {
            return ALERTED.contains(chunkKey) || snapshot.hasBaseSignal();
        }

        public static boolean isFlagged(long chunkKey) {
            ChunkLightSnapshot snapshot = (ChunkLightSnapshot)SNAPSHOTS.get(chunkKey);
            return snapshot != null && isFlagged(chunkKey, snapshot);
        }

        private static boolean isFlaggedOrHeld(long chunkKey) {
            return isFlagged(chunkKey) || HELD.containsKey(chunkKey);
        }

        private static boolean isLoaded(long chunkKey) {
            return lastLevel != null && lastLevel.getChunkManager().isChunkLoaded(ChunkPos.getPackedX(chunkKey), ChunkPos.getPackedZ(chunkKey));
        }

        @FunctionalInterface
        public interface SpottedListener {
            void onChunkSpotted(int var1, int var2);
        }
    }

    public record RtpReply(RtpReply.Kind kind, long millis, long nextUseMs) {
        public static final RtpReply NONE = new RtpReply(RtpReply.Kind.NONE, 0L);
        private static final Pattern FORMATTING = Pattern.compile("§.");
        private static final Pattern DURATION = Pattern.compile(
            "(\\d+(?:[.,]\\d+)?)\\s*(hours?|hrs?|saat|h|minutes?|mins?|dakika|dk|m|seconds?|secs?|saniye|sn|s)(?![a-z])"
        );
        private static final Pattern CLOCK = Pattern.compile("(?<![\\d:])(\\d{1,2}):(\\d{2})(?![\\d:])");
        private static final Pattern BRACKET_TIME = Pattern.compile("[\\[(<]\\s*\\d{1,2}:\\d{2}(?::\\d{2})?\\s*(?:[ap]m)?\\s*[\\])>]");
        private static final Pattern LEADING_TIME = Pattern.compile("^\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s?[ap]m)?(?![\\d:])(?!\\s*(?:left|remaining|kaldi|kalan))");
        private static final Pattern SENTENCE = Pattern.compile("\\.(?!\\d)|[!?|;]");
        private static final String SMALL_CAPS = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀѕꜱᴛᴜᴠᴡʏᴢ";
        private static final String SMALL_CAPS_PLAIN = "abcdefghijklmnopqrsstuvwyz";
        private static final String TURKISH = "ıİşŞğĞüÜöÖçÇ";
        private static final String TURKISH_PLAIN = "iissgguuoocc";
        private static final String CHAT_SEPARATORS = ":>»›≫➤➜→⇒|";
        private static final String[] UNKNOWN = new String[]{
            "unknown command", "unknown or incomplete command", "bilinmeyen komut", "komut bulunamadi", "boyle bir komut yok"
        };
        private static final String[] NO_PERMISSION = new String[]{
            "no permission",
            "don't have permission",
            "dont have permission",
            "do not have permission",
            "not have permission",
            "insufficient permission",
            "not allowed to use",
            "yetkin yok",
            "yetkiniz yok",
            "iznin yok",
            "izniniz yok",
            "yetkiniz bulunmuyor",
            "izniniz bulunmuyor"
        };
        private static final String[] COMBAT = new String[]{"combat", "savasta", "savas modunda", "pvp modunda", "pvp'de", "pvpde", "kombat"};
        private static final String[] COMBAT_STRONG = new String[]{
            "in combat", "combat tag", "combat-tag", "combattag", "savasta", "savas modunda", "pvp modunda", "pvp'de", "pvpde"
        };
        private static final String[] COMBAT_OVER = new String[]{
            "no longer in combat", "out of combat", "left combat", "not in combat", "savastan ciktin", "artik savasta degil"
        };
        private static final String[] COOLDOWN_STRONG = new String[]{
            "cooldown", "cool down", "again", "another", "next teleport", "next rtp", "next use", "tekrar", "yeniden", "bekleme suresi"
        };
        private static final String[] COOLDOWN_WEAK = new String[]{"wait", "bekle", "before", "until", "remaining", "kalan", "sonra"};
        private static final String[] WARMUP = new String[]{
            "teleporting in",
            "teleporting you in",
            "teleport in",
            "teleported in",
            "teleportation in",
            "teleportation will",
            "teleport will",
            "will be teleported",
            "will teleport",
            "before teleporting",
            "before you teleport",
            "before being teleported",
            "don't move",
            "dont move",
            "do not move",
            "stand still",
            "isinlaniyor",
            "isinlanacak",
            "isinlanmaya",
            "hareket etme"
        };
        private static final String[] PROGRESS = new String[]{"teleporting", "searching", "looking for a", "finding a", "araniyor", "konum bul"};
        private static final String[] CANCEL = new String[]{"cancel", "iptal", "you moved", "hareket ettin", "aborted"};

        public RtpReply(RtpReply.Kind kind, long millis) {
            this(kind, millis, -1L);
        }

        public static RtpReply parse(String raw) {
            String text = normalize(raw);
            if (text.isEmpty()) {
                return NONE;
            } else if (containsAny(text, UNKNOWN)) {
                return new RtpReply(RtpReply.Kind.UNKNOWN_COMMAND, 0L);
            } else if (containsAny(text, NO_PERMISSION)) {
                return new RtpReply(RtpReply.Kind.NO_PERMISSION, 0L);
            } else {
                text = LEADING_TIME.matcher(BRACKET_TIME.matcher(text).replaceAll(" ").trim()).replaceFirst("").trim();
                String[] sentences = SENTENCE.split(text);
                long any = -1L;
                long strong = -1L;
                long warm = -1L;
                long weak = -1L;

                for (String sentence : sentences) {
                    long ms = durationMs(sentence);
                    if (ms >= 0L) {
                        if (any < 0L) {
                            any = ms;
                        }

                        if (containsAny(sentence, COOLDOWN_STRONG)) {
                            if (strong < 0L) {
                                strong = ms;
                            }
                        } else if (containsAny(sentence, WARMUP)) {
                            if (warm < 0L) {
                                warm = ms;
                            }
                        } else if (containsAny(sentence, COOLDOWN_WEAK) && weak < 0L) {
                            weak = ms;
                        }
                    }
                }

                boolean warmupWords = containsAny(text, WARMUP);
                if (!containsAny(text, COMBAT) || containsAny(text, COMBAT_OVER) || warmupWords && (warm >= 0L || !containsAny(text, COMBAT_STRONG))) {
                    boolean cancel = containsAny(text, CANCEL);
                    if (any < 0L) {
                        if (cancel) {
                            return new RtpReply(RtpReply.Kind.CANCELLED, 0L);
                        } else {
                            return !warmupWords && !containsAny(text, PROGRESS) ? NONE : new RtpReply(RtpReply.Kind.WARMUP, 0L);
                        }
                    } else if (warm >= 0L && strong >= 0L) {
                        return new RtpReply(RtpReply.Kind.WARMUP, warm, strong);
                    } else if (containsAny(text, COOLDOWN_STRONG)) {
                        return new RtpReply(RtpReply.Kind.COOLDOWN, strong >= 0L ? strong : any);
                    } else if (warmupWords) {
                        return new RtpReply(RtpReply.Kind.WARMUP, warm >= 0L ? warm : any);
                    } else if (cancel) {
                        return new RtpReply(RtpReply.Kind.CANCELLED, 0L);
                    } else {
                        return containsAny(text, COOLDOWN_WEAK) ? new RtpReply(RtpReply.Kind.COOLDOWN, weak >= 0L ? weak : any) : NONE;
                    }
                } else {
                    return new RtpReply(RtpReply.Kind.COMBAT, 0L);
                }
            }
        }

        public static long durationMs(String normalized) {
            Matcher matcher = DURATION.matcher(normalized);
            double total = 0.0;
            boolean found = false;

            while (matcher.find()) {
                double value;
                try {
                    value = Double.parseDouble(matcher.group(1).replace(',', '.'));
                } catch (NumberFormatException var8) {
                    continue;
                }

                total += value * unitMs(matcher.group(2));
                found = true;
            }

            if (found) {
                return Math.round(total);
            } else {
                Matcher clock = CLOCK.matcher(normalized);
                return clock.find() ? (Integer.parseInt(clock.group(1)) * 60L + Integer.parseInt(clock.group(2))) * 1000L : -1L;
            }
        }

        private static long unitMs(String unit) {
            return switch (unit) {
                case "h", "hr", "hrs", "hour", "hours", "saat" -> 3600000L;
                case "m", "min", "mins", "minute", "minutes", "dakika", "dk" -> 60000L;
                default -> 1000L;
            };
        }

        public static boolean looksLikePlayerChat(String raw, Iterable<String> names) {
            String text = normalize(raw);
            if (text.isEmpty()) {
                return false;
            } else {
                for (String name : names) {
                    if (name != null && !name.isBlank()) {
                        String needle = name.toLowerCase(Locale.ROOT);

                        for (int at = text.indexOf(needle); at >= 0; at = text.indexOf(needle, at + 1)) {
                            int end = at + needle.length();
                            if ((at <= 0 || !nameChar(text.charAt(at - 1))) && (end >= text.length() || !nameChar(text.charAt(end))) && separatorAfter(text, end)) {
                                return true;
                            }
                        }
                    }
                }

                return false;
            }
        }

        private static boolean nameChar(char c) {
            return c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_';
        }

        private static boolean separatorAfter(String text, int from) {
            int i = from;

            while (i < text.length() && i - from < 3 && " ])}".indexOf(text.charAt(i)) >= 0) {
                i++;
            }

            if (i >= text.length()) {
                return false;
            } else {
                char c = text.charAt(i);
                return ":>»›≫➤➜→⇒|".indexOf(c) >= 0 ? true : (c == '-' || c == '=') && i + 1 < text.length() && text.charAt(i + 1) == '>';
            }
        }

        public static String normalize(String raw) {
            if (raw == null) {
                return "";
            } else {
                String text = FORMATTING.matcher(raw).replaceAll("");
                StringBuilder out = new StringBuilder(text.length());

                for (int i = 0; i < text.length(); i++) {
                    char c = text.charAt(i);
                    int small = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀѕꜱᴛᴜᴠᴡʏᴢ".indexOf(c);
                    int turkish = "ıİşŞğĞüÜöÖçÇ".indexOf(c);
                    if (small >= 0) {
                        out.append("abcdefghijklmnopqrsstuvwyz".charAt(small));
                    } else if (turkish >= 0) {
                        out.append("iissgguuoocc".charAt(turkish));
                    } else if (c == 8217 || c == 8216) {
                        out.append('\'');
                    } else if (c != 775) {
                        out.append(c);
                    }
                }

                return out.toString().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
            }
        }

        private static boolean containsAny(String text, String[] words) {
            for (String word : words) {
                if (text.contains(word)) {
                    return true;
                }
            }

            return false;
        }
        public static enum Kind {
            NONE,
            COOLDOWN,
            WARMUP,
            CANCELLED,
            UNKNOWN_COMMAND,
            NO_PERMISSION,
            COMBAT;
        }
    }

    public static final class AutoRtpLoop {
        public static final long MIN_DELAY_MS = 3000L;
        public static final long MIN_SCAN_MS = 2000L;
        public static final long MIN_TIMEOUT_MS = 3000L;
        public static final long COOLDOWN_MARGIN_MS = 1000L;
        public static final long MAX_COOLDOWN_MS = 900000L;
        public static final long MAX_WARMUP_MS = 60000L;
        public static final long REJECT_GRACE_MS = 2000L;
        public static final long SETTLE_MS = 1500L;
        public static final long MAX_SETTLE_MS = 8000L;
        public static final long LATE_LANDING_MS = 5000L;
        public static final int MAX_FAILS_IN_ROW = 5;
        private static final long NEVER = -2305843009213693952L;
        private AutoRtpLoop.Phase phase = AutoRtpLoop.Phase.OFF;
        private int sent;
        private int landings;
        private int failsInRow;
        private boolean rejected;
        private boolean tryLanded;
        private boolean tryRefunded;
        private long lastSendAt = -2305843009213693952L;
        private long cooldownUntil;
        private long nextSendAt;
        private long holdUntil;
        private long deadline;
        private long scanUntil;
        private long waitingSince;
        private long tryEndedAt = -2305843009213693952L;
        private long lastDataAt = -2305843009213693952L;

        public void start(long now, AutoRtpLoop.Config config) {
            this.phase = AutoRtpLoop.Phase.WAITING;
            this.sent = 0;
            this.landings = 0;
            this.failsInRow = 0;
            this.rejected = false;
            this.tryLanded = false;
            this.tryRefunded = false;
            this.nextSendAt = this.lastSendAt == -2305843009213693952L ? now : Math.max(now, this.lastSendAt + config.delayMs());
            this.holdUntil = 0L;
            this.waitingSince = now;
            this.tryEndedAt = -2305843009213693952L;
            this.lastDataAt = -2305843009213693952L;
        }

        public void stop() {
            this.phase = AutoRtpLoop.Phase.OFF;
        }

        public void forgetCooldown() {
            this.cooldownUntil = 0L;
        }

        public AutoRtpLoop.Step tick(long now, AutoRtpLoop.Config config) {
            switch (this.phase) {
                case WAITING:
                    if (now < this.sendAt()) {
                        return AutoRtpLoop.Step.NONE;
                    } else {
                        if (config.maxRtps() > 0 && this.sent >= config.maxRtps()) {
                            return AutoRtpLoop.Step.LIMIT;
                        }

                        this.sent++;
                        this.lastSendAt = now;
                        this.deadline = now + config.timeoutMs();
                        this.rejected = false;
                        this.tryLanded = false;
                        this.tryRefunded = false;
                        this.phase = AutoRtpLoop.Phase.TELEPORTING;
                        return AutoRtpLoop.Step.SEND;
                    }
                case TELEPORTING:
                    if (now < this.deadline) {
                        return AutoRtpLoop.Step.NONE;
                    } else {
                        if (this.rejected) {
                            this.sent = Math.max(0, this.sent - 1);
                            this.tryRefunded = true;
                        } else {
                            if (this.failsInRow + 1 >= 5) {
                                this.failsInRow = 5;
                                return AutoRtpLoop.Step.GAVE_UP;
                            }

                            this.failsInRow++;
                        }

                        this.toWaiting(now, config);
                        return AutoRtpLoop.Step.TIMED_OUT;
                    }
                case SCANNING:
                    if (now < this.scanUntil) {
                        return AutoRtpLoop.Step.NONE;
                    }

                    this.toWaiting(now, config);
                    return AutoRtpLoop.Step.SCAN_CLEAR;
                default:
                    return AutoRtpLoop.Step.NONE;
            }
        }

        public void landed(long now, AutoRtpLoop.Config config) {
            if (this.phase == AutoRtpLoop.Phase.TELEPORTING) {
                this.phase = AutoRtpLoop.Phase.SCANNING;
                this.landings++;
                this.failsInRow = 0;
                this.rejected = false;
                this.tryLanded = true;
                this.scanUntil = now + config.scanMs();
            }
        }

        public void relanded(long now, AutoRtpLoop.Config config) {
            if (this.phase == AutoRtpLoop.Phase.SCANNING) {
                this.scanUntil = Math.max(this.scanUntil, now + config.scanMs());
            }
        }

        public boolean landedLate(long now, AutoRtpLoop.Config config) {
            if (this.phase == AutoRtpLoop.Phase.WAITING && this.tryEndedAt != -2305843009213693952L && now - this.tryEndedAt <= 5000L) {
                if (!this.tryLanded) {
                    this.landings++;
                    if (this.tryRefunded) {
                        this.sent++;
                    }
                }

                this.phase = AutoRtpLoop.Phase.SCANNING;
                this.failsInRow = 0;
                this.rejected = false;
                this.tryLanded = true;
                this.tryRefunded = false;
                this.tryEndedAt = -2305843009213693952L;
                this.scanUntil = now + config.scanMs();
                return true;
            } else {
                return false;
            }
        }

        public void cooldown(long now, long ms) {
            if (this.phase != AutoRtpLoop.Phase.OFF) {
                this.nextUseIn(now, ms);
                if (this.phase == AutoRtpLoop.Phase.TELEPORTING) {
                    this.rejected = true;
                    this.deadline = Math.min(this.deadline, now + 2000L);
                }
            }
        }

        public void nextUseIn(long now, long ms) {
            if (this.phase != AutoRtpLoop.Phase.OFF) {
                long wait = Math.min(900000L, Math.max(0L, ms)) + 1000L;
                this.cooldownUntil = Math.max(this.cooldownUntil, now + wait);
            }
        }

        public void warmup(long now, long ms, AutoRtpLoop.Config config) {
            if (this.phase == AutoRtpLoop.Phase.TELEPORTING && !this.rejected) {
                this.deadline = Math.max(this.deadline, now + Math.min(60000L, Math.max(0L, ms)) + config.timeoutMs());
            }
        }

        public void extend(long now, AutoRtpLoop.Config config) {
            if (this.phase == AutoRtpLoop.Phase.TELEPORTING) {
                this.deadline = Math.max(this.deadline, now + config.timeoutMs());
            }
        }

        public void cancelled(long now) {
            if (this.phase == AutoRtpLoop.Phase.TELEPORTING && !this.rejected) {
                this.deadline = Math.min(this.deadline, now);
            }
        }

        public void interrupt(long now, AutoRtpLoop.Config config) {
            if (this.phase == AutoRtpLoop.Phase.TELEPORTING || this.phase == AutoRtpLoop.Phase.SCANNING) {
                this.toWaiting(now, config);
            }
        }

        public void holdUntil(long until) {
            this.holdUntil = Math.max(this.holdUntil, until);
        }

        public void dataArrived(long now) {
            this.lastDataAt = now;
        }

        private void toWaiting(long now, AutoRtpLoop.Config config) {
            this.phase = AutoRtpLoop.Phase.WAITING;
            this.rejected = false;
            this.nextSendAt = Math.max(now, this.lastSendAt + config.delayMs());
            this.waitingSince = now;
            this.tryEndedAt = now;
        }

        private long readyAt() {
            long at = Math.max(this.nextSendAt, Math.max(this.holdUntil, this.cooldownUntil));
            return this.lastSendAt == -2305843009213693952L ? at : Math.max(at, this.lastSendAt + 3000L);
        }

        private long settleUntil() {
            return this.lastDataAt == -2305843009213693952L ? 0L : Math.min(this.lastDataAt + 1500L, this.waitingSince + 8000L);
        }

        private long sendAt() {
            return Math.max(this.readyAt(), this.settleUntil());
        }

        public AutoRtpLoop.Phase phase() {
            return this.phase;
        }

        public boolean running() {
            return this.phase != AutoRtpLoop.Phase.OFF;
        }

        public boolean awaitingTeleport() {
            return this.phase == AutoRtpLoop.Phase.TELEPORTING && !this.rejected;
        }

        public int sent() {
            return this.sent;
        }

        public int landings() {
            return this.landings;
        }

        public boolean sentWithin(long now, long ms) {
            return this.lastSendAt != -2305843009213693952L && now - this.lastSendAt <= ms;
        }

        public long nextSendIn(long now) {
            return Math.max(0L, this.sendAt() - now);
        }

        public boolean settling(long now) {
            return this.phase == AutoRtpLoop.Phase.WAITING && now >= this.readyAt() && now < this.settleUntil();
        }

        public long cooldownLeft(long now) {
            return Math.max(0L, this.cooldownUntil - now);
        }

        public long scanLeft(long now) {
            return this.phase == AutoRtpLoop.Phase.SCANNING ? Math.max(0L, this.scanUntil - now) : 0L;
        }
        public record Config(long scanMs, long delayMs, long timeoutMs, int maxRtps) {
            public Config(long scanMs, long delayMs, long timeoutMs, int maxRtps) {
                scanMs = Math.max(2000L, scanMs);
                delayMs = Math.max(3000L, delayMs);
                timeoutMs = Math.max(3000L, timeoutMs);
                maxRtps = Math.max(0, maxRtps);
                this.scanMs = scanMs;
                this.delayMs = delayMs;
                this.timeoutMs = timeoutMs;
                this.maxRtps = maxRtps;
            }
        }
        public static enum Phase {
            OFF,
            WAITING,
            TELEPORTING,
            SCANNING;
        }
        public static enum Step {
            NONE,
            SEND,
            TIMED_OUT,
            SCAN_CLEAR,
            LIMIT,
            GAVE_UP;
        }
    }

    public static final class SimulationSignals {
        private static final int RECENT = 6;
        private static final long SECOND = 1000000000L;
        private static final long CHUNK_SETTLE = 3000000000L;
        private static final long FRESH_ENTITY = 2000000000L;
        private static final long WANDER_MEMORY = 60000000000L;
        private static final long TELEPORT_QUIET = 2000000000L;
        private static final long LIGHTNING_LIFE = 3000000000L;
        private static final long UNDERGROUND_HOLD = 3000000000L;
        private static final long FROZEN_AFTER = 40000000000L;
        private static final int MAX_PINS = 32;
        private static final double MIN_MOVE_SQR = 1.0E-4;
        private static final double TELEPORT_JUMP_SQR = 64.0;
        private static final double SAMPLE_JUMP_SQR = 900.0;
        private static final double TRACKING_INSET = 24.0;
        private static final double TRACKED_DECAY = 0.5;
        private static final float FORGET_SCORE = 0.05F;
        private static final float WEAK_CAP = 4.0F;
        private static final float STRONG_CAP = 10.0F;
        private static final int MIN_Y = 0;
        private static final int BLOCK_SPILL = 1;
        private static final Set<Block> GROWS_FROM_AIR = Set.of(
            Blocks.SUGAR_CANE,
            Blocks.CACTUS,
            Blocks.BAMBOO,
            Blocks.BAMBOO_SAPLING,
            Blocks.MELON,
            Blocks.PUMPKIN,
            Blocks.SNOW,
            Blocks.FIRE,
            Blocks.SOUL_FIRE,
            Blocks.BROWN_MUSHROOM,
            Blocks.RED_MUSHROOM,
            Blocks.CHORUS_PLANT,
            Blocks.CHORUS_FLOWER
        );
        private static final Set<Block> GONE_TO_AIR = Set.of(Blocks.SNOW, Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.TURTLE_EGG, Blocks.SNIFFER_EGG, Blocks.FROGSPAWN);
        private static boolean active;
        private static int serverSim = -1;
        private static int serverView = -1;
        private static int simOverride;
        private static int margin;
        private static boolean ignoreVisiblePlayers = true;
        private static long memoryNanos = 30000000000L;
        private static int ticks;
        private static int session;
        private static RegistryKey<World> dimension;
        private static long quietUntil;
        private static long undergroundUntil;
        private static double lastX;
        private static double lastZ;
        private static double sampleX;
        private static double sampleZ;
        private static boolean hasLast;
        private static boolean hasSample;
        private static long passedCenter = Long.MIN_VALUE;
        private static int passedRadius = -1;
        private static final Long2ObjectOpenHashMap<SimulationSignals.ChunkSignal> CHUNKS = new Long2ObjectOpenHashMap();
        private static final Int2ObjectOpenHashMap<SimulationSignals.Share> ENTITY_SHARES = new Int2ObjectOpenHashMap();
        private static final Long2ObjectOpenHashMap<SimulationSignals.Share> BLOCK_SHARES = new Long2ObjectOpenHashMap();
        private static final Long2LongOpenHashMap CHUNK_LOADED = new Long2LongOpenHashMap();
        private static final Int2LongOpenHashMap ENTITY_ADDED = new Int2LongOpenHashMap();
        private static final Int2LongOpenHashMap ENTITY_INSIDE = new Int2LongOpenHashMap();
        private static final Map<RegistryKey<World>, LongOpenHashSet> PASSED_BY_DIMENSION = new HashMap<>();
        private static LongOpenHashSet passed = new LongOpenHashSet();
        private static final Int2DoubleOpenHashMap TRACKED_RANGE = new Int2DoubleOpenHashMap();
        private static final Int2ObjectOpenHashMap<long[]> LIGHTNING_PENDING = new Int2ObjectOpenHashMap();
        private static final Int2LongOpenHashMap LAST_ACTIVE = new Int2LongOpenHashMap();
        private static final LongOpenHashSet FROZEN = new LongOpenHashSet();
        private static final ArrayDeque<SimulationSignals.Pin> PINS = new ArrayDeque<>();

        private SimulationSignals() {
        }

        public static void configure(boolean on, int simulationOverride, int ringMargin, boolean ignorePlayers, int memorySeconds) {
            if (active && !on) {
                clear();
            }

            active = on;
            simOverride = simulationOverride;
            margin = ringMargin;
            ignoreVisiblePlayers = ignorePlayers;
            memoryNanos = Math.max(1, memorySeconds) * 1000000000L;
        }

        public static void clear() {
            resetLevel();
            PASSED_BY_DIMENSION.clear();
            passed = new LongOpenHashSet();
            if (dimension != null) {
                PASSED_BY_DIMENSION.put(dimension, passed);
            }
        }

        private static void resetLevel() {
            CHUNKS.clear();
            ENTITY_SHARES.clear();
            BLOCK_SHARES.clear();
            ENTITY_ADDED.clear();
            ENTITY_INSIDE.clear();
            TRACKED_RANGE.clear();
            LIGHTNING_PENDING.clear();
            LAST_ACTIVE.clear();
            FROZEN.clear();
            PINS.clear();
            hasLast = false;
            hasSample = false;
            passedCenter = Long.MIN_VALUE;
            passedRadius = -1;
        }

        public static int session() {
            return session;
        }

        public static int serverView() {
            return serverView;
        }

        public static int simulation() {
            int sim = simOverride > 0 ? simOverride : (serverSim > 0 ? serverSim : 5);
            return Math.max(1, Math.min(sim, view() - 3 - margin));
        }

        public static int view() {
            int option = MinecraftClient.getInstance().options.getClampedViewDistance();
            return serverView > 0 ? Math.min(serverView, option) : option;
        }

        public static int ringStart() {
            return simulation() + 2 + margin;
        }

        public static Long2ObjectMap<SimulationSignals.ChunkSignal> chunks() {
            return CHUNKS;
        }

        public static LongOpenHashSet frozen() {
            return FROZEN;
        }

        public static SimulationSignals.Pin pollPin() {
            return PINS.poll();
        }

        public static void dropPins() {
            PINS.clear();
        }

        public static boolean holding() {
            ClientPlayerEntity self = MinecraftClient.getInstance().player;
            return now() < undergroundUntil || self != null && self.getY() < 0.0;
        }

        public static long now() {
            return System.nanoTime();
        }

        public static float decay(long elapsed) {
            return (float)Math.exp(-elapsed / memoryNanos);
        }

        public static void onLogin(int simulationDistance, int chunkRadius, RegistryKey<World> level) {
            serverSim = simulationDistance;
            serverView = chunkRadius;
            session++;
            dimension = level;
            CHUNK_LOADED.clear();
            clear();
            startQuiet();
        }

        public static void onRespawn(RegistryKey<World> level) {
            startQuiet();
            if (!level.equals(dimension)) {
                dimension = level;
                CHUNK_LOADED.clear();
                resetLevel();
                passed = PASSED_BY_DIMENSION.computeIfAbsent(level, key -> new LongOpenHashSet());
            }
        }

        public static void onTeleport() {
            startQuiet();
        }

        public static void onSimulationDistance(int distance) {
            serverSim = distance;
        }

        public static void onViewDistance(int distance) {
            serverView = distance;
        }

        public static void onChunk(int x, int z) {
            if (active) {
                CHUNK_LOADED.put(ChunkPos.toLong(x, z), now());
            }
        }

        public static void onMove(EntityS2CPacket packet) {
            if (active) {
                ClientWorld level = MinecraftClient.getInstance().world;
                if (level != null) {
                    Entity entity = packet.getEntity(level);
                    if (entity != null) {
                        boolean moved = packet.isPositionChanged() && (packet.getDeltaX() != 0 || packet.getDeltaY() != 0 || packet.getDeltaZ() != 0);
                        if (moved || packet.hasRotation()) {
                            LAST_ACTIVE.put(entity.getId(), now());
                        }

                        if (moved) {
                            entitySignal(entity, SimulationSignals.Kind.MOVE, 0);
                        } else if (packet.hasRotation()) {
                            entitySignal(entity, SimulationSignals.Kind.HEAD, 0);
                        }
                    }
                }
            }
        }

        public static void onPositionSync(EntityPositionSyncS2CPacket packet) {
            if (active) {
                ClientWorld level = MinecraftClient.getInstance().world;
                if (level != null) {
                    Entity entity = level.getEntityById(packet.comp_3223());
                    if (entity instanceof LivingEntity) {
                        if (!(entity.getEntityPos().squaredDistanceTo(packet.comp_3224().comp_3148()) < 1.0E-4)) {
                            LAST_ACTIVE.put(entity.getId(), now());
                            entitySignal(entity, SimulationSignals.Kind.MOVE, 0);
                        }
                    }
                }
            }
        }

        public static void onHeadRotation(EntitySetHeadYawS2CPacket packet) {
            if (active) {
                ClientWorld level = MinecraftClient.getInstance().world;
                if (level != null) {
                    Entity entity = packet.getEntity(level);
                    if (entity != null) {
                        LAST_ACTIVE.put(entity.getId(), now());
                        entitySignal(entity, SimulationSignals.Kind.HEAD, 0);
                    }
                }
            }
        }

        public static void onEntityData(EntityTrackerUpdateS2CPacket packet) {
            if (active) {
                ClientWorld level = MinecraftClient.getInstance().world;
                if (level != null) {
                    if (now() - ENTITY_ADDED.getOrDefault(packet.id(), -4611686018427387904L) >= 2000000000L) {
                        Entity entity = level.getEntityById(packet.id());
                        if (entity != null) {
                            LAST_ACTIVE.put(entity.getId(), now());
                            entitySignal(entity, SimulationSignals.Kind.STATE, 0);
                        }
                    }
                }
            }
        }

        public static void onEntityEvent(EntityStatusS2CPacket packet) {
            if (active) {
                ClientWorld level = MinecraftClient.getInstance().world;
                if (level != null) {
                    Entity entity = packet.getEntity(level);
                    if (entity != null) {
                        LAST_ACTIVE.put(entity.getId(), now());
                        entitySignal(entity, SimulationSignals.Kind.EVENT, 0);
                    }
                }
            }
        }

        public static void onEquipment(EntityEquipmentUpdateS2CPacket packet) {
            if (active) {
                ClientWorld level = MinecraftClient.getInstance().world;
                if (level != null) {
                    if (now() - ENTITY_ADDED.getOrDefault(packet.getEntityId(), -4611686018427387904L) >= 2000000000L) {
                        Entity entity = level.getEntityById(packet.getEntityId());
                        if (entity != null) {
                            LAST_ACTIVE.put(entity.getId(), now());
                            entitySignal(entity, SimulationSignals.Kind.EQUIP, 0);
                        }
                    }
                }
            }
        }

        public static void onDamage(EntityDamageS2CPacket packet) {
            if (active) {
                MinecraftClient mc = MinecraftClient.getInstance();
                ClientWorld level = mc.world;
                ClientPlayerEntity self = mc.player;
                if (level != null && self != null) {
                    RegistryEntry<DamageType> type = packet.comp_1268();
                    if (!type.matchesKey(DamageTypes.SWEET_BERRY_BUSH)
                        && !type.matchesKey(DamageTypes.STALAGMITE)
                        && !type.matchesKey(DamageTypes.FALLING_STALACTITE)) {
                        Entity victim = level.getEntityById(packet.comp_1267());
                        if (victim != null) {
                            int cause = packet.comp_1269();
                            if (type.matchesKey(DamageTypes.PLAYER_ATTACK) && cause >= 0 && cause != self.getId() && level.getEntityById(cause) == null) {
                                pin(victim.getBlockPos(), "Hidden Attacker hit " + name(victim.getType()));
                            }

                            LAST_ACTIVE.put(victim.getId(), now());
                            entitySignal(victim, SimulationSignals.Kind.HURT, 0);
                        }
                    }
                }
            }
        }

        public static void onTakeItem(ItemPickupAnimationS2CPacket packet) {
            if (active) {
                MinecraftClient mc = MinecraftClient.getInstance();
                ClientWorld level = mc.world;
                ClientPlayerEntity self = mc.player;
                if (level != null && self != null) {
                    int collector = packet.getCollectorEntityId();
                    if (collector != self.getId()) {
                        Entity item = level.getEntityById(packet.getEntityId());
                        if (item != null) {
                            Entity taker = level.getEntityById(collector);
                            if (taker == null) {
                                String what = item instanceof ItemEntity stack ? Registries.ITEM.getId(stack.getStack().getItem()).getPath() : name(item.getType());
                                pin(item.getBlockPos(), "Hidden Pickup " + what);
                            } else if (!(taker instanceof PlayerEntity)) {
                                LAST_ACTIVE.put(taker.getId(), now());
                                entitySignal(taker, SimulationSignals.Kind.EVENT, 0);
                            }
                        }
                    }
                }
            }
        }

        public static void onAddEntity(EntitySpawnS2CPacket packet) {
            if (active) {
                long now = now();
                ENTITY_ADDED.put(packet.getEntityId(), now);
                LAST_ACTIVE.put(packet.getEntityId(), now);
                EntityType<?> type = packet.getEntityType();
                if (type != EntityType.PLAYER) {
                    BlockPos pos = BlockPos.ofFloored(packet.getX(), packet.getY(), packet.getZ());
                    if (type == EntityType.LIGHTNING_BOLT) {
                        LIGHTNING_PENDING.put(packet.getEntityId(), new long[]{pos.asLong(), now});
                    } else if (spawnable(type) && !isQuiet()) {
                        if (wellInsideTracking(packet.getX(), packet.getZ(), type)) {
                            if (settled(pos)) {
                                int id = packet.getEntityId();
                                signal(pos, SimulationSignals.Kind.SPAWN, spill(type), () -> entityShare(id), () -> name(type));
                            }
                        }
                    }
                }
            }
        }

        public static void onRemoveEntities(IntList ids) {
            if (active) {
                ClientWorld level = MinecraftClient.getInstance().world;
                if (level != null) {
                    long now = now();
                    boolean quiet = isQuiet();

                    for (int i = 0; i < ids.size(); i++) {
                        int id = ids.getInt(i);
                        long[] bolt = (long[])LIGHTNING_PENDING.remove(id);
                        if (bolt != null) {
                            if (!quiet && now - bolt[1] < 3000000000L) {
                                signal(BlockPos.fromLong(bolt[0]), SimulationSignals.Kind.LIGHTNING, 0, () -> entityShare(id), () -> "lightning_bolt");
                            }
                        } else if (!quiet) {
                            Entity entity = level.getEntityById(id);
                            if (entity != null
                                && !(entity instanceof PlayerEntity)
                                && now - ENTITY_ADDED.getOrDefault(id, -4611686018427387904L) >= 2000000000L
                                && spawnable(entity.getType())
                                && wellInsideTracking(entity.getX(), entity.getZ(), entity.getType())
                                && settled(entity.getBlockPos())) {
                                entitySignal(entity, SimulationSignals.Kind.REMOVE, spill(entity.getType()));
                            }
                        }
                    }
                }
            }
        }

        public static void onBlockUpdate(BlockUpdateS2CPacket packet) {
            if (active) {
                block(packet.getPos(), packet.getState());
            }
        }

        public static void onSectionUpdate(ChunkDeltaUpdateS2CPacket packet) {
            if (active) {
                packet.visitUpdates(SimulationSignals::block);
            }
        }

        private static void block(BlockPos pos, BlockState state) {
            ClientWorld level = MinecraftClient.getInstance().world;
            if (level != null) {
                BlockState previous = level.getBlockState(pos);
                // rock swapped for something real, or the other way round, is the server revealing ground
                if (previous != state && !Reveals.isReveal(previous, state)) {
                    if (!ignored(previous) && !ignored(state)) {
                        if (settled(pos)) {
                            SimulationSignals.Kind kind = ticked(previous, state) ? SimulationSignals.Kind.TICK : SimulationSignals.Kind.BLOCK;
                            signal(pos, kind, 1, () -> blockShare(pos), () -> describe(previous) + " -> " + describe(state));
                        }
                    }
                }
            }
        }

        public static boolean ticked(BlockState previous, BlockState state) {
            Block from = previous.getBlock();
            Block to = state.getBlock();
            if (from == to) {
                return true;
            } else if (!previous.getFluidState().isEmpty() || !state.getFluidState().isEmpty()) {
                return true;
            } else if (previous.isIn(BlockTags.LEAVES) && state.isAir()) {
                return true;
            } else if (previous.isAir() && state.isIn(BlockTags.LEAVES) && !state.get(Properties.PERSISTENT, true)) {
                return true;
            } else if (!previous.isIn(BlockTags.SAPLINGS) || !state.isIn(BlockTags.LOGS) && !state.isIn(BlockTags.LEAVES)) {
                if (previous.isIn(BlockTags.CROPS) && state.isAir()) {
                    return true;
                } else if (from != Blocks.DIRT || to != Blocks.GRASS_BLOCK && to != Blocks.MYCELIUM) {
                    if (from == Blocks.FARMLAND && to == Blocks.DIRT) {
                        return true;
                    } else if (from == Blocks.MELON_STEM && to == Blocks.ATTACHED_MELON_STEM) {
                        return true;
                    } else if (from == Blocks.PUMPKIN_STEM && to == Blocks.ATTACHED_PUMPKIN_STEM) {
                        return true;
                    } else if (previous.isAir() && GROWS_FROM_AIR.contains(to)) {
                        return true;
                    } else {
                        return state.isAir() && GONE_TO_AIR.contains(from)
                            ? true
                            : Oxidizable.getIncreasedOxidationBlock(from).map(next -> next == to).orElse(false);
                    }
                } else {
                    return true;
                }
            } else {
                return true;
            }
        }

        private static boolean ignored(BlockState state) {
            return state.isOf(Blocks.POINTED_DRIPSTONE)
                || state.isOf(Blocks.CAVE_VINES)
                || state.isOf(Blocks.CAVE_VINES_PLANT)
                || state.isOf(Blocks.SWEET_BERRY_BUSH)
                || state.isOf(Blocks.BEEHIVE)
                || state.isOf(Blocks.BEE_NEST)
                || state.isOf(Blocks.VINE)
                || state.isOf(Blocks.WEEPING_VINES)
                || state.isOf(Blocks.WEEPING_VINES_PLANT)
                || state.isOf(Blocks.TWISTING_VINES)
                || state.isOf(Blocks.TWISTING_VINES_PLANT);
        }

        public static void tick() {
            if (active) {
                MinecraftClient mc = MinecraftClient.getInstance();
                ClientPlayerEntity self = mc.player;
                if (mc.world != null && self != null) {
                    long now = now();
                    if (self.getY() < 0.0) {
                        undergroundUntil = now + 3000000000L;
                    }

                    double x = self.getX();
                    double z = self.getZ();
                    if (hasLast && square(x - lastX, z - lastZ) > 64.0) {
                        startQuiet();
                    }

                    lastX = x;
                    lastZ = z;
                    hasLast = true;
                    refreshPassed(self);
                    if (++ticks % 10 == 0) {
                        int pcx = self.getBlockPos().getX() >> 4;
                        int pcz = self.getBlockPos().getZ() >> 4;
                        int start = ringStart();
                        boolean sample = !isQuiet() && (!hasSample || square(x - sampleX, z - sampleZ) <= 900.0);
                        sampleX = x;
                        sampleZ = z;
                        hasSample = true;
                        Int2DoubleOpenHashMap reach = new Int2DoubleOpenHashMap();
                        int view = view();
                        FROZEN.clear();

                        for (Entity entity : mc.world.getEntities()) {
                            if (!(entity instanceof PlayerEntity)) {
                                long seen = LAST_ACTIVE.get(entity.getId());
                                if (seen == 0L) {
                                    LAST_ACTIVE.put(entity.getId(), now);
                                } else if (now - seen > 40000000000L && witness(entity)) {
                                    int ex = entity.getBlockPos().getX() >> 4;
                                    int ez = entity.getBlockPos().getZ() >> 4;
                                    int d = distance(ex, ez, pcx, pcz);
                                    if (d >= start && d <= view && !nearVisiblePlayer(ex, ez, self, 0)) {
                                        FROZEN.add(ChunkPos.toLong(ex, ez));
                                    }
                                }

                                if (sample && spawnable(entity.getType()) && !entity.hasPassengers() && !entity.hasVehicle()) {
                                    int key = entity.getType().getMaxTrackDistance();
                                    double distance = Math.hypot(entity.getX() - x, entity.getZ() - z);
                                    if (distance > reach.get(key)) {
                                        reach.put(key, distance);
                                    }
                                }

                                if (distance(entity.getBlockPos().getX() >> 4, entity.getBlockPos().getZ() >> 4, pcx, pcz) < start) {
                                    ENTITY_INSIDE.put(entity.getId(), now);
                                }
                            }
                        }

                        if (sample) {
                            for (int key : TRACKED_RANGE.keySet().toIntArray()) {
                                TRACKED_RANGE.put(key, Math.max(reach.get(key), TRACKED_RANGE.get(key) - 0.5));
                            }

                            ObjectIterator var22 = reach.int2DoubleEntrySet().iterator();

                            while (var22.hasNext()) {
                                it.unimi.dsi.fastutil.ints.Int2DoubleMap.Entry entry = (it.unimi.dsi.fastutil.ints.Int2DoubleMap.Entry)var22.next();
                                if (entry.getDoubleValue() > TRACKED_RANGE.get(entry.getIntKey())) {
                                    TRACKED_RANGE.put(entry.getIntKey(), entry.getDoubleValue());
                                }
                            }
                        }

                        if (ticks % 200 == 0) {
                            Iterator<Entry<SimulationSignals.ChunkSignal>> chunks = CHUNKS.long2ObjectEntrySet().iterator();

                            while (chunks.hasNext()) {
                                if (((SimulationSignals.ChunkSignal)chunks.next().getValue()).score(now) < 0.05F) {
                                    chunks.remove();
                                }
                            }

                            ENTITY_SHARES.values().removeIf(share -> share.amount(now) < 0.05F);
                            BLOCK_SHARES.values().removeIf(share -> share.amount(now) < 0.05F);
                            int keep = view() + 4;
                            CHUNK_LOADED.long2LongEntrySet()
                                .removeIf(e -> distance(ChunkPos.getPackedX(e.getLongKey()), ChunkPos.getPackedZ(e.getLongKey()), pcx, pcz) > keep);
                            ENTITY_ADDED.int2LongEntrySet().removeIf(e -> now - e.getLongValue() > 60000000000L);
                            ENTITY_INSIDE.int2LongEntrySet().removeIf(e -> now - e.getLongValue() > 60000000000L);
                            LIGHTNING_PENDING.values().removeIf(bolt -> now - bolt[1] > 3000000000L);
                            LAST_ACTIVE.keySet().removeIf(id -> mc.world.getEntityById(id) == null);
                        }
                    }
                }
            }
        }

        private static boolean witness(Entity entity) {
            return entity instanceof PathAwareEntity mob
                && !(mob instanceof ShulkerEntity)
                && !mob.isAiDisabled()
                && !mob.hasVehicle()
                && !mob.hasPassengers()
                && !mob.isSleeping();
        }

        private static void pin(BlockPos pos, String detail) {
            ClientPlayerEntity self = MinecraftClient.getInstance().player;
            if (self != null && !holding() && pos.getY() >= 0) {
                if (PINS.size() >= 32) {
                    PINS.poll();
                }

                PINS.add(new SimulationSignals.Pin(pos.toImmutable(), detail + " @ " + pos.getX() + " " + pos.getY() + " " + pos.getZ()));
            }
        }

        private static void refreshPassed(ClientPlayerEntity self) {
            int pcx = self.getBlockPos().getX() >> 4;
            int pcz = self.getBlockPos().getZ() >> 4;
            long center = ChunkPos.toLong(pcx, pcz);
            int radius = ringStart() - 1 + 1;
            if (center != passedCenter || radius != passedRadius) {
                passedCenter = center;
                passedRadius = radius;

                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        long key = ChunkPos.toLong(pcx + dx, pcz + dz);
                        if (passed.add(key)) {
                            CHUNKS.remove(key);
                        }
                    }
                }
            }
        }

        private static void entitySignal(Entity entity, SimulationSignals.Kind kind, int spill) {
            if (!(entity instanceof PlayerEntity)) {
                if (!(entity.getFirstPassenger() instanceof PlayerEntity)) {
                    if (!(entity instanceof FallingBlockEntity falling && falling.getBlockState().isOf(Blocks.POINTED_DRIPSTONE))) {
                        ClientPlayerEntity self = MinecraftClient.getInstance().player;
                        if (self != null) {
                            if (entity instanceof Tameable ownable) {
                                LazyEntityReference<?> owner = ownable.getOwnerReference();
                                if (owner != null && self.getUuid().equals(owner.getUuid())) {
                                    return;
                                }
                            }

                            if (now() - ENTITY_INSIDE.getOrDefault(entity.getId(), -4611686018427387904L) >= 60000000000L) {
                                signal(entity.getBlockPos(), kind, spill, () -> entityShare(entity.getId()), () -> name(entity.getType()));
                            }
                        }
                    }
                }
            }
        }

        private static SimulationSignals.Share entityShare(int id) {
            return (SimulationSignals.Share)ENTITY_SHARES.computeIfAbsent(id, key -> new SimulationSignals.Share());
        }

        private static SimulationSignals.Share blockShare(BlockPos pos) {
            return (SimulationSignals.Share)BLOCK_SHARES.computeIfAbsent(pos.asLong(), key -> new SimulationSignals.Share());
        }

        private static String name(EntityType<?> type) {
            return Registries.ENTITY_TYPE.getId(type).getPath();
        }

        private static String describe(BlockState state) {
            return state.toString().replace("Block{minecraft:", "").replace("}", "");
        }

        private static void signal(BlockPos pos, SimulationSignals.Kind kind, int spill, Supplier<SimulationSignals.Share> source, Supplier<String> what) {
            ClientPlayerEntity self = MinecraftClient.getInstance().player;
            if (self != null) {
                if (pos.getY() >= 0 && !holding()) {
                    int cx = pos.getX() >> 4;
                    int cz = pos.getZ() >> 4;
                    int pcx = self.getBlockPos().getX() >> 4;
                    int pcz = self.getBlockPos().getZ() >> 4;
                    int d = distance(cx, cz, pcx, pcz);
                    if (d >= ringStart() + spill && d <= view()) {
                        long key = ChunkPos.toLong(cx, cz);
                        if (!passed.contains(key)) {
                            if (!ignoreVisiblePlayers || !nearVisiblePlayer(cx, cz, self, spill)) {
                                long now = now();
                                float weight = source.get().take(kind.weight, kind.cap, now);
                                if (!(weight <= 0.0F)) {
                                    String detail = kind.title + " " + what.get() + " @ " + pos.getX() + " " + pos.getY() + " " + pos.getZ();
                                    ((SimulationSignals.ChunkSignal)CHUNKS.computeIfAbsent(key, k -> new SimulationSignals.ChunkSignal()))
                                        .add(kind, now, weight, detail);
                                }
                            }
                        }
                    }
                }
            }
        }

        private static boolean nearVisiblePlayer(int cx, int cz, ClientPlayerEntity self, int spill) {
            ClientWorld level = MinecraftClient.getInstance().world;
            if (level == null) {
                return false;
            } else {
                int reach = simulation() + 1 + spill;

                for (PlayerEntity player : level.getPlayers()) {
                    if (player != self && distance(cx, cz, player.getBlockPos().getX() >> 4, player.getBlockPos().getZ() >> 4) <= reach) {
                        return true;
                    }
                }

                return false;
            }
        }

        private static boolean settled(BlockPos pos) {
            long loaded = CHUNK_LOADED.getOrDefault(ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4), Long.MIN_VALUE);
            return loaded == Long.MIN_VALUE || now() - loaded > 3000000000L;
        }

        private static boolean wellInsideTracking(double x, double z, EntityType<?> type) {
            ClientPlayerEntity self = MinecraftClient.getInstance().player;
            if (self == null) {
                return false;
            } else {
                double range = Math.min(TRACKED_RANGE.get(type.getMaxTrackDistance()), view() * 16.0);
                return Math.hypot(x - self.getX(), z - self.getZ()) < range - 24.0;
            }
        }

        private static boolean spawnable(EntityType<?> type) {
            return type.getSpawnGroup() == SpawnGroup.MONSTER || type == EntityType.ITEM || type == EntityType.EXPERIENCE_ORB;
        }

        private static int spill(EntityType<?> type) {
            return type != EntityType.ITEM && type != EntityType.EXPERIENCE_ORB ? 0 : 1;
        }

        private static void startQuiet() {
            quietUntil = now() + 2000000000L;
        }

        private static boolean isQuiet() {
            return now() < quietUntil;
        }

        private static double square(double dx, double dz) {
            return dx * dx + dz * dz;
        }

        public static int distance(int ax, int az, int bx, int bz) {
            return Math.max(Math.abs(ax - bx), Math.abs(az - bz));
        }
        public static final class ChunkSignal {
            private float score;
            private long updated;
            private int kinds;
            private final int[] counts = new int[SimulationSignals.Kind.values().length];
            private final ArrayDeque<String> recent = new ArrayDeque<>();

            public float score(long now) {
                return this.score * SimulationSignals.decay(now - this.updated);
            }

            public boolean has(SimulationSignals.Kind kind) {
                return (this.kinds & 1 << kind.ordinal()) != 0;
            }

            public int count(SimulationSignals.Kind kind) {
                return this.counts[kind.ordinal()];
            }

            public List<String> recent() {
                return List.copyOf(this.recent);
            }

            void add(SimulationSignals.Kind kind, long now, float weight, String detail) {
                this.recent.addLast(detail);
                if (this.recent.size() > 6) {
                    this.recent.removeFirst();
                }

                this.score = this.score(now) + weight;
                this.updated = now;
                this.kinds = this.kinds | 1 << kind.ordinal();
                this.counts[kind.ordinal()]++;
            }
        }
        public static enum Kind {
            MOVE("Mob Move", 2.5F, true),
            HEAD("Head Turn", 2.5F, true),
            SPAWN("Spawn / Drop", 2.0F, false),
            REMOVE("Despawn / Pickup", 1.5F, false),
            STATE("Entity State", 0.5F, false),
            EVENT("Entity Event", 5.0F, true),
            BLOCK("Block Change", 1.6F, false),
            TICK("Tick Change", 10.0F, true),
            LIGHTNING("Lightning", 10.0F, true),
            HURT("Hurt", 5.0F, true),
            EQUIP("Equipment", 5.0F, true);

            public final String title;
            final float weight;
            final float cap;

            private Kind(String title, float weight, boolean ticked) {
                this.title = title;
                this.weight = weight;
                this.cap = ticked ? 10.0F : 4.0F;
            }
        }
        public record Pin(BlockPos pos, String detail) {
        }
        private static final class Share {
            private float amount;
            private long updated;

            float amount(long now) {
                return this.amount * SimulationSignals.decay(now - this.updated);
            }

            float take(float weight, float cap, long now) {
                float held = this.amount(now);
                float granted = Math.min(weight, Math.max(cap, weight) - held);
                if (granted <= 0.0F) {
                    return 0.0F;
                } else {
                    this.amount = held + granted;
                    this.updated = now;
                    return granted;
                }
            }
        }
    }

    public static final class ChunkAreas {
        private final DoubleArrayList areaX = new DoubleArrayList();
        private final DoubleArrayList areaZ = new DoubleArrayList();
        private int areasSize = -1;
        private int areasHash;
        private final LongOpenHashSet seen = new LongOpenHashSet();
        private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        private final LongArrayList area = new LongArrayList();

        /** One tracer from the crosshair to the middle of each joined area of chunks. */
        public void drawTracers(meteordevelopment.meteorclient.renderer.Renderer3D renderer, LongSet chunks, double y, int color) {
            if (!chunks.isEmpty()) {
                this.find(chunks);
                meteordevelopment.meteorclient.utils.render.color.Color c = new meteordevelopment.meteorclient.utils.render.color.Color((color >> 16) & 255, (color >> 8) & 255, color & 255, (color >>> 24) & 255);
                Vec3d from = meteordevelopment.meteorclient.utils.render.RenderUtils.center;

                for (int i = 0; i < this.areaX.size(); i++) {
                    renderer.line(from.x, from.y, from.z, this.areaX.getDouble(i), y, this.areaZ.getDouble(i), c);
                }
            }
        }

        private void find(LongSet chunks) {
            int hash = chunks.hashCode();
            if (chunks.size() != this.areasSize || hash != this.areasHash) {
                this.areasSize = chunks.size();
                this.areasHash = hash;
                this.areaX.clear();
                this.areaZ.clear();
                this.seen.clear();
                LongIterator var3 = chunks.iterator();

                while (var3.hasNext()) {
                    long start = (Long)var3.next();
                    if (this.seen.add(start)) {
                        this.area.clear();
                        this.queue.enqueue(start);
                        double sumX = 0.0;
                        double sumZ = 0.0;

                        while (!this.queue.isEmpty()) {
                            long key = this.queue.dequeueLong();
                            this.area.add(key);
                            int cx = ChunkPos.getPackedX(key);
                            int cz = ChunkPos.getPackedZ(key);
                            sumX += (cx << 4) + 8.0;
                            sumZ += (cz << 4) + 8.0;

                            for (int dx = -1; dx <= 1; dx++) {
                                for (int dz = -1; dz <= 1; dz++) {
                                    long next = ChunkPos.toLong(cx + dx, cz + dz);
                                    if (chunks.contains(next) && this.seen.add(next)) {
                                        this.queue.enqueue(next);
                                    }
                                }
                            }
                        }

                        double mx = sumX / this.area.size();
                        double mz = sumZ / this.area.size();
                        if (!chunks.contains(ChunkPos.toLong((int)Math.floor(mx) >> 4, (int)Math.floor(mz) >> 4))) {
                            double best = Double.MAX_VALUE;
                            double bx = mx;
                            double bz = mz;

                            for (int i = 0; i < this.area.size(); i++) {
                                long key = this.area.getLong(i);
                                double x = (ChunkPos.getPackedX(key) << 4) + 8.0;
                                double z = (ChunkPos.getPackedZ(key) << 4) + 8.0;
                                double d = (x - mx) * (x - mx) + (z - mz) * (z - mz);
                                if (d < best) {
                                    best = d;
                                    bx = x;
                                    bz = z;
                                }
                            }

                            mx = bx;
                            mz = bz;
                        }

                        this.areaX.add(mx);
                        this.areaZ.add(mz);
                    }
                }
            }
        }
    }

    public static class ChallengeToast implements Toast {
        public static final String RAINBOW = "shama:rainbow";
        private static final long RAINBOW_MILLIS = 2500L;
        private static final int BACKGROUND = -266921698;
        private static final int TITLE_COLOR = -986891;
        private static final int MESSAGE_COLOR = -5656902;
        private static final int COUNT_COLOR = -6643540;
        private static final int TIMER_TRACK = 654311423;
        private static final int TIMER_FILL = -1711276033;
        private static final int TEXT_X = 30;
        private static final int TEXT_PAD = 7;
        private static final int RIGHT_GAP = 3;
        private static final int MAX_WIDTH = 240;
        private static final int LINE_HEIGHT = 10;
        private static final int MAX_LINES = 5;
        private static final long DISPLAY_MILLIS = 5000L;
        private final Object token;
        private final ItemStack icon;
        private final boolean sound;
        private Text title;
        private Text message;
        private int width;
        private int height = 32;
        private List<OrderedText> lines = List.of();
        private int count = 1;
        private boolean changed;
        private boolean hiding;
        private long changedAt;
        private Visibility wanted = Visibility.HIDE;

        public ChallengeToast(ItemStack icon, Text title, Text message, boolean sound) {
            this(TYPE, icon, title, message, sound);
        }

        private ChallengeToast(Object token, ItemStack icon, Text title, Text message, boolean sound) {
            this.token = token;
            this.icon = icon.copy();
            this.title = title;
            this.message = message;
            this.sound = sound;
            this.fit();
        }

        public static void addOrUpdate(ItemStack icon, String title, Text message, boolean sound) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (!mc.isOnThread()) {
                mc.execute(() -> addOrUpdate(icon, title, message, sound));
            } else {
                ToastManager toasts = mc.getToastManager();
                ChallengeToast toast = toasts.getToast(ChallengeToast.class, title);
                if (toast == null) {
                    toasts.add(new ChallengeToast(title, icon, Text.literal(title), message, sound));
                } else {
                    toast.count++;
                    toast.message = message;
                    toast.changed = true;
                    toast.fit();
                }
            }
        }

        private String countLabel() {
            return this.count > 1 ? " x" + this.count : "";
        }

        private void fit() {
            TextRenderer font = MinecraftClient.getInstance().textRenderer;
            int text = Math.max(font.getWidth(this.title) + font.getWidth(this.countLabel()), font.getWidth(this.message));
            this.width = MathHelper.clamp(30 + text + 7, 160, 240);
            List<OrderedText> split = this.message.getString().isEmpty() ? List.of() : font.wrapLines(this.message, this.width - 30 - 7);
            this.lines = split.size() > 5 ? List.copyOf(split.subList(0, 5)) : split;
            this.height = Math.max(32, 18 + this.lines.size() * 10 + 4);
        }

        @Override
        public Object getType() {
            return this.token;
        }

        @Override
        public SoundEvent getSoundEvent() {
            return this.sound ? SoundEvents.BLOCK_NOTE_BLOCK_BELL.comp_349() : null;
        }

        @Override
        public Visibility getVisibility() {
            return this.wanted;
        }

        @Override
        public int getWidth() {
            return this.width;
        }

        @Override
        public int getHeight() {
            return this.height;
        }

        @Override
        public float getYPos(int firstSlotIndex) {
            // Meteor's HUD leaves this corner alone, so toasts start at the top.
            return firstSlotIndex * 32.0F;
        }

        protected long displayMillis() {
            return 5000L;
        }

        protected final int cardRight() {
            return this.width - 3;
        }

        protected final int cardBottom() {
            return this.height - 1;
        }

        @Override
        public void update(ToastManager toasts, long visibleFor) {
            if (!this.hiding) {
                if (this.changed) {
                    this.changedAt = visibleFor;
                    this.changed = false;
                }

                this.hiding = visibleFor - this.changedAt >= this.displayMillis() * toasts.getNotificationDisplayTimeMultiplier();
                this.wanted = this.hiding ? Visibility.HIDE : Visibility.SHOW;
            }
        }

        @Override
        public void onFinishedRendering() {
            if (this.changed) {
                this.hiding = false;
                MinecraftClient.getInstance().getToastManager().add(this);
            }
        }

        @Override
        public void draw(DrawContext graphics, TextRenderer font, long visibleFor) {
            int right = this.width - 3;
            int bottom = this.height - 1;
            rounded(graphics, 0, 1, right, bottom, -266921698);
            this.drawTimer(graphics, visibleFor, right, bottom);
            boolean single = this.lines.isEmpty();
            this.drawTitle(graphics, font, single ? 12 : 7);

            for (int i = 0; i < this.lines.size(); i++) {
                graphics.drawText(font, rainbowed(this.lines.get(i)), 30, 18 + i * 10, -5656902, true);
            }

            this.renderIcon(graphics, this.icon);
        }

        protected void renderIcon(DrawContext graphics, ItemStack icon) {
            graphics.drawItemWithoutEntity(icon, 8, 8);
        }

        private void drawTimer(DrawContext graphics, long visibleFor, int right, int bottom) {
            double duration = this.displayMillis() * MinecraftClient.getInstance().getToastManager().getNotificationDisplayTimeMultiplier();
            float left = 1.0F - (float)MathHelper.clamp((visibleFor - this.changedAt) / duration, 0.0, 1.0);
            int x0 = 4;
            int x1 = right - 4;
            int y = bottom - 2;
            graphics.fill(x0, y, x1, y + 1, 654311423);
            graphics.fill(x0, y, x0 + Math.round((x1 - x0) * left), y + 1, -1711276033);
        }

        private static void rounded(DrawContext graphics, int x0, int y0, int x1, int y1, int color) {
            graphics.fill(x0 + 2, y0, x1 - 2, y0 + 1, color);
            graphics.fill(x0 + 1, y0 + 1, x1 - 1, y0 + 2, color);
            graphics.fill(x0, y0 + 2, x1, y1 - 2, color);
            graphics.fill(x0 + 1, y1 - 2, x1 - 1, y1 - 1, color);
            graphics.fill(x0 + 2, y1 - 1, x1 - 2, y1, color);
        }

        private void drawTitle(DrawContext graphics, TextRenderer font, int y) {
            String suffix = this.countLabel();
            int room = this.width - 30 - 7 - font.getWidth(suffix);
            OrderedText shown = this.title.asOrderedText();
            if (font.getWidth(this.title) > room) {
                Text ellipsis = Text.literal("…");
                StringVisitable cut = font.trimToWidth(this.title, room - font.getWidth(ellipsis));
                shown = Language.getInstance().reorder(StringVisitable.concat(cut, ellipsis));
            }

            graphics.drawText(font, rainbowed(shown), 30, y, -986891, true);
            if (!suffix.isEmpty()) {
                graphics.drawText(font, suffix, 30 + font.getWidth(shown), y, -6643540, true);
            }
        }

        private static OrderedText rainbowed(OrderedText text) {
            float turn = (float)(Util.getMeasuringTimeMs() % 2500L) / 2500.0F;
            return sink -> text.accept((index, style, codePoint) -> {
                if (!"shama:rainbow".equals(style.getInsertion())) {
                    return sink.accept(index, style, codePoint);
                } else {
                    float hue = index * 0.045F - turn;
                    int rgb = MathHelper.hsvToRgb(hue - (float)Math.floor(hue), 0.75F, 1.0F);
                    return sink.accept(index, style.withInsertion(null).withColor(TextColor.fromRgb(rgb)), codePoint);
                }
            });
        }
    }

    public static final class AntiVanishText {
        private AntiVanishText() {
        }

        public static String normalize(String text) {
            if (text != null && !text.isBlank()) {
                String decomposed = Normalizer.normalize(stripLegacyCodes(text), Form.NFKD).toLowerCase(Locale.ROOT);
                StringBuilder out = new StringBuilder(decomposed.length());
                boolean spaced = true;
                int offset = 0;

                while (offset < decomposed.length()) {
                    int codePoint = decomposed.codePointAt(offset);
                    offset += Character.charCount(codePoint);
                    if (!isMark(codePoint) && !isFormatCode(codePoint)) {
                        int folded = foldConfusable(codePoint);
                        if ((folded < 97 || folded > 122) && (folded < 48 || folded > 57)) {
                            if (!spaced) {
                                out.append(' ');
                                spaced = true;
                            }
                        } else {
                            out.appendCodePoint(folded);
                            spaced = false;
                        }
                    }
                }

                offset = out.length();
                if (offset > 0 && out.charAt(offset - 1) == ' ') {
                    out.setLength(offset - 1);
                }

                return out.toString();
            } else {
                return "";
            }
        }

        public static boolean containsPlayerName(String displayedName, String playerName) {
            String rawDisplay = stripLegacyCodes(displayedName == null ? "" : displayedName).toLowerCase(Locale.ROOT);
            String rawPlayer = stripLegacyCodes(playerName == null ? "" : playerName).trim().toLowerCase(Locale.ROOT);
            if (rawPlayer.matches("[a-z0-9_]{1,16}")) {
                int from = 0;

                while (from <= rawDisplay.length() - rawPlayer.length()) {
                    int match = rawDisplay.indexOf(rawPlayer, from);
                    if (match < 0) {
                        return false;
                    }

                    int end = match + rawPlayer.length();
                    boolean leftBoundary = match == 0 || !isUsernameCharacter(rawDisplay.charAt(match - 1));
                    boolean rightBoundary = end == rawDisplay.length() || !isUsernameCharacter(rawDisplay.charAt(end));
                    if (leftBoundary && rightBoundary) {
                        return true;
                    }

                    from = match + 1;
                }

                return false;
            } else {
                String displayed = normalize(displayedName);
                String player = normalize(playerName);
                return !displayed.isBlank() && !player.isBlank() ? displayed.equals(player) || (" " + displayed + " ").contains(" " + player + " ") : false;
            }
        }

        public static boolean looksLikeLeaveMessage(String message, String playerName) {
            if (!containsPlayerName(message, playerName)) {
                return false;
            } else {
                String text = " " + normalize(message) + " ";
                String player = normalize(playerName);
                if (player.isBlank()) {
                    return false;
                } else {
                    String prefix = " " + player + " ";
                    return text.contains(prefix + "left the game ")
                        || text.contains(prefix + "left ")
                        || text.contains(prefix + "has left ")
                        || text.contains(prefix + "quit ")
                        || text.contains(prefix + "has quit ")
                        || text.contains(prefix + "disconnected ")
                        || text.contains(prefix + "logged out ");
                }
            }
        }

        public static boolean isPlausiblePlayerName(String name) {
            if (name == null) {
                return false;
            } else {
                String trimmed = name.trim();
                int len = trimmed.length();
                return len >= 3 && len <= 16 ? trimmed.indexOf(32) < 0 : false;
            }
        }

        public static boolean isUsername(String name) {
            if (name == null) {
                return false;
            } else {
                int len = name.length();
                if (len >= 2 && len <= 32) {
                    boolean hasAlnum = false;

                    for (int i = 0; i < len; i++) {
                        char c = name.charAt(i);
                        boolean alnum = c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9';
                        if (alnum) {
                            hasAlnum = true;
                        } else if (c != '_' && c != '.' && c != ' ') {
                            return false;
                        }
                    }

                    return hasAlnum;
                } else {
                    return false;
                }
            }
        }

        private static boolean isUsernameCharacter(char character) {
            return character >= 'a' && character <= 'z' || character >= '0' && character <= '9' || character == '_';
        }

        private static boolean isMark(int codePoint) {
            int type = Character.getType(codePoint);
            return type == 6 || type == 8 || type == 7;
        }

        private static boolean isFormatCode(int codePoint) {
            return codePoint == 167 || codePoint == 8203 || codePoint == 8204 || codePoint == 8205 || codePoint == 65279;
        }

        private static String stripLegacyCodes(String text) {
            if (text != null && !text.isEmpty()) {
                StringBuilder out = new StringBuilder(text.length());

                for (int i = 0; i < text.length(); i++) {
                    char c = text.charAt(i);
                    if (c == 167 && i + 1 < text.length()) {
                        char code = Character.toLowerCase(text.charAt(i + 1));
                        if ("0123456789abcdefklmnorx".indexOf(code) >= 0) {
                            i++;
                            continue;
                        }
                    }

                    out.append(c);
                }

                return out.toString();
            } else {
                return "";
            }
        }

        private static int foldConfusable(int codePoint) {
            return switch (codePoint) {
                case 593, 945, 1072, 7424 -> 97;
                case 609, 610 -> 103;
                case 618, 953, 1110 -> 105;
                case 628, 1400 -> 110;
                case 640 -> 114;
                case 655, 1091 -> 121;
                case 665, 946, 1074 -> 98;
                case 668, 1085 -> 104;
                case 671 -> 108;
                case 949, 1077, 7431 -> 101;
                case 954, 1082, 7435 -> 107;
                case 957, 7456 -> 118;
                case 959, 1086, 7439 -> 111;
                case 961, 1088, 7448 -> 112;
                case 964, 1090, 7451 -> 116;
                case 965, 7452 -> 117;
                case 1010, 1089, 7428 -> 99;
                case 1084, 7437 -> 109;
                case 1093 -> 120;
                case 1109, 42801 -> 115;
                case 1112, 7434 -> 106;
                case 1121, 7457 -> 119;
                case 1281, 7429 -> 100;
                case 1307 -> 113;
                case 7458, 7459 -> 122;
                case 42800 -> 102;
                default -> codePoint;
            };
        }
    }

    public static final class AntiVanishHeuristics {
        private AntiVanishHeuristics() {
        }

        public static boolean suspiciousSound(String id) {
            String path = path(id);
            return path.contains("chest.open")
                || path.contains("chest.close")
                || path.contains("chest.locked")
                || path.contains("barrel.open")
                || path.contains("barrel.close")
                || path.contains("shulker_box.open")
                || path.contains("shulker_box.close")
                || path.contains("door.open")
                || path.contains("door.close")
                || path.contains("fence_gate.open")
                || path.contains("fence_gate.close")
                || path.contains("button.click")
                || path.contains("lever.click");
        }

        public static boolean suspiciousParticle(String id) {
            String path = path(id);
            return path.contains("crit") || path.contains("enchanted_hit") || path.contains("damage_indicator") || path.contains("smoke") || path.equals("block");
        }

        public static String path(String id) {
            if (id == null) {
                return "unknown";
            } else {
                int split = id.indexOf(58);
                return (split >= 0 && split + 1 < id.length() ? id.substring(split + 1) : id).toLowerCase(Locale.ROOT);
            }
        }
    }

    public static final class PlayerBypassAutoRtp {
        private static final double TELEPORT_DISTANCE_SQ = 256.0;
        private static final long REPLY_WINDOW_MS = 5000L;
        private static final long STOP_REPLY_WINDOW_MS = 2500L;
        private static final long RESUME_GRACE_MS = 1000L;
        private static final long RESPAWN_GRACE_MS = 3000L;
        private static final long OFFLINE_LIMIT_MS = 30000L;
        private static final long MENU_CLICK_DELAY_MS = 300L;
        private static final long MENU_FILL_MS = 2500L;
        private static final long MENU_CLAIM_MS = 4000L;
        private static final int MAX_MENU_CLICKS = 3;
        private static final int MENU_NAMES_SHOWN = 10;
        private static final long LONG_COOLDOWN_MS = 60000L;
        private static final long BAR_REFRESH_MS = 2000L;
        private static final long NO_CHUNK = Long.MIN_VALUE;
        private static final long NEVER = Long.MIN_VALUE;
        private final meteordevelopment.meteorclient.systems.modules.Module module;
        private final Setting<Boolean> enabled;
        private final Setting<String> command;
        private final Setting<Double> scanTime;
        private final Setting<Double> delay;
        private final Setting<Double> timeout;
        private final Setting<Double> maxRtps;
        private final Setting<Boolean> stopOnSuspect;
        private final Setting<String> menuItem;
        private final Setting<Boolean> sound;
        private final Setting<Boolean> showCoordinates;
        private final AutoRtpLoop loop = new AutoRtpLoop();
        private final LongOpenHashSet knownSuspects = new LongOpenHashSet();
        private boolean listening;
        private final Bridge.Inbox inbox = new Bridge.Inbox();

        @EventHandler
        private void onMeteorTick(TickEvent.Pre event) {
            this.inbox.drain(this::onPacket);
            this.tick();
        }

        @EventHandler
        private void onMeteorReceive(PacketEvent.Receive event) {
            this.inbox.offer(event.packet);
        }

        @EventHandler
        private void onMeteorSend(PacketEvent.Send event) {
            this.onPacketSent(event.packet);
        }
        private ClientConnection link;
        private ClientWorld level;
        private Vec3d anchor;
        private int startChunkX;
        private int startChunkZ;
        private boolean wasDead;
        private long offlineSince;
        private long lastRevision;
        private boolean lastTryLanded;
        private long commandSentAt = Long.MIN_VALUE;
        private boolean sendingCommand;
        private volatile long userActionAt = Long.MIN_VALUE;
        private int menuId = -1;
        private int ignoredMenuId = -1;
        private long menuSeenAt;
        private boolean menuClicked;
        private int menuClicks;
        private long lastMenuClickAt;
        private long noticedCooldownUntil;
        private String lastBar = "";
        private long lastBarAt;

        public PlayerBypassAutoRtp(
            meteordevelopment.meteorclient.systems.modules.Module module,
            Setting<Boolean> enabled,
            Setting<String> command,
            Setting<Double> scanTime,
            Setting<Double> delay,
            Setting<Double> timeout,
            Setting<Double> maxRtps,
            Setting<Boolean> stopOnSuspect,
            Setting<String> menuItem,
            Setting<Boolean> sound,
            Setting<Boolean> showCoordinates
        ) {
            this.module = module;
            this.enabled = enabled;
            this.command = command;
            this.scanTime = scanTime;
            this.delay = delay;
            this.timeout = timeout;
            this.maxRtps = maxRtps;
            this.stopOnSuspect = stopOnSuspect;
            this.menuItem = menuItem;
            this.sound = sound;
            this.showCoordinates = showCoordinates;
        }

        public void start() {
            if (!this.loop.running()) {
                MinecraftClient mc = MinecraftClient.getInstance();
                ClientPlayerEntity player = mc.player;
                ClientPlayNetworkHandler connection = mc.getNetworkHandler();
                if (player != null && mc.world != null && connection != null && connection.getConnection().isOpen()) {
                    long now = System.currentTimeMillis();
                    AutoRtpLoop.Config config = this.config();
                    this.loop.start(now, config);
                    this.link = connection.getConnection();
                    this.level = mc.world;
                    this.anchor = player.getEntityPos();
                    this.startChunkX = player.getBlockPos().getX() >> 4;
                    this.startChunkZ = player.getBlockPos().getZ() >> 4;
                    this.wasDead = player.isDead();
                    this.offlineSince = 0L;
                    this.lastRevision = PlayerBypassLightTracker.visibilityRevision();
                    this.lastTryLanded = false;
                    this.noticedCooldownUntil = 0L;
                    this.lastBar = "";
                    this.resetMenu();
                    this.rememberSuspects();
                    if (!this.listening) {
                        this.listening = true;
                        this.inbox.clear();
                        MeteorClient.EVENT_BUS.subscribe(this);
                    }

                    ModuleChat.Body body = ModuleChat.body()
                        .good("Auto RTP started")
                        .text(": ")
                        .value("/" + this.command())
                        .text(", ")
                        .value(seconds(config.scanMs()))
                        .text(" scan per spot, at least ")
                        .value(seconds(config.delayMs()))
                        .text(" between RTPs");
                    if (config.maxRtps() > 0) {
                        body.text(", max ").value(config.maxRtps());
                    }

                    long cooldown = this.loop.cooldownLeft(now);
                    if (cooldown > 0L) {
                        this.noticedCooldownUntil = now + cooldown;
                        body.text(", server cooldown ").value(seconds(cooldown)).text(" left");
                        if (cooldown >= 60000L) {
                            body.text(" (turn Player Bypass off and on to clear it)");
                        }
                    }

                    this.say(body.text("."));
                } else {
                    this.say(ModuleChat.body().warn("Join a server first").text(", Auto RTP is off."));
                    this.enabled.set(false);
                }
            }
        }

        public void stopByUser() {
            if (!this.loop.running()) {
                this.unlisten();
            } else {
                this.stop(ModuleChat.body().text("Auto RTP stopped after ").value(this.loop.landings()).text(rtpWord(this.loop.landings())).text("."));
            }
        }

        public void forgetCooldown() {
            this.loop.forgetCooldown();
        }

        private void stop(ModuleChat.Body why) {
            boolean was = this.loop.running() || this.listening;
            this.loop.stop();
            this.unlisten();
            this.resetMenu();
            this.link = null;
            this.level = null;
            this.anchor = null;
            if (was && why != null) {
                this.say(why);
            }
        }

        private void stopWithRestartHint(ModuleChat.Body why) {
            this.stop(why.text(" Turn ").value("Auto RTP").text(" off and on to start again."));
        }

        private void unlisten() {
            if (this.listening) {
                MeteorClient.EVENT_BUS.unsubscribe(this);
            }

            this.listening = false;
            this.inbox.clear();
        }

        public boolean baseSpotted(int blockX, int blockZ, boolean disconnecting) {
            if (this.loop.running() && !this.atStartSpot(blockX >> 4, blockZ >> 4)) {
                this.found("Base", blockX, blockZ, disconnecting);
                return true;
            } else {
                return false;
            }
        }

        private void found(String what, int blockX, int blockZ, boolean disconnecting) {
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            boolean teleporting = this.loop.phase() == AutoRtpLoop.Phase.TELEPORTING;
            boolean moved = player != null
                && this.anchor != null
                && (player.getEntityWorld() != this.level || player.getEntityPos().squaredDistanceTo(this.anchor) > 256.0);
            boolean pending = this.loop.awaitingTeleport() && player != null && !moved;
            int rtps = this.loop.landings() + (teleporting && moved ? 1 : 0);
            boolean showPos = this.showCoordinates.get();
            ModuleChat.Body body = ModuleChat.body().good(what + " found");
            if (showPos) {
                body.text(" at ").value(blockX + ", " + blockZ);
            }

            this.stopWithRestartHint(body.text(" after ").value(rtps).text(rtpWord(rtps) + ". Auto RTP stopped."));
            if (pending && !disconnecting) {
                this.say(
                    ModuleChat.body()
                        .warn("Your /" + this.command() + " is still pending")
                        .text(": move a little to cancel it (most servers cancel a teleport when you move),")
                        .text(" or the server may still teleport you away.")
                );
            }

            ChallengeToast.addOrUpdate(
                new ItemStack(what.equals("Base") ? Items.PLAYER_HEAD : Items.SPYGLASS),
                what + " Found - Auto RTP",
                Text.literal(showPos ? "at " + blockX + ", " + blockZ : "after " + rtps + rtpWord(rtps)),
                this.sound.get()
            );
            if (this.sound.get()) {
                MinecraftClient.getInstance().getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.0F));
            }
        }

        private void tick() {
            if (this.loop.running()) {
                MinecraftClient mc = MinecraftClient.getInstance();
                ClientPlayerEntity player = mc.player;
                ClientPlayNetworkHandler connection = mc.getNetworkHandler();
                long now = System.currentTimeMillis();
                if (this.link != null && this.link.isOpen() && (connection == null || connection.getConnection() == this.link)) {
                    if (player != null && mc.world != null && connection != null && mc.interactionManager != null) {
                        this.offlineSince = 0L;
                        AutoRtpLoop.Config config = this.config();
                        long revision = PlayerBypassLightTracker.visibilityRevision();
                        if (revision != this.lastRevision) {
                            this.lastRevision = revision;
                            this.loop.dataArrived(now);
                        }

                        if (player.isDead()) {
                            if (!this.wasDead) {
                                this.wasDead = true;
                                this.loop.interrupt(now, config);
                                this.resetMenu();
                            }

                            this.loop.holdUntil(now + 3000L);
                            this.bar(now, this.label(config) + " - paused, you died", now - this.lastBarAt >= 2000L);
                        } else {
                            if (this.wasDead) {
                                this.wasDead = false;
                                this.level = mc.world;
                                this.anchor = player.getEntityPos();
                                this.loop.holdUntil(now + 3000L);
                            }

                            boolean levelChanged = mc.world != this.level;
                            if (levelChanged) {
                                this.level = mc.world;
                                this.knownSuspects.clear();
                            }

                            if (levelChanged || this.anchor != null && player.getEntityPos().squaredDistanceTo(this.anchor) > 256.0) {
                                switch (this.loop.phase()) {
                                    case TELEPORTING:
                                        this.land(player, now, config);
                                        break;
                                    case SCANNING:
                                        this.anchor = player.getEntityPos();
                                        this.loop.relanded(now, config);
                                        break;
                                    default:
                                        if (this.loop.landedLate(now, config)) {
                                            this.anchor = player.getEntityPos();
                                            this.closeMenu(player);
                                            this.resetMenu();
                                        } else if (levelChanged) {
                                            this.stopWithRestartHint(ModuleChat.body().warn("World changed").text(", Auto RTP stopped."));
                                            return;
                                        }
                                }
                            }

                            if (this.stopOnSuspect.get() && !levelChanged) {
                                long suspect = this.newSuspectNear(mc, player);
                                if (suspect != Long.MIN_VALUE) {
                                    this.found("Suspect", (ChunkPos.getPackedX(suspect) << 4) + 8, (ChunkPos.getPackedZ(suspect) << 4) + 8, false);
                                    return;
                                }
                            }

                            if (!this.handleMenu(mc, player, now, config)) {
                                String pause = mc.currentScreen != null && !this.ourMenuOpen(mc, player) ? "a menu is open" : null;
                                if (pause != null) {
                                    this.loop.holdUntil(now + 1000L);
                                }

                                switch (this.loop.tick(now, config)) {
                                    case SEND:
                                        this.send(player, connection, now);
                                        break;
                                    case TIMED_OUT:
                                        this.lastTryLanded = false;
                                        this.closeMenu(player);
                                        break;
                                    case SCAN_CLEAR:
                                        this.lastTryLanded = true;
                                        break;
                                    case LIMIT:
                                        this.stopWithRestartHint(
                                            ModuleChat.body().text("Max RTPs reached (").value(config.maxRtps()).text("), no base found. Auto RTP stopped.")
                                        );
                                        return;
                                    case GAVE_UP:
                                        this.closeMenu(player);
                                        this.stopWithRestartHint(
                                            ModuleChat.body()
                                                .warn("No teleport after 5 tries")
                                                .text(", check ")
                                                .value("RTP Command")
                                                .text(" and ")
                                                .value("Menu Item")
                                                .text(". Auto RTP stopped.")
                                        );
                                        return;
                                }

                                this.progress(now, pause, config);
                            }
                        }
                    } else {
                        if (this.offlineSince == 0L) {
                            this.offlineSince = now;
                        }

                        if (now - this.offlineSince > 30000L) {
                            this.stopWithRestartHint(ModuleChat.body().warn("No world for 30s").text(", Auto RTP stopped."));
                        }
                    }
                } else {
                    this.stopWithRestartHint(ModuleChat.body().warn("Disconnected").text(", Auto RTP stopped."));
                }
            }
        }

        private void send(ClientPlayerEntity player, ClientPlayNetworkHandler connection, long now) {
            this.anchor = player.getEntityPos();
            this.resetMenu();
            this.rememberSuspects();
            this.commandSentAt = now;
            this.sendingCommand = true;

            try {
                connection.sendChatCommand(this.command());
            } finally {
                this.sendingCommand = false;
            }
        }

        private void land(ClientPlayerEntity player, long now, AutoRtpLoop.Config config) {
            this.anchor = player.getEntityPos();
            this.closeMenu(player);
            this.resetMenu();
            this.loop.landed(now, config);
        }

        private void onPacket(Packet<?> packet) {
            if (this.loop.running()) {
                if (packet instanceof EntityDamageS2CPacket damage) {
                    this.onDamage(damage);
                } else if (packet instanceof GameMessageS2CPacket chat) {
                    this.onServerText(chat.comp_763().getString(), !chat.comp_906());
                } else if (packet instanceof TitleS2CPacket title) {
                    this.onServerText(title.comp_2281().getString(), false);
                } else if (packet instanceof SubtitleS2CPacket subtitle) {
                    this.onServerText(subtitle.comp_2280().getString(), false);
                }
            }
        }

        private void onPacketSent(Packet<?> packet) {
            if (!this.sendingCommand) {
                if (packet instanceof PlayerInteractBlockC2SPacket
                    || packet instanceof CommandExecutionC2SPacket
                    || packet instanceof ChatCommandSignedC2SPacket
                    || packet instanceof PlayerInteractEntityC2SPacket interact && isInteraction(interact)) {
                    this.userActionAt = System.currentTimeMillis();
                }
            }
        }

        private static boolean isInteraction(PlayerInteractEntityC2SPacket packet) {
            final boolean[] interaction = new boolean[]{false};
            packet.handle(new Handler() {
                @Override
                public void interact(Hand hand) {
                    interaction[0] = true;
                }

                @Override
                public void interactAt(Hand hand, Vec3d location) {
                    interaction[0] = true;
                }

                @Override
                public void attack() {
                }
            });
            return interaction[0];
        }

        private void onServerText(String raw, boolean chatLine) {
            long now = System.currentTimeMillis();
            boolean teleporting = this.loop.phase() == AutoRtpLoop.Phase.TELEPORTING;
            if (teleporting || this.loop.sentWithin(now, 5000L)) {
                if (!chatLine || !RtpReply.looksLikePlayerChat(raw, otherPlayerNames())) {
                    RtpReply reply = RtpReply.parse(raw);
                    boolean fresh = this.loop.sentWithin(now, 2500L);
                    switch (reply.kind()) {
                        case COOLDOWN:
                            this.loop.cooldown(now, reply.millis());
                            this.noticeCooldown(now, reply.millis());
                            break;
                        case WARMUP:
                            this.loop.warmup(now, reply.millis(), this.config());
                            if (reply.nextUseMs() >= 0L) {
                                this.loop.nextUseIn(now, reply.nextUseMs());
                                this.noticeCooldown(now, reply.nextUseMs());
                            }
                            break;
                        case CANCELLED:
                            this.loop.cancelled(now);
                            break;
                        case UNKNOWN_COMMAND:
                            if (fresh) {
                                this.stopWithRestartHint(
                                    ModuleChat.body()
                                        .warn("The server does not know ")
                                        .value("/" + this.command())
                                        .text(", check ")
                                        .value("RTP Command")
                                        .text(". Auto RTP stopped.")
                                );
                            }
                            break;
                        case NO_PERMISSION:
                            if (fresh) {
                                this.stopWithRestartHint(ModuleChat.body().warn("No permission for ").value("/" + this.command()).text(". Auto RTP stopped."));
                            }
                            break;
                        case COMBAT:
                            if (teleporting && fresh) {
                                this.stopWithRestartHint(ModuleChat.body().danger("In combat").text(", Auto RTP stopped."));
                            }
                    }
                }
            }
        }

        private void noticeCooldown(long now, long ms) {
            long until = now + ms;
            if (ms >= 60000L && until > this.noticedCooldownUntil + 5000L) {
                this.noticedCooldownUntil = until;
                this.say(ModuleChat.body().text("Server cooldown ").value(seconds(ms)).text(", Auto RTP waits."));
            }
        }

        private static List<String> otherPlayerNames() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayNetworkHandler connection = mc.getNetworkHandler();
            if (connection == null) {
                return List.of();
            } else {
                ClientPlayerEntity self = mc.player;
                UUID selfId = self == null ? null : self.getUuid();
                String selfName = self == null ? null : self.getGameProfile().name();
                List<String> names = new ArrayList<>();

                for (PlayerListEntry info : connection.getPlayerList()) {
                    GameProfile profile = info.getProfile();
                    if (profile != null && profile.name() != null && !Objects.equals(profile.id(), selfId) && !profile.name().equalsIgnoreCase(selfName)) {
                        names.add(profile.name());
                    }
                }

                return names;
            }
        }

        private void onDamage(EntityDamageS2CPacket packet) {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.world != null && packet.comp_1267() == player.getId()) {
                Entity cause = packet.comp_1269() >= 0 ? mc.world.getEntityById(packet.comp_1269()) : null;
                if (cause != player) {
                    boolean byPlayer = cause instanceof PlayerEntity
                        || packet.comp_1268().matchesKey(DamageTypes.PLAYER_ATTACK)
                        || packet.comp_1268().matchesKey(DamageTypes.PLAYER_EXPLOSION);
                    if (byPlayer) {
                        ModuleChat.Body body = ModuleChat.body().danger("Hit by ");
                        if (cause instanceof PlayerEntity attacker) {
                            body.name(attacker.getGameProfile().name());
                        } else {
                            body.text("a player");
                        }

                        this.stopWithRestartHint(body.text(", Auto RTP stopped (combat)."));
                    }
                }
            }
        }

        private boolean handleMenu(MinecraftClient mc, ClientPlayerEntity player, long now, AutoRtpLoop.Config config) {
            if (this.loop.phase() == AutoRtpLoop.Phase.TELEPORTING && containerOpen(mc, player)) {
                ScreenHandler menu = player.currentScreenHandler;
                if (menu.syncId != this.menuId) {
                    if (menu.syncId == this.ignoredMenuId) {
                        return false;
                    }

                    if (!this.menuMayBeOurs(now)) {
                        this.ignoredMenuId = menu.syncId;
                        return false;
                    }

                    if (this.menuClicks >= 3) {
                        this.stopWithRestartHint(ModuleChat.body().warn("The RTP menu keeps opening").text(", Auto RTP stopped."));
                        return true;
                    }

                    this.menuId = menu.syncId;
                    this.menuSeenAt = now;
                    this.menuClicked = false;
                    this.loop.extend(now, config);
                }

                if (!this.menuClicked && now - this.menuSeenAt >= 300L) {
                    List<String> names = new ArrayList<>();
                    String wanted = this.menuItem.get().trim();
                    int slot = findSlot(menu, wanted, names);
                    boolean loading = now - this.menuSeenAt < 2500L;
                    if (wanted.isEmpty()) {
                        if (names.isEmpty() && loading) {
                            return false;
                        } else {
                            this.stopWithRestartHint(
                                ModuleChat.body()
                                    .warn("The RTP command opened a menu")
                                    .text(", set ")
                                    .value("Menu Item")
                                    .text(" to the item to click")
                                    .text(nameList(names))
                                    .text(". Auto RTP stopped.")
                            );
                            return true;
                        }
                    } else if (slot >= 0) {
                        mc.interactionManager.clickSlot(menu.syncId, slot, 0, SlotActionType.PICKUP, player);
                        this.menuClicked = true;
                        this.menuClicks++;
                        this.lastMenuClickAt = now;
                        this.loop.extend(now, config);
                        return false;
                    } else if (loading) {
                        return false;
                    } else {
                        this.stopWithRestartHint(ModuleChat.body().warn("No \"" + wanted + "\" in the RTP menu").text(nameList(names)).text(". Auto RTP stopped."));
                        return true;
                    }
                } else {
                    return false;
                }
            } else {
                return false;
            }
        }

        private boolean menuMayBeOurs(long now) {
            if (this.commandSentAt != Long.MIN_VALUE && this.userActionAt < this.commandSentAt) {
                return now - this.commandSentAt <= 4000L ? true : this.menuClicks > 0 && now - this.lastMenuClickAt <= 4000L;
            } else {
                return false;
            }
        }

        private static int findSlot(ScreenHandler menu, String wanted, List<String> names) {
            List<Slot> slots = new ArrayList<>();
            List<String> slotNames = new ArrayList<>();
            List<String> slotIds = new ArrayList<>();

            for (Slot slot : menu.slots) {
                if (slot.inventory instanceof PlayerInventory) {
                    break;
                }

                ItemStack stack = slot.getStack();
                if (!stack.isEmpty()) {
                    String name = RtpReply.normalize(stack.getName().getString());
                    slots.add(slot);
                    slotNames.add(name);
                    slotIds.add(Registries.ITEM.getId(stack.getItem()).getPath());
                    if (!name.isEmpty() && !names.contains(name)) {
                        names.add(name);
                    }
                }
            }

            for (String part : wanted.split(",")) {
                String text = RtpReply.normalize(part);
                if (!text.isEmpty()) {
                    String id = text.replace(' ', '_');

                    for (int i = 0; i < slots.size(); i++) {
                        if (slotNames.get(i).contains(text) || slotIds.get(i).equals(id)) {
                            return slots.get(i).id;
                        }
                    }
                }
            }

            return -1;
        }

        private static String nameList(List<String> names) {
            if (names.isEmpty()) {
                return "";
            } else {
                List<String> shown = names.size() > 10 ? names.subList(0, 10) : names;
                return " (items: " + String.join(", ", shown) + (names.size() > shown.size() ? ", ..." : "") + ")";
            }
        }

        private static boolean containerOpen(MinecraftClient mc, ClientPlayerEntity player) {
            return player.currentScreenHandler != player.playerScreenHandler && mc.currentScreen instanceof HandledScreen;
        }

        private boolean ourMenuOpen(MinecraftClient mc, ClientPlayerEntity player) {
            return this.menuId >= 0 && containerOpen(mc, player) && player.currentScreenHandler.syncId == this.menuId;
        }

        private void closeMenu(ClientPlayerEntity player) {
            if (this.menuId >= 0 && player.currentScreenHandler != player.playerScreenHandler && player.currentScreenHandler.syncId == this.menuId) {
                player.closeHandledScreen();
            }
        }

        private void resetMenu() {
            this.menuId = -1;
            this.ignoredMenuId = -1;
            this.menuClicked = false;
            this.menuClicks = 0;
        }

        private void rememberSuspects() {
            this.knownSuspects.clear();
            LongIterator var1 = PlayerBypassLightTracker.snapshots().keySet().iterator();

            while (var1.hasNext()) {
                long key = (Long)var1.next();
                if (PlayerBypassLightTracker.isSuspect(key)) {
                    this.knownSuspects.add(key);
                }
            }
        }

        private long newSuspectNear(MinecraftClient mc, ClientPlayerEntity player) {
            int radius = mc.options.getClampedViewDistance() + 1;
            int centerX = player.getBlockPos().getX() >> 4;
            int centerZ = player.getBlockPos().getZ() >> 4;
            ObjectIterator var6 = PlayerBypassLightTracker.snapshots().long2ObjectEntrySet().iterator();

            while (var6.hasNext()) {
                Entry<ChunkLightSnapshot> entry = (Entry<ChunkLightSnapshot>)var6.next();
                long key = entry.getLongKey();
                if (!this.knownSuspects.contains(key)
                    && PlayerBypassLightTracker.isSuspect(key)
                    && PlayerBypassLightTracker.isFlagged(key, (ChunkLightSnapshot)entry.getValue())) {
                    int chunkX = ChunkPos.getPackedX(key);
                    int chunkZ = ChunkPos.getPackedZ(key);
                    if (Math.abs(chunkX - centerX) <= radius && Math.abs(chunkZ - centerZ) <= radius && !this.atStartSpot(chunkX, chunkZ)) {
                        return key;
                    }
                }
            }

            return Long.MIN_VALUE;
        }

        private boolean atStartSpot(int chunkX, int chunkZ) {
            if (this.loop.landings() > 0) {
                return false;
            } else {
                int radius = MinecraftClient.getInstance().options.getClampedViewDistance() + 1;
                return Math.abs(chunkX - this.startChunkX) <= radius && Math.abs(chunkZ - this.startChunkZ) <= radius;
            }
        }

        private void progress(long now, String pause, AutoRtpLoop.Config config) {
            String label = this.label(config);
            String text;
            if (pause != null) {
                text = label + " - paused, " + pause;
            } else {
                long next = this.loop.nextSendIn(now);

                text = switch (this.loop.phase()) {
                    case TELEPORTING -> label + " - waiting for the teleport";
                    case SCANNING -> label + " - scanning, " + seconds(this.loop.scanLeft(now)) + " left";
                    case WAITING -> this.loop.cooldownLeft(now) > 0L
                        ? label + " - server cooldown, next in " + seconds(next)
                        : (
                            this.loop.landings() == 0 && this.loop.sent() == 0
                                ? label + " - starting" + (next >= 1000L ? " in " + seconds(next) : "")
                                : (
                                    !this.lastTryLanded
                                        ? label + " - no teleport, retry in " + seconds(next)
                                        : (
                                            this.loop.settling(now)
                                                ? label + " - no base yet, chunks still loading"
                                                : label + " - no base, next in " + seconds(next)
                                        )
                                )
                        );
                    default -> "";
                };
            }

            boolean refresh = this.loop.phase() != AutoRtpLoop.Phase.TELEPORTING && now - this.lastBarAt >= 2000L;
            this.bar(now, text, refresh);
        }

        private String label(AutoRtpLoop.Config config) {
            return "Auto RTP #" + this.loop.sent() + (config.maxRtps() > 0 ? "/" + config.maxRtps() : "");
        }

        private void bar(long now, String text, boolean refresh) {
            if (!text.isEmpty() && (!text.equals(this.lastBar) || refresh)) {
                this.lastBar = text;
                this.lastBarAt = now;
                ModuleChat.actionBarAlways(this.module, ModuleChat.body().text(text));
            }
        }

        private AutoRtpLoop.Config config() {
            return new AutoRtpLoop.Config(millis(this.scanTime), millis(this.delay), millis(this.timeout), this.maxRtps.get().intValue());
        }

        private String command() {
            String text = this.command.get().trim();

            while (text.startsWith("/")) {
                text = text.substring(1).trim();
            }

            return text.isEmpty() ? "rtp" : text;
        }

        private void say(ModuleChat.Body body) {
            ModuleChat.sendAlways(this.module, body);
        }

        private static long millis(Setting<Double> setting) {
            return Math.round(setting.get() * 1000.0);
        }

        private static String seconds(long ms) {
            long s = (ms + 999L) / 1000L;
            return s >= 120L ? String.format(Locale.ROOT, "%dm %ds", s / 60L, s % 60L) : s + "s";
        }

        private static String rtpWord(int count) {
            return count == 1 ? " RTP" : " RTPs";
        }
    }
}
