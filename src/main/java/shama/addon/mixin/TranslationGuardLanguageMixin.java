package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import shama.addon.modules.Bypass.TranslationGuard;
import net.minecraft.util.Language;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin({Language.class})
public abstract class TranslationGuardLanguageMixin {
    @ModifyReturnValue(
        method = {"getInstance"},
        at = {@At("RETURN")}
    )
    private static Language shama$guardLanguage(Language original) {
        return TranslationGuard.active() ? TranslationGuard.language(original) : original;
    }
}
