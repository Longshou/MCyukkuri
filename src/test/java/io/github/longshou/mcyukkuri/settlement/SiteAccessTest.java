package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.settlement.site.SitePlanner;
import io.github.longshou.mcyukkuri.settlement.site.SiteTier;
import org.junit.jupiter.api.Test;

class SiteAccessTest {
    @Test void homeMissingRejectsAnyBrokenLinkAndAcceptsCompleteRoundTrip() {
        assertNull(SiteAccess.homeMissing("HOME@0,64,0", true, 6, 4, true, true, true));
        assertTrue(SiteAccess.homeMissing("HOME@0,64,0", false, 6, 4, true, true, true).contains("survey"));
        assertTrue(SiteAccess.homeMissing("HOME@0,64,0", true, 2, 4, true, true, true).contains("beds"));
        assertTrue(SiteAccess.homeMissing("HOME@0,64,0", true, 6, 4, false, true, true).contains("round-trip"));
        assertTrue(SiteAccess.homeMissing("HOME@0,64,0", true, 6, 4, true, false, true).contains("plaza"));
        assertTrue(SiteAccess.homeMissing("HOME@0,64,0", true, 6, 4, true, true, false).contains("food"));
    }

    @Test void siteMissingChecksPlazaHomesStoreAndPit() {
        assertNull(SiteAccess.siteMissing(true, null, true, true, true, true));
        assertNull(SiteAccess.siteMissing(true, null, false, false, false, false));
        assertEquals("no plaza", SiteAccess.siteMissing(false, null, true, true, true, true));
        assertEquals("HOME bad", SiteAccess.siteMissing(true, "HOME bad", true, true, true, true));
        assertTrue(SiteAccess.siteMissing(true, null, true, false, true, true).contains("granary"));
        assertTrue(SiteAccess.siteMissing(true, null, true, true, true, false).contains("pit"));
    }

    @Test void plannerCandidatesReturnSortedStrictLayoutsAndFallbackOnBadTerrain() {
        var flat = SitePlanner.candidates(SiteTier.BAND, 42L, 0, 0, 0, (x, z) -> 64, 0);
        assertEquals(4, flat.size(), "all four rotations on level ground");
        assertEquals(SitePlanner.choose(SiteTier.BAND, 42L, 0, 0, 0, (x, z) -> 64, 0).rotation, flat.getFirst().rotation);
        var cliff = SitePlanner.candidates(SiteTier.BAND, 42L, 0, 0, 0, (x, z) -> x > 2 ? 90 : 64, 0);
        assertTrue(cliff.isEmpty(), "unfit cliff rejects every rotation");
    }
}
