package shama.addon.modules;

import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import shama.addon.util.Humanize;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.world.RaycastContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import meteordevelopment.meteorclient.events.entity.player.AttackEntityEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BundleS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.BlockPos.Mutable;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction.Axis;
import net.minecraft.util.math.Direction.Type;
import net.minecraft.util.math.MathHelper;
import shama.addon.pvp.Crystal.Combo;
import shama.addon.pvp.Crystal.CrystalDamage;
import shama.addon.pvp.Crystal.Crystals;
import shama.addon.pvp.Crystal.HurtClock;
import shama.addon.pvp.Crystal.LootGuard;
import shama.addon.pvp.Crystal.ShotView;
import shama.addon.pvp.Pvp.MeleeAttacks;
import shama.addon.pvp.Pvp.Rotation;
import shama.addon.pvp.Pvp.RotationUtils;
import shama.addon.pvp.Pvp.ServerRotation;
import shama.addon.pvp.PvpKit.CombatMacroLock;
import shama.addon.pvp.PvpKit.TargetingUtils;
import shama.addon.util.Bridge;

/**
 * Crystal Aura++ — auto end-crystal combat, with Horion-style extras:
 *   spam         : place + break as fast as the delays allow (no strict 1-per-cycle).
 *   multi-crystal: place on several valid bases around the target in one tick.
 *   walk-through : place/break without needing line of sight (ignores raycast occlusion).
 *
 * Flow: pick nearest player target -> find obsidian/bedrock bases next to
 * them with air above -> place crystal -> attack any crystal in range to detonate. Damage
 * gates keep you from blowing yourself up.
 */
