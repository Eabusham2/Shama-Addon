package shama.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.AbstractHorseEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.SheepEntity;
import net.minecraft.entity.projectile.FishingBobberEntity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.Items;
import net.minecraft.util.math.Box;
import net.minecraft.screen.AbstractFurnaceScreenHandler;
import net.minecraft.screen.BrewingStandScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffectUtil;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.text.Text;
import net.minecraft.util.hit.HitResult.Type;
import net.minecraft.util.math.BlockPos;
import shama.addon.detect.HiddenPlayers.AntiVanishText;

/**
 * Autoer++ — merged automation with per-feature tickboxes. Consolidates the various
 * auto-* helpers into one module.
 *
 *   auto-tool  : swap to the fastest applicable tool for whatever you're breaking.
 *   legit-auto-tool : the old client's auto tool, switching hotbar slots like a player and knowing shard pickaxes.
 *   auto-mount : right-click the nearest rideable (horse/camel/etc.) to mount it.
 *
 * (More auto-farm features fold in here as additional tickboxes.)
 */
public class Autoer extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();

    private final Setting<Boolean> autoTool = sg.add(new BoolSetting.Builder().name("auto-tool").description("Swap to the best tool for the block you're mining.").defaultValue(true).build());
    private final Setting<Boolean> autoMount = sg.add(new BoolSetting.Builder().name("auto-mount").description("Mount the nearest rideable animal you look at.").defaultValue(false).build());
    private final Setting<Boolean> autoWeapon = sg.add(new BoolSetting.Builder().name("auto-weapon").description("Swap to your best sword/axe when attacking a mob.").defaultValue(false).build());
    private final Setting<Boolean> autoShear = sg.add(new BoolSetting.Builder().name("auto-shear").description("Shear nearby wooly sheep (needs shears in hand).").defaultValue(false).build());
    private final Setting<Boolean> autoBreed = sg.add(new BoolSetting.Builder().name("auto-breed").description("Feed nearby breedable animals with the food you're holding.").defaultValue(false).build());
    private final Setting<Boolean> autoFish = sg.add(new BoolSetting.Builder().name("auto-fish").description("Auto-reel and recast when a fish bites.").defaultValue(false).build());
    private final Setting<Boolean> mountBypass = sg.add(new BoolSetting.Builder().name("mount-bypass").description("Force-mount the animal you look at even if you have a vehicle already / server quirks.").defaultValue(false).build());
    private final Setting<Boolean> autoSmelter = sg.add(new BoolSetting.Builder().name("auto-smelter").description("With a furnace open: auto-collect finished output and top up coal fuel.").defaultValue(false).build());
    private final Setting<Boolean> autoBrewer = sg.add(new BoolSetting.Builder().name("auto-brewer").description("With a brewing stand open: auto-collect finished potions and top up blaze powder fuel.").defaultValue(false).build());
    private final Setting<Boolean> autoNametag = sg.add(new BoolSetting.Builder().name("auto-nametag").description("Name-tag nearby un-named animals (needs a name tag in hotbar).").defaultValue(false).build());
    private final Setting<Boolean> autoArmor = sg.add(new BoolSetting.Builder().name("auto-armor").description("Equip the best armor from your inventory into empty armor slots.").defaultValue(false).build());

    private int armorTick;

    private final SettingGroup sgLt = settings.createGroup("Legit auto tool");
    private final Setting<Boolean> legitTool = sgLt.add(new BoolSetting.Builder().name("legit-auto-tool").description("Use the old client's auto tool instead of auto-tool above: it only changes your hotbar slot like a player, with a short delay, knows DonutSMP shard pickaxes and drills, and goes back to your slot when you stop mining.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.legit.onEnable(); else this.legit.onDisable(); } }).build());
    private final Setting<Boolean> ltDrill = sgLt.add(new BoolSetting.Builder().name("drill-instabreak").description("Switch to a netherite pickaxe or shard pickaxe when it breaks the block instantly.").defaultValue(true).visible(legitTool::get).build());
    private final Setting<Boolean> ltDelayed = sgLt.add(new BoolSetting.Builder().name("switch-delay").description("Wait 2 ticks before each switch, like a player would.").defaultValue(true).visible(legitTool::get).build());

    private final LegitTool legit = new LegitTool();

    public Autoer() {
        super(shama.addon.ShamaAddon.PLAYER, "autoer++", "Auto-tool + auto-mount (and more) in one module.");
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || mc.interactionManager == null) return;

        if (autoArmor.get() && armorTick++ % 8 == 0) equipArmor();

        if (autoTool.get() && !legitTool.get() && mc.options.attackKey.isPressed()
            && mc.crosshairTarget instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockState state = mc.world.getBlockState(hit.getBlockPos());
            int best = mc.player.getInventory().getSelectedSlot();
            double bestSpeed = mc.player.getInventory().getStack(best).getMiningSpeedMultiplier(state);
            for (int i = 0; i < 9; i++) {
                ItemStack s = mc.player.getInventory().getStack(i);
                double sp = s.getMiningSpeedMultiplier(state);
                if (sp > bestSpeed) { bestSpeed = sp; best = i; }
            }
            if (best != mc.player.getInventory().getSelectedSlot()) InvUtils.swap(best, false);
        }

        if ((autoMount.get() || mountBypass.get()) && mc.crosshairTarget instanceof net.minecraft.util.hit.EntityHitResult eh
            && eh.getEntity() instanceof AbstractHorseEntity && (mountBypass.get() || !mc.player.hasVehicle())) {
            mc.interactionManager.interactEntity(mc.player, eh.getEntity(), Hand.MAIN_HAND);
        }

        if (autoWeapon.get() && mc.options.attackKey.isPressed()
            && mc.crosshairTarget instanceof net.minecraft.util.hit.EntityHitResult) {
            int best = -1, bestScore = -1;
            for (int i = 0; i < 9; i++) {
                var it = mc.player.getInventory().getStack(i).getItem();
                String id = net.minecraft.registry.Registries.ITEM.getId(it).getPath();
                int sc = id.endsWith("_sword") ? 2 : id.endsWith("_axe") ? 1 : 0;
                if (sc > bestScore) { bestScore = sc; best = i; }
            }
            if (best >= 0 && bestScore > 0 && best != mc.player.getInventory().getSelectedSlot()) InvUtils.swap(best, false);
        }

        Box near = mc.player.getBoundingBox().expand(4);
        if (autoNametag.get()) {
            int nt = InvUtils.findInHotbar(Items.NAME_TAG).slot();
            if (nt >= 0) for (Entity e : mc.world.getOtherEntities(mc.player, near))
                if (e instanceof AnimalEntity an && !an.hasCustomName()) {
                    int sel = mc.player.getInventory().getSelectedSlot();
                    InvUtils.swap(nt, false);
                    mc.interactionManager.interactEntity(mc.player, e, Hand.MAIN_HAND);
                    InvUtils.swap(sel, false);
                    break;
                }
        }
        if (autoShear.get() && (mc.player.getMainHandStack().isOf(Items.SHEARS) || mc.player.getOffHandStack().isOf(Items.SHEARS))) {
            for (Entity e : mc.world.getOtherEntities(mc.player, near))
                if (e instanceof SheepEntity sh && !sh.isSheared() && !sh.isBaby()) {
                    mc.interactionManager.interactEntity(mc.player, e, mc.player.getMainHandStack().isOf(Items.SHEARS) ? Hand.MAIN_HAND : Hand.OFF_HAND);
                    break;
                }
        }
        if (autoBreed.get() && !mc.player.getMainHandStack().isEmpty()) {
            for (Entity e : mc.world.getOtherEntities(mc.player, near))
                if (e instanceof AnimalEntity an && an.isBreedingItem(mc.player.getMainHandStack()) && an.getBreedingAge() == 0) {
                    mc.interactionManager.interactEntity(mc.player, e, Hand.MAIN_HAND);
                    break;
                }
        }
        if (autoSmelter.get() && mc.player.currentScreenHandler instanceof AbstractFurnaceScreenHandler fh && mc.interactionManager != null) {
            int sync = fh.syncId;
            // collect output (slot 2)
            if (!fh.getSlot(2).getStack().isEmpty())
                mc.interactionManager.clickSlot(sync, 2, 0, SlotActionType.QUICK_MOVE, mc.player);
            // top up fuel (slot 1) with coal from inventory
            if (fh.getSlot(1).getStack().isEmpty()) {
                for (int i = 3; i < fh.slots.size(); i++) {
                    if (fh.getSlot(i).getStack().isOf(Items.COAL) || fh.getSlot(i).getStack().isOf(Items.CHARCOAL)) {
                        mc.interactionManager.clickSlot(sync, i, 0, SlotActionType.QUICK_MOVE, mc.player);
                        break;
                    }
                }
            }
        }
        if (autoBrewer.get() && mc.player.currentScreenHandler instanceof BrewingStandScreenHandler bh && mc.interactionManager != null) {
            int sync = bh.syncId;
            // top up blaze powder fuel (slot 4)
            if (bh.getSlot(4).getStack().isEmpty()) {
                for (int i = 5; i < bh.slots.size(); i++)
                    if (bh.getSlot(i).getStack().isOf(Items.BLAZE_POWDER)) { mc.interactionManager.clickSlot(sync, i, 0, net.minecraft.screen.slot.SlotActionType.QUICK_MOVE, mc.player); break; }
            }
        }
        if (autoFish.get() && (mc.player.getMainHandStack().isOf(Items.FISHING_ROD) || mc.player.getOffHandStack().isOf(Items.FISHING_ROD))) {
            FishingBobberEntity bobber = mc.player.fishHook;
            if (bobber != null && bobber.isOnGround() == false && bobber.getVelocity().y < -0.05 && bobber.isTouchingWater()) {
                Hand h = mc.player.getMainHandStack().isOf(Items.FISHING_ROD) ? Hand.MAIN_HAND : Hand.OFF_HAND;
                mc.interactionManager.interactItem(mc.player, h); // reel in
                mc.interactionManager.interactItem(mc.player, h); // recast
            }
        }
    }

    private void equipArmor() {
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        String[] kinds = {"helmet", "chestplate", "leggings", "boots"};
        for (int si = 0; si < 4; si++) {
            if (!mc.player.getEquippedStack(slots[si]).isEmpty()) continue;   // slot already filled
            int bestSlot = -1, bestTier = -1;
            for (int i = 0; i < 36; i++) {
                ItemStack st = mc.player.getInventory().getStack(i);
                if (st.isEmpty()) continue;
                String pth = net.minecraft.registry.Registries.ITEM.getId(st.getItem()).getPath();
                boolean match = pth.endsWith(kinds[si]) || (si == 0 && pth.equals("turtle_helmet"));
                if (!match) continue;
                int tier = armorTier(pth);
                if (tier > bestTier) { bestTier = tier; bestSlot = i; }
            }
            if (bestSlot >= 0) {
                int screen = bestSlot < 9 ? bestSlot + 36 : bestSlot; // inv index -> player screen slot
                mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, screen, 0, SlotActionType.QUICK_MOVE, mc.player);
            }
        }
    }

    private int armorTier(String p) {
        if (p.contains("netherite")) return 5;
        if (p.contains("diamond")) return 4;
        if (p.contains("iron")) return 3;
        if (p.contains("chainmail")) return 2;
        if (p.contains("golden")) return 1;
        return 0; // leather / turtle
    }

    @Override
    public void onActivate() {
        if (legitTool.get()) legit.onEnable();
    }

    @Override
    public void onDeactivate() {
        if (legitTool.get()) legit.onDisable();
    }

    @EventHandler
    private void onLegitToolTick(TickEvent.Pre event) {
        if (legitTool.get()) legit.onTick();
    }

    /** Legit auto tool: the old client's auto tool. Only switches hotbar slots the way a player would, after a short delay, picks DonutSMP shard pickaxes and drills that instabreak, and switches back when you stop. */
    private final class LegitTool {
        private static final int SWITCH_DELAY_TICKS = 2;
        private static final String SHARD_NAME = "shard pickaxe";
        private static final String SHARD_LORE = "breaks 9 blocks at once";

        private BlockPos target;
        private int pending = -1;
        private int delay;
        private int origin = -1;
        private int ourSlot = -1;
        private int returnDelay;
        void onEnable() {
            this.reset();
        }
        void onDisable() {
            if (this.origin != -1 && MinecraftClient.getInstance().player != null) {
                this.select(this.origin);
            }

            this.reset();
        }

        private void reset() {
            this.target = null;
            this.pending = -1;
            this.delay = 0;
            this.origin = -1;
            this.ourSlot = -1;
            this.returnDelay = 0;
        }
        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.world != null) {
                int selected = player.getInventory().getSelectedSlot();
                if (this.origin != -1 && selected != this.ourSlot) {
                    this.origin = -1;
                }

                BlockPos aimed = mc.currentScreen == null && mc.options.attackKey.isPressed() ? aimedBlock(mc) : null;
                BlockState state = aimed == null ? null : mc.world.getBlockState(aimed);
                if (aimed != null && !state.isAir()) {
                    if (!aimed.equals(this.target)) {
                        this.target = aimed.toImmutable();
                        this.pending = -1;
                        this.delay = 0;
                    }

                    int shard = shardSlot(player.getInventory(), state, selected);
                    if (ltDrill.get()) {
                        int drillSlot = this.drillSlot(mc, state, aimed, shard);
                        if (drillSlot != -1) {
                            if (drillSlot != selected) {
                                this.select(drillSlot);
                            }

                            this.pending = -1;
                            return;
                        }
                    }

                    int best = this.bestSlot(mc, state, aimed, selected, shard);
                    if (best == selected) {
                        this.pending = -1;
                    } else {
                        if (this.pending != best) {
                            this.pending = best;
                            this.delay = this.switchDelay();
                        }

                        if (this.delay > 0) {
                            this.delay--;
                        } else {
                            this.select(best);
                            this.pending = -1;
                        }
                    }
                } else {
                    this.target = null;
                    this.pending = -1;
                    this.delay = 0;
                    this.giveBack();
                }
            } else {
                this.reset();
            }
        }

        private static BlockPos aimedBlock(MinecraftClient mc) {
            return mc.crosshairTarget instanceof BlockHitResult hit && hit.getType() == Type.BLOCK ? hit.getBlockPos() : null;
        }

        private int drillSlot(MinecraftClient mc, BlockState state, BlockPos pos, int shard) {
            if (shard != -1) {
                return breakingDelta(mc, shard, state, pos) >= 1.0F ? shard : -1;
            } else {
                PlayerInventory inventory = mc.player.getInventory();

                for (int slot = 0; slot < 9; slot++) {
                    ItemStack stack = inventory.getStack(slot);
                    if (stack.isOf(Items.NETHERITE_PICKAXE) && !stack.willBreakNextUse() && breakingDelta(mc, slot, state, pos) >= 1.0F) {
                        return slot;
                    }
                }

                return -1;
            }
        }

        private int bestSlot(MinecraftClient mc, BlockState state, BlockPos pos, int selected, int shard) {
            PlayerInventory inventory = mc.player.getInventory();
            ItemStack held = inventory.getStack(selected);
            boolean dropHeld = selected == this.ourSlot && this.origin != -1 && held.willBreakNextUse();
            int best = selected;
            float bestDelta = dropHeld ? -1.0F : breakingDelta(mc, selected, state, pos);

            for (int slot = 0; slot < 9; slot++) {
                ItemStack stack = inventory.getStack(slot);
                if (slot != selected && !stack.isEmpty() && !stack.willBreakNextUse()) {
                    float delta = breakingDelta(mc, slot, state, pos);
                    if (delta > bestDelta) {
                        bestDelta = delta;
                        best = slot;
                    }
                }
            }

            return shard != -1 && inventory.getStack(best).isIn(ItemTags.PICKAXES) ? shard : best;
        }

        private static int shardSlot(PlayerInventory inventory, BlockState state, int selected) {
            if (isShardFor(inventory.getStack(selected), state)) {
                return selected;
            } else {
                for (int slot = 0; slot < 9; slot++) {
                    if (slot != selected && isShardFor(inventory.getStack(slot), state)) {
                        return slot;
                    }
                }

                return -1;
            }
        }

        private static boolean isShardFor(ItemStack stack, BlockState state) {
            return !stack.willBreakNextUse() && stack.isSuitableFor(state) && isShardPickaxe(stack);
        }

        private static boolean isShardPickaxe(ItemStack stack) {
            if (!stack.isIn(ItemTags.PICKAXES)) {
                return false;
            } else if (AntiVanishText.normalize(stack.getName().getString()).contains("shard pickaxe")) {
                return true;
            } else {
                for (Text line : stack.getOrDefault(DataComponentTypes.LORE, LoreComponent.DEFAULT).comp_2400()) {
                    if (AntiVanishText.normalize(line.getString()).contains("breaks 9 blocks at once")) {
                        return true;
                    }
                }

                return false;
            }
        }

        private static float breakingDelta(MinecraftClient mc, int slot, BlockState state, BlockPos pos) {
            float hardness = state.getHardness(mc.world, pos);
            if (hardness == -1.0F) {
                return 0.0F;
            } else {
                ClientPlayerEntity player = mc.player;
                ItemStack stack = player.getInventory().getStack(slot);
                float speed = stack.getMiningSpeedMultiplier(state);
                if (speed > 1.0F) {
                    double[] own = new double[]{0.0};
                    stack.applyAttributeModifiers(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
                        if (attribute == EntityAttributes.MINING_EFFICIENCY) {
                            own[0] += modifier.value();
                        }
                    });
                    speed += (float)own[0];
                }

                boolean correct = !state.isToolRequired() || stack.isSuitableFor(state);
                return withMiningModifiers(player, speed) / hardness / (correct ? 30 : 100);
            }
        }

        private static float withMiningModifiers(ClientPlayerEntity player, float speed) {
            if (StatusEffectUtil.hasHaste(player)) {
                speed *= 1.0F + (StatusEffectUtil.getHasteAmplifier(player) + 1) * 0.2F;
            }

            StatusEffectInstance fatigue = player.getStatusEffect(StatusEffects.MINING_FATIGUE);
            if (fatigue != null) {
                speed *= switch (fatigue.getAmplifier()) {
                    case 0 -> 0.3F;
                    case 1 -> 0.09F;
                    case 2 -> 0.0027F;
                    default -> 8.1E-4F;
                };
            }

            speed *= (float)player.getAttributeValue(EntityAttributes.BLOCK_BREAK_SPEED);
            if (player.isSubmergedIn(FluidTags.WATER)) {
                speed *= (float)player.getAttributeValue(EntityAttributes.SUBMERGED_MINING_SPEED);
            }

            if (!player.isOnGround()) {
                speed /= 5.0F;
            }

            return speed;
        }

        private void select(int slot) {
            PlayerInventory inventory = MinecraftClient.getInstance().player.getInventory();
            if (this.origin == -1) {
                this.origin = inventory.getSelectedSlot();
            }

            inventory.setSelectedSlot(slot);
            this.ourSlot = slot;
            this.returnDelay = this.switchDelay();
        }

        private int switchDelay() {
            return ltDelayed.get() ? 2 : 0;
        }

        private void giveBack() {
            if (this.origin != -1) {
                if (this.returnDelay > 0) {
                    this.returnDelay--;
                } else {
                    this.select(this.origin);
                    this.origin = -1;
                }
            }
        }
    }

    @Override
    public String getInfoString() {
        return autoTool.get() ? "tool" : autoMount.get() ? "mount" : "off";
    }
}
