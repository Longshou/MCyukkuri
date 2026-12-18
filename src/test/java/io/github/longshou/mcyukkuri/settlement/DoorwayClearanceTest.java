package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class DoorwayClearanceTest {
    private static final double ADULT_FOOT = 0.395;
    private static final double HALF = 0.375;

    @Test void corpseOnSouthThresholdBlocksAndClearsEast() {
        double cx = -931.5, cz = 305.5;
        int fx = 0, fz = 1; // SOUTH
        double x = -931.58, z = 307.23;
        assertTrue(DoorwayThroat.blocks(cx, cz, fx, fz, x - HALF, z - HALF, x + HALF, z + HALF, ADULT_FOOT));

        double clear = ADULT_FOOT + DoorwayThroat.CLEAR_BUFFER;
        double east = DoorwayThroat.remaining(cx, cz, fx, fz, 1, 0, x - HALF, z - HALF, x + HALF, z + HALF, clear);
        assertTrue(east > 0.8 && east < 1.3, "expected ~1 block east push, got " + east);

        double pushedX = x + east + 0.01;
        assertFalse(DoorwayThroat.blocks(cx, cz, fx, fz, pushedX - HALF, z - HALF, pushedX + HALF, z + HALF, ADULT_FOOT));
        assertEquals(0.0, DoorwayThroat.remaining(cx, cz, fx, fz, 1, 0, pushedX - HALF, z - HALF, pushedX + HALF, z + HALF, clear));
    }

    @Test void inwardPushIsAlwaysRejected() {
        assertEquals(Double.POSITIVE_INFINITY,
                DoorwayThroat.remaining(10.5, 20.5, 0, 1, 0, -1, 10.1, 21.1, 10.9, 21.9, 0.55));
        assertEquals(Double.POSITIVE_INFINITY,
                DoorwayThroat.remaining(10.5, 20.5, 1, 0, -1, 0, 11.1, 20.1, 11.9, 20.9, 0.55));
    }

    @Test void notchAndThresholdOrderAndSideSelection() {
        double cx = -931.5, cz = 305.5;
        // Inside 1-wide notch (u=1.0 < 1.35) vs open threshold (u=1.73 >= 1.35)
        assertTrue(DoorwayThroat.along(cx, cz, 0, 1, -931.5, 306.5) < 1.35);
        assertTrue(DoorwayThroat.along(cx, cz, 0, 1, -931.58, 307.23) >= 1.35);
        // SOUTH facing: clockwise is WEST (-1, 0). Mother west of remains (-933.5 < -931.58) -> push EAST (ccw, preferClockwise=false).
        assertFalse(DoorwayThroat.preferClockwise(0, 1, -931.58, 307.23, -933.5, 307.4));
        // Mother east of remains (-929.5 > -931.58) -> push WEST (cw, preferClockwise=true).
        assertTrue(DoorwayThroat.preferClockwise(0, 1, -931.58, 307.23, -929.5, 307.4));
    }

    @Test void cornerGapUsesChebyshevMatchingDetour() {
        // Box at uMin=2.30, vMin=0.30 from south throat end (2.0, 0): du=0.30, dv=0.30.
        // Euclidean hypot(0.30, 0.30) = 0.424 > 0.395, but Detour.Box.gap (Chebyshev max=0.30) < 0.395 -> still blocks!
        assertTrue(DoorwayThroat.blocks(0.5, 0.5, 0, 1, -0.55, 2.80, 0.20, 3.55, ADULT_FOOT));
        // Once pushed so max(du, dv) >= 0.395 (e.g. uMin=2.40 -> du=0.40 >= 0.395), it clears.
        assertFalse(DoorwayThroat.blocks(0.5, 0.5, 0, 1, -0.55, 2.90, 0.20, 3.65, ADULT_FOOT));
    }

    @Test void rotatedBurrowFacingsProjectSymmetrically() {
        int[][] facings = {{0, -1}, {0, 1}, {1, 0}, {-1, 0}};
        for (int[] f : facings) {
            int fx = f[0], fz = f[1];
            double x = 0.5 + fx * 1.5, z = 0.5 + fz * 1.5;
            assertTrue(DoorwayThroat.blocks(0.5, 0.5, fx, fz, x - HALF, z - HALF, x + HALF, z + HALF, ADULT_FOOT));
            double clear = ADULT_FOOT + DoorwayThroat.CLEAR_BUFFER;
            double out = DoorwayThroat.remaining(0.5, 0.5, fx, fz, fx, fz, x - HALF, z - HALF, x + HALF, z + HALF, clear);
            double endX = x + fx * (out + 0.01), endZ = z + fz * (out + 0.01);
            assertFalse(DoorwayThroat.blocks(0.5, 0.5, fx, fz, endX - HALF, endZ - HALF, endX + HALF, endZ + HALF, ADULT_FOOT));
        }
    }
}
