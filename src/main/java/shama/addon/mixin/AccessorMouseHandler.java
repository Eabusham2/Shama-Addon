package shama.addon.mixin;

import net.minecraft.client.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin({Mouse.class})
public interface AccessorMouseHandler {
    @Accessor("cursorDeltaX")
    void shama$setAccumulatedDX(double var1);

    @Accessor("cursorDeltaY")
    void shama$setAccumulatedDY(double var1);
}
