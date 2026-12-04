package shama.addon.modules;

import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.pathing.BaritoneUtils;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import shama.addon.util.BaritoneBridge;
import shama.addon.util.Chat;
import shama.addon.util.Highways;

import java.util.ArrayList;
import java.util.List;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Object2IntMap.Entry;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.AutoReconnect;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.FireworksComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult.Type;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext.FluidHandling;
import net.minecraft.world.RaycastContext.ShapeType;
import net.minecraft.world.RaycastContext;
import shama.addon.ShamaAddon;
import shama.addon.donut.Sniper.AhPurchase;
import shama.addon.util.Autopilot.Eater;
import shama.addon.util.Autopilot.ElytraFlight;
import shama.addon.util.Autopilot.Hands;
import shama.addon.util.Bridge.ModuleChat;
import shama.addon.pvp.PvpKit.Aim;

/**
 * Travel — Baritone takes you to a position.
 *
 * Overland it simply walks there. A long overworld trip can instead go through the Nether, where
 * every block covers eight: it heads for the nearest nether portal, crosses at an eighth of the
 * distance, and comes back out through a portal near the destination. In the Nether it can ride the
 * highways — the dug-out roads running from 0, 0 along the axes and diagonals — getting on at the
 * spot nearest you, changing highways at 0, 0 when that is shorter, and stepping off nearest where
 * you are going. With highway mining it digs the highway tunnel out as it goes instead of only
 * clearing a path for itself.
 *
 * Baritone does all of the walking, mining and pillaring. Baritone is optional: without it this
 * module tells you so and switches itself off.
 *
 * With the elytra autopilot on it flies there instead: rockets up to cruising height, glides toward the
 * target, finds a safe spot and lands, repairing the elytra with XP, eating, and buying rockets and XP
 * bottles from /ah on the way.
 */
public class Travel extends Module {
    public enum Coords { Overworld, Nether }
    public enum Route { Auto, Overland, ThroughNether }

    private enum Phase { PLAN, TO_PORTAL, ENTERING, LEGS, TO_EXIT, WAIT_EXIT, DONE }

    private final SettingGroup sgTarget = settings.getDefaultGroup();
    private final SettingGroup sgRoute = settings.createGroup("Route");
    private final SettingGroup sgHighway = settings.createGroup("Highways");
    private final SettingGroup sgMining = settings.createGroup("Mining");
    private final SettingGroup sgBehaviour = settings.createGroup("Behaviour");

    // ---------------------------------------------------------------- target

    public final Setting<Integer> targetX = sgTarget.add(new IntSetting.Builder()
        .name("x").description("Where you are going: X. Set it here or with .travel <x> <z>.")
        .defaultValue(0).range(-30_000_000, 30_000_000).noSlider().build());
    public final Setting<Integer> targetZ = sgTarget.add(new IntSetting.Builder()
        .name("z").description("Where you are going: Z.")
        .defaultValue(0).range(-30_000_000, 30_000_000).noSlider().build());
    public final Setting<Boolean> useY = sgTarget.add(new BoolSetting.Builder()
        .name("use-y").description("Arrive at an exact height as well. Off, any height in that column counts as arrived.")
        .defaultValue(false).build());
    public final Setting<Integer> targetY = sgTarget.add(new IntSetting.Builder()
        .name("y").description("Where you are going: Y, when use-y is on.")
        .defaultValue(64).range(-64, 320).sliderRange(-64, 320).visible(useY::get).build());
    public final Setting<Coords> coordsIn = sgTarget.add(new EnumSetting.Builder<Coords>()
        .name("coords-in").description("Which dimension the position is written in. Overworld coordinates are reached through the Nether at an eighth of their size; Nether coordinates are where the trip ends.")
        .defaultValue(Coords.Overworld).build());

    // ---------------------------------------------------------------- route

    private final Setting<Route> route = sgRoute.add(new EnumSetting.Builder<Route>()
        .name("route").description("How an overworld trip gets there. Overland walks the whole way. Through-nether goes in at the nearest portal and out at one near the destination. Auto goes through the Nether when the trip is longer than nether-above. Starting in the Nether, the trip always stays in it until the end.")
        .defaultValue(Route.Auto).build());
    private final Setting<Integer> netherAbove = sgRoute.add(new IntSetting.Builder()
        .name("nether-above").description("With route on Auto, overworld trips longer than this many blocks go through the Nether.")
        .defaultValue(1000).min(0).sliderRange(100, 10000).visible(() -> route.get() == Route.Auto).build());
    private final Setting<Integer> portalSearch = sgRoute.add(new IntSetting.Builder()
        .name("portal-search").description("How far around you to look for a nether portal to go in by, in blocks. If none is loaded that close, Baritone heads for the nearest one it remembers seeing.")
        .defaultValue(256).min(16).sliderRange(32, 512).build());
    private final Setting<Integer> exitRadius = sgRoute.add(new IntSetting.Builder()
        .name("exit-radius").description("How far from the Nether end of the trip a portal may be and still be used to come out. With none that close it stops and tells you where you are, so you can build one; walk into it and the trip carries on.")
        .defaultValue(96).min(8).sliderRange(16, 256).build());

    // ---------------------------------------------------------------- highways

    private final Setting<Boolean> useHighways = sgHighway.add(new BoolSetting.Builder()
        .name("use-highways").description("In the Nether, travel along the highways rather than in a straight line: on at the spot nearest you, along, and off nearest the destination — changing highways at 0, 0 when that is shorter.")
        .defaultValue(true).build());
    private final Setting<Boolean> diagonals = sgHighway.add(new BoolSetting.Builder()
        .name("diagonals").description("Use the four diagonal highways as well as the four on the axes.")
        .defaultValue(true).visible(useHighways::get).build());
    private final Setting<Integer> highwayY = sgHighway.add(new IntSetting.Builder()
        .name("highway-y").description("The height you walk at on the highways: your feet, not the floor. 120 is the usual height for dug Nether highways; check what your server uses.")
        .defaultValue(120).range(1, 127).sliderRange(100, 127).visible(useHighways::get).build());
    private final Setting<Integer> highwayMin = sgHighway.add(new IntSetting.Builder()
        .name("highway-min").description("Nether trips shorter than this many blocks go straight there; getting on and off a highway is not worth it for a short hop.")
        .defaultValue(500).min(0).sliderRange(0, 3000).visible(useHighways::get).build());
    private final Setting<Double> offWeight = sgHighway.add(new DoubleSetting.Builder()
        .name("highway-preference").description("How much a block walked off the highways counts against one walked on them. At 1 the shortest way wins even if it barely uses a highway. At 2 a block of open Nether is worth two of highway, which keeps you on the highways unless they really are the long way round.")
        .defaultValue(2.0).min(1.0).max(5.0).sliderRange(1.0, 4.0).decimalPlaces(1).visible(useHighways::get).build());
    private final Setting<Integer> gap = sgHighway.add(new IntSetting.Builder()
        .name("waypoint-gap").description("How far apart the points Baritone is sent to along a highway are. Closer keeps it on the highway; further lets it plan longer stretches at once.")
        .defaultValue(64).min(8).sliderRange(16, 256).visible(useHighways::get).build());

    // ---------------------------------------------------------------- mining

    private final Setting<Boolean> mineThrough = sgMining.add(new BoolSetting.Builder()
        .name("mine-through").description("Let Baritone break blocks in its way. Off, it only walks where it can already walk.")
        .defaultValue(true).build());
    private final Setting<Boolean> allowPlace = sgMining.add(new BoolSetting.Builder()
        .name("pillar-and-bridge").description("Let Baritone place throwaway blocks from your inventory to climb up or cross gaps. Getting up to highway height in the Nether usually needs it.")
        .defaultValue(true).build());
    private final Setting<Boolean> highwayMine = sgMining.add(new BoolSetting.Builder()
        .name("highway-mine").description("Dig the highway tunnel out as you go: every stretch is mined to the full width and height below before you walk it, rather than Baritone opening only a one-by-two path for itself. Slower, and it uses up your pickaxe; it leaves a proper highway behind you.")
        .defaultValue(false).visible(useHighways::get).build());
    private final Setting<Integer> tunnelWidth = sgMining.add(new IntSetting.Builder()
        .name("tunnel-width").description("How wide the dug highway is, centred on the highway's line. Diagonal tunnels are always at least two wide, or you could not walk them.")
        .defaultValue(3).range(1, 9).sliderRange(1, 7).visible(() -> useHighways.get() && highwayMine.get()).build());
    private final Setting<Integer> tunnelHeight = sgMining.add(new IntSetting.Builder()
        .name("tunnel-height").description("How tall the dug highway is, from your feet up.")
        .defaultValue(3).range(2, 6).sliderRange(2, 5).visible(() -> useHighways.get() && highwayMine.get()).build());

    // ---------------------------------------------------------------- behaviour

    private final Setting<Boolean> smoothTurning = sgBehaviour.add(new BoolSetting.Builder()
        .name("smooth-turning").description("Have Baritone turn your head gradually rather than snapping to each new direction.")
        .defaultValue(true).build());
    private final Setting<Boolean> stopOnArrival = sgBehaviour.add(new BoolSetting.Builder()
        .name("stop-on-arrival").description("Switch this module off once you get there.")
        .defaultValue(true).build());
    private final Setting<Boolean> sound = sgBehaviour.add(new BoolSetting.Builder()
        .name("sound").description("Chime when you arrive, and when the trip needs you to do something.")
        .defaultValue(true).build());
    private final Setting<Integer> stuckSeconds = sgBehaviour.add(new IntSetting.Builder()
        .name("stuck-after").description("Seconds without real progress before the current goal is handed to Baritone again. After three tries without progress a point on the way is skipped; the destination itself is never skipped — the trip stops and tells you instead.")
        .defaultValue(45).min(10).sliderRange(15, 180).build());


    private final SettingGroup sgEa = settings.createGroup("Elytra autopilot");
    private final Setting<Boolean> elytraAutopilot = sgEa.add(new BoolSetting.Builder().name("elytra-autopilot").description("Fly there with an elytra and rockets instead of walking with Baritone, then land at the target. Repairs the elytra with XP, eats, and buys rockets and XP bottles from /ah on the way. Overworld and End only.").defaultValue(false).build());
    private final Setting<String> eaTarget = sgEa.add(new StringSetting.Builder().name("elytra-target").description("Where to fly, as x z (12k -3.5k works too). Leave it empty to fly to x and z above.").defaultValue("").visible(elytraAutopilot::get).build());
    private final Setting<Integer> eaAltitude = sgEa.add(new IntSetting.Builder().name("cruise-altitude").description("Height to cruise at.").defaultValue(290).range(180, 320).sliderRange(180, 320).visible(elytraAutopilot::get).build());
    private final Setting<Boolean> eaMend = sgEa.add(new BoolSetting.Builder().name("repair-with-xp").description("Repair the elytra with XP bottles when it runs low.").defaultValue(true).visible(elytraAutopilot::get).build());
    private final Setting<Boolean> eaBuyRockets = sgEa.add(new BoolSetting.Builder().name("buy-rockets").description("Buy rockets from /ah when you run low.").defaultValue(true).visible(elytraAutopilot::get).build());
    private final Setting<Integer> eaRocketStacks = sgEa.add(new IntSetting.Builder().name("rocket-stacks").description("How many stacks of rockets to buy each time.").defaultValue(3).range(1, 3).sliderRange(1, 3).visible(() -> elytraAutopilot.get() && eaBuyRockets.get()).build());
    private final Setting<String> eaRocketPrice = sgEa.add(new StringSetting.Builder().name("rocket-price").description("Most to pay for a stack of 64 rockets, e.g. 60k.").defaultValue("60k").visible(() -> elytraAutopilot.get() && eaBuyRockets.get()).build());
    private final Setting<Boolean> eaBuyXp = sgEa.add(new BoolSetting.Builder().name("buy-xp").description("Buy XP bottles from /ah when you run low.").defaultValue(true).visible(elytraAutopilot::get).build());
    private final Setting<Integer> eaXpStacks = sgEa.add(new IntSetting.Builder().name("xp-stacks").description("How many stacks of XP bottles to buy each time.").defaultValue(2).range(1, 3).sliderRange(1, 3).visible(() -> elytraAutopilot.get() && eaBuyXp.get()).build());
    private final Setting<String> eaXpPrice = sgEa.add(new StringSetting.Builder().name("xp-price").description("Most to pay for a stack of 64 XP bottles, e.g. 450k.").defaultValue("450k").visible(() -> elytraAutopilot.get() && eaBuyXp.get()).build());
    private final Setting<String> eaTripLimit = sgEa.add(new StringSetting.Builder().name("trip-spend-limit").description("Most to spend on the whole trip, e.g. 2m. 0 means no limit.").defaultValue("2m").visible(elytraAutopilot::get).build());
    private final Setting<Boolean> eaDisconnect = sgEa.add(new BoolSetting.Builder().name("disconnect-on-arrival").description("Leave the server when you arrive.").defaultValue(true).visible(elytraAutopilot::get).build());
    private final Setting<Boolean> eaStatus = sgEa.add(new BoolSetting.Builder().name("status-line").description("Show a status line above the hotbar while flying.").defaultValue(true).visible(elytraAutopilot::get).build());

