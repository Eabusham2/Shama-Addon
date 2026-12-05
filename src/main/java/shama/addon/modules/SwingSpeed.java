package shama.addon.modules;

import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.orbit.EventHandler;

import java.lang.reflect.Field;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import meteordevelopment.meteorclient.events.meteor.KeyEvent;
import meteordevelopment.meteorclient.events.meteor.MouseClickEvent;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.misc.input.KeyAction;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemDisplayContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.Identifier;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;
import shama.addon.mixin.AccessorHandPlayerModel;
import shama.addon.util.Bridge;
import shama.addon.util.Knife.FirstPersonArm;
import shama.addon.util.Knife.InspectAnimation;
import shama.addon.util.Knife.KnifeMaterial;
import shama.addon.util.Knife.KnifeMesh;
import shama.addon.util.Knife.KnifeSkin;
import shama.addon.util.Knife.SlashTrail;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import shama.addon.pvp.PvpKit.CombatTarget;

/**
 * Swing Speed — controls how fast your arm swings, and how your hand looks: a 3D arm holding the item and CS-style
 * knife skins with inspect animations.
 *   Custom : a fixed swing duration in ticks (lower = faster).
 *   Auto   : each swing lasts exactly as long as it takes to mine the block you're
 *            looking at (1 / break-speed), or your attack-cooldown time when you're not
 *            aimed at a block (interact/attack) — so the animation always matches the
 *            real action instead of a flat number.
 */
public class SwingSpeed extends Module {
    public enum Mode { Speed, Custom, Auto }
    public enum AutoIdle { AttackCooldown, CustomTicks }

    private final SettingGroup sg = settings.getDefaultGroup();

    public enum HmItems {
        All_Items("All Items"), Weapons_Tools("Weapons & Tools");

        private final String label;

