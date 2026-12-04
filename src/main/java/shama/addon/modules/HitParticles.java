package shama.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.hit.EntityHitResult;
import java.util.function.Consumer;
import meteordevelopment.meteorclient.events.entity.player.AttackEntityEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.PersistentProjectileEntity;
import net.minecraft.entity.projectile.TridentEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.network.packet.Packet;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import shama.addon.util.Bridge;
import shama.addon.util.Glyphs.GlyphCanvas;
import shama.addon.util.Glyphs.GlyphSwarm;
import shama.addon.util.Glyphs.GlyphTint;
import shama.addon.util.Glyphs.TotemPops;

/**
 * Hit Particles — spawns a burst of particles on the entity you attack. Impact bursts aim the burst out from where the hit
 * landed, and glyph particles draw ankh, scarab, sand and spark glyphs for totem pops, projectiles and footsteps.
 */
public class HitParticles extends Module {
    public enum Particle { Crit, Damage, Flame, Heart, Explosion }

    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Particle> particle = sg.add(new EnumSetting.Builder<Particle>().name("particle").description("Which particle to use.").defaultValue(Particle.Crit).build());
    private final Setting<Integer> count = sg.add(new IntSetting.Builder().name("count").description("How many particles to spawn.").defaultValue(12).min(1).max(60).sliderRange(4, 30).build());

    private static final int GLYPH_CAPACITY = 12000 / GlyphSwarm.WORST_QUADS / 10 * 10;

    public enum IbType {
        Crit("Crit"), Magic_Crit("Magic Crit"), Spark("Spark"), Flame("Flame"), Soul_Flame("Soul Flame"), End_Rod("End Rod"), Totem("Totem"), Heart("Heart"), Dust("Dust");

        private final String label;

        IbType(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }
    public enum IbOrigin {
        Impact("Impact"), Body("Body");

        private final String label;

        IbOrigin(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }
    public enum IbTargets {
        Living("Living"), Players("Players"), All("All");

        private final String label;

        IbTargets(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }
    public enum IbDustColorMode {
        Custom("Custom"), Accent("Accent");

        private final String label;

