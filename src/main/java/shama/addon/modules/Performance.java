package shama.addon.modules;

import java.util.Locale;
import java.util.function.LongSupplier;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.text.TextRenderer;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.MinecraftClient;

/**
 * Performance++ — keeps Shama's background scanners (chunk, light, amethyst and hole scans) inside a small time budget
 * each tick, so a busy area spreads the work over several ticks instead of dropping frames. Turn it off to compare FPS.
 */
public class Performance extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Boolean> optimize = sg.add(new BoolSetting.Builder().name("optimize-client").description("Hold the scanners to the time budget below. Off lets them run as fast as they like.").defaultValue(true).onChanged(v -> updateOptimizationState()).build());
    private final Setting<Boolean> showStats = sg.add(new BoolSetting.Builder().name("show-stats").description("Show FPS and how long the scans took last tick in the bottom-right corner.").defaultValue(true).build());
    private final Setting<Boolean> frustumCulling = sg.add(new BoolSetting.Builder().name("frustum-culling").description("Skip drawing scanner boxes that are off screen.").defaultValue(true).build());
    private final Setting<Double> scanBudget = sg.add(new DoubleSetting.Builder().name("scan-budget-ms").description("How many milliseconds per tick the scanners may use together.").defaultValue(2.0).range(0.5, 8).sliderRange(0.5, 8).decimalPlaces(1).build());

    private static volatile boolean optimizing;
    private static volatile Performance active;
    private long nextStatsUpdate;
    private String statsText = "";

    public Performance() {
        super(shama.addon.ShamaAddon.MISC, "performance++", "Keeps Shama's background scanners inside a small time budget each tick so they don't drop frames, with an FPS readout. Turn it off to compare.");
    }

    public static boolean optimizationsEnabled() {
        return optimizing;
    }

    public static boolean frustumCulling() {
        Performance m = active;
        return m == null || m.frustumCulling.get();
    }

    public static long scanBudgetNanos() {
        Performance m = active;
        return m == null ? 2000000L : (long) (m.scanBudget.get() * 1000000.0);
    }

    @Override
    public void onActivate() {
        active = this;
        updateOptimizationState();
        nextStatsUpdate = 0L;
    }

    @Override
    public void onDeactivate() {
        optimizing = false;
        active = null;
    }

    private void updateOptimizationState() {
        optimizing = isActive() && optimize.get();
        nextStatsUpdate = 0L;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onTickStart(TickEvent.Pre event) {
        PerformanceBudget.beginTick();
    }

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        if (!showStats.get()) return;
        long now = System.nanoTime();
        if (now >= nextStatsUpdate) {
            String scans = optimizationsEnabled() ? String.format(Locale.ROOT, "  ·  scans %.2f ms", PerformanceBudget.lastTickNanos() / 1000000.0) : "";
            statsText = String.format(Locale.ROOT, "%s  ·  %d FPS%s", optimizationsEnabled() ? "Optimized" : "Standard", MinecraftClient.getInstance().getCurrentFps(), scans);
            nextStatsUpdate = now + 250000000L;
        }
        TextRenderer text = TextRenderer.get();
        text.begin(1.0, false, true);
        double x = event.screenWidth - text.getWidth(statsText, true) - 8.0;
        double y = event.screenHeight - text.getHeight(true) - 6.0;
        text.render(statsText, x, y, new Color(200, 200, 200, 255), true);
        text.end();
    }

    /** The shared per-tick time budget the scanners draw from. */
    public static final class PerformanceBudget {
        private static final TickWorkBudget WORK = new TickWorkBudget(System::nanoTime);
        private static long lastTick;

        private PerformanceBudget() {
        }

        public static void beginTick() {
            lastTick = WORK.usedNanos();
            WORK.reset(Performance.scanBudgetNanos());
        }

        public static long acquire(long requestedNanos) {
            return Performance.optimizationsEnabled() ? WORK.acquire(requestedNanos) : System.nanoTime() + Math.max(0L, requestedNanos);
        }

        public static void record(long startedAt) {
            WORK.record(startedAt);
        }

        public static long lastTickNanos() {
            return lastTick;
        }
    }

    public static final class TickWorkBudget {
        private final LongSupplier clock;
        private long limit;
        private long used;

        public TickWorkBudget(LongSupplier clock) {
            this.clock = clock;
        }

        public void reset(long nanos) {
            this.limit = Math.max(0L, nanos);
            this.used = 0L;
        }

        public long acquire(long requestedNanos) {
            long now = this.clock.getAsLong();
            long remaining = Math.max(0L, this.limit - this.used);
            long slice = Math.min(Math.max(0L, requestedNanos), Math.min(remaining, this.limit / 3L));
            return now + slice;
        }

        public void record(long startedAt) {
            this.used = this.used + Math.max(0L, this.clock.getAsLong() - startedAt);
        }

        public long usedNanos() {
            return this.used;
        }
    }
}
