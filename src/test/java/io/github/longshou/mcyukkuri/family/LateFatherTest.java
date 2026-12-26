package io.github.longshou.mcyukkuri.family;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

class LateFatherTest {
    @Test void feelingFollowsTemperament() {
        var careless = new Temperament(35, 35, 85, 35, 15);
        var conscientious = new Temperament(80, 75, 30, 75, 70);
        var warmBold = new Temperament(45, 90, 75, 90, 55);
        assertEquals(LateFather.Feeling.BOAST, LateFather.Rules.feeling(careless));
        assertEquals(LateFather.Feeling.SORRY, LateFather.Rules.feeling(conscientious));
        assertEquals(LateFather.Feeling.OVERJOYED, LateFather.Rules.feeling(warmBold));
    }
}
