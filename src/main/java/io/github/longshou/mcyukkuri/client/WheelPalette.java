package io.github.longshou.mcyukkuri.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * The care wheel's colours and flat widgets: the translucent dark green fills, the warm light text and the gold line. The wheel
 * ({@link CareWheelHud}) and the profile window ({@link CareScreen}) draw from here so the window reads as part of the same UI.
 */
final class WheelPalette {
    static final int TEXT = 0xfff5f2e8, TEXT_GREY = 0xffa9b0aa, TEXT_HOVER = 0xff1c170f, CAPTION = 0xffdce3dc, NAME = 0xfff6e7c6;
    static final int FILL = 0xa0181f1b, FILL_OPEN = 0xc03a483e, FILL_GREY = 0x78202422, FILL_HOVER = 0xe6f0b857, FILL_GHOST = 0x50202a24;
    static final int FILL_DANGER = 0xa0682a26, FILL_DANGER_HOVER = 0xe6e06d62, FILL_ACCENT = 0xa0386644, FILL_RUNNING = 0xe03f8c56, FILL_DEAD = 0xa014241c;
    static final int LINE = 0xe6ffe6aa;
    /** The window's own backing: the wheel's fill, denser so a page of text stays readable over the world. */
    static final int PANEL = 0xe0141a17, EDGE = 0x90ffe6aa, CARD_EDGE = 0x606b7f70, STRIP = 0xb0141a17, FILL_ACCENT_DIM = 0x7026422f;

    private WheelPalette() {}

    /** The window's background. */
    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, PANEL);
        g.renderOutline(x, y, w, h, EDGE);
    }

    /** An inset block inside the window (cards in observe, lineage and rules pages). */
    static void card(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, FILL);
        g.renderOutline(x, y, w, h, CARD_EDGE);
    }

    /** A thin horizontal separator matching the wheel's translucent dividers. */
    static void divider(GuiGraphics g, int x, int y, int w) {
        g.fill(x, y, x + w, y + 1, FILL_OPEN);
    }

    /** A flat button: the wheel's sector fill, gold when hovered, grey when it cannot be pressed. */
    static final class Flat extends Button {
        Flat(Builder builder) { super(builder); }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            boolean over = active && isHoveredOrFocused();
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), !active ? FILL_GREY : over ? FILL_HOVER : FILL_OPEN);
            if (active) g.renderOutline(getX(), getY(), getWidth(), getHeight(), over ? EDGE : CARD_EDGE);
            var font = Minecraft.getInstance().font;
            Component label = GuiKit.ellipsize(font, getMessage(), getWidth() - 8);
            g.drawString(font, label, getX() + (getWidth() - font.width(label)) / 2, getY() + (getHeight() - 8) / 2,
                    !active ? TEXT_GREY : over ? TEXT_HOVER : TEXT, false);
        }
    }

    /** A flat house-rule toggle: green fill and gold left bar when on, dark translucent fill when off; read-only keeps state tint. */
    static final class RuleToggle extends Button {
        private final boolean on;

        RuleToggle(int x, int y, int w, int h, Component title, boolean on, Button.OnPress press) {
            super(x, y, w, h, title, press, DEFAULT_NARRATION);
            this.on = on;
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            boolean over = active && isHoveredOrFocused();
            int bg = !active ? (on ? FILL_ACCENT_DIM : FILL_GREY)
                    : over ? FILL_HOVER : on ? FILL_ACCENT : FILL;
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), bg);
            if (on) g.fill(getX(), getY(), getX() + 2, getY() + getHeight(), active ? LINE : EDGE);
            g.renderOutline(getX(), getY(), getWidth(), getHeight(), over ? EDGE : CARD_EDGE);
            var font = Minecraft.getInstance().font;
            int padLeft = on ? 6 : 5;
            Component label = GuiKit.ellipsize(font, getMessage(), getWidth() - padLeft - 4);
            int fg = !active ? TEXT_GREY : over ? TEXT_HOVER : on ? NAME : TEXT_GREY;
            g.drawString(font, label, getX() + padLeft, getY() + (getHeight() - 8) / 2, fg, false);
        }
    }

    /** A page tab: the open page is lit like the wheel's open category with a gold underline, the others are plain. */
    static final class Tab extends Button {
        private final int icon;

        Tab(int x, int y, int w, int h, Component title, int icon, Button.OnPress press) {
            super(x, y, w, h, title, press, DEFAULT_NARRATION);
            this.icon = icon;
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            boolean here = !active; // the current page's tab is the inactive one
            boolean over = active && isHoveredOrFocused();
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), here ? FILL_OPEN : over ? FILL_ACCENT : FILL);
            g.renderOutline(getX(), getY(), getWidth(), getHeight(), here ? EDGE : CARD_EDGE);
            if (here) g.fill(getX(), getY() + getHeight() - 2, getX() + getWidth(), getY() + getHeight(), LINE);
            var font = Minecraft.getInstance().font;
            Component label = GuiKit.ellipsize(font, getMessage(), getWidth() - (getWidth() >= 64 ? 24 : 8));
            int lw = font.width(label);
            boolean showIcon = getWidth() >= 64;
            if (showIcon) {
                int groupW = 16 + 3 + lw;
                int startX = getX() + (getWidth() - groupW) / 2;
                GuiKit.icon(g, startX, getY() + (getHeight() - 16) / 2, icon);
                g.drawString(font, label, startX + 19, getY() + (getHeight() - 8) / 2, here ? NAME : TEXT, false);
            } else {
                g.drawString(font, label, getX() + (getWidth() - lw) / 2, getY() + (getHeight() - 8) / 2, here ? NAME : TEXT, false);
            }
        }
    }
}
