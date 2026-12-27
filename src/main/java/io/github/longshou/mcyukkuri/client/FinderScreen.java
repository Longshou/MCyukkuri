package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.network.FinderPayload;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import io.github.longshou.mcyukkuri.world.FinderLogic.LivingForm;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** Filter and target picker screen for the yukkuri compass, styled with {@link GuiKit}. */
final class FinderScreen extends Screen {
    private static final int PAD = 8, ROW_H = 19, ROW_GAP = 2, ICON_BTN = 20, CHIP_H = 16;

    private final boolean offhand;
    private String species;
    private String subspecies;
    private LivingForm living;
    private String selectedKey;
    private List<FinderPayload.Row> rows;
    private int scroll;
    private int visibleRows = 4;

    private int panelLeft, panelTop, panelWidth, panelHeight;
    private int listTop;
    private int speciesLabelY, livingLabelY;
    private boolean clickedRow;

    FinderScreen(FinderPayload.Open payload) {
        super(Component.translatable("item.mcyukkuri.yukkuri_compass"));
        this.offhand = payload.offhand();
        this.species = payload.species();
        this.subspecies = payload.subspecies();
        this.living = payload.living();
        this.selectedKey = payload.selectedKey();
        this.rows = payload.rows();
    }

    static void open(FinderPayload.Open payload) {
        var mc = Minecraft.getInstance();
        if (mc.screen instanceof FinderScreen current && current.offhand == payload.offhand()) {
            current.update(payload);
            return;
        }
        mc.setScreen(new FinderScreen(payload));
    }

    private void update(FinderPayload.Open payload) {
        this.species = payload.species();
        this.subspecies = payload.subspecies();
        this.living = payload.living();
        this.selectedKey = payload.selectedKey();
        this.rows = payload.rows();
        this.scroll = 0;
        rebuildWidgets();
    }

