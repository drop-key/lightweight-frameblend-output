package net.frameblend.output.mixin;

import net.frameblend.output.recording.RecordingShaderManager;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class MixinGameRenderer {
    @Inject(method = "update", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;update(Lnet/minecraft/client/DeltaTracker;)V", shift = At.Shift.AFTER), require = 0)
    private void fbo$timestampCameraSample(CallbackInfo ci) {
        RecordingShaderManager.markCameraSample();
    }

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void fbo$beginWorldProjection(CallbackInfo ci) {
        RecordingShaderManager.beginWorldProjection();
    }

    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"), index = 0, require = 0)
    private Matrix4f fbo$captureRenderedProjection(Matrix4f projection) {
        RecordingShaderManager.captureWorldProjection(projection);
        return projection;
    }

    // This is the GUI depth clear, after world/hand/post processing and before
    // GuiRenderer.render(). The game's color/depth attachments stay untouched.
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/CommandEncoder;clearDepthTexture(Lcom/mojang/blaze3d/textures/GpuTexture;D)V"), require = 0)
    private void fbo$prepareWorldBeforeHud(CallbackInfo ci) {
        RecordingShaderManager.prepareBeforeHud();
    }
}
