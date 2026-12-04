package shama.addon.mixin;

import net.minecraft.client.gui.screen.dialog.DialogScreen;
import net.minecraft.dialog.type.Dialog;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin({DialogScreen.class})
public interface AccessorOrderDialogScreen {
    @Accessor("dialog")
    Dialog shama$dialog();
}
