package shama.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.AutoReconnect;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.toast.SystemToast.Type;
import net.minecraft.client.toast.SystemToast;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.network.ClientConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import shama.addon.util.Bridge.ModuleChat;
import shama.addon.util.Webhook.WebhookConfig;
import shama.addon.util.Webhook.WebhookEmbed;
import shama.addon.util.Webhook.WebhookPayloadBuilder;
import shama.addon.util.Webhook.WebhookService;

/**
 * Player Detector — alerts the moment another player is rendered near you (the server sends
 * their entity, which is what "someone is loading you" looks like client-side). Fires a title
 * popup, a sound, and a chat line, and re-alerts if they leave your range and come back. A
 * name whitelist keeps friends from tripping it. Note: a truly vanished player that the server
 * hides from your client entirely can't be seen by anything — this catches everyone the server
 * actually renders to you, spectators included where the server sends them.
 */
public class PlayerDetector extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();

        private final Setting<Integer> alertCooldown = sg.add(new IntSetting.Builder()
        .name("alert-cooldown")
        .description("Don't alert on the same player again for this many seconds. Without it, somebody walking in and out of range — or an entity flickering as you cross a chunk boundary — sets off a fresh alert every time.")
        .defaultValue(30).min(0).max(600).sliderRange(0, 120).build());
    private final Setting<Boolean> realPlayersOnly = sg.add(new BoolSetting.Builder()
        .name("real-players-only")
        .description("Only count entities that also appear in the server's player list. NPCs, shop holograms and other fake players look identical to real ones in the world, and they are the usual reason this module cries wolf.")
        .defaultValue(true).build());

