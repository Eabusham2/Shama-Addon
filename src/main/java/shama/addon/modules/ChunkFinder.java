package shama.addon.modules;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.events.world.BlockUpdateEvent;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.GuardianEntity;
import net.minecraft.entity.passive.CatEntity;
import net.minecraft.entity.passive.FoxEntity;
import net.minecraft.entity.passive.IronGolemEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.WorldChunk;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import shama.addon.oresim.SeedScan.AdvancedScanner;
import shama.addon.parts.PastActivity;
import shama.addon.parts.SusChunks;
import shama.addon.detect.HiddenPlayers.ChallengeToast;
import shama.addon.detect.HiddenPlayers.ChunkAreas;
import shama.addon.util.Glyphs.ChunkOverlay;
import shama.addon.util.Geodes.LevelUtil;
import shama.addon.util.Bridge.ModuleChat;
import it.unimi.dsi.fastutil.longs.Long2IntMaps;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap.Entry;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalLong;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.text.Text;
import net.minecraft.util.math.ColorHelper;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.gen.GeneratorOptions;

/**
 * Chunk Finder++ — pick which detection METHOD(s) run; a chunk is flagged if any enabled
 * method hits:
 *
 *   Geology  - isolated vertical mineral LINES (cobblestone/tuff/andesite/diorite/obsidian
 *              columns over a length, with no same-block within an isolation radius = a
 *              player pillar/tunnel, not natural), plus deepslate anomalies (normal above
 *              Y16, cobbled, or rotated). Trial-chamber-heavy chunks are skipped.
 *   Entities - kept pets / farm mobs above Y16 (villager, iron golem, fox, cat) within range.
 *   Growth   - farm-scale growth: kelp or vine columns at least 'growth-length' tall.
 *   Velocity - a nonzero entity-velocity packet reveals a loaded/active chunk.
 *
 * Flagged chunks render a flat box at 'render-y' with optional tracers, and nearby flags
 * merge so one base doesn't spam markers.
 */
public class ChunkFinder extends Module {
    /** Extra chunks beyond the draw range that we keep results for, so highlights stay put as you move. */
    private static final int KEEP_MARGIN = 12;
    /** Chunks already announced in chat — never pruned, so nothing is reported twice. */
    private final java.util.Set<Long> announced = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public enum MethodPreset { All, Fast, Thorough, Custom }

    private final SettingGroup sgMethods = settings.getDefaultGroup();
    private final Setting<Integer> ignoreNearMe = sgMethods.add(new IntSetting.Builder()
        .name("ignore-near-me")
        .description("Never flag chunks this close to you. Mining or building changes the very blocks this looks for, so without it your own work keeps flagging the chunk you are standing in.")
        .defaultValue(2).min(0).max(16).sliderRange(0, 8).build());

    private final Setting<Double> chunkDelay = sgMethods.add(new DoubleSetting.Builder()
        .name("chunk-delay")
        .description("Hold each newly arrived chunk this long before scanning it. Flying somewhere new delivers chunks faster than they can be checked, and the queue starts dropping the oldest ones before they are ever looked at. A short delay lets the backlog clear first, so nothing is thrown away unscanned. 0 scans as fast as it can.")
        .defaultValue(0.0).min(0).max(10).sliderRange(0, 3).decimalPlaces(1).build());

    private final Setting<Integer> minEvidence = sgMethods.add(new IntSetting.Builder().name("sensitivity").description("How many separate detections a place needs before it gets flagged, out of 20. 1 means a single hit is enough — noisy but misses nothing. 10 means it wants ten before it says anything. This is the only number most people need to touch.").defaultValue(3).min(1).max(20).sliderRange(1, 20).build());
    private final Setting<Integer> zoneSize = sgMethods.add(new IntSetting.Builder()
        .name("scan-zone-size")
        .description("Group chunks into zones this many across before deciding anything. 1 keeps every chunk separate, which is the most precise. Higher merges neighbours into one find, so a base spread over several chunks reports once instead of lighting up a whole grid. 6 is the widest, which covers a large base without swallowing unrelated ground.")
        .defaultValue(1).min(1).max(6).sliderRange(1, 6).build());

    /** Collapse a chunk coord onto its zone, so neighbouring chunks count as one place. */
    private long zoneKey(int cx, int cz) {
        int n = Math.max(1, zoneSize.get());
        return ChunkPos.toLong(Math.floorDiv(cx, n) * n, Math.floorDiv(cz, n) * n);
    }

    private final Setting<Boolean> customThresholds = sgMethods.add(new BoolSetting.Builder()
        .name("custom-thresholds")
        .description("Set each threshold by hand instead of letting the sensitivity slider work them out. Leave this off unless you want to fine-tune one particular detection.")
        .defaultValue(false).build());

    /**
     * How many hits are needed before something is flagged. Normally that's just the sensitivity
     * slider — one number, so sensitivity 1 flags on a single detection and sensitivity 10 needs
     * ten. Turning on custom thresholds lets each detection use its own number instead.
     */
    /**
     * A threshold that isn't a simple hit count — a column height, a weighted score, a tunnel
     * length. It follows sensitivity in the same direction: a low number is looser, a high number
     * is tighter. At the default sensitivity it sits on its own tuned value.
     */
    private int scaled(Setting<Integer> setting, int base) {
        if (customThresholds.get()) return setting.get();
        return Math.max(1, (int) Math.round(base * (minEvidence.get() / 3.0)));
    }

    private int hitsNeeded(Setting<Integer> setting) {
        return customThresholds.get() ? setting.get() : minEvidence.get();
    }

    private final Setting<MethodPreset> methodPreset = sgMethods.add(new EnumSetting.Builder<MethodPreset>()
        .name("methods")
        .description("Which detection methods to run. Fast = the cheap packet-based ones only (kind to your framerate). Thorough = everything including the block scans. All = same as Thorough. Custom = pick them yourself below.")
        .defaultValue(MethodPreset.All).build());
    private final Setting<Integer> scanRate = sgMethods.add(new IntSetting.Builder()
        .name("scan-rate")
        .description("How many newly loaded chunks to analyse each tick. Lower this if the game stutters while flying or after an RTP; raise it to find things sooner.")
        .defaultValue(4).min(1).max(64).sliderRange(1, 16).build());
    private final SettingGroup sgGeo = settings.createGroup("Geology");
    private final SettingGroup sgRender = settings.createGroup("Render");

    // Which methods run.
    private final Setting<Boolean> mGeology = sgMethods.add(new BoolSetting.Builder().name("method-geology").description("Isolated mineral lines + deepslate anomalies (mined bases/tunnels).").defaultValue(true).visible(() -> methodPreset.get() == MethodPreset.Custom).build());
    private final Setting<Boolean> mEntities = sgMethods.add(new BoolSetting.Builder().name("method-entities").description("Kept pets / farm mobs above Y16 (villager, iron golem, fox, cat).").defaultValue(true).visible(() -> methodPreset.get() == MethodPreset.Custom).build());
    private final Setting<Boolean> mGrowth = sgMethods.add(new BoolSetting.Builder().name("method-growth").description("Farm-scale kelp/vine columns.").defaultValue(true).visible(() -> methodPreset.get() == MethodPreset.Custom).build());
    private final Setting<Boolean> mVelocity = sgMethods.add(new BoolSetting.Builder().name("method-velocity").description("Flag chunks that emit nonzero entity-velocity packets.").defaultValue(false).visible(() -> methodPreset.get() == MethodPreset.Custom).build());
    private final Setting<Boolean> mStorage = sgMethods.add(new BoolSetting.Builder().name("method-storage").description("Flag chunks packed with containers (stash / storage room).").defaultValue(true).visible(() -> methodPreset.get() == MethodPreset.Custom).build());
    private final Setting<Integer> storageThreshold = sgMethods.add(new IntSetting.Builder().name("storage-threshold").description("Containers in a chunk to flag it.").defaultValue(5).range(1, 50).sliderRange(1, 30).visible(() -> customThresholds.get() && mStorage.get()).build());
    private final Setting<Boolean> mSkylight = sgMethods.add(new BoolSetting.Builder().name("method-skylight").description("Roof detection (AnomalyColumnScanner method): flags surface columns that SHOULD see open sky but have blocked skylight above sea level = someone built a roof/overhang over them.").defaultValue(false).visible(() -> methodPreset.get() == MethodPreset.Custom).build());
    private final Setting<Integer> skylightThreshold = sgMethods.add(new IntSetting.Builder().name("skylight-columns").description("Roofed columns in a chunk to flag it.").defaultValue(20).range(1, 200).sliderRange(4, 100).visible(mSkylight::get).build());
    private final Setting<Boolean> flatClusters = sgMethods.add(new BoolSetting.Builder()
        .name("flat-clusters")
        .description("Highlight patches of blocks laid out flat, the way a floor or a platform is. Terrain almost never produces a level slab of one material, so a flat patch is somebody having built one. The patch is drawn where it actually is rather than the whole chunk, and it can sit at any height: a floor, a roof, or a landing partway up a shaft.")
        .defaultValue(false).build());
    private final Setting<Integer> flatMin = sgMethods.add(new IntSetting.Builder()
        .name("flat-min-blocks")
        .description("How many blocks a level patch needs before it counts. Small numbers pick up natural ledges; a proper floor is much bigger than that.")
        .defaultValue(20).min(4).max(256).sliderRange(8, 80).visible(flatClusters::get).build());
    private final Setting<SettingColor> flatColor = sgMethods.add(new ColorSetting.Builder()
        .name("flat-color").description("Colour used for those patches.")
        .defaultValue(new SettingColor(60, 130, 255, 90)).visible(flatClusters::get).build());

