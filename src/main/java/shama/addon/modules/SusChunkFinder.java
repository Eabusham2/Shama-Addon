package shama.addon.modules;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.BlockUpdateEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import shama.addon.detect.HiddenPlayers.ChunkAreas;
import shama.addon.util.Glyphs.ChunkOverlay;
import shama.addon.util.Geodes.GeodeGlowScan;
import shama.addon.util.Geodes.HiddenAmethyst;
import shama.addon.util.Geodes.LevelUtil;
import shama.addon.util.Geodes.ServerBlockLight;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import it.unimi.dsi.fastutil.longs.Long2IntMap.Entry;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongConsumer;
import net.minecraft.block.BeehiveBlock;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.BuddingAmethystBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.network.packet.s2c.play.LightUpdateS2CPacket;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.ColorHelper;
import net.minecraft.util.math.BlockPos.Mutable;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.light.LightingProvider;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.block.CropBlock;
import net.minecraft.block.FluidBlock;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.PropaguleBlock;
import net.minecraft.block.SnowBlock;
import net.minecraft.fluid.Fluids;
import net.minecraft.network.packet.s2c.play.GameJoinS2CPacket;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.Heightmap.Type;
import net.minecraft.world.biome.Biome.Precipitation;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.light.ChunkLightProvider;

/**
 * Sus Chunk Finder++ — flags chunks that look player-built by counting tell-tale
 * growables/blocks a base tends to stockpile, then boxes the top of the chunk (like
 * Krypton's sus chunk finder). Each chunk is scanned once as it loads; the flag is
 * re-evaluated live against your toggles + sensitivity, so tweaking them updates the
 * map without a rescan.
 *
 * A chunk is flagged when ANY enabled category has at least `sensitivity` blocks in it.
 */
public class SusChunkFinder extends Module {
    public enum TypePreset { All, Growables, Containers, Custom }

    private final SettingGroup sgTypes = settings.createGroup("Types");
    private final Setting<Double> chunkDelay = sgTypes.add(new DoubleSetting.Builder()
        .name("chunk-delay")
        .description("Hold each newly arrived chunk this long before scanning it. Flying somewhere new delivers chunks faster than they can be checked, and the queue starts dropping the oldest ones before they are ever looked at. A short delay lets the backlog clear first, so nothing is thrown away unscanned. 0 scans as fast as it can.")
        .defaultValue(0.0).min(0).max(10).sliderRange(0, 3).decimalPlaces(1).build());

    private final Setting<Integer> zoneSize = sgTypes.add(new IntSetting.Builder()
        .name("scan-zone-size")
        .description("Group chunks into zones this many across before deciding anything. 1 keeps every chunk separate, which is the most precise. Higher merges neighbours into one find, so a base spread over several chunks reports once instead of lighting up a whole grid. 6 is the widest, which covers a large base without swallowing unrelated ground.")
        .defaultValue(1).min(1).max(6).sliderRange(1, 6).build());

    /** Collapse a chunk coord onto its zone, so neighbouring chunks count as one place. */
    private long zoneKey(int cx, int cz) {
        int n = Math.max(1, zoneSize.get());
        return ChunkPos.toLong(Math.floorDiv(cx, n) * n, Math.floorDiv(cz, n) * n);
    }

    private final Setting<Boolean> customThresholds = sgTypes.add(new BoolSetting.Builder()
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
        return Math.max(1, (int) Math.round(base * (sensitivity.get() / 6.0)));
    }

    private int hitsNeeded(Setting<Integer> setting) {
        return customThresholds.get() ? setting.get() : sensitivity.get();
    }

    private final Setting<TypePreset> preset = sgTypes.add(new EnumSetting.Builder<TypePreset>()
        .name("types-preset")
        .description("Quick way to pick what counts as suspicious. All = every type below. Growables = only plants that overgrow when a chunk stays loaded. Containers = storage and player-placed blocks. Custom = use the individual tickboxes.")
        .defaultValue(TypePreset.Custom)
        .build());
    private final SettingGroup sgAmethyst = settings.createGroup("Amethyst");
    private final SettingGroup sgTrace = settings.createGroup("Player Traces");
    private final Setting<Boolean> playerWasHere = sgTrace.add(new BoolSetting.Builder()
        .name("active-chunk")
        .description("Flag chunks somebody else is holding open. A chunk read from disk takes real time to hand over; one already in memory for a player comes back almost instantly, so a run of instant arrivals means someone is keeping it live. Available on its own as active-chunk-detector++, which also compares each chunk against how you left it and gives you far more detail. Your own pearls and teleports, and ground you only just left, are put down to you.")
        .defaultValue(false).build());
    private final Setting<Integer> traceInstantMs = sgTrace.add(new IntSetting.Builder()
        .name("instant-threshold")
        .description("A chunk arriving within this many milliseconds of the one before counts as instant.")
        .defaultValue(3).min(1).max(50).sliderRange(1, 20).visible(playerWasHere::get).build());
    private final Setting<Integer> traceRun = sgTrace.add(new IntSetting.Builder()
        .name("instant-run")
        .description("How many instant arrivals in a row before the chunk is flagged.")
        .defaultValue(20).min(4).max(200).sliderRange(8, 60).visible(playerWasHere::get).build());
    private final Setting<SettingColor> traceColor = sgTrace.add(new ColorSetting.Builder()
        .name("trace-color").description("Colour used for chunks flagged this way.")
        .defaultValue(new SettingColor(90, 0, 160, 90)).visible(playerWasHere::get).build());

    private final java.util.Set<Long> traceChunks = ConcurrentHashMap.newKeySet();
    private long prevChunkAt;
    private int traceStreak;

    private final SettingGroup sgIndirect = settings.createGroup("Indirect (packet-based)");
    private final SettingGroup sgRender = settings.createGroup("Render");
    // Category order must match the counts[] indices below.
    // types that occur naturally in the world and thus get the exception tolerance
    private static final java.util.Set<Integer> EXCEPTIONAL = java.util.Set.of(0, 1, 2, 3, 4, 6, 8, 9, 10, 13, 14, 15, 16, 17);
    // count is dropped for these — a precise file method governs instead (no natural-growth false positives)
    private static final java.util.Set<Integer> COUNT_SUPERSEDED = java.util.Set.of(1, 3);
    private static final String[] NAMES = {"kelp", "vines", "cocoa", "cave vines", "amethyst", "rotated deepslate", "bamboo", "bee nest", "dripstone", "sculk", "sugar cane", "containers", "obsidian", "moss", "azalea", "glow lichen", "spore blossom", "big dripleaf", "glow ink", "egg", "turtle scute", "armadillo scute", "covered holes", "sweet berries", "cactus", "goat horn"};
    private final Setting<Integer> scanRate = sgTypes.add(new IntSetting.Builder()
        .name("scan-rate")
        .description("How many newly loaded chunks to analyse each tick. Lower this if the game stutters while flying or after an RTP; raise it to find things sooner.")
        .defaultValue(4).min(1).max(64).sliderRange(1, 16).build());

