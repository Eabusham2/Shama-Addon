package shama.addon.util;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map.Entry;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.LongPredicate;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import meteordevelopment.meteorclient.settings.StringListSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.AbstractFurnaceBlock;
import net.minecraft.block.AbstractPressurePlateBlock;
import net.minecraft.block.AbstractRailBlock;
import net.minecraft.block.AbstractRedstoneGateBlock;
import net.minecraft.block.AbstractTorchBlock;
import net.minecraft.block.AnvilBlock;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.BeehiveBlock;
import net.minecraft.block.BellBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ButtonBlock;
import net.minecraft.block.CarpetBlock;
import net.minecraft.block.CarvedPumpkinBlock;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.ChorusFlowerBlock;
import net.minecraft.block.ConnectingBlock;
import net.minecraft.block.CrafterBlock;
import net.minecraft.block.CraftingTableBlock;
import net.minecraft.block.CropBlock;
import net.minecraft.block.DaylightDetectorBlock;
import net.minecraft.block.DispenserBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FallingBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.FireBlock;
import net.minecraft.block.FluidBlock;
import net.minecraft.block.GlazedTerracottaBlock;
import net.minecraft.block.HopperBlock;
import net.minecraft.block.LadderBlock;
import net.minecraft.block.LecternBlock;
import net.minecraft.block.LeverBlock;
import net.minecraft.block.LoomBlock;
import net.minecraft.block.MultifaceBlock;
import net.minecraft.block.NoteBlock;
import net.minecraft.block.ObserverBlock;
import net.minecraft.block.PillarBlock;
import net.minecraft.block.PistonBlock;
import net.minecraft.block.RedstoneTorchBlock;
import net.minecraft.block.RedstoneWireBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.StonecutterBlock;
import net.minecraft.block.TntBlock;
import net.minecraft.block.TransparentBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.block.VineBlock;
import net.minecraft.block.WallMountedBlock;
import net.minecraft.block.WallRedstoneTorchBlock;
import net.minecraft.block.WallSignBlock;
import net.minecraft.block.WallTorchBlock;
import net.minecraft.block.entity.CrafterBlockEntity;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.enums.BlockFace;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.ChestType;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.block.enums.RailShape;
import net.minecraft.block.enums.SlabType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.CloseHandledScreenC2SPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.CrafterScreenHandler;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos.Mutable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction.Axis;
import net.minecraft.util.math.Direction.AxisDirection;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.RaycastContext.FluidHandling;
import net.minecraft.world.RaycastContext.ShapeType;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import shama.addon.mixin.AccessorMouseHandler;
import shama.addon.pvp.PvpKit.Aim;
import shama.addon.util.Autopilot.Hands;
import shama.addon.pvp.Bots.InventoryCalm;
import shama.addon.donut.Donut.SellRoutine;
import shama.addon.donut.Donut.ServerText;

/** The old client's builder kit, used by schematic-builder++ (old client builder and easy place) and miner++ (area miner): walking and standing, placing and breaking, scaffolding, placement order and server acknowledgements, Litematica placements, and selling leftovers on DonutSMP. */
public final class Builders {
    private Builders() {
    }

    public static final class EasyPlace {
        public static final Logger LOG = LoggerFactory.getLogger("Shama Easy Place");

        private EasyPlace() {
        }

        /** Builder debug lines, only with -Deasyplace.builder.debug=true (was SchematicBuilderModule.trace). */
        public static void trace(String message) {
            if (Boolean.getBoolean("easyplace.builder.debug")) {
                LOG.info("[builder] " + message);
            }
        }
    }

    /**
     * Litematica, reached by reflection: the old client compiled against Litematica and Shama does not, so the few calls
     * the schematic builder and easy place make (the schematic world, the enabled placements' boxes, the render layer
     * range and the schematic ray trace) go through here. Everything answers safely when Litematica is not installed.
     */
    public static final class Litematica {
        private static boolean looked;
        private static Method schematicWorld;
        private static Method placementManager;
        private static Method allPlacements;
        private static Method isEnabled;
        private static Method subRegionBoxes;
        private static Object placementEnabled;
        private static Method pos1;
        private static Method pos2;
        private static Method renderLayerRange;
        private static Method withinRange;
        private static Method[] layerParts;
        private static Method trace;

        private Litematica() {
        }

        /** Litematica and MaLiLib are both installed. */
        public static boolean present() {
            FabricLoader loader = FabricLoader.getInstance();
            return loader.isModLoaded("litematica") && loader.isModLoaded("malilib");
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static synchronized void look() {
            if (looked) return;
            looked = true;
            if (!present()) return;
            try {
                Class<?> handler = Class.forName("fi.dy.masa.litematica.world.SchematicWorldHandler");
                Method world = handler.getMethod("getSchematicWorld");
                Class<?> data = Class.forName("fi.dy.masa.litematica.data.DataManager");
                placementManager = data.getMethod("getSchematicPlacementManager");
                allPlacements = placementManager.getReturnType().getMethod("getAllSchematicsPlacements");
                Class<?> placement = Class.forName("fi.dy.masa.litematica.schematic.placement.SchematicPlacement");
                isEnabled = placement.getMethod("isEnabled");
                Class<?> required = Class.forName("fi.dy.masa.litematica.schematic.placement.SubRegionPlacement$RequiredEnabled");
                subRegionBoxes = placement.getMethod("getSubRegionBoxes", required);
                placementEnabled = Enum.valueOf((Class)required, "PLACEMENT_ENABLED");
                Class<?> box = Class.forName("fi.dy.masa.litematica.selection.Box");
                pos1 = box.getMethod("getPos1");
                pos2 = box.getMethod("getPos2");
                renderLayerRange = data.getMethod("getRenderLayerRange");
                Class<?> range = renderLayerRange.getReturnType();
                withinRange = range.getMethod("isPositionWithinRange", BlockPos.class);
                layerParts = new Method[]{range.getMethod("getLayerMode"), range.getMethod("getLayerRangeMin"), range.getMethod("getLayerRangeMax"), range.getMethod("getLayerSingle"), range.getMethod("getAxis")};
                trace = Class.forName("fi.dy.masa.litematica.util.RayTraceUtils").getMethod("getSchematicWorldTraceIfClosestNoFluids", World.class, Entity.class, double.class);
                schematicWorld = world;
            } catch (ReflectiveOperationException | RuntimeException failure) {
                EasyPlace.LOG.warn("[Litematica] could not reach Litematica's placements: {}", failure.toString());
                schematicWorld = null;
            }
        }

        /** Litematica's schematic world (the blocks the placements want), or null. */
        public static World schematicWorld() {
            look();
            if (schematicWorld == null) return null;
            try {
                return (World)schematicWorld.invoke(null);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return null;
            }
        }

        /** Corner pairs of every enabled sub-region of every enabled placement. */
        public static List<BlockPos[]> enabledBoxes() {
            look();
            List<BlockPos[]> out = new ArrayList<>();
            if (schematicWorld == null) return out;
            try {
                Object manager = placementManager.invoke(null);
                for (Object placement : (Collection<?>)allPlacements.invoke(manager)) {
                    if (!(Boolean)isEnabled.invoke(placement)) continue;
                    for (Object box : ((Map<?, ?>)subRegionBoxes.invoke(placement, placementEnabled)).values()) {
                        BlockPos a = (BlockPos)pos1.invoke(box);
                        BlockPos b = (BlockPos)pos2.invoke(box);
                        if (a != null && b != null) out.add(new BlockPos[]{a, b});
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return out;
            }
            return out;
        }

        /** Inside Litematica's render layer range (everything is when there is no range). */
        public static boolean inRenderLayer(BlockPos pos) {
            look();
            if (schematicWorld == null) return true;
            try {
                Object range = renderLayerRange.invoke(null);
                return range == null || (Boolean)withinRange.invoke(range, pos);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return true;
            }
        }

        /** A hash of the render layer range, to notice when it changes. */
        public static int layerRangeHash() {
            look();
            if (schematicWorld == null) return 0;
            try {
                Object range = renderLayerRange.invoke(null);
                if (range == null) return 0;
                Object[] parts = new Object[layerParts.length];
                for (int i = 0; i < parts.length; i++) parts[i] = layerParts[i].invoke(range);
                return Objects.hash(parts);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return 0;
            }
        }

        /** The schematic block under your crosshair, when it is closer than any real block, as Litematica traces it. */
        public static BlockPos schematicTrace(World world, Entity entity, double range) {
            look();
            if (schematicWorld == null || trace == null) return null;
            try {
                return (BlockPos)trace.invoke(null, world, entity, range);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return null;
            }
        }
    }

    public static final class BlockUser {
        private static final int CLICK_LIMIT = 30;
        private static final int ANSWER_TICKS = 12;
        private static final int OPEN_TICKS = 40;
        private static final int SYNC_TICKS = 4;
        private final BlockPos pos;
        private final BlockState expected;
        private final boolean[] disabledSlots;
        private Aim.Shot shot;
        private BlockState before;
        private int phase;
        private int phaseTicks;
        private int clicks;
        private int rounds;
        private boolean lever;

        private BlockUser(BlockPos pos, BlockState expected, boolean[] disabledSlots) {
            this.pos = pos;
            this.expected = expected;
            this.disabledSlots = disabledSlots;
        }

        public static BlockUser adjust(BlockPos pos, BlockState expected) {
            return new BlockUser(pos, expected, null);
        }

        public static BlockUser crafter(BlockPos pos, boolean[] disabledSlots) {
            return new BlockUser(pos, null, disabledSlots);
        }

        public static BlockUser lever(BlockPos pos, BlockState expected) {
            BlockUser user = new BlockUser(pos, expected, null);
            user.lever = true;
            return user;
        }

        public BlockPos pos() {
            return this.pos;
        }

        public boolean crafter() {
            return this.disabledSlots != null;
        }

        public BlockUser.Result tick(MinecraftClient mc) {
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.world != null && mc.interactionManager != null) {
                this.phaseTicks++;
                BlockState now = mc.world.getBlockState(this.pos);
                if (this.lever) {
                    if (!now.contains(Properties.POWERED)) {
                        return BlockUser.Result.FAILED;
                    }

                    if (now.get(Properties.POWERED) == this.expected.get(Properties.POWERED)) {
                        return BlockUser.Result.DONE;
                    }
                } else if (this.disabledSlots == null && StateRules.done(now, this.expected)) {
                    return BlockUser.Result.DONE;
                }

                switch (this.phase) {
                    case 0:
                        if (player.isSneaking() || player.currentScreenHandler != player.playerScreenHandler) {
                            return BlockUser.Result.RUNNING;
                        }

                        this.shot = Aim.at(mc, this.pos);
                        if (this.shot == null) {
                            return BlockUser.Result.FAILED;
                        }

                        emptyHand(player);
                        this.next(1);
                        break;
                    case 1:
                        Aim.turn(mc, this.shot.yaw(), this.shot.pitch(), 22.0F);
                        if (Aim.looking(player, this.shot.yaw(), this.shot.pitch()) && this.phaseTicks >= 2) {
                            this.before = mc.world.getBlockState(this.pos);
                            if (!mc.interactionManager.interactBlock(player, Hand.MAIN_HAND, this.shot.hit()).isAccepted()) {
                                return BlockUser.Result.FAILED;
                            }

                            player.swingHand(Hand.MAIN_HAND);
                            this.clicks++;
                            this.next(this.disabledSlots == null ? 2 : 3);
                            break;
                        }

                        if (this.phaseTicks > 30) {
                            return BlockUser.Result.FAILED;
                        }

                        return BlockUser.Result.RUNNING;
                    case 2:
                        if (!mc.world.getBlockState(this.pos).equals(this.before) || this.phaseTicks > 12) {
                            if (this.clicks >= 30) {
                                return BlockUser.Result.FAILED;
                            }

                            this.next(0);
                        }
                        break;
                    case 3:
                        if (player.currentScreenHandler instanceof CrafterScreenHandler && this.phaseTicks >= 4) {
                            this.next(4);
                        } else if (this.phaseTicks > 40) {
                            return BlockUser.Result.FAILED;
                        }
                        break;
                    case 4:
                        if (!(player.currentScreenHandler instanceof CrafterScreenHandler menu)) {
                            return BlockUser.Result.FAILED;
                        }

                        boolean var10 = false;

                        for (int var11 = 0; var11 < 9; var11++) {
                            if (menu.isSlotDisabled(var11) != this.disabledSlots[var11] && !menu.getSlot(var11).hasStack()) {
                                boolean enable = !this.disabledSlots[var11];
                                menu.setSlotEnabled(var11, enable);
                                mc.interactionManager.slotChangedState(var11, menu.syncId, enable);
                                var10 = true;
                            }
                        }

                        this.next(var10 ? 5 : 6);
                        break;
                    case 5:
                        if (this.phaseTicks >= 12) {
                            this.next(6);
                        }
                        break;
                    case 6:
                        boolean right = player.currentScreenHandler instanceof CrafterScreenHandler menu && this.matches(menu);
                        player.closeHandledScreen();
                        if (right) {
                            return BlockUser.Result.DONE;
                        }

                        if (++this.rounds >= 2) {
                            return BlockUser.Result.FAILED;
                        }

                        this.next(0);
                        break;
                    default:
                        return BlockUser.Result.FAILED;
                }

                return BlockUser.Result.RUNNING;
            } else {
                return BlockUser.Result.FAILED;
            }
        }

        public void close(MinecraftClient mc) {
            ClientPlayerEntity player = mc.player;
            if (player != null && this.disabledSlots != null && player.currentScreenHandler instanceof CrafterScreenHandler) {
                player.closeHandledScreen();
            }
        }

        private static void emptyHand(ClientPlayerEntity player) {
            PlayerInventory inventory = player.getInventory();
            if (inventory.getStack(inventory.getSelectedSlot()).getItem() instanceof BlockItem) {
                int fallback = -1;

                for (int slot = 0; slot < 9; slot++) {
                    ItemStack stack = inventory.getStack(slot);
                    if (stack.isEmpty()) {
                        inventory.setSelectedSlot(slot);
                        return;
                    }

                    if (fallback < 0 && !(stack.getItem() instanceof BlockItem)) {
                        fallback = slot;
                    }
                }

                if (fallback >= 0) {
                    inventory.setSelectedSlot(fallback);
                }
            }
        }

        private boolean matches(CrafterScreenHandler menu) {
            for (int slot = 0; slot < 9; slot++) {
                if (menu.isSlotDisabled(slot) != this.disabledSlots[slot]) {
                    return false;
                }
            }

            return true;
        }

        private void next(int value) {
            this.phase = value;
            this.phaseTicks = 0;
        }
        public static enum Result {
            RUNNING,
            DONE,
            FAILED;
        }
    }

    public static final class Breaker {
        private static final int TIME_LIMIT = 100;
        private static final int LEAN_TICKS = 40;
        private static final float TURN = 22.0F;
        private static final Random HAND = new Random();
        private static final float WOBBLE_CHANCE = 0.3F;
        private static final double WOBBLE_DEGREES = 0.35;
        private final BlockPos pos;
        private final boolean mayLean;
        private final Direction side;
        private static final float VARIED_CHANCE = 0.2F;
        private final boolean varied = HAND.nextFloat() < 0.2F;
        private final double u = this.varied ? MathHelper.clamp(0.5 + HAND.nextGaussian() * 0.12, 0.22, 0.78) : 0.5;
        private final double v = this.varied ? MathHelper.clamp(0.5 + HAND.nextGaussian() * 0.12, 0.22, 0.78) : 0.5;
        private Direction face;
        private Direction leanWay;
        private boolean leaning;
        private float yaw;
        private float pitch;
        private int phase;
        private int ticks;
        private int react = -1;

        public Breaker(BlockPos pos, boolean mayLean) {
            this(pos, mayLean, null);
        }

        public Breaker(BlockPos pos, boolean mayLean, Direction side) {
            this.pos = pos;
            this.mayLean = mayLean;
            this.side = side;
        }

        private Aim.Shot shot(MinecraftClient mc) {
            return this.side == null ? Aim.at(mc, this.pos) : Aim.mine(mc, this.pos, this.side, this.u, this.v);
        }

        public BlockPos pos() {
            return this.pos;
        }

        public Breaker.Result tick(MinecraftClient mc) {
            ClientPlayerEntity player = mc.player;
            if (player == null || mc.world == null || mc.interactionManager == null) {
                return this.finish(mc, Breaker.Result.FAILED);
            } else if (mc.world.getBlockState(this.pos).isAir()) {
                if (this.phase >= 2) {
                    mc.interactionManager.cancelBlockBreaking();
                }

                return this.finish(mc, Breaker.Result.DONE);
            } else if (++this.ticks > 100) {
                mc.interactionManager.cancelBlockBreaking();
                return this.finish(mc, Breaker.Result.FAILED);
            } else {
                switch (this.phase) {
                    case 0:
                        Aim.Shot shot = this.shot(mc);
                        if (shot == null) {
                            if (this.mayLean && this.ticks <= 40) {
                                if (this.leanWay == null) {
                                    this.leanWay = this.leanWay(mc, player);
                                }

                                if (this.leanWay == null) {
                                    return this.finish(mc, Breaker.Result.FAILED);
                                }

                                this.leaning = true;
                                mc.options.sneakKey.setPressed(true);
                                float off = Aim.turn(mc, this.leanWay.getPositiveHorizontalDegrees(), 70.0F, 22.0F);
                                mc.options.forwardKey.setPressed(off < 20.0F);
                                return Breaker.Result.RUNNING;
                            }

                            return this.finish(mc, Breaker.Result.FAILED);
                        }

                        if (this.leaning) {
                            mc.options.forwardKey.setPressed(false);
                        }

                        this.face = shot.hit().getSide();
                        this.yaw = shot.yaw();
                        this.pitch = shot.pitch();
                        this.phase = 1;
                        break;
                    case 1:
                        if (this.react < 0) {
                            if (!(Aim.turn(mc, this.yaw, this.pitch, 22.0F) > 1.0F) && !(Math.abs(player.getPitch() - this.pitch) > 1.0F)) {
                                Aim.Shot shotx = this.shot(mc);
                                if (shotx == null) {
                                    this.phase = 0;
                                    return Breaker.Result.RUNNING;
                                }

                                this.face = shotx.hit().getSide();
                                Aim.look(mc, shotx.yaw(), shotx.pitch());
                                this.yaw = player.getYaw();
                                this.pitch = player.getPitch();
                                this.react = this.varied ? (int)MathHelper.clamp(Math.round(Math.exp(Math.log(2.6) + HAND.nextGaussian() * 0.35)), 2L, 6L) : 2;
                                return Breaker.Result.RUNNING;
                            }

                            return Breaker.Result.RUNNING;
                        }

                        if (--this.react > 0) {
                            return Breaker.Result.RUNNING;
                        }

                        BlockHitResult hit = Aim.trace(mc, player, player.getYaw(), player.getPitch(), player.getBlockInteractionRange());
                        if (hit == null || hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(this.pos) || hit.getSide() != this.face) {
                            this.react = -1;
                            return Breaker.Result.RUNNING;
                        }

                        mc.interactionManager.attackBlock(this.pos, this.face);
                        player.swingHand(Hand.MAIN_HAND);
                        this.phase = 2;
                        break;
                    default:
                        if (this.side != null && this.varied && HAND.nextFloat() < 0.3F) {
                            this.wobble(mc, player);
                        }

                        Aim.look(mc, this.yaw, this.pitch);
                        mc.interactionManager.updateBlockBreakingProgress(this.pos, this.face);
                        player.swingHand(Hand.MAIN_HAND);
                }

                return Breaker.Result.RUNNING;
            }
        }

        private void wobble(MinecraftClient mc, ClientPlayerEntity player) {
            float nextYaw = this.yaw + (float)(HAND.nextGaussian() * 0.35);
            float nextPitch = this.pitch + (float)(HAND.nextGaussian() * 0.35 * 0.7);
            BlockHitResult hit = Aim.trace(mc, player, nextYaw, nextPitch, player.getBlockInteractionRange());
            if (hit != null && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(this.pos) && hit.getSide() == this.face) {
                Aim.look(mc, nextYaw, nextPitch);
                this.yaw = player.getYaw();
                this.pitch = player.getPitch();
            }
        }

        private Direction leanWay(MinecraftClient mc, ClientPlayerEntity player) {
            BlockPos feet = player.getBlockPos();
            Direction best = null;

            for (Direction way : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
                if (mc.world.getBlockState(this.pos.offset(way)).isReplaceable()) {
                    BlockPos beside = feet.offset(way);
                    if (mc.world.getBlockState(beside).getCollisionShape(mc.world, beside).isEmpty()
                        && mc.world.getBlockState(beside.up()).getCollisionShape(mc.world, beside.up()).isEmpty()
                        && (
                            best == null
                                || Math.abs(MathHelper.wrapDegrees(way.getPositiveHorizontalDegrees() - player.getYaw()))
                                    < Math.abs(MathHelper.wrapDegrees(best.getPositiveHorizontalDegrees() - player.getYaw()))
                        )) {
                        best = way;
                    }
                }
            }

            return best;
        }

        public void release(MinecraftClient mc) {
            this.finish(mc, Breaker.Result.FAILED);
        }

        private Breaker.Result finish(MinecraftClient mc, Breaker.Result result) {
            if (this.leaning) {
                mc.options.forwardKey.setPressed(false);
                mc.options.sneakKey.setPressed(false);
                this.leaning = false;
            }

            return result;
        }
        public static enum Result {
            RUNNING,
            DONE,
            FAILED;
        }
    }

    public static final class Bridger {
        private static final int EDGE_TICKS = 40;
        private static final int HOLD_TICKS = 20;
        private static final int ANSWER_TICKS = 12;
        private static final int TURN_TICKS = 30;
        private static final int STEP_TICKS = 40;
        private static final int TRIES = 2;
        private static final double LEANING = 0.18;
        private final BlockPos from;
        private final BlockPos spot;
        private final BlockPos leaf;
        private final Direction way;
        private final Set<Long> scaffold;
        private final Item material;
        private boolean chained;
        private int phase;
        private int phaseTicks;
        private int stillTicks;
        private int onAim;
        private int clickedAt = -1;
        private int tries;
        private Vec3d lastPos;

        public Bridger(BlockPos from, BlockPos spot, Set<Long> scaffold, Item material) {
            this.from = from;
            this.spot = spot;
            this.leaf = spot.down();
            this.way = spot.getX() > from.getX()
                ? Direction.EAST
                : (spot.getX() < from.getX() ? Direction.WEST : (spot.getZ() > from.getZ() ? Direction.SOUTH : Direction.NORTH));
            this.scaffold = scaffold;
            this.material = material;
        }

        public BlockPos spot() {
            return this.spot;
        }

        public Bridger chained() {
            this.chained = true;
            return this;
        }

        public Bridger.Result tick(MinecraftClient mc) {
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.world != null && mc.interactionManager != null) {
                mc.options.sneakKey.setPressed(true);
                this.phaseTicks++;
                boolean leafThere = this.material == null ? Scaffold.block(mc.world.getBlockState(this.leaf)) : !mc.world.getBlockState(this.leaf).isReplaceable();
                switch (this.phase) {
                    case 0:
                        if (leafThere) {
                            this.next(3);
                            return Bridger.Result.RUNNING;
                        }

                        if (this.material == null ? !Scaffold.has(player) : !Hands.has(player, stack -> stack.isOf(this.material))) {
                            return Bridger.Result.FAILED;
                        }

                        boolean held = this.material == null ? Scaffold.hold(mc, player) : Hands.hold(mc, player, stack -> stack.isOf(this.material));
                        if (!held) {
                            return this.phaseTicks > 20 ? Bridger.Result.FAILED : Bridger.Result.RUNNING;
                        }

                        this.lastPos = player.getEntityPos();
                        this.next(1);
                        break;
                    case 1:
                        double out = this.past(player.getEntityPos());
                        Vec3d pos = player.getEntityPos();
                        this.stillTicks = pos.squaredDistanceTo(this.lastPos) < 1.0E-4 ? this.stillTicks + 1 : 0;
                        this.lastPos = pos;
                        if (out > 0.18 || out > 0.03 && this.stillTicks >= 3) {
                            mc.options.forwardKey.setPressed(false);
                            this.next(2);
                            return Bridger.Result.RUNNING;
                        }

                        if (this.phaseTicks > 40) {
                            return Bridger.Result.FAILED;
                        }

                        float off = Aim.turn(mc, this.way.getPositiveHorizontalDegrees(), 30.0F, 22.0F);
                        mc.options.forwardKey.setPressed(off < 20.0F);
                        break;
                    case 2:
                        if (leafThere) {
                            if (this.material == null) {
                                this.scaffold.add(this.leaf.asLong());
                            }

                            this.next(3);
                            return Bridger.Result.RUNNING;
                        }

                        if (!player.isSneaking()) {
                            if (this.phaseTicks > 10) {
                                return this.retry(mc);
                            }

                            return Bridger.Result.RUNNING;
                        }

                        if (this.clickedAt < 0) {
                            Aim.Shot shot = Aim.side(mc, this.from.down(), this.way);
                            if (shot == null) {
                                return this.retry(mc);
                            }

                            Aim.turn(mc, shot.yaw(), shot.pitch(), 22.0F);
                            if (!Aim.looking(player, shot.yaw(), shot.pitch())) {
                                this.onAim = 0;
                                if (this.phaseTicks > 30) {
                                    return this.retry(mc);
                                }

                                return Bridger.Result.RUNNING;
                            }

                            if (++this.onAim < 2) {
                                return Bridger.Result.RUNNING;
                            }

                            ItemStack hand = player.getMainHandStack();
                            if (this.material == null ? !Scaffold.item(hand) : !hand.isOf(this.material)) {
                                if (++this.tries >= 2) {
                                    return Bridger.Result.FAILED;
                                }

                                this.next(0);
                                return Bridger.Result.RUNNING;
                            }

                            if (mc.interactionManager.interactBlock(player, Hand.MAIN_HAND, shot.hit()).isAccepted()) {
                                player.swingHand(Hand.MAIN_HAND);
                            }

                            this.clickedAt = this.phaseTicks;
                        } else if (this.phaseTicks - this.clickedAt > 12) {
                            return this.retry(mc);
                        }
                        break;
                    case 3:
                        Vec3d posx = player.getEntityPos();
                        double dx = this.spot.getX() + 0.5 - posx.x;
                        double dz = this.spot.getZ() + 0.5 - posx.z;
                        boolean there = player.isOnGround() && player.getBlockPos().equals(this.spot);
                        if (there && (this.chained || Math.abs(dx) < 0.25 && Math.abs(dz) < 0.25)) {
                            this.release(mc);
                            return Bridger.Result.DONE;
                        }

                        if (this.phaseTicks > 40) {
                            return Bridger.Result.FAILED;
                        }

                        float turnOff = Aim.turn(mc, (float)Math.toDegrees(Math.atan2(-dx, dz)), 30.0F, 22.0F);
                        mc.options.forwardKey.setPressed(turnOff < 30.0F);
                        break;
                    default:
                        return Bridger.Result.FAILED;
                }

                return Bridger.Result.RUNNING;
            } else {
                return Bridger.Result.FAILED;
            }
        }

        private double past(Vec3d pos) {
            double edge = this.way.getDirection() == AxisDirection.POSITIVE ? 1.0 : 0.0;

            return switch (this.way.getAxis()) {
                case X -> (pos.x - (this.from.getX() + edge)) * this.way.getOffsetX();
                case Z -> (pos.z - (this.from.getZ() + edge)) * this.way.getOffsetZ();
                default -> 0.0;
            };
        }

        private Bridger.Result retry(MinecraftClient mc) {
            if (++this.tries >= 2) {
                return Bridger.Result.FAILED;
            } else {
                this.lastPos = mc.player == null ? this.lastPos : mc.player.getEntityPos();
                this.next(1);
                return Bridger.Result.RUNNING;
            }
        }

        private void next(int value) {
            this.phase = value;
            this.phaseTicks = 0;
            this.stillTicks = 0;
            this.onAim = 0;
            this.clickedAt = -1;
        }

        public void release(MinecraftClient mc) {
            mc.options.forwardKey.setPressed(false);
            mc.options.sneakKey.setPressed(false);
        }
        public static enum Result {
            RUNNING,
            DONE,
            FAILED;
        }
    }

