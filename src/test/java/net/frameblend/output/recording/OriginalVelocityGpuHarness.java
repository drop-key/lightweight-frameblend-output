package net.frameblend.output.recording;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.blaze3d.systems.RenderSystem;
import net.frameblend.output.config.ConfigEntries;
import net.frameblend.output.shader.CameraState;
import net.frameblend.output.shader.BlurStrengthCalculator;
import net.frameblend.output.util.GpuBufferUtil;
import net.minecraft.client.renderer.*;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Runs the actual upstream JSON post chains with Minecraft's PostChain engine. */
final class OriginalVelocityGpuHarness implements AutoCloseable {
    private final Projection projection = new Projection();
    private final ProjectionMatrixBuffer buffer = new ProjectionMatrixBuffer("Original velocity verification");
    private final PostChain pre = load("velocity_pre"), post = load("velocity_post"), single = load("velocity_f5");
    private final CameraState camera = new CameraState();
    private final net.frameblend.output.util.ManagedUniformBuffer preUniform = new net.frameblend.output.util.ManagedUniformBuffer("PreEntityBlurUniforms",304);
    private final net.frameblend.output.util.ManagedUniformBuffer postUniform = new net.frameblend.output.util.ManagedUniformBuffer("PostRenderBlurUniforms",304);
    private final net.frameblend.output.util.ManagedUniformBuffer singleUniform = new net.frameblend.output.util.ManagedUniformBuffer("PreEntityBlurUniforms",304);
    OriginalVelocityGpuHarness() {
        var perspective = new Matrix4f().perspective(1.2f,1,100,.1f,true);
        camera.setFrame(new Matrix4f().rotateY(.1f),new Matrix4f(),perspective,perspective,0,0,0);
    }
    private PostChain load(String name) {
        try {
            var config = PostChainConfig.CODEC.parse(JsonOps.INSTANCE,JsonParser.parseString(Files.readString(Path.of("src/main/resources/assets/frameblendoutput/post_effect/"+name+".json")))).getOrThrow();
            return PostChain.load(config,null,LevelTargetBundle.MAIN_TARGETS,Identifier.fromNamespaceAndPath("frameblendoutput",name),projection,buffer);
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    void render(RenderTarget source, RenderTarget output, ConfigEntries cfg, boolean thirdPerson) {
        OutputMotionBlur.copy(source,output); output.copyDepthFrom(source);
        apply(thirdPerson ? single : pre,output,cfg,"PreEntityBlurUniforms");
        if (!thirdPerson) apply(post,output,cfg,"PostRenderBlurUniforms");
    }
    @SuppressWarnings("unchecked")
    private void apply(PostChain chain, RenderTarget output, ConfigEntries cfg, String uniform) {
        try {
            var passes = PostChain.class.getDeclaredField("passes"); passes.setAccessible(true);
            var uniforms = PostPass.class.getDeclaredField("customUniforms"); uniforms.setAccessible(true);
            var map = (Map<String,com.mojang.blaze3d.buffers.GpuBuffer>)uniforms.get(((List<PostPass>)passes.get(chain)).getFirst());
            var strength = new BlurStrengthCalculator().calculate(cfg.motionBlurStrength,1000,360,cfg.refreshRateScaling);
            var managed = chain == pre ? preUniform : chain == post ? postUniform : singleUniform;
            GpuBufferUtil.writeStd140(managed.put(chain,map,uniform),304,b -> {
                b.putMat4f(camera.getMvInverse()).putMat4f(camera.getProjInverse()).putMat4f(camera.getPrevModelView()).putMat4f(camera.getPrevProjection());
                b.putVec3(camera.getDx(),camera.getDy(),camera.getDz()).putVec2(output.width,output.height);
                b.putFloat(strength.strength()).putInt(strength.sampleAmount()).putInt(cfg.blurProfile.ordinal()).putInt(1).putInt(0);
            });
            chain.process(output,GraphicsResourceAllocator.UNPOOLED);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    @Override public void close() { preUniform.reset();postUniform.reset();singleUniform.reset();pre.close();post.close();single.close();buffer.close(); }
}
