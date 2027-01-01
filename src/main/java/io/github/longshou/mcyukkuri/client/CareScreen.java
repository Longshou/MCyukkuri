package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.interaction.CareAction;
import io.github.longshou.mcyukkuri.interaction.CareMenu;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import org.joml.Vector2i;

public final class CareScreen extends AbstractContainerScreen<CareMenu> {
    final ShopInfoPanel shopInfo = new ShopInfoPanel();
    private static final int MARGIN = 6, GAP = 4, CARD_PAD = 4, SECTION_HEAD = 15, FOOT_HEIGHT = 16;
    private static final int TAB_HEIGHT = 18, RULES_HEAD = 16, RULES_COLS = 2;
    /** SHOP is the shop card (the only page with action buttons); the rest is the profile window, drawn in the wheel's palette. */
    private enum Page { SHOP, OBSERVE, LINEAGE, RULES }
    private boolean rulesPage;
    private int rulesMask;
    private final int[] rows = new int[CareAction.GROUP_COUNT];
    private final int[] sectionX = new int[CareAction.GROUP_COUNT];
    private final CareInspection inspection;
    private int columnWidth, rowPitch, contentTop, contentHeight, sectionsTop;
    private long actions;
    private Page page;
    private boolean pageChanged, givingUp;

    public CareScreen(CareMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        inspection = new CareInspection(menu);
        // The shop card lists its actions; the profile window (opened from the care wheel's profile item) has none: the care actions are the wheel's.
        page = menu.shop() ? Page.SHOP : Page.OBSERVE;
    }

    @Override protected void init() {
        super.init();
        buttons();
    }

    @Override protected void containerTick() {
        super.containerTick();
        if (pageChanged || rulesPage != menu.rulesPage() || page == Page.RULES && rulesMask != menu.rulesMask()
                || page == Page.SHOP && actions != menu.actions()) {
            pageChanged = false;
            buttons();
        }
    }

    private static Component heading(int group) {
        return Component.translatable("operation.mcyukkuri.group." + group);
    }

    private int sectionHeight(int rowCount) {
        return SECTION_HEAD + rowCount * rowPitch + CARD_PAD;
    }

