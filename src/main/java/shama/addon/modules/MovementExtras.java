package shama.addon.modules;

import java.util.ArrayList;
import java.util.List;
import meteordevelopment.meteorclient.events.entity.EntityAddedEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.network.packet.c2s.play.ClientTickEndC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import shama.addon.util.Chat;
import net.minecraft.util.math.Vec3d;

/**
 * Movement Extras++ — merged minor movement tweaks with tickboxes:
 *   gui-move       : keep walking with WASD while a screen (chest/inventory) is open.
 *   entity-control : steer the entity you're riding (pig/boat/horse) with WASD + look.
 *   slippy         : reduce ground friction so you slide like on ice.
 *   reverse-step    : step DOWN small ledges smoothly instead of walking off and falling.
 *   air-stuck      : freezes you in place, even mid-air.
 *   anti-trap      : removes the armor stands and chest minecarts used to box players in.
 */
public class MovementExtras extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Boolean> guiMove = sg.add(new BoolSetting.Builder().name("gui-move").description("Keep moving while a screen is open.").defaultValue(false).build());
    private final Setting<Boolean> entityControl = sg.add(new BoolSetting.Builder().name("entity-control").description("Steer the entity you're riding.").defaultValue(false).build());
    private final Setting<Boolean> slippy = sg.add(new BoolSetting.Builder().name("slippy").description("Make movement slippery like ice.").defaultValue(false).build());
    private final Setting<Double> slipAmount = sg.add(new DoubleSetting.Builder().name("slip-amount").description("How slippery movement is.").defaultValue(1.5).min(1).sliderRange(1, 4).visible(slippy::get).build());
    private final Setting<Boolean> reverseStep = sg.add(new BoolSetting.Builder().name("reverse-step").description("Step down off edges smoothly instead of falling.").defaultValue(false).build());

    private final SettingGroup sgStuck = settings.createGroup("Air stuck");
    private final Setting<Boolean> airStuck = sgStuck.add(new BoolSetting.Builder().name("air-stuck (risky)").description("Freezes you in place, even mid-air: no movement and no movement packets go out. Servers notice a player that stops sending them.").defaultValue(false).build());
    private final Setting<Keybind> airStuckKey = sgStuck.add(new KeybindSetting.Builder().name("air-stuck-key").description("Key that turns air stuck on and off while this module is on.").defaultValue(Keybind.none()).action(() -> airStuck.set(!airStuck.get())).build());

    private final SettingGroup sgTrap = settings.createGroup("Anti trap");
    private final Setting<Boolean> antiTrap = sgTrap.add(new BoolSetting.Builder().name("anti-trap").description("Lets you escape from armor stands and chest minecarts by removing them on your side.").defaultValue(false).build());
    private final Setting<Boolean> removeExisting = sgTrap.add(new BoolSetting.Builder().name("remove-existing").description("Clear the ones already around you when anti trap turns on.").defaultValue(true).visible(antiTrap::get).build());
    private final Setting<Boolean> preventSpawn = sgTrap.add(new BoolSetting.Builder().name("prevent-spawn").description("Remove new ones the moment they appear.").defaultValue(true).visible(antiTrap::get).build());
    private final Setting<Boolean> armorStands = sgTrap.add(new BoolSetting.Builder().name("armor-stands").description("Treat armor stands as traps.").defaultValue(true).visible(antiTrap::get).build());
    private final Setting<Boolean> chestMinecarts = sgTrap.add(new BoolSetting.Builder().name("chest-minecarts").description("Treat chest minecarts as traps.").defaultValue(true).visible(antiTrap::get).build());

    private static volatile MovementExtras active;
    private final AntiTrap trap = new AntiTrap();
    private boolean trapWasOn;

    public MovementExtras() {
        super(shama.addon.ShamaAddon.MOVEMENT, "movement-extras++", "GUI-move / entity-control / slippy / reverse-step / air stuck / anti trap in one module.");
    }

    /** Read by the player mixin: skip movement this tick. */
    public static boolean airStuck() {
        MovementExtras m = active;
        return m != null && m.airStuck.get();
    }

    @Override
    public void onActivate() {
        active = this;
        trap.pendingSpawns.clear();
        trapWasOn = false;
    }

    @EventHandler
    private void onSend(PacketEvent.Send event) {
        if (airStuck.get() && (event.packet instanceof ClientTickEndC2SPacket || event.packet instanceof PlayerMoveC2SPacket)) {
            event.cancel();
        }
    }

    @EventHandler
    private void onEntityAdded(EntityAddedEvent event) {
        if (antiTrap.get()) trap.onEntityAdded(event.entity);
    }

    @EventHandler
    private void onTrapTick(TickEvent.Pre event) {
        if (antiTrap.get()) {
            if (!trapWasOn && removeExisting.get()) trap.removeTrapEntities();
            trap.onTick();
        } else {
            trap.pendingSpawns.clear();
        }
        trapWasOn = antiTrap.get();
    }

    /** Anti trap: removes the entities used to box players in, on your side only. */
    private final class AntiTrap {
        private static final int SWEEP_INTERVAL_TICKS = 20;
        private final List<Entity> pendingSpawns = new ArrayList<>();

        private void onEntityAdded(Entity entity) {
            if (preventSpawn.get()) {
                if (this.isTrapEntity(entity)) {
                    this.pendingSpawns.add(entity);
                }
            }
        }

        private void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientWorld level = mc.world;
            ClientPlayerEntity player = mc.player;
            if (level != null && player != null) {
                if (!this.pendingSpawns.isEmpty()) {
                    for (Entity entity : this.pendingSpawns) {
                        if (!entity.isRemoved() && entity.getEntityWorld() == level) {
                            Entity idHolder = level.getEntityById(entity.getId());
                            if ((idHolder == null || idHolder == entity) && this.isTrapEntity(entity) && canRemove(mc, player, entity)) {
                                entity.discard();
                            }
                        }
                    }

                    this.pendingSpawns.clear();
                }

                if (player.age % SWEEP_INTERVAL_TICKS == 0) {
                    for (Entity entityx : this.collectTrapEntities(mc, level, player)) {
                        entityx.discard();
                    }
                }
            } else {
                this.pendingSpawns.clear();
            }
        }

        private void removeTrapEntities() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientWorld level = mc.world;
            if (level != null) {
                List<Entity> traps = this.collectTrapEntities(mc, level, mc.player);

                for (Entity entity : traps) {
                    entity.discard();
                }

                if (!traps.isEmpty()) {
                    Chat.info("[anti-trap] Removed %d %s.", traps.size(), traps.size() == 1 ? "trap entity" : "trap entities");
                }
            }
        }

        private List<Entity> collectTrapEntities(MinecraftClient mc, ClientWorld level, ClientPlayerEntity player) {
            List<Entity> traps = new ArrayList<>();

            for (Entity entity : level.getEntities()) {
                if (this.isTrapEntity(entity) && canRemove(mc, player, entity)) {
                    traps.add(entity);
                }
            }

            return traps;
        }

        private boolean isTrapEntity(Entity entity) {
            if (entity == null) {
                return false;
            } else {
                EntityType<?> type = entity.getType();
                return armorStands.get() && type == EntityType.ARMOR_STAND ? true : chestMinecarts.get() && type == EntityType.CHEST_MINECART;
            }
        }

        private static boolean canRemove(MinecraftClient mc, ClientPlayerEntity player, Entity entity) {
            if (entity == mc.getCameraEntity()) {
                return false;
            } else {
                return player == null ? true : entity != player && !entity.hasPassengerDeep(player);
            }
        }
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null) return;

        // gui-move: force the movement keybinds from physical key state while a screen is open
        if (guiMove.get() && mc.currentScreen != null) {
            force(mc.options.forwardKey);
            force(mc.options.backKey);
            force(mc.options.leftKey);
            force(mc.options.rightKey);
            force(mc.options.jumpKey);
            force(mc.options.sneakKey);
        }

        // entity-control: drive the ridden entity toward your look with WASD
        if (entityControl.get() && mc.player.hasVehicle()) {
            Entity v = mc.player.getVehicle();
            double mx = 0, mz = 0, rad = Math.toRadians(mc.player.getYaw());
            Vec3d f = new Vec3d(-Math.sin(rad), 0, Math.cos(rad));
            Vec3d r = new Vec3d(Math.cos(rad), 0, Math.sin(rad));
            if (mc.options.forwardKey.isPressed()) { mx += f.x; mz += f.z; }
            if (mc.options.backKey.isPressed()) { mx -= f.x; mz -= f.z; }
            if (mc.options.rightKey.isPressed()) { mx += r.x; mz += r.z; }
            if (mc.options.leftKey.isPressed()) { mx -= r.x; mz -= r.z; }
            double vy = mc.options.jumpKey.isPressed() ? 0.42 : v.getVelocity().y;
            if (mx != 0 || mz != 0) v.setVelocity(mx * 0.4, vy, mz * 0.4);
            v.setYaw(mc.player.getYaw());
        }

        // slippy: amplify horizontal velocity on ground
        if (slippy.get() && mc.player.isOnGround()) {
            Vec3d vel = mc.player.getVelocity();
            mc.player.setVelocity(vel.x * slipAmount.get(), vel.y, vel.z * slipAmount.get());
        }

        // reverse-step: if walking off a 1-block ledge, drop straight down instead of arcing
        if (reverseStep.get() && mc.player.isOnGround() && !mc.player.isSneaking()) {
            Vec3d vel = mc.player.getVelocity();
            if ((vel.x != 0 || vel.z != 0)) {
                var below = mc.player.getBlockPos().down();
                if (mc.world != null && mc.world.getBlockState(below).getCollisionShape(mc.world, below).isEmpty()) {
                    // small assisted descend
                    mc.player.setVelocity(vel.x, -0.3, vel.z);
                }
            }
        }
    }

    private void force(KeyBinding kb) {
        try {
            int code = InputUtil.fromTranslationKey(kb.getBoundKeyTranslationKey()).getCode();
            kb.setPressed(org.lwjgl.glfw.GLFW.glfwGetKey(mc.getWindow().getHandle(), code) == org.lwjgl.glfw.GLFW.GLFW_PRESS);
        } catch (Exception ignored) {}
    }

    @Override
    public void onDeactivate() {
        active = null;
        trap.pendingSpawns.clear();
        if (mc.options == null) return;
        for (KeyBinding k : new KeyBinding[]{mc.options.forwardKey, mc.options.backKey, mc.options.leftKey, mc.options.rightKey, mc.options.jumpKey, mc.options.sneakKey})
            k.setPressed(false);
    }

    @Override public String getInfoString() {
        StringBuilder b = new StringBuilder();
        if (guiMove.get()) b.append("gui ");
        if (entityControl.get()) b.append("control ");
        if (slippy.get()) b.append("slip ");
        if (reverseStep.get()) b.append("rstep ");
        if (airStuck.get()) b.append("stuck ");
        if (antiTrap.get()) b.append("trap");
        return b.length() == 0 ? "off" : b.toString().trim();
    }
}
