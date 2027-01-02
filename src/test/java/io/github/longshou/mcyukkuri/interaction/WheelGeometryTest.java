package io.github.longshou.mcyukkuri.interaction;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

final class WheelGeometryTest {
    /** The own pet's wheel with everything on it: warm, talk, command, wear, discipline, play, profile. */
    private static final int[] OWN = {3, 4, 6, 4, 4, 4, 1};

    private static WheelGeometry.Hit at(double degrees, double radius, int[] sizes, int open, boolean twoRings) {
        double rad = Math.toRadians(degrees);
        return WheelGeometry.hit(radius * Math.cos(rad), radius * Math.sin(rad), sizes, open, twoRings);
    }

    /** The pointer moved in one straight line, sampled as finely as a mouse is, carrying the open category along as the HUD does. */
    private static final class Pointer {
        private final int[] sizes;
        private final boolean twoRings;
        private double x, y;
        private int open = -1;
        private WheelGeometry.Hit hit = WheelGeometry.Hit.NONE;

        Pointer(int[] sizes, boolean twoRings) {
            this.sizes = sizes;
            this.twoRings = twoRings;
        }

        Pointer to(double degrees, double radius) {
            double rad = Math.toRadians(degrees), tx = radius * Math.cos(rad), ty = radius * Math.sin(rad), sx = x, sy = y;
            for (int i = 1; i <= 200; i++) {
                x = sx + (tx - sx) * i / 200;
                y = sy + (ty - sy) * i / 200;
                hit = WheelGeometry.hit(x, y, sizes, open, twoRings);
                if (hit.kind() != WheelGeometry.Kind.NONE && twoRings) open = hit.group();
            }
            return this;
        }
    }

    @Test void theCentreIsADeadZoneThatSelectsNothing() {
        assertEquals(WheelGeometry.Kind.NONE, WheelGeometry.hit(0, 0, OWN, -1, true).kind());
        assertEquals(WheelGeometry.Kind.NONE, WheelGeometry.hit(10, -10, OWN, 2, true).kind());
        assertEquals(WheelGeometry.Kind.NONE, WheelGeometry.hit(0, 0, new int[] {1}, -1, false).kind());
    }

    @Test void shortOfTheStepOnlyCategoriesOpen() {
        for (int group = 0; group < OWN.length; group++) {
            var hit = at(WheelGeometry.sectorMid(group, OWN.length), 50, OWN, -1, true);
            assertEquals(WheelGeometry.Kind.GROUP, hit.kind());
            assertEquals(group, hit.group());
        }
        for (double degrees = -180; degrees < 180; degrees += 3)
            assertEquals(WheelGeometry.Kind.GROUP, at(degrees, WheelGeometry.STEP - 1, OWN, 2, true).kind());
    }

    @Test void theSevenCategoriesHaveFixedPlacesClockwiseFromTheTop() {
        var places = List.of(-90.0, -90 + 360 / 7.0, -90 + 720 / 7.0, -90 + 1080 / 7.0, -90 + 1440 / 7.0, -90 + 1800 / 7.0, -90 + 2160 / 7.0);
        for (int i = 0; i < 7; i++) assertEquals(places.get(i), WheelGeometry.sectorMid(i, 7), 1e-9);
        // The places do not move when a category has nothing to offer: it keeps its sector and opens nothing.
        int[] bare = {3, 4, 6, 0, 4, 4, 1};
        double wear = WheelGeometry.sectorMid(3, 7);
        assertEquals(new WheelGeometry.Hit(WheelGeometry.Kind.GROUP, 3, -1), at(wear, 50, bare, -1, true));
        assertEquals(new WheelGeometry.Hit(WheelGeometry.Kind.GROUP, 3, -1), at(wear, 110, bare, 3, true));
    }

    @Test void everyEntryIsReachedByOutToItsCategoryAndStraightToIt() {
        for (int group = 0; group < OWN.length; group++) {
            double mid = WheelGeometry.sectorMid(group, OWN.length);
            for (int entry = 0; entry < OWN[group]; entry++) {
                var pointer = new Pointer(OWN, true).to(mid, WheelGeometry.MAX).to(WheelGeometry.fanMid(mid, OWN[group], entry), WheelGeometry.MAX);
                assertEquals(new WheelGeometry.Hit(WheelGeometry.Kind.ENTRY, group, entry), pointer.hit, "group " + group + " entry " + entry);
            }
        }
    }

    @Test void anEntryInsideItsCategorysOwnAngleTakesOneStraightFlick() {
        int flicked = 0;
        for (int group = 0; group < OWN.length; group++) {
            double mid = WheelGeometry.sectorMid(group, OWN.length);
            for (int entry = 0; entry < OWN[group]; entry++) {
                double angle = WheelGeometry.fanMid(mid, OWN[group], entry);
                if (Math.abs(angle - mid) > 180.0 / OWN.length) continue;
                flicked++;
                assertEquals(new WheelGeometry.Hit(WheelGeometry.Kind.ENTRY, group, entry), new Pointer(OWN, true).to(angle, WheelGeometry.MAX).hit);
            }
        }
        // The profile's lone entry is one of them: fifty degrees about its own category.
        assertEquals(50, WheelGeometry.fanStep(1), 1e-9);
        assertEquals(new WheelGeometry.Hit(WheelGeometry.Kind.ENTRY, 6, 0),
                new Pointer(OWN, true).to(WheelGeometry.sectorMid(6, 7), WheelGeometry.MAX).hit);
        assertEquals(true, flicked >= OWN.length, "at least the middle entries flick: " + flicked);
    }

    @Test void offTheOpenFanTheDirectionChoosesTheCategoryAnew() {
        // The warm fan is open; a pointer swung to the profile's angle in the outer ring lands on the profile's entry, not on nothing.
        var hit = at(WheelGeometry.sectorMid(6, 7), 100, OWN, 0, true);
        assertEquals(new WheelGeometry.Hit(WheelGeometry.Kind.ENTRY, 6, 0), hit);
        assertEquals(WheelGeometry.Kind.ENTRY, at(WheelGeometry.sectorMid(4, 7), 100, OWN, -1, true).kind());
    }

    @Test void theFanStaysNarrowForFewActionsAndSharesTheArcForMany() {
        assertEquals(34, WheelGeometry.fanStep(3), 1e-9);
        assertEquals(200.0 / 6, WheelGeometry.fanStep(6), 1e-9);
        assertEquals(-90, WheelGeometry.fanMid(-90, 3, 1), 1e-9);
    }

    @Test void aSingleRingIsDirectActionsEachReachedByOneFlick() {
        for (int count = 1; count <= 12; count++) {
            var sizes = new int[count];
            java.util.Arrays.fill(sizes, 1);
            for (int i = 0; i < count; i++)
                assertEquals(new WheelGeometry.Hit(WheelGeometry.Kind.ENTRY, i, 0),
                        new Pointer(sizes, false).to(WheelGeometry.sectorMid(i, count), WheelGeometry.MAX).hit, count + ":" + i);
        }
    }

    @Test void theDrawnRingsLeaveTheMiddleOpenAndDoNotOverlap() {
        assertEquals(true, WheelGeometry.HOLE < WheelGeometry.CATEGORY_FROM && WheelGeometry.CATEGORY_TO < WheelGeometry.ACTION_FROM
                && WheelGeometry.SINGLE_TO < WheelGeometry.ACTION_TO);
    }
}