    public static final class BuildOrder {
        public static final int STAGE_NORMAL = 0;
        public static final int STAGE_PISTON = 1;
        public static final int STAGE_OBSERVER = 2;
        public static final int STAGE_POWER = 3;
        private static final int MAX_TRACK = 512;

        private BuildOrder() {
        }

        public static boolean powerOrTnt(BlockState state) {
            Block block = state.getBlock();
            return block == Blocks.REDSTONE_BLOCK || block instanceof RedstoneTorchBlock || block instanceof DaylightDetectorBlock || block instanceof TntBlock;
        }

        public static boolean late(World schematic, BlockPos pos, BlockState expected, boolean machineLast) {
            return stage(schematic, pos, expected, machineLast) > 0;
        }

        public static int stage(World schematic, BlockPos pos, BlockState expected, boolean machineLast) {
            int own = ownStage(schematic, pos, expected, machineLast);
            if (own != 0) {
                return own;
            } else {
                BlockPos support = hangsOn(expected, pos);
                return support == null ? 0 : ownStage(schematic, support, schematic.getBlockState(support), machineLast);
            }
        }

        private static int ownStage(World schematic, BlockPos pos, BlockState expected, boolean machineLast) {
            if (powerOrTnt(expected) || pushedIntoTnt(schematic, pos, expected) != null) {
                return 3;
            } else if (!machineLast) {
                return 0;
            } else {
                Block block = expected.getBlock();
                if (block instanceof PistonBlock) {
                    return 1;
                } else {
                    return block instanceof ObserverBlock ? 2 : 0;
                }
            }
        }

        public static boolean pistonWouldFire(ClientWorld level, BlockPos pos) {
            return level.isReceivingRedstonePower(pos) || level.isReceivingRedstonePower(pos.up());
        }

        public static BlockPos pushedIntoTnt(World schematic, BlockPos pos, BlockState expected) {
            if (!expected.isAir() && !(expected.getBlock() instanceof TntBlock)) {
                for (Direction way : Direction.values()) {
                    BlockState behind = schematic.getBlockState(pos.offset(way.getOpposite()));
                    if (behind.getBlock() instanceof PistonBlock && behind.get(Properties.FACING) == way) {
                        BlockPos ahead = pos.offset(way);
                        if (schematic.getBlockState(ahead).getBlock() instanceof TntBlock) {
                            return ahead;
                        }
                    }
                }

                return null;
            } else {
                return null;
            }
        }

        public static BlockPos railBefore(ClientWorld level, World schematic, BlockPos pos, BlockState expected, Predicate<BlockPos> gaveUp) {
            List<BlockPos> track = track(schematic, pos);
            int index = track.indexOf(pos);
            if (index <= 0) {
                return null;
            } else {
                BlockPos before = track.get(index - 1);
                return !gaveUp.test(before) && !(level.getBlockState(before).getBlock() instanceof AbstractRailBlock) ? before : null;
            }
        }

        public static boolean railShapeOff(BlockState actual, BlockState expected) {
            RailShape want = railShape(expected);
            RailShape got = railShape(actual);
            return want != null && got != null && want != got;
        }

        private static List<BlockPos> track(World schematic, BlockPos pos) {
            Set<BlockPos> seen = new HashSet<>();
            List<BlockPos> stack = new ArrayList<>(List.of(pos));
            BlockPos start = null;

            while (!stack.isEmpty() && seen.size() < 512) {
                BlockPos at = stack.remove(stack.size() - 1);
                if (seen.add(at)) {
                    List<BlockPos> links = links(schematic, at);
                    if (links.size() < 2 && (start == null || before(at, start))) {
                        start = at;
                    }

                    stack.addAll(links);
                }
            }

            if (start == null) {
                for (BlockPos rail : seen) {
                    if (start == null || before(rail, start)) {
                        start = rail;
                    }
                }
            }

            List<BlockPos> order = new ArrayList<>();
            Set<BlockPos> laid = new HashSet<>();
            BlockPos at = start;

            while (at != null && laid.add(at)) {
                order.add(at);
                BlockPos next = null;

                for (BlockPos link : links(schematic, at)) {
                    if (!laid.contains(link) && (next == null || before(link, next))) {
                        next = link;
                    }
                }

                at = next;
            }

            return order;
        }

        private static boolean before(BlockPos a, BlockPos b) {
            if (a.getY() != b.getY()) {
                return a.getY() < b.getY();
            } else {
                return a.getX() != b.getX() ? a.getX() < b.getX() : a.getZ() < b.getZ();
            }
        }

        private static List<BlockPos> links(World schematic, BlockPos pos) {
            List<BlockPos> out = new ArrayList<>(2);
            RailShape shape = railShape(schematic.getBlockState(pos));
            if (shape == null) {
                return out;
            } else {
                for (BlockPos end : ends(pos, shape)) {
                    BlockPos other = railAt(schematic, end);
                    if (other != null) {
                        RailShape otherShape = railShape(schematic.getBlockState(other));

                        for (BlockPos back : ends(other, otherShape)) {
                            if (pos.equals(railAt(schematic, back))) {
                                out.add(other);
                                break;
                            }
                        }
                    }
                }

                return out;
            }
        }

        private static BlockPos railAt(World schematic, BlockPos cell) {
            if (railShape(schematic.getBlockState(cell)) != null) {
                return cell;
            } else {
                return railShape(schematic.getBlockState(cell.down())) != null ? cell.down() : null;
            }
        }

        private static List<BlockPos> ends(BlockPos pos, RailShape shape) {
            return switch (shape) {
                case NORTH_SOUTH -> List.of(pos.north(), pos.south());
                case EAST_WEST -> List.of(pos.east(), pos.west());
                case ASCENDING_EAST -> List.of(pos.east().up(), pos.west());
                case ASCENDING_WEST -> List.of(pos.west().up(), pos.east());
                case ASCENDING_NORTH -> List.of(pos.north().up(), pos.south());
                case ASCENDING_SOUTH -> List.of(pos.south().up(), pos.north());
                case SOUTH_EAST -> List.of(pos.south(), pos.east());
                case SOUTH_WEST -> List.of(pos.south(), pos.west());
                case NORTH_WEST -> List.of(pos.north(), pos.west());
                case NORTH_EAST -> List.of(pos.north(), pos.east());
            };
        }

        private static RailShape railShape(BlockState state) {
            if (state.getBlock() instanceof AbstractRailBlock rail) {
                Property var3 = rail.getShapeProperty();
                return state.contains(var3) ? (RailShape)state.get(var3) : null;
            } else {
                return null;
            }
        }

        public static boolean lookOnly(BlockState state) {
            Block block = state.getBlock();
            return block instanceof StairsBlock
                || block instanceof AbstractFurnaceBlock
                || block instanceof BarrelBlock
                || block instanceof PillarBlock
                || block instanceof CarvedPumpkinBlock
                || block instanceof GlazedTerracottaBlock
                || block instanceof FenceGateBlock
                || block instanceof LoomBlock
                || block instanceof StonecutterBlock
                || block instanceof LecternBlock
                || block instanceof BeehiveBlock
                || block instanceof AnvilBlock;
        }

        public static List<BlockState> turnedVariants(BlockState state) {
            List<BlockState> out = new ArrayList<>();

            for (Property<?> property : List.of(Properties.FACING, Properties.HORIZONTAL_FACING, Properties.AXIS, Properties.HORIZONTAL_AXIS)) {
                if (state.contains(property)) {
                    for (Object value : property.getValues()) {
                        BlockState turned = with(state, property, value);
                        if (!turned.equals(state)) {
                            out.add(turned);
                        }
                    }
                    break;
                }
            }

            return out;
        }

        private static BlockState with(BlockState state, Property property, Object value) {
            return state.with(property, (Comparable)value);
        }

        public static BlockPos hangsOn(BlockState state, BlockPos pos) {
            Block block = state.getBlock();
            if (block instanceof WallTorchBlock || block instanceof WallRedstoneTorchBlock || block instanceof WallSignBlock || block instanceof LadderBlock) {
                return pos.offset(state.get(Properties.HORIZONTAL_FACING).getOpposite());
            } else if (block instanceof WallMountedBlock) {
                return switch ((BlockFace)state.get(Properties.BLOCK_FACE)) {
                    case FLOOR -> pos.down();
                    case CEILING -> pos.up();
                    case WALL -> pos.offset(state.get(Properties.HORIZONTAL_FACING).getOpposite());
                };
            } else {
                return !(block instanceof RedstoneWireBlock)
                        && !(block instanceof AbstractRedstoneGateBlock)
                        && !(block instanceof AbstractRailBlock)
                        && !(block instanceof CarpetBlock)
                        && !(block instanceof AbstractPressurePlateBlock)
                        && !(block instanceof AbstractTorchBlock)
                    ? null
                    : pos.down();
            }
        }

        public static List<BlockPos> supportCells(BlockState expected, BlockPos pos) {
            Direction look = StateRules.lookFor(expected);
            if (look == null) {
                look = StateRules.flatLookFor(expected);
            }

            if (look != null) {
                List<BlockPos> cells = new ArrayList<>(List.of(pos.offset(look), pos.down()));

                for (Direction side : Direction.Type.HORIZONTAL) {
                    if (side != look) {
                        cells.add(pos.offset(side));
                    }
                }

                if (look != Direction.UP) {
                    cells.add(pos.up());
                }

                return cells;
            } else {
                Block block = expected.getBlock();
                if (block instanceof HopperBlock) {
                    Direction spout = expected.get(Properties.HOPPER_FACING);
                    return spout == Direction.DOWN ? List.of(pos.down(), pos.up()) : List.of(pos.offset(spout));
                } else if (hangsOn(expected, pos) != null) {
                    return List.of();
                } else if (expected.contains(Properties.AXIS)) {
                    Axis axis = expected.get(Properties.AXIS);
                    return List.of(pos.offset(Direction.from(axis, AxisDirection.NEGATIVE)), pos.offset(Direction.from(axis, AxisDirection.POSITIVE)));
                } else if (expected.contains(Properties.SLAB_TYPE)) {
                    return expected.get(Properties.SLAB_TYPE) == SlabType.TOP ? List.of(pos.up()) : List.of(pos.down());
                } else if (expected.contains(Properties.BLOCK_HALF)) {
                    return expected.get(Properties.BLOCK_HALF) == BlockHalf.TOP ? List.of(pos.up()) : List.of(pos.down());
                } else {
                    return List.of(pos.down(), pos.north(), pos.south(), pos.east(), pos.west(), pos.up());
                }
            }
        }

        public static boolean waits(ClientWorld level, World schematic, BlockPos pos, BlockState expected, Predicate<BlockPos> gaveUp, boolean machineLast) {
            Block block = expected.getBlock();
            BlockPos tnt = pushedIntoTnt(schematic, pos, expected);
            if (tnt != null && !(level.getBlockState(tnt).getBlock() instanceof TntBlock)) {
                return true;
            } else if (block instanceof PistonBlock) {
                return pistonWouldFire(level, pos);
            } else if (block instanceof AbstractRailBlock && railBefore(level, schematic, pos, expected, gaveUp) != null) {
                return true;
            } else if (block instanceof ObserverBlock) {
                BlockPos watched = pos.offset(expected.get(Properties.FACING));
                BlockState wanted = schematic.getBlockState(watched);
                if (BlockStateUtil.requiredItem(wanted) == null || stage(schematic, watched, wanted, machineLast) > 2 || gaveUp.test(watched)) {
                    return false;
                } else {
                    return wanted.getBlock() instanceof ObserverBlock && watched.offset(wanted.get(Properties.FACING)).equals(pos)
                        ? false
                        : !StateRules.placed(level.getBlockState(watched), wanted);
                }
            } else if (block instanceof FallingBlock) {
                return FallingBlock.canFallThrough(level.getBlockState(pos.down()));
            } else if (!expected.contains(Properties.WATERLOGGED) && expected.getFluidState().isStill() && expected.getFluidState().isIn(FluidTags.WATER)) {
                return !level.getFluidState(pos).isStill() || !level.getFluidState(pos).isIn(FluidTags.WATER);
            } else {
                return block instanceof TntBlock ? level.isReceivingRedstonePower(pos) : false;
            }
        }
    }

    public static final class BuildScan {
        public static final int NONE = Integer.MAX_VALUE;
        public final List<BuildScan.Cell> missing = new ArrayList<>();
        public final List<BuildScan.Cell> adjust = new ArrayList<>();
        public final List<BuildScan.Liquid> liquids = new ArrayList<>();
        public final Set<Long> waiting = new HashSet<>();
        public final List<BlockPos> poweredTnt = new ArrayList<>();
        public final List<BlockPos> tntForPlayer = new ArrayList<>();
        public final List<BlockPos> afterTntForPlayer = new ArrayList<>();
        private final List<BuildScan.Cell> tntCells = new ArrayList<>();
        private boolean powerLeft;
        private final Set<Long> waterBelow = new HashSet<>();
        private final Map<Long, Integer> staged = new HashMap<>();
        private final List<BuildScan.Cell> lateCells = new ArrayList<>();
        private boolean machineLast;
        public int late;
        public int leversOff;
        public final List<BlockPos> levers = new ArrayList<>();
        public int railsOff;
        public final List<BlockPos> crafters = new ArrayList<>();
        public final Map<BlockPos, boolean[]> crafterSlots = new HashMap<>();
        public int layer = Integer.MAX_VALUE;
        public int wrong;
        public int noItem;
        public int unloaded;
        public boolean wholeSchematic = true;
        private boolean placeTnt;

        public static BuildScan run(
            ClientWorld level,
            World schematic,
            List<SchematicManager.ActiveBox> boxes,
            Predicate<BlockPos> deferred,
            Predicate<BlockPos> gaveUp,
            Predicate<BlockPos> waterPending,
            boolean lateNow,
            Set<Long> scaffold,
            Set<Long> craftersDone,
            boolean wantCrafters,
            boolean placeTnt,
            boolean machineLast
        ) {
            BuildScan scan = new BuildScan();
            scan.placeTnt = placeTnt;
            scan.machineLast = machineLast;
            if (boxes.isEmpty()) {
                return scan;
            } else {
                int minY = Integer.MAX_VALUE;
                int maxY = Integer.MIN_VALUE;

                for (SchematicManager.ActiveBox box : boxes) {
                    minY = Math.min(minY, box.minY());
                    maxY = Math.max(maxY, box.maxY());
                }

                Mutable cursor = new Mutable();
                int y = minY;

                do {
                    for (scan.wholeSchematic = true; y <= maxY; y++) {
                        if (scan.layer != Integer.MAX_VALUE && y > scan.layer + 1) {
                            scan.wholeSchematic = false;
                            break;
                        }

                        for (SchematicManager.ActiveBox box : boxes) {
                            if (y >= box.minY() && y <= box.maxY()) {
                                for (int x = box.minX(); x <= box.maxX(); x++) {
                                    for (int z = box.minZ(); z <= box.maxZ(); z++) {
                                        cursor.set(x, y, z);
                                        scan.visit(level, schematic, cursor, deferred, gaveUp, waterPending, lateNow, scaffold, craftersDone, wantCrafters);
                                    }
                                }
                            }
                        }
                    }

                    if (scan.wholeSchematic) {
                        break;
                    }

                    scan.keepApproachesOpen(level, schematic, gaveUp, deferred);
                } while (scan.layer == Integer.MAX_VALUE);

                scan.releaseStages(gaveUp);
                scan.releaseTnt(level, schematic, deferred, gaveUp, scaffold);
                scan.keepApproachesOpen(level, schematic, gaveUp, deferred);
                return scan;
            }
        }

        private void releaseStages(Predicate<BlockPos> gaveUp) {
            int lowest = Integer.MAX_VALUE;

            for (Entry<Long, Integer> entry : this.staged.entrySet()) {
                if (!gaveUp.test(BlockPos.fromLong(entry.getKey()))) {
                    lowest = Math.min(lowest, entry.getValue());
                }
            }

            for (Entry<Long, Integer> entryx : this.staged.entrySet()) {
                if (entryx.getValue() > lowest) {
                    this.waiting.add(entryx.getKey());
                }
            }
        }

        private void keepApproachesOpen(ClientWorld level, World schematic, Predicate<BlockPos> gaveUp, Predicate<BlockPos> deferred) {
            Set<Long> open = new HashSet<>();

            for (BuildScan.Cell cell : this.missing) {
                open.add(cell.pos().asLong());
            }

            Set<Long> held = new HashSet<>();

            for (BuildScan.Cell cell : this.lateCells) {
                open.add(cell.pos().asLong());
                held.add(cell.pos().asLong());
            }

            held.addAll(this.staged.keySet());
            List<BuildScan.Cell> all = new ArrayList<>(this.missing);
            all.addAll(this.lateCells);

            for (BuildScan.Cell cell : all) {
                if (!this.waiting.contains(cell.pos().asLong()) || held.contains(cell.pos().asLong())) {
                    if (StateRules.lookFor(cell.expected()) == Direction.UP) {
                        BlockPos low = lowStand(level, schematic, cell.pos(), open);
                        if (low != null) {
                            if (open.contains(low.asLong())) {
                                this.waiting.add(low.asLong());
                            }

                            if (open.contains(low.up().asLong())) {
                                this.waiting.add(low.up().asLong());
                            }
                        } else {
                            this.waiting.add(cell.pos().asLong());
                        }
                    } else if (!gaveUp.test(cell.pos())) {
                        BlockPos approach = approach(cell.expected(), cell.pos());
                        if (approach != null && open.contains(approach.asLong())) {
                            BlockPos back = approach(schematic.getBlockState(approach), approach);
                            if (!cell.pos().equals(back)) {
                                this.waiting.add(approach.asLong());
                            }
                        }
                    }
                }
            }

            this.layer = Integer.MAX_VALUE;

            for (BuildScan.Cell cellx : this.missing) {
                if (!this.waiting.contains(cellx.pos().asLong()) && !deferred.test(cellx.pos())) {
                    this.layer = Math.min(this.layer, cellx.pos().getY());
                }
            }
        }

        private static BlockPos lowStand(ClientWorld level, World schematic, BlockPos pos, Set<Long> open) {
            BlockPos best = null;
            int bestScore = -1;

            for (Direction side : Direction.Type.HORIZONTAL) {
                BlockPos feet = pos.down().offset(side);
                BlockPos floor = feet.down();
                boolean floorNow = !level.getBlockState(floor).getCollisionShape(level, floor).isEmpty();
                BlockState floorPlanned = schematic.getBlockState(floor);
                if ((floorNow || !floorPlanned.isAir() && floorPlanned.getFluidState().isEmpty())
                    && freeCell(level, schematic, feet, open)
                    && freeCell(level, schematic, feet.up(), open)
                    && StateRules.lookFor(schematic.getBlockState(feet.up())) != Direction.UP) {
                    int score = (floorNow ? 2 : 0) + (open.contains(feet.asLong()) ? 0 : 1);
                    if (score > bestScore) {
                        bestScore = score;
                        best = feet;
                    }
                }
            }

            return best;
        }

        private static boolean freeCell(ClientWorld level, World schematic, BlockPos cell, Set<Long> open) {
            BlockState now = level.getBlockState(cell);
            if (now.isReplaceable() && now.getFluidState().isEmpty()) {
                BlockState planned = schematic.getBlockState(cell);
                return planned.getBlock() instanceof FluidBlock ? false : planned.isAir() || open.contains(cell.asLong());
            } else {
                return false;
            }
        }

        private static BlockPos approach(BlockState expected, BlockPos pos) {
            Direction look = StateRules.lookFor(expected);
            if (look == null) {
                look = StateRules.flatLookFor(expected);
            }

            if (look == null && expected.getBlock() instanceof HopperBlock) {
                Direction spout = expected.get(Properties.HOPPER_FACING);
                if (spout != Direction.DOWN) {
                    look = spout;
                }
            }

            return look == null ? null : pos.offset(look.getOpposite());
        }

        public static Map<Item, Integer> remainingItems(ClientWorld level, World schematic, List<SchematicManager.ActiveBox> boxes) {
            Map<Item, Integer> out = new HashMap<>();
            Mutable cursor = new Mutable();

            for (SchematicManager.ActiveBox box : boxes) {
                for (int y = box.minY(); y <= box.maxY(); y++) {
                    for (int x = box.minX(); x <= box.maxX(); x++) {
                        for (int z = box.minZ(); z <= box.maxZ(); z++) {
                            cursor.set(x, y, z);
                            BlockState expected = schematic.getBlockState(cursor);
                            if (!expected.isAir() && level.isChunkLoaded(cursor)) {
                                BlockState actual = level.getBlockState(cursor);
                                CellFiller.Kind liquid = needsLiquid(expected, actual);
                                if (liquid != null) {
                                    out.merge(liquid.item, 1, Integer::sum);
                                }

                                if (BlockStateUtil.isPrimaryPlacementState(expected)) {
                                    Item item = BlockStateUtil.requiredItem(expected);
                                    if (item != null && BlockStateUtil.classify(expected, actual) == TargetStatus.MISSING) {
                                        out.merge(item, StateRules.itemsNeeded(actual, expected), Integer::sum);
                                    }
                                }
                            }
                        }
                    }
                }
            }

            return out;
        }

        private void releaseTnt(ClientWorld level, World schematic, Predicate<BlockPos> deferred, Predicate<BlockPos> gaveUp, Set<Long> scaffold) {
            if (!this.powerLeft && scaffold.isEmpty()) {
                for (BuildScan.Cell cell : this.tntCells) {
                    if (BuildOrder.waits(level, schematic, cell.pos(), cell.expected(), gaveUp, this.machineLast)) {
                        this.poweredTnt.add(cell.pos());
                    } else {
                        this.waiting.remove(cell.pos().asLong());
                        if (!deferred.test(cell.pos()) && (this.layer == Integer.MAX_VALUE || cell.pos().getY() < this.layer)) {
                            this.layer = cell.pos().getY();
                        }
                    }
                }
            }
        }

        private void visit(
            ClientWorld level,
            World schematic,
            Mutable cursor,
            Predicate<BlockPos> deferred,
            Predicate<BlockPos> gaveUp,
            Predicate<BlockPos> waterPending,
            boolean lateNow,
            Set<Long> scaffold,
            Set<Long> craftersDone,
            boolean wantCrafters
        ) {
            BlockState expected = schematic.getBlockState(cursor);
            if (!expected.isAir()) {
                if (!level.isChunkLoaded(cursor)) {
                    this.unloaded++;
                } else {
                    BlockState actual = level.getBlockState(cursor);
                    CellFiller.Kind liquid = needsLiquid(expected, actual);
                    if (liquid != null) {
                        BlockPos pos = cursor.toImmutable();
                        boolean capped = liquid == CellFiller.Kind.LAVA_SOURCE && capped(schematic, pos);
                        this.liquids.add(new BuildScan.Liquid(pos, liquid, capped));
                        if ((liquid != CellFiller.Kind.LAVA_SOURCE || capped) && waterPending.test(pos)) {
                            this.waterBelow.add(pos.asLong());
                        }
                    }

                    if (expected.getFluidState().isEmpty() || expected.getBlock().asItem() != Items.AIR) {
                        if (BlockStateUtil.isPrimaryPlacementState(expected)) {
                            if (BlockStateUtil.requiredItem(expected) == null) {
                                this.noItem++;
                            } else {
                                TargetStatus status = BlockStateUtil.classify(expected, actual);
                                switch (status) {
                                    case MISSING:
                                        BlockPos pos = cursor.toImmutable();
                                        boolean tnt = expected.getBlock() instanceof TntBlock;
                                        boolean intoTnt = !tnt && BuildOrder.pushedIntoTnt(schematic, pos, expected) != null;
                                        if (!this.placeTnt && (tnt || intoTnt)) {
                                            (tnt ? this.tntForPlayer : this.afterTntForPlayer).add(pos);
                                            this.waiting.add(pos.asLong());
                                            return;
                                        }

                                        int stage = BuildOrder.stage(schematic, pos, expected, this.machineLast);
                                        if (lateNow && !tnt && !intoTnt && stage > 0) {
                                            this.powerLeft = true;
                                            this.staged.put(pos.asLong(), stage);
                                        }

                                        if (lateNow && tnt) {
                                            this.missing.add(new BuildScan.Cell(pos, expected, actual));
                                            this.tntCells.add(new BuildScan.Cell(pos, expected, actual));
                                            this.waiting.add(pos.asLong());
                                            return;
                                        }

                                        if (!lateNow && stage > 0) {
                                            this.late++;
                                            this.lateCells.add(new BuildScan.Cell(pos, expected, actual));
                                            this.waiting.add(pos.asLong());
                                            return;
                                        }

                                        this.missing.add(new BuildScan.Cell(pos, expected, actual));
                                        if (this.waterBelow.contains(pos.down().asLong())
                                            || BuildOrder.waits(level, schematic, pos, expected, gaveUp, this.machineLast)) {
                                            this.waiting.add(pos.asLong());
                                            return;
                                        }

                                        if (this.layer == Integer.MAX_VALUE && !deferred.test(pos)) {
                                            this.layer = pos.getY();
                                        }
                                        break;
                                    case ADJUST:
                                        this.adjust.add(new BuildScan.Cell(cursor.toImmutable(), expected, actual));
                                        break;
                                    case CORRECT:
                                        if (expected.getBlock() instanceof LeverBlock && expected.get(Properties.POWERED) && !actual.get(Properties.POWERED)) {
                                            this.leversOff++;
                                            this.levers.add(cursor.toImmutable());
                                        }

                                        if (BuildOrder.railShapeOff(actual, expected)) {
                                            this.railsOff++;
                                        }

                                        if (wantCrafters && expected.getBlock() instanceof CrafterBlock && !craftersDone.contains(cursor.asLong())) {
                                            boolean[] disabled = disabledSlots(schematic, cursor);
                                            if (disabled != null) {
                                                BlockPos crafter = cursor.toImmutable();
                                                this.crafters.add(crafter);
                                                this.crafterSlots.put(crafter, disabled);
                                            }
                                        }
                                        break;
                                    case WRONG:
                                        if (!scaffold.contains(cursor.asLong())) {
                                            this.wrong++;
                                        }
                                }
                            }
                        }
                    }
                }
            }
        }

