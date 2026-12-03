package net.frameblend.output.config;

public class ConfigEntries {
    // Current-session state is separate from the saved startup preference.
    public transient boolean recordingOverlayEnabled = false;
    public int recordingOverlayTargetFPS = 60;
    public boolean enableOnStartup = false;

    public enum BlurAlgorithm {
        FRAME_BLENDING("Frame blending"), VELOCITY_BASED("Velocity"),
        HYBRID_BLENDING("Hybrid"), ACCUMULATION_MAX("Accumulation max"), ACCUMULATION_MIX("Accumulation mix");
        public final String label;
        BlurAlgorithm(String label) { this.label = label; }
    }
    public enum BlurProfile { UNIFORM, WEIGHTED }
    public BlurAlgorithm blurAlgorithm = BlurAlgorithm.FRAME_BLENDING;
    public BlurProfile blurProfile = BlurProfile.UNIFORM;
    public float motionBlurStrength = 1.0f;
    public boolean refreshRateScaling = true;

    public boolean usesVelocityBlur() {
        return blurAlgorithm == BlurAlgorithm.VELOCITY_BASED || blurAlgorithm == BlurAlgorithm.HYBRID_BLENDING;
    }
}
