package io.github.longshou.mcyukkuri.family;

import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.motor.geom.GeometryJson;
import org.junit.jupiter.api.Test;

/** The ripe fruit weigh the stalk down as in the passed film, and each one lets go from where it then hangs. */
class StemDropTest {
    @Test void theStalkIsStraightBeforeAndHasSprungBackWhenItIsShed() {
        double[] shares = {1, .75, .5};
        assertEquals(0, StemDrop.bend(shares, StemDrop.HEAVY), 1e-9);
        assertTrue(Math.toDegrees(StemDrop.bend(shares, 0)) > 25, "weighed down when the first lets go");
        assertTrue(Math.abs(Math.toDegrees(StemDrop.bend(shares, StemDrop.over(3)))) < 4, "still again");
    }

    /** The user saw a stem of five 2.33 of the reference long 12-27 and asked for half of it at the most; the more there are, the smaller they are. */
    @Test void noStemIsLongerThanHalfOfTheOneTheUserSaw() {
        var data = GeometryJson.read("yukkuri_presentation/family.json").data();
        var lengths = data.getAsJsonArray("lengthScale");
        var sizes = data.getAsJsonObject("growth").getAsJsonObject("birth").getAsJsonObject("stem").getAsJsonArray("max_scale_by_count");
        assertEquals(lengths.size(), sizes.size());
        for (int i = 0; i < lengths.size(); i++) {
            assertTrue(lengths.get(i).getAsDouble() <= 2.33 / 2, "stem of " + (i + 1));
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
