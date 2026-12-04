package shama.addon.mixin;

import net.minecraft.client.render.item.ItemRenderState;
import net.minecraft.client.render.item.ItemRenderState.LayerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin({ItemRenderState.class})
public interface AccessorHandItemRenderState {
    @Accessor("layers")
    LayerRenderState[] shama$handLayers();

    @Accessor("layerCount")
    int shama$handLayerCount();
}
