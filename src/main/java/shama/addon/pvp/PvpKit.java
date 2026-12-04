package shama.addon.pvp;

import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import net.minecraft.block.AbstractRedstoneGateBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ButtonBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.FluidFillable;
import net.minecraft.block.LeverBlock;
import net.minecraft.block.NoteBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.fluid.Fluid;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.state.property.Properties;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult.Type;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction.Axis;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.RaycastContext.FluidHandling;
import net.minecraft.world.RaycastContext.ShapeType;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import shama.addon.mixin.AccessorMouseHandler;
import shama.addon.pvp.Pvp.MeleeAttacks;
import shama.addon.pvp.Pvp.Rotation;
import shama.addon.pvp.Pvp.RotationUtils;
import meteordevelopment.meteorclient.systems.modules.Module;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Util;

/** Fight and bot helpers: hotbar slot borrowing, a lock so combat macros don't fight over the hotbar, human-paced aiming, and the bot's body (targeting, walking, eating). */
public final class PvpKit {
    private PvpKit() {
    }

    public static final class SlotReturn {
        private static final int NONE = -1;
        private final Object owner;
        private int previous = -1;
        private int taken = -1;

        public SlotReturn(Object owner) {
            this.owner = owner;
        }

        public boolean take(ClientPlayerEntity player, int slot) {
            PlayerInventory inventory = player.getInventory();
            if (inventory.getSelectedSlot() == slot && !this.holding()) {
                return true;
            } else if (PlayerInventory.isValidHotbarIndex(slot) && CombatMacroLock.tryAcquire(this.owner)) {
                if (!this.holding()) {
                    this.previous = inventory.getSelectedSlot();
                }

                this.taken = slot;
                inventory.setSelectedSlot(slot);
                return true;
            } else {
                return false;
            }
        }

        public boolean holding() {
            return this.taken != -1;
        }

        public void tick(MinecraftClient mc, boolean back) {
            if (this.holding()) {
                ClientPlayerEntity player = mc.player;
                if (player == null) {
                    this.finish(null, false);
                } else if (mc.currentScreen == null && !MeleeAttacks.actedThisTick(player)) {
                    this.finish(player, back);
                }
            }
        }

        public void drop(MinecraftClient mc, boolean back) {
            if (this.holding()) {
                this.finish(mc.player, back);
            }
        }

        private void finish(ClientPlayerEntity player, boolean back) {
            if (back && player != null && player.getInventory().getSelectedSlot() == this.taken && this.previous != this.taken) {
                player.getInventory().setSelectedSlot(this.previous);
            }

            CombatMacroLock.release(this.owner);
            this.previous = -1;
            this.taken = -1;
        }
    }

    public static final class CombatMacroLock {
        private static Object holder;

        private CombatMacroLock() {
        }

        public static boolean tryAcquire(Object owner) {
            if (holder instanceof Module module && !module.isActive()) {
                holder = null;
            }

            if (holder != null && holder != owner) {
                return false;
            } else {
                holder = owner;
                return true;
            }
        }

        public static void take(Object owner) {
            holder = owner;
        }

        public static void release(Object owner) {
            if (holder == owner) {
                holder = null;
            }
        }

        public static boolean heldByOther(Object owner) {
            if (holder instanceof Module module && !module.isActive()) {
                holder = null;
            }

            return holder != null && holder != owner;
        }
    }

    public static final class TargetingUtils {
        private TargetingUtils() {
        }

        public static Vec3d closestPoint(Vec3d point, Box box) {
            return new Vec3d(
                MathHelper.clamp(point.x, box.minX, box.maxX), MathHelper.clamp(point.y, box.minY, box.maxY), MathHelper.clamp(point.z, box.minZ, box.maxZ)
            );
        }
    }

    public static final class PlacementUtil {
        private PlacementUtil() {
        }

        public static Vec3d faceCenterCursor(BlockPos targetPos, Direction placeSide) {
            return targetPos.toCenterPos().add(placeSide.getOffsetX() * 0.5, placeSide.getOffsetY() * 0.5, placeSide.getOffsetZ() * 0.5);
        }

