package io.github.longshou.mcyukkuri.predator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PreySightTest {
    @Test
    void gradesAreQuartersOfTheScore() {
        assertEquals(0, PreySight.gradeOf(0));
        assertEquals(0, PreySight.gradeOf(.24));
        assertEquals(1, PreySight.gradeOf(.25));
        assertEquals(2, PreySight.gradeOf(.5));
        assertEquals(3, PreySight.gradeOf(.75));
        assertEquals(3, PreySight.gradeOf(1.4));
    }

    @Test
    void scoresGrowWithTheirTraitsAndAge() {
        assertTrue(PreySight.huntScore(80, 50, true) > PreySight.huntScore(20, 50, true));
        assertTrue(PreySight.huntScore(50, 50, true) > PreySight.huntScore(50, 50, false));
        assertTrue(PreySight.hidingScore(80, 50, false) > PreySight.hidingScore(20, 50, false));
    }

    @Test
    void coveredDetectRangeRunsFourToSixteenBlocksByHunterGrade() {
        assertEquals(4, PreySight.detectRange(0, 0, false), 1e-9);
        assertEquals(16, PreySight.detectRange(3, 0, false), 1e-9);
        assertEquals(24, PreySight.detectRange(3, 0, true), 1e-9);
    }

    @Test
    void preyCraftShortensTheRangeAndMovementLengthensIt() {
        assertTrue(PreySight.detectRange(2, 3, false) < PreySight.detectRange(2, 0, false));
        assertEquals(.55, PreySight.detectRange(2, 3, false) / PreySight.detectRange(2, 0, false), 1e-9);
        assertTrue(PreySight.detectRange(2, 1, true) > PreySight.detectRange(2, 1, false));
    }

    @Test
    void openPreyIsAlwaysSeenAndCoveredPreyOnlyInsideItsRange() {
        assertTrue(PreySight.seen(59, false, false, 0, 3));
        assertFalse(PreySight.seen(30, true, false, 3, 0));
        assertTrue(PreySight.seen(16, true, false, 3, 0));
        assertFalse(PreySight.seen(16.1, true, false, 3, 0));
        assertFalse(PreySight.seen(9, true, false, 2, 3));
        assertTrue(PreySight.seen(9, true, true, 2, 3));
    }

    @Test
    void concealmentDeepensFromHalfToThreeHalvesOfBodyHeight() {
        assertEquals(0, PreySight.concealment(0, .5), 1e-9);
        assertEquals(0, PreySight.concealment(.4, 0), 1e-9);
        assertEquals(0, PreySight.concealment(.25, .5), 1e-9);      // exactly half the body: barely exposed
        assertEquals(.25, PreySight.concealment(.375, .5), 1e-9);   // three quarters
        assertEquals(.5, PreySight.concealment(.5, .5), 1e-9);      // as tall as the body
        assertEquals(1, PreySight.concealment(.75, .5), 1e-9);      // one and a half times
        assertEquals(1, PreySight.concealment(2, .5), 1e-9);
    }

    @Test
    void theSameGrassHidesSmallerBodiesMore() {
        double baby = .10, child = .30, adult = .53, deibu = .80;
        // Short grass swallows a baby and a child whole, leaves an adult's upper body out and barely covers a deibu.
        assertEquals(1, PreySight.concealment(.60, baby), 1e-9);
        assertEquals(1, PreySight.concealment(.60, child), 1e-9);
        assertTrue(PreySight.concealment(.60, adult) > .5 && PreySight.concealment(.60, adult) < 1);
        assertEquals(.25, PreySight.concealment(.60, deibu), 1e-9);
        // A fern hides the adult fully but leaves the deibu's head out; tall grass hides every body.
        assertEquals(1, PreySight.concealment(.85, adult), 1e-9);
        assertEquals(.5625, PreySight.concealment(.85, deibu), 1e-9);
        for (double height : new double[]{baby, child, adult, deibu})
            assertEquals(1, PreySight.concealment(1.6, height), 1e-9);
        assertTrue(PreySight.concealment(.60, child) > PreySight.concealment(.60, adult));
        assertTrue(PreySight.concealment(.60, adult) > PreySight.concealment(.60, deibu));
    }

    @Test
    void partialCoverLengthensDetectRangeAndFullCoverKeepsThePlainFormula() {
        assertEquals(Double.POSITIVE_INFINITY, PreySight.detectRange(1, 1, false, 0, 1));
        assertEquals(PreySight.detectRange(1, 1, false), PreySight.detectRange(1, 1, false, 1, 1), 1e-9);
        assertEquals(2.5 * PreySight.detectRange(1, 1, false), PreySight.detectRange(1, 1, false, .4, 1), 1e-9);
        double last = Double.POSITIVE_INFINITY;
        for (double cover = .05; cover <= 1.0001; cover += .05) {
            double range = PreySight.detectRange(1, 1, false, cover, 1);
            assertTrue(range <= last, "detect range grew at concealment " + cover);
            last = range;
        }
    }

    @Test
    void lighterCoverIsSeenFromFarther() {
        assertTrue(PreySight.seen(59, 0, 1, false, 0, 3));      // open prey: the caller bounds it by the hunt range
        assertTrue(PreySight.seen(8, .5, 1, false, 0, 0));      // base 4 / half cover = 8
        assertFalse(PreySight.seen(8.1, .5, 1, false, 0, 0));
        assertFalse(PreySight.seen(9, 1, 1, false, 2, 3));
        assertTrue(PreySight.seen(9, 1, 1, true, 2, 3));
    }

    @Test
    void marginCountsHowFarBelowFullCoverABodySits() {
        double baby = .10, child = .30, adult = .53, deibu = .80;
        assertEquals(1, PreySight.margin(0, adult), 1e-9);
        assertEquals(1, PreySight.margin(.60, deibu), 1e-9);          // partly covered: no margin
        assertEquals(1, PreySight.margin(.75, .5), 1e-9);             // exactly full cover
        assertEquals(.85 / adult / 1.5, PreySight.margin(.85, adult), 1e-9);
        assertTrue(PreySight.margin(.85, baby) > PreySight.margin(.85, child));
        assertTrue(PreySight.margin(.85, child) > PreySight.margin(.85, adult));
        assertEquals(PreySight.MAX_MARGIN, PreySight.margin(1.6, baby), 1e-9);
    }

    @Test
    void theSameFernShowsAnAdultFromAfarAndAHiddenBabyOnlyAtAStep() {
        // A hunter of grade 2 against prey of craft grade 2, still: a baby in a fern is made out from about a block, a child
        // from about four, the adult from well beyond six; moving stretches each by half.
        double baby = PreySight.detectRange(2, 2, false, 1, PreySight.margin(.85, .10));
        double child = PreySight.detectRange(2, 2, false, 1, PreySight.margin(.85, .30));
        double adult = PreySight.detectRange(2, 2, false, 1, PreySight.margin(.85, .53));
        assertTrue(baby < 1.5 && child < 5 && adult > 6, baby + " " + child + " " + adult);
        assertTrue(adult > 4 * baby);
        assertTrue(PreySight.seen(7, 1, PreySight.margin(.85, .53), false, 2, 2));
        assertFalse(PreySight.seen(2, 1, PreySight.margin(.85, .10), false, 2, 2));
        assertTrue(PreySight.seen(2, 1, PreySight.margin(.85, .10), true, 3, 0));
    }

    @Test
    void coverLetsAStruckPreySlipTheBlow() {
        assertEquals(0, PreySight.coverAvoidChance(0, false, 3, 3), 1e-9);
        assertEquals(.22, PreySight.coverAvoidChance(.4, false, 1, 1), 1e-9);
        assertEquals(.10, PreySight.coverAvoidChance(.4, true, 1, 1), 1e-9);
        assertEquals(.01, PreySight.coverAvoidChance(.2, true, 3, 0), 1e-9);   // floor: a sliver of the cover remains
        assertEquals(.75, PreySight.coverAvoidChance(1, false, 0, 3), 1e-9);   // ceiling
    }

    @Test
    void coverAvoidanceDeepensWithCoverAndCraftAndFallsWithTheHuntersSkill() {
        double last = 0;
        for (double cover = .05; cover <= 1.0001; cover += .05) {
            double chance = PreySight.coverAvoidChance(cover, false, 1, 1);
            assertTrue(chance >= last, "avoidance shrank at concealment " + cover);
            last = chance;
        }
        assertTrue(PreySight.coverAvoidChance(.5, false, 1, 1) > PreySight.coverAvoidChance(.5, true, 1, 1));
        assertTrue(PreySight.coverAvoidChance(.5, false, 1, 3) > PreySight.coverAvoidChance(.5, false, 1, 0));
        assertTrue(PreySight.coverAvoidChance(.5, false, 3, 0) < PreySight.coverAvoidChance(.5, false, 0, 0));
        assertTrue(PreySight.coverAvoidChance(.5, false, 0, 0) <= .75);
    }
}
