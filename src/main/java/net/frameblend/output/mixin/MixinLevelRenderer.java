package net.frameblend.output.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.frameblend.output.config.ConfigManager;
import net.frameblend.output.recording.RecordingShaderManager;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = LevelRenderer.class, priority = 800)
public class MixinLevelRenderer {
    @Unique private final Matrix4f fbo$view = new Matrix4f(), fbo$projection = new Matrix4f();
    @Inject(method = "render", at = @At("HEAD"))
    private void onRenderHead(GraphicsResourceAllocator resourceAllocator, DeltaTracker deltaTracker,
            boolean renderOutline, CameraRenderState cameraState, Matrix4fc modelViewMatrix,
            GpuBufferSlice terrainFog, Vector4f fogColor, boolean shouldRenderSky, CallbackInfo ci) {
        var config = ConfigManager.getConfig();
        if (config.recordingOverlayEnabled) {
            RecordingShaderManager.captureAllocator(resourceAllocator);
            if (config.usesVelocityBlur() && config.motionBlurStrength > 0) {
                fbo$view.set(modelViewMatrix);
                fbo$projection.set(cameraState.projectionMatrix);
                RecordingShaderManager.copyWorldProjection(fbo$projection);
                net.frameblend.output.util.IrisCompat.copyGbufferMatrices(fbo$view, fbo$projection);
                RecordingShaderManager.captureCamera(net.minecraft.client.Minecraft.getInstance().level,
                        fbo$view, fbo$projection, cameraState.pos.x(), cameraState.pos.y(), cameraState.pos.z());
            }
        }
    }

    @Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executeSolid()V"), require = 0)
    private void fbo$beforeSolidFeatures(CallbackInfo ci) {
        var config = ConfigManager.getConfig();
        if (!config.recordingOverlayEnabled || !config.usesVelocityBlur() || config.motionBlurStrength == 0) return;
        var client = net.minecraft.client.Minecraft.getInstance();
        boolean singleBlur = client.options.getCameraType() != net.minecraft.client.CameraType.FIRST_PERSON
                || client.player != null && client.player.isPassenger();
        RecordingShaderManager.capturePreEntityDepth(singleBlur);
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void fbo$captureWorldDepth(GraphicsResourceAllocator resourceAllocator, DeltaTracker deltaTracker,
            boolean renderOutline, CameraRenderState cameraState, Matrix4fc modelViewMatrix,
            GpuBufferSlice terrainFog, Vector4f fogColor, boolean shouldRenderSky, CallbackInfo ci) {
        RecordingShaderManager.captureSceneDepth();
    }
}
