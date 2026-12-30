package shama.addon.pvp;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttackRangeComponent;
import net.minecraft.component.type.BlocksAttacksComponent;
import net.minecraft.component.type.PiercingWeaponComponent;
import net.minecraft.component.type.WeaponComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributeModifier.Operation;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageType;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.mob.Angerable;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.util.Hand;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult.Type;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext.FluidHandling;
import net.minecraft.world.RaycastContext.ShapeType;
import net.minecraft.world.RaycastContext;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.movement.Sprint;
import meteordevelopment.meteorclient.systems.modules.player.AutoEat;
import shama.addon.mixin.AccessorCombatMinecraft;
import shama.addon.mixin.AccessorLocalPlayer;
import shama.addon.mixin.AccessorTriggerbotKeyMapping;

/** Shared fight code: server-side rotations, input shaping and melee helpers used by the combat features. */
public final class Pvp {
    private Pvp() {
    }

    /** Always-on listener: remembers the rotation each outgoing movement packet carried. Subscribed once at startup. */
    public static final class Hooks {
        public static final Hooks INSTANCE = new Hooks();

        @meteordevelopment.orbit.EventHandler
        private void onSend(meteordevelopment.meteorclient.events.packets.PacketEvent.Send event) {
            ServerRotation.noteSent(event.packet);
        }
    }

    public record Rotation(float yaw, float pitch) {
    }

    public static final class RotationUtils {
        private RotationUtils() {
        }

        public static Rotation fromTo(Vec3d from, Vec3d to) {
            double dx = to.x - from.x;
            double dy = to.y - from.y;
            double dz = to.z - from.z;
            double horizontal = Math.sqrt(dx * dx + dz * dz);
            float yaw = (float)(MathHelper.atan2(dz, dx) * 180.0F / (float)Math.PI) - 90.0F;
            float pitch = (float)(-(MathHelper.atan2(dy, horizontal) * 180.0F / (float)Math.PI));
            return new Rotation(MathHelper.wrapDegrees(yaw), MathHelper.clamp(pitch, -90.0F, 90.0F));
        }

        public static Rotation entityRotation(Entity entity) {
            return new Rotation(entity.getYaw(), entity.getPitch());
        }

        public static float yawDelta(float fromYaw, float toYaw) {
            return MathHelper.wrapDegrees(toYaw - fromYaw);
        }

        public static float pitchDelta(float fromPitch, float toPitch) {
            return toPitch - fromPitch;
        }

        public static double angleTo(Rotation from, Rotation to) {
            float yaw = yawDelta(from.yaw(), to.yaw());
            float pitch = pitchDelta(from.pitch(), to.pitch());
            return Math.hypot(yaw, pitch);
        }

        public static double mouseScale(MinecraftClient mc, ClientPlayerEntity player) {
            double speed = mc.options.getMouseSensitivity().getValue() * 0.6F + 0.2F;
            return speed * speed * speed * (mc.options.getPerspective().isFirstPerson() && player.isUsingSpyglass() ? 1.0 : 8.0);
        }
    }

    public static final class ServerRotation {
        private static Rotation requested;
        private static Rotation committed;
        private static Rotation server;
        private static boolean silent;
        private static boolean steered;
        private static ClientPlayerEntity owner;
        private static float ownYaw;
        private static float ownPitch;
        private static boolean swapped;
        private static Rotation walked;
        private static final float MAX_STEP = 25.0F;
        private static final int EASE_TICKS = 10;
        private static final float EASE_SPEED = 5.0F;
        private static final float EASE_DONE = 0.5F;
        private static final float EASE_GIVE_UP = 150.0F;
        private static float requestedSpeed;
        private static Rotation stepped;
        private static boolean requestedLastTick;
        private static int easeLeft;

        private ServerRotation() {
        }

        public static void request(Rotation rotation) {
            request(rotation, 0.0F);
        }

        public static void request(Rotation rotation, float speed) {
            if (requested == null && committed == null) {
                requested = rotation;
                requestedSpeed = speed;
            }
        }

        public static boolean pending() {
            return requested != null || committed != null;
        }

        /**
         * Whether a Shama combat feature is steering the rotation right now. Meteor's own modules send rotations
         * their own way, so the gates below stay out of their way unless one of ours asked to turn.
         */
        public static boolean engaged() {
            return requested != null || requestedLastTick || easeLeft > 0 || swapped;
        }

