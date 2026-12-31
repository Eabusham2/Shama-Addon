package shama.addon.parts;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.screen.world.LevelLoadingScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.world.ClientWorld;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import shama.addon.modules.Bypass;
import shama.addon.util.Geodes.LevelUtil;
import shama.addon.util.Part;
import meteordevelopment.orbit.EventHandler;

/**
 * Chunk reload, part of anti-anti-esp++ force data. Runs a 4-command sequence (default delhome -> sethome -> rtp -> home)
 * on a delay, or relogs once each time you go below a height in the overworld, so the server sends the chunks again. It
 * only sends your own configurable chat commands.
 */
public final class ChunkReload extends Part {
    private enum Phase { IDLE, CMD1, CMD2, CMD3, CMD4, DONE }

    public enum Method {
        Command_Sequence("Command sequence"), Relog_At_Y("Relog at Y");

        private final String label;

        Method(String label) { this.label = label; }

        @Override public String toString() { return label; }
    }

    private final SettingGroup sgGeneral = settings.createGroup("Force Data: chunk reload");
    private final SettingGroup sgCommands = settings.createGroup("Force Data: reload commands");
    private final SettingGroup sgTiming = settings.createGroup("Force Data: reload timing");

    private final Setting<Boolean> reload = sgGeneral.add(new BoolSetting.Builder().name("chunk-reload").description("Make the server send the chunks around you again by leaving and coming back: with a run of commands (delhome, sethome, rtp, home), or by relogging when you go below a height. Unticks itself when the commands are done.").defaultValue(false).onChanged(v -> refresh()).build());
    private final Setting<Keybind> reloadKey = sgGeneral.add(new KeybindSetting.Builder().name("chunk-reload-key").description("Turns chunk-reload on and off without opening the menu.").defaultValue(Keybind.none()).action(() -> reload.set(!reload.get())).build());

    private final Setting<Method> method = sgGeneral.add(new EnumSetting.Builder<Method>().name("reload-method").description("Command sequence runs the commands below to force a chunk reload. Relog at Y is an auto relog: it stays on and relogs once each time you go below a height in the overworld, so the server sends you the chunks again. The command and timing settings only apply to Command sequence.").defaultValue(Method.Command_Sequence).build());
    private final Setting<Boolean> autoDisable = sgGeneral.add(new BoolSetting.Builder().name("reload-auto-disable").description("Untick chunk-reload once the command sequence completes.").defaultValue(true).build());
    private final Setting<Boolean> clientReload = sgGeneral.add(new BoolSetting.Builder().name("client-redraw").description("Also force the client to redraw all chunks locally when the sequence finishes (or immediately, if the command sequence is off).").defaultValue(false).build());
    private final Setting<Boolean> commandSequence = sgGeneral.add(new BoolSetting.Builder().name("command-sequence").description("Run the server command sequence below (delhome -> sethome -> rtp -> home) to force a real chunk reload.").defaultValue(true).build());
    private final Setting<Boolean> chatFeedback = sgGeneral.add(new BoolSetting.Builder().name("reload-chat").description("Show progress messages in chat.").defaultValue(true).build());
    private final Setting<Boolean> loop = sgGeneral.add(new BoolSetting.Builder().name("reload-loop").description("Keep running the command sequence while chunk-reload is ticked.").defaultValue(false).visible(() -> !autoDisable.get()).build());

    private final Setting<String> cmd1 = sgCommands.add(new StringSetting.Builder().name("command-1").description("First command.").defaultValue("delhome 1").build());
    private final Setting<String> cmd2 = sgCommands.add(new StringSetting.Builder().name("command-2").description("Second command.").defaultValue("sethome 1").build());
    private final Setting<String> cmd3 = sgCommands.add(new StringSetting.Builder().name("command-3").description("Third command.").defaultValue("rtp").build());
    private final Setting<String> cmd4 = sgCommands.add(new StringSetting.Builder().name("command-4").description("Fourth command.").defaultValue("home 1").build());

