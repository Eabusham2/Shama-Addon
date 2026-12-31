package shama.addon.detect;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import shama.addon.util.BlockPaths;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Finds shafts somebody dug and then plugged, and the exact blocks plugging them.
 *
 * Two things have to be true together, because caves manage either one on their own all the time:
 *   - the plug does not belong: a block that never generates underground, or a common one sitting in a ceiling made of
 *     something else
 *   - the air under it is a dug shaft: small, walled in on every side, and the same shape all the way down
 */
public final class HoleScan {
    /** How far a shaft may drift between one level and the next when staircases count too. */
    private static final int STAIR_DRIFT = 2;

    private final ClientWorld world;
    private final WorldChunk chunk;
    private final BlockPos.Mutable m = new BlockPos.Mutable();
    private final int depth, maxWidth, surfaceCapY;
    private final boolean stairs, obscure;
    private boolean unknown;

    /** The plugging blocks found, and whether a neighbouring chunk was missing for some of them. */
    public record Result(List<int[]> caps, boolean incomplete) {}

    private HoleScan(ClientWorld world, WorldChunk chunk, int depth, int maxWidth, int surfaceCapY, boolean stairs, boolean obscure) {
        this.world = world; this.chunk = chunk; this.depth = depth; this.maxWidth = maxWidth;
        this.surfaceCapY = surfaceCapY; this.stairs = stairs; this.obscure = obscure;
    }

    public static Result scan(ClientWorld world, WorldChunk chunk, int depth, int maxWidth, int surfaceCapY, boolean stairs, boolean obscure) {
        return new HoleScan(world, chunk, depth, maxWidth, surfaceCapY, stairs, obscure).run();
    }

    private Result run() {
        List<int[]> caps = new ArrayList<>();
        boolean incomplete = false;
        int bx = chunk.getPos().getStartX(), bz = chunk.getPos().getStartZ();
        int bottom = chunk.getBottomY() + 1, top = chunk.getTopYInclusive() - 1;
        for (int x = bx; x < bx + 16; x++) for (int z = bz; z < bz + 16; z++) {
            int air = 0;                                     // how much open air lies directly below y
            for (int y = bottom; y <= top; y++) {
                BlockState st = chunk.getBlockState(m.set(x, y, z));
                if (st.isAir()) { air++; continue; }
                int below = air;
                air = 0;
                if (below < depth || !isPlug(st)) continue;
                unknown = false;
                if (plugsShaft(x, y, z, st.getBlock(), top)) caps.add(new int[]{x, y, z});
                incomplete |= unknown;
            }
        }
        return new Result(caps, incomplete);
    }

    private boolean plugsShaft(int x, int y, int z, Block plug, int top) {
        // air above means it is a block sitting in an open hole, unless the hole is plugged flush with the ground
        if (isAir(x, y + 1, z)) {
            if (y < surfaceCapY) return false;
            for (int u = y + 2; u <= Math.min(top, y + 6); u++) if (!isAir(x, u, z)) return false;
        }

        Set<Long> shape = openPatch(x, y - 1, z);
        if (shape == null) return false;

        // the whole opening has to be shut, and the plug has to stand out from the ceiling around it
        int around = 0, same = 0;
        for (long c : shape) {
            int cx = (int) (c >> 32), cz = (int) c;
            if (isAir(cx, y, cz)) return false;
            for (int[] d : SIDES) {
                if (shape.contains(cell(cx + d[0], cz + d[1]))) continue;
                around++;
                if (blockAt(cx + d[0], y, cz + d[1]) == plug) same++;
            }
        }
        if (unknown || same * 4 > around) return false;

        // and the shaft keeps its shape on the way down
        Set<Long> last = shape;
        for (int d = 2; d <= depth; d++) {
            Set<Long> next = openPatch(x, y - d, z);
            if (next == null || !continues(last, next)) return false;
            last = next;
        }
        return !unknown;
    }