        public static Rotation nextStep(ClientPlayerEntity player, Rotation wanted) {
            return step(player, wanted, 0.0F);
        }

        public static Rotation sent() {
            return server;
        }

        public static boolean desynced() {
            return silent;
        }

        public static boolean canRotate(ClientPlayerEntity player) {
            return !player.isGliding() && !player.isUsingRiptide()
                && !(player.isUsingItem() && player.getActiveItem().isOf(Items.TRIDENT))
                && !player.hasVehicle() && !player.isSwimming() && player.networkHandler.method_76760();
        }

        public static Rotation next(ClientPlayerEntity player, Rotation wanted) {
            Rotation base = server != null ? server : new Rotation(player.getYaw(), player.getPitch());
            double k = RotationUtils.mouseScale(MinecraftClient.getInstance(), player);
            float step = (float)k * 0.15F;
            long yawCounts = Math.round(MathHelper.wrapDegrees(wanted.yaw() - base.yaw()) / step);
            long pitchCounts = Math.round((wanted.pitch() - base.pitch()) / step);
            float yaw = base.yaw() + (float)(yawCounts * k) * 0.15F;
            float pitch = MathHelper.clamp(base.pitch() + (float)(pitchCounts * k) * 0.15F, -90.0F, 90.0F);
            return new Rotation(yaw, pitch);
        }

        public static void startTick() {
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            if (player != owner) {
                owner = player;
                server = null;
            }

            requestedLastTick = requested != null;
            requested = null;
            committed = null;
            stepped = null;
            if (requestedLastTick) {
                easeLeft = 10;
            } else if (easeLeft > 0) {
                easeLeft--;
            }

            if (easeLeft > 0 && (player == null || server == null || closeToCamera(player))) {
                easeLeft = 0;
            }

            if (player != null && server != null && steered && (requestedLastTick || easeLeft > 0) && !(Math.abs(player.getYaw() - server.yaw()) <= 180.0F)) {
                float shift = server.yaw() + MathHelper.wrapDegrees(player.getYaw() - server.yaw()) - player.getYaw();
                player.setYaw(player.getYaw() + shift);
                player.lastYaw += shift;
                player.renderYaw += shift;
                player.lastRenderYaw += shift;
                player.headYaw += shift;
                player.lastHeadYaw += shift;
                player.bodyYaw += shift;
                player.lastBodyYaw += shift;
            }
        }

        public static void noteSent(Packet<?> packet) {
            if (packet instanceof PlayerMoveC2SPacket move && move.changesLook() && MinecraftClient.getInstance().isOnThread()) {
                ClientPlayerEntity player = MinecraftClient.getInstance().player;
                server = new Rotation(move.getYaw(0.0F), move.getPitch(0.0F));
                silent = swapped;
                steered = swapped || player != null && (server.yaw() != player.getYaw() || server.pitch() != player.getPitch());
                owner = player;
            }
        }

        public static Rotation commit(ClientPlayerEntity player) {
            if (committed == null) {
                Rotation target = canRotate(player) ? target(player) : null;
                committed = target != null ? target : new Rotation(player.getYaw(), player.getPitch());
            }

            return committed;
        }

        public static boolean isSwapped() {
            return swapped;
        }

        public static void applyForMovement(ClientPlayerEntity player) {
            if (!swapped && canRotate(player)) {
                Rotation target = target(player);
                if (target != null && (target.yaw() != player.getYaw() || target.pitch() != player.getPitch())) {
                    ownYaw = player.getYaw();
                    ownPitch = player.getPitch();
                    player.setYaw(target.yaw());
                    player.setPitch(target.pitch());
                    walked = target;
                    swapped = true;
                }
            }
        }

