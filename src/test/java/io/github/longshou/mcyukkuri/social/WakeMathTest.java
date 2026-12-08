package io.github.longshou.mcyukkuri.social;

import static io.github.longshou.mcyukkuri.social.WakeMath.Answer.*;
import static io.github.longshou.mcyukkuri.social.WakeMath.Style.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.social.WakeMath.Sleeper;
import io.github.longshou.mcyukkuri.social.WakeMath.Waker;
import org.junit.jupiter.api.Test;

class WakeMathTest {
    /** The three walkers of the museum lane scenes (friendliness, boldness, self-control as the scenes pin them; intelligence 55 and attachment 60). */
    private static Temperament walker(int friendliness, int boldness, int selfControl) { return new Temperament(55, friendliness, boldness, 60, selfControl); }

    private static Waker ordinary(Temperament t) { return new Waker(t, WakeMath.urgency(false, false), 0, 0, false, false); }

    @Test void aTimidSteadyWalkerNeverWakesTheSleeperHoweverLargeItIs() {
        var timid = walker(70, 15, 70);
        assertEquals(NONE, WakeMath.choose(ordinary(timid)));
        assertEquals(NONE, WakeMath.choose(new Waker(timid, .35, 1, 0, false, false)), "even a much larger timid body turns back");
        assertTrue(WakeMath.drive(new Waker(timid, .35, 1, 0, false, false)) < WakeMath.WAKE_AT);
    }

    @Test void aFriendlyBoldWalkerWakesGentlyAndASelfishImpatientOneRoughly() {
        assertEquals(GENTLE, WakeMath.choose(ordinary(walker(85, 70, 40))));
        assertEquals(ROUGH, WakeMath.choose(ordinary(walker(10, 85, 15))));
        assertTrue(WakeMath.roughness(ordinary(walker(85, 70, 40))) < WakeMath.ROUGH_AT);
        assertTrue(WakeMath.roughness(ordinary(walker(10, 85, 15))) > WakeMath.ROUGH_AT);
    }

    @Test void fearOfTheSleeperTurnsABoldWalkerBack() {
        var bold = walker(10, 85, 15);
        assertEquals(ROUGH, WakeMath.choose(new Waker(bold, .35, 0, 0, false, false)));
        assertEquals(NONE, WakeMath.choose(new Waker(new Temperament(55, 85, 40, 60, 40), .35, -.5, 70, false, false)));
        assertTrue(WakeMath.drive(new Waker(bold, .35, 0, 70, false, false)) < WakeMath.drive(new Waker(bold, .35, 0, 0, false, false)));
    }

    @Test void urgencyAndKinshipWidenTheWakeAndKinshipSoftensIt() {
        var steady = walker(85, 50, 60);
        assertTrue(WakeMath.drive(new Waker(steady, 1, 0, 0, false, false)) > WakeMath.drive(new Waker(steady, .35, 0, 0, false, false)));
        var rude = walker(50, 85, 35);
        var kin = new Waker(rude, .35, 0, 0, true, false);
        assertEquals(ROUGH, WakeMath.choose(ordinary(rude)));
        assertEquals(WakeMath.roughness(ordinary(rude)) - .30, WakeMath.roughness(kin), 1e-9);
        assertEquals(GENTLE, WakeMath.choose(kin), "a close tie wakes a sleeper softly even when the waker is rough by nature");
        assertTrue(WakeMath.urgency(true, false) > WakeMath.urgency(false, true));
        assertTrue(WakeMath.urgency(false, true) > WakeMath.urgency(false, false));
    }

    @Test void aYoungBodyNeverWakesAnElderRoughly() {
        assertEquals(GENTLE, WakeMath.choose(new Waker(walker(10, 85, 15), .35, 0, 0, false, true)));
        assertEquals(NONE, WakeMath.choose(new Waker(walker(70, 15, 70), .35, 0, 0, false, true)));
    }

    private static Sleeper sleeper(int friendliness, int boldness, int selfControl, double confidence, boolean exhausted) {
        return new Sleeper(walker(friendliness, boldness, selfControl), confidence, 0, 0, false, false, exhausted);
    }

    @Test void theMuseumSleepersAnswerAsTheirScenesNeed() {
        // the gentle scene: a meek, friendly sleeper (esteem 33 reads as confidence 0): dazed and sorry
        assertEquals(POLITE, WakeMath.answer(GENTLE, sleeper(85, 20, 70, 0, true)));
        // the rough scene: a timid sleeper is frightened out of its sleep
        assertEquals(STARTLED, WakeMath.answer(ROUGH, sleeper(85, 10, 70, 0, true)));
    }

    @Test void aRoughWakeIsAnsweredByTheSleepersOwnGroundAndNeverGentlyByAnyone() {
        assertEquals(GRUMPY, WakeMath.answer(ROUGH, sleeper(50, 55, 50, .45, false)));
        assertEquals(STAND_GROUND, WakeMath.answer(ROUGH, sleeper(15, 90, 40, 1, false)));
        assertEquals(STARTLED, WakeMath.answer(ROUGH, new Sleeper(walker(15, 90, 40), 1, 0, 0, false, true, false)), "a baby is frightened whatever its temper");
        assertEquals(STARTLED, WakeMath.answer(ROUGH, new Sleeper(walker(15, 50, 40), .45, 0, 70, false, false, false)), "so is a body afraid of the waker");
    }

    @Test void aGentleWakeIsAnsweredLazilyBySelfishTiredBodiesAndPolitelyByTheRest() {
        assertEquals(STAY_PUT, WakeMath.answer(GENTLE, sleeper(10, 50, 10, .3, true)), "self-centred and at zero energy: stays where it lies");
        assertEquals(GRUMPY, WakeMath.answer(GENTLE, sleeper(10, 50, 10, .3, false)), "self-centred but not exhausted: grumbles aside");
        assertEquals(POLITE, WakeMath.answer(GENTLE, new Sleeper(walker(10, 50, 10), .3, 0, 0, true, false, true)), "kin: sorry, never lazy");
        assertEquals(GRUMPY, WakeMath.answer(GENTLE, sleeper(60, 90, 50, 1, false)), "bold and sure: a little put out");
    }

    @Test void onlyTheFirstThreeAnswersGiveWay() {
        assertTrue(POLITE.yields() && STARTLED.yields() && GRUMPY.yields());
        assertFalse(STAY_PUT.yields() || STAND_GROUND.yields());
    }

    @Test void onlyARoughWakeCostsCloseness() {
        assertEquals(-2, WakeMath.closenessCost(ROUGH));
        assertEquals(0, WakeMath.closenessCost(GENTLE));
    }
}
