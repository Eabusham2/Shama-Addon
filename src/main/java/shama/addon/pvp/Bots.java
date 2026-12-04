package shama.addon.pvp;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.PositionInterpolator;
import net.minecraft.entity.attribute.EntityAttributeModifier.Operation;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.CloseHandledScreenC2SPacket;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.Util;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext.FluidHandling;
import net.minecraft.world.RaycastContext.ShapeType;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import shama.addon.pvp.Crystal.Crystals;
import shama.addon.pvp.Pvp.MeleeAttacks;
import shama.addon.pvp.Pvp.Rotation;

/** The crystal bot's helpers: when to pause, tracking players in the air, inventory upkeep, pearl flight, where to stand, and a record of rivals between fights. */
public final class Bots {
    private Bots() {
    }

    public static final class InventoryCalm {
        private static final double STOPPED = 0.0025;
        private static final double HALTED = 1.0E-4;

        private InventoryCalm() {
        }

        public static boolean idle(ClientPlayerEntity player) {
            PlayerInput in = player.input.playerInput;
            return !moving(in) && !in.sneak();
        }

        public static boolean still(ClientPlayerEntity player) {
            return idle(player) && player.isOnGround() && player.getVelocity().horizontalLengthSquared() < 0.0025;
        }

        public static boolean settle(MinecraftClient mc, ClientPlayerEntity player) {
            if (still(player)) {
                return true;
            } else {
                GameOptions options = mc.options;
                options.forwardKey.setPressed(false);
                options.backKey.setPressed(false);
                options.leftKey.setPressed(false);
                options.rightKey.setPressed(false);
                options.jumpKey.setPressed(false);
                options.sprintKey.setPressed(false);
                options.useKey.setPressed(false);
                options.attackKey.setPressed(false);
                PlayerInput in = player.input.playerInput;
                if (moving(in) || !player.isOnGround() || player.getVelocity().horizontalLengthSquared() >= 1.0E-4) {
                    return false;
                } else if (!overGround(player)) {
                    return true;
                } else {
                    options.sneakKey.setPressed(false);
                    return false;
                }
            }
        }

        private static boolean moving(PlayerInput in) {
            return in.comp_3159() || in.comp_3160() || in.comp_3161() || in.comp_3162() || in.comp_3163() || in.comp_3165();
        }

        private static boolean overGround(ClientPlayerEntity player) {
            BlockPos below = BlockPos.ofFloored(player.getX(), player.getY() - 0.05, player.getZ());
            return !player.getEntityWorld().getBlockState(below).getCollisionShape(player.getEntityWorld(), below).isEmpty();
        }
    }

    public static final class BotPause {
        private static final int TOUCH_TICKS = 30;
        private static final int RESPAWN_TICKS = 30;
        private static final int WORLD_TICKS = 40;
        private static final int SETBACK_TICKS = 10;
        private static final int SETBACK_LIMIT = 6;
        private static final long SETBACK_SPAN_MS = 10000L;
        private static final double SETBACK_MAX_JUMP = 6.0;
        private static final double CURSOR_SLACK = 1.5;
        private final ArrayDeque<Long> setbacks = new ArrayDeque<>();
        private ClientPlayerEntity body;
        private ClientWorld world;
        private double cursorX = Double.NaN;
        private double cursorY = Double.NaN;
        private int tick;
        private int touchedUntil;
        private int heldUntil;
        private Vec3d lastPosition;
        private long timeAt;
        private long gameTimeAt = -1L;
        private float tps = 20.0F;

        public void reset() {
            this.setbacks.clear();
            this.body = null;
            this.world = null;
            this.cursorX = this.cursorY = Double.NaN;
            this.tick = this.touchedUntil = this.heldUntil = 0;
            this.lastPosition = null;
            this.gameTimeAt = -1L;
            this.tps = 20.0F;
        }

        public BotPause.State tick(MinecraftClient mc, ClientPlayerEntity player) {
            this.tick++;
            if (this.body != null && player != this.body) {
                this.heldUntil = Math.max(this.heldUntil, this.tick + (mc.world != this.world ? 40 : 30));
            }

            this.body = player;
            this.world = mc.world;
            if (this.touched(mc)) {
                this.touchedUntil = this.tick + 30;
            }

            long now = System.currentTimeMillis();

            while (!this.setbacks.isEmpty() && now - this.setbacks.peekFirst() > 10000L) {
                this.setbacks.pollFirst();
            }

            this.lastPosition = player.getEntityPos();
            if (this.setbacks.size() >= 6) {
                return BotPause.State.STOP;
            } else if (this.tick < this.heldUntil) {
                return BotPause.State.HOLD;
            } else {
                return this.tick < this.touchedUntil ? BotPause.State.YIELD : BotPause.State.RUN;
            }
        }

        public void moved(Vec3d to, int pearlAge) {
            if (this.lastPosition != null && pearlAge >= 60) {
                if (!(to.distanceTo(this.lastPosition) > 6.0)) {
                    this.setbacks.add(System.currentTimeMillis());
                    this.heldUntil = Math.max(this.heldUntil, this.tick + 10);
                }
            }
        }

        public void time(long gameTime) {
            long now = System.currentTimeMillis();
            if (this.gameTimeAt >= 0L && now > this.timeAt && gameTime > this.gameTimeAt) {
                float measured = (float)(gameTime - this.gameTimeAt) * 1000.0F / (float)(now - this.timeAt);
                this.tps = Math.min(20.0F, this.tps + (measured - this.tps) * 0.5F);
            }

            this.gameTimeAt = gameTime;
            this.timeAt = now;
        }

        public boolean slowServer() {
            return this.tps < 15.0F;
        }

        public int setbacksLately() {
            return this.setbacks.size();
        }

