package shama.addon.modules;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.LightType;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map.Entry;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos.Mutable;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.light.ChunkLightingView;
import net.minecraft.world.chunk.light.LightingProvider;

/**
 * Block Light ESP++ — colors nearby blocks by light level on a grey-to-yellow gradient:
 * bright yellow where there's lots of light, fading through pale/grey as the light drops,
 * and no highlight at all where light is zero. Great for spotting lit rooms/bases: torches
 * and lava light up an area and this paints it. Uses block light by default; scan is
 * throttled and range-limited so it stays smooth.
 */
public class BlockLightEsp extends Module {
    public enum LightMode { Block, Sky, Total }

    private final SettingGroup sg = settings.getDefaultGroup();
    private final SettingGroup sgR = settings.createGroup("Render");

    private final Setting<LightMode> lightMode = sg.add(new EnumSetting.Builder<LightMode>()
        .name("light-type").description("Block = placed light sources (torches/lava). Sky = daylight exposure. Total = the higher of the two.").defaultValue(LightMode.Block).build());
    private final Setting<Integer> minLight = sg.add(new IntSetting.Builder()
        .name("min-light").description("Only highlight blocks at/above this light level (0 shows everything with any light).").defaultValue(1).min(0).max(15).sliderRange(0, 15).build());
    private final Setting<Boolean> lightSources = sg.add(new BoolSetting.Builder()
        .name("light-sources").description("Also box blocks that EMIT light (torches, lava, glowstone) for base finding.").defaultValue(false).build());
    private final Setting<Boolean> floorOnly = sg.add(new BoolSetting.Builder()
        .name("floor-only").description("Only highlight lit air on top of a solid block (lit floors) — much cleaner than filling the whole volume.").defaultValue(true).build());
    private final Setting<Integer> hRadius = sg.add(new IntSetting.Builder()
        .name("horizontal-radius").description("How far out sideways to scan (blocks).").defaultValue(24).min(2).max(64).sliderRange(8, 48).build());
    private final Setting<Integer> vRadius = sg.add(new IntSetting.Builder()
        .name("vertical-radius").description("How far up/down to scan (blocks).").defaultValue(8).min(1).max(32).sliderRange(2, 16).build());
    private final Setting<Integer> scanTicks = sg.add(new IntSetting.Builder()
        .name("scan-ticks").description("Ticks between rescans.").defaultValue(20).min(2).max(60).sliderRange(4, 40).build());

    private final Setting<Integer> alpha = sgR.add(new IntSetting.Builder().name("fill-alpha").description("Highlight transparency.").defaultValue(70).min(0).max(255).sliderRange(0, 160).build());
    private final Setting<ShapeMode> shapeMode = sgR.add(new EnumSetting.Builder<ShapeMode>().name("shape-mode").description("How boxes are drawn: outline only, filled sides only, or both.").defaultValue(ShapeMode.Both).build());

    // ---- merged LightOverlay: spawn-spot crosses ----
    private final SettingGroup sgSpawn = settings.createGroup("Spawn Overlay");
    private final Setting<Boolean> spawnOverlay = sgSpawn.add(new BoolSetting.Builder().name("spawn-overlay").description("Draw a cross on every block a mob could spawn on. Red = spawns any time (no sky light), yellow = only at night.").defaultValue(false).build());
    private final Setting<Integer> spawnRadius = sgSpawn.add(new IntSetting.Builder().name("spawn-radius").description("How far around you to check for spawn spots.").defaultValue(12).range(2, 32).sliderRange(4, 24).visible(spawnOverlay::get).build());
    private final Setting<Integer> spawnMaxLight = sgSpawn.add(new IntSetting.Builder().name("spawn-max-light").description("A block counts as spawnable if its light level is at or below this. 0 = only fully dark blocks (vanilla spawning rule).").defaultValue(0).min(0).max(15).visible(spawnOverlay::get).build());
    private final Setting<Boolean> spawnBoxes = sgSpawn.add(new BoolSetting.Builder().name("spawn-boxes").description("Draw a flat box on each spawnable block instead of a cross (easier to see when spawn-proofing).").defaultValue(false).visible(spawnOverlay::get).build());
    private final Setting<SettingColor> alwaysColor = sgSpawn.add(new ColorSetting.Builder().name("always-color").description("Colour for spots that spawn mobs any time of day.").defaultValue(new SettingColor(255, 50, 50, 200)).visible(spawnOverlay::get).build());
    private final Setting<SettingColor> nightColor = sgSpawn.add(new ColorSetting.Builder().name("night-color").description("Colour for spots that only spawn mobs at night.").defaultValue(new SettingColor(255, 220, 60, 200)).visible(spawnOverlay::get).build());

