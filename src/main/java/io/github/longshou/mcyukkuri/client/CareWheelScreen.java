package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.longshou.mcyukkuri.interaction.CareWheel;
import io.github.longshou.mcyukkuri.interaction.WheelGeometry;
import io.github.longshou.mcyukkuri.interaction.WheelService;
import io.github.longshou.mcyukkuri.interaction.WheelSnapshot;
import io.github.longshou.mcyukkuri.network.WheelPayload;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The care wheel: an inner ring of categories (hovering one fans its actions out over the outer ring; the inner ring itself never runs
 * anything) and the hub that opens the profile window. Modes without categories (penance, restraint) are one ring of direct actions.
 * All layout and hit testing is {@link WheelGeometry}; what is offered is the server's {@link WheelSnapshot}.
 */
final class CareWheelScreen extends Screen {
    /** A key press shorter than this is a tap: the wheel stays open for clicking instead of acting on release. */
    static final long TAP_MILLIS = 250;
    private static final double GAP = 1.4;
    private static final int TEXT = 0xfff5f2e8, TEXT_GREY = 0x66d2d7d2, TEXT_HOVER = 0xff1c170f, TIP = 0xffdce3dc;
    private static final int FILL = 0xdc181f1b, FILL_OPEN = 0xec3a483e, FILL_GREY = 0x8c1c201e, FILL_HOVER = 0xf0f0b857;
    private static final int FILL_DANGER = 0xdc682a26, FILL_DANGER_HOVER = 0xf0e06d62, FILL_ACCENT = 0xdc386644, FILL_HUB = 0xf014241c;
    private static final Set<String> DANGER = Set.of("discipline", "rough", "cold", "flick", "strike", "dislike", "grip", "roll", "lay_down");

    private final WheelPayload.Sync sync;
    private final Component target;
    private final List<WheelSnapshot.View> views;
    private final int[] sizes;
    private final long pressed;
    private boolean clickMode;
    private int open = -1;

    CareWheelScreen(WheelPayload.Sync sync, Component target, long pressed) {
        super(Component.translatable("key.mcyukkuri.care_wheel"));
        this.sync = sync;
        this.target = target;
        this.pressed = pressed;
        views = sync.snapshot().views();
        sizes = views.stream().mapToInt(view -> view.entries().size()).toArray();
        clickMode = !CareWheelClient.held(); // the key came up before the server answered: nothing to hold
    }