        public static CellFiller.Kind needsLiquid(BlockState expected, BlockState actual) {
            FluidState fluid = expected.getFluidState();
            if (!fluid.isEmpty() && fluid.isStill()) {
                FluidState there = actual.getFluidState();
                if (fluid.isIn(FluidTags.LAVA)) {
                    if (there.isStill() && there.isIn(FluidTags.LAVA)) {
                        return null;
                    } else {
                        return !actual.isAir() && (!actual.isReplaceable() || !there.isEmpty() && !there.isIn(FluidTags.LAVA)) ? null : CellFiller.Kind.LAVA_SOURCE;
                    }
                } else if (!fluid.isIn(FluidTags.WATER)) {
                    return null;
                } else if (expected.contains(Properties.WATERLOGGED)) {
                    return StateRules.placed(actual, expected) && !actual.get(Properties.WATERLOGGED) ? CellFiller.Kind.WATERLOG : null;
                } else if (there.isStill() && there.isIn(FluidTags.WATER)) {
                    return null;
                } else {
                    return !actual.isAir() && !actual.isReplaceable() ? null : CellFiller.Kind.WATER_SOURCE;
                }
            } else {
                return null;
            }
        }

        private static boolean capped(World schematic, BlockPos pos) {
            Mutable up = pos.mutableCopy();

            for (int i = 0; i < 64; i++) {
                up.move(Direction.UP);
                BlockState state = schematic.getBlockState(up);
                if (!state.getFluidState().isIn(FluidTags.LAVA)) {
                    return !state.isAir() && state.getFluidState().isEmpty();
                }
            }

            return false;
        }

        private static boolean[] disabledSlots(World schematic, BlockPos pos) {
            if (!(schematic.getBlockEntity(pos) instanceof CrafterBlockEntity crafter)) {
                return null;
            } else {
                boolean[] var6 = new boolean[9];
                boolean any = false;

                for (int i = 0; i < 9; i++) {
                    var6[i] = crafter.isSlotDisabled(i);
                    any |= var6[i];
                }

                return any ? var6 : null;
            }
        }

        public Map<Item, Integer> needs(int top) {
            Map<Item, Integer> out = new HashMap<>();

            for (BuildScan.Cell cell : this.missing) {
                if (cell.pos().getY() <= top) {
                    Item item = BlockStateUtil.requiredItem(cell.expected());
                    if (item != null) {
                        out.merge(item, StateRules.itemsNeeded(cell.actual(), cell.expected()), Integer::sum);
                    }
                }
            }

            return out;
        }
        public record Cell(BlockPos pos, BlockState expected, BlockState actual) {
        }
        public record Liquid(BlockPos pos, CellFiller.Kind kind, boolean capped) {
        }
    }

    public static final class CellFiller {
        private static final int ANSWER_TICKS = 12;
        private static final int HOLD_TICKS = 20;
        private static final int TURN_TICKS = 30;
        private static final int TRIES = 2;
        private final BlockPos cell;
        private final CellFiller.Kind kind;
        private Aim.Shot shot;
        private int phase;
        private int phaseTicks;
        private int onAim;
        private int tries;

        public CellFiller(BlockPos cell, CellFiller.Kind kind) {
            this.cell = cell;
            this.kind = kind;
        }

        public BlockPos cell() {
            return this.cell;
        }

        public CellFiller.Kind kind() {
            return this.kind;
        }

        public static boolean filled(MinecraftClient mc, BlockPos cell, CellFiller.Kind kind) {
            BlockState state = mc.world.getBlockState(cell);

            return switch (kind) {
                case SUPPORT_LEAF -> Scaffold.block(state);
                case WATER_SOURCE -> state.getFluidState().isStill() && state.getFluidState().isIn(FluidTags.WATER);
                case WATERLOG -> state.contains(Properties.WATERLOGGED) && state.get(Properties.WATERLOGGED);
                case LAVA_SOURCE -> state.getFluidState().isStill() && state.getFluidState().isIn(FluidTags.LAVA);
                case REFILL -> false;
            };
        }

        public static boolean reachable(MinecraftClient mc, BlockPos cell, CellFiller.Kind kind) {
            return aim(mc, cell, kind) != null;
        }

        public CellFiller.Result tick(MinecraftClient mc) {
            ClientPlayerEntity player = mc.player;
            if (player == null || mc.world == null || mc.interactionManager == null) {
                return CellFiller.Result.FAILED;
            } else if (filled(mc, this.cell, this.kind)) {
                return CellFiller.Result.DONE;
            } else {
                this.phaseTicks++;
                switch (this.phase) {
                    case 0:
                        if (this.kind == CellFiller.Kind.SUPPORT_LEAF ? !Scaffold.hold(mc, player) : !Hands.hold(mc, player, stack -> stack.isOf(this.kind.item))) {
                            if (this.phaseTicks > 20) {
                                return CellFiller.Result.FAILED;
                            }

                            return CellFiller.Result.RUNNING;
                        }

                        this.shot = aim(mc, this.cell, this.kind);
                        if (this.shot == null) {
                            return CellFiller.Result.FAILED;
                        }

                        this.next(1);
                        break;
                    case 1:
                        Aim.turn(mc, this.shot.yaw(), this.shot.pitch(), 22.0F);
                        if (!Aim.looking(player, this.shot.yaw(), this.shot.pitch())) {
                            this.onAim = 0;
                            if (this.phaseTicks > 30) {
                                return CellFiller.Result.FAILED;
                            }

                            return CellFiller.Result.RUNNING;
                        }

                        if (++this.onAim < 2) {
                            return CellFiller.Result.RUNNING;
                        }

                        boolean used = this.kind == CellFiller.Kind.SUPPORT_LEAF
                            ? mc.interactionManager.interactBlock(player, Hand.MAIN_HAND, this.shot.hit()).isAccepted()
                            : mc.interactionManager.interactItem(player, Hand.MAIN_HAND).isAccepted();
                        if (used) {
                            player.swingHand(Hand.MAIN_HAND);
                        }

                        this.next(2);
                        break;
                    case 2:
                        if (this.kind == CellFiller.Kind.REFILL && player.getMainHandStack().isOf(Items.WATER_BUCKET)) {
                            return CellFiller.Result.DONE;
                        }

                        if (this.phaseTicks > 12) {
                            if (++this.tries >= 2) {
                                return CellFiller.Result.FAILED;
                            }

                            this.next(0);
                        }
                        break;
                    default:
                        return CellFiller.Result.FAILED;
                }

                return CellFiller.Result.RUNNING;
            }
        }

        private void next(int value) {
            this.phase = value;
            this.phaseTicks = 0;
            this.onAim = 0;
        }

        private static Aim.Shot aim(MinecraftClient mc, BlockPos cell, CellFiller.Kind kind) {
            return switch (kind) {
                case SUPPORT_LEAF -> Aim.against(mc, cell, null);
                case WATER_SOURCE -> Aim.against(mc, cell, Fluids.WATER);
                case WATERLOG -> Aim.at(mc, cell);
                case LAVA_SOURCE -> Aim.against(mc, cell, Fluids.LAVA);
                case REFILL -> Aim.water(mc, cell);
            };
        }

        public static boolean endless(ClientWorld level, BlockPos pos) {
            if (level.getBlockState(pos).isOf(Blocks.WATER) && level.getFluidState(pos).isStill()) {
                int sources = 0;

                for (Direction direction : Direction.Type.HORIZONTAL) {
                    FluidState next = level.getFluidState(pos.offset(direction));
                    if (next.isStill() && next.isIn(FluidTags.WATER)) {
                        sources++;
                    }
                }

                if (sources < 2) {
                    return false;
                } else {
                    BlockState below = level.getBlockState(pos.down());
                    return below.isSolid() || below.getFluidState().isStill() && below.getFluidState().isIn(FluidTags.WATER);
                }
            } else {
                return false;
            }
        }
        public static enum Kind {
            SUPPORT_LEAF(Items.OAK_LEAVES),
            WATER_SOURCE(Items.WATER_BUCKET),
            WATERLOG(Items.WATER_BUCKET),
            LAVA_SOURCE(Items.LAVA_BUCKET),
            REFILL(Items.BUCKET);

            public final Item item;

            private Kind(Item item) {
                this.item = item;
            }
        }
        public static enum Result {
            RUNNING,
            DONE,
            FAILED;
        }
    }

    public static final class Climber {
        public static final int HEIGHT = 2;
        private static final int STEP_LIMIT = 40;
        private static final int TRIES = 3;
        private static final int DIG_DEPTH = 2;
        private static final double CENTERED = 0.12;
        private final Set<Long> scaffold;
        private final int x;
        private final int z;
        private final int baseY;
        private final int height;
        private int placed;
        private int phase;
        private int phaseTicks;
        private int tries;
        private final List<BlockPos> toBreak = new ArrayList<>();
        private Breaker breaker;

        public Climber(BlockPos column, Set<Long> scaffold) {
            this(column, scaffold, 2);
        }

        public Climber(BlockPos column, Set<Long> scaffold, int height) {
            this.x = column.getX();
            this.z = column.getZ();
            this.baseY = column.getY();
            this.scaffold = scaffold;
            this.height = height;
        }

        public static BlockPos column(MinecraftClient mc) {
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.world != null && player.isOnGround()) {
                int feetY = (int)Math.floor(player.getY() + 0.01);
                if (Math.abs(player.getY() - feetY) > 0.01) {
                    return null;
                } else {
                    BlockPos center = BlockPos.ofFloored(player.getX(), feetY, player.getZ());
                    if (groundUnder(mc, center)) {
                        return center;
                    } else {
                        double r = player.getWidth() / 2.0 - 0.01;

                        for (double[] corner : new double[][]{{-r, -r}, {r, -r}, {-r, r}, {r, r}}) {
                            BlockPos column = BlockPos.ofFloored(player.getX() + corner[0], feetY, player.getZ() + corner[1]);
                            if (groundUnder(mc, column)) {
                                return column;
                            }
                        }

                        return null;
                    }
                }
            } else {
                return null;
            }
        }

        public static boolean hasRoom(MinecraftClient mc, BlockPos column) {
            for (int dy = 0; dy <= 4; dy++) {
                BlockPos cell = column.up(dy);
                if (!mc.world.getBlockState(cell).getCollisionShape(mc.world, cell).isEmpty()) {
                    return false;
                }
            }

            return true;
        }

        private static boolean groundUnder(MinecraftClient mc, BlockPos column) {
            BlockPos below = column.down();
            VoxelShape shape = mc.world.getBlockState(below).getCollisionShape(mc.world, below);
            return !shape.isEmpty() && shape.getMax(Axis.Y) >= 0.99;
        }

        public BlockPos column() {
            return new BlockPos(this.x, this.baseY, this.z);
        }

        public static int leavesCount(ClientPlayerEntity player) {
            return Scaffold.count(player);
        }

        public Climber.Result tick(MinecraftClient mc) {
            ClientPlayerEntity player = mc.player;
            if (player == null || mc.world == null || mc.interactionManager == null) {
                return Climber.Result.FAILED;
            } else if (this.breaker != null || this.placed >= this.height) {
                return this.breakBelow(mc);
            } else if (!Scaffold.has(player)) {
                return Climber.Result.FAILED;
            } else if (!Scaffold.hold(mc, player)) {
                return Climber.Result.RUNNING;
            } else {
                this.phaseTicks++;
                BlockPos leaf = new BlockPos(this.x, this.baseY + this.placed, this.z);
                switch (this.phase) {
                    case 0:
                        double dx = this.x + 0.5 - player.getX();
                        double dz = this.z + 0.5 - player.getZ();
                        boolean centered = Math.abs(dx) < 0.12 && Math.abs(dz) < 0.12;
                        if (centered) {
                            mc.options.forwardKey.setPressed(false);
                            Aim.turn(mc, player.getYaw(), 90.0F, 22.0F);
                            Vec3d motion = player.getVelocity();
                            if (this.phaseTicks >= 2 && player.getPitch() > 88.0F && motion.x * motion.x + motion.z * motion.z < 4.0E-4) {
                                this.next(1);
                            }
                        } else {
                            float off = Aim.turn(mc, (float)Math.toDegrees(Math.atan2(-dx, dz)), player.getPitch(), 22.0F);
                            mc.options.forwardKey.setPressed(off < 30.0F);
                            if (this.phaseTicks > 40) {
                                mc.options.forwardKey.setPressed(false);
                                return Climber.Result.FAILED;
                            }
                        }
                        break;
                    case 1:
                        Aim.look(mc, player.getYaw(), 90.0F);
                        if (player.isOnGround()) {
                            mc.options.sneakKey.setPressed(Aim.clickable(mc, leaf.down()));
                            mc.options.jumpKey.setPressed(true);
                            this.next(2);
                        } else if (this.phaseTicks > 40) {
                            return Climber.Result.FAILED;
                        }
                        break;
                    case 2:
                        Aim.look(mc, player.getYaw(), 90.0F);
                        if (!player.isOnGround()) {
                            mc.options.jumpKey.setPressed(false);
                        }

                        if (player.getY() >= leaf.getY() + 1.02) {
                            mc.options.jumpKey.setPressed(false);
                            BlockHitResult hit = new BlockHitResult(new Vec3d(this.x + 0.5, leaf.getY(), this.z + 0.5), Direction.UP, leaf.down(), false);
                            if (mc.interactionManager.interactBlock(player, Hand.MAIN_HAND, hit).isAccepted()) {
                                player.swingHand(Hand.MAIN_HAND);
                                this.scaffold.add(leaf.asLong());
                            }

                            mc.options.sneakKey.setPressed(false);
                            this.next(3);
                        } else if (player.isOnGround() && this.phaseTicks > 4 || this.phaseTicks > 40) {
                            mc.options.jumpKey.setPressed(false);
                            if (++this.tries > 3) {
                                return Climber.Result.FAILED;
                            }

                            this.next(0);
                        }
                        break;
                    case 3:
                        Aim.look(mc, player.getYaw(), 90.0F);
                        boolean there = Scaffold.block(mc.world.getBlockState(leaf));
                        boolean over = Math.abs(this.x + 0.5 - player.getX()) < 0.5 && Math.abs(this.z + 0.5 - player.getZ()) < 0.5;
                        if (there && over && player.isOnGround() && player.getY() >= leaf.getY() + 0.99) {
                            this.placed++;
                            EasyPlace.trace("climber base " + this.baseY + " placed " + this.placed + " at y " + player.getY());
                            this.tries = 0;
                            if (this.placed >= this.height) {
                                for (int y = this.baseY + this.height - 2; y >= this.baseY - 2; y--) {
                                    BlockPos below = new BlockPos(this.x, y, this.z);
                                    if (this.scaffold.contains(below.asLong()) && Scaffold.block(mc.world.getBlockState(below))) {
                                        this.toBreak.add(below);
                                    } else if (!mc.world.getBlockState(below).isAir()) {
                                        break;
                                    }
                                }

                                return this.breakBelow(mc);
                            }

                            this.next(0);
                        } else if (this.phaseTicks > 40 || player.isOnGround() && !over && this.phaseTicks > 4) {
                            EasyPlace.trace(
                                "climber retry base " + this.baseY + " placed " + this.placed + " there " + there + " over " + over + " y " + player.getY()
                            );
                            if (!there) {
                                this.scaffold.remove(leaf.asLong());
                            }

                            if (!over) {
                                return Climber.Result.FAILED;
                            }

                            if (++this.tries > 3) {
                                return Climber.Result.FAILED;
                            }

                            this.next(1);
                        }
                        break;
                    default:
                        return Climber.Result.FAILED;
                }

                return Climber.Result.RUNNING;
            }
        }

        public void release(MinecraftClient mc) {
            mc.options.sneakKey.setPressed(false);
            mc.options.jumpKey.setPressed(false);
            mc.options.forwardKey.setPressed(false);
        }

        private Climber.Result breakBelow(MinecraftClient mc) {
            if (this.breaker == null) {
                if (this.toBreak.isEmpty()) {
                    return Climber.Result.DONE;
                }

                this.breaker = new Breaker(this.toBreak.removeFirst(), true);
            }

            Breaker.Result result = this.breaker.tick(mc);
            if (result == Breaker.Result.RUNNING) {
                return Climber.Result.RUNNING;
            } else {
                if (result == Breaker.Result.DONE) {
                    this.scaffold.remove(this.breaker.pos().asLong());
                }

                this.breaker = null;
                return this.toBreak.isEmpty() ? Climber.Result.DONE : Climber.Result.RUNNING;
            }
        }

        private void next(int value) {
            this.phase = value;
            this.phaseTicks = 0;
        }
        public static enum Result {
            RUNNING,
            DONE,
            FAILED;
        }
    }

    public static final class Hop {
        private static final int TIME_LIMIT = 60;
        private static final double CENTERED = 0.15;
        private static final double STEP = 0.55;
        private static final double LINED_UP = 0.25;
        private static final double LEAP_AT = 0.3;
        private static final double LANDED = 0.55;
        private static final int SAFE_DROP = 3;
        private static final float TURN = 22.0F;
        private static final float WALK_OFF = 30.0F;
        private static final double JUMP_AT = 0.15;
        private final BlockPos spot;
        private final boolean through;
        private final boolean leap;
        private boolean sprint;
        private boolean careful;
        private boolean slow;
        private BlockPos from;
        private double floor = Double.NaN;
        private boolean centered;
        private int ticks;

        public Hop(BlockPos spot) {
            this(spot, false, false);
        }

        public Hop(BlockPos spot, boolean through) {
            this(spot, through, false);
        }

        public Hop(BlockPos spot, boolean through, boolean leap) {
            this.spot = spot;
            this.through = through;
            this.leap = leap;
        }

        public BlockPos spot() {
            return this.spot;
        }

        public Hop sprinting() {
            this.sprint = true;
            return this;
        }

        public Hop careful() {
            this.careful = true;
            this.sprint = false;
            return this;
        }

        public Hop slow() {
            this.slow = true;
            this.sprint = false;
            return this;
        }

        public static BlockPos spot(ClientWorld level, ClientPlayerEntity player, Predicate<BlockPos> avoid) {
            if (!player.isOnGround()) {
                return null;
            } else {
                BlockPos feet = player.getBlockPos();
                double from = Walker.floorOr(level, feet);
                BlockPos best = null;
                double bestRise = 0.45;

                for (BlockPos up : Walker.steps(level, feet)) {
                    double rise = Walker.floor(level, up) - from;
                    if (rise > bestRise && !avoid.test(up)) {
                        bestRise = rise;
                        best = up;
                    }
                }

                return best;
            }
        }

        public Hop.Result tick(MinecraftClient mc) {
            ClientPlayerEntity player = mc.player;
            if (player == null) {
                return Hop.Result.FAILED;
            } else {
                if (this.from == null) {
                    this.from = player.getBlockPos();
                }

                if (Double.isNaN(this.floor) && mc.world != null) {
                    this.floor = Walker.floorOr(mc.world, this.spot);
                }

                Vec3d pos = player.getEntityPos();
                mc.options.sneakKey.setPressed(this.careful);
                double dx = this.spot.getX() + 0.5 - pos.x;
                double dz = this.spot.getZ() + 0.5 - pos.z;
                double near = this.through ? 0.35 : 0.12;
                boolean over = Math.abs(dx) < near && Math.abs(dz) < near;
                boolean settled = this.through || player.getVelocity().horizontalLengthSquared() < 0.0025;
                boolean landed = pos.y < this.floor + 0.55;
                if (over && settled && landed && player.isOnGround() && pos.y >= this.floor - 0.05) {
                    if (!this.through) {
                        this.release(mc);
                    }

                    return Hop.Result.DONE;
                } else if (++this.ticks > 60) {
                    this.release(mc);
                    return Hop.Result.FAILED;
                } else if (mc.world != null && player.isOnGround() && this.intoHole(mc.world, player, pos)) {
                    mc.options.forwardKey.setPressed(false);
                    mc.options.sprintKey.setPressed(false);
                    mc.options.jumpKey.setPressed(false);
                    mc.options.sneakKey.setPressed(true);
                    return Hop.Result.RUNNING;
                } else {
                    if (!this.centered) {
                        double cx = this.from.getX() + 0.5 - pos.x;
                        double cz = this.from.getZ() + 0.5 - pos.z;
                        double aside = this.spot.getX() != this.from.getX() ? Math.abs(cz) : Math.abs(cx);
                        boolean level = this.floor - pos.y <= 0.55 && aside < 0.25;
                        if (!level && (!(Math.abs(cx) < 0.15) || !(Math.abs(cz) < 0.15)) && (player.isOnGround() || this.ticks <= 10)) {
                            float off = Aim.turn(mc, (float)Math.toDegrees(Math.atan2(-cx, cz)), player.getPitch(), 22.0F);
                            mc.options.forwardKey.setPressed(off < 30.0F);
                            mc.options.jumpKey.setPressed(false);
                            return Hop.Result.RUNNING;
                        }

                        this.centered = true;
                    }

                    float off = Aim.turn(mc, (float)Math.toDegrees(Math.atan2(-dx, dz)), player.getPitch(), 22.0F);
                    boolean moving = player.getVelocity().horizontalLengthSquared() > 4.0E-4;
                    mc.options.sprintKey.setPressed(this.sprint && !over && off < 10.0F);
                    boolean push = (!over || !landed) && (this.through || Math.hypot(dx, dz) > 0.3 || !moving || !landed);
                    if (this.slow) {
                        boolean down = player.isOnGround() && pos.y < this.floor + 0.05 && Math.hypot(dx, dz) < 0.45;
                        push = push && player.getVelocity().horizontalLength() < (down ? 0.03 : 0.08);
                    }

                    mc.options.forwardKey.setPressed(push && off < 30.0F);
                    double ahead = (pos.x - (this.from.getX() + 0.5)) * Integer.signum(this.spot.getX() - this.from.getX())
                        + (pos.z - (this.from.getZ() + 0.5)) * Integer.signum(this.spot.getZ() - this.from.getZ());
                    boolean atStep = player.horizontalCollision || ahead > 0.15 || this.spot.getX() == this.from.getX() && this.spot.getZ() == this.from.getZ();
                    mc.options
                        .jumpKey
                        .setPressed(player.isOnGround() && this.floor - pos.y > 0.55 && atStep || this.leap && player.isOnGround() && ahead > 0.3 && ahead < 1.0);
                    return Hop.Result.RUNNING;
                }
            }
        }

        private boolean intoHole(ClientWorld level, ClientPlayerEntity player, Vec3d pos) {
            Vec3d motion = player.getVelocity();
            double speed = motion.horizontalLength();
            if (speed < 0.02) {
                return false;
            } else {
                double ahead = speed * 1.3 + 0.35;
                BlockPos cell = BlockPos.ofFloored(pos.x + motion.x / speed * ahead, pos.y + 0.01, pos.z + motion.z / speed * ahead);
                BlockPos feet = player.getBlockPos();
                return (cell.getX() != this.spot.getX() || cell.getZ() != this.spot.getZ()) && (cell.getX() != feet.getX() || cell.getZ() != feet.getZ())
                    ? Walker.dropAt(level, cell) > 3
                    : false;
            }
        }

        public void release(MinecraftClient mc) {
            mc.options.forwardKey.setPressed(false);
            mc.options.jumpKey.setPressed(false);
            mc.options.sprintKey.setPressed(false);
            if (this.careful) {
                mc.options.sneakKey.setPressed(false);
            }
        }
        public static enum Result {
            RUNNING,
            DONE,
            FAILED;
        }
    }

    public static final class Relogger {
        private static final int WAIT_TICKS = 60;
        private static final int TRIES = 5;
        private ServerInfo server;
        private boolean out;
        private int wait;
        private int tries;

        public boolean active() {
            return this.server != null;
        }

        public boolean start(MinecraftClient mc) {
            ServerInfo data = mc.isInSingleplayer() ? null : mc.getCurrentServerEntry();
            if (data != null && !data.isRealm() && mc.world != null) {
                this.server = data;
                this.out = false;
                this.wait = 60;
                this.tries = 0;
                mc.send(() -> {
                    if (this.server == data && mc.world != null) {
                        mc.disconnect(ClientWorld.QUITTING_MULTIPLAYER_TEXT);
                        this.out = true;
                    }
                });
                return true;
            } else {
                return false;
            }
        }

        public void tick(MinecraftClient mc) {
            if (this.server != null && this.out) {
                if (mc.world != null) {
                    this.server = null;
                } else if (!(mc.currentScreen instanceof ConnectScreen) && --this.wait <= 0) {
                    if (++this.tries > 5) {
                        this.server = null;
                    } else {
                        ServerInfo data = this.server;
                        Screen parent = (Screen)(mc.currentScreen instanceof MultiplayerScreen ? mc.currentScreen : new MultiplayerScreen(new TitleScreen()));
                        this.wait = 180;
                        mc.send(() -> {
                            if (mc.world == null) {
                                ConnectScreen.connect(parent, mc, ServerAddress.parse(data.address), data, false, null);
                            }
                        });
                    }
                }
            }
        }
    }

    public static final class Scaffold {
        private Scaffold() {
        }

        public static boolean item(ItemStack stack) {
            return glass(stack) || stack.isIn(ItemTags.LEAVES);
        }

        public static boolean glass(ItemStack stack) {
            return stack.getItem() instanceof BlockItem item && item.getBlock() instanceof TransparentBlock;
        }

        public static boolean block(BlockState state) {
            return state.isIn(BlockTags.LEAVES) || state.getBlock() instanceof TransparentBlock;
        }

        public static int count(ClientPlayerEntity player) {
            int count = 0;
            PlayerInventory inventory = player.getInventory();

            for (int i = 0; i < 36; i++) {
                if (item(inventory.getStack(i))) {
                    count += inventory.getStack(i).getCount();
                }
            }

            if (item(player.getOffHandStack())) {
                count += player.getOffHandStack().getCount();
            }

            return count;
        }

        public static boolean has(ClientPlayerEntity player) {
            return Hands.has(player, Scaffold::item);
        }

        public static boolean hold(MinecraftClient mc, ClientPlayerEntity player) {
            if (Hands.has(player, stack -> stack.isOf(Items.GLASS))) {
                return Hands.hold(mc, player, stack -> stack.isOf(Items.GLASS));
            } else {
                return Hands.has(player, stack -> stack.isIn(ItemTags.LEAVES))
                    ? Hands.hold(mc, player, stack -> stack.isIn(ItemTags.LEAVES))
                    : Hands.hold(mc, player, Scaffold::glass);
            }
        }
    }

