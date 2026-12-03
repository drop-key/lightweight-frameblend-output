package net.frameblend.output.config;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.lwjgl.glfw.GLFW;

/** A compact settings panel with no external links or configuration-library UI. */
final class OutputConfigScreen extends Screen {
    private static final int RESET_WIDTH = 40;
    private final ConfigEntries defaults = new ConfigEntries();
    private final Screen parent;
    private boolean enabled, startup, scaling, blurTab;
    private int fps;
    private float strength;
    private ConfigEntries.BlurAlgorithm mode;
    private ConfigEntries.BlurProfile profile;
    private int left, top, panelWidth, panelHeight, controlsX, controlsWidth, rowHeight;

    OutputConfigScreen(Screen parent, ConfigEntries current) {
        super(Component.literal("Lightweight Frameblend Output"));
        this.parent = parent;
        enabled = current.recordingOverlayEnabled;
        startup = current.enableOnStartup;
        fps = current.recordingOverlayTargetFPS;
        mode = current.blurAlgorithm;
        strength = current.motionBlurStrength;
        profile = current.blurProfile;
        scaling = current.refreshRateScaling;
    }

    @Override protected void init() {
        panelWidth = Math.min(440, width - 24);
        panelHeight = Math.min(264, height - 12);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        controlsWidth = Math.min(124, panelWidth / 3);
        controlsX = left + panelWidth - 16 - RESET_WIDTH - 6 - controlsWidth;
        rowHeight = Math.min(35, (panelHeight - 122) / 4);
        int half = (panelWidth - 38) / 2;
        addRenderableWidget(new FlatButton(left + 16, top + 50, half, Component.literal("Output"), "Output settings", b -> {
            blurTab = false; rebuildWidgets();
        }));
        addRenderableWidget(new FlatButton(left + 22 + half, top + 50, half, Component.literal("Motion blur"), "Motion blur settings", b -> {
            blurTab = true; rebuildWidgets();
        }));
        if (blurTab) initBlurControls(); else initOutputControls();
        int footerWidth = (panelWidth - 40) / 2;
        addRenderableWidget(new FlatButton(left + 16, top + panelHeight - 30, footerWidth, Component.literal("Cancel"), "", b -> onClose()));
        addRenderableWidget(new FlatButton(left + panelWidth - 16 - footerWidth, top + panelHeight - 30, footerWidth,
                Component.literal("Save & Done"), "", b -> {
                    ConfigManager.applySettings(enabled, fps, startup, mode, strength, profile, scaling);
                    onClose();
                }));
    }

    private void initOutputControls() {
        var output = addRenderableWidget(new FlatButton(controlsX, y(0), controlsWidth, status(enabled), "OBS output", b -> {
            enabled = !enabled; b.setMessage(status(enabled));
        }));
        output.setTooltip(Tooltip.create(Component.literal("Enable or disable the OBS feed for this session. The game view stays unchanged.")));
        var fpsSlider = addRenderableWidget(new SettingSlider(controlsX, y(1), controlsWidth, false));
        var launch = addRenderableWidget(new FlatButton(controlsX, y(2), controlsWidth, status(startup), "Enable on startup", b -> {
            startup = !startup; b.setMessage(status(startup));
        }));
        launch.setTooltip(Tooltip.create(Component.literal("Choose whether OBS output starts enabled when Minecraft launches.")));
        addResetButton(0, "OBS output", () -> { enabled = defaults.recordingOverlayEnabled; output.setMessage(status(enabled)); });
        addResetButton(1, "Output FPS", fpsSlider::resetToDefault);
        addResetButton(2, "Enable on startup", () -> { startup = defaults.enableOnStartup; launch.setMessage(status(startup)); });
    }