        private boolean touched(MinecraftClient mc) {
            if (mc.currentScreen == null && mc.isWindowFocused()) {
                double x = mc.mouse.getX();
                double y = mc.mouse.getY();
                boolean moved = !Double.isNaN(this.cursorX) && (Math.abs(x - this.cursorX) > 1.5 || Math.abs(y - this.cursorY) > 1.5);
                this.cursorX = x;
                this.cursorY = y;
                if (moved) {
                    return true;
                } else {
                    KeyBinding[] keys = new KeyBinding[]{
                        mc.options.forwardKey,
                        mc.options.backKey,
                        mc.options.leftKey,
                        mc.options.rightKey,
                        mc.options.jumpKey,
                        mc.options.sneakKey,
                        mc.options.attackKey,
                        mc.options.useKey
                    };

                    for (KeyBinding key : keys) {
                        if (Crystals.isPhysicallyDown(mc, key)) {
                            return true;
                        }
                    }

                    for (KeyBinding keyx : mc.options.hotbarKeys) {
                        if (Crystals.isPhysicallyDown(mc, keyx)) {
                            return true;
                        }
                    }

                    return false;
                }
            } else {
                this.cursorX = this.cursorY = Double.NaN;
                return false;
            }
        }
        public static enum State {
            RUN,
            YIELD,
            HOLD,
            STOP;
        }
    }

    public static final class AirTrack {
        private static final double GRAVITY = 0.08;
        private static final double VERTICAL_DRAG = 0.98;
        private static final double AIR_DRAG = 0.91;
        private static final double HIT_KNOCK = 0.4;
        private static final double SPRINT_KNOCK = 0.5;
        private static final double MAX_LIFT = 0.4;
        private static final double KEY_PUSH = 0.026;
        private static final double MAX_PUSH = 0.045;
        private static final double MAX_LEARNED = 0.1;
        static final int LAND_TICKS = 40;
        private static final int KICK_WAIT = 8;
        private static final double BLAST_NEAR = 10.0;
        private PlayerEntity target;
        private RivalBook.Rival rival;
        private final List<AirTrack.Sample> flight = new ArrayList<>();
        private Vec3d lastSeen;
        private boolean airborne;
        private Vec3d pushSum = Vec3d.ZERO;
        private int pushes;
        private Vec3d early;
        private Vec3d kickFrom;
        private Vec3d kick;
        private Vec3d kickWay;
        private int kickAt = -1;
        private boolean kickSeen;
        private int kickSeenAt;
        private boolean kickSpoiled;
        AirTrack.Landing bare;
        private double gain;
        AirTrack.Landing guessed;

        public void forget() {
            this.target = null;
            this.rival = null;
            this.flight.clear();
            this.lastSeen = null;
            this.airborne = false;
            this.pushSum = Vec3d.ZERO;
            this.pushes = 0;
            this.kickAt = -1;
            this.bare = this.guessed = null;
        }

        public void note(PlayerEntity target, int tick, RivalBook.Rival rival) {
            if (target != this.target) {
                this.forget();
                this.target = target;
            }

            this.rival = rival;
            Vec3d at = server(target);
            boolean fresh = !at.equals(this.lastSeen);
            this.lastSeen = at;
            if (this.kickAt >= 0 && !this.kickSeen) {
                if (at.y > this.kickFrom.y + 0.05 || at.subtract(this.kickFrom).horizontalLengthSquared() > 0.01) {
                    this.kickSeen = true;
                    this.kickSeenAt = tick;
                } else if (tick - this.kickAt > 8) {
                    this.kickAt = -1;
                }
            }

            if (this.kickAt >= 0 && tick - this.kickAt > 40) {
                this.kickAt = -1;
            }

            boolean up = !target.isOnGround() && !floating(target);
            if (up) {
                if (!this.airborne) {
                    this.airborne = true;
                    this.restart();
                }

                if (fresh) {
                    this.flight.add(new AirTrack.Sample(tick, at));
                    if (this.flight.size() == 2) {
                        this.readEarly();
                    }

                    this.read();
                }
            } else if (this.airborne) {
                this.airborne = false;
                if (this.kickAt >= 0 && this.kickSeen) {
                    this.learn(at);
                }

                this.kickAt = -1;
                this.restart();
            }
        }

        public void kicked(ClientPlayerEntity self, PlayerEntity target, float yaw, boolean sprinting, int tick) {
            if (target == this.target) {
                this.kickAt = -1;
                double keep = 1.0 - resistance(target);
                if (!(keep <= 0.0)) {
                    Vec3d from = server(target);
                    Vec3d away = from.subtract(self.getEntityPos()).multiply(1.0, 0.0, 1.0);
                    if (!(away.lengthSquared() < 1.0E-6)) {
                        away = away.normalize();
                        Vec3d sideways = away.multiply(0.4 * keep);
                        double lift = Math.min(0.4, 0.4 * keep);
                        if (sprinting) {
                            double radians = Math.toRadians(yaw);
                            Vec3d look = new Vec3d(-Math.sin(radians), 0.0, Math.cos(radians));
                            sideways = sideways.multiply(0.5).add(look.multiply(0.5 * keep));
                            lift = Math.min(0.4, lift / 2.0 + 0.5 * keep);
                        }

                        this.kick = new Vec3d(sideways.x, lift, sideways.z);
                        this.kickWay = sideways.lengthSquared() < 1.0E-6 ? away : sideways.normalize();
                        this.kickFrom = from;
                        this.kickAt = tick;
                        this.kickSeen = this.kickSpoiled = false;
                        this.early = null;
                        World level = target.getEntityWorld();
                        AirTrack.Stop still = fly(level, target, from, this.kick, Vec3d.ZERO, true, 40);
                        AirTrack.Stop nudged = fly(level, target, from, this.kick, this.kickWay.multiply(0.01), true, 40);
                        this.bare = still.down() ? new AirTrack.Landing(still.at(), still.ticks()) : null;
                        this.gain = still.down() && nudged.down() ? nudged.at().subtract(still.at()).dotProduct(this.kickWay) / 0.01 : 0.0;
                        AirTrack.Stop usual = fly(level, target, from, this.kick, this.learned(0.1), true, 40);
                        this.guessed = usual.down() ? new AirTrack.Landing(usual.at(), usual.ticks()) : null;
                    }
                }
            }
        }

