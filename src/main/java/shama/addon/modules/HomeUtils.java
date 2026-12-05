package shama.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.render.Camera;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.RegistryKey;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult.Type;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import net.minecraft.world.RaycastContext.FluidHandling;
import net.minecraft.world.RaycastContext.ShapeType;
import shama.addon.util.Bridge.ModuleChat;
import shama.addon.util.Webhook.WebhookConfig;
import shama.addon.util.Webhook.WebhookEmbed;
import shama.addon.util.Webhook.WebhookPayloadBuilder;
import shama.addon.util.Webhook.WebhookService;
import net.minecraft.util.math.BlockPos;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Home Utils++ — merged from the several home-setter variants. Saves named coordinate
 * "homes" and can auto-walk toward the selected one. Homes persist for the session.
 * Coord snapper (from the old client) copies the coordinates you look at or stand on with one key.
 */
public class HomeUtils extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();

    private final Setting<String> homeName = sg.add(new StringSetting.Builder()
        .name("name").description("Name for save/goto/remove.").defaultValue("base").build());

    private final Setting<Boolean> autoWalk = sg.add(new BoolSetting.Builder()
        .name("walk-to-home").description("Hold forward toward the current home until you arrive.").defaultValue(false).build());

    public enum CsTarget {
        Looked_At("Looked At"), Own_Position("Own Position");

        private final String label;

        CsTarget(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }
    public enum CsFormat {
        Spaces("X Y Z"), Commas("X, Y, Z"), Tp_Command("/tp Command");

        private final String label;

        CsFormat(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgCs = settings.createGroup("Coord snapper");
    private final Setting<Boolean> coordSnapper = sgCs.add(new BoolSetting.Builder().name("coord-snapper").description("Copy the coordinates of the block you are looking at, or the one you stand on, to your clipboard with one key, and optionally post them to a Discord webhook.").defaultValue(false).build());
    private final Setting<Keybind> csKey = sgCs.add(new KeybindSetting.Builder().name("snap-key").description("Key that copies the coordinates.").defaultValue(Keybind.none()).visible(coordSnapper::get).action(() -> { if (isActive() && coordSnapper.get()) this.snapper.pressed(); }).build());
    private final Setting<CsTarget> csTarget = sgCs.add(new EnumSetting.Builder<CsTarget>().name("snap-target").description("Looked At copies the block under your crosshair (works with freecam); Own Position copies where you stand.").defaultValue(CsTarget.Looked_At).visible(coordSnapper::get).build());
    private final Setting<Integer> csRange = sgCs.add(new IntSetting.Builder().name("snap-range").description("How far to look for the block you are aiming at.").defaultValue(256).range(16, 512).sliderRange(16, 512).visible(() -> coordSnapper.get() && (csTarget.get() == CsTarget.Looked_At)).build());
    private final Setting<Boolean> csStopAtFluids = sgCs.add(new BoolSetting.Builder().name("snap-stop-at-fluids").description("Stop at water and lava instead of looking through them.").defaultValue(false).visible(() -> coordSnapper.get() && (csTarget.get() == CsTarget.Looked_At)).build());
    private final Setting<CsFormat> csFormat = sgCs.add(new EnumSetting.Builder<CsFormat>().name("snap-format").description("How the coordinates are written: X Y Z, X, Y, Z, or a /tp command.").defaultValue(CsFormat.Spaces).visible(coordSnapper::get).build());
    private final Setting<Boolean> csIncludeDimension = sgCs.add(new BoolSetting.Builder().name("snap-include-dimension").description("Add the dimension (Overworld, Nether, End) to what is copied.").defaultValue(true).visible(coordSnapper::get).build());
    private final Setting<Boolean> csConfirm = sgCs.add(new BoolSetting.Builder().name("snap-confirm").description("Say in chat what was copied.").defaultValue(true).visible(coordSnapper::get).build());
    private final Setting<Boolean> csWebhook = sgCs.add(new BoolSetting.Builder().name("snap-webhook").description("Also post the coordinates to a Discord webhook.").defaultValue(false).visible(coordSnapper::get).build());
    private final Setting<String> csWebhookUrl = sgCs.add(new StringSetting.Builder().name("snap-webhook-url").description("Discord webhook URL to post to.").defaultValue("").visible(() -> coordSnapper.get() && csWebhook.get()).build());

    private final Map<String, BlockPos> homes = new LinkedHashMap<>();
    private BlockPos target;
    private final CoordSnapper snapper = new CoordSnapper();

    public HomeUtils() {
        super(shama.addon.ShamaAddon.PLAYER, "home-utils++", "Save/goto named coordinate homes; optional auto-walk, and a key that copies the coordinates you look at.");
    }

    public void save() { if (mc.player != null) { homes.put(homeName.get(), mc.player.getBlockPos()); shama.addon.util.Chat.info("[Home] saved '%s' at %s", homeName.get(), mc.player.getBlockPos().toShortString()); } }
    public void goHome() { BlockPos p = homes.get(homeName.get()); if (p == null) { shama.addon.util.Chat.warning("[Home] no home '%s'", homeName.get()); return; } target = p; shama.addon.util.Chat.info("[Home] walking to '%s' %s", homeName.get(), p.toShortString()); }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (!autoWalk.get() || target == null || mc.player == null) { if (mc.options != null) mc.options.forwardKey.setPressed(false); return; }
        double dx = target.getX() + 0.5 - mc.player.getX();
        double dz = target.getZ() + 0.5 - mc.player.getZ();
        if (dx * dx + dz * dz < 4) { target = null; mc.options.forwardKey.setPressed(false); shama.addon.util.Chat.info("[Home] arrived."); return; }
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
        mc.player.setYaw(yaw);
        mc.options.forwardKey.setPressed(true);
    }

    @Override public void onDeactivate() { if (mc.options != null) mc.options.forwardKey.setPressed(false); target = null; }
    @Override public String getInfoString() { return homes.size() + " homes"; }

    /** Coord snapper: the old client's coord snapper. One key copies the coordinates of the block you look at (or stand on) to the clipboard, and can post them to a Discord webhook. */
    private final class CoordSnapper {
        private static final String TARGET_LOOKED_AT = "Looked At";
        private static final String TARGET_OWN_POSITION = "Own Position";
        private static final String FORMAT_SPACES = "X Y Z";
        private static final String FORMAT_COMMAS = "X, Y, Z";
        private static final String FORMAT_TP = "/tp Command";
        private static final double STEP_PAST_BLOCK = 0.001;
        private static final String WEBHOOK_TITLE = "\ud83d\udccd Coordinates";
        private static final int WEBHOOK_COLOR = 3438838;
        private static final ExecutorService WEBHOOK_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "Shama-CoordSnapper-Webhook");
            thread.setDaemon(true);
            return thread;
        });











        void pressed() {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.currentScreen == null && mc.player != null && mc.world != null) {
                this.snap(mc, mc.player, mc.world);
            }
        }

        private void snap(MinecraftClient mc, ClientPlayerEntity player, ClientWorld level) {
            BlockPos pos;
            if ((csTarget.get() == CsTarget.Own_Position)) {
                pos = player.getBlockPos();
            } else {
                pos = this.raycast(mc, player, level);
                if (pos == null) {
                    ModuleChat.send(HomeUtils.this, ModuleChat.body().danger("Nothing copied").text(": no loaded block within ").value(csRange.get().intValue()).text(" blocks of your aim")
                    );
                    return;
                }

                if ((csFormat.get() == CsFormat.Tp_Command)) {
                    pos = pos.up();
                }
            }

            String text = this.formatCoords(pos, level.getRegistryKey());
            mc.keyboard.setClipboard(text);
            if (csConfirm.get()) {
                ModuleChat.send(HomeUtils.this, ModuleChat.body().good("Copied").text(" ").value(text));
            }

            if (csWebhook.get()) {
                this.sendWebhook(mc, player, pos, level.getRegistryKey());
            }
        }

        private void sendWebhook(MinecraftClient mc, ClientPlayerEntity player, BlockPos pos, RegistryKey<World> dimension) {
            String url = csWebhookUrl.get().trim();
            if (url.isEmpty()) {
                ModuleChat.send(HomeUtils.this, ModuleChat.body().text("Webhook URL is ").warn("not set"));
            } else if (!WebhookConfig.isValidUrl(url)) {
                ModuleChat.send(HomeUtils.this, ModuleChat.body().text("Webhook URL is ").danger("invalid"));
            } else {
                ServerInfo server = mc.getCurrentServerEntry();
                String serverName = server != null && server.name != null ? server.name : "Singleplayer";
                String description = "**Coordinates:** `"
                    + String.format(Locale.ROOT, "%d %d %d", pos.getX(), pos.getY(), pos.getZ())
                    + "`\n**Dimension:** "
                    + dimensionName(dimension)
                    + "\n**Server:** "
                    + escapeMarkdown(serverName)
                    + "\n**Player:** "
                    + escapeMarkdown(player.getName().getString())
                    + "\n**Time:** <t:"
                    + System.currentTimeMillis() / 1000L
                    + ":R>";
                WebhookPayloadBuilder payload = new WebhookPayloadBuilder()
                    .addEmbed(new WebhookEmbed("\ud83d\udccd Coordinates", description, 3438838, null, null, "Sent by Shama", null));
                WebhookConfig config = new WebhookConfig(url);
                boolean confirmSent = csConfirm.get();
                WEBHOOK_EXECUTOR.execute(() -> {
                    boolean sent;
                    try {
                        sent = WebhookHolder.SERVICE.send(config, payload);
                    } catch (LinkageError | RuntimeException var6x) {
                        sent = false;
                    }

                    if (!sent) {
                        ModuleChat.send(HomeUtils.this, ModuleChat.body().text("Webhook ").danger("failed").text(" (see the log for details)"));
                    } else if (confirmSent) {
                        ModuleChat.send(HomeUtils.this, ModuleChat.body().text("Sent to ").good("webhook"));
                    }
                });
            }
        }

        private static String escapeMarkdown(String text) {
            StringBuilder out = new StringBuilder(text.length() + 8);

            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '\\' || c == '*' || c == '_' || c == '~' || c == '`' || c == '|') {
                    out.append('\\');
                }

                out.append(c);
            }

            return out.toString();
        }

        private BlockPos raycast(MinecraftClient mc, ClientPlayerEntity player, ClientWorld level) {

            Vec3d origin;
            Vec3d direction;
            if (shama.addon.pvp.Pvp.MeleeAttacks.freecamOn()) {
                Camera camera = mc.gameRenderer.getCamera();
                origin = camera.getCameraPos();
                direction = Vec3d.fromPolar(camera.getPitch(), camera.getYaw());
            } else {
                origin = player.getCameraPosVec(1.0F);
                direction = player.getRotationVec(1.0F);
            }

            Vec3d end = origin.add(direction.multiply(csRange.get().floatValue()));
            FluidHandling fluids = csStopAtFluids.get() ? FluidHandling.ANY : FluidHandling.NONE;
            RaycastContext context = new RaycastContext(origin, end, ShapeType.OUTLINE, fluids, player);
            BlockPos viewBlock = BlockPos.ofFloored(origin);
            if (startsInside(context, level, viewBlock, origin)) {
                Optional<Vec3d> exit = new Box(viewBlock).raycast(end, origin);
                if (exit.isEmpty()) {
                    return null;
                }

                Vec3d start = exit.get().add(direction.multiply(0.001));
                context = new RaycastContext(start, end, ShapeType.OUTLINE, fluids, player);
            }

            BlockHitResult hit = level.raycast(context);
            return hit.getType() == Type.BLOCK ? hit.getBlockPos() : null;
        }

        private static boolean startsInside(RaycastContext context, ClientWorld level, BlockPos pos, Vec3d point) {
            return contains(context.getBlockShape(level.getBlockState(pos), level, pos), pos, point)
                || contains(context.getFluidShape(level.getFluidState(pos), level, pos), pos, point);
        }

        private static boolean contains(VoxelShape shape, BlockPos pos, Vec3d point) {
            for (Box box : shape.getBoundingBoxes()) {
                if (box.offset(pos).contains(point)) {
                    return true;
                }
            }

            return false;
        }

        private String formatCoords(BlockPos pos, RegistryKey<World> dimension) {
            int x = pos.getX();
            int y = pos.getY();
            int z = pos.getZ();
            boolean withDimension = csIncludeDimension.get();
            String var7 = csFormat.get().toString();

            return switch (var7) {
                case "/tp Command" -> withDimension
                    ? String.format(Locale.ROOT, "/execute in %s run tp @s %d %d %d", dimension.getValue(), x, y, z)
                    : String.format(Locale.ROOT, "/tp %d %d %d", x, y, z);
                case "X, Y, Z" -> String.format(Locale.ROOT, "%d, %d, %d", x, y, z) + dimensionSuffix(dimension, withDimension);
                default -> String.format(Locale.ROOT, "%d %d %d", x, y, z) + dimensionSuffix(dimension, withDimension);
            };
        }

        private static String dimensionSuffix(RegistryKey<World> dimension, boolean enabled) {
            return enabled ? " (" + dimensionName(dimension) + ")" : "";
        }

        private static String dimensionName(RegistryKey<World> dimension) {
            if (World.OVERWORLD.equals(dimension)) {
                return "Overworld";
            } else if (World.NETHER.equals(dimension)) {
                return "Nether";
            } else {
                return World.END.equals(dimension) ? "End" : dimension.getValue().toString();
            }
        }
        private static final class WebhookHolder {
            static final WebhookService SERVICE = new WebhookService();
        }
    }
}
