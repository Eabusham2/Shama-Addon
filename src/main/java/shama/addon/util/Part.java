package shama.addon.util;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.settings.Settings;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.Utils;
import net.minecraft.client.MinecraftClient;

/**
 * A feature that lives inside another module. It adds its own setting groups to that module and only listens to the
 * game while the module is on and one of its own switches is ticked.
 *
 * The module calls start() from onActivate and stop() from onDeactivate. The switch itself calls refresh() when it
 * changes, so ticking it takes effect straight away.
 */
public abstract class Part {
    protected final MinecraftClient mc = MinecraftClient.getInstance();
    protected final Module module;
    protected final Settings settings;
    private boolean on;

    protected Part(Module module) {
        this.module = module;
        this.settings = module.settings;
    }

    /** True while the user has this feature switched on. */
    protected abstract boolean wanted();

    protected void onActivate() {}

    protected void onDeactivate() {}

    public final boolean isActive() { return on; }

    public final void start() {
        if (on || !wanted()) return;
        on = true;
        MeteorClient.EVENT_BUS.subscribe(this);
        onActivate();
    }

    public final void stop() {
        if (!on) return;
        on = false;
        MeteorClient.EVENT_BUS.unsubscribe(this);
        onDeactivate();
    }

    protected final void refresh() {
        if (!wanted()) stop();
        else if (module.isActive() && Utils.canUpdate()) start();
    }
}
