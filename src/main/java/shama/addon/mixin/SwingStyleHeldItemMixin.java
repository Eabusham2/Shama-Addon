package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import shama.addon.modules.SwingSpeed;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Arm;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Swing animation in swing-speed++: plays the chosen styled swing instead of the normal one. */
@Mixin({HeldItemRenderer.class})
public abstract class SwingStyleHeldItemMixin {
    @WrapOperation(
        method = {"renderFirstPersonItem"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/render/item/HeldItemRenderer;swingArm(FLnet/minecraft/client/util/math/MatrixStack;ILnet/minecraft/util/Arm;)V"
        )}
    )
    private void shama$swingStyle(
        HeldItemRenderer renderer, float progress, MatrixStack poseStack, int side, Arm arm, Operation<Void> original, @Local(argsOnly = true) Hand hand
    ) {
        SwingSpeed.SwingStyle module = SwingSpeed.SwingStyle.active;
        if (module != null && module.covers(hand == Hand.MAIN_HAND)) {
            module.pose(poseStack, progress, side);
        } else {
            original.call(renderer, progress, poseStack, side, arm);
        }
    }
}
