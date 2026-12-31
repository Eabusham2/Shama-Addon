package shama.addon.detect;

import net.minecraft.server.network.ChunkFilter;
import net.minecraft.util.math.ChunkPos;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds chunks the server already had in memory when you came near them.
 *
 * Every step across a chunk border brings a new edge of chunks into range at the same moment. The ones somebody else
 * is holding open are sent at once; the rest have to be read from disk first. So what counts is how long each chunk
 * took compared with the others on its own edge. A quick group side by side, with a clear gap to the slow ones, is
 * ground that was already open. When the whole edge arrives together there is nothing to tell apart and nothing is
 * reported.
 */
public final class HeldChunks {
    /** How long to wait for the slow part of an edge before judging it. */
    private static final long JUDGE_AFTER = 4000;
    /** The gap between quick and slow has to be at least this wide, on top of being three times as long. */
    private static final long MIN_GAP = 100;

    private static final class Edge {
        final int cx, cz, ox, oz, range;
        final long at;
        final Map<Long, Long> waits = new HashMap<>();
        Edge(int cx, int cz, int ox, int oz, int range, long at) { this.cx = cx; this.cz = cz; this.ox = ox; this.oz = oz; this.range = range; this.at = at; }
        boolean brings(int x, int z) {
            return ChunkFilter.isWithinDistance(cx, cz, range, x, z, true) && !ChunkFilter.isWithinDistance(ox, oz, range, x, z, true);
        }
    }

    private final ArrayDeque<Edge> edges = new ArrayDeque<>();
    private boolean known;
    private int lastX, lastZ;

    public synchronized void clear() { edges.clear(); known = false; }

    /** The server moved the middle of the area it sends you. */
    public synchronized void centre(int cx, int cz, int range, long now) {
        int dx = Math.abs(cx - lastX), dz = Math.abs(cz - lastZ);
        if (known && Math.max(dx, dz) > 2) edges.clear();              // you were moved: everything loads at once
        else if (known && dx + dz > 0) {
            edges.addLast(new Edge(cx, cz, lastX, lastZ, range, now));
            if (edges.size() > 64) edges.pollFirst();
        }
        lastX = cx; lastZ = cz; known = true;
    }

    /** A chunk came in. It belongs to the edge that first brought it into range. */
    public synchronized void arrived(int x, int z, long now) {
        for (Edge e : edges) {
            if (!e.brings(x, z)) continue;
            e.waits.putIfAbsent(ChunkPos.toLong(x, z), now - e.at);
            return;
        }
    }

    /**
     * Judge the edges that have had time to finish.
     *
     * @param within how fast counts as already open, in milliseconds; 0 compares each chunk with the rest of its edge
     * @param min    how many quick chunks have to touch each other
     */
    public synchronized List<Long> judge(long now, int within, int min) {
        List<Long> held = new ArrayList<>();
        for (Iterator<Edge> it = edges.iterator(); it.hasNext(); ) {
            Edge e = it.next();
            if (now - e.at < JUDGE_AFTER) break;
            it.remove();
            held.addAll(quickGroup(e.waits, within, min));
        }
        return held;
    }

    private static Set<Long> quickGroup(Map<Long, Long> waits, int within, int min) {
        List<Long> sorted = new ArrayList<>(waits.values());
        Collections.sort(sorted);
        long cutoff = -1;
        if (within > 0) {
            // a fixed limit still needs slow neighbours, or a quick server would light up everything
            if (sorted.size() >= min + 3 && sorted.get(sorted.size() - 3) > within) cutoff = within;
        } else {
            double best = 3;
            for (int k = Math.max(1, min); k <= sorted.size() - 3; k++) {
                long quick = Math.max(1, sorted.get(k - 1)), slow = sorted.get(k);
                if (slow - quick >= MIN_GAP && (double) slow / quick >= best) { best = (double) slow / quick; cutoff = quick; }
            }
        }
        if (cutoff < 0) return Set.of();

        Set<Long> quick = new HashSet<>();
        for (var w : waits.entrySet()) if (w.getValue() <= cutoff) quick.add(w.getKey());
        Set<Long> biggest = Set.of();
        while (!quick.isEmpty()) {
            Set<Long> group = new HashSet<>();
            ArrayDeque<Long> open = new ArrayDeque<>();
            Long first = quick.iterator().next();
            quick.remove(first); open.add(first);
            while (!open.isEmpty()) {
                long k = open.poll();
                group.add(k);
                int x = ChunkPos.getPackedX(k), z = ChunkPos.getPackedZ(k);
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                    long n = ChunkPos.toLong(x + dx, z + dz);
                    if (quick.remove(n)) open.add(n);
                }
            }
            if (group.size() > biggest.size()) biggest = group;
        }
        return biggest.size() >= min ? biggest : Set.of();
    }
}
