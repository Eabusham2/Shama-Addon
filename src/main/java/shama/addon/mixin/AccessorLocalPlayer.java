package shama.addon.mixin;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.PlayerInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin({ClientPlayerEntity.class})
public interface AccessorLocalPlayer {
    @Accessor("ticksSinceLastPositionPacketSent")
    void shama$setPositionReminder(int var1);

    @Accessor("lastSprinting")
    boolean shama$wasSprinting();

    @Accessor("lastPlayerInput")
    PlayerInput shama$lastSentInput();
}
