package shama.addon.parts;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.orbit.EventHandler;
import shama.addon.util.Part;

/**
 * Render refresh, part of anti-anti-esp++ force data: makes the server send the chunks around you again by dropping and
 * restoring the render distance, so ground it sent but your client never drew shows up.
 *   manual        hold a low render distance the whole time
 *   y-drop        hold it low while you are below a height
 *   auto-refresh  drop and restore it once each time you come down through a height
 */
public final class RenderRefresh extends Part {
    private final SettingGroup sg = settings.createGroup("Force Data: render refresh");

    private final Setting<Boolean> renderMethod = sg.add(new BoolSetting.Builder().name("render-method").description("Make the server send the chunks around you again, so ground it sent but your client never drew shows up. The ways of doing it are below.").defaultValue(false).onChanged(v -> refresh()).build());
    private final Setting<Boolean> manualMode = sg.add(new BoolSetting.Builder().name("refresh-manual").description("Hold render distance at 'low-distance' the whole time. Untick it to go back.").defaultValue(false).build());
    private final Setting<Boolean> yDrop = sg.add(new BoolSetting.Builder().name("y-drop").description("Snap render distance down to 'low-distance' when you go below 'trigger-y', and restore your original when you come back above it.").defaultValue(false).build());
    private final Setting<Boolean> autoRefresh = sg.add(new BoolSetting.Builder().name("auto-refresh").description("Each time you cross below 'trigger-y', briefly drop then restore render distance to force nearby chunks to reload.").defaultValue(true).build());
    private final Setting<Boolean> kryptonLightFinder = sg.add(new BoolSetting.Builder().name("krypton-light-finder").description("Turn Krypton's light-finder on while active (only works if the Krypton mod is installed).").defaultValue(false).build());

    private final Setting<Boolean> secondLine = sg.add(new BoolSetting.Builder()
        .name("second-line")
        .description("Refresh again at a deeper height. One pass near the surface and another further down catches things the first crossing was too high to reach.")
        .defaultValue(true).build());
    private final Setting<Integer> secondY = sg.add(new IntSetting.Builder()
        .name("second-y")
        .description("The deeper height. Same rule: it fires on the way down only.")
        .defaultValue(-45).min(-64).max(320).sliderRange(-64, 64)
        .visible(secondLine::get).build());
    private final Setting<Boolean> pearlTrigger = sg.add(new BoolSetting.Builder()
        .name("catch-teleports")
        .description("Also fire when you arrive below a line without having walked through it — an ender pearl, or the server moving you. Those skip the crossing entirely, so without this a pearl straight down never refreshes.")
        .defaultValue(true).build());

    private final Setting<Integer> triggerY = sg.add(new IntSetting.Builder().name("trigger-y").description("The height that triggers a refresh. It fires the moment you cross it going down — you do not have to stay there, and it will fire again next time you come back down through it.").defaultValue(-4).min(-64).max(64).build());
    private final Setting<Integer> lowDistance = sg.add(new IntSetting.Builder().name("low-distance").description("The reduced render distance (in chunks) used by the methods above.").defaultValue(2).min(2).max(12).build());
    private final Setting<Integer> refreshTicks = sg.add(new IntSetting.Builder().name("refresh-ticks").description("How many ticks auto-refresh stays collapsed before restoring.").defaultValue(20).min(1).max(100).visible(autoRefresh::get).build());
    private final Setting<Integer> expandDelay = sg.add(new IntSetting.Builder().name("expand-delay").description("Ticks y-drop waits before restoring after you go back above trigger-y.").defaultValue(0).min(0).max(100).visible(yDrop::get).build());

