package shama.addon.mixin;

import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Whether the game would draw a block outline right now (not in spectator, not with the HUD hidden), for block-overlay++. */
@Mixin({GameRenderer.class})
public interface AccessorBlockOverlayGameRenderer {
    @Invoker("shouldRenderBlockOutline")
    boolean shama$shouldRenderBlockOutline();
}
