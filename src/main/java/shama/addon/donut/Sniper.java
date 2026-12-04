package shama.addon.donut;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import meteordevelopment.meteorclient.systems.modules.Module;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.OverlayMessageS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.text.TextColor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import shama.addon.util.Bridge.ModuleChat;
import shama.addon.donut.Donut.AuctionHouse;
import shama.addon.donut.Donut.Dialogs;
import shama.addon.donut.Donut.Gui;
import shama.addon.donut.Donut.MacroWorker;
import shama.addon.donut.Donut.Product;
import shama.addon.donut.Donut.ServerText;

/** The DonutSMP auction-house sniper from the old client: the bot that searches /ah, checks each listing against a price cap and buys, the target it matches against, and a one-call purchase used by travel++ to restock rockets and XP bottles. */
public final class Sniper {
    private Sniper() {
    }

    public static final class SniperBot {
        private static final Logger LOGGER = LoggerFactory.getLogger("Shama");
        private static final Pattern RATE_LIMIT = Pattern.compile("^you need to wait another ([\\d.]+) seconds?");
        private static final double MAX_WAIT_SECONDS = 30.0;
        private static final Pattern BOUGHT_COUNT = Pattern.compile("^(\\d{1,4})\\s*x?\\s+");
        private static final Pattern TIME = Pattern.compile("\\d+\\s*[dhms]\\b");
        private static final int LISTING_SLOTS = 45;
        private static final int DEFAULT_FILTER = 47;
        private static final int DEFAULT_REFRESH = 49;
        private static final long OPEN_TIMEOUT_MS = 10000L;
        private static final long CONTENT_TIMEOUT_MS = 3000L;
        private static final long SORT_TIMEOUT_MS = 3000L;
        private static final long SETTLE_MS = 150L;
        private static final long SETTLE_LIMIT_MS = 1500L;
        private static final int SETTLE_TICKS = 2;
        private static final long ANSWER_DEFAULT_MS = 1000L;
        private static final long ANSWER_MIN_MS = 700L;
        private static final long ANSWER_MAX_MS = 3000L;
        private static final long ANSWER_SLACK_MS = 300L;
        private static final double CONFIRM_PRICE_SLACK = 1.02;
        private static final long BUY_TIMEOUT_MS = 4000L;
        private static final long SCREEN_GRACE_MS = 400L;
        private static final long REOPEN_WAIT_MS = 1000L;
        private static final long LATE_PURCHASE_MS = 15000L;
        private static final long FAILED_SKIP_MS = 60000L;
        private static final long WRONG_SKIP_MS = 600000L;
        private static final long BOUGHT_SKIP_MS = 15000L;
        private static final long RECOVERY_MS = 2000L;
        private static final long POLL_MS = 2L;
        private static final int TIMER_SLACK_MINUTES = 2;
        private static final int STRIKES_TO_SKIP = 2;
        private static final int UNREADABLE_TO_STOP = 4;
        private static final int MAX_PAGES = 5;
        private static final long RESEARCH_MIN_MS = 2500L;
        private static final long MISS_NOTE_MS = 30000L;
        private static final SniperBot.Hit CLOSED = new SniperBot.Hit(-1, ItemStack.EMPTY, 0L, 0L, -1, "", "");
        private final Module module;
        private final Consumer<SniperBot> stopper;
        private final MacroWorker worker;
        private final Gui gui;
        private final SnipeTarget target;
        private final long refreshMs;
        private final long settleMs;
        private final long budget;
        private final boolean requireConfirm;
        private final int maxBuys;
        private final int wantItems;
        private final SniperBot.Sort sort;
        private final AuctionHouse ah;
        private final AuctionHouse.Stock stock;
        private final List<AuctionHouse.Stock> stocks;
        private final Map<String, Long> skip = new HashMap<>();
        private final Map<String, Integer> strikes = new HashMap<>();
        private volatile SniperBot.Purchase purchase;
        private volatile long goneAt;
        private volatile long poorAt;
        private volatile long ownAt;
        private volatile long holdUntil;
        private long handledAt;
        private SniperBot.Hit lastHit;
        private long lastClickAt;
        private long pageKey = Long.MIN_VALUE;
        private long pageChangedAt;
        private int pageChangedTick;
        private boolean refreshPending;
        private long refreshSentAt;
        private long answerMs;
        private long nextRefresh;
        private volatile boolean confirmPressed;
        private boolean instantWarned;
        private int unreadable;
        private int bought;
        private int unsold;
        private long spent;
        private int wrong;
        private long wrongSpent;
        private int boughtItems;
        private volatile boolean complete;
        private int pagesTurned;
        private int searches;
        private volatile String note = "";
        private volatile long noteAt;
        private long lastMissNote;
        private boolean sortWarned;

        public SniperBot(
            Module module,
            Consumer<SniperBot> stopper,
            MacroWorker worker,
            SnipeTarget target,
            long refreshMs,
            long settleMs,
            long budget,
            boolean requireConfirm,
            int maxBuys,
            long sellPrice,
            String ign
        ) {
            this(module, stopper, worker, target, refreshMs, settleMs, budget, requireConfirm, maxBuys, 0, sellPrice, ign);
        }

        public static SniperBot quota(Module module, Consumer<SniperBot> stopper, MacroWorker worker, SnipeTarget target, int wantItems, long refreshMs, long budget) {
            return new SniperBot(module, stopper, worker, target, refreshMs, 200L, budget, false, 0, Math.max(1, wantItems), 0L, "");
        }

        private SniperBot(
            Module module,
            Consumer<SniperBot> stopper,
            MacroWorker worker,
            SnipeTarget target,
            long refreshMs,
            long settleMs,
            long budget,
            boolean requireConfirm,
            int maxBuys,
            int wantItems,
            long sellPrice,
            String ign
        ) {
            this.module = module;
            this.stopper = stopper;
            this.worker = worker;
            this.gui = new Gui(worker);
            this.target = target;
            this.refreshMs = refreshMs;
            this.settleMs = settleMs;
            this.budget = budget;
            this.requireConfirm = requireConfirm;
            this.maxBuys = maxBuys;
            this.wantItems = wantItems;
            this.sort = wantItems > 0 ? SniperBot.Sort.LOWEST : SniperBot.Sort.RECENT;
            if (sellPrice > 0L) {
                this.ah = new AuctionHouse(module, worker, new AuctionHouse.Config(0L, 60000L, 20000L, 1, 1000, 0L, 3.0, 20.0, 36, 15000L), ign);
                this.stock = new AuctionHouse.Stock(target.product(sellPrice), true);
                this.stocks = List.of(this.stock);
            } else {
                this.ah = null;
                this.stock = null;
                this.stocks = List.of();
            }
        }

        private void say(ModuleChat.Body body) {
            ModuleChat.send(this.module, body);
        }

        public boolean complete() {
            return this.complete;
        }

        public int boughtItems() {
            return this.boughtItems;
        }

        public long spent() {
            return this.spent + this.wrongSpent;
        }

