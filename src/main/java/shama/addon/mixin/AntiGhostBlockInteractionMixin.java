package shama.addon.mixin;

import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import shama.addon.modules.Miner;

/** The old client's anti ghost block, mining side: a broken block stays until the server confirms it, and mining waits on it. */
@Mixin({ClientPlayerInteractionManager.class})
public abstract class AntiGhostBlockInteractionMixin {
    @Shadow
    private int blockBreakingCooldown;

    @Shadow
    public abstract void cancelBlockBreaking();

    @Inject(
        method = {"breakBlock"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void shama$holdBreak(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (Miner.AntiGhostBlock.holdBreak(pos)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(
        method = {"attackBlock"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void shama$waitBeforeStart(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (Miner.AntiGhostBlock.waiting(pos)) {
            this.cancelBlockBreaking();
            cir.setReturnValue(false);
        }
    }

    @Inject(
        method = {"updateBlockBreakingProgress"},
        at = {@At("HEAD")},
        cancellable = true,
        order = 1100
    )
    private void shama$waitBeforeContinue(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (Miner.AntiGhostBlock.waiting(pos)) {
            if (this.blockBreakingCooldown > 0) {
                this.blockBreakingCooldown--;
            }

            this.cancelBlockBreaking();
            cir.setReturnValue(false);
        }
    }
}
