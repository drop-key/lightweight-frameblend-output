package net.frameblend.output.recording;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.frameblend.output.config.ConfigEntries;
import net.frameblend.output.config.ConfigManager;
import net.frameblend.output.mixin.GameRendererAccessor;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.RemotePlayer;
import java.util.UUID;

/** A rendered-pixel regression: a player visible in-game must also be visible in OBS. */
public final class PlayerVisibilityGameTest implements FabricClientGameTest {
    private record Images(byte[] game, byte[] obs, int width, int height) { }
    @Override public void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            world.getClientLevel().waitForChunksRender();
            ReplayParityObserver parity=context.computeOnClient(mc -> new ReplayParityObserver());
            context.runOnClient(mc -> OutputMotionBlur.setReplayObserver(parity));
            RemotePlayer probe = context.computeOnClient(mc -> {
                var player = new RemotePlayer(mc.level,new GameProfile(UUID.fromString("a9a93485-d33a-45b0-a64f-a122db647904"),"OBS_Probe"));
                player.setId(5_000_001); player.setNoGravity(true);
                player.snapTo(mc.player.getX()+1.2,mc.player.getY(),mc.player.getZ()+4,180,0);
                player.setInvisible(true); mc.level.addEntity(player);
                var team=mc.level.getScoreboard().addPlayerTeam("fbo_visibility_probe");
                team.setNameTagVisibility(net.minecraft.world.scores.Team.Visibility.NEVER);
                mc.level.getScoreboard().addPlayerToTeam(player.getScoreboardName(),team);
                mc.player.setYRot(0); mc.player.setXRot(0); mc.player.setOldPosAndRot();
                return player;
            });
            for (var mode : new ConfigEntries.BlurAlgorithm[]{ConfigEntries.BlurAlgorithm.VELOCITY_BASED,ConfigEntries.BlurAlgorithm.HYBRID_BLENDING}) {
                for (var camera : new CameraType[]{CameraType.FIRST_PERSON,CameraType.THIRD_PERSON_BACK}) {
                    context.runOnClient(mc -> {
                        var cfg = ConfigManager.getConfig(); cfg.recordingOverlayEnabled=true; cfg.blurAlgorithm=mode;
                        cfg.motionBlurStrength=1; cfg.blurProfile=ConfigEntries.BlurProfile.UNIFORM;
                        mc.options.setCameraType(camera); probe.setInvisible(true);
                        RecordingShaderManager.pauseOutput();
                    });
                    context.waitTicks(4);
                    Images hidden = context.computeOnClient(mc -> capture());
                    context.runOnClient(mc -> probe.setInvisible(false));
                    context.waitTicks(4);
                    Images visible = context.computeOnClient(mc -> capture());
                    int gameChanges = changedPixels(hidden.game,visible.game,visible.width,visible.height);
                    int obsChanges = changedPixels(hidden.obs,visible.obs,visible.width,visible.height);
                    System.out.println("[FBO TEST] Player visibility " + mode + "/" + camera + ": game=" + gameChanges + ", OBS=" + obsChanges + " changed pixels");
                    if (gameChanges < 80) throw new AssertionError("Player fixture is not clearly visible in the normal game image");
                    if (obsChanges < Math.max(80,gameChanges/4)) throw new AssertionError("Visible player is missing from OBS: game="+gameChanges+", OBS="+obsChanges);
                }
            }
            context.runOnClient(mc -> { OutputMotionBlur.setReplayObserver(null);parity.close();ConfigManager.getConfig().recordingOverlayEnabled=false; RecordingShaderManager.pauseOutput(); });
        }
    }
    private static Images capture() {
        try {
            var main=((GameRendererAccessor)net.minecraft.client.Minecraft.getInstance().gameRenderer).frameblendOutput$mainRenderTarget();
            if (!OutputMotionBlur.hasScene()) throw new AssertionError("OBS scene did not render");
            return new Images(read(main),read(OutputMotionBlur.source(main)),main.width,main.height);
        } catch (Exception e) { throw new AssertionError("Could not capture visibility test pixels",e); }
    }
    private static byte[] read(RenderTarget target) throws Exception {
        var device=RenderSystem.getDevice();
        var buffer=device.createBuffer(() -> "Player visibility verification",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,target.width*target.height*4L);
        var encoder=device.createCommandEncoder();
        encoder.copyTextureToBuffer(target.getColorTexture(),buffer,0,()->{},0);
        try (var fence=encoder.createFence()) {
            encoder.submit();
            if (!fence.awaitCompletion(5_000_000_000L)) throw new AssertionError("Image comparison GPU timeout");
        }
        try (var mapped=buffer.map(true,false)) { byte[] result=new byte[target.width*target.height*4];mapped.data().get(result);return result; }
        finally { buffer.close(); }
    }
    private static int changedPixels(byte[] before,byte[] after,int width,int height) {
        int count=0;
        for (int y=height*3/10;y<height*8/10;y++) for (int x=width/5;x<width*4/5;x++) {
            int p=(y*width+x)*4;
            for (int c=0;c<3;c++) if (Math.abs(Byte.toUnsignedInt(before[p+c])-Byte.toUnsignedInt(after[p+c]))>8) { count++;break; }
        }
        return count;
    }
}
