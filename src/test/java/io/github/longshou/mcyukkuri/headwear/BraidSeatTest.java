package io.github.longshou.mcyukkuri.headwear;

import io.github.longshou.mcyukkuri.motor.geom.BodyFootprint;
import io.github.longshou.mcyukkuri.motor.geom.BraidSweep;
import io.github.longshou.mcyukkuri.motor.geom.Disc;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The captain's braid sweep against brim seats and rider footprints, without Minecraft. */
class BraidSeatTest {
    private static final double UNIT = 1 / 16.0;
    private static final double SEAT_X = HullBounds.HOME.x() / HullBounds.UNIT;
    private static final double SEAT_Y = HullBounds.HOME.y() / HullBounds.UNIT;
    private static final double SEAT_Z = HullBounds.HOME.z() / HullBounds.UNIT;
    private static final double SIZE = .24;

    @Test void sweptBraidTakesTheBrimSideItCrossesAndLeavesTheOther() {
        var sweep = BraidSweep.marisa();
        assertTrue(sweep.hits(SEAT_X, SEAT_Y, SEAT_Z, 0, 1, new Disc(SEAT_X + 10, SEAT_Z - 1, 1.8, 0, 2.5)));
        assertFalse(sweep.hits(SEAT_X, SEAT_Y, SEAT_Z, 0, 1, new Disc(SEAT_X - 10, SEAT_Z - 1, 1.8, 0, 2.5)));
        assertFalse(sweep.hits(SEAT_X, SEAT_Y, SEAT_Z, 0, 1, new Disc(SEAT_X + 10, SEAT_Z - 1, 1.8, 20, 21)));
        assertFalse(sweep.hits(SEAT_X, SEAT_Y, SEAT_Z, 0, 1, new Disc(SEAT_X + 10, SEAT_Z - 1, 1.8, -10, -9)));
    }

    @Test void captainTurnCarriesTheSweepAround() {
        var sweep = BraidSweep.marisa();
        assertTrue(sweep.hits(SEAT_X, SEAT_Y, SEAT_Z, Math.PI, 1, new Disc(SEAT_X - 10, SEAT_Z + 2, 1.8, 0, 2.5)));
        assertFalse(sweep.hits(SEAT_X, SEAT_Y, SEAT_Z, Math.PI, 1, new Disc(SEAT_X + 10, SEAT_Z - 1, 1.8, 0, 2.5)));
    }

    @Test void brimSeatsOnTheBraidSideAreNotPlaySeats() {
        double width = .8 * SIZE, height = .6 * SIZE;
        var body = BodyFootprint.envelope("marisa", width / UNIT, height / UNIT, 0);
        double bottom = Double.POSITIVE_INFINITY, top = Double.NEGATIVE_INFINITY;
        for (var column : body.columns()) {
            bottom = Math.min(bottom, column.bottom());
            top = Math.max(top, column.top());
        }
        double hatRadius = HullProfile.of(HullProfile.CURRENT).wornBrim()[0] * SIZE;
        double hatBottom = 10.3774 * SIZE, hatTop = hatBottom + .3 * SIZE;
        var sweep = BraidSweep.marisa();
        int blocked = 0, clear = 0;
        double maxX = Double.NEGATIVE_INFINITY, minX = Double.POSITIVE_INFINITY;
        boolean maxXHit = false, minXHit = true;
        for (var stop : HullBounds.brimPlaces("marisa", width, height, 1, 0)) {
            var rider = new Disc(stop.x(), stop.z(), body.radius(), stop.y() + bottom, stop.y() + top);
            var hat = new Disc(stop.x(), stop.z(), hatRadius, stop.y() + hatBottom, stop.y() + hatTop);
            boolean hits = sweep.hits(SEAT_X, SEAT_Y, SEAT_Z, 0, 1, rider) || sweep.hits(SEAT_X, SEAT_Y, SEAT_Z, 0, 1, hat);
            if (hits) blocked++; else clear++;
            if (stop.x() > maxX) { maxX = stop.x(); maxXHit = hits; }
            if (stop.x() < minX) { minX = stop.x(); minXHit = hits; }
        }
        assertTrue(blocked > 0 && clear > 40);
        assertTrue(maxXHit, "the braid-side brim place must be taken");
        assertFalse(minXHit, "the opposite brim place must stay free");
    }
}
