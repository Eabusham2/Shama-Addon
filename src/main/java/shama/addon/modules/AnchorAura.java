package shama.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import shama.addon.util.Humanize;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Box;
import net.minecraft.world.World;
import shama.addon.pvp.Crystal.AnchorGuard;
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
import shama.addon.pvp.PvpKit.SlotReturn;
import shama.addon.util.Bridge;

/**
 * Anchor Aura++ — auto respawn-anchor combat: pick the best nearby player target, find a placement next to
 * them, then run the place -> charge -> detonate cycle with a per-step delay. Includes
 * the bed variant as a tickbox (place+break beds in Nether/End for the same effect).
 *
 * Step order: swap+place anchor, swap+charge with glowstone,
 * then break to explode; a delay counter gates each action. Server-validated, so it
 * lands on lenient servers / where anchors are allowed.
 */
public class AnchorAura extends Module {
    public enum Mode { Anchor, Bed }

    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Mode> mode = sg.add(new EnumSetting.Builder<Mode>().name("mode").description("Anchor (any dim) or Bed (Nether/End).").defaultValue(Mode.Anchor).build());
    private final Setting<Double> targetRange = sg.add(new DoubleSetting.Builder().name("target-range").description("How far away a target can be (blocks).").defaultValue(5).min(1).sliderRange(2, 8).build());
    private final Setting<Double> placeRange = sg.add(new DoubleSetting.Builder().name("place-range").description("How far away you can place (blocks).").defaultValue(5).min(1).sliderRange(2, 8).build());
    private final Setting<Integer> stepDelay = sg.add(new IntSetting.Builder().name("step-delay").description("Ticks between place/charge/detonate.").defaultValue(2).range(0, 20).sliderRange(0, 10).build());
    private final Setting<Double> minDamage = sg.add(new DoubleSetting.Builder().name("min-damage").description("Only detonate if it would deal at least this to the target.").defaultValue(6).min(0).sliderRange(0, 20).build());
    private final Setting<Double> maxSelfDamage = sg.add(new DoubleSetting.Builder().name("max-self-damage").description("Never detonate if it would deal more than this to you.").defaultValue(8).min(0).sliderRange(0, 20).build());
    private final SettingGroup sgBypass = settings.createGroup("Bypass");
    private final Setting<Integer> missChance = sgBypass.add(new IntSetting.Builder().name("miss-chance").description("Chance (%) to skip a step this cycle, like a human hesitating. 0 = never (fastest but most robotic).").defaultValue(0).min(0).max(100).sliderRange(0, 40).build());
    private final Setting<Integer> timingJitter = sgBypass.add(new IntSetting.Builder().name("timing-jitter").description("Randomly vary the step delay by +/- this % so it isn't a perfect fixed rhythm.").defaultValue(0).min(0).max(100).sliderRange(0, 60).build());

    public enum Engine { Classic, Precise }
    private final Setting<Engine> engine = sg.add(new EnumSetting.Builder<Engine>().name("engine").description("Classic is the original bombaura++ (anchors and beds). Precise places, charges and detonates anchors where they hurt the target most and you least, turns at a human pace and keeps clear of loot; its settings are in the Precise engine group.").defaultValue(Engine.Classic).onChanged(e -> engineChanged()).build());


