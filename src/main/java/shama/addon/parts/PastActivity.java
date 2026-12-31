package shama.addon.parts;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.CropBlock;
import net.minecraft.block.NetherWartBlock;
import net.minecraft.network.packet.s2c.play.UnloadChunkS2CPacket;
import net.minecraft.registry.RegistryKey;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import shama.addon.modules.ChunkFinder;
import shama.addon.util.BlockPaths;
import shama.addon.util.InhabitedClock;
import shama.addon.util.Part;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Signs that somebody was at a chunk before you, part of chunk-finder++: plants that have nearly all finished growing,
 * chunks that came back different from how you left them, and the time the game itself has recorded there.
 */
public final class PastActivity extends Part {
    /** Being this far above the hiding height still changes what a server shows you below it. */
    private static final int HIDING_MARGIN = 24;
    private static final int MAX_KEPT = 20000;

    private final ChunkFinder finder;

    private final SettingGroup sg = settings.createGroup("Was active");

    private final Setting<Boolean> pastActivity = sg.add(new BoolSetting.Builder()
        .name("was-active")
        .description("Flag chunks somebody was at before you got there. For chunks that are active at this moment, use active-chunk-detector++.")
        .defaultValue(true).onChanged(v -> refresh()).build());

    private final Setting<Boolean> tickEvidence = sg.add(new BoolSetting.Builder()
        .name("has-grown")
        .description("Flag chunks whose crops, cane, cactus, bamboo, kelp, vines or crystals have nearly all finished growing. Plants only grow while somebody is near, and wild ones generate at every size, so a patch where almost everything is full grown has had company for a long time.")
        .defaultValue(true).visible(pastActivity::get).build());
    private final Setting<Integer> grownMin = sg.add(new IntSetting.Builder()
        .name("min-grown")
        .description("How many full-grown plants of one kind a chunk needs. At least seven in ten of that kind have to be full grown as well.")
        .defaultValue(12).min(2).max(200).sliderRange(4, 60).visible(() -> pastActivity.get() && tickEvidence.get()).build());

    private final Setting<Boolean> stateCompare = sg.add(new BoolSetting.Builder()
        .name("state-change")
        .description("Remember each chunk as it leaves your view and compare it when it comes back. Crops, saplings, leaves, grass and vines only change while a player is near, so if they moved while you were away, somebody was there. Below the hiding height it also catches a chunk that was filled in last time and is real this time, or the other way round.")
        .defaultValue(true).visible(pastActivity::get).build());
    private final Setting<Integer> minGapSeconds = sg.add(new IntSetting.Builder()
        .name("min-gap")
        .description("How long you must have been away before a comparison counts, in seconds. Too short and you catch what your own visit left running.")
        .defaultValue(60).min(5).max(3600).sliderRange(15, 600).visible(() -> pastActivity.get() && stateCompare.get()).build());
    private final Setting<Integer> minDrift = sg.add(new IntSetting.Builder()
        .name("min-change")
        .description("How many growing blocks, or contents, have to have changed before it counts.")
        .defaultValue(3).min(1).max(100).sliderRange(1, 20).visible(() -> pastActivity.get() && stateCompare.get()).build());
    private final Setting<Integer> hiddenBelow = sg.add(new IntSetting.Builder()
        .name("hidden-below-y")
        .description("The height below which a server may be hiding the ground by filling it in solid. What it shows down there depends on how deep you are yourself, so visits are only compared when you were well above this height both times.")
        .defaultValue(0).min(-64).max(320).sliderRange(-64, 64).visible(() -> pastActivity.get() && stateCompare.get()).build());
    private final Setting<Boolean> contentsCompare = sg.add(new BoolSetting.Builder()
        .name("contents-change")
        .description("Also compare how many containers and other block entities a chunk holds against the last time you were there. If things were added or taken away while you were gone, somebody was there. Uses min-gap and min-change above.")
        .defaultValue(true).visible(() -> pastActivity.get() && stateCompare.get()).build());

    private final Setting<Boolean> inhabited = sg.add(new BoolSetting.Builder()
        .name("total-time-here")
        .description("Flag chunks the game says players have spent a long time in. It is recorded per chunk and survives after they leave, so it points at where somebody actually lives rather than where they walked. Works in singleplayer and worlds you host; other servers never send this clock, so there it stays quiet.")
        .defaultValue(true).visible(pastActivity::get).build());
    private final Setting<Integer> inhabitedMinutes = sg.add(new IntSetting.Builder()
        .name("minutes-spent")
        .description("How many minutes of recorded presence a chunk needs.")
        .defaultValue(120).min(1).max(6000).sliderRange(10, 600).visible(() -> pastActivity.get() && inhabited.get()).build());

