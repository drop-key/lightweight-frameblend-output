package net.frameblend.output.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.Mutable;

@Mixin(GameRenderer.class)
public interface GameRendererAccessor {
    @Mutable @Accessor("mainRenderTarget")
    void frameblendOutput$setMainRenderTarget(RenderTarget target);

    @Invoker("mainRenderTarget")
    RenderTarget frameblendOutput$mainRenderTarget();
}