    public Travel() {
        super(shama.addon.ShamaAddon.MOVEMENT, "travel++",
            "Baritone takes you to a position — straight there, or through the Nether along the highways, mining through or digging the highway out as it goes. Or fly there with the elytra autopilot, which lands, repairs, eats and restocks on the way.");
    }

    // ---------------------------------------------------------------- state

    /**
     * One stop on the way: x, z, a height or Integer.MIN_VALUE for any, and boxes to dig first.
     * Points along a highway also carry the point before them (px, pz), so a point you have already
     * run past can be recognised and not walked back to.
     */
    private record Stop(int x, int z, int y, List<int[]> dig, String what, boolean along, int px, int pz) {
        Stop(int x, int z, int y, List<int[]> dig, String what) { this(x, z, y, dig, what, false, 0, 0); }
    }

    private Phase phase = Phase.PLAN;
    private final List<Stop> stops = new ArrayList<>();
    private int stopIndex, digIndex, retries;
    private boolean issued, toldExit, cameFromNether;
    private int ticks;
    private BlockPos portal;
    private Object lastDim;
    private long phaseAt, progressAt, settleUntil, digStartedAt;
    private double progressX, progressZ;
    private String status = "";
    private final ElytraAutopilot autopilot = new ElytraAutopilot();
    private boolean flying;

    @Override
    public void onActivate() {
        flying = elytraAutopilot.get();
        if (flying) {
            status = "elytra";
            autopilot.onEnable();
            return;
        }
        if (!BaritoneUtils.IS_AVAILABLE) {
            Chat.error("[travel] Baritone is not installed, so there is nothing to do the walking.");
            toggle();
            return;
        }
        BaritoneBridge.travelSettings(mineThrough.get(), allowPlace.get(), smoothTurning.get());
        stops.clear();
        phase = Phase.PLAN;
        lastDim = mc.world != null ? mc.world.getRegistryKey() : null;
        portal = null;
        toldExit = false;
        cameFromNether = false;
        settleUntil = 0;
        status = "planning";
    }

    @Override
    public void onDeactivate() {
        if (flying) {
            flying = false;
            autopilot.onDisable();
            return;
        }
        if (BaritoneUtils.IS_AVAILABLE) {
            BaritoneBridge.stop();
            BaritoneBridge.restoreTravel();
        }
        stops.clear();
        phase = Phase.PLAN;
    }

    @EventHandler
    private void onLeave(GameLeftEvent event) {
        if (isActive()) toggle();
    }

    @Override
    public String getInfoString() {
        return status.isEmpty() ? null : status;
    }

    // ---------------------------------------------------------------- dimensions and coordinates

    private boolean inNether() { return mc.world.getRegistryKey() == World.NETHER; }
    private boolean inOverworld() { return mc.world.getRegistryKey() == World.OVERWORLD; }

    /** The destination written in the dimension you are standing in. */
    private double[] targetHere() {
        double x = targetX.get(), z = targetZ.get();
        if (coordsIn.get() == Coords.Overworld && inNether()) { x /= 8; z /= 8; }
        else if (coordsIn.get() == Coords.Nether && inOverworld()) { x *= 8; z *= 8; }
        return new double[]{x, z};
    }

    private double horizontal(double x, double z) {
        double dx = mc.player.getX() - x, dz = mc.player.getZ() - z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    private void setPhase(Phase p, String s) {
        phase = p;
        status = s;
        phaseAt = System.currentTimeMillis();
        issued = false;
        resetProgress();
    }

    private void resetProgress() {
        progressAt = System.currentTimeMillis();
        if (mc.player != null) { progressX = mc.player.getX(); progressZ = mc.player.getZ(); }
        retries = 0;
    }

    // ---------------------------------------------------------------- the trip

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (flying) return;
        if (mc.player == null || mc.world == null) return;
        long now = System.currentTimeMillis();

        if (mc.player.isDead()) {
            Chat.warning("[travel] You died; trip stopped.");
            toggle();
            return;
        }

        // through a portal: wait a moment for the ground to arrive, then plan the next part
        Object dim = mc.world.getRegistryKey();
        if (dim != lastDim) {
            // coming out of the Nether means that part is done; never head back in for the same trip
            if (lastDim == World.NETHER && inOverworld()) cameFromNether = true;
            lastDim = dim;
            BaritoneBridge.stop();
            stops.clear();
            portal = null;
            settleUntil = now + 2500;
            setPhase(Phase.PLAN, "arrived through a portal");
            return;
        }
        if (now < settleUntil) return;
        if (++ticks % 5 != 0) return;                 // decisions four times a second are plenty

        switch (phase) {
            case PLAN -> plan();
            case TO_PORTAL -> toPortal(now);
            case ENTERING -> entering(now);
            case LEGS -> legs(now);
            case TO_EXIT -> toExit(now);
            case WAIT_EXIT -> { /* waiting for you to build a portal and walk in; the dimension change moves us on */ }
            case DONE -> { }
        }
    }

    /** Work out what this part of the trip is, from where you stand. */
    private void plan() {
        boolean nether = inNether(), overworld = inOverworld();
        double[] t = targetHere();

        if (overworld) {
            if (cameFromNether && !endsHere()) {
                // the destination is in the Nether but you have come out of it: nothing sensible to do
                Chat.warning("[travel] Came out of the Nether, but the destination is in it. Stopping.");
                toggle();
                return;
            }
            boolean throughNether = !cameFromNether && switch (route.get()) {
                case Overland -> false;
                case ThroughNether -> true;
                case Auto -> coordsIn.get() == Coords.Nether || horizontal(t[0], t[1]) > netherAbove.get();
            };
            if (throughNether) {
                setPhase(Phase.TO_PORTAL, "to a portal");
                return;
            }
            finalLeg(t);
            return;
        }

        if (nether) {
            netherLegs(t);
            return;
        }

        // the End, or anywhere else: no portals to use, walk the coordinates as written
        Chat.warning("[travel] Not in the Overworld or the Nether — walking straight to the coordinates as written.");
        finalLeg(new double[]{targetX.get(), targetZ.get()});
    }

    /** The last part: straight to the destination in this dimension. */
    private void finalLeg(double[] t) {
        stops.clear();
        int y = useY.get() && endsHere() ? targetY.get() : Integer.MIN_VALUE;
        stops.add(new Stop((int) Math.floor(t[0]), (int) Math.floor(t[1]), y, List.of(), "destination"));
        startLegs("to " + (int) Math.floor(t[0]) + ", " + (int) Math.floor(t[1]));
    }

    /** Whether the trip ends in the dimension you are in now. */
    private boolean endsHere() {
        return (coordsIn.get() == Coords.Nether) == inNether();
    }

    /** The Nether part: on to a highway, along it, off at the end — or straight there. */
    private void netherLegs(double[] t) {
        stops.clear();
        double sx = mc.player.getX(), sz = mc.player.getZ();
        double direct = horizontal(t[0], t[1]);
        Highways.Route hw = null;
        if (useHighways.get() && direct >= highwayMin.get()) {
            hw = Highways.best(sx, sz, t[0], t[1], diagonals.get(), offWeight.get());
            if (hw != null && hw.cost() >= direct * offWeight.get()) hw = null;   // the highways are the long way round
        }

        if (hw != null) {
            int hy = highwayY.get();
            stops.add(new Stop(hw.entryX(), hw.entryZ(), hy, List.of(), "on to the " + hw.first().name() + " highway"));
            for (Highways.Leg leg : hw.legs()) {
                int prevT = leg.fromT();
                for (int[] w : Highways.waypoints(leg, gap.get())) {
                    List<int[]> dig = highwayMine.get()
                        ? Highways.tunnel(leg, prevT, w[2], hy, tunnelWidth.get(), tunnelHeight.get())
                        : List.of();
                    stops.add(new Stop(w[0], w[1], hy, dig, leg.name() + " highway", true, prevT * leg.dx(), prevT * leg.dz()));
                    prevT = w[2];
                }
            }
            Chat.info("[travel] Riding %s: about %.0f blocks, against %.0f in a straight line.", hw.name(), hw.blocks(), direct);
        }

        int y = useY.get() && endsHere() ? targetY.get() : Integer.MIN_VALUE;
        stops.add(new Stop((int) Math.floor(t[0]), (int) Math.floor(t[1]), y, List.of(),
            endsHere() ? "destination" : "the Nether end of the trip"));
        startLegs(hw != null ? "highway " + hw.name() : "across the Nether");
    }

    private void startLegs(String what) {
        stopIndex = 0;
        digIndex = 0;
        setPhase(Phase.LEGS, what);
    }

    private boolean reached(Stop s) {
        double d = horizontal(s.x() + 0.5, s.z() + 0.5);
        if (d > (s.y() == Integer.MIN_VALUE ? 2.5 : 1.5)) return false;
        return s.y() == Integer.MIN_VALUE || Math.abs(mc.player.getBlockY() - s.y()) <= 1;
    }

    /** Along a highway: you are already beyond this point, measured along the stretch leading to it. */
    private boolean passed(Stop s) {
        if (!s.along()) return false;
        double vx = s.x() - s.px(), vz = s.z() - s.pz();
        double len2 = vx * vx + vz * vz;
        if (len2 < 1) return false;
        double wx = mc.player.getX() - s.px(), wz = mc.player.getZ() - s.pz();
        double u = (wx * vx + wz * vz) / len2;
        // past the end of the stretch, and still close to the highway's line
        double off = Math.abs(wx * vz - wz * vx) / Math.sqrt(len2);
        return u >= 1.0 && off < 8;
    }

