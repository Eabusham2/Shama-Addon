package shama.addon.mixin;

import shama.addon.modules.CombatExtras;
import shama.addon.pvp.Pvp.MeleeAttacks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.component.type.PiercingWeaponComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Notes every attack, stab, item use and interaction you make, so the PvP bots and macros never act twice in one
 * tick, and gives combat-extras++ W-tap the moment of a sprint hit.
 */
@Mixin({ClientPlayerInteractionManager.class})
public abstract class PvpActionNoteMixin {
    @Inject(
        method = {"attackEntity"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/network/ClientPlayerInteractionManager;syncSelectedSlot()V"
        )}
    )
    private void shama$beforeAttack(PlayerEntity player, Entity entity, CallbackInfo ci) {
        CombatExtras.wTapBeforeAttack(player, entity);
    }

    @Inject(
        method = {"attackEntity"},
        at = {@At("RETURN")}
    )
    private void shama$afterAttack(PlayerEntity player, Entity entity, CallbackInfo ci) {
        if (player == MinecraftClient.getInstance().player) {
            MeleeAttacks.noteAction(player);
        }

        CombatExtras.wTapAfterAttack();
    }

    @Inject(
        method = {"attackWithPiercingWeapon"},
        at = {@At("RETURN")}
    )
    private void shama$afterStab(PiercingWeaponComponent weapon, CallbackInfo ci) {
        MeleeAttacks.noteAction(MinecraftClient.getInstance().player);
        CombatExtras.wTapAfterStab();
    }

    @Inject(
        method = {"interactItem"},
        at = {@At("RETURN")}
    )
    private void shama$afterUseItem(PlayerEntity player, Hand hand, CallbackInfoReturnable<ActionResult> cir) {
        if (player == MinecraftClient.getInstance().player) {
            MeleeAttacks.noteAction(player);
        }
    }

    @Inject(
        method = {"interactBlock"},
        at = {@At("RETURN")}
    )
    private void shama$afterUseItemOn(ClientPlayerEntity player, Hand hand, BlockHitResult hit, CallbackInfoReturnable<ActionResult> cir) {
        if (player == MinecraftClient.getInstance().player) {
            MeleeAttacks.noteAction(player);
        }
    }

    @Inject(
        method = {"interactEntity"},
        at = {@At("RETURN")}
    )
    private void shama$afterInteract(PlayerEntity player, Entity entity, Hand hand, CallbackInfoReturnable<ActionResult> cir) {
        if (player == MinecraftClient.getInstance().player) {
            MeleeAttacks.noteAction(player);
        }
    }

    @Inject(
        method = {"interactEntityAtLocation"},
        at = {@At("RETURN")}
    )
    private void shama$afterInteractAt(PlayerEntity player, Entity entity, EntityHitResult hit, Hand hand, CallbackInfoReturnable<ActionResult> cir) {
        if (player == MinecraftClient.getInstance().player) {
            MeleeAttacks.noteAction(player);
        }
    }

    @Inject(
        method = {"stopUsingItem"},
        at = {@At("RETURN")}
    )
    private void shama$afterRelease(PlayerEntity player, CallbackInfo ci) {
        if (player == MinecraftClient.getInstance().player) {
            MeleeAttacks.noteAction(player);
        }
    }
}
