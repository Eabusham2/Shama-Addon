package shama.addon.mixin;

import net.minecraft.screen.slot.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The real slot behind a creative-screen slot, so hide-chat++ no inv leak knows which of your slots it is. */
@Mixin(targets = {"net/minecraft/client/gui/screen/ingame/CreativeInventoryScreen$CreativeSlot"})
public interface AccessorNoInvLeakCreativeSlot {
    @Accessor("slot")
    Slot shama$target();
}
