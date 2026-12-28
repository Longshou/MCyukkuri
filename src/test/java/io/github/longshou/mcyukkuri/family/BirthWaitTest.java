package io.github.longshou.mcyukkuri.family;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

/** The wait at a birth ring shows each relative's own feeling: eager, fretting or worried by character, tie and youth. */
class BirthWaitTest {
    @Test void timidTenderMateWorriesAndImpulsiveAttachedFrets() {
        assertEquals("concerned", BirthAttendance.Rules.waiting(new Temperament(50, 80, 15, 80, 60), true, false, .9));
        assertEquals("anxious", BirthAttendance.Rules.waiting(new Temperament(50, 50, 50, 80, 15), true, false, .8));
    }

    @Test void boldPatientFriendlyBodyLooksForwardAndYouthTipsAnAverageOneToo() {
        assertEquals("eager", BirthAttendance.Rules.waiting(new Temperament(60, 75, 85, 40, 80), false, false, .5));
        var average = new Temperament(50, 50, 50, 50, 50);
        assertEquals("anxious", BirthAttendance.Rules.waiting(average, false, false, .7));
        assertEquals("eager", BirthAttendance.Rules.waiting(average, false, true, .7));
    }

    @Test void parentsUnderRipeFruitLookForwardEachInItsOwnWay() {
        assertEquals("eager", BirthAttendance.Rules.forward(new Temperament(50, 50, 50, 50, 50)));
        assertEquals("moved", BirthAttendance.Rules.forward(new Temperament(50, 85, 40, 85, 60)));
        assertEquals("proud", BirthAttendance.Rules.forward(new Temperament(50, 40, 85, 40, 40)));
        assertEquals("anxious", BirthAttendance.Rules.forward(new Temperament(50, 45, 15, 50, 20)));
    }
}
