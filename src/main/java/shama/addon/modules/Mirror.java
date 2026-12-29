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
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.block.AbstractRailBlock;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.AbstractHorseEntity;
import net.minecraft.entity.passive.CamelEntity;
import net.minecraft.entity.passive.HappyGhastEntity;
import net.minecraft.entity.passive.LlamaEntity;
import net.minecraft.entity.passive.PigEntity;
import net.minecraft.entity.passive.StriderEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.FireworkRocketEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.entity.vehicle.MinecartEntity;
import net.minecraft.item.BoatItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import shama.addon.mixin.EntityPassengerInvoker;
import shama.addon.util.BaritoneBridge;
import shama.addon.util.Chat;
import shama.addon.util.MirrorReplay;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Mirror — copy another player, so a teammate can take you somewhere while you are away.
 *
 * Mirror stays with them and does what they do: walks where they walked, jumps when they jump,
 * sneaks when they sneak, looks where they look, flies when they fly — taking off with the elytra
 * and firing a rocket when they fire one — throws an ender pearl where they threw one, and gets on
 * and off boats, minecarts, horses, camels, pigs, striders and happy ghasts when they do. With a
 * free seat in theirs you ride with them; otherwise you take a free one of the same kind, or put down
 * your own boat or minecart, drive it along their path, and pick it back up if they pick up theirs.
 * Shadow does all of it a set time behind them. Both follow the path they actually took rather than
 * a straight line, so a ledge or lava pool they went around is gone around by you too.
 *
 * Everything is done with your own keys, your own view and your own items, the way you would do it
 * yourself: nothing is sent that a player could not send, and nothing is done that the player you
 * are copying did not do. When they are too far off to copy directly, Baritone walks you back to
 * them — only walks: while mirror++ is on it is not allowed to break or place blocks, bucket-drop
 * or parkour-jump, and its own settings are put back when you stop.
 * Pressing a movement key yourself pauses the copying until you let go.
 *
 * Start it with .mirror <player> or .shadow <player> [seconds]; .mirror stop or .shadow stop ends it.
 */
public class Mirror extends Module {
    public enum Mode { Mirror, Shadow }

    /** What someone is riding, as far as copying it goes. */
    private enum Ride { NONE, BOAT, MINECART, HORSE, CAMEL, LLAMA, PIG, STRIDER, GHAST, OTHER }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgMove = settings.createGroup("Moving");
    private final SettingGroup sgFly = settings.createGroup("Flying");
    private final SettingGroup sgRide = settings.createGroup("Vehicles");