        public void blast(Vec3d center) {
            if (this.target != null && !(server(this.target).distanceTo(center) > 10.0)) {
                this.kickSpoiled = true;
                if (!this.kickSeen) {
                    this.kickAt = -1;
                }

                this.restart();
            }
        }

        public AirTrack.Landing landing(int tick) {
            AirTrack.Stop stop = this.path(40, tick);
            return stop != null && stop.down() ? new AirTrack.Landing(stop.at(), stop.ticks()) : null;
        }

        public Vec3d lead(int ahead, int tick) {
            if (this.target == null || ahead <= 0) {
                return null;
            } else if (this.kickAt < 0 && this.pushes < 2) {
                return null;
            } else {
                AirTrack.Stop stop = this.path(ahead, tick);
                return stop == null ? null : stop.at().subtract(this.target.getEntityPos());
            }
        }

        private AirTrack.Stop path(int ahead, int tick) {
            if (this.target != null && !floating(this.target)) {
                World level = this.target.getEntityWorld();
                Vec3d velocity = this.airborne ? this.velocity() : null;
                if (this.kickAt < 0 || this.kickSeen && velocity != null) {
                    if (velocity == null) {
                        return null;
                    } else {
                        AirTrack.Sample now = this.flight.get(this.flight.size() - 1);
                        int age = Math.min(3, tick - now.tick());
                        AirTrack.Stop stop = fly(level, this.target, now.at(), velocity, this.push(velocity), false, ahead + age);
                        return new AirTrack.Stop(stop.at(), Math.max(0, stop.ticks() - age), stop.down());
                    }
                } else {
                    int gone = this.kickSeen ? tick - this.kickSeenAt + 1 : 0;
                    AirTrack.Stop stop = fly(level, this.target, this.kickFrom, this.kick, this.learned(0.1), true, ahead + gone);
                    return new AirTrack.Stop(stop.at(), Math.max(0, stop.ticks() - gone), stop.down());
                }
            } else {
                return null;
            }
        }

        private Vec3d push(Vec3d velocity) {
            if (this.pushes >= 2) {
                return limit(this.pushSum.multiply(1.0 / this.pushes), 0.045);
            } else {
                boolean known = this.kickAt >= 0 && this.rival != null && this.rival.knowsFlight();
                Vec3d usual = this.kickAt >= 0 ? this.learned(0.026) : limit(new Vec3d(velocity.x, 0.0, velocity.z).multiply(0.08999999999999997), 0.026);
                Vec3d seen = this.pushes == 1 ? (this.early != null ? this.pushSum.add(this.early).multiply(0.5) : this.pushSum) : this.early;
                return seen == null ? usual : limit(known ? seen.add(usual).multiply(0.5) : seen, 0.045);
            }
        }

        private Vec3d learned(double most) {
            return this.rival != null && this.rival.knowsFlight() && this.kickWay != null
                ? limit(this.kickWay.multiply(this.rival.airAlong).add(right(this.kickWay).multiply(this.rival.airAcross)), most)
                : Vec3d.ZERO;
        }

        private void learn(Vec3d down) {
            if (this.rival != null && !this.kickSpoiled && this.bare != null && !(this.gain < 1.0)) {
                if (!(Math.abs(down.y - this.bare.at().y) > 0.6)) {
                    Vec3d off = down.subtract(this.bare.at());
                    double along = off.dotProduct(this.kickWay) / this.gain;
                    double across = off.dotProduct(right(this.kickWay)) / this.gain;
                    if (!(Math.abs(along) > 0.15000000000000002) && !(Math.abs(across) > 0.15000000000000002)) {
                        this.rival.flew(along, across);
                    }
                }
            }
        }

        private void read() {
            int n = this.flight.size();
            if (n >= 3) {
                AirTrack.Sample a = this.flight.get(n - 3);
                AirTrack.Sample b = this.flight.get(n - 2);
                AirTrack.Sample c = this.flight.get(n - 1);
                int first = b.tick() - a.tick();
                int second = c.tick() - b.tick();
                if (first > 0 && second > 0 && first <= 4 && second <= 4) {
                    Vec3d before = b.at().subtract(a.at()).multiply(1.0 / first);
                    Vec3d after = c.at().subtract(b.at()).multiply(1.0 / second);
                    double decay = Math.pow(0.91, (first + second) / 2.0);
                    double scale = 0.08999999999999997 / (1.0 - decay);
                    Vec3d push = new Vec3d((after.x - decay * before.x) * scale, 0.0, (after.z - decay * before.z) * scale);
                    if (!(push.horizontalLength() > 0.045)) {
                        this.pushSum = this.pushSum.add(push);
                        this.pushes++;
                    }
                }
            }
        }

        private void readEarly() {
            if (this.kickAt >= 0 && this.kickSeen && !this.kickSpoiled) {
                AirTrack.Sample b = this.flight.get(0);
                AirTrack.Sample c = this.flight.get(1);
                int span = c.tick() - b.tick();
                if (span > 0 && span <= 4) {
                    Vec3d mean = c.at().subtract(b.at()).multiply(1.0 / span);
                    double grip = friction(this.target.getEntityWorld(), this.kickFrom) * 0.91;
                    int steps = 20;
                    double[] rise = new double[steps + 1];
                    double[] carry = new double[steps + 1];
                    double[] perPush = new double[steps + 1];
                    double y = this.kick.y;
                    double h = 1.0;
                    double unit = 1.0;

                    for (int step = 1; step <= steps; step++) {
                        if (step > 1) {
                            double drag = step == 2 ? grip : 0.91;
                            h *= drag;
                            unit = unit * drag + 1.0;
                            y = (y - 0.08) * 0.98;
                        }

                        rise[step] = y;
                        carry[step] = h;
                        perPush[step] = unit;
                    }

                    int best = -1;
                    double closest = Double.MAX_VALUE;

                    for (int end = span; end <= steps; end++) {
                        double off = Math.abs(window(rise, end, span) - mean.y);
                        if (off < closest) {
                            closest = off;
                            best = end;
                        }
                    }

                    if (best >= 0 && !(closest > 0.04)) {
                        double alone = window(carry, best, span);
                        double gain = window(perPush, best, span);
                        Vec3d push = new Vec3d(mean.x - this.kick.x * alone, 0.0, mean.z - this.kick.z * alone).multiply(1.0 / gain);
                        if (push.horizontalLength() <= 0.1) {
                            this.early = push;
                        }
                    }
                }
            }
        }

