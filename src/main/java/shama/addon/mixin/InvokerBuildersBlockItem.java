package shama.addon.mixin;

import net.minecraft.block.BlockState;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The block state a block item would place, for the old client's builder kit to check a placement before making it. */
@Mixin({BlockItem.class})
public interface InvokerBuildersBlockItem {
    @Invoker("getPlacementState")
    BlockState shama$getPlacementState(ItemPlacementContext context);
}
