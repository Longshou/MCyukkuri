package io.github.longshou.mcyukkuri.family;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.body.WoundSurface;
import io.github.longshou.mcyukkuri.family.SterilizationSite.Site;
import io.github.longshou.mcyukkuri.headwear.WornHatGeometry;
import io.github.longshou.mcyukkuri.pose.Belly;
import io.github.longshou.mcyukkuri.pose.Clips;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Measures posed-mesh sterilization aim zones directly from WoundSurface, Belly, family.json and
 * WornHatGeometry without calling SterilizationTarget.worldPoint or FamilyGeometry (pure JUnit, no MC).
 */
class SterilizationPoseMeasurementTest {
    private static final JsonObject FAMILY = readFamily();

    private static JsonObject readFamily() {
        try (var stream = SterilizationPoseMeasurementTest.class.getResourceAsStream(
                "/assets/mcyukkuri/yukkuri_presentation/family.json")) {
            if (stream == null) throw new IllegalStateException("Missing family.json");
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private record Box(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        Float rayT(Vector3f o, Vector3f d) {
            float tMin = 0f, tMax = Float.POSITIVE_INFINITY;
            float[] os = {o.x, o.y, o.z}, ds = {d.x, d.y, d.z};
            float[] lo = {minX, minY, minZ}, hi = {maxX, maxY, maxZ};
            for (int k = 0; k < 3; k++) {
                if (Math.abs(ds[k]) < 1e-7f) {
                    if (os[k] < lo[k] || os[k] > hi[k]) return null;
                } else {
                    float a = (lo[k] - os[k]) / ds[k];
                    float b = (hi[k] - os[k]) / ds[k];
                    if (a > b) { float tmp = a; a = b; b = tmp; }
                    tMin = Math.max(tMin, a);
                    tMax = Math.min(tMax, b);
                    if (tMin > tMax) return null;
                }
            }
            return tMin;
        }
    }

    private record Segment(Vector3f a, Vector3f b, float radius) {
        Float rayT(Vector3f o, Vector3f d) {
            float best = Float.POSITIVE_INFINITY;
            int steps = 6;
            float r2 = radius * radius;
            for (int s = 0; s <= steps; s++) {
                float u = s / (float) steps;
                float px = a.x + (b.x - a.x) * u;
                float py = a.y + (b.y - a.y) * u;
                float pz = a.z + (b.z - a.z) * u;
                float ox = o.x - px, oy = o.y - py, oz = o.z - pz;
                float bCoef = ox * d.x + oy * d.y + oz * d.z;
                float cCoef = ox * ox + oy * oy + oz * oz - r2;
                float disc = bCoef * bCoef - cCoef;
                if (disc < 0f) continue;
                float t = -bCoef - (float) Math.sqrt(disc);
                if (t >= 0f && t < best) best = t;
            }
            return Float.isFinite(best) ? best : null;
        }
    }

    private record PosedSample(Site site, Vector3f modelHit, float skinT) {}

    private static Matrix4f worldMatrix(String assetId, float rotateXDeg, float rotateZDeg) {
        // Model units -> entity-relative world blocks (no yBodyRot: face points toward world -Z).
        var mesh = WoundSurface.get(assetId);
        var m = new Matrix4f();
        if (Math.abs(rotateXDeg) > 1e-4f) {
            m.translate(0f, mesh.contactLift(rotateXDeg, false, 0), 0f).rotateX((float) Math.toRadians(rotateXDeg));
        }
        if (Math.abs(rotateZDeg) > 1e-4f) {
            var b = mesh.bounds();
            float liftBlocks = Math.max(0f, Math.max(Math.abs(b[0]), Math.abs(b[3])) / 16f);
            m.translate(0f, liftBlocks, 0f).rotateZ((float) Math.toRadians(rotateZDeg));
        }
        return m.scale(1f / 16f);
    }

    private static Vector3f stalkPoint(String assetId, float pregnancy, Matrix4f rootMat) {
        var root = FAMILY.getAsJsonObject("variants").getAsJsonObject(assetId).getAsJsonArray("root");
        var p = new Vector3f(root.get(0).getAsFloat(), root.get(1).getAsFloat(), root.get(2).getAsFloat());
        if (pregnancy > 0.001f) Belly.of(assetId).swell(p, pregnancy, 0f, Belly.Layer.WORN);
        return rootMat.transformPosition(p);
    }

    private static Vector3f navelPoint(String assetId, float pregnancy, Matrix4f rootMat) {
        return rootMat.transformPosition(Belly.of(assetId).opening(pregnancy, 0f));
    }

    private static PosedSample castWorldRay(String assetId, boolean hasStalkWay, float pregnancy,
                                            Matrix4f toWorld, Vector3f eyeWorld, Vector3f targetWorld) {
        var mesh = WoundSurface.get(assetId);
        var bounds = mesh.bounds();
        var inv = new Matrix4f(toWorld).invert();
        var dirWorld = new Vector3f(targetWorld).sub(eyeWorld).normalize();
        var origin = inv.transformPosition(new Vector3f(eyeWorld));
        var direction = inv.transformDirection(new Vector3f(dirWorld)).normalize();
        var frame = new Clips.Frame("idle", 0f);
        var pose = mesh.pose(frame);
        var rootMat = mesh.rootAt(frame);
        var stalk = stalkPoint(assetId, pregnancy, rootMat);
        var belly = navelPoint(assetId, pregnancy, rootMat);
        var hit = mesh.ray(origin, direction, pose, List.of(), pregnancy);
        if (hit != null) {
            var p = new Vector3f(origin).fma(hit.distance(), direction);
            return new PosedSample(
                    SterilizationSite.classifyHit(p, stalk, belly, hasStalkWay, bounds[2], bounds[5]),
                    p, hit.distance());
        }
        return new PosedSample(
                SterilizationSite.classifyRay(origin, direction, stalk, belly, hasStalkWay, bounds[2], bounds[5], bounds[4] - bounds[1]),
                null, Float.POSITIVE_INFINITY);
    }

    private static float[] faceBand(WoundSurface mesh, String needle) {
        float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        for (var p : mesh.faceParts) {
            if (p.count() <= 0) continue;
            float lo = Float.POSITIVE_INFINITY, hi = Float.NEGATIVE_INFINITY;
            for (int i = p.start(); i < p.start() + p.count(); i++) {
                float y = mesh.points[i * 5 + 1];
                lo = Math.min(lo, y);
                hi = Math.max(hi, y);
            }
            if (needle.equals("mouth") && lo < 1.0f && hi < 4.5f && hi > 2.5f) {
                minY = Math.min(minY, lo); maxY = Math.max(maxY, hi);
            } else if (needle.equals("eye") && lo >= 2.5f && hi > 5.5f) {
                minY = Math.min(minY, lo); maxY = Math.max(maxY, hi);
            }
        }
        return new float[]{minY, maxY};
    }

    private static List<Box> marisaHatBoxes() {
        var out = new ArrayList<Box>();
        var worn = WornHatGeometry.worn("marisa");
        assertNotNull(worn);
        var ring = worn.getAsJsonObject("ring").getAsJsonArray("supports");
        for (var el : ring) {
            var a = el.getAsJsonArray();
            float y = a.get(4).getAsFloat();
            out.add(new Box(a.get(0).getAsFloat(), y - 0.5f, a.get(1).getAsFloat(),
                    a.get(2).getAsFloat(), y + 0.35f, a.get(3).getAsFloat()));
        }
        for (var el : worn.getAsJsonArray("obstacles")) {
            JsonArray a = el.getAsJsonArray();
            out.add(new Box(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat(),
                    a.get(3).getAsFloat(), a.get(4).getAsFloat(), a.get(5).getAsFloat()));
        }
        return out;
    }

    private static List<Segment> stalkSegments(String assetId, int totalStalks) {
        var variant = FAMILY.getAsJsonObject("variants").getAsJsonObject(assetId);
        var rootArr = variant.getAsJsonArray("root");
        var root = new Vector3f(rootArr.get(0).getAsFloat(), rootArr.get(1).getAsFloat(), rootArr.get(2).getAsFloat());
        float clearance = variant.has("depth_clearance") ? variant.get("depth_clearance").getAsFloat() : 0f;
        float riseSpan = variant.has("clearance_rise") ? variant.get("clearance_rise").getAsFloat() : 1.2f;
        var stem = FAMILY.getAsJsonObject("stem");
        var seats = stem.getAsJsonObject("seats").getAsJsonArray(String.valueOf(totalStalks));
        var stalk = stem.getAsJsonObject("stalks").getAsJsonObject("3");
        var pts = stalk.getAsJsonArray("points");
        var radii = stalk.getAsJsonArray("radius");

        var segs = new ArrayList<Segment>();
        for (int slot = 0; slot < totalStalks; slot++) {
            var seat = seats.get(slot).getAsJsonArray();
            float right = seat.get(0).getAsFloat();
            float yawRad = (float) Math.toRadians(-seat.get(1).getAsFloat());
            float cos = (float) Math.cos(yawRad), sin = (float) Math.sin(yawRad);
            Vector3f prev = null;
            float prevR = 0f;
            for (int i = 0; i < pts.size(); i++) {
                var p = pts.get(i).getAsJsonArray();
                float px = p.get(0).getAsFloat(), py = p.get(1).getAsFloat(), pz = p.get(2).getAsFloat();
                float out = clearance * Math.clamp(py / riseSpan, 0f, 1f);
                float rz = pz - out;
                // Rotate relative offset about Y by -turn (matching FamilyGeometry.Seat.turn).
                float rx = px * cos + rz * sin;
                float rzz = -px * sin + rz * cos;
                var cur = new Vector3f(root.x + right + rx, root.y + py, root.z + rzz);
                float r = Math.max(0.25f, radii.get(i).getAsFloat());
                if (prev != null) segs.add(new Segment(prev, cur, (prevR + r) * 0.5f));
                prev = cur;
                prevR = r;
            }
        }
        return segs;
    }

    @Test void standingPregnantSupineAndSidePosesMeasureCleanly() {
        String reimu = "reimu";
        var mesh = WoundSurface.get(reimu);
        var rootMat = mesh.rootAt(new Clips.Frame("idle", 0f));
        var eyeBand = faceBand(mesh, "eye");
        var mouthBand = faceBand(mesh, "mouth");
        var stalkRest = stalkPoint(reimu, 0f, rootMat);
        var navelRest = navelPoint(reimu, 0f, rootMat);
        float splitY = (stalkRest.y + navelRest.y) * 0.5f;
        System.out.printf("reimu rest: stalk=%s navel=%s splitY=%.2f eyes=[%.2f,%.2f] mouth=[%.2f,%.2f]%n",
                stalkRest, navelRest, splitY, eyeBand[0], eyeBand[1], mouthBand[0], mouthBand[1]);

        var stalkFull = stalkPoint(reimu, 1f, rootMat);
        var navelFull = navelPoint(reimu, 1f, rootMat);
        float splitFullY = (stalkFull.y + navelFull.y) * 0.5f;
        System.out.printf("reimu full_term: stalk=%s navel=%s splitY=%.2f%n", stalkFull, navelFull, splitFullY);

        // 1. Standing front scan from normal player distance (1.8 blocks ahead, eye height 1.62).
        var stand = worldMatrix(reimu, 0f, 0f);
        var frontEye = new Vector3f(0f, 1.62f, -1.8f);
        int stalkHits = 0, bellyHits = 0;
        float minStalkY = Float.POSITIVE_INFINITY, maxBellyY = Float.NEGATIVE_INFINITY;
        for (int yi = 5; yi <= 95; yi += 5) {
            var target = stand.transformPosition(new Vector3f(0f, yi / 10f, -4.8f));
            var s = castWorldRay(reimu, true, 0f, stand, frontEye, target);
            if (s.modelHit != null) {
                if (s.site == Site.STALK) { stalkHits++; minStalkY = Math.min(minStalkY, s.modelHit.y); }
                if (s.site == Site.BELLY) { bellyHits++; maxBellyY = Math.max(maxBellyY, s.modelHit.y); }
            }
        }
        System.out.printf("standing front scan: stalkHits=%d (minY=%.2f) bellyHits=%d (maxY=%.2f)%n",
                stalkHits, minStalkY, bellyHits, maxBellyY);
        assertTrue(stalkHits >= 3 && bellyHits >= 3, "Both stalk and belly zones must be hit from standing front view");
        assertTrue(minStalkY > maxBellyY, "Stalk zone must lie strictly above belly zone");
        assertEquals(Site.STALK, castWorldRay(reimu, true, 0f, stand, frontEye,
                stand.transformPosition(new Vector3f(0f, 8.2f, -4.6f))).site);
        assertEquals(Site.BELLY, castWorldRay(reimu, true, 0f, stand, frontEye,
                stand.transformPosition(new Vector3f(0f, 2.0f, -4.8f))).site);
        // Back scan must always be NONE.
        var rearEye = new Vector3f(0f, 1.62f, 1.8f);
        for (int yi = 10; yi <= 90; yi += 15) {
            var s = castWorldRay(reimu, true, 0f, stand, rearEye, stand.transformPosition(new Vector3f(0f, yi / 10f, 4.0f)));
            assertEquals(Site.NONE, s.site, "Rear ray must return NONE at y=" + (yi / 10f));
        }

        // 2. Full-term pregnancy: both zones remain reachable in front.
        assertEquals(Site.STALK, castWorldRay(reimu, true, 1f, stand, frontEye,
                stand.transformPosition(new Vector3f(stalkFull.x, stalkFull.y - 1.2f, stalkFull.z))).site);
        assertEquals(Site.BELLY, castWorldRay(reimu, true, 1f, stand, frontEye,
                stand.transformPosition(new Vector3f(navelFull.x, navelFull.y, navelFull.z))).site);

        // 3. Supine / Fixed (rotateX(+90 deg)): face points straight up (+Y), crown toward +Z.
        var supine = worldMatrix(reimu, 90f, 0f);
        var aboveCenter = new Vector3f(0f, 1.62f, 0.2f);
        var supineStalkTarget = supine.transformPosition(new Vector3f(0f, 8.4f, -4.5f));
        var supineBellyTarget = supine.transformPosition(new Vector3f(0f, 1.8f, -4.8f));
        var supineFromHead = new Vector3f(0f, 1.62f, 1.2f);
        var supineStalkAbove = castWorldRay(reimu, true, 0f, supine, aboveCenter, supineStalkTarget);
        var supineBellyAbove = castWorldRay(reimu, true, 0f, supine, aboveCenter, supineBellyTarget);
        var supineStalkHead = castWorldRay(reimu, true, 0f, supine, supineFromHead, supineStalkTarget);
        var supineBellyHead = castWorldRay(reimu, true, 0f, supine, supineFromHead, supineBellyTarget);
        System.out.printf("supine above: stalk=%s hit=%s belly=%s hit=%s | from head(+Z): stalk=%s belly=%s%n",
                supineStalkAbove.site, supineStalkAbove.modelHit, supineBellyAbove.site, supineBellyAbove.modelHit,
                supineStalkHead.site, supineBellyHead.site);
        assertEquals(Site.STALK, supineStalkAbove.site);
        assertEquals(Site.BELLY, supineBellyAbove.site);
        assertEquals(Site.STALK, supineStalkHead.site);
        assertEquals(Site.BELLY, supineBellyHead.site);

        // 4. Supine head-end miss ray right past the protruding forehead root (world +Z looking diagonally down-forward).
        var missTarget = supine.transformPosition(new Vector3f(0f, 9.75f, -4.5f));
        var missFromHead = castWorldRay(reimu, true, 0f, supine, new Vector3f(0f, 1.62f, 1.1f), missTarget);
        System.out.printf("supine miss-ray from head(+Z) near forehead root: site=%s hit=%s%n",
                missFromHead.site, missFromHead.modelHit);

        // 5. Side-lying (rotateZ(+90 deg) and -90 deg): face still points toward -Z, crown toward -X/+X.
        for (float rollZ : new float[]{90f, -90f}) {
            var side = worldMatrix(reimu, 0f, rollZ);
            var sideStalk = castWorldRay(reimu, true, 0f, side, frontEye,
                    side.transformPosition(new Vector3f(0f, 8.4f, -4.6f)));
            var sideBelly = castWorldRay(reimu, true, 0f, side, frontEye,
                    side.transformPosition(new Vector3f(0f, 1.8f, -4.8f)));
            var sideBack = castWorldRay(reimu, true, 0f, side, rearEye,
                    side.transformPosition(new Vector3f(0f, 5.0f, 4.0f)));
            System.out.printf("side rollZ=%.0f: stalk=%s hit=%s belly=%s hit=%s back=%s%n",
                    rollZ, sideStalk.site, sideStalk.modelHit, sideBelly.site, sideBelly.modelHit, sideBack.site);
            assertEquals(Site.STALK, sideStalk.site);
            assertEquals(Site.BELLY, sideBelly.site);
            assertEquals(Site.NONE, sideBack.site);
        }
    }

    @Test void bigHatAndStalksOcclusionAndSingleWaySpecies() {
        String marisa = "marisa";
        var hatBoxes = marisaHatBoxes();
        var stand = worldMatrix(marisa, 0f, 0f);
        for (float[] eyeSpec : new float[][]{{1.62f, -1.8f}, {1.27f, -1.8f}, {0.75f, -1.8f}}) {
            var eyeWorld = new Vector3f(0f, eyeSpec[0], eyeSpec[1]);
            var eyeModel = new Matrix4f(stand).invert().transformPosition(new Vector3f(eyeWorld));
            float highestClearStalkY = -1f;
            int hatBlocked = 0, totalStalkRays = 0;
            for (int yi = 58; yi <= 96; yi += 2) {
                var targetModel = new Vector3f(0f, yi / 10f, -4.8f);
                var targetWorld = stand.transformPosition(new Vector3f(targetModel));
                var sample = castWorldRay(marisa, true, 0f, stand, eyeWorld, targetWorld);
                if (sample.site != Site.STALK) continue;
                totalStalkRays++;
                var dirModel = new Vector3f(targetModel).sub(eyeModel).normalize();
                boolean blocked = false;
                for (var box : hatBoxes) {
                    Float t = box.rayT(eyeModel, dirModel);
                    if (t != null && t < sample.skinT) { blocked = true; break; }
                }
                if (blocked) hatBlocked++;
                else highestClearStalkY = Math.max(highestClearStalkY, sample.modelHit == null ? -1f : sample.modelHit.y);
            }
            System.out.printf("marisa hat eyeY=%.2f dist=%.1f: stalkRays=%d hatBlocked=%d highestClearStalkY=%.2f%n",
                    eyeSpec[0], -eyeSpec[1], totalStalkRays, hatBlocked, highestClearStalkY);
            assertTrue(totalStalkRays > 0 && highestClearStalkY >= 6.0f,
                    "Upper forehead/brow skin under Marisa's hat brim must remain reachable as STALK");
        }

        String reimu = "reimu";
        var reimuStand = worldMatrix(reimu, 0f, 0f);
        var standEye = new Vector3f(0f, 1.62f, -1.8f);
        var standEyeModel = new Matrix4f(reimuStand).invert().transformPosition(new Vector3f(standEye));
        for (int total = 1; total <= 3; total++) {
            var segs = stalkSegments(reimu, total);
            int centerBlocked = 0, centerTotal = 0, flankClear = 0;
            for (int yi = 60; yi <= 96; yi += 4) {
                for (float x : new float[]{0f, -2.2f, 2.2f}) {
                    var targetModel = new Vector3f(x, yi / 10f, -4.6f);
                    var sample = castWorldRay(reimu, true, 0f, reimuStand, standEye,
                            reimuStand.transformPosition(new Vector3f(targetModel)));
                    if (sample.site != Site.STALK) continue;
                    var dirModel = new Vector3f(targetModel).sub(standEyeModel).normalize();
                    boolean blocked = false;
                    for (var seg : segs) {
                        Float t = seg.rayT(standEyeModel, dirModel);
                        if (t != null && t < sample.skinT) { blocked = true; break; }
                    }
                    if (x == 0f) { centerTotal++; if (blocked) centerBlocked++; }
                    else if (!blocked) flankClear++;
                }
            }
            System.out.printf("reimu stalks=%d: centerStalkBlocked=%d/%d flankClearStalkHits=%d%n",
                    total, centerBlocked, centerTotal, flankClear);
            assertTrue(flankClear > 0 || centerBlocked < centerTotal,
                    "Forehead STALK zone must remain reachable with " + total + " stalk(s)");
        }

        var remiliaStand = worldMatrix("remilia", 0f, 0f);
        assertEquals(Site.NONE, castWorldRay("remilia", false, 0f, remiliaStand, standEye,
                remiliaStand.transformPosition(new Vector3f(0f, 8.2f, -4.6f))).site);
        assertEquals(Site.BELLY, castWorldRay("remilia", false, 0f, remiliaStand, standEye,
                remiliaStand.transformPosition(new Vector3f(0f, 1.8f, -4.8f))).site);

        var houseStand = worldMatrix("house_reimu", 0f, 0f);
        var houseEye = new Vector3f(0f, 0.8f, -1.0f);
        assertEquals(Site.NONE, castWorldRay("house_reimu", false, 0f, houseStand, houseEye,
                houseStand.transformPosition(new Vector3f(0f, 3.4f, -1.4f))).site);
        assertEquals(Site.BELLY, castWorldRay("house_reimu", false, 0f, houseStand, houseEye,
                houseStand.transformPosition(new Vector3f(0f, 0.8f, -1.4f))).site);
    }
}