        public static float[] calcRotation(Vec3d eyePos, Vec3d target) {
            double dx = target.x - eyePos.x;
            double dy = target.y - eyePos.y;
            double dz = target.z - eyePos.z;
            double dist = Math.sqrt(dx * dx + dz * dz);
            float yaw = (float)Math.toDegrees(Math.atan2(-dx, dz));
            float pitch = (float)Math.toDegrees(-Math.atan2(dy, dist));
            return new float[]{MathHelper.wrapDegrees(yaw), MathHelper.clamp(pitch, -90.0F, 90.0F)};
        }

        public static BlockHitResult rayTraceTowards(PlayerEntity player, float yaw, float pitch, double reach) {
            return rayTraceFrom(player, getEyePos(player), yaw, pitch, reach);
        }

        public static BlockHitResult rayTraceFrom(PlayerEntity player, Vec3d eyePos, float yaw, float pitch, double reach) {
            World level = MinecraftClient.getInstance().world;
            if (level == null) {
                return null;
            } else {
                double yawRad = Math.toRadians(yaw);
                double cosPitch = Math.cos(Math.toRadians(pitch));
                double sinPitch = Math.sin(Math.toRadians(pitch));
                Vec3d direction = new Vec3d(-Math.sin(yawRad) * cosPitch, -sinPitch, Math.cos(yawRad) * cosPitch);
                Vec3d end = eyePos.add(direction.multiply(reach));
                return level.raycast(new RaycastContext(eyePos, end, ShapeType.OUTLINE, FluidHandling.NONE, player));
            }
        }

        public static Vec3d getEyePos(PlayerEntity player) {
            return new Vec3d(player.getX(), player.getEyeY(), player.getZ());
        }

        public static Direction getClickFace(Direction placeSide) {
            return placeSide.getOpposite();
        }

        public static Direction getPlaceSide(BlockPos targetPos, Vec3d eyePos) {
            World level = MinecraftClient.getInstance().world;
            if (level == null) {
                return null;
            } else {
                Direction best = null;
                double bestScore = -Double.MAX_VALUE;

                for (Direction dir : Direction.values()) {
                    BlockPos againstPos = targetPos.offset(dir);
                    BlockState againstState = level.getBlockState(againstPos);
                    if (!againstState.isAir() && !againstState.getCollisionShape(level, againstPos).isEmpty()) {
                        Vec3d diff = eyePos.subtract(againstPos.toCenterPos());
                        double score = diff.x * dir.getOffsetX() + diff.y * dir.getOffsetY() + diff.z * dir.getOffsetZ();
                        if (score > bestScore) {
                            bestScore = score;
                            best = dir;
                        }
                    }
                }

                return best;
            }
        }

        public static boolean faceMatchesAxis(BlockState expected, Direction clickedFace) {
            return !expected.contains(Properties.AXIS) || expected.get(Properties.AXIS) == clickedFace.getAxis();
        }

        public static boolean isFaceVisibleToEye(BlockPos pos, Direction clickedFace, Vec3d eyePos) {
            double buffer = 0.05;

            return switch (clickedFace) {
                case NORTH -> eyePos.z < pos.getZ() - 0.05;
                case SOUTH -> eyePos.z > pos.getZ() + 1.0 + 0.05;
                case WEST -> eyePos.x < pos.getX() - 0.05;
                case EAST -> eyePos.x > pos.getX() + 1.0 + 0.05;
                case UP -> eyePos.y > pos.getY() + 1.0 + 0.05;
                case DOWN -> eyePos.y < pos.getY() - 0.05;
            };
        }
    }

    public static final class Aim {
        private static final Direction[] ORDER = new Direction[]{Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.DOWN};
        private static final double[][] FACE_POINTS = new double[][]{{0.5, 0.5}, {0.5, 0.85}, {0.5, 0.15}, {0.15, 0.5}, {0.85, 0.5}};
        private static final float SETTLED = 0.6F;
        private static final float RETARGET = 25.0F;
        private static Aim.Motion motion;
        private static final Random HAND = new Random();
        public static final float HAND_TURN = 22.0F;

        private Aim() {
        }