    private final Setting<Integer> delayTicks = sgTiming.add(new IntSetting.Builder().name("reload-delay-ticks").description("Base delay between commands (20 ticks = 1s).").defaultValue(15).range(5, 200).sliderRange(5, 100).build());
    private final Setting<Integer> randomJitter = sgTiming.add(new IntSetting.Builder().name("reload-random-jitter").description("Random extra ticks added to each delay.").defaultValue(5).range(0, 60).sliderRange(0, 40).build());
    private final Setting<Integer> loopCooldown = sgTiming.add(new IntSetting.Builder().name("reload-loop-cooldown").description("Extra delay before restarting when looping.").defaultValue(40).range(10, 600).sliderRange(20, 300).visible(() -> !autoDisable.get() && loop.get()).build());


    private final SettingGroup sgAr = settings.createGroup("Force Data: relog at Y");
    private final Setting<Integer> arYLevel = sgAr.add(new IntSetting.Builder().name("relog-y-level").description("Relog when you go below this height. You have to have been at least 4 blocks above it for two seconds first, so it fires once per trip down.").defaultValue(0).range(-60, 16).sliderRange(-60, 16).visible(() -> method.get() == Method.Relog_At_Y).build());
    private final Setting<Double> arDelay = sgAr.add(new DoubleSetting.Builder().name("relog-delay").description("Seconds to wait on the server list before joining back.").defaultValue(3).range(1, 30).sliderRange(1, 30).decimalPlaces(1).visible(() -> method.get() == Method.Relog_At_Y).build());

    private Phase phase = Phase.IDLE;
    private final AutoRelog relog = new AutoRelog();
    private int ticksRemaining;
    private int cycleCount;

    public ChunkReload(Module module) { super(module); }

    @Override protected boolean wanted() { return reload.get(); }

    private void done() { reload.set(false); }

    private void info(String message, Object... args) { module.info(message, args); }

    @Override protected void onActivate() {
        if (method.get() == Method.Relog_At_Y) { relog.onEnable(); return; }
        if (!commandSequence.get()) { doClientReload(); done(); return; }
        phase = Phase.CMD1; ticksRemaining = 0; cycleCount = 0;
        if (chatFeedback.get()) info("§aStarting RTP sequence...");
    }

    private void doClientReload() {
        if (clientReload.get() && mc.worldRenderer != null) {
            mc.worldRenderer.reload();
            if (chatFeedback.get()) info("§7Client chunks redrawn.");
        }
    }
    @Override protected void onDeactivate() { phase = Phase.IDLE; ticksRemaining = 0; if (method.get() == Method.Relog_At_Y) relog.onDisable(); }

    @EventHandler
    private void onRelogTick(TickEvent.Pre event) {
        if (method.get() == Method.Relog_At_Y) relog.onTick();
    }

