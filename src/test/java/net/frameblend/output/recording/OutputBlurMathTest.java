package net.frameblend.output.recording;

import net.frameblend.output.config.ConfigEntries;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.Test;
import static org.junit.Assert.*;

public class OutputBlurMathTest {
    @Test public void quantizedInputAtHighFpsDoesNotAlternateBetweenSharpAndSpikingBlur() {
        CameraMotion motion = new CameraMotion();
        Object world = new Object();
        Matrix4f identity = new Matrix4f();
        long now = 1_000_000_000L;
        long[] gaps = {350_000, 900_000, 450_000, 600_000, 800_000};
        double previousPosition = 0;
        int rawZeroFrames = 0, rawSpikes = 0, checked = 0;
        double squaredError = 0;
        for (int i = 0; i < 1200; i++) {
            long gap = gaps[i % gaps.length]; now += gap;
            double position = Math.floor((now - 1_000_000_000L) / 1_000_000.0) * .001;
            Matrix4f view = new Matrix4f().rotateY((float)position);
            motion.capture(world, now, view, identity, 30_000_000 + position, 0, 0);
            if (i > 50) {
                double velocity = motion.dx / motion.frameSeconds;
                assertEquals("Time-weighted position velocity at large world coordinates", 1, velocity, .04);
                squaredError += (velocity - 1) * (velocity - 1);
                double previousAngle = Math.atan2(motion.prevModelView.m20(), motion.prevModelView.m00());
                double currentAngle = Math.atan2(view.m20(), view.m00());
                assertEquals("Rotation blur must survive repeated mouse poses", 1, (currentAngle - previousAngle) / motion.frameSeconds, .04);
                double raw = (position - previousPosition) / (gap * 1e-9);
                if (raw == 0) rawZeroFrames++;
                if (raw > 2) rawSpikes++;
                assertTrue(motion.moving); checked++;
            }
            previousPosition = position;
        }
        assertTrue("Exercise repeated and amplified input deltas: " + rawZeroFrames + ", " + rawSpikes,
                checked > 1000 && rawZeroFrames > 100 && rawSpikes > 20);
        assertTrue("The fitted velocity's RMS error must stay below 2.5%", Math.sqrt(squaredError / checked) < .025);
        // A stopped camera settles within a single OBS interval.
        for (int i = 0; i < 18; i++) {
            now += 1_000_000;
            motion.capture(world, now, new Matrix4f().rotateY((float)previousPosition), identity, 30_000_000 + previousPosition, 0, 0);
        }
        assertFalse(motion.moving);
    }

    @Test public void unevenRenderCadenceDoesNotBiasAConstantVelocity() {
        CameraMotion motion = new CameraMotion();
        Object world = new Object();
        Matrix4f identity = new Matrix4f();
        long now = 1_000_000_000L;
        for (int i = 0; i < 200; i++) {
            now += new long[]{100_000, 150_000, 3_000_000}[i % 3];
            double position = (now - 1_000_000_000L) * 1e-9;
            motion.capture(world, now, identity, identity, position, 0, 0);
            if (i > 1) assertEquals(1, motion.dx / motion.frameSeconds, 1e-6);
        }
    }
    @Test public void exposureScalesWithStrengthAndOutputFps() {
        assertEquals(16_666_667L, BlurMath.exposureNanos(60, 1));
        assertEquals(33_333_333L, BlurMath.exposureNanos(60, 2));
        assertEquals(16_666_667L, BlurMath.exposureNanos(120, 2));
        var cfg = new ConfigEntries();
        cfg.blurAlgorithm = ConfigEntries.BlurAlgorithm.VELOCITY_BASED;
        assertEquals(2000.0 / 60, BlurMath.velocityStrength(cfg, 1.0 / 2000), 0.00001);
        cfg.refreshRateScaling = false;
        assertEquals(1, BlurMath.velocityStrength(cfg, 1.0 / 2000), 0);
        cfg.blurAlgorithm = ConfigEntries.BlurAlgorithm.HYBRID_BLENDING;
        assertEquals(1, BlurMath.velocityStrength(cfg, 1.0 / 2000), 0);
        assertEquals(1, BlurMath.velocityStrength(cfg, .04), 0);
        cfg.blurAlgorithm = ConfigEntries.BlurAlgorithm.VELOCITY_BASED;
        cfg.refreshRateScaling = true;
        assertEquals(1, BlurMath.velocityStrength(cfg, .04), 0);
    }

    @Test public void originalMatricesAndCameraCutsReset() {
        var motion = new CameraMotion();
        Object world = new Object();
        Matrix4f view = new Matrix4f().rotateX(0.1f), projection = new Matrix4f().perspective(1.2f, 16f/9, 0.1f, 1000);
        motion.capture(world, 1_000_000_000L, view, projection, 0, 0, 0);
        assertFalse(motion.moving);
        Matrix4f current = new Matrix4f(view).rotateY(0.2f);
        motion.capture(world, 1_001_000_000L, current, projection, 1, 0, 0);
        assertTrue(motion.moving);
        Vector4f point = new Vector4f(0.3f, 0.2f, 0.4f, 1);
        Vector4f original = new Matrix4f(current).invert().transform(new Matrix4f(projection).invert().transform(new Vector4f(point)));
        Vector4f optimized = motion.mvInverse.transform(motion.projInverse.transform(new Vector4f(point)));
        assertTrue(original.equals(optimized, 0.00001f));
        assertTrue(view.equals(motion.prevModelView, 0.00001f));
        assertTrue(projection.equals(motion.prevProjection, 0.00001f));
        motion.capture(new Object(), 1_002_000_000L, current, projection, 1, 0, 0);
        assertFalse(motion.moving);
        motion.capture(world, 1_003_000_000L, current, projection, 500, 0, 0);
        assertFalse(motion.moving);
        motion.reset();
        motion.capture(world, 1_004_000_000L, current, projection, 501, 0, 0);
        assertFalse(motion.moving);
    }
}
