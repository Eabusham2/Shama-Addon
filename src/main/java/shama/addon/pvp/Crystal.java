package shama.addon.pvp;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntFunction;
import net.minecraft.block.Block;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FallingBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil.Key;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.EnchantmentEffectComponentTypes;
import net.minecraft.component.type.BlocksAttacksComponent;
import net.minecraft.component.type.EquippableComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.enchantment.effect.EnchantmentEffectEntry;
import net.minecraft.enchantment.effect.EnchantmentValueEffect;
import net.minecraft.enchantment.effect.value.AddEnchantmentEffect;
import net.minecraft.entity.DamageUtil;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.PositionInterpolator;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageType;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BundleS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitiesDestroyS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityDamageS2CPacket;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.ActionResult.Success;
import net.minecraft.util.ActionResult.SwingSource;
import net.minecraft.util.Hand;
import net.minecraft.util.Util;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos.Mutable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction.Axis;
import net.minecraft.util.math.Direction.AxisDirection;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.RaycastContext.FluidHandling;
import net.minecraft.world.RaycastContext.ShapeType;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import org.lwjgl.glfw.GLFW;
import shama.addon.mixin.AccessorLocalPlayer;
import shama.addon.pvp.Pvp.MeleeAttacks;
import shama.addon.pvp.Pvp.Rotation;
import shama.addon.pvp.Pvp.RotationUtils;
import shama.addon.pvp.Pvp.ServerRotation;
import shama.addon.util.Bridge;
import meteordevelopment.meteorclient.renderer.Renderer3D;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.renderer.text.TextRenderer;
import meteordevelopment.meteorclient.utils.render.NametagUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import org.joml.Vector3d;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;

/** Crystal and anchor fight code: placement checks, blast damage, combos, hurt timing, loot protection, the shot overlay, and anchor safety. */
public final class Crystal {
    private Crystal() {
    }

    public static final class Crystals {
        public static final int READY = -2;
        public static final int NO_ROUTE = -1;
        private static final int MIN_CONFIRM_TICKS = 4;
        private static final int MAX_CONFIRM_TICKS = 20;
        private static final float RTT_SMOOTHING = 0.25F;
        private static final double RESERVE_RANGE = 12.0;
        private static final Set<Block> USABLE_BLOCKS = Set.of(
            Blocks.RESPAWN_ANCHOR, Blocks.NOTE_BLOCK, Blocks.LEVER, Blocks.REPEATER, Blocks.REDSTONE_WIRE, Blocks.CAKE, Blocks.COMPOSTER, Blocks.DRAGON_EGG
        );
        private static final Long2IntOpenHashMap PLACED_AT = new Long2IntOpenHashMap();
        private static float measuredRtt;

        private Crystals() {
        }

        public static boolean isBase(BlockState state) {
            return state.isOf(Blocks.OBSIDIAN) || state.isOf(Blocks.BEDROCK);
        }

        public static Vec3d explosionAt(BlockPos base) {
            return Vec3d.ofBottomCenter(base.up());
        }

        public static Box boxOn(BlockPos base) {
            return EntityType.END_CRYSTAL.getDimensions().getBoxAt(explosionAt(base));
        }

        public static boolean hasCrystal(World level, BlockPos base, Entity ignore) {
            BlockPos above = base.up();

            for (EndCrystalEntity crystal : level.getNonSpectatingEntities(EndCrystalEntity.class, new Box(above))) {
                if (crystal != ignore && crystal.getBlockPos().equals(above)) {
                    return true;
                }
            }

            return false;
        }

        public static boolean canHost(World level, BlockPos base, Entity ignore) {
            BlockPos above = base.up();
            if (!level.isAir(above)) {
                return false;
            } else {
                Box space = new Box(above.getX(), above.getY(), above.getZ(), above.getX() + 1.0, above.getY() + 2.0, above.getZ() + 1.0);

                for (Entity entity : level.getOtherEntities(ignore, space)) {
                    if (entity.isAlive()) {
                        return false;
                    }
                }

                return true;
            }
        }

        public static BlockPos obsidianTarget(ClientWorld level, ClientPlayerEntity player, BlockHitResult hit, BlockState clicked) {
            BlockPos target = placedObsidian(level, player, hit, clicked);
            return target != null && canHost(level, target, null) ? target : null;
        }

        public static BlockPos placedObsidian(ClientWorld level, ClientPlayerEntity player, BlockHitResult hit, BlockState clicked) {
            if (!player.shouldCancelInteraction() && reactsToUse(level, hit.getBlockPos(), clicked)) {
                return null;
            } else {
                ItemPlacementContext context = new ItemPlacementContext(player, Hand.MAIN_HAND, new ItemStack(Items.OBSIDIAN), hit);
                if (!context.canPlace()) {
                    return null;
                } else {
                    BlockPos target = context.getBlockPos();
                    if (level.isOutOfHeightLimit(target) || !level.getWorldBorder().contains(target)) {
                        return null;
                    } else {
                        return !level.canPlace(Blocks.OBSIDIAN.getDefaultState(), target, ShapeContext.ofPlacement(player)) ? null : target;
                    }
                }
            }
        }

        private static boolean reactsToUse(World level, BlockPos pos, BlockState state) {
            Block block = state.getBlock();
            if (block instanceof BlockEntityProvider || USABLE_BLOCKS.contains(block)) {
                return true;
            } else {
                return !state.isIn(BlockTags.DOORS)
                        && !state.isIn(BlockTags.TRAPDOORS)
                        && !state.isIn(BlockTags.FENCE_GATES)
                        && !state.isIn(BlockTags.BUTTONS)
                        && !state.isIn(BlockTags.CAULDRONS)
                        && !state.isIn(BlockTags.CANDLE_CAKES)
                        && !state.isIn(BlockTags.FLOWER_POTS)
                    ? state.createScreenHandlerFactory(level, pos) != null
                    : true;
            }
        }

        public static int route(ClientPlayerEntity player, Item item, BlockState clicked, int preferredSlot) {
            ItemStack main = player.getMainHandStack();
            if (main.isOf(item)) {
                return -2;
            } else {
                boolean inOffhand = player.getOffHandStack().isOf(item);
                if (inOffhand && letsClickThrough(main, clicked)) {
                    return -2;
                } else {
                    PlayerInventory inventory = player.getInventory();
                    int slot = hotbarSlotOf(inventory, item);
                    if (slot != -1) {
                        return slot;
                    } else if (!inOffhand) {
                        return -1;
                    } else if (PlayerInventory.isValidHotbarIndex(preferredSlot) && letsClickThrough(inventory.getStack(preferredSlot), clicked)) {
                        return preferredSlot;
                    } else {
                        for (int var8 = 0; var8 < PlayerInventory.getHotbarSize(); var8++) {
                            if (letsClickThrough(inventory.getStack(var8), clicked)) {
                                return var8;
                            }
                        }

                        return -1;
                    }
                }
            }
        }

        public static boolean letsClickThrough(ItemStack stack, BlockState clicked) {
            if (stack.isEmpty()) {
                return true;
            } else if (!stack.contains(DataComponentTypes.CONSUMABLE)
                && !stack.contains(DataComponentTypes.BLOCKS_ATTACKS)
                && !stack.contains(DataComponentTypes.KINETIC_WEAPON)) {
                EquippableComponent equippable = stack.get(DataComponentTypes.EQUIPPABLE);
                return equippable != null && equippable.comp_3213()
                    ? false
                    : stack.isIn(ItemTags.SWORDS) || stack.isOf(Items.MACE) || stack.isOf(Items.TOTEM_OF_UNDYING) || stack.isIn(ItemTags.AXES) && isBase(clicked);
            } else {
                return false;
            }
        }

        public static boolean isCombatItem(ItemStack stack) {
            return stack.isEmpty() || stack.isIn(ItemTags.SWORDS) || stack.isIn(ItemTags.AXES) || stack.isOf(Items.MACE) || stack.isOf(Items.TOTEM_OF_UNDYING);
        }

        public static int hotbarSlotOf(PlayerInventory inventory, Item item) {
            for (int slot = 0; slot < PlayerInventory.getHotbarSize(); slot++) {
                if (inventory.getStack(slot).isOf(item)) {
                    return slot;
                }
            }

            return -1;
        }

