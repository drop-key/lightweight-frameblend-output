package net.frameblend.output.recording;

final class BlurMath {
    private BlurMath() {}
    static long exposureNanos(int outputFps, float strength) {
        return Math.max(1L, Math.round(1_000_000_000.0 * strength / outputFps));
    }
}
