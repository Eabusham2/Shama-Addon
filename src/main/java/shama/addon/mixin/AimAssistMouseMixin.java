package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Mouse;
import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import shama.addon.modules.CombatExtras;

/** combat-extras++ aim assist: adds a small extra turn to your own mouse turn, the way the old client did. */
@Mixin(Mouse.class)
public abstract class AimAssistMouseMixin {
    @WrapOperation(
        method = "updateMouse",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayerEntity;changeLookDirection(DD)V"),
        require = 0
    )
    private void shama$aimAssist(ClientPlayerEntity player, double yaw, double pitch, Operation<Void> original) {
        // No sugar local for the frame time: if another mod hooks this call too, MixinExtras bridges the wrap
        // and the bridge drops sugar locals (the held-item VerifyError). aimNudge times the frames itself.
        double[] turn = CombatExtras.aimNudge(player, yaw, pitch);
        if (turn != null) {
            yaw += turn[0];
            pitch += turn[1];
        }
        original.call(player, yaw, pitch);
    }
}
