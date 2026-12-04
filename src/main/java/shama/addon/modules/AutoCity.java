package shama.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.util.Hand;
import shama.addon.util.Humanize;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.Direction.Type;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext.FluidHandling;
import net.minecraft.world.RaycastContext.ShapeType;
import net.minecraft.world.RaycastContext;
import shama.addon.pvp.Crystal.Combo;
import shama.addon.pvp.Crystal.CrystalDamage;
import shama.addon.pvp.Crystal.Crystals;
import shama.addon.pvp.Pvp.MeleeAttacks;
import shama.addon.pvp.Pvp.Rotation;
import shama.addon.pvp.Pvp.RotationUtils;
import shama.addon.pvp.Pvp.ServerRotation;
import shama.addon.pvp.PvpKit.CombatMacroLock;
import shama.addon.pvp.PvpKit.SlotReturn;
import shama.addon.util.Bridge.ModuleChat;

/**
 * AutoCity++ — "cities" a target: finds the nearest player sitting in a hole and breaks
 * the block on the side of their feet facing you, opening them up for a crystal/attack.
 */
public class AutoCity extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Double> targetRange = sg.add(new DoubleSetting.Builder().name("target-range").description("How far away a target can be (blocks).").defaultValue(5).min(1).sliderRange(2, 8).build());
    private final Setting<Integer> timingJitter = sg.add(new IntSetting.Builder().name("timing-jitter").description("Randomly space out the block-break so it isn't a perfect fixed rhythm (%).").defaultValue(0).min(0).max(100).sliderRange(0,60).build());
    private final Setting<Double> breakRange = sg.add(new DoubleSetting.Builder().name("break-range").description("How far away you can break (blocks).").defaultValue(5).min(1).sliderRange(2, 8).build());

    public enum Engine { Classic, Precise }
    private final Setting<Engine> engine = sg.add(new EnumSetting.Builder<Engine>().name("engine").description("Classic keeps breaking the side block of any target in a hole while on. Precise picks the best enemy in a hole, mines the surround block a crystal can blow through with the right tool and a human turn, says what happened, then turns itself off so the crystal aura can finish.").defaultValue(Engine.Classic).build());

    private int cityCooldown;

    public AutoCity() {
        super(shama.addon.ShamaAddon.COMBAT, "auto-city++", "Breaks the block beside a target in a hole to expose them.");
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (!(engine.get() == Engine.Classic)) return;
        if (mc.player == null || mc.world == null || mc.interactionManager == null || mc.getNetworkHandler() == null) return;
        if (cityCooldown > 0) { cityCooldown--; return; }
        PlayerEntity target = null; double best = targetRange.get();
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player || !p.isAlive()) continue;
            double d = mc.player.distanceTo(p);
            if (d < best) { best = d; target = p; }
        }
        if (target == null) return;

        BlockPos feet = target.getBlockPos();
        // pick the surrounding foot-block closest to us that's breakable
        BlockPos bestPos = null; double bd = breakRange.get();
        for (Direction dir : Direction.Type.HORIZONTAL) {
            BlockPos p = feet.offset(dir);
            if (mc.world.getBlockState(p).isAir()) continue;
            double d = mc.player.getEyePos().distanceTo(p.toCenterPos());
            if (d < bd) { bd = d; bestPos = p; }
        }
        if (bestPos == null) return;

        Direction side = Direction.UP;
        mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, bestPos, side, 0));
        mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, bestPos, side, 0));
        mc.player.swingHand(Hand.MAIN_HAND);
        cityCooldown = Humanize.jitter(1, timingJitter.get());
    }

    // ------------------------------------------------------------------ precise engine

    public void usePrecise() {
        engine.set(Engine.Precise);
    }

    public void useClassic() {
        engine.set(Engine.Classic);
    }

    private final CityEngine precise = new CityEngine();

    /** The precise engine is mining a surround block right now; the crystal and anchor engines hold off meanwhile. */
    public static boolean mining() {
        return CityEngine.mining();
    }

    /** Whether auto-city++ is set to the precise engine (the crystal bot starts it for a city). */
    public boolean precise() {
        return engine.get() == Engine.Precise;
    }

    @Override
    public void onActivate() {
        if (engine.get() == Engine.Precise) precise.onEnable();
    }

    @Override
    public void onDeactivate() {
        if (engine.get() == Engine.Precise) precise.onDisable();
    }

    @EventHandler
    private void onPreciseTick(TickEvent.Pre event) {
        if (engine.get() == Engine.Precise) precise.onTick();
    }

    /** The precise engine: picks the best enemy in a hole, mines the surround block a crystal can blow through, with the right tool and a human turn, then turns auto-city++ off so the crystal aura can finish. */
    private final class CityEngine {
        private static final float CRYSTAL_POWER = 6.0F;
        private static final double FACE_INSET = 0.05;
        private static final int GIVE_UP_TICKS = 200;
        private static volatile CityEngine active;
        private final SlotReturn slots = new SlotReturn(AutoCity.this);
        private LivingEntity target;
        private BlockPos feet;
        private BlockPos block;
        private int ticks;
        private boolean broken;
        public boolean persistEnabled() {
            return false;
        }

            void onEnable() {
            this.target = null;
            this.feet = null;
            this.block = null;
            this.ticks = 0;
            this.broken = false;
            active = this;
        }

            void onDisable() {
            active = null;
            MinecraftClient mc = MinecraftClient.getInstance();
            if (!this.broken && this.block != null && mc.interactionManager != null && mc.interactionManager.isBreakingBlock()) {
                mc.interactionManager.cancelBlockBreaking();
            }

            this.slots.drop(mc, true);
            CombatMacroLock.release(AutoCity.this);
            this.target = null;
            this.block = null;
        }

        public static boolean mining() {
            CityEngine module = active;
            return module != null && module.block != null && !module.broken;
        }
        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            if (player == null || mc.world == null || mc.interactionManager == null || player.isDead() || this.broken || userClicks(mc)) {
                AutoCity.this.toggle();
            } else if (this.block == null && !this.pick(mc, player)) {
                this.stop("No enemy in a hole within reach");
            } else {
                ClientWorld level = mc.world;
                BlockState state = level.getBlockState(this.block);
                if (state.isReplaceable()) {
                    this.opened();
                } else {
                    this.ticks++;
                    String problem = this.problem(player, state);
                    if (problem != null) {
                        this.stop(problem);
                    } else if (MeleeAttacks.canAct(mc) && !false && !player.isUsingItem() && !player.isRiding()) {
                        if (CombatMacroLock.tryAcquire(AutoCity.this) && this.slots.take(player, toolSlot(player.getInventory(), state))) {
                            BlockHitResult aim = aim(level, player, this.block);
                            if (aim == null) {
                                this.stop("Lost sight of the block");
                            } else {
                                ServerRotation.request(RotationUtils.fromTo(player.getEyePos(), aim.getPos()));
                                BlockHitResult held = held(level, player, this.block);
                                if (held != null && !MeleeAttacks.actedThisTick(player)) {
                                    if (mc.interactionManager.updateBlockBreakingProgress(this.block, held.getSide())) {
                                        player.swingHand(Hand.MAIN_HAND);
                                    }

                                    MeleeAttacks.noteAction(player);
                                    if (level.getBlockState(this.block).isReplaceable()) {
                                        this.opened();
                                        this.note(ModuleChat.body().text("Opened ").name(this.target.getName().getString()).text("'s surround"));
                                    }
                                }
                            }
                        }
                    } else {
                        if (mc.interactionManager.isBreakingBlock()) {
                            mc.interactionManager.cancelBlockBreaking();
                        }

                        CombatMacroLock.release(AutoCity.this);
                    }
                }
            }
        }

        private void opened() {
            this.broken = true;
            CombatMacroLock.release(AutoCity.this);
        }

        private void stop(String reason) {
            this.note(ModuleChat.body().text(reason));
            AutoCity.this.toggle();
        }

        private static boolean userClicks(MinecraftClient mc) {
            return mc.currentScreen == null
                && (Crystals.isPhysicallyDown(mc, mc.options.attackKey) || MeleeAttacks.clickPending(mc) || Crystals.isPhysicallyDown(mc, mc.options.useKey));
        }

        private boolean pick(MinecraftClient mc, ClientPlayerEntity player) {
            ClientWorld level = mc.world;
            float best = 0.0F;

            for (LivingEntity enemy : Combo.enemies(mc, player)) {
                if (Combo.inHole(enemy)) {
                    BlockPos at = enemy.getBlockPos();

                    for (Direction side : Type.HORIZONTAL) {
                        BlockPos pos = at.offset(side);
                        BlockState state = level.getBlockState(pos);
                        if (!(state.getHardness(level, pos) < 0.0F)
                            && Crystals.isBase(level.getBlockState(pos.down()))
                            && player.canInteractWithBlockAt(pos, 0.0)
                            && toolSlot(player.getInventory(), state) != -1
                            && aim(level, player, pos) != null) {
                            Vec3d blast = Crystals.explosionAt(pos.down());
                            float own = CrystalDamage.estimate(blast, player, 6.0F, pos);
                            if (!CrystalDamage.endangers(player, own)) {
                                float value = CrystalDamage.estimate(blast, enemy, 6.0F, pos) - 0.5F * own;
                                if (!(value <= best)) {
                                    best = value;
                                    this.target = enemy;
                                    this.feet = at;
                                    this.block = pos;
                                }
                            }
                        }
                    }
                }
            }

            return this.block != null;
        }

        private String problem(ClientPlayerEntity player, BlockState state) {
            BlockPos at = this.target.getBlockPos();
            if (!this.target.isAlive() || at.getX() != this.feet.getX() || at.getZ() != this.feet.getZ() || Math.abs(at.getY() - this.feet.getY()) > 1) {
                return "Target left the hole";
            } else if (!player.canInteractWithBlockAt(this.block, 0.0)) {
                return "Block went out of reach";
            } else if (toolSlot(player.getInventory(), state) == -1) {
                return "No pickaxe that can break it";
            } else if (!ServerRotation.canRotate(player)) {
                return "Can't aim while flying, swimming or riding";
            } else {
                return this.ticks > 200 ? "Gave up, the block took too long" : null;
            }
        }

        private void note(ModuleChat.Body body) {
            if (AutoCity.this.chatFeedback) {
                ModuleChat.actionBar(AutoCity.this, body);
            }
        }

        private static int toolSlot(PlayerInventory inventory, BlockState state) {
            int best = -1;
            float fastest = 0.0F;

            for (int slot = 0; slot < PlayerInventory.getHotbarSize(); slot++) {
                ItemStack stack = inventory.getStack(slot);
                if (stack.isSuitableFor(state) && !(stack.getMiningSpeedMultiplier(state) <= fastest)) {
                    best = slot;
                    fastest = stack.getMiningSpeedMultiplier(state);
                }
            }

            return best;
        }

        private static BlockHitResult aim(ClientWorld level, ClientPlayerEntity player, BlockPos pos) {
            Vec3d eye = player.getEyePos();
            double reach = player.getBlockInteractionRange();
            BlockHitResult best = null;
            double nearest = reach * reach;

            for (Direction face : Direction.values()) {
                Vec3d point = Vec3d.ofCenter(pos).offset(face, 0.5);
                double distance = eye.squaredDistanceTo(point);
                if (!(distance > nearest)) {
                    BlockHitResult hit = level.raycast(new RaycastContext(eye, point.offset(face, -0.05), ShapeType.OUTLINE, FluidHandling.NONE, player));
                    if (hit.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK && hit.getBlockPos().equals(pos) && hit.getSide() == face) {
                        best = hit;
                        nearest = distance;
                    }
                }
            }

            return best;
        }

        private static BlockHitResult held(ClientWorld level, ClientPlayerEntity player, BlockPos pos) {
            Rotation sent = ServerRotation.sent();
            if (sent == null) {
                return null;
            } else {
                Vec3d eye = player.getEyePos();
                Vec3d end = eye.add(Vec3d.fromPolar(sent.pitch(), sent.yaw()).multiply(player.getBlockInteractionRange()));
                BlockHitResult hit = level.raycast(new RaycastContext(eye, end, ShapeType.OUTLINE, FluidHandling.NONE, player));
                return hit.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK && hit.getBlockPos().equals(pos) ? hit : null;
            }
        }
    }
}