    public final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode").description("Mirror stays with the player and copies them as they go. Shadow copies them a set time behind, along the exact path they took.")
        .defaultValue(Mode.Mirror).build());
    public final Setting<String> target = sgGeneral.add(new StringSetting.Builder()
        .name("player").description("Who to copy. Set by .mirror <player> and .shadow <player>.")
        .defaultValue("").build());
    public final Setting<Double> delay = sgGeneral.add(new DoubleSetting.Builder()
        .name("delay").description("How far behind them Shadow follows, in seconds of their path.")
        .defaultValue(1.0).min(0.1).max(30).sliderRange(0.2, 10).decimalPlaces(1).visible(() -> mode.get() == Mode.Shadow).build());
    private final Setting<Boolean> pauseOnInput = sgGeneral.add(new BoolSetting.Builder()
        .name("pause-when-you-move").description("Pressing a movement key yourself pauses the copying until you let go, so you can always take back control.")
        .defaultValue(true).build());
    private final Setting<Integer> lostAfter = sgGeneral.add(new IntSetting.Builder()
        .name("lost-after").description("Seconds the player can be out of sight before copying stops. Until then you carry on along their path to where they were last seen.")
        .defaultValue(30).range(5, 600).sliderRange(10, 120).build());

    private final Setting<Boolean> useBaritone = sgMove.add(new BoolSetting.Builder()
        .name("baritone-catch-up").description("When the spot you are copying is further away than catch-up-distance, let Baritone walk you to it, around walls and obstacles. It only walks: no breaking or placing blocks, no bucket drops, no parkour jumps, and your own Baritone settings come back when you stop. Off, you head for their path and walk it the whole way.")
        .defaultValue(true).build());
    private final Setting<Integer> catchUp = sgMove.add(new IntSetting.Builder()
        .name("catch-up-distance").description("How far away the spot you are copying can be before Baritone takes over to get you there. Within two blocks, direct movement fine-aligns to the same position before copying.")
        .defaultValue(3).range(3, 64).sliderRange(3, 32).visible(useBaritone::get).build());
    private final Setting<Boolean> copyLook = sgMove.add(new BoolSetting.Builder()
        .name("copy-look").description("Look where they looked when you are with them, moving sideways or backwards as needed like you would yourself. Off, you look where you are walking.")
        .defaultValue(true).build());
    private final Setting<Integer> turnSpeed = sgMove.add(new IntSetting.Builder()
        .name("turn-speed").description("The most your view turns in one tick, in degrees. Lower looks calmer; higher keeps up with sharp turns.")
        .defaultValue(30).range(5, 90).sliderRange(10, 60).build());
    private final Setting<Boolean> pearls = sgMove.add(new BoolSetting.Builder()
        .name("copy-pearls").description("Throw an ender pearl where they threw one, aimed the way they aimed, from your offhand or hotbar, then wait for it to land. Only ever when they did; with no pearls you make your own way to where they landed.")
        .defaultValue(true).build());

    private final Setting<Boolean> elytra = sgFly.add(new BoolSetting.Builder()
        .name("elytra").description("Fly when they fly: jump and open your elytra where they took off, and steer along their flight path. Needs an elytra on; without one Baritone walks underneath them.")
        .defaultValue(true).build());
    private final Setting<Boolean> rockets = sgFly.add(new BoolSetting.Builder()
        .name("copy-rockets").description("Fire a rocket where they fired one, from your offhand or hotbar, switching back afterwards. Only ever when they did.")
        .defaultValue(true).visible(elytra::get).build());

    private final Setting<Boolean> vehicles = sgRide.add(new BoolSetting.Builder()
        .name("copy-vehicles").description("Get on when they get on a boat, minecart, horse, donkey, mule, camel, pig, strider or happy ghast, and off when they get off. With a free seat in theirs you ride with them; otherwise you take a free one of the same kind and drive it along their path. Horses need to be tame and saddled, pigs and striders need their stick in your hotbar, happy ghasts a harness.")
        .defaultValue(true).build());
    private final Setting<Integer> vehicleRange = sgRide.add(new IntSetting.Builder()
        .name("vehicle-range").description("How far from you (Mirror) or from where they got on (Shadow) to look for a free one of the kind they are on.")
        .defaultValue(8).range(2, 32).sliderRange(2, 16).visible(vehicles::get).build());
    private final Setting<Boolean> placeRides = sgRide.add(new BoolSetting.Builder()
        .name("place-boats-and-carts").description("When they take a boat or a minecart and there is no free one near you, put down one of yours from the hotbar: a boat on the water, or ice, nearest their path; a minecart on the nearest rail.")
        .defaultValue(true).visible(vehicles::get).build());
    private final Setting<Boolean> pickUp = sgRide.add(new BoolSetting.Builder()
        .name("pick-up-after").description("When they break their boat or minecart after getting off, to take it with them, break the one mirror++ put down for you and pick it up. It never touches any other.")
        .defaultValue(true).visible(() -> vehicles.get() && placeRides.get()).build());

    public Mirror() {
        super(shama.addon.ShamaAddon.MOVEMENT, "mirror++",
            "Copy another player — with them, or a set time behind along their path — walking, jumping, sneaking, flying, pearling and getting on and off boats, minecarts and mounts with them. Start with .mirror <player> or .shadow <player> [seconds].");
    }

    // ---------------------------------------------------------------- what they did, tick by tick

    /**
     * One tick of them: where they were and how, whether a rocket or pearl of theirs appeared, what
     * they were riding, and whether they had just broken the boat or minecart they got off.
     */
    private record Sample(double x, double y, double z, float yaw, float pitch, boolean sneak, boolean sprint,
                          boolean glide, boolean ground, boolean rocket, boolean pearl, Ride ride,
                          boolean tookRide, MirrorReplay.Movement movement, Hand swing, long tick) {}

    private final List<Sample> trail = new ArrayList<>();
    private final Set<Integer> seenProjectiles = new HashSet<>();
    private int pointer, pearlScan = -1;
    private long tick, lastSeenTick, lastGoalTick = -100;
    private long lastRocketUsedTick = -100, consumedRocketTick = -1;
    private long lastPearlUsedTick = -100, consumedPearlTick = -1, pearlAimSince = -1, pearlWaitUntil = -1;
    private Vec3d pearlFrom;
    private boolean baritoneOn, jumpToggle, acquired, aligned;
    private long lastActionTick = -1;
    private boolean previousSwing;
    private int previousSwingTicks;
    private int lastGoalX = Integer.MIN_VALUE, lastGoalY, lastGoalZ;
    private PlayerEntity followed;
    private ClientWorld lastWorld;

    // their rides
    private Entity theirLastRide, theirLeftRide;
    private long theirLeftTick;
    // yours
    private long mountingSince = -1, mountRetryAt = -1, lastMountTry = -100;
    private int placedRideId = -1, placeTries;
    private long placeTick = -100, lastPlaceTry = -100;
    private Vec3d placeAim, placedRidePos, dropPos;
    private long takingSince = -1, takingFor = -1, consumedTakeTick = -1, dropSince = -1;
    private boolean stickSwapped;
    private int horseJumpHold;
    private long horseJumpReady;

    @Override
    public void onActivate() {
        trail.clear(); seenProjectiles.clear();
        pointer = 0; pearlScan = -1; tick = 0; lastSeenTick = 0; lastGoalTick = -100;
        lastRocketUsedTick = -100; consumedRocketTick = -1;
        lastPearlUsedTick = -100; consumedPearlTick = -1; pearlAimSince = -1; pearlWaitUntil = -1; pearlFrom = null;
        baritoneOn = false; acquired = false; aligned = false; previousSwing = false; previousSwingTicks = 0; jumpToggle = false; lastActionTick = -1; followed = null; lastGoalX = Integer.MIN_VALUE; lastWorld = mc.world;
        forgetRides();
        if (target.get().isBlank()) {
            Chat.error("[mirror] No player set. Use .mirror <player> or .shadow <player>.");
            toggle();
        }
    }

    private void forgetRides() {
        theirLastRide = null; theirLeftRide = null;
        mountingSince = -1; mountRetryAt = -1; lastMountTry = -100;
        placedRideId = -1; placeTries = 0; placeTick = -100; lastPlaceTry = -100;
        placeAim = null; placedRidePos = null; dropPos = null;
        takingSince = -1; takingFor = -1; consumedTakeTick = -1; dropSince = -1;
        horseJumpHold = 0; horseJumpReady = 0;
    }

    @Override
    public void onDeactivate() {
        if (baritoneOn && BaritoneUtils.IS_AVAILABLE) BaritoneBridge.stopFollowing();
        if (BaritoneUtils.IS_AVAILABLE) BaritoneBridge.restoreWalkOnly();
        baritoneOn = false;
        if (stickSwapped) { InvUtils.swapBack(); stickSwapped = false; }
        handBackKeys();
        trail.clear();
    }

    @EventHandler
    private void onLeave(GameLeftEvent event) { if (isActive()) toggle(); }

    @Override
    public String getInfoString() { return target.get().isBlank() ? null : mode.get().name() + " " + target.get(); }

    /** Start copying someone. Used by the commands. */
    public void copy(String name, Mode m, Double seconds) {
        target.set(name);
        mode.set(m);
        if (seconds != null) delay.set(seconds);
        if (isActive()) toggle();
        toggle();
    }

    // ---------------------------------------------------------------- keys and view

    private KeyBinding[] moveKeys() {
        return new KeyBinding[]{mc.options.forwardKey, mc.options.backKey, mc.options.leftKey,
            mc.options.rightKey, mc.options.jumpKey, mc.options.sneakKey};
    }

    /** Physically held right now, read from the keyboard rather than the game's own state. */
    private boolean held(KeyBinding kb) {
        try {
            InputUtil.Key key = InputUtil.fromTranslationKey(kb.getBoundKeyTranslationKey());
            long h = mc.getWindow().getHandle();
            if (key.getCategory() == InputUtil.Type.MOUSE)
                return org.lwjgl.glfw.GLFW.glfwGetMouseButton(h, key.getCode()) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
            return org.lwjgl.glfw.GLFW.glfwGetKey(h, key.getCode()) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
        } catch (Throwable t) { return false; }
    }

    private boolean youAreMoving() {
        if (mc.currentScreen != null) return false;
        for (KeyBinding k : moveKeys()) if (held(k)) return true;
        return false;
    }

    /** Give every key back in whatever state you are physically holding it. */
    private void handBackKeys() {
        if (mc.options == null) return;
        for (KeyBinding k : moveKeys()) k.setPressed(mc.currentScreen == null && held(k));
    }

    private void keys(boolean f, boolean b, boolean l, boolean r, boolean jump, boolean sneak) {
        mc.options.forwardKey.setPressed(f);
        mc.options.backKey.setPressed(b);
        mc.options.leftKey.setPressed(l);
        mc.options.rightKey.setPressed(r);
        mc.options.jumpKey.setPressed(jump);
        mc.options.sneakKey.setPressed(sneak);
    }

    private void still() { keys(false, false, false, false, false, false); }

    /** Turn your view toward a direction, no faster than turn-speed a tick. */
    private void turnTo(float yaw, float pitch) {
        float max = turnSpeed.get();
        float dy = MathHelper.wrapDegrees(yaw - mc.player.getYaw());
        float dp = pitch - mc.player.getPitch();
        mc.player.setYaw(mc.player.getYaw() + MathHelper.clamp(dy, -max, max));
        mc.player.setPitch(MathHelper.clamp(mc.player.getPitch() + MathHelper.clamp(dp, -max, max), -90, 90));
    }

    /** Turn toward a point; true once you are looking at it, within this many degrees. */
    private boolean face(Vec3d p, float within) {
        Vec3d eye = mc.player.getEyePos();
        double dx = p.x - eye.x, dy = p.y - eye.y, dz = p.z - eye.z;
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        turnTo(yaw, pitch);
        return Math.abs(MathHelper.wrapDegrees(yaw - mc.player.getYaw())) <= within
            && Math.abs(pitch - mc.player.getPitch()) <= within;
    }

    // ---------------------------------------------------------------- watching them

    private PlayerEntity findTarget() {
        if (followed != null && !followed.isRemoved() && followed.getEntityWorld() == mc.world) return followed;
        followed = null;
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player) continue;
            if (p.getName().getString().equalsIgnoreCase(target.get())) { followed = p; break; }
        }
        return followed;
    }

    /** Rockets and pearls that have just appeared and belong to them. Yours never count. */
    private boolean[] projectiles(PlayerEntity p) {
        boolean rocket = false, pearl = false;
        for (Entity e : mc.world.getEntities()) {
            boolean isRocket = e instanceof FireworkRocketEntity, isPearl = e instanceof EnderPearlEntity;
            if ((!isRocket && !isPearl) || e.age > 3 || !seenProjectiles.add(e.getId())) continue;
            Entity owner = ((ProjectileEntity) e).getOwner();
            if (owner == mc.player) continue;
            boolean theirs = owner != null ? owner == p
                // owner not known: theirs if it is on them and nearer them than you
                : e.squaredDistanceTo(p) < 2.5 * 2.5 && e.squaredDistanceTo(p) < e.squaredDistanceTo(mc.player)
                  && tick - (isRocket ? lastRocketUsedTick : lastPearlUsedTick) > 20;
            if (!theirs) continue;
            if (isRocket) rocket = true; else pearl = true;
        }
        if (seenProjectiles.size() > 512) seenProjectiles.clear();
        return new boolean[]{rocket, pearl};
    }

    private static Ride rideOf(Entity e) {
        if (e == null) return Ride.NONE;
        if (e instanceof AbstractBoatEntity) return Ride.BOAT;
        if (e instanceof MinecartEntity) return Ride.MINECART;
        if (e instanceof CamelEntity) return Ride.CAMEL;
        if (e instanceof LlamaEntity) return Ride.LLAMA;
        if (e instanceof AbstractHorseEntity) return Ride.HORSE;
        if (e instanceof PigEntity) return Ride.PIG;
        if (e instanceof StriderEntity) return Ride.STRIDER;
        if (e instanceof HappyGhastEntity) return Ride.GHAST;
        return Ride.OTHER;
    }

    /** Whether they have just broken the boat or minecart they got off, to take it with them. */
    private boolean tookTheirRide(PlayerEntity t, Entity riding) {
        if (theirLastRide != null && riding != theirLastRide
            && (theirLastRide instanceof AbstractBoatEntity || theirLastRide instanceof MinecartEntity)) {
            theirLeftRide = theirLastRide;
            theirLeftTick = tick;
        }
        theirLastRide = riding;
        if (theirLeftRide == null) return false;
        if (riding == theirLeftRide || tick - theirLeftTick > 100) { theirLeftRide = null; return false; }
        if (!theirLeftRide.isRemoved()) return false;
        boolean took = t.squaredDistanceTo(theirLeftRide) < 6 * 6;
        theirLeftRide = null;
        return took;
    }

    /** Spot the boat or minecart you have just put down, so it is the one you get on and pick up. */
    private void notePlacedRide() {
        if (placeAim == null) return;
        if (tick - placeTick > 20) { placeAim = null; return; }
        for (Entity e : mc.world.getEntities()) {
            if ((e instanceof AbstractBoatEntity || e instanceof MinecartEntity) && e.age < 20 && !e.hasPassengers()
                && e.squaredDistanceTo(placeAim) < 2.5 * 2.5) {
                placedRideId = e.getId();
                placeAim = null;
                return;
            }
        }
    }

    // ---------------------------------------------------------------- each tick

    @EventHandler(priority = EventPriority.LOWEST)
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;
        tick++;

        // through a portal: the old path is in another dimension
        if (mc.world != lastWorld) {
            lastWorld = mc.world;
            trail.clear(); seenProjectiles.clear(); pointer = 0; pearlScan = -1; followed = null;
            forgetRides();
            acquired = false; aligned = false; previousSwing = false; previousSwingTicks = 0; lastActionTick = -1;
            stopBaritone();
        }

        PlayerEntity t = findTarget();
        if (t != null) {
            lastSeenTick = tick;
            boolean[] shot = projectiles(t);
            Entity riding = t.getVehicle();
            Sample prev = trail.isEmpty() ? null : trail.get(trail.size() - 1);
            boolean consecutive = prev != null && prev.tick() == tick - 1;
            double dx = consecutive ? t.getX() - prev.x() : 0;
            double dy = consecutive ? t.getY() - prev.y() : 0;
            double dz = consecutive ? t.getZ() - prev.z() : 0;
            // Teleports and reacquisition are not keyboard movement.
            if (dx * dx + dy * dy + dz * dz > 9) dx = dy = dz = 0;
            var movement = MirrorReplay.movement(dx, dz, dy, t.getYaw(), consecutive && prev.ground(),
                t.isOnGround(), t.isTouchingWater());
            Hand swing = consecutive && t.handSwinging && (!previousSwing || t.handSwingTicks < previousSwingTicks)
                ? t.preferredHand : null;
            previousSwing = t.handSwinging;
            previousSwingTicks = t.handSwingTicks;
            trail.add(new Sample(t.getX(), t.getY(), t.getZ(), t.getYaw(), t.getPitch(), t.isSneaking(), t.isSprinting(),
                t.isGliding(), t.isOnGround(), shot[0], shot[1], rideOf(riding), tookTheirRide(t, riding), movement, swing, tick));
            if (trail.size() > 6000) {
                trail.subList(0, 2000).clear();
                pointer = Math.max(0, pointer - 2000);
                pearlScan = Math.max(-1, pearlScan - 2000);
            }
        } else if (tick - lastSeenTick > lostAfter.get() * 20L) {
            Chat.warning("[mirror] Lost %s for %d seconds; stopped.", target.get(), lostAfter.get());
            toggle();
            return;
        }
        notePlacedRide();
        if (trail.isEmpty()) return;

        // you are steering yourself: stand aside until you let go
        if (pauseOnInput.get() && youAreMoving()) {
            acquired = false;
            aligned = false;
            stopBaritone();
            handBackKeys();
            return;
        }

        replay();
    }

    /** Navigation uses the live position for Mirror, delayed position for Shadow. Actions always
     * use the time-selected sample, never the nearest waypoint or an undelayed future sample. */
    private void replay() {
        boolean mirror = mode.get() == Mode.Mirror;
        long cutoff = tick - Math.round((mirror ? 0 : delay.get()) * 20);
        int index = MirrorReplay.atOrBefore(trail.size(), i -> trail.get(i).tick(), cutoff);
        if (!mirror && index < 0) { stopBaritone(); still(); return; }
        Sample action = index < 0 ? null : trail.get(index);
        Sample goal = mirror ? trail.get(trail.size() - 1) : action;
        pointer = Math.max(0, index);
        // Finish a pearl already thrown before considering a new walking goal.
        if (pearlWaitUntil > tick && pearlFrom != null && mc.player.squaredDistanceTo(pearlFrom) < 9) {
            stopBaritone(); still(); return;
        }
        pearlWaitUntil = -1;
        double distance = Math.sqrt(dist2(goal));
        boolean canWalk = !mc.player.hasVehicle() && !mc.player.isGliding() && !(goal.glide() && canFly());
        boolean walkingUnder = goal.glide() && !canFly();
        if (walkingUnder) distance = Math.hypot(goal.x() - mc.player.getX(), goal.z() - mc.player.getZ());
        // Give Baritone exclusive movement ownership until arrival. No old actions during catch-up.
        if (canWalk && MirrorReplay.catchUp(!acquired || baritoneOn, distance, catchUp.get())) {
            acquired = false;
            aligned = false;
            if (action != null) skipActions(action);
            if (useBaritone.get() && BaritoneUtils.IS_AVAILABLE && baritoneTo(MathHelper.floor(goal.x()),
                MathHelper.floor(goal.y()), MathHelper.floor(goal.z()), walkingUnder)) return;
            stopBaritone();
            walk(goal.x(), goal.y(), goal.z(), null);
            return;
        }
        if (!acquired) {
            acquired = true;
            if (action != null) skipActionsBefore(action);
        }
        stopBaritone();
        // A delayed stream must be filled, and a lost player must not cause an endless replay.
        if (action == null || action.tick() != cutoff) { still(); mc.player.setSprinting(false); return; }
        drive(goal, action);
    }

    private void skipActions(Sample action) {
        consumedRocketTick = consumedPearlTick = consumedTakeTick = lastActionTick = action.tick();
        pearlScan = pointer;
    }

    private void skipActionsBefore(Sample action) {
        consumedRocketTick = Math.max(consumedRocketTick, action.tick() - 1);
        consumedPearlTick = Math.max(consumedPearlTick, action.tick() - 1);
        consumedTakeTick = Math.max(consumedTakeTick, action.tick() - 1);
        pearlScan = Math.max(pearlScan, pointer - 1);
    }

    /** Elytra on and flying allowed. */
    private boolean canFly() {
        return elytra.get() && LivingEntity.canGlideWith(mc.player.getEquippedStack(EquipmentSlot.CHEST), EquipmentSlot.CHEST);
    }

    private double dist2(Sample s) {
        double dx = s.x() - mc.player.getX(), dy = s.y() - mc.player.getY(), dz = s.z() - mc.player.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    private void drive(Sample goal, Sample action) {
        // Getting on, driving, and getting off use the same time-selected action for both modes.
        Entity mine = mc.player.getVehicle();
        Ride want = action.ride();
        if (mine != null || (vehicles.get() && want != Ride.NONE)) {
            aligned = false;
            if (ride(goal, want, mine)) return;
        } else {
            mountingSince = -1;
            placeTries = 0;
        }
        if (mine == null && stickSwapped) { InvUtils.swapBack(); stickSwapped = false; }

        if (takeBackRide()) return;
        if (throwPearl()) return;

        double dx = goal.x() - mc.player.getX(), dy = goal.y() - mc.player.getY(), dz = goal.z() - mc.player.getZ();
        boolean gliding = mc.player.isGliding();
        boolean canFly = canFly();

        // a rocket they fired at this point of their path: fire one too
        if (rockets.get() && canFly && gliding) {
            for (int i = Math.max(0, pointer - 5); i <= pointer; i++) {
                Sample s = trail.get(i);
                if (s.rocket() && s.tick() > consumedRocketTick) { consumedRocketTick = s.tick(); fireRocket(); break; }
            }
        }

        // flying
        if (canFly && (action.glide() || gliding)) {
            aligned = false;
            if (!gliding) {
                // on the ground, jump; in the air, tap jump again to open the elytra
                if (mc.player.isOnGround()) keys(false, false, false, false, true, false);
                else { jumpToggle = !jumpToggle; keys(false, false, false, false, jumpToggle, false); }
                turnTo(action.yaw(), action.pitch());
                return;
            }
            still();
            // steer at the point you are copying; when that is where they are now, a little ahead of them
            double ax = dx, ay = dy, az = dz;
            if (mode.get() == Mode.Mirror && pointer == trail.size() - 1 && followed != null) {
                Vec3d v = followed.getVelocity();
                ax += v.x * 6; ay += v.y * 6; az += v.z * 6;
            }
            double h = Math.sqrt(ax * ax + az * az);
            float yaw = h < 0.5 ? goal.yaw() : (float) (Math.toDegrees(Math.atan2(az, ax)) - 90.0);
            // hold the pitch they held at that point, corrected a little toward the point itself,
            // so you glide like they glided instead of climbing where they had a rocket and you do not
            float aim = (float) -Math.toDegrees(Math.atan2(ay, Math.max(0.1, h)));
            float pitch = action.pitch() + MathHelper.clamp(aim - action.pitch(), -15f, 15f);
            turnTo(yaw, MathHelper.clamp(pitch, -90f, 90f));
            return;
        }

        // Baritone brought us nearby; now converge on the exact sampled position using ordinary
        // movement (not teleportation). Keep correcting drift instead of preserving a fixed offset.
        boolean onGround = mc.player.isOnGround();
        boolean compareHeight = onGround && action.ground() && !action.glide();
        boolean correcting = MirrorReplay.needsAlignment(aligned, dx, dy, dz, compareHeight);
        aligned = !correcting;
        var movement = action.movement();
        if (!copyLook.get()) { walk(goal.x(), goal.y(), goal.z(), action); return; }
        mc.player.setYaw(action.yaw()); mc.player.setPitch(action.pitch());
        if (correcting) {
            // Move towards the sampled position while retaining the copied look, sneak and jump.
            // At tiny horizontal error, do not jitter sideways while climbing/landing.
            double horizontal = Math.hypot(dx, dz);
            var correction = MirrorReplay.movement(horizontal > 0.12 ? dx : 0,
                horizontal > 0.12 ? dz : 0, 0, action.yaw(), false, false, false);
            boolean jump = movement.jump() || (onGround && dy > 0.35 && (horizontal > 0.12 || action.ground()))
                || (mc.player.isTouchingWater() && dy > 0.12);
            keys(correction.forward(), correction.back(), correction.left(), correction.right(), jump, action.sneak());
            mc.player.setSprinting(!action.sneak() && correction.forward() && (action.sprint() || horizontal > 0.7));
        } else {
            keys(movement.forward(), movement.back(), movement.left(), movement.right(), movement.jump(), action.sneak());
            mc.player.setSprinting(action.sprint() && !action.sneak());
        }
        if (action.tick() > lastActionTick && action.swing() != null) mc.player.swingHand(action.swing());
        lastActionTick = action.tick();
    }

    /**
     * Walk toward a spot with your own keys. Given a point of their path, you also sneak, sprint,
     * jump and look the way they did there.
     */
    private void walk(double tx, double ty, double tz, Sample copy) {
        double dx = tx - mc.player.getX(), dy = ty - mc.player.getY(), dz = tz - mc.player.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float moveYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        boolean lookLikeThem = copy != null && copyLook.get() && horiz < 3;
        float lookYaw = lookLikeThem ? copy.yaw() : (horiz > 0.35 ? moveYaw : mc.player.getYaw());
        float lookPitch = lookLikeThem ? copy.pitch() : 0f;
        turnTo(lookYaw, lookPitch);

        boolean f = false, b = false, l = false, r = false;
        if (horiz > 0.35) {
            // which keys move you toward the spot, from the way you are facing now
            float rel = MathHelper.wrapDegrees(moveYaw - mc.player.getYaw());
            f = Math.abs(rel) < 67.5f;
            b = Math.abs(rel) > 112.5f;
            r = rel > 22.5f && rel < 157.5f;
            l = rel < -22.5f && rel > -157.5f;
        }
        boolean onGround = mc.player.isOnGround();
        boolean jump = onGround && horiz > 0.2 && ((dy > 0.6 && horiz < 3) || mc.player.horizontalCollision);
        if (copy != null && onGround && !copy.ground() && dy > 0.2 && horiz < 2) jump = true;   // they jumped here: so do you
        if (mc.player.isTouchingWater() && dy > (copy != null ? 0.2 : -0.4)) jump = true;        // swim up after them
        boolean sneak = copy != null && copy.sneak();
        keys(f, b, l, r, jump, sneak);
        mc.player.setSprinting(f && !sneak && ((copy != null && copy.sprint()) || horiz > 4));
    }

    /** Get to a spot: Baritone when it is far, your own feet when it is near. */
    private void approach(double x, double y, double z) {
        double d = Math.sqrt(mc.player.squaredDistanceTo(x, y, z));
        if (useBaritone.get() && BaritoneUtils.IS_AVAILABLE && (d > catchUp.get() || (baritoneOn && d > 3))) {
            if (baritoneTo(MathHelper.floor(x), MathHelper.floor(y), MathHelper.floor(z), false)) return;
        }
        stopBaritone();
        walk(x, y, z, null);
    }

    private boolean baritoneTo(int gx, int gy, int gz, boolean columnOnly) {
        boolean moved = Math.abs(gx - lastGoalX) + Math.abs(gy - lastGoalY) + Math.abs(gz - lastGoalZ) > 3;
        // a new goal when they have moved on, or now and then when Baritone has given up
        if (!baritoneOn || moved || (!BaritoneBridge.busy() && tick - lastGoalTick > 20)) {
            BaritoneBridge.walkOnly();
            boolean accepted = columnOnly ? BaritoneBridge.goXZ(gx, gz) : BaritoneBridge.goNear(gx, gy, gz, 1);
            if (!accepted) { stopBaritone(); return false; }
            lastGoalX = gx; lastGoalY = gy; lastGoalZ = gz; lastGoalTick = tick;
        }
        if (!baritoneOn) handBackKeys();
        baritoneOn = true;
        return true;
    }

    private void stopBaritone() {
        if (baritoneOn) { BaritoneBridge.stopFollowing(); baritoneOn = false; handBackKeys(); }
    }

    // ---------------------------------------------------------------- vehicles

    /** Getting on, driving and getting off. True when it has taken over this tick. */
    private boolean ride(Sample goal, Ride want, Entity mine) {
        if (mine != null) {
            stopBaritone();
            mountingSince = -1;
            placeTries = 0;
            if (mine.getId() == placedRideId) placedRidePos = new Vec3d(mine.getX(), mine.getY(), mine.getZ());
            Ride have = rideOf(mine);
            // they are off theirs, or on something else: get off
            if (want == Ride.NONE || (vehicles.get() && want != have)) { getOff(); return true; }
            // someone else is driving: sit back and ride
            if (mine.getControllingPassenger() != mc.player) {
                still();
                if (copyLook.get() && followed != null) turnTo(followed.getYaw(), followed.getPitch());
                return true;
            }
            steer(mine, have, goal);
            return true;
        }

        if (tick < mountRetryAt) return false;
        if (mountingSince < 0) mountingSince = tick;
        if (tick - mountingSince > 300) {
            // fifteen seconds without getting on: follow on foot for a while, then look again
            mountingSince = -1;
            mountRetryAt = tick + 100;
            return false;
        }
        Entity free = freeRide(want, goal);
        if (free != null) { getOn(free); return true; }
        if (placeRides.get() && (want == Ride.BOAT || want == Ride.MINECART) && placeTries < 3) return putDown(want, goal);
        return false;
    }

    /** A free one of the kind they are on: theirs if it has a seat (Mirror), or one nearby. */
    private Entity freeRide(Ride want, Sample goal) {
        boolean mirror = mode.get() == Mode.Mirror;
        Entity theirs = followed != null ? followed.getVehicle() : null;
        double r = vehicleRange.get();
        if (want == Ride.OTHER || want == Ride.LLAMA) {
            // nothing of that kind you could drive yourself: only ever a seat in theirs
            return theirs != null && canGetOn(theirs) && theirs.squaredDistanceTo(mc.player) < 4 * r * r ? theirs : null;
        }
        Vec3d around = mirror ? new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ())
            : new Vec3d(goal.x(), goal.y(), goal.z());
        Entity best = null;
        double bestScore = Double.MAX_VALUE;
        for (Entity e : mc.world.getEntities()) {
            if (e == mc.player || e instanceof PlayerEntity || rideOf(e) != want) continue;
            boolean isTheirs = e == theirs;
            if (e.squaredDistanceTo(around) > (isTheirs ? 4 * r * r : r * r) || !canGetOn(e)) continue;
            double score = e.squaredDistanceTo(mc.player);
            if (e.getId() == placedRideId) score -= 1e5;     // the one put down for you
            if (isTheirs) score += mirror ? -1e6 : 1e4;      // Mirror rides with them; Shadow takes its own
            if (score < bestScore) { bestScore = score; best = e; }
        }
        return best;
    }

    /** Has a seat for you, and is something you could get on and drive the way they do. */
    private boolean canGetOn(Entity e) {
        if (e.isRemoved() || !((EntityPassengerInvoker) e).shama$canAddPassenger(mc.player)) return false;
        if (e instanceof LivingEntity le && le.isBaby()) return false;
        return switch (rideOf(e)) {
            case BOAT, MINECART, OTHER -> true;
            case HORSE -> ((AbstractHorseEntity) e).isTame() && ((MobEntity) e).hasSaddleEquipped();
            case CAMEL -> ((MobEntity) e).hasSaddleEquipped();
            case PIG -> ((MobEntity) e).hasSaddleEquipped() && InvUtils.findInHotbar(Items.CARROT_ON_A_STICK).found();
            case STRIDER -> ((MobEntity) e).hasSaddleEquipped() && InvUtils.findInHotbar(Items.WARPED_FUNGUS_ON_A_STICK).found();
            case GHAST -> !((LivingEntity) e).getEquippedStack(EquipmentSlot.BODY).isEmpty();
            case LLAMA, NONE -> false;
        };
    }

    /** Walk up to it, face it and get on, with an empty hand so nothing you hold gets used on it. */
    private void getOn(Entity e) {
        if (!mc.player.canInteractWithEntity(e, -0.25)) { approach(e.getX(), e.getY(), e.getZ()); return; }
        stopBaritone();
        still();                                       // not sneaking: sneaking stops you getting on
        if (!face(e.getBoundingBox().getCenter(), 20) || tick - lastMountTry < 10) return;
        lastMountTry = tick;
        emptyHanded(() -> {
            ActionResult r = mc.interactionManager.interactEntity(mc.player, e, Hand.MAIN_HAND);
            if (r.isAccepted()) mc.player.swingHand(Hand.MAIN_HAND);
        });
    }

    private void emptyHanded(Runnable action) {
        if (mc.player.getMainHandStack().isEmpty()) { action.run(); return; }
        for (int i = 0; i < 9; i++) {
            if (!mc.player.getInventory().getStack(i).isEmpty()) continue;
            InvUtils.swap(i, true);
            action.run();
            InvUtils.swapBack();
            return;
        }
        action.run();
    }

    private void getOff() {
        keys(false, false, false, false, false, true);   // sneak gets you off
        if (stickSwapped) { InvUtils.swapBack(); stickSwapped = false; }
    }

    /** Drive what you are on along their path, with your own keys and view. */
    private void steer(Entity v, Ride have, Sample goal) {
        double dx = goal.x() - v.getX(), dy = goal.y() - v.getY(), dz = goal.z() - v.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float heading = horiz > 0.05 ? (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0) : mc.player.getYaw();
        boolean go = horiz > 0.8;
        switch (have) {
            case BOAT -> {
                // a boat turns with left and right and goes with forward; your view does not steer it
                float rel = MathHelper.wrapDegrees(heading - v.getYaw());
                keys(go && Math.abs(rel) < 70, false, go && rel < -6, go && rel > 6, false, false);
                turnTo(heading, 0f);
            }
            case PIG, STRIDER -> {
                // they go where you look while you hold the stick
                holdStick(have == Ride.PIG ? Items.CARROT_ON_A_STICK : Items.WARPED_FUNGUS_ON_A_STICK);
                turnTo(heading, 0f);
                still();
            }
            case GHAST -> {
                float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.max(0.1, horiz)));
                turnTo(heading, MathHelper.clamp(pitch, -60f, 60f));
                keys(go || Math.abs(dy) > 1, false, false, false, dy > 1.5, false);
            }
            default -> {
                // horses, camels and minecarts go the way you face when you press forward
                turnTo(heading, 0f);
                boolean facing = Math.abs(MathHelper.wrapDegrees(heading - mc.player.getYaw())) < 60;
                boolean jump = false;
                if (have == Ride.HORSE) {
                    // a block in the way: hold jump to charge, let go to leap
                    if (v.horizontalCollision && v.isOnGround() && horseJumpHold == 0 && tick >= horseJumpReady) horseJumpHold = 8;
                    if (horseJumpHold > 0) {
                        jump = horseJumpHold > 1;
                        if (--horseJumpHold == 0) horseJumpReady = tick + 20;
                    }
                }
                keys(go && facing, false, false, false, jump, false);
            }
        }
    }

    private void holdStick(Item stick) {
        if (mc.player.getMainHandStack().isOf(stick) || mc.player.getOffHandStack().isOf(stick)) return;
        FindItemResult r = InvUtils.findInHotbar(stick);
        if (r.found() && !r.isOffhand()) {
            InvUtils.swap(r.slot(), !stickSwapped);
            stickSwapped = true;
        }
    }

    /** Put down a boat or minecart of yours where they got on theirs. True when it has taken over this tick. */
    private boolean putDown(Ride want, Sample goal) {
        boolean boat = want == Ride.BOAT;
        FindItemResult item = InvUtils.findInHotbar(s -> boat ? s.getItem() instanceof BoatItem : s.isOf(Items.MINECART));
        if (!item.found()) return false;
        if (placeAim != null) { still(); return true; }   // just put one down: wait to see it

        BlockHitResult spot = boat ? boatSpot(goal) : railSpot(goal);
        if (spot == null) {
            // nowhere in reach: carry on toward where they got on and look again
            if (mc.player.squaredDistanceTo(goal.x(), goal.y(), goal.z()) < 1.5 * 1.5) { placeTries = 3; return false; }
            approach(goal.x(), goal.y(), goal.z());
            return true;
        }
        stopBaritone();
        still();
        if (!face(spot.getPos(), 1.5f) || tick - lastPlaceTry < 10) return true;
        lastPlaceTry = tick;
        placeTries++;
        Hand hand = item.isOffhand() ? Hand.OFF_HAND : Hand.MAIN_HAND;
        if (!item.isOffhand()) InvUtils.swap(item.slot(), true);
        ActionResult r = boat ? mc.interactionManager.interactItem(mc.player, hand)
                              : mc.interactionManager.interactBlock(mc.player, hand, spot);
        if (r.isAccepted()) mc.player.swingHand(hand);
        if (!item.isOffhand()) InvUtils.swapBack();
        placeAim = spot.getPos();
        placeTick = tick;
        return true;
    }

    /**
     * Where a boat of yours can go: water within reach, nearest their path — or ice and other solid
     * ground when they rode theirs out of the water — that you can see.
     */
    private BlockHitResult boatSpot(Sample goal) {
        BlockPos at = BlockPos.ofFloored(goal.x(), goal.y(), goal.z());
        boolean wet = mc.world.getFluidState(at).isIn(FluidTags.WATER) || mc.world.getFluidState(at.down()).isIn(FluidTags.WATER);
        Vec3d eye = mc.player.getEyePos();
        double reach = mc.player.getBlockInteractionRange() - 0.5;
        BlockPos me = mc.player.getBlockPos();
        BlockHitResult best = null;
        double bestD = Double.MAX_VALUE;
        for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) for (int dy = -3; dy <= 1; dy++) {
            BlockPos p = me.add(dx, dy, dz);
            if (!mc.world.getBlockState(p.up()).isAir()) continue;
            boolean water = mc.world.getFluidState(p).isIn(FluidTags.WATER);
            if (water ? !wet : (wet || !mc.world.getBlockState(p).isSideSolidFullSquare(mc.world, p, Direction.UP))) continue;
            Vec3d aim = new Vec3d(p.getX() + 0.5, p.getY() + (water ? 0.85 : 1.0), p.getZ() + 0.5);
            BlockHitResult hit = sight(eye, aim, p, reach, RaycastContext.FluidHandling.ANY);
            if (hit == null) continue;
            double d = aim.squaredDistanceTo(goal.x(), goal.y(), goal.z());
            if (d < bestD) { bestD = d; best = hit; }
        }
        return best;
    }

    /** The rail within reach nearest their path that you can see. */
    private BlockHitResult railSpot(Sample goal) {
        Vec3d eye = mc.player.getEyePos();
        double reach = mc.player.getBlockInteractionRange() - 0.5;
        BlockPos me = mc.player.getBlockPos();
        BlockHitResult best = null;
        double bestD = Double.MAX_VALUE;
        for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) for (int dy = -3; dy <= 2; dy++) {
            BlockPos p = me.add(dx, dy, dz);
            if (!(mc.world.getBlockState(p).getBlock() instanceof AbstractRailBlock)) continue;
            Vec3d aim = new Vec3d(p.getX() + 0.5, p.getY() + 0.06, p.getZ() + 0.5);
            BlockHitResult hit = sight(eye, aim, p, reach, RaycastContext.FluidHandling.NONE);
            if (hit == null) continue;
            double d = aim.squaredDistanceTo(goal.x(), goal.y(), goal.z());
            if (d < bestD) { bestD = d; best = hit; }
        }
        return best;
    }

    /** What you would hit looking at a point, if it is that block and within reach. */
    private BlockHitResult sight(Vec3d eye, Vec3d aim, BlockPos block, double reach, RaycastContext.FluidHandling fluids) {
        if (eye.distanceTo(aim) > reach) return null;
        Vec3d past = aim.add(aim.subtract(eye).normalize().multiply(0.3));
        BlockHitResult hit = mc.world.raycast(new RaycastContext(eye, past, RaycastContext.ShapeType.OUTLINE, fluids, mc.player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(block) ? hit : null;
    }

    /**
     * They broke theirs to take it with them after getting off: break the one put down for you and
     * walk over the drop to pick it up. Only ever the one mirror++ put down, and never with anyone in it.
     */
    private boolean takeBackRide() {
        if (placedRideId >= 0) {
            Entity r = mc.world.getEntityById(placedRideId);
            if (r == null || r.isRemoved()) {
                if (takingSince >= 0 && placedRidePos != null) {
                    dropPos = placedRidePos;
                    dropSince = tick;
                    consumedTakeTick = takingFor;
                }
                placedRideId = -1;
                takingSince = -1;
            } else placedRidePos = new Vec3d(r.getX(), r.getY(), r.getZ());
        }
        if (dropPos != null) {
            if (tick - dropSince > 40 || mc.player.squaredDistanceTo(dropPos) < 0.5) { dropPos = null; return false; }
            approach(dropPos.x, dropPos.y, dropPos.z);
            return true;
        }
        if (!pickUp.get() || placedRideId < 0 || mc.player.hasVehicle()) return false;
        Entity yours = mc.world.getEntityById(placedRideId);
        if (yours == null) return false;

        int upto = pointer;
        Sample took = null;
        for (int i = Math.max(0, upto - 300); i <= upto; i++) {
            Sample s = trail.get(i);
            if (s.tookRide() && s.tick() > consumedTakeTick) { took = s; break; }
        }
        if (took == null) return false;
        if (yours.hasPassengers() || yours.squaredDistanceTo(mc.player) > 10 * 10) { consumedTakeTick = took.tick(); return false; }
        if (takingSince < 0) { takingSince = tick; takingFor = took.tick(); }
        if (tick - takingSince > 160) { consumedTakeTick = took.tick(); takingSince = -1; return false; }

        if (!mc.player.canInteractWithEntity(yours, -0.25)) { approach(yours.getX(), yours.getY(), yours.getZ()); return true; }
        stopBaritone();
        still();
        if (face(yours.getBoundingBox().getCenter(), 20) && mc.player.getAttackCooldownProgress(0.5f) >= 1f) {
            mc.interactionManager.attackEntity(mc.player, yours);
            mc.player.swingHand(Hand.MAIN_HAND);
        }
        return true;
    }

    // ---------------------------------------------------------------- pearls and rockets

    /** A pearl they threw from where you now are: throw one the same way, then wait for it to land. */
    private boolean throwPearl() {
        if (!pearls.get() || mc.player.hasVehicle()) return false;
        Sample ev = null;
        for (int i = Math.max(0, pearlScan + 1); i <= pointer && i < trail.size(); i++) {
            Sample s = trail.get(i);
            if (s.pearl() && s.tick() > consumedPearlTick) { ev = s; break; }
            pearlScan = i;
        }
        if (ev == null) return false;
        FindItemResult pearl = InvUtils.findInHotbar(Items.ENDER_PEARL);
        // no pearls, or not where they threw from: make your own way to where they went instead
        if (!pearl.found() || dist2(ev) > 2.5 * 2.5) { consumedPearlTick = ev.tick(); pearlAimSince = -1; return false; }

        stopBaritone();
        still();
        if (pearlAimSince < 0) pearlAimSince = tick;
        turnTo(ev.yaw(), ev.pitch());
        boolean aimed = Math.abs(MathHelper.wrapDegrees(ev.yaw() - mc.player.getYaw())) < 1
            && Math.abs(ev.pitch() - mc.player.getPitch()) < 1;
        boolean ready = !mc.player.getItemCooldownManager().isCoolingDown(new ItemStack(Items.ENDER_PEARL));
        if ((!aimed || !ready) && tick - pearlAimSince < 40) return true;
        if (aimed && ready) {
            useItem(pearl);
            lastPearlUsedTick = tick;
            pearlFrom = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
            pearlWaitUntil = tick + 60;
        }
        consumedPearlTick = ev.tick();
        pearlAimSince = -1;
        return true;
    }

    private void fireRocket() {
        FindItemResult r = InvUtils.findInHotbar(Items.FIREWORK_ROCKET);
        if (!r.found()) return;
        useItem(r);
        lastRocketUsedTick = tick;
    }

    /** Use an item from the offhand, or from the hotbar and switch back. */
    private void useItem(FindItemResult r) {
        if (mc.interactionManager == null) return;
        if (r.isOffhand()) mc.interactionManager.interactItem(mc.player, Hand.OFF_HAND);
        else {
            InvUtils.swap(r.slot(), true);
            mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
            InvUtils.swapBack();
        }
    }
}