    private void initBlurControls() {
        var algorithm = addRenderableWidget(new FlatButton(controlsX, y(0), controlsWidth, Component.literal(mode.label), "Blur mode", b -> {
            var modes = ConfigEntries.BlurAlgorithm.values();
            mode = modes[(mode.ordinal() + 1) % modes.length]; b.setMessage(Component.literal(mode.label));
        }));
        algorithm.setTooltip(Tooltip.create(Component.literal("Click to choose frame blending, velocity, hybrid, accumulation max, or accumulation mix. Only OBS is affected.")));
        var amount = addRenderableWidget(new SettingSlider(controlsX, y(1), controlsWidth, true));
        var kernel = addRenderableWidget(new FlatButton(controlsX, y(2), controlsWidth, profileLabel(), "Velocity profile", b -> {
            profile = profile == ConfigEntries.BlurProfile.UNIFORM ? ConfigEntries.BlurProfile.WEIGHTED : ConfigEntries.BlurProfile.UNIFORM;
            b.setMessage(profileLabel());
        }));
        kernel.setTooltip(Tooltip.create(Component.literal("Uniform or weighted velocity sampling. Used by Velocity and Hybrid modes.")));
        var scale = addRenderableWidget(new FlatButton(controlsX, y(3), controlsWidth, status(scaling), "FPS scaling", b -> {
            scaling = !scaling; b.setMessage(status(scaling));
        }));
        scale.setTooltip(Tooltip.create(Component.literal("Scale Velocity exposure to the OBS output FPS instead of the game frame duration. Hybrid fills gaps between frames automatically.")));
        addResetButton(0, "Blur mode", () -> { mode = defaults.blurAlgorithm; algorithm.setMessage(Component.literal(mode.label)); });
        addResetButton(1, "Strength", amount::resetToDefault);
        addResetButton(2, "Velocity profile", () -> { profile = defaults.blurProfile; kernel.setMessage(profileLabel()); });
        addResetButton(3, "FPS scaling", () -> { scaling = defaults.refreshRateScaling; scale.setMessage(status(scaling)); });
    }

    private Component profileLabel() { return Component.literal(profile == ConfigEntries.BlurProfile.UNIFORM ? "Uniform" : "Weighted"); }
    private int y(int row) { return top + 82 + row * rowHeight; }
    private void addResetButton(int row, String label, Runnable reset) {
        var button = addRenderableWidget(new FlatButton(left + panelWidth - 16 - RESET_WIDTH, y(row), RESET_WIDTH,
                Component.literal("Reset"), label + " default", b -> reset.run()));
        button.setTooltip(Tooltip.create(Component.literal("Reset " + label + " to its default.")));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        extractBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xF2121419);
        graphics.outline(left, top, panelWidth, panelHeight, 0xFF393D45);
        graphics.text(font, title, left + 16, top + 15, 0xFFF1F2F4, false);
        graphics.text(font, "Motion blur for OBS only", left + 16, top + 30, 0xFF9A9FA9, false);
        if (blurTab) {
            row(graphics, "Blur mode", "Click to cycle modes.", 0);
            row(graphics, "Strength", "0 is clear; 1 is default.", 1);
            row(graphics, "Velocity profile", "For Velocity and Hybrid.", 2);
            row(graphics, "FPS scaling", "Velocity exposure length.", 3);
        } else {
            row(graphics, "OBS output", "The game stays unchanged.", 0);
            row(graphics, "Output FPS", "Match OBS frame rate.", 1);
            row(graphics, "Enable on startup", "Applied at game launch.", 2);
        }
        graphics.horizontalLine(left + 16, left + panelWidth - 17, top + panelHeight - 38, 0xFF30343C);
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private void row(GuiGraphicsExtractor graphics, String label, String description, int row) {
        graphics.text(font, label, left + 16, y(row) - 1, 0xFFE6E8ED, false);
        graphics.text(font, font.plainSubstrByWidth(description, Math.max(0, controlsX - left - 28)), left + 16, y(row) + 12, 0xFF9A9FA9, false);
    }

