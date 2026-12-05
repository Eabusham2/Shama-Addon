package shama.addon.mixin;

import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The current field of view, so the old client's chunk overlays keep their lines the same thickness on screen. */
@Mixin({GameRenderer.class})
public interface AccessorFoglessGameRenderer {
    @Invoker("getFov")
    float shama$getFov(Camera camera, float tickProgress, boolean changingFov);
}
