package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.body.BodyWound;
import io.github.longshou.mcyukkuri.body.WoundSurface;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import java.util.List;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Dedicated crisp vertical jagged cleft mesh renderer for squeeze-derived {@code TEAR} wounds (and optional lingering
 * mouth filling smear after spitting). Uses real {@link WoundSurface} front-skin points warped identically through
 * {@link SqueezeDeform.State} and the body's {@code world[root]} matrix so clefts split vertically from top to bottom in
 * both presses, scale clearly across grades 1–3, show species-colour filling inside with a growing lower bead and drip,
 * and stay behind hair bangs and player arms via normal depth testing.
 */
final class SqueezeCleftRenderer {
    private static final ResourceLocation WHITE = MCYukkuri.id("textures/props/body_cavity_white.png");
    private static final RenderType LAYER = RenderType.entityCutoutNoCull(WHITE);
    private static final int SEGMENTS = 8;
    private static final float SKIN_LIFT = 0.09f;
    private static final float[] JAG = {0.0f, 0.22f, -0.18f, 0.28f, -0.14f, 0.20f, -0.24f, 0.12f, 0.0f};

    private SqueezeCleftRenderer() {}

    static void render(String assetId, List<BodyWound> wounds, float mouthSmear, boolean collapsed, boolean grounded, float cheekFill,
                       float timeSeconds, Matrix4f rootWorld, SqueezeDeform.State squeezeState,
                       SqueezeDeform.Frame frame, PoseStack stack, MultiBufferSource buffers,
                       int light, int overlay) {
        if (rootWorld == null || frame == null) return;
        boolean hasCleft = false;
        if (wounds != null) {
            for (var w : wounds) if (w.squeezeCrack()) { hasCleft = true; break; }
        }
        if (!hasCleft && mouthSmear <= 0.02f) return;

        var mesh = WoundSurface.get(assetId);
        var core = HairWoundAssets.coreColourFor(assetId);
        var deep = HairWoundAssets.deepFillingFor(assetId);
        int cr = Math.clamp(Math.round(core.x), 0, 255);
        int cg = Math.clamp(Math.round(core.y), 0, 255);
        int cb = Math.clamp(Math.round(core.z), 0, 255);
        int dr = Math.clamp(Math.round(deep.x), 0, 255);
        int dg = Math.clamp(Math.round(deep.y), 0, 255);
        int db = Math.clamp(Math.round(deep.z), 0, 255);
        // Gloss highlight blended toward warm cream for wet filling readability.
        int gr = Math.min(255, cr + (255 - cr) / 3);
        int gg = Math.min(255, cg + (255 - cg) / 3);
        int gb = Math.min(255, cb + (255 - cb) / 3);
        // Dark torn dough lip contrasting both pale skin and species filling.
        int rr = Math.clamp(Math.round(deep.x * 0.62f + 26f), 0, 255);
        int rg = Math.clamp(Math.round(deep.y * 0.44f + 10f), 0, 255);
        int rb = Math.clamp(Math.round(deep.z * 0.44f + 12f), 0, 255);

        var out = buffers.getBuffer(LAYER);
        var pose = stack.last();
        var active = squeezeState != null && squeezeState.active() ? squeezeState : null;
        float h = frame.halfHeight() * 2f;
        float wScale = frame.halfWidth() / SqueezeDeform.REF_W;

        if (hasCleft) {
            for (var w : wounds) {
                if (!w.squeezeCrack() || !mesh.valid(w)) continue;
                int sev = Math.clamp(w.severity(), 1, 3);
                float seed = (w.triangle() % 13) * 0.47f;
                drawCleft(out, pose, mesh, w, sev, collapsed, grounded, cheekFill, timeSeconds + seed, h, wScale,
                        active, frame, rootWorld, light, overlay,
                        rr, rg, rb, dr, dg, db, cr, cg, cb, gr, gg, gb);
            }
        }
        if (mouthSmear > 0.02f) {
            drawMouthSmear(out, pose, mesh, mouthSmear, h, wScale, active, frame, collapsed, grounded, cheekFill, rootWorld, light, overlay,
                    dr, dg, db, cr, cg, cb, gr, gg, gb);
        }
    }

