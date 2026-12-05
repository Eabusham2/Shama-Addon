package shama.addon.mixin;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.entity.BoatMoveEvent;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shama.addon.modules.MovementExtras;

/**
 * Meteor's own boat fly engine in movement-extras++: posts Meteor's BoatMoveEvent just before the boat moves, the way
 * Meteor's mixin did before Meteor folded boat fly into its Entity Control.
 */
@Mixin({AbstractBoatEntity.class})
public abstract class BoatFlyTickMixin {
    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/vehicle/AbstractBoatEntity;move(Lnet/minecraft/entity/MovementType;Lnet/minecraft/util/math/Vec3d;)V"))
    private void shama$onTickInvokeMove(CallbackInfo info) {
        if (MovementExtras.meteorBoatFlyOn()) {
            MeteorClient.EVENT_BUS.post(BoatMoveEvent.get((AbstractBoatEntity)(Object)this));
        }
    }
}