    private final Setting<Double> cooldown = sg.add(new DoubleSetting.Builder()
        .name("fire-cooldown")
        .description("How long a height has to wait before it can fire again, in seconds. Each height keeps its own time: bobbing up and down across one will not keep firing it, but falling fast through both still refreshes once for each.")
        .defaultValue(3.0).min(0).max(30).sliderRange(0, 10).decimalPlaces(1).build());
    private final Setting<Double> verifyAfter = sg.add(new DoubleSetting.Builder()
        .name("verify-after")
        .description("This long after a refresh, check the render distance is back where it was before that refresh and put it back if it is not. Only the first refresh in that time is checked — it is the one that saw your real setting; any that fire after it within the same stretch would only remember the lowered value.")
        .defaultValue(10.0).min(1).max(60).sliderRange(2, 30).decimalPlaces(1).build());

    private boolean wasBelow, wasBelow2;
    private double lastY = Double.MAX_VALUE;
    private int sequence;      // auto-refresh countdown
    private int restore = -1;  // captured distance to restore
    private int expandTimer;
    /** Your own render distance, as last seen while this module was not holding it down. */
    private int userVD = -1;
    private long firstFired, secondFired;   // when each height last fired
    private boolean again;     // a second height was crossed while a refresh was still running
    private int gap;           // ticks to stay restored before that second refresh
    private static final int GAP_TICKS = 4;
    private long windowStart;  // the first refresh of the current check window, 0 when none is open
    private int windowVD = -1; // the render distance that first refresh started from

    private final SettingGroup sgView = settings.createGroup("Force Data: refresh visualiser");
    private final Setting<Boolean> visualise = sgView.add(new BoolSetting.Builder()
        .name("visualise")
        .description("Shade the ground this module has forced through, anchored to the spot where it last ran rather than following you. Lets you see exactly what you've covered. Off by default.")
        .defaultValue(false).build());
    private final Setting<Integer> areaChunks = sgView.add(new IntSetting.Builder()
        .name("area-chunks")
        .description("How far the shading reaches from that spot, in chunks. Match it to your render distance to see the real coverage.")
        .defaultValue(8).min(1).max(32).sliderRange(2, 16).visible(visualise::get).build());
    private final Setting<Double> shadeY = sgView.add(new DoubleSetting.Builder()
        .name("shade-y")
        .description("Height to draw the shading at. Sea level by default so it sits where you can see it.")
        .defaultValue(63).min(-64).max(320).sliderRange(-64, 200).visible(visualise::get).build());
    private final Setting<Boolean> showGrid = sgView.add(new BoolSetting.Builder()
        .name("chunk-grid")
        .description("Draw the individual chunk squares instead of one solid block of shading.")
        .defaultValue(false).visible(visualise::get).build());
    private final Setting<Boolean> markCentre = sgView.add(new BoolSetting.Builder()
        .name("mark-centre")
        .description("Mark the chunk the coverage is measured from.")
        .defaultValue(true).visible(visualise::get).build());
    private final Setting<meteordevelopment.meteorclient.utils.render.color.SettingColor> areaColor = sgView.add(new ColorSetting.Builder()
        .name("area-color").description("Colour of the shaded area.")
        .defaultValue(new meteordevelopment.meteorclient.utils.render.color.SettingColor(0, 200, 255, 35))
        .visible(visualise::get).build());
    private final Setting<meteordevelopment.meteorclient.utils.render.color.SettingColor> centreColor = sgView.add(new ColorSetting.Builder()
        .name("centre-color").description("Colour of the centre marker.")
        .defaultValue(new meteordevelopment.meteorclient.utils.render.color.SettingColor(255, 255, 0, 220))
        .visible(markCentre::get).build());

    /** Where the last forced reload happened — the shading is measured from here, not from you. */
    private net.minecraft.util.math.ChunkPos anchor;

