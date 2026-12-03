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

/** OBS-only effects. The main game texture is always read-only. */
final class OutputMotionBlur {
    static final int VELOCITY_PARAMS_SIZE = 176;
    static final CameraMotion camera = new CameraMotion();
    private static final RenderPipeline VELOCITY = pipeline("velocity_output", false, false);
    private static final RenderPipeline[] ACCUMULATION = {
            pipeline("accumulation_max", true, false), pipeline("accumulation_mix", true, false),
            pipeline("accumulation_max", true, true), pipeline("accumulation_mix", true, true)
    };
    private static final boolean[] compiled = new boolean[5];
    private static GpuDevice compiledDevice;
    private static RenderTarget velocityTarget, historyRead, historyWrite;
    private static boolean hasPrevious;
    private static GpuTexture sceneDepth;
    private static GpuTextureView sceneDepthView;
    private static boolean sceneDepthReady;
    private static int width, height;

    static RenderPipeline pipeline(String shader, boolean accumulation, boolean copy) {
        var bindings = BindGroupLayout.builder().withSampler("MainSampler");
        if (accumulation) bindings.withSampler("PrevSampler");
        else bindings.withSampler("MainDepthSampler").withSampler("HandDepthSampler");
        bindings.withUniform(accumulation ? "AccumulationUniforms" : "VelocityOutputParams", UniformType.UNIFORM_BUFFER);
        var builder = RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("frameblendoutput", shader + (copy ? "/copy" : "")))
                .withVertexShader(Identifier.fromNamespaceAndPath("minecraft", "core/screenquad"))
                .withFragmentShader(Identifier.fromNamespaceAndPath("frameblendoutput", "post/" + shader))
                .withBindGroupLayout(bindings.build())
                .withColorTargetState(0, new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL));
        if (copy) builder.withShaderDefine("COPY_OUTPUT")
                .withColorTargetState(1, new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL));
        return builder.build();
    }

    static RenderTarget hybridSource(RenderTarget source, ConfigEntries config) {
        ensureSize(source.width, source.height);
        if (velocityTarget == null) velocityTarget = target("Hybrid velocity");
        renderVelocity(source, velocityTarget, config);
        return velocityTarget;
    }

    static void beginFrame() { sceneDepthReady = false; }
    static void captureDepth(RenderTarget source) {
        ensureSize(source.width, source.height);
        var depth = source.getDepthTexture();
        if (depth == null) return;
        if (sceneDepth != null && sceneDepth.getFormat() != depth.getFormat()) {
            sceneDepthView.close(); sceneDepth.close(); sceneDepth = null; sceneDepthView = null;
        }
        if (sceneDepth == null) {
            sceneDepth = RenderSystem.getDevice().createTexture("OBS world depth",
                    GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST,
                    depth.getFormat(), source.width, source.height, 1, 1);
            sceneDepthView = RenderSystem.getDevice().createTextureView(sceneDepth);
        }
        RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(depth, sceneDepth, 0,0,0,0,0,source.width,source.height);
        sceneDepthReady = true;
    }

    static void renderVelocity(RenderTarget source, RenderTarget output, ConfigEntries config) {
        if (source == output) throw new IllegalArgumentException("OBS blur must not write into the game view");
        GpuTextureView depth = sceneDepthReady ? sceneDepthView : source.getDepthTextureView();
        if (!camera.moving || depth == null || config.motionBlurStrength == 0) {
            copy(source, output);
            return;
        }
        compile(VELOCITY, 0);
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        GpuBufferSlice params;
        try (var mapped = encoder.transientMemory().allocateStaging(VELOCITY_PARAMS_SIZE,
                RenderSystem.getDevice().getDeviceInfo().limits().minUniformOffsetAlignment(), GpuBuffer.USAGE_UNIFORM)) {
            var b = Std140Builder.intoBuffer(mapped.data());
            b.putMat4f(camera.inverseViewProjection).putMat4f(camera.previousViewProjection);
            b.putVec3(camera.dx, camera.dy, camera.dz).putVec2(source.width, source.height);
            b.putFloat(BlurMath.velocityStrength(config, camera.frameSeconds, camera.renderFrameSeconds));
            b.putInt(BlurMath.velocitySamples(config, camera.frameSeconds)).putInt(config.blurProfile.ordinal());
            b.putInt(net.frameblend.output.util.IrisCompat.getDepthConvention()).putFloat(0).putFloat(0);
            params = mapped.slice();
        }
        try (var pass = encoder.createRenderPass(RenderPassDescriptor.create(() -> "OBS velocity blur")
                .withColorAttachment(output.getColorTextureView())
                .withRenderArea(new RenderPass.RenderArea(0, 0, output.width, output.height)))) {
            pass.setPipeline(VELOCITY);
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("VelocityOutputParams", params);
            pass.bindTexture("MainSampler", source.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.bindTexture("MainDepthSampler", depth, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.bindTexture("HandDepthSampler", source.getDepthTextureView() != null ? source.getDepthTextureView() : depth,
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(3, 1, 0, 0);
        }
    }

    static void renderAccumulation(RenderTarget source, RenderTarget output, ConfigEntries config) {
        if (source == output) throw new IllegalArgumentException("OBS blur must not write into the game view");
        ensureSize(source.width, source.height);
        if (historyRead == null) { historyRead = target("Accumulation A"); historyWrite = target("Accumulation B"); }
        boolean maximum = config.blurAlgorithm == ConfigEntries.BlurAlgorithm.ACCUMULATION_MAX;
        boolean mrt = RenderSystem.getDevice().getDeviceInfo().limits().maxColorAttachments() >= 2;
        int variant = (maximum ? 0 : 1) + (mrt ? 2 : 0);
        RenderPipeline pipeline = ACCUMULATION[variant];
        compile(pipeline, variant + 1);
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        GpuBufferSlice params;
        try (var mapped = encoder.transientMemory().allocateStaging(16,
                RenderSystem.getDevice().getDeviceInfo().limits().minUniformOffsetAlignment(), GpuBuffer.USAGE_UNIFORM)) {
            Std140Builder.intoBuffer(mapped.data()).putFloat(BlurMath.accumulationFactor(config.motionBlurStrength, maximum))
                    .putInt(hasPrevious ? 1 : 0).putInt(0).putInt(0);
            params = mapped.slice();
        }
        var descriptor = RenderPassDescriptor.create(() -> "OBS accumulation blur").withColorAttachment(historyWrite.getColorTextureView())
                .withRenderArea(new RenderPass.RenderArea(0, 0, output.width, output.height));
        if (mrt) descriptor.withColorAttachment(output.getColorTextureView());
        try (var pass = encoder.createRenderPass(descriptor)) {
            pass.setPipeline(pipeline);
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("AccumulationUniforms", params);
            var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            pass.bindTexture("MainSampler", source.getColorTextureView(), sampler);
            pass.bindTexture("PrevSampler", (hasPrevious ? historyRead : source).getColorTextureView(), sampler);
            pass.draw(3, 1, 0, 0);
        }
        if (!mrt) copy(historyWrite, output);
        RenderTarget swap = historyRead; historyRead = historyWrite; historyWrite = swap;
        hasPrevious = true;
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
    static void pause() { hasPrevious = false; sceneDepthReady = false; camera.reset(); }
    static void modeChanged(ConfigEntries.BlurAlgorithm mode) {
        hasPrevious = false;
        if (mode != ConfigEntries.BlurAlgorithm.HYBRID_BLENDING && velocityTarget != null) {
            velocityTarget.destroyBuffers(); velocityTarget = null;
        }
        if (mode != ConfigEntries.BlurAlgorithm.ACCUMULATION_MAX && mode != ConfigEntries.BlurAlgorithm.ACCUMULATION_MIX) {
            if (historyRead != null) historyRead.destroyBuffers();
            if (historyWrite != null) historyWrite.destroyBuffers();
            historyRead = historyWrite = null;
        }
        if (mode != ConfigEntries.BlurAlgorithm.VELOCITY_BASED && mode != ConfigEntries.BlurAlgorithm.HYBRID_BLENDING) {
            if (sceneDepthView != null) sceneDepthView.close();
            if (sceneDepth != null) sceneDepth.close();
            sceneDepthView = null; sceneDepth = null; sceneDepthReady = false;
        }
    }
    static void invalidate() {
        for (RenderTarget target : new RenderTarget[]{velocityTarget, historyRead, historyWrite}) if (target != null) target.destroyBuffers();
        if (sceneDepthView != null) sceneDepthView.close();
        if (sceneDepth != null) sceneDepth.close();
        discard();
    }
    static void discard() {
        velocityTarget = historyRead = historyWrite = null;
        sceneDepth = null; sceneDepthView = null; sceneDepthReady = false;
        width = height = 0;
        hasPrevious = false;
        compiledDevice = null;
        Arrays.fill(compiled, false);
    }
}
