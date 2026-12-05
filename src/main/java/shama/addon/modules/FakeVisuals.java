package shama.addon.modules;

import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.renderer.text.TextRenderer;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.network.packet.c2s.play.CommandExecutionC2SPacket;

import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.scoreboard.ReadableScoreboardScore;
import net.minecraft.scoreboard.ScoreAccess;
import net.minecraft.scoreboard.ScoreHolder;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardCriterion.RenderType;
import net.minecraft.scoreboard.ScoreboardCriterion;
import net.minecraft.scoreboard.ScoreboardDisplaySlot;
import net.minecraft.scoreboard.ScoreboardEntry;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.scoreboard.Team;
import net.minecraft.scoreboard.number.FixedNumberFormat;
import net.minecraft.scoreboard.number.NumberFormat;
import net.minecraft.scoreboard.number.StyledNumberFormat;
import net.minecraft.text.MutableText;
import net.minecraft.text.StringVisitable;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.text.TextVisitFactory;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.texture.PlayerSkinTextureDownloader;
import net.minecraft.entity.player.PlayerSkinType;
import net.minecraft.entity.player.SkinTextures;
import net.minecraft.util.Identifier;
import net.minecraft.util.AssetInfo.TextureAsset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fake Visuals — things that only ever exist on your own screen.
 *
 * Nothing here is sent to
 * the server and nothing changes what anyone else sees: the pay command is stopped before it leaves,
 * and the sidebar is drawn by this addon rather than coming from the server. It is for screenshots
 * and winding people up, not for getting anything out of the server.
 * Skin change (from the old client) swaps the skin you see on yourself and on other players, on your screen only.
 */
public class FakeVisuals extends Module {
    private final SettingGroup sgPay = settings.createGroup("Fake Pay");

    private final Setting<Boolean> fakePay = sgPay.add(new BoolSetting.Builder()
        .name("fake-pay")
        .description("Catch your own pay command before it is sent and print a receipt that looks real. Nothing reaches the server, so no money moves and the other person sees nothing at all.")
        .defaultValue(false).build());

    private final Setting<String> payCommand = sgPay.add(new StringSetting.Builder()
        .name("command").description("The command to catch, without the slash.")
        .defaultValue("pay").visible(fakePay::get).build());

    private final Setting<String> currency = sgPay.add(new StringSetting.Builder()
        .name("currency").description("Symbol to put in front of the amount.")
        .defaultValue("$").visible(fakePay::get).build());

    private final Setting<Boolean> blockCommand = sgPay.add(new BoolSetting.Builder()
        .name("block-command")
        .description("Stop the command from being sent at all. Turning this off sends it for real, which defeats the point.")
        .defaultValue(true).visible(fakePay::get).build());

    private final SettingGroup sgBoard = settings.createGroup("Fake Sidebar");

    private final Setting<Boolean> sidebar = sgBoard.add(new BoolSetting.Builder()
        .name("sidebar")
        .description("Draw a sidebar of your own with whatever numbers you like. It is painted by this addon, so the server has no idea it is there.")
        .defaultValue(false).build());

    private final Setting<String> title = sgBoard.add(new StringSetting.Builder()
        .name("title").description("Heading at the top of the sidebar.")
        .defaultValue("Stats").visible(sidebar::get).build());

    private final Setting<List<String>> lines = sgBoard.add(new StringListSetting.Builder()
        .name("lines")
        .description("Each entry is one row. Write them however you like, e.g. \"Balance: $1,204,000\".")
        .defaultValue(List.of("Balance: $1,204,000", "Kills: 1337", "Deaths: 0", "Playtime: 412h"))
        .visible(sidebar::get).build());

    private final Setting<Integer> boardX = sgBoard.add(new IntSetting.Builder()
        .name("x").description("Distance from the left of the screen.")
        .defaultValue(1400).min(0).max(3840).sliderRange(0, 1920).visible(sidebar::get).build());
    private final Setting<Integer> boardY = sgBoard.add(new IntSetting.Builder()
        .name("y").description("Distance from the top of the screen.")
        .defaultValue(120).min(0).max(2160).sliderRange(0, 900).visible(sidebar::get).build());
    private final Setting<SettingColor> boardBg = sgBoard.add(new ColorSetting.Builder()
        .name("background").description("Colour behind the sidebar.")
        .defaultValue(new SettingColor(0, 0, 0, 140)).visible(sidebar::get).build());
    private final Setting<SettingColor> boardText = sgBoard.add(new ColorSetting.Builder()
        .name("text-color").description("Colour of the rows.")
        .defaultValue(new SettingColor(255, 255, 255, 255)).visible(sidebar::get).build());

