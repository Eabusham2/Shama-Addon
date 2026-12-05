package shama.addon.donut;

import com.mojang.brigadier.suggestion.Suggestion;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.modules.Module;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.client.gui.screen.dialog.DialogScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.dialog.DialogActionButtonData;
import net.minecraft.dialog.action.DialogAction.ValueGetter;
import net.minecraft.dialog.body.DialogBody;
import net.minecraft.dialog.body.ItemDialogBody;
import net.minecraft.dialog.body.PlainMessageDialogBody;
import net.minecraft.dialog.input.BooleanInputControl;
import net.minecraft.dialog.input.TextInputControl;
import net.minecraft.dialog.type.ColumnsDialog;
import net.minecraft.dialog.type.Dialog;
import net.minecraft.dialog.type.DialogInput;
import net.minecraft.dialog.type.MultiActionDialog;
import net.minecraft.dialog.type.SimpleDialog;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtByte;
import net.minecraft.nbt.NbtElement;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.CloseHandledScreenC2SPacket;
import net.minecraft.network.packet.c2s.play.RequestCommandCompletionsC2SPacket;
import net.minecraft.network.packet.s2c.play.CommandSuggestionsS2CPacket;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.ObjectTextContent;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.text.TextColor;
import net.minecraft.util.Identifier;
import shama.addon.mixin.AccessorOrderDialogScreen;
import shama.addon.util.Bridge.ModuleChat;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.orbit.EventHandler;

/** DonutSMP macro helpers: selling, teleport confirmation, command completions, reading server text and dialogs, the auction house and orders, and a background worker for macros. */
public final class Donut {
    private Donut() {
    }

    public static final class ItemEnchants {
        private static final String[] ROMAN = new String[]{"i", "ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x"};
        private static DynamicRegistryManager cachedFor;
        private static List<RegistryEntry<Enchantment>> cached = List.of();

        private ItemEnchants() {
        }

        public static Item resolve(String raw) {
            String text = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
            if (text.isEmpty()) {
                return null;
            } else {
                if (text.indexOf(58) < 0) {
                    text = "minecraft:" + text;
                }

                Identifier id = Identifier.tryParse(text);
                if (id != null && Registries.ITEM.containsId(id)) {
                    Item item = Registries.ITEM.get(id);
                    return item == Items.AIR ? null : item;
                } else {
                    return null;
                }
            }
        }

        public static String stored(Item item) {
            Identifier key = Registries.ITEM.getId(item);
            return "minecraft".equals(key.getNamespace()) ? key.getPath() : key.toString();
        }

        public static boolean supports(Item item) {
            if (item == null) {
                return false;
            } else if (item == Items.ENCHANTED_BOOK) {
                return true;
            } else {
                List<RegistryEntry<Enchantment>> all = all();
                ItemStack stack = item.getDefaultStack();
                if (all.isEmpty()) {
                    return stack.contains(DataComponentTypes.ENCHANTABLE);
                } else {
                    for (RegistryEntry<Enchantment> holder : all) {
                        if (holder.comp_349().isSupportedItem(stack)) {
                            return true;
                        }
                    }

                    return false;
                }
            }
        }

        public static List<RegistryEntry<Enchantment>> applicable(Item item) {
            List<RegistryEntry<Enchantment>> out = new ArrayList<>();
            if (item == null) {
                return out;
            } else {
                ItemStack stack = item.getDefaultStack();
                boolean book = item == Items.ENCHANTED_BOOK;

                for (RegistryEntry<Enchantment> holder : all()) {
                    if (book || holder.comp_349().isSupportedItem(stack)) {
                        out.add(holder);
                    }
                }

                out.sort(Comparator.comparing(holderx -> ((Enchantment)holderx.comp_349()).comp_2686().getString(), String.CASE_INSENSITIVE_ORDER));
                return out;
            }
        }

        public static List<RegistryEntry<Enchantment>> all() {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.world == null) {
                return List.of();
            } else {
                DynamicRegistryManager access = mc.world.getRegistryManager();
                if (access != cachedFor) {
                    List<RegistryEntry<Enchantment>> found = new ArrayList<>();
                    access.getOrThrow(RegistryKeys.ENCHANTMENT).streamEntries().forEach(found::add);
                    cached = List.copyOf(found);
                    cachedFor = access;
                }

                return cached;
            }
        }

        public static String path(RegistryEntry<Enchantment> holder) {
            return holder.getKey().map(key -> key.getValue().getPath()).orElse("");
        }