        private static double window(double[] values, int end, int span) {
            double sum = 0.0;

            for (int i = end - span + 1; i <= end; i++) {
                sum += values[i];
            }

            return sum / span;
        }

        private Vec3d velocity() {
            int n = this.flight.size();
            if (n < 2) {
                return null;
            } else {
                AirTrack.Sample b = this.flight.get(n - 2);
                AirTrack.Sample c = this.flight.get(n - 1);
                int span = c.tick() - b.tick();
                if (span > 0 && span <= 4) {
                    Vec3d mean = c.at().subtract(b.at()).multiply(1.0 / span);
                    double half = (span - 1) / 2.0;
                    double drag = Math.pow(0.91, half);
                    return new Vec3d(mean.x * drag, mean.y - 0.0784 * half, mean.z * drag);
                } else {
                    return null;
                }
            }
        }

        private void restart() {
            this.flight.clear();
            this.pushSum = Vec3d.ZERO;
            this.pushes = 0;
            this.early = null;
        }

        private static AirTrack.Stop fly(World level, PlayerEntity body, Vec3d from, Vec3d velocity, Vec3d push, boolean knocked, int ticks) {
            Box box = body.getBoundingBox().offset(from.subtract(body.getEntityPos()));
            double grip = knocked ? friction(level, from) * 0.91 : 0.91;
            double x = velocity.x;
            double y = velocity.y;
            double z = velocity.z;
            Vec3d at = from;

            for (int tick = 1; tick <= ticks; tick++) {
                if (tick > 1 || !knocked) {
                    double drag = knocked && tick == 2 ? grip : 0.91;
                    x *= drag;
                    z *= drag;
                    y = (y - 0.08) * 0.98;
                }

                x += push.x;
                z += push.z;
                Vec3d step = Entity.adjustMovementForCollisions(body, new Vec3d(x, y, z), box, level, List.of());
                box = box.offset(step);
                at = at.add(step);
                if (step.x != x) {
                    x = 0.0;
                }

                if (step.z != z) {
                    z = 0.0;
                }

                if (step.y != y) {
                    if (y < 0.0) {
                        return new AirTrack.Stop(at, tick, true);
                    }

                    y = 0.0;
                }
            }

            return new AirTrack.Stop(at, ticks, false);
        }

        private static double friction(World level, Vec3d at) {
            return level.getBlockState(BlockPos.ofFloored(at.x, at.y - 0.5000001, at.z)).getBlock().getSlipperiness();
        }

        private static double resistance(PlayerEntity target) {
            double[] total = new double[]{0.0};

            for (EquipmentSlot slot : EquipmentSlot.values()) {
                if (slot.getType() == EquipmentSlot.Type.HUMANOID_ARMOR) {
                    target.getEquippedStack(slot).applyAttributeModifiers(slot, (attribute, modifier) -> {
                        if (attribute.comp_349() == EntityAttributes.KNOCKBACK_RESISTANCE.comp_349() && modifier.comp_2450() == Operation.ADD_VALUE) {
                            total[0] += modifier.value();
                        }
                    });
                }
            }

            return Math.min(1.0, Math.max(0.0, total[0]));
        }

        private static boolean floating(PlayerEntity target) {
            return target.isGliding()
                || target.isInFluid()
                || target.isClimbing()
                || target.hasVehicle()
                || target.getAbilities().flying
                || target.hasStatusEffect(StatusEffects.LEVITATION)
                || target.hasStatusEffect(StatusEffects.SLOW_FALLING);
        }

        private static Vec3d server(PlayerEntity target) {
            PositionInterpolator handler = target.getInterpolator();
            return handler == null ? target.getEntityPos() : handler.getLerpedPos();
        }

        private static Vec3d right(Vec3d way) {
            return new Vec3d(-way.z, 0.0, way.x);
        }

        private static Vec3d limit(Vec3d push, double most) {
            double length = push.horizontalLength();
            return length <= most ? push : push.multiply(most / length);
        }
        public record Landing(Vec3d at, int ticks) {
        }
        private record Sample(int tick, Vec3d at) {
        }
        private record Stop(Vec3d at, int ticks, boolean down) {
        }
    }

    public static final class BotKit {
        private static final int CLICK_GAP = 4;
        private int lastClick = -4;

        public boolean needed(ClientPlayerEntity player, boolean anchors) {
            return next(player, wants(anchors)) != null;
        }

        public boolean refill(MinecraftClient mc, ClientPlayerEntity player, boolean anchors) {
            if (mc.interactionManager != null
                && mc.currentScreen == null
                && player.currentScreenHandler == player.playerScreenHandler
                && player.playerScreenHandler.getCursorStack().isEmpty()
                && !player.isUsingItem()) {
                int[] move = next(player, wants(anchors));
                if (move == null) {
                    return false;
                } else {
                    int tick = player.age;
                    if (InventoryCalm.settle(mc, player) && (tick < this.lastClick || tick - this.lastClick >= 4)) {
                        mc.interactionManager.clickSlot(player.playerScreenHandler.syncId, move[0], move[1], SlotActionType.SWAP, player);
                        player.networkHandler.sendPacket(new CloseHandledScreenC2SPacket(player.playerScreenHandler.syncId));
                        MeleeAttacks.noteAction(player);
                        this.lastClick = tick;
                        return true;
                    } else {
                        return true;
                    }
                }
            } else {
                return false;
            }
        }

