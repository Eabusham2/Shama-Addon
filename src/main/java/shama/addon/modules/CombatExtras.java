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
import shama.addon.pvp.Pvp.MeleeAttacks;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.component.type.PiercingWeaponComponent;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import shama.addon.mixin.AccessorCombatMinecraft;
import shama.addon.pvp.Pvp.ServerRotation;

/**
 * Combat Extras++ — small combat helpers in one module, each with its own on/off switch.
 *   bow-spam / auto-exp / d-tap : quick bow, XP and obsidian helpers.
 *   friend guard    : holds back any hit (or spear stab) on a player on your friends list.
 *   hover totem     : with a container open, swaps the totem under your cursor into your offhand.
 *   jump reset      : jumps on the tick knockback lands, so you take less of it.
 *   knockback delay : takes some hits' knockback a random moment late.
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

    private static volatile CombatExtras active;
    private final FriendGuard guard = new FriendGuard();
    private final JumpReset jump = new JumpReset();
    private final KnockbackDelay kb = new KnockbackDelay();
    private final WTap tap = new WTap();

    public CombatExtras() { super(shama.addon.ShamaAddon.COMBAT, "combat-extras++", "Small combat helpers: bow-spam, auto-exp, fast XP, d-tap, W-tap, friend guard, hover totem, jump reset and knockback delay."); }

    @Override
    public void onActivate() {
        active = this;
        guard.lastHintAt = 0L;
        jump.pending = false;
        synchronized (kb.held) { kb.held.clear(); }
    }

    @Override
    public void onDeactivate() {
        active = null;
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

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.LOWEST)
    private void onFastXpTick(TickEvent.Pre event) {
        if (fastXp.get()) FastXp.onTick(fastXpDelay.get());
    }

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.HIGH)
    private void onWTapTick(TickEvent.Pre event) {
        if (wTap.get()) tap.onTick();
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
}
