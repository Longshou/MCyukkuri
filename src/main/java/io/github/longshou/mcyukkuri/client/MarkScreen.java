package io.github.longshou.mcyukkuri.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Lightweight one-line prompt for "记一笔": keeps the live scene visible without pausing so the 5 s tail runs normally.
 * Both Enter and Esc save and close.
 */
final class MarkScreen extends Screen {
    private static final int BOX_WIDTH = 360;
    private static final int BOX_HEIGHT = 20;
    private static final int MAX_LEN = 240;

    private final int requestId;
    private EditBox input;
    private boolean done;

    MarkScreen(int requestId) {
        super(Component.translatable("key.mcyukkuri.mark"));
        this.requestId = requestId;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        int w = Math.min(BOX_WIDTH, width - 40);
        int x = (width - w) / 2;
        int y = height - 64;
        String kept = input == null ? "" : input.getValue();
        input = new EditBox(font, x, y, w, BOX_HEIGHT, Component.translatable("mark.mcyukkuri.prompt"));
        input.setMaxLength(MAX_LEN);
        input.setHint(Component.translatable("mark.mcyukkuri.prompt"));
        input.setValue(kept);
        addRenderableWidget(input);
        setInitialFocus(input);
        input.setFocused(true);
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        // Keep the world view unobstructed behind the one-line box.
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        int pad = 6;
        int x0 = input.getX() - pad;
        int y0 = input.getY() - 16;
        int x1 = input.getX() + input.getWidth() + pad;
        int y1 = input.getY() + input.getHeight() + pad;
        graphics.fill(x0, y0, x1, y1, 0xb0181818);
        graphics.drawString(font, Component.translatable("key.mcyukkuri.mark"), input.getX(), input.getY() - 12, 0xfff5e6c8, false);
        super.render(graphics, mouseX, mouseY, partial);
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_ESCAPE) {
            saveAndClose();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override public void onClose() { saveAndClose(); }

    @Override public void removed() {
        if (!done) {
            done = true;
            PlaytestMarkClient.submit(requestId, input == null ? "" : input.getValue());
        }
        super.removed();
    }

    private void saveAndClose() {
        if (done) return;
        done = true;
        PlaytestMarkClient.submit(requestId, input == null ? "" : input.getValue());
        minecraft.setScreen(null);
    }
}
