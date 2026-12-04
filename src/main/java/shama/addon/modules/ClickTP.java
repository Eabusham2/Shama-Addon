package shama.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.FreeLook;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.Camera;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.item.BlockItem;
import net.minecraft.item.consume.UseAction;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.predicate.entity.EntityPredicates;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.hit.HitResult.Type;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Direction.Axis;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.RaycastContext.FluidHandling;
import net.minecraft.world.RaycastContext.ShapeType;
import shama.addon.pvp.Pvp.MeleeAttacks;

/**
 * ClickTP++ — teleport forward along your look by sending stepped position packets. Bind a key; press to blink. Server-validated, so distance is capped on strict servers.
 * Right-click teleport (from the old client) instead keeps the module on and teleports you onto any block you right-click, up to 210 blocks away.
 */
public class ClickTP extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Double> distance = sg.add(new DoubleSetting.Builder().name("distance").description("Maximum distance in blocks.").defaultValue(6).min(1).sliderRange(1, 20).build());
    private final Setting<Integer> steps = sg.add(new IntSetting.Builder().name("steps").description("Packets to split the jump into (more = smoother/safer).").defaultValue(4).range(1, 20).build());

    private final SettingGroup sgClick = settings.createGroup("Right-click teleport");
    private final Setting<Boolean> rightClick = sgClick.add(new BoolSetting.Builder().name("right-click-teleport (risky)").description("Keep click-tp++ on and teleport onto any block you right-click with an empty hand or a tool, up to 210 blocks away. Sends a burst of on-ground packets first so the server accepts the long move. Replaces the one-shot blink above.").defaultValue(false).build());

    public ClickTP() { super(shama.addon.ShamaAddon.MOVEMENT, "click-tp++", "Blink forward along your look, or teleport onto any block you right-click."); }

    @Override
    public void onActivate() {
        if (rightClick.get()) return;
        if (mc.player == null || mc.getNetworkHandler() == null) { toggle(); return; }
        Vec3d look = mc.player.getRotationVec(1f).multiply(1, 0, 1).normalize();
        double per = distance.get() / steps.get();
        double x = mc.player.getX(), y = mc.player.getY(), z = mc.player.getZ();
        for (int i = 0; i < steps.get(); i++) {
            x += look.x * per; z += look.z * per;
            mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(x, y, z, false, mc.player.horizontalCollision));
        }
        mc.player.setPosition(x, y, z);
        toggle(); // one-shot
    }

    // ------------------------------------------------------------------ right-click teleport (the old client's Click TP)

    @EventHandler
    private void onPostTick(TickEvent.Post event) {
        if (!rightClick.get()) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity player = mc.player;
        ClientWorld level = mc.world;
        if (player != null && level != null) {
            if (player.getInventory().getSelectedStack().getUseAction() == UseAction.NONE) {
                if (mc.options.useKey.isPressed()) {
                    Camera camera = mc.gameRenderer.getCamera();
                    Vec3d cameraPos = camera.getCameraPos();
                    Vec3d direction = Vec3d.fromPolar(camera.getPitch(), camera.getYaw());
                    boolean freecamOn = MeleeAttacks.freecamOn();
                    HitResult crosshair = freecamOn ? pickFromCamera(player, level, cameraPos, direction) : mc.crosshairTarget;
                    if (crosshair != null) {
                        if (crosshair.getType() == Type.ENTITY
                            && player.interact(((EntityHitResult)crosshair).getEntity(), Hand.MAIN_HAND) != ActionResult.PASS) {
                            return;
                        }

                        if (crosshair.getType() == Type.BLOCK && player.getMainHandStack().getItem() instanceof BlockItem) {
                            return;
                        }
                    }

                    BlockHitResult hit = level.raycast(
                        new RaycastContext(cameraPos, cameraPos.add(direction.multiply(210.0)), ShapeType.OUTLINE, FluidHandling.NONE, player)
                    );
                    if (hit.getType() == Type.BLOCK) {
                        if (hit.isInsideBlock() && !freecamOn) {
                            if (Modules.get().isActive(FreeLook.class)) {
                                return;
                            }
                        }

                        BlockPos pos = hit.getBlockPos();
                        Direction side = hit.getSide();
                        if (level.getBlockState(pos).onUse(level, player, hit) == ActionResult.PASS) {
                            BlockState state = level.getBlockState(pos);
                            VoxelShape shape = state.getCollisionShape(level, pos);
                            if (shape.isEmpty()) {
                                shape = state.getOutlineShape(level, pos);
                            }

                            double height = shape.isEmpty() ? 1.0 : shape.getMax(Axis.Y);
                            Vec3d newPos = new Vec3d(pos.getX() + 0.5 + side.getOffsetX(), pos.getY() + height, pos.getZ() + 0.5 + side.getOffsetZ());
                            int packetsRequired = (int)Math.ceil(player.getEntityPos().distanceTo(newPos) / 10.0) - 1;
                            if (packetsRequired > 19) {
                                packetsRequired = 0;
                            }

                            for (int i = 0; i < packetsRequired; i++) {
                                player.networkHandler.sendPacket(new PlayerMoveC2SPacket.OnGroundOnly(true, true));
                            }

                            player.networkHandler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(newPos.x, newPos.y, newPos.z, true, true));
                            player.setPosition(newPos);
                        }
                    }
                }
            }
        }
    }

    private static HitResult pickFromCamera(ClientPlayerEntity player, ClientWorld level, Vec3d eye, Vec3d dir) {
        double blockRange = player.getBlockInteractionRange();
        double entityRange = player.getEntityInteractionRange();
        double reach = Math.max(blockRange, entityRange);
        double reachSq = reach * reach;
        BlockHitResult blockHit = level.raycast(new RaycastContext(eye, eye.add(dir.multiply(reach)), ShapeType.OUTLINE, FluidHandling.NONE, player));
        double blockDistSq = blockHit.getPos().squaredDistanceTo(eye);
        if (blockHit.getType() != Type.MISS) {
            reachSq = blockDistSq;
            reach = Math.sqrt(blockDistSq);
        }

        Vec3d end = eye.add(dir.multiply(reach));
        Box searchBox = new Box(eye, end).expand(1.0);
        EntityHitResult entityHit = ProjectileUtil.raycast(player, eye, end, searchBox, EntityPredicates.CAN_HIT, reachSq);
        if (entityHit != null && entityHit.getPos().squaredDistanceTo(eye) < blockDistSq) {
            return entityHit.getPos().isInRange(eye, entityRange) ? entityHit : null;
        } else {
            return blockHit.getPos().isInRange(eye, blockRange) ? blockHit : null;
        }
    }
}
