package shama.addon.mixin;

import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shama.addon.pvp.Pvp.ServerRotation;

/** Start every client tick with a clean server-rotation request. */
@Mixin({MinecraftClient.class})
public abstract class PvpClientMixin {
    @Inject(
        method = {"tick"},
        at = {@At("HEAD")}
    )
    private void shama$onTickStart(CallbackInfo ci) {
        ServerRotation.startTick();
    }
}
