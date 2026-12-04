package shama.addon.detect;

import java.text.Normalizer.Form;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.sound.SoundManager;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.ColorHelper;
import net.minecraft.world.World;
import meteordevelopment.meteorclient.events.render.Render2DEvent;

/** DonutSMP staff helpers: the known staff and how to recognise them, the alarm, which shard (region) they are on, and the ghost head that shows when one is watching you. */
public final class Staff {
    private Staff() {
    }

    public static final class NameFilter {
        private static volatile UnaryOperator<String> filter = UnaryOperator.identity();

        private NameFilter() {
        }

        public static String apply(String name) {
            if (name == null) {
                return null;
            } else {
                String shown = filter.apply(name);
                return shown != null ? shown : name;
            }
        }

        public static void set(UnaryOperator<String> newFilter) {
            filter = newFilter != null ? newFilter : UnaryOperator.identity();
        }
    }

    public static final class DonutGoliathMapData {
        public static final int GRID = 36;
        private static final double CELL_SIZE = 12500.0;
        private static final double MAP_OFFSET = 225000.0;
        private static final String[] REGIONS = new String[]{"NA West", "NA East", "Oceania", "Asia", "EU West", "EU Central", "Europe"};
        private static final int[][][] GOLIATHS = new int[][][]{
            {
                    {4, 0, 2, 4},
                    {6, 0, 2, 4},
                    {8, 0, 2, 4},
                    {10, 0, 2, 4},
                    {12, 0, 2, 4},
                    {14, 0, 2, 4},
                    {4, 4, 2, 4},
                    {6, 4, 2, 4},
                    {8, 4, 2, 4},
                    {10, 4, 2, 4},
                    {12, 4, 2, 4},
                    {14, 4, 2, 4},
                    {4, 8, 2, 4},
                    {6, 8, 2, 4},
                    {8, 8, 2, 4},
                    {10, 8, 2, 4},
                    {12, 8, 2, 4},
                    {14, 8, 2, 4},
                    {12, 12, 2, 4},
                    {14, 12, 2, 4}
            },
            {
                    {16, 0, 2, 4},
                    {18, 0, 2, 4},
                    {20, 0, 2, 4},
                    {22, 0, 2, 4},
                    {24, 0, 4, 4},
                    {28, 0, 2, 4},
                    {30, 0, 2, 4},
                    {32, 0, 2, 4},
                    {34, 0, 2, 4},
                    {16, 4, 2, 2},
                    {18, 4, 2, 2},
                    {20, 4, 2, 2},
                    {22, 4, 2, 2},
                    {24, 4, 2, 2},
                    {26, 4, 2, 4},
                    {28, 4, 2, 2},
                    {30, 4, 2, 2},
                    {32, 4, 2, 4},
                    {34, 4, 2, 4},
                    {16, 6, 2, 2},
                    {18, 6, 2, 2},
                    {20, 6, 2, 2},
                    {22, 6, 2, 2},
                    {24, 6, 2, 2},
                    {28, 6, 2, 2},
                    {30, 6, 2, 2},
                    {16, 8, 2, 4},
                    {18, 8, 2, 4},
                    {20, 8, 4, 4},
                    {24, 8, 2, 4},
                    {26, 8, 2, 4},
                    {28, 8, 2, 4},
                    {30, 8, 2, 4},
                    {32, 8, 2, 4},
                    {34, 8, 2, 4},
                    {16, 12, 2, 4},
                    {18, 12, 2, 4},
                    {20, 12, 4, 4},
                    {24, 12, 2, 4},
                    {26, 12, 2, 4},
                    {28, 12, 2, 4},
                    {30, 12, 2, 4},
                    {32, 12, 2, 4},
                    {34, 12, 2, 4},
                    {16, 16, 4, 4},
                    {20, 16, 2, 4},
                    {22, 16, 2, 2},
                    {24, 16, 4, 4},
                    {28, 16, 2, 4},
                    {30, 16, 2, 4},
                    {32, 16, 2, 4},
                    {34, 16, 2, 4},
                    {22, 18, 2, 2},
                    {32, 20, 2, 4},
                    {34, 20, 2, 4},
                    {32, 24, 2, 4},
                    {34, 24, 2, 4}
            },
            {
                    {0, 0, 2, 2},
                    {2, 0, 2, 4},
                    {0, 2, 2, 2},
                    {0, 4, 2, 2},
                    {2, 4, 2, 4},
                    {0, 6, 2, 2},
                    {0, 8, 2, 2},
                    {2, 8, 2, 4},
                    {0, 10, 2, 2},
                    {0, 12, 2, 2},
                    {2, 12, 2, 4},
                    {4, 12, 2, 4},
                    {6, 12, 2, 4},
                    {8, 12, 2, 4},
                    {10, 12, 2, 4},
                    {0, 14, 2, 2}
            },
            {
                    {0, 16, 2, 4},
                    {2, 16, 2, 4},
                    {4, 16, 2, 4},
                    {6, 16, 2, 4},
                    {8, 16, 2, 2},
                    {10, 16, 2, 2},
                    {12, 16, 2, 2},
                    {14, 16, 2, 2},
                    {8, 18, 2, 2},
                    {10, 18, 2, 2},
                    {12, 18, 2, 2},
                    {14, 18, 2, 2},
                    {0, 20, 2, 4},
                    {2, 20, 2, 4},
                    {0, 24, 2, 4},
                    {2, 24, 2, 4}
            },
            {
                    {4, 20, 2, 4},
                    {6, 20, 2, 4},
                    {8, 20, 2, 4},
                    {10, 20, 2, 4},
                    {4, 24, 2, 4},
                    {6, 24, 2, 4},
                    {8, 24, 2, 4},
                    {10, 24, 2, 4},
                    {4, 28, 2, 4},
                    {6, 28, 2, 4},
                    {4, 32, 2, 4},
                    {6, 32, 2, 2},
                    {8, 32, 2, 2},
                    {10, 32, 2, 2},
                    {12, 32, 2, 2},
                    {14, 32, 2, 4},
                    {16, 32, 2, 4},
                    {18, 32, 2, 2},
                    {20, 32, 2, 4},
                    {22, 32, 2, 4},
                    {24, 32, 2, 4},
                    {26, 32, 2, 4},
                    {6, 34, 2, 2},
                    {8, 34, 2, 2},
                    {10, 34, 2, 2},
                    {12, 34, 2, 2},
                    {18, 34, 2, 2}
            },
            {
                    {12, 20, 2, 4},
                    {14, 20, 2, 4},
                    {16, 20, 2, 4},
                    {18, 20, 2, 4},
                    {20, 20, 2, 4},
                    {22, 20, 2, 2},
                    {26, 20, 2, 4},
                    {28, 20, 2, 4},
                    {30, 20, 2, 2},
                    {22, 22, 2, 2},
                    {24, 22, 1, 2},
                    {25, 22, 1, 2},
                    {12, 24, 2, 4},
                    {14, 24, 2, 4},
                    {16, 24, 2, 4},
                    {18, 24, 2, 4},
                    {20, 24, 2, 4},
                    {22, 24, 2, 4},
                    {24, 24, 2, 4},
                    {26, 24, 2, 2},
                    {28, 24, 2, 2},
                    {30, 24, 2, 4},
                    {26, 26, 2, 2},
                    {0, 28, 4, 1},
                    {8, 28, 2, 2},
                    {10, 28, 2, 4},
                    {12, 28, 2, 2},
                    {14, 28, 2, 2},
                    {16, 28, 2, 2},
                    {18, 28, 2, 2},
                    {20, 28, 2, 2},
                    {22, 28, 2, 2},
                    {24, 28, 2, 2},
                    {26, 28, 2, 4},
                    {28, 28, 2, 2},
                    {30, 28, 2, 2},
                    {32, 28, 2, 2},
                    {0, 29, 4, 1},
                    {0, 30, 2, 2},
                    {2, 30, 2, 2},
                    {16, 30, 2, 2},
                    {18, 30, 2, 2},
                    {22, 30, 2, 2},
                    {24, 30, 2, 2},
                    {32, 30, 2, 2},
                    {34, 30, 2, 2},
                    {0, 32, 2, 2},
                    {28, 32, 2, 4},
                    {32, 32, 2, 4},
                    {0, 34, 4, 2},
                    {30, 34, 2, 2},
                    {34, 34, 2, 2}
            },
            {
                    {24, 20, 2, 2},
                    {30, 22, 2, 2},
                    {28, 26, 2, 2},
                    {34, 28, 2, 2},
                    {8, 30, 2, 2},
                    {12, 30, 2, 2},
                    {14, 30, 2, 2},
                    {20, 30, 2, 2},
                    {28, 30, 2, 2},
                    {30, 30, 2, 2},
                    {2, 32, 2, 2},
                    {30, 32, 2, 2},
                    {34, 32, 2, 2}
            }
        };
        private static final short[] CELLS = new short[1296];
        private static final String[] NAMES;

