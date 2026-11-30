package io.github.longshou.mcyukkuri.interaction;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

final class WheelGeometryTest {
    private static final int[] FIVE = {3, 2, 7, 4, 5};

    private static WheelGeometry.Hit at(double degrees, double radius, int[] sizes, int open, boolean twoRings) {
        double rad = Math.toRadians(degrees);
        return WheelGeometry.hit(radius * Math.cos(rad), radius * Math.sin(rad), sizes, open, twoRings);
    }

    @Test void theCentreIsADeadZoneThatSelectsNothing() {
        assertEquals(WheelGeometry.Kind.NONE, WheelGeometry.hit(0, 0, FIVE, -1, true).kind());
        assertEquals(WheelGeometry.Kind.NONE, WheelGeometry.hit(10, -10, FIVE, 2, true).kind());
        assertEquals(WheelGeometry.Kind.NONE, WheelGeometry.hit(0, 0, new int[] {1}, -1, false).kind());
    }

    @Test void theInnerRingOnlyOpensCategoriesAndNeverReturnsAnAction() {
        for (int group = 0; group < FIVE.length; group++) {
            double mid = WheelGeometry.sectorMid(group, FIVE.length);
            var hit = at(mid, 50, FIVE, -1, true);
            assertEquals(WheelGeometry.Kind.GROUP, hit.kind());
            assertEquals(group, hit.group());
        }
        // every angle of the inner ring is a category, none an entry
        for (double degrees = -180; degrees < 180; degrees += 3)
            assertEquals(WheelGeometry.Kind.GROUP, at(degrees, 50, FIVE, 2, true).kind());
    }

    @Test void theOuterRingHoldsTheOpenCategorysActionsAroundItsOwnAngle() {
        int open = 2;
        double mid = WheelGeometry.sectorMid(open, FIVE.length);
        for (int entry = 0; entry < FIVE[open]; entry++) {
            var hit = at(WheelGeometry.fanMid(mid, FIVE[open], entry), 96, FIVE, open, true);
            assertEquals(WheelGeometry.Kind.ENTRY, hit.kind());
            assertEquals(open, hit.group());
            assertEquals(entry, hit.entry());
        }
        // far from the fan, and with no category open, the outer ring is empty
        assertEquals(WheelGeometry.Kind.NONE, at(mid + 120, 96, FIVE, open, true).kind());
        assertEquals(WheelGeometry.Kind.NONE, at(mid, 96, FIVE, -1, true).kind());
        assertEquals(WheelGeometry.Kind.NONE, at(mid, WheelGeometry.OUTER_TO + 5, FIVE, open, true).kind());
    }

    @Test void theFanStaysNarrowForFewActionsAndSharesTheArcForMany() {
        assertEquals(38, WheelGeometry.fanStep(2), 1e-9);
        assertEquals(174.0 / 7, WheelGeometry.fanStep(7), 1e-9);
        double mid = -90;
        assertEquals(mid, WheelGeometry.fanMid(mid, 3, 1), 1e-9);
    }

    @Test void aSingleRingIsDirectActionsFromTheDeadZoneToTheRim() {
        int[] three = {1, 1, 1};
        var up = at(-90, 100, three, -1, false);
        assertEquals(WheelGeometry.Kind.ENTRY, up.kind());
        assertEquals(0, up.group());
        assertEquals(1, at(30, 60, three, -1, false).group());
        assertEquals(2, at(150, 60, three, -1, false).group());
        assertEquals(WheelGeometry.Kind.NONE, at(30, WheelGeometry.OUTER_TO + 1, three, -1, false).kind());
    }

    @Test void aLoneSectorOwnsTheWholeRing() {
        for (double degrees = -180; degrees < 180; degrees += 15)
            assertEquals(0, at(degrees, 70, new int[] {1}, -1, false).group());
    }
}
