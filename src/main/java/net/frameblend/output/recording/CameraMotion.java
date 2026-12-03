package net.frameblend.output.recording;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** Camera-only state: no copies, inversions or reflection when velocity is off. */
final class CameraMotion {
    final Matrix4f inverseViewProjection = new Matrix4f();
    final Matrix4f previousViewProjection = new Matrix4f();
    private final Matrix4f previousView = new Matrix4f(), previousProjection = new Matrix4f();
    private Object world;
    private long previousNanos;
    private double x, y, z;
    float dx, dy, dz;
    double frameSeconds = 1.0 / 60;
    boolean moving;

    void capture(Object currentWorld, long now, Matrix4fc view, Matrix4fc projection, double cx, double cy, double cz) {
        double distanceSquared = (cx-x)*(cx-x) + (cy-y)*(cy-y) + (cz-z)*(cz-z);
        boolean continuous = world == currentWorld && previousNanos != 0 && now > previousNanos
                && now - previousNanos < 1_000_000_000L && distanceSquared < 4096;
        dx = continuous ? (float)(cx - x) : 0;
        dy = continuous ? (float)(cy - y) : 0;
        dz = continuous ? (float)(cz - z) : 0;
        frameSeconds = continuous ? (now - previousNanos) * 1.0e-9 : 1.0 / 60;
        moving = continuous && (distanceSquared > 1.0e-12 || !previousView.equals(view, 1.0e-6f)
                || !previousProjection.equals(projection, 1.0e-6f));
        previousViewProjection.set(continuous ? previousProjection : projection).mul(continuous ? previousView : view);
        inverseViewProjection.set(projection).mul(view).invert();
        if (!inverseViewProjection.isFinite() || !previousViewProjection.isFinite()) moving = false;
        previousView.set(view);
        previousProjection.set(projection);
        world = currentWorld;
        previousNanos = now;
        x = cx; y = cy; z = cz;
    }

    void reset() { world = null; previousNanos = 0; moving = false; }
}