    private boolean continues(Set<Long> above, Set<Long> below) {
        if (above.equals(below)) return true;
        if (!stairs) return false;
        int moved = 0;
        for (long c : above) if (!below.contains(c)) moved++;
        for (long c : below) if (!above.contains(c)) moved++;
        return moved <= STAIR_DRIFT;
    }

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** The connected air at one level, or null when it is wider than anything people dig. */
    private Set<Long> openPatch(int x, int y, int z) {
        Set<Long> patch = new HashSet<>();
        ArrayDeque<long[]> open = new ArrayDeque<>();
        open.add(new long[]{x, z});
        patch.add(cell(x, z));
        int minX = x, maxX = x, minZ = z, maxZ = z;
        while (!open.isEmpty()) {
            long[] at = open.poll();
            for (int[] d : SIDES) {
                int nx = (int) at[0] + d[0], nz = (int) at[1] + d[1];
                if (patch.contains(cell(nx, nz)) || !isAir(nx, y, nz)) continue;
                minX = Math.min(minX, nx); maxX = Math.max(maxX, nx); minZ = Math.min(minZ, nz); maxZ = Math.max(maxZ, nz);
                if (maxX - minX >= maxWidth || maxZ - minZ >= maxWidth) return null;
                patch.add(cell(nx, nz));
                open.add(new long[]{nx, nz});
            }
            if (unknown) return null;
        }
        // people dig squares and strips; a ragged patch with corners missing is a crack in the rock
        return patch.size() == (maxX - minX + 1) * (maxZ - minZ + 1) ? patch : null;
    }

    private static long cell(int x, int z) { return ((long) x << 32) | (z & 0xffffffffL); }

    private boolean isAir(int x, int y, int z) {
        BlockState st = stateAt(x, y, z);
        return st != null && st.isAir();
    }

    private Block blockAt(int x, int y, int z) {
        BlockState st = stateAt(x, y, z);
        return st == null ? null : st.getBlock();
    }

    /** Reads across into the neighbouring chunk. One that has not arrived yet leaves the answer open. */
    private BlockState stateAt(int x, int y, int z) {
        if (x >> 4 == chunk.getPos().x && z >> 4 == chunk.getPos().z) return chunk.getBlockState(m.set(x, y, z));
        var next = world == null ? null : world.getChunk(x >> 4, z >> 4, ChunkStatus.FULL, false);
        if (next == null) { unknown = true; return null; }
        return next.getBlockState(m.set(x, y, z));
    }

    /**
     * A block used to plug a hole. Cobble, dirt and the like do turn up underground, so for those it is the ceiling
     * around them that decides. The rest never form down there at all, whatever is in somebody's hotbar when they
     * seal something behind them.
     */
    private boolean isPlug(BlockState st) {
        Block b = st.getBlock();
        if (b == Blocks.STONE || b == Blocks.NETHERRACK || b == Blocks.DIRT || b == Blocks.GRASS_BLOCK || b == Blocks.COARSE_DIRT || b == Blocks.ROOTED_DIRT
            || b == Blocks.COBBLESTONE || b == Blocks.MOSSY_COBBLESTONE || b == Blocks.COBBLED_DEEPSLATE || b == Blocks.OBSIDIAN || b == Blocks.CRYING_OBSIDIAN) return true;
        if (!obscure) return false;
        String p = BlockPaths.of(b);
        return p.endsWith("_planks") || p.endsWith("_wool") || p.endsWith("_concrete") || p.endsWith("_concrete_powder")
            || p.endsWith("terracotta") || p.equals("glass") || p.endsWith("_glass") || p.endsWith("glass_pane")
            || p.equals("bricks") || p.endsWith("_bricks") || p.equals("smooth_stone") || p.endsWith("_slab") || p.endsWith("_stairs")
            || p.endsWith("_log") || p.endsWith("_wood") || p.equals("bookshelf") || p.equals("crafting_table") || p.equals("furnace")
            || p.equals("copper_block") || p.endsWith("_copper") || p.equals("iron_block") || p.equals("gold_block")
            || p.equals("diamond_block") || p.equals("netherite_block") || p.equals("quartz_block") || p.endsWith("_quartz")
            || p.equals("blackstone") || p.endsWith("_blackstone") || p.equals("basalt") || p.equals("smooth_basalt")
            || p.equals("purpur_block") || p.equals("end_stone") || p.endsWith("prismarine") || p.equals("sea_lantern")
            || p.equals("glowstone") || p.equals("shroomlight") || p.equals("hay_block") || p.equals("packed_ice") || p.equals("blue_ice")
            || p.equals("snow_block") || p.equals("moss_block") || p.equals("packed_mud");
    }
}
