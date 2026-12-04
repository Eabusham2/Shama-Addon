package shama.addon.mixin;

import net.minecraft.block.BlockState;
import net.minecraft.client.gui.hud.InGameOverlayRenderer;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import shama.addon.modules.Noclip;

/** Boat noclip in noclip++: no block overlay over your screen while the boat passes through blocks. */
@Mixin({InGameOverlayRenderer.class})
public abstract class BoatNoclipOverlayMixin {
    @Inject(
        method = {"getInWallBlockState"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private static void shama$noWallOverlayInNoclipBoat(PlayerEntity player, CallbackInfoReturnable<BlockState> cir) {
        if (Noclip.BoatNoclip.hidesWallOverlay(player)) {
            cir.setReturnValue(null);
        }
    }
}
