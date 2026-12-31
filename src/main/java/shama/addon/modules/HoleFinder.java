package shama.addon.modules;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Map.Entry;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.BlockUpdateEvent;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.util.math.BlockPos.Mutable;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.chunk.ChunkSection;
import shama.addon.util.Bridge;

/**
 * Hole Finder — finds shafts somebody dug and then plugged behind them.
 *
 * A hole counts when an out-of-place block (cobble, obsidian, dirt) caps a narrow column of air.
 * Only the capping block itself is drawn, never the chunk it sits in, so you get the exact spot to
 * break rather than a box around sixteen blocks of ground.
 */
public class HoleFinder extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Double> chunkDelay = sg.add(new DoubleSetting.Builder()
        .name("chunk-delay")
        .description("Hold each newly arrived chunk this long before scanning it. Flying somewhere new delivers chunks faster than they can be checked, and the queue starts dropping the oldest ones before they are ever looked at. A short delay lets the backlog clear first, so nothing is thrown away unscanned. 0 scans as fast as it can.")
        .defaultValue(0.0).min(0).max(10).sliderRange(0, 3).decimalPlaces(1).build());


    private final Setting<Integer> sensitivity = sg.add(new IntSetting.Builder()
        .name("sensitivity")
        .description("How many covered holes a chunk needs before they're shown, out of 20. This also sets how deep a shaft has to be: five blocks at 1, twenty at 20. Low catches shallow plugs and single holes, high only reports serious dug-out shafts.")
        .defaultValue(5).min(1).max(20).sliderRange(1, 20).build());

    private final Setting<Integer> chunkRange = sg.add(new IntSetting.Builder()
        .name("chunk-range")
        .description("How far out to keep showing holes, in chunks.")
        .defaultValue(16).min(1).max(64).sliderRange(4, 32).build());

    private final Setting<Integer> scanRate = sg.add(new IntSetting.Builder()
        .name("scan-rate")
        .description("How many newly loaded chunks to check each tick. Lower this if the game stutters while flying.")
        .defaultValue(4).min(1).max(64).sliderRange(1, 16).build());

    private final Setting<Integer> maxWidth = sg.add(new IntSetting.Builder()
        .name("max-width")
        .description("Widest tunnel to treat as dug rather than natural. 3 covers everything people actually make: 1x1 ladder shafts, 2x1 and 3x1 corridors, and 3x3 rooms. Raise it for wider excavations, lower it to only catch tight shafts.")
        .defaultValue(3).min(1).max(8).sliderRange(1, 5).build());
    private final Setting<Integer> surfaceCapY = sg.add(new IntSetting.Builder()
        .name("surface-cap-y")
        .description("Above this height, a cap with open sky over it still counts — that is what a hole plugged flush with the ground looks like. Below it, a block with air above is just something sitting inside a shaft that is already open, so it is ignored.")
        .defaultValue(50).min(-64).max(320).sliderRange(0, 120).build());

    private final Setting<Boolean> obscureFills = sg.add(new BoolSetting.Builder()
        .name("obscure-fills")
        .description("Also count caps made of blocks that never form underground — planks, wool, concrete, terracotta, glass, bricks, copper, quartz and the rest. None of it generates down there, so a single one sealing a shaft is somebody's doing whatever the depth or shape. People plug a hole with whatever is in their hotbar, and it is usually not cobblestone.")
        .defaultValue(true).build());

    private final Setting<Boolean> stairs = sg.add(new BoolSetting.Builder()
        .name("stairs")
        .description("Also catch staircases. They step sideways as they go down, so their walls sit further out than a straight shaft's and would otherwise be missed.")
        .defaultValue(true).build());
    private final Setting<Boolean> chat = sg.add(new BoolSetting.Builder()
        .name("chat")
        .description("Print a message the first time each chunk's holes are found.")
        .defaultValue(false).build());

    private final SettingGroup sgPockets = settings.createGroup("Sealed Pockets");
    private final Setting<Boolean> sealedPockets = sgPockets.add(new BoolSetting.Builder()
        .name("sealed-pockets")
        .description("Find air that has been walled in completely — blocks on every side including above and below. Nothing in the world generates like that, so a sealed pocket is somebody hiding something: a buried chest, a covered entrance, or a stash sealed behind stone.")
        .defaultValue(false).build());
    private final Setting<Integer> maxPocketHeight = sgPockets.add(new IntSetting.Builder()
        .name("max-height")
        .description("Tallest pocket to count, in blocks. One or two is the giveaway — anything taller is usually just a cave.")
        .defaultValue(2).min(1).max(4).sliderRange(1, 3).visible(sealedPockets::get).build());
    private final Setting<Integer> pocketMinY = sgPockets.add(new IntSetting.Builder()
        .name("pocket-min-y")
        .description("Ignore pockets above this height. Sealed air near the surface is usually part of a build rather than something hidden.")
        .defaultValue(-64).min(-64).max(320).sliderRange(-64, 64).visible(sealedPockets::get).build());
    private final Setting<SettingColor> pocketColor = sgPockets.add(new ColorSetting.Builder()
        .name("pocket-color").description("Colour used for sealed pockets.")
        .defaultValue(new SettingColor(255, 220, 0, 220)).visible(sealedPockets::get).build());

    private final SettingGroup sgRender = settings.createGroup("Render");
    private final Setting<SettingColor> fillColor = sgRender.add(new ColorSetting.Builder()
        .name("fill-color").description("Colour of the filled faces on each capping block.")
        .defaultValue(new SettingColor(40, 90, 255, 90)).build());
    private final Setting<SettingColor> lineColor = sgRender.add(new ColorSetting.Builder()
        .name("line-color").description("Colour of the outline on each capping block.")
        .defaultValue(new SettingColor(60, 120, 255, 230)).build());
    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode").description("Outline only, filled sides only, or both.")
        .defaultValue(ShapeMode.Both).build());
    private final Setting<Boolean> tracers = sgRender.add(new BoolSetting.Builder()
        .name("tracers").description("Draw a line from you to each hole.").defaultValue(false).build());

    /** chunk key -> the capping blocks found in it */
    private final Map<Long, List<int[]>> holes = new ConcurrentHashMap<>();
    private final Map<Long, List<int[]>> pocketsByChunk = new ConcurrentHashMap<>();
    private final java.util.Set<Long> announced = ConcurrentHashMap.newKeySet();
    private record Queued(WorldChunk chunk, long arrived) {}
    private final ArrayDeque<Queued> pending = new ArrayDeque<>();
    private static final int MAX_PENDING = 512;
    private java.util.concurrent.ExecutorService scanner;

    public enum HeSMode {
        Holes("Holes"), All("All"), Holes_Tunnels("Holes + Tunnels"), Holes_Stairs("Holes + Stairs"), Tunnels_Stairs("Tunnels + Stairs"), Tunnels("Tunnels"), Stairs("Stairs");

        private final String label;

        HeSMode(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgHe = settings.createGroup("Hole ESP");
    private final Setting<Boolean> holeEsp = sgHe.add(new BoolSetting.Builder().name("hole-esp").description("Box player-dug vertical holes (1x1 and 3x1 shafts), tunnels and staircases in the chunks around you, scanned a few at a time and further ahead while you fly.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.esp.onEnable(); else this.esp.onDisable(); } }).build());
    private final Setting<HeSMode> heSMode = sgHe.add(new EnumSetting.Builder<HeSMode>().name("detection").description("What to look for: holes, tunnels, staircases, or a mix.").defaultValue(HeSMode.Holes).visible(holeEsp::get).onChanged(v -> this.esp.resetScan()).build());
    private final Setting<Integer> heSScanRadius = sgHe.add(new IntSetting.Builder().name("scan-radius").description("Chunks around you to scan.").defaultValue(8).range(1, 24).sliderRange(1, 24).visible(holeEsp::get).onChanged(v -> this.esp.resetScan()).build());
    private final Setting<Integer> heSChunksPerTick = sgHe.add(new IntSetting.Builder().name("chunks-tick").description("Most chunks to start scanning each tick.").defaultValue(64).range(1, 100).sliderRange(1, 100).visible(holeEsp::get).build());
    private final Setting<Integer> heSScanBudgetMs = sgHe.add(new IntSetting.Builder().name("scan-budget-ms").description("Milliseconds a tick the scan may use.").defaultValue(3).range(1, 10).sliderRange(1, 10).visible(holeEsp::get).build());
    private final Setting<Boolean> heSAirOnly = sgHe.add(new BoolSetting.Builder().name("only-air-blocks").description("Only count air as open space in tunnels and stairs, not grass, water and the like.").defaultValue(true).visible(holeEsp::get).onChanged(v -> this.esp.resetScan()).build());
    private final Setting<Integer> heSMinYOffset = sgHe.add(new IntSetting.Builder().name("min-y-offset").description("Skip this many blocks up from the bottom of the world.").defaultValue(0).range(0, 319).sliderRange(0, 319).visible(holeEsp::get).onChanged(v -> this.esp.resetScan()).build());
    private final Setting<Integer> heSMaxYOffset = sgHe.add(new IntSetting.Builder().name("max-y-offset").description("Skip this many blocks down from the top of the world.").defaultValue(0).range(0, 319).sliderRange(0, 319).visible(holeEsp::get).onChanged(v -> this.esp.resetScan()).build());
    private final Setting<Integer> heSMinHoleDepth = sgHe.add(new IntSetting.Builder().name("min-hole-depth").description("Shortest vertical hole to box.").defaultValue(4).range(1, 20).sliderRange(1, 20).visible(holeEsp::get).onChanged(v -> this.esp.resetScan()).build());
    private final Setting<Integer> heSMinTunnelLength = sgHe.add(new IntSetting.Builder().name("min-tunnel-length").description("Shortest tunnel to box.").defaultValue(3).range(1, 20).sliderRange(1, 20).visible(holeEsp::get).onChanged(v -> this.esp.resetScan()).build());
    private final Setting<Integer> heSMinTunnelHeight = sgHe.add(new IntSetting.Builder().name("min-tunnel-height").description("Lowest tunnel to box.").defaultValue(2).range(1, 10).sliderRange(1, 10).visible(holeEsp::get).onChanged(v -> this.esp.resetScan()).build());
    private final Setting<Integer> heSMaxTunnelHeight = sgHe.add(new IntSetting.Builder().name("max-tunnel-height").description("Tallest tunnel to box.").defaultValue(3).range(2, 10).sliderRange(2, 10).visible(holeEsp::get).onChanged(v -> this.esp.resetScan()).build());
    private final Setting<Integer> heSMinStairLength = sgHe.add(new IntSetting.Builder().name("min-stair-length").description("Fewest steps for a staircase.").defaultValue(3).range(1, 20).sliderRange(1, 20).visible(holeEsp::get).onChanged(v -> this.esp.resetScan()).build());
    private final Setting<Integer> heSMinStairHeight = sgHe.add(new IntSetting.Builder().name("min-stair-height").description("Lowest headroom over a staircase.").defaultValue(3).range(2, 10).sliderRange(2, 10).visible(holeEsp::get).onChanged(v -> this.esp.resetScan()).build());
    private final Setting<Integer> heSMaxStairHeight = sgHe.add(new IntSetting.Builder().name("max-stair-height").description("Most headroom over a staircase.").defaultValue(5).range(2, 10).sliderRange(2, 10).visible(holeEsp::get).onChanged(v -> this.esp.resetScan()).build());
    private final Setting<Boolean> heSFill = sgHe.add(new BoolSetting.Builder().name("fill").description("Fill the boxes.").defaultValue(true).visible(holeEsp::get).build());
    private final Setting<Boolean> heSOutline = sgHe.add(new BoolSetting.Builder().name("outline").description("Outline the boxes.").defaultValue(true).visible(holeEsp::get).build());
    private final Setting<Double> heSLineWidth = sgHe.add(new DoubleSetting.Builder().name("line-width").description("Outline thickness. 1.5 and below is the normal thin line.").defaultValue(1.5).range(0.5, 5).sliderRange(0.5, 5).decimalPlaces(1).visible(holeEsp::get).build());
    private final Setting<SettingColor> heSHoleLine = sgHe.add(new ColorSetting.Builder().name("1x1-line").description("Outline colour of 1x1 holes.").defaultValue(new SettingColor(255, 255, 255, 76)).visible(holeEsp::get).build());
    private final Setting<SettingColor> heSHoleFill = sgHe.add(new ColorSetting.Builder().name("1x1-fill").description("Fill colour of 1x1 holes.").defaultValue(new SettingColor(255, 255, 255, 79)).visible(holeEsp::get).build());
    private final Setting<SettingColor> heSHole3Line = sgHe.add(new ColorSetting.Builder().name("3x1-line").description("Outline colour of 3x1 holes.").defaultValue(new SettingColor(102, 102, 102, 38)).visible(holeEsp::get).build());
    private final Setting<SettingColor> heSHole3Fill = sgHe.add(new ColorSetting.Builder().name("3x1-fill").description("Fill colour of 3x1 holes.").defaultValue(new SettingColor(102, 102, 102, 38)).visible(holeEsp::get).build());
    private final Setting<SettingColor> heSTunnelLine = sgHe.add(new ColorSetting.Builder().name("tunnel-line").description("Outline colour of tunnels.").defaultValue(new SettingColor(0, 0, 255, 95)).visible(holeEsp::get).build());
    private final Setting<SettingColor> heSTunnelFill = sgHe.add(new ColorSetting.Builder().name("tunnel-fill").description("Fill colour of tunnels.").defaultValue(new SettingColor(0, 0, 255, 30)).visible(holeEsp::get).build());
    private final Setting<SettingColor> heSStairLine = sgHe.add(new ColorSetting.Builder().name("stair-line").description("Outline colour of staircases.").defaultValue(new SettingColor(255, 0, 255, 95)).visible(holeEsp::get).build());
    private final Setting<SettingColor> heSStairFill = sgHe.add(new ColorSetting.Builder().name("stair-fill").description("Fill colour of staircases.").defaultValue(new SettingColor(255, 0, 255, 30)).visible(holeEsp::get).build());

    private final HoleEsp esp = new HoleEsp();
    private final Bridge.Inbox espPackets = new Bridge.Inbox();

    public HoleFinder() {
        super(shama.addon.ShamaAddon.HUNT, "hole-finder++",
            "Finds shafts someone dug and then plugged behind them, and marks the exact block that caps each one.");
    }

    @Override
    public void onActivate() {
        espPackets.clear();
        if (holeEsp.get()) esp.onEnable();
        holes.clear(); pocketsByChunk.clear(); announced.clear();
        synchronized (pending) { pending.clear(); }
        scanner = java.util.concurrent.Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "shama-holefinder");
            t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
    }

    @Override
    public void onDeactivate() {
        esp.onDisable();
        espPackets.clear();
        if (scanner != null) { scanner.shutdownNow(); scanner = null; }
        synchronized (pending) { pending.clear(); }
        holes.clear(); pocketsByChunk.clear(); announced.clear();
    }

    /** How deep the air column must be: 5 at sensitivity 1, 20 at sensitivity 20. */
    private int holeDepth() {
        double t = (Math.max(1, Math.min(20, sensitivity.get())) - 1) / 19.0;
        return (int) Math.round(5 + t * 15);
    }

    @EventHandler
    private void onChunkData(ChunkDataEvent event) {
        if (!(event.chunk() instanceof WorldChunk chunk)) return;
        synchronized (pending) {
            if (pending.size() >= MAX_PENDING) pending.pollFirst();
            pending.addLast(new Queued(chunk, System.currentTimeMillis()));
        }
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        java.util.concurrent.ExecutorService s = scanner;
        if (s == null || s.isShutdown() || mc.player == null) return;

        int budget = scanRate.get();
        while (budget-- > 0) {
            WorldChunk c;
            synchronized (pending) {
                Queued head = pending.peekFirst();
                if (head == null) break;
                // the queue is oldest-first, so if the head is not ready none behind it are either
                if (System.currentTimeMillis() - head.arrived() < (long) (chunkDelay.get() * 1000)) break;
                c = pending.pollFirst().chunk();
            }
            if (c == null) break;
            s.submit(() -> { try { analyze(c); } catch (Throwable ignored) {} });
        }

        // forget chunks well outside the draw range so the map doesn't grow forever
        int pcx = mc.player.getChunkPos().x, pcz = mc.player.getChunkPos().z;
        int keep = chunkRange.get() + 12;
        holes.keySet().removeIf(k -> Math.abs(new ChunkPos(k).x - pcx) > keep
                                  || Math.abs(new ChunkPos(k).z - pcz) > keep);
    }

    private void analyze(WorldChunk chunk) {
        List<int[]> found = new ArrayList<>();
        List<int[]> pockets = new ArrayList<>();
        int bx = chunk.getPos().getStartX(), bz = chunk.getPos().getStartZ();
        int bottom = chunk.getBottomY() + 1, top = chunk.getTopYInclusive() - 1;
        int depth = holeDepth();                  // same for the whole chunk, so work it out once
        BlockPos.Mutable m = new BlockPos.Mutable();

        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            for (int y = bottom; y <= top; y++) {
                // a pocket you mined out, or a hole you filled in yourself, is yours
                if (sealedPockets.get() && y >= pocketMinY.get() && isSealedPocket(chunk, bx + x, y, bz + z, bottom, top)
                    && !shama.addon.util.SelfActivity.INSTANCE.brokenByMe(bx + x, y, bz + z))
                    pockets.add(new int[]{bx + x, y, bz + z});
                if (!isFillBlock(chunk, bx + x, y, bz + z)) continue;
                if (shama.addon.util.SelfActivity.INSTANCE.placedByMe(bx + x, y, bz + z)) continue;

                // The block has to be SEALING the shaft, not just sitting inside one that is already
                // open. If there is air above it, you are looking down an open hole at a block that
                // happens to be in it — which is not somebody plugging anything.
                if (y + 1 <= top && chunk.getBlockState(m.set(bx + x, y + 1, bz + z)).isAir()) {
                    // the one exception is a cap flush with the surface, where the sky is above it
                    boolean openToSky = true;
                    for (int u = y + 1; u <= Math.min(top, y + 6); u++) {
                        if (!chunk.getBlockState(m.set(bx + x, u, bz + z)).isAir()) { openToSky = false; break; }
                    }
                    if (!openToSky || y < surfaceCapY.get()) continue;
                }

                boolean deepEnough = true;
                for (int d = 1; d <= depth; d++) {
                    if (y - d < bottom || !chunk.getBlockState(m.set(bx + x, y - d, bz + z)).isAir()) { deepEnough = false; break; }
                }
                if (!deepEnough) continue;
                if (!isNarrowHole(chunk, bx + x, y - 1, bz + z)) continue;
                found.add(new int[]{bx + x, y, bz + z});
            }
        }

        long key = chunk.getPos().toLong();
        // The minimum is checked HERE, before anything is stored, so a chunk under the threshold
        // never gets highlighted at all.
        if (!pockets.isEmpty()) pocketsByChunk.put(key, pockets); else pocketsByChunk.remove(key);
        if (found.size() >= sensitivity.get()) {
            holes.put(key, found);
            if (chat.get() && announced.add(key))
                shama.addon.util.Chat.info("[HoleFinder] %d covered holes in chunk %d, %d",
                    found.size(), chunk.getPos().x, chunk.getPos().z);
        } else {
            holes.remove(key);
        }
    }

    /**
     * True when this air block is part of a pocket walled in on every side, no taller than the
     * limit. The bottom of the pocket is what gets reported, so a two-high pocket marks once.
     */
    /**
     * Is there a solid block here? Reads from the chunk being scanned, and steps into the
     * neighbouring chunk when the position falls outside it. A neighbour that is not loaded counts
     * as solid, so a pocket on the boundary is kept rather than thrown away for being half-unknown.
     */
    private boolean solidAt(WorldChunk chunk, BlockPos.Mutable m, int x, int y, int z) {
        int cx = x >> 4, cz = z >> 4;
        if (cx == chunk.getPos().x && cz == chunk.getPos().z) return !chunk.getBlockState(m.set(x, y, z)).isAir();
        if (mc.world == null) return true;
        var n = mc.world.getChunk(cx, cz, net.minecraft.world.chunk.ChunkStatus.FULL, false);
        if (!(n instanceof WorldChunk wc)) return true;          // not loaded: assume solid
        return !wc.getBlockState(m.set(x, y, z)).isAir();
    }

    private boolean airAt(WorldChunk chunk, BlockPos.Mutable m, int x, int y, int z) {
        return !solidAt(chunk, m, x, y, z);
    }

    private boolean isSealedPocket(WorldChunk chunk, int x, int y, int z, int bottom, int top) {
        BlockPos.Mutable m = new BlockPos.Mutable();
        if (!chunk.getBlockState(m.set(x, y, z)).isAir()) return false;
        if (y - 1 < bottom || airAt(chunk, m, x, y - 1, z)) return false;                      // floor must be solid

        // how tall is the column of air above this block
        int h = 1;
        while (y + h <= top && airAt(chunk, m, x, y + h, z)) {
            h++;
            if (h > maxPocketHeight.get()) return false;                                       // too tall, it is a cave
        }
        if (y + h > top || airAt(chunk, m, x, y + h, z)) return false;                          // must be capped

        // every side of every level has to be solid, or it opens into something
        for (int d = 0; d < h; d++) {
            if (airAt(chunk, m, x + 1, y + d, z)) return false;
            if (airAt(chunk, m, x - 1, y + d, z)) return false;
            if (airAt(chunk, m, x, y + d, z + 1)) return false;
            if (airAt(chunk, m, x, y + d, z - 1)) return false;
        }
        return true;
    }

    /**
     * A block used to cap a hole.
     *
     * Two kinds count. The first is the obvious patch job — cobble, obsidian, dirt — which does
     * occur naturally, so it is the depth and shape checks that make those worth anything.
     *
     * The second is the giveaway: blocks that do not generate underground at all. Terracotta,
     * concrete, wool, planks, bricks, glass, copper, netherrack in the Overworld — none of it forms
     * down there on its own, so a single one capping a shaft is somebody's doing regardless of how
     * deep the hole is or what shape it takes. People reach for whatever is in their hotbar when
     * they are sealing something behind them, and it is usually not cobblestone.
     */
    private boolean isFillBlock(WorldChunk chunk, int x, int y, int z) {
        String p = shama.addon.util.BlockPaths.of(chunk.getBlockState(new BlockPos(x, y, z)).getBlock());

        // patch-job blocks: common, and do occur naturally
        if (p.equals("cobblestone") || p.equals("mossy_cobblestone") || p.equals("cobbled_deepslate")
            || p.equals("obsidian") || p.equals("crying_obsidian")
            || p.equals("dirt") || p.equals("coarse_dirt") || p.equals("rooted_dirt") || p.equals("grass_block")
            || p.equals("netherrack") || p.equals("cobbled_deepslate") || p.equals("stone")) return true;

        if (!obscureFills.get()) return false;

        // things that never generate underground, so one of them alone is enough
        return p.endsWith("_planks") || p.endsWith("_wool") || p.endsWith("_concrete")
            || p.endsWith("_concrete_powder") || p.endsWith("_terracotta") || p.equals("terracotta")
            || p.endsWith("_glass") || p.equals("glass") || p.endsWith("_glass_pane")
            || p.endsWith("_stained_glass") || p.equals("bricks") || p.endsWith("_bricks")
            || p.equals("stone_bricks") || p.equals("smooth_stone") || p.equals("stone_slab")
            || p.endsWith("_slab") || p.endsWith("_stairs") || p.endsWith("_log") || p.endsWith("_wood")
            || p.equals("bookshelf") || p.equals("crafting_table") || p.equals("furnace")
            || p.equals("copper_block") || p.endsWith("_copper") || p.equals("iron_block")
            || p.equals("gold_block") || p.equals("diamond_block") || p.equals("netherite_block")
            || p.equals("quartz_block") || p.endsWith("_quartz") || p.equals("blackstone")
            || p.endsWith("_blackstone") || p.equals("basalt") || p.equals("smooth_basalt")
            || p.equals("purpur_block") || p.equals("end_stone") || p.equals("end_stone_bricks")
            || p.equals("prismarine") || p.endsWith("_prismarine") || p.equals("sea_lantern")
            || p.equals("glowstone") || p.equals("shroomlight") || p.equals("hay_block")
            || p.equals("packed_ice") || p.equals("blue_ice") || p.equals("snow_block")
            || p.equals("moss_block") || p.equals("mud_bricks") || p.equals("packed_mud");
    }

    /**
     * True when the air below is an enclosed dig rather than open cave. Accepts every shape people
     * actually make: 1x1 ladder shafts, 2x1 and 3x1 corridors, 3x3 rooms, and staircases (which
     * step sideways as they descend, so the walls sit further out on one axis).
     */
    private boolean isNarrowHole(WorldChunk chunk, int x, int y, int z) {
        int w = maxWidth.get();
        boolean boundedX = wallWithin(chunk, x, y, z, 1, 0, w) && wallWithin(chunk, x, y, z, -1, 0, w);
        boolean boundedZ = wallWithin(chunk, x, y, z, 0, 1, w) && wallWithin(chunk, x, y, z, 0, -1, w);
        if (boundedX && boundedZ) return true;                 // fully enclosed: 1x1 up to 3x3
        if (boundedX || boundedZ) return true;                 // corridor: 2x1, 3x1
        return stairs.get() && stairLike(chunk, x, y, z, w);
    }

    /** A staircase drops one block per step, so look for enclosing walls a little further out. */
    private boolean stairLike(WorldChunk chunk, int x, int y, int z, int w) {
        int reach = w + 2;
        boolean x1 = wallWithin(chunk, x, y, z, 1, 0, reach), x2 = wallWithin(chunk, x, y, z, -1, 0, reach);
        boolean z1 = wallWithin(chunk, x, y, z, 0, 1, reach), z2 = wallWithin(chunk, x, y, z, 0, -1, reach);
        return (x1 && x2) || (z1 && z2);
    }

    private boolean wallWithin(WorldChunk chunk, int x, int y, int z, int dx, int dz, int max) {
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int i = 1; i <= max; i++) {
            if (!chunk.getBlockState(m.set(x + dx * i, y, z + dz * i)).isAir()) return true;
        }
        return false;
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.player == null || (holes.isEmpty() && pocketsByChunk.isEmpty())) return;
        int pcx = mc.player.getChunkPos().x, pcz = mc.player.getChunkPos().z;
        int r = chunkRange.get();
        SettingColor fc = fillColor.get(), lc = lineColor.get();
        Color fill = new Color(fc.r, fc.g, fc.b, fc.a), line = new Color(lc.r, lc.g, lc.b, lc.a);
        var cam = meteordevelopment.meteorclient.utils.render.RenderUtils.center;

        if (sealedPockets.get()) {
            SettingColor pc = pocketColor.get();
            Color pf = new Color(pc.r, pc.g, pc.b, 70), pl = new Color(pc.r, pc.g, pc.b, pc.a);
            for (Map.Entry<Long, List<int[]>> e : pocketsByChunk.entrySet()) {
                ChunkPos cp = new ChunkPos(e.getKey());
                if (Math.abs(cp.x - pcx) > r || Math.abs(cp.z - pcz) > r) continue;
                for (int[] b : e.getValue())
                    event.renderer.box(b[0], b[1], b[2], b[0] + 1, b[1] + 1, b[2] + 1, pf, pl, shapeMode.get(), 0);
            }
        }
        for (Map.Entry<Long, List<int[]>> e : holes.entrySet()) {
            ChunkPos cp = new ChunkPos(e.getKey());
            if (Math.abs(cp.x - pcx) > r || Math.abs(cp.z - pcz) > r) continue;
            for (int[] b : e.getValue()) {
                // only the capping block, never a box around the whole chunk
                event.renderer.box(b[0], b[1], b[2], b[0] + 1, b[1] + 1, b[2] + 1, fill, line, shapeMode.get(), 0);
                if (tracers.get())
                    event.renderer.line(cam.x, cam.y, cam.z, b[0] + 0.5, b[1] + 0.5, b[2] + 0.5, line);
            }
        }
    }

    @Override
    public String getInfoString() {
        int n = 0;
        for (List<int[]> l : holes.values()) n += l.size();
        return n == 0 ? null : Integer.toString(n);
    }

    @EventHandler
    private void onHoleEspTick(TickEvent.Pre event) {
        espPackets.drain(packet -> {
            if (holeEsp.get()) esp.onPacketApplied(packet);
        });
        if (holeEsp.get()) esp.onTick();
    }

    @EventHandler
    private void onHoleEspPacket(PacketEvent.Receive event) {
        if (holeEsp.get() && event.packet instanceof net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket) espPackets.offer(event.packet);
    }

    @EventHandler
    private void onHoleEspBlock(BlockUpdateEvent event) {
        if (holeEsp.get()) esp.onBlockUpdate(event);
    }

    @EventHandler
    private void onHoleEspRender(Render3DEvent event) {
        if (holeEsp.get()) esp.onRender3D(event);
    }

    /** Hole ESP. Scans loaded chunks around you a few at a time inside the performance++ budget and boxes vertical holes (1x1 and 3x1), dug tunnels and staircases, scanning further ahead while you fly. */
    private final class HoleEsp {
        private static final String MODE_ALL = "All";
        private static final String MODE_HOLES_TUNNELS = "Holes + Tunnels";
        private static final String MODE_HOLES_STAIRS = "Holes + Stairs";
        private static final String MODE_TUNNELS_STAIRS = "Tunnels + Stairs";
        private static final String MODE_HOLES = "Holes";
        private static final String MODE_TUNNELS = "Tunnels";
        private static final String MODE_STAIRS = "Stairs";
        private static final int TYPE_HOLE = 0;
        private static final int TYPE_HOLE_3X1 = 1;
        private static final int TYPE_TUNNEL = 2;
        private static final int TYPE_STAIR = 3;
        private static final int MAX_HITS_PER_CHUNK = 1024;
        private static final int MAX_RENDER_BOXES = 8192;
        private static final int HOLE_GRID_W = 20;
        private static final int ELYTRA_REFRESH_TICKS = 5;
        private static final int NORMAL_REFRESH_TICKS = 20;
        private static final float ELYTRA_SCAN_RADIUS = 12.0F;
        private static final float ELYTRA_SCAN_BUDGET_MS = 8.0F;
        private static final int[][] HORIZONTAL_DIRS = new int[][]{{1, 0}, {-1, 0}, {0, -1}, {0, 1}};
        private static final ThreadLocal<Mutable> PASSABLE_POS = ThreadLocal.withInitial(Mutable::new);
        private final ConcurrentHashMap<Long, List<HoleEsp.Hit>> chunkCache = new ConcurrentHashMap<>();
        private final Queue<Long> scanQueue = new ConcurrentLinkedQueue<>();
        private final Set<Long> queued = ConcurrentHashMap.newKeySet();
        private long lastPlayerChunk = Long.MIN_VALUE;
        private int refreshTicks = 0;
        private ClientWorld sessionLevel;
        private boolean lastOptimized;
        private HoleEsp.FastHoleScan activeScan;
        private boolean[] passableBuffer = new boolean[0];
        void onEnable() {
            this.resetScan();
        }

        void resetScan() {
            this.lastPlayerChunk = Long.MIN_VALUE;
            this.refreshTicks = 0;
            this.chunkCache.clear();
            this.scanQueue.clear();
            this.queued.clear();
            this.activeScan = null;
        }
        void onDisable() {
            this.resetScan();
            this.sessionLevel = null;
            this.passableBuffer = new boolean[0];
        }
        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            boolean optimized = Performance.optimizationsEnabled();
            if (this.lastOptimized != optimized || this.sessionLevel != mc.world) {
                this.resetScan();
            }

            this.lastOptimized = optimized;
            this.sessionLevel = mc.world;
            if (mc.world != null && mc.player != null) {
                int cx = mc.player.getBlockX() >> 4;
                int cz = mc.player.getBlockZ() >> 4;
                long curChunk = ChunkPos.toLong(cx, cz);
                int radius = this.scanRadius(mc);
                boolean fastTravel = isFastTravel(mc);
                boolean periodicRefresh = ++this.refreshTicks >= (fastTravel ? 5 : 20);
                if (curChunk != this.lastPlayerChunk || periodicRefresh) {
                    this.refreshTicks = 0;
                    this.lastPlayerChunk = curChunk;
                    this.chunkCache.keySet().removeIf(keyx -> {
                        int kx = chunkX(keyx);
                        int kz = chunkZ(keyx);
                        return Math.abs(kx - cx) > radius || Math.abs(kz - cz) > radius;
                    });
                    List<long[]> toQueue = new ArrayList<>();
                    Vec3d velocity = mc.player.getVelocity();
                    double vx = velocity.x;
                    double vz = velocity.z;
                    double horizontalSpeed = Math.sqrt(vx * vx + vz * vz);
                    if (horizontalSpeed > 1.0E-4) {
                        vx /= horizontalSpeed;
                        vz /= horizontalSpeed;
                    }

                    for (int x = cx - radius; x <= cx + radius; x++) {
                        for (int z = cz - radius; z <= cz + radius; z++) {
                            long key = ChunkPos.toLong(x, z);
                            if (!this.chunkCache.containsKey(key)
                                && !this.queued.contains(key)
                                && (this.activeScan == null || this.activeScan.key != key)
                                && mc.world.getChunkManager().isChunkLoaded(x, z)) {
                                int dx = x - cx;
                                int dz = z - cz;
                                long distScore = (dx * dx + dz * dz) * 1024L;
                                long aheadScore = fastTravel ? Math.round((dx * vx + dz * vz) * 1536.0) : 0L;
                                toQueue.add(new long[]{key, distScore - aheadScore});
                            }
                        }
                    }

                    toQueue.sort(Comparator.comparingLong(a -> a[1]));

                    for (long[] entry : toQueue) {
                        this.scanQueue.add(entry[0]);
                        this.queued.add(entry[0]);
                    }
                }

                int chunksPerTick = Math.max(1, Math.round(heSChunksPerTick.get().floatValue()));
                float budgetMs = fastTravel && !optimized ? Math.max(heSScanBudgetMs.get().floatValue(), 8.0F) : heSScanBudgetMs.get().floatValue();
                long requested = (long)(Math.max(1.0F, budgetMs) * 1000000.0F);
                long deadline = optimized ? Performance.PerformanceBudget.acquire(requested) : System.nanoTime() + requested;
                long started = System.nanoTime();
                if (started < deadline) {
                    try {
                        int i = 0;

                        while (i < chunksPerTick && System.nanoTime() < deadline) {
                            if (this.activeScan != null) {
                                if (!this.activeScan.validFor(mc.world, cx, cz, radius)) {
                                    int sx = this.activeScan.chunk.getPos().x;
                                    int sz = this.activeScan.chunk.getPos().z;
                                    long key = this.activeScan.key;
                                    this.activeScan = null;
                                    if (Math.abs((long)sx - cx) <= radius
                                        && Math.abs((long)sz - cz) <= radius
                                        && mc.world.getChunkManager().isChunkLoaded(sx, sz)
                                        && this.queued.add(key)) {
                                        this.scanQueue.add(key);
                                    }
                                } else if (this.activeScan.step()) {
                                    this.storeHits(this.activeScan.key, this.activeScan.hits);
                                    this.activeScan = null;
                                    i++;
                                }
                            } else {
                                Long key = this.scanQueue.poll();
                                if (key == null) {
                                    break;
                                }

                                this.queued.remove(key);
                                int sx = chunkX(key);
                                int sz = chunkZ(key);
                                if (mc.world.getChunkManager().isChunkLoaded(sx, sz)) {
                                    this.scanChunk(mc.world, sx, sz, key);
                                }

                                if (this.activeScan == null) {
                                    i++;
                                }
                            }
                        }
                    } finally {
                        if (optimized) {
                            Performance.PerformanceBudget.record(started);
                        }
                    }
                }
            }
        }
        void onPacketApplied(net.minecraft.network.packet.Packet<?> incoming) {
            if (incoming instanceof ChunkDataS2CPacket chunk) {
                this.invalidateAround(chunk.getChunkX(), chunk.getChunkZ());
            }
        }

        private void invalidateAround(int cx, int cz) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.player != null) {
                int radius = this.scanRadius(mc) + 1;
                if (Math.abs((long)cx - (mc.player.getBlockX() >> 4)) <= radius && Math.abs((long)cz - (mc.player.getBlockZ() >> 4)) <= radius) {
                    for (int x = cx - 1; x <= cx + 1; x++) {
                        for (int z = cz - 1; z <= cz + 1; z++) {
                            long key = ChunkPos.toLong(x, z);
                            boolean known = this.chunkCache.containsKey(key);
                            if (this.activeScan != null && this.activeScan.key == key) {
                                this.activeScan = null;
                                known = true;
                            }

                            if (known && this.queued.add(key)) {
                                this.scanQueue.add(key);
                            }
                        }
                    }

                    this.lastPlayerChunk = Long.MIN_VALUE;
                }
            }
        }
        void onBlockUpdate(meteordevelopment.meteorclient.events.world.BlockUpdateEvent event) {
            if (event.pos != null) {
                this.invalidateAround(event.pos.getX() >> 4, event.pos.getZ() >> 4);
            }
        }
        void onRender3D(meteordevelopment.meteorclient.events.render.Render3DEvent event) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.player != null) {
                boolean fill = heSFill.get();
                boolean outline = heSOutline.get();
                if (fill || outline) {
                    int px = mc.player.getBlockX() >> 4;
                    int pz = mc.player.getBlockZ() >> 4;
                    int radius = this.scanRadius(mc);
                    float lineWidth = heSLineWidth.get().floatValue();
                    int rendered = 0;

                    for (Entry<Long, List<HoleEsp.Hit>> entry : this.chunkCache.entrySet()) {
                        long key = entry.getKey();
                        if (Math.abs(chunkX(key) - px) <= radius && Math.abs(chunkZ(key) - pz) <= radius) {
                            for (HoleEsp.Hit hit : entry.getValue()) {
                                if (++rendered > 8192) {
                                    return;
                                }

                                meteordevelopment.meteorclient.utils.render.color.Color line = new meteordevelopment.meteorclient.utils.render.color.Color(this.lineColor(hit.type()));
                                meteordevelopment.meteorclient.utils.render.color.Color side = new meteordevelopment.meteorclient.utils.render.color.Color(this.fillColor(hit.type()));
                                boolean thick = outline && lineWidth > THIN_LINE;
                                if (fill || !thick) {
                                    meteordevelopment.meteorclient.renderer.ShapeMode shape = !fill ? meteordevelopment.meteorclient.renderer.ShapeMode.Lines : (!outline || thick ? meteordevelopment.meteorclient.renderer.ShapeMode.Sides : meteordevelopment.meteorclient.renderer.ShapeMode.Both);
                                    event.renderer.box(hit.box(), side, line, shape, 0);
                                }
                                if (thick) thickBox(mc, hit.box(), line.getPacked(), lineWidth);
                            }
                        }
                    }
                }
            }
        }

        /** The width Meteor's own lines have; anything above it is drawn with the game's lines, which can be thicker. */
        private static final float THIN_LINE = 1.5F;

        private static void thickBox(MinecraftClient mc, net.minecraft.util.math.Box box, int argb, float width) {
            try (net.minecraft.world.debug.gizmo.GizmoDrawing.CollectorScope scope = mc.worldRenderer.startDrawingGizmos()) {
                net.minecraft.world.debug.gizmo.GizmoDrawing.box(box, net.minecraft.client.render.DrawStyle.stroked(argb, width)).ignoreOcclusion();
            }
        }

        private void scanChunk(ClientWorld level, int chunkX, int chunkZ, long chunkKey) {
            WorldChunk chunk = level.getChunkManager().getWorldChunk(chunkX, chunkZ);
            if (chunk != null) {
                int baseX = chunkX << 4;
                int baseZ = chunkZ << 4;
                int minBuildY = level.getDimension().comp_651();
                int maxBuildY = minBuildY + chunk.getSectionArray().length * 16;
                int minY = Math.min(maxBuildY - 1, minBuildY + Math.round(heSMinYOffset.get().floatValue()));
                int maxY = Math.max(minY + 1, maxBuildY - Math.round(heSMaxYOffset.get().floatValue()));
                HoleEsp.Mode mode = this.currentMode();
                boolean airOnly = heSAirOnly.get();
                if (mode.holes() && !mode.tunnels() && !mode.stairs()) {
                    if (Performance.optimizationsEnabled()) {
                        this.activeScan = new HoleEsp.FastHoleScan(chunk, chunkKey, baseX, baseZ, minY, maxY);
                    } else {
                        this.storeHits(chunkKey, this.holeHits(level, baseX, baseZ, minY, maxY));
                    }
                } else {
                    List<HoleEsp.Hit> hits = (List<HoleEsp.Hit>)(mode.holes() ? this.holeHits(level, baseX, baseZ, minY, maxY) : new ArrayList<>());
                    Set<String> seen = new HashSet<>();
                    Mutable pos = new Mutable();
                    ChunkSection[] sections = chunk.getSectionArray();

                    for (int si = 0; si < sections.length; si++) {
                        ChunkSection section = sections[si];
                        if (section != null && !section.isEmpty()) {
                            int sectionBaseY = minBuildY + si * 16;

                            for (int ly = 0; ly < 16; ly++) {
                                int y = sectionBaseY + ly;
                                if (y > minY && y < maxY) {
                                    for (int z = 0; z < 16; z++) {
                                        for (int x = 0; x < 16; x++) {
                                            int wx = baseX + x;
                                            int wz = baseZ + z;
                                            pos.set(wx, y, wz);
                                            if (isPassable(level, pos, airOnly)) {
                                                if (mode.tunnels()) {
                                                    this.checkTunnelStarts(level, pos, airOnly, hits, seen);
                                                }

                                                if (mode.stairs()) {
                                                    this.checkStaircaseStarts(level, pos, airOnly, hits, seen);
                                                }

                                                if (hits.size() >= 1024) {
                                                    this.chunkCache.put(chunkKey, List.copyOf(hits));
                                                    return;
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    this.storeHits(chunkKey, hits);
                }
            }
        }

        private void storeHits(long key, List<HoleEsp.Hit> hits) {
            this.chunkCache.put(key, List.copyOf(hits));
        }

        private List<HoleEsp.Hit> holeHits(ClientWorld level, int baseX, int baseZ, int minY, int maxY) {
            List<HoleEsp.Hit> hits = new ArrayList<>();
            int gridMinY = minY - 1;
            int yCount = maxY - gridMinY + 1;
            if (yCount <= 1) {
                return hits;
            } else {
                boolean[] open = new boolean[yCount * 20 * 20];
                Mutable pos = new Mutable();

                for (int yi = 0; yi < yCount; yi++) {
                    int y = gridMinY + yi;
                    int yBase = yi * 20 * 20;

                    for (int lz = -1; lz <= 18; lz++) {
                        int zBase = yBase + (lz + 1) * 20;

                        for (int lx = -1; lx <= 18; lx++) {
                            pos.set(baseX + lx, y, baseZ + lz);
                            open[zBase + lx + 1] = isOpen(level, pos);
                        }
                    }
                }

                int minDepth = Math.round(heSMinHoleDepth.get().floatValue());
                Set<String> seen = new HashSet<>();

                for (int column = 0; column < 256 && hits.size() < 1024; column++) {
                    shaftsInColumn(open, column & 15, column >> 4, gridMinY, minY, maxY, minDepth, baseX, baseZ, hits, seen);
                }

                return hits;
            }
        }

        private static void shaftsInColumn(
            boolean[] grid, int lx, int lz, int gridMinY, int minY, int maxY, int minDepth, int baseX, int baseZ, List<HoleEsp.Hit> hits, Set<String> seen
        ) {
            int x = baseX + lx;
            int z = baseZ + lz;
            int single = 0;
            int alongX = 0;
            int alongZ = 0;

            for (int y = minY; y <= maxY; y++) {
                boolean inside = y < maxY;
                if (inside && walled1x1(grid, y, lx, lz, gridMinY)) {
                    single++;
                } else {
                    single = endShaft(single, y, minDepth, hits, seen, x, z, 1, 1, 0);
                }

                if (inside && walled3x1X(grid, y, lx, lz, gridMinY)) {
                    alongX++;
                } else {
                    alongX = endShaft(alongX, y, minDepth, hits, seen, x, z, 3, 1, 1);
                }

                if (inside && walled3x1Z(grid, y, lx, lz, gridMinY)) {
                    alongZ++;
                } else {
                    alongZ = endShaft(alongZ, y, minDepth, hits, seen, x, z, 1, 3, 1);
                }
            }
        }

        private static int endShaft(int run, int top, int minDepth, List<HoleEsp.Hit> hits, Set<String> seen, int x, int z, int width, int length, int type) {
            if (run >= minDepth) {
                addHit(hits, seen, new Box(x, top - run, z, x + width, top, z + length), type);
            }

            return 0;
        }

        private static boolean walled1x1(boolean[] grid, int y, int lx, int lz, int gridMinY) {
            return grid(grid, y, lx, lz, gridMinY)
                && !grid(grid, y, lx - 1, lz, gridMinY)
                && !grid(grid, y, lx + 1, lz, gridMinY)
                && !grid(grid, y, lx, lz - 1, gridMinY)
                && !grid(grid, y, lx, lz + 1, gridMinY);
        }

        private static boolean walled3x1X(boolean[] grid, int y, int lx, int lz, int gridMinY) {
            return grid(grid, y, lx, lz, gridMinY)
                && grid(grid, y, lx + 1, lz, gridMinY)
                && grid(grid, y, lx + 2, lz, gridMinY)
                && !grid(grid, y, lx - 1, lz, gridMinY)
                && !grid(grid, y, lx + 3, lz, gridMinY)
                && !grid(grid, y, lx, lz - 1, gridMinY)
                && !grid(grid, y, lx, lz + 1, gridMinY)
                && !grid(grid, y, lx + 1, lz - 1, gridMinY)
                && !grid(grid, y, lx + 1, lz + 1, gridMinY)
                && !grid(grid, y, lx + 2, lz - 1, gridMinY)
                && !grid(grid, y, lx + 2, lz + 1, gridMinY);
        }

        private static boolean walled3x1Z(boolean[] grid, int y, int lx, int lz, int gridMinY) {
            return grid(grid, y, lx, lz, gridMinY)
                && grid(grid, y, lx, lz + 1, gridMinY)
                && grid(grid, y, lx, lz + 2, gridMinY)
                && !grid(grid, y, lx, lz - 1, gridMinY)
                && !grid(grid, y, lx, lz + 3, gridMinY)
                && !grid(grid, y, lx - 1, lz, gridMinY)
                && !grid(grid, y, lx + 1, lz, gridMinY)
                && !grid(grid, y, lx - 1, lz + 1, gridMinY)
                && !grid(grid, y, lx + 1, lz + 1, gridMinY)
                && !grid(grid, y, lx - 1, lz + 2, gridMinY)
                && !grid(grid, y, lx + 1, lz + 2, gridMinY);
        }

        private static boolean grid(boolean[] grid, int y, int lx, int lz, int gridMinY) {
            int yi = y - gridMinY;
            return grid[yi * 20 * 20 + (lz + 1) * 20 + lx + 1];
        }

        private void checkTunnelStarts(ClientWorld level, BlockPos pos, boolean airOnly, List<HoleEsp.Hit> hits, Set<String> seen) {
            int minLength = Math.round(heSMinTunnelLength.get().floatValue());

            for (int[] dir : HORIZONTAL_DIRS) {
                Mutable previous = new Mutable(pos.getX() - dir[0], pos.getY(), pos.getZ() - dir[1]);
                if (!this.isTunnelSection(level, previous, dir, airOnly)) {
                    Mutable current = new Mutable(pos.getX(), pos.getY(), pos.getZ());
                    BlockPos start = null;
                    BlockPos end = null;
                    int steps = 0;
                    int maxHeight = 0;
                    if (this.isTunnelSection(level, current, dir, airOnly)) {
                        start = current.toImmutable();
                    }

                    while (this.isTunnelSection(level, current, dir, airOnly)) {
                        maxHeight = Math.max(maxHeight, this.getTunnelHeight(level, current, airOnly));
                        end = current.toImmutable();
                        current.move(dir[0], 0, dir[1]);
                        steps++;
                    }

                    if (start != null && end != null && steps >= minLength) {
                        addHit(
                            hits,
                            seen,
                            new Box(
                                Math.min(start.getX(), end.getX()),
                                start.getY(),
                                Math.min(start.getZ(), end.getZ()),
                                Math.max(start.getX(), end.getX()) + 1,
                                start.getY() + maxHeight,
                                Math.max(start.getZ(), end.getZ()) + 1
                            ),
                            2
                        );
                    }
                }
            }
        }

        private void checkStaircaseStarts(ClientWorld level, BlockPos pos, boolean airOnly, List<HoleEsp.Hit> hits, Set<String> seen) {
            int minLength = Math.round(heSMinStairLength.get().floatValue());

            for (int[] dir : HORIZONTAL_DIRS) {
                Mutable previous = new Mutable(pos.getX() - dir[0], pos.getY() - 1, pos.getZ() - dir[1]);
                if (!this.isStaircaseSection(level, previous, dir, airOnly)) {
                    Mutable current = new Mutable(pos.getX(), pos.getY(), pos.getZ());
                    int steps = 0;

                    List<Box> boxes;
                    for (boxes = new ArrayList<>(); this.isStaircaseSection(level, current, dir, airOnly); steps++) {
                        int height = this.getStaircaseHeight(level, current, airOnly);
                        boxes.add(new Box(current.getX(), current.getY(), current.getZ(), current.getX() + 1, current.getY() + height, current.getZ() + 1));
                        current.move(dir[0], 1, dir[1]);
                    }

                    if (steps >= minLength) {
                        for (Box box : boxes) {
                            addHit(hits, seen, box, 3);
                        }
                    }
                }
            }
        }

        private boolean isTunnelSection(ClientWorld level, BlockPos pos, int[] dir, boolean airOnly) {
            int height = this.getTunnelHeight(level, pos, airOnly);
            if (height >= Math.round(heSMinTunnelHeight.get().floatValue()) && height <= Math.round(heSMaxTunnelHeight.get().floatValue())) {
                if (!isPassable(level, pos.getX(), pos.getY() - 1, pos.getZ(), airOnly) && !isPassable(level, pos.getX(), pos.getY() + height, pos.getZ(), airOnly)
                    )
                 {
                    boolean alongX = dir[0] != 0;

                    for (int i = 0; i < height; i++) {
                        int y = pos.getY() + i;
                        if (alongX) {
                            if (isPassable(level, pos.getX(), y, pos.getZ() - 1, airOnly) || isPassable(level, pos.getX(), y, pos.getZ() + 1, airOnly)) {
                                return false;
                            }
                        } else if (isPassable(level, pos.getX() - 1, y, pos.getZ(), airOnly) || isPassable(level, pos.getX() + 1, y, pos.getZ(), airOnly)) {
                            return false;
                        }
                    }

                    return true;
                } else {
                    return false;
                }
            } else {
                return false;
            }
        }

        private boolean isStaircaseSection(ClientWorld level, BlockPos pos, int[] dir, boolean airOnly) {
            int height = this.getStaircaseHeight(level, pos, airOnly);
            if (height >= Math.round(heSMinStairHeight.get().floatValue()) && height <= Math.round(heSMaxStairHeight.get().floatValue())) {
                if (!isPassable(level, pos.getX(), pos.getY() - 1, pos.getZ(), airOnly) && !isPassable(level, pos.getX(), pos.getY() + height, pos.getZ(), airOnly)
                    )
                 {
                    boolean alongX = dir[0] != 0;

                    for (int i = 0; i < height; i++) {
                        int y = pos.getY() + i;
                        if (alongX) {
                            if (isPassable(level, pos.getX(), y, pos.getZ() - 1, airOnly) || isPassable(level, pos.getX(), y, pos.getZ() + 1, airOnly)) {
                                return false;
                            }
                        } else if (isPassable(level, pos.getX() - 1, y, pos.getZ(), airOnly) || isPassable(level, pos.getX() + 1, y, pos.getZ(), airOnly)) {
                            return false;
                        }
                    }

                    return true;
                } else {
                    return false;
                }
            } else {
                return false;
            }
        }

        private int getTunnelHeight(ClientWorld level, BlockPos pos, boolean airOnly) {
            int height = 0;
            int max = Math.round(heSMaxTunnelHeight.get().floatValue());

            while (height < max && isPassable(level, pos.getX(), pos.getY() + height, pos.getZ(), airOnly)) {
                height++;
            }

            return height;
        }

        private int getStaircaseHeight(ClientWorld level, BlockPos pos, boolean airOnly) {
            int height = 0;
            int max = Math.round(heSMaxStairHeight.get().floatValue());

            while (height < max && isPassable(level, pos.getX(), pos.getY() + height, pos.getZ(), airOnly)) {
                height++;
            }

            return height;
        }

        private static boolean isOpen(ClientWorld level, BlockPos pos) {
            BlockState state = level.getBlockState(pos);
            return state.isAir() || state.getCollisionShape(level, pos).isEmpty();
        }

        private static boolean isPassable(ClientWorld level, int x, int y, int z, boolean airOnly) {
            return isPassable(level, PASSABLE_POS.get().set(x, y, z), airOnly);
        }

        private static boolean isPassable(ClientWorld level, BlockPos pos, boolean airOnly) {
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                return true;
            } else if (airOnly) {
                return false;
            } else {
                VoxelShape shape = state.getCollisionShape(level, pos);
                return shape.isEmpty() || !VoxelShapes.fullCube().equals(shape);
            }
        }

        private static void addHit(List<HoleEsp.Hit> hits, Set<String> seen, Box box, int type) {
            String key = type + ":" + box.minX + "," + box.minY + "," + box.minZ + "," + box.maxX + "," + box.maxY + "," + box.maxZ;
            if (seen.add(key)) {
                for (HoleEsp.Hit hit : hits) {
                    if (hit.type() == type && hit.box().intersects(box)) {
                        return;
                    }
                }

                hits.add(new HoleEsp.Hit(box, type));
            }
        }

        private HoleEsp.Mode currentMode() {
            String mode = heSMode.get().toString();

            return switch (mode) {
                case "Holes + Tunnels" -> new HoleEsp.Mode(true, true, false);
                case "Holes + Stairs" -> new HoleEsp.Mode(true, false, true);
                case "Tunnels + Stairs" -> new HoleEsp.Mode(false, true, true);
                case "Holes" -> new HoleEsp.Mode(true, false, false);
                case "Tunnels" -> new HoleEsp.Mode(false, true, false);
                case "Stairs" -> new HoleEsp.Mode(false, false, true);
                default -> new HoleEsp.Mode(true, true, true);
            };
        }

        private int lineColor(int type) {
            return switch (type) {
                case 1 -> heSHole3Line.get().getPacked();
                case 2 -> heSTunnelLine.get().getPacked();
                case 3 -> heSStairLine.get().getPacked();
                default -> heSHoleLine.get().getPacked();
            };
        }

        private int fillColor(int type) {
            return switch (type) {
                case 1 -> heSHole3Fill.get().getPacked();
                case 2 -> heSTunnelFill.get().getPacked();
                case 3 -> heSStairFill.get().getPacked();
                default -> heSHoleFill.get().getPacked();
            };
        }

        private static int chunkX(long key) {
            return (int)key;
        }

        private static int chunkZ(long key) {
            return (int)(key >> 32);
        }

        private int scanRadius(MinecraftClient mc) {
            int renderDistance = mc.options.getViewDistance().getValue();
            float configuredValue = heSScanRadius.get().floatValue();
            if (isFastTravel(mc)) {
                configuredValue = Math.max(configuredValue, 12.0F);
            }

            int configured = Math.max(1, Math.round(configuredValue));
            return Math.min(renderDistance, configured);
        }

        private static boolean isFastTravel(MinecraftClient mc) {
            if (mc.player == null) {
                return false;
            } else {
                Vec3d velocity = mc.player.getVelocity();
                double horizontalSpeedSq = velocity.x * velocity.x + velocity.z * velocity.z;
                return mc.player.isGliding() || horizontalSpeedSq > 0.18;
            }
        }
        private final class FastHoleScan {
            final WorldChunk chunk;
            final ClientWorld level;
            final WorldChunk[] neighbors = new WorldChunk[9];
            final long key;
            final int baseX;
            final int baseZ;
            final int minY;
            final int maxY;
            final int gridMinY;
            final int yCount;
            final int minDepth;
            final boolean[] passable;
            final List<HoleEsp.Hit> hits = new ArrayList<>();
            final Set<String> seen = new HashSet<>();
            final Mutable pos = new Mutable();
            int row;
            int column;

            FastHoleScan(WorldChunk chunk, long key, int baseX, int baseZ, int minY, int maxY) {
                this.chunk = chunk;
                this.level = HoleEsp.this.sessionLevel;
                this.key = key;
                this.baseX = baseX;
                this.baseZ = baseZ;
                this.minY = minY;
                this.maxY = maxY;
                this.gridMinY = minY - 1;
                this.yCount = maxY - this.gridMinY + 1;
                this.minDepth = heSMinHoleDepth.get();
                int size = Math.max(0, this.yCount) * 20 * 20;
                if (HoleEsp.this.passableBuffer.length < size) {
                    HoleEsp.this.passableBuffer = new boolean[size];
                }

                this.passable = HoleEsp.this.passableBuffer;

                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        this.neighbors[(dx + 1) * 3 + dz + 1] = this.level.getChunkManager().getWorldChunk((baseX >> 4) + dx, (baseZ >> 4) + dz);
                    }
                }
            }

            boolean validFor(ClientWorld currentLevel, int centerX, int centerZ, int radius) {
                if (currentLevel == this.level
                    && Math.abs((long)this.chunk.getPos().x - centerX) <= radius
                    && Math.abs((long)this.chunk.getPos().z - centerZ) <= radius) {
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            if (this.neighbors[(dx + 1) * 3 + dz + 1] != this.level.getChunkManager().getWorldChunk((this.baseX >> 4) + dx, (this.baseZ >> 4) + dz)
                                )
                             {
                                return false;
                            }
                        }
                    }

                    return true;
                } else {
                    return false;
                }
            }

            boolean step() {
                if (this.yCount <= 1) {
                    return true;
                } else if (this.row < this.yCount) {
                    int y = this.gridMinY + this.row;
                    int yBase = this.row++ * 20 * 20;

                    for (int lz = -1; lz <= 18; lz++) {
                        int zBase = yBase + (lz + 1) * 20;

                        for (int lx = -1; lx <= 18; lx++) {
                            this.pos.set(this.baseX + lx, y, this.baseZ + lz);
                            this.passable[zBase + lx + 1] = HoleEsp.isOpen(this.level, this.pos);
                        }
                    }

                    return false;
                } else if (this.column >= 256) {
                    return true;
                } else {
                    int lx = this.column & 15;
                    int lz = this.column++ >> 4;
                    HoleEsp.shaftsInColumn(
                        this.passable, lx, lz, this.gridMinY, this.minY, this.maxY, this.minDepth, this.baseX, this.baseZ, this.hits, this.seen
                    );
                    return this.column >= 256 || this.hits.size() >= 1024;
                }
            }
        }
        private record Hit(Box box, int type) {
        }
        private record Mode(boolean holes, boolean tunnels, boolean stairs) {
        }
    }
}
