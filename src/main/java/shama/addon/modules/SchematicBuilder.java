package shama.addon.modules;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import shama.addon.donut.Sniper.AhPurchase;
import shama.addon.pvp.PvpKit.Aim;
import shama.addon.util.Builders.BaritoneCompat;
import shama.addon.util.Builders.BlockStateUtil;
import shama.addon.util.Builders.BlockUser;
import shama.addon.util.Builders.Breaker;
import shama.addon.util.Builders.Bridger;
import shama.addon.util.Builders.BuildOrder;
import shama.addon.util.Builders.BuildScan;
import shama.addon.util.Builders.BuildScope;
import shama.addon.util.Builders.CellFiller;
import shama.addon.util.Builders.Climber;
import shama.addon.util.Builders.DonutSell;
import shama.addon.util.Builders.EasyPlace;
import shama.addon.util.Autopilot.Eater;
import shama.addon.util.Glyphs.FoglessLines;
import shama.addon.util.Autopilot.Hands;
import shama.addon.util.Builders.Hop;
import shama.addon.util.Builders.InventoryPickSourceMode;
import shama.addon.util.Builders.Litematica;
import shama.addon.util.Bridge.ModuleChat;
import shama.addon.util.Builders.PlacementConfig;
import shama.addon.util.Builders.PlacementManager;
import shama.addon.util.Builders.PlacementUtil;
import shama.addon.util.Builders.Relogger;
import shama.addon.util.Builders.Scaffold;
import shama.addon.util.Builders.ScaffoldStore;
import shama.addon.util.Builders.SchematicManager;
import shama.addon.util.Builders.StandPlanner;
import shama.addon.util.Builders.StateRules;
import shama.addon.util.Builders.Walker;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Map.Entry;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.FallingBlock;
import net.minecraft.block.FluidBlock;
import net.minecraft.block.ObserverBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.AbstractSignEditScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.fluid.FluidState;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.BlockPos.Mutable;
import net.minecraft.util.math.Direction.Type;

/**
 * Schematic Builder++ — builds a litematica schematic by hand, the way a person would.
 *
 * Litematica's own printer, and Baritone's build command, both work by asking the server to place a
 * block wherever you point. They get the job done and they get you kicked, because the requests
 * arrive at a machine's pace, from angles a person would never hold, against faces a person could
 * never have clicked.
 *
 * This does the same job through the ordinary placement path instead. Every block goes down against
 * a face that is genuinely there, aimed at with a rotation that is actually sent and eased into
 * rather than snapped to, at a pace that wanders and tires. Where the schematic wants a block in
 * mid-air it puts scaffolding underneath and takes it away afterwards, and where it cannot even do
 * that it moves on and comes back rather than asking the server to accept a block floating on
 * nothing.
 *
 * The other half of the problem is what happens when a placement does not land. A printer that keeps
 * retrying the same impossible block is both obvious and useless, so each position gets a small
 * number of attempts, then goes to the back of the queue, and finally gets left alone and reported.
 * It never spins on one spot.
 *
 * The engine setting swaps in one of the old client's engines instead, both reading the active Litematica placements
 * (Litematica must be installed): its schematic builder, which builds layer by layer, buys missing blocks on the
 * DonutSMP auction house, walks with Baritone and climbs on leaves, or its easy place printer.
 */
public class SchematicBuilder extends Module {
    public enum Walk {
        /** You move yourself; it builds whatever comes within reach. */
        Manual,
        /** Baritone walks you to the next unfinished part, then stops so every block goes down by hand. */
        Baritone
    }

    public enum Engine {
        Shama("Shama builder"), Old_Client("Old client builder"), Easy_Place("Easy place");

        private final String label;

        Engine(String label) { this.label = label; }

        /** Whether this engine can run: the old client engines read Litematica's placements, so they need it installed. */
        public boolean usable() { return this == Shama || Litematica.present(); }

        @Override public String toString() { return usable() ? label : label + " (needs Litematica)"; }
    }

    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Engine> engine = sg.add(new EnumSetting.Builder<Engine>().name("engine").description("Shama builder is this module's own builder: it reads a .litematic file and places by hand. Old client builder is the old client's schematic builder: it builds the active Litematica placement layer by layer, buying blocks on the DonutSMP auction house, walking with Baritone and climbing on leaves. Easy place is the old client's printer: it places what the active Litematica placements are missing. Both old client engines need Litematica installed: without it they show as needing Litematica and cannot be picked.").defaultValue(Engine.Shama).onChanged(v -> {
        if (!v.usable()) {
            ModuleChat.send(this, ModuleChat.body().warn(v.label + " needs Litematica").text(", which is not installed. Staying on Shama builder."));
            this.engine.set(Engine.Shama);
            return;
        }
        if (isActive() && this.running != v) toggle();
    }).build());

    private final Setting<String> fileName = sg.add(new StringSetting.Builder()
        .name("schematic")
        .description("File to build, from the schematics folder in your Minecraft directory. Include the .litematic on the end. Litematica writes there by default, so anything you have saved should already be sitting in it.")
        .defaultValue("build.litematic").build());

    private final Setting<Boolean> loadNow = sg.add(new BoolSetting.Builder()
        .name("reload")
        .description("Read the file again. Turn this on after changing the name above, or after editing the schematic — it switches itself back off once the file is in.")
        .defaultValue(false).build());

    private final Setting<Boolean> originHere = sg.add(new BoolSetting.Builder()
        .name("origin-at-me")
        .description("Put the corner of the schematic where you are standing when it loads. Off uses the coordinates saved inside the file, which is what you want if the schematic was cut from this world in the first place.")
        .defaultValue(true).build());

    // ---------------------------------------------------------------- pace
    private final SettingGroup sgPace = settings.createGroup("Pace");

    private final Setting<Integer> baseDelay = sgPace.add(new IntSetting.Builder()
        .name("delay")
        .description("Ticks between placements, before any variation. Around 4 is a brisk but believable rate; 2 is faster than most people can click steadily.")
        .defaultValue(4).min(1).max(40).sliderRange(2, 15).build());

    private final Setting<Integer> jitter = sgPace.add(new IntSetting.Builder()
        .name("variation")
        .description("How much that delay wanders, as a percent. Nobody places blocks on a metronome, and a perfectly even interval is one of the easiest things to spot in a packet log.")
        .defaultValue(40).min(0).max(90).sliderRange(10, 70).build());

    private final Setting<Boolean> breaks = sgPace.add(new BoolSetting.Builder()
        .name("pauses")
        .description("Stop occasionally for a moment, the way somebody does when they look at what they are doing. Long unbroken runs of placements at a steady rate are what a printer looks like.")
        .defaultValue(true).build());

    private final Setting<Integer> breakChance = sgPace.add(new IntSetting.Builder()
        .name("pause-chance")
        .description("Roughly how often to stop, as a percent chance per placement.")
        .defaultValue(3).min(1).max(30).sliderRange(1, 12).visible(breaks::get).build());

    private final Setting<Integer> breakLength = sgPace.add(new IntSetting.Builder()
        .name("pause-length")
        .description("How long a pause lasts, in ticks. It varies either side of this.")
        .defaultValue(20).min(5).max(200).sliderRange(10, 80).visible(breaks::get).build());

    // ---------------------------------------------------------------- aiming
    private final SettingGroup sgAim = settings.createGroup("Aiming");

    private final Setting<Boolean> sendRotations = sgAim.add(new BoolSetting.Builder()
        .name("send-rotations")
        .description("Actually turn towards each block before placing it. This is the single most important thing here: a placement that arrives while you are facing somewhere else is the clearest possible sign of a printer, and most anarchy checks look for exactly that.")
        .defaultValue(true).build());

    private final Setting<Double> aimNoise = sgAim.add(new DoubleSetting.Builder()
        .name("aim-noise")
        .description("How far the aim wanders off centre each time, in degrees. Hitting the exact centre of a block face every single time is not something a hand does.")
        .defaultValue(2.5).min(0).max(15).sliderRange(0, 8).decimalPlaces(1).visible(sendRotations::get).build());

    private final Setting<Boolean> smoothTurning = sgAim.add(new BoolSetting.Builder()
        .name("smooth-turning")
        .description("Turn towards each block over several ticks instead of snapping to it. A head that jumps instantly from one exact angle to the next is the thing rotation checks are built to notice, and easing between them costs nothing but a few ticks.")
        .defaultValue(true).visible(sendRotations::get).build());

    private final Setting<Double> turnSpeed = sgAim.add(new DoubleSetting.Builder()
        .name("turn-speed")
        .description("How far the aim can move in one tick, in degrees. Lower looks more deliberate and builds more slowly; higher gets closer to snapping.")
        .defaultValue(22).min(3).max(180).sliderRange(8, 60).decimalPlaces(0)
        .visible(smoothTurning::get).build());

    private final Setting<Boolean> overshoot = sgAim.add(new BoolSetting.Builder()
        .name("overshoot")
        .description("Go slightly past the block and settle back, the way a hand does when it moves quickly. Landing exactly on target every time, from any distance, is not something a mouse produces.")
        .defaultValue(true).visible(smoothTurning::get).build());

    private final Setting<Boolean> packetRotations = sgAim.add(new BoolSetting.Builder()
        .name("packet-rotations (risky)")
        .description("Turn only the server's idea of where you are looking and leave your screen still. It does that by sending a look packet of its own on top of the game's normal movement packet, and timer checks on anarchy servers count exactly that, so it is off by default. With it off your view turns for real and the game's own packet carries the aim, one movement packet a tick like normal play.")
        .defaultValue(false).visible(sendRotations::get).build());

    private final Setting<Boolean> varyFace = sgAim.add(new BoolSetting.Builder()
        .name("vary-face")
        .description("When more than one neighbouring face would work, pick between them rather than always taking the same one. A build placed entirely off one face has a signature you can see in the packets.")
        .defaultValue(true).build());

    private final Setting<Boolean> varySpot = sgAim.add(new BoolSetting.Builder()
        .name("vary-hit-spot")
        .description("Aim at a different point within the face each time instead of dead centre. Cheap, and it removes another repeating number from every placement you send.")
        .defaultValue(true).build());

    private final Setting<Double> reach = sgAim.add(new DoubleSetting.Builder()
        .name("reach")
        .description("How far away a block can be and still be placed. Vanilla allows a little under five, and going past that is rejected outright by most servers, so this stays inside it.")
        .defaultValue(4.2).min(1).max(5).sliderRange(2, 4.5).decimalPlaces(1).build());

    // ---------------------------------------------------------------- support
    private final SettingGroup sgSupport = settings.createGroup("Support");

    private final Setting<Boolean> scaffold = sgSupport.add(new BoolSetting.Builder()
        .name("scaffolding")
        .description("Where the schematic wants a block with nothing to place it against, put a temporary block underneath first. This is the honest way to build into open air — the alternative is asking the server to accept a block floating on nothing, which is what gets printers caught. If there is nothing to scaffold with, it simply builds the rest and comes back.")
        .defaultValue(true).build());

    private final Setting<Boolean> cleanScaffold = sgSupport.add(new BoolSetting.Builder()
        .name("remove-scaffolding")
        .description("Take the temporary blocks back out once the parts they were holding up are finished. Only the ones this module put down are touched, so it can never eat its own work.")
        .defaultValue(true).visible(scaffold::get).build());

    private final Setting<Boolean> skipUnsupported = sgSupport.add(new BoolSetting.Builder()
        .name("skip-if-no-support")
        .description("With scaffolding off, leave anything that has nothing to place against rather than trying anyway. Trying anyway is the easy-place behaviour this module exists to avoid.")
        .defaultValue(true).visible(() -> !scaffold.get()).build());

    // ---------------------------------------------------------------- mistakes
    private final SettingGroup sgFail = settings.createGroup("Mistakes");

    private final Setting<Boolean> misclicks = sgFail.add(new BoolSetting.Builder()
        .name("misclicks")
        .description("Occasionally fumble one and take an extra moment before trying again. A build that goes down without a single hesitation over thousands of blocks is not something a person produces, and the cost is a handful of wasted ticks.")
        .defaultValue(true).build());

    private final Setting<Integer> misclickChance = sgFail.add(new IntSetting.Builder()
        .name("misclick-chance")
        .description("How often that happens, as a percent.")
        .defaultValue(2).min(1).max(20).sliderRange(1, 8).visible(misclicks::get).build());

    private final Setting<Boolean> fatigue = sgFail.add(new BoolSetting.Builder()
        .name("fatigue")
        .description("Slow down gradually over a long build, then recover after a pause. People do not hold the same rate for an hour, and a constant one across thousands of placements stands out more than any single packet does.")
        .defaultValue(true).build());

    private final Setting<Integer> attempts = sgFail.add(new IntSetting.Builder()
        .name("attempts")
        .description("How many times to try one position before setting it aside. Retrying forever is what makes a stuck printer obvious, and it never fixes anything.")
        .defaultValue(3).min(1).max(10).sliderRange(1, 6).build());

    private final Setting<Boolean> requeue = sgFail.add(new BoolSetting.Builder()
        .name("come-back-later")
        .description("Send a position that failed to the back of the queue instead of giving up on it. Most failures are because something else is not built yet, so by the time it comes round again the problem has usually solved itself.")
        .defaultValue(true).build());

    private final Setting<Boolean> fixWrong = sgFail.add(new BoolSetting.Builder()
        .name("fix-wrong-blocks")
        .description("Break and replace anything already standing where the schematic wants something else. Off builds around whatever is in the way, which is safer on a server where breaking is watched.")
        .defaultValue(false).build());

    private final Setting<Boolean> report = sgFail.add(new BoolSetting.Builder()
        .name("report")
        .description("Say in chat what was placed, what was skipped and why, as it goes.")
        .defaultValue(true).build());

    // ---------------------------------------------------------------- walking
    private final SettingGroup sgWalk = settings.createGroup("Walking");

    private final Setting<Walk> walkMode = sgWalk.add(new EnumSetting.Builder<Walk>()
        .name("movement")
        .description("How you get around the build. Manual leaves the walking to you and builds whatever comes within reach. Baritone uses Baritone's pathfinding to take you to the next unfinished part — lowest layer first, nearest block first, the way its own build command goes about it — then stops, so every block still goes down through the same eased, humanised placement as manual. Baritone never places or breaks anything in the build itself.")
        .defaultValue(Walk.Manual).build());

    private final Setting<Integer> walkRange = sgWalk.add(new IntSetting.Builder()
        .name("stop-distance")
        .description("How close Baritone brings you to the next block before handing back, in blocks. It has to be inside your reach, and a little short of it looks less like a bot parking at the exact limit.")
        .defaultValue(3).min(1).max(4).sliderRange(1, 4).visible(() -> walkMode.get() == Walk.Baritone).build());

    private final Setting<Boolean> bridging = sgWalk.add(new BoolSetting.Builder()
        .name("let-baritone-bridge (risky)")
        .description("Allow Baritone to pillar and bridge with its throwaway blocks to reach higher layers. Without it, parts of the build Baritone cannot walk to are skipped with a message. With it, Baritone places those blocks at its own pace rather than through the humanised path — exactly what this module exists to avoid — and they can land inside the build, so it is off by default.")
        .defaultValue(false).visible(() -> walkMode.get() == Walk.Baritone).build());

    // ---------------------------------------------------------------- render
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Boolean> preview = sgRender.add(new BoolSetting.Builder()
        .name("preview").description("Draw what is still to be built.").defaultValue(true).build());
    private final Setting<Integer> previewRange = sgRender.add(new IntSetting.Builder()
        .name("preview-range").description("How far the preview reaches, in blocks.")
        .defaultValue(48).min(4).max(256).sliderRange(16, 128).visible(preview::get).build());
    private final Setting<SettingColor> todoColor = sgRender.add(new ColorSetting.Builder()
        .name("todo-color").description("Colour for blocks still to place.")
        .defaultValue(new SettingColor(90, 190, 255, 60)).visible(preview::get).build());
    private final Setting<SettingColor> stuckColor = sgRender.add(new ColorSetting.Builder()
        .name("stuck-color").description("Colour for the ones it gave up on, so you can see what needs a hand.")
        .defaultValue(new SettingColor(255, 70, 70, 110)).visible(preview::get).build());

    /** One block the schematic wants, and how many times we have tried to put it there. */
    private static final class Target {
        final BlockPos pos;
        final BlockState state;
        int tries;
        /** A scaffold block rather than part of the schematic. */
        boolean temp;
        Target(BlockPos pos, BlockState state) { this.pos = pos; this.state = state; }
    }

    private final List<Target> queue = new ArrayList<>();
    private final Set<Long> stuck = new HashSet<>();
    private final Set<Long> scaffoldPlaced = new HashSet<>();
    private int timer, pausedFor, placed, skipped;
    /** Where the aim actually is right now, so it can be walked towards the target rather than snapped. */
    private float curYaw, curPitch;
    private boolean aimStarted;
    private int sinceBreak;
    /** The block we have committed to, and where on it we are aiming. */
    private Target locked;
    private Vec3d lockedHit;
    private Direction lockedFace;
    private float aimYaw, aimPitch, settleYaw, settlePitch;
    private boolean settlePending;
    private int aimedFor;
    /** Every position the schematic wants filled, built or not. Scaffolding never touches these. */
    private final Set<Long> targetPositions = new HashSet<>();
    /** Something being mined out: the wrong block in the way, or finished scaffolding. */
    private BlockPos breaking;
    private Direction breakFace;
    private Target breakFor;
    private int breakTicks, breakAimed;
    /** Where Baritone is taking us, if anywhere. */
    private boolean walking, warnedNoBaritone;
    private BlockPos walkGoal;
    private int walkIdle;
    private String status = "nothing loaded";

    public SchematicBuilder() {
        super(shama.addon.ShamaAddon.PLAYER, "schematic-builder++",
            "Builds a litematica schematic through the ordinary placement path — real rotations eased into rather than snapped to, real faces, scaffolding instead of blocks floating on nothing, and a pace that wanders and tires. Can let Baritone do the walking while every block still goes down by hand. The engine setting also runs the old client's schematic builder or easy place on your Litematica placements.");
    }

    // ------------------------------------------------------------------ old client engines

    private final SettingGroup sgOb = settings.createGroup("Old client builder");
    private final Setting<Boolean> obBuyFromAh = sgOb.add(new BoolSetting.Builder().name("old-buy-from-ah").description("Buy blocks you are missing from the DonutSMP auction house.").defaultValue(true).visible(() -> engine.get() == Engine.Old_Client).build());
    private final Setting<String> obMaxPerListing = sgOb.add(new StringSetting.Builder().name("old-max-per-listing").description("Most to pay for one auction house listing, e.g. 10m.").defaultValue("10m").visible(() -> obBuyFromAh.get() && engine.get() == Engine.Old_Client).build());
    private final Setting<String> obBudget = sgOb.add(new StringSetting.Builder().name("old-budget").description("Most to spend in total, e.g. 500m. Empty means no limit.").defaultValue("").visible(() -> obBuyFromAh.get() && engine.get() == Engine.Old_Client).build());
    private final Setting<Integer> obRefresh = sgOb.add(new IntSetting.Builder().name("old-refresh").description("How often to refresh the auction house while buying, in milliseconds.").defaultValue(1000).range(300, 3000).sliderRange(300, 3000).visible(() -> obBuyFromAh.get() && engine.get() == Engine.Old_Client).build());
    private final Setting<Boolean> obClimb = sgOb.add(new BoolSetting.Builder().name("old-climb").description("Pillar up on leaves to reach high layers.").defaultValue(true).visible(() -> engine.get() == Engine.Old_Client).build());
    private final Setting<Boolean> obSupportLeaves = sgOb.add(new BoolSetting.Builder().name("old-support-leaves").description("Put leaves under blocks that need support while building.").defaultValue(true).visible(() -> engine.get() == Engine.Old_Client).build());
    private final Setting<Boolean> obWalk = sgOb.add(new BoolSetting.Builder().name("old-walk").description("Walk with Baritone between build spots, when Baritone is installed; otherwise the builder's own planner walks.").defaultValue(false).visible(() -> engine.get() == Engine.Old_Client).build());
    private final Setting<Boolean> obCrafterSlots = sgOb.add(new BoolSetting.Builder().name("old-crafter-slots").description("Set crafters' disabled slots to match the schematic.").defaultValue(true).visible(() -> engine.get() == Engine.Old_Client).build());
    private final Setting<Boolean> obClickStates = sgOb.add(new BoolSetting.Builder().name("old-click-states").description("Click repeaters and comparators into the schematic's delay and mode.").defaultValue(true).visible(() -> engine.get() == Engine.Old_Client).build());
    private final Setting<Boolean> obPlaceWater = sgOb.add(new BoolSetting.Builder().name("old-place-water").description("Place the schematic's water and lava.").defaultValue(true).visible(() -> engine.get() == Engine.Old_Client).build());
    private final Setting<Boolean> obSellLeftovers = sgOb.add(new BoolSetting.Builder().name("old-sell-leftovers").description("Sell blocks left over afterwards with /sell.").defaultValue(true).visible(() -> engine.get() == Engine.Old_Client).build());
    private final Setting<Boolean> obKeepTotem = sgOb.add(new BoolSetting.Builder().name("old-keep-totem").description("Keep a totem in your offhand while building.").defaultValue(true).visible(() -> engine.get() == Engine.Old_Client).build());
    private final Setting<Boolean> obRelogOnGhosts = sgOb.add(new BoolSetting.Builder().name("old-relog-ghosts").description("Relog when the world fills with ghost blocks, to get the real ones back.").defaultValue(true).visible(() -> engine.get() == Engine.Old_Client).build());
    private final Setting<Boolean> obPlaceTnt = sgOb.add(new BoolSetting.Builder().name("old-place-tnt").description("Also place TNT from the schematic.").defaultValue(false).visible(() -> engine.get() == Engine.Old_Client).build());
    private final Setting<Boolean> obMachineLast = sgOb.add(new BoolSetting.Builder().name("old-machine-last").description("Place pistons and observers last, so they do not fire while the build goes up.").defaultValue(true).visible(() -> engine.get() == Engine.Old_Client).build());
    private final Setting<Boolean> obFlipLevers = sgOb.add(new BoolSetting.Builder().name("old-flip-levers").description("Flip levers into the schematic's position.").defaultValue(true).visible(() -> engine.get() == Engine.Old_Client).build());
    private final Setting<Boolean> obRelaxFacing = sgOb.add(new BoolSetting.Builder().name("old-relax-facing").description("When a block cannot be placed facing the right way, place it anyway and fix it later.").defaultValue(true).visible(() -> engine.get() == Engine.Old_Client).build());
    private final Setting<Boolean> obEat = sgOb.add(new BoolSetting.Builder().name("old-eat").description("Eat when hungry.").defaultValue(true).visible(() -> engine.get() == Engine.Old_Client).build());
    private final Setting<Integer> obTickDelay = sgOb.add(new IntSetting.Builder().name("old-tick-delay").description("Ticks to wait between placements.").defaultValue(1).range(0, 10).sliderRange(0, 10).visible(() -> engine.get() == Engine.Old_Client).build());
    private final Setting<Boolean> obChatFeedback = sgOb.add(new BoolSetting.Builder().name("old-chat-feedback").description("Say what the builder is doing in chat.").defaultValue(true).visible(() -> engine.get() == Engine.Old_Client).build());

