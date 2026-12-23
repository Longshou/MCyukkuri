package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class DoorwayClearanceTest {
    private static final double ADULT_FOOT = 0.395;
    private static final double HALF = 0.375;
    private static final double CLEAR = ADULT_FOOT + DoorwayThroat.CLEAR_BUFFER;

    /** A mere notch: the floor is wide from the first cell behind the entrance. */
    private static DoorwayThroat notch(double cx, double cz, int fx, int fz) { return new DoorwayThroat(cx, cz, fx, fz, 1); }

    private static boolean blocks(DoorwayThroat throat, double x, double z, double clearance) {
        return throat.blocks(x - HALF, z - HALF, x + HALF, z + HALF, clearance);
    }

    private static double remaining(DoorwayThroat throat, int px, int pz, double x, double z, double clear) {
        return throat.remaining(px, pz, x - HALF, z - HALF, x + HALF, z + HALF, clear);
    }

    @Test void corpseOnSouthThresholdBlocksAndClearsEast() {
        var south = notch(-931.5, 305.5, 0, 1);
        double x = -931.58, z = 307.23;
        assertTrue(blocks(south, x, z, ADULT_FOOT));

        double east = remaining(south, 1, 0, x, z, CLEAR);
        assertTrue(east > 0.8 && east < 1.3, "expected ~1 block east push, got " + east);
        assertFalse(blocks(south, x + east + 0.01, z, ADULT_FOOT));
        assertEquals(0.0, remaining(south, 1, 0, x + east + 0.01, z, CLEAR));
    }

    @Test void corpsePushedInFromOutsideEndsWhereItCanBeWalkedRound() {
        // It lies in the notch and in the covered cell behind it: both shut the way.
        var south = notch(-931.5, 306.5, 0, 1);
        for (double z : new double[] {306.02, 305.2, 306.9}) {
            assertTrue(blocks(south, -931.5, z, ADULT_FOOT));
            double in = remaining(south, 0, -1, -931.5, z, CLEAR);
            double end = z - in - 0.01;
            assertFalse(blocks(south, -931.5, end, CLEAR));
            // The middle of the first wide cell is free for a body turning aside there.
            assertTrue(end + HALF + ADULT_FOOT < 305.5, "still over the first cell at " + end);
        }
        // Lying deeper in it shuts nothing.
        assertFalse(blocks(south, -931.5, 304.2, ADULT_FOOT));
    }

    @Test void aDugPassageIsClearOnlyBehindItsLastNarrowCell() {
        var notch = notch(0.5, 0.5, 0, 1);
        var dug = new DoorwayThroat(0.5, 0.5, 0, 1, 3);
        assertFalse(blocks(notch, 0.5, -1.7, ADULT_FOOT));
        assertTrue(blocks(dug, 0.5, -1.7, ADULT_FOOT));
        assertEquals(2.0, remaining(dug, 0, -1, 0.5, 0.2, CLEAR) - remaining(notch, 0, -1, 0.5, 0.2, CLEAR), 1e-9);
    }

    @Test void sideSelectionPushesAwayFromTheActor() {
        // SOUTH facing: clockwise is WEST (-1, 0). Mother west of remains (-933.5 < -931.58) -> push EAST (ccw, preferClockwise=false).
        var south = notch(-931.5, 305.5, 0, 1);
        assertFalse(south.preferClockwise(-931.58, 307.23, -933.5, 307.4));
        // Mother east of remains (-929.5 > -931.58) -> push WEST (cw, preferClockwise=true).
        assertTrue(south.preferClockwise(-931.58, 307.23, -929.5, 307.4));
    }

    @Test void cornerGapUsesChebyshevMatchingDetour() {
        // Box at uMin=2.30, vMin=0.30 from south throat end (2.0, 0): du=0.30, dv=0.30.
        // Euclidean hypot(0.30, 0.30) = 0.424 > 0.395, but Detour.Box.gap (Chebyshev max=0.30) < 0.395 -> still blocks!
        var south = notch(0.5, 0.5, 0, 1);
        assertTrue(south.blocks(-0.55, 2.80, 0.20, 3.55, ADULT_FOOT));
        // Once pushed so max(du, dv) >= 0.395 (e.g. uMin=2.40 -> du=0.40 >= 0.395), it clears.
        assertFalse(south.blocks(-0.55, 2.90, 0.20, 3.65, ADULT_FOOT));
    }

    @Test void rotatedBurrowFacingsProjectSymmetrically() {
        int[][] facings = {{0, -1}, {0, 1}, {1, 0}, {-1, 0}};
        for (int[] f : facings) {
            int fx = f[0], fz = f[1];
            var throat = notch(0.5, 0.5, fx, fz);
            double x = 0.5 + fx * 1.5, z = 0.5 + fz * 1.5;
            assertTrue(blocks(throat, x, z, ADULT_FOOT));
            double out = remaining(throat, fx, fz, x, z, CLEAR);
            assertFalse(blocks(throat, x + fx * (out + 0.01), z + fz * (out + 0.01), ADULT_FOOT));
            double in = remaining(throat, -fx, -fz, x, z, CLEAR);
            assertEquals(2.0 + 1.0 + 2 * CLEAR + 2 * HALF, in + out, 1e-9);
            assertFalse(blocks(throat, x - fx * (in + 0.01), z - fz * (in + 0.01), ADULT_FOOT));
        }
    }
}
