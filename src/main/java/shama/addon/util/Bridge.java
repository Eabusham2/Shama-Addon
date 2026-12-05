package shama.addon.util;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.ColorHelper;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.Window;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;

/**
 * Small adapters between the ported fight code and Meteor: keys are plain GLFW codes, with mouse buttons
 * stored as 1000 + button, and -1 for unbound.
 */
public final class Bridge {
    private Bridge() {}

    /** A Meteor keybind as a single code: the GLFW key, 1000 + the mouse button, or -1 when unbound. */
    public static int keyCode(Keybind keybind) {
        if (keybind == null || !keybind.isSet()) return -1;
        return keybind.isKey() ? keybind.getValue() : 1000 + keybind.getValue();
    }

    public static boolean isBindable(int key) {
        return key >= 0;
    }

    public static boolean isKeyDown(Window window, int key) {
        return key >= 0 && key < 1000 && InputUtil.isKeyPressed(window, key);
    }

    /**
     * Packets seen on the network thread, handed to the client thread at the start of the next tick, the way the
     * old client delivered them to its fight code.
     */
    public static final class Inbox {
        private final java.util.concurrent.ConcurrentLinkedQueue<net.minecraft.network.packet.Packet<?>> queue = new java.util.concurrent.ConcurrentLinkedQueue<>();

        public void offer(net.minecraft.network.packet.Packet<?> packet) {
            queue.offer(packet);
        }

        public void drain(java.util.function.Consumer<net.minecraft.network.packet.Packet<?>> handler) {
            net.minecraft.network.packet.Packet<?> packet;
            while ((packet = queue.poll()) != null) handler.accept(packet);
        }

        public void clear() {
            queue.clear();
        }
    }

    /** Chat lines from a module: "[Shama] module-name : message", with coloured names, values and warnings. */
    public static final class ModuleChat {
        private static final String HEADER = "Shama";
        private static final int ACCENT = 0x07FFDC;

        private ModuleChat() {
        }

        public static ModuleChat.Body body() {
            return new ModuleChat.Body();
        }

        /** Sent only while the module's chat feedback is on. */
        public static void send(Module module, Text body) {
            onClientThread(() -> {
                if (module.chatFeedback) {
                    addLine(module.name, body);
                }
            });
        }

        public static void send(Module module, ModuleChat.Body body) {
            send(module, body.build());
        }

        public static void send(Module module, String text) {
            send(module, Text.literal(text));
        }

        public static void actionBar(Module module, ModuleChat.Body body) {
            Text built = body.build();
            onClientThread(() -> {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (module.chatFeedback && mc.inGameHud != null) {
                    mc.inGameHud.setOverlayMessage(line(module.name, built), false);
                }
            });
        }

        public static void sendAs(String name, ModuleChat.Body body) {
            Text built = body.build();
            onClientThread(() -> addLine(name, built));
        }

        public static void sendAlways(Module module, ModuleChat.Body body) {
            Text built = body.build();
            onClientThread(() -> addLine(module.name, built));
        }

        public static void actionBarAlways(Module module, ModuleChat.Body body) {
            Text built = body.build();
            onClientThread(() -> {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc.inGameHud != null) {
                    mc.inGameHud.setOverlayMessage(line(module.name, built), false);
                }
            });
        }

