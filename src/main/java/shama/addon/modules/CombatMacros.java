package shama.addon.modules;

import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.meteorclient.events.world.TickEvent;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import meteordevelopment.meteorclient.events.entity.player.AttackEntityEvent;
import meteordevelopment.meteorclient.events.meteor.KeyEvent;
import meteordevelopment.meteorclient.events.meteor.MouseClickEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.misc.input.KeyAction;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDeltaUpdateS2CPacket;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.ActionResult.Success;
import net.minecraft.util.ActionResult.SwingSource;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult.Type;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import shama.addon.pvp.Crystal.AnchorGuard;
import shama.addon.pvp.Crystal.CrystalDamage;
import shama.addon.pvp.Crystal.Crystals;
import shama.addon.pvp.Crystal.LootGuard;
import shama.addon.pvp.Crystal.LootLatch;
import shama.addon.pvp.Pvp.InputControl;
import shama.addon.pvp.Pvp.MeleeAttacks;
import shama.addon.pvp.Pvp.Rotation;
import shama.addon.pvp.Pvp.RotationUtils;
import shama.addon.pvp.Pvp.ServerRotation;
import shama.addon.pvp.PvpKit.CombatMacroLock;
import shama.addon.pvp.PvpKit.SlotReturn;
import shama.addon.util.Bridge;

/**
 * Combat Macros++ — merged AnchorMacro + WindPearlMacro, fired on a keybind (one action
 * per activation). Anchor: place -> charge -> break a respawn anchor at your crosshair.
 * WindPearl: throw an ender pearl then a wind charge to launch after it.
 *
 * The old client's anchor macro, crystal macro and key throw are here too. With any of them on, the module
 * stays on and runs them from right-click and their own keys instead of firing the one-shot macro.
 */
public class CombatMacros extends Module {
    public enum Which { Anchor, WindPearl }
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Which> which = sg.add(new EnumSetting.Builder<Which>().name("macro").description("The command/text the macro runs.").defaultValue(Which.Anchor).build());

    public enum AmMode {
        Single("Single"), Double("Double");

        private final String label;

        AmMode(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }
    public enum AmWithoutGuard {
        Detonate("Detonate"), Cancel("Cancel");

        private final String label;