    // ---- dark-chunk (base) finder ----
    private final SettingGroup sgDark = settings.createGroup("Dark Chunks");
    private final Setting<Boolean> darkChunks = sgDark.add(new BoolSetting.Builder().name("dark-chunks").description("While you're above the Y line, flag whole chunks below it that contain ANY block light — a carved, lit space underground usually means a base.").defaultValue(false).build());
    private final Setting<Integer> darkBelowY = sgDark.add(new IntSetting.Builder().name("scan-below-y").description("Only look at blocks below this Y for hidden light.").defaultValue(0).range(-64, 128).sliderRange(-64, 64).visible(darkChunks::get).build());
    private final Setting<Integer> darkSensitivity = sgDark.add(new IntSetting.Builder().name("dark-sensitivity").description("How faint a light counts. 1 = catch everything, higher = only brighter sources.").defaultValue(1).range(1, 15).sliderRange(1, 15).visible(darkChunks::get).build());
    private final Setting<SettingColor> darkColor = sgDark.add(new ColorSetting.Builder().name("dark-color").description("Colour used for flagged dark chunks.").defaultValue(new SettingColor(255, 160, 0, 200)).visible(darkChunks::get).build());
    private final Setting<ShapeMode> darkShape = sgDark.add(new EnumSetting.Builder<ShapeMode>().name("dark-shape-mode").description("Draw flagged chunks as lines, a filled square, or both.").defaultValue(ShapeMode.Both).visible(darkChunks::get).build());
    private final Setting<Integer> darkFill = sgDark.add(new IntSetting.Builder().name("dark-fill-alpha").description("How solid the filled square is.").defaultValue(40).range(0, 255).sliderRange(0, 255).visible(() -> darkChunks.get() && darkShape.get() != ShapeMode.Lines).build());
    private final Setting<Boolean> darkOwnHeight = sgDark.add(new BoolSetting.Builder().name("dark-custom-height").description("Draw the squares at a height you pick instead of at scan-below-y, so you can see them from the surface.").defaultValue(false).visible(darkChunks::get).build());
    private final Setting<Integer> darkOutlineY = sgDark.add(new IntSetting.Builder().name("dark-outline-y").description("The Y level the squares are drawn at.").defaultValue(63).range(-64, 320).sliderRange(0, 128).visible(() -> darkChunks.get() && darkOwnHeight.get()).build());
    private final Setting<Integer> darkStep = sgDark.add(new IntSetting.Builder().name("dark-scan-detail").description("Check every block (1), or only every 2nd, 3rd or 4th. 1 is the slowest and most thorough; higher is faster but can miss tiny rooms.").defaultValue(2).range(1, 4).sliderRange(1, 4).visible(darkChunks::get).build());

    private final List<long[]> crosses = new ArrayList<>();
    private final Set<Long> darkFlagged = ConcurrentHashMap.newKeySet();
    private int auxTick;

    // packed pos -> light level
    private final Map<Long, Integer> lit = new ConcurrentHashMap<>();
    private int tick;

