package shama.addon.modules;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.common.KeepAliveC2SPacket;

import java.util.ArrayDeque;
import java.util.Deque;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.packet.c2s.play.BookUpdateC2SPacket;
import net.minecraft.network.packet.c2s.play.ButtonClickC2SPacket;
import net.minecraft.network.packet.c2s.play.ChatCommandSignedC2SPacket;
import net.minecraft.network.packet.c2s.play.ChatMessageC2SPacket;
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.CloseHandledScreenC2SPacket;
import net.minecraft.network.packet.c2s.play.CommandExecutionC2SPacket;
import net.minecraft.network.packet.c2s.play.CraftRequestC2SPacket;
import net.minecraft.network.packet.c2s.play.CreativeInventoryActionC2SPacket;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PickItemFromBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PickItemFromEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.RequestCommandCompletionsC2SPacket;
import net.minecraft.network.packet.c2s.play.SelectMerchantTradeC2SPacket;
import net.minecraft.network.packet.c2s.play.TeleportConfirmC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSignC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import shama.addon.pvp.Pvp.MeleeAttacks;

/**
 * Ping Spoofer / Fake Lag.
 *
 * Default: delays only outgoing KeepAlive packets, which raises your measured
 * ping (the number the server's tab list shows) without affecting gameplay.
 *
 * Fake-lag mode: holds ALL outgoing packets and releases them after the delay,
 * in order — this is the classic "blink"-style desync (your actions reach the
 * server in a burst after the delay). Verified for 1.21.11.
 *
 * Combat fake lag (the old client's fake lag): holds only movement packets, and only while you walk at a
 * player you aim at (or always); anything you do flushes them first.
 */
