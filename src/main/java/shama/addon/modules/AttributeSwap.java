package shama.addon.modules;

import it.unimi.dsi.fastutil.objects.Object2IntMap.Entry;
import java.util.Optional;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PiercingWeaponComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import shama.addon.pvp.Pvp.MeleeAttacks;
import shama.addon.pvp.Pvp.Rotation;
import shama.addon.pvp.Pvp.ServerRotation;
import shama.addon.pvp.PvpKit.CombatMacroLock;
import shama.addon.pvp.PvpKit.SlotReturn;

/**
 * AttributeSwap++ — weapon swapping on attack.
 *   swap-on-attack : briefly swaps your held hotbar slot away and back when you attack, which refreshes the
 *                    item's attack attributes / cooldown so consecutive hits land at full damage faster.
 *   spear swap     : a key that swaps to your Lunge spear and lunges, and reach poke, which stabs with a spear
 *                    when an enemy is past sword reach but inside spear reach.
 */
public class AttributeSwap extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Boolean> swapOnAttack = sg.add(new BoolSetting.Builder().name("swap-on-attack").description("Bounce through another hotbar slot each time you attack.").defaultValue(true).build());
    private final Setting<Integer> swapSlot = sg.add(new IntSetting.Builder().name("swap-slot").description("Hotbar slot to bounce through (1-9).").defaultValue(9).range(1, 9).visible(swapOnAttack::get).build());

    private final SettingGroup sgSpear = settings.createGroup("Spear swap");
    private final Setting<Boolean> spearSwap = sgSpear.add(new BoolSetting.Builder().name("spear-swap").description("Swap to your Lunge spear and lunge on a key, and optionally poke enemies past sword reach.").defaultValue(false).build());
    private final Setting<Keybind> lungeKey = sgSpear.add(new KeybindSetting.Builder().name("lunge-key").description("Key that swaps to your best Lunge spear and lunges.").defaultValue(Keybind.none()).visible(spearSwap::get).action(() -> { if (isActive() && spearSwap.get()) this.spear.onPress(); }).build());
    private final Setting<Boolean> reachPoke = sgSpear.add(new BoolSetting.Builder().name("reach-poke").description("When you click at an enemy past sword reach but within 4.4 blocks, stab them with a spear instead.").defaultValue(false).visible(spearSwap::get).build());
    private final Setting<Boolean> spearSwitchBack = sgSpear.add(new BoolSetting.Builder().name("switch-back").description("Go back to the slot you were holding after the stab.").defaultValue(true).visible(spearSwap::get).build());

    private boolean prevAttack;
    private final SpearSwap spear = new SpearSwap();

    public AttributeSwap() { super(shama.addon.ShamaAddon.COMBAT, "attribute-swap++", "Swaps slots on attack to refresh weapon attributes/cooldown, and swaps to a Lunge spear to lunge or poke past sword reach."); }

    @Override
    public void onActivate() {
        spear.pending = false;
        spear.owner = mc.player;
    }

    @Override
    public void onDeactivate() {
        spear.pending = false;
        spear.owner = null;
        spear.slots.drop(mc, spearSwitchBack.get());
    }

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.HIGH)
    private void onTick(TickEvent.Pre event) {
        if (spearSwap.get()) spear.onTick();
        else spear.slots.drop(mc, spearSwitchBack.get());

        if (mc.player == null || !swapOnAttack.get()) return;
        boolean attack = mc.options.attackKey.isPressed();
        if (attack && !prevAttack) {
            int sel = mc.player.getInventory().getSelectedSlot();
            int other = swapSlot.get() - 1;
            if (other != sel) { InvUtils.swap(other, false); InvUtils.swap(sel, false); }
        }
        prevAttack = attack;
    }

    /** Spear swap: lunge on a key, poke past sword reach. */
    private final class SpearSwap {
        private static final int BUFFER_TICKS = 10;
        private static final double POKE_RANGE = 4.4;
        private static final double POKE_MARGIN = 0.125;
        private final SlotReturn slots = new SlotReturn(AttributeSwap.this);
        private boolean pending;
        private int pendingTicks;
        private ClientPlayerEntity owner;

        void onPress() {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.currentScreen == null && mc.player != null && mc.world != null) {
                if (bestSpear(mc.player.getInventory(), true) < 0) {
                    mc.player.sendMessage(Text.literal("No Lunge spear in your hotbar"), true);
                } else {
                    this.pending = true;
                    this.pendingTicks = 0;
                }
            }
        }

        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            this.slots.tick(mc, spearSwitchBack.get());
            ClientPlayerEntity player = mc.player;
            if (player != this.owner) {
                this.owner = player;
                this.pending = false;
            }

            if (player != null && mc.world != null && mc.interactionManager != null) {
                if (this.pending) {
                    this.tryLunge(mc, player);
                }

                if (reachPoke.get() && MeleeAttacks.clickPending(mc)) {
                    this.tryPoke(mc, player);
                }
            }
        }

        private void tryLunge(MinecraftClient mc, ClientPlayerEntity player) {
            if (++this.pendingTicks > 10) {
                this.pending = false;
            } else if (this.canStab(mc, player) && !player.isTouchingWater() && !player.isGliding() && !player.hasVehicle()) {
                if (player.getHungerManager().canSprint() || player.getAbilities().allowFlying) {
                    PlayerInventory inventory = player.getInventory();
                    int slot = bestSpear(inventory, true);
                    if (slot < 0) {
                        this.pending = false;
                    } else {
                        ItemStack spear = inventory.getStack(slot);
                        if (canJab(mc, player, spear) && this.slots.take(player, slot)) {
                            this.pending = false;
                            stab(mc, player, spear.get(DataComponentTypes.PIERCING_WEAPON));
                        }
                    }
                }
            }
        }

        private void tryPoke(MinecraftClient mc, ClientPlayerEntity player) {
            if (this.canStab(mc, player) && !player.getMainHandStack().contains(DataComponentTypes.PIERCING_WEAPON)) {
                if (MeleeAttacks.crosshairHit(mc) == null) {
                    PlayerInventory inventory = player.getInventory();
                    int slot = bestSpear(inventory, false);
                    if (slot >= 0) {
                        ItemStack spear = inventory.getStack(slot);
                        if (canJab(mc, player, spear) && enemyPastReach(player) && this.slots.take(player, slot)) {
                            stab(mc, player, spear.get(DataComponentTypes.PIERCING_WEAPON));
                        }
                    }
                }
            }
        }

        private static void stab(MinecraftClient mc, ClientPlayerEntity player, PiercingWeaponComponent weapon) {
            mc.interactionManager.attackWithPiercingWeapon(weapon);
            if (MeleeAttacks.actedThisTick(player)) {
                player.swingHand(Hand.MAIN_HAND);
                MeleeAttacks.claimTick(mc);
            }
        }

        private boolean canStab(MinecraftClient mc, ClientPlayerEntity player) {
            return MeleeAttacks.canAct(mc) && MeleeAttacks.handsFree(mc, player) && !MeleeAttacks.actedThisTick(player)
                ? !CombatMacroLock.heldByOther(AttributeSwap.this)
                : false;
        }

        private static boolean canJab(MinecraftClient mc, ClientPlayerEntity player, ItemStack spear) {
            return mc.attackCooldown <= 0 && !mc.interactionManager.isFlyingLocked()
                ? spear.isItemEnabled(mc.world.getEnabledFeatures()) && !player.isBelowMinimumAttackCharge(spear, 0)
                : false;
        }

        private static boolean enemyPastReach(ClientPlayerEntity player) {
            Rotation sent = ServerRotation.sent();
            Vec3d look = sent != null ? Vec3d.fromPolar(sent.pitch(), sent.yaw()) : player.getRotationVec(1.0F);
            Vec3d eye = player.getEyePos();
            Vec3d end = eye.add(look.multiply(4.4));
            double reach = player.getEntityInteractionRange();
            Box area = player.getBoundingBox().stretch(look.multiply(4.4)).expand(1.0);

            for (Entity entity : player.getEntityWorld().getOtherEntities(player, area)) {
                if (MeleeAttacks.isEnemy(player, entity)) {
                    Optional<Vec3d> at = entity.getBoundingBox().expand(0.125).raycast(eye, end);
                    if (at.isPresent() && eye.distanceTo(at.get()) > reach && MeleeAttacks.lineIsClear(player, eye, at.get())) {
                        return true;
                    }
                }
            }

            return false;
        }

        private static int bestSpear(PlayerInventory inventory, boolean lunge) {
            int selected = inventory.getSelectedSlot();
            int best = -1;
            int bestLevel = 0;

            for (int slot = 0; slot < PlayerInventory.getHotbarSize(); slot++) {
                ItemStack stack = inventory.getStack(slot);
                if (stack.contains(DataComponentTypes.PIERCING_WEAPON) && !stack.willBreakNextUse()) {
                    int level = lungeLevel(stack);
                    boolean better = !lunge ? best < 0 || level < bestLevel : level > bestLevel || level > 0 && level == bestLevel && slot == selected;
                    if (better) {
                        best = slot;
                        bestLevel = level;
                    }
                }
            }

            return best;
        }

        private static int lungeLevel(ItemStack stack) {
            for (Entry<RegistryEntry<Enchantment>> entry : stack.getEnchantments().getEnchantmentEntries()) {
                if (((RegistryEntry)entry.getKey()).matchesKey(Enchantments.LUNGE)) {
                    return entry.getIntValue();
                }
            }

            return 0;
        }
    }
}