        AmWithoutGuard(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgAm = settings.createGroup("Anchor macro");
    private final Setting<Boolean> anchorMacro = sgAm.add(new BoolSetting.Builder().name("anchor-macro").description("Hold right-click with a respawn anchor to place, charge and blow it up, with an optional glowstone guard block. While this is on, combat-macros++ stays on and runs it instead of the one-shot macro above.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.anchor.onEnable(); else this.anchor.onDisable(); } }).build());
    private final Setting<AmMode> amMode = sgAm.add(new EnumSetting.Builder<AmMode>().name("anchor-mode").description("Single charges and blows one anchor; Double places a second anchor for a bigger blast.").defaultValue(AmMode.Single).visible(anchorMacro::get).build());
    private final Setting<Integer> amDelay = sgAm.add(new IntSetting.Builder().name("anchor-delay").description("Ticks to wait between steps.").defaultValue(0).range(0, 5).sliderRange(0, 5).visible(anchorMacro::get).build());
    private final Setting<Boolean> amBlastGuard = sgAm.add(new BoolSetting.Builder().name("safe-anchor").description("Put a glowstone between you and the anchor before it goes off, to block the blast.").defaultValue(true).visible(anchorMacro::get).build());
    private final Setting<AmWithoutGuard> amWithoutGuard = sgAm.add(new EnumSetting.Builder<AmWithoutGuard>().name("if-unguarded").description("What to do when the glowstone guard cannot be placed: blow it anyway, or cancel.").defaultValue(AmWithoutGuard.Detonate).visible(() -> anchorMacro.get() && amBlastGuard.get()).build());
    private final Setting<Boolean> amSwitchBack = sgAm.add(new BoolSetting.Builder().name("anchor-switch-back").description("Go back to the slot you were holding afterwards.").defaultValue(false).visible(anchorMacro::get).build());
    private final Setting<Boolean> amProtectLoot = sgAm.add(new BoolSetting.Builder().name("protect-loot").description("Do not blow anchors while a killed player's loot is lying nearby.").defaultValue(true).visible(anchorMacro::get).build());


    private final SettingGroup sgCm = settings.createGroup("Crystal macro");
    private final Setting<Boolean> crystalMacro = sgCm.add(new BoolSetting.Builder().name("crystal-macro").description("Hold right-click with crystals to break and place them at your crosshair, placing obsidian first when needed. While this is on, combat-macros++ stays on and runs it instead of the one-shot macro above.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.crystal.onEnable(); else this.crystal.onDisable(); } }).build());
    private final Setting<Integer> cmBreakDelay = sgCm.add(new IntSetting.Builder().name("break-delay").description("Ticks between breaking crystals.").defaultValue(0).range(0, 10).sliderRange(0, 10).visible(crystalMacro::get).build());
    private final Setting<Integer> cmPlaceDelay = sgCm.add(new IntSetting.Builder().name("place-delay").description("Ticks between placing crystals.").defaultValue(0).range(0, 10).sliderRange(0, 10).visible(crystalMacro::get).build());
    private final Setting<Boolean> cmAutoObsidian = sgCm.add(new BoolSetting.Builder().name("auto-obsidian").description("Place obsidian first when you aim at a spot a crystal cannot go.").defaultValue(true).visible(crystalMacro::get).build());
    private final Setting<Integer> cmObsidianDelay = sgCm.add(new IntSetting.Builder().name("obsidian-delay").description("Ticks to wait after placing obsidian.").defaultValue(2).range(0, 10).sliderRange(0, 10).visible(() -> crystalMacro.get() && cmAutoObsidian.get()).build());
    private final Setting<Boolean> cmSwitchBack = sgCm.add(new BoolSetting.Builder().name("crystal-switch-back").description("Go back to the slot you were holding when you let go.").defaultValue(true).visible(crystalMacro::get).build());
    private final Setting<Double> cmMaxSelfDamage = sgCm.add(new DoubleSetting.Builder().name("max-self-damage").description("Never place a crystal that would hurt you more than this.").defaultValue(8).range(0, 20).sliderRange(0, 20).decimalPlaces(1).visible(crystalMacro::get).build());
    private final Setting<Boolean> cmHumanize = sgCm.add(new BoolSetting.Builder().name("human-pace").description("Keep the click pace near a fast human's.").defaultValue(true).visible(crystalMacro::get).build());


    private final SettingGroup sgKt = settings.createGroup("Key throw");
    private final Setting<Boolean> keyThrow = sgKt.add(new BoolSetting.Builder().name("key-throw").description("Throw an ender pearl or a wind charge with a key and swap back to your item. While this is on, combat-macros++ stays on and runs it instead of the one-shot macro above.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.keys.onEnable(); else this.keys.onDisable(); } }).build());
    private final Setting<Keybind> ktPearlKey = sgKt.add(new KeybindSetting.Builder().name("pearl-key").description("Key that throws an ender pearl.").defaultValue(Keybind.none()).visible(keyThrow::get).build());
    private final Setting<Keybind> ktWindChargeKey = sgKt.add(new KeybindSetting.Builder().name("wind-charge-key").description("Key that throws a wind charge.").defaultValue(Keybind.none()).visible(keyThrow::get).build());
    private int step;
    private final AnchorMacro anchor = new AnchorMacro();
    private final CrystalMacro crystal = new CrystalMacro();
    private final KeyThrow keys = new KeyThrow();
    private final Bridge.Inbox applied = new Bridge.Inbox();

    public CombatMacros() { super(shama.addon.ShamaAddon.COMBAT, "combat-macros++", "Anchor / wind-pearl combo macros on a keybind, plus right-click anchor and crystal macros and a key to throw pearls or wind charges."); }

    @Override public void onActivate() {
        step = 0;
        applied.clear();
        if (anchorMacro.get()) anchor.onEnable();
        if (crystalMacro.get()) crystal.onEnable();
        if (keyThrow.get()) keys.onEnable();
    }

    @Override public void onDeactivate() {
        anchor.onDisable();
        crystal.onDisable();
        keys.onDisable();
        applied.clear();
    }

    /** With any of the old client's macros on, the module stays on and runs them instead of the one-shot macro. */
    private boolean holdMacros() {
        return anchorMacro.get() || crystalMacro.get() || keyThrow.get();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (holdMacros()) return;
        if (mc.player == null || mc.interactionManager == null) return;
        if (which.get() == Which.WindPearl) {
            // throw pearl, then wind charge
            if (use(Items.ENDER_PEARL)) { /* next tick wind charge */ }
            use(Items.WIND_CHARGE);
            toggle();
            return;
        }
        // Anchor macro at crosshair
        if (!(mc.crosshairTarget instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) { toggle(); return; }
        switch (step) {
            case 0 -> { if (swap(Items.RESPAWN_ANCHOR)) { mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit); step = 1; } else toggle(); }
            case 1 -> { if (swap(Items.GLOWSTONE)) { mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit); step = 2; } }
            default -> { mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit); toggle(); }
        }
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    private boolean swap(net.minecraft.item.Item item) {
        int s = InvUtils.findInHotbar(item).slot();
        if (s < 0) return false;
        InvUtils.swap(s, false);
        return true;
    }
    private boolean use(net.minecraft.item.Item item) {
        if (!swap(item)) return false;
        mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
        return true;
    }

    @EventHandler
    private void onMacroTick(TickEvent.Pre event) {
        applied.drain(packet -> {
            if (anchorMacro.get()) anchor.onPacketApplied(packet);
        });
        if (anchorMacro.get()) anchor.onTick();
        if (crystalMacro.get()) crystal.onTick();
        if (keyThrow.get()) keys.onTick();
    }

    @EventHandler
    private void onMacroPacket(PacketEvent.Receive event) {
        if (anchorMacro.get()) applied.offer(event.packet);
    }

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.LOWEST)
    private void onMacroAttack(AttackEntityEvent event) {
        if (crystalMacro.get()) crystal.onAttack(event.entity);
    }

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.HIGH)
    private void onMacroKey(KeyEvent event) {
        if (keyThrow.get()) keys.onKey(event);
    }

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.HIGH)
    private void onMacroMouse(MouseClickEvent event) {
        if (keyThrow.get()) keys.onMouse(event);
    }

    /** Anchor macro: the old client's anchor macro. Places, charges and detonates respawn anchors on right-click, guarding the blast with glowstone and keeping off loot. */
    private final class AnchorMacro {
        private static final String SINGLE = "Single";
        private static final String DOUBLE = "Double";
        private static final String DETONATE = "Detonate";
        private static final String CANCEL = "Cancel";
        private static final int MAX_STEPS_PER_TICK = 4;
        private static final int GUARD_TRIES = 2;
        private static final int SETTLE_TICKS = 5;
        private static final float BLAST_PROOF = 600.0F;

        private AnchorMacro.Step step = AnchorMacro.Step.IDLE;
        private int tick;
        private int readyAt;
        private int deadline;
        private int previousSlot = -1;
        private int ownSlot = -1;
        private boolean refilled;
        private BlockPos anchorPos;
        private Vec3d sightline;
        private BlockHitResult replaceHit;
        private ClientWorld activeLevel;
        private AnchorGuard.Spot guard;
        private Block guardBlock;
        private BlockState guardReported;
        private int guardTries;

        void onEnable() {
            this.stop();
        }

        void onDisable() {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (this.step != AnchorMacro.Step.IDLE && mc.player != null && !(mc.currentScreen instanceof HandledScreen)) {
                PlayerInventory inventory = mc.player.getInventory();
                if (this.switchBackDue(inventory)) {
                    inventory.setSelectedSlot(this.previousSlot);
                }
            }

            this.stop();
        }
        void onTick() {
            this.tick++;
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.world != null && mc.interactionManager != null && !player.isDead()) {
                LootLatch.update(mc, player);
                LootGuard.update(mc.world, player);
                PlayerInventory inventory = player.getInventory();
                if (mc.currentScreen != null) {
                    if (this.step != AnchorMacro.Step.IDLE && this.step != AnchorMacro.Step.SWITCH_BACK) {
                        this.wrapUp(inventory);
                    }
                } else if (!MeleeAttacks.isEating()) {
                    if (this.step != AnchorMacro.Step.IDLE && (this.hotbarMovedByPlayer(inventory) || mc.world != this.activeLevel)) {
                        this.stop();
                    }

                    if ((LootLatch.latched() || LootLatch.killedNow())
                        && this.step != AnchorMacro.Step.IDLE
                        && this.step != AnchorMacro.Step.SWITCH_BACK) {
                        this.wrapUp(inventory);
                    }

                    if (LootLatch.latched() && this.step == AnchorMacro.Step.IDLE) {
                        if (!player.isUsingItem() && anchorInPlay(mc, player)) {
                            suppressUse(mc);
                        }
                    } else if (this.step != AnchorMacro.Step.IDLE || this.tryStart(mc, player)) {
                        swallowClicks(mc);
                        if (this.step == AnchorMacro.Step.SWITCH_BACK) {
                            if (!MeleeAttacks.actedThisTick(player)) {
                                if (this.switchBackDue(inventory)) {
                                    inventory.setSelectedSlot(this.previousSlot);
                                }

                                this.stop();
                            }
                        } else {
                            for (int i = 0;
                                i < 4
                                    && this.tick >= this.readyAt
                                    && this.step != AnchorMacro.Step.IDLE
                                    && this.step != AnchorMacro.Step.SWITCH_BACK;
                                i++
                            ) {
                                if (this.tick >= this.deadline) {
                                    this.expire(inventory);
                                } else {
                                    if (MeleeAttacks.actedThisTick(player) || !MeleeAttacks.handsFree(mc, player)) {
                                        break;
                                    }

                                    this.runStep(mc, player);
                                }
                            }
                        }
                    }
                } else {
                    this.stop();
                }
            } else {
                this.stop();
            }
        }
        void onPacketApplied(net.minecraft.network.packet.Packet<?> incoming) {
            if (this.step == AnchorMacro.Step.AWAIT_GUARD && this.guard != null) {
                BlockPos spot = this.guard.pos();
                if (incoming instanceof BlockUpdateS2CPacket update) {
                    if (update.getPos().equals(spot)) {
                        this.guardReported = update.getState();
                    }
                } else if (incoming instanceof ChunkDeltaUpdateS2CPacket section) {
                    section.visitUpdates((pos, state) -> {
                        if (pos.equals(spot)) {
                            this.guardReported = state;
                        }
                    });
                }
            }
        }

        private boolean tryStart(MinecraftClient mc, ClientPlayerEntity player) {
            if (MeleeAttacks.rightClickComing(mc) && !CombatMacroLock.heldByOther(CombatMacros.this)) {
                if (!player.isSpectator()
                    && canClick(player)
                    && !MeleeAttacks.actedThisTick(player)
                    && MeleeAttacks.handsFree(mc, player)
                    && !player.getOffHandStack().isOf(Items.GLOWSTONE)) {
                    if (player.raycast(player.getBlockInteractionRange(), 1.0F, false) instanceof BlockHitResult hit && hit.getType() == Type.BLOCK) {
                        ClientWorld level = mc.world;
                        BlockState clicked = level.getBlockState(hit.getBlockPos());
                        boolean onAnchor = clicked.isOf(Blocks.RESPAWN_ANCHOR);
                        BlockPos target;
                        if (onAnchor) {
                            target = hit.getBlockPos().toImmutable();
                        } else {
                            if (!player.getMainHandStack().isOf(Items.RESPAWN_ANCHOR) || ServerRotation.pending()) {
                                return false;
                            }

                            target = Crystals.placedObsidian(level, player, hit, clicked);
                        }

                        if (target == null || level.getRegistryKey() == World.NETHER) {
                            return false;
                        } else if (amProtectLoot.get() && LootGuard.near(Vec3d.ofCenter(target))) {
                            return false;
                        } else {
                            PlayerInventory inventory = player.getInventory();
                            boolean charged = chargeOf(clicked) > 0;
                            if (!charged && findHotbar(inventory, Items.GLOWSTONE) == -1) {
                                return false;
                            } else if (AnchorGuard.detonatorSlot(inventory) == -1) {
                                return false;
                            } else if (amBlastGuard.get() && (amWithoutGuard.get() == AmWithoutGuard.Cancel) && guardSlot(inventory, this.glowstoneNeeded(charged)) == -1) {
                                return false;
                            } else if (!CombatMacroLock.tryAcquire(CombatMacros.this)) {
                                return false;
                            } else {
                                this.previousSlot = inventory.getSelectedSlot();
                                this.activeLevel = level;
                                this.anchorPos = target;
                                this.sightline = hit.getPos();
                                AnchorMacro.Step first = amBlastGuard.get()
                                    ? AnchorMacro.Step.GUARD
                                    : AnchorMacro.Step.CHARGE;
                                if (onAnchor) {
                                    this.scheduleNow(first);
                                } else {
                                    AnchorGuard.click(mc, player, hit);
                                    this.schedule(first);
                                }

                                return true;
                            }
                        }
                    } else {
                        return false;
                    }
                } else {
                    return false;
                }
            } else {
                return false;
            }
        }

        private static void swallowClicks(MinecraftClient mc) {
            MeleeAttacks.takeAttackClicks(mc);
            suppressUse(mc);
        }

        private static boolean anchorInPlay(MinecraftClient mc, ClientPlayerEntity player) {
            ItemStack main = player.getMainHandStack();
            return !main.isOf(Items.RESPAWN_ANCHOR) && !main.isOf(Items.GLOWSTONE)
                ? mc.crosshairTarget instanceof BlockHitResult hit
                    && hit.getType() == Type.BLOCK
                    && mc.world.getBlockState(hit.getBlockPos()).isOf(Blocks.RESPAWN_ANCHOR)
                : true;
        }

        private static void suppressUse(MinecraftClient mc) {
            KeyBinding use = mc.options.useKey;
            use.setPressed(false);

            while (use.wasPressed()) {
            }
        }

        private void runStep(MinecraftClient mc, ClientPlayerEntity player) {
            switch (this.step) {
                case GUARD:
                    this.placeGuard(mc, player);
                    break;
                case AWAIT_GUARD:
                    this.awaitGuard(mc, player);
                    break;
                case CHARGE:
                    this.charge(mc, player);
                    break;
                case DETONATE:
                    this.detonate(mc, player);
                    break;
                case REPLACE:
                    this.replace(mc, player);
            }
        }

        private void expire(PlayerInventory inventory) {
            if (this.step != AnchorMacro.Step.GUARD && this.step != AnchorMacro.Step.AWAIT_GUARD) {
                this.wrapUp(inventory);
            } else {
                this.skipGuard(inventory);
            }
        }

        private void placeGuard(MinecraftClient mc, ClientPlayerEntity player) {
            PlayerInventory inventory = player.getInventory();
            BlockState anchor = mc.world.getBlockState(this.anchorPos);
            if (!anchor.isOf(Blocks.RESPAWN_ANCHOR)) {
                this.wrapUp(inventory);
            } else {
                AnchorGuard.Spot spot = AnchorGuard.find(mc.world, player, this.anchorPos, this.sightline);
                if (spot != null && spot.standing()) {
                    this.guarded();
                } else {
                    int slot = guardSlot(inventory, this.glowstoneNeeded(chargeOf(anchor) > 0));
                    Rotation sent = ServerRotation.sent();
                    BlockHitResult hit = spot != null && sent != null ? AnchorGuard.hitAlong(mc.world, player, sent, spot) : null;
                    if (spot != null && slot != -1 && (hit != null || ServerRotation.canRotate(player))) {
                        if (hit == null) {
                            ServerRotation.request(RotationUtils.fromTo(player.getEyePos(), spot.aim()));
                            MeleeAttacks.claimTick(mc);
                            this.readyAt = this.tick + 1;
                        } else {
                            this.guard = spot;
                            this.guardBlock = Block.getBlockFromItem(inventory.getStack(slot).getItem());
                            this.guardReported = null;
                            this.select(inventory, slot);
                            AnchorGuard.click(mc, player, hit);
                            ServerRotation.request(RotationUtils.fromTo(player.getEyePos(), Vec3d.ofCenter(this.anchorPos)));
                            this.guardTries++;
                            if ((amWithoutGuard.get() == AmWithoutGuard.Cancel)) {
                                this.schedule(AnchorMacro.Step.AWAIT_GUARD);
                                this.deadline = this.readyAt + Crystals.confirmWindow(mc, player);
                            } else {
                                this.schedule(AnchorMacro.Step.CHARGE);
                            }
                        }
                    } else {
                        this.skipGuard(inventory);
                    }
                }
            }
        }

        private void awaitGuard(MinecraftClient mc, ClientPlayerEntity player) {
            boolean shown = mc.world.getBlockState(this.guard.pos()).isOf(this.guardBlock);
            if (shown && this.guardReported != null && this.guardReported.isOf(this.guardBlock)) {
                this.guarded();
            } else if (shown) {
                this.readyAt = this.tick + 1;
            } else if (this.guardTries < 2) {
                this.scheduleNow(AnchorMacro.Step.GUARD);
            } else {
                this.skipGuard(player.getInventory());
            }
        }

        private void guarded() {
            this.guard = null;
            this.scheduleNow(AnchorMacro.Step.CHARGE);
        }

        private void skipGuard(PlayerInventory inventory) {
            this.guard = null;
            if ((amWithoutGuard.get() == AmWithoutGuard.Cancel)) {
                this.wrapUp(inventory);
            } else {
                this.scheduleNow(AnchorMacro.Step.CHARGE);
            }
        }

        private void charge(MinecraftClient mc, ClientPlayerEntity player) {
            PlayerInventory inventory = player.getInventory();
            BlockState state = mc.world.getBlockState(this.anchorPos);
            if (!state.isOf(Blocks.RESPAWN_ANCHOR)) {
                this.wrapUp(inventory);
            } else if (chargeOf(state) > 0 && !this.refilled) {
                this.scheduleNow(AnchorMacro.Step.DETONATE);
            } else {
                int glowstone = findHotbar(inventory, Items.GLOWSTONE);
                if (glowstone != -1 && canClick(player)) {
                    BlockHitResult hit = AnchorGuard.anchorHit(mc.world, player, this.anchorPos);
                    if (hit == null) {
                        this.readyAt = this.tick + 1;
                    } else {
                        this.select(inventory, glowstone);
                        AnchorGuard.click(mc, player, hit);
                        this.schedule(AnchorMacro.Step.DETONATE);
                    }
                } else {
                    this.wrapUp(inventory);
                }
            }
        }

        private void detonate(MinecraftClient mc, ClientPlayerEntity player) {
            PlayerInventory inventory = player.getInventory();
            if (chargeOf(mc.world.getBlockState(this.anchorPos)) != 0 && canClick(player) && !player.getOffHandStack().isOf(Items.GLOWSTONE)) {
                BlockHitResult hit = AnchorGuard.anchorHit(mc.world, player, this.anchorPos);
                if (hit == null) {
                    this.readyAt = this.tick + 1;
                } else {
                    int refillSlot = (amMode.get() == AmMode.Double)
                            && !this.refilled
                            && hit.getSide() == Direction.UP
                            && this.anchorPos.getY() >= player.getBlockY()
                            && findHotbar(inventory, Items.GLOWSTONE) != -1
                        ? findHotbar(inventory, Items.RESPAWN_ANCHOR)
                        : -1;
                    int slot = refillSlot != -1 ? refillSlot : AnchorGuard.detonatorSlot(inventory);
                    if (slot == -1) {
                        this.wrapUp(inventory);
                    } else if (this.lethal(player, inventory.getStack(slot))) {
                        this.wrapUp(inventory);
                    } else {
                        this.select(inventory, slot);
                        AnchorGuard.click(mc, player, hit);
                        if (slot == refillSlot) {
                            this.refilled = true;
                            this.replaceHit = hit;
                            this.schedule(AnchorMacro.Step.REPLACE);
                        } else {
                            this.wrapUp(inventory);
                        }
                    }
                }
            } else {
                this.wrapUp(inventory);
            }
        }

        private void replace(MinecraftClient mc, ClientPlayerEntity player) {
            PlayerInventory inventory = player.getInventory();
            Rotation sent = ServerRotation.sent();
            Vec3d eye = player.getEyePos();
            boolean stillAimed = sent != null
                && new Box(this.anchorPos).raycast(eye, eye.add(Vec3d.fromPolar(sent.pitch(), sent.yaw()).multiply(player.getBlockInteractionRange()))).isPresent();
            if (this.replaceHit != null && stillAimed && player.getMainHandStack().isOf(Items.RESPAWN_ANCHOR) && canClick(player)) {
                AnchorGuard.click(mc, player, this.replaceHit);
                this.replaceHit = null;
                this.schedule(AnchorMacro.Step.CHARGE);
            } else {
                this.wrapUp(inventory);
            }
        }

        private boolean lethal(ClientPlayerEntity player, ItemStack held) {
            if (!held.isOf(Items.TOTEM_OF_UNDYING) && !player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)) {
                float damage = CrystalDamage.estimate(Vec3d.ofCenter(this.anchorPos), player, 5.0F, this.anchorPos);
                return CrystalDamage.endangers(player, damage);
            } else {
                return false;
            }
        }

        private void wrapUp(PlayerInventory inventory) {
            if (this.switchBackDue(inventory)) {
                this.step = AnchorMacro.Step.SWITCH_BACK;
            } else {
                this.stop();
            }
        }

        private boolean switchBackDue(PlayerInventory inventory) {
            return amSwitchBack.get()
                && PlayerInventory.isValidHotbarIndex(this.previousSlot)
                && this.ownSlot != -1
                && this.ownSlot != this.previousSlot
                && inventory.getSelectedSlot() == this.ownSlot;
        }

        private boolean hotbarMovedByPlayer(PlayerInventory inventory) {
            return inventory.getSelectedSlot() != (this.ownSlot != -1 ? this.ownSlot : this.previousSlot);
        }

        private void stop() {
            this.step = AnchorMacro.Step.IDLE;
            this.anchorPos = null;
            this.sightline = null;
            this.replaceHit = null;
            this.activeLevel = null;
            this.previousSlot = -1;
            this.ownSlot = -1;
            this.refilled = false;
            this.guard = null;
            this.guardBlock = null;
            this.guardReported = null;
            this.guardTries = 0;
            CombatMacroLock.release(CombatMacros.this);
        }

        private void schedule(AnchorMacro.Step next) {
            this.step = next;
            this.readyAt = this.tick + 1 + amDelay.get().intValue();
            this.deadline = this.readyAt + 5;
        }

        private void scheduleNow(AnchorMacro.Step next) {
            this.step = next;
            this.readyAt = this.tick;
            this.deadline = this.tick + 5;
        }

        private void select(PlayerInventory inventory, int slot) {
            if (inventory.getSelectedSlot() != slot) {
                inventory.setSelectedSlot(slot);
                this.ownSlot = slot;
            }
        }

        private static boolean canClick(ClientPlayerEntity player) {
            return !player.shouldCancelInteraction();
        }

        private static int chargeOf(BlockState state) {
            return state.isOf(Blocks.RESPAWN_ANCHOR) ? state.get(RespawnAnchorBlock.CHARGES) : 0;
        }

        private int glowstoneNeeded(boolean charged) {
            int needed = charged ? 0 : 1;
            return (amMode.get() == AmMode.Double) ? needed + 1 : needed;
        }

        private static int guardSlot(PlayerInventory inventory, int glowstoneNeeded) {
            int weaker = -1;

            for (int i = 0; i < 9; i++) {
                ItemStack stack = inventory.getStack(i);
                if (!stack.isOf(Items.GLOWSTONE) && AnchorGuard.isGuardBlock(stack)) {
                    if (Block.getBlockFromItem(stack.getItem()).getBlastResistance() >= 600.0F) {
                        return i;
                    }

                    if (weaker == -1) {
                        weaker = i;
                    }
                }
            }

            if (weaker != -1) {
                return weaker;
            } else {
                int glowstone = findHotbar(inventory, Items.GLOWSTONE);
                return glowstone != -1 && countHotbar(inventory, Items.GLOWSTONE) > glowstoneNeeded ? glowstone : -1;
            }
        }

        private static int findHotbar(PlayerInventory inventory, Item item) {
            for (int i = 0; i < 9; i++) {
                if (inventory.getStack(i).isOf(item)) {
                    return i;
                }
            }

            return -1;
        }

        private static int countHotbar(PlayerInventory inventory, Item item) {
            int count = 0;

            for (int i = 0; i < 9; i++) {
                ItemStack stack = inventory.getStack(i);
                if (stack.isOf(item)) {
                    count += stack.getCount();
                }
            }

            return count;
        }
        private static enum Step {
            IDLE,
            GUARD,
            AWAIT_GUARD,
            CHARGE,
            DETONATE,
            REPLACE,
            SWITCH_BACK;
        }
    }

    /** Crystal macro: the old client's crystal macro. Breaks and places crystals while you hold right-click, with auto obsidian, a self-damage cap and a human pace. */
    private final class CrystalMacro {
        private static final int COUNTER_CAP = 1000;
        private static final int WEAPON_SETTLE_TICKS = 2;
        private static final int MAX_BREAK_ATTEMPTS = 3;
        private static final int GHOST_REST_TICKS = 100;

        private boolean engaged;
        private int savedSlot = -1;
        private int ownSlot = -1;
        private int ticksSinceAction = 1000;
        private int actionGap;
        private final Int2IntOpenHashMap breakAttempts = new Int2IntOpenHashMap();
        private final Int2IntOpenHashMap restUntil = new Int2IntOpenHashMap();
        private ItemStack lastMain;
        private int mainAge = 1000;
        private int pendingBreakId = -1;
        private int pendingBreakAge = 1000;
        private BlockPos pendingCrystalBase;
        private int pendingCrystalAge = 1000;
        private BlockPos pendingObsidian;
        private int pendingObsidianAge = 1000;

        void onEnable() {
            this.resetState();
        }

        void onDisable() {
            MinecraftClient mc = MinecraftClient.getInstance();
            this.endHold(mc);
            ClientPlayerEntity player = mc.player;
            if (player != null && !hotbarTakenByOther()) {
                this.restoreSlot(player);
            }

            this.resetState();
        }
        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            this.ageCounters();
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.world != null && mc.interactionManager != null && !player.isDead()) {
                ItemStack main = player.getMainHandStack();
                if (main != this.lastMain) {
                    this.lastMain = main;
                    this.mainAge = 0;
                }

                this.forgetGone(mc.world);
                LootLatch.update(mc, player);
                if (LootLatch.latched()) {
                    this.endHold(mc);
                    if (!player.isUsingItem() && !MeleeAttacks.isEating() && (this.ownsSelection(player) || activationAllows(player))) {
                        suppressVanillaUse(mc);
                    }
                } else if (!this.holdActive(mc, player)) {
                    this.endHold(mc);
                    if (mc.currentScreen == null && !hotbarTakenByOther() && !MeleeAttacks.actedThisTick(player)) {
                        this.restoreSlot(player);
                    }
                } else if (!false && !CombatMacroLock.heldByOther(CombatMacros.this)) {
                    if (this.engaged) {
                        if (!this.keepEngaged(player)) {
                            this.endHold(mc);
                            return;
                        }
                    } else if (player.isUsingItem() || !this.ownsSelection(player) && !activationAllows(player)) {
                        return;
                    }

                    CrystalMacro.Plan plan = this.plan(mc, player);
                    if (this.engaged || plan != null || this.ownsSelection(player)) {
                        this.engaged = true;
                        CombatMacroLock.tryAcquire(CombatMacros.this);
                        suppressVanillaUse(mc);
                        if (plan != null
                            && MeleeAttacks.handsFree(mc, player)
                            && !MeleeAttacks.actedThisTick(player)
                            && !ServerRotation.pending()
                            && !ServerRotation.desynced()) {
                            switch (plan.step()) {
                                case BREAK:
                                    this.breakCrystal(mc, player, plan);
                                    break;
                                case CRYSTAL:
                                    if (this.useOnCrosshair(mc, player, cmPlaceDelay, plan)) {
                                        this.pendingCrystalBase = plan.target();
                                        this.pendingCrystalAge = 0;
                                    }
                                    break;
                                case OBSIDIAN:
                                    if (this.useOnCrosshair(mc, player, cmObsidianDelay, plan)) {
                                        this.pendingObsidian = plan.target();
                                        this.pendingObsidianAge = 0;
                                    }
                            }
                        }
                    }
                } else {
                    CombatMacroLock.release(CombatMacros.this);
                    if (this.engaged) {
                        suppressVanillaUse(mc);
                    }
                }
            } else {
                this.endHold(mc);
                this.forgetSlots();
            }
        }
        void onAttack(net.minecraft.entity.Entity attacked) {
            if (attacked instanceof EndCrystalEntity crystal && crystal.getEntityWorld().isClient()) {
                this.markBreak(crystal);
            }
        }