        private DonutGoliathMapData() {
        }

        public static int goliathAt(double x, double z) {
            int col = (int)Math.floor((x + 225000.0) / 12500.0);
            int row = (int)Math.floor((z + 225000.0) / 12500.0);
            return col >= 0 && row >= 0 && col < 36 && row < 36 ? CELLS[row * 36 + col] : -1;
        }

        public static String name(int goliath) {
            return goliath >= 0 && goliath < NAMES.length ? NAMES[goliath] : "Unknown";
        }

        static {
            Arrays.fill(CELLS, (short)-1);
            List<String> names = new ArrayList<>();

            for (int region = 0; region < GOLIATHS.length; region++) {
                int number = 1;

                for (int[] rect : GOLIATHS[region]) {
                    short id = (short)names.size();
                    names.add(REGIONS[region] + " " + number++);

                    for (int row = rect[1]; row < rect[1] + rect[3]; row++) {
                        for (int col = rect[0]; col < rect[0] + rect[2]; col++) {
                            CELLS[row * 36 + col] = id;
                        }
                    }
                }
            }

            NAMES = names.toArray(String[]::new);
        }
    }

    public static final class ShardTracker {
        private static final int OFF_MAP = Integer.MIN_VALUE;
        private ClientWorld level;
        private ClientPlayerEntity self;
        private String brand;
        private int goliath = Integer.MIN_VALUE;