        private static List<BotKit.Want> wants(boolean anchors) {
            List<BotKit.Want> wants = new ArrayList<>();
            wants.add(new BotKit.Want(stack -> stack.isOf(Items.END_CRYSTAL), 16, 32));
            wants.add(new BotKit.Want(stack -> stack.isOf(Items.OBSIDIAN), 8, 16));
            wants.add(new BotKit.Want(MeleeAttacks::isMeleeWeapon, 1, 1));
            wants.add(new BotKit.Want(stack -> stack.isOf(Items.ENCHANTED_GOLDEN_APPLE) || stack.isOf(Items.GOLDEN_APPLE), 1, 1));
            wants.add(new BotKit.Want(stack -> stack.isOf(Items.ENDER_PEARL), 1, 1));
            wants.add(new BotKit.Want(stack -> stack.isIn(ItemTags.PICKAXES), 1, 1));
            wants.add(new BotKit.Want(stack -> stack.isOf(Items.EXPERIENCE_BOTTLE), 1, 1));
            if (anchors) {
                wants.add(new BotKit.Want(stack -> stack.isOf(Items.RESPAWN_ANCHOR), 2, 4));
                wants.add(new BotKit.Want(stack -> stack.isOf(Items.GLOWSTONE), 2, 4));
            }

            return wants;
        }

        private static int[] next(ClientPlayerEntity player, List<BotKit.Want> wants) {
            PlayerInventory inventory = player.getInventory();

            for (BotKit.Want want : wants) {
                int inHotbar = 0;
                int smallest = -1;

                for (int i = 0; i < 9; i++) {
                    ItemStack stack = inventory.getStack(i);
                    if (want.item().test(stack)) {
                        inHotbar += stack.getCount();
                        if (smallest < 0 || stack.getCount() < inventory.getStack(smallest).getCount()) {
                            smallest = i;
                        }
                    }
                }

                if (inHotbar < want.low()) {
                    int source = -1;

                    for (int ix = 9; ix < 36; ix++) {
                        ItemStack stack = inventory.getStack(ix);
                        if (want.item().test(stack) && (source < 0 || stack.getCount() > inventory.getStack(source).getCount())) {
                            source = ix;
                        }
                    }

                    if (source >= 0) {
                        int bigger = inventory.getStack(source).getCount();
                        if (smallest >= 0 && bigger > inHotbar && (inHotbar < want.topUp() || bigger >= inHotbar + 8)) {
                            return new int[]{source, smallest};
                        }

                        if (smallest < 0) {
                            int free = freeSlot(inventory, wants);
                            if (free >= 0) {
                                return new int[]{source, free};
                            }
                        }
                    }
                }
            }

            return null;
        }

        private static int freeSlot(PlayerInventory inventory, List<BotKit.Want> wants) {
            for (int i = 0; i < 9; i++) {
                if (inventory.getStack(i).isEmpty()) {
                    return i;
                }
            }

            for (int ix = 8; ix >= 0; ix--) {
                ItemStack stack = inventory.getStack(ix);
                if (!stack.isOf(Items.TOTEM_OF_UNDYING)) {
                    boolean used = false;

                    for (BotKit.Want want : wants) {
                        used |= want.item().test(stack);
                    }

                    if (!used) {
                        return ix;
                    }
                }
            }

            return -1;
        }
        private record Want(Predicate<ItemStack> item, int low, int topUp) {
        }
    }

    public static final class PearlFlight {
        private static final double SPEED = 1.5;
        private static final double GRAVITY = 0.03;
        private static final double DRAG = 0.99;
        private static final double WATER_DRAG = 0.8;
        private static final int MAX_TICKS = 100;
        private static final int MAX_DROP = 3;
        private static final double EDGE_MARGIN = 0.8;

        private PearlFlight() {
        }

        public static PearlFlight.Landing land(ClientPlayerEntity self, float yaw, float pitch) {
            Vec3d start = self.getEyePos().subtract(0.0, 0.1, 0.0);
            Vec3d motion = self.getMovement();
            Vec3d velocity = Vec3d.fromPolar(pitch, yaw).multiply(1.5).add(motion.x, self.isOnGround() ? 0.0 : motion.y, motion.z);
            return fly(self.getEntityWorld(), self, start, velocity);
        }

        public static PearlFlight.Landing fly(World level, Entity ignored, Vec3d from, Vec3d velocity) {
            Vec3d at = from;
            Vec3d v = velocity;

            for (int tick = 1; tick <= 100; tick++) {
                BlockPos cell = BlockPos.ofFloored(at);
                if (!level.getChunkManager().isChunkLoaded(cell.getX() >> 4, cell.getZ() >> 4) || at.y < level.getBottomY()) {
                    return null;
                }

                boolean water = level.getFluidState(cell).isIn(FluidTags.WATER);
                v = new Vec3d(v.x, v.y - 0.03, v.z).multiply(water ? 0.8 : 0.99);
                Vec3d next = at.add(v);
                BlockHitResult hit = level.raycast(new RaycastContext(at, next, ShapeType.COLLIDER, FluidHandling.NONE, ignored));
                if (hit.getType() != HitResult.Type.MISS) {
                    Vec3d landed = hit.getPos();
                    BlockPos floor = floorUnder(level, landed);
                    return floor == null ? null : new PearlFlight.Landing(landed, floor, tick);
                }

                at = next;
            }

            return null;
        }

        public static Rotation escape(ClientPlayerEntity self, List<? extends Entity> enemies, double minAway) {
            Vec3d middle = Vec3d.ZERO;

            for (Entity enemy : enemies) {
                middle = middle.add(enemy.getEntityPos());
            }

            middle = middle.multiply(1.0 / Math.max(1, enemies.size()));
            float away = (float)Math.toDegrees(Math.atan2(-(self.getX() - middle.x), self.getZ() - middle.z));
            Rotation best = null;
            double bestScore = Double.NEGATIVE_INFINITY;

            for (int k = -4; k <= 4; k++) {
                float yaw = MathHelper.wrapDegrees(away + k * 22.5F);

                for (float pitch = -45.0F; pitch <= 5.0F; pitch += 7.0F) {
                    PearlFlight.Landing landing = land(self, yaw, pitch);
                    if (landing != null && safe(self.getEntityWorld(), landing)) {
                        double nearest = nearest(enemies, landing.at());
                        if (!(nearest < minAway)) {
                            double score = nearest - 0.5 * (landing.at().y - landing.floor().getY() - 1.0) - 0.05 * landing.ticks();
                            if (score > bestScore) {
                                bestScore = score;
                                best = new Rotation(yaw, pitch);
                            }
                        }
                    }
                }
            }

            return best;
        }