        public static boolean strike(MinecraftClient mc, ClientPlayerEntity player, Entity target) {
            if (player != null && mc.interactionManager != null && target != null && !target.isRemoved() && !player.isSpectator()) {
                if (!MeleeAttacks.actedThisTick(player)
                    && MeleeAttacks.handsFree(mc, player)
                    && player.isSprinting() == ((AccessorLocalPlayer)player).shama$wasSprinting()) {
                    mc.interactionManager.attackEntity(player, target);
                    player.swingHand(Hand.MAIN_HAND);
                    return true;
                } else {
                    return false;
                }
            } else {
                return false;
            }
        }

        public static boolean rightClick(MinecraftClient mc, ClientPlayerEntity player, BlockHitResult hit) {
            if (!MeleeAttacks.actedThisTick(player) && MeleeAttacks.handsFree(mc, player)) {
                Hand hand = letsClickThrough(player.getMainHandStack(), mc.world.getBlockState(hit.getBlockPos())) ? Hand.OFF_HAND : Hand.MAIN_HAND;
                ItemStack stack = player.getStackInHand(hand);
                if (!stack.isItemEnabled(mc.world.getEnabledFeatures())) {
                    return false;
                } else {
                    int countBefore = stack.getCount();
                    if (mc.interactionManager.interactBlock(player, hand, hit) instanceof Success success && success.comp_2909() == SwingSource.CLIENT) {
                        player.swingHand(hand);
                        if (!stack.isEmpty() && (stack.getCount() != countBefore || player.isInCreativeMode())) {
                            mc.gameRenderer.firstPersonRenderer.resetEquipProgress(hand);
                        }
                    }

                    return true;
                }
            } else {
                return false;
            }
        }

        public static int weaponRoute(ClientPlayerEntity player) {
            ItemStack main = player.getMainHandStack();
            if (!swings(player, main) || !enchantsAddDamage(main) && !dealsDamage(player, main)) {
                PlayerInventory inventory = player.getInventory();
                int fallback = -1;

                for (int slot = 0; slot < PlayerInventory.getHotbarSize(); slot++) {
                    ItemStack stack = inventory.getStack(slot);
                    if (swings(player, stack)) {
                        if (enchantsAddDamage(stack)) {
                            return slot;
                        }

                        if (fallback == -1 && dealsDamage(player, stack)) {
                            fallback = slot;
                        }
                    }
                }

                return fallback;
            } else {
                return -2;
            }
        }

        private static boolean swings(ClientPlayerEntity player, ItemStack stack) {
            return !stack.contains(DataComponentTypes.PIERCING_WEAPON) && !player.isBelowMinimumAttackCharge(stack, 0);
        }

        public static boolean enchantsAddDamage(ItemStack weapon) {
            float bonus = 0.0F;

            for (Object2IntMap.Entry<RegistryEntry<Enchantment>> entry : weapon.getEnchantments().getEnchantmentEntries()) {
                Enchantment enchantment = (Enchantment)((RegistryEntry)entry.getKey()).comp_349();

                for (EnchantmentEffectEntry<EnchantmentValueEffect> effect : enchantment.getEffect(EnchantmentEffectComponentTypes.DAMAGE)) {
                    if (effect.comp_2681().isPresent() || !(effect.comp_2680() instanceof AddEnchantmentEffect add)) {
                        return false;
                    }

                    bonus += add.comp_2704().getValue(entry.getIntValue());
                }
            }

            return bonus > 0.0F;
        }

        public static boolean dealsDamage(LivingEntity player, ItemStack mainHand) {
            EntityAttributeInstance damage = new EntityAttributeInstance(EntityAttributes.ATTACK_DAMAGE, changed -> {});
            damage.setBaseValue(player.getAttributeBaseValue(EntityAttributes.ATTACK_DAMAGE));

            for (StatusEffectInstance effect : player.getStatusEffects()) {
                effect.getEffectType().comp_349().forEachAttributeModifier(effect.getAmplifier(), (attribute, modifier) -> include(damage, attribute, modifier));
            }

            for (EquipmentSlot slot : EquipmentSlot.VALUES) {
                ItemStack stack = slot == EquipmentSlot.MAINHAND ? mainHand : player.getEquippedStack(slot);
                if (!stack.isEmpty() && !stack.shouldBreak()) {
                    stack.applyAttributeModifiers(slot, (attribute, modifier) -> include(damage, attribute, modifier));
                }
            }

            return (float)damage.getValue() > 0.0F;
        }

        private static void include(EntityAttributeInstance damage, RegistryEntry<EntityAttribute> attribute, EntityAttributeModifier modifier) {
            if (EntityAttributes.ATTACK_DAMAGE.equals(attribute)) {
                damage.removeModifier(modifier.comp_2447());
                damage.addTemporaryModifier(modifier);
            }
        }

        public static int confirmWindow(MinecraftClient mc, ClientPlayerEntity player) {
            return MathHelper.clamp(rttTicks(mc, player) + 2, 4, 20);
        }

        public static int rttTicks(MinecraftClient mc, ClientPlayerEntity player) {
            return measuredRtt > 0.0F ? Math.round(measuredRtt) : latencyMs(mc, player) / 50 + 1;
        }

        public static void notePlace(ClientPlayerEntity player, BlockPos base) {
            ObjectIterator<it.unimi.dsi.fastutil.longs.Long2IntMap.Entry> iterator = PLACED_AT.long2IntEntrySet().iterator();

            while (iterator.hasNext()) {
                int age = player.age - ((it.unimi.dsi.fastutil.longs.Long2IntMap.Entry)iterator.next()).getIntValue();
                if (age < 0 || age > 20) {
                    iterator.remove();
                }
            }

            PLACED_AT.put(base.asLong(), player.age);
        }

        public static void noteSpawn(ClientPlayerEntity player, BlockPos base) {
            long key = base.asLong();
            if (PLACED_AT.containsKey(key)) {
                int ticks = player.age - PLACED_AT.remove(key);
                if (ticks > 0 && ticks <= 20) {
                    measuredRtt = measuredRtt > 0.0F ? measuredRtt + (ticks - measuredRtt) * 0.25F : ticks;
                }
            }
        }

        public static boolean placing(ClientPlayerEntity player, BlockPos base, int window) {
            long key = base.asLong();
            return PLACED_AT.containsKey(key) && sent(player, PLACED_AT.get(key), window);
        }

        public static boolean anyPlacing(ClientPlayerEntity player, int window) {
            IntIterator var2 = PLACED_AT.values().iterator();

            while (var2.hasNext()) {
                int tick = (Integer)var2.next();
                if (sent(player, tick, window)) {
                    return true;
                }
            }

            return false;
        }

        public static List<Box> reservedBoxes(ClientPlayerEntity player, int window) {
            List<Box> boxes = new ArrayList<>();

            for (EndCrystalEntity crystal : player.getEntityWorld().getNonSpectatingEntities(EndCrystalEntity.class, player.getBoundingBox().expand(12.0))) {
                if (crystal.isAlive()) {
                    boxes.add(crystal.getBoundingBox());
                }
            }

            ObjectIterator var5 = PLACED_AT.long2IntEntrySet().iterator();

            while (var5.hasNext()) {
                it.unimi.dsi.fastutil.longs.Long2IntMap.Entry entry = (it.unimi.dsi.fastutil.longs.Long2IntMap.Entry)var5.next();
                if (sent(player, entry.getIntValue(), window)) {
                    boxes.add(boxOn(BlockPos.fromLong(entry.getLongKey())));
                }
            }

            return boxes;
        }

        private static boolean sent(ClientPlayerEntity player, int tick, int window) {
            int age = player.age - tick;
            return age >= 0 && age < window;
        }

        public static int humanGap() {
            double roll = ThreadLocalRandom.current().nextDouble();
            return roll < 0.7 ? 2 : (roll < 0.95 ? 3 : 4);
        }

        public static void forgetRtt() {
            PLACED_AT.clear();
            measuredRtt = 0.0F;
        }

        private static int latencyMs(MinecraftClient mc, ClientPlayerEntity player) {
            ClientPlayNetworkHandler connection = mc.getNetworkHandler();
            if (connection == null) {
                return 0;
            } else {
                PlayerListEntry info = connection.getPlayerListEntry(player.getUuid());
                return info == null ? 0 : Math.max(info.getLatency(), 0);
            }
        }