        public boolean moved(MinecraftClient mc) {
            ClientWorld nowLevel = mc.world;
            ClientPlayerEntity nowSelf = mc.player;
            if (nowLevel != null && nowSelf != null) {
                ClientPlayNetworkHandler connection = mc.getNetworkHandler();
                String nowBrand = connection == null ? null : connection.getBrand();
                int nowGoliath = goliath(nowLevel, nowSelf);
                boolean moved = this.level != null
                    && (
                        nowLevel != this.level
                            || nowSelf != this.self && !this.self.isDead()
                            || nowGoliath != this.goliath
                            || nowBrand != null && this.brand != null && !nowBrand.equals(this.brand)
                    );
                this.level = nowLevel;
                this.self = nowSelf;
                this.brand = nowBrand;
                this.goliath = nowGoliath;
                return moved;
            } else {
                this.clear();
                return false;
            }
        }

        public void clear() {
            this.level = null;
            this.self = null;
            this.brand = null;
            this.goliath = Integer.MIN_VALUE;
        }

        private static int goliath(ClientWorld level, ClientPlayerEntity self) {
            return level.getRegistryKey() != World.OVERWORLD ? Integer.MIN_VALUE : DonutGoliathMapData.goliathAt(self.getX(), self.getZ());
        }
    }

    public static final class StaffMatcher {
        public static final String DEFAULT_RANK_WORDS = "owner, co-owner, manager, admin, administrator, developer, dev, sr-admin, sr-mod, senior-mod, moderator, mod, trial-mod, sr-helper, senior-helper, helper, trial-helper, support, staff";
        public static final String DEFAULT_MARKERS = "U+2605 U+2606 U+2726 U+2727 U+272A U+272F U+2730 U+2B50";
        public static final String MODE_ALL = "Ranks + Markers + Team";
        public static final String MODE_RANKS = "Ranks";
        public static final String MODE_MARKERS = "Markers";
        public static final String MODE_TEAM = "Team Rank";
        public static final int DEFAULT_TEAM_RANK_MAX = 5;
        private static final String GENERIC_RANK = "Staff";
        private static final Pattern CODEPOINT = Pattern.compile("(?i)(?:u\\+|\\\\u)([0-9a-f]{4,6})");
        private static final Pattern TEAM_RANK = Pattern.compile("^(\\d{2})-");
        private static final int MAX_SPAN = 3;
        private static final int TEAM_RANK_SLOTS = 100;
        private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("owner", "Owner"),
            Map.entry("coowner", "Co-Owner"),
            Map.entry("manager", "Manager"),
            Map.entry("admin", "Admin"),
            Map.entry("administrator", "Admin"),
            Map.entry("sradmin", "Sr. Admin"),
            Map.entry("developer", "Dev"),
            Map.entry("dev", "Dev"),
            Map.entry("srmod", "Sr. Mod"),
            Map.entry("seniormod", "Sr. Mod"),
            Map.entry("moderator", "Mod"),
            Map.entry("mod", "Mod"),
            Map.entry("trialmod", "Trial Mod"),
            Map.entry("srhelper", "Sr. Helper"),
            Map.entry("seniorhelper", "Sr. Helper"),
            Map.entry("helper", "Helper"),
            Map.entry("trialhelper", "Trial Helper"),
            Map.entry("support", "Support"),
            Map.entry("staff", "Staff"),
            Map.entry("builder", "Builder")
        );
        private static final Map<Integer, Character> SMALL_CAPS = smallCaps();
        private static final char SMALL_CAPS_Q = 'ǫ';
        private final boolean useRanks;
        private final boolean useMarkers;
        private final boolean useTeamRank;
        private final int teamRankMax;
        private final Map<String, Integer> wordIndex = new HashMap<>();
        private final List<StaffMatcher.Word> words = new ArrayList<>();
        private final Set<Integer> markers;
        private final boolean iconGlyphs;
        private final Set<String> knownNames;
        private final Set<String> ignoredNames;

