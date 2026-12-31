package shama.addon.modules;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDeltaUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ParticleS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.util.math.BlockPos;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.network.packet.Packet;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import shama.addon.ShamaAddon;
import shama.addon.detect.Leaks;
import shama.addon.parts.BlockEntities;
import shama.addon.parts.ChunkReload;
import shama.addon.parts.HeightSpoof;
import shama.addon.parts.RenderRefresh;
import shama.addon.util.Bridge.ModuleChat;
import shama.addon.util.Bridge;

/**
 * Anti Anti ESP — recovers what the server is hiding by reading the messages it cannot fake.
 *
 * The protection works on the bulk chunk packet. Everything below your cutoff gets replaced with
 * deepslate while you are above it, and things like amethyst and dripstone are stripped out unless
 * you are down there with them and looking. So the chunk you receive is a lie.
 *
 * It cannot lie on the other channels. A block change, a block entity, a particle, a sound — those
 * describe live events the client has to render correctly, so they carry true positions. A chest
 * announces itself; amethyst gives off particles; a farm makes noise. This listens to all of it and
 * keeps a picture built only from things the server told the truth about, which survives whatever
 * the chunk data claims.
 */
public class AntiAntiEsp extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();

    private final Setting<Integer> range = sg.add(new IntSetting.Builder()
        .name("range").description("How far out to keep what has been recovered, in blocks.")
        .defaultValue(160).min(16).max(512).sliderRange(48, 320).build());

    private final Setting<Boolean> forgetOnUpdate = sg.add(new BoolSetting.Builder()
        .name("forget-on-update")
        .description("Keep a recovered position until the server actually says that block changed, instead of dropping it after a timer. Hiding a block from chunk data is easy, but when somebody breaks it the server has to send a block update or your world would be wrong — so no update means it is still there. Works on anything, not just amethyst, and it sends nothing.")
        .defaultValue(true).build());

    private final Setting<Integer> keepSeconds = sg.add(new IntSetting.Builder()
        .name("remember-for")
        .description("How long a recovered position stays on screen, in seconds. Only used when forget-on-update is off — with that on, a position is kept until the server says it changed, which needs no timer.")
        .defaultValue(600).min(10).max(7200).sliderRange(60, 1800).visible(() -> !forgetOnUpdate.get()).build());

    private final Setting<Boolean> chat = sg.add(new BoolSetting.Builder()
        .name("chat").description("Report each recovery in chat.").defaultValue(false).build());

    // ---------------------------------------------------------------- channels
    private final SettingGroup sgSources = settings.createGroup("Channels");

    private final Setting<Boolean> fromBlockUpdates = sgSources.add(new BoolSetting.Builder()
        .name("block-changes")
        .description("Read single block changes. Something being placed inside ground the server told you was solid is that ground exposed as a lie. Blocks being broken are ignored — that is activity, not a hidden find, and deep-activity++ is the module for it.")
        .defaultValue(true).build());

    private final Setting<Boolean> fromBulkUpdates = sgSources.add(new BoolSetting.Builder()
        .name("bulk-changes")
        .description("Read bulk section updates as well. Mining and explosions arrive this way rather than one block at a time, so leaving this off misses most of what people are doing.")
        .defaultValue(true).build());

    private final Setting<Boolean> fromBlockEntities = sgSources.add(new BoolSetting.Builder()
        .name("block-entities")
        .description("Read block entities. Chests, hoppers, spawners and signs travel in their own packet with a real position attached, and the protection does not touch it — this is the most reliable channel there is.")
        .defaultValue(true).build());

    private final Setting<Boolean> fromParticles = sgSources.add(new BoolSetting.Builder()
        .name("particles")
        .description("Read particles that name the block they come from, such as falling dust or dripstone drips. Only the blocks in the list below count; smoke, hits and mob effects say nothing about what is there.")
        .defaultValue(true).build());

    private final Setting<Boolean> fromSounds = sgSources.add(new BoolSetting.Builder()
        .name("sounds")
        .description("Read sounds that name the block they come from: a chest opening, a furnace crackling, amethyst chiming. Only the blocks in the list below count, so footsteps, mobs and cave noise never mark anything.")
        .defaultValue(true).build());

    // ---------------------------------------------------------------- filter
    private final SettingGroup sgFilter = settings.createGroup("Filter");

    private final Setting<Boolean> beyondSendRange = sgFilter.add(new BoolSetting.Builder()
        .name("beyond-send-range")
        .description("Trust anything reported from further away than the server says it sends chunks. It announces that distance itself, so a position past it cannot have come from chunk data at all — it can only have arrived on one of the honest channels. That makes it certain rather than probable, and it needs no guessing about what your client is drawing.")
        .defaultValue(true).build());

    private final Setting<Boolean> onlyHidden = sgFilter.add(new BoolSetting.Builder()
        .name("only-hidden")
        .description("Only keep positions where your client currently shows plain rock. That mismatch is the protection caught in the act: the server described something real in a place it told you was solid. Containers and grown crystals also count when they turn up in what looked like open air with nobody near enough to have placed them.")
        .defaultValue(true).build());

    private final Setting<Boolean> belowYOnly = sgFilter.add(new BoolSetting.Builder()
        .name("below-y-only")
        .description("Only keep what is under the height below, which is where the ground gets replaced.")
        .defaultValue(true).build());

    private final Setting<Integer> belowY = sgFilter.add(new IntSetting.Builder()
        .name("below-y").description("The height that limit uses.")
        .defaultValue(0).min(-64).max(320).sliderRange(-64, 64)
        .visible(belowYOnly::get).build());

    private final Setting<List<net.minecraft.item.Item>> watch = sgFilter.add(new ItemListSetting.Builder()
        .name("blocks")
        .description("Which blocks are worth recovering. Anything not here is ignored even when the server slips up and mentions it. It is an item picker, matched against the block's item form.")
        .defaultValue(List.of(
            net.minecraft.item.Items.CHEST, net.minecraft.item.Items.TRAPPED_CHEST,
            net.minecraft.item.Items.BARREL, net.minecraft.item.Items.ENDER_CHEST,
            net.minecraft.item.Items.SHULKER_BOX, net.minecraft.item.Items.HOPPER,
            net.minecraft.item.Items.FURNACE, net.minecraft.item.Items.BLAST_FURNACE,
            net.minecraft.item.Items.SMOKER, net.minecraft.item.Items.BREWING_STAND,
            net.minecraft.item.Items.SPAWNER, net.minecraft.item.Items.BEACON,
            net.minecraft.item.Items.CONDUIT, net.minecraft.item.Items.ENCHANTING_TABLE,
            net.minecraft.item.Items.ANVIL, net.minecraft.item.Items.AMETHYST_CLUSTER,
            net.minecraft.item.Items.BUDDING_AMETHYST, net.minecraft.item.Items.AMETHYST_BLOCK,
            net.minecraft.item.Items.POINTED_DRIPSTONE, net.minecraft.item.Items.ANCIENT_DEBRIS,
            net.minecraft.item.Items.DIAMOND_ORE, net.minecraft.item.Items.DEEPSLATE_DIAMOND_ORE,
            net.minecraft.item.Items.OBSIDIAN, net.minecraft.item.Items.CRYING_OBSIDIAN))
        .build());

    // ---------------------------------------------------------------- render
    // ---------------------------------------------------------------- forcing the server's hand
    private final SettingGroup sgForce = settings.createGroup("Force Data");

    private final Setting<Boolean> forceData = sgForce.add(new BoolSetting.Builder()
        .name("force-data")
        .description("Try to make the server send the real thing rather than only listening for slips. It decides what to hide from two things it cannot verify: where you say you are, and where you say you are looking. Everything under this claims one of those is different from the truth, so all of it carries some risk — the options only appear once this is on.")
        .defaultValue(false).build());

    private final Setting<Boolean> lookDown = sgForce.add(new BoolSetting.Builder()
        .name("look-down (risky)")
        .description("Report your view as pointing straight down while your actual view stays put. If the rule is that you only get amethyst and dripstone you are looking at, then as far as the server is concerned you are always looking at the ground. Your aim on screen does not move, but rotation you never made is the classic thing anti-cheats watch for.")
        .defaultValue(false).visible(forceData::get).build());

    private final Setting<Boolean> lookSweep = sgForce.add(new BoolSetting.Builder()
        .name("look-sweep (risky)")
        .description("Turn the reported view right around between updates so every direction counts as looked at, not just downward. Covers far more ground than looking down alone, and looks correspondingly worse — a player does not spin like this.")
        .defaultValue(false).visible(forceData::get).build());

    private final Setting<Boolean> claimBelow = sgForce.add(new BoolSetting.Builder()
        .name("claim-below-y (risky)")
        .description("Report a height under the cutoff so the server stops swapping the ground for deepslate, then correct back the same tick. This is the one that gets you data from above ground, and it is also the most obvious — you are claiming to be somewhere you are not.")
        .defaultValue(false).visible(forceData::get).build());

    private final Setting<Integer> claimY = sgForce.add(new IntSetting.Builder()
        .name("claim-y")
        .description("The height to report. It needs to sit under the cutoff to be worth anything.")
        .defaultValue(-8).min(-64).max(320).sliderRange(-64, 32)
        .visible(() -> forceData.get() && claimBelow.get()).build());

    private final Setting<Integer> forceRate = sgForce.add(new IntSetting.Builder()
        .name("force-rate")
        .description("Ticks between attempts. Slower is quieter and less likely to be noticed.")
        .defaultValue(10).min(1).max(200).sliderRange(2, 40)
        .visible(forceData::get).build());

    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<SettingColor> blockColor = sgRender.add(new ColorSetting.Builder()
        .name("block-color").description("Colour for blocks recovered from change or block-entity packets.")
        .defaultValue(new SettingColor(0, 255, 140, 220)).build());
    private final Setting<SettingColor> hintColor = sgRender.add(new ColorSetting.Builder()
        .name("hint-color").description("Colour for blocks given away by a particle or a sound.")
        .defaultValue(new SettingColor(255, 190, 0, 180)).build());
    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode").description("Outline only, filled sides only, or both.")
        .defaultValue(ShapeMode.Both).build());
    private final Setting<Boolean> tracers = sgRender.add(new BoolSetting.Builder()
        .name("tracers").description("Draw a line from you to each recovery.").defaultValue(false).build());

    /** position -> {when it was seen, 0 = a known block / 1 = a particle or sound hint} */
    private final Map<Long, long[]> found = new ConcurrentHashMap<>();
    private final java.util.Set<Long> announced = ConcurrentHashMap.newKeySet();
    private net.minecraft.registry.RegistryKey<net.minecraft.world.World> foundIn;
    private int checkTick;
    /** How far the server says it sends real chunks; -1 until it tells us. */
    private int serverDistance = -1;

    public enum LeakDetection {
        All("All"), Below_Zero("Below Zero"), Below_20("Below -20"), Below_30("Below -30");

        private final String label;

        LeakDetection(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgLeak = settings.createGroup("Leak ESP");
    private final Setting<Boolean> leakEsp = sgLeak.add(new BoolSetting.Builder().name("leak-esp").description("Box every block entity the server lets slip, in chunk data and updates, and blocks it hides but still gives away through chest and crafter events, sounds and light. Captured all the time, shown while this is on.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.leaks.onEnable(); else this.leaks.onDisable(); } }).build());
    private final Setting<LeakDetection> leakDetection = sgLeak.add(new EnumSetting.Builder<LeakDetection>().name("leak-detection").description("Which heights to show: everywhere, or only below 0, -20 or -30.").defaultValue(LeakDetection.All).visible(leakEsp::get).onChanged(v -> this.leaks.resync()).build());
    private final Setting<Boolean> leakBlockFilter = sgLeak.add(new BoolSetting.Builder().name("leak-block-filter").description("Only show the blocks in the list below.").defaultValue(false).visible(leakEsp::get).onChanged(v -> this.leaks.resync()).build());
    private final Setting<List<Block>> leakBlocks = sgLeak.add(new BlockListSetting.Builder().name("leak-blocks").description("Blocks to show when the block filter is on.").defaultValue(Blocks.CHEST, Blocks.TRAPPED_CHEST, Blocks.BARREL, Blocks.SHULKER_BOX, Blocks.ENDER_CHEST, Blocks.HOPPER, Blocks.SPAWNER, Blocks.CRAFTER).visible(() -> leakEsp.get() && leakBlockFilter.get()).onChanged(v -> this.leaks.resync()).build());
    private final Setting<Boolean> leakChat = sgLeak.add(new BoolSetting.Builder().name("leak-chat").description("Say in chat when a new leak shows up.").defaultValue(false).visible(leakEsp::get).build());
    private final Setting<Boolean> leakShowNbt = sgLeak.add(new BoolSetting.Builder().name("leak-show-nbt").description("Add the block entity's data to the chat line, with the full data on hover.").defaultValue(true).visible(() -> leakEsp.get() && leakChat.get()).build());
    private final Setting<Boolean> leakHints = sgLeak.add(new BoolSetting.Builder().name("leak-hidden-hints").description("Also show blocks the server hides but gives away through events, sounds and light, not only real block entities.").defaultValue(true).visible(leakEsp::get).onChanged(v -> this.leaks.resync()).build());
    private final Setting<Boolean> leakLightLeaks = sgLeak.add(new BoolSetting.Builder().name("leak-light").description("Find hidden lit blocks from the light the server still sends around them.").defaultValue(true).visible(() -> leakEsp.get() && leakHints.get()).onChanged(v -> this.leaks.restartLightScan()).build());
    private final Setting<Double> leakRange = sgLeak.add(new DoubleSetting.Builder().name("leak-range").description("Furthest leak to draw, in blocks.").defaultValue(256).range(16, 1024).sliderRange(16, 512).visible(leakEsp::get).build());
    private final Setting<ShapeMode> leakShape = sgLeak.add(new EnumSetting.Builder<ShapeMode>().name("leak-shape-mode").description("Draw the leak boxes as lines, sides or both.").defaultValue(ShapeMode.Both).visible(leakEsp::get).build());
    private final Setting<SettingColor> leakColor = sgLeak.add(new ColorSetting.Builder().name("leak-color").description("Colour of real block entities that leaked.").defaultValue(new SettingColor(255, 170, 0, 80)).visible(leakEsp::get).build());
    private final Setting<SettingColor> leakHintColor = sgLeak.add(new ColorSetting.Builder().name("leak-hint-color").description("Colour of hidden blocks given away by events, sounds or light.").defaultValue(new SettingColor(255, 60, 200, 80)).visible(() -> leakEsp.get() && leakHints.get()).build());
    private final Setting<Boolean> leakTracers = sgLeak.add(new BoolSetting.Builder().name("leak-tracers").description("Draw a tracer to each leak.").defaultValue(true).visible(leakEsp::get).build());
    private final Setting<Boolean> leakCustomTracerColor = sgLeak.add(new BoolSetting.Builder().name("leak-custom-tracer-color").description("Use one tracer colour instead of each box's colour.").defaultValue(false).visible(() -> leakEsp.get() && leakTracers.get()).build());
    private final Setting<SettingColor> leakTracerColor = sgLeak.add(new ColorSetting.Builder().name("leak-tracer-color").description("Tracer colour when the custom tracer colour is on.").defaultValue(new SettingColor(255, 255, 255, 255)).visible(() -> leakEsp.get() && leakTracers.get() && leakCustomTracerColor.get()).build());

    private final SettingGroup sgStorage = settings.createGroup("Storage ESP bypass");
    private final Setting<Boolean> storageEsp = sgStorage.add(new BoolSetting.Builder().name("storage-esp-bypass").description("Boxes chests, ender chests, shulker boxes, spawners, furnaces, barrels, enchanting tables and hoppers. It finds them from the block states in chunk data as well as from block entities, so storage the server strips the block entity from still shows, and it remembers each one in this dimension until the block is broken.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.storage.onEnable(); else this.storage.onDisable(); } }).build());
    private final Setting<ShapeMode> storageShape = sgStorage.add(new EnumSetting.Builder<ShapeMode>().name("storage-shape-mode").description("Draw the storage boxes as lines, sides or both.").defaultValue(ShapeMode.Both).visible(storageEsp::get).build());
    private final Setting<Double> storageFillAlpha = sgStorage.add(new DoubleSetting.Builder().name("storage-fill-alpha").description("How solid the box sides are, from 0 (clear) to 1 (solid).").defaultValue(0.25).range(0, 1).sliderRange(0, 1).decimalPlaces(2).visible(storageEsp::get).build());
    private final Setting<Double> storageRange = sgStorage.add(new DoubleSetting.Builder().name("storage-range").description("Furthest storage block to draw, in blocks.").defaultValue(256).range(16, 2048).sliderRange(16, 512).visible(storageEsp::get).build());
    private final Setting<Boolean> storageFade = sgStorage.add(new BoolSetting.Builder().name("storage-distance-fade").description("Fade boxes that are far away.").defaultValue(true).visible(storageEsp::get).build());
    private final Setting<Boolean> storageTracers = sgStorage.add(new BoolSetting.Builder().name("storage-tracers").description("Allow tracers; pick which kinds get one below.").defaultValue(false).visible(storageEsp::get).build());
    private final Setting<Boolean> stChestOn = sgStorage.add(new BoolSetting.Builder().name("storage-chests").description("Show chests and trapped chests.").defaultValue(true).visible(storageEsp::get).build());
    private final Setting<SettingColor> stChestColor = sgStorage.add(new ColorSetting.Builder().name("storage-chest-color").description("Box colour for chests and trapped chests.").defaultValue(new SettingColor(156, 91, 0, 255)).visible(() -> storageEsp.get() && stChestOn.get()).build());
    private final Setting<Boolean> stChestTracers = sgStorage.add(new BoolSetting.Builder().name("storage-chest-tracers").description("Draw a tracer to chests and trapped chests.").defaultValue(false).visible(() -> storageEsp.get() && storageTracers.get() && stChestOn.get()).build());
    private final Setting<SettingColor> stChestTracerColor = sgStorage.add(new ColorSetting.Builder().name("storage-chest-tracer-color").description("Tracer colour for chests and trapped chests.").defaultValue(new SettingColor(156, 91, 0, 255)).visible(() -> storageEsp.get() && storageTracers.get() && stChestOn.get() && stChestTracers.get()).build());
    private final StorageType stChest = new StorageType(stChestOn, stChestColor, stChestTracers, stChestTracerColor);
    private final Setting<Boolean> stEnderChestOn = sgStorage.add(new BoolSetting.Builder().name("storage-ender-chests").description("Show ender chests.").defaultValue(true).visible(storageEsp::get).build());
    private final Setting<SettingColor> stEnderChestColor = sgStorage.add(new ColorSetting.Builder().name("storage-ender-chest-color").description("Box colour for ender chests.").defaultValue(new SettingColor(117, 0, 255, 255)).visible(() -> storageEsp.get() && stEnderChestOn.get()).build());
    private final Setting<Boolean> stEnderChestTracers = sgStorage.add(new BoolSetting.Builder().name("storage-ender-chest-tracers").description("Draw a tracer to ender chests.").defaultValue(false).visible(() -> storageEsp.get() && storageTracers.get() && stEnderChestOn.get()).build());
    private final Setting<SettingColor> stEnderChestTracerColor = sgStorage.add(new ColorSetting.Builder().name("storage-ender-chest-tracer-color").description("Tracer colour for ender chests.").defaultValue(new SettingColor(117, 0, 255, 255)).visible(() -> storageEsp.get() && storageTracers.get() && stEnderChestOn.get() && stEnderChestTracers.get()).build());
    private final StorageType stEnderChest = new StorageType(stEnderChestOn, stEnderChestColor, stEnderChestTracers, stEnderChestTracerColor);
    private final Setting<Boolean> stShulkerOn = sgStorage.add(new BoolSetting.Builder().name("storage-shulker-boxes").description("Show shulker boxes.").defaultValue(true).visible(storageEsp::get).build());
    private final Setting<SettingColor> stShulkerColor = sgStorage.add(new ColorSetting.Builder().name("storage-shulker-color").description("Box colour for shulker boxes.").defaultValue(new SettingColor(134, 0, 158, 255)).visible(() -> storageEsp.get() && stShulkerOn.get()).build());
    private final Setting<Boolean> stShulkerTracers = sgStorage.add(new BoolSetting.Builder().name("storage-shulker-tracers").description("Draw a tracer to shulker boxes.").defaultValue(false).visible(() -> storageEsp.get() && storageTracers.get() && stShulkerOn.get()).build());
    private final Setting<SettingColor> stShulkerTracerColor = sgStorage.add(new ColorSetting.Builder().name("storage-shulker-tracer-color").description("Tracer colour for shulker boxes.").defaultValue(new SettingColor(134, 0, 158, 255)).visible(() -> storageEsp.get() && storageTracers.get() && stShulkerOn.get() && stShulkerTracers.get()).build());
    private final StorageType stShulker = new StorageType(stShulkerOn, stShulkerColor, stShulkerTracers, stShulkerTracerColor);
    private final Setting<Boolean> stSpawnerOn = sgStorage.add(new BoolSetting.Builder().name("storage-spawners").description("Show spawners.").defaultValue(true).visible(storageEsp::get).build());
    private final Setting<SettingColor> stSpawnerColor = sgStorage.add(new ColorSetting.Builder().name("storage-spawner-color").description("Box colour for spawners.").defaultValue(new SettingColor(138, 126, 166, 255)).visible(() -> storageEsp.get() && stSpawnerOn.get()).build());
    private final Setting<Boolean> stSpawnerTracers = sgStorage.add(new BoolSetting.Builder().name("storage-spawner-tracers").description("Draw a tracer to spawners.").defaultValue(false).visible(() -> storageEsp.get() && storageTracers.get() && stSpawnerOn.get()).build());
    private final Setting<SettingColor> stSpawnerTracerColor = sgStorage.add(new ColorSetting.Builder().name("storage-spawner-tracer-color").description("Tracer colour for spawners.").defaultValue(new SettingColor(138, 126, 166, 255)).visible(() -> storageEsp.get() && storageTracers.get() && stSpawnerOn.get() && stSpawnerTracers.get()).build());
    private final StorageType stSpawner = new StorageType(stSpawnerOn, stSpawnerColor, stSpawnerTracers, stSpawnerTracerColor);
    private final Setting<Boolean> stFurnaceOn = sgStorage.add(new BoolSetting.Builder().name("storage-furnaces").description("Show furnaces, blast furnaces and smokers.").defaultValue(false).visible(storageEsp::get).build());
    private final Setting<SettingColor> stFurnaceColor = sgStorage.add(new ColorSetting.Builder().name("storage-furnace-color").description("Box colour for furnaces, blast furnaces and smokers.").defaultValue(new SettingColor(100, 100, 100, 255)).visible(() -> storageEsp.get() && stFurnaceOn.get()).build());
    private final Setting<Boolean> stFurnaceTracers = sgStorage.add(new BoolSetting.Builder().name("storage-furnace-tracers").description("Draw a tracer to furnaces, blast furnaces and smokers.").defaultValue(false).visible(() -> storageEsp.get() && storageTracers.get() && stFurnaceOn.get()).build());
    private final Setting<SettingColor> stFurnaceTracerColor = sgStorage.add(new ColorSetting.Builder().name("storage-furnace-tracer-color").description("Tracer colour for furnaces, blast furnaces and smokers.").defaultValue(new SettingColor(100, 100, 100, 255)).visible(() -> storageEsp.get() && storageTracers.get() && stFurnaceOn.get() && stFurnaceTracers.get()).build());
    private final StorageType stFurnace = new StorageType(stFurnaceOn, stFurnaceColor, stFurnaceTracers, stFurnaceTracerColor);
    private final Setting<Boolean> stBarrelOn = sgStorage.add(new BoolSetting.Builder().name("storage-barrels").description("Show barrels.").defaultValue(true).visible(storageEsp::get).build());
    private final Setting<SettingColor> stBarrelColor = sgStorage.add(new ColorSetting.Builder().name("storage-barrel-color").description("Box colour for barrels.").defaultValue(new SettingColor(100, 75, 50, 255)).visible(() -> storageEsp.get() && stBarrelOn.get()).build());
    private final Setting<Boolean> stBarrelTracers = sgStorage.add(new BoolSetting.Builder().name("storage-barrel-tracers").description("Draw a tracer to barrels.").defaultValue(false).visible(() -> storageEsp.get() && storageTracers.get() && stBarrelOn.get()).build());
    private final Setting<SettingColor> stBarrelTracerColor = sgStorage.add(new ColorSetting.Builder().name("storage-barrel-tracer-color").description("Tracer colour for barrels.").defaultValue(new SettingColor(100, 75, 50, 255)).visible(() -> storageEsp.get() && storageTracers.get() && stBarrelOn.get() && stBarrelTracers.get()).build());
    private final StorageType stBarrel = new StorageType(stBarrelOn, stBarrelColor, stBarrelTracers, stBarrelTracerColor);
    private final Setting<Boolean> stEnchantingOn = sgStorage.add(new BoolSetting.Builder().name("storage-enchanting-tables").description("Show enchanting tables.").defaultValue(true).visible(storageEsp::get).build());
    private final Setting<SettingColor> stEnchantingColor = sgStorage.add(new ColorSetting.Builder().name("storage-enchanting-color").description("Box colour for enchanting tables.").defaultValue(new SettingColor(200, 0, 0, 255)).visible(() -> storageEsp.get() && stEnchantingOn.get()).build());
    private final Setting<Boolean> stEnchantingTracers = sgStorage.add(new BoolSetting.Builder().name("storage-enchanting-tracers").description("Draw a tracer to enchanting tables.").defaultValue(false).visible(() -> storageEsp.get() && storageTracers.get() && stEnchantingOn.get()).build());
    private final Setting<SettingColor> stEnchantingTracerColor = sgStorage.add(new ColorSetting.Builder().name("storage-enchanting-tracer-color").description("Tracer colour for enchanting tables.").defaultValue(new SettingColor(200, 0, 0, 255)).visible(() -> storageEsp.get() && storageTracers.get() && stEnchantingOn.get() && stEnchantingTracers.get()).build());
    private final StorageType stEnchanting = new StorageType(stEnchantingOn, stEnchantingColor, stEnchantingTracers, stEnchantingTracerColor);
    private final Setting<Boolean> stHopperOn = sgStorage.add(new BoolSetting.Builder().name("storage-hoppers").description("Show hoppers.").defaultValue(false).visible(storageEsp::get).build());
    private final Setting<SettingColor> stHopperColor = sgStorage.add(new ColorSetting.Builder().name("storage-hopper-color").description("Box colour for hoppers.").defaultValue(new SettingColor(80, 80, 80, 255)).visible(() -> storageEsp.get() && stHopperOn.get()).build());
    private final Setting<Boolean> stHopperTracers = sgStorage.add(new BoolSetting.Builder().name("storage-hopper-tracers").description("Draw a tracer to hoppers.").defaultValue(false).visible(() -> storageEsp.get() && storageTracers.get() && stHopperOn.get()).build());
    private final Setting<SettingColor> stHopperTracerColor = sgStorage.add(new ColorSetting.Builder().name("storage-hopper-tracer-color").description("Tracer colour for hoppers.").defaultValue(new SettingColor(80, 80, 80, 255)).visible(() -> storageEsp.get() && storageTracers.get() && stHopperOn.get() && stHopperTracers.get()).build());
    private final StorageType stHopper = new StorageType(stHopperOn, stHopperColor, stHopperTracers, stHopperTracerColor);
    private final StorageBypass storage = new StorageBypass();
    private final Bridge.Inbox storagePackets = new Bridge.Inbox();

    /** Every way of making the server send the ground again, and the block entity finder. */
    private final shama.addon.util.Part[] parts = {new RenderRefresh(this), new ChunkReload(this), new HeightSpoof(this), new BlockEntities(this)};

    private final LeakEsp leaks = new LeakEsp();
    private final Bridge.Inbox leakPackets = new Bridge.Inbox();

    public AntiAntiEsp() {
        super(shama.addon.ShamaAddon.HUNT, "anti-anti-esp++",
            "Recovers blocks the server left out of your chunk data. It keeps what the server names in a place your client shows as plain rock, which is the server contradicting itself. Also finds block entities and storage, and can force the server to send the ground again.");
    }

    @Override
    public void onActivate() { found.clear(); announced.clear(); foundIn = mc.world == null ? null : mc.world.getRegistryKey(); leakPackets.clear(); if (leakEsp.get()) leaks.onEnable(); storagePackets.clear(); if (storageEsp.get()) storage.onEnable(); for (var part : parts) part.start(); }

    @Override
    public void onDeactivate() { for (var part : parts) part.stop(); found.clear(); announced.clear(); leaks.onDisable(); leakPackets.clear(); storage.onDisable(); storagePackets.clear(); }

    /** Amethyst always counts, matched with AmethystScan like every other module. */
    private static boolean isAmethyst(Block block) {
        return shama.addon.util.AmethystScan.isAmethystLike(block.getDefaultState());
    }

    private boolean wanted(BlockPos pos, Block block) {
        // A block turning to air is somebody breaking it, which is activity, not a hidden find.
        // deep-activity++ is the module for that; recording it here just fills the list with holes.
        if (mc.player == null || block == null || block == Blocks.AIR || block == Blocks.CAVE_AIR || block == Blocks.VOID_AIR) return false;
        if (belowYOnly.get() && pos.getY() > belowY.get()) return false;
        if (mc.player.getBlockPos().getSquaredDistance(pos) > (double) range.get() * range.get()) return false;
        if (isAmethyst(block)) return true;                   // amethyst is always worth keeping
        var it = block instanceof net.minecraft.block.ShulkerBoxBlock ? net.minecraft.item.Items.SHULKER_BOX : block.asItem();
        return it != net.minecraft.item.Items.AIR && watch.get().contains(it);
    }

    /** True when this position is further out than the server admits to sending chunks. */
    private boolean pastSendRange(BlockPos pos) {
        if (!beyondSendRange.get() || serverDistance <= 0 || mc.player == null) return false;
        int dx = Math.abs((pos.getX() >> 4) - mc.player.getChunkPos().x);
        int dz = Math.abs((pos.getZ() >> 4) - mc.player.getChunkPos().z);
        return Math.max(dx, dz) > serverDistance;
    }

    /** True when the client shows something here that cannot be right, going by the block the server just named. */
    private boolean looksHidden(BlockPos pos, Block block) {
        if (pastSendRange(pos)) return true;        // certain: chunk data never reached this far
        if (mc.world == null || !shama.addon.util.Geodes.LevelUtil.isLoaded(mc.world, pos.getX() >> 4, pos.getZ() >> 4)) return false;
        BlockState shown = mc.world.getBlockState(pos);
        if (shown.isOf(block)) return false;        // your client already draws it, so nothing was hidden
        if (!onlyHidden.get()) return true;
        if (shama.addon.util.Reveals.isFiller(shown.getBlock()) || shown.isOf(Blocks.TUFF)) return true;
        if (!shown.isAir() || somebodyNear(pos)) return false;
        // A crystal starts as a small bud, so a bigger one out of thin air was there all along. Anything else
        // that simply grows or gets laid in the open is ordinary.
        return block instanceof net.minecraft.block.BlockEntityProvider || isAmethyst(block) && block != Blocks.SMALL_AMETHYST_BUD;
    }

    /** Somebody you can see is close enough to have just placed it. */
    private boolean somebodyNear(BlockPos pos) {
        for (var pl : mc.world.getPlayers()) if (pl.squaredDistanceTo(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) < 64) return true;
        return false;
    }

    private void record(BlockPos pos, Block block, boolean hint, String what) {
        if (!wanted(pos, block)) return;
        // the server confirming a block you placed is not a hidden block coming to light, and a
        // sound or particle right where you stand is your own doing
        var self = shama.addon.util.SelfActivity.INSTANCE;
        if (self.placedByMe(pos)) return;
        if (hint && self.near(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 4)) return;
        if (!looksHidden(pos, block)) return;
        long key = pos.asLong();
        found.put(key, new long[]{System.currentTimeMillis(), hint ? 1 : 0});
        if (chat.get() && announced.add(key))
            shama.addon.util.Chat.info("[AntiAntiEsp] %s at %d, %d, %d, which the chunk data hid (%s)",
                block.getName().getString(), pos.getX(), pos.getY(), pos.getZ(), what);
    }

    /** The block a sound comes from, going by its name (block.chest.open), or null when it is not a block's own sound. */
    private static Block soundSource(PlaySoundS2CPacket p) {
        String[] parts = p.getSound().getIdAsString().replace("minecraft:", "").split("\\.");
        if (parts.length < 3 || !parts[0].equals("block")) return null;
        // these are made by whoever walks on it, hits it or builds with it, not by the block itself
        if (parts[2].equals("step") || parts[2].equals("fall") || parts[2].equals("hit") || parts[2].equals("place") || parts[2].equals("break")) return null;
        var id = net.minecraft.util.Identifier.tryParse(parts[1].equals("blastfurnace") ? "blast_furnace" : parts[1].equals("enchantment_table") ? "enchanting_table" : parts[1]);
        return id == null ? null : net.minecraft.registry.Registries.BLOCK.getOptionalValue(id).orElse(null);
    }

    /** The block a particle names, or null for particles that say nothing about what is there. */
    private static Block particleSource(ParticleS2CPacket p) {
        if (p.getParameters() instanceof net.minecraft.particle.BlockStateParticleEffect b) return b.getBlockState().getBlock();
        var id = net.minecraft.registry.Registries.PARTICLE_TYPE.getId(p.getParameters().getType());
        return id != null && id.getPath().contains("dripstone") ? Blocks.POINTED_DRIPSTONE : null;
    }

    private void changed(BlockPos pos, Block block, boolean listen) {
        // The one thing that removes a find: the server telling us this block is now something
        // we do not care about. A rescan coming back empty never removes anything.
        if (forgetOnUpdate.get() && !wanted(pos, block)) found.remove(pos.asLong());
        if (listen) record(pos, block, false, "block change");
    }

    @EventHandler
    private void onPacket(PacketEvent.Receive event) {
        if (mc.world == null || mc.player == null) return;

        if (event.packet instanceof BlockUpdateS2CPacket p)
            changed(p.getPos().toImmutable(), p.getState().getBlock(), fromBlockUpdates.get());
        else if (event.packet instanceof ChunkDeltaUpdateS2CPacket bulk)
            bulk.visitUpdates((bp, state) -> changed(bp.toImmutable(), state.getBlock(), fromBulkUpdates.get()));
        else if (fromBlockEntities.get() && event.packet instanceof BlockEntityUpdateS2CPacket be)
            record(be.getPos().toImmutable(), Leaks.BlockEntityLeakTracker.blockFromType(be.getBlockEntityType()), false, "block entity");
        else if (fromParticles.get() && event.packet instanceof ParticleS2CPacket p)
            record(BlockPos.ofFloored(p.getX(), p.getY(), p.getZ()), particleSource(p), true, "particles");
        else if (fromSounds.get() && event.packet instanceof PlaySoundS2CPacket p)
            record(BlockPos.ofFloored(p.getX(), p.getY(), p.getZ()), soundSource(p), true, "sound");
    }

    /**
     * The server announces how far it will send real chunks. Knowing it means anything reported
     * beyond that distance came from a channel the chunk data never covered, which is worth saying.
     */
    @EventHandler
    private void onServerDistance(PacketEvent.Receive event) {
        // matched by name, since this packet has been renamed between versions and naming the class
        // directly would stop the addon compiling if it moves again
        String n = event.packet.getClass().getSimpleName();
        if (!n.contains("ChunkLoadDistance") && !n.contains("SetChunkCacheRadius")) return;
        try {
            for (var m : event.packet.getClass().getMethods()) {
                if (m.getParameterCount() != 0 || m.getReturnType() != int.class) continue;
                int v = (int) m.invoke(event.packet);
                if (v > 1 && v <= 64) { serverDistance = v; break; }
            }
        } catch (Throwable ignored) {}
    }

    private int forceTick, sweepStep;

    /**
     * Claim a position or a view the server cannot check, then correct straight back inside the same
     * tick so nothing you see moves and the server never has cause to drag you back.
     */
    private void tryForce() {
        if (!forceData.get() || mc.player == null || mc.getNetworkHandler() == null) return;
        if (++forceTick < forceRate.get()) return;
        forceTick = 0;

        var net = mc.getNetworkHandler();
        double px = mc.player.getX(), py = mc.player.getY(), pz = mc.player.getZ();
        float realYaw = mc.player.getYaw(), realPitch = mc.player.getPitch();
        boolean ground = mc.player.isOnGround();

        float yaw = realYaw, pitch = realPitch;
        if (lookSweep.get()) {
            yaw = (360f / 8) * sweepStep - 180f;
            sweepStep = (sweepStep + 1) % 8;
            pitch = 60f;                                   // angled down as it sweeps
        } else if (lookDown.get()) {
            pitch = 90f;                                   // straight at the ground
        }

        double y = claimBelow.get() ? Math.min(py, claimY.get()) : py;

        if (lookDown.get() || lookSweep.get() || claimBelow.get()) {
            net.sendPacket(new net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket.Full(
                px, y, pz, yaw, pitch, ground, false));
            // put the truth back immediately; without this the server corrects you and you rubber-band
            net.sendPacket(new net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket.Full(
                px, py, pz, realYaw, realPitch, ground, false));
        }
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        tryForce();
        // positions only mean something in the world they came from
        if (mc.world != null && mc.world.getRegistryKey() != foundIn) { foundIn = mc.world.getRegistryKey(); found.clear(); announced.clear(); }
        // standing right next to one, with nothing there: it is gone
        if (mc.player != null && ++checkTick % 20 == 0) found.keySet().removeIf(k -> {
            BlockPos at = BlockPos.fromLong(k);
            return mc.player.getBlockPos().getSquaredDistance(at) < 36 && mc.world.getBlockState(at).isAir();
        });
        if (found.isEmpty() || forgetOnUpdate.get()) return;      // updates handle removal instead
        long cutoff = System.currentTimeMillis() - keepSeconds.get() * 1000L;
        found.entrySet().removeIf(e -> e.getValue()[0] < cutoff);
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (found.isEmpty() || mc.player == null) return;
        SettingColor bc = blockColor.get(), hc = hintColor.get();
        var cam = meteordevelopment.meteorclient.utils.render.RenderUtils.center;
        // two colour pairs for the whole frame instead of a fresh pair for every block
        Color bLine = new Color(bc.r, bc.g, bc.b, bc.a), bFill = new Color(bc.r, bc.g, bc.b, Math.min(120, bc.a / 3));
        Color hLine = new Color(hc.r, hc.g, hc.b, hc.a), hFill = new Color(hc.r, hc.g, hc.b, Math.min(120, hc.a / 3));
        var mode = shapeMode.get();
        boolean lines = tracers.get();
        double reach = (double) range.get() * range.get();

        for (Map.Entry<Long, long[]> e : found.entrySet()) {
            long k = e.getKey();
            int x = BlockPos.unpackLongX(k), y = BlockPos.unpackLongY(k), z = BlockPos.unpackLongZ(k);
            if (mc.player.squaredDistanceTo(x, y, z) > reach) continue;
            boolean hint = e.getValue()[1] == 1;
            Color line = hint ? hLine : bLine;
            event.renderer.box(x, y, z, x + 1, y + 1, z + 1, hint ? hFill : bFill, line, mode, 0);
            if (lines) event.renderer.line(cam.x, cam.y, cam.z, x + 0.5, y + 0.5, z + 0.5, line);
        }
    }

    @Override
    public String getInfoString() {
        if (found.isEmpty()) return null;
        return serverDistance > 0 ? found.size() + " (server " + serverDistance + ")" : Integer.toString(found.size());
    }

    // ------------------------------------------------------------------ leak ESP

    @EventHandler
    private void onLeakTick(TickEvent.Pre event) {
        leakPackets.drain(packet -> {
            if (leakEsp.get()) leaks.onPacketApplied(packet);
        });
        if (leakEsp.get()) leaks.onTick();
    }

    @EventHandler
    private void onLeakPacket(PacketEvent.Receive event) {
        if (!leakEsp.get()) return;
        leaks.onPacketReceiveNetty(event);
        leakPackets.offer(event.packet);
    }

    @EventHandler
    private void onLeakRender(Render3DEvent event) {
        if (leakEsp.get()) leaks.onRender3D(event);
    }

    // ------------------------------------------------------------------ storage ESP bypass

    @EventHandler
    private void onStorageTick(TickEvent.Pre event) {
        storagePackets.drain(packet -> {
            if (storageEsp.get()) storage.onPacketApplied(packet);
        });
        if (storageEsp.get()) storage.onTick();
    }

    @EventHandler
    private void onStoragePacket(PacketEvent.Receive event) {
        if (!storageEsp.get()) return;
        Packet<?> p = event.packet;
        if (p instanceof net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket || p instanceof BlockUpdateS2CPacket
            || p instanceof ChunkDeltaUpdateS2CPacket || p instanceof BlockEntityUpdateS2CPacket
            || p instanceof net.minecraft.network.packet.s2c.play.GameJoinS2CPacket) {
            storagePackets.offer(p);
        }
    }

    @EventHandler
    private void onStorageChunk(meteordevelopment.meteorclient.events.world.ChunkDataEvent event) {
        if (storageEsp.get() && event.chunk() != null) storage.chunkLoaded(event.chunk().getPos().toLong());
    }

    @EventHandler
    private void onStorageBlock(meteordevelopment.meteorclient.events.world.BlockUpdateEvent event) {
        if (storageEsp.get()) storage.blockUpdated(event.pos, event.newState);
    }

    @EventHandler
    private void onStorageRender(Render3DEvent event) {
        if (storageEsp.get()) storage.onRender3D(event);
    }

    /** One kind of storage block: whether it is shown, its colour, and its tracer. */
    private final class StorageType {
        final Setting<Boolean> enabled;
        final Setting<SettingColor> color;
        final Setting<Boolean> tracers;
        final Setting<SettingColor> tracerColor;

        StorageType(Setting<Boolean> enabled, Setting<SettingColor> color, Setting<Boolean> tracers, Setting<SettingColor> tracerColor) {
            this.enabled = enabled;
            this.color = color;
            this.tracers = tracers;
            this.tracerColor = tracerColor;
        }
    }

    /**
     * Storage ESP Bypass: finds storage from block states in chunk data, from the block entities chunk data lists, and
     * from block entity updates, then keeps each find per dimension until a block update says it is gone.
     */
    private final class StorageBypass {
        private final Map<net.minecraft.registry.RegistryKey<net.minecraft.world.World>, Long2ObjectOpenHashMap<StorageType>> detections = new java.util.HashMap<>();
        private final java.util.ArrayDeque<Long> queue = new java.util.ArrayDeque<>();
        private final java.util.Set<Long> queued = new java.util.HashSet<>();
        private final java.util.concurrent.ConcurrentLinkedQueue<Long> loadedChunks = new java.util.concurrent.ConcurrentLinkedQueue<>();

        private StorageType typeOf(Block block) {
            if (block instanceof net.minecraft.block.ChestBlock) {
                return stChest;
            } else if (block instanceof net.minecraft.block.EnderChestBlock) {
                return stEnderChest;
            } else if (block instanceof net.minecraft.block.ShulkerBoxBlock) {
                return stShulker;
            } else if (block instanceof net.minecraft.block.SpawnerBlock) {
                return stSpawner;
            } else if (block instanceof net.minecraft.block.AbstractFurnaceBlock) {
                return stFurnace;
            } else if (block instanceof net.minecraft.block.BarrelBlock) {
                return stBarrel;
            } else if (block instanceof net.minecraft.block.EnchantingTableBlock) {
                return stEnchanting;
            } else {
                return block instanceof net.minecraft.block.HopperBlock ? stHopper : null;
            }
        }

        private StorageType typeOf(net.minecraft.block.entity.BlockEntityType<?> type) {
            if (type == net.minecraft.block.entity.BlockEntityType.CHEST || type == net.minecraft.block.entity.BlockEntityType.TRAPPED_CHEST) {
                return stChest;
            } else if (type == net.minecraft.block.entity.BlockEntityType.ENDER_CHEST) {
                return stEnderChest;
            } else if (type == net.minecraft.block.entity.BlockEntityType.SHULKER_BOX) {
                return stShulker;
            } else if (type == net.minecraft.block.entity.BlockEntityType.MOB_SPAWNER) {
                return stSpawner;
            } else if (type == net.minecraft.block.entity.BlockEntityType.FURNACE || type == net.minecraft.block.entity.BlockEntityType.BLAST_FURNACE || type == net.minecraft.block.entity.BlockEntityType.SMOKER) {
                return stFurnace;
            } else if (type == net.minecraft.block.entity.BlockEntityType.BARREL) {
                return stBarrel;
            } else if (type == net.minecraft.block.entity.BlockEntityType.ENCHANTING_TABLE) {
                return stEnchanting;
            } else {
                return type == net.minecraft.block.entity.BlockEntityType.HOPPER ? stHopper : null;
            }
        }

        private StorageType typeOf(net.minecraft.block.entity.BlockEntityType<?> type, NbtCompound tag) {
            StorageType known = this.typeOf(type);
            if (known == null && tag != null) {
                net.minecraft.util.Identifier id = tag.getString("id").map(net.minecraft.util.Identifier::tryParse).orElse(null);
                return id == null ? null : this.typeOf(net.minecraft.registry.Registries.BLOCK_ENTITY_TYPE.get(id));
            } else {
                return known;
            }
        }

        void onEnable() {
            this.detections.clear();
            this.queue.clear();
            this.queued.clear();
            this.loadedChunks.clear();
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.world != null && client.player != null) {
                net.minecraft.util.math.ChunkPos center = client.player.getChunkPos();
                int radius = client.options.getClampedViewDistance() + 1;
                java.util.List<long[]> loaded = new java.util.ArrayList<>();

                for (int x = center.x - radius; x <= center.x + radius; x++) {
                    for (int z = center.z - radius; z <= center.z + radius; z++) {
                        net.minecraft.world.chunk.WorldChunk chunk = client.world.getChunkManager().getWorldChunk(x, z);
                        if (chunk != null) {
                            this.scanBlockEntities(chunk);
                            int dx = x - center.x;
                            int dz = z - center.z;
                            loaded.add(new long[]{net.minecraft.util.math.ChunkPos.toLong(x, z), (long) dx * dx + (long) dz * dz});
                        }
                    }
                }

                loaded.sort(java.util.Comparator.comparingLong(a -> a[1]));
                for (long[] entry : loaded) this.enqueue(entry[0]);
            }
        }

        void onDisable() {
            this.detections.clear();
            this.queue.clear();
            this.queued.clear();
            this.loadedChunks.clear();
        }

        void chunkLoaded(long chunkKey) {
            this.loadedChunks.offer(chunkKey);
        }

        private void enqueue(long chunkKey) {
            if (this.queued.add(chunkKey)) this.queue.add(chunkKey);
        }

        void onTick() {
            MinecraftClient client = MinecraftClient.getInstance();
            Long loaded;
            while ((loaded = this.loadedChunks.poll()) != null) this.enqueue(loaded);
            if (client.world == null || this.queue.isEmpty()) return;

            boolean optimized = Performance.optimizationsEnabled();
            long deadline = optimized
                ? Performance.PerformanceBudget.acquire(Performance.scanBudgetNanos())
                : System.nanoTime() + Performance.scanBudgetNanos();
            long started = System.nanoTime();
            try {
                Long key;
                while (System.nanoTime() < deadline && (key = this.queue.poll()) != null) {
                    this.queued.remove(key);
                    net.minecraft.world.chunk.WorldChunk chunk = client.world.getChunkManager().getWorldChunk(net.minecraft.util.math.ChunkPos.getPackedX(key), net.minecraft.util.math.ChunkPos.getPackedZ(key));
                    if (chunk != null) this.scanStates(client, chunk);
                }
            } finally {
                if (optimized) Performance.PerformanceBudget.record(started);
            }
        }

        /** The chunk scanner part: every block state in the chunk, so storage shows even when its block entity was held back. */
        private void scanStates(MinecraftClient client, net.minecraft.world.chunk.WorldChunk chunk) {
            int minX = chunk.getPos().getStartX();
            int minZ = chunk.getPos().getStartZ();
            int minSection = client.world.getBottomSectionCoord();
            net.minecraft.world.chunk.ChunkSection[] sections = chunk.getSectionArray();
            BlockPos.Mutable at = new BlockPos.Mutable();

            for (int si = 0; si < sections.length; si++) {
                net.minecraft.world.chunk.ChunkSection section = sections[si];
                if (section == null || section.isEmpty() || !section.hasAny(state -> this.typeOf(state.getBlock()) != null)) continue;
                int baseY = (minSection + si) << 4;

                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        for (int y = 0; y < 16; y++) {
                            BlockState state = section.getBlockState(x, y, z);
                            if (state.isAir()) continue;
                            StorageType type = this.typeOf(state.getBlock());
                            if (type != null) this.found(at.set(minX + x, baseY + y, minZ + z), type);
                        }
                    }
                }
            }
        }

        private void scanBlockEntities(net.minecraft.world.chunk.WorldChunk chunk) {
            for (net.minecraft.block.entity.BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                this.found(blockEntity.getPos(), this.typeOf(blockEntity.getType()));
            }
        }

        private void found(BlockPos pos, StorageType type) {
            MinecraftClient client = MinecraftClient.getInstance();
            if (type != null && client.world != null) {
                this.detections.computeIfAbsent(client.world.getRegistryKey(), k -> new Long2ObjectOpenHashMap<>()).put(pos.asLong(), type);
            }
        }

        private void gone(BlockPos pos) {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.world != null) {
                Long2ObjectOpenHashMap<StorageType> found = this.detections.get(client.world.getRegistryKey());
                if (found != null) found.remove(pos.asLong());
            }
        }

        private void blockChanged(BlockPos pos, BlockState state) {
            StorageType type = this.typeOf(state.getBlock());
            if (type != null) {
                this.found(pos, type);
            } else if (state.isAir()) {
                this.gone(pos);
            }
        }

        void blockUpdated(BlockPos pos, BlockState state) {
            if (state == null) return;
            this.blockChanged(pos.toImmutable(), state);
        }

        void onPacketApplied(Packet<?> packet) {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.world == null) return;
            if (packet instanceof net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket chunkData) {
                chunkData.getChunkData()
                    .getBlockEntities(chunkData.getChunkX(), chunkData.getChunkZ())
                    .accept((pos, type, tag) -> this.found(pos, this.typeOf(type, tag)));
                net.minecraft.world.chunk.WorldChunk chunk = client.world.getChunkManager().getWorldChunk(chunkData.getChunkX(), chunkData.getChunkZ());
                if (chunk != null) this.scanBlockEntities(chunk);
            } else if (packet instanceof BlockUpdateS2CPacket update) {
                this.blockChanged(update.getPos(), update.getState());
            } else if (packet instanceof ChunkDeltaUpdateS2CPacket delta) {
                delta.visitUpdates((pos, state) -> this.blockChanged(pos.toImmutable(), state));
            } else if (packet instanceof BlockEntityUpdateS2CPacket entity) {
                this.found(entity.getPos(), this.typeOf(entity.getBlockEntityType(), entity.getNbt()));
            } else if (packet instanceof net.minecraft.network.packet.s2c.play.GameJoinS2CPacket) {
                this.detections.clear();
                this.queue.clear();
                this.queued.clear();
            }
        }

        private float distanceFade(double dist) {
            if (dist <= 64.0) {
                return 1.0F;
            } else {
                float t = (float) Math.min(1.0, (dist - 64.0) / 192.0);
                return 1.0F - 0.55F * t * t;
            }
        }

        void onRender3D(Render3DEvent event) {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.world == null || client.player == null) return;
            Long2ObjectOpenHashMap<StorageType> found = this.detections.get(client.world.getRegistryKey());
            if (found == null || found.isEmpty()) return;
            Vec3d eye = client.player.getCameraPosVec(event.tickDelta);
            double range = storageRange.get();
            boolean fade = storageFade.get();
            double fillAlpha = storageFillAlpha.get();
            boolean tracers = storageTracers.get();
            ShapeMode mode = storageShape.get();

            for (Long2ObjectMap.Entry<StorageType> entry : found.long2ObjectEntrySet()) {
                StorageType type = entry.getValue();
                if (!type.enabled.get()) continue;
                long key = entry.getLongKey();
                int x = BlockPos.unpackLongX(key), y = BlockPos.unpackLongY(key), z = BlockPos.unpackLongZ(key);
                double dist = eye.distanceTo(new Vec3d(x + 0.5, y + 0.5, z + 0.5));
                if (dist > range) continue;
                float alpha = fade ? this.distanceFade(dist) : 1.0F;
                SettingColor c = type.color.get();
                Color line = new Color(c.r, c.g, c.b, Math.round(c.a * alpha));
                Color side = new Color(c.r, c.g, c.b, (int) Math.round(255 * fillAlpha * alpha));
                event.renderer.box(x, y, z, x + 1, y + 1, z + 1, side, line, mode, 0);
                if (tracers && type.tracers.get()) {
                    SettingColor t = type.tracerColor.get();
                    event.renderer.line(RenderUtils.center.x, RenderUtils.center.y, RenderUtils.center.z, x + 0.5, y + 0.5, z + 0.5, new Color(t.r, t.g, t.b, Math.round(t.a * alpha)));
                }
            }
        }
    }

    /** Block entity debug, drawn with Meteor's renderer: boxes, tracers and a beam over spawners. */
    private final class LeakEsp {
        private final Leaks.LightLeakScanner lightScanner = new Leaks.LightLeakScanner();
        private final Long2ObjectOpenHashMap<Block> layer = new Long2ObjectOpenHashMap<>();
        private final LongOpenHashSet spawners = new LongOpenHashSet();
        private int seenGeneration;
        private int ticks;
        private String lastSummary = "";

        void onEnable() {
            Leaks.BlockEntityLeakTracker.recordAdditions(true);
            this.resync();
            this.restartLightScan();
        }

        void onDisable() {
            Leaks.BlockEntityLeakTracker.recordAdditions(false);
            this.lightScanner.clear();
            this.layer.clear();
            this.spawners.clear();
        }

        void restartLightScan() {
            this.lightScanner.clear();
            MinecraftClient mc = MinecraftClient.getInstance();
            if (AntiAntiEsp.this.isActive() && leakEsp.get() && this.lightLeaksOn() && mc.world != null && mc.player != null) {
                this.lightScanner.queueLoaded(mc.world, mc.player.getBlockPos(), mc.options.getClampedViewDistance());
            }
        }

        private boolean lightLeaksOn() {
            return leakHints.get() && leakLightLeaks.get();
        }

        void resync() {
            if (AntiAntiEsp.this.isActive() && leakEsp.get()) {
                this.layer.clear();
                this.spawners.clear();
                this.seenGeneration = Leaks.BlockEntityLeakTracker.generation();

                while (Leaks.BlockEntityLeakTracker.pollAdded() != null) {
                }

                for (Map.Entry<BlockPos, Leaks.BlockEntityLeakTracker.Entry> entry : Leaks.BlockEntityLeakTracker.view().entrySet()) {
                    this.accept(entry.getKey(), entry.getValue());
                }
            }
        }

        void onPacketApplied(Packet<?> packet) {
            if (this.lightLeaksOn()) {
                this.lightScanner.onPacketApplied(packet);
            }
        }

        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (this.lightLeaksOn() && mc.world != null) {
                this.lightScanner.tick(mc.world);
            }

            if (++this.ticks % 1200 == 0) {
                this.logSources();
            }

            if (Leaks.BlockEntityLeakTracker.generation() != this.seenGeneration) {
                this.resync();
            } else {
                int announcedNow = 0;
                int more = 0;

                BlockPos pos;
                while ((pos = Leaks.BlockEntityLeakTracker.pollAdded()) != null) {
                    Leaks.BlockEntityLeakTracker.Entry entry = Leaks.BlockEntityLeakTracker.view().get(pos);
                    if (entry != null && this.accept(pos, entry) && leakChat.get()) {
                        if (announcedNow < 5) {
                            this.announce(pos, entry);
                            announcedNow++;
                        } else {
                            more++;
                        }
                    }
                }

                if (more > 0) {
                    ModuleChat.send(AntiAntiEsp.this, ModuleChat.body().text("+").value(more).text(" more"));
                }
            }
        }

        private void logSources() {
            String summary = "chunk="
                + Leaks.BlockEntityLeakTracker.count(Leaks.BlockEntityLeakTracker.Source.CHUNK)
                + " data="
                + Leaks.BlockEntityLeakTracker.count(Leaks.BlockEntityLeakTracker.Source.DATA)
                + " event="
                + Leaks.BlockEntityLeakTracker.count(Leaks.BlockEntityLeakTracker.Source.EVENT)
                + " sound="
                + Leaks.BlockEntityLeakTracker.count(Leaks.BlockEntityLeakTracker.Source.SOUND)
                + " light="
                + Leaks.BlockEntityLeakTracker.count(Leaks.BlockEntityLeakTracker.Source.LIGHT);
            if (!summary.equals(this.lastSummary)) {
                this.lastSummary = summary;
                ShamaAddon.LOG.info("[Shama] Leak ESP sources: {}", summary);
            }
        }

        private boolean accept(BlockPos pos, Leaks.BlockEntityLeakTracker.Entry entry) {
            if (entry.real() || leakHints.get() && (entry.source() != Leaks.BlockEntityLeakTracker.Source.LIGHT || leakLightLeaks.get())) {
                Block block = entry.block();
                if (!this.passesDetection(pos)) {
                    return false;
                } else if (leakBlockFilter.get() && block != Blocks.AIR && !leakBlocks.get().contains(block)) {
                    return false;
                } else {
                    this.layer.put(pos.asLong(), block);
                    if (block == Blocks.SPAWNER) {
                        this.spawners.add(pos.asLong());
                    }

                    return true;
                }
            } else {
                return false;
            }
        }

        private void announce(BlockPos pos, Leaks.BlockEntityLeakTracker.Entry entry) {
            NbtCompound tag = entry.tag();
            ModuleChat.Body body = ModuleChat.body().name(entry.block() == Blocks.AIR ? "Hidden block" : entry.block().getName().getString());
            if (!entry.real()) {
                body.text(" (from " + entry.source().name().toLowerCase() + ")");
            }

            String mob = tag == null
                ? null
                : tag.getCompound("SpawnData").flatMap(data -> data.getCompound("entity")).flatMap(entity -> entity.getString("id")).orElse(null);
            if (mob != null) {
                body.text(" (").value(mob.replace("minecraft:", "")).text(")");
            }

            body.text(" at ").coords(pos.getX(), pos.getY(), pos.getZ());
            if (leakShowNbt.get() && tag != null) {
                String snbt = tag.toString();
                if (snbt.length() > 200) {
                    snbt = snbt.substring(0, 200) + "...";
                }

                Text full = NbtHelper.toPrettyPrintedText(tag);
                body.append(Text.literal(" " + snbt).styled(style -> style.withHoverEvent(new HoverEvent.ShowText(full))));
            }

            ModuleChat.send(AntiAntiEsp.this, body);
        }

        private boolean passesDetection(BlockPos pos) {
            return switch (leakDetection.get()) {
                case Below_Zero -> pos.getY() < 0;
                case Below_20 -> pos.getY() < -20;
                case Below_30 -> pos.getY() < -30;
                default -> true;
            };
        }

        /** Anti-ESP that swaps a real block entity for air or stone is undone on your client. One that was broken, or that you are standing next to, really is gone. */
        void onPacketReceiveNetty(PacketEvent.Receive event) {
            if (event.packet instanceof BlockUpdateS2CPacket packet) {
                if (Leaks.BlockEntityLeakTracker.containsReal(packet.getPos()) && !Leaks.BlockEntityLeakTracker.brokenHere(packet.getPos())
                    && !shama.addon.util.SelfActivity.INSTANCE.near(packet.getPos().getX(), packet.getPos().getY(), packet.getPos().getZ(), 8)) {
                    BlockState state = packet.getState();
                    if (state.isAir() || state.isOf(Blocks.STONE) || state.isOf(Blocks.DEEPSLATE)) {
                        event.cancel();
                    }
                }
            }
        }

        void onRender3D(Render3DEvent event) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.player == null) return;
            Vec3d eye = mc.player.getCameraPosVec(event.tickDelta);
            double rangeSq = leakRange.get() * leakRange.get();
            for (Long2ObjectMap.Entry<Block> e : this.layer.long2ObjectEntrySet()) {
                BlockPos pos = BlockPos.fromLong(e.getLongKey());
                if (eye.squaredDistanceTo(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > rangeSq) continue;
                SettingColor side = e.getValue() == Blocks.AIR ? leakHintColor.get() : leakColor.get();
                Color line = new Color(side.r, side.g, side.b, 255);
                event.renderer.box(pos, side, line, leakShape.get(), 0);
                if (leakTracers.get()) {
                    Color tracer = leakCustomTracerColor.get() ? leakTracerColor.get() : line;
                    event.renderer.line(RenderUtils.center.x, RenderUtils.center.y, RenderUtils.center.z, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, tracer);
                }
            }

            if (!this.spawners.isEmpty()) {
                Color beam = new Color(leakColor.get().r, leakColor.get().g, leakColor.get().b, 255);
                LongIterator it = this.spawners.iterator();
                while (it.hasNext()) {
                    BlockPos pos = BlockPos.fromLong(it.nextLong());
                    if (!(eye.squaredDistanceTo(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5) > rangeSq)) {
                        event.renderer.box(pos.getX() + 0.3, pos.getY() + 1.0, pos.getZ() + 0.3, pos.getX() + 0.7, pos.getY() + 257.0, pos.getZ() + 0.7, beam, beam, ShapeMode.Lines, 0);
                    }
                }
            }
        }
    }
}
