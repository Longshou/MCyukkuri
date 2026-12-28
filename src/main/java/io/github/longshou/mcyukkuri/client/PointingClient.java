package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.network.HandPayload;
import io.github.longshou.mcyukkuri.pet.PointingAim;
import io.github.longshou.mcyukkuri.pet.PointingMath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * What the pointing player sees of the finger's place: a pale ring on the ground under the crosshair, a bright one that runs full while the
 * finger rests (then the pet takes the place seriously), and a small blue one where the pet thinks it is meant to go. The rest is counted
 * by the same {@link PointingMath} the server decides with.
 */
final class PointingClient {
    private static final int FINGER = 0xffd166, READ = 0x5b8def;
    private static final int SEGMENTS = 28;
    private static final float RADIUS = .3f, READ_RADIUS = .19f, HOLE = .72f;
    /** Beyond this many blocks a ring grows with the distance, so that it is still a ring to the eye. */
    private static final double GROWS_FROM = 3.5;
    /** The share of the way to the finger's new place the drawn finger makes in one tick. */
    private static final double FOLLOW = .55;

    private static PointingMath.State still = PointingMath.State.EMPTY;
    private static PointingMath.Spot spot;
    /** The eased place under the finger, last tick's and this one's; null when it points into the air. */
    private static Vec3 before, now;
    private static Vec3 read;
    private static int readBy = -1;
    private static long counted = -1;

    private PointingClient() {}

    static void hook() {
        HandPayload.Read.installClientReceiver(payload -> {
            read = payload.place().orElse(null);
            readBy = payload.petId();
        });
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> tick());
        NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, PointingClient::render);
    }

    private static void tick() {
        var mc = Minecraft.getInstance();
        // Counted by the world's ticks like the server's own count, which stand still while the world is frozen.
        if (mc.level != null && mc.level.getGameTime() == counted) return;
        counted = mc.level == null ? -1 : mc.level.getGameTime();
        YukkuriEntity pet = mc.level == null || mc.player == null ? null : HandHoldClient.pointing();
        if (pet == null) {
            still = PointingMath.State.EMPTY;
            spot = null;
            before = now = read = null;
            return;
        }
        spot = PointingAim.spot(mc.player, pet.getBbWidth() / 2);
        still = still.step(spot);
        before = now;
        if (spot == null) now = null;
        else {
            var at = new Vec3(spot.x(), spot.y(), spot.z());
            now = now == null ? at : now.lerp(at, FOLLOW);
        }
        if (readBy != pet.getId()) read = null;
    }

    /** The place the raised arm is drawn toward, a little behind a quick turn; null when the finger is in the air. */
    static Vec3 finger(float partial) { return now == null ? null : before == null ? now : before.lerp(now, partial); }

    /** Whether the pet has read a place and keeps to it when the hand goes down. */
    static boolean understood() { return read != null; }

    private static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || spot == null && read == null) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.options.hideGui) return;
        var camera = event.getCamera().getPosition();
        var buffers = mc.renderBuffers().bufferSource();
        var out = buffers.getBuffer(RenderType.debugQuads());
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        if (read != null) ring(event.getPoseStack(), out, read, camera, READ_RADIUS, 1, 0xd8000000 | READ);
        if (spot != null) {
            var at = finger(partial);
            ring(event.getPoseStack(), out, at, camera, RADIUS, 1, 0x59000000 | FINGER);
            float full = Mth.clamp((still.stillTicks() - 1 + partial) / (PointingMath.SETTLE_TICKS - 1), 0, 1);
            ring(event.getPoseStack(), out, at.add(0, .004, 0), camera, RADIUS, full, 0xff000000 | FINGER);
        }
        buffers.endBatch(RenderType.debugQuads());
    }

    /** A flat ring on the ground, drawn as far round as {@code part} says. */
    private static void ring(PoseStack pose, VertexConsumer out, Vec3 at, Vec3 camera, float radius, float part, int color) {
        double far = at.distanceTo(camera);
        float outer = (float) (radius * Math.max(1, far / GROWS_FROM)), inner = outer * HOLE;
        pose.pushPose();
        pose.translate(at.x - camera.x, at.y - camera.y + .012 + .003 * far, at.z - camera.z);
        var matrix = pose.last().pose();
        int drawn = Math.round(SEGMENTS * part);
        for (int i = 0; i < drawn; i++) {
            float a = Mth.TWO_PI * i / SEGMENTS, b = Mth.TWO_PI * (i + 1) / SEGMENTS;
            float ca = Mth.cos(a), sa = Mth.sin(a), cb = Mth.cos(b), sb = Mth.sin(b);
            out.addVertex(matrix, outer * ca, 0, outer * sa).setColor(color);
            out.addVertex(matrix, outer * cb, 0, outer * sb).setColor(color);
            out.addVertex(matrix, inner * cb, 0, inner * sb).setColor(color);
            out.addVertex(matrix, inner * ca, 0, inner * sa).setColor(color);
        }
        pose.popPose();
    }
}
