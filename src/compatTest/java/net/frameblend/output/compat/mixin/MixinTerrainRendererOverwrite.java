package net.frameblend.output.compat.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

/** Reproduces Sodium's higher-priority replacement without bundling Sodium in CI. */
@Mixin(value = LevelRenderer.class, priority = 1000)
public abstract class MixinTerrainRendererOverwrite {
    /**
     * @author Frameblend Output compatibility fixture
     * @reason Simulate a renderer that does not use vanilla terrain visibility.
     */
    @Overwrite
    public ChunkSectionsToRender prepareChunkRenders(Matrix4fc view) {
        return null; // This headless fixture only transforms the class; it never renders.
    }
}
