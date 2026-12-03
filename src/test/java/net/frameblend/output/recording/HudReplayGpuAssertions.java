package net.frameblend.output.recording;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.systems.*;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.frameblend.output.config.ConfigEntries;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import java.util.*;
import java.util.function.Supplier;
import static org.junit.Assert.*;

/** Replays Minecraft's actual prepared draw-range method on a physical GPU. */
final class HudReplayGpuAssertions {
    @SuppressWarnings("unchecked")
    static void verify(RenderTarget main, RenderTarget output, GpuDevice device, ConfigEntries cfg) throws Exception {
        var owned = new ArrayList<RenderTarget>();
        var gui = new GuiRenderer(null, null, List.of());
        var hud = new HudOutputTarget(32, 32, main.getDepthTexture().getFormat());
        try {
            var vertexField = GuiRenderer.class.getDeclaredField("vertexBuffer"); vertexField.setAccessible(true);
            var vertices = (StagedVertexBuffer)vertexField.get(gui);
            var drawField = GuiRenderer.class.getDeclaredField("draws"); drawField.setAccessible(true);
            var draws = (List<Object>)drawField.get(gui);
            var type = Class.forName("net.minecraft.client.gui.render.GuiRenderer$Draw");
            var ctor = type.getDeclaredConstructors()[0]; ctor.setAccessible(true);
            var normal = pipeline("normal", BlendFunction.TRANSLUCENT);
            var invert = pipeline("invert", BlendFunction.INVERT);
            addQuad(vertices, draws, ctor, normal, -.9f, .2f, -.7f, .9f, 255,32,220,255);
            addQuad(vertices, draws, ctor, normal, -.8f,-.9f, .8f,-.6f, 32,64,96,128);
            addQuad(vertices, draws, ctor, invert, -.15f,-.15f, .15f,.15f, 255,255,255,255);
            vertices.upload();
            var drawRange = GuiRenderer.class.getDeclaredMethod("executeDrawRange", Supplier.class, RenderTarget.class, GpuBufferSlice.class, int.class, int.class);
            drawRange.setAccessible(true);
            var transform = RenderSystem.getDynamicUniforms().writeTransform(new Matrix4f());
            Supplier<String> label = () -> "Sharp OBS HUD regression";
            RenderTarget clean = target(owned, "Clean world", GpuFormat.RGBA8_UNORM, false);
            RenderTarget mask = target(owned, "HUD reference", GpuFormat.RGBA8_UNORM, true);
            OutputMotionBlur.copy(main, clean);
            for (var mode : new ConfigEntries.BlurAlgorithm[]{ConfigEntries.BlurAlgorithm.VELOCITY_BASED, ConfigEntries.BlurAlgorithm.HYBRID_BLENDING}) {
                cfg.blurAlgorithm = mode; cfg.motionBlurStrength = 1; cfg.blurProfile = ConfigEntries.BlurProfile.UNIFORM;
                OutputMotionBlur.copy(clean, main);
                OutputMotionBlur.camera.reset();
                Object world = new Object();
                var projection = new Matrix4f().perspective(1.2f,1,.1f,100);
                OutputMotionBlur.camera.capture(world, 1_000_000_000L, new Matrix4f(), projection,0,0,0);
                OutputMotionBlur.camera.capture(world, 1_001_000_000L, new Matrix4f().rotateY(.1f), projection,0,0,0);
                if (mode == ConfigEntries.BlurAlgorithm.VELOCITY_BASED) OutputMotionBlur.renderVelocity(main, output, cfg);
                else {
                    RenderTarget source = OutputMotionBlur.hybridSource(main, cfg);
                    var history = new ExposureFrameHistory<RenderTarget>();
                    var old = history.capture(100,100, () -> target(owned,"Old world",GpuFormat.RGBA8_UNORM,false),true).target;
                    var newest = history.capture(110,100, () -> target(owned,"World history",GpuFormat.RGBA8_UNORM,false),true).target;
                    var previous = target(owned,"Mean A",GpuFormat.RGBA32_FLOAT,false);
                    var next = target(owned,"Mean B",GpuFormat.RGBA32_FLOAT,false);
                    device.createCommandEncoder().clearColorTexture(old.getColorTexture(),new Vector4f(0,0,1,1));
                    device.createCommandEncoder().clearColorTexture(previous.getColorTexture(),new Vector4f(0,0,1,1));
                    var delta = new RollingExposure<RenderTarget>(); delta.rebased(100,100);
                    assertTrue(delta.prepare(history,110,100));
                    assertTrue(RollingExposureRenderer.render(source, previous, next, output, newest, delta,110));
                }
                byte[] blurred = OutputMotionBlurGpuTest.read(output,device);
                device.createCommandEncoder().clearDepthTexture(main.getDepthTexture(),0);
                drawRange.invoke(gui,label,main,transform,0,draws.size());
                byte[] gameWithHud = OutputMotionBlurGpuTest.read(main,device);
                hud.attach(output); hud.clearDepth();
                drawRange.invoke(gui,label,hud,transform,0,draws.size());
                byte[] actual = OutputMotionBlurGpuTest.read(output,device);
                assertArrayEquals("OBS HUD replay must not modify the game",gameWithHud,OutputMotionBlurGpuTest.read(main,device));
                device.createCommandEncoder().clearColorAndDepthTextures(mask.getColorTexture(),new Vector4f(),mask.getDepthTexture(),0);
                drawRange.invoke(gui,label,mask,transform,0,draws.size());
                byte[] reference = OutputMotionBlurGpuTest.read(mask,device);
                int opaque = 0, transparent = 0, inverted = 0;
                for (int i=0;i<actual.length;i+=4) {
                    int r=Byte.toUnsignedInt(reference[i]),g=Byte.toUnsignedInt(reference[i+1]),b=Byte.toUnsignedInt(reference[i+2]);
                    boolean glyph = r==255 && g==32 && b==220;
                    boolean crosshair = r==255 && g==255 && b==255;
                    boolean background = !glyph && !crosshair && (r!=0 || g!=0 || b!=0);
                    if(glyph)opaque++; else if(crosshair)inverted++; else if(background)transparent++;
                    for(int c=0;c<3;c++) {
                        int before = Byte.toUnsignedInt(blurred[i+c]);
                        double expected = glyph ? new int[]{255,32,220}[c] : crosshair ? 255-before
                                : background ? new int[]{32,64,96}[c]*(128.0/255)+before*(127.0/255) : before;
                        assertEquals(mode+" sharp HUD channel",expected,Byte.toUnsignedInt(actual[i+c]),1.01);
                    }
                }
                assertTrue(opaque>0 && transparent>0 && inverted>0);
                hud.detach();
            }
        } finally {
            hud.destroyBuffers(); gui.close();
            for(var target:owned)target.destroyBuffers();
        }
    }