        private boolean holdActive(MinecraftClient mc, ClientPlayerEntity player) {
            return MeleeAttacks.canAct(mc) && mc.isWindowFocused() && !player.isSpectator() && Crystals.isPhysicallyDown(mc, mc.options.useKey);
        }

        private static boolean hotbarTakenByOther() {
            return MeleeAttacks.isEating() || false;
        }

        private boolean keepEngaged(ClientPlayerEntity player) {
            if (this.ownsSelection(player)) {
                return true;
            } else {
                this.forgetSlots();
                return activationAllows(player);
            }
        }

        private boolean ownsSelection(ClientPlayerEntity player) {
            return this.ownSlot != -1 && player.getInventory().getSelectedSlot() == this.ownSlot;
        }

        private static boolean activationAllows(ClientPlayerEntity player) {
            ItemStack main = player.getMainHandStack();
            ItemStack offhand = player.getOffHandStack();
            return !main.isOf(Items.END_CRYSTAL) && (!offhand.isOf(Items.END_CRYSTAL) || !Crystals.isCombatItem(main))
                ? (main.isIn(ItemTags.SWORDS) || main.isIn(ItemTags.AXES) || main.isOf(Items.MACE))
                    && (offhand.isEmpty() || offhand.isOf(Items.TOTEM_OF_UNDYING))
                    && Crystals.hotbarSlotOf(player.getInventory(), Items.END_CRYSTAL) != -1
                : true;
        }

