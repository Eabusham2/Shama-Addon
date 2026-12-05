package shama.addon.util;

import java.util.Arrays;
import java.util.function.Consumer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.EntityRenderManager;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.item.ItemRenderState;
import net.minecraft.client.render.model.json.Transformation;
import net.minecraft.client.util.math.MatrixStack.Entry;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerModelPart;
import net.minecraft.entity.player.PlayerSkinType;
import net.minecraft.entity.player.SkinTextures;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemDisplayContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import shama.addon.mixin.AccessorHandItemLayer;
import shama.addon.mixin.AccessorHandItemRenderState;

/** First-person hand and knife rendering from the old client: your own arm holding the item, the voxel knife meshes and skins (butterfly, karambit, katana), their materials, the inspect animations and the slash trail. Used by swing-speed++. */
public final class Knife {
    private Knife() {
    }

    public static final class FirstPersonArm {
        public static final Vector3f FOREARM = new Vector3f(0.75F, -0.45F, 0.5F).normalize();
        public static final float ELBOW = 0.6F;
        private static final Vector3f ARM_UP = new Vector3f(0.0F, 1.0F, 0.0F);
        private static final float ARM_FIST = 0.5F;
        private static final float ARM_SHOULDER = -0.625F;
        private static final float SHOULDER_STRETCH = 3.0F;
        private static final float HANDLE_INSET = 0.1875F;
        private static final float BLOCK_BELOW = 0.17F;
        private static final Vector3f BLOCK_SHIFT = new Vector3f(0.09F, 0.0F, 0.06F);
        private static final ItemRenderState MODEL = new ItemRenderState();

        private FirstPersonArm() {
        }

        public static FirstPersonArm.Arm arm() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            if (player != null && !player.isInvisible()) {
                EntityRenderManager dispatcher = mc.getEntityRenderDispatcher();
                PlayerEntityRenderer<AbstractClientPlayerEntity> renderer = dispatcher.getPlayerRenderer(player);
                SkinTextures skin = player.getSkin();
                SkinTextures swapped = shama.addon.modules.FakeVisuals.skinFor(player.getId(), skin);
                if (swapped != skin) {
                    PlayerEntityRenderer<AbstractClientPlayerEntity> byModel = ((shama.addon.mixin.AccessorSkinChangeEntityRenderManager)dispatcher)
                        .shama$skinChangePlayerRenderers()
                        .get(swapped.comp_1629());
                    if (byModel != null) {
                        renderer = byModel;
                    }

                    skin = swapped;
                }

                return new FirstPersonArm.Arm(
                    renderer,
                    skin.comp_1626().comp_3627(),
                    player.isModelPartVisible(PlayerModelPart.RIGHT_SLEEVE),
                    player.isModelPartVisible(PlayerModelPart.LEFT_SLEEVE),
                    skin.comp_1629() == PlayerSkinType.SLIM
                );
            } else {
                return null;
            }
        }

        public static void hold(
            MatrixStack pose,
            FirstPersonArm.Arm arm,
            ItemStack stack,
            ItemDisplayContext context,
            LivingEntity holder,
            OrderedRenderCommandQueue collector,
            int light,
            float dx,
            float dy,
            float dz
        ) {
            Vector3f grip = grip(stack, context, holder);
            if (grip != null) {
                Vector3f elbow = new Vector3f(grip).fma(0.6F, FOREARM);
                grip.add(dx, dy, dz);
                boolean left = context.isLeftHand();
                pose.push();
                if (left) {
                    pose.scale(-1.0F, 1.0F, 1.0F);
                }

                place(pose, grip, elbow, arm.slim(), posed -> arm.draw(posed, left, collector, light));
                pose.pop();
            }
        }

        public static Vector3f grip(ItemStack stack, ItemDisplayContext context, LivingEntity holder) {
            if (!stack.isEmpty()
                && !stack.isOf(Items.BOW)
                && !stack.isOf(Items.CROSSBOW)
                && !stack.isOf(Items.SHIELD)
                && !stack.isOf(Items.TRIDENT)
                && !stack.isOf(Items.SPYGLASS)) {
                MinecraftClient.getInstance()
                    .getItemModelManager()
                    .clearAndUpdate(MODEL, stack, context, holder.getEntityWorld(), holder, holder.getId() + context.ordinal());
                AccessorHandItemRenderState state = (AccessorHandItemRenderState)MODEL;
                if (state.shama$handLayerCount() <= 0) {
                    return null;
                } else {
                    AccessorHandItemLayer layer = (AccessorHandItemLayer)state.shama$handLayers()[0];
                    Transformation transform = layer.shama$handTransform();
                    Entry display = new Entry();
                    if (transform != null) {
                        transform.apply(context.isLeftHand(), display);
                    }

                    Matrix4f m = display.getPositionMatrix();
                    if (!MODEL.isSideLit()) {
                        float[] handle = handle(layer.shama$handExtents() != null ? layer.shama$handExtents().get() : null);
                        Vector3f grip = m.transformPosition(handle[0] - 0.5F, handle[1] - 0.5F, 0.0F, new Vector3f());
                        if (context.isLeftHand()) {
                            grip.x = -grip.x;
                        }

                        return grip;
                    } else if (!(stack.getItem() instanceof BlockItem)) {
                        return null;
                    } else {
                        Vector3f center = m.transformPosition(0.0F, 0.0F, 0.0F, new Vector3f());
                        if (context.isLeftHand()) {
                            center.x = -center.x;
                        }

                        return blockGrip(center, transform != null ? transform.scale().y() : 1.0F);
                    }
                }
            } else {
                return null;
            }
        }

        public static Vector3f blockGrip(Vector3f center, float scale) {
            return new Vector3f(center).add(BLOCK_SHIFT).sub(0.0F, 0.5F * scale + 0.17F, 0.0F);
        }

        public static float[] handle(Vector3fc[] extents) {
            float lowest = Float.MAX_VALUE;
            if (extents != null) {
                for (Vector3fc p : extents) {
                    if (!squareCorner(p)) {
                        lowest = Math.min(lowest, p.x() + p.y());
                    }
                }
            }

            if (lowest == Float.MAX_VALUE) {
                return new float[]{0.1875F, 0.1875F};
            } else {
                float x = 0.0F;
                float y = 0.0F;
                int tied = 0;

                for (Vector3fc px : extents) {
                    if (!squareCorner(px) && !(px.x() + px.y() > lowest + 1.0E-4F)) {
                        x += px.x();
                        y += px.y();
                        tied++;
                    }
                }

                return new float[]{x / tied + 0.1875F, y / tied + 0.1875F};
            }
        }

        private static boolean squareCorner(Vector3fc p) {
            return (p.x() < 1.0E-4F || p.x() > 0.9999F) && (p.y() < 1.0E-4F || p.y() > 0.9999F);
        }

        public static void place(MatrixStack pose, Vector3f hand, Vector3f elbow, boolean slim, Consumer<MatrixStack> draw) {
            Vector3f along = new Vector3f(hand).sub(elbow).normalize();
            Vector3f front = new Vector3f(ARM_UP).fma(-ARM_UP.dot(along), along).normalize();
            Vector3f side = new Vector3f(along).cross(front);
            pose.push();
            pose.translate(hand.x, hand.y, hand.z);
            pose.multiply(new Quaternionf().setFromNormalized(new Matrix3f(side, along, front)));
            drawPart(pose, slim, draw);
            pose.translate(0.0F, -0.625F, 0.0F);
            pose.scale(-1.0F, -3.0F, 1.0F);
            pose.translate(0.0F, 0.625F, 0.0F);
            drawPart(pose, slim, draw);
            pose.pop();
        }

        private static void drawPart(MatrixStack pose, boolean slim, Consumer<MatrixStack> draw) {
            pose.push();
            pose.translate(slim ? 0.03125F : 0.0625F, -0.5F, 0.0F);
            pose.multiply(RotationAxis.POSITIVE_Z.rotation(-0.1F));
            pose.translate(0.3125F, -0.125F, 0.0F);
            draw.accept(pose);
            pose.pop();
        }