        IbDustColorMode(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgIb = settings.createGroup("Impact bursts");
    private final Setting<Boolean> impactBursts = sgIb.add(new BoolSetting.Builder().name("impact-bursts").description("Use impact bursts instead of the classic burst above: fired on the hit itself and aimed out from where it landed, with more particle types, crits only and a target filter.").defaultValue(false).build());
    private final Setting<IbType> ibType = sgIb.add(new EnumSetting.Builder<IbType>().name("type").description("Which particle the burst uses.").defaultValue(IbType.Crit).visible(impactBursts::get).build());
    private final Setting<Integer> ibAmount = sgIb.add(new IntSetting.Builder().name("amount").description("How many particles each hit spawns.").defaultValue(10).range(1, 40).sliderRange(1, 40).visible(impactBursts::get).build());
    private final Setting<Double> ibSpread = sgIb.add(new DoubleSetting.Builder().name("spread").description("How far and fast the burst spreads.").defaultValue(1).range(0.25, 3).sliderRange(0.25, 3).decimalPlaces(2).visible(impactBursts::get).build());
    private final Setting<IbOrigin> ibOrigin = sgIb.add(new EnumSetting.Builder<IbOrigin>().name("origin").description("Impact starts the burst where the hit landed; Body spreads it over the whole target.").defaultValue(IbOrigin.Impact).visible(impactBursts::get).build());
    private final Setting<Boolean> ibOnlyCrits = sgIb.add(new BoolSetting.Builder().name("only-crits").description("Only burst on critical hits.").defaultValue(false).visible(impactBursts::get).build());
    private final Setting<IbTargets> ibTargets = sgIb.add(new EnumSetting.Builder<IbTargets>().name("targets").description("Which hits get a burst: living things, only players, or anything you hit.").defaultValue(IbTargets.Living).visible(impactBursts::get).build());
    private final Setting<IbDustColorMode> ibDustColorMode = sgIb.add(new EnumSetting.Builder<IbDustColorMode>().name("dust-color-mode").description("Accent follows the Meteor GUI accent colour; Custom uses the colour below.").defaultValue(IbDustColorMode.Accent).visible(() -> impactBursts.get() && (ibType.get() == IbType.Dust)).build());
    private final Setting<SettingColor> ibDustColor = sgIb.add(new ColorSetting.Builder().name("dust-color").description("Dust colour when the colour mode is Custom.").defaultValue(new SettingColor(245, 245, 247, 255)).visible(() -> impactBursts.get() && (ibType.get() == IbType.Dust) && (ibDustColorMode.get() == IbDustColorMode.Custom)).build());
    private final Setting<Double> ibDustSize = sgIb.add(new DoubleSetting.Builder().name("dust-size").description("Size of the dust specks.").defaultValue(1).range(0.5, 2).sliderRange(0.5, 2).decimalPlaces(1).visible(() -> impactBursts.get() && (ibType.get() == IbType.Dust)).build());

    public enum GpPopGlyph {
        Mixed("Mixed"), Ankh("Ankh"), Scarab("Scarab"), Sand("Sand"), Spark("Spark");

        private final String label;

        GpPopGlyph(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }
    public enum GpTrailGlyph {
        Spark("Spark"), Sand("Sand"), Ankh("Ankh"), Scarab("Scarab"), Mixed("Mixed");

        private final String label;

        GpTrailGlyph(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }
    public enum GpStepGlyph {
        Sand("Sand"), Spark("Spark"), Ankh("Ankh"), Scarab("Scarab"), Mixed("Mixed");

        private final String label;

        GpStepGlyph(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }
    public enum GpColorMode {
        Theme("Theme"), Manual("Manual");

        private final String label;

        GpColorMode(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgGp = settings.createGroup("Glyph particles");
    private final Setting<Boolean> glyphParticles = sgGp.add(new BoolSetting.Builder().name("glyph-particles").description("Draw ankh, scarab, sand and spark glyphs in the world when a totem pops, behind flying pearls, arrows and tridents, and under your feet as you walk.").defaultValue(false).build());
    private final Setting<Boolean> gpPops = sgGp.add(new BoolSetting.Builder().name("pops").description("Burst glyphs out of anyone who pops a totem.").defaultValue(true).visible(glyphParticles::get).build());
    private final Setting<GpPopGlyph> gpPopGlyph = sgGp.add(new EnumSetting.Builder<GpPopGlyph>().name("pop-glyph").description("Which glyph totem pops use. Mixed cycles through all of them.").defaultValue(GpPopGlyph.Mixed).visible(() -> glyphParticles.get() && gpPops.get()).build());
    private final Setting<Integer> gpPopBurst = sgGp.add(new IntSetting.Builder().name("pop-burst").description("How many glyphs a totem pop throws out.").defaultValue(26).range(4, 80).sliderRange(4, 80).visible(() -> glyphParticles.get() && gpPops.get()).build());
    private final Setting<Boolean> gpOwnPops = sgGp.add(new BoolSetting.Builder().name("own-pops").description("Burst glyphs when your own totem pops too.").defaultValue(true).visible(() -> glyphParticles.get() && gpPops.get()).build());
    private final Setting<Boolean> gpProjectiles = sgGp.add(new BoolSetting.Builder().name("projectiles").description("Leave a glyph trail behind flying projectiles.").defaultValue(true).visible(glyphParticles::get).build());
    private final Setting<Boolean> gpPearls = sgGp.add(new BoolSetting.Builder().name("pearls").description("Trail ender pearls.").defaultValue(true).visible(() -> glyphParticles.get() && gpProjectiles.get()).build());
    private final Setting<Boolean> gpArrows = sgGp.add(new BoolSetting.Builder().name("arrows").description("Trail arrows.").defaultValue(true).visible(() -> glyphParticles.get() && gpProjectiles.get()).build());
    private final Setting<Boolean> gpTridents = sgGp.add(new BoolSetting.Builder().name("tridents").description("Trail tridents.").defaultValue(true).visible(() -> glyphParticles.get() && gpProjectiles.get()).build());
    private final Setting<GpTrailGlyph> gpTrailGlyph = sgGp.add(new EnumSetting.Builder<GpTrailGlyph>().name("trail-glyph").description("Which glyph the projectile trails use.").defaultValue(GpTrailGlyph.Spark).visible(() -> glyphParticles.get() && gpProjectiles.get()).build());
    private final Setting<Integer> gpTrailDensity = sgGp.add(new IntSetting.Builder().name("trail-density").description("Glyphs per projectile each tick.").defaultValue(2).range(1, 6).sliderRange(1, 6).visible(() -> glyphParticles.get() && gpProjectiles.get()).build());
    private final Setting<Boolean> gpFootsteps = sgGp.add(new BoolSetting.Builder().name("footsteps").description("Kick up glyphs under your feet as you walk.").defaultValue(false).visible(glyphParticles::get).build());
    private final Setting<GpStepGlyph> gpStepGlyph = sgGp.add(new EnumSetting.Builder<GpStepGlyph>().name("step-glyph").description("Which glyph your footsteps use.").defaultValue(GpStepGlyph.Sand).visible(() -> glyphParticles.get() && gpFootsteps.get()).build());
    private final Setting<Integer> gpStepDensity = sgGp.add(new IntSetting.Builder().name("step-density").description("Glyphs per step each tick.").defaultValue(2).range(1, 6).sliderRange(1, 6).visible(() -> glyphParticles.get() && gpFootsteps.get()).build());
    private final Setting<Double> gpSize = sgGp.add(new DoubleSetting.Builder().name("size").description("Size of every glyph.").defaultValue(1).range(0.3, 2.5).sliderRange(0.3, 2.5).decimalPlaces(2).visible(glyphParticles::get).build());
    private final Setting<Double> gpLifetime = sgGp.add(new DoubleSetting.Builder().name("lifetime").description("How long a glyph lasts, in seconds.").defaultValue(1.4).range(0.3, 4).sliderRange(0.3, 4).decimalPlaces(1).visible(glyphParticles::get).build());
    private final Setting<Integer> gpLimit = sgGp.add(new IntSetting.Builder().name("limit").description("Most glyphs alive at once.").defaultValue(240).range(40, GLYPH_CAPACITY).sliderRange(40, GLYPH_CAPACITY).visible(glyphParticles::get).build());
    private final Setting<Boolean> gpHalo = sgGp.add(new BoolSetting.Builder().name("halo").description("Draw a soft glow around each glyph.").defaultValue(true).visible(glyphParticles::get).build());
    private final Setting<GpColorMode> gpColorMode = sgGp.add(new EnumSetting.Builder<GpColorMode>().name("color-mode").description("Theme follows the Meteor GUI accent colour; Manual uses the two colours below.").defaultValue(GpColorMode.Theme).visible(glyphParticles::get).build());
    private final Setting<SettingColor> gpMainColor = sgGp.add(new ColorSetting.Builder().name("main-color").description("Main glyph colour when the colour mode is Manual.").defaultValue(new SettingColor(64, 134, 246, 255)).visible(() -> glyphParticles.get() && (gpColorMode.get() == GpColorMode.Manual)).build());
    private final Setting<SettingColor> gpSecondColor = sgGp.add(new ColorSetting.Builder().name("second-color").description("Second glyph colour when the colour mode is Manual.").defaultValue(new SettingColor(27, 60, 158, 255)).visible(() -> glyphParticles.get() && (gpColorMode.get() == GpColorMode.Manual)).build());

    private final ImpactBurst impact = new ImpactBurst();
    private final GlyphParticles glyphs = new GlyphParticles();
    private final Bridge.Inbox popPackets = new Bridge.Inbox();
    private boolean wasAttacking;

    public HitParticles() { super(shama.addon.ShamaAddon.COMBAT, "hit-particles++", "Spawns particles on the entity you attack."); }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (impactBursts.get()) return;
        if (mc.player == null || mc.world == null || mc.options == null) return;
        boolean attacking = mc.options.attackKey.isPressed();
        boolean edge = attacking && !wasAttacking;   // rising edge = a fresh click
        wasAttacking = attacking;
        if (!edge) return;
        if (!(mc.crosshairTarget instanceof EntityHitResult hit)) return;

        var e = hit.getEntity();
        var type = switch (particle.get()) {
            case Crit -> ParticleTypes.CRIT;
            case Damage -> ParticleTypes.DAMAGE_INDICATOR;
            case Flame -> ParticleTypes.FLAME;
            case Heart -> ParticleTypes.HEART;
            case Explosion -> ParticleTypes.EXPLOSION;
        };
        for (int i = 0; i < count.get(); i++) {
            double ox = (mc.world.random.nextDouble() - 0.5) * e.getWidth();
            double oy = mc.world.random.nextDouble() * e.getHeight();
            double oz = (mc.world.random.nextDouble() - 0.5) * e.getWidth();
            mc.world.addParticleClient(type, e.getX() + ox, e.getY() + oy, e.getZ() + oz,
                (mc.world.random.nextDouble() - 0.5) * 0.4, mc.world.random.nextDouble() * 0.3, (mc.world.random.nextDouble() - 0.5) * 0.4);
        }
    }

    @Override
    public void onActivate() {
        popPackets.clear();
        glyphs.onEnable();
    }

    @Override
    public void onDeactivate() {
        popPackets.clear();
        glyphs.onDisable();
    }

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.LOWEST)
    private void onAttackEntity(AttackEntityEvent event) {
        if (impactBursts.get()) impact.onAttack(event.entity);
    }

    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        if (glyphParticles.get() && gpPops.get()) popPackets.offer(event.packet);
    }

    @EventHandler
    private void onGlyphTickPre(TickEvent.Pre event) {
        popPackets.drain(packet -> {
            if (glyphParticles.get()) glyphs.onPacket(packet);
        });
    }

    @EventHandler
    private void onGlyphTick(TickEvent.Post event) {
        if (glyphParticles.get()) glyphs.onTick();
    }

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (glyphParticles.get()) glyphs.onRender(event);
    }

    /** Impact bursts: the old client's hit particles. Fires on the attack itself, aims the burst out from where the hit landed (or from all over the body), and adds more particle types, a crits-only option and a target filter. */
    private final class ImpactBurst {
        private static final String TYPE_CRIT = "Crit";
        private static final String TYPE_MAGIC_CRIT = "Magic Crit";
        private static final String TYPE_SPARK = "Spark";
        private static final String TYPE_FLAME = "Flame";
        private static final String TYPE_SOUL_FLAME = "Soul Flame";
        private static final String TYPE_END_ROD = "End Rod";
        private static final String TYPE_TOTEM = "Totem";
        private static final String TYPE_HEART = "Heart";
        private static final String TYPE_DUST = "Dust";
        private static final String ORIGIN_IMPACT = "Impact";
        private static final String ORIGIN_BODY = "Body";
        private static final String TARGETS_LIVING = "Living";
        private static final String TARGETS_PLAYERS = "Players";
        private static final String TARGETS_ALL = "All";
        private static final String COLOR_CUSTOM = "Custom";
        private static final String COLOR_ACCENT = "Accent";
        private static final double LIFT = 0.25;

        private final Random random = Random.create();

        void onAttack(Entity attacked) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.isOnThread()) {
                ClientPlayerEntity player = mc.player;
                ClientWorld level = mc.world;
                Entity target = attacked;
                if (player != null && level != null && target != null && target != player) {
                    if (target.isAttackable() && this.accepts(target)) {
                        if (!ibOnlyCrits.get() || isCritical(player, target)) {
                            this.spawnBurst(mc, level, player, target);
                        }
                    }
                }
            }
        }

        private boolean accepts(Entity target) {
            String var2 = ibTargets.get().toString();

            return switch (var2) {
                case "Players" -> target instanceof PlayerEntity;
                case "All" -> true;
                default -> target instanceof LivingEntity;
            };
        }

        private static boolean isCritical(ClientPlayerEntity player, Entity target) {
            return player.getAttackCooldownProgress(0.5F) > 0.9F
                && player.fallDistance > 0.0
                && !player.isOnGround()
                && !player.isClimbing()
                && !player.isTouchingWater()
                && !player.hasBlindnessEffect()
                && !player.hasVehicle()
                && !player.isSprinting()
                && target instanceof LivingEntity;
        }

        private void spawnBurst(MinecraftClient mc, ClientWorld level, ClientPlayerEntity player, Entity target) {
            ImpactBurst.Burst burst = this.burst();
            Box box = target.getBoundingBox();
            Vec3d center = box.getCenter();
            boolean body = (ibOrigin.get() == IbOrigin.Body);
            Vec3d impact = body ? null : impactPoint(mc, player, target, box);
            Vec3d fallbackOut = player.getRotationVector().negate();
            double spreadScale = ibSpread.get().floatValue();
            double jitter = burst.jitter() * spreadScale;
            int count = ibAmount.get().intValue();

            for (int i = 0; i < count; i++) {
                Vec3d from = body ? this.randomPointIn(box) : impact;
                Vec3d out = from.subtract(center);
                out = out.lengthSquared() < 1.0E-6 ? fallbackOut : out.normalize();
                Vec3d dir = out.multiply(0.8).add(this.randomUnit()).add(0.0, 0.25, 0.0).normalize();
                double speed = burst.speed() * spreadScale * (0.6 + 0.4 * this.random.nextDouble());
                ParticleEffect particle = burst.particle();
                level.addParticleClient(
                    particle,
                    true,
                    false,
                    from.x + this.random.nextGaussian() * jitter,
                    from.y + this.random.nextGaussian() * jitter,
                    from.z + this.random.nextGaussian() * jitter,
                    dir.x * speed,
                    dir.y * speed,
                    dir.z * speed
                );
            }
        }

        private ImpactBurst.Burst burst() {
            String var1 = ibType.get().toString();

            return switch (var1) {
                case "Magic Crit" -> new ImpactBurst.Burst(ParticleTypes.ENCHANTED_HIT, 0.8, 0.1);
                case "Spark" -> new ImpactBurst.Burst(ParticleTypes.ELECTRIC_SPARK, 0.16, 0.1);
                case "Flame" -> new ImpactBurst.Burst(ParticleTypes.FLAME, 0.035, 0.12);
                case "Soul Flame" -> new ImpactBurst.Burst(ParticleTypes.SOUL_FIRE_FLAME, 0.035, 0.12);
                case "End Rod" -> new ImpactBurst.Burst(ParticleTypes.END_ROD, 0.09, 0.1);
                case "Totem" -> new ImpactBurst.Burst(ParticleTypes.TOTEM_OF_UNDYING, 0.45, 0.1);
                case "Heart" -> new ImpactBurst.Burst(ParticleTypes.HEART, 0.0, 0.35);
                case "Dust" -> new ImpactBurst.Burst(new DustParticleEffect(this.dustRgb(), ibDustSize.get().floatValue()), 1.0, 0.3);
                default -> new ImpactBurst.Burst(ParticleTypes.CRIT, 0.8, 0.1);
            };
        }

        private int dustRgb() {
            int argb = (ibDustColorMode.get() == IbDustColorMode.Accent) ? Bridge.accentArgb() : ibDustColor.get().getPacked();
            return argb & 16777215;
        }

        private static Vec3d impactPoint(MinecraftClient mc, ClientPlayerEntity player, Entity target, Box box) {
            if (mc.crosshairTarget instanceof EntityHitResult hit && hit.getEntity() == target) {
                return hit.getPos();
            } else {
                Vec3d eye = player.getEyePos();
                return new Vec3d(
                    MathHelper.clamp(eye.x, box.minX, box.maxX), MathHelper.clamp(eye.y, box.minY, box.maxY), MathHelper.clamp(eye.z, box.minZ, box.maxZ)
                );
            }
        }

        private Vec3d randomPointIn(Box box) {
            return new Vec3d(
                box.minX + box.getLengthX() * (0.1 + 0.8 * this.random.nextDouble()),
                box.minY + box.getLengthY() * (0.1 + 0.8 * this.random.nextDouble()),
                box.minZ + box.getLengthZ() * (0.1 + 0.8 * this.random.nextDouble())
            );
        }

        private Vec3d randomUnit() {
            Vec3d v = new Vec3d(this.random.nextGaussian(), this.random.nextGaussian(), this.random.nextGaussian());
            return v.lengthSquared() < 1.0E-9 ? new Vec3d(0.0, 1.0, 0.0) : v.normalize();
        }
        private record Burst(ParticleEffect particle, double speed, double jitter) {
        }
    }

