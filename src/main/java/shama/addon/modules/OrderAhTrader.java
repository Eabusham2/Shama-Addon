package shama.addon.modules;

import java.util.List;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import shama.addon.ShamaAddon;
import shama.addon.donut.Donut.AuctionHouse;
import shama.addon.donut.Donut.Dialogs;
import shama.addon.donut.Donut.ItemEnchants;
import shama.addon.donut.Donut.MacroWorker;
import shama.addon.donut.Donut.OrderAhBot;
import shama.addon.donut.Donut.Product;
import shama.addon.donut.Donut.ServerText;
import meteordevelopment.meteorclient.settings.StringListSetting;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Items;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import shama.addon.donut.Donut.Gui;
import shama.addon.donut.Donut.OrdersNav;
import shama.addon.donut.Donut.SellRoutine;
import shama.addon.util.Bridge.ModuleChat;

/**
 * Order AH Trader — the old client's DonutSMP trader. Lists an item on the auction house, undercuts the cheapest other
 * seller, relists when it is beaten, collects sales, and can keep itself stocked by placing /order buy orders. Five
 * product slots are kept; the one picked under product is the one traded.
 *
 * The macro setting also runs two of the old client's other DonutSMP macros instead of the trader: auto sell (keeps
 * the /sell menu open and sells everything not on a never-sell list) and order dropper (collects one of your orders and
 * drops pages of it, then turns off).
 */
public class OrderAhTrader extends Module {
    private static final int PRODUCTS = 5;

    public enum OrderPrice {
        Beat_Top_Order("Beat Top Order"), Fixed("Fixed");

        private final String label;

