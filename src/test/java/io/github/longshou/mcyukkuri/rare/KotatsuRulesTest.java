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
        assertEquals(0, KotatsuRules.burn(false, 1.6, 1));
        assertEquals(0, KotatsuRules.burn(true, 0, 1));
        assertTrue(KotatsuRules.burn(true, 1.6, 1) > KotatsuRules.burn(true, .4, 1));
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
}
