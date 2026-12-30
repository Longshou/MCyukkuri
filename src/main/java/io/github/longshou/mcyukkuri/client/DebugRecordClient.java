package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.status.DebugRecord;
import java.nio.file.Path;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * In-game indicator for debug recording sessions ({@code -Dmcyukkuri.debugRecord=<dir>}):
 * prints one chat line with the session path on world join and draws a small top-left badge.
 * Never registered in ordinary play.
 */
final class DebugRecordClient {
    private static boolean announced;

    private DebugRecordClient() {}

    static void hook(IEventBus modBus) {
        modBus.addListener(RegisterGuiLayersEvent.class, DebugRecordClient::registerHud);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class, event -> announced = false);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> {
            announced = false;
            DebugRecord.flush();
        });
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, DebugRecordClient::tick);
    }

    private static void registerHud(RegisterGuiLayersEvent event) {
        event.registerAboveAll(MCYukkuri.id("debug_record"), DebugRecordClient::renderBadge);
    }

    private static void tick(ClientTickEvent.Post event) {
        if (announced) return;
        Path dir = DebugRecord.dir();
        if (dir == null) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        announced = true;
        mc.player.displayClientMessage(Component.translatable("debug_record.mcyukkuri.chat", dir.toString()), false);
    }

    private static void renderBadge(GuiGraphics g, DeltaTracker delta) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || mc.getDebugOverlay().showDebugScreen()) return;
        Component label = Component.translatable("debug_record.mcyukkuri.badge");
        int x = 6, y = 6;
        int w = mc.font.width(label) + 14;
        g.fill(x, y, x + w, y + 12, 0x99202020);
        g.fill(x + 3, y + 4, x + 7, y + 8, 0xffff4b4b);
        g.drawString(mc.font, label, x + 10, y + 2, 0xfff5f5f5, true);
    }
}
