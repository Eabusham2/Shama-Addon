package shama.addon.modules;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntListIterator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.util.Arrays;
import meteordevelopment.meteorclient.events.entity.player.AttackEntityEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity.RemovalReason;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket.Handler;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.s2c.play.EntitiesDestroyS2CPacket;
import net.minecraft.util.Hand;
import shama.addon.pvp.Crystal.Crystals;
import shama.addon.util.Bridge;

/**
 * Crystal Optim++ — two supports, both toggleable:
 *   desync-fix   : client-side removes crystals you attack immediately (their CrystalOptim:
 *                  "client-side crystal removal for faster crystals"), so a ghost crystal
 *                  never blocks your next place/hit.
 *   show-placement: highlights the single best obsidian/bedrock base around the nearest
 *                  target (max target damage under your self-damage cap). Placement helper,
 *                  not an auto-hack — it only shows, you act.
 *   smart-removal : the old client's crystal optimizer. Removes only the crystal your hit really breaks on the
 *                  server and puts it back if the server keeps it.
 */
public class CrystalOptim extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Boolean> desyncFix = sg.add(new BoolSetting.Builder().name("desync-fix").description("Client-side remove crystals you attack (faster crystals).").defaultValue(true).build());
    private final Setting<Double> removeRange = sg.add(new DoubleSetting.Builder().name("remove-range").description("How close a crystal must be for the desync fix to remove it on your client (blocks).").defaultValue(6).min(1).sliderRange(2, 8).visible(desyncFix::get).build());
    private final Setting<Boolean> showPlacement = sg.add(new BoolSetting.Builder().name("show-placement").description("Highlight the optimal crystal base around the nearest target.").defaultValue(false).build());
    private final Setting<Double> targetRange = sg.add(new DoubleSetting.Builder().name("target-range").description("How far away a player can be and still be targeted (blocks).").defaultValue(8).min(1).sliderRange(2, 12).visible(showPlacement::get).build());
    private final Setting<Double> maxSelfDamage = sg.add(new DoubleSetting.Builder().name("max-self-damage").description("Never suggest a placement that would deal more than this much damage to you.").defaultValue(8).min(0).sliderRange(0, 20).visible(showPlacement::get).build());
    private final Setting<SettingColor> color = sg.add(new ColorSetting.Builder().name("color").description("Colour of the best-placement highlight.").defaultValue(new SettingColor(0, 255, 0, 90)).visible(showPlacement::get).build());


    private final SettingGroup sgSr = settings.createGroup("Smart removal");
    private final Setting<Boolean> smartRemoval = sgSr.add(new BoolSetting.Builder().name("smart-removal").description("Instead of the desync fix above, remove only the crystal your hit really breaks on the server (it checks your weapon, cooldown and the crystal's state), and put it back if the server keeps it.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.smart.onEnable(); else this.smart.onDisable(); } }).build());

    private BlockPos best;
    private final SmartRemoval smart = new SmartRemoval();
    private final Bridge.Inbox received = new Bridge.Inbox();
    private Entity attackTarget;

    public CrystalOptim() {
        super(shama.addon.ShamaAddon.COMBAT, "crystal-optim++", "Makes crystals you hit vanish on your client straight away so you can chain into the next one, and highlights the best spot to place.");
    }

    @Override public void onActivate() {
        best = null;
        received.clear();
        attackTarget = null;
        if (smartRemoval.get()) smart.onEnable();
    }

    @Override public void onDeactivate() {
        smart.onDisable();
        received.clear();
        attackTarget = null;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;

        if (desyncFix.get() && !smartRemoval.get() && mc.options.attackKey.isPressed()) {
            double r = removeRange.get();
            for (Entity e : mc.world.getEntities())
                if (e instanceof EndCrystalEntity && mc.player.distanceTo(e) <= r) e.discard();
        }

        best = null;
        if (showPlacement.get()) {
            PlayerEntity target = null; double bd = targetRange.get();
            for (PlayerEntity p : mc.world.getPlayers()) {
                if (p == mc.player || !p.isAlive()) continue;
                double d = mc.player.distanceTo(p);
                if (d < bd) { bd = d; target = p; }
            }
            if (target == null) return;
            double bestDmg = -1;
            BlockPos tb = target.getBlockPos();
            for (int dx = -3; dx <= 3; dx++) for (int dy = -2; dy <= 2; dy++) for (int dz = -3; dz <= 3; dz++) {
                BlockPos base = tb.add(dx, dy, dz);
                var b = mc.world.getBlockState(base).getBlock();
                if (b != Blocks.OBSIDIAN && b != Blocks.BEDROCK) continue;
                BlockPos on = base.up();
                if (!mc.world.getBlockState(on).isAir()) continue;
                Vec3d c = new Vec3d(on.getX() + 0.5, on.getY() + 0.5, on.getZ() + 0.5);
                if (dmg(mc.player, c) > maxSelfDamage.get()) continue;
                double td = dmg(target, c);
                if (td > bestDmg) { bestDmg = td; best = on; }
            }
        }
    }

    private double dmg(PlayerEntity e, Vec3d center) {
        double dist = Math.sqrt(e.squaredDistanceTo(center));
        return Math.max(0, (1.0 - dist / 12.0) * 42.0);
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (best == null) return;
        Color c = color.get();
        event.renderer.box(best.getX(), best.getY(), best.getZ(), best.getX() + 1, best.getY() + 1, best.getZ() + 1,
            c, new Color(c.r, c.g, c.b, 255), ShapeMode.Both, 0);
    }

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.HIGHEST)
    private void onSmartTick(TickEvent.Pre event) {
        attackTarget = null;
        received.drain(packet -> {
            if (smartRemoval.get()) smart.onPacketReceive(packet);
        });
        if (smartRemoval.get()) smart.onTick();
    }

    @EventHandler
    private void onSmartReceive(PacketEvent.Receive event) {
        if (smartRemoval.get()) received.offer(event.packet);
    }

    /** The old client heard about an attack after its packet went out; Meteor says so first, so the target waits here. */
    @EventHandler(priority = meteordevelopment.orbit.EventPriority.LOWEST)
    private void onSmartAttack(AttackEntityEvent event) {
        if (smartRemoval.get() && !event.isCancelled()) attackTarget = event.entity;
    }

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.LOWEST)
    private void onSmartSent(PacketEvent.Sent event) {
        if (!smartRemoval.get()) return;
        smart.onPacketSent(event.packet);
        if (event.packet instanceof PlayerInteractEntityC2SPacket && attackTarget != null) {
            Entity target = attackTarget;
            attackTarget = null;
            smart.onAttack(target);
        }
    }

    /** Smart removal: the old client's crystal optimizer. Removes a crystal on your client only when your hit really breaks it on the server, and puts it back if the server keeps it. */
    private final class SmartRemoval {
        private static final int SAMPLE_CAPACITY = 64;
        private final ItemStack[] heldSamples = new ItemStack[64];
        private final int[] sampleTicks = new int[64];
        private int sampleCursor;
        private int sampleCount;
        private int ticks;
        private int trackedSince;
        private ClientPlayerEntity trackedPlayer;
        private ClientWorld trackedLevel;
        private boolean attackSent;
        private EndCrystalEntity pendingRemoval;
        private final SmartRemoval.AttackProbe attackProbe = new SmartRemoval.AttackProbe();
        private final Int2ObjectMap<SmartRemoval.Ghost> ghosts = new Int2ObjectOpenHashMap();
        private final IntSet stubborn = new IntOpenHashSet();
        private final IntSet serverRemoved = new IntOpenHashSet();
        void onEnable() {
            this.reset();
        }
        void onDisable() {
            ClientWorld level = MinecraftClient.getInstance().world;
            if (level != null && level == this.trackedLevel) {
                ObjectIterator var2 = this.ghosts.values().iterator();

                while (var2.hasNext()) {
                    SmartRemoval.Ghost ghost = (SmartRemoval.Ghost)var2.next();
                    revive(level, ghost.crystal());
                }
            }

            this.reset();
        }
        void onTick() {
            this.attackSent = false;
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            ClientWorld level = mc.world;
            if (player != null && level != null) {
                if (player != this.trackedPlayer || level != this.trackedLevel) {
                    this.reset();
                    this.trackedPlayer = player;
                    this.trackedLevel = level;
                }

                if (this.pendingRemoval != null && !this.pendingRemoval.isRemoved()) {
                    level.removeEntity(this.pendingRemoval.getId(), RemovalReason.DISCARDED);
                    this.ghosts.put(this.pendingRemoval.getId(), new SmartRemoval.Ghost(this.pendingRemoval, this.ticks));
                }

                this.pendingRemoval = null;
                this.ticks++;
                this.serverRemoved.removeIf(id -> level.getEntityById(id) == null);
                this.sample(player.getMainHandStack());
                this.restoreGhosts(mc, player, level);
            } else {
                if (this.trackedPlayer != null || this.sampleCount > 0) {
                    this.reset();
                }
            }
        }
        void onPacketReceive(net.minecraft.network.packet.Packet<?> incoming) {
            if (incoming instanceof EntitiesDestroyS2CPacket remove) {
                IntListIterator var5 = remove.getEntityIds().iterator();

                while (var5.hasNext()) {
                    int id = (Integer)var5.next();
                    this.ghosts.remove(id);
                    this.stubborn.remove(id);
                    if (this.pendingRemoval != null && this.pendingRemoval.getId() == id) {
                        this.pendingRemoval = null;
                    }

                    if (this.trackedLevel != null && this.trackedLevel.getEntityById(id) instanceof EndCrystalEntity) {
                        this.serverRemoved.add(id);
                    }
                }
            }
        }
        void onPacketSent(Packet<?> sent) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.isOnThread()) {
                if (sent instanceof PlayerInteractEntityC2SPacket interact) {
                    this.attackSent = this.attackProbe.isAttack(interact);
                } else if (sent instanceof UpdateSelectedSlotC2SPacket carried) {
                    ClientPlayerEntity player = mc.player;
                    if (player != null && player == this.trackedPlayer && PlayerInventory.isValidHotbarIndex(carried.getSelectedSlot())) {
                        this.sample(player.getInventory().getStack(carried.getSelectedSlot()));
                    }
                }
            }
        }
        void onAttack(net.minecraft.entity.Entity attacked) {
            boolean sent = this.attackSent;
            this.attackSent = false;
            if (sent && attacked instanceof EndCrystalEntity crystal) {
                MinecraftClient mc = MinecraftClient.getInstance();
                ClientPlayerEntity player = mc.player;
                ClientWorld level = mc.world;
                if (player != null && level != null && player == this.trackedPlayer && crystal.getEntityWorld() == level) {
                    if (!this.stubborn.contains(crystal.getId())
                        && !this.serverRemoved.contains(crystal.getId())
                        && this.breaksOnServer(mc, player, level, crystal)) {
                        this.pendingRemoval = crystal;
                    }
                }
            }
        }

        private void restoreGhosts(MinecraftClient mc, ClientPlayerEntity player, ClientWorld level) {
            if (!this.ghosts.isEmpty()) {
                int window = Crystals.confirmWindow(mc, player);
                ObjectIterator<SmartRemoval.Ghost> iterator = this.ghosts.values().iterator();

                while (iterator.hasNext()) {
                    SmartRemoval.Ghost ghost = (SmartRemoval.Ghost)iterator.next();
                    if (this.ticks - ghost.removedAt() > window) {
                        iterator.remove();
                        if (revive(level, ghost.crystal())) {
                            this.stubborn.add(ghost.crystal().getId());
                        }
                    }
                }
            }
        }

        private static boolean revive(ClientWorld level, EndCrystalEntity old) {
            if (level.getEntityById(old.getId()) != null) {
                return false;
            } else {
                EndCrystalEntity copy = new EndCrystalEntity(level, old.getX(), old.getY(), old.getZ());
                copy.setId(old.getId());
                copy.setUuid(old.getUuid());
                copy.setShowBottom(old.shouldShowBottom());
                level.addEntity(copy);
                return true;
            }
        }

        private boolean breaksOnServer(MinecraftClient mc, ClientPlayerEntity player, ClientWorld level, EndCrystalEntity crystal) {
            if (crystal.isRemoved()) {
                return false;
            } else if (!player.isSpectator() && !player.isDead() && !player.isUsingRiptide()) {
                ItemStack weapon = player.getMainHandStack();
                if (weapon.isItemEnabled(level.getEnabledFeatures()) && !player.isBelowMinimumAttackCharge(weapon, 0)) {
                    if (!level.getWorldBorder().contains(crystal.getBlockPos())) {
                        return false;
                    } else {
                        return !player.canAttackEntityIn(crystal.getBoundingBox(), 0.0)
                            ? false
                            : Crystals.enchantsAddDamage(weapon) || this.recentHandsDealDamage(mc, player, weapon);
                    }
                } else {
                    return false;
                }
            } else {
                return false;
            }
        }

        private boolean recentHandsDealDamage(MinecraftClient mc, ClientPlayerEntity player, ItemStack held) {
            if (!Crystals.dealsDamage(player, held)) {
                return false;
            } else {
                int window = Crystals.confirmWindow(mc, player);
                boolean complete = this.ticks - this.trackedSince >= window;
                ItemStack checked = held;

                int walked;
                for (walked = 0; walked < this.sampleCount; walked++) {
                    int index = Math.floorMod(this.sampleCursor - 1 - walked, 64);
                    if (this.ticks - this.sampleTicks[index] > window) {
                        break;
                    }

                    ItemStack sample = this.heldSamples[index];
                    if (sample != checked) {
                        if (!Crystals.dealsDamage(player, sample)) {
                            return false;
                        }

                        checked = sample;
                    }
                }

                if (walked == 64) {
                    complete = false;
                }

                return complete || Crystals.dealsDamage(player, ItemStack.EMPTY);
            }
        }

        private void sample(ItemStack stack) {
            this.heldSamples[this.sampleCursor] = stack;
            this.sampleTicks[this.sampleCursor] = this.ticks;
            this.sampleCursor = (this.sampleCursor + 1) % 64;
            if (this.sampleCount < 64) {
                this.sampleCount++;
            }
        }

        private void reset() {
            Arrays.fill(this.heldSamples, null);
            this.sampleCursor = 0;
            this.sampleCount = 0;
            this.trackedSince = this.ticks;
            this.trackedPlayer = null;
            this.trackedLevel = null;
            this.attackSent = false;
            this.pendingRemoval = null;
            this.ghosts.clear();
            this.stubborn.clear();
            this.serverRemoved.clear();
        }
        private static final class AttackProbe implements Handler {
            private boolean attack;

            boolean isAttack(PlayerInteractEntityC2SPacket packet) {
                this.attack = false;
                packet.handle(this);
                return this.attack;
            }
            public void interact(Hand hand) {
            }
            public void interactAt(Hand hand, Vec3d location) {
            }
            public void attack() {
                this.attack = true;
            }
        }
        private record Ghost(EndCrystalEntity crystal, int removedAt) {
        }
    }

    @Override public String getInfoString() { return best != null ? "spot" : (desyncFix.get() ? "desync" : "on"); }
}