    private final SettingGroup sgEp = settings.createGroup("Easy place");
    private final Setting<Boolean> epAllBlocks = sgEp.add(new BoolSetting.Builder().name("easy-all-blocks").description("Place every missing block, not only the ones you look at.").defaultValue(true).visible(() -> engine.get() == Engine.Easy_Place).build());
    private final Setting<Boolean> epRotationSpoof = sgEp.add(new BoolSetting.Builder().name("easy-rotation-spoof").description("Turn your head on the server only, not on your screen, to place blocks facing the right way.").defaultValue(true).visible(() -> engine.get() == Engine.Easy_Place).build());
    private final Setting<Integer> epMaxYawChange = sgEp.add(new IntSetting.Builder().name("easy-max-yaw-change").description("Most the head may turn in one tick, in degrees.").defaultValue(120).range(30, 180).sliderRange(30, 180).visible(() -> engine.get() == Engine.Easy_Place).build());
    private final Setting<InventoryPickSourceMode> epInventorySource = sgEp.add(new EnumSetting.Builder<InventoryPickSourceMode>().name("easy-inventory-source").description("Where to take blocks from: the hotbar only, or the whole inventory.").defaultValue(InventoryPickSourceMode.HOTBAR_ONLY).visible(() -> engine.get() == Engine.Easy_Place).build());
    private final Setting<Boolean> epSchematicOnly = sgEp.add(new BoolSetting.Builder().name("easy-schematic-only").description("Only place where the schematic wants a block.").defaultValue(true).visible(() -> engine.get() == Engine.Easy_Place).build());
    private final Setting<Integer> epTickDelay = sgEp.add(new IntSetting.Builder().name("easy-tick-delay").description("Ticks to wait between placements.").defaultValue(0).range(0, 10).sliderRange(0, 10).visible(() -> engine.get() == Engine.Easy_Place).build());
    private final Setting<Boolean> epFovFilter = sgEp.add(new BoolSetting.Builder().name("easy-fov-filter").description("Only place blocks inside a cone in front of you.").defaultValue(false).visible(() -> engine.get() == Engine.Easy_Place).build());
    private final Setting<Boolean> epDrawFov = sgEp.add(new BoolSetting.Builder().name("easy-draw-fov").description("Draw the cone.").defaultValue(false).visible(() -> epFovFilter.get() && engine.get() == Engine.Easy_Place).build());
    private final Setting<Integer> epFovDegrees = sgEp.add(new IntSetting.Builder().name("easy-fov-degrees").description("Width of the cone, in degrees.").defaultValue(60).range(10, 180).sliderRange(10, 180).visible(() -> epFovFilter.get() && engine.get() == Engine.Easy_Place).build());
    private final Setting<Boolean> epSchematicAura = sgEp.add(new BoolSetting.Builder().name("easy-schematic-aura").description("Place every missing block within reach around you.").defaultValue(true).visible(() -> engine.get() == Engine.Easy_Place).build());
    private final Setting<Double> epAuraRange = sgEp.add(new DoubleSetting.Builder().name("easy-aura-range").description("Reach of the schematic aura, in blocks.").defaultValue(4).range(1, 8).sliderRange(1, 8).decimalPlaces(1).visible(() -> engine.get() == Engine.Easy_Place).build());
    private final Setting<Boolean> epHopperForceFacing = sgEp.add(new BoolSetting.Builder().name("easy-hopper-force-facing").description("Place hoppers facing the way the schematic wants, whatever you look at.").defaultValue(true).visible(() -> engine.get() == Engine.Easy_Place).build());
    private final Setting<Boolean> epBaritoneWalk = sgEp.add(new BoolSetting.Builder().name("easy-baritone-walk").description("Walk to missing blocks with Baritone, when it is installed.").defaultValue(false).visible(() -> engine.get() == Engine.Easy_Place).build());
    private final Setting<Boolean> epChatFeedback = sgEp.add(new BoolSetting.Builder().name("easy-chat-feedback").description("Say what easy place is doing in chat.").defaultValue(true).visible(() -> engine.get() == Engine.Easy_Place).build());
    private final Setting<Boolean> epDebug = sgEp.add(new BoolSetting.Builder().name("easy-debug").description("Write placement details to the log.").defaultValue(false).visible(() -> engine.get() == Engine.Easy_Place).build());

    private final OldBuilder oldBuilder = new OldBuilder();
    private Engine running;
    private final EasyPlaceEngine easyPlace = new EasyPlaceEngine();
    private final shama.addon.util.Bridge.Inbox oldInbox = new shama.addon.util.Bridge.Inbox();

    @EventHandler
    private void onOldPacket(meteordevelopment.meteorclient.events.packets.PacketEvent.Receive event) {
        if (running == Engine.Old_Client) oldInbox.offer(event.packet);
    }

    @EventHandler
    private void onOldPreTick(TickEvent.Pre event) {
        if (running == Engine.Old_Client) {
            oldInbox.drain(oldBuilder::onPacketApplied);
            oldBuilder.onPreTick();
        } else if (running == Engine.Easy_Place) {
            easyPlace.onPreTick();
        }
    }

    @EventHandler
    private void onOldPostTick(TickEvent.Post event) {
        if (running == Engine.Easy_Place) easyPlace.onPostTick();
    }

    @EventHandler
    private void onOldRender(Render3DEvent event) {
        if (running == Engine.Easy_Place) easyPlace.renderFov(event);
    }

    @Override
    public void onActivate() {
        running = engine.get();
        if (engine.get() != Engine.Shama) {
            if (!Litematica.present()) {
                ModuleChat.send(this, ModuleChat.body().warn("Litematica is not installed").text(", which the old client engines need."));
                toggle();
                return;
            }
            oldInbox.clear();
            if (engine.get() == Engine.Old_Client) oldBuilder.onEnable();
            else easyPlace.onEnable();
            return;
        }
        queue.clear(); stuck.clear(); scaffoldPlaced.clear();
        timer = pausedFor = placed = skipped = sinceBreak = 0;
        aimStarted = false;
        clearLock();
        breaking = null; breakFor = null; walking = false; walkGoal = null; warnedNoBaritone = false;
        status = "nothing loaded";
        loadNow.set(true);
    }

    @Override
    public void onDeactivate() {
        Engine was = running == null ? engine.get() : running;
        running = null;
        if (was != Engine.Shama) {
            if (Litematica.present()) {
                if (was == Engine.Old_Client) oldBuilder.onDisable();
                else easyPlace.onDisable();
            }
            oldInbox.clear();
            return;
        }
        stopWalking();
        if (meteordevelopment.meteorclient.pathing.BaritoneUtils.IS_AVAILABLE) shama.addon.util.BaritoneBridge.restore();
        queue.clear(); stuck.clear(); scaffoldPlaced.clear(); breaking = null; breakFor = null;
    }

    // ================================================================ loading

    /**
     * Read a .litematic and turn it into a list of positions to fill.
     *
     * The format is gzipped NBT: a Regions compound, each region carrying its size, a palette of
     * block states, and a long array holding one packed index per position. The index width is
     * whatever it takes to count the palette, minimum two bits.
     *
     * NbtIo's read method has been renamed more than once, so it is found by signature rather than
     * called by name — a rename disables loading instead of stopping the addon compiling.
     */
    private void load() {
        queue.clear(); stuck.clear(); targetPositions.clear(); clearLock(); placed = 0; skipped = 0;
        try {
            // the client knows its own directory; FabricLoader would do too, but this needs no extra API
            java.nio.file.Path dir = mc.runDirectory.toPath().resolve("schematics");
            java.nio.file.Path file = dir.resolve(fileName.get());
            if (!java.nio.file.Files.exists(file)) {
                status = "no file called " + fileName.get() + " in " + dir;
                if (report.get()) shama.addon.util.Chat.warning("[Builder] %s", status);
                return;
            }

            NbtCompound root = readNbt(file);
            if (root == null) { status = "could not read that file"; return; }

            NbtCompound regions = root.getCompound("Regions").orElse(null);
            if (regions == null) { status = "no regions in that schematic"; return; }

            BlockPos origin = originHere.get() && mc.player != null
                ? mc.player.getBlockPos() : BlockPos.ORIGIN;

            for (String name : regions.getKeys()) {
                NbtCompound r = regions.getCompound(name).orElse(null);
                if (r == null) continue;
                readRegion(r, origin);
            }

            // bottom up, then nearest first: you cannot stand on what you have not built yet
            if (mc.player != null) {
                BlockPos me = mc.player.getBlockPos();
                queue.sort((a, b) -> {
                    if (a.pos.getY() != b.pos.getY()) return Integer.compare(a.pos.getY(), b.pos.getY());
                    return Double.compare(me.getSquaredDistance(a.pos), me.getSquaredDistance(b.pos));
                });
            }
            status = queue.size() + " blocks to place";
            if (report.get()) shama.addon.util.Chat.info("[Builder] loaded %s — %d blocks", fileName.get(), queue.size());
        } catch (Throwable t) {
            status = "failed to load: " + t.getClass().getSimpleName();
            if (report.get()) shama.addon.util.Chat.warning("[Builder] %s", status);
        }
    }

