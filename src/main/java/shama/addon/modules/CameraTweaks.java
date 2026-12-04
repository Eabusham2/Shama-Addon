package shama.addon.modules;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.vertex.VertexFormat.DrawMode;
import java.nio.ByteBuffer;
import java.util.OptionalInt;
import java.util.function.Supplier;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.SimpleFramebuffer;
import net.minecraft.client.gl.UniformType;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.Identifier;
import org.lwjgl.BufferUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Camera Tweaks — camera and picture tweaks: a custom FOV and a toggle to kill view-bobbing (through the game options),
 * plus motion blur when you turn and colour grading (vibrance, contrast, warmth, vignette) as screen passes drawn
 * right after the world.
 */
public class CameraTweaks extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Boolean> customFov = sg.add(new BoolSetting.Builder().name("custom-fov").description("Force a specific FOV while active.").defaultValue(true).build());
    private final Setting<Integer> fov = sg.add(new IntSetting.Builder().name("fov").description("The field-of-view value to force.").defaultValue(90).min(30).max(160).sliderRange(30, 140).visible(customFov::get).build());
    private final Setting<Boolean> renderFov = sg.add(new BoolSetting.Builder().name("render-time-fov").description("The old client's custom FOV: apply the FOV while the game draws instead of changing your FOV option, so values past 110 work, your option is never touched, chunks re-cull for the new view and screen overlays keep their size.").defaultValue(false).visible(customFov::get).onChanged(v -> scheduleTerrainUpdate()).build());
    private final Setting<Boolean> noBob = sg.add(new BoolSetting.Builder().name("no-view-bob").description("Disable view bobbing.").defaultValue(false).build());

    private final SettingGroup sgBlur = settings.createGroup("Motion blur");
    private final Setting<Boolean> motionBlur = sgBlur.add(new BoolSetting.Builder().name("motion-blur").description("Adds motion blur when you turn.").defaultValue(false).build());
    private final Setting<Integer> blurStrength = sgBlur.add(new IntSetting.Builder().name("blur-strength").description("How much of the last frame is kept (%).").defaultValue(50).range(10, 90).sliderRange(10, 90).visible(motionBlur::get).build());

    private final SettingGroup sgGrade = settings.createGroup("Color grading");
    private final Setting<Boolean> colorGrading = sgGrade.add(new BoolSetting.Builder().name("color-grading").description("Adds colour, contrast and a vignette to the world.").defaultValue(false).build());
    private final Setting<Integer> vibrance = sgGrade.add(new IntSetting.Builder().name("vibrance").description("Boosts dull colours more than already-bright ones.").defaultValue(35).range(0, 100).sliderRange(0, 100).visible(colorGrading::get).build());
    private final Setting<Integer> contrast = sgGrade.add(new IntSetting.Builder().name("contrast").description("Pushes darks darker and lights lighter.").defaultValue(8).range(-20, 40).sliderRange(-20, 40).visible(colorGrading::get).build());
    private final Setting<Integer> brightness = sgGrade.add(new IntSetting.Builder().name("brightness").description("Overall exposure.").defaultValue(3).range(-20, 30).sliderRange(-20, 30).visible(colorGrading::get).build());
    private final Setting<Integer> warmth = sgGrade.add(new IntSetting.Builder().name("warmth").description("Positive is warmer (orange), negative is cooler (blue).").defaultValue(15).range(-100, 100).sliderRange(-100, 100).visible(colorGrading::get).build());
    private final Setting<Integer> vignette = sgGrade.add(new IntSetting.Builder().name("vignette").description("Darkens the corners of the screen.").defaultValue(30).range(0, 100).sliderRange(0, 100).visible(colorGrading::get).build());

    private static volatile CameraTweaks active;

    private int savedFov;
    private boolean savedBob;
    private boolean saved;

    public CameraTweaks() { super(shama.addon.ShamaAddon.MISC, "camera-tweaks++", "Custom FOV, view-bob, motion blur and colour grading."); }

    /** Called by the game-renderer mixin once the world has been drawn for the frame. */
    public static void afterWorld(boolean worldRendered) {
        CameraTweaks module = active;
        if (module == null) return;
        if (module.colorGrading.get()) {
            ColorGradingPass.apply(
                worldRendered,
                module.vibrance.get() / 100.0F,
                1.0F + module.contrast.get() / 100.0F,
                1.0F + module.brightness.get() / 100.0F,
                module.warmth.get() / 100.0F,
                module.vignette.get() / 100.0F
            );
        } else {
            ColorGradingPass.release();
        }
        if (module.motionBlur.get()) {
            MotionBlurPass.apply(worldRendered, module.blurStrength.get() / 100.0F);
        } else {
            MotionBlurPass.release();
        }
    }

    @Override
    public void onActivate() {
        active = this;
        if (mc.options == null) return;
        savedFov = mc.options.getFov().getValue();
        savedBob = mc.options.getBobView().getValue();
        saved = true;
    }

    @Override
    public void onDeactivate() {
        active = null;
        screenEffectScale = 1.0F;
        if (culledFov != Integer.MIN_VALUE) {
            culledFov = Integer.MIN_VALUE;
            scheduleTerrainUpdate();
        }
        if (RenderSystem.isOnRenderThread()) {
            MotionBlurPass.release();
            ColorGradingPass.release();
        } else {
            MinecraftClient.getInstance().execute(() -> {
                if (active == null) {
                    MotionBlurPass.release();
                    ColorGradingPass.release();
                }
            });
        }
        if (mc.options != null && saved) {
            mc.options.getFov().setValue(savedFov);
            mc.options.getBobView().setValue(savedBob);
        }
        saved = false;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.options == null) return;
        if (customFov.get() && !renderFov.get()) mc.options.getFov().setValue(fov.get());
        if (customFov.get() && renderFov.get() && fov.get() != culledFov) {
            culledFov = fov.get();
            scheduleTerrainUpdate();
        }
        if (noBob.get()) mc.options.getBobView().setValue(false);
    }

    private static final class MotionBlurPass {
        private static final Logger LOGGER = LoggerFactory.getLogger("Shama");
        private static final RenderPipeline PIPELINE = RenderPipeline.builder()
            .withLocation(Identifier.of("shama-addon", "pipeline/motion_blur"))
            .withVertexShader("core/screenquad")
            .withFragmentShader(Identifier.of("shama-addon", "core/motion_blur"))
            .withSampler("InSampler")
            .withUniform("MotionBlurConfig", UniformType.UNIFORM_BUFFER)
            .withBlend(BlendFunction.TRANSLUCENT)
            .withColorWrite(true, false)
            .withDepthWrite(false)
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .withVertexFormat(VertexFormats.EMPTY, DrawMode.TRIANGLES)
            .build();
        private static final Supplier<String> PASS_LABEL = () -> "Shama motion blur";
        private static final Supplier<String> CONFIG_LABEL = () -> "Shama motion blur config";
        private static final int CONFIG_SIZE = 16;
        private static final long STALE_NANOS = 1000000000L;
        private static final float MIN_RETENTION = 0.003921569F;
        private static SimpleFramebuffer history;
        private static GpuBuffer config;
        private static GpuBufferSlice configSlice;
        private static ByteBuffer configData;
        private static boolean primed;
        private static long lastFrameNanos;
        private static int levelKey;
        private static int seed;
        private static boolean invalidShaderLogged;

        private MotionBlurPass() {
        }

        static void apply(boolean worldRendered, float retention60) {
            MinecraftClient mc = MinecraftClient.getInstance();
            Framebuffer main = mc.getFramebuffer();
            GpuTexture mainColor = main.getColorAttachment();
            if (worldRendered
                && mc.world != null
                && mc.isFinishedLoading()
                && !mc.gameRenderer.isRenderingPanorama()
                && mainColor != null
                && main.textureWidth > 0
                && main.textureHeight > 0) {
                long now = System.nanoTime();
                long gap = now - lastFrameNanos;
                lastFrameNanos = now;
                int level = System.identityHashCode(mc.world);
                if (level != levelKey) {
                    levelKey = level;
                    primed = false;
                }

                if (history == null) {
                    allocate(main.textureWidth, main.textureHeight);
                    primed = false;
                } else if (history.textureWidth != main.textureWidth || history.textureHeight != main.textureHeight) {
                    history.resize(main.textureWidth, main.textureHeight);
                    primed = false;
                }

                GpuDevice device = RenderSystem.getDevice();
                CommandEncoder encoder = device.createCommandEncoder();
                if (primed && gap > 0L && gap < 1000000000L) {
                    float retention = (float)Math.pow(retention60, gap * 6.0E-8);
                    if (retention >= 0.003921569F && shaderReady(device)) {
                        blend(encoder, main, retention);
                    }
                }

                encoder.copyTextureToTexture(mainColor, history.getColorAttachment(), 0, 0, 0, 0, 0, main.textureWidth, main.textureHeight);
                primed = true;
            } else {
                primed = false;
            }
        }

        private static void blend(CommandEncoder encoder, Framebuffer main, float retention) {
            seed = seed + 1 & 63;
            configData.putFloat(0, retention);
            configData.putFloat(4, seed * 7.0F);
            encoder.writeToBuffer(configSlice, configData);

            try (RenderPass pass = encoder.createRenderPass(PASS_LABEL, main.getColorAttachmentView(), OptionalInt.empty())) {
                pass.setPipeline(PIPELINE);
                pass.setUniform("MotionBlurConfig", configSlice);
                pass.bindTexture("InSampler", history.getColorAttachmentView(), RenderSystem.getSamplerCache().get(FilterMode.NEAREST));
                pass.draw(0, 3);
            }
        }

        private static boolean shaderReady(GpuDevice device) {
            if (device.precompilePipeline(PIPELINE).isValid()) {
                invalidShaderLogged = false;
                return true;
            } else {
                if (!invalidShaderLogged) {
                    invalidShaderLogged = true;
                    LOGGER.warn("Motion Blur shader {} did not compile; frames are passed through unblurred", PIPELINE.getFragmentShader());
                }

                return false;
            }
        }

        private static void allocate(int width, int height) {
            history = new SimpleFramebuffer("Shama motion blur history", width, height, false);
            config = RenderSystem.getDevice().createBuffer(CONFIG_LABEL, 136, 16L);
            configSlice = config.slice();
            configData = BufferUtils.createByteBuffer(16);
        }

        static void release() {
            if (history != null) {
                history.delete();
                history = null;
            }

            if (config != null) {
                config.close();
                config = null;
            }

            configSlice = null;
            configData = null;
            primed = false;
            lastFrameNanos = 0L;
            levelKey = 0;
        }
    }

    private static final class ColorGradingPass {
        private static final Logger LOGGER = LoggerFactory.getLogger("Shama");
        private static final RenderPipeline PIPELINE = RenderPipeline.builder()
            .withLocation(Identifier.of("shama-addon", "pipeline/color_grading"))
            .withVertexShader("core/screenquad")
            .withFragmentShader(Identifier.of("shama-addon", "core/color_grading"))
            .withSampler("InSampler")
            .withUniform("ColorGradingConfig", UniformType.UNIFORM_BUFFER)
            .withoutBlend()
            .withColorWrite(true, false)
            .withDepthWrite(false)
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .withVertexFormat(VertexFormats.EMPTY, DrawMode.TRIANGLES)
            .build();
        private static final Supplier<String> PASS_LABEL = () -> "Shama color grading";
        private static final Supplier<String> CONFIG_LABEL = () -> "Shama color grading config";
        private static final int CONFIG_SIZE = 32;
        private static SimpleFramebuffer copy;
        private static GpuBuffer config;
        private static GpuBufferSlice configSlice;
        private static ByteBuffer configData;
        private static boolean invalidShaderLogged;

        private ColorGradingPass() {
        }

        static void apply(boolean worldRendered, float vibrance, float contrast, float exposure, float warmth, float vignette) {
            MinecraftClient mc = MinecraftClient.getInstance();
            Framebuffer main = mc.getFramebuffer();
            GpuTexture mainColor = main.getColorAttachment();
            if (worldRendered
                && mc.world != null
                && mc.isFinishedLoading()
                && !mc.gameRenderer.isRenderingPanorama()
                && mainColor != null
                && main.textureWidth > 0
                && main.textureHeight > 0) {
                if (copy == null) {
                    allocate(main.textureWidth, main.textureHeight);
                } else if (copy.textureWidth != main.textureWidth || copy.textureHeight != main.textureHeight) {
                    copy.resize(main.textureWidth, main.textureHeight);
                }

                GpuDevice device = RenderSystem.getDevice();
                if (shaderReady(device)) {
                    CommandEncoder encoder = device.createCommandEncoder();
                    encoder.copyTextureToTexture(mainColor, copy.getColorAttachment(), 0, 0, 0, 0, 0, main.textureWidth, main.textureHeight);
                    configData.putFloat(0, vibrance);
                    configData.putFloat(4, contrast);
                    configData.putFloat(8, exposure);
                    configData.putFloat(12, warmth);
                    configData.putFloat(16, vignette);
                    encoder.writeToBuffer(configSlice, configData);

                    try (RenderPass pass = encoder.createRenderPass(PASS_LABEL, main.getColorAttachmentView(), OptionalInt.empty())) {
                        pass.setPipeline(PIPELINE);
                        pass.setUniform("ColorGradingConfig", configSlice);
                        pass.bindTexture("InSampler", copy.getColorAttachmentView(), RenderSystem.getSamplerCache().get(FilterMode.NEAREST));
                        pass.draw(0, 3);
                    }
                }
            }
        }

        private static boolean shaderReady(GpuDevice device) {
            if (device.precompilePipeline(PIPELINE).isValid()) {
                invalidShaderLogged = false;
                return true;
            } else {
                if (!invalidShaderLogged) {
                    invalidShaderLogged = true;
                    LOGGER.warn("Color Grading shader {} did not compile; the picture is left as it is", PIPELINE.getFragmentShader());
                }

                return false;
            }
        }

        private static void allocate(int width, int height) {
            copy = new SimpleFramebuffer("Shama color grading copy", width, height, false);
            config = RenderSystem.getDevice().createBuffer(CONFIG_LABEL, 136, 32L);
            configSlice = config.slice();
            configData = BufferUtils.createByteBuffer(32);
        }

        static void release() {
            if (copy != null) {
                copy.delete();
                copy = null;
            }

            if (config != null) {
                config.close();
                config = null;
            }

            configSlice = null;
            configData = null;
        }
    }

    // ------------------------------------------------------------------ render-time FOV (the old client's custom FOV)

    private static float screenEffectScale = 1.0F;
    private int culledFov = Integer.MIN_VALUE;

    /** Called by the FOV mixin: the FOV to draw with, or the game's own when render-time FOV is off. */
    public static float renderFov(float original) {
        CameraTweaks module = active;
        return module != null && module.customFov.get() && module.renderFov.get() ? module.fov.get() : original;
    }

    public static void hudFovApplied(float vanilla, float applied) {
        screenEffectScale = vanilla == applied ? 1.0F : (float)(Math.tan(Math.toRadians(applied) * 0.5) / Math.tan(Math.toRadians(vanilla) * 0.5));
    }

    public static float screenEffectScale() {
        return screenEffectScale;
    }

    private static void scheduleTerrainUpdate() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null) {
            if (!mc.isOnThread()) {
                mc.execute(CameraTweaks::scheduleTerrainUpdate);
            } else {
                if (mc.world != null && mc.worldRenderer != null) {
                    mc.worldRenderer.scheduleTerrainUpdate();
                }
            }
        }
    }
}
