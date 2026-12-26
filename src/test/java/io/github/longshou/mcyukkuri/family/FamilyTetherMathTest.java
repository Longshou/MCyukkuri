package io.github.longshou.mcyukkuri.family;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FamilyTetherMathTest {
    private static final double EPS = 1e-9;

    @Test
    void maturityAndComfortBandGrowSteadilyWithoutStageJump() {
        double lastFar = -1;
        double lastTrail = -1;
        for (long age = 0; age <= GrowthTiming.ADULT_START; age += 12_000) {
            double scale = 0.15 + 0.85 * (age / (double) GrowthTiming.ADULT_START);
            double m = FamilyTetherMath.maturity(age, scale, 1.0);
            var band = FamilyTetherMath.band(m, 0.5, 0.5, 0.5, 80, 1.0, false);
            double trail = FamilyTetherMath.trailReach(m, band.far(), 0.5, 0.5, 0.5, 80, 1.0, false);
            if (lastFar >= 0) {
                assertTrue(band.far() >= lastFar - EPS, "band.far must not shrink with age");
                assertTrue(trail >= lastTrail - EPS, "trailReach must not shrink with age");
                assertTrue(band.far() - lastFar < 0.5, "no sharp jump at stage boundaries: " + (band.far() - lastFar));
            }
            assertTrue(band.near() < band.far());
            assertTrue(band.far() <= FamilyTetherMath.BAND_MAX + EPS);
            lastFar = band.far();
            lastTrail = trail;
        }
        // Newborn right at birth stays tight and does not trail across the field.
        double newbornM = FamilyTetherMath.maturity(0, 0.15, 1.0);
        var newbornBand = FamilyTetherMath.band(newbornM, 0.5, 0.5, 0.5, 90, 1.0, false);
        double newbornTrail = FamilyTetherMath.trailReach(newbornM, newbornBand.far(), 0.5, 0.5, 0.5, 90, 1.0, false);
        assertTrue(newbornBand.far() < 2.2, "newborn band stays close: " + newbornBand.far());
        assertTrue(newbornTrail < 1.5, "newborn must not trail past follow radius: " + newbornTrail);
        assertTrue(FamilyTetherMath.takeRange(newbornM, newbornBand.far()) < 3.0);
        assertTrue(FamilyTetherMath.keepRange(newbornM, newbornBand.far()) < 4.0);
        // Older juvenile gets full anchor/follow reach.
        double juvenileM = FamilyTetherMath.maturity(GrowthTiming.SUBADULT_START, 0.75, 1.0);
        var juvBand = FamilyTetherMath.band(juvenileM, 0.5, 0.5, 0.5, 90, 1.0, false);
        assertEquals(FamilyTetherMath.TAKE_MAX, FamilyTetherMath.takeRange(juvenileM, juvBand.far()), EPS);
        assertEquals(FamilyTetherMath.KEEP_MAX, FamilyTetherMath.keepRange(juvenileM, juvBand.far()), EPS);
    }

    @Test
    void grownYoungFollowsFromAfarWhateverItsTemper() {
        double m = FamilyTetherMath.FULL_MATURITY;
        assertEquals(FamilyTetherMath.TAKE_MAX, FamilyTetherMath.trailReach(m, 4, 0, 1, 1, 10, .3, false), EPS);
        assertEquals(FamilyTetherMath.TAKE_MAX, FamilyTetherMath.trailReach(1, 4, 1, 0, 0, 100, 1, true), EPS);
    }

    @Test
    void temperAndBodyShiftBandAndTrail() {
        double m = FamilyTetherMath.maturity(72_000, 0.4, 1.0);
        var bold = FamilyTetherMath.band(m, 1.0, 0.0, 0.0, 100, 1.0, false);
        var timid = FamilyTetherMath.band(m, 0.0, 1.0, 1.0, 100, 1.0, false);
        var crawler = FamilyTetherMath.band(m, 0.5, 0.5, 0.5, 100, 1.0, true);
        var walker = FamilyTetherMath.band(m, 0.5, 0.5, 0.5, 100, 1.0, false);
        var tired = FamilyTetherMath.band(m, 0.5, 0.5, 0.5, 10, 0.3, false);
        assertTrue(bold.far() > timid.far());
        assertTrue(walker.far() > crawler.far());
        assertTrue(walker.far() > tired.far());
        assertTrue(FamilyTetherMath.trailReach(m, bold.far(), 1, 0, 0, 100, 1, false)
                > FamilyTetherMath.trailReach(m, timid.far(), 0, 1, 1, 100, 1, false));
    }
}
