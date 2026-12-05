package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.JumpingMount;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import shama.addon.modules.MovementExtras;

/** movement-extras++ boat fly, old client engine: a horse you fly does not also jump when you press jump to rise. */
@Mixin({ClientPlayerEntity.class})
public abstract class BoatFlyVehicleMixin {
    @ModifyReturnValue(
        method = {"getJumpingMount"},
        at = {@At("RETURN")}
    )
    private JumpingMount shama$boatFlyCancelJump(JumpingMount original) {
        return original != null && MovementExtras.BoatFly.cancelsMountJump((ClientPlayerEntity)(Object)this) ? null : original;
    }
}
