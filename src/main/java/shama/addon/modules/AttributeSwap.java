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
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.component.type.BlocksAttacksComponent;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.Items;
import net.minecraft.item.MaceItem;
import net.minecraft.registry.RegistryKey;
import shama.addon.pvp.Pvp.InputControl;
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
 *   shield breaker : the old client's shield breaker — swaps to an axe for hits into a raised shield (the bots use it too).
 *   mace           : the old client's mace module — swaps to the best mace for smash hits, with a smash assist.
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

    public enum SbMode {
        Passive("Passive"), Auto("Auto");

        private final String label;

        SbMode(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgSb = settings.createGroup("Shield breaker");
    private final Setting<Boolean> shieldBreaker = sgSb.add(new BoolSetting.Builder().name("shield-breaker").description("Swap to your best axe for any hit into a raised shield, so the hit disables it. The PvP bots also swing through shields while this is on, since the axe swap happens for them too.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.shield.onEnable(); else this.shield.onDisable(); } }).build());
    private final Setting<SbMode> sbMode = sgSb.add(new EnumSetting.Builder<SbMode>().name("sb-mode").description("Passive only swaps when you or a bot attack a shield; Auto also makes the hit itself when the player under your crosshair is about to block.").defaultValue(SbMode.Passive).visible(shieldBreaker::get).build());
    private final Setting<Boolean> sbSwitchBack = sgSb.add(new BoolSetting.Builder().name("sb-switch-back").description("Go back to the slot you were holding after the hit.").defaultValue(true).visible(shieldBreaker::get).build());

    public enum McPick {
        Damage("Damage"), Wind_Burst("Wind Burst");

        private final String label;

        McPick(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }
    public enum McSmashTiming {
        Direct("Direct"), Delayed("Delayed");

        private final String label;

        McSmashTiming(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgMc = settings.createGroup("Mace");
    private final Setting<Boolean> mace = sgMc.add(new BoolSetting.Builder().name("mace").description("Swap to your strongest mace when a hit would be a smash (falling), or to a Breach mace when it out-damages your weapon, with an optional smash assist that hits for you at the right moment.").defaultValue(false).onChanged(v -> { if (isActive() && !v) this.maceEngine.onDisable(); }).build());
    private final Setting<Boolean> mcAutoSwap = sgMc.add(new BoolSetting.Builder().name("mace-auto-swap").description("Swap to a mace for the hit when it would smash.").defaultValue(true).visible(mace::get).build());
    private final Setting<McPick> mcPick = sgMc.add(new EnumSetting.Builder<McPick>().name("mace-pick").description("Damage picks the mace that hits hardest; Wind Burst prefers one with Wind Burst so you bounce back up for another smash.").defaultValue(McPick.Damage).visible(() -> mace.get() && mcAutoSwap.get()).build());
    private final Setting<Boolean> mcBreachSwap = sgMc.add(new BoolSetting.Builder().name("mace-breach-swap").description("Also swap to a Breach mace on normal hits when it would do at least 15% more damage through armour.").defaultValue(false).visible(() -> mace.get() && mcAutoSwap.get()).build());
    private final Setting<Boolean> mcSwapBack = sgMc.add(new BoolSetting.Builder().name("mace-swap-back").description("Go back to the slot you were holding after the hit.").defaultValue(true).visible(() -> mace.get() && (mcAutoSwap.get() || this.mcSmashAssist.get())).build());
    private final Setting<Boolean> mcSmashAssist = sgMc.add(new BoolSetting.Builder().name("mace-smash-assist").description("Hit the player under your crosshair for you while you are falling fast enough to smash.").defaultValue(false).visible(mace::get).build());
    private final Setting<McSmashTiming> mcSmashTiming = sgMc.add(new EnumSetting.Builder<McSmashTiming>().name("mace-smash-timing").description("Direct hits as soon as the smash is ready; Delayed waits a tick when that still lands, for a fuller swing.").defaultValue(McSmashTiming.Delayed).visible(() -> mace.get() && mcSmashAssist.get()).build());
    private final Setting<Double> mcMinFall = sgMc.add(new DoubleSetting.Builder().name("mace-min-fall").description("How far you have to have fallen, in blocks, before smash assist hits.").defaultValue(3).range(1.5, 30).sliderRange(1.5, 30).decimalPlaces(1).visible(() -> mace.get() && mcSmashAssist.get()).build());
    private final Setting<Boolean> mcMobs = sgMc.add(new BoolSetting.Builder().name("mace-mobs").description("Let smash assist hit mobs too, not just players.").defaultValue(false).visible(() -> mace.get() && mcSmashAssist.get()).build());

    private boolean prevAttack;
    private final ShieldBreaker shield = new ShieldBreaker();
    private final Mace maceEngine = new Mace();
    private final SpearSwap spear = new SpearSwap();

    public AttributeSwap() { super(shama.addon.ShamaAddon.COMBAT, "attribute-swap++", "Swaps slots on attack to refresh weapon attributes/cooldown, and swaps to a Lunge spear to lunge or poke past sword reach. Also swaps to an axe for hits into shields and to a mace for smash hits."); }

    @Override
    public void onActivate() {
        spear.pending = false;
        spear.owner = mc.player;
        if (shieldBreaker.get()) shield.onEnable();
    }

    @Override
    public void onDeactivate() {
        spear.pending = false;
        spear.owner = null;
        spear.slots.drop(mc, spearSwitchBack.get());
        if (shieldBreaker.get()) shield.onDisable();
        if (mace.get()) maceEngine.onDisable();
        MeleeAttacks.shieldBreaker = false;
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

    /** Shield breaker and mace ticks, at high priority so their slot swaps settle before other combat code runs. */
    @EventHandler(priority = meteordevelopment.orbit.EventPriority.HIGH)
    private void onSwapEnginesTick(TickEvent.Pre event) {
        MeleeAttacks.shieldBreaker = shieldBreaker.get();
        if (shieldBreaker.get()) shield.onTick();
        if (mace.get()) maceEngine.onTick();
    }

    /** Shield breaker's Auto hit and the mace smash assist. */
    @EventHandler
    private void onSwapEnginesAct(TickEvent.Pre event) {
        if (shieldBreaker.get()) shield.onAutoTick();
        if (mace.get()) maceEngine.onSmashTick();
    }

    /**
     * Called from the attack hook just before the selected slot is synced for an attack, so a swap made here goes out
     * with the hit. Runs for your own clicks and for the PvP bots' attacks alike.
     */
    public static void beforeAttack(ClientPlayerEntity self, Entity target) {
        AttributeSwap m = meteordevelopment.meteorclient.systems.modules.Modules.get().get(AttributeSwap.class);
        if (m == null || !m.isActive()) return;
        if (m.shieldBreaker.get()) m.shield.beforeAttack(self, target);
        if (m.mace.get()) m.maceEngine.beforeAttack(self, target);
    }

    /** Whether the mace smash is ready, for the triggerbot (false when the mace section is off). */
    public static boolean maceSmashReady(ClientPlayerEntity player, net.minecraft.entity.LivingEntity target) {
        AttributeSwap m = meteordevelopment.meteorclient.systems.modules.Modules.get().get(AttributeSwap.class);
        return m != null && m.maceEngine.smashReady(player, target);
    }

    /** Tell the mace section a smash just landed, so it waits for the ground before another. */
    public static void maceNoteSmash() {
        AttributeSwap m = meteordevelopment.meteorclient.systems.modules.Modules.get().get(AttributeSwap.class);
        if (m != null) m.maceEngine.noteSmash();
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

    /** Shield breaker: the old client's shield breaker. Swaps to an axe for any hit into a raised shield; Auto also makes the hit. While it is on, the bots count an axe in the hotbar as a way through a shield. */
    private final class ShieldBreaker {
        private static final String MODE_PASSIVE = "Passive";
        private static final String MODE_AUTO = "Auto";
        private static final int REARM_TICKS = 10;
        private static final int MAX_LEAD_TICKS = 4;
        private static final int HOLD_TICKS = 2;


        private final SlotReturn slots = new SlotReturn(AttributeSwap.this);
        private int ticks;
        private int rearmTick;
        private int takenTick;


            void onEnable() {
            this.ticks = 0;
            this.rearmTick = 0;
        }

            void onDisable() {
            this.slots.drop(MinecraftClient.getInstance(), sbSwitchBack.get());
        }

        public void beforeAttack(ClientPlayerEntity player, Entity target) {
            if (target instanceof PlayerEntity other && !MeleeAttacks.disablesShields(player.getMainHandStack())) {
                if (fightingHand(player)) {
                    if (!MeleeAttacks.shieldBroken(other) && blocksSoon(player, other)) {
                        int slot = bestAxe(player);
                        if (slot >= 0 && this.slots.take(player, slot)) {
                            this.takenTick = this.ticks;
                            MeleeAttacks.noteShieldBroken(other);
                        }
                    }
                }
            }
        }

        private static boolean fightingHand(ClientPlayerEntity player) {
            ItemStack main = player.getMainHandStack();
            return main.isEmpty() || MeleeAttacks.isMeleeWeapon(main);
        }
        void onTick() {
            this.ticks++;
            if (this.ticks - this.takenTick >= 2) {
                this.slots.tick(MinecraftClient.getInstance(), sbSwitchBack.get());
            }
        }
        void onAutoTick() {
            if ((sbMode.get() == SbMode.Auto)) {
                this.tryHit(MinecraftClient.getInstance());
            }
        }

        private void tryHit(MinecraftClient mc) {
            if (this.ticks >= this.rearmTick && MeleeAttacks.canAct(mc)) {
                if (!CombatMacroLock.heldByOther(AttributeSwap.this) && !false) {
                    ClientPlayerEntity player = mc.player;
                    if (!MeleeAttacks.actedThisTick(player) && !ServerRotation.pending() && !MeleeAttacks.clickPending(mc)) {
                        EntityHitResult hit = MeleeAttacks.crosshairHit(mc);
                        if (hit != null && hit.getEntity() instanceof PlayerEntity target && MeleeAttacks.isEnemy(player, target)) {
                            if (!MeleeAttacks.shieldBroken(target) && blocksSoon(player, target)) {
                                if (MeleeAttacks.disablesShields(player.getMainHandStack()) || bestAxe(player) >= 0 && fightingHand(player)) {
                                    if (MeleeAttacks.attack(mc, hit)) {
                                        this.rearmTick = this.ticks + 10;
                                        MeleeAttacks.claimTick(mc);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        private static boolean blocksSoon(ClientPlayerEntity player, PlayerEntity target) {
            if (!target.isUsingItem()) {
                return false;
            } else {
                ItemStack shield = target.getActiveItem();
                BlocksAttacksComponent blocks = shield.get(DataComponentTypes.BLOCKS_ATTACKS);
                return blocks != null && target.getItemUseTime() + leadTicks(player) >= blocks.getBlockDelayTicks()
                    ? MeleeAttacks.shieldBlocks(target, player, shield)
                    : false;
            }
        }

        private static int leadTicks(ClientPlayerEntity player) {
            PlayerListEntry info = player.networkHandler.getPlayerListEntry(player.getUuid());
            return info == null ? 0 : MathHelper.clamp(Math.round(info.getLatency() / 50.0F), 0, 4);
        }

        static int bestAxe(ClientPlayerEntity player) {
            PlayerInventory inventory = player.getInventory();
            int best = -1;
            double bestDamage = Double.NEGATIVE_INFINITY;

            for (int slot = 0; slot < PlayerInventory.getHotbarSize(); slot++) {
                ItemStack stack = inventory.getStack(slot);
                if (MeleeAttacks.disablesShields(stack) && !stack.willBreakNextUse()) {
                    double damage = MeleeAttacks.attackDamage(stack);
                    if (damage > bestDamage) {
                        best = slot;
                        bestDamage = damage;
                    }
                }
            }

            return best;
        }
    }

    /** Mace: the old client's mace module. Swaps to the strongest mace for smash hits and can time the smash for you. */
    private final class Mace {
        private static final String PICK_DAMAGE = "Damage";
        private static final String PICK_WIND_BURST = "Wind Burst";
        private static final String SMASH_DIRECT = "Direct";
        private static final String SMASH_DELAYED = "Delayed";
        private static final double REACH_MARGIN = 0.35;
        private static final float BREACH_GAIN = 1.15F;








        private final SlotReturn slots = new SlotReturn(AttributeSwap.this);
        private boolean smashed;


            void onDisable() {
            this.smashed = false;
            this.slots.drop(MinecraftClient.getInstance(), mcSwapBack.get());
        }

        public void beforeAttack(ClientPlayerEntity player, Entity target) {
            if (mcAutoSwap.get() && target instanceof LivingEntity living) {
                if (!MeleeAttacks.shieldBlocks(living, player) || MeleeAttacks.shieldBroken(living)) {
                    boolean smash = MaceItem.shouldDealAdditionalDamage(player);
                    if (smash || mcBreachSwap.get()) {
                        int slot = this.bestMace(player, living, smash);
                        if (slot >= 0) {
                            if (smash
                                || !(expected(player, player.getInventory().getStack(slot), living) < expected(player, player.getMainHandStack(), living) * 1.15F)) {
                                this.slots.take(player, slot);
                            }
                        }
                    }
                }
            }
        }

        private int bestMace(ClientPlayerEntity player, LivingEntity target, boolean smash) {
            boolean windBurst = smash && (mcPick.get() == McPick.Wind_Burst);
            PlayerInventory inventory = player.getInventory();
            int best = -1;
            boolean bestBurst = false;
            float bestDamage = 0.0F;

            for (int slot = 0; slot < PlayerInventory.getHotbarSize(); slot++) {
                ItemStack stack = inventory.getStack(slot);
                if (stack.isOf(Items.MACE) && !stack.willBreakNextUse() && (smash || level(stack, Enchantments.BREACH) != 0)) {
                    boolean burst = windBurst && level(stack, Enchantments.WIND_BURST) > 0;
                    float damage = expected(player, stack, target);
                    if (best < 0 || (!bestBurst || burst) && (bestBurst != burst || !(damage <= bestDamage))) {
                        best = slot;
                        bestBurst = burst;
                        bestDamage = damage;
                    }
                }
            }

            return best;
        }

        private static float expected(ClientPlayerEntity player, ItemStack stack, LivingEntity target) {
            float charge = MeleeAttacks.charge(player);
            double fall = player.fallDistance;
            float damage = (float)(1.0 + MeleeAttacks.attackDamage(player.getMainHandStack())) * (0.2F + 0.8F * charge * charge);
            if (stack.isOf(Items.MACE) && MaceItem.shouldDealAdditionalDamage(player)) {
                damage += (float)(smashBonus(fall) + 0.5 * level(stack, Enchantments.DENSITY) * fall);
            }

            if (MeleeAttacks.wouldCrit(player, target)) {
                damage *= 1.5F;
            }

            int sharpness = level(stack, Enchantments.SHARPNESS);
            if (sharpness > 0) {
                damage += charge * (0.5F * sharpness + 0.5F);
            }

            return afterArmor(target, damage, level(stack, Enchantments.BREACH));
        }

        private static double smashBonus(double fall) {
            if (fall <= 3.0) {
                return 4.0 * fall;
            } else {
                return fall <= 8.0 ? 12.0 + 2.0 * (fall - 3.0) : 22.0 + fall - 8.0;
            }
        }

        private static float afterArmor(LivingEntity target, float damage, int breach) {
            float armor = target.getArmor();
            float toughness = (float)target.getAttributeValue(EntityAttributes.ARMOR_TOUGHNESS);
            float cut = MathHelper.clamp(armor - damage / (2.0F + toughness / 4.0F), armor * 0.2F, 20.0F) / 25.0F;
            return damage * (1.0F - MathHelper.clamp(cut - 0.15F * breach, 0.0F, 1.0F));
        }

        private static int level(ItemStack stack, RegistryKey<Enchantment> enchantment) {
            for (Entry<RegistryEntry<Enchantment>> entry : stack.getEnchantments().getEnchantmentEntries()) {
                if (((RegistryEntry)entry.getKey()).matchesKey(enchantment)) {
                    return entry.getIntValue();
                }
            }

            return 0;
        }
        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.player != null && mc.player.isOnGround()) {
                this.smashed = false;
            }

            this.slots.tick(mc, mcSwapBack.get());
        }
        void onSmashTick() {
            if (mcSmashAssist.get()) {
                this.trySmash(MinecraftClient.getInstance());
            }
        }

        private void trySmash(MinecraftClient mc) {
            if (MeleeAttacks.canAct(mc) && !CombatMacroLock.heldByOther(AttributeSwap.this) && !false) {
                ClientPlayerEntity player = mc.player;
                if (!MeleeAttacks.actedThisTick(player)
                    && !MeleeAttacks.clickPending(mc)
                    && !MeleeAttacks.rightClickComing(mc)
                    && !ServerRotation.pending()
                    && mc.attackCooldown <= 0
                    && MeleeAttacks.handsFree(mc, player)) {
                    if (!(player.getVelocity().y >= 0.0)) {
                        EntityHitResult hit = MeleeAttacks.crosshairHit(mc);
                        if (hit != null && hit.getEntity() instanceof LivingEntity target && MeleeAttacks.isEnemy(player, target)) {
                            if (target instanceof PlayerEntity || mcMobs.get()) {
                                if (this.smashReady(player, target)) {
                                    if (MeleeAttacks.shieldBlocks(target, player) && !MeleeAttacks.shieldBroken(target)) {
                                        int axe = ShieldBreaker.bestAxe(player);
                                        if (canHoldOneTick(player, target)
                                            && axe >= 0
                                            && (mcAutoSwap.get() || mcSwapBack.get())
                                            && this.slots.take(player, axe)) {
                                            if (MeleeAttacks.attack(mc, hit)) {
                                                MeleeAttacks.noteShieldBroken(target);
                                                MeleeAttacks.claimTick(mc);
                                            } else {
                                                this.slots.drop(mc, true);
                                            }
                                        }
                                    } else if (this.holdsSmash(player, target)) {
                                        InputControl.dropSprint();
                                        mc.attackCooldown = Math.max(mc.attackCooldown, 1);
                                    } else {
                                        if (MeleeAttacks.attack(mc, hit)) {
                                            this.smashed = true;
                                            MeleeAttacks.claimTick(mc);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        public void noteSmash() {
            this.smashed = true;
        }

        public boolean smashReady(ClientPlayerEntity player, LivingEntity target) {
            return (isActive() && mace.get())
                && !this.smashed
                && MaceItem.shouldDealAdditionalDamage(player)
                && player.fallDistance >= mcMinFall.get().floatValue()
                && (player.getMainHandStack().isOf(Items.MACE) || mcAutoSwap.get() && this.bestMace(player, target, true) >= 0);
        }

        public boolean holdsSmash(ClientPlayerEntity player, LivingEntity target) {
            boolean chargeSoon = MeleeAttacks.charge(player) <= 0.9F && player.getAttackCooldownProgress(1.5F) > 0.9F;
            return canHoldOneTick(player, target) && ((mcSmashTiming.get() == McSmashTiming.Delayed) || chargeSoon || target.hurtTime > 0 || player.isSprinting());
        }

        private static boolean canHoldOneTick(ClientPlayerEntity player, LivingEntity target) {
            Vec3d motion = player.getVelocity();
            if (!player.getEntityWorld().isSpaceEmpty(player, player.getBoundingBox().offset(motion))) {
                return false;
            } else {
                double reach = player.getEntityInteractionRange() - 0.35;
                if (reach <= 0.0) {
                    return false;
                } else {
                    Vec3d nextEye = player.getEyePos().add(motion);
                    Vec3d targetStep = target.getEntityPos().subtract(target.lastX, target.lastY, target.lastZ);
                    Box nextBox = target.getBoundingBox().offset(targetStep).expand(target.getTargetingMargin());
                    if (nextBox.contains(nextEye)) {
                        return true;
                    } else {
                        Optional<Vec3d> aim = nextBox.raycast(nextEye, nextEye.add(player.getRotationVec(1.0F).multiply(reach)));
                        return aim.isPresent() && MeleeAttacks.lineIsClear(player, nextEye, aim.get());
                    }
                }
            }
        }
    }
}