        private void endHold(MinecraftClient mc) {
            CombatMacroLock.release(CombatMacros.this);
            if (this.engaged) {
                this.engaged = false;
                mc.options.useKey.setPressed(mc.currentScreen == null && Crystals.isPhysicallyDown(mc, mc.options.useKey));
            }
        }

        private void restoreSlot(ClientPlayerEntity player) {
            if (this.ownSlot != -1) {
                PlayerInventory inventory = player.getInventory();
                if (cmSwitchBack.get()
                    && PlayerInventory.isValidHotbarIndex(this.savedSlot)
                    && this.savedSlot != this.ownSlot
                    && inventory.getSelectedSlot() == this.ownSlot) {
                    inventory.setSelectedSlot(this.savedSlot);
                }

                this.forgetSlots();
            }
        }

        private void forgetSlots() {
            this.savedSlot = -1;
            this.ownSlot = -1;
        }

        private void resetState() {
            this.engaged = false;
            this.forgetSlots();
            this.ticksSinceAction = 1000;
            this.actionGap = 0;
            this.breakAttempts.clear();
            this.restUntil.clear();
            this.lastMain = null;
            this.mainAge = 1000;
            this.pendingBreakId = -1;
            this.pendingBreakAge = 1000;
            this.pendingCrystalBase = null;
            this.pendingCrystalAge = 1000;
            this.pendingObsidian = null;
            this.pendingObsidianAge = 1000;
            CombatMacroLock.release(CombatMacros.this);
        }