        HmItems(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgHm = settings.createGroup("3D hand");
    private final Setting<Boolean> hand3d = sgHm.add(new BoolSetting.Builder().name("3d-hand").description("Show your own arm holding the item in first person: swords, tools, items and blocks.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.hand.onEnable(); else this.hand.onDisable(); } }).build());
    private final Setting<HmItems> hmItems = sgHm.add(new EnumSetting.Builder<HmItems>().name("hand-items").description("Which held items get the arm: everything, or only weapons and tools.").defaultValue(HmItems.All_Items).visible(hand3d::get).build());
    private final Setting<Boolean> hmMainHand = sgHm.add(new BoolSetting.Builder().name("main-hand").description("Show the arm for your main hand.").defaultValue(true).visible(hand3d::get).build());
    private final Setting<Boolean> hmOffHand = sgHm.add(new BoolSetting.Builder().name("off-hand").description("Show the arm for your off hand.").defaultValue(true).visible(hand3d::get).build());

    public enum WiSkin {
        None("None"), Butterfly("Butterfly"), Karambit("Karambit"), Katana("Katana");

        private final String label;

        WiSkin(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }
    public enum WiStyle {
        Classic("Classic"), Twirl("Twirl");

        private final String label;

        WiStyle(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }
    public enum WiItems {
        Swords("Swords"), Weapons("Weapons"), Any_Item("Any Item");

        private final String label;

        WiItems(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgWi = settings.createGroup("CS knife");
    private final Setting<Boolean> csKnife = sgWi.add(new BoolSetting.Builder().name("cs-knife").description("Knife skins for your sword and CS-style inspects on a key (F by default). Hold the key to keep the knife spinning.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.knife.onEnable(); else this.knife.onDisable(); } }).build());
    private final Setting<Keybind> wiKey = sgWi.add(new KeybindSetting.Builder().name("inspect-key").description("Key that plays the inspect animation. Hold it to keep spinning.").defaultValue(Keybind.fromKey(70)).visible(csKnife::get).build());
    private final Setting<WiSkin> wiSkin = sgWi.add(new EnumSetting.Builder<WiSkin>().name("skin").description("Which knife your sword turns into. None keeps the sword and only plays the inspect.").defaultValue(WiSkin.Butterfly).visible(csKnife::get).build());
    private final Setting<WiStyle> wiStyle = sgWi.add(new EnumSetting.Builder<WiStyle>().name("inspect-style").description("Inspect animation for items that are not a knife.").defaultValue(WiStyle.Classic).visible(csKnife::get).build());
    private final Setting<WiItems> wiItems = sgWi.add(new EnumSetting.Builder<WiItems>().name("inspect-items").description("Which items can be inspected: swords, swords and other weapons, or anything you hold.").defaultValue(WiItems.Swords).visible(csKnife::get).build());
    private final Setting<Double> wiSpeed = sgWi.add(new DoubleSetting.Builder().name("inspect-speed").description("How fast the inspect plays.").defaultValue(1).range(0.5, 2).sliderRange(0.5, 2).decimalPlaces(2).visible(csKnife::get).build());
    private final Setting<Double> wiKnifeSize = sgWi.add(new DoubleSetting.Builder().name("knife-size").description("Size of the knife in your hand.").defaultValue(1).range(0.5, 2).sliderRange(0.5, 2).decimalPlaces(2).visible(() -> csKnife.get() && !(wiSkin.get() == WiSkin.None)).build());
    private final Setting<Boolean> wiShowArm = sgWi.add(new BoolSetting.Builder().name("show-arm").description("Draw your own arm holding the knife or tool.").defaultValue(true).visible(csKnife::get).build());
    private final Setting<Boolean> wiDeploy = sgWi.add(new BoolSetting.Builder().name("deploy").description("Play the draw animation when you switch to the knife.").defaultValue(true).visible(() -> csKnife.get() && !(wiSkin.get() == WiSkin.None)).build());
    private final Setting<Boolean> wiSlashTrail = sgWi.add(new BoolSetting.Builder().name("slash-trail").description("Leave a glowing trail behind the blade when you swing.").defaultValue(true).visible(csKnife::get).build());
    private final Setting<Double> wiTrailLength = sgWi.add(new DoubleSetting.Builder().name("trail-length").description("How long the slash trail lasts, in seconds.").defaultValue(0.14).range(0.05, 0.35).sliderRange(0.05, 0.35).decimalPlaces(2).visible(() -> csKnife.get() && wiSlashTrail.get()).build());
    private final Setting<Boolean> wiSparkles = sgWi.add(new BoolSetting.Builder().name("sparkles").description("A small sparkle runs along the blade during the inspect.").defaultValue(true).visible(() -> csKnife.get() && !(wiSkin.get() == WiSkin.None)).build());
    private final Setting<Boolean> wiSneakSkips = sgWi.add(new BoolSetting.Builder().name("sneak-skips").description("Holding sneak lets the inspect key go through to the game instead.").defaultValue(true).visible(csKnife::get).build());
    private final Setting<Mode> mode = sg.add(new EnumSetting.Builder<Mode>()
        .name("mode").description("Speed = a multiplier on the normal swing. Custom = fixed ticks. Auto = time to mine the block you look at.").defaultValue(Mode.Speed).build());
    private final Setting<Double> speed = sg.add(new DoubleSetting.Builder()
        .name("speed").description("Their SwingSpeed multiplier: duration = round(vanilla / speed). Higher = faster.")
        .defaultValue(1.0).range(0.1, 2.0).sliderRange(0.1, 2.0).decimalPlaces(2).visible(() -> mode.get() == Mode.Speed).build());
    private final Setting<AutoIdle> autoIdle = sg.add(new EnumSetting.Builder<AutoIdle>()
        .name("auto-idle").description("In Auto, when you are NOT aimed at a block. Custom ticks keeps the swing fast and steady; attack cooldown ties it to your weapon's recharge, which slows the animation right down between hits.")
        .defaultValue(AutoIdle.CustomTicks).visible(() -> mode.get() == Mode.Auto).build());
    private final Setting<Integer> customTicks = sg.add(new IntSetting.Builder()
        .name("swing-ticks").description("Swing duration in ticks (lower = faster). Vanilla is 6.")
        .defaultValue(3).min(1).max(200).sliderRange(1, 20)
        .visible(() -> mode.get() == Mode.Custom || (mode.get() == Mode.Auto && autoIdle.get() == AutoIdle.CustomTicks)).build());
    private final Setting<Boolean> autoInteract = sg.add(new BoolSetting.Builder()
        .name("auto-interact")
        .description("In Auto mode, swing fast whenever you use or right-click ANY item — fireworks, ender pearls, bows, fishing rods, food, buckets and so on — instead of timing the swing to your attack cooldown.")
        .defaultValue(true).visible(() -> mode.get() == Mode.Auto).build());
    private final Setting<Integer> interactTicks = sg.add(new IntSetting.Builder()
        .name("interact-ticks")
        .description("How fast the swing is when you use an item in Auto mode (lower = faster).")
        .defaultValue(3).min(1).max(20).sliderRange(1, 8)
        .visible(() -> mode.get() == Mode.Auto && autoInteract.get()).build());
    private final Setting<Integer> maxTicks = sg.add(new IntSetting.Builder()
        .name("auto-cap").description("Clamp auto swings to at most this many ticks (very hard blocks like obsidian).")
        .defaultValue(60).min(1).max(400).sliderRange(6, 200).visible(() -> mode.get() == Mode.Auto).build());

    private final HandModel hand = new HandModel();
    private final WeaponInspect knife = new WeaponInspect();
    private final SwingStyle swing = new SwingStyle();
    private int interactCooldown;   // ticks left where we still treat things as an interact swing

    public enum SwStyle {
        Slash("Slash"), Chop("Chop"), Hook("Hook"), Spin("Spin"), Double_Tap("Double Tap"), Push("Push");

        private final String label;

        SwStyle(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgSw = settings.createGroup("Swing animation");
    private final Setting<Boolean> swingAnimation = sgSw.add(new BoolSetting.Builder().name("swing-animation").description("The old client's swing animations: replace your first-person swing with a slash, chop, hook, spin, double tap or push.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.swing.onEnable(); else this.swing.onDisable(); } }).build());
    private final Setting<SwStyle> swStyle = sgSw.add(new EnumSetting.Builder<SwStyle>().name("swing-style").description("Which swing to play.").defaultValue(SwStyle.Slash).visible(swingAnimation::get).onChanged(v -> this.swing.cacheStyle()).build());
    private final Setting<Double> swTempo = sgSw.add(new DoubleSetting.Builder().name("swing-tempo").description("How fast the styled swing plays. Higher is faster.").defaultValue(1).range(0.4, 2.5).sliderRange(0.4, 2.5).decimalPlaces(2).visible(swingAnimation::get).build());
    private final Setting<Double> swIntensity = sgSw.add(new DoubleSetting.Builder().name("swing-intensity").description("How far the styled swing moves your hand.").defaultValue(1).range(0.2, 2).sliderRange(0.2, 2).decimalPlaces(2).visible(swingAnimation::get).build());
    private final Setting<Boolean> swOffhand = sgSw.add(new BoolSetting.Builder().name("swing-offhand").description("Style your off-hand swing too.").defaultValue(true).visible(swingAnimation::get).build());
    private final Setting<Boolean> swCombatOnly = sgSw.add(new BoolSetting.Builder().name("swing-combat-only").description("Only style the swing while you are fighting: a hit in the last 3 seconds, or a player or monster under your crosshair.").defaultValue(false).visible(swingAnimation::get).build());

    public SwingSpeed() { super(shama.addon.ShamaAddon.PLAYER, "swing-speed++", "Controls how fast your arm swings — a set speed, a fixed duration, or auto-timed to whatever you're doing (mining a block, attacking, or using any item like fireworks). Can also show your 3D arm holding the item and turn your sword into a CS-style knife with inspect animations."); }

    // A right-click use of any item (fireworks, pearls, snowballs, bows, food, buckets, spyglass, etc.)
    // sends this packet — even the instantaneous ones — so this catches every interact type.
    @EventHandler
    private void onSendPacket(PacketEvent.Send event) {
        if (event.packet instanceof PlayerInteractItemC2SPacket) interactCooldown = 4;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (interactCooldown > 0) interactCooldown--;
    }

    private boolean interacting() {
        // continuous-use items (bow draw, food, shield, spyglass, fishing) report isUsingItem;
        // instantaneous ones (fireworks, pearls, snowballs) are caught by the packet cooldown above.
        return mc.player != null && (interactCooldown > 0 || mc.player.isUsingItem());
    }

    /** Called by HandSwingDurationMixin with the vanilla-computed duration. */
    /**
     * The mixin on getHandSwingDuration is declared with require = 0, so if that method is named
     * differently in this version it fails silently and nothing happens. This driver does the same
     * job from the tick loop by advancing the swing counter itself, so the module works either way.
     * The field is found by signature (an int named handSwingTicks) and cached.
     */
    private static Field swingField;
    private static boolean swingFieldChecked;
    private double swingCarry;

    private static Field swingDriver(Object player) {
        if (!swingFieldChecked) {
            swingFieldChecked = true;
            for (Class<?> c = player.getClass(); c != null && swingField == null; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    // At runtime the game is remapped to intermediary, so the Yarn name
                    // "handSwingTicks" is not what the field is actually called — it is
                    // "field_6252". Checking both is why this now works outside a dev environment.
                    if (f.getType() != int.class) continue;
                    String n = f.getName();
                    if (n.equals("handSwingTicks") || n.equals("field_6252")) {
                        f.setAccessible(true); swingField = f; break;
                    }
                }
            }
        }
        return swingField;
    }

    @EventHandler
    private void onSwingTick(TickEvent.Post event) {
        if (mc.player == null || !mc.player.handSwinging) { swingCarry = 0; return; }
        Field f = swingDriver(mc.player);
        if (f == null) return;
        try {
            int vanilla = 6;                       // vanilla swing length; only the ratio matters here
            int target = Math.max(1, getSwingDuration(vanilla));
            if (target >= vanilla) return;         // slower or equal: vanilla already handles it
            // advance the counter by the extra amount needed to finish in `target` ticks
            swingCarry += (double) vanilla / target - 1.0;
            int extra = (int) swingCarry;
            if (extra <= 0) return;
            swingCarry -= extra;
            f.setInt(mc.player, f.getInt(mc.player) + extra);
        } catch (Throwable ignored) {}
    }

    public int getSwingDuration(int vanilla) {
        return switch (mode.get()) {
            case Speed -> { float s = speed.get().floatValue(); if (s <= 0f) s = 0.1f; yield Math.max(1, Math.round(vanilla / s)); }
            case Custom -> customTicks.get();
            case Auto -> computeAuto(vanilla);
        };
    }

    private int computeAuto(int vanilla) {
        if (mc.player == null || mc.world == null) return vanilla;
        // Using / right-clicking any item -> snap the swing fast so the animation matches the interact.
        if (autoInteract.get() && interacting()) return clamp(interactTicks.get());
        // Aimed at a block -> make the swing last exactly as long as breaking that block takes.
        // getBlockBreakingSpeed is the fraction broken per tick, so 1/speed = ticks to break.
        if (mc.crosshairTarget instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK) {
            float s = mc.player.getBlockBreakingSpeed(mc.world.getBlockState(bh.getBlockPos()));
            if (s > 0) return clamp((int) Math.ceil(1.0f / s));   // (0 for unbreakable like bedrock -> falls through)
        }
        // Not aimed at a block -> chosen fallback
        return switch (autoIdle.get()) {
            case CustomTicks -> customTicks.get();
            case AttackCooldown -> {
                float perTick = mc.player.getAttackCooldownProgressPerTick();
                yield perTick > 0 ? clamp((int) Math.ceil(1.0f / perTick)) : vanilla;
            }
        };
    }

    private int clamp(int t) { return Math.max(1, Math.min(maxTicks.get(), t)); }

    @Override
    public void onActivate() {
        if (hand3d.get()) hand.onEnable();
        if (csKnife.get()) knife.onEnable();
        if (swingAnimation.get()) swing.onEnable();
    }

    @Override
    public void onDeactivate() {
        hand.onDisable();
        knife.onDisable();
        swing.onDisable();
    }

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.HIGH)
    private void onInspectKey(KeyEvent event) {
        if (csKnife.get()) knife.onKey(event);
    }

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.HIGH)
    private void onInspectMouse(MouseClickEvent event) {
        if (csKnife.get()) knife.onMouse(event);
    }

    @EventHandler
    private void onKnifeTick(TickEvent.Post event) {
        if (csKnife.get()) knife.onTick();
    }

    /** 3D hand: the old client's first-person arm, holding swords, tools, items and blocks. */
    public final class HandModel {
        public static volatile HandModel active;

        void onEnable() {
            active = this;
        }

        void onDisable() {
            active = null;
        }

        private boolean wantsHand(boolean mainHand) {
            return mainHand ? hmMainHand.get() : hmOffHand.get();
        }

        private boolean allItems() {
            return hmItems.get() == HmItems.All_Items;
        }

        static boolean wants(boolean mainHand) {
            HandModel module = active;
            return module != null && module.wantsHand(mainHand);
        }

        static boolean covers(ItemStack stack, boolean mainHand) {
            HandModel module = active;
            return wants(mainHand) && module != null && (module.allItems() || weaponOrTool(stack));
        }

        private static boolean weaponOrTool(ItemStack stack) {
            return stack.isIn(ItemTags.SWORDS)
                || stack.isIn(ItemTags.AXES)
                || stack.isIn(ItemTags.PICKAXES)
                || stack.isIn(ItemTags.SHOVELS)
                || stack.isIn(ItemTags.HOES)
                || stack.isIn(ItemTags.SPEARS)
                || stack.isOf(Items.MACE)
                || stack.isOf(Items.FISHING_ROD)
                || stack.isOf(Items.SHEARS)
                || stack.isOf(Items.FLINT_AND_STEEL)
                || stack.isOf(Items.BRUSH)
                || stack.isOf(Items.CARROT_ON_A_STICK)
                || stack.isOf(Items.WARPED_FUNGUS_ON_A_STICK);
        }

        public static void shoulder(MatrixStack pose, boolean right, PlayerEntityRenderer<?> renderer) {
            FirstPersonArm.shoulder(pose, right, ((AccessorHandPlayerModel)renderer.getModel()).shama$handSlim());
        }

        public static void renderArm(
            MatrixStack pose, LivingEntity holder, ItemStack stack, ItemDisplayContext context, OrderedRenderCommandQueue collector, int light, boolean mainHand
        ) {
            if (covers(stack, mainHand)) {
                FirstPersonArm.Arm arm = FirstPersonArm.arm();
                if (arm != null) {
                    FirstPersonArm.hold(pose, arm, stack, context, holder, collector, light, 0.0F, 0.0F, 0.0F);
                }
            }
        }
    }

    /** CS knife: the old client's knife skins for your sword (butterfly, karambit, katana) and CS-style inspect animations on a key; hold the key to keep the knife spinning. */
    public final class WeaponInspect {
        public static volatile WeaponInspect active;
        private static final String SWORDS = "Swords";
        private static final String WEAPONS = "Weapons";
        private static final String ANY_ITEM = "Any Item";
        private static final Identifier KNIFE_TEXTURE = Identifier.of("shama-addon", "textures/misc/knife_base.png");
        private static final float EASE_OUT_SECONDS = 0.15F;
        private static final int IDLE = 0;
        private static final int INSPECT = 1;
        private static final int DEPLOY = 2;
        private static final float[] REST = new float[16];
        private static final float SPARKLE_SIZE = 0.07F;

        private int mode = 0;
        private InspectAnimation.Clip clip;
        private KnifeSkin clipKnife;
        private long startedAt;
        private float seconds;
        private boolean easingOut;
        private long easeStartedAt;
        private float easeFrom;
        private int slot;
        private Item item;
        private int heldSlot = -1;
        private Item heldItem;
        private final float[] state = new float[16];
        private final float[] trailSample = new float[12];
        private final SlashTrail[] trails = { new SlashTrail(), new SlashTrail() };
        private final Matrix4f base = new Matrix4f();
        private final Matrix4f baseInverse = new Matrix4f();
        private final Matrix3f baseNormal = new Matrix3f();
        private boolean baseKnown;

        void onEnable() {
            this.mode = 0;
            this.heldItem = null;
            this.clearTrails();
            active = this;
        }

        void onDisable() {
            active = null;
            this.mode = 0;
            this.clearTrails();
        }

        public static void handsBegin(MatrixStack pose) {
            WeaponInspect module = active;
            if (module != null) {
                module.base.set(pose.peek().getPositionMatrix());
                module.base.invert(module.baseInverse);
                module.baseNormal.set(pose.peek().getNormalMatrix());
                module.baseKnown = true;
            }
        }

        public static boolean renderItem(
            MatrixStack pose, LivingEntity holder, ItemStack stack, ItemDisplayContext context, OrderedRenderCommandQueue collector, int light, boolean mainHand
        ) {
            WeaponInspect module = active;
            return module != null && module.render(pose, holder, stack, context, collector, light, mainHand);
        }

        void onKey(meteordevelopment.meteorclient.events.meteor.KeyEvent event) {
            if (event.action != KeyAction.Release && this.pressed(event.key(), event.action == KeyAction.Repeat)) {
                event.cancel();
            }
        }

        void onMouse(meteordevelopment.meteorclient.events.meteor.MouseClickEvent event) {
            if (event.action == KeyAction.Press && this.pressed(1000 + event.button(), false)) {
                event.cancel();
            }
        }

        private boolean pressed(int pressed, boolean repeat) {
            int bound = Bridge.keyCode(wiKey.get());
            if (Bridge.isBindable(bound) && pressed == bound) {
                MinecraftClient mc = MinecraftClient.getInstance();
                ClientPlayerEntity player = mc.player;
                if (mc.currentScreen != null || player == null || player.isSpectator()) {
                    return false;
                } else if (wiSneakSkips.get() && player.isSneaking()) {
                    return false;
                } else {
                    ItemStack held = player.getMainHandStack();
                    if (!this.inspectable(held)) {
                        return false;
                    } else {
                        if (!repeat && !player.isUsingItem()) {
                            this.start(1, player.getInventory().getSelectedSlot(), held);
                        }

                        return true;
                    }
                }
            } else {
                return false;
            }
        }

        private boolean held() {
            int bound = Bridge.keyCode(wiKey.get());
            MinecraftClient mc = MinecraftClient.getInstance();
            if (Bridge.isBindable(bound) && mc.currentScreen == null) {
                return bound >= 1000 ? GLFW.glfwGetMouseButton(mc.getWindow().getHandle(), bound - 1000) == 1 : Bridge.isKeyDown(mc.getWindow(), bound);
            } else {
                return false;
            }
        }

        private boolean inspectable(ItemStack stack) {
            if (stack.isEmpty()) {
                return false;
            } else {
                return !(wiItems.get() == WiItems.Any_Item) && !isSword(stack)
                    ? (wiItems.get() == WiItems.Weapons) && (stack.isIn(ItemTags.AXES) || stack.isIn(ItemTags.SPEARS) || stack.isOf(Items.MACE) || stack.isOf(Items.TRIDENT))
                    : true;
            }
        }

        private static boolean isSword(ItemStack stack) {
            return !stack.isEmpty() && (stack.isIn(ItemTags.SWORDS) || Registries.ITEM.getId(stack.getItem()).getPath().endsWith("_sword"));
        }

        private static boolean handheld(ItemStack stack) {
            return isSword(stack) || stack.isIn(ItemTags.AXES) || stack.isIn(ItemTags.PICKAXES) || stack.isIn(ItemTags.SHOVELS) || stack.isIn(ItemTags.HOES);
        }

        private void start(int next, int selected, ItemStack held) {
            KnifeSkin knife = isSword(held) ? KnifeSkin.of(wiSkin.get().toString()) : null;
            this.clip = next == 2 ? knife.deploy : (knife != null ? knife.inspect : InspectAnimation.clip(wiStyle.get().toString()));
            this.clipKnife = knife;
            this.mode = next;
            this.seconds = this.clip.seconds;
            this.easingOut = false;
            this.startedAt = System.nanoTime();
            this.slot = selected;
            this.item = held.getItem();
        }

        private void easeOut() {
            long now = System.nanoTime();
            this.easeFrom = Math.min(this.progress(now), 1.0F);
            this.easeStartedAt = now;
            this.easingOut = true;
        }

        void onTick() {
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            if (player == null) {
                this.mode = 0;
                this.heldItem = null;
            } else {
                ItemStack held = player.getMainHandStack();
                int selected = player.getInventory().getSelectedSlot();
                if (selected != this.heldSlot || !held.isOf(this.heldItem)) {
                    this.heldSlot = selected;
                    this.heldItem = held.getItem();
                    if (wiDeploy.get() && isSword(held) && KnifeSkin.of(wiSkin.get().toString()) != null) {
                        this.start(2, selected, held);
                    } else if (this.mode != 0 && !this.easingOut) {
                        this.easeOut();
                    }
                } else if (this.mode != 0 && !this.easingOut) {
                    if (player.handSwinging) {
                        this.mode = 0;
                    } else if (player.isUsingItem()) {
                        this.easeOut();
                    } else if (this.loopedProgress(System.nanoTime()) >= 1.0F) {
                        this.mode = 0;
                    }
                }
            }
        }

        private float progress(long now) {
            return (float)(now - this.startedAt) / 1.0E9F / (this.seconds / wiSpeed.get().floatValue());
        }

        private float loopedProgress(long now) {
            float progress = this.progress(now);
            if (this.mode == 1 && this.clip.loops() && !(progress < this.clip.loopExit) && this.held()) {
                float duration = this.seconds / wiSpeed.get().floatValue();
                long cycle = (long)((this.clip.loopExit - this.clip.loopEnter) * duration * 1.0E9F);
                if (cycle <= 0L) {
                    return progress;
                } else {
                    long over = (long)((progress - this.clip.loopExit) * duration * 1.0E9F);
                    this.startedAt += (over / cycle + 1L) * cycle;
                    return this.progress(now);
                }
            } else {
                return progress;
            }
        }

        private float animate(ItemStack stack, KnifeSkin knife, long now) {
            if (this.mode == 0 || !stack.isOf(this.item)) {
                return 0.0F;
            } else if (knife != this.clipKnife) {
                this.mode = 0;
                return 0.0F;
            } else {
                float weight = 1.0F;
                float progress;
                if (this.easingOut) {
                    float t = (float)(now - this.easeStartedAt) / 1.0E9F / 0.15F;
                    if (t >= 1.0F) {
                        this.mode = 0;
                        return 0.0F;
                    }

                    progress = this.easeFrom;
                    weight = 1.0F - t * t * (3.0F - 2.0F * t);
                } else {
                    progress = this.loopedProgress(now);
                    if (progress >= 1.0F) {
                        this.mode = 0;
                        return 0.0F;
                    }
                }

                this.clip.sample(progress, this.state);
                return weight;
            }
        }

        private boolean render(
            MatrixStack pose, LivingEntity holder, ItemStack stack, ItemDisplayContext context, OrderedRenderCommandQueue collector, int light, boolean mainHand
        ) {
            int side = context == ItemDisplayContext.FIRST_PERSON_LEFT_HAND ? -1 : 1;
            boolean sword = isSword(stack);
            KnifeSkin knife = sword ? KnifeSkin.of(wiSkin.get().toString()) : null;
            long now = System.nanoTime();
            float weight = mainHand ? this.animate(stack, knife, now) : 0.0F;
            float[] at = weight > 0.0F ? this.state : REST;
            boolean trailing = mainHand && sword && wiSlashTrail.get() && this.baseKnown;
            if (mainHand && !trailing) {
                this.clearTrails();
            }

            if (knife == null) {
                if (wiShowArm.get() && handheld(stack) || HandModel.covers(stack, mainHand)) {
                    FirstPersonArm.Arm arm = FirstPersonArm.arm();
                    if (arm != null) {
                        FirstPersonArm.hold(pose, arm, stack, context, holder, collector, light, at[0] * weight, at[1] * weight, at[2] * weight);
                    }
                }

                if (weight > 0.0F) {
                    InspectAnimation.place(pose, at, weight, side, 0.07F, 0.2F, 0.07F);
                }

                if (trailing) {
                    this.swordTrail(pose.peek().getPositionMatrix(), side);
                    this.record(now, 1);
                    this.submitGlow(collector, now, KnifeMaterial.of(stack).glow, 0.0F, null);
                }

                return false;
            } else {
                KnifeMaterial material = KnifeMaterial.of(stack);
                FirstPersonArm.Arm arm = !wiShowArm.get() && !HandModel.wants(mainHand) ? null : FirstPersonArm.arm();
                boolean slim = arm != null && arm.slim();
                pose.push();
                if (side < 0) {
                    pose.scale(-1.0F, 1.0F, 1.0F);
                }

                knife.draw(
                    pose,
                    at,
                    weight,
                    slim,
                    wiKnifeSize.get().floatValue(),
                    sink(collector, light, side, arm, mainHand && offHandFree(), material, stack.hasGlint()),
                    trailing ? this.trailSample : null
                );
                pose.pop();
                if (trailing) {
                    this.record(now, knife.streakCount());
                    float flash = wiSparkles.get() && weight > 0.0F ? knife.sparkle(at, weight) : 0.0F;
                    this.submitGlow(collector, now, material.glow, flash, knife);
                }

                return true;
            }
        }

        private static KnifeSkin.Sink sink(
            OrderedRenderCommandQueue collector, int light, int side, FirstPersonArm.Arm arm, boolean otherFree, KnifeMaterial material, boolean foil
        ) {
            final RenderLayer solid = RenderLayers.entityCutoutNoCull(KNIFE_TEXTURE);
            final int[] palette = material.palette;
            return new KnifeSkin.Sink() {
                public void part(MatrixStack part, KnifeMesh mesh, KnifeMesh.Shine shine) {
                    collector.submitCustom(part, solid, (p, out) -> mesh.emit(p, out, palette, light, shine));
                    if (foil) {
                        collector.getBatchingQueue(1)
                            .submitCustom(part, RenderLayers.entityGlint(), (p, out) -> mesh.emit(p, out, palette, light, KnifeMesh.Shine.NONE));
                    }
                }
                public void glow(MatrixStack part, KnifeMesh mesh, KnifeMesh.Shine shine) {
                    collector.getBatchingQueue(1)
                        .submitCustom(part, RenderLayers.eyes(KNIFE_TEXTURE), (p, out) -> mesh.emitGlow(p, out, material.glow, shine));
                }
                public void arm(MatrixStack hand, boolean other) {
                    if (arm != null && (!other || otherFree)) {
                        arm.draw(hand, side < 0 != other, collector, light);
                    }
                }
            };
        }

        private static boolean offHandFree() {
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            return player != null && player.getOffHandStack().isEmpty();
        }

        private void swordTrail(Matrix4f pose, int side) {
            Matrix4f m = new Matrix4f(pose)
                .translate(side * 1.13F / 16.0F, 0.2F, 0.070625F)
                .rotate(new Quaternionf().rotationXYZ(0.0F, (float) (-Math.PI / 2), 0.43633232F))
                .scale(0.68F)
                .translate(-0.5F, -0.5F, -0.5F);
            Vector3f p = m.transformPosition(0.3125F, 0.3125F, 0.5F, new Vector3f());
            this.trailSample[0] = p.x;
            this.trailSample[1] = p.y;
            this.trailSample[2] = p.z;
            m.transformPosition(0.96875F, 0.96875F, 0.5F, p);
            this.trailSample[3] = p.x;
            this.trailSample[4] = p.y;
            this.trailSample[5] = p.z;
        }

        private void record(long now, int streaks) {
            Vector3f p = new Vector3f();

            for (int s = 0; s < this.trails.length; s++) {
                if (s >= streaks) {
                    this.trails[s].clear();
                } else {
                    for (int i = s * 6; i < s * 6 + 6; i += 3) {
                        this.baseInverse.transformPosition(this.trailSample[i], this.trailSample[i + 1], this.trailSample[i + 2], p);
                        this.trailSample[i] = p.x;
                        this.trailSample[i + 1] = p.y;
                        this.trailSample[i + 2] = p.z;
                    }

                    this.trails[s].add(now, this.trailSample, s * 6);
                }
            }
        }

        private void clearTrails() {
            for (SlashTrail trail : this.trails) {
                trail.clear();
            }
        }

        private void submitGlow(OrderedRenderCommandQueue collector, long now, int glow, float flash, KnifeSkin knife) {
            long lifetime = (long)(wiTrailLength.get().floatValue() * 1.0E9F);
            int streaks = knife != null ? knife.streakCount() : 1;
            boolean showing = flash > 0.0F;

            for (int s = 0; s < streaks && !showing; s++) {
                showing = !this.trails[s].isEmpty(now, lifetime);
            }

            if (showing) {
                float tipX = this.trailSample[3];
                float tipY = this.trailSample[4];
                float tipZ = this.trailSample[5];
                float turn = (float)(now % 6283185307L) / 1.0E9F * 1.5F;
                MatrixStack hand = new MatrixStack();
                hand.peek().getPositionMatrix().set(this.base);
                hand.peek().getNormalMatrix().set(this.baseNormal);
                collector.getBatchingQueue(1).submitCustom(hand, RenderLayers.eyes(KNIFE_TEXTURE), (p, out) -> {
                    for (int s = 0; s < streaks; s++) {
                        this.trails[s].emit(p, out, now, lifetime, glow, knife != null ? knife.streakStrength(s) : 1.0F);
                    }

                    if (flash > 0.0F) {
                        SlashTrail.sparkle(p, out, tipX, tipY, tipZ, 0.07F * flash, turn, glow, flash);
                    }
                });
            }
        }
    }

    /** Swing animation: the old client's first-person swing styles, with their own tempo and strength. */
    public final class SwingStyle {
        public static volatile SwingStyle active;
        private int styleIndex;
        private boolean styled;

        void onEnable() {
            this.cacheStyle();
            this.latch();
            active = this;
        }

        void onDisable() {
            active = null;
        }

        private void cacheStyle() {
            this.styleIndex = Math.max(0, swStyle.get().ordinal());
        }

        public void latch() {
            this.styled = !swCombatOnly.get() || inCombat();
        }

        private static boolean inCombat() {
            if (CombatTarget.lastHit(3000L) != null) {
                return true;
            } else {
                Entity looked = MinecraftClient.getInstance().targetedEntity;
                return (looked instanceof PlayerEntity || looked instanceof Monster) && looked.isAlive();
            }
        }

        public boolean covers(boolean mainHand) {
            return (mainHand || swOffhand.get()) && this.styled;
        }

        public int swingTicks(int ticks) {
            return !this.styled ? ticks : Math.max(1, Math.round(ticks / swTempo.get().floatValue()));
        }

        public void pose(MatrixStack pose, float progress, int side) {
            if (!(progress <= 0.0F) && !(progress >= 1.0F)) {
                float k = swIntensity.get().floatValue();
                switch (this.styleIndex) {
                    case 1:
                        ankh(pose, progress, side, k);
                        break;
                    case 2:
                        sickle(pose, progress, side, k);
                        break;
                    case 3:
                        scarab(pose, progress, side, k);
                        break;
                    case 4:
                        horus(pose, progress, side, k);
                        break;
                    case 5:
                        sphinx(pose, progress, side, k);
                        break;
                    default:
                        khopesh(pose, progress, side, k);
                }
            }
        }

        private static void khopesh(MatrixStack pose, float t, int side, float k) {
            float a = crest(t, 0.3F) * k;
            pose.translate(side * -0.3F * a, 0.05F * MathHelper.sin((float) Math.PI * t) * k, -0.1F * a);
            pose.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(side * 64.0F * a));
            pose.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side * 48.0F * a));
            pose.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-14.0F * a));
        }

        private static void ankh(MatrixStack pose, float t, int side, float k) {
            float raise = t < 0.28F ? MathHelper.sin((float) Math.PI * t / 0.28F) * k : 0.0F;
            float strike = t <= 0.18F ? 0.0F : crest((t - 0.18F) / 0.82F, 0.28F) * k;
            pose.translate(side * -0.06F * strike, 0.16F * raise - 0.1F * strike, 0.06F * raise - 0.24F * strike);
            pose.multiply(RotationAxis.POSITIVE_X.rotationDegrees(30.0F * raise - 105.0F * strike));
            pose.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side * 10.0F * strike));
        }

        private static void sickle(MatrixStack pose, float t, int side, float k) {
            float a = crest(t, 0.42F);
            float hook = a * a * k;
            a *= k;
            pose.translate(side * -0.1F * a, -0.24F * a, -0.06F * a);
            pose.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side * -100.0F * a));
            pose.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(side * 30.0F * hook));
            pose.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-25.0F * a));
        }

