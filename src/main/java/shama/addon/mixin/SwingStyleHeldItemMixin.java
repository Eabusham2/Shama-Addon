package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import shama.addon.modules.SwingSpeed;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Arm;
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
        HeldItemRenderer renderer, float progress, MatrixStack poseStack, int side, Arm arm, Operation<Void> original
    ) {
        // Hand comes from the arm, not a sugar local: if another mod hooks this call too, MixinExtras
        // bridges the wrap and the bridge drops sugar locals (same VerifyError as the weapon inspect wrap).
        // renderFirstPersonItem passes the player's main arm for the main hand and the opposite for the off hand.
        ClientPlayerEntity player = MinecraftClient.getInstance().player;
        boolean mainHand = player == null || arm == player.getMainArm();
        SwingSpeed.SwingStyle module = SwingSpeed.SwingStyle.active;
        if (module != null && module.covers(mainHand)) {
            module.pose(poseStack, progress, side);
        } else {
            original.call(renderer, progress, poseStack, side, arm);
        }
    }
}
