package shama.addon.util;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.systems.ProjectionType;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem.ShapeIndexBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat.DrawMode;
import java.util.Arrays;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.Consumer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.RawProjectionMatrix;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.BufferAllocator;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BundleS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.ColorHelper;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.debug.gizmo.Gizmo;
import net.minecraft.world.debug.gizmo.GizmoDrawer;
import net.minecraft.world.debug.gizmo.GizmoDrawing;
import net.minecraft.world.debug.gizmo.VisibilityConfigurable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;
import it.unimi.dsi.fastutil.longs.Long2FloatMap.Entry;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import shama.addon.mixin.AccessorFoglessGameRenderer;

/** World-space particle drawing from the old client: a batched quad renderer flushed once a frame, the glyph shapes, swarm simulation and colours used by hit-particles++, and the totem-pop packet scanner. */
public final class Glyphs {
    private Glyphs() {
    }

    public static final class WorldQuads {
        private static final int MAX_QUADS = 64000;
        private static final int MIN_ALPHA = 3;
        private static final RenderPipeline DEPTH_TESTED = pipeline("world_quads", DepthTestFunction.LEQUAL_DEPTH_TEST);
        private static final RenderPipeline ON_TOP = pipeline("world_quads_on_top", DepthTestFunction.NO_DEPTH_TEST);
        private static final WorldQuads TESTED = new WorldQuads(DEPTH_TESTED);
        private static final WorldQuads TOP = new WorldQuads(ON_TOP);
        private static double originX;
        private static double originY;
        private static double originZ;
        private static BufferAllocator bytes;
        private static RawProjectionMatrix projectionBuffer;
        private final RenderPipeline pipeline;
        private float[] corners = new float[3072];
        private int[] colors = new int[256];
        private int quads;

        private WorldQuads(RenderPipeline pipeline) {
            this.pipeline = pipeline;
        }

        private static RenderPipeline pipeline(String name, DepthTestFunction depth) {
            return RenderPipeline.builder(RenderPipelines.TRANSFORMS_AND_PROJECTION_SNIPPET)
                .withLocation(Identifier.of("shama-addon", "pipeline/" + name))
                .withVertexShader("core/position_color")
                .withFragmentShader("core/position_color")
                .withBlend(BlendFunction.TRANSLUCENT)
                .withDepthWrite(false)
                .withDepthTestFunction(depth)
                .withCull(false)
                .withVertexFormat(VertexFormats.POSITION_COLOR, DrawMode.QUADS)
                .build();
        }

        public static WorldQuads layer(boolean onTop) {
            return onTop ? TOP : TESTED;
        }

        public static void beginFrame(Vec3d camera) {
            originX = camera.x;
            originY = camera.y;
            originZ = camera.z;
            TESTED.quads = 0;
            TOP.quads = 0;
        }

        public boolean quad(
            double ax, double ay, double az, double bx, double by, double bz, double cx, double cy, double cz, double dx, double dy, double dz, int argb
        ) {
            if (argb >>> 24 >= 3 && this.reserve(1)) {
                int p = this.quads * 12;
                float[] out = this.corners;
                out[p] = (float)(ax - originX);
                out[p + 1] = (float)(ay - originY);
                out[p + 2] = (float)(az - originZ);
                out[p + 3] = (float)(bx - originX);
                out[p + 4] = (float)(by - originY);
                out[p + 5] = (float)(bz - originZ);
                out[p + 6] = (float)(cx - originX);
                out[p + 7] = (float)(cy - originY);
                out[p + 8] = (float)(cz - originZ);
                out[p + 9] = (float)(dx - originX);
                out[p + 10] = (float)(dy - originY);
                out[p + 11] = (float)(dz - originZ);
                this.colors[this.quads++] = argb;
                return true;
            } else {
                return false;
            }
        }

        public void quads(double[] positions, int[] argb, int count) {
            if (count > 0) {
                int room = Math.min(count, 64000 - this.quads);
                if (room > 0 && this.reserve(room)) {
                    float[] out = this.corners;
                    int w = this.quads * 12;
                    int kept = 0;

                    for (int i = 0; i < room; i++) {
                        int color = argb[i];
                        if (color >>> 24 >= 3) {
                            int r = i * 12;

                            for (int k = 0; k < 12; k += 3) {
                                out[w + k] = (float)(positions[r + k] - originX);
                                out[w + k + 1] = (float)(positions[r + k + 1] - originY);
                                out[w + k + 2] = (float)(positions[r + k + 2] - originZ);
                            }

                            this.colors[this.quads + kept] = color;
                            kept++;
                            w += 12;
                        }
                    }

                    this.quads += kept;
                }
            }
        }

        private boolean reserve(int more) {
            if (this.quads + more <= this.colors.length) {
                return true;
            } else if (this.quads + more > 64000) {
                return false;
            } else {
                int grown = Math.min(64000, Math.max(this.colors.length * 2, this.quads + more));
                this.colors = Arrays.copyOf(this.colors, grown);
                this.corners = Arrays.copyOf(this.corners, grown * 12);
                return true;
            }
        }

        public static void render(Matrix4f viewRotation, Matrix4f projection) {
            if (TESTED.quads != 0 || TOP.quads != 0) {
                if (projectionBuffer == null) {
                    projectionBuffer = new RawProjectionMatrix("shama world quads");
                }

                RenderSystem.backupProjectionMatrix();
                RenderSystem.setProjectionMatrix(projectionBuffer.set(projection), ProjectionType.PERSPECTIVE);

                try {
                    TESTED.draw(viewRotation);
                    TOP.draw(viewRotation);
                } finally {
                    RenderSystem.restoreProjectionMatrix();
                    TESTED.quads = 0;
                    TOP.quads = 0;
                }
            }
        }

        private void draw(Matrix4f viewRotation) {
            if (this.quads != 0) {
                if (bytes == null) {
                    bytes = new BufferAllocator(this.quads * 4 * VertexFormats.POSITION_COLOR.getVertexSize());
                }

                BufferBuilder builder = new BufferBuilder(bytes, DrawMode.QUADS, VertexFormats.POSITION_COLOR);
                float[] in = this.corners;
                int i = 0;

                for (int p = 0; i < this.quads; p += 12) {
                    int color = this.colors[i];
                    builder.vertex(in[p], in[p + 1], in[p + 2]).color(color);
                    builder.vertex(in[p + 3], in[p + 4], in[p + 5]).color(color);
                    builder.vertex(in[p + 6], in[p + 7], in[p + 8]).color(color);
                    builder.vertex(in[p + 9], in[p + 10], in[p + 11]).color(color);
                    i++;
                }

                try (BuiltBuffer mesh = builder.endNullable()) {
                    if (mesh == null) {
                        return;
                    }

                    GpuBuffer vertices = VertexFormats.POSITION_COLOR.uploadImmediateVertexBuffer(mesh.getBuffer());
                    ShapeIndexBuffer indices = RenderSystem.getSequentialBuffer(DrawMode.QUADS);
                    int indexCount = mesh.getDrawParameters().comp_751();
                    GpuBufferSlice transforms = RenderSystem.getDynamicUniforms()
                        .write(viewRotation, new Vector4f(1.0F, 1.0F, 1.0F, 1.0F), new Vector3f(), new Matrix4f());
                    Framebuffer target = MinecraftClient.getInstance().getFramebuffer();

                    try (RenderPass pass = RenderSystem.getDevice()
                            .createCommandEncoder()
                            .createRenderPass(
                                () -> "Shama world quads",
                                target.getColorAttachmentView(),
                                OptionalInt.empty(),
                                target.getDepthAttachmentView(),
                                OptionalDouble.empty()
                            )) {
                        pass.setPipeline(this.pipeline);
                        RenderSystem.bindDefaultUniforms(pass);
                        pass.setUniform("DynamicTransforms", transforms);
                        pass.setVertexBuffer(0, vertices);
                        pass.setIndexBuffer(indices.getIndexBuffer(indexCount), indices.getIndexType());
                        pass.drawIndexed(0, 0, indexCount, 1);
                    }
                }
            }
        }
    }

