package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import shama.addon.modules.Bypass.TranslationGuard;
import net.minecraft.client.gui.screen.ingame.AnvilScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import org.spongepowered.asm.mixin.Mixin;

@Mixin({AnvilScreen.class})
public abstract class TranslationGuardAnvilScreenMixin {
    @WrapMethod(
        method = {"onSlotUpdate"}
    )
    private void shama$guardSlot(ScreenHandler menu, int slot, ItemStack stack, Operation<Void> original) {
        TranslationGuard.run(() -> original.call(new Object[]{menu, slot, stack}));
    }

    @WrapMethod(
        method = {"onRenamed"}
    )
    private void shama$guardName(String name, Operation<Void> original) {
        TranslationGuard.run(() -> original.call(new Object[]{name}));
    }
}