    @Override
    protected void init() {
        panelWidth = Math.max(220, Math.min(340, width - 12));
        panelHeight = Math.max(150, Math.min(256, height - 10));
        panelLeft = (width - panelWidth) / 2;
        panelTop = (height - panelHeight) / 2;

        int innerX = panelLeft + PAD;
        int innerW = panelWidth - PAD * 2;
        int y = panelTop + 20;

        // Row 1: species icon selector (Any + every YukkuriVariant using its spawn egg icon).
        speciesLabelY = y;
        y += 10;
        int sx = innerX;
        int sy = y;
        addRenderableWidget(new ChipButton(sx, sy, 28, ICON_BTN, Component.translatable("finder.mcyukkuri.any"),
                species.isEmpty(), null, b -> selectFilter("", "", living)));
        sx += 30;
        for (var variant : YukkuriVariant.values()) {
            if (sx + ICON_BTN > innerX + innerW) {
                sx = innerX;
                sy += ICON_BTN + 2;
            }
            String id = variant.assetId();
            var stack = new ItemStack(ModItems.spawnEggFor(variant));
            var btn = new ChipButton(sx, sy, ICON_BTN, ICON_BTN, Component.empty(),
                    species.equals(id), stack, b -> selectFilter(id, "", living));
            btn.setTooltip(Tooltip.create(Component.translatable("entity.mcyukkuri." + id)));
            addRenderableWidget(btn);
            sx += ICON_BTN + 2;
        }
        y = sy + ICON_BTN + 3;

        // Optional subspecies row beneath the selected species.
        var subs = fittingSubspecies(species);
        if (!subs.isEmpty()) {
            int subX = innerX;
            int subY = y;
            int anyW = Math.max(30, font.width(Component.translatable("finder.mcyukkuri.any")) + 8);
            addRenderableWidget(new ChipButton(subX, subY, anyW, 15, Component.translatable("finder.mcyukkuri.any"),
                    subspecies.isEmpty(), null, b -> selectFilter(species, "", living)));
            subX += anyW + 2;
            for (var kind : subs) {
                String kid = kind.name().toLowerCase(Locale.ROOT);
                Component label = Component.translatable("subspecies.mcyukkuri.kind." + kid);
                int w = Math.min(innerW, Math.max(36, font.width(label) + 8));
                if (subX + w > innerX + innerW) {
                    subX = innerX;
                    subY += 17;
                }
                addRenderableWidget(new ChipButton(subX, subY, w, 15, label,
                        subspecies.equals(kid), null, b -> selectFilter(species, kid, living)));
                subX += w + 2;
            }
            y = subY + 18;
        }

        // Row 2: living forms (Any, Settlement any, its real forms, Family, Aquatic, Solo, Predator nest).
        livingLabelY = y;
        y += 10;
        int lx = innerX;
        int ly = y;
        for (var form : LivingForm.values()) {
            Component label = Component.translatable("finder.mcyukkuri.chip." + form.id);
            int w = Math.min(innerW, Math.max(28, font.width(label) + 8));
            if (lx + w > innerX + innerW) {
                lx = innerX;
                ly += CHIP_H + 2;
            }
            addRenderableWidget(new ChipButton(lx, ly, w, CHIP_H, label,
                    living == form, null, b -> selectFilter(species, subspecies, form)));
            lx += w + 2;
        }
        y = ly + CHIP_H + 5;

        // Scrollable finds list filling remaining height.
        listTop = y;
        int footerY = panelTop + panelHeight - 24;
        int listH = Math.max(ROW_H, footerY - 4 - listTop);
        visibleRows = Math.max(1, (listH + ROW_GAP) / (ROW_H + ROW_GAP));
        int maxScroll = Math.max(0, rows.size() - visibleRows);
        scroll = Math.clamp(scroll, 0, maxScroll);

        for (int i = 0; i < visibleRows; i++) {
            int idx = scroll + i;
            if (idx >= rows.size()) break;
            var row = rows.get(idx);
            Component label = formatRow(row);
            boolean selected = row.key().equals(selectedKey);
            var btn = new RowButton(innerX, listTop + i * (ROW_H + ROW_GAP), innerW, ROW_H, label,
                    selected, b -> pickRow(row.key()));
            btn.setTooltip(Tooltip.create(label));
            addRenderableWidget(btn);
        }

        // Footer controls: prev/next paging and Done.
        var prev = addRenderableWidget(Button.builder(Component.literal("<"), b -> page(-1))
                .bounds(innerX, footerY, 22, 18).build(GuiKit.ActionButton::new));
        prev.active = scroll > 0;
        var next = addRenderableWidget(Button.builder(Component.literal(">"), b -> page(1))
                .bounds(innerX + 26, footerY, 22, 18).build(GuiKit.ActionButton::new));
        next.active = scroll + visibleRows < rows.size();

        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(panelLeft + panelWidth - PAD - 56, footerY, 56, 18).build(GuiKit.ActionButton::new));
    }

    private void page(int dir) {
        int maxScroll = Math.max(0, rows.size() - visibleRows);
        int next = Math.clamp(scroll + dir * Math.max(1, visibleRows), 0, maxScroll);
        if (next != scroll) {
            scroll = next;
            rebuildWidgets();
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (rows.size() > visibleRows) {
            int maxScroll = Math.max(0, rows.size() - visibleRows);
            int next = Math.clamp(scroll - (int) Math.signum(sy), 0, maxScroll);
            if (next != scroll) {
                scroll = next;
                rebuildWidgets();
                return true;
            }
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    private void selectFilter(String nextSpecies, String nextSubspecies, LivingForm nextLiving) {
        PacketDistributor.sendToServer(new FinderPayload.Select(offhand, nextSpecies, nextSubspecies, nextLiving, "", false));
    }

    private void pickRow(String key) {
        clickedRow = true;
        PacketDistributor.sendToServer(new FinderPayload.Select(offhand, species, subspecies, living, key, true));
        super.onClose();
    }

    @Override
    public void onClose() {
        if (!clickedRow) {
            // Closing without picking a row keeps the nearest matching find (or clears target if none).
            String target = rows.isEmpty() ? "" : rows.getFirst().key();
            PacketDistributor.sendToServer(new FinderPayload.Select(offhand, species, subspecies, living, target, true));
        }
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        super.renderBackground(g, mx, my, partial);
        GuiKit.panel(g, panelLeft, panelTop, panelWidth, panelHeight);
        g.drawString(font, title, panelLeft + PAD, panelTop + 7, GuiKit.INK, false);

        Component spName = species.isEmpty()
                ? Component.translatable("finder.mcyukkuri.any")
                : !subspecies.isEmpty()
                ? Component.translatable("subspecies.mcyukkuri.kind." + subspecies)
                : Component.translatable("finder.mcyukkuri.species." + species);
        g.drawString(font, Component.translatable("finder.mcyukkuri.section.species", spName),
                panelLeft + PAD, speciesLabelY, GuiKit.SOFT, false);
        g.drawString(font, Component.translatable("finder.mcyukkuri.section.living"),
                panelLeft + PAD, livingLabelY, GuiKit.SOFT, false);

        if (rows.isEmpty()) {
            g.drawString(font, Component.translatable("finder.mcyukkuri.msg.none"),
                    panelLeft + PAD + 4, listTop + 6, GuiKit.SOFT, false);
        }

        int footerY = panelTop + panelHeight - 24;
        if (!rows.isEmpty()) {
            int start = scroll + 1;
            int end = Math.min(rows.size(), scroll + visibleRows);
            g.drawString(font, start + "-" + end + " / " + rows.size(),
                    panelLeft + PAD + 54, footerY + 5, GuiKit.SOFT, false);
        }
    }

    private Component formatRow(FinderPayload.Row row) {
        Component where = row.near()
                ? Component.translatable("finder.mcyukkuri.where.near")
                : Component.translatable("finder.mcyukkuri.where.far",
                        Component.translatable("finder.mcyukkuri.dir." + row.directionKey()),
                        row.roundedDistance());
        if (!row.generated()) {
            return Component.translatable("finder.mcyukkuri.row.ungenerated",
                    Component.translatable("finder.mcyukkuri.form." + row.form().id), where);
        }
        if (row.form() == LivingForm.FAMILY && !row.species().isEmpty()) {
            return Component.translatable("finder.mcyukkuri.row.family",
                    Component.translatable("finder.mcyukkuri.species." + row.species().getFirst()),
                    row.count(), where);
        }
        if (row.form() == LivingForm.AQUATIC) {
            return Component.translatable("finder.mcyukkuri.row.aquatic", row.count(), where);
        }
        if (row.form() == LivingForm.SOLO && !row.species().isEmpty()) {
            return Component.translatable("finder.mcyukkuri.row.solo",
                    Component.translatable("finder.mcyukkuri.species." + row.species().getFirst()), where);
        }
        if (row.form() == LivingForm.PREDATOR_NEST) {
            Component sp = row.species().isEmpty()
                    ? Component.translatable("finder.mcyukkuri.form.predator_nest")
                    : Component.translatable("finder.mcyukkuri.species." + row.species().getFirst());
            return Component.translatable("finder.mcyukkuri.row.predator", sp, row.count(), where);
        }
        Component formLabel = row.form() == LivingForm.CAVE && row.hasLeader()
                ? Component.translatable("finder.mcyukkuri.form.cave_led")
                : Component.translatable("finder.mcyukkuri.form." + row.form().id);
        Component kinds = speciesSummary(row.species());
        return Component.translatable("finder.mcyukkuri.row.settlement", formLabel, row.count(), kinds, where);
    }

    private static Component speciesSummary(List<String> speciesIds) {
        if (speciesIds.isEmpty()) return Component.translatable("finder.mcyukkuri.any");
        var out = Component.empty();
        int shown = Math.min(2, speciesIds.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) out.append("、");
            out.append(Component.translatable("finder.mcyukkuri.species." + speciesIds.get(i)));
        }
        if (speciesIds.size() > shown) out.append("…");
        return out;
    }

    private static List<SubspeciesLife.Kind> fittingSubspecies(String speciesId) {
        var variant = YukkuriVariant.fromAssetId(speciesId);
        if (variant == null) return List.of();
        var out = new ArrayList<SubspeciesLife.Kind>();
        for (var kind : SubspeciesLife.Kind.values()) {
            if (kind == SubspeciesLife.Kind.NORMAL || !kind.fits(variant)) continue;
            out.add(kind);
        }
        return out;
    }

    private static final class ChipButton extends Button {
        private final boolean selected;
        private final ItemStack icon;

        ChipButton(int x, int y, int w, int h, Component message, boolean selected, ItemStack icon, OnPress onPress) {
            super(x, y, w, h, message, onPress, DEFAULT_NARRATION);
            this.selected = selected;
            this.icon = icon;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            GuiKit.card(g, getX(), getY(), getWidth(), getHeight(), selected || isHoveredOrFocused());
            if (icon != null && !icon.isEmpty()) {
                g.renderItem(icon, getX() + (getWidth() - 16) / 2, getY() + (getHeight() - 16) / 2);
                return;
            }
            var font = Minecraft.getInstance().font;
            Component label = GuiKit.ellipsize(font, getMessage(), getWidth() - 4);
            int tx = getX() + (getWidth() - font.width(label)) / 2;
            int ty = getY() + (getHeight() - 8) / 2;
            g.drawString(font, label, tx, ty, selected ? GuiKit.INK : GuiKit.SOFT, false);
        }
    }

    private static final class RowButton extends Button {
        private final boolean selected;

        RowButton(int x, int y, int w, int h, Component message, boolean selected, OnPress onPress) {
            super(x, y, w, h, message, onPress, DEFAULT_NARRATION);
            this.selected = selected;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            GuiKit.card(g, getX(), getY(), getWidth(), getHeight(), selected || isHoveredOrFocused());
            var font = Minecraft.getInstance().font;
            Component label = GuiKit.ellipsize(font, getMessage(), getWidth() - 10);
            int ty = getY() + (getHeight() - 8) / 2;
            g.drawString(font, label, getX() + 5, ty, GuiKit.INK, false);
        }
    }
}
