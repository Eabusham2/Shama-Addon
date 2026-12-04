package shama.addon.mixin;

import shama.addon.modules.Bypass.TranslationGuard;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.block.entity.SignText;
import net.minecraft.client.gui.screen.ingame.AbstractSignEditScreen;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({AbstractSignEditScreen.class})
public abstract class TranslationGuardSignEditScreenMixin {
    @Shadow
    private SignText text;
    @Shadow
    @Final
    private String[] messages;

    @Inject(
        method = {"<init>(Lnet/minecraft/block/entity/SignBlockEntity;ZZLnet/minecraft/text/Text;)V"},
        at = {@At("TAIL")}
    )
    private void shama$guardMessages(SignBlockEntity sign, boolean front, boolean filtered, Text title, CallbackInfo ci) {
        for (int line = 0; line < this.messages.length; line++) {
            this.messages[line] = TranslationGuard.plain(this.text.getMessage(line, filtered));
        }
    }
}