    private CareWheel.Mode mode() { return sync.snapshot().mode(); }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, 0x50000000);
    }

    @Override public void tick() {
        if (clickMode || CareWheelClient.held()) return;
        // The key came up: after a real hold that is the choice; a quick tap instead keeps the wheel open.
        var hit = hit(pointerX(), pointerY());
        if (System.currentTimeMillis() - pressed < TAP_MILLIS || hit.kind() == WheelGeometry.Kind.GROUP) clickMode = true;
        else choose(hit);
    }

    private static double pointerX() {
        var mc = Minecraft.getInstance();
        return mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / mc.getWindow().getScreenWidth();
    }

    private static double pointerY() {
        var mc = Minecraft.getInstance();
        return mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / mc.getWindow().getScreenHeight();
    }

    private WheelGeometry.Hit hit(double x, double y) {
        var hit = WheelGeometry.hit(x - width / 2.0, y - height / 2.0, sizes, open, mode().categories);
        if (hit.kind() == WheelGeometry.Kind.GROUP) open = hit.group();
        return hit;
    }

    private void choose(WheelGeometry.Hit hit) {
        switch (hit.kind()) {
            case HUB -> act(switch (mode()) {
                case YARD -> WheelService.ROLL_CALL;
                case ROLLCALL -> WheelService.YARD;
                default -> WheelService.PROFILE;
            });
            case ENTRY -> {
                var entry = views.get(hit.group()).entries().get(hit.entry());
                if (entry.enabled()) act(entry.key());
                else {
                    minecraft.player.displayClientMessage(Component.translatable("operation.mcyukkuri.refuse." + entry.reason()), true);
                    if (!clickMode) onClose();
                }
            }
            case GROUP -> { } // a category only opens
            case NONE -> onClose();
        }
    }

    private void act(String key) {
        PacketDistributor.sendToServer(new WheelPayload.Act(sync.entityId(), key));
        onClose();
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button != 0) return super.mouseClicked(x, y, button);
        choose(hit(x, y));
        return true;
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (clickMode && CareWheelClient.KEY.matches(key, scanCode)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    private static int[] hoverColors(String tone) {
        return DANGER.contains(tone) ? new int[] {FILL_DANGER, FILL_DANGER_HOVER} : new int[] {FILL, FILL_HOVER};
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        double cx = width / 2.0, cy = height / 2.0;
        var hit = hit(mouseX, mouseY);
        boolean hubHover = hit.kind() == WheelGeometry.Kind.HUB;
        int count = views.size();
        Component tip = Component.translatable("wheel.mcyukkuri.hint." + (clickMode ? "click" : "hold"));
        for (int i = 0; i < count; i++) {
            var view = views.get(i);
            double mid = WheelGeometry.sectorMid(i, count), half = 180.0 / count - GAP;
            if (mode().categories) {
                boolean opened = open == i, hover = hit.kind() == WheelGeometry.Kind.GROUP && hit.group() == i;
                int fill = opened || hover ? FILL_OPEN : DANGER.contains(view.key()) ? FILL_DANGER : FILL;
                sector(g, cx, cy, WheelGeometry.INNER_FROM, WheelGeometry.INNER_TO, mid - half, mid + half, fill);
                label(g, Component.translatable("wheel.mcyukkuri.group." + view.key()), cx, cy,
                        (WheelGeometry.INNER_FROM + WheelGeometry.INNER_TO) / 2, mid, opened ? 0xffffe6aa : TEXT);
                if (opened) {
                    int entries = view.entries().size();
                    for (int j = 0; j < entries; j++) {
                        var entry = view.entries().get(j);
                        double em = WheelGeometry.fanMid(mid, entries, j), eh = WheelGeometry.fanStep(entries) / 2 - GAP;
                        boolean over = hit.kind() == WheelGeometry.Kind.ENTRY && hit.group() == i && hit.entry() == j;
                        int[] colors = hoverColors(entry.key());
                        sector(g, cx, cy, WheelGeometry.OUTER_FROM, WheelGeometry.OUTER_TO, em - eh, em + eh,
                                !entry.enabled() ? FILL_GREY : over ? colors[1] : colors[0]);
                        label(g, entryLabel(entry), cx, cy, (WheelGeometry.OUTER_FROM + WheelGeometry.OUTER_TO) / 2, em,
                                !entry.enabled() ? TEXT_GREY : over ? TEXT_HOVER : TEXT);
                        if (over) tip = entryTip(entry);
                    }
                }
                if (hover) tip = Component.translatable("wheel.mcyukkuri.hint.group");
            } else {
                var entry = view.entries().get(0);
                boolean over = hit.kind() == WheelGeometry.Kind.ENTRY && hit.group() == i;
                int[] colors = hoverColors(entry.key());
                sector(g, cx, cy, WheelGeometry.INNER_FROM, WheelGeometry.OUTER_TO, mid - half, mid + half,
                        !entry.enabled() ? FILL_GREY : over ? colors[1] : entry.key().equals("release") || entry.key().equals("rub") ? FILL_ACCENT : colors[0]);
                label(g, entryLabel(entry), cx, cy, (WheelGeometry.INNER_FROM + WheelGeometry.OUTER_TO) / 2, mid,
                        !entry.enabled() ? TEXT_GREY : over ? TEXT_HOVER : TEXT);
                if (over) tip = entryTip(entry);
            }
        }
        sector(g, cx, cy, 0, WheelGeometry.HUB, 0, 360, hubHover ? FILL_OPEN : FILL_HUB);
        String hub = mode() == CareWheel.Mode.YARD ? ".rollcall" : mode() == CareWheel.Mode.ROLLCALL ? ".back" : "";
        g.drawCenteredString(font, Component.translatable("wheel.mcyukkuri.hub" + hub), (int) cx, (int) cy - 8, TEXT);
        g.drawCenteredString(font, Component.translatable("wheel.mcyukkuri.hub.sub" + hub), (int) cx, (int) cy + 2, TEXT_GREY | 0xff000000);
        if (hubHover) tip = Component.translatable("wheel.mcyukkuri.hub.tip" + hub);
        g.drawCenteredString(font, Component.translatable("wheel.mcyukkuri.mode." + mode().name().toLowerCase(java.util.Locale.ROOT), target),
                (int) cx, (int) (cy - WheelGeometry.OUTER_TO - 14), 0xfff6e7c6);
        g.drawCenteredString(font, tip, (int) cx, (int) (cy + WheelGeometry.OUTER_TO + 8), TIP);
    }

    private Component entryLabel(WheelSnapshot.Entry entry) {
        if (mode() == CareWheel.Mode.ROLLCALL) {
            // A roll-call sector reads as the pet's name with the way it lies from where the player looks; nothing more is known here.
            var pet = Minecraft.getInstance().level.getEntity(Integer.parseInt(entry.key().substring(WheelService.PET_PREFIX.length())));
            return Component.literal(entry.label() + " ").append(pet == null ? Component.literal("?") : pet.getDisplayName());
        }
        return Component.translatable("wheel.mcyukkuri.label." + CareWheel.labelKey(mode(), entry.key()));
    }

    private static Component entryTip(WheelSnapshot.Entry entry) {
        if (entry.key().startsWith(WheelService.PET_PREFIX)) return Component.translatable("wheel.mcyukkuri.hint.rollcall");
        return entry.enabled() ? Component.translatable("operation.mcyukkuri.help." + entry.key())
                : Component.translatable("wheel.mcyukkuri.greyed", Component.translatable("operation.mcyukkuri.refuse." + entry.reason()));
    }

    private void label(GuiGraphics g, Component text, double cx, double cy, double radius, double degrees, int color) {
        double rad = Math.toRadians(degrees);
        g.drawCenteredString(font, text, (int) Math.round(cx + radius * Math.cos(rad)), (int) Math.round(cy + radius * Math.sin(rad)) - 4, color);
    }

    /** A filled ring sector, degrees clockwise from the right; radius 0 makes a pie slice or, over 360 degrees, a disc. */
    private static void sector(GuiGraphics g, double cx, double cy, double from, double to, double a0, double a1, int color) {
        int steps = Math.max(2, (int) Math.ceil((a1 - a0) / 4));
        var pose = g.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= steps; i++) {
            double rad = Math.toRadians(a0 + (a1 - a0) * i / steps);
            double cos = Math.cos(rad), sin = Math.sin(rad);
            buffer.addVertex(pose, (float) (cx + to * cos), (float) (cy + to * sin), 0).setColor(color);
            buffer.addVertex(pose, (float) (cx + from * cos), (float) (cy + from * sin), 0).setColor(color);
        }
        BufferUploader.drawWithShader(buffer.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }
}