    public static final class GlyphCanvas implements Gizmo {
        public static final int MAX_QUADS = 12000;
        private static final int MAX_LINES = 4000;
        private static final int MIN_ALPHA = 3;
        private static final int VERTEX_BITS = 9;
        private static final double RIBBON_NEAR = 0.05;
        private final Vec3d[] vertices = new Vec3d[512];
        private double[] quadPos = new double[3072];
        private int[] quadColor = new int[256];
        private int quads;
        private double[] linePos = new double[384];
        private int[] lineColor = new int[64];
        private float[] lineWidth = new float[64];
        private int lines;
        private double camX;
        private double camY;
        private double camZ;
        private double rightX;
        private double rightY;
        private double rightZ;
        private double upX;
        private double upY;
        private double upZ;
        private double lookX;
        private double lookY;
        private double lookZ;

        public void begin(Camera camera) {
            this.quads = 0;
            this.lines = 0;
            Vec3d eye = camera.getCameraPos();
            this.camX = eye.x;
            this.camY = eye.y;
            this.camZ = eye.z;
            Vector3fc left = camera.getDiagonalPlane();
            Vector3fc up = camera.getVerticalPlane();
            Vector3fc forward = camera.getHorizontalPlane();
            this.rightX = -left.x();
            this.rightY = -left.y();
            this.rightZ = -left.z();
            this.upX = up.x();
            this.upY = up.y();
            this.upZ = up.z();
            this.lookX = forward.x();
            this.lookY = forward.y();
            this.lookZ = forward.z();
        }

        public void submit(boolean onTop) {
            if (this.quads > 0) {
                WorldQuads.layer(onTop).quads(this.quadPos, this.quadColor, this.quads);
            }

            this.quads = 0;
            if (this.lines != 0) {
                // vanilla only keeps gizmos made inside a collector scope; Meteor's 3D render event runs outside one
                try (GizmoDrawing.CollectorScope scope = MinecraftClient.getInstance().worldRenderer.startDrawingGizmos()) {
                    VisibilityConfigurable properties = GizmoDrawing.collect(this);
                    if (onTop) {
                        properties.ignoreOcclusion();
                    }
                }
            }
        }

        public double camX() {
            return this.camX;
        }

        public double camY() {
            return this.camY;
        }

        public double camZ() {
            return this.camZ;
        }

        public double depth(double x, double y, double z) {
            return (x - this.camX) * this.lookX + (y - this.camY) * this.lookY + (z - this.camZ) * this.lookZ;
        }

        public double distanceSqr(double x, double y, double z) {
            double dx = x - this.camX;
            double dy = y - this.camY;
            double dz = z - this.camZ;
            return dx * dx + dy * dy + dz * dz;
        }

        public void quad(
            double ax, double ay, double az, double bx, double by, double bz, double cx, double cy, double cz, double dx, double dy, double dz, int argb
        ) {
            if (ColorHelper.getAlpha(argb) >= 3 && this.reserveQuad()) {
                int p = this.quads * 12;
                double[] out = this.quadPos;
                out[p] = ax;
                out[p + 1] = ay;
                out[p + 2] = az;
                out[p + 3] = bx;
                out[p + 4] = by;
                out[p + 5] = bz;
                out[p + 6] = cx;
                out[p + 7] = cy;
                out[p + 8] = cz;
                out[p + 9] = dx;
                out[p + 10] = dy;
                out[p + 11] = dz;
                this.quadColor[this.quads++] = argb;
            }
        }

        public void outwardTriangle(
            double ax, double ay, double az, double bx, double by, double bz, double cx, double cy, double cz, double ox, double oy, double oz, int argb
        ) {
            double ux = bx - ax;
            double uy = by - ay;
            double uz = bz - az;
            double vx = cx - ax;
            double vy = cy - ay;
            double vz = cz - az;
            double nx = uy * vz - uz * vy;
            double ny = uz * vx - ux * vz;
            double nz = ux * vy - uy * vx;
            double mx = (ax + bx + cx) / 3.0 - ox;
            double my = (ay + by + cy) / 3.0 - oy;
            double mz = (az + bz + cz) / 3.0 - oz;
            if (nx * mx + ny * my + nz * mz >= 0.0) {
                this.quad(ax, ay, az, bx, by, bz, cx, cy, cz, cx, cy, cz, argb);
            } else {
                this.quad(ax, ay, az, cx, cy, cz, bx, by, bz, bx, by, bz, argb);
            }
        }

        public void line(double ax, double ay, double az, double bx, double by, double bz, int argb, float width) {
            if (ColorHelper.getAlpha(argb) >= 3 && this.reserveLine()) {
                int p = this.lines * 6;
                double[] out = this.linePos;
                out[p] = ax;
                out[p + 1] = ay;
                out[p + 2] = az;
                out[p + 3] = bx;
                out[p + 4] = by;
                out[p + 5] = bz;
                this.lineColor[this.lines] = argb;
                this.lineWidth[this.lines++] = width;
            }
        }

        public void ribbon(double ax, double ay, double az, double bx, double by, double bz, int argb, float width, double pixel) {
            double depthA = this.depth(ax, ay, az);
            double depthB = this.depth(bx, by, bz);
            if (!(depthA < 0.05) || !(depthB < 0.05)) {
                if (depthA < 0.05) {
                    double t = (0.05 - depthA) / (depthB - depthA);
                    ax += (bx - ax) * t;
                    ay += (by - ay) * t;
                    az += (bz - az) * t;
                    depthA = 0.05;
                } else if (depthB < 0.05) {
                    double t = (0.05 - depthB) / (depthA - depthB);
                    bx += (ax - bx) * t;
                    by += (ay - by) * t;
                    bz += (az - bz) * t;
                    depthB = 0.05;
                }

                double fx = ax - this.camX;
                double fy = ay - this.camY;
                double fz = az - this.camZ;
                double ex = bx - ax;
                double ey = by - ay;
                double ez = bz - az;
                double sx = fy * ez - fz * ey;
                double sy = fz * ex - fx * ez;
                double sz = fx * ey - fy * ex;
                double length = Math.sqrt(sx * sx + sy * sy + sz * sz);
                if (!(length < 1.0E-9)) {
                    double scale = width * 0.5 * pixel / length;
                    double ka = scale * depthA;
                    double kb = scale * depthB;
                    this.quad(
                        ax + sx * ka,
                        ay + sy * ka,
                        az + sz * ka,
                        bx + sx * kb,
                        by + sy * kb,
                        bz + sz * kb,
                        bx - sx * kb,
                        by - sy * kb,
                        bz - sz * kb,
                        ax - sx * ka,
                        ay - sy * ka,
                        az - sz * ka,
                        argb
                    );
                }
            }
        }

        public void shape(float[] shape, double x, double y, double z, double ux, double uy, double uz, double vx, double vy, double vz, int argb) {
            if (ColorHelper.getAlpha(argb) >= 3) {
                for (int i = 0; i + 7 < shape.length; i += 8) {
                    float u0 = shape[i];
                    float v0 = shape[i + 1];
                    float u1 = shape[i + 2];
                    float v1 = shape[i + 3];
                    float u2 = shape[i + 4];
                    float v2 = shape[i + 5];
                    float u3 = shape[i + 6];
                    float v3 = shape[i + 7];
                    this.quad(
                        x + ux * u0 + vx * v0,
                        y + uy * u0 + vy * v0,
                        z + uz * u0 + vz * v0,
                        x + ux * u1 + vx * v1,
                        y + uy * u1 + vy * v1,
                        z + uz * u1 + vz * v1,
                        x + ux * u2 + vx * v2,
                        y + uy * u2 + vy * v2,
                        z + uz * u2 + vz * v2,
                        x + ux * u3 + vx * v3,
                        y + uy * u3 + vy * v3,
                        z + uz * u3 + vz * v3,
                        argb
                    );
                }
            }
        }

