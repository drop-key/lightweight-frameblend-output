package net.frameblend.output.recording;

import org.junit.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.Assert.*;

public class OriginalSourceParityTest {
    private static String text(String path) throws Exception { return Files.readString(Path.of(path)).replace("\r\n","\n"); }
    @Test public void cameraTimingAndStrengthAreCopiedFromUpstream() throws Exception {
        for (String file : new String[]{"shader/CameraState.java","shader/FrameTimer.java","shader/BlurStrengthCalculator.java","MonitorInfoProvider.java"}) {
            assertEquals(file,text("src/test/resources/velocity-reference/core/"+file).replace("net.natural.motionblur","net.frameblend.output"),
                    text("src/main/java/net/frameblend/output/"+file));
        }
    }
    @Test public void upstreamPostChainsAreUnchangedApartFromTheAssetNamespace() throws Exception {
        for (String name : new String[]{"velocity_pre","velocity_post","velocity_f5","velocity_pre_iris_deferred"}) {
            assertEquals(name,text("src/test/resources/velocity-reference/"+name+".json").replace("naturalmotionblur:","frameblendoutput:"),
                    text("src/main/resources/assets/frameblendoutput/post_effect/"+name+".json"));
        }
    }

    @Test public void upstreamVelocityShadersAreUnmodified() throws Exception {
        for (String name : new String[]{"velocity_pre","velocity_post","velocity_f5","velocity_pre_iris_deferred"}) {
            assertEquals(name,Files.readString(Path.of("src/test/resources/velocity-reference/"+name+".fsh")).replace("\r\n","\n"),
                    Files.readString(Path.of("src/main/resources/assets/frameblendoutput/shaders/post/"+name+".fsh")).replace("\r\n","\n"));
        }
    }
}