    private void legs(long now) {
        if (stopIndex >= stops.size()) { legsDone(); return; }
        Stop s = stops.get(stopIndex);

        // skip points you have reached or already run past — Baritone can carry you beyond one
        // on its way, and walking back to it would be pointless. A stretch still to dig is never skipped.
        if (reached(s) || (s.dig().isEmpty() && passed(s))) { nextStop(); return; }

        // highway mining: clear this stretch before walking it
        if (digIndex < s.dig().size()) {
            if (!issued) {
                int[] b = s.dig().get(digIndex);
                BaritoneBridge.clearArea(new BlockPos(b[0], b[1], b[2]), new BlockPos(b[3], b[4], b[5]));
                issued = true;
                digStartedAt = now;
                status = "digging " + s.what() + " (" + (digIndex + 1) + "/" + s.dig().size() + ")";
                resetProgress();
                return;
            }
            if (!BaritoneBridge.clearing()) { digIndex++; issued = false; return; }
            // a stretch that has not finished in five minutes has something in it Baritone cannot
            // get at; leave it and carry on rather than standing there for ever
            if (now - digStartedAt > 5 * 60_000L) {
                Chat.warning("[travel] Gave up digging a stretch of the %s that would not clear; walking on.", s.what());
                BaritoneBridge.stop();
                digIndex++;
                issued = false;
            }
            return;
        }

        if (!issued) {
            boolean ok = s.y() == Integer.MIN_VALUE ? BaritoneBridge.goXZ(s.x(), s.z()) : BaritoneBridge.goBlock(s.x(), s.y(), s.z());
            if (!ok) { Chat.error("[travel] Baritone would not take the goal; stopping."); toggle(); return; }
            issued = true;
            status = s.what() + " (" + (int) horizontal(s.x(), s.z()) + " blocks)";
            return;
        }

        status = s.what() + " (" + (int) horizontal(s.x(), s.z()) + " blocks)";
        // Baritone gave up or finished without us being there: hand it the goal again
        if (!BaritoneBridge.busy()) { issued = false; retries++; }
        checkStuck(now);
        if (retries > 3) {
            if (stopIndex < stops.size() - 1) {
                Chat.warning("[travel] Could not reach a point on the way (%d, %d); going on to the next one.", s.x(), s.z());
                nextStop();
            } else {
                Chat.error("[travel] Baritone cannot find a way to %d, %d from here. Stopping.", s.x(), s.z());
                chime(0.6f);
                toggle();
            }
        }
    }

    private void nextStop() {
        stopIndex++;
        digIndex = 0;
        issued = false;
        resetProgress();
    }

    /** Has the last stuck-after seconds seen real movement? If not, ask Baritone again. */
    private void checkStuck(long now) {
        double moved = Math.hypot(mc.player.getX() - progressX, mc.player.getZ() - progressZ);
        if (moved > 3) {
            // real progress: earlier give-ups no longer count against this goal
            progressAt = now; progressX = mc.player.getX(); progressZ = mc.player.getZ();
            retries = 0;
            return;
        }
        if (now - progressAt > stuckSeconds.get() * 1000L) {
            BaritoneBridge.stop();
            issued = false;
            retries++;
            progressAt = now;
        }
    }

    private void legsDone() {
        if (endsHere()) { arrive(); return; }
        if (inNether()) { setPhase(Phase.TO_EXIT, "to an exit portal"); return; }
        // anywhere else the trip has nowhere further to go
        arrive();
    }

    private void arrive() {
        BaritoneBridge.stop();
        String where = targetX.get() + (useY.get() ? ", " + targetY.get() : "") + ", " + targetZ.get();
        Chat.info("[travel] Arrived at %s (%s).", where, coordsIn.get() == Coords.Nether ? "Nether" : "Overworld");
        chime(1.4f);
        setPhase(Phase.DONE, "arrived");
        if (stopOnArrival.get()) toggle();
    }

    // ---------------------------------------------------------------- portals

    private void toPortal(long now) {
        if (!issued) {
            portal = nearestPortal(mc.player.getBlockPos(), portalSearch.get());
            if (portal != null) {
                BaritoneBridge.goBlock(portal.getX(), portal.getY(), portal.getZ());
                status = "to the portal at " + portal.getX() + ", " + portal.getZ();
            } else {
                // none loaded near you: Baritone heads for the nearest portal it remembers
                BaritoneBridge.goToNearest(Blocks.NETHER_PORTAL);
                status = "to the nearest remembered portal";
                Chat.info("[travel] No portal within %d blocks; heading for the nearest one Baritone remembers.", portalSearch.get());
            }
            issued = true;
            return;
        }
        if (standingInPortal()) { setPhase(Phase.ENTERING, "going through"); return; }
        if (!BaritoneBridge.busy() && now - phaseAt > 3000) {
            if (++retries > 3) {
                Chat.error("[travel] Could not reach a nether portal. Build one, or switch route to Overland.");
                chime(0.6f);
                toggle();
                return;
            }
            issued = false;
        }
    }

    private void entering(long now) {
        // a portal sends you after four seconds standing in it; the dimension change picks it up
        if (!standingInPortal() && now - phaseAt > 2000) { setPhase(inNether() ? Phase.TO_EXIT : Phase.TO_PORTAL, "back to the portal"); return; }
        if (now - phaseAt > 20_000) {
            Chat.warning("[travel] The portal has not taken you across; trying again.");
            setPhase(inNether() ? Phase.TO_EXIT : Phase.TO_PORTAL, "back to the portal");
        }
    }

    private void toExit(long now) {
        if (!issued) {
            portal = nearestPortal(mc.player.getBlockPos(), exitRadius.get());
            if (portal == null) {
                if (!toldExit) {
                    Chat.warning("[travel] No portal within %d blocks of Nether %d, %d. Build one here and walk in — the trip carries on from the other side.",
                        exitRadius.get(), mc.player.getBlockX(), mc.player.getBlockZ());
                    chime(0.8f);
                    toldExit = true;
                }
                setPhase(Phase.WAIT_EXIT, "waiting for a portal");
                return;
            }
            BaritoneBridge.goBlock(portal.getX(), portal.getY(), portal.getZ());
            status = "to the exit portal at " + portal.getX() + ", " + portal.getZ();
            issued = true;
            return;
        }
        if (standingInPortal()) { setPhase(Phase.ENTERING, "going through"); return; }
        if (!BaritoneBridge.busy() && now - phaseAt > 3000) {
            if (++retries > 3) {
                Chat.warning("[travel] Could not reach the exit portal at %d, %d. Walk into it yourself and the trip carries on.", portal.getX(), portal.getZ());
                setPhase(Phase.WAIT_EXIT, "waiting for you to go through");
                return;
            }
            issued = false;
        }
    }

    private boolean standingInPortal() {
        return mc.world.getBlockState(mc.player.getBlockPos()).isOf(Blocks.NETHER_PORTAL);
    }

