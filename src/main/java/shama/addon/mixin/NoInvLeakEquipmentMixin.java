package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import shama.addon.modules.HideChat.NoInvLeak;

/** hide-chat++ no inv leak: while your inventory-screen model is drawn, it reports no equipment. */
@Mixin({LivingEntity.class})
public abstract class NoInvLeakEquipmentMixin {
    @ModifyReturnValue(
        method = {"getEquippedStack"},
        at = {@At("RETURN")}
    )
    private ItemStack shama$noInvLeakBareModel(ItemStack stack) {
        return NoInvLeak.modelItem((LivingEntity)(Object)this, stack);
    }
}
