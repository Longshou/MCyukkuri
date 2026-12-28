package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.family.FertilityRules.Way;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FertilityRulesTest {
    @Test void ordinarySpeciesCutEachWayIndependently() {
        assertFalse(FertilityRules.sterile(null, false, false, false));
        assertTrue(FertilityRules.canBear(Way.STEM, null, false, false, false, true));
        assertTrue(FertilityRules.canBear(Way.LIVE, null, false, false, false, true));
        assertFalse(FertilityRules.canBear(Way.EGG, null, false, false, false, true));

        // Cutting stalk ends only stalk births; belly births remain open and natural draws pick LIVE.
        assertFalse(FertilityRules.sterile(null, true, false, false));
        assertFalse(FertilityRules.canBear(Way.STEM, null, true, false, false, true));
        assertTrue(FertilityRules.canBear(Way.LIVE, null, true, false, false, true));
        assertEquals(Way.LIVE, FertilityRules.pickNatural(null, false, true, false, false, false));
        assertEquals(Way.LIVE, FertilityRules.pickNatural(null, false, true, false, false, true));
        assertNull(FertilityRules.pickNatural(null, true, true, false, false, true));

        // Cutting belly ends only belly births; stalk births remain open and natural draws pick STEM.
        assertFalse(FertilityRules.sterile(null, false, true, false));
        assertTrue(FertilityRules.canBear(Way.STEM, null, false, true, false, true));
        assertFalse(FertilityRules.canBear(Way.LIVE, null, false, true, false, true));
        assertEquals(Way.STEM, FertilityRules.pickNatural(null, false, false, true, false, true));
        assertEquals(Way.STEM, FertilityRules.pickNatural(null, true, false, true, false, true));

        // Cutting both makes the body sterile for every way.
        assertTrue(FertilityRules.sterile(null, true, true, false));
        assertFalse(FertilityRules.canBear(Way.STEM, null, true, true, false, true));
        assertFalse(FertilityRules.canBear(Way.LIVE, null, true, true, false, true));
        assertNull(FertilityRules.pickNatural(null, false, true, true, false, false));
    }

    @Test void singleWaySpeciesAndDeficientAndIdentityGuards() {
        // Predator: live-only, belly cut ends all reproduction, stalk way does not exist.
        assertFalse(FertilityRules.hasStalkWay(Way.LIVE));
        assertTrue(FertilityRules.hasBellyWay(Way.LIVE));
        assertFalse(FertilityRules.sterile(Way.LIVE, false, false, false));
        assertTrue(FertilityRules.sterile(Way.LIVE, false, true, false));
        assertFalse(FertilityRules.canBear(Way.STEM, Way.LIVE, false, false, false, true));
        assertFalse(FertilityRules.canBear(Way.LIVE, Way.LIVE, false, true, false, true));
        assertEquals(Way.LIVE, FertilityRules.pickNatural(Way.LIVE, false, false, false, false, false));
        assertNull(FertilityRules.pickNatural(Way.LIVE, false, false, true, false, false));

        // House body: egg-only, belly cut ends egg-laying.
        assertFalse(FertilityRules.hasStalkWay(Way.EGG));
        assertTrue(FertilityRules.hasBellyWay(Way.EGG));
        assertTrue(FertilityRules.canBear(Way.EGG, Way.EGG, false, false, false, true));
        assertFalse(FertilityRules.canBear(Way.EGG, Way.EGG, false, true, false, true));
        assertTrue(FertilityRules.sterile(Way.EGG, false, true, false));
        // Egg mother selection never depends on UUID ordering.
        assertEquals(0, FertilityRules.pickEggMother(true, true));
        assertEquals(0, FertilityRules.pickEggMother(true, false));
        assertEquals(1, FertilityRules.pickEggMother(false, true));
        assertEquals(-1, FertilityRules.pickEggMother(false, false));

        // Deficient and non-conceiving identity block every way regardless of cuts.
        assertTrue(FertilityRules.sterile(null, false, false, true));
        assertFalse(FertilityRules.canBear(Way.STEM, null, false, false, true, true));
        assertFalse(FertilityRules.canBear(Way.LIVE, null, false, false, false, false));
    }

    @Test void packAndNotebookKeysMatchState() {
        assertEquals(0, FertilityRules.pack(false, false, false));
        assertEquals(FertilityRules.CUT_STALK | FertilityRules.STIMULATED, FertilityRules.pack(true, false, true));
        assertEquals(FertilityRules.CUT_BELLY, FertilityRules.pack(false, true, false));
        assertEquals("intact", FertilityRules.notebookKey(null, false, false, false));
        assertEquals("stalk_cut", FertilityRules.notebookKey(null, true, false, false));
        assertEquals("belly_cut", FertilityRules.notebookKey(null, false, true, false));
        assertEquals("both_cut", FertilityRules.notebookKey(null, true, true, false));
        assertEquals("egg_cut", FertilityRules.notebookKey(Way.EGG, false, true, false));
        assertEquals("egg_open", FertilityRules.notebookKey(Way.EGG, false, false, false));
        assertEquals("live_cut", FertilityRules.notebookKey(Way.LIVE, false, true, false));
        assertEquals("deficient", FertilityRules.notebookKey(null, true, false, true));
    }
}
