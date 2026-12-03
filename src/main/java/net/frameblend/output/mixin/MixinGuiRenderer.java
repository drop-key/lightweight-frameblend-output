package net.frameblend.output.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.frameblend.output.recording.RecordingShaderManager;
import net.minecraft.client.gui.render.GuiRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.function.Supplier;

@Mixin(GuiRenderer.class)
public abstract class MixinGuiRenderer {
    @Unique private boolean fbo$replaying;

    @Invoker("executeDrawRange")
    public abstract void fbo$drawRange(Supplier<String> label, RenderTarget target, GpuBufferSlice transform, int start, int end);

    @Inject(method = "executeDrawRange", at = @At("TAIL"))
    private void fbo$replayHud(Supplier<String> label, RenderTarget gameTarget, GpuBufferSlice transform, int start, int end, CallbackInfo ci) {
        if (fbo$replaying) return;
        RenderTarget output = RecordingShaderManager.hudReplayTarget(gameTarget);
        if (output == null) return;
        try {
            fbo$replaying = true;
            fbo$drawRange(label, output, transform, start, end);
        } catch (Throwable failure) {
            RecordingShaderManager.hudReplayFailed(failure);
        } finally {
            fbo$replaying = false;
        }
    }

    @Inject(method = "draw", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/CommandEncoder;clearDepthTexture(Lcom/mojang/blaze3d/textures/GpuTexture;D)V",
            shift = At.Shift.AFTER))
    private void fbo$clearMenuDepth(CallbackInfo ci) { RecordingShaderManager.clearHudDepth(); }

    @Inject(method = "draw", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;processBlurEffect()V", shift = At.Shift.AFTER))
    private void fbo$replayMenuBackgroundBlur(CallbackInfo ci) { RecordingShaderManager.replayMenuBackgroundBlur(); }
}
