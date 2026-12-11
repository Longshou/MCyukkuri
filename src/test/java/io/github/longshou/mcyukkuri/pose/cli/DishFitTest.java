package io.github.longshou.mcyukkuri.pose.cli;

import io.github.longshou.mcyukkuri.pose.DishFit;
import java.nio.file.Path;
import org.joml.Intersectionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DishFitTest {
    private static final Path ASSETS = Path.of("src/main/resources/assets/mcyukkuri");

    @Test void cornerFitsBothTheSoleAndTheJar() {
        assertTrue(DishFit.stand(.929, .78, .76).perched());
        assertFalse(DishFit.stand(3.2, 2.688, 2.61).perched());
        assertFalse(DishFit.stand(2.51, 1.4, 2).perched());
        assertFalse(DishFit.stand(2, 1.51, 2).perched());
    }

    @Test void hairHangsWhereTheBodyIsPressedOntoTheRim() {
        var target = new Vector3f(0, 6, -4);
        var fit = new DishFit();
        fit.begin(target, new Vector3f(0, 6, -2), 3, 1);
        fit.lipTriangle(new Vector3f(0, 5, -4), new Vector3f(1, 5, -4), new Vector3f(-1, 5, -4));
        var body = new Vector3f(0, 1, -6);
        var hair = new Vector3f(0, 1, -6);
        fit.press(body, false);
        fit.press(hair, true);
        assertEquals(target.y, body.y, 1e-4);
        assertEquals(body.z, hair.z, 1e-4);
        assertTrue(hair.y < target.y - 1, "a lock tip in front of the chin must hang, not rise to the rim: " + hair.y);
    }

    @Test void actualLipMeetsBothRimsThroughTheClipAtEachSize() throws Exception {
        var model = new OfflineModel(ASSETS, "alice");
        var part = model.data.getAsJsonArray("parts").asList().stream().map(p -> p.getAsJsonObject())
                .filter(p -> p.get("name").getAsString().equals("face_mouth")).findFirst().orElseThrow();
        int start = part.get("start").getAsInt(), end = start + part.get("count").getAsInt();
        for (String clip : new String[]{"drink", "eat"}) {
            boolean drink = clip.equals("drink");
            int rim = drink ? 2 : 3;
            int firstContact = DishFit.firstContact(drink ? 32 : 24, drink);
            for (float scale : new float[]{.145f, .18f, .27f, .28f, .3f, .32f, .35f, .4f, .5f, 1f, 1.2f}) {
                var stand = DishFit.stand(6.4 * scale, 5.376 * scale, -model.mouth.z * scale);
                double reach = Math.hypot(stand.lipX() - stand.x(), stand.lipZ() - stand.z());
                var target = new Vector3f(0, stand.perched() ? 0 : rim / scale, (float)(-reach / scale));
                // Dry tiles at the clipped corner, relative to the centre of its middle tile.
                int[][] ceramicTiles = {{0, 0}, {-1, 1}, {1, -1}, {-2, 1}, {1, -2}};
                var ceramic = new Vector3f[ceramicTiles.length * 4];
                float yaw = (float) Math.atan2(stand.x() - stand.lipX(), stand.z() - stand.lipZ());
                for (int tile = 0; tile < ceramicTiles.length; tile++) {
                    int x = ceramicTiles[tile][0], z = ceramicTiles[tile][1];
                    for (int i = 0; i < 4; i++)
                        ceramic[tile * 4 + i] = new Vector3f(x + i % 2 - .5f, 0, z + i / 2 - .5f).rotateY(-yaw).div(scale);
                }
                for (float tick = 0; tick <= 32; tick += .5f) {
                    model.sample(clip, tick / 20f, null);
                    var fit = new DishFit();
                    fit.begin(target, model.mouth(), 1 / scale, Math.min(1, tick / firstContact));
                    var lip = new Vector3f[end - start];
                    for (int i = start; i < end; i++) lip[i - start] = model.skin(i);
                    for (int i = 0; i < lip.length; i += 3) {
                        if (model.vertices[(start + i) * 8 + 7] < -.15f)
                            fit.lipTriangle(lip[i], lip[i+1], lip[i+2]);
                    }
                    for (int i = 0; i < model.floor.size(); i += 3)
                        fit.rimTriangle(model.skin(model.floor.get(i)),model.skin(model.floor.get(i+1)),model.skin(model.floor.get(i+2)));
                    for (int i = start; i < end; i += 3) fit.rimTriangle(model.skin(i),model.skin(i+1),model.skin(i+2));
                    for (int i : model.floor) fit.sole(model.skin(i));
                    for (var p : lip) fit.press(p, false);
                    var p = new Vector3f();
                    float gap = Float.POSITIVE_INFINITY;
                    for (int i = 0; i < lip.length; i += 3) {
                        if (model.vertices[(start + i) * 8 + 7] >= -.15f) continue;
                        Intersectionf.findClosestPointOnTriangle(lip[i], lip[i+1], lip[i+2], target, p);
                        gap = Math.min(gap, p.distance(target));
                    }
                    if (stand.perched() || tick >= firstContact)
                        assertTrue(gap * scale < .001, clip + " scale=" + scale + " tick=" + tick + " gap=" + gap * scale);
                    float sole = Float.POSITIVE_INFINITY;
                    float ceramicGap = Float.POSITIVE_INFINITY;
                    for (int i = 0; i < model.floor.size(); i += 3) {
                        var corners = new Vector3f[]{model.skin(model.floor.get(i)), model.skin(model.floor.get(i+1)), model.skin(model.floor.get(i+2))};
                        for (var corner : corners) fit.press(corner, false);
                        if (stand.perched()) {
                            for (var foot : ceramic) {
                                Intersectionf.findClosestPointOnTriangle(corners[0], corners[1], corners[2], foot, p);
                                ceramicGap = Math.min(ceramicGap, p.distance(foot) * scale);
                            }
                            for (var corner : corners) {
                                assertTrue(Math.hypot(corner.x, corner.z) * scale < Math.sqrt(2) * (stand.x() - 3));
                                p.set(corner).rotateY(yaw).mul(scale);
                                for (var tile : ceramicTiles) ceramicGap = Math.min(ceramicGap, p.distance(
                                        Math.clamp(p.x, tile[0] - .5f, tile[0] + .5f), 0, Math.clamp(p.z, tile[1] - .5f, tile[1] + .5f)));
                            }
                        }
                        float outer = target.z + 1 / scale;
                        for (int j = 0; j < 3; j++) {
                            var a = corners[j]; var b = corners[(j+1)%3];
                            sole = Math.min(sole,a.y);
                            assertTrue(a.y >= 0 && (a.y >= target.y || a.z >= outer));
                            if (a.z < outer && b.z > outer) {
                                float y = a.y + (b.y-a.y)*(outer-a.z)/(b.z-a.z);
                                assertTrue(y >= target.y - .001, clip + " scale=" + scale + " tick=" + tick + " body through rim=" + (target.y-y)*scale);
                            }
                        }
                    }
                    assertTrue(sole * scale < .01, "ungrounded sole " + sole * scale);
                    if (stand.perched()) assertTrue(ceramicGap < .02,
                            clip + " scale=" + scale + " tick=" + tick + " gap over ceramic=" + ceramicGap);
                }
            }
        }
    }

    @Test void eyesStayAttachedAndUnstretchedThroughDrinkAndEat() throws Exception {
        for (String species : new String[]{"reimu", "alice"}) {
            var model = new OfflineModel(ASSETS, species);
            var mouthPart = part(model, "face_mouth");
            var eyeParts = new int[][]{part(model, "face_eye_left"), part(model, "face_eye_right")};
            for (String clip : new String[]{"drink", "eat"}) {
                boolean drink = clip.equals("drink");
                int rim = drink ? 2 : 3;
                int firstContact = DishFit.firstContact(drink ? 32 : 24, drink);
                for (float scale : new float[]{.145f, .18f, .27f, .28f, .3f, .32f, .35f, .4f, .5f, .6f, 1f, 1.2f}) {
                    var stand = DishFit.stand(6.4 * scale, 5.376 * scale, -model.mouth.z * scale);
                    double reach = Math.hypot(stand.lipX() - stand.x(), stand.lipZ() - stand.z());
                    var target = new Vector3f(0, stand.perched() ? 0 : rim / scale, (float)(-reach / scale));
                    for (float tick = 0; tick <= 32; tick += 2f) {
                        model.sample(clip, tick / 20f, null);
                        var fit = new DishFit();
                        fit.begin(target, model.mouth(), 1 / scale, Math.min(1, tick / firstContact));
                        for (int i = mouthPart[0]; i < mouthPart[1]; i += 3) {
                            if (model.vertices[i * 8 + 7] < -.15f)
                                fit.lipTriangle(model.skin(i), model.skin(i + 1), model.skin(i + 2));
                        }
                        if (target.y > 0) {
                            for (int i = 0; i < model.floor.size(); i += 3)
                                fit.rimTriangle(model.skin(model.floor.get(i)), model.skin(model.floor.get(i + 1)), model.skin(model.floor.get(i + 2)));
                            for (int i = mouthPart[0]; i < mouthPart[1]; i += 3)
                                fit.rimTriangle(model.skin(i), model.skin(i + 1), model.skin(i + 2));
                            for (int i : model.floor) fit.sole(model.skin(i));
                        }
                        int bodyVerts = model.floor.size();
                        var rawBody = new Vector3f[bodyVerts];
                        var fitBody = new Vector3f[bodyVerts];
                        float rawMinZ = Float.POSITIVE_INFINITY, rawMaxZ = Float.NEGATIVE_INFINITY;
                        float fitMinZ = Float.POSITIVE_INFINITY, fitMaxZ = Float.NEGATIVE_INFINITY;
                        for (int i = 0; i < bodyVerts; i++) {
                            rawBody[i] = model.skin(model.floor.get(i));
                            fitBody[i] = new Vector3f(rawBody[i]);
                            fit.press(fitBody[i], false);
                            rawMinZ = Math.min(rawMinZ, rawBody[i].z); rawMaxZ = Math.max(rawMaxZ, rawBody[i].z);
                            fitMinZ = Math.min(fitMinZ, fitBody[i].z); fitMaxZ = Math.max(fitMaxZ, fitBody[i].z);
                        }
                        float zRatio = (fitMaxZ - fitMinZ) / (rawMaxZ - rawMinZ);
                        assertTrue(zRatio >= .95f && zRatio <= 1.05f,
                                species + " " + clip + " scale=" + scale + " tick=" + tick + " body z-stretch=" + zRatio);
                        for (var eye : eyeParts) {
                            float rawMinY = Float.POSITIVE_INFINITY, rawMaxY = Float.NEGATIVE_INFINITY;
                            float fitMinY = Float.POSITIVE_INFINITY, fitMaxY = Float.NEGATIVE_INFINITY;
                            for (int i = eye[0]; i < eye[1]; i++) {
                                if (model.vertices[i * 8 + 7] >= -.15f) continue;
                                var raw = model.skin(i);
                                var pressed = new Vector3f(raw);
                                fit.press(pressed, false);
                                rawMinY = Math.min(rawMinY, raw.y); rawMaxY = Math.max(rawMaxY, raw.y);
                                fitMinY = Math.min(fitMinY, pressed.y); fitMaxY = Math.max(fitMaxY, pressed.y);
                                float rawZ = frontBodyZ(rawBody, raw.x, raw.y);
                                float fitZ = frontBodyZ(fitBody, pressed.x, pressed.y);
                                if (Float.isFinite(rawZ) && Float.isFinite(fitZ)) {
                                    float drift = Math.abs((fitZ - pressed.z) - (rawZ - raw.z));
                                    assertTrue(drift < .08f,
                                            species + " " + clip + " scale=" + scale + " tick=" + tick + " eye detached drift=" + drift);
                                }
                            }
                            float hRatio = (fitMaxY - fitMinY) / (rawMaxY - rawMinY);
                            float minH = stand.perched() ? .85f : .95f, maxH = stand.perched() ? 1.15f : 1.05f;
                            assertTrue(hRatio >= minH && hRatio <= maxH,
                                    species + " " + clip + " scale=" + scale + " tick=" + tick + " eye height ratio=" + hRatio);
                        }
                    }
                }
            }
        }
    }

    private static int[] part(OfflineModel model, String name) {
        var p = model.data.getAsJsonArray("parts").asList().stream().map(e -> e.getAsJsonObject())
                .filter(e -> e.get("name").getAsString().equals(name)).findFirst().orElseThrow();
        int start = p.get("start").getAsInt();
        return new int[]{start, start + p.get("count").getAsInt()};
    }

    private static float frontBodyZ(Vector3f[] body, float x, float y) {
        float best = Float.POSITIVE_INFINITY;
        for (int i = 0; i < body.length; i += 3) {
            Vector3f a = body[i], b = body[i + 1], c = body[i + 2];
            float ax = b.x - a.x, ay = b.y - a.y, bx = c.x - a.x, by = c.y - a.y;
            float det = ax * by - ay * bx;
            if (det >= -1e-6f) continue;
            float px = x - a.x, py = y - a.y;
            float u = (px * by - py * bx) / det, v = (ax * py - ay * px) / det;
            if (u >= -1e-4f && v >= -1e-4f && u + v <= 1.0001f)
                best = Math.min(best, a.z + u * (b.z - a.z) + v * (c.z - a.z));
        }
        return best;
    }
}
