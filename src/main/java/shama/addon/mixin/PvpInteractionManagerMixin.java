package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.function.Supplier;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttackRangeComponent;
import net.minecraft.component.type.PiercingWeaponComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import shama.addon.modules.CombatExtras;
import shama.addon.pvp.Pvp.Rotation;
import shama.addon.pvp.Pvp.ServerRotation;

/** Interaction hooks for the combat features: server rotations applied to item use, attacks that would miss held back, and friend guard. */
@Mixin({ClientPlayerInteractionManager.class})
public abstract class PvpInteractionManagerMixin {
    @Shadow
    @Final
    private MinecraftClient client;

    @WrapMethod(
        method = {"interactItem"}
    )
    private ActionResult shama$useItemRotation(PlayerEntity player, Hand hand, Operation<ActionResult> original) {
        // A normal trident charge must use the actual player aim, not cached combat rotation.
        if (player.getStackInHand(hand).isOf(Items.TRIDENT)) {
            return original.call(player, hand);
        }
        return this.shama$asSent(player, () -> (ActionResult)original.call(new Object[]{player, hand}));
    }

    @WrapMethod(
        method = {"stopUsingItem"}
    )
    private void shama$releaseRotation(PlayerEntity player, Operation<Void> original) {
        // Vanilla computes Riptide velocity from the current yaw/pitch inside this call.
        if (player.getActiveItem().isOf(Items.TRIDENT)) {
            original.call(player);
            return;
        }
        this.shama$asSent(player, () -> (Void)original.call(new Object[]{player}));
    }

    private <T> T shama$asSent(PlayerEntity player, Supplier<T> call) {
        ClientPlayerEntity self = this.client.player;
        if (player == self && ServerRotation.engaged() && !ServerRotation.isSwapped()) {
            Rotation rotation = ServerRotation.commit(self);
            float yaw = self.getYaw();
            float pitch = self.getPitch();
            if (rotation.yaw() == yaw && rotation.pitch() == pitch) {
                return call.get();
            } else {
                self.setYaw(rotation.yaw());
                self.setPitch(rotation.pitch());

                Object var7;
                try {
                    var7 = call.get();
                } finally {
                    self.setYaw(yaw);
                    self.setPitch(pitch);
                }

                return (T)var7;
            }
        } else {
            return call.get();
        }
    }

    @Inject(
        method = {"attackEntity"},
        at = {@At("HEAD")},
        cancellable = true,
        order = 950
    )
    private void shama$attackRotationGate(PlayerEntity player, Entity target, CallbackInfo ci) {
        ClientPlayerEntity self = this.client.player;
        if (player == self) {
            Box box = target.getBoundingBox();
            double reach = self.getEntityInteractionRange();
            AttackRangeComponent range = self.getMainHandStack().get(DataComponentTypes.ATTACK_RANGE);
            if (range != null) {
                box = box.expand(range.comp_5262());
                reach = range.getEffectiveMaxRange(self);
            }

            if (ServerRotation.misses(self, box, reach)) {
                player.resetTicksSince();
                ci.cancel();
            }
        }
    }

    @Inject(
        method = {"interactEntity"},
        at = {@At("HEAD")},
        cancellable = true,
        order = 950
    )
    private void shama$interactRotationGate(PlayerEntity player, Entity target, Hand hand, CallbackInfoReturnable<ActionResult> cir) {
        ClientPlayerEntity self = this.client.player;
        if (player == self && ServerRotation.misses(self, target.getBoundingBox(), self.getEntityInteractionRange())) {
            cir.setReturnValue(ActionResult.PASS);
        }
    }

    @Inject(
        method = {"interactEntityAtLocation"},
        at = {@At("HEAD")},
        cancellable = true,
        order = 950
    )
    private void shama$interactAtRotationGate(PlayerEntity player, Entity target, EntityHitResult hit, Hand hand, CallbackInfoReturnable<ActionResult> cir) {
        ClientPlayerEntity self = this.client.player;
        if (player == self && ServerRotation.misses(self, target.getBoundingBox(), self.getEntityInteractionRange())) {
            cir.setReturnValue(ActionResult.PASS);
        }
    }

    @Inject(
        method = {"interactBlock"},
        at = {@At("HEAD")},
        cancellable = true,
        order = 950
    )
    private void shama$useItemOnRotationGate(ClientPlayerEntity player, Hand hand, BlockHitResult hit, CallbackInfoReturnable<ActionResult> cir) {
        if (player == this.client.player && ServerRotation.missesBlock(player, new Box(hit.getBlockPos()), player.getBlockInteractionRange())) {
            cir.setReturnValue(ActionResult.FAIL);
        }
    }

    @Inject(
        method = {"attackBlock"},
        at = {@At("HEAD")},
        cancellable = true,
        order = 950
    )
    private void shama$startDestroyRotationGate(BlockPos pos, Direction face, CallbackInfoReturnable<Boolean> cir) {
        ClientPlayerEntity self = this.client.player;
        if (self != null && ServerRotation.missesBlock(self, new Box(pos), self.getBlockInteractionRange())) {
            cir.setReturnValue(false);
        }
    }

    @Inject(
        method = {"attackEntity"},
        at = {@At("HEAD")},
        cancellable = true,
        order = 900
    )
    private void shama$friendGuard(PlayerEntity player, Entity target, CallbackInfo ci) {
        if (CombatExtras.friendGuardIntercepts(player, target)) {
            player.resetTicksSince();
            ci.cancel();
        }
    }

    @Inject(
        method = {"attackWithPiercingWeapon"},
        at = {@At("HEAD")},
        cancellable = true,
        order = 900
    )
    private void shama$friendGuardStab(PiercingWeaponComponent weapon, CallbackInfo ci) {
        if (CombatExtras.friendGuardInterceptsStab(MinecraftClient.getInstance().player)) {
            ci.cancel();
        }
    }
}