    private final SettingGroup sgStats = settings.createGroup("Fake stats");
    private final Setting<Boolean> fakeStats = sgStats.add(new BoolSetting.Builder().name("fake-stats").description("The old client's fake stats: on your screen only, show your own name and stats on the server's real sidebar and tab list instead of a separate panel. Blank stats get scrambled numbers.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.stats.onEnable(); else this.stats.onDisable(); } }).build());
    private final Setting<String> fsName = sgStats.add(new StringSetting.Builder().name("fake-name").description("Name to show for you on the sidebar and tab list. Blank keeps your own.").defaultValue("Shama").visible(fakeStats::get).build());
    private final Setting<String> fsMoney = sgStats.add(new StringSetting.Builder().name("fake-money").description("Money to show, e.g. 1.2B. Blank scrambles it.").defaultValue("Shama").visible(fakeStats::get).build());
    private final Setting<String> fsShards = sgStats.add(new StringSetting.Builder().name("fake-shards").description("Shards to show. Blank scrambles it.").defaultValue("Shama").visible(fakeStats::get).build());
    private final Setting<String> fsKills = sgStats.add(new StringSetting.Builder().name("fake-kills").description("Kills to show. Blank scrambles it.").defaultValue("Shama").visible(fakeStats::get).build());
    private final Setting<String> fsDeaths = sgStats.add(new StringSetting.Builder().name("fake-deaths").description("Deaths to show. Blank scrambles it.").defaultValue("Shama").visible(fakeStats::get).build());
    private final Setting<String> fsPlaytime = sgStats.add(new StringSetting.Builder().name("fake-playtime").description("Playtime to show. Blank scrambles it.").defaultValue("Shama").visible(fakeStats::get).build());
    private final Setting<String> fsTeam = sgStats.add(new StringSetting.Builder().name("fake-team").description("Team to show. Blank scrambles it.").defaultValue("Shama").visible(fakeStats::get).build());

    private final SettingGroup sgSc = settings.createGroup("Skin change");
    private final Setting<Boolean> skinChange = sgSc.add(new BoolSetting.Builder().name("skin-change").description("Wear any player's skin on your own screen: one name for yourself (including your first-person arm) and one for everyone else. Skins are fetched from Mojang by name; nobody else sees the change.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.skins.onEnable(); else this.skins.onDisable(); } }).build());
    private final Setting<String> scSelfPlayerSetting = sgSc.add(new StringSetting.Builder().name("skin-self-player").description("Player whose skin you wear. Blank keeps your own.").defaultValue("").visible(skinChange::get).build());
    private final Setting<String> scOthersPlayerSetting = sgSc.add(new StringSetting.Builder().name("skin-others-player").description("Player whose skin everyone else wears on your screen. Blank keeps theirs.").defaultValue("").visible(skinChange::get).build());

    private Setting<String> statSetting(String name) {
        return switch (name) {
            case "Money" -> fsMoney;
            case "Shards" -> fsShards;
            case "Kills" -> fsKills;
            case "Deaths" -> fsDeaths;
            case "Playtime" -> fsPlaytime;
            default -> fsTeam;
        };
    }

    private final FakeStatsEngine stats = new FakeStatsEngine();
    private final SkinChange skins = new SkinChange();

    public FakeVisuals() {
        super(shama.addon.ShamaAddon.MISC, "fake-visuals++",
            "Client-side fakes for screenshots — a pay receipt that never sends, a sidebar of your own invention, fake stats and anyone's skin.");
    }

    @EventHandler
    private void onSend(PacketEvent.Send event) {
        if (!fakePay.get()) return;
        if (!(event.packet instanceof CommandExecutionC2SPacket p)) return;

        // The accessor for the command text has moved between versions, so it is found by
        // signature: the packet's only no-argument method that returns a String.
        String cmd = null;
        try {
            for (var m : p.getClass().getMethods()) {
                if (m.getParameterCount() != 0 || m.getReturnType() != String.class) continue;
                if (m.getName().equals("toString") || m.getName().equals("getName")) continue;
                Object v = m.invoke(p);
                if (v instanceof String str) { cmd = str; break; }
            }
        } catch (Throwable ignored) {}
        String want = payCommand.get();
        if (cmd == null || !cmd.toLowerCase().startsWith(want.toLowerCase() + " ")) return;

        // "pay <who> <amount>"
        String[] parts = cmd.trim().split("\\s+");
        String who = parts.length > 1 ? parts[1] : "someone";
        String amount = parts.length > 2 ? parts[2] : "0";

        if (blockCommand.get()) event.cancel();      // never leaves the client
        shama.addon.util.Chat.info("You have sent %s%s to %s.", currency.get(), amount, who);
    }

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        if (!sidebar.get()) return;
        List<String> rows = lines.get();
        if (rows.isEmpty()) return;

        TextRenderer text = TextRenderer.get();
        double lineH = text.getHeight() + 2;
        double w = text.getWidth(title.get());
        for (String r : rows) w = Math.max(w, text.getWidth(r));
        double x = boardX.get(), y = boardY.get();
        double h = lineH * (rows.size() + 1) + 8;

        Renderer2D.COLOR.begin();
        Renderer2D.COLOR.quad(x - 4, y - 4, w + 12, h, boardBg.get());
        Renderer2D.COLOR.render();

        text.beginBig();
        text.render(title.get(), x, y, new Color(255, 255, 255, 255));
        int i = 1;
        for (String r : rows) {
            text.render(r, x, y + lineH * i, boardText.get());
            i++;
        }
        text.end();
    }

    @Override
    public void onActivate() {
        if (fakeStats.get()) stats.onEnable();
        if (skinChange.get()) skins.onEnable();
    }

    @Override
    public void onDeactivate() {
        stats.onDisable();
        skins.onDisable();
    }

    @EventHandler
    private void onSkinChangeTick(TickEvent.Post event) {
        if (skinChange.get()) skins.reloadIfChanged();
    }

    /** The skin to draw for an entity: the skin change one while it is on, otherwise the original. Called from the render mixins. */
    public static SkinTextures skinFor(int entityId, SkinTextures original) {
        FakeVisuals m = meteordevelopment.meteorclient.systems.modules.Modules.get().get(FakeVisuals.class);
        return m != null && m.isActive() && m.skinChange.get() ? m.skins.skinFor(entityId, original) : original;
    }

    @EventHandler
    private void onFakeStatsTick(TickEvent.Post event) {
        if (fakeStats.get()) stats.refresh();
    }

    /** Fake stats: the old client's fake stats. Puts your own name and stats on the server's sidebar and tab list on your screen; blank stats get scrambled numbers. */
    public final class FakeStatsEngine {
        private static final Logger LOGGER = LoggerFactory.getLogger("Shama");
        private static final String OBJECTIVE = "shama_fs";
        private static final String SHOWN_BY_DEFAULT = "Shama";
        private static final int LINES = 15;
        private static final Comparator<ScoreboardEntry> ORDER = Comparator.comparingInt(ScoreboardEntry::comp_2128)
            .reversed()
            .thenComparing(ScoreboardEntry::comp_2127, String.CASE_INSENSITIVE_ORDER);
        private static final Pattern MONEY = Pattern.compile("\\$\\s?(\\d[\\d.,]*[KkMmBbTtQq]?)");
        private static final String SMALL_CAPS = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ";
        private static volatile FakeStatsEngine active;
        private final Setting<String> playerName = fsName;
        private final FakeStatsEngine.Stat money = this.stat("Money", "money", "balance", "$");
        private final List<FakeStatsEngine.Stat> stats = List.of(
            this.money,
            this.stat("Shards", "shards", "★"),
            this.stat("Kills", "kills", "\ud83d\udde1", "⚔"),
            this.stat("Deaths", "deaths", "☠"),
            this.stat("Playtime", "playtime", "⌚"),
            this.stat("Team", "team")
        );
        private long seed;
        private boolean applying;
        private Scoreboard board;
        private ScoreboardObjective fake;
        private ScoreboardObjective serverSidebar;
        private String sidebarMoney;
        private boolean nameReported;

        private FakeStatsEngine.Stat stat(String name, String... markers) {
            return new FakeStatsEngine.Stat(statSetting(name), markers);
        }

        public static boolean redirect(Scoreboard board, ScoreboardDisplaySlot slot, ScoreboardObjective objective) {
            FakeStatsEngine module = active;
            if (module == null || module.applying || slot != ScoreboardDisplaySlot.SIDEBAR) {
                return false;
            } else if (objective != null && "shama_fs".equals(objective.getName())) {
                return false;
            } else {
                module.serverSidebar = objective;
                if (objective == null) {
                    return false;
                } else {
                    ScoreboardObjective shown = module.install(board);
                    if (shown == null) {
                        return false;
                    } else {
                        module.applying = true;

                        try {
                            board.setObjectiveSlot(ScoreboardDisplaySlot.SIDEBAR, shown);
                        } finally {
                            module.applying = false;
                        }

                        return true;
                    }
                }
            }
        }

        public static Text tabName(UUID player, Text name) {
            FakeStatsEngine module = active;
            return module != null && name != null && isSelf(player) ? module.fakeTabMoney(name) : name;
        }

        public static StringVisitable tabText(StringVisitable text) {
            FakeStatsEngine module = active;
            return (StringVisitable)(module != null && text instanceof Text line ? module.fakeTabMoney(line) : text);
        }

        public static ReadableScoreboardScore tabScore(ScoreHolder holder, ReadableScoreboardScore real) {
            final FakeStatsEngine module = active;
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            return module != null && real != null && player != null && player.getNameForScoreboard().equals(holder.getNameForScoreboard())
                ? new ReadableScoreboardScore() {
                    @Override
                    public int getScore() {
                        return real.getScore();
                    }

                    @Override
                    public boolean isLocked() {
                        return real.isLocked();
                    }

                    @Override
                    public NumberFormat getNumberFormat() {
                        return real.getNumberFormat();
                    }

                    @Override
                    public MutableText getFormattedScore(NumberFormat fallback) {
                        return Text.empty().append(module.fakeTabMoney(real.getFormattedScore(fallback)));
                    }
                }
                : real;
        }

        void onEnable() {
            this.seed = ThreadLocalRandom.current().nextLong();
            active = this;
            this.refresh();
        }

        void onDisable() {
            active = null;
            this.restore();
        }

        void refresh() {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.world == null) {
                this.board = null;
                this.fake = null;
                this.serverSidebar = null;
                this.sidebarMoney = null;
            } else {
                Scoreboard current = mc.world.getScoreboard();
                if (current != this.board) {
                    this.board = current;
                    this.fake = null;
                    this.serverSidebar = null;
                }

                ScoreboardObjective shown = current.getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR);
                if (this.serverSidebar == null || this.serverSidebar.getScoreboard() != current) {
                    this.serverSidebar = shown != null && !"shama_fs".equals(shown.getName()) ? shown : null;
                }

                if (this.serverSidebar == null) {
                    this.sidebarMoney = null;
                    if (this.fake != null && shown == this.fake) {
                        this.applying = true;

                        try {
                            current.setObjectiveSlot(ScoreboardDisplaySlot.SIDEBAR, null);
                        } finally {
                            this.applying = false;
                        }
                    }
                } else {
                    ScoreboardObjective installed = this.install(current);
                    if (installed != null) {
                        if (current.getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR) != installed) {
                            this.applying = true;

                            try {
                                current.setObjectiveSlot(ScoreboardDisplaySlot.SIDEBAR, installed);
                            } finally {
                                this.applying = false;
                            }
                        }
                    }
                }
            }
        }

        private ScoreboardObjective install(Scoreboard current) {
            ScoreboardObjective server = this.serverSidebar;
            if (server != null && server.getScoreboard() == current) {
                ScoreboardObjective objective = current.getNullableObjective("shama_fs");
                if (objective == null) {
                    objective = current.addObjective("shama_fs", ScoreboardCriterion.DUMMY, Text.empty(), RenderType.INTEGER, false, server.getNumberFormat());
                }

                this.fake = objective;
                this.board = current;
                objective.setNumberFormat(server.getNumberFormat());
                this.writeRows(current, objective, server);
                return objective;
            } else {
                return this.fake;
            }
        }

        private void writeRows(Scoreboard current, ScoreboardObjective objective, ScoreboardObjective server) {
            List<ScoreboardEntry> rows = new ArrayList<>();

            for (ScoreboardEntry entry : current.getScoreboardEntries(server)) {
                if (!entry.hidden()) {
                    rows.add(entry);
                }
            }

            rows.sort(ORDER);
            if (rows.size() > 15) {
                rows.subList(15, rows.size()).clear();
            }

            Text title = visible(server.getDisplayName());
            Text renamedTitle = this.renamed(title);
            objective.setDisplayName(renamedTitle != null ? renamedTitle : this.mask(title, 0));
            boolean nameShown = renamedTitle != null;
            NumberFormat format = server.getNumberFormatOr(StyledNumberFormat.RED);
            this.sidebarMoney = null;

            for (int i = 0; i < rows.size(); i++) {
                ScoreboardEntry row = rows.get(i);
                Text name = visible(Team.decorateName(current.getScoreHolderTeam(row.comp_2127()), row.name()));
                Text number = visible(row.formatted(format));
                Text renamed = this.renamed(name);
                FakeStatsEngine.Hit hit = renamed == null ? this.find(name.getString(), number.getString()) : null;
                String custom = hit != null ? hit.stat().value().get().strip() : "";
                String shown = null;
                if (renamed != null) {
                    name = renamed;
                    nameShown = true;
                } else if (custom.isEmpty()) {
                    name = this.mask(name, i + 1);
                    number = this.mask(number, i + 1);
                    if (hit != null) {
                        shown = (hit.inNumber() ? number : name).getString().substring(hit.start(), hit.end());
                    }
                } else {
                    Text target = hit.inNumber() ? number : name;
                    shown = fit(target.getString().substring(hit.start(), hit.end()), custom);
                    Text swapped = replace(target, List.of(new int[]{hit.start(), hit.end()}), shown);
                    name = hit.inNumber() ? this.mask(name, i + 1) : swapped;
                    number = hit.inNumber() ? swapped : this.mask(number, i + 1);
                }

                if (hit != null && hit.stat() == this.money) {
                    this.sidebarMoney = shown;
                }

                ScoreHolder holder = ScoreHolder.fromName(holderName(i));
                current.clearTeam(holder.getNameForScoreboard());
                ScoreAccess access = current.getOrCreateScore(holder, objective);
                access.setScore(row.comp_2128());
                access.setDisplayText(name);
                access.setNumberFormat(new FixedNumberFormat(number));
            }

            for (int i = rows.size(); i < 15; i++) {
                ScoreHolder holder = ScoreHolder.fromName(holderName(i));
                if (current.getScore(holder, objective) != null) {
                    current.removeScore(holder, objective);
                }
            }

            if (!nameShown && !this.playerName.get().isBlank() && !this.nameReported) {
                this.nameReported = true;
                this.reportMissingName(current, rows, format, title);
            }
        }

        private void reportMissingName(Scoreboard current, List<ScoreboardEntry> rows, NumberFormat format, Text title) {
            StringBuilder lines = new StringBuilder("title: ").append(escaped(title.getString()));

            for (ScoreboardEntry row : rows) {
                Text name = visible(Team.decorateName(current.getScoreHolderTeam(row.comp_2127()), row.name()));
                lines.append("\n  ").append(escaped(name.getString())).append(" | ").append(escaped(visible(row.formatted(format)).getString()));
            }

            LOGGER.info("Fake Stats: no sidebar line shows the name {}\n{}", selfName(), lines);
        }

        private static String escaped(String text) {
            StringBuilder out = new StringBuilder(text.length());

            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c >= ' ' && c < 127) {
                    out.append(c);
                } else {
                    out.append(String.format("\\u%04X", Integer.valueOf(c)));
                }
            }