    /** Glyph particles: the old client's particles. Ankh, scarab, sand and spark glyphs drawn in the world for totem pops, flying pearls, arrows and tridents, and your footsteps. */
    private final class GlyphParticles {
        private static final String GLYPH_ANKH = "Ankh";
        private static final String GLYPH_SCARAB = "Scarab";
        private static final String GLYPH_SAND = "Sand";
        private static final String GLYPH_SPARK = "Spark";
        private static final String GLYPH_MIXED = "Mixed";
        private static final int CAPACITY = 12000 / GlyphSwarm.WORST_QUADS / 10 * 10;
        private static final float BASE_SIZE = 0.085F;
        private static final double PROJECTILE_RANGE_SQR = 6400.0;
        private static final double RESTING_SQR = 9.0E-4;
        private static final double STEP_MIN_SPEED = 0.07;
        private static final int PEARL = 0;
        private static final int ARROW = 1;
        private static final int TRIDENT = 2;
        private static final int NONE = -1;
        private static final byte[] MIXED_ORDER = new byte[]{0, 3, 1, 3, 2, 3};

        private final GlyphSwarm swarm = new GlyphSwarm(CAPACITY);
        private final GlyphCanvas canvas = new GlyphCanvas();
        private final GlyphTint palette = new GlyphTint();
        private final Random random = Random.create();
        private final Consumer<LivingEntity> popSink = this::burst;
        private ClientWorld boundLevel;
        private long lastFrame;

