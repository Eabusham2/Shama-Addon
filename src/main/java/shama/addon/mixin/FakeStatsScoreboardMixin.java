package shama.addon.mixin;

import shama.addon.modules.FakeVisuals;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardDisplaySlot;
import net.minecraft.scoreboard.ScoreboardObjective;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fake stats in fake-visuals++: puts the fake sidebar in place of the server's on your screen. */
@Mixin({Scoreboard.class})
public abstract class FakeStatsScoreboardMixin {
    @Inject(
        method = {"setObjectiveSlot"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void shama$fakeSidebar(ScoreboardDisplaySlot slot, ScoreboardObjective objective, CallbackInfo ci) {
        if (FakeVisuals.FakeStatsEngine.redirect((Scoreboard)(Object)this, slot, objective)) {
            ci.cancel();
        }
    }
}
