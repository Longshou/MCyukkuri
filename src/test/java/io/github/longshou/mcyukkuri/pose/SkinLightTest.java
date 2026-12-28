package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class SkinLightTest {
    /** Two facets that share the edge from (0,0,0) to (0,1,0) and turn {@code degrees} there. */
    private static SkinLight folded(double degrees, boolean tall) {
        float x = (float) Math.cos(Math.toRadians(degrees)), z = (float) Math.sin(Math.toRadians(degrees));
        float[][] at = {{0, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, 0, 0}, {0, 1, 0}, {x, 0, z}};
        var rest = new float[at.length * 8];
        for (int i = 0; i < at.length; i++) System.arraycopy(at[i], 0, rest, i * 8, 3);
        var light = new SkinLight(rest, List.of(new int[]{0, 6}), tall);
        light.update((i, point) -> point.set(rest[i * 8], rest[i * 8 + 1], rest[i * 8 + 2]), null);
        return light;
    }
    private static boolean shares(double degrees, boolean tall) {
        var light = folded(degrees, tall);
        return light.normal(0).distance(light.normal(3)) < 1e-4f;
    }

    @Test void roundedSeamsShareTheirLightAndCornersStaySharp() {
        assertTrue(shares(44, false));
        assertFalse(shares(50, false));
        assertEquals(1, Math.abs(folded(50, false).normal(0).z), 1e-4f);
    }

    @Test void aTallBodysLongEdgeIsOneRoundingFromCrownToFoot() {
        assertTrue(shares(45, true));
        assertTrue(shares(57, true));
        assertFalse(shares(70, true));
    }

    @Test void onlyATallBodyLightsItsRearMarkAsSkin() {
        assertTrue(SkinLight.lights("deficient_body_surface", true));
        assertTrue(SkinLight.lights("bean_rear_mark", true));
        assertFalse(SkinLight.lights("bean_rear_mark", false));
        assertFalse(SkinLight.lights("face_mouth", true));
        assertTrue(SkinLight.lights("shell_ring", false));
    }
}