            return out.toString();
        }

        private void restore() {
            Scoreboard current = this.board;
            ScoreboardObjective server = this.serverSidebar;
            ScoreboardObjective shown = this.fake;
            this.board = null;
            this.fake = null;
            this.serverSidebar = null;
            this.sidebarMoney = null;
            if (current != null) {
                if (current.getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR) == shown) {
                    ScoreboardObjective back = server != null && server.getScoreboard() == current ? server : null;
                    current.setObjectiveSlot(ScoreboardDisplaySlot.SIDEBAR, back);
                }

                ScoreboardObjective leftover = current.getNullableObjective("shama_fs");
                if (leftover != null) {
                    current.removeObjective(leftover);
                }
            }
        }

        private FakeStatsEngine.Hit find(String name, String number) {
            for (FakeStatsEngine.Stat stat : this.stats) {
                int[] value = valueAfter(name, stat);
                if (value != null && value[0] < value[1]) {
                    return new FakeStatsEngine.Hit(stat, false, value[0], value[1]);
                }

                if (value != null) {
                    return new FakeStatsEngine.Hit(stat, true, 0, number.length());
                }

                value = valueAfter(number, stat);
                if (value != null) {
                    return new FakeStatsEngine.Hit(stat, true, value[0], value[1]);
                }
            }

            return null;
        }

        private static int[] valueAfter(String line, FakeStatsEngine.Stat stat) {
            for (String marker : stat.markers()) {
                int at = markerAt(line, marker);
                if (at >= 0) {
                    int start = at + marker.length();
                    int end = line.length();

                    while (start < end && (Character.isWhitespace(line.charAt(start)) || line.charAt(start) == ':')) {
                        start++;
                    }

                    while (end > start && Character.isWhitespace(line.charAt(end - 1))) {
                        end--;
                    }

                    return new int[]{start, end};
                }
            }

            return null;
        }

        private static int markerAt(String line, String marker) {
            String text = folded(line);
            boolean wordStart = wordChar(marker.charAt(0));
            boolean wordEnd = wordChar(marker.charAt(marker.length() - 1));

            for (int at = 0; at + marker.length() <= text.length(); at++) {
                int end = at + marker.length();
                if (text.regionMatches(true, at, marker, 0, marker.length())
                    && (!wordStart || at <= 0 || !wordChar(text.charAt(at - 1)))
                    && (!wordEnd || end >= text.length() || !wordChar(text.charAt(end)))) {
                    return at;
                }
            }

            return -1;
        }

        private static String folded(String line) {
            char[] out = line.toCharArray();

            for (int i = 0; i < out.length; i++) {
                int letter = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ".indexOf(out[i]);
                if (letter >= 0) {
                    out[i] = (char)(97 + letter);
                }
            }

            return new String(out);
        }

        private static boolean wordChar(char c) {
            return Character.isLetterOrDigit(c) || c == '_';
        }

        private static String selfName() {
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            return player != null ? player.getGameProfile().name() : null;
        }

        private Text renamed(Text line) {
            String self = selfName();
            int at = self != null ? markerAt(line.getString(), self) : -1;
            if (at < 0) {
                return null;
            } else {
                String custom = this.playerName.get().strip();
                return (Text)(custom.isEmpty() ? line : replace(line, List.of(new int[]{at, at + self.length()}), custom));
            }
        }

        private static String fit(String real, String custom) {
            String bare = custom.startsWith("$") ? custom.substring(1).strip() : custom;
            return real.startsWith("$") ? "$" + bare : bare;
        }

        private String tabMoney() {
            String custom = this.money.value().get().strip();
            String shown = custom.isEmpty() ? this.sidebarMoney : custom;
            if (shown == null) {
                return null;
            } else {
                shown = shown.startsWith("$") ? shown.substring(1).strip() : shown.strip();
                return shown.isEmpty() ? null : shown;
            }
        }

        private Text fakeTabMoney(Text line) {
            String shown = this.tabMoney();
            if (shown != null && line.getString().indexOf(36) >= 0) {
                Text clean = visible(line);
                Matcher matcher = MONEY.matcher(clean.getString());
                List<int[]> ranges = new ArrayList<>();

                while (matcher.find()) {
                    ranges.add(new int[]{matcher.start(1), matcher.end(1)});
                }

                return (Text)(ranges.isEmpty() ? line : replace(clean, ranges, shown));
            } else {
                return line;
            }
        }

        private static boolean isSelf(UUID player) {
            ClientPlayerEntity self = MinecraftClient.getInstance().player;
            return self != null && self.getUuid().equals(player);
        }

        private static Text visible(Text line) {
            if (line.getString().indexOf(167) < 0) {
                return line;
            } else {
                MutableText out = Text.empty();
                StringBuilder run = new StringBuilder();
                Style[] runStyle = new Style[]{null};
                TextVisitFactory.visitFormatted(line, Style.EMPTY, (index, style, codePoint) -> {
                    if (runStyle[0] != null && !style.equals(runStyle[0])) {
                        out.append(Text.literal(run.toString()).setStyle(runStyle[0]));
                        run.setLength(0);
                    }

                    runStyle[0] = style;
                    run.appendCodePoint(codePoint);
                    return true;
                });
                if (!run.isEmpty()) {
                    out.append(Text.literal(run.toString()).setStyle(runStyle[0]));
                }

                return out;
            }
        }

        private static MutableText replace(Text line, List<int[]> ranges, String text) {
            if (line.getString().isEmpty()) {
                return Text.literal(text);
            } else {
                MutableText out = Text.empty();
                int[] pos = new int[]{0};
                int[] next = new int[]{0};
                line.visit((style, piece) -> {
                    int start = pos[0];
                    int end = start + piece.length();
                    int cursor = start;

                    while (cursor < end) {
                        int[] range = next[0] < ranges.size() ? ranges.get(next[0]) : null;
                        if (range == null || range[0] >= end) {
                            out.append(Text.literal(piece.substring(cursor - start)).setStyle(style));
                            cursor = end;
                        } else if (cursor < range[0]) {
                            out.append(Text.literal(piece.substring(cursor - start, range[0] - start)).setStyle(style));
                            cursor = range[0];
                        } else {
                            if (cursor == range[0]) {
                                out.append(Text.literal(text).setStyle(style));
                            }

                            cursor = Math.min(end, range[1]);
                            if (cursor == range[1]) {
                                next[0]++;
                            }
                        }
                    }

                    pos[0] = end;
                    return Optional.empty();
                }, Style.EMPTY);
                return out;
            }
        }

        private static String holderName(int row) {
            return new String(new char[]{'\ue000', (char)(57360 + row)});
        }

        private Text mask(Text line, int row) {
            if (line == null) {
                return Text.empty();
            } else {
                MutableText out = Text.empty();
                boolean[] changed = new boolean[]{false};
                int[] number = new int[]{0};
                line.visit((style, text) -> {
                    String shown = this.maskText(text, row, number);
                    if (!shown.equals(text)) {
                        changed[0] = true;
                    }

                    out.append(Text.literal(shown).setStyle(style));
                    return Optional.empty();
                }, Style.EMPTY);
                return (Text)(changed[0] ? out : line);
            }
        }

        private String maskText(String text, int row, int[] number) {
            StringBuilder out = null;
            int i = 0;

            while (i < text.length()) {
                int cp = text.codePointAt(i);
                if (!Character.isDigit(cp)) {
                    if (out != null) {
                        out.appendCodePoint(cp);
                    }

                    i += Character.charCount(cp);
                } else {
                    int end = i;

                    while (true) {
                        if (end < text.length()) {
                            int c = text.codePointAt(end);
                            int width = Character.charCount(c);
                            if (Character.isDigit(c)) {
                                end += width;
                                continue;
                            }

                            if ((c == 44 || c == 46) && end + width < text.length() && Character.isDigit(text.codePointAt(end + width))) {
                                end += width;
                                continue;
                            }
                        }

                        String raw = text.substring(i, end);
                        String fake = this.fakeNumber(row, (int)(number[0]++), raw);
                        if (out == null) {
                            if (!fake.equals(raw)) {
                                out = new StringBuilder(text.length()).append(text, 0, i).append(fake);
                            }
                        } else {
                            out.append(fake);
                        }

                        i = end;
                        break;
                    }
                }
            }

            return out == null ? text : out.toString();
        }

        private String fakeNumber(int row, int index, String raw) {
            int digits = 0;

            for (int i = 0; i < raw.length(); i++) {
                char c = raw.charAt(i);
                if (c >= '0' && c <= '9') {
                    digits++;
                }
            }

            if (digits == 0) {
                return raw;
            } else if (digits > 15) {
                return this.shiftWide(row, index, raw);
            } else {
                long value = 0L;

                for (int ix = 0; ix < raw.length(); ix++) {
                    char c = raw.charAt(ix);
                    if (c >= '0' && c <= '9') {
                        value = value * 10L + (c - '0');
                    }
                }

                long span = pow10(digits);
                long offset = Long.remainderUnsigned(mix(this.seed ^ row * 1315423911L ^ index * 2654435761L ^ digits), span);
                if (offset == 0L) {
                    offset = 1L;
                }

                boolean leadingZero = raw.charAt(0) == '0' && digits > 1;
                long fake = shifted(value, offset, span, digits, leadingZero);
                if (fake == value) {
                    fake = shifted(value, offset == span - 1L ? 1L : offset + 1L, span, digits, leadingZero);
                }

                String rendered = Long.toString(fake);
                if (rendered.length() < digits) {
                    rendered = "0".repeat(digits - rendered.length()) + rendered;
                }

                StringBuilder result = new StringBuilder(raw.length());
                int cursor = 0;

                for (int ixx = 0; ixx < raw.length(); ixx++) {
                    char c = raw.charAt(ixx);
                    if (c >= '0' && c <= '9') {
                        result.append(rendered.charAt(cursor++));
                    } else {
                        result.append(c);
                    }
                }

                return result.toString();
            }
        }

        private static long shifted(long value, long offset, long span, int digits, boolean leadingZero) {
            long fake = Math.floorMod(value + offset, span);
            if (!leadingZero && digits > 1 && fake < span / 10L) {
                fake += span / 10L;
            }

            return fake;
        }

        private String shiftWide(int row, int index, String raw) {
            long salt = mix(this.seed ^ row * 1315423911L ^ index);
            StringBuilder result = new StringBuilder(raw.length());
            int pos = 0;
            boolean first = true;

            for (int i = 0; i < raw.length(); i++) {
                char c = raw.charAt(i);
                if (c >= '0' && c <= '9') {
                    int shift = (int)Long.remainderUnsigned(mix(salt + pos), 9L) + 1;
                    int shown = (c - '0' + shift) % 10;
                    if (first && shown == 0) {
                        shown = shift;
                    }

                    first = false;
                    result.append((char)(48 + shown));
                    pos++;
                } else {
                    result.append(c);
                }
            }

            return result.toString();
        }

        private static long pow10(int digits) {
            long value = 1L;

            for (int i = 0; i < digits; i++) {
                value *= 10L;
            }

            return value;
        }

        private static long mix(long z) {
            z = (z ^ z >>> 30) * -4658895280553007687L;
            z = (z ^ z >>> 27) * -7723592293110705685L;
            return z ^ z >>> 31;
        }
        private record Hit(FakeStatsEngine.Stat stat, boolean inNumber, int start, int end) {
        }
        private record Stat(Setting<String> value, String... markers) {
        }
    }

    /** Skin change: the old client's skin change. Wear any player's skin on your own screen, on yourself, on everyone else, or both; your first-person arm uses it too. */
    private final class SkinChange {
        private volatile SkinChange.CustomSkin selfSkin;
        private volatile SkinChange.CustomSkin othersSkin;
        private String loadedSelfName = "";
        private String loadedOthersName = "";
        private boolean selfLoading;
        private boolean othersLoading;
        private final SkinChange.SwapCache selfSwaps = new SkinChange.SwapCache();
        private final SkinChange.SwapCache othersSwaps = new SkinChange.SwapCache();


            void onEnable() {
            this.reloadIfChanged();
        }

            void onDisable() {
            this.selfSkin = null;
            this.othersSkin = null;
            this.loadedSelfName = "";
            this.loadedOthersName = "";
            this.selfSwaps.clear();
            this.othersSwaps.clear();
        }

        private void reloadIfChanged() {
            String selfName = scSelfPlayerSetting.get().trim();
            String othersName = scOthersPlayerSetting.get().trim();
            if (!selfName.equals(this.loadedSelfName)) {
                this.selfSkin = null;
                if (selfName.isEmpty()) {
                    this.loadedSelfName = "";
                } else if (!this.selfLoading) {
                    this.loadedSelfName = selfName;
                    this.selfLoading = true;
                    this.loadFromUsername(selfName, true);
                }
            }

            if (!othersName.equals(this.loadedOthersName)) {
                this.othersSkin = null;
                if (othersName.isEmpty()) {
                    this.loadedOthersName = "";
                } else if (!this.othersLoading) {
                    this.loadedOthersName = othersName;
                    this.othersLoading = true;
                    this.loadFromUsername(othersName, false);
                }
            }
        }

        private void loadFromUsername(String username, boolean isSelf) {
            MinecraftClient mc = MinecraftClient.getInstance();
            CompletableFuture.runAsync(
                () -> {
                    try {
                        String uuid = fetchUUID(username);
                        if (uuid == null) {
                            mc.execute(() -> this.finishLoad(username, isSelf, null));
                            return;
                        }

                        SkinChange.SkinSource skin = fetchSkin(uuid);
                        if (skin == null) {
                            mc.execute(() -> this.finishLoad(username, isSelf, null));
                            return;
                        }

                        Identifier id = isSelf ? Identifier.of("shama-addon", "skin/self") : Identifier.of("shama-addon", "skin/others");
                        Path cacheDir = mc.runDirectory.toPath().resolve("cache/shama_skins");

                        try {
                            Files.createDirectories(cacheDir);
                        } catch (IOException var9) {
                        }

                        Path cachePath = cacheDir.resolve((isSelf ? "self_" : "others_") + uuid + ".png");
                        registerSkin(id, cachePath, skin.url())
                            .whenCompleteAsync(
                                (texture, error) -> this.finishLoad(
                                    username, isSelf, texture == null ? null : new SkinChange.CustomSkin(texture, skin.model())
                                ),
                                mc
                            );
                    } catch (Exception var10) {
                        mc.execute(() -> this.finishLoad(username, isSelf, null));
                    }
                }
            );
        }

        private void finishLoad(String username, boolean isSelf, SkinChange.CustomSkin loaded) {
            if (isSelf) {
                this.selfLoading = false;
            } else {
                this.othersLoading = false;
            }

            if ((isActive() && skinChange.get())) {
                String current = (isSelf ? scSelfPlayerSetting : scOthersPlayerSetting).get().trim();
                if (loaded != null && username.equals(current) && username.equals(isSelf ? this.loadedSelfName : this.loadedOthersName)) {
                    if (isSelf) {
                        this.selfSkin = loaded;
                    } else {
                        this.othersSkin = loaded;
                    }
                }

                this.reloadIfChanged();
            }
        }

        private static CompletableFuture<TextureAsset> registerSkin(Identifier id, Path cachePath, String url) {
            MinecraftClient mc = MinecraftClient.getInstance();
            PlayerSkinTextureDownloader downloader = new PlayerSkinTextureDownloader(mc.getNetworkProxy(), mc.getTextureManager(), mc);
            return downloader.downloadAndRegisterTexture(id, cachePath, url, true);
        }

        private static String fetchUUID(String username) throws Exception {
            HttpURLConnection conn = openGet("https://api.mojang.com/users/profiles/minecraft/" + username);
            int status = conn.getResponseCode();
            if (status != 204 && status != 404) {
                String var7;
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                    StringBuilder sb = new StringBuilder();

                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }

                    JsonObject obj = JsonParser.parseString(sb.toString()).getAsJsonObject();
                    var7 = obj.get("id").getAsString();
                }

                return var7;
            } else {
                return null;
            }
        }

        private static SkinChange.SkinSource fetchSkin(String uuid) throws Exception {
            HttpURLConnection conn = openGet("https://sessionserver.mojang.com/session/minecraft/profile/" + uuid + "?unsigned=false");
            if (conn.getResponseCode() != 200) {
                return null;
            } else {
                String json;
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                    StringBuilder sb = new StringBuilder();

                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }

                    json = sb.toString();
                }

                JsonObject profile = JsonParser.parseString(json).getAsJsonObject();

                for (JsonElement elem : profile.getAsJsonArray("properties")) {
                    JsonObject prop = elem.getAsJsonObject();
                    if ("textures".equals(prop.get("name").getAsString())) {
                        String decoded = new String(Base64.getDecoder().decode(prop.get("value").getAsString()));
                        JsonObject textures = JsonParser.parseString(decoded).getAsJsonObject().getAsJsonObject("textures");
                        if (!textures.has("SKIN")) {
                            return null;
                        }

                        JsonObject skin = textures.getAsJsonObject("SKIN");
                        JsonObject metadata = skin.has("metadata") ? skin.getAsJsonObject("metadata") : null;
                        String model = metadata != null && metadata.has("model") ? metadata.get("model").getAsString() : null;
                        return new SkinChange.SkinSource(skin.get("url").getAsString(), PlayerSkinType.byModelMetadata(model));
                    }
                }

                return null;
            }
        }

        private static HttpURLConnection openGet(String url) throws Exception {
            HttpURLConnection conn = (HttpURLConnection)URI.create(url).toURL().openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setRequestProperty("User-Agent", "Shama/1.0");
            return conn;
        }

        public SkinTextures skinFor(int entityId, SkinTextures original) {
            MinecraftClient mc = MinecraftClient.getInstance();
            return this.skinFor(mc.player != null && entityId == mc.player.getId(), original);
        }

        public SkinTextures skinFor(UUID profileId, SkinTextures original) {
            MinecraftClient mc = MinecraftClient.getInstance();
            return this.skinFor(mc.player != null && mc.player.getUuid().equals(profileId), original);
        }

        private SkinTextures skinFor(boolean isSelf, SkinTextures original) {
            SkinChange.CustomSkin custom = isSelf ? this.selfSkin : this.othersSkin;
            return custom == null ? original : (isSelf ? this.selfSwaps : this.othersSwaps).swap(original, custom);
        }
        private record CustomSkin(TextureAsset body, PlayerSkinType model) {
        }
        private record SkinSource(String url, PlayerSkinType model) {
        }
        private static final class SwapCache {
            private static final int MAX = 256;
            private final Map<SkinTextures, SkinTextures> swapped = new IdentityHashMap<>();
            private SkinChange.CustomSkin wearing;

            SkinTextures swap(SkinTextures original, SkinChange.CustomSkin custom) {
                if (custom != this.wearing || this.swapped.size() >= 256) {
                    this.swapped.clear();
                    this.wearing = custom;
                }

                SkinTextures skin = this.swapped.get(original);
                if (skin == null) {
                    skin = new SkinTextures(custom.body(), original.comp_1627(), original.comp_1628(), custom.model(), original.comp_1630());
                    this.swapped.put(original, skin);
                }

                return skin;
            }

            void clear() {
                this.swapped.clear();
                this.wearing = null;
            }
        }
    }
}
