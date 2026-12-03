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
            var origin=context.computeOnClient(mc -> mc.player.blockPosition());
            world.getServer().runOnServer(server -> {
                var level=server.overworld();
                for(int x=-4;x<=4;x++) for(int z=4;z<=12;z++) {
                    level.setBlockAndUpdate(origin.offset(x,-1,z),net.minecraft.world.level.block.Blocks.WATER.defaultBlockState());
                }
                level.setBlockAndUpdate(origin.offset(2,0,6),net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
                level.setBlockAndUpdate(origin.offset(-2,0,6),net.minecraft.world.level.block.Blocks.GLOWSTONE.defaultBlockState());
                for(int y=0;y<3;y++) level.setBlockAndUpdate(origin.offset(0,y,8),net.minecraft.world.level.block.Blocks.GLASS.defaultBlockState());
            });
            context.waitTicks(2);
            world.getClientLevel().waitForChunksRender();
            boolean sodium=net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("sodium");
            long preparedBasesBefore=OutputMotionBlur.preparedBases();
            long reusedBasesBefore=OutputMotionBlur.reusedBases();
            long directPassesBefore=net.frameblend.output.shader.VelocityPassRenderer.completedPasses();
            ReplayParityObserver parity=context.computeOnClient(mc -> new ReplayParityObserver());
            context.runOnClient(mc -> OutputMotionBlur.setReplayObserver(parity));
            var main = context.computeOnClient(mc -> ((GameRendererAccessor)mc.gameRenderer).frameblendOutput$mainRenderTarget());
            for (var mode : new ConfigEntries.BlurAlgorithm[]{ConfigEntries.BlurAlgorithm.VELOCITY_BASED, ConfigEntries.BlurAlgorithm.HYBRID_BLENDING}) {
                for (var profile : ConfigEntries.BlurProfile.values()) {
                    for (var camera : new CameraType[]{CameraType.FIRST_PERSON, CameraType.THIRD_PERSON_BACK}) {
                        context.runOnClient(mc -> {
                            parity.label(mode+"/"+profile+"/"+camera);
                            var cfg = ConfigManager.getConfig();
                            cfg.recordingOverlayEnabled = true; cfg.motionBlurStrength = 1;
                            cfg.recordingOverlayTargetFPS = 60; cfg.blurAlgorithm = mode; cfg.blurProfile = profile;
                            mc.options.setCameraType(camera);
                            RecordingShaderManager.pauseOutput();
                        });
                        for (int i = 0; i < 16; i++) {
                            final int step=i;
                            context.runOnClient(mc -> {
                                mc.player.setYRot(mc.player.getYRot() + (step<8?3:-3));
                                mc.player.setXRot((float)Math.sin(step*.3)*12);
                                mc.player.setPos(mc.player.getX()+(step%2==0?.02:-.02),mc.player.getY(),mc.player.getZ());
                            });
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
            if (!SpoutFrameSender.isOpenGlBackend() && !Boolean.getBoolean("frameblendoutput.fullReplay") && !Boolean.getBoolean("frameblendoutput.originalVelocityPasses") && net.frameblend.output.shader.VelocityPassRenderer.completedPasses() <= directPassesBefore) throw new AssertionError("Direct velocity passes were not exercised");
            if (!sodium && !SpoutFrameSender.isOpenGlBackend() && !Boolean.getBoolean("frameblendoutput.fullReplay") && !Boolean.getBoolean("frameblendoutput.fullWorldBase") && OutputMotionBlur.reusedBases() <= reusedBasesBefore) throw new AssertionError("Shared world base was never exercised");
            if (OutputMotionBlur.reusedBases()>reusedBasesBefore && OutputMotionBlur.preparedBases()<=preparedBasesBefore) throw new AssertionError("Direct pre-entity destination was not exercised");
            if (sodium && OutputMotionBlur.reusedBases()!=reusedBasesBefore) throw new AssertionError("Sodium terrain was shared without vanilla visibility evidence");
            System.out.println("[FBO TEST] Shared world base exercised in "+(OutputMotionBlur.reusedBases()-reusedBasesBefore)+" frames.");
            context.runOnClient(mc -> { OutputMotionBlur.setReplayObserver(null);parity.close();ConfigManager.getConfig().recordingOverlayEnabled = false; RecordingShaderManager.pauseOutput(); });
            context.waitTicks(2);
            System.out.println("[FBO TEST] Full original velocity world/hand/post/HUD rendering passed for both profiles and camera views.");
        }
    }
}
