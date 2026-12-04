package shama.addon.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import shama.addon.modules.FakeVisuals;
import net.minecraft.client.gui.hud.PlayerListHud;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.scoreboard.ReadableScoreboardScore;
import net.minecraft.scoreboard.ScoreHolder;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.text.StringVisitable;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Fake stats in fake-visuals++: your name, money and stats in the tab list. */
@Mixin({PlayerListHud.class})
public abstract class FakeStatsTabMixin {
    @ModifyReturnValue(
        method = {"getPlayerName"},
        at = {@At("RETURN")}
    )
    private Text shama$fakeStatsTabName(Text original, @Local(argsOnly = true) PlayerListEntry info) {
        return FakeVisuals.FakeStatsEngine.tabName(info.getProfile().id(), original);
    }

    @WrapOperation(
        method = {"render"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/scoreboard/Scoreboard;getScore(Lnet/minecraft/scoreboard/ScoreHolder;Lnet/minecraft/scoreboard/ScoreboardObjective;)Lnet/minecraft/scoreboard/ReadableScoreboardScore;"
        )}
    )
    private ReadableScoreboardScore shama$fakeStatsTabScore(
        Scoreboard board, ScoreHolder holder, ScoreboardObjective objective, Operation<ReadableScoreboardScore> original
    ) {
        return FakeVisuals.FakeStatsEngine.tabScore(holder, (ReadableScoreboardScore)original.call(board, holder, objective));
    }

    @ModifyArg(
        method = {"render"},
        at = @At(
            value = "INVOKE",
            ordinal = 0,
            target = "Lnet/minecraft/client/font/TextRenderer;wrapLines(Lnet/minecraft/text/StringVisitable;I)Ljava/util/List;"
        ),
        index = 0
    )
    private StringVisitable shama$fakeStatsTabHeader(StringVisitable header) {
        return FakeVisuals.FakeStatsEngine.tabText(header);
    }

    @ModifyArg(
        method = {"render"},
        at = @At(
            value = "INVOKE",
            ordinal = 1,
            target = "Lnet/minecraft/client/font/TextRenderer;wrapLines(Lnet/minecraft/text/StringVisitable;I)Ljava/util/List;"
        ),
        index = 0
    )
    private StringVisitable shama$fakeStatsTabFooter(StringVisitable footer) {
        return FakeVisuals.FakeStatsEngine.tabText(footer);
    }
}
