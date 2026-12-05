package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shama.addon.modules.HideChat.NoInvLeak;

/** hide-chat++ no inv leak in menus: your own slots, the dragged and carried stacks and their tooltips. */
@Mixin({HandledScreen.class})
public abstract class NoInvLeakScreenMixin {
    @Shadow
    protected Slot focusedSlot;

    @WrapOperation(
        method = {"drawSlot"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/screen/slot/Slot;getStack()Lnet/minecraft/item/ItemStack;"
        )}
    )
    private ItemStack shama$noInvLeakSlot(Slot slot, Operation<ItemStack> original) {
        ItemStack stack = (ItemStack)original.call(new Object[]{slot});
        return NoInvLeak.ownSlot(slot) ? NoInvLeak.container(stack, slot) : stack;
    }

    @WrapOperation(
        method = {"drawSlot"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/item/ItemStack;copyWithCount(I)Lnet/minecraft/item/ItemStack;"
        )}
    )
    private ItemStack shama$noInvLeakDragPreview(ItemStack stack, int count, Operation<ItemStack> original) {
        return NoInvLeak.dragged((ItemStack)original.call(new Object[]{stack, count}));
    }

    @ModifyVariable(
        method = {"drawItem"},
        at = @At("HEAD"),
        argsOnly = true
    )
    private ItemStack shama$noInvLeakCarried(ItemStack stack) {
        return NoInvLeak.carried(stack);
    }

    @Inject(
        method = {"drawMouseoverTooltip"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void shama$noInvLeakTooltip(DrawContext guiGraphics, int x, int y, CallbackInfo ci) {
        if (NoInvLeak.hidesTooltips() && NoInvLeak.ownSlot(this.focusedSlot)) {
            ci.cancel();
        }
    }
}