        public void run() {
            if (this.wantItems > 0) {
                this.say(
                    ModuleChat.body()
                        .text("Buying ")
                        .value(this.wantItems)
                        .text("x ")
                        .name(this.target.describe())
                        .text(", at most $")
                        .value(ServerText.shortMoney(this.target.maxPrice))
                        .text(" per listing")
                        .text(this.budget > 0L ? ", spending at most $" + ServerText.shortMoney(this.budget) : "")
                        .text(".")
                );
            } else {
                this.say(
                    ModuleChat.body()
                        .text("Sniping ")
                        .name(this.target.describe())
                        .text(" under $")
                        .value(ServerText.shortMoney(this.target.maxPrice))
                        .text(this.target.minMinutes > 0 ? " with " + formatMinutes(this.target.minMinutes) + "+ left" : "")
                        .text(this.stock != null ? ", selling at $" + ServerText.shortMoney(this.stock.price) : "")
                        .text(this.budget > 0L ? ", spending at most $" + ServerText.shortMoney(this.budget) : "")
                        .text(".")
                );
            }

            while (true) {
                this.worker.check();

                try {
                    if (!this.worker.call(() -> Gui.mc().player != null && Gui.mc().getNetworkHandler() != null)) {
                        this.worker.sleep(2000L);
                    } else {
                        if (this.stock != null && this.unsold > 0) {
                            this.sellStock();
                        }

                        this.snipe();
                    }
                } catch (MacroWorker.Cancelled var3) {
                    throw var3;
                } catch (RuntimeException var4) {
                    String reason = var4.getMessage() == null ? var4.getClass().getSimpleName() : var4.getMessage();
                    this.say(ModuleChat.body().warn(reason).text(", trying again."));
                    this.worker.check();
                    this.gui.closeAll();
                    this.worker.sleep(2000L);
                }
            }
        }

        private void snipe() {
            this.openAuction();
            this.ensureSort();
            this.pageKey = Long.MIN_VALUE;
            this.refreshPending = false;
            this.pagesTurned = 0;
            this.nextRefresh = System.currentTimeMillis() + (this.wantItems > 0 ? Math.max(this.refreshMs, 2500L) : this.refreshMs);

            while (true) {
                this.worker.check();
                SniperBot.Purchase late = this.purchase;
                if (late != null && late.at() > this.handledAt) {
                    if (this.lastHit != null && late.at() - this.lastClickAt <= 15000L) {
                        if (this.bought(this.lastHit, late)) {
                            return;
                        }
                        continue;
                    }

                    this.handledAt = late.at();
                }

                if (this.wantItems > 0 && this.worker.call(() -> freeSlots(Gui.player()) == 0)) {
                    this.finish(
                        ModuleChat.body().warn("Inventory full").text(" after buying ").value(this.boughtItems).text("x ").name(this.target.describe()).text(".")
                    );
                }

                long mark = System.currentTimeMillis();
                SniperBot.Hit hit = this.worker.call(this::pageTick);
                if (hit == CLOSED) {
                    return;
                }

                if (hit != null) {
                    this.lastHit = hit;
                    this.lastClickAt = mark;
                    if (this.handleBuy(hit, mark)) {
                        return;
                    }

                    this.pageKey = Long.MIN_VALUE;
                    this.nextRefresh = System.currentTimeMillis() + this.refreshMs;
                } else {
                    this.worker.sleep(2L);
                }
            }
        }

        private void openAuction() {
            this.gui.closeAll();
            long wait = this.holdUntil - System.currentTimeMillis();
            if (wait > 0L) {
                this.worker.sleep(wait);
            }

            long sentAt = System.currentTimeMillis();
            this.gui.command("ah " + this.target.search);
            if (!this.worker.waitFor(SniperBot::auctionOpenNow, 10000L)) {
                String screen = this.worker
                    .call(
                        () -> Gui.mc().currentScreen == null
                            ? "no screen"
                            : Gui.mc().currentScreen.getClass().getSimpleName() + " '" + ServerText.normalize(Gui.mc().currentScreen.getTitle()) + "'"
                    );
                String said = this.noteAt >= sentAt ? this.note : "";
                LOGGER.info("[Shama] AH did not open for '/ah {}': {}, server said '{}'", new Object[]{this.target.search, screen, said});
                throw new AuctionHouse.Problem("The AH did not open" + (said.isEmpty() ? "" : " (server: " + said + ")"));
            } else {
                this.worker.waitFor(() -> {
                    if (!auctionOpenNow()) {
                        return true;
                    } else {
                        List<ItemStack> stacks = Gui.containerNow();
                        return refreshSlot(stacks) >= 0 || filterSlot(stacks) >= 0;
                    }
                }, 3000L);
                this.settle();
            }
        }

        private void settle() {
            long end = System.currentTimeMillis() + 1500L;
            int last = this.worker.call(SniperBot::stateNow);
            long stableSince = System.currentTimeMillis();

            while (System.currentTimeMillis() < end) {
                this.worker.sleep(25L);
                int state = this.worker.call(SniperBot::stateNow);
                long now = System.currentTimeMillis();
                if (state != last) {
                    last = state;
                    stableSince = now;
                } else if (now - stableSince >= 150L) {
                    return;
                }
            }
        }

        private static int stateNow() {
            ClientPlayerEntity player = Gui.mc().player;
            return player == null ? -1 : player.currentScreenHandler.getRevision();
        }

        private static boolean auctionOpenNow() {
            if (!Gui.containerOpenNow()) {
                return false;
            } else {
                String title = ServerText.normalize(Gui.mc().currentScreen.getTitle());
                return title.contains("order") ? false : title.contains("auction") || refreshSlot(Gui.containerNow()) >= 0;
            }
        }

        private void ensureSort() {
            for (int attempt = 0; attempt < 5; attempt++) {
                int[] state = this.worker.call(() -> {
                    List<ItemStack> stacks = Gui.containerNow();
                    int slot = filterSlot(stacks);
                    return new int[]{slot, slot < 0 ? SniperBot.Sort.UNKNOWN.ordinal() : selectedSort(stacks.get(slot)).ordinal()};
                });
                if (state[0] < 0) {
                    if (!this.sortWarned) {
                        this.say(ModuleChat.body().warn("No Filter button found").text(", sniping with the current sorting."));
                    }

                    this.sortWarned = true;
                    return;
                }

                SniperBot.Sort sort = SniperBot.Sort.values()[state[1]];
                if (sort == this.sort) {
                    return;
                }

                if (sort == SniperBot.Sort.UNKNOWN && attempt > 0) {
                    if (!this.sortWarned) {
                        this.say(
                            ModuleChat.body()
                                .warn("Could not read the Filter")
                                .text(", make sure it is on " + (this.sort == SniperBot.Sort.LOWEST ? "Lowest Price." : "Recently Listed."))
                        );
                    }

                    this.sortWarned = true;
                    return;
                }

                String before = this.gui.fingerprint();
                this.gui.click(state[0], 0, SlotActionType.PICKUP);
                if (sort == SniperBot.Sort.UNKNOWN) {
                    this.gui.waitChange(before, 3000L);
                } else {
                    this.worker.waitFor(() -> {
                        SniperBot.Sort now = sortNow();
                        return now != SniperBot.Sort.UNKNOWN && now != sort;
                    }, 3000L);
                }

                this.settle();
            }
        }

