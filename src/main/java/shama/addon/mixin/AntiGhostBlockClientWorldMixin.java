package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.block.BlockState;
import net.minecraft.client.network.PendingUpdateManager;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shama.addon.modules.Miner;

/** The old client's anti ghost block, world side: lets the server's answer for a held-back break through, and clears acknowledged breaks. */
@Mixin({ClientWorld.class})
public abstract class AntiGhostBlockClientWorldMixin {
    @WrapOperation(
        method = {"handleBlockUpdate"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/network/PendingUpdateManager;hasPendingUpdate(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;)Z"
        )}
    )
    private boolean shama$serverAnswer(PendingUpdateManager handler, BlockPos pos, BlockState state, Operation<Boolean> original) {
        boolean predicted = (Boolean)original.call(new Object[]{handler, pos, state});
        return predicted && !Miner.AntiGhostBlock.serverAnswered((ClientWorld)(Object)this, pos);
    }

    @Inject(
        method = {"handlePlayerActionResponse"},
        at = {@At("TAIL")}
    )
    private void shama$acknowledged(int sequence, CallbackInfo ci) {
        Miner.AntiGhostBlock.acknowledged((ClientWorld)(Object)this, sequence);
    }
}