        void onEnable() {
            this.reset();
        }

        void onDisable() {
            this.reset();
        }

        private void reset() {
            this.swarm.clear();
            this.boundLevel = null;
            this.lastFrame = 0L;
        }

        private boolean bind(ClientWorld level) {
            if (level == null) {
                if (this.boundLevel != null) {
                    this.reset();
                }

                return false;
            } else {
                if (level != this.boundLevel) {
                    this.swarm.clear();
                    this.boundLevel = level;
                }

                return true;
            }
        }

        void onPacket(Packet<?> incoming) {
            if (gpPops.get()) {
                TotemPops.scan(incoming, this.popSink);
            }
        }

        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            if (this.bind(mc.world) && player != null) {
                this.refreshPalette();
                if (gpProjectiles.get()) {
                    this.trails(mc.world, player);
                }

                if (gpFootsteps.get()) {
                    this.steps(player);
                }
            }
        }

        void onRender(Render3DEvent event) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (this.bind(mc.world)) {
                long now = System.nanoTime();
                float dt = this.lastFrame == 0L ? 0.0F : Math.min(0.1F, (float)(now - this.lastFrame) / 1.0E9F);
                this.lastFrame = now;
                if (mc.isPaused()) {
                    dt = 0.0F;
                }

                this.swarm.trim(this.particleLimit());
                this.swarm.step(dt);
                if (this.swarm.count() != 0) {
                    this.canvas.begin(mc.gameRenderer.getCamera());
                    this.swarm.draw(this.canvas, 1.0F, gpHalo.get());
                    this.canvas.submit(false);
                }
            }
        }