        public void sprite(float[] shape, double x, double y, double z, float size, float angle, int argb) {
            this.sprite(shape, x, y, z, size, size, angle, argb);
        }

        public void sprite(float[] shape, double x, double y, double z, float width, float height, float angle, int argb) {
            this.sprite(shape, x, y, z, width, height, angle, 0.0F, 0.0F, argb);
        }

        public void sprite(float[] shape, double x, double y, double z, float width, float height, float angle, float shiftU, float shiftV, int argb) {
            if (ColorHelper.getAlpha(argb) >= 3) {
                float cos = MathHelper.cos(angle);
                float sin = MathHelper.sin(angle);
                double ux = (this.rightX * cos + this.upX * sin) * width;
                double uy = (this.rightY * cos + this.upY * sin) * width;
                double uz = (this.rightZ * cos + this.upZ * sin) * width;
                double vx = (this.upX * cos - this.rightX * sin) * height;
                double vy = (this.upY * cos - this.rightY * sin) * height;
                double vz = (this.upZ * cos - this.rightZ * sin) * height;
                this.shape(shape, x + ux * shiftU + vx * shiftV, y + uy * shiftU + vy * shiftV, z + uz * shiftU + vz * shiftV, ux, uy, uz, vx, vy, vz, argb);
            }
        }

        public void flat(float[] shape, double x, double y, double z, float size, float angle, int argb) {
            float cos = MathHelper.cos(angle) * size;
            float sin = MathHelper.sin(angle) * size;
            double flip = this.camY >= y ? -1.0 : 1.0;
            this.shape(shape, x, y, z, cos, 0.0, flip * sin, -sin, 0.0, flip * cos, argb);
        }

        public void band(double x, double y, double z, float inner, float outer, float from, float to, int segments, int argb) {
            if (!(outer <= inner) && segments > 0 && ColorHelper.getAlpha(argb) >= 3) {
                double flip = this.camY >= y ? -1.0 : 1.0;
                float step = (to - from) / segments;
                float cosA = MathHelper.cos(from);
                float sinA = MathHelper.sin(from);

                for (int i = 1; i <= segments; i++) {
                    float angle = from + step * i;
                    float cosB = MathHelper.cos(angle);
                    float sinB = MathHelper.sin(angle);
                    this.quad(
                        x + cosA * inner,
                        y,
                        z + flip * sinA * inner,
                        x + cosA * outer,
                        y,
                        z + flip * sinA * outer,
                        x + cosB * outer,
                        y,
                        z + flip * sinB * outer,
                        x + cosB * inner,
                        y,
                        z + flip * sinB * inner,
                        argb
                    );
                    cosA = cosB;
                    sinA = sinB;
                }
            }
        }

        public void ring(double x, double y, double z, float inner, float outer, int segments, int argb) {
            this.band(x, y, z, inner, outer, 0.0F, (float) (Math.PI * 2), segments, argb);
        }

        @Override
        public void draw(GizmoDrawer out, float alpha) {
            boolean faded = alpha < 1.0F;
            double[] l = this.linePos;
            int i = 0;

            for (int p = 0; i < this.lines; p += 6) {
                int color = faded ? ColorHelper.scaleAlpha(this.lineColor[i], alpha) : this.lineColor[i];
                out.addLine(this.vertex(l[p], l[p + 1], l[p + 2]), this.vertex(l[p + 3], l[p + 4], l[p + 5]), color, this.lineWidth[i]);
                i++;
            }
        }

        private Vec3d vertex(double x, double y, double z) {
            long hash = Double.doubleToRawLongBits(x) * -7046029254386353131L
                ^ Double.doubleToRawLongBits(y) * -4417276706812531889L
                ^ Double.doubleToRawLongBits(z) * 1609587929392839161L;
            int slot = (int)(hash >>> 55);
            Vec3d cached = this.vertices[slot];
            if (cached != null && cached.x == x && cached.y == y && cached.z == z) {
                return cached;
            } else {
                Vec3d made = new Vec3d(x, y, z);
                this.vertices[slot] = made;
                return made;
            }
        }

        private boolean reserveQuad() {
            if (this.quads < this.quadColor.length) {
                return true;
            } else if (this.quads >= 12000) {
                return false;
            } else {
                int grown = Math.min(12000, this.quadColor.length * 2);
                this.quadColor = Arrays.copyOf(this.quadColor, grown);
                this.quadPos = Arrays.copyOf(this.quadPos, grown * 12);
                return true;
            }
        }

        private boolean reserveLine() {
            if (this.lines < this.lineColor.length) {
                return true;
            } else if (this.lines >= 4000) {
                return false;
            } else {
                int grown = Math.min(4000, this.lineColor.length * 2);
                this.lineColor = Arrays.copyOf(this.lineColor, grown);
                this.lineWidth = Arrays.copyOf(this.lineWidth, grown);
                this.linePos = Arrays.copyOf(this.linePos, grown * 6);
                return true;
            }
        }
    }

    public static final class GlyphSwarm {
        public static final byte ANKH = 0;
        public static final byte SCARAB = 1;
        public static final byte GRAIN = 2;
        public static final byte SPARK = 3;
        public static final int WORST_QUADS = (
                Math.max(
                        Math.max(GlyphShapes.ANKH.length, GlyphShapes.SCARAB.length),
                        Math.max(GlyphShapes.SPARK.length, Math.max(GlyphShapes.GRAIN.length, GlyphShapes.DIAMOND.length))
                    )
                    + GlyphShapes.OCTAGON.length
            )
            / 8;
        private static final double CULL_DISTANCE_SQR = 9216.0;
        private static final double DETAIL_DISTANCE_SQR = 484.0;
        private static final float HALO_SCALE = 2.3F;
        private static final float HALO_ALPHA = 0.17F;
        private final int capacity;
        private final double[] x;
        private final double[] y;
        private final double[] z;
        private final float[] vx;
        private final float[] vy;
        private final float[] vz;
        private final float[] age;
        private final float[] life;
        private final float[] size;
        private final float[] rot;
        private final float[] spin;
        private final float[] seed;
        private final byte[] kind;
        private final int[] color;
        private int count;

        public GlyphSwarm(int capacity) {
            this.capacity = capacity;
            this.x = new double[capacity];
            this.y = new double[capacity];
            this.z = new double[capacity];
            this.vx = new float[capacity];
            this.vy = new float[capacity];
            this.vz = new float[capacity];
            this.age = new float[capacity];
            this.life = new float[capacity];
            this.size = new float[capacity];
            this.rot = new float[capacity];
            this.spin = new float[capacity];
            this.seed = new float[capacity];
            this.kind = new byte[capacity];
            this.color = new int[capacity];
        }

        public int count() {
            return this.count;
        }

        public void clear() {
            this.count = 0;
        }

        public void spawn(
            byte type,
            double px,
            double py,
            double pz,
            float velX,
            float velY,
            float velZ,
            float lifetime,
            float scale,
            float angle,
            float turn,
            float noise,
            int rgb,
            int limit
        ) {
            int cap = Math.min(this.capacity, Math.max(1, limit));
            int slot;
            if (this.count < cap) {
                slot = this.count++;
            } else {
                slot = this.oldest();
            }

            this.x[slot] = px;
            this.y[slot] = py;
            this.z[slot] = pz;
            this.vx[slot] = velX;
            this.vy[slot] = velY;
            this.vz[slot] = velZ;
            this.age[slot] = 0.0F;
            this.life[slot] = Math.max(0.05F, lifetime);
            this.size[slot] = scale;
            this.rot[slot] = angle;
            this.spin[slot] = turn;
            this.seed[slot] = noise;
            this.kind[slot] = type;
            this.color[slot] = rgb;
        }

        public void trim(int limit) {
            while (this.count > Math.max(0, limit)) {
                this.remove(this.oldest());
            }
        }

