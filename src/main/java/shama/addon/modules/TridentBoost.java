package shama.addon.modules;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.item.Items;
import net.minecraft.util.math.Vec3d;

/**
 * TridentBoost++ — launch in your look direction with a riptide trident, without needing water/rain. Hold a trident and press use.
 * Trident util (from the old client) instead lets the game's own riptide work out of water and charge faster.
 */
public class TridentBoost extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Double> power = sg.add(new DoubleSetting.Builder().name("power").description("Strength of the effect.").defaultValue(2.5).min(0.5).sliderRange(1, 5).build());

    private final SettingGroup sgUtil = settings.createGroup("Trident util");
    private final Setting<Boolean> tridentUtil = sgUtil.add(new BoolSetting.Builder().name("trident-util").description("The old client's trident util: use riptide out of water and charge tridents faster, the normal way through the game.").defaultValue(false).build());
    private final Setting<Double> chargeScale = sgUtil.add(new DoubleSetting.Builder().name("charge-scale").description("Share of the normal charge time a throw or riptide needs. 0 needs almost none.").defaultValue(0).range(0, 1).sliderRange(0, 1).decimalPlaces(1).visible(tridentUtil::get).build());
    private final Setting<Boolean> noWater = sgUtil.add(new BoolSetting.Builder().name("no-water").description("Allow riptide without water or rain.").defaultValue(true).visible(tridentUtil::get).build());

    private static volatile TridentBoost active;
    private int cooldown;

    @Override
    public void onActivate() {
        active = this;
    }

    @Override
    public void onDeactivate() {
        active = null;
    }

    /** Called by the trident mixin: riptide may work without water. */
    public static boolean allowOutOfWater() {
        TridentBoost module = active;
        return module != null && module.tridentUtil.get() && module.noWater.get();
    }

    /** Called by the trident mixin with the vanilla minimum charge in ticks. */
    public static int minChargeTicks(int vanilla) {
        TridentBoost module = active;
        return module == null || !module.tridentUtil.get() ? vanilla : Math.max(1, Math.round(vanilla * module.chargeScale.get().floatValue()));
    }

    public TridentBoost() { super(shama.addon.ShamaAddon.MOVEMENT, "trident-boost++", "Riptide-launch in any conditions with a trident, or let real riptide work out of water and charge faster."); }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (cooldown > 0) cooldown--;
        if (mc.player == null) return;
        boolean holdingTrident = mc.player.getMainHandStack().isOf(Items.TRIDENT) || mc.player.getOffHandStack().isOf(Items.TRIDENT);
        if (tridentUtil.get()) return;
        if (holdingTrident && mc.options.useKey.isPressed() && cooldown == 0) {
            Vec3d look = mc.player.getRotationVec(1f);
            mc.player.setVelocity(look.multiply(power.get()));
            mc.player.velocityDirty = true;
            cooldown = 20;
        }
    }
}
