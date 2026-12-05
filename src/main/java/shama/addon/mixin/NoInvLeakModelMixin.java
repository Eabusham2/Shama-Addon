package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.render.entity.state.EntityRenderState;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import shama.addon.modules.HideChat.NoInvLeak;

/** hide-chat++ no inv leak: your player model in the inventory screen is drawn without armour or held items. */
@Mixin({InventoryScreen.class})
public abstract class NoInvLeakModelMixin {
    @WrapOperation(
        method = {"drawEntity"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screen/ingame/InventoryScreen;drawEntity(Lnet/minecraft/entity/LivingEntity;)Lnet/minecraft/client/render/entity/state/EntityRenderState;"
        )}
    )
    private static EntityRenderState shama$noInvLeakModel(LivingEntity entity, Operation<EntityRenderState> original) {
        if (!NoInvLeak.hidesModelOf(entity)) {
            return (EntityRenderState)original.call(new Object[]{entity});
        } else {
            NoInvLeak.bareModel(true);

            try {
                return (EntityRenderState)original.call(new Object[]{entity});
            } finally {
                NoInvLeak.bareModel(false);
            }
        }
    }
}