    private final Setting<Boolean> mUnnatural = sgMethods.add(new BoolSetting.Builder()
        .name("method-unnatural")
        .description("Blocks that do not generate underground: cobblestone, planks of any wood, torches, rails, ladders and crafting tables. None of it forms naturally down there, so a cluster of it is somebody's build.")
        .defaultValue(true).visible(() -> methodPreset.get() == MethodPreset.Custom).build());
    private final Setting<Integer> unnaturalY = sgMethods.add(new IntSetting.Builder()
        .name("unnatural-below-y")
        .description("Only count those blocks below this height, where none of them belong.")
        .defaultValue(50).min(-64).max(320).sliderRange(-64, 64)
        .visible(() -> methodPreset.get() == MethodPreset.Custom).build());

    private final Setting<Boolean> mRedstone = sgMethods.add(new BoolSetting.Builder()
        .name("method-redstone")
        .description("Powered redstone: repeaters and comparators that are currently carrying a signal. Redstone only stays powered while something is driving it, so a live circuit underground is a base that is running right now rather than one somebody abandoned.")
        .defaultValue(true).visible(() -> methodPreset.get() == MethodPreset.Custom).build());

    private final Setting<Boolean> mScore = sgMethods.add(new BoolSetting.Builder().name("method-score").description("Weighted scoring: each signal in a chunk adds weighted points; flag if total >= min-score. Catches bases that are only mildly suspicious on any single signal but add up.").defaultValue(false).build());
    private final Setting<Integer> minScore = sgMethods.add(new IntSetting.Builder().name("min-score").description("Total weighted score to flag a chunk.").defaultValue(30).range(1, 300).sliderRange(5, 150).visible(() -> customThresholds.get() && mScore.get()).build());

    // Geology tuning defaults.
    private final Setting<Integer> lineLength = sgGeo.add(new IntSetting.Builder().name("line-length").description("Min vertical run to count as a line.").defaultValue(10).range(4, 30).sliderRange(5, 20).visible(mGeology::get).build());
    private final Setting<Integer> isolationRadius = sgGeo.add(new IntSetting.Builder().name("isolation-radius").description("A line is only counted if no same block sits within this radius (natural rock is clustered).").defaultValue(8).range(2, 20).sliderRange(3, 16).visible(mGeology::get).build());
    // Per-type deepslate detection (each type has its own toggle + threshold, each flags independently)
    private final Setting<Boolean> detectNormalDeepslate = sgGeo.add(new BoolSetting.Builder().name("detect-normal-deepslate").description("Look for ordinary deepslate placed where it shouldn't be. Deepslate only forms deep underground, so finding it up high usually means someone put it there.").defaultValue(true).visible(mGeology::get).build());
    private final Setting<Integer> deepslateThreshold = sgGeo.add(new IntSetting.Builder().name("deepslate-threshold").description("How many suspicious deepslate blocks (of the types ticked above) must be in a chunk before it's flagged. Lower = more sensitive, more false alarms.").defaultValue(2).range(1, 30).sliderRange(1, 20).visible(() -> customThresholds.get() && mGeology.get()).build());
    private final Setting<Boolean> detectCobbledDeepslate = sgGeo.add(new BoolSetting.Builder().name("detect-cobbled-deepslate").description("Look for cobbled deepslate (the cracked kind you get from mining it). It doesn't occur naturally, so a pile of it means player mining/building.").defaultValue(true).visible(mGeology::get).build());
    private final Setting<Boolean> detectRotatedDeepslate = sgGeo.add(new BoolSetting.Builder().name("detect-rotated-deepslate").description("Look for deepslate turned on its side. Natural deepslate always stands upright, so sideways ones were placed by a player.").defaultValue(true).visible(mGeology::get).build());
    private final Setting<Integer> normalDeepslateMinY = sgGeo.add(new IntSetting.Builder().name("deepslate-min-y").description("Normal deepslate at/above this Y is suspicious (it's naturally below 0).").defaultValue(16).range(-64, 320).sliderRange(0, 64).visible(mGeology::get).build());
    private final Setting<Boolean> ignoreExposed = sgGeo.add(new BoolSetting.Builder().name("ignore-exposed").description("Ignore blocks touching air/fluid (natural exposure).").defaultValue(true).visible(mGeology::get).build());
    private final Setting<Integer> trialChamberSkip = sgGeo.add(new IntSetting.Builder().name("trial-chamber-skip").description("Skip a chunk with at least this many trial-chamber blocks.").defaultValue(40).range(0, 200).sliderRange(10, 100).visible(mGeology::get).build());

    private final Setting<Integer> growthLength = sgMethods.add(new IntSetting.Builder().name("min-column-height").description("Kelp/vine column height that counts as a farm .").defaultValue(25).range(4, 60).sliderRange(6, 40).visible(() -> customThresholds.get() && mGrowth.get()).build());
    private final Setting<Double> entityRange = sgMethods.add(new DoubleSetting.Builder().name("entity-range").description("Max distance to react to a suspicious entity/velocity.").defaultValue(256).min(16).sliderRange(64, 512).build());