    private final SettingGroup sgUl = settings.createGroup("Underground light");
    private final Setting<Boolean> undergroundLight = sgUl.add(new BoolSetting.Builder().name("underground-light").description("Box every block lit by artificial light underground around you, brighter for stronger light, skipping the faint glow around natural light sources.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.light.onEnable(); else this.light.onDisable(); } }).build());
    private final Setting<Integer> ulSRadius = sgUl.add(new IntSetting.Builder().name("underground-radius").description("Chunks around you to scan.").defaultValue(8).range(1, 16).sliderRange(1, 16).visible(undergroundLight::get).onChanged(v -> this.light.resetScan()).build());
    private final Setting<Integer> ulSMinLight = sgUl.add(new IntSetting.Builder().name("underground-min-light").description("Weakest light level to box.").defaultValue(5).range(1, 15).sliderRange(1, 15).visible(undergroundLight::get).onChanged(v -> this.light.resetScan()).build());
    private final Setting<Boolean> ulSDenoise = sgUl.add(new BoolSetting.Builder().name("underground-denoise").description("Skip the faint edges of each light pool so only real sources stand out.").defaultValue(true).visible(undergroundLight::get).onChanged(v -> this.light.resetScan()).build());
    private final Setting<SettingColor> ulSColor = sgUl.add(new ColorSetting.Builder().name("underground-color").description("Colour of the dimmest boxes; stronger light fades toward white.").defaultValue(new SettingColor(255, 204, 0, 128)).visible(undergroundLight::get).build());

    private final UndergroundLight light = new UndergroundLight();

    public BlockLightEsp() { super(shama.addon.ShamaAddon.HUNT, "light-debug++", "Everything to do with light in one place: lit blocks and light sources, where mobs can spawn, and a base finder (dark-chunks) that flags chunks with any block light deep underground — a lit, carved-out space where the ground should be pitch black."); }

    @Override public void onActivate() { lit.clear(); crosses.clear(); darkFlagged.clear(); if (undergroundLight.get()) light.onEnable(); }
    @Override public void onDeactivate() { lit.clear(); crosses.clear(); darkFlagged.clear(); light.onDisable(); }

    private int lightAt(BlockPos pos) {
        return switch (lightMode.get()) {
            case Block -> mc.world.getLightLevel(LightType.BLOCK, pos);
            case Sky -> mc.world.getLightLevel(LightType.SKY, pos);
            case Total -> Math.max(mc.world.getLightLevel(LightType.BLOCK, pos), mc.world.getLightLevel(LightType.SKY, pos));
        };
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.world == null || mc.player == null) return;
        if (tick++ % Math.max(1, scanTicks.get()) != 0) return;
        lit.clear();
        BlockPos c = mc.player.getBlockPos();
        int hr = hRadius.get(), vr = vRadius.get();
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int x = -hr; x <= hr; x++) for (int z = -hr; z <= hr; z++) for (int y = -vr; y <= vr; y++) {
            m.set(c.getX() + x, c.getY() + y, c.getZ() + z);
            if (floorOnly.get()) {
                if (!mc.world.getBlockState(m).isAir()) continue;                              // must be air
                if (mc.world.getBlockState(m.move(net.minecraft.util.math.Direction.DOWN)).isAir()) { m.move(net.minecraft.util.math.Direction.UP); continue; } // solid below
                m.move(net.minecraft.util.math.Direction.UP);
            }
            if (lightSources.get() && mc.world.getBlockState(m).getLuminance() > 0) { lit.put(m.asLong(), 15); if (lit.size() > 12000) return; continue; }
            int l = lightAt(m);
            if (l < Math.max(1, minLight.get())) continue;                                      // no light -> no highlight
            lit.put(m.asLong(), l);
            if (lit.size() > 12000) return;                                                     // safety cap
        }
    }

