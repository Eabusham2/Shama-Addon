package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemDisplayContext;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Arm;
import org.spongepowered.asm.mixin.Mixin;
import shama.addon.modules.SwingSpeed;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** CS knife and 3D hand in swing-speed++: swaps the held sword for the knife model and plays the inspect animation. */
@Mixin({HeldItemRenderer.class})
public abstract class WeaponInspectHeldItemRendererMixin {
    @Inject(
        method = {"renderItem"},
        at = {@At("HEAD")}
    )
    private void shama$inspectHands(
        float partialTick, MatrixStack poseStack, OrderedRenderCommandQueue collector, ClientPlayerEntity player, int light, CallbackInfo ci
    ) {
        if (SwingSpeed.WeaponInspect.active != null) {
            SwingSpeed.WeaponInspect.handsBegin(poseStack);
        }
    }

    @WrapOperation(
        method = {"renderFirstPersonItem"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/render/item/HeldItemRenderer;renderItem(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/item/ItemStack;Lnet/minecraft/item/ItemDisplayContext;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;I)V"
        )}
    )
    private void shama$inspectItem(
        HeldItemRenderer renderer,
        LivingEntity entity,
        ItemStack stack,
        ItemDisplayContext context,
        MatrixStack poseStack,
        OrderedRenderCommandQueue collector,
        int light,
        Operation<Void> original
    ) {
        // Hand comes from the display context, not a sugar local: another mod's injector on this same
        // call makes MixinExtras bridge the wrap, and the bridge drops sugar locals (VerifyError:
        // locals[9] is top). renderFirstPersonItem picks the display context from the arm.
        boolean rightArm = context == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        boolean mainHand = rightArm == (entity.getMainArm() == Arm.RIGHT);
        if (SwingSpeed.WeaponInspect.active != null) {
            if (!SwingSpeed.WeaponInspect.renderItem(poseStack, entity, stack, context, collector, light, mainHand)) {
                original.call(renderer, entity, stack, context, poseStack, collector, light);
            }
        } else {
            if (SwingSpeed.HandModel.active != null) {
                SwingSpeed.HandModel.renderArm(poseStack, entity, stack, context, collector, light, mainHand);
            }

            original.call(renderer, entity, stack, context, poseStack, collector, light);
        }
    }
}