        public static Rotation toward(ClientPlayerEntity self, Vec3d spot, double near, double far) {
            Vec3d eye = self.getEyePos();
            double straight = Math.hypot(spot.x - eye.x, spot.z - eye.z);
            float yaw0 = (float)Math.toDegrees(Math.atan2(-(spot.x - eye.x), spot.z - eye.z));
            double middle = (near + far) / 2.0;

            for (boolean lob : new boolean[]{false, true}) {
                for (double past : lob ? new double[]{0.0, middle, -middle} : new double[]{middle, -middle}) {
                    double wanted = straight + past;
                    if (!(wanted < 1.0)) {
                        for (float off : new float[]{0.0F, -1.5F, 1.5F, -3.0F, 3.0F}) {
                            Rotation found = pitchFor(self, eye, MathHelper.wrapDegrees(yaw0 + off), wanted, lob);
                            if (found != null && reaches(self, found.yaw(), found.pitch(), spot, lob ? 0.0 : near, far)) {
                                return found;
                            }
                        }
                    }
                }
            }

            return null;
        }

        private static Rotation pitchFor(ClientPlayerEntity self, Vec3d eye, float yaw, double wanted, boolean lob) {
            float shortOf = Float.NaN;
            float from = lob ? -88.0F : 15.0F;
            float to = lob ? -40.0F : -60.0F;
            float step = lob ? 4.0F : -5.0F;

            for (float pitch = from; lob ? pitch <= to : pitch >= to; pitch += step) {
                if (!(carry(self, eye, yaw, pitch) < wanted)) {
                    if (Float.isNaN(shortOf)) {
                        return null;
                    }

                    float low = shortOf;
                    float high = pitch;

                    for (int i = 0; i < 8; i++) {
                        float mid = (low + high) / 2.0F;
                        if (carry(self, eye, yaw, mid) >= wanted) {
                            high = mid;
                        } else {
                            low = mid;
                        }
                    }

                    return new Rotation(yaw, (low + high) / 2.0F);
                }

                shortOf = pitch;
            }

            return null;
        }

        private static double carry(ClientPlayerEntity self, Vec3d eye, float yaw, float pitch) {
            PearlFlight.Landing landing = land(self, yaw, pitch);
            return landing == null ? Double.MAX_VALUE : Math.hypot(landing.at().x - eye.x, landing.at().z - eye.z);
        }

        public static boolean escapes(ClientPlayerEntity self, float yaw, float pitch, List<? extends Entity> enemies, double minAway) {
            PearlFlight.Landing landing = land(self, yaw, pitch);
            return landing != null && safe(self.getEntityWorld(), landing) && nearest(enemies, landing.at()) >= minAway;
        }

        public static boolean reaches(ClientPlayerEntity self, float yaw, float pitch, Vec3d spot, double near, double far) {
            PearlFlight.Landing landing = land(self, yaw, pitch);
            if (landing != null && safe(self.getEntityWorld(), landing)) {
                double distance = horizontal(landing.at(), spot);
                return distance >= near && distance <= far && Math.abs(landing.at().y - spot.y) <= 3.0;
            } else {
                return false;
            }
        }

        public static int flightTicks(double distance) {
            if (distance <= 6.0) {
                return 5;
            } else if (distance <= 10.0) {
                return 5 + (int)Math.round((distance - 6.0) / 2.0);
            } else if (distance <= 14.0) {
                return 7 + (int)Math.round((distance - 10.0) * 0.75);
            } else {
                return distance <= 20.0 ? 10 + (int)Math.round((distance - 14.0) * 0.83) : 15 + (int)Math.round((distance - 20.0) * 0.8);
            }
        }

        public static double nearest(List<? extends Entity> others, Vec3d at) {
            double nearest = Double.MAX_VALUE;

            for (Entity other : others) {
                nearest = Math.min(nearest, other.getEntityPos().distanceTo(at));
            }

            return nearest;
        }

        private static double horizontal(Vec3d a, Vec3d b) {
            return Math.hypot(a.x - b.x, a.z - b.z);
        }

        private static BlockPos floorUnder(World level, Vec3d landed) {
            BlockPos at = BlockPos.ofFloored(landed.x, landed.y + 0.05, landed.z);

            for (int down = 0; down <= 4; down++) {
                BlockPos pos = at.down(down);
                if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) {
                    return pos;
                }
            }

            return null;
        }

        private static boolean safe(World level, PearlFlight.Landing landing) {
            BlockPos floor = landing.floor();
            if (landing.at().y - (floor.getY() + 1.0) > 3.0) {
                return false;
            } else {
                for (double[] off : new double[][]{{0.8, 0.0}, {-0.8, 0.0}, {0.0, 0.8}, {0.0, -0.8}}) {
                    BlockPos beside = floorUnder(level, landing.at().add(off[0], 0.0, off[1]));
                    if (beside == null || beside.getY() != floor.getY()) {
                        return false;
                    }
                }

                if (!harmful(level.getBlockState(floor)) && !level.getBlockState(floor).isOf(Blocks.MAGMA_BLOCK)) {
                    for (int up = 1; up <= 2; up++) {
                        BlockPos pos = floor.up(up);
                        BlockState state = level.getBlockState(pos);
                        if (harmful(state) || !state.getCollisionShape(level, pos).isEmpty() || !level.getFluidState(pos).isEmpty()) {
                            return false;
                        }
                    }

                    return true;
                } else {
                    return false;
                }
            }
        }

