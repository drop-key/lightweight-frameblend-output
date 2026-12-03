package net.frameblend.output.recording;

import net.frameblend.output.shader.BlurStrengthCalculator;
import net.frameblend.output.shader.CameraState;
import org.joml.Matrix4f;
import org.junit.Test;
import static org.junit.Assert.*;

public class OutputBlurMathTest {
    @Test public void originalScalingUsesDisplayRefreshRatherThanObsFps() {
        var calculator = new BlurStrengthCalculator();
        var result = calculator.calculate(1, 1800, 360, true);
        assertEquals(5, result.strength(), 0); assertEquals(500, result.sampleAmount());
        var unscaled = calculator.calculate(1.5f, 1800, 360, false);
        assertEquals(1.5f, unscaled.strength(), 0); assertEquals(100, unscaled.sampleAmount());
        assertEquals(1, calculator.calculate(1, 100, 360, true).strength(), 0);
    }
    @Test public void originalCameraStateUsesExactlyTheProvidedPreviousFrame() {
        var state = new CameraState();
        Matrix4f current = new Matrix4f().rotateX(.1f).rotateY(.2f), previous = new Matrix4f().rotateY(.1f);
        var projection = new Matrix4f().perspective(1.2f,16f/9,1000,.05f,true);
        state.setFrame(current,previous,projection,projection,.1f,.2f,.3f);
        assertTrue(previous.equals(state.getPrevModelView()));
        assertTrue(projection.equals(state.getPrevProjection()));
        assertTrue(new Matrix4f(current).invert().equals(state.getMvInverse(),1e-6f));
        assertEquals(.1f,state.getDx(),0);
    }
    @Test public void optimizedFrameBlendExposureIsRetained() {
        assertEquals(16_666_667L,BlurMath.exposureNanos(60,1));
        assertEquals(33_333_333L,BlurMath.exposureNanos(60,2));
    }
}
