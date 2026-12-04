package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import shama.addon.modules.CameraTweaks;

/** Render-time FOV in camera-tweaks++: swaps the FOV the game draws with, leaving your FOV option alone. */
@Mixin({GameRenderer.class})
public abstract class CustomFovGameRendererMixin {
    @Shadow
    public abstract boolean isRenderingPanorama();

    @ModifyReturnValue(
        method = {"getFov"},
        at = {@At("RETURN")}
    )
    private float shama$customFov(float original, @Local(argsOnly = true) boolean useFovSetting) {
        float fov = !this.isRenderingPanorama() ? CameraTweaks.renderFov(original) : original;
        if (!useFovSetting) {
            CameraTweaks.hudFovApplied(original, fov);
        }

        return fov;
    }
}