    /**
     * The nearest portal block you can stand in — the bottom row of a portal — within a radius,
     * among loaded chunks. Each chunk section asks its palette first, so only sections that hold a
     * portal at all are read.
     */
    private BlockPos nearestPortal(BlockPos from, int radius) {
        BlockPos best = null;
        double bestD = (double) radius * radius;
        int cr = (radius >> 4) + 1;
        int pcx = from.getX() >> 4, pcz = from.getZ() >> 4;
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int cx = pcx - cr; cx <= pcx + cr; cx++) for (int cz = pcz - cr; cz <= pcz + cr; cz++) {
            var ch = mc.world.getChunk(cx, cz, ChunkStatus.FULL, false);
            if (!(ch instanceof WorldChunk wc)) continue;
            var secs = wc.getSectionArray();
            for (int si = 0; si < secs.length; si++) {
                var sec = secs[si];
                if (sec == null || sec.isEmpty() || !sec.hasAny(st -> st.isOf(Blocks.NETHER_PORTAL))) continue;
                int sy = wc.sectionIndexToCoord(si) << 4;
                for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                    if (!sec.getBlockState(x, y, z).isOf(Blocks.NETHER_PORTAL)) continue;
                    int wx = (cx << 4) + x, wy = sy + y, wz = (cz << 4) + z;
                    if (mc.world.getBlockState(m.set(wx, wy - 1, wz)).isOf(Blocks.NETHER_PORTAL)) continue;   // not the bottom row
                    double dx = wx - from.getX(), dy = wy - from.getY(), dz = wz - from.getZ();
                    double d = dx * dx + dy * dy + dz * dz;
                    if (d < bestD) { bestD = d; best = new BlockPos(wx, wy, wz); }
                }
            }
        }
        return best;
    }

    private void chime(float pitch) {
        if (!sound.get() || mc.world == null || mc.player == null) return;
        mc.world.playSound(mc.player, mc.player.getX(), mc.player.getY(), mc.player.getZ(),
            net.minecraft.sound.SoundEvents.BLOCK_NOTE_BLOCK_PLING,
            net.minecraft.sound.SoundCategory.PLAYERS, 1.0f, pitch);
    }

    // ---------------------------------------------------------------- used by the .travel command

    /** Set a new destination and start (or restart) the trip. */
    public void travelTo(int x, Integer y, int z, Coords in) {
        targetX.set(x);
        targetZ.set(z);
        if (y != null) { targetY.set(y); useY.set(true); }
        else useY.set(false);
        if (in != null) coordsIn.set(in);
        if (isActive()) toggle();
        toggle();
    }

    @EventHandler
    private void onAutopilotTick(TickEvent.Pre event) {
        if (flying && autopilot.ticking) autopilot.tick();
    }

    @EventHandler
    private void onAutopilotPacket(PacketEvent.Receive event) {
        if (flying) autopilot.onPacketReceive(event);
    }

    /** Elytra autopilot: the old client's flight bot. Flies an elytra with rockets to the target and lands there, repairing with XP, eating and buying rockets and XP bottles from /ah on the way. */
    private final class ElytraAutopilot {
        private static final Predicate<ItemStack> ROCKET = ElytraAutopilot::plainRocket;
        private static final Predicate<ItemStack> XP = stack -> stack.isOf(Items.EXPERIENCE_BOTTLE);
        private static final float URGENT_TURN = 27.0F;
        private static final int ROCKET_GAP = 10;
        private static final double ROCKET_RAY = 10.0;
        private static final double LOADED_AHEAD = 110.0;
        private static final double ARRIVE_RANGE = 30.0;
        private static final double TOUCHDOWN_RANGE = 72.0;
        private static final double GLIDE_SLOPE = 0.095;
        private static final double MIN_CLEAR = 14.0;
        private static final int SETBACK_WINDOW = 200;
        private static final int SETBACK_HOLD = 60;
        private static final int STALL_TICKS = 900;
        private static final double STALL_GAIN = 60.0;
        private static final int MAX_STALLS = 6;
        private static final int BUY_RETRY = 6000;
        private static final int VERIFY_TICKS = 60;
        private static final int MEND_STALL = 200;
        private static final int WATER_LIMIT = 1200;

        private volatile int setbacksReceived;
        private boolean ticking;
        private ElytraAutopilot.State state = ElytraAutopilot.State.PREPARE;
        private ElytraAutopilot.Job job = ElytraAutopilot.Job.ARRIVE;
        private ElytraAutopilot.Task task = ElytraAutopilot.Task.NONE;
        private int tick;
        private int stateTicks;
        private int taskTicks;
        private double destX;
        private double destZ;
        private RegistryKey<World> dimension;
        private ClientPlayNetworkHandler connection;
        private boolean pauseWas;
        private boolean pauseSaved;
        private String stopReason;
        private int boostUntil;
        private int lastRocket = -1000;
        private int rocketHoldUntil;
        private int seenSetbacks;
        private final IntArrayList recentSetbacks = new IntArrayList();
        private int eatLockUntil;
        private boolean eatingInFlight;
        private boolean climbing;
        private ElytraFlight.Plan plan;
        private int planTick = -1000;
        private float bandJitter;
        private float glideJitter;
        private double bestDistance;
        private int progressTick;
        private int stalls;
        private double altitudeBump;
        private BlockPos spot;
        private int nextSpotSearch;
        private int spotSearches;
        private final List<BlockPos> banned = new ArrayList<>();
        private int goArounds;
        private boolean spiralling;
        private double bestDrop;
        private int dropTick;
        private int takeoffTries;
        private int jumps;
        private int jumpTick = -1000;
        private float escapeYaw = Float.NaN;
        private int swapTick = -1000;
        private int waterTicks;
        private Eater eater;
        private int mendBest;
        private int mendGainTick;
        private int mendFailures;
        private final EnumSet<ElytraAutopilot.Task> doneTasks = EnumSet.noneOf(ElytraAutopilot.Task.class);
        private AhPurchase purchase;
        private Item purchaseItem;
        private int purchaseBefore;
        private int verifyUntil;
        private final Map<Item, Integer> nextBuy = new HashMap<>();
        private final Map<Item, Integer> buyFails = new HashMap<>();
        private long spent;
        private int rocketsUsed;
        private int pitStops;
        private double flown;
        private Vec3d lastPos;
        private long startedAt;
        void onEnable() {
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.world != null && mc.getNetworkHandler() != null) {
                double[] xz = eaTarget.get().isBlank() ? Travel.this.targetHere() : parseTarget(eaTarget.get());
                if (xz == null) {
                    this.say(ModuleChat.body().warn("Set the Target first").text(" (\"x z\", e.g. 12000 -3500)."));
                    Travel.this.toggle();
                } else if (mc.world.getRegistryKey() == World.NETHER) {
                    this.say(ModuleChat.body().warn("The nether roof is no place for this").text("; the overworld and the end only."));
                    Travel.this.toggle();
                } else if (!usable(chest(player)) && !Hands.has(player, ElytraAutopilot::usable)) {
                    this.say(ModuleChat.body().warn("No usable elytra").text(" worn or in the inventory."));
                    Travel.this.toggle();
                } else if (count(player, ROCKET) == 0 && !eaBuyRockets.get()) {
                    this.say(ModuleChat.body().warn("No rockets").text(" (plain ones, without stars), and buying them is off."));
                    Travel.this.toggle();
                } else {
                    this.destX = Math.floor(xz[0]) + 0.5;
                    this.destZ = Math.floor(xz[1]) + 0.5;
                    this.dimension = mc.world.getRegistryKey();
                    this.connection = mc.getNetworkHandler();
                    this.reset();
                    this.pauseWas = mc.options.pauseOnLostFocus;
                    this.pauseSaved = true;
                    mc.options.pauseOnLostFocus = false;
                    this.lastPos = player.getEntityPos();
                    this.startedAt = System.currentTimeMillis();
                    this.say(
                        ModuleChat.body()
                            .text("Flying to ")
                            .coords((int)Math.floor(this.destX), 0, (int)Math.floor(this.destZ))
                            .text(", " + Math.round(this.distance(player)) + " blocks away.")
                    );
                    ShamaAddon.LOG
                        .info(
                            "[Elytra Autopilot] start at {} to {} {} ({} blocks)",
                            new Object[]{player.getBlockPos().toShortString(), Math.floor(this.destX), Math.floor(this.destZ), Math.round(this.distance(player))}
                        );
                    this.ticking = true;
                }
            } else {
                this.say(ModuleChat.body().warn("Join a world first."));
                Travel.this.toggle();
            }
        }
        void onDisable() {
            this.ticking = false;
            this.releaseKeys();
            if (this.purchase != null) {
                this.purchase.cancel();
            }

            this.purchase = null;
            if (this.eater != null) {
                this.eater.release(mc);
            }

            this.eater = null;
            if (this.pauseSaved) {
                mc.options.pauseOnLostFocus = this.pauseWas;
            }

            this.pauseSaved = false;
        }

        private void reset() {
            this.state = ElytraAutopilot.State.PREPARE;
            this.job = ElytraAutopilot.Job.ARRIVE;
            this.task = ElytraAutopilot.Task.NONE;
            this.tick = this.stateTicks = this.taskTicks = 0;
            this.stopReason = null;
            this.boostUntil = 0;
            this.lastRocket = -1000;
            this.rocketHoldUntil = 0;
            this.seenSetbacks = this.setbacksReceived;
            this.recentSetbacks.clear();
            this.eatLockUntil = 0;
            this.eatingInFlight = false;
            this.climbing = false;
            this.plan = null;
            this.planTick = -1000;
            this.bestDistance = Double.MAX_VALUE;
            this.progressTick = 0;
            this.stalls = 0;
            this.altitudeBump = 0.0;
            this.spot = null;
            this.nextSpotSearch = 0;
            this.spotSearches = 0;
            this.banned.clear();
            this.goArounds = 0;
            this.spiralling = false;
            this.takeoffTries = this.jumps = 0;
            this.jumpTick = -1000;
            this.escapeYaw = Float.NaN;
            this.swapTick = -1000;
            this.waterTicks = 0;
            this.eater = null;
            this.mendFailures = 0;
            this.doneTasks.clear();
            this.purchase = null;
            this.purchaseItem = null;
            this.verifyUntil = 0;
            this.nextBuy.clear();
            this.buyFails.clear();
            this.spent = 0L;
            this.rocketsUsed = 0;
            this.pitStops = 0;
            this.flown = 0.0;
            this.newJitter();
        }
        void onPacketReceive(meteordevelopment.meteorclient.events.packets.PacketEvent.Receive event) {
            if (event.packet instanceof PlayerPositionLookS2CPacket) {
                this.setbacksReceived++;
            }
        }

        private void tick() {
            this.tick++;
            this.stateTicks++;
            ClientPlayerEntity player = mc.player;
            ClientWorld level = mc.world;
            if (player == null || level == null || mc.interactionManager == null || mc.getNetworkHandler() != this.connection) {
                Travel.this.toggle();
            } else if (level.getRegistryKey() != this.dimension) {
                this.say(ModuleChat.body().warn("Left the dimension").text(", the flight is off."));
                Travel.this.toggle();
            } else if (player.isDead()) {
                this.say(ModuleChat.body().danger("Died on the way").text(" at ").coords(player.getBlockX(), player.getBlockY(), player.getBlockZ()).text("."));
                Travel.this.toggle();
            } else {
                this.releaseKeys();
                this.bookkeeping(player);
                if (eaStatus.get() && this.tick % 20 == 0) {
                    this.showStatus(player);
                }

                if (this.state == ElytraAutopilot.State.TAKEOFF || this.state == ElytraAutopilot.State.SERVICE || !this.emergencyDeploy(player)) {
                    if (!this.midAirSwap(player)) {
                        switch (this.state) {
                            case PREPARE:
                                this.prepare(player);
                                break;
                            case TAKEOFF:
                                this.takeoff(player, level);
                                break;
                            case CLIMB:
                                this.climb(player, level);
                                break;
                            case CRUISE:
                                this.cruise(player, level);
                                break;
                            case DESCEND:
                                this.descend(player, level);
                                break;
                            case LAND:
                                this.land(player, level);
                                break;
                            case SERVICE:
                                this.service(player, level);
                        }
                    }
                }
            }
        }

        private void go(ElytraAutopilot.State next) {
            if (next == ElytraAutopilot.State.TAKEOFF) {
                this.takeoffTries++;
                this.jumps = 0;
                this.escapeYaw = Float.NaN;
            }

            if (next == ElytraAutopilot.State.CRUISE) {
                this.takeoffTries = 0;
            }

            if (next == ElytraAutopilot.State.DESCEND || next == ElytraAutopilot.State.LAND) {
                this.plan = null;
            }

            this.state = next;
            this.stateTicks = 0;
        }

        private void releaseKeys() {
            mc.options.jumpKey.setPressed(false);
            mc.options.forwardKey.setPressed(false);
            mc.options.useKey.setPressed(false);
        }

        private void bookkeeping(ClientPlayerEntity player) {
            Vec3d now = player.getEntityPos();
            if (this.lastPos != null && player.isGliding() && now.distanceTo(this.lastPos) < 20.0) {
                this.flown = this.flown + now.distanceTo(this.lastPos);
            }

            this.lastPos = now;
            if (!player.isTouchingWater()) {
                this.waterTicks = 0;
            }

            int got = this.setbacksReceived;

            while (this.seenSetbacks != got) {
                this.seenSetbacks++;
                if (player.isGliding()) {
                    this.recentSetbacks.add(this.tick);
                }
            }

            this.recentSetbacks.removeIf(at -> this.tick - at > 200);
            if (this.recentSetbacks.size() >= 3) {
                this.rocketHoldUntil = this.tick + 60;
                this.boostUntil = 0;
                this.recentSetbacks.clear();
                ShamaAddon.LOG.info("[Elytra Autopilot] setbacks, rockets held for {} ticks", 60);
            }

            if (this.eatingInFlight && (!player.isGliding() || !Eater.hungry(player) && !player.isUsingItem())) {
                this.eatingInFlight = false;
            }
        }

        private boolean emergencyDeploy(ClientPlayerEntity player) {
            if (player.isGliding() || player.isOnGround() || player.isTouchingWater() || player.isClimbing() || !usable(chest(player))) {
                return false;
            } else if (this.state != ElytraAutopilot.State.PREPARE && !(player.getVelocity().y > -0.5) && !(player.fallDistance < 3.0)) {
                mc.options.jumpKey.setPressed(this.tick % 2 == 0);
                Aim.turn(mc, player.getYaw(), 8.0F, 27.0F);
                return true;
            } else {
                return false;
            }
        }

        private boolean midAirSwap(ClientPlayerEntity player) {
            if (player.isGliding() && this.tick - this.swapTick >= 6) {
                int left = durability(chest(player));
                if (left >= 0 && left <= 6) {
                    PlayerInventory inventory = player.getInventory();

                    for (int i = 0; i < 9; i++) {
                        if (durability(inventory.getStack(i)) >= 20 && inventory.getStack(i).isOf(Items.ELYTRA)) {
                            this.swapTick = this.tick;
                            if (inventory.getSelectedSlot() != i) {
                                inventory.setSelectedSlot(i);
                            } else {
                                mc.interactionManager.interactItem(player, Hand.MAIN_HAND);
                            }

                            return true;
                        }
                    }

                    return false;
                } else {
                    return false;
                }
            } else {
                return false;
            }
        }

        private void prepare(ClientPlayerEntity player) {
            if (player.isTouchingWater()) {
                this.swim(player);
            } else if (player.isGliding()) {
                this.go(ElytraAutopilot.State.CLIMB);
            } else if (player.isOnGround()) {
                if (mc.currentScreen instanceof HandledScreen && this.purchase == null) {
                    player.closeHandledScreen();
                }

                if (!usable(chest(player))) {
                    if (!Hands.has(player, ElytraAutopilot::usable)) {
                        this.finish(false, "no usable elytra left");
                    } else {
                        if (Hands.hold(mc, player, ElytraAutopilot::usable) && this.stateTicks % 6 == 3) {
                            mc.interactionManager.interactItem(player, Hand.MAIN_HAND);
                        }
                    }
                } else if (this.distance(player) <= 30.0) {
                    this.finish(true, null);
                } else if (this.stateTicks >= 4) {
                    ElytraAutopilot.Task next = this.nextTask(player);
                    if (next != ElytraAutopilot.Task.NONE) {
                        this.job = ElytraAutopilot.Job.SERVICE;
                        this.go(ElytraAutopilot.State.SERVICE);
                    } else if (count(player, ROCKET) == 0) {
                        this.finish(false, "out of rockets");
                    } else if (durability(chest(player)) < 30) {
                        this.finish(false, "the elytra is nearly broken");
                    } else if (!inHotbar(player, ROCKET)) {
                        Hands.hold(mc, player, ROCKET);
                    } else {
                        this.job = ElytraAutopilot.Job.ARRIVE;
                        this.go(ElytraAutopilot.State.TAKEOFF);
                    }
                }
            }
        }

        private void takeoff(ClientPlayerEntity player, ClientWorld level) {
            if (this.takeoffTries > 6) {
                this.finish(false, "could not take off here");
            } else if (player.isTouchingWater()) {
                this.go(ElytraAutopilot.State.PREPARE);
            } else if (player.isGliding()) {
                this.go(ElytraAutopilot.State.CLIMB);
            } else if (!inHotbar(player, ROCKET)) {
                this.go(ElytraAutopilot.State.PREPARE);
            } else {
                Hands.hold(mc, player, ROCKET);
                if (player.isOnGround()) {
                    if (Float.isNaN(this.escapeYaw)) {
                        this.escapeYaw = openSky(player, level) ? player.getYaw() : escapeHeading(player, level);
                    }

                    if (!Float.isNaN(this.escapeYaw) && this.escapeYaw != Float.NEGATIVE_INFINITY) {
                        boolean open = openSky(player, level);
                        float yaw = open ? player.getYaw() : this.escapeYaw;
                        float pitch = open ? -88.0F : -35.0F;
                        Aim.turn(mc, yaw, pitch, 22.0F);
                        boolean aimed = Math.abs(MathHelper.wrapDegrees(player.getYaw() - yaw)) < 10.0F && Math.abs(player.getPitch() - pitch) < 10.0F;
                        if (aimed && this.tick - this.jumpTick >= 14) {
                            if (++this.jumps > 5) {
                                this.finish(false, "could not get the elytra open");
                                return;
                            }

                            mc.options.jumpKey.setPressed(true);
                            this.jumpTick = this.tick;
                        }
                    } else {
                        this.finish(false, "no open sky to take off into");
                    }
                } else {
                    Aim.turn(mc, player.getYaw(), player.getPitch() < -60.0F ? player.getPitch() : -85.0F, 22.0F);
                    if (player.getVelocity().y < 0.12 && this.tick - this.jumpTick >= 2) {
                        mc.options.jumpKey.setPressed(this.tick % 2 == 0);
                    }
                }
            }
        }

        private static boolean openSky(ClientPlayerEntity player, ClientWorld level) {
            Box box = player.getBoundingBox().contract(0.02);

            for (int up = 1; up <= 16; up++) {
                if (!level.isSpaceEmpty(player, box.offset(0.0, up, 0.0))) {
                    return false;
                }
            }

            return true;
        }

        private static float escapeHeading(ClientPlayerEntity player, ClientWorld level) {
            if (!level.isSpaceEmpty(player, player.getBoundingBox().contract(0.02).offset(0.0, 2.2, 0.0))) {
                return Float.NEGATIVE_INFINITY;
            } else {
                float[] offsets = new float[]{0.0F, 45.0F, -45.0F, 90.0F, -90.0F, 135.0F, -135.0F, 180.0F};

                for (float offset : offsets) {
                    float yaw = player.getYaw() + offset;
                    Vec3d direction = Vec3d.fromPolar(-32.0F, yaw);
                    Vec3d side = Vec3d.fromPolar(0.0F, yaw + 90.0F).multiply(0.35);
                    Vec3d feet = player.getEntityPos();
                    Vec3d[] starts = new Vec3d[]{
                        feet.add(0.0, 1.2, 0.0), feet.add(0.0, 1.8, 0.0), feet.add(0.0, 1.2, 0.0).add(side), feet.add(0.0, 1.2, 0.0).subtract(side)
                    };
                    boolean clear = true;

                    for (Vec3d start : starts) {
                        BlockHitResult hit = level.raycast(
                            new RaycastContext(start, start.add(direction.multiply(22.0)), ShapeType.COLLIDER, FluidHandling.NONE, player)
                        );
                        if (hit.getType() != Type.MISS) {
                            clear = false;
                            break;
                        }
                    }

                    if (clear) {
                        return yaw;
                    }
                }

                return Float.NEGATIVE_INFINITY;
            }
        }

        private void swim(ClientPlayerEntity player) {
            if (++this.waterTicks > 1200) {
                this.finish(false, "stuck in water");
            } else {
                mc.options.jumpKey.setPressed(true);
                BlockPos shore = this.shore(player);
                if (shore != null) {
                    float yaw = ElytraFlight.bearing(player.getX(), player.getZ(), shore.getX() + 0.5, shore.getZ() + 0.5);
                    Aim.turn(mc, yaw, 0.0F, 22.0F);
                    mc.options.forwardKey.setPressed(Math.abs(MathHelper.wrapDegrees(player.getYaw() - yaw)) < 30.0F);
                }
            }
        }

        private BlockPos shore(ClientPlayerEntity player) {
            ClientWorld level = mc.world;
            int x0 = player.getBlockX();
            int z0 = player.getBlockZ();

            for (int r = 1; r <= 32; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) == r) {
                            int top = level.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING, x0 + dx, z0 + dz);
                            if (ElytraFlight.goodFloor(level, new BlockPos(x0 + dx, top - 1, z0 + dz))) {
                                return new BlockPos(x0 + dx, top, z0 + dz);
                            }
                        }
                    }
                }
            }

            return null;
        }

        private boolean flying(ClientPlayerEntity player) {
            if (player.isGliding()) {
                return true;
            } else {
                if (player.isTouchingWater()) {
                    this.go(ElytraAutopilot.State.PREPARE);
                } else if (player.isOnGround()) {
                    if (this.state != ElytraAutopilot.State.DESCEND && this.state != ElytraAutopilot.State.LAND) {
                        this.go(ElytraAutopilot.State.PREPARE);
                    } else {
                        this.touchdown(player);
                    }
                } else {
                    mc.options.jumpKey.setPressed(this.tick % 2 == 0);
                }

                return false;
            }
        }

        private void climb(ClientPlayerEntity player, ClientWorld level) {
            if (this.flying(player)) {
                double distance = this.distance(player);
                double cruiseAt = this.cruiseAltitude(level, distance);
                if (!this.supplyCheck(player, distance)) {
                    if (!(player.getY() >= cruiseAt - 15.0) && this.stateTicks <= 600) {
                        ElytraFlight.Terrain terrain = this.terrain(level);
                        if (clearAround(player, terrain)) {
                            Aim.turn(mc, player.getYaw(), -85.0F, 22.0F);
                            if (player.getPitch() < -60.0F && !this.boosting() && this.rocketReady(player)) {
                                this.fire(player);
                            }
                        } else if (terrain.surface(player.getX(), player.getZ()) > player.getY() + 1.5 && this.stateTicks < 200) {
                            float yaw = !Float.isNaN(this.escapeYaw) && this.escapeYaw != Float.NEGATIVE_INFINITY ? this.escapeYaw : player.getYaw();
                            Aim.turn(mc, yaw, -32.0F, 27.0F);
                            if (Math.abs(player.getPitch() + 32.0F) < 12.0F && !this.boosting() && this.rocketReady(player)) {
                                this.fire(player);
                            }
                        } else {
                            this.steer(
                                player,
                                terrain,
                                new ElytraFlight.Goal(
                                    this.destX,
                                    this.destZ,
                                    cruiseAt,
                                    14.0,
                                    false,
                                    this.rocketsAllowed(player, level, cruiseAt),
                                    rocketCost(player),
                                    9.0,
                                    floor(level)
                                ),
                                false
                            );
                        }
                    } else {
                        this.go(distance <= this.descentStart(level, player) ? ElytraAutopilot.State.DESCEND : ElytraAutopilot.State.CRUISE);
                    }
                }
            }
        }

        private void cruise(ClientPlayerEntity player, ClientWorld level) {
            if (this.flying(player)) {
                double distance = this.distance(player);
                if (!this.supplyCheck(player, distance)) {
                    if (!this.progressStalled(distance)) {
                        if (distance <= this.descentStart(level, player)) {
                            this.job = ElytraAutopilot.Job.ARRIVE;
                            this.go(ElytraAutopilot.State.DESCEND);
                        } else {
                            double cruiseAt = this.cruiseAltitude(level, distance);
                            ElytraFlight.Terrain terrain = this.terrain(level);
                            if (this.eatInFlight(player)) {
                                this.glideOn(player, terrain, cruiseAt, false);
                            } else {
                                boolean rockets = this.rocketsAllowed(player, level, cruiseAt);
                                double need = this.terrainAhead(player, terrain, distance) + 14.0 + 4.0;
                                double low = Math.max(need, cruiseAt - 45.0 + this.bandJitter);
                                double high = Math.max(cruiseAt + 15.0 + this.bandJitter, low + 10.0);
                                if (!this.climbing && player.getY() < low && (rockets || this.boosting())) {
                                    this.climbing = true;
                                }

                                if (this.climbing && player.getY() >= high - 8.0) {
                                    this.climbing = false;
                                    this.newJitter();
                                }

                                if (this.climbing && !rockets && !this.boosting() && player.getVelocity().y < 0.05 && player.getPitch() < -37.0F) {
                                    this.climbing = false;
                                }

                                this.glideOn(player, terrain, cruiseAt, rockets);
                            }
                        }
                    }
                }
            }
        }

        private void glideOn(ClientPlayerEntity player, ElytraFlight.Terrain terrain, double cruiseAt, boolean rockets) {
            float yaw = ElytraFlight.bearing(player.getX(), player.getZ(), this.destX, this.destZ);
            double speed = player.getVelocity().horizontalLength();
            boolean rocket = false;
            float pitch;
            if (this.climbing) {
                pitch = -47.0F;
                rocket = rockets && !this.boosting() && player.getVelocity().y < 0.45;
            } else {
                pitch = (speed < 1.0 ? 14.0F : (speed < 1.4 ? 7.0F : 2.0F)) + this.glideJitter;
            }

            ElytraFlight.Goal goal = new ElytraFlight.Goal(this.destX, this.destZ, cruiseAt, 14.0, false, rockets, rocketCost(player), 9.0, floor(mc.world));
            ElytraFlight.Glide now = ElytraFlight.Glide.of(player, this.boostLeft());
            if (ElytraFlight.clear(now, goal, terrain, yaw, pitch, rocket, 22.0F)) {
                this.plan = null;
                Aim.turn(mc, yaw, pitch, 22.0F);
                if (rocket && this.rocketReady(player) && aimedAt(player, yaw, pitch)) {
                    this.fire(player);
                }
            } else {
                this.steer(player, terrain, goal, false);
            }
        }

        private void steer(ClientPlayerEntity player, ElytraFlight.Terrain terrain, ElytraFlight.Goal goal, boolean urgent) {
            if (this.plan == null || this.tick - this.planTick >= 2) {
                this.plan = ElytraFlight.search(ElytraFlight.Glide.of(player, this.boostLeft()), goal, terrain, this.boosting(), 22.0F);
                this.planTick = this.tick;
            }

            float turn = !urgent && this.plan.safe() ? 22.0F : 27.0F;
            Aim.turn(mc, this.plan.yaw(), this.plan.pitch(), turn);
            if (this.plan.rocket() && !this.boosting() && this.rocketReady(player) && aimedAt(player, this.plan.yaw(), this.plan.pitch())) {
                this.fire(player);
            }
        }

        private static boolean aimedAt(ClientPlayerEntity player, float yaw, float pitch) {
            return Math.abs(player.getPitch() - pitch) < 20.0F && Math.abs(MathHelper.wrapDegrees(player.getYaw() - yaw)) < 30.0F;
        }

        private void descend(ClientPlayerEntity player, ClientWorld level) {
            if (this.flying(player)) {
                double distance = this.distance(player);
                if (this.job != ElytraAutopilot.Job.ARRIVE || !this.supplyCheck(player, distance)) {
                    boolean urgent = this.job != ElytraAutopilot.Job.ARRIVE && (this.critical(player) || this.job == ElytraAutopilot.Job.STOP);
                    ElytraFlight.Terrain terrain = this.terrain(level);
                    if (this.spot == null && this.tick >= this.nextSpotSearch) {
                        this.findSpot(player, terrain, urgent);
                    }

                    if (this.spot == null && this.job != ElytraAutopilot.Job.ARRIVE) {
                        this.glideOn(
                            player, terrain, this.cruiseAltitude(level, distance), this.rocketsAllowed(player, level, this.cruiseAltitude(level, distance))
                        );
                    } else {
                        double tx = this.spot != null ? this.spot.getX() + 0.5 : this.destX;
                        double tz = this.spot != null ? this.spot.getZ() + 0.5 : this.destZ;
                        double ty = this.spot != null ? this.spot.getY() : surfaceAt(level, this.destX, this.destZ);
                        double hd = Math.hypot(player.getX() - tx, player.getZ() - tz);
                        double dh = player.getY() - ty;
                        if (this.spot != null) {
                            if (dh < this.bestDrop - 3.0) {
                                this.bestDrop = dh;
                                this.dropTick = this.tick;
                            } else if (this.tick - this.dropTick > 700) {
                                this.ban(this.spot);
                                return;
                            }

                            if (hd <= 50.0 && dh >= -1.0 && dh <= 28.0) {
                                this.go(ElytraAutopilot.State.LAND);
                                return;
                            }
                        }

                        double path = ty + 14.0 + Math.max(0.0, hd - 45.0) * 0.095;
                        double above = player.getY() - path;
                        if (!this.spiralling && hd < 170.0 && dh > 32.0 && (above > 22.0 || hd < 60.0)) {
                            this.spiralling = true;
                        }

                        if (this.spiralling && (dh <= 26.0 || above < 8.0 && hd >= 60.0 || hd > 260.0)) {
                            this.spiralling = false;
                        }

                        double clear = Math.max(3.0, Math.min(14.0, (hd - 45.0) * 0.25 + 4.0));
                        if (this.spiralling) {
                            float around = ElytraFlight.bearing(tx, tz, player.getX(), player.getZ()) + 90.0F + 55.0F;
                            Vec3d ahead = Vec3d.fromPolar(0.0F, around).multiply(42.0);
                            this.steer(
                                player,
                                terrain,
                                new ElytraFlight.Goal(
                                    tx + ahead.x,
                                    tz + ahead.z,
                                    ty + 14.0,
                                    Math.max(10.0, clear),
                                    true,
                                    false,
                                    rocketCost(player),
                                    above > 40.0 ? 3.0 : 1.9,
                                    floor(level)
                                ),
                                false
                            );
                        } else {
                            boolean rockets = this.rocketsAllowed(player, level, path) && dh < 10.0;
                            this.steer(player, terrain, new ElytraFlight.Goal(tx, tz, path, clear, true, rockets, rocketCost(player), 1.45, floor(level)), urgent);
                        }
                    }
                }
            }
        }

        private void findSpot(ClientPlayerEntity player, ElytraFlight.Terrain terrain, boolean urgent) {
            this.nextSpotSearch = this.tick + (urgent ? 10 : 20);
            int cx;
            int cz;
            int radius;
            if (this.job == ElytraAutopilot.Job.ARRIVE) {
                if (!terrain.known(MathHelper.floor(this.destX), MathHelper.floor(this.destZ))) {
                    return;
                }

                cx = MathHelper.floor(this.destX);
                cz = MathHelper.floor(this.destZ);
                this.spotSearches++;
                radius = this.spotSearches > 12 ? 300 : (this.spotSearches > 4 ? 160 : 96);
                if (this.spotSearches > 40) {
                    this.finish(false, "no safe landing near the target");
                    return;
                }
            } else {
                Vec3d ahead = Vec3d.fromPolar(0.0F, player.getYaw()).multiply(urgent ? 30.0 : 110.0);
                cx = MathHelper.floor(player.getX() + ahead.x);
                cz = MathHelper.floor(player.getZ() + ahead.z);
                radius = urgent ? 120 : 150;
            }

            Predicate<BlockPos> bad = pos -> {
                for (BlockPos ban : this.banned) {
                    if (ban.getManhattanDistance(pos) < 30 + Math.abs(ban.getY() - pos.getY())) {
                        return true;
                    }
                }

                return false;
            };
            BlockPos found = ElytraFlight.landingSpot(terrain, cx, cz, radius, true, bad);
            if (found == null) {
                found = ElytraFlight.landingSpot(terrain, cx, cz, radius, false, bad);
            }

            if (found != null) {
                this.spot = found;
                this.bestDrop = Double.MAX_VALUE;
                this.dropTick = this.tick;
                ShamaAddon.LOG.info("[Elytra Autopilot] landing spot {}", found.toShortString());
            }
        }

        private void ban(BlockPos where) {
            this.banned.add(where);
            this.spot = null;
            this.goArounds = 0;
            this.nextSpotSearch = this.tick;
        }

        private void land(ClientPlayerEntity player, ClientWorld level) {
            if (!player.isGliding()) {
                if (player.isOnGround() || player.isTouchingWater()) {
                    this.touchdown(player);
                } else if (player.getVelocity().y < -0.3) {
                    mc.options.jumpKey.setPressed(this.tick % 2 == 0);
                }
            } else if (this.spot == null) {
                this.go(ElytraAutopilot.State.DESCEND);
            } else {
                double hd = Math.hypot(player.getX() - (this.spot.getX() + 0.5), player.getZ() - (this.spot.getZ() + 0.5));
                double dh = player.getY() - this.spot.getY();
                if (!(dh < -4.0) && this.stateTicks <= 700 && !(hd > 90.0)) {
                    if (this.plan == null || this.tick - this.planTick >= 2) {
                        this.plan = ElytraFlight.touchdown(ElytraFlight.Glide.of(player, this.boostLeft()), this.spot, this.terrain(level), 27.0F);
                        this.planTick = this.tick;
                    }

                    Aim.turn(mc, this.plan.yaw(), this.plan.pitch(), 27.0F);
                } else {
                    if (++this.goArounds >= 4) {
                        this.ban(this.spot);
                    }

                    ShamaAddon.LOG.info("[Elytra Autopilot] going round again ({})", this.goArounds);
                    this.go(ElytraAutopilot.State.DESCEND);
                }
            }
        }

        private void touchdown(ClientPlayerEntity player) {
            this.plan = null;
            this.spiralling = false;
            switch (this.job) {
                case ARRIVE:
                    if (this.distance(player) <= 72.0) {
                        this.finish(true, null);
                    } else {
                        if (this.spot != null) {
                            this.ban(this.spot);
                        }

                        this.go(ElytraAutopilot.State.PREPARE);
                    }
                    break;
                case SERVICE:
                    this.spot = null;
                    this.pitStops++;
                    this.doneTasks.clear();
                    this.go(ElytraAutopilot.State.SERVICE);
                    break;
                case STOP:
                    this.finish(false, this.stopReason != null ? this.stopReason : "had to stop");
            }
        }

        private boolean supplyCheck(ClientPlayerEntity player, double distance) {
            if (this.tick % 20 == 0 && this.job == ElytraAutopilot.Job.ARRIVE) {
                ItemStack chest = chest(player);
                int left = durability(chest);
                int unbreaking = level(chest, Enchantments.UNBREAKING);
                int rockets = count(player, ROCKET);
                double seconds = distance / 27.0 + 50.0;
                double durNeeded = seconds / (1 + unbreaking) * 1.35 + 25.0;
                double rocketNeeded = distance / 1000.0 * 2.6 + 5.0;
                boolean enough = (left < 0 || left > durNeeded) && rockets > rocketNeeded;
                if (enough && !this.critical(player)) {
                    return false;
                } else {
                    boolean canMend = this.canMend(player);
                    boolean spare = spare(player) >= 0;
                    boolean needMend = left >= 0 && left <= mendThreshold(chest);
                    ElytraAutopilot.Job next = null;
                    String why = null;
                    if (!needMend || !canMend && !spare) {
                        if (needMend && left <= 40) {
                            next = ElytraAutopilot.Job.STOP;
                            why = "the elytra is worn out";
                        } else if (rockets <= 20 && this.canBuy(Items.FIREWORK_ROCKET)) {
                            next = ElytraAutopilot.Job.SERVICE;
                            why = "to buy rockets";
                        } else if (rockets <= 6) {
                            next = ElytraAutopilot.Job.STOP;
                            why = "out of rockets";
                        }
                    } else {
                        next = ElytraAutopilot.Job.SERVICE;
                        why = canMend ? "to repair the elytra" : "to put on the spare elytra";
                    }

                    if (next == null) {
                        return false;
                    } else {
                        this.job = next;
                        this.stopReason = next == ElytraAutopilot.Job.STOP ? why : null;
                        this.spot = null;
                        this.goArounds = 0;
                        this.say(
                            ModuleChat.body()
                                .warn(next == ElytraAutopilot.Job.SERVICE ? "Landing for a pit stop" : "Landing to stop")
                                .text(" (" + why + ").")
                        );
                        this.go(ElytraAutopilot.State.DESCEND);
                        return true;
                    }
                }
            } else {
                return false;
            }
        }

        private boolean critical(ClientPlayerEntity player) {
            ItemStack chest = chest(player);
            int left = durability(chest);
            int floor = level(chest, Enchantments.UNBREAKING) >= 1 ? 40 : 60;
            return left >= 0 && left <= floor || count(player, ROCKET) <= 3;
        }

        private boolean progressStalled(double distance) {
            if (distance < this.bestDistance - 60.0) {
                this.bestDistance = distance;
                this.progressTick = this.tick;
                return false;
            } else if (this.tick - this.progressTick < 900) {
                return false;
            } else {
                this.progressTick = this.tick;
                this.bestDistance = distance;
                if (++this.stalls >= 6) {
                    this.job = ElytraAutopilot.Job.STOP;
                    this.stopReason = "no progress";
                    this.go(ElytraAutopilot.State.DESCEND);
                    return true;
                } else {
                    this.altitudeBump = Math.min(this.altitudeBump + 20.0, 316.0 - eaAltitude.get().floatValue());
                    this.plan = null;
                    this.say(ModuleChat.body().warn("Not getting closer").text(", flying higher."));
                    return false;
                }
            }
        }

        private boolean eatInFlight(ClientPlayerEntity player) {
            if (this.eatingInFlight || Eater.hungry(player) && !this.climbing && !this.boosting() && !(player.getY() < 70.0)) {
                int food = hotbarSlot(player, Eater::edible);
                if (food < 0) {
                    this.eatingInFlight = false;
                    return false;
                } else {
                    player.getInventory().setSelectedSlot(food);
                    mc.options.useKey.setPressed(true);
                    if (!this.eatingInFlight) {
                        this.eatLockUntil = this.tick + 45;
                    }

                    this.eatingInFlight = true;
                    return true;
                }
            } else {
                return false;
            }
        }

        private void service(ClientPlayerEntity player, ClientWorld level) {
            if (player.isTouchingWater()) {
                this.swim(player);
            } else if (player.isGliding()) {
                this.go(ElytraAutopilot.State.LAND);
            } else if (player.isOnGround()) {
                if (!this.danger(player, level)) {
                    if (this.task == ElytraAutopilot.Task.NONE) {
                        this.task = this.nextTask(player);
                        this.taskTicks = 0;
                        if (this.task == ElytraAutopilot.Task.NONE) {
                            if (count(player, ROCKET) == 0) {
                                this.finish(false, "out of rockets");
                                return;
                            }

                            this.say(ModuleChat.body().text("Pit stop done: " + count(player, ROCKET) + " rockets, elytra " + durability(chest(player)) + "."));
                            this.job = ElytraAutopilot.Job.ARRIVE;
                            this.go(ElytraAutopilot.State.PREPARE);
                            return;
                        }

                        this.doneTasks.add(this.task);
                    }

                    this.taskTicks++;
                    switch (this.task) {
                        case EAT:
                            this.eat(player);
                            break;
                        case SWAP:
                            this.swapElytra(player);
                            break;
                        case MEND:
                            this.mendElytra(player);
                            break;
                        case BUY_ROCKETS:
                        case BUY_XP:
                            this.buy(player);
                            break;
                        default:
                            this.task = ElytraAutopilot.Task.NONE;
                    }
                } else {
                    this.stopTask();
                    if (count(player, ROCKET) >= 2 && durability(chest(player)) >= 30) {
                        this.banned.add(player.getBlockPos());
                        this.say(ModuleChat.body().warn("Trouble at the pit stop").text(", taking off again."));
                        this.job = ElytraAutopilot.Job.ARRIVE;
                        this.go(ElytraAutopilot.State.TAKEOFF);
                    } else {
                        this.finish(false, "attacked at the pit stop");
                    }
                }
            }
        }

        private ElytraAutopilot.Task nextTask(ClientPlayerEntity player) {
            ItemStack chest = chest(player);
            int left = durability(chest);
            boolean worn = left >= 0 && left <= mendThreshold(chest);
            boolean mendable = eaMend.get() && mends(chest) && this.mendFailures < 3 && left >= 0 && left < chest.getMaxDamage() * 0.97;
            if (!this.doneTasks.contains(ElytraAutopilot.Task.EAT) && Eater.hungry(player) && Eater.hasFood(player)) {
                return ElytraAutopilot.Task.EAT;
            } else if (!this.doneTasks.contains(ElytraAutopilot.Task.SWAP) && worn && (!mendable || count(player, XP) == 0) && spare(player) >= 0) {
                return ElytraAutopilot.Task.SWAP;
            } else {
                int rockets = count(player, ROCKET);
                if (this.distance(player) < 1500.0 && rockets >= 4) {
                    return !this.doneTasks.contains(ElytraAutopilot.Task.MEND) && worn && mendable && count(player, XP) > 0
                        ? ElytraAutopilot.Task.MEND
                        : ElytraAutopilot.Task.NONE;
                } else if (!this.doneTasks.contains(ElytraAutopilot.Task.BUY_XP)
                    && mendable
                    && count(player, XP) == 0
                    && this.canBuy(Items.EXPERIENCE_BOTTLE)) {
                    return ElytraAutopilot.Task.BUY_XP;
                } else if (!this.doneTasks.contains(ElytraAutopilot.Task.MEND) && mendable && count(player, XP) > 0) {
                    return ElytraAutopilot.Task.MEND;
                } else if (!this.doneTasks.contains(ElytraAutopilot.Task.BUY_ROCKETS)
                    && rockets < eaRocketStacks.get().intValue() * 32
                    && this.canBuy(Items.FIREWORK_ROCKET)) {
                    return ElytraAutopilot.Task.BUY_ROCKETS;
                } else {
                    return !this.doneTasks.contains(ElytraAutopilot.Task.BUY_XP)
                            && eaMend.get()
                            && mends(chest)
                            && count(player, XP) < eaXpStacks.get().intValue() * 32
                            && this.canBuy(Items.EXPERIENCE_BOTTLE)
                        ? ElytraAutopilot.Task.BUY_XP
                        : ElytraAutopilot.Task.NONE;
                }
            }
        }

        private void stopTask() {
            if (this.purchase != null) {
                this.purchase.cancel();
            }

            this.purchase = null;
            this.purchaseItem = null;
            this.verifyUntil = 0;
            if (this.eater != null) {
                this.eater.release(mc);
            }

            this.eater = null;
            this.task = ElytraAutopilot.Task.NONE;
            if (mc.currentScreen instanceof HandledScreen && mc.player != null) {
                mc.player.closeHandledScreen();
            }
        }

        private void eat(ClientPlayerEntity player) {
            if (this.eater == null) {
                this.eater = new Eater();
            }

            Eater.Result result = this.eater.tick(mc);
            if (result != Eater.Result.RUNNING || this.taskTicks > 200) {
                this.eater.release(mc);
                this.eater = null;
                this.task = ElytraAutopilot.Task.NONE;
            }
        }

        private void swapElytra(ClientPlayerEntity player) {
            int before = durability(chest(player));
            int spare = spare(player);
            if (spare >= 0 && this.taskTicks <= 120) {
                int want = durability(player.getInventory().getStack(spare));
                Predicate<ItemStack> better = stack -> stack.isOf(Items.ELYTRA) && durability(stack) == want;
                if (Hands.hold(mc, player, better) && this.taskTicks % 6 == 3) {
                    mc.interactionManager.interactItem(player, Hand.MAIN_HAND);
                }

                if (durability(chest(player)) > before) {
                    this.say(ModuleChat.body().good("Put on the spare elytra").text(" (" + durability(chest(player)) + " left)."));
                    this.task = ElytraAutopilot.Task.NONE;
                }
            } else {
                this.task = ElytraAutopilot.Task.NONE;
            }
        }

        private void mendElytra(ClientPlayerEntity player) {
            ItemStack chest = chest(player);
            int left = durability(chest);
            if (this.taskTicks == 1) {
                this.mendBest = left;
                this.mendGainTick = this.tick;
            }

            if (left < chest.getMaxDamage() && left >= 0) {
                if (left > this.mendBest) {
                    this.mendBest = left;
                    this.mendGainTick = this.tick;
                }

                if (this.tick - this.mendGainTick > 200) {
                    this.mendFailures++;
                    this.say(ModuleChat.body().warn("The XP is not reaching the elytra").text(" (other Mending gear may be taking it)."));
                    this.task = ElytraAutopilot.Task.NONE;
                } else if (count(player, XP) == 0) {
                    this.task = this.canBuy(Items.EXPERIENCE_BOTTLE) && !this.doneTasks.contains(ElytraAutopilot.Task.BUY_XP)
                        ? ElytraAutopilot.Task.BUY_XP
                        : ElytraAutopilot.Task.NONE;
                    if (this.task == ElytraAutopilot.Task.BUY_XP) {
                        this.doneTasks.add(ElytraAutopilot.Task.BUY_XP);
                        this.taskTicks = 0;
                    }
                } else if (Hands.hold(mc, player, XP)) {
                    Aim.turn(mc, player.getYaw(), 86.0F, 22.0F);
                    mc.options.useKey.setPressed(player.getPitch() > 70.0F);
                }
            } else {
                if (left >= 0) {
                    this.say(ModuleChat.body().good("Elytra repaired").text("."));
                }

                this.mendFailures = 0;
                this.task = ElytraAutopilot.Task.NONE;
            }
        }

        private void buy(ClientPlayerEntity player) {
            if (this.verifyUntil > 0) {
                this.verifyPurchase(player);
            } else if (this.purchase != null) {
                Aim.turn(mc, player.getYaw(), 40.0F, 22.0F);
                this.followPurchase();
            } else {
                boolean rockets = this.task == ElytraAutopilot.Task.BUY_ROCKETS;
                Item item = rockets ? Items.FIREWORK_ROCKET : Items.EXPERIENCE_BOTTLE;
                Predicate<ItemStack> kind = rockets ? ElytraAutopilot::buyableRocket : XP;
                int want = (rockets ? eaRocketStacks.get().intValue() : eaXpStacks.get().intValue()) * 64 - count(player, kind);
                long stackCap = AhPurchase.parseMoney(rockets ? eaRocketPrice.get() : eaXpPrice.get());
                if (want > 0 && stackCap > 0L && this.canBuy(item) && freeSlots(player) != 0) {
                    double unitCap = stackCap / 64.0;
                    Predicate<ItemStack> listing = stack -> kind.test(stack) && AhPurchase.unitPrice(stack) <= unitCap;
                    this.purchaseItem = item;
                    this.purchaseBefore = count(player, kind);
                    long limit = AhPurchase.parseMoney(eaTripLimit.get());
                    long left = limit <= 0L ? 0L : Math.max(1L, limit - this.spent);
                    this.say(ModuleChat.body().text("Buying " + want + (rockets ? " rockets" : " XP bottles") + " on the AH."));
                    this.purchase = AhPurchase.startAny(
                        Travel.this, item, rockets ? "Rockets" : "XP Bottles", rockets ? "firework rocket" : "xp bottle stack", listing, want, stackCap, 1000L, left
                    );
                } else {
                    this.task = ElytraAutopilot.Task.NONE;
                }
            }
        }

        private void followPurchase() {
            AhPurchase.Status now = this.purchase.status();
            if (now != AhPurchase.Status.RUNNING || this.taskTicks >= 4800) {
                this.spent = this.spent + this.purchase.spent();
                if (now == AhPurchase.Status.RUNNING) {
                    this.purchase.cancel();
                }

                this.purchase = null;
                if (now != AhPurchase.Status.DONE) {
                    this.buyFails.merge(this.purchaseItem, 1, Integer::sum);
                    this.nextBuy.put(this.purchaseItem, this.tick + 6000);
                    this.say(
                        ModuleChat.body().warn("Could not buy " + (this.purchaseItem == Items.FIREWORK_ROCKET ? "rockets" : "XP bottles")).text(", flying on.")
                    );
                    this.purchaseItem = null;
                    this.task = ElytraAutopilot.Task.NONE;
                } else {
                    this.verifyUntil = this.tick + 60;
                }
            }
        }

        private void verifyPurchase(ClientPlayerEntity player) {
            Predicate<ItemStack> kind = this.purchaseItem == Items.FIREWORK_ROCKET ? ElytraAutopilot::buyableRocket : XP;
            int got = count(player, kind) - this.purchaseBefore;
            if (got > 0 || this.tick >= this.verifyUntil) {
                if (got > 0) {
                    this.say(ModuleChat.body().good("Bought " + got + (this.purchaseItem == Items.FIREWORK_ROCKET ? " rockets" : " XP bottles")).text("."));
                    ShamaAddon.LOG.info("[Elytra Autopilot] bought {} {} (verified), {} spent this trip", new Object[]{got, this.purchaseItem, this.spent});
                } else {
                    this.say(ModuleChat.body().warn("The AH sold it but nothing showed up").text(", trying again later."));
                    this.nextBuy.put(this.purchaseItem, this.tick + 6000);
                }

                this.verifyUntil = 0;
                this.purchaseItem = null;
                this.task = ElytraAutopilot.Task.NONE;
            }
        }

        private boolean canBuy(Item item) {
            boolean on = item == Items.FIREWORK_ROCKET ? eaBuyRockets.get() : eaBuyXp.get();
            if (on && this.tick >= this.nextBuy.getOrDefault(item, 0) && this.buyFails.getOrDefault(item, 0) < 6) {
                long limit = AhPurchase.parseMoney(eaTripLimit.get());
                return limit <= 0L || this.spent < limit;
            } else {
                return false;
            }
        }

        private boolean danger(ClientPlayerEntity player, ClientWorld level) {
            if (player.hurtTime > 0 && player.getHealth() < 14.0F) {
                return true;
            } else {
                Box around = player.getBoundingBox().expand(4.5, 2.0, 4.5);

                for (LivingEntity entity : level.getNonSpectatingEntities(LivingEntity.class, around)) {
                    if (entity instanceof Monster && entity.isAlive() && player.canSee(entity)) {
                        return true;
                    }
                }

                return false;
            }
        }

        private boolean rocketReady(ClientPlayerEntity player) {
            if (this.tick - this.lastRocket < 10 || this.tick < this.eatLockUntil || this.tick < this.rocketHoldUntil || player.isUsingItem()) {
                return false;
            } else {
                return mc.currentScreen != null ? false : hotbarSlot(player, ROCKET) >= 0 || ROCKET.test(player.getOffHandStack());
            }
        }

        private void fire(ClientPlayerEntity player) {
            if (player.isGliding()) {
                Vec3d eye = player.getEyePos();
                BlockHitResult ahead = mc
                    .world
                    .raycast(new RaycastContext(eye, eye.add(player.getRotationVector().multiply(10.0)), ShapeType.COLLIDER, FluidHandling.ANY, player));
                if (ahead.getType() == Type.MISS) {
                    Hand hand;
                    if (ROCKET.test(player.getMainHandStack())) {
                        hand = Hand.MAIN_HAND;
                    } else {
                        if (!ROCKET.test(player.getOffHandStack())) {
                            int slot = hotbarSlot(player, ROCKET);
                            if (slot >= 0) {
                                player.getInventory().setSelectedSlot(slot);
                            }

                            return;
                        }

                        hand = Hand.OFF_HAND;
                    }

                    if (mc.interactionManager.interactItem(player, hand).isAccepted()) {
                        player.swingHand(hand);
                        this.lastRocket = this.tick;
                        this.boostUntil = this.tick + 45;
                        this.rocketsUsed++;
                    }
                }
            }
        }

        private boolean boosting() {
            return this.tick < this.boostUntil;
        }

        private int boostLeft() {
            return Math.max(0, this.boostUntil - this.tick);
        }

        private boolean rocketsAllowed(ClientPlayerEntity player, ClientWorld level, double cruiseAt) {
            if (this.tick >= this.rocketHoldUntil && this.tick >= this.eatLockUntil && count(player, ROCKET) != 0) {
                Vec3d motion = player.getVelocity();
                Vec3d way = motion.horizontalLength() > 0.2 ? new Vec3d(motion.x, 0.0, motion.z).normalize() : Vec3d.fromPolar(0.0F, player.getYaw());
                Vec3d ahead = player.getEntityPos().add(way.multiply(110.0));
                return level.getChunkManager().isChunkLoaded(MathHelper.floor(ahead.x) >> 4, MathHelper.floor(ahead.z) >> 4) || player.getY() < cruiseAt - 50.0;
            } else {
                return false;
            }
        }

        private static double rocketCost(ClientPlayerEntity player) {
            int left = count(player, ROCKET);
            return left < 12 ? 140.0 : (left < 32 ? 95.0 : 70.0);
        }

        private ElytraFlight.Terrain terrain(ClientWorld level) {
            return new ElytraFlight.Terrain(level, (level.getRegistryKey() == World.END ? 185.0 : 262.0) - 14.0);
        }

        private static double floor(ClientWorld level) {
            return level.getRegistryKey() == World.END ? 35.0 : level.getBottomY();
        }

        private static double surfaceAt(ClientWorld level, double x, double z) {
            int bx = MathHelper.floor(x);
            int bz = MathHelper.floor(z);
            if (!level.getChunkManager().isChunkLoaded(bx >> 4, bz >> 4)) {
                return level.getRegistryKey() == World.END ? 60.0 : 68.0;
            } else {
                return level.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING, bx, bz);
            }
        }

        private double cruiseAltitude(ClientWorld level, double distance) {
            double surface = surfaceAt(level, this.destX, this.destZ);
            double lowest = level.getRegistryKey() == World.END ? 150.0 : 140.0;
            double wanted = surface + 14.0 + Math.max(0.0, distance - 45.0) * 0.095 + 30.0;
            return Math.max(lowest, Math.min(eaAltitude.get().floatValue() + this.altitudeBump, wanted));
        }

        private double descentStart(ClientWorld level, ClientPlayerEntity player) {
            double surface = surfaceAt(level, this.destX, this.destZ);
            return 45.0 + Math.max(0.0, player.getY() - surface - 14.0) / 0.095 + 60.0;
        }

        private double terrainAhead(ClientPlayerEntity player, ElytraFlight.Terrain terrain, double distance) {
            float yaw = ElytraFlight.bearing(player.getX(), player.getZ(), this.destX, this.destZ);
            Vec3d way = Vec3d.fromPolar(0.0F, yaw);
            Vec3d side = Vec3d.fromPolar(0.0F, yaw + 90.0F);
            double length = Math.min(320.0, distance + 24.0);
            double top = 0.0;

            for (double along = 0.0; along <= length; along += 4.0) {
                for (int offset = -8; offset <= 8; offset += 8) {
                    double x = player.getX() + way.x * along + side.x * offset;
                    double z = player.getZ() + way.z * along + side.z * offset;
                    if (terrain.known(MathHelper.floor(x), MathHelper.floor(z)) || !(along > 200.0)) {
                        top = Math.max(top, terrain.surface(x, z));
                    }
                }
            }

            return top;
        }

        private static boolean clearAround(ClientPlayerEntity player, ElytraFlight.Terrain terrain) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (terrain.surface(player.getX() + dx, player.getZ() + dz) > player.getY()) {
                        return false;
                    }
                }
            }

            return true;
        }

        private void newJitter() {
            ThreadLocalRandom random = ThreadLocalRandom.current();
            this.bandJitter = (float)random.nextDouble(-8.0, 8.0);
            this.glideJitter = (float)random.nextDouble(-1.0, 1.0);
        }

        private static boolean plainRocket(ItemStack stack) {
            if (!stack.isOf(Items.FIREWORK_ROCKET)) {
                return false;
            } else {
                FireworksComponent fireworks = stack.get(DataComponentTypes.FIREWORKS);
                return fireworks == null || fireworks.comp_2392().isEmpty();
            }
        }

        private static boolean buyableRocket(ItemStack stack) {
            FireworksComponent fireworks = stack.get(DataComponentTypes.FIREWORKS);
            return plainRocket(stack) && fireworks != null && fireworks.comp_2391() == 3;
        }

        private static ItemStack chest(ClientPlayerEntity player) {
            return player.getEquippedStack(EquipmentSlot.CHEST);
        }

        private static int durability(ItemStack stack) {
            return stack.isOf(Items.ELYTRA) ? stack.getMaxDamage() - stack.getDamage() : -1;
        }

        private static boolean usable(ItemStack stack) {
            return durability(stack) > 1;
        }

        private static boolean mends(ItemStack stack) {
            return level(stack, Enchantments.MENDING) > 0;
        }

        private static int level(ItemStack stack, RegistryKey<Enchantment> enchantment) {
            for (Entry<RegistryEntry<Enchantment>> entry : stack.getEnchantments().getEnchantmentEntries()) {
                if (((RegistryEntry)entry.getKey()).matchesKey(enchantment)) {
                    return entry.getIntValue();
                }
            }

            return 0;
        }

        private static int mendThreshold(ItemStack chest) {
            int unbreaking = level(chest, Enchantments.UNBREAKING);
            int max = chest.getMaxDamage();
            if (unbreaking >= 3) {
                return Math.max(50, (int)(max * 0.15));
            } else {
                return unbreaking >= 1 ? Math.max(80, (int)(max * 0.2)) : Math.max(110, (int)(max * 0.27));
            }
        }

        private boolean canMend(ClientPlayerEntity player) {
            ItemStack chest = chest(player);
            return eaMend.get() && mends(chest) && this.mendFailures < 3 && (count(player, XP) > 0 || this.canBuy(Items.EXPERIENCE_BOTTLE));
        }

        private static int spare(ClientPlayerEntity player) {
            int worn = Math.max(0, durability(chest(player)));
            PlayerInventory inventory = player.getInventory();
            int best = -1;
            int bestLeft = worn + 40;

            for (int i = 0; i < 36; i++) {
                int left = durability(inventory.getStack(i));
                if (left > bestLeft) {
                    best = i;
                    bestLeft = left;
                }
            }

            return best;
        }

        private static int count(ClientPlayerEntity player, Predicate<ItemStack> want) {
            int total = want.test(player.getOffHandStack()) ? player.getOffHandStack().getCount() : 0;
            PlayerInventory inventory = player.getInventory();

            for (int i = 0; i < 36; i++) {
                ItemStack stack = inventory.getStack(i);
                if (want.test(stack)) {
                    total += stack.getCount();
                }
            }

            return total;
        }

        private static int hotbarSlot(ClientPlayerEntity player, Predicate<ItemStack> want) {
            PlayerInventory inventory = player.getInventory();
            if (want.test(inventory.getStack(inventory.getSelectedSlot()))) {
                return inventory.getSelectedSlot();
            } else {
                for (int i = 0; i < 9; i++) {
                    if (want.test(inventory.getStack(i))) {
                        return i;
                    }
                }

                return -1;
            }
        }

        private static boolean inHotbar(ClientPlayerEntity player, Predicate<ItemStack> want) {
            return hotbarSlot(player, want) >= 0 || want.test(player.getOffHandStack());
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

        private void finish(boolean arrived, String reason) {
            ClientPlayerEntity player = mc.player;
            if (!arrived && player != null && player.isGliding() && this.job != ElytraAutopilot.Job.STOP) {
                this.job = ElytraAutopilot.Job.STOP;
                this.stopReason = reason;
                this.spot = null;
                this.spotSearches = 0;
                this.say(ModuleChat.body().warn("Landing to stop").text(" (" + reason + ")."));
                this.go(ElytraAutopilot.State.DESCEND);
            } else {
                long minutes = (System.currentTimeMillis() - this.startedAt) / 60000L;
                String summary = (arrived ? "Arrived" : "Stopped: " + reason)
                    + " after "
                    + Math.round(this.flown)
                    + " blocks in "
                    + minutes
                    + " min, "
                    + this.rocketsUsed
                    + " rockets"
                    + (this.pitStops > 0 ? ", " + this.pitStops + " pit stops" : "")
                    + (this.spent > 0L ? ", $" + AhPurchase.money(this.spent) + " spent" : "")
                    + ".";
                if (arrived) {
                    this.say(ModuleChat.body().good(summary));
                } else {
                    this.say(ModuleChat.body().warn(summary));
                }

                ShamaAddon.LOG.info("[Elytra Autopilot] {}", summary);
                Travel.this.toggle();
                if (eaDisconnect.get() && mc.getNetworkHandler() != null && !mc.isConnectedToLocalServer()) {
                    AutoReconnect reconnect = Modules.get().get(AutoReconnect.class);
                    if (reconnect != null && reconnect.isActive()) {
                        reconnect.toggle();
                    }

                    mc.getNetworkHandler().getConnection().disconnect(Text.literal("[Elytra Autopilot] " + summary));
                }
            }
        }

        private void showStatus(ClientPlayerEntity player) {
            double distance = this.distance(player);
            long eta = Math.round(distance / 27.0);

            String what = switch (this.state) {
                case PREPARE -> "getting ready";
                case TAKEOFF -> "taking off";
                case CLIMB -> "climbing";
                case CRUISE -> this.climbing ? "climbing" : "gliding";
                case DESCEND -> this.spiralling ? "circling down" : "gliding down";
                case LAND -> "landing";
                case SERVICE -> "pit stop";
            };
            ModuleChat.actionBar(Travel.this,
                ModuleChat.body()
                    .text(
                        String.format(
                            Locale.ROOT,
                            "%,d blocks, ~%d:%02d, %d rockets, elytra %d, %s",
                            Math.round(distance),
                            eta / 60L,
                            eta % 60L,
                            count(player, ROCKET),
                            Math.max(0, durability(chest(player))),
                            what
                        )
                    )
            );
        }

        private double distance(ClientPlayerEntity player) {
            return Math.hypot(player.getX() - this.destX, player.getZ() - this.destZ);
        }

        private void say(ModuleChat.Body body) {
            ModuleChat.send(Travel.this, body);
        }

        static double[] parseTarget(String raw) {
            if (raw == null) {
                return null;
            } else {
                String text = raw.toLowerCase(Locale.ROOT).replaceAll("[xyz]\\s*[:=]", " ").replaceAll("[,;/|()\\[\\]]", " ").trim();
                if (text.isEmpty()) {
                    return null;
                } else {
                    String[] parts = text.split("\\s+");
                    if (parts.length >= 2 && parts.length <= 3) {
                        double[] values = new double[parts.length];

                        for (int i = 0; i < parts.length; i++) {
                            String part = parts[i];
                            double scale = 1.0;
                            if (part.endsWith("k")) {
                                scale = 1000.0;
                                part = part.substring(0, part.length() - 1);
                            }

                            try {
                                values[i] = Double.parseDouble(part) * scale;
                            } catch (NumberFormatException var9) {
                                return null;
                            }

                            if (!Double.isFinite(values[i]) || Math.abs(values[i]) > 3.0E7) {
                                return null;
                            }
                        }

                        return parts.length == 2 ? new double[]{values[0], values[1]} : new double[]{values[0], values[2]};
                    } else {
                        return null;
                    }
                }
            }
        }
        private static enum Job {
            ARRIVE,
            SERVICE,
            STOP;
        }
        private static enum State {
            PREPARE,
            TAKEOFF,
            CLIMB,
            CRUISE,
            DESCEND,
            LAND,
            SERVICE;
        }
        private static enum Task {
            NONE,
            EAT,
            SWAP,
            MEND,
            BUY_ROCKETS,
            BUY_XP;
        }
    }
}