    private NbtCompound readNbt(java.nio.file.Path file) {
        for (var m : net.minecraft.nbt.NbtIo.class.getMethods()) {
            if (!m.getName().toLowerCase().contains("readcompressed")) continue;
            Class<?>[] p = m.getParameterTypes();
            try {
                if (p.length == 2 && p[0].isAssignableFrom(java.nio.file.Path.class))
                    return (NbtCompound) m.invoke(null, file, newSizeTracker());
                if (p.length == 1 && p[0].isAssignableFrom(java.nio.file.Path.class))
                    return (NbtCompound) m.invoke(null, file);
                if (p.length == 2 && p[0].isAssignableFrom(java.io.InputStream.class))
                    try (var in = java.nio.file.Files.newInputStream(file)) {
                        return (NbtCompound) m.invoke(null, in, newSizeTracker());
                    }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private Object newSizeTracker() {
        try {
            for (var m : net.minecraft.nbt.NbtSizeTracker.class.getMethods()) {
                if (m.getParameterCount() == 1 && m.getReturnType() == net.minecraft.nbt.NbtSizeTracker.class)
                    return m.invoke(null, 0x20000000L);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private void readRegion(NbtCompound r, BlockPos origin) {
        NbtCompound posC = r.getCompound("Position").orElse(null);
        NbtCompound sizeC = r.getCompound("Size").orElse(null);
        if (posC == null || sizeC == null) return;

        int px = posC.getInt("x").orElse(0), py = posC.getInt("y").orElse(0), pz = posC.getInt("z").orElse(0);
        int sx = sizeC.getInt("x").orElse(0), sy = sizeC.getInt("y").orElse(0), sz = sizeC.getInt("z").orElse(0);

        // a region can be given with a negative size, meaning it extends the other way
        int ox = Math.min(px, px + sx + (sx < 0 ? 1 : -1));
        int oy = Math.min(py, py + sy + (sy < 0 ? 1 : -1));
        int oz = Math.min(pz, pz + sz + (sz < 0 ? 1 : -1));
        int w = Math.abs(sx), h = Math.abs(sy), d = Math.abs(sz);
        if (w == 0 || h == 0 || d == 0) return;

        var paletteList = r.getList("BlockStatePalette").orElse(null);
        long[] data = r.getLongArray("BlockStates").orElse(null);
        if (paletteList == null || data == null || data.length == 0) return;

        List<BlockState> palette = new ArrayList<>();
        for (int i = 0; i < paletteList.size(); i++) {
            NbtCompound e = paletteList.getCompound(i).orElse(null);
            palette.add(e == null ? Blocks.AIR.getDefaultState() : stateFrom(e));
        }
        if (palette.isEmpty()) return;

        int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
        long mask = (1L << bits) - 1L;

        for (int y = 0; y < h; y++) for (int z = 0; z < d; z++) for (int x = 0; x < w; x++) {
            long index = (long) (y * d + z) * w + x;
            long bitPos = index * bits;
            int slot = (int) (bitPos >> 6);
            int offset = (int) (bitPos & 63);
            if (slot >= data.length) continue;

            long value = data[slot] >>> offset;
            if (offset + bits > 64 && slot + 1 < data.length)
                value |= data[slot + 1] << (64 - offset);
            int id = (int) (value & mask);
            if (id < 0 || id >= palette.size()) continue;

            BlockState st = palette.get(id);
            if (st.isAir()) continue;
            BlockPos tp = new BlockPos(origin.getX() + ox + x, origin.getY() + oy + y, origin.getZ() + oz + z);
            queue.add(new Target(tp, st));
            targetPositions.add(tp.asLong());
        }
    }

    private BlockState stateFrom(NbtCompound e) {
        try {
            String name = e.getString("Name").orElse("minecraft:air");
            Block b = Registries.BLOCK.get(net.minecraft.util.Identifier.of(name));
            return b == null ? Blocks.AIR.getDefaultState() : b.getDefaultState();
        } catch (Throwable t) { return Blocks.AIR.getDefaultState(); }
    }

    // ================================================================ building

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (engine.get() != Engine.Shama) return;
        if (loadNow.get()) { loadNow.set(false); load(); }
        if (mc.player == null || mc.world == null) return;
        // Finished only when there is nothing to place, nothing to tidy up and nothing half-mined.
        // Returning on an empty queue alone would skip taking the scaffolding back out.
        if (queue.isEmpty() && scaffoldPlaced.isEmpty() && breaking == null) {
            stopWalking();
            if (meteordevelopment.meteorclient.pathing.BaritoneUtils.IS_AVAILABLE) shama.addon.util.BaritoneBridge.restore();
            return;
        }

        if (pausedFor > 0) { pausedFor--; return; }

        // Mining something out comes first and carries on every tick until it is gone, the way a
        // held button does. Nothing else happens while a block is half broken.
        if (breaking != null) { mineStep(); return; }

        // Turn towards the block we have committed to, one step every tick, before anything else.
        // A turn still in progress is not a failed placement, so it is never counted against it.
        if (locked != null) {
            if (!queue.contains(locked)) clearLock();
            else if (sendRotations.get()) {
                if (!turnStep()) { aimedFor = 0; return; }
                aimedFor++;
            }
        }

        // the longer this has run without a rest, the slower it goes
        int pace = baseDelay.get();
        if (fatigue.get()) pace += Math.min(4, sinceBreak / 250);
        if (++timer < shama.addon.util.Humanize.jitter(pace, jitter.get())) return;
        timer = 0;
        sinceBreak++;

        // stop for a moment now and then, the way somebody checking their work does
        if (breaks.get() && shama.addon.util.Humanize.chance(breakChance.get())) {
            pausedFor = shama.addon.util.Humanize.jitter(breakLength.get(), 50);
            sinceBreak = 0;                        // a rest clears the accumulated slowdown
            return;
        }

        // fumble one now and then, and take a moment over it
        if (misclicks.get() && shama.addon.util.Humanize.shouldMiss(misclickChance.get())) {
            pausedFor = shama.addon.util.Humanize.jitter(6, 60);
            return;
        }

        Target t = locked != null ? locked : nextReachable();
        if (t == null) {
            boolean cleaning = queue.isEmpty() && cleanScaffold.get() && scaffold.get() && !scaffoldPlaced.isEmpty();
            if (cleaning && removeScaffolding()) { stopWalking(); return; }
            if (queue.isEmpty() && !cleaning) { scaffoldPlaced.clear(); stopWalking(); return; }
            walkToWork(cleaning);                     // nothing in reach: go to where the work is
            return;
        }
        stopWalking();                                // something is in reach: stand still and do it by hand

        BlockState here = mc.world.getBlockState(t.pos);
        boolean right = t.temp ? !here.isAir() : here.getBlock() == t.state.getBlock();
        if (right) { queue.remove(t); clearLock(); return; }   // already right

        if (!here.isAir()) {
            clearLock();
            if (!fixWrong.get()) { queue.remove(t); skipped++; return; }
            startBreaking(t.pos, t);                  // mined out over the next ticks, then placed
            return;
        }

        boolean held = t.temp ? selectAnyBuildingBlock() : selectBlock(t.state.getBlock());
        if (!held) { clearLock(); if (t.temp) queue.remove(t); else retire(t, "not carrying it"); return; }

        Direction face = (t == locked && lockedFace != null) ? lockedFace : supportFace(t.pos);
        if (face == null) {
            clearLock();
            if (t.temp) { queue.remove(t); return; }        // nothing to prop the scaffold on either
            if (scaffold.get()) { placeScaffold(t); return; }
            // Scaffolding is off. Either leave it, or send it round again in case its neighbours get
            // built first — but never place it against nothing.
            if (skipUnsupported.get()) retire(t, "nothing to place against");
            else if (requeue.get() && ++t.tries < attempts.get()) { queue.remove(t); queue.add(t); }
            else retire(t, "nothing to place against");
            return;
        }

        Vec3d hit = (t == locked && lockedHit != null) ? lockedHit : pickHit(t.pos.offset(face.getOpposite()), face);

        if (sendRotations.get()) {
            // A new block: commit to it and start turning. The placement waits until the server has
            // already seen the finished turn, so the click never arrives facing somewhere else.
            if (t != locked) { startAim(t, face, hit); return; }
            if (aimedFor < 2) return;
        }

        boolean ok = doPlace(t.pos, face, hit);
        clearLock();
        if (ok) {
            queue.remove(t);
            if (t.temp) scaffoldPlaced.add(t.pos.asLong()); else placed++;
        }
        else if (++t.tries >= attempts.get()) { if (t.temp) queue.remove(t); else retire(t, "would not go down"); }
        else if (requeue.get()) { queue.remove(t); queue.add(t); }
    }

    /**
     * Take out the temporary blocks once the parts they were holding up are done.
     *
     * Only the ones this module put down are touched, and only where the schematic did not want a
     * block anyway, so it can never eat its own work.
     */
    /** Start mining out the nearest finished scaffold block in reach. True if one was started. */
    private boolean removeScaffolding() {
        if (scaffoldPlaced.isEmpty() || mc.player == null) return false;
        double r2 = reach.get() * reach.get();
        Vec3d eye = mc.player.getEyePos();
        for (long k : new java.util.ArrayList<>(scaffoldPlaced)) {
            BlockPos p = BlockPos.fromLong(k);
            if (mc.world.getBlockState(p).isAir()) { scaffoldPlaced.remove(k); continue; }
            if (targetPositions.contains(k)) { scaffoldPlaced.remove(k); continue; }   // part of the build
            if (eye.squaredDistanceTo(Vec3d.ofCenter(p)) > r2) continue;
            scaffoldPlaced.remove(k);
            startBreaking(p, null);
            return true;
        }
        return false;
    }

    /** Point the aim at a spot, with the same noise, overshoot and easing as placing. */
    private void aimAtPoint(Vec3d p) {
        Vec3d eye = mc.player.getEyePos();
        double dx = p.x - eye.x, dy = p.y - eye.y, dz = p.z - eye.z;
        double flat = Math.sqrt(dx * dx + dz * dz);
        float n = aimNoise.get().floatValue();
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f + shama.addon.util.Humanize.rotationNoise(n);
        float pitch = clampPitch((float) -Math.toDegrees(Math.atan2(dy, flat)) + shama.addon.util.Humanize.rotationNoise(n));
        if (!aimStarted) { curYaw = mc.player.getYaw(); curPitch = mc.player.getPitch(); aimStarted = true; }
        settleYaw = yaw; settlePitch = pitch; settlePending = false;
        aimYaw = yaw; aimPitch = pitch;
        if (smoothTurning.get() && overshoot.get() && Math.abs(wrap(yaw - curYaw)) > 25f) {
            aimYaw = yaw + (wrap(yaw - curYaw) > 0 ? 3f : -3f);
            settlePending = true;
        }
        if (!smoothTurning.get()) { curYaw = yaw; curPitch = pitch; applyRotation(); }
    }

    /** Begin mining a block out, aiming at the face that points back towards you. */
    private void startBreaking(BlockPos pos, Target forTarget) {
        clearLock();
        breaking = pos; breakFor = forTarget; breakTicks = 0; breakAimed = 0;
        Vec3d d = mc.player.getEyePos().subtract(Vec3d.ofCenter(pos));
        double ax = Math.abs(d.x), ay = Math.abs(d.y), az = Math.abs(d.z);
        breakFace = (ay >= ax && ay >= az) ? (d.y > 0 ? Direction.UP : Direction.DOWN)
                  : (ax >= az) ? (d.x > 0 ? Direction.EAST : Direction.WEST)
                  : (d.z > 0 ? Direction.SOUTH : Direction.NORTH);
        if (sendRotations.get()) aimAtPoint(Vec3d.ofCenter(pos));
    }

    /**
     * Keep mining one block, a tick at a time, until it is gone.
     *
     * This goes through the game's own held-break path, which is what actually tells the server a
     * block is being mined. Removing a block client-side alone looks like it worked and leaves it
     * standing on the server. A block that will not come out in ten seconds is given up on.
     */
    private void mineStep() {
        if (mc.world.getBlockState(breaking).isAir()) { breaking = null; breakFor = null; return; }
        boolean outOfReach = mc.player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(breaking)) > reach.get() * reach.get();
        if (++breakTicks > 200 || outOfReach) {
            if (breakFor != null) retire(breakFor, "could not break what was in the way");
            breaking = null; breakFor = null;
            return;
        }
        if (sendRotations.get()) {
            if (!turnStep()) { breakAimed = 0; return; }         // still turning towards it
            if (++breakAimed < 2) return;                        // let the server see the aim first
            if (packetRotations.get() && breakAimed == 2)
                mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                    curYaw, clampPitch(curPitch), mc.player.isOnGround(), false));
        }
        mc.interactionManager.updateBlockBreakingProgress(breaking, breakFace);
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    // ---------------------------------------------------------------- baritone walking

    /**
     * Nothing is in reach: ask Baritone to take us to where the work is.
     *
     * Only walking is handed over. Baritone is told not to break anything and, unless bridging is
     * allowed, not to place anything, so every block in the build still goes down through the
     * humanised placement above. If Baritone cannot get somewhere, that block is sent round again and
     * eventually set aside, the same as any other failure — it never keeps trying one spot.
     */
    private void walkToWork(boolean cleaning) {
        if (walkMode.get() != Walk.Baritone) return;
        if (!meteordevelopment.meteorclient.pathing.BaritoneUtils.IS_AVAILABLE) {
            if (!warnedNoBaritone && report.get())
                shama.addon.util.Chat.warning("[Builder] Baritone is not installed, so you will have to walk to the next part yourself");
            warnedNoBaritone = true;
            return;
        }
        BlockPos goal = cleaning ? nearestScaffold() : nextWork();
        if (goal == null) return;

        if (walking && goal.equals(walkGoal)) {
            if (shama.addon.util.BaritoneBridge.isPathing()) { walkIdle = 0; return; }
            if (++walkIdle < 40) return;
            // Baritone has stopped and it is still out of reach: it could not get there
            walkIdle = 0;
            Target stuckAt = targetAt(goal);
            if (stuckAt != null) {
                if (++stuckAt.tries >= attempts.get()) retire(stuckAt, "Baritone could not get there");
                else { queue.remove(stuckAt); queue.add(stuckAt); }
            } else scaffoldPlaced.remove(goal.asLong());
            walking = false; walkGoal = null;
            return;
        }
        shama.addon.util.BaritoneBridge.handsOff(bridging.get());
        shama.addon.util.BaritoneBridge.walkNear(goal, walkRange.get());
        walking = true; walkGoal = goal; walkIdle = 0;
    }

    private void stopWalking() {
        if (!walking) return;
        walking = false; walkGoal = null;
        if (meteordevelopment.meteorclient.pathing.BaritoneUtils.IS_AVAILABLE) shama.addon.util.BaritoneBridge.stop();
    }

    /** The lowest unfinished layer, and the nearest block in it: build from the ground up. */
    private BlockPos nextWork() {
        int minY = Integer.MAX_VALUE;
        for (Target q : queue) minY = Math.min(minY, q.pos.getY());
        Vec3d eye = mc.player.getEyePos();
        Target best = null; double bd = Double.MAX_VALUE;
        for (Target q : queue) {
            if (q.pos.getY() != minY) continue;
            double d = eye.squaredDistanceTo(Vec3d.ofCenter(q.pos));
            if (d < bd) { bd = d; best = q; }
        }
        return best == null ? null : best.pos;
    }

    private BlockPos nearestScaffold() {
        Vec3d eye = mc.player.getEyePos();
        BlockPos best = null; double bd = Double.MAX_VALUE;
        for (long k : scaffoldPlaced) {
            BlockPos p = BlockPos.fromLong(k);
            double d = eye.squaredDistanceTo(Vec3d.ofCenter(p));
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    private Target targetAt(BlockPos pos) {
        for (Target q : queue) if (q.pos.equals(pos)) return q;
        return null;
    }

    /** The first thing in the queue that is close enough to actually reach. */
    private Target nextReachable() {
        double r2 = reach.get() * reach.get();
        Vec3d eye = mc.player.getEyePos();
        BlockPos feet = mc.player.getBlockPos();
        for (Target t : queue) {
            if (t.pos.equals(feet) || t.pos.equals(feet.up())) continue;   // you are standing in it
            if (eye.squaredDistanceTo(Vec3d.ofCenter(t.pos)) <= r2) return t;
        }
        return null;
    }

    /**
     * A face of a neighbouring block that is genuinely there to click on.
     *
     * This is the whole difference between this and an easy-place printer. If nothing is next to the
     * position, there is nothing to click, and the honest answer is to build something there first
     * rather than to ask the server to accept a placement against thin air.
     */
    private Direction supportFace(BlockPos pos) {
        List<Direction> options = new ArrayList<>();
        for (Direction d : Direction.values()) {
            BlockPos n = pos.offset(d);
            BlockState s = mc.world.getBlockState(n);
            if (s.isAir() || !s.getFluidState().isEmpty()) continue;
            // and it has to be a face we could actually see from where we stand
            if (mc.player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(n)) > reach.get() * reach.get()) continue;
            options.add(d.getOpposite());
        }
        if (options.isEmpty()) return null;
        if (!varyFace.get()) return options.get(0);
        return options.get((int) (Math.random() * options.size()));
    }

    /** Put a temporary block under something that has nothing to stand on. */
    private void placeScaffold(Target t) {
        BlockPos under = t.pos.down();
        if (!mc.world.getBlockState(under).isAir()) return;

        // The schematic wants its own block there. Scaffolding it would put the wrong block in the
        // build and break it out again later, so wait for that block instead.
        if (targetPositions.contains(under.asLong())) {
            if (requeue.get() && ++t.tries < attempts.get()) { queue.remove(t); queue.add(t); }
            else retire(t, "waiting on the block below it");
            return;
        }

        Direction face = supportFace(under);
        // Nothing to scaffold from, or nothing to scaffold with: neither is a reason to give up on
        // the block. Put it to the back of the queue and carry on with the rest of the build, since
        // by the time it comes round again the neighbours it needs are usually standing.
        if (face == null || !selectAnyBuildingBlock()) {
            if (requeue.get() && ++t.tries < attempts.get()) { queue.remove(t); queue.add(t); }
            else retire(t, "nothing to build it against yet");
            return;
        }
        // Its scaffold is already queued: let it go first, and do not spin on this block meanwhile.
        for (Target q : queue) {
            if (q.temp && q.pos.equals(under)) { queue.remove(t); queue.add(t); return; }
        }
        // Each scaffold counts as an attempt at the block above, so a spot that can never be
        // scaffolded is given up on rather than tried forever.
        if (++t.tries >= attempts.get()) { retire(t, "could not scaffold under it"); return; }

        // Queue the scaffold block at the front so it goes through the same turn-then-place path as
        // everything else, instead of being clicked while facing somewhere else.
        Target sc = new Target(under, Blocks.AIR.getDefaultState());
        sc.temp = true;
        queue.add(0, sc);
        queue.remove(t); queue.add(t);
    }

    private void clearLock() {
        locked = null; lockedHit = null; lockedFace = null; settlePending = false; aimedFor = 0;
    }

    /** A point on the face to aim at, moved around within it so no two placements share numbers. */
    private Vec3d pickHit(BlockPos against, Direction face) {
        Vec3d centre = Vec3d.ofCenter(against);
        double ox = 0, oy = 0, oz = 0;
        if (varySpot.get()) {
            ox = (Math.random() - 0.5) * 0.6;
            oy = (Math.random() - 0.5) * 0.6;
            oz = (Math.random() - 0.5) * 0.6;
        }
        return centre.add(
            face.getOffsetX() * 0.5 + (face.getOffsetX() == 0 ? ox : 0),
            face.getOffsetY() * 0.5 + (face.getOffsetY() == 0 ? oy : 0),
            face.getOffsetZ() * 0.5 + (face.getOffsetZ() == 0 ? oz : 0));
    }

    /** Commit to a block: work out where to look, nudged off exact, and set the turn going. */
    private void startAim(Target t, Direction face, Vec3d hit) {
        Vec3d eye = mc.player.getEyePos();
        double dx = hit.x - eye.x, dy = hit.y - eye.y, dz = hit.z - eye.z;
        double flat = Math.sqrt(dx * dx + dz * dz);
        float n = aimNoise.get().floatValue();
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f + shama.addon.util.Humanize.rotationNoise(n);
        float pitch = clampPitch((float) -Math.toDegrees(Math.atan2(dy, flat)) + shama.addon.util.Humanize.rotationNoise(n));

        if (!aimStarted) { curYaw = mc.player.getYaw(); curPitch = mc.player.getPitch(); aimStarted = true; }
        locked = t; lockedFace = face; lockedHit = hit; aimedFor = 0;
        settleYaw = yaw; settlePitch = pitch; settlePending = false;
        aimYaw = yaw; aimPitch = pitch;

        // a quick, long turn goes a little past and settles back, the way a hand does
        if (smoothTurning.get() && overshoot.get() && Math.abs(wrap(yaw - curYaw)) > 25f) {
            aimYaw = yaw + (wrap(yaw - curYaw) > 0 ? 3f : -3f);
            settlePending = true;
        }
        if (!smoothTurning.get()) { curYaw = yaw; curPitch = pitch; applyRotation(); }
    }

    /** Move the aim one step towards where it is going, every tick. True once it has arrived. */
    private boolean turnStep() {
        float step = smoothTurning.get() ? turnSpeed.get().floatValue() : 360f;
        float dYaw = wrap(aimYaw - curYaw), dPitch = aimPitch - curPitch;
        curYaw += Math.max(-step, Math.min(step, dYaw));
        curPitch = clampPitch(curPitch + Math.max(-step, Math.min(step, dPitch)));
        applyRotation();
        boolean there = Math.abs(wrap(aimYaw - curYaw)) <= 1.5f && Math.abs(aimPitch - curPitch) <= 1.5f;
        if (there && settlePending) {           // reached the overshoot; now come back onto the block
            aimYaw = settleYaw; aimPitch = settlePitch; settlePending = false;
            return false;
        }
        return there;
    }

    /**
     * Put the aim where the server will see it. By default this turns your actual view, so the game's
     * own movement packet carries the rotation and the server gets one movement packet a tick, the
     * same as normal play. The risky packet option sends the look with the placement instead.
     */
    private void applyRotation() {
        if (packetRotations.get()) return;
        mc.player.setYaw(curYaw);
        mc.player.setPitch(curPitch);
    }

    private boolean doPlace(BlockPos pos, Direction face, Vec3d hit) {
        if (sendRotations.get() && packetRotations.get())
            mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                curYaw, clampPitch(curPitch), mc.player.isOnGround(), false));
        BlockPos against = pos.offset(face.getOpposite());
        BlockHitResult res = new BlockHitResult(hit, face, against, false);
        var before = mc.world.getBlockState(pos).getBlock();
        mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, res);
        mc.player.swingHand(Hand.MAIN_HAND);
        return mc.world.getBlockState(pos).getBlock() != before;
    }

    /** Shortest way round the circle, so turning from 179 to -179 is two degrees, not 358. */
    private static float wrap(float degrees) {
        while (degrees > 180f) degrees -= 360f;
        while (degrees < -180f) degrees += 360f;
        return degrees;
    }

    private static float clampPitch(float p) { return Math.max(-90f, Math.min(90f, p)); }

    private boolean selectBlock(Block want) {
        for (int i = 0; i < 9; i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            if (s.getItem() instanceof BlockItem bi && bi.getBlock() == want) {
                mc.player.getInventory().setSelectedSlot(i);
                return true;
            }
        }
        return false;
    }

    private boolean selectAnyBuildingBlock() {
        for (int i = 0; i < 9; i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            if (s.getItem() instanceof BlockItem && s.getCount() > 1) {
                mc.player.getInventory().setSelectedSlot(i);
                return true;
            }
        }
        return false;
    }

    /** Give up on a position, once, and say why. It never comes back round again. */
    private void retire(Target t, String why) {
        queue.remove(t);
        stuck.add(t.pos.asLong());
        skipped++;
        if (report.get())
            shama.addon.util.Chat.warning("[Builder] left %d, %d, %d — %s",
                t.pos.getX(), t.pos.getY(), t.pos.getZ(), why);
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (engine.get() != Engine.Shama) return;
        if (!preview.get() || mc.player == null) return;
        double r2 = (double) previewRange.get() * previewRange.get();
        Vec3d eye = mc.player.getEyePos();

        SettingColor tc = todoColor.get();
        Color fill = new Color(tc.r, tc.g, tc.b, tc.a);
        Color line = new Color(tc.r, tc.g, tc.b, Math.min(255, tc.a + 120));
        int drawn = 0;
        for (Target t : queue) {
            if (drawn++ > 3000) break;
            if (eye.squaredDistanceTo(Vec3d.ofCenter(t.pos)) > r2) continue;
            event.renderer.box(t.pos.getX(), t.pos.getY(), t.pos.getZ(),
                t.pos.getX() + 1, t.pos.getY() + 1, t.pos.getZ() + 1, fill, line, ShapeMode.Both, 0);
        }

        SettingColor sc = stuckColor.get();
        Color sf = new Color(sc.r, sc.g, sc.b, sc.a);
        Color sl = new Color(sc.r, sc.g, sc.b, Math.min(255, sc.a + 120));
        for (long k : stuck) {
            BlockPos p = BlockPos.fromLong(k);
            if (eye.squaredDistanceTo(Vec3d.ofCenter(p)) > r2) continue;
            event.renderer.box(p.getX(), p.getY(), p.getZ(),
                p.getX() + 1, p.getY() + 1, p.getZ() + 1, sf, sl, ShapeMode.Both, 0);
        }
    }

    @Override
    public String getInfoString() {
        if (queue.isEmpty()) return status;
        return queue.size() + " left, " + placed + " done" + (skipped > 0 ? ", " + skipped + " skipped" : "");
    }

    /** The old client's schematic builder: builds the active Litematica placement layer by layer, buying missing blocks from the DonutSMP auction house, walking with Baritone or its own planner, climbing on leaves, setting crafter slots, placing water and lava, and selling what is left. */
    private final class OldBuilder {
        private static final int SCAN_TICKS = 20;
        private static final int SCAN_AFTER_PLACE_TICKS = 4;
        private static final int NO_TARGET_TICKS = 4;
        private static final int WALK_FAILS = 2;
        private static final int LEAVES_TO_BUY = 16;
        private static final int SCAFFOLD_DEPTH = 4;
        private static final int SWEEP_TICKS = 1200;
        private static final int NOTHING_MOVED_TICKS = 1200;
        private static final String GLASS_SEARCH = "glass stack";
        private static final int SMALL_NEED = 16;
        private static final int POUR_REST_TICKS = 1200;
        private static final int RELOG_REFUSALS = 8;
        private static final int RELOG_WINDOW_TICKS = 1200;
        private static final int RELOG_GAP_TICKS = 6000;
        private static final int LAVA_FIRST_RETRY = 200;
        private static final double LOW_WEIGHT = 40.0;
        private static final int WALK_CANDIDATES = 16;
        private static final int STUBBORN_TRIES = 3;
        private static final int GIVE_UP_TRIES = 8;
        private static final int BAD_CLIMB_TICKS = 1200;
        private static final float SWIM_DEPTH = 0.4F;
        private static final double CLOSE_REACH = 2.8;
        private static final double CLOSE_STAND = 2.2;
        private static final int TOTEM_POP = 35;
        private static final long SELL_GAP_TICKS = 200L;
        private static final long BUY_SETTLE_TICKS = 40L;
        private static final int BUSY_LIMIT_TICKS = 100;
        private static final int STRAY_MENU_TICKS = 100;
        private static final int RELAX_LIMIT = 32;
        private static final int DEFER_BATCH = 4;
        private static final long PLAN_BUDGET_NANOS = 3000000L;
        private static final int PLAN_TARGETS = 600;
        private static final int BUCKET_BATCH = 8;
        private static final int SPARE_SLOTS = 4;
        private static final int TOTEM_RETRY_TICKS = 1200;
        private static final int SPRINT_RUN = 3;
        private static final int EAT_GAP_TICKS = 60;
        private static final float LOW_HEALTH = 8.0F;
        private static final float SAFE_FALL_HEALTH = 15.0F;
        private static final double MAX_FALL = 5.0;
        private static final float FULL_FALL_HEALTH = 18.0F;
        private static final double FULL_FALL = 8.0;
        private static final int STUCK_GAP_TICKS = 60;
        private static final int ARRIVE_GRACE_TICKS = 30;
        private static final Predicate<ItemStack> TOTEM = stack -> stack.isOf(Items.TOTEM_OF_UNDYING);
        private static final Direction[] SUPPORT_SIDES = new Direction[]{
            Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP
        };




















        private final MinecraftClient mc = MinecraftClient.getInstance();
        private final PlacementManager placement = new PlacementManager(this.mc, (key, message, interval) -> {
            if (key.startsWith("missing-item-") || key.startsWith("unsupported-")) {
                this.feedback(key, message, interval);
            }
        });
        private final SchematicManager schematics = new SchematicManager(this.mc);
        private final Walker walker = new Walker();
        private final Set<Long> scaffold = new HashSet<>();
        private final Set<Long> spentSupport = new HashSet<>();
        private long proppedAt = Long.MIN_VALUE;
        private boolean leftoversAdopted;
        private final ScaffoldStore scaffoldStore = new ScaffoldStore();
        private String scaffoldWorld;
        private final Set<Long> stuckScaffold = new HashSet<>();
        private final Map<Long, Long> supportFor = new HashMap<>();
        private final Set<Long> craftersDone = new HashSet<>();
        private final Set<Long> clickFailed = new HashSet<>();
        private final Set<Long> deferred = new HashSet<>();
        private final Set<Long> missingKeys = new HashSet<>();
        private final Set<Long> stubborn = new HashSet<>();
        private final Map<Long, Integer> tries = new HashMap<>();
        private final Map<Long, Integer> walkFails = new HashMap<>();
        private final Map<Long, Long> badStands = new HashMap<>();
        private final Map<Long, Integer> waterFails = new HashMap<>();
        private final Map<Long, Integer> scaffoldFails = new HashMap<>();
        private final Set<Long> badScaffold = new HashSet<>();
        private final Set<Long> buildScaffold = new HashSet<>();
        private final Map<Item, Integer> startCounts = new HashMap<>();
        private final Map<Item, Integer> bought = new HashMap<>();
        private final Map<String, Long> lastFeedbackTick = new HashMap<>();

        OldBuilder() {
            this.placement
                .setOutcome(
                    new PlacementManager.Outcome() {
                        @Override
                        public void placed(BlockPos pos) {
                            if (OldBuilder.this.mc.world != null && OldBuilder.this.mc.world.getBlockState(pos).getBlock() instanceof ChestBlock) {
                                EasyPlace.trace("chest confirmed at " + pos.toShortString() + " as " + OldBuilder.this.mc.world.getBlockState(pos));
                            }

                            OldBuilder.this.tries.merge(pos.asLong(), 1, Integer::sum);
                            OldBuilder.this.lastPlaceTick = OldBuilder.this.tick;
                            OldBuilder.this.verified = false;
                        }

                        @Override
                        public void failed(BlockPos pos) {
                            OldBuilder.this.tries.merge(pos.asLong(), 1, Integer::sum);
                            OldBuilder.this.lastPlaceTick = OldBuilder.this.tick;
                        }
                    }
                );
        }
        private BuildScan scan;
        private long tick;
        private long nextScan;
        private long lastScan;
        private long placedAtScan;
        private int stuckWalks;
        private Vec3d walkFrom;
        private BlockPos walkStand;
        private int climbFails;
        private long noClimbUntil;
        private final Map<Long, Long> badClimbs = new HashMap<>();
        private long placingSince;
        private boolean placing;
        private AhPurchase purchase;
        private Item purchaseItem;
        private int purchaseNeed;
        private long lastPlaceTick = -4611686018427387904L;
        private int busyTicks;
        private StandPlanner planner;
        private List<StandPlanner.Step> route;
        private int routeIndex;
        private BlockPos routeTarget;
        private BlockPos routeStand;
        private BlockPos routeStart;
        private StandPlanner.Use routeUse;
        private int sweptLayer = Integer.MAX_VALUE;
        private int refusedSeen;
        private long lastLookUpTrace;
        private final Relogger relogger = new Relogger();
        private final ArrayDeque<Long> refusalTicks = new ArrayDeque<>();
        private int refusedTracked;
        private BlockPos refusedStand;
        private int refusedHere;
        private long lastRelogTick = -6000L;
        private ClientWorld seenLevel;
        private boolean sweepDue;
        private boolean sweepPlanning;
        private long sweepSince;
        private int climbTo = Integer.MIN_VALUE;
        private boolean fallsNext;
        private long lavaFirstUntil;
        private boolean lavaPlanning;
        private boolean planWithFalls;
        private int routeItemTicks;
        private long placedAtArrival;
        private long arrivedAt = -4611686018427387904L;
        private long noPlanUntil;
        private long lastStuckTick = -4611686018427387904L;
        private int strayMenuTicks;
        private String purchaseName = "";
        private DonutSell sell;
        private long nextSellTick;
        private Climber climber;
        private Hop hop;
        private Bridger bridger;
        private Breaker breaker;
        private BlockUser user;
        private Eater eater;
        private long nextEatTick;
        private CellFiller filler;
        private BlockPos walkTarget;
        private long spent;
        private long spendLimit;
        private long maxListing;
        private int leavesBought;
        private int bucketsEmptied;
        private boolean retriedDeferred;
        private boolean waterGivenUp;
        private boolean lavaGivenUp;
        private boolean latePhase;
        private long stallSince;
        private long stallProgress = -1L;
        private int leastLeft = Integer.MAX_VALUE;
        private BlockPos stallAt;
        private final Set<Long> lackingKeys = new HashSet<>();
        private final Map<Long, Long> pouredAt = new HashMap<>();
        private long nextRefillTick;
        private boolean totemPopped;
        private long totemSwapTick;
        private long nextTotemBuyTick;
        private int shownLayer = Integer.MAX_VALUE;
        private boolean walking;
        private boolean armed;
        private int leversFlipped;
        private boolean verified;
        private boolean relaxTried;
        private final List<BlockPos> relaxed = new ArrayList<>();
        private final List<Long> plannedKeys = new ArrayList<>();

            void onEnable() {
            if (this.mc.player == null || this.mc.world == null) {
                this.say(ModuleChat.body().warn("Join a world first."));
                SchematicBuilder.this.toggle();
            } else if (!this.schematics.hasActiveSchematic()) {
                this.say(ModuleChat.body().warn("No active Litematica placement").text(", load and place a schematic first."));
                SchematicBuilder.this.toggle();
            } else {
                this.maxListing = AhPurchase.parseMoney(obMaxPerListing.get());
                if (obBuyFromAh.get() && this.maxListing <= 0L) {
                    this.say(ModuleChat.body().warn("Set Max Price Per Listing to a price like 10m."));
                    SchematicBuilder.this.toggle();
                } else {
                    this.spendLimit = obBudget.get().isBlank() ? 0L : AhPurchase.parseMoney(obBudget.get());
                    if (obBuyFromAh.get() && !obBudget.get().isBlank() && this.spendLimit <= 0L) {
                        this.say(ModuleChat.body().warn("Set Max Total Spend to a price like 500m, or leave it empty."));
                        SchematicBuilder.this.toggle();
                    } else {
                        this.resetState();
                        this.snapshotInventory(this.mc.player);
                        this.placement.start();
                        this.walking = obWalk.get() && BaritoneCompat.canWalk();
                        if (obWalk.get() && !this.walking) {
                            this.say(ModuleChat.body().warn("Baritone not found").text(", walking with the builder's own planner."));
                        }

                        if (this.walking) {
                            BaritoneCompat.lockForBuild();
                        }

                        this.say(ModuleChat.body().text("Building the schematic layer by layer."));
                    }
                }
            }
        }

        void onPreTick() {
            this.relogger.tick(this.mc);
            if (!this.relogger.active()) {
                this.placement.tick(this.config());
                this.step();
            }

            if (this.placing && this.mc.currentScreen == null) {
                this.placement.tickPre(this.config());
            }
        }

        void onPacketApplied(net.minecraft.network.packet.Packet<?> incoming) {
            if (incoming instanceof EntityStatusS2CPacket status
                && status.getStatus() == 35
                && this.mc.world != null
                && this.mc.player != null
                && status.getEntity(this.mc.world) == this.mc.player) {
                this.totemPopped = true;
            }
        }

            void onDisable() {
            if (this.purchase != null) {
                this.purchase.cancel();
            }

            if (this.sell != null) {
                this.sell.cancel();
            }

            if (this.climber != null) {
                this.climber.release(this.mc);
            }

            if (this.hop != null) {
                this.hop.release(this.mc);
            }

            if (this.bridger != null) {
                this.bridger.release(this.mc);
            }

            if (this.breaker != null && this.mc.interactionManager != null) {
                this.mc.interactionManager.cancelBlockBreaking();
            }

            if (this.breaker != null) {
                this.breaker.release(this.mc);
            }

            if (this.user != null) {
                this.user.close(this.mc);
            }

            if (this.eater != null) {
                this.eater.release(this.mc);
            }

            this.walker.stop();
            this.placement.reset();
            if (this.walking) {
                BaritoneCompat.restoreSettings();
            }

            this.scaffoldStore.save(this.scaffoldWorld, this.scaffold);
            this.scaffoldWorld = null;
            this.resetState();
        }

        static boolean tracing() {
            return Boolean.getBoolean("easyplace.builder.debug");
        }

        static void trace(String message) {
            if (Boolean.getBoolean("easyplace.builder.debug")) {
                EasyPlace.LOG.info("[builder] " + message);
            }
        }

        private void resetState() {
            this.scan = null;
            this.tick = 0L;
            this.nextScan = 0L;
            this.lastScan = 0L;
            this.placedAtScan = 0L;
            this.stuckWalks = 0;
            this.placing = false;
            this.purchase = null;
            this.purchaseItem = null;
            this.sell = null;
            this.nextSellTick = 0L;
            this.climber = null;
            this.hop = null;
            this.bridger = null;
            this.breaker = null;
            this.user = null;
            this.eater = null;
            this.nextEatTick = 0L;
            this.filler = null;
            this.planner = null;
            this.route = null;
            this.routeTarget = null;
            this.noPlanUntil = 0L;
            this.lastStuckTick = -4611686018427387904L;
            this.walkTarget = null;
            this.spent = 0L;
            this.leavesBought = 0;
            this.bucketsEmptied = 0;
            this.retriedDeferred = false;
            this.armed = false;
            this.leversFlipped = 0;
            this.verified = false;
            this.relaxTried = false;
            this.relaxed.clear();
            this.waterGivenUp = false;
            this.lavaGivenUp = false;
            this.latePhase = false;
            this.nextRefillTick = 0L;
            this.totemPopped = false;
            this.totemSwapTick = 0L;
            this.nextTotemBuyTick = 0L;
            this.shownLayer = Integer.MAX_VALUE;
            this.sweptLayer = Integer.MAX_VALUE;
            this.refusedSeen = 0;
            this.refusalTicks.clear();
            this.refusedTracked = 0;
            this.refusedStand = null;
            this.refusedHere = 0;
            this.lastRelogTick = -6000L;
            this.seenLevel = null;
            this.climbTo = Integer.MIN_VALUE;
            this.fallsNext = false;
            this.planWithFalls = false;
            this.lavaFirstUntil = 0L;
            this.lavaPlanning = false;
            this.sweepDue = false;
            this.sweepPlanning = false;
            this.scaffold.clear();
            this.spentSupport.clear();
            this.proppedAt = Long.MIN_VALUE;
            this.leftoversAdopted = false;
            this.stuckScaffold.clear();
            this.supportFor.clear();
            this.craftersDone.clear();
            this.clickFailed.clear();
            this.deferred.clear();
            this.missingKeys.clear();
            this.stubborn.clear();
            this.tries.clear();
            this.walkFails.clear();
            this.badStands.clear();
            this.climbFails = 0;
            this.noClimbUntil = 0L;
            this.badClimbs.clear();
            this.pouredAt.clear();
            this.leastLeft = Integer.MAX_VALUE;
            this.stallAt = null;
            this.walkStand = null;
            this.waterFails.clear();
            this.scaffoldFails.clear();
            this.badScaffold.clear();
            this.buildScaffold.clear();
            this.startCounts.clear();
            this.bought.clear();
            this.lastFeedbackTick.clear();
            this.placement.setScope(null);
        }

        private boolean watchRefusals(ClientPlayerEntity player) {
            int refused = this.placement.refusedCount();
            if (refused < this.refusedTracked) {
                this.refusedTracked = refused;
            }

            if (refused > this.refusedTracked) {
                for (int i = this.refusedTracked; i < refused; i++) {
                    this.refusalTicks.addLast(this.tick);
                }

                this.refusedTracked = refused;
                BlockPos at = player.getBlockPos();
                if (at.equals(this.refusedStand)) {
                    if (++this.refusedHere >= 2) {
                        this.badStands.put(at.asLong(), this.tick + 600L);
                        this.stopMoving();
                        this.route = null;
                        this.noPlanUntil = this.tick;
                        this.refusedHere = 0;
                        this.feedback("refused-move", "The server refuses blocks placed from this spot, trying from another", 100);
                    }
                } else {
                    this.refusedStand = at;
                    this.refusedHere = 1;
                }
            }

            while (!this.refusalTicks.isEmpty() && this.tick - this.refusalTicks.peekFirst() > 1200L) {
                this.refusalTicks.pollFirst();
            }

            if (!obRelogOnGhosts.get() || this.refusalTicks.size() < 8 || this.tick - this.lastRelogTick < 6000L) {
                return false;
            } else if (this.purchase != null || this.sell != null || this.user != null) {
                return false;
            } else if (!this.relogger.start(this.mc)) {
                return false;
            } else {
                this.lastRelogTick = this.tick;
                this.refusalTicks.clear();
                this.say(ModuleChat.body().warn("The server keeps refusing blocks (ghost blocks)").text(": relogging to sync up, the build carries on after."));
                this.releaseMovement();
                return true;
            }
        }

        private boolean watchStall(ClientPlayerEntity player) {
            if (this.purchase == null && this.sell == null && !this.relogger.active()) {
                int left = this.scan == null ? Integer.MAX_VALUE : this.missingKeys.size() + this.scan.liquids.size() + this.scaffold.size();
                if (this.placement.placedCount() != this.stallProgress
                    || left < this.leastLeft
                    || this.stallAt == null
                    || !this.stallAt.isWithinDistance(player.getBlockPos(), 3.0)) {
                    this.stallProgress = this.placement.placedCount();
                    this.leastLeft = Math.min(this.leastLeft, left);
                    this.stallAt = player.getBlockPos();
                    this.stallSince = this.tick;
                    return false;
                } else if (this.tick - this.stallSince < 1200L) {
                    return false;
                } else {
                    this.stallSince = this.tick;
                    trace(
                        "nothing moved for 1200 ticks at "
                            + player.getBlockPos().toShortString()
                            + ": hop "
                            + (this.hop != null)
                            + " climber "
                            + (this.climber != null)
                            + " bridger "
                            + (this.bridger != null)
                            + " breaker "
                            + (this.breaker == null ? "-" : this.breaker.pos().toShortString())
                            + " filler "
                            + (this.filler == null ? "-" : this.filler.kind() + " " + this.filler.cell().toShortString())
                            + " user "
                            + (this.user != null)
                            + " eater "
                            + (this.eater != null)
                            + " planner "
                            + (this.planner != null)
                            + " route "
                            + (this.route == null ? "-" : this.routeIndex + "/" + this.route.size())
                            + " walker "
                            + this.walker.active()
                            + " placing "
                            + this.placing
                            + " noPlan "
                            + (this.noPlanUntil - this.tick)
                            + " layer "
                            + (this.scan == null ? "?" : this.scan.layer)
                            + " "
                            + this.placement.debugState(player.getBlockPos())
                            + " | "
                            + this.scanState()
                    );
                    this.feedback("stall", "Nothing moved for a minute, starting over from here", 100);
                    if (this.filler != null) {
                        this.waterFails.put(this.filler.cell().asLong(), 2);
                    }

                    if (this.routeTarget != null) {
                        this.deferred.add(this.routeTarget.asLong());
                    }

                    this.releaseMovement();
                    if (this.user != null) {
                        this.user.close(this.mc);
                    }

                    this.user = null;
                    this.filler = null;
                    this.planner = null;
                    this.route = null;
                    this.routeTarget = null;
                    this.stopMoving();
                    this.placement.abort();
                    this.noPlanUntil = this.tick;
                    this.rescanSoon();
                    return true;
                }
            } else {
                this.stallSince = this.tick;
                return false;
            }
        }

        private String scanState() {
            if (this.scan == null) {
                return "no scan";
            } else {
                StringBuilder out = new StringBuilder(
                    "missing "
                        + this.scan.missing.size()
                        + " waiting "
                        + this.scan.waiting.size()
                        + " deferred "
                        + this.deferred.size()
                        + " liquids "
                        + this.scan.liquids.size()
                        + " late "
                        + this.scan.late
                        + " latePhase "
                        + this.latePhase
                        + " whole "
                        + this.scan.wholeSchematic
                        + " waterGivenUp "
                        + this.waterGivenUp
                        + " retriedDeferred "
                        + this.retriedDeferred
                        + " buckets "
                        + (this.mc.player == null ? "?" : count(this.mc.player, Items.WATER_BUCKET))
                );
                int shown = 0;

                for (BuildScan.Cell cell : this.scan.missing) {
                    if (shown++ >= 6) {
                        break;
                    }

                    long key = cell.pos().asLong();
                    out.append(" [")
                        .append(cell.pos().toShortString())
                        .append(' ')
                        .append(cell.expected().getBlock().getName().getString())
                        .append(this.scan.waiting.contains(key) ? " waiting" : "")
                        .append(this.deferred.contains(key) ? " deferred" : "")
                        .append(this.lackingKeys.contains(key) ? " lacking" : "")
                        .append(']');
                }

                return out.toString();
            }
        }

        private void releaseMovement() {
            if (this.climber != null) {
                this.climber.release(this.mc);
            }

            if (this.hop != null) {
                this.hop.release(this.mc);
            }

            if (this.bridger != null) {
                this.bridger.release(this.mc);
            }

            if (this.breaker != null && this.mc.interactionManager != null) {
                this.mc.interactionManager.cancelBlockBreaking();
            }

            if (this.breaker != null) {
                this.breaker.release(this.mc);
            }

            if (this.eater != null) {
                this.eater.release(this.mc);
            }

            this.climber = null;
            this.hop = null;
            this.bridger = null;
            this.breaker = null;
            this.eater = null;
            this.filler = null;
            this.planner = null;
            this.route = null;
            this.routeTarget = null;
            this.walker.stop();
            this.placing = false;
        }

        private void restartAfterRejoin() {
            this.releaseMovement();
            if (this.user != null) {
                this.user.close(this.mc);
            }

            this.user = null;
            if (this.purchase != null) {
                this.purchase.cancel();
            }

            this.purchase = null;
            if (this.sell != null) {
                this.sell.cancel();
            }

            this.sell = null;
            this.placement.reset();
            this.refusedTracked = 0;
            this.scan = null;
            this.nextScan = 0L;
            this.noPlanUntil = 0L;
            trace("back in the world, starting over from a fresh scan");
        }

        private void keepScaffoldList() {
            String world = ScaffoldStore.worldKey(this.mc);
            if (!Objects.equals(world, this.scaffoldWorld)) {
                this.scaffoldStore.save(this.scaffoldWorld, this.scaffold);
                this.scaffold.clear();
                this.scaffoldWorld = world;
                if (world != null) {
                    Set<Long> earlier = this.scaffoldStore.load(world);
                    this.scaffold.addAll(earlier);
                    if (!earlier.isEmpty()) {
                        this.feedback("scaffold-kept", earlier.size() + " scaffold blocks from an earlier session are still there, they get mined too", 1);
                    }
                }
            } else {
                if (this.tick % 100L == 0L) {
                    this.scaffoldStore.save(this.scaffoldWorld, this.scaffold);
                }
            }
        }

        private PlacementConfig config() {
            return new PlacementConfig(
                true, true, 180.0, InventoryPickSourceMode.SERVER_RANGE, true, obTickDelay.get().intValue(), true, 4.5, true, false, false, false, 360.0
            );
        }

        private void step() {
            ClientPlayerEntity player = this.mc.player;
            ClientWorld level = this.mc.world;
            if (player != null && level != null && this.mc.interactionManager != null) {
                this.tick++;
                if (level != this.seenLevel) {
                    if (this.seenLevel != null) {
                        this.restartAfterRejoin();
                    }

                    this.seenLevel = level;
                }

                if (!this.watchRefusals(player)) {
                    this.keepScaffoldList();
                    if (!this.watchStall(player)) {
                        if (this.mc.currentScreen instanceof AbstractSignEditScreen) {
                            this.mc.currentScreen.close();
                        } else if (this.mc.currentScreen instanceof HandledScreen && this.purchase == null && this.sell == null && this.user == null) {
                            if (tracing()) {
                                trace(
                                    "menu "
                                        + this.mc.currentScreen.getTitle().getString()
                                        + " opened; aiming at "
                                        + (
                                            this.mc.crosshairTarget instanceof BlockHitResult hit
                                                ? hit.getBlockPos().toShortString() + " " + level.getBlockState(hit.getBlockPos()).getBlock()
                                                : "-"
                                        )
                                        + " shift "
                                        + player.isSneaking()
                                        + " key "
                                        + this.mc.options.sneakKey.isPressed()
                                        + " hop "
                                        + (this.hop != null)
                                        + " climber "
                                        + (this.climber != null)
                                        + " bridger "
                                        + (this.bridger != null)
                                        + " filler "
                                        + (this.filler != null)
                                        + " user "
                                        + (this.user != null)
                                        + " breaker "
                                        + (this.breaker != null)
                                        + " "
                                        + this.placement.debugState(player.getBlockPos())
                                );
                            }

                            player.closeHandledScreen();
                            this.feedback("stray-menu", "Closed a menu that was opened by mistake", 100);
                        } else if (this.purchase != null) {
                            this.placing = false;
                            if (this.purchaseItem != null
                                && this.purchase.status() == AhPurchase.Status.RUNNING
                                && count(player, this.purchaseItem) >= this.purchaseNeed) {
                                this.purchase.cancel();
                                this.spent = this.spent + this.purchase.spent();
                                this.bought.merge(this.purchaseItem, this.purchase.boughtItems(), Integer::sum);
                                this.feedback("enough-" + this.purchaseName, "Already have enough " + this.purchaseName + ", stopped buying", 1);
                                this.purchase = null;
                                this.rescanSoon();
                            } else if (obKeepTotem.get()
                                && this.totemPopped
                                && this.purchaseItem != Items.TOTEM_OF_UNDYING
                                && !player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)
                                && !Hands.has(player, TOTEM)) {
                                this.purchase.cancel();
                                this.spent = this.spent + this.purchase.spent();
                                if (this.purchaseItem != null) {
                                    this.bought.merge(this.purchaseItem, this.purchase.boughtItems(), Integer::sum);
                                } else {
                                    this.leavesBought = this.leavesBought + this.purchase.boughtItems();
                                }

                                this.purchase = null;
                            } else {
                                this.followPurchase();
                            }
                        } else if (this.sell != null) {
                            this.placing = false;
                            if (!this.sell.tick()) {
                                this.sell = null;
                                this.nextSellTick = this.tick + 200L;
                                this.rescanSoon();
                            }
                        } else if (this.user != null) {
                            this.placing = false;
                            BlockUser.Result result = this.user.tick(this.mc);
                            if (result != BlockUser.Result.RUNNING) {
                                if (this.user.crafter()) {
                                    this.craftersDone.add(this.user.pos().asLong());
                                    if (result == BlockUser.Result.FAILED) {
                                        this.feedback("crafter", "Could not set the crafter at " + this.user.pos().toShortString(), 1);
                                    }
                                } else if (result == BlockUser.Result.FAILED) {
                                    this.clickFailed.add(this.user.pos().asLong());
                                }

                                this.user.close(this.mc);
                                this.user = null;
                                this.rescanSoon();
                            }
                        } else if (this.eater != null) {
                            this.placing = false;
                            Eater.Result result = this.eater.tick(this.mc);
                            if (result != Eater.Result.RUNNING) {
                                this.eater.release(this.mc);
                                this.eater = null;
                            }
                        } else if (this.climber != null) {
                            this.placing = false;
                            Climber.Result result = this.climber.tick(this.mc);
                            if (result != Climber.Result.RUNNING) {
                                this.climber.release(this.mc);
                                this.climber = null;
                                this.walkFails.clear();
                                if (result == Climber.Result.FAILED) {
                                    trace("climb failed at " + player.getBlockPos().toShortString() + " in " + level.getFluidState(player.getBlockPos()));
                                    this.badClimbs.put(this.climber.column().asLong(), this.tick + 1200L);
                                    this.route = null;
                                    if (++this.climbFails >= 2) {
                                        this.climbFails = 0;
                                        this.noClimbUntil = this.tick + 600L;
                                        this.feedback("climb-pause", "Pillaring keeps failing here, trying other spots for 30s", 1);
                                    } else {
                                        this.feedback("climb-failed", "Could not climb here", 60);
                                    }
                                } else {
                                    this.climbFails = 0;
                                }

                                this.rescanSoon();
                            }
                        } else if (this.bridger != null) {
                            this.placing = false;
                            Bridger.Result result = this.bridger.tick(this.mc);
                            if (result != Bridger.Result.RUNNING) {
                                this.bridger.release(this.mc);
                                if (result == Bridger.Result.FAILED) {
                                    trace("bridge failed to " + this.bridger.spot().toShortString() + " from " + player.getBlockPos().toShortString());
                                    this.badStands.put(this.bridger.spot().asLong(), this.tick + 400L);
                                    this.route = null;
                                }

                                this.bridger = null;
                                this.rescanSoon();
                            }
                        } else if (this.hop != null) {
                            this.placing = false;
                            Hop.Result result = this.hop.tick(this.mc);
                            if (result != Hop.Result.RUNNING) {
                                if (result == Hop.Result.FAILED) {
                                    trace(
                                        "hop failed to "
                                            + this.hop.spot().toShortString()
                                            + " from "
                                            + player.getBlockPos().toShortString()
                                            + " y="
                                            + player.getY()
                                    );
                                    this.badStands.put(this.hop.spot().asLong(), this.tick + 400L);
                                    this.route = null;
                                }

                                this.hop = null;
                                if (result == Hop.Result.DONE) {
                                    this.stuckWalks = 0;
                                }

                                this.rescanSoon();
                            }
                        } else if (this.breaker != null) {
                            this.placing = false;
                            Breaker.Result result = this.breaker.tick(this.mc);
                            if (result != Breaker.Result.RUNNING) {
                                if (result == Breaker.Result.DONE) {
                                    long key = this.breaker.pos().asLong();
                                    this.scaffold.remove(key);
                                    this.spentSupport.remove(key);
                                    this.supportFor.remove(key);
                                } else {
                                    this.stuckScaffold.add(this.breaker.pos().asLong());
                                }

                                this.breaker = null;
                                this.rescanSoon();
                            }
                        } else if (this.filler != null) {
                            this.placing = false;
                            CellFiller.Result result = this.filler.tick(this.mc);
                            if (result != CellFiller.Result.RUNNING) {
                                this.fillerDone(result == CellFiller.Result.DONE);
                                this.filler = null;
                                this.rescanSoon();
                            }
                        } else {
                            if (this.route != null) {
                                this.placing = false;
                                if (this.routeIndex < this.route.size()) {
                                    BlockPos passing = this.cleanupLeaf(player, this.routeFloor());
                                    if (passing != null) {
                                        this.mc.options.forwardKey.setPressed(false);
                                        this.mc.options.sprintKey.setPressed(false);
                                        this.mc.options.jumpKey.setPressed(false);
                                        if (player.isOnGround() && !(player.getVelocity().horizontalLengthSquared() > 4.0E-4)) {
                                            trace("mining " + passing.toShortString() + " in passing, standing at " + player.getBlockPos().toShortString());
                                            this.stopMoving();
                                            this.breaker = new Breaker(passing, false);
                                            return;
                                        }

                                        return;
                                    }

                                    BlockPos expected = this.routeIndex == 0 ? this.routeStart : this.route.get(this.routeIndex - 1).pos();
                                    BlockPos at = player.getBlockPos();
                                    if (!player.isOnGround()) {
                                        return;
                                    }

                                    if (expected == null
                                        || at.getX() == expected.getX() && at.getZ() == expected.getZ() && Math.abs(at.getY() - expected.getY()) <= 1) {
                                        StandPlanner.Step next = this.route.get(this.routeIndex++);
                                        if (next.move() != StandPlanner.Move.WALK && next.move() != StandPlanner.Move.LEAP) {
                                            if (next.move() != StandPlanner.Move.BRIDGE) {
                                                int rise = next.pos().getY() - player.getBlockPos().getY();
                                                BlockPos column = next.pos().down(Math.max(1, rise));
                                                if (rise >= 1 && rise <= 2 && this.pillarFits(level, column) && Climber.leavesCount(player) >= rise) {
                                                    this.climber = new Climber(column, this.scaffold, rise);
                                                    return;
                                                }

                                                trace(
                                                    "route pillar refused at "
                                                        + player.getBlockPos().toShortString()
                                                        + " column="
                                                        + column.toShortString()
                                                        + " y="
                                                        + player.getY()
                                                        + " ground="
                                                        + player.isOnGround()
                                                );
                                                this.route = null;
                                                this.noPlanUntil = this.tick + 40L;
                                                return;
                                            }

                                            BlockPos under = next.pos().down();
                                            World schematic = this.schematics.getSchematicWorld();
                                            Item material = null;
                                            if (schematic != null && !schematic.getBlockState(under).isAir()) {
                                                material = BlockStateUtil.requiredItem(schematic.getBlockState(under));
                                                if (material == null || count(player, material) <= 0) {
                                                    trace("route bridge into " + under.toShortString() + " without its block");
                                                    this.route = null;
                                                    this.noPlanUntil = this.tick + 40L;
                                                    return;
                                                }
                                            }

                                            this.bridger = new Bridger(player.getBlockPos(), next.pos(), this.scaffold, material);
                                            if (this.routeIndex < this.route.size()
                                                && this.route.get(this.routeIndex).move() == StandPlanner.Move.BRIDGE
                                                && this.route.get(this.routeIndex).pos().subtract(next.pos()).equals(next.pos().subtract(player.getBlockPos()))) {
                                                this.bridger.chained();
                                            }

                                            return;
                                        }

                                        boolean through = next.move() == StandPlanner.Move.WALK
                                            && this.routeIndex < this.route.size()
                                            && this.route.get(this.routeIndex).move() == StandPlanner.Move.WALK;
                                        this.hop = new Hop(next.pos(), through, next.move() == StandPlanner.Move.LEAP);
                                        boolean far = next.pos().getManhattanDistance(player.getBlockPos())
                                                - Math.abs(next.pos().getY() - player.getBlockPos().getY())
                                            >= 3;
                                        if (this.flatRunAhead(next.pos()) >= 3 || next.move() == StandPlanner.Move.LEAP && far) {
                                            this.hop.sprinting();
                                        }

                                        if (next.move() == StandPlanner.Move.WALK
                                            && (
                                                Walker.risky(level, player.getBlockPos())
                                                    || Walker.risky(level, next.pos())
                                                    || Walker.icy(level, player.getBlockPos())
                                                    || Walker.icy(level, next.pos())
                                            )) {
                                            if (next.pos().getY() >= player.getBlockPos().getY()) {
                                                this.hop.careful();
                                            } else {
                                                this.hop.slow();
                                            }
                                        }

                                        return;
                                    }

                                    this.mc.options.forwardKey.setPressed(false);
                                    this.mc.options.sprintKey.setPressed(false);
                                    this.mc.options.jumpKey.setPressed(false);
                                    if (player.getVelocity().horizontalLengthSquared() > 4.0E-4) {
                                        this.mc.options.sneakKey.setPressed(true);
                                        return;
                                    }

                                    this.mc.options.sneakKey.setPressed(false);
                                    trace("off the route at " + at.toShortString() + ", expected " + expected.toShortString() + ", planning again");
                                    this.route = null;
                                    this.routeTarget = null;
                                    this.noPlanUntil = this.tick;
                                    return;
                                }

                                this.route = null;
                                this.arrivedAt = this.tick;
                                this.placedAtArrival = this.placement.placedCount();
                                this.rescanSoon();
                            }

                            if (this.planner != null) {
                                this.placing = false;
                                this.followPlanner();
                            } else if (this.walker.active()) {
                                this.placing = false;
                                Walker.Result result = this.walker.tick(player, this.tick);
                                if (result == Walker.Result.FAILED) {
                                    if (this.walkStand != null) {
                                        this.badStands.put(this.walkStand.asLong(), this.tick + 1200L);
                                    }

                                    if (this.walkTarget != null && this.walkFails.merge(this.walkTarget.asLong(), 1, Integer::sum) >= 2) {
                                        this.deferred.add(this.walkTarget.asLong());
                                    }

                                    if (this.walkFrom != null && player.getEntityPos().distanceTo(this.walkFrom) < 1.0) {
                                        this.stuckWalks++;
                                    }
                                } else if (result == Walker.Result.ARRIVED) {
                                    this.stuckWalks = 0;
                                }

                                if (result != Walker.Result.RUNNING) {
                                    this.walkTarget = null;
                                    this.rescanSoon();
                                }
                            } else if (this.mc.currentScreen != null) {
                                this.placing = false;
                                if (player.currentScreenHandler != player.playerScreenHandler && ++this.strayMenuTicks > 100) {
                                    this.strayMenuTicks = 0;
                                    player.closeHandledScreen();
                                    this.feedback("stray-menu", "Closed a menu that was left open", 100);
                                }
                            } else {
                                this.strayMenuTicks = 0;
                                if (this.placement.busy()) {
                                    this.placing = true;
                                    if (++this.busyTicks > 100) {
                                        this.busyTicks = 0;
                                        this.placement.abort();
                                        this.feedback("busy-reset", "A placement got stuck, skipping it", 100);
                                    }
                                } else {
                                    this.busyTicks = 0;
                                    if (!obKeepTotem.get() || !this.mindTotem(player)) {
                                        if (obEat.get() && Eater.hungry(player) && this.tick >= this.nextEatTick) {
                                            this.nextEatTick = this.tick + 60L;
                                            if (Eater.hasFood(player)) {
                                                this.stopMoving();
                                                this.eater = new Eater();
                                                return;
                                            }

                                            if (player.getHealth() <= 8.0F) {
                                                this.feedback("no-food", "Low on health and nothing to eat: health won't come back", 600);
                                            }
                                        }

                                        if (this.scan == null
                                            || this.tick >= this.nextScan
                                            || this.placement.placedCount() != this.placedAtScan && this.tick - this.lastScan >= 4L) {
                                            this.rescan(level, player);
                                        }

                                        if (this.scan != null) {
                                            this.decide(level, player);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                this.placing = false;
            }
        }

        private void fillerDone(boolean done) {
            long key = this.filler.cell().asLong();
            switch (this.filler.kind()) {
                case SUPPORT_LEAF:
                    if (done) {
                        this.scaffold.add(key);
                    } else {
                        this.supportFor.remove(key);
                        if (this.scaffoldFails.merge(key, 1, Integer::sum) >= 2) {
                            this.badScaffold.add(key);
                        }
                    }
                    break;
                case WATER_SOURCE:
                case WATERLOG:
                case LAVA_SOURCE:
                    if (done) {
                        this.bucketsEmptied++;
                        this.pouredAt.put(key, this.tick);
                    } else {
                        this.waterFails.merge(key, 1, Integer::sum);
                    }

                    trace((done ? "poured into " : "could not pour into ") + this.filler.cell().toShortString() + " (" + this.filler.kind() + ")");
                    break;
                case REFILL:
                    if (done) {
                        this.bucketsEmptied = Math.max(0, this.bucketsEmptied - 1);
                    } else {
                        this.nextRefillTick = this.tick + 100L;
                    }
            }
        }

        private boolean mindTotem(ClientPlayerEntity player) {
            if (player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)) {
                if (this.totemSwapTick > 0L) {
                    this.feedback("totem-ok", "Totem is in the offhand", 1);
                }

                this.totemPopped = false;
                this.totemSwapTick = 0L;
                return false;
            } else if (Hands.has(player, TOTEM)) {
                if (this.totemSwapTick > 0L && this.tick - this.totemSwapTick < 5L) {
                    return true;
                } else if (!Hands.toOffhand(this.mc, player, TOTEM)) {
                    return false;
                } else {
                    this.totemSwapTick = this.tick;
                    return true;
                }
            } else if (this.tick < this.nextTotemBuyTick) {
                return false;
            } else {
                this.nextTotemBuyTick = this.tick + 1200L;
                if (!obBuyFromAh.get() || room(player, new ItemStack(Items.TOTEM_OF_UNDYING)) <= 0 && !this.startSelling(player, false)) {
                    this.feedback("totem-none", "No totem for the offhand" + (obBuyFromAh.get() ? " and no room to buy one" : " (Buy From AH is off)"), 1200);
                    this.totemPopped = false;
                    return false;
                } else if (this.sell != null) {
                    return true;
                } else {
                    this.feedback("totem-buy", this.totemPopped ? "Totem popped, buying a new one" : "No totem in the offhand, buying one", 1);
                    this.totemPopped = false;
                    return this.startPurchase(Items.TOTEM_OF_UNDYING, 1);
                }
            }
        }

        private void debugLookUp(ClientWorld level, World schematic) {
            if (tracing() && this.tick - this.lastLookUpTrace >= 400L && this.scan != null) {
                for (BuildScan.Cell cell : this.scan.missing) {
                    BlockPos pos = cell.pos();
                    if (StateRules.lookFor(cell.expected()) == Direction.UP && !level.getBlockState(pos.up()).isAir()) {
                        StringBuilder out = new StringBuilder(
                            "lookup "
                                + pos.toShortString()
                                + " waiting="
                                + this.scan.waiting.contains(pos.asLong())
                                + " deferred="
                                + this.deferred.contains(pos.asLong())
                        );

                        for (Direction side : Type.HORIZONTAL) {
                            BlockPos feet = pos.down().offset(side);
                            double floor = Walker.floor(level, feet);
                            Vec3d eye = new Vec3d(feet.getX() + 0.5, (Double.isNaN(floor) ? feet.getY() : floor) + 1.62, feet.getZ() + 0.5);
                            out.append(" ")
                                .append(side)
                                .append("[feet=")
                                .append(level.getBlockState(feet).getBlock().getName().getString())
                                .append(" head=")
                                .append(level.getBlockState(feet.up()).getBlock().getName().getString())
                                .append(" floor=")
                                .append(floor)
                                .append(" wait=")
                                .append(this.scan.waiting.contains(feet.asLong()))
                                .append(" ok=")
                                .append(this.placement.placeableFrom(cell.expected(), pos, eye))
                                .append("]");
                        }

                        trace(out.toString());
                        this.lastLookUpTrace = this.tick;
                        return;
                    }
                }
            }
        }

        private void rescan(ClientWorld level, ClientPlayerEntity player) {
            World schematic = this.schematics.getSchematicWorld();
            List<SchematicManager.ActiveBox> boxes = this.schematics.activeBoxes();
            this.nextScan = this.tick + 20L;
            this.lastScan = this.tick;
            if (this.placement.refusedCount() > this.refusedSeen) {
                this.refusedSeen = this.placement.refusedCount();
                this.feedback("refused", "The server refused " + this.refusedSeen + " blocks so far (ghost blocks); placing slower and trying them again", 200);
            }

            if (this.placement.placedCount() != this.placedAtScan) {
                this.stuckWalks = 0;
            }

            this.placedAtScan = this.placement.placedCount();
            if (schematic != null && !boxes.isEmpty()) {
                Box body = player.getBoundingBox().expand(0.05);
                this.scan = BuildScan.run(
                    level,
                    schematic,
                    boxes,
                    pos -> this.deferred.contains(pos.asLong()) || body.intersects(new Box(pos)) || enclosed(level, pos),
                    pos -> this.deferred.contains(pos.asLong()),
                    this::liquidPending,
                    this.latePhase,
                    this.scaffold,
                    this.craftersDone,
                    obCrafterSlots.get(),
                    obPlaceTnt.get(),
                    obMachineLast.get()
                );
                this.debugLookUp(level, schematic);
                this.scaffold.removeIf(key -> {
                    BlockPos pos = BlockPos.fromLong(key);
                    if (!level.isChunkLoaded(pos)) {
                        return false;
                    } else {
                        BlockState state = level.getBlockState(pos);
                        return !Scaffold.block(state) || !schematic.getBlockState(pos).isAir() && StateRules.done(state, schematic.getBlockState(pos));
                    }
                });

                for (long key : this.scaffold) {
                    if (!schematic.getBlockState(BlockPos.fromLong(key)).isAir()) {
                        this.buildScaffold.add(key);
                    }
                }

                this.missingKeys.clear();

                for (BuildScan.Cell cell : this.scan.missing) {
                    this.missingKeys.add(cell.pos().asLong());
                }

                this.lackingKeys.clear();
                if (!obBuyFromAh.get()) {
                    Map<Item, Boolean> lacks = new HashMap<>();

                    for (BuildScan.Cell cell : this.scan.missing) {
                        if (lacking(player, cell.expected(), lacks)) {
                            this.lackingKeys.add(cell.pos().asLong());
                        }
                    }
                }

                this.trackStubborn();
                if (this.scan.layer != Integer.MAX_VALUE && this.scan.layer != this.shownLayer) {
                    this.shownLayer = this.scan.layer;
                    long left = this.scan.missing.stream().filter(cellx -> cellx.pos().getY() == this.scan.layer).count();
                    this.feedback("layer", "Layer Y=" + this.scan.layer + ", " + left + (left == 1L ? " block" : " blocks") + " to place", 1);
                }
            } else {
                this.scan = null;
                this.placing = false;
                this.feedback("no-schematic", "No active Litematica placement", 100);
            }
        }

        private void trackStubborn() {
            if (!this.scan.wholeSchematic) {
                int top = this.scan.layer + 1;
                this.tries.keySet().removeIf(key -> BlockPos.unpackLongY(key) <= top && !this.missingKeys.contains(key));
            } else {
                this.tries.keySet().retainAll(this.missingKeys);
            }

            this.stubborn.clear();

            for (Entry<Long, Integer> entry : this.tries.entrySet()) {
                if (entry.getValue() >= 8) {
                    if (this.deferred.add(entry.getKey())) {
                        this.feedback(
                            "gave-up-" + entry.getKey(),
                            "The block at " + BlockPos.fromLong(entry.getKey()).toShortString() + " keeps disappearing, skipping it",
                            1
                        );
                    }
                } else if (entry.getValue() >= 3) {
                    this.stubborn.add(entry.getKey());
                }
            }
        }

        private void rescanSoon() {
            this.nextScan = Math.min(this.nextScan, this.tick + 1L);
        }

        private void decide(ClientWorld level, ClientPlayerEntity player) {
            if (this.armed) {
                this.endOfBuild(level, player);
            } else {
                int layer = this.scan.layer;
                World shown = this.schematics.getSchematicWorld();
                Item routeItem = this.routeTarget != null && shown != null ? BlockStateUtil.requiredItem(shown.getBlockState(this.routeTarget)) : null;
                this.routeItemTicks = routeItem != null && count(player, routeItem) > 0 ? this.routeItemTicks + 1 : 0;
                int top = layer != Integer.MAX_VALUE ? layer : this.highestMissing();
                int water = top == Integer.MIN_VALUE ? 0 : this.waterWanted(top);
                int lava = top == Integer.MIN_VALUE ? 0 : this.cappedLavaWanted(top);
                if (water <= 0 || !this.refillWater(level, player, water)) {
                    if (obBuyFromAh.get() && top != Integer.MIN_VALUE) {
                        Map<Item, Integer> needs = this.scan.needs(top);
                        if (water > 0) {
                            needs.put(Items.WATER_BUCKET, water);
                        }

                        if (lava > 0) {
                            needs.put(Items.LAVA_BUCKET, Math.min(lava, 8));
                        }

                        if (this.buyMissing(player, needs)) {
                            return;
                        }
                    }

                    BlockPos leaf = this.cleanupLeaf(player);
                    if (leaf != null) {
                        this.breaker = new Breaker(leaf, false);
                        this.placing = false;
                    } else if (!this.sweepFinishedLayers(level, player)) {
                        if (obCrafterSlots.get()) {
                            for (BlockPos pos : this.scan.crafters) {
                                if (this.inReach(player, pos) && Aim.at(this.mc, pos) != null) {
                                    this.user = BlockUser.crafter(pos, this.scan.crafterSlots.get(pos));
                                    this.placing = false;
                                    return;
                                }
                            }
                        }

                        if (obClickStates.get()) {
                            for (BuildScan.Cell cell : this.scan.adjust) {
                                if (!this.clickFailed.contains(cell.pos().asLong()) && this.inReach(player, cell.pos()) && Aim.at(this.mc, cell.pos()) != null) {
                                    this.user = BlockUser.adjust(cell.pos(), cell.expected());
                                    this.placing = false;
                                    return;
                                }
                            }
                        }

                        if (!obPlaceWater.get() || !this.waterNow(player) && !this.cappedLavaNow(level, player)) {
                            if (top == Integer.MIN_VALUE) {
                                this.endOfBuild(level, player);
                            } else {
                                Vec3d eye = player.getEyePos();
                                Set<Long> waiting = this.scan.waiting;
                                Set<Long> exit = lastExit(level, player);
                                this.placement
                                    .setScope(
                                        new BuildScope(
                                            top,
                                            40.0,
                                            posx -> waiting.contains(posx.asLong())
                                                || exit.contains(posx.asLong())
                                                || this.stubborn.contains(posx.asLong()) && posx.toCenterPos().distanceTo(eye) > 2.8
                                                || this.deferred.contains(posx.asLong()) && this.tries.getOrDefault(posx.asLong(), 0) >= 8
                                        )
                                    );
                                if (!this.placing) {
                                    this.placing = true;
                                    this.placingSince = this.tick;
                                }

                                if (this.tick - this.placingSince >= 4L && this.placement.ticksWithoutTarget() >= 4L) {
                                    if (!obSupportLeaves.get() || !this.placeSupport(level, player, top, true)) {
                                        if (!obSupportLeaves.get()
                                            || this.routeTarget == null
                                            || this.tick - this.arrivedAt >= 34L
                                            || !this.placeSupportFor(level, player, this.routeTarget)) {
                                            if (this.walking || this.tick < this.noPlanUntil || !this.plan(level, player, top)) {
                                                int feet = player.getBlockPos().getY();
                                                if (!this.walking || layer == Integer.MAX_VALUE || layer < feet + 2 || !this.goUp(level, player)) {
                                                    if (this.walking
                                                        && layer != Integer.MAX_VALUE
                                                        && layer >= feet
                                                        && this.stuckWalks >= 2
                                                        && this.goUp(level, player)) {
                                                        this.stuckWalks = 0;
                                                    } else if (!this.walkTowardsWork(level, player, top)) {
                                                        if (!obSupportLeaves.get() || !this.placeSupport(level, player, top, false)) {
                                                            if (!this.walking || layer == Integer.MAX_VALUE || layer < feet || !this.goUp(level, player)) {
                                                                if (layer == Integer.MAX_VALUE) {
                                                                    this.endOfBuild(level, player);
                                                                } else if (this.tick - this.lastStuckTick >= 60L) {
                                                                    this.lastStuckTick = this.tick;
                                                                    BuildScan.Cell stuck = this.nearestOpen(player, top);
                                                                    if (stuck != null) {
                                                                        trace(
                                                                            "stuck, skipping "
                                                                                + stuck.pos().toShortString()
                                                                                + " at "
                                                                                + player.getBlockPos().toShortString()
                                                                        );
                                                                        this.deferred.add(stuck.pos().asLong());
                                                                    }

                                                                    this.feedback(
                                                                        "stuck",
                                                                        "Can't reach the rest of layer Y=" + layer + " from here, skipping it for now",
                                                                        100
                                                                    );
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
            }
        }

        private static Set<Long> lastExit(ClientWorld level, ClientPlayerEntity player) {
            BlockPos feet = player.getBlockPos();
            List<BlockPos> exits = Walker.steps(level, feet);
            if (exits.size() != 1) {
                return Set.of();
            } else {
                BlockPos out = exits.get(0);
                Set<Long> keep = new HashSet<>();

                for (int dy = 0; dy <= 2; dy++) {
                    keep.add(out.up(dy).asLong());
                }

                if (out.getY() > feet.getY()) {
                    keep.add(feet.up(2).asLong());
                }

                keep.add(feet.offset(Direction.getFacing((float)(out.getX() - feet.getX()), 0.0F, (float)(out.getZ() - feet.getZ()))).up().asLong());
                return keep;
            }
        }

        private int highestMissing() {
            int best = Integer.MIN_VALUE;

            for (BuildScan.Cell cell : this.scan.missing) {
                if (!this.scan.waiting.contains(cell.pos().asLong())) {
                    best = Math.max(best, cell.pos().getY());
                }
            }

            return best;
        }

        private boolean goUp(ClientWorld level, ClientPlayerEntity player) {
            BlockPos spot = Hop.spot(level, player, pos -> false);
            if (spot != null) {
                this.stopMoving();
                this.hop = new Hop(spot);
                return true;
            } else {
                return this.startClimb(player);
            }
        }

        private boolean placeSupport(ClientWorld level, ClientPlayerEntity player, int top, boolean waitForNeighbours) {
            for (BuildScan.Cell cell : this.scan.missing) {
                BlockPos pos = cell.pos();
                if (pos.getY() <= top
                    && !this.deferred.contains(pos.asLong())
                    && !this.scan.waiting.contains(pos.asLong())
                    && this.inReach(player, pos)
                    && !(cell.expected().getBlock() instanceof FallingBlock)
                    && (StateRules.lookFor(cell.expected()) != Direction.UP || pos.equals(this.routeTarget))
                    && (!waitForNeighbours || !this.missingNeighbour(pos) && !bridgeable(level, cell.expected(), pos))
                    && this.placeSupportFor(level, player, pos)) {
                    return true;
                }
            }

            return false;
        }

        private static boolean bridgeable(ClientWorld level, BlockState expected, BlockPos pos) {
            if (StateRules.lookFor(expected) == null
                && StateRules.flatLookFor(expected) == null
                && !(expected.getBlock() instanceof FallingBlock)
                && expected.isFullCube(level, pos)) {
                for (Direction side : Type.HORIZONTAL) {
                    BlockPos next = pos.offset(side);
                    if (Block.isFaceFullSquare(level.getBlockState(next).getOutlineShape(level, next), side.getOpposite()) && Walker.roomAt(level, next.up())) {
                        return true;
                    }
                }

                return false;
            } else {
                return false;
            }
        }

        private boolean placeSupportFor(ClientWorld level, ClientPlayerEntity player, BlockPos pos) {
            if ((!this.latePhase || !obPlaceTnt.get()) && this.missingKeys.contains(pos.asLong()) && !this.scan.waiting.contains(pos.asLong())) {
                World schematic = this.schematics.getSchematicWorld();
                if (schematic == null) {
                    return false;
                } else {
                    BlockState expected = schematic.getBlockState(pos);
                    if (!(expected.getBlock() instanceof FallingBlock) && !this.placement.placeableFrom(expected, pos, player.getEyePos())) {
                        List<BlockPos> chain = this.scaffoldFor(level, expected, pos, player.getEyePos());
                        if (chain == null) {
                            return false;
                        } else {
                            BlockPos next = chain.get(0);
                            if (!CellFiller.reachable(this.mc, next, CellFiller.Kind.SUPPORT_LEAF)) {
                                return false;
                            } else if (Scaffold.count(player) >= 1) {
                                trace("scaffold " + next.toShortString() + " (" + chain.size() + " to go) for " + pos.toShortString());
                                this.stopMoving();
                                this.supportFor.put(next.asLong(), pos.asLong());
                                if (pos.equals(this.routeTarget)) {
                                    this.proppedAt = this.tick;
                                }

                                if (!schematic.getBlockState(next).isAir()) {
                                    this.buildScaffold.add(next.asLong());
                                }

                                this.filler = new CellFiller(next, CellFiller.Kind.SUPPORT_LEAF);
                                return true;
                            } else if (obBuyFromAh.get()) {
                                return this.buyLeaves();
                            } else {
                                this.feedback("no-scaffold", "Need glass (or leaves) to prop blocks up", 200);
                                return false;
                            }
                        }
                    } else {
                        return false;
                    }
                }
            } else {
                return false;
            }
        }

        private List<BlockPos> scaffoldFor(ClientWorld level, BlockState expected, BlockPos pos, Vec3d eye) {
            World schematic = this.schematics.getSchematicWorld();
            if (schematic == null) {
                return null;
            } else {
                double reach = (this.mc.player == null ? 4.5 : this.mc.player.getBlockInteractionRange()) - 0.6;
                Direction look = StateRules.lookFor(expected);
                Direction flat = StateRules.flatLookFor(expected);
                Box body = new Box(eye.x - 0.3, eye.y - 1.62, eye.z - 0.3, eye.x + 0.3, eye.y + 0.18, eye.z + 0.3);

                for (int pass = 0; pass < 2; pass++) {
                    for (BlockPos top : BuildOrder.supportCells(expected, pos)) {
                        boolean fits = pass == 0 ? scaffoldFits(level, schematic, top) : this.buildCellFits(level, schematic, top);
                        if (fits && !this.badScaffold.contains(top.asLong()) && !body.intersects(new Box(top))) {
                            Direction toward = Direction.getFacing(
                                (float)(pos.getX() - top.getX()), (float)(pos.getY() - top.getY()), (float)(pos.getZ() - top.getZ())
                            );
                            Vec3d face = top.toCenterPos().offset(toward, 0.5);
                            Vec3d to = face.subtract(eye);
                            boolean fromBelowLater = look == Direction.UP && top.equals(pos.up());
                            if (fromBelowLater
                                ? !(eye.y <= top.getY() + 0.05) && !(top.toCenterPos().distanceTo(eye) > reach + 0.5)
                                : !(to.length() > reach)
                                    && PlacementUtil.isFaceVisibleToEye(top, toward, eye)
                                    && (look == null || Walker.dominant(to, look))
                                    && (flat == null || Walker.facingFlat(to, flat))) {
                                List<BlockPos> chain = new ArrayList<>();
                                BlockPos cell = top;
                                boolean grounded = false;

                                for (int i = 0;
                                    i < 4
                                        && (i <= 0 || scaffoldFits(level, schematic, cell) && !body.intersects(new Box(cell)))
                                        && !(cell.toCenterPos().distanceTo(eye) > reach + 0.5);
                                    i++
                                ) {
                                    chain.add(cell);
                                    if (i == 0 && sideBase(level, cell, pos, eye) || solidUnder(level, cell) && eye.y > cell.getY() + 0.05) {
                                        grounded = true;
                                        break;
                                    }

                                    cell = cell.down();
                                }

                                if (!grounded && chain.size() >= 1 && scaffoldFits(level, schematic, top)) {
                                    List<BlockPos> beside = this.besideChain(level, schematic, top, pos, eye, body, reach);
                                    if (beside != null) {
                                        return beside;
                                    }
                                }

                                if (grounded && (chain.size() <= 1 || !(eye.y <= top.getY() + 0.05))) {
                                    Collections.reverse(chain);
                                    if (Aim.against(this.mc, chain.get(0), null, eye) != null) {
                                        return chain;
                                    }
                                }
                            }
                        }
                    }
                }

                return null;
            }
        }

        private List<BlockPos> besideChain(ClientWorld level, World schematic, BlockPos top, BlockPos forPos, Vec3d eye, Box body, double reach) {
            if (eye.y <= top.getY() + 0.05) {
                return null;
            } else {
                for (Direction side : Type.HORIZONTAL) {
                    BlockPos piece = top.offset(side);
                    if (!piece.equals(forPos)
                        && scaffoldFits(level, schematic, piece)
                        && solidUnder(level, piece)
                        && !body.intersects(new Box(piece))
                        && !(piece.toCenterPos().distanceTo(eye) > reach + 0.5)
                        && !this.badScaffold.contains(piece.asLong())
                        && Aim.against(this.mc, piece, null, eye) != null) {
                        return new ArrayList<>(List.of(piece, top));
                    }
                }

                return null;
            }
        }

        private boolean buildCellFits(ClientWorld level, World schematic, BlockPos cell) {
            if (this.missingKeys.contains(cell.asLong()) && level.getBlockState(cell).isAir() && !waterCell(level, schematic, cell)) {
                for (Direction way : Direction.values()) {
                    BlockPos next = cell.offset(way);
                    BlockState watcher = schematic.getBlockState(next);
                    if (watcher.getBlock() instanceof ObserverBlock && next.offset(watcher.get(Properties.FACING)).equals(cell)) {
                        return false;
                    }
                }

                return true;
            } else {
                return false;
            }
        }

        private static boolean sideBase(ClientWorld level, BlockPos cell, BlockPos forPos, Vec3d eye) {
            for (Direction way : Direction.values()) {
                BlockPos base = cell.offset(way);
                if (!base.equals(forPos)) {
                    BlockState state = level.getBlockState(base);
                    if (!state.isReplaceable() && !state.getOutlineShape(level, base).isEmpty() && PlacementUtil.isFaceVisibleToEye(base, way.getOpposite(), eye)) {
                        return true;
                    }
                }
            }

            return false;
        }

        private static boolean solidUnder(ClientWorld level, BlockPos cell) {
            BlockState under = level.getBlockState(cell.down());
            return !under.isReplaceable() && !under.getOutlineShape(level, cell.down()).isEmpty();
        }

        private boolean neededNow(BlockPos pos) {
            int top = this.scan != null && this.scan.layer != Integer.MAX_VALUE ? this.scan.layer : Integer.MAX_VALUE;
            Mutable cell = new Mutable();

            for (int dy = -1; dy <= 1; dy++) {
                if (pos.getY() + dy <= top) {
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            long key = cell.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz).asLong();
                            if (this.missingKeys.contains(key)
                                && !this.deferred.contains(key)
                                && !this.scan.waiting.contains(key)
                                && !this.lackingKeys.contains(key)) {
                                return true;
                            }
                        }
                    }
                }
            }

            return false;
        }

        private boolean missingNeighbour(BlockPos pos) {
            for (Direction direction : Direction.values()) {
                long key = pos.offset(direction).asLong();
                if (this.missingKeys.contains(key) && !this.deferred.contains(key) && !this.scan.waiting.contains(key) && !this.lackingKeys.contains(key)) {
                    return true;
                }
            }

            return false;
        }

        private boolean pillarFits(ClientWorld level, BlockPos column) {
            Long bad = this.badClimbs.get(column.asLong());
            if (bad != null && bad > this.tick) {
                return false;
            } else if (level.getFluidState(column).getHeight(level, column) > 0.4F) {
                return false;
            } else {
                World schematic = this.schematics.getSchematicWorld();

                for (int dy = 0; dy < 2; dy++) {
                    BlockPos cell = column.up(dy);
                    if (!scaffoldFits(level, schematic, cell) && !runningWaterFits(level, schematic, cell)) {
                        return false;
                    }
                }

                return Climber.hasRoom(this.mc, column);
            }
        }

        private boolean digOut(ClientWorld level, ClientPlayerEntity player) {
            BlockPos feet = player.getBlockPos();
            BlockState here = level.getBlockState(feet);
            if (!here.isAir()
                && !here.isReplaceable()
                && !here.isFullCube(level, feet)
                && !(level.getBlockEntity(feet) instanceof Inventory)
                && !(here.getHardness(level, feet) < 0.0F)) {
                for (Direction side : Direction.values()) {
                    if (!level.getFluidState(feet.offset(side)).isEmpty()) {
                        return false;
                    }
                }

                trace("shut in on " + here + " at " + feet.toShortString() + ", mining it to pillar out");
                this.feedback("dig-out", "Shut in at " + feet.toShortString() + ", mining the block underfoot to climb out (it goes back in later)", 100);
                this.stopMoving();
                this.breaker = new Breaker(feet, false);
                return true;
            } else {
                return false;
            }
        }

        private boolean escapeClimb(ClientWorld level) {
            BlockPos column = Climber.column(this.mc);
            World schematic = this.schematics.getSchematicWorld();
            if (column != null && schematic != null && Climber.hasRoom(this.mc, column)) {
                for (int dy = 0; dy < 2; dy++) {
                    BlockPos cell = column.up(dy);
                    if (!level.getBlockState(cell).isReplaceable()
                        || !level.getFluidState(cell).isEmpty() && !runningWaterFits(level, schematic, cell)
                        || schematic.getBlockState(cell).getBlock() instanceof FluidBlock) {
                        return false;
                    }
                }

                for (int dyx = 0; dyx < 2; dyx++) {
                    BlockPos cell = column.up(dyx);
                    if (!schematic.getBlockState(cell).isAir()) {
                        this.buildScaffold.add(cell.asLong());
                    }
                }

                trace("shut in at " + column.toShortString() + ", pillaring out");
                this.stopMoving();
                this.climber = new Climber(column, this.scaffold);
                return true;
            } else {
                return false;
            }
        }

        private static boolean runningWaterFits(ClientWorld level, World schematic, BlockPos cell) {
            FluidState now = level.getFluidState(cell);
            if (!now.isEmpty() && !now.isStill() && level.getBlockState(cell).isReplaceable()) {
                BlockState planned = schematic == null ? Blocks.AIR.getDefaultState() : schematic.getBlockState(cell);
                return planned.isAir() || planned.getBlock() instanceof FluidBlock && !planned.getFluidState().isStill();
            } else {
                return false;
            }
        }

        static boolean scaffoldFits(ClientWorld level, World schematic, BlockPos cell) {
            BlockState there = level.getBlockState(cell);
            if (there.isReplaceable() && !waterCell(level, schematic, cell)) {
                if (schematic != null && !schematic.getBlockState(cell).isAir()) {
                    return false;
                } else {
                    for (Direction way : Direction.values()) {
                        BlockPos next = cell.offset(way);
                        BlockState watcher = schematic != null ? schematic.getBlockState(next) : level.getBlockState(next);
                        if (watcher.getBlock() instanceof ObserverBlock && next.offset(watcher.get(Properties.FACING)).equals(cell)) {
                            return false;
                        }
                    }

                    return true;
                }
            } else {
                return false;
            }
        }

        static boolean waterCell(ClientWorld level, World schematic, BlockPos pos) {
            return !level.getFluidState(pos).isEmpty() || schematic != null && !schematic.getBlockState(pos).getFluidState().isEmpty();
        }

        private static boolean floating(ClientWorld level, BlockPos pos) {
            for (Direction direction : Direction.values()) {
                if (!level.getBlockState(pos.offset(direction)).isReplaceable()) {
                    return false;
                }
            }

            return true;
        }

        private boolean buyMissing(ClientPlayerEntity player, Map<Item, Integer> needs) {
            if (this.tick - this.lastPlaceTick < 40L) {
                return false;
            } else {
                List<Entry<Item, Integer>> wanted = new ArrayList<>(needs.entrySet());
                wanted.sort(Comparator.comparing(entryx -> Registries.ITEM.getId((Item)entryx.getKey()).toString()));

                for (Entry<Item, Integer> entry : wanted) {
                    Item item = entry.getKey();
                    int missing = entry.getValue() - count(player, item);
                    if (missing > 0) {
                        int room = room(player, new ItemStack(item));
                        if (item == Items.WATER_BUCKET) {
                            room = Math.min(room - 4, 8);
                        }

                        if (room > 0) {
                            return this.startPurchase(item, Math.min(buyAmount(item, missing), room));
                        }

                        if (this.startSelling(player, false)) {
                            return true;
                        }
                    }
                }

                return false;
            }
        }

        private static int buyAmount(Item item, int missing) {
            int stack = new ItemStack(item).getMaxCount();
            return missing > 16 && stack > 16 ? (missing + stack - 1) / stack * stack : missing;
        }

        private boolean startPurchase(Item item, int amount) {
            long left = this.remainingBudget();
            if (left < 0L) {
                this.say(ModuleChat.body().warn("Max Total Spend reached").text(", stopping."));
                SchematicBuilder.this.toggle();
                return true;
            } else {
                this.stopMoving();
                this.purchaseItem = item;
                this.purchaseNeed = this.mc.player == null ? amount : count(this.mc.player, item) + amount;
                this.purchaseName = new ItemStack(item).getName().getString();
                this.purchase = item == Items.GLASS
                    ? AhPurchase.startAny(
                        SchematicBuilder.this, Items.GLASS, "Glass", "glass stack", stack -> stack.isOf(Items.GLASS), amount, this.maxListing, obRefresh.get().intValue(), left
                    )
                    : AhPurchase.start(SchematicBuilder.this, item, amount, this.maxListing, obRefresh.get().intValue(), left);
                return true;
            }
        }

        private boolean buyLeaves() {
            ClientPlayerEntity player = this.mc.player;
            if (player != null && (room(player, new ItemStack(Items.GLASS)) > 0 || this.startSelling(player, false))) {
                if (this.sell != null) {
                    return true;
                } else {
                    long left = this.remainingBudget();
                    if (left < 0L) {
                        this.say(ModuleChat.body().warn("Max Total Spend reached").text(", stopping."));
                        SchematicBuilder.this.toggle();
                        return true;
                    } else {
                        this.stopMoving();
                        this.purchaseItem = null;
                        this.purchaseName = "Leaves";
                        this.purchase = AhPurchase.startAny(
                            SchematicBuilder.this, Items.GLASS, "Glass", "glass stack", Scaffold::glass, 16, this.maxListing, obRefresh.get().intValue(), left
                        );
                        return true;
                    }
                }
            } else {
                this.feedback("leaves-room", "No free inventory slot for leaves", 200);
                return false;
            }
        }

        private long remainingBudget() {
            if (this.spendLimit <= 0L) {
                return 0L;
            } else {
                long left = this.spendLimit - this.spent;
                return left > 0L ? left : -1L;
            }
        }

        private void followPurchase() {
            AhPurchase.Status status = this.purchase.status();
            if (status != AhPurchase.Status.RUNNING) {
                this.spent = this.spent + this.purchase.spent();
                if (this.purchaseItem != null) {
                    this.bought.merge(this.purchaseItem, this.purchase.boughtItems(), Integer::sum);
                } else {
                    this.leavesBought = this.leavesBought + this.purchase.boughtItems();
                }

                this.purchase = null;
                this.rescanSoon();
                if (status == AhPurchase.Status.FAILED) {
                    this.say(ModuleChat.body().danger("Could not buy " + this.purchaseName).text(", Schematic Builder stopped."));
                    SchematicBuilder.this.toggle();
                }
            }
        }

        private boolean startClimb(ClientPlayerEntity player) {
            if (!obClimb.get()) {
                this.feedback("climb-off", "The next layer is out of reach; turn on Climb With Leaves to go up", 200);
                return false;
            } else if (Climber.leavesCount(player) < 2) {
                if (obBuyFromAh.get()) {
                    return this.buyLeaves();
                } else {
                    this.feedback("no-leaves", "Need at least 2 leaves to climb", 200);
                    return false;
                }
            } else if (this.tick < this.noClimbUntil) {
                return false;
            } else {
                BlockPos column = Climber.column(this.mc);
                if (column != null && this.pillarFits(this.mc.world, column)) {
                    this.stopMoving();
                    this.placing = false;
                    this.climber = new Climber(column, this.scaffold);
                    this.feedback("climbing", "Climbing 2 blocks with leaves", 20);
                    return true;
                } else {
                    this.feedback("climb-room", "No room to pillar here (solid ground, no water, no placed block in the way)", 200);
                    return false;
                }
            }
        }

        private boolean walkTowardsWork(ClientWorld level, ClientPlayerEntity player, int top) {
            List<BuildScan.Cell> open = new ArrayList<>();

            for (BuildScan.Cell cell : this.scan.missing) {
                long key = cell.pos().asLong();
                if (cell.pos().getY() <= top && !this.deferred.contains(key) && !this.scan.waiting.contains(key) && !enclosed(level, cell.pos())) {
                    open.add(cell);
                }
            }

            open.sort(Comparator.comparingDouble(cellx -> cellx.pos().getSquaredDistance(player.getEntityPos())));
            BlockPos at = player.getBlockPos();

            for (int i = 0; i < open.size() && i < 16; i++) {
                BuildScan.Cell cellx = open.get(i);
                if (!this.walking) {
                    return false;
                }

                boolean close = this.stubborn.contains(cellx.pos().asLong());
                BlockPos stand = close
                    ? Walker.standFor(level, player, cellx.pos(), cellx.expected(), this::badStand, 2.2)
                    : Walker.standFor(level, player, cellx.pos(), cellx.expected(), this::badStand);
                if (stand != null && !stand.equals(at)) {
                    this.walkTarget = cellx.pos();
                    this.walkTo(player, stand);
                    return true;
                }

                if (this.walkFails.merge(cellx.pos().asLong(), 1, Integer::sum) >= 2) {
                    this.deferred.add(cellx.pos().asLong());
                }
            }

            return false;
        }

        private boolean badStand(BlockPos pos) {
            Long until = this.badStands.get(pos.asLong());
            if (until == null) {
                return false;
            } else if (until > this.tick) {
                return true;
            } else {
                this.badStands.remove(pos.asLong());
                return false;
            }
        }

        private boolean plan(ClientWorld level, ClientPlayerEntity player, int top) {
            this.missedRouteTarget(player);
            if (this.climbTo != Integer.MIN_VALUE) {
                BlockPos column = player.getBlockPos().getY() < this.climbTo && Climber.leavesCount(player) >= 2 && this.tick >= this.noClimbUntil
                    ? Climber.column(this.mc)
                    : null;
                if (column != null && this.pillarFits(level, column)) {
                    this.stopMoving();
                    this.climber = new Climber(column, this.scaffold);
                    return true;
                }

                this.climbTo = Integer.MIN_VALUE;
            }

            List<StandPlanner.Target> targets = new ArrayList<>();
            Map<Item, Integer> lacking = new HashMap<>();

            for (BuildScan.Cell cell : this.scan.missing) {
                if (cell.pos().getY() <= top && !this.deferred.contains(cell.pos().asLong()) && !this.scan.waiting.contains(cell.pos().asLong())) {
                    Item item = BlockStateUtil.requiredItem(cell.expected());
                    if (item != null) {
                        if (count(player, item) <= 0) {
                            lacking.merge(item, 1, Integer::sum);
                        } else {
                            targets.add(
                                new StandPlanner.Target(
                                    cell.pos(),
                                    cell.expected(),
                                    StandPlanner.Use.PLACE,
                                    this.stubborn.contains(cell.pos().asLong()) ? 2.5999999999999996 : Double.MAX_VALUE
                                )
                            );
                        }
                    }
                }
            }

            if (Hands.has(player, stack -> stack.isOf(Items.WATER_BUCKET))) {
                for (BuildScan.Liquid liquid : this.scan.liquids) {
                    if (liquid.kind() != CellFiller.Kind.LAVA_SOURCE && this.dueNow(liquid) && this.waterPending(liquid.pos())) {
                        targets.add(liquidTarget(level, liquid));
                    }
                }
            }

            if (Hands.has(player, stack -> stack.isOf(Items.LAVA_BUCKET)) && !this.lavaGivenUp) {
                World schematic = this.schematics.getSchematicWorld();
                List<StandPlanner.Target> lava = new ArrayList<>();

                for (BuildScan.Liquid liquidx : this.scan.liquids) {
                    if (liquidx.capped()
                        && (this.scan.layer == Integer.MAX_VALUE || liquidx.pos().getY() < this.scan.layer)
                        && this.liquidPending(liquidx.pos())
                        && schematic != null
                        && walledIn(level, schematic, liquidx.pos())) {
                        lava.add(liquidTarget(level, liquidx));
                    }
                }

                if (!lava.isEmpty() && this.tick >= this.lavaFirstUntil) {
                    this.lavaFirstUntil = this.tick + 200L;
                    this.lavaPlanning = true;
                    this.startPlanner(level, player, lava);
                    return true;
                }

                targets.addAll(lava);
            }

            if (!lacking.isEmpty() && !obBuyFromAh.get()) {
                List<String> names = new ArrayList<>();
                lacking.forEach((itemx, n) -> names.add(n + "x " + new ItemStack(itemx).getName().getString()));
                this.feedback(
                    "lacking",
                    "Missing in inventory: "
                        + String.join(", ", names.subList(0, Math.min(6, names.size())))
                        + (names.size() > 6 ? " and more" : "")
                        + " (Buy From AH is off)",
                    400
                );
            }

            if (targets.isEmpty()) {
                return false;
            } else {
                this.startPlanner(level, player, targets);
                return true;
            }
        }

        private void missedRouteTarget(ClientPlayerEntity player) {
            if (this.routeTarget != null && this.tick - this.arrivedAt < 34L) {
                long key = this.routeTarget.asLong();
                if (this.missingKeys.contains(key) && this.placement.placedCount() > this.placedAtArrival) {
                    trace("placed others instead of " + this.routeTarget.toShortString());
                } else if (this.missingKeys.contains(key) && this.proppedAt >= this.arrivedAt) {
                    trace("propped " + this.routeTarget.toShortString() + ", placing it comes next");
                } else if (this.missingKeys.contains(key) && this.routeItemTicks < 4) {
                    trace("arrived without the item for " + this.routeTarget.toShortString());
                } else if (this.missingKeys.contains(key)) {
                    World schematic = this.schematics.getSchematicWorld();
                    boolean now = tracing()
                        && schematic != null
                        && this.placement.placeableFrom(schematic.getBlockState(this.routeTarget), this.routeTarget, player.getEyePos());
                    if (tracing()) {
                        trace(
                            "arrived but did not place "
                                + this.routeTarget.toShortString()
                                + " standing at "
                                + player.getBlockPos().toShortString()
                                + " planned "
                                + (this.routeStand == null ? "?" : this.routeStand.toShortString())
                                + " pos="
                                + player.getEntityPos()
                                + " exactNow="
                                + now
                                + " waiting="
                                + this.scan.waiting.contains(key)
                                + " stubborn="
                                + this.stubborn.contains(key)
                                + " "
                                + this.placement.debugState(this.routeTarget)
                        );
                    }

                    if (this.walkFails.merge(key, 1, Integer::sum) >= 2) {
                        this.deferred.add(key);
                    }
                } else if (this.routeUse == StandPlanner.Use.BREAK && this.scaffold.contains(key)) {
                    trace("arrived but did not mine the leaf at " + this.routeTarget.toShortString());
                    this.walkFails.merge(key, 1, Integer::sum);
                } else if ((this.routeUse == StandPlanner.Use.POUR || this.routeUse == StandPlanner.Use.WATERLOG)
                    && this.scan.liquids.stream().anyMatch(liquid -> liquid.pos().asLong() == key)) {
                    trace("arrived but could not pour into " + this.routeTarget.toShortString());
                    this.waterFails.merge(key, 1, Integer::sum);
                }
            }

            this.routeTarget = null;
        }

        private static StandPlanner.Target liquidTarget(ClientWorld level, BuildScan.Liquid liquid) {
            return new StandPlanner.Target(
                liquid.pos(), level.getBlockState(liquid.pos()), liquid.kind() == CellFiller.Kind.WATERLOG ? StandPlanner.Use.WATERLOG : StandPlanner.Use.POUR
            );
        }

        private void startPlanner(ClientWorld level, ClientPlayerEntity player, List<StandPlanner.Target> targets) {
            Vec3d at = player.getEntityPos();
            targets.sort(
                Comparator.<StandPlanner.Target>comparingInt(target -> target.pos().getY()).thenComparingDouble(target -> target.pos().getSquaredDistance(at))
            );
            if (targets.size() > 600) {
                targets = new ArrayList<>(targets.subList(0, 600));
            }

            this.plannedKeys.clear();

            for (StandPlanner.Target target : targets) {
                this.plannedKeys.add(target.pos().asLong());
            }

            final World schematic = this.schematics.getSchematicWorld();
            boolean scaffoldOk = !this.latePhase || !obPlaceTnt.get();
            boolean pillars = obClimb.get() && scaffoldOk && Climber.leavesCount(player) >= 2 && this.tick >= this.noClimbUntil;
            boolean bridges = obClimb.get() && scaffoldOk && !this.sweepPlanning && Climber.leavesCount(player) >= 1;
            trace(
                "plan from "
                    + player.getBlockPos().toShortString()
                    + " targets="
                    + targets.size()
                    + " first="
                    + targets.get(0).pos().toShortString()
                    + " pillars="
                    + pillars
                    + " leaves="
                    + Climber.leavesCount(player)
            );
            this.planner = new StandPlanner(
                    level,
                    player,
                    targets,
                    pos -> this.badStand(pos) || this.scaffold.contains(pos.down().asLong()) && !supports(player, pos.down()) && !this.walkway(pos.down()),
                    pillars ? (pos, onLeaf) -> (onLeaf || Walker.floor(level, pos) == pos.getY()) && this.pillarFits(level, pos) : null,
                    bridges ? cell -> scaffoldFits(level, schematic, cell) && !this.scan.waiting.contains(cell.asLong()) : null,
                    this.placement::placeableFrom,
                    new StandPlanner.Support() {
                        public boolean possible(BlockPos pos, Vec3d eye) {
                            return schematic != null && OldBuilder.this.scaffoldFor(level, schematic.getBlockState(pos), pos, eye) != null;
                        }
                        public boolean behind(BlockState expected, BlockPos pos, Vec3d eye) {
                            return OldBuilder.this.scaffoldFor(level, expected, pos, eye) != null;
                        }
                    }
                )
                .falls(!this.fallsNext ? 0.0 : (player.getHealth() >= 18.0F ? 8.0 : (player.getHealth() >= 15.0F ? 5.0 : 0.0)));
            this.planWithFalls = this.fallsNext;
            this.fallsNext = false;
            this.placing = false;
            this.followPlanner();
        }

        private int flatRunAhead(BlockPos from) {
            int run = 0;

            for (int i = this.routeIndex; i < this.route.size(); i++) {
                StandPlanner.Step step = this.route.get(i);
                if (step.move() != StandPlanner.Move.WALK || step.pos().getY() != from.getY()) {
                    break;
                }

                run++;
            }

            return run;
        }

        private void followPlanner() {
            StandPlanner.Status status = this.planner.step(System.nanoTime() + 3000000L);
            if (status != StandPlanner.Status.RUNNING) {
                StandPlanner done = this.planner;
                this.planner = null;
                if (status == StandPlanner.Status.NONE && done.visited() <= 2 && this.mc.world != null && this.mc.player != null && tracing()) {
                    trace(
                        "boxed in: "
                            + Walker.explain(this.mc.world, this.mc.player.getBlockPos())
                            + " pos "
                            + this.mc.player.getEntityPos()
                            + " why "
                            + done.whyStuck()
                    );
                }

                if (status == StandPlanner.Status.NONE && done.visited() > 2 && tracing()) {
                    trace("plan NONE extent " + done.extent());
                }

                trace(
                    "plan "
                        + status
                        + " visited="
                        + done.visited()
                        + (status == StandPlanner.Status.FOUND ? " target=" + done.target().pos().toShortString() + " route=" + done.route() : "")
                );
                if (status == StandPlanner.Status.APPROACH && !done.route().isEmpty()) {
                    trace("approach " + done.route());
                    if (this.lavaPlanning) {
                        this.lavaFirstUntil = 0L;
                    }

                    this.lavaPlanning = false;
                    this.sweepPlanning = false;
                    this.route = done.route();
                    this.routeIndex = 0;
                    this.routeStart = this.mc.player == null ? null : this.mc.player.getBlockPos();
                    this.routeTarget = null;
                    this.routeUse = null;
                    this.routeStand = this.route.get(this.route.size() - 1).pos();
                } else {
                    if (this.lavaPlanning && status == StandPlanner.Status.FOUND) {
                        this.lavaFirstUntil = 0L;
                    }

                    boolean wasLava = this.lavaPlanning;
                    this.lavaPlanning = false;
                    if (wasLava && status == StandPlanner.Status.NONE) {
                        this.noPlanUntil = this.tick;
                    } else if (status == StandPlanner.Status.NONE
                        && !this.planWithFalls
                        && !this.sweepPlanning
                        && this.mc.player != null
                        && this.mc.player.getHealth() >= 15.0F) {
                        this.fallsNext = true;
                        this.noPlanUntil = this.tick;
                    } else {
                        if (this.sweepPlanning && status == StandPlanner.Status.NONE) {
                            this.sweepDue = false;
                        }

                        if (!this.sweepPlanning && status == StandPlanner.Status.NONE) {
                            this.deferUnplanned();
                        }

                        this.sweepPlanning = false;
                        if (status == StandPlanner.Status.FOUND && !done.route().isEmpty()) {
                            this.route = done.route();
                            this.routeIndex = 0;
                            this.routeStart = this.mc.player == null ? null : this.mc.player.getBlockPos();
                            this.routeTarget = done.target().pos();
                            this.routeUse = done.target().use();
                            this.routeStand = this.route.get(this.route.size() - 1).pos();
                        } else {
                            this.noPlanUntil = this.tick + 40L;
                            if (status == StandPlanner.Status.NONE
                                && this.mc.player != null
                                && this.mc.world != null
                                && done.lowestTargetY() - this.mc.player.getBlockPos().getY() > 4
                                && Climber.leavesCount(this.mc.player) >= 2
                                && this.tick >= this.noClimbUntil) {
                                BlockPos column = Climber.column(this.mc);
                                if (column != null && this.pillarFits(this.mc.world, column)) {
                                    trace("far below the work, climbing at " + column.toShortString());
                                    this.climbTo = done.lowestTargetY() - 4;
                                    this.stopMoving();
                                    this.climber = new Climber(column, this.scaffold);
                                    return;
                                }
                            }

                            if (status != StandPlanner.Status.NONE
                                || done.visited() > 3
                                || this.mc.player == null
                                || this.mc.world == null
                                || Climber.leavesCount(this.mc.player) < 2
                                || !this.escapeClimb(this.mc.world) && !this.digOut(this.mc.world, this.mc.player)) {
                                ClientPlayerEntity player = this.mc.player;
                                BlockPos leaf = player != null && done.visited() <= 3 ? this.supportingLeaf(player) : null;
                                if (leaf != null && this.dropBelow(leaf) <= 4) {
                                    trace("stranded on the leaf at " + leaf.toShortString() + ", mining it to get down");
                                    this.stopMoving();
                                    this.breaker = new Breaker(leaf, true);
                                }
                            }
                        }
                    }
                }
            }
        }

        private void deferUnplanned() {
            int counted = 0;

            for (long key : this.plannedKeys) {
                if (counted++ >= 4) {
                    break;
                }

                if (this.walkFails.merge(key, 1, Integer::sum) >= 2 && this.deferred.add(key)) {
                    trace("no plan reaches " + BlockPos.fromLong(key).toShortString() + ", leaving it for later");
                }
            }
        }

        private void walkTo(ClientPlayerEntity player, BlockPos stand) {
            this.placing = false;
            this.walkStand = stand;
            this.walkFrom = player.getEntityPos();
            this.walker.go(player, stand, this.tick);
        }

        private boolean walkToFix(ClientWorld level, ClientPlayerEntity player) {
            List<BlockPos> targets = new ArrayList<>();
            if (obCrafterSlots.get()) {
                targets.addAll(this.scan.crafters);
            }

            if (obClickStates.get()) {
                for (BuildScan.Cell cell : this.scan.adjust) {
                    if (!this.clickFailed.contains(cell.pos().asLong())) {
                        targets.add(cell.pos());
                    }
                }
            }

            targets.sort(Comparator.comparingDouble(posx -> posx.getSquaredDistance(player.getEntityPos())));
            if (!this.walking) {
                return this.planToClick(level, player, targets, posx -> {
                    if (this.scan.crafters.contains(posx)) {
                        this.craftersDone.add(posx.asLong());
                    } else {
                        this.clickFailed.add(posx.asLong());
                    }
                });
            } else {
                BlockPos at = player.getBlockPos();

                for (BlockPos pos : targets) {
                    BlockPos stand = Walker.standFor(level, player, pos, Blocks.AIR.getDefaultState(), this::badStand);
                    if (stand != null && !stand.equals(at) && this.walkFails.merge(pos.asLong(), 1, Integer::sum) <= 2) {
                        this.walkTarget = null;
                        this.walkTo(player, stand);
                        return true;
                    }

                    if (this.scan.crafters.contains(pos)) {
                        this.craftersDone.add(pos.asLong());
                    } else {
                        this.clickFailed.add(pos.asLong());
                    }
                }

                return false;
            }
        }

        private boolean planToClick(ClientWorld level, ClientPlayerEntity player, List<BlockPos> targets, Consumer<BlockPos> giveUp) {
            List<StandPlanner.Target> wanted = new ArrayList<>();

            for (BlockPos pos : targets) {
                if (this.walkFails.getOrDefault(pos.asLong(), 0) >= 2) {
                    giveUp.accept(pos);
                } else {
                    wanted.add(new StandPlanner.Target(pos, level.getBlockState(pos), StandPlanner.Use.CLICK));
                }
            }

            if (wanted.isEmpty()) {
                return false;
            } else if (this.tick < this.noPlanUntil) {
                return true;
            } else {
                this.walkFails.merge(wanted.get(0).pos().asLong(), 1, Integer::sum);
                this.startPlanner(level, player, wanted);
                return true;
            }
        }

        private boolean flipLevers(ClientWorld level, ClientPlayerEntity player) {
            World schematic = this.schematics.getSchematicWorld();
            if (schematic == null) {
                return false;
            } else {
                List<BlockPos> far = new ArrayList<>();

                for (BlockPos pos : this.scan.levers) {
                    if (!this.clickFailed.contains(pos.asLong())) {
                        if (this.inReach(player, pos) && Aim.at(this.mc, pos) != null) {
                            if (!this.armed) {
                                this.feedback("levers", "Everything is in, flipping the levers on last", 1);
                            }

                            this.armed = true;
                            this.leversFlipped++;
                            this.user = BlockUser.lever(pos, schematic.getBlockState(pos));
                            return true;
                        }

                        far.add(pos);
                    }
                }

                far.sort(Comparator.comparingDouble(posx -> posx.getSquaredDistance(player.getEntityPos())));
                return this.planToClick(level, player, far, posx -> this.clickFailed.add(posx.asLong()));
            }
        }

        private boolean relaxStuck(ClientWorld level, ClientPlayerEntity player) {
            World schematic = this.schematics.getSchematicWorld();
            if (schematic == null) {
                return false;
            } else {
                int changed = 0;

                for (BuildScan.Cell cell : this.scan.missing) {
                    if (changed >= 32) {
                        break;
                    }

                    BlockPos pos = cell.pos();
                    if (this.deferred.contains(pos.asLong()) && BuildOrder.lookOnly(cell.expected())) {
                        BlockState best = null;
                        int bestSpots = 0;

                        for (BlockState variant : BuildOrder.turnedVariants(cell.expected())) {
                            int spots = this.placeSpots(level, player, pos, variant);
                            if (spots > bestSpots) {
                                bestSpots = spots;
                                best = variant;
                            }
                        }

                        if (best != null) {
                            trace("relaxing " + pos.toShortString() + " " + cell.expected() + " -> " + best + " (" + bestSpots + " spots)");
                            schematic.setBlockState(pos, best, 18);
                            this.relaxed.add(pos);
                            this.deferred.remove(pos.asLong());
                            this.tries.remove(pos.asLong());
                            this.walkFails.remove(pos.asLong());
                            this.stubborn.remove(pos.asLong());
                            changed++;
                        }
                    }
                }

                if (changed == 0) {
                    return false;
                } else {
                    this.feedback(
                        "relax", changed + (changed == 1 ? " block" : " blocks") + " could not go in the schematic's way round, placing them another way", 1
                    );
                    this.rescanSoon();
                    return true;
                }
            }
        }

        private boolean releaseProps() {
            World schematic = this.schematics.getSchematicWorld();
            if (schematic == null) {
                return false;
            } else {
                boolean released = false;
                Iterator<Entry<Long, Long>> it = this.supportFor.entrySet().iterator();

                while (it.hasNext()) {
                    long held = it.next().getValue();
                    if (this.deferred.contains(held) && this.missingKeys.contains(held) && BuildOrder.lookOnly(schematic.getBlockState(BlockPos.fromLong(held)))) {
                        it.remove();
                        released = true;
                    }
                }

                if (released) {
                    this.rescanSoon();
                }

                return released;
            }
        }

        private int placeSpots(ClientWorld level, ClientPlayerEntity player, BlockPos pos, BlockState state) {
            double reach = player.getBlockInteractionRange() - 0.65;
            int spots = 0;

            for (int dy = -2; dy <= 2; dy++) {
                for (int dx = -4; dx <= 4; dx++) {
                    for (int dz = -4; dz <= 4; dz++) {
                        BlockPos feet = pos.add(dx, dy, dz);
                        if (!feet.equals(pos) && !feet.up().equals(pos) && Walker.standable(level, feet)) {
                            Vec3d eye = new Vec3d(feet.getX() + 0.5, Walker.floor(level, feet) + player.getStandingEyeHeight(), feet.getZ() + 0.5);
                            if (!(eye.distanceTo(pos.toCenterPos()) > reach) && this.placement.placeableFrom(state, pos, eye)) {
                                spots++;
                            }
                        }
                    }
                }
            }

            return spots;
        }

        private BuildScan.Cell nearestOpen(ClientPlayerEntity player, int top) {
            BuildScan.Cell best = null;
            double bestDist = Double.MAX_VALUE;

            for (BuildScan.Cell cell : this.scan.missing) {
                if (cell.pos().getY() <= top && !this.deferred.contains(cell.pos().asLong()) && !this.scan.waiting.contains(cell.pos().asLong())) {
                    double dist = cell.pos().getSquaredDistance(player.getEntityPos());
                    if (dist < bestDist) {
                        bestDist = dist;
                        best = cell;
                    }
                }
            }

            return best;
        }

        private void endOfBuild(ClientWorld level, ClientPlayerEntity player) {
            this.placing = false;
            if (this.armed) {
                this.finishBuild(level, player);
            } else if (this.scan.wholeSchematic) {
                BlockPos support = this.supportingLeaf(player);
                if (support != null && this.walking) {
                    BlockPos aside = Walker.stepAside(level, player, pos -> this.scaffold.contains(pos.down().asLong()));
                    if (aside != null) {
                        this.walkTarget = null;
                        this.walkTo(player, aside);
                        return;
                    }
                } else if (support != null) {
                    for (BlockPos step : Walker.steps(level, player.getBlockPos())) {
                        if (!this.scaffold.contains(step.down().asLong()) && !this.badStand(step)) {
                            this.badStands.put(step.asLong(), this.tick + 200L);
                            this.stopMoving();
                            this.hop = new Hop(step);
                            return;
                        }
                    }
                }

                if (!this.walkToFix(level, player)) {
                    if (!this.retriedDeferred && !this.deferred.isEmpty()) {
                        this.retriedDeferred = true;
                        this.deferred.clear();
                        this.walkFails.clear();
                        this.clickFailed.clear();
                        this.tries.clear();
                        this.rescanSoon();
                    } else {
                        if (obRelaxFacing.get() && !this.relaxTried && !this.deferred.isEmpty()) {
                            if (this.releaseProps() || this.tick < this.noPlanUntil || this.planner != null || this.sweepScaffold(level, player)) {
                                return;
                            }

                            this.relaxTried = true;
                            if (this.relaxStuck(level, player)) {
                                return;
                            }
                        }

                        if (!obPlaceWater.get() || this.waterGivenUp || !this.liquids(level, player, false)) {
                            if (!this.latePhase && this.scan.late > 0) {
                                if (!this.leftoversAdopted) {
                                    this.leftoversAdopted = true;
                                    int adopted = this.adoptLeftoverScaffold(level);
                                    if (adopted > 0) {
                                        this.feedback("leftover", adopted + " stray glass or leaf blocks are in empty cells of the build, mining them first", 1);
                                    }
                                }

                                if (this.tick >= this.noPlanUntil && this.planner == null) {
                                    if (!this.sweepScaffold(level, player)) {
                                        if (!this.scaffold.isEmpty()) {
                                            List<String> where = new ArrayList<>();

                                            for (long key : this.scaffold) {
                                                if (where.size() < 5) {
                                                    where.add(BlockPos.fromLong(key).toShortString());
                                                }
                                            }

                                            this.say(
                                                ModuleChat.body()
                                                    .warn(this.scaffold.size() + " scaffold blocks could not be mined")
                                                    .text(
                                                        " ("
                                                            + String.join("; ", where)
                                                            + (this.scaffold.size() > 5 ? "; ..." : "")
                                                            + "). The redstone power and TNT are not placed: mine these, then turn the builder on again."
                                                    )
                                            );
                                            SchematicBuilder.this.toggle();
                                        } else {
                                            this.latePhase = true;
                                            this.feedback(
                                                "late",
                                                "Every other block is in and no scaffold is left, now the "
                                                    + this.scan.late
                                                    + (
                                                        obMachineLast.get()
                                                            ? " pistons, observers and redstone power sources, in that order"
                                                            : " redstone power sources"
                                                    )
                                                    + (obPlaceTnt.get() ? " and TNT (TNT last)" : ""),
                                                1
                                            );
                                            this.rescanSoon();
                                        }
                                    }
                                }
                            } else if (!obPlaceWater.get() || this.lavaGivenUp || !this.liquids(level, player, true)) {
                                if (!this.sweepScaffold(level, player)) {
                                    if (!this.verified) {
                                        this.verified = true;
                                        this.feedback("verify", "Scaffold is out, checking the whole build once more", 1);
                                        this.rescanSoon();
                                    } else {
                                        this.finishBuild(level, player);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        private void finishBuild(ClientWorld level, ClientPlayerEntity player) {
            if (!obFlipLevers.get() || !this.flipLevers(level, player)) {
                if (!this.startSelling(player, true)) {
                    int held = (int)this.scan.missing.stream().filter(cell -> this.scan.waiting.contains(cell.pos().asLong())).count();
                    int left = this.scan.missing.size() - held;
                    int dry = this.liquidsLeft(false);
                    int lava = this.liquidsLeft(true);
                    ModuleChat.Body body = ModuleChat.body().good("Build finished").text(left == 0 ? "." : ", " + left + " blocks could not be reached.");
                    if (this.spent > 0L) {
                        body.text(" Spent $").value(AhPurchase.money(this.spent)).text(".");
                    }

                    if (this.scan.wrong > 0) {
                        body.text(" ").warn(this.scan.wrong + " blocks differ from the schematic").text(" and were left alone.");
                    }

                    if (dry > 0) {
                        body.text(" " + dry + " water cells are still dry.");
                    }

                    if (lava > 0) {
                        body.text(" " + lava + " lava cells are still empty.");
                    }

                    if (!this.scan.poweredTnt.isEmpty()) {
                        body.text(" ").warn(this.scan.poweredTnt.size() + " TNT left out").text(", power reaches those spots.");
                    }

                    if (!this.scan.tntForPlayer.isEmpty()) {
                        body.text(" ").warn(this.scan.tntForPlayer.size() + " TNT left for you").text(" (" + someOf(this.scan.tntForPlayer) + ")");
                        if (!this.scan.afterTntForPlayer.isEmpty()) {
                            body.text(
                                ", then " + this.scan.afterTntForPlayer.size() + " blocks in front of their pistons (" + someOf(this.scan.afterTntForPlayer) + ")"
                            );
                        }

                        body.text(". Place them when you are ready for the machine to run (Litematica shows them as missing).");
                    }

                    if (held > this.scan.poweredTnt.size()) {
                        body.text(" " + (held - this.scan.poweredTnt.size()) + " blocks were held back (sand over a gap, an observer before its block).");
                    }

                    if (this.scan.leversOff > 0 && !obFlipLevers.get()) {
                        body.text(
                            " "
                                + this.scan.leversOff
                                + (this.scan.leversOff == 1 ? " lever is" : " levers are")
                                + " on in the schematic and left off, flip them when you are ready."
                        );
                    }

                    if (this.scan.leversOff > 0 && obFlipLevers.get()) {
                        body.text(" ")
                            .warn(this.scan.leversOff + (this.scan.leversOff == 1 ? " lever" : " levers") + " could not be flipped on")
                            .text(" (" + someOf(this.scan.levers) + ").");
                    }

                    if (this.leversFlipped > 0) {
                        body.text(" " + this.leversFlipped + (this.leversFlipped == 1 ? " lever was" : " levers were") + " flipped on last.");
                    }

                    if (!this.relaxed.isEmpty()) {
                        body.text(" ")
                            .warn(this.relaxed.size() + (this.relaxed.size() == 1 ? " block" : " blocks") + " went in facing another way")
                            .text(", no spot could place them the schematic's way (" + someOf(this.relaxed) + ").");
                    }

                    if (this.scan.railsOff > 0) {
                        body.text(
                            " "
                                + this.scan.railsOff
                                + (this.scan.railsOff == 1 ? " rail has" : " rails have")
                                + " another shape than the schematic, vanilla picks it from the rails around."
                        );
                    }

                    if (this.scan.noItem > 0) {
                        body.text(" " + this.scan.noItem + " cells need blocks without an item.");
                    }

                    if (!this.scaffold.isEmpty()) {
                        body.text(" " + this.scaffold.size() + " scaffold leaves are still there.");
                    }

                    this.say(body);
                    SchematicBuilder.this.toggle();
                }
            }
        }

        private static String someOf(List<BlockPos> cells) {
            List<String> shown = new ArrayList<>();

            for (BlockPos pos : cells) {
                if (shown.size() == 4) {
                    break;
                }

                shown.add(pos.toShortString());
            }

            return String.join("; ", shown) + (cells.size() > 4 ? "; ..." : "");
        }

        private boolean waterNow(ClientPlayerEntity player) {
            if (!Hands.has(player, stack -> stack.isOf(Items.WATER_BUCKET))) {
                return false;
            } else {
                for (BuildScan.Liquid target : this.scan.liquids) {
                    if (target.kind() != CellFiller.Kind.LAVA_SOURCE
                        && this.dueNow(target)
                        && this.waterPending(target.pos())
                        && CellFiller.reachable(this.mc, target.pos(), target.kind())) {
                        this.stopMoving();
                        this.filler = new CellFiller(target.pos(), target.kind());
                        return true;
                    }
                }

                return false;
            }
        }

        private boolean dueNow(BuildScan.Liquid liquid) {
            return liquid.kind() == CellFiller.Kind.WATERLOG || this.scan.layer == Integer.MAX_VALUE || liquid.pos().getY() < this.scan.layer;
        }

        private boolean waterPending(BlockPos pos) {
            return obPlaceWater.get() && !this.waterGivenUp && this.waterFails.getOrDefault(pos.asLong(), 0) < 2;
        }

        private boolean liquidPending(BlockPos pos) {
            World schematic = this.schematics.getSchematicWorld();
            return schematic != null && schematic.getBlockState(pos).getFluidState().isIn(FluidTags.LAVA)
                ? obPlaceWater.get() && !this.lavaGivenUp && this.waterFails.getOrDefault(pos.asLong(), 0) < 2
                : this.waterPending(pos);
        }

        private boolean cappedLavaNow(ClientWorld level, ClientPlayerEntity player) {
            if (!this.lavaGivenUp && Hands.has(player, stack -> stack.isOf(Items.LAVA_BUCKET))) {
                World schematic = this.schematics.getSchematicWorld();
                if (schematic == null) {
                    return false;
                } else {
                    for (BuildScan.Liquid target : this.scan.liquids) {
                        BlockPos pos = target.pos();
                        if (target.capped() && (this.scan.layer == Integer.MAX_VALUE || pos.getY() < this.scan.layer) && this.liquidPending(pos)) {
                            FluidState below = schematic.getBlockState(pos.down()).getFluidState();
                            if ((
                                    !below.isStill()
                                        || !below.isIn(FluidTags.LAVA)
                                        || level.getFluidState(pos.down()).isStill() && level.getFluidState(pos.down()).isIn(FluidTags.LAVA)
                                )
                                && walledIn(level, schematic, pos)
                                && CellFiller.reachable(this.mc, pos, target.kind())) {
                                trace("capped lava " + pos.toShortString());
                                this.stopMoving();
                                this.filler = new CellFiller(pos, target.kind());
                                return true;
                            }
                        }
                    }

                    return false;
                }
            } else {
                return false;
            }
        }

        private int cappedLavaWanted(int top) {
            int wanted = 0;

            for (BuildScan.Liquid liquid : this.scan.liquids) {
                if (liquid.capped() && liquid.pos().getY() < top && this.liquidPending(liquid.pos())) {
                    wanted++;
                }
            }

            return wanted;
        }

        private int waterWanted(int top) {
            int wanted = 0;

            for (BuildScan.Liquid liquid : this.scan.liquids) {
                if (liquid.kind() != CellFiller.Kind.LAVA_SOURCE && liquid.pos().getY() <= top && this.waterPending(liquid.pos())) {
                    wanted++;
                }
            }

            return wanted;
        }

        private boolean refillWater(ClientWorld level, ClientPlayerEntity player, int wanted) {
            if (wanted > count(player, Items.WATER_BUCKET) && count(player, Items.BUCKET) > 0 && this.tick >= this.nextRefillTick) {
                BlockPos center = BlockPos.ofFloored(player.getEyePos());

                for (BlockPos pos : BlockPos.iterate(center.add(-5, -5, -5), center.add(5, 5, 5))) {
                    Long poured = this.pouredAt.get(pos.asLong());
                    if ((poured == null || this.tick - poured >= 1200L) && CellFiller.endless(level, pos) && Aim.water(this.mc, pos) != null) {
                        this.stopMoving();
                        this.filler = new CellFiller(pos.toImmutable(), CellFiller.Kind.REFILL);
                        return true;
                    }
                }

                this.nextRefillTick = this.tick + 40L;
                return false;
            } else {
                return false;
            }
        }

        private int liquidsLeft(boolean lava) {
            return !obPlaceWater.get() ? 0 : (int)this.scan.liquids.stream().filter(liquid -> liquid.kind() == CellFiller.Kind.LAVA_SOURCE == lava).count();
        }

        private boolean liquids(ClientWorld level, ClientPlayerEntity player, boolean lava) {
            World schematic = this.schematics.getSchematicWorld();
            List<BuildScan.Liquid> targets = new ArrayList<>();
            int open = 0;

            for (BuildScan.Liquid target : this.scan.liquids) {
                if (target.kind() == CellFiller.Kind.LAVA_SOURCE == lava && this.waterFails.getOrDefault(target.pos().asLong(), 0) < 2) {
                    if (lava && !walledIn(level, schematic, target.pos())) {
                        open++;
                    } else {
                        targets.add(target);
                    }
                }
            }

            if (open > 0) {
                this.feedback("lava-open", open + " lava cells are not walled in, leaving them empty", 400);
            }

            if (targets.isEmpty()) {
                return false;
            } else {
                targets.sort(
                    Comparator.<BuildScan.Liquid>comparingInt(targetx -> targetx.pos().getY())
                        .thenComparingDouble(targetx -> targetx.pos().getSquaredDistance(player.getEntityPos()))
                );
                Item bucket = lava ? Items.LAVA_BUCKET : Items.WATER_BUCKET;
                String what = lava ? "lava" : "water";
                if (!Hands.has(player, stack -> stack.isOf(bucket))) {
                    if (!lava && this.refillWater(level, player, targets.size())) {
                        return true;
                    } else if (!obBuyFromAh.get()) {
                        this.feedback("no-" + what, "Need " + what + " buckets for " + targets.size() + " " + what + " cells", 200);
                        this.giveUpLiquid(lava);
                        return false;
                    } else {
                        int free = freeSlots(player);
                        if (free <= 0) {
                            if (this.startSelling(player, false)) {
                                return true;
                            } else {
                                this.feedback(what + "-room", "No free inventory slot for " + what + " buckets", 200);
                                this.giveUpLiquid(lava);
                                return false;
                            }
                        } else {
                            this.feedback(what + "-buy", "Buying " + what + " buckets for " + targets.size() + " " + what + " cells", 1);
                            return this.startPurchase(bucket, Math.min(targets.size(), Math.min(free, 8)));
                        }
                    }
                } else {
                    for (BuildScan.Liquid targetx : targets) {
                        if (CellFiller.reachable(this.mc, targetx.pos(), targetx.kind())) {
                            this.stopMoving();
                            this.filler = new CellFiller(targetx.pos(), targetx.kind());
                            return true;
                        }
                    }

                    if (this.walking) {
                        BlockPos at = player.getBlockPos();

                        for (BuildScan.Liquid targetxx : targets) {
                            BlockPos stand = Walker.standFor(level, player, targetxx.pos(), Blocks.AIR.getDefaultState(), this::badStand, 2.8);
                            if (stand != null && !stand.equals(at)) {
                                this.walkTarget = null;
                                this.walkTo(player, stand);
                                return true;
                            }

                            this.waterFails.merge(targetxx.pos().asLong(), 1, Integer::sum);
                        }

                        return false;
                    } else {
                        this.missedRouteTarget(player);
                        if (this.tick < this.noPlanUntil) {
                            this.giveUpLiquid(lava);
                            return false;
                        } else {
                            List<StandPlanner.Target> spots = new ArrayList<>();

                            for (BuildScan.Liquid targetxx : targets) {
                                spots.add(liquidTarget(level, targetxx));
                            }

                            this.startPlanner(level, player, spots);
                            return true;
                        }
                    }
                }
            }
        }

        private boolean sweepFinishedLayers(ClientWorld level, ClientPlayerEntity player) {
            if (this.scan.layer != Integer.MAX_VALUE && !this.walking) {
                if (this.sweptLayer == Integer.MAX_VALUE || this.scan.layer > this.sweptLayer) {
                    this.sweptLayer = this.scan.layer;
                    this.sweepDue = true;
                    this.sweepSince = this.tick;
                }

                if (this.sweepDue && this.tick - this.sweepSince > 1200L) {
                    this.sweepDue = false;
                }

                if (this.sweepDue && this.tick >= this.noPlanUntil) {
                    List<StandPlanner.Target> targets = new ArrayList<>();

                    for (long key : this.scaffold) {
                        BlockPos pos = BlockPos.fromLong(key);
                        if (pos.getY() < this.scan.layer - 1
                            && level.isChunkLoaded(pos)
                            && this.walkFails.getOrDefault(key, 0) < 2
                            && !this.keepScaffold(player, key)) {
                            targets.add(new StandPlanner.Target(pos, level.getBlockState(pos), StandPlanner.Use.BREAK));
                        }
                    }

                    if (targets.isEmpty()) {
                        this.sweepDue = false;
                        return false;
                    } else {
                        this.feedback("layer-sweep", "Mining " + targets.size() + " scaffold blocks under the finished layers", 200);
                        this.missedRouteTarget(player);
                        this.sweepPlanning = true;
                        this.startPlanner(level, player, targets);
                        return true;
                    }
                } else {
                    return false;
                }
            } else {
                return false;
            }
        }

        private int adoptLeftoverScaffold(ClientWorld level) {
            World schematic = this.schematics.getSchematicWorld();
            if (schematic == null) {
                return 0;
            } else {
                int added = 0;
                Mutable cursor = new Mutable();

                for (SchematicManager.ActiveBox box : this.schematics.activeBoxes()) {
                    for (int y = box.minY(); y <= box.maxY(); y++) {
                        for (int x = box.minX(); x <= box.maxX(); x++) {
                            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                                cursor.set(x, y, z);
                                if (level.isChunkLoaded(cursor)
                                    && schematic.getBlockState(cursor).isAir()
                                    && Scaffold.block(level.getBlockState(cursor))
                                    && this.scaffold.add(cursor.asLong())) {
                                    added++;
                                }
                            }
                        }
                    }
                }

                return added;
            }
        }

        private boolean sweepScaffold(ClientWorld level, ClientPlayerEntity player) {
            if (!this.walking && !this.scaffold.isEmpty()) {
                this.missedRouteTarget(player);
                if (this.tick < this.noPlanUntil) {
                    return false;
                } else {
                    List<StandPlanner.Target> targets = new ArrayList<>();

                    for (long key : this.scaffold) {
                        BlockPos pos = BlockPos.fromLong(key);
                        if (level.isChunkLoaded(pos) && this.walkFails.getOrDefault(key, 0) < 2 && !this.keepScaffold(player, key)) {
                            targets.add(new StandPlanner.Target(pos, level.getBlockState(pos), StandPlanner.Use.BREAK));
                        }
                    }

                    if (targets.isEmpty()) {
                        return false;
                    } else {
                        this.feedback("sweep", "Mining " + targets.size() + " scaffold leaves left behind", 200);
                        this.startPlanner(level, player, targets);
                        return true;
                    }
                }
            } else {
                return false;
            }
        }

        private void giveUpLiquid(boolean lava) {
            if (lava) {
                this.lavaGivenUp = true;
            } else {
                this.waterGivenUp = true;
            }
        }

        private static boolean walledIn(ClientWorld level, World schematic, BlockPos pos) {
            return walledIn(level, schematic, pos, new HashSet<>());
        }

        private static boolean walledIn(ClientWorld level, World schematic, BlockPos pos, Set<Long> seen) {
            if (seen.add(pos.asLong()) && seen.size() <= 64) {
                for (Direction direction : Direction.values()) {
                    if (direction != Direction.UP) {
                        BlockPos next = pos.offset(direction);
                        BlockState there = level.getBlockState(next);
                        if (there.isReplaceable()
                            && (!there.getFluidState().isIn(FluidTags.LAVA) || !there.getFluidState().isStill())
                            && (schematic == null || !schematic.getBlockState(next).getFluidState().isIn(FluidTags.LAVA) || !walledIn(level, schematic, next, seen))) {
                            return false;
                        }
                    }
                }

                return true;
            } else {
                return seen.size() <= 64;
            }
        }

        private void snapshotInventory(ClientPlayerEntity player) {
            this.startCounts.clear();
            PlayerInventory inventory = player.getInventory();

            for (int i = 0; i < 36; i++) {
                ItemStack stack = inventory.getStack(i);
                if (!stack.isEmpty()) {
                    this.startCounts.merge(stack.getItem(), stack.getCount(), Integer::sum);
                }
            }
        }

        private boolean startSelling(ClientPlayerEntity player, boolean finished) {
            if (obSellLeftovers.get() && this.sell == null && this.tick >= this.nextSellTick) {
                Map<Item, Integer> still = Map.of();
                if (!finished) {
                    World schematic = this.schematics.getSchematicWorld();
                    if (schematic == null || this.mc.world == null) {
                        return false;
                    }

                    still = BuildScan.remainingItems(this.mc.world, schematic, this.schematics.activeBoxes());
                }

                Map<Integer, Item> slots = this.leftoverSlots(player, still);
                if (slots.isEmpty()) {
                    this.nextSellTick = this.tick + 200L;
                    return false;
                } else {
                    this.stopMoving();
                    this.feedback("selling", "Selling leftovers with /sell", 1);
                    this.sell = DonutSell.start(SchematicBuilder.this, slots);
                    return true;
                }
            } else {
                return false;
            }
        }

        private Map<Integer, Item> leftoverSlots(ClientPlayerEntity player, Map<Item, Integer> still) {
            PlayerInventory inventory = player.getInventory();
            Map<Item, List<Integer>> where = new LinkedHashMap<>();
            Map<Item, Integer> have = new HashMap<>();

            for (int i = 0; i < 36; i++) {
                ItemStack stack = inventory.getStack(i);
                if (!stack.isEmpty() && !stack.isOf(Items.TOTEM_OF_UNDYING) && !stack.isOf(Items.WATER_BUCKET) && !stack.isOf(Items.LAVA_BUCKET)) {
                    where.computeIfAbsent(stack.getItem(), itemx -> new ArrayList<>()).add(i);
                    have.merge(stack.getItem(), stack.getCount(), Integer::sum);
                }
            }

            Map<Integer, Item> out = new HashMap<>();

            for (Entry<Item, List<Integer>> entry : where.entrySet()) {
                Item item = entry.getKey();
                ItemStack sample = new ItemStack(item);
                int made = this.bought.getOrDefault(item, 0) + (item == Items.BUCKET ? this.bucketsEmptied : 0) + (Scaffold.item(sample) ? this.leavesBought : 0);
                int extra = Math.min(made, have.get(item) - this.startCounts.getOrDefault(item, 0) - still.getOrDefault(item, 0));
                if (extra > 0) {
                    List<Integer> slots = new ArrayList<>(entry.getValue());
                    slots.sort(Comparator.comparingInt(slotx -> -inventory.getStack(slotx).getCount()));

                    for (int slot : slots) {
                        int size = inventory.getStack(slot).getCount();
                        if (size <= extra) {
                            out.put(slot, item);
                            extra -= size;
                        }
                    }
                }
            }

            return out;
        }

        private BlockPos cleanupLeaf(ClientPlayerEntity player) {
            return this.cleanupLeaf(player, Set.of());
        }

        private Set<Long> routeFloor() {
            Set<Long> floor = new HashSet<>();

            for (int i = Math.max(0, this.routeIndex - 1); i < this.route.size(); i++) {
                floor.add(this.route.get(i).pos().down().asLong());
            }

            return floor;
        }

        private BlockPos cleanupLeaf(ClientPlayerEntity player, Set<Long> keep) {
            double reach = player.getBlockInteractionRange();
            Iterator<Long> it = this.scaffold.iterator();

            while (it.hasNext()) {
                long key = it.next();
                BlockPos pos = BlockPos.fromLong(key);
                if (this.mc.world.isChunkLoaded(pos)) {
                    if (!Scaffold.block(this.mc.world.getBlockState(pos))) {
                        it.remove();
                        this.spentSupport.remove(key);
                        this.supportFor.remove(key);
                        this.buildScaffold.remove(key);
                    } else {
                        Long held = this.supportFor.get(key);
                        if (held != null) {
                            if (this.missingKeys.contains(held)) {
                                continue;
                            }

                            this.supportFor.remove(key);
                            this.spentSupport.add(key);
                        }

                        if (!this.stuckScaffold.contains(key)
                            && !supports(player, pos)
                            && !this.walkway(pos)
                            && !keep.contains(key)
                            && (this.buildScaffold.contains(key) || this.spentSupport.contains(key) || !this.neededNow(pos))
                            && !(pos.toCenterPos().distanceTo(player.getEyePos()) > reach)
                            && Aim.at(this.mc, pos) != null) {
                            return pos;
                        }
                    }
                }
            }

            return null;
        }

        private boolean keepScaffold(ClientPlayerEntity player, long key) {
            BlockPos pos = BlockPos.fromLong(key);
            Long held = this.supportFor.get(key);
            return held != null && this.missingKeys.contains(held) && !this.deferred.contains(held)
                ? true
                : this.stuckScaffold.contains(key)
                    || supports(player, pos)
                    || this.walkway(pos)
                    || !this.buildScaffold.contains(key) && !this.spentSupport.contains(key) && held == null && this.neededNow(pos);
        }

        private boolean walkway(BlockPos pos) {
            return this.scan != null && this.scan.layer != Integer.MAX_VALUE && pos.getY() == this.scan.layer - 1 && !this.buildScaffold.contains(pos.asLong());
        }

        private int dropBelow(BlockPos leaf) {
            for (int depth = 1; depth <= 8; depth++) {
                BlockPos cell = leaf.down(depth - 1);
                if (!Double.isNaN(Walker.floor(this.mc.world, cell))) {
                    return depth;
                }
            }

            return Integer.MAX_VALUE;
        }

        private BlockPos supportingLeaf(ClientPlayerEntity player) {
            for (long key : this.scaffold) {
                BlockPos pos = BlockPos.fromLong(key);
                if (supports(player, pos)) {
                    return pos;
                }
            }

            return null;
        }

        private static boolean supports(ClientPlayerEntity player, BlockPos pos) {
            Box body = player.getBoundingBox();
            Box cell = new Box(pos);
            return body.intersects(cell) || body.offset(0.0, -0.25, 0.0).intersects(cell);
        }

        private boolean inReach(ClientPlayerEntity player, BlockPos pos) {
            return pos.toCenterPos().distanceTo(player.getEyePos()) <= player.getBlockInteractionRange() - 0.3;
        }

        private static boolean enclosed(ClientWorld level, BlockPos pos) {
            for (Direction direction : Direction.values()) {
                BlockPos next = pos.offset(direction);
                if (level.getBlockState(next).isReplaceable()) {
                    return false;
                }
            }

            return true;
        }

        private void stopMoving() {
            this.walker.stop();
            this.walkTarget = null;
            this.placing = false;
        }

        private static boolean lacking(ClientPlayerEntity player, BlockState expected, Map<Item, Boolean> seen) {
            Item item = BlockStateUtil.requiredItem(expected);
            return item != null && item != Items.AIR ? seen.computeIfAbsent(item, it -> count(player, it) <= 0) : false;
        }

        private static int count(ClientPlayerEntity player, Item item) {
            int total = 0;
            PlayerInventory inventory = player.getInventory();

            for (int i = 0; i < 36; i++) {
                if (inventory.getStack(i).isOf(item)) {
                    total += inventory.getStack(i).getCount();
                }
            }

            if (player.getOffHandStack().isOf(item)) {
                total += player.getOffHandStack().getCount();
            }

            return total;
        }

        private static int room(ClientPlayerEntity player, ItemStack wanted) {
            int room = 0;
            PlayerInventory inventory = player.getInventory();

            for (int i = 0; i < 36; i++) {
                ItemStack held = inventory.getStack(i);
                if (held.isEmpty()) {
                    room += wanted.getMaxCount();
                } else if (held.isOf(wanted.getItem())) {
                    room += Math.max(0, held.getMaxCount() - held.getCount());
                }
            }

            return room;
        }

        private static int freeSlots(ClientPlayerEntity player) {
            int free = 0;
            PlayerInventory inventory = player.getInventory();

            for (int i = 0; i < 36; i++) {
                if (inventory.getStack(i).isEmpty()) {
                    free++;
                }
            }

            return free;
        }

        private void say(ModuleChat.Body body) {
            ModuleChat.send(SchematicBuilder.this, body);
        }

        private void feedback(String key, String message, int minimumIntervalTicks) {
            if (obChatFeedback.get()) {
                long last = this.lastFeedbackTick.getOrDefault(key, -4611686018427387904L);
                if (this.tick - last >= minimumIntervalTicks) {
                    this.lastFeedbackTick.put(key, this.tick);
                    ModuleChat.send(SchematicBuilder.this, message);
                }
            }
        }
    }

    /** The old client's easy place: places the blocks missing from active Litematica placements and waits for the server to confirm each one. */
    private final class EasyPlaceEngine {
        private static final int FOV_COLOR = -1275016961;
        private static final double FOV_LENGTH = 6.0;















        private final PlacementManager placementManager = new PlacementManager(MinecraftClient.getInstance(), this::feedback);
        private final Map<String, Long> lastFeedbackTick = new HashMap<>();
        private long moduleTick;


            void onEnable() {
            this.placementManager.start();
            if (epBaritoneWalk.get()) {
                ModuleChat.send(SchematicBuilder.this, BaritoneCompat.isAvailable() ? "Baritone detected, walking is on" : "Baritone not found, walking is off");
            }
        }

        void onPreTick() {
            this.placementManager.tickPre(this.config());
        }

        void onPostTick() {
            this.moduleTick++;
            this.placementManager.tick(this.config());
        }

            void onDisable() {
            this.placementManager.reset();
            this.lastFeedbackTick.clear();
            BaritoneCompat.cancel();
        }

        void renderFov(meteordevelopment.meteorclient.events.render.Render3DEvent event) {
            if (epFovFilter.get() && epDrawFov.get()) {
                ClientPlayerEntity player = MinecraftClient.getInstance().player;
                if (player != null) {
                    Vec3d eye = player.getCameraPosVec(event.tickDelta);
                    double yaw = Math.toRadians(player.getYaw(event.tickDelta));
                    double pitch = Math.toRadians(player.getPitch(event.tickDelta));
                    double tan = Math.tan(Math.toRadians(epFovDegrees.get().floatValue() * 0.5));
                    Vec3d look = new Vec3d(-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
                    Vec3d right = new Vec3d(Math.cos(yaw), 0.0, Math.sin(yaw)).multiply(tan);
                    Vec3d up = new Vec3d(-Math.sin(yaw) * Math.sin(pitch), Math.cos(pitch), Math.cos(yaw) * Math.sin(pitch)).multiply(tan);
                    Vec3d[] corners = new Vec3d[]{
                        look.add(right).add(up), look.subtract(right).add(up), look.subtract(right).subtract(up), look.add(right).subtract(up)
                    };
                    FoglessLines lines = FoglessLines.forFrame(event.tickDelta);

                    for (int i = 0; i < corners.length; i++) {
                        Vec3d edge = eye.add(corners[i].multiply(6.0));
                        Vec3d next = eye.add(corners[(i + 1) % corners.length].multiply(6.0));
                        lines.line(eye, edge, -1275016961, 1.5F);
                        lines.line(edge, next, -1275016961, 1.5F);
                    }
                }
            }
        }

        private PlacementConfig config() {
            return new PlacementConfig(
                epAllBlocks.get(),
                epRotationSpoof.get(),
                epMaxYawChange.get().floatValue(),
                epInventorySource.get(),
                epSchematicOnly.get(),
                epTickDelay.get().intValue(),
                epSchematicAura.get(),
                epAuraRange.get().floatValue(),
                epHopperForceFacing.get(),
                epBaritoneWalk.get(),
                epDebug.get(),
                epFovFilter.get(),
                epFovDegrees.get().floatValue()
            );
        }

        private void feedback(String key, String message, int minimumIntervalTicks) {
            if (epChatFeedback.get()) {
                long last = this.lastFeedbackTick.getOrDefault(key, -4611686018427387904L);
                if (this.moduleTick - last >= minimumIntervalTicks) {
                    this.lastFeedbackTick.put(key, this.moduleTick);
                    ModuleChat.send(SchematicBuilder.this, message);
                }
            }
        }
    }
}
