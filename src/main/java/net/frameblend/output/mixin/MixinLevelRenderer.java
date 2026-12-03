package net.frameblend.output.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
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
    @Shadow private net.minecraft.client.renderer.SkyRenderer skyRenderer;
    @Unique private final WorldRenderStateSnapshot fbo$worldInputs = new WorldRenderStateSnapshot();
    @Unique private final Matrix4f prevModelView = new Matrix4f(), prevProjection = new Matrix4f();
    @Unique private final Matrix4f scratchModelView = new Matrix4f(), scratchProjection = new Matrix4f();
    @Unique private double prevCamX, prevCamY, prevCamZ;
    @Unique private boolean previousFrameReady;
    @Unique private boolean fbo$shareFeatures;
    @Unique private FeatureRenderDispatcher.PreparedFrame fbo$preparedFeatures;
    @Unique private net.minecraft.client.renderer.chunk.ChunkSectionsToRender fbo$preparedTerrain;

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
            fbo$shareFeatures = OutputMotionBlur.optimizeReplay();
            fbo$worldInputs.capture(levelRenderState);
            try {
                OutputMotionBlur.renderWorld(ClientRenderTargets.getMain(Minecraft.getInstance()), fbo$singleBlur(), () -> {
                    if (OutputMotionBlur.isScenePass() && (!fbo$shareFeatures || OutputMotionBlur.isReferencePass())) fbo$worldInputs.restore(levelRenderState);
                    original.call(allocator, deltaTracker, outline, camera, modelView, fog, fogColor, sky);
                });
            } finally {
                try { if (fbo$preparedFeatures != null) fbo$preparedFeatures.close(); }
                finally {
                    fbo$preparedFeatures = null;
                    fbo$preparedTerrain = null;
                    fbo$shareFeatures = false;
                    fbo$worldInputs.clear();
                }
            }
        } else original.call(allocator, deltaTracker, outline, camera, modelView, fog, fogColor, sky);
    }

    @WrapMethod(method = "lambda$addSkyPass$0")
    private void fbo$routeSkyTarget(GpuBufferSlice fog, net.minecraft.client.renderer.state.level.SkyRenderState state, Operation<Void> original) {
        if (!OutputMotionBlur.isScenePass()) { original.call(fog,state); return; }
        var sky=(SkyRendererAccessor)skyRenderer;
        var previous=sky.fbo$getRenderTarget();
        sky.fbo$setRenderTarget(ClientRenderTargets.getMain(Minecraft.getInstance()));
        try { original.call(fog,state); }
        finally { sky.fbo$setRenderTarget(previous); }
    }

    @WrapOperation(method="render",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/LevelRenderer;prepareChunkRenders(Lorg/joml/Matrix4fc;)Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;"))
    private net.minecraft.client.renderer.chunk.ChunkSectionsToRender fbo$sharePreparedTerrain(LevelRenderer renderer,
            Matrix4fc view, Operation<net.minecraft.client.renderer.chunk.ChunkSectionsToRender> original) {
        if (OutputMotionBlur.reuseWorldBase() && fbo$preparedTerrain != null) return fbo$preparedTerrain;
        var terrain=original.call(renderer,view);
        if(fbo$shareFeatures && !OutputMotionBlur.isScenePass()) fbo$preparedTerrain=terrain;
        return terrain;
    }

    @ModifyExpressionValue(method="prepareChunkRenders",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;getVisibility(J)F"))
    private float fbo$observeTerrainFade(float visibility) {
        OutputMotionBlur.observeTerrainVisibility(visibility);
        return visibility;
    }

    @Inject(method = "lambda$render$0", at = @At("HEAD"), cancellable = true)
    private void fbo$keepWorldBase(CallbackInfo ci) { if (OutputMotionBlur.reuseWorldBase()) ci.cancel(); }

    @Inject(method = "addSkyPass", at = @At("HEAD"), cancellable = true)
    private void fbo$shareSky(CallbackInfo ci) { if (OutputMotionBlur.reuseWorldBase()) ci.cancel(); }

    @WrapOperation(method="lambda$addMainPass$0",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderGroup(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;Lcom/mojang/blaze3d/textures/GpuSampler;)V"))
    private void fbo$shareOpaqueTerrain(net.minecraft.client.renderer.chunk.ChunkSectionsToRender chunks,
            net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup layer, com.mojang.blaze3d.textures.GpuSampler sampler, Operation<Void> original) {
        if (!OutputMotionBlur.reuseWorldBase() || layer != net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup.OPAQUE) original.call(chunks,layer,sampler);
    }

    // A verification frame adds a third view. Keep terrain uploads outside the
    // two compared views so asynchronous chunk builds cannot change their inputs.
    // Normal gameplay retains the original terrain maintenance schedule.
    @Inject(method="render",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;close()V",shift=At.Shift.AFTER),cancellable=true)
    private void fbo$freezeTerrainDuringComparison(CallbackInfo ci) {
        if (OutputMotionBlur.validatingReplay() && OutputMotionBlur.isScenePass()) ci.cancel();
    }

    @Inject(method = "submitFeatures", at = @At("HEAD"), cancellable = true)
    private void fbo$reuseSubmittedFeatures(CallbackInfo ci) {
        if (fbo$shareFeatures && OutputMotionBlur.isScenePass() && !OutputMotionBlur.isReferencePass() && fbo$preparedFeatures != null) ci.cancel();
    }

    @WrapOperation(method="render",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;prepareFrame(Lnet/minecraft/client/renderer/SubmitNodeStorage;)Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;"))
    private FeatureRenderDispatcher.PreparedFrame fbo$prepareFeaturesOnce(FeatureRenderDispatcher dispatcher, SubmitNodeStorage storage,
            Operation<FeatureRenderDispatcher.PreparedFrame> original) {
        if (fbo$shareFeatures && OutputMotionBlur.isScenePass() && !OutputMotionBlur.isReferencePass() && fbo$preparedFeatures != null) return fbo$preparedFeatures;
        var frame = original.call(dispatcher, storage);
        if (fbo$shareFeatures && !OutputMotionBlur.isScenePass()) fbo$preparedFeatures = frame;
        return frame;
    }

    @WrapOperation(method="render",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;close()V"))
    private void fbo$releaseFeaturesAfterBothViews(FeatureRenderDispatcher.PreparedFrame frame,Operation<Void> original) {
        if (fbo$shareFeatures && !OutputMotionBlur.isScenePass() && frame == fbo$preparedFeatures) return;
        original.call(frame);
        if (frame == fbo$preparedFeatures) fbo$preparedFeatures = null;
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