        public StaffMatcher(String mode, String rankWords, String markerGlyphs, boolean iconGlyphs, int teamRankMax, String knownNames, String ignoredNames) {
            this.useRanks = "Ranks + Markers + Team".equals(mode) || "Ranks".equals(mode);
            this.useMarkers = "Ranks + Markers + Team".equals(mode) || "Markers".equals(mode);
            this.useTeamRank = "Ranks + Markers + Team".equals(mode) || "Team Rank".equals(mode);
            this.teamRankMax = teamRankMax;
            this.iconGlyphs = iconGlyphs;

            for (String raw : rankWords.split(",")) {
                String typed = raw.trim();
                String folded = fold(typed).replace(" ", "");
                if (!folded.isEmpty() && !this.wordIndex.containsKey(folded)) {
                    this.wordIndex.put(folded, this.words.size());
                    this.words.add(new StaffMatcher.Word(folded, LABELS.getOrDefault(folded, capitalize(typed))));
                }
            }

            this.markers = parseMarkers(markerGlyphs);
            this.knownNames = parseNames(knownNames);
            this.ignoredNames = parseNames(ignoredNames);
        }

        public StaffMatcher.Match match(String name, String teamName, String... tabTexts) {
            if (name != null && !name.isEmpty()) {
                String key = name.toLowerCase(Locale.ROOT);
                if (this.ignoredNames.contains(key)) {
                    return null;
                } else {
                    StringBuilder combined = new StringBuilder();

                    for (String text : tabTexts) {
                        if (text != null && !text.isEmpty()) {
                            combined.append(text).append(' ');
                        }
                    }

                    if (teamName != null && !teamName.isEmpty()) {
                        combined.append(teamName).append(' ');
                    }

                    String around = withoutName(stripLegacyCodes(combined.toString()), name);
                    StaffMatcher.Word rank = this.useRanks ? this.bestRank(around) : null;
                    if (rank != null) {
                        return new StaffMatcher.Match(rank.label(), this.wordIndex.get(rank.folded()));
                    } else {
                        int teamRank = this.useTeamRank ? teamRank(teamName) : -1;
                        if (teamRank >= 0 && teamRank <= this.teamRankMax) {
                            return new StaffMatcher.Match(teamRankLabel(teamRank), this.words.size() + teamRank);
                        } else {
                            return (!this.useMarkers || !this.hasMarker(around)) && !this.knownNames.contains(key)
                                ? null
                                : new StaffMatcher.Match("Staff", this.words.size() + 100);
                        }
                    }
                }
            } else {
                return null;
            }
        }

        public static int teamRank(String teamName) {
            if (teamName != null && teamName.length() >= 3) {
                Matcher m = TEAM_RANK.matcher(teamName);
                return m.lookingAt() ? Integer.parseInt(m.group(1)) : -1;
            } else {
                return -1;
            }
        }

        public static String teamRankLabel(int teamRank) {
            return teamRank < 10 ? "0" + teamRank : Integer.toString(teamRank);
        }

        private StaffMatcher.Word bestRank(String text) {
            if (this.words.isEmpty()) {
                return null;
            } else {
                List<String> tokens = tokens(text);
                int best = Integer.MAX_VALUE;
                int i = 0;

                while (i < tokens.size()) {
                    int matchedSpan = 0;

                    for (int span = Math.min(3, tokens.size() - i); span >= 1; span--) {
                        Integer index = this.wordIndex.get(String.join("", tokens.subList(i, i + span)));
                        if (index != null) {
                            best = Math.min(best, index);
                            matchedSpan = span;
                            break;
                        }
                    }

                    i += Math.max(1, matchedSpan);
                }

                return best == Integer.MAX_VALUE ? null : this.words.get(best);
            }
        }

        public static List<String> tokens(String text) {
            String folded = fold(text);
            List<String> out = new ArrayList<>();
            StringBuilder current = new StringBuilder();

            for (int i = 0; i < folded.length(); i++) {
                char c = folded.charAt(i);
                if (c >= 'a' && c <= 'z') {
                    current.append(c);
                } else if (!current.isEmpty()) {
                    out.add(current.toString());
                    current.setLength(0);
                }
            }

            if (!current.isEmpty()) {
                out.add(current.toString());
            }

            return out;
        }

