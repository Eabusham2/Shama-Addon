package shama.addon.modules;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ThreadLocalRandom;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ExplosionS2CPacket;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.math.Vec3d;
import shama.addon.mixin.AccessorLocalPlayer;
import shama.addon.mixin.HandledScreenAccessor;
import shama.addon.pvp.Pvp.InputControl;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult.Type;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttackRangeComponent;
import net.minecraft.util.math.Box;
import shama.addon.pvp.Pvp.Rotation;
import shama.addon.pvp.PvpKit.CombatMacroLock;
import shama.addon.pvp.Pvp.MeleeAttacks;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.component.type.PiercingWeaponComponent;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import shama.addon.mixin.AccessorCombatMinecraft;
import shama.addon.pvp.Pvp.ServerRotation;
import shama.addon.pvp.Pvp;
import shama.addon.pvp.PvpKit;

/**
 * Combat Extras++ — small combat helpers in one module, each with its own on/off switch.
 *   bow-spam / auto-exp / d-tap : quick bow, XP and obsidian helpers.
 *   friend guard    : holds back any hit (or spear stab) on a player on your friends list.
 *   hover totem     : with a container open, swaps the totem under your cursor into your offhand.
 *   jump reset      : jumps on the tick knockback lands, so you take less of it.
 *   knockback delay : takes some hits' knockback a random moment late.
 *   triggerbot      : the old client's triggerbot — hits the enemy under your crosshair once your swing is charged.
 */