        private static void suppressVanillaUse(MinecraftClient mc) {
            KeyBinding use = mc.options.useKey;
            use.setPressed(false);

            while (use.wasPressed()) {
            }
        }

        private CrystalMacro.Plan plan(MinecraftClient mc, ClientPlayerEntity player) {
            HitResult hit = player.method_76762(1.0F, player);
            int window = Crystals.confirmWindow(mc, player);
            if (this.pendingCrystalBase != null && Crystals.hasCrystal(mc.world, this.pendingCrystalBase, null)) {
                this.pendingCrystalBase = null;
            }

            if (hit instanceof EntityHitResult entityHit) {
                if (!(entityHit.getEntity() instanceof EndCrystalEntity crystal && crystal.isAlive())) {
                    return null;
                } else if (crystal.getId() == this.pendingBreakId && this.pendingBreakAge < window) {
                    return null;
                } else if (this.restUntil.get(crystal.getId()) > player.age) {
                    return null;
                } else {
                    float selfDamage = CrystalDamage.estimate(crystal.getEntityPos(), player);
                    if (!(selfDamage > cmMaxSelfDamage.get().floatValue()) && !CrystalDamage.endangers(player, selfDamage)) {
                        int weapon = Crystals.weaponRoute(player);
                        return weapon == -1 ? null : CrystalMacro.Plan.forBreak(crystal, weapon);
                    } else {
                        return null;
                    }
                }
            } else if (hit instanceof BlockHitResult blockHit && blockHit.getType() == Type.BLOCK) {
                ClientWorld level = mc.world;
                BlockPos pos = blockHit.getBlockPos();
                if (!level.getWorldBorder().contains(pos)) {
                    return null;
                } else {
                    BlockState state = level.getBlockState(pos);
                    if (Crystals.isBase(state)) {
                        if (pos.equals(this.pendingCrystalBase) && this.pendingCrystalAge < window) {
                            return null;
                        } else if (!Crystals.canHost(level, pos, null)) {
                            return null;
                        } else {
                            int route = Crystals.route(player, Items.END_CRYSTAL, state, this.savedSlot);
                            return route == -1 ? null : CrystalMacro.Plan.forPlace(CrystalMacro.Step.CRYSTAL, blockHit, pos, route);
                        }
                    } else if (!cmAutoObsidian.get()) {
                        return null;
                    } else if (Crystals.route(player, Items.END_CRYSTAL, Blocks.OBSIDIAN.getDefaultState(), this.savedSlot) == -1) {
                        return null;
                    } else {
                        int route = Crystals.route(player, Items.OBSIDIAN, state, this.savedSlot);
                        if (route == -1) {
                            return null;
                        } else {
                            BlockPos target = Crystals.obsidianTarget(level, player, blockHit, state);
                            return target != null && (!target.equals(this.pendingObsidian) || this.pendingObsidianAge >= window)
                                ? CrystalMacro.Plan.forPlace(CrystalMacro.Step.OBSIDIAN, blockHit, target, route)
                                : null;
                        }
                    }
                }
            } else {
                return null;
            }
        }

