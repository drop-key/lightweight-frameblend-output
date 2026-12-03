package net.frameblend.output.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.CameraType;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.frameblend.output.VelocityShaderManager;
import net.frameblend.output.config.ConfigManager;
import net.frameblend.output.recording.RecordingShaderManager;
import net.frameblend.output.recording.OutputMotionBlur;
import net.frameblend.output.recording.WorldRenderStateSnapshot;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import net.frameblend.output.util.ClientRenderTargets;
import net.frameblend.output.util.IrisCompat;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = LevelRenderer.class, priority = 800)
public class MixinLevelRenderer {
    @Shadow @Final private LevelRenderState levelRenderState;
    @Unique private final WorldRenderStateSnapshot fbo$worldInputs = new WorldRenderStateSnapshot();
    @Unique private final Matrix4f prevModelView = new Matrix4f(), prevProjection = new Matrix4f();
    @Unique private final Matrix4f scratchModelView = new Matrix4f(), scratchProjection = new Matrix4f();
    @Unique private double prevCamX, prevCamY, prevCamZ;
    @Unique private boolean previousFrameReady;

    @WrapMethod(method = "render")
    private void fbo$renderViews(GraphicsResourceAllocator allocator, DeltaTracker deltaTracker,
            boolean outline, CameraRenderState camera, Matrix4fc modelView, GpuBufferSlice fog,
            Vector4f fogColor, boolean sky, Operation<Void> original) {
        OutputMotionBlur.startFrame();
        var config = ConfigManager.getConfig();
        boolean velocity = config.recordingOverlayEnabled && config.usesVelocityBlur() && config.motionBlurStrength != 0
                && RecordingShaderManager.canCaptureWorld();
        if (config.recordingOverlayEnabled) RecordingShaderManager.captureAllocator(allocator);
        if (velocity) {
            VelocityShaderManager.captureAllocator(allocator);
            VelocityShaderManager.beginFrame();
            scratchModelView.set(modelView); scratchProjection.set(camera.projectionMatrix);
            IrisCompat.copyGbufferMatrices(scratchModelView, scratchProjection);
            if (!previousFrameReady) {
                VelocityShaderManager.setFrameMotionBlur(scratchModelView, scratchModelView, scratchProjection, scratchProjection, 0, 0, 0);
            } else {
                VelocityShaderManager.setFrameMotionBlur(scratchModelView, prevModelView, scratchProjection, prevProjection,
                        (float)(camera.pos.x() - prevCamX), (float)(camera.pos.y() - prevCamY), (float)(camera.pos.z() - prevCamZ));
            }
            fbo$remember(scratchModelView, scratchProjection, camera);
        } else {
            VelocityShaderManager.clearFrameAllocator();
            fbo$remember(modelView, camera.projectionMatrix, camera);
        }
        if (velocity) {
            fbo$worldInputs.capture(levelRenderState);
            try {
                OutputMotionBlur.renderWorld(ClientRenderTargets.getMain(Minecraft.getInstance()), fbo$singleBlur(), () -> {
                    if (OutputMotionBlur.isScenePass()) fbo$worldInputs.restore(levelRenderState);
                    original.call(allocator, deltaTracker, outline, camera, modelView, fog, fogColor, sky);
                });
            } finally { fbo$worldInputs.clear(); }
        } else original.call(allocator, deltaTracker, outline, camera, modelView, fog, fogColor, sky);
    }

    @Unique private void fbo$remember(Matrix4fc view, Matrix4fc projection, CameraRenderState camera) {
        prevModelView.set(view); prevProjection.set(projection);
        prevCamX = camera.pos.x(); prevCamY = camera.pos.y(); prevCamZ = camera.pos.z();
        previousFrameReady = true;
    }
    @Unique private boolean fbo$singleBlur() {
        var client = Minecraft.getInstance();
        return client.options.getCameraType() != CameraType.FIRST_PERSON || client.player != null && client.player.isPassenger();
    }
    @Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executeSolid()V"), require = 0)
    private void fbo$beforeSolidFeatures(CallbackInfo ci) { OutputMotionBlur.beforeEntities(fbo$singleBlur()); }
}
