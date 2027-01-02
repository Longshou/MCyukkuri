package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.pet.exam.ExamMenu;
import io.github.longshou.mcyukkuri.pet.exam.ExamMenu.ButtonId;
import io.github.longshou.mcyukkuri.pet.exam.ExamMenu.Data;
import io.github.longshou.mcyukkuri.pet.exam.ExamSession;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import static io.github.longshou.mcyukkuri.client.GuiKit.CHIP_WIDTH;
import static io.github.longshou.mcyukkuri.client.GuiKit.ICON_EXAM;
import static io.github.longshou.mcyukkuri.client.GuiKit.chip;
import static io.github.longshou.mcyukkuri.client.GuiKit.icon;
import static io.github.longshou.mcyukkuri.client.GuiKit.readiness;

public final class ExamScreen extends AbstractContainerScreen<ExamMenu> {
    private static final int WIDTH = 340, CERTIFY_Y = 65, REISSUE_Y = 107, FOOT = 140;
    private final Button[] actions = new Button[ButtonId.COUNT];

    public ExamScreen(ExamMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageHeight = 164;
    }

    /** The two actions' width; their refusals stand to the right of them. */
    private int actionWidth() { return Math.min(138, (imageWidth - 30) / 2); }

    @Override protected void init() {
        imageWidth = Math.min(WIDTH, width - 8);
        super.init();
        add(ButtonId.PREVIOUS, 8, 6, 28, Component.literal("<"));
        add(ButtonId.NEXT, 40, 6, 28, Component.literal(">"));
        add(ButtonId.CERTIFY, 12, CERTIFY_Y + 3, actionWidth(), Component.translatable("exam.mcyukkuri.btn.certify"));
        add(ButtonId.REISSUE, 12, REISSUE_Y + 3, actionWidth(), Component.translatable("exam.mcyukkuri.btn.reissue"));
        add(ButtonId.LOG, imageWidth - 190, FOOT, 116, Component.translatable("exam.mcyukkuri.btn.log"));
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(leftPos + imageWidth - 68, topPos + FOOT, 60, 18).build(WheelPalette.Flat::new));
        updateButtons();
    }

    private void add(int id, int x, int y, int width, Component title) {
        actions[id] = addRenderableWidget(Button.builder(title, b -> {
            if (minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }).bounds(leftPos + x, topPos + y, width, 18).build(WheelPalette.Flat::new));
    }

    @Override protected void containerTick() {
        super.containerTick();
        updateButtons();
    }

    private void updateButtons() {
        boolean has = menu.value(Data.SUBJECT_COUNT) > 0;
        actions[ButtonId.PREVIOUS].active = actions[ButtonId.NEXT].active = menu.value(Data.SUBJECT_COUNT) > 1;
        actions[ButtonId.CERTIFY].active = has && (menu.value(Data.CERTIFY_REFUSAL) == 0
                || ExamSession.REASONS.get(menu.value(Data.CERTIFY_REFUSAL)).equals("not_adopted"));
        actions[ButtonId.REISSUE].active = has && menu.value(Data.REISSUE_REFUSAL) == 0;
        actions[ButtonId.LOG].active = has && menu.value(Data.LAST_OUTCOME) != 0;
        if (has) {
            var target = BadgeGrade.of(menu.value(Data.TARGET));
            actions[ButtonId.CERTIFY].setMessage(Component.translatable("exam.mcyukkuri.ui.certify", Component.translatable("badge.mcyukkuri.profile.grade." + target.id()), ExamSession.fee(target)));
            actions[ButtonId.REISSUE].setMessage(Component.translatable("exam.mcyukkuri.ui.reissue", ExamSession.REISSUE_FEE));
        }
    }

    @Override protected void renderBg(GuiGraphics g, float partial, int x, int y) {
        WheelPalette.panel(g, leftPos, topPos, imageWidth, imageHeight);
        icon(g, leftPos + imageWidth - 24, topPos + 6, ICON_EXAM);
        WheelPalette.card(g, leftPos + 8, topPos + 28, imageWidth - 16, 31);
        if (menu.value(Data.SUBJECT_COUNT) > 0) {
            WheelPalette.card(g, leftPos + 8, topPos + CERTIFY_Y, imageWidth - 16, 38);
            WheelPalette.card(g, leftPos + 8, topPos + REISSUE_Y, imageWidth - 16, 24);
        }
    }

    @Override protected void renderLabels(GuiGraphics g, int mx, int my) {
        int wide = imageWidth - 32;
        if (menu.value(Data.SUBJECT_COUNT) == 0) {
            fitted(g, Component.translatable("exam.mcyukkuri.ui.no_subject"), 16, 33, wide, WheelPalette.TEXT);
            fitted(g, Component.translatable("exam.mcyukkuri.ui.no_subject_hint"), 16, 45, wide, WheelPalette.TEXT_GREY);
        } else {
            int speciesId = menu.value(Data.SPECIES);
            var species = speciesId == 0 ? Component.empty()
                    : Component.translatable("entity.mcyukkuri." + YukkuriVariant.values()[speciesId - 1].assetId());
            var subject = Component.translatable("exam.mcyukkuri.ui.subject", menu.value(Data.SUBJECT_INDEX),
                    menu.value(Data.SUBJECT_COUNT), species, Component.translatable("exam.mcyukkuri.ui.relation." + menu.value(Data.RELATION)));
            fitted(g, subject, 76, 11, imageWidth - 104, WheelPalette.TEXT);
            int grade = menu.value(Data.GRADE), outcome = menu.value(Data.LAST_OUTCOME) - 1;
            chip(g, 16, 33, grade);
            g.drawString(font, Component.translatable("badge.mcyukkuri.profile.grade." + grade), 16 + CHIP_WIDTH, 33, WheelPalette.NAME, false);
            var last = outcome < 0 ? Component.translatable("window.mcyukkuri.none")
                    : Component.translatable("exam.mcyukkuri.outcome." + outcome, Component.translatable("badge.mcyukkuri.profile.grade." + menu.value(Data.LAST_GRADE)));
            fitted(g, last, 16, 45, wide, WheelPalette.TEXT_GREY);
            refusal(g, Data.CERTIFY_REFUSAL, CERTIFY_Y);
            refusal(g, Data.REISSUE_REFUSAL, REISSUE_Y);
            if (grade < BadgeGrade.GOLD.id())
                fitted(g, readiness(BadgeGrade.of(menu.value(Data.TARGET)), menu.value(Data.READINESS)), 16, CERTIFY_Y + 26, wide, WheelPalette.CAPTION);
        }
        fitted(g, Component.translatable("exam.mcyukkuri.ui.emeralds", menu.value(Data.EMERALDS)), 16, FOOT + 5, imageWidth - 214, WheelPalette.TEXT_GREY);
    }

    /** One line in its room; a line that is too long is drawn narrower rather than cut. */
    private void fitted(GuiGraphics g, Component text, int x, int y, int room, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        float squeeze = Math.min(1, room / (float) Math.max(1, font.width(text)));
        g.pose().scale(squeeze, 1, 1);
        g.drawString(font, text, 0, 0, color, false);
        g.pose().popPose();
    }

    private void refusal(GuiGraphics g, int slot, int top) {
        int code = menu.value(slot), x = actionWidth() + 18;
        if (code == 0) return;
        var reason = Component.translatable("exam.mcyukkuri.refuse." + ExamSession.REASONS.get(code));
        var lines = font.split(reason, imageWidth - x - 12);
        for (int i = 0; i < Math.min(2, lines.size()); i++) g.drawString(font, lines.get(i), x, top + 3 + i * font.lineHeight, WheelPalette.BAD, false);
    }
}