        public static boolean isKeyDown(MinecraftClient mc, int key) {
            if (!Bridge.isBindable(key)) {
                return false;
            } else {
                return key >= 1000 ? GLFW.glfwGetMouseButton(mc.getWindow().getHandle(), key - 1000) == 1 : Bridge.isKeyDown(mc.getWindow(), key);
            }
        }

        public static boolean isPhysicallyDown(MinecraftClient mc, KeyBinding mapping) {
            Key key;
            try {
                key = InputUtil.fromTranslationKey(mapping.getBoundKeyTranslationKey());
            } catch (IllegalArgumentException var4) {
                return false;
            }

            int value = key.getCode();
            if (value < 0) {
                return false;
            } else {
                return switch (key.getCategory()) {
                    case MOUSE -> GLFW.glfwGetMouseButton(mc.getWindow().getHandle(), value) == 1;
                    case KEYSYM -> Bridge.isKeyDown(mc.getWindow(), value);
                    default -> false;
                };
            }
        }
    }

    public static final class CrystalDamage {
        private static final double REACH = 12.0;
        private static final float SELF_SCALE = 1.15F;
        private static final float SELF_MARGIN = 2.0F;
        private static final EquipmentSlot[] ARMOR = new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

        private CrystalDamage() {
        }

        public static float estimate(Vec3d center, LivingEntity entity) {
            return new CrystalDamage.Victim(entity, Vec3d.ZERO).damage(center);
        }

        public static float estimate(Vec3d center, LivingEntity entity, float power, BlockPos ignored) {
            return new CrystalDamage.Victim(entity, Vec3d.ZERO).damage(center, power, ignored);
        }

        public static float health(LivingEntity entity) {
            return entity.getHealth() + entity.getAbsorptionAmount();
        }

        public static boolean endangers(PlayerEntity self, float damage) {
            return !self.isCreative() && damage * 1.15F + 2.0F >= health(self);
        }

        private static float falloff(double exposure) {
            return falloff(exposure, 12.0);
        }

        private static float falloff(double exposure, double diameter) {
            return (float)((exposure * exposure + exposure) / 2.0 * 7.0 * diameter + 1.0);
        }

        private static float protection(LivingEntity entity) {
            Registry<Enchantment> enchantments = entity.getRegistryManager().getOrThrow(RegistryKeys.ENCHANTMENT);
            int total = 0;

            for (EquipmentSlot slot : ARMOR) {
                ItemStack stack = entity.getEquippedStack(slot);
                if (!stack.isEmpty()) {
                    total += level(enchantments, Enchantments.PROTECTION, stack) + 2 * level(enchantments, Enchantments.BLAST_PROTECTION, stack);
                }
            }

            return total;
        }

        private static int level(Registry<Enchantment> enchantments, RegistryKey<Enchantment> key, ItemStack stack) {
            return enchantments.getOptional(key).map(holder -> EnchantmentHelper.getLevel(holder, stack)).orElse(0);
        }
        private record Blast(Vec3d center, BlockPos ignored) {
        }
        public static final class Victim {
            private final LivingEntity entity;
            private final Vec3d position;
            private final Box box;
            private final DamageSource source;
            private final float armor;
            private final float toughness;
            private final float protection;
            private final float resistance;
            private final BlocksAttacksComponent shield;
            private final Map<Vec3d, Float> exposures = new HashMap<>();
            private final Map<CrystalDamage.Blast, Float> blastExposures = new HashMap<>();

            public Victim(LivingEntity entity, Vec3d offset) {
                this.entity = entity;
                this.position = entity.getEntityPos().add(offset);
                this.box = entity.getBoundingBox().offset(offset);
                this.source = entity.getDamageSources().explosion(null, null);
                this.armor = entity.getArmor();
                this.toughness = (float)entity.getAttributeValue(EntityAttributes.ARMOR_TOUGHNESS);
                this.protection = CrystalDamage.protection(entity);
                StatusEffectInstance effect = entity.getStatusEffect(StatusEffects.RESISTANCE);
                this.resistance = effect == null ? 1.0F : Math.max(25 - (effect.getAmplifier() + 1) * 5, 0) / 25.0F;
                ItemStack blocking = entity.getBlockingItem();
                this.shield = blocking == null ? null : blocking.get(DataComponentTypes.BLOCKS_ATTACKS);
            }

            public LivingEntity entity() {
                return this.entity;
            }

            public float damage(Vec3d center) {
                return this.damage(center, false);
            }

            public float damage(Vec3d center, boolean baseToCome) {
                return this.reduce(this.raw(center, baseToCome));
            }

            public float raw(Vec3d center, boolean baseToCome) {
                double distance = Math.sqrt(this.position.squaredDistanceTo(center)) / 12.0;
                if (distance > 1.0) {
                    return 0.0F;
                } else {
                    float damage = this.scaled(CrystalDamage.falloff((1.0 - distance) * this.exposure(center, baseToCome)));
                    return damage - this.blocked(center, damage);
                }
            }

            public float reduce(float raw) {
                float damage = DamageUtil.getDamageLeft(this.entity, raw, this.source, this.armor, this.toughness);
                return DamageUtil.getInflictedDamage(damage * this.resistance, this.protection);
            }

            public float damage(Vec3d center, float power, BlockPos ignored) {
                return this.reduce(this.raw(center, power, ignored));
            }

            public float raw(Vec3d center, float power, BlockPos ignored) {
                double diameter = power * 2.0;
                double distance = Math.sqrt(this.position.squaredDistanceTo(center)) / diameter;
                if (distance > 1.0) {
                    return 0.0F;
                } else {
                    float damage = this.scaled(CrystalDamage.falloff((1.0 - distance) * this.blastExposure(center, ignored), diameter));
                    return damage - this.blocked(center, damage);
                }
            }

            private float blocked(Vec3d center, float damage) {
                if (this.shield != null && !(damage <= 0.0F)) {
                    Vec3d facing = this.entity.getRotationVector(0.0F, this.entity.getHeadYaw());
                    Vec3d toward = center.subtract(this.position);
                    Vec3d flat = new Vec3d(toward.x, 0.0, toward.z).normalize();
                    double angle = Math.acos(MathHelper.clamp(flat.dotProduct(facing), -1.0, 1.0));
                    return this.shield.getDamageReductionAmount(this.source, damage, angle);
                } else {
                    return 0.0F;
                }
            }

            public float upperBound(Vec3d center) {
                double distance = Math.sqrt(this.position.squaredDistanceTo(center)) / 12.0;
                return distance > 1.0 ? 0.0F : this.reduce(this.scaled(CrystalDamage.falloff(1.0 - distance)));
            }

            public float upperBound(Vec3d center, float power) {
                double diameter = power * 2.0;
                double distance = Math.sqrt(this.position.squaredDistanceTo(center)) / diameter;
                return distance > 1.0 ? 0.0F : this.reduce(this.scaled(CrystalDamage.falloff(1.0 - distance, diameter)));
            }

            private float exposure(Vec3d center, boolean baseToCome) {
                Float known = this.exposures.get(center);
                if (known != null) {
                    return known;
                } else {
                    Box base = baseToCome ? new Box(BlockPos.ofFloored(center.x, center.y - 0.5, center.z)) : null;
                    float seen = !this.openAir(center, null) || base != null && this.hull(center).intersects(base) ? this.seenPercent(center, base, null) : 1.0F;
                    this.exposures.put(center, seen);
                    return seen;
                }
            }

            private float blastExposure(Vec3d center, BlockPos ignored) {
                CrystalDamage.Blast key = new CrystalDamage.Blast(center, ignored);
                Float known = this.blastExposures.get(key);
                if (known != null) {
                    return known;
                } else {
                    float seen = this.openAir(center, ignored) ? 1.0F : this.seenPercent(center, null, ignored);
                    this.blastExposures.put(key, seen);
                    return seen;
                }
            }

            private Box hull(Vec3d center) {
                return this.box.union(new Box(center, center));
            }

