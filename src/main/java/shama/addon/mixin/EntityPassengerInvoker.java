package shama.addon.mixin;

import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Ask any entity whether it has room for another rider, by its own rules: a boat seats two, a chest
 * boat one, a camel two, a happy ghast four, and so on. mirror++ uses it to tell whether it can get
 * in with the player it copies. The method is protected in 1.21.11, hence the invoker.
 */
@Mixin(Entity.class)
public interface EntityPassengerInvoker {
    @Invoker("canAddPassenger")
    boolean shama$canAddPassenger(Entity passenger);
}