    private static void drawCleft(VertexConsumer out, PoseStack.Pose pose, WoundSurface mesh, BodyWound wound,
                                  int sev, boolean collapsed, boolean grounded, float cheekFill, float phase, float h, float wScale,
                                  SqueezeDeform.State active, SqueezeDeform.Frame frame, Matrix4f rootWorld,
                                  int light, int overlay,
                                  int rr, int rg, int rb, int dr, int dg, int db,
                                  int cr, int cg, int cb, int gr, int gg, int gb) {
        var anchor = mesh.anchor(wound);
        var baseN = mesh.normal(wound.triangle());
        if (baseN.lengthSquared() < 1e-6f) baseN.set(0f, 0f, -1f);
        else baseN.normalize();
        // Grade 1: hairline ~1/5 face height; Grade 2: open ~1/3 face height; Grade 3: gaping ~1/2 face height.
        float halfLen = (sev == 1 ? 0.11f : sev == 2 ? 0.17f : 0.24f) * h;
        // Compensate vertical squash under single-hand GRIP so baby clefts stay clearly vertical.
        if (active != null && active.mode() == SqueezeDeform.Mode.GRIP) halfLen *= 1.42f;
        if (collapsed) halfLen *= 1.12f;
        float rimHalfW = (sev == 1 ? 0.14f : sev == 2 ? 0.38f : 0.66f) * wScale * (collapsed ? 1.22f : 1f);
        float fillHalfW = (sev == 1 ? 0.06f : sev == 2 ? 0.28f : 0.50f) * wScale * (collapsed ? 1.26f : 1f);

        // Compute tangent side axis (horizontal) perpendicular to vertical cleft axis.
        var up = new Vector3f(0f, 1f, 0f);
        var side = new Vector3f(up).cross(baseN);
        if (side.lengthSquared() < 1e-4f) side.set(1f, 0f, 0f);
        else side.normalize();
        var tangentUp = new Vector3f(baseN).cross(side).normalize();
        if (tangentUp.y < 0f) tangentUp.negate();

        // Sample spine points snapped to the front skin surface so the cleft wraps smoothly without floating or sinking.
        var spine = new Vector3f[SEGMENTS + 1];
        var norms = new Vector3f[SEGMENTS + 1];
        var sideAxes = new Vector3f[SEGMENTS + 1];
        for (int i = 0; i <= SEGMENTS; i++) {
            float t = (float) i / SEGMENTS;
            float dy = (0.5f - t) * 2f * halfLen; // top (+halfLen) to bottom (-halfLen)
            float jag = JAG[i] * (sev == 1 ? 0.22f : sev == 2 ? 0.42f : 0.65f) * wScale;
            var probe = new Vector3f(anchor).fma(dy, tangentUp).fma(jag, side);
            probe.y = Math.clamp(probe.y, 0.25f, h - 0.25f);
            var n = new Vector3f(baseN);
            snapFrontSkin(mesh, probe, n);
            spine[i] = probe;
            norms[i] = n;
            var ax = new Vector3f(0f, 1f, 0f).cross(n);
            if (ax.lengthSquared() < 1e-4f) ax.set(side);
            else ax.normalize();
            sideAxes[i] = ax;
        }

        // Layer 1: dark jagged torn dough lip (slightly behind fill layer).
        drawRibbon(out, pose, spine, norms, sideAxes, rimHalfW, SKIN_LIFT,
                active, frame, collapsed, grounded, cheekFill, rootWorld, light, overlay, rr, rg, rb);

        // Layer 2: inner species filling core (deep tone) + central lit/gloss strip for grade >= 2.
        drawRibbon(out, pose, spine, norms, sideAxes, fillHalfW, SKIN_LIFT + 0.018f,
                active, frame, collapsed, grounded, cheekFill, rootWorld, light, overlay, dr, dg, db);
        if (sev >= 2) {
            drawRibbon(out, pose, spine, norms, sideAxes, fillHalfW * 0.58f, SKIN_LIFT + 0.032f,
                    active, frame, collapsed, grounded, cheekFill, rootWorld, light, overlay, cr, cg, cb);

            // Lower-tip welling bead (pulses gently as filling collects) + vertical gravity drip running down skin.
            float pulse = collapsed ? 1.25f : (0.85f + 0.28f * (float) Math.sin(phase * 3.1f));
            float beadR = (sev == 2 ? 0.26f : 0.44f) * wScale * pulse;
            var bot = spine[SEGMENTS];
            var botN = norms[SEGMENTS];
            drawDisc(out, pose, bot, botN, sideAxes[SEGMENTS], beadR, beadR * 1.15f, SKIN_LIFT + 0.044f,
                    active, frame, collapsed, grounded, cheekFill, rootWorld, light, overlay, cr, cg, cb);
            drawDisc(out, pose, new Vector3f(bot).fma(-beadR * 0.25f, sideAxes[SEGMENTS]).add(0f, beadR * 0.28f, 0f),
                    botN, sideAxes[SEGMENTS], beadR * 0.34f, beadR * 0.34f, SKIN_LIFT + 0.056f,
                    active, frame, collapsed, grounded, cheekFill, rootWorld, light, overlay, gr, gg, gb);

            float dripLen = (sev == 2 ? 0.14f : 0.22f) * h * (collapsed ? 1.2f : 1.0f);
            int dSegs = 4;
            var dSpine = new Vector3f[dSegs + 1];
            var dNorms = new Vector3f[dSegs + 1];
            var dAxes = new Vector3f[dSegs + 1];
            for (int i = 0; i <= dSegs; i++) {
                float u = (float) i / dSegs;
                var p = new Vector3f(bot.x + (float) Math.sin(u * 4.5f + phase * 0.3f) * 0.08f * wScale,
                        Math.max(0.15f, bot.y - u * dripLen), bot.z);
                var n = new Vector3f(botN);
                snapFrontSkin(mesh, p, n);
                dSpine[i] = p;
                dNorms[i] = n;
                var ax = new Vector3f(0f, 1f, 0f).cross(n);
                if (ax.lengthSquared() < 1e-4f) ax.set(sideAxes[SEGMENTS]);
                else ax.normalize();
                dAxes[i] = ax;
            }
            drawRibbon(out, pose, dSpine, dNorms, dAxes, beadR * 0.50f, SKIN_LIFT + 0.036f,
                    active, frame, collapsed, grounded, cheekFill, rootWorld, light, overlay, dr, dg, db);
            var end = dSpine[dSegs];
            drawDisc(out, pose, end, dNorms[dSegs], dAxes[dSegs], beadR * 0.72f, beadR * 0.85f, SKIN_LIFT + 0.044f,
                    active, frame, collapsed, grounded, cheekFill, rootWorld, light, overlay, cr, cg, cb);
        }
    }