        public static void shoulder(MatrixStack pose, boolean right, boolean slim) {
            float pivotX = right ? -0.3125F : 0.3125F;
            float pivotY = 0.125F;
            float tilt = right ? 0.1F : -0.1F;
            float middle = (right ? -1.0F : 1.0F) * (slim ? 0.5F : 1.0F) / 16.0F;
            float top = -0.125F;
            pose.translate(pivotX, pivotY, 0.0F);
            pose.multiply(RotationAxis.POSITIVE_Z.rotation(tilt));
            pose.translate(middle, top, 0.0F);
            pose.scale(-1.0F, -3.0F, 1.0F);
            pose.translate(-middle, -top, 0.0F);
            pose.multiply(RotationAxis.POSITIVE_Z.rotation(-tilt));
            pose.translate(-pivotX, -pivotY, 0.0F);
        }
        public record Arm(PlayerEntityRenderer<AbstractClientPlayerEntity> renderer, Identifier texture, boolean rightSleeve, boolean leftSleeve, boolean slim) {
            public void draw(MatrixStack pose, boolean left, OrderedRenderCommandQueue collector, int light) {
                if (left) {
                    pose.scale(-1.0F, 1.0F, 1.0F);
                    this.renderer.renderLeftArm(pose, collector, light, this.texture, this.leftSleeve);
                } else {
                    this.renderer.renderRightArm(pose, collector, light, this.texture, this.rightSleeve);
                }
            }
        }
    }

    public static final class InspectAnimation {
        public static final String CLASSIC = "Classic";
        public static final String TWIRL = "Twirl";
        public static final int X = 0;
        public static final int Y = 1;
        public static final int Z = 2;
        public static final int YAW = 3;
        public static final int PITCH = 4;
        public static final int ROLL = 5;
        public static final int FLIP = 6;
        public static final int SPIN = 7;
        public static final int PART_A = 8;
        public static final int PART_B = 9;
        public static final int SHINE = 10;
        public static final int SLIDE = 11;
        public static final int DRAW = 12;
        public static final int SHEATH = 13;
        public static final int OFF_HAND = 14;
        public static final int OFF_AT = 15;
        public static final int CHANNELS = 16;
        public static final float GRIP_X = 0.07F;
        public static final float GRIP_Y = -0.05F;
        public static final float GRIP_Z = -0.02F;
        public static final float CENTER_X = 0.07F;
        public static final float CENTER_Y = 0.2F;
        public static final float CENTER_Z = 0.07F;
        public static final float BLADE_Y = 0.94F;
        public static final float BLADE_Z = 0.342F;
        public static final float SECONDS = 3.2F;
        private static final float[][] CLASSIC_KEYS = new float[][]{
            {0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F},
            {0.14F, -0.24F, 0.17F, 0.1F, 60.0F, -10.0F, 50.0F, 0.0F, 0.0F},
            {0.3F, -0.25F, 0.18F, 0.11F, 70.0F, -5.0F, 46.0F, 0.0F, 0.0F},
            {0.4F, -0.24F, 0.21F, 0.11F, 66.0F, -6.0F, 48.0F, 180.0F, 0.0F},
            {0.46F, -0.24F, 0.2F, 0.11F, 64.0F, -7.0F, 49.0F, 184.0F, 0.0F},
            {0.56F, -0.25F, 0.19F, 0.11F, 70.0F, -5.0F, 46.0F, 360.0F, 0.0F},
            {0.62F, -0.25F, 0.18F, 0.11F, 70.0F, -5.0F, 46.0F, 360.0F, 0.0F},
            {0.8F, -0.23F, 0.19F, 0.1F, 56.0F, -10.0F, 52.0F, 366.0F, 0.0F},
            {1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 360.0F, 0.0F}
        };
        private static final float[][] TWIRL_KEYS = new float[][]{
            {0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F},
            {0.12F, -0.2F, 0.15F, 0.08F, 75.0F, -6.0F, 20.0F, 0.0F, -20.0F},
            {0.22F, -0.21F, 0.2F, 0.09F, 78.0F, -6.0F, 22.0F, 0.0F, 0.0F},
            {0.34F, -0.22F, 0.3F, 0.1F, 80.0F, -4.0F, 24.0F, 0.0F, 180.0F},
            {0.46F, -0.21F, 0.2F, 0.09F, 78.0F, -6.0F, 22.0F, 0.0F, 360.0F},
            {0.7F, -0.24F, 0.17F, 0.1F, 68.0F, -8.0F, 42.0F, 0.0F, 360.0F},
            {1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 360.0F}
        };
        private static final InspectAnimation.Clip CLASSIC_CLIP = new InspectAnimation.Clip(CLASSIC_KEYS, 3.2F, 0.3F, 0.62F);
        private static final InspectAnimation.Clip TWIRL_CLIP = new InspectAnimation.Clip(TWIRL_KEYS, 3.2F, 0.22F, 0.46F);

        private InspectAnimation() {
        }

        public static InspectAnimation.Clip clip(String style) {
            return "Twirl".equals(style) ? TWIRL_CLIP : CLASSIC_CLIP;
        }

        public static void place(MatrixStack pose, float[] at, float weight, int side, float centerX, float centerY, float centerZ) {
            float turn = (float) (Math.PI / 180.0) * weight;
            float yaw = MathHelper.wrapDegrees(at[3]) * turn * side;
            float pitch = MathHelper.wrapDegrees(at[4]) * turn;
            float roll = MathHelper.wrapDegrees(at[5]) * turn * side;
            float flip = MathHelper.wrapDegrees(at[6]) * turn * side;
            float spin = MathHelper.wrapDegrees(at[7]) * turn;
            pose.translate(at[0] * weight * side, at[1] * weight, at[2] * weight);
            float gripX = 0.07F * side;
            pose.multiply(new Quaternionf().rotateX(pitch).rotateZ(roll).rotateY(yaw), gripX, -0.05F, -0.02F);
            pose.multiply(new Quaternionf().rotateX(spin), centerX * side, centerY, centerZ);
            pose.multiply(new Quaternionf().rotateAxis(flip, 0.0F, 0.94F, 0.342F), gripX, -0.05F, -0.02F);
        }

        public static float[] sample(float[][] keys, float t, float[] out) {
            t = MathHelper.clamp(t, 0.0F, 1.0F);
            int i = 0;

            while (i < keys.length - 2 && t > keys[i + 1][0]) {
                i++;
            }

            float[] from = keys[i];
            float[] to = keys[i + 1];
            float span = to[0] - from[0];
            float u = span <= 0.0F ? 1.0F : (t - from[0]) / span;

            for (int c = 0; c < 16; c++) {
                out[c] = hermite(value(from, c), value(to, c), slope(keys, i, c) * span, slope(keys, i + 1, c) * span, u);
            }

            return out;
        }

        public static float[] sampleLoop(float[][] keys, float t, float[] out) {
            t -= (float)Math.floor(t);
            int n = keys.length;
            int i = 0;

            while (i < n - 2 && t > keys[i + 1][0]) {
                i++;
            }

            float[] from = keys[i];
            float[] to = keys[i + 1];
            float span = to[0] - from[0];
            float u = span <= 0.0F ? 1.0F : (t - from[0]) / span;

            for (int c = 0; c < 16; c++) {
                out[c] = hermite(value(from, c), value(to, c), loopSlope(keys, i, c) * span, loopSlope(keys, i + 1, c) * span, u);
            }

            return out;
        }

        private static float loopSlope(float[][] keys, int i, int c) {
            int n = keys.length;
            float drift = value(keys[n - 1], c) - value(keys[0], c);
            float prevT;
            float prevV;
            if (i == 0) {
                prevT = keys[n - 2][0] - 1.0F;
                prevV = value(keys[n - 2], c) - drift;
            } else {
                prevT = keys[i - 1][0];
                prevV = value(keys[i - 1], c);
            }

            float nextT;
            float nextV;
            if (i == n - 1) {
                nextT = keys[1][0] + 1.0F;
                nextV = value(keys[1], c) + drift;
            } else {
                nextT = keys[i + 1][0];
                nextV = value(keys[i + 1], c);
            }

            return (nextV - prevV) / (nextT - prevT);
        }

        private static float value(float[] key, int channel) {
            return channel + 1 < key.length ? key[channel + 1] : 0.0F;
        }

        private static float slope(float[][] keys, int i, int c) {
            if (i != 0 && i != keys.length - 1) {
                float[] prev = keys[i - 1];
                float[] next = keys[i + 1];
                return (value(next, c) - value(prev, c)) / (next[0] - prev[0]);
            } else {
                return 0.0F;
            }
        }

        private static float hermite(float p0, float p1, float m0, float m1, float u) {
            float u2 = u * u;
            float u3 = u2 * u;
            return (2.0F * u3 - 3.0F * u2 + 1.0F) * p0 + (u3 - 2.0F * u2 + u) * m0 + (-2.0F * u3 + 3.0F * u2) * p1 + (u3 - u2) * m1;
        }
        public static final class Clip {
            public final float[][] keys;
            public final float seconds;
            public final float loopEnter;
            public final float loopExit;
            private final float[][] loop;

            public Clip(float[][] keys, float seconds) {
                this(keys, seconds, 0.0F, 0.0F);
            }

            public Clip(float[][] keys, float seconds, float loopEnter, float loopExit) {
                this.keys = keys;
                this.seconds = seconds;
                this.loopEnter = loopEnter;
                this.loopExit = loopExit;
                this.loop = loopExit > loopEnter ? cut(keys, loopEnter, loopExit) : null;
            }

            public boolean loops() {
                return this.loop != null;
            }

            public float[] sample(float t, float[] out) {
                return this.loop != null && t > this.loopEnter && t < this.loopExit
                    ? InspectAnimation.sampleLoop(this.loop, (t - this.loopEnter) / (this.loopExit - this.loopEnter), out)
                    : InspectAnimation.sample(this.keys, t, out);
            }

            private static float[][] cut(float[][] keys, float enter, float exit) {
                int from = -1;
                int to = -1;

                for (int i = 0; i < keys.length; i++) {
                    if (Math.abs(keys[i][0] - enter) < 1.0E-4F) {
                        from = i;
                    }

                    if (Math.abs(keys[i][0] - exit) < 1.0E-4F) {
                        to = i;
                    }
                }

                if (from >= 0 && to > from) {
                    float[][] loop = new float[to - from + 1][];

                    for (int i = from; i <= to; i++) {
                        loop[i - from] = (float[])keys[i].clone();
                        loop[i - from][0] = (keys[i][0] - enter) / (exit - enter);
                    }

                    return loop;
                } else {
                    throw new IllegalArgumentException("a loop starts and ends on keys");
                }
            }
        }
    }

    public static final class KnifeMaterial {
        public static final int BLADE = 0;
        public static final int BLADE_DARK = 1;
        public static final int EDGE = 2;
        public static final int HANDLE = 3;
        public static final int HANDLE_DARK = 4;
        public static final int METAL = 5;
        public static final int ACCENT = 6;
        public static final int WRAP = 7;
        public static final int GOLD = 8;
        private static final KnifeMaterial DIAMOND = new KnifeMaterial(7340016, 4187087, 1941139, 13828087, 1780531, 989213, 12109772, 4187087, 1391168, 15253850);
        private static final KnifeMaterial NETHERITE = new KnifeMaterial(
            16742973, 6445663, 3813942, 11773356, 1709592, 920333, 7234665, 13715758, 3806228, 13213770
        );
        private static final KnifeMaterial IRON = new KnifeMaterial(16777215, 14277081, 10197915, 16777215, 4862754, 2825490, 9342606, 13158600, 2829099, 14267466);
        private static final KnifeMaterial GOLDEN = new KnifeMaterial(
            16769126, 16242762, 13015574, 16775096, 5905950, 3674128, 15188812, 16770688, 7216927, 15912795
        );
        private static final KnifeMaterial COPPER = new KnifeMaterial(16755319, 15043163, 11096108, 16763302, 3096378, 1844771, 6274975, 6274975, 2375738, 14263130);
        private static final KnifeMaterial STONE = new KnifeMaterial(14540253, 10263708, 6710886, 13158600, 4862754, 2825490, 8026746, 11053224, 3811868, 12558416);
        private static final KnifeMaterial WOOD = new KnifeMaterial(15782560, 12290902, 8279854, 14529402, 5914146, 3679763, 9071172, 13081442, 4861976, 13213770);
        public final int[] palette;
        public final int glow;

        private KnifeMaterial(int glow, int... palette) {
            this.glow = glow;
            this.palette = new int[palette.length];

            for (int i = 0; i < palette.length; i++) {
                this.palette[i] = 0xFF000000 | palette[i];
            }
        }

        public static KnifeMaterial of(ItemStack stack) {
            return named(Registries.ITEM.getId(stack.getItem()).getPath());
        }

        public static KnifeMaterial named(String path) {
            if (path.startsWith("netherite")) {
                return NETHERITE;
            } else if (path.startsWith("diamond")) {
                return DIAMOND;
            } else if (path.startsWith("golden")) {
                return GOLDEN;
            } else if (path.startsWith("copper")) {
                return COPPER;
            } else if (path.startsWith("stone")) {
                return STONE;
            } else {
                return path.startsWith("wooden") ? WOOD : IRON;
            }
        }

        public static boolean blade(int material) {
            return material == 0 || material == 1 || material == 2;
        }

        public static boolean metallic(int material) {
            return material == 0 || material == 1 || material == 2 || material == 5 || material == 8;
        }
    }

    public static final class KnifeMesh {
        private static final float SHINE_WIDTH = 2.6F;
        private static final float SHINE_BOOST = 1.5F;
        private static final float WIPE_FRONT = 1.5F;
        private static final float GLOW_ALPHA = 0.85F;
        private static final float GLINT_UV = 0.09F;
        private final float[] pos;
        private final float[] normal;
        private final byte[] material;
        private final float[] tone;
        private final int quads;
        private final float shineFrom;
        private final float shineTo;

        private KnifeMesh(float[] pos, float[] normal, byte[] material, float[] tone, int quads, float shineFrom, float shineTo) {
            this.pos = pos;
            this.normal = normal;
            this.material = material;
            this.tone = tone;
            this.quads = quads;
            this.shineFrom = shineFrom;
            this.shineTo = shineTo;
        }

        public void emit(Entry pose, VertexConsumer out, int[] palette, int light, KnifeMesh.Shine shine) {
            boolean shining = shine.gain() > 0.004F;

            for (int q = 0; q < this.quads; q++) {
                int mat = this.material[q];
                int argb = palette[mat];
                boolean lit = shining && (shine.tail() > 0.0F ? KnifeMaterial.blade(mat) : KnifeMaterial.metallic(mat));
                float nx = this.normal[q * 3];
                float ny = this.normal[q * 3 + 1];
                float nz = this.normal[q * 3 + 2];

                for (int v = 0; v < 4; v++) {
                    int p = q * 12 + v * 3;
                    float x = this.pos[p];
                    float y = this.pos[p + 1];
                    float z = this.pos[p + 2];
                    float bright = this.tone[q];
                    if (lit) {
                        bright += shine.gain() * 1.5F * this.profile(x, shine);
                    }

                    out.vertex(pose, x, y, z)
                        .color(tint(argb, bright))
                        .texture((x + z) * 0.09F, y * 0.09F)
                        .overlay(OverlayTexture.DEFAULT_UV)
                        .light(light)
                        .normal(pose, nx, ny, nz);
                }
            }
        }

        public void emitGlow(Entry pose, VertexConsumer out, int rgb, KnifeMesh.Shine shine) {
            int r = rgb >> 16 & 0xFF;
            int g = rgb >> 8 & 0xFF;
            int b = rgb & 0xFF;
            float[] alpha = new float[4];

            for (int q = 0; q < this.quads; q++) {
                if (KnifeMaterial.blade(this.material[q])) {
                    float most = 0.0F;

                    for (int v = 0; v < 4; v++) {
                        alpha[v] = Math.min(1.0F, shine.gain() * 0.85F * this.profile(this.pos[q * 12 + v * 3], shine));
                        most = Math.max(most, alpha[v]);
                    }

                    if (!(most < 0.01F)) {
                        float nx = this.normal[q * 3];
                        float ny = this.normal[q * 3 + 1];
                        float nz = this.normal[q * 3 + 2];

                        for (int v = 0; v < 4; v++) {
                            int p = q * 12 + v * 3;
                            out.vertex(pose, this.pos[p], this.pos[p + 1], this.pos[p + 2])
                                .color(r, g, b, Math.round(alpha[v] * 255.0F))
                                .texture(0.5F, 0.5F)
                                .overlay(OverlayTexture.DEFAULT_UV)
                                .light(15728880)
                                .normal(pose, nx, ny, nz);
                        }
                    }
                }
            }
        }

        private float profile(float x, KnifeMesh.Shine shine) {
            float d = x - (this.shineFrom + (this.shineTo - this.shineFrom) * shine.at());
            if (shine.tail() <= 0.0F) {
                float k = d / 2.6F;
                return (float)Math.exp(-k * k);
            } else if (d > 0.0F) {
                float k = d / 1.5F;
                return (float)Math.exp(-k * k);
            } else {
                return (float)Math.exp(d / shine.tail());
            }
        }

        private static int tint(int argb, float k) {
            int r = argb >> 16 & 0xFF;
            int g = argb >> 8 & 0xFF;
            int b = argb & 0xFF;
            if (k <= 1.0F) {
                r = (int)(r * k);
                g = (int)(g * k);
                b = (int)(b * k);
            } else {
                float w = Math.min(1.0F, k - 1.0F);
                r += (int)((255 - r) * w);
                g += (int)((255 - g) * w);
                b += (int)((255 - b) * w);
            }

            return 0xFF000000 | r << 16 | g << 8 | b;
        }
        public record Shine(float at, float gain, float tail) {
            public static final KnifeMesh.Shine NONE = new KnifeMesh.Shine(0.0F, 0.0F, 0.0F);
        }
        public static final class Voxels {
            private static final int SX = 128;
            private static final int SY = 64;
            private static final int SZ = 16;
            private static final int OX = 64;
            private static final int OY = 32;
            private static final int OZ = 8;
            private static final int[][] FACES = new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
            private final byte[] cells = new byte[131072];
            private final float[] shade = new float[131072];

            public void set(int x, int y, int z, int material) {
                this.set(x, y, z, material, 1.0F);
            }

            public void set(int x, int y, int z, int material, float tone) {
                int i = index(x, y, z);
                this.cells[i] = (byte)(material + 1);
                this.shade[i] = tone;
            }

            public void clear(int x, int y, int z) {
                this.cells[index(x, y, z)] = 0;
            }

            public boolean filled(int x, int y, int z) {
                int ix = x + 64;
                int iy = y + 32;
                int iz = z + 8;
                return ix >= 0 && iy >= 0 && iz >= 0 && ix < 128 && iy < 64 && iz < 16 ? this.cells[(ix * 64 + iy) * 16 + iz] != 0 : false;
            }

            public KnifeMesh mesh(float shineFrom, float shineTo) {
                int capacity = 256;
                float[] pos = new float[capacity * 12];
                float[] normal = new float[capacity * 3];
                byte[] material = new byte[capacity];
                float[] tone = new float[capacity];
                int quads = 0;

                for (int ix = 0; ix < 128; ix++) {
                    for (int iy = 0; iy < 64; iy++) {
                        for (int iz = 0; iz < 16; iz++) {
                            int cell = (ix * 64 + iy) * 16 + iz;
                            if (this.cells[cell] != 0) {
                                int x = ix - 64;
                                int y = iy - 32;
                                int z = iz - 8;

                                for (int[] f : FACES) {
                                    if (!this.filled(x + f[0], y + f[1], z + f[2])) {
                                        if (quads == capacity) {
                                            capacity *= 2;
                                            pos = Arrays.copyOf(pos, capacity * 12);
                                            normal = Arrays.copyOf(normal, capacity * 3);
                                            material = Arrays.copyOf(material, capacity);
                                            tone = Arrays.copyOf(tone, capacity);
                                        }

                                        face(pos, quads * 12, x, y, z, f);
                                        normal[quads * 3] = f[0];
                                        normal[quads * 3 + 1] = f[1];
                                        normal[quads * 3 + 2] = f[2];
                                        material[quads] = (byte)(this.cells[cell] - 1);
                                        tone[quads] = this.shade[cell];
                                        quads++;
                                    }
                                }
                            }
                        }
                    }
                }

                return new KnifeMesh(
                    Arrays.copyOf(pos, quads * 12),
                    Arrays.copyOf(normal, quads * 3),
                    Arrays.copyOf(material, quads),
                    Arrays.copyOf(tone, quads),
                    quads,
                    shineFrom,
                    shineTo
                );
            }

            private static void face(float[] out, int at, int x, int y, int z, int[] f) {
                float x0 = x;
                float x1 = x + 1;
                float y0 = y;
                float y1 = y + 1;
                float z0 = z;
                float z1 = z + 1;
                float[] c;
                if (f[0] == 1) {
                    c = new float[]{x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1};
                } else if (f[0] == -1) {
                    c = new float[]{x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0};
                } else if (f[1] == 1) {
                    c = new float[]{x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0};
                } else if (f[1] == -1) {
                    c = new float[]{x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1};
                } else if (f[2] == 1) {
                    c = new float[]{x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1};
                } else {
                    c = new float[]{x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0};
                }

                System.arraycopy(c, 0, out, at, 12);
            }

            private static int index(int x, int y, int z) {
                return ((x + 64) * 64 + y + 32) * 16 + z + 8;
            }
        }
    }

    public static final class KnifeModels {
        public static final int KARAMBIT_DETAIL = 2;
        public static final float KARAMBIT_RING_X = -16.0F;
        public static final float KARAMBIT_RING_Y = -1.0F;
        public static final float KARAMBIT_BLADE_LENGTH = 21.0F;
        public static final float[] KARAMBIT_TIP = karambitTip();
        private static final float KATANA_BOW = 0.0016F;
        public static final float KATANA_BOW_FROM = 3.0F;
        public static final float KATANA_BOW_RADIUS = 312.5F;

        private KnifeModels() {
        }

        private static float grain(int x, int y, int z) {
            int h = x * 73856093 ^ y * 19349663 ^ z * 83492791;
            h ^= h >>> 13;
            h *= 1540483477;
            h ^= h >>> 15;
            return 0.92F + 0.08F * ((h & 1023) / 1023.0F);
        }

        public static KnifeMesh butterflyBlade() {
            KnifeMesh.Voxels v = new KnifeMesh.Voxels();

            for (int x = -3; x <= 21; x++) {
                int top = x <= 12 ? 2 : Math.round(2.0F - (x - 12) * 3.0F / 9.0F);
                int bottom = x <= 14 ? -2 : Math.round(-2.0F + (float)Math.pow((x - 14) / 7.0F, 2.0) * 1.0F);

                for (int y = bottom; y <= top; y++) {
                    int ink;
                    if (x < 0) {
                        ink = 5;
                    } else if (x <= 1) {
                        ink = 1;
                    } else if (y == bottom) {
                        ink = 2;
                    } else if (y == top) {
                        ink = x >= 13 ? 2 : 1;
                    } else {
                        ink = 0;
                    }

                    v.set(x, y, 0, ink, grain(x, y, 0));
                }
            }

            return v.mesh(0.0F, 22.0F);
        }

        public static KnifeMesh butterflyHandle(int side) {
            KnifeMesh.Voxels v = new KnifeMesh.Voxels();
            int inner = side > 0 ? 1 : -1;
            int outer = side > 0 ? 2 : -2;
            int cap = side > 0 ? 3 : -3;

            for (int x = -27; x <= 0; x++) {
                for (int y = -2; y <= 2; y++) {
                    boolean corner = (x == 0 || x == -27) && Math.abs(y) == 2;
                    boolean hole = Math.abs(y) <= 1 && (x <= -6 && x >= -8 || x <= -12 && x >= -14 || x <= -18 && x >= -20);
                    if (!corner && !hole) {
                        v.set(x, y, inner, 4, grain(x, y, inner));
                        int ink = 3;
                        if ((x == -10 || x == -16) && Math.abs(y) <= 1) {
                            ink = 6;
                        }

                        if (y == 0 && (x == -2 || x == -25)) {
                            ink = 5;
                        }

                        v.set(x, y, outer, ink, grain(x, y, outer));
                    }
                }
            }

            v.set(-2, 0, cap, 5, 1.0F);
            v.set(-25, 0, cap, 5, 1.0F);
            if (side < 0) {
                v.set(-28, 1, inner, 5, 1.0F);
                v.set(-28, 2, inner, 5, 1.0F);
                v.set(-29, 2, inner, 5, 1.0F);
            }

            return v.mesh(-29.0F, 0.0F);
        }

        private static float[] karambitCurve(float s) {
            float x = 5.5F;
            float y = 0.5F;
            float step = 0.05F;

            for (float t = 0.0F; t < s; t += step) {
                float heading = -(0.04F * t + 0.0026F * t * t);
                x += (float)Math.cos(heading) * step;
                y += (float)Math.sin(heading) * step;
            }

            float heading = -(0.04F * s + 0.0026F * s * s);
            return new float[]{x, y, (float)Math.cos(heading), (float)Math.sin(heading)};
        }

        private static float[] karambitTip() {
            float[] c = karambitCurve(21.0F);
            return new float[]{c[0] * 2.0F, c[1] * 2.0F};
        }

        public static KnifeMesh karambit() {
            KnifeMesh.Voxels v = new KnifeMesh.Voxels();
            int k = 2;
            float ringX = -16.0F / k;
            float ringY = -1.0F / k;

            for (int x = Math.round((ringX + 2.4F) * k); x < 6 * k; x++) {
                float px = (x + 0.5F) / k;
                float middle = 0.5F - (float)Math.pow((5.0F - px) / 11.0F, 2.0);

                for (int y = -6 * k; y <= 4 * k; y++) {
                    float across = (y + 0.5F) / k - middle;
                    if (!(Math.abs(across) > 2.45F)) {
                        v.set(x, y, 0, 5, grain(x, y, 0));
                        boolean rivet = Math.hypot(px + 3.0F, across) < 0.7F || Math.hypot(px - 2.5F, across) < 0.7F;
                        boolean inlay = Math.abs(across) < 0.5F && px > -1.5F && px < 1.5F;
                        boolean rim = Math.abs(across) > 1.95F;

                        for (int z : new int[]{-1, 1}) {
                            int ink = rivet ? 5 : (inlay ? 6 : (rim ? 4 : 3));
                            v.set(x, y, z, ink, grain(x, y, z));
                        }

                        if (rivet) {
                            v.set(x, y, -2, 5, 1.0F);
                            v.set(x, y, 2, 5, 1.0F);
                        }
                    }
                }
            }

            for (int x = Math.round((ringX - 3.4F) * k); x <= Math.round((ringX + 3.4F) * k); x++) {
                for (int yx = Math.round((ringY - 3.4F) * k); yx <= Math.round((ringY + 3.4F) * k); yx++) {
                    float dx = (x + 0.5F) / k - ringX;
                    float dy = (yx + 0.5F) / k - ringY;
                    float d = (float)Math.sqrt(dx * dx + dy * dy);
                    if (!(d < 2.0F) && !(d > 3.0F) && !v.filled(x, yx, 0)) {
                        float shade = !(d > 2.75F) && !(d < 2.25F) ? 1.0F : 0.86F;

                        for (int z = -1; z <= 1; z++) {
                            v.set(x, yx, z, 5, shade * grain(x, yx, z));
                        }
                    }
                }
            }

            int samples = 420;
            float[][] curve = new float[samples + 1][];

            for (int i = 0; i <= samples; i++) {
                curve[i] = karambitCurve(21.0F * i / samples);
            }

            for (int x = 5 * k; x <= 31 * k; x++) {
                for (int yxx = -24 * k; yxx <= 6 * k; yxx++) {
                    float px = (x + 0.5F) / k;
                    float py = (yxx + 0.5F) / k;
                    int best = 0;
                    float bestDistance = Float.MAX_VALUE;

                    for (int i = 0; i <= samples; i++) {
                        float dx = px - curve[i][0];
                        float dy = py - curve[i][1];
                        float d = dx * dx + dy * dy;
                        if (d < bestDistance) {
                            bestDistance = d;
                            best = i;
                        }
                    }

                    float[] c = curve[best];
                    float dx = px - c[0];
                    float dy = py - c[1];
                    float along = dx * c[2] + dy * c[3];
                    float across = -dx * c[3] + dy * c[2];
                    if ((best != 0 || !(along < -0.5F)) && (best != samples || !(along > 0.3F))) {
                        float left = 1.0F - (float)best / samples;
                        float spine = 2.9F * (float)Math.pow(left, 0.6) + 0.15F;
                        float edge = 2.9F * (float)Math.pow(left, 1.1) + 0.1F;
                        if (!(across > spine) && !(across < -edge) && !v.filled(x, yxx, 0)) {
                            int ink = across < -edge + 0.55F ? 2 : (across > spine - 0.55F ? 1 : 0);
                            v.set(x, yxx, 0, ink, grain(x, yxx, 0));
                        }
                    }
                }
            }

            return v.mesh(5.0F * k, 27.0F * k);
        }

        public static KnifeMesh katanaScabbard() {
            KnifeMesh.Voxels v = new KnifeMesh.Voxels();

            for (int x = 1; x <= 51; x++) {
                int bow = katanaBow(Math.min(x, 48));
                boolean mouth = x <= 2;
                int low = mouth ? bow - 4 : bow - 3;
                int high = mouth ? bow + 3 : bow + 2;
                int thick = mouth ? 2 : 1;

                for (int y = low; y <= high; y++) {
                    for (int z = -thick; z <= thick; z++) {
                        boolean outside = y == low || y == high || Math.abs(z) == thick;
                        int ink;
                        if (mouth || x >= 50) {
                            ink = 8;
                        } else if (x >= 12 && x <= 14 && outside) {
                            ink = (x + y + z) % 2 == 0 ? 7 : 6;
                        } else {
                            ink = 4;
                        }

                        v.set(x, y, z, ink, ink == 4 ? 0.9F + 0.1F * grain(x, y, z) : grain(x, y, z));
                    }
                }
            }

            int knob = katanaBow(16);
            v.set(16, knob + 3, 0, 8, 1.0F);
            v.set(17, knob + 3, 0, 8, 1.0F);
            return v.mesh(1.0F, 51.0F);
        }

        public static float katanaCentre(float x) {
            return 0.0016F * (x - 3.0F) * (x - 3.0F);
        }

        public static int katanaBow(int x) {
            return Math.round(0.0016F * (x - 3.0F) * (x - 3.0F));
        }

        public static KnifeMesh katana() {
            KnifeMesh.Voxels v = new KnifeMesh.Voxels();

            for (int x = -17; x <= -1; x++) {
                for (int y = -1; y <= 1; y++) {
                    for (int z = -1; z <= 1; z++) {
                        int ink;
                        if (x == -1) {
                            ink = 8;
                        } else if (x == -17) {
                            ink = y == 0 && z == 0 ? 8 : 5;
                        } else {
                            boolean face = Math.abs(y) == 1 ^ Math.abs(z) == 1;
                            boolean window = face && ((x + 20) % 4 == 1 || (x + 20) % 4 == 2);
                            ink = window ? 2 : 7;
                        }

                        v.set(x, y, z, ink, ink == 2 ? 0.82F : grain(x, y, z));
                    }
                }
            }

            for (int y = -4; y <= 4; y++) {
                for (int z = -4; z <= 4; z++) {
                    float d = (float)Math.sqrt(y * y + z * z);
                    if (!(d > 3.9F)) {
                        v.set(0, y, z, d >= 3.0F ? 8 : 5, grain(0, y, z));
                    }
                }
            }

            for (int y = -1; y <= 1; y++) {
                for (int zx = -1; zx <= 1; zx++) {
                    v.set(1, y, zx, 8, grain(1, y, zx));
                }

                v.set(2, y, 0, 8, grain(2, y, 0));
            }

            for (int x = 3; x <= 48; x++) {
                int bow = katanaBow(x);
                int lowest = x >= 48 ? bow + 1 : (x >= 46 ? bow : (x >= 44 ? bow - 1 : bow - 2));
                int highest = x >= 48 ? bow + 1 : bow + 1;

                for (int y = lowest; y <= highest; y++) {
                    int ink;
                    if (y == lowest) {
                        ink = 2;
                    } else if (y == highest) {
                        ink = 1;
                    } else if (y == lowest + 1) {
                        ink = x > 5 && Math.sin(x * 0.85) + Math.sin(x * 0.37) * 0.6 > 0.35 ? 2 : 0;
                    } else {
                        ink = 0;
                    }

                    v.set(x, y, 0, ink, grain(x, y, 0));
                }
            }

            return v.mesh(3.0F, 49.0F);
        }
    }

    public static final class KnifeSkin {
        public static final String NONE = "None";
        public static final String BUTTERFLY = "Butterfly";
        public static final String KARAMBIT = "Karambit";
        public static final String KATANA = "Katana";
        public static final int MAX_STREAKS = 2;
        private static final Vector3f OFF_FOREARM = new Vector3f(0.4F, -0.85F, 0.35F).normalize();
        private static final Vector3f OFF_AWAY = new Vector3f(-0.3F, -0.75F, 0.1F);
        private static final float WIPE_LIFT = 3.0F;
        private static final float WIPE_TAIL = 16.0F;
        private static final Vector3f SCABBARD_FALL = new Vector3f(-0.3F, -0.9F, 0.25F);
        private static final float SCABBARD_TURN = (float) (Math.PI * 2.0 / 9.0);
        private static final float[][] BUTTERFLY_INSPECT = new float[][]{
            {0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F},
            {0.08F, -0.07F, 0.09F, 0.05F, -8.0F, 8.0F, 10.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 8.0F},
            {0.14F, -0.09F, 0.12F, 0.06F, -12.0F, 8.0F, 14.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 12.0F},
            {0.19F, -0.09F, 0.12F, 0.06F, -10.0F, 10.0F, 2.0F, -18.0F, 0.0F, 90.0F, 180.0F, 0.0F, 12.0F},
            {0.24F, -0.09F, 0.13F, 0.06F, -12.0F, 8.0F, 10.0F, 0.0F, 0.0F, 180.0F, 360.0F, 0.0F, 12.0F},
            {0.29F, -0.09F, 0.12F, 0.06F, -10.0F, 10.0F, 2.0F, 18.0F, 0.0F, 270.0F, 540.0F, 0.0F, 12.0F},
            {0.34F, -0.09F, 0.12F, 0.06F, -12.0F, 8.0F, 14.0F, 0.0F, 0.0F, 360.0F, 720.0F, 0.0F, 12.0F},
            {0.39F, -0.09F, 0.12F, 0.06F, -10.0F, 10.0F, 2.0F, -18.0F, 0.0F, 450.0F, 900.0F, 0.0F, 12.0F},
            {0.44F, -0.09F, 0.13F, 0.06F, -12.0F, 8.0F, 10.0F, 0.0F, 0.0F, 540.0F, 1080.0F, 0.0F, 12.0F},
            {0.49F, -0.09F, 0.12F, 0.06F, -10.0F, 10.0F, 2.0F, 18.0F, 0.0F, 630.0F, 1260.0F, 0.0F, 12.0F},
            {0.54F, -0.09F, 0.12F, 0.06F, -12.0F, 8.0F, 14.0F, 0.0F, 0.0F, 720.0F, 1440.0F, 0.0F, 12.0F},
            {0.62F, -0.1F, 0.12F, 0.07F, -35.0F, 6.0F, 20.0F, 0.0F, 0.0F, 720.0F, 1440.0F, 0.0F, 0.0F},
            {0.76F, -0.1F, 0.13F, 0.07F, 25.0F, 6.0F, 16.0F, 0.0F, 0.0F, 720.0F, 1440.0F, 1.0F, 0.0F},
            {0.88F, -0.05F, 0.06F, 0.03F, 8.0F, 3.0F, 6.0F, 0.0F, 0.0F, 720.0F, 1440.0F, 1.0F, 0.0F},
            {1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 720.0F, 1440.0F, 1.0F, 0.0F}
        };
        private static final float[][] BUTTERFLY_DEPLOY = new float[][]{
            {0.0F, 0.02F, -0.14F, 0.02F, 0.0F, -30.0F, -20.0F, 0.0F, 0.0F, 180.0F, 0.0F, 0.0F, 10.0F},
            {0.3F, 0.01F, -0.04F, 0.01F, 0.0F, -10.0F, -10.0F, 0.0F, 0.0F, 220.0F, 100.0F, 0.0F, 10.0F},
            {0.62F, 0.0F, 0.01F, 0.0F, 0.0F, 4.0F, 6.0F, 0.0F, 0.0F, 350.0F, 340.0F, 0.0F, 3.0F},
            {0.8F, 0.0F, 0.0F, 0.0F, 0.0F, -2.0F, -2.0F, 0.0F, 0.0F, 365.0F, 368.0F, 0.0F, 0.0F},
            {1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 360.0F, 360.0F, 0.0F, 0.0F}
        };
        private static final float[][] KARAMBIT_INSPECT = new float[][]{
            {0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F},
            {0.1F, -0.12F, 0.14F, 0.06F, -10.0F, 14.0F, 10.0F, 0.0F, 0.0F, -25.0F, 0.0F, 0.0F},
            {0.14F, -0.14F, 0.16F, 0.06F, -10.0F, 14.0F, 10.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F},
            {0.205F, -0.14F, 0.17F, 0.06F, -10.0F, 14.0F, 10.0F, 0.0F, 0.0F, 180.0F, 0.0F, 0.0F},
            {0.27F, -0.14F, 0.16F, 0.06F, -10.0F, 14.0F, 10.0F, 0.0F, 0.0F, 360.0F, 0.0F, 0.0F},
            {0.335F, -0.14F, 0.17F, 0.06F, -10.0F, 14.0F, 10.0F, 0.0F, 0.0F, 540.0F, 0.0F, 0.0F},
            {0.4F, -0.14F, 0.16F, 0.06F, -10.0F, 14.0F, 10.0F, 0.0F, 0.0F, 720.0F, 0.0F, 0.0F},
            {0.48F, -0.13F, 0.16F, 0.06F, -10.0F, 12.0F, 10.0F, 0.0F, 0.0F, 750.0F, 0.0F, 0.0F},
            {0.56F, -0.1F, 0.12F, 0.06F, 20.0F, 10.0F, -70.0F, 0.0F, 0.0F, 720.0F, 0.0F, 0.0F},
            {0.72F, -0.1F, 0.13F, 0.06F, -10.0F, 10.0F, -60.0F, 0.0F, 0.0F, 720.0F, 0.0F, 1.0F},
            {0.86F, -0.06F, 0.08F, 0.05F, -6.0F, 4.0F, 8.0F, 0.0F, 0.0F, 360.0F, 0.0F, 1.0F},
            {1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 360.0F, 0.0F, 1.0F}
        };
        private static final float[][] KARAMBIT_DEPLOY = new float[][]{
            {0.0F, 0.02F, -0.14F, 0.02F, 0.0F, -30.0F, -20.0F, 0.0F, 0.0F, -540.0F, 0.0F, 0.0F},
            {0.55F, 0.0F, 0.0F, 0.0F, 0.0F, 4.0F, 4.0F, 0.0F, 0.0F, -60.0F, 0.0F, 0.0F},
            {0.78F, 0.0F, 0.0F, 0.0F, 0.0F, -2.0F, -2.0F, 0.0F, 0.0F, 12.0F, 0.0F, 0.0F},
            {1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F}
        };
        private static final float[][] KATANA_INSPECT = new float[][]{
            {0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 4.0F},
            {0.1F, -0.06F, 0.12F, 0.06F, 0.0F, 0.0F, 60.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.6F, 4.0F},
            {0.15F, -0.07F, 0.14F, 0.08F, -2.0F, 0.0F, 60.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F, 4.0F},
            {0.2F, -0.07F, 0.14F, 0.08F, -2.0F, 0.0F, 60.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F, 12.0F},
            {0.36F, -0.07F, 0.14F, 0.08F, 0.0F, 0.0F, 58.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F, 44.0F},
            {0.4F, -0.07F, 0.14F, 0.08F, 0.0F, 0.0F, 58.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F, 53.0F},
            {0.44F, -0.06F, 0.13F, 0.06F, 2.0F, 1.0F, 54.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.6F, 58.0F},
            {0.48F, -0.05F, 0.11F, 0.03F, 4.0F, 2.0F, 42.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 62.0F},
            {0.52F, -0.04F, 0.1F, 0.02F, 0.0F, 4.0F, 20.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 62.0F},
            {0.6F, -0.04F, 0.12F, 0.02F, 0.0F, 4.0F, -160.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 62.0F},
            {0.68F, -0.04F, 0.1F, 0.02F, 0.0F, 4.0F, -340.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 62.0F},
            {0.78F, 0.04F, -0.03F, 0.0F, 0.0F, -6.0F, -400.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 62.0F},
            {0.88F, 0.0F, 0.02F, 0.0F, 0.0F, 2.0F, -365.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 62.0F},
            {1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, -360.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 62.0F}
        };
        private static final float[][] KATANA_DEPLOY = new float[][]{
            {0.0F, 0.06F, 0.0F, 0.02F, -10.0F, 0.0F, 45.0F, 180.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F, 0.0F},
            {0.05F, 0.05F, 0.01F, 0.01F, -12.0F, 0.0F, 47.0F, 180.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 2.0F, 1.0F, 0.0F},
            {0.18F, 0.15F, 0.0F, 0.05F, -10.0F, 0.0F, 45.0F, 180.0F, 0.0F, 0.0F, 0.0F, 0.3F, 0.0F, 16.0F, 1.0F, 0.0F},
            {0.3F, 0.3F, -0.02F, 0.1F, -8.0F, 0.0F, 43.0F, 180.0F, 0.0F, 0.0F, 0.0F, 0.9F, 0.0F, 50.0F, 1.0F, 0.0F},
            {0.33F, 0.3F, 0.0F, 0.1F, -4.0F, 4.0F, 36.0F, 180.0F, 0.0F, 0.0F, 0.0F, 1.0F, 0.0F, 52.0F, 1.0F, 0.0F},
            {0.41F, 0.08F, 0.12F, 0.04F, 0.0F, 10.0F, -40.0F, 180.0F, 0.0F, 0.0F, 0.0F, 1.0F, 0.0F, 52.0F, 0.25F, 0.0F},
            {0.47F, -0.02F, 0.1F, 0.02F, 5.0F, 8.0F, -100.0F, 180.0F, 0.0F, 0.0F, 0.0F, 1.0F, 0.0F, 52.0F, 0.0F, 0.0F},
            {0.62F, -0.02F, 0.08F, 0.02F, 0.0F, 6.0F, -460.0F, 180.0F, 0.0F, 0.0F, 0.0F, 1.0F, 0.0F, 52.0F, 0.0F, 0.0F},
            {0.71F, 0.04F, -0.04F, 0.0F, 0.0F, -6.0F, -520.0F, 180.0F, 0.0F, 0.0F, 0.0F, 1.0F, 0.0F, 52.0F, 0.0F, 0.0F},
            {0.82F, 0.0F, 0.02F, 0.0F, 0.0F, 2.0F, -370.0F, 300.0F, 0.0F, 0.0F, 0.0F, 2.0F, 0.0F, 52.0F, 0.0F, 0.0F},
            {1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, -360.0F, 360.0F, 0.0F, 0.0F, 0.0F, 3.0F, 0.0F, 52.0F, 0.0F, 0.0F}
        };
        private static KnifeSkin butterfly;
        private static KnifeSkin karambit;
        private static KnifeSkin katana;
        public final String name;
        public final InspectAnimation.Clip inspect;
        public final InspectAnimation.Clip deploy;
        private final KnifeSkin.Part[] parts;
        private final KnifeSkin.Streak[] streaks;
        private final float voxel;
        private final float gripX;
        private final float gripY;
        private final Vector3f fist;
        private final Vector3f elbow = new Vector3f();
        private final Quaternionf rest;
        private KnifeMesh scabbard;
        private float saddleX;
        private float saddleY;
        private float[] letGo;
        private KnifeSkin.Centre centre;
        private float bladeFrom;
        private float bladeTo;

        private KnifeSkin(
            String name,
            KnifeSkin.Part[] parts,
            KnifeSkin.Streak[] streaks,
            float voxel,
            float gripX,
            float gripY,
            Vector3f fist,
            Vector3f blade,
            Vector3f spine,
            InspectAnimation.Clip inspect,
            InspectAnimation.Clip deploy
        ) {
            this.name = name;
            this.parts = parts;
            this.streaks = streaks;
            this.voxel = voxel;
            this.gripX = gripX;
            this.gripY = gripY;
            this.fist = fist;
            this.inspect = inspect;
            this.deploy = deploy;
            Vector3f x = new Vector3f(blade).normalize();
            Vector3f y = new Vector3f(spine).fma(-spine.dot(x), x).normalize();
            this.rest = new Quaternionf().setFromNormalized(new Matrix3f(x, y, new Vector3f(x).cross(y)));
            fist.fma(0.6F, FirstPersonArm.FOREARM, this.elbow);
        }

        public static KnifeSkin of(String name) {
            return switch (name) {
                case "Butterfly" -> butterfly != null ? butterfly : (butterfly = butterfly());
                case "Karambit" -> karambit != null ? karambit : (karambit = karambit());
                case "Katana" -> katana != null ? katana : (katana = katana());
                default -> null;
            };
        }

        private static KnifeSkin butterfly() {
            float pivotX = -1.5F;
            float pivotY = 0.5F;
            KnifeSkin.Part[] parts = new KnifeSkin.Part[]{
                new KnifeSkin.Part(KnifeModels.butterflyHandle(1), -1, pivotX, pivotY),
                new KnifeSkin.Part(KnifeModels.butterflyBlade(), 8, pivotX, pivotY),
                new KnifeSkin.Part(KnifeModels.butterflyHandle(-1), 9, pivotX, pivotY)
            };
            KnifeSkin.Streak[] streaks = new KnifeSkin.Streak[]{
                new KnifeSkin.Streak(1, 2.5F, 0.5F, 21.5F, -0.5F, 1.0F), new KnifeSkin.Streak(2, -4.0F, 0.5F, -27.5F, 0.5F, 0.8F)
            };
            return new KnifeSkin(
                "Butterfly",
                parts,
                streaks,
                0.021F,
                -10.0F,
                0.5F,
                new Vector3f(-0.06F, 0.06F, 0.02F),
                new Vector3f(-0.15F, 1.0F, -0.1F),
                new Vector3f(1.0F, 0.15F, 0.3F),
                new InspectAnimation.Clip(BUTTERFLY_INSPECT, 3.8F, 0.14F, 0.54F),
                new InspectAnimation.Clip(BUTTERFLY_DEPLOY, 0.9F)
            );
        }

        private static KnifeSkin karambit() {
            float ringX = -16.0F;
            float ringY = -1.0F;
            KnifeSkin.Part[] parts = new KnifeSkin.Part[]{new KnifeSkin.Part(KnifeModels.karambit(), 8, ringX, ringY)};
            float[] tip = KnifeModels.KARAMBIT_TIP;
            int k = 2;
            KnifeSkin.Streak[] streaks = new KnifeSkin.Streak[]{new KnifeSkin.Streak(0, 6.0F * k, 0.5F * k, tip[0], tip[1], 1.0F)};
            return new KnifeSkin(
                "Karambit",
                parts,
                streaks,
                0.022F / k,
                ringX + 2.0F,
                ringY,
                new Vector3f(-0.06F, 0.1F, 0.02F),
                new Vector3f(-0.5F, -0.8F, -0.3F),
                new Vector3f(0.8F, -0.5F, 0.35F),
                new InspectAnimation.Clip(KARAMBIT_INSPECT, 3.2F, 0.14F, 0.4F),
                new InspectAnimation.Clip(KARAMBIT_DEPLOY, 0.8F)
            );
        }

        private static KnifeSkin katana() {
            KnifeSkin.Part[] parts = new KnifeSkin.Part[]{new KnifeSkin.Part(KnifeModels.katana(), -1, 0.0F, 0.0F)};
            KnifeSkin.Streak[] streaks = new KnifeSkin.Streak[]{
                new KnifeSkin.Streak(0, 6.0F, KnifeModels.katanaBow(6) + 0.5F, 48.5F, KnifeModels.katanaBow(48) + 1.5F, 1.0F)
            };
            KnifeSkin skin = new KnifeSkin(
                "Katana",
                parts,
                streaks,
                0.028F,
                -5.0F,
                0.5F,
                new Vector3f(-0.06F, 0.02F, 0.02F),
                new Vector3f(-0.6F, 0.8F, -0.2F),
                new Vector3f(0.6F, 0.45F, 0.1F),
                new InspectAnimation.Clip(KATANA_INSPECT, 4.4F, 0.52F, 0.68F),
                new InspectAnimation.Clip(KATANA_DEPLOY, 2.0F)
            );
            skin.scabbard = KnifeModels.katanaScabbard();
            skin.saddleX = 20.0F;
            skin.saddleY = 0.0F;
            skin.centre = x -> x < 3.0F ? 0.5F : KnifeModels.katanaCentre(x);
            skin.bladeFrom = 3.0F;
            skin.bladeTo = 49.0F;
            skin.letGo = skin.findLetGo();
            return skin;
        }

        private float[] findLetGo() {
            float[] at = new float[16];
            float[] held = new float[16];

            for (int i = 0; i <= 2000; i++) {
                this.deploy.sample(i / 2000.0F, at);
                if (at[13] < 1.0F) {
                    break;
                }

                System.arraycopy(at, 0, held, 0, 16);
            }

            return held;
        }

        public int streakCount() {
            return this.streaks.length;
        }

        public float streakStrength(int streak) {
            return this.streaks[streak].strength;
        }

        public void draw(MatrixStack pose, float[] at, float weight, boolean slim, float size, KnifeSkin.Sink sink, float[] trail) {
            Matrix4f knife = this.knifeMatrix(at, weight, size, new Matrix4f());
            Vector3f hand = new Vector3f(this.fist).add(at[0] * weight, at[1] * weight, at[2] * weight);
            FirstPersonArm.place(pose, hand, this.elbow, slim, posed -> sink.arm(posed, false));
            Matrix4f sheath = this.scabbard != null && weight >= 0.999F && at[13] > 0.01F ? this.scabbardMatrix(at, size) : null;
            Vector3f other = null;
            if (sheath != null) {
                other = sheath.transformPosition(this.saddleX, this.saddleY, 0.5F, new Vector3f());
            } else if (this.centre != null && at[14] * weight > 0.01F) {
                float t = MathHelper.clamp(at[14] * weight, 0.0F, 1.0F);
                float x = at[15];
                float y = this.centre.y(x) + (x >= this.bladeFrom ? 3.0F : 0.0F);
                other = knife.transformPosition(x, y, 0.5F, new Vector3f()).fma(1.0F - t * t * (3.0F - 2.0F * t), OFF_AWAY);
            }

            if (other != null) {
                pose.push();
                pose.scale(-1.0F, 1.0F, 1.0F);
                Vector3f mirrored = new Vector3f(-other.x, other.y, other.z);
                FirstPersonArm.place(pose, mirrored, new Vector3f(mirrored).fma(0.6F, OFF_FOREARM), slim, posed -> sink.arm(posed, true));
                pose.pop();
            }

            KnifeMesh.Shine wipe = this.wipe(at, weight);
            KnifeMesh.Shine shine = wipe;
            if (wipe == null) {
                float sweep = shinePosition(at[10]);
                shine = new KnifeMesh.Shine(sweep, sweep > 0.0F ? MathHelper.sin((float) Math.PI * sweep) * weight : 0.0F, 0.0F);
            }

            pose.push();
            pose.multiplyPositionMatrix(knife);

            for (int i = 0; i < this.parts.length; i++) {
                KnifeSkin.Part part = this.parts[i];
                pose.push();
                if (part.channel >= 0) {
                    float angle = MathHelper.wrapDegrees(at[part.channel]) * weight;
                    if (angle != 0.0F) {
                        pose.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(angle), part.pivotX, part.pivotY, 0.5F);
                    }
                }

                sink.part(pose, part.mesh, shine);
                if (wipe != null) {
                    sink.glow(pose, part.mesh, wipe);
                }

                if (trail != null) {
                    this.streaks(i, pose.peek().getPositionMatrix(), trail);
                }

                pose.pop();
            }

            pose.pop();
            if (sheath != null) {
                pose.push();
                pose.multiplyPositionMatrix(sheath);
                sink.part(pose, this.scabbard, KnifeMesh.Shine.NONE);
                pose.pop();
            }
        }

        private void streaks(int part, Matrix4f m, float[] trail) {
            Vector3f p = new Vector3f();

            for (int s = 0; s < this.streaks.length; s++) {
                KnifeSkin.Streak streak = this.streaks[s];
                if (streak.part == part) {
                    m.transformPosition(streak.baseX, streak.baseY, 0.5F, p);
                    trail[s * 6] = p.x;
                    trail[s * 6 + 1] = p.y;
                    trail[s * 6 + 2] = p.z;
                    m.transformPosition(streak.tipX, streak.tipY, 0.5F, p);
                    trail[s * 6 + 3] = p.x;
                    trail[s * 6 + 4] = p.y;
                    trail[s * 6 + 5] = p.z;
                }
            }
        }

        private Matrix4f knifeMatrix(float[] at, float weight, float size, Matrix4f dest) {
            float turn = (float) (Math.PI / 180.0) * weight;
            float scale = this.voxel * size;
            dest.translation(this.fist.x + at[0] * weight, this.fist.y + at[1] * weight, this.fist.z + at[2] * weight)
                .rotate(
                    new Quaternionf()
                        .rotateY(MathHelper.wrapDegrees(at[3]) * turn)
                        .rotateX(MathHelper.wrapDegrees(at[4]) * turn)
                        .rotateZ(MathHelper.wrapDegrees(at[5]) * turn)
                )
                .rotate(this.rest);
            float flip = MathHelper.wrapDegrees(at[6]) * turn;
            if (flip != 0.0F) {
                dest.rotateX(flip);
            }

            return dest.scale(scale).translate(at[11] * weight - this.gripX, -this.gripY, -0.5F);
        }

        private Matrix4f scabbardMatrix(float[] at, float size) {
            boolean held = at[13] >= 1.0F;
            float[] state = held ? at : this.letGo;
            float radius = 312.5F;
            Matrix4f m = this.knifeMatrix(state, 1.0F, size, new Matrix4f())
                .rotateAround(new Quaternionf().rotationZ(state[12] / radius), 3.0F, radius, 0.5F)
                .translate(0.05F, 0.0F, 0.0F);
            if (!held) {
                float fall = 1.0F - Math.max(at[13], 0.0F);
                fall *= fall;
                Vector3f hold = m.transformPosition(this.saddleX, this.saddleY, 0.5F, new Vector3f());
                m.translateLocal(-hold.x, -hold.y, -hold.z)
                    .rotateLocalZ((float) (Math.PI * 2.0 / 9.0) * fall)
                    .translateLocal(hold.x + SCABBARD_FALL.x * fall, hold.y + SCABBARD_FALL.y * fall, hold.z + SCABBARD_FALL.z * fall);
            }

            return m;
        }

        private KnifeMesh.Shine wipe(float[] at, float weight) {
            float touch = this.centre != null ? MathHelper.clamp((at[14] * weight - 0.7F) / 0.3F, 0.0F, 1.0F) : 0.0F;
            if (!(touch <= 0.01F) && !(at[15] < this.bladeFrom)) {
                float along = (at[15] - this.bladeFrom) / (this.bladeTo - this.bladeFrom);
                return new KnifeMesh.Shine(along, touch * touch * (3.0F - 2.0F * touch), 16.0F);
            } else {
                return null;
            }
        }

        public float sparkle(float[] at, float weight) {
            float flash = sparkle(at[10]);
            if (this.centre != null && at[15] >= this.bladeFrom) {
                float along = (at[15] - this.bladeFrom) / (this.bladeTo - this.bladeFrom);
                float leaving = MathHelper.clamp((along - 0.96F) / 0.06F, 0.0F, 1.0F) * MathHelper.clamp((1.3F - along) / 0.15F, 0.0F, 1.0F);
                flash = Math.max(flash, leaving * MathHelper.clamp(at[14] * 1.6F, 0.0F, 1.0F));
            }

            return flash * weight;
        }

        public static float shinePosition(float channel) {
            if (channel <= 0.0F) {
                return 0.0F;
            } else {
                float f = channel - 2.0F * MathHelper.floor(channel / 2.0F);
                return f < 1.0F ? f : 0.0F;
            }
        }

        public static float sparkle(float channel) {
            float f = shinePosition(channel);
            return MathHelper.clamp((f - 0.72F) / 0.16F, 0.0F, 1.0F) * MathHelper.clamp((1.0F - f) / 0.07F, 0.0F, 1.0F);
        }
        private interface Centre {
            public float y(float var1);
        }
        private record Part(KnifeMesh mesh, int channel, float pivotX, float pivotY) {
        }
        public interface Sink {
            public void part(MatrixStack var1, KnifeMesh var2, KnifeMesh.Shine var3);

            public void glow(MatrixStack var1, KnifeMesh var2, KnifeMesh.Shine var3);

            public void arm(MatrixStack var1, boolean var2);
        }
        public record Streak(int part, float baseX, float baseY, float tipX, float tipY, float strength) {
        }
    }

    public static final class SlashTrail {
        private static final int CAPACITY = 96;
        private static final long GAP_NANOS = 100000000L;
        private static final float SLOW = 0.6F;
        private static final float FAST = 2.8F;
        private static final float ALPHA = 0.6F;
        private static final float BASE_ALPHA = 0.12F;
        private final float[] points = new float[576];
        private final long[] times = new long[96];
        private int newest = -1;
        private int size;

        public void add(long now, float[] sample, int from) {
            this.newest = (this.newest + 1) % 96;
            System.arraycopy(sample, from, this.points, this.newest * 6, 6);
            this.times[this.newest] = now;
            this.size = Math.min(this.size + 1, 96);
        }

        public void clear() {
            this.size = 0;
            this.newest = -1;
        }

        public boolean isEmpty(long now, long lifetime) {
            return this.size == 0 || now - this.times[this.newest] > lifetime;
        }

        public void emit(Entry pose, VertexConsumer out, long now, long lifetime, int rgb, float strength) {
            int r = rgb >> 16 & 0xFF;
            int g = rgb >> 8 & 0xFF;
            int b = rgb & 0xFF;

            for (int k = 0; k + 1 < this.size; k++) {
                int newer = Math.floorMod(this.newest - k, 96);
                int older = Math.floorMod(this.newest - k - 1, 96);
                long ageNewer = now - this.times[newer];
                long ageOlder = now - this.times[older];
                if (ageOlder > lifetime) {
                    break;
                }

                long dt = this.times[newer] - this.times[older];
                if (dt > 0L && dt <= 100000000L) {
                    int n = newer * 6;
                    int o = older * 6;
                    float dx = this.points[n + 3] - this.points[o + 3];
                    float dy = this.points[n + 4] - this.points[o + 4];
                    float dz = this.points[n + 5] - this.points[o + 5];
                    float speed = MathHelper.sqrt(dx * dx + dy * dy + dz * dz) / ((float)dt / 1.0E9F);
                    float fast = MathHelper.clamp((speed - 0.6F) / 2.1999998F, 0.0F, 1.0F);
                    if (!(fast <= 0.0F)) {
                        float aNewer = fade(ageNewer, lifetime) * fast * strength;
                        float aOlder = fade(ageOlder, lifetime) * fast * strength;
                        float[] quad = new float[]{
                            this.points[o],
                            this.points[o + 1],
                            this.points[o + 2],
                            aOlder * 0.12F,
                            this.points[o + 3],
                            this.points[o + 4],
                            this.points[o + 5],
                            aOlder,
                            this.points[n + 3],
                            this.points[n + 4],
                            this.points[n + 5],
                            aNewer,
                            this.points[n],
                            this.points[n + 1],
                            this.points[n + 2],
                            aNewer * 0.12F
                        };

                        for (int v = 0; v < 4; v++) {
                            vertex(pose, out, quad, v, r, g, b);
                        }

                        for (int v = 3; v >= 0; v--) {
                            vertex(pose, out, quad, v, r, g, b);
                        }
                    }
                }
            }
        }

        private static float fade(long age, long lifetime) {
            float left = 1.0F - MathHelper.clamp((float)age / (float)lifetime, 0.0F, 1.0F);
            return left * left * 0.6F;
        }

        private static void vertex(Entry pose, VertexConsumer out, float[] quad, int v, int r, int g, int b) {
            int i = v * 4;
            out.vertex(pose, quad[i], quad[i + 1], quad[i + 2])
                .color(r, g, b, Math.round(MathHelper.clamp(quad[i + 3], 0.0F, 1.0F) * 255.0F))
                .texture(0.5F, 0.5F)
                .overlay(OverlayTexture.DEFAULT_UV)
                .light(15728880)
                .normal(pose, 0.0F, 0.0F, 1.0F);
        }

        public static void sparkle(Entry pose, VertexConsumer out, float x, float y, float z, float size, float turn, int rgb, float alpha) {
            int r = rgb >> 16 & 0xFF;
            int g = rgb >> 8 & 0xFF;
            int b = rgb & 0xFF;
            int core = Math.round(MathHelper.clamp(alpha, 0.0F, 1.0F) * 255.0F);

            for (int arm = 0; arm < 4; arm++) {
                float angle = turn + arm * (float) (Math.PI / 2);
                float cos = MathHelper.cos(angle);
                float sin = MathHelper.sin(angle);
                float length = size * (arm % 2 == 0 ? 1.0F : 0.7F);
                float width = size * 0.16F;
                float tx = x + cos * length;
                float ty = y + sin * length;
                float lx = x - sin * width;
                float ly = y + cos * width;
                float rx = x + sin * width;
                float ry = y - cos * width;
                star(pose, out, x, y, z, r, g, b, core);
                star(pose, out, lx, ly, z, r, g, b, core / 3);
                star(pose, out, tx, ty, z, r, g, b, 0);
                star(pose, out, rx, ry, z, r, g, b, core / 3);
                star(pose, out, rx, ry, z, r, g, b, core / 3);
                star(pose, out, tx, ty, z, r, g, b, 0);
                star(pose, out, lx, ly, z, r, g, b, core / 3);
                star(pose, out, x, y, z, r, g, b, core);
            }
        }

        private static void star(Entry pose, VertexConsumer out, float x, float y, float z, int r, int g, int b, int a) {
            out.vertex(pose, x, y, z).color(r, g, b, a).texture(0.5F, 0.5F).overlay(OverlayTexture.DEFAULT_UV).light(15728880).normal(pose, 0.0F, 0.0F, 1.0F);
        }
    }
}
