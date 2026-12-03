package net.frameblend.output.recording;

import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import static org.junit.Assert.*;

public class HudCaptureOrderTest {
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