        private void breakCrystal(MinecraftClient mc, ClientPlayerEntity player, CrystalMacro.Plan plan) {
            if (this.due(cmBreakDelay)) {
                if (plan.route() != -2) {
                    this.select(player, plan.route());
                }

                if (this.mainAge >= 2 || Crystals.enchantsAddDamage(player.getMainHandStack()) || Crystals.dealsDamage(player, ItemStack.EMPTY)) {
                    if (Crystals.strike(mc, player, plan.crystal())) {
                        MeleeAttacks.claimTick(mc);
                        this.markBreak(plan.crystal());
                        int id = plan.crystal().getId();
                        if (this.breakAttempts.addTo(id, 1) + 1 >= 3) {
                            this.breakAttempts.remove(id);
                            this.restUntil.put(id, player.age + 100);
                        }

                        this.acted();
                    }
                }
            }
        }

        private boolean useOnCrosshair(MinecraftClient mc, ClientPlayerEntity player, Setting<Integer> delay, CrystalMacro.Plan plan) {
            if (!this.due(delay)) {
                return false;
            } else {
                if (plan.route() != -2) {
                    this.select(player, plan.route());
                }

                if (!Crystals.rightClick(mc, player, plan.blockHit())) {
                    return false;
                } else {
                    MeleeAttacks.claimTick(mc);
                    this.acted();
                    return true;
                }
            }
        }

