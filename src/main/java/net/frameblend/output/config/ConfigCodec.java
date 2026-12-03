package net.frameblend.output.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Saved preferences and migration, independent of the renderer's lifecycle. */
final class ConfigCodec {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Set<String> KEYS = Set.of("recordingOverlayTargetFPS", "enableOnStartup", "blurAlgorithm",
            "blurProfile", "motionBlurStrength", "refreshRateScaling");

    record Loaded(ConfigEntries config, boolean rewrite, List<String> errors) { }

    static Loaded read(String text) {
        var parsed = JsonParser.parseString(text);
        ConfigEntries config = new ConfigEntries();
        if (parsed.isJsonNull()) return new Loaded(config, true, List.of());
        JsonObject json = parsed.getAsJsonObject();
        var errors = new ArrayList<String>();
        // Existing OBS-only settings retain their output/startup values. Newly
        // introduced mode preferences use defaults until explicitly selected.
        boolean rewrite = !json.keySet().equals(KEYS);
        if (json.has("recordingOverlayTargetFPS")) {
            try {
                int fps = json.get("recordingOverlayTargetFPS").getAsBigDecimal().intValueExact();
                if (fps < 24 || fps > 240) throw new IllegalArgumentException();
                config.recordingOverlayTargetFPS = fps;
            } catch (RuntimeException invalid) {
                errors.add("Frameblend Output: invalid output FPS was reset to 60.");
                rewrite = true;
            }
        }
        if (json.has("enableOnStartup")) {
            var startup = json.get("enableOnStartup");
            if (startup.isJsonPrimitive() && startup.getAsJsonPrimitive().isBoolean()) {
                config.enableOnStartup = startup.getAsBoolean();
            } else {
                errors.add("Frameblend Output: invalid startup preference was reset to disabled.");
                rewrite = true;
            }
        }
        if (json.has("blurAlgorithm")) {
            try {
                String mode = json.get("blurAlgorithm").getAsString();
                // Removed modes migrate without erasing the other preferences.
                if (mode.equals("ACCUMULATION_MAX") || mode.equals("ACCUMULATION_MIX")) rewrite = true;
                else config.blurAlgorithm = ConfigEntries.BlurAlgorithm.valueOf(mode);
            }
            catch (RuntimeException invalid) { errors.add("Frameblend Output: invalid blur mode was reset to frame blending."); rewrite = true; }
        }
        if (json.has("blurProfile")) {
            try { config.blurProfile = ConfigEntries.BlurProfile.valueOf(json.get("blurProfile").getAsString()); }
            catch (RuntimeException invalid) { errors.add("Frameblend Output: invalid velocity profile was reset to uniform."); rewrite = true; }
        }
        if (json.has("motionBlurStrength")) {
            try {
                float strength = json.get("motionBlurStrength").getAsFloat();
                if (!Float.isFinite(strength) || strength < 0 || strength > 2) throw new IllegalArgumentException();
                config.motionBlurStrength = strength;
            } catch (RuntimeException invalid) { errors.add("Frameblend Output: invalid blur strength was reset to 1.0."); rewrite = true; }
        }
        if (json.has("refreshRateScaling")) {
            var value = json.get("refreshRateScaling");
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) config.refreshRateScaling = value.getAsBoolean();
            else { errors.add("Frameblend Output: invalid FPS scaling preference was reset to enabled."); rewrite = true; }
        }
        config.recordingOverlayEnabled = config.enableOnStartup;
        return new Loaded(config, rewrite, List.copyOf(errors));
    }

    static String write(ConfigEntries config) { return GSON.toJson(config); }
}