        public static String stripLegacyCodes(String text) {
            if (text.indexOf(167) < 0) {
                return text;
            } else {
                StringBuilder out = new StringBuilder(text.length());

                for (int i = 0; i < text.length(); i++) {
                    char c = text.charAt(i);
                    if (c == 167) {
                        i++;
                    } else {
                        out.append(c);
                    }
                }

                return out.toString();
            }
        }

        public static String fold(String text) {
            String decomposed = Normalizer.normalize(text.replace('ǫ', 'q'), Form.NFKD);
            StringBuilder out = new StringBuilder(decomposed.length());
            int i = 0;

            while (i < decomposed.length()) {
                int cp = decomposed.codePointAt(i);
                i += Character.charCount(cp);
                if (Character.getType(cp) != 6) {
                    Character small = SMALL_CAPS.get(cp);
                    if (small != null) {
                        out.append(small.charValue());
                    } else {
                        int lower = Character.toLowerCase(cp);
                        out.append(lower >= 97 && lower <= 122 ? (char)lower : ' ');
                    }
                }
            }

            return out.toString();
        }

        private boolean hasMarker(String text) {
            int i = 0;

            while (i < text.length()) {
                int cp = text.codePointAt(i);
                i += Character.charCount(cp);
                if (this.markers.contains(cp) || this.iconGlyphs && isPrivateUse(cp)) {
                    return true;
                }
            }

            return false;
        }

        public static boolean isPrivateUse(int cp) {
            return cp >= 57344 && cp <= 63743 || cp >= 983040 && cp <= 1048573 || cp >= 1048576 && cp <= 1114109;
        }

        public static Set<Integer> parseMarkers(String raw) {
            Set<Integer> out = new HashSet<>();

            for (String token : raw.split("[,\\s]+")) {
                if (!token.isEmpty()) {
                    Matcher m = CODEPOINT.matcher(token);
                    if (m.matches()) {
                        int cp = Integer.parseInt(m.group(1), 16);
                        if (Character.isValidCodePoint(cp)) {
                            out.add(cp);
                        }
                    } else {
                        token.codePoints().forEach(out::add);
                    }
                }
            }

            return out;
        }

        private static Set<String> parseNames(String raw) {
            Set<String> out = new HashSet<>();

            for (String part : raw.split("[,\\s]+")) {
                if (!part.isEmpty()) {
                    out.add(part.toLowerCase(Locale.ROOT));
                }
            }

            return out;
        }

        private static String withoutName(String text, String name) {
            String lowerText = text.toLowerCase(Locale.ROOT);
            String lowerName = name.toLowerCase(Locale.ROOT);
            if (!lowerText.contains(lowerName)) {
                return text;
            } else {
                StringBuilder out = new StringBuilder(text.length());
                int from = 0;

                for (int at = lowerText.indexOf(lowerName); at >= 0; at = lowerText.indexOf(lowerName, from)) {
                    out.append(text, from, at).append(' ');
                    from = at + lowerName.length();
                }

                return out.append(text, from, text.length()).toString();
            }
        }

        private static String capitalize(String word) {
            String trimmed = word.trim();
            return trimmed.isEmpty() ? "Staff" : trimmed.substring(0, 1).toUpperCase(Locale.ROOT) + trimmed.substring(1);
        }