        private static boolean harmful(BlockState state) {
            return state.isOf(Blocks.LAVA)
                || state.isIn(BlockTags.FIRE)
                || state.isOf(Blocks.CACTUS)
                || state.isOf(Blocks.SWEET_BERRY_BUSH)
                || state.isOf(Blocks.COBWEB)
                || state.isOf(Blocks.POWDER_SNOW)
                || state.isOf(Blocks.WITHER_ROSE);
        }
        public record Landing(Vec3d at, BlockPos floor, int ticks) {
        }
    }

    public static final class StandPicker {
        private static final float BLAST_PROOF = 600.0F;
        private static final double[] RADII = new double[]{1.5, 3.0, 4.0};
        private static final int HOLE_SEARCH = 4;
        private static final int MAX_HOLES = 6;

        private StandPicker() {
        }

        public static StandPicker.Spot pick(World level, PlayerEntity self, PlayerEntity enemy, double min, double ideal, double max, double cover) {
            BlockPos here = self.getBlockPos();
            List<BlockPos> candidates = new ArrayList<>();
            candidates.add(here);

            for (double radius : RADII) {
                for (int i = 0; i < 8; i++) {
                    double angle = (Math.PI / 4) * i;
                    candidates.add(BlockPos.ofFloored(self.getX() + Math.cos(angle) * radius, self.getY(), self.getZ() + Math.sin(angle) * radius));
                }
            }

            candidates.addAll(holesNear(level, here));
            StandPicker.Spot best = null;
            double stay = Double.NEGATIVE_INFINITY;

            for (BlockPos raw : candidates) {
                BlockPos feet = standable(level, raw);
                if (feet != null) {
                    double score = score(level, self, enemy, feet, min, ideal, max, cover);
                    if (feet.equals(here)) {
                        stay = Math.max(stay, score);
                    }

                    if (best == null || score > best.score()) {
                        best = new StandPicker.Spot(feet, score);
                    }
                }
            }

            return best != null && !best.feet().equals(here) && !(best.score() < stay + 0.5) ? best : null;
        }

        public static double hole(World level, BlockPos feet) {
            int closed = 0;

            for (Direction side : Direction.Type.HORIZONTAL) {
                if (level.getBlockState(feet.offset(side)).getBlock().getBlastResistance() >= 600.0F) {
                    closed++;
                }
            }

            return closed == 4 ? 1.0 : (closed == 3 ? 0.4 : 0.0);
        }

        private static double score(World level, PlayerEntity self, PlayerEntity enemy, BlockPos feet, double min, double ideal, double max, double cover) {
            Vec3d at = Vec3d.ofBottomCenter(feet);
            double distance = Math.hypot(enemy.getX() - at.x, enemy.getZ() - at.z);
            if (!(distance < min - 0.5) && !(distance > max + 1.5)) {
                double travel = Math.hypot(self.getX() - at.x, self.getZ() - at.z);
                return -Math.abs(distance - ideal) + 3.0 * cover * hole(level, feet) - 0.15 * travel;
            } else {
                return -10.0 - Math.abs(distance - ideal);
            }
        }

        public static BlockPos standable(World level, BlockPos pos) {
            for (int dy : new int[]{0, -1, 1}) {
                BlockPos feet = pos.up(dy);
                BlockPos floor = feet.down();
                BlockState under = level.getBlockState(floor);
                if (!under.getCollisionShape(level, floor).isEmpty()
                    && !harmful(under)
                    && !under.isOf(Blocks.MAGMA_BLOCK)
                    && clear(level, feet)
                    && clear(level, feet.up())) {
                    return feet;
                }
            }

            return null;
        }

        private static boolean clear(World level, BlockPos pos) {
            BlockState state = level.getBlockState(pos);
            return state.getCollisionShape(level, pos).isEmpty() && !harmful(state) && level.getFluidState(pos).isEmpty();
        }

        private static boolean harmful(BlockState state) {
            return state.isOf(Blocks.LAVA)
                || state.isIn(BlockTags.FIRE)
                || state.isOf(Blocks.CACTUS)
                || state.isOf(Blocks.SWEET_BERRY_BUSH)
                || state.isOf(Blocks.COBWEB)
                || state.isOf(Blocks.POWDER_SNOW);
        }

        private static List<BlockPos> holesNear(World level, BlockPos here) {
            List<BlockPos> holes = new ArrayList<>();

            for (BlockPos pos : BlockPos.iterate(here.add(-4, -1, -4), here.add(4, 1, 4))) {
                if (hole(level, pos) >= 1.0 && standable(level, pos) != null && standable(level, pos).equals(pos)) {
                    holes.add(pos.toImmutable());
                }
            }

            holes.sort(Comparator.comparingDouble(posx -> posx.getSquaredDistance(here)));
            return holes.size() > 6 ? holes.subList(0, 6) : holes;
        }
        public record Spot(BlockPos feet, double score) {
            public Vec3d center() {
                return Vec3d.ofBottomCenter(this.feet);
            }
        }
    }

    public static final class RivalBook {
        private static final Logger LOGGER = LoggerFactory.getLogger("Shama");
        private static final Gson GSON = new Gson();
        private static final int VERSION = 1;
        private static final int MAX_FILES = 64;
        private static final long MAX_BYTES = 16384L;
        private static final float WEIGHT = 0.25F;
        static final int KNOCK_UP = 0;
        static final int CRYSTALS = 1;
        static final int OPENERS = 2;
        static final int BUCKETS = 3;
        private static final float[] PRIOR = new float[]{0.45F, 0.55F};
        private static final float FADE = 0.97F;
        private final Map<UUID, RivalBook.Rival> loaded = new HashMap<>();
        private long lastSave;

        public RivalBook.Rival of(UUID id) {
            return this.loaded.computeIfAbsent(id, RivalBook::read);
        }

        public void save(boolean now) {
            long time = System.currentTimeMillis();
            if (now || time - this.lastSave >= 30000L) {
                this.lastSave = time;
                List<RivalBook.Rival> changed = new ArrayList<>();

                for (RivalBook.Rival rival : this.loaded.values()) {
                    if (rival.dirty) {
                        rival.dirty = false;
                        rival.seen = time;
                        changed.add(rival.copy());
                    }
                }

                if (!changed.isEmpty()) {
                    Util.getIoWorkerExecutor().execute(() -> {
                        for (RivalBook.Rival rivalx : changed) {
                            write(rivalx);
                        }

                        prune();
                    });
                }
            }
        }

        private static Path folder() {
            return FabricLoader.getInstance().getConfigDir().resolve("shama-addon").resolve("bots").resolve("rivals");
        }

        private static RivalBook.Rival read(UUID id) {
            Path file = folder().resolve(id + ".json");

            try {
                if (Files.isRegularFile(file) && Files.size(file) <= 16384L) {
                    RivalBook.Rival rival = (RivalBook.Rival)GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), RivalBook.Rival.class);
                    if (rival != null && rival.version == 1) {
                        rival.id = id.toString();
                        if (rival.openerReward == null || rival.openerReward.length != 6) {
                            rival.openerReward = new float[6];
                        }

                        if (rival.openerTries == null || rival.openerTries.length != 6) {
                            rival.openerTries = new float[6];
                        }

                        return rival;
                    }
                }
            } catch (JsonSyntaxException | IOException var3) {
                LOGGER.warn("[Shama] Could not read a crystal bot rival entry, starting it over", var3);
            }

            RivalBook.Rival rival = new RivalBook.Rival();
            rival.id = id.toString();
            return rival;
        }

        private static void write(RivalBook.Rival rival) {
            Path folder = folder();
            Path file = folder.resolve(UUID.fromString(rival.id) + ".json");

            try {
                Files.createDirectories(folder);
                Path tmp = folder.resolve(file.getFileName() + ".tmp");
                Files.writeString(tmp, GSON.toJson(rival), StandardCharsets.UTF_8);

                try {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException var5) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IllegalArgumentException | IOException var6) {
                LOGGER.warn("[Shama] Could not save a crystal bot rival entry", var6);
            }
        }

        private static void prune() {
            List<Path> files = new ArrayList<>();

            try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder(), "*.json")) {
                for (Path file : stream) {
                    files.add(file);
                }
            } catch (IOException var7) {
                return;
            }

            if (files.size() > 64) {
                files.sort((a, b) -> Long.compare(modified(b), modified(a)));

                for (Path old : files.subList(64, files.size())) {
                    try {
                        Files.deleteIfExists(old);
                    } catch (IOException var5) {
                    }
                }
            }
        }

        private static long modified(Path file) {
            try {
                return Files.getLastModifiedTime(file).toMillis();
            } catch (IOException var2) {
                return 0L;
            }
        }

        private static float average(float value, int samples, float sample) {
            return samples == 0 ? sample : value + (sample - value) * 0.25F;
        }
        public static final class Rival {
            int version = 1;
            String id;
            long seen;
            int fights;
            float launchRate = 0.5F;
            int launches;
            float airAlong;
            float airAcross;
            int flights;
            float retotemTicks;
            int retotems;
            float holeTicks;
            int holes;
            float pearlLowRate;
            int lowSpells;
            float[] openerReward = new float[6];
            float[] openerTries = new float[6];
            transient boolean dirty;

            public void fought() {
                this.fights++;
                this.dirty = true;
            }

            public void launched(boolean lifted) {
                this.launchRate = RivalBook.average(this.launchRate, this.launches++, lifted ? 1.0F : 0.0F);
                this.dirty = true;
            }

            public void flew(double along, double across) {
                this.airAlong = RivalBook.average(this.airAlong, this.flights, (float)along);
                this.airAcross = RivalBook.average(this.airAcross, this.flights++, (float)across);
                this.dirty = true;
            }

            public boolean knowsFlight() {
                return this.flights >= 2;
            }

            public void retotemed(int ticks) {
                this.retotemTicks = RivalBook.average(this.retotemTicks, this.retotems++, (float)ticks);
                this.dirty = true;
            }

            public void leftHole(int ticks) {
                this.holeTicks = RivalBook.average(this.holeTicks, this.holes++, (float)ticks);
                this.dirty = true;
            }

            public void lowSpell(boolean pearled) {
                this.pearlLowRate = RivalBook.average(this.pearlLowRate, this.lowSpells++, pearled ? 1.0F : 0.0F);
                this.dirty = true;
            }

            public boolean shrugsOffLaunches() {
                return this.launches >= 4 && this.launchRate < 0.35F;
            }

            public int retotemWindow(int fallback) {
                return this.retotems >= 2 ? Math.round(this.retotemTicks) : fallback;
            }

            public boolean campsInHoles() {
                return this.holes >= 2 && this.holeTicks >= 100.0F;
            }

            public int opener(double reach) {
                int bucket = bucket(reach);
                float all = 0.0F;

                for (int arm = 0; arm < 2; arm++) {
                    all += this.openerTries[arm * 3 + bucket];
                }

                int best = 0;
                double bestScore = Double.NEGATIVE_INFINITY;

                for (int arm = 0; arm < 2; arm++) {
                    float tries = this.openerTries[arm * 3 + bucket];
                    if (tries < 0.5F) {
                        return arm;
                    }

                    double mean = (this.openerReward[arm * 3 + bucket] + RivalBook.PRIOR[arm]) / (tries + 1.0F);
                    double score = mean + 0.5 * Math.sqrt(Math.log(all + 1.0) / tries) + ThreadLocalRandom.current().nextDouble(0.02);
                    if (score > bestScore) {
                        bestScore = score;
                        best = arm;
                    }
                }

                return best;
            }

            public void opened(int arm, double reach, float reward) {
                int at = arm * 3 + bucket(reach);

                for (int i = 0; i < this.openerTries.length; i++) {
                    if (i % 3 == at % 3) {
                        this.openerReward[i] = this.openerReward[i] * 0.97F;
                        this.openerTries[i] = this.openerTries[i] * 0.97F;
                    }
                }

                this.openerReward[at] = this.openerReward[at] + reward;
                this.openerTries[at]++;
                this.dirty = true;
            }

            private static int bucket(double reach) {
                return reach <= 2.6 ? 0 : (reach <= 3.0 ? 1 : 2);
            }

            public boolean pearlsWhenLow() {
                return this.lowSpells >= 2 && this.pearlLowRate >= 0.5F;
            }

            private RivalBook.Rival copy() {
                return (RivalBook.Rival)RivalBook.GSON.fromJson(RivalBook.GSON.toJson(this), RivalBook.Rival.class);
            }
        }
    }
}