        private static void addLine(String name, Text body) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.inGameHud != null) {
                mc.inGameHud.getChatHud().addMessage(line(name, body));
            }
        }

        private static MutableText line(String name, Text body) {
            return Text.empty()
                .append(Text.literal("[").withColor(5592405))
                .append(Text.literal(HEADER).withColor(ACCENT))
                .append(Text.literal("] ").withColor(5592405))
                .append(Text.literal(name).withColor(16777215))
                .append(Text.literal(" : ").withColor(5592405))
                .append(Text.empty().withColor(11184810).append(body));
        }

        private static void onClientThread(Runnable task) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.isOnThread()) {
                task.run();
            } else {
                mc.execute(task);
            }
        }

        public static final class Body {
            private final MutableText root = Text.empty().withColor(11184810);

            private Body() {
            }

            public ModuleChat.Body text(String text) {
                this.root.append(Text.literal(text));
                return this;
            }

            public ModuleChat.Body name(String name) {
                return this.part(name, 16777215);
            }

            public ModuleChat.Body danger(String text) {
                return this.part(text, 16733525);
            }

            public ModuleChat.Body good(String text) {
                return this.part(text, 5635925);
            }

            public ModuleChat.Body warn(String text) {
                return this.part(text, 16755200);
            }

            public ModuleChat.Body value(Object value) {
                return this.part(String.valueOf(value), 5636095);
            }

            public ModuleChat.Body coords(int x, int y, int z) {
                return this.part(x + ", " + y + ", " + z, 5636095);
            }

            public ModuleChat.Body append(Text component) {
                this.root.append(component);
                return this;
            }

            public Text build() {
                return this.root.copy();
            }

            private ModuleChat.Body part(String text, int rgb) {
                this.root.append(Text.literal(text).withColor(rgb));
                return this;
            }
        }
    }

    /** The Meteor GUI accent colour as ARGB, used where the old client followed its own theme accent. */
    public static int accentArgb() {
        if (meteordevelopment.meteorclient.gui.GuiThemes.get() instanceof meteordevelopment.meteorclient.gui.themes.meteor.MeteorGuiTheme theme) {
            return theme.accentColor.get().getPacked() | 0xFF000000;
        }
        return 0xFF3584F6;
    }

    /** A big fading title and subtitle in the middle of the screen, from the old client. */
    public static final class ScreenText {
        private static final float IN = 0.4F;
        private static final float OUT = 0.8F;
        private final int rgb;
        private final float stay;
        private Text title;
        private Text subtitle;
        private long start;

        public ScreenText(int rgb, float staySeconds) {
            this.rgb = rgb & 16777215;
            this.stay = staySeconds;
        }

        public void show(String line, String below) {
            this.title = Text.literal(line);
            this.subtitle = Text.literal(below);
            this.start = 0L;
        }

        public void render(DrawContext g) {
            if (this.title != null) {
                MinecraftClient mc = MinecraftClient.getInstance();
                long now = System.nanoTime();
                if (this.start == 0L) {
                    if (mc.currentScreen != null || mc.world == null) {
                        return;
                    }

                    this.start = now;
                }

                float t = (float)(now - this.start) / 1.0E9F;
                if (t >= 0.4F + this.stay + 0.8F) {
                    this.title = null;
                } else {
                    float fade = t < 0.4F ? t / 0.4F : Math.min(1.0F, (0.4F + this.stay + 0.8F - t) / 0.8F);
                    int alpha = Math.round(fade * 255.0F);
                    if (alpha > 8) {
                        TextRenderer font = mc.textRenderer;
                        int color = ColorHelper.withAlpha(alpha, this.rgb);
                        g.getMatrices().pushMatrix();
                        g.getMatrices().translate(g.getScaledWindowWidth() / 2.0F, g.getScaledWindowHeight() / 2.0F - 30.0F);
                        g.getMatrices().scale(3.0F, 3.0F);
                        g.drawText(font, this.title, -font.getWidth(this.title) / 2, -9 / 2, color, true);
                        g.getMatrices().popMatrix();
                        g.getMatrices().pushMatrix();
                        g.getMatrices().translate(g.getScaledWindowWidth() / 2.0F, g.getScaledWindowHeight() / 2.0F);
                        g.getMatrices().scale(1.5F, 1.5F);
                        g.drawText(font, this.subtitle, -font.getWidth(this.subtitle) / 2, -9 / 2, color, true);
                        g.getMatrices().popMatrix();
                    }
                }
            }
        }
    }
}
