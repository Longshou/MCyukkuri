package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.network.PlaytestMarkPayload;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * The playtest mark ("记一笔") key (default J, rebindable): freezes the server ring immediately, takes a vanilla
 * screenshot before any screen opens, then opens {@link MarkScreen} for an optional one-line note.
 */
final class PlaytestMarkClient {
    static final KeyMapping KEY = new KeyMapping("key.mcyukkuri.mark", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, "key.categories.mcyukkuri");
    private static final double LOOK_REACH = 32;
    private static int nextRequestId;

    private static final class Pending {
        NativeImage shot;
        String markId;
        int number;
        boolean acked;
        boolean submitted;
        String sentence = "";

        Pending(NativeImage shot) { this.shot = shot; }
    }

    private static final Map<Integer, Pending> PENDING = new HashMap<>();

    private PlaytestMarkClient() {}

    static void hook(IEventBus modBus) {
        PlaytestMarkPayload.Ack.installClientReceiver(PlaytestMarkClient::onAck);
        modBus.addListener(RegisterKeyMappingsEvent.class, event -> event.register(KEY));
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, PlaytestMarkClient::tick);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> clear());
    }

    private static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        while (KEY.consumeClick()) {
            if (mc.screen != null || mc.player == null || mc.level == null) continue;
            var probe = new PlaytestMarkPayload.Freeze(0, -1);
            if (!mc.player.connection.hasChannel(probe)) {
                mc.player.displayClientMessage(Component.translatable("mark.mcyukkuri.unavailable"), true);
                continue;
            }
            int reqId = ++nextRequestId;
            var looked = pick(mc);
            // Freeze the server ring before opening any screen or reading the framebuffer.
            PacketDistributor.sendToServer(new PlaytestMarkPayload.Freeze(reqId, looked == null ? -1 : looked.getId()));
            NativeImage shot = Screenshot.takeScreenshot(mc.getMainRenderTarget());
            PENDING.put(reqId, new Pending(shot));
            mc.setScreen(new MarkScreen(reqId));
        }
    }

    static void submit(int requestId, String sentence) {
        var pending = PENDING.get(requestId);
        if (pending == null || pending.submitted) return;
        pending.submitted = true;
        pending.sentence = sentence == null ? "" : sentence.trim();
        if (pending.acked) finish(requestId, pending);
    }

    private static void onAck(PlaytestMarkPayload.Ack ack) {
        var pending = PENDING.get(ack.requestId());
        if (pending == null) return;
        pending.acked = true;
        pending.markId = ack.markId();
        pending.number = ack.number();
        writeShot(ack.markId(), pending);
        if (pending.submitted) finish(ack.requestId(), pending);
    }

    private static void writeShot(String markId, Pending pending) {
        var pixels = pending.shot;
        pending.shot = null;
        if (pixels == null) return;
        Path out = Minecraft.getInstance().gameDirectory.toPath().resolve("mcyukkuri-marks").resolve(markId).resolve("shot.png");
        Util.ioPool().execute(() -> {
            try (pixels) {
                Files.createDirectories(out.getParent());
                pixels.writeToFile(out);
            } catch (IOException error) {
                MCYukkuri.LOGGER.warn("[mark] failed to write shot {}: {}", out, error.toString());
            }
        });
    }

    private static void finish(int requestId, Pending pending) {
        PENDING.remove(requestId);
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        PacketDistributor.sendToServer(new PlaytestMarkPayload.Save(pending.markId, pending.sentence));
        player.displayClientMessage(Component.translatable("mark.mcyukkuri.saved", pending.number), true);
    }

    private static void clear() {
        for (var pending : PENDING.values()) {
            if (pending.shot != null) pending.shot.close();
        }
        PENDING.clear();
    }

    private static YukkuriEntity pick(Minecraft mc) {
        var player = mc.player;
        var from = player.getEyePosition();
        var look = player.getViewVector(1);
        var wall = mc.level.clip(new ClipContext(from, from.add(look.scale(LOOK_REACH)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        double reach = wall.getType() == HitResult.Type.MISS ? LOOK_REACH : wall.getLocation().distanceTo(from);
        var to = from.add(look.scale(reach));
        var hit = ProjectileUtil.getEntityHitResult(player, from, to, new AABB(from, to).inflate(1),
                entity -> entity instanceof YukkuriEntity && entity.isAlive() && !entity.isSpectator(), reach * reach);
        return hit == null ? null : (YukkuriEntity) hit.getEntity();
    }
}
