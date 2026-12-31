package shama.addon.modules;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import net.minecraft.util.math.BlockPos;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.network.packet.s2c.play.InventoryS2CPacket;
import net.minecraft.network.packet.s2c.play.OpenScreenS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.util.math.ChunkPos;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongListIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.Renderer3D;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.AutoReconnect;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.s2c.play.BundleS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityTrackerUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ExplosionS2CPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.ParticleS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundFromEntityS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket.Action;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket.Entry;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRemoveS2CPacket;
import net.minecraft.network.packet.s2c.play.TeamS2CPacket.Operation;
import net.minecraft.network.packet.s2c.play.TeamS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.scoreboard.Team;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableTextContent;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.ColorHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.World;
import net.minecraft.world.dimension.DimensionTypes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import shama.addon.detect.HiddenPlayers.AntiVanishHeuristics;
import shama.addon.detect.HiddenPlayers.AntiVanishText;
import shama.addon.detect.HiddenPlayers.ChallengeToast;
import shama.addon.detect.HiddenPlayers.ChunkAreas;
import shama.addon.detect.HiddenPlayers.ChunkLightSnapshot;
import shama.addon.detect.HiddenPlayers.PlayerBypassAutoRtp;
import shama.addon.detect.HiddenPlayers.PlayerBypassLightTracker;
import shama.addon.detect.HiddenPlayers.SimulationSignals;
import shama.addon.detect.HiddenPlayers.VisibleChunkCache;
import shama.addon.detect.Staff.NameFilter;
import shama.addon.detect.Staff.ShardTracker;
import shama.addon.detect.Staff.StaffGhost;
import shama.addon.util.Bridge.ModuleChat;
import shama.addon.util.Bridge;

