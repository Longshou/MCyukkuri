package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.network.PlaytestMarkPayload;
import io.github.longshou.mcyukkuri.status.DebugRecord;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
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
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * The playtest mark ("记一笔") key (default J, rebindable) and lightweight always-on client drawn ring + fault logger.
 * Ring keeps the last 30 s at most 10 samples/s per rendered body within 24 blocks; faults are written as {@code [drawn]}
 * lines to the ordinary log continuously without needing J.
 */
final class PlaytestMarkClient {
    static final KeyMapping KEY = new KeyMapping("key.mcyukkuri.mark", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, "key.categories.mcyukkuri");
    private static final double LOOK_REACH = 32;
    private static final long BUBBLE_STALE_TICKS = 4;
    private static final DrawnLog DRAWN = new DrawnLog();
    private static final Map<UUID, BodyKey> BODY_KEYS = new HashMap<>();
    private static final Map<UUID, BubbleNote> BUBBLES = new HashMap<>();
    private static final Map<Integer, Pending> PENDING = new HashMap<>();

    // Scratch math objects used only on the render thread when a sample actually fires.
    private static final Matrix4f TMP_MAT = new Matrix4f();
    private static final Vector3f TMP_VEC = new Vector3f();
    private static final Vector3f TMP_FWD = new Vector3f();
    private static final Quaternionf TMP_ROT = new Quaternionf();

    private static boolean monitoringHooked;
    private static int nextRequestId;
    private static long frameId;
    private static long lastFrameNs;
    private static double smoothedFrameMs;
    private static int pruneTicker;

    private static final class BodyKey {
        final String uuid;
        long lastSampleNs = Long.MIN_VALUE;
        long lastTick;
        BodyKey(String uuid) { this.uuid = uuid; }
    }

    private record BubbleNote(long tick, String text, int totalLines, boolean cut) {}

    private static final class Pending {
        NativeImage shot;
        DrawnLog.Snapshot client;
        String markId;
        int number;
        boolean acked;
        boolean submitted;
        String sentence = "";

        Pending(NativeImage shot, DrawnLog.Snapshot client) {
            this.shot = shot;
            this.client = client;
        }
    }

    private PlaytestMarkClient() {}

