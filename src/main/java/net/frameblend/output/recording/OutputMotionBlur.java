package net.frameblend.output.recording;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.*;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.frameblend.output.config.ConfigEntries;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

import java.util.Arrays;
import java.util.Optional;

/** Original velocity passes, adapted to an OBS target; the game view is read-only. */
final class OutputMotionBlur {
    static final int VELOCITY_PARAMS_SIZE = 304;
    static final CameraMotion camera = new CameraMotion();
    private static final RenderPipeline PRE = pipeline("velocity_pre", true);
    private static final RenderPipeline POST = pipeline("velocity_post", false);
    private static final RenderPipeline SINGLE = pipeline("velocity_f5", false);
    private static final boolean[] compiled = new boolean[3];
    private static GpuDevice compiledDevice;
    private static RenderTarget velocityTarget, preTarget;
    private static final DepthSnapshot sceneDepth = new DepthSnapshot("OBS world depth");
    private static final DepthSnapshot preDepth = new DepthSnapshot("OBS pre-entity depth");
    private static boolean singleBlur;
    private static int width, height;

    private static RenderPipeline pipeline(String shader, boolean pre) {
        var bindings = BindGroupLayout.builder().withSampler("MainSampler")
                .withSampler("MainDepthSampler").withSampler("HandDepthSampler");
        if (pre) bindings.withSampler("PreDepthSampler");
        bindings.withUniform("VelocityOutputParams", UniformType.UNIFORM_BUFFER);
        return RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("frameblendoutput", shader))
                .withVertexShader(Identifier.fromNamespaceAndPath("minecraft", "core/screenquad"))
                .withFragmentShader(Identifier.fromNamespaceAndPath("frameblendoutput", "post/" + shader))
                .withBindGroupLayout(bindings.build())
                .withColorTargetState(0, new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL))
                .build();
    }

    static RenderTarget hybridSource(RenderTarget source, ConfigEntries config) {
        ensureSize(source.width, source.height);
        if (velocityTarget == null) velocityTarget = target("Hybrid velocity");
        renderVelocity(source, velocityTarget, config);
        return velocityTarget;
    }

    static void beginFrame() { sceneDepth.ready = preDepth.ready = false; singleBlur = false; }
    static void captureDepth(RenderTarget source) {
        ensureSize(source.width, source.height);
        sceneDepth.capture(source);
    }
    static void capturePreDepth(RenderTarget source, boolean single) {
        ensureSize(source.width, source.height);
        singleBlur = single;
        preDepth.capture(source);
    }

    static void renderVelocity(RenderTarget source, RenderTarget output, ConfigEntries config) {
        if (source == output) throw new IllegalArgumentException("OBS blur must not write into the game view");
        ensureSize(source.width, source.height);
        GpuTextureView depth = sceneDepth.ready ? sceneDepth.view : source.getDepthTextureView();
        if (!camera.moving || depth == null || config.motionBlurStrength == 0) {
            copy(source, output);
            return;
        }
        if (!preDepth.ready) {
            // Clients replacing the entity pass can still use the original
            // full-velocity shader without reading an unavailable snapshot.
            draw(SINGLE, 2, source, source, output, depth, config, 2);
        } else if (singleBlur) {
            draw(PRE, 0, source, source, output, depth, config, 2);
        } else {
            // Upstream's deferred pre-entity pass preserves entity pixels using
            // before/after depth. Deferring it keeps Minecraft's image untouched.
            if (preTarget == null) preTarget = target("Pre-entity velocity");
            draw(PRE, 0, source, source, preTarget, depth, config, 1);
            draw(POST, 1, preTarget, source, output, depth, config, 1);
        }
    }

    private static void draw(RenderPipeline pipeline, int index, RenderTarget source, RenderTarget game,
                             RenderTarget output, GpuTextureView depth, ConfigEntries config, int depthMode) {
        compile(pipeline, index);
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        GpuBufferSlice params;
        try (var mapped = encoder.transientMemory().allocateStaging(VELOCITY_PARAMS_SIZE,
                RenderSystem.getDevice().getDeviceInfo().limits().minUniformOffsetAlignment(), GpuBuffer.USAGE_UNIFORM)) {
            var b = Std140Builder.intoBuffer(mapped.data());
            b.putMat4f(camera.mvInverse).putMat4f(camera.projInverse)
                    .putMat4f(camera.prevModelView).putMat4f(camera.prevProjection);
            b.putVec3(camera.dx, camera.dy, camera.dz).putVec2(source.width, source.height);
            b.putFloat(BlurMath.velocityStrength(config, camera.frameSeconds));
            b.putInt(BlurMath.velocitySamples(config, camera.frameSeconds)).putInt(config.blurProfile.ordinal());
            b.putInt(depthMode).putInt(net.frameblend.output.util.IrisCompat.getDepthConvention());
            params = mapped.slice();
        }
        try (var pass = encoder.createRenderPass(RenderPassDescriptor.create(() -> "OBS original velocity blur")
                .withColorAttachment(output.getColorTextureView())
                .withRenderArea(new RenderPass.RenderArea(0, 0, output.width, output.height)))) {
            pass.setPipeline(pipeline);
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("VelocityOutputParams", params);
            pass.bindTexture("MainSampler", source.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            pass.bindTexture("MainDepthSampler", depth, nearest);
            pass.bindTexture("HandDepthSampler", game.getDepthTextureView() != null ? game.getDepthTextureView() : depth, nearest);
            if (pipeline == PRE) pass.bindTexture("PreDepthSampler", preDepth.view, nearest);
            pass.draw(3, 1, 0, 0);
        }
    }

    private static void compile(RenderPipeline pipeline, int index) {
        var device = RenderSystem.getDevice();
        if (device != compiledDevice) { Arrays.fill(compiled, false); compiledDevice = device; }
        if (!compiled[index]) {
            if (!device.precompilePipeline(pipeline).isValid()) throw new IllegalStateException("Could not compile " + pipeline.getLocation());
            compiled[index] = true;
        }
    }

    private static void ensureSize(int w, int h) {
        if (width == w && height == h) return;
        invalidate();
        width = w; height = h;
    }

    private static RenderTarget target(String label) { return new TextureTarget("Frameblend Output / " + label, width, height, false, GpuFormat.RGBA8_UNORM); }
    static void copy(RenderTarget source, RenderTarget output) {
        if (source == output) return;
        RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(source.getColorTexture(), output.getColorTexture(),
                0, 0, 0, 0, 0, output.width, output.height);
    }
    static void pause() { beginFrame(); camera.reset(); }
    static void modeChanged(ConfigEntries.BlurAlgorithm mode) {
        if (mode != ConfigEntries.BlurAlgorithm.HYBRID_BLENDING && velocityTarget != null) {
            velocityTarget.destroyBuffers(); velocityTarget = null;
        }
        if (mode == ConfigEntries.BlurAlgorithm.FRAME_BLENDING) {
            if (preTarget != null) preTarget.destroyBuffers();
            preTarget = null;
            sceneDepth.close(); preDepth.close();
        }
    }
    static void invalidate() {
        if (velocityTarget != null) velocityTarget.destroyBuffers();
        if (preTarget != null) preTarget.destroyBuffers();
        sceneDepth.close(); preDepth.close();
        discard();
    }
    static void discard() {
        velocityTarget = preTarget = null;
        sceneDepth.discard(); preDepth.discard();
        width = height = 0;
        singleBlur = false;
        compiledDevice = null;
        Arrays.fill(compiled, false);
    }

    private static final class DepthSnapshot {
        private final String label;
        private GpuTexture texture;
        private GpuTextureView view;
        private boolean ready;
        DepthSnapshot(String label) { this.label = label; }
        void capture(RenderTarget source) {
            var depth = source.getDepthTexture();
            ready = false;
            if (depth == null) return;
            if (texture != null && texture.getFormat() != depth.getFormat()) close();
            if (texture == null) {
                texture = RenderSystem.getDevice().createTexture(label,
                        GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST,
                        depth.getFormat(), source.width, source.height, 1, 1);
                view = RenderSystem.getDevice().createTextureView(texture);
            }
            RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(depth, texture, 0,0,0,0,0,source.width,source.height);
            ready = true;
        }
        void close() {
            if (view != null) view.close();
            if (texture != null) texture.close();
            discard();
        }
        void discard() { texture = null; view = null; ready = false; }
    }
}
