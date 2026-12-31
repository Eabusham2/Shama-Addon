package shama.addon.modules;

import java.util.concurrent.ThreadLocalRandom;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.fabricmc.fabric.api.resource.v1.pack.ModPackResources;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.api.metadata.ModDependency.Kind;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.resource.Resource;
import net.minecraft.text.OrderedText;
import net.minecraft.text.StringVisitable;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.Language;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import shama.addon.util.Humanize;

/**
 * Bypass++ — merged anti-detection tweaks (AntiCheatBypass + SusBypass + AmethystBypass).
 *   rotation-smoothing : eases large view snaps so aim-assist looks human.
 *   rotation-noise     : adds a tiny natural wobble to aim so it never looks robotic.
 *   macro-timing-jitter: varies the fixed delays of command macros by up to a fifth either way.
 *   translation-guard  : when a server makes your client read a sign or anvil name, Meteor's and Shama's own
 *                        translation keys and key names come back untranslated, so the server can't tell they are installed.
 * All client-side; nothing is sent that you didn't already send.
 */
public class Bypass extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Boolean> rotationSmoothing = sg.add(new BoolSetting.Builder().name("rotation-smoothing").description("How smoothly rotations are applied.").defaultValue(true).build());
    private final Setting<Double> maxDelta = sg.add(new DoubleSetting.Builder().name("max-rotation-step").description("Max degrees the view may snap per tick.").defaultValue(35).min(5).sliderRange(10, 90).visible(rotationSmoothing::get).build());
    private final Setting<Boolean> rotationNoise = sg.add(new BoolSetting.Builder().name("rotation-noise (risky)").description("Add a tiny, natural wobble to your aim so it never sits perfectly still or moves in perfectly straight lines — the kind of thing that flags aim-assist.").defaultValue(false).build());
    private final Setting<Double> noiseAmount = sg.add(new DoubleSetting.Builder().name("noise-amount").description("How much wobble to add, in degrees (keep it small — 0.5 to 2 feels natural).").defaultValue(1.0).min(0.1).max(5).sliderRange(0.2, 3).visible(rotationNoise::get).build());

    private final SettingGroup sgTiming = settings.createGroup("Timing");
    private final Setting<Boolean> macroJitter = sgTiming.add(new BoolSetting.Builder().name("macro-timing-jitter").description("Vary the fixed delays of command macros (chunk reload in anti-anti-esp++, anti-afk++) by up to a fifth either way, so they don't run like clockwork.").defaultValue(true).build());

    private final SettingGroup sgGuard = settings.createGroup("Translation guard");
    private final Setting<Boolean> translationGuard = sgGuard.add(new BoolSetting.Builder().name("translation-guard").description("When a server makes your client fill in a sign or anvil name, keep Meteor's and Shama's own translation keys and key names untranslated, so the server can't use them to tell these mods are installed.").defaultValue(true).build());

    private static volatile Bypass active;

    private float lastYaw, lastPitch;

    public Bypass() { super(shama.addon.ShamaAddon.MISC, "bypass++", "Small client-side tweaks that make other modules look more legitimate to anti-cheats."); }

    @Override public void onActivate() { active = this; if (mc.player != null) { lastYaw = mc.player.getYaw(); lastPitch = mc.player.getPitch(); } }

    @Override public void onDeactivate() { active = null; }

    /** A macro's fixed delay, varied by up to a fifth either way while macro-timing-jitter is on. */
    public static int macroDelay(int baseTicks) {
        Bypass m = active;
        return m != null && m.macroJitter.get() ? TickJitter.apply(baseTicks) : baseTicks;
    }

    static boolean translationGuardOn() {
        Bypass m = active;
        return m != null && m.translationGuard.get();
    }

    /** Varies a delay in ticks by up to 20% either way, never below one tick. */
    public static final class TickJitter {
        private static final float VARIANCE = 0.2F;

        private TickJitter() {
        }

        public static int apply(int baseTicks) {
            if (baseTicks <= 0) {
                return baseTicks;
            } else {
                int span = Math.max(1, Math.round(baseTicks * VARIANCE));
                int delta = ThreadLocalRandom.current().nextInt(-span, span + 1);
                return Math.max(1, baseTicks + delta);
            }
        }
    }

    /** How long a person takes to open and close an inventory screen, in ticks. */
    public static final class HumanInventoryTiming {
        private HumanInventoryTiming() {
        }

        public static int openGuiDelayTicks() {
            return TickJitter.apply(4) + ThreadLocalRandom.current().nextInt(0, 3);
        }

        public static int closeGuiDelayTicks() {
            return TickJitter.apply(2) + ThreadLocalRandom.current().nextInt(0, 2);
        }
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || !rotationSmoothing.get()) return;
        float m = (float) (double) maxDelta.get();
        float yaw = mc.player.getYaw(), pitch = mc.player.getPitch();
        float dy = net.minecraft.util.math.MathHelper.clamp(yaw - lastYaw, -m, m);
        float dp = net.minecraft.util.math.MathHelper.clamp(pitch - lastPitch, -m, m);
        mc.player.setYaw(lastYaw + dy);
        mc.player.setPitch(lastPitch + dp);
        lastYaw = mc.player.getYaw(); lastPitch = mc.player.getPitch();
    }

    @EventHandler
    private void onNoiseTick(TickEvent.Post event) {
        if (mc.player == null || !rotationNoise.get()) return;
        float amt = (float) (double) noiseAmount.get();
        mc.player.setYaw(mc.player.getYaw() + Humanize.rotationNoise(amt));
        mc.player.setPitch(net.minecraft.util.math.MathHelper.clamp(mc.player.getPitch() + Humanize.rotationNoise(amt), -90f, 90f));
    }

    public static final class TranslationGuard {
        private static final Logger LOGGER = LoggerFactory.getLogger("Shama");
        private static final String MOD_ID = "shama-addon";
        private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);
        private static final ThreadLocal<TranslationGuard.Load> LOAD = new ThreadLocal<>();
        private static volatile int activeCount;
        private static volatile Set<String> hidden;
        private static volatile Set<String> ourMods;
        private static volatile TranslationGuard.Snapshot snapshot;
        private static Language wrapped;
        private static Set<String> guardedKeys;
        private static Language guarded;

        private TranslationGuard() {
        }

        public static boolean active() {
            return activeCount > 0 && DEPTH.get()[0] > 0 && Bypass.translationGuardOn();
        }

        public static String plain(Text component) {
            enter();

            String var1;
            try {
                var1 = component.getString();
            } finally {
                exit();
            }

            return var1;
        }

        public static void run(Runnable action) {
            enter();

            try {
                action.run();
            } finally {
                exit();
            }
        }

        public static synchronized Language language(Language real) {
            if (real == null) {
                return null;
            } else {
                Set<String> keys = hidden();
                if (real != wrapped || keys != guardedKeys) {
                    wrapped = real;
                    guardedKeys = keys;
                    guarded = new TranslationGuard.GuardedLanguage(real, keys);
                }

                return guarded;
            }
        }

        public static Text keybind(String name) {
            KeyBinding mapping = KeyBinding.byId(name);
            return (Text)(mapping != null && !hidden().contains(name) ? mapping.getBoundKeyLocalizedText() : Text.translatable(name));
        }

        public static void beginLoad() {
            LOAD.set(new TranslationGuard.Load());
        }

        /** The language file about to be read, noted from its getInputStream call so tap knows whose keys follow. */
        public static void noteResource(Resource resource) {
            TranslationGuard.Load load = LOAD.get();
            if (load != null) load.current = resource;
        }

        public static BiConsumer<String, String> tap(BiConsumer<String, String> output) {
            TranslationGuard.Load load = LOAD.get();
            return load == null || load.current == null ? output : tap(load.current, output);
        }

        public static BiConsumer<String, String> tap(Resource resource, BiConsumer<String, String> output) {
            TranslationGuard.Load load = LOAD.get();
            if (load == null) {
                return output;
            } else {
                load.seen = true;
                return ours(resource) ? (key, value) -> {
                    output.accept(key, value);
                    load.provided.add(key);
                } : (key, value) -> {
                    output.accept(key, value);
                    load.clean.put(key, value);
                };
            }
        }

        public static void endLoad() {
            TranslationGuard.Load load = LOAD.get();
            LOAD.remove();
            if (load != null && load.seen) {
                load.clean.keySet().retainAll(load.provided);
                snapshot = new TranslationGuard.Snapshot(Map.copyOf(load.clean), Set.copyOf(load.provided));
            }
        }

        private static void enter() {
            int[] depth = DEPTH.get();
            if (depth[0]++ == 0) {
                synchronized (TranslationGuard.class) {
                    activeCount++;
                }
            }
        }

        private static void exit() {
            int[] depth = DEPTH.get();
            if (depth[0] > 0 && --depth[0] == 0) {
                synchronized (TranslationGuard.class) {
                    activeCount--;
                }
            }
        }

        private static boolean ours(Resource resource) {
            return resource.getPack() instanceof ModPackResources pack ? ours(pack.getFabricModMetadata()) : ourMods().contains(resource.getPackId());
        }

        private static Set<String> ourMods() {
            Set<String> ids = ourMods;
            if (ids != null) {
                return ids;
            } else {
                Set<String> collected = new HashSet<>();

                for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
                    if (ours(mod.getMetadata())) {
                        collected.add(mod.getMetadata().getId());
                    }
                }

                ids = Set.copyOf(collected);
                ourMods = ids;
                return ids;
            }
        }

        private static Set<String> hidden() {
            Set<String> keys = hidden;
            if (keys != null) {
                return keys;
            } else {
                synchronized (TranslationGuard.class) {
                    if (hidden != null) {
                        return hidden;
                    } else {
                        Set<String> collected = new HashSet<>();
                        Set<String> namespaces = new HashSet<>();
                        namespaces.add("shama-addon");
                        namespaces.add("meteor-client");

                        for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
                            if (ours(mod.getMetadata())) {
                                collect(mod, collected, namespaces);
                            }
                        }

                        GameOptions options = MinecraftClient.getInstance().options;
                        if (options != null) {
                            for (KeyBinding mapping : options.allKeys) {
                                Identifier category = mapping.getCategory().comp_4879();
                                if (namespaces.contains(category.getNamespace())) {
                                    collected.add(mapping.getId());
                                    collected.add("key.category." + category.getNamespace() + "." + category.getPath());
                                }
                            }
                        }

                        Set<String> result = Set.copyOf(collected);
                        if (options != null) {
                            hidden = result;
                        }

                        return result;
                    }
                }
            }
        }

        /** Shama, Meteor, and every mod that needs either (other Meteor addons). */
        private static boolean ours(ModMetadata metadata) {
            if (MOD_ID.equals(metadata.getId()) || "meteor-client".equals(metadata.getId())) {
                return true;
            } else {
                for (ModDependency dependency : metadata.getDependencies()) {
                    if (dependency.getKind() == Kind.DEPENDS && (MOD_ID.equals(dependency.getModId()) || "meteor-client".equals(dependency.getModId()))) {
                        return true;
                    }
                }

                return false;
            }
        }

        private static void collect(ModContainer mod, Set<String> keys, Set<String> namespaces) {
            for (Path root : mod.getRootPaths()) {
                Path assets = root.resolve("assets");
                if (Files.isDirectory(assets)) {
                    for (Path space : list(assets)) {
                        if (Files.isDirectory(space)) {
                            namespaces.add(space.getFileName().toString().replace("/", ""));
                            Path lang = space.resolve("lang");
                            if (Files.isDirectory(lang)) {
                                for (Path file : list(lang)) {
                                    if (file.getFileName().toString().endsWith(".json")) {
                                        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                                            JsonElement json = JsonParser.parseReader(reader);
                                            if (json.isJsonObject()) {
                                                keys.addAll(json.getAsJsonObject().keySet());
                                            }
                                        } catch (RuntimeException | IOException var16) {
                                            LOGGER.warn("Could not read {}", file, var16);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        private static List<Path> list(Path directory) {
            try {
                List var2;
                try (Stream<Path> entries = Files.list(directory)) {
                    var2 = entries.toList();
                }

                return var2;
            } catch (IOException var6) {
                LOGGER.warn("Could not list {}", directory, var6);
                return List.of();
            }
        }
        private static final class GuardedLanguage extends Language {
            private final Language real;
            private final Set<String> hidden;

            GuardedLanguage(Language real, Set<String> hidden) {
                this.real = real;
                this.hidden = hidden;
            }

            @Override
            public String get(String key, String fallback) {
                TranslationGuard.Snapshot current = TranslationGuard.snapshot;
                if (current != null) {
                    return current.provided().contains(key) ? current.clean().getOrDefault(key, fallback) : this.real.get(key, fallback);
                } else {
                    return this.hidden.contains(key) ? fallback : this.real.get(key, fallback);
                }
            }

            @Override
            public boolean hasTranslation(String key) {
                TranslationGuard.Snapshot current = TranslationGuard.snapshot;
                if (current != null) {
                    return current.provided().contains(key) ? current.clean().containsKey(key) : this.real.hasTranslation(key);
                } else {
                    return !this.hidden.contains(key) && this.real.hasTranslation(key);
                }
            }

            @Override
            public boolean isRightToLeft() {
                return this.real.isRightToLeft();
            }

            @Override
            public OrderedText reorder(StringVisitable text) {
                return this.real.reorder(text);
            }
        }
        private static final class Load {
            private final Map<String, String> clean = new HashMap<>();
            private final Set<String> provided = new HashSet<>();
            private boolean seen;
            private Resource current;
        }
        private record Snapshot(Map<String, String> clean, Set<String> provided) {
        }
    }
}