    /** Hooks lightweight drawn-ring sampling and continuous {@code [drawn]} fault logging for every client session. */
    static void hookMonitoring() {
        if (monitoringHooked) return;
        monitoringHooked = true;
        if (DebugRecord.active()) DRAWN.setSink(DebugRecord::clientLine);
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, PlaytestMarkClient::onFrameEnd);
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, PlaytestMarkClient::monitorTick);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> clear());
    }

    static void hook(IEventBus modBus) {
        hookMonitoring();
        PlaytestMarkPayload.Ack.installClientReceiver(PlaytestMarkClient::onAck);
        modBus.addListener(RegisterKeyMappingsEvent.class, event -> event.register(KEY));
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, PlaytestMarkClient::keyTick);
    }

    private static void onFrameEnd(RenderFrameEvent.Post event) {
        long nowNs = System.nanoTime();
        if (lastFrameNs != 0) {
            double ms = (nowNs - lastFrameNs) / 1_000_000.0;
            smoothedFrameMs = smoothedFrameMs == 0 ? ms : smoothedFrameMs * 0.9 + ms * 0.1;
        }
        lastFrameNs = nowNs;
        frameId++;

        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (!DRAWN.shouldSamplePlayer(nowNs)) return;
        var pos = mc.player.position();
        var look = mc.player.getViewVector(1f);
        DRAWN.recordPlayer(new DrawnLog.PlayerSample(
                mc.level.getGameTime(), System.currentTimeMillis(), frameId, mc.getFps(), smoothedFrameMs,
                pos.x, pos.y, pos.z, mc.player.getYRot(), mc.player.getXRot(),
                look.x, look.y, look.z), nowNs);
    }

    /** Called right after {@code model.renderLiving(...)} in {@link YukkuriRenderer} for non-preview draws. */
    static void observeBody(YukkuriEntity entity, YukkuriModel model, Matrix4f start, Matrix4f drawn,
                            float partialTick, String drawnFace) {
        if (!monitoringHooked) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (entity.distanceToSqr(mc.player) > DrawnLog.RANGE_SQR) return;
        long nowNs = System.nanoTime();
        UUID id = entity.getUUID();
        BodyKey key = BODY_KEYS.get(id);
        if (key != null && key.lastSampleNs != Long.MIN_VALUE && nowNs - key.lastSampleNs < DrawnLog.MIN_SAMPLE_NS) return;
        if (key == null) {
            key = new BodyKey(id.toString());
            BODY_KEYS.put(id, key);
        }
        String uuid = key.uuid;
        if (!DRAWN.shouldSampleBody(uuid, nowNs)) return;

        // Compute exact drawn position and yaw from the render PoseStack without allocating matrices.
        TMP_MAT.set(start).invert().mul(drawn);
        TMP_MAT.getTranslation(TMP_VEC);
        var base = entity.getPosition(partialTick);
        double dx = base.x + TMP_VEC.x;
        double dy = base.y + TMP_VEC.y;
        double dz = base.z + TMP_VEC.z;
        TMP_FWD.set(0f, 0f, -1f);
        TMP_MAT.transformDirection(TMP_FWD);
        float drawnYaw = (float) Math.toDegrees(Math.atan2(-TMP_FWD.x, TMP_FWD.z));

        boolean onScreen = isOnScreen(mc, dx, dy + entity.getBbHeight() * 0.5, dz);
        long tick = mc.level.getGameTime();
        key.lastSampleNs = nowNs;
        key.lastTick = tick;
        BubbleNote bubble = BUBBLES.get(id);
        String bubbleText = null;
        int bubbleLines = 0;
        boolean bubbleCut = false;
        if (bubble != null && tick - bubble.tick <= BUBBLE_STALE_TICKS && tick >= bubble.tick) {
            bubbleText = bubble.text;
            bubbleLines = bubble.totalLines;
            bubbleCut = bubble.cut;
        }

        String clip = model.sampledClip();
        var faults = DRAWN.recordBody(new DrawnLog.BodySample(
                tick, partialTick, System.currentTimeMillis(), frameId,
                uuid, entity.getId(), entity.getVariant().assetId(),
                dx, dy, dz, drawnYaw,
                clip, model.sampledTime(), model.sampledDuration(), model.sampledLoop(),
                drawnFace == null ? "" : drawnFace,
                entity.getExpressionId(),
                entity.getAnimationId(),
                entity.getBehaviorId(),
                entity.isPassenger(),
                entity.contactPose(),
                entity.onGround(),
                entity.hurtTime > 0,
                entity.isInWaterOrBubble(),
                onScreen,
                bubbleText, bubbleLines, bubbleCut), nowNs);
        for (String line : faults) {
            MCYukkuri.LOGGER.warn(line);
            DebugRecord.clientFault(line);
        }
    }

    /** Called by {@link SpeechBubble#render} whenever a bubble is actually rendered on screen. */
    static void observeBubble(YukkuriView entity, String dialogueKey, String text, int totalLines) {
        if (!monitoringHooked) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        var p = entity.position();
        if (p.distanceToSqr(mc.player.position()) > DrawnLog.RANGE_SQR) return;
        long tick = mc.level.getGameTime();
        UUID id = entity.getUUID();
        boolean cut = totalLines > 4;
        BubbleNote prev = BUBBLES.get(id);
        if (prev == null || prev.tick != tick || prev.totalLines != totalLines || prev.cut != cut || !Objects.equals(prev.text, text)) {
            BUBBLES.put(id, new BubbleNote(tick, text, totalLines, cut));
        }
        if (cut) {
            BodyKey key = BODY_KEYS.get(id);
            String uuid = key != null ? key.uuid : id.toString();
            String line = DRAWN.checkBubbleCut(uuid, entity.getId(), entity.getVariant().assetId(), tick,
                    p.x, p.y, p.z, entity.getAnimationId(), dialogueKey, totalLines);
            if (line != null) {
                MCYukkuri.LOGGER.warn(line);
                DebugRecord.clientFault(line);
            }
        }
    }

    private static boolean isOnScreen(Minecraft mc, double wx, double wy, double wz) {
        var cam = mc.gameRenderer.getMainCamera();
        var cp = cam.getPosition();
        TMP_VEC.set((float) (wx - cp.x), (float) (wy - cp.y), (float) (wz - cp.z));
        TMP_ROT.set(cam.rotation()).conjugate().transform(TMP_VEC);
        if (TMP_VEC.z >= -0.05f) return false;
        double depth = -TMP_VEC.z;
        double vFovRad = Math.toRadians(mc.options.fov().get());
        double tanHalfV = Math.tan(vFovRad * 0.5);
        var win = mc.getWindow();
        double aspect = win.getHeight() <= 0 ? 16.0 / 9.0 : (double) win.getWidth() / win.getHeight();
        return Math.abs(TMP_VEC.y / depth) <= tanHalfV && Math.abs(TMP_VEC.x / depth) <= tanHalfV * aspect;
    }

    private static void monitorTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (++pruneTicker >= 100) {
            pruneTicker = 0;
            long now = mc.level.getGameTime();
            DRAWN.prune(now);
            BODY_KEYS.entrySet().removeIf(e -> now - e.getValue().lastTick > DrawnLog.WINDOW_TICKS || now < e.getValue().lastTick);
            BUBBLES.entrySet().removeIf(e -> now - e.getValue().tick > DrawnLog.WINDOW_TICKS || now < e.getValue().tick);
        }
    }

    private static void keyTick(ClientTickEvent.Post event) {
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
            // Freeze the server ring and snapshot the client drawn ring before opening any screen or reading the framebuffer.
            PacketDistributor.sendToServer(new PlaytestMarkPayload.Freeze(reqId, looked == null ? -1 : looked.getId()));
            DrawnLog.Snapshot clientSnap = DRAWN.snapshot("", mc.level.getGameTime());
            NativeImage shot = Screenshot.takeScreenshot(mc.getMainRenderTarget());
            PENDING.put(reqId, new Pending(shot, clientSnap));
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
        writeClient(ack.markId(), pending);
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

    private static void writeClient(String markId, Pending pending) {
        var snap = pending.client;
        pending.client = null;
        if (snap == null) return;
        Path out = Minecraft.getInstance().gameDirectory.toPath().resolve("mcyukkuri-marks").resolve(markId).resolve("client.jsonl");
        Util.ioPool().execute(() -> {
            try {
                Files.createDirectories(out.getParent());
                var sb = new StringBuilder(snap.lines().size() * 192);
                for (int i = 0; i < snap.lines().size(); i++) {
                    String line = snap.lines().get(i);
                    if (i == 0) line = line.replace("\"markId\":\"\"", "\"markId\":\"" + markId + "\"");
                    sb.append(line).append('\n');
                }
                Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
                var c = snap.cost();
                MCYukkuri.LOGGER.info("[mark] saved client.jsonl id={} rows={} samples={} avgUs={} maxUs={} faults={}",
                        markId, snap.lines().size(), c.samples(),
                        String.format(Locale.ROOT, "%.2f", c.avgUs()),
                        String.format(Locale.ROOT, "%.2f", c.maxUs()),
                        c.faults());
            } catch (IOException error) {
                MCYukkuri.LOGGER.warn("[mark] failed to write client ring {}: {}", out, error.toString());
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
        DRAWN.clear();
        BODY_KEYS.clear();
        BUBBLES.clear();
        lastFrameNs = 0;
        smoothedFrameMs = 0;
        pruneTicker = 0;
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
