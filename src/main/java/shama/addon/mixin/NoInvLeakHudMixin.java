package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shama.addon.modules.HideChat.NoInvLeak;

/** hide-chat++ no inv leak on the HUD: hotbar items, the held-item name and the selected-slot highlight. */
@Mixin({InGameHud.class})
public abstract class NoInvLeakHudMixin {
    @Unique
    private static final Identifier SHAMA$SELECTION = Identifier.ofVanilla("hud/hotbar_selection");

    @ModifyVariable(
        method = {"renderHotbarItem"},
        at = @At("HEAD"),
        argsOnly = true
    )
    private ItemStack shama$noInvLeakHotbar(ItemStack stack, @Local(argsOnly = true, ordinal = 2) int seed) {
        return NoInvLeak.hotbar(stack, seed);
    }

    @Inject(
        method = {"renderHeldItemTooltip"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void shama$noInvLeakItemName(DrawContext guiGraphics, CallbackInfo ci) {
        if (NoInvLeak.hidesItemName()) {
            ci.cancel();
        }
    }

    @WrapWithCondition(
        method = {"renderHotbar"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/gui/DrawContext;drawGuiTexture(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/util/Identifier;IIII)V"
        )}
    )
    private boolean shama$noInvLeakSelection(DrawContext guiGraphics, RenderPipeline pipeline, Identifier sprite, int x, int y, int width, int height) {
        return !(NoInvLeak.hidesSelectedSlot() && SHAMA$SELECTION.equals(sprite));
    }
}