        public static PlayerInput correctInput(PlayerInput keys) {
            if (walked == null) {
                return keys;
            } else {
                int forward = impulse(keys.comp_3159(), keys.comp_3160());
                int strafe = impulse(keys.comp_3161(), keys.comp_3162());
                if (forward == 0 && strafe == 0) {
                    return keys;
                } else {
                    double[] wanted = heading(ownYaw, strafe, forward);
                    int bestForward = forward;
                    int bestStrafe = strafe;
                    double bestDot = Double.NEGATIVE_INFINITY;

                    for (int f = -1; f <= 1; f++) {
                        for (int s = -1; s <= 1; s++) {
                            if (f != 0 || s != 0) {
                                double[] way = heading(walked.yaw(), s, f);
                                double dot = way[0] * wanted[0] + way[1] * wanted[1];
                                if (dot > bestDot) {
                                    bestDot = dot;
                                    bestForward = f;
                                    bestStrafe = s;
                                }
                            }
                        }
                    }

                    return bestForward == forward && bestStrafe == strafe
                        ? keys
                        : new PlayerInput(bestForward > 0, bestForward < 0, bestStrafe > 0, bestStrafe < 0, keys.comp_3163(), keys.sneak(), keys.comp_3165());
                }
            }
        }

        public static boolean misses(ClientPlayerEntity player, Box box, double range) {
            if (server == null || !canRotate(player) || !engaged()) {
                return false;
            } else if (!pending()) {
                endEase();
                return false;
            } else {
                Vec3d eye = player.getEyePos();
                if (box.contains(eye)) {
                    return false;
                } else {
                    Rotation look = target(player);
                    if (look == null) {
                        look = new Rotation(player.getYaw(), player.getPitch());
                    }

                    return !hits(eye, box, range, look.yaw(), look.pitch())
                        && !hits(eye, box, range, server.yaw(), look.pitch())
                        && !hits(eye, box, range, server.yaw(), server.pitch());
                }
            }
        }

        public static boolean missesBlock(ClientPlayerEntity player, Box box, double range) {
            if (server == null || !engaged()) {
                return false;
            } else {
                if (!pending()) {
                    endEase();
                }

                if (!silent) {
                    if (!pending() || !canRotate(player)) {
                        return false;
                    }

                    Rotation look = target(player);
                    if (look == null || look.yaw() == player.getYaw() && look.pitch() == player.getPitch()) {
                        return false;
                    }
                }

                Vec3d eye = player.getEyePos();
                return !box.contains(eye) && !hits(eye, box, range, server.yaw(), server.pitch());
            }
        }

        public static void afterSend(ClientPlayerEntity player) {
            if (swapped) {
                restore(player);
            }
        }

        public static void finishTick(ClientPlayerEntity player) {
            if (swapped) {
                restore(player);
            }
        }

        private static Rotation target(ClientPlayerEntity player) {
            if (committed != null) {
                return committed;
            } else if (stepped != null) {
                return stepped;
            } else {
                if (requested != null) {
                    stepped = step(player, requested, requestedSpeed);
                } else if (easeLeft > 0 && server != null) {
                    stepped = step(player, new Rotation(player.getYaw(), player.getPitch()), 5.0F);
                }

                return stepped;
            }
        }

        private static Rotation step(ClientPlayerEntity player, Rotation wanted, float speed) {
            Rotation base = server != null ? server : new Rotation(player.getYaw(), player.getPitch());
            double unit = RotationUtils.mouseScale(MinecraftClient.getInstance(), player) * 0.15;
            double yaw = MathHelper.wrapDegrees(wanted.yaw() - base.yaw());
            double pitch = wanted.pitch() - base.pitch();
            double distance = Math.hypot(yaw, pitch);
            if (distance < 1.0E-4) {
                return next(player, wanted);
            } else {
                double scale = 1.0;
                if (speed > 0.0F) {
                    double stride = Math.min(distance, 0.313 * distance + 1.56 * speed);
                    if (stride < distance) {
                        stride *= 0.85 + 0.15 * ThreadLocalRandom.current().nextDouble();
                    }

                    scale = stride / distance;
                }

                double bigger = Math.max(Math.abs(yaw), Math.abs(pitch)) * scale;
                if (bigger > 25.0) {
                    scale *= 25.0 / bigger;
                }

                long cap = Math.max(1L, (long)Math.floor(25.0 / unit));
                long yawCounts = MathHelper.clamp(Math.round(yaw * scale / unit), -cap, cap);
                long pitchCounts = MathHelper.clamp(Math.round(pitch * scale / unit), -cap, cap);
                return new Rotation(base.yaw() + (float)(yawCounts * unit), MathHelper.clamp(base.pitch() + (float)(pitchCounts * unit), -90.0F, 90.0F));
            }
        }

        private static void endEase() {
            if (easeLeft != 0 && committed == null) {
                easeLeft = 0;
                stepped = null;
            }
        }

