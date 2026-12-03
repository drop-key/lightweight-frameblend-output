package net.frameblend.output.recording;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** CPU copies of the camera sample time and the projection uploaded for this world pass. */
final class RenderedCameraFrame {
    private final Matrix4f projection = new Matrix4f();
    private boolean projectionReady;
    private long sampleNanos;
    void sampled(long now) { sampleNanos = now; }
    void beginWorld() { projectionReady = false; }
    void projection(Matrix4fc value) { projection.set(value); projectionReady = true; }
    void copyProjection(Matrix4f destination) { if (projectionReady) destination.set(projection); }
    long consumeSampleTime(long fallback) {
        long result = sampleNanos;
        sampleNanos = 0;
        return result != 0 && result <= fallback && fallback - result < 1_000_000_000L ? result : fallback;
    }
    void reset() { projectionReady = false; sampleNanos = 0; }
}
