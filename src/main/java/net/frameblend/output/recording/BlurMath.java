package net.frameblend.output.recording;

import net.frameblend.output.config.ConfigEntries;

/** Exposure math is independent of the transport and never caps temporal samples. */
final class BlurMath {
    private BlurMath() {}

    static long exposureNanos(int outputFps, float strength) {
        return Math.max(1L, Math.round(1_000_000_000.0 * strength / outputFps));
    }

    static float velocityStrength(ConfigEntries config, double frameSeconds) {
        return velocityStrength(config, frameSeconds, frameSeconds);
    }

    static float velocityStrength(ConfigEntries config, double frameSeconds, double renderFrameSeconds) {
        double ratio = 1.0 / (frameSeconds * config.recordingOverlayTargetFPS);
        if (config.blurAlgorithm == ConfigEntries.BlurAlgorithm.HYBRID_BLENDING) {
            // Temporal integration supplies the remaining exposure; only fill
            // the interval between consecutive source frames with velocity.
            double renderRatio = 1.0 / (renderFrameSeconds * config.recordingOverlayTargetFPS);
            return (float)(Math.min(1.0, config.motionBlurStrength * renderRatio) * renderFrameSeconds / frameSeconds);
        }
        return (float)(config.motionBlurStrength * (config.refreshRateScaling ? ratio : renderFrameSeconds / frameSeconds));
    }

    static int velocitySamples(ConfigEntries config, double frameSeconds) {
        double ratio = config.blurAlgorithm == ConfigEntries.BlurAlgorithm.VELOCITY_BASED && config.refreshRateScaling
                ? Math.max(1.0, 1.0 / (frameSeconds * config.recordingOverlayTargetFPS)) : 1.0;
        return (int)Math.clamp(100.0 * ratio, 100.0, Integer.MAX_VALUE / 2.0);
    }

    static float accumulationFactor(float strength, boolean maximum) {
        return (float)(1.0 - Math.pow(0.5, strength * (maximum ? 7.0 : 5.0) / 3.0));
    }
}