        private static boolean closeToCamera(ClientPlayerEntity player) {
            double unit = RotationUtils.mouseScale(MinecraftClient.getInstance(), player) * 0.15;
            double yaw = Math.abs(MathHelper.wrapDegrees(player.getYaw() - server.yaw()));
            double pitch = Math.abs(player.getPitch() - server.pitch());
            double off = Math.max(yaw, pitch);
            return off <= Math.max(0.5, 2.0 * unit) || off > 150.0;
        }

        private static int impulse(boolean positive, boolean negative) {
            return positive == negative ? 0 : (positive ? 1 : -1);
        }

        private static double[] heading(float yaw, int strafe, int forward) {
            double sin = MathHelper.sin(yaw * (float) (Math.PI / 180.0));
            double cos = MathHelper.cos(yaw * (float) (Math.PI / 180.0));
            double x = strafe * cos - forward * sin;
            double z = forward * cos + strafe * sin;
            double length = Math.sqrt(x * x + z * z);
            return new double[]{x / length, z / length};
        }

        private static boolean hits(Vec3d eye, Box box, double range, float yaw, float pitch) {
            Vec3d direction = Vec3d.fromPolar(pitch, yaw);
            return box.raycast(eye, eye.add(direction.multiply(range))).isPresent();
        }

        private static void restore(ClientPlayerEntity player) {
            player.renderYaw = player.renderYaw + (ownYaw - walked.yaw()) * 0.5F;
            player.renderPitch = player.renderPitch + (ownPitch - walked.pitch()) * 0.5F;
            walked = null;
            player.setYaw(ownYaw);
            player.setPitch(ownPitch);
            swapped = false;
        }
    }

    public static final class InputControl {
        private static boolean dropSprint;
        private static boolean releaseForward;
        private static boolean backward;
        private static boolean jump;
        private static boolean idle;

        private InputControl() {
        }

        public static void dropSprint() {
            dropSprint = true;
        }

        public static void releaseForward(boolean backward) {
            releaseForward = true;
            InputControl.backward |= backward;
        }

        public static void jump() {
            jump = true;
        }

        public static void idle() {
            idle = true;
        }

        public static PlayerInput shape(ClientPlayerEntity player, PlayerInput keys) {
            boolean forward = keys.comp_3159();
            boolean back = keys.comp_3160();
            boolean left = keys.comp_3161();
            boolean right = keys.comp_3162();
            boolean up = keys.comp_3163();
            boolean sprint = keys.comp_3165() || Modules.get().isActive(Sprint.class);
            if (idle) {
                sprint = false;
                up = false;
                right = false;
                left = false;
                back = false;
                forward = false;
            }

            if (releaseForward && !idle) {
                forward = false;
                back |= backward;
            }

            if (jump && !idle) {
                up = true;
            }

            if (dropSprint || idle) {
                sprint = false;
                player.setSprinting(false);
            }

            idle = false;
            jump = false;
            backward = false;
            releaseForward = false;
            dropSprint = false;
            return forward == keys.comp_3159()
                    && back == keys.comp_3160()
                    && left == keys.comp_3161()
                    && right == keys.comp_3162()
                    && up == keys.comp_3163()
                    && sprint == keys.comp_3165()
                ? keys
                : new PlayerInput(forward, back, left, right, up, keys.sneak(), sprint);
        }
    }

    public static final class MeleeAttacks {
        /** Set while a feature that swaps to an axe for shielded targets is running. */
        public static boolean shieldBreaker;

        /** Meteor's Auto Eat is mid-meal. */
        public static boolean isEating() {
            AutoEat autoEat = Modules.get().get(AutoEat.class);
            return autoEat != null && autoEat.isActive() && autoEat.eating;
        }

        /** Shama's or Meteor's freecam is on, so the camera is not where the player looks. */
        public static boolean freecamOn() {
            var shama = Modules.get().get(shama.addon.modules.Freecam.class);
            var meteor = Modules.get().get(meteordevelopment.meteorclient.systems.modules.render.Freecam.class);
            return (shama != null && shama.isActive()) || (meteor != null && meteor.isActive());
        }

        public static final float CRIT_CHARGE = 0.9F;
        private static final double LINE_EPSILON_SQ = 0.001;
        private static final int SHIELD_BROKEN_TICKS = 20;
        private static int actorId;
        private static int actionTick = -1;
        private static int shieldBrokenId;
        private static int shieldBrokenUntil;