    private void buttons() {
        actions = menu.actions();
        rulesPage = menu.rulesPage();
        rulesMask = menu.rulesMask();
        if (!rulesPage && page == Page.RULES) page = Page.OBSERVE;
        setFocused(null);
        clearWidgets();
        Arrays.fill(rows, 0);
        int idealColumn = 106;
        for (var action : CareAction.values()) {
            if ((actions & (1L << action.id())) == 0) continue;
            rows[action.group]++;
            idealColumn = Math.max(idealColumn, font.width(action.title()) + 2 * CARD_PAD + 10);
        }
        int groups = 0, longest = 0;
        for (int count : rows) {
            if (count > 0) groups++;
            longest = Math.max(longest, count);
        }
        int available = width - 4 * MARGIN;
        int gaps = Math.max(0, groups - 1) * GAP;
        columnWidth = Math.min(Math.min(132, idealColumn), (available - gaps) / Math.max(1, groups));
        int contentWidth = groups * columnWidth + gaps;
        imageWidth = Math.min(width - 2 * MARGIN, Math.max(menu.shop() ? 218 : 366, contentWidth + 2 * MARGIN));

        boolean hasTabs = !menu.shop();
        contentTop = MARGIN + (hasTabs ? TAB_HEIGHT + GAP : 0);
        sectionsTop = contentTop + StatusStrip.CARD_HEIGHT + GAP;
        int footer = FOOT_HEIGHT + GAP + MARGIN;
        int rowSpace = height - 2 * MARGIN - sectionsTop - footer - sectionHeight(0);
        rowPitch = Math.min(19, Math.max(10, rowSpace / Math.max(1, longest)));
        int sectionsHeight = longest == 0 ? 22 : sectionHeight(longest);
        contentHeight = StatusStrip.CARD_HEIGHT + GAP + sectionsHeight;
        if (hasTabs) contentHeight = Math.max(contentHeight, Math.min(148, height - contentTop - footer - MARGIN));
        if (page == Page.RULES) {
            int ruleRows = (HouseRule.values().length + RULES_COLS - 1) / RULES_COLS;
            int rulesNeed = RULES_HEAD + GAP + 2 * 3 + ruleRows * 18;
            contentHeight = Math.min(Math.max(contentHeight, rulesNeed), Math.max(80, height - contentTop - footer - MARGIN));
        }
        imageHeight = contentTop + contentHeight + footer;
        leftPos = (width - imageWidth) / 2;
        topPos = (height - imageHeight) / 2;

        if (hasTabs) {
            tab(Page.OBSERVE, "observe", GuiKit.ICON_LIVE);
            tab(Page.LINEAGE, "lineage", GuiKit.ICON_PROFILE);
            if (rulesPage) tab(Page.RULES, "rules", GuiKit.ICON_STATUS);
        }
        if (page == Page.SHOP) actionButtons(contentWidth);
        if (page == Page.RULES) {
            var all = HouseRule.values();
            int ruleRows = (all.length + RULES_COLS - 1) / RULES_COLS;
            int gridTop = topPos + contentTop + RULES_HEAD + GAP;
            int gridH = contentHeight - RULES_HEAD - GAP;
            int pitch = Math.min(19, Math.max(12, (gridH - 6) / ruleRows));
            int pad = 3, colGap = 4;
            int colW = (imageWidth - 2 * MARGIN - 2 * pad - (RULES_COLS - 1) * colGap) / RULES_COLS;
            int startX = leftPos + MARGIN + pad;
            int startY = gridTop + Math.max(3, (gridH - ruleRows * pitch) / 2);
            for (var rule : all) {
                int i = rule.ordinal();
                int col = i % RULES_COLS, row = i / RULES_COLS;
                boolean on = (rulesMask & rule.bit()) != 0;
                var name = Component.translatable("rules.mcyukkuri." + rule.key());
                var label = Component.translatable(on ? "options.on.composed" : "options.off.composed", name);
                var toggle = new WheelPalette.RuleToggle(startX + col * (colW + colGap), startY + row * pitch, colW, pitch - 1, label, on,
                        b -> minecraft.gameMode.handleInventoryButtonClick(menu.containerId, CareMenu.RULE_BUTTON + i));
                toggle.active = !menu.readonly(); // read from afar: the rules are shown, never changed
                addRenderableWidget(toggle);
            }
        }
        int footerY = topPos + imageHeight - MARGIN - FOOT_HEIGHT;
        if (page == Page.OBSERVE) {
            addRenderableWidget(Button.builder(CareInspection.text("reset"), button -> inspection.reset())
                    .bounds(leftPos + MARGIN, footerY, Math.min(112, (imageWidth - 82) / 2 - MARGIN - GAP), FOOT_HEIGHT)
                    .build(button()));
            if (rulesPage && !menu.readonly()) {
                // The first click only asks, the second gives the pet up.
                int room = Math.min(112, (imageWidth - 82) / 2 - MARGIN - GAP);
                addRenderableWidget(Button.builder(Component.translatable(givingUp ? "care.mcyukkuri.abandon.sure" : "care.mcyukkuri.abandon"), button -> {
                    if (givingUp) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, CareMenu.ABANDON_BUTTON);
                    givingUp = !givingUp;
                    pageChanged = true;
                }).bounds(leftPos + imageWidth - MARGIN - room, footerY, room, FOOT_HEIGHT)
                        .tooltip(Tooltip.create(Component.translatable("operation.mcyukkuri.help.abandon"))).build(button()));
            }
        }
        if (page == Page.RULES) {
            var sync = Button.builder(Component.translatable("rules.mcyukkuri.sync_nearby"),
                            button -> minecraft.gameMode.handleInventoryButtonClick(menu.containerId, CareMenu.RULE_SYNC_BUTTON))
                    .bounds(leftPos + MARGIN, footerY, Math.min(130, (imageWidth - 82) / 2 - MARGIN - GAP), FOOT_HEIGHT)
                    .tooltip(Tooltip.create(Component.translatable("rules.mcyukkuri.sync_nearby.help")))
                    .build(button());
            sync.active = !menu.readonly();
            addRenderableWidget(sync);
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose())
                .bounds(leftPos + (imageWidth - 82) / 2, footerY, 82, FOOT_HEIGHT).build(button()));
    }

    /** The shop card keeps the shared textured buttons; the profile window's are flat in the wheel's palette. */
    private Function<Button.Builder, Button> button() {
        return menu.shop() ? GuiKit.ActionButton::new : WheelPalette.Flat::new;
    }

    private void tab(Page target, String key, int icon) {
        int count = rulesPage ? 3 : 2; // observe, lineage and, for an owner's pet, the house rules
        int tabWidth = (imageWidth - 2 * MARGIN - (count - 1) * GAP) / count;
        var tab = new WheelPalette.Tab(leftPos + MARGIN + (target.ordinal() - Page.OBSERVE.ordinal()) * (tabWidth + GAP), topPos + MARGIN,
                tabWidth, TAB_HEIGHT, CareInspection.text(key), icon, button -> {
                    page = target;
                    givingUp = false;
                    inspection.changeTab();
                    pageChanged = true;
                });
        tab.active = page != target;
        addRenderableWidget(tab);
    }

    private void actionButtons(int contentWidth) {
        int x = (imageWidth - contentWidth) / 2;
        for (int group = 0; group < rows.length; group++) {
            if (rows[group] == 0) continue;
            sectionX[group] = x;
            x += columnWidth + GAP;
        }
        int[] nextRow = new int[rows.length];
        for (var action : CareAction.values()) {
            if ((actions & (1L << action.id())) == 0) continue;
            int group = action.group;
            addRenderableWidget(Button.builder(action.title(), button -> minecraft.gameMode.handleInventoryButtonClick(menu.containerId, action.id()))
                    .bounds(leftPos + sectionX[group] + CARD_PAD, topPos + sectionsTop + SECTION_HEAD + nextRow[group]++ * rowPitch,
                            columnWidth - 2 * CARD_PAD, rowPitch - 1)
                    .tooltip(Tooltip.create(action.help())).build(button()));
        }
    }

    @Override public void renderTransparentBackground(GuiGraphics g) {
        super.renderTransparentBackground(g);
    }

    @Override protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        if (menu.shop()) GuiKit.panel(g, leftPos, topPos, imageWidth, imageHeight);
        else WheelPalette.panel(g, leftPos, topPos, imageWidth, imageHeight);
        int x = leftPos + MARGIN, y = topPos + contentTop, w = imageWidth - 2 * MARGIN;
        if (page == Page.OBSERVE) {
            inspection.renderObserve(g, font, x, y, w, contentHeight);
            return;
        }
        if (page == Page.LINEAGE) {
            inspection.renderLineage(g, font, x, y, w, contentHeight);
            return;
        }
        if (page == Page.RULES) {
            WheelPalette.card(g, x, y, w, RULES_HEAD);
            WheelPalette.card(g, x, y + RULES_HEAD + GAP, w, contentHeight - RULES_HEAD - GAP);
            return;
        }
        for (int group = 0; group < rows.length; group++) {
            if (rows[group] > 0) {
                GuiKit.card(g, leftPos + sectionX[group], topPos + sectionsTop, columnWidth, sectionHeight(rows[group]), false);
            }
        }
    }

    @Override protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        if (page == Page.RULES) {
            int cardW = imageWidth - 2 * MARGIN;
            int tx = MARGIN + 5, ty = contentTop + (RULES_HEAD - 8) / 2;
            var toldText = Component.translatable(menu.told() ? "rules.mcyukkuri.told" : "rules.mcyukkuri.untold");
            g.drawString(font, toldText, tx, ty, menu.told() ? WheelPalette.NAME : WheelPalette.TEXT_GREY, false);
            tx += font.width(toldText);
            var sep = Component.literal(" · ");
            g.drawString(font, sep, tx, ty, WheelPalette.CAPTION, false);
            tx += font.width(sep);
            var obey = Component.translatable("rules.mcyukkuri.obedience." + menu.obedienceBand());
            g.drawString(font, obey, tx, ty, WheelPalette.TEXT, false);
            tx += font.width(obey);
            if (menu.spoilBand() > 0 && menu.spoilBand() < io.github.longshou.mcyukkuri.pet.SpoilSteps.Step.values().length) {
                var spoilKey = io.github.longshou.mcyukkuri.pet.SpoilSteps.statusKey(io.github.longshou.mcyukkuri.pet.SpoilSteps.Step.values()[menu.spoilBand()]);
                if (!spoilKey.isEmpty()) {
                    var spoilSep = Component.literal(" · ");
                    g.drawString(font, spoilSep, tx, ty, WheelPalette.CAPTION, false);
                    tx += font.width(spoilSep);
                    g.drawString(font, Component.translatable(spoilKey), tx, ty, WheelPalette.TEXT, false);
                }
            }
            if (menu.readonly()) {
                var ro = Component.translatable("rules.mcyukkuri.readonly");
                g.drawString(font, ro, MARGIN + cardW - 5 - font.width(ro), ty, WheelPalette.TEXT_GREY, false);
            }
            return;
        }
        if (page != Page.SHOP) return;
        int headerWidth = imageWidth - 2 * MARGIN;
        if (menu.shop()) {
            GuiKit.statusCard(g, MARGIN, contentTop, headerWidth, StatusStrip.CARD_HEIGHT);
            g.drawString(font, GuiKit.ellipsize(font, title, headerWidth - 12), MARGIN + 6, contentTop + 6, GuiKit.INK, false);
            if ((actions & (1L << CareAction.SHOP_CANCEL.id())) != 0) {
                g.drawString(font, Component.translatable("shop.mcyukkuri.mark.own"), MARGIN + 6, contentTop + 22, GuiKit.INK, false);
            } else if (menu.target() != null && menu.target().reservedBy().isPresent()) {
                g.drawString(font, Component.translatable("shop.mcyukkuri.mark.other"), MARGIN + 6, contentTop + 22, GuiKit.SOFT, false);
            }
        } else if (menu.target() == null) {
            GuiKit.statusCard(g, MARGIN, contentTop, headerWidth, StatusStrip.CARD_HEIGHT);
            var name = Component.literal(title.getString());
            g.drawString(font, GuiKit.ellipsize(font, name, headerWidth - 12), MARGIN + 6, contentTop + 6, GuiKit.INK, false);
        } else {
            var fullName = StatusStrip.of(menu.target()).renderCard(g, font, MARGIN, contentTop, headerWidth, StatusStrip.CARD_HEIGHT);
            if (fullName != null && GuiKit.over(mouseX, mouseY, leftPos + MARGIN, topPos + contentTop, headerWidth, 18)) {
                setTooltipForNextRenderPass(fullName);
            }
        }
        if (actions == 0) {
            var notice = Component.translatable("operation.mcyukkuri.no_actions");
            g.drawString(font, notice, (imageWidth - font.width(notice)) / 2, sectionsTop + 7, GuiKit.SOFT, false);
        } else {
            for (int group = 0; group < rows.length; group++) {
                if (rows[group] > 0) g.drawString(font, heading(group), sectionX[group] + CARD_PAD + 2, sectionsTop + 4, GuiKit.INK, false);
            }
        }
    }

    private boolean overContent(double x, double y, int w) {
        return x >= leftPos + MARGIN && x < leftPos + MARGIN + w
                && y >= topPos + contentTop && y < topPos + contentTop + contentHeight;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (shopInfo.mouseClicked(x, y, button)) return true;
        if (page == Page.OBSERVE && button == 0 && overContent(x, y, CareInspection.previewWidth(imageWidth - 2 * MARGIN))) {
            inspection.startDrag();
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return shopInfo.open() || (button == 0 && inspection.drag(dx, dy)) || super.mouseDragged(x, y, button, dx, dy);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        return shopInfo.open() || (button == 0 && inspection.endDrag()) || super.mouseReleased(x, y, button);
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (shopInfo.open()) return true;
        int w = imageWidth - 2 * MARGIN;
        if (page != Page.SHOP && vertical != 0 && overContent(x, y, w)) {
            if (page == Page.OBSERVE && overContent(x, y, CareInspection.previewWidth(w))) inspection.zoom(vertical);
            else inspection.scroll(vertical);
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        if (shopInfo.open()) {
            super.render(g, -1, -1, partial);
            shopInfo.render(g, mouseX, mouseY, partial);
            return;
        }
        super.render(g, mouseX, mouseY, partial);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        return shopInfo.keyPressed(key) || super.keyPressed(key, scanCode, modifiers);
    }

    @Override public void setTooltipForNextRenderPass(List<FormattedCharSequence> lines,
                                                      ClientTooltipPositioner vanilla, boolean override) {
        super.setTooltipForNextRenderPass(lines, (w, h, x, y, tipW, tipH) -> {
            var position = vanilla.positionTooltip(w, h, x, y, tipW, tipH);
            // Keep vanilla horizontal placement and leave room for the tooltip border above the headings.
            int aboveSections = topPos + sectionsTop - tipH - 6;
            return new Vector2i(position.x(), Math.max(4, Math.min(position.y(), aboveSections)));
        }, override);
    }
}