    private final SettingGroup sgPa = settings.createGroup("Precise engine");
    private final Setting<Double> paMinDamage = sgPa.add(new DoubleSetting.Builder().name("precise-min-damage").description("Least damage an anchor has to deal to the target to be worth placing.").defaultValue(6).range(0, 20).sliderRange(0, 20).decimalPlaces(1).build());
    private final Setting<Double> paMaxSelfDamage = sgPa.add(new DoubleSetting.Builder().name("precise-max-self-damage").description("Most damage an anchor may deal to you.").defaultValue(6).range(0, 20).sliderRange(0, 20).decimalPlaces(1).build());
    private final Setting<Boolean> paRender = sgPa.add(new BoolSetting.Builder().name("precise-render").description("Show the chosen spot with the damage it deals to the target and to you.").defaultValue(true).build());
    private final Setting<SettingColor> paRenderColor = sgPa.add(new ColorSetting.Builder().name("precise-render-color").description("Colour of the chosen-spot box.").defaultValue(new SettingColor(255, 154, 60, 255)).visible(paRender::get).build());
    private final Setting<Double> paTurnSpeed = sgPa.add(new DoubleSetting.Builder().name("precise-turn-speed").description("How fast the engine turns toward a spot (higher is faster).").defaultValue(4.5).range(1, 10).sliderRange(1, 10).decimalPlaces(1).build());
    private final Setting<Boolean> paProtectLoot = sgPa.add(new BoolSetting.Builder().name("precise-protect-loot").description("Never blow up an anchor next to dropped items worth keeping.").defaultValue(true).build());

    private int delayCounter;
    private int phase; // 0 place, 1 charge, 2 detonate
    private BlockPos placePos;
    private PlayerEntity target;

    public AnchorAura() {
        super(shama.addon.ShamaAddon.COMBAT, "bombaura++", "Auto anchor/bed aura (place, charge, detonate on nearby enemies).");
    }

    @Override public void onActivate() { delayCounter = 0; phase = 0; placePos = null; target = null; active = this; }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (!(engine.get() == Engine.Classic)) return;
        if (mc.player == null || mc.world == null || mc.interactionManager == null) return;

        // pick / validate target (their TargetUtils.getPlayerTarget)
        if (target == null || !target.isAlive() || mc.player.distanceTo(target) > targetRange.get()) {
            target = null;
            double best = targetRange.get();
            for (PlayerEntity p : mc.world.getPlayers()) {
                if (p == mc.player || !p.isAlive()) continue;
                double d = mc.player.distanceTo(p);
                if (d < best) { best = d; target = p; }
            }
            if (target == null) return;
        }

        if (delayCounter < Humanize.jitter(stepDelay.get(), timingJitter.get())) { delayCounter++; return; }
        delayCounter = 0;
        if (Humanize.shouldMiss(missChance.get())) return;   // human hesitation: skip this step, try next tick

        if (placePos == null) placePos = findPlace(target);
        if (placePos == null) return;

        boolean bed = mode.get() == Mode.Bed;
        // self/target damage gate (their DamageUtils.anchorDamage / bedDamage)
        double dmgTarget = explosionDamage(target, Vec3d.ofCenter(placePos));
        double dmgSelf = explosionDamage(mc.player, Vec3d.ofCenter(placePos));
        if (dmgTarget < minDamage.get() || dmgSelf > maxSelfDamage.get()) { placePos = null; phase = 0; return; }

