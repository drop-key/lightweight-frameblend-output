package net.frameblend.output.recording;

import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import static org.junit.Assert.*;

public class HudCaptureOrderTest {
    @Test public void actualWorldProjectionIsUploadedAfterViewEffectsAndBeforeWorldRendering() throws Exception {
        var node = new ClassNode();
        try (var stream = getClass().getResourceAsStream("/net/minecraft/client/renderer/GameRenderer.class")) {
            assertNotNull(stream); new ClassReader(stream).accept(node, 0);
        }
        var render = node.methods.stream().filter(m -> m.name.equals("renderLevel")).findFirst().orElseThrow();
        int effect = -1, upload = -1, world = -1, uploads = 0, index = 0;
        for (var instruction : render.instructions) {
            if (instruction instanceof MethodInsnNode call) {
                if (call.name.equals("bobView") || call.name.equals("bobHurt")) effect = index;
                if (call.owner.equals("net/minecraft/client/renderer/ProjectionMatrixBuffer") && call.name.equals("getBuffer")
                        && call.desc.equals("(Lorg/joml/Matrix4f;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;")) { upload = index; uploads++; }
                if (call.owner.equals("net/minecraft/client/renderer/LevelRenderer") && call.name.equals("render")) world = index;
            }
            index++;
        }
        assertEquals("Capture the exact projection argument once per world frame", 1, uploads);
        assertTrue(effect >= 0 && effect < upload && upload < world);
    }

    @Test public void originalPreEntityCapturePointStillExists() throws Exception {
        var node = new ClassNode();
        try (var stream = getClass().getResourceAsStream("/net/minecraft/client/renderer/LevelRenderer.class")) {
            assertNotNull(stream); new ClassReader(stream).accept(node, 0);
        }
        var render = node.methods.stream().filter(m -> m.name.equals("lambda$addMainPass$0")).findFirst().orElseThrow();
        int calls = 0;
        for (var instruction : render.instructions) if (instruction instanceof MethodInsnNode call
                && call.owner.equals("net/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame")
                && call.name.equals("executeSolid")) calls++;
        assertEquals("Capture before the same entity pass as the original mod", 1, calls);
    }

    @Test public void worldProcessingPrecedesTheGuiDepthClearAndHudDraws() throws Exception {
        var node = new ClassNode();
        try (var stream = getClass().getResourceAsStream("/net/minecraft/client/renderer/GameRenderer.class")) {
            assertNotNull(stream); new ClassReader(stream).accept(node, 0);
        }
        var render = node.methods.stream().filter(m -> m.name.equals("render")).findFirst().orElseThrow();
        int world = -1, clear = -1, gui = -1, clears = 0, index = 0;
        for (var instruction : render.instructions) {
            if (instruction instanceof MethodInsnNode call) {
                if (call.name.equals("renderLevel")) world = index;
                if (call.owner.equals("com/mojang/blaze3d/systems/CommandEncoder") && call.name.equals("clearDepthTexture")) { clear = index; clears++; }
                if (call.owner.equals("net/minecraft/client/gui/render/GuiRenderer") && call.name.equals("render")) gui = index;
            }
            index++;
        }
        assertEquals("The pre-HUD injection needs an unambiguous GUI depth clear", 1, clears);
        assertTrue(world >= 0 && world < clear && clear < gui);
    }
}
