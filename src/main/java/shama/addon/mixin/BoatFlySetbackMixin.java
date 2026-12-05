package shama.addon.mixin;

import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.VehicleMoveS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shama.addon.modules.MovementExtras;

/** movement-extras++ boat fly, old client engine: tells the anti fly kick when the server pulls the vehicle back. */
@Mixin({ClientPlayNetworkHandler.class})
public abstract class BoatFlySetbackMixin {
    @Inject(
        method = {"onVehicleMove"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/network/packet/c2s/play/VehicleMoveC2SPacket;fromVehicle(Lnet/minecraft/entity/Entity;)Lnet/minecraft/network/packet/c2s/play/VehicleMoveC2SPacket;"
        )}
    )
    private void shama$boatFlyVehicleSetback(VehicleMoveS2CPacket packet, CallbackInfo ci) {
        MovementExtras.BoatFly fly = MovementExtras.BoatFly.active;
        if (fly != null) {
            fly.onVehicleSetback();
        }
    }
}
