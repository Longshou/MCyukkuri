package io.github.longshou.mcyukkuri.status;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SkyTest {
    @Test void partialFloorBlocksAtOrBelowSoleAreNeverRoofs() {
        // dirt_path (15/16) at y=63 with sole at 63.9375
        assertTrue(SkyGeometry.isFloorShape(0.0, 15.0 / 16.0, 63, 63.9375));
        // bottom slab (0.5) at y=63 with baby sole at 63.5
        assertTrue(SkyGeometry.isFloorShape(0.0, 0.5, 63, 63.5));
        // carpet (1/16) at y=63 with sole at 63.0625
        assertTrue(SkyGeometry.isFloorShape(0.0, 1.0 / 16.0, 63, 63.0625));
        // top slab overhang above a standing body (minY = 0.5) is a roof, not a floor
        assertFalse(SkyGeometry.isFloorShape(0.5, 1.0, 64, 63.0));
        // full solid block (maxY = 1.0) is not a partial floor block
        assertFalse(SkyGeometry.isFloorShape(0.0, 1.0, 63, 64.0));
        // partial block rising above the body's sole is not a floor
        assertFalse(SkyGeometry.isFloorShape(0.0, 0.5, 64, 63.9375));
    }

    @Test void rainOnColumnsCatchesPartialExposureAndKeepsCenteredAlcoveDry() {
        // Body centered in cell x=0 (width 0.65 -> [-0.325, 0.325]): roof covers [0, 1) -> [-0.5, 0.5) in shifted coords
        assertFalse(SkyGeometry.rainOnColumns(-0.325, -0.325, 0.325, 0.325, (x, z) -> x < -0.5 || x >= 0.5));
        // Body shifted so one side enters an open leaf gap (x >= 0.5)
        assertTrue(SkyGeometry.rainOnColumns(-0.05, -0.325, 0.60, 0.325, (x, z) -> x >= 0.5));
        // Tiny body right under a 1-block gap centered at (0, 0)
        assertTrue(SkyGeometry.rainOnColumns(-0.2, -0.2, 0.2, 0.2, (x, z) -> Math.abs(x) < 0.05 && Math.abs(z) < 0.05));
    }
}
