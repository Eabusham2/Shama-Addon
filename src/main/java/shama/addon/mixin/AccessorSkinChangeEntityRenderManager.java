package shama.addon.mixin;

import java.util.Map;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.EntityRenderManager;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.entity.player.PlayerSkinType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The player renderers by skin model, so a changed skin is drawn on the right (wide or slim) arm. */
@Mixin({EntityRenderManager.class})
public interface AccessorSkinChangeEntityRenderManager {
    @Accessor("playerRenderers")
    Map<PlayerSkinType, PlayerEntityRenderer<AbstractClientPlayerEntity>> shama$skinChangePlayerRenderers();
}
