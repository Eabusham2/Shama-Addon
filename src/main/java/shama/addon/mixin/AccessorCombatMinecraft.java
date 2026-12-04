package shama.addon.mixin;

import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin({MinecraftClient.class})
public interface AccessorCombatMinecraft {
    @Accessor("itemUseCooldown")
    int shama$rightClickDelay();

    @Accessor("itemUseCooldown")
    void shama$setRightClickDelay(int var1);
}
