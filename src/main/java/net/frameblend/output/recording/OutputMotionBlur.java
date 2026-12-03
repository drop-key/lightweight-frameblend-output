package net.frameblend.output.recording;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.frameblend.output.VelocityShaderManager;
import net.frameblend.output.mixin.GameRendererAccessor;
import net.minecraft.client.Minecraft;

/** Destination routing for the unmodified upstream velocity passes. */
public final class OutputMotionBlur {
    private static RenderTarget scene, referenceScene;
    private static boolean ready, scenePass, preEntityReached, referencePass;
    private static ReplayObserver observer;
    private static boolean captureBaseActive, baseCaptured, basePreBlurred;
    private static final TerrainVisibilityTracker terrainVisibility = new TerrainVisibilityTracker();
    private static long baseEpoch;
    public static void observeTerrainVisibility(float visibility) { if (captureBaseActive) terrainVisibility.observe(visibility); }
    private static long reusedBases, preparedBases;
    public static long preparedBases() { return preparedBases; }
    public static long reusedBases() { return reusedBases; }
    public static boolean reuseWorldBase() { return baseCaptured && scenePass && !referencePass; }
    public interface ReplayObserver {
        default void startFrame() {}
        default void beforeBaseCopy() {}
        default void afterBaseCopy() {}
        void before(boolean reference);
        void after(boolean reference);
        void compare(RenderTarget actual, RenderTarget expected);
    }
    public static void setReplayObserver(ReplayObserver value) { observer = value; }
    public static boolean validatingReplay() { return observer != null; }
    public static boolean isReferencePass() { return referencePass; }
    public static boolean optimizeReplay() {
        return !referencePass && !SpoutFrameSender.isOpenGlBackend()
                && !Boolean.getBoolean("frameblendoutput.fullReplay")
                && !net.frameblend.output.util.IrisCompat.isShaderPackInUse();
    }

    public static void startFrame() { ready = false; baseCaptured = false; basePreBlurred = false; captureBaseActive = false; }
    public static boolean isScenePass() { return scenePass; }
    public static boolean hasScene() { return ready && scene != null; }
    static RenderTarget source(RenderTarget sharp) { return hasScene() ? scene : sharp; }

    public static void renderWorld(RenderTarget main, boolean singleBlur, Runnable render) {
        ready = false;
        if (observer != null) observer.startFrame();
        try {
            RecordingShaderManager.prepareOutputSize(main.width, main.height);
            if (scene == null || scene.width != main.width || scene.height != main.height
                    || scene.getColorTexture().getFormat() != main.getColorTexture().getFormat()) {
                if (scene != null) scene.destroyBuffers();
                scene = new TextureTarget("Frameblend Output / original velocity view", main.width, main.height, true, main.getColorTexture().getFormat());
            }
            // Vanilla clears both attachments at the start of each world view.
            // Preserve the initial image for shader packs, whose render stages may differ.
            if (!optimizeReplay()) { copy(main, scene); scene.copyDepthFrom(main); }
            if (observer != null) {
                if (referenceScene == null || referenceScene.width != main.width || referenceScene.height != main.height) {
                    if (referenceScene != null) referenceScene.destroyBuffers();
                    referenceScene = new TextureTarget("Frameblend Output / reference verification",main.width,main.height,true,main.getColorTexture().getFormat());
                }
                copy(main,referenceScene); referenceScene.copyDepthFrom(main);
            }
        } catch (Throwable failure) {
            RecordingShaderManager.hudReplayFailed(failure);
            render.run();
            return;
        }
        captureBaseActive = optimizeReplay() && !Boolean.getBoolean("frameblendoutput.fullWorldBase");
        terrainVisibility.reset();
        baseEpoch = TerrainRenderEpoch.epoch();
        try { render.run(); }
        finally { captureBaseActive = false; }
        baseCaptured &= terrainVisibility.canReuse() && baseEpoch == TerrainRenderEpoch.epoch();
        try {
            preEntityReached = false;
            inScene(() -> {
                if (observer != null) observer.before(false);
                render.run();
                if (!preEntityReached) throw new IllegalStateException("Original velocity pre-entity hook was not reached");
                VelocityShaderManager.applyDeferredIrisPreEntityVelocityOnly(singleBlur);
                if (!singleBlur) VelocityShaderManager.applyPostRenderVelocityOnly();
                if (observer != null) observer.after(false);
            });
            ready = true;
            if (baseCaptured) { reusedBases++; if (basePreBlurred) preparedBases++; }
        } catch (Throwable failure) {
            ready = false;
            RecordingShaderManager.hudReplayFailed(failure);
        }
        if (ready && observer != null) {
            referencePass = true;
            try {
                inTarget(referenceScene, () -> {
                    observer.before(true);
                    render.run();
                    VelocityShaderManager.applyDeferredIrisPreEntityVelocityOnly(singleBlur);
                    if (!singleBlur) VelocityShaderManager.applyPostRenderVelocityOnly();
                    observer.after(true);
                });
                observer.compare(scene,referenceScene);
            } finally { referencePass = false; }
        }
    }

    public static void beforeEntities(boolean singleBlur) {
        if (captureBaseActive && terrainVisibility.canReuse() && !scenePass && baseEpoch == TerrainRenderEpoch.epoch()) {
            try {
                var main = net.frameblend.output.util.ClientRenderTargets.getMain(Minecraft.getInstance());
                if (observer != null) observer.beforeBaseCopy();
                basePreBlurred = VelocityShaderManager.prepareSceneBase(main, scene, singleBlur);
                if (!basePreBlurred) copy(main, scene);
                scene.copyDepthFrom(main);
                if (observer != null) observer.afterBaseCopy();
                baseCaptured = true;
            } catch (RuntimeException unavailable) { baseCaptured = false; }
        }
        if (scenePass) {
            preEntityReached = true;
            if (!reuseWorldBase() || !basePreBlurred) VelocityShaderManager.applyPreEntityVelocityOnly(singleBlur);
        }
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

    private static void inScene(Runnable render) { inTarget(scene,render); }
    private static void inTarget(RenderTarget target, Runnable render) {
        var renderer = (GameRendererAccessor)Minecraft.getInstance().gameRenderer;
        RenderTarget original = renderer.frameblendOutput$mainRenderTarget();
        boolean wasScenePass = scenePass;
        renderer.frameblendOutput$setMainRenderTarget(target);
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
        if (referenceScene != null) referenceScene.destroyBuffers();
        VelocityShaderManager.invalidate();
        discard();
    }
    static void discard() { scene = referenceScene = null; ready = false; scenePass = false; }
}
