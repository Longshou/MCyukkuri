package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.settlement.HomesteadScore.Roof;
import io.github.longshou.mcyukkuri.settlement.HomesteadScore.Site;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HomesteadScoreTest {
    @Test void rejectsOpenMeadowAndWetFloor() {
        Site openMeadow = new Site(Roof.NONE, true, 0, 10, true, 8, 30, 2);
        Site wetCave = new Site(Roof.SOLID, false, 3, 1, true, 8, 30, 2);
        assertFalse(HomesteadScore.acceptableHome(openMeadow));
        assertEquals(Double.NEGATIVE_INFINITY, HomesteadScore.score(openMeadow));
        assertFalse(HomesteadScore.acceptableHome(wetCave));
        assertEquals(Double.NEGATIVE_INFINITY, HomesteadScore.score(wetCave));
    }

    @Test void prefersSolidWindfallOrBankOverCanopyAndSpacingOverCrowding() {
        Site solidBank = new Site(Roof.SOLID, true, 3, 6, true, 6, 24, 10);
        Site canopyOnly = new Site(Roof.LEAVES, true, 0, 6, true, 6, 24, 2);
        Site crowdedBank = new Site(Roof.SOLID, true, 3, 6, true, 6, 6, 2);
        assertTrue(HomesteadScore.score(solidBank) > HomesteadScore.score(canopyOnly));
        assertTrue(HomesteadScore.score(solidBank) > HomesteadScore.score(crowdedBank));
    }

    @Test void waterEdgeModeRewardsProximityToWaterWhileKeepingDryRoofRule() {
        Site openWaterEdge = new Site(Roof.NONE, true, 0, 1, true, 6, 24, 2);
        assertEquals(Double.NEGATIVE_INFINITY, HomesteadScore.score(openWaterEdge, true));
        Site bankEdge = new Site(Roof.SOLID, true, 2, 1, true, 6, 24, 4);
        Site inland = new Site(Roof.SOLID, true, 2, 5, false, 6, 24, 4);
        assertTrue(HomesteadScore.score(bankEdge, true) > HomesteadScore.score(inland, true));
        assertTrue(HomesteadScore.score(bankEdge, false) < HomesteadScore.score(inland, false));
    }

    @Test void pitPrefersDownwindLowAndRejectsHomesAndFood() {
        assertEquals(Double.NEGATIVE_INFINITY, HomesteadScore.pitScore(10, 0, -1, 2, 5, 20, 10));
        assertEquals(Double.NEGATIVE_INFINITY, HomesteadScore.pitScore(10, 0, -1, 2, 12, 8, 10));
        double downwind = HomesteadScore.pitScore(11, 0, -1, 2, 14, 18, 11);
        double upwind = HomesteadScore.pitScore(-11, 0, -1, 2, 14, 18, 11);
        assertTrue(downwind > upwind);
        assertTrue(HomesteadScore.isDownwindOf(12, 0, 0, 0));
        assertFalse(HomesteadScore.isDownwindOf(-12, 0, 0, 0));
    }
}