    /** One visit to a chunk, reduced to the parts that matter. */
    private static final class Visit {
        /** Sections below the hiding height that came as a solid fill, which natural ground never is. */
        final int filled;
        final int contentsIn;
        /** Whether you were deep enough yourself to change what the server shows there. */
        boolean deep;
        volatile Map<Integer, Integer> growing;    // block state -> how many, above the hiding height, when you left
        volatile int contentsOut;
        volatile long leftAt;                      // 0 while the chunk is still loaded
        Visit(int filled, int contentsIn, boolean deep) { this.filled = filled; this.contentsIn = contentsIn; this.deep = deep; }
    }

    private final Map<Long, Visit> visits = new ConcurrentHashMap<>();
    private RegistryKey<World> dimension;
    private ExecutorService worker;

    public PastActivity(ChunkFinder finder) {
        super(finder);
        this.finder = finder;
    }

    @Override protected boolean wanted() { return pastActivity.get(); }

    @Override
    protected void onActivate() {
        visits.clear();
        worker = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "shama-pastactivity");
            t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
    }

    @Override
    protected void onDeactivate() {
        visits.clear();
        if (worker != null) { worker.shutdownNow(); worker = null; }
    }

    private void offThread(Runnable r) {
        ExecutorService w = worker;
        if (w == null) return;
        try { w.submit(() -> { try { r.run(); } catch (Throwable ignored) {} }); }
        catch (RejectedExecutionException ignored) {}
    }

    private boolean deepNow() { return mc.player != null && mc.player.getY() < hiddenBelow.get() + HIDING_MARGIN; }

    @EventHandler
    private void onChunkData(ChunkDataEvent event) {
        if (!(event.chunk() instanceof WorldChunk chunk) || mc.world == null) return;
        if (!mc.world.getRegistryKey().equals(dimension)) { dimension = mc.world.getRegistryKey(); visits.clear(); }
        long key = chunk.getPos().toLong(), now = System.currentTimeMillis();

        if (inhabited.get()) InhabitedClock.read(chunk.getPos(), ticks -> {
            long minutes = ticks / 20 / 60;
            if (isActive() && minutes >= inhabitedMinutes.get()) finder.flagPast(key, minutes + " minutes spent here");
        });

        boolean compare = stateCompare.get(), growth = tickEvidence.get();
        if (!compare && !growth) return;
        int contents = chunk.getBlockEntities().size(), needed = grownMin.get(), below = hiddenBelow.get();
        boolean deep = deepNow();
        offThread(() -> {
            if (compare) {
                Visit visit = new Visit(countFilled(chunk, below), contents, deep);
                if (visits.size() > MAX_KEPT) visits.clear();
                Visit before = visits.put(key, visit);
                // comparing needs a finished visit, and both seen from the same side of the hiding height
                if (before != null && before.leftAt > 0 && !before.deep && !deep && (now - before.leftAt) / 1000 >= minGapSeconds.get())
                    compareVisits(key, before, visit, readGrowing(chunk, below), (now - before.leftAt) / 1000);
            }
            if (growth) {
                String grown = fullGrown(chunk, needed);
                if (grown != null) finder.flagPast(key, grown);
            }
        });
    }

    /** A chunk leaving your view: remember exactly how it was, to compare when it comes back. */
    @EventHandler
    private void onUnload(PacketEvent.Receive event) {
        if (!stateCompare.get() || !(event.packet instanceof UnloadChunkS2CPacket p) || mc.world == null) return;
        ChunkPos cp = p.comp_1726();
        if (!(mc.world.getChunk(cp.x, cp.z, ChunkStatus.FULL, false) instanceof WorldChunk chunk)) return;
        int contents = chunk.getBlockEntities().size(), below = hiddenBelow.get();
        boolean deep = deepNow();
        long now = System.currentTimeMillis();
        // the chunk object stops changing once it is dropped, so reading it a moment later is exact
        offThread(() -> {
            Visit visit = visits.get(cp.toLong());
            if (visit == null) return;
            visit.growing = readGrowing(chunk, below);
            visit.contentsOut = contents;
            visit.deep |= deep;
            visit.leftAt = now;
        });
    }

    private void compareVisits(long key, Visit before, Visit now, Map<Integer, Integer> growing, long gap) {
        // both looked at as the chunk arrived, so what the server revealed while you stood there does not count
        if (before.filled > 0 && now.filled == 0) { finder.flagPast(key, "hidden ground came back real after " + gap + "s"); return; }
        if (before.filled == 0 && now.filled >= 2) { finder.flagPast(key, "real ground last time, filled in now"); return; }

        if (contentsCompare.get()) {
            // outside both what was there when you came and what was there when you left: not your doing
            int added = now.contentsIn - Math.max(before.contentsIn, before.contentsOut);
            int gone = Math.min(before.contentsIn, before.contentsOut) - now.contentsIn;
            if (Math.max(added, gone) >= minDrift.get()) { finder.flagPast(key, "contents changed in the " + gap + "s you were away"); return; }
        }

        Map<Integer, Integer> old = before.growing;
        if (old == null) return;
        int changed = 0;
        for (var e : old.entrySet()) changed += Math.abs(e.getValue() - growing.getOrDefault(e.getKey(), 0));
        for (var e : growing.entrySet()) if (!old.containsKey(e.getKey())) changed += e.getValue();
        changed /= 2;                                        // each change moves one block between two states
        if (changed >= minDrift.get()) finder.flagPast(key, changed + " growing blocks changed in the " + gap + "s you were away");
    }

    private static int countFilled(WorldChunk chunk, int below) {
        int filled = 0;
        ChunkSection[] sections = chunk.getSectionArray();
        for (int i = 0; i < sections.length; i++) {
            if (sections[i] == null || sections[i].isEmpty() || (chunk.sectionIndexToCoord(i) << 4) + 15 >= below) continue;
            int[] solid = {0, 0};                            // different states, blocks
            sections[i].getBlockStateContainer().count((st, n) -> { if (!st.isAir()) { solid[0]++; solid[1] += n; } });
            if (solid[1] == 4096 && solid[0] <= 2) filled++;
        }
        return filled;
    }

    /** How many there are of each block that only changes while the ground is being run: crops, saplings, leaves, grass and the rest. */
    private static Map<Integer, Integer> readGrowing(WorldChunk chunk, int below) {
        Map<Integer, Integer> growing = new HashMap<>();
        ChunkSection[] sections = chunk.getSectionArray();
        for (int i = 0; i < sections.length; i++) {
            ChunkSection sec = sections[i];
            if (sec == null || sec.isEmpty() || !sec.hasRandomBlockTicks() || (chunk.sectionIndexToCoord(i) << 4) < below) continue;
            sec.getBlockStateContainer().count((st, n) -> {
                // amethyst and dripstone are left out: some servers hide those on their own
                String p = BlockPaths.of(st.getBlock());
                if (st.hasRandomTicks() && !p.contains("amethyst") && !p.contains("dripstone")) growing.merge(Block.getRawIdFromState(st), n, Integer::sum);
            });
        }
        return growing;
    }

    // ---------------------------------------------------------------- full-grown plants

    /** What has grown out here, or null when it looks like any wild patch. */
    private static String fullGrown(WorldChunk chunk, int needed) {
        Map<String, int[]> kinds = new HashMap<>();          // plant -> {full grown, all}
        ChunkSection[] sections = chunk.getSectionArray();
        BlockPos.Mutable m = new BlockPos.Mutable();
        int bx = chunk.getPos().getStartX(), bz = chunk.getPos().getStartZ();
        for (int i = 0; i < sections.length; i++) {
            ChunkSection sec = sections[i];
            if (sec == null || sec.isEmpty() || !sec.hasAny(st -> kindOf(st) != null)) continue;
            int base = chunk.sectionIndexToCoord(i) << 4;
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                BlockState st = sec.getBlockState(x, y, z);
                String kind = st.isAir() ? null : kindOf(st);
                if (kind == null) continue;
                int full = growth(chunk, m, st, kind, bx + x, base + y, bz + z);
                if (full < 0) continue;
                int[] n = kinds.computeIfAbsent(kind, k -> new int[2]);
                n[0] += full; n[1]++;
            }
        }
        for (var e : kinds.entrySet()) {
            int full = e.getValue()[0], all = e.getValue()[1];
            if (full >= needed && full * 10 >= all * 7) return full + " of " + all + " " + e.getKey() + " fully grown";
        }
        return null;
    }

    private static String kindOf(BlockState st) {
        String p = BlockPaths.of(st.getBlock());
        return switch (p) {
            case "wheat", "carrots", "potatoes", "beetroots", "sugar_cane", "cactus", "bamboo", "kelp", "twisting_vines", "weeping_vines", "cave_vines" -> p.replace('_', ' ');
            case "nether_wart" -> "nether wart";
            case "small_amethyst_bud", "medium_amethyst_bud", "large_amethyst_bud", "amethyst_cluster" -> "amethyst crystals";
            default -> null;
        };
    }

    /** 1 for a plant that has finished growing, 0 for one that has not, -1 for a block that is only part of a taller one. */
    private static int growth(WorldChunk chunk, BlockPos.Mutable m, BlockState st, String kind, int x, int y, int z) {
        if (st.getBlock() instanceof CropBlock crop) return crop.isMature(st) ? 1 : 0;
        if (st.getBlock() instanceof NetherWartBlock) return st.get(Properties.AGE_3) == 3 ? 1 : 0;
        if (kind.equals("amethyst crystals")) return BlockPaths.of(st.getBlock()).equals("amethyst_cluster") ? 1 : 0;
        if (st.contains(Properties.AGE_25)) return st.get(Properties.AGE_25) == 25 ? 1 : 0;
        // cane, cactus and bamboo: measured once, from the top block down
        if (y < chunk.getTopYInclusive() && chunk.getBlockState(m.set(x, y + 1, z)).isOf(st.getBlock())) return -1;
        int tall = 1;
        while (y - tall >= chunk.getBottomY() && chunk.getBlockState(m.set(x, y - tall, z)).isOf(st.getBlock())) tall++;
        return tall >= (kind.equals("bamboo") ? 12 : 3) ? 1 : 0;
    }
}