        private MeleeAttacks() {
        }

        public static void noteAction(PlayerEntity player) {
            actorId = player.getId();
            actionTick = player.age;
        }

        public static boolean actedThisTick(PlayerEntity player) {
            return actionTick == player.age && actorId == player.getId();
        }

        public static boolean handsFree(MinecraftClient mc, ClientPlayerEntity player) {
            return !player.isUsingItem()
                && !player.isRiding()
                && !mc.interactionManager.isBreakingBlock()
                && !rowing(player)
                && !clickPending(mc.options.swapHandsKey)
                && !clickPending(mc.options.dropKey);
        }

        private static boolean rowing(ClientPlayerEntity player) {
            PlayerInput sent = ((AccessorLocalPlayer)player).shama$lastSentInput();
            return player.getVehicle() instanceof AbstractBoatEntity && (sent.comp_3159() != sent.comp_3160() || sent.comp_3161() != sent.comp_3162());
        }

        public static boolean clickPending(MinecraftClient mc) {
            return clickPending(mc.options.attackKey);
        }

        public static boolean clickPending(KeyBinding key) {
            return ((AccessorTriggerbotKeyMapping)key).shama$triggerbotClickCount() > 0;
        }

        public static boolean rightClickComing(MinecraftClient mc) {
            return mc.options.useKey.isPressed() || clickPending(mc.options.useKey);
        }

        public static void takeAttackClicks(MinecraftClient mc) {
            KeyBinding attack = mc.options.attackKey;

            while (attack.wasPressed()) {
            }
        }

        public static void claimTick(MinecraftClient mc) {
            takeAttackClicks(mc);
            KeyBinding use = mc.options.useKey;

            while (use.wasPressed()) {
            }

            mc.attackCooldown = Math.max(mc.attackCooldown, 1);
            AccessorCombatMinecraft access = (AccessorCombatMinecraft)mc;
            access.shama$setRightClickDelay(Math.max(access.shama$rightClickDelay(), 2));
        }

        public static boolean canAct(MinecraftClient mc) {
            if (mc.player == null || mc.world == null || mc.interactionManager == null || mc.currentScreen != null) {
                return false;
            } else if (isEating()) {
                return false;
            } else {
                return !freecamOn();
            }
        }

        public static EntityHitResult crosshairHit(MinecraftClient mc) {
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.world != null) {
                if (player.method_76762(1.0F, player) instanceof EntityHitResult hit && hit.getType() == Type.ENTITY) {
                    return lineIsClear(player, player.getEyePos(), hit.getPos()) ? hit : null;
                } else {
                    return null;
                }
            } else {
                return null;
            }
        }

        public static boolean lineIsClear(ClientPlayerEntity player, Vec3d from, Vec3d to) {
            BlockHitResult block = player.getEntityWorld().raycast(new RaycastContext(from, to, ShapeType.COLLIDER, FluidHandling.NONE, player));
            return block.getType() == Type.MISS || block.getPos().squaredDistanceTo(from) >= from.squaredDistanceTo(to) - 0.001;
        }

        public static boolean attack(MinecraftClient mc, EntityHitResult hit) {
            return attack(mc, hit, 0.0);
        }

        public static boolean attack(MinecraftClient mc, EntityHitResult hit, double extraRange) {
            ClientPlayerEntity player = mc.player;
            if (player == null || mc.world == null || mc.interactionManager == null) {
                return false;
            } else if (mc.attackCooldown > 0 || actedThisTick(player)) {
                return false;
            } else if (handsFree(mc, player) && !player.isSpectator()) {
                if (player.isSprinting() != ((AccessorLocalPlayer)player).shama$wasSprinting()) {
                    return false;
                } else {
                    ItemStack held = player.getMainHandStack();
                    if (held.contains(DataComponentTypes.PIERCING_WEAPON)) {
                        return false;
                    } else if (held.isItemEnabled(mc.world.getEnabledFeatures()) && !player.isBelowMinimumAttackCharge(held, 0)) {
                        Entity target = hit.getEntity();
                        if (target.isRemoved()) {
                            return false;
                        } else {
                            AttackRangeComponent range = held.get(DataComponentTypes.ATTACK_RANGE);
                            boolean inReach = range != null
                                ? range.isWithinRange(player, hit.getPos())
                                : player.canInteractWithEntityIn(target.getBoundingBox(), extraRange);
                            if (!inReach) {
                                return false;
                            } else {
                                mc.interactionManager.attackEntity(player, target);
                                if (!actedThisTick(player)) {
                                    return false;
                                } else {
                                    player.swingHand(Hand.MAIN_HAND);
                                    return true;
                                }
                            }
                        }
                    } else {
                        return false;
                    }
                }
            } else {
                return false;
            }
        }