        public void step(float dt) {
            if (!(dt <= 0.0F)) {
                for (int i = this.count - 1; i >= 0; i--) {
                    float a = this.age[i] + dt;
                    if (a >= this.life[i]) {
                        this.remove(i);
                    } else {
                        this.age[i] = a;
                        float drag;
                        float lift;
                        switch (this.kind[i]) {
                            case 0:
                                drag = 1.6F;
                                lift = 0.7F;
                                this.vx[i] = this.vx[i] + MathHelper.sin(a * 2.3F + this.seed[i] * 6.0F) * 0.35F * dt;
                                this.vz[i] = this.vz[i] + MathHelper.cos(a * 1.9F + this.seed[i] * 6.0F) * 0.35F * dt;
                                break;
                            case 1:
                                drag = 0.8F;
                                lift = -1.1F;
                                float turn = (this.seed[i] > 0.5F ? 1.8F : -1.8F) * dt;
                                float cos = MathHelper.cos(turn);
                                float sin = MathHelper.sin(turn);
                                float nx = this.vx[i] * cos - this.vz[i] * sin;
                                this.vz[i] = this.vx[i] * sin + this.vz[i] * cos;
                                this.vx[i] = nx;
                                break;
                            case 2:
                                drag = 0.9F;
                                lift = -6.5F;
                                break;
                            default:
                                drag = 3.4F;
                                lift = -1.6F;
                        }

                        float keep = Math.max(0.0F, 1.0F - drag * dt);
                        this.vx[i] = this.vx[i] * keep;
                        this.vy[i] = this.vy[i] * keep + lift * dt;
                        this.vz[i] = this.vz[i] * keep;
                        this.x[i] = this.x[i] + this.vx[i] * dt;
                        this.y[i] = this.y[i] + this.vy[i] * dt;
                        this.z[i] = this.z[i] + this.vz[i] * dt;
                        this.rot[i] = this.rot[i] + this.spin[i] * dt;
                    }
                }
            }
        }

        public void draw(GlyphCanvas canvas, float opacity, boolean halo) {
            for (int i = 0; i < this.count; i++) {
                double px = this.x[i];
                double py = this.y[i];
                double pz = this.z[i];
                if (!(canvas.depth(px, py, pz) < 0.05)) {
                    double distSqr = canvas.distanceSqr(px, py, pz);
                    if (!(distSqr > 9216.0)) {
                        float t = this.age[i] / this.life[i];
                        float fade = Math.min(1.0F, t * 9.0F) * (1.0F - t * t);
                        float scale = this.size[i];
                        float squash = 1.0F;
                        float[] shape;
                        switch (this.kind[i]) {
                            case 0:
                                shape = GlyphShapes.ANKH;
                                scale *= bloom(Math.min(1.0F, t * 5.0F)) * (1.0F - 0.35F * t);
                                break;
                            case 1:
                                shape = GlyphShapes.SCARAB;
                                squash = 0.72F + 0.28F * Math.abs(MathHelper.sin(this.age[i] * 15.0F + this.seed[i] * 9.0F));
                                break;
                            case 2:
                                shape = GlyphShapes.GRAIN;
                                break;
                            default:
                                shape = GlyphShapes.SPARK;
                                scale *= 1.0F - 0.6F * t;
                                fade *= 0.75F + 0.25F * MathHelper.sin(this.age[i] * 23.0F + this.seed[i] * 12.0F);
                        }

                        float alpha = fade * opacity;
                        if (!(alpha < 0.012F)) {
                            int rgb = this.color[i];
                            boolean detailed = distSqr < 484.0;
                            if (halo && detailed) {
                                canvas.sprite(GlyphShapes.OCTAGON, px, py, pz, scale * 2.3F, 0.0F, GlyphTint.alpha(rgb, alpha * 0.17F));
                            }

                            if (!detailed && shape != GlyphShapes.GRAIN) {
                                shape = GlyphShapes.DIAMOND;
                            }

                            canvas.sprite(shape, px, py, pz, scale * squash, scale, this.rot[i], GlyphTint.alpha(rgb, alpha));
                        }
                    }
                }
            }
        }

        private static float bloom(float t) {
            float u = t - 1.0F;
            return 1.0F + 2.2F * u * u * u + 1.2F * u * u;
        }

        private int oldest() {
            int best = 0;
            float worst = -1.0F;

            for (int i = 0; i < this.count; i++) {
                float progress = this.age[i] / this.life[i];
                if (progress > worst) {
                    worst = progress;
                    best = i;
                }
            }

            return best;
        }

        private void remove(int i) {
            int last = --this.count;
            if (i != last) {
                this.x[i] = this.x[last];
                this.y[i] = this.y[last];
                this.z[i] = this.z[last];
                this.vx[i] = this.vx[last];
                this.vy[i] = this.vy[last];
                this.vz[i] = this.vz[last];
                this.age[i] = this.age[last];
                this.life[i] = this.life[last];
                this.size[i] = this.size[last];
                this.rot[i] = this.rot[last];
                this.spin[i] = this.spin[last];
                this.seed[i] = this.seed[last];
                this.kind[i] = this.kind[last];
                this.color[i] = this.color[last];
            }
        }
    }

    public static final class GlyphShapes {
        public static final float[] ANKH = ankh();
        public static final float[] SCARAB = scarab();
        public static final float[] SPARK = spark();
        public static final float[] GRAIN = grain();
        public static final float[] DIAMOND = diamond();
        public static final float[] DISK = new GlyphShapes.Builder().disk(0.0F, 0.0F, 1.0F, 1.0F, 12).build();
        public static final float[] OCTAGON = new GlyphShapes.Builder().disk(0.0F, 0.0F, 1.0F, 1.0F, 8).build();
        public static final float[] HALO = new GlyphShapes.Builder().arc(0.0F, 0.0F, 0.84F, 0.84F, 1.0F, 1.0F, 0.0F, (float) (Math.PI * 2), 20).build();
        public static final float[] EYE = horusEye();
        public static final float[] EYE_PUPIL = new GlyphShapes.Builder().offset(-0.14F, 0.04F).disk(-0.08F, 0.07F, 0.19F, 0.19F, 8).build();

        private GlyphShapes() {
        }

        private static float[] ankh() {
            GlyphShapes.Builder b = new GlyphShapes.Builder();
            b.quad(-0.17F, -1.0F, 0.17F, -1.0F, 0.09F, 0.06F, -0.09F, 0.06F);
            b.quad(-0.56F, -0.02F, -0.09F, 0.04F, -0.09F, 0.2F, -0.56F, 0.26F);
            b.quad(-0.09F, 0.04F, 0.09F, 0.04F, 0.09F, 0.2F, -0.09F, 0.2F);
            b.quad(0.09F, 0.04F, 0.56F, -0.02F, 0.56F, 0.26F, 0.09F, 0.2F);
            b.arc(0.0F, 0.6F, 0.19F, 0.28F, 0.3F, 0.42F, (float) (-Math.PI / 2), (float) (Math.PI * 3.0 / 2.0), 10);
            return b.build();
        }