    public static final class ScaffoldStore {
        private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "EasyPlace scaffold list");
            thread.setDaemon(true);
            return thread;
        });
        private final Object lock = new Object();
        private int savedHash;
        private String savedWorld;

        private static Path file() {
            return MinecraftClient.getInstance().runDirectory.toPath().resolve("config").resolve("easyplace-builder-scaffold.json");
        }

        public static String worldKey(MinecraftClient mc) {
            if (mc.world == null) {
                return null;
            } else {
                String place;
                if (mc.getServer() != null) {
                    place = "local:" + mc.getServer().getSaveProperties().getLevelName();
                } else if (mc.getCurrentServerEntry() != null) {
                    place = mc.getCurrentServerEntry().address.toLowerCase(Locale.ROOT);
                } else {
                    place = "unknown";
                }

                return place + " " + mc.world.getRegistryKey();
            }
        }

        public Set<Long> load(String world) {
            Set<Long> out = new HashSet<>();
            synchronized (this.lock) {
                JsonObject root = read();
                JsonElement var6 = root.get(world);
                if (var6 instanceof JsonArray) {
                    for (JsonElement element : (JsonArray)var6) {
                        out.add(element.getAsLong());
                    }
                }
            }

            this.savedWorld = world;
            this.savedHash = out.hashCode();
            return out;
        }

        public void save(String world, Set<Long> scaffold) {
            if (world != null) {
                int hash = scaffold.hashCode();
                if (!world.equals(this.savedWorld) || hash != this.savedHash) {
                    this.savedWorld = world;
                    this.savedHash = hash;
                    long[] copy = scaffold.stream().mapToLong(Long::longValue).toArray();
                    WRITER.execute(() -> this.write(world, copy));
                }
            }
        }

        private void write(String world, long[] positions) {
            synchronized (this.lock) {
                JsonObject root = read();
                if (positions.length == 0) {
                    root.remove(world);
                } else {
                    JsonArray list = new JsonArray();

                    for (long position : positions) {
                        list.add(position);
                    }

                    root.add(world, list);
                }

                try {
                    Path file = file();
                    Files.createDirectories(file.getParent());
                    Path temp = file.resolveSibling(file.getFileName() + ".tmp");
                    Files.writeString(temp, new GsonBuilder().setPrettyPrinting().create().toJson(root), StandardCharsets.UTF_8);
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException var12) {
                    EasyPlace.LOG.warn("Could not save the builder's scaffold list", var12);
                }
            }
        }

        private static JsonObject read() {
            Path file = file();
            if (!Files.isRegularFile(file)) {
                return new JsonObject();
            } else {
                try {
                    JsonElement parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
                    return parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
                } catch (RuntimeException | IOException var2) {
                    EasyPlace.LOG.warn("Could not read the builder's scaffold list", var2);
                    return new JsonObject();
                }
            }
        }
    }

    public static final class Shuffle {
        private static final double CLOSE = 0.3;
        private static final double SLOW = 0.0025;
        private static final double KEY = 0.12;
        private static final double SLIDE = 1.2;
        private static final int TIME_LIMIT = 60;
        private static final double QUICK_SLOW = 0.0144;
        private final Vec3d spot;
        private final Vec3d look;
        private final double slow;
        private int ticks;

        public Shuffle(Vec3d spot, Vec3d look, boolean quick) {
            this.spot = spot;
            this.look = look;
            this.slow = quick ? 0.0144 : 0.0025;
        }

        public boolean quick() {
            return this.slow == 0.0144;
        }

        public Vec3d spot() {
            return this.spot;
        }

        public Shuffle.Result tick(MinecraftClient mc) {
            ClientPlayerEntity player = mc.player;
            if (player == null) {
                return Shuffle.Result.FAILED;
            } else {
                float[] rot = PlacementUtil.calcRotation(player.getEyePos(), this.look);
                Aim.turn(mc, rot[0], rot[1], 22.0F);
                double dx = this.spot.x - player.getX();
                double dz = this.spot.z - player.getZ();
                Vec3d motion = player.getVelocity();
                double left = Math.hypot(dx, dz);
                if (left < 0.3 && motion.horizontalLengthSquared() < this.slow) {
                    this.release(mc);
                    return Shuffle.Result.DONE;
                } else if (++this.ticks > 60) {
                    this.release(mc);
                    return left < 0.45 ? Shuffle.Result.DONE : Shuffle.Result.FAILED;
                } else {
                    double yaw = Math.toRadians(player.getYaw());
                    double sin = Math.sin(yaw);
                    double cos = Math.cos(yaw);
                    double ahead = -sin * dx + cos * dz - 1.2 * (-sin * motion.x + cos * motion.z);
                    double toLeft = cos * dx + sin * dz - 1.2 * (cos * motion.x + sin * motion.z);
                    mc.options.forwardKey.setPressed(ahead > 0.12);
                    mc.options.backKey.setPressed(ahead < -0.12);
                    mc.options.leftKey.setPressed(toLeft > 0.12);
                    mc.options.rightKey.setPressed(toLeft < -0.12);
                    return Shuffle.Result.RUNNING;
                }
            }
        }

        public void release(MinecraftClient mc) {
            mc.options.forwardKey.setPressed(false);
            mc.options.backKey.setPressed(false);
            mc.options.leftKey.setPressed(false);
            mc.options.rightKey.setPressed(false);
        }
        public static enum Result {
            RUNNING,
            DONE,
            FAILED;
        }
    }

    public static final class StandPlanner {
        private static final double PILLAR_COST = 8.0;
        private static final double BRIDGE_COST = 5.0;
        private static final double BUILD_BRIDGE_COST = 2.0;
        private static final double PROP_PENALTY = 8.0;
        private static final double LEAP_COST = 2.5;
        private static final double WADE_COST = 2.5;
        private static final double ICE_COST = 2.0;
        private static final int MAX_GAP = 1;
        private static final double FALL_COST = 40.0;
        private static final double DROP_COST = 2.0;
        private static final int BRIDGE_LIMIT = 10;
        private static final double EYE = 1.62;
        private static final double CROUCH_EYE = 1.27;
        private static final int MAX_SPOTS = 12000;
        private static final double SLACK = 10.0;
        private static final double GAIN = 2.0;
        private static final int MAX_CANDIDATES = 16;
        private static final int COUNT_CAP = 24;
        private static final int RANGE = 40;
        private static final int AROUND = 8;
        private static final double[][] FACE_POINTS = new double[][]{{0.5, 0.5}, {0.2, 0.5}, {0.8, 0.5}, {0.5, 0.2}, {0.5, 0.8}};
        private static final double[][] EDGE_POINTS = new double[][]{{0.5, 0.5}, {0.03, 0.5}, {0.97, 0.5}, {0.5, 0.03}, {0.5, 0.97}};
        private static final int MAX_LEAVES = 10;
        private static final long[] NO_LEAVES = new long[0];
        private final ClientWorld level;
        private final ClientPlayerEntity player;
        private final List<StandPlanner.Target> targets;
        private final Predicate<BlockPos> avoid;
        private final double reach;
        private final StandPlanner.Pillar canPillar;
        private final Predicate<BlockPos> canBridge;
        private final StandPlanner.Exact exact;
        private final StandPlanner.Support support;
        private double maxFall;
        private final int maxFeetY;
        private final Box around;
        private final Box targetBox;
        private final BlockPos start;
        private final PriorityQueue<StandPlanner.Node> open = new PriorityQueue<>(Comparator.comparingDouble(StandPlanner.Node::rank));
        private final Map<Long, Double> best = new HashMap<>();
        private final Map<Long, Long> parent = new HashMap<>();
        private final Map<Long, StandPlanner.Move> moves = new HashMap<>();
        private final Map<Long, Integer> bridges = new HashMap<>();
        private final Map<Long, long[]> leaves = new HashMap<>();
        private final Map<Long, StandPlanner.Target> bridgeTargets = new HashMap<>();
        private int visited;
        private List<StandPlanner.Step> route;
        private StandPlanner.Target found;
        private BlockPos bestSpot;
        private double bestValue = -Double.MAX_VALUE;
        private double firstCost = -1.0;
        private int candidates;
        private boolean propped;
        private BlockPos closest;
        private double closestDistance = Double.MAX_VALUE;
        private final double startDistance;

        public StandPlanner(
            ClientWorld level,
            ClientPlayerEntity player,
            List<StandPlanner.Target> targets,
            Predicate<BlockPos> avoid,
            StandPlanner.Pillar canPillar,
            Predicate<BlockPos> canBridge,
            StandPlanner.Exact exact,
            StandPlanner.Support support
        ) {
            this.level = level;
            this.player = player;
            this.targets = targets;
            this.avoid = avoid;
            this.canPillar = canPillar;
            this.canBridge = canBridge;
            this.exact = exact;
            this.support = support;
            this.reach = player.getBlockInteractionRange() - 0.25;
            this.start = player.getBlockPos();

            for (StandPlanner.Target target : targets) {
                BlockState expected = target.expected();
                if (target.use() == StandPlanner.Use.PLACE
                    && StateRules.lookFor(expected) == null
                    && StateRules.flatLookFor(expected) == null
                    && !(expected.getBlock() instanceof FallingBlock)
                    && expected.isFullCube(level, target.pos())) {
                    this.bridgeTargets.put(target.pos().asLong(), target);
                }
            }

            Box box = null;

            for (StandPlanner.Target targetx : targets) {
                box = box == null ? new Box(targetx.pos()) : box.union(new Box(targetx.pos()));
            }

            this.maxFeetY = box == null ? this.start.getY() : (int)box.maxY + 1;
            this.around = box == null ? new Box(this.start) : box.union(new Box(this.start)).expand(8.0);
            this.targetBox = box == null ? new Box(this.start) : box.expand(8.0);
            this.startDistance = this.workDistance(this.start);
            this.open.add(new StandPlanner.Node(this.start.asLong(), 0.0, 0.0));
            this.best.put(this.start.asLong(), 0.0);
            this.parent.put(this.start.asLong(), Long.MIN_VALUE);
            this.leaves.put(this.start.asLong(), NO_LEAVES);
        }

        public int visited() {
            return this.visited;
        }

        public int lowestTargetY() {
            return (int)Math.round(this.targetBox.minY) + 8;
        }

        public String extent() {
            int minX = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            int minY = Integer.MAX_VALUE;
            int maxY = Integer.MIN_VALUE;
            int minZ = Integer.MAX_VALUE;
            int maxZ = Integer.MIN_VALUE;
            int pillars = 0;
            int bridgesSeen = 0;

            for (Entry<Long, StandPlanner.Move> entry : this.moves.entrySet()) {
                BlockPos pos = BlockPos.fromLong(entry.getKey());
                minX = Math.min(minX, pos.getX());
                maxX = Math.max(maxX, pos.getX());
                minY = Math.min(minY, pos.getY());
                maxY = Math.max(maxY, pos.getY());
                minZ = Math.min(minZ, pos.getZ());
                maxZ = Math.max(maxZ, pos.getZ());
                if (entry.getValue() == StandPlanner.Move.PILLAR) {
                    pillars++;
                }

                if (entry.getValue() == StandPlanner.Move.BRIDGE) {
                    bridgesSeen++;
                }
            }

            return "x "
                + minX
                + ".."
                + maxX
                + " y "
                + minY
                + ".."
                + maxY
                + " z "
                + minZ
                + ".."
                + maxZ
                + " pillars "
                + pillars
                + " bridges "
                + bridgesSeen
                + " targetBox "
                + this.targetBox
                + " maxFeetY "
                + this.maxFeetY
                + " | "
                + this.whyStuck();
        }

        public String whyStuck() {
            boolean near = this.around.contains(this.start.toCenterPos());
            StringBuilder out = new StringBuilder(
                "near=" + near + " around=" + this.around + " maxFeetY=" + this.maxFeetY + " avoidUp=" + this.avoid.test(this.start.up(2))
            );
            if (this.canPillar != null) {
                out.append(" pillar=").append(this.canPillar.possible(this.start, false));
            }

            out.append(" floor=").append(Walker.floor(this.level, this.start));
            if (this.canBridge != null) {
                for (Direction way : Direction.Type.HORIZONTAL) {
                    BlockPos next = this.start.offset(way);
                    out.append(' ')
                        .append(way)
                        .append(":side=")
                        .append(Block.isFaceFullSquare(this.level.getBlockState(this.start.down()).getOutlineShape(this.level, this.start.down()), way))
                        .append(",gap=")
                        .append(Double.isNaN(Walker.floor(this.level, next)))
                        .append(",room=")
                        .append(Walker.roomAt(this.level, next))
                        .append(",fits=")
                        .append(this.canBridge.test(next.down()))
                        .append(",avoid=")
                        .append(this.avoid.test(next));
                }
            }

            return out.toString();
        }

        public StandPlanner falls(double blocks) {
            this.maxFall = blocks;
            return this;
        }

        public List<StandPlanner.Step> route() {
            return this.route;
        }

        public StandPlanner.Target target() {
            return this.found;
        }

        public StandPlanner.Status step(long deadline) {
            while (!this.open.isEmpty()) {
                if (System.nanoTime() > deadline) {
                    return StandPlanner.Status.RUNNING;
                }

                StandPlanner.Node node = this.open.poll();
                if (!(node.cost() > this.best.getOrDefault(node.pos(), Double.MAX_VALUE))) {
                    if (this.firstCost >= 0.0 && (node.cost() > this.firstCost + 10.0 || this.candidates >= 16)) {
                        return this.finish();
                    }

                    if (++this.visited > 12000) {
                        return this.finish();
                    }

                    BlockPos spot = BlockPos.fromLong(node.pos());
                    if (!spot.equals(this.start)) {
                        double distance = this.workDistance(spot);
                        if (distance < this.closestDistance) {
                            this.closestDistance = distance;
                            this.closest = spot;
                        }

                        long[] planned = this.leaves.getOrDefault(node.pos(), NO_LEAVES);
                        StandPlanner.Target target = this.moves.get(node.pos()) == StandPlanner.Move.BRIDGE ? this.bridgeTargets.get(spot.down().asLong()) : null;
                        this.propped = false;
                        if (target == null) {
                            target = this.workFrom(spot, planned);
                        }

                        boolean needsProp = this.propped;
                        if (target != null) {
                            double value = this.countFrom(spot, planned) * 2.0
                                - node.cost()
                                - (needsProp && this.bridgeTargets.containsKey(target.pos().asLong()) ? 8.0 : 0.0);
                            if (this.firstCost < 0.0) {
                                this.firstCost = node.cost();
                            }

                            this.candidates++;
                            if (value > this.bestValue) {
                                this.bestValue = value;
                                this.bestSpot = spot;
                                this.found = target;
                            }
                        }
                    }

                    for (BlockPos next : Walker.steps(this.level, spot)) {
                        int rise = next.getY() - spot.getY();
                        double wade = (this.level.getFluidState(next).isEmpty() ? 0.0 : 2.5) + (Walker.icy(this.level, next) ? 2.0 : 0.0);
                        this.relax(spot, next, node.cost() + 1.0 + (rise > 0 ? 0.6 : -rise * 2.0) + wade, StandPlanner.Move.WALK);
                    }

                    if (this.maxFall > 0.0) {
                        for (Direction way : Direction.Type.HORIZONTAL) {
                            BlockPos landing = Walker.fall(this.level, spot, way, this.maxFall);
                            if (landing != null) {
                                this.relax(spot, landing, node.cost() + 40.0 + (spot.getY() - landing.getY()) * 2.0, StandPlanner.Move.WALK);
                            }
                        }
                    }

                    double fromY = Walker.floorOr(this.level, spot);

                    for (Direction wayx : Direction.Type.HORIZONTAL) {
                        for (int gap = 1; gap <= 1; gap++) {
                            if (Walker.leap(this.level, spot, fromY, wayx, gap)) {
                                this.relax(spot, spot.offset(wayx, gap + 1), node.cost() + 2.5 + gap, StandPlanner.Move.LEAP);
                            }
                        }
                    }

                    boolean near = this.around.contains(spot.toCenterPos()) || spot.getManhattanDistance(this.start) <= 4;
                    boolean under = near
                        || spot.getY() < this.targetBox.minY
                            && spot.getX() + 0.5 >= this.targetBox.minX
                            && spot.getX() + 0.5 <= this.targetBox.maxX
                            && spot.getZ() + 0.5 >= this.targetBox.minZ
                            && spot.getZ() + 0.5 <= this.targetBox.maxZ;
                    boolean onLeaf = this.moves.get(node.pos()) == StandPlanner.Move.PILLAR || this.moves.get(node.pos()) == StandPlanner.Move.BRIDGE;
                    if (under && this.canPillar != null && spot.getY() + 1 <= this.maxFeetY && this.canPillar.possible(spot, onLeaf)) {
                        if (spot.getY() + 2 <= this.maxFeetY) {
                            this.relax(spot, spot.up(2), node.cost() + 8.0, StandPlanner.Move.PILLAR);
                        }

                        if (spot.getY() + 1 >= this.lowestTargetY()) {
                            this.relax(spot, spot.up(1), node.cost() + 4.8, StandPlanner.Move.PILLAR);
                        }
                    }

                    if (near && spot.getY() >= this.targetBox.minY && this.canBridge != null && this.bridges.getOrDefault(node.pos(), 0) < 10) {
                        this.bridgeFrom(spot, node.cost());
                    }
                }
            }

            return this.finish();
        }

        private StandPlanner.Status finish() {
            if (this.bestSpot == null) {
                if (this.closest != null && !(this.closestDistance > this.startDistance - 2.0)) {
                    this.route = this.path(this.closest);
                    return StandPlanner.Status.APPROACH;
                } else {
                    return StandPlanner.Status.NONE;
                }
            } else {
                this.route = this.path(this.bestSpot);
                return StandPlanner.Status.FOUND;
            }
        }

        private int countFrom(BlockPos feet, long[] planned) {
            double y = Walker.floorOr(this.level, feet);
            Vec3d eye = new Vec3d(feet.getX() + 0.5, y + 1.62, feet.getZ() + 0.5);
            Box body = new Box(feet.getX() + 0.2, y, feet.getZ() + 0.2, feet.getX() + 0.8, y + 1.8, feet.getZ() + 0.8);
            int count = 0;

            for (StandPlanner.Target target : this.targets) {
                BlockPos pos = target.pos();
                if (!(pos.toCenterPos().distanceTo(eye) > Math.min(this.reach, target.within()))
                    && !body.intersects(new Box(pos))
                    && (
                        target.use() == StandPlanner.Use.PLACE
                            ? this.seenFrom(eye, target) || this.onPlanned(eye, target, planned)
                            : this.placeableFrom(eye, target, planned)
                    )) {
                    if (++count >= 24) {
                        break;
                    }
                }
            }

            return count;
        }

        private boolean seenFrom(Vec3d eye, StandPlanner.Target target) {
            Direction look = StateRules.lookFor(target.expected());
            Direction flat = StateRules.flatLookFor(target.expected());

            for (Direction side : Direction.values()) {
                BlockPos support = target.pos().offset(side);
                BlockState state = this.level.getBlockState(support);
                if (!state.isReplaceable()) {
                    VoxelShape shape = state.getOutlineShape(this.level, support);
                    if (!shape.isEmpty()) {
                        Direction face = side.getOpposite();
                        Box box = shape.getBoundingBox().offset(support);
                        if (this.seen(eye, support, box, face, look, flat)) {
                            return true;
                        }
                    }
                }
            }

            return false;
        }

        private void bridgeFrom(BlockPos spot, double cost) {
            StandPlanner.Move how = this.moves.get(spot.asLong());
            boolean onLeaf = how == StandPlanner.Move.BRIDGE || how == StandPlanner.Move.PILLAR;
            if (onLeaf || Walker.floor(this.level, spot) == spot.getY()) {
                BlockPos under = spot.down();

                for (Direction way : Direction.Type.HORIZONTAL) {
                    if (onLeaf || Block.isFaceFullSquare(this.level.getBlockState(under).getOutlineShape(this.level, under), way)) {
                        BlockPos next = spot.offset(way);
                        if (Double.isNaN(Walker.floor(this.level, next)) && Walker.roomAt(this.level, next)) {
                            boolean build = this.bridgeTargets.containsKey(next.down().asLong());
                            if (build || this.canBridge.test(next.down())) {
                                this.relax(spot, next, cost + (build ? 2.0 : 5.0), StandPlanner.Move.BRIDGE);
                            }
                        }
                    }
                }
            }
        }

        private void relax(BlockPos from, BlockPos next, double cost, StandPlanner.Move move) {
            if (!this.avoid.test(next)) {
                if (Math.abs(next.getX() - this.start.getX()) <= 40
                    && Math.abs(next.getZ() - this.start.getZ()) <= 40
                    && Math.abs(next.getY() - this.start.getY()) <= 40
                    && next.getY() <= this.maxFeetY + 1) {
                    long key = next.asLong();
                    if (!(cost >= this.best.getOrDefault(key, Double.MAX_VALUE))) {
                        this.best.put(key, cost);
                        this.parent.put(key, from.asLong());
                        this.moves.put(key, move);
                        this.bridges.put(key, this.bridges.getOrDefault(from.asLong(), 0) + (move == StandPlanner.Move.BRIDGE ? 1 : 0));
                        long[] before = this.leaves.getOrDefault(from.asLong(), NO_LEAVES);
                        this.leaves
                            .put(
                                key,
                                move != StandPlanner.Move.BRIDGE && move != StandPlanner.Move.PILLAR
                                    ? before
                                    : withLeaf(before, next.down(), move == StandPlanner.Move.PILLAR)
                            );
                        this.open.add(new StandPlanner.Node(key, cost, cost + this.guess(next)));
                    }
                }
            }
        }

        private double workDistance(BlockPos spot) {
            Vec3d eye = new Vec3d(spot.getX() + 0.5, spot.getY() + 1.62, spot.getZ() + 0.5);
            double best = Double.MAX_VALUE;

            for (int i = 0; i < Math.min(32, this.targets.size()); i++) {
                best = Math.min(best, this.targets.get(i).pos().toCenterPos().distanceTo(eye));
            }

            return best;
        }

        private double guess(BlockPos spot) {
            Vec3d eye = new Vec3d(spot.getX() + 0.5, spot.getY() + 1.62, spot.getZ() + 0.5);
            double dx = Math.max(0.0, Math.max(this.targetBox.minX + 8.0 - eye.x, eye.x - (this.targetBox.maxX - 8.0)));
            double dy = Math.max(0.0, Math.max(this.targetBox.minY + 8.0 - eye.y, eye.y - (this.targetBox.maxY - 8.0))) * 6.5;
            double dz = Math.max(0.0, Math.max(this.targetBox.minZ + 8.0 - eye.z, eye.z - (this.targetBox.maxZ - 8.0)));
            return Math.max(0.0, Math.sqrt(dx * dx + dy * dy + dz * dz) - this.reach) * 0.6;
        }

        private List<StandPlanner.Step> path(BlockPos end) {
            List<StandPlanner.Step> out = new ArrayList<>();
            long at = end.asLong();

            while (at != this.start.asLong() && at != Long.MIN_VALUE) {
                out.add(new StandPlanner.Step(BlockPos.fromLong(at), this.moves.getOrDefault(at, StandPlanner.Move.WALK)));
                at = this.parent.get(at);
            }

            Collections.reverse(out);
            return out;
        }

        private StandPlanner.Target workFrom(BlockPos feet, long[] planned) {
            if ((this.level.getFluidState(feet).isEmpty() || this.level.getFluidState(feet).isStill()) && !Walker.nearLava(this.level, feet)) {
                double y = Walker.floorOr(this.level, feet);
                Vec3d eye = new Vec3d(feet.getX() + 0.5, y + 1.62, feet.getZ() + 0.5);
                Box body = new Box(feet.getX() + 0.2, y, feet.getZ() + 0.2, feet.getX() + 0.8, y + 1.8, feet.getZ() + 0.8);

                for (StandPlanner.Target target : this.targets) {
                    BlockPos pos = target.pos();
                    if (!(pos.toCenterPos().squaredDistanceTo(eye) > (this.reach + 0.9) * (this.reach + 0.9))
                        && !(pos.toCenterPos().distanceTo(eye) > target.within())
                        && (
                            !body.intersects(new Box(pos))
                                || target.use() == StandPlanner.Use.PLACE && target.expected().getCollisionShape(this.level, pos).isEmpty()
                        )
                        && this.placeableFrom(eye, target, planned)) {
                        return target;
                    }
                }

                return null;
            } else {
                return null;
            }
        }

        private boolean placeableFrom(Vec3d eye, StandPlanner.Target target, long[] planned) {
            BlockPos pos = target.pos();
            switch (target.use()) {
                case WATERLOG:
                case BREAK:
                case CLICK:
                    if (pos.toCenterPos().distanceTo(eye) > this.reach) {
                        return false;
                    } else {
                        VoxelShape shape = this.level.getBlockState(pos).getOutlineShape(this.level, pos);
                        if (shape.isEmpty()) {
                            return false;
                        } else {
                            Box box = shape.getBoundingBox().offset(pos);

                            for (Direction face : Direction.values()) {
                                if (facesEye(box, face, eye) && this.seen(eye, pos, box, face, null, null)) {
                                    return true;
                                }
                            }

                            return false;
                        }
                    }
                case NEAR:
                    return pos.toCenterPos().distanceTo(eye) <= this.reach - 0.5 && this.support != null && this.support.possible(pos, eye);
                default:
                    Direction look = target.use() == StandPlanner.Use.PLACE ? StateRules.lookFor(target.expected()) : null;
                    Direction flat = target.use() == StandPlanner.Use.PLACE ? StateRules.flatLookFor(target.expected()) : null;

                    for (Direction side : Direction.values()) {
                        BlockPos support = pos.offset(side);
                        BlockState state = this.level.getBlockState(support);
                        if (!state.isReplaceable()) {
                            VoxelShape shapex = state.getOutlineShape(this.level, support);
                            if (!shapex.isEmpty()) {
                                Direction facex = side.getOpposite();
                                Box box = shapex.getBoundingBox().offset(support);
                                if (this.seen(eye, support, box, facex, look, flat)
                                    && (target.use() != StandPlanner.Use.PLACE || this.exact == null || this.exact.placeable(target.expected(), pos, eye))) {
                                    return true;
                                }
                            }
                        }
                    }

                    if (this.onPlanned(eye, target, planned)) {
                        return true;
                    } else if (target.use() != StandPlanner.Use.PLACE) {
                        return false;
                    } else if (StateRules.slabHalf(this.level.getBlockState(pos), target.expected())) {
                        return this.exact != null && this.exact.placeable(target.expected(), pos, eye);
                    } else {
                        this.propped = this.support != null && this.support.behind(target.expected(), pos, eye);
                        return this.propped;
                    }
            }
        }

        private boolean onPlanned(Vec3d eye, StandPlanner.Target target, long[] planned) {
            if (planned.length == 0) {
                return false;
            } else if (target.use() != StandPlanner.Use.PLACE || StateRules.lookFor(target.expected()) == null && StateRules.flatLookFor(target.expected()) == null
                )
             {
                BlockPos pos = target.pos();

                for (long key : planned) {
                    BlockPos leaf = BlockPos.fromLong(key);
                    if (leaf.getManhattanDistance(pos) == 1 && this.level.getBlockState(leaf).isReplaceable()) {
                        Direction face = Direction.getFacing(
                            (float)(pos.getX() - leaf.getX()), (float)(pos.getY() - leaf.getY()), (float)(pos.getZ() - leaf.getZ())
                        );
                        Box box = new Box(leaf);
                        if (facesEye(box, face, eye)) {
                            for (double[] point : FACE_POINTS) {
                                Vec3d aim = facePoint(box, face, point[0], point[1]);
                                if (!(aim.distanceTo(eye) > this.reach)) {
                                    Vec3d shy = aim.subtract(aim.subtract(eye).normalize().multiply(0.05));
                                    if (this.level.raycast(new RaycastContext(eye, shy, ShapeType.OUTLINE, FluidHandling.NONE, this.player)).getType()
                                        == net.minecraft.util.hit.HitResult.Type.MISS) {
                                        return true;
                                    }
                                }
                            }
                        }
                    }
                }

                return false;
            } else {
                return false;
            }
        }

        private static long[] withLeaf(long[] before, BlockPos leaf, boolean pillar) {
            long[] out = new long[Math.min(before.length + 1, 10)];
            int n = 0;

            for (int i = Math.max(0, before.length + 1 - 10); i < before.length; i++) {
                BlockPos old = BlockPos.fromLong(before[i]);
                if (!pillar || old.getX() != leaf.getX() || old.getZ() != leaf.getZ() || old.getY() >= leaf.getY()) {
                    out[n++] = before[i];
                }
            }

            out[n++] = leaf.asLong();
            return n == out.length ? out : Arrays.copyOf(out, n);
        }

        private boolean seen(Vec3d eye, BlockPos block, Box box, Direction face, Direction look, Direction flat) {
            return this.seenFrom(eye, block, box, face, look, flat, FACE_POINTS, 0.2)
                ? true
                : look == Direction.UP && this.seenFrom(eye.subtract(0.0, 0.3500000000000001, 0.0), block, box, face, look, flat, EDGE_POINTS, 0.05);
        }

        private boolean seenFrom(Vec3d eye, BlockPos block, Box box, Direction face, Direction look, Direction flat, double[][] points, double margin) {
            if (!facesEye(box, face, eye)) {
                return false;
            } else {
                for (double[] point : points) {
                    Vec3d aim = facePoint(box, face, point[0], point[1]);
                    if (!(aim.distanceTo(eye) > this.reach)
                        && (look == null || Walker.dominant(aim.subtract(eye), look, margin))
                        && (flat == null || Walker.facingFlat(aim.subtract(eye), flat))) {
                        BlockHitResult hit = this.level
                            .raycast(
                                new RaycastContext(eye, aim.add(aim.subtract(eye).normalize().multiply(0.05)), ShapeType.OUTLINE, FluidHandling.NONE, this.player)
                            );
                        if (hit.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK && hit.getBlockPos().equals(block) && hit.getSide() == face) {
                            return true;
                        }
                    }
                }

                return false;
            }
        }

        private static boolean facesEye(Box box, Direction face, Vec3d eye) {
            double gap = 0.05;

            return switch (face) {
                case UP -> eye.y > box.maxY + gap;
                case DOWN -> eye.y < box.minY - gap;
                case NORTH -> eye.z < box.minZ - gap;
                case SOUTH -> eye.z > box.maxZ + gap;
                case WEST -> eye.x < box.minX - gap;
                case EAST -> eye.x > box.maxX + gap;
            };
        }

        private static Vec3d facePoint(Box box, Direction face, double u, double v) {
            double x = box.minX + (box.maxX - box.minX) * u;
            double y = box.minY + (box.maxY - box.minY) * v;

            return switch (face) {
                case UP -> new Vec3d(x, box.maxY, box.minZ + (box.maxZ - box.minZ) * v);
                case DOWN -> new Vec3d(x, box.minY, box.minZ + (box.maxZ - box.minZ) * v);
                case NORTH -> new Vec3d(x, y, box.minZ);
                case SOUTH -> new Vec3d(x, y, box.maxZ);
                case WEST -> new Vec3d(box.minX, y, box.minZ + (box.maxZ - box.minZ) * u);
                case EAST -> new Vec3d(box.maxX, y, box.minZ + (box.maxZ - box.minZ) * u);
            };
        }
        public interface Exact {
            public boolean placeable(BlockState var1, BlockPos var2, Vec3d var3);
        }
        public static enum Move {
            WALK,
            PILLAR,
            BRIDGE,
            LEAP;
        }
        private record Node(long pos, double cost, double rank) {
        }
        public interface Pillar {
            public boolean possible(BlockPos var1, boolean var2);
        }
        public static enum Status {
            RUNNING,
            FOUND,
            NONE,
            APPROACH;
        }
        public record Step(BlockPos pos, StandPlanner.Move move) {
        }
        public interface Support {
            public boolean possible(BlockPos var1, Vec3d var2);

            public boolean behind(BlockState var1, BlockPos var2, Vec3d var3);
        }
        public record Target(BlockPos pos, BlockState expected, StandPlanner.Use use, double within) {
            public Target(BlockPos pos, BlockState expected, StandPlanner.Use use) {
                this(pos, expected, use, Double.MAX_VALUE);
            }
        }
        public static enum Use {
            PLACE,
            POUR,
            WATERLOG,
            NEAR,
            BREAK,
            CLICK;
        }
    }

    public static final class Walker {
        private static final int STILL_LIMIT = 60;
        private static final int GRACE = 40;
        private static final int TIME_LIMIT = 600;
        private static final double EYE = 1.62;
        private static final double HEIGHT = 1.8;
        private static final double JUMP = 1.2;
        private static final float SWIM_DEPTH = 0.4F;
        private static final double FULL = 0.999;
        private static final double STEP_UP = 0.55;
        private static final double MAX_DROP = 3.0;
        private static final double LEAP_ROOM = 2.6;
        private BlockPos goal;
        private long started;
        private long lastMove;
        private Vec3d lastPos;

        public boolean active() {
            return this.goal != null;
        }

        public BlockPos goal() {
            return this.goal;
        }

        public void go(ClientPlayerEntity player, BlockPos feet, long tick) {
            this.goal = feet;
            this.started = tick;
            this.lastMove = tick;
            this.lastPos = player.getEntityPos();
            BaritoneCompat.goTo(feet);
        }

        public Walker.Result tick(ClientPlayerEntity player, long tick) {
            if (this.goal == null) {
                return Walker.Result.FAILED;
            } else {
                Vec3d pos = player.getEntityPos();
                double dx = pos.x - (this.goal.getX() + 0.5);
                double dz = pos.z - (this.goal.getZ() + 0.5);
                if (dx * dx + dz * dz < 0.36 && Math.abs(pos.y - this.goal.getY()) < 0.6 && player.isOnGround()) {
                    this.goal = null;
                    return Walker.Result.ARRIVED;
                } else {
                    if (pos.squaredDistanceTo(this.lastPos) > 0.0025) {
                        this.lastPos = pos;
                        this.lastMove = tick;
                    }

                    if ((tick - this.started <= 40L || tick - this.lastMove <= 60L) && tick - this.started <= 600L) {
                        return Walker.Result.RUNNING;
                    } else {
                        this.stop();
                        return Walker.Result.FAILED;
                    }
                }
            }
        }

        public void stop() {
            if (this.goal != null) {
                BaritoneCompat.cancel();
            }

            this.goal = null;
        }

        public static BlockPos standFor(ClientWorld level, ClientPlayerEntity player, BlockPos target, BlockState expected, Predicate<BlockPos> avoid) {
            return standFor(level, player, target, expected, avoid, player.getBlockInteractionRange() - 0.7);
        }

        public static BlockPos standFor(ClientWorld level, ClientPlayerEntity player, BlockPos target, BlockState expected, Predicate<BlockPos> avoid, double reach) {
            Direction look = StateRules.lookFor(expected);
            Direction compass = StateRules.flatLookFor(expected);
            Vec3d from = player.getEntityPos();
            int playerFeet = player.getBlockPos().getY();
            BlockPos best = null;
            double bestScore = Double.MAX_VALUE;

            for (int dy = -1; dy <= 2; dy++) {
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        BlockPos feet = target.add(dx, dy, dz);
                        if (!feet.equals(target) && !feet.up().equals(target) && !avoid.test(feet) && standable(level, feet)) {
                            Vec3d eye = new Vec3d(feet.getX() + 0.5, floor(level, feet) + 1.62, feet.getZ() + 0.5);
                            Vec3d to = target.toCenterPos().subtract(eye);
                            if (!(to.length() > reach) && (look == null || dominant(to, look)) && (compass == null || facingFlat(to, compass))) {
                                double flat = Math.hypot(from.x - (feet.getX() + 0.5), from.z - (feet.getZ() + 0.5));
                                int up = feet.getY() - playerFeet;
                                double score = flat + (up > 0 ? up * 4.0 : -up * 0.3) + Math.abs(dy) * 0.2;
                                if (score < bestScore) {
                                    bestScore = score;
                                    best = feet;
                                }
                            }
                        }
                    }
                }
            }

            return best;
        }

        public static BlockPos stepToward(ClientWorld level, ClientPlayerEntity player, BlockPos target, Predicate<BlockPos> avoid) {
            if (!player.isOnGround()) {
                return null;
            } else {
                BlockPos feet = player.getBlockPos();
                Vec3d aim = target.toCenterPos();
                double now = player.getEyePos().distanceTo(aim);
                BlockPos best = null;
                double bestDist = now - 0.3;

                for (BlockPos spot : steps(level, feet)) {
                    if (!avoid.test(spot)) {
                        double dist = new Vec3d(spot.getX() + 0.5, floor(level, spot) + 1.62, spot.getZ() + 0.5).distanceTo(aim);
                        if (dist < bestDist) {
                            bestDist = dist;
                            best = spot;
                        }
                    }
                }

                return best;
            }
        }

        public static List<BlockPos> steps(ClientWorld level, BlockPos feet) {
            return steps(level, feet, true);
        }

        private static List<BlockPos> steps(ClientWorld level, BlockPos feet, boolean noPits) {
            List<BlockPos> out = new ArrayList<>();
            double from = floorOr(level, feet);

            for (Direction direction : Direction.Type.HORIZONTAL) {
                BlockPos side = feet.offset(direction);

                for (int dy = 1; dy >= -3; dy--) {
                    BlockPos spot = side.up(dy);
                    double to = floor(level, spot);
                    if (!Double.isNaN(to)) {
                        boolean intoWater = from - to > 0.6 && !level.getFluidState(spot).isEmpty();
                        boolean pit = noPits && from - to > 0.01 && steps(level, spot, false).isEmpty();
                        if (to - from <= 1.2 && from - to <= 3.0 && !intoWater && !pit && !nearLava(level, spot) && passage(level, feet, from, spot, to)) {
                            out.add(spot);
                        }
                        break;
                    }
                }
            }

            return out;
        }

        public static String explain(ClientWorld level, BlockPos feet) {
            StringBuilder out = new StringBuilder("from " + feet.toShortString() + " floor " + floor(level, feet) + ":");
            double from = floorOr(level, feet);

            for (Direction direction : Direction.Type.HORIZONTAL) {
                BlockPos side = feet.offset(direction);
                out.append(" ").append(direction).append("[");

                for (int dy = 1; dy >= -3; dy--) {
                    BlockPos spot = side.up(dy);
                    double to = floor(level, spot);
                    out.append(dy)
                        .append(":")
                        .append(Double.isNaN(to) ? "-" : String.format("%.2f%s", to, to - from <= 1.2 && passage(level, feet, from, spot, to) ? "ok" : "x"))
                        .append(" ");
                }

                out.append("]");
            }

            return out.toString();
        }

        public static BlockPos fall(ClientWorld level, BlockPos feet, Direction way, double maxFall) {
            double from = floorOr(level, feet);
            BlockPos side = feet.offset(way);
            if (Double.isNaN(floor(level, side)) && roomAt(level, side)) {
                for (int depth = 1; depth <= Math.ceil(maxFall) + 1.0; depth++) {
                    BlockPos spot = side.down(depth);
                    double to = floor(level, spot);
                    if (!level.getFluidState(spot).isEmpty()) {
                        return null;
                    }

                    if (!Double.isNaN(to)) {
                        if (!(from - to <= 3.0) && !(from - to > maxFall) && !nearLava(level, spot) && passage(level, feet, from, spot, to)) {
                            return spot;
                        }

                        return null;
                    }

                    if (!level.getBlockState(spot).getCollisionShape(level, spot).isEmpty()) {
                        return null;
                    }
                }

                return null;
            } else {
                return null;
            }
        }

        public static double floor(ClientWorld level, BlockPos feet) {
            if (!level.isChunkLoaded(feet)) {
                return Double.NaN;
            } else if (level.getFluidState(feet).isIn(FluidTags.WATER) && level.getFluidState(feet).getHeight(level, feet) > 0.4F) {
                return Double.NaN;
            } else {
                double own = topUnderFoot(level, feet);
                double y;
                if (!Double.isNaN(own)) {
                    if (own > 0.999) {
                        return Double.NaN;
                    }

                    y = feet.getY() + own;
                } else {
                    if (level.getFluidState(feet).isIn(FluidTags.LAVA) || level.getBlockState(feet).isOf(Blocks.BUBBLE_COLUMN)) {
                        return Double.NaN;
                    }

                    BlockPos below = feet.down();
                    double ground = topUnderFoot(level, below);
                    if (Double.isNaN(ground) || ground <= 0.999) {
                        return Double.NaN;
                    }

                    y = below.getY() + ground;
                }

                if (!level.getFluidState(feet.up()).isEmpty()) {
                    return Double.NaN;
                } else {
                    double x = feet.getX();
                    double z = feet.getZ();
                    if (!level.isSpaceEmpty(new Box(x + 0.2, y + 0.01, z + 0.2, x + 0.8, y + 1.8, z + 0.8))) {
                        return Double.NaN;
                    } else {
                        return level.isSpaceEmpty(new Box(x + 0.2, y - 0.05, z + 0.2, x + 0.8, y - 0.001, z + 0.8)) ? Double.NaN : y;
                    }
                }
            }
        }

        public static boolean roomAt(ClientWorld level, BlockPos feet) {
            if (level.isChunkLoaded(feet) && level.getFluidState(feet).isEmpty() && level.getFluidState(feet.up()).isEmpty()) {
                double x = feet.getX();
                double y = feet.getY();
                double z = feet.getZ();
                return level.isSpaceEmpty(new Box(x + 0.2, y + 0.01, z + 0.2, x + 0.8, y + 1.8, z + 0.8));
            } else {
                return false;
            }
        }

        public static boolean leap(ClientWorld level, BlockPos from, double fromY, Direction way) {
            return leap(level, from, fromY, way, 1);
        }

        public static boolean leap(ClientWorld level, BlockPos from, double fromY, Direction way, int gap) {
            BlockPos spot = from.offset(way, gap + 1);
            double to = floor(level, spot);
            if (!Double.isNaN(to) && !(Math.abs(to - fromY) > 0.1)) {
                for (int i = 1; i <= gap; i++) {
                    BlockPos cell = from.offset(way, i);
                    if (!Double.isNaN(floor(level, cell)) || !level.getFluidState(cell).isEmpty()) {
                        return false;
                    }

                    if (!safeFall(level, cell)) {
                        return false;
                    }

                    for (Direction side : new Direction[]{way.rotateYClockwise(), way.rotateYCounterclockwise()}) {
                        BlockPos beside = cell.offset(side);
                        if (Double.isNaN(floor(level, beside)) && !safeFall(level, beside)) {
                            return false;
                        }
                    }
                }

                BlockPos beyond = spot.offset(way);
                if (Double.isNaN(floor(level, beyond)) && !safeFall(level, beyond)) {
                    return false;
                } else {
                    Box over = column(from, fromY, fromY).union(column(spot, fromY, fromY)).withMaxY(fromY + 2.6);
                    return level.isSpaceEmpty(over);
                }
            } else {
                return false;
            }
        }

        private static boolean safeFall(ClientWorld level, BlockPos cell) {
            for (int depth = 1; depth <= 3; depth++) {
                BlockPos below = cell.down(depth);
                if (level.getFluidState(below).isIn(FluidTags.LAVA) || level.getBlockState(below).isIn(BlockTags.FIRE)) {
                    return false;
                }

                if (!level.getBlockState(below).getCollisionShape(level, below).isEmpty()) {
                    return true;
                }
            }

            return false;
        }

        private static double topUnderFoot(ClientWorld level, BlockPos pos) {
            VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
            if (shape.isEmpty()) {
                return Double.NaN;
            } else {
                double top = Double.NaN;

                for (Box box : shape.getBoundingBoxes()) {
                    if (!(box.maxX <= 0.2) && !(box.minX >= 0.8) && !(box.maxZ <= 0.2) && !(box.minZ >= 0.8)) {
                        top = Double.isNaN(top) ? box.maxY : Math.max(top, box.maxY);
                    }
                }

                return top;
            }
        }

        public static boolean risky(ClientWorld level, BlockPos feet) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx != 0 || dz != 0) {
                        BlockPos side = feet.add(dx, 0, dz);
                        if (Double.isNaN(floor(level, side))) {
                            boolean beside = dx == 0 || dz == 0;

                            for (int depth = 0; depth <= 24; depth++) {
                                BlockPos below = side.down(depth);
                                if (level.getFluidState(below).isIn(FluidTags.LAVA) || level.getBlockState(below).isIn(BlockTags.FIRE)) {
                                    if (depth <= 4) {
                                        return true;
                                    }
                                    break;
                                }

                                boolean deep = depth > (beside ? 4 : 8);
                                if (level.getFluidState(below).isIn(FluidTags.WATER)) {
                                    if (deep) {
                                        return true;
                                    }
                                    break;
                                }

                                if (!level.getBlockState(below).getCollisionShape(level, below).isEmpty()) {
                                    if (deep) {
                                        return true;
                                    }
                                    break;
                                }

                                if (depth == 24) {
                                    return true;
                                }
                            }
                        }
                    }
                }
            }

            return false;
        }

        public static boolean icy(ClientWorld level, BlockPos feet) {
            return level.getBlockState(feet.down()).isIn(BlockTags.ICE) || level.getBlockState(feet).isIn(BlockTags.ICE);
        }

        public static int dropAt(ClientWorld level, BlockPos feet) {
            if (!level.isChunkLoaded(feet)) {
                return 0;
            } else if (level.getFluidState(feet).isIn(FluidTags.LAVA)) {
                return 24;
            } else if (!level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()) {
                return 0;
            } else {
                int depth = 0;

                while (depth < 24) {
                    BlockPos below = feet.down(depth + 1);
                    if (!level.getFluidState(below).isIn(FluidTags.LAVA) && !level.getBlockState(below).isIn(BlockTags.FIRE)) {
                        if (level.getFluidState(below).isEmpty() && level.getBlockState(below).getCollisionShape(level, below).isEmpty()) {
                            depth++;
                            continue;
                        }

                        return depth;
                    }

                    return 24;
                }

                return 24;
            }
        }

        public static boolean nearLava(ClientWorld level, BlockPos feet) {
            for (BlockPos cell : new BlockPos[]{feet, feet.up(), feet.down(), feet.north(), feet.south(), feet.east(), feet.west()}) {
                if (level.getFluidState(cell).isIn(FluidTags.LAVA)) {
                    return true;
                }
            }

            return false;
        }

        public static double floorOr(ClientWorld level, BlockPos feet) {
            double y = floor(level, feet);
            return Double.isNaN(y) ? feet.getY() : y;
        }

        private static boolean passage(ClientWorld level, BlockPos feet, double from, BlockPos spot, double to) {
            double top = Math.max(from, to);
            Box here = column(feet, from, top);
            Box there = column(spot, to, top);
            Box across = new Box(
                Math.min(here.minX, there.minX),
                top + 0.55,
                Math.min(here.minZ, there.minZ),
                Math.max(here.maxX, there.maxX),
                top + 1.8,
                Math.max(here.maxZ, there.maxZ)
            );
            return level.isSpaceEmpty(here) && level.isSpaceEmpty(there) && level.isSpaceEmpty(across);
        }

        private static Box column(BlockPos pos, double bottom, double top) {
            return new Box(pos.getX() + 0.2, bottom + 0.01, pos.getZ() + 0.2, pos.getX() + 0.8, top + 1.8, pos.getZ() + 0.8);
        }

        public static BlockPos stepAside(ClientWorld level, ClientPlayerEntity player, Predicate<BlockPos> avoid) {
            BlockPos at = player.getBlockPos();
            BlockPos best = null;
            double bestScore = Double.MAX_VALUE;

            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        if (dx != 0 || dz != 0) {
                            BlockPos feet = at.add(dx, dy, dz);
                            if (!avoid.test(feet) && standable(level, feet)) {
                                double score = Math.abs(dx) + Math.abs(dz) + Math.abs(dy) * 1.5;
                                if (score < bestScore) {
                                    bestScore = score;
                                    best = feet;
                                }
                            }
                        }
                    }
                }
            }

            return best;
        }

        public static boolean standable(ClientWorld level, BlockPos feet) {
            return !Double.isNaN(floor(level, feet));
        }

        public static boolean facingFlat(Vec3d to, Direction look) {
            double along = to.x * look.getOffsetX() + to.z * look.getOffsetZ();
            double across = Math.abs(to.x * look.getOffsetZ()) + Math.abs(to.z * look.getOffsetX());
            return along > across + 0.1;
        }

        public static boolean dominant(Vec3d to, Direction look) {
            return dominant(to, look, 0.2);
        }

        public static boolean dominant(Vec3d to, Direction look, double margin) {
            double along = to.x * look.getOffsetX() + to.y * look.getOffsetY() + to.z * look.getOffsetZ();
            if (along <= 0.0) {
                return false;
            } else {
                double ax = Math.abs(to.x);
                double ay = Math.abs(to.y);
                double az = Math.abs(to.z);

                return switch (look.getAxis()) {
                    case X -> ax > ay + margin && ax > az + margin;
                    case Y -> ay > ax + margin && ay > az + margin;
                    case Z -> az > ax + margin && az > ay + margin;
                };
            }
        }
        public static enum Result {
            RUNNING,
            ARRIVED,
            FAILED;
        }
    }

    public static final class BaritoneCompat {
        private static final String[] CANDIDATES = new String[]{"baritone.api.BaritoneAPI", "baritone.BaritoneAPI"};
        private static final List<String> BUILD_SETTINGS = List.of("allowBreak", "allowPlace");
        private static Boolean available;
        private static String resolvedClass;
        private static Object cachedBaritone;
        private static boolean commanded;
        private static Map<String, String> restore = Map.of();

        private BaritoneCompat() {
        }

        public static boolean isAvailable() {
            if (available == null) {
                available = false;

                for (String name : CANDIDATES) {
                    try {
                        Class.forName(name);
                        resolvedClass = name;
                        available = true;
                        break;
                    } catch (ClassNotFoundException var5) {
                    }
                }
            }

            return available;
        }

        public static boolean canWalk() {
            return isAvailable() || chatPrefix() != null;
        }

        public static void goTo(BlockPos feet) {
            if (isAvailable()) {
                setGoal("baritone.api.pathing.goals.GoalBlock", feet, -1);
            } else {
                command("goto " + feet.getX() + " " + feet.getY() + " " + feet.getZ());
            }
        }

        public static void goNear(BlockPos pos, int range) {
            if (!isAvailable()) {
                goTo(pos);
            } else {
                setGoal("baritone.api.pathing.goals.GoalNear", pos, range);
            }
        }

        public static void cancel() {
            if (!isAvailable()) {
                if (commanded) {
                    command("stop");
                }

                commanded = false;
            } else {
                try {
                    Object baritone = getBaritone();
                    if (baritone == null) {
                        return;
                    }

                    Method getPathing = findMethod(baritone, "getPathingBehavior");
                    if (getPathing == null) {
                        return;
                    }

                    Object pathingBehavior = getPathing.invoke(baritone);
                    if (pathingBehavior == null) {
                        return;
                    }

                    Method cancelMethod = findMethodByName(pathingBehavior, "cancelEverything");
                    if (cancelMethod != null) {
                        cancelMethod.invoke(pathingBehavior);
                    }
                } catch (Exception var4) {
                }
            }
        }

        public static void lockForBuild() {
            if (restore.isEmpty()) {
                Map<String, String> saved = new HashMap<>();
                Map<String, String> file = readSettingsFile();

                for (String name : BUILD_SETTINGS) {
                    saved.put(name, file.getOrDefault(name.toLowerCase(), "true"));
                    setSetting(name, false);
                }

                restore = saved;
            }
        }

        public static void restoreSettings() {
            Map<String, String> saved = restore;
            restore = Map.of();
            saved.forEach((name, value) -> setSetting(name, Boolean.parseBoolean(value)));
        }

        private static void setSetting(String name, boolean value) {
            if (isAvailable()) {
                try {
                    Class<?> apiClass = Class.forName(resolvedClass);
                    Object settings = apiClass.getMethod("getSettings").invoke(null);
                    Object setting = settings.getClass().getField(name).get(settings);
                    Field field = setting.getClass().getField("value");
                    field.set(setting, value);
                } catch (Exception var6) {
                    log("setting " + name + " failed: " + var6.getClass().getSimpleName());
                }
            } else {
                command("set " + name + " " + value);
            }
        }

        private static void setGoal(String goalClassName, BlockPos pos, int range) {
            try {
                Object baritone = getBaritone();
                if (baritone == null) {
                    log("getBaritone returned null");
                    return;
                }

                Class<?> goalClass = Class.forName(goalClassName);
                Object goal;
                if (range >= 0) {
                    try {
                        goal = goalClass.getConstructor(BlockPos.class, int.class).newInstance(pos, range);
                    } catch (NoSuchMethodException var10) {
                        goal = goalClass.getConstructor(int.class, int.class, int.class, int.class).newInstance(pos.getX(), pos.getY(), pos.getZ(), range);
                    }
                } else {
                    try {
                        goal = goalClass.getConstructor(BlockPos.class).newInstance(pos);
                    } catch (NoSuchMethodException var9) {
                        goal = goalClass.getConstructor(int.class, int.class, int.class).newInstance(pos.getX(), pos.getY(), pos.getZ());
                    }
                }

                Method getGoalProcess = findMethod(baritone, "getCustomGoalProcess");
                if (getGoalProcess == null) {
                    log("getCustomGoalProcess method not found");
                    return;
                }

                Object goalProcess = getGoalProcess.invoke(baritone);
                if (goalProcess == null) {
                    log("getCustomGoalProcess returned null");
                    return;
                }

                Method setGoal = findMethodByName(goalProcess, "setGoalAndPath");
                if (setGoal == null) {
                    log("setGoalAndPath method not found");
                    return;
                }

                setGoal.invoke(goalProcess, goal);
            } catch (Exception var11) {
                log("goal failed: " + var11.getClass().getSimpleName() + ": " + var11.getMessage());
            }
        }

        private static void command(String text) {
            String prefix = chatPrefix();
            MinecraftClient mc = MinecraftClient.getInstance();
            if (prefix != null && mc.getNetworkHandler() != null) {
                mc.getNetworkHandler().sendChatMessage(prefix + text);
                commanded = !text.equals("stop");
            }
        }

        private static String chatPrefix() {
            if (!FabricLoader.getInstance().isModLoaded("baritone")) {
                return null;
            } else {
                Map<String, String> settings = readSettingsFile();
                if ("false".equals(settings.get("prefixcontrol"))) {
                    return null;
                } else {
                    String prefix = settings.getOrDefault("prefix", "#");
                    return !prefix.isBlank() && !prefix.startsWith("/") ? prefix : null;
                }
            }
        }

        private static Map<String, String> readSettingsFile() {
            Map<String, String> out = new HashMap<>();
            Path file = MinecraftClient.getInstance().runDirectory.toPath().resolve("baritone").resolve("settings.txt");

            try {
                if (!Files.isRegularFile(file)) {
                    return out;
                }

                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    String trimmed = line.trim();
                    int space = trimmed.indexOf(32);
                    if (!trimmed.isEmpty() && !trimmed.startsWith("#") && space > 0) {
                        out.put(trimmed.substring(0, space).toLowerCase(), trimmed.substring(space + 1).trim());
                    }
                }
            } catch (Exception var6) {
                log("could not read settings.txt: " + var6.getClass().getSimpleName());
            }

            return out;
        }

        private static void log(String message) {
            EasyPlace.LOG.warn("[Baritone] {}", message);
        }

        private static Object getBaritone() throws Exception {
            if (cachedBaritone != null) {
                return cachedBaritone;
            } else {
                Class<?> apiClass = Class.forName(resolvedClass);
                Object provider = apiClass.getMethod("getProvider").invoke(null);
                if (provider == null) {
                    return null;
                } else {
                    Method getPrimary = findMethodByName(provider, "getPrimaryBaritone");
                    if (getPrimary == null) {
                        return null;
                    } else {
                        cachedBaritone = getPrimary.invoke(provider);
                        return cachedBaritone;
                    }
                }
            }
        }

        private static Method findMethod(Object obj, String name) {
            try {
                return obj.getClass().getMethod(name);
            } catch (Exception var3) {
                return null;
            }
        }

        private static Method findMethodByName(Object obj, String name) {
            for (Class<?> c = obj.getClass(); c != null; c = c.getSuperclass()) {
                for (Method m : c.getMethods()) {
                    if (m.getName().equals(name)) {
                        return m;
                    }
                }
            }

            return null;
        }
    }

    public static final class HopperPlacementHandler {
        public boolean isHopper(BlockState state) {
            return state.getBlock() instanceof HopperBlock;
        }

        public boolean faceCanProduceExpectedFacing(BlockState expected, Direction clickedFace) {
            if (this.isHopper(expected) && expected.contains(Properties.HOPPER_FACING)) {
                Direction wanted = expected.get(Properties.HOPPER_FACING);
                Direction produced = clickedFace.getOpposite();
                if (produced.getAxis() == Axis.Y) {
                    produced = Direction.DOWN;
                }

                return produced == wanted;
            } else {
                return true;
            }
        }

        public int facingScore(BlockState expected, Direction clickedFace) {
            return this.faceCanProduceExpectedFacing(expected, clickedFace) ? 1000 : -1000;
        }
    }

    public static final class InventoryManager {
        private final MinecraftClient mc;
        private final ServerRangeInventorySource serverRange;

        public InventoryManager(MinecraftClient mc) {
            this.mc = mc;
            this.serverRange = new ServerRangeInventorySource(mc);
        }

        public InventoryPickResult prepare(InventoryPickSourceMode source, Item item, long tick, boolean driving) {
            return switch (source) {
                case SERVER_RANGE -> this.serverRange.prepare(item, tick, driving);
                case HOTBAR_ONLY -> this.hotbarOnly(item);
            };
        }

        private InventoryPickResult hotbarOnly(Item item) {
            if (this.mc.player == null) {
                return InventoryPickResult.missing(item);
            } else {
                for (int slot = 0; slot < 9; slot++) {
                    if (this.mc.player.getInventory().getStack(slot).getItem() == item) {
                        return InventoryPickResult.ready(item, null, slot);
                    }
                }

                return InventoryPickResult.missing(item);
            }
        }

        public void reset() {
            this.serverRange.reset();
        }
    }

    public record InventoryPickResult(InventoryPickResult.Status status, Item item, Hand hand, int slot) {
        public static InventoryPickResult ready(Item item, Hand hand, int slot) {
            return new InventoryPickResult(InventoryPickResult.Status.READY, item, hand, slot);
        }

        public static InventoryPickResult waiting(Item item, int slot) {
            return new InventoryPickResult(InventoryPickResult.Status.WAITING, item, null, slot);
        }

        public static InventoryPickResult missing(Item item) {
            return new InventoryPickResult(InventoryPickResult.Status.MISSING, item, null, -1);
        }
        public static enum Status {
            READY,
            WAITING,
            MISSING;
        }
    }

    public interface InventoryPickSource {
        public InventoryPickResult prepare(Item var1, long var2);

        public void reset();
    }

    public enum InventoryPickSourceMode {
        SERVER_RANGE("Server Range"),
        HOTBAR_ONLY("Hotbar Only");

        private final String title;

        private InventoryPickSourceMode(String title) {
            this.title = title;
        }

        public String title() {
            return this.title;
        }

        public static String[] titles() {
            InventoryPickSourceMode[] modes = values();
            String[] titles = new String[modes.length];

            for (int i = 0; i < modes.length; i++) {
                titles[i] = modes[i].title;
            }

            return titles;
        }

        public static InventoryPickSourceMode of(String title) {
            for (InventoryPickSourceMode mode : values()) {
                if (mode.title.equals(title)) {
                    return mode;
                }
            }

            return HOTBAR_ONLY;
        }

        @Override
        public String toString() {
            return this.title;
        }
    }

    public static final class ServerRangeInventorySource implements InventoryPickSource {
        private static final int SYNC_TIMEOUT_TICKS = 12;
        private static final int HOTBAR_SIZE = 9;
        private static final int MAIN_END = 35;
        private static final int OFFHAND_SLOT = 40;
        private final MinecraftClient mc;
        private ServerRangeInventorySource.PendingPick pending;

        public ServerRangeInventorySource(MinecraftClient mc) {
            this.mc = mc;
        }

        @Override
        public InventoryPickResult prepare(Item item, long tick) {
            return this.prepare(item, tick, false);
        }

        public InventoryPickResult prepare(Item item, long tick, boolean driving) {
            ClientPlayerEntity player = this.mc.player;
            if (player != null && this.mc.interactionManager != null) {
                if (this.pending != null) {
                    if (this.pending.item == item && tick - this.pending.startedTick <= 12L) {
                        return this.pollPending();
                    }

                    this.pending = null;
                }

                if (player.getOffHandStack().isOf(item)) {
                    return InventoryPickResult.ready(item, Hand.OFF_HAND, 40);
                } else {
                    PlayerInventory inventory = player.getInventory();
                    if (player.getMainHandStack().isOf(item)) {
                        return InventoryPickResult.ready(item, Hand.MAIN_HAND, inventory.getSelectedSlot());
                    } else {
                        int found = find(inventory, item);
                        if (found < 0) {
                            return InventoryPickResult.missing(item);
                        } else if (found < 9) {
                            return InventoryPickResult.ready(item, Hand.MAIN_HAND, found);
                        } else if (player.currentScreenHandler != player.playerScreenHandler) {
                            return InventoryPickResult.missing(item);
                        } else {
                            int destination = findHotbarDestination(inventory);
                            if (driving ? InventoryCalm.settle(this.mc, player) : InventoryCalm.idle(player)) {
                                this.mc.interactionManager.clickSlot(player.playerScreenHandler.syncId, found, destination, SlotActionType.SWAP, player);
                                if (this.mc.currentScreen == null) {
                                    player.networkHandler.sendPacket(new CloseHandledScreenC2SPacket(player.playerScreenHandler.syncId));
                                }

                                this.pending = new ServerRangeInventorySource.PendingPick(item, destination, tick);
                                return InventoryPickResult.waiting(item, destination);
                            } else {
                                return InventoryPickResult.waiting(item, destination);
                            }
                        }
                    }
                }
            } else {
                return InventoryPickResult.missing(item);
            }
        }

        private InventoryPickResult pollPending() {
            if (!this.mc.player.getInventory().getStack(this.pending.hotbarSlot).isOf(this.pending.item)) {
                return InventoryPickResult.waiting(this.pending.item, this.pending.hotbarSlot);
            } else {
                InventoryPickResult result = InventoryPickResult.ready(this.pending.item, Hand.MAIN_HAND, this.pending.hotbarSlot);
                this.pending = null;
                return result;
            }
        }

        private static int find(PlayerInventory inventory, Item item) {
            for (int slot = 0; slot <= 35; slot++) {
                if (inventory.getStack(slot).isOf(item)) {
                    return slot;
                }
            }

            return -1;
        }

        private static int findHotbarDestination(PlayerInventory inventory) {
            for (int slot = 0; slot < 9; slot++) {
                if (inventory.getStack(slot).isEmpty()) {
                    return slot;
                }
            }

            return inventory.getSelectedSlot();
        }

        @Override
        public void reset() {
            this.pending = null;
        }
        private record PendingPick(Item item, int hotbarSlot, long startedTick) {
        }
    }

    public record BuildScope(int maxY, double lowWeight, Predicate<BlockPos> skip) {
        public boolean allows(BlockPos pos) {
            return pos.getY() <= this.maxY && !this.skip.test(pos);
        }
    }

    public static final class Clicks {
        private Clicks() {
        }

        public static boolean usesClick(World level, BlockPos pos, boolean builder) {
            if (level.getBlockEntity(pos) instanceof NamedScreenHandlerFactory) {
                return true;
            } else if (!builder) {
                return false;
            } else {
                Block block = level.getBlockState(pos).getBlock();
                return level.getBlockEntity(pos) != null
                    || block instanceof DoorBlock
                    || block instanceof TrapdoorBlock
                    || block instanceof FenceGateBlock
                    || block instanceof ButtonBlock
                    || block instanceof LeverBlock
                    || block instanceof AbstractRedstoneGateBlock
                    || block instanceof NoteBlock
                    || block instanceof CraftingTableBlock
                    || block instanceof AnvilBlock
                    || block instanceof BellBlock
                    || block instanceof DaylightDetectorBlock;
            }
        }
    }

    public static final class DependencyManager {
        private static final int SEARCH_RADIUS = 5;
        private final MinecraftClient mc;
        private final HopperPlacementHandler hopperHandler = new HopperPlacementHandler();
        private BuildScope currentScope;
        private double reachSpare;
        private double feetY = Double.NaN;
        private boolean builderEyes;
        private static final double BUILDER_SPARE = 0.3;
        private static final double REACH_SPARE = 0.6499999999999999;
        private static final double STEADY_SHIFT = 0.02;
        private static final float[][] STEADY_TURNS = new float[][]{{0.5F, 0.0F}, {-0.5F, 0.0F}, {0.0F, 0.5F}, {0.0F, -0.5F}};

        public DependencyManager(MinecraftClient mc) {
            this.mc = mc;
        }

        public PlacementTarget searchForPlaceables(
            World schematicWorld,
            boolean hopperForceFacing,
            boolean fovFilter,
            float fovDegrees,
            double maxYawChange,
            float lastYawDelta,
            BuildScope scope,
            LongPredicate held
        ) {
            if (this.mc.player != null && this.mc.world != null && schematicWorld != null) {
                BlockPos center = this.mc.player.getBlockPos();
                Vec3d eyePos = new Vec3d(this.mc.player.getX(), this.mc.player.getEyeY(), this.mc.player.getZ());
                this.feetY = this.mc.player.getY();
                this.builderEyes = scope != null;
                this.reachSpare = scope != null ? 0.3 : 0.0;
                float currentYaw = this.mc.player.getYaw();
                PlacementTarget best = null;
                double bestScore = Double.MAX_VALUE;

                for (int dx = -5; dx <= 5; dx++) {
                    for (int dy = -5; dy <= 5; dy++) {
                        for (int dz = -5; dz <= 5; dz++) {
                            int x = center.getX() + dx;
                            int y = center.getY() + dy;
                            int z = center.getZ() + dz;
                            BlockPos pos = new BlockPos(x, y, z);
                            if ((scope == null || scope.allows(pos)) && !held.test(pos.asLong())) {
                                BlockState expected = schematicWorld.getBlockState(pos);
                                if (!expected.isAir() && BlockStateUtil.isPrimaryPlacementState(expected) && (scope != null || this.isInRenderLayer(pos))) {
                                    BlockState current = this.mc.world.getBlockState(pos);
                                    boolean secondSlab = StateRules.slabHalf(current, expected);
                                    if ((secondSlab || isReplaceable(current))
                                        && !StateRules.placed(current, expected)
                                        && (secondSlab || !this.mc.player.getBoundingBox().intersects(new Box(pos)))) {
                                        this.currentScope = scope;
                                        PlacementTarget placement = secondSlab
                                            ? this.secondSlab(expected, current, pos, eyePos, scope != null)
                                            : this.possibleToPlace(expected, x, y, z, eyePos, hopperForceFacing, scope != null);
                                        if (placement != null) {
                                            if (fovFilter) {
                                                double fdx = x + 0.5 - eyePos.x;
                                                double fdy = y + 0.5 - eyePos.y;
                                                double fdz = z + 0.5 - eyePos.z;
                                                double distSq = fdx * fdx + fdy * fdy + fdz * fdz;
                                                if (distSq < 1.0E-4) {
                                                    continue;
                                                }

                                                double yawRad = Math.toRadians(currentYaw);
                                                double pitchRad = Math.toRadians(this.mc.player.getPitch());
                                                double lookX = -Math.sin(yawRad) * Math.cos(pitchRad);
                                                double lookY = -Math.sin(pitchRad);
                                                double lookZ = Math.cos(yawRad) * Math.cos(pitchRad);
                                                double dot = (fdx * lookX + fdy * lookY + fdz * lookZ) / Math.sqrt(distSq);
                                                dot = Math.max(-1.0, Math.min(1.0, dot));
                                                double angleDeg = Math.toDegrees(Math.acos(dot));
                                                if (angleDeg > fovDegrees * 0.5) {
                                                    continue;
                                                }
                                            }

                                            double yawDiff = Math.abs(MathHelper.wrapDegrees(placement.yaw() - currentYaw));
                                            if (!(yawDiff > maxYawChange)) {
                                                double dist = eyePos.squaredDistanceTo(new Vec3d(x + 0.5, y + 0.5, z + 0.5));
                                                double score = yawDiff * 2.0 + dist * 0.5;
                                                if (scope != null) {
                                                    score = yawDiff * 0.2 - Math.sqrt(dist) * 20.0 + (y - center.getY() + 5) * scope.lowWeight();
                                                }

                                                if (lastYawDelta != 0.0F) {
                                                    double candidateDelta = MathHelper.wrapDegrees(placement.yaw() - currentYaw);
                                                    if (Math.signum(candidateDelta) == -Math.signum(lastYawDelta) && Math.abs(candidateDelta) > 10.0) {
                                                        score += Math.abs(candidateDelta) * 5.0;
                                                    }
                                                }

                                                if (score < bestScore) {
                                                    bestScore = score;
                                                    best = placement;
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                return best;
            } else {
                return null;
            }
        }

        private PlacementTarget possibleToPlace(BlockState toPlace, int x, int y, int z, Vec3d eyePos, boolean hopperForceFacing, boolean wholeInventory) {
            BlockPos targetPos = new BlockPos(x, y, z);
            boolean skipChestType = this.partnerMissing(toPlace, targetPos);
            int slot = this.findItem(toPlace, wholeInventory);
            if (slot < 0) {
                return null;
            } else {
                for (Direction against : Direction.values()) {
                    BlockPos placeAgainstPos = targetPos.offset(against);
                    BlockState placeAgainstState = this.mc.world.getBlockState(placeAgainstPos);
                    if (!isReplaceable(placeAgainstState) && toPlace.canPlaceAt(this.mc.world, targetPos)) {
                        Direction clickedFace = against.getOpposite();
                        if (!hopperForceFacing || this.hopperHandler.faceCanProduceExpectedFacing(toPlace, clickedFace)) {
                            boolean sneak = !placeAgainstPos.equals(targetPos) && Clicks.usesClick(this.mc.world, placeAgainstPos, this.wholeInventory(slot));
                            boolean visible = PlacementUtil.isFaceVisibleToEye(placeAgainstPos, clickedFace, this.builderEye(eyePos, sneak))
                                || this.builderEyes && !sneak && PlacementUtil.isFaceVisibleToEye(placeAgainstPos, clickedFace, this.builderEye(eyePos, true));
                            if (visible) {
                                VoxelShape shape = placeAgainstState.getOutlineShape(this.mc.world, placeAgainstPos);
                                if (!shape.isEmpty()) {
                                    Box aabb = shape.getBoundingBox();

                                    for (Vec3d multiplier : aabbSideMultipliers(against)) {
                                        double placeX = placeAgainstPos.getX() + aabb.minX * multiplier.x + aabb.maxX * (1.0 - multiplier.x);
                                        double placeY = placeAgainstPos.getY() + aabb.minY * multiplier.y + aabb.maxY * (1.0 - multiplier.y);
                                        double placeZ = placeAgainstPos.getZ() + aabb.minZ * multiplier.z + aabb.maxZ * (1.0 - multiplier.z);
                                        Vec3d cursor = new Vec3d(placeX, placeY, placeZ);
                                        PlacementTarget target = this.tryAim(toPlace, targetPos, placeAgainstPos, clickedFace, cursor, eyePos, slot, skipChestType);
                                        if (target != null) {
                                            return target;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                return null;
            }
        }

        public boolean placeableFrom(BlockState expected, BlockPos pos, Vec3d eyePos, boolean hopperForceFacing) {
            if (this.mc.player != null && this.mc.world != null) {
                BlockState current = this.mc.world.getBlockState(pos);
                this.reachSpare = 0.6499999999999999;
                double wasFeet = this.feetY;
                boolean wasBuilder = this.builderEyes;
                this.feetY = eyePos.y - this.mc.player.getEyeHeight(EntityPose.STANDING);
                this.builderEyes = true;

                boolean var9;
                try {
                    if (StateRules.slabHalf(current, expected)) {
                        return this.secondSlab(expected, current, pos, eyePos, true) != null;
                    }

                    if (!isReplaceable(current) || StateRules.placed(current, expected)) {
                        return false;
                    }

                    var9 = this.possibleToPlace(expected, pos.getX(), pos.getY(), pos.getZ(), eyePos, hopperForceFacing, true) != null;
                } finally {
                    this.reachSpare = 0.0;
                    this.feetY = wasFeet;
                    this.builderEyes = wasBuilder;
                }

                return var9;
            } else {
                return false;
            }
        }

        private boolean partnerMissing(BlockState toPlace, BlockPos targetPos) {
            if (!toPlace.contains(Properties.CHEST_TYPE)) {
                return true;
            } else {
                ChestType type = toPlace.get(Properties.CHEST_TYPE);
                if (type == ChestType.SINGLE) {
                    return true;
                } else {
                    Direction facing = toPlace.get(Properties.HORIZONTAL_FACING);
                    Direction partnerDir = type == ChestType.LEFT ? facing.rotateYClockwise() : facing.rotateYCounterclockwise();
                    BlockState partnerState = this.mc.world.getBlockState(targetPos.offset(partnerDir));
                    return !partnerState.contains(Properties.CHEST_TYPE)
                        || partnerState.get(Properties.CHEST_TYPE) != ChestType.SINGLE
                        || partnerState.get(Properties.HORIZONTAL_FACING) != facing;
                }
            }
        }

        public boolean verify(BlockState desired, BlockPos targetPos, BlockHitResult hit, float yaw, float pitch, int slot, boolean sneaking) {
            return this.mc.player != null && this.mc.world != null && slot >= 0
                ? this.wouldPlace(desired, targetPos, hit, new float[]{yaw, pitch}, slot, this.partnerMissing(desired, targetPos), sneaking)
                : false;
        }

        public String wouldBe(BlockPos targetPos, BlockHitResult hit, float yaw, float pitch, int slot, boolean sneaking) {
            if (this.mc.player != null && this.mc.world != null && slot >= 0) {
                ClientPlayerEntity player = this.mc.player;
                PlayerInput keys = player.input.playerInput;
                ItemStack stack = player.getInventory().getStack(slot);
                if (stack.getItem() instanceof BlockItem blockItem) {
                    float var20 = player.getYaw();
                    float originalPitch = player.getPitch();
                    player.setYaw(yaw);
                    player.setPitch(pitch);
                    player.input.playerInput = new PlayerInput(
                        keys.comp_3159(), keys.comp_3160(), keys.comp_3161(), keys.comp_3162(), keys.comp_3163(), sneaking, keys.comp_3165()
                    );

                    String var21;
                    try {
                        ItemPlacementContext context = new ItemPlacementContext(player, Hand.MAIN_HAND, stack, hit);
                        if (!context.canPlace()) {
                            return "cannot place";
                        }

                        if (context.getBlockPos().equals(targetPos)) {
                            return ((shama.addon.mixin.InvokerBuildersBlockItem)blockItem).shama$getPlacementState(context) + " facing " + context.getHorizontalPlayerFacing();
                        }

                        var21 = "goes to " + context.getBlockPos().toShortString();
                    } catch (Exception var18) {
                        return var18.toString();
                    } finally {
                        player.setYaw(var20);
                        player.setPitch(originalPitch);
                        player.input.playerInput = keys;
                    }

                    return var21;
                } else {
                    return "no block item";
                }
            } else {
                return "?";
            }
        }

        private PlacementTarget secondSlab(BlockState expected, BlockState current, BlockPos pos, Vec3d eyePos, boolean wholeInventory) {
            int slot = this.findItem(expected, wholeInventory);
            if (slot < 0) {
                return null;
            } else {
                boolean bottom = current.get(Properties.SLAB_TYPE) == SlabType.BOTTOM;
                Direction face = bottom ? Direction.UP : Direction.DOWN;
                double faceY = pos.getY() + 0.5;
                if (bottom ? !(eyePos.y <= faceY + 0.05) : !(eyePos.y >= faceY - 0.05)) {
                    for (double[] offset : new double[][]{{0.5, 0.5}, {0.25, 0.5}, {0.75, 0.5}, {0.5, 0.25}, {0.5, 0.75}}) {
                        Vec3d cursor = new Vec3d(pos.getX() + offset[0], faceY, pos.getZ() + offset[1]);
                        PlacementTarget target = this.tryAim(expected, pos, pos, face, cursor, eyePos, slot, true);
                        if (target != null) {
                            return target;
                        }
                    }

                    return null;
                } else {
                    return null;
                }
            }
        }

        private PlacementTarget tryAim(
            BlockState toPlace, BlockPos targetPos, BlockPos againstPos, Direction clickedFace, Vec3d cursor, Vec3d eyePos, int slot, boolean skipChestType
        ) {
            boolean supportSneak = !againstPos.equals(targetPos) && Clicks.usesClick(this.mc.world, againstPos, this.wholeInventory(slot));
            PlacementTarget target = this.aimWith(toPlace, targetPos, againstPos, clickedFace, cursor, eyePos, slot, skipChestType, supportSneak, false);
            if (target != null) {
                return target;
            } else {
                return supportSneak || !(toPlace.getBlock() instanceof ChestBlock) && !this.builderEyes
                    ? null
                    : this.aimWith(toPlace, targetPos, againstPos, clickedFace, cursor, eyePos, slot, skipChestType, true, true);
            }
        }

        private PlacementTarget aimWith(
            BlockState toPlace,
            BlockPos targetPos,
            BlockPos againstPos,
            Direction clickedFace,
            Vec3d cursor,
            Vec3d eyePos,
            int slot,
            boolean skipChestType,
            boolean sneaking,
            boolean sneakFlag
        ) {
            Vec3d eye = this.builderEye(eyePos, sneaking);
            float[] rot = PlacementUtil.calcRotation(eye, cursor);
            double reach = this.mc.player.getBlockInteractionRange() - this.reachSpare;
            BlockHitResult result = PlacementUtil.rayTraceFrom(this.mc.player, eye, rot[0], rot[1], reach);
            if (result == null || result.getType() != HitResult.Type.BLOCK) {
                return null;
            } else if (!result.getBlockPos().equals(againstPos) || result.getSide() != clickedFace) {
                return null;
            } else if (!this.wouldPlace(toPlace, targetPos, result, rot, slot, skipChestType, sneaking)) {
                return null;
            } else {
                return !this.steady(toPlace, targetPos, result, rot, slot, skipChestType, sneaking)
                    ? null
                    : new PlacementTarget(targetPos, againstPos, clickedFace, clickedFace, slot, rot[0], rot[1], 0, result.getPos(), sneakFlag);
            }
        }

        private boolean steady(BlockState toPlace, BlockPos targetPos, BlockHitResult result, float[] rot, int slot, boolean skipChestType, boolean sneaking) {
            Vec3d at = result.getPos();
            Direction face = result.getSide();

            for (Direction side : Direction.values()) {
                if (side.getAxis() != face.getAxis()) {
                    Vec3d moved = at.add(side.getOffsetX() * 0.02, side.getOffsetY() * 0.02, side.getOffsetZ() * 0.02);
                    BlockHitResult nudged = new BlockHitResult(moved, face, result.getBlockPos(), result.isInsideBlock());
                    if (!this.wouldPlace(toPlace, targetPos, nudged, rot, slot, skipChestType, sneaking)) {
                        return false;
                    }
                }
            }

            for (float[] turn : STEADY_TURNS) {
                if (!this.wouldPlace(toPlace, targetPos, result, new float[]{rot[0] + turn[0], rot[1] + turn[1]}, slot, skipChestType, sneaking)) {
                    return false;
                }
            }

            return true;
        }

        private Vec3d builderEye(Vec3d eyePos, boolean sneaking) {
            return this.builderEyes && !Double.isNaN(this.feetY)
                ? new Vec3d(eyePos.x, this.feetY + this.mc.player.getEyeHeight(sneaking ? EntityPose.CROUCHING : EntityPose.STANDING), eyePos.z)
                : eyePos;
        }

        private int findItem(BlockState desired, boolean wholeInventory) {
            Item required = BlockStateUtil.requiredItem(desired);
            if (required != null && required instanceof BlockItem && this.mc.player != null) {
                PlayerInventory inventory = this.mc.player.getInventory();
                int end = wholeInventory ? 36 : 9;

                for (int i = 0; i < end; i++) {
                    if (inventory.getStack(i).isOf(required)) {
                        return i;
                    }
                }

                return -1;
            } else {
                return -1;
            }
        }

        private boolean wholeInventory(int slot) {
            return slot >= 9 || this.currentScope != null;
        }

        private boolean wouldPlace(BlockState desired, BlockPos targetPos, BlockHitResult result, float[] rot, int slot, boolean skipChestType, boolean sneaking) {
            ClientPlayerEntity player = this.mc.player;
            PlayerInput keys = player.input.playerInput;
            ItemStack stack = player.getInventory().getStack(slot);
            if (stack.getItem() instanceof BlockItem blockItem) {
                float var25 = player.getYaw();
                float originalPitch = player.getPitch();
                float delta = MathHelper.wrapDegrees(rot[0] - var25);
                player.setYaw(var25 + delta);
                player.setPitch(rot[1]);
                player.input.playerInput = new PlayerInput(
                    keys.comp_3159(), keys.comp_3160(), keys.comp_3161(), keys.comp_3162(), keys.comp_3163(), sneaking, keys.comp_3165()
                );

                boolean var19;
                try {
                    ItemPlacementContext context = new ItemPlacementContext(player, Hand.MAIN_HAND, stack, result);
                    if (!context.canPlace() || !context.getBlockPos().equals(targetPos)) {
                        return false;
                    }

                    BlockState wouldBe = ((shama.addon.mixin.InvokerBuildersBlockItem)blockItem).shama$getPlacementState(context);
                    if (wouldBe == null) {
                        return false;
                    }

                    if (!(desired.getBlock() instanceof ChestBlock) || !(wouldBe.getBlock() instanceof ChestBlock)) {
                        return StateRules.wouldFit(wouldBe, desired, false);
                    }

                    ChestType want = desired.get(Properties.CHEST_TYPE);
                    ChestType got = wouldBe.get(Properties.CHEST_TYPE);
                    if (got != want && (got != ChestType.SINGLE || !skipChestType)) {
                        return false;
                    }

                    var19 = StateRules.wouldFit(wouldBe, desired, true);
                } catch (Exception var23) {
                    return false;
                } finally {
                    player.setYaw(var25);
                    player.setPitch(originalPitch);
                    player.input.playerInput = keys;
                }

                return var19;
            } else {
                return false;
            }
        }

        private static Vec3d[] aabbSideMultipliers(Direction dir) {
            return switch (dir) {
                case DOWN -> new Vec3d[]{
                    new Vec3d(0.5, 0.0, 0.5),
                    new Vec3d(0.1, 0.0, 0.5),
                    new Vec3d(0.9, 0.0, 0.5),
                    new Vec3d(0.5, 0.0, 0.1),
                    new Vec3d(0.5, 0.0, 0.9),
                    new Vec3d(0.03, 0.0, 0.5),
                    new Vec3d(0.97, 0.0, 0.5),
                    new Vec3d(0.5, 0.0, 0.03),
                    new Vec3d(0.5, 0.0, 0.97),
                    new Vec3d(0.25, 0.0, 0.25),
                    new Vec3d(0.75, 0.0, 0.25),
                    new Vec3d(0.25, 0.0, 0.75),
                    new Vec3d(0.75, 0.0, 0.75)
                };
                case UP -> new Vec3d[]{
                    new Vec3d(0.5, 1.0, 0.5),
                    new Vec3d(0.1, 1.0, 0.5),
                    new Vec3d(0.9, 1.0, 0.5),
                    new Vec3d(0.5, 1.0, 0.1),
                    new Vec3d(0.5, 1.0, 0.9),
                    new Vec3d(0.25, 1.0, 0.25),
                    new Vec3d(0.75, 1.0, 0.25),
                    new Vec3d(0.25, 1.0, 0.75),
                    new Vec3d(0.75, 1.0, 0.75)
                };
                default -> {
                    double x = dir.getOffsetX() == 0 ? 0.5 : (1 + dir.getOffsetX()) / 2.0;
                    double z = dir.getOffsetZ() == 0 ? 0.5 : (1 + dir.getOffsetZ()) / 2.0;
                    yield new Vec3d[]{
                        new Vec3d(x, 0.5, z),
                        new Vec3d(x, 0.25, z),
                        new Vec3d(x, 0.75, z),
                        new Vec3d(dir.getOffsetX() == 0 ? 0.15 : x, 0.5, dir.getOffsetZ() == 0 ? 0.15 : z),
                        new Vec3d(dir.getOffsetX() == 0 ? 0.85 : x, 0.5, dir.getOffsetZ() == 0 ? 0.85 : z)
                    };
                }
            };
        }

        private static boolean isReplaceable(BlockState state) {
            if (state.isAir()) {
                return true;
            } else {
                Block block = state.getBlock();
                if (block instanceof FluidBlock) {
                    return true;
                } else if (block instanceof CropBlock && state.contains(CropBlock.AGE) && state.get(CropBlock.AGE) == 7) {
                    return true;
                } else {
                    return !(block instanceof FireBlock) && !(block instanceof ChorusFlowerBlock) ? state.isReplaceable() : true;
                }
            }
        }

        private boolean isInRenderLayer(BlockPos pos) {
            try {
                return Litematica.inRenderLayer(pos);
            } catch (Exception var3) {
                return true;
            }
        }
    }

    public record PlacementConfig(
        boolean allBlocks,
        boolean rotationSpoof,
        double maxYawChange,
        InventoryPickSourceMode inventoryPickSource,
        boolean schematicOnly,
        int tickDelay,
        boolean schematicAura,
        double auraRange,
        boolean hopperForceFacing,
        boolean baritoneWalk,
        boolean debug,
        boolean fovFilter,
        double fovDegrees
    ) {
    }

    @FunctionalInterface
    public interface PlacementListener {
        public void feedback(String var1, String var2, int var3);
    }

    public static final class PlacementManager {
        private static final int ACK_TIMEOUT_TICKS = 40;
        private static final int MAX_SLOWDOWN = 20;
        private static final int MAX_RETRIES = 2;
        private static final int FAIL_BLOCK_TICKS = 20;
        private static final int FAILS_BEFORE_HOLD = 3;
        private static final int MAX_HOLD_TICKS = 600;
        private static final float TURN_STEP = 20.0F;
        private static final float TURN_EASE = 0.42F;
        private static final float TURN_SNAP = 1.0F;
        private static final int NO_CANDIDATE_COOLDOWN = 0;
        private static final int SNEAK_WAIT_TICKS = 20;
        private static final int SHIFT_STEADY_TICKS = 1;
        private final MinecraftClient mc;
        private final SchematicManager schematicManager;
        private final InventoryManager inventoryManager;
        private final DependencyManager dependencyManager;
        private final ServerAckManager ackManager;
        private final PlacementListener listener;
        private final Map<Long, Long> blockedUntil = new HashMap<>();
        private final Map<Long, Long> recentlyPlaced = new HashMap<>();
        private final Map<Long, Integer> failsAt = new HashMap<>();
        private boolean reaimed;
        private boolean turning;
        private float turnYaw;
        private float turnPitch;
        private final Random hand = new Random();
        private PlacementState state = PlacementState.IDLE;
        private SchematicTarget target;
        private InventoryPickResult inventoryPick;
        private PlacementTarget placementTarget;
        private ServerAckManager.Result ackResult = ServerAckManager.Result.IDLE;
        private int slowdown;
        private int goodInRow;
        private int refusedCount;
        private long tick;
        private int retry;
        private BlockPos lastNavTarget;
        private long noCandidateUntil;
        private long lastPlacementTick = -1L;
        private float lastYawDelta = 0.0F;
        private int rotationTicksRemaining = 0;
        private float lastSentPitch = Float.NaN;
        private BuildScope scope;
        private PlacementManager.Outcome outcome;
        private Hand placeHand = Hand.MAIN_HAND;
        private long placedCount;
        private long lastTargetTick = Long.MIN_VALUE;
        private int sneakWait;
        private boolean sneakPressed;
        private boolean lastShift;
        private int shiftSteady;
        private long lastPreTick;

        public PlacementManager(MinecraftClient mc, PlacementListener listener) {
            this.mc = mc;
            this.listener = listener;
            this.schematicManager = new SchematicManager(mc);
            this.inventoryManager = new InventoryManager(mc);
            this.dependencyManager = new DependencyManager(mc);
            this.ackManager = new ServerAckManager();
        }

        public void start() {
            this.reset();
            this.state = PlacementState.FIND_TARGET;
        }

        public void setOutcome(PlacementManager.Outcome outcome) {
            this.outcome = outcome;
        }

        public void setScope(BuildScope scope) {
            if (this.scope != null && scope == null || this.scope == null && scope != null) {
                this.schematicManager.invalidate();
            }

            this.scope = scope;
        }

        public long placedCount() {
            return this.placedCount;
        }

        public int refusedCount() {
            return this.refusedCount;
        }

        public boolean placeableFrom(BlockState expected, BlockPos pos, Vec3d eye) {
            return this.dependencyManager.placeableFrom(expected, pos, eye, true);
        }

        public String debugState(BlockPos pos) {
            return "state="
                + this.state
                + " scopeAllows="
                + (this.scope == null ? "noscope" : this.scope.allows(pos))
                + " blocked="
                + this.blockedUntil.containsKey(pos.asLong())
                + " recent="
                + this.recentlyPlaced.containsKey(pos.asLong())
                + " noCand="
                + (this.noCandidateUntil - this.tick)
                + " lastTarget="
                + this.ticksWithoutTarget()
                + " target="
                + (this.target == null ? "-" : this.target.pos().toShortString())
                + " sincePre="
                + (this.tick - this.lastPreTick)
                + " searchNow="
                + describe(
                    this.schematicManager.getSchematicWorld() == null
                        ? null
                        : this.dependencyManager
                            .searchForPlaceables(
                                this.schematicManager.getSchematicWorld(), true, false, 360.0F, 180.0, 0.0F, this.scope, this.blockedUntil::containsKey
                            )
                );
        }

        private static String describe(PlacementTarget found) {
            return found == null ? "none" : found.targetPos().toShortString();
        }

        public long ticksWithoutTarget() {
            return this.lastTargetTick == Long.MIN_VALUE ? Long.MAX_VALUE : this.tick - this.lastTargetTick;
        }

        public void abort() {
            this.failCurrent();
        }

        public boolean busy() {
            return this.state == PlacementState.CALCULATE_ROTATION
                || this.state == PlacementState.WAIT_ROTATION
                || this.state == PlacementState.EXECUTE_PLACE
                || this.state == PlacementState.WAIT_ACK;
        }

        public void tickPre(PlacementConfig config) {
            if (this.mc.player != null && this.mc.world != null && this.mc.interactionManager != null) {
                this.lastPreTick = this.tick;
                if (this.state == PlacementState.IDLE || this.state == PlacementState.FIND_TARGET) {
                    if (this.lastPlacementTick >= 0L && this.tick - this.lastPlacementTick <= config.tickDelay() + this.slowdown) {
                        this.state = PlacementState.FIND_TARGET;
                        return;
                    }

                    this.resolve(config);
                }

                if (this.state == PlacementState.CALCULATE_ROTATION) {
                    this.prepareRotation(config);
                }

                if (this.state == PlacementState.EXECUTE_PLACE) {
                    this.lastPlacementTick = this.tick;
                    this.executePlace(config);
                }
            }
        }

        public void reset() {
            this.releaseSneak();
            this.state = PlacementState.IDLE;
            this.target = null;
            this.inventoryPick = null;
            this.placementTarget = null;
            this.ackResult = ServerAckManager.Result.IDLE;
            this.retry = 0;
            this.recentlyPlaced.clear();
            this.blockedUntil.clear();
            this.failsAt.clear();
            this.reaimed = false;
            this.turning = false;
            this.ackManager.clear();
            this.inventoryManager.reset();
            this.schematicManager.clear();
            this.lastNavTarget = null;
            this.noCandidateUntil = 0L;
            this.lastYawDelta = 0.0F;
            this.rotationTicksRemaining = 0;
            this.lastSentPitch = Float.NaN;
            this.slowdown = 0;
            this.goodInRow = 0;
            this.refusedCount = 0;
        }

        public void tick(PlacementConfig config) {
            this.tick++;
            if (this.mc.player != null) {
                boolean shift = this.mc.player.isSneaking();
                this.shiftSteady = shift == this.lastShift ? this.shiftSteady + 1 : 0;
                this.lastShift = shift;
            }

            this.blockedUntil.entrySet().removeIf(entry -> entry.getValue() <= this.tick);
            this.recentlyPlaced.entrySet().removeIf(entry -> entry.getValue() <= this.tick);
            if (this.mc.player != null && this.mc.world != null && this.mc.interactionManager != null) {
                if (this.state == PlacementState.WAIT_ROTATION && this.turning) {
                    if (this.mc.player != null && this.turnTowards(this.mc.player)) {
                        this.turning = false;
                        this.rotationTicksRemaining = 1;
                    }
                } else if (this.state == PlacementState.WAIT_ROTATION) {
                    if (this.rotationTicksRemaining > 0) {
                        this.rotationTicksRemaining--;
                    } else {
                        this.state = PlacementState.EXECUTE_PLACE;
                    }
                }

                if (this.mc.currentScreen == null || this.state == PlacementState.WAIT_ACK) {
                    if (this.state == PlacementState.WAIT_ACK) {
                        this.waitForAck(config);
                    }
                }
            } else {
                this.softReset();
            }
        }

        private void resolve(PlacementConfig config) {
            if (!this.schematicManager.hasActiveSchematic()) {
                if (this.state != PlacementState.FIND_TARGET) {
                    this.state = PlacementState.FIND_TARGET;
                    this.listener.feedback("no-schematic", "No active Litematica schematic", 100);
                }
            } else if (this.tick >= this.noCandidateUntil) {
                World schematicWorld = this.schematicManager.getSchematicWorld();
                if (schematicWorld == null) {
                    this.state = PlacementState.FIND_TARGET;
                } else {
                    this.placementTarget = this.dependencyManager
                        .searchForPlaceables(
                            schematicWorld,
                            config.hopperForceFacing(),
                            config.fovFilter(),
                            (float)config.fovDegrees(),
                            config.maxYawChange(),
                            this.lastYawDelta,
                            this.scope,
                            this.blockedUntil::containsKey
                        );
                    if (this.placementTarget == null) {
                        if (!config.schematicOnly()) {
                            boolean hasWrong = this.schematicManager
                                .getTargets(this.tick, config.auraRange(), config.schematicAura(), config.allBlocks())
                                .stream()
                                .anyMatch(c -> c.status() == TargetStatus.WRONG);
                            if (hasWrong) {
                                this.listener.feedback("wrong-safe-skip", "Wrong blocks detected; automatic breaking is disabled for safety", 100);
                            }
                        }

                        this.noCandidateUntil = this.tick + 0L;
                        if (this.scope == null && config.baritoneWalk() && BaritoneCompat.isAvailable()) {
                            SchematicTarget navTarget = this.schematicManager.nearestMissingForNavigation(this.tick, config.allBlocks());
                            if (navTarget != null) {
                                BlockPos navPos = navTarget.pos();
                                if (!navPos.equals(this.lastNavTarget)) {
                                    this.lastNavTarget = navPos;
                                    int walkRange = Math.max(1, (int)config.auraRange() - 1);
                                    BaritoneCompat.goNear(navPos, walkRange);
                                    this.listener.feedback("baritone-nav", "Walking to " + navPos.toShortString(), 40);
                                }
                            } else if (this.lastNavTarget != null) {
                                BaritoneCompat.cancel();
                                this.lastNavTarget = null;
                            }
                        }

                        this.state = PlacementState.FIND_TARGET;
                    } else {
                        this.lastTargetTick = this.tick;
                        if (this.lastNavTarget != null) {
                            BaritoneCompat.cancel();
                            this.lastNavTarget = null;
                        }

                        BlockPos targetPos = this.placementTarget.targetPos();
                        BlockState expected = schematicWorld.getBlockState(targetPos);
                        BlockState actual = this.mc.world.getBlockState(targetPos);
                        TargetStatus status = BlockStateUtil.classify(expected, actual);
                        this.target = new SchematicTarget(
                            targetPos, SchematicBlockState.of(expected), actual, status, targetPos.toCenterPos().squaredDistanceTo(this.mc.player.getEyePos())
                        );
                        Item required = BlockStateUtil.requiredItem(this.target.expected().state());
                        if (required == null) {
                            this.listener
                                .feedback("unsupported-" + this.target.expected().blockId(), "No placeable item for: " + this.target.expected().blockId(), 100);
                            this.blockedUntil.put(this.target.pos().asLong(), this.tick + 1L);
                            this.schematicManager.invalidate();
                            this.target = null;
                            this.placementTarget = null;
                            this.state = PlacementState.FIND_TARGET;
                        } else {
                            this.inventoryPick = this.inventoryManager.prepare(config.inventoryPickSource(), required, this.tick, this.scope != null);
                            if (this.inventoryPick.status() != InventoryPickResult.Status.WAITING) {
                                if (this.inventoryPick.status() == InventoryPickResult.Status.MISSING) {
                                    this.listener
                                        .feedback("missing-item-" + Registries.ITEM.getId(required), "Missing item: " + Registries.ITEM.getId(required), 100);
                                    this.blockedUntil.put(this.target.pos().asLong(), this.tick + 1L);
                                    this.schematicManager.invalidate();
                                    this.target = null;
                                    this.inventoryPick = null;
                                    this.placementTarget = null;
                                    this.state = PlacementState.FIND_TARGET;
                                } else {
                                    this.placeHand = Hand.MAIN_HAND;
                                    if (this.scope != null) {
                                        if (this.inventoryPick.hand() == Hand.OFF_HAND) {
                                            this.placeHand = Hand.OFF_HAND;
                                        } else {
                                            if (this.inventoryPick.slot() < 0 || this.inventoryPick.slot() >= 9) {
                                                this.state = PlacementState.FIND_TARGET;
                                                return;
                                            }

                                            this.placementTarget = withSlot(this.placementTarget, this.inventoryPick.slot());
                                        }
                                    }

                                    this.debug(config, "target-selected");
                                    this.state = PlacementState.CALCULATE_ROTATION;
                                }
                            }
                        }
                    }
                }
            }
        }

        private void prepareRotation(PlacementConfig config) {
            if (this.mc.player != null && this.placementTarget != null && this.mc.interactionManager != null) {
                ClientPlayerEntity player = this.mc.player;
                boolean needsSneak = Clicks.usesClick(this.mc.world, this.placementTarget.neighborPos(), this.scope != null) || this.placementTarget.sneak();
                if (this.scope != null) {
                    this.mc.options.sneakKey.setPressed(needsSneak);
                    this.sneakPressed = needsSneak;
                    if (player.isSneaking() != needsSneak || this.shiftSteady < 1) {
                        if (++this.sneakWait > 20) {
                            if (Boolean.getBoolean("easyplace.builder.debug")) {
                                EasyPlace.LOG
                                    .info(
                                        "[builder] sneak never settled: want {} shift {} key {} steady {} target {}",
                                        new Object[]{
                                            needsSneak,
                                            player.isSneaking(),
                                            this.mc.options.sneakKey.isPressed(),
                                            this.shiftSteady,
                                            this.placementTarget.targetPos().toShortString()
                                        }
                                    );
                            }

                            this.failCurrent();
                        }

                        return;
                    }
                } else if (needsSneak && !player.isSneaking()) {
                    return;
                }

                this.sneakWait = 0;
                if (this.placeHand == Hand.MAIN_HAND && player.getInventory().getSelectedSlot() != this.placementTarget.hotbarSlot()) {
                    player.getInventory().setSelectedSlot(this.placementTarget.hotbarSlot());
                }

                if (config.rotationSpoof()) {
                    this.zeroMouseDeltas();
                    float targetYaw = this.placementTarget.yaw();
                    float targetPitch = this.placementTarget.pitch();
                    float currentYaw = player.getYaw();
                    float deltaYaw = MathHelper.wrapDegrees(targetYaw - currentYaw);
                    float newYaw = currentYaw + deltaYaw;
                    float pitchDelta = Math.abs(targetPitch - (Float.isNaN(this.lastSentPitch) ? player.getPitch() : this.lastSentPitch));
                    float absDeltaYaw = Math.abs(deltaYaw);
                    this.rotationTicksRemaining = !(pitchDelta > 15.0F) && !(absDeltaYaw > 45.0F) ? 0 : 1;
                    this.lastYawDelta = deltaYaw;
                    if (this.scope != null) {
                        this.startTurn(targetYaw, targetPitch);
                        return;
                    }

                    this.lastSentPitch = targetPitch;
                    player.setYaw(newYaw);
                    player.setPitch(targetPitch);
                    this.state = PlacementState.WAIT_ROTATION;
                } else {
                    this.state = PlacementState.EXECUTE_PLACE;
                }

                this.debug(config, "rotation-prepared");
            } else {
                this.failCurrent();
            }
        }

        private void startTurn(float yaw, float pitch) {
            this.turnYaw = yaw;
            this.turnPitch = pitch;
            this.turning = true;
            this.state = PlacementState.WAIT_ROTATION;
        }

        private boolean turnTowards(ClientPlayerEntity player) {
            this.zeroMouseDeltas();
            float yawLeft = MathHelper.wrapDegrees(this.turnYaw - player.getYaw());
            float pitchLeft = this.turnPitch - player.getPitch();
            if (Math.abs(yawLeft) < 1.0F && Math.abs(pitchLeft) < 1.0F) {
                player.setYaw(player.getYaw() + yawLeft);
                player.setPitch(this.turnPitch);
                this.lastSentPitch = this.turnPitch;
                return true;
            } else {
                float ease = 0.42F * (0.85F + this.hand.nextFloat() * 0.3F);
                float yawStep = Math.abs(yawLeft) < 1.0F ? yawLeft : MathHelper.clamp(yawLeft * ease, -20.0F, 20.0F);
                float pitchStep = Math.abs(pitchLeft) < 1.0F ? pitchLeft : MathHelper.clamp(pitchLeft * ease, -20.0F, 20.0F);
                player.setYaw(player.getYaw() + yawStep);
                player.setPitch(MathHelper.clamp(player.getPitch() + pitchStep, -90.0F, 90.0F));
                return false;
            }
        }

        private void zeroMouseDeltas() {
            if (this.mc.mouse != null) {
                AccessorMouseHandler mouse = (AccessorMouseHandler)this.mc.mouse;
                mouse.shama$setAccumulatedDX(0.0);
                mouse.shama$setAccumulatedDY(0.0);
            }
        }

        private void executePlace(PlacementConfig config) {
            if (this.mc.player != null && this.placementTarget != null && this.mc.interactionManager != null) {
                ClientPlayerEntity player = this.mc.player;
                if (player.getBoundingBox().intersects(new Box(this.placementTarget.targetPos()))) {
                    this.traceFail("body in the cell");
                    this.failCurrent();
                    this.noCandidateUntil = this.tick + 2L;
                } else {
                    double reach = player.getBlockInteractionRange();
                    BlockHitResult hit = PlacementUtil.rayTraceTowards(player, player.getYaw(), player.getPitch(), reach);
                    if (hit != null
                        && hit.getType() == HitResult.Type.BLOCK
                        && hit.getBlockPos().equals(this.placementTarget.neighborPos())
                        && hit.getSide() == this.placementTarget.clickedFace()) {
                        if (this.scope == null
                            || this.placeHand != Hand.MAIN_HAND
                            || this.target == null
                            || this.dependencyManager
                                .verify(
                                    this.target.expected().state(),
                                    this.placementTarget.targetPos(),
                                    hit,
                                    player.getYaw(),
                                    player.getPitch(),
                                    player.getInventory().getSelectedSlot(),
                                    player.isSneaking()
                                )) {
                            BlockState before = this.mc.world.getBlockState(this.placementTarget.targetPos());
                            ActionResult placementResult = this.mc.interactionManager.interactBlock(player, this.placeHand, hit);
                            if (Boolean.getBoolean("easyplace.builder.debug")
                                && this.target != null
                                && this.target.expected().state().getBlock() instanceof ChestBlock) {
                                EasyPlace.LOG
                                    .info(
                                        "[builder] chest at {} want {} got {} (was {}) shift={} sneakFlag={} against {} face {}",
                                        new Object[]{
                                            this.placementTarget.targetPos().toShortString(),
                                            this.target.expected().state(),
                                            this.mc.world.getBlockState(this.placementTarget.targetPos()),
                                            before,
                                            player.isSneaking(),
                                            this.placementTarget.sneak(),
                                            this.placementTarget.neighborPos().toShortString(),
                                            hit.getSide()
                                        }
                                    );
                            }

                            this.releaseSneak();
                            if (placementResult.isAccepted()) {
                                player.swingHand(this.placeHand);
                                this.ackManager
                                    .begin(
                                        this.target,
                                        this.tick,
                                        40,
                                        this.retry,
                                        BlockAcks.lastSent(this.mc.world),
                                        this.mc.world.getBlockState(this.placementTarget.targetPos())
                                    );
                                this.ackResult = ServerAckManager.Result.WAITING;
                                this.state = PlacementState.WAIT_ACK;
                                this.debug(config, "placement-sent");
                            } else {
                                this.traceFail("use rejected: " + placementResult);
                                this.debug(config, "placement-rejected");
                                this.failCurrent();
                                this.noCandidateUntil = this.tick + 2L;
                            }
                        } else if (!this.reaimed && this.placementTarget.hitCursor() != null) {
                            this.reaimed = true;
                            float[] rot = PlacementUtil.calcRotation(PlacementUtil.getEyePos(player), this.placementTarget.hitCursor());
                            if (this.scope != null) {
                                this.startTurn(rot[0], rot[1]);
                            } else {
                                this.zeroMouseDeltas();
                                player.setYaw(player.getYaw() + MathHelper.wrapDegrees(rot[0] - player.getYaw()));
                                player.setPitch(rot[1]);
                                this.lastSentPitch = rot[1];
                                this.rotationTicksRemaining = 0;
                                this.state = PlacementState.WAIT_ROTATION;
                            }
                        } else {
                            this.traceFail(
                                "would not come out right, holding "
                                    + player.getInventory().getStack(player.getInventory().getSelectedSlot())
                                    + " shift "
                                    + player.isSneaking()
                                    + " face "
                                    + hit.getSide()
                                    + " hit "
                                    + hit.getPos()
                                    + " planned "
                                    + this.placementTarget.hitCursor()
                                    + " eye "
                                    + PlacementUtil.getEyePos(player)
                                    + " yaw "
                                    + player.getYaw()
                                    + " pitch "
                                    + player.getPitch()
                                    + " got "
                                    + this.dependencyManager
                                        .wouldBe(
                                            this.placementTarget.targetPos(),
                                            hit,
                                            player.getYaw(),
                                            player.getPitch(),
                                            player.getInventory().getSelectedSlot(),
                                            player.isSneaking()
                                        )
                            );
                            this.failCurrent();
                            this.noCandidateUntil = this.tick + 1L;
                        }
                    } else {
                        Vec3d eyePos = PlacementUtil.getEyePos(player);
                        if (!PlacementUtil.isFaceVisibleToEye(this.placementTarget.neighborPos(), this.placementTarget.clickedFace(), eyePos)) {
                            this.traceFail("face not visible any more");
                            this.failCurrent();
                            this.noCandidateUntil = this.tick + 1L;
                        } else {
                            Vec3d targetCursor = this.placementTarget.hitCursor() != null
                                ? this.placementTarget.hitCursor()
                                : PlacementUtil.faceCenterCursor(this.placementTarget.neighborPos(), this.placementTarget.clickedFace());
                            float[] newRot = PlacementUtil.calcRotation(eyePos, targetCursor);
                            BlockHitResult recheck = PlacementUtil.rayTraceTowards(player, newRot[0], newRot[1], reach);
                            if (recheck != null
                                && recheck.getType() == HitResult.Type.BLOCK
                                && recheck.getBlockPos().equals(this.placementTarget.neighborPos())
                                && recheck.getSide() == this.placementTarget.clickedFace()) {
                                if (this.scope != null) {
                                    this.startTurn(newRot[0], newRot[1]);
                                } else {
                                    this.zeroMouseDeltas();
                                    float deltaYaw = MathHelper.wrapDegrees(newRot[0] - player.getYaw());
                                    player.setYaw(player.getYaw() + deltaYaw);
                                    player.setPitch(newRot[1]);
                                    this.lastSentPitch = newRot[1];
                                    this.rotationTicksRemaining = 0;
                                    this.state = PlacementState.WAIT_ROTATION;
                                }
                            } else {
                                this.traceFail("aim hits " + (recheck == null ? "nothing" : recheck.getBlockPos().toShortString() + " " + recheck.getSide()));
                                this.failCurrent();
                                this.noCandidateUntil = this.tick + 1L;
                            }
                        }
                    }
                }
            } else {
                this.failCurrent();
            }
        }

        private void waitForAck(PlacementConfig config) {
            this.ackResult = this.ackManager.poll(this.mc.world, this.tick);
            if (this.ackResult != ServerAckManager.Result.WAITING) {
                if (this.ackResult == ServerAckManager.Result.CONFIRMED) {
                    if (this.slowdown > 0 && ++this.goodInRow >= 10) {
                        this.slowdown--;
                        this.goodInRow = 0;
                    }

                    this.listener.feedback("confirmed-" + this.target.pos().asLong(), "Placement confirmed: " + this.target.pos().toShortString(), 1);
                    this.debug(config, "confirmed");
                    this.recentlyPlaced.put(this.target.pos().asLong(), this.tick + 1L);
                    this.failsAt.remove(this.target.pos().asLong());
                    this.reaimed = false;
                    this.placedCount++;
                    if (this.outcome != null) {
                        this.outcome.placed(this.target.pos());
                    }

                    this.schematicManager.invalidate();
                    this.target = null;
                    this.inventoryPick = null;
                    this.placementTarget = null;
                    this.ackResult = ServerAckManager.Result.IDLE;
                    this.retry = 0;
                    this.ackManager.clear();
                    this.inventoryManager.reset();
                    this.state = PlacementState.FIND_TARGET;
                } else {
                    this.goodInRow = 0;
                    this.slowdown = Math.min(20, this.slowdown + 3);
                    this.refusedCount++;
                    if (Boolean.getBoolean("easyplace.builder.debug")) {
                        EasyPlace.LOG
                            .info(
                                "[builder] server {} the block at {}, slowing to {} extra ticks",
                                new Object[]{
                                    this.ackResult == ServerAckManager.Result.REFUSED ? "refused" : "never answered",
                                    this.target.pos().toShortString(),
                                    this.slowdown
                                }
                            );
                    }

                    if (this.retry < 2) {
                        this.retry++;
                        this.ackManager.clear();
                        this.placementTarget = null;
                        this.state = PlacementState.CALCULATE_ROTATION;
                        this.listener.feedback("retry-" + this.target.pos().asLong(), "Placement ACK timeout; retry " + this.retry + "/2", 10);
                        this.debug(config, "ack-timeout-retry");
                    } else {
                        this.failCurrent();
                    }
                }
            }
        }

        private static PlacementTarget withSlot(PlacementTarget target, int slot) {
            return target.hotbarSlot() == slot
                ? target
                : new PlacementTarget(
                    target.targetPos(),
                    target.neighborPos(),
                    target.placeSide(),
                    target.clickedFace(),
                    slot,
                    target.yaw(),
                    target.pitch(),
                    target.score(),
                    target.hitCursor(),
                    target.sneak()
                );
        }

        private void traceFail(String why) {
            if (Boolean.getBoolean("easyplace.builder.debug") && this.placementTarget != null) {
                EasyPlace.LOG
                    .info(
                        "[builder] place fail {} {}: {}",
                        new Object[]{this.placementTarget.targetPos().toShortString(), this.target == null ? "?" : this.target.expected().state(), why}
                    );
            }
        }

        private void releaseSneak() {
            if (this.sneakPressed) {
                this.sneakPressed = false;
                this.sneakWait = 0;
                this.mc.options.sneakKey.setPressed(false);
            }
        }

        private void failCurrent() {
            this.releaseSneak();
            if (this.target != null) {
                long key = this.target.pos().asLong();
                int fails = this.failsAt.merge(key, 1, Integer::sum);
                if (fails >= 3) {
                    this.blockedUntil.put(key, this.tick + Math.min(600, 20 << Math.min(5, fails - 3)));
                }

                if (this.outcome != null) {
                    this.outcome.failed(this.target.pos());
                }
            }

            this.reaimed = false;
            this.turning = false;
            this.schematicManager.invalidate();
            this.target = null;
            this.inventoryPick = null;
            this.placementTarget = null;
            this.ackResult = ServerAckManager.Result.IDLE;
            this.retry = 0;
            this.ackManager.clear();
            this.inventoryManager.reset();
            this.state = PlacementState.FIND_TARGET;
        }

        private void softReset() {
            this.releaseSneak();
            this.reaimed = false;
            this.turning = false;
            this.state = PlacementState.FIND_TARGET;
            this.target = null;
            this.ackManager.clear();
            this.inventoryManager.reset();
            this.schematicManager.clear();
        }

        private void debug(PlacementConfig config, String event) {
            if (config.debug()) {
                float yaw = this.placementTarget != null ? this.placementTarget.yaw() : Float.NaN;
                float pitch = this.placementTarget != null ? this.placementTarget.pitch() : Float.NaN;
                EasyPlaceDebug.log(event, this.state, this.placementTarget, new float[]{yaw, pitch}, this.ackResult, this.retry);
            }
        }

        public PlacementState getState() {
            return this.state;
        }
        public interface Outcome {
            public void placed(BlockPos var1);

            public void failed(BlockPos var1);
        }
    }

    public enum PlacementState {
        IDLE,
        FIND_TARGET,
        CALCULATE_ROTATION,
        WAIT_ROTATION,
        EXECUTE_PLACE,
        WAIT_ACK;
    }

    public record PlacementTarget(
        BlockPos targetPos,
        BlockPos neighborPos,
        Direction placeSide,
        Direction clickedFace,
        int hotbarSlot,
        float yaw,
        float pitch,
        int score,
        Vec3d hitCursor,
        boolean sneak
    ) {
    }

    public record SchematicBlockState(BlockState state, Identifier blockId, Map<String, String> properties) {
        public static SchematicBlockState of(BlockState state) {
            Map<String, String> properties = new LinkedHashMap<>();
            state.getEntries().forEach((property, value) -> properties.put(property.getName(), value.toString()));
            return new SchematicBlockState(state, Registries.BLOCK.getId(state.getBlock()), Collections.unmodifiableMap(properties));
        }

        public String debugString() {
            if (this.properties.isEmpty()) {
                return this.blockId.toString();
            } else {
                StringBuilder result = new StringBuilder(this.blockId.toString()).append('[');
                this.properties.forEach((name, value) -> result.append(name).append('=').append(value).append(','));
                result.setCharAt(result.length() - 1, ']');
                return result.toString();
            }
        }
    }

    public static final class SchematicManager {
        private static final int CACHE_REFRESH_TICKS = 5;
        private static final int NAV_REFRESH_TICKS = 20;
        private final MinecraftClient mc;
        private final Map<Long, SchematicTarget> cachedTargets = new LinkedHashMap<>();
        private final List<SchematicManager.ActiveBox> activeBoxes = new ArrayList<>();
        private long lastRefreshTick = Long.MIN_VALUE;
        private BlockPos lastCenter;
        private double lastRange = -1.0;
        private boolean lastAura;
        private boolean lastAllBlocks;
        private int lastLayerRangeHash;
        private SchematicTarget cachedNavTarget;
        private long lastNavRefreshTick = Long.MIN_VALUE;

        public SchematicManager(MinecraftClient mc) {
            this.mc = mc;
        }

        public void clear() {
            this.cachedTargets.clear();
            this.activeBoxes.clear();
            this.lastRefreshTick = Long.MIN_VALUE;
            this.lastNavRefreshTick = Long.MIN_VALUE;
            this.cachedNavTarget = null;
            this.lastCenter = null;
        }

        public void invalidate() {
            this.lastRefreshTick = Long.MIN_VALUE;
        }

        public boolean hasActiveSchematic() {
            return this.rebuildActiveBoxes();
        }

        public List<SchematicManager.ActiveBox> activeBoxes() {
            this.rebuildActiveBoxes();
            return List.copyOf(this.activeBoxes);
        }

        public World getSchematicWorld() {
            return Litematica.schematicWorld();
        }

        public Collection<SchematicTarget> getTargets(long tick, double range, boolean aura, boolean allBlocks) {
            if (this.mc.player != null && this.mc.world != null) {
                BlockPos center = this.mc.player.getBlockPos();
                boolean moved = this.lastCenter == null || center.getSquaredDistance(this.lastCenter) > 1.0;
                int layerHash = this.getLayerRangeHash();
                boolean settingsChanged = range != this.lastRange
                    || aura != this.lastAura
                    || allBlocks != this.lastAllBlocks
                    || layerHash != this.lastLayerRangeHash;
                if (tick - this.lastRefreshTick >= 5L || moved || settingsChanged) {
                    this.refresh(tick, center, range, aura, allBlocks);
                }

                return this.cachedTargets.values();
            } else {
                this.clear();
                return List.of();
            }
        }

        private void refresh(long tick, BlockPos center, double range, boolean aura, boolean allBlocks) {
            this.cachedTargets.clear();
            this.lastRefreshTick = tick;
            this.lastCenter = center.toImmutable();
            this.lastRange = range;
            this.lastAura = aura;
            this.lastAllBlocks = allBlocks;
            this.lastLayerRangeHash = this.getLayerRangeHash();
            if (this.rebuildActiveBoxes()) {
                World schematicWorld = Litematica.schematicWorld();
                if (schematicWorld != null) {
                    if (!aura) {
                        BlockPos traced = Litematica.schematicTrace(this.mc.world, this.mc.player, range);
                        if (traced != null) {
                            this.addTarget(traced, schematicWorld, allBlocks);
                        }
                    } else {
                        Vec3d playerPos = new Vec3d(this.mc.player.getX(), this.mc.player.getY(), this.mc.player.getZ());
                        int radius = (int)Math.ceil(range);
                        double rangeSquared = range * range;
                        Mutable mutable = new Mutable();

                        for (int x = center.getX() - radius; x <= center.getX() + radius; x++) {
                            for (int y = center.getY() - radius; y <= center.getY() + radius; y++) {
                                for (int z = center.getZ() - radius; z <= center.getZ() + radius; z++) {
                                    mutable.set(x, y, z);
                                    if (!(mutable.toCenterPos().squaredDistanceTo(playerPos) > rangeSquared)) {
                                        this.addTarget(mutable, schematicWorld, allBlocks);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        private void addTarget(BlockPos pos, World schematicWorld, boolean allBlocks) {
            if (this.insideActivePlacement(pos)) {
                if (this.isInRenderLayer(pos)) {
                    BlockState expected = schematicWorld.getBlockState(pos);
                    if (!expected.isAir() && BlockStateUtil.isPrimaryPlacementState(expected)) {
                        if (allBlocks || BlockStateUtil.isSimpleFullBlock(expected, schematicWorld, pos)) {
                            BlockState actual = this.mc.world.getBlockState(pos);
                            TargetStatus status = BlockStateUtil.classify(expected, actual);
                            if (status != TargetStatus.CORRECT) {
                                BlockPos immutable = pos.toImmutable();
                                double distance = immutable.toCenterPos().squaredDistanceTo(this.mc.player.getEyePos());
                                this.cachedTargets
                                    .put(immutable.asLong(), new SchematicTarget(immutable, SchematicBlockState.of(expected), actual, status, distance));
                            }
                        }
                    }
                }
            }
        }

        private boolean rebuildActiveBoxes() {
            this.activeBoxes.clear();

            for (BlockPos[] corners : Litematica.enabledBoxes()) {
                this.activeBoxes.add(SchematicManager.ActiveBox.of(corners[0], corners[1]));
            }

            return !this.activeBoxes.isEmpty();
        }

        private boolean insideActivePlacement(BlockPos pos) {
            for (SchematicManager.ActiveBox box : this.activeBoxes) {
                if (box.contains(pos)) {
                    return true;
                }
            }

            return false;
        }

        public static boolean inRenderLayer(BlockPos pos) {
            try {
                return Litematica.inRenderLayer(pos);
            } catch (Exception var2) {
                return true;
            }
        }

        private boolean isInRenderLayer(BlockPos pos) {
            try {
                return Litematica.inRenderLayer(pos);
            } catch (Exception var3) {
                return true;
            }
        }

        private int getLayerRangeHash() {
            try {
                return Litematica.layerRangeHash();
            } catch (Exception var2) {
                return 0;
            }
        }

        public SchematicTarget nearestMissingForNavigation(long tick, boolean allBlocks) {
            if (this.mc.player != null && this.mc.world != null) {
                if (tick - this.lastNavRefreshTick < 20L) {
                    return this.cachedNavTarget;
                } else {
                    this.lastNavRefreshTick = tick;
                    this.cachedNavTarget = null;

                    try {
                        if (!this.rebuildActiveBoxes()) {
                            return null;
                        }

                        World schematicWorld = Litematica.schematicWorld();
                        if (schematicWorld == null) {
                            return null;
                        }

                        Vec3d eye = this.mc.player.getEyePos();
                        double bestDist = Double.MAX_VALUE;
                        Mutable mutable = new Mutable();
                        int scanned = 0;
                        int nonAir = 0;
                        int missing = 0;

                        for (SchematicManager.ActiveBox box : this.activeBoxes) {
                            for (int x = box.minX(); x <= box.maxX(); x++) {
                                for (int y = box.minY(); y <= box.maxY(); y++) {
                                    for (int z = box.minZ(); z <= box.maxZ(); z++) {
                                        scanned++;
                                        mutable.set(x, y, z);
                                        BlockState expected = schematicWorld.getBlockState(mutable);
                                        if (!expected.isAir() && BlockStateUtil.isPrimaryPlacementState(expected)) {
                                            nonAir++;
                                            if (allBlocks || BlockStateUtil.isSimpleFullBlock(expected, schematicWorld, mutable)) {
                                                BlockState actual = this.mc.world.getBlockState(mutable);
                                                if (BlockStateUtil.classify(expected, actual) == TargetStatus.MISSING) {
                                                    missing++;
                                                    BlockPos immutable = mutable.toImmutable();
                                                    double dist = immutable.toCenterPos().squaredDistanceTo(eye);
                                                    if (dist < bestDist) {
                                                        bestDist = dist;
                                                        this.cachedNavTarget = new SchematicTarget(
                                                            immutable, SchematicBlockState.of(expected), actual, TargetStatus.MISSING, dist
                                                        );
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        EasyPlace.LOG
                            .debug(
                                "NavScan: scanned={} nonAir={} missing={} result={}",
                                new Object[]{scanned, nonAir, missing, this.cachedNavTarget == null ? "null" : this.cachedNavTarget.pos().toShortString()}
                            );
                    } catch (Exception var22) {
                        EasyPlace.LOG.warn("NavScan error: {}: {}", var22.getClass().getSimpleName(), var22.getMessage());
                    }

                    return this.cachedNavTarget;
                }
            } else {
                return null;
            }
        }
        public record ActiveBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            private static SchematicManager.ActiveBox of(BlockPos first, BlockPos second) {
                return new SchematicManager.ActiveBox(
                    Math.min(first.getX(), second.getX()),
                    Math.min(first.getY(), second.getY()),
                    Math.min(first.getZ(), second.getZ()),
                    Math.max(first.getX(), second.getX()),
                    Math.max(first.getY(), second.getY()),
                    Math.max(first.getZ(), second.getZ())
                );
            }

            public boolean contains(BlockPos pos) {
                return pos.getX() >= this.minX
                    && pos.getX() <= this.maxX
                    && pos.getY() >= this.minY
                    && pos.getY() <= this.maxY
                    && pos.getZ() >= this.minZ
                    && pos.getZ() <= this.maxZ;
            }
        }
    }

    public record SchematicTarget(BlockPos pos, SchematicBlockState expected, BlockState actual, TargetStatus status, double distanceSquared) {
        public SchematicTarget withActual(BlockState state, TargetStatus status) {
            return new SchematicTarget(this.pos, this.expected, state, status, this.distanceSquared);
        }
    }

    public enum TargetStatus {
        CORRECT,
        MISSING,
        ADJUST,
        WRONG,
        NO_ITEM,
        UNSUPPORTED;
    }

    public static final class BlockAcks {
        private static ClientWorld level;
        private static int lastAcked = -1;

        private BlockAcks() {
        }

        public static void acked(int sequence) {
            ClientWorld now = MinecraftClient.getInstance().world;
            if (now != level) {
                level = now;
                lastAcked = -1;
            }

            lastAcked = Math.max(lastAcked, sequence);
        }

        public static int lastSent(ClientWorld level) {
            return ((shama.addon.mixin.AccessorAntiGhostClientWorld)level).shama$blockStatePredictionHandler().getSequence();
        }

        public static boolean answered(ClientWorld now, int sequence) {
            return now == level && lastAcked >= sequence;
        }
    }

    public record PlacementConfirmation(BlockPos pos, SchematicBlockState expected, long sentTick, long deadlineTick, int retry, int sequence, BlockState predicted) {
    }

    public static final class ServerAckManager {
        private PlacementConfirmation pending;

        public void begin(SchematicTarget target, long tick, int timeoutTicks, int retry, int sequence, BlockState predicted) {
            this.pending = new PlacementConfirmation(target.pos(), target.expected(), tick, tick + timeoutTicks, retry, sequence, predicted);
        }

        public ServerAckManager.Result poll(ClientWorld level, long tick) {
            if (this.pending == null) {
                return ServerAckManager.Result.IDLE;
            } else if (!BlockAcks.answered(level, this.pending.sequence())) {
                return tick >= this.pending.deadlineTick() ? ServerAckManager.Result.TIMEOUT : ServerAckManager.Result.WAITING;
            } else {
                BlockState wanted = this.pending.predicted() != null && !this.pending.predicted().isAir()
                    ? this.pending.predicted()
                    : this.pending.expected().state();
                return BlockStateUtil.statesMatch(wanted, level.getBlockState(this.pending.pos()))
                    ? ServerAckManager.Result.CONFIRMED
                    : ServerAckManager.Result.REFUSED;
            }
        }

        public PlacementConfirmation getPending() {
            return this.pending;
        }

        public void clear() {
            this.pending = null;
        }
        public static enum Result {
            IDLE,
            WAITING,
            CONFIRMED,
            REFUSED,
            TIMEOUT;
        }
    }

    public static final class BlockStateUtil {
        private BlockStateUtil() {
        }

        public static boolean statesMatch(BlockState expected, BlockState actual) {
            return StateRules.placed(actual, expected) || StateRules.slabHalf(actual, expected);
        }

        public static TargetStatus classify(BlockState expected, BlockState actual) {
            if (StateRules.done(actual, expected)) {
                return TargetStatus.CORRECT;
            } else if (StateRules.placed(actual, expected)) {
                return TargetStatus.ADJUST;
            } else {
                return !actual.isAir() && !actual.isReplaceable() && !StateRules.slabHalf(actual, expected) ? TargetStatus.WRONG : TargetStatus.MISSING;
            }
        }

        public static Item requiredItem(BlockState expected) {
            Item item = StateRules.plant(expected.getBlock()).asItem();
            return item == Items.AIR ? null : item;
        }

        public static boolean isPrimaryPlacementState(BlockState state) {
            return state.contains(Properties.DOUBLE_BLOCK_HALF) && state.get(Properties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER
                ? false
                : !state.contains(Properties.BED_PART) || state.get(Properties.BED_PART) != BedPart.HEAD;
        }

        public static boolean isSimpleFullBlock(BlockState state, World level, BlockPos pos) {
            return state.isFullCube(level, pos) && state.getBlock().asItem() != Items.AIR;
        }
    }

    public static final class EasyPlaceDebug {
        private EasyPlaceDebug() {
        }

        public static void log(String event, PlacementState state, PlacementTarget placement, float[] rotation, ServerAckManager.Result ack, int retry) {
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            float playerYaw = player != null ? player.getYaw() : Float.NaN;
            float playerPitch = player != null ? player.getPitch() : Float.NaN;
            EasyPlace.LOG
                .info(
                    "EasyPlace Debug | event={} | Face={} | PlaceSide={} | Yaw={} | Pitch={} | PlayerYaw={} | PlayerPitch={} | State={} | ACK={} | Retry={}",
                    new Object[]{
                        event,
                        placement == null ? "-" : placement.clickedFace(),
                        placement == null ? "-" : placement.placeSide(),
                        rotation == null ? "-" : String.format(Locale.ROOT, "%.2f", rotation[0]),
                        rotation == null ? "-" : String.format(Locale.ROOT, "%.2f", rotation[1]),
                        String.format(Locale.ROOT, "%.2f", playerYaw),
                        String.format(Locale.ROOT, "%.2f", playerPitch),
                        state,
                        ack,
                        retry
                    }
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

    public static final class StateRules {
        private static final Set<Property<?>> PLACED = Set.of(
            Properties.FACING,
            Properties.HORIZONTAL_FACING,
            Properties.HOPPER_FACING,
            Properties.VERTICAL_DIRECTION,
            Properties.AXIS,
            Properties.HORIZONTAL_AXIS,
            Properties.BLOCK_HALF,
            Properties.DOUBLE_BLOCK_HALF,
            Properties.SLAB_TYPE,
            Properties.ROTATION,
            Properties.BLOCK_FACE,
            Properties.ORIENTATION,
            Properties.DOOR_HINGE,
            Properties.CHEST_TYPE,
            Properties.BED_PART,
            Properties.ATTACHMENT,
            Properties.HANGING
        );
        private static final Set<Property<?>> CLICKED = Set.of(Properties.DELAY, Properties.COMPARATOR_MODE, Properties.NOTE, Properties.OPEN, Properties.INVERTED);
        private static final Map<Block, Block> TIPS = Map.of(
            Blocks.KELP_PLANT,
            Blocks.KELP,
            Blocks.TWISTING_VINES_PLANT,
            Blocks.TWISTING_VINES,
            Blocks.WEEPING_VINES_PLANT,
            Blocks.WEEPING_VINES,
            Blocks.CAVE_VINES_PLANT,
            Blocks.CAVE_VINES
        );

        private StateRules() {
        }

        public static Block plant(Block block) {
            return TIPS.getOrDefault(block, block);
        }

        public static boolean placed(BlockState actual, BlockState expected) {
            if (plant(actual.getBlock()) != plant(expected.getBlock())) {
                return false;
            } else {
                for (Property<?> property : expected.getProperties()) {
                    if (actual.contains(property)
                        && (PLACED.contains(property) || faceProperty(expected, property))
                        && !actual.get(property).equals(expected.get(property))) {
                        return false;
                    }
                }

                return true;
            }
        }

        public static boolean done(BlockState actual, BlockState expected) {
            if (!placed(actual, expected)) {
                return false;
            } else {
                for (Property<?> property : expected.getProperties()) {
                    if (clickable(expected, property) && actual.contains(property) && !actual.get(property).equals(expected.get(property))) {
                        return false;
                    }
                }

                return true;
            }
        }

        public static boolean needsClicks(BlockState actual, BlockState expected) {
            return placed(actual, expected) && !done(actual, expected);
        }

        public static boolean wouldFit(BlockState wouldBe, BlockState desired, boolean skipChestType) {
            if (plant(wouldBe.getBlock()) != plant(desired.getBlock())) {
                return false;
            } else {
                for (Property<?> property : desired.getProperties()) {
                    if (wouldBe.contains(property)
                        && (!skipChestType || property != Properties.CHEST_TYPE)
                        && (property != Properties.SLAB_TYPE || desired.get(Properties.SLAB_TYPE) != SlabType.DOUBLE)) {
                        if (faceProperty(desired, property)) {
                            if ((Boolean)wouldBe.get(property) && !(Boolean)desired.get(property)) {
                                return false;
                            }
                        } else if (PLACED.contains(property) && !wouldBe.get(property).equals(desired.get(property))) {
                            return false;
                        }
                    }
                }

                return true;
            }
        }

        public static boolean slabHalf(BlockState actual, BlockState expected) {
            return expected.getBlock() instanceof SlabBlock
                && actual.getBlock() == expected.getBlock()
                && expected.get(Properties.SLAB_TYPE) == SlabType.DOUBLE
                && actual.get(Properties.SLAB_TYPE) != SlabType.DOUBLE;
        }

        public static int itemsNeeded(BlockState actual, BlockState expected) {
            if (expected.getBlock() instanceof SlabBlock && expected.get(Properties.SLAB_TYPE) == SlabType.DOUBLE) {
                return slabHalf(actual, expected) ? 1 : 2;
            } else {
                return 1;
            }
        }

        public static boolean clickable(BlockState expected, Property<?> property) {
            if (!CLICKED.contains(property)) {
                return false;
            } else if (property != Properties.OPEN) {
                return true;
            } else {
                Block block = expected.getBlock();
                return block != Blocks.IRON_DOOR && block != Blocks.IRON_TRAPDOOR
                    ? block instanceof DoorBlock || block instanceof TrapdoorBlock || block instanceof FenceGateBlock
                    : false;
            }
        }

        public static Direction lookFor(BlockState expected) {
            Block block = expected.getBlock();
            if (block instanceof CrafterBlock) {
                return expected.get(Properties.ORIENTATION).getFacing().getOpposite();
            } else if (block instanceof ObserverBlock) {
                return expected.get(Properties.FACING);
            } else {
                return !(block instanceof PistonBlock) && !(block instanceof DispenserBlock) && !(block instanceof BarrelBlock)
                    ? null
                    : expected.get(Properties.FACING).getOpposite();
            }
        }

        public static Direction flatLookFor(BlockState expected) {
            if (!expected.contains(Properties.HORIZONTAL_FACING)) {
                return null;
            } else {
                Block block = expected.getBlock();
                Direction facing = expected.get(Properties.HORIZONTAL_FACING);
                if (block instanceof ChestBlock || block instanceof AbstractFurnaceBlock || block instanceof AbstractRedstoneGateBlock) {
                    return facing.getOpposite();
                } else {
                    return !(block instanceof StairsBlock) && !(block instanceof DoorBlock) && !(block instanceof FenceGateBlock) ? null : facing;
                }
            }
        }

        private static boolean faceProperty(BlockState state, Property<?> property) {
            Block block = state.getBlock();
            return (block instanceof MultifaceBlock || block instanceof VineBlock)
                && property instanceof BooleanProperty
                && ConnectingBlock.FACING_PROPERTIES.containsValue(property);
        }
    }

    public static final class DonutSell {
        private static final Pattern RATE_LIMIT = Pattern.compile("you need to wait another ([\\d.]+) seconds?");
        private static final long GIVE_UP_MS = 45000L;
        private final SellRoutine routine;
        private final ChatListener chat;
        private final long started = System.currentTimeMillis();
        private boolean sent;
        private boolean done;
        private int ticks;

        private DonutSell(Module owner, Map<Integer, Item> slots) {
            Map<Integer, Item> wanted = Map.copyOf(slots);
            this.routine = new SellRoutine(
                owner, new StringListSetting.Builder().name("never-sell").description("Items never sold.").defaultValue(java.util.List.of()).build(), (index, stack) -> wanted.get(index) == null || !stack.isOf(wanted.get(index)), () -> this.sent = true
            );
            this.chat = new ChatListener(this);
            meteordevelopment.meteorclient.MeteorClient.EVENT_BUS.subscribe(this.chat);
        }

        public static DonutSell start(Module owner, Map<Integer, Item> slots) {
            return new DonutSell(owner, slots);
        }

        public boolean tick() {
            if (this.done) {
                return false;
            } else {
                MinecraftClient mc = MinecraftClient.getInstance();
                ClientPlayerEntity player = mc.player;
                if (player != null && mc.getNetworkHandler() != null && mc.interactionManager != null) {
                    long now = System.currentTimeMillis();
                    boolean busy = this.routine.step(mc, player, mc.getNetworkHandler(), now, true);
                    this.ticks++;
                    if (!busy && !this.routine.active()) {
                        if (this.sent || this.ticks > 3 || now - this.started > 45000L) {
                            this.finish();
                        }

                        return !this.done;
                    } else {
                        if (now - this.started > 45000L) {
                            this.cancel();
                        }

                        return !this.done;
                    }
                } else {
                    this.cancel();
                    return false;
                }
            }
        }

        public void cancel() {
            if (!this.done) {
                this.routine.abort(MinecraftClient.getInstance());
                this.finish();
            }
        }

        private void finish() {
            this.done = true;
            meteordevelopment.meteorclient.MeteorClient.EVENT_BUS.unsubscribe(this.chat);
        }

        /** Watches chat for the server's command cooldown while the sell runs (was a netty-stage packet listener). */
        public static final class ChatListener {
            private final DonutSell sell;

            ChatListener(DonutSell sell) {
                this.sell = sell;
            }

            @meteordevelopment.orbit.EventHandler
            private void onReceive(meteordevelopment.meteorclient.events.packets.PacketEvent.Receive event) {
                if (event.packet instanceof GameMessageS2CPacket packet && packet.comp_763() != null) {
                    Matcher wait = RATE_LIMIT.matcher(ServerText.normalize(packet.comp_763().getString()));
                    if (wait.find()) {
                        try {
                            long retry = System.currentTimeMillis() + (long)Math.ceil(Double.parseDouble(wait.group(1)) * 1000.0) + 100L;
                            MinecraftClient.getInstance().execute(() -> this.sell.routine.commandRejected(retry));
                        } catch (NumberFormatException var6) {
                        }
                    }
                }
            }
        }
    }
}