        public static boolean stab(MinecraftClient mc, EntityHitResult hit) {
            ClientPlayerEntity player = mc.player;
            if (player == null || mc.world == null || mc.interactionManager == null) {
                return false;
            } else if (mc.attackCooldown > 0 || actedThisTick(player)) {
                return false;
            } else if (handsFree(mc, player) && !player.isSpectator()) {
                if (player.isSprinting() != ((AccessorLocalPlayer)player).shama$wasSprinting()) {
                    return false;
                } else {
                    ItemStack held = player.getMainHandStack();
                    PiercingWeaponComponent piercing = held.get(DataComponentTypes.PIERCING_WEAPON);
                    if (piercing == null) {
                        return false;
                    } else if (held.isItemEnabled(mc.world.getEnabledFeatures()) && !player.isBelowMinimumAttackCharge(held, 0)) {
                        Entity target = hit.getEntity();
                        if (target.isRemoved()) {
                            return false;
                        } else {
                            AttackRangeComponent range = held.get(DataComponentTypes.ATTACK_RANGE);
                            boolean inReach = range != null
                                ? range.isWithinRange(player, hit.getPos())
                                : player.canInteractWithEntityIn(target.getBoundingBox(), 0.0);
                            if (!inReach) {
                                return false;
                            } else {
                                mc.interactionManager.attackWithPiercingWeapon(piercing);
                                if (!actedThisTick(player)) {
                                    return false;
                                } else {
                                    player.swingHand(Hand.MAIN_HAND);
                                    return true;
                                }
                            }
                        }
                    } else {
                        return false;
                    }
                }
            } else {
                return false;
            }
        }

        public static Entity stabTarget(ClientPlayerEntity player, Predicate<Entity> wanted) {
            AttackRangeComponent range = player.getAttackRange();
            Rotation sent = ServerRotation.sent();
            Vec3d look = sent != null ? Vec3d.fromPolar(sent.pitch(), sent.yaw()) : player.getRotationVec(1.0F);
            Vec3d eye = player.getEyePos();
            Vec3d start = eye.add(look.multiply(range.getEffectiveMinRange(player)));
            Vec3d end = eye.add(look.multiply(range.getEffectiveMaxRange(player) + Math.max(0.0, player.getMovement().dotProduct(look))));
            BlockHitResult wall = player.getEntityWorld().raycast(new RaycastContext(eye, end, ShapeType.COLLIDER, FluidHandling.NONE, player));
            if (wall.getType() != Type.MISS) {
                end = wall.getPos();
            }

            float margin = range.comp_5262();

            for (Entity entity : player.getEntityWorld().getOtherEntities(player, new Box(eye, end).expand(margin + 1.0), wanted)) {
                Box box = entity.getBoundingBox().expand(margin);
                if (box.contains(start) || box.raycast(start, end).isPresent()) {
                    return entity;
                }
            }

            return null;
        }

        private static boolean isHittable(ClientPlayerEntity self, Entity entity) {
            if (!(entity instanceof LivingEntity living && entity != self && !(entity instanceof ArmorStandEntity))) {
                return false;
            } else {
                return living.isAlive() && entity.isAttackable() && self.getVehicle() != entity
                    ? !(entity instanceof PlayerEntity player && (player.isSpectator() || player.isCreative()))
                    : false;
            }
        }

        public static boolean isEnemy(ClientPlayerEntity self, Entity entity) {
            return isHittable(self, entity) && !isFriend(entity)
                ? !(entity instanceof PlayerEntity player && (!self.shouldDamagePlayer(player) || self.networkHandler.getPlayerListEntry(player.getUuid()) == null))
                : false;
        }

        public static boolean isHostile(LivingEntity entity) {
            return entity instanceof Monster && (!(entity instanceof Angerable) || entity instanceof MobEntity mob && mob.isAttacking());
        }

        public static float charge(PlayerEntity player) {
            return player.getAttackCooldownProgress(0.5F);
        }