    @EventHandler
    private void onRenderArea(meteordevelopment.meteorclient.events.render.Render3DEvent event) {
        if (!visualise.get() || mc.player == null) return;
        net.minecraft.util.math.ChunkPos c = anchor != null ? anchor : mc.player.getChunkPos();
        int r = areaChunks.get();
        double y = shadeY.get();
        var ac = areaColor.get();
        var fill = new meteordevelopment.meteorclient.utils.render.color.Color(ac.r, ac.g, ac.b, ac.a);
        var line = new meteordevelopment.meteorclient.utils.render.color.Color(ac.r, ac.g, ac.b, Math.min(255, ac.a + 120));

        if (showGrid.get()) {
            for (int cx = c.x - r; cx <= c.x + r; cx++)
                for (int cz = c.z - r; cz <= c.z + r; cz++) {
                    double gx = cx * 16.0, gz = cz * 16.0;
                    event.renderer.box(gx, y, gz, gx + 16, y + 0.1, gz + 16, fill, line,
                        meteordevelopment.meteorclient.renderer.ShapeMode.Both, 0);
                }
        } else {
            double x0 = (c.x - r) * 16.0, z0 = (c.z - r) * 16.0;
            double x1 = (c.x + r + 1) * 16.0, z1 = (c.z + r + 1) * 16.0;
            event.renderer.box(x0, y, z0, x1, y + 0.1, z1, fill, line,
                meteordevelopment.meteorclient.renderer.ShapeMode.Both, 0);
        }

        if (markCentre.get()) {
            var cc = centreColor.get();
            double mx = c.x * 16.0, mz = c.z * 16.0;
            event.renderer.box(mx, y, mz, mx + 16, y + 0.6, mz + 16,
                new meteordevelopment.meteorclient.utils.render.color.Color(cc.r, cc.g, cc.b, 60), cc,
                meteordevelopment.meteorclient.renderer.ShapeMode.Both, 0);
        }
    }

    public RenderRefresh(Module module) { super(module); }

    @Override protected boolean wanted() { return renderMethod.get(); }

    private int getVD() { return mc.options.getViewDistance().getValue(); }
    private void setVD(int v) { mc.options.getViewDistance().setValue(v); }

    @Override protected void onActivate() {
        firstFired = secondFired = 0; again = false; gap = 0; windowStart = 0; windowVD = -1; sequence = 0;
        userVD = mc.options != null ? getVD() : -1;
        if (kryptonLightFinder.get()) setKryptonLightFinder(true);
        if (manualMode.get() && mc.options != null) { restore = getVD(); setVD(lowDistance.get()); }
        if (mc.player != null) anchor = mc.player.getChunkPos();
    }

    @Override protected void onDeactivate() {
        if (restore > 0 && mc.options != null) setVD(restore);
        else if (windowVD > 0 && mc.options != null && getVD() != windowVD) setVD(windowVD);
        restore = -1; sequence = 0; expandTimer = 0; again = false; gap = 0; wasBelow = wasBelow2 = false; lastY = Double.MAX_VALUE; windowStart = 0; windowVD = -1;
        if (kryptonLightFinder.get()) setKryptonLightFinder(false);
    }

    /**
     * The distance to come back to. Never the lowered value: if the setting already reads low when a
     * refresh starts — a second line crossed mid-refresh, or bobbing across one — the real number is
     * the one seen before any of it began. Capturing the lowered value is what left it stuck at 2.
     */
    private int normalVD() {
        int v = getVD();
        if (v > lowDistance.get()) return v;
        if (userVD > lowDistance.get()) return userVD;
        if (windowVD > lowDistance.get()) return windowVD;
        return v;
    }

    /** Drop the render distance now, remembering what to come back to and opening the check window. */
    private void startRefresh() {
        if (windowStart == 0) {
            windowStart = System.currentTimeMillis();
            windowVD = restore > 0 ? restore : normalVD();
        }
        // only capture when nothing is already lowered, so a refresh on top of a refresh still
        // comes back to your real setting
        if (restore < 0) restore = normalVD();
        setVD(lowDistance.get()); sequence = refreshTicks.get();
        anchor = mc.player.getChunkPos();   // shading measures from here
    }