        public static String key(String raw) {
            String text = raw == null ? "" : raw.toLowerCase(Locale.ROOT);
            StringBuilder out = new StringBuilder(text.length());

            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9') {
                    out.append(c);
                }
            }

            return out.toString();
        }

        public static Map<String, Integer> parse(String raw) {
            Map<String, Integer> out = new LinkedHashMap<>();
            if (raw == null) {
                return out;
            } else {
                for (String part : raw.split("[,;]")) {
                    String text = part.trim();
                    if (!text.isEmpty()) {
                        int level = 1;
                        int space = text.lastIndexOf(32);
                        if (space > 0) {
                            int parsed = level(text.substring(space + 1).trim());
                            if (parsed > 0) {
                                level = parsed;
                                text = text.substring(0, space).trim();
                            }
                        }

                        String key = key(text);
                        if (!key.isEmpty()) {
                            out.put(key, level);
                        }
                    }
                }

                return out;
            }
        }

        private static int level(String raw) {
            try {
                int value = Integer.parseInt(raw);
                return value >= 1 && value <= 10 ? value : 0;
            } catch (NumberFormatException var4) {
                String text = raw.toLowerCase(Locale.ROOT);

                for (int i = 0; i < ROMAN.length; i++) {
                    if (ROMAN[i].equals(text)) {
                        return i + 1;
                    }
                }

                return 0;
            }
        }

        public static String roman(int level) {
            return level >= 1 && level <= ROMAN.length ? ROMAN[level - 1].toUpperCase(Locale.ROOT) : Integer.toString(level);
        }
    }

    public static final class ServerText {
        private static final Pattern FORMATTING = Pattern.compile("§.");
        private static final Pattern MONEY_EXACT = Pattern.compile("^\\$?\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*([kmb])?$");
        private static final Pattern MONEY_ANY = Pattern.compile("\\$?[ \\t]*([0-9][0-9,]*(?:\\.[0-9]+)?)[ \\t]*([kmb])?(?![a-z])");
        private static final Pattern DOLLARS = Pattern.compile("\\$[ \\t]*([0-9][0-9,]*(?:\\.[0-9]+)?)[ \\t]*([kmb])?(?![a-z])");
        private static final String[] NOT_PRICES = new String[]{"balance", "you have", "your money", "wallet", "bank"};
        private static final String SMALL_CAPS = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘʀѕꜱᴛᴜᴠᴡʏᴢ";
        private static final String SMALL_CAPS_PLAIN = "abcdefghijklmnoprsstuvwyz";
        private static final String[] ROMAN = new String[]{"i", "ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x"};

        private ServerText() {
        }

        public static String normalize(String raw) {
            if (raw == null) {
                return "";
            } else {
                String text = FORMATTING.matcher(raw).replaceAll("");
                StringBuilder out = new StringBuilder(text.length());

                for (int i = 0; i < text.length(); i++) {
                    char c = text.charAt(i);
                    int small = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘʀѕꜱᴛᴜᴠᴡʏᴢ".indexOf(c);
                    if (small >= 0) {
                        out.append("abcdefghijklmnoprsstuvwyz".charAt(small));
                    } else if (c != 10140 && c != 8594) {
                        out.append(c);
                    } else {
                        out.append('-');
                    }
                }

                return out.toString().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
            }
        }

        public static String normalize(Text component) {
            return component == null ? "" : normalize(component.getString());
        }

        public static String key(String raw) {
            String text = normalize(raw);
            StringBuilder out = new StringBuilder(text.length());

            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9') {
                    out.append(c);
                }
            }

            return out.toString();
        }

        public static long parseMoney(String raw) {
            if (raw == null) {
                return -1L;
            } else {
                Matcher matcher = MONEY_EXACT.matcher(raw.trim().toLowerCase(Locale.ROOT));
                return !matcher.matches() ? -1L : Math.round(scale(matcher.group(1), matcher.group(2)));
            }
        }

        public static List<Double> moneyAll(String raw) {
            List<Double> out = new ArrayList<>();
            if (raw == null) {
                return out;
            } else {
                Matcher matcher = MONEY_ANY.matcher(normalize(raw));

                while (matcher.find()) {
                    double value = scale(matcher.group(1), matcher.group(2));
                    if (value > 0.0) {
                        out.add(value);
                    }
                }

                return out;
            }
        }

        public static List<Double> dollars(String raw) {
            List<Double> out = new ArrayList<>();
            if (raw == null) {
                return out;
            } else {
                Matcher matcher = DOLLARS.matcher(normalize(raw));

                while (matcher.find()) {
                    double value = scale(matcher.group(1), matcher.group(2));
                    if (value > 0.0) {
                        out.add(value);
                    }
                }

                return out;
            }
        }

        public static double askingPrice(List<String> lines) {
            double worst = -1.0;

            for (String line : lines) {
                String clean = normalize(line);
                boolean skip = false;

                for (String word : NOT_PRICES) {
                    if (clean.contains(word)) {
                        skip = true;
                        break;
                    }
                }

                if (!skip) {
                    for (double value : clean.contains("$") ? dollars(clean) : (!clean.contains("price") && !clean.contains("cost") ? List.<Double>of() : moneyAll(clean))) {
                        if (value > worst) {
                            worst = value;
                        }
                    }
                }
            }

            return worst;
        }

        public static double askingPrice(ItemStack stack) {
            return askingPrice(lore(stack));
        }

        public static String moneyToken(String raw) {
            Matcher matcher = MONEY_ANY.matcher(normalize(raw));
            if (!matcher.find()) {
                return null;
            } else {
                String suffix = matcher.group(2);
                return matcher.group(1).replace(",", "") + (suffix == null ? "" : suffix);
            }
        }

        public static double displayStep(String raw) {
            Matcher matcher = MONEY_ANY.matcher(normalize(raw));
            if (!matcher.find()) {
                return 1.0;
            } else {
                String number = matcher.group(1);
                int dot = number.indexOf(46);
                int decimals = dot < 0 ? 0 : number.length() - dot - 1;
                return Math.max(1.0, scale("1", matcher.group(2)) / Math.pow(10.0, decimals));
            }
        }

        private static double scale(String number, String suffix) {
            double value;
            try {
                value = Double.parseDouble(number.replace(",", ""));
            } catch (NumberFormatException var6) {
                return -1.0;
            }

            if (suffix == null) {
                return value;
            } else {
                return switch (suffix) {
                    case "k" -> value * 1000.0;
                    case "m" -> value * 1000000.0;
                    case "b" -> value * 1.0E9;
                    default -> value;
                };
            }
        }

        public static String exactMoney(long value) {
            if (value >= 1000000000L && value % 1000000000L == 0L) {
                return value / 1000000000L + "b";
            } else if (value >= 1000000L && value % 1000000L == 0L) {
                return value / 1000000L + "m";
            } else if (value >= 1000000L && value % 100000L == 0L) {
                return value / 1000000L + "." + value % 1000000L / 100000L + "m";
            } else {
                return value >= 1000L && value % 1000L == 0L ? value / 1000L + "k" : Long.toString(value);
            }
        }

        public static String shortMoney(double value) {
            if (value >= 1.0E9) {
                return trim(value / 1.0E9) + "b";
            } else if (value >= 1000000.0) {
                return trim(value / 1000000.0) + "m";
            } else {
                return value >= 1000.0 ? trim(value / 1000.0) + "k" : Long.toString(Math.round(value));
            }
        }

        private static String trim(double value) {
            String text = String.format(Locale.ROOT, "%.2f", value);
            return text.contains(".") ? text.replaceAll("0+$", "").replaceAll("\\.$", "") : text;
        }

        public static int roman(String raw) {
            String text = normalize(raw);

            for (int i = 0; i < ROMAN.length; i++) {
                if (ROMAN[i].equals(text)) {
                    return i + 1;
                }
            }

            return 0;
        }

        public static String withoutRoman(String raw) {
            String text = normalize(raw);
            int space = text.lastIndexOf(32);
            return space > 0 && roman(text.substring(space + 1)) > 0 ? text.substring(0, space) : text;
        }

        public static List<String> lore(ItemStack stack) {
            List<String> out = new ArrayList<>();

            for (Text line : stack.getOrDefault(DataComponentTypes.LORE, LoreComponent.DEFAULT).comp_2400()) {
                out.add(line.getString());
            }

            return out;
        }

        public static double listingPrice(ItemStack stack) {
            List<String> lore = lore(stack);

            for (String line : lore) {
                String clean = withoutBullet(normalize(line));
                if (clean.startsWith("price")) {
                    List<Double> values = clean.contains("$") ? dollars(clean) : moneyAll(clean.substring("price".length()));
                    return values.isEmpty() ? -1.0 : values.get(0);
                }
            }

            double found = -1.0;

            for (String linex : lore) {
                String clean = normalize(linex);
                if (clean.contains("$") && !clean.contains("balance")) {
                    for (double value : dollars(clean)) {
                        if (found > 0.0 && Math.abs(found - value) >= 1.0) {
                            return -1.0;
                        }

                        found = value;
                    }
                }
            }

            return found;
        }

        private static String withoutBullet(String text) {
            int start = 0;

            while (start < text.length() && !Character.isLetterOrDigit(text.charAt(start))) {
                start++;
            }

            return text.substring(start);
        }

        public static double orderPrice(ItemStack stack) {
            List<String> lore = lore(stack);
            double best = -1.0;

            for (String line : lore) {
                String clean = normalize(line);
                if (line.contains("$") && (clean.contains("price") || clean.contains("each") || clean.contains("per item") || clean.contains("pay"))) {
                    for (double value : moneyAll(line)) {
                        if (value > 0.0 && (best < 0.0 || value < best)) {
                            best = value;
                        }
                    }
                }
            }

            if (best > 0.0) {
                return best;
            } else {
                for (String linex : lore) {
                    if (linex.contains("$")) {
                        List<Double> values = moneyAll(linex);
                        if (!values.isEmpty()) {
                            return values.get(0);
                        }
                    }
                }

                return -1.0;
            }
        }
    }

    public record Product(
        Item item,
        String id,
        String search,
        String displayName,
        long minPrice,
        List<Product.Enchant> enchants,
        boolean restock,
        int orderAmount,
        boolean beatTopOrder,
        long fixedPrice,
        long bidIncrement,
        long maxPrice,
        Predicate<ItemStack> filter
    ) {
        public Product(
            Item item,
            String id,
            String search,
            String displayName,
            long minPrice,
            List<Product.Enchant> enchants,
            boolean restock,
            int orderAmount,
            boolean beatTopOrder,
            long fixedPrice,
            long bidIncrement,
            long maxPrice
        ) {
            this(item, id, search, displayName, minPrice, enchants, restock, orderAmount, beatTopOrder, fixedPrice, bidIncrement, maxPrice, null);
        }

        public static Item resolveItem(String raw) {
            String text = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
            if (text.isEmpty()) {
                return null;
            } else {
                if (!text.contains(":")) {
                    text = "minecraft:" + text;
                }

                Identifier id = Identifier.tryParse(text);
                if (id != null && Registries.ITEM.containsId(id)) {
                    Item item = Registries.ITEM.get(id);
                    return item == Items.AIR ? null : item;
                } else {
                    return null;
                }
            }
        }

        public static String searchText(Item item) {
            return Registries.ITEM.getId(item).getPath().replace('_', ' ');
        }

        public static List<Product.Enchant> parseEnchants(String raw) {
            List<Product.Enchant> out = new ArrayList<>();
            if (raw == null) {
                return out;
            } else {
                for (String part : raw.split("[,;]")) {
                    String text = part.trim();
                    if (!text.isEmpty()) {
                        int level = 1;
                        int space = text.lastIndexOf(32);
                        if (space > 0) {
                            String last = text.substring(space + 1).trim();
                            int parsed = parseLevel(last);
                            if (parsed > 0) {
                                level = parsed;
                                text = text.substring(0, space).trim();
                            }
                        }

                        String key = ServerText.key(text);
                        if (!key.isEmpty()) {
                            out.add(new Product.Enchant(key, text, level));
                        }
                    }
                }

                return out;
            }
        }

        private static int parseLevel(String raw) {
            try {
                int value = Integer.parseInt(raw);
                return value >= 1 && value <= 10 ? value : 0;
            } catch (NumberFormatException var2) {
                return ServerText.roman(raw);
            }
        }

        public boolean matches(ItemStack stack) {
            if (!stack.isEmpty() && stack.isOf(this.item)) {
                if (this.filter != null) {
                    return this.filter.test(stack);
                } else if (this.enchants.isEmpty()) {
                    return true;
                } else {
                    ItemEnchantmentsComponent present = EnchantmentHelper.getEnchantments(stack);

                    for (Product.Enchant wanted : this.enchants) {
                        if (levelOf(present, wanted.key()) < wanted.level()) {
                            return false;
                        }
                    }

                    return true;
                }
            } else {
                return false;
            }
        }

        public static boolean enchantsMatch(ItemStack stack, List<Product.Enchant> wanted, boolean exact) {
            ItemEnchantmentsComponent present = EnchantmentHelper.getEnchantments(stack);
            if (exact && present.getSize() != wanted.size()) {
                return false;
            } else {
                for (Product.Enchant enchant : wanted) {
                    int level = levelOf(present, enchant.key());
                    if (exact ? level != enchant.level() : level < enchant.level()) {
                        return false;
                    }
                }

                return true;
            }
        }

        private static int levelOf(ItemEnchantmentsComponent present, String key) {
            for (Object2IntMap.Entry<RegistryEntry<Enchantment>> entry : present.getEnchantmentEntries()) {
                String path = entry.getKey().getKey().map(k -> k.getValue().getPath()).orElse("");
                if (ServerText.key(path).equals(key)) {
                    return entry.getIntValue();
                }
            }

            return 0;
        }

        public boolean nameMatches(String label, boolean loose) {
            String key = ServerText.key(label);
            String byId = ServerText.key(Registries.ITEM.getId(this.item).getPath());
            String byName = ServerText.key(this.displayName);
            return !key.equals(byId) && !key.equals(byName) ? loose && (key.endsWith(byId) || !byName.isEmpty() && key.endsWith(byName)) : true;
        }

        public String describe() {
            StringBuilder text = new StringBuilder(this.displayName);
            if (!this.enchants.isEmpty()) {
                List<String> names = new ArrayList<>();

                for (Product.Enchant enchant : this.enchants) {
                    names.add(enchant.label());
                }

                text.append(" (").append(String.join(", ", names)).append(')');
            }

            return text.toString();
        }
        public record Enchant(String key, String name, int level) {
            public String label() {
                return this.name + (this.level > 1 ? " " + this.level : "");
            }
        }
    }

    public static final class Gui {
        private static final int COMMAND_GAP_MS = 200;
        public final MacroWorker worker;

        public Gui(MacroWorker worker) {
            this.worker = worker;
        }

        public static MinecraftClient mc() {
            return MinecraftClient.getInstance();
        }

        public static ClientPlayerEntity player() {
            ClientPlayerEntity player = mc().player;
            if (player == null) {
                throw new IllegalStateException("Not in a world");
            } else {
                return player;
            }
        }

        public String title() {
            return this.worker.call(() -> mc().currentScreen == null ? "" : ServerText.normalize(mc().currentScreen.getTitle()));
        }

        public static boolean containerOpenNow() {
            ClientPlayerEntity player = mc().player;
            return player != null && player.currentScreenHandler != player.playerScreenHandler && mc().currentScreen instanceof HandledScreen;
        }

        public static List<ItemStack> containerNow() {
            List<ItemStack> out = new ArrayList<>();
            ClientPlayerEntity player = mc().player;
            if (player != null && player.currentScreenHandler != player.playerScreenHandler) {
                for (Slot slot : player.currentScreenHandler.slots) {
                    if (slot.inventory instanceof PlayerInventory) {
                        break;
                    }

                    out.add(slot.getStack().copy());
                }

                return out;
            } else {
                return out;
            }
        }

        public List<ItemStack> container() {
            return this.worker.call(Gui::containerNow);
        }

        public static String fingerprintNow() {
            StringBuilder text = new StringBuilder();
            ClientPlayerEntity player = mc().player;
            if (player != null) {
                text.append(player.currentScreenHandler.syncId).append('#');
            }

            for (ItemStack stack : containerNow()) {
                text.append(Registries.ITEM.getId(stack.getItem()))
                    .append(':')
                    .append(stack.getCount())
                    .append(':')
                    .append(stack.getName().getString())
                    .append('|');
            }

            return text.toString();
        }

        public String fingerprint() {
            return this.worker.call(Gui::fingerprintNow);
        }

        public static ItemStack slotNow(int index) {
            List<ItemStack> stacks = containerNow();
            return index >= 0 && index < stacks.size() ? stacks.get(index) : ItemStack.EMPTY;
        }

        public static int findNow(Predicate<ItemStack> test, int limit) {
            List<ItemStack> stacks = containerNow();

            for (int i = 0; i < stacks.size() && i < limit; i++) {
                if (!stacks.get(i).isEmpty() && test.test(stacks.get(i))) {
                    return i;
                }
            }

            return -1;
        }

        public static String nameOf(ItemStack stack) {
            return ServerText.normalize(stack.getName());
        }

        public void click(int slot, int button, SlotActionType type) {
            this.worker.run(() -> {
                ClientPlayerEntity player = player();
                ScreenHandler menu = player.currentScreenHandler;
                mc().interactionManager.clickSlot(menu.syncId, slot, button, type, player);
            });
        }

        public void clickInventory(int slot, int button, SlotActionType type) {
            this.worker.run(() -> {
                ClientPlayerEntity player = player();
                mc().interactionManager.clickSlot(player.playerScreenHandler.syncId, slot, button, type, player);
            });
        }

        public void closeInventory() {
            this.worker.run(() -> {
                ClientPlayerEntity player = player();
                if (player.currentScreenHandler == player.playerScreenHandler) {
                    player.networkHandler.sendPacket(new CloseHandledScreenC2SPacket(player.playerScreenHandler.syncId));
                }
            });
        }

        public void command(String command) {
            this.worker.run(() -> player().networkHandler.sendChatCommand(command));
            this.worker.sleep(200L);
        }

        public void closeAll() {
            for (int i = 0; i < 4; i++) {
                boolean open = this.worker.call(() -> {
                    ClientPlayerEntity player = mc().player;
                    if (player == null) {
                        return false;
                    } else if (player.currentScreenHandler != player.playerScreenHandler) {
                        player.closeHandledScreen();
                        return true;
                    } else if (mc().currentScreen != null && !(mc().currentScreen instanceof DeathScreen)) {
                        mc().currentScreen.close();
                        return true;
                    } else {
                        return false;
                    }
                });
                if (!open) {
                    return;
                }

                this.worker.ticks(2);
            }
        }

        public boolean waitChange(String before, long timeoutMs) {
            return this.worker.waitFor(() -> !fingerprintNow().equals(before), timeoutMs);
        }
    }

    public static final class MacroWorker {
        private static final long POLL_MS = 50L;
        private static final long CALL_TIMEOUT_SECONDS = 10L;
        private final String name;
        private volatile Thread thread;

        public MacroWorker(String name) {
            this.name = name;
        }

        public synchronized void start(Runnable body, Consumer<Throwable> crashed) {
            this.stop();
            Thread worker = new Thread(() -> {
                try {
                    body.run();
                } catch (MacroWorker.Cancelled var18) {
                } catch (Throwable var19) {
                    if (this.thread == Thread.currentThread()) {
                        crashed.accept(var19);
                    }
                } finally {
                    synchronized (this) {
                        if (this.thread == Thread.currentThread()) {
                            this.thread = null;
                        }
                    }
                }
            }, this.name);
            worker.setDaemon(true);
            this.thread = worker;
            worker.start();
        }

        public synchronized void stop() {
            Thread worker = this.thread;
            this.thread = null;
            if (worker != null && worker != Thread.currentThread()) {
                worker.interrupt();
            }
        }

        public boolean running() {
            return this.thread != null;
        }

        public void check() {
            if (this.thread != Thread.currentThread() || Thread.currentThread().isInterrupted()) {
                throw new MacroWorker.Cancelled();
            }
        }

        public void sleep(long ms) {
            this.check();

            try {
                Thread.sleep(Math.max(0L, ms));
            } catch (InterruptedException var4) {
                Thread.currentThread().interrupt();
                throw new MacroWorker.Cancelled();
            }

            this.check();
        }

        public void ticks(int ticks) {
            this.sleep(ticks * 50L);
        }

        public <T> T call(Supplier<T> task) {
            this.check();
            Thread self = Thread.currentThread();
            CompletableFuture<T> future = MinecraftClient.getInstance().submit(() -> {
                if (this.thread != self) {
                    throw new MacroWorker.Cancelled();
                } else {
                    return task.get();
                }
            });

            try {
                return future.get(10L, TimeUnit.SECONDS);
            } catch (InterruptedException var7) {
                future.cancel(false);
                Thread.currentThread().interrupt();
                throw new MacroWorker.Cancelled();
            } catch (ExecutionException var8) {
                Throwable cause = var8.getCause();
                if (cause instanceof RuntimeException runtime) {
                    throw runtime;
                } else if (cause instanceof Error error) {
                    throw error;
                } else {
                    throw new IllegalStateException(cause);
                }
            } catch (TimeoutException var9) {
                future.cancel(false);
                throw new IllegalStateException("The game did not respond");
            }
        }

        public void run(Runnable task) {
            this.call(() -> {
                task.run();
                return Boolean.TRUE;
            });
        }

        public boolean waitFor(BooleanSupplier condition, long timeoutMs) {
            long end = System.currentTimeMillis() + timeoutMs;

            while (!this.call(condition::getAsBoolean)) {
                if (System.currentTimeMillis() >= end) {
                    return false;
                }

                this.sleep(50L);
            }

            return true;
        }
        public static final class Cancelled extends RuntimeException {
            public Cancelled() {
                super(null, null, false, false);
            }
        }
    }

    public static final class Dialogs {
        private Dialogs() {
        }

        public static Dialogs.View current(MinecraftClient mc) {
            if (!(mc.currentScreen instanceof DialogScreen<?> screen)) {
                return null;
            } else {
                Dialog dialog = ((AccessorOrderDialogScreen)screen).shama$dialog();
                if (dialog == null) {
                    return null;
                } else {
                    List<DialogActionButtonData> raw = new ArrayList<>();
                    if (dialog instanceof MultiActionDialog multi) {
                        raw.addAll(multi.comp_4317());
                    }

                    if (dialog instanceof SimpleDialog simple) {
                        raw.addAll(simple.getButtons());
                    }

                    if (dialog instanceof ColumnsDialog list) {
                        list.comp_4395().ifPresent(raw::add);
                    }

                    List<Dialogs.Button> buttons = new ArrayList<>(raw.size());

                    for (DialogActionButtonData button : raw) {
                        Text label = button.data().comp_4298();
                        String text = visibleText(label);
                        buttons.add(new Dialogs.Button(button, ServerText.normalize(text), ServerText.key(text), label));
                    }

                    List<String> body = new ArrayList<>();
                    List<ItemStack> items = new ArrayList<>();

                    for (DialogBody part : dialog.comp_4305().comp_4304()) {
                        if (part instanceof PlainMessageDialogBody message) {
                            body.add(ServerText.normalize(visibleText(message.comp_4330())));
                        }

                        if (part instanceof ItemDialogBody item) {
                            items.add(item.comp_4324());
                            item.comp_4325().ifPresent(message -> body.add(ServerText.normalize(visibleText(message.comp_4330()))));
                        }
                    }

                    List<String> textInputs = new ArrayList<>();

                    for (DialogInput input : dialog.comp_4305().comp_4394()) {
                        if (input.comp_4313() instanceof TextInputControl) {
                            textInputs.add(input.comp_4312());
                        }
                    }

                    return new Dialogs.View(dialog, ServerText.normalize(visibleText(dialog.comp_4305().comp_4301())), buttons, body, textInputs, items);
                }
            }
        }

        public static String visibleText(Text component) {
            StringBuilder out = new StringBuilder();
            appendVisible(component, out);
            return out.toString();
        }

        private static void appendVisible(Text component, StringBuilder out) {
            if (!(component.getContent() instanceof ObjectTextContent)) {
                component.getContent().visit(text -> {
                    out.append(text);
                    return Optional.empty();
                });
            }

            for (Text sibling : component.getSiblings()) {
                appendVisible(sibling, out);
            }
        }

        public static boolean press(MinecraftClient mc, Dialogs.View view, Dialogs.Button button, Map<String, String> text) {
            if (mc.currentScreen instanceof DialogScreen<?> screen) {
                if (((AccessorOrderDialogScreen)screen).shama$dialog() != view.dialog()) {
                    return false;
                } else {
                    Map<String, ValueGetter> values = new HashMap<>();

                    for (DialogInput input : view.dialog().comp_4305().comp_4394()) {
                        if (input.comp_4313() instanceof TextInputControl textInput) {
                            values.put(input.comp_4312(), ValueGetter.of(text.getOrDefault(input.comp_4312(), textInput.comp_4354())));
                        } else if (input.comp_4313() instanceof BooleanInputControl bool) {
                            values.put(input.comp_4312(), booleanValue(bool));
                        }
                    }

                    Optional<ClickEvent> event = button.raw().comp_4391().flatMap(action -> action.createClickEvent(values));
                    screen.runAction(event);
                    return true;
                }
            } else {
                return false;
            }
        }

        public static void close(MinecraftClient mc) {
            if (mc.currentScreen instanceof DialogScreen<?> screen) {
                screen.close();
            }
        }

        private static ValueGetter booleanValue(BooleanInputControl input) {
            final boolean value = input.comp_4333();
            return new ValueGetter() {
                @Override
                public String get() {
                    return value ? input.comp_4334() : input.comp_4335();
                }

                @Override
                public NbtElement getAsNbt() {
                    return NbtByte.of(value);
                }
            };
        }

        private static boolean isGreen(int rgb) {
            int r = rgb >> 16 & 0xFF;
            int g = rgb >> 8 & 0xFF;
            int b = rgb & 0xFF;
            return g >= 192 && r < 144 && b < 144;
        }
        public record Button(DialogActionButtonData raw, String label, String key, Text component) {
            public boolean green() {
                boolean[] found = new boolean[]{false};
                this.component.visit((style, text) -> {
                    TextColor color = style.getColor();
                    if (!text.isBlank() && color != null && Dialogs.isGreen(color.getRgb())) {
                        found[0] = true;
                    }

                    return Optional.empty();
                }, Style.EMPTY);
                return found[0];
            }
        }
        public record View(Dialog dialog, String title, List<Dialogs.Button> buttons, List<String> body, List<String> textInputs, List<ItemStack> items) {
            public Dialogs.Button find(Predicate<Dialogs.Button> test) {
                for (Dialogs.Button button : this.buttons) {
                    if (test.test(button)) {
                        return button;
                    }
                }

                return null;
            }

            public Dialogs.Button labelled(String... words) {
                for (String word : words) {
                    String wanted = ServerText.key(word);
                    Dialogs.Button exact = this.find(button -> button.key().equals(wanted));
                    if (exact != null) {
                        return exact;
                    }
                }

                for (String wordx : words) {
                    String wanted = ServerText.key(wordx);
                    Dialogs.Button partial = this.find(button -> button.key().contains(wanted));
                    if (partial != null) {
                        return partial;
                    }
                }

                return null;
            }

            public boolean titled(String text) {
                return this.title.contains(text);
            }

            public String describe() {
                List<String> labels = new ArrayList<>();

                for (Dialogs.Button button : this.buttons) {
                    if (!button.label().isBlank()) {
                        labels.add(button.label());
                    }

                    if (labels.size() >= 12) {
                        break;
                    }
                }

                return "'" + this.title + "' buttons: " + (labels.isEmpty() ? "(none)" : String.join(", ", labels));
            }
        }
    }

    public static final class CompletionChannel {
        public static final CompletionChannel INSTANCE = new CompletionChannel();
        private static final int WIRE_ID = 0;
        private static final long FORGET_MS = 15000L;
        private static final long FOREIGN_MS = 4000L;
        private static final Object FOREIGN = new Object();
        private final Object lock = new Object();
        private final LinkedList<CompletionChannel.Request> line = new LinkedList<>();
        private final Map<Integer, CompletionChannel.Request> byKey = new HashMap<>();
        private Object connection;
        private int nextKey = 1;
        private boolean sending;
        private boolean installed;

        private CompletionChannel() {
        }

        public static void install() {
            if (!INSTANCE.installed) {
                INSTANCE.installed = true;
                MeteorClient.EVENT_BUS.subscribe(INSTANCE);
            }
        }

        @EventHandler
        private void onSend(PacketEvent.Send event) {
            this.outgoing(event.packet);
        }

        @EventHandler
        private void onReceive(PacketEvent.Receive event) {
            if (this.ingest(event.packet)) {
                event.cancel();
            }
        }

        public int fire(Object owner, String partial, CompletionChannel.Form form) {
            ClientPlayNetworkHandler net = MinecraftClient.getInstance().getNetworkHandler();
            if (net != null && owner != null && partial != null) {
                CompletionChannel.Request request;
                synchronized (this.lock) {
                    this.follow(net);
                    int key = this.nextKey++;
                    if (this.nextKey == Integer.MAX_VALUE) {
                        this.nextKey = 1;
                    }

                    request = new CompletionChannel.Request(key, owner, want(partial), System.currentTimeMillis(), form == CompletionChannel.Form.BOTH ? 2 : 1);
                    this.line.addLast(request);
                    this.byKey.put(key, request);
                }

                this.sending = true;

                byte var20;
                try {
                    if (form != CompletionChannel.Form.BARE) {
                        net.sendPacket(new RequestCommandCompletionsC2SPacket(0, "/" + partial));
                    }

                    if (form != CompletionChannel.Form.SLASH) {
                        net.sendPacket(new RequestCommandCompletionsC2SPacket(0, partial));
                    }

                    return request.key;
                } catch (RuntimeException var16) {
                    synchronized (this.lock) {
                        this.line.remove(request);
                        this.byKey.remove(request.key);
                    }

                    var20 = -1;
                } finally {
                    this.sending = false;
                }

                return var20;
            } else {
                return -1;
            }
        }

        public List<String> poll(int key) {
            synchronized (this.lock) {
                CompletionChannel.Request request = this.byKey.get(key);
                return request != null && !request.forgotten ? request.names : null;
            }
        }

        public void forget(int key) {
            synchronized (this.lock) {
                CompletionChannel.Request request = this.byKey.remove(key);
                if (request != null) {
                    request.forgotten = true;
                    if (!request.waiting()) {
                        this.line.remove(request);
                    }
                }
            }
        }

        public void prune(long now) {
            synchronized (this.lock) {
                this.expire(now);
            }
        }

        public void clear(Object owner) {
            synchronized (this.lock) {
                Iterator<CompletionChannel.Request> it = this.line.iterator();

                while (it.hasNext()) {
                    CompletionChannel.Request request = it.next();
                    if (request.owner == owner) {
                        request.forgotten = true;
                        this.byKey.remove(request.key);
                        if (!request.waiting()) {
                            it.remove();
                        }
                    }
                }
            }
        }

        private void outgoing(Packet<?> packet) {
            if (!this.sending && packet instanceof RequestCommandCompletionsC2SPacket request) {
                ClientPlayNetworkHandler net = MinecraftClient.getInstance().getNetworkHandler();
                synchronized (this.lock) {
                    this.follow(net);
                    this.line.addLast(new CompletionChannel.Request(0, FOREIGN, want(request.getPartialCommand()), System.currentTimeMillis(), 1));
                }
            }
        }

        private boolean ingest(Packet<?> packet) {
            if (!(packet instanceof CommandSuggestionsS2CPacket reply)) {
                return false;
            } else {
                ArrayList names = new ArrayList();

                for (Suggestion suggestion : reply.getSuggestions().getList()) {
                    String text = suggestion.getText();
                    if (text != null && !text.isBlank()) {
                        names.add(text.trim());
                    }
                }

                String first = names.isEmpty() ? "" : core((String)names.get(0));
                String last = names.isEmpty() ? "" : core((String)names.get(names.size() - 1));
                synchronized (this.lock) {
                    this.expire(System.currentTimeMillis());
                    CompletionChannel.Request target = null;

                    for (CompletionChannel.Request request : this.line) {
                        if (request.waiting() && (names.isEmpty() || first.startsWith(request.want) && last.startsWith(request.want))) {
                            target = request;
                            break;
                        }
                    }

                    if (target == null) {
                        return false;
                    } else {
                        Iterator<CompletionChannel.Request> it = this.line.iterator();

                        while (it.hasNext()) {
                            CompletionChannel.Request requestx = it.next();
                            if (requestx == target) {
                                break;
                            }

                            if (requestx.waiting()) {
                                requestx.answered = requestx.expected;
                                if (requestx.owner == FOREIGN || requestx.forgotten) {
                                    it.remove();
                                }
                            }
                        }

                        target.answered++;
                        if (names.isEmpty() || target.names != null && !target.names.isEmpty()) {
                            if (target.names == null && !target.waiting()) {
                                target.names = List.of();
                            }
                        } else {
                            target.names = List.copyOf(names);
                        }

                        if (!target.waiting() && (target.owner == FOREIGN || target.forgotten)) {
                            this.line.remove(target);
                        }

                        return target.owner != FOREIGN;
                    }
                }
            }
        }

        private void follow(ClientPlayNetworkHandler net) {
            if (net != this.connection) {
                this.connection = net;
                this.line.clear();
                this.byKey.clear();
            }
        }

        private void expire(long now) {
            Iterator<CompletionChannel.Request> it = this.line.iterator();

            while (it.hasNext()) {
                CompletionChannel.Request request = it.next();
                long age = now - request.at;
                if (age > 15000L || request.owner == FOREIGN && age > 4000L) {
                    it.remove();
                    if (request.owner != FOREIGN) {
                        this.byKey.remove(request.key, request);
                    }
                }
            }
        }

        public static String want(String partial) {
            String text = partial == null ? "" : partial.trim();
            if (text.startsWith("/")) {
                text = text.substring(1);
            }

            int space = text.lastIndexOf(32);
            text = space >= 0 ? text.substring(space + 1) : "";
            return stripDots(text).toLowerCase(Locale.ROOT);
        }

        public static String core(String raw) {
            String text = raw.replaceAll("§.", "").trim();
            int space = text.lastIndexOf(32);
            if (space >= 0) {
                text = text.substring(space + 1);
            }

            text = text.replaceAll("^[\"']|[\"']$", "");
            return stripDots(text).toLowerCase(Locale.ROOT);
        }

        private static String stripDots(String text) {
            int i = 0;

            while (i < text.length() && text.charAt(i) == '.') {
                i++;
            }

            return text.substring(i);
        }
        public static enum Form {
            BOTH,
            SLASH,
            BARE;
        }
        private static final class Request {
            public final int key;
            public final Object owner;
            public final String want;
            public final long at;
            public final int expected;
            public int answered;
            public List<String> names;
            public boolean forgotten;

            public Request(int key, Object owner, String want, long at, int expected) {
                this.key = key;
                this.owner = owner;
                this.want = want;
                this.at = at;
                this.expected = expected;
            }

            public boolean waiting() {
                return this.answered < this.expected;
            }
        }
    }

    public static final class CompletionRequests {
        private CompletionChannel.Form form = CompletionChannel.Form.BOTH;

        public CompletionChannel.Form form() {
            return this.form;
        }

        public void form(CompletionChannel.Form form) {
            this.form = form;
        }

        public int fire(String partial) {
            return this.fire(partial, this.form);
        }

        public int fire(String partial, CompletionChannel.Form using) {
            return CompletionChannel.INSTANCE.fire(this, partial, using);
        }

        public List<String> poll(int id) {
            return CompletionChannel.INSTANCE.poll(id);
        }

        public void forget(int id) {
            CompletionChannel.INSTANCE.forget(id);
        }

        public void prune(long now) {
            CompletionChannel.INSTANCE.prune(now);
        }

        public void clear() {
            CompletionChannel.INSTANCE.clear(this);
            this.form = CompletionChannel.Form.BOTH;
        }
    }

    public static final class TeleportConfirm {
        private static final long WINDOW_MS = 3000L;
        private final Module owner;
        private Object pressed;
        private boolean warned;
        private long sentAt;

        public TeleportConfirm(Module owner) {
            this.owner = owner;
        }

        public void reset() {
            this.pressed = null;
            this.warned = false;
            this.sentAt = 0L;
        }

        public void sent() {
            this.sentAt = System.currentTimeMillis();
        }

        public boolean tick(MinecraftClient mc) {
            Dialogs.View view = Dialogs.current(mc);
            if (view != null && view.titled("teleport")) {
                if (view.dialog() == this.pressed) {
                    return true;
                } else if (System.currentTimeMillis() - this.sentAt > 3000L) {
                    return false;
                } else {
                    Dialogs.Button confirm = view.labelled("confirm", "yes");
                    if (confirm == null) {
                        return false;
                    } else {
                        if (!this.warned) {
                            this.warned = true;
                            ModuleChat.send(
                                this.owner,
                                ModuleChat.body()
                                    .warn("Your teleport confirm menu is on")
                                    .text(". Turn it off in /settings so requests go out faster. Confirming each one for now.")
                            );
                        }

                        this.pressed = view.dialog();
                        Dialogs.press(mc, view, confirm, Map.of());
                        return true;
                    }
                }
            } else {
                return false;
            }
        }
    }

    public static final class SellRoutine {
        private static final int INVENTORY_SLOTS = 36;
        private static final int CONFIRM_SLOT = 53;
        private static final int MAX_CONFIRMS = 3;
        private static final int STRIKES_TO_SKIP = 2;
        private static final int MAX_RESENDS = 3;
        private static final long CHECK_EVERY_MS = 500L;
        private static final long COMMAND_COOLDOWN_MS = 4000L;
        private static final long OPEN_TIMEOUT_MS = 10000L;
        private static final long STRAY_MENU_MS = 5000L;
        private static final long FAIL_COOLDOWN_MS = 30000L;
        private static final long CONFIRM_COOLDOWN_MS = 900L;
        private static final long POST_CONFIRM_MS = 250L;
        private static final long SKIP_MS = 600000L;
        private final Module owner;
        private final Setting<List<String>> neverSell;
        private final BiPredicate<Integer, ItemStack> keep;
        private final Runnable onCommand;
        private SellRoutine.State state = SellRoutine.State.IDLE;
        private long nextCheckAt;
        private long lastCommandAt;
        private long deadline;
        private boolean rejected;
        private long retryAt;
        private int resends;
        private int menuId = -1;
        private int confirms;
        private final Map<Item, Integer> offered = new LinkedHashMap<>();
        private final Map<Item, Integer> strikes = new HashMap<>();
        private final Map<Item, Long> skipUntil = new HashMap<>();

        public SellRoutine(Module owner, Setting<List<String>> neverSell, BiPredicate<Integer, ItemStack> keep, Runnable onCommand) {
            this.owner = owner;
            this.neverSell = neverSell;
            this.keep = keep;
            this.onCommand = onCommand;
        }

        public void reset() {
            this.state = SellRoutine.State.IDLE;
            this.nextCheckAt = 0L;
            this.lastCommandAt = 0L;
            this.rejected = false;
            this.menuId = -1;
            this.offered.clear();
            this.strikes.clear();
            this.skipUntil.clear();
        }

        public boolean active() {
            return this.state != SellRoutine.State.IDLE;
        }

        public void commandRejected(long retryAt) {
            if (this.state == SellRoutine.State.OPENING) {
                this.rejected = true;
                this.retryAt = retryAt;
            }
        }

        public void abort(MinecraftClient mc) {
            if (this.state != SellRoutine.State.IDLE) {
                ClientPlayerEntity player = mc.player;
                if (player != null && player.currentScreenHandler != player.playerScreenHandler && player.currentScreenHandler.syncId == this.menuId) {
                    player.closeHandledScreen();
                }

                this.state = SellRoutine.State.IDLE;
                this.menuId = -1;
                this.offered.clear();
                this.nextCheckAt = System.currentTimeMillis() + 500L;
            }
        }

        public boolean step(MinecraftClient mc, ClientPlayerEntity player, ClientPlayNetworkHandler connection, long now, boolean canCommand) {
            return switch (this.state) {
                case IDLE -> this.stepIdle(mc, player, connection, now, canCommand);
                case OPENING -> this.stepOpening(mc, player, connection, now);
                case MOVING -> this.stepMoving(mc, player, now);
                case CONFIRMING -> this.stepConfirming(mc, player, now);
            };
        }

        private boolean stepIdle(MinecraftClient mc, ClientPlayerEntity player, ClientPlayNetworkHandler connection, long now, boolean canCommand) {
            if (now - this.lastCommandAt < 5000L && sellMenuOpen(mc, player)) {
                player.closeHandledScreen();
                return true;
            } else if (now < this.nextCheckAt) {
                return false;
            } else {
                this.nextCheckAt = now + 500L;
                if (mc.currentScreen != null || !canCommand || now - this.lastCommandAt < 4000L) {
                    return false;
                } else if (!this.hasSellable(player.getInventory(), now)) {
                    return false;
                } else {
                    this.resends = 0;
                    this.send(connection, now);
                    return true;
                }
            }
        }

        private void send(ClientPlayNetworkHandler connection, long now) {
            connection.sendChatCommand("sell");
            this.lastCommandAt = now;
            this.onCommand.run();
            this.deadline = now + 10000L;
            this.rejected = false;
            this.state = SellRoutine.State.OPENING;
        }

        private boolean stepOpening(MinecraftClient mc, ClientPlayerEntity player, ClientPlayNetworkHandler connection, long now) {
            if (sellMenuOpen(mc, player)) {
                this.menuId = player.currentScreenHandler.syncId;
                this.state = SellRoutine.State.MOVING;
                return true;
            } else if (this.rejected && now >= this.retryAt && this.resends < 3) {
                this.resends++;
                this.send(connection, now);
                return true;
            } else if (now < this.deadline) {
                return true;
            } else {
                this.state = SellRoutine.State.IDLE;
                ModuleChat.send(this.owner, ModuleChat.body().warn("The sell menu did not open").text(", trying again in 30s."));
                this.nextCheckAt = now + 30000L;
                return false;
            }
        }

        private boolean stepMoving(MinecraftClient mc, ClientPlayerEntity player, long now) {
            ScreenHandler menu = player.currentScreenHandler;
            if (!this.ours(player)) {
                return this.finish(null, now);
            } else {
                int moved = 0;

                for (Slot slot : menu.slots) {
                    if (slot.inventory instanceof PlayerInventory && slot.hasStack()) {
                        int index = slot.getIndex();
                        if (index < 36 && this.sellable(index, slot.getStack(), now)) {
                            mc.interactionManager.clickSlot(menu.syncId, slot.id, 0, SlotActionType.QUICK_MOVE, player);
                            moved++;
                        }
                    }
                }

                if (moved == 0) {
                    return this.close(player, null, now);
                } else {
                    this.offered.clear();
                    this.offered.putAll(waitingItems(menu));
                    this.confirms = 0;
                    this.deadline = now;
                    this.state = SellRoutine.State.CONFIRMING;
                    return true;
                }
            }
        }

        private boolean stepConfirming(MinecraftClient mc, ClientPlayerEntity player, long now) {
            if (!this.ours(player)) {
                return this.finish(null, now);
            } else if (now < this.deadline) {
                return true;
            } else {
                ScreenHandler menu = player.currentScreenHandler;
                if (this.confirms < 3 && itemsWaiting(menu)) {
                    mc.interactionManager.clickSlot(menu.syncId, 53, 0, SlotActionType.PICKUP, player);
                    this.confirms++;
                    this.deadline = now + (this.confirms == 1 ? 250L : 900L);
                    return true;
                } else {
                    return this.close(player, waitingItems(menu), now);
                }
            }
        }

        private boolean close(ClientPlayerEntity player, Map<Item, Integer> left, long now) {
            if (this.ours(player)) {
                player.closeHandledScreen();
            }

            return this.finish(left, now);
        }

        private boolean finish(Map<Item, Integer> left, long now) {
            if (left != null) {
                this.settle(left, now);
            }

            this.offered.clear();
            this.menuId = -1;
            this.state = SellRoutine.State.IDLE;
            this.nextCheckAt = now + 500L;
            return false;
        }

        private void settle(Map<Item, Integer> left, long now) {
            int sold = 0;

            for (Map.Entry<Item, Integer> entry : this.offered.entrySet()) {
                Item item = entry.getKey();
                int remaining = left.getOrDefault(item, 0);
                sold += Math.max(0, entry.getValue() - remaining);
                if (remaining <= 0) {
                    this.strikes.remove(item);
                } else if (this.strikes.merge(item, 1, Integer::sum) >= 2) {
                    this.strikes.remove(item);
                    this.skipUntil.put(item, now + 600000L);
                    ModuleChat.send(this.owner, ModuleChat.body().warn("Could not sell ").name(item.getName().getString()).text(", skipping it for 10 minutes."));
                }
            }

            if (sold > 0) {
                ModuleChat.send(this.owner, ModuleChat.body().text("Sold ").value(sold).text(sold == 1 ? " item." : " items."));
            }
        }

        private boolean ours(ClientPlayerEntity player) {
            return player.currentScreenHandler != player.playerScreenHandler && player.currentScreenHandler.syncId == this.menuId;
        }

        private boolean hasSellable(PlayerInventory inventory, long now) {
            for (int index = 0; index < 36; index++) {
                ItemStack stack = inventory.getStack(index);
                if (!stack.isEmpty() && this.sellable(index, stack, now)) {
                    return true;
                }
            }

            return false;
        }

        private boolean sellable(int index, ItemStack stack, long now) {
            return !this.skipped(stack.getItem(), now) && !this.keep.test(index, stack) && !this.blacklisted(stack);
        }

        private boolean skipped(Item item, long now) {
            Long until = this.skipUntil.get(item);
            if (until == null) {
                return false;
            } else if (now < until) {
                return true;
            } else {
                this.skipUntil.remove(item);
                return false;
            }
        }

        private boolean blacklisted(ItemStack stack) {
            return neverSell(stack, this.neverSell.get());
        }

        public static boolean neverSell(ItemStack stack, List<String> entries) {
            String id = Registries.ITEM.getId(stack.getItem()).toString().toLowerCase(Locale.ROOT);
            String shortName = id.substring(id.indexOf(58) + 1);

            for (String raw : entries) {
                String entry = raw.trim().toLowerCase(Locale.ROOT);
                if (!entry.isEmpty()) {
                    if (id.equals(entry) || shortName.equals(entry)) {
                        return true;
                    }

                    if (entry.indexOf(58) < 0 && id.contains(entry)) {
                        return true;
                    }
                }
            }

            return false;
        }

        private static boolean itemsWaiting(ScreenHandler menu) {
            for (Slot slot : menu.slots) {
                if (!(slot.inventory instanceof PlayerInventory) && slot.id != 53 && slot.hasStack()) {
                    return true;
                }
            }

            return false;
        }

        private static Map<Item, Integer> waitingItems(ScreenHandler menu) {
            Map<Item, Integer> items = new LinkedHashMap<>();

            for (Slot slot : menu.slots) {
                if (!(slot.inventory instanceof PlayerInventory) && slot.id != 53 && slot.hasStack()) {
                    items.merge(slot.getStack().getItem(), slot.getStack().getCount(), Integer::sum);
                }
            }

            return items;
        }

        private static boolean sellMenuOpen(MinecraftClient mc, ClientPlayerEntity player) {
            ScreenHandler menu = player.currentScreenHandler;
            return menu != player.playerScreenHandler && mc.currentScreen instanceof HandledScreen && containerSlots(menu) > 53;
        }

        private static int containerSlots(ScreenHandler menu) {
            int count = 0;

            for (Slot slot : menu.slots) {
                if (!(slot.inventory instanceof PlayerInventory)) {
                    count++;
                }
            }

            return count;
        }
        private static enum State {
            IDLE,
            OPENING,
            MOVING,
            CONFIRMING;
        }
    }

    public static final class OrdersNav {
        public static final int YOUR_ORDERS_BUTTON = 51;
        public static final int ORDER_SLOTS = 45;
        private static final long OPEN_TIMEOUT_MS = 10000L;

        private OrdersNav() {
        }

        public static boolean openYourOrders(MacroWorker worker, Gui gui, Consumer<ModuleChat.Body> say) {
            gui.closeAll();
            worker.sleep(150L);
            gui.command("orders");
            if (!worker.waitFor(OrdersNav::isOrdersRootNow, 10000L)) {
                say.accept(ModuleChat.body().warn("Could not open /orders."));
                gui.closeAll();
                return false;
            } else {
                String before = gui.fingerprint();
                gui.click(51, 0, SlotActionType.PICKUP);
                if (worker.waitFor(OrdersNav::isYourOrdersNow, 2500L)) {
                    return true;
                } else {
                    if (gui.waitChange(before, 1000L)) {
                        worker.sleep(150L);
                        if (worker.call(Gui::containerOpenNow) && !worker.call(OrdersNav::isOrdersRootNow)) {
                            return true;
                        }
                    }

                    say.accept(ModuleChat.body().warn("Could not open Your Orders."));
                    gui.closeAll();
                    return false;
                }
            }
        }

        public static boolean isOrdersRootNow() {
            if (!Gui.containerOpenNow()) {
                return false;
            } else {
                String title = ServerText.normalize(Gui.mc().currentScreen.getTitle());
                if (title.startsWith("orders (page") || title.equals("orders")) {
                    return true;
                } else if (title.contains("your orders") || title.contains("auction")) {
                    return false;
                } else {
                    return title.contains("orders") ? true : Gui.nameOf(Gui.slotNow(51)).contains("your order");
                }
            }
        }

        public static boolean isYourOrdersNow() {
            if (!Gui.containerOpenNow()) {
                return false;
            } else {
                String title = ServerText.normalize(Gui.mc().currentScreen.getTitle());
                return title.contains("your orders") || Gui.findNow(OrdersNav::isNewOrderPane, 45) >= 0;
            }
        }

        public static boolean isNewOrderPane(ItemStack stack) {
            return stack.isOf(Items.GRAY_STAINED_GLASS_PANE) && Gui.nameOf(stack).contains("new order");
        }

        public static boolean isPane(ItemStack stack) {
            return stack.isEmpty() || Registries.ITEM.getId(stack.getItem()).getPath().contains("stained_glass_pane");
        }
    }

    public static final class OrderRestock {
        private static final int ORDER_SLOTS = 45;
        private static final int DEFAULT_COLLECT_BUTTON = 13;
        private static final long OPEN_TIMEOUT_MS = 10000L;
        private static final long DIALOG_TIMEOUT_MS = 8000L;
        private static final long PICK_TIMEOUT_MS = 5000L;
        private final OrderAhBot bot;
        private final MacroWorker worker;
        private final Gui gui;
        private final Product product;
        private long nextCheckAt;

        public OrderRestock(OrderAhBot bot) {
            this.bot = bot;
            this.worker = bot.worker;
            this.gui = bot.gui;
            this.product = bot.product;
        }

        private void say(ModuleChat.Body body) {
            this.bot.say(body);
        }

        private static AuctionHouse.Problem fail(String message) {
            return new AuctionHouse.Problem(message);
        }

        public boolean run() {
            long now = System.currentTimeMillis();
            if (now < this.nextCheckAt) {
                return false;
            } else {
                this.nextCheckAt = now + this.bot.config.orderCheckMs();
                if (!this.openYourOrders()) {
                    return false;
                } else {
                    int own = this.worker.call(() -> Gui.findNow(stack -> stack.isOf(this.product.item()), 45));
                    if (own >= 0) {
                        return this.collect(own) > 0;
                    } else {
                        this.gui.closeAll();
                        long price = this.orderPrice();
                        if (price <= 0L) {
                            return false;
                        } else {
                            this.create(price);
                            return false;
                        }
                    }
                }
            }
        }

        private boolean openYourOrders() {
            return OrdersNav.openYourOrders(this.worker, this.gui, this::say);
        }

        private boolean isYourOrdersNow() {
            return OrdersNav.isYourOrdersNow();
        }

        private static boolean isNewOrderPane(ItemStack stack) {
            return OrdersNav.isNewOrderPane(stack);
        }

        private int collect(int ownSlot) {
            String before = this.gui.fingerprint();
            this.gui.click(ownSlot, 0, SlotActionType.PICKUP);
            boolean opened = this.worker.waitFor(() -> Gui.containerOpenNow() && !this.isYourOrdersNow() && !Gui.fingerprintNow().equals(before), 2000L);
            if (!opened) {
                this.say(ModuleChat.body().warn("Your order did not open."));
                this.gui.closeAll();
                return 0;
            } else {
                this.worker.sleep(1000L);
                int[] controls = this.worker.call(() -> {
                    List<ItemStack> stacksx = Gui.containerNow();
                    int collectAt = -1;

                    for (int ix = 0; ix < stacksx.size(); ix++) {
                        ItemStack stackx = stacksx.get(ix);
                        if (!stackx.isEmpty()) {
                            String name = Gui.nameOf(stackx);
                            if (stackx.isOf(Items.RED_TERRACOTTA) || name.contains("cancel")) {
                                return new int[]{1, -1};
                            }

                            if (collectAt < 0 && name.contains("collect")) {
                                collectAt = ix;
                            }
                        }
                    }

                    if (collectAt < 0 && stacksx.size() > 13 && !stacksx.get(13).isEmpty()) {
                        collectAt = 13;
                    }

                    return new int[]{0, collectAt};
                });
                if (controls[0] == 1) {
                    this.say(ModuleChat.body().text("Your ").name(this.product.displayName()).text(" order is still filling."));
                    this.gui.closeAll();
                    return 0;
                } else if (controls[1] < 0) {
                    this.say(ModuleChat.body().warn("No collect button in your order."));
                    this.gui.closeAll();
                    return 0;
                } else {
                    String beforeCollect = this.gui.fingerprint();
                    this.gui.click(controls[1], 0, SlotActionType.PICKUP);
                    this.worker.sleep(250L);
                    this.gui.waitChange(beforeCollect, 2000L);
                    this.worker.sleep(150L);
                    int collected = 0;

                    for (int pass = 0; pass < 6 && this.worker.call(Gui::containerOpenNow) && !this.bot.inventoryCapReached(); pass++) {
                        boolean clicked = false;
                        List<ItemStack> stacks = this.gui.container();

                        for (int i = 0; i < stacks.size(); i++) {
                            ItemStack stack = stacks.get(i);
                            if (!stack.isEmpty() && stack.isOf(this.product.item())) {
                                if (this.bot.inventoryCapReached()) {
                                    break;
                                }

                                collected += stack.getCount();
                                this.gui.click(i, 0, SlotActionType.QUICK_MOVE);
                                clicked = true;
                                this.worker.sleep(40L);
                            }
                        }

                        if (!clicked) {
                            break;
                        }

                        this.worker.ticks(1);
                    }

                    this.gui.closeAll();
                    if (collected > 0) {
                        this.say(ModuleChat.body().good("Collected " + collected + "x").text(" ").name(this.product.displayName()).text(" from your order."));
                    }

                    return collected;
                }
            }
        }

        private long orderPrice() {
            long price;
            if (!this.product.beatTopOrder()) {
                price = this.product.fixedPrice();
            } else {
                double top = -1.0;

                for (int attempt = 1; attempt <= 3 && top <= 0.0; attempt++) {
                    this.gui.closeAll();
                    this.worker.sleep(attempt == 1 ? 800L : 1400L);
                    this.gui.command("order " + this.product.search());
                    top = this.waitTopOrder(attempt == 3 ? 7000L : 4500L);
                }

                this.gui.closeAll();
                if (top <= 0.0) {
                    this.say(
                        ModuleChat.body()
                            .warn("No order price found")
                            .text(" for ")
                            .name(this.product.describe())
                            .text(this.product.enchants().isEmpty() ? ", trying later." : ". Use a Fixed order price for enchanted items.")
                    );
                    return -1L;
                }

                price = (long)Math.floor(top) + this.product.bidIncrement();
                long sell = this.bot.sellPrice();
                if (sell > 0L && price >= sell) {
                    this.say(
                        ModuleChat.body()
                            .warn("Top order is $" + ServerText.shortMoney(top))
                            .text(", not below your AH price $")
                            .value(ServerText.shortMoney(sell))
                            .text(", so no order this time.")
                    );
                    return -1L;
                }

                this.say(
                    ModuleChat.body()
                        .text("Top order is $")
                        .value(ServerText.shortMoney(top))
                        .text(", ordering at $")
                        .value(ServerText.shortMoney(price))
                        .text(" each.")
                );
            }

            if (this.product.maxPrice() > 0L && price > this.product.maxPrice()) {
                this.say(ModuleChat.body().text("Capped at your max price $").value(ServerText.shortMoney(this.product.maxPrice())).text("."));
                price = this.product.maxPrice();
            }

            return price;
        }

        private double waitTopOrder(long timeoutMs) {
            long end = System.currentTimeMillis() + timeoutMs;

            while (System.currentTimeMillis() < end) {
                double price = this.worker.call(() -> {
                    if (!Gui.containerOpenNow()) {
                        return -1.0;
                    } else {
                        for (ItemStack stack : Gui.containerNow()) {
                            if (!stack.isEmpty() && stack.isOf(this.product.item()) && (this.product.enchants().isEmpty() || this.product.matches(stack))) {
                                return ServerText.orderPrice(stack);
                            }
                        }

                        return -1.0;
                    }
                });
                if (price > 0.0) {
                    return price;
                }

                this.worker.sleep(50L);
            }

            return -1.0;
        }

        private void create(long price) {
            if (this.openYourOrders()) {
                int pane = this.worker.call(() -> Gui.findNow(OrderRestock::isNewOrderPane, 45));
                if (pane < 0) {
                    this.say(ModuleChat.body().warn("No free order slot").text(" (no New Order button)."));
                    this.gui.closeAll();
                } else {
                    this.gui.click(pane, 0, SlotActionType.PICKUP);
                    Dialogs.View view = this.waitDialog(v -> v.titled("item"), 10000L);
                    if (view == null) {
                        throw fail("Choose Item did not open");
                    } else {
                        if (!view.textInputs().isEmpty()) {
                            Dialogs.Button search = view.labelled("search");
                            view = this.press(view, search, Map.of(view.textInputs().get(0), this.product.search()));
                        }

                        Dialogs.Button item = view.find(button -> this.product.nameMatches(button.label(), false));
                        if (item == null) {
                            item = this.closestLoose(view);
                        }

                        if (item == null) {
                            throw fail(this.product.displayName() + " is not in the search results, " + view.describe());
                        } else {
                            view = this.press(view, item, Map.of());
                            this.checkItem(view);
                            if (view.titled("enchant")) {
                                view = this.pickEnchants(view);
                            } else if (!this.product.enchants().isEmpty()) {
                                throw fail("No enchantment menu for " + this.product.displayName() + ", " + view.describe());
                            }

                            if (!view.titled("how many") && !view.titled("amount")) {
                                throw fail("Expected the amount menu, got " + view.describe());
                            } else {
                                view = this.press(view, view.labelled("next", "continue"), textFor(view, Integer.toString(this.product.orderAmount())));
                                if (!view.titled("price")) {
                                    throw fail("Expected the price menu, got " + view.describe());
                                } else {
                                    view = this.press(view, view.labelled("review order", "review", "next"), textFor(view, ServerText.exactMoney(price)));
                                    if (!view.titled("review")) {
                                        throw fail("Expected the review menu, got " + view.describe());
                                    } else {
                                        this.checkItem(view);
                                        String problem = this.checkReview(view, price);
                                        Dialogs.View review = view;
                                        if (problem != null) {
                                            Dialogs.Button cancel = view.labelled("cancel");
                                            if (cancel != null) {
                                                this.worker.call(() -> Dialogs.press(Gui.mc(), review, cancel, Map.of()));
                                            }

                                            throw fail("Order review did not match (" + problem + "), cancelled");
                                        } else {
                                            long mark = System.currentTimeMillis();
                                            Dialogs.Button createButton = view.labelled("create order", "create", "confirm");
                                            if (createButton == null) {
                                                throw fail("No Create Order button, " + view.describe());
                                            } else if (!this.worker.call(() -> Dialogs.press(Gui.mc(), review, createButton, Map.of()))) {
                                                throw fail("The review menu closed");
                                            } else {
                                                this.worker
                                                    .waitFor(
                                                        () -> this.bot.orderedAt >= mark
                                                            || Dialogs.current(Gui.mc()) == null
                                                            || Dialogs.current(Gui.mc()).dialog() != review.dialog(),
                                                        8000L
                                                    );
                                                this.worker.sleep(300L);
                                                this.gui.closeAll();
                                                this.say(
                                                    ModuleChat.body()
                                                        .good("Ordered " + this.product.orderAmount() + "x")
                                                        .text(" ")
                                                        .name(this.product.describe())
                                                        .text(" at $")
                                                        .value(ServerText.shortMoney(price))
                                                        .text(" each.")
                                                );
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

        private Dialogs.Button closestLoose(Dialogs.View view) {
            for (Dialogs.Button button : view.buttons()) {
                if (this.product.nameMatches(button.key().replaceFirst("^[0-9]+x?", ""), false)) {
                    return button;
                }
            }

            return null;
        }

        private void checkItem(Dialogs.View view) {
            if (!view.items().isEmpty()) {
                for (ItemStack shown : view.items()) {
                    if (shown.isOf(this.product.item())) {
                        return;
                    }
                }

                String picked = view.items().get(0).getName().getString();
                this.worker.run(() -> Dialogs.close(Gui.mc()));
                throw fail("Picked " + picked + " instead of " + this.product.displayName() + ", cancelled");
            }
        }

        private Dialogs.View pickEnchants(Dialogs.View view) {
            if (this.product.enchants().isEmpty()) {
                return this.press(view, view.labelled("skip enchantments", "skip"), Map.of());
            } else {
                for (Product.Enchant wanted : this.product.enchants()) {
                    Dialogs.Button level = levelButton(view, wanted);
                    if (level == null) {
                        throw fail(wanted.label() + " is not offered, " + view.describe());
                    }

                    if (!level.green()) {
                        Dialogs.View before = view;
                        if (!this.worker.call(() -> Dialogs.press(Gui.mc(), before, level, Map.of()))) {
                            throw fail("The menu changed before picking " + wanted.label());
                        }

                        Dialogs.View next = this.waitDialog(v -> v.dialog() != before.dialog(), 5000L);
                        if (next == null) {
                            next = this.worker.call(() -> Dialogs.current(Gui.mc()));
                            if (next == null) {
                                throw fail("The enchantment menu closed after picking " + wanted.label());
                            }
                        }

                        view = next;
                        Dialogs.Button again = levelButton(next, wanted);
                        if (again != null && !again.green()) {
                            this.say(ModuleChat.body().warn("Could not confirm ").text(wanted.label()).text(" was picked, continuing."));
                        }
                    }
                }

                return this.press(view, view.labelled("continue", "confirm", "done", "next"), Map.of());
            }
        }

        public static Dialogs.Button levelButton(Dialogs.View view, Product.Enchant wanted) {
            String header = "";

            for (Dialogs.Button button : view.buttons()) {
                int level = ServerText.roman(button.label());
                if (level > 0) {
                    if (header.equals(wanted.key()) && level == wanted.level()) {
                        return button;
                    }
                } else if (!button.label().isBlank()) {
                    header = ServerText.key(ServerText.withoutRoman(button.label()));
                }
            }

            return null;
        }

        private String checkReview(Dialogs.View view, long price) {
            for (String line : view.body()) {
                if (line.startsWith("amount")) {
                    List<Double> values = ServerText.moneyAll(line);
                    if (!values.isEmpty() && Math.abs(values.get(0) - this.product.orderAmount()) >= ServerText.displayStep(line)) {
                        return line;
                    }
                }
            }

            for (String linex : view.body()) {
                if (linex.startsWith("price")) {
                    List<Double> values = ServerText.moneyAll(linex);
                    if (!values.isEmpty()) {
                        double shown = values.get(0);
                        if (Math.abs(shown - price) > ServerText.displayStep(linex)) {
                            return linex;
                        }
                    }
                }
            }

            return null;
        }

        private static Map<String, String> textFor(Dialogs.View view, String value) {
            return view.textInputs().isEmpty() ? Map.of() : Map.of(view.textInputs().get(0), value);
        }

        private Dialogs.View press(Dialogs.View view, Dialogs.Button button, Map<String, String> text) {
            return this.press(view, button, text, 8000L);
        }

        private Dialogs.View press(Dialogs.View view, Dialogs.Button button, Map<String, String> text, long timeoutMs) {
            if (button == null) {
                throw fail("Button missing, " + view.describe());
            } else if (!this.worker.call(() -> Dialogs.press(Gui.mc(), view, button, text))) {
                throw fail("The menu changed before clicking " + button.label());
            } else {
                Dialogs.View next = this.waitDialog(v -> v.dialog() != view.dialog(), timeoutMs);
                if (next == null) {
                    throw fail("No answer after clicking '" + button.label() + "'");
                } else {
                    return next;
                }
            }
        }

        private Dialogs.View waitDialog(Predicate<Dialogs.View> test, long timeoutMs) {
            long end = System.currentTimeMillis() + timeoutMs;

            while (System.currentTimeMillis() < end) {
                Dialogs.View view = this.worker.call(() -> Dialogs.current(Gui.mc()));
                if (view != null && test.test(view)) {
                    return view;
                }

                this.worker.sleep(50L);
            }

            return null;
        }
    }

    public static final class OrderAhBot {
        private static final int MAX_LISTINGS_PER_PASS = 9;
        private static final long RECOVERY_MS = 3000L;
        public final AuctionHouse ah;
        public final MacroWorker worker;
        public final Gui gui;
        public final Product product;
        public final AuctionHouse.Config config;
        private final AuctionHouse.Stock stock;
        private final List<AuctionHouse.Stock> stocks;
        private final OrderRestock restock;
        private final int[] inAh = new int[]{0};
        private boolean warnedFull;
        public volatile long orderedAt;

        public OrderAhBot(Module module, MacroWorker worker, Product product, AuctionHouse.Config config, String ign) {
            this.ah = new AuctionHouse(module, worker, config, ign);
            this.worker = worker;
            this.gui = this.ah.gui;
            this.product = product;
            this.config = config;
            this.stock = new AuctionHouse.Stock(product, false);
            this.stocks = List.of(this.stock);
            this.restock = new OrderRestock(this);
        }

        public void say(ModuleChat.Body body) {
            this.ah.say(body);
        }

        public boolean inventoryCapReached() {
            return this.ah.inventoryCapReached(this.product);
        }

        public long sellPrice() {
            return this.stock.price;
        }

        public void run() {
            this.say(ModuleChat.body().text("Selling ").name(this.product.describe()).text(this.product.restock() ? ", restocking with orders." : "."));

            try {
                this.gui.closeAll();
                if (this.ah.refreshListings(this.stocks)) {
                    this.inAh[0] = this.stock.inAh;
                }
            } catch (MacroWorker.Cancelled var3) {
                throw var3;
            } catch (RuntimeException var4) {
                this.gui.closeAll();
            }

            while (true) {
                this.worker.check();

                try {
                    this.cycle();
                } catch (MacroWorker.Cancelled var5) {
                    throw var5;
                } catch (RuntimeException var6) {
                    String reason = var6.getMessage() == null ? var6.getClass().getSimpleName() : var6.getMessage();
                    this.say(ModuleChat.body().warn(reason).text(", trying again."));
                    this.worker.check();
                    this.gui.closeAll();
                    this.worker.sleep(3000L);
                }
            }
        }

        private void cycle() {
            if (!this.ah.inWorld()) {
                this.worker.sleep(2000L);
            } else {
                this.ah.ensureAlive();
                this.ah.ensurePrice(this.stock);
                this.inAh[0] = this.stock.inAh;
                if (this.stock.price <= 0L) {
                    this.worker.sleep(Math.min(5000L, this.config.priceCheckMs()));
                } else {
                    int count = this.ah.countInventory(this.product);
                    if (count < this.config.perListing() && this.product.restock() && this.inAh[0] < this.config.maxListings() && this.restock.run()) {
                        count = this.ah.countInventory(this.product);
                    }

                    if (count >= this.config.perListing()) {
                        int room = this.config.maxListings() - this.inAh[0];
                        if (room <= 0) {
                            if (!this.warnedFull) {
                                this.say(ModuleChat.body().text("AH full (").value(this.inAh[0] + "/" + this.config.maxListings()).text("), waiting for sales."));
                            }

                            this.warnedFull = true;
                        } else {
                            this.warnedFull = false;
                            int listedNow = this.ah.listSome(this.stock, Math.min(Math.min(count / this.config.perListing(), room), 9), this.inAh);
                            if (listedNow > 0 && this.ah.countInventory(this.product) >= this.config.perListing() && this.inAh[0] < this.config.maxListings()) {
                                this.worker.sleep(500L);
                                return;
                            }
                        }
                    }

                    this.ah.waitSalesCheck();
                    if (this.ah.refreshListings(this.stocks)) {
                        this.inAh[0] = this.stock.inAh;
                    }

                    int more = this.ah.countInventory(this.product);
                    if (more < this.config.perListing() || this.inAh[0] >= this.config.maxListings()) {
                        if (more < this.config.perListing() && this.product.restock() && this.inAh[0] < this.config.maxListings()) {
                            this.restock.run();
                        }
                    }
                }
            }
        }

        public void onChat(String raw) {
            String line = ServerText.normalize(raw);
            if (!line.isEmpty()) {
                if (line.startsWith("you ordered")) {
                    this.orderedAt = System.currentTimeMillis();
                }

                this.ah.onChat(line, this.stocks);
            }
        }

        public String summary() {
            return AuctionHouse.summary(this.stocks);
        }
    }

    public static final class AuctionHouse {
        private static final int INVENTORY_SLOTS = 36;
        private static final int AH_SCAN_SLOTS = 45;
        private static final int AH_ROOT_BUTTON = 51;
        private static final int CHEST_CONFIRM_SLOT = 15;
        private static final int INVENTORY_SETTLE_TICKS = 4;
        private static final int COLLECT_LIMIT = 50;
        private static final int VERIFY_LIMIT = 15;
        private static final long OPEN_TIMEOUT_MS = 10000L;
        private static final long NAV_TIMEOUT_MS = 4000L;
        private static final long SELL_TIMEOUT_MS = 15000L;
        public final Module module;
        public final MacroWorker worker;
        public final Gui gui;
        public final AuctionHouse.Config config;
        private final String ign;
        private final String ignKey;
        private volatile long tooManyAt;
        private volatile long alreadyBoughtAt;
        private volatile long listedAt;
        private volatile long errorAt;

        public AuctionHouse(Module module, MacroWorker worker, AuctionHouse.Config config, String ign) {
            this.module = module;
            this.worker = worker;
            this.gui = new Gui(worker);
            this.config = config;
            this.ign = ign;
            this.ignKey = ServerText.key(ign);
        }

        public void say(ModuleChat.Body body) {
            ModuleChat.send(this.module, body);
        }

        public boolean inWorld() {
            return this.worker.call(() -> Gui.mc().player != null && Gui.mc().getNetworkHandler() != null);
        }

        public void ensurePrice(AuctionHouse.Stock stock) {
            if (stock.fixedPrice) {
                stock.price = stock.product.minPrice();
            } else {
                if (stock.price <= 0L || System.currentTimeMillis() - stock.lastPriceCheck >= this.config.priceCheckMs()) {
                    this.updatePrice(stock);
                }
            }
        }

        private void updatePrice(AuctionHouse.Stock stock) {
            Product product = stock.product;
            double[] scan = this.scan(stock);
            stock.lastPriceCheck = System.currentTimeMillis();
            boolean confirmed = scan[0] > 0.0;
            boolean matched = scan[1] > 0.0;
            double cheapestUnit = scan[2];
            long undercut = this.config.undercut();
            String name = product.displayName();
            if (cheapestUnit > 0.0) {
                long cheapest = Math.round(cheapestUnit);
                long next = Math.max(cheapest - undercut, product.minPrice());
                if (stock.price > 0L && cheapest < stock.price) {
                    long drop = stock.price - cheapest;
                    double deep = undercut > 0L ? undercut * this.config.ignoreDrops() : stock.price / 2.0;
                    if (drop > deep) {
                        this.say(
                            ModuleChat.body()
                                .name(name)
                                .text(": ")
                                .warn("ignoring a deep undercut")
                                .text(" to $")
                                .value(ServerText.shortMoney(cheapest))
                                .text(" (drop $")
                                .value(ServerText.shortMoney(drop))
                                .text(").")
                        );
                    } else if (next < stock.price) {
                        this.say(
                            ModuleChat.body()
                                .name(name)
                                .text(": ")
                                .warn("undercut")
                                .text(" to $")
                                .value(ServerText.shortMoney(cheapest))
                                .text(", relisting at $")
                                .value(ServerText.shortMoney(next))
                                .text(".")
                        );
                        this.relist(stock, next);
                    }
                } else if (stock.price > 0L && next > stock.price + undercut * this.config.relistGap() && stock.inAh > 0) {
                    this.say(
                        ModuleChat.body()
                            .name(name)
                            .text(": price went up to $")
                            .value(ServerText.shortMoney(cheapest))
                            .text(", relisting at $")
                            .value(ServerText.shortMoney(next))
                            .text(".")
                    );
                    this.relist(stock, next);
                } else {
                    if (stock.price <= 0L) {
                        this.say(
                            ModuleChat.body()
                                .name(name)
                                .text(": cheapest is $")
                                .value(ServerText.shortMoney(cheapest))
                                .text(", selling at $")
                                .value(ServerText.shortMoney(next))
                                .text(" each.")
                        );
                    }

                    stock.price = next;
                }
            } else if (stock.price <= 0L && confirmed && !matched) {
                stock.price = product.minPrice() * 2L;
                this.say(ModuleChat.body().name(name).text(": no other listings, selling at $").value(ServerText.shortMoney(stock.price)).text(" each."));
            } else if (stock.price <= 0L) {
                this.say(ModuleChat.body().name(name).text(": ").warn("could not read AH prices").text(", waiting."));
            }
        }

        private double[] scan(AuctionHouse.Stock stock) {
            Product product = stock.product;
            this.gui.closeAll();
            this.worker.sleep(200L);
            this.gui.command("ah " + product.search());
            boolean open = this.worker.waitFor(() -> this.isAhResultsNow() && this.hasContent(), 10000L);
            if (!open) {
                this.gui.closeAll();
                return new double[]{0.0, 0.0, -1.0};
            } else {
                this.worker.sleep(600L);
                if (!this.worker.call(this::isAhResultsNow)) {
                    this.gui.closeAll();
                    return new double[]{0.0, 0.0, -1.0};
                } else {
                    double[] result = this.worker.call(() -> {
                        List<ItemStack> stacks = Gui.containerNow();
                        boolean matched = false;
                        double cheapest = -1.0;

                        for (int i = 0; i < stacks.size() && i < 45; i++) {
                            ItemStack stack = stacks.get(i);
                            if (product.matches(stack)) {
                                matched = true;
                                double total = ServerText.listingPrice(stack);
                                if (!(total <= 0.0)) {
                                    double unit = total / Math.max(1, stack.getCount());
                                    if (!this.ownListing(stock, stack, unit) && (cheapest < 0.0 || unit < cheapest)) {
                                        cheapest = unit;
                                    }
                                }
                            }
                        }

                        return new double[]{1.0, matched ? 1.0 : 0.0, cheapest};
                    });
                    this.gui.closeAll();
                    this.worker.sleep(200L);
                    return result;
                }
            }
        }

        private boolean ownListing(AuctionHouse.Stock stock, ItemStack stack, double unit) {
            for (String line : ServerText.lore(stack)) {
                if (!this.ignKey.isEmpty() && ServerText.key(line).contains(this.ignKey)) {
                    return true;
                }
            }

            return stock.inAh > 0 && stock.price > 0L && Math.abs(unit - stock.price) < 1.0;
        }

        private boolean hasContent() {
            List<ItemStack> stacks = Gui.containerNow();
            if (stacks.size() > 49 && !stacks.get(49).isEmpty()) {
                return true;
            } else {
                for (int i = 0; i <= 10 && i < stacks.size(); i++) {
                    if (!stacks.get(i).isEmpty()) {
                        return true;
                    }
                }

                return false;
            }
        }

        private boolean isAhResultsNow() {
            if (!Gui.containerOpenNow()) {
                return false;
            } else {
                String title = ServerText.normalize(Gui.mc().currentScreen.getTitle());
                if (title.contains("order")) {
                    return false;
                } else {
                    return !title.contains("auction") && !title.contains("market") && !title.equals("ah") && !title.contains(" ah ")
                        ? isChest(Gui.slotNow(51))
                        : true;
                }
            }
        }

        private boolean isAhRootNow() {
            if (!Gui.containerOpenNow()) {
                return false;
            } else {
                return ServerText.normalize(Gui.mc().currentScreen.getTitle()).contains("order") ? false : isChest(Gui.slotNow(51));
            }
        }

        private static boolean isChest(ItemStack stack) {
            if (stack.isEmpty()) {
                return false;
            } else {
                String path = Registries.ITEM.getId(stack.getItem()).getPath();
                return path.equals("chest") || path.equals("trapped_chest");
            }
        }

        private boolean openYourItems() {
            this.gui.closeAll();
            this.worker.sleep(200L);
            this.gui.command("ah " + this.ign);
            if (!this.worker.waitFor(this::isAhRootNow, 10000L)) {
                return false;
            } else {
                for (int attempt = 0; attempt < 2; attempt++) {
                    String before = this.gui.fingerprint();
                    this.gui.click(51, 0, SlotActionType.PICKUP);
                    if (this.gui.waitChange(before, 4000L)) {
                        this.worker.sleep(200L);
                        return this.worker.call(Gui::containerOpenNow);
                    }
                }

                return false;
            }
        }

        public boolean refreshListings(List<AuctionHouse.Stock> stocks) {
            if (!this.openYourItems()) {
                this.gui.closeAll();
                return false;
            } else {
                int[] counts = this.worker.call(() -> {
                    int[] found = new int[stocks.size()];

                    for (ItemStack stack : Gui.containerNow()) {
                        for (int ix = 0; ix < stocks.size(); ix++) {
                            if (stocks.get(ix).product.matches(stack)) {
                                found[ix]++;
                                break;
                            }
                        }
                    }

                    return found;
                });
                this.gui.closeAll();
                this.worker.sleep(200L);

                for (int i = 0; i < stocks.size(); i++) {
                    AuctionHouse.Stock stock = stocks.get(i);
                    int gone = stock.inAh - counts[i];
                    if (gone > 0 && stock.chatSales.getAndSet(0) == 0) {
                        stock.sold.addAndGet(gone);
                        stock.earned.addAndGet(gone * Math.max(0L, stock.price) * this.config.perListing());
                        this.say(
                            ModuleChat.body()
                                .good("Sold " + gone + "x")
                                .text(" ")
                                .name(stock.product.displayName())
                                .text(" (total ")
                                .value(stock.sold.get())
                                .text(").")
                        );
                    }

                    stock.chatSales.set(0);
                    stock.inAh = counts[i];
                }

                return true;
            }
        }

        private int collect(AuctionHouse.Stock stock) {
            if (!this.openYourItems()) {
                this.say(ModuleChat.body().warn("Could not open Your Items."));
                this.gui.closeAll();
                return 0;
            } else {
                int collected = this.collectPass(stock.product, 50);
                if (collected > 0) {
                    this.gui.closeAll();
                    this.worker.sleep(500L);
                    if (this.openYourItems()) {
                        collected += this.collectPass(stock.product, 15);
                    }
                }

                this.gui.closeAll();
                this.worker.sleep(200L);
                if (collected > 0) {
                    this.say(
                        ModuleChat.body()
                            .text("Took back ")
                            .value(collected)
                            .text(collected == 1 ? " listing of " : " listings of ")
                            .name(stock.product.displayName())
                            .text(".")
                    );
                }

                return collected;
            }
        }

        private int collectPass(Product product, int limit) {
            int collected = 0;
            Set<Integer> skipped = new HashSet<>();

            while (collected < limit && this.worker.call(Gui::containerOpenNow)) {
                int slot = this.worker.call(() -> {
                    List<ItemStack> stacks = Gui.containerNow();

                    for (int i = 0; i < stacks.size(); i++) {
                        if (!skipped.contains(i) && product.matches(stacks.get(i))) {
                            return i;
                        }
                    }

                    return -1;
                });
                if (slot < 0) {
                    break;
                }

                long mark = System.currentTimeMillis();
                this.gui.click(slot, 0, SlotActionType.PICKUP);
                this.worker.ticks(3);
                if (this.alreadyBoughtAt >= mark) {
                    skipped.add(slot);
                } else {
                    collected++;
                }
            }

            return collected;
        }

        private void relist(AuctionHouse.Stock stock, long next) {
            this.refreshListings(List.of(stock));
            stock.price = next;
            this.collect(stock);
            stock.inAh = 0;
        }

        public int listSome(AuctionHouse.Stock stock, int wanted, int[] totalInAh) {
            if (wanted <= 0) {
                return 0;
            } else {
                this.gui.closeAll();
                this.gui.closeInventory();
                int previous = this.worker.call(() -> Gui.player().getInventory().getSelectedSlot());
                int done = 0;
                int failures = 0;

                try {
                    for (int i = 0; i < wanted; i++) {
                        this.ensureAlive();
                        int hotbar = this.stage(stock.product);
                        if (hotbar < 0) {
                            this.say(ModuleChat.body().warn("Could not prepare a hotbar slot").text(" (inventory full?)."));
                            break;
                        }

                        AuctionHouse.Listing result = this.listFrom(stock, hotbar);
                        if (result == AuctionHouse.Listing.FULL) {
                            totalInAh[0] = Math.max(totalInAh[0], this.config.maxListings());
                            this.say(ModuleChat.body().warn("The AH says you have too many listings."));
                            break;
                        }

                        if (result == AuctionHouse.Listing.FAILED) {
                            if (++failures >= 2) {
                                break;
                            }
                        } else {
                            done++;
                            stock.inAh++;
                            totalInAh[0]++;
                            stock.listed.incrementAndGet();
                            if (this.config.listingDelayMs() > 0L && i < wanted - 1) {
                                this.worker.sleep(this.config.listingDelayMs());
                            }
                        }
                    }
                } finally {
                    this.worker.run(() -> {
                        ClientPlayerEntity player = Gui.mc().player;
                        if (player != null) {
                            player.getInventory().setSelectedSlot(previous);
                        }
                    });
                }

                if (done > 0) {
                    this.say(
                        ModuleChat.body()
                            .text("Listed ")
                            .value(done + "x")
                            .text(" ")
                            .name(stock.product.displayName())
                            .text(" at $")
                            .value(ServerText.shortMoney(stock.price * this.config.perListing()))
                            .text(" (in AH: ")
                            .value(totalInAh[0])
                            .text(").")
                    );
                }

                return done;
            }
        }

        private AuctionHouse.Listing listFrom(AuctionHouse.Stock stock, int hotbar) {
            Product product = stock.product;
            this.worker.run(() -> Gui.player().getInventory().setSelectedSlot(hotbar));
            this.worker.ticks(2);
            int before = this.worker.call(() -> Gui.player().getInventory().getStack(hotbar).getCount());
            long mark = System.currentTimeMillis();
            this.gui.command("ah sell " + ServerText.exactMoney(stock.price * this.config.perListing()));
            long end = mark + 15000L;
            boolean[] confirmed = new boolean[]{false};
            Object[] pressedDialog = new Object[]{null};
            int[] pressedChest = new int[]{-1};

            while (System.currentTimeMillis() < end) {
                if (this.tooManyAt >= mark) {
                    this.gui.closeAll();
                    return AuctionHouse.Listing.FULL;
                }

                if (this.listedAt >= mark) {
                    this.worker.sleep(150L);
                    this.gui.closeAll();
                    return AuctionHouse.Listing.LISTED;
                }

                if (this.errorAt >= mark) {
                    this.gui.closeAll();
                    return AuctionHouse.Listing.FAILED;
                }

                long elapsed = System.currentTimeMillis() - mark;
                int state = this.worker
                    .call(
                        () -> {
                            Dialogs.View view = Dialogs.current(Gui.mc());
                            if (view != null) {
                                if (view.dialog() != pressedDialog[0]
                                    && (view.titled("sure") || view.titled("confirm") || view.titled("sell"))
                                    && !view.titled("buy")
                                    && !view.titled("purchase")) {
                                    Dialogs.Button yes = view.labelled("yes", "confirm");
                                    if (yes != null && Dialogs.press(Gui.mc(), view, yes, Map.of())) {
                                        pressedDialog[0] = view.dialog();
                                        confirmed[0] = true;
                                        return 1;
                                    }
                                }

                                return 0;
                            } else if (Gui.containerOpenNow()) {
                                ClientPlayerEntity player = Gui.player();
                                int sync = player.currentScreenHandler.syncId;
                                ItemStack button = Gui.slotNow(15);
                                String title = ServerText.normalize(Gui.mc().currentScreen.getTitle());
                                boolean otherMenu = title.contains("buy") || title.contains("purchase") || title.contains("(page") || title.contains("order");
                                if (sync != pressedChest[0]
                                    && !otherMenu
                                    && !button.isEmpty()
                                    && Registries.ITEM.getId(button.getItem()).getPath().contains("lime")) {
                                    Gui.mc().interactionManager.clickSlot(sync, 15, 0, SlotActionType.PICKUP, player);
                                    pressedChest[0] = sync;
                                    confirmed[0] = true;
                                    return 1;
                                } else {
                                    return 0;
                                }
                            } else {
                                ItemStack held = Gui.player().getInventory().getStack(hotbar);
                                boolean gone = !product.matches(held) || held.getCount() < before;
                                return !gone || !confirmed[0] && elapsed <= 2000L ? 0 : 2;
                            }
                        }
                    );
                if (state == 2) {
                    this.gui.closeAll();
                    return AuctionHouse.Listing.LISTED;
                }

                this.worker.sleep(state == 1 ? 250L : 50L);
            }

            this.gui.closeAll();
            this.say(ModuleChat.body().warn("Listing timed out").text("."));
            return AuctionHouse.Listing.FAILED;
        }

        private int stage(Product product) {
            int n = this.config.perListing();
            boolean clicked = false;

            try {
                for (int attempt = 0; attempt < 12; attempt++) {
                    int[] plan = this.worker.call(() -> planStage(product, n));
                    if (plan[0] == 0) {
                        return plan[1];
                    }

                    if (plan[0] < 0) {
                        return -1;
                    }

                    for (int i = 2; i < plan.length; i += 2) {
                        this.gui.clickInventory(plan[i] >> 1, plan[i] & 1, plan[i + 1] == 1 ? SlotActionType.QUICK_MOVE : SlotActionType.PICKUP);
                        clicked = true;
                        this.worker.ticks(1);
                    }
                }

                return -1;
            } finally {
                if (clicked) {
                    this.gui.closeInventory();
                    this.worker.ticks(4);
                }
            }
        }

        private static int[] planStage(Product product, int n) {
            ClientPlayerEntity player = Gui.player();
            PlayerInventory inventory = player.getInventory();
            ItemStack carried = player.playerScreenHandler.getCursorStack();
            if (!carried.isEmpty()) {
                int empty = emptyMain(inventory);
                return empty < 0 ? new int[]{-1} : new int[]{1, 0, click(menuSlot(empty), 0), 0};
            } else {
                for (int h = 0; h < 9; h++) {
                    ItemStack stack = inventory.getStack(h);
                    if (product.matches(stack) && stack.getCount() == n) {
                        return new int[]{0, h};
                    }
                }

                int target = -1;

                for (int hx = 0; hx < 9; hx++) {
                    ItemStack stack = inventory.getStack(hx);
                    if (product.matches(stack) && stack.getCount() < n) {
                        target = hx;
                        break;
                    }
                }

                if (target < 0) {
                    for (int hxx = 0; hxx < 9; hxx++) {
                        if (inventory.getStack(hxx).isEmpty()) {
                            target = hxx;
                            break;
                        }
                    }
                }

                if (target < 0) {
                    int victim = -1;

                    for (int hxxx = 8; hxxx >= 0; hxxx--) {
                        if (!product.matches(inventory.getStack(hxxx))) {
                            victim = hxxx;
                            break;
                        }
                    }

                    if (victim < 0) {
                        victim = 8;
                    }

                    return emptyMain(inventory) < 0 ? new int[]{-1} : new int[]{1, 0, click(menuSlot(victim), 0), 1};
                } else {
                    int have = product.matches(inventory.getStack(target)) ? inventory.getStack(target).getCount() : 0;
                    int source = -1;
                    int best = 0;

                    for (int index = 0; index < 36; index++) {
                        if (index != target) {
                            ItemStack stack = inventory.getStack(index);
                            if (product.matches(stack) && stack.getCount() > best) {
                                best = stack.getCount();
                                source = index;
                            }
                        }
                    }

                    if (source < 0) {
                        return new int[]{-1};
                    } else {
                        int need = n - have;
                        int[] plan = new int[2 + 2 * (need + 2)];
                        int at = 2;
                        plan[0] = 1;
                        plan[at++] = click(menuSlot(source), 0);
                        plan[at++] = 0;
                        if (best <= need) {
                            plan[at++] = click(menuSlot(target), 0);
                            plan[at++] = 0;
                        } else {
                            for (int i = 0; i < need; i++) {
                                plan[at++] = click(menuSlot(target), 1);
                                plan[at++] = 0;
                            }

                            plan[at++] = click(menuSlot(source), 0);
                            plan[at++] = 0;
                        }

                        return Arrays.copyOf(plan, at);
                    }
                }
            }
        }

        private static int click(int slot, int button) {
            return slot << 1 | button;
        }

        private static int menuSlot(int inventoryIndex) {
            return inventoryIndex < 9 ? 36 + inventoryIndex : inventoryIndex;
        }

        private static int emptyMain(PlayerInventory inventory) {
            for (int index = 9; index < 36; index++) {
                if (inventory.getStack(index).isEmpty()) {
                    return index;
                }
            }

            return -1;
        }

        public int countInventory(Product product) {
            return this.worker.call(() -> {
                ClientPlayerEntity player = Gui.mc().player;
                if (player == null) {
                    return 0;
                } else {
                    int total = 0;

                    for (int index = 0; index < 36; index++) {
                        ItemStack stack = player.getInventory().getStack(index);
                        if (product.matches(stack)) {
                            total += stack.getCount();
                        }
                    }

                    return total;
                }
            });
        }

        public boolean inventoryCapReached(Product product) {
            return this.worker.call(() -> {
                PlayerInventory inventory = Gui.player().getInventory();
                int used = 0;
                int empty = 0;

                for (int index = 0; index < 36; index++) {
                    ItemStack stack = inventory.getStack(index);
                    if (stack.isEmpty()) {
                        empty++;
                    } else if (stack.isOf(product.item())) {
                        used++;
                    }
                }

                return used >= this.config.collectSlots() || empty <= 0;
            });
        }

        public void ensureAlive() {
            if (this.worker.call(() -> Gui.mc().player != null && Gui.mc().player.isDead())) {
                this.say(ModuleChat.body().danger("You died").text(", respawning."));
                long end = System.currentTimeMillis() + 30000L;

                for (long next = System.currentTimeMillis() + 700L; System.currentTimeMillis() < end; this.worker.sleep(100L)) {
                    boolean dead = this.worker.call(() -> Gui.mc().player != null && Gui.mc().player.isDead());
                    if (!dead) {
                        break;
                    }

                    if (System.currentTimeMillis() >= next) {
                        this.worker.run(() -> {
                            ClientPlayerEntity player = Gui.mc().player;
                            if (player != null) {
                                player.requestRespawn();
                            }
                        });
                        next = System.currentTimeMillis() + 1500L;
                    }
                }

                this.worker.run(() -> {
                    if (Gui.mc().currentScreen instanceof DeathScreen) {
                        Gui.mc().setScreen(null);
                    }
                });
                throw new AuctionHouse.Problem("Respawned");
            }
        }

        public void waitSalesCheck() {
            long until = System.currentTimeMillis() + this.config.salesCheckMs();

            while (System.currentTimeMillis() < until) {
                this.worker.sleep(Math.min(1000L, until - System.currentTimeMillis()));
            }
        }

        public String onChat(String line, List<AuctionHouse.Stock> stocks) {
            long now = System.currentTimeMillis();
            if (line.contains("too many listed items")) {
                this.tooManyAt = now;
            }

            if (line.contains("already bought")) {
                this.alreadyBoughtAt = now;
            }

            if (line.startsWith("you listed")) {
                this.listedAt = now;
            }

            if (line.contains("you cannot do this") || line.contains("you need to wait another") || line.contains("don't have enough")) {
                this.errorAt = now;
            }

            int bought = line.indexOf(" bought your ");
            if (bought <= 0) {
                return null;
            } else {
                String rest = line.substring(bought + " bought your ".length());
                int forAt = rest.lastIndexOf(" for ");
                String itemPart = forAt > 0 ? rest.substring(0, forAt) : rest;
                AuctionHouse.Stock stock = null;

                for (AuctionHouse.Stock candidate : stocks) {
                    if (candidate.product.nameMatches(itemPart, false)) {
                        stock = candidate;
                        break;
                    }
                }

                if (stock == null) {
                    for (AuctionHouse.Stock candidatex : stocks) {
                        if (candidatex.product.nameMatches(itemPart, true)) {
                            stock = candidatex;
                            break;
                        }
                    }
                }

                if (stock == null) {
                    return null;
                } else {
                    List<Double> money = forAt > 0 ? ServerText.moneyAll(rest.substring(forAt)) : List.of();
                    long amount = money.isEmpty() ? 0L : Math.round(money.get(0));
                    stock.sold.incrementAndGet();
                    stock.chatSales.incrementAndGet();
                    stock.earned.addAndGet(amount);
                    this.say(
                        ModuleChat.body()
                            .good("Sold")
                            .text(" ")
                            .name(stock.product.displayName())
                            .text(amount > 0L ? " for $" + ServerText.shortMoney(amount) : "")
                            .text(" (total ")
                            .value(stock.sold.get())
                            .text(", ~$")
                            .value(ServerText.shortMoney(stock.earned.get()))
                            .text(").")
                    );
                    return stock.product.displayName();
                }
            }
        }

        public static String summary(List<AuctionHouse.Stock> stocks) {
            int listed = 0;
            int sold = 0;
            long earned = 0L;

            for (AuctionHouse.Stock stock : stocks) {
                listed += stock.listed.get();
                sold += stock.sold.get();
                earned += stock.earned.get();
            }

            return "Listed " + listed + ", sold " + sold + ", earned ~$" + ServerText.shortMoney(earned) + ".";
        }
        public record Config(
            long undercut,
            long priceCheckMs,
            long salesCheckMs,
            int perListing,
            int maxListings,
            long listingDelayMs,
            double relistGap,
            double ignoreDrops,
            int collectSlots,
            long orderCheckMs
        ) {
        }
        private static enum Listing {
            LISTED,
            FULL,
            FAILED;
        }
        public static final class Problem extends RuntimeException {
            public Problem(String message) {
                super(message, null, false, false);
            }
        }
        public static final class Stock {
            public final Product product;
            public final boolean fixedPrice;
            public long price = -1L;
            public long lastPriceCheck;
            public int inAh;
            public final AtomicInteger listed = new AtomicInteger();
            public final AtomicInteger sold = new AtomicInteger();
            public final AtomicInteger chatSales = new AtomicInteger();
            public final AtomicLong earned = new AtomicLong();

            public Stock(Product product, boolean fixedPrice) {
                this.product = product;
                this.fixedPrice = fixedPrice;
                if (fixedPrice) {
                    this.price = product.minPrice();
                }
            }
        }
    }

    /** DonutSMP goliath map: which goliath (region and number) a position is on. From the old client, used by staff-detector++ media base finder. */
    public static final class DonutGoliaths {
        public static final int GRID = 36;
        public static final int SQUARE = 12500;
        public static final int HALF = 225000;
        public static final int EUROPE = 2;
        public static final String[] REGIONS = new String[]{"EU Central", "EU West", "Europe", "NA West", "NA East", "Asia", "Oceania"};
        public static final String[] RTP = new String[]{"eu central", "eu west", null, "west", "east", "asia", "oceania"};
        public static final int[] COLORS = new int[]{-7155632, -13076963, -2461482, -12291388, -10773547, -16384, -1213135};
        public static final int[][][] CELLS = new int[][][]{
            {
                    {12, 20, 14, 24},
                    {14, 20, 16, 24},
                    {16, 20, 18, 24},
                    {18, 20, 20, 24},
                    {20, 20, 22, 24},
                    {22, 20, 24, 22},
                    {26, 20, 28, 24},
                    {28, 20, 30, 24},
                    {30, 20, 32, 22},
                    {22, 22, 24, 24},
                    {24, 22, 25, 24},
                    {25, 22, 26, 24},
                    {12, 24, 14, 28},
                    {14, 24, 16, 28},
                    {16, 24, 18, 28},
                    {18, 24, 20, 28},
                    {20, 24, 22, 28},
                    {22, 24, 24, 28},
                    {24, 24, 26, 28},
                    {26, 24, 28, 26},
                    {28, 24, 30, 26},
                    {30, 24, 32, 28},
                    {26, 26, 28, 28},
                    {0, 28, 4, 29},
                    {8, 28, 10, 30},
                    {10, 28, 12, 32},
                    {12, 28, 14, 30},
                    {14, 28, 16, 30},
                    {16, 28, 18, 30},
                    {18, 28, 20, 30},
                    {20, 28, 22, 30},
                    {22, 28, 24, 30},
                    {24, 28, 26, 30},
                    {26, 28, 28, 32},
                    {28, 28, 30, 30},
                    {30, 28, 32, 30},
                    {32, 28, 34, 30},
                    {0, 29, 4, 30},
                    {0, 30, 2, 32},
                    {2, 30, 4, 32},
                    {16, 30, 18, 32},
                    {18, 30, 20, 32},
                    {22, 30, 24, 32},
                    {24, 30, 26, 32},
                    {32, 30, 34, 32},
                    {34, 30, 36, 32},
                    {0, 32, 2, 34},
                    {28, 32, 30, 36},
                    {32, 32, 34, 36},
                    {0, 34, 4, 36},
                    {30, 34, 32, 36},
                    {34, 34, 36, 36}
            },
            {
                    {4, 20, 6, 24},
                    {6, 20, 8, 24},
                    {8, 20, 10, 24},
                    {10, 20, 12, 24},
                    {4, 24, 6, 28},
                    {6, 24, 8, 28},
                    {8, 24, 10, 28},
                    {10, 24, 12, 28},
                    {4, 28, 6, 32},
                    {6, 28, 8, 32},
                    {4, 32, 6, 36},
                    {6, 32, 8, 34},
                    {8, 32, 10, 34},
                    {10, 32, 12, 34},
                    {12, 32, 14, 34},
                    {14, 32, 16, 36},
                    {16, 32, 18, 36},
                    {18, 32, 20, 34},
                    {20, 32, 22, 36},
                    {22, 32, 24, 36},
                    {24, 32, 26, 36},
                    {26, 32, 28, 36},
                    {6, 34, 8, 36},
                    {8, 34, 10, 36},
                    {10, 34, 12, 36},
                    {12, 34, 14, 36},
                    {18, 34, 20, 36}
            },
            {
                    {24, 20, 26, 22},
                    {30, 22, 32, 24},
                    {28, 26, 30, 28},
                    {34, 28, 36, 30},
                    {8, 30, 10, 32},
                    {12, 30, 14, 32},
                    {14, 30, 16, 32},
                    {20, 30, 22, 32},
                    {28, 30, 30, 32},
                    {30, 30, 32, 32},
                    {2, 32, 4, 34},
                    {30, 32, 32, 34},
                    {34, 32, 36, 34}
            },
            {
                    {4, 0, 6, 4},
                    {6, 0, 8, 4},
                    {8, 0, 10, 4},
                    {10, 0, 12, 4},
                    {12, 0, 14, 4},
                    {14, 0, 16, 4},
                    {4, 4, 6, 8},
                    {6, 4, 8, 8},
                    {8, 4, 10, 8},
                    {10, 4, 12, 8},
                    {12, 4, 14, 8},
                    {14, 4, 16, 8},
                    {4, 8, 6, 12},
                    {6, 8, 8, 12},
                    {8, 8, 10, 12},
                    {10, 8, 12, 12},
                    {12, 8, 14, 12},
                    {14, 8, 16, 12},
                    {12, 12, 14, 16},
                    {14, 12, 16, 16}
            },
            {
                    {16, 0, 18, 4},
                    {18, 0, 20, 4},
                    {20, 0, 22, 4},
                    {22, 0, 24, 4},
                    {24, 0, 28, 4},
                    {28, 0, 30, 4},
                    {30, 0, 32, 4},
                    {32, 0, 34, 4},
                    {34, 0, 36, 4},
                    {16, 4, 18, 6},
                    {18, 4, 20, 6},
                    {20, 4, 22, 6},
                    {22, 4, 24, 6},
                    {24, 4, 26, 6},
                    {26, 4, 28, 8},
                    {28, 4, 30, 6},
                    {30, 4, 32, 6},
                    {32, 4, 34, 8},
                    {34, 4, 36, 8},
                    {16, 6, 18, 8},
                    {18, 6, 20, 8},
                    {20, 6, 22, 8},
                    {22, 6, 24, 8},
                    {24, 6, 26, 8},
                    {28, 6, 30, 8},
                    {30, 6, 32, 8},
                    {16, 8, 18, 12},
                    {18, 8, 20, 12},
                    {20, 8, 24, 12},
                    {24, 8, 26, 12},
                    {26, 8, 28, 12},
                    {28, 8, 30, 12},
                    {30, 8, 32, 12},
                    {32, 8, 34, 12},
                    {34, 8, 36, 12},
                    {16, 12, 18, 16},
                    {18, 12, 20, 16},
                    {20, 12, 24, 16},
                    {24, 12, 26, 16},
                    {26, 12, 28, 16},
                    {28, 12, 30, 16},
                    {30, 12, 32, 16},
                    {32, 12, 34, 16},
                    {34, 12, 36, 16},
                    {16, 16, 20, 20},
                    {20, 16, 22, 20},
                    {22, 16, 24, 18},
                    {24, 16, 28, 20},
                    {28, 16, 30, 20},
                    {30, 16, 32, 20},
                    {32, 16, 34, 20},
                    {34, 16, 36, 20},
                    {22, 18, 24, 20},
                    {32, 20, 34, 24},
                    {34, 20, 36, 24},
                    {32, 24, 34, 28},
                    {34, 24, 36, 28}
            },
            {
                    {0, 16, 2, 20},
                    {2, 16, 4, 20},
                    {4, 16, 6, 20},
                    {6, 16, 8, 20},
                    {8, 16, 10, 18},
                    {10, 16, 12, 18},
                    {12, 16, 14, 18},
                    {14, 16, 16, 18},
                    {8, 18, 10, 20},
                    {10, 18, 12, 20},
                    {12, 18, 14, 20},
                    {14, 18, 16, 20},
                    {0, 20, 2, 24},
                    {2, 20, 4, 24},
                    {0, 24, 2, 28},
                    {2, 24, 4, 28}
            },
            {
                    {0, 0, 2, 2},
                    {2, 0, 4, 4},
                    {0, 2, 2, 4},
                    {0, 4, 2, 6},
                    {2, 4, 4, 8},
                    {0, 6, 2, 8},
                    {0, 8, 2, 10},
                    {2, 8, 4, 12},
                    {0, 10, 2, 12},
                    {0, 12, 2, 14},
                    {2, 12, 4, 16},
                    {4, 12, 6, 16},
                    {6, 12, 8, 16},
                    {8, 12, 10, 16},
                    {10, 12, 12, 16},
                    {0, 14, 2, 16}
            }
        };
        private static final int[][] LOOKUP = new int[36][36];

        private DonutGoliaths() {
        }

        public static DonutGoliaths.Goliath at(double x, double z) {
            int u = (int)Math.floor((x + 225000.0) / 12500.0);
            int v = (int)Math.floor((z + 225000.0) / 12500.0);
            if (u >= 0 && v >= 0 && u < 36 && v < 36) {
                int found = LOOKUP[v][u];
                return found < 0 ? null : new DonutGoliaths.Goliath(found / 1000, found % 1000);
            } else {
                return null;
            }
        }

        public static int square(int u, int v) {
            return u >= 0 && v >= 0 && u < 36 && v < 36 ? LOOKUP[v][u] : -1;
        }

        static {
            for (int[] row : LOOKUP) {
                Arrays.fill(row, -1);
            }

            for (int region = 0; region < CELLS.length; region++) {
                for (int goliath = 0; goliath < CELLS[region].length; goliath++) {
                    int[] c = CELLS[region][goliath];

                    for (int v = c[1]; v < c[3]; v++) {
                        for (int u = c[0]; u < c[2]; u++) {
                            LOOKUP[v][u] = region * 1000 + goliath;
                        }
                    }
                }
            }
        }
        public record Goliath(int region, int index) {
            public String label() {
                return DonutGoliaths.REGIONS[this.region] + " " + (this.index + 1);
            }
        }
    }
}
