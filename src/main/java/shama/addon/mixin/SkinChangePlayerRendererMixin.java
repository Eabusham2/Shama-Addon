package shama.addon.mixin;

import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.entity.PlayerLikeEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shama.addon.modules.FakeVisuals;

/** fake-visuals++ skin change: puts the chosen skin on players as they are drawn. */
@Mixin({PlayerEntityRenderer.class})
public abstract class SkinChangePlayerRendererMixin {
    @Inject(
        method = {"updateRenderState"},
        at = {@At("TAIL")}
    )
    private void shama$injectSkin(PlayerLikeEntity entity, PlayerEntityRenderState state, float partialTick, CallbackInfo ci) {
        state.skinTextures = FakeVisuals.skinFor(state.id, state.skinTextures);
    }
}
