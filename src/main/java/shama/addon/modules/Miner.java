package shama.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.block.Block;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.world.ClientWorld;
import shama.addon.mixin.AccessorAntiGhostClientWorld;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import shama.addon.pvp.PvpKit.Aim;
import shama.addon.util.Builders.Breaker;
import shama.addon.util.Autopilot.Eater;
import shama.addon.util.Autopilot.Hands;
import shama.addon.util.Builders.Hop;
import shama.addon.pvp.Bots.InventoryCalm;
import shama.addon.util.Bridge.ModuleChat;
import shama.addon.util.Builders.StandPlanner;
import shama.addon.util.Builders.Walker;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.block.BlockState;
import net.minecraft.block.FluidBlock;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.DrawStyle;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.hit.HitResult.Type;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.BlockPos.Mutable;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.RaycastContext.FluidHandling;
import net.minecraft.world.RaycastContext.ShapeType;
import net.minecraft.world.debug.gizmo.GizmoDrawing;

/**
 * Miner++ — merged mining tools with per-method tickboxes (VeinMiner / PacketMine /
 * Excavator). Enable one; while you hold attack on a block it applies that method.
 * Full effect in singleplayer / on lenient servers; strict anti-cheats cap break rate.
 * anti-ghost-block is the old client's anti ghost block: broken blocks wait for the server's answer.
 * area-miner is the old client's area miner: clears everything between two corners, walking and turning by hand.
 */
