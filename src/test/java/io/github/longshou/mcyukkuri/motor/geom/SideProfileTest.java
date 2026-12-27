package io.github.longshou.mcyukkuri.motor.geom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Two bodies side by side meet where their side reaches, added at the same height and depth, are widest. */
class SideProfileTest {
    private static final double UNIT = 1 / 16.0;

    /** A body of the given half width over four unit cells of height and depth, depths from -2. */
    private static SideProfile box(double half) {
        var reach = new double[4][4];
        for (var row : reach) java.util.Arrays.fill(row, half);
        return new SideProfile(1, -2, reach);
    }

    @Test void plainBodiesMeetAtTheirTwoHalfWidths() {
        assertEquals((6 + 7) * UNIT, SideProfile.touching(box(6), UNIT, box(7), UNIT, 0, 0), 1e-9);
    }

    @Test void aBowOnlyAtTheBackBlocksBesideAnotherBowButPassesWhenOneStandsBack() {
        var reach = new double[4][4];
        for (var row : reach) { java.util.Arrays.fill(row, 6); row[3] = 9; }   // the bow sticks out at the back cell
        var bowed = new SideProfile(1, -2, reach);
        assertEquals(18 * UNIT, SideProfile.touching(bowed, UNIT, bowed, UNIT, 0, 0), 1e-9);
        // one unit back, the second's bow sits behind the first's: body meets bow (6 + 9)
        assertEquals(15 * UNIT, SideProfile.touching(bowed, UNIT, bowed, UNIT, 0, UNIT), 1e-9);
        var stand = SideProfile.closest(bowed, UNIT, bowed, UNIT, 0, new double[] {-UNIT, 0, UNIT});
        assertEquals(15 * UNIT, stand.across(), 1e-9);
        assertEquals(UNIT, Math.abs(stand.behind()), 1e-9);
    }

    @Test void aShortBodyFitsUnderAHighBrim() {
        var reach = new double[4][4];
        reach[0] = new double[] {5, 5, 5, 5}; reach[3] = new double[] {10, 10, 10, 10};   // a brim at the top, nothing between
        var hatted = new SideProfile(1, -2, reach);
        var small = new SideProfile(1, -2, new double[][] {{4, 4, 4, 4}, {4, 4, 4, 4}});
        assertEquals(9 * UNIT, SideProfile.touching(hatted, UNIT, small, UNIT, 0, 0), 1e-9);
        // raised two units, the small one's top reaches the brim
        assertEquals(14 * UNIT, SideProfile.touching(hatted, UNIT, small, UNIT, 2 * UNIT, 0), 1e-9);
    }

    @Test void aSmallerScaleShrinksItsReach() {
        assertEquals((6 + 3) * UNIT, SideProfile.touching(box(6), UNIT, box(6), UNIT / 2, 0, 0), 1e-9);
    }

    @Test void fineHeightCellsSeparateThinBrimsOnAStep() {
        var hatted = new SideProfile(.25, 1, -1, new double[][] {{5, 5}, {6, 6}, {6, 6}, {12, 12}});
        assertEquals(24 * UNIT, SideProfile.touching(hatted, UNIT, hatted, UNIT, 0, .5 * UNIT), 1e-9);
        assertEquals(18 * UNIT, SideProfile.touching(hatted, UNIT, hatted, UNIT, .25 * UNIT, .5 * UNIT), 1e-9);
    }

    private static double press(String a, double scaleA, String b, double scaleB) {
        return SideProfile.press(new SideProfile.Body(a, scaleA * UNIT, 0), new SideProfile.Body(b, scaleB * UNIT, 0), 0) / UNIT;
    }

    @Test void twoThatPushEachOtherStandWhereTheirHairAndHatsMeetNotTheirBareFaces() {
        // Two bare faces meet at 12.7 units; hair and hats used to go up to 7 units into each other there.
        double plain = press("reimu", 1, "reimu", 1);
        assertTrue(plain > 13 && plain < 14.5, "reimu " + plain);
        for (String other : new String[]{"marisa", "chen", "patchouli", "remilia", "alice"}) {
            double there = press("reimu", 1, other, 1);
            assertTrue(there > 12.7 && there < 17, other + " " + there);
            assertEquals(there, press(other, 1, "reimu", 1), .6, other + " from its own side");
        }
        assertTrue(press("reimu_deibu", 1.5, "reimu", 1) > plain, "a big one keeps the other farther off");
        assertTrue(press("marisa_tsumuri", 1, "marisa_tsumuri", 1) > plain, "a hard shell does too");
    }

    @Test void aRiseRequiresOverlappingPosedCellsAndNonPenetratingSeparation() {
        var body = box(6);
        assertNull(SideProfile.contact(body, UNIT, body, UNIT, 4 * UNIT, 0));
        var contact = SideProfile.contact(body, UNIT, body, UNIT, 3 * UNIT, 0);
        assertEquals(3.5 * UNIT, contact.height(), 1e-9);
        assertTrue(contact.within(12 * UNIT));
        assertFalse(contact.within(12 * UNIT - .01));
        assertFalse(contact.within(12 * UNIT + .01));
    }

    @Test void separatedDepthBandsCannotWinAsTheClosestSideContact() {
        var narrow = box(6);
        var stand = SideProfile.closest(narrow, UNIT, narrow, UNIT, 0, new double[]{1, 0});
        assertEquals(12 * UNIT, stand.across());
        assertEquals(0, stand.behind());
        assertNull(SideProfile.closest(narrow, UNIT, narrow, UNIT, 0, new double[]{1}));
    }

    /** A tiny cheek meets the grown one a little under its fullest line: half a pixel is left to that. */
    @Test void cheeksOfAnyTwoSizesMeetAtOnePointBesideTheFeet() {
        double adults = SideProfile.nuzzle(body("reimu", UNIT, 0), body("marisa", UNIT, 0), 0).across();
        for (double small : new double[]{.2, .45, .8}) {
            assertEquals(adults * (1 + small) / 2, SideProfile.nuzzle(body("reimu", UNIT, 0), body("marisa", UNIT * small, 0), 0).across(), .5 * UNIT);
            assertEquals(adults * (1 + small) / 2, SideProfile.nuzzle(body("reimu", UNIT * small, 0), body("marisa", UNIT, 0), 0).across(), .5 * UNIT);
        }
        assertNull(SideProfile.nuzzle(body("reimu", UNIT, 0), body("marisa", UNIT, 0), 1));
    }

    /** A belly keeps the other as far off as it reaches, more the bigger it is, and ends where the ordinary body does. */
    @Test void aBellyStandsBetweenTwoCheeks() {
        double last = SideProfile.nuzzle(body("reimu", UNIT, 0), body("marisa", UNIT, 0), 0).across();
        for (float belly : new float[]{.25f, .5f, 1}) {
            double across = SideProfile.nuzzle(body("reimu", UNIT, belly), body("marisa", UNIT, 0), 0).across();
            assertTrue(across > last && across < last + 5 * UNIT, belly + ": " + across + " after " + last);
            last = across;
        }
    }

    private static SideProfile.Body body(String model, double scale, float belly) { return new SideProfile.Body(model, scale, belly); }
}
