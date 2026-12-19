package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.shop.KeeperMenu;
import io.github.longshou.mcyukkuri.shop.ShopDates;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import static io.github.longshou.mcyukkuri.client.GuiKit.*;

/** Date-request screen: pick one of your animals and pay for a date. Button and data slot ids are documented on KeeperMenu. */
public final class KeeperScreen extends AbstractContainerScreen<KeeperMenu> {
    private final Button[] actions = new Button[KeeperMenu.ButtonId.COUNT];
    public KeeperScreen(KeeperMenu menu, Inventory inv, Component title) { super(menu, inv, title); imageWidth = 300; imageHeight = 100; }
    @Override protected void init() {
        super.init();
        add(KeeperMenu.ButtonId.PREVIOUS_SUBJECT, 8, 68, 30, Component.literal("<")); add(KeeperMenu.ButtonId.NEXT_SUBJECT, 42, 68, 30, Component.literal(">"));
        add(KeeperMenu.ButtonId.BOOK, 78, 68, 124, Component.translatable("shop.mcyukkuri.keeper.book", ShopDates.FEE));
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose()).bounds(leftPos + 232, topPos + 68, 60, 20).build(ActionButton::new));
    }
    private void add(int id, int x, int y, int w, Component title) {
        actions[id] = addRenderableWidget(Button.builder(title, b -> { if (minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id); })
                .bounds(leftPos + x, topPos + y, w, 20).build(ActionButton::new));
    }
    @Override protected void containerTick() {
        super.containerTick();
        actions[KeeperMenu.ButtonId.PREVIOUS_SUBJECT].active = actions[KeeperMenu.ButtonId.NEXT_SUBJECT].active = menu.value(KeeperMenu.Data.SUBJECT_COUNT) > 1;
        actions[KeeperMenu.ButtonId.BOOK].active = menu.value(KeeperMenu.Data.BOOKING_STATE) == 0;
    }
    @Override protected void renderBg(GuiGraphics g, float partial, int x, int y) {
        panel(g, leftPos, topPos, imageWidth, imageHeight);
        icon(g, leftPos + 8, topPos + 8, ICON_KEEPER);
        card(g, leftPos + 8, topPos + 28, 284, 36, false);
    }
    private static Component species(int v) { return v > 0 && v <= YukkuriVariant.values().length ? Component.translatable("entity.mcyukkuri." +
            YukkuriVariant.values()[v - 1].assetId()) : Component.empty(); }
    @Override protected void renderLabels(GuiGraphics g, int mx, int my) {
        g.drawString(font, title, 28, 12, INK, false);
        if (menu.value(KeeperMenu.Data.SUBJECT_INDEX) == 0) g.drawString(font, Component.translatable("shop.mcyukkuri.keeper.no_subject"), 14, 34, SOFT, false);
        else {
            g.drawString(font, Component.translatable("shop.mcyukkuri.keeper.subject", species(menu.value(KeeperMenu.Data.SUBJECT_SPECIES)),
                    menu.value(KeeperMenu.Data.SUBJECT_INDEX), menu.value(KeeperMenu.Data.SUBJECT_COUNT)), 14, 34, INK, false);
        }
        int st = menu.value(KeeperMenu.Data.BOOKING_STATE);
        g.drawString(font, Component.translatable("shop.mcyukkuri.keeper.state." + st, menu.value(KeeperMenu.Data.FEE)), 14, 48, st == 0 ? INK : WARN, false);
    }
    @Override public void render(GuiGraphics g, int x, int y, float partial) { super.render(g, x, y, partial); renderTooltip(g, x, y); }
}
