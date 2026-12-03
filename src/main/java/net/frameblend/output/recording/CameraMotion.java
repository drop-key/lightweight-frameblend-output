package net.frameblend.output.recording;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** Original per-frame camera state, with resets across world changes and cuts. */
final class CameraMotion {
    final Matrix4f mvInverse = new Matrix4f(), projInverse = new Matrix4f();
    final Matrix4f prevModelView = new Matrix4f(), prevProjection = new Matrix4f();
    private final Matrix4f lastView = new Matrix4f(), lastProjection = new Matrix4f();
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
        frameSeconds = continuous ? (now - previousNanos) * 1.0e-9 : 1.0 / 60;
        dx = continuous ? (float)(cx - x) : 0;
        dy = continuous ? (float)(cy - y) : 0;
        dz = continuous ? (float)(cz - z) : 0;
        moving = continuous && (dx != 0 || dy != 0 || dz != 0 || !lastView.equals(view) || !lastProjection.equals(projection));
        prevModelView.set(continuous ? lastView : view);
        prevProjection.set(continuous ? lastProjection : projection);
        mvInverse.set(view).invert();
        projInverse.set(projection).invert();
        if (!mvInverse.isFinite() || !projInverse.isFinite() || !prevModelView.isFinite() || !prevProjection.isFinite()) moving = false;
        lastView.set(view); lastProjection.set(projection);
        world = currentWorld; previousNanos = now;
        x = cx; y = cy; z = cz;
    }

    void reset() { world = null; previousNanos = 0; moving = false; }
}
