package net.frameblend.output.recording;

import java.util.concurrent.atomic.AtomicLong;

/** Invalidates same-frame terrain reuse when resident geometry changes. */
public final class TerrainRenderEpoch {
    private static final AtomicLong changes = new AtomicLong();

    private TerrainRenderEpoch() {}

    public static long epoch() { return changes.get(); }

    public static void markChanged() { changes.incrementAndGet(); }
}
