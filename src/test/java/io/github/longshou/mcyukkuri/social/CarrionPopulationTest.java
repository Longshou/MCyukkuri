package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CarrionPopulationTest {
    private static final int POPULATION = 200_000;

    /** Share of a wild population (friendliness and self-control normal(50, 15) clamped to 10..90, as TraitDraw) that eats the body. */
    private static double eaters(float nutrition, int stage) {
        int eat = 0;
        var random = new Random(137_2026);
        for (int i = 0; i < POPULATION; i++) {
            long seed = random.nextLong();
            int friendliness = TraitDraw.wild(seed, Trait.FRIENDLINESS.ordinal(), 50),
                    selfControl = TraitDraw.wild(seed, Trait.SELF_CONTROL.ordinal(), 50);
            if (CannibalDrive.carrion(nutrition, stage, friendliness, selfControl, false, 0, 0).willing()) eat++;
        }
        return (double) eat / POPULATION;
    }

    @Test void carrionEatingIsRareAcrossAWildPopulation() {
        double freshStarving = eaters(0, 0), staleStarving = eaters(0, 1), freshHungry = eaters(3, 0), freshSecond = eaters(2, 0);
        System.out.printf("carrion eaters: fresh n=0 %.3f%%, stale n=0 %.3f%%, fresh n=2 %.3f%%, fresh n=3 %.3f%%%n",
                freshStarving * 100, staleStarving * 100, freshSecond * 100, freshHungry * 100);
        assertTrue(freshStarving < .05, "fresh at nutrition 0: " + freshStarving);
        assertTrue(staleStarving < .005, "stale at nutrition 0: " + staleStarving);
        assertTrue(freshHungry < freshSecond && freshSecond < freshStarving, "hunger raises the share");
    }
}