        public static int ticksToFull(PlayerEntity player) {
            return Math.max(0, MathHelper.ceil((1.0F - charge(player)) * player.getAttackCooldownProgressPerTick()));
        }

        public static boolean airborne(PlayerEntity player) {
            return !player.isOnGround()
                && !player.isClimbing()
                && !player.isTouchingWater()
                && !player.hasBlindnessEffect()
                && !player.hasVehicle()
                && !player.getAbilities().flying
                && !player.isGliding();
        }

        public static boolean wouldCrit(PlayerEntity player, Entity target) {
            return charge(player) > 0.9F && player.fallDistance > 0.0 && critStance(player, target);
        }

        public static boolean critStance(PlayerEntity player, Entity target) {
            return !player.isOnGround()
                && !player.isClimbing()
                && !player.isTouchingWater()
                && !player.hasBlindnessEffect()
                && !player.hasVehicle()
                && !player.isSprinting()
                && target instanceof LivingEntity;
        }

        public static boolean shieldBlocks(LivingEntity target, PlayerEntity attacker) {
            return shieldBlocks(target, attacker, target.getBlockingItem());
        }

        public static boolean shieldBlocks(LivingEntity target, PlayerEntity attacker, ItemStack shield) {
            if (shield == null) {
                return false;
            } else {
                BlocksAttacksComponent blocks = shield.get(DataComponentTypes.BLOCKS_ATTACKS);
                if (blocks == null) {
                    return false;
                } else {
                    DamageSource source = attacker.getEntityWorld().getDamageSources().playerAttack(attacker);
                    if (blocks.comp_3637().map(tag -> source.isIn((TagKey<DamageType>)tag)).orElse(false)) {
                        return false;
                    } else {
                        Vec3d facing = target.getRotationVector(0.0F, target.getHeadYaw());
                        Vec3d toAttacker = attacker.getEntityPos().subtract(target.getEntityPos());
                        Vec3d flat = new Vec3d(toAttacker.x, 0.0, toAttacker.z).normalize();
                        double angle = Math.acos(MathHelper.clamp(flat.dotProduct(facing), -1.0, 1.0));
                        return blocks.getDamageReductionAmount(source, 1.0F, angle) > 0.0F;
                    }
                }
            }
        }

        public static boolean wastedOnShield(ClientPlayerEntity self, LivingEntity target) {
            if (shieldBlocks(target, self) && !shieldBroken(target) && !disablesShields(self.getMainHandStack())) {
                if (shieldBreaker) {
                    PlayerInventory inventory = self.getInventory();

                    for (int slot = 0; slot < PlayerInventory.getHotbarSize(); slot++) {
                        if (disablesShields(inventory.getStack(slot))) {
                            return false;
                        }
                    }

                    return true;
                } else {
                    return true;
                }
            } else {
                return false;
            }
        }

        public static void noteShieldBroken(LivingEntity target) {
            shieldBrokenId = target.getId();
            shieldBrokenUntil = target.age + 20;
        }

        public static boolean shieldBroken(LivingEntity target) {
            return target.getId() == shieldBrokenId && target.age < shieldBrokenUntil;
        }

        public static boolean disablesShields(ItemStack stack) {
            WeaponComponent weapon = stack.get(DataComponentTypes.WEAPON);
            return weapon != null && weapon.comp_3602() > 0.0F;
        }

        public static boolean isMeleeWeapon(ItemStack stack) {
            return stack.isIn(ItemTags.SWORDS) || stack.isIn(ItemTags.AXES) || stack.isIn(ItemTags.SPEARS) || stack.isOf(Items.MACE) || stack.isOf(Items.TRIDENT);
        }

        public static double attackDamage(ItemStack stack) {
            double[] total = new double[]{0.0};
            stack.applyAttributeModifiers(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
                if (EntityAttributes.ATTACK_DAMAGE.equals(attribute) && modifier.comp_2450() == Operation.ADD_VALUE) {
                    total[0] += modifier.value();
                }
            });
            return total[0];
        }

        public static boolean isFriend(Entity entity) {
            return entity instanceof PlayerEntity player && Friends.get().isFriend(player);
        }

        public static int spread(int maxTicks) {
            return maxTicks > 0 ? ThreadLocalRandom.current().nextInt(maxTicks + 1) : 0;
        }
    }
}
