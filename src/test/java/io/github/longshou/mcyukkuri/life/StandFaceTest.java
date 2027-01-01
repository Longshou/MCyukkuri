package io.github.longshou.mcyukkuri.life;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import io.github.longshou.mcyukkuri.motor.geom.CellEscape;
import io.github.longshou.mcyukkuri.motor.geom.WayOver;
import org.junit.jupiter.api.Test;

class StandFaceTest {
    /** An adult's support square: wider than a tread of the slide ladder. */
    private static final double RADIUS = .8 * .42;

    /** A ladder of half-block treads, each a quarter block higher than the one before it (z 0..1.5), beside level ground. */
    private static double height(double z) {
        return z < 0 ? 0 : z < .5 ? .25 : z < 1 ? .5 : z < 1.5 ? .75 : 0;
    }

    private static boolean full(double z, double y) {
        return StandFace.supports(0, z, RADIUS, 0, () -> true, (px, pz) -> Math.abs(height(pz) - y) <= .08);
    }

    @Test
    void shortTreadsHoldNoFullStandButAreSteppedDownOver() {
        for (double z : new double[]{.25, .75, 1.25}) assertFalse(full(z, height(z)), "tread at " + z);
        assertFalse(StandFace.stepsDown(.5, .75, () -> true), "a rim above is not climbed on part of the sole");

        // The way off: a body on the top tread comes down cell by cell (one cell per tread) to the ground.
        var start = new WayOver.Cell(0, 0, 2);
        var found = CellEscape.flood(start, .75, 16, 3, cell -> cell.x() == 0 && cell.y() == 0 && cell.z() >= 0 && cell.z() <= 2,
                (cell, fromY) -> {
                    double z = cell.z() * .5 + .25, y = height(z);
                    return full(z, y) || StandFace.stepsDown(fromY, y, () -> true) ? y : Double.NaN;
                },
                (from, fromY, to, toY) -> true);
        assertEquals(.25, found.get(new WayOver.Cell(0, 0, 0)), 1.0E-9);
    }
}