        private void burst(LivingEntity entity) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (this.bind(mc.world) && entity.getEntityWorld() == mc.world) {
                if (entity != mc.player || gpOwnPops.get()) {
                    this.refreshPalette();
                    Box box = entity.getBoundingBox();
                    int total = gpPopBurst.get().intValue();
                    String mode = gpPopGlyph.get().toString();

                    for (int i = 0; i < total; i++) {
                        byte kind = pick(mode, i);
                        double px = box.minX + box.getLengthX() * this.random.nextDouble();
                        double py = box.minY + box.getLengthY() * (0.15 + 0.8 * this.random.nextDouble());
                        double pz = box.minZ + box.getLengthZ() * this.random.nextDouble();
                        float heading = this.random.nextFloat() * (float) (Math.PI * 2);
                        float out = outward(kind) * (0.45F + this.random.nextFloat());
                        float up = upward(kind) * (0.55F + 0.8F * this.random.nextFloat());
                        this.emit(kind, px, py, pz, MathHelper.cos(heading) * out, up, MathHelper.sin(heading) * out, 1.0F, 1.0F, this.colorFor(kind, -1));
                    }
                }
            }
        }

        private void trails(ClientWorld level, ClientPlayerEntity player) {
            int density = gpTrailDensity.get().intValue();
            String mode = gpTrailGlyph.get().toString();

            for (Entity entity : level.getEntities()) {
                int role = this.role(entity);
                if (role != -1) {
                    double dx = entity.getX() - entity.lastX;
                    double dy = entity.getY() - entity.lastY;
                    double dz = entity.getZ() - entity.lastZ;
                    if (!(dx * dx + dy * dy + dz * dz < 9.0E-4) && !(entity.squaredDistanceTo(player) > 6400.0)) {
                        double mid = entity.getHeight() * 0.5;

                        for (int i = 0; i < density; i++) {
                            float f = (i + this.random.nextFloat()) / density;
                            byte kind = pick(mode, entity.age * density + i);
                            this.emit(
                                kind,
                                entity.lastX + dx * f + this.jitter(0.06F),
                                entity.lastY + dy * f + mid + this.jitter(0.06F),
                                entity.lastZ + dz * f + this.jitter(0.06F),
                                this.jitter(0.3F),
                                this.jitter(0.3F) + 0.15F,
                                this.jitter(0.3F),
                                0.55F,
                                0.8F,
                                this.colorFor(kind, role)
                            );
                        }
                    }
                }
            }
        }

