package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.NeedDesire;
import io.github.longshou.mcyukkuri.status.RainShelter;
import org.junit.jupiter.api.Test;

class HabitatMealTierTest {
    @Test
    void hungryStoreMealUsesUrgentTierAndCompetesByNumberWithShelter() {
        assertEquals(Tier.ORDINARY, NeedDesire.homeMealTier(true, 35f));
        assertEquals(Tier.ORDINARY, NeedDesire.homeMealTier(false, 5f));
        assertEquals(Tier.URGENT, NeedDesire.homeMealTier(true, 29f));
        assertEquals(Tier.URGENT, NeedDesire.homeMealTier(true, 0f));

        double mildShelter = RainShelter.coverDesire(12f, 1f, 1f, false, 20f, 200, 50, true);
        double hungryMeal = NeedDesire.homeMealWant(NeedDesire.homeWant(false, 80f, true, .5), 20f);
        assertTrue(RainShelter.coverUrgent(12f, 1f, 1f, false, 20f, true));
        assertTrue(hungryMeal > mildShelter, "hungry meal=" + hungryMeal + " should beat mild shelter=" + mildShelter);

        double stormShelter = RainShelter.coverDesire(40f, 1f, .8f, true, 20f, 600, 60, true);
        assertTrue(stormShelter > hungryMeal, "storm shelter=" + stormShelter + " can still win at nutrition 20");

        double starvingMeal = NeedDesire.homeMealWant(NeedDesire.homeWant(false, 80f, true, .5), 0f);
        assertTrue(starvingMeal > stormShelter, "starving meal=" + starvingMeal + " must beat shelter=" + stormShelter);
    }
}