    private static void drawMouthSmear(VertexConsumer out, PoseStack.Pose pose, WoundSurface mesh, float smear,
                                       float h, float wScale, SqueezeDeform.State active, SqueezeDeform.Frame frame,
                                       boolean collapsed, boolean grounded, float cheekFill, Matrix4f rootWorld, int light, int overlay,
                                       int dr, int dg, int db, int cr, int cg, int cb, int gr, int gg, int gb) {
        float scale = 0.65f + 0.45f * Math.clamp(smear, 0f, 1f);
        // Low ragged smear across the lower lip/chin with two thin corner drips (never a central black circle + stick).
        var mouth = new Vector3f(0f, 0.135f * h, -frame.halfWidth() * 0.86f);
        var n = new Vector3f(0f, 0f, -1f);
        snapFrontSkin(mesh, mouth, n);
        var ax = new Vector3f(1f, 0f, 0f);
        drawDisc(out, pose, mouth, n, ax, 0.90f * wScale * scale, 0.22f * wScale * scale, SKIN_LIFT + 0.042f,
                active, frame, collapsed, grounded, cheekFill, rootWorld, light, overlay, cr, cg, cb);
        drawDisc(out, pose, new Vector3f(mouth.x - 0.36f * wScale, mouth.y + 0.04f * wScale, mouth.z), n, ax,
                0.38f * wScale * scale, 0.15f * wScale * scale, SKIN_LIFT + 0.046f,
                active, frame, collapsed, grounded, cheekFill, rootWorld, light, overlay, dr, dg, db);
        drawDisc(out, pose, new Vector3f(mouth.x + 0.34f * wScale, mouth.y - 0.04f * wScale, mouth.z), n, ax,
                0.28f * wScale * scale, 0.12f * wScale * scale, SKIN_LIFT + 0.052f,
                active, frame, collapsed, grounded, cheekFill, rootWorld, light, overlay, gr, gg, gb);
        for (float dx : new float[]{-0.52f, 0.44f}) {
            float dLen = (dx < 0f ? 0.68f : 0.48f) * wScale * scale;
            var top = new Vector3f(mouth.x + dx * wScale * scale, mouth.y, mouth.z);
            var tn = new Vector3f(n);
            snapFrontSkin(mesh, top, tn);
            var bot = new Vector3f(top.x + (dx < 0f ? -0.05f : 0.04f) * wScale, Math.max(0.22f, top.y - dLen), top.z);
            var bn = new Vector3f(tn);
            snapFrontSkin(mesh, bot, bn);
            drawRibbon(out, pose, new Vector3f[]{top, bot}, new Vector3f[]{tn, bn}, new Vector3f[]{ax, ax},
                    0.16f * wScale * scale, SKIN_LIFT + 0.040f, active, frame, collapsed, grounded, cheekFill, rootWorld, light, overlay, dr, dg, db);
        }
    }

