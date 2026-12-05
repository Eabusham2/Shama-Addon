package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.EntityRenderManager;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.SkinTextures;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import shama.addon.modules.FakeVisuals;

/** fake-visuals++ skin change: your first-person arm wears the chosen skin too, on the matching wide or slim arm. */
@Mixin({HeldItemRenderer.class})
public abstract class SkinChangeHeldItemMixin {
    @Shadow
    @Final
    private MinecraftClient client;
    @Shadow
    @Final
    private EntityRenderManager entityRenderDispatcher;

    @WrapOperation(
        method = {"renderArmHoldingItem", "renderArm"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/render/entity/PlayerEntityRenderer;renderRightArm(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;ILnet/minecraft/util/Identifier;Z)V"
        ), @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/render/entity/PlayerEntityRenderer;renderLeftArm(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;ILnet/minecraft/util/Identifier;Z)V"
        )}
    )
    private void shama$skinChangeArm(
        PlayerEntityRenderer<?> renderer,
        MatrixStack poseStack,
        OrderedRenderCommandQueue collector,
        int light,
        Identifier texture,
        boolean sleeve,
        Operation<Void> original
    ) {
        ClientPlayerEntity player = this.client.player;
        if (player != null) {
            SkinTextures own = player.getSkin();
            SkinTextures skin = FakeVisuals.skinFor(player.getId(), own);
            if (skin != own) {
                texture = skin.comp_1626().comp_3627();
                PlayerEntityRenderer<AbstractClientPlayerEntity> byModel = ((AccessorSkinChangeEntityRenderManager)this.entityRenderDispatcher)
                    .shama$skinChangePlayerRenderers()
                    .get(skin.comp_1629());
                if (byModel != null) {
                    renderer = byModel;
                }
            }
        }

        original.call(new Object[]{renderer, poseStack, collector, light, texture, sleeve});
    }
}
