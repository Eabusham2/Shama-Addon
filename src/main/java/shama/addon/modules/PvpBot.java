package shama.addon.modules;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import shama.addon.pvp.Pvp.InputControl;
import shama.addon.pvp.Pvp.MeleeAttacks;
import shama.addon.pvp.Pvp.Rotation;
import shama.addon.pvp.Pvp.ServerRotation;
import shama.addon.pvp.PvpKit.BotBody;
import shama.addon.pvp.PvpKit.CombatMacroLock;
import shama.addon.pvp.PvpKit.TargetingUtils;
import shama.addon.util.Chat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.combat.AutoTotem;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.network.packet.s2c.play.EntityDamageS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.network.packet.s2c.play.ExplosionS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.network.packet.s2c.play.PositionFlag;
import net.minecraft.network.packet.s2c.play.WorldTimeUpdateS2CPacket;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult.Type;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.RaycastContext.FluidHandling;
import net.minecraft.world.RaycastContext.ShapeType;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import shama.addon.pvp.Crystal.AnchorGuard;
import shama.addon.pvp.Crystal.Combo;
import shama.addon.pvp.Crystal.CrystalDamage;
import shama.addon.pvp.Crystal.Crystals;
import shama.addon.pvp.Crystal.TrapHelpers;
import shama.addon.pvp.Pvp.RotationUtils;
import shama.addon.pvp.PvpKit.Aim;
import shama.addon.util.Bridge.ModuleChat;
import shama.addon.util.Bridge;
import shama.addon.pvp.Bots.AirTrack;
import shama.addon.pvp.Bots.BotKit;
import shama.addon.pvp.Bots.BotPause;
import shama.addon.pvp.Bots.PearlFlight;
import shama.addon.pvp.Bots.RivalBook;
import shama.addon.pvp.Bots.StandPicker;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map.Entry;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import meteordevelopment.meteorclient.systems.friends.Friends;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.registry.Registries;
import shama.addon.donut.Donut.CompletionChannel;
import shama.addon.donut.Donut.CompletionRequests;
import shama.addon.donut.Donut.SellRoutine;
import shama.addon.donut.Donut.TeleportConfirm;

/**
 * PvP Bot++ — fights the nearest enemy player on its own.
 *   Sword   : fights with a sword or axe, keeping out of their reach while its swing charges, timing crits,
 *             strafing and eating golden apples when low.
 *   Crystal : fights with end crystals and respawn anchors. It runs crystal-aura++ and bombaura++ on their precise
 *             engines (and Meteor's Auto Totem), knocks the target up, breaks their hole with auto-city++, guards its
 *             anchors, surrounds itself, eats, mends, refills the hotbar, pearls out when about to die and follows
 *             targets that pearl away. It learns how each rival fights and remembers it between sessions.
 *   Tpahere : sends /tpahere (or /tpa) to online players one at a time in name order, stops while anyone is near,
 *             hits whoever arrives, eats, respawns and sells what it picks up. Servers can detect this.
 */
public class PvpBot extends Module {
    public enum Mode { Sword, Crystal, Tpahere }
    public enum Style { Patient, Aggressive }

    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Mode> mode = sg.add(new EnumSetting.Builder<Mode>().name("mode").description("Sword fights up close with a sword or axe. Crystal fights with end crystals and respawn anchors, steering crystal-aura++, bombaura++ and auto-city++ on their precise engines. Tpahere sends /tpahere to online players one at a time and fights whoever arrives (servers can detect this).").defaultValue(Mode.Sword).onChanged(m -> restart()).build());

    private final SettingGroup sgSword = settings.createGroup("Sword");
    private final Setting<Style> swordStyle = sgSword.add(new EnumSetting.Builder<Style>().name("style").description("Patient waits for full-charge swings at a safe distance; Aggressive pushes in closer and crits more often.").defaultValue(Style.Patient).build());
    private final Setting<Double> swordRange = sgSword.add(new DoubleSetting.Builder().name("fight-range").description("How far away (blocks) an enemy player can be to be picked as a target.").defaultValue(16).range(6, 32).sliderRange(6, 32).visible(() -> mode.get() == Mode.Sword).build());
    private final Setting<Double> swordTurnSpeed = sgSword.add(new DoubleSetting.Builder().name("turn-speed").description("How quickly the bot turns to face its target, relative to a person.").defaultValue(1.0).range(0.5, 1.5).sliderRange(0.5, 1.5).visible(() -> mode.get() == Mode.Sword).build());
    private final Setting<Boolean> swordStrafe = sgSword.add(new BoolSetting.Builder().name("strafe").description("Circle sideways around the target while fighting.").defaultValue(true).visible(() -> mode.get() == Mode.Sword).build());
    private final Setting<Boolean> swordCrits = sgSword.add(new BoolSetting.Builder().name("jump-crits").description("Jump so swings land as critical hits when it is safe to.").defaultValue(true).visible(() -> mode.get() == Mode.Sword).build());
    private final Setting<Boolean> swordJumpReset = sgSword.add(new BoolSetting.Builder().name("jump-reset").description("Jump on the tick a hit lands on you, to take less knockback.").defaultValue(true).visible(() -> mode.get() == Mode.Sword).build());
    private final Setting<Double> swordEatBelow = sgSword.add(new DoubleSetting.Builder().name("gapple-below-hp").description("Eat a golden apple once health drops to this (0 = never).").defaultValue(10).range(0, 20).sliderRange(0, 20).visible(() -> mode.get() == Mode.Sword).build());


    private final SettingGroup sgCb = settings.createGroup("Crystal");
    private final Setting<Integer> cbRange = sgCb.add(new IntSetting.Builder().name("crystal-range").description("How far away (blocks) an enemy player can be to be picked as a target.").defaultValue(16).range(8, 32).sliderRange(8, 32).visible(() -> mode.get() == Mode.Crystal).build());
    private final Setting<Boolean> cbAnchors = sgCb.add(new BoolSetting.Builder().name("crystal-anchors").description("Fight with respawn anchors as well as crystals (never in the Nether).").defaultValue(true).visible(() -> mode.get() == Mode.Crystal).build());
    private final Setting<Boolean> cbLaunches = sgCb.add(new BoolSetting.Builder().name("crystal-knock-up").description("Hit the target into the air so crystals catch them off the ground.").defaultValue(true).visible(() -> mode.get() == Mode.Crystal).build());
    private final Setting<Boolean> cbBreach = sgCb.add(new BoolSetting.Builder().name("crystal-break-holes").description("Mine open the target's hole with auto-city++ when they camp in one.").defaultValue(true).visible(() -> mode.get() == Mode.Crystal).build());
    private final Setting<Boolean> cbGuardAnchors = sgCb.add(new BoolSetting.Builder().name("crystal-guard-anchors").description("Keep the target from using your own anchors against you.").defaultValue(true).visible(() -> mode.get() == Mode.Crystal).build());
    private final Setting<Boolean> cbSurround = sgCb.add(new BoolSetting.Builder().name("crystal-surround").description("Box your own feet in obsidian when it is safe to.").defaultValue(true).visible(() -> mode.get() == Mode.Crystal).build());
    private final Setting<Integer> cbEatBelow = sgCb.add(new IntSetting.Builder().name("crystal-eat-below").description("Eat a golden apple once health drops to this.").defaultValue(14).range(0, 20).sliderRange(0, 20).visible(() -> mode.get() == Mode.Crystal).build());
    private final Setting<Boolean> cbMendArmor = sgCb.add(new BoolSetting.Builder().name("crystal-mend-armor").description("Throw experience bottles at your feet to mend damaged armour between fights.").defaultValue(true).visible(() -> mode.get() == Mode.Crystal).build());
    private final Setting<Boolean> cbEscape = sgCb.add(new BoolSetting.Builder().name("crystal-escape-pearls").description("Throw an ender pearl away when about to die with no totem.").defaultValue(true).visible(() -> mode.get() == Mode.Crystal).build());
    private final Setting<Boolean> cbChase = sgCb.add(new BoolSetting.Builder().name("crystal-chase-pearls").description("Follow a target who pearls away.").defaultValue(true).visible(() -> mode.get() == Mode.Crystal).build());
    private final Setting<Boolean> cbRefill = sgCb.add(new BoolSetting.Builder().name("crystal-refill").description("Keep the hotbar stocked with crystals, obsidian, anchors, glowstone and totems from your inventory.").defaultValue(true).visible(() -> mode.get() == Mode.Crystal).build());
    private final Setting<Boolean> cbLearn = sgCb.add(new BoolSetting.Builder().name("crystal-learn").description("Remember how each rival fights between sessions (saved in the Shama config folder) and adapt to them.").defaultValue(true).visible(() -> mode.get() == Mode.Crystal).build());
    private final Setting<Boolean> cbDance = sgCb.add(new BoolSetting.Builder().name("crystal-strafe").description("Circle around the target while fighting.").defaultValue(true).visible(() -> mode.get() == Mode.Crystal).build());

    public enum TpCommand {
        tpahere("tpahere"), tpa("tpa");

        private final String label;

        TpCommand(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }
    public enum TpOrder {
        A_to_Z("A to Z"), Z_to_A("Z to A"), Random("Random");

        private final String label;

