package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import shama.addon.modules.SwingSpeed;
import org.spongepowered.asm.mixin.injection.At;

/** 3D hand in swing-speed++: draws the arm a second time stretched to the shoulder, so your whole arm shows in first person. */
@Mixin({HeldItemRenderer.class})
public abstract class HandModelHeldItemRendererMixin {
    @WrapOperation(
        method = {"renderArmHoldingItem", "renderArm"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/render/entity/PlayerEntityRenderer;renderRightArm(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;ILnet/minecraft/util/Identifier;Z)V"
        )}
    )
    private void shama$longRightArm(
        PlayerEntityRenderer<?> renderer,
        MatrixStack pose,
        OrderedRenderCommandQueue collector,
        int light,
        Identifier skin,
        boolean sleeve,
        Operation<Void> original
    ) {
        original.call(renderer, pose, collector, light, skin, sleeve);
        if (SwingSpeed.HandModel.active != null) {
            pose.push();
            SwingSpeed.HandModel.shoulder(pose, true, renderer);
            original.call(renderer, pose, collector, light, skin, sleeve);
            pose.pop();
        }
    }

    @WrapOperation(
        method = {"renderArmHoldingItem", "renderArm"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/render/entity/PlayerEntityRenderer;renderLeftArm(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;ILnet/minecraft/util/Identifier;Z)V"
        )}
    )
    private void shama$longLeftArm(
        PlayerEntityRenderer<?> renderer,
        MatrixStack pose,
        OrderedRenderCommandQueue collector,
        int light,
        Identifier skin,
        boolean sleeve,
        Operation<Void> original
    ) {
        original.call(renderer, pose, collector, light, skin, sleeve);
        if (SwingSpeed.HandModel.active != null) {
            pose.push();
            SwingSpeed.HandModel.shoulder(pose, false, renderer);
            original.call(renderer, pose, collector, light, skin, sleeve);
            pose.pop();
        }
    }
}
