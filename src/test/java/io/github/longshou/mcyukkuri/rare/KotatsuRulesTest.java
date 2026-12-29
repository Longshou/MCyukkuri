package io.github.longshou.mcyukkuri.rare;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class KotatsuRulesTest {
    @Test void heaterGoesOutHungryAndCatchesAgainOnlyAboveThat() {
        assertFalse(KotatsuRules.fuelled(true, 25, 0));
        assertTrue(KotatsuRules.fuelled(true, 25, 1), "a patient body burns lower");
        assertFalse(KotatsuRules.fuelled(false, 22, 1));
        assertTrue(KotatsuRules.fuelled(false, 60, 0));
    }

    @Test void warmthCostsMoreInGreaterColdAndNothingOtherwise() {
        assertEquals(0, KotatsuRules.output(false, 1.6, 1));
        assertEquals(0, KotatsuRules.output(true, 0, 1));
        assertTrue(KotatsuRules.output(true, 1.2, 1) > KotatsuRules.output(true, .4, 1));
        assertEquals(KotatsuRules.output(true, 1.4, 1), KotatsuRules.output(true, 1.95, 1), "she pays only for what she can give");
    }

    @Test void whatIsRadiatedIsWhatIsBurned() {
        assertEquals(0, KotatsuRules.radiated(0));
        assertEquals(0, KotatsuRules.burn(0));
        assertEquals(KotatsuRules.NEIGHBOUR_HEAT, KotatsuRules.radiated(KotatsuRules.output(true, 1.6, 1)), 1e-9);
        double adult = KotatsuRules.output(true, 1, 1), baby = KotatsuRules.output(true, 1, .06f);
        assertEquals(KotatsuRules.radiated(baby) / KotatsuRules.radiated(adult), KotatsuRules.burn(baby) / KotatsuRules.burn(adult), 1e-6);
        assertEquals(.06, KotatsuRules.radiated(baby) / KotatsuRules.radiated(adult), 1e-6, "a baby gives as little as it pays");
    }

    @Test void onlyScoopingBringsABowlAndOnlyPersonTakesGiveOneBack() {
        int in = 0, out = 0;
        for (var way : KotatsuRules.Way.values()) {
            in += way.bowlsIn();
            out += way.bowlsOut();
            assertEquals(way == KotatsuRules.Way.SCOOPED ? 1 : 0, way.bowlsIn(), way.name());
            assertEquals(way == KotatsuRules.Way.SCOOPED || way == KotatsuRules.Way.HAND ? 1 : 0, way.bowlsOut(), way.name());
        }
        assertEquals(1, in);
        assertEquals(2, out, "empty-hand take lifts the table's own bowl; yukkuri eating leaves none");
    }

    @Test void aStewCostsMoreThanItGivesBackAndOnlyAFedBodyStartsOne() {
        assertTrue(KotatsuRules.STEW_COST > 28, "vanilla mushroom stew feeds 28");
        assertFalse(KotatsuRules.cooks(false, 65, 0));
        assertTrue(KotatsuRules.cooks(true, 50, 0), "once begun it goes on");
        assertFalse(KotatsuRules.cooks(true, 40, 0));
        assertTrue(KotatsuRules.cooks(false, 75, 0));
        assertFalse(KotatsuRules.cooks(false, 75, 1), "a selfish one wants to be fuller first");
        assertTrue(KotatsuRules.eatsOwn(30, 1));
        assertFalse(KotatsuRules.eatsOwn(45, 1));
    }

    @Test void othersAskOrTakeAndTheKeeperGivesByItsOwnNumbers() {
        assertFalse(KotatsuRules.snatches(45, .1, .5), "a gentle one asks");
        assertTrue(KotatsuRules.snatches(60, .9, .1), "a fierce one takes it fed");
        assertTrue(KotatsuRules.wants(75, 1));
        assertFalse(KotatsuRules.wants(75, 0));
        assertTrue(KotatsuRules.gives(.9, false, 50, true));
        assertFalse(KotatsuRules.gives(.2, false, 50, true));
        assertTrue(KotatsuRules.gives(.2, true, 70, true), "family gets it");
    }

    @Test void theFireIsSeenLowOnLittleNeedOrLastFoodAndDoesNotFlutter() {
        assertTrue(KotatsuRules.high(false, 1, 90, .5));
        assertFalse(KotatsuRules.high(true, .2, 90, .5), "little warmth missing");
        assertFalse(KotatsuRules.high(true, 1, 27, .5), "its last food");
        assertFalse(KotatsuRules.high(true, 0, 90, .5), "out");
        for (double share : new double[]{.4, .45, .5})
            assertNotEquals(KotatsuRules.high(true, share, 90, .5), KotatsuRules.high(false, share, 90, .5), "stays as it was between");
    }

    @Test void thePotGrowsIsFullAndGoesDownWhileItIsEaten() {
        assertEquals(KotatsuRules.POT_NONE, KotatsuRules.growing(0));
        assertEquals(1, KotatsuRules.growing(1));
        assertEquals(2, KotatsuRules.growing(KotatsuRules.GROW_SECONDS - 1));
        int before = KotatsuRules.POT_FULL;
        for (int chewed = 0; chewed <= 60; chewed++) {
            int now = KotatsuRules.eaten(chewed, 45);
            assertTrue(now >= before && now - before <= 1 && now <= KotatsuRules.POT_EMPTY, "never fills again, never skips a step");
            before = now;
        }
        assertEquals(KotatsuRules.POT_EMPTY, before);
    }
}