        TpOrder(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgTp = settings.createGroup("Tpahere");
    private final Setting<TpCommand> tpCommand = sgTp.add(new EnumSetting.Builder<TpCommand>().name("tpa-command").description("Send /tpahere (they come to you) or /tpa (you go to them).").defaultValue(TpCommand.tpahere).visible(() -> mode.get() == Mode.Tpahere).build());
    private final Setting<TpOrder> tpOrder = sgTp.add(new EnumSetting.Builder<TpOrder>().name("tpa-order").description("Which order to go through online players' names.").defaultValue(TpOrder.A_to_Z).visible(() -> mode.get() == Mode.Tpahere).onChanged(v -> this.tpahere.lettersChanged()).build());
    private final Setting<String> tpLetters = sgTp.add(new StringSetting.Builder().name("tpa-letters").description("Only send to names starting with these letters: leave empty for all, or e.g. abc or k-m.").defaultValue("").visible(() -> mode.get() == Mode.Tpahere).onChanged(v -> this.tpahere.lettersChanged()).build());
    private final Setting<String> tpStartLetter = sgTp.add(new StringSetting.Builder().name("tpa-start-letter").description("Letter to start from in the order.").defaultValue("").visible(() -> tpOrder.get() != TpOrder.Random && mode.get() == Mode.Tpahere).onChanged(v -> this.tpahere.lettersChanged()).build());
    private final Setting<Boolean> tpNumbers = sgTp.add(new BoolSetting.Builder().name("tpa-numbers").description("Also go through names starting with 0-9 and _.").defaultValue(false).visible(() -> mode.get() == Mode.Tpahere).onChanged(v -> this.tpahere.lettersChanged()).build());
    private final Setting<Boolean> tpBedrock = sgTp.add(new BoolSetting.Builder().name("tpa-bedrock").description("Only send to Bedrock players (names starting with a dot).").defaultValue(false).visible(() -> mode.get() == Mode.Tpahere).onChanged(v -> this.tpahere.lettersChanged()).build());
    private final Setting<Boolean> tpRepeat = sgTp.add(new BoolSetting.Builder().name("tpa-repeat").description("Start over from the first letter after the last one.").defaultValue(true).visible(() -> mode.get() == Mode.Tpahere).build());
    private final Setting<Double> tpDelay = sgTp.add(new DoubleSetting.Builder().name("tpa-delay").description("Seconds between requests.").defaultValue(1).range(0.25, 30).sliderRange(0.25, 30).decimalPlaces(2).visible(() -> mode.get() == Mode.Tpahere).build());
    private final Setting<Boolean> tpSkipOffline = sgTp.add(new BoolSetting.Builder().name("tpa-skip-offline").description("Skip players who have left before their turn comes.").defaultValue(true).visible(() -> mode.get() == Mode.Tpahere).build());
    private final Setting<Boolean> tpJoinersFirst = sgTp.add(new BoolSetting.Builder().name("tpa-joiners-first").description("Send to players who just joined before continuing the order.").defaultValue(false).visible(() -> mode.get() == Mode.Tpahere).build());
    private final Setting<List<String>> tpNeverRequest = sgTp.add(new StringListSetting.Builder().name("tpa-never-request").description("Names that never get a request.").defaultValue(List.of()).visible(() -> mode.get() == Mode.Tpahere).build());
    private final Setting<Integer> tpSendMinutes = sgTp.add(new IntSetting.Builder().name("tpa-send-minutes").description("Send requests for this many minutes, then rest (0 = never rest).").defaultValue(0).range(0, 240).sliderRange(0, 240).visible(() -> mode.get() == Mode.Tpahere).build());
    private final Setting<Integer> tpRestMinutes = sgTp.add(new IntSetting.Builder().name("tpa-rest-minutes").description("Minutes to rest between sending spells.").defaultValue(0).range(0, 240).sliderRange(0, 240).visible(() -> tpSendMinutes.get().floatValue() > 0.0F && mode.get() == Mode.Tpahere).build());
    private final Setting<Double> tpPauseRadius = sgTp.add(new DoubleSetting.Builder().name("tpa-pause-radius").description("Stop sending while any player is within this many blocks.").defaultValue(6).range(1, 64).sliderRange(1, 64).decimalPlaces(1).visible(() -> mode.get() == Mode.Tpahere).build());
    private final Setting<Double> tpResumeAfter = sgTp.add(new DoubleSetting.Builder().name("tpa-resume-after").description("Seconds to wait after the last player leaves the pause radius before sending again.").defaultValue(2.5).range(0, 60).sliderRange(0, 60).decimalPlaces(1).visible(() -> mode.get() == Mode.Tpahere).build());
    private final Setting<Boolean> tpAttack = sgTp.add(new BoolSetting.Builder().name("tpa-attack").description("Hit players who arrive within the attack radius.").defaultValue(true).visible(() -> mode.get() == Mode.Tpahere).build());
    private final Setting<Double> tpAttackRadius = sgTp.add(new DoubleSetting.Builder().name("tpa-attack-radius").description("How close (blocks) an arriving player has to be before you hit them.").defaultValue(1.5).range(0.5, 6).sliderRange(0.5, 6).decimalPlaces(1).visible(() -> tpAttack.get() && mode.get() == Mode.Tpahere).build());
    private final Setting<Integer> tpSwordSlot = sgTp.add(new IntSetting.Builder().name("tpa-sword-slot").description("Hotbar slot of your sword (0 = find one).").defaultValue(0).range(0, 9).sliderRange(0, 9).visible(() -> tpAttack.get() && mode.get() == Mode.Tpahere).build());
    private final Setting<Double> tpEatBelow = sgTp.add(new DoubleSetting.Builder().name("tpa-eat-below").description("Eat a golden apple below this many hearts (0 = never).").defaultValue(5).range(0, 10).sliderRange(0, 10).decimalPlaces(1).visible(() -> mode.get() == Mode.Tpahere).build());
    private final Setting<Integer> tpAppleSlot = sgTp.add(new IntSetting.Builder().name("tpa-apple-slot").description("Hotbar slot of your apples (0 = find them).").defaultValue(0).range(0, 9).sliderRange(0, 9).visible(() -> mode.get() == Mode.Tpahere).build());
    private final Setting<Double> tpEatCooldown = sgTp.add(new DoubleSetting.Builder().name("tpa-eat-cooldown").description("Seconds to wait between apples.").defaultValue(2.5).range(0.5, 30).sliderRange(0.5, 30).decimalPlaces(1).visible(() -> mode.get() == Mode.Tpahere).build());
    private final Setting<Boolean> tpEnchantedFirst = sgTp.add(new BoolSetting.Builder().name("tpa-enchanted-first").description("Eat enchanted golden apples before plain ones.").defaultValue(false).visible(() -> mode.get() == Mode.Tpahere).build());
    private final Setting<Boolean> tpAutoRespawn = sgTp.add(new BoolSetting.Builder().name("tpa-auto-respawn").description("Respawn straight away after dying.").defaultValue(true).visible(() -> mode.get() == Mode.Tpahere).build());
    private final Setting<String> tpRespawnCommand = sgTp.add(new StringSetting.Builder().name("tpa-respawn-command").description("Command to run after respawning, e.g. /home.").defaultValue("").visible(() -> tpAutoRespawn.get() && mode.get() == Mode.Tpahere).build());
    private final Setting<Boolean> tpAutoSell = sgTp.add(new BoolSetting.Builder().name("tpa-auto-sell").description("Sell what you pick up with /sell, keeping the never-sell items.").defaultValue(true).visible(() -> mode.get() == Mode.Tpahere).onChanged(v -> { if (!v) this.tpahere.sell.abort(MinecraftClient.getInstance()); }).build());
    private final Setting<List<String>> tpNeverSell = sgTp.add(new StringListSetting.Builder().name("tpa-never-sell").description("Items auto sell always keeps.").defaultValue(List.of("diamond_sword", "golden_apple", "totem_of_undying")).visible(() -> tpAutoSell.get() && mode.get() == Mode.Tpahere).build());

    private final SwordBot sword = new SwordBot();
    private final CrystalBot crystal = new CrystalBot();
    private final TpaHereBot tpahere = new TpaHereBot();
    private final Bridge.Inbox inbox = new Bridge.Inbox();
    private static volatile PvpBot active;

    public PvpBot() {
        super(shama.addon.ShamaAddon.COMBAT, "pvp-bot++", "Fights the nearest enemy player on its own: with a sword or axe (keeping out of their reach while charging, timing crits, strafing, eating golden apples), or with crystals and anchors (steering the crystal, anchor and city modules, guarding, eating, mending, refilling and pearling).");
    }

    private Mode running;

    private void restart() {
        if (!isActive()) return;
        stopRunning();
        startRunning();
    }

    private void startRunning() {
        running = mode.get();
        inbox.clear();
        if (running == Mode.Sword) sword.onEnable();
        else if (running == Mode.Crystal) crystal.onEnable();
        else tpahere.onEnable();
    }

    private void stopRunning() {
        if (running == Mode.Sword) sword.onDisable();
        else if (running == Mode.Crystal) crystal.onDisable();
        else if (running == Mode.Tpahere) tpahere.onDisable();
        running = null;
    }

    /** The crystal bot is mining a block this tick; a held attack key must not start breaking something else. */
    public static boolean digging() {
        PvpBot m = active;
        ClientPlayerEntity player = MinecraftClient.getInstance().player;
        return m != null && m.isActive() && m.running == Mode.Crystal && player != null && player.age - m.crystal.diggingAt <= 1;
    }

    @Override
    public void onActivate() {
        active = this;
        startRunning();
    }

    @Override
    public void onDeactivate() {
        active = null;
        stopRunning();
        inbox.clear();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (running == Mode.Sword) {
            sword.tick();
        } else if (running == Mode.Crystal) {
            inbox.drain(packet -> {
                crystal.onPacketApplied(packet);
                crystal.onPacketReceive(packet);
            });
            crystal.tick();
        } else if (running == Mode.Tpahere) {
            tpahere.onTick();
        }
    }

    @EventHandler
    private void onReceive(PacketEvent.Receive event) {
        if (running == Mode.Crystal) inbox.offer(event.packet);
        else if (running == Mode.Tpahere) tpahere.onPacket(event);
    }

    /** The sword fighter. */
    private final class SwordBot {
        private static final Predicate<ItemStack> GAPPLE = stack -> stack.isOf(Items.GOLDEN_APPLE) || stack.isOf(Items.ENCHANTED_GOLDEN_APPLE);
        private static final double HIT_RANGE = 3.0;
        private static final double CHASE_RANGE = 6.0;
        private static final int RESET_WINDOW = 3;
        private final MinecraftClient mc = MinecraftClient.getInstance();
        private final BotBody body = new BotBody();
        private PlayerEntity fought;
        private double closing;
        private double lastTheirReach = Double.NaN;
        private double jitter;
        private int tapTicks;
        private boolean tapBack;
        private boolean critJump;
        private int landedTicks;
        private int resetUntil;
        private int lastHurt;
        private boolean eating;

        void onEnable() {
            this.body.forget();
            this.newFight(null);
            this.eating = false;
        }

        void onDisable() {
            this.body.release(this.mc);
            this.body.forget();
            CombatMacroLock.release(PvpBot.this);
        }

        private void newFight(PlayerEntity target) {
            this.fought = target;
            this.closing = 0.0;
            this.lastTheirReach = Double.NaN;
            this.jitter = randomJitter();
            this.tapTicks = 0;
            this.critJump = false;
            this.resetUntil = 0;
        }

        void tick() {
            ClientPlayerEntity player = this.mc.player;
            this.body.release(this.mc);
            if (player != null && this.mc.world != null && MeleeAttacks.canAct(this.mc) && !player.isDead()) {
                PlayerEntity target = this.body.pick(this.mc, player, swordRange.get());
                int tick = this.body.tick();
                if (target != this.fought) {
                    if (target != null) {
                        Chat.info("[pvp-bot] Fighting %s.", target.getName().getString());
                    } else if (this.fought != null) {
                        Chat.info("[pvp-bot] No enemy in range, waiting.");
                    }

                    this.newFight(target);
                }

                if (target != null) {
                    this.body.face(this.mc, player, target, (float) (double) swordTurnSpeed.get());
                    boolean low = player.getHealth() <= swordEatBelow.get() && player.getAbsorptionAmount() < 4.0F;
                    if ((low || this.eating && player.isUsingItem()) && this.body.use(this.mc, player, GAPPLE)) {
                        this.eating = true;
                        this.body.backOff(this.mc, player);
                    } else {
                        this.eating = false;
                        if (!player.isUsingItem()) {
                            holdWeapon(player);
                            Vec3d eye = player.getEyePos();
                            double myReach = eye.distanceTo(TargetingUtils.closestPoint(eye, target.getBoundingBox()));
                            Vec3d theirEye = target.getEyePos();
                            double theirReach = theirEye.distanceTo(TargetingUtils.closestPoint(theirEye, player.getBoundingBox()));
                            if (!Double.isNaN(this.lastTheirReach)) {
                                this.closing = this.closing * 0.5 + (this.lastTheirReach - theirReach) * 0.5;
                            }

                            this.lastTheirReach = theirReach;
                            int ready = MeleeAttacks.ticksToFull(player);
                            float charge = MeleeAttacks.charge(player);
                            double facing = facingAngle(target, player);
                            Vec3d away = new Vec3d(target.getX() - player.getX(), 0.0, target.getZ() - player.getZ()).normalize();
                            Vec3d theirMotion = target.getEntityPos().subtract(target.lastX, target.lastY, target.lastZ);
                            double fleeing = theirMotion.x * away.x + theirMotion.z * away.z;
                            boolean iframes = target.hurtTime > 1;
                            boolean shielded = target.isBlocking();
                            boolean threatened = theirReach <= 3.15 && facing <= 40.0;
                            boolean close = myReach <= 3.0;
                            double enemyReach = 3.35
                                + 0.12 * MathHelper.clamp(Math.round(ping(player) / 50.0F), 0, 3)
                                + 2.5 * MathHelper.clamp(this.closing, 0.0, 0.35)
                                - (swordStyle.get() == Style.Aggressive ? 0.2 : 0.0);
                            double gap = ready <= 0
                                ? 2.9
                                : (ready <= 2 ? 3.08 + 0.1 * (ready - 1) + this.jitter : Math.max(enemyReach + this.jitter, 2.9 + 0.26 * ready));
                            if (facing < 8.0 && theirReach < 4.2) {
                                this.body.flipSide();
                            }

                            double side = swordStrafe.get() ? 1.0 : 0.0;
                            if (player.hurtTime > this.lastHurt && player.hurtTime >= 8) {
                                this.resetUntil = tick + 3;
                            }

                            this.lastHurt = player.hurtTime;
                            if (this.tapTicks > 0) {
                                this.tapTicks--;
                                this.body.drive(this.mc, player, this.tapBack ? -1 : 0, side * (this.tapBack ? 0.8 : 1.0), false, false);
                            } else if ((!(myReach > 6.0) || !(myReach > gap + 1.0)) && !(Math.abs(target.getY() - player.getY()) > 2.5)) {
                                if (this.critJump) {
                                    if (player.isOnGround()) {
                                        if (++this.landedTicks >= 2) {
                                            this.critJump = false;
                                        }
                                    } else {
                                        this.landedTicks = 0;
                                    }

                                    if (this.critJump) {
                                        boolean falling = ready <= 1 && player.getVelocity().y < 0.1;
                                        this.body.drive(this.mc, player, falling ? 0 : 1, falling ? side * 0.35 : 0.0, !falling, false);
                                        if (ready <= 0 && close && !iframes) {
                                            InputControl.dropSprint();
                                            this.strike(player, target, 0.95F, true);
                                        }

                                        return;
                                    }
                                }

                                if (swordCrits.get()
                                    && player.isOnGround()
                                    && !player.isTouchingWater()
                                    && !threatened
                                    && this.critWindow(ready, myReach, facing, fleeing)) {
                                    this.critJump = true;
                                    this.landedTicks = 0;
                                    this.body.drive(this.mc, player, 1, 0.0, true, true);
                                } else if (ready <= 0 && !shielded) {
                                    if (iframes) {
                                        this.body.drive(this.mc, player, myReach > 3.12 ? 1 : (myReach < 2.88 ? -1 : 0), side, false, false);
                                    } else {
                                        this.body.drive(this.mc, player, myReach < 1.6 ? -1 : 1, myReach <= 3.5 ? side * 0.35 : 0.0, myReach >= 1.6, false);
                                        if (close) {
                                            this.strike(player, target, 0.95F, false);
                                        }
                                    }
                                } else {
                                    if (shielded) {
                                        gap = Math.max(gap, enemyReach);
                                    }

                                    int band = theirReach > gap + 0.12 ? 1 : (theirReach < gap - 0.12 ? -1 : 0);
                                    if (band < 0 && fleeing > 0.15) {
                                        band = 0;
                                    }

                                    boolean counter = threatened && close && charge >= 0.6F && !iframes && !shielded;
                                    boolean resetting = swordJumpReset.get() && tick < this.resetUntil && player.isOnGround() && !player.isTouchingWater();
                                    if (resetting) {
                                        this.body.drive(this.mc, player, 1, 0.0, true, true);
                                    } else if (ready <= 2 && !counter && swordStrafe.get() && !shielded) {
                                        this.body.drive(this.mc, player, 1, 1.0, true, false);
                                    } else {
                                        double amount = !swordStrafe.get() ? 0.0 : (band == 0 ? 1.0 : (band < 0 ? 0.8 : 0.5));
                                        this.body.drive(this.mc, player, band, amount, band > 0, false);
                                    }

                                    if (counter) {
                                        this.strike(player, target, 0.6F, false);
                                    }
                                }
                            } else {
                                this.body.drive(this.mc, player, 1, 0.0, true, false);
                                if (close && ready <= 0 && !iframes && !shielded) {
                                    this.strike(player, target, 0.95F, false);
                                }
                            }
                        }
                    }
                }
            } else {
                this.body.forget();
            }
        }

        private boolean critWindow(int ready, double myReach, double facing, double fleeing) {
            if (ready >= 7 && ready <= 10 && myReach >= 2.3 && myReach <= 5.0) {
                return true;
            } else {
                return ready >= 3 && ready <= 10 && !(myReach < 2.3) && !(myReach > 4.2)
                    ? facing >= 100.0 && fleeing > 0.05 || swordStyle.get() == Style.Aggressive && facing > 60.0
                    : false;
            }
        }

        private void strike(ClientPlayerEntity player, PlayerEntity target, float charge, boolean crit) {
            if (!CombatMacroLock.heldByOther(PvpBot.this) && !MeleeAttacks.actedThisTick(player) && this.mc.attackCooldown <= 0) {
                if (!(MeleeAttacks.charge(player) < charge) && MeleeAttacks.isMeleeWeapon(player.getMainHandStack())) {
                    if (!crit || MeleeAttacks.airborne(player) && !(player.getVelocity().y >= 0.0)) {
                        Rotation sent = ServerRotation.sent();
                        if (sent != null) {
                            Vec3d eye = player.getEyePos();
                            double reach = Math.min(3.0, player.getEntityInteractionRange());
                            Box box = target.getBoundingBox();
                            Vec3d at = box.contains(eye) ? eye : box.raycast(eye, eye.add(Vec3d.fromPolar(sent.pitch(), sent.yaw()).multiply(reach))).orElse(null);
                            if (at != null && MeleeAttacks.lineIsClear(player, eye, at)) {
                                if (MeleeAttacks.attack(this.mc, new EntityHitResult(target, at))) {
                                    MeleeAttacks.claimTick(this.mc);
                                    this.jitter = randomJitter();
                                    this.tapTicks = 1;
                                    this.tapBack = player.getEyePos().distanceTo(TargetingUtils.closestPoint(eye, box)) < 2.3;
                                    if (this.tapBack) {
                                        this.tapTicks = 2;
                                    }

                                    this.critJump = false;
                                }
                            }
                        }
                    }
                }
            }
        }

        private static double facingAngle(PlayerEntity target, ClientPlayerEntity self) {
            Vec3d look = Vec3d.fromPolar(target.getPitch(), target.getHeadYaw());
            Vec3d toMe = self.getEntityPos().add(0.0, 1.1, 0.0).subtract(target.getEyePos()).normalize();
            return Math.toDegrees(Math.acos(MathHelper.clamp(look.dotProduct(toMe), -1.0, 1.0)));
        }

        private static int ping(ClientPlayerEntity player) {
            PlayerListEntry info = player.networkHandler.getPlayerListEntry(player.getUuid());
            return info == null ? 0 : Math.max(0, info.getLatency());
        }

        private static double randomJitter() {
            return ThreadLocalRandom.current().nextDouble(-0.06, 0.06);
        }

        private static void holdWeapon(ClientPlayerEntity player) {
            PlayerInventory inventory = player.getInventory();
            if (!MeleeAttacks.isMeleeWeapon(player.getMainHandStack())) {
                int best = -1;
                double most = 0.0;

                for (int i = 0; i < 9; i++) {
                    ItemStack stack = inventory.getStack(i);
                    if (MeleeAttacks.isMeleeWeapon(stack)) {
                        double damage = MeleeAttacks.attackDamage(stack);
                        if (best < 0 || damage > most) {
                            best = i;
                            most = damage;
                        }
                    }
                }

                if (best >= 0) {
                    inventory.setSelectedSlot(best);
                }
            }
        }
    }

    /** The crystal fighter: steers crystal-aura++ and bombaura++ on their precise engines, knocks the target up, breaks their hole with auto-city++, guards its anchors, surrounds itself, eats, mends, refills the hotbar and pearls out or after them. */
    final class CrystalBot {
        private static final double MIN = 2.4;
        private static final double IDEAL = 3.2;
        private static final double MAX = 4.0;
        private static final Predicate<ItemStack> GAPPLE = stack -> stack.isOf(Items.GOLDEN_APPLE) || stack.isOf(Items.ENCHANTED_GOLDEN_APPLE);
        private static final Predicate<ItemStack> XP = stack -> stack.isOf(Items.EXPERIENCE_BOTTLE);
        private static final Predicate<ItemStack> PEARL = stack -> stack.isOf(Items.ENDER_PEARL);
        private static final Predicate<ItemStack> OBSIDIAN = stack -> stack.isOf(Items.OBSIDIAN);
        private static final Predicate<ItemStack> ANCHOR = stack -> stack.isOf(Items.RESPAWN_ANCHOR);
        private static final Predicate<ItemStack> GLOWSTONE = stack -> stack.isOf(Items.GLOWSTONE);
        private static final float ARMOR_LOW = 0.3F;
        private static final int RUN_HOLD = 40;
        private static final int POP_COVER = 40;
        private static final int LAUNCH_GAP = 80;
        private static final int LAUNCH_STALL = 20;
        private static final int LAUNCH_TIMEOUT = 16;
        private static final double LAUNCH_START = 3.9;
        private static final double LAUNCH_GIVE_UP = 4.1;
        private static final double LAUNCH_STEP_IN = 2.9;
        private static final int LAUNCH_WATCH = 8;
        private static final double LAUNCH_LIFT = 0.3;
        private static final double HIT_RANGE = 2.95;
        private static final int THROW_TIMEOUT = 14;
        private static final int PEARL_GAP = 30;
        private static final int SHIELD_GAP = 20;
        private static final int BREACH_WAIT = 40;
        private static final int BREACH_WAIT_CAMPER = 15;
        private static final int BREACH_GAP = 100;
        private static final double ESCAPE_FAR = 20.0;
        private static final double ESCAPE_NEAR = 12.0;
        private static final int SEARCH_GAP = 10;
        private static final double EAT_CLEAR = 8.0;
        private static final int FOLLOW_TICKS = 12;
        private static final int OPENER_WINDOW = 40;
        private static final int CAMP_MAX = 2;
        private static final int SPOT_SCAN_GAP = 5;
        private static final float SPOT_DANGER = 8.0F;
        private static final int WORKING = 0;
        private static final int PLACED = 1;
        private static final int REGROUP_TICKS = 300;
        private static final double REGROUP_RANGE = 64.0;
        private static final int BOX_AIM_TIMEOUT = 10;
        private static final float RETREAT_HEALTH = 6.0F;
        private static final int POP_STREAK = 3;
        private static final int POP_STREAK_GAP = 600;
        private static final int POP_RUN = 200;
        private static final double BLAST_WATCH = 7.0;
        private static final double BELOW_DROP = 3.0;
        private static final double BELOW_REACH = 8.0;
        private static final double DIG_DEEPEST = 6.0;
        private static final int BELOW_SETTLE = 20;
        private static final int DIG_TIMEOUT = 80;
        private static final int DIG_WALK = 40;
        private static final int DIG_MAX = 2;
        private static final int DIG_GAP = 100;
        private static final int DIG_DOWN_TICKS = 50;
        private static final int DIG_BASE_TICKS = 25;
        private static final float LEVEL_MIN_DAMAGE = 2.5F;













        private final MinecraftClient mc = MinecraftClient.getInstance();
        private final BotBody body = new BotBody();
        private final BotKit kit = new BotKit();
        private final RivalBook book = new RivalBook();
        private final BotPause pause = new BotPause();
        private final AirTrack air = new AirTrack();
        private PlayerEntity challenger;
        private int challengerSince;
        private int attackedBy = -1;
        private int attackedAt = -1000;
        private double closest;
        private int closerAt;
        private StandPicker.Spot standing;
        private int standScanAt;
        private int defuseAt = -1000;
        private int retreatAt = -1000;
        private Boolean crystalWasOn;
        private Boolean anchorWasOn;
        private Boolean totemWasOn;
        private int popStreak;
        private boolean poppedOut;
        private BlockPos digAnchor;
        private boolean digPlaced;
        private boolean digAnnounced;
        private int digGuards;
        private int digUntil;
        private int digWalkUntil;
        private int digBlasts;
        private int digAfter;
        private int belowSince = -1;
        private int stepDigAfter;
        private int baseDigAfter;
        private int diggingAt = -100;
        private boolean eating;
        private boolean needsGapple;
        private boolean mending;
        private BlockPos boxingAt;
        private int boxingUntil;
        private int tick;
        private PlayerEntity fought;
        private CrystalBot.Stance stance = CrystalBot.Stance.HOLD;
        private int runUntil;
        private int ownPopAt = -1000;
        private CrystalBot.Throw throwing;
        private Rotation throwLook;
        private Vec3d throwSpot;
        private double throwAway;
        private int throwUntil;
        private int pearlAt = -1000;
        private int searchAfter;
        private int theirPearl = -1;
        private int followedPearl = -1;
        private boolean launching;
        private int launchUntil;
        private int nextLaunch;
        private int launchedAt = -1;
        private double launchY;
        private double launchPeak;
        private int shieldAt = -1000;
        private BlockPos boxAiming;
        private int boxAimTicks;
        private BlockPos boxSkipped;
        private int boxSkippedUntil;
        private int followUntil;
        private float selfCapNow;
        private boolean followLaid = true;
        private BlockPos blocking;
        private int spotScanAt;
        private int cityFails;
        private int openerArm = -1;
        private double openerReach;
        private int openerAt;
        private float openerHealth;
        private int openerPops;
        private boolean cityStarted;
        private int breachAfter;
        private float lastTheirHealth;
        private int hurtAt;
        private int progressAt;
        private int theirPopAt = -1;
        private int holeSince = -1;
        private boolean lowSpell;
        private boolean pearledInSpell;
        private boolean crystalWasPrecise;
        private boolean anchorWasPrecise;
        private Boolean cityWasPrecise;


            void onEnable() {
            this.body.forget();
            this.eating = this.mending = this.launching = this.cityStarted = this.needsGapple = false;
            this.boxingAt = null;
            this.fought = null;
            this.throwing = null;
            this.tick = 0;
            this.runUntil = 0;
            this.nextLaunch = this.followUntil = this.boxSkippedUntil = 0;
            this.launchedAt = -1;
            this.ownPopAt = this.pearlAt = this.shieldAt = -1000;
            this.searchAfter = this.breachAfter = this.spotScanAt = this.standScanAt = this.stepDigAfter = this.baseDigAfter = 0;
            this.defuseAt = this.attackedAt = this.retreatAt = -1000;
            this.attackedBy = -1;
            this.challenger = null;
            this.standing = null;
            this.air.forget();
            this.pause.reset();
            this.crystalWasOn = this.anchorWasOn = this.totemWasOn = null;
            this.popStreak = 0;
            this.forgetDig();
        }

            void onDisable() {
            this.body.release(this.mc);
            this.body.forget();
            CombatMacroLock.release(PvpBot.this);
            this.restoreAuras();
            AutoCity city = Modules.get().get(AutoCity.class);
            if (this.cityStarted && city != null && city.isActive()) {
                city.toggle();
            }

            this.cityStarted = false;
            this.book.save(true);
        }
        void onPacketApplied(net.minecraft.network.packet.Packet<?> incoming) {
            ClientPlayerEntity player = this.mc.player;
            if (player != null && this.mc.world != null) {
                if (incoming instanceof EntityStatusS2CPacket status && status.getStatus() == 35) {
                    if (status.getEntity(this.mc.world) == player) {
                        this.popStreak = this.tick - this.ownPopAt <= 600 ? this.popStreak + 1 : 1;
                        this.ownPopAt = this.tick;
                    } else if (this.fought != null && status.getEntity(this.mc.world) == this.fought) {
                        this.theirPopAt = this.tick;
                        this.openerPops++;
                    }
                }
            }
        }
        void onPacketReceive(net.minecraft.network.packet.Packet<?> incoming) {
            ClientPlayerEntity player = this.mc.player;
            if (player != null) {
                if (incoming instanceof PlayerPositionLookS2CPacket moved) {
                    Vec3d to = moved.comp_3228().comp_3148();
                    Vec3d from = player.getEntityPos();
                    Set<PositionFlag> relative = moved.comp_3229();
                    this.pause
                        .moved(
                            new Vec3d(
                                relative.contains(PositionFlag.X) ? from.x + to.x : to.x,
                                relative.contains(PositionFlag.Y) ? from.y + to.y : to.y,
                                relative.contains(PositionFlag.Z) ? from.z + to.z : to.z
                            ),
                            this.tick - this.pearlAt
                        );
                } else if (incoming instanceof WorldTimeUpdateS2CPacket time) {
                    this.pause.time(time.time());
                } else if (incoming instanceof ExplosionS2CPacket blast) {
                    this.air.blast(blast.comp_2883());
                } else if (incoming instanceof EntityDamageS2CPacket hurt && hurt.comp_1267() == player.getId() && hurt.comp_1269() >= 0) {
                    this.attackedBy = hurt.comp_1269();
                    this.attackedAt = this.tick;
                }
            }
        }

        void tick() {
            this.tick++;
            ClientPlayerEntity player = this.mc.player;
            ClientWorld level = this.mc.world;
            this.body.release(this.mc);
            if (player != null && level != null && MeleeAttacks.canAct(this.mc) && !player.isDead()) {
                CombatMacroLock.release(PvpBot.this);
                this.keepTotem();
                this.body.stayGrounded(blastNear(level, player));
                if (cbLearn.get()) {
                    this.book.save(false);
                }

                BotPause.State state = this.pause.tick(this.mc, player);
                if (state == BotPause.State.STOP) {
                    ModuleChat.send(PvpBot.this, ModuleChat.body().danger("The server keeps pulling us back").text(", stopping."));
                    PvpBot.this.toggle();
                } else if (state != BotPause.State.RUN) {
                    this.throwing = null;
                    this.launching = this.eating = false;
                    if (state == BotPause.State.HOLD) {
                        CombatMacroLock.take(PvpBot.this);
                    }
                } else {
                    boolean regrouping = this.needsGapple || this.eating || this.tick - this.retreatAt < 300;
                    PlayerEntity target = this.choose(level, player, this.body.pick(this.mc, player, cbRange.get().floatValue(), regrouping ? 64.0 : cbRange.get().floatValue() + 8.0));
                    if (target != this.fought) {
                        this.newFight(target);
                    }

                    boolean low = player.getHealth() <= this.eatAt() && player.getAbsorptionAmount() < 4.0F;
                    if (player.getHealth() > this.eatAt() + 4.0F || player.getAbsorptionAmount() >= 4.0F) {
                        this.needsGapple = false;
                    }

                    if (target == null) {
                        this.launching = false;
                        this.throwing = null;
                        CombatMacroLock.release(PvpBot.this);
                        if ((low || this.needsGapple || this.eating && player.isUsingItem()) && this.hands() && this.body.use(this.mc, player, GAPPLE)) {
                            this.eating = true;
                        } else {
                            this.eating = false;
                            if (!cbRefill.get() || !this.kit.refill(this.mc, player, cbAnchors.get())) {
                                if (!this.mendIdle(player)) {
                                    this.mending = false;
                                }
                            }
                        }
                    } else {
                        RivalBook.Rival rival = cbLearn.get() ? this.book.of(target.getUuid()) : null;
                        this.watch(level, target, rival);
                        if (feetY(player) < MathHelper.floor(target.getY() + 0.01)) {
                            this.body.stayGrounded(true);
                        }

                        this.air.note(target, this.tick, rival);
                        Combo.prefer(player, target);
                        Combo.flight(player, target, ahead -> this.air.lead(ahead, this.tick));
                        this.runAuras(level);
                        CrystalBot.Stance was = this.stance;
                        this.stance = this.stance(level, player, target, rival);
                        if (this.stance == CrystalBot.Stance.RUN && was != CrystalBot.Stance.RUN) {
                            ModuleChat.send(PvpBot.this,
                                this.poppedOut
                                    ? ModuleChat.body().warn("3 totems popped").text(", getting away.")
                                    : ModuleChat.body().warn("Losing").text(", getting away.")
                            );
                        }

                        this.poppedOut = false;
                        this.steer(player, target, rival);
                        double distance = player.distanceTo(target);
                        if (distance < this.closest - 0.5) {
                            this.closest = distance;
                            this.closerAt = this.tick;
                        }

                        if (this.throwing == null || !this.keepThrowing(player, target)) {
                            if (this.stance != CrystalBot.Stance.RUN || !this.getAway(level, player, target)) {
                                if (!this.getDown(level, player, target)) {
                                    if (!cbGuardAnchors.get() || !this.defuse(level, player) && !this.guard(level, player, target)) {
                                        if (!this.launching || !this.launch(player, target)) {
                                            if (this.followLaid || this.tick > this.followUntil || !this.followUp(level, player, target)) {
                                                boolean punish = target.isUsingItem()
                                                    && target.getActiveItem().contains(DataComponentTypes.FOOD)
                                                    && totems(player) >= 1
                                                    && player.getHealth() > 8.0F;
                                                if (low && !punish) {
                                                    this.needsGapple = true;
                                                }

                                                if (this.needsGapple || this.eating && player.isUsingItem()) {
                                                    if (distance >= 8.0) {
                                                        if (BotBody.hotbarSlot(player, GAPPLE) >= 0) {
                                                            if (this.hands() && this.body.use(this.mc, player, GAPPLE)) {
                                                                this.eating = true;
                                                            }

                                                            this.body.face(this.mc, player, target, 1.0F);
                                                            this.body.backOff(this.mc, player);
                                                            return;
                                                        }
                                                    } else if (this.critical(player) && BotBody.hotbarSlot(player, GAPPLE) >= 0) {
                                                        this.eating = false;
                                                        this.retreatAt = this.tick;
                                                        if (this.pearlAway(level, player, target)) {
                                                            return;
                                                        }

                                                        this.body.flee(this.mc, player, target);
                                                        return;
                                                    }
                                                }

                                                this.eating = false;
                                                if (this.cover(level, player, target, distance)) {
                                                    this.body.face(this.mc, player, target, 1.0F);
                                                } else if (this.stance == CrystalBot.Stance.GUARD && this.closeSpot(level, player, target)) {
                                                    this.body.face(this.mc, player, target, 1.0F);
                                                } else if (!cbBreach.get() || !this.breakHole(level, player, target, rival)) {
                                                    if (!cbMendArmor.get() || !(distance >= 12.0) || !armorLow(player) || !this.hands() || !this.throwXp(player)
                                                        )
                                                     {
                                                        this.mending = false;
                                                        if (!cbChase.get() || !this.chasePearl(level, player, target, rival)) {
                                                            boolean calm = distance >= 8.0
                                                                || BotBody.hotbarSlot(player, stack -> stack.isOf(Items.END_CRYSTAL)) < 0;
                                                            if (cbRefill.get()
                                                                && calm
                                                                && this.kit.needed(player, cbAnchors.get())
                                                                && this.hands()
                                                                && this.kit.refill(this.mc, player, cbAnchors.get())) {
                                                                this.body.face(this.mc, player, target, 1.0F);
                                                            } else if (!this.finish(player, target)) {
                                                                if (!cbLaunches.get() || !this.startLaunch(player, target, rival)) {
                                                                    if (!this.digDown(level, player, target, distance)
                                                                        && !this.digBase(level, player, target, distance)) {
                                                                        CombatMacroLock.release(PvpBot.this);
                                                                        handBack(player);
                                                                        this.body.face(this.mc, player, target, 1.0F);
                                                                        if (!surrounded(level, player)) {
                                                                            if (!this.stayLow(level, player, target, distance)) {
                                                                                if (this.tick >= this.standScanAt) {
                                                                                    this.standScanAt = this.tick + 10;
                                                                                    this.standing = StandPicker.pick(
                                                                                        level, player, target, 2.4, 3.2, 4.0, this.stance.cover
                                                                                    );
                                                                                }

                                                                                if (this.standing == null
                                                                                    || this.body.toward(this.mc, player, this.standing.center())) {
                                                                                    this.standing = null;
                                                                                    this.body
                                                                                        .keepDistance(this.mc, player, target, 2.4, 3.2, 4.0, cbDance.get());
                                                                                }
                                                                            }
                                                                        }
                                                                    } else {
                                                                        this.body.face(this.mc, player, target, 1.0F);
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                this.body.forget();
                CombatMacroLock.release(PvpBot.this);
                this.throwing = null;
                this.launching = false;
            }
        }

        private PlayerEntity choose(ClientWorld level, ClientPlayerEntity player, PlayerEntity kept) {
            PlayerEntity best = null;
            double bestWorth = Double.NEGATIVE_INFINITY;

            for (PlayerEntity other : enemies(level, player, cbRange.get().floatValue())) {
                double worth = this.worth(player, other);
                if (worth > bestWorth) {
                    best = other;
                    bestWorth = worth;
                }
            }

            if (kept == null || !kept.isAlive() || this.fought == null) {
                this.challenger = null;
                if (best != null) {
                    this.body.hold(best);
                }

                return best;
            } else if (best != null && best != kept) {
                boolean close = player.distanceTo(kept) <= 6.0;
                if (bestWorth < this.worth(player, kept) + (close ? 8.0 : 2.0)) {
                    this.challenger = null;
                    return kept;
                } else if (best != this.challenger) {
                    this.challenger = best;
                    this.challengerSince = this.tick;
                    return kept;
                } else if (this.tick - this.challengerSince < (close ? 20 : 6)) {
                    return kept;
                } else {
                    this.challenger = null;
                    this.body.hold(best);
                    return best;
                }
            } else {
                this.challenger = null;
                return kept;
            }
        }

        private double worth(ClientPlayerEntity player, PlayerEntity other) {
            double distance = player.distanceTo(other);
            double near = distance <= 6.0 ? 1.0 : (distance >= 10.0 ? 0.0 : (10.0 - distance) / 4.0);
            double worth = 4.0 * near - 0.2 * distance + (20.0F - Math.min(20.0F, CrystalDamage.health(other))) / 5.0;
            if (!other.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING) && !other.getMainHandStack().isOf(Items.TOTEM_OF_UNDYING)) {
                worth++;
            }

            if (armorLow(other)) {
                worth++;
            }

            if (other.getId() == this.attackedBy && this.tick - this.attackedAt <= 60 && distance <= 4.5) {
                worth += 4.0;
            }

            return worth;
        }

        private boolean finish(ClientPlayerEntity player, PlayerEntity target) {
            if (this.pause.slowServer() || target.hurtTime > 0 || reach(player, target) > 2.95 || CrystalDamage.health(target) > 3.0F) {
                return false;
            } else if (!MeleeAttacks.isMeleeWeapon(player.getMainHandStack()) || MeleeAttacks.charge(player) < 0.9F) {
                return false;
            } else if (!this.hands()) {
                return true;
            } else {
                this.body.face(this.mc, player, target, 1.0F);
                this.strike(player, target);
                return true;
            }
        }

        private void newFight(PlayerEntity target) {
            if (this.fought != null && this.lowSpell && this.pearledInSpell && cbLearn.get()) {
                this.book.of(this.fought.getUuid()).lowSpell(true);
            }

            this.fought = target;
            this.launching = false;
            this.launchedAt = this.theirPopAt = this.holeSince = -1;
            this.lowSpell = this.pearledInSpell = false;
            this.theirPearl = this.followedPearl = -1;
            this.openerArm = -1;
            this.closest = Double.MAX_VALUE;
            this.closerAt = this.tick;
            this.standing = null;
            this.followLaid = true;
            this.blocking = null;
            this.cityFails = 0;
            this.air.forget();
            this.forgetDig();
            this.progressAt = this.hurtAt = this.tick;
            this.lastTheirHealth = target == null ? 0.0F : CrystalDamage.health(target);
            if (target != null) {
                ModuleChat.send(PvpBot.this, ModuleChat.body().text("Fighting ").name(target.getName().getString()).text("."));
                if (cbLearn.get()) {
                    this.book.of(target.getUuid()).fought();
                }
            } else {
                ModuleChat.send(PvpBot.this, ModuleChat.body().text("No enemy in range, waiting."));
            }
        }

        private CrystalBot.Stance stance(ClientWorld level, ClientPlayerEntity player, PlayerEntity target, RivalBook.Rival rival) {
            int totems = totems(player);
            float health = player.getHealth() + player.getAbsorptionAmount();
            float risk = worstThreat(level, player, this.digAnchor) / Math.max(1.0F, health);
            int near = enemiesWithin(level, player, 8.0);
            boolean run = totems == 0 && near >= 2;
            if (run) {
                this.runUntil = Math.max(this.runUntil, this.tick + 40);
            }

            if (this.popStreak >= 3) {
                this.popStreak = 0;
                this.poppedOut = true;
                this.runUntil = this.tick + 200;
            }

            if (this.tick < this.runUntil) {
                return CrystalBot.Stance.RUN;
            } else if (this.tick - this.ownPopAt <= 40) {
                return CrystalBot.Stance.GUARD;
            } else if (this.finishing(target, rival)) {
                return CrystalBot.Stance.PRESS;
            } else {
                boolean guard = health <= this.retreatAt() + 2.0F || totems <= 1 || risk >= 0.35F;
                return guard && health <= 8.0F ? CrystalBot.Stance.GUARD : CrystalBot.Stance.PRESS;
            }
        }

        private boolean finishing(PlayerEntity target, RivalBook.Rival rival) {
            if (this.theirPopAt >= 0 && !target.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)) {
                int window = rival == null ? 8 : MathHelper.clamp(rival.retotemWindow(8), 3, 30);
                return this.tick - this.theirPopAt <= window;
            } else {
                return false;
            }
        }

        private void steer(ClientPlayerEntity player, PlayerEntity target, RivalBook.Rival rival) {
            float shift = 2.0F;
            float health = player.getHealth() + player.getAbsorptionAmount();
            float room = health - (player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING) ? 1.0F : 4.0F);
            float selfCap = Math.max(0.5F, Math.min(this.stance.selfCap + shift, room));
            this.selfCapNow = selfCap;
            float min = this.finishing(target, rival) ? 2.0F : this.stance.minDamage;
            if (feetY(player) >= MathHelper.floor(target.getY() + 0.01) && !Combo.inHole(target)) {
                min = Math.min(min, 2.5F);
            }

            CrystalAura.PreciseEngine crystal = CrystalAura.engine();
            if (crystal != null) {
                crystal.steer(player, min, selfCap);
                crystal.crystalsFrom(player, feetY(player) + 1);
                crystal.fullSpeed(player);
                crystal.buildEagerly(player);
            }

            AnchorAura.AnchorEngine anchor = AnchorAura.engine();
            if (anchor != null) {
                anchor.steer(player, this.finishing(target, rival) ? 2.0F : this.stance.anchorMin, Math.min(selfCap, 11.0F));
            }
        }

        private float eatAt() {
            return cbEatBelow.get().floatValue() - 2.0F;
        }

        private float retreatAt() {
            return 4.0F;
        }

        private boolean critical(ClientPlayerEntity player) {
            return player.getHealth() + player.getAbsorptionAmount() <= this.retreatAt() && !player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING);
        }

        private static int totems(ClientPlayerEntity player) {
            int count = player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING) ? 1 : 0;
            PlayerInventory inventory = player.getInventory();

            for (int i = 0; i < 36; i++) {
                if (inventory.getStack(i).isOf(Items.TOTEM_OF_UNDYING)) {
                    count += inventory.getStack(i).getCount();
                }
            }

            return count;
        }

        private static float worstThreat(ClientWorld level, ClientPlayerEntity player, BlockPos ours) {
            List<PlayerEntity> enemies = enemies(level, player, 16.0);
            float worst = 0.0F;

            for (EndCrystalEntity crystal : level.getNonSpectatingEntities(EndCrystalEntity.class, player.getBoundingBox().expand(12.0))) {
                Vec3d center = crystal.getEntityPos();
                float us = CrystalDamage.estimate(center, player);
                if (us > worst && worthIt(enemies, crystal.getBoundingBox(), center, us, 4.0, 6.0F, null)) {
                    worst = us;
                }
            }

            BlockPos feet = player.getBlockPos();

            for (BlockPos pos : BlockPos.iterate(feet.add(-5, -2, -5), feet.add(5, 3, 5))) {
                BlockState state = level.getBlockState(pos);
                if (state.isOf(Blocks.RESPAWN_ANCHOR) && state.get(RespawnAnchorBlock.CHARGES) > 0 && !pos.equals(ours)) {
                    BlockPos anchor = pos.toImmutable();
                    Vec3d center = Vec3d.ofCenter(anchor);
                    float us = CrystalDamage.estimate(center, player, 5.0F, anchor);
                    if (us > worst && worthIt(enemies, new Box(anchor), center, us, 5.5, 5.0F, anchor)) {
                        worst = us;
                    }
                }
            }

            return worst;
        }

        private static boolean worthIt(List<PlayerEntity> enemies, Box source, Vec3d center, float us, double reach, float power, BlockPos ignored) {
            for (PlayerEntity enemy : enemies) {
                Vec3d eye = enemy.getEyePos();
                if (!(eye.squaredDistanceTo(TargetingUtils.closestPoint(eye, source)) > reach * reach)
                    && CrystalDamage.estimate(center, enemy, power, ignored) < us) {
                    return true;
                }
            }

            return false;
        }

        private static int enemiesWithin(ClientWorld level, ClientPlayerEntity player, double reach) {
            int count = 0;

            for (PlayerEntity other : level.getPlayers()) {
                if (other != player && other.isAlive() && MeleeAttacks.isEnemy(player, other) && other.distanceTo(player) <= reach) {
                    count++;
                }
            }

            return count;
        }

        private static List<PlayerEntity> enemies(ClientWorld level, ClientPlayerEntity player, double reach) {
            List<PlayerEntity> enemies = new ArrayList<>();

            for (PlayerEntity other : level.getPlayers()) {
                if (other != player && other.isAlive() && MeleeAttacks.isEnemy(player, other) && other.distanceTo(player) <= reach) {
                    enemies.add(other);
                }
            }

            return enemies;
        }

        /** Turn crystal-aura++ (and bombaura++ unless in the Nether) on with their precise engines, remembering how they were. */
        private void runAuras(ClientWorld level) {
            CrystalAura crystal = Modules.get().get(CrystalAura.class);
            if (crystal != null && (!crystal.isActive() || !crystal.precise())) {
                if (this.crystalWasOn == null) {
                    this.crystalWasOn = crystal.isActive();
                    this.crystalWasPrecise = crystal.precise();
                }

                crystal.usePrecise();
                if (!crystal.isActive()) crystal.toggle();
            }

            AnchorAura anchor = Modules.get().get(AnchorAura.class);
            boolean wantAnchors = cbAnchors.get() && level.getRegistryKey() != World.NETHER;
            if (anchor != null && wantAnchors && (!anchor.isActive() || !anchor.precise())) {
                if (this.anchorWasOn == null) {
                    this.anchorWasOn = anchor.isActive();
                    this.anchorWasPrecise = anchor.precise();
                }

                anchor.usePrecise();
                if (!anchor.isActive()) anchor.toggle();
            }
        }

        /** Meteor's Auto Totem stands in for the old inventory-totem module. */
        private void keepTotem() {
            AutoTotem totem = Modules.get().get(AutoTotem.class);
            if (totem != null && !totem.isActive()) {
                if (this.totemWasOn == null) {
                    this.totemWasOn = false;
                }

                totem.toggle();
            }
        }

        private void restoreAuras() {
            CrystalAura crystal = Modules.get().get(CrystalAura.class);
            if (crystal != null && this.crystalWasOn != null) {
                if (!this.crystalWasPrecise) crystal.useClassic();
                if (!this.crystalWasOn && crystal.isActive()) crystal.toggle();
            }

            AnchorAura anchor = Modules.get().get(AnchorAura.class);
            if (anchor != null && this.anchorWasOn != null) {
                if (!this.anchorWasPrecise) anchor.useClassic();
                if (!this.anchorWasOn && anchor.isActive()) anchor.toggle();
            }

            AutoTotem totem = Modules.get().get(AutoTotem.class);
            if (totem != null && Boolean.FALSE.equals(this.totemWasOn) && totem.isActive()) {
                totem.toggle();
            }

            AutoCity city = Modules.get().get(AutoCity.class);
            if (city != null && this.cityWasPrecise != null) {
                if (!this.cityWasPrecise) city.useClassic();
                this.cityWasPrecise = null;
            }

            this.crystalWasOn = this.anchorWasOn = this.totemWasOn = null;
        }

        private static boolean blastNear(ClientWorld level, ClientPlayerEntity player) {
            for (EndCrystalEntity crystal : level.getNonSpectatingEntities(EndCrystalEntity.class, player.getBoundingBox().expand(7.0))) {
                if (CrystalDamage.estimate(crystal.getEntityPos(), player) >= 1.0F) {
                    return true;
                }
            }

            BlockPos feet = player.getBlockPos();
            int reach = (int)Math.ceil(7.0);

            for (BlockPos pos : BlockPos.iterate(feet.add(-reach, -2, -reach), feet.add(reach, 3, reach))) {
                BlockState state = level.getBlockState(pos);
                if (state.isOf(Blocks.RESPAWN_ANCHOR) && state.get(RespawnAnchorBlock.CHARGES) > 0 && Vec3d.ofCenter(pos).distanceTo(player.getEntityPos()) <= 7.0) {
                    return true;
                }
            }

            return false;
        }

        private static void handBack(ClientPlayerEntity player) {
            ItemStack main = player.getMainHandStack();
            if (!main.isOf(Items.END_CRYSTAL)
                && !main.isOf(Items.OBSIDIAN)
                && !main.isOf(Items.RESPAWN_ANCHOR)
                && !main.isOf(Items.GLOWSTONE)
                && !Crystals.isCombatItem(main)) {
                int slot = BotBody.hotbarSlot(player, stack -> stack.isOf(Items.END_CRYSTAL));
                if (slot < 0) {
                    slot = BotBody.hotbarSlot(player, MeleeAttacks::isMeleeWeapon);
                }

                if (slot >= 0) {
                    player.getInventory().setSelectedSlot(slot);
                }
            }
        }

        private boolean hands() {
            CombatMacroLock.take(PvpBot.this);
            return !MeleeAttacks.actedThisTick(this.mc.player);
        }

        private void watch(ClientWorld level, PlayerEntity target, RivalBook.Rival rival) {
            float theirs = CrystalDamage.health(target);
            if (theirs < this.lastTheirHealth - 0.5F) {
                this.hurtAt = this.tick;
            }

            if (theirs < this.lastTheirHealth - 0.5F || !Combo.inHole(target)) {
                this.progressAt = this.tick;
            }

            this.lastTheirHealth = theirs;
            if (this.openerArm >= 0 && this.tick - this.openerAt >= 40) {
                float taken = this.openerHealth - theirs + 10.0F * this.openerPops;
                if (rival != null) {
                    rival.opened(this.openerArm, this.openerReach, MathHelper.clamp(taken / 12.0F, 0.0F, 1.5F));
                }

                this.openerArm = -1;
            }

            if (this.launchedAt >= 0) {
                this.launchPeak = Math.max(this.launchPeak, target.getY() - this.launchY);
                if (this.tick - this.launchedAt >= 8) {
                    if (rival != null) {
                        rival.launched(this.launchPeak >= 0.3);
                    }

                    this.launchedAt = -1;
                }
            }

            if (this.theirPopAt >= 0 && rival != null) {
                if (target.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)) {
                    rival.retotemed(this.tick - this.theirPopAt);
                    this.theirPopAt = -1;
                } else if (this.tick - this.theirPopAt > 100) {
                    rival.retotemed(100);
                    this.theirPopAt = -1;
                }
            } else if (this.theirPopAt >= 0 && this.tick - this.theirPopAt > 100) {
                this.theirPopAt = -1;
            }

            if (Combo.inHole(target)) {
                if (this.holeSince < 0) {
                    this.holeSince = this.tick;
                }
            } else if (this.holeSince >= 0) {
                if (rival != null) {
                    rival.leftHole(Math.min(600, this.tick - this.holeSince));
                }

                this.holeSince = -1;
            }

            if (!this.lowSpell && theirs <= 8.0F) {
                this.lowSpell = true;
                this.pearledInSpell = false;
            } else if (this.lowSpell && theirs > 12.0F) {
                if (rival != null) {
                    rival.lowSpell(this.pearledInSpell);
                }

                this.lowSpell = false;
            }

            for (EnderPearlEntity pearl : level.getNonSpectatingEntities(EnderPearlEntity.class, target.getBoundingBox().expand(4.0))) {
                if (pearl.getOwner() == target && pearl.age <= 2 && pearl.getId() != this.followedPearl) {
                    if (this.lowSpell) {
                        this.pearledInSpell = true;
                    }

                    this.theirPearl = pearl.getId();
                }
            }
        }

        private boolean getAway(ClientWorld level, ClientPlayerEntity player, PlayerEntity target) {
            if (player.distanceTo(target) < 12.0 && this.pearlAway(level, player, target)) {
                return true;
            } else if (player.distanceTo(target) >= 16.0 && player.getHealth() <= this.eatAt() + 4.0F && this.hands() && this.body.use(this.mc, player, GAPPLE)) {
                this.eating = true;
                return true;
            } else {
                this.body.flee(this.mc, player, target);
                return true;
            }
        }

        private boolean pearlAway(ClientWorld level, ClientPlayerEntity player, PlayerEntity target) {
            if (cbEscape.get() && this.pearlReady(player) && this.tick >= this.searchAfter) {
                List<PlayerEntity> enemies = enemies(level, player, 48.0);
                Rotation look = PearlFlight.escape(player, enemies, 20.0);
                this.throwAway = 16.0;
                if (look == null) {
                    look = PearlFlight.escape(player, enemies, 12.0);
                    this.throwAway = 12.0;
                }

                if (look == null) {
                    this.searchAfter = this.tick + 10;
                    return false;
                } else {
                    this.startThrow(CrystalBot.Throw.ESCAPE, look, null);
                    return this.keepThrowing(player, target);
                }
            } else {
                return false;
            }
        }

        private boolean pearlReady(ClientPlayerEntity player) {
            return this.tick - this.pearlAt >= 30
                && BotBody.hotbarSlot(player, PEARL) >= 0
                && !player.getItemCooldownManager().isCoolingDown(new ItemStack(Items.ENDER_PEARL))
                && (player.getHealth() + player.getAbsorptionAmount() > 6.0F || player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING));
        }

        private void startThrow(CrystalBot.Throw kind, Rotation look, Vec3d spot) {
            this.throwing = kind;
            this.throwLook = look;
            this.throwSpot = spot;
            this.throwUntil = this.tick + 14;
        }

        private boolean keepThrowing(ClientPlayerEntity player, PlayerEntity target) {
            if (this.tick > this.throwUntil || !this.pearlReady(player)) {
                this.throwing = null;
                this.pearlAt = this.tick - 15;
                return false;
            } else if (!this.hands()) {
                return true;
            } else {
                Aim.turn(this.mc, this.throwLook.yaw(), this.throwLook.pitch(), 27.0F);
                int slot = BotBody.hotbarSlot(player, PEARL);
                if (player.getInventory().getSelectedSlot() != slot) {
                    player.getInventory().setSelectedSlot(slot);
                    return true;
                } else if (!ServerRotation.desynced() && !player.isUsingItem() && MeleeAttacks.handsFree(this.mc, player)) {
                    if (player.isOnGround() && !(player.getMovement().horizontalLengthSquared() > 1.0E-4)) {
                        float yaw = player.getYaw();
                        float pitch = player.getPitch();
                        Rotation sent = ServerRotation.commit(player);
                        if (!(Math.abs(MathHelper.wrapDegrees(sent.yaw() - yaw)) > 0.01F) && !(Math.abs(sent.pitch() - pitch) > 0.01F)) {
                            boolean good = this.throwing == CrystalBot.Throw.ESCAPE
                                ? PearlFlight.escapes(player, yaw, pitch, enemies(this.mc.world, player, 48.0), this.throwAway)
                                : PearlFlight.reaches(player, yaw, pitch, this.throwSpot, 0.0, 3.0);
                            if (!good) {
                                return true;
                            } else {
                                if (this.mc.interactionManager.interactItem(player, Hand.MAIN_HAND).isAccepted()) {
                                    player.swingHand(Hand.MAIN_HAND);
                                    MeleeAttacks.claimTick(this.mc);
                                    this.pearlAt = this.tick;
                                    if (this.throwing == CrystalBot.Throw.ESCAPE) {
                                        ModuleChat.send(PvpBot.this, ModuleChat.body().warn("Pearled away").text("."));
                                    } else {
                                        ModuleChat.send(PvpBot.this, ModuleChat.body().text("Pearled after ").name(target.getName().getString()).text("."));
                                    }
                                }

                                this.throwing = null;
                                return true;
                            }
                        } else {
                            return true;
                        }
                    } else {
                        return true;
                    }
                } else {
                    return true;
                }
            }
        }

        private boolean chasePearl(ClientWorld level, ClientPlayerEntity player, PlayerEntity target, RivalBook.Rival rival) {
            if ((this.stance == CrystalBot.Stance.PRESS || this.stance == CrystalBot.Stance.HOLD) && this.pearlReady(player)) {
                float health = player.getHealth() + player.getAbsorptionAmount();
                if (health < 6.0F) {
                    return false;
                } else {
                    int pearls = count(player, PEARL);
                    boolean following = this.theirPearl >= 0;
                    boolean keepOne = totems(player) == 0 && player.getHealth() <= 12.0F
                        || !following && rival != null && rival.pearlsWhenLow() && CrystalDamage.health(target) <= 8.0F;
                    if (pearls <= (keepOne ? 1 : 0)) {
                        return false;
                    } else {
                        Vec3d spot = null;
                        if (following) {
                            this.followedPearl = this.theirPearl;
                            this.theirPearl = -1;
                            if (level.getEntityById(this.followedPearl) instanceof EnderPearlEntity pearl) {
                                PearlFlight.Landing landing = PearlFlight.fly(level, pearl, pearl.getEntityPos(), pearl.getVelocity());
                                if (landing != null && landing.at().distanceTo(player.getEntityPos()) > 8.0) {
                                    spot = landing.at();
                                }
                            }
                        }

                        double distance = player.distanceTo(target);
                        if (spot == null && distance <= cbRange.get().floatValue() + 8.0) {
                            Vec3d away = target.getEntityPos().subtract(player.getEntityPos()).multiply(1.0, 0.0, 1.0).normalize();
                            Vec3d motion = target.getEntityPos().subtract(target.lastX, target.lastY, target.lastZ);
                            boolean running = distance >= 12.0 && motion.x * away.x + motion.z * away.z > 0.12;
                            BlockPos under = target.getBlockPos().down();
                            boolean standing = !level.getBlockState(under).getCollisionShape(level, under).isEmpty();
                            boolean above = distance >= 3.0 && target.getY() - player.getY() >= 3.0 && standing;
                            boolean below = distance >= 4.0 && player.getY() - target.getY() >= 4.0 && standing;
                            boolean stuck = distance > 6.0 && this.tick - this.closerAt > 60;
                            if (running || above || below || stuck) {
                                spot = target.getEntityPos().add(motion.multiply(1.0, 0.0, 1.0).multiply(PearlFlight.flightTicks(distance)));
                            }

                            if (spot == null && !target.isOnGround() && distance >= 6.0) {
                                AirTrack.Landing down = this.air.landing(this.tick);
                                if (down != null && target.getY() - down.at().y >= 3.0) {
                                    spot = down.at();
                                }
                            }
                        }

                        if (spot != null && this.tick >= this.searchAfter) {
                            Rotation look = PearlFlight.toward(player, spot, 0.8, 3.0);
                            if (look == null) {
                                this.searchAfter = this.tick + 10;
                                return false;
                            } else {
                                this.startThrow(CrystalBot.Throw.CHASE, look, spot);
                                return this.keepThrowing(player, target);
                            }
                        } else {
                            return false;
                        }
                    }
                }
            } else {
                return false;
            }
        }

        private boolean getDown(ClientWorld level, ClientPlayerEntity player, PlayerEntity target) {
            double drop = player.getY() - target.getY();
            double sideways = Math.hypot(target.getX() - player.getX(), target.getZ() - player.getZ());
            if (!(drop < 3.0) && !(sideways > 8.0) && this.stance != CrystalBot.Stance.RUN && !this.critical(player)) {
                if (this.belowSince < 0) {
                    this.belowSince = this.tick;
                }

                if (this.tick - this.belowSince >= 20 && player.isOnGround() && target.isOnGround()) {
                    if (this.digAnchor != null && !level.getBlockState(this.digAnchor).isOf(Blocks.RESPAWN_ANCHOR)) {
                        if (this.digPlaced) {
                            this.digBlasts++;
                            this.digWalkUntil = this.tick + 40;
                        }

                        this.digAnchor = null;
                    }

                    if (this.tick >= this.digWalkUntil && !openDrop(level, player, target)) {
                        boolean blast = drop <= 6.0
                            && this.digBlasts < 2
                            && this.tick >= this.digAfter
                            && cbAnchors.get()
                            && level.getRegistryKey() != World.NETHER
                            && BotBody.hotbarSlot(player, ANCHOR) >= 0
                            && BotBody.hotbarSlot(player, GLOWSTONE) >= 0;
                        return blast && this.blastDown(level, player, target) ? true : this.pearlDown(player, target);
                    } else {
                        this.body.face(this.mc, player, target, 1.0F);
                        this.body.dropToward(this.mc, player, target.getEntityPos());
                        return true;
                    }
                } else {
                    return false;
                }
            } else {
                this.forgetDig();
                return false;
            }
        }

        private boolean blastDown(ClientWorld level, ClientPlayerEntity player, PlayerEntity target) {
            if (this.digAnchor == null) {
                this.digAnchor = digCell(level, player, target);
                if (this.digAnchor == null) {
                    this.digAfter = this.tick + 100;
                    return false;
                }

                this.digPlaced = false;
                this.digGuards = 0;
                this.digUntil = this.tick + 80;
                if (!this.digAnnounced) {
                    ModuleChat.send(PvpBot.this, ModuleChat.body().text("Blasting down to ").name(target.getName().getString()).text("."));
                }

                this.digAnnounced = true;
            }

            if (this.tick > this.digUntil) {
                this.digBlasts = 2;
                this.digAnchor = null;
                return false;
            } else {
                this.body.face(this.mc, player, target, 1.0F);
                BlockState state = level.getBlockState(this.digAnchor);
                if (!state.isOf(Blocks.RESPAWN_ANCHOR)) {
                    AnchorGuard.Spot spot = state.isReplaceable() ? AnchorGuard.supportFor(level, player, player.getEyePos(), this.digAnchor) : null;
                    if (spot == null) {
                        this.digAnchor = null;
                        this.digAfter = this.tick + 100;
                        return false;
                    } else {
                        if (this.placeAt(level, player, spot, BotBody.hotbarSlot(player, ANCHOR)) == 1) {
                            this.digPlaced = true;
                        }

                        return true;
                    }
                } else if (state.get(RespawnAnchorBlock.CHARGES) <= 0) {
                    return this.clickDigAnchor(level, player, BotBody.hotbarSlot(player, GLOWSTONE));
                } else {
                    Vec3d aim = AnchorGuard.anchorAim(level, player, this.digAnchor);
                    if (aim == null) {
                        this.digAnchor = null;
                        return false;
                    } else {
                        int shieldSlot = guardBlockSlot(player);
                        if (this.digGuards < 2 && shieldSlot >= 0) {
                            AnchorGuard.Spot shield = AnchorGuard.find(level, player, this.digAnchor, aim);
                            if (shield != null && !shield.standing()) {
                                if (this.placeAt(level, player, shield, shieldSlot) == 1) {
                                    this.digGuards++;
                                }

                                return true;
                            }
                        }

                        float own = CrystalDamage.estimate(Vec3d.ofCenter(this.digAnchor), player, 5.0F, this.digAnchor);
                        int route = AnchorGuard.detonatorRoute(player.getInventory(), player.getMainHandStack());
                        if (!(own > Math.min(this.selfCapNow, 10.0F)) && !CrystalDamage.endangers(player, own) && route != -1) {
                            return this.clickDigAnchor(level, player, route == -2 ? player.getInventory().getSelectedSlot() : route);
                        } else {
                            this.digBlasts = 2;
                            this.digAnchor = null;
                            return false;
                        }
                    }
                }
            }
        }

        private static BlockPos digCell(ClientWorld level, ClientPlayerEntity player, PlayerEntity target) {
            Vec3d eye = player.getEyePos();
            double reach = player.getBlockInteractionRange() - 0.5;
            BlockPos feet = player.getBlockPos();
            List<BlockPos> cells = new ArrayList<>();

            for (BlockPos cell : BlockPos.iterate(feet.add(-4, -2, -4), feet.add(4, 0, 4))) {
                if (!(eye.distanceTo(Vec3d.ofCenter(cell)) > reach)) {
                    BlockPos under = cell.down();
                    if (level.getBlockState(cell).isReplaceable()
                        && level.getFluidState(cell).isEmpty()
                        && level.getBlockState(under).isSideSolidFullSquare(level, under, Direction.UP)) {
                        Box box = new Box(cell);
                        if (!box.intersects(player.getBoundingBox()) && !box.intersects(target.getBoundingBox())) {
                            cells.add(cell.toImmutable());
                        }
                    }
                }
            }

            cells.sort(Comparator.comparingDouble(cellx -> Vec3d.ofCenter(cellx).squaredDistanceTo(target.getEntityPos())));
            BlockPos fallback = null;

            for (BlockPos cellx : cells.subList(0, Math.min(cells.size(), 8))) {
                if (AnchorGuard.supportFor(level, player, eye, cellx) != null) {
                    if (fallback == null) {
                        fallback = cellx;
                    }

                    Vec3d sight = TargetingUtils.closestPoint(eye, new Box(cellx).contract(0.1));
                    if (AnchorGuard.find(level, player, cellx, sight) != null) {
                        return cellx;
                    }
                }
            }

            return fallback;
        }

        private static boolean openDrop(ClientWorld level, ClientPlayerEntity player, PlayerEntity target) {
            Vec3d way = target.getEntityPos().subtract(player.getEntityPos()).multiply(1.0, 0.0, 1.0);
            if (way.lengthSquared() < 0.25) {
                return false;
            } else {
                Vec3d step = player.getEntityPos().add(way.normalize().multiply(0.8));
                BlockPos column = BlockPos.ofFloored(step.x, player.getY() + 0.1, step.z);
                int floor = MathHelper.floor(target.getY() + 0.01);

                for (BlockPos pos = column; pos.getY() >= floor - 1; pos = pos.down()) {
                    BlockState state = level.getBlockState(pos);
                    if (state.isOf(Blocks.LAVA) || state.isIn(BlockTags.FIRE)) {
                        return false;
                    }

                    if (!state.getCollisionShape(level, pos).isEmpty()) {
                        return pos.getY() < player.getY() - 1.5 && pos.getY() <= floor + 1;
                    }
                }

                return false;
            }
        }

        private boolean clickDigAnchor(ClientWorld level, ClientPlayerEntity player, int slot) {
            if (slot < 0) {
                this.digAnchor = null;
                return false;
            } else if (!this.hands()) {
                return true;
            } else {
                BlockHitResult hit = AnchorGuard.anchorHit(level, player, this.digAnchor);
                if (hit == null) {
                    Vec3d aim = AnchorGuard.anchorAim(level, player, this.digAnchor);
                    if (aim == null) {
                        this.digAnchor = null;
                        return false;
                    } else {
                        ServerRotation.request(RotationUtils.fromTo(player.getEyePos(), aim), 6.0F);
                        return true;
                    }
                } else if (player.getInventory().getSelectedSlot() != slot) {
                    player.getInventory().setSelectedSlot(slot);
                    return true;
                } else {
                    if (MeleeAttacks.handsFree(this.mc, player)) {
                        AnchorGuard.click(this.mc, player, hit);
                    }

                    return true;
                }
            }
        }

        private boolean pearlDown(ClientPlayerEntity player, PlayerEntity target) {
            if (cbChase.get() && this.pearlReady(player) && this.tick >= this.searchAfter) {
                Vec3d spot = target.getEntityPos();
                Rotation look = PearlFlight.toward(player, spot, 0.8, 3.0);
                if (look == null) {
                    this.searchAfter = this.tick + 10;
                    return false;
                } else {
                    this.startThrow(CrystalBot.Throw.CHASE, look, spot);
                    return this.keepThrowing(player, target);
                }
            } else {
                return false;
            }
        }

        private static int feetY(ClientPlayerEntity player) {
            return MathHelper.floor(player.getY() + 0.01);
        }

        private boolean wantsLower(ClientPlayerEntity player, PlayerEntity target, double distance) {
            return this.stance != CrystalBot.Stance.RUN
                && player.isOnGround()
                && target.isOnGround()
                && !Combo.inHole(target)
                && distance <= 5.5
                && feetY(player) == MathHelper.floor(target.getY() + 0.01)
                && !this.justLaunched();
        }

        private boolean justLaunched() {
            return this.launching || this.launchedAt >= 0 || this.tick <= this.followUntil + 20;
        }

        private boolean stayLow(ClientWorld level, ClientPlayerEntity player, PlayerEntity target, double distance) {
            if (this.stance != CrystalBot.Stance.RUN && player.isOnGround() && target.isOnGround() && !Combo.inHole(target) && !(distance > 5.5)) {
                if (feetY(player) < MathHelper.floor(target.getY() + 0.01)) {
                    return true;
                } else if (!this.wantsLower(player, target, distance)) {
                    return false;
                } else {
                    BlockPos step = lowerStep(level, player, target, feetY(player) - 1);
                    if (step == null) {
                        return false;
                    } else {
                        this.body.toward(this.mc, player, Vec3d.ofBottomCenter(step));
                        return true;
                    }
                }
            } else {
                return false;
            }
        }

        private boolean digDown(ClientWorld level, ClientPlayerEntity player, PlayerEntity target, double distance) {
            if (this.wantsLower(player, target, distance) && this.tick >= this.stepDigAfter) {
                if (lowerStep(level, player, target, feetY(player) - 1) != null) {
                    return false;
                } else {
                    BlockPos under = player.getBlockPos().down();
                    BlockState state = level.getBlockState(under);
                    if (BotBody.hotbarSlot(player, OBSIDIAN) < 0 && !Crystals.isBase(state)) {
                        return false;
                    } else {
                        BlockPos landing = under.down();
                        boolean diggable = !state.hasBlockEntity()
                            && digTicks(level, player, under) <= 50
                            && !level.getBlockState(landing).getCollisionShape(level, landing).isEmpty()
                            && !nearLava(level, under);
                        if (diggable && this.mine(level, player, under)) {
                            return true;
                        } else {
                            this.stepDigAfter = this.tick + 100;
                            return false;
                        }
                    }
                }
            } else {
                return false;
            }
        }

        private boolean digBase(ClientWorld level, ClientPlayerEntity player, PlayerEntity target, double distance) {
            int theirs = MathHelper.floor(target.getY() + 0.01);
            if (this.stance != CrystalBot.Stance.RUN
                && player.isOnGround()
                && target.isOnGround()
                && !Combo.inHole(target)
                && !(distance > 5.5)
                && feetY(player) == theirs - 1
                && this.tick >= this.baseDigAfter
                && BotBody.hotbarSlot(player, OBSIDIAN) >= 0
                && !this.justLaunched()) {
                Vec3d eye = player.getEyePos();
                BlockPos theirFeet = target.getBlockPos();
                BlockPos best = null;
                double nearest = Double.MAX_VALUE;

                for (BlockPos pos : BlockPos.iterate(theirFeet.add(-2, -1, -2), theirFeet.add(2, -1, 2))) {
                    BlockState state = level.getBlockState(pos);
                    if (Crystals.isBase(state) && Crystals.canHost(level, pos, null)) {
                        return false;
                    }

                    if ((pos.getX() != theirFeet.getX() || pos.getZ() != theirFeet.getZ())
                        && Math.max(Math.abs(pos.getX() - player.getBlockX()), Math.abs(pos.getZ() - player.getBlockZ())) >= 2
                        && !state.isReplaceable()
                        && !state.hasBlockEntity()
                        && level.isAir(pos.up())) {
                        Vec3d top = Vec3d.ofCenter(pos).add(0.0, 0.5, 0.0);
                        double reach = top.distanceTo(target.getEntityPos());
                        if (!(reach > 2.5)
                            && !(eye.distanceTo(top) > player.getBlockInteractionRange() - 0.5)
                            && digTicks(level, player, pos) <= 25
                            && !(reach >= nearest)) {
                            best = pos.toImmutable();
                            nearest = reach;
                        }
                    }
                }

                if (best != null && this.mine(level, player, best)) {
                    return true;
                } else {
                    this.baseDigAfter = this.tick + 100;
                    return false;
                }
            } else {
                return false;
            }
        }

        private static BlockPos lowerStep(ClientWorld level, ClientPlayerEntity player, PlayerEntity target, int feet) {
            BlockPos here = player.getBlockPos();
            BlockPos best = null;
            double nearest = Double.MAX_VALUE;

            for (BlockPos cell : BlockPos.iterate(here.add(-2, -1, -2), here.add(2, -1, 2))) {
                BlockPos spot = StandPicker.standable(level, cell);
                if (spot != null && spot.getY() == feet && spot.equals(cell)) {
                    Vec3d at = Vec3d.ofBottomCenter(spot);
                    double reach = Math.hypot(at.x - target.getX(), at.z - target.getZ());
                    if (!(reach < 2.4) && !(reach > 4.5) && walkable(level, player.getEntityPos(), at)) {
                        double distance = spot.getSquaredDistance(here);
                        if (distance < nearest) {
                            best = spot.toImmutable();
                            nearest = distance;
                        }
                    }
                }
            }

            return best;
        }

        private static int digTicks(ClientWorld level, ClientPlayerEntity player, BlockPos pos) {
            BlockState state = level.getBlockState(pos);
            float hardness = state.getHardness(level, pos);
            if (hardness < 0.0F) {
                return Integer.MAX_VALUE;
            } else if (hardness == 0.0F) {
                return 1;
            } else {
                int slot = toolSlot(player.getInventory(), state);
                ItemStack tool = slot < 0 ? ItemStack.EMPTY : player.getInventory().getStack(slot);
                float speed = tool.getMiningSpeedMultiplier(state);
                if (speed > 1.0F) {
                    Registry<Enchantment> enchantments = player.getRegistryManager().getOrThrow(RegistryKeys.ENCHANTMENT);
                    int efficiency = enchantments.getOptional(Enchantments.EFFICIENCY).map(holder -> EnchantmentHelper.getLevel(holder, tool)).orElse(0);
                    if (efficiency > 0) {
                        speed += efficiency * efficiency + 1;
                    }
                }

                boolean right = tool.isSuitableFor(state) || !state.isToolRequired();
                return MathHelper.ceil(hardness * (right ? 30.0F : 100.0F) / speed);
            }
        }

        private static boolean nearLava(ClientWorld level, BlockPos pos) {
            for (Direction side : Direction.values()) {
                if (level.getFluidState(pos.offset(side)).isIn(FluidTags.LAVA)) {
                    return true;
                }
            }

            return false;
        }

        private void forgetDig() {
            this.digAnchor = null;
            this.digPlaced = this.digAnnounced = false;
            this.digGuards = this.digBlasts = 0;
            this.digUntil = this.digWalkUntil = this.digAfter = 0;
            this.belowSince = -1;
        }

        private boolean startLaunch(ClientPlayerEntity player, PlayerEntity target, RivalBook.Rival rival) {
            if (player.age - this.diggingAt <= 1) {
                return false;
            } else if (this.tick >= this.nextLaunch
                && !this.pause.slowServer()
                && (this.stance == CrystalBot.Stance.PRESS || this.stance == CrystalBot.Stance.HOLD)
                && (rival == null || !rival.shrugsOffLaunches())) {
                if (target.isOnGround() && !Combo.inHole(target) && (!target.isBlocking() || axeInHotbar(player))) {
                    if (!this.mc.world.getNonSpectatingEntities(EndCrystalEntity.class, target.getBoundingBox().expand(3.0)).isEmpty()) {
                        return false;
                    } else {
                        double reach = reach(player, target);
                        if (weaponSlot(player, target.isBlocking()) >= 0 && !(reach > 3.9)) {
                            boolean armed = MeleeAttacks.isMeleeWeapon(player.getMainHandStack()) && MeleeAttacks.charge(player) >= 0.5F;
                            if (!armed) {
                                int arm = rival != null ? rival.opener(reach) : (this.tick - this.hurtAt >= 20 ? 0 : 1);
                                if (this.openerArm < 0) {
                                    this.judgeOpener(arm, reach, target);
                                }

                                if (arm == 1) {
                                    this.nextLaunch = this.tick + 40;
                                    return false;
                                }
                            }

                            this.launching = true;
                            this.launchUntil = this.tick + 16;
                            return this.launch(player, target);
                        } else {
                            return false;
                        }
                    }
                } else {
                    return false;
                }
            } else {
                return false;
            }
        }

        private void judgeOpener(int arm, double reach, PlayerEntity target) {
            this.openerArm = arm;
            this.openerReach = reach;
            this.openerAt = this.tick;
            this.openerHealth = CrystalDamage.health(target);
            this.openerPops = 0;
        }

        private boolean followUp(ClientWorld level, ClientPlayerEntity player, PlayerEntity target) {
            AirTrack.Landing down = this.air.landing(this.tick);
            Vec3d landing = down != null ? down.at() : target.getEntityPos();
            if (this.anchorUnder(level, player, target, landing)) {
                return true;
            } else {
                int slot = BotBody.hotbarSlot(player, OBSIDIAN);
                if (slot < 0) {
                    this.followLaid = true;
                    return false;
                } else {
                    BlockPos feet = BlockPos.ofFloored(landing.x, landing.y + 0.2, landing.z);
                    CrystalDamage.Victim them = new CrystalDamage.Victim(target, landing.subtract(target.getEntityPos()));
                    CrystalDamage.Victim us = new CrystalDamage.Victim(player, Vec3d.ZERO);
                    Vec3d eye = player.getEyePos();
                    AnchorGuard.Spot best = null;
                    float most = 4.0F;

                    for (BlockPos base : BlockPos.iterate(feet.add(-1, -1, -1), feet.add(1, 0, 1))) {
                        if (base.getX() != feet.getX() || base.getZ() != feet.getZ()) {
                            BlockState state = level.getBlockState(base);
                            Vec3d center = Crystals.explosionAt(base);
                            if (Crystals.isBase(state) && Crystals.canHost(level, base, null)) {
                                if (them.damage(center, false) >= most) {
                                    this.followLaid = true;
                                    return false;
                                }
                            } else if (state.isReplaceable() && level.isAir(base.up()) && level.isAir(base.up(2))) {
                                BlockPos below = base.down();
                                if (level.getBlockState(below).isSideSolidFullSquare(level, below, Direction.UP)
                                    && level.canPlace(Blocks.OBSIDIAN.getDefaultState(), base, ShapeContext.absent())
                                    && !(eye.distanceTo(Vec3d.ofCenter(base)) > player.getBlockInteractionRange())) {
                                    float hurt = them.damage(center, true);
                                    float own = us.damage(center, true);
                                    if (!(hurt <= most) && !(own > this.selfCapNow) && !CrystalDamage.endangers(player, own)) {
                                        AnchorGuard.Spot spot = AnchorGuard.supportFor(level, player, eye, base.toImmutable());
                                        if (spot != null) {
                                            best = spot;
                                            most = hurt;
                                        }
                                    }
                                }
                            }
                        }
                    }

                    this.body.face(this.mc, player, target, 1.0F);
                    if (best == null) {
                        if (eye.distanceTo(landing) > 3.5) {
                            this.body.drive(this.mc, player, 1, 0.0, true, false);
                        }

                        return true;
                    } else {
                        if (this.placeAt(level, player, best, slot) == 1) {
                            this.followLaid = true;
                        }

                        return true;
                    }
                }
            }
        }

        private boolean anchorUnder(ClientWorld level, ClientPlayerEntity player, PlayerEntity target, Vec3d landing) {
            if (cbAnchors.get() && level.getRegistryKey() != World.NETHER && !target.isOnGround()) {
                int slot = BotBody.hotbarSlot(player, stack -> stack.isOf(Items.RESPAWN_ANCHOR));
                if (slot >= 0 && BotBody.hotbarSlot(player, stack -> stack.isOf(Items.GLOWSTONE)) >= 0) {
                    BlockPos cell = BlockPos.ofFloored(landing.x, landing.y + 0.2, landing.z);
                    BlockPos below = cell.down();
                    if (level.getBlockState(cell).isReplaceable() && level.getBlockState(below).isSideSolidFullSquare(level, below, Direction.UP)) {
                        if (!target.getBoundingBox().intersects(new Box(cell)) && !player.getBoundingBox().intersects(new Box(cell))) {
                            Vec3d eye = player.getEyePos();
                            if (eye.distanceTo(Vec3d.ofCenter(cell)) > player.getBlockInteractionRange()) {
                                return false;
                            } else {
                                Vec3d blast = Vec3d.ofCenter(cell);
                                float own = CrystalDamage.estimate(blast, player, 5.0F, cell);
                                Vec3d onTop = new Vec3d(landing.x, cell.getY() + 1.0, landing.z);
                                float theirs = new CrystalDamage.Victim(target, onTop.subtract(target.getEntityPos())).damage(blast, 5.0F, cell);
                                if (!(theirs < 6.0F) && !(own > Math.min(this.selfCapNow, 11.0F)) && !CrystalDamage.endangers(player, own)) {
                                    AnchorGuard.Spot spot = AnchorGuard.supportFor(level, player, eye, cell);
                                    if (spot == null) {
                                        return false;
                                    } else {
                                        this.body.face(this.mc, player, target, 1.0F);
                                        if (this.placeAt(level, player, spot, slot) == 1) {
                                            this.followLaid = true;
                                        }

                                        return true;
                                    }
                                } else {
                                    return false;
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
            } else {
                return false;
            }
        }

        private boolean launch(ClientPlayerEntity player, PlayerEntity target) {
            if (this.tick > this.launchUntil
                || this.stance == CrystalBot.Stance.RUN
                || this.stance == CrystalBot.Stance.GUARD
                || reach(player, target) > 4.1
                || Combo.inHole(target)) {
                this.launching = false;
                this.nextLaunch = this.tick + 40;
                return false;
            } else if (!this.hands()) {
                return true;
            } else {
                int slot = weaponSlot(player, target.isBlocking());
                if (slot < 0) {
                    this.launching = false;
                    return false;
                } else {
                    if (player.getInventory().getSelectedSlot() != slot) {
                        player.getInventory().setSelectedSlot(slot);
                    }

                    this.body.face(this.mc, player, target, 1.0F);
                    float charge = MeleeAttacks.charge(player);
                    double reach = reach(player, target);
                    Rotation sent = ServerRotation.sent();
                    boolean sprinting = player.isSprinting();
                    if (charge >= 0.95F && reach <= 2.95 && this.strike(player, target)) {
                        this.launching = false;
                        this.nextLaunch = this.tick + 80;
                        this.launchedAt = this.tick;
                        this.launchY = target.getY();
                        this.launchPeak = 0.0;
                        this.followLaid = false;
                        this.followUntil = this.tick + 12;
                        this.air.kicked(player, target, sent != null ? sent.yaw() : player.getYaw(), sprinting, this.tick);
                        this.body.drive(this.mc, player, 0, 1.0, false, false);
                        return true;
                    } else {
                        this.body.drive(this.mc, player, reach > 2.9 ? 1 : 0, 0.0, charge >= 0.85F, false);
                        return true;
                    }
                }
            }
        }

        private boolean strike(ClientPlayerEntity player, PlayerEntity target) {
            if (!this.pause.slowServer()
                && !MeleeAttacks.actedThisTick(player)
                && this.mc.attackCooldown <= 0
                && MeleeAttacks.isMeleeWeapon(player.getMainHandStack())) {
                Rotation sent = ServerRotation.sent();
                if (sent == null) {
                    return false;
                } else {
                    Vec3d eye = player.getEyePos();
                    double reachLimit = Math.min(2.95, player.getEntityInteractionRange());
                    Box box = target.getBoundingBox();
                    Vec3d at = box.contains(eye) ? eye : box.raycast(eye, eye.add(Vec3d.fromPolar(sent.pitch(), sent.yaw()).multiply(reachLimit))).orElse(null);
                    if (at != null && MeleeAttacks.lineIsClear(player, eye, at)) {
                        if (!MeleeAttacks.attack(this.mc, new EntityHitResult(target, at))) {
                            return false;
                        } else {
                            MeleeAttacks.claimTick(this.mc);
                            return true;
                        }
                    } else {
                        return false;
                    }
                }
            } else {
                return false;
            }
        }

        private static double reach(ClientPlayerEntity player, PlayerEntity target) {
            Vec3d eye = player.getEyePos();
            return eye.distanceTo(TargetingUtils.closestPoint(eye, target.getBoundingBox()));
        }

        private static boolean axeInHotbar(ClientPlayerEntity player) {
            return BotBody.hotbarSlot(player, stack -> stack.isIn(ItemTags.AXES)) >= 0;
        }

        private static int weaponSlot(ClientPlayerEntity player, boolean shield) {
            PlayerInventory inventory = player.getInventory();
            int best = -1;
            double most = 0.0;

            for (int i = 0; i < 9; i++) {
                ItemStack stack = inventory.getStack(i);
                if (MeleeAttacks.isMeleeWeapon(stack) && !stack.isOf(Items.MACE) && (!shield || stack.isIn(ItemTags.AXES))) {
                    double damage = MeleeAttacks.attackDamage(stack);
                    if (best < 0 || damage > most) {
                        best = i;
                        most = damage;
                    }
                }
            }

            return best;
        }

        private boolean breakHole(ClientWorld level, ClientPlayerEntity player, PlayerEntity target, RivalBook.Rival rival) {
            AutoCity city = Modules.get().get(AutoCity.class);
            if (city == null) {
                return false;
            } else if (city.isActive()) {
                if (!this.cityStarted) {
                    return false;
                } else {
                    CombatMacroLock.release(PvpBot.this);
                    this.body.face(this.mc, player, target, 1.0F);
                    return true;
                }
            } else {
                if (this.cityStarted) {
                    this.cityStarted = false;
                    this.breachAfter = this.tick + 100;
                    this.progressAt = this.tick;
                    if (Combo.inHole(target)) {
                        this.cityFails++;
                    }
                }

                if (this.stance != CrystalBot.Stance.RUN
                    && this.tick >= this.breachAfter
                    && Combo.inHole(target)
                    && !(player.getHealth() + player.getAbsorptionAmount() < 8.0F)) {
                    int wait = rival != null && rival.campsInHoles() ? 15 : 40;
                    if (this.tick - this.progressAt < wait) {
                        return false;
                    } else {
                        boolean pickaxe = BotBody.hotbarSlot(player, stack -> stack.isIn(ItemTags.PICKAXES)) >= 0;
                        if (this.cityFails >= 2 && pickaxe && this.roofOff(level, player, target)) {
                            return true;
                        } else if (this.cityFails >= 2 || !pickaxe) {
                            return this.camp(level, player, target);
                        } else if (player.distanceTo(target) > 3.6) {
                            this.body.face(this.mc, player, target, 1.0F);
                            this.body.keepDistance(this.mc, player, target, 1.6, 2.6, 3.4, false);
                            return true;
                        } else {
                            if (this.cityWasPrecise == null) this.cityWasPrecise = city.precise();
                            city.usePrecise();
                            if (!city.isActive()) city.toggle();
                            if (!city.isActive()) {
                                return false;
                            } else {
                                this.cityStarted = true;
                                ModuleChat.send(PvpBot.this, ModuleChat.body().text("Breaking ").name(target.getName().getString()).text("'s hole open."));
                                return true;
                            }
                        }
                    }
                } else {
                    return false;
                }
            }
        }

        private boolean roofOff(ClientWorld level, ClientPlayerEntity player, PlayerEntity target) {
            if (cbAnchors.get()
                && level.getRegistryKey() != World.NETHER
                && BotBody.hotbarSlot(player, stack -> stack.isOf(Items.RESPAWN_ANCHOR)) >= 0
                && BotBody.hotbarSlot(player, stack -> stack.isOf(Items.GLOWSTONE)) >= 0) {
                BlockPos roof = target.getBlockPos().up(2);
                BlockState state = level.getBlockState(roof);
                if (state.isReplaceable() || state.getHardness(level, roof) < 0.0F) {
                    return false;
                } else if (this.mine(level, player, roof)) {
                    this.body.face(this.mc, player, target, 1.0F);
                    return true;
                } else {
                    BlockPos view = roofView(level, player, roof);
                    if (view == null) {
                        return false;
                    } else {
                        this.body.face(this.mc, player, target, 1.0F);
                        this.body.toward(this.mc, player, Vec3d.ofBottomCenter(view));
                        return true;
                    }
                }
            } else {
                return false;
            }
        }

        private static boolean walkable(ClientWorld level, Vec3d from, Vec3d to) {
            Vec3d way = to.subtract(from);
            int steps = Math.max(1, (int)Math.ceil(way.horizontalLength() / 0.5));
            int lastY = MathHelper.floor(from.y + 0.01);

            for (int i = 1; i <= steps; i++) {
                Vec3d at = from.add(way.multiply((double)i / steps));
                BlockPos feet = StandPicker.standable(level, BlockPos.ofFloored(at.x, lastY, at.z));
                if (feet == null || Math.abs(feet.getY() - lastY) > 1) {
                    return false;
                }

                lastY = feet.getY();
            }

            return true;
        }

        private static BlockPos roofView(ClientWorld level, ClientPlayerEntity player, BlockPos roof) {
            BlockPos here = player.getBlockPos();
            BlockPos best = null;
            double nearest = Double.MAX_VALUE;
            double reach = player.getBlockInteractionRange() - 0.2;

            for (BlockPos cell : BlockPos.iterate(here.add(-4, -1, -4), here.add(4, 1, 4))) {
                BlockPos feet = StandPicker.standable(level, cell);
                if (feet != null && feet.equals(cell) && walkable(level, player.getEntityPos(), Vec3d.ofBottomCenter(feet))) {
                    Vec3d eye = Vec3d.ofBottomCenter(feet).add(0.0, player.getStandingEyeHeight(), 0.0);
                    double distance = feet.getSquaredDistance(here);
                    if (!(distance >= nearest)) {
                        for (Direction face : Direction.values()) {
                            Vec3d point = Vec3d.ofCenter(roof).offset(face, 0.5);
                            if (!(eye.distanceTo(point) > reach)) {
                                BlockHitResult hit = level.raycast(
                                    new RaycastContext(eye, point.offset(face, -0.05), ShapeType.OUTLINE, FluidHandling.NONE, player)
                                );
                                if (hit.getType() == Type.BLOCK && hit.getBlockPos().equals(roof) && hit.getSide() == face) {
                                    best = feet.toImmutable();
                                    nearest = distance;
                                    break;
                                }
                            }
                        }
                    }
                }
            }

            return best;
        }

        private boolean mine(ClientWorld level, ClientPlayerEntity player, BlockPos pos) {
            BlockState state = level.getBlockState(pos);
            int slot = toolSlot(player.getInventory(), state);
            if (slot < 0) {
                return false;
            } else {
                BlockHitResult face = visibleFace(level, player, pos);
                if (face == null) {
                    return false;
                } else if (!this.hands()) {
                    return true;
                } else {
                    Rotation sent = ServerRotation.sent();
                    BlockHitResult held = sent == null ? null : AnchorGuard.trace(level, player, sent);
                    if (held == null || !held.getBlockPos().equals(pos)) {
                        ServerRotation.request(RotationUtils.fromTo(player.getEyePos(), face.getPos()), 6.0F);
                        return true;
                    } else if (player.getInventory().getSelectedSlot() != slot) {
                        player.getInventory().setSelectedSlot(slot);
                        return true;
                    } else {
                        ServerRotation.request(sent);
                        if (MeleeAttacks.actedThisTick(player)) {
                            return true;
                        } else {
                            if (this.mc.interactionManager.updateBlockBreakingProgress(pos, held.getSide())) {
                                player.swingHand(Hand.MAIN_HAND);
                            }

                            MeleeAttacks.noteAction(player);
                            this.diggingAt = player.age;
                            return true;
                        }
                    }
                }
            }
        }


        private static int toolSlot(PlayerInventory inventory, BlockState state) {
            int best = -1;
            float fastest = 0.0F;

            for (int i = 0; i < 9; i++) {
                ItemStack stack = inventory.getStack(i);
                boolean fits = stack.isSuitableFor(state) || !state.isToolRequired();
                if (fits && !(stack.getMiningSpeedMultiplier(state) <= fastest)) {
                    best = i;
                    fastest = stack.getMiningSpeedMultiplier(state);
                }
            }

            return best;
        }

        private static BlockHitResult visibleFace(ClientWorld level, ClientPlayerEntity player, BlockPos pos) {
            Vec3d eye = player.getEyePos();
            BlockHitResult best = null;
            double nearest = player.getBlockInteractionRange() * player.getBlockInteractionRange();

            for (Direction face : Direction.values()) {
                Vec3d point = Vec3d.ofCenter(pos).offset(face, 0.5);
                double distance = eye.squaredDistanceTo(point);
                if (!(distance > nearest)) {
                    BlockHitResult hit = AnchorGuard.trace(level, player, RotationUtils.fromTo(eye, point.offset(face, -0.05)));
                    if (hit != null && hit.getBlockPos().equals(pos) && hit.getSide() == face) {
                        best = hit;
                        nearest = distance;
                    }
                }
            }

            return best;
        }

        private boolean camp(ClientWorld level, ClientPlayerEntity player, PlayerEntity target) {
            BlockPos feet = target.getBlockPos();
            if (level.getNonSpectatingEntities(EndCrystalEntity.class, new Box(feet).expand(3.0, 1.0, 3.0)).size() >= 2) {
                return false;
            } else {
                Vec3d eye = player.getEyePos();
                BlockPos best = null;
                float least = this.selfCapNow - 2.0F;
                double hit = player.getEntityInteractionRange() - 0.1;

                for (BlockPos cell : BlockPos.iterate(feet.add(-2, 0, -2), feet.add(2, 0, 2))) {
                    if (Math.max(Math.abs(cell.getX() - feet.getX()), Math.abs(cell.getZ() - feet.getZ())) == 2) {
                        BlockPos base = cell.down().toImmutable();
                        if (base.getY() >= feetY(player)
                            && Crystals.isBase(level.getBlockState(base))
                            && Crystals.canHost(level, base, null)
                            && !(eye.squaredDistanceTo(TargetingUtils.closestPoint(eye, Crystals.boxOn(base))) > hit * hit)) {
                            float own = CrystalDamage.estimate(Crystals.explosionAt(base), player);
                            if (!(own > least) && !CrystalDamage.endangers(player, own) && topAim(level, player, base) != null) {
                                best = base;
                                least = own;
                            }
                        }
                    }
                }

                if (best == null) {
                    return false;
                } else {
                    this.body.face(this.mc, player, target, 1.0F);
                    this.placeCrystal(level, player, best);
                    return true;
                }
            }
        }

        private static Vec3d topAim(ClientWorld level, ClientPlayerEntity player, BlockPos base) {
            Vec3d eye = player.getEyePos();
            double[][] spots = new double[][]{{0.5, 0.5}, {0.2, 0.2}, {0.8, 0.2}, {0.2, 0.8}, {0.8, 0.8}};

            for (double[] at : spots) {
                Vec3d point = new Vec3d(base.getX() + at[0], base.getY() + 1.0, base.getZ() + at[1]);
                if (!(eye.distanceTo(point) > player.getBlockInteractionRange() - 0.1)) {
                    BlockHitResult hit = AnchorGuard.trace(level, player, RotationUtils.fromTo(eye, point));
                    if (hit != null && hit.getBlockPos().equals(base) && hit.getSide() == Direction.UP) {
                        return point;
                    }
                }
            }

            return null;
        }

        private void placeCrystal(ClientWorld level, ClientPlayerEntity player, BlockPos base) {
            int slot = BotBody.hotbarSlot(player, stack -> stack.isOf(Items.END_CRYSTAL));
            if (slot >= 0 && this.hands()) {
                Rotation sent = ServerRotation.sent();
                BlockHitResult hit = sent == null ? null : AnchorGuard.trace(level, player, sent);
                if (hit == null || !hit.getBlockPos().equals(base) || hit.getSide() != Direction.UP) {
                    Vec3d aim = topAim(level, player, base);
                    if (aim != null) {
                        ServerRotation.request(RotationUtils.fromTo(player.getEyePos(), aim), 6.0F);
                    }
                } else if (player.getInventory().getSelectedSlot() != slot) {
                    player.getInventory().setSelectedSlot(slot);
                } else if (MeleeAttacks.handsFree(this.mc, player)) {
                    if (Crystals.rightClick(this.mc, player, hit)) {
                        Crystals.notePlace(player, base);
                        MeleeAttacks.claimTick(this.mc);
                    }

                    ServerRotation.request(sent);
                }
            }
        }

        private boolean closeSpot(ClientWorld level, ClientPlayerEntity player, PlayerEntity target) {
            int slot = guardBlockSlot(player);
            if (slot < 0) {
                return false;
            } else {
                if (this.blocking == null && this.tick >= this.spotScanAt) {
                    this.spotScanAt = this.tick + 5;
                    this.blocking = dangerSpot(level, player, target);
                }

                if (this.blocking == null) {
                    return false;
                } else if (level.getBlockState(this.blocking).isReplaceable()
                    && level.canPlace(Blocks.OBSIDIAN.getDefaultState(), this.blocking, ShapeContext.absent())) {
                    AnchorGuard.Spot spot = AnchorGuard.supportFor(level, player, player.getEyePos(), this.blocking);
                    if (spot == null) {
                        this.blocking = null;
                        return false;
                    } else {
                        if (this.placeAt(level, player, spot, slot) == 1) {
                            this.blocking = null;
                        }

                        return true;
                    }
                } else {
                    this.blocking = null;
                    return false;
                }
            }
        }

        private static BlockPos dangerSpot(ClientWorld level, ClientPlayerEntity player, PlayerEntity target) {
            BlockPos feet = player.getBlockPos();
            Vec3d theirEye = target.getEyePos();
            double reach = Math.max(4.6, player.getBlockInteractionRange() + 0.1);
            BlockPos worst = null;
            float first = 0.0F;
            float second = 0.0F;

            for (BlockPos base : BlockPos.iterate(feet.add(-4, -2, -4), feet.add(4, 1, 4))) {
                if (Crystals.isBase(level.getBlockState(base))
                    && Crystals.canHost(level, base, null)
                    && !(theirEye.distanceTo(new Vec3d(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 0.5)) > reach)) {
                    Vec3d center = Crystals.explosionAt(base);
                    float us = CrystalDamage.estimate(center, player);
                    if (!(us <= second) && !(CrystalDamage.estimate(center, target) >= us + 2.0F)) {
                        if (us > first) {
                            second = first;
                            first = us;
                            worst = base.up().toImmutable();
                        } else {
                            second = us;
                        }
                    }
                }
            }

            return first >= 8.0F && second <= first / 2.0F ? worst : null;
        }

        private int placeAt(ClientWorld level, ClientPlayerEntity player, AnchorGuard.Spot spot, int slot) {
            if (!this.hands()) {
                return 0;
            } else {
                Rotation sent = ServerRotation.sent();
                BlockHitResult hit = sent == null ? null : AnchorGuard.hitAlong(level, player, sent, spot);
                if (hit == null) {
                    ServerRotation.request(RotationUtils.fromTo(player.getEyePos(), spot.aim()), 6.0F);
                    return 0;
                } else if (player.getInventory().getSelectedSlot() != slot) {
                    player.getInventory().setSelectedSlot(slot);
                    return 0;
                } else if (!MeleeAttacks.handsFree(this.mc, player)) {
                    return 0;
                } else {
                    AnchorGuard.click(this.mc, player, hit);
                    ServerRotation.request(sent);
                    return 1;
                }
            }
        }

        private boolean defuse(ClientWorld level, ClientPlayerEntity player) {
            if (this.tick - this.defuseAt >= 10 && level.getRegistryKey() != World.NETHER) {
                BlockPos feet = player.getBlockPos();

                for (BlockPos pos : BlockPos.iterate(feet.add(-5, -2, -5), feet.add(5, 3, 5))) {
                    BlockState state = level.getBlockState(pos);
                    if (state.isOf(Blocks.RESPAWN_ANCHOR)
                        && state.get(RespawnAnchorBlock.CHARGES) > 0
                        && player.canInteractWithBlockAt(pos, -0.1)
                        && !pos.equals(this.digAnchor)) {
                        BlockPos anchor = pos.toImmutable();
                        Vec3d center = Vec3d.ofCenter(anchor);
                        if (!(CrystalDamage.estimate(center, player, 5.0F, anchor) > Math.max(1.0F, 0.15F * player.getHealth()))) {
                            boolean theirs = false;

                            for (PlayerEntity enemy : enemies(level, player, 16.0)) {
                                theirs |= enemy.getEyePos().distanceTo(center) <= 5.5;
                            }

                            if (theirs) {
                                PlayerInventory inventory = player.getInventory();
                                int route = AnchorGuard.detonatorRoute(inventory, player.getMainHandStack());
                                if (route == -1 || !this.hands()) {
                                    return false;
                                }

                                BlockHitResult hit = AnchorGuard.anchorHit(level, player, anchor);
                                if (hit != null) {
                                    if (route != -2) {
                                        inventory.setSelectedSlot(route);
                                        return true;
                                    }

                                    if (!MeleeAttacks.handsFree(this.mc, player)) {
                                        return true;
                                    }

                                    AnchorGuard.click(this.mc, player, hit);
                                    this.defuseAt = this.tick;
                                    return true;
                                }

                                Vec3d aim = AnchorGuard.anchorAim(level, player, anchor);
                                if (aim != null) {
                                    ServerRotation.request(RotationUtils.fromTo(player.getEyePos(), aim), 6.0F);
                                    return true;
                                }
                            }
                        }
                    }
                }

                return false;
            } else {
                return false;
            }
        }

        private boolean guard(ClientWorld level, ClientPlayerEntity player, PlayerEntity target) {
            float health = player.getHealth() + player.getAbsorptionAmount();
            BlockPos danger = null;
            float worst = 0.0F;
            BlockPos feet = player.getBlockPos();

            for (BlockPos pos : BlockPos.iterate(feet.add(-5, -2, -5), feet.add(5, 3, 5))) {
                if (level.getBlockState(pos).isOf(Blocks.RESPAWN_ANCHOR) && !pos.equals(this.digAnchor)) {
                    Vec3d center = Vec3d.ofCenter(pos);
                    float hurt = CrystalDamage.estimate(center, player, 5.0F, pos.toImmutable());
                    if ((!(hurt < Math.max(4.0F, health * 0.3F)) || !(hurt < health - 1.0F)) && !(target.getEyePos().distanceTo(center) > 5.5) && !(hurt <= worst)) {
                        worst = hurt;
                        danger = pos.toImmutable();
                    }
                }
            }

            if (danger == null) {
                return false;
            } else {
                AnchorGuard.Spot spot = AnchorGuard.find(level, player, danger, player.getEyePos());
                if (spot != null && spot.standing()) {
                    return false;
                } else {
                    int slot = guardBlockSlot(player);
                    if (spot != null && slot >= 0 && this.tick - this.shieldAt >= 20) {
                        this.body.face(this.mc, player, target, 1.0F);
                        if (this.placeAt(level, player, spot, slot) == 1) {
                            this.shieldAt = this.tick;
                        }

                        return true;
                    } else {
                        this.body.face(this.mc, player, target, 1.0F);
                        this.body.away(this.mc, player, Vec3d.ofCenter(danger));
                        return true;
                    }
                }
            }
        }

        private static int guardBlockSlot(ClientPlayerEntity player) {
            int obsidian = BotBody.hotbarSlot(player, OBSIDIAN);
            return obsidian >= 0 ? obsidian : BotBody.hotbarSlot(player, AnchorGuard::isGuardBlock);
        }

        private boolean cover(ClientWorld level, ClientPlayerEntity player, PlayerEntity target, double distance) {
            boolean boxing = this.boxingAt != null && this.boxingAt.equals(player.getBlockPos()) && this.tick < this.boxingUntil;
            boolean wants = player.getHealth() + player.getAbsorptionAmount() <= this.retreatAt() + 4.0F || this.stance == CrystalBot.Stance.GUARD;
            if (cbSurround.get() && !boxing && wants && player.isOnGround()) {
                this.boxingAt = player.getBlockPos();
                this.boxingUntil = this.tick + 60;
                boxing = true;
            }

            if (!boxing) {
                this.boxingAt = null;
            }

            return cbSurround.get() && boxing && player.isOnGround() && this.boxIn(level, player);
        }

        private boolean boxIn(ClientWorld level, ClientPlayerEntity player) {
            List<BlockPos> open = openAroundFeet(level, player);
            if (!open.isEmpty() && BotBody.hotbarSlot(player, OBSIDIAN) >= 0) {
                if (!this.hands()) {
                    return true;
                } else {
                    for (BlockPos cell : open) {
                        BlockHitResult support = TrapHelpers.support(level, player, cell);
                        if (support != null && (!cell.equals(this.boxSkipped) || this.tick >= this.boxSkippedUntil)) {
                            BlockHitResult seen = TrapHelpers.seenByServer(level, player, support);
                            if (seen != null) {
                                int slot = BotBody.hotbarSlot(player, OBSIDIAN);
                                if (player.getInventory().getSelectedSlot() != slot) {
                                    player.getInventory().setSelectedSlot(slot);
                                    return true;
                                }

                                if (!MeleeAttacks.handsFree(this.mc, player)) {
                                    return true;
                                }

                                ActionResult result = this.mc.interactionManager.interactBlock(player, Hand.MAIN_HAND, seen);
                                if (result.isAccepted()) {
                                    player.swingHand(Hand.MAIN_HAND);
                                    MeleeAttacks.noteAction(player);
                                    ServerRotation.request(ServerRotation.sent());
                                }

                                return true;
                            }

                            this.boxAimTicks = cell.equals(this.boxAiming) ? this.boxAimTicks + 1 : 0;
                            this.boxAiming = cell;
                            if (this.boxAimTicks < 10) {
                                ServerRotation.request(RotationUtils.fromTo(player.getEyePos(), support.getPos()), 6.0F);
                                return true;
                            }

                            this.boxSkipped = cell;
                            this.boxSkippedUntil = this.tick + 40;
                        }
                    }

                    return false;
                }
            } else {
                return false;
            }
        }

        private static List<BlockPos> openAroundFeet(ClientWorld level, ClientPlayerEntity player) {
            List<BlockPos> open = new ArrayList<>();

            for (BlockPos cell : ring(player)) {
                BlockState state = level.getBlockState(cell);
                if (state.isReplaceable()
                    && !(cell.toCenterPos().distanceTo(player.getEyePos()) > player.getBlockInteractionRange())
                    && level.canPlace(Blocks.OBSIDIAN.getDefaultState(), cell, ShapeContext.absent())) {
                    open.add(cell);
                }
            }

            return open;
        }

        private static boolean surrounded(ClientWorld level, ClientPlayerEntity player) {
            for (BlockPos cell : ring(player)) {
                if (level.getBlockState(cell).getCollisionShape(level, cell).isEmpty()) {
                    return false;
                }
            }

            return true;
        }

        private static Set<BlockPos> ring(ClientPlayerEntity player) {
            Box box = player.getBoundingBox();
            int feet = MathHelper.floor(box.minY + 0.01);
            Set<Long> columns = new LinkedHashSet<>();

            for (int x = MathHelper.floor(box.minX); x <= MathHelper.floor(box.maxX - 1.0E-4); x++) {
                for (int z = MathHelper.floor(box.minZ); z <= MathHelper.floor(box.maxZ - 1.0E-4); z++) {
                    columns.add(BlockPos.asLong(x, 0, z));
                }
            }

            Set<BlockPos> ring = new LinkedHashSet<>();

            for (long key : columns) {
                BlockPos column = BlockPos.fromLong(key).withY(feet);

                for (Direction side : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
                    BlockPos cell = column.offset(side);
                    if (!columns.contains(BlockPos.asLong(cell.getX(), 0, cell.getZ()))) {
                        ring.add(cell);
                    }
                }
            }

            return ring;
        }

        private static boolean armorLow(LivingEntity player) {
            for (EquipmentSlot slot : EquipmentSlot.VALUES) {
                if (slot.isArmorSlot()) {
                    ItemStack stack = player.getEquippedStack(slot);
                    if (stack.isDamageable() && stack.getMaxDamage() - stack.getDamage() < stack.getMaxDamage() * 0.3F) {
                        return true;
                    }
                }
            }

            return false;
        }

        private boolean throwXp(ClientPlayerEntity player) {
            if (BotBody.hotbarSlot(player, XP) < 0) {
                return false;
            } else {
                this.mending = true;
                Aim.turn(this.mc, player.getYaw(), 86.0F, 22.0F);
                if (player.getPitch() > 70.0F) {
                    this.body.use(this.mc, player, XP);
                }

                return true;
            }
        }

        private boolean mendIdle(ClientPlayerEntity player) {
            if (cbMendArmor.get() && (armorLow(player) || this.mending) && hasDamagedArmor(player)) {
                CombatMacroLock.take(PvpBot.this);
                return this.throwXp(player);
            } else {
                return false;
            }
        }

        private static boolean hasDamagedArmor(ClientPlayerEntity player) {
            for (EquipmentSlot slot : EquipmentSlot.VALUES) {
                if (slot.isArmorSlot() && player.getEquippedStack(slot).isDamaged()) {
                    return true;
                }
            }

            return false;
        }

        private static int count(ClientPlayerEntity player, Predicate<ItemStack> want) {
            int count = 0;
            PlayerInventory inventory = player.getInventory();

            for (int i = 0; i < 36; i++) {
                if (want.test(inventory.getStack(i))) {
                    count += inventory.getStack(i).getCount();
                }
            }

            return count + (want.test(player.getOffHandStack()) ? player.getOffHandStack().getCount() : 0);
        }
        private static enum Stance {
            PRESS(3.5F, 10.0F, 5.0F, 0.7),
            HOLD(4.5F, 8.0F, 6.0F, 1.0),
            GUARD(6.0F, 5.0F, 7.0F, 1.6),
            RUN(99.0F, 3.0F, 99.0F, 2.0);

            final float minDamage;
            final float selfCap;
            final float anchorMin;
            final double cover;

            private Stance(float minDamage, float selfCap, float anchorMin, double cover) {
                this.minDamage = minDamage;
                this.selfCap = selfCap;
                this.anchorMin = anchorMin;
                this.cover = cover;
            }
        }
        private static enum Throw {
            ESCAPE,
            CHASE;
        }
    }

    /** The tpahere fighter: sends /tpahere (or /tpa) to online players one at a time, stops while someone is near, fights whoever arrives, eats, respawns and sells loot. */
    final class TpaHereBot {
        private static final String ORDER_AZ = "A to Z";
        private static final String ORDER_ZA = "Z to A";
        private static final String ORDER_RANDOM = "Random";
        private static final String EXTRA_CHARS = "0123456789_";
        private static final String SUB_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789_";
        private static final Pattern VALID_NAME = Pattern.compile("[A-Za-z0-9._]{1,32}");
        private static final Pattern FORMATTING = Pattern.compile("§.");
        private static final Pattern RATE_LIMIT = Pattern.compile("^you need to wait another ([\\d.]+) seconds? to execute a command");
        private static final Pattern NOT_ONLINE = Pattern.compile("(that|this) (user|player) is not online|player is not online");
        private static final Pattern SENT_REQUEST = Pattern.compile("^you sent (\\S+) (a )?teleport( here)? request");
        private static final int SUGGEST_CAP = 990;
        private static final long DETECT_TIMEOUT_MS = 5000L;
        private static final long LETTER_TIMEOUT_MS = 5000L;
        private static final long LETTER_TIMEOUT_LOCAL_MS = 3000L;
        private static final long PREFIX_TIMEOUT_MS = 4000L;
        private static final int SPLIT_MAX_INFLIGHT = 6;
        private static final long PROBE_WAIT_MS = 700L;
        private static final long PROBE_MIN_WAIT_MS = 100L;
        private static final long PROBE_STALE_MS = 4000L;
        private static final int PROBE_GIVE_UP = 25;
        private static final long REPLY_WINDOW_MS = 2500L;
        private static final long JOIN_REPEAT_MS = 3600000L;
        private static final long SWEEP_GAP_MS = 200L;
        private static final long SWEEP_MIN_ROUND_MS = 45000L;
        private static final int SWEEP_MAX_INFLIGHT = 4;
        private static final int JOIN_QUEUE_MAX = 300;
        private static final long RANDOM_RESCAN_MS = 180000L;
        private static final long RESPAWN_FIRST_MS = 700L;
        private static final long RESPAWN_RETRY_MS = 600L;
        private static final int RESPAWN_COMMAND_DELAY_TICKS = 20;
        private static final int EAT_MAX_TICKS = 40;
        private static final long PRUNE_EVERY_MS = 60000L;
        private static final int CHAT_QUEUE_MAX = 256;
        private static final long SELL_COMMAND_GAP_MS = 400L;
        private static final String[] SWORD_RANK = new String[]{"netherite", "diamond", "iron", "stone", "golden", "wooden"};


























        private final SellRoutine sell = new SellRoutine(PvpBot.this, tpNeverSell, this::keepForBot, this::onSellCommand);
        private final TeleportConfirm teleportConfirm = new TeleportConfirm(PvpBot.this);
        private final CompletionRequests completions = new CompletionRequests();
        private final Queue<String> chatLines = new ConcurrentLinkedQueue<>();
        private boolean progressReset = true;
        private String letter = "";
        private final Set<String> sentThisLetter = new HashSet<>();
        private final Map<String, Long> msgAt = new HashMap<>();
        private final Map<String, Long> joinMsgAt = new HashMap<>();
        private final Set<String> splitLetters = new HashSet<>();
        private final ArrayDeque<String> retryQueue = new ArrayDeque<>();
        private TpaHereBot.Phase phase = TpaHereBot.Phase.DETECT;
        private int detectSlash = -1;
        private int detectBare = -1;
        private long detectUntil;
        private TpaHereBot.Collector collector;
        private List<String> queue = List.of();
        private int queueIndex;
        private TpaHereBot.Delivery delivery;
        private final Map<String, TpaHereBot.Bucket> buckets = new HashMap<>();
        private String lastRandomLetter = "";
        private boolean sweepOn;
        private List<String> sweepLetters = List.of();
        private List<String> sweepList = List.of();
        private int sweepIndex;
        private final List<TpaHereBot.Inflight> sweepInflight = new ArrayList<>();
        private long sweepLastFire;
        private int sweepRounds;
        private long sweepRoundAt;
        private final Map<String, Set<String>> prefixCache = new HashMap<>();
        private final ArrayDeque<String> joinQueue = new ArrayDeque<>();
        private final Set<String> joinQueued = new HashSet<>();
        private String selfName = "";
        private boolean onlineCheckOff;
        private int probeMisses;
        private long lastSendAt;
        private long rateHoldUntil;
        private String lastTarget = "";
        private long lastTargetAt;
        private boolean lastTargetCounted = true;
        private long lastPruneAt;
        private final List<TpaHereBot.Near> nearList = new ArrayList<>();
        private long lastNearAt;
        private boolean wasHolding;
        private long cycleStartedAt;
        private boolean wasResting;
        private boolean eating;
        private int eatTicks;
        private boolean eatStarted;
        private float eatStartHealth;
        private long lastEatAt;
        private boolean warnedNoSword;
        private boolean warnedNoApple;
        private boolean wasDead;
        private long deadSince;
        private long respawnTriedAt;
        private int respawnCommandIn;
        private int totalSent;
        private int totalOffline;
        private int totalDisabled;
        private int totalJoiners;
        private int totalArrivals;
        private int totalHits;
        private int totalEaten;
        private int totalDeaths;
        public boolean persistEnabled() {
            return false;
        }

            void onEnable() {
            this.resetRun();
            if (this.progressReset || !this.letterList().contains(this.letter)) {
                this.letter = this.firstLetter();
                this.sentThisLetter.clear();
                this.progressReset = false;
            }

            this.info(
                ModuleChat.body()
                    .text("Started ")
                    .value("/" + tpCommand.get().toString())
                    .text(", ")
                    .value(this.orderLabel())
                    .text(tpOrder.get() == TpOrder.Random ? "" : " from " + this.letter.toUpperCase(Locale.ROOT))
                    .text(", every ")
                    .value(formatSeconds(this.delayMs()))
                    .text(tpAttack.get() ? ", attacking" : "")
            );
        }

            void onDisable() {
            this.sell.abort(MinecraftClient.getInstance());
            this.stopEating(MinecraftClient.getInstance());
            this.completions.clear();
            this.chatLines.clear();
            this.delivery = null;
            this.collector = null;
            if (this.totalSent > 0 || this.totalArrivals > 0) {
                this.info(ModuleChat.body().text(this.statsText()));
            }
        }

        private void lettersChanged() {
            this.progressReset = true;
            if (PvpBot.this.isActive()) {
                this.resetRun();
                this.letter = this.firstLetter();
                this.sentThisLetter.clear();
                this.progressReset = false;
            }
        }

        private void resetRun() {
            long now = System.currentTimeMillis();
            this.completions.clear();
            this.chatLines.clear();
            this.msgAt.clear();
            this.joinMsgAt.clear();
            this.splitLetters.clear();
            this.retryQueue.clear();
            this.phase = TpaHereBot.Phase.DETECT;
            this.detectSlash = -1;
            this.detectBare = -1;
            this.collector = null;
            this.queue = List.of();
            this.queueIndex = 0;
            this.delivery = null;
            this.buckets.clear();
            this.lastRandomLetter = "";
            this.sweepOn = false;
            this.sweepInflight.clear();
            this.sweepList = List.of();
            this.sweepIndex = 0;
            this.sweepRounds = 0;
            this.prefixCache.clear();
            this.joinQueue.clear();
            this.joinQueued.clear();
            MinecraftClient mc = MinecraftClient.getInstance();
            this.selfName = mc.getSession() == null ? "" : normalizeIgn(mc.getSession().getUsername());
            this.onlineCheckOff = false;
            this.probeMisses = 0;
            this.lastSendAt = 0L;
            this.rateHoldUntil = 0L;
            this.lastTarget = "";
            this.lastTargetCounted = true;
            this.lastPruneAt = now;
            this.nearList.clear();
            this.lastNearAt = 0L;
            this.wasHolding = false;
            this.cycleStartedAt = now;
            this.wasResting = false;
            this.eating = false;
            this.lastEatAt = 0L;
            this.warnedNoSword = false;
            this.warnedNoApple = false;
            this.wasDead = false;
            this.respawnCommandIn = 0;
            this.sell.reset();
            this.teleportConfirm.reset();
            this.totalSent = this.totalOffline = this.totalDisabled = this.totalJoiners = 0;
            this.totalArrivals = this.totalHits = this.totalEaten = this.totalDeaths = 0;
        }
        void onPacket(meteordevelopment.meteorclient.events.packets.PacketEvent.Receive event) {
            if (event.packet instanceof GameMessageS2CPacket chat && chat.comp_763() != null && this.chatLines.size() < 256) {
                this.chatLines.offer(chat.comp_763().getString());
            }
        }
        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            ClientPlayNetworkHandler connection = mc.getNetworkHandler();
            if (player != null && mc.world != null && connection != null && mc.interactionManager != null) {
                this.teleportConfirm.tick(mc);
                long now = System.currentTimeMillis();
                this.drainChat(now);
                if (now - this.lastPruneAt > 60000L) {
                    this.prune(now);
                }

                if (this.handleDeath(mc, player, now)) {
                    this.sell.abort(mc);
                    this.stall();
                } else {
                    this.tickRespawnCommand(connection);
                    this.scanNear(mc, player);
                    if (this.sell.active() && (!this.nearList.isEmpty() || this.wantsToEat(player, now))) {
                        this.sell.abort(mc);
                    }

                    if (!this.tickEating(mc, player, now) && !this.startEating(mc, player, now)) {
                        this.fight(mc, player);
                        this.pumpSweep(now);
                        if (this.holding(now)) {
                            this.stall();
                        } else if (tpAutoSell.get() && this.sell.step(mc, player, connection, now, now >= this.rateHoldUntil && now - this.lastSendAt >= 400L)) {
                            this.stall();
                        } else if (!this.resting(now) && now >= this.rateHoldUntil) {
                            this.step(connection, now);
                        }
                    } else {
                        this.stall();
                    }
                }
            } else {
                this.sell.abort(mc);
                this.stopEating(mc);
                this.stall();
            }
        }

        private void stall() {
            if (this.delivery != null) {
                this.delivery.stale = true;
            }
        }

        private void step(ClientPlayNetworkHandler connection, long now) {
            switch (this.phase) {
                case DETECT:
                    this.stepDetect(now);
                    break;
                case COLLECT:
                    this.stepCollect(connection, now);
                    break;
                case SEND:
                    this.stepSend(connection, now);
                    break;
                case PICK:
                    this.stepPick(connection, now);
            }
        }

        private void stepDetect(long now) {
            String first = tpOrder.get() == TpOrder.Random ? "a" : this.letter;
            if (this.detectSlash < 0 && this.detectBare < 0) {
                this.detectSlash = this.completions.fire(this.partialFor(first), CompletionChannel.Form.SLASH);
                this.detectBare = this.completions.fire(this.partialFor(first), CompletionChannel.Form.BARE);
                this.detectUntil = now + 5000L;
            } else {
                if (this.completions.poll(this.detectSlash) != null) {
                    this.completions.form(CompletionChannel.Form.SLASH);
                } else if (this.completions.poll(this.detectBare) != null) {
                    this.completions.form(CompletionChannel.Form.BARE);
                } else if (now < this.detectUntil) {
                    return;
                }

                this.completions.forget(this.detectSlash);
                this.completions.forget(this.detectBare);
                if (tpJoinersFirst.get()) {
                    this.startSweep();
                }

                if (tpOrder.get() == TpOrder.Random) {
                    this.info(ModuleChat.body().text("Random order, letters ").value(String.join("", this.letterList()).toUpperCase(Locale.ROOT)));
                    this.phase = TpaHereBot.Phase.PICK;
                } else {
                    this.beginLetter();
                }
            }
        }

        private void beginLetter() {
            this.collector = new TpaHereBot.Collector(this.letter);
            this.phase = TpaHereBot.Phase.COLLECT;
        }

        private void stepCollect(ClientPlayNetworkHandler connection, long now) {
            if (this.collector.step(connection, now)) {
                TpaHereBot.Collector done = this.collector;
                this.collector = null;
                if (tpOrder.get() == TpOrder.Random) {
                    TpaHereBot.Bucket bucket = this.bucket(done.letter);
                    bucket.scanned = true;
                    bucket.at = now;
                    bucket.names = done.names;
                    bucket.unused = this.unusedFromNames(done.names);
                    if (done.names.isEmpty()) {
                        this.info(ModuleChat.body().text(done.timedOut ? "No answer for " : "No names for ").value(done.letter.toUpperCase(Locale.ROOT)));
                    }

                    this.phase = TpaHereBot.Phase.PICK;
                } else {
                    this.queue = this.unusedFromNames(done.names);
                    this.queueIndex = 0;
                    if (this.queue.isEmpty()) {
                        this.info(
                            ModuleChat.body()
                                .text(done.timedOut ? "No answer for " : "No new names for ")
                                .value(done.letter.toUpperCase(Locale.ROOT))
                                .text(done.timedOut ? ", next letter" : "")
                        );
                    } else {
                        this.info(
                            ModuleChat.body()
                                .text(isLetter(done.letter) ? "Letter " : "Prefix ")
                                .value(done.letter.toUpperCase(Locale.ROOT))
                                .text(": ")
                                .value(this.queue.size())
                                .text(this.queue.size() == 1 ? " player" : " players")
                                .text(done.split ? " (past the 1000 cap)" : "")
                        );
                    }

                    this.phase = TpaHereBot.Phase.SEND;
                }
            }
        }

        private void stepSend(ClientPlayNetworkHandler connection, long now) {
            if (this.delivery == null) {
                this.delivery = this.nextPriority();
            }

            while (this.delivery == null && this.queueIndex < this.queue.size()) {
                String name = this.queue.get(this.queueIndex++);
                String key = key(name);
                if (!this.sentThisLetter.contains(key) && !this.recentlyJoinMessaged(key, now) && !this.excluded(name)) {
                    this.delivery = new TpaHereBot.Delivery(name, false);
                }
            }

            if (this.delivery == null) {
                this.advanceLetter();
            } else {
                if (this.delivery.step(connection, now) != TpaHereBot.Result.WAIT) {
                    this.delivery = null;
                }
            }
        }

        private void stepPick(ClientPlayNetworkHandler connection, long now) {
            if (this.delivery == null) {
                this.delivery = this.nextPriority();
            }

            if (this.delivery == null) {
                List<String> pool = this.letterList();

                for (int tries = 0; tries < pool.size() + 4 && this.delivery == null; tries++) {
                    String picked = this.pickRandomLetter(pool, now);
                    if (picked == null) {
                        if (!tpRepeat.get()) {
                            this.finish("Finished the random pass.");
                            return;
                        }

                        this.reshuffle(pool);
                        picked = this.pickRandomLetter(pool, now);
                        if (picked == null) {
                            this.finish("No names found for these letters.");
                            return;
                        }

                        this.info(ModuleChat.body().text("Random pass done, starting over."));
                    }

                    TpaHereBot.Bucket bucket = this.bucket(picked);
                    if (!bucket.scanned || stale(bucket, now)) {
                        this.collector = new TpaHereBot.Collector(picked);
                        this.phase = TpaHereBot.Phase.COLLECT;
                        return;
                    }

                    if (!bucket.unused.isEmpty()) {
                        List<String> unused = bucket.unused;
                        int index = ThreadLocalRandom.current().nextInt(unused.size());
                        String name = unused.get(index);
                        unused.set(index, unused.get(unused.size() - 1));
                        unused.remove(unused.size() - 1);
                        this.lastRandomLetter = picked;
                        if (!this.excluded(name) && !this.sentThisLetter.contains(key(name))) {
                            this.delivery = new TpaHereBot.Delivery(name, false);
                        }
                    }
                }

                if (this.delivery == null) {
                    return;
                }
            }

            if (this.delivery.step(connection, now) != TpaHereBot.Result.WAIT) {
                this.delivery = null;
            }
        }

        private String pickRandomLetter(List<String> pool, long now) {
            List<String> eligible = new ArrayList<>();

            for (String candidate : pool) {
                TpaHereBot.Bucket bucket = this.buckets.get(candidate);
                if (bucket == null || !bucket.scanned || !bucket.unused.isEmpty() || tpRepeat.get() && stale(bucket, now)) {
                    eligible.add(candidate);
                }
            }

            if (eligible.size() > 1 && !this.lastRandomLetter.isEmpty()) {
                List<String> mixed = new ArrayList<>(eligible);
                mixed.remove(this.lastRandomLetter);
                if (!mixed.isEmpty()) {
                    eligible = mixed;
                }
            }

            return eligible.isEmpty() ? null : eligible.get(ThreadLocalRandom.current().nextInt(eligible.size()));
        }

        private void reshuffle(List<String> pool) {
            this.sentThisLetter.clear();

            for (String candidate : pool) {
                TpaHereBot.Bucket bucket = this.buckets.get(candidate);
                if (bucket != null && bucket.scanned) {
                    bucket.unused = this.unusedFromNames(bucket.names);
                }
            }
        }

        private TpaHereBot.Bucket bucket(String key) {
            return this.buckets.computeIfAbsent(key, k -> new TpaHereBot.Bucket());
        }

        private static boolean stale(TpaHereBot.Bucket bucket, long now) {
            return now - bucket.at > 180000L;
        }

        private void advanceLetter() {
            List<String> list = this.letterList();
            int index = list.indexOf(this.letter);
            boolean wrapped = index >= 0 && index >= list.size() - 1;
            this.letter = index >= 0 && !wrapped ? list.get(index + 1) : list.get(0);
            this.sentThisLetter.clear();
            if (wrapped && !tpRepeat.get()) {
                this.progressReset = true;
                this.finish("Finished " + this.orderLabel() + ".");
            } else {
                this.beginLetter();
            }
        }

        private void finish(String message) {
            this.info(ModuleChat.body().text(message));
            PvpBot.this.toggle();
        }

        private TpaHereBot.Delivery nextPriority() {
            while (!this.retryQueue.isEmpty()) {
                String name = this.retryQueue.poll();
                if (!this.excluded(name)) {
                    return new TpaHereBot.Delivery(name, false);
                }
            }

            if (!this.sweepOn) {
                return null;
            } else {
                long now = System.currentTimeMillis();

                while (!this.joinQueue.isEmpty()) {
                    String name = this.joinQueue.poll();
                    this.joinQueued.remove(key(name));
                    if (this.joinEligible(name, now)) {
                        return new TpaHereBot.Delivery(name, true);
                    }
                }

                return null;
            }
        }

        private void send(ClientPlayNetworkHandler connection, String name, boolean joiner, long now) {
            this.lastTarget = name;
            this.lastTargetAt = now;
            this.lastTargetCounted = false;
            connection.sendChatCommand(tpCommand.get().toString() + " " + name);
            this.teleportConfirm.sent();
            this.lastSendAt = now;
            this.totalSent++;
            if (joiner) {
                this.totalJoiners++;
            }

            String key = key(name);
            this.msgAt.put(key, now);
            if (joiner) {
                this.joinMsgAt.put(key, now);
            }

            this.sentThisLetter.add(key);
        }

        private Boolean probeAnswer(List<String> answer, String name) {
            if (answer == null) {
                return null;
            } else {
                for (String raw : answer) {
                    if (sameIgn(this.stripCommand(raw), name)) {
                        return Boolean.TRUE;
                    }
                }

                return Boolean.FALSE;
            }
        }

        private void noteProbe(Boolean online) {
            if (!Boolean.FALSE.equals(online)) {
                this.probeMisses = 0;
            } else {
                if (++this.probeMisses >= 25 && !this.onlineCheckOff) {
                    this.onlineCheckOff = true;
                    this.info(ModuleChat.body().warn("Online check off").text(": 25 players in a row looked offline, the server may not confirm names."));
                }
            }
        }

        private List<String> localNames(ClientPlayNetworkHandler connection, String prefix) {
            List<String> out = new ArrayList<>();

            for (PlayerListEntry info : connection.getPlayerList()) {
                String name = info.getProfile() == null ? null : info.getProfile().name();
                if (name != null && validName(name) && this.matchesLetter(name, prefix)) {
                    out.add(name);
                }
            }

            return out;
        }

        private void startSweep() {
            this.sweepLetters = this.letterList();
            this.sweepList = List.of();
            this.sweepIndex = 0;
            this.sweepRounds = 0;
            this.sweepInflight.clear();
            this.sweepOn = !this.sweepLetters.isEmpty();
        }

        private void pumpSweep(long now) {
            if (this.sweepOn) {
                this.sweepInflight.removeIf(request -> {
                    List<String> answer = this.completions.poll(request.id());
                    if (answer != null) {
                        this.sweepResult(request.prefix(), answer, now);
                    } else if (now - request.at() <= 4000L) {
                        return false;
                    }

                    this.completions.forget(request.id());
                    return true;
                });
                if (this.sweepInflight.size() < 4 && now - this.sweepLastFire >= 200L) {
                    if (this.sweepIndex >= this.sweepList.size()) {
                        if (this.sweepRounds > 0 && now - this.sweepRoundAt < 45000L) {
                            return;
                        }

                        List<String> list = new ArrayList<>();

                        for (String l : this.sweepLetters) {
                            if (this.splitLetters.contains(l)) {
                                list.addAll(subPrefixes(l));
                            } else {
                                list.add(l);
                            }
                        }

                        this.sweepList = list;
                        this.sweepIndex = 0;
                        this.sweepRounds++;
                        this.sweepRoundAt = now;
                    }

                    if (!this.sweepList.isEmpty()) {
                        String prefix = this.sweepList.get(this.sweepIndex++);
                        int id = this.completions.fire(this.partialFor(prefix));
                        this.sweepLastFire = now;
                        if (id >= 0) {
                            this.sweepInflight.add(new TpaHereBot.Inflight(id, prefix, now));
                        }
                    }
                }
            }
        }

        private void sweepResult(String prefix, List<String> answer, long now) {
            String first = prefix.substring(0, 1);
            if (answer.size() >= 990) {
                if (prefix.length() == 1 && this.splitLetters.add(first)) {
                    this.prefixCache.remove(prefix);
                }
            } else {
                Map<String, String> current = new HashMap<>();

                for (String name : this.namesForPrefix(answer, prefix)) {
                    String clean = cleanName(this.stripCommand(name));
                    if (validName(clean)) {
                        current.put(key(clean), clean);
                    }
                }

                Set<String> previous = this.prefixCache.get(prefix);
                if (previous == null || previous.isEmpty() || !current.isEmpty()) {
                    this.prefixCache.put(prefix, new HashSet<>(current.keySet()));
                    if (previous != null) {
                        List<String> fresh = new ArrayList<>();

                        for (Entry<String, String> entry : current.entrySet()) {
                            if (!previous.contains(entry.getKey())) {
                                fresh.add(entry.getValue());
                            }
                        }

                        if (fresh.size() <= 15 || !(fresh.size() > previous.size() * 0.3)) {
                            for (String namex : fresh) {
                                this.queueJoiner(namex, now);
                            }
                        }
                    }
                }
            }
        }

        private void queueJoiner(String name, long now) {
            String key = key(name);
            if (!key.isEmpty() && !this.joinQueued.contains(key) && this.joinEligible(name, now)) {
                if (this.joinQueue.size() >= 300) {
                    this.joinQueued.remove(key(this.joinQueue.poll()));
                }

                this.joinQueue.add(name);
                this.joinQueued.add(key);
            }
        }

        private boolean joinEligible(String name, long now) {
            String key = key(name);
            if (!key.isEmpty() && !this.excluded(name) && !this.sentThisLetter.contains(key)) {
                Long at = this.msgAt.get(key);
                return at == null || now - at >= 3600000L;
            } else {
                return false;
            }
        }

        private boolean recentlyJoinMessaged(String key, long now) {
            Long at = this.joinMsgAt.get(key);
            return at != null && now - at < 3600000L;
        }

        private List<String> unusedFromNames(List<String> names) {
            long now = System.currentTimeMillis();
            List<String> unused = new ArrayList<>();

            for (String name : names) {
                String key = key(name);
                if (!key.isEmpty() && !this.excluded(name) && !this.sentThisLetter.contains(key) && !this.recentlyJoinMessaged(key, now)) {
                    unused.add(name);
                }
            }

            return unused;
        }

        private void drainChat(long now) {
            String line;
            while ((line = this.chatLines.poll()) != null) {
                String low = FORMATTING.matcher(line).replaceAll("").trim().toLowerCase(Locale.ROOT);
                if (!low.isEmpty()) {
                    if (low.contains("disabled tpahere")) {
                        if (this.claimReply(now)) {
                            this.totalDisabled++;
                        }
                    } else if (NOT_ONLINE.matcher(low).find()) {
                        if (this.claimReply(now)) {
                            this.totalOffline++;
                        }
                    } else {
                        Matcher wait = RATE_LIMIT.matcher(low);
                        if (wait.find()) {
                            try {
                                this.rateHoldUntil = now + (long)Math.ceil(Math.min(30.0, Double.parseDouble(wait.group(1))) * 1000.0) + 80L;
                            } catch (NumberFormatException var7) {
                            }

                            this.sell.commandRejected(this.rateHoldUntil);
                            if (this.claimReply(now)) {
                                this.totalSent = Math.max(0, this.totalSent - 1);
                                if (!this.retryQueue.contains(this.lastTarget)) {
                                    this.retryQueue.add(this.lastTarget);
                                }
                            }
                        } else {
                            Matcher sent = SENT_REQUEST.matcher(low);
                            if (sent.find() && sameIgn(this.lastTarget, sent.group(1))) {
                                this.lastTargetCounted = true;
                            }
                        }
                    }
                }
            }
        }

        private boolean claimReply(long now) {
            if (!this.lastTarget.isEmpty() && !this.lastTargetCounted && now - this.lastTargetAt <= 2500L) {
                this.lastTargetCounted = true;
                return true;
            } else {
                return false;
            }
        }

        private void prune(long now) {
            this.lastPruneAt = now;
            this.msgAt.values().removeIf(at -> now - at > 3600000L);
            this.joinMsgAt.values().removeIf(at -> now - at > 3600000L);
            this.completions.prune(now);
        }

        private boolean handleDeath(MinecraftClient mc, ClientPlayerEntity player, long now) {
            if (player.isDead()) {
                if (!this.wasDead) {
                    this.wasDead = true;
                    this.deadSince = now;
                    this.respawnTriedAt = 0L;
                    this.totalDeaths++;
                    this.stopEating(mc);
                    this.info(ModuleChat.body().danger("You died."));
                }

                if (tpAutoRespawn.get() && now - this.deadSince >= 700L && now - this.respawnTriedAt >= 600L) {
                    this.respawnTriedAt = now;
                    player.requestRespawn();
                }

                return true;
            } else {
                if (this.wasDead) {
                    this.wasDead = false;
                    this.nearList.clear();
                    this.lastNearAt = 0L;
                    if (mc.currentScreen instanceof DeathScreen) {
                        mc.setScreen(null);
                    }

                    this.info(ModuleChat.body().good("Respawned."));
                    if (!tpRespawnCommand.get().isBlank()) {
                        this.respawnCommandIn = 20;
                    }
                }

                return false;
            }
        }

        private void tickRespawnCommand(ClientPlayNetworkHandler connection) {
            if (this.respawnCommandIn > 0 && --this.respawnCommandIn <= 0) {
                String text = tpRespawnCommand.get().trim();

                while (text.startsWith("/")) {
                    text = text.substring(1);
                }

                if (!text.isEmpty()) {
                    connection.sendChatCommand(text);
                }
            }
        }

        private void scanNear(MinecraftClient mc, ClientPlayerEntity player) {
            this.nearList.clear();
            double radius = tpPauseRadius.get().floatValue();

            for (AbstractClientPlayerEntity other : mc.world.getPlayers()) {
                if (other != player && !other.getUuid().equals(player.getUuid())) {
                    String name = other.getGameProfile().name();
                    if (name != null && !this.isSelf(name) && !isFriend(name)) {
                        double distance = player.getEntityPos().distanceTo(other.getEntityPos());
                        if (distance <= radius) {
                            this.nearList.add(new TpaHereBot.Near(other, name, distance));
                        }
                    }
                }
            }

            this.nearList.sort((a, b) -> Double.compare(a.distance(), b.distance()));
        }

        private boolean holding(long now) {
            if (!this.nearList.isEmpty()) {
                this.lastNearAt = now;
            }

            boolean holding = !this.nearList.isEmpty() || this.lastNearAt > 0L && now - this.lastNearAt < (long)(tpResumeAfter.get().floatValue() * 1000.0F);
            if (holding && !this.wasHolding && !this.nearList.isEmpty()) {
                TpaHereBot.Near first = this.nearList.get(0);
                this.totalArrivals++;
                this.info(
                    ModuleChat.body()
                        .name(first.name())
                        .text(" is here (")
                        .value(String.format(Locale.ROOT, "%.1f", first.distance()))
                        .text(" blocks). Requests paused.")
                );
            } else if (!holding && this.wasHolding) {
                this.info(ModuleChat.body().text("Alone again, resuming."));
            }

            this.wasHolding = holding;
            return holding;
        }

        private boolean resting(long now) {
            long onMs = (long)(tpSendMinutes.get().floatValue() * 60000.0F);
            long offMs = (long)(tpRestMinutes.get().floatValue() * 60000.0F);
            boolean resting = onMs > 0L && offMs > 0L && (now - this.cycleStartedAt) % (onMs + offMs) >= onMs;
            if (resting != this.wasResting) {
                this.wasResting = resting;
                this.info(
                    resting
                        ? ModuleChat.body().text("Resting for ").value(tpRestMinutes.get().intValue() + " min")
                        : ModuleChat.body().text("Rest over, sending again.")
                );
            }

            return resting;
        }

        private void fight(MinecraftClient mc, ClientPlayerEntity player) {
            if (tpAttack.get() && !this.eating && canFight(mc, player)) {
                AbstractClientPlayerEntity target = null;

                for (TpaHereBot.Near near : this.nearList) {
                    if (near.distance() > tpAttackRadius.get().floatValue()) {
                        break;
                    }

                    if (MeleeAttacks.isEnemy(player, near.player())) {
                        target = near.player();
                        break;
                    }
                }

                if (target != null) {
                    if (!this.equipSword(player)) {
                        Vec3d eye = player.getEyePos();
                        Box box = target.getBoundingBox();
                        Rotation aim = RotationUtils.fromTo(eye, box.getCenter());
                        if (MeleeAttacks.charge(player) < 1.0F) {
                            if (MeleeAttacks.ticksToFull(player) <= 1) {
                                ServerRotation.request(aim);
                            }
                        } else {
                            Rotation look = ServerRotation.sent();
                            if (look == null) {
                                look = RotationUtils.entityRotation(player);
                            }

                            Vec3d at = hitPoint(player, eye, box, look);
                            if (at == null) {
                                ServerRotation.request(aim);
                            } else {
                                if (MeleeAttacks.attack(mc, new EntityHitResult(target, at))) {
                                    MeleeAttacks.claimTick(mc);
                                    this.totalHits++;
                                }
                            }
                        }
                    }
                }
            }
        }

        private static boolean canFight(MinecraftClient mc, ClientPlayerEntity player) {
            return mc.world != null
                && mc.interactionManager != null
                && !player.isSpectator()
                && player.currentScreenHandler == player.playerScreenHandler
                && !MeleeAttacks.isEating();
        }

        private static Vec3d hitPoint(ClientPlayerEntity player, Vec3d eye, Box box, Rotation look) {
            double reach = player.getEntityInteractionRange();
            Vec3d direction = Vec3d.fromPolar(look.pitch(), look.yaw());
            Vec3d at = box.raycast(eye, eye.add(direction.multiply(reach))).orElse(box.contains(eye) ? eye : null);
            return at != null && eye.distanceTo(at) <= reach && MeleeAttacks.lineIsClear(player, eye, at) ? at : null;
        }

        private boolean equipSword(ClientPlayerEntity player) {
            PlayerInventory inventory = player.getInventory();
            int slot = this.findSword(inventory);
            if (slot < 0) {
                if (!this.warnedNoSword) {
                    this.warnedNoSword = true;
                    this.info(ModuleChat.body().warn("No sword in the hotbar").text(", attacking with the held item."));
                }

                return false;
            } else if (inventory.getSelectedSlot() == slot) {
                return false;
            } else {
                inventory.setSelectedSlot(slot);
                return true;
            }
        }

        private int findSword(PlayerInventory inventory) {
            if (tpSwordSlot.get().intValue() >= 1) {
                return tpSwordSlot.get().intValue() - 1;
            } else {
                int best = -1;
                int bestRank = Integer.MAX_VALUE;

                for (int slot = 0; slot < PlayerInventory.getHotbarSize(); slot++) {
                    String path = itemPath(inventory.getStack(slot));
                    if (path.endsWith("_sword")) {
                        int rank = SWORD_RANK.length;

                        for (int i = 0; i < SWORD_RANK.length; i++) {
                            if (path.startsWith(SWORD_RANK[i])) {
                                rank = i;
                                break;
                            }
                        }

                        if (rank < bestRank) {
                            bestRank = rank;
                            best = slot;
                        }
                    }
                }

                return best;
            }
        }

        private int findApple(PlayerInventory inventory) {
            int chosen = tpAppleSlot.get().intValue() - 1;
            if (chosen >= 0 && chosen < PlayerInventory.getHotbarSize()) {
                ItemStack stack = inventory.getStack(chosen);
                if (stack.isOf(Items.GOLDEN_APPLE) || stack.isOf(Items.ENCHANTED_GOLDEN_APPLE)) {
                    return chosen;
                }
            }

            int normal = -1;
            int enchanted = -1;

            for (int slot = 0; slot < PlayerInventory.getHotbarSize(); slot++) {
                ItemStack stack = inventory.getStack(slot);
                if (stack.isOf(Items.ENCHANTED_GOLDEN_APPLE) && enchanted < 0) {
                    enchanted = slot;
                } else if (stack.isOf(Items.GOLDEN_APPLE) && normal < 0) {
                    normal = slot;
                }
            }

            if (tpEnchantedFirst.get()) {
                return enchanted >= 0 ? enchanted : normal;
            } else {
                return normal >= 0 ? normal : enchanted;
            }
        }

        private static String itemPath(ItemStack stack) {
            return stack.isEmpty() ? "" : Registries.ITEM.getId(stack.getItem()).getPath();
        }

        private boolean wantsToEat(ClientPlayerEntity player, long now) {
            float health = player.getHealth();
            return tpEatBelow.get().floatValue() > 0.0F
                && health > 0.0F
                && health < tpEatBelow.get().floatValue() * 2.0F
                && now - this.lastEatAt >= (long)(tpEatCooldown.get().floatValue() * 1000.0F)
                && this.findApple(player.getInventory()) >= 0;
        }

        private boolean keepForBot(int index, ItemStack stack) {
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            return tpAttack.get() && player != null && index == this.findSword(player.getInventory())
                ? true
                : tpEatBelow.get().floatValue() > 0.0F && (stack.isOf(Items.GOLDEN_APPLE) || stack.isOf(Items.ENCHANTED_GOLDEN_APPLE));
        }

        private void onSellCommand() {
            this.lastSendAt = System.currentTimeMillis();
            this.lastTargetCounted = true;
        }

        private boolean startEating(MinecraftClient mc, ClientPlayerEntity player, long now) {
            if (!this.eating && !(tpEatBelow.get().floatValue() <= 0.0F) && mc.currentScreen == null) {
                float health = player.getHealth();
                if (!(health <= 0.0F) && !(health >= tpEatBelow.get().floatValue() * 2.0F) && now - this.lastEatAt >= (long)(tpEatCooldown.get().floatValue() * 1000.0F)) {
                    this.lastEatAt = now;
                    int slot = this.findApple(player.getInventory());
                    if (slot < 0) {
                        if (!this.warnedNoApple) {
                            this.warnedNoApple = true;
                            this.info(ModuleChat.body().warn("Low health but no golden apple in the hotbar."));
                        }

                        return false;
                    } else {
                        player.getInventory().setSelectedSlot(slot);
                        this.eating = true;
                        this.eatTicks = 0;
                        this.eatStarted = false;
                        this.eatStartHealth = health;
                        mc.options.useKey.setPressed(true);
                        return true;
                    }
                } else {
                    return false;
                }
            } else {
                return false;
            }
        }

        private boolean tickEating(MinecraftClient mc, ClientPlayerEntity player, long now) {
            if (!this.eating) {
                return false;
            } else {
                this.eatTicks++;
                if (player.isUsingItem()) {
                    this.eatStarted = true;
                    if (this.eatTicks < 40) {
                        mc.options.useKey.setPressed(true);
                        return true;
                    }
                } else if (!this.eatStarted && this.eatTicks < 40) {
                    mc.options.useKey.setPressed(true);
                    return true;
                }

                this.stopEating(mc);
                this.lastEatAt = now;
                if (this.eatStarted) {
                    this.totalEaten++;
                    this.info(
                        ModuleChat.body()
                            .text("Ate a golden apple (")
                            .value(String.format(Locale.ROOT, "%.1f", this.eatStartHealth / 2.0F))
                            .text(" -> ")
                            .value(String.format(Locale.ROOT, "%.1f", player.getHealth() / 2.0F))
                            .text(" hearts).")
                    );
                }

                if (tpAttack.get()) {
                    this.equipSword(player);
                }

                return false;
            }
        }

        private void stopEating(MinecraftClient mc) {
            if (this.eating) {
                this.eating = false;
                mc.options.useKey.setPressed(Crystals.isPhysicallyDown(mc, mc.options.useKey));
            }
        }

        private List<String> letterList() {
            List<String> parsed = parseLetters(tpLetters.get());
            if (tpOrder.get() == TpOrder.Z_to_A) {
                Collections.reverse(parsed);
            }

            if (!tpNumbers.get()) {
                return parsed;
            } else {
                List<String> out = new ArrayList<>();

                for (int i = 0; i < "0123456789_".length(); i++) {
                    out.add(String.valueOf("0123456789_".charAt(i)));
                }

                out.addAll(parsed);
                return out;
            }
        }

        static List<String> parseLetters(String raw) {
            String spec = raw == null ? "" : raw.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
            Set<String> out = new LinkedHashSet<>();

            for (String part : spec.split(",")) {
                if (part.length() == 3 && part.charAt(1) == '-' && isAz(part.charAt(0)) && isAz(part.charAt(2))) {
                    char from = part.charAt(0);
                    char to = part.charAt(2);
                    int step = from <= to ? 1 : -1;

                    for (char c = from; c != to + step; c = (char)(c + step)) {
                        out.add(String.valueOf(c));
                    }
                } else {
                    for (int i = 0; i < part.length(); i++) {
                        if (isAz(part.charAt(i))) {
                            out.add(String.valueOf(part.charAt(i)));
                        }
                    }
                }
            }

            if (out.isEmpty()) {
                for (char c = 'a'; c <= 'z'; c++) {
                    out.add(String.valueOf(c));
                }
            }

            return new ArrayList<>(out);
        }

        private static boolean isAz(char c) {
            return c >= 'a' && c <= 'z';
        }

        private String firstLetter() {
            List<String> list = this.letterList();
            String wanted = tpStartLetter.get().trim().toLowerCase(Locale.ROOT);
            if (!wanted.isEmpty()) {
                String first = wanted.substring(0, 1);
                if (list.contains(first)) {
                    return first;
                }
            }

            return list.get(0);
        }

        private static List<String> subPrefixes(String letter) {
            List<String> out = new ArrayList<>("abcdefghijklmnopqrstuvwxyz0123456789_".length());

            for (int i = 0; i < "abcdefghijklmnopqrstuvwxyz0123456789_".length(); i++) {
                out.add(letter + "abcdefghijklmnopqrstuvwxyz0123456789_".charAt(i));
            }

            return out;
        }

        private String partialFor(String prefix) {
            return tpCommand.get().toString() + " " + (tpBedrock.get() ? "." : "") + prefix;
        }

        private List<String> namesForPrefix(List<String> answer, String prefix) {
            String wanted = stripDots(prefix).toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();

            for (String raw : answer) {
                String name = cleanName(this.stripCommand(raw));
                if (validName(name) && stripDots(name).toLowerCase(Locale.ROOT).startsWith(wanted)) {
                    out.add(name);
                }
            }

            return out;
        }

        private boolean matchesLetter(String name, String prefix) {
            String core = tpBedrock.get() ? stripDots(name) : name;
            return tpBedrock.get() && core.length() == name.length()
                ? false
                : !core.isEmpty() && core.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT));
        }

        private String stripCommand(String text) {
            String t = text == null ? "" : text.trim();
            String low = t.toLowerCase(Locale.ROOT);
            String cmd = tpCommand.get().toString();

            for (String prefix : new String[]{"/" + cmd + " ", cmd + " ", "/tpahere ", "tpahere ", "/tpa ", "tpa "}) {
                if (low.startsWith(prefix)) {
                    t = t.substring(prefix.length()).trim();
                    break;
                }
            }

            int space = t.indexOf(32);
            if (space > 0) {
                t = t.substring(0, space);
            }

            return t.replaceAll("^[\"']|[\"']$", "");
        }

        private static String cleanName(String name) {
            return FORMATTING.matcher(name == null ? "" : name).replaceAll("").trim();
        }

        private static boolean validName(String name) {
            return name != null && VALID_NAME.matcher(name).matches() && !stripDots(name).isEmpty();
        }

        private static boolean isLetter(String prefix) {
            return !prefix.isEmpty() && isAz(prefix.charAt(0));
        }

        private static String stripDots(String name) {
            int i = 0;

            while (i < name.length() && name.charAt(i) == '.') {
                i++;
            }

            return name.substring(i);
        }

        private static String normalizeIgn(String name) {
            return name == null ? "" : stripDots(cleanName(name)).toLowerCase(Locale.ROOT);
        }

        private static String key(String name) {
            return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        }

        private static boolean sameIgn(String a, String b) {
            String x = normalizeIgn(a);
            return !x.isEmpty() && x.equals(normalizeIgn(b));
        }

        private boolean isSelf(String name) {
            return !this.selfName.isEmpty() && this.selfName.equals(normalizeIgn(name));
        }

        private static boolean isFriend(String name) {
            Friends friends = Friends.get();
            return friends.get(name) != null || friends.get(stripDots(name)) != null || friends.get("." + stripDots(name)) != null;
        }

        private boolean blacklisted(String name) {
            String wanted = normalizeIgn(name);
            if (wanted.isEmpty()) {
                return false;
            } else {
                for (String entry : tpNeverRequest.get()) {
                    if (wanted.equals(normalizeIgn(entry))) {
                        return true;
                    }
                }

                return false;
            }
        }

        private boolean excluded(String name) {
            return name == null || this.isSelf(name) || isFriend(name) || this.blacklisted(name);
        }

        private long delayMs() {
            return (long)(tpDelay.get().floatValue() * 1000.0F);
        }

        private String orderLabel() {
            List<String> parsed = parseLetters(tpLetters.get());
            String head = tpNumbers.get() ? "0-9_ " : "";
            if (tpOrder.get() == TpOrder.Random) {
                return "random " + head + (parsed.size() < 26 ? String.join("", parsed).toUpperCase(Locale.ROOT) : "A-Z");
            } else if (parsed.size() < 26) {
                if (tpOrder.get() == TpOrder.Z_to_A) {
                    Collections.reverse(parsed);
                }

                return head + String.join("", parsed).toUpperCase(Locale.ROOT);
            } else {
                return head + (tpOrder.get() == TpOrder.Z_to_A ? "Z to A" : "A to Z");
            }
        }

        private static String formatSeconds(long ms) {
            return ms % 1000L == 0L ? ms / 1000L + "s" : String.format(Locale.ROOT, "%.2fs", ms / 1000.0);
        }

        private String statsText() {
            StringBuilder text = new StringBuilder("Sent ")
                .append(this.totalSent)
                .append(", offline ")
                .append(this.totalOffline)
                .append(", disabled ")
                .append(this.totalDisabled);
            if (this.totalJoiners > 0) {
                text.append(", new players ").append(this.totalJoiners);
            }

            if (this.totalArrivals > 0) {
                text.append(", arrivals ").append(this.totalArrivals);
            }

            if (this.totalHits > 0) {
                text.append(", hits ").append(this.totalHits);
            }

            if (this.totalEaten > 0) {
                text.append(", apples ").append(this.totalEaten);
            }

            if (this.totalDeaths > 0) {
                text.append(", deaths ").append(this.totalDeaths);
            }

            return text.append('.').toString();
        }

        private void info(ModuleChat.Body body) {
            ModuleChat.send(PvpBot.this, body);
        }
        private static final class Bucket {
            List<String> names = List.of();
            List<String> unused = new ArrayList<>();
            boolean scanned;
            long at;
        }
        private final class Collector {
            final String letter;
            boolean split;
            boolean timedOut;
            List<String> names = List.of();
            private boolean started;
            private int mainId = -1;
            private long mainUntil;
            private final List<String> raw = new ArrayList<>();
            private List<String> subs;
            private int subIndex;
            private final List<TpaHereBot.Inflight> inflight = new ArrayList<>();

            Collector(String letter) {
                this.letter = letter;
            }

            boolean step(ClientPlayNetworkHandler connection, long now) {
                if (!this.started) {
                    this.started = true;
                    this.split = TpaHereBot.this.splitLetters.contains(this.letter);
                    if (!this.split) {
                        this.mainId = TpaHereBot.this.completions.fire(TpaHereBot.this.partialFor(this.letter));
                        this.mainUntil = now + (TpaHereBot.this.localNames(connection, this.letter).isEmpty() ? 5000L : 3000L);
                        if (this.mainId < 0) {
                            this.timedOut = true;
                        }
                    }
                }

                if (this.mainId >= 0) {
                    List<String> answer = TpaHereBot.this.completions.poll(this.mainId);
                    if (answer == null && now < this.mainUntil) {
                        return false;
                    }

                    TpaHereBot.this.completions.forget(this.mainId);
                    this.mainId = -1;
                    if (answer == null) {
                        this.timedOut = true;
                    } else {
                        this.raw.addAll(TpaHereBot.this.namesForPrefix(answer, this.letter));
                        if (answer.size() >= 990) {
                            this.split = true;
                            TpaHereBot.this.splitLetters.add(this.letter);
                        }
                    }
                }

                if (this.split) {
                    if (this.subs == null) {
                        this.subs = TpaHereBot.subPrefixes(this.letter);
                    }

                    if (!this.stepSplit(now)) {
                        return false;
                    }

                    this.timedOut = this.timedOut && this.raw.isEmpty();
                }

                this.raw.addAll(TpaHereBot.this.localNames(connection, this.letter));
                Set<String> seen = new HashSet<>();
                List<String> out = new ArrayList<>();

                for (String candidate : this.raw) {
                    String name = TpaHereBot.cleanName(TpaHereBot.this.stripCommand(candidate));
                    if (TpaHereBot.validName(name) && TpaHereBot.this.matchesLetter(name, this.letter) && seen.add(TpaHereBot.key(name))) {
                        out.add(name);
                    }
                }

                this.names = out;
                return true;
            }

            private boolean stepSplit(long now) {
                while (this.subIndex < this.subs.size() && this.inflight.size() < 6) {
                    String prefix = this.subs.get(this.subIndex++);
                    int id = TpaHereBot.this.completions.fire(TpaHereBot.this.partialFor(prefix));
                    if (id >= 0) {
                        this.inflight.add(new TpaHereBot.Inflight(id, prefix, now));
                    }
                }

                this.inflight.removeIf(request -> {
                    List<String> answer = TpaHereBot.this.completions.poll(request.id());
                    if (answer != null) {
                        this.raw.addAll(TpaHereBot.this.namesForPrefix(answer, request.prefix()));
                    } else if (now - request.at() <= 4000L) {
                        return false;
                    }

                    TpaHereBot.this.completions.forget(request.id());
                    return true;
                });
                return this.subIndex >= this.subs.size() && this.inflight.isEmpty();
            }
        }
        private final class Delivery {
            final String name;
            final boolean joiner;
            boolean stale;
            int probeId = -1;
            long probeAt;
            boolean finalWait;
            long finalUntil;

            Delivery(String name, boolean joiner) {
                this.name = name;
                this.joiner = joiner;
            }

            TpaHereBot.Result step(ClientPlayNetworkHandler connection, long now) {
                if (this.stale) {
                    this.stale = false;
                    TpaHereBot.this.completions.forget(this.probeId);
                    this.probeId = -1;
                    this.finalWait = false;
                }

                if (TpaHereBot.this.excluded(this.name)) {
                    return TpaHereBot.Result.SKIPPED;
                } else {
                    if (tpSkipOffline.get() && !TpaHereBot.this.onlineCheckOff && this.probeId < 0 && !this.finalWait) {
                        this.probeId = TpaHereBot.this.completions.fire(tpCommand.get().toString() + " " + this.name);
                        this.probeAt = now;
                    }

                    if (now < TpaHereBot.this.lastSendAt + TpaHereBot.this.delayMs()) {
                        if (this.probeId >= 0
                            && Boolean.FALSE.equals(TpaHereBot.this.probeAnswer(TpaHereBot.this.completions.poll(this.probeId), this.name))) {
                            TpaHereBot.this.completions.forget(this.probeId);
                            TpaHereBot.this.totalOffline++;
                            TpaHereBot.this.noteProbe(false);
                            return TpaHereBot.Result.SKIPPED;
                        } else {
                            return TpaHereBot.Result.WAIT;
                        }
                    } else {
                        if (this.probeId >= 0) {
                            if (!this.finalWait) {
                                this.finalWait = true;
                                if (now - this.probeAt > 4000L) {
                                    TpaHereBot.this.completions.forget(this.probeId);
                                    this.probeId = TpaHereBot.this.completions.fire(tpCommand.get().toString() + " " + this.name);
                                    this.probeAt = now;
                                    this.finalUntil = now + 700L;
                                } else {
                                    this.finalUntil = now + Math.max(100L, 700L - (now - this.probeAt));
                                }
                            }

                            List<String> answer = TpaHereBot.this.completions.poll(this.probeId);
                            if (answer == null && now < this.finalUntil) {
                                return TpaHereBot.Result.WAIT;
                            }

                            TpaHereBot.this.completions.forget(this.probeId);
                            this.probeId = -1;
                            Boolean online = TpaHereBot.this.probeAnswer(answer, this.name);
                            TpaHereBot.this.noteProbe(online);
                            if (Boolean.FALSE.equals(online)) {
                                TpaHereBot.this.totalOffline++;
                                return TpaHereBot.Result.SKIPPED;
                            }
                        }

                        TpaHereBot.this.send(connection, this.name, this.joiner, now);
                        return TpaHereBot.Result.SENT;
                    }
                }
            }
        }
        private record Inflight(int id, String prefix, long at) {
        }
        private record Near(AbstractClientPlayerEntity player, String name, double distance) {
        }
        private static enum Phase {
            DETECT,
            COLLECT,
            SEND,
            PICK;
        }
        private static enum Result {
            WAIT,
            SENT,
            SKIPPED;
        }
    }
}