    private int getDelay() { return Bypass.macroDelay(delayTicks.get()) + getJitter(); }
    private int getJitter() { return randomJitter.get() > 0 ? (int) (Math.random() * randomJitter.get()) : 0; }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null) return;
        if (ticksRemaining > 0) { ticksRemaining--; return; }
        switch (phase) {
            case CMD1 -> { sendCommand(cmd1.get(), 1); phase = Phase.CMD2; ticksRemaining = getDelay(); }
            case CMD2 -> { sendCommand(cmd2.get(), 2); phase = Phase.CMD3; ticksRemaining = getDelay(); }
            case CMD3 -> { sendCommand(cmd3.get(), 3); phase = Phase.CMD4; ticksRemaining = getDelay(); }
            case CMD4 -> { sendCommand(cmd4.get(), 4); cycleCount++; phase = Phase.DONE; ticksRemaining = 0; }
            case DONE -> {
                if (chatFeedback.get()) info("§aRTP sequence complete! §7(cycle #%d)", cycleCount);
                doClientReload();
                if (!autoDisable.get() && loop.get()) {
                    phase = Phase.CMD1; ticksRemaining = Bypass.macroDelay(loopCooldown.get()) + getJitter();
                    if (chatFeedback.get()) info("§7Looping in %.1f seconds...", ticksRemaining / 20.0);
                } else done();
            }
            default -> {}
        }
    }

    private void sendCommand(String cmd, int index) {
        if (cmd == null || cmd.isBlank()) return;
        String c = cmd.startsWith("/") ? cmd.substring(1) : cmd;
        if (chatFeedback.get()) info("§7[%d/4] §fSending: §e/%s", index, c);
        if (mc.getNetworkHandler() != null) mc.getNetworkHandler().sendChatCommand(c);
    }

    /** Auto relog. Relogs once each time you go down past a height in the overworld, which makes the server send the chunks around you again. */
    private final class AutoRelog {
        private static final Logger LOGGER = LoggerFactory.getLogger("Shama");
        private static final int REARM_HEIGHT = 4;
        private static final int REARM_TICKS = 40;


        private ClientWorld seenLevel;
        private ClientPlayerEntity seenPlayer;
        private int aboveTicks;
        private ServerInfo rejoin;
        private boolean disconnected;
        private int rejoinTicks;


            void onEnable() {
            this.forget();
        }

            void onDisable() {
            this.forget();
        }

        private void forget() {
            this.seenLevel = null;
            this.seenPlayer = null;
            this.aboveTicks = 0;
            this.rejoin = null;
            this.disconnected = false;
        }

        void onTick() {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (this.rejoin != null) {
                this.waitToRejoin(mc);
            } else {
                ClientPlayerEntity player = mc.player;
                ClientWorld level = mc.world;
                if (player != null && level != null && !(mc.currentScreen instanceof LevelLoadingScreen)) {
                    if (level != this.seenLevel || player != this.seenPlayer) {
                        this.seenLevel = level;
                        this.seenPlayer = player;
                        this.aboveTicks = 0;
                    }

                    if (!LevelUtil.isOverworld(level)) {
                        this.aboveTicks = 0;
                    } else {
                        double y = player.getY();
                        float line = arYLevel.get().floatValue();
                        if (y >= line + 4.0F) {
                            if (this.aboveTicks < 40) {
                                this.aboveTicks++;
                            }
                        } else if (y < line) {
                            boolean armed = this.aboveTicks >= 40;
                            this.aboveTicks = 0;
                            if (armed) {
                                this.relog(mc, y);
                            }
                        }
                    }
                } else {
                    this.aboveTicks = 0;
                }
            }
        }

        private void relog(MinecraftClient mc, double y) {
            ServerInfo server = mc.isInSingleplayer() ? null : mc.getCurrentServerEntry();
            if (server != null && !server.isRealm()) {
                LOGGER.info("[Shama] Auto Relog: reached Y {}, relogging", (int)Math.floor(y));
                this.rejoin = server;
                this.disconnected = false;
                this.rejoinTicks = Math.round(arDelay.get().floatValue() * 20.0F);
                mc.send(() -> {
                    if (this.rejoin == server && mc.world != null) {
                        mc.disconnect(ClientWorld.QUITTING_MULTIPLAYER_TEXT);
                        this.disconnected = true;
                    }
                });
            }
        }

        private void waitToRejoin(MinecraftClient mc) {
            if (this.disconnected) {
                if (mc.world == null && mc.currentScreen instanceof MultiplayerScreen) {
                    if (--this.rejoinTicks <= 0) {
                        ServerInfo server = this.rejoin;
                        Screen serverList = mc.currentScreen;
                        this.rejoin = null;
                        mc.send(() -> {
                            if (mc.currentScreen == serverList && mc.world == null) {
                                ConnectScreen.connect(serverList, mc, ServerAddress.parse(server.address), server, false, null);
                            }
                        });
                    }
                } else {
                    this.rejoin = null;
                }
            }
        }
    }
}
