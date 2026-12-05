package shama.addon.mixin;

import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.PlayerActionResponseS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shama.addon.util.Builders.BlockAcks;

/** The old client's builder kit: notes each placement sequence the server acknowledges. */
@Mixin({ClientPlayNetworkHandler.class})
public abstract class BuildersAckMixin {
    @Inject(
        method = {"onPlayerActionResponse"},
        at = {@At("TAIL")}
    )
    private void shama$acked(PlayerActionResponseS2CPacket packet, CallbackInfo ci) {
        BlockAcks.acked(packet.comp_633());
    }
}