    /** Leaving a server mid-refresh must not save the lowered distance into your options. */
    @EventHandler
    private void onLeave(meteordevelopment.meteorclient.events.game.GameLeftEvent event) {
        if (mc.options == null) return;
        if (restore > 0) setVD(restore);
        else if (windowVD > 0 && getVD() != windowVD) setVD(windowVD);
        restore = -1; sequence = 0; again = false; gap = 0; windowStart = 0; windowVD = -1; wasBelow = wasBelow2 = false; lastY = Double.MAX_VALUE;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.options == null) return;
        if (mc.player == null) {
            // no world to refresh — never leave the setting lowered while there is nothing to come back for
            if (restore > 0) { setVD(restore); restore = -1; sequence = 0; }
            return;
        }

        // manual: hold low the whole time
        if (manualMode.get()) { if (getVD() != lowDistance.get()) { if (restore < 0) restore = normalVD(); setVD(lowDistance.get()); } return; }
        if (restore < 0 && sequence == 0) userVD = getVD();

        double y = mc.player.getY();
        boolean below = y <= triggerY.get();
        boolean below2 = secondLine.get() && y <= secondY.get();

        // Falling fast can take you through both heights between one tick and the next, or arrive by pearl
        // with neither of them walked through; each one counts as crossed if you were above it before.
        boolean first = below && !wasBelow, second = below2 && !wasBelow2;
        // dropped a long way in one go while already under a height: the deepest one goes again
        if (!first && !second && pearlTrigger.get() && lastY - y > 8.0) { second = below2; first = below && !below2; }

        long time = System.currentTimeMillis(), wait = (long) (cooldown.get() * 1000);
        first &= time - firstFired >= wait;
        second &= time - secondFired >= wait;
        if (autoRefresh.get() && (first || second)) {
            if (first) firstFired = time;
            if (second) secondFired = time;
            // already lowered for the height above: finish that one, then go again from down here
            if (sequence > 0) again = true; else startRefresh();
        }
        boolean heldLow = yDrop.get() && below;
        if (sequence > 0) {
            if (--sequence == 0) {
                if (heldLow) again = false;             // staying down anyway, nothing to go again for
                else if (restore > 0) { setVD(restore); restore = -1; if (again) gap = GAP_TICKS; }
            }
        } else if (gap > 0 && --gap == 0) { again = false; startRefresh(); }

        // y-drop: stay low while below, restore (after delay) when back above
        if (yDrop.get()) {
            if (below) { if (restore < 0) { restore = normalVD(); if (restore <= 0) restore = 12; } setVD(lowDistance.get()); expandTimer = expandDelay.get(); }
            else if (restore > 0 && sequence == 0) { if (expandTimer > 0) expandTimer--; else { setVD(restore); restore = -1; } }
        }

        // the check: some time after the first refresh of a stretch, the distance must be back to
        // what it was before that refresh. A refresh still running is let finish first, and y-drop
        // holding it low on purpose is left alone but told the right number to go back to.
        long now = System.currentTimeMillis();
        if (windowStart > 0 && now - windowStart >= (long) (verifyAfter.get() * 1000) && sequence == 0 && gap == 0) {
            if (windowVD > 0) {
                if (heldLow) restore = windowVD;
                else {
                    if (getVD() != windowVD) setVD(windowVD);
                    restore = -1;
                }
            }
            windowStart = 0;
        }
        wasBelow = below;
        wasBelow2 = below2;
        lastY = y;
    }

    // Krypton light-finder toggle
    private void setKryptonLightFinder(boolean state) {
        try {
            String[] names = {"krypton", "Krypton", "krypton-plus", "KryptonPlus", "kryptonplus"};
            Module krypton = null;
            for (String name : names) { krypton = Modules.get().get(name); if (krypton != null) break; }
            if (krypton == null) return;
            String[] settingNames = {"light-finder", "lightFinder", "light_finder", "LightFinder"};
            for (String settingName : settingNames) {
                Setting<?> setting = krypton.settings.get(settingName);
                if (setting instanceof BoolSetting boolSetting) { boolSetting.set(state); return; }
            }
        } catch (Exception ignored) {}
    }
}