    private final Setting<Integer> chunkRange = sgRender.add(new IntSetting.Builder().name("range").description("How far out to look for and show flagged chunks, measured in chunks around you. 0 = only the chunk you stand in, 8 = a 17x17 chunk area. Bigger = see more but heavier.").defaultValue(8).min(0).max(32).sliderRange(0, 16).build());
    private final Setting<Boolean> ignoreHoley = sgRender.add(new meteordevelopment.meteorclient.settings.BoolSetting.Builder().name("ignore-holey").description("Don't highlight a flagged chunk if it has an exposed vertical hole (cuts natural cave false positives).").defaultValue(false).build());
    private final Setting<Boolean> evidenceWindow = sgRender.add(new meteordevelopment.meteorclient.settings.BoolSetting.Builder().name("require-min-evidence").description("Also require a chunk to hold at least 'sensitivity' evidence blocks (vines, kelp, or placed deepslate) before showing it. Filters out chunks that tripped on one weak signal.").defaultValue(false).build());
    private final Setting<Boolean> loadedTicks = sgRender.add(new meteordevelopment.meteorclient.settings.BoolSetting.Builder().name("loaded-ticks").description("Also flag chunks that stay loaded near you for a long time (persistent = base).").defaultValue(false).build());
    private final Setting<Integer> loadedTicksRequired = sgRender.add(new IntSetting.Builder().name("loaded-ticks-required").description("Ticks a chunk must stay loaded to flag.").defaultValue(600).min(20).max(6000).sliderRange(100, 2400).visible(loadedTicks::get).build());
    private final Setting<Double> renderY = sgRender.add(new DoubleSetting.Builder().name("render-y").description("Y level to draw the chunk box.").defaultValue(64).min(-64).max(320).sliderRange(-64, 320).build());
    private final Setting<Boolean> tracers = sgRender.add(new BoolSetting.Builder().name("tracers").description("Draw a line from you to each flagged chunk so you can see the direction at a glance.").defaultValue(false).build());
    private final Setting<Boolean> chatAlert = sgRender.add(new BoolSetting.Builder().name("chat").description("Print a message in chat when a new suspicious chunk is found.").defaultValue(true).build());
    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>().name("shape-mode").description("How the boxes are drawn: outline only, filled sides only, or both.").defaultValue(ShapeMode.Both).build());
    private final Setting<SettingColor> sideColor = sgRender.add(new ColorSetting.Builder().name("fill-color").description("The colour of the filled/shaded part of the box.").defaultValue(new SettingColor(0, 255, 255, 90)).build());
    private final Setting<SettingColor> lineColor = sgRender.add(new ColorSetting.Builder().name("line-color").description("The colour of the box outline.").defaultValue(new SettingColor(0, 255, 255, 255)).build());
    private final Setting<Boolean> highlightBlocks = sgRender.add(new BoolSetting.Builder().name("highlight-blocks").description("Instead of only a chunk box, colour each individual anomaly block (deepslate/cobbled/rotated) inside a flagged chunk.").defaultValue(false).build());
    private final Setting<SettingColor> highlightColor = sgRender.add(new ColorSetting.Builder().name("highlight-color").description("The colour used when highlighting the individual suspicious blocks inside a chunk.").defaultValue(new SettingColor(255, 255, 0, 160)).visible(highlightBlocks::get).build());

    // Mineral types scanned for lines.
    private static final Block[] LINE_BLOCKS = {Blocks.COBBLESTONE, Blocks.TUFF, Blocks.ANDESITE, Blocks.DIORITE, Blocks.OBSIDIAN, Blocks.GRANITE, Blocks.CALCITE, Blocks.STONE};
    private static final Set<Block> TRIAL_CHAMBER = Set.of(
        Blocks.TUFF_BRICKS, Blocks.CHISELED_TUFF, Blocks.CHISELED_TUFF_BRICKS, Blocks.POLISHED_TUFF,
        Blocks.TUFF_BRICK_SLAB, Blocks.TUFF_BRICK_STAIRS, Blocks.TUFF_BRICK_WALL, Blocks.TRIAL_SPAWNER, Blocks.VAULT);

    private final Map<Long, BlockPos> flagged = new ConcurrentHashMap<>();
    private final Map<Long, java.util.List<BlockPos>> highlights = new ConcurrentHashMap<>();
    private final Set<Integer> seenEntities = ConcurrentHashMap.newKeySet();
    private final ConcurrentLinkedQueue<String> alerts = new ConcurrentLinkedQueue<>();
    private static final int ALERT_TICKS = 100, ALERT_LINES = 3;
    private int alertTick;
    // Background scan pool so heavy chunk analysis never blocks the render thread.
    private final Set<Long> scanned = ConcurrentHashMap.newKeySet();
    private java.util.concurrent.ExecutorService scanner;
    private static final int MAX_PENDING = 512;
    private record Queued(WorldChunk chunk, long arrived) {}
    private final java.util.ArrayDeque<Queued> pending = new java.util.ArrayDeque<>();

    /** Fast preset = packet-driven methods only; the block scans are the expensive part. */
    private boolean useMethod(Setting<Boolean> tickbox, boolean cheap) {
        return switch (methodPreset.get()) {
            case All, Thorough -> true;
            case Fast -> cheap;
            case Custom -> tickbox.get();
        };
    }

    public ChunkFinder() {
        super(shama.addon.ShamaAddon.HUNT, "chunk-finder++", "Finds chunks somebody has been at: bases, stashes, overgrown farms and ground that was lived on. Every detection method is its own switch, with a chunk scanner and the sus finders alongside.");
    }

    private final java.util.Map<Long,Integer> loaded = new java.util.concurrent.ConcurrentHashMap<>();

    // ------------------------------------------------------------------ chunk scanner

    private final SettingGroup sgCs = settings.createGroup("Chunk scanner");
    private final Setting<Boolean> mainFinder = sgCs.add(new BoolSetting.Builder().name("main-finder").description("Run the detection methods in the groups above. Untick it to run only the chunk scanner and the groups below.").defaultValue(true).onChanged(v -> flagged.clear()).build());
    private final Setting<Boolean> chunkScanner = sgCs.add(new BoolSetting.Builder().name("chunk-scanner").description("Also run the chunk scanner: it marks chunks with signs of player activity, like patched-up shafts and stacked blocks that generation would not leave. With the advanced scanner and the world seed, it rebuilds what each chunk should look like and marks what differs. Runs alongside the methods above.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.scannerEngine.onEnable(); else this.scannerEngine.onDisable(); } }).build());
    private final Setting<Boolean> csAdvancedScanner = sgCs.add(new BoolSetting.Builder().name("scanner-advanced-scanner").description("Rebuild each chunk's natural terrain, ores and decorations from the world seed and mark blocks that differ. Needs the seed.").defaultValue(false).visible(chunkScanner::get).build());
    private final Setting<String> csSeed = sgCs.add(new StringSetting.Builder().name("scanner-seed").description("World seed for the advanced scanner.").defaultValue("").visible(() -> chunkScanner.get() && csAdvancedScanner.get()).build());
    private final Setting<Integer> csStackHeight = sgCs.add(new IntSetting.Builder().name("scanner-stack-height").description("How tall a stack of out-of-place blocks has to be before it counts.").defaultValue(2).range(2, 5).sliderRange(2, 5).visible(() -> chunkScanner.get() && !csAdvancedScanner.get()).build());
    private final Setting<Integer> csSpreadRadius = sgCs.add(new IntSetting.Builder().name("scanner-spread-radius").description("How many chunks around a find also get marked.").defaultValue(1).range(0, 16).sliderRange(0, 16).visible(chunkScanner::get).build());
    private final Setting<SettingColor> csChunkColor = sgCs.add(new ColorSetting.Builder().name("scanner-chunk-color").description("Colour of marked chunks.").defaultValue(new SettingColor(255, 255, 255, 96)).visible(chunkScanner::get).build());
    private final Setting<Boolean> csTracers = sgCs.add(new BoolSetting.Builder().name("scanner-tracers").description("Draw lines to marked areas.").defaultValue(true).visible(chunkScanner::get).build());
    private final Setting<Boolean> csSound = sgCs.add(new BoolSetting.Builder().name("scanner-sound").description("Play a sound with the popup when a chunk is marked.").defaultValue(true).visible(chunkScanner::get).build());

    private final ChunkScanner scannerEngine = new ChunkScanner();
    private final shama.addon.util.Bridge.Inbox scannerInbox = new shama.addon.util.Bridge.Inbox();

    @EventHandler
    private void onScannerPacket(meteordevelopment.meteorclient.events.packets.PacketEvent.Receive event) {
        if (chunkScanner.get()) scannerInbox.offer(event.packet);
    }

    @EventHandler
    private void onScannerBlockUpdate(BlockUpdateEvent event) {
        if (chunkScanner.get()) scannerEngine.onBlockUpdate(event);
    }

    @EventHandler
    private void onScannerTick(TickEvent.Pre event) {
        scannerInbox.drain(packet -> {
            if (chunkScanner.get()) scannerEngine.onPacketApplied(packet);
        });
        if (chunkScanner.get()) scannerEngine.onTick();
    }

    @EventHandler
    private void onScannerRender(Render3DEvent event) {
        if (chunkScanner.get()) scannerEngine.onRender3D(event);
    }

    /** Overgrown chunks, the sus finder and better sus chunk, with their own settings and drawing. */
    private final SusChunks sus = new SusChunks(this);
    /** Signs that somebody was at a chunk before you. */
    private final PastActivity past = new PastActivity(this);

    @Override
    public void onActivate() {
        sus.start(); past.start();
        if (chunkScanner.get()) scannerEngine.onEnable();
        scannerInbox.clear();
        flagged.clear(); seenEntities.clear(); alerts.clear(); highlights.clear(); scanned.clear();
        scanner = java.util.concurrent.Executors.newFixedThreadPool(2, r -> { Thread t = new Thread(r, "shama-chunkfinder"); t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY); return t; });
    }

    @Override
    public void onDeactivate() {
        sus.stop(); past.stop();
        if (chunkScanner.get()) scannerEngine.onDisable();
        scannerInbox.clear();
        flats.clear();
        announced.clear();
        if (scanner != null) { scanner.shutdownNow(); scanner = null; }
        synchronized (pending) { pending.clear(); }
        flagged.clear(); seenEntities.clear(); alerts.clear(); highlights.clear(); scanned.clear();
    }

    @EventHandler
    private void onChunkData(ChunkDataEvent event) {
        if (!mainFinder.get()) return;
        if (!(event.chunk() instanceof WorldChunk chunk)) return;
        long key = zoneKey(chunk.getPos().x, chunk.getPos().z);
        if (!scanned.add(key)) return;                 // each chunk analyzed once, never re-scanned
        // Queue it rather than submitting immediately. Flying fast or RTPing delivers hundreds of
        // chunks at once; dumping them all on the pool at once starves the CPU and the whole game
        // hitches even though the work is off-thread.
        synchronized (pending) {
            if (pending.size() >= MAX_PENDING) pending.pollFirst();   // drop the oldest, keep up with movement
            pending.addLast(new Queued(chunk, System.currentTimeMillis()));
        }
    }

    /** Feed a few queued chunks to the scan pool each tick so load spikes are spread out. */
    @EventHandler
    private void onScanPump(TickEvent.Post event) {
        if (!mainFinder.get()) return;
        java.util.concurrent.ExecutorService s = scanner;
        if (s == null || s.isShutdown()) return;
        int budget = scanRate.get();
        while (budget-- > 0) {
            WorldChunk c;
            synchronized (pending) {
                Queued head = pending.peekFirst();
                if (head == null) break;
                // the queue is oldest-first, so if the head is not ready none behind it are either
                if (System.currentTimeMillis() - head.arrived() < (long) (chunkDelay.get() * 1000)) break;
                c = pending.pollFirst().chunk();
            }
            if (c == null) break;
            s.submit(() -> { try { analyze(c); } catch (Throwable ignored) {} });
        }
    }

    /** Full per-chunk analysis — runs on a background thread. */
    private void analyze(WorldChunk chunk) {
        // level patches of one material with headroom above: a floor somebody laid
        if (flatClusters.get()) {
            int bx2 = chunk.getPos().getStartX(), bz2 = chunk.getPos().getStartZ();
            BlockPos.Mutable fm = new BlockPos.Mutable();
            for (int y = chunk.getBottomY() + 1; y <= Math.min(chunk.getTopYInclusive() - 2, 200); y++) {
                java.util.Map<String, Integer> tally = new java.util.HashMap<>();
                for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                    var st = chunk.getBlockState(fm.set(bx2 + x, y, bz2 + z));
                    if (st.isAir()) continue;
                    // it only reads as a floor if there is space to stand on it
                    if (!chunk.getBlockState(fm.set(bx2 + x, y + 1, bz2 + z)).isAir()) continue;
                    tally.merge(shama.addon.util.BlockPaths.of(st.getBlock()), 1, Integer::sum);
                }
                for (var fe : tally.entrySet()) {
                    if (fe.getValue() < flatMin.get()) continue;
                    String fp = fe.getKey();
                    // natural ground makes flat patches all the time; placed material does not
                    if (fp.contains("stone") || fp.contains("dirt") || fp.contains("grass")
                        || fp.contains("sand") || fp.contains("gravel") || fp.contains("deepslate")
                        || fp.contains("netherrack") || fp.contains("water") || fp.contains("ice")) continue;
                    flats.put(((long) (bx2 + 8) << 40) | ((long) (y & 0xFFFF) << 24) | ((bz2 + 8) & 0xFFFFFF),
                              new int[]{bx2, y, bz2});
                    break;
                }
            }
        }

        // blocks that never generate underground
        if (useMethod(mUnnatural, false)) {
            int made = 0;
            int bx = chunk.getPos().getStartX(), bz = chunk.getPos().getStartZ();
            BlockPos.Mutable um = new BlockPos.Mutable();
            int topY = Math.min(unnaturalY.get(), chunk.getTopYInclusive());
            outerUnnatural:
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++)
                for (int y = chunk.getBottomY(); y <= topY; y++) {
                    var st = chunk.getBlockState(um.set(bx + x, y, bz + z));
                    if (st.isAir()) continue;
                    String p = shama.addon.util.BlockPaths.of(st.getBlock());
                    boolean built = p.equals("cobblestone") || p.endsWith("_planks")
                        || p.equals("torch") || p.equals("wall_torch") || p.equals("soul_torch")
                        || p.endsWith("_rail") || p.equals("rail") || p.equals("ladder")
                        || p.equals("crafting_table") || p.equals("furnace") || p.equals("chest")
                        || p.equals("barrel") || p.equals("oak_fence") || p.equals("glass");
                    if (!built) continue;
                    if (++made >= hitsNeeded(storageThreshold)) {
                        flag(new BlockPos(bx + 8, (int) (double) renderY.get(), bz + 8));
                        break outerUnnatural;
                    }
                }
        }

        // powered redstone — a circuit under load means somebody's base is live
        if (useMethod(mRedstone, false)) {
            int powered = 0;
            int bx = chunk.getPos().getStartX(), bz = chunk.getPos().getStartZ();
            BlockPos.Mutable rm = new BlockPos.Mutable();
            outerRedstone:
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++)
                for (int y = chunk.getBottomY(); y <= chunk.getTopYInclusive(); y++) {
                    var st = chunk.getBlockState(rm.set(bx + x, y, bz + z));
                    if (st.isAir()) continue;
                    String p = shama.addon.util.BlockPaths.of(st.getBlock());
                    if (!p.equals("repeater") && !p.equals("comparator")) continue;
                    // the powered flag lives in the state text, which needs no property API
                    if (!st.toString().contains("powered=true")) continue;
                    if (++powered >= hitsNeeded(storageThreshold)) {
                        flag(new BlockPos(bx + 8, (int) (double) renderY.get(), bz + 8));
                        break outerRedstone;
                    }
                }
        }

        if (useMethod(mStorage, true)) {
            int containers = 0;
            for (BlockEntity be : chunk.getBlockEntities().values()) if (be instanceof Inventory) containers++;
            if (containers >= hitsNeeded(storageThreshold)) flag(new BlockPos(chunk.getPos().getStartX() + 8, (int) (double) renderY.get(), chunk.getPos().getStartZ() + 8));
        }
        if (useMethod(mScore, true)) {
            int score = 0;
            for (BlockEntity be : chunk.getBlockEntities().values()) {
                if (be instanceof Inventory) score += 3;               // container weight
                else score += 5;                                       // spawner/other BE weight
            }
            java.util.Map<net.minecraft.util.math.BlockPos, net.minecraft.block.entity.BlockEntity> bes = chunk.getBlockEntities();
            if (!bes.isEmpty()) {
                int cx0s = chunk.getPos().getStartX(), cz0s = chunk.getPos().getStartZ();
                BlockPos.Mutable ms = new BlockPos.Mutable();
                for (int x = 0; x < 16 && score < scaled(minScore, 30); x += 2)
                    for (int z = 0; z < 16 && score < scaled(minScore, 30); z += 2)
                        for (int y = chunk.getBottomY(); y <= chunk.getTopYInclusive(); y += 4) {
                            String pth = shama.addon.util.BlockPaths.of(chunk.getBlockState(ms.set(cx0s + x, y, cz0s + z)).getBlock());
                            if (pth.equals("vine") || pth.startsWith("kelp") || pth.contains("amethyst")) score += 1;
                        }
            }
            if (score >= scaled(minScore, 30)) flag(new BlockPos(chunk.getPos().getStartX() + 8, (int) (double) renderY.get(), chunk.getPos().getStartZ() + 8));
        }
        if (useMethod(mSkylight, true) && mc.world != null) {
            int cx0 = chunk.getPos().getStartX(), cz0 = chunk.getPos().getStartZ();
            int roofed = 0;
            BlockPos.Mutable mm = new BlockPos.Mutable();
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                int surfaceY = chunk.getHeightmap(net.minecraft.world.Heightmap.Type.WORLD_SURFACE).get(x, z);
                if (surfaceY <= 62) continue; // only above sea level
                if (mc.world.getLightLevel(LightType.SKY, mm.set(cx0 + x, surfaceY + 1, cz0 + z)) < 15) roofed++;
            }
            if (roofed >= skylightThreshold.get()) flag(new BlockPos(cx0 + 8, (int) (double) renderY.get(), cz0 + 8));
        }
        // Scan off the render path.
        scan(chunk);
    }

    @EventHandler
    private void onTick(meteordevelopment.meteorclient.events.world.TickEvent.Post event) {
        if (mainFinder.get()) tickLoaded();
        if (mc.world == null || mc.player == null) return;
        if (mainFinder.get() && (useMethod(mEntities, true) || useMethod(mVelocity, true))) {
            for (Entity e : mc.world.getEntities()) {
                if (e == mc.player) continue;
                if (mc.player.distanceTo(e) > entityRange.get()) continue;
                boolean hit = false;
                if (useMethod(mEntities, true) && e.getBlockPos().getY() > 16
                    && (e instanceof VillagerEntity || e instanceof IronGolemEntity || e instanceof FoxEntity || e instanceof CatEntity || e instanceof GuardianEntity))
                    hit = true;
                // velocity method: an entity the server is actively moving (nonzero velocity) = a loaded/active chunk
                if (!hit && useMethod(mVelocity, true) && e.getVelocity().lengthSquared() > 0.02) hit = true;
                if (hit && seenEntities.add(e.getId())) flag(e.getBlockPos());
            }
        }
        if (mc.player != null) {   // prune flagged data outside the chunk range
            int pcx = mc.player.getChunkPos().x, pcz = mc.player.getChunkPos().z, r = chunkRange.get() + 2;
            // Keep found chunks well past the draw range, otherwise walking a few blocks prunes them
            // and they re-appear on the next scan — that's the flicker. Only `scanned` is pruned at the
            // wider margin so chunks genuinely get re-checked once you're far away.
            int keep = r + KEEP_MARGIN;
            flagged.keySet().removeIf(k -> Math.abs(new ChunkPos(k).x - pcx) > keep || Math.abs(new ChunkPos(k).z - pcz) > keep);
            highlights.keySet().removeIf(k -> Math.abs(new ChunkPos(k).x - pcx) > keep || Math.abs(new ChunkPos(k).z - pcz) > keep);
            scanned.removeIf(k -> Math.abs(new ChunkPos(k).x - pcx) > keep || Math.abs(new ChunkPos(k).z - pcz) > keep);
        }
        // a few lines at a time; flying over new ground can turn up dozens at once
        if (++alertTick % ALERT_TICKS == 0 && !alerts.isEmpty()) {
            for (int n = 0; n < ALERT_LINES && !alerts.isEmpty(); n++) shama.addon.util.Chat.info(alerts.poll());
            if (!alerts.isEmpty()) shama.addon.util.Chat.info("[ChunkFinder] and " + alerts.size() + " more, all boxed");
            alerts.clear();
        }
    }

    private void scan(WorldChunk chunk) {
        if (!useMethod(mGeology, false) && !useMethod(mGrowth, false)) return;
        int minY = chunk.getBottomY();
        int maxY = chunk.getTopYInclusive();
        int cx = chunk.getPos().getStartX(), cz = chunk.getPos().getStartZ();
        BlockPos.Mutable m = new BlockPos.Mutable();
        var surface = chunk.getHeightmap(net.minecraft.world.Heightmap.Type.WORLD_SURFACE);

        boolean geo = useMethod(mGeology, false), grow = useMethod(mGrowth, false);
        int trialThresh = geo ? trialChamberSkip.get() : 0;

        int trialCount = 0, normalCount = 0, cobbledCount = 0, rotatedCount = 0, lines = 0;
        boolean growthHit = false;
        BlockPos growthWhere = null;

        // ONE pass: trial-chamber count + deepslate + mineral lines + growth columns, each column
        // capped at the surface heightmap so the all-air region above ground is never touched.
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int colTop = Math.min(maxY, surface.get(x, z) + 1);
                int run = 0; Block runBlock = null;       // mineral line run
                int gRun = 0; Block gBlock = null;         // growth column run
                for (int y = minY; y <= colTop; y++) {
                    BlockState bs = chunk.getBlockState(m.set(cx + x, y, cz + z));
                    Block b = bs.getBlock();

                    if (trialThresh > 0 && TRIAL_CHAMBER.contains(b)) trialCount++;

                    if (geo) {
                        if (b == Blocks.DEEPSLATE) {
                            boolean rotated = bs.contains(Properties.AXIS) && bs.get(Properties.AXIS) != Direction.Axis.Y;
                            if (rotated) { rotatedCount++; if (highlightBlocks.get()) collectHighlight(chunk, cx + x, y, cz + z); }
                            else if (y >= normalDeepslateMinY.get()) { normalCount++; if (highlightBlocks.get()) collectHighlight(chunk, cx + x, y, cz + z); }
                        } else if (b == Blocks.COBBLED_DEEPSLATE) { cobbledCount++; if (highlightBlocks.get()) collectHighlight(chunk, cx + x, y, cz + z); }

                        boolean lineBlock = isLineBlock(b);
                        if (lineBlock && b == runBlock) run++;
                        else {
                            if (runBlock != null && run >= lineLength.get() && isolatedLine(chunk, cx + x, cz + z, y - run, y - 1, runBlock, minY, maxY)) lines++;
                            runBlock = lineBlock ? b : null;
                            run = lineBlock ? 1 : 0;
                        }
                    }
                    if (grow && !growthHit) {
                        boolean g = (b == Blocks.KELP || b == Blocks.KELP_PLANT || b == Blocks.VINE);
                        if (g && b == gBlock) { if (++gRun >= scaled(growthLength, 25)) { growthHit = true; growthWhere = new BlockPos(cx + x, y, cz + z); } }
                        else { gBlock = g ? b : null; gRun = g ? 1 : 0; }
                    }
                }
                // close a line run that reached the column top
                if (geo && runBlock != null && run >= lineLength.get() && isolatedLine(chunk, cx + x, cz + z, colTop - run + 1, colTop, runBlock, minY, maxY)) lines++;
            }
        }

        if (trialThresh > 0 && trialCount >= trialThresh) return; // trial chamber -> skip

        boolean geoHit = geo && (
            (detectNormalDeepslate.get() && normalCount >= hitsNeeded(deepslateThreshold))
            || (detectCobbledDeepslate.get() && cobbledCount >= hitsNeeded(deepslateThreshold))
            || (detectRotatedDeepslate.get() && rotatedCount >= hitsNeeded(deepslateThreshold))
            || lines >= 1);

        if (geoHit) flag(new BlockPos(cx + 8, (int) (double) renderY.get(), cz + 8));
        else if (growthHit) flag(growthWhere);
    }

    private void collectHighlight(WorldChunk chunk, int x, int y, int z) {
        java.util.List<BlockPos> list = highlights.computeIfAbsent(zoneKey(chunk.getPos().x, chunk.getPos().z), k -> new java.util.ArrayList<>());
        if (list.size() < 512) list.add(new BlockPos(x, y, z));
    }

    private boolean isLineBlock(Block b) {
        for (Block lb : LINE_BLOCKS) if (b == lb) return true;
        return false;
    }

    /** A run is a "player line" only if no same block sits within isolationRadius horizontally. */
    private boolean isolatedLine(WorldChunk chunk, int x, int z, int y1, int y2, Block b, int minY, int maxY) {
        if (ignoreExposed.get() && exposed(chunk, x, y1, z) && exposed(chunk, x, y2, z)) return false;
        int r = isolationRadius.get();
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            if (dx == 0 && dz == 0) continue;
            for (int y = Math.max(minY, y1 - 2); y <= Math.min(maxY, y2 + 2); y++) {
                if (chunk.getBlockState(m.set(x + dx, y, z + dz)).getBlock() == b) return false;
            }
        }
        return true;
    }

    private boolean exposed(WorldChunk chunk, int x, int y, int z) {
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (Direction d : Direction.values()) {
            BlockState n = chunk.getBlockState(m.set(x + d.getOffsetX(), y + d.getOffsetY(), z + d.getOffsetZ()));
            if (n.isAir() || !n.getFluidState().isEmpty()) return true;
        }
        return false;
    }


    /** Flag a chunk, merging with any existing flag within 2 chunks. */
    /** Level patches found, keyed so one chunk can hold several at different heights. */
    private final java.util.Map<Long, int[]> flats = new java.util.concurrent.ConcurrentHashMap<>();

    /** A chunk with signs of an earlier visitor. Flagged and drawn like every other find here. */
    public void flagPast(long chunk, String why) {
        ChunkPos cp = new ChunkPos(chunk);
        flag(new BlockPos(cp.getStartX() + 8, (int) (double) renderY.get(), cp.getStartZ() + 8), why);
    }

    private void flag(BlockPos pos) { flag(pos, null); }

    private void flag(BlockPos pos, String why) {
        // your own mining and building trips the same signals, so skip anything right next to you
        if (mc.player != null && ignoreNearMe.get() > 0) {
            int d = ignoreNearMe.get();
            int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4;
            if (Math.abs((pos.getX() >> 4) - pcx) <= d && Math.abs((pos.getZ() >> 4) - pcz) <= d) return;
        }
        // Don't wipe everything at the cap (that made every highlight vanish at once) — drop only the
        // scan cache, which rebuilds harmlessly.
        if (scanned.size() > 20000) scanned.clear();
        if (announced.size() > 50000) announced.clear();   // hard ceiling so it can't grow forever
        ChunkPos cp = new ChunkPos(pos);
        long key = cp.toLong();
        if (flagged.containsKey(key)) return;
        for (Long existing : flagged.keySet()) {
            ChunkPos e = new ChunkPos(existing);
            if (Math.abs(e.x - cp.x) <= 2 && Math.abs(e.z - cp.z) <= 2) return;
        }
        flagged.put(key, pos.toImmutable());
        // `flagged` gets pruned as you move away, so on its own it would re-announce a chunk every
        // time you wander back. `announced` is never pruned, so each chunk is only ever reported once.
        if (chatAlert.get() && announced.add(key))
            alerts.add(String.format("[ChunkFinder] suspicious chunk at X:%d Z:%d%s", cp.x * 16 + 8, cp.z * 16 + 8, why == null ? "" : ", " + why));
    }

    @EventHandler
    private void onRenderFlats(Render3DEvent event) {
        if (!mainFinder.get()) return;
        if (!flatClusters.get() || flats.isEmpty() || mc.player == null) return;
        SettingColor fc = flatColor.get();
        Color fill = new Color(fc.r, fc.g, fc.b, fc.a);
        Color line = new Color(fc.r, fc.g, fc.b, Math.min(255, fc.a + 130));
        int px = mc.player.getBlockX(), pz = mc.player.getBlockZ();
        int reach = (chunkRange.get() + 2) * 16;
        for (int[] fv : flats.values()) {
            if (Math.abs(fv[0] - px) > reach || Math.abs(fv[2] - pz) > reach) continue;
            event.renderer.box(fv[0], fv[1], fv[2], fv[0] + 16, fv[1] + 1, fv[2] + 16, fill, line, ShapeMode.Both, 0);
        }
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.player == null || flagged.isEmpty()) return;
        double y = renderY.get();
        Color fill = sideColor.get(), line = lineColor.get();
        for (Long key : flagged.keySet()) {
            ChunkPos cp = new ChunkPos(key);
            double x0 = cp.x * 16, z0 = cp.z * 16;
            if (Math.abs(cp.x - mc.player.getChunkPos().x) > chunkRange.get() || Math.abs(cp.z - mc.player.getChunkPos().z) > chunkRange.get()) continue;
            if (ignoreHoley.get() && mc.world != null && chunkHasHole(cp)) continue;
            if (evidenceWindow.get() && mc.world != null && countEvidence(cp) < minEvidence.get()) continue;
            event.renderer.box(x0, y, z0, x0 + 16, y + 0.3, z0 + 16, fill, line, shapeMode.get(), 0);
            if (tracers.get())
                event.renderer.line(RenderUtils.center.x, RenderUtils.center.y, RenderUtils.center.z, x0 + 8, y + 0.15, z0 + 8, line);

            if (highlightBlocks.get()) {
                java.util.List<BlockPos> hl = highlights.get(key);
                if (hl != null) {
                    Color hc = highlightColor.get();
                    Color hl2 = new Color(hc.r, hc.g, hc.b, 255);
                    for (BlockPos hp : hl)
                        event.renderer.box(hp.getX(), hp.getY(), hp.getZ(), hp.getX() + 1, hp.getY() + 1, hp.getZ() + 1, hc, hl2, shapeMode.get(), 0);
                }
            }
        }
    }

    private void tickLoaded() {
        if (!loadedTicks.get() || mc.world == null || mc.player == null) return;
        ChunkPos c = mc.player.getChunkPos();
        int r = chunkRange.get();
        for (int cx = c.x - r; cx <= c.x + r; cx++) for (int cz = c.z - r; cz <= c.z + r; cz++) {
            if (mc.world.getChunk(cx, cz, net.minecraft.world.chunk.ChunkStatus.FULL, false) instanceof net.minecraft.world.chunk.WorldChunk) {
                long k = ChunkPos.toLong(cx, cz);
                int t = loaded.merge(k, 1, Integer::sum);
                if (t == loadedTicksRequired.get()) { ChunkPos fp = new ChunkPos(k); flag(new BlockPos(fp.getStartX() + 8, 64, fp.getStartZ() + 8)); }
            }
        }
        loaded.keySet().removeIf(k -> Math.abs(new ChunkPos(k).x - c.x) > r || Math.abs(new ChunkPos(k).z - c.z) > r);
    }

    private int countEvidence(ChunkPos cp) {
        // evidence blocks scanned in the underground band -50..16
        int bx = cp.getStartX(), bz = cp.getStartZ(), n = 0;
        net.minecraft.util.math.BlockPos.Mutable m = new net.minecraft.util.math.BlockPos.Mutable();
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = 16; y >= -50; y--) {
            var b = mc.world.getBlockState(m.set(bx + x, y, bz + z)).getBlock();
            // evidence set: vine, kelp, kelp_plant, deepslate
            if (b == net.minecraft.block.Blocks.VINE || b == net.minecraft.block.Blocks.KELP
                || b == net.minecraft.block.Blocks.KELP_PLANT || b == net.minecraft.block.Blocks.DEEPSLATE) n++;
        }
        return n;
    }

    private boolean chunkHasHole(ChunkPos cp) {
        // quick vertical-hole probe: a tall air column (>6) open to the surface near the chunk center
        int x = cp.getStartX() + 8, z = cp.getStartZ() + 8;
        int top = mc.world.getTopY(net.minecraft.world.Heightmap.Type.WORLD_SURFACE, x, z);
        int air = 0;
        net.minecraft.util.math.BlockPos.Mutable m = new net.minecraft.util.math.BlockPos.Mutable();
        for (int y = top; y > top - 24 && y > mc.world.getBottomY(); y--) {
            if (mc.world.getBlockState(m.set(x, y, z)).isAir()) { if (++air > 6) return true; } else air = 0;
        }
        return false;
    }

    @Override
    public String getInfoString() { return flagged.size() + (sus.isActive() ? ", " + sus.info() : ""); }

    /** Chunk scanner: marks chunks with signs of player activity, such as patched mine shafts and stacked blocks that natural generation would not leave, optionally checked against the terrain the world seed should have made. */
    private final class ChunkScanner {
        private static final int PROBE_CHUNKS = 48;
        private static final byte OTHER = 0;
        private static final byte STONE = 1;
        private static final byte BLOB = 2;
        private static final byte AIR = 3;
        private static final byte MISSING = 4;
        private static final int[] SIDE_X = new int[]{1, -1, 0, 0};
        private static final int[] SIDE_Z = new int[]{0, 0, 1, -1};
        private static final int[] CORNER_X = new int[]{1, 1, -1, -1};
        private static final int[] CORNER_Z = new int[]{1, -1, 1, -1};
        private static final int MIN_Y = 0;
        private static final int MAX_Y = 32;
        private static final int CHUNK_COLOR = 1627389951;
        private static final int OLD_CHUNK_COLOR = 1614011733;
        private static final int SEED_SETTLE_TICKS = 20;







        private final ChunkAreas chunkAreas = new ChunkAreas();
        private final ChunkOverlay chunkOverlay = new ChunkOverlay();
        private static final ChunkScanner.Find UNDECIDED = new ChunkScanner.Find(0L, 0, new long[0]);
        private final Long2ObjectOpenHashMap<ChunkScanner.Find> flagged = new Long2ObjectOpenHashMap();
        private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        private final LongOpenHashSet queued = new LongOpenHashSet();
        private final List<ChunkScanner.Find> fresh = new ArrayList<>();
        private final Long2IntOpenHashMap heat = new Long2IntOpenHashMap();
        private int appliedRadius;
        private LongOpenHashSet shown = new LongOpenHashSet();
        private boolean shownDirty = true;
        private int shownRefreshTicks;
        private ClientWorld lastLevel;
        private boolean scanning;
        private AdvancedScanner advanced;
        private boolean appliedAdvanced;
        private String seedText;
        private int seedStill;
        private boolean seedAsked;
        private ChunkScanner.ScanConfig appliedConfig;
        private WeakReference<ClientPlayNetworkHandler> probeServer = new WeakReference<>(null);
        private boolean probing;
        private final LongOpenHashSet probed = new LongOpenHashSet();
        private final WorldChunk[] around = new WorldChunk[9];
        private final int[] groupX = new int[4];
        private final int[] groupZ = new int[4];
        private int groupSize;
        private boolean guessed;
        private Block wall;
        private Block lastBlock;
        private final int[] stackTop = new int[256];
        private final int[] stackShape = new int[256];
        private final int[] stackAreas = new int[256];
        private final boolean[] stackGuessed = new boolean[256];
        private final Block[] stackWall = new Block[256];
        private boolean sawBlob;
        private int scanX;
        private int scanZ;
        private int keepHeight;
        private long[] keptStacks = new long[16];
        private int keptStackCount;
        private int tallest;
        private long bottom;
        private boolean unsure;




            void onEnable() {
            this.startLevel(MinecraftClient.getInstance().world);
        }

            void onDisable() {
            this.startLevel(null);
        }

        private void startLevel(ClientWorld level) {
            this.closeAdvanced();
            this.appliedAdvanced = csAdvancedScanner.get();
            this.flagged.clear();
            this.heat.clear();
            this.appliedRadius = csSpreadRadius.get().intValue();
            this.queue.clear();
            this.queued.clear();
            this.fresh.clear();
            this.shown = new LongOpenHashSet();
            this.shownDirty = true;
            this.shownRefreshTicks = 0;
            this.lastLevel = level;
            this.scanning = level != null && level.getRegistryKey() != World.NETHER && level.getRegistryKey() != World.END;
            if (this.scanning) {
                ClientPlayNetworkHandler connection = MinecraftClient.getInstance().getNetworkHandler();
                if (connection != this.probeServer.get()) {
                    this.probeServer = new WeakReference<>(connection);
                    this.probing = true;
                    this.probed.clear();
                }

                this.appliedConfig = this.currentConfig(level);
                this.queueLoadedChunks(level);
            }
        }

        private ChunkScanner.ScanConfig currentConfig(ClientWorld level) {
            return new ChunkScanner.ScanConfig(Math.max(0, level.getBottomY()), Math.min(32, level.getTopYInclusive()), csStackHeight.get().intValue());
        }

        private void queueLoadedChunks(ClientWorld level) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.player != null) {
                int radius = mc.options.getViewDistance().getValue() + 1;
                ChunkPos center = mc.player.getChunkPos();

                for (int x = center.x - radius; x <= center.x + radius; x++) {
                    for (int z = center.z - radius; z <= center.z + radius; z++) {
                        if (LevelUtil.isLoaded(level, x, z)) {
                            this.enqueue(ChunkPos.toLong(x, z));
                        }
                    }
                }
            }
        }

        private void enqueue(long key) {
            if (this.scanning && !csAdvancedScanner.get() && this.queued.add(key)) {
                this.queue.enqueue(key);
            }
        }
        void onPacketApplied(net.minecraft.network.packet.Packet<?> incoming) {
            if (this.advanced != null && incoming instanceof ChunkDataS2CPacket arrived) {
                this.advanced.chunkArrived(arrived.getChunkX(), arrived.getChunkZ());
            }

            if (incoming instanceof ChunkDataS2CPacket chunk) {
                this.shownDirty = true;
                this.enqueue(ChunkPos.toLong(chunk.getChunkX(), chunk.getChunkZ()));

                for (int var7 = -1; var7 <= 1; var7++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (var7 != 0 || dz != 0) {
                            this.enqueue(ChunkPos.toLong(chunk.getChunkX() + var7, chunk.getChunkZ() + dz));
                        }
                    }
                }
            }
        }
        void onBlockUpdate(BlockUpdateEvent event) {
            if (this.scanning && event.pos != null) {
                if (this.advanced != null) {
                    this.advanced.blockChanged(event.pos);
                }

                int y = event.pos.getY();
                if (y >= this.appliedConfig.minY() - 1 && y <= this.appliedConfig.maxY() + 1) {
                    if (matters(event.oldState) || matters(event.newState)) {
                        int x = event.pos.getX();
                        int z = event.pos.getZ();

                        for (int cx = x - 2 >> 4; cx <= x + 1 >> 4; cx++) {
                            for (int cz = z - 2 >> 4; cz <= z + 2 >> 4; cz++) {
                                this.enqueue(ChunkPos.toLong(cx, cz));
                            }
                        }
                    }
                }
            }
        }
        void onTick() {
            ClientWorld level = MinecraftClient.getInstance().world;
            if (level != this.lastLevel) {
                this.startLevel(level);
            }

            if (this.scanning) {
                if (csAdvancedScanner.get() != this.appliedAdvanced) {
                    this.startLevel(level);
                }

                ChunkScanner.ScanConfig config = this.currentConfig(level);
                if (!config.equals(this.appliedConfig)) {
                    this.appliedConfig = config;
                    this.queueLoadedChunks(level);
                }

                int radius = csSpreadRadius.get().intValue();
                if (radius != this.appliedRadius) {
                    this.appliedRadius = radius;
                    this.heat.clear();
                    this.shownDirty = true;
                    ObjectIterator<Entry<ChunkScanner.Find>> it = this.flagged.long2ObjectEntrySet().fastIterator();

                    while (it.hasNext()) {
                        Entry<ChunkScanner.Find> entry = (Entry<ChunkScanner.Find>)it.next();
                        this.spread(entry.getLongKey(), (ChunkScanner.Find)entry.getValue(), 1);
                    }
                }

                boolean optimized = Performance.optimizationsEnabled();
                long deadline = optimized
                    ? Performance.PerformanceBudget.acquire(Performance.scanBudgetNanos())
                    : System.nanoTime() + Performance.scanBudgetNanos();
                long started = System.nanoTime();

                try {
                    if (csAdvancedScanner.get() && started < deadline) {
                        this.tickAdvanced(level, deadline);
                    }

                    while (!this.queue.isEmpty() && System.nanoTime() < deadline) {
                        long key = this.queue.dequeueLong();
                        this.queued.remove(key);
                        int cx = ChunkPos.getPackedX(key);
                        int cz = ChunkPos.getPackedZ(key);
                        if (LevelUtil.isLoaded(level, cx, cz)) {
                            ChunkScanner.Find find = this.scan(level, cx, cz, config);
                            if (this.sawBlob) {
                                this.probe(key);
                            }

                            if (find != UNDECIDED) {
                                ChunkScanner.Find was = (ChunkScanner.Find)this.flagged.get(key);
                                if (find == null ? was != null : was == null || !was.sameAs(find)) {
                                    this.refile(key, was, find);
                                    if (was == null) {
                                        this.fresh.add(find);
                                    }
                                }
                            }
                        }
                    }

                    this.announce(this.fresh);
                    this.fresh.clear();
                    if (!optimized || this.shownDirty || ++this.shownRefreshTicks >= 5) {
                        this.shown = this.computeShown(level);
                        this.shownDirty = false;
                        this.shownRefreshTicks = 0;
                    }
                } finally {
                    if (optimized) {
                        Performance.PerformanceBudget.record(started);
                    }
                }
            }
        }

        private void refile(long key, ChunkScanner.Find was, ChunkScanner.Find find) {
            this.shownDirty = true;
            if (was != null) {
                this.spread(key, was, -1);
            }

            if (find == null) {
                this.flagged.remove(key);
            } else {
                this.flagged.put(key, find);
                this.spread(key, find, 1);
            }
        }

        private void spread(long key, ChunkScanner.Find find, int sign) {
            int amount = sign * find.stacks().length;
            int r = this.appliedRadius;
            int cx = ChunkPos.getPackedX(key);
            int cz = ChunkPos.getPackedZ(key);

            for (int x = cx - r; x <= cx + r; x++) {
                for (int z = cz - r; z <= cz + r; z++) {
                    long area = ChunkPos.toLong(x, z);
                    if (this.heat.addTo(area, amount) + amount == 0) {
                        this.heat.remove(area);
                    }
                }
            }
        }

        private LongOpenHashSet computeShown(ClientWorld level) {
            Long2IntOpenHashMap candidates = new Long2IntOpenHashMap();
            ObjectIterator var3 = Long2IntMaps.fastIterable(this.heat).iterator();

            while (var3.hasNext()) {
                it.unimi.dsi.fastutil.longs.Long2IntMap.Entry entry = (it.unimi.dsi.fastutil.longs.Long2IntMap.Entry)var3.next();
                long key = entry.getLongKey();
                if (LevelUtil.isLoaded(level, ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key))) {
                    candidates.put(key, entry.getIntValue());
                }
            }

            return this.appliedRadius == 0 ? new LongOpenHashSet(candidates.keySet()) : hottestPerPatch(candidates);
        }

        private static LongOpenHashSet hottestPerPatch(Long2IntOpenHashMap candidates) {
            LongOpenHashSet kept = new LongOpenHashSet();
            LongOpenHashSet seen = new LongOpenHashSet();
            LongArrayList patch = new LongArrayList();
            LongArrayFIFOQueue open = new LongArrayFIFOQueue();
            LongIterator var5 = candidates.keySet().iterator();

            while (var5.hasNext()) {
                long start = (Long)var5.next();
                if (seen.add(start)) {
                    patch.clear();
                    open.enqueue(start);
                    int max = 0;

                    while (!open.isEmpty()) {
                        long key = open.dequeueLong();
                        patch.add(key);
                        max = Math.max(max, candidates.get(key));
                        int cx = ChunkPos.getPackedX(key);
                        int cz = ChunkPos.getPackedZ(key);

                        for (int side = 0; side < 4; side++) {
                            long next = ChunkPos.toLong(cx + SIDE_X[side], cz + SIDE_Z[side]);
                            if (candidates.containsKey(next) && seen.add(next)) {
                                open.enqueue(next);
                            }
                        }
                    }

                    for (int i = 0; i < patch.size(); i++) {
                        if (candidates.get(patch.getLong(i)) == max) {
                            kept.add(patch.getLong(i));
                        }
                    }
                }
            }

            return kept;
        }

        private ChunkScanner.Find scan(ClientWorld level, int chunkX, int chunkZ, ChunkScanner.ScanConfig config) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    this.around[(dx + 1) * 3 + dz + 1] = level.getChunkManager().getWorldChunk(chunkX + dx, chunkZ + dz);
                }
            }

            this.sawBlob = false;
            this.scanX = chunkX << 4;
            this.scanZ = chunkZ << 4;
            this.keepHeight = config.stackHeight();
            this.keptStackCount = 0;
            this.tallest = 0;
            this.bottom = 0L;
            this.unsure = false;

            ChunkScanner.Find var26;
            try {
                WorldChunk chunk = this.around[4];
                ChunkSection[] sections = chunk.getSectionArray();
                int minSectionY = chunk.getBottomSectionCoord();
                Arrays.fill(this.stackTop, Integer.MIN_VALUE);
                boolean blank = true;

                for (int i = 0; i < sections.length; i++) {
                    ChunkSection section = sections[i];
                    if (section != null && !section.isEmpty()) {
                        int baseY = minSectionY + i << 4;
                        if (baseY + 15 >= config.minY() && baseY <= config.maxY()) {
                            int fromY = Math.max(config.minY() - baseY, 0);
                            int toY = Math.min(config.maxY() - baseY, 15);
                            if (blank) {
                                blank = !hasBlocks(section, fromY, toY);
                            }

                            if (section.hasAny(state -> state.isOf(Blocks.STONE)) && section.hasAny(state -> isBlob(state.getBlock()))) {
                                for (int y = fromY; y <= toY; y++) {
                                    for (int z = 0; z < 16; z++) {
                                        boolean afterStone = false;

                                        for (int x = 0; x < 16; x++) {
                                            Block block = section.getBlockState(x, y, z).getBlock();
                                            boolean stone = block == Blocks.STONE;
                                            if (stone) {
                                                if (!afterStone && this.isArea(x, baseY + y, z)) {
                                                    this.stack(x, baseY + y, z);
                                                }
                                            } else if (this.probing && isBlob(block)) {
                                                this.sawBlob = true;
                                                if (this.enclosed(x, baseY + y, z)) {
                                                    this.probing = false;
                                                    this.probed.clear();
                                                }
                                            }

                                            afterStone = stone;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                for (int ix = 0; ix < 256; ix++) {
                    this.keep(ix);
                }

                if (this.tallest < config.stackHeight()) {
                    return !this.unsure && !blank ? null : UNDECIDED;
                }

                var26 = new ChunkScanner.Find(this.bottom, this.tallest, Arrays.copyOf(this.keptStacks, this.keptStackCount));
            } finally {
                Arrays.fill(this.around, null);
            }

            return var26;
        }

        private void stack(int x, int y, int z) {
            int i = z << 4 | x;
            int shape = this.shape(x, z);
            boolean onTop = this.stackTop[i] == y - 1 && this.stackShape[i] == shape && this.stackWall[i] == this.wall;
            if (!onTop) {
                this.keep(i);
            }

            this.stackTop[i] = y;
            this.stackShape[i] = shape;
            this.stackWall[i] = this.wall;
            this.stackAreas[i] = onTop ? this.stackAreas[i] + 1 : 1;
            this.stackGuessed[i] = this.guessed || onTop && this.stackGuessed[i];
        }

        private void keep(int i) {
            int height = this.stackAreas[i];
            int top = this.stackTop[i];
            if (top != Integer.MIN_VALUE && height >= this.keepHeight) {
                int shape = this.stackShape[i];
                if (this.goesOn(i & 15, top + 1, i >> 4, shape) && this.goesOn(i & 15, top - height, i >> 4, shape)) {
                    if (this.stackGuessed[i]) {
                        this.unsure = true;
                    } else {
                        int x = this.scanX + (i & 15);
                        int z = this.scanZ + (i >> 4);
                        long lowest = BlockPos.asLong(x, top - height + 1, z);
                        if (height > this.tallest || height == this.tallest && before(lowest, this.bottom)) {
                            this.tallest = height;
                            this.bottom = lowest;
                        }

                        if (this.keptStackCount == this.keptStacks.length) {
                            this.keptStacks = Arrays.copyOf(this.keptStacks, this.keptStacks.length * 2);
                        }

                        this.keptStacks[this.keptStackCount++] = lowest;
                    }
                }
            }
        }

        private boolean goesOn(int x0, int y, int z0, int shape) {
            for (int bit = 0; bit < 6; bit++) {
                if ((shape >> bit & 1) != 0) {
                    this.kind(x0 + bit / 3, y, z0 + bit % 3 - 1);
                    if (!carriesStone(this.lastBlock)) {
                        return false;
                    }
                }
            }

            return true;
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

        private int shape(int x0, int z0) {
            int shape = 0;

            for (int i = 0; i < this.groupSize; i++) {
                shape |= 1 << (this.groupX[i] - x0) * 3 + this.groupZ[i] - z0 + 1;
            }

            return shape;
        }

        private boolean isArea(int x0, int y, int z0) {
            this.guessed = false;
            this.wall = null;
            if (this.seen(x0 - 1, y, z0) == 2 && this.sameWall() && this.seen(x0, y, z0 - 1) == 2 && this.sameWall()) {
                this.groupX[0] = x0;
                this.groupZ[0] = z0;
                int size = 1;
                int maxX = x0;
                int minZ = z0;
                int maxZ = z0;

                for (int i = 0; i < size; i++) {
                    for (int side = 0; side < 4; side++) {
                        int x = this.groupX[i] + SIDE_X[side];
                        int z = this.groupZ[i] + SIDE_Z[side];
                        if (!this.inGroup(x, z, size)) {
                            byte kind = this.seen(x, y, z);
                            if (kind == 2) {
                                if (!this.sameWall()) {
                                    return false;
                                }
                            } else {
                                if (kind != 1) {
                                    return false;
                                }

                                if (x < x0 || x == x0 && z < z0) {
                                    return false;
                                }

                                maxX = Math.max(maxX, x);
                                minZ = Math.min(minZ, z);
                                maxZ = Math.max(maxZ, z);
                                if (maxX - x0 > 1 || maxZ - minZ > 1) {
                                    return false;
                                }

                                this.groupX[size] = x;
                                this.groupZ[size] = z;
                                size++;
                            }
                        }
                    }
                }

                for (int i = 0; i < size; i++) {
                    for (int corner = 0; corner < 4; corner++) {
                        int x = this.groupX[i] + CORNER_X[corner];
                        int z = this.groupZ[i] + CORNER_Z[corner];
                        if (!this.inGroup(x, z, size) && (this.seen(x, y, z) != 2 || !this.sameWall())) {
                            return false;
                        }
                    }
                }

                for (int i = 0; i < size; i++) {
                    if (this.kind(this.groupX[i], y + 1, this.groupZ[i]) == 3 || this.kind(this.groupX[i], y - 1, this.groupZ[i]) == 3) {
                        return false;
                    }
                }

                this.groupSize = size;
                return true;
            } else {
                return false;
            }
        }

        private boolean inGroup(int x, int z, int size) {
            for (int i = 0; i < size; i++) {
                if (this.groupX[i] == x && this.groupZ[i] == z) {
                    return true;
                }
            }

            return false;
        }

        private byte seen(int x, int y, int z) {
            byte kind = this.kind(x, y, z);
            if (kind != 4) {
                return kind;
            } else {
                this.guessed = true;
                return 2;
            }
        }

        private boolean sameWall() {
            if (this.lastBlock == null) {
                return true;
            } else {
                if (this.wall == null) {
                    this.wall = this.lastBlock;
                }

                return this.lastBlock == this.wall;
            }
        }

        private byte kind(int x, int y, int z) {
            WorldChunk chunk = this.around[((x >> 4) + 1) * 3 + (z >> 4) + 1];
            this.lastBlock = null;
            if (chunk == null) {
                return 4;
            } else {
                int index = chunk.getSectionIndex(y);
                if (index >= 0 && index < chunk.countVerticalSections()) {
                    BlockState state = chunk.getSection(index).getBlockState(x & 15, y & 15, z & 15);
                    this.lastBlock = state.getBlock();
                    return kindOf(state);
                } else {
                    return 0;
                }
            }
        }

        private boolean enclosed(int x, int y, int z) {
            return this.full(x + 1, y, z)
                && this.full(x - 1, y, z)
                && this.full(x, y, z + 1)
                && this.full(x, y, z - 1)
                && this.full(x, y + 1, z)
                && this.full(x, y - 1, z);
        }

        private boolean full(int x, int y, int z) {
            WorldChunk chunk = this.around[((x >> 4) + 1) * 3 + (z >> 4) + 1];
            if (chunk == null) {
                return false;
            } else {
                int index = chunk.getSectionIndex(y);
                return index >= 0 && index < chunk.countVerticalSections() && chunk.getSection(index).getBlockState(x & 15, y & 15, z & 15).isOpaqueFullCube();
            }
        }

        private static boolean hasBlocks(ChunkSection section, int fromY, int toY) {
            if (!section.hasAny(state -> !state.isAir())) {
                return false;
            } else {
                for (int y = fromY; y <= toY; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            if (!section.getBlockState(x, y, z).isAir()) {
                                return true;
                            }
                        }
                    }
                }

                return false;
            }
        }

        private static byte kindOf(BlockState state) {
            Block block = state.getBlock();
            if (block == Blocks.STONE) {
                return 1;
            } else if (isBlob(block)) {
                return 2;
            } else {
                return (byte)(state.isAir() ? 3 : 0);
            }
        }

        private static boolean isBlob(Block block) {
            return block == Blocks.DIORITE || block == Blocks.ANDESITE || block == Blocks.GRANITE || block == Blocks.GRAVEL;
        }

        private static boolean carriesStone(Block block) {
            return block == Blocks.STONE || block == Blocks.DEEPSLATE;
        }

        private static boolean matters(BlockState state) {
            return state != null && (kindOf(state) != 0 || carriesStone(state.getBlock()));
        }

        private void probe(long key) {
            if (this.probing && this.probed.add(key) && this.probed.size() >= 48) {
                this.probing = false;
                this.probed.clear();
                ModuleChat.send(ChunkFinder.this, ModuleChat.body().text("This server ").warn("hides").text(" ores with anti-xray, so patched shafts can't be seen"));
            }
        }

        private void announce(List<ChunkScanner.Find> finds) {
            if (ChunkFinder.this.chatFeedback) {
                if (!finds.isEmpty()) {
                    ItemStack icon = new ItemStack(csAdvancedScanner.get() ? Items.DIORITE : Items.SPYGLASS);
                    ChallengeToast.addOrUpdate(icon, ChunkFinder.this.name, Text.literal("Suspect Chunk Scanned"), csSound.get());
                }
            }
        }

        private void tickAdvanced(ClientWorld level, long deadline) {
            String text = csSeed.get();
            if (!text.equals(this.seedText)) {
                this.seedStill = this.seedText == null ? 20 : 0;
                this.seedText = text;
            } else if (this.seedStill < 20) {
                this.seedStill++;
            }

            if (this.seedStill >= 20) {
                OptionalLong wanted = GeneratorOptions.parseSeed(text);
                if (wanted.isEmpty()) {
                    if (this.advanced != null) {
                        this.startLevel(level);
                    }

                    if (!this.seedAsked) {
                        this.seedAsked = true;
                        ModuleChat.send(ChunkFinder.this, ModuleChat.body().text("Advanced Scanner needs the world seed: ").warn("set Seed"));
                    }

                    return;
                }

                this.seedAsked = false;
                if (this.advanced == null || this.advanced.seed() != wanted.getAsLong()) {
                    if (this.advanced != null) {
                        this.startLevel(level);
                    }

                    this.advanced = AdvancedScanner.start(wanted.getAsLong());
                }
            }

            if (this.advanced != null) {
                for (AdvancedScanner.ChunkResult result : this.advanced.tick(level, deadline)) {
                    ChunkScanner.Find find = result.flagged() ? new ChunkScanner.Find(result.anchors()[0], result.blocks(), result.anchors()) : null;
                    ChunkScanner.Find was = (ChunkScanner.Find)this.flagged.get(result.chunk());
                    if (find == null ? was != null : was == null || !was.sameAs(find)) {
                        this.refile(result.chunk(), was, find);
                        if (was == null && find != null) {
                            this.fresh.add(find);
                        }
                    }
                }

                for (String notice : this.advanced.drainNotices()) {
                    ModuleChat.send(ChunkFinder.this, notice);
                }
            }
        }

        private void closeAdvanced() {
            if (this.advanced != null) {
                this.advanced.close();
            }

            this.advanced = null;
        }
        void onRender3D(meteordevelopment.meteorclient.events.render.Render3DEvent event) {
            if (MinecraftClient.getInstance().world != null) {
                this.chunkOverlay.draw(this.shown, csChunkColor.get().getPacked(), event.tickDelta);
                if (csTracers.get()) {
                    this.chunkAreas.drawTracers(event.renderer, this.shown, 63.0, ColorHelper.fullAlpha(csChunkColor.get().getPacked()));
                }
            }
        }
        private record Find(long pos, int height, long[] stacks) {
            boolean sameAs(ChunkScanner.Find other) {
                return this.pos == other.pos && this.height == other.height && Arrays.equals(this.stacks, other.stacks);
            }
        }
        private record ScanConfig(int minY, int maxY, int stackHeight) {
        }
    }
}
