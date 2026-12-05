package shama.addon.mixin;

import shama.addon.modules.Noclip.VehicleHook;
import net.minecraft.entity.Entity;
import net.minecraft.entity.MovementType;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Vehicle hook: hands the ridden vehicle's own movement to noclip++ boat noclip, or to movement-extras++ boat fly and entity speed (old client engine). */
@Mixin({Entity.class})
public abstract class BoatNoclipEntityMoveMixin {
    @ModifyVariable(
        method = {"move"},
        at = @At("HEAD"),
        argsOnly = true
    )
    private Vec3d shama$entityControlVehicleMove(Vec3d movement, MovementType type) {
        return !VehicleHook.anyActive ? movement : VehicleHook.onEntityMove((Entity)(Object)this, type, movement);
    }
}