    private static RenderPipeline pipeline(String name, BlendFunction blend) {
        return RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath("frameblendoutput","test/hud_"+name))
                .withVertexShader(Identifier.fromNamespaceAndPath("frameblendoutput","test/hud"))
                .withFragmentShader(Identifier.fromNamespaceAndPath("frameblendoutput","test/hud"))
                .withVertexBinding(0,DefaultVertexFormat.POSITION_COLOR).withPrimitiveTopology(PrimitiveTopology.QUADS).withCull(false)
                .withColorTargetState(new ColorTargetState(Optional.of(blend),GpuFormat.RGBA8_UNORM,ColorTargetState.WRITE_ALL)).build();
    }
    private static void addQuad(StagedVertexBuffer vertices, List<Object> draws, java.lang.reflect.Constructor<?> ctor,
                                RenderPipeline pipeline, float x0,float y0,float x1,float y1,int r,int g,int b,int a) throws Exception {
        var draw = vertices.appendDraw(DefaultVertexFormat.POSITION_COLOR,PrimitiveTopology.QUADS);
        var v = vertices.getVertexBuilder(draw);
        v.addVertex(x0,y0,0).setColor(r,g,b,a); v.addVertex(x0,y1,0).setColor(r,g,b,a);
        v.addVertex(x1,y1,0).setColor(r,g,b,a); v.addVertex(x1,y0,0).setColor(r,g,b,a);
        draws.add(ctor.newInstance(draw,pipeline,TextureSetup.noTexture(),null));
    }
    private static RenderTarget target(List<RenderTarget> owned,String label,GpuFormat format,boolean depth) {
        var target=new TextureTarget(label,32,32,depth,format); owned.add(target); return target;
    }
}
