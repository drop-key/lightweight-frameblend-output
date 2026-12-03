package net.frameblend.output.recording;

import org.junit.Assume;
import org.junit.Test;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.joml.Matrix4f;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.Assert.*;
import static org.lwjgl.opengl.GL33.*;
import static org.lwjgl.util.shaderc.Shaderc.*;

/** The shortcut must preserve every RGBA8 channel, profile, and original fallback operation. */
public class VelocityIdentityShaderTest {
    private static final int W=258, H=18;
    private static final Path SHADERS=Path.of("src/main/resources/assets/frameblendoutput/shaders/post");
    private static final String[] NAMES={"velocity_pre","velocity_post","velocity_f5"};

    @Test public void derivedShadersRetainTheOriginalFallbackAndCompileForVulkan() throws Exception {
        long compiler=shaderc_compiler_initialize(), options=shaderc_compile_options_initialize();
        try {
            shaderc_compile_options_set_target_env(options,shaderc_target_env_vulkan,shaderc_env_version_vulkan_1_2);
            shaderc_compile_options_set_auto_bind_uniforms(options,true);
            shaderc_compile_options_set_auto_map_locations(options,true);
            for(String name:NAMES){
                String original=Files.readString(SHADERS.resolve(name+".fsh"));
                String derived=Files.readString(SHADERS.resolve(name+"_direct.fsh"));
                int start=derived.indexOf("    // Every possible jittered tap stays in this texel.");
                int end=derived.indexOf("    float centerOffset =",start);
                assertTrue(start>=0 && end>start);
                assertEquals("The full original kernel and hand protection must remain unchanged",original,derived.substring(0,start)+derived.substring(end));
                long result=shaderc_compile_into_spv(compiler,derived.replace("#version 330","#version 450"),shaderc_fragment_shader,name+"_direct","main",options);
                try { assertEquals(shaderc_result_get_error_message(result),shaderc_compilation_status_success,shaderc_result_get_compilation_status(result)); }
                finally { shaderc_result_release(result); }
            }
        } finally { shaderc_compile_options_release(options);shaderc_compiler_release(compiler); }
    }

