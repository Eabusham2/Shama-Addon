package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import shama.addon.modules.Noclip.VehicleHook;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Vehicle hook: stops the paddles turning the boat during boat noclip or boat fly, so it faces where you look. */
@Mixin({AbstractBoatEntity.class})
public abstract class BoatNoclipPaddleMixin {
    @ModifyExpressionValue(
        method = {"updatePaddles"},
        at = {@At(
            value = "FIELD",
            target = "Lnet/minecraft/entity/vehicle/AbstractBoatEntity;pressingLeft:Z",
            opcode = 180
        )}
    )
    private boolean shama$entityControlInputLeft(boolean original) {
        return original && !VehicleHook.locksBoatTurning((AbstractBoatEntity)(Object)this);
    }

    @ModifyExpressionValue(
        method = {"updatePaddles"},
        at = {@At(
            value = "FIELD",
            target = "Lnet/minecraft/entity/vehicle/AbstractBoatEntity;pressingRight:Z",
            opcode = 180
        )}
    )
    private boolean shama$entityControlInputRight(boolean original) {
        return original && !VehicleHook.locksBoatTurning((AbstractBoatEntity)(Object)this);
    }
}