        switch (phase) {
            case 0 -> { // place anchor/bed
                if (swapTo(bed ? Items.RED_BED : Items.RESPAWN_ANCHOR)) {
                    place(placePos);
                    phase = bed ? 2 : 1; // beds explode on the follow-up interact; anchors need charge
                }
            }
            case 1 -> { // charge anchor with glowstone
                if (swapTo(Items.GLOWSTONE)) { interact(placePos); phase = 2; }
            }
            case 2 -> { // detonate: interact anchor (empty hand) / interact bed
                interact(placePos);
                placePos = null; phase = 0;
            }
        }
    }

    private BlockPos findPlace(PlayerEntity t) {
        // scan around the target for an air spot within place-range (their findPlace)
        BlockPos base = t.getBlockPos();
        for (int dy = 0; dy <= 2; dy++) {
            for (Direction d : Direction.Type.HORIZONTAL) {
                BlockPos p = base.up(dy).offset(d);
                if (mc.world.getBlockState(p).isAir() && mc.player.getEyePos().distanceTo(Vec3d.ofCenter(p)) <= placeRange.get())
                    return p;
            }
        }
        return null;
    }

    private boolean swapTo(net.minecraft.item.Item item) {
        int slot = InvUtils.findInHotbar(item).slot();
        if (slot < 0) return false;
        InvUtils.swap(slot, false);
        return true;
    }

    private void place(BlockPos pos) {
        Direction side = Direction.UP;
        BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(pos), side, pos, false);
        mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit);
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    private void interact(BlockPos pos) {
        BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(pos), Direction.UP, pos, false);
        mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit);
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    /** Rough explosion damage falloff by distance (stand-in for their DamageUtils). */
    private double explosionDamage(PlayerEntity e, Vec3d center) {
        double dist = e.getEyePos().distanceTo(center);
        double power = mode.get() == Mode.Bed ? 5.0 : 5.0; // both ~5 power
        double raw = Math.max(0, (1.0 - dist / (power * 2)) * (power * 7));
        return raw;
    }

    @Override public String getInfoString() { return target != null ? "target" : "idle"; }

    // ------------------------------------------------------------------ precise engine

    public boolean precise() {
        return engine.get() == Engine.Precise;
    }

    public void usePrecise() {
        engine.set(Engine.Precise);
    }

    public void useClassic() {
        engine.set(Engine.Classic);
    }

    private final AnchorEngine precise = new AnchorEngine();
    private final Bridge.Inbox inbox = new Bridge.Inbox();
    private static volatile AnchorAura active;

    /** The precise anchor engine while bombaura++ is on with that engine chosen, otherwise null. */
    public static AnchorEngine engine() {
        AnchorAura m = active;
        return m != null && m.isActive() && m.engine.get() == Engine.Precise ? m.precise : null;
    }

    private void engineChanged() {
        if (isActive() && engine.get() == Engine.Classic) precise.onDisable();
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
    private void onPreciseRender3D(Render3DEvent event) {
        if (engine.get() == Engine.Precise) precise.onRender3D(event);
    }

    @EventHandler
    private void onPreciseRender2D(Render2DEvent event) {
        if (engine.get() == Engine.Precise && paRender.get() && precise.view.showing()) precise.view.label();
    }

    /** The precise anchor engine: places, charges and detonates respawn anchors where they hurt the target most and you least, at a human pace, keeping clear of loot. */
    final class AnchorEngine {
        private static final double REACH_MARGIN = 0.01;
        private static final int ARM_TICKS = 2;
        private static final int HOLD_TICKS = 10;
        private static final int MAX_LEAD_TICKS = 5;
        private static final int AIM_TIMEOUT_TICKS = 12;
        private static final int SKIP_TICKS = 40;






        private final SlotReturn slots = new SlotReturn(AnchorAura.this);
        private final ShotView view = new ShotView();
        private int tick;
        private int holdUntil;
        private BlockPos spent;
        private int spentUntil;
        private float aimTurn;
        private float placedTurn;
        private BlockPos aimingAt;
        private int aimingTicks;
        private BlockPos skipped;
        private int skippedUntil;
        private List<CrystalDamage.Victim> lastTargets;
        private List<CrystalDamage.Victim> lastSpared;
        private int lastRtt;
        private float steerMin;
        private float steerSelf;
        private int steerUntil = -1;
        private float tickMin;
        private float tickSelf;


            void onDisable() {
            this.slots.drop(MinecraftClient.getInstance(), true);
            this.spent = null;
            this.view.clear();
        }
        void onTick() {
            this.tick++;
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.world != null) {
                LootGuard.update(mc.world, player);
            }

            if (!CrystalAura.preciseOn()
                && MeleeAttacks.canAct(mc)
                && !player.isSpectator()
                && !false
                && !AutoCity.mining()
                && !CombatMacroLock.heldByOther(AnchorAura.this)
                && mc.world.getRegistryKey() != World.NETHER) {
                HurtClock.tick(player);
                if (this.tick > this.holdUntil) {
                    this.slots.tick(mc, true);
                }

                if (!MeleeAttacks.actedThisTick(player)
                    && MeleeAttacks.handsFree(mc, player)
                    && !player.shouldCancelInteraction()
                    && !MeleeAttacks.rightClickComing(mc)) {
                    Combo.Shot shot = Combo.pick(this.shots(mc, player, Combo.enemies(mc, player), Combo.friends(mc, player), Crystals.rttTicks(mc, player), 0.0F));
                    if (shot == null) {
                        if (this.spent != null && this.tick < this.spentUntil && mc.world.getBlockState(this.spent).isOf(Blocks.RESPAWN_ANCHOR)) {
                            ServerRotation.request(ServerRotation.sent());
                        }

                        if (this.tick > this.holdUntil) {
                            this.release();
                        }
                    } else {
                        this.show(shot);
                        if (CombatMacroLock.tryAcquire(AnchorAura.this)) {
                            if (!this.ready(mc, player, shot)) {
                                BlockPos cell = cellOf(shot);
                                this.aimingTicks = cell.equals(this.aimingAt) ? this.aimingTicks + 1 : 0;
                                this.aimingAt = cell;
                                if (this.aimingTicks >= 12) {
                                    this.skipped = cell;
                                    this.skippedUntil = this.tick + 40;
                                    this.aimingAt = null;
                                } else {
                                    ServerRotation.request(RotationUtils.fromTo(player.getEyePos(), shot.aim()), paTurnSpeed.get().floatValue());
                                }
                            } else {
                                this.aimingAt = null;
                                if (shot.route() == -2 || this.slots.take(player, shot.route())) {
                                    this.fire(mc, player, shot);
                                    this.holdUntil = this.tick + 10;
                                    ServerRotation.request(ServerRotation.sent());
                                }
                            }
                        }
                    }
                }
            } else {
                this.slots.tick(mc, true);
                this.release();
            }
        }
        void onPacketReceive(net.minecraft.network.packet.Packet<?> packet) {
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            if (player != null) {
                HurtClock.note(player, packet);
            }
        }
        void onRender3D(meteordevelopment.meteorclient.events.render.Render3DEvent event) {
            if (paRender.get()) {
                this.view.draw(event.renderer);
            }
        }

        private static BlockPos cellOf(Combo.Shot shot) {
            return shot.plan() instanceof AnchorGuard.Spot spot ? spot.pos() : (BlockPos)shot.plan();
        }

        private boolean ruledOut(BlockPos cell) {
            return cell.equals(this.skipped) && this.tick < this.skippedUntil || paProtectLoot.get() && LootGuard.near(Vec3d.ofCenter(cell));
        }

        public void show(Combo.Shot shot) {
            if (paRender.get()) {
                BlockPos cell = cellOf(shot);
                Vec3d center = Vec3d.ofCenter(cell);
                float most = 0.0F;

                for (CrystalDamage.Victim victim : this.lastTargets) {
                    most = Math.max(most, victim.damage(center, 5.0F, cell));
                }

                float own = this.lastSpared.get(0).damage(center, 5.0F, cell);
                this.view.show(new Box(cell), paRenderColor.get().getPacked(), most, own);
            }
        }

        public void steer(ClientPlayerEntity player, float minDamage, float maxSelf) {
            this.steerMin = minDamage;
            this.steerSelf = maxSelf;
            this.steerUntil = player.age + 2;
        }

        public List<Combo.Shot> shots(MinecraftClient mc, ClientPlayerEntity player, List<LivingEntity> enemies, List<LivingEntity> friends, int rtt, float rival) {
            ClientWorld level = mc.world;
            boolean steered = player.age <= this.steerUntil;
            this.tickMin = steered ? this.steerMin : paMinDamage.get().floatValue();
            this.tickSelf = steered ? this.steerSelf : paMaxSelfDamage.get().floatValue();
            PlayerInventory inventory = player.getInventory();
            ItemStack main = player.getMainHandStack();
            int detonator = AnchorGuard.detonatorRoute(inventory, main);
            if (level.getRegistryKey() != World.NETHER
                && ServerRotation.canRotate(player)
                && !player.getOffHandStack().isOf(Items.GLOWSTONE)
                && !player.shouldCancelInteraction()
                && !enemies.isEmpty()
                && detonator != -1) {
                List<LivingEntity> spared = new ArrayList<>();
                spared.add(player);
                spared.addAll(friends);
                this.lastRtt = rtt;
                this.lastTargets = victims(enemies, rtt);
                this.lastSpared = victims(spared, rtt);
                List<Combo.Shot> shots = new ArrayList<>();
                int glowstone = routeOf(inventory, main, Items.GLOWSTONE);
                boolean existing = false;

                for (BlockPos cell : this.anchors(level, player, enemies)) {
                    if (!this.ruledOut(cell)) {
                        Vec3d aim = AnchorGuard.anchorAim(level, player, cell);
                        if (aim != null && this.safe(this.lastSpared, cell)) {
                            boolean charged = level.getBlockState(cell).get(RespawnAnchorBlock.CHARGES) > 0;
                            int ahead = charged ? 0 : 1;
                            AnchorEngine.Blast due = this.blast(cell, ahead, false);
                            if (due != null || this.blast(cell, ahead, true) != null) {
                                existing = true;
                                if (due != null) {
                                    if (charged) {
                                        shots.add(new Combo.Shot(Combo.Kind.DETONATE, aim, detonator, due.value(), due.kills(), 0, cell));
                                    } else if (glowstone != -1 && HurtClock.opensIn(due.source(), rtt) <= 1 && (rival <= 0.0F || due.value() > rival + 1.0F)) {
                                        shots.add(new Combo.Shot(Combo.Kind.CHARGE, aim, glowstone, due.value(), due.kills(), 1, cell));
                                    }
                                }
                            }
                        }
                    }
                }

                int anchor = routeOf(inventory, main, Items.RESPAWN_ANCHOR);
                if (!existing && anchor != -1 && glowstone != -1) {
                    List<Box> reserved = Crystals.reservedBoxes(player, Crystals.confirmWindow(mc, player));
                    Combo.Shot placement = this.place(level, player, anchor, reserved);
                    if (placement != null) {
                        shots.add(placement);
                    }
                }

                return shots;
            } else {
                return List.of();
            }
        }

        public boolean ready(MinecraftClient mc, ClientPlayerEntity player, Combo.Shot shot) {
            ClientWorld level = mc.world;
            if (shot.kind() == Combo.Kind.ANCHOR) {
                AnchorGuard.Spot spot = (AnchorGuard.Spot)shot.plan();
                Rotation sent = ServerRotation.sent();
                if (sent != null && AnchorGuard.hitAlong(level, player, sent, spot) != null) {
                    return true;
                } else {
                    float turn = turnTo(player, spot);
                    if (turn > 0.0F) {
                        this.aimTurn = turn;
                    }

                    return false;
                }
            } else {
                BlockPos cell = (BlockPos)shot.plan();
                BlockState state = level.getBlockState(cell);
                if (state.isOf(Blocks.RESPAWN_ANCHOR) && AnchorGuard.anchorHit(level, player, cell) != null) {
                    boolean charged = state.get(RespawnAnchorBlock.CHARGES) > 0;
                    return shot.kind() == Combo.Kind.CHARGE ? !charged : charged && this.safe(this.lastSpared, cell) && this.blast(cell, 0, false) != null;
                } else {
                    return false;
                }
            }
        }

        public void fire(MinecraftClient mc, ClientPlayerEntity player, Combo.Shot shot) {
            ClientWorld level = mc.world;
            switch (shot.kind()) {
                case ANCHOR:
                    AnchorGuard.Spot spot = (AnchorGuard.Spot)shot.plan();
                    AnchorGuard.click(mc, player, AnchorGuard.hitAlong(level, player, ServerRotation.sent(), spot));
                    if (this.aimTurn > 0.0F) {
                        this.placedTurn = this.aimTurn;
                    }
                    break;
                case CHARGE:
                    AnchorGuard.click(mc, player, AnchorGuard.anchorHit(level, player, (BlockPos)shot.plan()));
                    break;
                case DETONATE:
                    BlockPos cell = (BlockPos)shot.plan();
                    AnchorGuard.click(mc, player, AnchorGuard.anchorHit(level, player, cell));
                    this.spent = cell;
                    this.spentUntil = this.tick + Crystals.confirmWindow(mc, player);
                    Vec3d center = Vec3d.ofCenter(cell);

                    for (CrystalDamage.Victim victim : this.lastTargets) {
                        float raw = victim.raw(center, 5.0F, cell);
                        if (raw > 0.0F) {
                            HurtClock.shot(player, victim.entity(), raw, center, this.lastRtt);
                        }
                    }
            }
        }

        private Combo.Shot place(ClientWorld level, ClientPlayerEntity player, int route, List<Box> reserved) {
            Map<BlockPos, Float> bounds = new LinkedHashMap<>();

            for (CrystalDamage.Victim victim : this.lastTargets) {
                BlockPos feet = victim.entity().getBlockPos();

                for (BlockPos pos : BlockPos.iterate(feet.add(-2, -1, -2), feet.add(2, 2, 2))) {
                    if (!bounds.containsKey(pos)
                        && level.getBlockState(pos).isAir()
                        && player.canInteractWithBlockAt(pos, -0.01)
                        && !reservedAt(reserved, pos)
                        && !this.ruledOut(pos)
                        && !this.walkedInto(level, pos)) {
                        float bound = this.upperValue(Vec3d.ofCenter(pos));
                        if (bound >= 0.0F) {
                            bounds.put(pos.toImmutable(), bound);
                        }
                    }
                }
            }

            List<BlockPos> cells = new ArrayList<>(bounds.keySet());
            cells.sort((a, b) -> Float.compare(bounds.get(b), bounds.get(a)));
            Vec3d eye = player.getEyePos();
            Combo.Shot best = null;

            for (BlockPos posx : cells) {
                if (best != null && bounds.get(posx) <= best.value()) {
                    break;
                }

                AnchorEngine.Blast blast = this.blast(posx, 2, true);
                if (blast != null && (best == null || !(blast.value() <= best.value())) && this.safe(this.lastSpared, posx)) {
                    AnchorGuard.Spot candidate = AnchorGuard.supportFor(level, player, eye, posx);
                    if (candidate != null) {
                        Rotation look = ServerRotation.next(player, RotationUtils.fromTo(eye, candidate.aim()));
                        Vec3d reach = Vec3d.fromPolar(look.pitch(), look.yaw()).multiply(player.getBlockInteractionRange());
                        if (!new Box(posx).raycast(eye, eye.add(reach)).isEmpty()) {
                            float turn = turnTo(player, candidate);
                            if (!(turn > 2.0F) || !(Math.abs(turn - this.placedTurn) < 1.0E-4F)) {
                                best = new Combo.Shot(Combo.Kind.ANCHOR, candidate.aim(), route, blast.value(), blast.kills(), 2, candidate);
                            }
                        }
                    }
                }
            }

            return best;
        }

        private Set<BlockPos> anchors(ClientWorld level, ClientPlayerEntity player, List<LivingEntity> enemies) {
            Set<BlockPos> anchors = new LinkedHashSet<>();

            for (LivingEntity enemy : enemies) {
                BlockPos feet = enemy.getBlockPos();

                for (BlockPos pos : BlockPos.iterate(feet.add(-4, -3, -4), feet.add(4, 4, 4))) {
                    if (level.getBlockState(pos).isOf(Blocks.RESPAWN_ANCHOR)
                        && player.canInteractWithBlockAt(pos, -0.01)
                        && (!pos.equals(this.spent) || this.tick >= this.spentUntil)) {
                        anchors.add(pos.toImmutable());
                    }
                }
            }

            return anchors;
        }

        private AnchorEngine.Blast blast(BlockPos cell, int ahead, boolean waiting) {
            Vec3d center = Vec3d.ofCenter(cell);
            LivingEntity source = null;
            float best = 0.0F;
            boolean kills = false;

            for (CrystalDamage.Victim victim : this.lastTargets) {
                LivingEntity enemy = victim.entity();
                int when = waiting ? Math.max(ahead, HurtClock.opensIn(enemy, this.lastRtt)) : ahead;
                float effective = HurtClock.effective(victim, victim.raw(center, 5.0F, cell), when, this.lastRtt);
                if (!(effective < this.needed(enemy))) {
                    kills = kills || Combo.kills(effective, enemy);
                    float value = Combo.value(effective, enemy);
                    if (source == null || value > best) {
                        source = enemy;
                        best = value;
                    }
                }
            }

            if (source == null) {
                return null;
            } else {
                float own = this.lastSpared.get(0).damage(center, 5.0F, cell);
                return new AnchorEngine.Blast(best - 0.5F * own, kills, source);
            }
        }

        private float upperValue(Vec3d center) {
            float bound = -1.0F;

            for (CrystalDamage.Victim victim : this.lastTargets) {
                float upper = victim.upperBound(center, 5.0F);
                if (upper >= this.needed(victim.entity())) {
                    bound = Math.max(bound, Combo.value(upper, victim.entity()));
                }
            }

            return bound;
        }

        private boolean safe(List<CrystalDamage.Victim> spared, BlockPos cell) {
            Vec3d center = Vec3d.ofCenter(cell);

            for (CrystalDamage.Victim other : spared) {
                float damage = other.damage(center, 5.0F, cell);
                if (damage > this.tickSelf || CrystalDamage.endangers((PlayerEntity)other.entity(), damage)) {
                    return false;
                }
            }

            return true;
        }

        private float needed(LivingEntity enemy) {
            return Math.min(this.tickMin, CrystalDamage.health(enemy));
        }

        private static List<CrystalDamage.Victim> victims(List<LivingEntity> entities, int rtt) {
            List<CrystalDamage.Victim> victims = new ArrayList<>(entities.size());

            for (LivingEntity entity : entities) {
                int lead = entity instanceof ClientPlayerEntity ? 0 : Math.min(rtt, 5);
                victims.add(new CrystalDamage.Victim(entity, Combo.lead(entity, lead)));
            }

            return victims;
        }

        private boolean walkedInto(ClientWorld level, BlockPos pos) {
            Box cell = new Box(pos);
            int lead = Math.min(this.lastRtt, 5);

            for (PlayerEntity other : level.getPlayers()) {
                if (!other.isSpectator() && !(other instanceof ClientPlayerEntity)) {
                    Box box = other.getBoundingBox();
                    if (box.intersects(cell) || box.offset(Combo.lead(other, lead)).intersects(cell)) {
                        return true;
                    }
                }
            }

            return false;
        }

        private static boolean reservedAt(List<Box> reserved, BlockPos pos) {
            for (Box box : reserved) {
                if (box.contains(pos)) {
                    return true;
                }
            }

            return false;
        }

        private static int routeOf(PlayerInventory inventory, ItemStack main, Item item) {
            if (main.isOf(item)) {
                return -2;
            } else {
                int slot = Crystals.hotbarSlotOf(inventory, item);
                return slot == -1 ? -1 : slot;
            }
        }

        private static float turnTo(ClientPlayerEntity player, AnchorGuard.Spot spot) {
            Rotation sent = ServerRotation.sent();
            Rotation from = sent != null ? sent : RotationUtils.entityRotation(player);
            Rotation aimed = ServerRotation.next(player, RotationUtils.fromTo(player.getEyePos(), spot.aim()));
            return Math.abs(aimed.yaw() - from.yaw());
        }

        private void release() {
            if (!this.slots.holding()) {
                CombatMacroLock.release(AnchorAura.this);
            }
        }
        private record Blast(float value, boolean kills, LivingEntity source) {
        }
    }
}
