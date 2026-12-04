package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.gui.hud.InGameOverlayRenderer;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import shama.addon.modules.CameraTweaks;

/** Render-time FOV in camera-tweaks++: keeps pumpkin, portal and other screen overlays their normal size. */
@Mixin({InGameOverlayRenderer.class})
public abstract class CustomFovOverlayMixin {
    @ModifyExpressionValue(
        method = {"renderOverlays"},
        at = {@At(
            value = "NEW",
            target = "()Lnet/minecraft/client/util/math/MatrixStack;"
        )}
    )
    private MatrixStack shama$undoCustomFov(MatrixStack poseStack) {
        float scale = CameraTweaks.screenEffectScale();
        if (scale != 1.0F) {
            poseStack.peek().getPositionMatrix().scale(scale, scale, 1.0F);
        }

        return poseStack;
    }
}