        private static void scarab(MatrixStack pose, float t, int side, float k) {
            float turn = (float) (Math.PI * 2) * t;
            float cos = MathHelper.cos(turn);
            float sin = MathHelper.sin(turn);
            float body = MathHelper.sin((float) Math.PI * t) * k;
            float r = 0.17F * k;
            pose.translate(side * r * 0.6F * (cos - 1.0F), r * sin, -0.12F * body);
            pose.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side * 40.0F * sin * k));
            pose.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-40.0F * body));
        }

        private static void horus(MatrixStack pose, float t, int side, float k) {
            float beat = MathHelper.sin((float) (Math.PI * 2) * t);
            float w = beat * beat * (t < 0.5F ? 1.0F : 0.65F) * k;
            pose.translate(side * -0.08F * w, 0.06F * w, -0.1F * w);
            pose.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(side * 26.0F * w));
            pose.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-50.0F * w));
            pose.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side * -22.0F * w));
        }

        private static void sphinx(MatrixStack pose, float t, int side, float k) {
            float a = (0.5F - 0.5F * MathHelper.cos((float) (Math.PI * 2) * t)) * k;
            pose.translate(0.0F, -0.06F * a, -0.1F * a);
            pose.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-24.0F * a));
            pose.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(side * 10.0F * a));
        }

        private static float crest(float t, float peak) {
            if (t <= 0.0F || t >= 1.0F) {
                return 0.0F;
            } else if (t < peak) {
                float u = 1.0F - t / peak;
                return 1.0F - u * u * u;
            } else {
                float u = (t - peak) / (1.0F - peak);
                return 1.0F - u * u * (3.0F - 2.0F * u);
            }
        }
    }

    @Override public String getInfoString() { return mode.get().name().toLowerCase(); }
}
