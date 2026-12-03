package net.frameblend.output.recording;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.shaders.GpuDebugOptions;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vulkan.VulkanBackend;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import net.frameblend.output.config.ConfigEntries;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.Assume;
import org.junit.Test;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryUtil;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import static org.junit.Assert.*;

/** Production pipelines on a physical GPU, including the read-only game view. */
public class OutputMotionBlurGpuTest {
    @Test public void restoredModesRenderWithoutChangingTheGameTexture() throws Exception {
        Assume.assumeTrue(Boolean.getBoolean("fbo.verifyGpu"));
        net.minecraft.SharedConstants.tryDetectVersion();
        Class<?> bootstrap = com.mojang.blaze3d.platform.NativeLibrariesBootstrap.class;
        var load = bootstrap.getDeclaredMethod("tryLoadingVulkan"); load.setAccessible(true);
        if (!com.mojang.blaze3d.platform.NativeLibrariesBootstrap.isVulkanLoaderAvailable()) assertEquals(Boolean.TRUE, load.invoke(null));
        var available = bootstrap.getDeclaredField("vulkanLoaderAvailable"); available.setAccessible(true); available.setBoolean(null, true);
        assertTrue(GLFW.glfwInit());
        GLFW.glfwDefaultWindowHints();
        VulkanBackend backend = new VulkanBackend(); backend.setWindowHints();
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        long window = GLFW.glfwCreateWindow(32, 32, "OBS restored effects verification", 0, 0);
        assertTrue(window != 0);
        GpuDevice device = null;
        RenderTarget main = null, output = null;
        try {
            device = backend.createDevice(window, (id, type) -> {
                if (id.getPath().equals("test/hud")) return type == ShaderType.VERTEX
                        ? "#version 450\nlayout(location=0) in vec3 Position; layout(location=1) in vec4 Color; layout(location=0) out vec4 vertexColor; void main(){gl_Position=vec4(Position,1);vertexColor=Color;}"
                        : "#version 450\nlayout(location=0) in vec4 vertexColor;layout(location=0) out vec4 color;void main(){color=vertexColor;}";
                if (id.getPath().equals("post/blit")) return "#version 450\nuniform sampler2D InSampler;layout(std140) uniform BlitConfig {vec4 ColorModulate;};in vec2 texCoord;layout(location=0) out vec4 color;void main(){color=texture(InSampler,texCoord)*ColorModulate;}";
                if (type == ShaderType.VERTEX) return "#version 450\nlayout(location=0) out vec2 texCoord; void main(){vec2 p=vec2((gl_VertexIndex<<1)&2,gl_VertexIndex&2);texCoord=p;gl_Position=vec4(p*2-1,0,1);}";
                try { return Files.readString(Path.of("src/main/resources/assets/frameblendoutput/shaders/" + id.getPath() + ".fsh")); }
                catch (Exception e) { throw new RuntimeException(e); }
            }, new GpuDebugOptions(0, false, false, false), () -> {});
            RenderSystem.initRenderThread(); RenderSystem.initRenderer(device);
            main = new TextureTarget("Unchanged game view", 32, 32, true, GpuFormat.RGBA8_UNORM);
            output = new TextureTarget("OBS only", 32, 32, true, GpuFormat.RGBA8_UNORM);
            ConfigEntries cfg = new ConfigEntries();
            var pixels = MemoryUtil.memAlloc(32*32*4);
            try {
                for (int y=0;y<32;y++) for (int x=0;x<32;x++) pixels.put((byte)((x/2%2)*255)).put((byte)((y/2%2)*255)).put((byte)64).put((byte)255);
                pixels.flip(); device.createCommandEncoder().writeToTexture(main.getColorTexture(),pixels,0,0,0,0,32,32);
            } finally { MemoryUtil.memFree(pixels); }
            device.createCommandEncoder().clearDepthTexture(main.getDepthTexture(),.1);
            byte[] original = read(main,device);
            try (var harness = new OriginalVelocityGpuHarness()) {
                for (var profile : ConfigEntries.BlurProfile.values()) {
                    cfg.blurProfile = profile;
                    for (boolean thirdPerson : new boolean[]{false,true}) {
                        harness.render(main,output,cfg,thirdPerson);
                        assertFalse("Original post chains must blur the OBS view",Arrays.equals(original,read(output,device)));
                        assertArrayEquals("The normal game image must remain sharp",original,read(main,device));
                    }
                }
                HudReplayGpuAssertions.verify(main,output,device,cfg,harness);
            }
        } finally {
            if (device != null) {
                RollingExposureRenderer.invalidate();
                if (main != null) main.destroyBuffers();
                if (output != null) output.destroyBuffers();
                RenderSystem.shutdownRenderer();
            }
            GLFW.glfwDestroyWindow(window); GLFW.glfwTerminate();
        }
    }

    static byte[] read(RenderTarget target, GpuDevice device) throws Exception {
        var buffer = device.createBuffer(() -> "OBS effect pixel verification", GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_MAP_READ, target.width*target.height*4L);
        device.createCommandEncoder().copyTextureToBuffer(target.getColorTexture(), buffer, 0, () -> {}, 0);
        device.createCommandEncoder().submit();
        var field = GpuDevice.class.getDeclaredField("backend"); field.setAccessible(true);
        ((VulkanDevice)field.get(device)).graphicsQueue().waitIdle();
        try (var mapped = buffer.map(true, false)) { byte[] result = new byte[target.width*target.height*4]; mapped.data().get(result); return result; }
        finally { buffer.close(); }
    }

    private static void assertColor(byte[] image, int red, int green, int blue) {
        for (int i=0;i<image.length;i+=4) {
            assertTrue("red", Math.abs(Byte.toUnsignedInt(image[i])-red)<=1);
            assertTrue("green", Math.abs(Byte.toUnsignedInt(image[i+1])-green)<=1);
            assertTrue("blue", Math.abs(Byte.toUnsignedInt(image[i+2])-blue)<=1);
            assertEquals(255, Byte.toUnsignedInt(image[i+3]));
        }
    }
}