public class PingSpoofer extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> fakeLag = sgGeneral.add(new BoolSetting.Builder()
        .name("fake-lag (risky)")
        .description("Lag EVERYTHING — every packet in both directions is held, not just KeepAlive. This is full blink-style desync: the world freezes and your actions land in a burst when it releases. Off = only spoof the ping number.")
        .defaultValue(false)
        .build()
    );

    private final SettingGroup sgTicks = settings.createGroup("Ticks");
    private final Setting<Boolean> delayOutgoing = sgTicks.add(new BoolSetting.Builder()
        .name("delay-outgoing (risky)").description("Hold packets you send. This is what actually raises your measured ping.")
        .defaultValue(false).build());
    private final Setting<Integer> outgoingTicks = sgTicks.add(new IntSetting.Builder()
        .name("outgoing-ticks").description("How many ticks to hold outgoing packets (20 ticks = 1 second). Used instead of the ms delay when ticks are on.")
        .defaultValue(5).min(0).max(200).sliderRange(0, 60).visible(delayOutgoing::get).build());
    private final Setting<Boolean> delayInbound = sgTicks.add(new BoolSetting.Builder()
        .name("delay-inbound (risky)").description("Also hold packets you receive, so the world updates late too. Makes the lag look symmetrical rather than one-sided.")
        .defaultValue(false).build());
    private final Setting<Integer> inboundTicks = sgTicks.add(new IntSetting.Builder()
        .name("inbound-ticks").description("How many ticks to hold incoming packets before applying them.")
        .defaultValue(5).min(0).max(200).sliderRange(0, 60).visible(delayInbound::get).build());
    private final Setting<Boolean> useTicks = sgTicks.add(new BoolSetting.Builder()
        .name("use-ticks").description("Use the tick counts above instead of the millisecond delay below.")
        .defaultValue(true).build());

    private final Setting<Integer> delayMs = sgGeneral.add(new IntSetting.Builder()
        .name("delay")
        .description("Baseline hold time (ms). Realistic fluctuation moves around this value. Keep well under ~15s or the server may time you out.")
        .defaultValue(250)
        .min(1)
        .sliderRange(0, 2000)
        .build()
    );

    private final Setting<Boolean> realistic = sgGeneral.add(new BoolSetting.Builder()
        .name("realistic-fluctuation")
        .description("Make the spoofed ping wander like a real connection instead of sitting on a flat number.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> minPercent = sgGeneral.add(new IntSetting.Builder()
        .name("min-percent").description("Lowest the delay may drift to, as a percent of the baseline.")
        .defaultValue(80).min(10).max(100).sliderRange(50, 100).visible(realistic::get).build());
    private final Setting<Integer> maxPercent = sgGeneral.add(new IntSetting.Builder()
        .name("max-percent").description("Highest the delay may drift to, as a percent of the baseline.")
        .defaultValue(120).min(100).max(300).sliderRange(100, 200).visible(realistic::get).build());

    private final Setting<Integer> changePerTick = sgGeneral.add(new IntSetting.Builder()
        .name("change-per-tick")
        .description("How far the delay can randomly move each tick, as a percent of the min-max range. Lower = smoother drift.")
        .defaultValue(20)
        .min(0).max(80)
        .sliderRange(0, 80)
        .visible(realistic::get)
        .build()
    );

    private final java.util.Random rng = new java.util.Random();
    private double currentDelay = -1;

    // Held packet + the time it was queued (ms). One ordered queue preserves
    // send order, which matters when holding all packets in fake-lag mode.
    private record Held(Packet<?> packet, long time) {}

    private final ArrayDeque<Held> held = new ArrayDeque<>();
    private final ArrayDeque<Held> heldIn = new ArrayDeque<>();   // inbound packets waiting to be applied
    private boolean applyingIn;

    // Guard: while we release held packets, sendPacket re-fires PacketEvent.Send;
    // without this flag we'd just re-queue them forever.
    private boolean releasing;

    public enum ClMode {
        Dynamic("Dynamic"), Always("Always");

        private final String label;

        ClMode(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgCl = settings.createGroup("Combat fake lag");
    private final Setting<Boolean> combatLag = sgCl.add(new BoolSetting.Builder().name("combat-fake-lag (risky)").description("Hold only your movement packets for a short delay so the server sees you a little behind. Dynamic lags only while you walk at a player you aim at; any hit, click or chat sends what was held first. Leaves the ping spoofing above alone.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.combat.onEnable(); else this.combat.onDisable(); } }).build());
    private final Setting<ClMode> clMode = sgCl.add(new EnumSetting.Builder<ClMode>().name("lag-mode").description("Dynamic lags only while you walk toward a player you are aiming at; Always lags all the time.").defaultValue(ClMode.Dynamic).visible(combatLag::get).build());
    private final Setting<Integer> clDelay = sgCl.add(new IntSetting.Builder().name("lag-delay").description("How long to hold movement packets, in milliseconds.").defaultValue(100).range(10, 1000).sliderRange(10, 1000).visible(combatLag::get).build());
    private final Setting<Double> clRange = sgCl.add(new DoubleSetting.Builder().name("lag-range").description("How close the player you aim at must be for Dynamic to lag.").defaultValue(6).range(3, 12).sliderRange(3, 12).decimalPlaces(1).visible(() -> combatLag.get() && (clMode.get() == ClMode.Dynamic)).build());
    private final Setting<Boolean> clRender = sgCl.add(new BoolSetting.Builder().name("show-server-position").description("Draw a box where the server thinks you are while packets are held.").defaultValue(true).visible(combatLag::get).build());

    private final CombatLag combat = new CombatLag();

    public PingSpoofer() {
        super(shama.addon.ShamaAddon.MISC, "ping-spoofer++",
            "Raises your measured ping by delaying KeepAlive packets, or delays all packets for fake lag.");
    }

    @Override
    public void onActivate() {
        if (combatLag.get()) combat.onEnable();
        held.clear();
        heldIn.clear();
        releasing = false;
        currentDelay = -1;
    }

    @Override
    public void onDeactivate() {
        combat.onDisable();
        flushAll();
    }

    @EventHandler
    private void onSend(PacketEvent.Send event) {
        if (releasing) return; // don't re-hold the packets we're releasing

        Packet<?> packet = event.packet;

        boolean hold = (fakeLag.get() && delayOutgoing.get())
            || (delayOutgoing.get() && packet instanceof KeepAliveC2SPacket);
        if (!hold) return;

        held.addLast(new Held(packet, System.currentTimeMillis()));
        event.cancel();
    }

    @EventHandler
    private void onReceive(PacketEvent.Receive event) {
        if (applyingIn || !delayInbound.get() || !fakeLag.get()) return;   // inbound holding is part of full fake lag
        heldIn.addLast(new Held(event.packet, System.currentTimeMillis()));
        event.cancel();
    }

    /** Apply inbound packets that have waited long enough. Runs on the tick (main) thread. */
    private void flushInbound() {
        if (mc.getNetworkHandler() == null) { heldIn.clear(); return; }
        long now = System.currentTimeMillis();
        long delay = useTicks.get() ? inboundTicks.get() * 50L : (long) effectiveDelay();
        applyingIn = true;
        try {
            while (!heldIn.isEmpty()) {
                Held h = heldIn.peekFirst();
                if (h.time() + delay > now) break;
                heldIn.pollFirst();
                try { ((Packet) h.packet()).apply(mc.getNetworkHandler()); } catch (Throwable ignored) {}
            }
        } finally { applyingIn = false; }
    }

    private double effectiveDelay() {
        return realistic.get() && currentDelay >= 0 ? currentDelay : delayMs.get();
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        updateDelay();
        flushDue();
        flushInbound();
    }

    /** Random-walk the effective delay within [min%, max%] of the baseline, moving up to change-per-tick% of the range each tick. */
    private void updateDelay() {
        double base = delayMs.get();
        if (!realistic.get()) { currentDelay = base; return; }
        double lo = base * minPercent.get() / 100.0;
        double hi = base * maxPercent.get() / 100.0;
        if (hi < lo) { double t = lo; lo = hi; hi = t; }
        if (currentDelay < 0) currentDelay = Math.min(Math.max(base, lo), hi); // seed at baseline
        double step = (hi - lo) * changePerTick.get() / 100.0;
        currentDelay += (rng.nextDouble() * 2.0 - 1.0) * step; // randomly add or subtract, up to one step
        if (currentDelay < lo) currentDelay = lo;
        if (currentDelay > hi) currentDelay = hi;
    }

    private void flushDue() {
        if (mc.getNetworkHandler() == null) return;

        long now = System.currentTimeMillis();
        long delay = useTicks.get() ? outgoingTicks.get() * 50L : (long) effectiveDelay();

        releasing = true;
        try {
            // FIFO: entries are time-ordered, so once the oldest isn't due, stop.
            while (!held.isEmpty()) {
                Held h = held.peekFirst();
                if (h.time() + delay > now) break;
                held.pollFirst();
                mc.getNetworkHandler().sendPacket(h.packet());
            }
        } finally {
            releasing = false;
        }
    }

    private void flushAll() {
        if (mc.getNetworkHandler() == null) {
            held.clear();
            heldIn.clear();
            return;
        }
        applyingIn = true;
        try { while (!heldIn.isEmpty()) { try { ((Packet) heldIn.pollFirst().packet()).apply(mc.getNetworkHandler()); } catch (Throwable ignored) {} } }
        finally { applyingIn = false; }
        releasing = true;
        try {
            while (!held.isEmpty()) {
                mc.getNetworkHandler().sendPacket(held.pollFirst().packet());
            }
        } finally {
            releasing = false;
        }
    }

    @EventHandler
    private void onCombatLagSend(PacketEvent.Send event) {
        if (combatLag.get()) combat.onPacketSend(event);
    }

    @EventHandler
    private void onCombatLagReceive(PacketEvent.Receive event) {
        if (combatLag.get()) combat.onPacketReceive(event);
    }

    @EventHandler
    private void onCombatLagTick(TickEvent.Pre event) {
        if (combatLag.get()) combat.tick();
    }

    @EventHandler
    private void onCombatLagRender(Render3DEvent event) {
        if (combatLag.get()) combat.render(event);
    }

    /** Combat fake lag: the old client's fake lag. Holds only your movement packets for a moment, so the server sees you a little behind, and lets anything you do (hits, clicks, chat) flush them straight away. */
    private final class CombatLag {
        private static final String DYNAMIC = "Dynamic";
        private static final String ALWAYS = "Always";
        private static final double AIM_CONE_DEGREES = 30.0;
        private static final double TOWARDS = 0.02;
        private static final int BOX_COLOR = -43691;

        private final Deque<CombatLag.Held> held = new ArrayDeque<>();
        private boolean releasing;
        private ClientPlayNetworkHandler heldFor;
        private volatile Vec3d serverFeet;
        private volatile boolean lagNow;
        void onEnable() {
            synchronized (this.held) {
                this.held.clear();
            }

            this.serverFeet = null;
        }
        void onDisable() {
            this.lagNow = false;
            this.releaseAll();
        }
        void onPacketSend(meteordevelopment.meteorclient.events.packets.PacketEvent.Send event) {
            if (!this.releasing) {
                Packet<?> packet = event.packet;
                if (this.lagNow && !acts(packet)) {
                    synchronized (this.held) {
                        if (this.held.isEmpty()) {
                            this.heldFor = mc.getNetworkHandler();
                        }

                        this.held.addLast(new CombatLag.Held(packet, System.currentTimeMillis()));
                    }

                    event.cancel();
                } else {
                    this.releaseAll();
                    this.track(packet);
                }
            }
        }
        void onPacketReceive(meteordevelopment.meteorclient.events.packets.PacketEvent.Receive event) {
            if (event.packet instanceof PlayerPositionLookS2CPacket) {
                mc.execute(this::releaseAll);
            }
        }

        void tick() {
            if (mc.getNetworkHandler() != null && mc.player != null) {
                this.lagNow = this.lagging();
                if (!this.lagNow) {
                    this.releaseAll();
                } else {
                    long due = System.currentTimeMillis() - Math.round(clDelay.get().floatValue());

                    while (true) {
                        CombatLag.Held next;
                        synchronized (this.held) {
                            next = this.held.peekFirst();
                            if (next == null || next.at() > due) {
                                return;
                            }

                            this.held.pollFirst();
                        }

                        this.send(next.packet());
                    }
                }
            } else {
                this.lagNow = false;
                this.drop();
            }
        }

        private boolean lagging() {
            ClientPlayerEntity player = mc.player;
            return player != null && mc.getNetworkHandler() != null && player.isAlive() ? (clMode.get() == ClMode.Always) || this.walkingAtTarget(player) : false;
        }

        private boolean walkingAtTarget(ClientPlayerEntity player) {
            Vec3d eye = player.getEyePos();
            Vec3d look = player.getRotationVec(1.0F);
            Vec3d motion = player.getVelocity();
            double reach = clRange.get().floatValue();

            for (PlayerEntity other : mc.world.getPlayers()) {
                if (other != player && MeleeAttacks.isEnemy(player, other) && !(other.distanceTo(player) > reach)) {
                    Vec3d to = other.getBoundingBox().getCenter().subtract(eye).normalize();
                    if (!(Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, look.dotProduct(to))))) > 30.0) && motion.x * to.x + motion.z * to.z > 0.02) {
                        return true;
                    }
                }
            }

            return false;
        }

        private static boolean acts(Packet<?> packet) {
            return packet instanceof PlayerInteractEntityC2SPacket
                || packet instanceof PlayerInteractBlockC2SPacket
                || packet instanceof PlayerInteractItemC2SPacket
                || packet instanceof PlayerActionC2SPacket
                || packet instanceof HandSwingC2SPacket
                || packet instanceof ClickSlotC2SPacket
                || packet instanceof ButtonClickC2SPacket
                || packet instanceof CloseHandledScreenC2SPacket
                || packet instanceof ChatMessageC2SPacket
                || packet instanceof CommandExecutionC2SPacket
                || packet instanceof ChatCommandSignedC2SPacket
                || packet instanceof RequestCommandCompletionsC2SPacket
                || packet instanceof UpdateSignC2SPacket
                || packet instanceof BookUpdateC2SPacket
                || packet instanceof CraftRequestC2SPacket
                || packet instanceof SelectMerchantTradeC2SPacket
                || packet instanceof CreativeInventoryActionC2SPacket
                || packet instanceof PickItemFromBlockC2SPacket
                || packet instanceof PickItemFromEntityC2SPacket
                || packet instanceof TeleportConfirmC2SPacket;
        }

        private void releaseAll() {
            while (true) {
                CombatLag.Held next;
                synchronized (this.held) {
                    next = this.held.pollFirst();
                }

                if (next == null) {
                    return;
                }

                this.send(next.packet());
            }
        }

        private void drop() {
            synchronized (this.held) {
                this.held.clear();
            }

            this.serverFeet = null;
        }

        private void send(Packet<?> packet) {
            ClientPlayNetworkHandler connection = mc.getNetworkHandler();
            if (connection != null && (connection == this.heldFor || this.heldFor == null)) {
                this.releasing = true;

                try {
                    connection.sendPacket(packet);
                } finally {
                    this.releasing = false;
                }

                this.track(packet);
            } else {
                this.drop();
            }
        }

        private void track(Packet<?> packet) {
            if (packet instanceof PlayerMoveC2SPacket move && move.changesPosition() && mc.player != null) {
                this.serverFeet = new Vec3d(move.getX(mc.player.getX()), move.getY(mc.player.getY()), move.getZ(mc.player.getZ()));
            }
        }

        void render(meteordevelopment.meteorclient.events.render.Render3DEvent event) {
            ClientPlayerEntity player = mc.player;
            Vec3d feet = this.serverFeet;
            boolean holding;
            synchronized (this.held) {
                holding = !this.held.isEmpty();
            }

            if (clRender.get() && player != null && feet != null && holding) {
                double half = player.getWidth() / 2.0;
                event.renderer.box(
                    feet.x - half, feet.y, feet.z - half, feet.x + half, feet.y + player.getHeight(), feet.z + half,
                    new meteordevelopment.meteorclient.utils.render.color.Color(-43691), new meteordevelopment.meteorclient.utils.render.color.Color(-43691),
                    meteordevelopment.meteorclient.renderer.ShapeMode.Lines, 0
                );
            }
        }
        private record Held(Packet<?> packet, long at) {
        }
    }

    @Override
    public String getInfoString() {
        long d = useTicks.get() ? outgoingTicks.get() * 50L : (long) effectiveDelay();
        return d + "ms";
    }
}
