package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.SpeciesProfile.BreedingPool;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LitterTest {
    @Test void predatorsBearOneYoungOrSometimesTwo() {
        assertEquals(1, Litter.size(0, BreedingPool.PREDATOR, new Random(7)));
        int twins = 0;
        var random = new Random(11);
        for (int i = 0; i < 10000; i++) {
            int count = Litter.size(.5, BreedingPool.PREDATOR, random);
            assertTrue(count == 1 || count == 2);
            if (count == 2) twins++;
        }
        assertEquals(.25, twins / 10000d, .02);
        assertEquals(5, Litter.size(1, BreedingPool.LAND, new Random(7)));
    }
}