private final Setting<Double> range = sg.add(new DoubleSetting.Builder()
        .name("range").description("Alert when a player is within this many blocks.").defaultValue(128).min(4).sliderRange(16, 256).build());
    private final Setting<List<String>> whitelist = sg.add(new StringListSetting.Builder()
        .name("whitelist").description("Player names to ignore (case-insensitive).").defaultValue(List.of()).build());

    private final Setting<Boolean> popup = sg.add(new BoolSetting.Builder().name("popup").description("Show an on-screen title popup.").defaultValue(true).build());
    private final Setting<Boolean> chat = sg.add(new BoolSetting.Builder().name("chat").description("Send a chat message.").defaultValue(true).build());
    private final Setting<Double> soundVolume = sg.add(new DoubleSetting.Builder().name("volume").description("How loud the alert sound is (0.1 = quiet, 1.0 = full).").defaultValue(1.0).min(0.1).max(1.0).sliderRange(0.1,1.0).build());
    private final Setting<Boolean> highlightChunks = sg.add(new BoolSetting.Builder().name("highlight-chunks").description("Box the chunk each nearby player is standing in.").defaultValue(false).build());
    private final Setting<Boolean> fillChunk = sg.add(new BoolSetting.Builder().name("fill-chunk").description("Fill the player's chunk box instead of just outlining it.").defaultValue(true).visible(highlightChunks::get).build());
    private final Setting<SettingColor> chunkColor = sg.add(new ColorSetting.Builder().name("chunk-color").description("Colour of the player's chunk box.").defaultValue(new SettingColor(255, 60, 60, 180)).visible(highlightChunks::get).build());
    private final Setting<Boolean> sound = sg.add(new BoolSetting.Builder().name("sound").description("Play an alert sound.").defaultValue(true).build());

    public enum PdNotificationMode {
        Chat("Chat"), Toast("Toast"), Both("Both");

        private final String label;

        PdNotificationMode(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgPd = settings.createGroup("Detection actions");
    private final Setting<Boolean> detectionActions = sgPd.add(new BoolSetting.Builder().name("detection-actions").description("Act the moment the set of other players in your world changes (anyone the server sends you, at any distance): chat or toast, switch modules, panic pay, Discord webhook, disconnect.").defaultValue(false).build());
    private final Setting<String> pdModulesToToggle = sgPd.add(new StringSetting.Builder().name("modules-to-toggle").description("Modules to switch on or off when a player shows up, separated by commas (module names as Meteor shows them).").defaultValue("").visible(detectionActions::get).build());
    private final Setting<Boolean> pdEnableDisconnect = sgPd.add(new BoolSetting.Builder().name("disconnect").description("Leave the server half a second after a player shows up.").defaultValue(true).visible(detectionActions::get).build());
    private final Setting<PdNotificationMode> pdNotificationMode = sgPd.add(new EnumSetting.Builder<PdNotificationMode>().name("notification-mode").description("Tell you in chat, with a toast, or both.").defaultValue(PdNotificationMode.Both).visible(detectionActions::get).build());
    private final Setting<Boolean> pdToggleOnPlayer = sgPd.add(new BoolSetting.Builder().name("toggle-on-detect").description("Turn player-detector++ off after the first detection.").defaultValue(true).visible(detectionActions::get).build());
    private final Setting<String> pdUserWhitelist = sgPd.add(new StringSetting.Builder().name("user-whitelist").description("Names that never count, separated by commas.").defaultValue("").visible(detectionActions::get).build());
    private final Setting<Boolean> pdEnableWebhook = sgPd.add(new BoolSetting.Builder().name("webhook").description("Post an alert to a Discord webhook when a player shows up.").defaultValue(false).visible(detectionActions::get).build());
    private final Setting<String> pdWebhookUrl = sgPd.add(new StringSetting.Builder().name("webhook-url").description("The Discord webhook URL to post to.").defaultValue("").visible(() -> detectionActions.get() && pdEnableWebhook.get()).build());
    private final Setting<Boolean> pdSelfPing = sgPd.add(new BoolSetting.Builder().name("self-ping").description("Mention you in the webhook post.").defaultValue(false).visible(() -> detectionActions.get() && pdEnableWebhook.get()).build());
    private final Setting<String> pdDiscordId = sgPd.add(new StringSetting.Builder().name("discord-id").description("Your Discord user ID, for the mention.").defaultValue("").visible(() -> detectionActions.get() && pdEnableWebhook.get() && pdSelfPing.get()).build());
    private final Setting<Boolean> pdEnablePanicPay = sgPd.add(new BoolSetting.Builder().name("enable-panic-pay").description("Pay a set amount to a set player the moment someone shows up.").defaultValue(false).visible(detectionActions::get).build());
    private final Setting<String> pdPanicPayTarget = sgPd.add(new StringSetting.Builder().name("target-player").description("Who panic pay pays.").defaultValue("").visible(() -> detectionActions.get() && pdEnablePanicPay.get()).build());
    private final Setting<String> pdPanicPayAmount = sgPd.add(new StringSetting.Builder().name("amount").description("How much panic pay sends.").defaultValue("").visible(() -> detectionActions.get() && pdEnablePanicPay.get()).build());

    private final Set<UUID> seen = new HashSet<>();

    public PlayerDetector() { super(shama.addon.ShamaAddon.HUNT, "player-detector++", "Popup / sound / chat when another player renders near you, plus detection actions: switch modules, panic pay, Discord webhook or disconnect when anyone appears in your world."); }

    @Override public void onActivate() { seen.clear(); actionsWereOn = false; }
    @Override public void onDeactivate() { seen.clear(); lastAlert.clear(); if (actionsWereOn) actions.onDisable(); actionsWereOn = false; }

    private final java.util.Map<UUID, Long> lastAlert = new java.util.HashMap<>();

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.world == null || mc.player == null) return;

        Set<UUID> current = new HashSet<>();
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player || !p.isAlive()) continue;
            double dist = mc.player.distanceTo(p);
            if (dist > range.get()) continue;
            String name = p.getName().getString();
            if (isWhitelisted(name)) continue;
            // Fake players (NPCs, holograms) are in the world but never in the server's player list
            if (realPlayersOnly.get() && mc.getNetworkHandler() != null
                && mc.getNetworkHandler().getPlayerListEntry(p.getUuid()) == null) continue;
            current.add(p.getUuid());
            if (!seen.contains(p.getUuid())) {
                long now = System.currentTimeMillis();
                Long last = lastAlert.get(p.getUuid());
                if (last == null || now - last >= alertCooldown.get() * 1000L) {
                    lastAlert.put(p.getUuid(), now);
                    alert(name, dist);
                }
            }
        }
        seen.clear();
        seen.addAll(current);
    }

    private boolean isWhitelisted(String name) {
        for (String w : whitelist.get()) if (w.equalsIgnoreCase(name)) return true;
        return false;
    }

    private void alert(String name, double dist) {
        if (chat.get()) shama.addon.util.Chat.warning("[PlayerDetector] %s within %.0f blocks", name, dist);
        if (popup.get() && mc.inGameHud != null) {
            mc.inGameHud.setTitleTicks(2, 30, 8);
            mc.inGameHud.setTitle(Text.literal("Player Nearby").formatted(Formatting.RED));
            mc.inGameHud.setSubtitle(Text.literal(name + " (" + (int) dist + "m)").formatted(Formatting.YELLOW));
        }
        if (sound.get() && mc.getSoundManager() != null) {
            try {
                if (mc.player != null) mc.world.playSound(mc.player, mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                    net.minecraft.sound.SoundEvents.BLOCK_NOTE_BLOCK_PLING, net.minecraft.sound.SoundCategory.PLAYERS, soundVolume.get().floatValue(), 1.2f);
            } catch (Throwable ignored) {}
        }
    }

    @Override public String getInfoString() { return seen.isEmpty() ? null : seen.size() + " near"; }

    @EventHandler
    private void onRenderChunks(Render3DEvent event) {
        if (!highlightChunks.get() || mc.world == null || mc.player == null) return;
        var col = chunkColor.get();
        double bY = mc.world.getBottomY(), tY = mc.world.getTopYInclusive() + 1;
        for (var pl : mc.world.getPlayers()) {
            if (pl == mc.player) continue;
            if (pl.distanceTo(mc.player) > range.get()) continue;
            var cp = pl.getChunkPos();
            double x0 = cp.getStartX(), z0 = cp.getStartZ();
            event.renderer.box(x0, bY, z0, x0 + 16, tY, z0 + 16,
                new Color(col.r, col.g, col.b, fillChunk.get() ? 40 : 0), col, ShapeMode.Both, 0);
        }
    }

    // ------------------------------------------------------------------ detection actions

    private final DetectionActions actions = new DetectionActions();
    private boolean actionsWereOn;

    @EventHandler
    private void onActionsTick(TickEvent.Post event) {
        boolean on = detectionActions.get();
        if (on && !actionsWereOn) actions.onEnable();
        else if (!on && actionsWereOn) actions.onDisable();
        actionsWereOn = on;
        if (on) actions.onTick();
    }

    /** Detection actions: whenever the set of other players in your world changes, tell you, then optionally switch modules, pay out, post to Discord, disconnect, or turn itself off. */
    private final class DetectionActions {
        private static final Logger LOGGER = LoggerFactory.getLogger("Shama");
        private static final Set<String> PERMANENT_WHITELIST = Set.of("freecamera");
        private static final long DISCONNECT_DELAY_MS = 500L;
        private static final String WEBHOOK_TITLE = "\ud83d\udea8 Player Detection Alert";
        private static final int WEBHOOK_COLOR = 15158332;
        private static final Type TOAST_ID = new Type();
        private static final ExecutorService WEBHOOK_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "Shama-PlayerDetection-Webhook");
            thread.setDaemon(true);
            return thread;
        });












        private final Set<String> detectedPlayers = new HashSet<>();
        private ClientWorld lastLevel;
        private String whitelistRaw;
        private Set<String> whitelist = Set.of();


            void onEnable() {
            this.detectedPlayers.clear();
            this.lastLevel = null;
        }

            void onDisable() {
            this.detectedPlayers.clear();
            this.lastLevel = null;
        }

        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity self = mc.player;
            ClientWorld level = mc.world;
            if (self != null && level != null) {
                if (level != this.lastLevel) {
                    this.detectedPlayers.clear();
                    this.lastLevel = level;
                }

                String selfName = self.getGameProfile().name();
                UUID selfId = self.getUuid();
                Set<String> ignored = this.whitelist();
                Set<String> current = null;

                for (AbstractClientPlayerEntity player : level.getPlayers()) {
                    if (player != self && !selfId.equals(player.getUuid())) {
                        String name = player.getGameProfile().name();
                        if (name != null && !name.equals(selfName)) {
                            String key = name.toLowerCase(Locale.ROOT);
                            if (!PERMANENT_WHITELIST.contains(key) && !ignored.contains(key)) {
                                if (current == null) {
                                    current = new LinkedHashSet<>();
                                }

                                current.add(name);
                            }
                        }
                    }
                }

                if (current == null) {
                    this.detectedPlayers.clear();
                } else if (!current.equals(this.detectedPlayers)) {
                    this.detectedPlayers.clear();
                    this.detectedPlayers.addAll(current);
                    this.handlePlayerDetection(current);
                }
            } else {
                this.detectedPlayers.clear();
                this.lastLevel = null;
            }
        }

        private void handlePlayerDetection(Set<String> players) {
            MinecraftClient mc = MinecraftClient.getInstance();
            String var3 = pdNotificationMode.get().toString();
            switch (var3) {
                case "Chat":
                    this.announceDetection(players);
                    break;
                case "Toast":
                    this.showToast(mc);
                    break;
                default:
                    this.announceDetection(players);
                    this.showToast(mc);
            }

            for (Module module : this.resolveModulesToToggle()) {
                module.toggle();
            }

            if (pdEnablePanicPay.get()) {
                this.panicPay(mc);
            }

            if (pdEnableWebhook.get()) {
                this.sendWebhookNotification(mc, players);
            }

            if (pdToggleOnPlayer.get()) {
                detectionActions.set(false);
            }

            if (pdEnableDisconnect.get()) {
                this.scheduleDisconnect(mc, players);
            }
        }

        private void announceDetection(Set<String> players) {
            ModuleChat.send(PlayerDetector.this, names(ModuleChat.body().danger(players.size() == 1 ? "Player detected" : "Players detected").text(": "), players));
        }

        private static ModuleChat.Body names(ModuleChat.Body body, Collection<String> players) {
            boolean first = true;

            for (String player : players) {
                if (!first) {
                    body.text(", ");
                }

                body.name(player);
                first = false;
            }

            return body;
        }

        private void showToast(MinecraftClient mc) {
            SystemToast.show(mc.getToastManager(), TOAST_ID, Text.literal(PlayerDetector.this.name), Text.literal("Player Detected!"));
        }

        private List<Module> resolveModulesToToggle() {
            String raw = pdModulesToToggle.get();
            if (raw.isBlank()) {
                return List.of();
            } else {
                Set<Module> resolved = new LinkedHashSet<>();

                for (String entry : raw.split(",")) {
                    String key = entry.trim();
                    if (!key.isEmpty()) {
                        for (Module module : Modules.get().getAll()) {
                            if (module.name.equalsIgnoreCase(key) || module.title.equalsIgnoreCase(key)) {
                                if (module != PlayerDetector.this) {
                                    resolved.add(module);
                                }
                                break;
                            }
                        }
                    }
                }

                return new ArrayList<>(resolved);
            }
        }

        private Set<String> whitelist() {
            String raw = pdUserWhitelist.get();
            if (!raw.equals(this.whitelistRaw)) {
                Set<String> parsed = new HashSet<>();

                for (String entry : raw.split(",")) {
                    String name = entry.trim();
                    if (!name.isEmpty()) {
                        parsed.add(name.toLowerCase(Locale.ROOT));
                    }
                }

                this.whitelist = parsed;
                this.whitelistRaw = raw;
            }

            return this.whitelist;
        }

        private void panicPay(MinecraftClient mc) {
            String target = pdPanicPayTarget.get().trim();
            String amount = pdPanicPayAmount.get().trim();
            if (target.isEmpty()) {
                ModuleChat.send(PlayerDetector.this, ModuleChat.body().text("Panic pay target is ").warn("not set"));
            } else if (amount.isEmpty()) {
                ModuleChat.send(PlayerDetector.this, ModuleChat.body().text("Panic pay amount is ").warn("not set"));
            } else {
                ClientPlayNetworkHandler connection = mc.getNetworkHandler();
                if (connection != null) {
                    String command = String.format("/pay %s %s", target, amount);
                    if (mc.inGameHud != null) {
                        mc.inGameHud.getChatHud().addToMessageHistory(command);
                    }

                    connection.sendChatCommand(command.substring(1));
                    ModuleChat.send(PlayerDetector.this, ModuleChat.body().text("Panic pay ").good("sent").text(": ").value(amount).text(" to ").name(target));
                }
            }
        }

        private void sendWebhookNotification(MinecraftClient mc, Set<String> players) {
            String url = pdWebhookUrl.get().trim();
            if (url.isEmpty()) {
                ModuleChat.send(PlayerDetector.this, ModuleChat.body().text("Webhook URL is ").warn("not set"));
            } else if (!isValidWebhookUrl(url)) {
                ModuleChat.send(PlayerDetector.this, ModuleChat.body().text("Webhook URL is ").danger("invalid"));
            } else {
                ServerInfo server = mc.getCurrentServerEntry();
                String serverName = server != null && server.name != null ? server.name : "Unknown Server";
                String id = pdDiscordId.get().trim();
                String ping = pdSelfPing.get() && !id.isEmpty() ? "<@" + id + ">" : "";
                String target = pdPanicPayTarget.get().trim();
                String amount = pdPanicPayAmount.get().trim();
                long unixSeconds = System.currentTimeMillis() / 1000L;
                StringBuilder description = new StringBuilder("Player(s) detected on server!\n\n")
                    .append("**Players:** ")
                    .append(escapeMarkdown(String.join(", ", players)))
                    .append('\n')
                    .append("**Server:** ")
                    .append(escapeMarkdown(serverName))
                    .append('\n')
                    .append("**Time:** <t:")
                    .append(unixSeconds)
                    .append(":R>");
                if (pdEnablePanicPay.get() && !target.isEmpty() && !amount.isEmpty()) {
                    description.append("\n**Panic Pay:** Activated - Target: ").append(escapeMarkdown(target)).append(", Amount: ").append(escapeMarkdown(amount));
                }

                WebhookPayloadBuilder payload = new WebhookPayloadBuilder()
                    .content(ping)
                    .addEmbed(new WebhookEmbed("\ud83d\udea8 Player Detection Alert", description.toString(), 15158332, null, null, "Sent by Shama", null));
                WebhookConfig config = new WebhookConfig(url);
                WEBHOOK_EXECUTOR.execute(
                    () -> {
                        boolean sent;
                        try {
                            sent = DetectionActions.WebhookHolder.SERVICE.send(config, payload);
                        } catch (LinkageError | RuntimeException var5x) {
                            LOGGER.warn("[Shama] Player Detection webhook failed ({})", var5x.getClass().getSimpleName());
                            sent = false;
                        }

                        ModuleChat.send(PlayerDetector.this,
                            sent
                                ? ModuleChat.body().text("Webhook notification ").good("sent")
                                : ModuleChat.body().text("Webhook notification ").danger("failed").text(" (see the log for details)")
                        );
                    }
                );
            }
        }

        private static boolean isValidWebhookUrl(String url) {
            try {
                URI uri = new URI(url);
                String scheme = uri.getScheme();
                return uri.getHost() != null && ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme));
            } catch (URISyntaxException var3) {
                return false;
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

        private void scheduleDisconnect(MinecraftClient mc, Set<String> players) {
            ClientPlayNetworkHandler listener = mc.getNetworkHandler();
            if (listener != null) {
                ClientConnection session = listener.getConnection();
                CompletableFuture.delayedExecutor(500L, TimeUnit.MILLISECONDS, mc).execute(() -> this.disconnectFromServer(mc, session, players));
            }
        }

        private void disconnectFromServer(MinecraftClient mc, ClientConnection session, Set<String> players) {
            ClientPlayNetworkHandler listener = mc.getNetworkHandler();
            if (mc.world != null && listener != null && listener.getConnection() == session && session.isOpen()) {
                AutoReconnect reconnect = Modules.get().get(AutoReconnect.class);
                if (reconnect != null && reconnect.isActive()) reconnect.toggle();
                session.disconnect(Text.literal("Player(s) detected: " + String.join(", ", players)));
                ModuleChat.send(PlayerDetector.this,
                    names(
                            ModuleChat.body()
                                .danger("Disconnected")
                                .text(" from the server (")
                                .text(players.size() == 1 ? "player" : "players")
                                .text(" detected: "),
                            players
                        )
                        .text(")")
                );
            }
        }
        private static final class WebhookHolder {
            static final WebhookService SERVICE = new WebhookService();
        }
    }
}
