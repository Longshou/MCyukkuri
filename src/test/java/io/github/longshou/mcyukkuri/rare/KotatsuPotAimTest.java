package io.github.longshou.mcyukkuri.rare;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class KotatsuPotAimTest {
    private static final float YAW_FRONT_NORTH = 180f;

    private static Matrix4f table(float bodyYaw, float scale, float growth, float fit, float potScale) {
        return KotatsuPotAim.potToEntity(bodyYaw, scale, growth, fit, new Matrix4f(), potScale);
    }

    private static double castAtModelPoint(Matrix4f potToEntity, float broth, float modelX, float modelY, float modelZ) {
        // Ray traveling straight horizontally from 2 blocks in front (-Z) toward +Z.
        var eye = new Vector3f(modelX / 16f, modelY / 16f, -2f);
        var dir = new Vector3f(0f, 0f, 1f);
        return KotatsuPotAim.hitDistance(potToEntity, broth, eye, dir);
    }

    @Test void hitsPotHandlesAndStewAndMissesEdgesFaceAndQuilt() {
        var m = table(YAW_FRONT_NORTH, 1f, 1f, 1f, 1f);
        float fullBroth = KotatsuPotAim.broth(KotatsuRules.POT_FULL);
        float py = KotatsuPotAim.POT_Y, pz = KotatsuPotAim.POT_Z;

        // Center of pot body, side handle, and top of ripe stew.
        assertTrue(Double.isFinite(castAtModelPoint(m, fullBroth, 0f, py + 1.2f, pz)));
        assertTrue(Double.isFinite(castAtModelPoint(m, fullBroth, KotatsuPotAim.HANDLE_HALF_X, py + 1.9f, pz)));
        assertTrue(Double.isFinite(castAtModelPoint(m, fullBroth, 0f, py + KotatsuPotAim.STEW_MAX_Y, pz)));

        // Just inside rim margin hits; just outside rim margin misses.
        assertTrue(Double.isFinite(castAtModelPoint(m, fullBroth, KotatsuPotAim.POT_RADIUS + 0.1f, py + 1.2f, pz)));
        assertFalse(Double.isFinite(castAtModelPoint(m, fullBroth, KotatsuPotAim.POT_RADIUS + KotatsuPotAim.MARGIN + 0.15f, py + 1.2f, pz)));

        // Outside the circular pot corner (inside the bounding square) misses.
        var cornerEye = new Vector3f(2.75f / 16f, (py + 1.0f) / 16f, (pz - 2.75f) / 16f);
        assertFalse(Double.isFinite(KotatsuPotAim.hitDistance(m, fullBroth, cornerEye, new Vector3f(0f, 1f, 0f))));

        // Below tabletop (no downward margin), on her face, hair, and quilt: all miss.
        assertFalse(Double.isFinite(castAtModelPoint(m, fullBroth, 0f, py - 0.05f, pz)));
        assertFalse(Double.isFinite(castAtModelPoint(m, fullBroth, 0f, 5.0f, pz)));
        assertFalse(Double.isFinite(castAtModelPoint(m, fullBroth, 6.0f, 8.0f, pz)));

        // Just past handle tip and above pot rim (flat stew now sits inside the rim) miss.
        assertFalse(Double.isFinite(castAtModelPoint(m, fullBroth, KotatsuPotAim.HANDLE_HALF_X + KotatsuPotAim.MARGIN + 0.1f, py + 1.9f, pz)));
        assertFalse(Double.isFinite(castAtModelPoint(m, fullBroth, 0f, py + Math.max(KotatsuPotAim.POT_TOP, KotatsuPotAim.STEW_MAX_Y) + KotatsuPotAim.MARGIN + 0.1f, pz)));

        // Front rim of the board well ahead of the pot misses.
        var frontBoardEye = new Vector3f(0f, 2f, (pz - KotatsuPotAim.POT_RADIUS - KotatsuPotAim.MARGIN - 0.2f) / 16f);
        assertFalse(Double.isFinite(KotatsuPotAim.hitDistance(m, fullBroth, frontBoardEye, new Vector3f(0f, -1f, 0f))));
    }

    @Test void stageSizesAndEmptyPotMatchDrawnGeometry() {
        assertEquals(0f, KotatsuPotAim.size(KotatsuRules.POT_NONE));
        assertEquals(0.5f, KotatsuPotAim.size(1));
        assertEquals(0.75f, KotatsuPotAim.size(2));
        assertEquals(1f, KotatsuPotAim.size(KotatsuRules.POT_FULL));
        assertEquals(1f, KotatsuPotAim.size(KotatsuRules.POT_EMPTY));

        float py = KotatsuPotAim.POT_Y, pz = KotatsuPotAim.POT_Z;

        // Hidden pot never hits.
        assertFalse(Double.isFinite(castAtModelPoint(table(YAW_FRONT_NORTH, 1f, 1f, 1f, 0f), 0f, 0f, py + 1f, pz)));

        // Empty pot hits the dish but misses the empty air above the rim (and where the old mushrooms stood).
        var empty = table(YAW_FRONT_NORTH, 1f, 1f, 1f, KotatsuPotAim.size(KotatsuRules.POT_EMPTY));
        float emptyBroth = KotatsuPotAim.broth(KotatsuRules.POT_EMPTY);
        assertTrue(Double.isFinite(castAtModelPoint(empty, emptyBroth, 0f, py + 1.2f, pz)));
        assertFalse(Double.isFinite(castAtModelPoint(empty, emptyBroth, 0f, py + KotatsuPotAim.POT_TOP + KotatsuPotAim.MARGIN + 0.1f, pz)));

        // Stage 1 (half size) hits its own center and misses where only a full pot reaches.
        var smallPot = table(YAW_FRONT_NORTH, 1f, 1f, 1f, KotatsuPotAim.size(1));
        float smallBroth = KotatsuPotAim.broth(1);
        assertTrue(Double.isFinite(castAtModelPoint(smallPot, smallBroth, 0f, py + 0.6f, pz)));
        assertFalse(Double.isFinite(castAtModelPoint(smallPot, smallBroth, KotatsuPotAim.POT_RADIUS * 0.85f, py + 0.6f, pz)));
    }

    @Test void rotatedTableMovesThePotWithHerFacing() {
        float y = (KotatsuPotAim.POT_Y + 1.2f) / 16f;
        float pz = KotatsuPotAim.POT_Z / 16f;
        float broth = KotatsuPotAim.broth(KotatsuRules.POT_FULL);

        // bodyYaw = 0 faces +Z (rotateY(180°) flips -Z pot to +Z).
        var facingSouth = table(0f, 1f, 1f, 1f, 1f);
        assertTrue(Double.isFinite(KotatsuPotAim.hitDistance(facingSouth, broth, new Vector3f(0f, y, -pz + 2f), new Vector3f(0f, 0f, -1f))));
        assertFalse(Double.isFinite(KotatsuPotAim.hitDistance(facingSouth, broth, new Vector3f(0f, y, pz - 0.5f), new Vector3f(0f, -1f, 0f))));

        // bodyYaw = 90 faces -X (rotateY(90°) rotates (0,0,-3.9) to (-3.9,0,0)).
        var facingWest = table(90f, 1f, 1f, 1f, 1f);
        assertTrue(Double.isFinite(KotatsuPotAim.hitDistance(facingWest, broth, new Vector3f(pz - 2f, y, 0f), new Vector3f(1f, 0f, 0f))));
        assertFalse(Double.isFinite(KotatsuPotAim.hitDistance(facingWest, broth, new Vector3f(0f, y + 1f, pz), new Vector3f(0f, -1f, 0f))));

        // bodyYaw = -45 rotates pot to (+sin45, -cos45) * |pz|.
        var angled = table(-45f, 1f, 1f, 1f, 1f);
        var center = angled.transformPosition(0f, 1.2f, 0f, new Vector3f());
        assertTrue(Double.isFinite(KotatsuPotAim.hitDistance(angled, broth, new Vector3f(center.x, center.y + 1f, center.z), new Vector3f(0f, -1f, 0f))));
        assertFalse(Double.isFinite(KotatsuPotAim.hitDistance(angled, broth, new Vector3f(0f, center.y + 1f, pz), new Vector3f(0f, -1f, 0f))));
    }

    @Test void smallAndLargeBodiesAndHatFitMatchDrawnScale() {
        float broth = KotatsuPotAim.broth(KotatsuRules.POT_FULL);
        float py = KotatsuPotAim.POT_Y, pz = KotatsuPotAim.POT_Z;

        // Small body (growth 0.5, hat fit 0.88): pot shrinks toward hat_base seat.
        var small = table(YAW_FRONT_NORTH, 1f, 0.5f, 0.88f, 1f);
        var smallCenter = small.transformPosition(0f, 1.2f, 0f, new Vector3f());
        assertTrue(Double.isFinite(KotatsuPotAim.hitDistance(small, broth, new Vector3f(smallCenter.x, smallCenter.y, -2f), new Vector3f(0f, 0f, 1f))));
        // Adult pot height misses the small body's pot.
        assertFalse(Double.isFinite(castAtModelPoint(small, broth, 0f, py + 1.2f, pz)));
        // Lowered center from fit=0.88 is strictly below the unfit 0.5-scaled center.
        var smallUnfit = table(YAW_FRONT_NORTH, 1f, 0.5f, 1f, 1f);
        assertTrue(smallCenter.y < smallUnfit.transformPosition(0f, 1.2f, 0f, new Vector3f()).y);

        // Large body (scale 1.2, growth 1.6): hits near its outer rim and misses well beyond it.
        var large = table(YAW_FRONT_NORTH, 1.2f, 1.6f, 1f, 1f);
        var largeCenter = large.transformPosition(0f, 1.2f, 0f, new Vector3f());
        float total = 1.2f * 1.6f / 16f;
        assertTrue(Double.isFinite(KotatsuPotAim.hitDistance(large, broth,
                new Vector3f(largeCenter.x + KotatsuPotAim.POT_RADIUS * total * 0.9f, largeCenter.y, -3f), new Vector3f(0f, 0f, 1f))));
        assertFalse(Double.isFinite(KotatsuPotAim.hitDistance(large, broth,
                new Vector3f(largeCenter.x + (KotatsuPotAim.POT_RADIUS + KotatsuPotAim.MARGIN + 0.2f) * total, largeCenter.y, -3f), new Vector3f(0f, 0f, 1f))));
    }

    @Test void nonUniformPopScaleReturnsExactWorldDistance() {
        var m = table(YAW_FRONT_NORTH, 1f, 1f, 1f, 1f).scale(0.9f, 1.15f, 0.9f);
        var eye = new Vector3f(0f, (KotatsuPotAim.POT_Y + 1.2f) / 16f, -2f);
        double dist = KotatsuPotAim.hitDistance(m, KotatsuPotAim.broth(KotatsuRules.POT_FULL), eye, new Vector3f(0f, 0f, 2f));
        double expected = (2.0 + KotatsuPotAim.POT_Z / 16.0) - (KotatsuPotAim.POT_RADIUS + KotatsuPotAim.MARGIN) * 0.9 / 16.0;
        assertEquals(expected, dist, 1e-4);
    }

    @Test void stewBoundsMatchExportedFlatPotMesh() {
        try (var stream = KotatsuPotAimTest.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_props/kotatsu_stew_pot.json")) {
            assertNotNull(stream);
            var mesh = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var verts = mesh.getAsJsonArray("vertices");
            float stewMinY = Float.MAX_VALUE, stewMaxY = -Float.MAX_VALUE;
            float potMaxY = -Float.MAX_VALUE;
            for (var raw : mesh.getAsJsonArray("parts")) {
                var part = raw.getAsJsonObject();
                int start = part.get("start").getAsInt(), end = start + part.get("count").getAsInt();
                for (int v = start; v < end; v++) {
                    float y = verts.get(v * 8 + 1).getAsFloat();
                    if ("stew".equals(part.get("name").getAsString())) {
                        stewMinY = Math.min(stewMinY, y);
                        stewMaxY = Math.max(stewMaxY, y);
                    } else {
                        potMaxY = Math.max(potMaxY, y);
                    }
                }
            }
            assertEquals(stewMinY, KotatsuPotAim.STEW_MIN_Y, 1e-3f);
            assertEquals(stewMaxY, KotatsuPotAim.STEW_MAX_Y, 1e-3f);
            assertEquals(potMaxY, KotatsuPotAim.POT_TOP, 1e-3f);
            assertTrue(stewMaxY < potMaxY, "Flat mushroom soup must sit inside the pot rim with no upright mushrooms");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
