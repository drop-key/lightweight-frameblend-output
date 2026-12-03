package net.frameblend.output.recording;

/** Reuse needs positive visibility evidence; custom renderers may supply none. */
final class TerrainVisibilityTracker {
    private boolean observed, mature;
    void reset() { observed = false; mature = true; }
    void observe(float visibility) { observed = true; mature &= visibility == 1.0f; }
    boolean canReuse() { return observed && mature; }
}
