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

    /** While auto-city++ or the crystal bot is digging, a held attack key must not start breaking something else. */
    @Inject(
        method = {"handleBlockBreaking"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void shama$autoCityContinueAttack(boolean down, CallbackInfo ci) {
        if (shama.addon.modules.AutoCity.mining() || shama.addon.modules.PvpBot.digging()) {
            ci.cancel();
        }
    }
}
