package net.frameblend.output.recording;

import org.joml.Matrix4f;
import org.junit.Test;
import static org.junit.Assert.*;

public class RenderedCameraFrameTest {
    @Test public void blurUsesTheProjectionActuallyUploadedIncludingViewEffects() {
        var frame = new RenderedCameraFrame();
        var base = new Matrix4f().perspective(1.2f, 16f/9, 1000, .05f, true);
        var rendered = new Matrix4f(base).rotateZ(.03f).translate(.01f, .02f, 0);
        var destination = new Matrix4f(base);
        frame.beginWorld(); frame.projection(rendered); frame.copyProjection(destination);
        assertTrue(rendered.equals(destination));
        assertFalse(base.equals(destination));
        rendered.identity();
        frame.copyProjection(destination);
        assertFalse("Keep a CPU copy instead of a mutable render temporary", rendered.equals(destination));
        frame.beginWorld(); destination.set(base); frame.copyProjection(destination);
        assertTrue("Missing/replaced hooks must not reuse a previous frame's projection", base.equals(destination));
    }

    @Test public void sampleTimestampIsConsumedOnceAndStaleOrFutureSamplesUseTheFallback() {
        var frame = new RenderedCameraFrame();
        frame.sampled(1_000_000_000L);
        assertEquals(1_000_000_000L, frame.consumeSampleTime(1_004_000_000L));
        assertEquals(1_005_000_000L, frame.consumeSampleTime(1_005_000_000L));
        frame.sampled(2_000_000_000L);
        assertEquals(1_900_000_000L, frame.consumeSampleTime(1_900_000_000L));
        frame.sampled(1_000_000_000L);
        assertEquals(3_000_000_000L, frame.consumeSampleTime(3_000_000_000L));
        frame.sampled(1_000_000_000L); frame.reset();
        assertEquals(1_001_000_000L, frame.consumeSampleTime(1_001_000_000L));
    }
}
