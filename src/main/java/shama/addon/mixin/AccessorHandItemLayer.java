package shama.addon.mixin;

import java.util.function.Supplier;
import net.minecraft.client.render.item.ItemRenderState.LayerRenderState;
import net.minecraft.client.render.model.json.Transformation;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin({LayerRenderState.class})
public interface AccessorHandItemLayer {
    @Accessor("transform")
    Transformation shama$handTransform();

    @Accessor("vertices")
    Supplier<Vector3fc[]> shama$handExtents();
}