/** Hidden Player Detect — spots players moving around underground by the traces their movement leaves behind. */
public class HiddenPlayerDetect extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgInventory = settings.createGroup("Inventory");
    private final Setting<Integer> confirmThreshold = sgInventory.add(new IntSetting.Builder().name("confirm-threshold").description("Score needed to confirm a chunk.").defaultValue(3).min(2).sliderMax(15).build());
    private final Setting<Boolean> chat = sgGeneral.add(new BoolSetting.Builder().name("chat").description("Print a message in chat.").defaultValue(true).build());
    private final Setting<SettingColor> color = sgGeneral.add(new ColorSetting.Builder().name("color").description("Highlight colour.").defaultValue(new SettingColor(255, 40, 40, 120)).build());

    // ===== vanished / spectator staff: they are invisible, but they still take up a slot =====
    private final SettingGroup sgVanish = settings.createGroup("Vanished Staff");


    private final SettingGroup sgPb = settings.createGroup("Player bypass");
    private final Setting<Boolean> playerBypass = sgPb.add(new BoolSetting.Builder().name("player-bypass").description("Find hidden players from chunk light data and from chunks that keep ticking outside your simulation distance; flagged chunks are highlighted as columns. Can disconnect or RTP around on its own.").defaultValue(false).build());
    private final Setting<Integer> pbOpacity = sgPb.add(new IntSetting.Builder().name("opacity").description("How strong the chunk highlights are (10-255).").defaultValue(140).range(10, 255).sliderRange(10, 255).visible(playerBypass::get).build());
    private final Setting<Boolean> pbTracers = sgPb.add(new BoolSetting.Builder().name("tracers").description("Draw a line from your crosshair to each flagged area.").defaultValue(false).visible(playerBypass::get).build());
    private final Setting<Integer> pbSensitivity = sgPb.add(new IntSetting.Builder().name("sens").description("How readily a chunk counts as a hidden player's (higher flags more).").defaultValue(5).range(1, 10).sliderRange(1, 10).visible(playerBypass::get).build());
    private final Setting<Boolean> pbSound = sgPb.add(new BoolSetting.Builder().name("sound").description("Play a sound when a hidden player is spotted.").defaultValue(true).visible(playerBypass::get).build());
    private final Setting<Boolean> pbShowCoordinates = sgPb.add(new BoolSetting.Builder().name("show-coordinates").description("Include the coordinates in alerts.").defaultValue(true).visible(playerBypass::get).build());
    private final Setting<Boolean> pbDisconnect = sgPb.add(new BoolSetting.Builder().name("disconnect-on-spotted").description("Leave the server as soon as a hidden player is spotted.").defaultValue(false).visible(playerBypass::get).build());
    private final Setting<Boolean> pbAutoRtp = sgPb.add(new BoolSetting.Builder().name("auto-rtp").description("Keep using /rtp, scanning each spot for a few seconds, until a hidden player turns up.").defaultValue(false).visible(playerBypass::get).onChanged(v -> this.bypass.autoRtpChanged()).build());
    private final Setting<String> pbRtpCommand = sgPb.add(new StringSetting.Builder().name("rtp-command").description("RTP command to send, without the slash.").defaultValue("rtp").visible(() -> playerBypass.get() && pbAutoRtp.get()).build());
    private final Setting<Double> pbRtpScanTime = sgPb.add(new DoubleSetting.Builder().name("rtp-scan-time").description("Seconds to scan each spot before the next RTP.").defaultValue(5).range(2, 30).sliderRange(2, 30).decimalPlaces(1).visible(() -> playerBypass.get() && pbAutoRtp.get()).build());
    private final Setting<Double> pbRtpDelay = sgPb.add(new DoubleSetting.Builder().name("rtp-delay").description("Least seconds between RTPs.").defaultValue(6).range(3, 120).sliderRange(3, 120).decimalPlaces(1).visible(() -> playerBypass.get() && pbAutoRtp.get()).build());
    private final Setting<Double> pbRtpTimeout = sgPb.add(new DoubleSetting.Builder().name("rtp-max-timeout").description("Seconds to wait for an RTP to land before trying again.").defaultValue(10).range(3, 60).sliderRange(3, 60).decimalPlaces(0).visible(() -> playerBypass.get() && pbAutoRtp.get()).build());
    private final Setting<Double> pbRtpMax = sgPb.add(new DoubleSetting.Builder().name("rtp-max").description("Stop after this many RTPs (0 = never).").defaultValue(100).range(0, 500).sliderRange(0, 500).decimalPlaces(0).visible(() -> playerBypass.get() && pbAutoRtp.get()).build());
    private final Setting<Boolean> pbRtpStopOnSuspect = sgPb.add(new BoolSetting.Builder().name("rtp-stop-on-suspect").description("Stop auto RTP on a weaker suspect hit as well, not only a clear one.").defaultValue(false).visible(() -> playerBypass.get() && pbAutoRtp.get()).build());
    private final Setting<String> pbRtpMenuItem = sgPb.add(new StringSetting.Builder().name("rtp-menu-item").description("If the RTP command opens a menu, the item to click in it, e.g. overworld.").defaultValue("").visible(() -> playerBypass.get() && pbAutoRtp.get()).build());


    private final SettingGroup sgAv = settings.createGroup("Anti vanish");
    private final Setting<Boolean> antiVanish = sgAv.add(new BoolSetting.Builder().name("anti-vanish").description("Work out which players are vanished on DonutSMP from tab-list changes, chat, sounds, block changes, particles and entity traces, and tell you who and why. Uses the DonutSMP staff list in staff-detector++ when it is on.").defaultValue(false).build());
    private final Setting<Boolean> vanishList = sgAv.add(new BoolSetting.Builder().name("vanish-list").description("Show the old client's on-screen list of who is vanished and why: up to four rows, alerts in red.").defaultValue(true).visible(antiVanish::get).build());
    private final Setting<Integer> vanishListX = sgAv.add(new IntSetting.Builder().name("vanish-list-x").description("List position from the left of the screen.").defaultValue(4).min(0).max(3840).sliderRange(0, 800).visible(() -> antiVanish.get() && vanishList.get()).build());
    private final Setting<Integer> vanishListY = sgAv.add(new IntSetting.Builder().name("vanish-list-y").description("List position from the top of the screen.").defaultValue(40).min(0).max(2160).sliderRange(0, 600).visible(() -> antiVanish.get() && vanishList.get()).build());

    private final Setting<Boolean> countMismatch = sgVanish.add(new BoolSetting.Builder()
        .name("containers-opening")
        .description("Watch for chests and doors opening near you with nobody visible to have opened them. The server has to send the opening animation so your client can draw it, and it carries the exact position — so an invisible staff member rifling through a chest announces where they are standing.")
        .defaultValue(true).build());

    private final Setting<Boolean> soundsNoSource = sgVanish.add(new BoolSetting.Builder()
        .name("unexplained-sounds")
        .description("Watch for player noises — footsteps, doors, containers, breaking blocks — arriving from places where nobody is visible. A spectator makes no sound, but staff watching in survival do, and the sound carries a position even when the player does not.")
        .defaultValue(true).build());

    private final Setting<Integer> soundRadius = sgVanish.add(new IntSetting.Builder()
        .name("attribute-radius")
        .description("How close a visible player has to be for a nearby signal to be put down to them. Anything happening further than this from every player you can see is unexplained, and that is the whole basis of this group.")
        .defaultValue(24).min(4).max(128).sliderRange(8, 64).build());

    private final Setting<Boolean> entityGaps = sgVanish.add(new BoolSetting.Builder()
        .name("unseen-entities")
        .description("Watch the entity numbers the server hands out. They climb steadily, so a jump means entities were created near you that you were never shown — which is what happens when somebody hidden moves into range.")
        .defaultValue(false).build());

    private final Setting<Integer> gapSize = sgVanish.add(new IntSetting.Builder()
        .name("min-gap")
        .description("How big a jump in those numbers has to be before it counts. Small gaps happen naturally from arrows and dropped items.")
        .defaultValue(40).min(5).max(500).sliderRange(10, 150).visible(entityGaps::get).build());

    private final Setting<Boolean> ghostChunks = sgVanish.add(new BoolSetting.Builder()
        .name("chunks-held-open")
        .description("Watch for ground staying loaded with nobody visible near it. A spectator still holds chunks open exactly like a normal player, and that is the one thing vanishing cannot hide — it is the strongest signal here.")
        .defaultValue(true).build());

    private final Setting<Boolean> vanishChat = sgVanish.add(new BoolSetting.Builder()
        .name("report-vanished")
        .description("Say in chat when one of these trips.").defaultValue(true).build());

    private long prevChunkAt;
    private int chunkStreak;
    private int lastEntityId = -1;
    private long lastVanishAlert;

    private final Map<Long, Integer> scores = new ConcurrentHashMap<>();

    public HiddenPlayerDetect() { super(shama.addon.ShamaAddon.HUNT, "hidden-player-detect++", "Spots players moving around underground where you can't see them, by picking up the traces their movement leaves behind. Also finds hidden players from light data and chunks that keep ticking (player bypass), and works out who is vanished (anti vanish)."); }

    @Override public void onActivate() { scores.clear(); prevChunkAt = 0; chunkStreak = 0; lastEntityId = -1; active = this; bypassWasOn = false; vanishWasOn = false; }
    @Override public void onDeactivate() { scores.clear(); if (bypassWasOn) bypass.onDisable(); if (vanishWasOn) vanish.onDisable(); bypassWasOn = vanishWasOn = false; lightInbox.clear(); active = null; }

    private void addScore(long key, int delta, String reason) {
        int wasConfirmed = scores.getOrDefault(key, 0);
        int now = wasConfirmed + delta;
        scores.put(key, now);
        if (wasConfirmed < confirmThreshold.get() && now >= confirmThreshold.get() && chat.get()) {
            ChunkPos cp = new ChunkPos(key);
            shama.addon.util.Chat.info("[HiddenPlayerDetect] underground activity at %d, %d (%s)", cp.x, cp.z, reason);
        }
    }

    /** Alert about a vanished player, rate-limited so one cause cannot spam. */
    private void vanishAlert(String why) {
        long now = System.currentTimeMillis();
        if (now - lastVanishAlert < 15000) return;
        lastVanishAlert = now;
        if (vanishChat.get()) shama.addon.util.Chat.warning("[HiddenPlayerDetect] %s", why);
    }

    /** Nobody visible within the radius of this position. */
    private boolean nobodyNear(double x, double y, double z) {
        if (mc.world == null || mc.player == null) return false;
        double r = soundRadius.get(), r2 = r * r;
        for (var p : mc.world.getPlayers()) {
            if (p.squaredDistanceTo(x, y, z) <= r2) return false;
        }
        return true;
    }

    /** Ground staying loaded with nobody visible: a spectator holds chunks open like anyone else. */
    @EventHandler
    private void onGhostChunks(meteordevelopment.meteorclient.events.world.ChunkDataEvent event) {
        if (!ghostChunks.get() || mc.world == null || mc.player == null) return;
        long now = System.currentTimeMillis();
        var self = shama.addon.util.SelfActivity.INSTANCE;
        // Ground streams back at full speed after a pearl or teleport, and ground you only just left
        // is still in the server's memory because of you. Neither says anything about anybody else.
        if (self.teleportedWithin(6000)) { chunkStreak = 0; prevChunkAt = now; return; }
        if (self.leftRecently(event.chunk().getPos().toLong(), 10 * 60_000L)) { prevChunkAt = now; return; }
        if (prevChunkAt > 0 && now - prevChunkAt <= 3) {
            if (++chunkStreak >= 24) {
                chunkStreak = 0;
                vanishAlert("ground here is being held open with nobody visible — somebody is watching");
            }
        } else chunkStreak = 0;
        prevChunkAt = now;
    }

    @EventHandler
    private void onVanishPackets(PacketEvent.Receive event) {
        if (mc.world == null || mc.player == null || mc.getNetworkHandler() == null) return;

        // A container or door opening is drawn client-side, so the server must send it with a real
        // position. Nobody visible to have opened it means somebody is standing there unseen.
        if (countMismatch.get()
            && event.packet instanceof net.minecraft.network.packet.s2c.play.BlockEventS2CPacket be) {
            try {
                BlockPos p = be.getPos();
                if (nobodyNear(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5))
                    vanishAlert(String.format("something opened at %d, %d, %d with nobody in sight",
                        p.getX(), p.getY(), p.getZ()));
            } catch (Throwable ignored) {}
        }

        // player noises with nobody around to have made them
        if (soundsNoSource.get()
            && event.packet instanceof net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket p
            && !shama.addon.util.SelfActivity.INSTANCE.pearlInFlight()) {
            // a pearl you threw lands with a sound where you are not standing yet; that one is yours
            try {
                // position only: naming the sound needs an API this build cannot confirm, and the
                // position is the part that matters anyway
                if (nobodyNear(p.getX(), p.getY(), p.getZ()) && mc.player.squaredDistanceTo(
                        p.getX(), p.getY(), p.getZ()) > (double) soundRadius.get() * soundRadius.get())
                    vanishAlert(String.format("sound at %.0f, %.0f, %.0f with nobody in sight",
                        p.getX(), p.getY(), p.getZ()));
            } catch (Throwable ignored) {}
        }

        // entity numbers climbing faster than the entities you were shown
        if (entityGaps.get()
            && event.packet instanceof net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket p) {
            try {
                int id = p.getEntityId();
                if (lastEntityId > 0 && id - lastEntityId >= gapSize.get())
                    vanishAlert((id - lastEntityId) + " entities were created that you were never shown");
                if (id > lastEntityId) lastEntityId = id;
            } catch (Throwable ignored) {}
        }
    }

    @EventHandler
    private void onReceive(PacketEvent.Receive event) {
        if (mc.player == null || mc.world == null) return;
        // rubberband: server correcting your position while you weren't moving fast = something loaded nearby.
        // Checked a tick later, once the correction has been applied, so its size is known.
        if (event.packet instanceof PlayerPositionLookS2CPacket) {
            pendingRubberband = new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                shama.addon.util.SelfActivity.INSTANCE.groundSpeed(), shama.addon.util.SelfActivity.INSTANCE.ownTeleportExpected() ? 1 : 0};
        }
        // a container screen opened below Y0 nearby (loot correlation)
        else if (event.packet instanceof OpenScreenS2CPacket && someoneElsesStorage()) {
            addScore(storageChunk(), 2, "SCREEN_OPEN_Y<0");
        }
        // inventory contents pushed for an open container below Y0 = confirmed loot/storage nearby.
        // Window 0 is your own inventory, which the server resends on joining, respawning and more.
        else if (event.packet instanceof InventoryS2CPacket inv && inv.syncId() != 0 && someoneElsesStorage()) {
            addScore(storageChunk(), 5, "LOOT_CONTENTS");
        }
    }

    /** The position-correction waiting to be judged, as {x, y, z, speed, ownTeleport}. */
    private volatile double[] pendingRubberband;

    /**
     * Judge a correction once it has landed. Your own pearls, chorus fruit, respawns and world
     * changes all arrive as the same packet, and so does any teleport — those move you a long way.
     * A real rubberband is a small shove back while you were moving at walking pace.
     */
    @EventHandler
    private void onTickRubberband(meteordevelopment.meteorclient.events.world.TickEvent.Post event) {
        double[] r = pendingRubberband;
        if (r == null || mc.player == null) return;
        pendingRubberband = null;
        double dx = mc.player.getX() - r[0], dy = mc.player.getY() - r[1], dz = mc.player.getZ() - r[2];
        double moved = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (r[4] == 1) return;                 // a pearl, chorus fruit, respawn or new world of yours
        if (moved > 8) return;                 // a teleport, not a correction
        if (r[3] > 0.45) return;               // you were going faster than sprinting; that is on you
        if (mc.player.isGliding() || mc.player.hasVehicle()) return;
        addScore(mc.player.getChunkPos().toLong(), 1, "RUBBERBAND");
    }

    /**
     * The container just opened is underground and not one of yours. Your ender chest is always
     * yours, and so is anything you placed yourself this session; opening those says nothing about
     * anybody else.
     */
    private boolean someoneElsesStorage() {
        if (mc.world == null || mc.player == null) return false;
        BlockPos at = shama.addon.util.SelfActivity.INSTANCE.lastClicked(3000);
        if (at == null) return false;                     // not a block you opened (a villager, your own bag)
        if (at.getY() >= 0) return false;
        if (shama.addon.util.SelfActivity.INSTANCE.placedByMe(at)) return false;
        var block = mc.world.getBlockState(at).getBlock();
        return block != net.minecraft.block.Blocks.ENDER_CHEST
            && block instanceof net.minecraft.block.BlockWithEntity;
    }

    private long storageChunk() {
        BlockPos at = shama.addon.util.SelfActivity.INSTANCE.lastClicked(3000);
        return at != null ? new ChunkPos(at).toLong() : mc.player.getChunkPos().toLong();
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (scores.isEmpty() || mc.world == null) return;
        var c = color.get();
        double bottom = mc.world.getBottomY(), top = 0;
        for (var e : scores.entrySet()) {
            if (e.getValue() < confirmThreshold.get()) continue;
            ChunkPos cp = new ChunkPos(e.getKey()); double x0 = cp.getStartX(), z0 = cp.getStartZ();
            event.renderer.box(x0, bottom, z0, x0 + 16, top, z0 + 16, new Color(c.r, c.g, c.b, 40), c, ShapeMode.Both, 0);
        }
    }

    // ------------------------------------------------------------------ player bypass and anti vanish

    private final PlayerBypass bypass = new PlayerBypass();
    private final AntiVanish vanish = new AntiVanish();
    private final Bridge.Inbox lightInbox = new Bridge.Inbox();
    private boolean bypassWasOn, vanishWasOn;
    private static volatile HiddenPlayerDetect active;

    static AntiVanish antiVanishInstance() {
        HiddenPlayerDetect m = active;
        return m != null && m.isActive() && m.antiVanish.get() ? m.vanish : null;
    }

    @EventHandler
    private void onPortTickPre(TickEvent.Pre event) {
        if (playerBypass.get()) {
            lightInbox.drain(PlayerBypassLightTracker::onPacketApplied);
            PlayerBypassLightTracker.onTick();
        } else {
            lightInbox.clear();
        }
    }

    @EventHandler
    private void onPortTickPost(TickEvent.Post event) {
        boolean b = playerBypass.get();
        if (b && !bypassWasOn) bypass.onEnable();
        else if (!b && bypassWasOn) bypass.onDisable();
        bypassWasOn = b;
        if (b) bypass.onTick();

        boolean v = antiVanish.get();
        if (v && !vanishWasOn) vanish.onEnable();
        else if (!v && vanishWasOn) vanish.onDisable();
        vanishWasOn = v;
        if (v) vanish.onTick();
    }

    @EventHandler
    private void onPortReceive(PacketEvent.Receive event) {
        if (playerBypass.get()) lightInbox.offer(event.packet);
        if (antiVanish.get() && vanishWasOn) vanish.onPacketReceiveNetty(event);
    }

    @EventHandler
    private void onPortSend(PacketEvent.Send event) {
        if (antiVanish.get() && vanishWasOn) vanish.onPacketSend(event);
    }

    @EventHandler
    private void onPortRender(Render3DEvent event) {
        if (playerBypass.get() && bypassWasOn) bypass.onRender3D(event);
    }

    /** Player bypass: finds hidden players from chunk light data and from chunks that keep ticking past your simulation distance, and can RTP around until it finds one. */
    final class PlayerBypass {
        private static final int RENDER_DISTANCE_CHUNKS = 16;
        private static final double MARKER_Y = 64.0;
        private static final float LINE_WIDTH = 2.0F;
        private static final int MARK_FILL_ALPHA = 34;
        private static final int BASE_COLOR = -2516480;
        private static final int SUSPECT_COLOR = -5766;
        private static final int ACTIVITY_COLOR = -11205;
        private static final int MEMORY_SECONDS = 45;
        private static final float FALLOFF = 0.3F;
        private static final float MIN_SOURCE = 0.5F;
        private static final int MAX_FOUND = 256;
        private static final int ALERT_SPACING = 4;
        private static final int PIN_SPACING = 1;
        private static final float FROZEN_NEIGHBOUR = 0.5F;
        private static final int REPORT_SOURCES = 4;
        private static final Logger LOGGER = LoggerFactory.getLogger("Shama");



        private final ChunkAreas chunkAreas = new ChunkAreas();
        private final VisibleChunkCache visibleChunks = new VisibleChunkCache(16);











        private final PlayerBypassAutoRtp autoRtpRunner = new PlayerBypassAutoRtp(
            HiddenPlayerDetect.this,
            pbAutoRtp,
            pbRtpCommand,
            pbRtpScanTime,
            pbRtpDelay,
            pbRtpTimeout,
            pbRtpMax,
            pbRtpStopOnSuspect,
            pbRtpMenuItem,
            pbSound,
            pbShowCoordinates
        );
        private final LongOpenHashSet peaks = new LongOpenHashSet();
        private final Map<RegistryKey<World>, LongLinkedOpenHashSet> foundByDimension = new HashMap<>();
        private LongLinkedOpenHashSet found = new LongLinkedOpenHashSet();
        private int session = -1;
        private final LongOpenHashSet shown = new LongOpenHashSet();
        private final Long2FloatOpenHashMap field = new Long2FloatOpenHashMap();
        private final Long2FloatOpenHashMap raw = new Long2FloatOpenHashMap();
        private int ticks;


        void autoRtpChanged() {
            if (HiddenPlayerDetect.this.isActive() && playerBypass.get()) {
                if (pbAutoRtp.get()) {
                    this.autoRtpRunner.start();
                } else {
                    this.autoRtpRunner.stopByUser();
                }
            }
        }

            void onEnable() {
            this.visibleChunks.invalidate();
            PlayerBypassLightTracker.setSpottedListener(this::onChunkSpotted);
            if (pbAutoRtp.get()) {
                this.autoRtpRunner.start();
            }

            this.foundByDimension.clear();
            this.found = new LongLinkedOpenHashSet();
            this.session = SimulationSignals.session();
            SimulationSignals.clear();
            this.configure();
        }

            void onDisable() {
            this.visibleChunks.invalidate();
            PlayerBypassLightTracker.setSpottedListener(null);
            this.autoRtpRunner.stopByUser();
            this.autoRtpRunner.forgetCooldown();
            pbAutoRtp.set(false);
            SimulationSignals.configure(false, 0, 0, true, 30);
            this.peaks.clear();
            this.foundByDimension.clear();
            this.found = new LongLinkedOpenHashSet();
            this.shown.clear();
            this.field.clear();
            this.raw.clear();
        }

        private void onChunkSpotted(int chunkX, int chunkZ) {
            this.spotted((chunkX << 4) + 8, (chunkZ << 4) + 8, new ItemStack(Items.PLAYER_HEAD));
        }

        private void spotted(int x, int z, ItemStack icon) {
            MinecraftClient mc = MinecraftClient.getInstance();
            boolean showPos = pbShowCoordinates.get();
            if (!this.autoRtpRunner.baseSpotted(x, z, pbDisconnect.get()) && HiddenPlayerDetect.this.chatFeedback) {
                ChallengeToast.addOrUpdate(icon, "Player Bypass", showPos ? Text.literal("at " + x + ", " + z) : Text.empty(), pbSound.get());
            }

            if (pbDisconnect.get()) {
                ClientPlayNetworkHandler connection = mc.getNetworkHandler();
                if (connection != null && connection.getConnection().isOpen()) {
                    ModuleChat.send(HiddenPlayerDetect.this, ModuleChat.body().text("Auto Disconnect ").warn("triggered"));
                    AutoReconnect reconnect = Modules.get().get(AutoReconnect.class);
                    if (reconnect != null && reconnect.isActive()) reconnect.toggle();
                    connection.getConnection().disconnect(Text.literal("[Player Bypass] Player detected" + (showPos ? " at " + x + ", " + z : "")));
                }
            }
        }

        private void configure() {
            SimulationSignals.configure(true, 0, 0, true, 45);
        }

        private static boolean netherOrEnd(World level) {
            RegistryKey<World> dimension = level.getRegistryKey();
            return dimension.equals(World.NETHER)
                || dimension.equals(World.END)
                || level.getDimensionEntry().matchesKey(DimensionTypes.THE_NETHER)
                || level.getDimensionEntry().matchesKey(DimensionTypes.THE_END)
                || !level.getDimension().comp_642();
        }

        private float threshold() {
            return 8.0F * (float)Math.pow(2.0, (5.0 - pbSensitivity.get().floatValue()) / 2.5);
        }

        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.world != null && mc.player != null) {
                if (this.session != SimulationSignals.session()) {
                    this.session = SimulationSignals.session();
                    this.foundByDimension.clear();
                    this.peaks.clear();
                    this.shown.clear();
                }

                this.found = this.foundByDimension.computeIfAbsent(mc.world.getRegistryKey(), key -> new LongLinkedOpenHashSet());
                this.configure();
                SimulationSignals.tick();
                if (netherOrEnd(mc.world)) {
                    SimulationSignals.dropPins();
                    this.shown.clear();
                } else {
                    this.drainPins();
                    if (++this.ticks % 5 == 0) {
                        this.collect(mc.player);
                        this.alert();
                        this.refreshShown(mc.player);
                    }
                }
            }
        }

        private void collect(ClientPlayerEntity self) {
            this.peaks.clear();
            this.field.clear();
            this.raw.clear();
            long now = SimulationSignals.now();
            int sim = SimulationSignals.simulation();
            int pcx = self.getBlockPos().getX() >> 4;
            int pcz = self.getBlockPos().getZ() >> 4;
            int start = SimulationSignals.ringStart();
            int view = SimulationSignals.view();
            int side = 2 * sim + 1;
            float[] weights = new float[side * side];
            float span = sim * 1.4143F + 1.0F;

            for (int dx = -sim; dx <= sim; dx++) {
                for (int dz = -sim; dz <= sim; dz++) {
                    weights[(dx + sim) * side + dz + sim] = 1.0F - 0.3F * (float)Math.sqrt(dx * dx + dz * dz) / span;
                }
            }

            ObjectIterator var24 = SimulationSignals.chunks().long2ObjectEntrySet().iterator();

            while (var24.hasNext()) {
                Long2ObjectMap.Entry<SimulationSignals.ChunkSignal> entry = (Long2ObjectMap.Entry<SimulationSignals.ChunkSignal>)var24.next();
                long key = entry.getLongKey();
                int cx = ChunkPos.getPackedX(key);
                int cz = ChunkPos.getPackedZ(key);
                int d = SimulationSignals.distance(cx, cz, pcx, pcz);
                if (d >= start && d <= view) {
                    float score = ((SimulationSignals.ChunkSignal)entry.getValue()).score(now);
                    if (!(score < 0.5F)) {
                        for (int dx = -sim; dx <= sim; dx++) {
                            for (int dz = -sim; dz <= sim; dz++) {
                                long area = ChunkPos.toLong(cx + dx, cz + dz);
                                this.field.addTo(area, score * weights[(dx + sim) * side + dz + sim]);
                                this.raw.addTo(area, score);
                            }
                        }
                    }
                }
            }

            LongIterator var25 = SimulationSignals.frozen().iterator();

            while (var25.hasNext()) {
                long frozen = (Long)var25.next();
                this.field.remove(frozen);
                this.raw.remove(frozen);
                int fx = ChunkPos.getPackedX(frozen);
                int fz = ChunkPos.getPackedZ(frozen);

                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        long near = ChunkPos.toLong(fx + dx, fz + dz);
                        if (this.field.containsKey(near)) {
                            this.field.put(near, this.field.get(near) * 0.5F);
                            this.raw.put(near, this.raw.get(near) * 0.5F);
                        }
                    }
                }
            }

            float threshold = this.threshold();
            ObjectIterator var29 = this.field.long2FloatEntrySet().iterator();

            while (var29.hasNext()) {
                it.unimi.dsi.fastutil.longs.Long2FloatMap.Entry entry = (it.unimi.dsi.fastutil.longs.Long2FloatMap.Entry)var29.next();
                long key = entry.getLongKey();
                if (!(this.raw.get(key) < threshold) && this.isPeak(key, entry.getFloatValue(), sim)) {
                    this.peaks.add(key);
                }
            }
        }

        private boolean isPeak(long key, float value, int reach) {
            int cx = ChunkPos.getPackedX(key);
            int cz = ChunkPos.getPackedZ(key);

            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    if (dx != 0 || dz != 0) {
                        long other = ChunkPos.toLong(cx + dx, cz + dz);
                        float near = this.field.get(other);
                        if (near > value || near == value && other < key) {
                            return false;
                        }
                    }
                }
            }

            return true;
        }

        private void drainPins() {
            SimulationSignals.Pin pin;
            while ((pin = SimulationSignals.pollPin()) != null) {
                BlockPos pos = pin.pos();
                long key = ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4);
                LOGGER.info("[Player Bypass] {}", pin.detail());
                if (!this.near(key, 1)) {
                    this.remember(key);
                    ModuleChat.send(HiddenPlayerDetect.this, pin.detail());
                    this.spotted(pos.getX(), pos.getZ(), new ItemStack(Items.PLAYER_HEAD));
                }
            }
        }

        private void alert() {
            long now = SimulationSignals.now();
            int spacing = Math.max(4, 2 * SimulationSignals.simulation());
            LongIterator var4 = this.peaks.iterator();

            while (var4.hasNext()) {
                long key = (Long)var4.next();
                if (!this.near(key, spacing)) {
                    this.remember(key);
                    int x = (ChunkPos.getPackedX(key) << 4) + 8;
                    int z = (ChunkPos.getPackedZ(key) << 4) + 8;
                    this.report(key, x, z, now);
                    this.spotted(x, z, new ItemStack(Items.PLAYER_HEAD));
                }
            }
        }

        private boolean near(long key, int spacing) {
            LongListIterator var4 = this.found.iterator();

            while (var4.hasNext()) {
                long old = (Long)var4.next();
                if (SimulationSignals.distance(ChunkPos.getPackedX(old), ChunkPos.getPackedZ(old), ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key)) <= spacing) {
                    return true;
                }
            }

            return false;
        }

        private void remember(long key) {
            this.found.add(key);

            while (this.found.size() > 256) {
                this.found.removeFirstLong();
            }
        }

        private void refreshShown(ClientPlayerEntity self) {
            this.shown.clear();
            int pcx = self.getBlockPos().getX() >> 4;
            int pcz = self.getBlockPos().getZ() >> 4;
            int reach = SimulationSignals.view() + SimulationSignals.simulation() + 2;
            LongListIterator var5 = this.found.iterator();

            while (var5.hasNext()) {
                long key = (Long)var5.next();
                if (SimulationSignals.distance(ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key), pcx, pcz) <= reach) {
                    this.shown.add(key);
                }
            }
        }

        private void report(long found, int x, int z, long now) {
            int sim = SimulationSignals.simulation();
            int fx = ChunkPos.getPackedX(found);
            int fz = ChunkPos.getPackedZ(found);
            List<Long2ObjectMap.Entry<SimulationSignals.ChunkSignal>> sources = new ArrayList<>();
            ObjectIterator lines = SimulationSignals.chunks().long2ObjectEntrySet().iterator();

            while (lines.hasNext()) {
                Long2ObjectMap.Entry<SimulationSignals.ChunkSignal> entry = (Long2ObjectMap.Entry<SimulationSignals.ChunkSignal>)lines.next();
                long key = entry.getLongKey();
                if (SimulationSignals.distance(ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key), fx, fz) <= sim
                    && !(((SimulationSignals.ChunkSignal)entry.getValue()).score(now) < 0.5F)) {
                    sources.add(entry);
                }
            }

            sources.sort(
                (a, b) -> Float.compare(((SimulationSignals.ChunkSignal)b.getValue()).score(now), ((SimulationSignals.ChunkSignal)a.getValue()).score(now))
            );
            List<String> linesx = new ArrayList<>();
            linesx.add(
                "Found "
                    + x
                    + ", "
                    + z
                    + " from "
                    + sources.size()
                    + " chunks (sim "
                    + sim
                    + ", ring "
                    + SimulationSignals.ringStart()
                    + "-"
                    + SimulationSignals.view()
                    + ")"
            );

            for (int i = 0; i < Math.min(4, sources.size()); i++) {
                SimulationSignals.ChunkSignal signal = (SimulationSignals.ChunkSignal)sources.get(i).getValue();
                long key = sources.get(i).getLongKey();
                StringBuilder kinds = new StringBuilder();

                for (SimulationSignals.Kind kind : SimulationSignals.Kind.values()) {
                    if (signal.count(kind) > 0) {
                        kinds.append(kinds.isEmpty() ? "" : ", ").append(kind.title).append(" x").append(signal.count(kind));
                    }
                }

                linesx.add(
                    " chunk "
                        + ((ChunkPos.getPackedX(key) << 4) + 8)
                        + ", "
                        + ((ChunkPos.getPackedZ(key) << 4) + 8)
                        + String.format(Locale.ROOT, " score %.1f: ", signal.score(now))
                        + kinds
                );

                for (String recent : signal.recent()) {
                    linesx.add("   " + recent);
                }
            }

            for (String line : linesx) {
                LOGGER.info("[Player Bypass] {}", line);
                ModuleChat.send(HiddenPlayerDetect.this, line);
            }
        }
        void onRender3D(meteordevelopment.meteorclient.events.render.Render3DEvent event) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.world != null && mc.player != null) {
                LongOpenHashSet bases = new LongOpenHashSet();
                LongOpenHashSet suspects = new LongOpenHashSet();
                Long2ObjectMap<ChunkLightSnapshot> snapshots = PlayerBypassLightTracker.snapshots();
                if (!snapshots.isEmpty()) {
                    int centerX = mc.player.getBlockPos().getX() >> 4;
                    int centerZ = mc.player.getBlockPos().getZ() >> 4;
                    if (Performance.optimizationsEnabled()) {
                        this.visibleChunks
                            .update(
                                PlayerBypassLightTracker.visibilityRevision(),
                                centerX,
                                centerZ,
                                snapshots,
                                PlayerBypassLightTracker::isFlagged,
                                PlayerBypassLightTracker::isSuspect
                            );
                        bases.addAll(this.visibleChunks.bases());
                        suspects.addAll(this.visibleChunks.suspects());
                    } else {
                        this.visibleChunks.invalidate();
                        ObjectIterator bottom = snapshots.long2ObjectEntrySet().iterator();

                        while (bottom.hasNext()) {
                            Long2ObjectMap.Entry<ChunkLightSnapshot> entry = (Long2ObjectMap.Entry<ChunkLightSnapshot>)bottom.next();
                            long key = entry.getLongKey();
                            if (Math.abs(ChunkPos.getPackedX(key) - centerX) <= 16
                                && Math.abs(ChunkPos.getPackedZ(key) - centerZ) <= 16
                                && PlayerBypassLightTracker.isFlagged(key, (ChunkLightSnapshot)entry.getValue())) {
                                (PlayerBypassLightTracker.isSuspect(key) ? suspects : bases).add(key);
                            }
                        }
                    }
                }

                LongOpenHashSet activity = new LongOpenHashSet();
                if (!netherOrEnd(mc.world)) {
                    LongIterator var13 = this.shown.iterator();

                    while (var13.hasNext()) {
                        long key = (Long)var13.next();
                        if (!bases.contains(key) && !suspects.contains(key)) {
                            activity.add(key);
                        }
                    }
                }

                if (!bases.isEmpty() || !suspects.isEmpty() || !activity.isEmpty()) {
                    Renderer3D lines = event.renderer;
                    double bottom = mc.world.getBottomY();
                    double top = mc.world.getTopYInclusive() + 1;
                    this.mark(lines, suspects, -5766, bottom, top);
                    this.mark(lines, activity, -11205, bottom, top);
                    this.mark(lines, bases, -2516480, bottom, top);
                    if (pbTracers.get()) {
                        this.chunkAreas.drawTracers(lines, bases, 64.0, ColorHelper.fullAlpha(-2516480));
                        this.chunkAreas.drawTracers(lines, suspects, 64.0, ColorHelper.fullAlpha(-5766));
                        this.chunkAreas.drawTracers(lines, activity, 64.0, ColorHelper.fullAlpha(-11205));
                    }
                }
            }
        }

        /** A full-height column over each chunk: a faint fill and a bright edge. */
        private void mark(Renderer3D lines, LongOpenHashSet chunks, int color, double bottom, double top) {
            if (!chunks.isEmpty()) {
                float strength = Math.max(10, Math.min(255, pbOpacity.get())) / 255.0F;
                Color fill = argb(ColorHelper.withAlpha(Math.round(34.0F * strength), color));
                Color edge = argb(ColorHelper.withAlpha(Math.round(255.0F * strength), color));
                LongIterator var11 = chunks.iterator();

                while (var11.hasNext()) {
                    long key = (Long)var11.next();
                    double x0 = ChunkPos.getPackedX(key) << 4;
                    double z0 = ChunkPos.getPackedZ(key) << 4;
                    double x1 = x0 + 16.0;
                    double z1 = z0 + 16.0;
                    lines.box(x0, bottom, z0, x1, top, z1, fill, edge, ShapeMode.Both, 0);
                }
            }
        }

        private static Color argb(int argb) {
            return new Color((argb >> 16) & 255, (argb >> 8) & 255, argb & 255, (argb >>> 24) & 255);
        }
    }

    /** Anti vanish: works out which players are vanished from tab-list changes, chat, sounds, blocks, particles and entity traces, and says who and why. */
    final class AntiVanish {
        boolean isEnabled() {
            return HiddenPlayerDetect.this.isActive() && antiVanish.get();
        }

        private static final MinecraftClient MC = MinecraftClient.getInstance();
        private static final int SENSOR_RANGE = 64;
        private static final long SIGNAL_WINDOW_MS = 15000L;
        private static final long DETECTION_TTL_MS = 20000L;
        private static final long CRITICAL_COOLDOWN_MS = 12000L;
        private static final long ANNOUNCE_COOLDOWN_MS = 1500L;
        private static final long ANNOUNCE_WINDOW_MS = 4000L;
        private static final int MAX_ANNOUNCE_PER_WINDOW = 6;
        private static final int MAX_OBSERVATIONS_PER_TICK = 512;
        private static final int CRITICAL_SCORE = 35;
        private static final long SELF_PLACE_TTL_MS = 6000L;
        private static final long CONTAINER_SELF_GRACE_MS = 2500L;
        private static final long SPELL_SETTLE_MS = 1000L;
        private static final long GOLIATH_QUIET_MS = 4000L;
        private static final long HINT_HOLD_MS = 1000L;
        private static final long TAB_PAIR_MS = 1000L;
        private static final long TEAM_BATCH_MS = 50L;
        private static final int TEAM_BATCH = 5;
        private static final long HINT_MEMORY_MS = 5000L;
        private static final long ARRIVAL_REPEAT_MS = 60000L;
        private static final int STAFF_RANK_MAX = 8;
        private static final Pattern RANK_TEAM = Pattern.compile("(\\d{2})-(.+)-(?:true|false)");
        private static final Set<Action> ORDER_ONLY = EnumSet.of(Action.UPDATE_DISPLAY_NAME, Action.UPDATE_LIST_ORDER);
        private final ConcurrentLinkedQueue<AntiVanish.Hint> hints = new ConcurrentLinkedQueue<>();
        private final List<AntiVanish.Hint> heldHints = new ArrayList<>();
        private final Deque<AntiVanish.Hint> tabMoves = new ArrayDeque<>();
        private final Deque<Long> teamChanges = new ArrayDeque<>();
        private final Map<UUID, String> tabNames = new HashMap<>();
        private final Map<String, Long> arrivals = new HashMap<>();
        private volatile long quietUntilMs;
        private final ConcurrentLinkedQueue<AntiVanish.Observation> observations = new ConcurrentLinkedQueue<>();
        private final Map<UUID, AntiVanish.KnownPlayer> knownPlayers = new HashMap<>();
        private final Map<String, AntiVanish.Detection> detections = new LinkedHashMap<>();
        private final Map<String, Long> signalCooldowns = new HashMap<>();
        private final Map<String, Long> announceCooldowns = new HashMap<>();
        private final Deque<Long> announceTimes = new ArrayDeque<>();
        private final Map<Long, Long> selfPlacedBlocks = new ConcurrentHashMap<>();
        private final Map<UUID, Long> confirmedDepartures = new HashMap<>();
        private final Map<Long, Long> automatedMechanisms = new HashMap<>();
        private final Map<String, Deque<Long>> weakParticleBursts = new HashMap<>();
        private final Deque<AntiVanish.Signal> signals = new ArrayDeque<>();
        private final Deque<AntiVanish.ExplosionEvent> recentExplosions = new ArrayDeque<>();
        private final Deque<AntiVanish.PendingVanish> pendingVanishes = new ArrayDeque<>();
        private final Map<String, AntiVanish.HiddenSpell> hiddenSpells = new LinkedHashMap<>();
        private final Deque<AntiVanish.RecentMessage> recentMessages = new ArrayDeque<>();
        private boolean serverSendsLeaveMessages;
        private static final long RECENT_MESSAGE_TTL_MS = 8000L;
        private static final long TRUSTED_LISTED_MS = 1500L;
        private final Map<UUID, Long> listedSinceMs = new HashMap<>();
        private final ShardTracker shard = new ShardTracker();
        private int tickCounter;
        private volatile long lastLocalActionMs;
        private long lastContainerActivityMs;
        private long lastCriticalMs;
        private long criticalUntilMs;
        private String criticalWatcher = "";
        private final Set<UUID> pendingChimes = new HashSet<>();
        private UUID ghostId;
        private String ghostName;


            void onEnable() {
            this.resetRuntime();
            if (MC.player != null && MC.world != null) {
                this.trackListedPlayers();
            }
        }

            void onDisable() {
            this.resetRuntime();
        }
        void onTick() {
            if (MC.player != null && MC.world != null && MC.getNetworkHandler() != null) {
                if (this.shard.moved(MC)) {
                    this.resetRuntime();
                }

                this.playPendingChime();
                this.tickCounter++;
                if (MC.player.currentScreenHandler != MC.player.playerScreenHandler) {
                    this.lastContainerActivityMs = System.currentTimeMillis();
                }

                this.drainObservations();
                this.processPendingVanishes();
                this.judgeHints();
                if (this.tickCounter % 10 == 0) {
                    this.trackListedPlayers();
                    this.reviewSpells();
                }

                if (this.tickCounter % 5 == 0) {
                    this.scanInvisiblePlayers();
                }

                this.pruneState();
            } else {
                this.resetRuntime();
            }
        }
        void onPacketSend(meteordevelopment.meteorclient.events.packets.PacketEvent.Send event) {
            this.handleOutbound(event.packet);
        }

        private void handleOutbound(Packet<?> packet) {
            if (packet != null) {
                if (packet instanceof PlayerInteractBlockC2SPacket useOn) {
                    this.lastLocalActionMs = System.currentTimeMillis();
                    if (useOn.getBlockHitResult() != null && useOn.getBlockHitResult().getBlockPos() != null) {
                        long until = System.currentTimeMillis() + 6000L;
                        BlockPos hit = useOn.getBlockHitResult().getBlockPos();
                        BlockPos adjacent = hit.offset(useOn.getBlockHitResult().getSide());
                        this.selfPlacedBlocks.put(hit.asLong(), until);
                        this.selfPlacedBlocks.put(adjacent.asLong(), until);
                        String itemPath = "";
                        if (MC.player != null && useOn.getHand() != null) {
                            Identifier itemId = Registries.ITEM.getId(MC.player.getStackInHand(useOn.getHand()).getItem());
                            itemPath = AntiVanishHeuristics.path(itemId == null ? "" : itemId.toString());
                        }

                        markSelfMultiBlockFootprint(hit, itemPath, this.selfPlacedBlocks, until);
                        markSelfMultiBlockFootprint(adjacent, itemPath, this.selfPlacedBlocks, until);
                    }
                } else {
                    if (packet instanceof PlayerActionC2SPacket
                        || packet instanceof PlayerInteractItemC2SPacket
                        || packet instanceof PlayerInteractEntityC2SPacket
                        || packet instanceof HandSwingC2SPacket) {
                        this.lastLocalActionMs = System.currentTimeMillis();
                    }
                }
            }
        }

        static void markSelfMultiBlockFootprint(BlockPos pos, String path, Map<Long, Long> targets, long until) {
            if (pos != null && targets != null) {
                targets.put(pos.asLong(), until);
                String id = path == null ? "" : path;
                boolean vertical = id.endsWith("_door") && !id.endsWith("trapdoor")
                    || id.contains("sunflower")
                    || id.contains("lilac")
                    || id.contains("rose_bush")
                    || id.contains("peony")
                    || id.contains("tall_grass")
                    || id.contains("large_fern")
                    || id.contains("pitcher_plant");
                if (vertical) {
                    targets.put(pos.up().asLong(), until);
                    targets.put(pos.down().asLong(), until);
                }

                if (id.endsWith("_bed")) {
                    targets.put(pos.add(1, 0, 0).asLong(), until);
                    targets.put(pos.add(-1, 0, 0).asLong(), until);
                    targets.put(pos.add(0, 0, 1).asLong(), until);
                    targets.put(pos.add(0, 0, -1).asLong(), until);
                }
            }
        }
        void onPacketReceiveNetty(meteordevelopment.meteorclient.events.packets.PacketEvent.Receive event) {
            if (this.handleInbound(event.packet)) {
                event.cancel();
            }
        }

        private boolean handleInbound(Packet<?> packet) {
            if (packet instanceof BundleS2CPacket bundle) {
                for (Packet<?> part : bundle.getPackets()) {
                    this.handleInbound(part);
                }

                return false;
            } else {
                if (packet instanceof PlayerRemoveS2CPacket remove) {
                    if (remove.comp_1105().size() < 4) {
                        for (UUID id : remove.comp_1105()) {
                            this.observations.offer(AntiVanish.Observation.tabRemove(id));
                        }
                    }

                    long now = System.currentTimeMillis();

                    for (UUID id : remove.comp_1105()) {
                        this.hints.offer(new AntiVanish.Hint(AntiVanish.HintKind.TAB_OUT, id, null, -1, now));
                    }
                } else if (packet instanceof PlayerListS2CPacket info) {
                    this.queueTabHints(info);
                    if (info.getActions().contains(Action.UPDATE_LISTED)) {
                        int unlisted = 0;

                        for (Entry entry : info.getEntries()) {
                            if (entry != null && !entry.comp_1108()) {
                                unlisted++;
                            }
                        }

                        if (unlisted > 0 && unlisted < 4) {
                            for (Entry entryx : info.getEntries()) {
                                if (entryx != null && !entryx.comp_1108()) {
                                    this.observations.offer(AntiVanish.Observation.tabHide(entryx.comp_1106()));
                                }
                            }
                        }
                    }

                    if (info.getActions().contains(Action.UPDATE_GAME_MODE)) {
                        this.queueGamemodeUpdates(info);
                    }
                } else if (packet instanceof GameMessageS2CPacket chat) {
                    String text = chat.comp_763() == null ? "" : chat.comp_763().getString();
                    if (!text.isBlank()) {
                        this.observations.offer(AntiVanish.Observation.systemChat(text));
                    }

                    String departedName = departedPlayerName(chat.comp_763());
                    if (!departedName.isBlank()) {
                        this.observations.offer(AntiVanish.Observation.playerLeft(departedName));
                    }
                } else if (packet instanceof EntityTrackerUpdateS2CPacket metadata) {
                    this.observations.offer(AntiVanish.Observation.entityMetadata(metadata.id()));
                } else if (packet instanceof ExplosionS2CPacket explosion) {
                    this.observations.offer(AntiVanish.Observation.explosion(explosion.comp_2883(), explosion.comp_4594()));
                } else if (packet instanceof PlaySoundFromEntityS2CPacket sound) {
                    this.observations.offer(AntiVanish.Observation.entitySound(sound.getEntityId(), soundId(sound.getSound().comp_349().id())));
                } else if (packet instanceof ParticleS2CPacket particles) {
                    Identifier id = Registries.PARTICLE_TYPE.getId(particles.getParameters().getType());
                    this.observations
                        .offer(
                            AntiVanish.Observation.position(
                                AntiVanish.ObservationType.PARTICLE, particles.getX(), particles.getY(), particles.getZ(), id == null ? "" : id.toString()
                            )
                        );
                } else if (packet instanceof PlaySoundS2CPacket sound) {
                    this.onSoundPacket(sound);
                } else if (packet instanceof TeamS2CPacket team) {
                    this.queueTeamHint(team);
                }

                return false;
            }
        }

        private void queueTabHints(PlayerListS2CPacket info) {
            long now = System.currentTimeMillis();
            if (info.getActions().contains(Action.ADD_PLAYER)) {
                for (Entry entry : info.getEntries()) {
                    if (entry != null && entry.profile() != null && entry.profile().name() != null) {
                        this.hints.offer(new AntiVanish.Hint(AntiVanish.HintKind.TAB_IN, entry.comp_1106(), entry.profile().name(), -1, now));
                    }
                }
            } else if (ORDER_ONLY.equals(info.getActions()) && info.getEntries().size() < 4) {
                for (Entry entryx : info.getEntries()) {
                    if (entryx != null && entryx.comp_1106() != null) {
                        this.hints.offer(new AntiVanish.Hint(AntiVanish.HintKind.ORDER, entryx.comp_1106(), null, -1, now));
                    }
                }
            }
        }

        private void queueTeamHint(TeamS2CPacket team) {
            Operation action = team.getTeamOperation();
            Matcher rank = action == null ? null : RANK_TEAM.matcher(team.getTeamName());
            if (rank != null && rank.matches()) {
                String name = rank.group(2);
                boolean created = action == Operation.ADD;
                if (!created || team.getPlayerNames().isEmpty() || !team.getPlayerNames().stream().noneMatch(name::equalsIgnoreCase)) {
                    this.hints
                        .offer(
                            new AntiVanish.Hint(
                                created ? AntiVanish.HintKind.TEAM_UP : AntiVanish.HintKind.TEAM_DOWN,
                                null,
                                name,
                                Integer.parseInt(rank.group(1)),
                                System.currentTimeMillis()
                            )
                        );
                }
            }
        }

        private void judgeHints() {
            AntiVanish.Hint hint;
            while ((hint = this.hints.poll()) != null) {
                switch (hint.kind()) {
                    case ORDER:
                        this.heldHints.add(hint);
                        break;
                    case TEAM_UP:
                    case TEAM_DOWN:
                        this.teamChanges.addLast(hint.atMs());
                        this.heldHints.add(hint);
                        break;
                    case TAB_IN:
                        this.tabMoves.addLast(hint);
                        break;
                    case TAB_OUT:
                        String name = this.tabNames.get(hint.id());
                        if (name != null) {
                            this.tabMoves.addLast(new AntiVanish.Hint(AntiVanish.HintKind.TAB_OUT, hint.id(), name, -1, hint.atMs()));
                        }
                }
            }

            long now = System.currentTimeMillis();
            Iterator<AntiVanish.Hint> it = this.heldHints.iterator();

            while (it.hasNext()) {
                AntiVanish.Hint hintx = it.next();
                if (now - hintx.atMs() >= 1000L) {
                    it.remove();
                    this.judge(hintx);
                }
            }

            while (!this.tabMoves.isEmpty() && now - this.tabMoves.peekFirst().atMs() > 5000L) {
                this.tabMoves.removeFirst();
            }

            while (!this.teamChanges.isEmpty() && now - this.teamChanges.peekFirst() > 5000L) {
                this.teamChanges.removeFirst();
            }

            if (this.tabNames.size() > 4096) {
                this.tabNames.clear();
            }

            for (PlayerListEntry info : MC.getNetworkHandler().getPlayerList()) {
                if (info.getProfile() != null && info.getProfile().name() != null) {
                    this.tabNames.put(info.getProfile().id(), info.getProfile().name());
                }
            }
        }

        private void judge(AntiVanish.Hint hint) {
            if (hint.atMs() >= this.quietUntilMs) {
                PlayerListEntry info = hint.id() != null
                    ? MC.getNetworkHandler().getPlayerListEntry(hint.id())
                    : MC.getNetworkHandler().getCaseInsensitivePlayerInfo(hint.name());
                String name = hint.name() != null ? hint.name() : (info != null && info.getProfile() != null ? info.getProfile().name() : null);
                if (name != null && !name.equalsIgnoreCase(MC.player.getGameProfile().name())) {
                    int rank = hint.rank() >= 0 ? hint.rank() : teamRank(info);
                    if (StaffDetector.StaffList.isStaffName(name) || rank >= 0 && rank <= 8) {
                        UUID uuid = info != null && info.getProfile() != null ? info.getProfile().id() : hint.id();
                        switch (hint.kind()) {
                            case ORDER:
                                this.arrived(uuid, name, "tab re-sort");
                                break;
                            case TEAM_UP:
                                if (this.teamOnly(hint)) {
                                    this.arrived(uuid, name, "team created");
                                }
                                break;
                            case TEAM_DOWN:
                                if (this.teamOnly(hint)) {
                                    this.departed(name, "team removed");
                                }
                        }
                    }
                }
            }
        }

        private boolean teamOnly(AntiVanish.Hint hint) {
            int batch = 0;

            for (long at : this.teamChanges) {
                if (Math.abs(at - hint.atMs()) <= 50L) {
                    if (++batch >= 5) {
                        return false;
                    }
                }
            }

            for (AntiVanish.Hint move : this.tabMoves) {
                if (move.name().equalsIgnoreCase(hint.name()) && Math.abs(move.atMs() - hint.atMs()) <= 1000L) {
                    return false;
                }
            }

            return true;
        }

        private static int teamRank(PlayerListEntry info) {
            Team team = info == null ? null : info.getScoreboardTeam();
            Matcher rank = team == null ? null : RANK_TEAM.matcher(team.getName());
            return rank != null && rank.matches() ? Integer.parseInt(rank.group(1)) : -1;
        }

        private void arrived(UUID uuid, String name, String how) {
            long now = System.currentTimeMillis();
            Long last = this.arrivals.put(spellKey(name), now);
            if (uuid != null) {
                StaffDetector.StaffList.provenHere(uuid, name);
            }

            if (last == null || now - last >= 60000L) {
                this.news(name, ModuleChat.body().text("is ").danger("on your goliath").build(), how);
                this.watchingYou(name, new AntiVanish.RegionProof(uuid, -1));
            }
        }

        private void departed(String name, String how) {
            if (this.arrivals.remove(spellKey(name)) != null) {
                this.news(name, ModuleChat.body().good("left your goliath").build(), how);
            }
        }

        private void onSoundPacket(PlaySoundS2CPacket packet) {
            if (packet != null && packet.getSound() != null && packet.getSound().comp_349() != null) {
                String id = soundId(packet.getSound().comp_349().id());
                this.observations
                    .offer(
                        AntiVanish.Observation.position(AntiVanish.ObservationType.POSITIONAL_SOUND, packet.getX(), packet.getY(), packet.getZ(), id)
                    );
            }
        }

        public static boolean shouldShowHud() {
            AntiVanish module = instance();
            return module != null && module.isEnabled() && module.hasHudContent();
        }

        private boolean hasHudContent() {
            long now = System.currentTimeMillis();
            if (now < this.criticalUntilMs) {
                return true;
            } else {
                for (AntiVanish.Detection detection : this.detections.values()) {
                    if (detection.expiresAt > now && detectionWorthShowing(detection)) {
                        return true;
                    }
                }

                return false;
            }
        }

        private static boolean detectionWorthShowing(AntiVanish.Detection detection) {
            if (detection == null) {
                return false;
            } else {
                String name = detection.name == null ? "" : detection.name.trim();
                return !name.isBlank() && !"Unknown".equalsIgnoreCase(name) && !"You".equalsIgnoreCase(name) && !"CRITICAL".equalsIgnoreCase(name);
            }
        }

        public static String hudTag(AntiVanish.HudEntry entry) {
            if (entry == null) {
                return "WATCH";
            } else if ("CRITICAL".equalsIgnoreCase(entry.name())) {
                return "ALERT";
            } else {
                String lower = entry.reason() == null ? "" : entry.reason().toLowerCase(Locale.ROOT);
                if (lower.startsWith("vanish event")) {
                    return "VANISH";
                } else if (lower.startsWith("invisible entity")) {
                    return "INVIS";
                } else if (lower.startsWith("suspicious sound")) {
                    return "SOUND";
                } else {
                    return lower.startsWith("ghost particle") ? "PARTICLE" : "WATCH";
                }
            }
        }

        public static String hudValue(AntiVanish.HudEntry entry) {
            if (entry == null) {
                return "Staff";
            } else if ("CRITICAL".equalsIgnoreCase(entry.name())) {
                return shortName(entry.reason());
            } else {
                String name = entry.name() == null ? "" : entry.name().trim();
                return !name.isBlank() && !"Unknown".equalsIgnoreCase(name) && !"You".equalsIgnoreCase(name) ? shortName(name) : "Staff";
            }
        }

        private static String shortName(String name) {
            String shown = name == null ? "" : NameFilter.apply(name.trim());
            return shown.length() <= 16 ? shown : shown.substring(0, 16);
        }

        public static List<AntiVanish.HudEntry> hudEntries() {
            AntiVanish module = instance();
            return module != null && shouldShowHud() ? module.hudSnapshot() : List.of();
        }

        private static AntiVanish instance() {
            return HiddenPlayerDetect.antiVanishInstance();
        }

        private void drainObservations() {
            for (int i = 0; i < 512; i++) {
                AntiVanish.Observation observation = this.observations.poll();
                if (observation == null) {
                    break;
                }

                this.processObservation(observation);
            }

            while (this.observations.size() > 4096) {
                this.observations.poll();
            }
        }

        private void processObservation(AntiVanish.Observation observation) {
            switch (observation.type) {
                case TAB_REMOVE:
                    this.handleTabRemoval(observation.profileId);
                    break;
                case TAB_HIDE:
                    this.handleTabHidden(observation.profileId);
                    break;
                case PLAYER_LEFT:
                    this.serverSendsLeaveMessages = true;
                    this.confirmDeparture(observation.detail);
                    break;
                case SYSTEM_CHAT:
                    this.cacheRecentMessage(observation.detail);
                    break;
                case ENTITY_METADATA:
                    this.inspectInvisibleEntity(observation.entityId);
                    break;
                case POSITIONAL_SOUND:
                    this.inspectPositionalSound(observation);
                    break;
                case ENTITY_SOUND:
                    this.inspectEntitySound(observation);
                    break;
                case PARTICLE:
                    this.inspectParticle(observation);
                    break;
                case EXPLOSION:
                    this.rememberExplosion(observation);
                    break;
                case GAMEMODE:
                    this.announceGamemode(observation.profileId, observation.detail);
            }
        }

        private void trackListedPlayers() {
            if (MC.getNetworkHandler() != null) {
                long now = System.currentTimeMillis();

                for (PlayerListEntry info : MC.getNetworkHandler().getListedPlayerListEntries()) {
                    if (info != null && info.getProfile() != null && info.getProfile().id() != null) {
                        UUID uuid = info.getProfile().id();
                        if (MC.player == null || !MC.player.getUuid().equals(uuid)) {
                            this.listedSinceMs.putIfAbsent(uuid, now);
                            String name = info.getProfile().name();
                            if (name != null && !this.knownPlayers.containsKey(uuid)) {
                                this.knownPlayers.put(uuid, new AntiVanish.KnownPlayer(uuid, name));
                            }

                            if (name != null && !this.hiddenSpells.isEmpty()) {
                                this.endSpell(name, false, 1000L);
                            }
                        }
                    }
                }

                if (this.listedSinceMs.size() > 1024 || this.knownPlayers.size() > 1024) {
                    Set<UUID> connected = new HashSet<>();

                    for (PlayerListEntry infox : MC.getNetworkHandler().getPlayerList()) {
                        if (infox != null && infox.getProfile() != null) {
                            connected.add(infox.getProfile().id());
                        }
                    }

                    this.listedSinceMs.keySet().retainAll(connected);
                    this.knownPlayers.keySet().retainAll(connected);
                }
            }
        }

        private boolean trustedListed(UUID uuid) {
            Long since = uuid == null ? null : this.listedSinceMs.get(uuid);
            return since != null && System.currentTimeMillis() - since >= 1500L;
        }

        private boolean credibleSubject(UUID uuid, String name) {
            return uuid != null && AntiVanishText.isUsername(name) && StaffDetector.StaffList.isStaffName(name) && this.trustedListed(uuid);
        }

        private void handleTabRemoval(UUID uuid) {
            if (uuid != null && !MC.player.getUuid().equals(uuid)) {
                String name = this.knownName(uuid);
                if (this.credibleSubject(uuid, name) && AntiVanishText.isPlausiblePlayerName(name)) {
                    this.pendingVanishes.removeIf(pending -> pending.uuid.equals(uuid));
                    this.pendingVanishes.addLast(new AntiVanish.PendingVanish(uuid, name, this.tickCounter + 20));
                }
            }
        }

        private void handleTabHidden(UUID uuid) {
            if (uuid != null && !MC.player.getUuid().equals(uuid)) {
                AntiVanish.KnownPlayer known = this.knownPlayers.get(uuid);
                String name = known != null && known.name != null ? known.name : this.knownName(uuid);
                if (this.credibleSubject(uuid, name) && AntiVanishText.isPlausiblePlayerName(name)) {
                    if (!this.recentMessageNames(name)) {
                        this.reportHidden(uuid, name, false, "Vanish Event: hidden from TAB", "hidden from TAB", 100);
                    }
                }
            }
        }

        private String knownName(UUID uuid) {
            AntiVanish.KnownPlayer known = this.knownPlayers.get(uuid);
            if (known != null && known.name != null && !known.name.isBlank()) {
                return known.name;
            } else {
                if (MC.getNetworkHandler() != null) {
                    PlayerListEntry info = MC.getNetworkHandler().getPlayerListEntry(uuid);
                    if (info != null && info.getProfile() != null) {
                        return info.getProfile().name();
                    }
                }

                return null;
            }
        }

        private void confirmDeparture(String displayedName) {
            long now = System.currentTimeMillis();

            for (AntiVanish.KnownPlayer known : this.knownPlayers.values()) {
                if (AntiVanishText.containsPlayerName(displayedName, known.name)) {
                    this.confirmedDepartures.put(known.uuid, now + 5000L);
                    this.pendingVanishes.removeIf(pending -> pending.uuid.equals(known.uuid));
                    this.hiddenSpells.remove(spellKey(known.name));
                    AntiVanish.Detection detection = this.detections.get(known.uuid.toString());
                    if (detection != null && tabDepartureReason(detection.reason)) {
                        this.detections.remove(known.uuid.toString());
                    }

                    this.signals
                        .removeIf(
                            signal -> signal.type == AntiVanish.SignalType.VANISH
                                && signal.subject.equalsIgnoreCase(known.name)
                                && tabDepartureReason(signal.reason)
                        );
                }
            }
        }

        private void processPendingVanishes() {
            while (!this.pendingVanishes.isEmpty() && this.pendingVanishes.peekFirst().dueTick <= this.tickCounter) {
                AntiVanish.PendingVanish pending = this.pendingVanishes.removeFirst();
                if (MC.getNetworkHandler().getPlayerListEntry(pending.uuid) == null) {
                    long now = System.currentTimeMillis();
                    if (this.confirmedDepartures.getOrDefault(pending.uuid, 0L) <= now) {
                        if (this.recentMessageNames(pending.name)) {
                            this.serverSendsLeaveMessages = true;
                        } else {
                            PlayerEntity remaining = MC.world.getPlayerByUuid(pending.uuid);
                            if (remaining != null && !remaining.isRemoved()) {
                                this.reportHidden(pending.uuid, pending.name, false, "Vanish Event: entity remained", "off TAB, still nearby", 100);
                            } else {
                                String reason = "Vanish Event: silent TAB disappearance";
                                int score = silentTabRemovalScore(this.serverSendsLeaveMessages);
                                if (this.serverSendsLeaveMessages) {
                                    this.reportHidden(pending.uuid, pending.name, false, reason, "left TAB silently", score);
                                } else {
                                    AntiVanish.RegionProof proof = this.regionProof(pending.uuid);
                                    if (proof != null) {
                                        this.signals
                                            .addLast(new AntiVanish.Signal(AntiVanish.SignalType.VANISH, pending.name, proof, reason, score, now));
                                        this.evaluateCritical();
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        static int silentTabRemovalScore(boolean serverSendsLeaveMessages) {
            return serverSendsLeaveMessages ? 100 : 30;
        }

        static boolean tabDepartureReason(String reason) {
            if (reason == null) {
                return false;
            } else {
                String lower = reason.toLowerCase(Locale.ROOT);
                return lower.startsWith("vanish event:") && (lower.contains("tab") || lower.contains("entity remained") || lower.contains("no leave packet"));
            }
        }

        private void cacheRecentMessage(String text) {
            if (text != null && !text.isBlank()) {
                long now = System.currentTimeMillis();
                this.recentMessages.addLast(new AntiVanish.RecentMessage(text, now));

                while (!this.recentMessages.isEmpty() && (now - this.recentMessages.peekFirst().atMs > 8000L || this.recentMessages.size() > 64)) {
                    this.recentMessages.removeFirst();
                }
            }
        }

        private boolean recentMessageNames(String name) {
            if (name != null && !name.isBlank()) {
                long now = System.currentTimeMillis();

                for (AntiVanish.RecentMessage message : this.recentMessages) {
                    if (now - message.atMs <= 8000L && AntiVanishText.looksLikeLeaveMessage(message.text, name)) {
                        return true;
                    }
                }

                return false;
            } else {
                return false;
            }
        }

        private static String departedPlayerName(Text component) {
            if (component != null && component.getContent() instanceof TranslatableTextContent translated && "multiplayer.player.left".equals(translated.getKey())) {
                Object[] args = translated.getArgs();
                if (args.length != 0 && args[0] != null) {
                    return args[0] instanceof Text name ? name.getString() : String.valueOf(args[0]);
                } else {
                    return "";
                }
            } else {
                return "";
            }
        }

        private void reportHidden(UUID uuid, String name, boolean spectator, String reason, String detail, int score) {
            this.upsertDetection(detectionKey(uuid, name), name, reason, score, System.currentTimeMillis() + 20000L);
            AntiVanish.HiddenSpell spell = this.hiddenSpells.get(spellKey(name));
            if (spell == null || spell.spectator != spectator) {
                this.hiddenSpells.put(spellKey(name), new AntiVanish.HiddenSpell(uuid, name, spectator, detail, this.regionProof(uuid), this.tickCounter));
            }
        }

        private void reviewSpells() {
            Iterator<AntiVanish.HiddenSpell> it = this.hiddenSpells.values().iterator();

            while (it.hasNext()) {
                AntiVanish.HiddenSpell spell = it.next();
                if (spell.spectator && MC.getNetworkHandler().getPlayerListEntry(spell.uuid) == null) {
                    it.remove();
                } else if (!spell.watched && spell.sinceTick < this.tickCounter) {
                    AntiVanish.RegionProof proof = this.regionProof(spell.uuid);
                    if (proof == null && !spell.told) {
                        proof = spell.proof;
                    }

                    if (proof != null) {
                        spell.told = true;
                        spell.watched = true;
                        this.watchingYou(spell.name, proof);
                    } else if (!spell.told) {
                        spell.told = true;
                        this.news(spell.name, spell.how(), spell.detail);
                    }
                }
            }
        }

        private boolean endSpell(String name, boolean spectator, long settleMs) {
            AntiVanish.HiddenSpell spell = this.hiddenSpells.get(spellKey(name));
            if (spell != null && spell.spectator == spectator && System.currentTimeMillis() - spell.sinceMs >= settleMs) {
                this.hiddenSpells.remove(spellKey(name));
                this.detections.remove(detectionKey(spell.uuid, spell.name));
                if (spell.told) {
                    this.news(spell.name, ModuleChat.body().text("is ").good("visible again").build(), "");
                }

                return true;
            } else {
                return false;
            }
        }

        private AntiVanish.RegionProof regionProof(UUID uuid) {
            if (uuid == null) {
                return null;
            } else {
                PlayerEntity body = MC.world.getPlayerByUuid(uuid);
                if (body != null && body != MC.player) {
                    return new AntiVanish.RegionProof(uuid, Math.round(body.distanceTo(MC.player)));
                } else {
                    return StaffDetector.StaffList.isInYourRegion(uuid) ? new AntiVanish.RegionProof(uuid, -1) : null;
                }
            }
        }

        private static String spellKey(String name) {
            return name.toLowerCase(Locale.ROOT);
        }

        private static String detectionKey(UUID uuid, String name) {
            return uuid != null ? uuid.toString() : name;
        }

        private void scanInvisiblePlayers() {
            double rangeSq = this.sensorRangeSq();

            for (PlayerEntity player : MC.world.getPlayers()) {
                if (player != null && player != MC.player && player.isInvisible() && !(player.squaredDistanceTo(MC.player) > rangeSq) && this.realPlayer(player)) {
                    this.triggerSensor(AntiVanish.SignalType.INVISIBLE, player, "Invisible Entity: metadata flag", 35, 5000L);
                }
            }
        }

        private void inspectInvisibleEntity(int entityId) {
            if (MC.world.getEntityById(entityId) instanceof PlayerEntity player && player != MC.player && player.isInvisible()) {
                if (!(player.squaredDistanceTo(MC.player) > this.sensorRangeSq())) {
                    if (this.realPlayer(player)) {
                        this.triggerSensor(AntiVanish.SignalType.INVISIBLE, player, "Invisible Entity: metadata flag", 35, 5000L);
                    }
                }
            }
        }

        private boolean realPlayer(PlayerEntity player) {
            return this.credibleSubject(player.getUuid(), profileName(player));
        }

        private static String profileName(PlayerEntity player) {
            return player.getGameProfile() == null ? player.getName().getString() : player.getGameProfile().name();
        }

        private void inspectPositionalSound(AntiVanish.Observation observation) {
            if (AntiVanishHeuristics.suspiciousSound(observation.detail)) {
                Vec3d source = observation.position();
                long now = System.currentTimeMillis();
                if (this.nearPlayer(source)
                    && !this.hasVisibleCause(source)
                    && !this.isExplosionRelated(source)
                    && !this.isPoweredMechanism(source, observation.detail)
                    && now - this.lastLocalActionMs >= 1000L
                    && !this.recentlySelfPlaced(source)
                    && !this.villagerToggledDoor(observation.detail, source)
                    && (!this.selfContainerActive() || !isContainerSignal(observation.detail))) {
                    this.triggerSensor(
                        AntiVanish.SignalType.SOUND, this.locatedSubject(source), "Suspicious Sound: " + shortId(observation.detail), 14, 3000L
                    );
                }
            }
        }

        private void inspectEntitySound(AntiVanish.Observation observation) {
            if (AntiVanishHeuristics.suspiciousSound(observation.detail)) {
                if (MC.world.getEntityById(observation.entityId) instanceof PlayerEntity player
                    && player != MC.player
                    && player.isInvisible()
                    && player.squaredDistanceTo(MC.player) <= this.sensorRangeSq()
                    && this.realPlayer(player)) {
                    this.triggerSensor(AntiVanish.SignalType.SOUND, player, "Suspicious Sound: invisible source", 16, 3000L);
                }
            }
        }

        private void inspectParticle(AntiVanish.Observation observation) {
            if (AntiVanishHeuristics.suspiciousParticle(observation.detail)) {
                Vec3d source = observation.position();
                long now = System.currentTimeMillis();
                if (this.nearPlayer(source)
                    && !this.hasVisibleCause(source)
                    && !this.isExplosionRelated(source)
                    && now - this.lastLocalActionMs >= 900L
                    && !this.hasAmbientParticleSource(source, observation.detail)) {
                    String particle = shortId(observation.detail);
                    if (!particle.equals("block") && !particle.contains("smoke") || !this.nearSelf(source, 6.25)) {
                        if (!particle.equals("block") && !particle.contains("smoke") || this.particleBurstReady(particle, now)) {
                            this.triggerSensor(
                                AntiVanish.SignalType.PARTICLE, this.locatedSubject(source), "Ghost Particle: " + shortId(observation.detail), 16, 3000L
                            );
                        }
                    }
                }
            }
        }

        private boolean villagerToggledDoor(String blockId, Vec3d source) {
            String path = AntiVanishHeuristics.path(blockId);
            boolean doorLike = path.contains("door") && !path.contains("trapdoor") || path.contains("fence_gate");
            if (doorLike && source != null && MC.world != null) {
                for (Entity entity : MC.world.getEntities()) {
                    if (entity.getType() == EntityType.VILLAGER && entity.getEntityPos().squaredDistanceTo(source) <= 9.0) {
                        return true;
                    }
                }

                return false;
            } else {
                return false;
            }
        }

        private boolean recentlySelfPlaced(Vec3d source) {
            if (source == null) {
                return false;
            } else {
                Long until = this.selfPlacedBlocks.get(BlockPos.ofFloored(source).asLong());
                return until != null && until > System.currentTimeMillis();
            }
        }

        private void rememberExplosion(AntiVanish.Observation observation) {
            long now = System.currentTimeMillis();
            this.recentExplosions
                .addLast(new AntiVanish.ExplosionEvent(observation.position(), Math.max(2.0, parseDouble(observation.detail, 4.0) + 4.0), now));

            while (this.recentExplosions.size() > 8) {
                this.recentExplosions.removeFirst();
            }
        }

        private boolean particleBurstReady(String particle, long now) {
            Deque<Long> burst = this.weakParticleBursts.computeIfAbsent(particle, ignored -> new ArrayDeque<>());
            burst.addLast(now);

            while (!burst.isEmpty() && now - burst.peekFirst() > 2000L) {
                burst.removeFirst();
            }

            if (burst.size() < 2) {
                return false;
            } else {
                burst.clear();
                return true;
            }
        }

        private void triggerSensor(AntiVanish.SignalType type, String where, String reason, int weight, long cooldownMs) {
            this.addSignal(type, where, null, reason, weight, cooldownMs);
        }

        private void triggerSensor(AntiVanish.SignalType type, PlayerEntity player, String reason, int weight, long cooldownMs) {
            this.addSignal(type, profileName(player), this.regionProof(player.getUuid()), reason, weight, cooldownMs);
        }

        private void addSignal(AntiVanish.SignalType type, String subject, AntiVanish.RegionProof proof, String reason, int weight, long cooldownMs) {
            long now = System.currentTimeMillis();
            String cooldownKey = type.name() + "|" + subject.toLowerCase(Locale.ROOT);
            long last = this.signalCooldowns.getOrDefault(cooldownKey, 0L);
            if (now - last >= cooldownMs) {
                this.signalCooldowns.put(cooldownKey, now);
                this.signals.addLast(new AntiVanish.Signal(type, subject, proof, reason, weight, now));
                this.upsertDetection("signal:" + cooldownKey, subject, reason, weight, now + 20000L);
                this.announceTrigger(cooldownKey, subject, proof != null, reason);
                this.evaluateCritical();
            }
        }

        private void evaluateCritical() {
            long now = System.currentTimeMillis();
            this.pruneSignals(now);
            EnumMap<AntiVanish.SignalType, Integer> strongest = new EnumMap<>(AntiVanish.SignalType.class);
            AntiVanish.Signal watcher = null;

            for (AntiVanish.Signal signal : this.signals) {
                strongest.merge(signal.type, signal.weight, Math::max);
                if (signal.proof != null) {
                    watcher = signal;
                }
            }

            int score = strongest.values().stream().mapToInt(Integer::intValue).sum();
            if (watcher != null && strongest.size() >= 2 && score >= 35) {
                if (now - this.lastCriticalMs >= 12000L) {
                    this.watchingYou(watcher.subject, watcher.proof);
                }
            }
        }

        private void watchingYou(String name, AntiVanish.RegionProof proof) {
            long now = System.currentTimeMillis();
            this.lastCriticalMs = now;
            this.criticalUntilMs = now + 7000L;
            this.criticalWatcher = name;
            this.pendingChimes.add(proof.id());
            this.ghostId = proof.id();
            this.ghostName = name;
        }

        private void playPendingChime() {
            if (!this.pendingChimes.isEmpty()) {
                boolean sirenCovers = this.pendingChimes.stream().allMatch(StaffDetector.StaffList::alarmedRecently);
                this.pendingChimes.clear();
                if (!sirenCovers) {
                    if (MC.getSoundManager() != null) {
                        MC.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_ELDER_GUARDIAN_CURSE, 1.0F, 1.0F));
                    }

                    StaffGhost.watching(this.ghostId, this.ghostName, 0);
                }
            }
        }

        private void news(String name, Text what, String detail) {
            ModuleChat.Body line = ModuleChat.body().name(NameFilter.apply(name)).text(" ").append(what);
            if (!detail.isEmpty()) {
                line.text(" (" + detail + ")");
            }

            ModuleChat.send(HiddenPlayerDetect.this, line);
        }

        private void queueGamemodeUpdates(PlayerListS2CPacket info) {
            if (!info.getActions().contains(Action.ADD_PLAYER)) {
                for (Entry entry : info.getEntries()) {
                    if (entry != null && entry.gameMode() != null && entry.comp_1106() != null) {
                        this.observations.offer(AntiVanish.Observation.gamemode(entry.comp_1106(), entry.gameMode().getId()));
                    }
                }
            }
        }

        private void announceGamemode(UUID uuid, String gameMode) {
            if (uuid != null && (MC.player == null || !MC.player.getUuid().equals(uuid))) {
                AntiVanish.KnownPlayer known = this.knownPlayers.get(uuid);
                if (known != null && StaffDetector.StaffList.isStaffName(known.name)) {
                    this.arrivals.put(spellKey(known.name), System.currentTimeMillis());
                    if (GameMode.SPECTATOR.getId().equals(gameMode)) {
                        if (this.credibleSubject(uuid, known.name)) {
                            this.reportHidden(uuid, known.name, true, "Vanish Event: switched to spectator", "", 100);
                            return;
                        }
                    } else if (this.endSpell(known.name, true, 0L)) {
                        return;
                    }

                    ModuleChat.send(HiddenPlayerDetect.this, StaffDetector.StaffList.switchedTo(ModuleChat.body().name(NameFilter.apply(known.name)).text(" "), gameMode));
                }
            }
        }

        private void announceTrigger(String eventKey, String subject, boolean named, String reason) {
            long now = System.currentTimeMillis();
            Long last = this.announceCooldowns.get(eventKey);
            if (last == null || now - last >= 1500L) {
                while (!this.announceTimes.isEmpty() && now - this.announceTimes.peekFirst() > 4000L) {
                    this.announceTimes.removeFirst();
                }

                if (this.announceTimes.size() < 6) {
                    this.announceCooldowns.put(eventKey, now);
                    this.announceTimes.addLast(now);
                    int colon = reason.indexOf(": ");
                    ModuleChat.Body line = colon < 0
                        ? ModuleChat.body().warn(reason)
                        : ModuleChat.body().warn(reason.substring(0, colon)).text(reason.substring(colon));
                    boolean located = subject != null && !subject.isBlank() && !"Unknown".equalsIgnoreCase(subject) && !"CRITICAL".equalsIgnoreCase(subject);
                    if (located) {
                        line.text(" (");
                        if (named) {
                            line.name(NameFilter.apply(subject));
                        } else {
                            line.value(subject);
                        }

                        line.text(")");
                    }

                    ModuleChat.send(HiddenPlayerDetect.this, line);
                }
            }
        }

        private void upsertDetection(String key, String name, String reason, int score, long expiresAt) {
            AntiVanish.Detection existing = this.detections.get(key);
            if (existing == null) {
                this.detections.put(key, new AntiVanish.Detection(name, reason, score, expiresAt));
            } else {
                existing.name = name;
                existing.expiresAt = Math.max(existing.expiresAt, expiresAt);
                if (score >= existing.score) {
                    existing.reason = reason;
                    existing.score = score;
                }
            }
        }

        private List<AntiVanish.HudEntry> hudSnapshot() {
            long now = System.currentTimeMillis();
            List<AntiVanish.HudEntry> out = new ArrayList<>();
            if (now < this.criticalUntilMs) {
                out.add(new AntiVanish.HudEntry("CRITICAL", this.criticalWatcher));
            }

            Set<String> seenRows = new HashSet<>();
            this.detections
                .values()
                .stream()
                .filter(detection -> detection.expiresAt > now)
                .filter(AntiVanish::detectionWorthShowing)
                .sorted(
                    Comparator.<AntiVanish.Detection>comparingInt(detection -> detection.score)
                        .reversed()
                        .thenComparing(detection -> detection.name, String.CASE_INSENSITIVE_ORDER)
                )
                .map(detection -> new AntiVanish.HudEntry(detection.name, detection.reason))
                .filter(entry -> seenRows.add(hudTag(entry) + "\u0000" + hudValue(entry)))
                .limit(4L)
                .forEach(out::add);
            return List.copyOf(out);
        }

        private void pruneState() {
            long now = System.currentTimeMillis();
            this.detections.entrySet().removeIf(entry -> entry.getValue().expiresAt <= now);
            this.signalCooldowns.entrySet().removeIf(entry -> now - entry.getValue() > 60000L);
            this.announceCooldowns.entrySet().removeIf(entry -> now - entry.getValue() > 60000L);
            this.selfPlacedBlocks.entrySet().removeIf(entry -> entry.getValue() <= now);
            this.confirmedDepartures.entrySet().removeIf(entry -> entry.getValue() <= now);
            this.automatedMechanisms.entrySet().removeIf(entry -> entry.getValue() <= now);
            this.weakParticleBursts.values().removeIf(burst -> {
                while (!burst.isEmpty() && now - burst.peekFirst() > 2000L) {
                    burst.removeFirst();
                }

                return burst.isEmpty();
            });

            while (!this.recentExplosions.isEmpty() && now - this.recentExplosions.peekFirst().timeMs > 3000L) {
                this.recentExplosions.removeFirst();
            }

            this.pruneSignals(now);
        }

        private void pruneSignals(long now) {
            while (!this.signals.isEmpty() && now - this.signals.peekFirst().timeMs > 15000L) {
                this.signals.removeFirst();
            }
        }

        private boolean nearPlayer(Vec3d source) {
            return source != null && source.squaredDistanceTo(MC.player.getEntityPos()) <= this.sensorRangeSq();
        }

        private boolean nearSelf(Vec3d source, double maxDistSq) {
            return source != null && MC.player != null && source.squaredDistanceTo(MC.player.getEntityPos()) < maxDistSq;
        }

        private boolean selfContainerActive() {
            return System.currentTimeMillis() - this.lastContainerActivityMs < 2500L;
        }

        private static boolean isContainerSignal(String id) {
            String path = AntiVanishHeuristics.path(id);
            return path.contains("chest") || path.contains("barrel") || path.contains("shulker");
        }

        private String locatedSubject(Vec3d source) {
            if (source != null && MC.player != null) {
                Vec3d me = MC.player.getEntityPos();
                double dx = source.x - me.x;
                double dy = source.y - me.y;
                double dz = source.z - me.z;
                long dist = Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
                String dir = compass(dx, dz);
                return dir.isEmpty() ? dist + "m" : dist + "m " + dir;
            } else {
                return "nearby";
            }
        }

        private static String compass(double dx, double dz) {
            String ns = dz < -1.0 ? "N" : (dz > 1.0 ? "S" : "");
            String ew = dx > 1.0 ? "E" : (dx < -1.0 ? "W" : "");
            return ns + ew;
        }

        private boolean hasVisibleCause(Vec3d source) {
            if (source == null) {
                return true;
            } else {
                for (Entity entity : MC.world.getEntities()) {
                    if (entity != MC.player) {
                        if (entity instanceof PlayerEntity player) {
                            if (!player.isInvisible() && entity.getEntityPos().squaredDistanceTo(source) <= 16.0) {
                                return true;
                            }
                        } else if (entity instanceof ProjectileEntity && entity.getEntityPos().squaredDistanceTo(source) <= 16.0) {
                            return true;
                        }
                    }
                }

                return false;
            }
        }

        private boolean isExplosionRelated(Vec3d source) {
            if (source == null) {
                return false;
            } else {
                long now = System.currentTimeMillis();

                while (!this.recentExplosions.isEmpty() && now - this.recentExplosions.peekFirst().timeMs > 3000L) {
                    this.recentExplosions.removeFirst();
                }

                for (AntiVanish.ExplosionEvent explosion : this.recentExplosions) {
                    if (explosion.center.squaredDistanceTo(source) <= explosion.radius * explosion.radius) {
                        return true;
                    }
                }

                return false;
            }
        }

        private boolean hasAmbientParticleSource(Vec3d source, String particleId) {
            if (source != null && shortId(particleId).contains("smoke")) {
                BlockPos center = BlockPos.ofFloored(source);

                for (int dx = -2; dx <= 2; dx++) {
                    for (int dy = -2; dy <= 2; dy++) {
                        for (int dz = -2; dz <= 2; dz++) {
                            BlockPos pos = center.add(dx, dy, dz);
                            Identifier id = Registries.BLOCK.getId(MC.world.getBlockState(pos).getBlock());
                            String path = shortId(id == null ? "" : id.toString());
                            if (path.contains("campfire")
                                || path.contains("furnace")
                                || path.contains("smoker")
                                || path.contains("torch")
                                || path.contains("fire")
                                || path.contains("candle")
                                || path.contains("respawn_anchor")) {
                                return true;
                            }
                        }
                    }
                }

                return false;
            } else {
                return false;
            }
        }

        private boolean isPoweredMechanism(Vec3d source, String soundId) {
            String path = shortId(soundId);
            if (!path.contains("door") && !path.contains("trapdoor")) {
                return false;
            } else {
                BlockPos center = BlockPos.ofFloored(source);
                long now = System.currentTimeMillis();

                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos pos = center.add(0, dy, 0);
                    BlockState state = MC.world.getBlockState(pos);
                    long key = pos.asLong();
                    boolean powered = state.contains(Properties.POWERED) && state.get(Properties.POWERED);
                    if (powered || MC.world.isReceivingRedstonePower(pos)) {
                        this.automatedMechanisms.put(key, now + 5000L);
                        return true;
                    }

                    if (this.automatedMechanisms.getOrDefault(key, 0L) > now) {
                        return true;
                    }
                }

                return false;
            }
        }

        private double sensorRangeSq() {
            double r = 64.0;
            return r * r;
        }

        private static double parseDouble(String value, double fallback) {
            try {
                return Double.parseDouble(value);
            } catch (Exception var4) {
                return fallback;
            }
        }

        private static String soundId(Identifier id) {
            return id == null ? "" : id.toString();
        }

        private static String shortId(String id) {
            return AntiVanishHeuristics.path(id);
        }

        private void resetRuntime() {
            this.observations.clear();
            this.knownPlayers.clear();
            this.detections.clear();
            this.signalCooldowns.clear();
            this.announceCooldowns.clear();
            this.announceTimes.clear();
            this.selfPlacedBlocks.clear();
            this.confirmedDepartures.clear();
            this.automatedMechanisms.clear();
            this.weakParticleBursts.clear();
            this.signals.clear();
            this.recentExplosions.clear();
            this.pendingVanishes.clear();
            this.hiddenSpells.clear();
            this.shard.clear();
            this.tickCounter = 0;
            this.lastLocalActionMs = 0L;
            this.lastContainerActivityMs = 0L;
            this.lastCriticalMs = 0L;
            this.criticalUntilMs = 0L;
            this.criticalWatcher = "";
            this.pendingChimes.clear();
            this.ghostId = null;
            this.ghostName = null;
            this.recentMessages.clear();
            this.listedSinceMs.clear();
            this.serverSendsLeaveMessages = false;
            this.hints.clear();
            this.heldHints.clear();
            this.tabMoves.clear();
            this.teamChanges.clear();
            this.tabNames.clear();
            this.arrivals.clear();
            this.quietUntilMs = System.currentTimeMillis() + 4000L;
        }
        private static final class Detection {
            String name;
            String reason;
            int score;
            long expiresAt;

            Detection(String name, String reason, int score, long expiresAt) {
                this.name = name;
                this.reason = reason;
                this.score = score;
                this.expiresAt = expiresAt;
            }
        }
        private record ExplosionEvent(Vec3d center, double radius, long timeMs) {
        }
        private static final class HiddenSpell {
            final UUID uuid;
            final String name;
            final boolean spectator;
            final String detail;
            final AntiVanish.RegionProof proof;
            final int sinceTick;
            final long sinceMs = System.currentTimeMillis();
            boolean told;
            boolean watched;

            HiddenSpell(UUID uuid, String name, boolean spectator, String detail, AntiVanish.RegionProof proof, int sinceTick) {
                this.uuid = uuid;
                this.name = name;
                this.spectator = spectator;
                this.detail = detail;
                this.proof = proof;
                this.sinceTick = sinceTick;
            }

            Text how() {
                return this.spectator
                    ? StaffDetector.StaffList.switchedTo(ModuleChat.body(), GameMode.SPECTATOR.getId()).build()
                    : ModuleChat.body().danger("vanished").build();
            }
        }
        private record Hint(AntiVanish.HintKind kind, UUID id, String name, int rank, long atMs) {
        }
        private static enum HintKind {
            ORDER,
            TEAM_UP,
            TEAM_DOWN,
            TAB_IN,
            TAB_OUT;
        }
        public record HudEntry(String name, String reason) {
        }
        private record KnownPlayer(UUID uuid, String name) {
        }
        private record Observation(AntiVanish.ObservationType type, UUID profileId, int entityId, double x, double y, double z, String detail) {
            static AntiVanish.Observation tabRemove(UUID id) {
                return new AntiVanish.Observation(AntiVanish.ObservationType.TAB_REMOVE, id, -1, 0.0, 0.0, 0.0, "");
            }

            static AntiVanish.Observation tabHide(UUID id) {
                return new AntiVanish.Observation(AntiVanish.ObservationType.TAB_HIDE, id, -1, 0.0, 0.0, 0.0, "");
            }

            static AntiVanish.Observation gamemode(UUID id, String mode) {
                return new AntiVanish.Observation(AntiVanish.ObservationType.GAMEMODE, id, -1, 0.0, 0.0, 0.0, mode);
            }

            static AntiVanish.Observation playerLeft(String name) {
                return new AntiVanish.Observation(AntiVanish.ObservationType.PLAYER_LEFT, null, -1, 0.0, 0.0, 0.0, name);
            }

            static AntiVanish.Observation systemChat(String text) {
                return new AntiVanish.Observation(AntiVanish.ObservationType.SYSTEM_CHAT, null, -1, 0.0, 0.0, 0.0, text);
            }

            static AntiVanish.Observation entityMetadata(int id) {
                return new AntiVanish.Observation(AntiVanish.ObservationType.ENTITY_METADATA, null, id, 0.0, 0.0, 0.0, "");
            }

            static AntiVanish.Observation explosion(Vec3d center, float radius) {
                return new AntiVanish.Observation(AntiVanish.ObservationType.EXPLOSION, null, -1, center.x, center.y, center.z, Float.toString(radius));
            }

            static AntiVanish.Observation entitySound(int id, String sound) {
                return new AntiVanish.Observation(AntiVanish.ObservationType.ENTITY_SOUND, null, id, 0.0, 0.0, 0.0, sound);
            }

            static AntiVanish.Observation position(AntiVanish.ObservationType type, double x, double y, double z, String detail) {
                return new AntiVanish.Observation(type, null, -1, x, y, z, detail);
            }

            Vec3d position() {
                return new Vec3d(this.x, this.y, this.z);
            }
        }
        private static enum ObservationType {
            TAB_REMOVE,
            TAB_HIDE,
            PLAYER_LEFT,
            SYSTEM_CHAT,
            ENTITY_METADATA,
            POSITIONAL_SOUND,
            ENTITY_SOUND,
            PARTICLE,
            EXPLOSION,
            GAMEMODE;
        }
        private record PendingVanish(UUID uuid, String name, int dueTick) {
        }
        private record RecentMessage(String text, long atMs) {
        }
        private record RegionProof(UUID id, int distance) {
        }
        private record Signal(AntiVanish.SignalType type, String subject, AntiVanish.RegionProof proof, String reason, int weight, long timeMs) {
        }
        private static enum SignalType {
            VANISH,
            INVISIBLE,
            PARTICLE,
            SOUND;
        }
    }

    // ------------------------------------------------------------------ anti vanish title: a vanished player is watching you

    /** Draws the WATCHING YOU title. staff-detector++ draws the same one while its DonutSMP staff list is on, so leave it to that then. */
    @EventHandler
    private void onWatchingTitleRender(meteordevelopment.meteorclient.events.render.Render2DEvent event) {
        if (!antiVanish.get() || StaffDetector.staffList() != null) return;
        StaffGhost.renderNote(event);
        StaffGhost.render();
    }

    // ------------------------------------------------------------------ anti vanish on-screen list (the old client's HUD panel)

    @EventHandler
    private void onVanishListRender(meteordevelopment.meteorclient.events.render.Render2DEvent event) {
        if (!antiVanish.get() || !vanishList.get() || !AntiVanish.shouldShowHud()) return;
        List<AntiVanish.HudEntry> entries = AntiVanish.hudEntries();
        if (entries.isEmpty()) return;
        var text = meteordevelopment.meteorclient.renderer.text.TextRenderer.get();
        double lineH = text.getHeight() + 1;
        double x = vanishListX.get();
        double y = vanishListY.get();
        double tagW = 0;
        double valueW = 0;
        for (AntiVanish.HudEntry entry : entries) {
            tagW = Math.max(tagW, text.getWidth(AntiVanish.hudTag(entry)));
            valueW = Math.max(valueW, text.getWidth(AntiVanish.hudValue(entry)));
        }
        double w = tagW + 8 + valueW;
        meteordevelopment.meteorclient.renderer.Renderer2D.COLOR.begin();
        meteordevelopment.meteorclient.renderer.Renderer2D.COLOR.quad(x - 3, y - 3, w + 6, lineH * entries.size() + 4, new meteordevelopment.meteorclient.utils.render.color.Color(0, 0, 0, 140));
        meteordevelopment.meteorclient.renderer.Renderer2D.COLOR.render();
        text.beginBig();
        int i = 0;
        for (AntiVanish.HudEntry entry : entries) {
            String tag = AntiVanish.hudTag(entry);
            boolean urgent = "ALERT".equals(tag) || "VANISH".equals(tag);
            double rowY = y + lineH * i++;
            text.render(tag, x, rowY, urgent ? new meteordevelopment.meteorclient.utils.render.color.Color(255, 85, 85, 255) : new meteordevelopment.meteorclient.utils.render.color.Color(170, 170, 170, 255));
            text.render(AntiVanish.hudValue(entry), x + tagW + 8, rowY, new meteordevelopment.meteorclient.utils.render.color.Color(255, 255, 255, 255));
        }
        text.end();
    }
}