        private static float[] scarab() {
            GlyphShapes.Builder b = new GlyphShapes.Builder();
            float gap = 0.035F;
            float cy = -0.12F;
            float rx = 0.56F;
            float ry = 0.78F;
            int steps = 5;

            for (int i = 0; i < steps; i++) {
                double a0 = (Math.PI / 2) + Math.PI * i / steps;
                double a1 = (Math.PI / 2) + Math.PI * (i + 1) / steps;
                float y0 = cy + (float)Math.sin(a0) * ry;
                float y1 = cy + (float)Math.sin(a1) * ry;
                float x0 = (float)Math.cos(a0) * rx - gap;
                float x1 = (float)Math.cos(a1) * rx - gap;
                b.quad(-gap, y0, x0, y0, x1, y1, -gap, y1);
                b.quad(gap, -y0 + 2.0F * cy, -x0, -y0 + 2.0F * cy, -x1, -y1 + 2.0F * cy, gap, -y1 + 2.0F * cy);
            }

            b.quad(-0.44F, 0.62F, 0.44F, 0.62F, 0.33F, 0.86F, -0.33F, 0.86F);
            b.quad(-0.24F, 0.86F, 0.24F, 0.86F, 0.13F, 1.0F, -0.13F, 1.0F);
            b.stroke(0.055F, -0.34F, 0.7F, -0.62F, 0.8F, -0.74F, 0.98F);
            b.stroke(0.055F, 0.34F, 0.7F, 0.62F, 0.8F, 0.74F, 0.98F);
            b.stroke(0.055F, -0.5F, 0.12F, -0.82F, 0.2F, -0.92F, 0.04F);
            b.stroke(0.055F, 0.5F, 0.12F, 0.82F, 0.2F, 0.92F, 0.04F);
            b.stroke(0.055F, -0.44F, -0.52F, -0.74F, -0.72F, -0.8F, -0.96F);
            b.stroke(0.055F, 0.44F, -0.52F, 0.74F, -0.72F, 0.8F, -0.96F);
            return b.build();
        }

        private static float[] spark() {
            GlyphShapes.Builder b = new GlyphShapes.Builder();
            b.quad(0.0F, -1.0F, 0.15F, 0.0F, 0.0F, 1.0F, -0.15F, 0.0F);
            b.quad(-0.62F, 0.0F, 0.0F, -0.13F, 0.62F, 0.0F, 0.0F, 0.13F);
            return b.build();
        }

        private static float[] grain() {
            return new GlyphShapes.Builder().quad(-0.8F, -0.62F, 0.72F, -0.88F, 0.9F, 0.46F, -0.52F, 0.82F).build();
        }

        private static float[] diamond() {
            return new GlyphShapes.Builder().quad(0.0F, -1.0F, 1.0F, 0.0F, 0.0F, 1.0F, -1.0F, 0.0F).build();
        }

        private static float[] horusEye() {
            GlyphShapes.Builder b = new GlyphShapes.Builder().offset(-0.14F, 0.04F);
            float[] upper = curve(-0.96F, 0.0F, -0.08F, 0.64F, 0.76F, 0.02F, 9);
            b.stroke(0.1F, append(upper, 1.3F, 0.02F));
            b.stroke(0.08F, curve(-0.96F, 0.0F, -0.06F, -0.46F, 0.76F, 0.02F, 8));
            b.stroke(0.12F, curve(-1.0F, 0.46F, 0.02F, 0.98F, 1.28F, 0.52F, 9));
            b.stroke(0.09F, -0.36F, -0.24F, -0.38F, -0.6F, -0.44F, -0.96F);
            b.stroke(
                0.08F,
                0.06F,
                -0.22F,
                0.3F,
                -0.44F,
                0.6F,
                -0.6F,
                0.85F,
                -0.72F,
                0.98F,
                -0.86F,
                0.95F,
                -0.99F,
                0.83F,
                -1.03F,
                0.74F,
                -0.96F,
                0.76F,
                -0.87F,
                0.85F,
                -0.85F
            );
            return b.build();
        }

        private static float[] curve(float x0, float y0, float cx, float cy, float x1, float y1, int steps) {
            float[] out = new float[(steps + 1) * 2];

            for (int i = 0; i <= steps; i++) {
                float t = (float)i / steps;
                float s = 1.0F - t;
                out[i * 2] = s * s * x0 + 2.0F * s * t * cx + t * t * x1;
                out[i * 2 + 1] = s * s * y0 + 2.0F * s * t * cy + t * t * y1;
            }

            return out;
        }

        private static float[] append(float[] points, float x, float y) {
            float[] out = Arrays.copyOf(points, points.length + 2);
            out[points.length] = x;
            out[points.length + 1] = y;
            return out;
        }
        private static final class Builder {
            private float[] data = new float[64];
            private int size;
            private float offsetX;
            private float offsetY;

            public GlyphShapes.Builder offset(float x, float y) {
                this.offsetX = x;
                this.offsetY = y;
                return this;
            }

            public GlyphShapes.Builder quad(float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy) {
                if (this.size + 8 > this.data.length) {
                    this.data = Arrays.copyOf(this.data, this.data.length * 2);
                }

                this.data[this.size++] = ax + this.offsetX;
                this.data[this.size++] = ay + this.offsetY;
                this.data[this.size++] = bx + this.offsetX;
                this.data[this.size++] = by + this.offsetY;
                this.data[this.size++] = cx + this.offsetX;
                this.data[this.size++] = cy + this.offsetY;
                this.data[this.size++] = dx + this.offsetX;
                this.data[this.size++] = dy + this.offsetY;
                return this;
            }

            public GlyphShapes.Builder arc(float cx, float cy, float innerX, float innerY, float outerX, float outerY, float from, float to, int steps) {
                for (int i = 0; i < steps; i++) {
                    double a0 = from + (double)((to - from) * i) / steps;
                    double a1 = from + (double)((to - from) * (i + 1)) / steps;
                    float c0 = (float)Math.cos(a0);
                    float s0 = (float)Math.sin(a0);
                    float c1 = (float)Math.cos(a1);
                    float s1 = (float)Math.sin(a1);
                    this.quad(
                        cx + c0 * innerX,
                        cy + s0 * innerY,
                        cx + c0 * outerX,
                        cy + s0 * outerY,
                        cx + c1 * outerX,
                        cy + s1 * outerY,
                        cx + c1 * innerX,
                        cy + s1 * innerY
                    );
                }

                return this;
            }

            public GlyphShapes.Builder disk(float cx, float cy, float rx, float ry, int sides) {
                float[] ring = new float[sides * 2];

                for (int i = 0; i < sides; i++) {
                    double a = (Math.PI * 2) * i / sides + Math.PI / sides;
                    ring[i * 2] = cx + (float)Math.cos(a) * rx;
                    ring[i * 2 + 1] = cy + (float)Math.sin(a) * ry;
                }

                for (int i = 1; i + 1 < sides; i += 2) {
                    int j = Math.min(i + 2, sides - 1);
                    this.quad(ring[0], ring[1], ring[i * 2], ring[i * 2 + 1], ring[(i + 1) * 2], ring[(i + 1) * 2 + 1], ring[j * 2], ring[j * 2 + 1]);
                }

                return this;
            }

            public GlyphShapes.Builder stroke(float width, float... points) {
                int n = points.length / 2;
                if (n < 2) {
                    return this;
                } else {
                    float half = width * 0.5F;
                    float[] nx = new float[n];
                    float[] ny = new float[n];

                    for (int i = 0; i < n; i++) {
                        float sx = 0.0F;
                        float sy = 0.0F;
                        float px = 0.0F;
                        float py = 0.0F;
                        if (i > 0) {
                            float dx = points[i * 2] - points[i * 2 - 2];
                            float dy = points[i * 2 + 1] - points[i * 2 - 1];
                            float len = (float)Math.sqrt(dx * dx + dy * dy);
                            if (len > 1.0E-6F) {
                                px = -dy / len;
                                py = dx / len;
                                sx += px;
                                sy += py;
                            }
                        }

                        if (i < n - 1) {
                            float dx = points[i * 2 + 2] - points[i * 2];
                            float dy = points[i * 2 + 3] - points[i * 2 + 1];
                            float len = (float)Math.sqrt(dx * dx + dy * dy);
                            if (len > 1.0E-6F) {
                                sx += -dy / len;
                                sy += dx / len;
                                if (i == 0) {
                                    px = -dy / len;
                                    py = dx / len;
                                }
                            }
                        }

                        float len = (float)Math.sqrt(sx * sx + sy * sy);
                        if (len < 1.0E-6F) {
                            sx = px;
                            sy = py;
                            len = 1.0F;
                        }

                        sx /= len;
                        sy /= len;
                        float dot = Math.max(0.5F, sx * px + sy * py);
                        nx[i] = sx * half / dot;
                        ny[i] = sy * half / dot;
                    }

                    for (int i = 0; i < n - 1; i++) {
                        float ax = points[i * 2];
                        float ay = points[i * 2 + 1];
                        float bx = points[i * 2 + 2];
                        float by = points[i * 2 + 3];
                        this.quad(ax - nx[i], ay - ny[i], bx - nx[i + 1], by - ny[i + 1], bx + nx[i + 1], by + ny[i + 1], ax + nx[i], ay + ny[i]);
                    }

                    return this;
                }
            }