    private static void snapFrontSkin(WoundSurface mesh, Vector3f pt, Vector3f norm) {
        var dir = new Vector3f(0f, 0f, 1f);
        var origin = new Vector3f(pt.x, pt.y, -24f);
        var hit = mesh.ray(origin, dir, null, List.of());
        if (hit != null && mesh.valid(new BodyWound.Site(hit.triangle(), hit.u(), hit.v()))) {
            pt.set(mesh.anchor(hit));
            norm.set(mesh.normal(hit.triangle()));
            if (norm.lengthSquared() < 1e-6f) norm.set(0f, 0f, -1f);
            else norm.normalize();
        }
    }

    private static Vector3f transformPt(Vector3f rest, Vector3f norm, float lift, SqueezeDeform.State active,
                                        SqueezeDeform.Frame frame, boolean collapsed, boolean grounded, float cheekFill, Matrix4f rootWorld, Vector3f out) {
        out.set(rest);
        if (active != null) active.warp(frame, out);
        if (cheekFill > 0.02f) SqueezeDeform.applyCheekPuff(frame, cheekFill, out);
        if (collapsed) SqueezeDeform.applyCollapse(frame, out, grounded);
        out.fma(lift, norm);
        rootWorld.transformPosition(out);
        return out.mul(1f / 16f);
    }

