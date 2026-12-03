package net.frameblend.output.recording;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.frameblend.output.VelocityShaderManager;
import net.frameblend.output.mixin.GameRendererAccessor;
import net.minecraft.client.Minecraft;

/** Destination routing for the unmodified upstream velocity passes. */
public final class OutputMotionBlur {
    private static RenderTarget scene;
    private static boolean ready, scenePass, preEntityReached;

    public static void startFrame() { ready = false; }
    public static boolean isScenePass() { return scenePass; }
    public static boolean hasScene() { return ready && scene != null; }
    static RenderTarget source(RenderTarget sharp) { return hasScene() ? scene : sharp; }

    public static void renderWorld(RenderTarget main, boolean singleBlur, Runnable render) {
        ready = false;
        try {
            RecordingShaderManager.prepareOutputSize(main.width, main.height);
            if (scene == null || scene.width != main.width || scene.height != main.height
                    || scene.getColorTexture().getFormat() != main.getColorTexture().getFormat()) {
                if (scene != null) scene.destroyBuffers();
                scene = new TextureTarget("Frameblend Output / original velocity view", main.width, main.height, true, main.getColorTexture().getFormat());
            }
            // Both views start with the same attachments. The normal view never
            // runs a velocity pass; the OBS view runs the original world renderer.
            copy(main, scene);
            scene.copyDepthFrom(main);
        } catch (Throwable failure) {
            RecordingShaderManager.hudReplayFailed(failure);
            render.run();
            return;
        }
        render.run();
        try {
            preEntityReached = false;
            inScene(() -> {
                render.run();
                if (!preEntityReached) throw new IllegalStateException("Original velocity pre-entity hook was not reached");
                VelocityShaderManager.applyDeferredIrisPreEntityVelocityOnly(singleBlur);
                if (!singleBlur) VelocityShaderManager.applyPostRenderVelocityOnly();
            });
            ready = true;
        } catch (Throwable failure) {
            ready = false;
            RecordingShaderManager.hudReplayFailed(failure);
        }
    }

    public static void beforeEntities(boolean singleBlur) {
        if (scenePass) { preEntityReached = true; VelocityShaderManager.applyPreEntityVelocityOnly(singleBlur); }
    }

    public static void renderHand(Runnable render) {
        render.run();
        if (!hasScene()) return;
        replay(() -> {
            RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(scene.getDepthTexture(), 0);
            render.run();
        });
    }

    public static void replay(Runnable render) {
        if (!hasScene()) return;
        try { inScene(render); }
        catch (Throwable failure) { ready = false; RecordingShaderManager.hudReplayFailed(failure); }
    }

    private static void inScene(Runnable render) {
        var renderer = (GameRendererAccessor)Minecraft.getInstance().gameRenderer;
        RenderTarget original = renderer.frameblendOutput$mainRenderTarget();
        boolean wasScenePass = scenePass;
        renderer.frameblendOutput$setMainRenderTarget(scene);
        scenePass = true;
        try { render.run(); }
        finally {
            scenePass = wasScenePass;
            renderer.frameblendOutput$setMainRenderTarget(original);
        }
    }

    static void copy(RenderTarget source, RenderTarget output) {
        if (source == output) return;
        RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(source.getColorTexture(), output.getColorTexture(),
                0, 0, 0, 0, 0, output.width, output.height);
    }
    static void modeChanged(net.frameblend.output.config.ConfigEntries.BlurAlgorithm mode) {
        if (mode == net.frameblend.output.config.ConfigEntries.BlurAlgorithm.FRAME_BLENDING) invalidate();
    }
    static void pause() { ready = false; VelocityShaderManager.clearFrameAllocator(); }
    static void invalidate() {
        if (scene != null) scene.destroyBuffers();
        VelocityShaderManager.invalidate();
        discard();
    }
    static void discard() { scene = null; ready = false; scenePass = false; }
}
