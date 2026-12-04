package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import shama.addon.modules.SwingSpeed;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Swing animation in swing-speed++: the styled swing's tempo, and whether this swing counts as combat. */
@Mixin({LivingEntity.class})
public abstract class SwingStyleTempoMixin {
    @ModifyExpressionValue(
        method = {"tickHandSwing", "swingHand"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/entity/LivingEntity;getHandSwingDuration()I"
        )}
    )
    private int shama$swingTempo(int ticks) {
        SwingSpeed.SwingStyle module = SwingSpeed.SwingStyle.active;
        return module != null && (Object)this == MinecraftClient.getInstance().player ? module.swingTicks(ticks) : ticks;
    }

    @Inject(
        method = {"swingHand"},
        at = {@At(
            value = "FIELD",
            target = "Lnet/minecraft/entity/LivingEntity;handSwinging:Z",
            opcode = 181
        )}
    )
    private void shama$latchSwing(Hand hand, boolean broadcast, CallbackInfo ci) {
        SwingSpeed.SwingStyle module = SwingSpeed.SwingStyle.active;
        if (module != null && (Object)this == MinecraftClient.getInstance().player) {
            module.latch();
        }
    }
}