        private void steps(ClientPlayerEntity player) {
            if (player.isOnGround() && !player.isSpectator() && !player.hasVehicle() && !player.isInFluid()) {
                double dx = player.getX() - player.lastX;
                double dz = player.getZ() - player.lastZ;
                double speed = Math.sqrt(dx * dx + dz * dz);
                if (!(speed < 0.07)) {
                    int count = gpStepDensity.get().intValue() + (player.isSprinting() ? 1 : 0);
                    String mode = gpStepGlyph.get().toString();

                    for (int i = 0; i < count; i++) {
                        byte kind = pick(mode, player.age * count + i);
                        double back = 0.2 + 0.3 * this.random.nextDouble();
                        this.emit(
                            kind,
                            player.getX() - dx / speed * back + this.jitter(0.22F),
                            player.getY() + 0.04,
                            player.getZ() - dz / speed * back + this.jitter(0.22F),
                            (float)(-dx * 7.0) + this.jitter(0.5F),
                            0.8F + this.random.nextFloat() * 1.1F,
                            (float)(-dz * 7.0) + this.jitter(0.5F),
                            0.7F,
                            0.75F,
                            this.colorFor(kind, -1)
                        );
                    }
                }
            }
        }

        private void emit(byte kind, double x, double y, double z, float vx, float vy, float vz, float lifeScale, float sizeScale, int rgb) {
            float life = gpLifetime.get().floatValue() * lifeScale * (0.75F + 0.5F * this.random.nextFloat());
            float scale = 0.085F * gpSize.get().floatValue() * sizeScale * sizeOf(kind) * (0.8F + 0.4F * this.random.nextFloat());
            float turn = spinOf(kind) * (this.random.nextBoolean() ? 1.0F : -1.0F) * (0.5F + this.random.nextFloat());
            float angle = kind == 0 ? this.jitter(0.35F) : this.random.nextFloat() * (float) (Math.PI * 2);
            this.swarm.spawn(kind, x, y, z, vx, vy, vz, life, scale, angle, turn, this.random.nextFloat(), rgb, this.particleLimit());
        }

