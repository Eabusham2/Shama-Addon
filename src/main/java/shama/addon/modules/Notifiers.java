package shama.addon.modules;

import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiThemes;
import meteordevelopment.meteorclient.gui.themes.meteor.MeteorGuiTheme;
import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import net.minecraft.client.network.ClientPlayerEntity;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.world.LevelLoadingScreen;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import shama.addon.detect.HiddenPlayers.ChallengeToast;

/**
 * Notifiers++ — merged RainNoti + low-durability alert + low health warning. Chats when rain starts/stops and when a held
 * item's durability drops below a threshold, and flashes the screen edges in time with a heartbeat when your health is low.
 */
public class Notifiers extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Boolean> rain = sg.add(new BoolSetting.Builder().name("rain").description("Notify when it starts raining.").defaultValue(true).build());
    private final Setting<Boolean> rainToast = sg.add(new BoolSetting.Builder().name("rain-toast").description("The old client's weather notifier: also show an advancement-style toast when it starts raining, once the weather has held for a second.").defaultValue(false).build());
    private final Setting<Boolean> rainToastSound = sg.add(new BoolSetting.Builder().name("rain-toast-sound").description("Play the challenge sound with the rain toast.").defaultValue(true).visible(rainToast::get).build());
    private final Setting<Boolean> durability = sg.add(new BoolSetting.Builder().name("low-durability").description("Warn when a tool is nearly broken.").defaultValue(true).build());
    private final Setting<Integer> durabilityThreshold = sg.add(new IntSetting.Builder().name("durability-threshold").description("Warn once durability drops below this.").defaultValue(20).range(1, 200).sliderRange(5, 100).visible(durability::get).build());

    public enum Pulse { Heartbeat, Breath, Steady }
    public enum GlowColor { Theme, Manual }

    private final SettingGroup sgHealth = settings.createGroup("Low health warning");
    private final Setting<Boolean> lowHealth = sgHealth.add(new BoolSetting.Builder().name("low-health-warning").description("Flashes the screen edges when your health is low.").defaultValue(false).build());
    private final Setting<Integer> warnBelow = sgHealth.add(new IntSetting.Builder().name("warn-below").description("Start warning below this much health (2 = one heart).").defaultValue(7).range(2, 20).sliderRange(2, 20).visible(lowHealth::get).build());
    private final Setting<Boolean> countAbsorption = sgHealth.add(new BoolSetting.Builder().name("count-absorption").description("Count golden-apple absorption hearts as health.").defaultValue(true).visible(lowHealth::get).build());
    private final Setting<Pulse> pulse = sgHealth.add(new EnumSetting.Builder<Pulse>().name("pulse").description("How the glow beats: a double heartbeat, a slow breath, or steady.").defaultValue(Pulse.Heartbeat).visible(lowHealth::get).build());
    private final Setting<Double> intensity = sgHealth.add(new DoubleSetting.Builder().name("intensity").description("How strong the glow is.").defaultValue(0.7).range(0.2, 1).sliderRange(0.2, 1).visible(lowHealth::get).build());
    private final Setting<Double> reach = sgHealth.add(new DoubleSetting.Builder().name("reach").description("How far in from the edges the glow reaches, as a share of the screen.").defaultValue(0.16).range(0.06, 0.35).sliderRange(0.06, 0.35).visible(lowHealth::get).build());
    private final Setting<Boolean> edgeLine = sgHealth.add(new BoolSetting.Builder().name("edge-line").description("Draw a thin bright line along the screen edge as well.").defaultValue(true).visible(lowHealth::get).build());
    private final Setting<GlowColor> colorMode = sgHealth.add(new EnumSetting.Builder<GlowColor>().name("color").description("Theme uses Meteor's accent colour; Manual uses the colours below.").defaultValue(GlowColor.Theme).visible(lowHealth::get).build());
    private final Setting<SettingColor> glowColor = sgHealth.add(new ColorSetting.Builder().name("glow-color").description("Colour of the edge glow.").defaultValue(new SettingColor(0x34, 0x78, 0xF6)).visible(() -> lowHealth.get() && colorMode.get() == GlowColor.Manual).build());
    private final Setting<SettingColor> edgeColor = sgHealth.add(new ColorSetting.Builder().name("edge-color").description("Colour of the edge line.").defaultValue(new SettingColor(0xA9, 0xC8, 0xFF)).visible(() -> lowHealth.get() && edgeLine.get() && colorMode.get() == GlowColor.Manual).build());

    private boolean wasRaining;
    private int cd;
    private final LowHealthWarning warning = new LowHealthWarning();

    public Notifiers() { super(shama.addon.ShamaAddon.MISC, "notifiers++", "Rain + low-durability chat alerts, and a low health warning on the screen edges."); }

    @Override
    public void onActivate() {
        warning.level = 0.0F;
        warning.danger = 0.0F;
        warning.phase = 0.0F;
        warning.lastFrame = 0L;
    }

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        if (lowHealth.get()) warning.render(event.screenWidth, event.screenHeight);
    }

    /** Low health warning: an edge glow that beats faster the lower your health. */
    private final class LowHealthWarning {
        private static final float EDGE_LIFT = 0.5F;
        private static final float RISE_RATE = 5.0F;
        private static final float FALL_RATE = 2.6F;
        private static final float DEATH_RATE = 12.0F;
        private static final float CALM_BPM = 64.0F;
        private static final float PANIC_BPM = 150.0F;
        private static final float SECOND_BEAT = 0.2F;
        private static final float BEAT_WIDTH = 0.065F;
        private static final long GAP_NANOS = 250000000L;
        private static final float[] BAND_REACH = new float[]{1.0F, 0.55F, 0.22F};
        private static final float[] BAND_WEIGHT = new float[]{0.5F, 0.34F, 0.3F};
        private float level;
        private float danger;
        private float phase;
        private long lastFrame;

        void render(float screenW, float screenH) {
            long now = System.nanoTime();
            float dt = lastFrame == 0L ? 0.0F : Math.min(Math.max((now - lastFrame) / 1.0E9F, 0.0F), 0.1F);
            if (now - this.lastFrame > GAP_NANOS) {
                this.level = 0.0F;
                this.phase = 0.0F;
            }

            this.lastFrame = now;
            ClientPlayerEntity player = mc.player;
            boolean dead = player == null || player.isDead();
            float want = 0.0F;
            if (!dead && !mc.options.hudHidden && !player.isSpectator() && !player.getAbilities().invulnerable) {
                float health = player.getHealth() + (countAbsorption.get() ? player.getAbsorptionAmount() : 0.0F);
                float limit = warnBelow.get();
                if (health < limit) {
                    want = 1.0F;
                    this.danger = Math.max(0.0F, Math.min(1.0F, (limit - health) / limit));
                }
            }

            float rate = dead ? DEATH_RATE : (want > this.level ? RISE_RATE : FALL_RATE);
            this.level = this.level + (want - this.level) * (1.0F - (float)Math.exp(-rate * dt));
            if (this.level < 0.003F && want == 0.0F) {
                this.level = 0.0F;
                this.phase = 0.0F;
            } else {
                float bpm = CALM_BPM + (PANIC_BPM - CALM_BPM) * this.danger;
                if (pulse.get() == Pulse.Breath) {
                    bpm *= 0.5F;
                }

                this.phase = (this.phase + dt * bpm / 60.0F) % 1.0F;
                float beat = this.beat();
                float shown = this.level * this.level * (3.0F - 2.0F * this.level);
                float strength = (float) (double) intensity.get() * shown * (0.45F + 0.55F * this.danger);
                float depth = (float) (double) reach.get() * Math.min(screenW, screenH) * (1.0F + 0.12F * beat);
                boolean manual = colorMode.get() == GlowColor.Manual;
                Color accent = manual ? null : themeAccent();
                Color base = manual ? glowColor.get() : accent;

                Renderer2D.COLOR.begin();
                for (int i = 0; i < BAND_REACH.length; i++) {
                    float alpha = strength * BAND_WEIGHT[i] * (0.6F + 0.4F * beat);
                    frame(screenW, screenH, depth * BAND_REACH[i], base, alpha);
                }

                if (edgeLine.get()) {
                    float line = Math.max(2.0F, depth * 0.07F);
                    float alpha = (float) (double) intensity.get() * shown * (0.2F + 0.55F * beat);
                    Color edge = manual ? edgeColor.get() : mix(accent, Color.WHITE, 0.5F);
                    frame(screenW, screenH, line, edge, alpha);
                }
                Renderer2D.COLOR.render();
            }
        }

        private float beat() {
            if (pulse.get() == Pulse.Steady) {
                return 0.35F;
            } else {
                return pulse.get() == Pulse.Breath
                    ? 0.5F - 0.5F * (float)Math.cos((float) (Math.PI * 2) * this.phase)
                    : Math.min(1.0F, bump(this.phase, 0.0F) + 0.62F * bump(this.phase, SECOND_BEAT));
            }
        }

        private static float bump(float at, float center) {
            float d = Math.abs(at - center);
            d = Math.min(d, 1.0F - d) / BEAT_WIDTH;
            return (float)Math.exp(-d * d);
        }

        private static Color themeAccent() {
            if (GuiThemes.get() instanceof MeteorGuiTheme theme) return theme.accentColor.get();
            return new Color(7, 255, 220);
        }

        private static Color mix(Color a, Color b, float k) {
            return new Color((int) (a.r + (b.r - a.r) * k), (int) (a.g + (b.g - a.g) * k), (int) (a.b + (b.b - a.b) * k), 255);
        }

        /** Four gradient strips, solid at the screen edge and clear on the inside. */
        private static void frame(float w, float h, float depth, Color color, float alpha) {
            int a = Math.round(255.0F * Math.max(0.0F, Math.min(1.0F, alpha)));
            if (!(depth < 1.0F) && a != 0) {
                Color edge = new Color(color.r, color.g, color.b, a);
                Color clear = new Color(color.r, color.g, color.b, 0);
                Renderer2D.COLOR.quad(0.0F, 0.0F, w, depth, edge, edge, clear, clear);
                Renderer2D.COLOR.quad(0.0F, h - depth, w, depth, clear, clear, edge, edge);
                Renderer2D.COLOR.quad(0.0F, 0.0F, depth, h, edge, clear, clear, edge);
                Renderer2D.COLOR.quad(w - depth, 0.0F, depth, h, clear, edge, edge, clear);
            }
        }
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.world == null || mc.player == null) return;
        if (rain.get()) {
            boolean r = mc.world.isRaining();
            if (r != wasRaining) { shama.addon.util.Chat.info("[Notify] rain %s", r ? "started" : "stopped"); wasRaining = r; }
        }
        if (durability.get() && cd-- <= 0) {
            var st = mc.player.getMainHandStack();
            if (st.isDamageable() && (st.getMaxDamage() - st.getDamage()) <= durabilityThreshold.get()) {
                shama.addon.util.Chat.warning("[Notify] held item low durability (%d left)", st.getMaxDamage() - st.getDamage());
                cd = 100;
            }
        }
    }

    // ------------------------------------------------------------------ rain toast (the old client's weather notifier)

    private ClientWorld toastLevel;
    private boolean toastRaining;
    private int toastChangedTicks;

    @EventHandler
    private void onRainToastTick(TickEvent.Post event) {
        if (!rainToast.get()) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientWorld current = mc.world;
        if (current != this.toastLevel) {
            this.toastLevel = current;
            this.toastRaining = false;
            this.toastChangedTicks = 0;
        }

        if (current != null && !(mc.currentScreen instanceof LevelLoadingScreen)) {
            if (current.isRaining() == this.toastRaining) {
                this.toastChangedTicks = 0;
            } else if (++this.toastChangedTicks >= 20) {
                this.toastRaining = !this.toastRaining;
                this.toastChangedTicks = 0;
                if (this.toastRaining) {
                    mc.getToastManager().add(new WeatherToast(this.rainToastSound.get()));
                }
            }
        } else {
            this.toastChangedTicks = 0;
        }
    }

    public static final class WeatherToast extends ChallengeToast {
        private static final Text TITLE = Text.literal("Weather Changed!");
        private static final Text MESSAGE = Text.literal("It started raining.");

        WeatherToast(boolean sound) {
            super(new ItemStack(Items.TRIDENT), TITLE, MESSAGE, sound);
        }
    }
}
