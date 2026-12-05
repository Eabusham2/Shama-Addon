package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.io.InputStream;
import java.util.List;
import java.util.function.BiConsumer;
import shama.addon.modules.Bypass.TranslationGuard;
import net.minecraft.client.resource.language.TranslationStorage;
import net.minecraft.resource.Resource;
import net.minecraft.resource.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({TranslationStorage.class})
public abstract class TranslationGuardClientLanguageMixin {
    @Inject(
        method = {"load"},
        at = {@At("HEAD")},
        require = 0
    )
    private static void shama$beginLoad(
        ResourceManager resourceManager, List<String> languages, boolean rightToLeft, CallbackInfoReturnable<TranslationStorage> cir
    ) {
        TranslationGuard.beginLoad();
    }

    @WrapOperation(
        method = {"load"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/resource/Resource;getInputStream()Ljava/io/InputStream;"
        )},
        require = 0
    )
    private static InputStream shama$noteResource(Resource resource, Operation<InputStream> original) {
        TranslationGuard.noteResource(resource);
        return original.call(resource);
    }

    @WrapOperation(
        method = {"load"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/util/Language;load(Ljava/io/InputStream;Ljava/util/function/BiConsumer;)V"
        )},
        require = 0
    )
    private static void shama$tapLoad(InputStream stream, BiConsumer<String, String> output, Operation<Void> original) {
        // The resource comes from the getInputStream wrap above, not a sugar local: another mod's hook on this
        // call would make MixinExtras bridge the wrap, and the bridge drops sugar locals (the held-item VerifyError).
        original.call(new Object[]{stream, TranslationGuard.tap(output)});
    }

    @Inject(
        method = {"load"},
        at = {@At("RETURN")},
        require = 0
    )
    private static void shama$endLoad(
        ResourceManager resourceManager, List<String> languages, boolean rightToLeft, CallbackInfoReturnable<TranslationStorage> cir
    ) {
        TranslationGuard.endLoad();
    }
}
