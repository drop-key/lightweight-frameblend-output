package net.frameblend.output.mixin;

import net.frameblend.output.recording.RecordingShaderManager;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class MixinGameRenderer {
    // This is the GUI depth clear, after world/hand/post processing and before
    // GuiRenderer.render(). The game's color/depth attachments stay untouched.
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/CommandEncoder;clearDepthTexture(Lcom/mojang/blaze3d/textures/GpuTexture;D)V"), require = 0)
    private void fbo$prepareWorldBeforeHud(CallbackInfo ci) {
        RecordingShaderManager.prepareBeforeHud();
    }
}
