package net.frameblend.output.recording;

import net.frameblend.output.config.ConfigEntries;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.Test;
import static org.junit.Assert.*;

public class OutputBlurMathTest {
    @Test public void velocityUsesTheImmediatelyPreviousFrameWithoutSmoothing() {
        CameraMotion motion = new CameraMotion();
        Object world = new Object();
        Matrix4f identity = new Matrix4f();
        motion.capture(world, 1_000_000_000L, identity, identity, 0, 0, 0);
        motion.capture(world, 1_001_000_000L, identity, identity, .001, 0, 0);
        assertTrue(motion.moving);
        assertEquals(.001, motion.dx, 1e-8);
        assertEquals(.001, motion.frameSeconds, 1e-10);
        motion.capture(world, 1_001_500_000L, identity, identity, .001, 0, 0);
        assertFalse("The original algorithm has no camera history tail", motion.moving);
        assertEquals(0, motion.dx, 0);
        motion.capture(world, 1_002_000_000L, identity, identity, .002, 0, 0);
        assertEquals(.001, motion.dx, 1e-8);
        assertEquals(.0005, motion.frameSeconds, 1e-10);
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