public class Miner extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();

    private final Setting<Boolean> vein = sg.add(new BoolSetting.Builder().name("vein-miner").description("Break all connected same-type blocks around the target.").defaultValue(true).build());
    private final Setting<Boolean> packet = sg.add(new BoolSetting.Builder().name("packet-mine").description("Fire raw start+stop destroy packets (instant on lenient servers).").defaultValue(false).build());
    private final Setting<Boolean> excavate = sg.add(new BoolSetting.Builder().name("excavator").description("Break every block in a radius around the target (nuker-style area).").defaultValue(false).build());
    private final Setting<Boolean> infinity = sg.add(new BoolSetting.Builder().name("infinity-miner").description("Auto-hold mine on whatever block you look at (no need to hold click).").defaultValue(false).build());
    private final Setting<Integer> radius = sg.add(new IntSetting.Builder().name("radius").description("Vein/excavator search radius.").defaultValue(3).range(1, 6).sliderRange(1, 6).build());
    private final Setting<Integer> perTick = sg.add(new IntSetting.Builder().name("blocks-per-tick").description("Max blocks to send per tick (kick safety).").defaultValue(16).range(1, 128).sliderRange(4, 64).build());

    private final SettingGroup sgAmn = settings.createGroup("Area miner");
    private final Setting<Boolean> areaMiner = sgAmn.add(new BoolSetting.Builder().name("area-miner").description("Mine out everything between two corners, top layer first, walking and turning by hand like a player. A DonutSMP Shard pickaxe cuts 3x3 where the whole cut stays inside the area; blocks holding back lava or water are left. With no corners set, you pick them by hitting two blocks. Turns itself off when the area is clear.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.area.onEnable(); else this.area.onDisable(); } }).build());
    private final Setting<String> amnCorner1 = sgAmn.add(new StringSetting.Builder().name("area-corner-1").description("First corner of the area, as x y z. Empty to pick it with a click.").defaultValue("").visible(areaMiner::get).build());
    private final Setting<String> amnCorner2 = sgAmn.add(new StringSetting.Builder().name("area-corner-2").description("Second corner of the area, as x y z. Empty to pick it with a click.").defaultValue("").visible(areaMiner::get).build());
    private final Setting<Boolean> amnSelect = sgAmn.add(new BoolSetting.Builder().name("area-select-with-clicks").description("Clear both corners and pick them again by hitting two blocks. Turns the area miner on if it is off.").defaultValue(false).visible(areaMiner::get).onChanged(v -> { if (v) { this.amnSelect.set(false); this.area.selectArea(); } }).build());
    private final Setting<Boolean> amnFeet1 = sgAmn.add(new BoolSetting.Builder().name("area-corner-1-at-feet").description("Set corner 1 to the block you stand on.").defaultValue(false).visible(areaMiner::get).onChanged(v -> { if (v) { this.amnFeet1.set(false); this.area.setCorner(this.amnCorner1, false); } }).build());
    private final Setting<Boolean> amnLook1 = sgAmn.add(new BoolSetting.Builder().name("area-corner-1-at-crosshair").description("Set corner 1 to the block you look at.").defaultValue(false).visible(areaMiner::get).onChanged(v -> { if (v) { this.amnLook1.set(false); this.area.setCorner(this.amnCorner1, true); } }).build());
    private final Setting<Boolean> amnFeet2 = sgAmn.add(new BoolSetting.Builder().name("area-corner-2-at-feet").description("Set corner 2 to the block you stand on.").defaultValue(false).visible(areaMiner::get).onChanged(v -> { if (v) { this.amnFeet2.set(false); this.area.setCorner(this.amnCorner2, false); } }).build());
    private final Setting<Boolean> amnLook2 = sgAmn.add(new BoolSetting.Builder().name("area-corner-2-at-crosshair").description("Set corner 2 to the block you look at.").defaultValue(false).visible(areaMiner::get).onChanged(v -> { if (v) { this.amnLook2.set(false); this.area.setCorner(this.amnCorner2, true); } }).build());
    private final Setting<Boolean> amnUseShard = sgAmn.add(new BoolSetting.Builder().name("area-use-shard").description("Use a DonutSMP Shard pickaxe (3x3) wherever the whole cut stays inside the area.").defaultValue(true).visible(areaMiner::get).build());
    private final Setting<Boolean> amnEat = sgAmn.add(new BoolSetting.Builder().name("area-eat").description("Eat when hungry.").defaultValue(true).visible(areaMiner::get).build());
    private final Setting<Boolean> amnMend = sgAmn.add(new BoolSetting.Builder().name("area-mend").description("Mend the pickaxe with XP bottles when it gets worn.").defaultValue(true).visible(areaMiner::get).build());
    private final Setting<Integer> amnMendBelow = sgAmn.add(new IntSetting.Builder().name("area-mend-below").description("Durability left at which to stop and mend.").defaultValue(150).range(20, 1000).sliderRange(20, 1000).visible(() -> areaMiner.get() && amnMend.get()).build());
    private final Setting<Boolean> amnPauseInMenus = sgAmn.add(new BoolSetting.Builder().name("area-pause-in-menus").description("Pause while a menu is open.").defaultValue(true).visible(areaMiner::get).build());
    private final Setting<Boolean> amnShowArea = sgAmn.add(new BoolSetting.Builder().name("area-show-area").description("Outline the area and the block being mined.").defaultValue(true).visible(areaMiner::get).build());
    private final Setting<Boolean> amnChatFeedback = sgAmn.add(new BoolSetting.Builder().name("area-chat-feedback").description("Say what the area miner is doing in chat.").defaultValue(true).visible(areaMiner::get).build());

    private final AreaMiner area = new AreaMiner();

    private final SettingGroup sgAg = settings.createGroup("Anti ghost block");
    private final Setting<Boolean> antiGhostBlock = sgAg.add(new BoolSetting.Builder().name("anti-ghost-block").description("The old client's anti ghost block: a block you break stays visible until the server confirms the break, and mining waits on it, so you never end up with invisible ghost blocks. Works with normal mining; untick the methods above to use it on its own. Off in singleplayer.").defaultValue(false).onChanged(v -> AntiGhostBlock.reset()).build());

    public Miner() {
        super(shama.addon.ShamaAddon.PLAYER, "miner++", "Mines for you — vein mining, fast packet mining, or a wide excavator, all in one module, plus anti ghost block and an area miner.");
    }

    @Override
    public void onActivate() {
        AntiGhostBlock.reset();
        if (areaMiner.get()) area.onEnable();
    }

    @Override
    public void onDeactivate() {
        AntiGhostBlock.reset();
        if (areaMiner.get()) area.onDisable();
    }

    @EventHandler
    private void onAreaTick(TickEvent.Pre event) {
        if (areaMiner.get()) area.step();
    }

    @EventHandler
    private void onAreaRender(Render3DEvent event) {
        if (areaMiner.get()) area.render(event);
    }

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.HIGH)
    private void onAreaMouse(meteordevelopment.meteorclient.events.meteor.MouseClickEvent event) {
        if (areaMiner.get()) area.onMouse(event);
    }

    @EventHandler
    private void onAntiGhostTick(TickEvent.Pre event) {
        if (antiGhostBlock.get()) AntiGhostBlock.onTick();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || mc.interactionManager == null || mc.getNetworkHandler() == null) return;
        boolean mining = mc.options.attackKey.isPressed();
        if (infinity.get() && mc.crosshairTarget instanceof BlockHitResult ih && ih.getType() == HitResult.Type.BLOCK) {
            mc.interactionManager.updateBlockBreakingProgress(ih.getBlockPos(), ih.getSide());
            mc.player.swingHand(Hand.MAIN_HAND);
            mining = true;
        }
        if (!mining) return;
        if (!(mc.crosshairTarget instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;

        BlockPos origin = hit.getBlockPos();
        Direction side = hit.getSide();
        int budget = perTick.get();

        if (excavate.get()) {
            int r = radius.get();
            for (int dx = -r; dx <= r && budget > 0; dx++)
                for (int dy = -r; dy <= r && budget > 0; dy++)
                    for (int dz = -r; dz <= r && budget > 0; dz++) {
                        BlockPos p = origin.add(dx, dy, dz);
                        if (mc.world.getBlockState(p).isAir()) continue;
                        breakBlock(p, side); budget--;
                    }
            return;
        }

        if (vein.get()) {
            Block target = mc.world.getBlockState(origin).getBlock();
            if (target == null) return;
            int r = radius.get();
            Set<BlockPos> seen = new HashSet<>();
            ArrayDeque<BlockPos> q = new ArrayDeque<>();
            q.add(origin); seen.add(origin);
            while (!q.isEmpty() && budget > 0) {
                BlockPos p = q.poll();
                if (mc.world.getBlockState(p).getBlock() != target) continue;
                breakBlock(p, side); budget--;
                for (Direction d : Direction.values()) {
                    BlockPos n = p.offset(d);
                    if (seen.add(n) && n.isWithinDistance(origin, r + 0.5)) q.add(n);
                }
            }
            return;
        }

        if (packet.get()) breakBlock(origin, side);
    }

    private void breakBlock(BlockPos pos, Direction side) {
        var nh = mc.getNetworkHandler();
        nh.sendPacket(new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, pos, side, 0));
        nh.sendPacket(new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, pos, side, 0));
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    @Override
    public String getInfoString() {
        return excavate.get() ? "excavate" : vein.get() ? "vein" : packet.get() ? "packet" : "off";
    }

    /**
     * Anti ghost block: the old client's module. A break is held back until the server answers it (or acknowledges the
     * prediction sequence it was made under), and mining that block waits meanwhile. Static because the mixins call in.
     */
    public static final class AntiGhostBlock {
        private static final int MAX_PENDING = 256;
        private static final Map<Long, Pending> pending = new LinkedHashMap<>();
        private static ClientWorld world;

        private AntiGhostBlock() {
        }

        static void reset() {
            pending.clear();
            world = MinecraftClient.getInstance().world;
        }

        private static boolean active(ClientWorld level) {
            Miner module = Modules.get().get(Miner.class);
            if (module != null && module.isActive() && module.antiGhostBlock.get()) {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (world != mc.world) {
                    pending.clear();
                    world = mc.world;
                }

                return level != null && level == mc.world && mc.player != null && mc.getNetworkHandler() != null && !mc.isInSingleplayer();
            } else {
                return false;
            }
        }

        private static long timeoutNanos(MinecraftClient mc) {
            PlayerListEntry info = mc.getNetworkHandler() != null && mc.player != null ? mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid()) : null;
            long ping = info == null ? 0L : Math.max(0, info.getLatency());
            return Math.max(2000L, ping * 3L + 500L) * 1000000L;
        }

        static void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (active(mc.world)) {
                long now = System.nanoTime();
                long timeout = timeoutNanos(mc);
                pending.values().removeIf(entry -> now - entry.since >= timeout);
            }
        }

        public static boolean holdBreak(BlockPos pos) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (active(mc.world) && !mc.world.getBlockState(pos).isAir()) {
                int sequence = ((AccessorAntiGhostClientWorld)mc.world).shama$blockStatePredictionHandler().getSequence();
                long key = pos.asLong();
                if (!pending.containsKey(key)) {
                    if (pending.size() >= MAX_PENDING) {
                        Iterator<Long> oldest = pending.keySet().iterator();
                        oldest.next();
                        oldest.remove();
                    }

                    pending.put(key, new Pending(sequence, System.nanoTime()));
                }

                return true;
            } else {
                return false;
            }
        }

        public static boolean waiting(BlockPos pos) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (!active(mc.world)) {
                return false;
            } else {
                Pending entry = pending.get(pos.asLong());
                if (entry == null) {
                    return false;
                } else if (System.nanoTime() - entry.since < timeoutNanos(mc)) {
                    return true;
                } else {
                    pending.remove(pos.asLong());
                    return false;
                }
            }
        }

        public static boolean serverAnswered(ClientWorld level, BlockPos pos) {
            return active(level) && pending.remove(pos.asLong()) != null;
        }

        public static void acknowledged(ClientWorld level, int sequence) {
            if (active(level)) {
                pending.values().removeIf(entry -> entry.sequence <= sequence);
            }
        }

        private record Pending(int sequence, long since) {
        }
    }

    /** The old client's area miner: mines out everything between two corners, top layer first, walking and turning by hand like a player. Blocks holding back lava or water are left. */
    private final class AreaMiner {
        private static final long PLAN_BUDGET_NANOS = 3000000L;
        private static final int PLAN_TARGETS = 400;
        private static final int BREAK_TRIES = 3;
        private static final int PLAN_FAILS = 2;
        private static final int SCAN_TICKS = 10;
        private static final int MEND_TICKS = 1200;
        private static final int MAX_CELLS = 2000000;
        private static final int AREA_COLOR = -11155201;
        private static final int TARGET_COLOR = -20416;
        private static final Predicate<ItemStack> XP = stack -> stack.isOf(Items.EXPERIENCE_BOTTLE);









        private final MinecraftClient mc = MinecraftClient.getInstance();
        private BlockPos min;
        private BlockPos max;
        private ClientWorld seenLevel;
        private long tick;
        private long nextScan;
        private long noPlanUntil;
        private Breaker breaker;
        private boolean breakerShard;
        private Hop hop;
        private Eater eater;
        private StandPlanner planner;
        private List<StandPlanner.Step> route;
        private int routeIndex;
        private BlockPos routeStart;
        private boolean mending;
        private long mendStarted;
        private int mined;
        private int startCount;
        private int layer = Integer.MIN_VALUE;
        private final List<BlockPos> layerCells = new ArrayList<>();
        private final Map<Long, Integer> breakTries = new HashMap<>();
        private final Map<Long, Integer> planFails = new HashMap<>();
        private final Set<Long> unreachable = new HashSet<>();
        private final Set<Long> holding = new HashSet<>();
        private final Map<String, Long> lastFeedback = new HashMap<>();
        private int picking;
        private BlockPos firstPick;

            void onEnable() {
            ClientPlayerEntity player = this.mc.player;
            if (player != null && this.mc.world != null) {
                BlockPos a = parse(amnCorner1.get());
                BlockPos b = parse(amnCorner2.get());
                if (a != null && b != null) {
                    if (!this.begin(a, b)) {
                        Miner.this.areaMiner.set(false);
                    }
                } else {
                    this.startPicking();
                }
            } else {
                this.say(ModuleChat.body().warn("Join a world first."));
                Miner.this.areaMiner.set(false);
            }
        }

        private boolean begin(BlockPos a, BlockPos b) {
            BlockPos low = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
            BlockPos high = new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
            long volume = (long)(high.getX() - low.getX() + 1) * (high.getY() - low.getY() + 1) * (high.getZ() - low.getZ() + 1);
            if (volume > 2000000L) {
                this.say(ModuleChat.body().warn("The area is too big").text(" (" + volume + " blocks, at most 2000000)."));
                return false;
            } else {
                this.reset();
                this.min = low;
                this.max = high;
                this.seenLevel = this.mc.world;
                this.startCount = this.countLeft(this.mc.world);
                this.say(
                    ModuleChat.body().text("Mining " + this.startCount + " blocks between " + this.min.toShortString() + " and " + this.max.toShortString() + ".")
                );
                return true;
            }
        }

        private void startPicking() {
            this.release();
            this.min = null;
            this.max = null;
            this.firstPick = null;
            this.picking = 1;
            this.say(ModuleChat.body().text("Hit the first corner block").text(" (or type both corners in the settings)."));
        }

        void selectArea() {
            amnCorner1.set("");
            amnCorner2.set("");
            if (isActive() && areaMiner.get()) {
                this.startPicking();
            } else {
                areaMiner.set(true);
                if (!isActive()) toggle();
            }
        }

        void onMouse(meteordevelopment.meteorclient.events.meteor.MouseClickEvent event) {
            if (this.picking != 0 && event.button() == 0 && event.action == meteordevelopment.meteorclient.utils.misc.input.KeyAction.Press) {
                if (this.mc.currentScreen == null && this.mc.player != null && this.mc.world != null) {
                    event.cancel();
                    BlockPos pos = this.aimedBlock();
                    if (pos == null) {
                        this.say(ModuleChat.body().warn("No block there").text(", look at a block."));
                    } else {
                        String text = pos.getX() + " " + pos.getY() + " " + pos.getZ();
                        if (this.picking == 1) {
                            this.firstPick = pos;
                            amnCorner1.set(text);
                            this.picking = 2;
                            this.say(ModuleChat.body().text("Corner 1 set to " + pos.toShortString() + ". Hit the second corner block."));
                        } else {
                            amnCorner2.set(text);
                            this.say(ModuleChat.body().text("Corner 2 set to " + pos.toShortString() + "."));
                            if (this.begin(this.firstPick, pos)) {
                                this.picking = 0;
                            } else {
                                this.say(ModuleChat.body().text("Hit the second corner block again."));
                            }
                        }
                    }
                }
            }
        }

        private BlockPos aimedBlock() {
            ClientPlayerEntity player = this.mc.player;
            if (player != null && this.mc.world != null) {
                Vec3d origin;
                Vec3d direction;
                if (shama.addon.pvp.Pvp.MeleeAttacks.freecamOn()) {
                    Camera camera = this.mc.gameRenderer.getCamera();
                    origin = camera.getCameraPos();
                    direction = Vec3d.fromPolar(camera.getPitch(), camera.getYaw());
                } else {
                    origin = player.getCameraPosVec(1.0F);
                    direction = player.getRotationVec(1.0F);
                }

                double reach = this.mc.options.getClampedViewDistance() * 16.0;
                BlockHitResult hit = this.mc
                    .world
                    .raycast(new RaycastContext(origin, origin.add(direction.multiply(reach)), ShapeType.OUTLINE, FluidHandling.NONE, player));
                return hit.getType() == Type.BLOCK ? hit.getBlockPos() : null;
            } else {
                return null;
            }
        }

            void onDisable() {
            this.release();
            this.planner = null;
            this.route = null;
            this.picking = 0;
            this.firstPick = null;
        }

        private void reset() {
            this.tick = 0L;
            this.nextScan = 0L;
            this.noPlanUntil = 0L;
            this.breaker = null;
            this.hop = null;
            this.eater = null;
            this.planner = null;
            this.route = null;
            this.mending = false;
            this.mined = 0;
            this.layer = Integer.MIN_VALUE;
            this.layerCells.clear();
            this.breakTries.clear();
            this.planFails.clear();
            this.unreachable.clear();
            this.holding.clear();
            this.lastFeedback.clear();
        }

        void step() {
            ClientPlayerEntity player = this.mc.player;
            ClientWorld level = this.mc.world;
            if (player != null && level != null && this.mc.interactionManager != null) {
                if (this.picking == 0 && this.min != null) {
                    this.tick++;
                    if (level != this.seenLevel || !player.isAlive()) {
                        this.say(ModuleChat.body().warn("Stopped").text(", the world changed or you died."));
                        Miner.this.areaMiner.set(false);
                    } else if (this.mc.currentScreen != null && amnPauseInMenus.get()) {
                        this.release();
                    } else if (this.eater != null) {
                        if (this.eater.tick(this.mc) != Eater.Result.RUNNING) {
                            this.eater = null;
                        }
                    } else if (this.mending) {
                        this.mend(player);
                    } else if (this.breaker != null) {
                        BlockState state = level.getBlockState(this.breaker.pos());
                        if (state.isAir() || Hands.hold(this.mc, player, toolFor(player, state, this.breakerShard))) {
                            Breaker.Result result = this.breaker.tick(this.mc);
                            if (result != Breaker.Result.RUNNING) {
                                BlockPos pos = this.breaker.pos();
                                this.breaker = null;
                                if (minable(level, pos) && this.breakTries.merge(pos.asLong(), 1, Integer::sum) >= 3) {
                                    this.unreachable.add(pos.asLong());
                                    this.feedback("gave-up", "Could not mine " + pos.toShortString() + ", leaving it", 40);
                                }

                                this.nextScan = 0L;
                            }
                        }
                    } else if (this.hop != null) {
                        Hop.Result result = this.hop.tick(this.mc);
                        if (result != Hop.Result.RUNNING) {
                            this.hop = null;
                            if (result == Hop.Result.FAILED) {
                                this.route = null;
                                this.noPlanUntil = this.tick + 20L;
                            }
                        }
                    } else if (amnEat.get() && Eater.hungry(player) && Eater.hasFood(player) && InventoryCalm.still(player)) {
                        this.release();
                        this.eater = new Eater();
                    } else if (this.mendDue(player)) {
                        this.mending = true;
                        this.mendStarted = this.tick;
                        this.feedback("mend", "Tool is worn, mending it with XP bottles", 200);
                    } else if (this.route != null) {
                        this.followRoute(level, player);
                    } else if (this.planner != null) {
                        this.followPlanner();
                    } else {
                        if (this.tick >= this.nextScan) {
                            this.nextScan = this.tick + 10L;
                            if (!this.pickLayer(level)) {
                                this.finish();
                                return;
                            }
                        }

                        this.dig(level, player);
                    }
                }
            }
        }

        private boolean pickLayer(ClientWorld level) {
            this.layerCells.clear();
            Mutable cursor = new Mutable();

            for (int y = this.max.getY(); y >= this.min.getY(); y--) {
                for (int x = this.min.getX(); x <= this.max.getX(); x++) {
                    for (int z = this.min.getZ(); z <= this.max.getZ(); z++) {
                        cursor.set(x, y, z);
                        long key = cursor.asLong();
                        if (!this.unreachable.contains(key) && level.isChunkLoaded(cursor) && minable(level, cursor)) {
                            if (this.holdsFluid(level, cursor)) {
                                if (this.holding.add(key)) {
                                    this.feedback("fluid", "Leaving " + cursor.toShortString() + ", it holds back lava or water", 100);
                                }
                            } else {
                                this.holding.remove(key);
                                this.layerCells.add(cursor.toImmutable());
                            }
                        }
                    }
                }

                if (!this.layerCells.isEmpty()) {
                    if (y != this.layer) {
                        this.layer = y;
                        this.planFails.clear();
                        this.feedback("layer", "Layer Y=" + y + ", " + this.layerCells.size() + (this.layerCells.size() == 1 ? " block" : " blocks"), 1);
                    }

                    return true;
                }
            }

            return false;
        }

        private void dig(ClientWorld level, ClientPlayerEntity player) {
            if (!this.layerCells.isEmpty()) {
                Vec3d eye = player.getEyePos();
                double reach = player.getBlockInteractionRange() - 0.3;
                List<BlockPos> near = new ArrayList<>();

                for (BlockPos pos : this.layerCells) {
                    if (pos.toCenterPos().distanceTo(eye) <= reach && minable(level, pos)) {
                        near.add(pos);
                    }
                }

                BlockPos under = player.getBlockPos().down();
                near.sort(
                    Comparator.<BlockPos>comparingInt(posx -> posx.equals(under) ? 1 : 0).thenComparingDouble(posx -> posx.toCenterPos().squaredDistanceTo(eye))
                );

                for (BlockPos posx : near) {
                    if (Aim.at(this.mc, posx) != null) {
                        BlockState state = level.getBlockState(posx);
                        this.breakerShard = amnUseShard.get() && this.cutInside(level, posx);
                        if (!Hands.hold(this.mc, player, toolFor(player, state, this.breakerShard))) {
                            return;
                        }

                        this.breaker = new Breaker(posx, true);
                        return;
                    }
                }

                if (this.tick >= this.noPlanUntil) {
                    List<StandPlanner.Target> targets = new ArrayList<>();
                    Vec3d at = player.getEntityPos();
                    List<BlockPos> sorted = new ArrayList<>(this.layerCells);
                    sorted.sort(Comparator.comparingDouble(posxx -> posxx.getSquaredDistance(at)));

                    for (BlockPos posxx : sorted) {
                        if (targets.size() >= 400) {
                            break;
                        }

                        targets.add(new StandPlanner.Target(posxx, level.getBlockState(posxx), StandPlanner.Use.BREAK));
                    }

                    this.planner = new StandPlanner(level, player, targets, feet -> false, null, null, null, null);
                    this.followPlanner();
                }
            }
        }

        private void followPlanner() {
            StandPlanner.Status status = this.planner.step(System.nanoTime() + 3000000L);
            if (status != StandPlanner.Status.RUNNING) {
                StandPlanner done = this.planner;
                this.planner = null;
                if ((status == StandPlanner.Status.FOUND || status == StandPlanner.Status.APPROACH) && !done.route().isEmpty()) {
                    this.route = done.route();
                    this.routeIndex = 0;
                    this.routeStart = this.mc.player == null ? null : this.mc.player.getBlockPos();
                } else {
                    this.noPlanUntil = this.tick + 40L;
                    boolean gaveUp = false;

                    for (BlockPos pos : this.layerCells) {
                        if (this.planFails.merge(pos.asLong(), 1, Integer::sum) >= 2) {
                            this.unreachable.add(pos.asLong());
                            gaveUp = true;
                        }
                    }

                    if (gaveUp) {
                        this.feedback("unreachable", "No spot gets at the rest of layer Y=" + this.layer + ", leaving those blocks", 40);
                    }

                    this.nextScan = 0L;
                }
            }
        }

        private void followRoute(ClientWorld level, ClientPlayerEntity player) {
            if (this.routeIndex >= this.route.size()) {
                this.route = null;
                this.nextScan = 0L;
            } else if (player.isOnGround()) {
                BlockPos expected = this.routeIndex == 0 ? this.routeStart : this.route.get(this.routeIndex - 1).pos();
                BlockPos at = player.getBlockPos();
                if (expected == null || at.getX() == expected.getX() && at.getZ() == expected.getZ() && Math.abs(at.getY() - expected.getY()) <= 1) {
                    StandPlanner.Step next = this.route.get(this.routeIndex++);
                    if (next.move() != StandPlanner.Move.WALK && next.move() != StandPlanner.Move.LEAP) {
                        this.route = null;
                        this.noPlanUntil = this.tick + 40L;
                    } else {
                        boolean through = next.move() == StandPlanner.Move.WALK
                            && this.routeIndex < this.route.size()
                            && this.route.get(this.routeIndex).move() == StandPlanner.Move.WALK;
                        this.hop = new Hop(next.pos(), through, next.move() == StandPlanner.Move.LEAP);
                        if (next.move() == StandPlanner.Move.WALK && (Walker.risky(level, at) || Walker.risky(level, next.pos()))) {
                            if (next.pos().getY() >= at.getY()) {
                                this.hop.careful();
                            } else {
                                this.hop.slow();
                            }
                        }
                    }
                } else {
                    this.release();
                    this.route = null;
                    this.noPlanUntil = this.tick + 10L;
                }
            }
        }

        private static boolean minable(ClientWorld level, BlockPos pos) {
            BlockState state = level.getBlockState(pos);
            return !state.isAir() && !(state.getBlock() instanceof FluidBlock) ? state.getHardness(level, pos) >= 0.0F : false;
        }

        private boolean holdsFluid(ClientWorld level, BlockPos pos) {
            if (!level.getBlockState(pos).getFluidState().isEmpty()) {
                return true;
            } else {
                for (Direction side : Direction.values()) {
                    if (side != Direction.DOWN && !level.getFluidState(pos.offset(side)).isEmpty()) {
                        return true;
                    }
                }

                return false;
            }
        }

        private boolean cutInside(ClientWorld level, BlockPos pos) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos cell = pos.add(dx, dy, dz);
                        if (!this.inside(cell)) {
                            return false;
                        }

                        if (minable(level, cell) && this.holdsFluid(level, cell)) {
                            return false;
                        }
                    }
                }
            }

            return true;
        }

        private boolean inside(BlockPos pos) {
            return this.min != null
                && pos.getX() >= this.min.getX()
                && pos.getX() <= this.max.getX()
                && pos.getY() >= this.min.getY()
                && pos.getY() <= this.max.getY()
                && pos.getZ() >= this.min.getZ()
                && pos.getZ() <= this.max.getZ();
        }

        private static Predicate<ItemStack> toolFor(ClientPlayerEntity player, BlockState state, boolean shard) {
            PlayerInventory inventory = player.getInventory();
            ItemStack best = ItemStack.EMPTY;
            float bestSpeed = 1.0F;

            for (int i = 0; i < 36; i++) {
                ItemStack stack = inventory.getStack(i);
                if (!stack.isEmpty() && isShard(stack) == shard) {
                    float speed = stack.getMiningSpeedMultiplier(state);
                    if (speed > bestSpeed || speed == bestSpeed && !best.isEmpty() && stack.isSuitableFor(state) && !best.isSuitableFor(state)) {
                        best = stack;
                        bestSpeed = speed;
                    }
                }
            }

            if (best.isEmpty()) {
                return stackx -> !isShard(stackx);
            } else {
                ItemStack chosen = best;
                return stackx -> ItemStack.areItemsAndComponentsEqual(stackx, chosen);
            }
        }

        static boolean isShard(ItemStack stack) {
            return stack.isIn(ItemTags.PICKAXES) && shardName(stack);
        }

        private boolean mendDue(ClientPlayerEntity player) {
            if (amnMend.get() && (Hands.has(player, XP) || XP.test(player.getOffHandStack()))) {
                ItemStack held = player.getMainHandStack();
                return held.isDamageable() && mendable(held) ? held.getMaxDamage() - held.getDamage() < amnMendBelow.get().floatValue() : false;
            } else {
                return false;
            }
        }

        private void mend(ClientPlayerEntity player) {
            ItemStack held = player.getMainHandStack();
            boolean repaired = held.isDamageable() && held.getDamage() == 0;
            boolean out = !XP.test(player.getOffHandStack()) && !Hands.has(player, XP);
            if (repaired || out || this.tick - this.mendStarted > 1200L || !held.isDamageable()) {
                this.mc.options.useKey.setPressed(false);
                this.mending = false;
                if (repaired) {
                    this.feedback("mended", "Tool mended", 200);
                } else if (out) {
                    this.feedback("no-xp", "Out of XP bottles, mining on", 200);
                }
            } else if (!XP.test(player.getOffHandStack())) {
                this.mc.options.useKey.setPressed(false);
                if (this.tick % 5L == 0L && InventoryCalm.still(player)) {
                    Hands.toOffhand(this.mc, player, XP);
                }
            } else {
                Aim.turn(this.mc, player.getYaw(), 80.0F, 22.0F);
                this.mc.options.useKey.setPressed(player.getPitch() > 60.0F);
            }
        }

        private static boolean mendable(ItemStack stack) {
            return stack.getEnchantments().getEnchantments().stream().anyMatch(enchantment -> enchantment.matchesKey(Enchantments.MENDING));
        }

        private int countLeft(ClientWorld level) {
            int count = 0;
            Mutable cursor = new Mutable();

            for (int y = this.min.getY(); y <= this.max.getY(); y++) {
                for (int x = this.min.getX(); x <= this.max.getX(); x++) {
                    for (int z = this.min.getZ(); z <= this.max.getZ(); z++) {
                        cursor.set(x, y, z);
                        if (level.isChunkLoaded(cursor) && minable(level, cursor)) {
                            count++;
                        }
                    }
                }
            }

            return count;
        }

        private void finish() {
            this.release();
            ClientWorld level = this.mc.world;
            int left = level == null ? 0 : this.countLeft(level);
            ModuleChat.Body body = ModuleChat.body().good("Area cleared").text(", " + Math.max(0, this.startCount - left) + " blocks mined.");
            if (!this.unreachable.isEmpty()) {
                body.text(" ")
                    .warn(this.unreachable.size() + (this.unreachable.size() == 1 ? " block" : " blocks") + " could not be reached")
                    .text(" (" + some(this.unreachable) + ").");
            }

            if (!this.holding.isEmpty()) {
                body.text(
                    " "
                        + this.holding.size()
                        + (this.holding.size() == 1 ? " block was" : " blocks were")
                        + " left to hold back lava or water ("
                        + some(this.holding)
                        + ")."
                );
            }

            this.say(body);
            Miner.this.areaMiner.set(false);
        }

        private static String some(Set<Long> keys) {
            List<String> shown = new ArrayList<>();

            for (long key : keys) {
                if (shown.size() == 4) {
                    break;
                }

                shown.add(BlockPos.fromLong(key).toShortString());
            }

            return String.join("; ", shown) + (keys.size() > 4 ? "; ..." : "");
        }

        void render(Render3DEvent event) {
            // vanilla only keeps gizmos made inside a collector scope; Meteor's 3D render event runs outside one
            try (net.minecraft.world.debug.gizmo.GizmoDrawing.CollectorScope scope = MinecraftClient.getInstance().worldRenderer.startDrawingGizmos()) {
                this.drawArea();
            }
        }

        private void drawArea() {
            if (this.picking != 0) {
                BlockPos aimed = this.aimedBlock();
                BlockPos from = this.picking == 2 ? this.firstPick : aimed;
                BlockPos to = aimed != null ? aimed : from;
                if (from != null) {
                    GizmoDrawing.box(
                        new Box(
                            Math.min(from.getX(), to.getX()),
                            Math.min(from.getY(), to.getY()),
                            Math.min(from.getZ(), to.getZ()),
                            Math.max(from.getX(), to.getX()) + 1,
                            Math.max(from.getY(), to.getY()) + 1,
                            Math.max(from.getZ(), to.getZ()) + 1
                        ),
                        DrawStyle.stroked(-11155201, 2.0F)
                    );
                    if (this.picking == 2) {
                        GizmoDrawing.box(new Box(this.firstPick), DrawStyle.stroked(-20416, 2.0F));
                    }
                }
            } else if (amnShowArea.get() && this.min != null) {
                GizmoDrawing.box(
                    new Box(this.min.getX(), this.min.getY(), this.min.getZ(), this.max.getX() + 1, this.max.getY() + 1, this.max.getZ() + 1),
                    DrawStyle.stroked(-11155201, 2.0F)
                );
                if (this.breaker != null) {
                    GizmoDrawing.box(this.breaker.pos(), DrawStyle.stroked(-20416, 2.0F));
                }
            }
        }

        void setCorner(Setting<String> corner, boolean looking) {
            ClientPlayerEntity player = this.mc.player;
            if (player != null) {
                BlockPos pos = player.getBlockPos();
                if (looking) {
                    if (!(this.mc.crosshairTarget instanceof BlockHitResult hit) || hit.getType() != Type.BLOCK) {
                        this.say(ModuleChat.body().warn("Look at a block first."));
                        return;
                    }

                    pos = hit.getBlockPos();
                }

                corner.set(pos.getX() + " " + pos.getY() + " " + pos.getZ());
                this.say(ModuleChat.body().text((corner == amnCorner1 ? "Corner 1" : "Corner 2") + " set to " + pos.toShortString() + "."));
            }
        }

        private static BlockPos parse(String text) {
            String[] parts = text.trim().replace(",", " ").split("\\s+");
            if (parts.length != 3) {
                return null;
            } else {
                try {
                    return new BlockPos(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
                } catch (NumberFormatException var3) {
                    return null;
                }
            }
        }

        private void release() {
            if (this.breaker != null) {
                this.breaker.release(this.mc);
            }

            this.breaker = null;
            if (this.hop != null) {
                this.hop.release(this.mc);
            }

            this.hop = null;
            if (this.eater != null) {
                this.eater.release(this.mc);
            }

            this.eater = null;
            this.mending = false;
            this.mc.options.useKey.setPressed(false);
            this.mc.options.forwardKey.setPressed(false);
            this.mc.options.backKey.setPressed(false);
            this.mc.options.leftKey.setPressed(false);
            this.mc.options.rightKey.setPressed(false);
            this.mc.options.jumpKey.setPressed(false);
            this.mc.options.sprintKey.setPressed(false);
            this.mc.options.sneakKey.setPressed(false);
            if (this.mc.interactionManager != null) {
                this.mc.interactionManager.cancelBlockBreaking();
            }
        }

        private void say(ModuleChat.Body body) {
            ModuleChat.send(Miner.this, body);
        }

        private void feedback(String key, String message, int minimumIntervalTicks) {
            if (amnChatFeedback.get()) {
                long last = this.lastFeedback.getOrDefault(key, -4611686018427387904L);
                if (this.tick - last >= minimumIntervalTicks) {
                    this.lastFeedback.put(key, this.tick);
                    ModuleChat.send(Miner.this, message);
                }
            }
        }

        /** A DonutSMP Shard pickaxe, by its name (was TunnelMinerModule.shardName). */
        private static boolean shardName(ItemStack stack) {
            String name = stack.getName().getString().toLowerCase(Locale.ROOT);
            return name.contains("shard") || name.contains("amethyst");
        }
    }
}
