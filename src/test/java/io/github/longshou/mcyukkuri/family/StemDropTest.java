package io.github.longshou.mcyukkuri.family;

import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.motor.geom.GeometryJson;
import org.junit.jupiter.api.Test;

/** The ripe fruit weigh the stalk down as in the passed film, and each one lets go from where it then hangs. */
class StemDropTest {
    @Test void theStalkIsStraightBeforeAndHasSprungBackWhenItIsShed() {
        double[] shares = {1, .75, .5};
        assertEquals(0, StemDrop.bend(shares, StemDrop.HEAVY), 1e-9);
        assertTrue(Math.toDegrees(StemDrop.bend(shares, 0)) > 15, "weighed down when the first lets go");
        assertTrue(Math.abs(Math.toDegrees(StemDrop.bend(shares, StemDrop.over(3)))) < 4, "still again");
    }

    /** The stem of five that was 14.8 units long was still too long for the user (12-28); the more there are, the smaller they are. */
    @Test void everyStemIsClearlyShorterThanTheOneTheUserFoundTooLong() {
        var data = GeometryJson.read("yukkuri_presentation/family.json").data();
        var stalks = data.getAsJsonObject("stem").getAsJsonObject("stalks");
        var sizes = data.getAsJsonObject("growth").getAsJsonObject("birth").getAsJsonObject("stem").getAsJsonArray("max_scale_by_count");
        assertEquals(stalks.size(), sizes.size());
        for (int i = 0; i < stalks.size(); i++) {
            assertTrue(stalks.getAsJsonObject(String.valueOf(i + 1)).get("length").getAsDouble() <= 14.8 * .75, "stem of " + (i + 1));
            assertTrue(i == 0 || sizes.get(i).getAsDouble() <= sizes.get(i - 1).getAsDouble(), "size among " + (i + 1));
        }
    }

    @Test void aFruitHangsStillTheMomentItLetsGo() {
        for (int i = 0; i < 5; i++) {
            var swing = StemDrop.swing(5, i, StemDrop.release(i), 137);
            assertEquals(0, swing[0], 1e-6);
            assertEquals(0, swing[1], 1e-6);
        }
    }
}