        private boolean due(Setting<Integer> delay) {
            return this.ticksSinceAction > Math.max(delay.get(), this.actionGap - 1);
        }

        private void acted() {
            this.ticksSinceAction = 0;
            this.actionGap = cmHumanize.get() ? Crystals.humanGap() : 0;
        }

        private void forgetGone(ClientWorld level) {
            this.breakAttempts.keySet().removeIf(id -> level.getEntityById(id) == null);
            this.restUntil.keySet().removeIf(id -> level.getEntityById(id) == null);
        }

        private void select(ClientPlayerEntity player, int slot) {
            PlayerInventory inventory = player.getInventory();
            if (this.savedSlot == -1) {
                this.savedSlot = inventory.getSelectedSlot();
            }

            inventory.setSelectedSlot(slot);
            this.ownSlot = slot;
            this.lastMain = player.getMainHandStack();
            this.mainAge = 0;
        }

        private void markBreak(EndCrystalEntity crystal) {
            this.pendingBreakId = crystal.getId();
            this.pendingBreakAge = 0;
        }

        private void ageCounters() {
            this.ticksSinceAction = Math.min(this.ticksSinceAction + 1, 1000);
            this.mainAge = Math.min(this.mainAge + 1, 1000);
            this.pendingBreakAge = Math.min(this.pendingBreakAge + 1, 1000);
            this.pendingCrystalAge = Math.min(this.pendingCrystalAge + 1, 1000);
            this.pendingObsidianAge = Math.min(this.pendingObsidianAge + 1, 1000);
        }
        private record Plan(CrystalMacro.Step step, EndCrystalEntity crystal, BlockHitResult blockHit, BlockPos target, int route) {
            static CrystalMacro.Plan forBreak(EndCrystalEntity crystal, int weapon) {
                return new CrystalMacro.Plan(CrystalMacro.Step.BREAK, crystal, null, null, weapon);
            }