        public static Aim.Shot at(MinecraftClient mc, BlockPos pos) {
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.world != null) {
                BlockState state = mc.world.getBlockState(pos);
                VoxelShape shape = state.getOutlineShape(mc.world, pos);
                if (shape.isEmpty()) {
                    return null;
                } else {
                    Box box = shape.getBoundingBox().offset(pos);
                    Vec3d eye = player.getEyePos();
                    double reach = player.getBlockInteractionRange();

                    for (Direction face : ORDER) {
                        if (faces(box, face, eye)) {
                            Vec3d point = faceCenter(box, face);
                            if (!(point.distanceTo(eye) > reach)) {
                                float[] rot = PlacementUtil.calcRotation(eye, point);
                                BlockHitResult hit = trace(mc, player, rot[0], rot[1], reach);
                                if (hit != null && hit.getType() == Type.BLOCK && hit.getBlockPos().equals(pos) && hit.getSide() == face) {
                                    return new Aim.Shot(hit, rot[0], rot[1]);
                                }
                            }
                        }
                    }

                    return null;
                }
            } else {
                return null;
            }
        }

        public static Aim.Shot against(MinecraftClient mc, BlockPos cell, Fluid fluid) {
            return mc.player == null ? null : against(mc, cell, fluid, mc.player.getEyePos());
        }