    @Test public void nearestSamplingPreservesAll256ChannelValuesAndMovingFallbacks() throws Exception {
        Assume.assumeTrue(Boolean.getBoolean("fbo.verifyGpu"));
        assertTrue(GLFW.glfwInit());
        GLFW.glfwDefaultWindowHints();
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE,GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR,3);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR,3);
        GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE,GLFW.GLFW_OPENGL_CORE_PROFILE);
        long window=GLFW.glfwCreateWindow(1,1,"Exact velocity identity verification",0,0);
        assertTrue(window!=0);
        try {
            GLFW.glfwMakeContextCurrent(window);GL.createCapabilities();
            glBindVertexArray(glGenVertexArrays());glViewport(0,0,W,H);glDisable(GL_FRAMEBUFFER_SRGB);
            int source=texture(false),depth=texture(true),target=emptyTexture();
            int framebuffer=glGenFramebuffers(),ubo=glGenBuffers();
            glBindFramebuffer(GL_FRAMEBUFFER,framebuffer);glBindBuffer(GL_UNIFORM_BUFFER,ubo);glBindBufferBase(GL_UNIFORM_BUFFER,0,ubo);
            int comparisons=0;
            for(String name:NAMES){
                int original=program(Files.readString(SHADERS.resolve(name+".fsh")));
                int derived=program(Files.readString(SHADERS.resolve(name+"_direct.fsh")));
                String block=name.equals("velocity_post")?"PostRenderBlurUniforms":"PreEntityBlurUniforms";
                try {
                    for(int profile:new int[]{0,1}) for(int samples:new int[]{100,500})
                    for(float motion:new float[]{0,.0001f,.001f,.01f,.1f}) for(float strength:new float[]{.01f,1,3.2f}) {
                        ByteBuffer parameters=parameters(profile,samples,motion,strength);
                        glBufferData(GL_UNIFORM_BUFFER,parameters,GL_STREAM_DRAW);
                        byte[][] actual=new byte[2][];int[] programs={original,derived};
                        for(int variant=0;variant<2;variant++){
                            int shader=programs[variant];glUseProgram(shader);
                            glUniformBlockBinding(shader,glGetUniformBlockIndex(shader,block),0);
                            bind(shader,"MainSampler",0,source);bind(shader,"MainDepthSampler",1,depth);
                            glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,target,0);
                            assertEquals(GL_FRAMEBUFFER_COMPLETE,glCheckFramebufferStatus(GL_FRAMEBUFFER));glDrawArrays(GL_TRIANGLES,0,3);
                            ByteBuffer result=BufferUtils.createByteBuffer(W*H*4);glReadPixels(0,0,W,H,GL_RGBA,GL_UNSIGNED_BYTE,result);
                            actual[variant]=new byte[result.remaining()];result.get(actual[variant]);
                        }
                        // Original shaders read undefined depth texels at the outer edge.
                        // Each interior row still contains every one of the 256 channel values.
                        for(int y=1;y<H-1;y++)for(int x=1;x<W-1;x++)for(int c=0;c<4;c++){
                            int offset=(y*W+x)*4+c;
                            assertEquals(name+" / profile="+profile+" / samples="+samples+" / motion="+motion+" / strength="+strength+" at "+x+","+y+","+c,
                                    Byte.toUnsignedInt(actual[0][offset]),Byte.toUnsignedInt(actual[1][offset]));
                        }
                        comparisons++;
                    }
                } finally { glDeleteProgram(original);glDeleteProgram(derived); }
            }
            assertEquals(GL_NO_ERROR,glGetError());
            System.out.println("[FBO TEST] Exact derived velocity shader parity: "+comparisons+" cases, all 256 RGBA8 channel levels, both profiles, stationary/subpixel/moving inputs.");
            glDeleteTextures(source);glDeleteTextures(depth);glDeleteTextures(target);
            benchmark();
            glDeleteFramebuffers(framebuffer);glDeleteBuffers(ubo);
        } finally { GLFW.glfwDestroyWindow(window);GLFW.glfwTerminate(); }
    }

    private static ByteBuffer parameters(int profile,int samples,float motion,float strength){
        return parameters(profile,samples,motion,strength,W,H);
    }
    private static ByteBuffer parameters(int profile,int samples,float motion,float strength,int width,int height){
        ByteBuffer b=BufferUtils.createByteBuffer(304);
        Matrix4f current=new Matrix4f().rotateY(motion),projection=new Matrix4f().perspective(1.2f,(float)width/height,100,.1f,true);
        new Matrix4f(current).invert().get(0,b);new Matrix4f(projection).invert().get(64,b);
        new Matrix4f().get(128,b);projection.get(192,b);b.position(256);
        b.putFloat(motion*.3f).putFloat(0).putFloat(motion*.1f).putFloat(0);
        b.putFloat(width).putFloat(height).putFloat(strength).putInt(samples).putInt(profile).putInt(1).putInt(0).putInt(0);b.flip();return b;
    }
    private static int texture(boolean depth){ return texture(depth,W,H); }
    private static int texture(boolean depth,int width,int height){
        ByteBuffer pixels=BufferUtils.createByteBuffer(width*height*4);
        for(int y=0;y<height;y++)for(int x=0;x<width;x++){
            if(depth){ int d=y>=height/2?230:32+(x%64);pixels.put((byte)d).put((byte)0).put((byte)0).put((byte)255); }
            else pixels.put((byte)(x-1)).put((byte)(x+71)).put((byte)(x*47+y*67)).put((byte)(x*91+y*29));
        }
        pixels.flip();int texture=emptyTexture(width,height);glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,width,height,0,GL_RGBA,GL_UNSIGNED_BYTE,pixels);return texture;
    }
    private static int emptyTexture(){ return emptyTexture(W,H); }
    private static int emptyTexture(int width,int height){
        int texture=glGenTextures();glBindTexture(GL_TEXTURE_2D,texture);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,width,height,0,GL_RGBA,GL_UNSIGNED_BYTE,(ByteBuffer)null);return texture;
    }
    /** A shader-only microbenchmark, not a game FPS prediction. */
    private static void benchmark() throws Exception {
        final int width=1920,height=1080,draws=80;
        int source=texture(false,width,height),depth=texture(true,width,height),target=emptyTexture(width,height);
        glViewport(0,0,width,height);glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,target,0);
        try {
            for(String name:NAMES){
                int original=program(Files.readString(SHADERS.resolve(name+".fsh"))),derived=program(Files.readString(SHADERS.resolve(name+"_direct.fsh")));
                try {
                    for(int profile:new int[]{0,1}) for(float motion:new float[]{0,.002f}){
                        ByteBuffer params=parameters(profile,100,motion,3.2f,width,height);glBufferData(GL_UNIFORM_BUFFER,params,GL_STREAM_DRAW);
                        double[] micros=new double[2];byte[][] images=new byte[2][];int[] programs={original,derived};
                        for(int variant=0;variant<2;variant++){
                            int shader=programs[variant];glUseProgram(shader);
                            String block=name.equals("velocity_post")?"PostRenderBlurUniforms":"PreEntityBlurUniforms";
                            glUniformBlockBinding(shader,glGetUniformBlockIndex(shader,block),0);
                            bind(shader,"MainSampler",0,source);bind(shader,"MainDepthSampler",1,depth);
                            for(int i=0;i<16;i++)glDrawArrays(GL_TRIANGLES,0,3);
                            glFinish();int query=glGenQueries();glBeginQuery(GL_TIME_ELAPSED,query);
                            for(int i=0;i<draws;i++)glDrawArrays(GL_TRIANGLES,0,3);
                            glEndQuery(GL_TIME_ELAPSED);micros[variant]=glGetQueryObjectui64(query,GL_QUERY_RESULT)/(1000.0*draws);glDeleteQueries(query);
                            ByteBuffer result=BufferUtils.createByteBuffer(width*height*4);glReadPixels(0,0,width,height,GL_RGBA,GL_UNSIGNED_BYTE,result);
                            images[variant]=new byte[result.remaining()];result.get(images[variant]);
                        }
                        // Every channel level repeated across a complete 1080p noise grid,
                        // including original hand protection and non-identity fallbacks.
                        for(int y=1;y<height-1;y++){
                            int start=(y*width+1)*4,end=(y*width+width-1)*4;
                            assertTrue(name+" / 1080p profile="+profile+" / motion="+motion+" / row="+y,
                                    java.util.Arrays.equals(images[0],start,end,images[1],start,end));
                        }
                        System.out.printf(java.util.Locale.ROOT,"[FBO TEST] GL shader-only 1080p %s profile=%d motion=%.4f: %.1f us original, %.1f us derived; exact full noise-grid parity.%n",name,profile,motion,micros[0],micros[1]);
                    }
                } finally {glDeleteProgram(original);glDeleteProgram(derived);}
            }
        } finally {glDeleteTextures(source);glDeleteTextures(depth);glDeleteTextures(target);}
    }
    private static void bind(int program,String name,int unit,int texture){glActiveTexture(GL_TEXTURE0+unit);glBindTexture(GL_TEXTURE_2D,texture);glUniform1i(glGetUniformLocation(program,name),unit);}
    private static int program(String fragment){
        int vertex=compile(GL_VERTEX_SHADER,"#version 330\nout vec2 texCoord;void main(){vec2 p=vec2((gl_VertexID<<1)&2,gl_VertexID&2);texCoord=p;gl_Position=vec4(p*2-1,0,1);}");
        int pixel=compile(GL_FRAGMENT_SHADER,fragment),program=glCreateProgram();glAttachShader(program,vertex);glAttachShader(program,pixel);glLinkProgram(program);
        assertEquals(glGetProgramInfoLog(program),GL_TRUE,glGetProgrami(program,GL_LINK_STATUS));glDeleteShader(vertex);glDeleteShader(pixel);return program;
    }
    private static int compile(int type,String source){int shader=glCreateShader(type);glShaderSource(shader,source);glCompileShader(shader);assertEquals(glGetShaderInfoLog(shader),GL_TRUE,glGetShaderi(shader,GL_COMPILE_STATUS));return shader;}
}
