package io.github.longshou.mcyukkuri.client;

import static io.github.longshou.mcyukkuri.client.YukkuriModel.floats;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.joml.Vector3f;

/** Attached and detached badge geometry, using the model's current skin and shared triangle buffer. */
final class BadgeDraw {
    record Mount(int first, float w0, float w1, float w2, float restRightX, float restRightY, float restRightZ, boolean hasRight, float half) {
        static Mount parse(JsonObject mount) {
            int first = mount.get("triangle").getAsInt();
            float[] weights = floats(mount.getAsJsonArray("weights"));
            float[] restNormal = floats(mount.getAsJsonArray("rest_normal"));
            var restRight = new Vector3f(0, 1, 0).cross(restNormal[0], restNormal[1], restNormal[2]);
            boolean hasRight = restRight.lengthSquared() >= 1e-10f;
            if (hasRight) restRight.normalize();
            float half = mount.get("diameter").getAsFloat() * .5f;
            return new Mount(first, weights[0] / 16f, weights[1] / 16f, weights[2] / 16f,
                    restRight.x, restRight.y, restRight.z, hasRight, half);
        }
    }

    record DetachedMount(float cx, float cy, float cz, float rx, float ry, float rz, float ux, float uy, float uz,
                         float nx, float ny, float nz, float half) {
        static DetachedMount parse(JsonObject mount) {
            var center = new Vector3f(floats(mount.getAsJsonArray("rest_point"))).div(16);
            var outward = new Vector3f(floats(mount.getAsJsonArray("rest_normal"))).normalize();
            var right = new Vector3f(0, 1, 0).cross(outward).normalize();
            var up = new Vector3f(outward).cross(right).normalize();
            float half = mount.get("diameter").getAsFloat() * .5f;
            return new DetachedMount(center.x, center.y, center.z, right.x, right.y, right.z,
                    up.x, up.y, up.z, outward.x, outward.y, outward.z, half);
        }
    }

    private static final float[][] CORNERS = {{-1, -1, 0, 1}, {1, -1, 1, 1}, {1, 1, 1, 0}, {-1, 1, 0, 0}};
    private static final RenderType[] BADGE_TYPES = {
            null,
            RenderType.entityCutoutNoCull(MCYukkuri.id("textures/item/bronze_yukkuri_badge.png")),
            RenderType.entityCutoutNoCull(MCYukkuri.id("textures/item/silver_yukkuri_badge.png")),
            RenderType.entityCutoutNoCull(MCYukkuri.id("textures/item/gold_yukkuri_badge.png")),
            RenderType.entityCutoutNoCull(MCYukkuri.id("textures/item/platinum_yukkuri_badge.png"))
    };
    private static final Vector3f DETACHED_CENTER = new Vector3f(), DETACHED_RIGHT = new Vector3f(),
            DETACHED_UP = new Vector3f(), DETACHED_OUT = new Vector3f(), TMP_POINT = new Vector3f();

    private final YukkuriModel o;
    private final Vector3f center = new Vector3f(), outward = new Vector3f(), edge1 = new Vector3f(), edge2 = new Vector3f();
    private final Vector3f restA = new Vector3f(), restB = new Vector3f(), right = new Vector3f(), up = new Vector3f();
    BadgeDraw(YukkuriModel owner) { o = owner; }

    void renderBadge(int tier, PoseStack stack, MultiBufferSource buffers, int light, int overlay) {
        Mount mount = o.badgeMount();
        if (tier < 1 || mount == null || !mount.hasRight) return;
        var triangle = o.triangle();
        var vertices = o.vertices();
        int first = mount.first;
        o.skin(first, triangle[0]);
        o.skin(first + 1, triangle[1]);
        o.skin(first + 2, triangle[2]);
        center.zero().fma(mount.w0, triangle[0]).fma(mount.w1, triangle[1]).fma(mount.w2, triangle[2]);
        edge1.set(triangle[1]).sub(triangle[0]);
        edge2.set(triangle[2]).sub(triangle[0]);
        outward.set(edge1).cross(edge2);
        if (outward.lengthSquared() < 1e-10f) return;
        outward.normalize();
        // Recover a tangent from the deformed triangle, so tilting the hat also tilts its badge.
        restA.set(vertices[(first + 1) * 8] - vertices[first * 8], vertices[(first + 1) * 8 + 1] - vertices[first * 8 + 1], vertices[(first + 1) * 8 + 2] - vertices[first * 8 + 2]);
        restB.set(vertices[(first + 2) * 8] - vertices[first * 8], vertices[(first + 2) * 8 + 1] - vertices[first * 8 + 1], vertices[(first + 2) * 8 + 2] - vertices[first * 8 + 2]);
        float aa = restA.dot(restA), ab = restA.dot(restB), bb = restB.dot(restB), det = aa * bb - ab * ab;
        if (Math.abs(det) < 1e-10f) return;
        float ra = mount.restRightX * restA.x + mount.restRightY * restA.y + mount.restRightZ * restA.z;
        float rb = mount.restRightX * restB.x + mount.restRightY * restB.y + mount.restRightZ * restB.z;
        float u = (ra * bb - rb * ab) / det, v = (rb * aa - ra * ab) / det;
        right.set(edge1).mul(u).fma(v, edge2).normalize();
        up.set(outward).cross(right).normalize();
        emitBadge(tier, center, right, up, outward, mount.half, stack, buffers, light, overlay);
    }

    static void renderDetachedBadge(String name, int tier, PoseStack stack, MultiBufferSource buffers, int light, int overlay) {
        DetachedMount mount = YukkuriModel.detachedBadge(name);
        if (mount == null || tier < 1 || tier > BadgeGrade.PLATINUM.id()) return;
        DETACHED_CENTER.set(mount.cx, mount.cy, mount.cz);
        DETACHED_RIGHT.set(mount.rx, mount.ry, mount.rz);
        DETACHED_UP.set(mount.ux, mount.uy, mount.uz);
        DETACHED_OUT.set(mount.nx, mount.ny, mount.nz);
        stack.pushPose();
        emitBadge(tier, DETACHED_CENTER, DETACHED_RIGHT, DETACHED_UP, DETACHED_OUT, mount.half, stack, buffers, light, overlay);
        stack.popPose();
    }

    private static void emitBadge(int tier, Vector3f center, Vector3f right, Vector3f up, Vector3f outward, float half,
            PoseStack stack, MultiBufferSource buffers, int light, int overlay) {
        center.fma(Math.max(.0007f, half * .025f), outward);
        var buffer = buffers.getBuffer(BADGE_TYPES[Math.min(tier, BadgeGrade.PLATINUM.id())]);
        var last = stack.last();
        var pose = last.pose();
        for (var corner : CORNERS) {
            TMP_POINT.set(center).fma(corner[0] * half, right).fma(corner[1] * half, up);
            buffer.addVertex(pose, TMP_POINT.x, TMP_POINT.y, TMP_POINT.z).setColor(255, 255, 255, 255).setUv(corner[2], corner[3])
                    .setOverlay(overlay).setLight(light).setNormal(last, outward.x, outward.y, outward.z);
        }
    }
}
