package shama.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import java.util.ArrayList;
import java.util.List;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.settings.IntSetting;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.network.packet.c2s.play.BoatPaddleStateC2SPacket;
import net.minecraft.network.packet.c2s.play.VehicleMoveC2SPacket;
import net.minecraft.predicate.entity.EntityPredicates;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.math.BlockPos.Mutable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import org.lwjgl.glfw.GLFW;
import shama.addon.mixin.AccessorBoatFlyServerboundMoveVehiclePacket;
import shama.addon.pvp.Pvp.MeleeAttacks;
import shama.addon.util.Bridge;

/**
 * Noclip — phase through blocks. Singleplayer / own worlds only.
 *
 * How it actually works (and why the old version bounced): just setting the
 * noClip field on a walking player isn't enough — the player tick re-applies
 * collision. The reliable way is to put the player into the FLYING state (the
 * same one creative flight uses) AND set noClip, then drive movement manually.
 * That's how the standalone noclip mods do it. On a server the server still
 * collides you, so this is for worlds you host.
 *
 * Boat noclip (from the old client) works on servers: it flies the boat you ride through blocks, pacing the moves
 * to what the server accepts.
 */
public class Noclip extends Module {
    public enum Mode {
        Flying, // put player in the FLYING ability state + noClip (most reliable phasing)
        Motion  // only noClip + manual velocity, never touches the ability flag
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("mode")
        .description("Flying uses the creative-flight state to make phasing stick (most reliable). Motion only sets the noClip flag and drives velocity, never touching the ability flag — lighter, and some servers react to it differently.")
        .defaultValue(Mode.Flying)
        .build()
    );

    private final Setting<Double> speed = sgGeneral.add(new DoubleSetting.Builder()
        .name("speed")
        .description("Horizontal move speed (blocks/tick).")
        .defaultValue(0.3)
        .min(0.0)
        .sliderRange(0.1, 2.0)
        .build()
    );

    private final Setting<Double> vertical = sgGeneral.add(new DoubleSetting.Builder()
        .name("vertical-speed")
        .description("Up/down speed for jump/sneak (blocks/tick).")
        .defaultValue(0.3)
        .min(0.0)
        .sliderRange(0.1, 2.0)
        .build()
    );