            public float[] build() {
                return Arrays.copyOf(this.data, this.size);
            }
        }
    }

    public static final class GlyphTint {
        public static final String THEME = "Theme";
        public static final String MANUAL = "Manual";
        private static final float WARM = 0.16666667F;
        private static final float COOL = 0.6666667F;
        private static final float COMPANION_TURN = -0.09F;
        private int primary;
        private int secondary;
        private int highlight;
        private int companion;
        private int dust;
        private int flash;
        private float hue;
        private float saturation;
        private float value;

        public GlyphTint resolve(String mode, int accent, int manualMain, int manualSecond) {
            boolean manual = "Manual".equals(mode);
            this.primary = ColorHelper.fullAlpha(manual ? manualMain : accent);
            this.split(this.primary);
            if (manual) {
                this.secondary = ColorHelper.fullAlpha(manualSecond);
                this.companion = mix(this.primary, this.secondary, 0.5F);
            } else {
                this.secondary = hsv(toward(this.hue, 0.6666667F, 0.025F), this.saturation * 1.05F, this.value * 0.66F);
                this.companion = hsv(this.hue + -0.09F, this.saturation * 0.9F, this.value * 0.94F);
            }

            this.highlight = hsv(toward(this.hue, 0.16666667F, 0.03F), this.saturation * 0.5F, this.value + (1.0F - this.value) * 0.85F);
            this.dust = hsv(toward(this.hue, 0.16666667F, 0.02F), this.saturation * 0.34F, 0.5F + this.value * 0.4F);
            this.flash = mix(this.highlight, -1, 0.6F);
            return this;
        }

        private void split(int rgb) {
            int r = ColorHelper.getRed(rgb);
            int g = ColorHelper.getGreen(rgb);
            int b = ColorHelper.getBlue(rgb);
            int max = Math.max(r, Math.max(g, b));
            int min = Math.min(r, Math.min(g, b));
            float range = max - min;
            this.value = max / 255.0F;
            this.saturation = max == 0 ? 0.0F : range / max;
            if (range == 0.0F) {
                this.hue = 0.0F;
            } else if (max == r) {
                this.hue = MathHelper.fractionalPart((g - b) / range / 6.0F);
            } else if (max == g) {
                this.hue = (2.0F + (b - r) / range) / 6.0F;
            } else {
                this.hue = (4.0F + (r - g) / range) / 6.0F;
            }
        }

        private static float toward(float from, float target, float step) {
            float delta = target - from;
            delta -= MathHelper.floor(delta + 0.5F);
            return Math.abs(delta) <= step ? target : from + Math.copySign(step, delta);
        }

        private static int hsv(float h, float s, float v) {
            float wrapped = MathHelper.fractionalPart(h);
            if (wrapped >= 1.0F) {
                wrapped = 0.0F;
            }

            return MathHelper.hsvToArgb(wrapped, MathHelper.clamp(s, 0.0F, 1.0F), MathHelper.clamp(v, 0.0F, 1.0F), 255);
        }

        public int primary() {
            return this.primary;
        }

        public int secondary() {
            return this.secondary;
        }

        public int highlight() {
            return this.highlight;
        }

        public int companion() {
            return this.companion;
        }

        public int dust() {
            return this.dust;
        }

        public int flash() {
            return this.flash;
        }

        public static int alpha(int rgb, float alpha) {
            float clamped = alpha <= 0.0F ? 0.0F : Math.min(1.0F, alpha);
            return (int)(clamped * 255.0F + 0.5F) << 24 | rgb & 16777215;
        }

        public static int mix(int from, int to, float k) {
            return ColorHelper.lerp(Math.max(0.0F, Math.min(1.0F, k)), from, to);
        }

        public static int lift(int rgb, float amount) {
            return mix(ColorHelper.fullAlpha(rgb), -1, amount);
        }
    }

    public static final class TotemPops {
        private TotemPops() {
        }

        public static void scan(Packet<?> packet, Consumer<LivingEntity> sink) {
            if (packet instanceof EntityStatusS2CPacket event) {
                check(event, sink);
            } else if (packet instanceof BundleS2CPacket bundle) {
                for (Packet<?> inner : bundle.getPackets()) {
                    if (inner instanceof EntityStatusS2CPacket event) {
                        check(event, sink);
                    }
                }
            }
        }

        private static void check(EntityStatusS2CPacket event, Consumer<LivingEntity> sink) {
            if (event.getStatus() == 35) {
                ClientWorld level = MinecraftClient.getInstance().world;
                if (level != null) {
                    if (event.getEntity(level) instanceof LivingEntity living && !living.isRemoved()) {
                        sink.accept(living);
                    }
                }
            }
        }
    }

    /**
     * Starts and flushes the world quads each frame from inside Meteor's 3D render pass, so they share its camera,
     * view and projection and line up with everything else Meteor draws. Subscribed once in ShamaAddon.
     */
    public static final class Frame {
        public static final Frame INSTANCE = new Frame();

        private Frame() {
        }

        @meteordevelopment.orbit.EventHandler(priority = meteordevelopment.orbit.EventPriority.HIGHEST + 100)
        private void onRenderStart(meteordevelopment.meteorclient.events.render.Render3DEvent event) {
            WorldQuads.beginFrame(new Vec3d(event.offsetX, event.offsetY, event.offsetZ));
        }

        @meteordevelopment.orbit.EventHandler(priority = meteordevelopment.orbit.EventPriority.LOWEST - 100)
        private void onRenderEnd(meteordevelopment.meteorclient.events.render.Render3DEvent event) {
            WorldQuads.render(new Matrix4f(RenderSystem.getModelViewStack()), new Matrix4f(meteordevelopment.meteorclient.utils.render.RenderUtils.projection));
        }
    }

    public static final class FoglessLines {
        private static final double NEAR = 0.05;
        private final Vec3d eye;
        private final Vector3fc forward;
        private final double pixelPerDepth;

        private FoglessLines(Vec3d eye, Vector3fc forward, double pixelPerDepth) {
            this.eye = eye;
            this.forward = forward;
            this.pixelPerDepth = pixelPerDepth;
        }

        public static FoglessLines forFrame(float partialTick) {
            Camera camera = MinecraftClient.getInstance().gameRenderer.getCamera();
            return new FoglessLines(camera.getCameraPos(), camera.getHorizontalPlane(), pixelScale(partialTick));
        }

        public static double pixelScale(float partialTick) {
            MinecraftClient mc = MinecraftClient.getInstance();
            Camera camera = mc.gameRenderer.getCamera();
            float fov = ((AccessorFoglessGameRenderer)mc.gameRenderer).shama$getFov(camera, partialTick, true);
            return 2.0 * Math.tan(Math.toRadians(fov) * 0.5) / Math.max(1, mc.getWindow().getFramebufferHeight());
        }

        public static FoglessLines forView(Vec3d eye, Vector3fc forward, double pixelPerDepth) {
            return new FoglessLines(eye, forward, pixelPerDepth);
        }

        public void line(Vec3d from, Vec3d to, int argb, float width) {
            this.line(from.x, from.y, from.z, to.x, to.y, to.z, argb, width);
        }

