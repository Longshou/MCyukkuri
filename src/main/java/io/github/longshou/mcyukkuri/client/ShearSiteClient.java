package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FertilityRules;
import io.github.longshou.mcyukkuri.family.SterilizationSite.Site;
import io.github.longshou.mcyukkuri.interaction.SterilizationTarget;
import io.github.longshou.mcyukkuri.status.Identity;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.Tags;

/** Short HUD line showing which sterilization site (forehead stalk root or navel birth opening) shears hit before clicking. */
final class ShearSiteClient {
    private static final double REACH_SQR = 25.0;
    private static final int MARGIN = 84;
    private static final int STACK_GAP = 22;

    private ShearSiteClient() {}

    static void hook(IEventBus modBus) {
        modBus.addListener(RegisterGuiLayersEvent.class,
                event -> event.registerAbove(VanillaGuiLayers.SELECTED_ITEM_NAME, MCYukkuri.id("shear_site"), ShearSiteClient::render));
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (mc.level == null || player == null || mc.screen != null || mc.options.hideGui || CareWheelHud.active()) return;
        if (!player.getMainHandItem().is(Tags.Items.TOOLS_SHEAR)) return;
        var hit = CareWheelClient.pickHit(mc);
        if (hit == null || !(hit.getEntity() instanceof YukkuriEntity target)) return;
        if (!target.isAlive() || !target.adult() || target.deficient()
                || !player.canInteractWithEntity(target, 0)
                || player.distanceToSqr(target) > REACH_SQR
                || Identity.STOCK.translationKey().equals(target.identityTranslationKey())) return;
        var site = SterilizationTarget.pick(player, target);
        if (site == Site.NONE) return;
        if (site == Site.STALK && !FertilityRules.hasStalkWay(SterilizationTarget.wayOf(target))) return;

        boolean stalk = site == Site.STALK;
        boolean egg = target.profile().houseBody();
        boolean already = stalk ? target.stalkCut() : target.bellyCut();
        boolean ready = !already && target.stimulated();
        var where = Component.translatable(stalk ? "shear.mcyukkuri.stalk" : "shear.mcyukkuri.belly");
        var state = Component.translatable(already
                ? (stalk ? "shear.mcyukkuri.stalk.done" : egg ? "shear.mcyukkuri.egg.done" : "shear.mcyukkuri.belly.done")
                : ready
                ? (stalk ? "shear.mcyukkuri.stalk.cut" : egg ? "shear.mcyukkuri.egg.cut" : "shear.mcyukkuri.belly.cut")
                : "shear.mcyukkuri.need_vibrate");

        var font = mc.font;
        int gap = 6;
        int y = g.guiHeight() - MARGIN - (HandHoldClient.held() != null || HandHoldClient.pointing() != null ? STACK_GAP : 0);
        if (ready) {
            var button = mc.options.keyUse.getTranslatedKeyMessage();
            int cap = font.width(button) + 6;
            int w = font.width(where) + gap + cap + gap + font.width(state);
            int x = (g.guiWidth() - w) / 2;
            g.fill(x - 7, y - 5, x + w + 7, y + 13, WheelPalette.FILL_DEAD);
            g.renderOutline(x - 7, y - 5, w + 14, 18, WheelPalette.FILL_HOVER);
            g.drawString(font, where, x, y, WheelPalette.TEXT, false);
            x += font.width(where) + gap;
            g.fill(x, y - 2, x + cap, y + 10, WheelPalette.FILL_HOVER);
            g.drawString(font, button, x + 3, y, WheelPalette.TEXT_HOVER, false);
            g.drawString(font, state, x + cap + gap, y, WheelPalette.TEXT, false);
        } else {
            var line = Component.empty().append(where).append(" · ").append(state);
            int w = font.width(line);
            int x = (g.guiWidth() - w) / 2;
            g.fill(x - 7, y - 5, x + w + 7, y + 13, WheelPalette.FILL_DEAD);
            g.renderOutline(x - 7, y - 5, w + 14, 18, WheelPalette.FILL_HOVER);
            g.drawString(font, line, x, y, already ? WheelPalette.TEXT_GREY : WheelPalette.TEXT, false);
        }
    }
}
