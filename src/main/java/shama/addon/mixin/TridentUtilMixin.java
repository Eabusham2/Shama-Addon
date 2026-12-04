package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import shama.addon.modules.TridentBoost;
import net.minecraft.item.TridentItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Trident util in trident-boost++: riptide out of water and a shorter charge. */
@Mixin({TridentItem.class})
public abstract class TridentUtilMixin {
    @ModifyExpressionValue(
        method = {"use", "onStoppedUsing"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/entity/player/PlayerEntity;isTouchingWaterOrRain()Z"
        )},
        require = 0
    )
    private boolean shama$allowOutOfWater(boolean original) {
        return original || TridentBoost.allowOutOfWater();
    }

    @ModifyExpressionValue(
        method = {"onStoppedUsing"},
        at = {@At(
            value = "CONSTANT",
            args = {"intValue=10"}
        )},
        require = 0
    )
    private int shama$scaleMinCharge(int original) {
        return TridentBoost.minChargeTicks(original);
    }
}
