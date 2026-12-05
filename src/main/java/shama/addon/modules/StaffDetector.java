package shama.addon.modules;

import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import java.util.TreeSet;
import net.minecraft.network.packet.c2s.play.ChatCommandSignedC2SPacket;
import net.minecraft.network.packet.c2s.play.CommandExecutionC2SPacket;
import net.minecraft.world.World;
import shama.addon.donut.Donut.DonutGoliaths;
import shama.addon.util.Bridge.ScreenText;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.world.GameMode;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map.Entry;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BundleS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket.Action;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket;
import net.minecraft.scoreboard.Team;
import shama.addon.detect.Staff.NameFilter;
import shama.addon.detect.Staff.ShardTracker;
import shama.addon.detect.Staff.StaffAlarm;
import shama.addon.detect.Staff.StaffGhost;
import shama.addon.detect.Staff.StaffMatcher;
import shama.addon.util.Bridge.ModuleChat;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient.Redirect;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.zip.GZIPInputStream;
import net.minecraft.text.ClickEvent.OpenUrl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Staff Detector++ — flags likely staff by gamemode, watched names, staff-role tags, or unusual names, and alerts when they go ONLINE or OFFLINE (popup + chat + sound). */
public class StaffDetector extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final SettingGroup sgAlerts = settings.createGroup("Alerts");

    // ---- detection methods (each a tick) ----
    private final Setting<Boolean> spectator = sg.add(new BoolSetting.Builder().name("spectator").description("Flag tab-list players in spectator mode (common for staff watching you).").defaultValue(true).build());
    private final Setting<Boolean> creative = sg.add(new BoolSetting.Builder().name("creative").description("Flag tab-list players in creative mode.").defaultValue(true).build());
    private final Setting<List<String>> watchedPlayers = sg.add(new StringListSetting.Builder().name("staff-usernames").description("Exact staff usernames — anyone here is always alerted on when they're online (case-insensitive). Pre-filled with known DonutSMP staff; add or remove freely.").defaultValue(List.of("0Gsummer", "Bigboss_jeff123", "Bronuts", "Dough4", "DrDonutt", "Fallerfly", "FluffyMaster07", "Frwost", "ItszDaBaby", "Itszdeath", "LzouZMp5", "Munkerlich", "NoahvdAa", "Pastagamer08", "Rokezy", "RyuuI_", "W1zoX_", "_chaon", "archivePedro", "bautiedgar", "showered")).build());
    private final Setting<Boolean> detectRoles = sg.add(new BoolSetting.Builder().name("detect-roles").description("Flag anyone whose tab-list name shows a staff tag like (Admin)/(Mod)/[Staff]/(Dev).").defaultValue(true).build());

    // ---- prefix detection with its own black/whitelist ----
    private final Setting<Boolean> detectPrefixes = sg.add(new BoolSetting.Builder().name("detect-prefixes").description("Turn prefix/name detection on or off. Uses the blacklist and whitelist below.").defaultValue(true).build());
    private final Setting<List<String>> prefixBlacklist = sg.add(new StringListSetting.Builder().name("prefix-blacklist").description("If a player's name contains any of these words/prefixes, flag them (e.g. dev, admin, mod, staff). Also includes the star symbols servers commonly put on staff ranks.").defaultValue(List.of("dev", "admin", "mod", "owner", "staff", "helper", "\u2605", "\u2606", "\u272A", "\u2B50")).visible(detectPrefixes::get).build());
    private final Setting<List<String>> prefixWhitelist = sg.add(new StringListSetting.Builder().name("prefix-whitelist").description("If a player's name contains any of these, never flag them by name/prefix (e.g. +, media, yt, or the camera icon servers give content creators). Overrides the blacklist and unusual-name check.").defaultValue(List.of("+", "media", "yt", "twitch", "\uD83D\uDCF7", "\uD83C\uDFA5", "\u25B6")).visible(detectPrefixes::get).build());
    private final Setting<Boolean> detectUnusualNames = sg.add(new BoolSetting.Builder().name("flag-odd-names").description("On top of the blacklist, also flag any name with a space or a character a normal Minecraft name can't have (coloured/bracketed staff names). Still respects the whitelist.").defaultValue(false).visible(detectPrefixes::get).build());

    // ---- alerts ----
    private final Setting<Boolean> onlineAlert = sgAlerts.add(new BoolSetting.Builder().name("online-alert").description("Alert when a flagged player comes online / appears.").defaultValue(true).build());
    private final Setting<Boolean> offlineAlert = sgAlerts.add(new BoolSetting.Builder().name("offline-alert").description("Alert when a flagged player goes offline / leaves.").defaultValue(true).build());
    private final SettingGroup sgPanel = settings.createGroup("Panel");
    private final Setting<Boolean> panel = sgPanel.add(new BoolSetting.Builder()
        .name("panel").description("Show a small on-screen list of the flagged staff who are currently online.").defaultValue(true).build());
    private final Setting<Integer> panelX = sgPanel.add(new IntSetting.Builder()
        .name("panel-x").description("Panel position from the left of the screen.").defaultValue(4).min(0).max(3840).sliderRange(0, 800).visible(panel::get).build());
    private final Setting<Integer> panelY = sgPanel.add(new IntSetting.Builder()
        .name("panel-y").description("Panel position from the top of the screen.").defaultValue(80).min(0).max(2160).sliderRange(0, 600).visible(panel::get).build());
    private final Setting<SettingColor> panelColor = sgPanel.add(new ColorSetting.Builder()
        .name("panel-text-color").description("Colour of the names in the panel.").defaultValue(new SettingColor(255, 80, 80, 255)).visible(panel::get).build());

    private final Setting<Boolean> popup = sgAlerts.add(new BoolSetting.Builder().name("popup").description("Show a title/subtitle popup on screen. Off by default — chat is less intrusive when several staff log on at once.").defaultValue(false).build());
    private final Setting<Boolean> chat = sgAlerts.add(new BoolSetting.Builder().name("chat").description("Print the alert in chat.").defaultValue(true).build());
    private final Setting<Boolean> sound = sgAlerts.add(new BoolSetting.Builder().name("sound").description("Play a sound on alert.").defaultValue(false).build());


    private final SettingGroup sgSl = settings.createGroup("DonutSMP staff list");
    private final Setting<Boolean> donutStaffList = sgSl.add(new BoolSetting.Builder().name("donut-staff-list").description("Keep a list of the DonutSMP staff online (from the known staff and their ranks), mark the vanished and spectating ones, tell you which are on your shard and sound an alarm when one is watching you. Shown in the panel.").defaultValue(false).build());
    private final Setting<Boolean> slRegionAlert = sgSl.add(new BoolSetting.Builder().name("server-alert").description("Alarm when a staff member is proven to be on your shard (region), not just online somewhere on the server.").defaultValue(true).visible(donutStaffList::get).build());


    private final SettingGroup sgSv = settings.createGroup("Staff live");
    private final Setting<Boolean> staffLive = sgSv.add(new BoolSetting.Builder().name("staff-live").description("Tell you when DonutSMP staff go live on YouTube or TikTok: a chat line with a watch link, a chime, and a line in the panel with the stream title while they are live. Checks the channels below over the internet.").defaultValue(false).build());
    private final Setting<List<String>> svChannels = sgSv.add(new StringListSetting.Builder().name("channels").description("Channels to watch, as yt:handle or tt:handle.").defaultValue(List.of("yt:wizoxlol", "yt:pastagamer08", "tt:pastagamer08", "tt:theauzzi", "tt:u_vv7_", "yt:DrDonutt")).visible(staffLive::get).build());
    private final Setting<Integer> svInterval = sgSv.add(new IntSetting.Builder().name("check-every").description("How often to check the channels, in seconds.").defaultValue(60).range(15, 600).sliderRange(15, 600).visible(staffLive::get).build());

    private final Map<String, String> flaggedOnline = new HashMap<>(); // name -> reason

    public StaffDetector() { super(shama.addon.ShamaAddon.HUNT, "staff-detector++", "Alerts (popup/chat/sound) when likely staff go online or offline. Also tracks DonutSMP staff and media: staff list, staff live and the media base finder."); }

    @Override public void onActivate() { flaggedOnline.clear(); staffListWasOn = false; active = this; if (mediaBaseFinder.get()) media.onEnable(); }

    @Override public void onDeactivate() { if (staffListWasOn) staffList.onDisable(); staffListWasOn = false; if (liveWasOn) live.onDisable(); liveWasOn = false; active = null; if (mediaBaseFinder.get()) media.onDisable(); }

    private String reasonFor(PlayerListEntry e) {
        String plain = e.getProfile().name();
        Text dn = e.getDisplayName();
        String display = dn != null ? dn.getString() : plain;
        GameMode gm = e.getGameMode();
        if (spectator.get() && gm == GameMode.SPECTATOR) return "spectator";
        if (creative.get() && gm == GameMode.CREATIVE) return "creative";
        if (plain != null) for (String w : watchedPlayers.get()) if (plain.equalsIgnoreCase(w)) return "watched";
        String low = display.toLowerCase();
        if (detectRoles.get() && (low.contains("(admin)") || low.contains("(mod)") || low.contains("(owner)") || low.contains("[staff]") || low.contains("(helper)") || low.contains("(dev)"))) return "staff role";
        if (detectPrefixes.get()) {
            // whitelist wins: if any whitelisted term is in the name, never flag by prefix/unusual
            boolean whitelisted = false;
            for (String w : prefixWhitelist.get()) if (!w.isBlank() && low.contains(w.toLowerCase())) { whitelisted = true; break; }
            if (!whitelisted) {
                for (String b : prefixBlacklist.get()) if (!b.isBlank() && low.contains(b.toLowerCase())) return "blacklisted prefix";
                if (detectUnusualNames.get()) {
                    boolean unusual = display.contains(" ") || (plain != null && !plain.matches("[a-zA-Z0-9_]+")) || !display.replaceAll("§.", "").matches("[a-zA-Z0-9_ ]+");
                    if (unusual) return "unusual name";
                }
            }
        }
        return null;
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.getNetworkHandler() == null) return;
        Set<String> seen = new HashSet<>();
        for (PlayerListEntry e : mc.getNetworkHandler().getPlayerList()) {
            String reason = reasonFor(e);
            if (reason == null) continue;
            Text dn = e.getDisplayName();
            String name = dn != null ? dn.getString() : e.getProfile().name();
            seen.add(name);
            if (!flaggedOnline.containsKey(name)) {           // newly online
                flaggedOnline.put(name, reason);
                if (onlineAlert.get()) alert(name, reason, true);
            }
        }
        // anyone previously flagged but no longer in tab = went offline
        flaggedOnline.keySet().removeIf(name -> {
            if (!seen.contains(name)) { if (offlineAlert.get()) alert(name, flaggedOnline.get(name), false); return true; }
            return false;
        });
    }

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        if (donutStaffList.get()) {
            StaffGhost.renderNote(event);
            StaffGhost.render();
        }
        if (panel.get() && donutStaffList.get()) drawStaffList();
        if (panel.get() && staffLive.get()) drawLive();
        if (!panel.get() || flaggedOnline.isEmpty()) return;
        var text = meteordevelopment.meteorclient.renderer.text.TextRenderer.get();
        double x = panelX.get(), y = panelY.get();
        String header = "Staff online (" + flaggedOnline.size() + ")";
        double w = text.getWidth(header);
        for (String n : flaggedOnline.keySet()) w = Math.max(w, text.getWidth(n) + 8);
        double lineH = text.getHeight() + 1;
        double h = lineH * (flaggedOnline.size() + 1) + 6;

        Renderer2D.COLOR.begin();
        Renderer2D.COLOR.quad(x - 3, y - 3, w + 8, h, new Color(0, 0, 0, 140));
        Renderer2D.COLOR.render();

        text.beginBig();
        text.render(header, x, y, new Color(255, 255, 255, 255));
        int i = 1;
        for (String n : flaggedOnline.keySet()) {
            text.render("- " + n, x, y + lineH * i, panelColor.get());
            i++;
        }
        text.end();
    }

    private void alert(String name, String reason, boolean online) {
        String state = online ? "ONLINE" : "OFFLINE";
        if (chat.get()) {
            if (online) shama.addon.util.Chat.warning("[StaffDetector] %s is %s (%s)", name, state, reason);
            else shama.addon.util.Chat.info("[StaffDetector] %s went %s (%s)", name, state, reason);
        }
        if (popup.get() && mc.inGameHud != null) {
            mc.inGameHud.setTitleTicks(2, 40, 8);
            mc.inGameHud.setTitle(Text.literal((online ? "§c⚠ Staff " : "§a✔ Staff ") + state));
            mc.inGameHud.setSubtitle(Text.literal("§7" + name + " §8(" + reason + ")"));
        }
        if (sound.get() && mc.getSoundManager() != null) {
            try {
                if (mc.world != null && mc.player != null) mc.world.playSound(mc.player, mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                    online ? SoundEvents.BLOCK_NOTE_BLOCK_PLING : SoundEvents.BLOCK_NOTE_BLOCK_BASS, net.minecraft.sound.SoundCategory.PLAYERS, 1.0f, online ? 1.5f : 0.8f);
            } catch (Throwable ignored) {}
        }
    }

    @Override public String getInfoString() { return flaggedOnline.size() + " flagged"; }

    // ------------------------------------------------------------------ DonutSMP staff list

    private final StaffList staffList = new StaffList();
    private boolean staffListWasOn;
    private static volatile StaffDetector active;

    /** The DonutSMP staff list while it is on, for hidden-player-detect++'s anti vanish to ask; otherwise null. */
    static StaffList staffList() {
        StaffDetector m = active;
        return m != null && m.isActive() && m.donutStaffList.get() ? m.staffList : null;
    }

    @EventHandler
    private void onStaffListTick(TickEvent.Post event) {
        boolean on = donutStaffList.get();
        if (on && !staffListWasOn) staffList.onEnable();
        else if (!on && staffListWasOn) staffList.onDisable();
        staffListWasOn = on;
        if (on) staffList.onTick();
    }

    @EventHandler
    private void onStaffListPacket(PacketEvent.Receive event) {
        if (donutStaffList.get() && staffListWasOn) staffList.onPacketNetty(event);
    }

    /** The staff list rows in the panel, under the flagged-staff list: name, then VANISHED / SPECTATOR / watching / distance. */
    private void drawStaffList() {
        StaffList.HudList list = StaffList.hudRows();
        if (list.rows().isEmpty()) return;
        var text = meteordevelopment.meteorclient.renderer.text.TextRenderer.get();
        double lineH = text.getHeight() + 1;
        double x = panelX.get();
        double y = panelY.get() + (flaggedOnline.isEmpty() ? 0 : lineH * (flaggedOnline.size() + 1) + 10);
        String header = "DonutSMP staff (" + (list.rows().size() + list.more()) + ")";
        java.util.List<String> lines = new java.util.ArrayList<>();
        for (StaffList.HudRow row : list.rows()) {
            String state = row.presence() == StaffList.Presence.VANISHED ? " VANISHED" : (row.presence() == StaffList.Presence.SPECTATOR ? " SPECTATOR" : "");
            if (row.watching()) state += " · watching " + row.watchingFor();
            else if (row.nearby()) state += String.format(" · %.0fm", row.distance());
            lines.add(row.name() + state);
        }
        if (list.more() > 0) lines.add("+" + list.more() + " more");
        double w = text.getWidth(header);
        for (String l : lines) w = Math.max(w, text.getWidth(l) + 8);
        Renderer2D.COLOR.begin();
        Renderer2D.COLOR.quad(x - 3, y - 3, w + 8, lineH * (lines.size() + 1) + 6, new Color(0, 0, 0, 140));
        Renderer2D.COLOR.render();
        text.beginBig();
        text.render(header, x, y, new Color(255, 255, 255, 255));
        int i = 1;
        for (String l : lines) text.render(l, x, y + lineH * i++, panelColor.get());
        text.end();
    }

    /** The DonutSMP staff list: every known staff member online, whether they are vanished or spectating, which ones are on your shard, and an alarm when one is watching you. */
    final class StaffList {
        boolean isEnabled() {
            return StaffDetector.this.isActive() && donutStaffList.get();
        }

        StaffDetector outer() {
            return StaffDetector.this;
        }

        public static final List<String> DONUT_STAFF = List.of(
            "FluffyMaster07",
            "archivePedro",
            "Munkerlich",
            "Frenk_Btw",
            "Napooo_",
            "auzzitech",
            "CryptoDaveYT",
            "W1zox_",
            "ZEEF69",
            "showered",
            "CaptainMoose35",
            "BobIsFound",
            "NoahvdAa",
            "0GSummer",
            "LzouzMP5",
            "Pastagamer08",
            "u_vv",
            "Owen1212055",
            "Splaterd",
            "Fallerfly",
            "Bloodspulse",
            "_chaon",
            "Dough4",
            "evify"
        );
        private static final Set<String> STAFF_KEYS = staffKeys();
        private static final StaffMatcher RANKS = new StaffMatcher(
            "Ranks + Markers + Team",
            "owner, co-owner, manager, admin, administrator, developer, dev, sr-admin, sr-mod, senior-mod, moderator, mod, trial-mod, sr-helper, senior-helper, helper, trial-helper, support, staff",
            "U+2605 U+2606 U+2726 U+2727 U+272A U+272F U+2730 U+2B50",
            false,
            5,
            String.join(",", DONUT_STAFF),
            ""
        );
        private static final int SCAN_INTERVAL_TICKS = 10;
        private static final int SETTLE_TICKS = 60;
        private static final int VANISH_CONFIRM_SCANS = 2;
        private static final int GROUP_THRESHOLD = 3;
        private static final int ALERT_GATHER_TICKS = 5;
        private static final int SWITCH_ECHO_TICKS = 20;
        public static final long ALERT_HIGHLIGHT_MS = 4000L;
        private static final long ALERT_COOLDOWN_MS = 120000L;
        private static final long SERVER_MARK_MS = 600000L;
        private static final int MAX_ROWS = 8;
        private static final float ALARM_SECONDS = 3.0F;
        private static final long SHARED_ALARM_MS = 5000L;
        private static final long NEARBY_GRACE_MS = 10000L;
        private static final long SIGHTING_GRACE_MS = 10000L;
        private static final long WATCH_GRACE_MS = 10000L;
        private static final Pattern ACCOUNT_NAME = Pattern.compile("[.*]?[A-Za-z0-9_]{1,16}");

        private final Map<UUID, StaffList.Staff> staff = new LinkedHashMap<>();
        private List<StaffList.Staff> sorted = List.of();
        private boolean resort;
        private final Map<UUID, StaffList.Classified> classified = new HashMap<>();
        private final Map<UUID, StaffList.Sighting> sightings = new HashMap<>();
        private final Queue<StaffList.GameModeSwitch> switches = new ConcurrentLinkedQueue<>();
        private final Map<UUID, String> pendingAlerts = new LinkedHashMap<>();
        private final StaffAlarm alarm = new StaffAlarm();
        private ClientPlayNetworkHandler connection;
        private final ShardTracker shard = new ShardTracker();
        private int ticksToScan;
        private int settleTicks;
        private boolean primed;
        private int alertGather;
        private int tickCount;


            void onEnable() {
            this.forget();
            MinecraftClient mc = MinecraftClient.getInstance();
            this.connection = mc.getNetworkHandler();
            this.shard.clear();
            this.settleTicks = 0;
            this.ticksToScan = 0;
            this.primed = false;
        }

            void onDisable() {
            this.forget();
            this.connection = null;
            this.shard.clear();
        }

        private void forget() {
            this.staff.clear();
            this.sorted = List.of();
            this.classified.clear();
            this.forgetShard();
        }

        private void forgetShard() {
            this.switches.clear();
            this.sightings.clear();
            this.pendingAlerts.clear();
            this.alarm.stop();
            this.resort = true;
        }

        public static boolean shouldShowHud() {
            StaffList module = instance();
            return module != null && module.isEnabled() && !module.sorted.isEmpty();
        }

        public static StaffList.HudList hudRows() {
            StaffList module = instance();
            if (module != null && module.isEnabled()) {
                List<StaffList.Staff> all = module.sorted;
                int shown = all.size() <= 8 ? all.size() : 7;
                long now = System.currentTimeMillis();
                List<StaffList.HudRow> rows = new ArrayList<>(shown);

                for (int i = 0; i < shown; i++) {
                    StaffList.Staff s = all.get(i);
                    StaffList.Sighting seen = module.sightings.get(s.id);
                    boolean watching = seen != null && seen.watching(now);
                    boolean nearby = seen != null && seen.nearby;
                    float alert = seen == null ? 0.0F : Math.max(0.0F, Math.min(1.0F, (float)(seen.highlightUntil - now) / 4000.0F));
                    String shownName = NameFilter.apply(s.name);
                    rows.add(
                        new StaffList.HudRow(
                            shownName,
                            s.id,
                            s.presence,
                            watching,
                            watching ? Math.max(0L, now - seen.watchingSince) : -1L,
                            nearby,
                            nearby ? seen.distance : -1.0F,
                            alert,
                            !shownName.equals(s.name)
                        )
                    );
                }

                return new StaffList.HudList(rows, all.size() - shown);
            } else {
                return StaffList.HudList.EMPTY;
            }
        }

        public static String formatAge(long ms) {
            long total = Math.max(0L, ms) / 1000L;
            long hours = total / 3600L;
            long minutes = total / 60L % 60L;
            long seconds = total % 60L;
            StringBuilder out = new StringBuilder(8);
            if (hours > 0L) {
                out.append(hours).append(minutes < 10L ? ":0" : ":");
            }

            return out.append(minutes).append(seconds < 10L ? ":0" : ":").append(seconds).toString();
        }

        public static boolean isStaffName(String name) {
            return name != null && STAFF_KEYS.contains(name.toLowerCase(Locale.ROOT));
        }

        public static boolean isInYourRegion(UUID id) {
            StaffList module = instance();
            if (module != null && module.isEnabled() && id != null) {
                StaffList.Sighting seen = module.sightings.get(id);
                return seen != null && seen.marked(System.currentTimeMillis());
            } else {
                return false;
            }
        }

        public static void provenHere(UUID id, String name) {
            StaffList module = instance();
            if (module != null && module.isEnabled() && module.outer().slRegionAlert.get() && id != null && name != null) {
                long now = System.currentTimeMillis();
                StaffList.Sighting seen = module.sightings.computeIfAbsent(id, key -> new StaffList.Sighting());
                if (!seen.marked(now)) {
                    module.resort = true;
                }

                seen.prove(now);
                if (!seen.coolingDown(now)) {
                    module.alert(id, seen, now, name);
                }
            }
        }

        public static boolean alarmedRecently(UUID id) {
            StaffList module = instance();
            if (module != null && module.isEnabled() && id != null) {
                StaffList.Sighting seen = module.sightings.get(id);
                return seen != null && seen.alertedAt != 0L && System.currentTimeMillis() - seen.alertedAt < 5000L;
            } else {
                return false;
            }
        }

        private static Set<String> staffKeys() {
            Set<String> keys = new HashSet<>();

            for (String name : DONUT_STAFF) {
                keys.add(name.toLowerCase(Locale.ROOT));
            }

            return Set.copyOf(keys);
        }

        private static StaffList instance() {
            return StaffDetector.staffList();
        }

        void onPacketNetty(meteordevelopment.meteorclient.events.packets.PacketEvent.Receive event) {
            if (slRegionAlert.get()) {
                if (event.packet instanceof PlayerListS2CPacket info) {
                    this.queueSwitches(info);
                } else if (event.packet instanceof BundleS2CPacket bundle) {
                    for (Packet<?> packet : bundle.getPackets()) {
                        if (packet instanceof PlayerListS2CPacket info) {
                            this.queueSwitches(info);
                        }
                    }
                }
            }
        }

        private void queueSwitches(PlayerListS2CPacket info) {
            EnumSet<Action> actions = info.getActions();
            if (actions.contains(Action.UPDATE_GAME_MODE) && !actions.contains(Action.ADD_PLAYER)) {
                for (net.minecraft.network.packet.s2c.play.PlayerListS2CPacket.Entry entry : info.getEntries()) {
                    if (entry != null && entry.comp_1106() != null) {
                        this.switches.offer(new StaffList.GameModeSwitch(entry.comp_1106(), entry.gameMode()));
                    }
                }
            }
        }

        void onTick() {
            this.alarm.tick();
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayNetworkHandler conn = mc.getNetworkHandler();
            if (conn != null && mc.player != null && mc.world != null) {
                boolean moved = this.shard.moved(mc);
                if (conn != this.connection) {
                    this.connection = conn;
                    this.forget();
                    this.settleTicks = 60;
                    this.primed = false;
                } else if (moved) {
                    this.forgetShard();
                }

                if (this.settleTicks > 0) {
                    this.settleTicks--;
                }

                this.tickCount++;
                long now = System.currentTimeMillis();
                if (slRegionAlert.get()) {
                    this.drainSwitches(conn, mc.player.getUuid(), now);
                    this.trackBodies(mc, now);
                }

                if (--this.ticksToScan <= 0) {
                    this.ticksToScan = 10;
                    StaffList.Changes changes = this.scan(mc, conn, now);
                    if (this.primed) {
                        this.announce(mc, changes);
                    } else if (this.settleTicks == 0) {
                        this.primed = true;
                    }
                }

                if (!this.pendingAlerts.isEmpty() && --this.alertGather <= 0) {
                    this.raise();
                }

                if (this.resort) {
                    this.sortView(now);
                }
            } else {
                if (this.connection != null || !this.staff.isEmpty() || !this.classified.isEmpty() || !this.sightings.isEmpty()) {
                    this.forget();
                }

                this.switches.clear();
                this.connection = null;
                this.shard.clear();
                this.primed = false;
            }
        }

        private StaffList.Changes scan(MinecraftClient mc, ClientPlayNetworkHandler conn, long now) {
            UUID self = mc.player.getUuid();
            Set<UUID> listed = new HashSet<>();

            for (PlayerListEntry info : conn.getListedPlayerListEntries()) {
                listed.add(info.getProfile().id());
            }

            StaffList.Changes changes = new StaffList.Changes();
            Set<UUID> inTab = new HashSet<>();

            for (PlayerListEntry info : conn.getPlayerList()) {
                GameProfile profile = info.getProfile();
                UUID id = profile.id();
                String name = profile.name();
                if (id != null && !id.equals(self) && isStaffName(name) && isAccount(id, name)) {
                    inTab.add(id);
                    StaffMatcher.Match rank = this.rank(info, id, name);
                    StaffList.Presence presence = info.getGameMode() == GameMode.SPECTATOR
                        ? StaffList.Presence.SPECTATOR
                        : (listed.contains(id) ? StaffList.Presence.ONLINE : StaffList.Presence.VANISHED);
                    StaffList.Staff tracked = this.staff.get(id);
                    if (tracked == null) {
                        tracked = new StaffList.Staff(id);
                        this.staff.put(id, tracked);
                        tracked.update(name, rank, presence);
                        changes.joined.add(tracked);
                    } else {
                        StaffList.Presence before = tracked.presence;
                        tracked.update(name, rank, presence);
                        tracked.offTabScans = 0;
                        if (before != presence) {
                            changes.changed.add(tracked);
                        }
                    }
                }
            }

            this.classified.keySet().retainAll(inTab);
            Iterator<StaffList.Staff> it = this.staff.values().iterator();

            while (it.hasNext()) {
                StaffList.Staff tracked = it.next();
                if (!inTab.contains(tracked.id)) {
                    if (mc.world.getPlayerByUuid(tracked.id) != null) {
                        if (++tracked.offTabScans >= 2 && tracked.presence != StaffList.Presence.VANISHED) {
                            tracked.presence = StaffList.Presence.VANISHED;
                            changes.changed.add(tracked);
                        }
                    } else {
                        it.remove();
                        changes.left.add(tracked);
                    }
                }
            }

            this.pruneSightings(now);
            this.sortView(now);
            return changes;
        }

        private void sortView(long now) {
            List<StaffList.Staff> view = new ArrayList<>(this.staff.values());
            view.sort(
                Comparator.<StaffList.Staff>comparingInt(s -> this.group(s, now))
                    .thenComparingInt(s -> s.seniority)
                    .thenComparing(s -> s.name, String.CASE_INSENSITIVE_ORDER)
            );
            this.sorted = List.copyOf(view);
            this.resort = false;
        }

        private int group(StaffList.Staff s, long now) {
            StaffList.Sighting seen = this.sightings.get(s.id);
            if (seen != null && seen.nearby) {
                return 0;
            } else if (seen != null && seen.marked(now)) {
                return 1;
            } else {
                return s.presence != StaffList.Presence.ONLINE ? 2 : 3;
            }
        }

        private static boolean isAccount(UUID id, String name) {
            return name != null && id.version() != 2 && ACCOUNT_NAME.matcher(name).matches();
        }

        private StaffMatcher.Match rank(PlayerListEntry info, UUID id, String name) {
            Team team = info.getScoreboardTeam();
            Text display = info.getDisplayName();
            Text prefix = team == null ? null : team.getPrefix();
            Text suffix = team == null ? null : team.getSuffix();
            StaffList.Classified last = this.classified.get(id);
            if (last != null && last.isFor(name, display, team, prefix, suffix)) {
                return last.match();
            } else {
                StaffMatcher.Match match = RANKS.match(name, team == null ? null : team.getName(), plain(display), plain(prefix), plain(suffix));
                this.classified.put(id, new StaffList.Classified(name, display, team, prefix, suffix, match));
                return match;
            }
        }

        private static String plain(Text component) {
            return component == null ? null : component.getString();
        }

        private void drainSwitches(ClientPlayNetworkHandler conn, UUID self, long now) {
            StaffList.GameModeSwitch change;
            while ((change = this.switches.poll()) != null) {
                UUID id = change.id();
                if (!id.equals(self)) {
                    StaffList.Staff tracked = this.staff.get(id);
                    String name;
                    if (tracked != null) {
                        name = tracked.name;
                    } else {
                        PlayerListEntry info = conn.getPlayerListEntry(id);
                        name = info == null ? null : info.getProfile().name();
                        if (!isStaffName(name) || !isAccount(id, name)) {
                            continue;
                        }
                    }

                    StaffList.Sighting seen = this.sightings.computeIfAbsent(id, key -> new StaffList.Sighting());
                    if (!seen.marked(now)) {
                        this.resort = true;
                    }

                    seen.prove(now);
                    if (!seen.coolingDown(now)) {
                        GameMode mode = change.mode();
                        seen.switchAlertTick = this.tickCount;
                        seen.switchedToSpectator = mode == GameMode.SPECTATOR;
                        this.alert(id, seen, now, name);
                    }
                }
            }
        }

        private void trackBodies(MinecraftClient mc, long now) {
            ClientPlayerEntity self = mc.player;

            for (AbstractClientPlayerEntity body : mc.world.getPlayers()) {
                if (body != self) {
                    StaffList.Staff tracked = this.staff.get(body.getUuid());
                    if (tracked != null) {
                        StaffList.Sighting seen = this.sightings.computeIfAbsent(tracked.id, key -> new StaffList.Sighting());
                        seen.prove(now);
                        seen.bodyTick = this.tickCount;
                        seen.distance = self.distanceTo(body);
                        if (!seen.nearby) {
                            seen.nearby = true;
                            this.resort = true;
                            boolean newAppearance = seen.bodyLostAt == 0L || now - seen.bodyLostAt > 10000L;
                            if (newAppearance) {
                                this.alert(tracked.id, seen, now, tracked.name);
                            }
                        }
                    }
                }
            }

            for (StaffList.Sighting seen : this.sightings.values()) {
                if (seen.nearby && seen.bodyTick != this.tickCount) {
                    seen.nearby = false;
                    seen.bodyLostAt = now;
                    this.resort = true;
                }
            }
        }

        private void pruneSightings(long now) {
            Iterator<Entry<UUID, StaffList.Sighting>> it = this.sightings.entrySet().iterator();

            while (it.hasNext()) {
                Entry<UUID, StaffList.Sighting> entry = it.next();
                StaffList.Sighting seen = entry.getValue();
                if (this.staff.containsKey(entry.getKey())) {
                    seen.untrackedSince = 0L;
                } else if (seen.untrackedSince == 0L) {
                    seen.untrackedSince = now;
                } else if (now - seen.untrackedSince > 10000L) {
                    it.remove();
                    this.resort = true;
                }
            }
        }

        private void alert(UUID id, StaffList.Sighting seen, long now, String name) {
            seen.alertedAt = now;
            seen.highlightUntil = now + 4000L;
            if (this.pendingAlerts.isEmpty()) {
                this.alertGather = 5;
            }

            this.pendingAlerts.put(id, name);
        }

        private void raise() {
            Entry<UUID, String> first = this.pendingAlerts.entrySet().iterator().next();
            UUID id = first.getKey();
            String name = first.getValue();
            int others = this.pendingAlerts.size() - 1;
            this.pendingAlerts.clear();
            this.alarm.start("Guardian", 3.0F, 1.0F);
            StaffGhost.watching(id, name, others);
        }

        private void announce(MinecraftClient mc, StaffList.Changes changes) {
            changes.changed.removeIf(this::echoesSwitchAlert);
            if (!changes.isEmpty()) {
                List<ModuleChat.Body> lines = new ArrayList<>();
                describe(lines, changes.joined, ModuleChat.body().warn("joined").build(), (linex, s) -> {
                    linex.warn("joined");
                    String note = note(s);
                    if (note != null) {
                        linex.text(" ").danger(note);
                    }
                });
                describe(lines, changes.changed, ModuleChat.body().warn("changed visibility").build(), (linex, s) -> {
                    switch (s.presence) {
                        case ONLINE:
                            linex.text("is ").good("visible again");
                            break;
                        case SPECTATOR:
                            switchedTo(linex, GameMode.SPECTATOR.getId());
                            break;
                        case VANISHED:
                            linex.danger("vanished").text(s.offTabScans > 0 ? " (off TAB, still nearby)" : " (hidden from TAB)");
                    }
                });
                describe(lines, changes.left, ModuleChat.body().good("left").build(), (linex, s) -> {
                    if (s.presence == StaffList.Presence.VANISHED) {
                        linex.text("is ").warn("out of sight");
                    } else {
                        linex.good("left");
                    }
                });

                for (ModuleChat.Body line : lines) {
                    ModuleChat.send(StaffDetector.this, line);
                }

                boolean urgent = !changes.joined.isEmpty() || changes.changed.stream().anyMatch(s -> s.presence != StaffList.Presence.ONLINE);
                if (urgent && mc.getSoundManager() != null) {
                    mc.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.BLOCK_NOTE_BLOCK_CHIME, 1.25F));
                }
            }
        }

        private boolean echoesSwitchAlert(StaffList.Staff s) {
            StaffList.Sighting seen = this.sightings.get(s.id);
            if (seen != null && seen.switchAlertTick >= 0 && this.tickCount - seen.switchAlertTick <= 20) {
                return s.presence == StaffList.Presence.SPECTATOR
                    ? seen.switchedToSpectator
                    : s.presence == StaffList.Presence.ONLINE && !seen.switchedToSpectator;
            } else {
                return false;
            }
        }

        private static void describe(
            List<ModuleChat.Body> lines, List<StaffList.Staff> group, Text groupVerb, BiConsumer<ModuleChat.Body, StaffList.Staff> verb
        ) {
            if (!group.isEmpty()) {
                if (group.size() > 3) {
                    List<Text> labels = new ArrayList<>(group.size());

                    for (StaffList.Staff s : group) {
                        labels.add(label(s));
                    }

                    lines.add(list(ModuleChat.body().value(group.size()).text(" staff ").append(groupVerb).text(": "), labels));
                } else {
                    for (StaffList.Staff s : group) {
                        ModuleChat.Body line = ModuleChat.body().append(label(s)).text(" ");
                        verb.accept(line, s);
                        lines.add(line);
                    }
                }
            }
        }

        private static Text label(StaffList.Staff s) {
            return label(s.name, s.rank);
        }

        private static Text label(String name, String rank) {
            return ModuleChat.body().name(NameFilter.apply(name)).text(" (" + rank + ")").build();
        }

        private static String note(StaffList.Staff s) {
            return switch (s.presence) {
                case ONLINE -> null;
                case SPECTATOR -> "spectating";
                case VANISHED -> "vanished";
            };
        }

        private static ModuleChat.Body list(ModuleChat.Body body, List<Text> parts) {
            for (int i = 0; i < parts.size(); i++) {
                if (i > 0) {
                    body.text(", ");
                }

                body.append(parts.get(i));
            }

            return body;
        }

        static ModuleChat.Body switchedTo(ModuleChat.Body body, String mode) {
            if (mode == null) {
                return body.text("switched game mode");
            } else {
                body.text("switched to ");
                if (GameMode.SPECTATOR.getId().equals(mode)) {
                    return body.danger(mode);
                } else {
                    return GameMode.CREATIVE.getId().equals(mode) ? body.warn(mode) : body.name(mode);
                }
            }
        }
        private static final class Changes {
            final List<StaffList.Staff> joined = new ArrayList<>();
            final List<StaffList.Staff> changed = new ArrayList<>();
            final List<StaffList.Staff> left = new ArrayList<>();

            boolean isEmpty() {
                return this.joined.isEmpty() && this.changed.isEmpty() && this.left.isEmpty();
            }
        }
        private record Classified(String name, Text display, Team team, Text prefix, Text suffix, StaffMatcher.Match match) {
            boolean isFor(String name, Text display, Team team, Text prefix, Text suffix) {
                return this.display == display && this.team == team && this.prefix == prefix && this.suffix == suffix && this.name.equals(name);
            }
        }
        private record GameModeSwitch(UUID id, GameMode mode) {
        }
        public record HudList(List<StaffList.HudRow> rows, int more) {
            static final StaffList.HudList EMPTY = new StaffList.HudList(List.of(), 0);
        }
        public record HudRow(
            String name,
            UUID id,
            StaffList.Presence presence,
            boolean watching,
            long watchingForMs,
            boolean nearby,
            float distance,
            float alertLevel,
            boolean nameHidden
        ) {
            public String watchingFor() {
                return this.watching ? StaffList.formatAge(this.watchingForMs) : "";
            }

            public String distanceLabel() {
                return this.nearby ? Math.round(this.distance) + "m" : "";
            }
        }
        public static enum Presence {
            ONLINE,
            SPECTATOR,
            VANISHED;
        }
        private static final class Sighting {
            long provenAt;
            long watchingSince;
            long alertedAt;
            long highlightUntil;
            boolean nearby;
            float distance;
            long bodyLostAt;
            int bodyTick;
            int switchAlertTick = -1;
            boolean switchedToSpectator;
            long untrackedSince;

            boolean marked(long now) {
                return this.nearby || this.provenAt != 0L && now - this.provenAt < 600000L;
            }

            void prove(long now) {
                if (!this.watching(now)) {
                    this.watchingSince = now;
                }

                this.provenAt = now;
            }

            boolean watching(long now) {
                return this.nearby || this.provenAt != 0L && now - this.provenAt < 10000L;
            }

            boolean coolingDown(long now) {
                return this.alertedAt != 0L && now - this.alertedAt < 120000L;
            }
        }
        private static final class Staff {
            final UUID id;
            String name = "";
            String rank = "";
            int seniority;
            StaffList.Presence presence = StaffList.Presence.ONLINE;
            int offTabScans;

            Staff(UUID id) {
                this.id = id;
            }

            void update(String name, StaffMatcher.Match rank, StaffList.Presence presence) {
                this.name = name;
                this.rank = rank.rank();
                this.seniority = rank.seniority();
                this.presence = presence;
            }
        }
    }

    // ------------------------------------------------------------------ staff live


    // ------------------------------------------------------------------ media base finder

    private final SettingGroup sgMb = settings.createGroup("Media base finder");
    private final Setting<Boolean> mediaBaseFinder = sgMb.add(new BoolSetting.Builder().name("media-base-finder").description("Tell you which DonutSMP media (the camera-tagged team) are on the goliath you land on after /rtp, which is where their base most likely is: a chat line, a big on-screen notice with a chime right after an /rtp, and a small list on screen.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.media.onEnable(); else this.media.onDisable(); } }).build());
    private final Setting<Boolean> mbReportEmpty = sgMb.add(new BoolSetting.Builder().name("media-report-empty").description("Also say so when there are no media on the goliath.").defaultValue(true).visible(mediaBaseFinder::get).build());
    private final Setting<Boolean> mbStatusBox = sgMb.add(new BoolSetting.Builder().name("media-status-box").description("Keep a small list of the media on your goliath on screen.").defaultValue(true).visible(mediaBaseFinder::get).build());
    private final Setting<Double> mbScale = sgMb.add(new DoubleSetting.Builder().name("media-scale").description("Size of the on-screen list.").defaultValue(1).range(0.5, 3).sliderRange(0.5, 3).decimalPlaces(2).visible(() -> mediaBaseFinder.get() && mbStatusBox.get()).build());
    private final Setting<Integer> mbBoxX = sgMb.add(new IntSetting.Builder().name("media-box-x").description("On-screen list position from the left of the screen.").defaultValue(4).min(0).max(3840).sliderRange(0, 800).visible(() -> mediaBaseFinder.get() && mbStatusBox.get()).build());
    private final Setting<Integer> mbBoxY = sgMb.add(new IntSetting.Builder().name("media-box-y").description("On-screen list position from the top of the screen.").defaultValue(240).min(0).max(2160).sliderRange(0, 600).visible(() -> mediaBaseFinder.get() && mbStatusBox.get()).build());

    private final MediaBaseFinder media = new MediaBaseFinder();

    @EventHandler
    private void onMediaTick(TickEvent.Post event) {
        if (mediaBaseFinder.get()) media.onTick();
    }

    @EventHandler
    private void onMediaSend(PacketEvent.Send event) {
        if (mediaBaseFinder.get()) media.onPacketSend(event);
    }

    @EventHandler
    private void onMediaReceive(PacketEvent.Receive event) {
        if (mediaBaseFinder.get()) media.onPacketReceiveNetty(event);
    }

    @EventHandler
    private void onMediaRender(Render2DEvent event) {
        if (mediaBaseFinder.get()) media.onRender2D(event);
    }

    private final StaffLive live = new StaffLive();
    private boolean liveWasOn;

    @EventHandler
    private void onLiveTick(TickEvent.Post event) {
        boolean on = isActive() && staffLive.get();
        if (on && !liveWasOn) live.onEnable();
        else if (!on && liveWasOn) live.onDisable();
        liveWasOn = on;
    }

    /** Live streams in the panel: who, where and for how long, then the stream title. */
    private void drawLive() {
        java.util.List<StaffLive.Live> rows = live.rows();
        if (rows.isEmpty() || mc.player == null) return;
        var text = meteordevelopment.meteorclient.renderer.text.TextRenderer.get();
        double lineH = text.getHeight() + 1;
        long now = System.currentTimeMillis();
        java.util.List<String> lines = new java.util.ArrayList<>();
        for (StaffLive.Live row : rows) {
            lines.add(row.who() + "  " + row.platform() + "  ·  " + StaffLive.ago(now - row.since()));
            if (row.title() != null && !row.title().isBlank()) lines.add("  " + StaffLive.shorten(row.title()));
        }
        String header = "LIVE (" + rows.size() + ")";
        double w = text.getWidth(header);
        for (String l : lines) w = Math.max(w, text.getWidth(l) + 8);
        double x = panelX.get() + 240, y = panelY.get();
        Renderer2D.COLOR.begin();
        Renderer2D.COLOR.quad(x - 3, y - 3, w + 8, lineH * (lines.size() + 1) + 6, new Color(0, 0, 0, 140));
        Renderer2D.COLOR.render();
        text.beginBig();
        text.render(header, x, y, new Color(255, 69, 58, 255));
        int i = 1;
        for (String l : lines) text.render(l, x, y + lineH * i++, new Color(255, 255, 255, 255));
        text.end();
    }

    /** Staff live: checks DonutSMP staff YouTube and TikTok channels in the background and says when one goes live, with a watch link, a chime, and a panel line while they stay live. */
    final class StaffLive {
        private static final Logger LOGGER = LoggerFactory.getLogger("Shama");
        private static final String BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36";
        private static final Pattern CHANNEL = Pattern.compile("^(yt|tt):@?([A-Za-z0-9._-]+)$", 2);
        private static final String CANONICAL = "<link rel=\"canonical\" href=\"";
        private static final String LIVE_NOW = "\"isLiveNow\":true";
        private static final String META_TITLE = "<meta name=\"title\" content=\"";
        private static final String START = "\"startTimestamp\":\"";
        private static final int MAX_TITLE_CHARS = 48;


        private final HttpClient http = HttpClient.newBuilder().followRedirects(Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10L)).build();
        private final Map<String, Boolean> live = new ConcurrentHashMap<>();
        private final Map<String, StaffLive.Live> shown = new ConcurrentHashMap<>();
        private volatile Thread worker;


            void onEnable() {
            this.live.clear();
            this.shown.clear();
            Thread thread = new Thread(this::run, "Shama Staff Live");
            thread.setDaemon(true);
            this.worker = thread;
            thread.start();
        }

            void onDisable() {
            Thread thread = this.worker;
            this.worker = null;
            if (thread != null) {
                thread.interrupt();
            }

            this.shown.clear();
        }

        private void run() {
            long next = 0L;

            while (this.worker == Thread.currentThread()) {
                if (System.currentTimeMillis() >= next) {
                    Set<String> keys = new HashSet<>();

                    for (StaffLive.Channel channel : this.channels()) {
                        if (this.worker != Thread.currentThread()) {
                            return;
                        }

                        keys.add(channel.key());
                        this.check(channel);
                    }

                    this.live.keySet().retainAll(keys);
                    this.shown.keySet().retainAll(keys);
                    next = System.currentTimeMillis() + (long)(svInterval.get().floatValue() * 1000.0F);
                }

                try {
                    Thread.sleep(1000L);
                } catch (InterruptedException var6) {
                    return;
                }
            }
        }

        private List<StaffLive.Channel> channels() {
            List<StaffLive.Channel> out = new ArrayList<>();

            for (String entry : svChannels.get()) {
                Matcher m = CHANNEL.matcher(entry.trim());
                if (m.find()) {
                    out.add(new StaffLive.Channel(m.group(1).equalsIgnoreCase("yt"), m.group(2)));
                }
            }

            return out;
        }

        private void check(StaffLive.Channel channel) {
            StaffLive.Stream stream;
            try {
                stream = channel.youtube() ? this.youtube(channel.handle()) : this.tiktok(channel.handle());
            } catch (InterruptedException var4) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception var5) {
                LOGGER.debug("[Staff Live] check of {} failed: {}", channel.key(), var5.toString());
                return;
            }

            if (stream != null) {
                Boolean was = this.live.put(channel.key(), stream.live());
                if (stream.live() && !Boolean.TRUE.equals(was)) {
                    this.announce(channel, stream);
                }

                if (!stream.live()) {
                    this.shown.remove(channel.key());
                }
            }
        }

        private StaffLive.Stream youtube(String handle) throws Exception {
            HttpRequest request = HttpRequest.newBuilder(URI.create("https://www.youtube.com/@" + handle + "/live"))
                .timeout(Duration.ofSeconds(20L))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Accept-Encoding", "gzip")
                .header("Cookie", "SOCS=CAI; CONSENT=YES+")
                .build();
            HttpResponse<InputStream> response = this.http.send(request, BodyHandlers.ofInputStream());

            StaffLive.Stream var19;
            try (InputStream raw = response.body()) {
                if (response.statusCode() != 200) {
                    return null;
                }

                boolean gzip = response.headers().firstValue("Content-Encoding").map(v -> v.equalsIgnoreCase("gzip")).orElse(false);
                Reader in = new InputStreamReader((InputStream)(gzip ? new GZIPInputStream(raw) : raw), StandardCharsets.UTF_8);
                char[] buffer = new char[16384];
                StringBuilder window = new StringBuilder();
                String watch = null;
                String title = null;
                boolean liveNow = false;

                int n;
                while ((n = in.read(buffer)) > 0) {
                    window.append(buffer, 0, n);
                    if (watch == null) {
                        String href = after(window, "<link rel=\"canonical\" href=\"");
                        if (href != null) {
                            if (!href.contains("/watch?v=")) {
                                return StaffLive.Stream.OFFLINE;
                            }

                            watch = href;
                        }
                    }

                    if (watch != null && title == null) {
                        title = after(window, "<meta name=\"title\" content=\"");
                    }

                    if (watch != null && !liveNow) {
                        liveNow = window.indexOf("\"isLiveNow\":true") >= 0;
                    }

                    if (liveNow) {
                        String start = after(window, "\"startTimestamp\":\"");
                        if (start != null || window.length() > 4096) {
                            return new StaffLive.Stream(true, clean(title), watch, null, parseStart(start));
                        }
                    } else if (window.length() > 4096) {
                        window.delete(0, window.length() - 512);
                    }
                }

                var19 = liveNow ? new StaffLive.Stream(true, clean(title), watch, null, 0L) : StaffLive.Stream.OFFLINE;
            }

            return var19;
        }

        private StaffLive.Stream tiktok(String user) throws Exception {
            String url = "https://www.tiktok.com/api-live/user/room/?aid=1988&app_language=en&app_name=tiktok_web&sourceType=54&uniqueId="
                + URLEncoder.encode(user, StandardCharsets.UTF_8);
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20L))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36")
                .header("Accept", "application/json")
                .build();
            HttpResponse<String> response = this.http.send(request, BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return null;
            } else {
                JsonElement body = JsonParser.parseString(response.body());
                if (!body.isJsonObject()) {
                    return null;
                } else {
                    JsonObject data = object(body.getAsJsonObject(), "data");
                    JsonObject room = object(data, "liveRoom");
                    if (room != null && room.has("status")) {
                        boolean on = room.get("status").getAsInt() == 2;
                        JsonObject owner = object(data, "user");
                        String nick = owner != null && owner.has("nickname") ? owner.get("nickname").getAsString() : null;
                        String title = room.has("title") ? room.get("title").getAsString() : null;
                        long started = room.has("startTime") ? room.get("startTime").getAsLong() * 1000L : 0L;
                        return new StaffLive.Stream(on, clean(title), "https://www.tiktok.com/@" + user + "/live", nick, started);
                    } else {
                        return null;
                    }
                }
            }
        }

        private void announce(StaffLive.Channel channel, StaffLive.Stream stream) {
            String url = stream.link() != null ? stream.link() : "https://www.youtube.com/@" + channel.handle() + "/live";
            String who = stream.nick() != null && !stream.nick().equalsIgnoreCase(channel.handle())
                ? channel.handle() + " (" + stream.nick() + ")"
                : channel.handle();
            String platform = channel.youtube() ? "YouTube" : "TikTok";
            long now = System.currentTimeMillis();
            long since = stream.started() > 0L && stream.started() <= now ? stream.started() : now;
            this.shown.putIfAbsent(channel.key(), new StaffLive.Live(who, platform, stream.title(), since, now));
            LOGGER.info("[Staff Live] {} is live on {}", who, platform);
            MinecraftClient mc = MinecraftClient.getInstance();
            mc.execute(() -> {
                if ((isActive() && staffLive.get()) && mc.player != null) {
                    ModuleChat.Body body = ModuleChat.body().name(who).text(" is ").danger("LIVE").text(" on " + platform);
                    if (stream.title() != null && !stream.title().isBlank()) {
                        body.text(": " + stream.title());
                    }

                    body.text(" ").append(Text.literal("[watch]").styled(style -> style.withClickEvent(new OpenUrl(URI.create(url))).withUnderline(true)));
                    ModuleChat.send(StaffDetector.this, body);
                    if (StaffDetector.this.chatFeedback) {
                        mc.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.BLOCK_NOTE_BLOCK_CHIME, 1.25F));
                    }
                }
            });
        }

        List<StaffLive.Live> rows() {
            return !(isActive() && staffLive.get()) ? List.of() : this.shown.values().stream().sorted(Comparator.comparingLong(StaffLive.Live::shownAt)).toList();
        }

        static String shorten(String title) {
            return title.length() <= 48 ? title : title.substring(0, 47).stripTrailing() + "…";
        }

        static String ago(long ms) {
            long m = ms / 60000L;
            return m < 1L ? "now" : (m < 60L ? m + "m" : m / 60L + "h " + m % 60L + "m");
        }

        private static String after(CharSequence s, String marker) {
            String text = s.toString();
            int at = text.indexOf(marker);
            int end = at < 0 ? -1 : text.indexOf(34, at + marker.length());
            return end < 0 ? null : text.substring(at + marker.length(), end);
        }

        private static String clean(String s) {
            if (s == null) {
                return null;
            } else {
                s = s.replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
                StringBuilder out = new StringBuilder(s.length());
                s.codePoints().filter(cp -> cp >= 32 && cp < 8192 || cp >= 8208 && cp < 9728).forEach(out::appendCodePoint);
                return out.toString().replaceAll("\\s+", " ").trim();
            }
        }

        private static long parseStart(String iso) {
            try {
                return iso == null ? 0L : OffsetDateTime.parse(iso).toInstant().toEpochMilli();
            } catch (RuntimeException var2) {
                return 0L;
            }
        }

        private static JsonObject object(JsonObject parent, String key) {
            if (parent == null) {
                return null;
            } else {
                JsonElement element = parent.get(key);
                return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
            }
        }
        private record Channel(boolean youtube, String handle) {
            String key() {
                return (this.youtube ? "yt:" : "tt:") + this.handle.toLowerCase(Locale.ROOT);
            }
        }
        private record Live(String who, String platform, String title, long since, long shownAt) {
        }
        private record Stream(boolean live, String title, String link, String nick, long started) {
            static final StaffLive.Stream OFFLINE = new StaffLive.Stream(false, null, null, null, 0L);
        }
    }

    /** Media base finder: the old client's media base finder. After /rtp, says which DonutSMP media are on the goliath you land on, which is where their base most likely is, and keeps a small list on screen. */
    private final class MediaBaseFinder {
        private static final Logger LOGGER = LoggerFactory.getLogger("Shama");
        private static final String MEDIA_PREFIX = "\ud83d\udcf9";
        private static final String MEDIA_TEAM = "09-";
        private static final int SETTLE_TICKS = 60;
        private static final int SCAN_TICKS = 10;
        private static final int MAX_LISTED = 8;
        private static final long RTP_WINDOW_NANOS = 60000000000L;



        private final ShardTracker shard = new ShardTracker();
        private final ScreenText screenText = new ScreenText(16733695, 3.0F);
        private final Queue<UUID> modeUpdates = new ConcurrentLinkedQueue<>();
        private final Set<String> proven = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        private Set<String> here = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        private String goliath = "—";
        private int settle;
        private int ticks;
        private boolean reported;
        private boolean afterRtp;
        private volatile long rtpAt;


            void onEnable() {
            this.arrive(MinecraftClient.getInstance());
        }

            void onDisable() {
            this.shard.clear();
            this.modeUpdates.clear();
            this.proven.clear();
            this.here = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        }

        private void arrive(MinecraftClient mc) {
            this.modeUpdates.clear();
            this.proven.clear();
            this.here = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            this.settle = 60;
            this.reported = false;
            this.goliath = label(mc);
            long sent = this.rtpAt;
            this.afterRtp = sent != 0L && System.nanoTime() - sent < 60000000000L;
        }
        void onPacketSend(meteordevelopment.meteorclient.events.packets.PacketEvent.Send event) {
            String command = event.packet instanceof CommandExecutionC2SPacket plain
                ? plain.comp_808()
                : (event.packet instanceof ChatCommandSignedC2SPacket signed ? signed.comp_2532() : null);
            if (command != null) {
                String text = command.trim().toLowerCase(Locale.ROOT);
                if (text.equals("rtp") || text.startsWith("rtp ")) {
                    this.rtpAt = System.nanoTime();
                }
            }
        }
        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayNetworkHandler connection = mc.getNetworkHandler();
            ClientPlayerEntity player = mc.player;
            if (connection != null && player != null && mc.world != null) {
                if (this.shard.moved(mc)) {
                    this.arrive(mc);
                }

                this.drainModeUpdates(connection);
                if (this.settle > 0) {
                    this.settle--;
                } else if (!this.reported || ++this.ticks % 10 == 0) {
                    Set<String> found = this.scan(mc, connection, player);
                    this.goliath = label(mc);
                    if (!this.reported) {
                        this.reported = true;
                        this.here = found;
                        this.report(found);
                    } else {
                        List<String> arrived = new ArrayList<>();

                        for (String name : found) {
                            if (!this.here.contains(name)) {
                                arrived.add(name);
                            }
                        }

                        this.here = found;
                        if (!arrived.isEmpty()) {
                            this.announce(arrived, found.size(), false);
                        }
                    }
                }
            } else {
                this.shard.clear();
            }
        }

        private Set<String> scan(MinecraftClient mc, ClientPlayNetworkHandler connection, ClientPlayerEntity player) {
            Set<String> found = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            String self = player.getGameProfile().name();

            for (Team team : mc.world.getScoreboard().getTeams()) {
                if (isMedia(team)) {
                    for (String member : team.getPlayerList()) {
                        if (!member.equalsIgnoreCase(self) && (connection.getPlayerListEntry(member) == null || this.proven.contains(member))) {
                            found.add(member);
                        }
                    }
                }
            }

            return found;
        }

        private static boolean isMedia(Team team) {
            return team.getName().startsWith("09-") || team.getPrefix().getString().contains("\ud83d\udcf9");
        }
        void onPacketReceiveNetty(meteordevelopment.meteorclient.events.packets.PacketEvent.Receive event) {
            this.collect(event.packet);
        }

        private void collect(Packet<?> packet) {
            if (!(packet instanceof BundleS2CPacket bundle)) {
                if (packet instanceof PlayerListS2CPacket info) {
                    if (info.getActions().contains(Action.UPDATE_GAME_MODE) && !info.getActions().contains(Action.ADD_PLAYER)) {
                        for (PlayerListS2CPacket.Entry entry : info.getEntries()) {
                            if (entry != null && entry.comp_1106() != null) {
                                this.modeUpdates.offer(entry.comp_1106());
                            }
                        }
                    }
                }
            } else {
                for (Packet<?> inner : bundle.getPackets()) {
                    this.collect(inner);
                }
            }
        }

        private void drainModeUpdates(ClientPlayNetworkHandler connection) {
            UUID id;
            while ((id = this.modeUpdates.poll()) != null) {
                PlayerListEntry info = connection.getPlayerListEntry(id);
                if (info != null && info.getScoreboardTeam() != null && isMedia(info.getScoreboardTeam())) {
                    String name = info.getProfile().name();
                    if (this.proven.add(name)) {
                        LOGGER.info("[Media Base Finder] game mode update places {} on {}", name, this.goliath);
                    }
                }
            }
        }

        private void report(Set<String> found) {
            this.rtpAt = 0L;
            LOGGER.info("[Media Base Finder] {}: {} media {}", new Object[]{this.goliath, found.size(), found});
            if (found.isEmpty()) {
                if (mbReportEmpty.get()) {
                    ModuleChat.send(StaffDetector.this, ModuleChat.body().text("No media on ").name(this.goliath).text("."));
                }
            } else {
                this.announce(new ArrayList<>(found), found.size(), true);
            }
        }

        private void announce(List<String> names, int total, boolean summary) {
            MinecraftClient mc = MinecraftClient.getInstance();
            String list = names(names);
            String area = area(mc);
            String bases = total + (total == 1 ? " media base" : " media bases") + (area == null ? "" : " within " + area + " blocks");
            if (summary) {
                ModuleChat.send(StaffDetector.this, ModuleChat.body().text(bases + " on ").name(this.goliath).text(": ").name(list));
            } else {
                ModuleChat.send(StaffDetector.this, ModuleChat.body().name(list).text(" joined ").name(this.goliath).text(", now " + bases + "."));
                LOGGER.info("[Media Base Finder] {} joined {}, now {}", new Object[]{list, this.goliath, total});
            }

            if (summary) {
                LOGGER.info("[Media Base Finder] screen text: afterRtp={} notifications={}", this.afterRtp, StaffDetector.this.chatFeedback);
            }

            if (summary && this.afterRtp && StaffDetector.this.chatFeedback) {
                this.screenText.show(total + (total == 1 ? " Media Base" : " Media Bases"), area == null ? "on this goliath" : "within " + area + " blocks");
                mc.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.BLOCK_NOTE_BLOCK_PLING, 1.4F));
            }
        }

        private static String area(MinecraftClient mc) {
            if (mc.player != null && mc.world != null && mc.world.getRegistryKey() == World.OVERWORLD) {
                DonutGoliaths.Goliath at = DonutGoliaths.at(mc.player.getX(), mc.player.getZ());
                if (at == null) {
                    return null;
                } else {
                    int[] c = DonutGoliaths.CELLS[at.region()][at.index()];
                    String w = blocks(c[2] - c[0]);
                    String l = blocks(c[3] - c[1]);
                    return w.equals(l) ? w : w + " × " + l;
                }
            } else {
                return null;
            }
        }

        private static String blocks(int squares) {
            int value = squares * 12500;
            return value % 1000 == 0 ? value / 1000 + "k" : String.format(Locale.ROOT, "%.1fk", value / 1000.0);
        }

        private static String names(List<String> names) {
            StringBuilder out = new StringBuilder();
            int shown = Math.min(names.size(), 8);

            for (int i = 0; i < shown; i++) {
                out.append(i == 0 ? "" : ", ").append(NameFilter.apply(names.get(i)));
            }

            if (names.size() > shown) {
                out.append(" +").append(names.size() - shown);
            }

            return out.toString();
        }

        private static String label(MinecraftClient mc) {
            if (mc.player != null && mc.world != null && mc.world.getRegistryKey() == World.OVERWORLD) {
                DonutGoliaths.Goliath at = DonutGoliaths.at(mc.player.getX(), mc.player.getZ());
                return at == null ? "Off the map" : at.label();
            } else {
                return "—";
            }
        }
        void onRender2D(Render2DEvent event) {
            this.screenText.render(event.drawContext);
            if (mbStatusBox.get() && MinecraftClient.getInstance().player != null) {
                this.drawStatusBox();
            }
        }

        /** The old client's status box, drawn with Meteor's renderer: a title and the media on your goliath. */
        private void drawStatusBox() {
            List<String> lines = new ArrayList<>();
            List<Color> colors = new ArrayList<>();
            if (this.settle > 0) {
                lines.add("Checking…");
                colors.add(new Color(255, 179, 64, 255));
            } else if (this.here.isEmpty()) {
                lines.add("None here");
                colors.add(new Color(163, 163, 171, 255));
            } else {
                int shown = 0;

                for (String name : this.here) {
                    if (shown++ == 8) {
                        lines.add("+" + (this.here.size() - 8) + " more");
                        colors.add(new Color(163, 163, 171, 255));
                        break;
                    }

                    lines.add(NameFilter.apply(name));
                    colors.add(new Color(255, 255, 255, 255));
                }
            }

            String title = this.here.size() > 1 ? "MEDIA BASES ON YOUR GOLIATH" : "MEDIA BASE ON YOUR GOLIATH";
            String sub = this.goliath;
            var text = meteordevelopment.meteorclient.renderer.text.TextRenderer.get();
            double scale = mbScale.get();
            double lineH = (text.getHeight() + 1) * scale;
            double w = Math.max(text.getWidth(title), text.getWidth(sub)) * scale;
            for (String l : lines) w = Math.max(w, text.getWidth(l) * scale + 8);
            double x = mbBoxX.get(), y = mbBoxY.get();
            Renderer2D.COLOR.begin();
            Renderer2D.COLOR.quad(x - 3, y - 3, w + 8, lineH * (lines.size() + 2) + 6, new Color(0, 0, 0, 140));
            Renderer2D.COLOR.render();
            text.begin(scale, false, true);
            text.render(title, x, y, new Color(255, 85, 255, 255));
            text.render(sub, x, y + lineH, new Color(163, 163, 171, 255));
            for (int i = 0; i < lines.size(); i++) {
                text.render(lines.get(i), x, y + lineH * (i + 2), colors.get(i));
            }
            text.end();
        }
    }
}
