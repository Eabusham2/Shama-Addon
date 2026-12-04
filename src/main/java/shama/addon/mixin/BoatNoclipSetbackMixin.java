package shama.addon.mixin;

import shama.addon.modules.Noclip;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.VehicleMoveS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Boat noclip in noclip++: tells the engine when the server pulls the boat back. */
@Mixin({ClientPlayNetworkHandler.class})
public abstract class BoatNoclipSetbackMixin {
    @Inject(
        method = {"onVehicleMove"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/network/packet/c2s/play/VehicleMoveC2SPacket;fromVehicle(Lnet/minecraft/entity/Entity;)Lnet/minecraft/network/packet/c2s/play/VehicleMoveC2SPacket;"
        )}
    )
    private void shama$boatFlyVehicleSetback(VehicleMoveS2CPacket packet, CallbackInfo ci) {

        Noclip.BoatNoclip noclip = Noclip.BoatNoclip.active;
        if (noclip != null) {
            noclip.onVehicleSetback();
        }
    }
}