        private static Map<Integer, Character> smallCaps() {
            int[] codepoints = new int[]{
                7424, 665, 7428, 7429, 7431, 42800, 610, 668, 618, 7434, 7435, 671, 7437, 628, 7439, 7448, 42927, 640, 42801, 7451, 7452, 7456, 7457, 655, 7458
            };
            String letters = "abcdefghijklmnopqrstuvwyz";
            Map<Integer, Character> map = new HashMap<>();

            for (int i = 0; i < codepoints.length; i++) {
                map.put(codepoints[i], letters.charAt(i));
            }

            return Map.copyOf(map);
        }
        public record Match(String rank, int seniority) {
        }
        private record Word(String folded, String label) {
        }
    }

    public static final class StaffAlarm {
        public static final String BEEP = "Beep";
        public static final String BELL = "Bell";
        public static final String GUARDIAN = "Guardian";
        public static final String OFF = "Off";
        private static final int SIREN_INTERVAL = 4;
        private static final float SIREN_HIGH = 1.5F;
        private static final float SIREN_LOW = 1.0F;
        private static final int BEEP_INTERVAL = 3;
        private static final float BEEP_PITCH = 1.6F;
        private static final int BELL_INTERVAL = 10;
        private static final int GUARDIAN_INTERVAL = 60;
        private static final int MAX_RINGING = 8;
        private String mode = "Off";
        private float volume;
        private int ticksLeft;
        private int step;
        private final ArrayDeque<SoundInstance> ringing = new ArrayDeque<>(8);

        public void start(String mode, float seconds, float volume) {
            if (mode != null && !"Off".equals(mode) && !(volume <= 0.0F) && !(seconds <= 0.0F)) {
                int ticks = Math.max(1, Math.round(seconds * 20.0F));
                this.volume = Math.min(1.0F, volume);
                if (this.isPlaying() && mode.equals(this.mode)) {
                    this.ticksLeft = Math.max(this.ticksLeft, ticks);
                } else {
                    this.stop();
                    this.mode = mode;
                    this.ticksLeft = ticks;
                    this.step = 0;
                }
            }
        }

        public void tick() {
            if (this.ticksLeft > 0) {
                int interval = interval(this.mode);
                if (this.step % interval == 0) {
                    this.play(this.step / interval);
                }

                this.step++;
                if (--this.ticksLeft == 0) {
                    this.step = 0;
                }
            }
        }

        public void stop() {
            this.ticksLeft = 0;
            this.step = 0;
            if (!this.ringing.isEmpty()) {
                SoundManager sounds = MinecraftClient.getInstance().getSoundManager();
                if (sounds != null) {
                    this.ringing.forEach(sounds::stop);
                }

                this.ringing.clear();
            }
        }

        public boolean isPlaying() {
            return this.ticksLeft > 0;
        }

        private void play(int note) {
            // $VF: Couldn't be decompiled
            // Please report this to the Vineflower issue tracker, at https://github.com/Vineflower/vineflower/issues with a copy of the class file (if you have the rights to distribute it!)
            // java.lang.RuntimeException: invalid constant type: Lnet/minecraft/client/sound/SoundInstance; with value Beep
            //   at org.jetbrains.java.decompiler.modules.decompiler.exps.ConstExprent.toJava(ConstExprent.java:356)
            //   at org.jetbrains.java.decompiler.modules.decompiler.stats.SwitchStatement.toJava(SwitchStatement.java:171)
            //   at org.jetbrains.java.decompiler.modules.decompiler.ExprProcessor.jmpWrapper(ExprProcessor.java:829)
            //   at org.jetbrains.java.decompiler.modules.decompiler.stats.SequenceStatement.toJava(SequenceStatement.java:107)
            //   at org.jetbrains.java.decompiler.modules.decompiler.ExprProcessor.jmpWrapper(ExprProcessor.java:829)
            //   at org.jetbrains.java.decompiler.modules.decompiler.stats.IfStatement.toJava(IfStatement.java:238)
            //   at org.jetbrains.java.decompiler.modules.decompiler.stats.RootStatement.toJava(RootStatement.java:36)
            //   at org.jetbrains.java.decompiler.main.ClassWriter.writeMethod(ClassWriter.java:1306)
            //
            // Bytecode:
            // 000: invokestatic net/minecraft/client/MinecraftClient.getInstance ()Lnet/minecraft/client/MinecraftClient;
            // 003: invokevirtual net/minecraft/client/MinecraftClient.getSoundManager ()Lnet/minecraft/client/sound/SoundManager;
            // 006: astore 2
            // 007: aload 2
            // 008: ifnonnull 00c
            // 00b: return
            // 00c: aload 0
            // 00d: getfield net/shama/client/util/staff/StaffAlarm.mode Ljava/lang/String;
            // 010: astore 5
            // 012: bipush -1
            // 013: istore 6
            // 015: aload 5
            // 017: invokevirtual java/lang/String.hashCode ()I
            // 01a: lookupswitch 79 3 -1465377359 66 2066510 34 2066723 50
            // 03c: aload 5
            // 03e: ldc "Beep"
            // 040: invokevirtual java/lang/String.equals (Ljava/lang/Object;)Z
            // 043: ifeq 069
            // 046: bipush 0
            // 047: istore 6
            // 049: goto 069
            // 04c: aload 5
            // 04e: ldc "Bell"
            // 050: invokevirtual java/lang/String.equals (Ljava/lang/Object;)Z
            // 053: ifeq 069
            // 056: bipush 1
            // 057: istore 6
            // 059: goto 069
            // 05c: aload 5
            // 05e: ldc "Guardian"
            // 060: invokevirtual java/lang/String.equals (Ljava/lang/Object;)Z
            // 063: ifeq 069
            // 066: bipush 2
            // 067: istore 6
            // 069: iload 6
            // 06b: tableswitch 62 0 2 25 42 52
            // 084: getstatic net/minecraft/sound/SoundEvents.BLOCK_NOTE_BLOCK_BIT Lnet/minecraft/registry/entry/RegistryEntry$Reference;
            // 087: invokevirtual net/minecraft/registry/entry/RegistryEntry$Reference.comp_349 ()Ljava/lang/Object;
            // 08a: checkcast net/minecraft/sound/SoundEvent
            // 08d: astore 3
            // 08e: ldc 1.6
            // 090: fstore 4
            // 092: goto 0c1
            // 095: getstatic net/minecraft/sound/SoundEvents.BLOCK_BELL_USE Lnet/minecraft/sound/SoundEvent;
            // 098: astore 3
            // 099: fconst_1
            // 09a: fstore 4
            // 09c: goto 0c1
            // 09f: getstatic net/minecraft/sound/SoundEvents.ENTITY_ELDER_GUARDIAN_CURSE Lnet/minecraft/sound/SoundEvent;
            // 0a2: astore 3
            // 0a3: fconst_1
            // 0a4: fstore 4
            // 0a6: goto 0c1
            // 0a9: getstatic net/minecraft/sound/SoundEvents.BLOCK_NOTE_BLOCK_PLING Lnet/minecraft/registry/entry/RegistryEntry$Reference;
            // 0ac: invokevirtual net/minecraft/registry/entry/RegistryEntry$Reference.comp_349 ()Ljava/lang/Object;
            // 0af: checkcast net/minecraft/sound/SoundEvent
            // 0b2: astore 3
            // 0b3: iload 1
            // 0b4: bipush 2
            // 0b5: irem
            // 0b6: ifne 0be
            // 0b9: ldc 1.5
            // 0bb: goto 0bf
            // 0be: fconst_1
            // 0bf: fstore 4
            // 0c1: new net/minecraft/client/sound/PositionedSoundInstance
            // 0c4: dup
            // 0c5: aload 3
            // 0c6: invokevirtual net/minecraft/sound/SoundEvent.id ()Lnet/minecraft/util/Identifier;
            // 0c9: getstatic net/minecraft/sound/SoundCategory.MASTER Lnet/minecraft/sound/SoundCategory;
            // 0cc: aload 0
            // 0cd: getfield net/shama/client/util/staff/StaffAlarm.volume F
            // 0d0: fload 4
            // 0d2: invokestatic net/minecraft/client/sound/SoundInstance.createRandom ()Lnet/minecraft/util/math/random/Random;
            // 0d5: bipush 0
            // 0d6: bipush 0
            // 0d7: getstatic net/minecraft/client/sound/SoundInstance$AttenuationType.NONE Lnet/minecraft/client/sound/SoundInstance$AttenuationType;
            // 0da: dconst_0
            // 0db: dconst_0
            // 0dc: dconst_0
            // 0dd: bipush 1
            // 0de: invokespecial net/minecraft/client/sound/PositionedSoundInstance.<init> (Lnet/minecraft/util/Identifier;Lnet/minecraft/sound/SoundCategory;FFLnet/minecraft/util/math/random/Random;ZILnet/minecraft/client/sound/SoundInstance$AttenuationType;DDDZ)V
            // 0e1: astore 5
            // 0e3: aload 0
            // 0e4: getfield net/shama/client/util/staff/StaffAlarm.ringing Ljava/util/ArrayDeque;
            // 0e7: invokevirtual java/util/ArrayDeque.size ()I
            // 0ea: bipush 8
            // 0ec: if_icmplt 0f7
            // 0ef: aload 0
            // 0f0: getfield net/shama/client/util/staff/StaffAlarm.ringing Ljava/util/ArrayDeque;
            // 0f3: invokevirtual java/util/ArrayDeque.removeFirst ()Ljava/lang/Object;
            // 0f6: pop
            // 0f7: aload 0
            // 0f8: getfield net/shama/client/util/staff/StaffAlarm.ringing Ljava/util/ArrayDeque;
            // 0fb: aload 5
            // 0fd: invokevirtual java/util/ArrayDeque.addLast (Ljava/lang/Object;)V
            // 100: aload 2
            // 101: aload 5
            // 103: invokevirtual net/minecraft/client/sound/SoundManager.play (Lnet/minecraft/client/sound/SoundInstance;)Lnet/minecraft/client/sound/SoundSystem$PlayResult;
            // 106: pop
            // 107: return
        }

        private static int interval(String mode) {
            return switch (mode) {
                case "Beep" -> 3;
                case "Bell" -> 10;
                case "Guardian" -> 60;
                default -> 4;
            };
        }
    }

    public static final class StaffGhost {
        private static final float LIFE_SECONDS = 1.5F;
        private static final float TITLE_SECONDS = 1.25F;
        private static final int TITLE_IN = 10;
        private static final int TITLE_STAY = 40;
        private static final int TITLE_OUT = 15;
        private static final float NOTE_SECONDS = 4.5F;
        private static final float NOTE_IN = 0.5F;
        private static final float NOTE_STAY = 2.5F;
        private static final float NOTE_OUT = 1.0F;
        private static final Text NOTE = Text.literal("Goodluck Shama User, Be Careful");
        private static final int NOTE_COLOR = 16777045;
        private static final float DISTANCE = 1.49F;
        private static final float LIFT = 0.24F;
        private static final float HALF = 0.45F;
        private static final float HAT = 1.125F;
        private static final float HALF_FOV_TAN = (float)Math.tan(Math.toRadians(35.0));
        private static final float NEAR = -0.08F;
        private static final int CELLS = 8;
        private static final float[][] FACES = new float[][]{
            {8.0F, 8.0F, -1.0F, 1.0F, 1.0F, 1.0F, 1.0F, 1.0F, -1.0F, -1.0F, 1.0F, 1.0F},
            {0.0F, 8.0F, -1.0F, 1.0F, -1.0F, -1.0F, 1.0F, 1.0F, -1.0F, -1.0F, -1.0F, 0.8F},
            {16.0F, 8.0F, 1.0F, 1.0F, 1.0F, 1.0F, 1.0F, -1.0F, 1.0F, -1.0F, 1.0F, 0.8F},
            {8.0F, 0.0F, -1.0F, 1.0F, -1.0F, 1.0F, 1.0F, -1.0F, -1.0F, 1.0F, 1.0F, 0.95F},
            {16.0F, 0.0F, -1.0F, -1.0F, 1.0F, 1.0F, -1.0F, 1.0F, -1.0F, -1.0F, -1.0F, 0.6F}
        };
        private static UUID watcher;
        private static boolean hidden;
        private static String title;
        private static int stage;
        private static long startNanos;
        private static long noteNanos;
        private static boolean active;

        private StaffGhost() {
        }

        public static void watching(UUID id, String name, int others) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.world != null && name != null) {
                String shown = NameFilter.apply(name);
                watcher = id;
                hidden = !shown.equals(name);
                title = others > 0 ? shown + " +" + others : shown;
                stage = 0;
                startNanos = System.nanoTime();
                noteNanos = 0L;
                active = true;
            }
        }

        public static boolean hasWork() {
            if (active && MinecraftClient.getInstance().world == null) {
                active = false;
            }

            return active;
        }

        public static void renderNote(Render2DEvent event) {
            if (noteNanos != 0L) {
                float t = (float)(System.nanoTime() - noteNanos) / 1.0E9F;
                if (t >= 4.0F) {
                    noteNanos = 0L;
                } else {
                    float fade = t < 0.5F ? t / 0.5F : Math.min(1.0F, (4.0F - t) / 1.0F);
                    int alpha = Math.round(fade * 255.0F);
                    if (alpha > 8) {
                        DrawContext g = event.drawContext;
                        TextRenderer font = MinecraftClient.getInstance().textRenderer;
                        g.getMatrices().pushMatrix();
                        g.getMatrices().translate(g.getScaledWindowWidth() / 2.0F, g.getScaledWindowHeight() / 2.0F);
                        g.getMatrices().scale(2.0F, 2.0F);
                        g.drawText(font, NOTE, -font.getWidth(NOTE) / 2, -9 / 2, ColorHelper.withAlpha(alpha, 16777045), true);
                        g.getMatrices().popMatrix();
                    }
                }
            }
        }

        public static void render() {
            if (hasWork()) {
                MinecraftClient mc = MinecraftClient.getInstance();
                float seconds = elapsed();
                if (stage == 0 && seconds >= 1.25F) {
                    stage = 1;
                    mc.inGameHud.setTitleTicks(10, 40, 15);
                    mc.inGameHud.setSubtitle(Text.literal("WATCHING YOU").formatted(Formatting.RED, Formatting.BOLD));
                    mc.inGameHud.setTitle(Text.literal(title).formatted(Formatting.RED, Formatting.BOLD));
                } else if (stage == 1 && seconds >= 4.5F) {
                    stage = 2;
                    mc.inGameHud.setDefaultTitleFade();
                    noteNanos = System.nanoTime();
                    active = false;
                    return;
                }

                // The spinning skin-head flash of the old HUD drew through ImGui and is not carried over;
                // the WATCHING YOU title above and the note after it are.
            }
        }

        private static void corner(float[] face, int at, float half, float cos, float sin, float[] out) {
            float x = face[at] * half;
            float y = face[at + 1] * half + 0.24F;
            float z = face[at + 2] * half - 1.49F;
            out[0] = x;
            out[1] = y * cos - z * sin;
            out[2] = y * sin + z * cos;
        }

        private static float elapsed() {
            return (float)(System.nanoTime() - startNanos) / 1.0E9F;
        }
    }
}