            private boolean openAir(Vec3d center, BlockPos ignored) {
                World level = this.entity.getEntityWorld();
                ShapeContext context = ShapeContext.of(this.entity);
                int minX = MathHelper.floor(Math.min(this.box.minX, center.x));
                int minY = MathHelper.floor(Math.min(this.box.minY, center.y));
                int minZ = MathHelper.floor(Math.min(this.box.minZ, center.z));
                int maxX = MathHelper.floor(Math.max(this.box.maxX, center.x));
                int maxY = MathHelper.floor(Math.max(this.box.maxY, center.y));
                int maxZ = MathHelper.floor(Math.max(this.box.maxZ, center.z));
                Mutable pos = new Mutable();

                for (int x = minX; x <= maxX; x++) {
                    for (int y = minY; y <= maxY; y++) {
                        for (int z = minZ; z <= maxZ; z++) {
                            pos.set(x, y, z);
                            if (!pos.equals(ignored) && !level.getBlockState(pos).getCollisionShape(level, pos, context).isEmpty()) {
                                return false;
                            }
                        }
                    }
                }

                return true;
            }

            private float seenPercent(Vec3d center, Box base, BlockPos ignored) {
                double stepX = 1.0 / ((this.box.maxX - this.box.minX) * 2.0 + 1.0);
                double stepY = 1.0 / ((this.box.maxY - this.box.minY) * 2.0 + 1.0);
                double stepZ = 1.0 / ((this.box.maxZ - this.box.minZ) * 2.0 + 1.0);
                double offsetX = (1.0 - Math.floor(1.0 / stepX) * stepX) / 2.0;
                double offsetZ = (1.0 - Math.floor(1.0 / stepZ) * stepZ) / 2.0;
                if (!(stepX < 0.0) && !(stepY < 0.0) && !(stepZ < 0.0)) {
                    World level = this.entity.getEntityWorld();
                    int seen = 0;
                    int total = 0;

                    for (double fx = 0.0; fx <= 1.0; fx += stepX) {
                        for (double fy = 0.0; fy <= 1.0; fy += stepY) {
                            for (double fz = 0.0; fz <= 1.0; fz += stepZ) {
                                Vec3d from = new Vec3d(
                                    MathHelper.lerp(fx, this.box.minX, this.box.maxX) + offsetX,
                                    MathHelper.lerp(fy, this.box.minY, this.box.maxY),
                                    MathHelper.lerp(fz, this.box.minZ, this.box.maxZ) + offsetZ
                                );
                                BlockHitResult hit = level.raycast(new RaycastContext(from, center, ShapeType.COLLIDER, FluidHandling.NONE, this.entity));
                                if ((hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(ignored)) && (base == null || !throughBlock(base, from, center))) {
                                    seen++;
                                }

                                total++;
                            }
                        }
                    }

                    return (float)seen / total;
                } else {
                    return 0.0F;
                }
            }

            private static boolean throughBlock(Box block, Vec3d from, Vec3d to) {
                Vec3d end = new Vec3d(MathHelper.lerp(1.0E-7, to.x, from.x), MathHelper.lerp(1.0E-7, to.y, from.y), MathHelper.lerp(1.0E-7, to.z, from.z));
                return block.contains(from) || block.raycast(from, end).isPresent();
            }

            private float scaled(float damage) {
                if (!(this.entity instanceof PlayerEntity)) {
                    return damage;
                } else {
                    return switch (this.entity.getEntityWorld().getDifficulty()) {
                        case PEACEFUL -> 0.0F;
                        case EASY -> Math.min(damage / 2.0F + 1.0F, damage);
                        case NORMAL -> damage;
                        case HARD -> damage * 1.5F;
                    };
                }
            }
        }
    }

    public static final class Combo {
        public static final double TARGET_RANGE = 10.0;
        public static final int MAX_TARGETS = 3;
        public static final float LETHAL_RANK = 1000.0F;
        public static final float POP_RANK = 500.0F;
        public static final float SELF_WEIGHT = 0.5F;
        public static final float ANCHOR_EDGE = 1.0F;
        private static final float BLAST_PROOF = 600.0F;
        private static final double FOCUS_BONUS = 2.0;
        private static final double WEAK_BONUS = 2.0;
        private static final float WEAK_HEALTH = 10.0F;
        private static final double MAX_STEP_SQR = 1.0;
        private static final double GRAVITY = 0.08;
        private static final double AIR_DRAG = 0.98;
        private static final Combo.Kind[] SETUP = new Combo.Kind[]{Combo.Kind.CHARGE, Combo.Kind.CRYSTAL, Combo.Kind.OBSIDIAN, Combo.Kind.ANCHOR};
        private static final Map<LivingEntity, Combo.Track> TRACKS = new WeakHashMap<>();
        private static final double PREFER_BONUS = 6.0;
        private static LivingEntity focus;
        private static LivingEntity preferred;
        private static int preferredUntil;
        private static LivingEntity flying;
        private static IntFunction<Vec3d> flight;
        private static int flightUntil;

        private Combo() {
        }

        public static List<LivingEntity> enemies(MinecraftClient mc, ClientPlayerEntity player) {
            List<LivingEntity> enemies = new ArrayList<>();

            for (AbstractClientPlayerEntity other : mc.world.getPlayers()) {
                if (MeleeAttacks.isEnemy(player, other) && player.squaredDistanceTo(other) < 100.0) {
                    enemies.add(other);
                }
            }

            LivingEntity chosen = player.age <= preferredUntil ? preferred : null;
            enemies.sort(
                Comparator.comparingDouble(
                    enemy -> player.distanceTo(enemy)
                        - (enemy == focus ? 2.0 : 0.0)
                        - (enemy == chosen ? 6.0 : 0.0)
                        - (CrystalDamage.health(enemy) <= 10.0F ? 2.0 : 0.0)
                )
            );
            focus = enemies.isEmpty() ? null : enemies.get(0);
            return enemies.size() > 3 ? enemies.subList(0, 3) : enemies;
        }

        public static void prefer(ClientPlayerEntity player, LivingEntity enemy) {
            preferred = enemy;
            preferredUntil = player.age + 2;
        }

        public static void flight(ClientPlayerEntity player, LivingEntity enemy, IntFunction<Vec3d> guess) {
            flying = enemy;
            flight = guess;
            flightUntil = player.age + 2;
        }

        public static List<LivingEntity> friends(MinecraftClient mc, ClientPlayerEntity player) {
            List<LivingEntity> friends = new ArrayList<>();

            for (AbstractClientPlayerEntity other : mc.world.getPlayers()) {
                if (other != player && other.isAlive() && MeleeAttacks.isFriend(other) && player.squaredDistanceTo(other) < 100.0) {
                    friends.add(other);
                }
            }

            return friends;
        }

        public static Vec3d lead(LivingEntity entity, int ticks) {
            PositionInterpolator handler = entity.getInterpolator();
            Vec3d server = handler == null ? entity.getEntityPos() : handler.getLerpedPos();
            Vec3d lag = server.subtract(entity.getEntityPos());
            int ahead = ticks;
            Vec3d velocity;
            if (entity instanceof ClientPlayerEntity) {
                velocity = entity.getEntityPos().subtract(entity.lastX, entity.lastY, entity.lastZ);
            } else {
                Combo.Track track = TRACKS.computeIfAbsent(entity, ignored -> new Combo.Track());
                track.note(entity, server);
                velocity = track.velocity(entity);
                ahead = ticks + Math.min(track.age(entity), entity.getType().getTrackTickInterval());
                Vec3d flown = flown(entity, ticks);
                if (flown != null) {
                    return flown;
                }
            }

            return ticks > 0 && !(velocity.horizontalLengthSquared() > 1.0) ? lag.add(travel(entity, server, velocity, ahead)) : lag;
        }

        private static Vec3d flown(LivingEntity entity, int ticks) {
            ClientPlayerEntity self = MinecraftClient.getInstance().player;
            return ticks > 0 && entity == flying && flight != null && self != null && self.age <= flightUntil ? flight.apply(ticks) : null;
        }

        private static Vec3d travel(LivingEntity entity, Vec3d from, Vec3d velocity, int ticks) {
            Box box = entity.getBoundingBox().offset(from.subtract(entity.getEntityPos()));
            boolean floating = entity.isGliding() || entity.isInFluid() || entity.isClimbing() || entity.hasNoGravity() || entity.hasVehicle();
            double x = velocity.x;
            double y = velocity.y;
            double z = velocity.z;
            Vec3d moved = Vec3d.ZERO;

            for (int tick = 0; tick < ticks; tick++) {
                if (!floating) {
                    y = (y - 0.08) * 0.98;
                }

                Vec3d step = Entity.adjustMovementForCollisions(entity, new Vec3d(x, y, z), box, entity.getEntityWorld(), List.of());
                if (step.x != x) {
                    x = 0.0;
                }

                if (step.y != y) {
                    y = 0.0;
                }

                if (step.z != z) {
                    z = 0.0;
                }

                box = box.offset(step);
                moved = moved.add(step);
            }

            return moved;
        }

