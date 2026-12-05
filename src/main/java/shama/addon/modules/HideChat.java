package shama.addon.modules;

import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.slot.Slot;
import shama.addon.mixin.AccessorNoInvLeakCreativeSlot;

/**
 * HideChat — hides the chat feed and history from the screen, but you can still open chat and type. Toggle state read by ChatHudMixin.
 * The hide setting can also (or instead) hide your items on screen: the old client's no inv leak, for streams and
 * screen shares. Your hotbar, inventory, armour model and held-item name show stand-ins instead of what you carry.
 */
public class HideChat extends Module {
    public enum Hide {
        Chat("Chat"), Items("Items"), Chat_And_Items("Chat and items");

        private final String label;

        Hide(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    public enum ItemStyle {
        Totem("Totem"), Random("Random"), Empty("Empty");

        private final String label;

        ItemStyle(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Hide> hide = sg.add(new EnumSetting.Builder<Hide>().name("hide").description("What to hide. Chat hides the chat feed and history (you can still type). Items is the old client's no inv leak: your hotbar, inventory, armour model and held-item name show stand-ins instead of your real items, for streams and screen shares.").defaultValue(Hide.Chat).onChanged(v -> NoInvLeak.loadout.reseed()).build());

    private final SettingGroup sgItems = settings.createGroup("No inv leak");
    private final Setting<ItemStyle> niStyle = sgItems.add(new EnumSetting.Builder<ItemStyle>().name("item-style").description("What your items look like: Totem shows a totem in every slot, Random shows a believable made-up loadout, Empty shows nothing.").defaultValue(ItemStyle.Totem).visible(this::hidesItemsSetting).build());
    private final Setting<Boolean> niFillEmpty = sgItems.add(new BoolSetting.Builder().name("fill-empty-slots").description("Put stand-ins in empty slots too, so nobody can tell how full your inventory is.").defaultValue(true).visible(() -> hidesItemsSetting() && niStyle.get() != ItemStyle.Empty).build());
    private final Setting<Boolean> niTooltips = sgItems.add(new BoolSetting.Builder().name("hide-tooltips").description("Hide the tooltip of your own items in menus.").defaultValue(true).visible(this::hidesItemsSetting).build());
    private final Setting<Boolean> niItemName = sgItems.add(new BoolSetting.Builder().name("hide-item-name").description("Hide the item name that pops up above the hotbar when you switch slots.").defaultValue(true).visible(this::hidesItemsSetting).build());
    private final Setting<Boolean> niSelectedSlot = sgItems.add(new BoolSetting.Builder().name("hide-selected-slot").description("Hide the hotbar highlight, so nobody can tell which slot you hold.").defaultValue(true).visible(this::hidesItemsSetting).build());

    public HideChat() { super(shama.addon.ShamaAddon.MISC, "hide-chat++", "Hides chat & history but still lets you type, and can hide your items on screen for streams."); }

    private boolean hidesItemsSetting() {
        return hide.get() != Hide.Chat;
    }

    /** Read by ChatHudMixin: hide the chat feed. */
    public boolean hidesChat() {
        return hide.get() != Hide.Items;
    }

    @Override
    public void onActivate() {
        NoInvLeak.loadout.reseed();
    }

    /**
     * No inv leak: the old client's module, kept to what shows on your own screen. The mixins on the hotbar, the
     * container screens, the inventory model and the held-item name ask it what to draw for each of your slots.
     */
    public static final class NoInvLeak {
        private static final FakeLoadout loadout = new FakeLoadout();
        private static ItemStack totem;
        private static boolean bareModel;

        private NoInvLeak() {
        }

        private static HideChat active() {
            HideChat module = meteordevelopment.meteorclient.systems.modules.Modules.get().get(HideChat.class);
            return module != null && module.isActive() && module.hidesItemsSetting() ? module : null;
        }

        public static ItemStack hotbar(ItemStack stack, int seed) {
            HideChat module = active();
            if (module != null && stack != null) {
                int slot = seed == 10 ? 40 : (seed >= 1 && seed <= 9 ? seed - 1 : 41);
                return shown(module, stack, slot);
            } else {
                return stack;
            }
        }

        public static ItemStack container(ItemStack stack, Slot slot) {
            HideChat module = active();
            if (module != null && stack != null) {
                return shown(module, stack, inventoryIndex(slot));
            } else {
                return stack;
            }
        }

        private static int inventoryIndex(Slot slot) {
            Slot real = slot instanceof AccessorNoInvLeakCreativeSlot wrapper ? wrapper.shama$target() : slot;
            return real.getIndex();
        }

        public static ItemStack dragged(ItemStack stack) {
            HideChat module = active();
            if (module != null && stack != null && !stack.isEmpty()) {
                return fake(module, stack, 41);
            } else {
                return stack;
            }
        }

        public static boolean hidesModelOf(LivingEntity entity) {
            return active() != null && entity != null && entity == MinecraftClient.getInstance().player;
        }

        public static void bareModel(boolean on) {
            bareModel = on;
        }

        public static ItemStack modelItem(LivingEntity entity, ItemStack stack) {
            return bareModel && stack != null && !stack.isEmpty() && entity == MinecraftClient.getInstance().player ? ItemStack.EMPTY : stack;
        }

        public static ItemStack carried(ItemStack stack) {
            HideChat module = active();
            if (module == null || stack == null || stack.isEmpty()) {
                return stack;
            } else {
                return fake(module, stack, 41);
            }
        }

        public static boolean ownSlot(Slot slot) {
            return active() != null && slot != null && slot.inventory instanceof PlayerInventory;
        }

        public static boolean hidesTooltips() {
            HideChat module = active();
            return module != null && module.niTooltips.get();
        }

        public static boolean hidesItemName() {
            HideChat module = active();
            return module != null && module.niItemName.get();
        }

        public static boolean hidesSelectedSlot() {
            HideChat module = active();
            return module != null && module.niSelectedSlot.get();
        }

        private static ItemStack shown(HideChat module, ItemStack stack, int slot) {
            return stack.isEmpty() && !module.niFillEmpty.get() ? stack : fake(module, stack, slot);
        }

        private static ItemStack fake(HideChat module, ItemStack stack, int slot) {
            if (module.niStyle.get() == ItemStyle.Empty) {
                return ItemStack.EMPTY;
            } else if (module.niStyle.get() == ItemStyle.Random) {
                return loadout.get(slot);
            } else {
                ItemStack stand = totem;
                if (stand == null) {
                    totem = stand = new ItemStack(Items.TOTEM_OF_UNDYING);
                }

                return stand;
            }
        }
    }

    public static final class FakeLoadout {
        public static final int UNKNOWN = 41;
        private static final Item[] HOTBAR = new Item[]{
            Items.IRON_SWORD,
            Items.DIAMOND_SWORD,
            Items.NETHERITE_SWORD,
            Items.IRON_PICKAXE,
            Items.DIAMOND_PICKAXE,
            Items.NETHERITE_PICKAXE,
            Items.IRON_AXE,
            Items.DIAMOND_AXE,
            Items.NETHERITE_AXE,
            Items.IRON_SHOVEL,
            Items.DIAMOND_SHOVEL,
            Items.NETHERITE_SHOVEL,
            Items.BOW,
            Items.WATER_BUCKET,
            Items.COBBLESTONE,
            Items.TORCH,
            Items.COOKED_BEEF,
            Items.GOLDEN_CARROT,
            Items.BREAD,
            Items.ENDER_PEARL,
            Items.OAK_PLANKS,
            Items.DIRT,
            Items.FLINT_AND_STEEL
        };
        private static final Item[] MAIN = new Item[]{
            Items.COBBLESTONE,
            Items.STONE,
            Items.DIRT,
            Items.OAK_LOG,
            Items.OAK_PLANKS,
            Items.STICK,
            Items.COAL,
            Items.IRON_INGOT,
            Items.GOLD_INGOT,
            Items.DIAMOND,
            Items.REDSTONE,
            Items.LAPIS_LAZULI,
            Items.ARROW,
            Items.STRING,
            Items.BONE,
            Items.ROTTEN_FLESH,
            Items.GUNPOWDER,
            Items.SAND,
            Items.GRAVEL,
            Items.WHEAT_SEEDS,
            Items.WHEAT,
            Items.LADDER,
            Items.OBSIDIAN,
            Items.GLASS,
            Items.LEATHER,
            Items.FEATHER,
            Items.FLINT,
            Items.SPIDER_EYE,
            Items.APPLE,
            Items.COOKED_PORKCHOP,
            Items.BUCKET,
            Items.BOOK,
            Items.PAPER,
            Items.SUGAR_CANE,
            Items.CRAFTING_TABLE,
            Items.CHEST,
            Items.FURNACE
        };
        private static final Item[] OFFHAND = new Item[]{Items.SHIELD, Items.TORCH, Items.WATER_BUCKET, Items.ARROW, Items.COOKED_BEEF, Items.GOLDEN_APPLE};
        private static final Item[][] ARMOR = new Item[][]{
            {Items.IRON_BOOTS, Items.CHAINMAIL_BOOTS, Items.DIAMOND_BOOTS, Items.NETHERITE_BOOTS},
            {Items.IRON_LEGGINGS, Items.CHAINMAIL_LEGGINGS, Items.DIAMOND_LEGGINGS, Items.NETHERITE_LEGGINGS},
            {Items.IRON_CHESTPLATE, Items.CHAINMAIL_CHESTPLATE, Items.DIAMOND_CHESTPLATE, Items.NETHERITE_CHESTPLATE},
            {Items.IRON_HELMET, Items.CHAINMAIL_HELMET, Items.DIAMOND_HELMET, Items.NETHERITE_HELMET}
        };
        private static final int FIRST_ARMOR = 36;
        private final ItemStack[] stacks = new ItemStack[42];
        private long seed;

        public void reseed() {
            this.seed = ThreadLocalRandom.current().nextLong();
            Arrays.fill(this.stacks, null);
        }

        public ItemStack get(int slot) {
            if (slot < 0 || slot > 41) {
                slot = 41;
            }

            ItemStack stack = this.stacks[slot];
            if (stack == null) {
                this.stacks[slot] = stack = this.roll(slot);
            }

            return stack;
        }

        private ItemStack roll(int slot) {
            Item item;
            if (slot < 9) {
                item = this.pick(HOTBAR, slot);
            } else if (slot < 36 || slot == 41) {
                item = this.pick(MAIN, slot);
            } else if (slot == 40) {
                item = this.pick(OFFHAND, slot);
            } else {
                item = ARMOR[slot - 36][(int)Long.remainderUnsigned(mix(this.seed ^ 167L), ARMOR[0].length)];
            }

            ItemStack stack = new ItemStack(item);
            if (stack.getMaxCount() > 1) {
                stack.setCount(1 + (int)Long.remainderUnsigned(mix(this.seed ^ slot ^ 81L), stack.getMaxCount()));
            } else if (stack.isDamageable()) {
                stack.setDamage((int)Long.remainderUnsigned(mix(this.seed ^ slot ^ 82L), stack.getMaxDamage() / 2));
            }

            return stack;
        }

        private Item pick(Item[] pool, int slot) {
            return pool[(int)Long.remainderUnsigned(mix(this.seed ^ slot * -7046029254386353131L), pool.length)];
        }

        private static long mix(long z) {
            z = (z ^ z >>> 30) * -4658895280553007687L;
            z = (z ^ z >>> 27) * -7723592293110705685L;
            return z ^ z >>> 31;
        }
    }
}
