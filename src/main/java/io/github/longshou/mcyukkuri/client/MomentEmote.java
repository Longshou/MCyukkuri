package io.github.longshou.mcyukkuri.client;

import com.google.gson.JsonObject;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The symbols of a mood, all from one atlas. Above the head stands what happens, name-tag style and body-scaled (a roof leaves the faint
 * pass visible); on the face, in its own pixels, lies a mood the face keeps (emotes.json {@code pieces}).
 */
final class MomentEmote {
    private static final float CELL = 16;
    private static final ResourceLocation ATLAS = MCYukkuri.id("textures/emote/atlas.png");
    private static final Vector3f TMP_NORMAL = new Vector3f(), TMP_CORNER = new Vector3f(), TMP_AT = new Vector3f();
    private record Cell(float u, float v, float du, float dv) {}
    /** A part of a mark: what is drawn, the eye card it lies by, {@code column} and {@code row} on it. */
    private record Piece(Cell cell, String eye, int column, int row) {}
    /** Above the head {@code cell}; on the face {@code cell} is null and the pieces lie {@code lift} of its pixels before the eyes. */
    private record Icon(Cell cell, float lift, List<Piece> pieces) {}
    private static final Map<String, Icon> ICONS = read();

    private static Map<String, Icon> read() {
        try (var reader = new InputStreamReader(MomentEmote.class.getResourceAsStream(
                "/assets/mcyukkuri/textures/emote/emotes.json"), StandardCharsets.UTF_8)) {
            var atlas = JsonParser.parseReader(reader).getAsJsonObject();
            float du = 1f / atlas.get("columns").getAsFloat(), dv = 1f / atlas.get("rows").getAsFloat();
            var icons = new HashMap<String, Icon>();
            for (var value : atlas.getAsJsonArray("emotes")) {
                var icon = value.getAsJsonObject();
                String id = icon.get("id").getAsString();
                if (!icon.has("pieces")) {
                    icons.put(id, new Icon(cell(icon, du, dv), 0, List.of()));
                    continue;
                }
                var pieces = new ArrayList<Piece>();
                for (var part : icon.getAsJsonArray("pieces")) {
                    var piece = part.getAsJsonObject();
                    var spot = piece.getAsJsonArray("spot");
                    pieces.add(new Piece(cell(piece, du, dv), "face_eye_" + piece.get("eye").getAsString(), spot.get(0).getAsInt(), spot.get(1).getAsInt()));
                }
                icons.put(id, new Icon(null, icon.get("lift").getAsFloat(), pieces));
            }
            return icons;
        } catch (IOException error) { throw new UncheckedIOException(error); }
    }

    private static Cell cell(JsonObject owner, float du, float dv) {
        var cell = owner.getAsJsonArray("cell");
        return new Cell(cell.get(0).getAsInt() * du, cell.get(1).getAsInt() * dv, du, dv);
    }

    /** What the step the body plays shows in its first two seconds, or null. */
    private static Icon ofStep(YukkuriView e, float partial) {
        String moment = e.getMomentId();
        float elapsed = moment.isEmpty() ? 0 : (e.level().getGameTime() - e.getAnimationStartTick() + partial) / 20f;
        return ICONS.get(EmoteCue.select(false, elapsed, moment.isEmpty() ? 0 : Moments.duration(moment), () -> {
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
        if (icon == null || icon.cell == null) return;
        float scale = e.growthScale() * e.getScale();
        pose.pushPose();
        pose.translate(0, height(e, scale), 0);
        pose.mulPose(Minecraft.getInstance().getEntityRenderDispatcher().cameraOrientation());
        float size = EmoteCue.size(scale);
        pose.scale(size, size, size);
        quad(buffers.getBuffer(RenderType.textSeeThrough(ATLAS)), pose.last().pose(), icon.cell, 64, light);
        quad(buffers.getBuffer(RenderType.text(ATLAS)), pose.last().pose(), icon.cell, 255, light);
        pose.popPose();
    }

    /**
     * The mark on the face of the body just posed, in its space: the one the running step names, else the one the shown face keeps. It lies
     * on the plane of the eye cards and moves, bends and swells with them.
     */
    static void mark(YukkuriView e, String face, YukkuriModel model, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        // Beside a body in a hand the drops of a sweat mark read as water coming out of it, and its face says enough.
        if (unseen(e) || e.contactPose().equals("GRIP") || e.contactPose().equals("LIFT")) return;
        var step = ofStep(e, partial);
        var icon = step != null && step.cell == null ? step : ICONS.get(FaceLibrary.mark(e, face));
        if (icon == null) return;
        var out = buffers.getBuffer(RenderType.entityCutoutNoCull(ATLAS));
        for (var piece : icon.pieces) {
            var card = model.eyeCard(piece.eye);
            if (card != null) lay(piece, card, icon.lift, pose, out, light, overlay);
        }
    }

    private static void lay(Piece piece, YukkuriModel.EyeCard card, float lift, PoseStack pose, VertexConsumer out, int light, int overlay) {
        var cell = piece.cell;
        var normal = TMP_NORMAL.set(card.down()).cross(card.right()).normalize();
        var corner = TMP_CORNER.set(card.corner()).fma(piece.column, card.right()).fma(piece.row, card.down())
                .fma(lift * card.right().length(), normal);
        for (int i = 0; i < 4; i++) {
            int right = i == 1 || i == 2 ? 1 : 0, down = i < 2 ? 1 : 0;
            var at = TMP_AT.set(corner).fma(right * CELL, card.right()).fma(down * CELL, card.down());
            out.addVertex(pose.last().pose(), at.x, at.y, at.z).setColor(255, 255, 255, 255)
                    .setUv(cell.u + right * cell.du, cell.v + down * cell.dv)
                    .setOverlay(overlay).setLight(light).setNormal(pose.last(), normal.x, normal.y, normal.z);
        }
    }

    static double height(YukkuriView e, float scale) {
        return EmoteCue.height(e.profile().houseBody(), e.getVariant().assetId(), e.getBbHeight(), scale);
    }

    private static void quad(VertexConsumer out, Matrix4f matrix, Cell icon, int alpha, int light) {
        out.addVertex(matrix, -.5f, 0, 0).setColor(255, 255, 255, alpha).setUv(icon.u, icon.v + icon.dv).setLight(light);
        out.addVertex(matrix, .5f, 0, 0).setColor(255, 255, 255, alpha).setUv(icon.u + icon.du, icon.v + icon.dv).setLight(light);
        out.addVertex(matrix, .5f, 1, 0).setColor(255, 255, 255, alpha).setUv(icon.u + icon.du, icon.v).setLight(light);
        out.addVertex(matrix, -.5f, 1, 0).setColor(255, 255, 255, alpha).setUv(icon.u, icon.v).setLight(light);
    }

    private MomentEmote() {}
}