    private static void drawRibbon(VertexConsumer out, PoseStack.Pose pose, Vector3f[] spine, Vector3f[] norms,
                                   Vector3f[] sideAxes, float maxHalfW, float lift, SqueezeDeform.State active,
                                   SqueezeDeform.Frame frame, boolean collapsed, boolean grounded, float cheekFill, Matrix4f rootWorld, int light, int overlay,
                                   int r, int g, int b) {
        int n = spine.length;
        var l0 = new Vector3f();
        var r0 = new Vector3f();
        var l1 = new Vector3f();
        var r1 = new Vector3f();
        var tn = new Vector3f();
        var tmp = new Vector3f();
        for (int i = 0; i < n - 1; i++) {
            float t0 = (float) i / (n - 1), t1 = (float) (i + 1) / (n - 1);
            float w0 = maxHalfW * (0.28f + 0.72f * (float) Math.sin(t0 * Math.PI));
            float w1 = maxHalfW * (0.28f + 0.72f * (float) Math.sin(t1 * Math.PI));
            transformPt(tmp.set(spine[i]).fma(-w0, sideAxes[i]), norms[i], lift, active, frame, collapsed, grounded, cheekFill, rootWorld, l0);
            transformPt(tmp.set(spine[i]).fma(w0, sideAxes[i]), norms[i], lift, active, frame, collapsed, grounded, cheekFill, rootWorld, r0);
            transformPt(tmp.set(spine[i + 1]).fma(-w1, sideAxes[i + 1]), norms[i + 1], lift, active, frame, collapsed, grounded, cheekFill, rootWorld, l1);
            transformPt(tmp.set(spine[i + 1]).fma(w1, sideAxes[i + 1]), norms[i + 1], lift, active, frame, collapsed, grounded, cheekFill, rootWorld, r1);
            pose.transformNormal(norms[i].x, norms[i].y, norms[i].z, tn);
            emitQuad(out, pose, l0, r0, r1, l1, tn, light, overlay, r, g, b);
        }
    }

    private static void drawDisc(VertexConsumer out, PoseStack.Pose pose, Vector3f center, Vector3f norm,
                                 Vector3f sideAxis, float rx, float ry, float lift, SqueezeDeform.State active,
                                 SqueezeDeform.Frame frame, boolean collapsed, boolean grounded, float cheekFill, Matrix4f rootWorld, int light, int overlay,
                                 int r, int g, int b) {
        var up = new Vector3f(norm).cross(sideAxis);
        if (up.lengthSquared() < 1e-4f) up.set(0f, 1f, 0f);
        else up.normalize();
        var c = transformPt(center, norm, lift, active, frame, collapsed, grounded, cheekFill, rootWorld, new Vector3f());
        var tn = new Vector3f();
        pose.transformNormal(norm.x, norm.y, norm.z, tn);
        var p1 = new Vector3f();
        var p2 = new Vector3f();
        var tmp = new Vector3f();
        int segs = 10;
        for (int i = 0; i < segs; i++) {
            double a0 = i * Math.PI * 2.0 / segs;
            double a1 = (i + 1) * Math.PI * 2.0 / segs;
            transformPt(tmp.set(center).fma((float) Math.cos(a0) * rx, sideAxis).fma((float) Math.sin(a0) * ry, up),
                    norm, lift, active, frame, collapsed, grounded, cheekFill, rootWorld, p1);
            transformPt(tmp.set(center).fma((float) Math.cos(a1) * rx, sideAxis).fma((float) Math.sin(a1) * ry, up),
                    norm, lift, active, frame, collapsed, grounded, cheekFill, rootWorld, p2);
            emitQuad(out, pose, c, p1, p2, c, tn, light, overlay, r, g, b);
        }
    }

    private static void emitQuad(VertexConsumer out, PoseStack.Pose pose, Vector3f p0, Vector3f p1, Vector3f p2, Vector3f p3,
                                 Vector3f tn, int light, int overlay, int r, int g, int b) {
        var m = pose.pose();
        out.addVertex(m, p0.x, p0.y, p0.z).setColor(r, g, b, 255).setUv(0.5f, 0.5f).setOverlay(overlay).setLight(light).setNormal(tn.x, tn.y, tn.z);
        out.addVertex(m, p1.x, p1.y, p1.z).setColor(r, g, b, 255).setUv(0.5f, 0.5f).setOverlay(overlay).setLight(light).setNormal(tn.x, tn.y, tn.z);
        out.addVertex(m, p2.x, p2.y, p2.z).setColor(r, g, b, 255).setUv(0.5f, 0.5f).setOverlay(overlay).setLight(light).setNormal(tn.x, tn.y, tn.z);
        out.addVertex(m, p3.x, p3.y, p3.z).setColor(r, g, b, 255).setUv(0.5f, 0.5f).setOverlay(overlay).setLight(light).setNormal(tn.x, tn.y, tn.z);
    }
}