        public static boolean inHole(LivingEntity target) {
            BlockPos feet = target.getBlockPos();

            for (Direction side : Direction.Type.HORIZONTAL) {
                BlockState state = target.getEntityWorld().getBlockState(feet.offset(side));
                if (state.getBlock().getBlastResistance() < 600.0F) {
                    return false;
                }
            }

            return true;
        }

        public static boolean kills(float effective, LivingEntity target) {
            return effective >= CrystalDamage.health(target);
        }

        public static float value(float effective, LivingEntity target) {
            float health = CrystalDamage.health(target);
            float rank = effective < health ? 0.0F : (target.isHolding(Items.TOTEM_OF_UNDYING) ? 500.0F : 1000.0F);
            return Math.min(effective, health) + rank;
        }

        public static Combo.Shot pick(List<Combo.Shot> shots) {
            Combo.Shot crystal = best(shots, Combo.Kind.BREAK);
            Combo.Shot anchor = best(shots, Combo.Kind.DETONATE);
            if (crystal == null && anchor == null) {
                for (Combo.Kind kind : SETUP) {
                    Combo.Shot shot = best(shots, kind);
                    if (shot != null) {
                        return shot;
                    }
                }

                return null;
            } else {
                boolean anchorWins = crystal == null || anchor != null && (anchor.value() > crystal.value() + 1.0F || anchor.kills() && !crystal.kills());
                return anchorWins ? anchor : crystal;
            }
        }

        private static Combo.Shot best(List<Combo.Shot> shots, Combo.Kind kind) {
            Combo.Shot best = null;

            for (Combo.Shot shot : shots) {
                if (shot.kind() == kind && (best == null || shot.value() > best.value() || shot.value() == best.value() && shot.readyIn() < best.readyIn())) {
                    best = shot;
                }
            }

            return best;
        }
        public static enum Kind {
            BREAK,
            CRYSTAL,
            OBSIDIAN,
            ANCHOR,
            CHARGE,
            DETONATE;
        }
        public record Shot(Combo.Kind kind, Vec3d aim, int route, float value, boolean kills, int readyIn, Object plan) {
        }
        private static final class Track {
            private Vec3d last;
            private int lastAt;
            private int sampledAt;
            private Vec3d velocity = Vec3d.ZERO;

            public void note(LivingEntity entity, Vec3d server) {
                int now = entity.age;
                if (now < this.sampledAt) {
                    this.last = null;
                }

                boolean watched = now - this.sampledAt <= 1;
                this.sampledAt = now;
                if (!server.equals(this.last)) {
                    int interval = entity.getType().getTrackTickInterval();
                    int span = watched ? interval : Math.max(interval, now - this.lastAt);
                    this.velocity = this.last == null ? Vec3d.ZERO : server.subtract(this.last).multiply(1.0 / span);
                    this.last = server;
                    this.lastAt = now;
                }
            }

            public int age(LivingEntity entity) {
                return entity.age - this.lastAt;
            }

            public Vec3d velocity(LivingEntity entity) {
                return this.age(entity) > entity.getType().getTrackTickInterval() + 1 ? Vec3d.ZERO : this.velocity;
            }
        }
    }

    public static final class HurtClock {
        private static final int NEVER = -1000;
        private static final int WINDOW = 10;
        private static final int MAX_WAIT = 20;
        private static final int MAX_MARGIN = 2;
        private static final int RELAX_STREAK = 8;
        private static final int REMOVE_GRACE = 3;
        private static final double ANCHOR_MATCH_SQR = 0.25;
        private static final Int2ObjectOpenHashMap<HurtClock.Mark> MARKS = new Int2ObjectOpenHashMap();
        private static ClientPlayerEntity lastPlayer;
        private static World lastLevel;
        private static Packet<?> lastPacket;
        private static int now;
        private static int margin;
        private static int streak;

        private HurtClock() {
        }

        public static void note(ClientPlayerEntity player, Packet<?> packet) {
            if (packet != lastPacket) {
                lastPacket = packet;
                if (packet instanceof BundleS2CPacket bundle) {
                    for (Packet<?> inner : bundle.getPackets()) {
                        handle(player, inner);
                    }
                } else {
                    handle(player, packet);
                }
            }
        }

        public static void tick(ClientPlayerEntity player) {
            now = player.age;
            if (player != lastPlayer || player.getEntityWorld() != lastLevel) {
                MARKS.clear();
                margin = 0;
                streak = 0;
                lastPlayer = player;
                lastLevel = player.getEntityWorld();
            }

            ObjectIterator<Int2ObjectMap.Entry<HurtClock.Mark>> iterator = MARKS.int2ObjectEntrySet().iterator();

            while (iterator.hasNext()) {
                Int2ObjectMap.Entry<HurtClock.Mark> entry = (Int2ObjectMap.Entry<HurtClock.Mark>)iterator.next();
                if (lastLevel.getEntityById(entry.getIntKey()) instanceof LivingEntity target && target.isAlive()) {
                    HurtClock.Mark mark = (HurtClock.Mark)entry.getValue();
                    if (mark.removedAt != -1000 && !mark.confirmed && now - mark.removedAt > 3) {
                        margin = Math.min(2, margin + 1);
                        streak = 0;
                        mark.shotTick = -1000;
                        mark.removedAt = -1000;
                    }
                } else {
                    iterator.remove();
                }
            }
        }

        public static boolean freshAt(LivingEntity target, int ahead, int lead) {
            if (target.timeUntilRegen - ahead - lead > 10) {
                return false;
            } else {
                HurtClock.Mark mark = (HurtClock.Mark)MARKS.get(target.getId());
                return mark == null || mark.shotTick == -1000 || now + ahead - mark.shotTick >= 10 + margin;
            }
        }

        public static int opensIn(LivingEntity target, int lead) {
            for (int ahead = 0; ahead < 20; ahead++) {
                if (freshAt(target, ahead, lead)) {
                    return ahead;
                }
            }

            return 20;
        }

        public static float effective(CrystalDamage.Victim victim, float raw, int ahead, int lead) {
            LivingEntity target = victim.entity();
            if (freshAt(target, ahead, lead)) {
                return victim.reduce(raw);
            } else {
                HurtClock.Mark mark = (HurtClock.Mark)MARKS.get(target.getId());
                float last = mark == null ? Float.MAX_VALUE : mark.lastRaw;
                return raw > last ? victim.reduce(raw - last) : 0.0F;
            }
        }

        public static void shot(ClientPlayerEntity player, LivingEntity target, float raw, Object key, int lead) {
            HurtClock.Mark mark = (HurtClock.Mark)MARKS.computeIfAbsent(target.getId(), id -> new HurtClock.Mark());
            if (freshAt(target, 0, lead)) {
                mark.shotTick = player.age;
                mark.shotRaw = raw;
                mark.lastRaw = raw;
                mark.shotKey = key;
                mark.confirmed = false;
                mark.removedAt = -1000;
            } else {
                mark.lastRaw = Math.max(mark.lastRaw, raw);
            }
        }

        private static void handle(ClientPlayerEntity player, Packet<?> packet) {
            if (packet instanceof EntityDamageS2CPacket damage) {
                damaged(player, damage);
            } else if (packet instanceof EntitiesDestroyS2CPacket remove) {
                removed(remove.getEntityIds());
            }
        }

        private static void damaged(ClientPlayerEntity player, EntityDamageS2CPacket packet) {
            if (player.getEntityWorld().getEntityById(packet.comp_1267()) instanceof PlayerEntity target && MeleeAttacks.isEnemy(player, target)) {
                HurtClock.Mark mark = (HurtClock.Mark)MARKS.computeIfAbsent(target.getId(), id -> new HurtClock.Mark());
                if (mark.shotTick != -1000 && !mark.confirmed && ours(player, mark, packet)) {
                    mark.lastRaw = mark.shotRaw;
                    mark.confirmed = true;
                    if (mark.shotKey instanceof Integer && ++streak >= 8) {
                        margin = Math.max(0, margin - 1);
                        streak = 0;
                    }
                } else {
                    RegistryEntry<DamageType> type = packet.comp_1268();
                    mark.shotTick = -1000;
                    mark.removedAt = -1000;
                    mark.lastRaw = !type.matchesKey(DamageTypes.PLAYER_ATTACK) && !type.matchesKey(DamageTypes.MOB_ATTACK) ? Float.MAX_VALUE : 0.0F;
                }
            }
        }

