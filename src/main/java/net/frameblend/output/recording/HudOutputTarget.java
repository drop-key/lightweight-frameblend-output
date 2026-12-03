package net.frameblend.output.recording;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;

/** Borrows the OBS color attachment and owns only its GUI depth attachment. */
final class HudOutputTarget extends RenderTarget {
    HudOutputTarget(int width, int height, GpuFormat depthFormat) {
        super("OBS sharp HUD", true, GpuFormat.RGBA8_UNORM);
        this.width = width;
        this.height = height;
        depthTexture = RenderSystem.getDevice().createTexture("OBS HUD depth",
                GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC,
                depthFormat, width, height, 1, 1);
        depthTextureView = RenderSystem.getDevice().createTextureView(depthTexture);
    }

    void attach(RenderTarget output) {
        if (width != output.width || height != output.height) throw new IllegalArgumentException("HUD output dimensions changed");
        colorTexture = output.getColorTexture();
        colorTextureView = output.getColorTextureView();
    }

    void detach() { colorTexture = null; colorTextureView = null; }
    void clearDepth() { RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(depthTexture, 0); }

    @Override public void destroyBuffers() {
        detach(); // The recording target/shared ring owns these color resources.
        if (depthTextureView != null) { depthTextureView.close(); depthTextureView = null; }
        if (depthTexture != null) { depthTexture.close(); depthTexture = null; }
    }
}
