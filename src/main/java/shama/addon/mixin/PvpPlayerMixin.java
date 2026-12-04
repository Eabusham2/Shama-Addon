package shama.addon.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shama.addon.modules.MovementExtras;
import shama.addon.pvp.Pvp.ServerRotation;

/** Player hooks: turn to the server rotation for the tick and back again, and air stuck. */
@Mixin({ClientPlayerEntity.class})
public abstract class PvpPlayerMixin {
    @Inject(
        method = {"tick"},
        at = {@At("HEAD")}
    )
    private void shama$walkServerRotation(CallbackInfo ci) {
        ClientPlayerEntity self = (ClientPlayerEntity)(Object)this;
        if (MinecraftClient.getInstance().player == self) {
            ServerRotation.applyForMovement(self);
        }
    }

    @Inject(
        method = {"tick"},
        at = {@At("RETURN")}
    )
    private void shama$finishServerRotation(CallbackInfo ci) {
        ServerRotation.finishTick((ClientPlayerEntity)(Object)this);
    }

    @Inject(
        method = {"sendMovementPackets"},
        at = {@At("RETURN")}
    )
    private void shama$swapOutServerRotation(CallbackInfo ci) {
        ClientPlayerEntity self = (ClientPlayerEntity)(Object)this;
        if (MinecraftClient.getInstance().player == self) {
            ServerRotation.afterSend(self);
        }
    }

    @Inject(
        method = {"tickMovement"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void shama$airStuck(CallbackInfo ci) {
        if (MovementExtras.airStuck()) {
            ci.cancel();
        }
    }
}