        private int particleLimit() {
            return gpLimit.get().intValue();
        }

        private void refreshPalette() {
            this.palette.resolve(gpColorMode.get().toString(), Bridge.accentArgb(), gpMainColor.get().getPacked(), gpSecondColor.get().getPacked());
        }

        private int role(Entity entity) {
            if (entity.isRemoved()) {
                return -1;
            } else if (entity instanceof EnderPearlEntity) {
                return gpPearls.get() ? 0 : -1;
            } else if (entity instanceof TridentEntity) {
                return gpTridents.get() ? 2 : -1;
            } else if (entity instanceof PersistentProjectileEntity) {
                return gpArrows.get() ? 1 : -1;
            } else {
                return -1;
            }
        }

        private static byte pick(String mode, int index) {
            return switch (mode) {
                case "Ankh" -> 0;
                case "Scarab" -> 1;
                case "Sand" -> 2;
                case "Spark" -> 3;
                default -> MIXED_ORDER[Math.floorMod(index, MIXED_ORDER.length)];
            };
        }

        private int colorFor(byte kind, int role) {
            float r = this.random.nextFloat();

            int base = switch (kind) {
                case 0 -> r < 0.6F ? this.palette.primary() : this.palette.highlight();
                case 1 -> r < 0.55F ? this.palette.secondary() : this.palette.companion();
                case 2 -> this.dust(r);
                default -> GlyphTint.mix(this.palette.highlight(), -1, r * 0.35F);
            };

            return switch (role) {
                case 0 -> GlyphTint.mix(base, this.palette.companion(), 0.55F);
                case 2 -> GlyphTint.mix(base, this.palette.secondary(), 0.45F);
                default -> base;
            };
        }

        private int dust(float r) {
            int dust = this.palette.dust();
            if (r < 0.4F) {
                return dust;
            } else {
                return r < 0.75F ? GlyphTint.lift(dust, 0.4F) : GlyphTint.mix(dust, this.palette.secondary(), 0.3F);
            }
        }

        private static float sizeOf(byte kind) {
            return switch (kind) {
                case 0 -> 1.35F;
                case 1 -> 1.15F;
                case 2 -> 0.5F;
                default -> 0.9F;
            };
        }

        private static float spinOf(byte kind) {
            return switch (kind) {
                case 0 -> 0.5F;
                case 1 -> 1.1F;
                case 2 -> 5.0F;
                default -> 2.8F;
            };
        }

        private static float outward(byte kind) {
            return switch (kind) {
                case 0 -> 0.8F;
                case 1 -> 2.1F;
                case 2 -> 1.5F;
                default -> 3.4F;
            };
        }

        private static float upward(byte kind) {
            return switch (kind) {
                case 0 -> 1.1F;
                case 1 -> 1.7F;
                case 2 -> 2.6F;
                default -> 2.4F;
            };
        }

        private float jitter(float amount) {
            return (this.random.nextFloat() * 2.0F - 1.0F) * amount;
        }
    }
}