            static CrystalMacro.Plan forPlace(CrystalMacro.Step step, BlockHitResult blockHit, BlockPos target, int route) {
                return new CrystalMacro.Plan(step, null, blockHit, target, route);
            }
        }
        private static enum Step {
            BREAK,
            CRYSTAL,
            OBSIDIAN;
        }
    }

    /** Key throw: the old client's key throw. A key throws an ender pearl or a wind charge and swaps back. */
    private final class KeyThrow {
        private static final int BUFFER_TICKS = 10;

        private final SlotReturn slots = new SlotReturn(CombatMacros.this);
        private Item pending;
        private int pendingTicks;

        void onEnable() {
            this.pending = null;
        }

        void onDisable() {
            this.pending = null;
            this.slots.drop(MinecraftClient.getInstance(), true);
        }

        void onKey(KeyEvent event) {
            if (event.action == KeyAction.Press) {
                this.onPress(event.key());
            }
        }

        void onMouse(MouseClickEvent event) {
            if (event.action == KeyAction.Press) {
                this.onPress(1000 + event.button());
            }
        }

        private void onPress(int pressed) {
            if (Bridge.isBindable(pressed)) {
                Item item = pressed == Bridge.keyCode(ktPearlKey.get()) ? Items.ENDER_PEARL : (pressed == Bridge.keyCode(ktWindChargeKey.get()) ? Items.WIND_CHARGE : null);
                MinecraftClient mc = MinecraftClient.getInstance();
                if (item != null && mc.currentScreen == null && mc.player != null) {
                    this.pending = item;
                    this.pendingTicks = 0;
                }
            }
        }

        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            this.slots.tick(mc, true);
            if (mc.player == null) {
                this.pending = null;
            } else if (this.pending != null) {
                this.tryThrow(mc, mc.player);
            }
        }

        private void tryThrow(MinecraftClient mc, ClientPlayerEntity player) {
            if (++this.pendingTicks > 10) {
                this.pending = null;
            } else if (MeleeAttacks.canAct(mc) && MeleeAttacks.handsFree(mc, player) && !MeleeAttacks.actedThisTick(player)) {
                if (!CombatMacroLock.heldByOther(CombatMacros.this)) {
                    PlayerInventory inventory = player.getInventory();
                    boolean offhand = player.getOffHandStack().isOf(this.pending);
                    int slot = player.getMainHandStack().isOf(this.pending) ? inventory.getSelectedSlot() : Crystals.hotbarSlotOf(inventory, this.pending);
                    if (!offhand && slot < 0) {
                        this.pending = null;
                    } else {
                        ItemStack stack = offhand ? player.getOffHandStack() : inventory.getStack(slot);
                        if (!player.getItemCooldownManager().isCoolingDown(stack)) {
                            boolean windCharge = this.pending == Items.WIND_CHARGE;
                            if (!ServerRotation.pending() && (!windCharge || ServerRotation.canRotate(player))) {
                                if (offhand || this.slots.take(player, slot)) {
                                    this.pending = null;
                                    if (windCharge) {
                                        ServerRotation.request(new Rotation(player.getYaw(), 90.0F));
                                        if (player.isOnGround()) {
                                            InputControl.jump();
                                        }
                                    }

                                    Hand hand = offhand ? Hand.OFF_HAND : Hand.MAIN_HAND;
                                    if (mc.interactionManager.interactItem(player, hand) instanceof Success success) {
                                        if (success.comp_2909() == SwingSource.CLIENT) {
                                            player.swingHand(hand);
                                        }

                                        mc.gameRenderer.firstPersonRenderer.resetEquipProgress(hand);
                                    }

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
