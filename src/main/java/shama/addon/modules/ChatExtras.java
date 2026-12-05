package shama.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import shama.addon.donut.Donut.ServerText;
import shama.addon.donut.Donut.TeleportConfirm;
import shama.addon.util.Bridge.ModuleChat;
import net.minecraft.entity.player.PlayerEntity;

/**
 * Chat Extras++ — merged Spam / MessageAura. spam repeats a message on an interval;
 * message-aura sends a line when a player comes within range (cooldown-gated).
 * tp-macro is the old client's tp macro: /tpa or /tpahere to one player on a timer.
 */
public class ChatExtras extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Boolean> spam = sg.add(new BoolSetting.Builder().name("repeat-message").description("Repeat a chat message automatically.").defaultValue(false).build());
    private final Setting<String> spamMsg = sg.add(new StringSetting.Builder().name("spam-message").description("The message to repeat.").defaultValue("shama on top").visible(spam::get).build());
    private final Setting<Integer> spamDelay = sg.add(new IntSetting.Builder().name("spam-delay").description("Ticks between spam messages.").defaultValue(200).min(20).sliderRange(20, 600).visible(spam::get).build());
    private final Setting<Boolean> aura = sg.add(new BoolSetting.Builder().name("message-aura").description("Send a message when a player comes near.").defaultValue(false).build());
    private final Setting<String> auraMsg = sg.add(new StringSetting.Builder().name("aura-message").description("The message the aura sends.").defaultValue("caught in 4k").visible(aura::get).build());
    private final Setting<Double> auraRange = sg.add(new DoubleSetting.Builder().name("aura-range").description("How far the message-aura reaches (blocks).").defaultValue(6).min(1).sliderRange(2, 16).visible(aura::get).build());

    public enum TmCommand {
        tpa("tpa"), tpahere("tpahere");

        private final String label;

        TmCommand(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgTm = settings.createGroup("Tp macro");
    private final Setting<Boolean> tpMacro = sgTm.add(new BoolSetting.Builder().name("tp-macro").description("Send /tpa or /tpahere to one player on a timer, waiting out the server's command cooldown and clicking through the DonutSMP confirm menu.").defaultValue(false).onChanged(v -> { if (isActive()) { if (v) this.tp.onEnable(); else this.tp.onDisable(); } }).build());
    private final Setting<TmCommand> tmCommand = sgTm.add(new EnumSetting.Builder<TmCommand>().name("tp-macro-command").description("Send /tpa (you go to them) or /tpahere (they come to you).").defaultValue(TmCommand.tpa).visible(tpMacro::get).build());
    private final Setting<String> tmTarget = sgTm.add(new StringSetting.Builder().name("tp-macro-player").description("Name of the player to send requests to.").defaultValue("").visible(tpMacro::get).build());
    private final Setting<Double> tmInterval = sgTm.add(new DoubleSetting.Builder().name("tp-macro-interval").description("Seconds between requests.").defaultValue(1).range(0.25, 60).sliderRange(0.25, 60).decimalPlaces(2).visible(tpMacro::get).build());

    private int timer, auraCd;
    private final TpMacro tp = new TpMacro();

    public ChatExtras() { super(shama.addon.ShamaAddon.MISC, "chat-extras++", "Chat spam + proximity message-aura, and a /tpa or /tpahere macro."); }

    @Override
    public void onActivate() {
        if (tpMacro.get()) tp.onEnable();
    }

    @Override
    public void onDeactivate() {
        if (tpMacro.get()) tp.onDisable();
    }

    @EventHandler
    private void onTpMacroTick(TickEvent.Pre event) {
        if (tpMacro.get()) tp.onTick();
    }

    @EventHandler
    private void onTpMacroPacket(PacketEvent.Receive event) {
        if (tpMacro.get()) tp.onPacket(event);
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.getNetworkHandler() == null) return;
        if (spam.get() && ++timer >= spamDelay.get()) { timer = 0; mc.getNetworkHandler().sendChatMessage(spamMsg.get()); }
        if (auraCd > 0) auraCd--;
        if (aura.get() && auraCd == 0 && mc.world != null) {
            for (PlayerEntity p : mc.world.getPlayers())
                if (p != mc.player && mc.player.distanceTo(p) <= auraRange.get()) {
                    mc.getNetworkHandler().sendChatMessage(auraMsg.get()); auraCd = 100; break;
                }
        }
    }

    /** Tp macro: the old client's tp macro. Sends /tpa or /tpahere to one player on a timer, waiting out the server's command cooldown and confirming the teleport menu. */
    private final class TpMacro {
        private static final Pattern RATE_LIMIT = Pattern.compile("^you need to wait another ([\\d.]+) seconds? to execute a command");
        private static final Pattern VALID_NAME = Pattern.compile("\\.?[A-Za-z0-9_]{1,16}");



        private final TeleportConfirm confirm = new TeleportConfirm(ChatExtras.this);
        private volatile long holdUntil;
        private long nextAt;
        private int sent;

            void onEnable() {
            String name = tmTarget.get().trim();
            if (!VALID_NAME.matcher(name).matches()) {
                ModuleChat.send(ChatExtras.this, ModuleChat.body().warn("Set a valid Player name first."));
                ChatExtras.this.tpMacro.set(false);
            } else {
                this.confirm.reset();
                this.holdUntil = 0L;
                this.nextAt = 0L;
                this.sent = 0;
                ModuleChat.send(ChatExtras.this,
                    ModuleChat.body()
                        .text("Sending ")
                        .value("/" + tmCommand.get().toString() + " " + name)
                        .text(" every ")
                        .value((tmInterval.get() % 1.0 == 0.0 ? String.valueOf(tmInterval.get().intValue()) : String.valueOf(tmInterval.get())) + "s")
                        .text(".")
                );
            }
        }

            void onDisable() {
            if (this.sent > 0) {
                ModuleChat.send(ChatExtras.this, ModuleChat.body().text("Sent ").value(this.sent).text(this.sent == 1 ? " request." : " requests."));
            }
        }
        void onPacket(meteordevelopment.meteorclient.events.packets.PacketEvent.Receive event) {
            if (event.packet instanceof GameMessageS2CPacket chat && chat.comp_763() != null) {
                Matcher wait = RATE_LIMIT.matcher(ServerText.normalize(chat.comp_763().getString()));
                if (wait.find()) {
                    try {
                        this.holdUntil = System.currentTimeMillis() + (long)Math.ceil(Math.min(30.0, Double.parseDouble(wait.group(1))) * 1000.0) + 80L;
                    } catch (NumberFormatException var5) {
                    }
                }
            }
        }
        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            ClientPlayerEntity player = mc.player;
            if (player != null && mc.getNetworkHandler() != null && !player.isDead()) {
                this.confirm.tick(mc);
                long now = System.currentTimeMillis();
                if (now >= this.nextAt && now >= this.holdUntil) {
                    player.networkHandler.sendChatCommand(tmCommand.get().toString() + " " + tmTarget.get().trim());
                    this.confirm.sent();
                    this.sent++;
                    this.nextAt = now + (long)(tmInterval.get().floatValue() * 1000.0F);
                }
            }
        }
    }
}