public class CrystalAura extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Double> targetRange = sg.add(new DoubleSetting.Builder().name("target-range").description("How far away a target can be (blocks).").defaultValue(8).min(1).sliderRange(2, 12).build());
    private final Setting<Double> placeRange = sg.add(new DoubleSetting.Builder().name("place-range").description("How far away you can place (blocks).").defaultValue(5).min(1).sliderRange(2, 8).build());
    private final Setting<Double> breakRange = sg.add(new DoubleSetting.Builder().name("break-range").description("How far away you can break (blocks).").defaultValue(5).min(1).sliderRange(2, 8).build());
    // ===== crystal-optim helpers, kept here as redundancy so the aura works standalone =====
    private final SettingGroup sgOptim = settings.createGroup("Helpers");
    private final Setting<Boolean> desyncFix = sgOptim.add(new BoolSetting.Builder()
        .name("desync-fix").description("Remove crystals you attack on your client straight away, so you can hit the next one without waiting for the server. Also available as the standalone crystal-optim++ module; running both is harmless.").defaultValue(true).build());
    private final Setting<Double> removeRange = sgOptim.add(new DoubleSetting.Builder()
        .name("remove-range").description("Range to client-side remove crystals within (blocks).").defaultValue(6).min(1).sliderRange(2, 8).visible(desyncFix::get).build());
    private final Setting<Boolean> showPlacement = sgOptim.add(new BoolSetting.Builder()
        .name("show-placement").description("Highlight the single best obsidian/bedrock base to place a crystal on against the nearest target.").defaultValue(false).build());
    private final Setting<SettingColor> optimColor = sgOptim.add(new ColorSetting.Builder()
        .name("placement-color").description("Colour of the best-placement highlight.").defaultValue(new SettingColor(0, 255, 120, 200)).visible(showPlacement::get).build());

    private net.minecraft.util.math.BlockPos bestSpot;

    private final SettingGroup sgBypass = settings.createGroup("Bypass");
    private final Setting<Integer> missChance = sgBypass.add(new IntSetting.Builder()
        .name("miss-chance").description("Chance (%) to skip an attack this tick, like a human misclicking. 0 = never miss (fastest but most robotic).").defaultValue(0).min(0).max(100).sliderRange(0, 50).build());
    private final Setting<Integer> timingJitter = sgBypass.add(new IntSetting.Builder()
        .name("timing-jitter").description("Randomly vary the delays by +/- this % so they aren't a perfect fixed rhythm.").defaultValue(0).min(0).max(100).sliderRange(0, 60).build());

    private final Setting<Boolean> spam = sg.add(new BoolSetting.Builder().name("max-speed").description("Place and break as fast as the delays allow.").defaultValue(true).build());
    private final Setting<Boolean> multi = sg.add(new BoolSetting.Builder().name("multi-crystal").description("Place on several bases around the target each tick.").defaultValue(false).build());
    private final Setting<Integer> multiMax = sg.add(new IntSetting.Builder().name("multi-max").description("Most crystals to place at once.").defaultValue(3).range(1, 10).sliderRange(1, 6).visible(multi::get).build());
    private final Setting<Boolean> walkThrough = sg.add(new BoolSetting.Builder().name("walk-through").description("Place/break without line of sight.").defaultValue(true).build());
    private final Setting<Boolean> autoPlace = sg.add(new BoolSetting.Builder().name("place").description("Place crystals automatically.").defaultValue(true).build());
    private final Setting<Boolean> autoBreak = sg.add(new BoolSetting.Builder().name("break").description("Break crystals automatically.").defaultValue(true).build());
    private final Setting<Integer> placeDelay = sg.add(new IntSetting.Builder().name("place-delay").description("Ticks between placements.").defaultValue(0).range(0, 20).sliderRange(0, 10).build());
    private final Setting<Integer> breakDelay = sg.add(new IntSetting.Builder().name("break-delay").description("Ticks between breaks.").defaultValue(0).range(0, 20).sliderRange(0, 10).visible(autoBreak::get).build());
    private final Setting<Double> maxSelfDamage = sg.add(new DoubleSetting.Builder().name("max-self-damage").description("Don't act if it would deal more than this much damage to you.").defaultValue(8).min(0).sliderRange(0, 20).build());

    public enum Engine { Classic, Precise }
    private final Setting<Engine> engine = sg.add(new EnumSetting.Builder<Engine>().name("engine").description("Classic is the original crystal-aura++ (the settings in this group, Helpers and Bypass). Precise picks the spot worth the most damage to the target for the least to you, works anchors in with bombaura++ on its Precise engine, turns at a human pace and keeps loot safe; its settings are in the Precise engine group.").defaultValue(Engine.Classic).onChanged(e -> engineChanged()).build());


    private final SettingGroup sgPr = settings.createGroup("Precise engine");
    private final Setting<Boolean> prRequireHold = sgPr.add(new BoolSetting.Builder().name("precise-require-hold").description("Only run while the hold key is held down.").defaultValue(false).build());
    private final Setting<Keybind> prHoldKey = sgPr.add(new KeybindSetting.Builder().name("precise-hold-key").description("Key (or mouse button) that has to be held for the aura to run when require hold is on.").defaultValue(Keybind.fromButton(3)).visible(prRequireHold::get).build());
    private final Setting<Integer> prPlaceDelay = sgPr.add(new IntSetting.Builder().name("precise-place-delay").description("Ticks to wait between placing crystals.").defaultValue(0).range(0, 10).sliderRange(0, 10).build());
    private final Setting<Integer> prBreakDelay = sgPr.add(new IntSetting.Builder().name("precise-break-delay").description("Ticks to wait between breaking crystals.").defaultValue(0).range(0, 10).sliderRange(0, 10).build());
    private final Setting<Double> prMinDamage = sgPr.add(new DoubleSetting.Builder().name("precise-min-damage").description("Least damage a crystal has to deal to the target to be worth placing or breaking.").defaultValue(4).range(0, 20).sliderRange(0, 20).decimalPlaces(1).build());
    private final Setting<Double> prMaxSelfDamage = sgPr.add(new DoubleSetting.Builder().name("precise-max-self-damage").description("Most damage a crystal may deal to you.").defaultValue(8).range(0, 20).sliderRange(0, 20).decimalPlaces(1).build());
    private final Setting<Boolean> prFacePlace = sgPr.add(new BoolSetting.Builder().name("precise-face-place").description("Allow crystals at the target's face height when they are in a hole and low on health.").defaultValue(true).build());
    private final Setting<Keybind> prForceFacePlace = sgPr.add(new KeybindSetting.Builder().name("precise-force-face-place").description("Hold this key to face-place regardless of the target's health.").defaultValue(Keybind.none()).build());
    private final Setting<Boolean> prAutoObsidian = sgPr.add(new BoolSetting.Builder().name("precise-auto-obsidian").description("Place obsidian to crystal on when there is no good spot.").defaultValue(true).build());
    private final Setting<Boolean> prSwitchBack = sgPr.add(new BoolSetting.Builder().name("precise-switch-back").description("Go back to the slot you were holding once the aura is idle.").defaultValue(true).build());
    private final Setting<Double> prTurnSpeed = sgPr.add(new DoubleSetting.Builder().name("precise-turn-speed").description("How fast the aura turns toward a spot (higher is faster).").defaultValue(4.5).range(1, 10).sliderRange(1, 10).decimalPlaces(1).build());
    private final Setting<Integer> prViewAngle = sgPr.add(new IntSetting.Builder().name("precise-view-angle").description("Only use spots within this many degrees of where you are looking.").defaultValue(90).range(30, 180).sliderRange(30, 180).build());
    private final Setting<Boolean> prHumanize = sgPr.add(new BoolSetting.Builder().name("precise-humanize").description("Turn and click at a human pace instead of snapping instantly.").defaultValue(true).build());
    private final Setting<Boolean> prProtectLoot = sgPr.add(new BoolSetting.Builder().name("precise-protect-loot").description("Never blow up a crystal next to dropped items worth keeping.").defaultValue(true).build());
    private final Setting<Boolean> prRender = sgPr.add(new BoolSetting.Builder().name("precise-render").description("Show the chosen spot with the damage it deals to the target and to you.").defaultValue(true).build());
    private final Setting<SettingColor> prRenderColor = sgPr.add(new ColorSetting.Builder().name("precise-render-color").description("Colour of the chosen-spot box.").defaultValue(new SettingColor(214, 92, 255, 255)).visible(prRender::get).build());

    private int placeTimer, breakTimer;

    public CrystalAura() {
        super(shama.addon.ShamaAddon.COMBAT, "crystal-aura++", "Places and blows end crystals for you. Also carries the helpers: crystals you hit vanish on your client straight away so you can chain into the next one, and the best spot to place is highlighted. Turn place and break off to use it as helpers only.");
    }

    @Override public void onActivate() { placeTimer = 0; breakTimer = 0; active = this; if (engine.get() == Engine.Precise) precise.onEnable(); }

    @EventHandler
    private void onOptimTick(TickEvent.Pre event) {
        if (!(engine.get() == Engine.Classic)) return;
        if (mc.player == null || mc.world == null) return;
        if (desyncFix.get() && mc.options.attackKey.isPressed()) {
            double r = removeRange.get();
            for (net.minecraft.entity.Entity e : mc.world.getEntities())
                if (e instanceof EndCrystalEntity && mc.player.distanceTo(e) <= r) e.discard();
        }
        bestSpot = null;
        if (!showPlacement.get()) return;
        net.minecraft.entity.player.PlayerEntity target = null;
        double bd = targetRange.get();
        for (net.minecraft.entity.player.PlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player || !p.isAlive()) continue;
            double d = mc.player.distanceTo(p);
            if (d < bd) { bd = d; target = p; }
        }
        if (target == null) return;
        double bestDmg = -1;
        net.minecraft.util.math.BlockPos tb = target.getBlockPos();
        for (int dx = -3; dx <= 3; dx++) for (int dy = -2; dy <= 2; dy++) for (int dz = -3; dz <= 3; dz++) {
            net.minecraft.util.math.BlockPos base = tb.add(dx, dy, dz);
            var b = mc.world.getBlockState(base).getBlock();
            if (b != net.minecraft.block.Blocks.OBSIDIAN && b != net.minecraft.block.Blocks.BEDROCK) continue;
            net.minecraft.util.math.BlockPos on = base.up();
            if (!mc.world.getBlockState(on).isAir()) continue;
            net.minecraft.util.math.Vec3d c = new net.minecraft.util.math.Vec3d(on.getX() + 0.5, on.getY() + 0.5, on.getZ() + 0.5);
            if (optimDmg(mc.player, c) > maxSelfDamage.get()) continue;
            double td = optimDmg(target, c);
            if (td > bestDmg) { bestDmg = td; bestSpot = on; }
        }
    }

    private double optimDmg(net.minecraft.entity.player.PlayerEntity e, net.minecraft.util.math.Vec3d centre) {
        double dist = Math.sqrt(e.squaredDistanceTo(centre));
        return Math.max(0, (1.0 - dist / 12.0) * 42.0);
    }

    @EventHandler
    private void onOptimRender(meteordevelopment.meteorclient.events.render.Render3DEvent event) {
        if (!(engine.get() == Engine.Classic)) return;
        if (bestSpot == null || !showPlacement.get()) return;
        var c = optimColor.get();
        event.renderer.box(bestSpot.getX(), bestSpot.getY(), bestSpot.getZ(),
            bestSpot.getX() + 1, bestSpot.getY() + 1, bestSpot.getZ() + 1,
            c, new Color(c.r, c.g, c.b, 255), meteordevelopment.meteorclient.renderer.ShapeMode.Both, 0);
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (!(engine.get() == Engine.Classic)) return;
        if (mc.player == null || mc.world == null || mc.interactionManager == null) return;
        if (placeTimer > 0) placeTimer--;
        if (breakTimer > 0) breakTimer--;

        // 1) break existing crystals in range (detonate)
        if (autoBreak.get() && breakTimer == 0) {
            for (Entity e : mc.world.getEntities()) {
                if (!(e instanceof EndCrystalEntity)) continue;
                if (mc.player.distanceTo(e) > breakRange.get()) continue;
                if (Humanize.shouldMiss(missChance.get())) { breakTimer = Humanize.jitter(breakDelay.get(), timingJitter.get()); break; }
                mc.interactionManager.attackEntity(mc.player, e);
                mc.player.swingHand(Hand.MAIN_HAND);
                breakTimer = Humanize.jitter(breakDelay.get(), timingJitter.get());
                if (!spam.get()) break;
            }
        }

        // 2) find target
        PlayerEntity target = null; double best = targetRange.get();
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player || !p.isAlive()) continue;
            double d = mc.player.distanceTo(p);
            if (d < best) { best = d; target = p; }
        }
        if (target == null) return;

        // 3) place crystal(s) on valid bases around target
        if (autoPlace.get() && placeTimer == 0) {
            int slot = meteordevelopment.meteorclient.utils.player.InvUtils.findInHotbar(Items.END_CRYSTAL).slot();
            if (slot < 0) return;
            int placed = 0, want = multi.get() ? multiMax.get() : 1;
            BlockPos tb = target.getBlockPos();
            for (int dx = -2; dx <= 2 && placed < want; dx++)
                for (int dz = -2; dz <= 2 && placed < want; dz++) {
                    BlockPos base = tb.add(dx, -1, dz);
                    if (!isBase(base)) continue;
                    BlockPos on = base.up();
                    if (!mc.world.getBlockState(on).isAir()) continue;
                    if (mc.player.getEyePos().distanceTo(Vec3d.ofCenter(base)) > placeRange.get()) continue;
                    if (crystalDamage(mc.player, Vec3d.ofCenter(on)) > maxSelfDamage.get()) continue;
                    if (!walkThrough.get() && !hasLineOfSight(base)) continue;   // walk-through OFF = must actually see the spot
                    meteordevelopment.meteorclient.utils.player.InvUtils.swap(slot, true);
                    BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(base), Direction.UP, base, false);
                    mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit);
                    mc.player.swingHand(Hand.MAIN_HAND);
                    placed++;
                    if (!spam.get() && !multi.get()) break;
                }
            if (placed > 0) placeTimer = Humanize.jitter(placeDelay.get(), timingJitter.get());
        }
    }

    /** True if nothing solid is between your eyes and this block. Only consulted when walk-through is off. */
    private boolean hasLineOfSight(BlockPos pos) {
        if (mc.player == null || mc.world == null) return false;
        Vec3d eye = mc.player.getEyePos();
        HitResult res = mc.world.raycast(new RaycastContext(eye, Vec3d.ofCenter(pos),
            RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, mc.player));
        if (res == null || res.getType() == HitResult.Type.MISS) return true;
        return res instanceof BlockHitResult bhr && bhr.getBlockPos().equals(pos);
    }

    private boolean isBase(BlockPos p) {
        var b = mc.world.getBlockState(p).getBlock();
        return b == Blocks.OBSIDIAN || b == Blocks.BEDROCK;
    }

    private double crystalDamage(PlayerEntity e, Vec3d center) {
        double dist = e.getEyePos().distanceTo(center);
        return Math.max(0, (1.0 - dist / 12.0) * 42.0); // end crystal ~6 power falloff approximation
    }

    @Override public String getInfoString() { return spam.get() ? "spam" : multi.get() ? "multi" : "on"; }

    // ------------------------------------------------------------------ precise engine

    public void useClassic() {
        engine.set(Engine.Classic);
    }

    private final PreciseEngine precise = new PreciseEngine();
    private final Bridge.Inbox inbox = new Bridge.Inbox();
    private static volatile CrystalAura active;

    /** crystal-aura++ is on with the precise engine. bombaura++'s precise engine stands back while it is. */
    public static boolean preciseOn() {
        CrystalAura m = active;
        return m != null && m.isActive() && m.engine.get() == Engine.Precise;
    }

    /** The precise engine while it is running, for the crystal bot to steer; otherwise null. */
    public static PreciseEngine engine() {
        CrystalAura m = active;
        return preciseOn() ? m.precise : null;
    }

    public boolean precise() {
        return engine.get() == Engine.Precise;
    }

    public void usePrecise() {
        engine.set(Engine.Precise);
    }

    private void engineChanged() {
        if (!isActive()) return;
        if (engine.get() == Engine.Precise) precise.onEnable();
        else precise.onDisable();
    }

    @Override
    public void onDeactivate() {
        active = null;
        inbox.clear();
        if (engine.get() == Engine.Precise) precise.onDisable();
    }

    @EventHandler
    private void onPreciseTick(TickEvent.Pre event) {
        if (engine.get() != Engine.Precise) { inbox.clear(); return; }
        inbox.drain(precise::onPacketReceive);
        precise.onTick();
    }

    @EventHandler
    private void onPreciseReceive(PacketEvent.Receive event) {
        if (engine.get() == Engine.Precise) inbox.offer(event.packet);
    }

    @EventHandler
    private void onPreciseAttack(AttackEntityEvent event) {
        if (engine.get() == Engine.Precise) precise.onAttack(event.entity);
    }

    @EventHandler
    private void onPreciseRender3D(Render3DEvent event) {
        if (engine.get() == Engine.Precise) precise.onRender3D(event);
    }

    @EventHandler
    private void onPreciseRender2D(Render2DEvent event) {
        if (engine.get() == Engine.Precise && prRender.get() && precise.view.showing()) precise.view.label();
    }

    /** The precise engine: picks the crystal spot worth the most damage to the target for the least to you, turns to it at a human pace, and keeps loot from being blown up. */
    final class PreciseEngine {
        private static final int COUNTER_CAP = 1000;
        private static final int IDLE_TICKS = 10;
        private static final float FACE_PLACE_HEALTH = 10.0F;
        private static final float FACE_PLACE_DAMAGE = 2.0F;
        private static final float ARMOR_LOW = 0.1F;
        private static final float BREAK_FACTOR = 0.6F;
        private static final double AIM_INSET = 0.1;
        private static final int MAX_BREAK_ATTEMPTS = 3;
        private static final double CHAIN_RANGE = 12.0;
        private static final int WEAPON_SETTLE_TICKS = 2;
        private static final float LOOK_BONUS = 2.0F;
        private static final int MAX_LEAD_TICKS = 5;
        private static final float LOOK_MATCH_DEGREES = 2.0F;
        private static final double PLACE_BREAK_MARGIN = 0.1;
        private static final float ONE_LOOK_BONUS = 2.0F;
        private static final float OBSIDIAN_UPGRADE_BAR = 8.0F;
        private static final float OBSIDIAN_MIN_GAIN = 5.0F;
        private static final float OBSIDIAN_MIN_RATIO = 2.0F;
        private static final float EAGER_UPGRADE_BAR = 11.0F;
        private static final float EAGER_MIN_GAIN = 3.0F;
        private static final float EAGER_MIN_RATIO = 1.4F;
        private static final double PLACE_REACH_MARGIN = 0.1;
        private static final float HELD_VIEW_BONUS = 20.0F;
















        private final ShotView view = new ShotView();
        private boolean engaged;
        private int idleTicks;
        private int savedSlot = -1;
        private int ownSlot = -1;
        private int ticksSinceBreak = 1000;
        private int ticksSincePlace = 1000;
        private int breakGap;
        private int placeGap;
        private ItemStack lastMain;
        private int mainAge = 1000;
        private int pendingBreakId = -1;
        private int pendingBreakAge = 1000;
        private BlockPos pendingObsidian;
        private int pendingObsidianAge = 1000;
        private final Int2IntOpenHashMap breakAttempts = new Int2IntOpenHashMap();
        private final Int2IntOpenHashMap doomed = new Int2IntOpenHashMap();
        private float steerMin;
        private float steerSelf;
        private int steerUntil = -1;
        private float tickMin;
        private float tickSelf;
        private int eagerUntil = -1;
        private int floorY;
        private int floorUntil = -1;
        private int tickFloor = Integer.MIN_VALUE;
        private int fastUntil = -1;
        private boolean fullSpeed;


            void onEnable() {
            this.resetState();
        }

            void onDisable() {
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            if (player != null && !MeleeAttacks.isEating() && !false) {
                this.restoreSlot(player);
            }

            this.resetState();
            this.view.clear();
        }
        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            this.ageCounters();
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.world != null) {
                LootGuard.update(mc.world, player);
            }

            if (player != null && mc.world != null && mc.interactionManager != null && !player.isDead()) {
                HurtClock.tick(player);
                this.forgetGone(mc.world);
                boolean steered = player.age <= this.steerUntil;
                this.tickMin = steered ? this.steerMin : prMinDamage.get().floatValue();
                this.tickSelf = steered ? this.steerSelf : prMaxSelfDamage.get().floatValue();
                this.tickFloor = player.age <= this.floorUntil ? this.floorY : Integer.MIN_VALUE;
                this.fullSpeed = player.age <= this.fastUntil;
                ItemStack main = player.getMainHandStack();
                if (main != this.lastMain) {
                    this.lastMain = main;
                    this.mainAge = 0;
                }

                PreciseEngine.Look look = ServerRotation.canRotate(player) ? PreciseEngine.Look.SILENT : PreciseEngine.Look.CROSSHAIR;
                boolean crystals = !prRequireHold.get() || Crystals.isKeyDown(mc, Bridge.keyCode(prHoldKey.get()));
                AnchorAura.AnchorEngine aura = AnchorAura.engine();
                boolean anchors = aura != null && look == PreciseEngine.Look.SILENT;
                if (MeleeAttacks.canAct(mc) && !player.isSpectator() && (crystals || anchors)) {
                    if (!false && !AutoCity.mining() && !CombatMacroLock.heldByOther(CrystalAura.this)) {
                        if (this.ownSlot != -1 && !this.ownsSelection(player)) {
                            this.forgetSlots();
                        }

                        ItemStack offhand = player.getOffHandStack();
                        boolean offhandUse = !Crystals.isCombatItem(offhand) && !offhand.isOf(Items.END_CRYSTAL) && !offhand.isOf(Items.OBSIDIAN);
                        if (!MeleeAttacks.rightClickComing(mc) || !offhandUse && !main.isOf(Items.RESPAWN_ANCHOR) && !main.isOf(Items.GLOWSTONE)) {
                            if (!MeleeAttacks.actedThisTick(player)
                                && MeleeAttacks.handsFree(mc, player)
                                && (this.ownsSelection(player) || mayTakeHand(player, anchors))) {
                                List<LivingEntity> enemies = Combo.enemies(mc, player);
                                if (enemies.isEmpty()) {
                                    this.disengage(mc, player);
                                } else {
                                    Rotation fixedLook = null;
                                    if (look == PreciseEngine.Look.CROSSHAIR) {
                                        fixedLook = RotationUtils.entityRotation(player);
                                        if (ServerRotation.pending() || !sameLook(ServerRotation.sent(), fixedLook)) {
                                            this.idle(mc, player);
                                            return;
                                        }
                                    }

                                    int window = Crystals.confirmWindow(mc, player);
                                    EndCrystalEntity lastHit = this.lastHit(mc.world, window);
                                    PreciseEngine.Fight fight = new PreciseEngine.Fight(
                                        player,
                                        mc.world,
                                        enemies,
                                        Combo.friends(mc, player),
                                        window,
                                        Crystals.rttTicks(mc, player),
                                        fixedLook,
                                        look == PreciseEngine.Look.SILENT ? 2.0F : 0.0F,
                                        Crystals.isKeyDown(mc, Bridge.keyCode(prForceFacePlace.get()))
                                    );
                                    Combo.Shot shot = this.choose(mc, fight, lastHit, crystals, anchors ? aura : null);
                                    if (shot == null) {
                                        this.idle(mc, player);
                                    } else {
                                        this.engage();
                                        if (shot.plan() instanceof PreciseEngine.Plan plan) {
                                            if (prRender.get()) {
                                                this.show(fight, plan);
                                            }

                                            if (!this.perform(mc, player, fight, plan, look) || look != PreciseEngine.Look.SILENT) {
                                                return;
                                            }

                                            PreciseEngine.Plan following = this.planCrystal(fight, this.lastHit(mc.world, window), 1, this.stagedBreak(fight));
                                            Rotation sent = ServerRotation.sent();
                                            this.turn(following != null && !fight.holds(following) ? fight.lookAt(following.aim()) : sent);
                                        } else {
                                            aura.show(shot);
                                            if (this.fire(mc, player, fight, aura, shot)) {
                                                ServerRotation.request(ServerRotation.sent());
                                            }
                                        }
                                    }
                                }
                            } else {
                                this.idle(mc, player);
                            }
                        } else {
                            this.disengage(mc, player);
                        }
                    } else {
                        CombatMacroLock.release(CrystalAura.this);
                    }
                } else {
                    this.disengage(mc, player);
                }
            } else {
                this.disengage(mc, null);
                Crystals.forgetRtt();
            }
        }

        public void steer(ClientPlayerEntity player, float minDamage, float maxSelf) {
            this.steerMin = minDamage;
            this.steerSelf = maxSelf;
            this.steerUntil = player.age + 2;
        }

        public void buildEagerly(ClientPlayerEntity player) {
            this.eagerUntil = player.age + 2;
        }

        public void crystalsFrom(ClientPlayerEntity player, int lowest) {
            this.floorY = lowest;
            this.floorUntil = player.age + 2;
        }

        public void fullSpeed(ClientPlayerEntity player) {
            this.fastUntil = player.age + 2;
        }
        void onRender3D(meteordevelopment.meteorclient.events.render.Render3DEvent event) {
            if (prRender.get()) {
                this.view.draw(event.renderer);
            }
        }
        void onAttack(net.minecraft.entity.Entity attacked) {
            if (attacked instanceof EndCrystalEntity crystal && crystal.getEntityWorld().isClient()) {
                this.markBreak(crystal);
            }
        }
        void onPacketReceive(Packet<?> incoming) {
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            if (player != null) {
                if (incoming instanceof BundleS2CPacket bundle) {
                    for (Packet<?> packet : bundle.getPackets()) {
                        this.note(player, packet);
                    }
                } else {
                    this.note(player, incoming);
                }

                HurtClock.note(player, incoming);
            }
        }

        private void note(ClientPlayerEntity player, Packet<?> packet) {
            if (packet instanceof EntitySpawnS2CPacket spawn && spawn.getEntityType() == EntityType.END_CRYSTAL) {
                Crystals.noteSpawn(player, BlockPos.ofFloored(spawn.getX(), spawn.getY() - 1.0, spawn.getZ()));
            }
        }

        private static boolean mayTakeHand(ClientPlayerEntity player, boolean anchors) {
            ItemStack main = player.getMainHandStack();
            return main.isOf(Items.END_CRYSTAL)
                || main.isOf(Items.OBSIDIAN)
                || Crystals.isCombatItem(main)
                || anchors && (main.isOf(Items.RESPAWN_ANCHOR) || main.isOf(Items.GLOWSTONE));
        }

        private boolean ownsSelection(ClientPlayerEntity player) {
            return this.ownSlot != -1 && player.getInventory().getSelectedSlot() == this.ownSlot;
        }

        private void engage() {
            this.engaged = true;
            this.idleTicks = 0;
            CombatMacroLock.tryAcquire(CrystalAura.this);
        }

        private void idle(MinecraftClient mc, ClientPlayerEntity player) {
            if (!this.engaged || ++this.idleTicks >= 10) {
                this.disengage(mc, player);
            }
        }

        private void disengage(MinecraftClient mc, ClientPlayerEntity player) {
            this.engaged = false;
            this.idleTicks = 0;
            CombatMacroLock.release(CrystalAura.this);
            if (player == null) {
                this.forgetSlots();
            } else if (mc.currentScreen == null && !MeleeAttacks.isEating() && !false && !MeleeAttacks.actedThisTick(player)) {
                this.restoreSlot(player);
            }
        }

        private void restoreSlot(ClientPlayerEntity player) {
            if (this.ownSlot != -1) {
                PlayerInventory inventory = player.getInventory();
                if (prSwitchBack.get()
                    && PlayerInventory.isValidHotbarIndex(this.savedSlot)
                    && this.savedSlot != this.ownSlot
                    && inventory.getSelectedSlot() == this.ownSlot) {
                    inventory.setSelectedSlot(this.savedSlot);
                }

                this.forgetSlots();
            }
        }

        private void forgetSlots() {
            this.savedSlot = -1;
            this.ownSlot = -1;
        }

        private void resetState() {
            this.engaged = false;
            this.idleTicks = 0;
            this.forgetSlots();
            this.ticksSinceBreak = 1000;
            this.ticksSincePlace = 1000;
            this.breakGap = 0;
            this.placeGap = 0;
            this.lastMain = null;
            this.mainAge = 1000;
            this.pendingBreakId = -1;
            this.pendingBreakAge = 1000;
            this.pendingObsidian = null;
            this.pendingObsidianAge = 1000;
            this.breakAttempts.clear();
            this.doomed.clear();
            Crystals.forgetRtt();
            CombatMacroLock.release(CrystalAura.this);
        }

        private void forgetGone(ClientWorld level) {
            forgetGone(level, this.breakAttempts.keySet());
            forgetGone(level, this.doomed.keySet());
        }

        private static void forgetGone(ClientWorld level, IntSet ids) {
            IntIterator iterator = ids.iterator();

            while (iterator.hasNext()) {
                if (level.getEntityById(iterator.nextInt()) == null) {
                    iterator.remove();
                }
            }
        }

        private static boolean oneLook(Vec3d eye, Box crystal, Vec3d placeAim, double reach) {
            Vec3d direction = placeAim.subtract(eye).normalize();
            return crystal.raycast(eye, eye.add(direction.multiply(reach))).isPresent();
        }

        private boolean canHostSoon(PreciseEngine.Fight fight, BlockPos base, Entity breaking) {
            BlockPos above = base.up();
            if (!fight.level.isAir(above)) {
                return false;
            } else {
                Box space = new Box(above.getX(), above.getY(), above.getZ(), above.getX() + 1.0, above.getY() + 2.0, above.getZ() + 1.0);

                for (Entity entity : fight.level.getOtherEntities(breaking, space)) {
                    if (entity.isAlive()) {
                        if (!(entity instanceof LivingEntity living) || !fight.enemies.contains(living)) {
                            return false;
                        }

                        Box then = living.getBoundingBox().offset(Combo.lead(living, fight.arriveLead));
                        boolean over = then.minY >= space.maxY;
                        boolean aside = then.maxX <= space.minX || then.minX >= space.maxX || then.maxZ <= space.minZ || then.minZ >= space.maxZ;
                        if (!over && !aside) {
                            return false;
                        }
                    }
                }

                return true;
            }
        }

        private EndCrystalEntity lastHit(ClientWorld level, int window) {
            if (this.pendingBreakId >= 0 && this.pendingBreakAge < window) {
                return level.getEntityById(this.pendingBreakId) instanceof EndCrystalEntity crystal && crystal.isAlive() ? crystal : null;
            } else {
                return null;
            }
        }

        private Combo.Shot choose(MinecraftClient mc, PreciseEngine.Fight fight, EndCrystalEntity lastHit, boolean crystals, AnchorAura.AnchorEngine aura) {
            List<Combo.Shot> shots = new ArrayList<>();
            Combo.Shot aimed = null;
            float rival = 0.0F;
            if (crystals) {
                PreciseEngine.Plan opening = this.stagedBreak(fight);
                PreciseEngine.Plan plan = this.planCrystal(fight, lastHit, 0, opening);
                if (plan != null) {
                    aimed = this.shot(fight, plan, false);
                    if (this.due(plan, 0)) {
                        shots.add(aimed);
                    }
                }

                if (aura != null && opening != null) {
                    rival = this.shot(fight, opening, true).value();
                }
            }

            if (aura != null) {
                shots.addAll(aura.shots(mc, fight.player, fight.enemies, fight.friends, fight.rtt, rival));
            }

            Combo.Shot picked = Combo.pick(shots);
            return picked != null ? picked : aimed;
        }

        private void show(PreciseEngine.Fight fight, PreciseEngine.Plan plan) {
            PreciseEngine.Side side = fight.side(plan.step());
            boolean baseToCome = plan.step() == PreciseEngine.Step.OBSIDIAN;
            Vec3d center = plan.step() == PreciseEngine.Step.BREAK ? plan.crystal().getEntityPos() : Crystals.explosionAt(plan.target());
            float most = 0.0F;

            for (CrystalDamage.Victim enemy : side.enemies) {
                most = Math.max(most, enemy.damage(center, baseToCome));
            }

            BlockPos base = plan.step() == PreciseEngine.Step.BREAK ? plan.crystal().getBlockPos().down() : plan.target();
            this.view.show(new Box(base), prRenderColor.get().getPacked(), most, side.self.damage(center, baseToCome));
        }

        private PreciseEngine.Plan planCrystal(PreciseEngine.Fight fight, EndCrystalEntity lastHit, int ahead, PreciseEngine.Plan opening) {
            PreciseEngine.Plan breakPlan = this.planBreak(fight, false);
            if (breakPlan != null && this.due(breakPlan, ahead)) {
                return breakPlan;
            } else {
                boolean staged = breakPlan != null || opening != null || Crystals.anyPlacing(fight.player, fight.window);
                PreciseEngine.Plan placePlan = staged ? null : this.planPlacement(fight, lastHit, lastHit == null);
                return placePlan != null ? placePlan : breakPlan;
            }
        }

        private PreciseEngine.Plan stagedBreak(PreciseEngine.Fight fight) {
            return this.planBreak(fight, true);
        }

        private Combo.Shot shot(PreciseEngine.Fight fight, PreciseEngine.Plan plan, boolean opening) {
            PreciseEngine.Step step = plan.step();
            Vec3d center = step == PreciseEngine.Step.BREAK ? plan.crystal().getEntityPos() : Crystals.explosionAt(plan.target());
            int readyIn = step == PreciseEngine.Step.BREAK ? 0 : (step == PreciseEngine.Step.CRYSTAL ? fight.rtt : fight.rtt + 1);
            return new Combo.Shot(
                Combo.Kind.valueOf(step.name()),
                plan.aim(),
                plan.route(),
                this.score(fight, step, center, Float.NEGATIVE_INFINITY, opening),
                kills(fight, step, center, opening),
                readyIn,
                plan
            );
        }

        private PreciseEngine.Plan planBreak(PreciseEngine.Fight fight, boolean opening) {
            double reach = fight.player.getEntityInteractionRange();
            PreciseEngine.Plan best = null;
            float bestScore = Float.NEGATIVE_INFINITY;
            Box around = fight.player.getBoundingBox().expand(reach + 2.0);

            for (EndCrystalEntity crystal : fight.level.getNonSpectatingEntities(EndCrystalEntity.class, around)) {
                if (crystal.isAlive()
                    && this.breakAttempts.get(crystal.getId()) < 3
                    && (crystal.getId() != this.pendingBreakId || this.pendingBreakAge >= fight.window)
                    && (!this.doomed.containsKey(crystal.getId()) || fight.player.age - this.doomed.get(crystal.getId()) >= fight.window)) {
                    Vec3d eye = fight.eye;
                    if (!(eye.squaredDistanceTo(TargetingUtils.closestPoint(eye, crystal.getBoundingBox())) > reach * reach)
                        && !(crystal.getY() < this.tickFloor - 0.01)) {
                        Vec3d center = crystal.getEntityPos();
                        if ((!prProtectLoot.get() || !LootGuard.near(center))
                            && !(this.bound(fight, PreciseEngine.Step.BREAK, center) + fight.lookBonus <= bestScore)) {
                            PreciseEngine.Plan plan = this.breakLook(fight, crystal);
                            if (plan != null && fight.inView(plan)) {
                                float score = this.score(fight, PreciseEngine.Step.BREAK, center, bestScore - fight.lookBonus, opening);
                                if (score != Float.NEGATIVE_INFINITY) {
                                    score += fight.lookCredit(plan);
                                    if (!(score <= bestScore)) {
                                        best = plan;
                                        bestScore = score;
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (best == null) {
                return null;
            } else {
                int weapon = Crystals.weaponRoute(fight.player);
                return weapon == -1 ? null : best.withRoute(weapon);
            }
        }

        private PreciseEngine.Plan breakLook(PreciseEngine.Fight fight, EndCrystalEntity crystal) {
            if (fight.fixedLook != null) {
                PreciseEngine.Plan plan = new PreciseEngine.Plan(
                    PreciseEngine.Step.BREAK, crystal, null, null, crystal.getBoundingBox().getCenter(), -2
                );
                return hitAlong(fight.player, plan, fight.eye, fight.fixedLook) != null ? plan : null;
            } else {
                BlockPos base = crystal.getBlockPos().down();
                if (Crystals.isBase(fight.level.getBlockState(base))) {
                    PreciseEngine.Plan throughBase = new PreciseEngine.Plan(
                        PreciseEngine.Step.BREAK, crystal, base, base, aimOnTop(fight.level, base), -2
                    );
                    if (hitAlong(fight.player, throughBase, fight.aimEye, fight.lookAt(throughBase.aim())) != null) {
                        return throughBase;
                    }
                }

                Vec3d toward = fight.towardLook(crystal.getBoundingBox().contract(0.1));
                PreciseEngine.Plan turned = new PreciseEngine.Plan(PreciseEngine.Step.BREAK, crystal, null, null, toward, -2);
                if (hitAlong(fight.player, turned, fight.aimEye, fight.lookAt(toward)) != null) {
                    return turned;
                } else {
                    Vec3d nearest = TargetingUtils.closestPoint(fight.aimEye, crystal.getBoundingBox().contract(0.1));
                    PreciseEngine.Plan plan = new PreciseEngine.Plan(PreciseEngine.Step.BREAK, crystal, null, null, nearest, -2);
                    return hitAlong(fight.player, plan, fight.aimEye, fight.lookAt(nearest)) != null ? plan : null;
                }
            }
        }

        private PreciseEngine.Plan planPlacement(PreciseEngine.Fight fight, EndCrystalEntity breaking, boolean mayLayBase) {
            PreciseEngine.Plan crystal = this.planBase(fight, PreciseEngine.Step.CRYSTAL, breaking);
            if (prAutoObsidian.get() && mayLayBase) {
                boolean eager = fight.player.age <= this.eagerUntil;
                float crystalDamage = crystal == null ? 0.0F : this.enemyDamage(fight, crystal);
                if (crystal != null && crystalDamage >= (eager ? 11.0F : 8.0F)) {
                    return crystal;
                } else {
                    PreciseEngine.Plan obsidian = this.planBase(fight, PreciseEngine.Step.OBSIDIAN, null);
                    if (obsidian != null && crystal != null) {
                        float obsidianDamage = this.enemyDamage(fight, obsidian);
                        boolean upgrade = obsidianDamage >= crystalDamage + (eager ? 3.0F : 5.0F) && obsidianDamage >= crystalDamage * (eager ? 1.4F : 2.0F);
                        return upgrade ? obsidian : crystal;
                    } else {
                        return obsidian == null ? crystal : obsidian;
                    }
                }
            } else {
                return crystal;
            }
        }

        private float enemyDamage(PreciseEngine.Fight fight, PreciseEngine.Plan plan) {
            Vec3d center = Crystals.explosionAt(plan.target());
            float most = 0.0F;

            for (CrystalDamage.Victim enemy : fight.side(plan.step()).enemies) {
                most = Math.max(most, enemy.damage(center, plan.step() == PreciseEngine.Step.OBSIDIAN));
            }

            return most;
        }

        private PreciseEngine.Plan planBase(PreciseEngine.Fight fight, PreciseEngine.Step step, EndCrystalEntity breaking) {
            ClientPlayerEntity player = fight.player;
            ClientWorld level = fight.level;
            Item item = step == PreciseEngine.Step.CRYSTAL ? Items.END_CRYSTAL : Items.OBSIDIAN;
            BlockState anyBase = Blocks.OBSIDIAN.getDefaultState();
            if (Crystals.route(player, item, anyBase, this.savedSlot) == -1) {
                return null;
            } else if (step == PreciseEngine.Step.OBSIDIAN && Crystals.route(player, Items.END_CRYSTAL, anyBase, this.savedSlot) == -1) {
                return null;
            } else {
                double placeReach = fight.placeReach;
                double breakable = player.getEntityInteractionRange() - 0.1;
                Vec3d eye = fight.eye;
                BlockPos origin = BlockPos.ofFloored(eye);
                int radius = MathHelper.ceil(placeReach);
                float cycle = step == PreciseEngine.Step.CRYSTAL && fight.lookBonus > 0.0F ? 2.0F : 0.0F;
                List<PreciseEngine.Candidate> candidates = new ArrayList<>();
                Mutable cell = new Mutable();
                Mutable below = new Mutable();

                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dy = -radius; dy <= radius; dy++) {
                        for (int dz = -radius; dz <= radius; dz++) {
                            cell.set(origin, dx, dy, dz);
                            if (cell.getY() + 1 >= this.tickFloor) {
                                BlockState state = level.getBlockState(cell);
                                if (step == PreciseEngine.Step.CRYSTAL ? Crystals.isBase(state) : state.isReplaceable()) {
                                    below.set(cell, Direction.DOWN);
                                    if ((step != PreciseEngine.Step.OBSIDIAN || level.getBlockState(below).isSideSolidFullSquare(level, below, Direction.UP))
                                        && (
                                            step == PreciseEngine.Step.CRYSTAL
                                                ? !Crystals.placing(player, cell, fight.window)
                                                : !cell.equals(this.pendingObsidian) || this.pendingObsidianAge >= fight.window
                                        )) {
                                        BlockPos base = cell.toImmutable();
                                        BlockPos clicked = step == PreciseEngine.Step.CRYSTAL ? base : below.toImmutable();
                                        Vec3d aim = aimOnTop(level, clicked);
                                        if (!(eye.squaredDistanceTo(aim) > placeReach * placeReach)) {
                                            Box crystal = Crystals.boxOn(base);
                                            if (!(eye.squaredDistanceTo(TargetingUtils.closestPoint(eye, crystal)) > breakable * breakable)
                                                && (!prProtectLoot.get() || !LootGuard.near(Crystals.explosionAt(base)))) {
                                                float bound = this.bound(fight, step, Crystals.explosionAt(base));
                                                if (bound != Float.NEGATIVE_INFINITY) {
                                                    candidates.add(
                                                        new PreciseEngine.Candidate(new PreciseEngine.Plan(step, null, clicked, base, aim, -2), bound)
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

                candidates.sort(Comparator.comparingDouble(PreciseEngine.Candidate::bound).reversed());
                PreciseEngine.Plan best = null;
                float bestScore = Float.NEGATIVE_INFINITY;

                for (PreciseEngine.Candidate candidate : candidates) {
                    if (candidate.bound() + fight.lookBonus + cycle <= bestScore) {
                        break;
                    }

                    PreciseEngine.Plan found = candidate.plan();
                    float score = this.score(fight, step, Crystals.explosionAt(found.target()), bestScore - fight.lookBonus - cycle, false);
                    if (score != Float.NEGATIVE_INFINITY
                        && level.getWorldBorder().contains(found.clicked())
                        && this.canHostSoon(fight, found.target(), step == PreciseEngine.Step.CRYSTAL ? breaking : null)) {
                        PreciseEngine.Plan plan = this.reachable(fight, found);
                        if (plan != null && fight.inView(plan)) {
                            score += fight.lookCredit(plan);
                            if (cycle > 0.0F && oneLook(fight.aimEye, Crystals.boxOn(plan.target()), plan.aim(), breakable)) {
                                score += cycle;
                            }

                            if (!(score <= bestScore)) {
                                best = plan;
                                bestScore = score;
                            }
                        }
                    }
                }

                if (best == null) {
                    return null;
                } else {
                    int route = Crystals.route(player, item, level.getBlockState(best.clicked()), this.savedSlot);
                    return route == -1 ? null : best.withRoute(route);
                }
            }
        }

        private PreciseEngine.Plan reachable(PreciseEngine.Fight fight, PreciseEngine.Plan plan) {
            if (fight.fixedLook == null) {
                BlockPos clicked = plan.clicked();
                double top = plan.aim().y;
                Vec3d near = fight.towardLook(new Box(clicked.getX() + 0.1, top, clicked.getZ() + 0.1, clicked.getX() + 1.0 - 0.1, top, clicked.getZ() + 1.0 - 0.1));
                PreciseEngine.Plan turned = new PreciseEngine.Plan(plan.step(), null, clicked, plan.target(), near, plan.route());
                if (fight.eye.squaredDistanceTo(near) <= fight.placeReach * fight.placeReach
                    && hitAlong(fight.player, turned, fight.aimEye, fight.lookAt(near)) != null) {
                    return turned;
                }
            }

            if (hitAlong(fight.player, plan, fight.aimEye, fight.lookAt(plan.aim())) != null) {
                return plan;
            } else if (plan.step() == PreciseEngine.Step.CRYSTAL && fight.fixedLook == null) {
                Vec3d middle = Vec3d.ofCenter(plan.clicked());

                for (Direction side : Type.HORIZONTAL) {
                    Vec3d face = middle.add(side.getOffsetX() * 0.4, 0.0, side.getOffsetZ() * 0.4);
                    if (!((fight.aimEye.x - face.x) * side.getOffsetX() + (fight.aimEye.z - face.z) * side.getOffsetZ() <= 0.0)) {
                        PreciseEngine.Plan aimed = new PreciseEngine.Plan(plan.step(), null, plan.clicked(), plan.target(), face, plan.route());
                        if (hitAlong(fight.player, aimed, fight.aimEye, fight.lookAt(face)) != null) {
                            return aimed;
                        }
                    }
                }

                return null;
            } else {
                return null;
            }
        }

        private static Vec3d aimOnTop(ClientWorld level, BlockPos pos) {
            double top = level.getBlockState(pos).getOutlineShape(level, pos).getMax(Axis.Y);
            return new Vec3d(pos.getX() + 0.5, pos.getY() + top - 0.1, pos.getZ() + 0.5);
        }

        private float need(LivingEntity target, boolean breaking, boolean forced) {
            float damage = !forced && (!prFacePlace.get() || !facePlaced(target)) ? this.tickMin : Math.min(2.0F, this.tickMin);
            return breaking ? damage * 0.6F : damage;
        }

        private static boolean facePlaced(LivingEntity target) {
            return CrystalDamage.health(target) <= 10.0F || Combo.inHole(target) || armorLow(target);
        }

        private static boolean armorLow(LivingEntity target) {
            for (EquipmentSlot slot : EquipmentSlot.VALUES) {
                if (slot.isArmorSlot()) {
                    ItemStack stack = target.getEquippedStack(slot);
                    if (stack.isDamageable() && stack.getMaxDamage() - stack.getDamage() <= stack.getMaxDamage() * 0.1F) {
                        return true;
                    }
                }
            }

            return false;
        }

        private float bound(PreciseEngine.Fight fight, PreciseEngine.Step step, Vec3d center) {
            float best = Float.NEGATIVE_INFINITY;

            for (CrystalDamage.Victim enemy : fight.side(step).enemies) {
                LivingEntity entity = enemy.entity();
                float upper = enemy.upperBound(center);
                if (Combo.kills(upper, entity) || !(upper < this.need(entity, step == PreciseEngine.Step.BREAK, fight.forced))) {
                    best = Math.max(best, Combo.value(upper, entity));
                }
            }

            return best;
        }

        private float score(PreciseEngine.Fight fight, PreciseEngine.Step step, Vec3d center, float toBeat, boolean opening) {
            PreciseEngine.Side side = fight.side(step);
            boolean baseToCome = step == PreciseEngine.Step.OBSIDIAN;
            float selfDamage = side.self.damage(center, baseToCome);
            if (!(selfDamage > this.tickSelf) && !CrystalDamage.endangers(fight.player, selfDamage)) {
                for (CrystalDamage.Victim friend : side.friends) {
                    float damage = friend.damage(center, baseToCome);
                    if (damage > this.tickSelf || CrystalDamage.endangers((PlayerEntity)friend.entity(), damage)) {
                        return Float.NEGATIVE_INFINITY;
                    }
                }

                float best = Float.NEGATIVE_INFINITY;

                for (CrystalDamage.Victim enemy : side.enemies) {
                    LivingEntity entity = enemy.entity();
                    float effective = effective(fight, enemy, step, center, opening);
                    if (Combo.kills(effective, entity) || !(effective < this.need(entity, step == PreciseEngine.Step.BREAK, fight.forced))) {
                        best = Math.max(best, Combo.value(effective, entity) - 0.5F * selfDamage);
                    }
                }

                return best > toBeat ? best : Float.NEGATIVE_INFINITY;
            } else {
                return Float.NEGATIVE_INFINITY;
            }
        }

        private static boolean kills(PreciseEngine.Fight fight, PreciseEngine.Step step, Vec3d center, boolean opening) {
            for (CrystalDamage.Victim enemy : fight.side(step).enemies) {
                if (Combo.kills(effective(fight, enemy, step, center, opening), enemy.entity())) {
                    return true;
                }
            }

            return false;
        }

        private static float effective(PreciseEngine.Fight fight, CrystalDamage.Victim enemy, PreciseEngine.Step step, Vec3d center, boolean opening) {
            int ahead = step == PreciseEngine.Step.BREAK ? (opening ? HurtClock.opensIn(enemy.entity(), fight.rtt) : 0) : fight.rtt;
            return HurtClock.effective(enemy, enemy.raw(center, step == PreciseEngine.Step.OBSIDIAN), ahead, fight.rtt);
        }

        private static HitResult hitAlong(ClientPlayerEntity player, PreciseEngine.Plan plan, Vec3d eye, Rotation look) {
            if (look == null) {
                return null;
            } else {
                Vec3d direction = Vec3d.fromPolar(look.pitch(), look.yaw());
                if (plan.step() == PreciseEngine.Step.BREAK) {
                    Box box = plan.crystal().getBoundingBox();
                    if (box.contains(eye)) {
                        return new EntityHitResult(plan.crystal(), eye);
                    } else {
                        Vec3d at = box.raycast(eye, eye.add(direction.multiply(player.getEntityInteractionRange()))).orElse(null);
                        return at != null && MeleeAttacks.lineIsClear(player, eye, at) ? new EntityHitResult(plan.crystal(), at) : null;
                    }
                } else {
                    ClientWorld level = (ClientWorld)player.getEntityWorld();
                    BlockState clicked = level.getBlockState(plan.clicked());
                    BlockHitResult hit = clicked.getOutlineShape(level, plan.clicked())
                        .raycast(eye, eye.add(direction.multiply(player.getBlockInteractionRange())), plan.clicked());
                    if (hit != null && MeleeAttacks.lineIsClear(player, eye, hit.getPos())) {
                        return plan.step() == PreciseEngine.Step.OBSIDIAN && !plan.target().equals(Crystals.placedObsidian(level, player, hit, clicked))
                            ? null
                            : hit;
                    } else {
                        return null;
                    }
                }
            }
        }

        private boolean perform(
            MinecraftClient mc, ClientPlayerEntity player, PreciseEngine.Fight fight, PreciseEngine.Plan plan, PreciseEngine.Look look
        ) {
            Vec3d eye = player.getEyePos();
            Rotation sent = ServerRotation.sent();
            Rotation next = look == PreciseEngine.Look.SILENT ? sent : RotationUtils.entityRotation(player);
            HitResult hit = sent == null ? null : hitAlong(player, plan, eye, sent);
            if (hit != null && next != sent && hitAlong(player, plan, eye, next) == null) {
                hit = null;
            }

            if (plan.route() != -2) {
                this.select(player, plan.route());
            }

            boolean acted = hit != null
                && this.due(plan, 0)
                && (
                    plan.step() == PreciseEngine.Step.BREAK
                        ? this.strike(mc, player, fight, plan.crystal())
                        : this.place(mc, player, plan, (BlockHitResult)hit)
                );
            if (acted) {
                MeleeAttacks.claimTick(mc);
            } else if (look == PreciseEngine.Look.SILENT) {
                this.turn(hit != null ? sent : fight.lookAt(plan.aim()));
            }

            return acted;
        }

        private boolean fire(MinecraftClient mc, ClientPlayerEntity player, PreciseEngine.Fight fight, AnchorAura.AnchorEngine aura, Combo.Shot shot) {
            if (shot.route() != -2) {
                this.select(player, shot.route());
            }

            if (!aura.ready(mc, player, shot)) {
                this.turn(fight.lookAt(shot.aim()));
                return false;
            } else {
                aura.fire(mc, player, shot);
                return true;
            }
        }

        private boolean strike(MinecraftClient mc, ClientPlayerEntity player, PreciseEngine.Fight fight, EndCrystalEntity crystal) {
            if (this.mainAge < 2 && !Crystals.enchantsAddDamage(player.getMainHandStack()) && !Crystals.dealsDamage(player, ItemStack.EMPTY)) {
                return false;
            } else if (!Crystals.strike(mc, player, crystal)) {
                return false;
            } else {
                this.markBreak(crystal);
                this.breakAttempts.addTo(crystal.getId(), 1);
                this.ticksSinceBreak = 0;
                this.breakGap = prHumanize.get() && !this.fullSpeed ? Crystals.humanGap() : 0;

                for (CrystalDamage.Victim enemy : fight.side(PreciseEngine.Step.BREAK).enemies) {
                    float raw = enemy.raw(crystal.getEntityPos(), false);
                    if (raw > 0.0F) {
                        HurtClock.shot(player, enemy.entity(), raw, crystal.getId(), fight.rtt);
                    }
                }

                Box blast = crystal.getBoundingBox().expand(12.0);

                for (EndCrystalEntity other : fight.level.getNonSpectatingEntities(EndCrystalEntity.class, blast)) {
                    if (other != crystal && other.squaredDistanceTo(crystal) <= 144.0) {
                        this.doomed.put(other.getId(), player.age);
                    }
                }

                return true;
            }
        }

        private boolean place(MinecraftClient mc, ClientPlayerEntity player, PreciseEngine.Plan plan, BlockHitResult hit) {
            if (!Crystals.rightClick(mc, player, hit)) {
                return false;
            } else {
                if (plan.step() == PreciseEngine.Step.CRYSTAL) {
                    Crystals.notePlace(player, plan.target());
                } else {
                    this.pendingObsidian = plan.target();
                    this.pendingObsidianAge = 0;
                }

                this.ticksSincePlace = 0;
                this.placeGap = prHumanize.get() && !this.fullSpeed ? Crystals.humanGap() : 0;
                return true;
            }
        }

        private void turn(Rotation look) {
            ServerRotation.request(look, this.fullSpeed ? 10.0F : prTurnSpeed.get().floatValue());
        }

        private static boolean sameLook(Rotation a, Rotation b) {
            return a != null && Math.abs(RotationUtils.yawDelta(a.yaw(), b.yaw())) <= 2.0F && Math.abs(a.pitch() - b.pitch()) <= 2.0F;
        }

        private boolean due(PreciseEngine.Plan plan, int ahead) {
            return plan.step() == PreciseEngine.Step.BREAK
                ? this.ticksSinceBreak + ahead > Math.max(prBreakDelay.get().intValue(), this.breakGap - 1)
                : this.ticksSincePlace + ahead > Math.max(prPlaceDelay.get().intValue(), this.placeGap - 1);
        }

        private void select(ClientPlayerEntity player, int slot) {
            PlayerInventory inventory = player.getInventory();
            if (this.savedSlot == -1) {
                this.savedSlot = inventory.getSelectedSlot();
            }

            inventory.setSelectedSlot(slot);
            this.ownSlot = slot;
            this.lastMain = player.getMainHandStack();
            this.mainAge = 0;
        }

        private void markBreak(EndCrystalEntity crystal) {
            this.pendingBreakId = crystal.getId();
            this.pendingBreakAge = 0;
        }

        private void ageCounters() {
            this.ticksSinceBreak = Math.min(this.ticksSinceBreak + 1, 1000);
            this.ticksSincePlace = Math.min(this.ticksSincePlace + 1, 1000);
            this.mainAge = Math.min(this.mainAge + 1, 1000);
            this.pendingBreakAge = Math.min(this.pendingBreakAge + 1, 1000);
            this.pendingObsidianAge = Math.min(this.pendingObsidianAge + 1, 1000);
        }
        private record Candidate(PreciseEngine.Plan plan, float bound) {
        }
        private final class Fight {
            final ClientPlayerEntity player;
            final ClientWorld level;
            final Vec3d eye;
            final Vec3d aimEye;
            final List<LivingEntity> enemies;
            final List<LivingEntity> friends;
            final int window;
            final int rtt;
            final Rotation fixedLook;
            final Rotation serverLook;
            final float lookBonus;
            final int arriveLead;
            private final int placeLead;
            private final int selfPlaceLead;
            final boolean forced;
            final double placeReach;
            private PreciseEngine.Side breakSide;
            private PreciseEngine.Side placeSide;

            Fight(
                ClientPlayerEntity player,
                ClientWorld level,
                List<LivingEntity> enemies,
                List<LivingEntity> friends,
                int window,
                int rtt,
                Rotation fixedLook,
                float lookBonus,
                boolean forced
            ) {
                this.player = player;
                this.level = level;
                this.eye = player.getEyePos();
                this.aimEye = fixedLook != null ? this.eye : this.eye.add(player.getVelocity());
                this.enemies = enemies;
                this.friends = friends;
                this.window = window;
                this.rtt = rtt;
                this.fixedLook = fixedLook;
                this.serverLook = ServerRotation.sent();
                this.lookBonus = lookBonus;
                this.arriveLead = Math.min(rtt, 5);
                this.placeLead = Math.min(2 * rtt, 5);
                this.selfPlaceLead = Math.min(rtt, 5);
                this.forced = forced;
                this.placeReach = player.getBlockInteractionRange() - 0.1;
            }

            PreciseEngine.Side side(PreciseEngine.Step step) {
                if (step == PreciseEngine.Step.BREAK) {
                    if (this.breakSide == null) {
                        this.breakSide = new PreciseEngine.Side(this.player, this.enemies, this.friends, this.arriveLead, 0);
                    }

                    return this.breakSide;
                } else {
                    if (this.placeSide == null) {
                        this.placeSide = new PreciseEngine.Side(this.player, this.enemies, this.friends, this.placeLead, this.selfPlaceLead);
                    }

                    return this.placeSide;
                }
            }

            Rotation lookAt(Vec3d aim) {
                return this.fixedLook != null ? this.fixedLook : RotationUtils.fromTo(this.aimEye, aim);
            }

            boolean holds(PreciseEngine.Plan plan) {
                return PreciseEngine.hitAlong(this.player, plan, this.eye, this.serverLook) != null;
            }

            float lookCredit(PreciseEngine.Plan plan) {
                return this.lookBonus > 0.0F && this.holds(plan) ? this.lookBonus : 0.0F;
            }

            boolean inView(PreciseEngine.Plan plan) {
                if (this.fixedLook == null && !(prViewAngle.get().floatValue() >= 180.0F)) {
                    float off = Math.abs(RotationUtils.yawDelta(this.player.getYaw(), RotationUtils.fromTo(this.aimEye, plan.aim()).yaw()));
                    return off <= prViewAngle.get().floatValue() || off <= prViewAngle.get().floatValue() + 20.0F && this.holds(plan);
                } else {
                    return true;
                }
            }

            Vec3d towardLook(Box box) {
                Rotation from = this.serverLook != null ? this.serverLook : RotationUtils.entityRotation(this.player);
                Vec3d direction = Vec3d.fromPolar(from.pitch(), from.yaw());
                Vec3d center = box.getCenter();
                boolean flat = box.getLengthY() < 1.0E-6 && direction.y < -1.0E-6 && this.aimEye.y > box.minY;
                double along = flat ? (box.minY - this.aimEye.y) / direction.y : center.subtract(this.aimEye).dotProduct(direction);
                if (along <= 0.0) {
                    return center;
                } else {
                    Vec3d on = this.aimEye.add(direction.multiply(along));
                    return new Vec3d(
                        MathHelper.clamp(on.x, box.minX, box.maxX), MathHelper.clamp(on.y, box.minY, box.maxY), MathHelper.clamp(on.z, box.minZ, box.maxZ)
                    );
                }
            }
        }
        private static enum Look {
            SILENT,
            CROSSHAIR;
        }
        private record Plan(PreciseEngine.Step step, EndCrystalEntity crystal, BlockPos clicked, BlockPos target, Vec3d aim, int route) {
            PreciseEngine.Plan withRoute(int newRoute) {
                return new PreciseEngine.Plan(this.step, this.crystal, this.clicked, this.target, this.aim, newRoute);
            }
        }
        private static final class Side {
            final List<CrystalDamage.Victim> enemies = new ArrayList<>();
            final List<CrystalDamage.Victim> friends = new ArrayList<>();
            final CrystalDamage.Victim self;

            Side(ClientPlayerEntity player, List<LivingEntity> targets, List<LivingEntity> friends, int lead, int selfLead) {
                for (LivingEntity target : targets) {
                    this.enemies.add(new CrystalDamage.Victim(target, Combo.lead(target, lead)));
                }

                for (LivingEntity friend : friends) {
                    this.friends.add(new CrystalDamage.Victim(friend, Combo.lead(friend, lead)));
                }

                this.self = new CrystalDamage.Victim(player, Combo.lead(player, selfLead));
            }
        }
        private static enum Step {
            BREAK,
            CRYSTAL,
            OBSIDIAN;
        }
    }
}