        private static boolean ours(ClientPlayerEntity player, HurtClock.Mark mark, EntityDamageS2CPacket packet) {
            RegistryEntry<DamageType> type = packet.comp_1268();
            return type.matchesKey(DamageTypes.PLAYER_EXPLOSION)
                ? packet.comp_1269() == player.getId() && mark.shotKey instanceof Integer crystal && packet.comp_1270() == crystal
                : type.matchesKey(DamageTypes.BAD_RESPAWN_POINT)
                    && mark.shotKey instanceof Vec3d center
                    && packet.comp_1271().filter(at -> at.squaredDistanceTo(center) < 0.25).isPresent();
        }

        private static void removed(IntList ids) {
            ObjectIterator var1 = MARKS.values().iterator();

            while (var1.hasNext()) {
                HurtClock.Mark mark = (HurtClock.Mark)var1.next();
                if (mark.shotTick != -1000 && !mark.confirmed && mark.shotKey instanceof Integer crystal && ids.contains(crystal)) {
                    mark.removedAt = now;
                }
            }
        }
        private static final class Mark {
            float lastRaw = Float.MAX_VALUE;
            int shotTick = -1000;
            float shotRaw;
            Object shotKey;
            boolean confirmed;
            int removedAt = -1000;
        }
    }

    public static final class LootGuard {
        private static final double HALF_WIDTH = 8.0;
        private static final double HALF_HEIGHT = 4.0;
        private static final double WATCH_RANGE = 16.0;
        private static final double LOADED_RANGE = 32.0;
        private static final long OTHER_MS = 60000L;
        private static final long OWN_MS = 300000L;
        private static final long EMPTY_GRACE_MS = 3000L;
        private static final List<LootGuard.Spot> SPOTS = new ArrayList<>();
        private static final IntSet SEEN = new IntOpenHashSet();
        private static RegistryKey<World> dimension;
        private static ClientPlayerEntity lastPlayer;
        private static int lastTick = -1;
        private static boolean selfDead;

        private LootGuard() {
        }

        public static void update(ClientWorld level, ClientPlayerEntity player) {
            if (player != lastPlayer || player.age != lastTick) {
                lastPlayer = player;
                lastTick = player.age;
                dimension = level.getRegistryKey();
                long now = Util.getMeasuringTimeMs();
                if (player.isDead()) {
                    if (!selfDead) {
                        SPOTS.add(new LootGuard.Spot(dimension, player.getEntityPos(), now, now + 300000L));
                    }

                    selfDead = true;
                } else {
                    selfDead = false;
                }

                SEEN.removeIf(id -> level.getEntityById(id) == null);

                for (PlayerEntity other : level.getPlayers()) {
                    if (other != player && other.isDead() && SEEN.add(other.getId()) && other.distanceTo(player) <= 16.0) {
                        SPOTS.add(new LootGuard.Spot(dimension, other.getEntityPos(), now, now + 60000L));
                    }
                }

                SPOTS.removeIf(
                    spot -> now > spot.until()
                        || spot.dimension() == dimension
                            && now - spot.since() > 3000L
                            && spot.at().distanceTo(player.getEntityPos()) <= 32.0
                            && level.getNonSpectatingEntities(ItemEntity.class, spot.box()).isEmpty()
                );
            }
        }

        public static boolean near(Vec3d center) {
            for (LootGuard.Spot spot : SPOTS) {
                if (spot.dimension() == dimension && spot.box().contains(center)) {
                    return true;
                }
            }

            return false;
        }
        private record Spot(RegistryKey<World> dimension, Vec3d at, long since, long until) {
            public Box box() {
                return new Box(this.at.x - 8.0, this.at.y - 4.0, this.at.z - 8.0, this.at.x + 8.0, this.at.y + 4.0, this.at.z + 8.0);
            }
        }
    }

    public static final class ShotView {
        private static final long SLIDE_MS = 120L;
        private static final long HOLD_MS = 150L;
        private static final long FADE_MS = 350L;
        private static final float FILL_ALPHA = 0.22F;
        private static final float LINE_WIDTH = 1.5F;
        private static final double LABEL_RISE = 0.25;
        private Box from;
        private Box to;
        private long movedAt;
        private long shownAt;
        private int color;
        private float damage;
        private float selfDamage;

        public void show(Box box, int color, float damage, float selfDamage) {
            long now = System.currentTimeMillis();
            if (!this.showing(now)) {
                this.from = box;
                this.movedAt = now;
            } else if (!box.equals(this.to)) {
                this.from = this.box(now);
                this.movedAt = now;
            }

            this.to = box;
            this.shownAt = now;
            this.color = color;
            this.damage = damage;
            this.selfDamage = selfDamage;
        }

        public void clear() {
            this.to = null;
        }

        public boolean showing() {
            return this.showing(System.currentTimeMillis());
        }

        /** The target box: outline at full colour, fill at a fifth of it, gliding between spots. */
        public void draw(Renderer3D renderer) {
            long now = System.currentTimeMillis();
            if (this.showing(now)) {
                float alpha = this.alpha(now);
                renderer.box(this.box(now), color(fade(this.color, alpha * 0.22F)), color(fade(this.color, alpha)), ShapeMode.Both, 0);
            }
        }

        private static Color color(int argb) {
            return new Color((argb >> 16) & 255, (argb >> 8) & 255, argb & 255, (argb >>> 24) & 255);
        }

        /** Damage to the target and to you, floating above the box. Call from a 2D render event. */
        public void label() {
            long now = System.currentTimeMillis();
            if (this.showing(now)) {
                Box box = this.box(now);
                Vector3d top = new Vector3d(box.getCenter().x, box.maxY + 0.25, box.getCenter().z);
                if (NametagUtils.to2D(top, 1.0)) {
                    float alpha = this.alpha(now);
                    String primary = String.format(Locale.ROOT, "%.1f", this.damage);
                    String secondary = String.format(Locale.ROOT, "self %.1f", this.selfDamage);
                    TextRenderer text = TextRenderer.get();
                    NametagUtils.begin(top);
                    text.begin(1.0, false, true);
                    double w1 = text.getWidth(primary, true);
                    double w2 = text.getWidth(secondary, true);
                    double gap = 6.0;
                    double x = -(w1 + gap + w2) / 2.0;
                    double y = -text.getHeight(true);
                    text.render(primary, x, y, new Color(255, 255, 255, Math.round(255 * alpha)), true);
                    text.render(secondary, x + w1 + gap, y, new Color(235, 235, 235, Math.round(255 * alpha)), true);
                    text.end();
                    NametagUtils.end();
                }
            }
        }

        private boolean showing(long now) {
            return this.to != null && this.alpha(now) > 0.0F;
        }

        private float alpha(long now) {
            long idle = now - this.shownAt - 150L;
            return idle <= 0L ? 1.0F : Math.max(0.0F, 1.0F - (float)idle / 350.0F);
        }

        private Box box(long now) {
            float t = Math.min(1.0F, (float)(now - this.movedAt) / 120.0F);
            float eased = 1.0F - (1.0F - t) * (1.0F - t) * (1.0F - t);
            return new Box(this.from.getMinPos().lerp(this.to.getMinPos(), eased), this.from.getMaxPos().lerp(this.to.getMaxPos(), eased));
        }

        private static int fade(int argb, float alpha) {
            return Math.round((argb >>> 24) * alpha) << 24 | argb & 16777215;
        }
    }

    public static final class AnchorGuard {
        public static final float BLAST_POWER = 5.0F;
        private static final double MIN_SHADE = 0.15;
        private static final double FACE_INSET = 0.3;
        private static final double AIM_INSET = 0.1;

        private AnchorGuard() {
        }

