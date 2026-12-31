package shama.addon.util;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FluidBlock;

/**
 * Tells a block somebody changed from one the server only just started, or stopped, showing you.
 *
 * Servers that hide the ground send plain rock in place of what is really there and swap it for the truth as you get
 * close. That arrives as ordinary block changes, stone, deepslate or netherrack turning into something else, and
 * reading it as somebody at work is what lights up empty ground.
 */
public final class Reveals {
    private Reveals() {}

    /** The rock servers fill hidden ground with. */
    public static boolean isFiller(Block b) {
        return b == Blocks.STONE || b == Blocks.DEEPSLATE || b == Blocks.NETHERRACK || b == Blocks.END_STONE;
    }

    /** Filler turning into something else, or something turning into filler. */
    public static boolean isReveal(BlockState old, BlockState now) {
        return isFiller(old.getBlock()) || isFiller(now.getBlock());
    }

    /** Changes the world makes by itself: fluids moving, plants and crystals growing, ore lighting up underfoot. */
    public static boolean isNatural(BlockState old, BlockState now) {
        Block a = old.getBlock(), b = now.getBlock();
        String from = BlockPaths.of(a), to = BlockPaths.of(b);
        if (loose(old) && (loose(now) || to.equals("obsidian") || to.equals("cobblestone") || to.equals("basalt"))) return true;
        if (a == b) return grows(from) || from.endsWith("redstone_ore") || from.startsWith("sculk") || from.endsWith("leaves")
            || from.equals("calibrated_sculk_sensor");
        // growing into open space, or on to the next stage; being broken is not growing
        if (grows(to) && (loose(old) || grows(from))) return true;
        // these come and go without anybody near
        if (from.endsWith("leaves") || from.equals("snow") || from.equals("ice") || to.equals("snow") || to.equals("ice")) return true;
        if (soil(from) && soil(to)) return true;
        return from.contains("copper") && to.contains("copper");
    }

    /** Open space: air, water, lava or fire. */
    private static boolean loose(BlockState s) {
        Block b = s.getBlock();
        return s.isAir() || b instanceof FluidBlock || b == Blocks.BUBBLE_COLUMN || b == Blocks.FIRE || b == Blocks.SOUL_FIRE;
    }

    private static boolean soil(String p) {
        return p.equals("dirt") || p.equals("grass_block") || p.equals("mycelium") || p.equals("podzol") || p.equals("farmland");
    }

    private static boolean grows(String p) {
        return switch (p) {
            case "small_amethyst_bud", "medium_amethyst_bud", "large_amethyst_bud", "amethyst_cluster", "pointed_dripstone",
                 "cave_vines", "cave_vines_plant", "weeping_vines", "weeping_vines_plant", "twisting_vines", "twisting_vines_plant",
                 "vine", "glow_lichen", "kelp", "kelp_plant", "seagrass", "tall_seagrass", "sugar_cane", "cactus", "cactus_flower",
                 "bamboo", "bamboo_sapling", "brown_mushroom", "red_mushroom", "chorus_plant", "chorus_flower", "wheat", "carrots",
                 "potatoes", "beetroots", "nether_wart", "cocoa", "sweet_berry_bush", "melon_stem", "pumpkin_stem", "sculk_vein" -> true;
            default -> false;
        };
    }
}
