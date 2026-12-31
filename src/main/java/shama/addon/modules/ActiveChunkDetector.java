package shama.addon.modules;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.BlockUpdateEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkRenderDistanceCenterS2CPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import shama.addon.detect.HeldChunks;
import shama.addon.util.Reveals;
import shama.addon.util.SelfActivity;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * Active Chunk Detector: ground somebody else is keeping alive at this moment.
 *
 * The server only runs a chunk while a player, or something standing in for one, is close enough to it, and it tells
 * you how far that reaches around you. So anything still happening further out than your own reach, blocks changing or
 * mobs walking, is being run by somebody else right now. A chunk that was already open before you came near it says the
 * same thing. Every mark wears off once the signs stop.
 *
 * Signs that somebody was there earlier, such as overgrown plants or a chunk that changed while you were away, belong
 * to chunk-finder++.
 */
public class ActiveChunkDetector extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();

    private final Setting<Integer> chunkRange = sg.add(new IntSetting.Builder()
        .name("chunk-range").description("How far out to show active chunks, in chunks.")
        .defaultValue(16).min(1).max(64).sliderRange(4, 32).build());
    private final Setting<Integer> activeFor = sg.add(new IntSetting.Builder()
        .name("active-for")
        .description("How long a chunk stays marked after the last sign of life, in seconds. It drops off after that, so what you see is what is active now.")
        .defaultValue(45).min(5).max(600).sliderRange(10, 180).build());
    private final Setting<Integer> ownRange = sg.add(new IntSetting.Builder()
        .name("own-range")
        .description("Ignore chunks this close to you, because you are what is keeping those alive. 0 uses the distance the server says it runs the world around you, which is the right answer on nearly every server.")
        .defaultValue(0).min(0).max(48).sliderRange(0, 24).build());
    private final Setting<Boolean> chat = sg.add(new BoolSetting.Builder()
        .name("chat-alerts")
        .description("Say in chat when new active chunks turn up. One line at most every fifteen seconds, however many there are.")
        .defaultValue(false).build());

    // ---------------------------------------------------------------- methods
    private final SettingGroup sgMethods = settings.createGroup("Methods");

    private final Setting<Boolean> quietChanges = sgMethods.add(new BoolSetting.Builder()
        .name("changes-unattended")
        .description("Mark chunks beyond your own reach whose blocks keep changing with nobody in sight: a farm running, or somebody out of view. Hidden ground being swapped for real blocks does not count, and neither do water, lava and plants.")
        .defaultValue(true).build());
    private final Setting<Integer> quietMin = sgMethods.add(new IntSetting.Builder()
        .name("min-changes")
        .description("How many changes it takes, within the active-for time.")
        .defaultValue(5).min(1).max(500).sliderRange(1, 60).visible(quietChanges::get).build());

    private final Setting<Boolean> movement = sgMethods.add(new BoolSetting.Builder()
        .name("mobs-moving")
        .description("Mark chunks beyond your own reach where mobs or players are walking about. Out there everything stands frozen unless somebody else is close enough to keep it running.")
        .defaultValue(true).build());

    private final Setting<Boolean> instantArrival = sgMethods.add(new BoolSetting.Builder()
        .name("held-in-memory")
        .description("Mark chunks the server already had open when you came near them. Every step you take brings in a row of new chunks at once: the ones somebody is holding open come straight away, the rest have to be read from disk first. A quick group next to slow ones is marked. If the whole row arrives together there is nothing to compare, so nothing is.")
        .defaultValue(true).build());
    private final Setting<Boolean> adaptive = sgMethods.add(new BoolSetting.Builder()
        .name("adaptive-timing")
        .description("Compare each chunk with the others in its own row instead of using a fixed time, so it works on quick and slow servers alike.")
        .defaultValue(true).visible(instantArrival::get).build());
    private final Setting<Integer> instantWithin = sgMethods.add(new IntSetting.Builder()
        .name("instant-within")
        .description("With adaptive timing off: a chunk that arrives this many milliseconds after coming into range counts as already open.")
        .defaultValue(75).min(1).max(1000).sliderRange(10, 300).visible(() -> instantArrival.get() && !adaptive.get()).build());
    private final Setting<Integer> heldMin = sgMethods.add(new IntSetting.Builder()
        .name("held-group")
        .description("How many quick chunks have to sit side by side. A player holds a whole patch of ground open, so one or two on their own mean nothing.")
        .defaultValue(4).min(1).max(32).sliderRange(2, 12).visible(instantArrival::get).build());

    // ---------------------------------------------------------------- regions
    private final SettingGroup sgRegions = settings.createGroup("Loaded regions");

    private final Setting<Boolean> regionsOn = sgRegions.add(new BoolSetting.Builder()
        .name("loaded-regions")
        .description("Box whole 512x512 regions that somebody else is keeping busy: chunk loaders, big bases and other places the server is working hard. Only chunks marked active above count, never the ones that are loaded because of you.")
        .defaultValue(true).build());
    private final Setting<Integer> regionMin = sgRegions.add(new IntSetting.Builder()
        .name("min-active-chunks")
        .description("How many active chunks a region needs. They are remembered for five minutes, so flying over a region adds up.")
        .defaultValue(6).min(1).max(1024).sliderRange(2, 64).visible(regionsOn::get).build());
    private final Setting<Double> regionY = sgRegions.add(new DoubleSetting.Builder()
        .name("region-box-y").description("Height to draw the region boxes at.")
        .defaultValue(64).min(-64).max(320).sliderRange(-64, 320).visible(regionsOn::get).build());
    private final Setting<Double> regionDistance = sgRegions.add(new DoubleSetting.Builder()
        .name("render-distance").description("How far away regions are still drawn, in blocks.")
        .defaultValue(2048).min(64).sliderRange(256, 4096).visible(regionsOn::get).build());
    private final Setting<SettingColor> regionColor = sgRegions.add(new ColorSetting.Builder()
        .name("line-color").description("Colour of the region boxes.")
        .defaultValue(new SettingColor(0, 255, 0, 200)).visible(regionsOn::get).build());

    // ---------------------------------------------------------------- render
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Double> boxY = sgRender.add(new DoubleSetting.Builder()
        .name("box-y").description("Height to draw the boxes at. Sea level by default so they sit where you can see them.")
        .defaultValue(63).min(-64).max(320).sliderRange(-64, 200).build());
    private final Setting<SettingColor> traceColor = sgRender.add(new ColorSetting.Builder()
        .name("color").description("Colour of the boxes.")
        .defaultValue(new SettingColor(90, 0, 160, 90)).build());
    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>()
        .name("shape-mode").description("Outline only, filled sides only, or both.")
        .defaultValue(ShapeMode.Both).build());
    private final Setting<Boolean> tracers = sgRender.add(new BoolSetting.Builder()
        .name("tracers").description("Draw a line from you to each active chunk.").defaultValue(false).build());

    /** How long an area still counts as yours after you leave it, while the server winds it down. */
    private static final long LINGER = 15_000;
    private static final long REGION_MEMORY = 5 * 60_000;
    private static final long CHAT_GAP = 15_000;
    /** The world keeps running slightly past the edge of your reach. */
    private static final int EDGE = 2;

    private final Map<Long, Long> live = new HashMap<>();              // chunk -> last sign of life
    private final Map<Long, long[]> changes = new HashMap<>();           // chunk -> {window start, changes}
    private final Map<Integer, double[]> lastSpot = new HashMap<>();     // entity -> {x, z}
    private final Map<Long, Map<Long, Long>> regions = new HashMap<>();  // region -> chunk -> last sign of life
    private final java.util.Set<Long> announced = new java.util.HashSet<>();
    private final ArrayDeque<long[]> myPath = new ArrayDeque<>();        // {time, chunk x, chunk z}
    private final HeldChunks held = new HeldChunks();
    private Object seenWorld;
    private int ticks, unsaid;
    private long lastSaid, newest;
    private String newestWhy = "";

    public ActiveChunkDetector() {
        super(shama.addon.ShamaAddon.HUNT, "active-chunk-detector++",
            "Marks chunks somebody else is keeping alive right now, and the regions they are busy in. Marks wear off when the activity stops.");
    }

    @Override
    public void onActivate() { reset(); }

    @Override
    public void onDeactivate() { reset(); }

    private void reset() {
        live.clear(); changes.clear(); lastSpot.clear(); regions.clear(); announced.clear(); myPath.clear(); held.clear();
        ticks = 0; unsaid = 0; lastSaid = 0;
    }

    /** True when you are the reason this chunk is running, or were a moment ago. */
    private boolean mine(int cx, int cz) {
        int r = ownRange.get() > 0 ? ownRange.get() : mc.world.getSimulationDistance() + EDGE;
        for (long[] p : myPath) if (Math.max(Math.abs(cx - p[1]), Math.abs(cz - p[2])) <= r) return true;
        return false;
    }

    /** Nothing can be told apart while the world is still settling around you after a jump. */
    private boolean unsettled() {
        return myPath.isEmpty() || SelfActivity.INSTANCE.teleportedWithin(LINGER);
    }

    private void mark(long key, String why) {
        long now = System.currentTimeMillis();
        live.put(key, now);
        int cx = ChunkPos.getPackedX(key), cz = ChunkPos.getPackedZ(key);
        regions.computeIfAbsent(ChunkPos.toLong(cx >> 5, cz >> 5), k -> new HashMap<>()).put(key, now);
        if (announced.add(key)) { unsaid++; newest = key; newestWhy = why; }
    }

    // ---------------------------------------------------------------- held in memory

    @EventHandler
    private void onPacket(PacketEvent.Receive event) {
        if (!instantArrival.get()) return;
        long now = System.currentTimeMillis();
        if (event.packet instanceof ChunkRenderDistanceCenterS2CPacket p) held.centre(p.getChunkX(), p.getChunkZ(), mc.options.getClampedViewDistance(), now);
        else if (event.packet instanceof ChunkDataS2CPacket p) held.arrived(p.getChunkX(), p.getChunkZ(), now);
    }

    // ---------------------------------------------------------------- changes nobody visible is making

    @EventHandler
    private void onBlockUpdate(BlockUpdateEvent event) {
        if (!quietChanges.get() || mc.world == null || mc.player == null || unsettled()) return;
        if (event.oldState == null || event.newState == null || event.oldState == event.newState) return;
        BlockPos pos = event.pos;
        int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
        if (mine(cx, cz) || Reveals.isReveal(event.oldState, event.newState) || Reveals.isNatural(event.oldState, event.newState)) return;
        // somebody visible could account for it; only count changes with nobody around
        for (PlayerEntity pl : mc.world.getPlayers()) {
            if (pl != mc.player && pl.squaredDistanceTo(pos.getX(), pos.getY(), pos.getZ()) < 64 * 64) return;
        }
        long key = ChunkPos.toLong(cx, cz), now = System.currentTimeMillis();
        long[] c = changes.computeIfAbsent(key, k -> new long[]{now, 0});
        if (now - c[0] > activeFor.get() * 1000L) { c[0] = now; c[1] = 0; }
        if (++c[1] >= quietMin.get()) mark(key, "blocks changing with nobody in sight");
    }

    // ---------------------------------------------------------------- mobs walking about

    private void watchMovement() {
        Map<Integer, double[]> now = new HashMap<>();
        for (Entity e : mc.world.getEntities()) {
            if (e == mc.player || !(e instanceof LivingEntity)) continue;
            int cx = e.getBlockX() >> 4, cz = e.getBlockZ() >> 4;
            if (mine(cx, cz)) continue;
            now.put(e.getId(), new double[]{e.getX(), e.getZ()});
            double[] was = lastSpot.get(e.getId());
            if (was == null) continue;
            double dx = e.getX() - was[0], dz = e.getZ() - was[1];
            if (dx * dx + dz * dz > 0.25) mark(ChunkPos.toLong(cx, cz), e.getType().getName().getString() + " walking about");
        }
        lastSpot.clear();
        lastSpot.putAll(now);
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) return;
        if (seenWorld != mc.world) { seenWorld = mc.world; reset(); }
        long now = System.currentTimeMillis();
        ChunkPos me = mc.player.getChunkPos();
        long[] last = myPath.peekLast();
        if (last == null || last[1] != me.x || last[2] != me.z) myPath.addLast(new long[]{now, me.x, me.z});
        else last[0] = now;
        while (myPath.size() > 1 && now - myPath.peekFirst()[0] > LINGER) myPath.pollFirst();

        if (++ticks % 20 != 0) return;
        if (movement.get() && !unsettled()) watchMovement(); else lastSpot.clear();
        if (instantArrival.get()) {
            for (long key : held.judge(now, adaptive.get() ? 0 : instantWithin.get(), heldMin.get())) {
                // ground you only just left is still open because of you
                if (!unsettled() && !SelfActivity.INSTANCE.leftRecently(key, 10 * 60_000L)) mark(key, "already open when you came near");
            }
        }

        live.values().removeIf(t -> now - t > activeFor.get() * 1000L);
        changes.values().removeIf(c -> now - c[0] > activeFor.get() * 1000L);
        regions.values().removeIf(r -> { r.values().removeIf(t -> now - t > REGION_MEMORY); return r.isEmpty(); });
        if (announced.size() > 20000) announced.clear();

        if (!chat.get()) unsaid = 0;
        else if (unsaid > 0 && now - lastSaid >= CHAT_GAP) {
            ChunkPos cp = new ChunkPos(newest);
            shama.addon.util.Chat.info("[ActiveChunk] %d, %d: %s%s", cp.getStartX() + 8, cp.getStartZ() + 8, newestWhy,
                unsaid > 1 ? " (and " + (unsaid - 1) + " more)" : "");
            unsaid = 0; lastSaid = now;
        }
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.player == null) return;
        int pcx = mc.player.getChunkPos().x, pcz = mc.player.getChunkPos().z, r = chunkRange.get();
        SettingColor c = traceColor.get();
        Color fill = new Color(c.r, c.g, c.b, c.a);
        Color line = new Color(c.r, c.g, c.b, Math.min(255, c.a + 140));
        var cam = meteordevelopment.meteorclient.utils.render.RenderUtils.center;

        for (long key : live.keySet()) {
            ChunkPos cp = new ChunkPos(key);
            if (Math.abs(cp.x - pcx) > r || Math.abs(cp.z - pcz) > r) continue;
            double x0 = cp.getStartX(), z0 = cp.getStartZ(), y = boxY.get();
            event.renderer.box(x0, y, z0, x0 + 16, y + 1, z0 + 16, fill, line, shapeMode.get(), 0);
            if (tracers.get()) event.renderer.line(cam.x, cam.y, cam.z, x0 + 8, y, z0 + 8, line);
        }

        if (!regionsOn.get()) return;
        double maxSq = regionDistance.get() * regionDistance.get(), y = regionY.get();
        Color rl = regionColor.get(), rf = new Color(rl.r, rl.g, rl.b, 30);
        for (var e : regions.entrySet()) {
            if (e.getValue().size() < regionMin.get()) continue;
            double x0 = ChunkPos.getPackedX(e.getKey()) * 512.0, z0 = ChunkPos.getPackedZ(e.getKey()) * 512.0;
            double dx = x0 + 256 - mc.player.getX(), dz = z0 + 256 - mc.player.getZ();
            if (dx * dx + dz * dz <= maxSq) event.renderer.box(x0, y, z0, x0 + 512, y + 1, z0 + 512, rf, rl, ShapeMode.Both, 0);
        }
    }

    @Override
    public String getInfoString() { return live.isEmpty() ? null : Integer.toString(live.size()); }
}
