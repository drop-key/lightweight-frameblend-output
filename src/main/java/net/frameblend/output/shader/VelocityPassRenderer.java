package net.frameblend.output.shader;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.*;
import com.mojang.blaze3d.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/** Executes original velocity kernels with cached setup and exact same-texel specializations. */
public final class VelocityPassRenderer {
    private static final Map<String, RenderPipeline> pipelines = new HashMap<>();
    private static final Map<String, Boolean> compatibleResources = new HashMap<>();
    private static RenderTarget scratch;
    private static boolean failed;
    private static long completedPasses;
    public static long completedPasses() { return completedPasses; }
    private VelocityPassRenderer() {}

    public static boolean render(String name, RenderTarget target, boolean identityCandidate, Consumer<Std140Builder> uniforms) {
        return execute(name, target, null, identityCandidate, uniforms);
    }

    public static boolean renderInto(String name, RenderTarget source, RenderTarget output, boolean identityCandidate, Consumer<Std140Builder> uniforms) {
        if (source == output || output.width != source.width || output.height != source.height
                || output.getColorTexture().getFormat() != GpuFormat.RGBA8_UNORM) return false;
        return execute(name, source, output, identityCandidate, uniforms);
    }

    private static boolean execute(String name, RenderTarget target, RenderTarget output, boolean identityCandidate, Consumer<Std140Builder> uniforms) {
        if (failed || Boolean.getBoolean("frameblendoutput.originalVelocityPasses")
                || target.getColorTexture().getFormat() != GpuFormat.RGBA8_UNORM
                || target.getDepthTextureView() == null) return false;
        // A modified chain or shader may do more than the standard blur + identity
        // blit. Let Minecraft execute such resource-pack definitions unchanged.
        if (!compatibleResources.computeIfAbsent(name, VelocityPassRenderer::checkResources)) return false;
        try {
            var device = RenderSystem.getDevice();
            String key = name + (identityCandidate ? "_identity" : "");
            RenderPipeline pipeline = pipelines.get(key);
            if (pipeline == null) {
                pipeline = createPipeline(name, identityCandidate);
                if (!device.precompilePipeline(pipeline).isValid()) throw new IllegalStateException("Velocity pipeline did not compile");
                pipelines.put(key, pipeline);
            }
            if (output == null && (scratch == null || scratch.width != target.width || scratch.height != target.height)) {
                if (scratch != null) scratch.destroyBuffers();
                scratch = new TextureTarget("Frameblend Output / velocity scratch", target.width, target.height, false, GpuFormat.RGBA8_UNORM);
            }
            RenderTarget destination = output != null ? output : scratch;
            var encoder = device.createCommandEncoder();
            // GPU-local mapped staging avoids repeated shader reads from host memory.
            // A fresh slice remains owned by this submission. Never reuse it
            // across passes: another renderer mod may submit between them.
            com.mojang.blaze3d.buffers.GpuBufferSlice parameters;
            try (var mapped = encoder.transientMemory().allocateGpuMapped(304,
                    device.getDeviceInfo().limits().minUniformOffsetAlignment(), GpuBuffer.USAGE_UNIFORM)) {
                uniforms.accept(Std140Builder.intoBuffer(mapped.data()));
                parameters = mapped.slice();
            }
            var descriptor = RenderPassDescriptor.create(() -> "Frameblend Output original velocity shader")
                    .withColorAttachment(destination.getColorTextureView())
                    .withRenderArea(new RenderPass.RenderArea(0, 0, target.width, target.height));
            var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            try (var pass = encoder.createRenderPass(descriptor)) {
                pass.setPipeline(pipeline);
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform(uniformName(name), parameters);
                pass.bindTexture("MainSampler", target.getColorTextureView(), sampler);
                pass.bindTexture("MainDepthSampler", target.getDepthTextureView(), sampler);
                pass.draw(3, 1, 0, 0);
            }
            // Same format, size and texels: replace the identity fullscreen blit
            // with a GPU image copy. Depth is never modified by either route.
            if (output == null) encoder.copyTextureToTexture(scratch.getColorTexture(), target.getColorTexture(),
                    0, 0, 0, 0, 0, target.width, target.height);
            completedPasses++;
            return true;
        } catch (RuntimeException unavailable) {
            failed = true;
            System.err.println("[FBO] Direct velocity passes unavailable; using original post chains: " + unavailable);
            return false;
        }
    }

    private static String uniformName(String name) {
        return name.equals("velocity_post") ? "PostRenderBlurUniforms" : "PreEntityBlurUniforms";
    }
    static RenderPipeline createPipeline(String name, boolean identityCandidate) {
        return RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("frameblendoutput", "direct/" + name + (identityCandidate ? "_identity" : "")))
                .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
                .withFragmentShader(Identifier.fromNamespaceAndPath("frameblendoutput", "post/" + name + (identityCandidate ? "_direct" : "")))
                .withBindGroupLayout(BindGroupLayout.builder().withSampler("MainSampler").withSampler("MainDepthSampler")
                        .withUniform(uniformName(name), UniformType.UNIFORM_BUFFER).build())
                .withColorTargetState(0, new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL))
                .build();
    }
    private static boolean checkResources(String name) {
        var resources = Minecraft.getInstance().getResourceManager();
        try {
            for (String file : new String[]{"post_effect/" + name + ".json", "shaders/post/" + name + ".fsh", "shaders/post/" + name + "_direct.fsh"}) {
                String path = "assets/frameblendoutput/" + file;
                try (var embedded = VelocityPassRenderer.class.getClassLoader().getResourceAsStream(path);
                     var active = resources.getResourceOrThrow(Identifier.fromNamespaceAndPath("frameblendoutput", file)).open()) {
                    if (embedded == null || !normalize(embedded.readAllBytes()).equals(normalize(active.readAllBytes()))) return false;
                }
            }
            for (String file : new String[]{"shaders/core/screenquad.vsh", "shaders/post/blit.fsh"}) {
                if (!resources.getResourceOrThrow(Identifier.withDefaultNamespace(file)).sourcePackId().equals("vanilla")) return false;
            }
            return true;
        } catch (Exception unavailable) { return false; }
    }
    private static String normalize(byte[] text) { return new String(text, StandardCharsets.UTF_8).replace("\r\n", "\n"); }
    public static void invalidate() {
        if (scratch != null) scratch.destroyBuffers();
        scratch = null;
        pipelines.clear();
        compatibleResources.clear();
        failed = false;
    }
}
