package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import shama.addon.modules.Bypass.TranslationGuard;
import net.minecraft.text.KeybindTextContent;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin({KeybindTextContent.class})
public abstract class TranslationGuardKeybindMixin {
    @Shadow
    @Final
    private String key;

    @ModifyReturnValue(
        method = {"getTranslated"},
        at = {@At("RETURN")}
    )
    private Text shama$guardKeybind(Text original) {
        return TranslationGuard.active() ? TranslationGuard.keybind(this.key) : original;
    }
}