    private static Component status(boolean enabled) { return Component.literal(enabled ? "Enabled" : "Disabled"); }

    @Override public void onClose() { minecraft.gui.setScreen(parent); }

    @Override public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // Lunar may already have requested the frame's one background blur.
        // A plain scrim is compatible with both its wrapper and vanilla.
        graphics.fill(0, 0, width, height, 0x99000000);
    }

    private static final class FlatButton extends Button {
        private final String label;

        FlatButton(int x, int y, int width, Component message, String label, OnPress press) {
            super(x, y, width, 20, message, press, DEFAULT_NARRATION);
            this.label = label;
        }

        @Override protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
            int background = isHoveredOrFocused() ? 0xFF383E49 : 0xFF252A33;
            graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), background);
            graphics.outline(getX(), getY(), getWidth(), getHeight(), isFocused() ? 0xFFF1F2F4 : 0xFF525965);
            graphics.centeredText(net.minecraft.client.Minecraft.getInstance().font, getMessage(), getX() + getWidth() / 2,
                    getY() + 6, 0xFFF1F2F4);
        }

        @Override protected MutableComponent createNarrationMessage() {
            return Component.literal(label.isEmpty() ? getMessage().getString() : label + ": " + getMessage().getString());
        }
    }

    private final class SettingSlider extends AbstractSliderButton {
        private final boolean amount;
        SettingSlider(int x, int y, int width, boolean amount) {
            super(x, y, width, 20, Component.empty(), amount ? strength / 2.0 : (fps - 24) / 216.0);
            this.amount = amount;
            updateMessage();
            setTooltip(Tooltip.create(Component.literal(amount ? "Blur strength from 0 to 2. At 1, temporal exposure is 1 / Output FPS."
                    : "Match OBS recording FPS. This changes blur exposure, not your game FPS.")));
        }
        @Override protected void updateMessage() {
            setMessage(Component.literal(amount ? String.format(java.util.Locale.ROOT, "%.2f", strength) : fps + " FPS"));
        }
        @Override protected void applyValue() {
            if (amount) strength = (float)(Math.round(value * 40) / 20.0);
            else fps = 24 + (int)Math.round(value * 216);
        }
        void resetToDefault() {
            if (amount) { strength = defaults.motionBlurStrength; value = strength / 2.0; }
            else { fps = defaults.recordingOverlayTargetFPS; value = (fps - 24) / 216.0; }
            updateMessage();
        }
        @Override public boolean keyPressed(KeyEvent event) {
            if (canChangeValue && (event.key() == GLFW.GLFW_KEY_LEFT || event.key() == GLFW.GLFW_KEY_RIGHT)) {
                int direction = event.key() == GLFW.GLFW_KEY_LEFT ? -1 : 1;
                if (amount) setValue(Math.clamp(strength + direction * 0.05, 0, 2) / 2.0);
                else setValue((Math.clamp(fps + direction, 24, 240) - 24) / 216.0);
                return true;
            }
            return super.keyPressed(event);
        }
        @Override protected MutableComponent createNarrationMessage() { return Component.literal((amount ? "Strength: " : "Output FPS: ") + getMessage().getString()); }
        @Override public void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
            graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), isHoveredOrFocused() ? 0xFF383E49 : 0xFF252A33);
            graphics.outline(getX(), getY(), getWidth(), getHeight(), isFocused() ? 0xFFF1F2F4 : 0xFF525965);
            int handle = getX() + 3 + (int)Math.round(value * (getWidth() - 8));
            graphics.fill(getX() + 3, getY() + 16, getX() + getWidth() - 3, getY() + 17, 0xFF525965);
            graphics.fill(handle, getY() + 14, handle + 2, getY() + 19, 0xFFF1F2F4);
            graphics.centeredText(font, getMessage(), getX() + getWidth() / 2, getY() + 4, 0xFFF1F2F4);
        }
    }
}
