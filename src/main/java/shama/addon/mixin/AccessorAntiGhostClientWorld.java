package shama.addon.mixin;

import net.minecraft.client.network.PendingUpdateManager;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Reads the world's block prediction sequence, for miner++ anti ghost block. */
@Mixin({ClientWorld.class})
public interface AccessorAntiGhostClientWorld {
    @Accessor("pendingUpdateManager")
    PendingUpdateManager shama$blockStatePredictionHandler();
}
