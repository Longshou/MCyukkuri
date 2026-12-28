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

    @Test void multiStalkSeatsShareOneSpotAndFanOut() {
        var seats = GeometryJson.read("yukkuri_presentation/family.json").data().getAsJsonObject("stem").getAsJsonObject("seats");
        for (int total = 1; total <= StalkRules.MAX_STALKS; total++) {
            var row = seats.getAsJsonArray(String.valueOf(total));
            assertEquals(total, row.size());
            double minR = Double.POSITIVE_INFINITY, maxR = Double.NEGATIVE_INFINITY;
            for (int slot = 0; slot < total; slot++) {
                double r = row.get(slot).getAsJsonArray().get(0).getAsDouble();
                minR = Math.min(minR, r);
                maxR = Math.max(maxR, r);
            }
            assertTrue(maxR - minR <= 2.0 + 1e-6, "root span too wide for " + total + ": " + (maxR - minR));
        }
        var row3 = seats.getAsJsonArray("3");
        var left = row3.get(0).getAsJsonArray();
        var right = row3.get(1).getAsJsonArray();
        var middle = row3.get(2).getAsJsonArray();
        assertTrue(left.get(1).getAsDouble() < 0 && right.get(1).getAsDouble() > 0 && middle.get(1).getAsDouble() == 0);
        assertTrue(middle.get(2).getAsDouble() > left.get(2).getAsDouble() && middle.get(2).getAsDouble() > right.get(2).getAsDouble());
        assertTrue(left.get(0).getAsDouble() < 0 && right.get(0).getAsDouble() > 0 && middle.get(0).getAsDouble() == 0);
    }
}