        public void line(double fromX, double fromY, double fromZ, double toX, double toY, double toZ, int argb, float width) {
            double depthFrom = this.depth(fromX, fromY, fromZ);
            double depthTo = this.depth(toX, toY, toZ);
            if (!(depthFrom < 0.05) || !(depthTo < 0.05)) {
                if (depthFrom < 0.05) {
                    double t = (0.05 - depthFrom) / (depthTo - depthFrom);
                    fromX += (toX - fromX) * t;
                    fromY += (toY - fromY) * t;
                    fromZ += (toZ - fromZ) * t;
                    depthFrom = 0.05;
                } else if (depthTo < 0.05) {
                    double t = (0.05 - depthTo) / (depthFrom - depthTo);
                    toX += (fromX - toX) * t;
                    toY += (fromY - toY) * t;
                    toZ += (fromZ - toZ) * t;
                    depthTo = 0.05;
                }

                double ax = fromX - this.eye.x;
                double ay = fromY - this.eye.y;
                double az = fromZ - this.eye.z;
                double bx = toX - fromX;
                double by = toY - fromY;
                double bz = toZ - fromZ;
                double sx = ay * bz - az * by;
                double sy = az * bx - ax * bz;
                double sz = ax * by - ay * bx;
                double length = Math.sqrt(sx * sx + sy * sy + sz * sz);
                if (!(length < 1.0E-9)) {
                    double scale = width * 0.5 * this.pixelPerDepth / length;
                    double kf = scale * depthFrom;
                    double kt = scale * depthTo;
                    WorldQuads.layer(true)
                        .quad(
                            fromX + sx * kf,
                            fromY + sy * kf,
                            fromZ + sz * kf,
                            toX + sx * kt,
                            toY + sy * kt,
                            toZ + sz * kt,
                            toX - sx * kt,
                            toY - sy * kt,
                            toZ - sz * kt,
                            fromX - sx * kf,
                            fromY - sy * kf,
                            fromZ - sz * kf,
                            argb
                        );
                }
            }
        }

        public void box(Box box, int argb, float width) {
            double x0 = box.minX;
            double y0 = box.minY;
            double z0 = box.minZ;
            double x1 = box.maxX;
            double y1 = box.maxY;
            double z1 = box.maxZ;

            for (double y : new double[]{y0, y1}) {
                this.line(new Vec3d(x0, y, z0), new Vec3d(x1, y, z0), argb, width);
                this.line(new Vec3d(x1, y, z0), new Vec3d(x1, y, z1), argb, width);
                this.line(new Vec3d(x1, y, z1), new Vec3d(x0, y, z1), argb, width);
                this.line(new Vec3d(x0, y, z1), new Vec3d(x0, y, z0), argb, width);
            }

            this.line(new Vec3d(x0, y0, z0), new Vec3d(x0, y1, z0), argb, width);
            this.line(new Vec3d(x1, y0, z0), new Vec3d(x1, y1, z0), argb, width);
            this.line(new Vec3d(x1, y0, z1), new Vec3d(x1, y1, z1), argb, width);
            this.line(new Vec3d(x0, y0, z1), new Vec3d(x0, y1, z1), argb, width);
        }

        private double depth(double x, double y, double z) {
            return (x - this.eye.x) * this.forward.x() + (y - this.eye.y) * this.forward.y() + (z - this.eye.z) * this.forward.z();
        }
    }

    public static final class ChunkOverlay {
        public static final double MARKER_Y = 63.0;
        private static final float EDGE_SHADE = 0.77F;
        private static final float LINE_WIDTH = 1.5F;
        private static final double CORNER_RADIUS = 2.0;
        private static final int ARC_SEGMENTS = 4;
        private static final float GROW_SECONDS = 0.3F;
        private static final float SHRINK_SECONDS = 0.25F;
        private static final float SETTLE_SECONDS = 0.25F;
        private static final float MAX_WAIT_SECONDS = 1.0F;
        private static final float RESET_GAP_SECONDS = 0.5F;
        private final Long2FloatOpenHashMap shown = new Long2FloatOpenHashMap();
        private final LongOpenHashSet pending = new LongOpenHashSet();
        private final LongOpenHashSet done = new LongOpenHashSet();
        private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        private final LongArrayList group = new LongArrayList();
        private long lastNanos;
        private long pendingSince;
        private long lastAdded;
        private static final double[] OUTLINE = new double[40];
        private static int points;

        public void draw(LongSet chunks, int fill, float partialTick) {
            long now = System.nanoTime();
            float dt = this.lastNanos == 0L ? 0.0F : (float)(now - this.lastNanos) / 1.0E9F;
            this.lastNanos = now;
            if (dt > 0.5F) {
                this.shown.clear();
                this.pending.clear();
            }

            this.collect(chunks, now);
            this.step(chunks, dt);
            if (!this.shown.isEmpty()) {
                int edge = ColorHelper.withAlpha(Math.min(255, ColorHelper.getAlpha(fill) * 3 / 2), ColorHelper.scaleRgb(fill, 0.77F));
                FoglessLines lines = FoglessLines.forFrame(partialTick);
                this.done.clear();
                LongIterator keys = this.shown.keySet().iterator();

                while (keys.hasNext()) {
                    long start = keys.nextLong();
                    if (this.done.add(start)) {
                        this.drawGroup(lines, chunks, start, fill, edge);
                    }
                }
            }
        }

        public void drawTiles(LongSet chunks, int fill, int edge, float partialTick) {
            long now = System.nanoTime();
            float dt = this.lastNanos == 0L ? 0.0F : (float)(now - this.lastNanos) / 1.0E9F;
            this.lastNanos = now;
            if (dt > 0.5F) {
                this.shown.clear();
            }

            LongIterator keys = chunks.iterator();

            while (keys.hasNext()) {
                this.shown.putIfAbsent(keys.nextLong(), 0.0F);
            }

            this.step(chunks, dt);
            if (!this.shown.isEmpty()) {
                FoglessLines lines = FoglessLines.forFrame(partialTick);
                ObjectIterator<Entry> entries = this.shown.long2FloatEntrySet().fastIterator();

                while (entries.hasNext()) {
                    Entry entry = (Entry)entries.next();
                    float size = easeOut(entry.getFloatValue());
                    if (!(size <= 0.001F)) {
                        long key = entry.getLongKey();
                        int cx = ChunkPos.getPackedX(key);
                        int cz = ChunkPos.getPackedZ(key);
                        if (!this.settled(chunks, key)) {
                            double half = 8.0 * size;
                            double mx = (cx << 4) + 8.0;
                            double mz = (cz << 4) + 8.0;
                            tile(lines, mx - half, mz - half, mx + half, mz + half, 2.0 * size, true, true, true, true, fade(fill, size), fade(edge, size));
                        } else {
                            double x0 = cx << 4;
                            double z0 = cz << 4;
                            double x1 = x0 + 16.0;
                            double z1 = z0 + 16.0;
                            boolean north = !this.settled(chunks, ChunkPos.toLong(cx, cz - 1));
                            boolean south = !this.settled(chunks, ChunkPos.toLong(cx, cz + 1));
                            boolean west = !this.settled(chunks, ChunkPos.toLong(cx - 1, cz));
                            boolean east = !this.settled(chunks, ChunkPos.toLong(cx + 1, cz));
                            tile(lines, x0, z0, x1, z1, 2.0, north, south, west, east, fill, edge);
                        }
                    }
                }
            }
        }

        private boolean settled(LongSet chunks, long key) {
            return this.shown.get(key) >= 1.0F && chunks.contains(key);
        }

        private void collect(LongSet chunks, long now) {
            LongIterator keys = chunks.iterator();

            while (keys.hasNext()) {
                long key = keys.nextLong();
                if (!this.shown.containsKey(key) && !this.pending.contains(key)) {
                    if (this.pending.isEmpty()) {
                        this.pendingSince = now;
                    }

                    this.pending.add(key);
                    this.lastAdded = now;
                }
            }

            keys = this.pending.iterator();

            while (keys.hasNext()) {
                if (!chunks.contains(keys.nextLong())) {
                    keys.remove();
                }
            }

            if (!this.pending.isEmpty()) {
                if (!((float)(now - this.lastAdded) / 1.0E9F < 0.25F) || !((float)(now - this.pendingSince) / 1.0E9F < 1.0F)) {
                    keys = this.pending.iterator();

                    while (keys.hasNext()) {
                        this.shown.put(keys.nextLong(), 0.0F);
                    }

                    this.pending.clear();
                }
            }
        }

