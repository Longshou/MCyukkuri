package io.github.longshou.mcyukkuri.client;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import io.github.longshou.mcyukkuri.pose.EmoteCue;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The symbols of a mood, all from one atlas. Above the head stands what happens, name-tag style and body-scaled (a roof leaves the faint
 * pass visible); at the temple, in the pixels of the face, stands a mood the face keeps (emotes.json {@code eye}, {@code spot}).
 */
final class MomentEmote {
    private static final float CELL = 16;
    /** Face pixels a mark stands in front of the eyes: before the fringe of every form and most hat brims. */
    private static final float BEFORE_HAIR = 6;
    private static final ResourceLocation ATLAS = MCYukkuri.id("textures/emote/atlas.png");
    private static final Vector3f TMP_NORMAL = new Vector3f(), TMP_CORNER = new Vector3f(), TMP_AT = new Vector3f();
    /** {@code eye} is null for a symbol above the head; else the card it stands by, {@code column} and {@code row} on it. */
    private record Icon(float u, float v, float du, float dv, String eye, int column, int row) {}
    private static final Map<String, Icon> ICONS = read();

    private static Map<String, Icon> read() {
        try (var reader = new InputStreamReader(MomentEmote.class.getResourceAsStream(
                "/assets/mcyukkuri/textures/emote/emotes.json"), StandardCharsets.UTF_8)) {
            var atlas = JsonParser.parseReader(reader).getAsJsonObject();
            float du = 1f / atlas.get("columns").getAsFloat(), dv = 1f / atlas.get("rows").getAsFloat();
            var icons = new HashMap<String, Icon>();
            for (var value : atlas.getAsJsonArray("emotes")) {
                var icon = value.getAsJsonObject();
                var cell = icon.getAsJsonArray("cell");
                var spot = icon.getAsJsonArray("spot");
                icons.put(icon.get("id").getAsString(), new Icon(cell.get(0).getAsInt() * du, cell.get(1).getAsInt() * dv, du, dv,
                        spot == null ? null : "face_eye_" + icon.get("eye").getAsString(),
                        spot == null ? 0 : spot.get(0).getAsInt(), spot == null ? 0 : spot.get(1).getAsInt()));
            }
            return icons;
        } catch (IOException error) { throw new UncheckedIOException(error); }
    }

    /** What the step the body plays shows in its first two seconds, or null. */
    private static Icon ofStep(YukkuriView e, float partial) {
        String moment = e.getMomentId();
        float elapsed = moment.isEmpty() ? 0 : (e.level().getGameTime() - e.getAnimationStartTick() + partial) / 20f;
        return ICONS.get(EmoteCue.select(e.getExpressionId(), false, elapsed, moment.isEmpty() ? 0 : Moments.duration(moment), () -> {
            var frame = Moments.frame(moment, elapsed);
            return new EmoteCue.Step(frame.seconds(), frame.optional("emote"));
        }));
    }

    private static boolean unseen(YukkuriView e) {
        return e.isInvisible() || !e.isAlive()
                || Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceToSqr(e.position()) > 256;
    }

    static void render(YukkuriView e, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        if (unseen(e)) return;
        var icon = ofStep(e, partial);
        if (icon == null || icon.eye != null) return;
        float scale = e.growthScale() * e.getScale();
        pose.pushPose();
        pose.translate(0, height(e, scale), 0);
        pose.mulPose(Minecraft.getInstance().getEntityRenderDispatcher().cameraOrientation());
        float size = EmoteCue.size(scale);
        pose.scale(size, size, size);
        quad(buffers.getBuffer(RenderType.textSeeThrough(ATLAS)), pose.last().pose(), icon, 64, light);
        quad(buffers.getBuffer(RenderType.text(ATLAS)), pose.last().pose(), icon, 255, light);
        pose.popPose();
    }

    /**
     * The mark at the temple of the body just posed, in its space: the one the running step names, else the one the shown face keeps. It lies
     * on the plane of the eye card and moves, bends and swells with it.
     */
    static void mark(YukkuriView e, String face, YukkuriModel model, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (unseen(e)) return;
        var step = ofStep(e, partial);
        var icon = step != null && step.eye != null ? step : ICONS.get(FaceLibrary.mark(e, face));
        var card = icon == null ? null : model.eyeCard(icon.eye);
        if (card == null) return;
        TMP_NORMAL.set(card.down()).cross(card.right()).normalize();
        TMP_CORNER.set(card.corner()).fma(icon.column, card.right()).fma(icon.row, card.down())
                .fma(BEFORE_HAIR * card.right().length(), TMP_NORMAL);
        var out = buffers.getBuffer(RenderType.entityCutoutNoCull(ATLAS));
        var last = pose.last();
        var mat = last.pose();
        for (int i = 0; i < 4; i++) {
            int right = i == 1 || i == 2 ? 1 : 0, down = i < 2 ? 1 : 0;
            TMP_AT.set(TMP_CORNER).fma(right * CELL, card.right()).fma(down * CELL, card.down());
            out.addVertex(mat, TMP_AT.x, TMP_AT.y, TMP_AT.z).setColor(255, 255, 255, 255)
                    .setUv(icon.u + right * icon.du, icon.v + down * icon.dv)
                    .setOverlay(overlay).setLight(light).setNormal(last, TMP_NORMAL.x, TMP_NORMAL.y, TMP_NORMAL.z);
        }
    }

    static double height(YukkuriView e, float scale) {
        return EmoteCue.height(e.profile().houseBody(), e.getVariant().assetId(), e.getBbHeight(), scale);
    }

    private static void quad(VertexConsumer out, Matrix4f matrix, Icon icon, int alpha, int light) {
        out.addVertex(matrix, -.5f, 0, 0).setColor(255, 255, 255, alpha).setUv(icon.u, icon.v + icon.dv).setLight(light);
        out.addVertex(matrix, .5f, 0, 0).setColor(255, 255, 255, alpha).setUv(icon.u + icon.du, icon.v + icon.dv).setLight(light);
        out.addVertex(matrix, .5f, 1, 0).setColor(255, 255, 255, alpha).setUv(icon.u + icon.du, icon.v).setLight(light);
        out.addVertex(matrix, -.5f, 1, 0).setColor(255, 255, 255, alpha).setUv(icon.u, icon.v).setLight(light);
    }

    private MomentEmote() {}
}