        private static SniperBot.Sort sortNow() {
            ClientPlayerEntity player = Gui.mc().player;
            if (player != null && auctionOpenNow() && player.currentScreenHandler.getCursorStack().isEmpty()) {
                List<ItemStack> stacks = Gui.containerNow();
                int slot = filterSlot(stacks);
                return slot < 0 ? SniperBot.Sort.UNKNOWN : selectedSort(stacks.get(slot));
            } else {
                return SniperBot.Sort.UNKNOWN;
            }
        }

        private static int filterSlot(List<ItemStack> stacks) {
            for (int i = 45; i < stacks.size(); i++) {
                ItemStack stack = stacks.get(i);
                if (!stack.isEmpty() && (stack.isOf(Items.HOPPER) || Gui.nameOf(stack).contains("filter"))) {
                    return i;
                }
            }

            return stacks.size() > 47 && !stacks.get(47).isEmpty() ? 47 : -1;
        }

        private static int refreshSlot(List<ItemStack> stacks) {
            for (int i = 45; i < stacks.size(); i++) {
                ItemStack stack = stacks.get(i);
                if (!stack.isEmpty() && stack.isOf(Items.ANVIL)) {
                    return i;
                }
            }

            return stacks.size() > 49 && stacks.get(49).isOf(Items.ANVIL) ? 49 : -1;
        }

        public static SniperBot.Sort selectedSort(ItemStack filter) {
            List<SniperBot.Sort> options = new ArrayList<>();
            List<Integer> colors = new ArrayList<>();

            for (Text line : filter.getOrDefault(DataComponentTypes.LORE, LoreComponent.DEFAULT).comp_2400()) {
                String text = ServerText.normalize(Dialogs.visibleText(line));
                SniperBot.Sort option = text.contains("recent")
                    ? SniperBot.Sort.RECENT
                    : (text.contains("lowest") ? SniperBot.Sort.LOWEST : (text.contains("highest") ? SniperBot.Sort.HIGHEST : SniperBot.Sort.UNKNOWN));
                if (option != SniperBot.Sort.UNKNOWN) {
                    options.add(option);
                    colors.add(color(line));
                }
            }

            if (options.size() < 2) {
                return SniperBot.Sort.UNKNOWN;
            } else {
                for (int i = 0; i < options.size(); i++) {
                    boolean unique = true;
                    boolean othersAgree = true;
                    int other = -2;

                    for (int j = 0; j < options.size(); j++) {
                        if (j != i) {
                            if (colors.get(j).equals(colors.get(i))) {
                                unique = false;
                            }

                            if (other == -2) {
                                other = colors.get(j);
                            } else if (other != colors.get(j)) {
                                othersAgree = false;
                            }
                        }
                    }

                    if (unique && othersAgree) {
                        return options.get(i);
                    }
                }

                int best = -1;
                SniperBot.Sort pick = SniperBot.Sort.UNKNOWN;

                for (int i = 0; i < options.size(); i++) {
                    int rgb = colors.get(i);
                    int brightness = (rgb >> 16 & 0xFF) + (rgb >> 8 & 0xFF) + (rgb & 0xFF);
                    if (brightness > best) {
                        best = brightness;
                        pick = options.get(i);
                    } else if (brightness == best) {
                        pick = SniperBot.Sort.UNKNOWN;
                    }
                }

                return pick;
            }
        }

        private static int color(Text line) {
            int[] value = new int[]{-1};
            line.visit((style, text) -> {
                if (value[0] < 0 && !text.isBlank() && !text.trim().equals("•") && !text.trim().equals("▪")) {
                    TextColor color = style.getColor();
                    value[0] = color == null ? 11141290 : color.getRgb();
                    return Optional.empty();
                } else {
                    return Optional.empty();
                }
            }, Style.EMPTY);
            return value[0];
        }