public class CombatExtras extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Boolean> bowSpam = sg.add(new BoolSetting.Builder().name("bow-spam").description("Rapidly fire the bow.").defaultValue(false).build());
    private final Setting<Boolean> autoExp = sg.add(new BoolSetting.Builder().name("auto-exp").description("Automatically throw XP bottles.").defaultValue(false).build());
    private final Setting<Boolean> dTap = sg.add(new BoolSetting.Builder().name("d-tap").description("Double-tap to trigger.").defaultValue(false).build());

    private final SettingGroup sgFriend = settings.createGroup("Friend guard");
    private final Setting<Boolean> friendGuard = sgFriend.add(new BoolSetting.Builder().name("friend-guard").description("Stops you from hitting players on your friends list, including spear stabs.").defaultValue(false).build());
    private final Setting<Boolean> friendHint = sgFriend.add(new BoolSetting.Builder().name("friend-guard-hint").description("Say on the action bar when a hit on a friend was held back.").defaultValue(true).visible(friendGuard::get).build());

    private final SettingGroup sgTotem = settings.createGroup("Hover totem");
    private final Setting<Boolean> hoverTotem = sgTotem.add(new BoolSetting.Builder().name("hover-totem").description("With any container open, swaps the totem under your cursor into your offhand.").defaultValue(false).build());
    private final Setting<Boolean> hotbarRefill = sgTotem.add(new BoolSetting.Builder().name("hotbar-refill").description("Once the offhand already holds a totem, put hovered totems into a hotbar slot instead.").defaultValue(false).visible(hoverTotem::get).build());
    private final Setting<Integer> hotbarSlot = sgTotem.add(new IntSetting.Builder().name("hotbar-slot").description("Hotbar slot (1-9) that hotbar refill fills.").defaultValue(1).range(1, 9).sliderRange(1, 9).visible(() -> hoverTotem.get() && hotbarRefill.get()).build());

    private final SettingGroup sgJump = settings.createGroup("Jump reset");
    private final Setting<Boolean> jumpReset = sgJump.add(new BoolSetting.Builder().name("jump-reset").description("Jumps on the tick knockback lands to take less of it. Only while you sprint forward on the ground.").defaultValue(false).build());

    private final SettingGroup sgKb = settings.createGroup("Knockback delay");
    private final Setting<Boolean> knockbackDelay = sgKb.add(new BoolSetting.Builder().name("knockback-delay (risky)").description("Takes some hits' knockback a random moment late: a little in the air, longer on the ground. Delayed knockback is something anti-cheats look for.").defaultValue(false).build());
    private final Setting<Double> kbChance = sgKb.add(new DoubleSetting.Builder().name("kb-chance").description("Chance a hit's knockback is delayed (%).").defaultValue(40).range(0, 100).sliderRange(0, 100).visible(knockbackDelay::get).build());
    private final Setting<Integer> kbAirMin = sgKb.add(new IntSetting.Builder().name("kb-air-min").description("Shortest delay while in the air (ms).").defaultValue(50).range(0, 500).sliderRange(0, 500).visible(knockbackDelay::get).build());
    private final Setting<Integer> kbAirMax = sgKb.add(new IntSetting.Builder().name("kb-air-max").description("Longest delay while in the air (ms).").defaultValue(100).range(0, 500).sliderRange(0, 500).visible(knockbackDelay::get).build());
    private final Setting<Integer> kbGroundMin = sgKb.add(new IntSetting.Builder().name("kb-ground-min").description("Shortest delay while on the ground (ms).").defaultValue(200).range(0, 1000).sliderRange(0, 1000).visible(knockbackDelay::get).build());
    private final Setting<Integer> kbGroundMax = sgKb.add(new IntSetting.Builder().name("kb-ground-max").description("Longest delay while on the ground (ms).").defaultValue(250).range(0, 1000).sliderRange(0, 1000).visible(knockbackDelay::get).build());
    private final Setting<Boolean> kbWaterCheck = sgKb.add(new BoolSetting.Builder().name("kb-not-in-water").description("Never delay knockback while you are in water.").defaultValue(false).visible(knockbackDelay::get).build());
    private final Setting<Boolean> kbOnlyFights = sgKb.add(new BoolSetting.Builder().name("kb-only-near-enemies").description("Only delay knockback with an enemy player within 6 blocks.").defaultValue(true).visible(knockbackDelay::get).build());

    public enum WTapMode {
        W_Tap("W Tap"), S_Tap("S Tap");

        private final String label;

        WTapMode(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgFastXp = settings.createGroup("Fast XP");
    private final Setting<Boolean> fastXp = sgFastXp.add(new BoolSetting.Builder().name("fast-xp").description("Throw experience bottles faster while you hold use with them in hand, by cutting the right-click delay. Unlike auto-exp it only throws while you hold the key.").defaultValue(false).build());
    private final Setting<Integer> fastXpDelay = sgFastXp.add(new IntSetting.Builder().name("fast-xp-delay").description("Ticks between throws. 0 throws every tick.").defaultValue(0).range(0, 3).sliderRange(0, 3).visible(fastXp::get).build());

    private final SettingGroup sgWTap = settings.createGroup("W tap");
    private final Setting<Boolean> wTap = sgWTap.add(new BoolSetting.Builder().name("w-tap").description("Right after a sprint hit, let go of forward for a moment so your sprint resets and the next hit knocks back too.").defaultValue(false).onChanged(v -> { if (!v) this.tap.taps = 0; }).build());
    private final Setting<WTapMode> wTapMode = sgWTap.add(new EnumSetting.Builder<WTapMode>().name("w-tap-mode").description("W Tap lets go of forward; S Tap also presses back for the moment.").defaultValue(WTapMode.W_Tap).visible(wTap::get).build());
    private final Setting<Integer> wTapHold = sgWTap.add(new IntSetting.Builder().name("w-tap-hold").description("Ticks to keep forward released.").defaultValue(1).range(1, 3).sliderRange(1, 3).visible(wTap::get).build());

    public enum TbCrits {
        Off("Off"), Smart("Smart"), Only("Only");

        private final String label;

        TbCrits(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgTb = settings.createGroup("Triggerbot");
    private final Setting<Boolean> triggerbot = sgTb.add(new BoolSetting.Builder().name("triggerbot").description("Hit the enemy under your crosshair once your swing is fully charged, after a short reaction delay, timing crits when it can. You still aim; it only clicks.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.trigger.onEnable(); else this.trigger.onDisable(); } }).build());
    private final Setting<Integer> tbReaction = sgTb.add(new IntSetting.Builder().name("tb-reaction").description("Ticks to wait after a new target comes under the crosshair before the first hit (a little random spread is added).").defaultValue(3).range(0, 10).sliderRange(0, 10).visible(triggerbot::get).build());
    private final Setting<TbCrits> tbCrits = sgTb.add(new EnumSetting.Builder<TbCrits>().name("tb-crits").description("Off hits as soon as charged; Smart waits briefly for a crit when you are in the air or jumping; Only hits on crits alone.").defaultValue(TbCrits.Smart).visible(triggerbot::get).build());
    private final Setting<Boolean> tbHoldAttack = sgTb.add(new BoolSetting.Builder().name("tb-hold-attack").description("Only hit while you are holding the attack button.").defaultValue(false).visible(triggerbot::get).build());
    private final Setting<Boolean> tbPlayers = sgTb.add(new BoolSetting.Builder().name("tb-players").description("Hit players.").defaultValue(true).visible(triggerbot::get).build());
    private final Setting<Boolean> tbHostiles = sgTb.add(new BoolSetting.Builder().name("tb-hostiles").description("Hit hostile mobs.").defaultValue(false).visible(triggerbot::get).build());
    private final Setting<Boolean> tbInvisible = sgTb.add(new BoolSetting.Builder().name("tb-invisible").description("Hit invisible targets too.").defaultValue(false).visible(triggerbot::get).build());
    private final Setting<Boolean> tbWeaponsOnly = sgTb.add(new BoolSetting.Builder().name("tb-weapons-only").description("Only hit while holding a sword, axe, mace or other melee weapon.").defaultValue(true).visible(triggerbot::get).build());

    private static volatile CombatExtras active;
    private final Triggerbot trigger = new Triggerbot();

    private final SettingGroup sgAim = settings.createGroup("Aim assist");
    private final Setting<Boolean> aimAssist = sgAim.add(new BoolSetting.Builder().name("aim-assist").description("The old client's aim assist: while you move the mouse, eases your crosshair onto the nearest enemy player in range at a slightly random pace. It only adds to your own mouse movement, never turns you against it, and stops while you mine or use an item.").defaultValue(false).onChanged(v -> { if (!v) this.assist.follow(null); }).build());
    private final Setting<Double> aimRange = sgAim.add(new DoubleSetting.Builder().name("aim-range").description("How far away a player can be, in blocks.").defaultValue(4.0).range(3, 6).sliderRange(3, 6).decimalPlaces(1).visible(aimAssist::get).build());
    private final Setting<Integer> aimFov = sgAim.add(new IntSetting.Builder().name("aim-fov").description("How wide a cone in front of you to pick players from, in degrees.").defaultValue(60).range(10, 180).sliderRange(10, 180).visible(aimAssist::get).build());
    private final Setting<Integer> aimSpeed = sgAim.add(new IntSetting.Builder().name("aim-speed").description("Most it turns your view, in degrees per second.").defaultValue(60).range(10, 180).sliderRange(10, 180).visible(aimAssist::get).build());
    private final Setting<Boolean> aimWeaponsOnly = sgAim.add(new BoolSetting.Builder().name("aim-weapons-only").description("Only help while holding a sword, axe, mace or other melee weapon.").defaultValue(true).visible(aimAssist::get).build());
    private final Setting<Boolean> aimVertical = sgAim.add(new BoolSetting.Builder().name("aim-vertical").description("Also ease your view up and down, not only side to side.").defaultValue(true).visible(aimAssist::get).build());

    private final AimAssist assist = new AimAssist();
    private final FriendGuard guard = new FriendGuard();
    private final JumpReset jump = new JumpReset();
    private final KnockbackDelay kb = new KnockbackDelay();
    private final WTap tap = new WTap();

    public CombatExtras() { super(shama.addon.ShamaAddon.COMBAT, "combat-extras++", "Small combat helpers: bow-spam, auto-exp, fast XP, d-tap, W-tap, friend guard, hover totem, jump reset, knockback delay and a triggerbot and aim assist."); }

    @Override
    public void onActivate() {
        active = this;
        if (triggerbot.get()) trigger.onEnable();
        guard.lastHintAt = 0L;
        jump.pending = false;
        synchronized (kb.held) { kb.held.clear(); }
    }

    @Override
    public void onDeactivate() {
        active = null;
        if (triggerbot.get()) trigger.onDisable();
        assist.follow(null);
        tap.taps = 0;
        jump.pending = false;
        mc.execute(() -> kb.applyDue(true));
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (knockbackDelay.get()) {
            kb.fightNear = mc.player != null && kb.enemyNear(mc.player);
            kb.applyDue(false);
        } else if (!kb.held.isEmpty()) {
            kb.applyDue(true);
        }
        if (jumpReset.get()) jump.onTick();
        if (hoverTotem.get()) HoverTotem.onTick(hotbarRefill.get(), hotbarSlot.get());

        if (mc.player == null || mc.interactionManager == null) return;

        if (bowSpam.get() && mc.player.getMainHandStack().isOf(Items.BOW) && mc.options.useKey.isPressed()) {
            mc.interactionManager.stopUsingItem(mc.player);          // release
            mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND); // redraw
        }
        if (autoExp.get()) {
            int s = InvUtils.findInHotbar(Items.EXPERIENCE_BOTTLE).slot();
            if (s >= 0) { int sel = mc.player.getInventory().getSelectedSlot(); InvUtils.swap(s, false); mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND); InvUtils.swap(sel, false); }
        }
        if (dTap.get() && mc.player.getMainHandStack().getItem().toString().contains("sword") && mc.options.useKey.isPressed()) {
            int s = InvUtils.findInHotbar(Items.OBSIDIAN).slot();
            if (s >= 0 && mc.crosshairTarget instanceof net.minecraft.util.hit.BlockHitResult hit) {
                int sel = mc.player.getInventory().getSelectedSlot();
                InvUtils.swap(s, false);
                mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit);
                InvUtils.swap(sel, false);
            }
        }
    }

    /** Knockback delay holds the packet on the network thread, before the game applies it. */
    @EventHandler
    private void onReceive(PacketEvent.Receive event) {
        if (knockbackDelay.get()) kb.onPacketReceive(event);
        if (jumpReset.get()) jump.onPacketApplied(event.packet);
    }

    // ------------------------------------------------------------------ friend guard

    /** Called by the interaction-manager mixin before an attack goes out. */
    public static boolean friendGuardIntercepts(PlayerEntity attacker, Entity target) {
        CombatExtras m = active;
        return m != null && m.friendGuard.get() && FriendGuard.intercepts(m, attacker, target);
    }

    /** Called by the interaction-manager mixin before a spear stab goes out. */
    public static boolean friendGuardInterceptsStab(ClientPlayerEntity player) {
        CombatExtras m = active;
        return m != null && m.friendGuard.get() && FriendGuard.interceptsStab(m, player);
    }

    private static final class FriendGuard {
        private static final long HINT_COOLDOWN_MS = 1500L;
        private long lastHintAt;

        static boolean intercepts(CombatExtras host, PlayerEntity attacker, Entity target) {
            if (!(target instanceof PlayerEntity friend) || friend == attacker) {
                return false;
            } else if (attacker == MinecraftClient.getInstance().player && MeleeAttacks.isFriend(friend)) {
                host.guard.hint(host, friend);
                return true;
            } else {
                return false;
            }
        }

        static boolean interceptsStab(CombatExtras host, ClientPlayerEntity player) {
            if (player != null) {
                Entity friend = MeleeAttacks.stabTarget(player, entity -> entity instanceof PlayerEntity other && MeleeAttacks.isFriend(other));
                if (friend == null) {
                    return false;
                } else {
                    host.guard.hint(host, (PlayerEntity)friend);
                    return true;
                }
            } else {
                return false;
            }
        }

        private void hint(CombatExtras host, PlayerEntity friend) {
            if (host.friendHint.get()) {
                long now = System.currentTimeMillis();
                if (now - this.lastHintAt >= HINT_COOLDOWN_MS) {
                    this.lastHintAt = now;
                    MinecraftClient mc = MinecraftClient.getInstance();
                    if (mc.player != null) mc.player.sendMessage(Text.literal("Held back your hit on " + friend.getGameProfile().name()), true);
                }
            }
        }
    }

    // ------------------------------------------------------------------ hover totem

    private static final class HoverTotem {
        static void onTick(boolean hotbarRefill, int hotbarSlot) {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.interactionManager != null && !player.isInCreativeMode()) {
                if (mc.currentScreen instanceof HandledScreen<?> screen && clickSafe(player)) {
                    ScreenHandler menu = screen.getScreenHandler();
                    Slot hovered = ((HandledScreenAccessor)screen).shama$focusedSlot();
                    if (hovered != null && menu.getCursorStack().isEmpty() && hovered.getStack().isOf(Items.TOTEM_OF_UNDYING)) {
                        if (hovered.inventory != player.getInventory() || hovered.getIndex() != 40) {
                            int swapButton;
                            if (!player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)) {
                                swapButton = 40;
                            } else {
                                if (!hotbarRefill) {
                                    return;
                                }

                                swapButton = hotbarSlot - 1;
                                if (player.getInventory().getStack(swapButton).isOf(Items.TOTEM_OF_UNDYING)) {
                                    return;
                                }
                            }

                            mc.interactionManager.clickSlot(menu.syncId, hovered.id, swapButton, SlotActionType.SWAP, player);
                        }
                    }
                }
            }
        }

        /** Inventory clicks only while standing still, the way a player would click. */
        static boolean clickSafe(ClientPlayerEntity player) {
            AccessorLocalPlayer sent = (AccessorLocalPlayer)player;
            PlayerInput input = sent.shama$lastSentInput();
            return !sent.shama$wasSprinting() && !input.comp_3159() && !input.comp_3160() && !input.comp_3161() && !input.comp_3162() && !input.comp_3163() && !input.sneak();
        }
    }

    // ------------------------------------------------------------------ jump reset

    private static final class JumpReset {
        private static final double MIN_KNOCKBACK = 0.1;
        private volatile boolean pending;

        void onPacketApplied(Packet<?> packet) {
            if (packet instanceof EntityVelocityUpdateS2CPacket motion) {
                ClientPlayerEntity player = MinecraftClient.getInstance().player;
                if (player != null && motion.getEntityId() == player.getId()) {
                    Vec3d knockback = motion.getVelocity();
                    if (knockback.horizontalLength() >= MIN_KNOCKBACK && knockback.y > 0.0) {
                        this.pending = true;
                    }
                }
            }
        }

        void onTick() {
            if (this.pending) {
                this.pending = false;
                MinecraftClient mc = MinecraftClient.getInstance();
                ClientPlayerEntity player = mc.player;
                if (player != null && mc.currentScreen == null) {
                    if (player.isOnGround() && player.isSprinting() && player.input.playerInput.comp_3159()) {
                        if (!player.isTouchingWater() && !player.isInLava() && !player.isClimbing() && !player.hasVehicle() && !player.isGliding()) {
                            InputControl.jump();
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ knockback delay

    private final class KnockbackDelay {
        private static final double FIGHT_RANGE = 6.0;
        private final Deque<Held> held = new ArrayDeque<>();
        private ClientPlayNetworkHandler heldFor;
        private volatile boolean fightNear;

        void onPacketReceive(PacketEvent.Receive event) {
            ClientPlayerEntity player = mc.player;
            if (player != null && pushesMe(event.packet, player)) {
                boolean waiting;
                synchronized (this.held) {
                    waiting = !this.held.isEmpty();
                }

                if (waiting || this.delays(player)) {
                    boolean ground = player.isOnGround();
                    long wait = waiting ? 0L : randomBetween(ground ? kbGroundMin.get() : kbAirMin.get(), ground ? kbGroundMax.get() : kbAirMax.get());
                    synchronized (this.held) {
                        if (this.held.isEmpty()) {
                            this.heldFor = player.networkHandler;
                        }

                        long due = Math.max(System.currentTimeMillis() + wait, this.held.isEmpty() ? 0L : this.held.peekLast().due());
                        this.held.addLast(new Held(event.packet, due));
                    }

                    event.cancel();
                }
            }
        }

        private static boolean pushesMe(Packet<?> packet, ClientPlayerEntity player) {
            return packet instanceof EntityVelocityUpdateS2CPacket motion
                ? motion.getEntityId() == player.getId()
                : packet instanceof ExplosionS2CPacket explode && explode.comp_2884().isPresent();
        }

        private boolean delays(ClientPlayerEntity player) {
            if (kbWaterCheck.get() && player.isTouchingWater()) {
                return false;
            } else {
                return kbOnlyFights.get() && !this.fightNear ? false : ThreadLocalRandom.current().nextDouble(100.0) < kbChance.get();
            }
        }

        private boolean enemyNear(ClientPlayerEntity player) {
            for (PlayerEntity other : player.getEntityWorld().getPlayers()) {
                if (other != player && other.distanceTo(player) <= FIGHT_RANGE && MeleeAttacks.isEnemy(player, other)) {
                    return true;
                }
            }

            return false;
        }

        private static long randomBetween(float a, float b) {
            long low = Math.round(Math.min(a, b));
            long high = Math.round(Math.max(a, b));
            return high <= low ? low : ThreadLocalRandom.current().nextLong(low, high + 1L);
        }

        @SuppressWarnings("unchecked")
        private void applyDue(boolean all) {
            ClientPlayNetworkHandler connection = mc.getNetworkHandler();
            long now = System.currentTimeMillis();

            while (true) {
                Held next;
                synchronized (this.held) {
                    next = this.held.peekFirst();
                    if (next == null || !all && next.due() > now) {
                        return;
                    }

                    this.held.pollFirst();
                    if (connection == null || connection != this.heldFor) {
                        this.held.clear();
                        return;
                    }
                }

                ((Packet<ClientPlayNetworkHandler>)next.packet()).apply(connection);
            }
        }
    }

    private record Held(Packet<?> packet, long due) {
    }

    // ------------------------------------------------------------------ fast xp and w tap

    /** Triggerbot, last in the tick so the other combat helpers have had their turn first. */
    @EventHandler(priority = meteordevelopment.orbit.EventPriority.LOWEST)
    private void onTriggerbotTick(TickEvent.Pre event) {
        if (triggerbot.get()) trigger.onTick();
    }

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.LOWEST)
    private void onFastXpTick(TickEvent.Pre event) {
        if (fastXp.get()) FastXp.onTick(fastXpDelay.get());
    }

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.HIGH)
    private void onWTapTick(TickEvent.Pre event) {
        if (wTap.get()) tap.onTick();
    }

    @EventHandler
    private void onAimAssistTick(TickEvent.Pre event) {
        if (aimAssist.get()) assist.onTick();
    }

    /** When the mouse mixin last asked, to time the frames the way the game does for mouse turning. */
    private static long lastNudgeNanos;

    /** Called by the mouse mixin each frame with your own turn; returns extra turn to add, or null to leave it alone. */
    public static double[] aimNudge(ClientPlayerEntity player, double userYaw, double userPitch) {
        long now = System.nanoTime();
        double seconds = lastNudgeNanos == 0L ? 0.0 : (now - lastNudgeNanos) / 1.0E9;
        lastNudgeNanos = now;
        CombatExtras m = active;
        if (m == null || !m.aimAssist.get()) return null;
        if (meteordevelopment.meteorclient.systems.modules.Modules.get().isActive(meteordevelopment.meteorclient.systems.modules.render.FreeLook.class)) return null;
        return m.assist.nudge(player, userYaw, userPitch, seconds);
    }

    /** Called by the interaction mixin just before an attack packet goes out. */
    public static void wTapBeforeAttack(PlayerEntity player, Entity target) {
        CombatExtras m = active;
        if (m != null && m.wTap.get()) m.tap.beforeAttack(player, target);
    }

    /** Called by the interaction mixin once an attack has gone out. */
    public static void wTapAfterAttack() {
        CombatExtras m = active;
        if (m != null && m.wTap.get()) m.tap.afterAttack();
    }

    /** Called by the interaction mixin once a spear stab has gone out. */
    public static void wTapAfterStab() {
        CombatExtras m = active;
        if (m != null && m.wTap.get()) m.tap.afterStab();
    }

    /** The old client's FastXP: cuts the right-click delay while you hold use with experience bottles. */
    private static final class FastXp {
        static void onTick(int delay) {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.currentScreen == null && mc.options.useKey.isPressed()) {
                if (!player.isUsingItem() && holdsXp(player)) {
                    AccessorCombatMinecraft access = (AccessorCombatMinecraft)mc;
                    int wait = access.shama$rightClickDelay();
                    if (!ServerRotation.pending() && !MeleeAttacks.actedThisTick(player)) {
                        if (wait > delay + 1) {
                            access.shama$setRightClickDelay(delay + 1);
                        }
                    } else {
                        access.shama$setRightClickDelay(Math.max(wait, 2));
                        KeyBinding use = mc.options.useKey;

                        while (use.wasPressed()) {
                        }
                    }
                }
            }
        }

        private static boolean holdsXp(ClientPlayerEntity player) {
            ItemStack main = player.getMainHandStack();
            return main.isOf(Items.EXPERIENCE_BOTTLE) || player.getOffHandStack().isOf(Items.EXPERIENCE_BOTTLE) && !(main.getItem() instanceof BlockItem);
        }
    }

    /** The old client's W tap: resets your sprint right after a sprint hit so the next hit knocks back too. */
    private final class WTap {
        private boolean sprintHit;
        private int taps;
        private int tapTick;

        void beforeAttack(PlayerEntity player, Entity target) {
            ClientPlayerEntity self = MinecraftClient.getInstance().player;
            this.sprintHit = player == self
                && self.isSprinting()
                && MeleeAttacks.charge(self) > 0.9F
                && target instanceof LivingEntity
                && self.input.playerInput.comp_3159();
        }

        void afterAttack() {
            if (this.sprintHit) {
                this.start(MinecraftClient.getInstance().player);
            }
        }

        void afterStab() {
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            if (player.isSprinting() && player.input.playerInput.comp_3159()) {
                if (MeleeAttacks.stabTarget(player, entity -> PiercingWeaponComponent.canHit(player, entity)) != null) {
                    this.start(player);
                }
            }
        }

        void onTick() {
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            if (player == null) {
                this.taps = 0;
            } else {
                if (this.taps > 0 && player.age != this.tapTick) {
                    this.apply();
                }
            }
        }

        private void start(ClientPlayerEntity player) {
            this.taps = wTapHold.get();
            this.tapTick = player.age;
            this.apply();
        }

        private void apply() {
            InputControl.releaseForward(wTapMode.get() == WTapMode.S_Tap);
            this.taps--;
        }
    }

    /** Triggerbot: the old client's triggerbot. Hits whatever enemy is under your crosshair once your swing is charged, after a human-like reaction delay. */
    private final class Triggerbot {
        private static final String CRITS_OFF = "Off";
        private static final String CRITS_SMART = "Smart";
        private static final String CRITS_ONLY = "Only";
        private static final int TRACK_GRACE_TICKS = 4;
        private static final int SMART_MAX_WAIT_TICKS = 12;







        private int ticks;
        private int trackedId = -1;
        private int seenTick;
        private int reactionDoneTick;
        private int chargedTick = -1;
        private int chargePause;
        private int critWait;
        private int critWaitTick = -1;


            void onEnable() {
            this.reset();
        }

            void onDisable() {
            this.reset();
        }

        private void reset() {
            this.ticks = 0;
            this.trackedId = -1;
            this.seenTick = 0;
            this.reactionDoneTick = 0;
            this.chargedTick = -1;
            this.chargePause = 0;
            this.critWait = 0;
            this.critWaitTick = -1;
        }
        void onTick() {
            this.ticks++;
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            if (!MeleeAttacks.canAct(mc)) {
                this.trackedId = -1;
            } else {
                this.trackCharge(player);
                EntityHitResult hit = MeleeAttacks.crosshairHit(mc);
                if (tbHoldAttack.get() && this.trackedId != -1 && mc.crosshairTarget != null && mc.crosshairTarget.getType() == Type.MISS) {
                    MeleeAttacks.takeAttackClicks(mc);
                }

                if (hit != null && hit.getEntity() instanceof LivingEntity target && this.isTarget(player, target)) {
                    if (target.getId() != this.trackedId) {
                        this.trackedId = target.getId();
                        this.reactionDoneTick = this.ticks + tbReaction.get().intValue() + MeleeAttacks.spread(2);
                    }

                    this.seenTick = this.ticks;
                    boolean smash = AttributeSwap.maceSmashReady(player, target);
                    if (this.ticks >= this.reactionDoneTick && (smash || this.chargedTick >= 0 && this.ticks - this.chargedTick >= this.chargePause)) {
                        if (!tbHoldAttack.get() || mc.options.attackKey.isPressed()) {
                            if (!tbWeaponsOnly.get() || MeleeAttacks.isMeleeWeapon(player.getMainHandStack())) {
                                if (!CombatMacroLock.heldByOther(CombatExtras.this) && !MeleeAttacks.wastedOnShield(player, target)) {
                                    if (mc.attackCooldown <= 0 && !MeleeAttacks.clickPending(mc) && !MeleeAttacks.rightClickComing(mc) && !ServerRotation.pending()
                                        )
                                     {
                                        boolean stabbing = player.getMainHandStack().contains(DataComponentTypes.PIERCING_WEAPON);
                                        if (stabbing || smash || this.critsAllow(mc, player, target)) {
                                            if (stabbing) {
                                                hit = this.stabHit(player, target);
                                                if (hit == null) {
                                                    return;
                                                }
                                            }

                                            if (stabbing ? MeleeAttacks.stab(mc, hit) : MeleeAttacks.attack(mc, hit)) {
                                                this.chargedTick = -1;
                                                if (smash) {
                                                    AttributeSwap.maceNoteSmash();
                                                }

                                                MeleeAttacks.claimTick(mc);
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (this.ticks - this.seenTick > 4) {
                        this.trackedId = -1;
                    }
                }
            }
        }

        private void trackCharge(ClientPlayerEntity player) {
            if (MeleeAttacks.charge(player) < 1.0F) {
                this.chargedTick = -1;
            } else if (this.chargedTick < 0) {
                this.chargedTick = this.ticks;
                this.chargePause = MeleeAttacks.spread(1);
            }
        }

        private EntityHitResult stabHit(ClientPlayerEntity player, LivingEntity target) {
            Rotation sent = ServerRotation.sent();
            if (sent == null) {
                return null;
            } else {
                AttackRangeComponent range = player.getAttackRange();
                Vec3d look = Vec3d.fromPolar(sent.pitch(), sent.yaw());
                Vec3d eye = player.getEyePos();
                Vec3d start = eye.add(look.multiply(range.getEffectiveMinRange(player)));
                Vec3d end = eye.add(look.multiply(range.getEffectiveMaxRange(player) + Math.max(0.0, player.getMovement().dotProduct(look))));
                float margin = range.comp_5262();
                Vec3d at = target.getBoundingBox().expand(margin).raycast(eye, end).orElse(null);
                if (at != null && MeleeAttacks.lineIsClear(player, eye, at)) {
                    for (Entity entity : player.getEntityWorld().getOtherEntities(player, new Box(start, end).expand(1.0))) {
                        if (entity != target
                            && entity instanceof LivingEntity other
                            && PiercingWeaponComponent.canHit(player, entity)
                            && !this.isTarget(player, other)) {
                            Box box = entity.getBoundingBox().expand(margin);
                            if (box.contains(start) || box.raycast(start, end).isPresent()) {
                                return null;
                            }
                        }
                    }

                    return new EntityHitResult(target, at);
                } else {
                    return null;
                }
            }
        }

        private boolean isTarget(ClientPlayerEntity self, LivingEntity entity) {
            if (!MeleeAttacks.isEnemy(self, entity)) {
                return false;
            } else if (entity.isInvisible() && !tbInvisible.get()) {
                return false;
            } else {
                return entity instanceof PlayerEntity ? tbPlayers.get() : tbHostiles.get() && MeleeAttacks.isHostile(entity);
            }
        }

        private boolean critsAllow(MinecraftClient mc, ClientPlayerEntity player, LivingEntity target) {
            String var4 = tbCrits.get().toString();

            return switch (var4) {
                case "Only" -> {
                    if (MeleeAttacks.airborne(player) && player.isSprinting() && player.fallDistance > 0.0) {
                        InputControl.dropSprint();
                    }

                    yield MeleeAttacks.wouldCrit(player, target);
                }
                case "Smart" -> {
                    if (MeleeAttacks.wouldCrit(player, target)) {
                        yield true;
                    } else {
                        boolean jumping = player.isOnGround() && mc.options.jumpKey.isPressed() && !player.isSprinting();
                        if (!MeleeAttacks.critStance(player, target) && !jumping) {
                            yield true;
                        } else {
                            if (this.critWaitTick != this.ticks - 1) {
                                this.critWait = 0;
                            }

                            this.critWaitTick = this.ticks;
                            yield this.critWait++ >= 12;
                        }
                    }
                }
                default -> true;
            };
        }
    }

    /** Aim assist: the old client's aim assist. Eases the crosshair onto the nearest enemy player while you move the mouse. */
    private final class AimAssist {
        private static final long LAST_HIT_MS = 1500L;
        private static final double STICK_RANGE = 0.5;
        private static final double STICK_FOV = 1.3;
        private static final long MOUSE_IDLE_MS = 150L;
        private static final double[] STILL = new double[]{0.0, 0.0};
        private static final long MINING_QUIET_MS = 250L;
        private PlayerEntity target;
        private double pace;
        private double pendingYaw;
        private double pendingPitch;
        private long movedAt;
        private double userYawSign;
        private double userPitchSign;
        private long minedAt;

        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            if (mc.interactionManager != null && mc.interactionManager.isBreakingBlock()) {
                this.minedAt = net.minecraft.util.Util.getMeasuringTimeMs();
            }

            if (MeleeAttacks.canAct(mc)
                && !player.isUsingItem()
                && !mc.options.useKey.isPressed()
                && (!aimWeaponsOnly.get() || MeleeAttacks.isMeleeWeapon(player.getMainHandStack()))
                && !ServerRotation.pending()
                && !CombatMacroLock.heldByOther(this)
                && net.minecraft.util.Util.getMeasuringTimeMs() - this.minedAt >= MINING_QUIET_MS) {
                this.follow(this.choose(mc, player));
            } else {
                this.follow(null);
            }
        }

        double[] nudge(ClientPlayerEntity player, double userYaw, double userPitch, double seconds) {
            long now = net.minecraft.util.Util.getMeasuringTimeMs();
            if (userYaw != 0.0 || userPitch != 0.0) {
                this.movedAt = now;
            }

            if (userYaw != 0.0) {
                this.userYawSign = Math.signum(userYaw);
            }

            if (userPitch != 0.0) {
                this.userPitchSign = Math.signum(userPitch);
            }

            Rotation want = this.target != null && now - this.movedAt <= MOUSE_IDLE_MS ? this.aim(player, player.getEyePos(), core(this.target)) : null;
            if (want == null) {
                this.pendingYaw = 0.0;
                this.pendingPitch = 0.0;
                this.userYawSign = 0.0;
                this.userPitchSign = 0.0;
                return STILL;
            } else {
                double dt = Math.min(seconds, 0.05);
                float yawError = net.minecraft.util.math.MathHelper.wrapDegrees(want.yaw() - player.getYaw());
                float pitchError = aimVertical.get() ? want.pitch() - player.getPitch() : 0.0F;
                if (this.userYawSign * yawError < 0.0) {
                    yawError = 0.0F;
                }

                if (this.userPitchSign * pitchError < 0.0) {
                    pitchError = 0.0F;
                }

                double cap = aimSpeed.get() * this.pace * dt;
                double ease = 1.0 - Math.exp(-12.0 * dt);
                double k = Pvp.RotationUtils.mouseScale(MinecraftClient.getInstance(), player);
                double degreesPerCount = (float) k * 0.15F;
                this.pendingYaw = this.pendingYaw + net.minecraft.util.math.MathHelper.clamp(yawError * ease, -cap, cap) / degreesPerCount;
                this.pendingPitch = this.pendingPitch + net.minecraft.util.math.MathHelper.clamp(pitchError * ease * 0.6, -cap, cap) / degreesPerCount;
                long yawCounts = (long) this.pendingYaw;
                long pitchCounts = (long) this.pendingPitch;
                this.pendingYaw -= yawCounts;
                this.pendingPitch -= pitchCounts;
                return new double[]{yawCounts * k, pitchCounts * k};
            }
        }

        void follow(PlayerEntity next) {
            if (next != this.target) {
                this.target = next;
                this.pace = ThreadLocalRandom.current().nextDouble(0.85, 1.15);
                this.pendingYaw = 0.0;
                this.pendingPitch = 0.0;
            }
        }

        private PlayerEntity choose(MinecraftClient mc, ClientPlayerEntity player) {
            Vec3d eye = player.getEyePos();
            double halfFov = aimFov.get() / 2.0;
            if (PvpKit.CombatTarget.lastHit(LAST_HIT_MS) instanceof PlayerEntity hit && this.offAngle(player, eye, hit, aimRange.get()) <= halfFov) {
                return hit;
            } else if (this.target != null
                && this.target.getEntityWorld() == player.getEntityWorld()
                && this.offAngle(player, eye, this.target, aimRange.get() + STICK_RANGE) <= halfFov * STICK_FOV) {
                return this.target;
            } else {
                PlayerEntity best = null;
                double bestAngle = halfFov;

                for (PlayerEntity candidate : mc.world.getPlayers()) {
                    double angle = this.offAngle(player, eye, candidate, aimRange.get());
                    if (!(angle > bestAngle)) {
                        best = candidate;
                        bestAngle = angle;
                    }
                }

                return best;
            }
        }

        private double offAngle(ClientPlayerEntity player, Vec3d eye, PlayerEntity candidate, double reach) {
            if (MeleeAttacks.isEnemy(player, candidate) && (!candidate.isInvisible() || armourShows(candidate))) {
                if (eye.distanceTo(PvpKit.TargetingUtils.closestPoint(eye, candidate.getBoundingBox())) > reach) {
                    return Double.MAX_VALUE;
                } else {
                    Box core = core(candidate);
                    if (!MeleeAttacks.lineIsClear(player, eye, core.getCenter())) {
                        return Double.MAX_VALUE;
                    } else {
                        Rotation want = this.aim(player, eye, core);
                        return want == null ? 0.0 : Pvp.RotationUtils.angleTo(Pvp.RotationUtils.entityRotation(player), want);
                    }
                }
            } else {
                return Double.MAX_VALUE;
            }
        }

        private Rotation aim(ClientPlayerEntity player, Vec3d eye, Box core) {
            Vec3d view = player.getRotationVec(1.0F);
            if (core.raycast(eye, eye.add(view.multiply(aimRange.get() + 1.0))).isPresent()) {
                return null;
            } else {
                Vec3d near = PvpKit.TargetingUtils.closestPoint(eye.add(view.multiply(eye.distanceTo(core.getCenter()))), core);
                return Pvp.RotationUtils.fromTo(eye, near);
            }
        }

        private static boolean armourShows(PlayerEntity player) {
            for (net.minecraft.entity.EquipmentSlot slot : net.minecraft.entity.EquipmentSlot.VALUES) {
                if (slot.isArmorSlot() && !player.getEquippedStack(slot).isEmpty()) {
                    return true;
                }
            }

            return false;
        }

        private static Box core(PlayerEntity player) {
            Box box = player.getBoundingBox();
            return box.contract(box.getLengthX() * 0.25, box.getLengthY() * 0.1, box.getLengthX() * 0.25);
        }
    }
}
