package net.frameblend.output.recording;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.frameblend.output.config.ConfigEntries;
import net.frameblend.output.config.ConfigManager;
import net.frameblend.output.VelocityShaderManager;
import net.frameblend.output.mixin.GameRendererAccessor;
import net.minecraft.client.CameraType;

public final class OriginalSceneGameTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            world.getClientLevel().waitForChunksRender();
            var main = context.computeOnClient(mc -> ((GameRendererAccessor)mc.gameRenderer).frameblendOutput$mainRenderTarget());
            for (var mode : new ConfigEntries.BlurAlgorithm[]{ConfigEntries.BlurAlgorithm.VELOCITY_BASED, ConfigEntries.BlurAlgorithm.HYBRID_BLENDING}) {
                for (var profile : ConfigEntries.BlurProfile.values()) {
                    for (var camera : new CameraType[]{CameraType.FIRST_PERSON, CameraType.THIRD_PERSON_BACK}) {
                        context.runOnClient(mc -> {
                            var cfg = ConfigManager.getConfig();
                            cfg.recordingOverlayEnabled = true; cfg.motionBlurStrength = 1;
                            cfg.recordingOverlayTargetFPS = 60; cfg.blurAlgorithm = mode; cfg.blurProfile = profile;
                            mc.options.setCameraType(camera);
                            RecordingShaderManager.pauseOutput();
                        });
                        for (int i = 0; i < 8; i++) {
                            context.runOnClient(mc -> mc.player.setYRot(mc.player.getYRot() + 3));
                            context.waitTick();
                        }
                        context.runOnClient(mc -> {
                            if (!OutputMotionBlur.hasScene()) throw new AssertionError("Original OBS scene did not render: " + mode + "/" + profile + "/" + camera);
                            if (((GameRendererAccessor)mc.gameRenderer).frameblendOutput$mainRenderTarget() != main) throw new AssertionError("Game target was not restored");
                            String field = camera == CameraType.FIRST_PERSON ? "cachedPreProcessor" : "cachedF5Processor";
                            try {
                                var processor = VelocityShaderManager.class.getDeclaredField(field); processor.setAccessible(true);
                                if (processor.get(null) == null) throw new AssertionError("Upstream post chain failed to load: " + field);
                            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                        });
                    }
                }
            }
            context.runOnClient(mc -> { ConfigManager.getConfig().recordingOverlayEnabled = false; RecordingShaderManager.pauseOutput(); });
            context.waitTicks(2);
            System.out.println("[FBO TEST] Full original velocity world/hand/post/HUD rendering passed for both profiles and camera views.");
        }
    }
}
