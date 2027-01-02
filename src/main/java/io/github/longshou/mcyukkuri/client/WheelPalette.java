package io.github.longshou.mcyukkuri.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * The care wheel's colours and flat widgets: the translucent dark green fills, the warm light text and the gold line. The wheel
 * ({@link CareWheelHud}), the pet window ({@link PetScreen}) and the exam sheet ({@link ExamScreen}) draw from here so they read as one UI.
 */
final class WheelPalette {
    static final int TEXT = 0xfff5f3e8, TEXT_GREY = 0xffa9b0aa, TEXT_HOVER = 0xff281e10, CAPTION = 0xffdce3dc, NAME = 0xffffe6aa, MARK = 0xffffd166;
    // The ring's fills are nearly solid: a bright speech bubble behind it must not disturb a label.
    static final int FILL = 0xf4141c18, FILL_OPEN = 0xf836463e, FILL_GREY = 0xea2a2e30, FILL_HOVER = 0xf8ffd166, FILL_GHOST = 0x50202a24;
    static final int FILL_DANGER = 0xf45c2826, FILL_DANGER_HOVER = 0xf8e06d62, FILL_ACCENT = 0xff365c46, FILL_RUNNING = 0xf4347a4c, FILL_DEAD = 0xa014241c;
    /** The dark round ground under the icon of the chosen sector: gold and red icons would be lost in the sector's own colour. */
    static final int ICON_GROUND = 0xff1e2420;
    /** A danger button under the mouse: still dark, so it does not pass for the armed one. */
    static final int FILL_DANGER_BUTTON = 0xff86352f;
    static final int LINE = 0xffffd678, EDGE_DOT = 0xff1e1a14;
    /** The window's own backing: the wheel's fill, denser so a page of text stays readable over the world. */
    static final int PANEL = 0xf0141a17, EDGE = 0x96ffe6aa, CARD = 0xeb1e2823, CARD_EDGE = 0x786b7f70, STRIP = 0xd20e1411, FILL_ACCENT_DIM = 0x9026422f;
    /** Marks of the window: exam items met and missed (shaky ones are {@link #MARK}), and a skill step not yet reached. */
    static final int GOOD = 0xff78c478, BAD = 0xffe26a60, PIP_OFF = 0xff46524b;

    private WheelPalette() {}

    /** The window's background. */
    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, PANEL);
        g.renderOutline(x, y, w, h, EDGE);
    }

    /** An inset block inside the window (cards in observe, lineage and rules pages). */
    static void card(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, CARD);
        g.renderOutline(x, y, w, h, CARD_EDGE);
    }

    /** A thin horizontal separator matching the wheel's translucent dividers. */
    static void divider(GuiGraphics g, int x, int y, int w) {
        g.fill(x, y, x + w, y + 1, FILL_OPEN);
    }

    /** Where a widget takes clicks, for one that scrolls inside a page. */
    interface Clip { boolean holds(double x, double y); }

    /** A label wrapped and centred on a widget; nothing is cut off. */
    private static void label(GuiGraphics g, Component text, int x, int y, int w, int h, int color, boolean centred) {
        var font = Minecraft.getInstance().font;
        var lines = font.split(text, Math.max(16, w));
        int top = y + (h - lines.size() * 10 + 2) / 2;
        for (int i = 0; i < lines.size(); i++)
            g.drawString(font, lines.get(i), centred ? x + (w - font.width(lines.get(i))) / 2 : x, top + i * 10, color, false);
    }

    /** A flat button: the wheel's sector fill, gold when hovered, grey when it cannot be pressed. */
    static final class Flat extends Button {
        Clip clip;
        /** Undoes something for good: drawn in the danger colour, and {@link #armed} once the next click does it. */
        boolean danger, armed;

        Flat(Builder builder) { super(builder); }

        @Override public boolean mouseClicked(double x, double y, int button) {
            return (clip == null || clip.holds(x, y)) && super.mouseClicked(x, y, button);
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            boolean over = active && isHoveredOrFocused();
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), !active ? FILL_GREY
                    : armed ? BAD : danger ? (over ? FILL_DANGER_BUTTON : FILL_DANGER) : over ? FILL_HOVER : FILL_ACCENT);
            // A disabled button keeps its edge, so it still reads as a button and not as a line of text.
            g.renderOutline(getX(), getY(), getWidth(), getHeight(), armed ? NAME : danger ? BAD : over ? EDGE : CARD_EDGE);
            if (armed) g.renderOutline(getX() + 1, getY() + 1, getWidth() - 2, getHeight() - 2, NAME);
            label(g, getMessage(), getX() + 2, getY(), getWidth() - 4, getHeight(),
                    !active ? TEXT_GREY : armed || over && !danger ? TEXT_HOVER : TEXT, true);
        }
    }

    /** A flat house-rule toggle: green fill and gold left bar when on, dark translucent fill when off; read-only keeps state tint. */
    static final class RuleToggle extends Button {
        private final boolean on;
        Clip clip;

        RuleToggle(int x, int y, int w, int h, Component title, boolean on, Button.OnPress press) {
            super(x, y, w, h, title, press, DEFAULT_NARRATION);
            this.on = on;
        }

        @Override public boolean mouseClicked(double x, double y, int button) {
            return (clip == null || clip.holds(x, y)) && super.mouseClicked(x, y, button);
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            boolean over = active && isHoveredOrFocused();
            int bg = !active ? (on ? FILL_ACCENT_DIM : FILL_GREY)
                    : over ? FILL_HOVER : on ? FILL_ACCENT : FILL;
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), bg);
            if (on) g.fill(getX(), getY(), getX() + 2, getY() + getHeight(), active ? LINE : EDGE);
            g.renderOutline(getX(), getY(), getWidth(), getHeight(), over ? EDGE : CARD_EDGE);
            label(g, getMessage(), getX() + 7, getY(), getWidth() - 11, getHeight(), over ? TEXT_HOVER : on ? NAME : TEXT_GREY, false);
        }
    }

    /** A page tab: the open page is lit with a gold underline, the others are plain. */
    static final class Tab extends Button {
        Tab(int x, int y, int w, int h, Component title, Button.OnPress press) {
            super(x, y, w, h, title, press, DEFAULT_NARRATION);
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            boolean here = !active; // the current page's tab is the inactive one
            boolean over = active && isHoveredOrFocused();
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), here ? FILL_OPEN : over ? FILL_ACCENT : FILL);
            g.renderOutline(getX(), getY(), getWidth(), getHeight(), here ? EDGE : CARD_EDGE);
            if (here) g.fill(getX(), getY() + getHeight() - 2, getX() + getWidth(), getY() + getHeight(), LINE);
            label(g, getMessage(), getX() + 2, getY(), getWidth() - 4, getHeight(), here ? NAME : TEXT, true);
        }
    }
}