        private SniperBot.Hit pageTick() {
            ClientPlayerEntity player = Gui.mc().player;
            if (player != null && auctionOpenNow()) {
                long now = System.currentTimeMillis();
                long key = (long)player.currentScreenHandler.syncId << 32 | player.currentScreenHandler.getRevision() & 4294967295L;
                if (key != this.pageKey) {
                    this.pageKey = key;
                    this.pageChangedAt = now;
                    this.pageChangedTick = player.age;
                    if (this.refreshPending) {
                        this.refreshPending = false;
                        this.learnAnswer(now - this.refreshSentAt);
                    }

                    return null;
                } else {
                    if (this.refreshPending) {
                        if (now - this.refreshSentAt < this.answerTimeout(player)) {
                            return null;
                        }

                        this.refreshPending = false;
                    }

                    if (now - this.pageChangedAt < this.settleMs || player.age - this.pageChangedTick < 2) {
                        return null;
                    } else if (!player.currentScreenHandler.getCursorStack().isEmpty()) {
                        return null;
                    } else {
                        String title = ServerText.normalize(Gui.mc().currentScreen.getTitle());
                        if (this.wantItems <= 0 && title.contains("(page") && !title.contains("(page 1)")) {
                            return null;
                        } else {
                            this.skip.values().removeIf(until -> until < now);
                            List<ItemStack> stacks = Gui.containerNow();
                            int pick = -1;
                            double pickUnit = Double.MAX_VALUE;

                            for (int i = 0; i < 45 && i < stacks.size(); i++) {
                                ItemStack stack = stacks.get(i);
                                if (!stack.isEmpty() && this.target.matches(stack)) {
                                    double total = ServerText.askingPrice(stack);
                                    if (!(total <= 0.0)) {
                                        long unit = Math.round(total / Math.max(1, stack.getCount()));
                                        if ((this.wantItems > 0 ? Math.round(total) : unit) <= this.target.maxPrice
                                            && (this.budget <= 0L || this.spent + this.wrongSpent + Math.round(total) <= this.budget)) {
                                            String fingerprint = fingerprint(stack, total);
                                            if (!this.skip.containsKey(fingerprint)) {
                                                if (this.wantItems <= 0) {
                                                    return this.click(player, i, stack, total, unit, fingerprint);
                                                }

                                                double each = total / Math.max(1, stack.getCount());
                                                if (room(player, stack) >= stack.getCount() && each < pickUnit) {
                                                    pick = i;
                                                    pickUnit = each;
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (pick >= 0) {
                                ItemStack stack = stacks.get(pick);
                                double total = ServerText.askingPrice(stack);
                                return this.click(player, pick, stack, total, Math.round(total / Math.max(1, stack.getCount())), fingerprint(stack, total));
                            } else if (this.wantItems > 0) {
                                int next = nextPageSlot(stacks);
                                if (next >= 0 && this.pagesTurned < 5) {
                                    this.pagesTurned++;
                                    Gui.mc().interactionManager.clickSlot(player.currentScreenHandler.syncId, next, 0, SlotActionType.PICKUP, player);
                                    this.refreshPending = true;
                                    this.refreshSentAt = now;
                                    return null;
                                } else if (now < this.nextRefresh) {
                                    return null;
                                } else {
                                    this.noteMiss(title, stacks, now);
                                    return CLOSED;
                                }
                            } else {
                                if (now >= this.nextRefresh) {
                                    int slot = refreshSlot(stacks);
                                    if (slot >= 0) {
                                        Gui.mc().interactionManager.clickSlot(player.currentScreenHandler.syncId, slot, 0, SlotActionType.PICKUP, player);
                                        this.refreshPending = true;
                                        this.refreshSentAt = now;
                                    }

                                    this.nextRefresh = now + this.refreshMs;
                                }

                                return null;
                            }
                        }
                    }
                }
            } else {
                return CLOSED;
            }
        }

        private static int nextPageSlot(List<ItemStack> stacks) {
            for (int i = 45; i < stacks.size(); i++) {
                ItemStack stack = stacks.get(i);
                if (!stack.isEmpty()) {
                    String name = Gui.nameOf(stack);
                    if (!name.contains("prev") && !name.contains("back") && (name.contains("next") || stack.isOf(Items.ARROW) && name.contains("page"))) {
                        return i;
                    }
                }
            }

            return -1;
        }

        private void noteMiss(String title, List<ItemStack> stacks, long now) {
            this.searches++;
            if (now - this.lastMissNote >= 30000L) {
                this.lastMissNote = now;
                int listed = 0;

                for (int i = 0; i < 45 && i < stacks.size(); i++) {
                    if (!stacks.get(i).isEmpty()) {
                        listed++;
                    }
                }

                this.say(
                    ModuleChat.body()
                        .text("No ")
                        .name(this.target.describe())
                        .text(" for $")
                        .value(ServerText.shortMoney(this.target.maxPrice))
                        .text(" or less on ")
                        .value("/ah " + this.target.search)
                        .text(" yet (" + listed + " other listings), searching again.")
                );
                LOGGER.info(
                    "[Shama] AH purchase found no {} on '{}' after {} searches:{}", new Object[]{this.target.describe(), title, this.searches, describe(stacks)}
                );
            }
        }

        private SniperBot.Hit click(ClientPlayerEntity player, int slot, ItemStack stack, double total, long unit, String fingerprint) {
            this.confirmPressed = false;
            Gui.mc().interactionManager.clickSlot(player.currentScreenHandler.syncId, slot, 0, SlotActionType.PICKUP, player);
            return new SniperBot.Hit(
                slot, stack, Math.round(total), unit, this.target.timed() ? SnipeTarget.minutesLeft(stack) : -1, fingerprint, stack.getName().getString()
            );
        }

        private static int freeSlots(ClientPlayerEntity player) {
            int free = 0;

            for (int i = 0; i < 36; i++) {
                if (player.getInventory().getStack(i).isEmpty()) {
                    free++;
                }
            }

            return free;
        }

        private static int room(ClientPlayerEntity player, ItemStack listing) {
            int room = 0;

            for (int i = 0; i < 36; i++) {
                ItemStack held = player.getInventory().getStack(i);
                if (held.isEmpty()) {
                    room += listing.getMaxCount();
                } else if (ItemStack.areItemsAndComponentsEqual(held, listing)) {
                    room += Math.max(0, held.getMaxCount() - held.getCount());
                }
            }

            return room;
        }

        private void learnAnswer(long sample) {
            if (sample > 0L && sample <= 3000L) {
                this.answerMs = this.answerMs <= 0L ? sample : (this.answerMs * 3L + sample) / 4L;
            }
        }

        private long answerTimeout(ClientPlayerEntity player) {
            long base = this.answerMs > 0L ? this.answerMs * 3L : 1000L;
            PlayerListEntry info = Gui.mc().getNetworkHandler() == null ? null : Gui.mc().getNetworkHandler().getPlayerListEntry(player.getUuid());
            if (info != null) {
                base = Math.max(base, info.getLatency() * 2L);
            }

            return Math.clamp(base + 300L, 700L, 3000L);
        }

        private static String fingerprint(ItemStack stack, double total) {
            StringBuilder text = new StringBuilder();
            text.append(Registries.ITEM.getId(stack.getItem()))
                .append('|')
                .append(stack.getCount())
                .append('|')
                .append(ServerText.key(stack.getName().getString()))
                .append('|')
                .append(Math.round(total))
                .append('|')
                .append(stack.getDamage())
                .append('|')
                .append(EnchantmentHelper.getEnchantments(stack));

            for (String line : ServerText.lore(stack)) {
                String clean = ServerText.normalize(line);
                if (!TIME.matcher(clean).find()) {
                    text.append('|').append(clean);
                }
            }

            return text.toString();
        }

        private boolean handleBuy(SniperBot.Hit hit, long mark) {
            Object[] pressedDialog = new Object[]{null};
            int[] pressedChest = new int[]{-1};
            long[] seen = new long[]{0L, Long.MIN_VALUE};
            boolean[] verified = new boolean[]{false};
            SniperBot.Problem[] problem = new SniperBot.Problem[]{null};
            long end = System.currentTimeMillis() + 4000L;

            while (System.currentTimeMillis() < end) {
                SniperBot.Purchase done = this.purchase;
                if (done != null && done.at() >= mark && done.at() > this.handledAt) {
                    return this.bought(hit, done);
                }

                if (this.poorAt >= mark) {
                    this.say(
                        ModuleChat.body()
                            .danger("Not enough money")
                            .text(" for ")
                            .name(hit.name())
                            .text(" at $")
                            .value(ServerText.shortMoney(hit.total()))
                            .text(", stopping.")
                    );
                    this.stopper.accept(this);
                    throw new MacroWorker.Cancelled();
                }

                if (this.goneAt >= mark || this.ownAt >= mark) {
                    this.skip.put(hit.fingerprint(), System.currentTimeMillis() + 60000L);
                    return false;
                }

                SniperBot.Step step = this.worker.call(() -> this.confirmStep(hit, pressedDialog, pressedChest, seen, verified, problem));
                if (step == SniperBot.Step.WRONG) {
                    if (this.strikes.merge(hit.fingerprint(), 1, Integer::sum) >= 2) {
                        this.skip.put(hit.fingerprint(), System.currentTimeMillis() + 600000L);
                    }

                    this.say(ModuleChat.body().warn("Did not buy").text(" ").name(hit.name()).text(": " + problem[0].reason() + "."));
                    if (problem[0].fatal()) {
                        this.unreadable = 0;
                    } else if (++this.unreadable >= 4) {
                        this.say(
                            ModuleChat.body()
                                .danger("The purchase menu could not be checked")
                                .text(
                                    " "
                                        + this.unreadable
                                        + " times in a row, so AH Sniper stopped without buying. Send a screenshot of the menu to the Shama team."
                                )
                        );
                        this.stopper.accept(this);
                        throw new MacroWorker.Cancelled();
                    }

                    return !this.worker.waitFor(SniperBot::auctionOpenNow, 1000L);
                }

                if (step == SniperBot.Step.PRESSED) {
                    end = Math.max(end, System.currentTimeMillis() + 4000L);
                }

                this.worker.sleep(2L);
            }

            this.skip.put(hit.fingerprint(), System.currentTimeMillis() + 60000L);
            return !this.worker.call(SniperBot::auctionOpenNow);
        }

        private SniperBot.Step confirmStep(
            SniperBot.Hit hit, Object[] pressedDialog, int[] pressedChest, long[] seen, boolean[] verified, SniperBot.Problem[] problem
        ) {
            ClientPlayerEntity player = Gui.mc().player;
            if (player == null) {
                return SniperBot.Step.WAIT;
            } else {
                Dialogs.View view = Dialogs.current(Gui.mc());
                if (view != null) {
                    if (view.dialog() == pressedDialog[0]) {
                        return SniperBot.Step.WAIT;
                    } else if (!view.titled("buy") && !view.titled("sure") && !view.titled("purchase") && !view.titled("confirm")) {
                        return SniperBot.Step.WAIT;
                    } else {
                        Dialogs.Button yes = view.labelled("yes", "confirm", "buy");
                        if (yes == null) {
                            return SniperBot.Step.WAIT;
                        } else {
                            SniperBot.Problem wrong = this.dialogProblem(view, hit, verified[0]);
                            if (wrong != null) {
                                LOGGER.info(
                                    "[Shama] AH Sniper cancelled a purchase dialog ({}): {} body={} items={}",
                                    new Object[]{wrong.reason(), view.describe(), view.body(), describe(view.items())}
                                );
                                Dialogs.close(Gui.mc());
                                problem[0] = wrong;
                                return SniperBot.Step.WRONG;
                            } else if (!Dialogs.press(Gui.mc(), view, yes, Map.of())) {
                                return SniperBot.Step.WAIT;
                            } else {
                                pressedDialog[0] = view.dialog();
                                verified[0] = true;
                                this.confirmPressed = true;
                                return SniperBot.Step.PRESSED;
                            }
                        }
                    }
                } else if (Gui.containerOpenNow() && !auctionOpenNow()) {
                    int sync = player.currentScreenHandler.syncId;
                    if (sync == pressedChest[0]) {
                        return SniperBot.Step.WAIT;
                    } else {
                        List<ItemStack> stacks = Gui.containerNow();
                        int confirm = confirmSlot(stacks, hit);
                        if (confirm < 0) {
                            return SniperBot.Step.WAIT;
                        } else {
                            long now = System.currentTimeMillis();
                            if (seen[1] != sync) {
                                seen[0] = now;
                                seen[1] = sync;
                            }

                            SniperBot.Problem wrong = this.chestProblem(stacks, confirm, hit, verified[0]);
                            if (wrong != null) {
                                if (!wrong.fatal() && now - seen[0] < 400L) {
                                    return SniperBot.Step.WAIT;
                                } else {
                                    LOGGER.info(
                                        "[Shama] AH Sniper cancelled a purchase menu ({}): '{}' {}",
                                        new Object[]{wrong.reason(), ServerText.normalize(Gui.mc().currentScreen.getTitle()), describe(stacks)}
                                    );
                                    player.closeHandledScreen();
                                    problem[0] = wrong;
                                    return SniperBot.Step.WRONG;
                                }
                            } else {
                                Gui.mc().interactionManager.clickSlot(sync, confirm, 0, SlotActionType.PICKUP, player);
                                pressedChest[0] = sync;
                                verified[0] = true;
                                this.confirmPressed = true;
                                return SniperBot.Step.PRESSED;
                            }
                        }
                    }
                } else {
                    return SniperBot.Step.WAIT;
                }
            }
        }

        private static int confirmSlot(List<ItemStack> stacks, SniperBot.Hit hit) {
            int fallback = -1;

            for (int i = 0; i < stacks.size(); i++) {
                ItemStack stack = stacks.get(i);
                if (!stack.isEmpty() && !stack.isOf(hit.stack().getItem()) && Registries.ITEM.getId(stack.getItem()).getPath().contains("lime")) {
                    String name = Gui.nameOf(stack);
                    if (name.contains("confirm") || name.contains("buy") || name.contains("purchase") || name.contains("yes")) {
                        return i;
                    }

                    if (fallback < 0) {
                        fallback = i;
                    }
                }
            }

            return fallback;
        }

        private SniperBot.Problem chestProblem(List<ItemStack> stacks, int confirm, SniperBot.Hit hit, boolean verified) {
            boolean shown = false;
            double price = -1.0;

            for (int i = 0; i < stacks.size(); i++) {
                ItemStack stack = stacks.get(i);
                if (!stack.isEmpty()) {
                    double asked = ServerText.askingPrice(textOf(stack));
                    if (asked > price) {
                        price = asked;
                    }

                    if (i != confirm) {
                        if (this.sameListing(stack, hit)) {
                            shown = true;
                        } else if (!decoration(stack) && asked > 0.0) {
                            return new SniperBot.Problem("the menu was for " + stack.getName().getString(), true);
                        }
                    }
                }
            }

            return this.verdict(shown, price, hit, verified);
        }

        private SniperBot.Problem dialogProblem(Dialogs.View view, SniperBot.Hit hit, boolean verified) {
            List<String> text = new ArrayList<>();
            text.add(view.title());
            text.addAll(view.body());

            for (Dialogs.Button button : view.buttons()) {
                text.add(button.label());
            }

            double price = ServerText.askingPrice(text);
            boolean shown = false;

            for (ItemStack item : view.items()) {
                if (!item.isEmpty()) {
                    double asked = ServerText.askingPrice(textOf(item));
                    if (asked > price) {
                        price = asked;
                    }

                    if (this.sameListing(item, hit)) {
                        shown = true;
                    } else if (!decoration(item)) {
                        return new SniperBot.Problem("the menu was for " + item.getName().getString(), true);
                    }
                }
            }

            if (!shown && view.items().isEmpty()) {
                String want = ServerText.key(hit.name());
                shown = !want.isEmpty() && ServerText.key(String.join(" ", text)).contains(want);
            }

            return this.verdict(shown, price, hit, verified);
        }

        private SniperBot.Problem verdict(boolean shown, double price, SniperBot.Hit hit, boolean verified) {
            if (price > this.limit(hit)) {
                return new SniperBot.Problem("the menu asked $" + ServerText.shortMoney(price), true);
            } else if (verified) {
                return null;
            } else if (!shown) {
                return new SniperBot.Problem("the menu did not show this listing", false);
            } else {
                return price <= 0.0 ? new SniperBot.Problem("the menu did not show the price", false) : null;
            }
        }

        private double limit(SniperBot.Hit hit) {
            double max = this.wantItems > 0 ? this.target.maxPrice : (double)this.target.maxPrice * Math.max(1, hit.stack().getCount());
            return Math.min(max, hit.total() * 1.02 + 1.0);
        }

        private boolean sameListing(ItemStack shown, SniperBot.Hit hit) {
            ItemStack want = hit.stack();
            if (shown.isOf(want.getItem()) && shown.getCount() == want.getCount() && shown.getDamage() == want.getDamage()) {
                String wantName = ServerText.key(want.getName().getString());
                if (!ServerText.key(shown.getName().getString()).contains(wantName)) {
                    return false;
                } else if (!EnchantmentHelper.getEnchantments(shown).equals(EnchantmentHelper.getEnchantments(want))) {
                    return false;
                } else if (!this.target.sameKind(shown)) {
                    return false;
                } else if (hit.minutes() < 0) {
                    return true;
                } else {
                    int minutes = SnipeTarget.minutesLeft(shown);
                    return minutes >= 0 && Math.abs(minutes - hit.minutes()) <= 2;
                }
            } else {
                return false;
            }
        }

        private static boolean decoration(ItemStack stack) {
            String path = Registries.ITEM.getId(stack.getItem()).getPath();
            if (!path.contains("glass_pane")
                && !path.endsWith("stained_glass")
                && !path.equals("glass")
                && !path.equals("barrier")
                && !path.equals("structure_void")
                && !path.equals("light")
                && !path.endsWith("_head")
                && !path.endsWith("_skull")) {
                boolean colored = path.startsWith("lime_") || path.startsWith("green_") || path.startsWith("red_");
                if (!colored
                    || !path.endsWith("_dye")
                        && !path.endsWith("_wool")
                        && !path.endsWith("_concrete")
                        && !path.endsWith("_terracotta")
                        && !path.endsWith("_carpet")) {
                    String name = Gui.nameOf(stack);
                    return name.contains("confirm") || name.contains("cancel") || name.contains("go back") || name.contains("close");
                } else {
                    return true;
                }
            } else {
                return true;
            }
        }

        private static List<String> textOf(ItemStack stack) {
            List<String> out = new ArrayList<>();
            out.add(stack.getName().getString());
            out.addAll(ServerText.lore(stack));
            return out;
        }

        private static String describe(List<ItemStack> stacks) {
            StringBuilder text = new StringBuilder();

            for (int i = 0; i < stacks.size() && text.length() < 2000; i++) {
                ItemStack stack = stacks.get(i);
                if (!stack.isEmpty()) {
                    text.append(" [")
                        .append(i)
                        .append(' ')
                        .append(Registries.ITEM.getId(stack.getItem()).getPath())
                        .append(" x")
                        .append(stack.getCount())
                        .append(" '")
                        .append(stack.getName().getString())
                        .append('\'');

                    for (String line : ServerText.lore(stack)) {
                        text.append(" / ").append(line);
                    }

                    text.append(']');
                }
            }

            return text.toString();
        }

        private boolean bought(SniperBot.Hit hit, SniperBot.Purchase done) {
            this.handledAt = done.at();
            int count = Math.max(1, done.count());
            long total = done.total() > 0L ? done.total() : hit.total();
            boolean rightItem = done.name().isEmpty() || namesMatch(done.name(), hit.stack());
            boolean rightPrice = this.wantItems > 0 ? total <= this.target.maxPrice : total <= this.target.maxPrice * count;
            this.skip.put(hit.fingerprint(), System.currentTimeMillis() + 15000L);
            if (rightItem && rightPrice) {
                this.bought++;
                this.boughtItems += count;
                this.spent += total;
                this.unreadable = 0;
                this.unsold++;
                this.say(
                    ModuleChat.body()
                        .good(this.wantItems > 0 ? "Bought" : "Sniped")
                        .text(" ")
                        .name(hit.name())
                        .text(" for $")
                        .value(ServerText.shortMoney(total))
                        .text(" (")
                        .value(this.bought)
                        .text(this.bought == 1 ? " buy" : " buys")
                        .text(", $")
                        .value(ServerText.shortMoney(this.spent))
                        .text(" spent).")
                );
                if (!this.confirmPressed) {
                    if (this.requireConfirm) {
                        this.say(
                            ModuleChat.body()
                                .danger("Your AH buy confirm menu is off")
                                .text(
                                    ", so that click bought the listing right away. AH Sniper stopped because Only Buy With Confirm is on. Turn the buy confirm menu on in /settings."
                                )
                        );
                        this.stopper.accept(this);
                        throw new MacroWorker.Cancelled();
                    }

                    if (!this.instantWarned) {
                        this.instantWarned = true;
                        this.say(
                            ModuleChat.body()
                                .warn("Your AH buy confirm menu is off")
                                .text(
                                    ", so a click buys right away. AH Sniper only clicks once the page has been still for "
                                        + this.settleMs
                                        + "ms. Turn the confirm menu on in /settings to have every purchase checked before you pay."
                                )
                        );
                    }
                }

                if (this.wantItems > 0 && this.boughtItems >= this.wantItems) {
                    this.finish(
                        ModuleChat.body()
                            .text("Got ")
                            .value(this.boughtItems)
                            .text("x ")
                            .name(this.target.describe())
                            .text(" for $")
                            .value(ServerText.shortMoney(this.spent))
                            .text(".")
                    );
                }

                if (this.budget > 0L && this.spent + this.wrongSpent >= this.budget) {
                    if (this.stock != null) {
                        this.worker.sleep(300L);
                        this.sellStock();
                    }

                    this.say(
                        ModuleChat.body()
                            .text("Spent $")
                            .value(ServerText.shortMoney(this.spent + this.wrongSpent))
                            .text(" of your $")
                            .value(ServerText.shortMoney(this.budget))
                            .text(" limit, stopping.")
                    );
                    this.stopper.accept(this);
                    throw new MacroWorker.Cancelled();
                } else if (this.maxBuys > 0 && this.bought >= this.maxBuys) {
                    if (this.stock != null) {
                        this.worker.sleep(300L);
                        this.sellStock();
                    }

                    this.say(ModuleChat.body().text("Reached ").value(this.maxBuys).text(this.maxBuys == 1 ? " buy" : " buys").text(", stopping."));
                    this.stopper.accept(this);
                    throw new MacroWorker.Cancelled();
                } else if (this.stock != null) {
                    this.worker.sleep(300L);
                    this.sellStock();
                    return true;
                } else if (this.wantItems <= 0) {
                    return !this.worker.call(SniperBot::auctionOpenNow);
                } else {
                    this.gui.closeAll();
                    return true;
                }
            } else {
                this.wrong++;
                this.wrongSpent += total;
                LOGGER.warn(
                    "[Shama] AH Sniper bought {}x '{}' for {} while sniping '{}' under {}",
                    new Object[]{count, done.name(), total, hit.name(), this.target.maxPrice}
                );
                this.say(
                    ModuleChat.body()
                        .danger("Bought the wrong listing")
                        .text(": " + count + "x ")
                        .name(done.name().isEmpty() ? hit.name() : done.name())
                        .text(" for $")
                        .value(ServerText.shortMoney(total))
                        .text(". AH Sniper stopped to keep your money safe.")
                );
                this.stopper.accept(this);
                throw new MacroWorker.Cancelled();
            }
        }

        private void finish(ModuleChat.Body body) {
            this.complete = true;
            this.say(body);
            this.stopper.accept(this);
            throw new MacroWorker.Cancelled();
        }

        private static boolean namesMatch(String said, ItemStack stack) {
            String text = ServerText.key(said);
            if (text.isEmpty()) {
                return true;
            } else {
                String shown = ServerText.key(stack.getName().getString());
                String plain = ServerText.key(new ItemStack(stack.getItem()).getName().getString());
                String id = ServerText.key(Registries.ITEM.getId(stack.getItem()).getPath());
                return !shown.isEmpty() && (text.contains(shown) || shown.contains(text))
                    || !plain.isEmpty() && text.contains(plain)
                    || !id.isEmpty() && text.contains(id);
            }
        }

        private void sellStock() {
            int count = Math.min(this.unsold, this.ah.countInventory(this.stock.product));
            if (count > 0) {
                this.unsold = this.unsold - this.ah.listSome(this.stock, Math.min(count, 9), new int[]{0});
            }
        }

        public void onNote(String raw) {
            String line = ServerText.normalize(raw);
            if (!line.isEmpty()) {
                this.note = line.length() > 120 ? line.substring(0, 120) : line;
                this.noteAt = System.currentTimeMillis();
            }
        }

        public void onChat(String raw) {
            String line = ServerText.normalize(raw);
            if (!line.isEmpty()) {
                long now = System.currentTimeMillis();
                this.onNote(raw);
                Matcher wait = RATE_LIMIT.matcher(line);
                if (wait.find()) {
                    try {
                        this.holdUntil = now + (long)Math.ceil(Math.min(30.0, Double.parseDouble(wait.group(1))) * 1000.0) + 100L;
                    } catch (NumberFormatException var7) {
                    }
                }

                if (line.startsWith("you bought")) {
                    this.purchase = parsePurchase(line, now);
                }

                if (line.contains("already bought") || line.contains("no longer available") || line.contains("not available")) {
                    this.goneAt = now;
                }

                if (line.contains("enough money")) {
                    this.poorAt = now;
                }

                if (line.contains("your own")) {
                    this.ownAt = now;
                }

                if (this.ah != null) {
                    this.ah.onChat(line, this.stocks);
                }
            }
        }

        private static SniperBot.Purchase parsePurchase(String line, long now) {
            String rest = line.substring("you bought".length()).trim();
            int count = 1;
            Matcher amount = BOUGHT_COUNT.matcher(rest);
            if (amount.find()) {
                count = Math.max(1, Integer.parseInt(amount.group(1)));
                rest = rest.substring(amount.end());
            }

            int forAt = rest.lastIndexOf(" for ");
            String name = (forAt >= 0 ? rest.substring(0, forAt) : rest).trim();
            long total = -1L;
            if (forAt >= 0) {
                List<Double> money = ServerText.moneyAll(rest.substring(forAt + 5));
                if (!money.isEmpty()) {
                    total = Math.round(money.get(0));
                }
            }

            return new SniperBot.Purchase(now, count, name, total);
        }

        public String summary() {
            return "Sniped "
                + this.bought
                + (this.bought == 1 ? " item" : " items")
                + " for $"
                + ServerText.shortMoney(this.spent)
                + (
                    this.wrong > 0
                        ? ", plus " + this.wrong + " wrong " + (this.wrong == 1 ? "listing" : "listings") + " for $" + ServerText.shortMoney(this.wrongSpent)
                        : ""
                )
                + (this.stock != null ? ". " + AuctionHouse.summary(this.stocks) : ".");
        }

        private static String formatMinutes(int minutes) {
            return minutes % 60 == 0 ? minutes / 60 + "h" : minutes / 60 + "h " + minutes % 60 + "m";
        }
        private record Hit(int slot, ItemStack stack, long total, long unit, int minutes, String fingerprint, String name) {
        }
        private record Problem(String reason, boolean fatal) {
        }
        private record Purchase(long at, int count, String name, long total) {
        }
        public static enum Sort {
            UNKNOWN,
            LOWEST,
            HIGHEST,
            RECENT;
        }
        private static enum Step {
            WAIT,
            PRESSED,
            WRONG;
        }
    }

    public static final class SnipeTarget {
        private static final Pattern DURATION = Pattern.compile("(?<!\\d)(\\d{1,5})\\s*([dhms])");
        public final Item item;
        public final boolean shard;
        public final SnipeTarget.Preset preset;
        public final String displayName;
        public final String search;
        public final List<Product.Enchant> enchants;
        public final boolean exactEnchants;
        public final long maxPrice;
        public final int minMinutes;
        private final Predicate<ItemStack> filter;

        private SnipeTarget(
            Item item,
            boolean shard,
            SnipeTarget.Preset preset,
            String displayName,
            String search,
            List<Product.Enchant> enchants,
            boolean exactEnchants,
            long maxPrice,
            int minMinutes,
            Predicate<ItemStack> filter
        ) {
            this.item = item;
            this.shard = shard;
            this.preset = preset;
            this.displayName = displayName;
            this.search = search;
            this.enchants = enchants;
            this.exactEnchants = exactEnchants;
            this.maxPrice = maxPrice;
            this.minMinutes = minMinutes;
            this.filter = filter;
        }

        public static SnipeTarget matching(Item shown, String name, String search, Predicate<ItemStack> filter, long maxPrice) {
            return new SnipeTarget(shown, false, null, name, search, List.of(), false, maxPrice, 0, filter);
        }

        public static SnipeTarget parse(String rawItem, String rawEnchants, boolean exact, long maxPrice, int minMinutes) {
            List<Product.Enchant> enchants = Product.parseEnchants(rawEnchants);
            SnipeTarget.Preset preset = SnipeTarget.Preset.of(rawItem);
            if (preset != null) {
                return new SnipeTarget(preset.item, true, preset, preset.label, preset.search, enchants, exact, maxPrice, minMinutes, null);
            } else {
                String text = rawItem == null ? "" : rawItem.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
                if (text.startsWith("minecraft:")) {
                    text = text.substring("minecraft:".length());
                }

                boolean shard = text.startsWith("shard_");
                Item item = Product.resolveItem(shard ? "netherite_" + text.substring("shard_".length()) : text);
                if (item == null) {
                    return null;
                } else {
                    String name = shard ? "Shard " + capitalize(text.substring("shard_".length())) : new ItemStack(item).getName().getString();
                    return new SnipeTarget(item, shard, null, name, Product.searchText(item), enchants, exact, maxPrice, shard ? minMinutes : 0, null);
                }
            }
        }

        private static String capitalize(String path) {
            StringBuilder out = new StringBuilder();

            for (String word : path.split("_")) {
                if (!word.isEmpty()) {
                    if (out.length() > 0) {
                        out.append(' ');
                    }

                    out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
                }
            }

            return out.toString();
        }

        public boolean sameKind(ItemStack stack) {
            if (this.filter != null) {
                return !stack.isEmpty() && this.filter.test(stack);
            } else if (!stack.isEmpty() && stack.isOf(this.item)) {
                String name = ServerText.key(stack.getName().getString());
                if (this.preset != null) {
                    if (!name.contains(this.preset.keyword)) {
                        return false;
                    }

                    if (!this.preset.exclude.isEmpty() && name.contains(this.preset.exclude)) {
                        return false;
                    }
                } else if (name.contains("shard") != this.shard) {
                    return false;
                }

                return this.enchants.isEmpty() || Product.enchantsMatch(stack, this.enchants, this.exactEnchants);
            } else {
                return false;
            }
        }

        public boolean timed() {
            return this.preset != null || this.shard;
        }

        public boolean matches(ItemStack stack) {
            if (!this.sameKind(stack)) {
                return false;
            } else {
                return this.preset != null ? minutesLeft(stack) >= Math.max(0, this.minMinutes) : this.minMinutes <= 0 || minutesLeft(stack) >= this.minMinutes;
            }
        }

        public static int minutesLeft(ItemStack stack) {
            List<String> lines = new ArrayList<>();

            for (String line : ServerText.lore(stack)) {
                lines.add(ServerText.normalize(line));
            }

            List<Integer> listing = new ArrayList<>();

            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).contains("$") || lines.get(i).contains("seller")) {
                    listing.add(i);
                }
            }

            int best = -1;
            int bestGap = -1;
            int timers = 0;

            for (int ix = 0; ix < lines.size(); ix++) {
                String line = lines.get(ix);
                boolean destruct = line.contains("destruct");
                if (destruct || line.contains("expire")) {
                    int minutes = duration(line);
                    if (minutes >= 0) {
                        if (destruct) {
                            return minutes;
                        }

                        timers++;
                        int gap = Integer.MAX_VALUE;

                        for (int index : listing) {
                            gap = Math.min(gap, Math.abs(index - ix));
                        }

                        if (gap > bestGap) {
                            bestGap = gap;
                            best = minutes;
                        }
                    }
                }
            }

            if (best < 0) {
                return -1;
            } else {
                return !listing.isEmpty() && timers < 2 && bestGap < 2 ? -1 : best;
            }
        }

        private static int duration(String line) {
            Matcher matcher = DURATION.matcher(line);
            int minutes = 0;
            boolean found = false;

            while (matcher.find()) {
                found = true;
                int value = Integer.parseInt(matcher.group(1));
                String var5 = matcher.group(2);
                switch (var5) {
                    case "d":
                        minutes += value * 1440;
                        break;
                    case "h":
                        minutes += value * 60;
                        break;
                    case "m":
                        minutes += value;
                }
            }

            return found ? minutes : -1;
        }

        public Product product(long sellPrice) {
            return new Product(
                this.item,
                Registries.ITEM.getId(this.item).getPath(),
                this.search,
                this.displayName,
                sellPrice,
                this.enchants,
                false,
                1,
                false,
                1L,
                1L,
                0L,
                this::sameKind
            );
        }

        public String describe() {
            StringBuilder text = new StringBuilder(this.displayName);
            if (!this.enchants.isEmpty()) {
                StringBuilder names = new StringBuilder();

                for (Product.Enchant enchant : this.enchants) {
                    if (names.length() > 0) {
                        names.append(", ");
                    }

                    names.append(enchant.label());
                }

                text.append(" (").append(this.exactEnchants ? "exactly " : "at least ").append((CharSequence)names).append(')');
            }

            return text.toString();
        }
        public static enum Preset {
            SELL_AXE("sell_axe", "Sell Axe", Items.NETHERITE_AXE, "sell axe", "sell", ""),
            DRILL("drill", "Drill", Items.NETHERITE_PICKAXE, "drill", "drill", ""),
            SHARD_AXE("shard_axe", "Shard Axe", Items.NETHERITE_AXE, "shard axe", "shard", "sell");

            public final String value;
            public final String label;
            public final Item item;
            public final String search;
            public final String keyword;
            public final String exclude;

            private Preset(String value, String label, Item item, String search, String keyword, String exclude) {
                this.value = value;
                this.label = label;
                this.item = item;
                this.search = search;
                this.keyword = keyword;
                this.exclude = exclude;
            }

            public static SnipeTarget.Preset of(String raw) {
                String text = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_');

                for (SnipeTarget.Preset preset : values()) {
                    if (preset.value.equals(text)) {
                        return preset;
                    }
                }

                return null;
            }
        }
    }

    public static final class AhPurchase {
        private static final Logger LOGGER = LoggerFactory.getLogger("Shama");
        private final Module owner;
        private final MacroWorker worker = new MacroWorker("Shama AH Purchase");
        private final SniperBot bot;
        private volatile AhPurchase.Status status = AhPurchase.Status.RUNNING;

        private AhPurchase(Module owner, SnipeTarget target, int amount, long refreshMs, long budget) {
            this.owner = owner;
            this.bot = SniperBot.quota(owner, this::stopped, this.worker, target, amount, refreshMs, budget);
            meteordevelopment.meteorclient.MeteorClient.EVENT_BUS.subscribe(this);
            this.worker.start(this.bot::run, failure -> {
                LOGGER.error("[Shama] AH purchase stopped", failure);
                ModuleChat.send(owner, ModuleChat.body().danger("AH purchase stopped").text(": " + failure));
                this.stopped(this.bot);
            });
        }

        @meteordevelopment.orbit.EventHandler
        private void onPacket(meteordevelopment.meteorclient.events.packets.PacketEvent.Receive event) {
            if (this.status == AhPurchase.Status.RUNNING) {
                if (event.packet instanceof GameMessageS2CPacket packet && packet.comp_763() != null) {
                    if (packet.comp_906()) {
                        this.bot.onNote(packet.comp_763().getString());
                    } else {
                        this.bot.onChat(packet.comp_763().getString());
                    }
                } else if (event.packet instanceof OverlayMessageS2CPacket bar && bar.comp_2279() != null) {
                    this.bot.onNote(bar.comp_2279().getString());
                }
            }
        }

        public static AhPurchase start(Module owner, Item item, int amount, long maxPerListing, long refreshMs, long budget) {
            SnipeTarget target = SnipeTarget.matching(
                item,
                new ItemStack(item).getName().getString(),
                Product.searchText(item),
                stack -> stack.isOf(item) && !stack.contains(DataComponentTypes.BLOCK_STATE) && !stack.contains(DataComponentTypes.BLOCK_ENTITY_DATA),
                maxPerListing
            );
            return new AhPurchase(owner, target, amount, refreshMs, budget);
        }

        public static AhPurchase startAny(
            Module owner, Item shown, String name, String search, Predicate<ItemStack> filter, int amount, long maxPerListing, long refreshMs, long budget
        ) {
            return new AhPurchase(owner, SnipeTarget.matching(shown, name, search, filter, maxPerListing), amount, refreshMs, budget);
        }

        public static double unitPrice(ItemStack listing) {
            double total = ServerText.askingPrice(listing);
            return total <= 0.0 ? Double.MAX_VALUE : total / Math.max(1, listing.getCount());
        }

        public static long parseMoney(String raw) {
            return ServerText.parseMoney(raw);
        }

        public static String money(double value) {
            return ServerText.shortMoney(value);
        }

        public AhPurchase.Status status() {
            return this.status;
        }

        public int boughtItems() {
            return this.bot.boughtItems();
        }

        public long spent() {
            return this.bot.spent();
        }

        public void cancel() {
            if (this.status == AhPurchase.Status.RUNNING) {
                this.finish(AhPurchase.Status.FAILED);
            }
        }

        private void stopped(SniperBot from) {
            this.finish(from.complete() ? AhPurchase.Status.DONE : AhPurchase.Status.FAILED);
        }

        private synchronized void finish(AhPurchase.Status result) {
            if (this.status == AhPurchase.Status.RUNNING) {
                this.status = result;
                meteordevelopment.meteorclient.MeteorClient.EVENT_BUS.unsubscribe(this);
                this.worker.stop();
                MinecraftClient.getInstance().execute(() -> {
                    MinecraftClient mc = MinecraftClient.getInstance();
                    ClientPlayerEntity player = mc.player;
                    if (player != null) {
                        if (player.currentScreenHandler != player.playerScreenHandler) {
                            player.closeHandledScreen();
                        } else {
                            Dialogs.close(mc);
                        }
                    }
                });
                if (result == AhPurchase.Status.FAILED) {
                    LOGGER.info("[Shama] AH purchase for {} ended without finishing", this.owner.name);
                }
            }
        }
        public static enum Status {
            RUNNING,
            DONE,
            FAILED;
        }
    }
}
