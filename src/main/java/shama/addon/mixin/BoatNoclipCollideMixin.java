package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import shama.addon.modules.Noclip;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Boat noclip in noclip++: the boat you steer stops colliding with blocks and entities on your client. */
@Mixin({AbstractBoatEntity.class})
public abstract class BoatNoclipCollideMixin {
    @ModifyReturnValue(
        method = {"collidesWith"},
        at = {@At("RETURN")}
    )
    private boolean shama$boatNoclipCollide(boolean original) {
        if (original && Noclip.BoatNoclip.active != null) {
            AbstractBoatEntity boat = (AbstractBoatEntity)(Object)this;
            return !boat.getEntityWorld().isClient() || boat.getControllingPassenger() != MinecraftClient.getInstance().player;
        } else {
            return original;
        }
    }
}
