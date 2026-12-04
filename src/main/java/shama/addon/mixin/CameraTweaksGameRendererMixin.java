package shama.addon.mixin;

import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shama.addon.modules.CameraTweaks;

/** Runs camera-tweaks++'s screen passes (colour grading, motion blur) right after the world is drawn, before the HUD. */
@Mixin({GameRenderer.class})
public abstract class CameraTweaksGameRendererMixin {
    @Inject(
        method = {"render"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/render/fog/FogRenderer;rotate()V"
        )}
    )
    private void shama$screenPasses(RenderTickCounter deltaTracker, boolean renderLevel, CallbackInfo ci) {
        CameraTweaks.afterWorld(renderLevel);
    }
}
