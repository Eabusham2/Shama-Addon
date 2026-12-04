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
import shama.addon.util.Bridge.ModuleChat;

/**
 * Order AH Trader — the old client's DonutSMP trader. Lists an item on the auction house, undercuts the cheapest other
 * seller, relists when it is beaten, collects sales, and can keep itself stocked by placing /order buy orders. Five
 * product slots are kept; the one picked under product is the one traded.
 */
public class OrderAhTrader extends Module {
    private static final int PRODUCTS = 5;

    public enum OrderPrice {
        Beat_Top_Order("Beat Top Order"), Fixed("Fixed");

        private final String label;

        OrderPrice(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgProduct = settings.getDefaultGroup();
    private final SettingGroup sgSelling = settings.createGroup("Selling");
    private final SettingGroup sgRestock = settings.createGroup("Restock");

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
    private final MacroWorker worker = new MacroWorker("Shama Order AH Trader");
    private volatile OrderAhBot bot;

    public OrderAhTrader() {
        super(shama.addon.ShamaAddon.MISC, "order-ah-trader++", "DonutSMP: sells an item on the auction house, undercuts other sellers, relists when beaten and restocks itself through /order buy orders.");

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
}