    private final Setting<Boolean> fly = sgGeneral.add(new BoolSetting.Builder()
        .name("fly")
        .description("Hold your altitude and fly freely while phasing (no falling). Turn off to let gravity/auto-descend take over.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> autoDescend = sgGeneral.add(new BoolSetting.Builder()
        .name("auto-descend")
        .description("Sink straight down through blocks automatically, no need to hold sneak. Good for dropping through a floor. Ignored while fly is on unless you also press sneak.")
        .defaultValue(false)
        .build()
    );

    private boolean prevAllowFlying;
    private boolean prevFlying;
    private boolean prevNoGravity;

    private final SettingGroup sgBn = settings.createGroup("Boat noclip");
    private final Setting<Boolean> boatNoclip = sgBn.add(new BoolSetting.Builder().name("boat-noclip (risky)").description("Fly the boat you are riding through blocks and entities: forward and the side keys steer, jump rises, sprint sinks. The moves are paced to what the server accepts, with lava protection and an anti fly kick. Works on servers, unlike the player noclip above.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.boat.onEnable(); else this.boat.onDisable(); } }).build());
    private final Setting<Double> bnSpeed = sgBn.add(new DoubleSetting.Builder().name("boat-speed").description("Boat speed in open air, blocks a second.").defaultValue(10).range(0, 320).sliderRange(0, 320).decimalPlaces(1).visible(boatNoclip::get).build());
    private final Setting<Double> bnSpeedInsideBlocks = sgBn.add(new DoubleSetting.Builder().name("boat-speed-inside-blocks").description("Boat speed while passing through blocks, blocks a second.").defaultValue(5).range(0, 320).sliderRange(0, 320).decimalPlaces(1).visible(boatNoclip::get).build());
    private final Setting<Double> bnVerticalSpeed = sgBn.add(new DoubleSetting.Builder().name("boat-vertical-speed").description("How fast jump and sprint move the boat up and down, blocks a second.").defaultValue(6).range(0, 320).sliderRange(0, 320).decimalPlaces(1).visible(boatNoclip::get).build());
    private final Setting<Double> bnFallSpeed = sgBn.add(new DoubleSetting.Builder().name("boat-fall-speed").description("How fast the boat sinks when you press nothing, blocks a second.").defaultValue(0).range(0, 10).sliderRange(0, 10).decimalPlaces(1).visible(boatNoclip::get).build());
    private final Setting<Boolean> bnLavaProtection = sgBn.add(new BoolSetting.Builder().name("lava-protection").description("Stop the boat before it moves into lava.").defaultValue(true).visible(boatNoclip::get).build());
    private final Setting<Boolean> bnAntiKick = sgBn.add(new BoolSetting.Builder().name("anti-fly-kick").description("Dip the boat now and then so the server does not kick you for flying.").defaultValue(true).onChanged(v -> this.boat.antiKicker.forget()).visible(boatNoclip::get).build());
    private final Setting<Integer> bnDelay = sgBn.add(new IntSetting.Builder().name("anti-kick-delay").description("Ticks between anti fly kick dips.").defaultValue(40).range(1, 80).sliderRange(1, 80).visible(() -> boatNoclip.get() && bnAntiKick.get()).build());

    private final BoatNoclip boat = new BoatNoclip();

    public Noclip() {
        super(shama.addon.ShamaAddon.MOVEMENT, "noclip++", "Lets you move freely through blocks. Works where the server doesn't correct your position (own worlds and lenient servers).");
    }

    @Override
    public void onActivate() {
        if (boatNoclip.get()) boat.onEnable();
        if (mc.player == null) return;
        // Remember state so we can cleanly restore on deactivate.
        prevAllowFlying = mc.player.getAbilities().allowFlying;
        prevFlying = mc.player.getAbilities().flying;
        prevNoGravity = mc.player.hasNoGravity();

        // Put the player into the flying state — this is what makes phasing stick
        // in Flying mode. Motion mode leaves the ability flag alone.
        if (mode.get() == Mode.Flying) {
            mc.player.getAbilities().allowFlying = true;
            mc.player.getAbilities().flying = true;
        }
    }

    @Override
    public void onDeactivate() {
        boat.onDisable();
        if (mc.player == null) return;
        mc.player.noClip = false;
        mc.player.setNoGravity(prevNoGravity);
        mc.player.getAbilities().allowFlying = prevAllowFlying;
        mc.player.getAbilities().flying = prevFlying;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (boatNoclip.get() && mc.player != null && mc.player.getVehicle() instanceof AbstractBoatEntity) return;
        if (mc.player == null) return;

        // Keep phasing on: collision off, gravity off.
        mc.player.noClip = true;
        mc.player.setNoGravity(true);
        if (mode.get() == Mode.Flying) mc.player.getAbilities().flying = true;
        mc.player.setOnGround(false);

        // --- Horizontal movement from your actual keys + where you look ---
        double mx = 0, mz = 0;
        boolean f = mc.options.forwardKey.isPressed();
        boolean b = mc.options.backKey.isPressed();
        boolean l = mc.options.leftKey.isPressed();
        boolean r = mc.options.rightKey.isPressed();

        if (f || b || l || r) {
            float yaw = (float) Math.toRadians(mc.player.getYaw());
            double sin = Math.sin(yaw);
            double cos = Math.cos(yaw);

            double forward = (f ? 1 : 0) - (b ? 1 : 0);
            double strafe = (r ? 1 : 0) - (l ? 1 : 0);

            // forward is -sin/+cos, strafe is +cos/+sin in MC's coordinate space
            mx = (forward * -sin + strafe * cos);
            mz = (forward * cos + strafe * sin);

            double len = Math.sqrt(mx * mx + mz * mz);
            if (len > 0) {
                mx = mx / len * speed.get();
                mz = mz / len * speed.get();
            }
        }

        // --- Vertical ---
        double up = 0;
        boolean jump = mc.options.jumpKey.isPressed();
        boolean sneak = mc.options.sneakKey.isPressed();

        if (jump) up += vertical.get();
        if (sneak) up -= vertical.get();

        // auto-descend: sink without holding sneak. If fly is on, only auto-sink
        // when you're not actively flying up.
        if (autoDescend.get() && !jump) {
            if (!fly.get() || up == 0) up = -vertical.get();
        }

        // If fly is off and nothing pressed and not auto-descending, let it hold
        // (no gravity) so you don't rocket anywhere.
        mc.player.setVelocity(mx, up, mz);
    }

    @EventHandler
    private void onBoatTick(TickEvent.Pre event) {
        if (boatNoclip.get()) boat.onPreTick();
    }

    @EventHandler
    private void onBoatSend(PacketEvent.Send event) {
        if (boatNoclip.get()) boat.onPacketSend(event);
    }

    /** Boat noclip: the old client's boat noclip. Flies the boat you ride through blocks and entities, pacing its movement packets to what the server will accept, keeping clear of lava and dodging the fly kick. */
    /** Turns boat noclip off, for movement-extras++ boat fly, which cannot run at the same time. */
    static void stopBoatNoclip() {
        Noclip m = meteordevelopment.meteorclient.systems.modules.Modules.get().get(Noclip.class);
        if (m != null && m.boatNoclip.get()) m.boatNoclip.set(false);
    }

    public final class BoatNoclip {
        public static volatile BoatNoclip active;
        private static final double MAX_MISS = 0.24;
        private static final double MAX_PACKET_LENGTH = 1.0;
        private static final int MAX_PACKETS_PER_TICK = 16;
        private static final double MAX_SERVER_LEAD = 19.0;
        private static final double MAX_UNCONFIRMED = 28.5;
        private static final int STALE_SERVER_TICKS = 40;
        private static final double MIN_BURST = 2.0;
        private static final double MOUNT_BURST = 4.0;
        private static final double BURST_RECOVERY = 0.025;
        private static final double CAUTION_STEP = 0.5;
        private static final double CAUTION_GROWTH = 1.25;
        private static final double LAVA_MARGIN = 3.0;

        private final VehicleAntiKick antiKicker = new VehicleAntiKick();
        private AbstractBoatEntity noclipBoat;
        private Vec3d serverPos;
        private Vec3d lastBase;
        private int staleTicks;
        private double cautionCap = Double.POSITIVE_INFINITY;
        private boolean sendingStops;
        private int sinceBase;
        private double burst = 4.0;
        private double lastMoveLength;
        void onEnable() {
            MovementExtras.stopBoatFly();
            this.antiKicker.start(bnDelay.get().intValue());
            active = this;
            VehicleHook.refresh();
        }
        void onDisable() {
            active = null;
            VehicleHook.refresh();
            if (!MeleeAttacks.freecamOn()) {
                MinecraftClient.getInstance().chunkCullingEnabled = true;
            }

            this.antiKicker.stop();
            this.releaseBoat();
        }

        void onPreTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            if (this.noclipBoat != null && (player == null || player.getVehicle() != this.noclipBoat)) {
                this.releaseBoat();
            }

            this.antiKicker.tick();
            this.updateCulling(mc);
        }

        private void updateCulling(MinecraftClient mc) {
            if (!MeleeAttacks.freecamOn() && mc.world != null) {
                boolean sealed = this.noclipBoat != null && mc.world.getBlockState(mc.gameRenderer.getCamera().getBlockPos()).isOpaqueFullCube();
                mc.chunkCullingEnabled = !sealed;
            }
        }

        void onPacketSend(meteordevelopment.meteorclient.events.packets.PacketEvent.Send event) {
            if (bnAntiKick.get() && event.packet instanceof VehicleMoveC2SPacket packet) {
                if (this.sendingStops) {
                    this.antiKicker.observe(packet);
                } else if (this.antiKicker.onPacketSend(packet, bnDelay.get().intValue())) {
                    event.cancel();
                }
            }
        }

        public void onVehicleSetback() {
            this.antiKicker.forget();
            if (this.noclipBoat != null) {
                this.serverPos = this.noclipBoat.getEntityPos();
            }

            this.cautionCap = 0.5;
        }

        private void releaseBoat() {
            if (this.noclipBoat != null) {
                this.noclipBoat.noClip = false;
            }

            this.noclipBoat = null;
            this.serverPos = null;
            this.lastBase = null;
            this.sinceBase = 0;
            this.burst = 4.0;
        }

        public Vec3d boatMovement(AbstractBoatEntity boat, ClientPlayerEntity player) {
            if (this.noclipBoat != boat) {
                this.releaseBoat();
                this.noclipBoat = boat;
            }

            boat.noClip = true;
            forceServerBroadcast(boat);
            double budget = this.serverBudget(boat);
            if (bnAntiKick.get() && this.antiKicker.isHolding()) {
                return Vec3d.ZERO;
            } else {
                budget = Math.min(budget, this.cautionCap);
                this.cautionCap *= 1.25;
                double bps = isInsideBlock(boat, player) ? bnSpeedInsideBlocks.get().floatValue() : bnSpeed.get().floatValue();
                Vec3d horizontal = VehicleHook.horizontalVelocity(player, bps);
                MinecraftClient mc = MinecraftClient.getInstance();
                double velY = 0.0;
                if (VehicleHook.isPhysicallyDown(mc.options.jumpKey)) {
                    velY += bnVerticalSpeed.get().floatValue() / 20.0;
                }

                if (VehicleHook.isPhysicallyDown(mc.options.sprintKey)) {
                    velY -= bnVerticalSpeed.get().floatValue() / 20.0;
                } else {
                    velY -= bnFallSpeed.get().floatValue() / 20.0;
                }

                Vec3d move = new Vec3d(horizontal.x, velY, horizontal.z);
                double length = move.length();
                if (length > budget) {
                    move = move.multiply(budget / length);
                }

                Vec3d planned = this.planMove(boat, move);
                this.lastMoveLength = planned.length();
                return planned;
            }
        }

        private static void forceServerBroadcast(AbstractBoatEntity boat) {
            ClientPlayNetworkHandler connection = MinecraftClient.getInstance().getNetworkHandler();
            if (connection != null) {
                connection.sendPacket(new BoatPaddleStateC2SPacket(!boat.isPaddleMoving(0), boat.isPaddleMoving(1)));
            }
        }

        private double serverBudget(AbstractBoatEntity boat) {
            Vec3d base = boat.getTrackedPosition().getPos();
            if (!base.equals(this.lastBase)) {
                this.burst = Math.max(this.burst, (double)(this.sinceBase + 1));
                this.sinceBase = 0;
                this.lastBase = base;
                this.serverPos = base;
                this.staleTicks = 0;
            } else {
                if (this.lastMoveLength > 0.01) {
                    this.sinceBase++;
                }

                if (++this.staleTicks >= 40) {
                    this.serverPos = boat.getEntityPos();
                }
            }

            this.burst = Math.max(2.0, this.burst - 0.025);
            if (this.serverPos == null) {
                this.serverPos = boat.getEntityPos();
            }

            double lead = boat.getEntityPos().distanceTo(this.serverPos);
            return Math.max(0.0, Math.min(19.0 / this.burst, 28.5 - lead));
        }

        private Vec3d planMove(AbstractBoatEntity boat, Vec3d move) {
            Vec3d start = boat.getEntityPos();
            Vec3d pos = start;
            Vec3d left = move;
            List<Box> lava = bnLavaProtection.get() ? nearbyLava(boat, move) : List.of();
            List<Vec3d> stops = new ArrayList<>();

            while (stops.size() < 16 && left.lengthSquared() > 1.0E-8) {
                Vec3d hop = left.multiply(Math.min(1.0, 1.0 / left.length()));
                double fraction = allowedFraction(boat, pos, hop);
                if (fraction <= 0.0) {
                    break;
                }

                Vec3d step = hop.multiply(fraction);
                if (reachesUnloadedChunk(boat, pos, step) || !lava.isEmpty() && approachesLava(boat, pos, step, lava)) {
                    break;
                }

                pos = pos.add(step);
                left = left.subtract(step);
                stops.add(pos);
            }

            ClientPlayNetworkHandler connection = MinecraftClient.getInstance().getNetworkHandler();
            if (connection != null) {
                this.sendingStops = true;

                try {
                    for (int i = 0; i < stops.size() - 1; i++) {
                        connection.sendPacket(new VehicleMoveC2SPacket(stops.get(i), boat.getYaw(), boat.getPitch(), false));
                    }
                } finally {
                    this.sendingStops = false;
                }
            }

            return pos.subtract(start);
        }

        private static List<Box> nearbyLava(AbstractBoatEntity boat, Vec3d move) {
            Box area = boat.getBoundingBox().stretch(move).expand(4.0);
            List<Box> lava = new ArrayList<>();

            for (BlockPos pos : BlockPos.iterate(
                MathHelper.floor(area.minX),
                MathHelper.floor(area.minY),
                MathHelper.floor(area.minZ),
                MathHelper.floor(area.maxX),
                MathHelper.floor(area.maxY),
                MathHelper.floor(area.maxZ)
            )) {
                if (boat.getEntityWorld().getFluidState(pos).isIn(FluidTags.LAVA)) {
                    lava.add(new Box(pos));
                }
            }

            return lava;
        }

        private static boolean approachesLava(AbstractBoatEntity boat, Vec3d from, Vec3d step, List<Box> lava) {
            Box box = boat.getBoundingBox().offset(from.subtract(boat.getEntityPos()));
            double after = distanceTo(box.offset(step), lava);
            return after < 3.0 && after < distanceTo(box, lava);
        }

        private static double distanceTo(Box box, List<Box> blocks) {
            double best = Double.MAX_VALUE;

            for (Box block : blocks) {
                double dx = Math.max(0.0, Math.max(block.minX - box.maxX, box.minX - block.maxX));
                double dy = Math.max(0.0, Math.max(block.minY - box.maxY, box.minY - block.maxY));
                double dz = Math.max(0.0, Math.max(block.minZ - box.maxZ, box.minZ - block.maxZ));
                best = Math.min(best, dx * dx + dy * dy + dz * dz);
            }

            return Math.sqrt(best);
        }

        private static boolean reachesUnloadedChunk(AbstractBoatEntity boat, Vec3d from, Vec3d step) {
            Box box = boat.getBoundingBox().offset(from.subtract(boat.getEntityPos())).stretch(step);

            for (int x = ChunkSectionPos.getSectionCoordFloored(box.minX); x <= ChunkSectionPos.getSectionCoordFloored(box.maxX); x++) {
                for (int z = ChunkSectionPos.getSectionCoordFloored(box.minZ); z <= ChunkSectionPos.getSectionCoordFloored(box.maxZ); z++) {
                    if (!boat.getEntityWorld().getChunkManager().isChunkLoaded(x, z)) {
                        return true;
                    }
                }
            }

            return false;
        }

        private static double allowedFraction(AbstractBoatEntity boat, Vec3d from, Vec3d move) {
            Box box = boat.getBoundingBox().offset(from.subtract(boat.getEntityPos()));
            List<VoxelShape> entities = serverEntityShapes(boat, box.stretch(move));
            if (replayMiss(boat, box, move, entities) <= 0.24) {
                return 1.0;
            } else {
                double lo = 0.0;
                double hi = 1.0;

                for (int i = 0; i < 12; i++) {
                    double mid = (lo + hi) / 2.0;
                    if (replayMiss(boat, box, move.multiply(mid), entities) <= 0.24) {
                        lo = mid;
                    } else {
                        hi = mid;
                    }
                }

                return lo;
            }
        }

        private static double replayMiss(AbstractBoatEntity boat, Box box, Vec3d move, List<VoxelShape> entities) {
            Vec3d replay = Entity.adjustMovementForCollisions(boat, move, box, boat.getEntityWorld(), entities);
            return Math.hypot(move.x - replay.x, move.z - replay.z);
        }

        private static List<VoxelShape> serverEntityShapes(AbstractBoatEntity boat, Box area) {
            List<VoxelShape> shapes = new ArrayList<>();

            for (Entity other : boat.getEntityWorld().getOtherEntities(boat, area.expand(1.0E-7), EntityPredicates.EXCEPT_SPECTATOR)) {
                if (AbstractBoatEntity.canCollide(boat, other)) {
                    shapes.add(VoxelShapes.cuboid(other.getBoundingBox()));
                }
            }

            return shapes;
        }

        public static boolean hidesWallOverlay(PlayerEntity player) {
            return active != null && player.getVehicle() instanceof AbstractBoatEntity;
        }

        private static boolean isInsideBlock(AbstractBoatEntity boat, ClientPlayerEntity player) {
            ClientWorld level = MinecraftClient.getInstance().world;
            if (level == null) {
                return false;
            } else {
                Box boatBox = boat.getBoundingBox();
                Box box = boatBox.shrink(0.0, 0.05, 0.0).expand(0.5, 0.0, 0.5);
                int maxX = MathHelper.floor(box.maxX);
                int maxY = MathHelper.floor(box.maxY);
                int maxZ = MathHelper.floor(box.maxZ);
                Mutable pos = new Mutable();

                for (int x = MathHelper.floor(box.minX); x <= maxX; x++) {
                    for (int y = MathHelper.floor(box.minY); y <= maxY; y++) {
                        for (int z = MathHelper.floor(box.minZ); z <= maxZ; z++) {
                            BlockState state = level.getBlockState(pos.set(x, y, z));
                            if (!state.isAir()) {
                                VoxelShape shape = state.getCollisionShape(level, pos, ShapeContext.absent());
                                if (!shape.isEmpty() && boatBox.intersects(shape.getBoundingBox().offset(pos))) {
                                    return true;
                                }
                            }
                        }
                    }
                }

                for (Entity other : level.getOtherEntities(boat, box)) {
                    if (other != player && !other.hasPassenger(boat) && !boat.hasPassenger(other) && other.isAlive() && other.getBoundingBox().intersects(box)) {
                        return true;
                    }
                }

                return false;
            }
        }
    }

    /** The old client's vehicle anti fly kick: dips the vehicle now and then so the server does not count it as flying. */
    public static final class VehicleAntiKick {
        private static final double Y_OFFSET = 0.0313;
        private static final long HOLD_NANOS = 50000000L;
        private int delayLeft;
        private double lastPacketY = Double.MAX_VALUE;
        private boolean sentPacket;
        private long dipNanos;
        private Entity trackedVehicle;

        public void start(int delay) {
            this.delayLeft = delay;
            this.forget();
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            this.trackedVehicle = player != null ? player.getVehicle() : null;
        }

        public void stop() {
            this.trackedVehicle = null;
        }

        public void tick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            Entity vehicle = player != null ? player.getVehicle() : null;
            this.trackVehicle(vehicle);
            if (this.sentPacket && System.nanoTime() - this.dipNanos >= 50000000L) {
                ClientPlayNetworkHandler connection = mc.getNetworkHandler();
                if (vehicle != null && connection != null && this.lastPacketY != Double.MAX_VALUE) {
                    VehicleMoveC2SPacket current = VehicleMoveC2SPacket.fromVehicle(vehicle);
                    Vec3d pos = current.comp_3350();
                    connection.sendPacket(new VehicleMoveC2SPacket(new Vec3d(pos.x, this.lastPacketY, pos.z), current.yaw(), current.pitch(), current.comp_3353()));
                }

                this.sentPacket = false;
            }

            if (this.delayLeft > 0) {
                this.delayLeft--;
            }
        }

        public boolean onPacketSend(VehicleMoveC2SPacket packet, int delay) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (!mc.isOnThread()) {
                return false;
            } else {
                ClientPlayerEntity player = mc.player;
                Entity vehicle = player != null ? player.getVehicle() : null;
                if (vehicle == null) {
                    return false;
                } else {
                    this.trackVehicle(vehicle);
                    Vec3d pos = packet.comp_3350();
                    double currentY = pos.y;
                    if (this.sentPacket && System.nanoTime() - this.dipNanos < 50000000L) {
                        this.lastPacketY = currentY;
                        return true;
                    } else {
                        if (this.delayLeft <= 0
                            && !this.sentPacket
                            && this.shouldFlyDown(currentY)
                            && VehicleHook.isOnAir(vehicle)
                            && !vehicle.isFlyingVehicle()) {
                            ((AccessorBoatFlyServerboundMoveVehiclePacket)(Object)packet).shama$setPosition(new Vec3d(pos.x, this.lastPacketY - 0.0313, pos.z));
                            this.sentPacket = true;
                            this.dipNanos = System.nanoTime();
                            this.delayLeft = delay;
                        }

                        this.lastPacketY = currentY;
                        return false;
                    }
                }
            }
        }

        public void observe(VehicleMoveC2SPacket packet) {
            this.lastPacketY = packet.comp_3350().y;
        }

        public boolean isHolding() {
            return this.sentPacket && System.nanoTime() - this.dipNanos < 50000000L;
        }

        public void forget() {
            this.lastPacketY = Double.MAX_VALUE;
            this.sentPacket = false;
        }

        private boolean shouldFlyDown(double currentY) {
            return currentY >= this.lastPacketY ? true : this.lastPacketY - currentY < 0.0313;
        }

        private void trackVehicle(Entity vehicle) {
            if (vehicle != this.trackedVehicle) {
                this.trackedVehicle = vehicle;
                this.forget();
            }
        }
    }