    private final Setting<Boolean> kelp = sgTypes.add(new BoolSetting.Builder().name("kelp").description("Flag chunks with lots of kelp — usually an underwater kelp farm.").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> fullKelpOnly = sgTypes.add(new BoolSetting.Builder()
        .name("kelp-at-full-height")
        .description("Flag kelp only when its columns have grown all the way to the ocean surface. Wild ocean kelp sits at random heights; a chunk kept loaded by a nearby base grows it all to max over time. The exception-amount is how many columns are allowed to still be short.")
        .defaultValue(true).visible(kelp::get).build());
    private final Setting<Integer> kelpSurfaceY = sgTypes.add(new IntSetting.Builder()
        .name("kelp-surface-y")
        .description("Y a kelp column's top must reach to count as grown-to-max (ocean surface is 62).")
        .defaultValue(62).min(0).max(120).sliderRange(50, 70).visible(() -> kelp.get() && fullKelpOnly.get()).build());
    private final Setting<Boolean> inhabitedTime = sgIndirect.add(new BoolSetting.Builder()
        .name("long-loaded-chunks")
        .description("Flag chunks players have spent a long time near, from the game's own per-chunk clock. Works in singleplayer and worlds you host; other servers never send this clock, so there it stays quiet.")
        .defaultValue(false).build());
    private final Setting<Integer> inhabitedMinutes = sgIndirect.add(new IntSetting.Builder()
        .name("inhabited-minutes")
        .description("Minimum inhabited minutes to flag a chunk (180 = three hours).")
        .defaultValue(180).min(1).max(1440).sliderRange(10, 360).visible(inhabitedTime::get).build());
    private final Setting<Boolean> scannerScore = sgIndirect.add(new BoolSetting.Builder()
        .name("weighted-scoring")
        .description("Weighted scoring on top of the counts: vine length, amethyst cluster size and full beehives combined into one score.")
        .defaultValue(false).build());
    private final Setting<Integer> scannerThreshold = sgIndirect.add(new IntSetting.Builder()
        .name("weighted-min-score").description("Combined scanner score to flag a chunk.").defaultValue(6).min(1).max(50).sliderRange(1,20).visible(() -> customThresholds.get() && scannerScore.get()).build());
    private final Setting<Integer> growthLength = sgIndirect.add(new IntSetting.Builder()
        .name("min-column-height")
        .description("A vine/cave-vine/bamboo/sugar-cane/kelp column grown at least this tall flags the chunk. Runs alongside the per-type counts.")
        .defaultValue(25).min(2).max(320).sliderRange(6, 100).visible(customThresholds::get).build());
    private final Setting<Integer> extremeLength = sgIndirect.add(new IntSetting.Builder()
        .name("extreme-column-height")
        .description("A column this long is 'extreme' overgrowth — the chunk is drawn in the extreme colour instead.")
        .defaultValue(100).min(10).max(400).sliderRange(30, 200).visible(customThresholds::get).build());
    private final Setting<Boolean> suspicionScore = sgIndirect.add(new BoolSetting.Builder()
        .name("overgrowth-score")
        .description("Also flag on a weighted overgrowth score (vines x0.5 + dripstone x0.75), not just column length or per-type counts.")
        .defaultValue(true).build());
    private final Setting<Boolean> baseLock = sgIndirect.add(new BoolSetting.Builder()
        .name("base-lock")
        .description("A chunk flagged this many times gets locked as a confirmed base and stays highlighted (in the locked colour) even if the growth stops matching.")
        .defaultValue(true).build());
    private final Setting<Integer> lockAfter = sgIndirect.add(new IntSetting.Builder()
        .name("lock-after").description("Times a chunk must be flagged before it locks as a base.")
        .defaultValue(3).min(2).max(20).visible(baseLock::get).build());
    private final Setting<Boolean> packetAmethyst = sgIndirect.add(new BoolSetting.Builder()
        .name("amethyst-from-packets").description("Also catch amethyst from live block-update packets, which reveals it even in chunks you never fully scan.").defaultValue(false).build());
    private final Setting<Integer> packetAmethystThreshold = sgIndirect.add(new IntSetting.Builder()
        .name("amethyst-packet-threshold").description("How many amethyst block-updates in a chunk before it flags.").defaultValue(4).min(1).max(50).sliderRange(1, 20).visible(() -> customThresholds.get() && packetAmethyst.get()).build());

    private final Setting<Integer> exceptionAmount = sgTypes.add(new IntSetting.Builder()
        .name("natural-tolerance")
        .description("Extra tolerance (added on top of sensitivity) for naturally-occurring types (kelp, bamboo, vines, cave growth, amethyst, etc.) so wild growth isn't flagged. Global like sensitivity, applied per-type at flag time: an excepted type won't trip a chunk on its own, but any OTHER type over its threshold still will (e.g. tolerable bamboo + a real kelp farm still flags on kelp).")
        .defaultValue(2).min(0).max(32).sliderRange(0, 16).build());
    private final Setting<Boolean> vines = sgTypes.add(new BoolSetting.Builder().name("vines").description("Flag chunks with long vine growth — often a hidden vine/XP farm.").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> cocoa = sgTypes.add(new BoolSetting.Builder().name("cocoa").description("Flag chunks with many cocoa pods — a cocoa bean farm.").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> caveVines = sgTypes.add(new BoolSetting.Builder().name("cave-vines").description("Flag chunks with lots of glow-berry cave vines — a cave-vine farm.").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> amethyst = sgTypes.add(new BoolSetting.Builder().name("amethyst").description("Flag chunks with lots of amethyst — someone farming a geode.").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());

    private final Setting<Integer> amethystMinClusters = sgAmethyst.add(new IntSetting.Builder()
        .name("amethyst-min-clusters").description("How many amethyst blocks a chunk needs to flag on amethyst (used instead of the global sensitivity for this one type).")
        .defaultValue(8).min(1).max(64).sliderRange(2, 24).visible(() -> customThresholds.get() && amethyst.get()).build());
    private final Setting<Boolean> amethystIncludeBudding = sgAmethyst.add(new BoolSetting.Builder()
        .name("amethyst-include-budding").description("Count budding amethyst (the block that grows the crystals).").defaultValue(true).visible(amethyst::get).build());
    private final Setting<Boolean> amethystIncludeBlock = sgAmethyst.add(new BoolSetting.Builder()
        .name("amethyst-include-block").description("Count plain amethyst blocks too (noisier — geodes are full of them).").defaultValue(false).visible(amethyst::get).build());
    private final Setting<Boolean> amethystFullyGrownOnly = sgAmethyst.add(new BoolSetting.Builder()
        .name("amethyst-grown-only").description("Only count fully-grown clusters, ignoring the small/medium/large buds.").defaultValue(false).visible(amethyst::get).build());
    private final Setting<Boolean> amethystRequireDeep = sgAmethyst.add(new BoolSetting.Builder()
        .name("amethyst-require-deep").description("Only count amethyst below a Y line (surface geodes are natural; deep ones are usually farmed).").defaultValue(false).visible(amethyst::get).build());
    private final Setting<Integer> amethystMinDepth = sgAmethyst.add(new IntSetting.Builder()
        .name("amethyst-max-y").description("Only count amethyst at or below this Y.").defaultValue(0).min(-64).max(120).sliderRange(-64, 60).visible(() -> amethyst.get() && amethystRequireDeep.get()).build());
    private final Setting<Boolean> rotatedDeepslate = sgTypes.add(new BoolSetting.Builder().name("rotated-deepslate").description("Deepslate placed on a horizontal axis — natural deepslate is always vertical, so this means someone placed it.").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> bamboo = sgTypes.add(new BoolSetting.Builder().name("bamboo").description("Flag chunks with tall/dense bamboo — a bamboo farm.").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> beeNest = sgTypes.add(new BoolSetting.Builder().name("bee-nest").description("Flag chunks with several bee nests/hives grouped together — a bee/honey farm.").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> dripstone = sgTypes.add(new BoolSetting.Builder().name("dripstone").description("Pointed dripstone / dripstone blocks — dripstone farms.").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> sculk = sgTypes.add(new BoolSetting.Builder().name("sculk").description("Sculk sensors/catalysts/shriekers — deep-dark harvesting or XP setups.").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> sugarCane = sgTypes.add(new BoolSetting.Builder().name("sugar-cane").description("Flag chunks with lots of sugar cane — a sugar-cane farm.").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> containers = sgTypes.add(new BoolSetting.Builder().name("containers").description("Chests/barrels/shulkers/furnaces packed into a chunk (storage density).").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> obsidian = sgTypes.add(new BoolSetting.Builder().name("obsidian").description("Obsidian (bases/anchors/portals).").defaultValue(false).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> moss = sgTypes.add(new BoolSetting.Builder().name("moss").description("Moss blocks/carpet (lush-cave harvest / bonemeal farms).").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> azalea = sgTypes.add(new BoolSetting.Builder().name("azalea").description("Azalea / flowering azalea (lush caves above ground = base garden).").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> glowLichen = sgTypes.add(new BoolSetting.Builder().name("glow-lichen").description("Flag chunks with lots of glow lichen — harvested lush caves / a base garden.").defaultValue(false).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> sporeBlossom = sgTypes.add(new BoolSetting.Builder().name("spore-blossom").description("Flag chunks with spore blossoms — a decorated lush-cave base above ground.").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> bigDripleaf = sgTypes.add(new BoolSetting.Builder().name("big-dripleaf").description("Flag chunks with big dripleaf plants — a lush-cave farm/base.").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> glowInk = sgTypes.add(new BoolSetting.Builder().name("glow-ink").description("Dropped glow ink sacs piling up (glow squid farm).").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> egg = sgTypes.add(new BoolSetting.Builder().name("egg").description("Dropped eggs of any colour (chicken farm) - uses half the sensitivity (stronger signal).").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> turtleScute = sgTypes.add(new BoolSetting.Builder().name("turtle-scute").description("Dropped turtle scutes (turtle farm).").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> armadilloScute = sgTypes.add(new BoolSetting.Builder().name("armadillo-scute").description("Dropped armadillo scutes (armadillo farm).").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> goatHorn = sgTypes.add(new BoolSetting.Builder().name("goat-horn").description("Dropped goat horns (goat horn farm) - uses half the sensitivity, because a wild goat rarely loses one.").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> cactus = sgTypes.add(new BoolSetting.Builder()
        .name("cactus").description("Cactus grown to full height — like sugar cane, it only stacks up when the chunk stays loaded, so tall cactus means someone is active nearby.").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> sweetBerries = sgTypes.add(new BoolSetting.Builder()
        .name("sweet-berries").description("Flag chunks where sweet-berry bushes have overgrown from long player presence.").defaultValue(true).visible(() -> preset.get() == TypePreset.Custom).build());
    private final Setting<Boolean> indirectDetection = sgIndirect.add(new BoolSetting.Builder()
        .name("score-unseen-chunks").description("Also score chunks from entity-spawn / sound / chunk-load packets, so a chunk can be flagged even when you can't see its blocks. Runs alongside the block counting.").defaultValue(false).build());
    private final Setting<Integer> entityScore = sgIndirect.add(new IntSetting.Builder()
        .name("entity-score").description("Points added per entity-spawn packet.").defaultValue(2).min(1).max(10).visible(indirectDetection::get).build());
    private final Setting<Integer> soundScore = sgIndirect.add(new IntSetting.Builder()
        .name("sound-score").description("Points added per sound packet.").defaultValue(1).min(1).max(10).visible(indirectDetection::get).build());
    private final Setting<Integer> scoreDecayTicks = sgIndirect.add(new IntSetting.Builder()
        .name("score-decay-ticks").description("How often scores drop by 1 (0 = never).").defaultValue(200).min(0).max(1000).visible(indirectDetection::get).build());
    private final Setting<Boolean> indirectOnlyUnseen = sgIndirect.add(new BoolSetting.Builder()
        .name("only-unseen-chunks").description("Only score chunks that aren't loaded on your client. The point of indirect detection is finding activity you can't see, so chunks already rendering around you are skipped.").defaultValue(true).visible(indirectDetection::get).build());
    private final Setting<Boolean> indirectBeam = sgIndirect.add(new BoolSetting.Builder()
        .name("indirect-beam").description("Draw a vertical beam on chunks flagged this way, so you can spot them from a distance.").defaultValue(true).visible(indirectDetection::get).build());
    private final Setting<Boolean> indirectFloor = sgIndirect.add(new BoolSetting.Builder()
        .name("indirect-floor").description("Shade the whole chunk footprint on chunks flagged this way.").defaultValue(false).visible(indirectDetection::get).build());
    private final Setting<SettingColor> indirectBeamColor = sgIndirect.add(new ColorSetting.Builder()
        .name("indirect-beam-color").description("Colour of the beam.").defaultValue(new SettingColor(255, 130, 0, 180)).visible(indirectBeam::get).build());
    private final Setting<SettingColor> indirectFloorColor = sgIndirect.add(new ColorSetting.Builder()
        .name("indirect-floor-color").description("Colour of the chunk shading.").defaultValue(new SettingColor(255, 130, 0, 45)).visible(indirectFloor::get).build());

    private final Setting<Integer> flagScore = sgIndirect.add(new IntSetting.Builder()
        .name("flag-score").description("Score a chunk needs before it's flagged this way.").defaultValue(10).min(1).max(100).visible(() -> customThresholds.get() && indirectDetection.get()).build());

    private final java.util.Set<Long> flaggedNow = ConcurrentHashMap.newKeySet();   // chunks already counted toward the lock
    private final java.util.Map<Long, Integer> indirectScore = new ConcurrentHashMap<>();
    private int decayTick;
    private long lastChunkData;

    private final Setting<Integer> sensitivity = sgTypes.add(new IntSetting.Builder()
        .name("sensitivity")
        .description("How many separate detections a place needs before it gets flagged, out of 20. 1 means a single hit is enough — noisy but misses nothing. 10 means it wants ten before it says anything. This is the only number most people need to touch.")
        .defaultValue(6).range(1, 20).sliderRange(1, 20)
        .build());

    private final Setting<Integer> topY = sgRender.add(new IntSetting.Builder()
        .name("box-y").description("Height to draw the chunk box at. Defaults to sea level so boxes sit where you can actually see them.")
        .defaultValue(63).min(-64).max(320).sliderRange(0, 320).build());

    private final Setting<Boolean> coveredHoles = sgTypes.add(new BoolSetting.Builder()
        .name("covered-holes")
        .description("Count plugged-up shafts as one of the signals for a suspicious chunk. This is a lighter, chunk-level version of hole-finder++ — that module marks each hole exactly, this one just adds them to the evidence here. Both can run at once.")
        .defaultValue(false).build());
    private final Setting<Boolean> geodeScan = sgAmethyst.add(new BoolSetting.Builder()
        .name("whole-geode-scan")
        .description("Group connected amethyst into whole geodes instead of only counting blocks. Uses the same scanner as geode-finder++, so a chunk flags on the size of the geode in it rather than on how much amethyst happens to be scattered about.")
        .defaultValue(false).build());
    private final Setting<Integer> geodeThreshold = sgAmethyst.add(new IntSetting.Builder()
        .name("geode-threshold")
        .description("How many connected amethyst blocks make a geode worth flagging the chunk for.")
        .defaultValue(12).min(1).max(100).sliderRange(4, 40).visible(geodeScan::get).build());

    private final Setting<Integer> chunkRange = sgTypes.add(new IntSetting.Builder()
        .name("range")
        .description("How far out to look for and show flagged chunks, measured in chunks around you. 0 = only the chunk you stand in, 8 = a 17x17 chunk area. Bigger = see more but heavier.")
        .defaultValue(8).min(0).max(32).sliderRange(0, 16).build());

    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode").description("How the boxes are drawn: outline only, filled sides only, or both.").defaultValue(ShapeMode.Both).build());

    private final Setting<SettingColor> sideColor = sgRender.add(new ColorSetting.Builder()
        .name("fill-color").description("The colour of the filled/shaded part of the box.").defaultValue(new SettingColor(255, 200, 0, 40)).build());

    private final Setting<Boolean> tracers = sgRender.add(new BoolSetting.Builder()
        .name("tracers").description("Draw a line from you to each flagged chunk.").defaultValue(false).build());
    private final Setting<Boolean> chatAlert = sgTypes.add(new BoolSetting.Builder()
        .name("chat").description("Print a chat message when a new chunk is flagged.").defaultValue(false).build());
    private final Setting<SettingColor> amethystColor = sgRender.add(new ColorSetting.Builder()
        .name("amethyst-color").description("Colour used for chunks flagged because of amethyst, so a geode being farmed stands out from the other finds.")
        .defaultValue(new SettingColor(190, 120, 255, 90)).build());
    private final Setting<SettingColor> extremeColor = sgRender.add(new ColorSetting.Builder()
        .name("extreme-color").description("Colour for chunks with extreme overgrowth.").defaultValue(new SettingColor(255, 40, 40, 200)).visible(customThresholds::get).build());
    private final Setting<SettingColor> lockedColor = sgRender.add(new ColorSetting.Builder()
        .name("locked-color").description("Colour for chunks locked as confirmed bases.").defaultValue(new SettingColor(255, 0, 255, 200)).visible(baseLock::get).build());
    private final Setting<SettingColor> lineColor = sgRender.add(new ColorSetting.Builder()
        .name("line-color").description("The colour of the box outline.").defaultValue(new SettingColor(255, 200, 0, 220)).build());

    // chunkLong -> per-category counts.
    private final Map<Long, int[]> counts = new ConcurrentHashMap<>();
    private final Map<Long, Boolean> kelpFarms = new ConcurrentHashMap<>();
    private final Map<Long, Boolean> longGrowth = new ConcurrentHashMap<>();
    private final java.util.Set<Long> highInhabited = ConcurrentHashMap.newKeySet();
    private final java.util.Set<Long> highScanner = ConcurrentHashMap.newKeySet();
    private final java.util.Set<Long> extremeChunks = ConcurrentHashMap.newKeySet();
    private final java.util.Set<Long> susScored = ConcurrentHashMap.newKeySet();
    private final java.util.Map<Long, Integer> sourceHistory = new ConcurrentHashMap<>();
    private final java.util.Set<Long> baseChunks = ConcurrentHashMap.newKeySet();
    private final java.util.Map<Long, Integer> packetAmethystCounts = new ConcurrentHashMap<>();
    private final java.util.Set<Long> packetAmethystChunks = ConcurrentHashMap.newKeySet();
    private final java.util.Set<Long> announced = ConcurrentHashMap.newKeySet(); // covered-hole fill blocks to draw blue
    private final Set<Long> scanned = ConcurrentHashMap.newKeySet();
    private java.util.concurrent.ExecutorService scanner;
    private static final int MAX_PENDING = 512;
    private record Queued(WorldChunk chunk, long arrived) {}
    private final java.util.ArrayDeque<Queued> pending = new java.util.ArrayDeque<>();

    public SusChunkFinder() {
        super(shama.addon.ShamaAddon.HUNT, "sus-chunk-finder++", "Finds chunks where plants and blocks have overgrown far past natural amounts — a sign someone has been living or AFKing nearby keeping the area loaded. Not a farm finder.");
    }

    // ------------------------------------------------------------------ sus finder and better sus chunk

    public enum OsMethod {
        Classic("Classic"), Glow_Scan("Glow scan");

        private final String label;

        OsMethod(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgOs = settings.createGroup("Sus finder");
    private final Setting<Boolean> mainFinder = sgOs.add(new BoolSetting.Builder().name("main-finder").description("Run the main finder, everything in the groups above. Untick it to run only the sus finder and better sus chunk below.").defaultValue(true).build());
    private final Setting<Boolean> susFinder = sgOs.add(new BoolSetting.Builder().name("sus-finder").description("Also run the sus finder: it flags chunks where kelp, vines, bamboo, cocoa, bee nests or amethyst have grown, reading the server's light data to tell grown geodes from fresh ones, and can mark mined-out geode clusters. Runs alongside the main finder.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.susEngine.onEnable(); else this.susEngine.onDisable(); } }).build());
    private final Setting<OsMethod> osMethod = sgOs.add(new EnumSetting.Builder<OsMethod>().name("sus-method").description("Classic uses the growth signs below; Glow scan reads amethyst and the server's light data only.").defaultValue(OsMethod.Classic).visible(susFinder::get).onChanged(v -> { if (isActive() && susFinder.get()) this.susEngine.rescan(); }).build());
    private final Setting<Integer> osSpreadRadius = sgOs.add(new IntSetting.Builder().name("sus-spread-radius").description("Simulation distance of the server, in chunks: how far from you plants keep growing. Chunks further out than this can only have grown while a player was near them.").defaultValue(5).range(2, 16).sliderRange(2, 16).visible(susFinder::get).build());
    private final Setting<Integer> osSensitivity = sgOs.add(new IntSetting.Builder().name("sus-packet-sensitivity").description("How many signs a chunk needs before it is flagged.").defaultValue(6).range(1, 20).sliderRange(1, 20).visible(susFinder::get).onChanged(v -> this.susEngine.visibleDirty = true).build());
    private final Setting<SettingColor> osChunkColor = sgOs.add(new ColorSetting.Builder().name("sus-chunk-color").description("Colour of flagged chunks.").defaultValue(new SettingColor(255, 4, 4, 96)).visible(susFinder::get).build());
    private final Setting<Boolean> osTracers = sgOs.add(new BoolSetting.Builder().name("sus-tracers").description("Draw lines to flagged areas.").defaultValue(true).visible(susFinder::get).build());
    private final Setting<Boolean> osDetectMined = sgOs.add(new BoolSetting.Builder().name("sus-detect-mined-clusters").description("Also mark geodes that have been mined out (budding amethyst left behind with the clusters gone).").defaultValue(false).visible(susFinder::get).onChanged(v -> { if (isActive() && susFinder.get()) this.susEngine.restartGeodes(); }).build());
    private final Setting<SettingColor> osMinedColor = sgOs.add(new ColorSetting.Builder().name("sus-mined-color").description("Colour of mined-out geodes.").defaultValue(new SettingColor(166, 77, 255, 96)).visible(() -> susFinder.get() && osDetectMined.get()).build());
    private final Setting<Boolean> osGrowthKelp = sgOs.add(new BoolSetting.Builder().name("sus-growth-kelp").description("Count fully grown kelp. Classic method only.").defaultValue(true).visible(() -> susFinder.get() && osMethod.get() == OsMethod.Classic).onChanged(v -> { if (isActive() && susFinder.get()) this.susEngine.rescan(); }).build());
    private final Setting<Boolean> osGrowthCaveVines = sgOs.add(new BoolSetting.Builder().name("sus-growth-cave-vines").description("Count grown cave vines. Classic method only.").defaultValue(true).visible(() -> susFinder.get() && osMethod.get() == OsMethod.Classic).onChanged(v -> { if (isActive() && susFinder.get()) this.susEngine.rescan(); }).build());
    private final Setting<Boolean> osGrowthVines = sgOs.add(new BoolSetting.Builder().name("sus-growth-vines").description("Count grown vines. Classic method only.").defaultValue(true).visible(() -> susFinder.get() && osMethod.get() == OsMethod.Classic).onChanged(v -> { if (isActive() && susFinder.get()) this.susEngine.rescan(); }).build());
    private final Setting<Boolean> osGrowthBamboo = sgOs.add(new BoolSetting.Builder().name("sus-growth-bamboo").description("Count grown bamboo. Classic method only.").defaultValue(true).visible(() -> susFinder.get() && osMethod.get() == OsMethod.Classic).onChanged(v -> { if (isActive() && susFinder.get()) this.susEngine.rescan(); }).build());
    private final Setting<Boolean> osGrowthCocoa = sgOs.add(new BoolSetting.Builder().name("sus-growth-cocoa").description("Count ripe cocoa. Classic method only.").defaultValue(true).visible(() -> susFinder.get() && osMethod.get() == OsMethod.Classic).onChanged(v -> { if (isActive() && susFinder.get()) this.susEngine.rescan(); }).build());
    private final Setting<Boolean> osGrowthBeeNests = sgOs.add(new BoolSetting.Builder().name("sus-growth-bee-nests").description("Count bee nests full of honey. Classic method only.").defaultValue(true).visible(() -> susFinder.get() && osMethod.get() == OsMethod.Classic).onChanged(v -> { if (isActive() && susFinder.get()) this.susEngine.rescan(); }).build());

    private final SettingGroup sgBs = settings.createGroup("Better sus chunk");
    private final Setting<Boolean> betterSusChunk = sgBs.add(new BoolSetting.Builder().name("better-sus-chunk").description("Also run better sus chunk: it works the other way round, marking the chunks where growth is not overdue, so someone has been near them recently. Runs alongside the main finder.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.betterSus.onEnable(); else this.betterSus.onDisable(); } }).build());
    private final Setting<Integer> bsSimDistance = sgBs.add(new IntSetting.Builder().name("better-sim-distance").description("Simulation distance of the server, in chunks.").defaultValue(4).range(2, 16).sliderRange(2, 16).visible(betterSusChunk::get).onChanged(v -> this.betterSus.dirty = true).build());
    private final Setting<SettingColor> bsChunkColor = sgBs.add(new ColorSetting.Builder().name("better-chunk-color").description("Colour of marked chunks.").defaultValue(new SettingColor(255, 0, 0, 255)).visible(betterSusChunk::get).build());
    private final Setting<Integer> bsSensitivity = sgBs.add(new IntSetting.Builder().name("better-min-flag").description("How much evidence a chunk needs before it is marked.").defaultValue(40).range(1, 500).sliderRange(1, 500).visible(betterSusChunk::get).build());
    private final Setting<Boolean> bsHoleFilter = sgBs.add(new BoolSetting.Builder().name("better-hole-filter").description("Skip lone marked chunks with no marked chunk within the hole distance.").defaultValue(false).visible(betterSusChunk::get).onChanged(v -> { if (v) this.betterSus.dirty = true; }).build());
    private final Setting<Integer> bsHoleDistance = sgBs.add(new IntSetting.Builder().name("better-hole-distance").description("How far, in chunks, the hole filter looks for a neighbour.").defaultValue(2).range(0, 8).sliderRange(0, 8).visible(() -> betterSusChunk.get() && bsHoleFilter.get()).build());
    private final Setting<Boolean> bsCustomEvidence = sgBs.add(new BoolSetting.Builder().name("better-custom-evidence").description("Pick which kinds of growth count as evidence, instead of all of them.").defaultValue(false).visible(betterSusChunk::get).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvKelp = sgBs.add(new BoolSetting.Builder().name("better-count-kelp").description("Count kelp as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvCaveVines = sgBs.add(new BoolSetting.Builder().name("better-count-cave-vines").description("Count cave vines as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvWeepingVines = sgBs.add(new BoolSetting.Builder().name("better-count-weeping-vines").description("Count weeping vines as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvBamboo = sgBs.add(new BoolSetting.Builder().name("better-count-bamboo").description("Count bamboo as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvSugarCane = sgBs.add(new BoolSetting.Builder().name("better-count-sugar-cane").description("Count sugar cane as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvCactus = sgBs.add(new BoolSetting.Builder().name("better-count-cactus").description("Count cactus as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvCocoa = sgBs.add(new BoolSetting.Builder().name("better-count-cocoa").description("Count cocoa as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvSweetBerries = sgBs.add(new BoolSetting.Builder().name("better-count-sweet-berries").description("Count sweet berries as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvNetherWart = sgBs.add(new BoolSetting.Builder().name("better-count-nether-wart").description("Count nether wart as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvCrops = sgBs.add(new BoolSetting.Builder().name("better-count-crops").description("Count crops as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvStems = sgBs.add(new BoolSetting.Builder().name("better-count-stems").description("Count stems as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvAmethyst = sgBs.add(new BoolSetting.Builder().name("better-count-amethyst").description("Count amethyst as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvVines = sgBs.add(new BoolSetting.Builder().name("better-count-vines").description("Count vines as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvLeaves = sgBs.add(new BoolSetting.Builder().name("better-count-leaves").description("Count leaves as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvGrassDirt = sgBs.add(new BoolSetting.Builder().name("better-count-grass-dirt").description("Count grass & dirt as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvPropagules = sgBs.add(new BoolSetting.Builder().name("better-count-propagules").description("Count mangrove propagules as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvEyeblossoms = sgBs.add(new BoolSetting.Builder().name("better-count-eyeblossoms").description("Count eyeblossoms as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvSnow = sgBs.add(new BoolSetting.Builder().name("better-count-snow").description("Count snow as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());
    private final Setting<Boolean> bsEvIce = sgBs.add(new BoolSetting.Builder().name("better-count-ice").description("Count ice as evidence.").defaultValue(true).visible(() -> betterSusChunk.get() && bsCustomEvidence.get()).onChanged(v -> this.betterSus.refreshEvidence()).build());

    private final SusEngine susEngine = new SusEngine();
    private final BetterSusChunk betterSus = new BetterSusChunk();
    private final shama.addon.util.Bridge.Inbox finderInbox = new shama.addon.util.Bridge.Inbox();

    @EventHandler
    private void onOldPacket(PacketEvent.Receive event) {
        if (susFinder.get() || betterSusChunk.get()) finderInbox.offer(event.packet);
    }

    @EventHandler
    private void onOldBlockUpdate(meteordevelopment.meteorclient.events.world.BlockUpdateEvent event) {
        if (susFinder.get()) susEngine.onBlockUpdate(event);
        if (betterSusChunk.get()) betterSus.onBlockUpdate(event);
    }

    @EventHandler
    private void onOldTick(TickEvent.Pre event) {
        finderInbox.drain(packet -> {
            if (susFinder.get()) susEngine.onPacketApplied(packet);
            if (betterSusChunk.get()) betterSus.onPacketApplied(packet);
        });
        if (susFinder.get()) susEngine.onTick();
        if (betterSusChunk.get()) betterSus.onTick();
    }

    @EventHandler
    private void onOldRender(Render3DEvent event) {
        if (susFinder.get()) susEngine.onRender3D(event);
        if (betterSusChunk.get()) betterSus.onRender3D(event);
    }

    @Override
    public void onActivate() {
        if (susFinder.get()) susEngine.onEnable();
        if (betterSusChunk.get()) betterSus.onEnable();
        finderInbox.clear();
        counts.clear(); kelpFarms.clear(); longGrowth.clear(); highInhabited.clear(); highScanner.clear(); extremeChunks.clear(); susScored.clear(); sourceHistory.clear(); baseChunks.clear(); packetAmethystCounts.clear(); packetAmethystChunks.clear(); announced.clear(); scanned.clear();
        scanner = java.util.concurrent.Executors.newFixedThreadPool(2, r -> { Thread t = new Thread(r, "shama-suschunk"); t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY); return t; });
    }

    @Override
    public void onDeactivate() {
        if (susFinder.get()) susEngine.onDisable();
        if (betterSusChunk.get()) betterSus.onDisable();
        finderInbox.clear();
        if (scanner != null) { scanner.shutdownNow(); scanner = null; }
        synchronized (pending) { pending.clear(); }
        counts.clear(); kelpFarms.clear(); longGrowth.clear(); highInhabited.clear(); highScanner.clear(); extremeChunks.clear(); susScored.clear(); sourceHistory.clear(); baseChunks.clear(); packetAmethystCounts.clear(); packetAmethystChunks.clear(); announced.clear(); scanned.clear();
    }

    @EventHandler
    private void onChunkData(ChunkDataEvent event) {
        if (!mainFinder.get()) return;
        if (playerWasHere.get() && event.chunk() instanceof WorldChunk wc) {
            long now = System.currentTimeMillis();
            var self = shama.addon.util.SelfActivity.INSTANCE;
            if (self.teleportedWithin(6000)) { traceStreak = 0; prevChunkAt = now; }
            else if (self.leftRecently(wc.getPos().toLong(), 10 * 60_000L)) prevChunkAt = now;
            else if (prevChunkAt > 0 && now - prevChunkAt <= traceInstantMs.get()) {
                if (++traceStreak >= traceRun.get()) traceChunks.add(wc.getPos().toLong());
            } else traceStreak = 0;
            prevChunkAt = now;
        }
        if (!(event.chunk() instanceof WorldChunk chunk)) return;
        long key = zoneKey(chunk.getPos().x, chunk.getPos().z);
        if (!scanned.add(key)) return;                 // once per chunk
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

    /** Full per-chunk block analysis — runs on a background thread. */
    /**
     * Plugged shafts, counted as one more signal for this chunk. hole-finder++ marks each hole
     * exactly; this is the cheaper chunk-level version, and both can run together.
     */
    private int countCoveredHoles(WorldChunk chunk) {
        int found = 0;
        int bx = chunk.getPos().getStartX(), bz = chunk.getPos().getStartZ();
        int bottom = chunk.getBottomY() + 1, top = chunk.getTopYInclusive() - 1;
        // depth follows sensitivity, same rule hole-finder++ uses
        double t = (Math.max(1, Math.min(20, sensitivity.get())) - 1) / 19.0;
        int depth = (int) Math.round(5 + t * 15);
        BlockPos.Mutable m = new BlockPos.Mutable();

        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++)
            for (int y = bottom; y <= top; y++) {
                String p = shama.addon.util.BlockPaths.of(chunk.getBlockState(m.set(bx + x, y, bz + z)).getBlock());
                boolean fill = p.equals("cobblestone") || p.equals("mossy_cobblestone") || p.equals("cobbled_deepslate")
                    || p.equals("obsidian") || p.equals("crying_obsidian")
                    || p.equals("dirt") || p.equals("coarse_dirt") || p.equals("rooted_dirt") || p.equals("grass_block");
                if (!fill) continue;
                boolean deepEnough = true;
                for (int d = 1; d <= depth; d++) {
                    if (y - d < bottom || !chunk.getBlockState(m.set(bx + x, y - d, bz + z)).isAir()) { deepEnough = false; break; }
                }
                if (deepEnough) found++;
            }
        return found;
    }

    private void analyze(WorldChunk chunk) {
        int[] c = new int[NAMES.length];
        if (coveredHoles.get()) c[22] = countCoveredHoles(chunk);
        // whole-geode grouping, shared with geode-finder++
        if (geodeScan.get() && mc.world != null) {
            try {
                var geodes = shama.addon.util.AmethystScan.findGeodes(mc.world, chunk, geodeThreshold.get(),
                    shama.addon.util.AmethystScan.MIN_Y, shama.addon.util.AmethystScan.MAX_Y);
                for (var g : geodes) c[4] = Math.max(c[4], g.size());
            } catch (Throwable ignored) {}
        }
        // The section index is tracked with a counter. It used to be recomputed per BLOCK with
        // Arrays.asList(getSectionArray()).indexOf(section) — one list allocation and a linear
        // scan for every one of the ~98,000 blocks in a chunk, which is what made loading chunks
        // while moving stutter so badly.
        ChunkSection[] sections = chunk.getSectionArray();
        int bottomY = chunk.getBottomY();
        for (int si = 0; si < sections.length; si++) {
            ChunkSection section = sections[si];
            if (section == null || section.isEmpty()) continue;
            int sectionBaseY = bottomY + (si << 4);
            for (int y = 0; y < 16; y++) {
                int worldY = sectionBaseY + y;
                for (int z = 0; z < 16; z++)
                    for (int x = 0; x < 16; x++) {
                        BlockState bs = section.getBlockState(x, y, z);
                        if (bs.isAir()) continue;
                        if (bs.isOf(Blocks.CACTUS)) {
                            if (isFullCactus(chunk, x, worldY, z)) c[24]++;
                            continue;
                        }
                        count(bs, c, worldY);
                    }
            }
        }
        counts.put(zoneKey(chunk.getPos().x, chunk.getPos().z), c);
        kelpFarms.put(zoneKey(chunk.getPos().x, chunk.getPos().z), isKelpFarm(chunk));
        longGrowth.put(zoneKey(chunk.getPos().x, chunk.getPos().z), hasLongGrowth(chunk));
        if (inhabitedTime.get()) {
            long zone = zoneKey(chunk.getPos().x, chunk.getPos().z);
            shama.addon.util.InhabitedClock.read(chunk.getPos(), ticks -> {
                if (ticks >= inhabitedMinutes.get() * 60L * 20L) highInhabited.add(zone); else highInhabited.remove(zone);
            });
        }
        if (scannerScore.get()) {
            int sc = computeScannerScore(chunk);
            if (sc >= scaled(scannerThreshold, 6)) highScanner.add(zoneKey(chunk.getPos().x, chunk.getPos().z)); else highScanner.remove(zoneKey(chunk.getPos().x, chunk.getPos().z));
        }
        long ck = zoneKey(chunk.getPos().x, chunk.getPos().z);
        // growth-finder weighted overgrowth score, from counts we already have (vines x0.5 + dripstone x0.75)
        if (suspicionScore.get()) {
            int sus = (int) Math.round((c[1] + c[3]) * 0.5 + c[8] * 0.75);
            if (sus >= (sensitivity.get() * 2)) susScored.add(ck); else susScored.remove(ck);
        } else susScored.remove(ck);
        // growth-finder extreme: a column at or past extreme-length
        if (hasGrowthOfLength(chunk, extremeLength.get())) extremeChunks.add(ck); else extremeChunks.remove(ck);
        if (counts.size() > 6000) { counts.clear(); kelpFarms.clear(); longGrowth.clear(); highInhabited.clear(); highScanner.clear(); extremeChunks.clear(); susScored.clear(); sourceHistory.clear(); baseChunks.clear(); packetAmethystCounts.clear(); packetAmethystChunks.clear(); announced.clear(); scanned.clear(); } // safety cap on very long sessions
    }

    /** Full kelp chunk detection: flag only if kelpPlantsFound - fullKelpPlants <= 1 (almost every column capped/full = farm). */
    private boolean isKelpFarm(WorldChunk chunk) {
        int columns = 0, maxed = 0;
        java.util.Set<Long> processed = new java.util.HashSet<>();
        int bx = chunk.getPos().getStartX(), bz = chunk.getPos().getStartZ();
        int bottom = chunk.getBottomY(), top = chunk.getTopYInclusive();
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            for (int y = bottom; y <= top; y++) {
                if (!isKelp(chunk, bx + x, y, bz + z)) continue;
                if (processed.contains(m.set(bx + x, y, bz + z).asLong())) continue;
                // walk down to the base of the column
                int baseY = y;
                while (baseY - 1 >= bottom && isKelp(chunk, bx + x, baseY - 1, bz + z)) baseY--;
                if (processed.contains(m.set(bx + x, baseY, bz + z).asLong())) continue;
                // walk up to the top of the column, marking processed
                int topY = baseY, cy = baseY;
                while (cy <= top && isKelp(chunk, bx + x, cy, bz + z)) {
                    processed.add(m.set(bx + x, cy, bz + z).asLong());
                    topY = cy;
                    cy++;
                }
                columns++;
                // "maxed" = the column grew all the way to the ocean surface (their KelpEsp: tops at Y 62).
                // Wild ocean kelp is random heights; a chunk kept loaded by nearby players grows it all to max.
                if (topY >= kelpSurfaceY.get()) maxed++;
            }
        }
        // enough kelp, and at most `exception-amount` columns NOT yet grown to max
        return columns >= sensitivity.get() && (columns - maxed) <= exceptionAmount.get();
    }

    private boolean isGrowable(String p) {
        // only vines that grow LONG from chunk-loading — their length method is the anti-false-positive signal
        return p.equals("vine") || p.startsWith("cave_vines")
            || p.startsWith("twisting_vines") || p.startsWith("weeping_vines");
    }

    /** Growth length: any growable column at least growth-length tall = grown from chunk-loading over time. */
    private boolean hasLongGrowth(WorldChunk chunk) { return hasGrowthOfLength(chunk, scaled(growthLength, 25)); }

    private boolean hasGrowthOfLength(WorldChunk chunk, int gl) {
        int bx = chunk.getPos().getStartX(), bz = chunk.getPos().getStartZ();
        int bottom = chunk.getBottomY(), top = chunk.getTopYInclusive();
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            int run = 0;
            for (int y = bottom; y <= top; y++) {
                String p = shama.addon.util.BlockPaths.of(chunk.getBlockState(m.set(bx + x, y, bz + z)).getBlock());
                if (isGrowable(p)) { if (++run >= gl) return true; } else run = 0;
            }
        }
        return false;
    }

    private boolean isKelp(WorldChunk chunk, int x, int y, int z) {
        if (y < chunk.getBottomY() || y > chunk.getTopYInclusive()) return false;
        String p = shama.addon.util.BlockPaths.of(chunk.getBlockState(new net.minecraft.util.math.BlockPos(x, y, z)).getBlock());
        return p.equals("kelp") || p.equals("kelp_plant");
    }

    /** Count dropped glow-ink/egg/turtle-scute/armadillo-scute/goat-horn items per chunk each tick (they pile up under farms). */
    private int itemScanTick;

    @EventHandler
    private void onPacket(PacketEvent.Receive event) {
        if (!mainFinder.get()) return;
        if (!packetAmethyst.get() || mc.world == null) return;
        if (!(event.packet instanceof BlockUpdateS2CPacket p)) return;
        String path = shama.addon.util.BlockPaths.of(p.getState().getBlock());
        if (!path.contains("amethyst")) return;
        long key = new ChunkPos(p.getPos()).toLong();
        int n = packetAmethystCounts.merge(key, 1, Integer::sum);
        if (n >= hitsNeeded(packetAmethystThreshold)) packetAmethystChunks.add(key);
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (!mainFinder.get()) return;
        if (mc.world == null) return;
        if (itemScanTick++ % 10 != 0) return;   // only sweep dropped items ~2x/sec, not every tick
        if (mc.player != null) {                 // prune flagged data outside the chunk range
            int pcx = mc.player.getChunkPos().x, pcz = mc.player.getChunkPos().z, r = chunkRange.get() + 2;
            counts.keySet().removeIf(k -> Math.abs(new ChunkPos(k).x - pcx) > r || Math.abs(new ChunkPos(k).z - pcz) > r);
            kelpFarms.keySet().removeIf(k -> Math.abs(new ChunkPos(k).x - pcx) > r || Math.abs(new ChunkPos(k).z - pcz) > r);
            longGrowth.keySet().removeIf(k -> Math.abs(new ChunkPos(k).x - pcx) > r || Math.abs(new ChunkPos(k).z - pcz) > r);
            highInhabited.removeIf(k -> Math.abs(new ChunkPos(k).x - pcx) > r || Math.abs(new ChunkPos(k).z - pcz) > r);
            scanned.removeIf(k -> Math.abs(new ChunkPos(k).x - pcx) > r || Math.abs(new ChunkPos(k).z - pcz) > r);
        }
        // reset item indices on every tracked chunk, then recount live item entities
        for (int[] c : counts.values()) { c[18] = 0; c[19] = 0; c[20] = 0; c[21] = 0; c[25] = 0; }
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof ItemEntity ie)) continue;
            String path = Registries.ITEM.getId(ie.getStack().getItem()).getPath();
            int idx;
            if (path.equals("glow_ink_sac")) idx = 18;
            else if (path.equals("egg") || path.equals("brown_egg") || path.equals("blue_egg")) idx = 19;   // warm and cold chickens lay their own
            else if (path.equals("turtle_scute")) idx = 20;
            else if (path.equals("armadillo_scute")) idx = 21;
            else if (path.equals("goat_horn")) idx = 25;
            else continue;
            long key = zoneKey(e.getBlockPos().getX() >> 4, e.getBlockPos().getZ() >> 4);
            int[] c = counts.get(key);
            if (c != null) c[idx] += ie.getStack().getCount();
        }
    }

    /** Filled-hole detection: a 2-tall air pocket whose floor is solid and whose walls are obsidian/cobblestone (PvP hole / trapped pit). */
    private int computeScannerScore(net.minecraft.world.chunk.WorldChunk chunk) {
        int bx = chunk.getPos().getStartX(), bz = chunk.getPos().getStartZ();
        int score = 0, amethyst = 0;
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            int run = 0;
            for (int y = chunk.getBottomY(); y <= chunk.getTopYInclusive(); y++) {
                var st = chunk.getBlockState(m.set(bx + x, y, bz + z));
                String p2 = shama.addon.util.BlockPaths.of(st.getBlock());
                if (p2.equals("vine") || p2.startsWith("cave_vines")) { run++; if (run == 8) score += 2; }   // long vine columns
                else run = 0;
                if (p2.equals("amethyst_cluster")) amethyst++;
                if (p2.equals("beehive") || p2.equals("bee_nest")) { if (st.contains(net.minecraft.state.property.Properties.HONEY_LEVEL) && st.get(net.minecraft.state.property.Properties.HONEY_LEVEL) >= 5) score += 2; }
            }
        }
        if (amethyst >= 3) score += 2;
        return score;
    }






    /** Block/item color used to highlight a chunk by which category triggered. */
    private Color triggerColor(int idx, int alpha) {
        return switch (idx) {
            case 18 -> new Color(94, 211, 194, alpha);   // glow ink sac teal
            case 19 -> new Color(235, 225, 195, alpha);   // egg cream
            case 20 -> new Color(120, 185, 95, alpha);    // turtle scute green
            case 21 -> new Color(150, 110, 75, alpha);    // armadillo scute brown
            case 25 -> new Color(205, 190, 165, alpha);   // goat horn bone
            case 22 -> new Color(70, 45, 100, alpha);     // filled-hole obsidian purple
            default -> null;
        };
    }

    @EventHandler
    private void onIndirectPacket(PacketEvent.Receive event) {
        if (!mainFinder.get()) return;
        if (!indirectDetection.get() || mc.world == null) return;
        if (event.packet instanceof EntitySpawnS2CPacket p) {
            int cx = (int) Math.floor(p.getX()) >> 4, cz = (int) Math.floor(p.getZ()) >> 4;
            if (!seenChunk(cx, cz)) indirectScore.merge(ChunkPos.toLong(cx, cz), entityScore.get(), Integer::sum);
        }
        else if (event.packet instanceof PlaySoundS2CPacket p) {
            // the landing sound of your own pearl plays where you are about to be, often before that
            // ground has arrived — it is yours, not somebody in an unseen chunk
            if (shama.addon.util.SelfActivity.INSTANCE.pearlInFlight()) return;
            int cx = (int) Math.floor(p.getX()) >> 4, cz = (int) Math.floor(p.getZ()) >> 4;
            if (!seenChunk(cx, cz)) indirectScore.merge(ChunkPos.toLong(cx, cz), soundScore.get(), Integer::sum);
        }
        else if (event.packet instanceof ChunkDataS2CPacket p) {
            long now = System.currentTimeMillis();
            var self = shama.addon.util.SelfActivity.INSTANCE;
            long key = ChunkPos.toLong(p.getChunkX(), p.getChunkZ());
            // a burst after your own teleport, or ground resent because you only just left it (render
            // refreshes do exactly that), is your doing
            boolean mine = self.teleportedWithin(6000) || self.leftRecently(key, 10 * 60_000L);
            if (!mine && now - lastChunkData < 30) indirectScore.merge(key, 1, Integer::sum);
            lastChunkData = now;
        }
    }

    /** True when the chunk is loaded client-side, i.e. you can already see whatever happened there. */
    private boolean seenChunk(int cx, int cz) {
        if (!indirectOnlyUnseen.get() || mc.world == null) return false;
        try { return mc.world.getChunkManager().isChunkLoaded(cx, cz); }
        catch (Throwable t) { return false; }
    }

    @EventHandler
    private void onIndirectDecay(TickEvent.Post event) {
        if (!mainFinder.get()) return;
        if (!indirectDetection.get() || scoreDecayTicks.get() <= 0) return;
        if (++decayTick % scoreDecayTicks.get() != 0) return;
        indirectScore.replaceAll((k, v) -> v - 1);
        indirectScore.values().removeIf(v -> v <= 0);
    }


    /** The third block of a cactus: a plant that has reached full height. Counted once per plant. */
    private static boolean isFullCactus(WorldChunk chunk, int x, int y, int z) {
        if (y - 2 < chunk.getBottomY()) return false;
        BlockPos.Mutable m = new BlockPos.Mutable();
        int bx = chunk.getPos().getStartX() + x, bz = chunk.getPos().getStartZ() + z;
        return chunk.getBlockState(m.set(bx, y - 1, bz)).isOf(Blocks.CACTUS)
            && chunk.getBlockState(m.set(bx, y - 2, bz)).isOf(Blocks.CACTUS)
            && !chunk.getBlockState(m.set(bx, y - 3, bz)).isOf(Blocks.CACTUS);
    }

    private void count(BlockState bs, int[] c, int worldY) {
        String p = shama.addon.util.BlockPaths.of(bs.getBlock());
        if (p.equals("kelp") || p.equals("kelp_plant")) c[0]++;
        else if (p.equals("vine")) c[1]++;
        else if (p.equals("cocoa")) c[2]++;
        else if (p.equals("sweet_berry_bush")) c[23]++;
        else if (p.equals("cave_vines") || p.equals("cave_vines_plant")) c[3]++;
        else if (p.contains("amethyst")) {
            boolean ok;
            if (p.equals("amethyst_block")) ok = amethystIncludeBlock.get();
            else if (p.equals("budding_amethyst")) ok = amethystIncludeBudding.get();
            else if (p.equals("amethyst_cluster")) ok = true;
            else ok = !amethystFullyGrownOnly.get();                 // small/medium/large buds
            if (ok && (!amethystRequireDeep.get() || worldY <= amethystMinDepth.get())) c[4]++;
        }
        else if (p.equals("deepslate") && bs.contains(Properties.AXIS) && bs.get(Properties.AXIS) != Direction.Axis.Y) c[5]++;
        else if (p.equals("bamboo") || p.equals("bamboo_sapling")) c[6]++;
        else if (p.equals("bee_nest") || p.equals("beehive")) c[7]++;
        else if (p.equals("pointed_dripstone") || p.equals("dripstone_block")) c[8]++;
        else if (p.startsWith("sculk")) c[9]++; // sculk, sculk_sensor, sculk_catalyst, sculk_shrieker, sculk_vein
        else if (p.equals("sugar_cane")) c[10]++;
        else if (p.equals("moss_block") || p.equals("moss_carpet")) c[13]++;
        else if (p.equals("azalea") || p.equals("flowering_azalea") || p.endsWith("azalea_leaves")) c[14]++;
        else if (p.equals("glow_lichen")) c[15]++;
        else if (p.equals("spore_blossom")) c[16]++;
        else if (p.equals("big_dripleaf") || p.equals("big_dripleaf_stem") || p.equals("small_dripleaf")) c[17]++;
        else if (p.endsWith("chest") || p.equals("barrel") || p.endsWith("shulker_box") || p.equals("furnace") || p.equals("blast_furnace") || p.equals("smoker") || p.equals("hopper") || p.equals("dispenser") || p.equals("dropper")) c[11]++;
        else if (p.equals("obsidian") || p.equals("crying_obsidian")) c[12]++;
    }

    /** Growables: plants and blocks that only pile up while a chunk stays loaded. */
    private static final java.util.Set<Integer> GROWABLES = java.util.Set.of(0, 1, 2, 3, 6, 8, 9, 10, 13, 14, 15, 16, 17, 23, 24);
    /** Storage, player-placed blocks and dropped-item signals. */
    private static final java.util.Set<Integer> CONTAINERS = java.util.Set.of(4, 5, 7, 11, 12, 18, 19, 20, 21, 22, 25);

    private boolean enabled(int i) {
        switch (preset.get()) {
            case All -> { return true; }
            case Growables -> { return GROWABLES.contains(i); }
            case Containers -> { return CONTAINERS.contains(i); }
            default -> { }        // Custom: fall through to the tickboxes
        }
        return switch (i) {
            case 0 -> kelp.get();
            case 1 -> vines.get();
            case 2 -> cocoa.get();
            case 3 -> caveVines.get();
            case 4 -> amethyst.get();
            case 23 -> sweetBerries.get();
            case 24 -> cactus.get();
            case 5 -> rotatedDeepslate.get();
            case 6 -> bamboo.get();
            case 7 -> beeNest.get();
            case 8 -> dripstone.get();
            case 9 -> sculk.get();
            case 10 -> sugarCane.get();
            case 11 -> containers.get();
            case 12 -> obsidian.get();
            case 13 -> moss.get();
            case 14 -> azalea.get();
            case 15 -> glowLichen.get();
            case 16 -> sporeBlossom.get();
            case 17 -> bigDripleaf.get();
            case 18 -> glowInk.get();
            case 19 -> egg.get();
            case 20 -> turtleScute.get();
            case 21 -> armadilloScute.get();
            case 25 -> goatHorn.get();
            default -> coveredHoles.get();      // 22 = covered holes, kept here as a chunk-level signal
        };
    }

    /** Beam / floor overlay for chunks caught by indirect scoring. */
    private void renderIndirect(Render3DEvent event) {
        if (!indirectDetection.get() || indirectScore.isEmpty()) return;
        if (!indirectBeam.get() && !indirectFloor.get()) return;
        int need = scaled(flagScore, 10);
        SettingColor bc = indirectBeamColor.get(), fc = indirectFloorColor.get();
        for (var e : indirectScore.entrySet()) {
            if (e.getValue() < need) continue;
            ChunkPos cp = new ChunkPos(e.getKey());
            double x0 = cp.getStartX(), z0 = cp.getStartZ();
            if (indirectFloor.get())
                event.renderer.box(x0, topY.get(), z0, x0 + 16, topY.get() + 0.3, z0 + 16,
                    fc, new Color(fc.r, fc.g, fc.b, 160), ShapeMode.Both, 0);
            if (indirectBeam.get())
                event.renderer.box(x0 + 7, topY.get(), z0 + 7, x0 + 9, topY.get() + 80, z0 + 9,
                    new Color(bc.r, bc.g, bc.b, 40), bc, ShapeMode.Both, 0);
        }
    }

    /** Chunks somebody else was holding open, drawn in their own colour. */
    private void renderTraces(Render3DEvent event) {
        if (!playerWasHere.get() || traceChunks.isEmpty() || mc.player == null) return;
        SettingColor tc = traceColor.get();
        Color fill = new Color(tc.r, tc.g, tc.b, tc.a);
        Color line = new Color(tc.r, tc.g, tc.b, Math.min(255, tc.a + 140));
        int pcx = mc.player.getChunkPos().x, pcz = mc.player.getChunkPos().z, r = chunkRange.get();
        double y = topY.get();
        for (long k : traceChunks) {
            ChunkPos cp = new ChunkPos(k);
            if (Math.abs(cp.x - pcx) > r || Math.abs(cp.z - pcz) > r) continue;
            event.renderer.box(cp.getStartX(), y, cp.getStartZ(), cp.getStartX() + 16, y + 1, cp.getStartZ() + 16,
                fill, line, shapeMode.get(), 0);
        }
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (!mainFinder.get()) return;
        renderTraces(event);
        renderIndirect(event);
        if (mc.player == null || counts.isEmpty()) return;
        int sens = sensitivity.get();
        double y = topY.get();
        Color fill = sideColor.get(), line = lineColor.get();

        for (Map.Entry<Long, int[]> e : counts.entrySet()) {
            int[] c = e.getValue();
            boolean flag = false;
            int trigger = -1;
            for (int i = 0; i < c.length; i++) {
                if (!enabled(i)) continue;
                if (i == 0 && fullKelpOnly.get()) { if (Boolean.TRUE.equals(kelpFarms.get(e.getKey()))) { flag = true; trigger = 0; break; } continue; }
                if (COUNT_SUPERSEDED.contains(i)) continue; // vines/cave-vines: length method governs, count would false-positive
                int t = (i == 19 || i == 25) ? Math.max(1, sens / 2) : sens; // eggs and horns use half sensitivity
                if (EXCEPTIONAL.contains(i)) t += exceptionAmount.get(); // natural types need more before flagging
                if (i == 4) t = hitsNeeded(amethystMinClusters) + (EXCEPTIONAL.contains(4) ? exceptionAmount.get() : 0); // amethyst has its own threshold
                if (c[i] >= t) { flag = true; trigger = i; break; }
            }
            if (!flag && (vines.get() || caveVines.get())
                    && Boolean.TRUE.equals(longGrowth.get(e.getKey()))) { flag = true; trigger = 1; }
            if (!flag && inhabitedTime.get() && highInhabited.contains(e.getKey())) { flag = true; trigger = -1; }
            if (!flag && scannerScore.get() && highScanner.contains(e.getKey())) { flag = true; trigger = -1; }
            if (!flag && indirectDetection.get() && indirectScore.getOrDefault(e.getKey(), 0) >= scaled(flagScore, 10)) { flag = true; trigger = -1; }
            if (!flag && suspicionScore.get() && susScored.contains(e.getKey())) { flag = true; trigger = -1; }
            // count each chunk's flag ONCE per flag-cycle (this loop runs every frame, so a raw
            // counter here would lock everything within a second)
            if (flag && baseLock.get()) {
                if (flaggedNow.add(e.getKey()) && sourceHistory.merge(e.getKey(), 1, Integer::sum) >= lockAfter.get())
                    baseChunks.add(e.getKey());
            } else if (!flag) flaggedNow.remove(e.getKey());
            if (!flag && packetAmethyst.get() && packetAmethystChunks.contains(e.getKey())) { flag = true; trigger = 4; }
            if (!flag && baseLock.get() && baseChunks.contains(e.getKey())) flag = true;   // locked bases stay shown
            if (flag && announced.add(e.getKey()) && chatAlert.get()) {   // always mark seen; only print if enabled
                ChunkPos acp = new ChunkPos(e.getKey());
                shama.addon.util.Chat.info("[SusChunkFinder] suspicious chunk at %d, %d%s", acp.x, acp.z, trigger >= 0 ? " (" + NAMES[trigger] + ")" : "");
            }
            if (!flag) continue;

            ChunkPos cp = new ChunkPos(e.getKey());
            double x0 = cp.x * 16, z0 = cp.z * 16;
            if (Math.abs(cp.x - mc.player.getChunkPos().x) > chunkRange.get() || Math.abs(cp.z - mc.player.getChunkPos().z) > chunkRange.get()) continue;
            Color tf = triggerColor(trigger, 60), tl = triggerColor(trigger, 220);
            if (trigger == 4 || packetAmethystChunks.contains(e.getKey())) {   // amethyst: its own colour
                var ac = amethystColor.get();
                tf = new Color(ac.r, ac.g, ac.b, 60); tl = new Color(ac.r, ac.g, ac.b, 230);
            }
            if (baseLock.get() && baseChunks.contains(e.getKey())) {
                var lc = lockedColor.get();
                tf = new Color(lc.r, lc.g, lc.b, 60); tl = lc;
            } else if (extremeChunks.contains(e.getKey())) {
                var ec = extremeColor.get();
                tf = new Color(ec.r, ec.g, ec.b, 60); tl = ec;
            }
            event.renderer.box(x0, y, z0, x0 + 16, y + 1, z0 + 16, tf != null ? tf : fill, tl != null ? tl : line, shapeMode.get(), 0);
            if (tracers.get()) {
                var cc = meteordevelopment.meteorclient.utils.render.RenderUtils.center;
                event.renderer.line(cc.x, cc.y, cc.z, x0 + 8, y, z0 + 8, tl != null ? tl : line);
            }
            // highlight the covered-hole fill blocks in blue
        }
    }

    @Override
    public String getInfoString() {
        int sens = sensitivity.get(), n = 0;
        for (Map.Entry<Long, int[]> e : counts.entrySet()) {
            int[] c = e.getValue();
            boolean matched = false;
            for (int i = 0; i < c.length; i++) {
                if (!enabled(i)) continue;
                if (i == 0 && fullKelpOnly.get()) { if (Boolean.TRUE.equals(kelpFarms.get(e.getKey()))) { matched = true; break; } continue; }
                int t = (i == 19 || i == 25) ? Math.max(1, sens / 2) : sens;
                if (COUNT_SUPERSEDED.contains(i)) continue;
                if (EXCEPTIONAL.contains(i)) t += exceptionAmount.get();
                if (i == 4) t = hitsNeeded(amethystMinClusters) + (EXCEPTIONAL.contains(4) ? exceptionAmount.get() : 0);
                if (c[i] >= t) { matched = true; break; }
            }
            if (!matched && (vines.get() || caveVines.get())
                    && Boolean.TRUE.equals(longGrowth.get(e.getKey()))) matched = true;
            if (!matched && inhabitedTime.get() && highInhabited.contains(e.getKey())) matched = true;
            if (!matched && scannerScore.get() && highScanner.contains(e.getKey())) matched = true;
            if (!matched && indirectDetection.get() && indirectScore.getOrDefault(e.getKey(), 0) >= scaled(flagScore, 10)) matched = true;
            if (matched) n++;
        }
        return n + " sus";
    }

    /** Sus finder: flags chunks with signs of player activity from grown amethyst, kelp, vines, bamboo, cocoa and bee nests, using the server's light data to tell grown geodes from fresh ones. */
    private final class SusEngine {
        private static final long SCAN_BUDGET_NANOS = 2000000L;
        private static final int MIN_SCANNED_NEIGHBOURS = 3;
        private static final int NO_PACKET_SENSITIVITY = 1;
        private static final int VISIBLE_REFRESH_TICKS = 20;
        private static final int LIGHT_RESCAN_TICKS = 20;
        private static final int FULL_RESCAN_TICKS = 1200;
        private static final int VISIBLE_MIN_TICKS = 5;
        private static final int LIGHT_WAIT_LIMIT_TICKS = 200;
        private static final int PRUNE_TICKS = 200;
        private static final int PRUNE_MARGIN = 4;
        private static final int PACKET_MIN_Y = -16;
        private static final int PACKET_MAX_Y = 30;
        private static final String METHOD_CLASSIC = "Classic";
        private static final String METHOD_GLOW = "Glow scan";
        private static final int GLOW_CELLS_PER_POINT = 12;
        private static final int GEODE_TOP_Y = 47;
        private static final int MIN_EXPOSED_BUDDING = 10;
        private static final int MIN_EXPOSED_LINING = 160;
        private static final int GEODE_SETTLE_TICKS = 40;
        private static final int GEODE_CELL_SHIFT = 2;
        private static final int TORCH_LIGHT = 14;
        private static final Direction[] SIDES = Direction.values();
        private static final int AMETHYST = 0;
        private static final int KELP = 1;
        private static final int CAVE_VINES = 2;
        private static final int VINES = 3;
        private static final int BAMBOO = 4;
        private static final int COCOA = 5;
        private static final int BEE_NEST = 6;
        private static final int GROWTH_KINDS = 7;
        private static final int GROWN = 1;
        private static final int UNGROWN = -1;
        private static final int NO_SIGN = 0;
        private static final int BAMBOO_GROWTH_LIGHT = 9;
        private static final String DONUT_BRAND = "DonutFolia";
        private static final int STYLE_VOTES = 3;



        @SuppressWarnings("unchecked")
        private final Setting<Boolean>[] growthSigns = new Setting[]{null, osGrowthKelp, osGrowthCaveVines, osGrowthVines, osGrowthBamboo, osGrowthCocoa, osGrowthBeeNests};




        private final ChunkAreas chunkAreas = new ChunkAreas();
        private final ChunkOverlay chunkOverlay = new ChunkOverlay();
        private final ChunkAreas minedAreas = new ChunkAreas();
        private final ChunkOverlay minedOverlay = new ChunkOverlay();
        private final GeodeGlowScan glow = new GeodeGlowScan();
        private final ServerBlockLight serverLight = new ServerBlockLight();
        private int darkVotes;
        private int glowVotes;
        private final Long2IntOpenHashMap[] heat = perKind();
        private final Long2IntOpenHashMap[] vetoes = perKind();
        private final Long2ObjectOpenHashMap<int[]> chunkGrown = new Long2ObjectOpenHashMap();
        private final Long2IntOpenHashMap chunkUngrown = new Long2IntOpenHashMap();
        private final Long2BooleanOpenHashMap chunkHasPacket = new Long2BooleanOpenHashMap();
        private final LongOpenHashSet scannedChunks = new LongOpenHashSet();
        private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        private final LongOpenHashSet queued = new LongOpenHashSet();
        private final LongOpenHashSet lightDirty = new LongOpenHashSet();
        private final Long2IntOpenHashMap waitingSince = new Long2IntOpenHashMap();
        private final Long2IntOpenHashMap bestLightClusters = new Long2IntOpenHashMap();
        private final Long2IntOpenHashMap bestLightBuds = new Long2IntOpenHashMap();
        private final LongOpenHashSet geodeChunks = new LongOpenHashSet();
        private Long2IntOpenHashMap visible = new Long2IntOpenHashMap();
        private boolean visibleDirty = true;
        private int visibleAge;
        private ClientWorld lastLevel;
        private int appliedRadius;
        private final Long2ObjectOpenHashMap<SusEngine.GeodeSlice> geodeSlices = new Long2ObjectOpenHashMap();
        private final Long2IntOpenHashMap geodeWaiting = new Long2IntOpenHashMap();
        private final Long2IntOpenHashMap geodeScanTicks = new Long2IntOpenHashMap();
        private List<SusEngine.GeodeCluster> geodeClusters = List.of();
        private boolean geodeClustersDirty;
        private LongOpenHashSet minedChunks = new LongOpenHashSet();
        private int minedAge;
        private int ticks;



        private static Long2IntOpenHashMap[] perKind() {
            Long2IntOpenHashMap[] maps = new Long2IntOpenHashMap[7];

            for (int kind = 0; kind < 7; kind++) {
                maps[kind] = new Long2IntOpenHashMap();
            }

            return maps;
        }

        private int countedKinds() {
            int kinds = 1;

            for (int kind = 0; kind < 7; kind++) {
                if (this.growthSigns[kind] != null && this.growthSigns[kind].get()) {
                    kinds |= 1 << kind;
                }
            }

            return kinds;
        }

        void rescan() {
            this.clearAll();
            this.queueLoadedChunks();
        }

        void restartGeodes() {
            this.clearGeodes();
            if (osDetectMined.get()) {
                this.queueLoadedChunks();
            }
        }

            void onEnable() {
            this.clearAll();
            this.resetLight();
            this.lastLevel = MinecraftClient.getInstance().world;
            this.queueLoadedChunks();
        }

            void onDisable() {
            this.clearAll();
            this.resetLight();
            this.lastLevel = null;
        }

        private void resetLight() {
            this.serverLight.clear();
            this.darkVotes = 0;
            this.glowVotes = 0;
        }

        private void clearAll() {
            for (int kind = 0; kind < 7; kind++) {
                this.heat[kind].clear();
                this.vetoes[kind].clear();
            }

            this.chunkGrown.clear();
            this.chunkUngrown.clear();
            this.chunkHasPacket.clear();
            this.scannedChunks.clear();
            this.queue.clear();
            this.queued.clear();
            this.lightDirty.clear();
            this.waitingSince.clear();
            this.bestLightClusters.clear();
            this.bestLightBuds.clear();
            this.geodeChunks.clear();
            this.visible = new Long2IntOpenHashMap();
            this.visibleDirty = true;
            this.appliedRadius = osSpreadRadius.get().intValue();
            this.clearGeodes();
        }

        private void clearGeodes() {
            this.geodeSlices.clear();
            this.geodeWaiting.clear();
            this.geodeScanTicks.clear();
            this.geodeClusters = List.of();
            this.geodeClustersDirty = false;
            this.minedChunks = new LongOpenHashSet();
            this.minedAge = 0;
        }

        private void queueLoadedChunks() {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.world != null && mc.player != null) {
                int radius = mc.options.getViewDistance().getValue() + 1;
                ChunkPos center = mc.player.getChunkPos();

                for (int x = center.x - radius; x <= center.x + radius; x++) {
                    for (int z = center.z - radius; z <= center.z + radius; z++) {
                        if (LevelUtil.isLoaded(mc.world, x, z)) {
                            this.enqueue(ChunkPos.toLong(x, z));
                        }
                    }
                }
            }
        }

        private void enqueue(long key) {
            if (this.queued.add(key)) {
                this.queue.enqueue(key);
            }
        }
        void onPacketApplied(net.minecraft.network.packet.Packet<?> incoming) {
            ClientWorld level = MinecraftClient.getInstance().world;
            if (incoming instanceof ChunkDataS2CPacket chunk) {
                if (level != null) {
                    this.serverLight.onChunk(level, chunk.getChunkX(), chunk.getChunkZ(), chunk.getLightData());
                }

                this.enqueue(ChunkPos.toLong(chunk.getChunkX(), chunk.getChunkZ()));
                this.markLightDirty(chunk.getChunkX(), chunk.getChunkZ());
            } else if (incoming instanceof LightUpdateS2CPacket light) {
                if (level != null) {
                    this.serverLight.onLight(level, light.getChunkX(), light.getChunkZ(), light.getData());
                }

                this.markLightDirty(light.getChunkX(), light.getChunkZ());
            }
        }
        void onBlockUpdate(BlockUpdateEvent event) {
            this.serverLight.onBlockChanged(event.pos);
        }

        private void markLightDirty(int chunkX, int chunkZ) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    long key = ChunkPos.toLong(chunkX + dx, chunkZ + dz);
                    if (this.geodeChunks.contains(key) || !this.scannedChunks.contains(key)) {
                        this.lightDirty.add(key);
                    }
                }
            }
        }
        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientWorld level = mc.world;
            if (level != this.lastLevel) {
                this.clearAll();
                this.resetLight();
                this.lastLevel = level;
                this.queueLoadedChunks();
            }

            if (level != null) {
                this.ticks++;
                if (osSpreadRadius.get().intValue() != this.appliedRadius) {
                    this.clearAll();
                    this.queueLoadedChunks();
                }

                if (this.ticks % 1200 == 0) {
                    this.lightDirty.clear();
                    this.queueLoadedChunks();
                } else if (this.ticks % 20 == 0 && !this.lightDirty.isEmpty()) {
                    LongIterator optimized = this.lightDirty.iterator();

                    while (optimized.hasNext()) {
                        long key = (Long)optimized.next();
                        if (LevelUtil.isLoaded(level, ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key))) {
                            this.enqueue(key);
                        }
                    }

                    this.lightDirty.clear();
                }

                boolean optimized = Performance.optimizationsEnabled();
                long started = System.nanoTime();
                long deadline = optimized ? Performance.PerformanceBudget.acquire(2000000L) : started + 2000000L;

                while (!this.queue.isEmpty() && System.nanoTime() < deadline) {
                    long key = this.queue.dequeueLong();
                    this.queued.remove(key);
                    int cx = ChunkPos.getPackedX(key);
                    int cz = ChunkPos.getPackedZ(key);
                    if (!LevelUtil.isLoaded(level, cx, cz)) {
                        this.waitingSince.remove(key);
                    } else if ((osMethod.get() == OsMethod.Glow_Scan) && !this.lightSettled(level, key)) {
                        this.lightDirty.add(key);
                    } else {
                        this.waitingSince.remove(key);
                        this.updateChunk(key, level.getChunk(cx, cz), level);
                        this.scannedChunks.add(key);
                        this.visibleDirty = true;
                    }
                }

                if (optimized) {
                    Performance.PerformanceBudget.record(started);
                }

                this.visibleAge++;
                if (this.visibleDirty && this.visibleAge >= 5 || this.visibleAge >= 20) {
                    this.visible = this.computeVisible(level);
                    this.visibleDirty = false;
                    this.visibleAge = 0;
                }

                if (this.ticks % 200 == 0) {
                    this.pruneFar(MinecraftClient.getInstance());
                }

                if (osDetectMined.get() && ++this.minedAge >= 20) {
                    this.minedChunks = this.computeMined(level);
                    this.minedAge = 0;
                }
            }
        }

        private boolean lightSettled(ClientWorld level, long key) {
            if (!this.waitingSince.containsKey(key)) {
                this.waitingSince.put(key, this.ticks);
            }

            if (this.ticks - this.waitingSince.get(key) >= 200) {
                return true;
            } else {
                LightingProvider engine = level.getLightingProvider();
                if (engine.hasUpdates()) {
                    return false;
                } else {
                    int cx = ChunkPos.getPackedX(key);
                    int cz = ChunkPos.getPackedZ(key);

                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            if (!LevelUtil.isLoaded(level, cx + dx, cz + dz)) {
                                return false;
                            }

                            if (!engine.isLightingEnabled(ChunkSectionPos.withZeroY(cx + dx, cz + dz))) {
                                return false;
                            }
                        }
                    }

                    return true;
                }
            }
        }

        private void pruneFar(MinecraftClient mc) {
            if (mc.player != null) {
                int reach = mc.options.getClampedViewDistance() + 2 * osSpreadRadius.get().intValue() + 4;
                int px = mc.player.getBlockX() >> 4;
                int pz = mc.player.getBlockZ() >> 4;
                LongArrayList far = new LongArrayList();
                LongIterator i = this.scannedChunks.iterator();

                while (i.hasNext()) {
                    long key = (Long)i.next();
                    if (Math.max(Math.abs(ChunkPos.getPackedX(key) - px), Math.abs(ChunkPos.getPackedZ(key) - pz)) > reach) {
                        far.add(key);
                    }
                }

                for (int ix = 0; ix < far.size(); ix++) {
                    this.forget(far.getLong(ix));
                }

                if (!far.isEmpty()) {
                    this.visibleDirty = true;
                }

                if (mc.world != null) {
                    this.serverLight.forgetUnloaded(mc.world);
                }
            }
        }

        private void forget(long key) {
            int r = osSpreadRadius.get().intValue();
            int cx = ChunkPos.getPackedX(key);
            int cz = ChunkPos.getPackedZ(key);
            this.withdraw(cx, cz, r, (int[])this.chunkGrown.remove(key), this.chunkUngrown.remove(key));
            this.chunkHasPacket.remove(key);
            this.scannedChunks.remove(key);
            this.bestLightClusters.remove(key);
            this.bestLightBuds.remove(key);
            this.geodeChunks.remove(key);
            this.waitingSince.remove(key);
            this.lightDirty.remove(key);
        }

        private void updateChunk(long key, WorldChunk chunk, ClientWorld level) {
            int r = osSpreadRadius.get().intValue();
            int cx = ChunkPos.getPackedX(key);
            int cz = ChunkPos.getPackedZ(key);
            this.withdraw(cx, cz, r, (int[])this.chunkGrown.remove(key), this.chunkUngrown.remove(key));
            this.chunkHasPacket.put(key, hasBlocksInRange(chunk, -16, 30));
            if (hasLining(chunk)) {
                this.geodeChunks.add(key);
            } else {
                this.geodeChunks.remove(key);
            }

            SusEngine.ChunkScore raw = this.scoreChunk(chunk, level);
            int bestClusters = this.bestLightClusters.get(key);
            int bestBuds = this.bestLightBuds.get(key);
            if (raw.lightClusters() > bestClusters || raw.lightClusters() == bestClusters && raw.lightBuds() > bestBuds) {
                bestClusters = raw.lightClusters();
                bestBuds = raw.lightBuds();
                this.bestLightClusters.put(key, bestClusters);
                this.bestLightBuds.put(key, bestBuds);
            }

            int[] grown = raw.grown();
            grown[0] += bestClusters;
            int ungrown = bestBuds > 0 ? raw.ungrown() | 1 : raw.ungrown();
            this.chunkGrown.put(key, grown);
            this.chunkUngrown.put(key, ungrown);
            this.spread(cx, cz, r, grown, ungrown);
            if (osDetectMined.get()) {
                this.collectGeode(key, chunk, level);
            }
        }

        private void spread(int cx, int cz, int r, int[] grown, int ungrown) {
            for (int kind = 0; kind < 7; kind++) {
                Long2IntOpenHashMap kindHeat = this.heat[kind];
                Long2IntOpenHashMap kindVetoes = this.vetoes[kind];
                int amount = grown[kind];
                if (amount > 0) {
                    forArea(cx, cz, r, area -> kindHeat.addTo(area, amount));
                }

                if ((ungrown & 1 << kind) != 0) {
                    forArea(cx, cz, r, area -> kindVetoes.addTo(area, 1));
                }
            }
        }

        private void withdraw(int cx, int cz, int r, int[] grown, int ungrown) {
            for (int kind = 0; kind < 7; kind++) {
                Long2IntOpenHashMap kindHeat = this.heat[kind];
                Long2IntOpenHashMap kindVetoes = this.vetoes[kind];
                int amount = grown == null ? 0 : grown[kind];
                if (amount > 0) {
                    forArea(cx, cz, r, area -> subtract(kindHeat, area, amount));
                }

                if ((ungrown & 1 << kind) != 0) {
                    forArea(cx, cz, r, area -> subtract(kindVetoes, area, 1));
                }
            }
        }

        private static void forArea(int cx, int cz, int r, LongConsumer action) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    action.accept(ChunkPos.toLong(cx + dx, cz + dz));
                }
            }
        }

        private static void subtract(Long2IntOpenHashMap map, long key, int amount) {
            int left = map.get(key) - amount;
            if (left > 0) {
                map.put(key, left);
            } else {
                map.remove(key);
            }
        }

        private static boolean hasLining(WorldChunk chunk) {
            for (ChunkSection section : chunk.getSectionArray()) {
                if (section != null && !section.isEmpty() && section.hasAny(SusEngine::isLining)) {
                    return true;
                }
            }

            return false;
        }

        private static boolean hasBlocksInRange(WorldChunk chunk, int minY, int maxY) {
            ChunkSection[] sections = chunk.getSectionArray();
            int minSectionY = chunk.getBottomSectionCoord();

            for (int i = 0; i < sections.length; i++) {
                ChunkSection section = sections[i];
                if (section != null && !section.isEmpty()) {
                    int baseY = minSectionY + i << 4;
                    if (baseY + 15 >= minY && baseY <= maxY) {
                        for (int y = 0; y < 16; y++) {
                            int worldY = baseY + y;
                            if (worldY >= minY && worldY <= maxY) {
                                for (int x = 0; x < 16; x++) {
                                    for (int z = 0; z < 16; z++) {
                                        if (!section.getBlockState(x, y, z).isAir()) {
                                            return true;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            return false;
        }

        private SusEngine.ChunkScore scoreChunk(WorldChunk chunk, ClientWorld level) {
            int[] grown = new int[7];
            if ((osMethod.get() == OsMethod.Glow_Scan)) {
                grown[0] = this.glow.scan(level, chunk, null) / 12;
                return new SusEngine.ChunkScore(grown, 0, 0, 0);
            } else {
                ChunkSection[] sections = chunk.getSectionArray();
                int minSectionY = chunk.getBottomSectionCoord();
                ChunkPos pos = chunk.getPos();
                int counted = this.countedKinds();
                int ungrown = 0;
                Mutable cursor = new Mutable();

                for (int i = 0; i < sections.length; i++) {
                    ChunkSection section = sections[i];
                    if (section != null && !section.isEmpty() && section.hasAny(statex -> isCounted(statex, counted))) {
                        int baseY = minSectionY + i << 4;

                        for (int x = 0; x < 16; x++) {
                            for (int y = 0; y < 16; y++) {
                                for (int z = 0; z < 16; z++) {
                                    BlockState state = section.getBlockState(x, y, z);
                                    int kind = growthKind(state);
                                    if (kind >= 0 && (counted & 1 << kind) != 0) {
                                        cursor.set(pos.getStartX() + x, baseY + y, pos.getStartZ() + z);
                                        int sign = readSign(level, cursor, state, kind);
                                        if (sign == 1) {
                                            grown[kind]++;
                                        } else if (sign == -1) {
                                            ungrown |= 1 << kind;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HiddenAmethyst.Reading hidden = HiddenAmethyst.read(level, chunk, this.serverLight, this.hiddenSolids());
                this.darkVotes = this.darkVotes + hidden.darkVotes();
                this.glowVotes = this.glowVotes + hidden.glowVotes();
                return new SusEngine.ChunkScore(grown, ungrown, hidden.clusters(), hidden.buds());
            }
        }

        private Boolean hiddenSolids() {
            if (onDonut()) {
                return Boolean.TRUE;
            } else if (this.darkVotes >= 3 && this.darkVotes > this.glowVotes) {
                return Boolean.TRUE;
            } else {
                return this.glowVotes >= 3 && this.glowVotes > this.darkVotes ? Boolean.FALSE : null;
            }
        }

        private static boolean onDonut() {
            ClientPlayNetworkHandler connection = MinecraftClient.getInstance().getNetworkHandler();
            String brand = connection == null ? null : connection.getBrand();
            return brand != null && brand.contains("DonutFolia");
        }

        private static boolean isCounted(BlockState state, int counted) {
            int kind = growthKind(state);
            return kind >= 0 && (counted & 1 << kind) != 0;
        }

        private static int growthKind(BlockState state) {
            Block block = state.getBlock();
            if (block == Blocks.AMETHYST_CLUSTER || isBud(state)) {
                return 0;
            } else if (block == Blocks.KELP) {
                return 1;
            } else if (block == Blocks.CAVE_VINES) {
                return 2;
            } else if (block == Blocks.VINE) {
                return 3;
            } else if (block == Blocks.BAMBOO) {
                return 4;
            } else if (block == Blocks.COCOA) {
                return 5;
            } else {
                return block == Blocks.BEE_NEST ? 6 : -1;
            }
        }

        private static int readSign(ClientWorld level, Mutable at, BlockState state, int kind) {
            return switch (kind) {
                case 0 -> {
                    if (state.isOf(Blocks.AMETHYST_CLUSTER)) {
                        yield 1;
                    } else if (!state.contains(Properties.FACING)) {
                        yield 0;
                    } else {
                        Direction facing = state.get(Properties.FACING);
                        yield level.getBlockState(at.move(facing.getOpposite())).isOf(Blocks.BUDDING_AMETHYST) ? -1 : 1;
                    }
                }
                case 1 -> state.get(Properties.AGE_25) != 25 && level.getBlockState(at.move(Direction.UP)).isOf(Blocks.WATER) ? -1 : 1;
                case 2 -> state.get(Properties.AGE_25) != 25 && level.getBlockState(at.move(Direction.DOWN)).isAir() ? -1 : 1;
                case 3 -> {
                    BlockState below = level.getBlockState(at.move(Direction.DOWN));
                    yield below.isOf(Blocks.VINE) ? 0 : (!below.isAir() ? 1 : (hangsFromSide(state) ? -1 : 1));
                }
                case 4 -> bambooSign(level, at, state);
                case 5 -> state.get(Properties.AGE_2) == 2 ? 1 : -1;
                case 6 -> state.get(BeehiveBlock.HONEY_LEVEL) == 5 ? 1 : -1;
                default -> 0;
            };
        }

        private static boolean hangsFromSide(BlockState vine) {
            return vine.get(Properties.NORTH) || vine.get(Properties.EAST) || vine.get(Properties.SOUTH) || vine.get(Properties.WEST);
        }

        private static int bambooSign(ClientWorld level, Mutable at, BlockState state) {
            int x = at.getX();
            int y = at.getY();
            int z = at.getZ();
            BlockState above = level.getBlockState(at.move(Direction.UP));
            if (above.isOf(Blocks.BAMBOO)) {
                return 0;
            } else if (state.get(Properties.STAGE) == 1) {
                return 1;
            } else if (above.isAir() && level.getBaseLightLevel(at, 0) >= 9) {
                int height = 1;

                while (height < 16 && level.getBlockState(at.set(x, y - height, z)).isOf(Blocks.BAMBOO)) {
                    height++;
                }

                return height < 16 ? -1 : 0;
            } else {
                return 0;
            }
        }

        private void collectGeode(long key, WorldChunk chunk, ClientWorld level) {
            this.geodeScanTicks.put(key, this.ticks);
            if (this.geodeSlices.remove(key) != null) {
                this.geodeClustersDirty = true;
            }

            this.geodeWaiting.remove(key);
            int cx = ChunkPos.getPackedX(key);
            int cz = ChunkPos.getPackedZ(key);

            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    long near = ChunkPos.toLong(cx + dx, cz + dz);
                    if ((dx != 0 || dz != 0) && (this.geodeWaiting.get(near) & waitBit(-dx, -dz)) != 0) {
                        this.enqueue(near);
                    }
                }
            }

            if (LevelUtil.isOverworld(level)) {
                ChunkSection[] sections = chunk.getSectionArray();
                int minSectionY = chunk.getBottomSectionCoord();
                int minX = cx << 4;
                int minZ = cz << 4;
                LongArrayList lining = new LongArrayList();
                LongArrayList budding = new LongArrayList();
                Mutable cursor = new Mutable();
                int waiting = 0;

                for (int i = 0; i < sections.length; i++) {
                    int baseY = minSectionY + i << 4;
                    if (baseY > 47) {
                        break;
                    }

                    ChunkSection section = sections[i];
                    if (section != null && !section.isEmpty() && section.hasAny(SusEngine::isLining)) {
                        for (int y = 0; y < 16; y++) {
                            for (int z = 0; z < 16; z++) {
                                for (int x = 0; x < 16; x++) {
                                    BlockState state = section.getBlockState(x, y, z);
                                    if (isLining(state)) {
                                        int wx = minX + x;
                                        int wy = baseY + y;
                                        int wz = minZ + z;
                                        boolean exposed = false;
                                        int missing = 0;

                                        for (Direction side : SIDES) {
                                            int nx = wx + side.getOffsetX();
                                            int ny = wy + side.getOffsetY();
                                            int nz = wz + side.getOffsetZ();
                                            if (!level.isOutOfHeightLimit(ny)) {
                                                int ncx = nx >> 4;
                                                int ncz = nz >> 4;
                                                boolean inside = ncx == cx && ncz == cz;
                                                if (!inside && !LevelUtil.isLoaded(level, ncx, ncz)) {
                                                    missing |= waitBit(ncx - cx, ncz - cz);
                                                } else {
                                                    cursor.set(nx, ny, nz);
                                                    if (isOpen(inside ? chunk.getBlockState(cursor) : level.getBlockState(cursor))) {
                                                        exposed = true;
                                                        break;
                                                    }
                                                }
                                            }
                                        }

                                        if (!exposed) {
                                            waiting |= missing;
                                        } else {
                                            long packed = BlockPos.asLong(wx, wy, wz);
                                            lining.add(packed);
                                            if (state.isOf(Blocks.BUDDING_AMETHYST)) {
                                                budding.add(packed);
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (waiting != 0) {
                    this.geodeWaiting.put(key, waiting);
                }

                if (!lining.isEmpty()) {
                    this.geodeSlices.put(key, new SusEngine.GeodeSlice(lining.toLongArray(), budding.toLongArray()));
                    this.geodeClustersDirty = true;
                }
            }
        }

        private static int waitBit(int dx, int dz) {
            return 1 << (dx + 1) * 3 + dz + 1;
        }

        private LongOpenHashSet computeMined(ClientWorld level) {
            if (this.geodeSlices.keySet().removeIf(key -> !LevelUtil.isLoaded(level, ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key)))) {
                this.geodeClustersDirty = true;
            }

            this.geodeWaiting.keySet().removeIf(key -> !LevelUtil.isLoaded(level, ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key)));
            this.geodeScanTicks.keySet().removeIf(key -> !LevelUtil.isLoaded(level, ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key)));
            if (this.geodeClustersDirty) {
                this.geodeClusters = this.clusterGeodes();
                this.geodeClustersDirty = false;
            }

            LongOpenHashSet mined = new LongOpenHashSet();

            for (SusEngine.GeodeCluster cluster : this.geodeClusters) {
                boolean large = cluster.budding() > 0 ? cluster.budding() >= 10 : cluster.lining().length >= 160;
                if (large && this.settled(level, cluster) && unlit(level, cluster.lining())) {
                    mined.add(cluster.chunk());
                }
            }

            return mined;
        }

        private List<SusEngine.GeodeCluster> clusterGeodes() {
            Long2ObjectOpenHashMap<LongArrayList> cells = new Long2ObjectOpenHashMap();
            LongOpenHashSet budding = new LongOpenHashSet();
            ObjectIterator clusters = this.geodeSlices.values().iterator();

            while (clusters.hasNext()) {
                SusEngine.GeodeSlice slice = (SusEngine.GeodeSlice)clusters.next();

                for (long packed : slice.lining()) {
                    long cell = BlockPos.asLong(BlockPos.unpackLongX(packed) >> 2, BlockPos.unpackLongY(packed) >> 2, BlockPos.unpackLongZ(packed) >> 2);
                    LongArrayList members = (LongArrayList)cells.get(cell);
                    if (members == null) {
                        cells.put(cell, members = new LongArrayList());
                    }

                    members.add(packed);
                }

                for (long packed : slice.budding()) {
                    budding.add(packed);
                }
            }

            List<SusEngine.GeodeCluster> clustersx = new ArrayList<>();
            LongOpenHashSet seen = new LongOpenHashSet();
            LongArrayFIFOQueue frontier = new LongArrayFIFOQueue();
            LongIterator var25 = cells.keySet().iterator();

            while (var25.hasNext()) {
                long start = (Long)var25.next();
                if (seen.add(start)) {
                    LongArrayList lining = new LongArrayList();
                    frontier.enqueue(start);

                    while (!frontier.isEmpty()) {
                        long cell = frontier.dequeueLong();
                        lining.addAll((LongList)cells.get(cell));
                        int x = BlockPos.unpackLongX(cell);
                        int y = BlockPos.unpackLongY(cell);
                        int z = BlockPos.unpackLongZ(cell);

                        for (int dx = -1; dx <= 1; dx++) {
                            for (int dy = -1; dy <= 1; dy++) {
                                for (int dz = -1; dz <= 1; dz++) {
                                    long next = BlockPos.asLong(x + dx, y + dy, z + dz);
                                    if (cells.containsKey(next) && seen.add(next)) {
                                        frontier.enqueue(next);
                                    }
                                }
                            }
                        }
                    }

                    clustersx.add(toCluster(lining.toLongArray(), budding));
                }
            }

            return clustersx;
        }

        private static SusEngine.GeodeCluster toCluster(long[] lining, LongOpenHashSet budding) {
            int count = 0;
            int minX = Integer.MAX_VALUE;
            int minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            int maxZ = Integer.MIN_VALUE;
            long sumX = 0L;
            long sumZ = 0L;

            for (long packed : lining) {
                if (budding.contains(packed)) {
                    count++;
                }

                int x = BlockPos.unpackLongX(packed);
                int z = BlockPos.unpackLongZ(packed);
                minX = Math.min(minX, x);
                minZ = Math.min(minZ, z);
                maxX = Math.max(maxX, x);
                maxZ = Math.max(maxZ, z);
                sumX += x;
                sumZ += z;
            }

            int centerX = (int)Math.floorDiv(sumX, lining.length);
            int centerZ = (int)Math.floorDiv(sumZ, lining.length);
            return new SusEngine.GeodeCluster(lining, count, minX, minZ, maxX, maxZ, ChunkPos.toLong(centerX >> 4, centerZ >> 4));
        }

        private boolean settled(ClientWorld level, SusEngine.GeodeCluster cluster) {
            for (int cx = cluster.minX() - 1 >> 4; cx <= cluster.maxX() + 1 >> 4; cx++) {
                for (int cz = cluster.minZ() - 1 >> 4; cz <= cluster.maxZ() + 1 >> 4; cz++) {
                    long key = ChunkPos.toLong(cx, cz);
                    if (!LevelUtil.isLoaded(level, cx, cz) || !this.geodeScanTicks.containsKey(key)) {
                        return false;
                    }

                    if (this.ticks - this.geodeScanTicks.get(key) < 40) {
                        return false;
                    }
                }
            }

            return true;
        }

        private static boolean unlit(ClientWorld level, long[] lining) {
            Mutable cursor = new Mutable();
            Long2IntOpenHashMap peaks = new Long2IntOpenHashMap();

            for (long packed : lining) {
                int x = BlockPos.unpackLongX(packed);
                int y = BlockPos.unpackLongY(packed);
                int z = BlockPos.unpackLongZ(packed);

                for (Direction side : SIDES) {
                    cursor.set(x + side.getOffsetX(), y + side.getOffsetY(), z + side.getOffsetZ());
                    if (isAmethystGrowth(level.getBlockState(cursor))) {
                        return false;
                    }

                    int light = level.getLightLevel(LightType.BLOCK, cursor);
                    if (light > 0 && sourceLight(level, cursor, light, peaks) != 14) {
                        return false;
                    }
                }
            }

            return true;
        }

        private static int sourceLight(ClientWorld level, BlockPos start, int light, Long2IntOpenHashMap peaks) {
            LongArrayList path = new LongArrayList();
            Mutable at = start.mutableCopy();
            Mutable probe = new Mutable();

            int peak;
            while (true) {
                long key = at.asLong();
                if (peaks.containsKey(key)) {
                    peak = peaks.get(key);
                    break;
                }

                path.add(key);
                Direction uphill = null;
                int best = light;

                for (Direction side : SIDES) {
                    int value = level.getLightLevel(LightType.BLOCK, probe.set(at, side));
                    if (value > best) {
                        best = value;
                        uphill = side;
                    }
                }

                if (uphill == null) {
                    peak = light;
                    break;
                }

                at.move(uphill);
                light = best;
            }

            for (int i = 0; i < path.size(); i++) {
                peaks.put(path.getLong(i), peak);
            }

            return peak;
        }

        private static boolean isLining(BlockState state) {
            return state.isOf(Blocks.AMETHYST_BLOCK) || state.isOf(Blocks.BUDDING_AMETHYST);
        }

        private static boolean isOpen(BlockState state) {
            return BuddingAmethystBlock.canGrowIn(state) || isAmethystGrowth(state);
        }

        private static boolean isBud(BlockState state) {
            Block block = state.getBlock();
            return block == Blocks.SMALL_AMETHYST_BUD || block == Blocks.MEDIUM_AMETHYST_BUD || block == Blocks.LARGE_AMETHYST_BUD;
        }

        private static boolean isAmethystGrowth(BlockState state) {
            return state.isOf(Blocks.AMETHYST_CLUSTER) || isBud(state);
        }

        private Long2IntOpenHashMap computeVisible(ClientWorld level) {
            Long2IntOpenHashMap total = new Long2IntOpenHashMap();

            for (int kind = 0; kind < 7; kind++) {
                Long2IntOpenHashMap kindVetoes = this.vetoes[kind];
                ObjectIterator reach = this.heat[kind].long2IntEntrySet().iterator();

                while (reach.hasNext()) {
                    Entry entry = (Entry)reach.next();
                    if (!kindVetoes.containsKey(entry.getLongKey())) {
                        total.addTo(entry.getLongKey(), entry.getIntValue());
                    }
                }
            }

            Long2IntOpenHashMap eligible = new Long2IntOpenHashMap();
            ObjectIterator var14 = total.long2IntEntrySet().iterator();

            while (var14.hasNext()) {
                Entry entry = (Entry)var14.next();
                long key = entry.getLongKey();
                int cx = ChunkPos.getPackedX(key);
                int cz = ChunkPos.getPackedZ(key);
                if (LevelUtil.isLoaded(level, cx, cz) && this.scannedNeighbours(cx, cz) >= 3) {
                    eligible.put(key, entry.getIntValue());
                }
            }

            int withPacket = osSensitivity.get().intValue();
            int reach = this.appliedRadius;
            Long2IntOpenHashMap kept = new Long2IntOpenHashMap();
            ObjectIterator var7 = eligible.long2IntEntrySet().iterator();

            while (var7.hasNext()) {
                Entry entry = (Entry)var7.next();
                long key = entry.getLongKey();
                int value = entry.getIntValue();
                boolean reached = value >= withPacket || !this.chunkHasPacket.getOrDefault(key, true) && this.amethystHeat(key) >= 1;
                if (reached && isPeak(eligible, key, value, reach)) {
                    kept.put(key, value);
                }
            }

            return kept;
        }

        private int amethystHeat(long key) {
            return this.vetoes[0].containsKey(key) ? 0 : this.heat[0].get(key);
        }

        private static boolean isPeak(Long2IntOpenHashMap field, long key, int value, int reach) {
            int cx = ChunkPos.getPackedX(key);
            int cz = ChunkPos.getPackedZ(key);

            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    if ((dx != 0 || dz != 0) && field.get(ChunkPos.toLong(cx + dx, cz + dz)) > value) {
                        return false;
                    }
                }
            }

            return true;
        }

        private int scannedNeighbours(int cx, int cz) {
            int count = 0;

            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if ((dx != 0 || dz != 0) && this.scannedChunks.contains(ChunkPos.toLong(cx + dx, cz + dz))) {
                        count++;
                    }
                }
            }

            return count;
        }

        public LongSet flaggedChunks() {
            return LongSets.unmodifiable(this.visible.keySet());
        }
        void onRender3D(meteordevelopment.meteorclient.events.render.Render3DEvent event) {
            if (MinecraftClient.getInstance().world != null) {
                this.chunkOverlay.draw(this.visible.keySet(), osChunkColor.get().getPacked(), event.tickDelta);
                if (osTracers.get()) {
                    this.chunkAreas.drawTracers(event.renderer, this.visible.keySet(), 63.0, ColorHelper.fullAlpha(osChunkColor.get().getPacked()));
                }

                this.minedOverlay.draw(this.minedChunks, osMinedColor.get().getPacked(), event.tickDelta);
                if (osTracers.get()) {
                    this.minedAreas.drawTracers(event.renderer, this.minedChunks, 63.0, ColorHelper.fullAlpha(osMinedColor.get().getPacked()));
                }
            }
        }
        private record ChunkScore(int[] grown, int ungrown, int lightClusters, int lightBuds) {
        }
        private record GeodeCluster(long[] lining, int budding, int minX, int minZ, int maxX, int maxZ, long chunk) {
        }
        private record GeodeSlice(long[] lining, long[] budding) {
        }
    }

    /** Better sus chunk: marks chunks no player has been near, because natural growth there is overdue; areas with overdue growth rule themselves out. */
    private final class BetterSusChunk {
        private static final String DONUT_BRAND = "DonutFolia";
        private static final int KELP = 0;
        private static final int CAVE_VINES = 1;
        private static final int WEEPING_VINES = 2;
        private static final int BAMBOO = 3;
        private static final int SUGAR_CANE = 4;
        private static final int CACTUS = 5;
        private static final int COCOA = 6;
        private static final int BERRY = 7;
        private static final int NETHER_WART = 8;
        private static final int CROP = 9;
        private static final int STEM = 10;
        private static final int AMETHYST = 11;
        private static final int VINE = 12;
        private static final int LEAVES = 13;
        private static final int SOIL = 14;
        private static final int PROPAGULE = 15;
        private static final int EYEBLOSSOM = 16;
        private static final int SNOW = 17;
        private static final int ICE = 18;
        private static final int EVIDENCE_KINDS = 19;
        private static final int GROWTH_LIGHT = 9;
        private static final int FULL_LIGHT = 15;
        private static final int MELT_LIGHT = 10;
        private static final int BAMBOO_LIMIT = 16;
        private static final int SHORT_COLUMN = 3;
        private static final int KELP_MAX_AGE = 25;
        private static final int DAY_TICKS = 24000;
        private static final int EYEBLOSSOM_OPENS = 12600;
        private static final int EYEBLOSSOM_CLOSES = 23401;
        private static final int EYEBLOSSOM_SETTLE = 4000;
        private static final int EYEBLOSSOM_MIN = 3;
        private static final int HOLE_DEPTH = 2;
        private static final int ENCLOSED_SIDES = 3;
        private static final int REFRESH_TICKS = 20;
        private static final int LOADED_MARGIN = 3;
        private static final Direction[] DIRECTIONS = Direction.values();
        private static final int[][] SIDES = new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        private static final int FILL_ALPHA = 100;






        @SuppressWarnings("unchecked")
        private final Setting<Boolean>[] evidence = new Setting[]{bsEvKelp, bsEvCaveVines, bsEvWeepingVines, bsEvBamboo, bsEvSugarCane, bsEvCactus, bsEvCocoa, bsEvSweetBerries, bsEvNetherWart, bsEvCrops, bsEvStems, bsEvAmethyst, bsEvVines, bsEvLeaves, bsEvGrassDirt, bsEvPropagules, bsEvEyeblossoms, bsEvSnow, bsEvIce};
        private final ChunkOverlay primaryOverlay = new ChunkOverlay();
        private final Object lock = new Object();
        private final Long2ObjectOpenHashMap<BetterSusChunk.Record> records = new Long2ObjectOpenHashMap();
        private final Long2IntOpenHashMap clearCoverage = new Long2IntOpenHashMap();
        private final Long2IntOpenHashMap support = new Long2IntOpenHashMap();
        private final LongOpenHashSet scanned = new LongOpenHashSet();
        private final LongArrayList distant = new LongArrayList();
        private final Set<Long> pending = ConcurrentHashMap.newKeySet();
        private final Set<Long> kelpChunks = ConcurrentHashMap.newKeySet();
        private final Set<Long> seenKelp = ConcurrentHashMap.newKeySet();
        private volatile LongSet primary = LongSets.EMPTY_SET;
        private volatile int generation;
        private volatile boolean dirty;
        private volatile boolean[] counted = new boolean[19];
        private ExecutorService executor;
        private RegistryKey<World> worldKey;
        private int tickCounter;



        void refreshEvidence() {
            boolean custom = bsCustomEvidence.get();
            boolean[] next = new boolean[19];

            for (int i = 0; i < next.length; i++) {
                next[i] = !custom || this.evidence[i].get();
            }

            this.counted = next;
            this.dirty = true;
        }

            void onEnable() {
            this.resetState();
            this.executor = Executors.newSingleThreadExecutor(task -> {
                Thread thread = new Thread(task, "Shama Better Sus Chunk");
                thread.setDaemon(true);
                return thread;
            });
            ClientWorld level = MinecraftClient.getInstance().world;
            this.worldKey = level == null ? null : level.getRegistryKey();
            this.dirty = false;
            this.rescanLoadedChunks();
        }

            void onDisable() {
            if (this.executor != null) {
                this.executor.shutdownNow();
                this.executor = null;
            }

            this.resetState();
            this.worldKey = null;
        }

        private void resetState() {
            synchronized (this.lock) {
                this.generation++;
                this.clearCoverage.clear();
                this.support.clear();
                this.records.clear();
                this.scanned.clear();
                this.pending.clear();
                this.kelpChunks.clear();
                this.seenKelp.clear();
            }

            this.primary = LongSets.EMPTY_SET;
            this.tickCounter = 0;
        }

        private void rescanLoadedChunks() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientWorld level = mc.world;
            if ((isActive() && betterSusChunk.get()) && mc.player != null && level != null) {
                this.resetState();
                int radius = mc.options.getClampedViewDistance() + 3;
                ChunkPos center = mc.player.getChunkPos();

                for (int x = center.x - radius; x <= center.x + radius; x++) {
                    for (int z = center.z - radius; z <= center.z + radius; z++) {
                        if (level.isChunkLoaded(x, z)) {
                            this.scheduleScan(ChunkPos.toLong(x, z));
                        }
                    }
                }
            }
        }

        private void scheduleScan(long key) {
            ExecutorService worker = this.executor;
            if (worker != null && !worker.isShutdown()) {
                if (this.pending.add(key)) {
                    int expected = this.generation;
                    worker.submit(() -> this.runScan(key, expected));
                }
            }
        }

        private void runScan(long key, int expected) {
            this.pending.remove(key);
            if (expected == this.generation && (isActive() && betterSusChunk.get())) {
                ClientWorld level = MinecraftClient.getInstance().world;
                if (level != null) {
                    int cx = ChunkPos.getPackedX(key);
                    int cz = ChunkPos.getPackedZ(key);
                    if (level.isChunkLoaded(cx, cz)) {
                        WorldChunk chunk = level.getChunk(cx, cz);
                        if (chunk != null) {
                            this.rescan(level, key, chunk, expected);
                        }
                    }
                }
            }
        }

        private void rescan(ClientWorld level, long key, WorldChunk chunk, int expected) {
            BetterSusChunk.Record old = this.removeRecord(key);
            BetterSusChunk.Source fresh = this.scanChunk(level, key, chunk);
            synchronized (this.lock) {
                if (expected == this.generation) {
                    BetterSusChunk.Record merged = new BetterSusChunk.Record(
                        fresh.clears() || old != null && old.clears(),
                        bsSimDistance.get().intValue(),
                        fresh.hole() || old != null && old.hole(),
                        Math.max(fresh.weight(), old == null ? 0 : old.weight())
                    );
                    this.scanned.add(key);
                    this.records.put(key, merged);
                    if (merged.clears()) {
                        int cx = ChunkPos.getPackedX(key);
                        int cz = ChunkPos.getPackedZ(key);
                        int reach = 2 * merged.radius() + 2;

                        for (int dx = -merged.radius(); dx <= merged.radius(); dx++) {
                            for (int dz = -merged.radius(); dz <= merged.radius(); dz++) {
                                this.clearCoverage.addTo(ChunkPos.toLong(cx + dx, cz + dz), 1);
                            }
                        }

                        for (int dx = -reach; dx <= reach; dx++) {
                            for (int dz = -reach; dz <= reach; dz++) {
                                this.support.addTo(ChunkPos.toLong(cx + dx, cz + dz), merged.weight());
                            }
                        }
                    }
                }
            }
        }

        private BetterSusChunk.Record removeRecord(long key) {
            synchronized (this.lock) {
                BetterSusChunk.Record old = (BetterSusChunk.Record)this.records.remove(key);
                this.scanned.remove(key);
                if (old != null && old.clears()) {
                    int cx = ChunkPos.getPackedX(key);
                    int cz = ChunkPos.getPackedZ(key);
                    int reach = 2 * old.radius() + 2;

                    for (int dx = -old.radius(); dx <= old.radius(); dx++) {
                        for (int dz = -old.radius(); dz <= old.radius(); dz++) {
                            subtract(this.clearCoverage, ChunkPos.toLong(cx + dx, cz + dz), 1);
                        }
                    }

                    for (int dx = -reach; dx <= reach; dx++) {
                        for (int dz = -reach; dz <= reach; dz++) {
                            subtract(this.support, ChunkPos.toLong(cx + dx, cz + dz), old.weight());
                        }
                    }

                    return old;
                } else {
                    return old;
                }
            }
        }

        private static void subtract(Long2IntOpenHashMap map, long key, int amount) {
            if (map.containsKey(key)) {
                int value = map.get(key);
                if (value <= amount) {
                    map.remove(key);
                } else {
                    map.put(key, value - amount);
                }
            }
        }

        private BetterSusChunk.Source scanChunk(ClientWorld level, long key, WorldChunk chunk) {
            boolean donut = donutServer();
            boolean[] counts = this.counted;
            int count = donut && counts[0] && this.kelpChunks.contains(key) ? 1 : 0;
            BetterSusChunk.BlockReader blocks = new BetterSusChunk.BlockReader(level);
            ChunkPos pos = chunk.getPos();
            int minX = pos.getStartX();
            int minZ = pos.getStartZ();
            Boolean bloomsOpen = eyeblossomsOpen(level);
            int lateBlooms = 0;
            int settledBlooms = 0;
            ChunkSection[] sections = chunk.getSectionArray();

            for (int i = 0; i < sections.length; i++) {
                ChunkSection section = sections[i];
                if (section != null && !section.isEmpty() && section.hasAny(statex -> kindOf(statex, counts) >= 0)) {
                    int baseY = chunk.getBottomY() + (i << 4);

                    for (int y = 0; y < 16; y++) {
                        for (int z = 0; z < 16; z++) {
                            for (int x = 0; x < 16; x++) {
                                BlockState state = section.getBlockState(x, y, z);
                                int kind = kindOf(state, counts);
                                if (kind >= 0) {
                                    if (kind == 15) {
                                        if (state.get(PropaguleBlock.AGE) < 4) {
                                            count++;
                                        }
                                    } else if (kind == 16) {
                                        if (bloomsOpen != null) {
                                            if (state.isOf(Blocks.OPEN_EYEBLOSSOM) == bloomsOpen) {
                                                settledBlooms++;
                                            } else {
                                                lateBlooms++;
                                            }
                                        }
                                    } else if (owed(blocks, minX + x, baseY + y, minZ + z, state, kind, donut)) {
                                        count++;
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (settledBlooms == 0 && lateBlooms >= 3) {
                count += lateBlooms;
            }

            if ((counts[17] || counts[18]) && chunk.hasHeightmap(Type.MOTION_BLOCKING)) {
                Heightmap heightmap = chunk.getHeightmap(Type.MOTION_BLOCKING);
                int seaLevel = level.getSeaLevel();

                for (int z = 0; z < 16; z++) {
                    for (int xx = 0; xx < 16; xx++) {
                        int y = heightmap.get(xx, z);
                        if (surfaceOwed(level, blocks, minX + xx, y, minZ + z, seaLevel, donut, counts)) {
                            count++;
                        }
                    }
                }
            }

            boolean hole = bsHoleFilter.get() && hasHole(level, pos);
            return new BetterSusChunk.Source(count > 0, hole, count);
        }

        private static int kindOf(BlockState state, boolean[] counts) {
            int kind = classify(state);
            return kind >= 0 && counts[kind] ? kind : -1;
        }

        private static int classify(BlockState state) {
            Block block = state.getBlock();
            if (block == Blocks.KELP) {
                return 0;
            } else if (block == Blocks.CAVE_VINES) {
                return 1;
            } else if (block == Blocks.WEEPING_VINES) {
                return 2;
            } else if (block == Blocks.BAMBOO) {
                return 3;
            } else if (block == Blocks.SUGAR_CANE) {
                return 4;
            } else if (block == Blocks.CACTUS) {
                return 5;
            } else if (block == Blocks.COCOA) {
                return 6;
            } else if (block == Blocks.SWEET_BERRY_BUSH) {
                return 7;
            } else if (block == Blocks.NETHER_WART) {
                return 8;
            } else if (block == Blocks.PUMPKIN_STEM || block == Blocks.MELON_STEM) {
                return 10;
            } else if (block == Blocks.VINE) {
                return 12;
            } else if (block == Blocks.BUDDING_AMETHYST || block == Blocks.AMETHYST_CLUSTER || isBud(state)) {
                return 11;
            } else if (block == Blocks.MANGROVE_PROPAGULE) {
                return state.get(PropaguleBlock.HANGING) ? 15 : -1;
            } else if (block == Blocks.OPEN_EYEBLOSSOM || block == Blocks.CLOSED_EYEBLOSSOM) {
                return 16;
            } else if (block instanceof CropBlock) {
                return 9;
            } else if (block instanceof LeavesBlock) {
                return 13;
            } else {
                return !isGrass(state) && !state.isOf(Blocks.DIRT) ? -1 : 14;
            }
        }

        private static Boolean eyeblossomsOpen(ClientWorld level) {
            if (level.getRegistryKey() == World.OVERWORLD && !level.getDimension().hasFixedTime()) {
                int time = Math.floorMod(level.getTimeOfDay(), 24000);
                boolean open = time >= 12600 && time < 23401;
                int since = open ? time - 12600 : Math.floorMod(time - 23401, 24000);
                return since >= 4000 ? open : null;
            } else {
                return null;
            }
        }

        private static boolean owed(BetterSusChunk.BlockReader blocks, int x, int y, int z, BlockState state, int kind, boolean donut) {
            if (kind == 14) {
                return soilOwed(blocks, x, y, z, state);
            } else {
                if (donut) {
                    if (kind == 0) {
                        return blocks.state(x, y + 1, z).isOf(Blocks.WATER) && column(blocks, x, y, z, Blocks.KELP_PLANT, 3) < 3;
                    }

                    if (kind == 11) {
                        return isBud(state);
                    }

                    if (kind == 1) {
                        return false;
                    }
                }

                return growthOwed(blocks, x, y, z, state);
            }
        }

        private static boolean growthOwed(BetterSusChunk.BlockReader blocks, int x, int y, int z, BlockState state) {
            Block block = state.getBlock();
            if (block == Blocks.KELP) {
                return state.get(Properties.AGE_25) < 25 && blocks.state(x, y + 1, z).isOf(Blocks.WATER);
            } else if (block == Blocks.CAVE_VINES || block == Blocks.WEEPING_VINES) {
                return state.get(Properties.AGE_25) < 25 && blocks.state(x, y - 1, z).isAir();
            } else if (block == Blocks.BAMBOO) {
                return state.get(Properties.STAGE) == 0
                    && blocks.state(x, y + 1, z).isAir()
                    && bambooBelow(blocks, x, y, z) + 1 < 16
                    && blocks.light(x, y + 1, z) >= 9;
            } else if (block == Blocks.SUGAR_CANE) {
                return blocks.state(x, y + 1, z).isAir() && column(blocks, x, y, z, Blocks.SUGAR_CANE, 3) < 3;
            } else if (block == Blocks.CACTUS) {
                return blocks.state(x, y + 1, z).isAir() && (state.get(Properties.AGE_15) < 15 || column(blocks, x, y, z, Blocks.CACTUS, 3) < 3);
            } else if (block == Blocks.COCOA) {
                return state.get(Properties.AGE_2) < 2;
            } else if (block == Blocks.NETHER_WART) {
                return state.get(Properties.AGE_3) < 3;
            } else if (block == Blocks.SWEET_BERRY_BUSH) {
                return state.get(Properties.AGE_3) < 3 && blocks.light(x, y + 1, z) >= 9;
            } else if (block == Blocks.PUMPKIN_STEM || block == Blocks.MELON_STEM) {
                return state.get(Properties.AGE_7) < 7 && blocks.light(x, y, z) >= 9;
            } else if (block instanceof CropBlock crop) {
                return !crop.isMature(state) && blocks.light(x, y, z) >= 9;
            } else if (block == Blocks.VINE) {
                return blocks.state(x, y - 1, z).isAir()
                    && (state.get(Properties.NORTH) || state.get(Properties.EAST) || state.get(Properties.SOUTH) || state.get(Properties.WEST));
            } else {
                return !(block instanceof LeavesBlock)
                    ? amethystOwed(blocks, x, y, z, state)
                    : state.contains(Properties.DISTANCE_1_7)
                        && state.contains(Properties.PERSISTENT)
                        && state.get(Properties.DISTANCE_1_7) == 7
                        && !state.get(Properties.PERSISTENT);
            }
        }

        private static boolean amethystOwed(BetterSusChunk.BlockReader blocks, int x, int y, int z, BlockState state) {
            if (state.isOf(Blocks.BUDDING_AMETHYST)) {
                for (Direction direction : DIRECTIONS) {
                    BlockState near = blocks.state(x + direction.getOffsetX(), y + direction.getOffsetY(), z + direction.getOffsetZ());
                    if (near.isAir()) {
                        return true;
                    }

                    if (near.isOf(Blocks.WATER) && near.getFluidState().getLevel() == 8) {
                        return true;
                    }
                }

                return false;
            } else if (isBud(state) && state.contains(Properties.FACING)) {
                Direction facing = state.get(Properties.FACING);
                return blocks.state(x - facing.getOffsetX(), y - facing.getOffsetY(), z - facing.getOffsetZ()).isOf(Blocks.BUDDING_AMETHYST);
            } else {
                return false;
            }
        }

        private static int column(BetterSusChunk.BlockReader blocks, int x, int y, int z, Block target, int limit) {
            int length = 1;

            while (length < limit && blocks.state(x, y - length, z).isOf(target)) {
                length++;
            }

            return length;
        }

        private static int bambooBelow(BetterSusChunk.BlockReader blocks, int x, int y, int z) {
            int below = 0;

            while (below < 16 && blocks.state(x, y - below - 1, z).isOf(Blocks.BAMBOO)) {
                below++;
            }

            return below;
        }

        private static boolean soilOwed(BetterSusChunk.BlockReader blocks, int x, int y, int z, BlockState state) {
            BlockState upper = blocks.state(x, y + 1, z);
            if (isGrass(state)) {
                return smothers(upper);
            } else if (state.isOf(Blocks.DIRT) && !smothers(upper) && !upper.getFluidState().isIn(FluidTags.WATER)) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        for (int ny = y - 1; ny <= y + 3; ny++) {
                            if ((dx != 0 || dz != 0 || ny != y)
                                && isGrass(blocks.state(x + dx, ny, z + dz))
                                && !smothers(blocks.state(x + dx, ny + 1, z + dz))
                                && blocks.light(x + dx, ny + 1, z + dz) >= 9) {
                                return true;
                            }
                        }
                    }
                }

                return false;
            } else {
                return false;
            }
        }

        private static boolean smothers(BlockState upper) {
            if (upper.isOf(Blocks.SNOW) && upper.get(SnowBlock.LAYERS) == 1) {
                return false;
            } else {
                return upper.getFluidState().getLevel() == 8
                    ? true
                    : ChunkLightProvider.getRealisticOpacity(Blocks.GRASS_BLOCK.getDefaultState(), upper, Direction.UP, upper.getOpacity()) >= 15;
            }
        }

        private static boolean surfaceOwed(
            ClientWorld level, BetterSusChunk.BlockReader blocks, int x, int y, int z, int seaLevel, boolean donut, boolean[] counts
        ) {
            boolean snow = counts[17] && (!donut || !blocks.state(x, y - 1, z).isOf(Blocks.DEEPSLATE));
            return snow && snowOwed(level, blocks, x, y, z, seaLevel) || counts[18] && iceOwed(level, blocks, x, y, z, seaLevel);
        }

        private static boolean snowOwed(ClientWorld level, BetterSusChunk.BlockReader blocks, int x, int y, int z, int seaLevel) {
            if (!level.isOutOfHeightLimit(y) && blocks.state(x, y, z).isAir()) {
                if (!holdsSnow(level, blocks.state(x, y - 1, z), new BlockPos(x, y - 1, z))) {
                    return false;
                } else {
                    BlockPos pos = new BlockPos(x, y, z);
                    return level.getBiome(pos).comp_349().getPrecipitation(pos, seaLevel) != Precipitation.SNOW ? false : calmLight(level, blocks, x, y, z);
                }
            } else {
                return false;
            }
        }

        private static boolean holdsSnow(ClientWorld level, BlockState below, BlockPos pos) {
            if (below.isIn(BlockTags.SNOW_LAYER_CANNOT_SURVIVE_ON)) {
                return false;
            } else if (below.isIn(BlockTags.SNOW_LAYER_CAN_SURVIVE_ON)) {
                return true;
            } else {
                return below.isOf(Blocks.SNOW) && below.get(SnowBlock.LAYERS) == 8
                    ? true
                    : Block.isFaceFullSquare(below.getCollisionShape(level, pos), Direction.UP);
            }
        }

        private static boolean iceOwed(ClientWorld level, BetterSusChunk.BlockReader blocks, int x, int y, int z, int seaLevel) {
            int water = y - 1;
            if (level.isOutOfHeightLimit(water)) {
                return false;
            } else {
                BlockState state = blocks.state(x, water, z);
                if (state.getBlock() instanceof FluidBlock && state.getFluidState().getFluid() == Fluids.WATER) {
                    if (!level.isChunkLoaded(x - 1 >> 4, z >> 4)
                        || !level.isChunkLoaded(x + 1 >> 4, z >> 4)
                        || !level.isChunkLoaded(x >> 4, z - 1 >> 4)
                        || !level.isChunkLoaded(x >> 4, z + 1 >> 4)) {
                        return false;
                    } else if (isWater(blocks, x - 1, water, z)
                        && isWater(blocks, x + 1, water, z)
                        && isWater(blocks, x, water, z - 1)
                        && isWater(blocks, x, water, z + 1)) {
                        return false;
                    } else {
                        return level.getBiome(new BlockPos(x, y, z)).comp_349().doesNotSnow(new BlockPos(x, water, z), seaLevel)
                            ? false
                            : calmLight(level, blocks, x, water, z);
                    }
                } else {
                    return false;
                }
            }
        }

        private static boolean isWater(BetterSusChunk.BlockReader blocks, int x, int y, int z) {
            return blocks.state(x, y, z).getFluidState().isIn(FluidTags.WATER);
        }

        private static boolean calmLight(ClientWorld level, BetterSusChunk.BlockReader blocks, int x, int y, int z) {
            int radius = 5;

            for (int cx = x - radius >> 4; cx <= x + radius >> 4; cx++) {
                for (int cz = z - radius >> 4; cz <= z + radius >> 4; cz++) {
                    if (!level.isChunkLoaded(cx, cz)) {
                        return false;
                    }
                }
            }

            for (int dx = -radius; dx <= radius; dx++) {
                int restY = radius - Math.abs(dx);

                for (int dy = -restY; dy <= restY; dy++) {
                    int restZ = restY - Math.abs(dy);

                    for (int dz = -restZ; dz <= restZ; dz++) {
                        int emission = blocks.state(x + dx, y + dy, z + dz).getLuminance();
                        if (emission != 0 && emission - Math.abs(dx) - Math.abs(dy) - Math.abs(dz) >= 10) {
                            return false;
                        }
                    }
                }
            }

            return true;
        }

        private static boolean hasHole(ClientWorld level, ChunkPos pos) {
            BetterSusChunk.BlockReader blocks = new BetterSusChunk.BlockReader(level);
            int bottom = level.getBottomY();
            int top = bottom + level.getHeight();
            int minX = pos.getStartX();
            int minZ = pos.getStartZ();

            for (int x = minX; x < minX + 16; x++) {
                for (int z = minZ; z < minZ + 16; z++) {
                    int single = 0;
                    int alongX = 0;
                    int alongZ = 0;

                    for (int y = bottom; y < top; y++) {
                        if (singleShaft(level, blocks, x, y, z)) {
                            single++;
                        } else {
                            if (shaftEnds(level, blocks, x, y, z, single)) {
                                return true;
                            }

                            single = 0;
                        }

                        if (wideShaft(level, blocks, x, y, z, 1, 0)) {
                            alongX++;
                        } else {
                            if (shaftEnds(level, blocks, x, y, z, alongX)) {
                                return true;
                            }

                            alongX = 0;
                        }

                        if (wideShaft(level, blocks, x, y, z, 0, 1)) {
                            alongZ++;
                        } else {
                            if (shaftEnds(level, blocks, x, y, z, alongZ)) {
                                return true;
                            }

                            alongZ = 0;
                        }
                    }
                }
            }

            return false;
        }

        private static boolean singleShaft(ClientWorld level, BetterSusChunk.BlockReader blocks, int x, int y, int z) {
            return open(level, blocks, x, y, z)
                && !open(level, blocks, x - 1, y, z)
                && !open(level, blocks, x + 1, y, z)
                && !open(level, blocks, x, y, z - 1)
                && !open(level, blocks, x, y, z + 1);
        }

        private static boolean wideShaft(ClientWorld level, BetterSusChunk.BlockReader blocks, int x, int y, int z, int stepX, int stepZ) {
            for (int i = 0; i < 3; i++) {
                if (!open(level, blocks, x + stepX * i, y, z + stepZ * i)) {
                    return false;
                }
            }

            if (!open(level, blocks, x - stepX, y, z - stepZ) && !open(level, blocks, x + stepX * 3, y, z + stepZ * 3)) {
                for (int ix = 0; ix < 3; ix++) {
                    int wx = x + stepX * ix;
                    int wz = z + stepZ * ix;
                    if (open(level, blocks, wx - stepZ, y, wz - stepX) || open(level, blocks, wx + stepZ, y, wz + stepX)) {
                        return false;
                    }
                }

                return true;
            } else {
                return false;
            }
        }

        private static boolean shaftEnds(ClientWorld level, BetterSusChunk.BlockReader blocks, int x, int y, int z, int run) {
            return run >= 2 && open(level, blocks, x, y, z) && !open(level, blocks, x, y - run - 1, z);
        }

        private static boolean open(ClientWorld level, BetterSusChunk.BlockReader blocks, int x, int y, int z) {
            return blocks.state(x, y, z).getCollisionShape(level, BlockPos.ORIGIN).isEmpty();
        }

        private static boolean isBud(BlockState state) {
            Block block = state.getBlock();
            return block == Blocks.SMALL_AMETHYST_BUD || block == Blocks.MEDIUM_AMETHYST_BUD || block == Blocks.LARGE_AMETHYST_BUD;
        }

        private static boolean isGrass(BlockState state) {
            return state.isOf(Blocks.GRASS_BLOCK) || state.isOf(Blocks.MYCELIUM);
        }

        private static boolean donutServer() {
            ClientPlayNetworkHandler connection = MinecraftClient.getInstance().getNetworkHandler();
            if (connection == null) {
                return false;
            } else {
                String brand = connection.getBrand();
                return brand != null && brand.contains("DonutFolia");
            }
        }
        void onPacketApplied(net.minecraft.network.packet.Packet<?> incoming) {
            if (incoming instanceof ChunkDataS2CPacket chunk) {
                this.scheduleScan(ChunkPos.toLong(chunk.getChunkX(), chunk.getChunkZ()));
            } else if (incoming instanceof GameJoinS2CPacket) {
                this.resetState();
                this.worldKey = null;
            }
        }
        void onBlockUpdate(BlockUpdateEvent event) {
            ClientWorld level = MinecraftClient.getInstance().world;
            if (level != null && this.counted[0] && event.newState.isOf(Blocks.KELP) && donutServer()) {
                int age = event.newState.get(Properties.AGE_25);
                if (this.seenKelp.add(event.pos.asLong())) {
                    if (age > 0 && age < 25) {
                        if (level.getBlockState(event.pos.up()).isOf(Blocks.WATER)) {
                            long key = ChunkPos.toLong(event.pos.getX() >> 4, event.pos.getZ() >> 4);
                            if (this.kelpChunks.add(key)) {
                                this.scheduleScan(key);
                            }
                        }
                    }
                }
            }
        }
        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientWorld level = mc.world;
            if (level != null && mc.player != null) {
                RegistryKey<World> dimension = level.getRegistryKey();
                if (dimension != this.worldKey) {
                    this.resetState();
                    this.worldKey = dimension;
                }

                if (this.dirty) {
                    this.dirty = false;
                    this.rescanLoadedChunks();
                }

                this.pruneDistant(mc);
                if (++this.tickCounter >= 20) {
                    this.tickCounter = 0;
                    this.rebuildDisplaySets(level);
                }
            }
        }

        private void pruneDistant(MinecraftClient mc) {
            int reach = mc.options.getClampedViewDistance() + 2 * bsSimDistance.get().intValue() + 2;
            int px = mc.player.getBlockX() >> 4;
            int pz = mc.player.getBlockZ() >> 4;
            synchronized (this.lock) {
                this.distant.clear();
                LongIterator keys = this.records.keySet().iterator();

                while (keys.hasNext()) {
                    long key = keys.nextLong();
                    if (Math.abs(ChunkPos.getPackedX(key) - px) > reach || Math.abs(ChunkPos.getPackedZ(key) - pz) > reach) {
                        this.distant.add(key);
                    }
                }

                for (int i = 0; i < this.distant.size(); i++) {
                    this.removeRecord(this.distant.getLong(i));
                }
            }

            this.kelpChunks.removeIf(keyx -> Math.abs(ChunkPos.getPackedX(keyx) - px) > reach || Math.abs(ChunkPos.getPackedZ(keyx) - pz) > reach);
            this.seenKelp
                .removeIf(packed -> Math.abs((BlockPos.unpackLongX(packed) >> 4) - px) > reach || Math.abs((BlockPos.unpackLongZ(packed) >> 4) - pz) > reach);
        }

        private void rebuildDisplaySets(ClientWorld level) {
            boolean holes = bsHoleFilter.get();
            int threshold = bsSensitivity.get().intValue();
            int holeReach = bsHoleDistance.get().intValue();
            int reach = 2 * bsSimDistance.get().intValue() + 2;
            LongOpenHashSet nextPrimary = new LongOpenHashSet();
            synchronized (this.lock) {
                LongIterator keys = this.scanned.iterator();

                while (keys.hasNext()) {
                    long key = keys.nextLong();
                    int cx = ChunkPos.getPackedX(key);
                    int cz = ChunkPos.getPackedZ(key);
                    if (level.isChunkLoaded(cx, cz)
                        && !this.clearCoverage.containsKey(key)
                        && (!holes || !this.holeNearby(cx, cz, holeReach))
                        && this.support.get(key) >= threshold
                        && this.coveredSides(cx, cz, reach) >= 3) {
                        nextPrimary.add(key);
                    }
                }
            }

            this.primary = nextPrimary;
        }

        private boolean holeNearby(int cx, int cz, int distance) {
            for (int dx = -distance; dx <= distance; dx++) {
                for (int dz = -distance; dz <= distance; dz++) {
                    BetterSusChunk.Record record = (BetterSusChunk.Record)this.records.get(ChunkPos.toLong(cx + dx, cz + dz));
                    if (record != null && record.hole()) {
                        return true;
                    }
                }
            }

            return false;
        }

        private int coveredSides(int cx, int cz, int reach) {
            int sides = 0;

            for (int[] side : SIDES) {
                if (this.stripCleared(cx, cz, side[0], side[1], reach)) {
                    sides++;
                }
            }

            return sides;
        }

        private boolean stripCleared(int cx, int cz, int dx, int dz, int reach) {
            for (int depth = 1; depth <= reach; depth++) {
                for (int lateral = -reach; lateral <= reach; lateral++) {
                    long key = ChunkPos.toLong(cx + dx * depth + dz * lateral, cz + dz * depth + dx * lateral);
                    if (this.clearCoverage.containsKey(key)) {
                        return true;
                    }
                }
            }

            return false;
        }

        public LongSet flaggedChunks() {
            return LongSets.unmodifiable(this.primary);
        }
        void onRender3D(meteordevelopment.meteorclient.events.render.Render3DEvent event) {
            if (MinecraftClient.getInstance().world != null) {
                this.primaryOverlay.drawTiles(this.primary, (bsChunkColor.get().getPacked() & 0xFFFFFF | 100 << 24), (bsChunkColor.get().getPacked() | 0xFF000000), event.tickDelta);
            }
        }
        private static final class BlockReader {
            private final ClientWorld level;
            private WorldChunk chunk;

            private BlockReader(ClientWorld level) {
                this.level = level;
            }

            private BlockState state(int x, int y, int z) {
                if (this.level.isOutOfHeightLimit(y)) {
                    return Blocks.VOID_AIR.getDefaultState();
                } else {
                    WorldChunk at = this.chunkAt(x >> 4, z >> 4);
                    if (at == null) {
                        return Blocks.VOID_AIR.getDefaultState();
                    } else {
                        ChunkSection section = at.getSectionArray()[at.getSectionIndex(y)];
                        return section == null ? Blocks.VOID_AIR.getDefaultState() : section.getBlockState(x & 15, y & 15, z & 15);
                    }
                }
            }

            private boolean emptySection(int x, int y, int z) {
                WorldChunk at = this.chunkAt(x >> 4, z >> 4);
                if (at == null) {
                    return true;
                } else {
                    ChunkSection section = at.getSectionArray()[at.getSectionIndex(y)];
                    return section == null || section.isEmpty();
                }
            }

            private WorldChunk chunkAt(int cx, int cz) {
                if (this.chunk != null && this.chunk.getPos().x == cx && this.chunk.getPos().z == cz) {
                    return this.chunk;
                } else {
                    WorldChunk loaded = this.level.getChunkManager().getWorldChunk(cx, cz);
                    if (loaded != null) {
                        this.chunk = loaded;
                    }

                    return loaded;
                }
            }

            private int light(int x, int y, int z) {
                int value = Math.max(this.rawLight(LightType.BLOCK, x, y, z), this.rawLight(LightType.SKY, x, y, z));
                if (value < 15 && this.level.getDimension().comp_642()) {
                    return this.openSky(x, y, z) ? 15 : value;
                } else {
                    return value;
                }
            }

            private int rawLight(LightType layer, int x, int y, int z) {
                ChunkNibbleArray data = this.level.getLightingProvider().get(layer).getLightSection(ChunkSectionPos.from(x >> 4, y >> 4, z >> 4));
                return data != null && !data.isArrayUninitialized() ? data.get(x & 15, y & 15, z & 15) : 0;
            }

            private boolean openSky(int x, int y, int z) {
                int top = this.level.getTopYInclusive();

                for (int ny = y + 1; ny <= top; ny++) {
                    if (this.emptySection(x, ny, z)) {
                        ny |= 15;
                    } else if (this.state(x, ny, z).getOpacity() > 0) {
                        return false;
                    }
                }

                return true;
            }
        }
        private record Record(boolean clears, int radius, boolean hole, int weight) {
        }
        private record Source(boolean clears, boolean hole, int weight) {
        }
    }
}
