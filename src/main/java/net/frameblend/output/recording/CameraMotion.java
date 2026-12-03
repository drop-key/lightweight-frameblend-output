package net.frameblend.output.recording;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import java.util.ArrayDeque;
import java.util.Arrays;

/** Camera motion measured in time, independently of render/input polling cadence. */
final class CameraMotion {
    final Matrix4f mvInverse = new Matrix4f(), projInverse = new Matrix4f();
    final Matrix4f prevModelView = new Matrix4f(), prevProjection = new Matrix4f();
    private final ArrayDeque<Pose> poses = new ArrayDeque<>(), pool = new ArrayDeque<>();
    private final double[] moment = new double[35];
    private final float[] previousView = new float[16], previousProjection = new float[16];
    private Object world;
    private long previousNanos;
    private double x, y, z;
    long motionWindowNanos = 16_666_667L;
    float dx, dy, dz;
    double frameSeconds = 1.0 / 60;
    boolean moving;

    void capture(Object currentWorld, long now, Matrix4fc view, Matrix4fc projection, double cx, double cy, double cz) {
        double distanceSquared = (cx-x)*(cx-x) + (cy-y)*(cy-y) + (cz-z)*(cz-z);
        boolean continuous = world == currentWorld && previousNanos != 0 && now > previousNanos
                && now - previousNanos < 1_000_000_000L && distanceSquared < 4096;
        if (!continuous) clearHistory();
        frameSeconds = continuous ? (now - previousNanos) * 1.0e-9 : 1.0 / 60;
        Pose current = pool.pollFirst();
        if (current == null) current = new Pose();
        current.set(now, view, projection, cx, cy, cz);
        poses.addLast(current);
        long start = now - motionWindowNanos;
        // Retain every camera sample in the interval and one boundary sample.
        while (poses.size() > 1) {
            Pose first = poses.removeFirst();
            if (poses.getFirst().nanos > start) { poses.addFirst(first); break; }
            pool.addLast(first);
        }
        prevModelView.set(view); prevProjection.set(projection);
        dx = dy = dz = 0;
        if (continuous && poses.size() > 1) fitMotion(current, Math.max(start, poses.getFirst().nanos));
        mvInverse.set(view).invert(); projInverse.set(projection).invert();
        moving = continuous && (dx != 0 || dy != 0 || dz != 0 || !prevModelView.equals(view) || !prevProjection.equals(projection));
        if (!mvInverse.isFinite() || !projInverse.isFinite() || !prevModelView.isFinite() || !prevProjection.isFinite()) moving = false;
        world = currentWorld; previousNanos = now;
        x = cx; y = cy; z = cz;
    }

    private void fitMotion(Pose current, long start) {
        Arrays.fill(moment, 0);
        double duration = current.nanos - start;
        var iterator = poses.iterator();
        Pose before = iterator.next();
        while (iterator.hasNext()) {
            Pose after = iterator.next();
            long left = Math.max(start, before.nanos);
            double fraction = (double)(left - before.nanos) / (after.nanos - before.nanos);
            double u = (left - start) / duration, du = (after.nanos - left) / duration;
            // Exact integral of (u - 1/2) * pose(u) over a linear segment.
            // Time weighting prevents short render frames from dominating.
            double a = du * ((u - .5) / 2 + du / 6);
            double b = du * ((u - .5) / 2 + du / 3);
            for (int i = 0; i < 32; i++) {
                double first = before.matrices[i] - (double)current.matrices[i];
                double last = after.matrices[i] - (double)current.matrices[i];
                moment[i] += a * (first + fraction * (last - first)) + b * last;
            }
            double[] firstPosition = before.position, lastPosition = after.position;
            for (int i = 0; i < 3; i++) {
                double first = firstPosition[i] - current.position[i], last = lastPosition[i] - current.position[i];
                moment[32+i] += a * (first + fraction * (last - first)) + b * last;
            }
            before = after;
        }
        // Supply a one-render-frame displacement to the unchanged upstream
        // shaders/scaling math, rather than changing the game's camera pose.
        double scale = 12 * frameSeconds * 1.0e9 / duration;
        for (int i = 0; i < 16; i++) {
            previousView[i] = (float)(current.matrices[i] - moment[i] * scale);
            previousProjection[i] = (float)(current.matrices[16+i] - moment[16+i] * scale);
        }
        prevModelView.set(previousView); prevProjection.set(previousProjection);
        dx = (float)(moment[32] * scale); dy = (float)(moment[33] * scale); dz = (float)(moment[34] * scale);
    }

    private void clearHistory() { pool.addAll(poses); poses.clear(); }
    void reset() { world = null; previousNanos = 0; moving = false; clearHistory(); }

    private static final class Pose {
        final float[] matrices = new float[32];
        final double[] position = new double[3];
        long nanos;
        void set(long now, Matrix4fc view, Matrix4fc projection, double x, double y, double z) {
            nanos = now;
            view.get(matrices);
            for (int column = 0; column < 4; column++) for (int row = 0; row < 4; row++) matrices[16+column*4+row] = projection.get(column, row);
            position[0] = x; position[1] = y; position[2] = z;
        }
    }
}