    /**
     * The old client's vehicle hook: the mixins on Entity.move and the boat paddles ask it what the vehicle should do while
     * boat noclip, or movement-extras++ boat fly and entity speed (old client engine), drive it.
     */
    public static final class VehicleHook {
        private static final double DIAGONAL = 1.0 / Math.sqrt(2.0);
        public static volatile boolean anyActive;

        private VehicleHook() {
        }

        public static void refresh() {
            anyActive = BoatNoclip.active != null || MovementExtras.BoatFly.active != null || MovementExtras.EntitySpeed.active != null;
        }

        public static Vec3d onEntityMove(Entity entity, MovementType type, Vec3d movement) {
            if (type == MovementType.SELF && entity.getEntityWorld().isClient()) {
                ClientPlayerEntity player = MinecraftClient.getInstance().player;
                if (player != null && player.getVehicle() == entity && entity.getControllingPassenger() == player) {
                    Vec3d velocity = entity.getVelocity();
                    BoatNoclip noclip = BoatNoclip.active;
                    if (noclip != null && entity instanceof AbstractBoatEntity boat) {
                        Vec3d result = noclip.boatMovement(boat, player);
                        entity.setYaw(player.getYaw());
                        if (movement == velocity) {
                            entity.setVelocity(result);
                        }

                        return result;
                    } else {
                        MovementExtras.EntitySpeed speed = MovementExtras.EntitySpeed.active;
                        MovementExtras.BoatFly fly = MovementExtras.BoatFly.active;
                        double velX = velocity.x;
                        double velY = velocity.y;
                        double velZ = velocity.z;
                        boolean overridden = false;
                        if (speed != null) {
                            if (speed.appliesTo(entity)) {
                                Vec3d horizontal = horizontalVelocity(player, speed.horizontalSpeed());
                                velX = horizontal.x;
                                velZ = horizontal.z;
                                overridden = true;
                            }
                        } else if (fly != null) {
                            Vec3d horizontal = horizontalVelocity(player, fly.horizontalSpeed());
                            velX = horizontal.x;
                            velZ = horizontal.z;
                            overridden = true;
                        }

                        if (fly != null) {
                            velY = fly.verticalVelocity();
                            overridden = true;
                            entity.setYaw(player.getYaw());
                        }

                        if (!overridden) {
                            return movement;
                        } else {
                            Vec3d result = new Vec3d(velX, velY, velZ);
                            if (movement == velocity) {
                                entity.setVelocity(result);
                            }

                            return result;
                        }
                    }
                } else {
                    return movement;
                }
            } else {
                return movement;
            }
        }

