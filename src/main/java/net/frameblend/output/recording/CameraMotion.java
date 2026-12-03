package net.frameblend.output.recording;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** Camera-only state: no copies, inversions or reflection when velocity is off. */
final class CameraMotion {
    final Matrix4f inverseViewProjection = new Matrix4f();
    final Matrix4f previousViewProjection = new Matrix4f();
    private static final int CAPACITY = 64;
    private final Pose[] poses = new Pose[CAPACITY];
    private int first, count;
    private Object world;
    private long previousNanos;
    private double x, y, z;
    long samplingWindowNanos = 8_000_000L;
    float dx, dy, dz;
    double frameSeconds = 1.0 / 60;
    double renderFrameSeconds = 1.0 / 60;
    boolean moving;

    CameraMotion() { for (int i = 0; i < CAPACITY; i++) poses[i] = new Pose(); }

    void capture(Object currentWorld, long now, Matrix4fc view, Matrix4fc projection, double cx, double cy, double cz) {
        double distanceSquared = (cx-x)*(cx-x) + (cy-y)*(cy-y) + (cz-z)*(cz-z);
        boolean continuous = world == currentWorld && previousNanos != 0 && now > previousNanos
                && now - previousNanos < 1_000_000_000L && distanceSquared < 4096;
        if (!continuous) { first = 0; count = 0; }
        renderFrameSeconds = continuous ? (now - previousNanos) * 1.0e-9 : 1.0 / 60;
        // Keep a short time window rather than amplifying each individual
        // render delta. Repeated input/extraction poses then fade naturally
        // instead of alternating between zero blur and a doubled velocity.
        long start = now - samplingWindowNanos;
        while (count > 1 && poses[(first + 1) % CAPACITY].nanos <= start) {
            first = (first + 1) % CAPACITY; count--;
        }
        Pose reference = count > 0 ? poses[first] : null;
        dx = reference != null ? (float)(cx - reference.x) : 0;
        dy = reference != null ? (float)(cy - reference.y) : 0;
        dz = reference != null ? (float)(cz - reference.z) : 0;
        frameSeconds = reference != null ? (now - reference.nanos) * 1.0e-9 : 1.0 / 60;
        moving = reference != null && (dx*dx + dy*dy + dz*dz > 1.0e-12 || !reference.view.equals(view, 1.0e-6f)
                || !reference.projection.equals(projection, 1.0e-6f));
        previousViewProjection.set(reference != null ? reference.projection : projection).mul(reference != null ? reference.view : view);
        inverseViewProjection.set(projection).mul(view).invert();
        if (!inverseViewProjection.isFinite() || !previousViewProjection.isFinite()) moving = false;
        if (count == CAPACITY) { first = (first + 1) % CAPACITY; count--; }
        Pose next = poses[(first + count++) % CAPACITY];
        next.view.set(view); next.projection.set(projection);
        next.nanos = now; next.x = cx; next.y = cy; next.z = cz;
        world = currentWorld;
        previousNanos = now;
        x = cx; y = cy; z = cz;
    }

    void reset() { world = null; previousNanos = 0; moving = false; first = count = 0; }

    private static final class Pose {
        final Matrix4f view = new Matrix4f(), projection = new Matrix4f();
        long nanos;
        double x, y, z;
    }
}
