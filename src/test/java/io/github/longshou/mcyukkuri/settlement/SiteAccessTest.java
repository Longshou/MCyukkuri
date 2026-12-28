package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SiteAccessTest {
    @Test void homeMissingRejectsAnyBrokenLinkAndAcceptsCompleteRoundTrip() {
        assertNull(SiteAccessPolicy.homeMissing("HOME@0,64,0", true, 6, 4, true, true, true));
        assertTrue(SiteAccessPolicy.homeMissing("HOME@0,64,0", false, 6, 4, true, true, true).contains("survey"));
        assertTrue(SiteAccessPolicy.homeMissing("HOME@0,64,0", true, 2, 4, true, true, true).contains("beds"));
        assertTrue(SiteAccessPolicy.homeMissing("HOME@0,64,0", true, 6, 4, false, true, true).contains("round-trip"));
        assertTrue(SiteAccessPolicy.homeMissing("HOME@0,64,0", true, 6, 4, true, false, true).contains("plaza"));
        assertTrue(SiteAccessPolicy.homeMissing("HOME@0,64,0", true, 6, 4, true, true, false).contains("food"));
    }

    @Test void siteMissingChecksPlazaHomesStoreAndPit() {
        assertNull(SiteAccessPolicy.siteMissing(true, null, true, true, true, true));
        assertNull(SiteAccessPolicy.siteMissing(true, null, false, false, false, false));
        assertEquals("no plaza", SiteAccessPolicy.siteMissing(false, null, true, true, true, true));
        assertEquals("HOME bad", SiteAccessPolicy.siteMissing(true, "HOME bad", true, true, true, true));
        assertTrue(SiteAccessPolicy.siteMissing(true, null, true, false, true, true).contains("granary"));
        assertTrue(SiteAccessPolicy.siteMissing(true, null, true, true, true, false).contains("pit"));
    }

    @Test void candidateShiftsExpandOutwardFromOrigin() {
        assertArrayEquals(new int[]{0}, SiteAccessPolicy.candidateShifts(0));
        assertArrayEquals(new int[]{0, 6}, SiteAccessPolicy.candidateShifts(6));
        assertArrayEquals(new int[]{0, 8, 16}, SiteAccessPolicy.candidateShifts(16));
    }

    @Test void outdoorFoodRejectsCaveGrassBeneathHighRockRoof() {
        // WL02 H3: short_grass at y=67 inside a ravine/cave beneath a y=73 solid roof is never outdoor food.
        assertFalse(SiteAccessPolicy.outdoorFood(true, false, 67, 73));
        assertFalse(SiteAccessPolicy.outdoorFood(true, true, 67, 67));
        assertFalse(SiteAccessPolicy.outdoorFood(false, false, 67, 67));
        // Open meadow or forest ground (heightmap ignores leaves) at surface level passes.
        assertTrue(SiteAccessPolicy.outdoorFood(true, false, 67, 67));
        assertTrue(SiteAccessPolicy.outdoorFood(true, false, 73, 73));
    }
}