        public static AnchorGuard.Spot find(ClientWorld level, ClientPlayerEntity player, BlockPos anchor, Vec3d sightline) {
            Vec3d blast = Vec3d.ofCenter(anchor);
            Box body = player.getBoundingBox();
            List<Vec3d> points = bodyPoints(body);
            List<Vec3d> open = new ArrayList<>(points.size());

            for (Vec3d point : points) {
                BlockHitResult hit = level.raycast(new RaycastContext(point, blast, ShapeType.COLLIDER, FluidHandling.NONE, player));
                if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(anchor)) {
                    open.add(point);
                }
            }

            BlockPos feet = player.getBlockPos();
            if (open.size() < Math.ceil(points.size() * 0.15)) {
                return new AnchorGuard.Spot(feet, null, null, null);
            } else {
                int needed = (int)Math.ceil(open.size() * 0.15);
                Vec3d eye = player.getEyePos();
                Set<BlockPos> around = new LinkedHashSet<>();

                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx != 0 || dz != 0) {
                            around.add(feet.add(dx, 0, dz));
                        }
                    }
                }

                for (Direction side : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
                    around.add(anchor.offset(side));
                }

                List<AnchorGuard.Cell> cells = new ArrayList<>(around.size());

                for (BlockPos pos : around) {
                    Box box = new Box(pos);
                    if (!pos.equals(anchor) && !box.intersects(body) && !box.raycast(eye, sightline).isPresent()) {
                        int shade = shade(box, blast, open);
                        if (shade >= needed) {
                            cells.add(new AnchorGuard.Cell(pos, shade, box.getCenter().squaredDistanceTo(blast)));
                        }
                    }
                }

                cells.sort(Comparator.comparingInt(AnchorGuard.Cell::shade).reversed().thenComparingDouble(AnchorGuard.Cell::distance));

                for (AnchorGuard.Cell cell : cells) {
                    BlockState state = level.getBlockState(cell.pos());
                    if (state.isReplaceable()) {
                        AnchorGuard.Spot spot = state.getOutlineShape(level, cell.pos()).isEmpty()
                            ? supportFor(level, player, eye, cell.pos())
                            : direct(level, player, eye, cell.pos(), state);
                        if (spot != null) {
                            return spot;
                        }
                    }
                }

                return null;
            }
        }

        public static BlockHitResult hitAlong(ClientWorld level, ClientPlayerEntity player, Rotation look, AnchorGuard.Spot spot) {
            BlockHitResult hit = trace(level, player, look);
            if (hit == null || !hit.getBlockPos().equals(spot.support())) {
                return null;
            } else if (spot.face() != null && hit.getSide() != spot.face()) {
                return null;
            } else {
                BlockPos placed = Crystals.placedObsidian(level, player, hit, level.getBlockState(spot.support()));
                return spot.pos().equals(placed) ? hit : null;
            }
        }

        public static BlockHitResult anchorHit(ClientWorld level, ClientPlayerEntity player, BlockPos anchor) {
            Rotation sent = ServerRotation.sent();
            BlockHitResult hit = sent == null ? null : trace(level, player, sent);
            return hit != null && hit.getBlockPos().equals(anchor) ? hit : null;
        }

        public static boolean isGuardBlock(ItemStack stack) {
            if (stack.getItem() instanceof BlockItem item) {
                Block block = item.getBlock();
                return !(block instanceof BlockEntityProvider) && !(block instanceof FallingBlock) && block != Blocks.RESPAWN_ANCHOR && block != Blocks.TNT
                    ? block.getDefaultState().isFullCube(EmptyBlockView.INSTANCE, BlockPos.ORIGIN)
                    : false;
            } else {
                return false;
            }
        }

        public static int detonatorSlot(PlayerInventory inventory) {
            int totem = Crystals.hotbarSlotOf(inventory, Items.TOTEM_OF_UNDYING);
            if (totem != -1) {
                return totem;
            } else {
                for (int slot = 0; slot < PlayerInventory.getHotbarSize(); slot++) {
                    if (Crystals.isCombatItem(inventory.getStack(slot))) {
                        return slot;
                    }
                }

                return -1;
            }
        }

        public static int detonatorRoute(PlayerInventory inventory, ItemStack main) {
            if (Crystals.isCombatItem(main)) {
                return -2;
            } else {
                int slot = detonatorSlot(inventory);
                return slot == -1 ? -1 : slot;
            }
        }

        public static Vec3d anchorAim(ClientWorld level, ClientPlayerEntity player, BlockPos anchor) {
            Vec3d eye = player.getEyePos();
            Box box = new Box(anchor).contract(0.1);
            Rotation sent = ServerRotation.sent();
            if (sent != null) {
                Vec3d direction = Vec3d.fromPolar(sent.pitch(), sent.yaw());
                double along = box.getCenter().subtract(eye).dotProduct(direction);
                if (along > 0.0) {
                    Vec3d on = eye.add(direction.multiply(along));
                    Vec3d toward = new Vec3d(
                        MathHelper.clamp(on.x, box.minX, box.maxX), MathHelper.clamp(on.y, box.minY, box.maxY), MathHelper.clamp(on.z, box.minZ, box.maxZ)
                    );
                    BlockHitResult hit = trace(level, player, ServerRotation.next(player, RotationUtils.fromTo(eye, toward)));
                    if (hit != null && hit.getBlockPos().equals(anchor)) {
                        return toward;
                    }
                }
            }

            Vec3d point = new Vec3d(
                MathHelper.clamp(eye.x, box.minX, box.maxX), MathHelper.clamp(eye.y, box.minY, box.maxY), MathHelper.clamp(eye.z, box.minZ, box.maxZ)
            );
            BlockHitResult hit = trace(level, player, ServerRotation.next(player, RotationUtils.fromTo(eye, point)));
            return hit != null && hit.getBlockPos().equals(anchor) ? point : null;
        }

        public static void click(MinecraftClient mc, ClientPlayerEntity player, BlockHitResult hit) {
            ItemStack held = player.getMainHandStack();
            int countBefore = held.getCount();
            if (mc.interactionManager.interactBlock(player, Hand.MAIN_HAND, hit) instanceof Success success && success.comp_2909() == SwingSource.CLIENT) {
                player.swingHand(Hand.MAIN_HAND);
                if (!held.isEmpty() && (held.getCount() != countBefore || player.isInCreativeMode())) {
                    mc.gameRenderer.firstPersonRenderer.resetEquipProgress(Hand.MAIN_HAND);
                }
            }

            MeleeAttacks.claimTick(mc);
        }

        private static AnchorGuard.Spot direct(ClientWorld level, ClientPlayerEntity player, Vec3d eye, BlockPos pos, BlockState state) {
            AnchorGuard.Spot spot = new AnchorGuard.Spot(pos, pos, null, state.getOutlineShape(level, pos).getBoundingBox().offset(pos).getCenter());
            Rotation look = ServerRotation.next(player, RotationUtils.fromTo(eye, spot.aim()));
            return hitAlong(level, player, look, spot) != null ? spot : null;
        }

        public static AnchorGuard.Spot supportFor(ClientWorld level, ClientPlayerEntity player, Vec3d eye, BlockPos cell) {
            AnchorGuard.Spot best = null;
            double bestDistance = Double.MAX_VALUE;

            for (Direction side : Direction.values()) {
                BlockPos support = cell.offset(side);
                BlockState state = level.getBlockState(support);
                if (!state.isReplaceable()) {
                    VoxelShape shape = state.getOutlineShape(level, support);
                    if (!shape.isEmpty()) {
                        Direction face = side.getOpposite();
                        AnchorGuard.Spot spot = null;

                        for (Vec3d aim : faceAims(shape.getBoundingBox().offset(support), face)) {
                            AnchorGuard.Spot candidate = new AnchorGuard.Spot(cell, support, face, aim);
                            Rotation look = ServerRotation.next(player, RotationUtils.fromTo(eye, aim));
                            if (hitAlong(level, player, look, candidate) != null) {
                                spot = candidate;
                                break;
                            }
                        }

                        if (spot != null) {
                            double distance = side == Direction.DOWN ? -1.0 : eye.squaredDistanceTo(spot.aim());
                            if (distance < bestDistance) {
                                best = spot;
                                bestDistance = distance;
                            }
                        }
                    }
                }
            }

            return best;
        }

        private static List<Vec3d> faceAims(Box box, Direction face) {
            Axis axis = face.getAxis();
            double plane = face.getDirection() == AxisDirection.POSITIVE ? box.getMax(axis) : box.getMin(axis);
            Vec3d center = box.getCenter().withAxis(axis, plane);
            List<Vec3d> aims = new ArrayList<>(5);
            aims.add(center);

            for (Direction toward : Direction.values()) {
                Axis along = toward.getAxis();
                if (along != axis) {
                    aims.add(center.offset(toward, (box.getMax(along) - box.getMin(along)) * 0.3));
                }
            }

            return aims;
        }

        public static BlockHitResult trace(ClientWorld level, ClientPlayerEntity player, Rotation look) {
            Vec3d eye = player.getEyePos();
            Vec3d reach = Vec3d.fromPolar(look.pitch(), look.yaw()).multiply(player.getBlockInteractionRange());
            BlockHitResult hit = level.raycast(new RaycastContext(eye, eye.add(reach), ShapeType.OUTLINE, FluidHandling.NONE, player));
            return hit.getType() == HitResult.Type.BLOCK ? hit : null;
        }

        private static int shade(Box box, Vec3d blast, List<Vec3d> points) {
            int blocked = 0;

            for (Vec3d point : points) {
                if (box.raycast(point, blast).isPresent()) {
                    blocked++;
                }
            }

            return blocked;
        }

        private static List<Vec3d> bodyPoints(Box body) {
            double stepX = 1.0 / ((body.maxX - body.minX) * 2.0 + 1.0);
            double stepY = 1.0 / ((body.maxY - body.minY) * 2.0 + 1.0);
            double stepZ = 1.0 / ((body.maxZ - body.minZ) * 2.0 + 1.0);
            double offsetX = (1.0 - Math.floor(1.0 / stepX) * stepX) / 2.0;
            double offsetZ = (1.0 - Math.floor(1.0 / stepZ) * stepZ) / 2.0;
            List<Vec3d> points = new ArrayList<>();

            for (double fx = 0.0; fx <= 1.0; fx += stepX) {
                for (double fy = 0.0; fy <= 1.0; fy += stepY) {
                    for (double fz = 0.0; fz <= 1.0; fz += stepZ) {
                        points.add(
                            new Vec3d(
                                MathHelper.lerp(fx, body.minX, body.maxX) + offsetX,
                                MathHelper.lerp(fy, body.minY, body.maxY),
                                MathHelper.lerp(fz, body.minZ, body.maxZ) + offsetZ
                            )
                        );
                    }
                }
            }

            return points;
        }
        private record Cell(BlockPos pos, int shade, double distance) {
        }
        public record Spot(BlockPos pos, BlockPos support, Direction face, Vec3d aim) {
            public boolean standing() {
                return this.support == null;
            }
        }
    }

    /** The two placement helpers the crystal bot borrows from the old auto-trap: a face to place against, and the face the server sees you looking at. */
    public static final class TrapHelpers {
        private static final Direction[] SUPPORT_ORDER = new Direction[]{
            Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP
        };

        private TrapHelpers() {
        }

        public static BlockHitResult support(ClientWorld level, ClientPlayerEntity player, BlockPos cell) {
            Vec3d eye = player.getEyePos();
            double reach = player.getBlockInteractionRange();

            for (Direction toward : SUPPORT_ORDER) {
                BlockPos against = cell.offset(toward);
                BlockState state = level.getBlockState(against);
                if (!state.isReplaceable() && !state.getCollisionShape(level, against).isEmpty()) {
                    Direction face = toward.getOpposite();
                    Vec3d point = Vec3d.ofCenter(against).add(face.getOffsetX() * 0.5, face.getOffsetY() * 0.5, face.getOffsetZ() * 0.5);
                    if (!(point.distanceTo(eye) > reach)) {
                        BlockHitResult ray = level.raycast(
                            new RaycastContext(eye, point.add(Vec3d.of(toward.getVector()).multiply(0.05)), RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, player)
                        );
                        if (ray.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK && ray.getBlockPos().equals(against) && ray.getSide() == face) {
                            return new BlockHitResult(point, face, against, false);
                        }
                    }
                }
            }

            return null;
        }

        public static BlockHitResult seenByServer(ClientWorld level, ClientPlayerEntity player, BlockHitResult wanted) {
            Rotation sent = ServerRotation.sent();
            if (sent == null) {
                return null;
            } else {
                Vec3d eye = player.getEyePos();
                Vec3d end = eye.add(Vec3d.fromPolar(sent.pitch(), sent.yaw()).multiply(player.getBlockInteractionRange()));
                BlockHitResult ray = level.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, player));
                return ray.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK
                        && ray.getBlockPos().equals(wanted.getBlockPos())
                        && ray.getSide() == wanted.getSide()
                    ? ray
                    : null;
            }
        }
    }

    public static final class LootLatch {
        private static final double RANGE_SQR = 100.0;
        private static final int GRACE_TICKS = 10;
        private static final long ACTIVE_MS = 250L;
        private static final Int2IntOpenHashMap DEAD = new Int2IntOpenHashMap();
        private static ClientPlayerEntity self;
        private static int selfTick = -1;
        private static int clock;
        private static boolean reported;
        private static boolean latched;
        private static boolean killed;
        private static long updatedAt;

        private LootLatch() {
        }

        public static void update(MinecraftClient mc, ClientPlayerEntity player) {
            if (player != self || player.age != selfTick) {
                self = player;
                selfTick = player.age;
                KeyBinding use = mc.options.useKey;
                evaluate(mc.world, player, Crystals.isPhysicallyDown(mc, use), MeleeAttacks.clickPending(use));
            }
        }

        public static boolean latched() {
            return latched;
        }

        public static boolean killedNow() {
            return killed;
        }

        public static boolean active() {
            return latched && Util.getMeasuringTimeMs() - updatedAt < 250L;
        }

        private static void evaluate(ClientWorld level, ClientPlayerEntity player, boolean down, boolean newPress) {
            int now = ++clock;
            updatedAt = Util.getMeasuringTimeMs();
            DEAD.int2IntEntrySet()
                .removeIf(entry -> now - entry.getIntValue() > 10 && !(level.getEntityById(entry.getIntKey()) instanceof PlayerEntity otherx && otherx.isDead()));
            boolean fresh = reported;
            reported = false;

            for (PlayerEntity other : level.getPlayers()) {
                if (other != player && other.isDead() && !DEAD.containsKey(other.getId())) {
                    DEAD.put(other.getId(), now);
                    if (other.squaredDistanceTo(player) <= 100.0) {
                        fresh = true;
                    }
                }
            }

            killed = fresh;
            if (fresh && down) {
                latched = true;
            } else if (!down || latched && newPress) {
                latched = false;
            }
        }

        private static void onPacket(Packet<?> applied) {
            if (applied instanceof EntityStatusS2CPacket packet && packet.getStatus() == 3) {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc.world != null && mc.player != null) {
                    if (packet.getEntity(mc.world) instanceof PlayerEntity other && other != mc.player && !DEAD.containsKey(other.getId())) {
                        DEAD.put(other.getId(), clock);
                        if (other.squaredDistanceTo(mc.player) <= 100.0) {
                            reported = true;
                        }
                    }
                }
            }
        }

        /** Hands entity-status packets to the client thread at the next tick, where the crystal code expects them. */
        public static final class Hook {
            public static final Hook INSTANCE = new Hook();
            private final Bridge.Inbox inbox = new Bridge.Inbox();

            private Hook() {
            }

            @meteordevelopment.orbit.EventHandler
            private void onReceive(meteordevelopment.meteorclient.events.packets.PacketEvent.Receive event) {
                if (event.packet instanceof EntityStatusS2CPacket || event.packet instanceof net.minecraft.network.packet.s2c.play.BundleS2CPacket) {
                    inbox.offer(event.packet);
                }
            }

            @meteordevelopment.orbit.EventHandler(priority = meteordevelopment.orbit.EventPriority.HIGHEST)
            private void onTick(meteordevelopment.meteorclient.events.world.TickEvent.Pre event) {
                inbox.drain(packet -> {
                    if (packet instanceof net.minecraft.network.packet.s2c.play.BundleS2CPacket bundle) {
                        for (Packet<?> inner : bundle.getPackets()) LootLatch.onPacket(inner);
                    } else {
                        LootLatch.onPacket(packet);
                    }
                });
            }
        }
    }
}