    @EventHandler
    private void onAuxTick(TickEvent.Post event) {
        if (mc.world == null || mc.player == null) return;
        if (auxTick++ % Math.max(1, scanTicks.get()) != 0) return;
        // spawn overlay
        if (spawnOverlay.get()) {
            crosses.clear();
            BlockPos c = mc.player.getBlockPos(); int r = spawnRadius.get();
            BlockPos.Mutable m = new BlockPos.Mutable();
            for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) for (int y = -r; y <= r; y++) {
                m.set(c.getX() + x, c.getY() + y, c.getZ() + z);
                if (!mc.world.getBlockState(m).isSideSolidFullSquare(mc.world, m, Direction.UP)) continue; // solid top
                BlockPos.Mutable up = m.move(Direction.UP).mutableCopy();
                if (!mc.world.getBlockState(up).isAir()) continue;                       // air above
                if (mc.world.getLightLevel(LightType.BLOCK, up) > spawnMaxLight.get()) continue;   // dark enough to spawn mobs
                boolean nightOnly = mc.world.getLightLevel(LightType.SKY, up) != 0;
                crosses.add(new long[]{up.asLong(), nightOnly ? 1 : 0});
                if (crosses.size() > 4000) break;
            }
        } else crosses.clear();
        // dark chunks
        if (darkChunks.get() && mc.player.getY() > darkBelowY.get()) {
            darkFlagged.clear();
            int step = darkStep.get();
            ChunkPos pc = mc.player.getChunkPos(); int cr = mc.options.getViewDistance().getValue();
            BlockPos.Mutable m = new BlockPos.Mutable();
            for (int cx = pc.x - cr; cx <= pc.x + cr; cx++) for (int cz = pc.z - cr; cz <= pc.z + cr; cz++) {
                var ch = mc.world.getChunk(cx, cz, ChunkStatus.FULL, false);
                if (!(ch instanceof WorldChunk)) continue;
                boolean lit2 = false;
                for (int x = 0; x < 16 && !lit2; x += step) for (int z = 0; z < 16 && !lit2; z += step)
                    for (int y = mc.world.getBottomY(); y <= darkBelowY.get(); y += step)
                        if (mc.world.getLightLevel(LightType.BLOCK, m.set((cx << 4) + x, y, (cz << 4) + z)) >= darkSensitivity.get()) { lit2 = true; break; }
                if (lit2) darkFlagged.add(ChunkPos.toLong(cx, cz));
            }
        } else darkFlagged.clear();
    }

    @EventHandler
    private void onRenderAux(Render3DEvent event) {
        // spawn crosses
        if (spawnOverlay.get() && !crosses.isEmpty()) {
            for (long[] cr : crosses) {
                BlockPos p = BlockPos.fromLong(cr[0]);
                var col = cr[1] == 0 ? alwaysColor.get() : nightColor.get();
                double y = p.getY() + 0.02;
                if (spawnBoxes.get()) {
                    event.renderer.box(p.getX(), p.getY(), p.getZ(), p.getX() + 1, p.getY() + 0.05, p.getZ() + 1,
                        new Color(col.r, col.g, col.b, 60), col, ShapeMode.Both, 0);
                } else {
                    event.renderer.line(p.getX(), y, p.getZ(), p.getX() + 1, y, p.getZ() + 1, col);
                    event.renderer.line(p.getX() + 1, y, p.getZ(), p.getX(), y, p.getZ() + 1, col);
                }
            }
        }
        // dark chunk outlines
        if (darkChunks.get() && !darkFlagged.isEmpty() && mc.world != null) {
            var col = darkColor.get(); double y = darkOwnHeight.get() ? darkOutlineY.get() : darkBelowY.get();
            for (long k : darkFlagged) {
                ChunkPos cp = new ChunkPos(k); double x0 = cp.getStartX(), z0 = cp.getStartZ();
                event.renderer.box(x0, y, z0, x0 + 16, y + 0.3, z0 + 16, new Color(col.r, col.g, col.b, darkFill.get()), col, darkShape.get(), 0);
            }
        }
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (lit.isEmpty()) return;
        int a = alpha.get();
        ShapeMode mode = shapeMode.get();
        for (Map.Entry<Long, Integer> e : lit.entrySet()) {
            float t = MathHelper.clamp(e.getValue() / 15f, 0f, 1f);      // 0..1 by light level
            // grey (low) -> bright yellow (high)
            int r = (int) MathHelper.lerp(t, 120, 255);
            int g = (int) MathHelper.lerp(t, 120, 255);
            int b = (int) MathHelper.lerp(t, 120, 0);
            Color side = new Color(r, g, b, a);
            Color line = new Color(r, g, b, Math.min(255, a + 90));
            BlockPos p = BlockPos.fromLong(e.getKey());
            event.renderer.box(p.getX(), p.getY(), p.getZ(), p.getX() + 1, p.getY() + 1, p.getZ() + 1, side, line, mode, 0);
        }
    }

    @Override public String getInfoString() { return lit.isEmpty() ? null : lit.size() + " lit"; }

    @EventHandler
    private void onUndergroundTick(TickEvent.Pre event) {
        if (undergroundLight.get()) light.onTick();
    }

    @EventHandler
    private void onUndergroundRender(Render3DEvent event) {
        if (undergroundLight.get()) light.onRender3D(event);
    }

    /** Underground light. Snapshots the block light around you on a worker thread and boxes artificial light underground, brighter boxes for stronger light, with a denoise pass for natural glow. */
    private final class UndergroundLight {
        private static final long SCAN_COOLDOWN_MS = 1000L;
        private static final int MAX_BOXES = 12000;
        private static final float LINE_WIDTH = 1.5F;
        private final SessionWorker<Map<Integer, List<Box>>> worker = new SessionWorker<>("Shama-Light");
        private ClientWorld sessionLevel;
        private LightSnapshot collecting;
        private long lastScanTime;
        private Map<Integer, List<Box>> renderData = Map.of();
        void onEnable() {
            this.resetScan();
        }
        void onDisable() {
            this.resetScan();
        }

        void resetScan() {
            this.worker.close();
            this.sessionLevel = null;
            this.collecting = null;
            this.renderData = Map.of();
            this.lastScanTime = 0L;
        }
        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (this.sessionLevel != mc.world) {
                this.resetScan();
                this.sessionLevel = mc.world;
            }

            if (mc.world != null && mc.player != null) {
                this.worker.poll(result -> this.renderData = result);
                if (!this.worker.busy()) {
                    long now = System.currentTimeMillis();
                    if (this.collecting == null) {
                        if (now - this.lastScanTime < 1000L) {
                            return;
                        }

                        this.collecting = new LightSnapshot(mc.player.getChunkPos(), clampInt(ulSRadius.get().intValue(), 1, 16), clampInt(ulSMinLight.get().intValue(), 1, 15));
                    }

                    if (this.collecting.collect(mc.world)) {
                        Map<BlockPos, Integer> hits = this.collecting.hits();
                        boolean denoise = this.isDenoise();
                        int minLight = clampInt(ulSMinLight.get().intValue(), 1, 15);
                        this.collecting = null;
                        this.lastScanTime = now;
                        this.worker.submit(() -> buildBoxes(hits, denoise, minLight));
                    }
                }
            }
        }

        static Map<Integer, List<Box>> buildBoxes(Map<BlockPos, Integer> hits, boolean denoise, int minLight) {
            Set<BlockPos> skip = new HashSet<>();
            if (denoise) {
                for (Entry<BlockPos, Integer> entry : hits.entrySet()) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new CancellationException();
                    }

                    BlockPos source = entry.getKey();
                    int light = entry.getValue();
                    if (light >= minLight + 1 && light <= minLight + 2 && !skip.contains(source)) {
                        boolean stronger = false;

                        for (int x = -1; x <= 1 && !stronger; x++) {
                            for (int y = -1; y <= 1 && !stronger; y++) {
                                for (int z = -1; z <= 1; z++) {
                                    if (hits.getOrDefault(source.add(x, y, z), 0) > light) {
                                        stronger = true;
                                        break;
                                    }
                                }
                            }
                        }

                        if (!stronger) {
                            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
                            queue.add(source);
                            skip.add(source);

                            while (!queue.isEmpty()) {
                                if (Thread.currentThread().isInterrupted()) {
                                    throw new CancellationException();
                                }

                                BlockPos pos = queue.removeFirst();

                                for (Direction dir : Direction.values()) {
                                    BlockPos next = pos.offset(dir);
                                    int value = hits.getOrDefault(next, 0);
                                    if (value >= minLight && value <= light && skip.add(next)) {
                                        queue.addLast(next);
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Map<Integer, List<Box>> built = new HashMap<>();
            int count = 0;

            for (Entry<BlockPos, Integer> entry : hits.entrySet()) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new CancellationException();
                }

                BlockPos pos = entry.getKey();
                if (!skip.contains(pos)) {
                    boolean exposed = false;

                    for (Direction dirx : Direction.values()) {
                        BlockPos next = pos.offset(dirx);
                        if (!hits.containsKey(next) || skip.contains(next)) {
                            exposed = true;
                            break;
                        }
                    }

                    if (exposed) {
                        built.computeIfAbsent(entry.getValue(), k -> new ArrayList<>()).add(new Box(pos));
                        if (++count >= 12000) {
                            break;
                        }
                    }
                }
            }

            built.replaceAll((light, boxes) -> List.copyOf(boxes));
            return Map.copyOf(built);
        }
        void onRender3D(meteordevelopment.meteorclient.events.render.Render3DEvent event) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.world != null && mc.player != null && mc.world == this.sessionLevel) {
                Map<Integer, List<Box>> data = this.renderData;
                if (!data.isEmpty() && ulSColor != null) {
                    int base = ulSColor.get().getPacked();
                    int baseA = base >>> 24 & 0xFF;
                    int baseR = base >> 16 & 0xFF;
                    int baseG = base >> 8 & 0xFF;
                    int baseB = base & 0xFF;

                    for (Entry<Integer, List<Box>> entry : data.entrySet()) {
                        float t = clamp01(entry.getKey().intValue() / 15.0F);
                        int r = lerp(baseR, 255, t);
                        int g = lerp(baseG, 255, t);
                        int b = lerp(baseB, 255, t);
                        int fillA = clampByte(Math.round(baseA * (0.5F + 0.5F * t)));
                        int fill = fillA << 24 | r << 16 | g << 8 | b;
                        int stroke = 0xFF000000 | Math.round(r * 0.45F) << 16 | Math.round(g * 0.45F) << 8 | Math.round(b * 0.45F);
                        meteordevelopment.meteorclient.utils.render.color.Color side = new meteordevelopment.meteorclient.utils.render.color.Color(fill);
                        meteordevelopment.meteorclient.utils.render.color.Color line = new meteordevelopment.meteorclient.utils.render.color.Color(stroke);

                        for (Box box : entry.getValue()) {
                            int cx = (int)box.minX >> 4;
                            int cz = (int)box.minZ >> 4;
                            if (mc.world.getChunkManager().isChunkLoaded(cx, cz)) {
                                event.renderer.box(box, side, line, meteordevelopment.meteorclient.renderer.ShapeMode.Both, 0);
                            }
                        }
                    }
                }
            }
        }

        private boolean isDenoise() {
            return ulSDenoise.get();
        }

        private static int clampInt(int v, int min, int max) {
            return Math.max(min, Math.min(max, v));
        }

        private static int clampByte(int v) {
            return Math.max(0, Math.min(255, v));
        }

        private static float clamp01(float v) {
            return Math.max(0.0F, Math.min(1.0F, v));
        }

        private static int lerp(int a, int b, float t) {
            return Math.round(a + (b - a) * t);
        }
    }

    public static final class LightSnapshot {
        private static final int MAX_HITS = 250000;
        private final ArrayDeque<ChunkPos> chunks;
        private final Map<BlockPos, Integer> hits = new HashMap<>();
        private final int minLight;

        public LightSnapshot(ChunkPos center, int radius, int minLight) {
            this.minLight = minLight;
            List<ChunkPos> ordered = new ArrayList<>();

            for (int x = -radius; x <= radius; x++) {
                for (int z = -radius; z <= radius; z++) {
                    ordered.add(new ChunkPos(center.x + x, center.z + z));
                }
            }

            ordered.sort(Comparator.comparingInt(p -> (p.x - center.x) * (p.x - center.x) + (p.z - center.z) * (p.z - center.z)));
            this.chunks = new ArrayDeque<>(ordered);
        }

        public Map<BlockPos, Integer> hits() {
            return this.hits;
        }

        public boolean collect(ClientWorld level) {
            long start = System.nanoTime();
            int processed = 0;

            while (!this.chunks.isEmpty() && processed++ < 16 && System.nanoTime() - start < 2000000L) {
                ChunkPos pos = this.chunks.removeFirst();
                if (level.getChunkManager().isChunkLoaded(pos.x, pos.z)) {
                    LightingProvider engine = level.getChunkManager().getLightingProvider();
                    ChunkLightingView blockLight = engine.get(LightType.BLOCK);
                    ChunkLightingView skyLight = engine.get(LightType.SKY);
                    Mutable cursor = new Mutable();

                    for (int sy = level.getBottomY() >> 4; sy < 0; sy++) {
                        ChunkNibbleArray block = blockLight.getLightSection(ChunkSectionPos.from(pos.x, sy, pos.z));
                        if (block != null && !block.isUninitialized()) {
                            for (int y = 0; y < 16; y++) {
                                for (int z = 0; z < 16; z++) {
                                    for (int x = 0; x < 16; x++) {
                                        int light = block.get(x, y, z);
                                        if (light >= this.minLight) {
                                            cursor.set((pos.x << 4) + x, (sy << 4) + y, (pos.z << 4) + z);
                                            if (light > skyLight.getLightLevel(cursor)) {
                                                this.hits.put(cursor.toImmutable(), light);
                                            }

                                            if (this.hits.size() >= 250000) {
                                                this.chunks.clear();
                                                return true;
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            return this.chunks.isEmpty();
        }
    }

    public static final class SessionWorker<T> implements AutoCloseable {
        private final String name;
        private ExecutorService executor;
        private Future<T> pending;

        public SessionWorker(String name) {
            this.name = name;
        }

        public boolean busy() {
            return this.pending != null;
        }

        public void submit(Callable<T> task) {
            if (this.pending != null) {
                throw new IllegalStateException("Worker is busy");
            } else {
                if (this.executor == null) {
                    this.executor = Executors.newSingleThreadExecutor(r -> {
                        Thread thread = new Thread(r, this.name);
                        thread.setDaemon(true);
                        return thread;
                    });
                }

                this.pending = this.executor.submit(task);
            }
        }

        public void poll(Consumer<T> apply) {
            if (this.pending != null && this.pending.isDone()) {
                Future<T> completed = this.pending;
                this.pending = null;

                try {
                    apply.accept(completed.get());
                } catch (InterruptedException var6) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException var7) {
                    if (var7.getCause() instanceof Error fatal) {
                        throw fatal;
                    }

                    throw new IllegalStateException("Snapshot worker failed", var7.getCause());
                } catch (CancellationException var8) {
                }
            }
        }

        @Override
        public void close() {
            if (this.pending != null) {
                this.pending.cancel(true);
            }

            this.pending = null;
            if (this.executor != null) {
                this.executor.shutdownNow();
            }

            this.executor = null;
        }
    }
}
