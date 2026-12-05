package shama.addon.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import shama.addon.modules.AttributeSwap;
import shama.addon.pvp.Pvp.MeleeAttacks;

/**
 * The old client's weapon hook: just before the selected slot is synced for an attack, attribute-swap++ gets to swap
 * to an axe (shield breaker) or a mace, so the swap goes out with the hit. Works for your clicks and the bots' hits.
 */
@Mixin({ClientPlayerInteractionManager.class})
public abstract class WeaponSwapAttackMixin {
    @Inject(
        method = {"attackEntity"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/network/ClientPlayerInteractionManager;syncSelectedSlot()V"
        )}
    )
    private void shama$weaponBeforeAttack(PlayerEntity player, Entity target, CallbackInfo ci) {
        ClientPlayerEntity self = MinecraftClient.getInstance().player;
        if (player == self && !MeleeAttacks.actedThisTick(self)) {
            AttributeSwap.beforeAttack(self, target);
        }
    }
}
