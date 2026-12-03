package net.frameblend.output.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import net.frameblend.output.recording.OutputMotionBlur;
import net.frameblend.output.recording.RecordingShaderManager;
import net.frameblend.output.util.ClientRenderTargets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.DebugCrosshairRenderer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class MixinGameRenderer {
    @WrapMethod(method = "renderItemInHand")
    private void fbo$renderSharpHandsInBothViews(CameraRenderState camera, float partialTick,
                                                Matrix4fc view, Operation<Void> original) {
        OutputMotionBlur.renderHand(() -> original.call(camera, partialTick, view));
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;renderAllFeatures(Lnet/minecraft/client/renderer/SubmitNodeStorage;)V"))
    private void fbo$renderScreenFeaturesInBothViews(FeatureRenderDispatcher dispatcher,
                                                    SubmitNodeStorage storage, Operation<Void> original) {
        if (!OutputMotionBlur.hasScene()) { original.call(dispatcher, storage); return; }
        // Prepare once, execute for both destinations, then release once.
        try (var frame = dispatcher.prepareFrame(storage)) {
            fbo$executeFeatures(frame);
            OutputMotionBlur.replay(() -> fbo$executeFeatures(frame));
        }
    }
    private static void fbo$executeFeatures(FeatureRenderDispatcher.PreparedFrame frame) {
        frame.executeSolid(); frame.executeTranslucent(); frame.executeTranslucentAfterTerrain(); frame.executeAlwaysOnTop();
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/PostChain;process(Lcom/mojang/blaze3d/pipeline/RenderTarget;Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;)V"))
    private void fbo$renderPostEffectInBothViews(PostChain chain, RenderTarget target,
                                               GraphicsResourceAllocator allocator, Operation<Void> original) {
        original.call(chain, target, allocator);
        OutputMotionBlur.replay(() -> chain.process(ClientRenderTargets.getMain(Minecraft.getInstance()), allocator));
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;doEntityOutline()V"))
    private void fbo$renderOutlineInBothViews(LevelRenderer level, Operation<Void> original) {
        original.call(level);
        OutputMotionBlur.replay(() -> original.call(level));
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/DebugCrosshairRenderer;render(Lnet/minecraft/client/renderer/state/level/CameraRenderState;I)V"), require = 0)
    private void fbo$renderDebugCrosshairInBothViews(DebugCrosshairRenderer crosshair, CameraRenderState camera,
                                                   int scale, Operation<Void> original) {
        original.call(crosshair, camera, scale);
        OutputMotionBlur.replay(() -> original.call(crosshair, camera, scale));
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/CommandEncoder;clearDepthTexture(Lcom/mojang/blaze3d/textures/GpuTexture;D)V"), require = 0)
    private void fbo$prepareWorldBeforeHud(CallbackInfo ci) { RecordingShaderManager.prepareBeforeHud(); }
}