        private void step(LongSet chunks, float dt) {
            ObjectIterator<Entry> entries = this.shown.long2FloatEntrySet().fastIterator();

            while (entries.hasNext()) {
                Entry entry = (Entry)entries.next();
                if (chunks.contains(entry.getLongKey())) {
                    entry.setValue(Math.min(1.0F, entry.getFloatValue() + dt / 0.3F));
                } else {
                    float left = entry.getFloatValue() - dt / 0.25F;
                    if (left <= 0.0F) {
                        entries.remove();
                    } else {
                        entry.setValue(left);
                    }
                }
            }
        }

        private void drawGroup(FoglessLines lines, LongSet chunks, long start, int fill, int edge) {
            float progress = this.shown.get(start);
            boolean present = chunks.contains(start);
            this.group.clear();
            this.queue.enqueue(start);
            double sumX = 0.0;
            double sumZ = 0.0;

            while (!this.queue.isEmpty()) {
                long key = this.queue.dequeueLong();
                this.group.add(key);
                int cx = ChunkPos.getPackedX(key);
                int cz = ChunkPos.getPackedZ(key);
                sumX += (cx << 4) + 8.0;
                sumZ += (cz << 4) + 8.0;
                this.visit(chunks, ChunkPos.toLong(cx, cz - 1), progress, present);
                this.visit(chunks, ChunkPos.toLong(cx, cz + 1), progress, present);
                this.visit(chunks, ChunkPos.toLong(cx - 1, cz), progress, present);
                this.visit(chunks, ChunkPos.toLong(cx + 1, cz), progress, present);
            }

            float size = easeOut(progress);
            if (!(size <= 0.001F)) {
                double mx = sumX / this.group.size();
                double mz = sumZ / this.group.size();
                int groupFill = size >= 1.0F ? fill : fade(fill, size);
                int groupEdge = size >= 1.0F ? edge : fade(edge, size);

                for (int i = 0; i < this.group.size(); i++) {
                    long key = this.group.getLong(i);
                    int cx = ChunkPos.getPackedX(key);
                    int cz = ChunkPos.getPackedZ(key);
                    double x0 = mx + ((cx << 4) - mx) * size;
                    double z0 = mz + ((cz << 4) - mz) * size;
                    double x1 = x0 + 16.0 * size;
                    double z1 = z0 + 16.0 * size;
                    boolean north = !this.joined(chunks, ChunkPos.toLong(cx, cz - 1), progress, present);
                    boolean south = !this.joined(chunks, ChunkPos.toLong(cx, cz + 1), progress, present);
                    boolean west = !this.joined(chunks, ChunkPos.toLong(cx - 1, cz), progress, present);
                    boolean east = !this.joined(chunks, ChunkPos.toLong(cx + 1, cz), progress, present);
                    tile(lines, x0, z0, x1, z1, 2.0 * size, north, south, west, east, groupFill, groupEdge);
                }
            }
        }

        private void visit(LongSet chunks, long key, float progress, boolean present) {
            if (this.joined(chunks, key, progress, present) && this.done.add(key)) {
                this.queue.enqueue(key);
            }
        }

        private boolean joined(LongSet chunks, long key, float progress, boolean present) {
            return this.shown.containsKey(key) && this.shown.get(key) == progress && chunks.contains(key) == present;
        }

        private static void tile(
            FoglessLines lines,
            double x0,
            double z0,
            double x1,
            double z1,
            double radius,
            boolean north,
            boolean south,
            boolean west,
            boolean east,
            int fill,
            int edge
        ) {
            double nw = north && west ? radius : 0.0;
            double ne = north && east ? radius : 0.0;
            double se = south && east ? radius : 0.0;
            double sw = south && west ? radius : 0.0;
            points = 0;
            corner(lines, x0 + nw, z0 + nw, nw, 180.0, edge);
            corner(lines, x1 - ne, z0 + ne, ne, 270.0, edge);
            corner(lines, x1 - se, z1 - se, se, 0.0, edge);
            corner(lines, x0 + sw, z1 - sw, sw, 90.0, edge);
            WorldQuads top = WorldQuads.layer(true);
            double y = 63.0;

            for (int i = 1; i + 1 < points; i++) {
                top.quad(
                    OUTLINE[0],
                    y,
                    OUTLINE[1],
                    OUTLINE[i * 2],
                    y,
                    OUTLINE[i * 2 + 1],
                    OUTLINE[i * 2 + 2],
                    y,
                    OUTLINE[i * 2 + 3],
                    OUTLINE[i * 2 + 2],
                    y,
                    OUTLINE[i * 2 + 3],
                    fill
                );
            }

            if (north) {
                edge(lines, x0 + nw, z0, x1 - ne, z0, edge);
            }

            if (south) {
                edge(lines, x0 + sw, z1, x1 - se, z1, edge);
            }

            if (west) {
                edge(lines, x0, z0 + nw, x0, z1 - sw, edge);
            }

            if (east) {
                edge(lines, x1, z0 + ne, x1, z1 - se, edge);
            }
        }

        private static void corner(FoglessLines lines, double cx, double cz, double radius, double startDegrees, int edge) {
            if (radius <= 0.0) {
                point(cx, cz);
            } else {
                double previousX = 0.0;
                double previousZ = 0.0;

                for (int i = 0; i <= 4; i++) {
                    double angle = Math.toRadians(startDegrees + 90.0 * i / 4.0);
                    double x = cx + Math.cos(angle) * radius;
                    double z = cz + Math.sin(angle) * radius;
                    point(x, z);
                    if (i > 0) {
                        lines.line(previousX, 63.0, previousZ, x, 63.0, z, edge, 1.5F);
                    }

                    previousX = x;
                    previousZ = z;
                }
            }
        }

        private static void point(double x, double z) {
            OUTLINE[points * 2] = x;
            OUTLINE[points * 2 + 1] = z;
            points++;
        }

        private static float easeOut(float t) {
            float inv = 1.0F - t;
            return 1.0F - inv * inv * inv;
        }

        private static int fade(int color, float amount) {
            return ColorHelper.withAlpha(Math.round(ColorHelper.getAlpha(color) * amount), color);
        }

        private static void edge(FoglessLines lines, double ax, double az, double bx, double bz, int color) {
            lines.line(ax, 63.0, az, bx, 63.0, bz, color, 1.5F);
        }
    }

    /**
     * The old client's tracer engine, kept to drawing: a fogless line from where Meteor starts its tracers (the
     * crosshair) to a point in the world. The old client worked the start point out from the view matrices itself;
     * Meteor already does that every frame, so its point is used.
     */
    public static final class TracerEngine {
        private static final float WIDTH = 1.5F;

        private TracerEngine() {
        }

        private static FoglessLines lines() {
            MinecraftClient mc = MinecraftClient.getInstance();
            return FoglessLines.forFrame(mc.getRenderTickCounter().getTickProgress(true));
        }

        private static Vec3d origin() {
            return new Vec3d(meteordevelopment.meteorclient.utils.render.RenderUtils.center.x, meteordevelopment.meteorclient.utils.render.RenderUtils.center.y, meteordevelopment.meteorclient.utils.render.RenderUtils.center.z);
        }

        public static void draw(Vec3d target, int argb) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.player != null && mc.world != null && (mc.currentScreen == null || mc.currentScreen instanceof net.minecraft.client.gui.screen.ChatScreen)) {
                lines().line(origin(), target, argb, WIDTH);
            }
        }

        public static void stem(Vec3d feet, double height, int argb) {
            lines().line(feet, feet.add(0.0, height, 0.0), argb, WIDTH);
        }
    }
}