        public static Aim.Shot against(MinecraftClient mc, BlockPos cell, Fluid fluid, Vec3d eye) {
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.world != null) {
                double reach = player.getBlockInteractionRange();

                for (Direction direction : ORDER) {
                    BlockPos next = cell.offset(direction.getOpposite());
                    BlockState state = mc.world.getBlockState(next);
                    if (!state.isReplaceable()
                        && !clickable(mc, next, state)
                        && (
                            fluid == null
                                || !(state.getBlock() instanceof FluidFillable container && container.canFillWithFluid(player, mc.world, next, state, fluid))
                        )) {
                        VoxelShape shape = state.getOutlineShape(mc.world, next);
                        if (!shape.isEmpty()) {
                            Box box = shape.getBoundingBox().offset(next);
                            if (faces(box, direction, eye)) {
                                for (double[] at : FACE_POINTS) {
                                    Vec3d point = facePoint(box, direction, at[0], at[1]);
                                    if (!(point.distanceTo(eye) > reach)) {
                                        float[] rot = PlacementUtil.calcRotation(eye, point);
                                        BlockHitResult hit = PlacementUtil.rayTraceFrom(player, eye, rot[0], rot[1], reach);
                                        if (hit != null && hit.getType() == Type.BLOCK && hit.getBlockPos().equals(next) && hit.getSide() == direction) {
                                            return new Aim.Shot(hit, rot[0], rot[1]);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                return null;
            } else {
                return null;
            }
        }

        private static Vec3d facePoint(Box box, Direction face, double u, double v) {
            double x = box.minX + (box.maxX - box.minX) * u;
            double z = box.minZ + (box.maxZ - box.minZ) * (face.getAxis() == Axis.Y ? v : u);
            double y = box.minY + (box.maxY - box.minY) * v;

            return switch (face) {
                case UP -> new Vec3d(x, box.maxY, z);
                case DOWN -> new Vec3d(x, box.minY, z);
                case NORTH -> new Vec3d(x, y, box.minZ);
                case SOUTH -> new Vec3d(x, y, box.maxZ);
                case WEST -> new Vec3d(box.minX, y, z);
                case EAST -> new Vec3d(box.maxX, y, z);
            };
        }

        public static Aim.Shot side(MinecraftClient mc, BlockPos block, Direction face) {
            return side(mc, block, face, new double[][]{{0.5, 0.85}, {0.5, 0.5}, {0.5, 0.2}});
        }

        public static Aim.Shot mine(MinecraftClient mc, BlockPos block, Direction face, double u, double v) {
            return side(mc, block, face, new double[][]{{u, v}, {0.5, 0.5}, {0.5, 0.85}, {0.5, 0.2}});
        }

        private static Aim.Shot side(MinecraftClient mc, BlockPos block, Direction face, double[][] spots) {
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.world != null) {
                VoxelShape shape = mc.world.getBlockState(block).getOutlineShape(mc.world, block);
                if (shape.isEmpty()) {
                    return null;
                } else {
                    Box box = shape.getBoundingBox().offset(block);
                    Vec3d eye = player.getEyePos();
                    double reach = player.getBlockInteractionRange();
                    if (!faces(box, face, eye)) {
                        return null;
                    } else {
                        for (double[] spot : spots) {
                            Vec3d point = facePoint(box, face, spot[0], spot[1]);
                            if (!(point.distanceTo(eye) > reach)) {
                                float[] rot = PlacementUtil.calcRotation(eye, point);
                                BlockHitResult hit = trace(mc, player, rot[0], rot[1], reach);
                                if (hit != null && hit.getType() == Type.BLOCK && hit.getBlockPos().equals(block) && hit.getSide() == face) {
                                    return new Aim.Shot(hit, rot[0], rot[1]);
                                }
                            }
                        }

                        return null;
                    }
                }
            } else {
                return null;
            }
        }

        public static Aim.Shot water(MinecraftClient mc, BlockPos pos) {
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.world != null) {
                Vec3d eye = player.getEyePos();
                double reach = player.getBlockInteractionRange();
                Vec3d point = new Vec3d(pos.getX() + 0.5, pos.getY() + 0.85, pos.getZ() + 0.5);
                if (!(eye.y <= point.y) && !(point.distanceTo(eye) > reach)) {
                    float[] rot = PlacementUtil.calcRotation(eye, point);
                    BlockHitResult hit = trace(mc, player, rot[0], rot[1], reach, FluidHandling.SOURCE_ONLY);
                    return hit != null && hit.getType() == Type.BLOCK && hit.getBlockPos().equals(pos) ? new Aim.Shot(hit, rot[0], rot[1]) : null;
                } else {
                    return null;
                }
            } else {
                return null;
            }
        }

        public static boolean clickable(MinecraftClient mc, BlockPos pos) {
            return clickable(mc, pos, mc.world.getBlockState(pos));
        }

        private static boolean clickable(MinecraftClient mc, BlockPos pos, BlockState state) {
            Block block = state.getBlock();
            return mc.world.getBlockEntity(pos) != null
                || block instanceof DoorBlock
                || block instanceof TrapdoorBlock
                || block instanceof FenceGateBlock
                || block instanceof ButtonBlock
                || block instanceof LeverBlock
                || block instanceof AbstractRedstoneGateBlock
                || block instanceof NoteBlock;
        }

        public static void look(MinecraftClient mc, float yaw, float pitch) {
            ClientPlayerEntity player = mc.player;
            if (player != null) {
                clearMouse(mc);
                motion = null;
                float current = player.getYaw();
                float step = mouseStep(mc);
                player.setYaw(current + mouse(MathHelper.wrapDegrees(yaw - current), step));
                player.setPitch(MathHelper.clamp(player.getPitch() + mouse(pitch - player.getPitch(), step), -90.0F, 90.0F));
            }
        }

        public static float mouseStep(MinecraftClient mc) {
            double s = mc.options.getMouseSensitivity().getValue() * 0.6 + 0.2;
            return (float)(s * s * s * 8.0 * 0.15);
        }

        private static float mouse(float degrees, float step) {
            return step <= 0.0F ? degrees : Math.round(degrees / step) * step;
        }

        public static float turn(MinecraftClient mc, float yaw, float pitch, float maxStep) {
            ClientPlayerEntity player = mc.player;
            if (player == null) {
                return 0.0F;
            } else {
                clearMouse(mc);
                float yawNow = player.getYaw();
                float pitchNow = player.getPitch();
                float yawLeft = MathHelper.wrapDegrees(yaw - yawNow);
                float pitchLeft = pitch - pitchNow;
                float yawStep;
                float pitchStep;
                if (Math.abs(yawLeft) < 0.6F && Math.abs(pitchLeft) < 0.6F) {
                    motion = null;
                    yawStep = yawLeft;
                    pitchStep = pitchLeft;
                } else {
                    if (motion != null && !motion.done() && !motion.drifted(yaw, pitch)) {
                        motion.retarget(yaw, pitch);
                    } else {
                        motion = Aim.Motion.start(yawNow, pitchNow, yaw, pitch, maxStep);
                    }

                    float[] want = motion.next();
                    yawStep = MathHelper.clamp(MathHelper.wrapDegrees(want[0] - yawNow), -maxStep, maxStep);
                    pitchStep = MathHelper.clamp(want[1] - pitchNow, -maxStep, maxStep);
                }

                float step = mouseStep(mc);
                player.setYaw(yawNow + mouse(yawStep, step));
                player.setPitch(MathHelper.clamp(pitchNow + mouse(pitchStep, step), -90.0F, 90.0F));
                return Math.abs(MathHelper.wrapDegrees(yaw - player.getYaw()));
            }
        }

        private static void clearMouse(MinecraftClient mc) {
            if (mc.mouse != null) {
                AccessorMouseHandler mouse = (AccessorMouseHandler)mc.mouse;
                mouse.shama$setAccumulatedDX(0.0);
                mouse.shama$setAccumulatedDY(0.0);
            }
        }

        public static boolean looking(ClientPlayerEntity player, float yaw, float pitch) {
            return Math.abs(MathHelper.wrapDegrees(player.getYaw() - yaw)) < 0.5F && Math.abs(player.getPitch() - pitch) < 0.5F;
        }

        public static BlockHitResult trace(MinecraftClient mc, ClientPlayerEntity player, float yaw, float pitch, double reach) {
            return trace(mc, player, yaw, pitch, reach, FluidHandling.NONE);
        }

        private static BlockHitResult trace(MinecraftClient mc, ClientPlayerEntity player, float yaw, float pitch, double reach, FluidHandling fluids) {
            Vec3d eye = player.getEyePos();
            double yawRad = Math.toRadians(yaw);
            double cosPitch = Math.cos(Math.toRadians(pitch));
            Vec3d direction = new Vec3d(-Math.sin(yawRad) * cosPitch, -Math.sin(Math.toRadians(pitch)), Math.cos(yawRad) * cosPitch);
            return mc.world.raycast(new RaycastContext(eye, eye.add(direction.multiply(reach)), ShapeType.OUTLINE, fluids, player));
        }

        private static boolean faces(Box box, Direction face, Vec3d eye) {
            double gap = 0.02;

            return switch (face) {
                case UP -> eye.y > box.maxY + gap;
                case DOWN -> eye.y < box.minY - gap;
                case NORTH -> eye.z < box.minZ - gap;
                case SOUTH -> eye.z > box.maxZ + gap;
                case WEST -> eye.x < box.minX - gap;
                case EAST -> eye.x > box.maxX + gap;
            };
        }

        private static Vec3d faceCenter(Box box, Direction face) {
            Vec3d center = box.getCenter();

            return switch (face) {
                case UP -> new Vec3d(center.x, box.maxY, center.z);
                case DOWN -> new Vec3d(center.x, box.minY, center.z);
                case NORTH -> new Vec3d(center.x, center.y, box.minZ);
                case SOUTH -> new Vec3d(center.x, center.y, box.maxZ);
                case WEST -> new Vec3d(box.minX, center.y, center.z);
                case EAST -> new Vec3d(box.maxX, center.y, center.z);
            };
        }
        private static final class Motion {
            private final float startYaw;
            private final float startPitch;
            private final float bend;
            private final int ticks;
            private float endYaw;
            private float endPitch;
            private float targetYaw;
            private float targetPitch;
            private int elapsed;

            private Motion(float startYaw, float startPitch, float endYaw, float endPitch, float targetYaw, float targetPitch, float bend, int ticks) {
                this.startYaw = startYaw;
                this.startPitch = startPitch;
                this.endYaw = endYaw;
                this.endPitch = endPitch;
                this.targetYaw = targetYaw;
                this.targetPitch = targetPitch;
                this.bend = bend;
                this.ticks = ticks;
            }

            public static Aim.Motion start(float yaw0, float pitch0, float yaw, float pitch, float maxStep) {
                float dy = MathHelper.wrapDegrees(yaw - yaw0);
                float dp = pitch - pitch0;
                double distance = Math.hypot(dy, dp);
                double seconds = (0.07 + 0.055 * Math.log(1.0 + distance / 3.0) / Math.log(2.0)) * Math.exp(Aim.HAND.nextGaussian() * 0.22);
                int ticks = (int)Math.max(Math.ceil(distance * 1.9 / maxStep), (double)Math.max(1L, Math.round(seconds * 20.0)));
                double miss = distance > 6.0 ? Aim.HAND.nextGaussian() * 0.045 : 0.0;
                double scatter = Math.min(1.2, distance * 0.015);
                float endYaw = (float)(yaw0 + dy * (1.0 + miss) + Aim.HAND.nextGaussian() * scatter);
                float endPitch = (float)(pitch0 + dp * (1.0 + miss) + Aim.HAND.nextGaussian() * scatter * 0.7);
                float bend = (float)(Aim.HAND.nextGaussian() * 0.06);
                return new Aim.Motion(yaw0, pitch0, endYaw, endPitch, yaw0 + dy, pitch, bend, ticks);
            }

            public float[] next() {
                this.elapsed++;
                double t = Math.min(1.0, (double)this.elapsed / this.ticks);
                double s = t * t * t * (10.0 - 15.0 * t + 6.0 * t * t);
                double bulge = Math.sin(Math.PI * t) * this.bend;
                float dy = this.endYaw - this.startYaw;
                float dp = this.endPitch - this.startPitch;
                return new float[]{(float)(this.startYaw + dy * s - dp * bulge), (float)(this.startPitch + dp * s + dy * bulge)};
            }

            public boolean done() {
                return this.elapsed >= this.ticks;
            }

            public boolean drifted(float yaw, float pitch) {
                return Math.hypot(MathHelper.wrapDegrees(yaw - this.targetYaw), pitch - this.targetPitch) > 25.0;
            }

            public void retarget(float yaw, float pitch) {
                float dy = MathHelper.wrapDegrees(yaw - this.targetYaw);
                float dp = pitch - this.targetPitch;
                this.endYaw += dy;
                this.endPitch += dp;
                this.targetYaw += dy;
                this.targetPitch = pitch;
            }
        }
        public record Shot(BlockHitResult hit, float yaw, float pitch) {
        }
    }

    public static final class BotBody {
        private static final double KEEP_EXTRA = 8.0;
        private static final float FAR_OFF = 40.0F;
        private static final int FLIP_COOLDOWN = 8;
        private static final int DROP_SCAN = 16;
        private PlayerEntity target;
        private boolean grounded;
        private int side = ThreadLocalRandom.current().nextBoolean() ? 1 : -1;
        private int sideUntil;
        private int flippedAt = -100;
        private double sideCarry;
        private int tick;

        public PlayerEntity target() {
            return this.target;
        }

        public int tick() {
            return this.tick;
        }

        public void forget() {
            this.target = null;
        }

        public void hold(PlayerEntity who) {
            this.target = who;
        }

        public void stayGrounded(boolean grounded) {
            this.grounded = grounded;
        }

        public void release(MinecraftClient mc) {
            mc.options.forwardKey.setPressed(false);
            mc.options.backKey.setPressed(false);
            mc.options.leftKey.setPressed(false);
            mc.options.rightKey.setPressed(false);
            mc.options.jumpKey.setPressed(false);
            mc.options.sprintKey.setPressed(false);
            mc.options.useKey.setPressed(false);
        }

        public PlayerEntity pick(MinecraftClient mc, ClientPlayerEntity self, double range) {
            return this.pick(mc, self, range, range + 8.0);
        }

        public PlayerEntity pick(MinecraftClient mc, ClientPlayerEntity self, double range, double keep) {
            this.tick++;
            if (this.tick >= this.sideUntil) {
                this.side = -this.side;
                this.sideUntil = this.tick + 10 + ThreadLocalRandom.current().nextInt(13);
            }

            if (this.target != null
                && (
                    !this.target.isAlive()
                        || this.target.isRemoved()
                        || this.target.getEntityWorld() != self.getEntityWorld()
                        || this.target.distanceTo(self) > keep
                        || !MeleeAttacks.isEnemy(self, this.target)
                )) {
                this.target = null;
            }

            if (this.target != null) {
                return this.target;
            } else {
                PlayerEntity best = null;

                for (PlayerEntity other : mc.world.getPlayers()) {
                    if (other != self && other.isAlive() && !other.isSpectator() && MeleeAttacks.isEnemy(self, other)) {
                        double distance = other.distanceTo(self);
                        if (distance <= range && (best == null || distance < best.distanceTo(self))) {
                            best = other;
                        }
                    }
                }

                this.target = best;
                return best;
            }
        }

        public void flipSide() {
            if (this.tick - this.flippedAt >= 8) {
                this.flippedAt = this.tick;
                this.side = -this.side;
                this.sideUntil = this.tick + 10 + ThreadLocalRandom.current().nextInt(13);
            }
        }

        public void face(MinecraftClient mc, ClientPlayerEntity self, PlayerEntity who, float speed) {
            Vec3d eye = self.getEyePos();
            Vec3d drift = who.getEntityPos().subtract(who.lastX, who.lastY, who.lastZ);
            Box box = who.getBoundingBox().offset(drift);
            Box core = box.contract(box.getLengthX() * 0.2, box.getLengthY() * 0.15, box.getLengthZ() * 0.2);
            Rotation look = RotationUtils.fromTo(eye, TargetingUtils.closestPoint(eye, core));
            float off = Math.abs(MathHelper.wrapDegrees(look.yaw() - self.getYaw()));
            Aim.turn(mc, look.yaw(), look.pitch(), (off > 40.0F ? 27.0F : 22.0F) * speed);
        }

        public void drive(MinecraftClient mc, ClientPlayerEntity self, int forward, double sideways, boolean sprint, boolean jump) {
            float yaw = self.getYaw();
            Vec3d ahead = Vec3d.fromPolar(0.0F, yaw);
            if (forward > 0 && safeStep(self, ahead)) {
                mc.options.forwardKey.setPressed(true);
                mc.options.sprintKey.setPressed(sprint);
                if (self.horizontalCollision && self.isOnGround()) {
                    jump = true;
                }
            } else if (forward < 0 && safeStep(self, ahead.multiply(-1.0))) {
                mc.options.backKey.setPressed(true);
            }

            if (jump && !this.grounded && self.isOnGround() && !self.isTouchingWater()) {
                mc.options.jumpKey.setPressed(true);
            }

            this.sideCarry = this.sideCarry + Math.max(0.0, Math.min(1.0, sideways));
            if (!(this.sideCarry < 1.0)) {
                this.sideCarry--;
                Vec3d left = Vec3d.fromPolar(0.0F, yaw - 90.0F);
                Vec3d way = this.side > 0 ? left : left.multiply(-1.0);
                if (!safeStep(self, way)) {
                    this.side = -this.side;
                    way = way.multiply(-1.0);
                    if (!safeStep(self, way)) {
                        return;
                    }
                }

                (this.side > 0 ? mc.options.leftKey : mc.options.rightKey).setPressed(true);
            }
        }

        public void keepDistance(MinecraftClient mc, ClientPlayerEntity self, PlayerEntity who, double min, double ideal, double max, boolean dance) {
            double distance = Math.hypot(who.getX() - self.getX(), who.getZ() - self.getZ());
            int forward = distance > ideal + 0.25 ? 1 : (distance < min ? -1 : 0);
            this.drive(mc, self, forward, dance && distance <= max + 1.0 ? 1.0 : 0.0, distance > max, false);
        }

        public void flee(MinecraftClient mc, ClientPlayerEntity self, PlayerEntity from) {
            float away = RotationUtils.fromTo(from.getEyePos(), self.getEyePos()).yaw();
            Aim.turn(mc, away, 5.0F, 27.0F);
            this.drive(mc, self, 1, 0.0, true, false);
        }

        public void away(MinecraftClient mc, ClientPlayerEntity self, Vec3d point) {
            Vec3d way = self.getEntityPos().subtract(point).multiply(1.0, 0.0, 1.0);
            if (way.lengthSquared() < 1.0E-6) {
                way = Vec3d.fromPolar(0.0F, self.getYaw()).multiply(-1.0);
            }

            this.go(mc, self, way);
        }

        public boolean toward(MinecraftClient mc, ClientPlayerEntity self, Vec3d point) {
            Vec3d way = point.subtract(self.getEntityPos()).multiply(1.0, 0.0, 1.0);
            if (way.lengthSquared() < 0.09) {
                return true;
            } else {
                this.go(mc, self, way);
                if (!this.grounded && self.horizontalCollision && self.isOnGround()) {
                    mc.options.jumpKey.setPressed(true);
                }

                return false;
            }
        }

        public void dropToward(MinecraftClient mc, ClientPlayerEntity self, Vec3d point) {
            Vec3d way = point.subtract(self.getEntityPos()).multiply(1.0, 0.0, 1.0);
            if (!(way.lengthSquared() < 0.09) && safeStep(self, way.normalize(), 16)) {
                keys(mc, self, way);
            }
        }

        private void go(MinecraftClient mc, ClientPlayerEntity self, Vec3d way) {
            if (safeStep(self, way.normalize())) {
                keys(mc, self, way);
            }
        }

        private static void keys(MinecraftClient mc, ClientPlayerEntity self, Vec3d way) {
            float wanted = (float)Math.toDegrees(Math.atan2(-way.x, way.z));
            float relative = MathHelper.wrapDegrees(wanted - self.getYaw());
            float off = Math.abs(relative);
            if (off <= 67.5F) {
                mc.options.forwardKey.setPressed(true);
            }

            if (off >= 112.5F) {
                mc.options.backKey.setPressed(true);
            }

            if (relative <= -22.5F && relative >= -157.5F) {
                mc.options.leftKey.setPressed(true);
            }

            if (relative >= 22.5F && relative <= 157.5F) {
                mc.options.rightKey.setPressed(true);
            }
        }

        public void backOff(MinecraftClient mc, ClientPlayerEntity self) {
            this.drive(mc, self, -1, 0.0, false, false);
        }

        public boolean use(MinecraftClient mc, ClientPlayerEntity self, Predicate<ItemStack> want) {
            int slot = hotbarSlot(self, want);
            if (slot < 0) {
                return false;
            } else {
                PlayerInventory inventory = self.getInventory();
                if (inventory.getSelectedSlot() != slot) {
                    inventory.setSelectedSlot(slot);
                    return true;
                } else {
                    mc.options.useKey.setPressed(true);
                    return true;
                }
            }
        }

        public static int hotbarSlot(ClientPlayerEntity self, Predicate<ItemStack> want) {
            PlayerInventory inventory = self.getInventory();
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

        public static boolean safeStep(ClientPlayerEntity self, Vec3d way) {
            return safeStep(self, way, 3);
        }

        private static boolean safeStep(ClientPlayerEntity self, Vec3d way, int deepest) {
            World level = self.getEntityWorld();
            BlockPos feet = BlockPos.ofFloored(self.getX() + way.x * 0.8, self.getY() + 0.1, self.getZ() + way.z * 0.8);

            for (int down = 0; down <= deepest; down++) {
                BlockPos pos = feet.down(down);
                BlockState state = level.getBlockState(pos);
                if (state.isOf(Blocks.LAVA)
                    || state.isIn(BlockTags.FIRE)
                    || state.isOf(Blocks.CACTUS)
                    || state.isOf(Blocks.SWEET_BERRY_BUSH)
                    || state.isOf(Blocks.COBWEB)
                    || down <= 1 && state.isOf(Blocks.MAGMA_BLOCK)) {
                    return false;
                }

                if (!state.getCollisionShape(level, pos).isEmpty()) {
                    return true;
                }
            }

            return false;
        }
    }

    /** The old client's combat target: the living thing you last hit, remembered for a while. Fed by its Hook. */
    public static final class CombatTarget {
        private static final long MEMORY_CAP_MS = 30000L;
        private static LivingEntity lastHit;
        private static long lastHitAt;

        private CombatTarget() {
        }

        private static void forgetStale() {
            LivingEntity entity = lastHit;
            if (entity != null) {
                if (!entity.isAlive() || entity.getEntityWorld() != MinecraftClient.getInstance().world || Util.getMeasuringTimeMs() - lastHitAt > 30000L) {
                    lastHit = null;
                }
            }
        }

        public static LivingEntity lastHit(long timeoutMs) {
            LivingEntity entity = lastHit;
            if (entity != null && entity.isAlive() && entity.getEntityWorld() == MinecraftClient.getInstance().world) {
                return Util.getMeasuringTimeMs() - lastHitAt > timeoutMs ? null : entity;
            } else {
                return null;
            }
        }

        public static LivingEntity current(long timeoutMs) {
            LivingEntity hit = lastHit(timeoutMs);
            if (hit != null) {
                return hit;
            } else {
                return MinecraftClient.getInstance().targetedEntity instanceof LivingEntity living && living.isAlive() ? living : null;
            }
        }

        /** Listens for your attacks and ticks, the way the old client installed it at start-up. */
        public static final class Hook {
            public static final Hook INSTANCE = new Hook();

            private Hook() {
            }

            @meteordevelopment.orbit.EventHandler(priority = meteordevelopment.orbit.EventPriority.LOWEST)
            private void onAttack(meteordevelopment.meteorclient.events.entity.player.AttackEntityEvent event) {
                if (!event.isCancelled() && event.entity instanceof LivingEntity living) {
                    MinecraftClient mc = MinecraftClient.getInstance();
                    if (mc.isOnThread() && living.getEntityWorld() == mc.world) {
                        lastHit = living;
                        lastHitAt = Util.getMeasuringTimeMs();
                    }
                }
            }

            @meteordevelopment.orbit.EventHandler
            private void onTick(meteordevelopment.meteorclient.events.world.TickEvent.Pre event) {
                forgetStale();
            }
        }
    }
}