        OrderPrice(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    public enum Macro {
        Trader("Trader"), Auto_Sell("Auto Sell"), Order_Dropper("Order Dropper");

        private final String label;

        Macro(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgProduct = settings.getDefaultGroup();
    private final SettingGroup sgSelling = settings.createGroup("Selling");
    private final SettingGroup sgRestock = settings.createGroup("Restock");

    private final Setting<Macro> macro = sgProduct.add(new EnumSetting.Builder<Macro>().name("macro").description("What to run. Trader is the auction house trader set up below; Auto Sell keeps the /sell menu open and sells everything not on its never-sell list; Order Dropper collects one of your orders and drops pages of it, then turns off. The product, selling and restock settings only apply to Trader.").defaultValue(Macro.Trader).build());
    private final Setting<Integer> productSlot = sgProduct.add(new IntSetting.Builder().name("product").description("Which of the five product slots to trade. Each slot keeps its own item and prices.").defaultValue(1).range(1, PRODUCTS).sliderRange(1, PRODUCTS).build());
    @SuppressWarnings("unchecked")
    private final Setting<String>[] items = new Setting[PRODUCTS];
    @SuppressWarnings("unchecked")
    private final Setting<String>[] minPrices = new Setting[PRODUCTS];
    @SuppressWarnings("unchecked")
    private final Setting<String>[] enchants = new Setting[PRODUCTS];
    @SuppressWarnings("unchecked")
    private final Setting<Boolean>[] restock = new Setting[PRODUCTS];
    @SuppressWarnings("unchecked")
    private final Setting<String>[] orderAmounts = new Setting[PRODUCTS];
    @SuppressWarnings("unchecked")
    private final Setting<OrderPrice>[] priceModes = new Setting[PRODUCTS];
    @SuppressWarnings("unchecked")
    private final Setting<String>[] fixedPrices = new Setting[PRODUCTS];
    @SuppressWarnings("unchecked")
    private final Setting<String>[] bidIncrements = new Setting[PRODUCTS];
    @SuppressWarnings("unchecked")
    private final Setting<String>[] maxPrices = new Setting[PRODUCTS];
    private final Setting<String> undercut;
    private final Setting<Integer> priceCheck;
    private final Setting<Integer> salesCheck;
    private final Setting<Integer> perListing;
    private final Setting<Integer> maxListings;
    private final Setting<Double> listingDelay;
    private final Setting<Double> relistGap;
    private final Setting<Integer> ignoreDrops;
    private final Setting<Integer> collectSlots;
    private final Setting<Integer> orderCheck;

    private final SettingGroup sgAs = settings.createGroup("Auto sell");
    private final Setting<List<String>> asNeverSell = sgAs.add(new StringListSetting.Builder().name("never-sell").description("Items that are never put in the /sell menu, as item ids (minecraft: is optional).").defaultValue(List.of("minecraft:netherite_sword", "golden_apple", "minecraft:totem_of_undying")).visible(() -> macro.get() == Macro.Auto_Sell).build());

    private final SettingGroup sgOd = settings.createGroup("Order dropper");
    private final Setting<Integer> odOrderSlot = sgOd.add(new IntSetting.Builder().name("drop-order-slot").description("Which of your orders to drop from, counting from 0 for the first one in Your Orders.").defaultValue(0).range(0, 44).sliderRange(0, 44).visible(() -> macro.get() == Macro.Order_Dropper).build());
    private final Setting<Integer> odPages = sgOd.add(new IntSetting.Builder().name("drop-pages").description("How many pages of the collect menu to drop.").defaultValue(1).range(1, 100).sliderRange(1, 100).visible(() -> macro.get() == Macro.Order_Dropper).build());
    private final Setting<Double> odDelay = sgOd.add(new DoubleSetting.Builder().name("drop-delay").description("Seconds to wait between dropping pages.").defaultValue(0.5).range(0.25, 5).sliderRange(0.25, 5).decimalPlaces(2).visible(() -> macro.get() == Macro.Order_Dropper).build());

    private final MacroWorker worker = new MacroWorker("Shama Order AH Trader");
    private final AutoSell autoSell = new AutoSell();
    private final OrderDropper orderDropper = new OrderDropper();
    private volatile OrderAhBot bot;

    public OrderAhTrader() {
        super(shama.addon.ShamaAddon.MISC, "order-ah-trader++", "DonutSMP: sells an item on the auction house, undercuts other sellers, relists when beaten and restocks itself through /order buy orders. Can run auto sell or order dropper instead.");

        for (int i = 0; i < PRODUCTS; i++) {
            int slot = i + 1;
            int index = i;
            String id = "product-" + slot + "-";
            items[i] = sgProduct.add(new StringSetting.Builder().name(id + "item").description("Item to sell from slot " + slot + ", e.g. barrel or diamond_chestplate.").defaultValue(slot == 1 ? "barrel" : "").visible(() -> selected() == index).build());
            minPrices[i] = sgProduct.add(new StringSetting.Builder().name(id + "min-price").description("Never list below this price for each item, e.g. 3k.").defaultValue(slot == 1 ? "3k" : "1k").visible(() -> selected() == index).build());
            enchants[i] = sgProduct.add(new StringSetting.Builder().name(id + "enchants").description("Enchantments the item must have, e.g. sharpness 5, unbreaking 3. Only for items that can be enchanted.").defaultValue("").visible(() -> selected() == index && ItemEnchants.supports(Product.resolveItem(items[index].get()))).build());
            restock[i] = sgProduct.add(new BoolSetting.Builder().name(id + "restock").description("Buy more of the item through /order buy orders when you run out.").defaultValue(false).visible(() -> selected() == index).build());
            orderAmounts[i] = sgProduct.add(new StringSetting.Builder().name(id + "order-amount").description("How many to order each time, e.g. 64.").defaultValue("64").visible(() -> selected() == index && restock[index].get()).build());
            priceModes[i] = sgProduct.add(new EnumSetting.Builder<OrderPrice>().name(id + "order-price").description("Beat Top Order outbids the best order by the amount below; Fixed always offers the fixed price.").defaultValue(OrderPrice.Beat_Top_Order).visible(() -> selected() == index && restock[index].get()).build());
            fixedPrices[i] = sgProduct.add(new StringSetting.Builder().name(id + "fixed-price").description("Price to offer for each item when the order price is Fixed, e.g. 150k.").defaultValue("100").visible(() -> selected() == index && restock[index].get() && priceModes[index].get() == OrderPrice.Fixed).build());
            bidIncrements[i] = sgProduct.add(new StringSetting.Builder().name(id + "bid-increment").description("How much to beat the top order by, e.g. 1 or 100.").defaultValue("1").visible(() -> selected() == index && restock[index].get() && priceModes[index].get() == OrderPrice.Beat_Top_Order).build());
            maxPrices[i] = sgProduct.add(new StringSetting.Builder().name(id + "max-price").description("Most to offer for each item in an order. Empty means no limit.").defaultValue("").visible(() -> selected() == index && restock[index].get()).build());
        }

        undercut = sgSelling.add(new StringSetting.Builder().name("undercut").description("How much under the cheapest other listing to sell for, e.g. 100.").defaultValue("100").build());
        priceCheck = sgSelling.add(new IntSetting.Builder().name("price-check").description("Seconds between checks of the other sellers' prices.").defaultValue(120).range(10, 600).sliderRange(10, 600).build());
        salesCheck = sgSelling.add(new IntSetting.Builder().name("sales-check").description("Seconds between checks for sold listings to collect.").defaultValue(20).range(5, 300).sliderRange(5, 300).build());
        perListing = sgSelling.add(new IntSetting.Builder().name("per-listing").description("Items in each listing.").defaultValue(1).range(1, 64).sliderRange(1, 64).build());
        maxListings = sgSelling.add(new IntSetting.Builder().name("max-listings").description("Most listings to keep up at once.").defaultValue(25).range(1, 50).sliderRange(1, 50).build());
        listingDelay = sgSelling.add(new DoubleSetting.Builder().name("listing-delay").description("Seconds to wait between listings.").defaultValue(0).range(0, 5).sliderRange(0, 5).decimalPlaces(2).build());
        relistGap = sgSelling.add(new DoubleSetting.Builder().name("relist-gap").description("Relist higher when the next cheapest seller is this many undercuts above you.").defaultValue(3).range(1, 20).sliderRange(1, 20).decimalPlaces(1).build());
        ignoreDrops = sgSelling.add(new IntSetting.Builder().name("ignore-drops").description("Ignore a listing this many undercuts below the rest; it is usually a mistake or bait.").defaultValue(20).range(1, 100).sliderRange(1, 100).build());
        collectSlots = sgRestock.add(new IntSetting.Builder().name("collect-slots").description("Collect finished orders up to this many inventory slots at a time.").defaultValue(18).range(1, 36).sliderRange(1, 36).visible(this::anyRestock).build());
        orderCheck = sgRestock.add(new IntSetting.Builder().name("order-check").description("Seconds between checks of your buy orders.").defaultValue(15).range(5, 300).sliderRange(5, 300).visible(this::anyRestock).build());
    }

    private int selected() {
        return productSlot.get() - 1;
    }

    private boolean anyRestock() {
        return restock[selected()].get();
    }

    @Override
    public void onActivate() {
        if (macro.get() == Macro.Auto_Sell) { autoSell.onEnable(); return; }
        if (macro.get() == Macro.Order_Dropper) { orderDropper.onEnable(); return; }
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null && mc.getSession() != null) {
            String problem = validate();
            if (problem != null) {
                info(ModuleChat.body().warn(problem));
                toggle();
            } else {
                OrderAhBot created = new OrderAhBot(this, worker, buildProduct(), buildConfig(), mc.getSession().getUsername());
                bot = created;
                worker.start(created::run, failure -> {
                    ShamaAddon.LOG.error("[Shama] Order AH Trader stopped", failure);
                    info(ModuleChat.body().danger("Stopped").text(": " + failure));
                    mc.execute(() -> {
                        if (bot == created && isActive()) {
                            toggle();
                        }
                    });
                });
            }
        } else {
            info(ModuleChat.body().warn("Join a server first."));
            toggle();
        }
    }

    @Override
    public void onDeactivate() {
        if (macro.get() == Macro.Auto_Sell) autoSell.onDisable();
        if (macro.get() == Macro.Order_Dropper) orderDropper.onDisable();
        OrderAhBot stopped = bot;
        bot = null;
        worker.stop();
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity player = mc.player;
        if (stopped != null && player != null) {
            if (player.currentScreenHandler != player.playerScreenHandler) {
                player.closeHandledScreen();
            } else {
                Dialogs.close(mc);
            }

            info(ModuleChat.body().text(stopped.summary()));
        }
    }

    @EventHandler
    private void onMacroTick(meteordevelopment.meteorclient.events.world.TickEvent.Pre event) {
        if (macro.get() == Macro.Auto_Sell) autoSell.onTick();
    }

    @EventHandler
    private void onLeave(GameLeftEvent event) {
        if (isActive()) toggle();
    }

    @EventHandler
    private void onPacket(PacketEvent.Receive event) {
        OrderAhBot current = bot;
        if (current != null && event.packet instanceof GameMessageS2CPacket chat && chat.comp_763() != null) {
            current.onChat(chat.comp_763().getString());
        }
    }

    private String validate() {
        int i = selected();
        Item item = Product.resolveItem(items[i].get());
        if (item == null) {
            return "Product " + (i + 1) + ": unknown item '" + items[i].get() + "'.";
        } else if (ServerText.parseMoney(minPrices[i].get()) <= 0L) {
            return "Product " + (i + 1) + ": Min Price must be a price like 3k.";
        } else if (ServerText.parseMoney(undercut.get()) < 0L) {
            return "Undercut By must be a price like 100.";
        } else if (!restock[i].get()) {
            return null;
        } else if (parseAmount(orderAmounts[i].get()) <= 0) {
            return "Product " + (i + 1) + ": Order Amount must be a whole number.";
        } else if (priceModes[i].get() == OrderPrice.Fixed && ServerText.parseMoney(fixedPrices[i].get()) <= 0L) {
            return "Product " + (i + 1) + ": Fixed Order Price must be a price like 150k.";
        } else if (priceModes[i].get() == OrderPrice.Beat_Top_Order && ServerText.parseMoney(bidIncrements[i].get()) <= 0L) {
            return "Product " + (i + 1) + ": Beat By must be a price like 1.";
        } else {
            return !maxPrices[i].get().isBlank() && ServerText.parseMoney(maxPrices[i].get()) <= 0L
                ? "Product " + (i + 1) + ": Max Order Price must be empty or a price like 200k."
                : null;
        }
    }

    private Product buildProduct() {
        int i = selected();
        Item item = Product.resolveItem(items[i].get());
        long max = maxPrices[i].get().isBlank() ? 0L : ServerText.parseMoney(maxPrices[i].get());
        return new Product(
            item,
            items[i].get().trim(),
            Product.searchText(item),
            new ItemStack(item).getName().getString(),
            ServerText.parseMoney(minPrices[i].get()),
            ItemEnchants.supports(item) ? Product.parseEnchants(enchants[i].get()) : List.of(),
            restock[i].get(),
            parseAmount(orderAmounts[i].get()),
            priceModes[i].get() == OrderPrice.Beat_Top_Order,
            Math.max(1L, ServerText.parseMoney(fixedPrices[i].get())),
            Math.max(1L, ServerText.parseMoney(bidIncrements[i].get())),
            Math.max(0L, max)
        );
    }

    private AuctionHouse.Config buildConfig() {
        return new AuctionHouse.Config(
            Math.max(0L, ServerText.parseMoney(undercut.get())),
            priceCheck.get() * 1000L,
            salesCheck.get() * 1000L,
            perListing.get(),
            maxListings.get(),
            (long) (listingDelay.get() * 1000.0),
            relistGap.get(),
            ignoreDrops.get().doubleValue(),
            collectSlots.get(),
            orderCheck.get() * 1000L
        );
    }

    private static int parseAmount(String raw) {
        try {
            int value = Integer.parseInt(raw.trim());
            return value > 0 ? value : -1;
        } catch (NumberFormatException var2) {
            return -1;
        }
    }

    private void info(ModuleChat.Body body) {
        ModuleChat.send(this, body);
    }

    /** Auto sell: the old client's auto sell. Keeps the /sell menu open and keeps selling everything not on the never-sell list. */
    private final class AutoSell {
        private static final int INVENTORY_SLOTS = 36;
        private static final int CONFIRM_SLOT = 53;
        private static final long POLL_MS = 350L;
        private static final long COMMAND_COOLDOWN_MS = 4000L;
        private static final long OPEN_TIMEOUT_MS = 10000L;
        private static final long CONFIRM_COOLDOWN_MS = 900L;
        private static final long POST_CONFIRM_MS = 250L;
        private static final int STUCK_CONFIRMS = 3;

        private int menuId = -1;
        private long openingUntil;
        private long lastCommandAt;
        private long lastConfirmAt;
        private long nextPollAt;
        private boolean confirmPending;
        private String lastFingerprint = "";
        private int sameAfterConfirm;
        private int sold;
        private int confirmedCount;
        private boolean warnedNoOpen;

            void onEnable() {
            this.menuId = -1;
            this.openingUntil = 0L;
            this.lastCommandAt = 0L;
            this.lastConfirmAt = 0L;
            this.nextPollAt = 0L;
            this.confirmPending = false;
            this.lastFingerprint = "";
            this.sameAfterConfirm = 0;
            this.sold = 0;
            this.confirmedCount = 0;
            this.warnedNoOpen = false;
        }

            void onDisable() {
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            if (player != null && this.ours(player)) {
                player.closeHandledScreen();
            }

            this.menuId = -1;
            if (this.sold > 0) {
                OrderAhTrader.this.info(ModuleChat.body().text("Sold ").value(this.sold).text(this.sold == 1 ? " item." : " items."));
            }
        }
        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.getNetworkHandler() != null && mc.interactionManager != null && !player.isDead()) {
                long now = System.currentTimeMillis();
                if (this.menuId < 0 && this.openingUntil > 0L) {
                    if (player.currentScreenHandler != player.playerScreenHandler
                        && mc.currentScreen instanceof HandledScreen
                        && containerSlots(player.currentScreenHandler) > 53) {
                        this.menuId = player.currentScreenHandler.syncId;
                        this.openingUntil = 0L;
                        this.nextPollAt = now + 150L;
                        this.warnedNoOpen = false;
                    } else if (now > this.openingUntil) {
                        this.openingUntil = 0L;
                        if (!this.warnedNoOpen) {
                            OrderAhTrader.this.info(ModuleChat.body().warn("The sell menu did not open").text(", retrying."));
                        }

                        this.warnedNoOpen = true;
                    }
                } else if (!this.ours(player)) {
                    this.menuId = -1;
                    if (mc.currentScreen == null && now - this.lastCommandAt >= 4000L) {
                        player.networkHandler.sendChatCommand("sell");
                        this.lastCommandAt = now;
                        this.openingUntil = now + 10000L;
                    }
                } else if (now >= this.nextPollAt) {
                    this.nextPollAt = now + 350L;
                    ScreenHandler menu = player.currentScreenHandler;
                    if (this.confirmedCount > 0) {
                        int gone = this.confirmedCount - countWaiting(menu);
                        this.confirmedCount = 0;
                        if (gone > 0) {
                            this.sold += gone;
                            ModuleChat.actionBar(OrderAhTrader.this, ModuleChat.body().text("Sold ").value(this.sold).text(" items this session"));
                        }
                    }

                    if (this.confirmPending) {
                        this.confirmPending = false;
                        if (waiting(menu) && now - this.lastConfirmAt >= 900L && this.sameAfterConfirm < 3) {
                            int before = countWaiting(menu);
                            mc.interactionManager.clickSlot(menu.syncId, 53, 0, SlotActionType.PICKUP, player);
                            this.lastConfirmAt = now;
                            this.lastFingerprint = fingerprint(menu);
                            this.confirmedCount = before;
                            this.nextPollAt = now + 250L;
                        }
                    } else {
                        int moved = 0;

                        for (Slot slot : menu.slots) {
                            if (slot.inventory instanceof PlayerInventory
                                && slot.hasStack()
                                && slot.getIndex() < 36
                                && !SellRoutine.neverSell(slot.getStack(), asNeverSell.get())) {
                                mc.interactionManager.clickSlot(menu.syncId, slot.id, 0, SlotActionType.QUICK_MOVE, player);
                                moved++;
                            }
                        }

                        String fingerprint = fingerprint(menu);
                        if (moved > 0 || !fingerprint.equals(this.lastFingerprint)) {
                            this.sameAfterConfirm = 0;
                        } else if (waiting(menu)) {
                            this.sameAfterConfirm++;
                        }

                        if (moved > 0 || waiting(menu)) {
                            this.confirmPending = true;
                            this.nextPollAt = now + 50L;
                        }
                    }
                }
            } else {
                this.menuId = -1;
            }
        }

        private boolean ours(ClientPlayerEntity player) {
            return this.menuId >= 0 && player.currentScreenHandler != player.playerScreenHandler && player.currentScreenHandler.syncId == this.menuId;
        }

        private static boolean waiting(ScreenHandler menu) {
            return countWaiting(menu) > 0;
        }

        private static int countWaiting(ScreenHandler menu) {
            int count = 0;

            for (Slot slot : menu.slots) {
                if (!(slot.inventory instanceof PlayerInventory) && slot.id != 53 && slot.hasStack()) {
                    count += slot.getStack().getCount();
                }
            }

            return count;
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

        private static String fingerprint(ScreenHandler menu) {
            StringBuilder text = new StringBuilder();

            for (Slot slot : menu.slots) {
                if (slot.inventory instanceof PlayerInventory) {
                    break;
                }

                ItemStack stack = slot.getStack();
                if (!stack.isEmpty()) {
                    text.append(slot.id).append(':').append(stack.getItem()).append('x').append(stack.getCount()).append(';');
                }
            }

            return text.toString();
        }
    }

    /** Order dropper: the old client's order dropper. Opens one of your orders, collects it and drops the chosen number of pages, then turns off. */
    private final class OrderDropper {
        private static final Logger LOGGER = LoggerFactory.getLogger("Shama");
        private static final int ITEM_SLOTS = 45;
        private static final int DEFAULT_COLLECT_BUTTON = 13;
        private static final int DEFAULT_DROP_BUTTON = 52;
        private static final int DEFAULT_NEXT_BUTTON = 53;
        private static final int MAX_EMPTY_FLIPS = 2;
        private static final long NEXT_PAGE_SETTLE_MS = 250L;
        private static final long OPEN_TIMEOUT_MS = 5000L;
        private static final long PAGE_TIMEOUT_MS = 4000L;



        private final MacroWorker worker = new MacroWorker("Shama Order Dropper");
        private volatile boolean running;

            void onEnable() {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.player != null && mc.getNetworkHandler() != null) {
                int slot = odOrderSlot.get().intValue();
                int wanted = odPages.get().intValue();
                long delayMs = (long)(odDelay.get().floatValue() * 1000.0F);
                this.running = true;
                this.worker.start(() -> {
                    try {
                        this.drop(new Gui(this.worker), slot, wanted, delayMs);
                    } catch (AuctionHouse.Problem var10) {
                        OrderAhTrader.this.info(ModuleChat.body().warn(var10.getMessage()).text("."));
                    } finally {
                        this.finish(mc);
                    }
                }, failure -> {
                    LOGGER.error("[Shama] Order Dropper stopped", failure);
                    OrderAhTrader.this.info(ModuleChat.body().danger("Stopped").text(": " + failure));
                    this.finish(mc);
                });
            } else {
                OrderAhTrader.this.info(ModuleChat.body().warn("Join a server first."));
                OrderAhTrader.this.toggle();
            }
        }

        private void finish(MinecraftClient mc) {
            mc.execute(() -> {
                if (this.running && (OrderAhTrader.this.isActive() && macro.get() == Macro.Order_Dropper)) {
                    OrderAhTrader.this.toggle();
                }
            });
        }

            void onDisable() {
            boolean wasRunning = this.running;
            this.running = false;
            this.worker.stop();
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            if (wasRunning && player != null && player.currentScreenHandler != player.playerScreenHandler) {
                player.closeHandledScreen();
            }
        }

        private void drop(Gui gui, int slot, int wanted, long delayMs) {
            ItemStack[] first = new ItemStack[]{ItemStack.EMPTY};
            String orderName = this.openCollect(gui, slot, first);
            int dropped = 0;
            int items = 0;

            for (int page = 0; page < wanted; page++) {
                if (!this.worker.call(Gui::containerOpenNow)) {
                    orderName = this.openCollect(gui, slot, first);
                }

                int[] state = this.worker.call(OrderDropper::pageState);

                for (int flips = 0; state[0] == 0 && state[2] >= 0 && flips < 2; flips++) {
                    String beforeNext = gui.fingerprint();
                    gui.click(state[2], 0, SlotActionType.PICKUP);
                    gui.waitChange(beforeNext, 4000L);
                    this.worker.sleep(250L);
                    state = this.worker.call(OrderDropper::pageState);
                }

                if (state[0] == 0) {
                    OrderAhTrader.this.info(ModuleChat.body().text("The order is empty."));
                    break;
                }

                if (state[1] < 0) {
                    throw new AuctionHouse.Problem("No Drop button in the collect menu");
                }

                String before = gui.fingerprint();
                gui.click(state[1], 0, SlotActionType.PICKUP);
                dropped++;
                items += state[0];
                if (page < wanted - 1) {
                    gui.waitChange(before, 4000L);
                    this.worker.sleep(delayMs);
                }
            }

            this.worker.sleep(300L);
            gui.closeAll();
            OrderAhTrader.this.info(
                ModuleChat.body()
                    .good("Dropped " + dropped + (dropped == 1 ? " page" : " pages"))
                    .text(" (")
                    .value(items)
                    .text(" items) from ")
                    .name(orderName)
                    .text(".")
            );
        }

        private String openCollect(Gui gui, int slot, ItemStack[] first) {
            if (!OrdersNav.openYourOrders(this.worker, gui, OrderAhTrader.this::info)) {
                throw new AuctionHouse.Problem("Could not open Your Orders");
            } else {
                ItemStack order = this.worker.call(() -> Gui.slotNow(slot));
                if (OrdersNav.isPane(order)) {
                    throw new AuctionHouse.Problem("There is no order in slot " + slot);
                } else {
                    String name = order.getName().getString();
                    if (first[0].isEmpty()) {
                        first[0] = order.copy();
                    } else if (!order.isOf(first[0].getItem()) || !name.equals(first[0].getName().getString())) {
                        gui.closeAll();
                        throw new AuctionHouse.Problem("Slot " + slot + " now holds a different order (" + name + "), stopped so nothing else is dropped");
                    }

                    String before = gui.fingerprint();
                    gui.click(slot, 0, SlotActionType.PICKUP);
                    if (!this.worker.waitFor(() -> Gui.containerOpenNow() && !OrdersNav.isYourOrdersNow() && !Gui.fingerprintNow().equals(before), 5000L)) {
                        throw new AuctionHouse.Problem("The order in slot " + slot + " did not open");
                    } else {
                        this.worker.sleep(300L);
                        int collect = this.worker.call(() -> {
                            List<ItemStack> stacks = Gui.containerNow();

                            for (int i = 0; i < stacks.size(); i++) {
                                if (!stacks.get(i).isEmpty() && Gui.nameOf(stacks.get(i)).contains("collect")) {
                                    return i;
                                }
                            }

                            return stacks.size() > 13 && !stacks.get(13).isEmpty() ? 13 : -1;
                        });
                        if (collect < 0) {
                            throw new AuctionHouse.Problem("No Collect button in the order");
                        } else {
                            String beforeCollect = gui.fingerprint();
                            gui.click(collect, 0, SlotActionType.PICKUP);
                            if (!this.worker
                                .waitFor(() -> Gui.containerOpenNow() && !Gui.fingerprintNow().equals(beforeCollect) && dropButton(Gui.containerNow()) >= 0, 5000L)
                                )
                             {
                                throw new AuctionHouse.Problem("The collect menu did not open");
                            } else {
                                this.worker.sleep(300L);
                                return name;
                            }
                        }
                    }
                }
            }
        }

        private static int[] pageState() {
            List<ItemStack> stacks = Gui.containerNow();
            int count = 0;

            for (int i = 0; i < 45 && i < stacks.size(); i++) {
                count += stacks.get(i).getCount();
            }

            return new int[]{count, dropButton(stacks), nextButton(stacks)};
        }

        private static int nextButton(List<ItemStack> stacks) {
            for (int i = 45; i < stacks.size(); i++) {
                ItemStack stack = stacks.get(i);
                if (!stack.isEmpty() && Gui.nameOf(stack).contains("next")) {
                    return i;
                }
            }

            return stacks.size() > 53 && stacks.get(53).isOf(Items.ARROW) ? 53 : -1;
        }

        private static int dropButton(List<ItemStack> stacks) {
            for (int i = 45; i < stacks.size(); i++) {
                ItemStack stack = stacks.get(i);
                if (!stack.isEmpty() && (stack.isOf(Items.DROPPER) || Gui.nameOf(stack).equals("drop"))) {
                    return i;
                }
            }

            return stacks.size() > 52 && stacks.get(52).isOf(Items.DROPPER) ? 52 : -1;
        }
    }
}
