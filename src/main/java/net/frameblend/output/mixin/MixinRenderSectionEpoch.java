package net.frameblend.output.mixin;

import net.frameblend.output.recording.TerrainRenderEpoch;
import net.frameblend.output.recording.OutputMotionBlur;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tracks both mesh replacement and uploads into existing terrain allocations. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class MixinRenderSectionEpoch {
    @ModifyReturnValue(method = "getVisibility", at = @At("RETURN"))
    private float fbo$observeVisibility(float visibility) {
        OutputMotionBlur.observeTerrainVisibility(visibility);
        return visibility;
    }

    @Inject(method = "setSectionMesh", at = @At("HEAD"))
    private void fbo$meshChanged(SectionMesh mesh, CallbackInfoReturnable<SectionMesh> ci) {
        TerrainRenderEpoch.markChanged();
    }

    @Inject(method = "reset", at = @At("HEAD"))
    private void fbo$sectionReset(CallbackInfo ci) {
        TerrainRenderEpoch.markChanged();
    }

    @Inject(method = "vertexBufferUploadCallback", at = @At("HEAD"))
    private void fbo$verticesUploaded(CompiledSectionMesh mesh, ChunkSectionLayer layer, CallbackInfo ci) {
        TerrainRenderEpoch.markChanged();
    }

    @Inject(method = "indexBufferUploadCallback", at = @At("HEAD"))
    private void fbo$indicesUploaded(CompiledSectionMesh mesh, ChunkSectionLayer layer, boolean resort, CallbackInfo ci) {
        TerrainRenderEpoch.markChanged();
    }
}