        public static boolean locksBoatTurning(AbstractBoatEntity boat) {
            if (MovementExtras.meteorBoatFlyOn()) {
                return true;
            }

            return anyActive && boat.getEntityWorld().isClient() && (BoatNoclip.active != null || MovementExtras.BoatFly.active != null);
        }

        public static Vec3d horizontalVelocity(ClientPlayerEntity player, double bps) {
            float yaw = player.getYaw();
            Vec3d forward = Vec3d.fromPolar(0.0F, yaw);
            Vec3d right = Vec3d.fromPolar(0.0F, yaw + 90.0F);
            PlayerInput input = player.input.playerInput;
            double velX = 0.0;
            double velZ = 0.0;
            boolean longitudinal = false;
            if (input.comp_3159()) {
                velX += forward.x / 20.0 * bps;
                velZ += forward.z / 20.0 * bps;
                longitudinal = true;
            }

            if (input.comp_3160()) {
                velX -= forward.x / 20.0 * bps;
                velZ -= forward.z / 20.0 * bps;
                longitudinal = true;
            }

            boolean lateral = false;
            if (input.comp_3162()) {
                velX += right.x / 20.0 * bps;
                velZ += right.z / 20.0 * bps;
                lateral = true;
            }

            if (input.comp_3161()) {
                velX -= right.x / 20.0 * bps;
                velZ -= right.z / 20.0 * bps;
                lateral = true;
            }

            if (longitudinal && lateral) {
                velX *= DIAGONAL;
                velZ *= DIAGONAL;
            }

            return new Vec3d(velX, 0.0, velZ);
        }

        public static boolean isPhysicallyDown(KeyBinding mapping) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.currentScreen == null && !mapping.isUnbound() && !MeleeAttacks.freecamOn()) {
                InputUtil.Key key = KeyBindingHelper.getBoundKeyOf(mapping);
                InputUtil.Type type = key.getCategory();
                if (type == InputUtil.Type.KEYSYM) {
                    return Bridge.isKeyDown(mc.getWindow(), key.getCode());
                } else {
                    return type == InputUtil.Type.MOUSE ? GLFW.glfwGetMouseButton(mc.getWindow().getHandle(), key.getCode()) == 1 : mapping.isPressed();
                }
            } else {
                return false;
            }
        }

        public static boolean isOnAir(Entity entity) {
            return entity.getEntityWorld().getStatesInBox(entity.getBoundingBox().expand(0.0625).stretch(0.0, -0.55, 0.0)).allMatch(AbstractBlock.AbstractBlockState::isAir);
        }
    }

    @Override
    public String getInfoString() {
        return fly.get() ? "fly" : (autoDescend.get() ? "descend" : "manual");
    }
}
