package shama.addon.mixin;

import shama.addon.pvp.Pvp.InputControl;
import shama.addon.pvp.Pvp.ServerRotation;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.input.Input;
import net.minecraft.client.input.KeyboardInput;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.math.Vec2f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({KeyboardInput.class})
public abstract class PvpKeyboardInputMixin {
    @Inject(
        method = {"tick"},
        at = {@At("TAIL")}
    )
    private void shama$shapeInput(CallbackInfo ci) {
        Input input = (Input)(Object)this;
        ClientPlayerEntity player = MinecraftClient.getInstance().player;
        if (player != null && player.input == input) {
            PlayerInput keys = input.playerInput;
            PlayerInput corrected = InputControl.shape(player, ServerRotation.correctInput(keys));
            if (corrected != keys) {
                input.playerInput = corrected;
                ((AccessorMovementClientInput)input)
                    .shama$setMoveVector(
                        new Vec2f(impulse(corrected.comp_3161(), corrected.comp_3162()), impulse(corrected.comp_3159(), corrected.comp_3160())).normalize()
                    );
            }
        }
    }

    private static float impulse(boolean positive, boolean negative) {
        return positive == negative ? 0.0F : (positive ? 1.0F : -1.0F);
    }
}
