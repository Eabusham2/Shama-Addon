package shama.addon.mixin;

import net.minecraft.client.render.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shama.addon.modules.BlockOverlay;

/** Hides the vanilla block outline while block-overlay++ draws its own. */
@Mixin({WorldRenderer.class})
public abstract class BlockOverlayWorldRendererMixin {
    @Inject(
        method = {"renderTargetBlockOutline"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void shama$hideVanillaOutline(CallbackInfo ci) {
        if (BlockOverlay.hidesVanillaOutline()) {
            ci.cancel();
        }
    }
}
