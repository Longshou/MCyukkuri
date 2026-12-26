package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.family.KinStand.Choice;
import io.github.longshou.mcyukkuri.family.KinStand.Inputs;
import org.junit.jupiter.api.Test;
import static io.github.longshou.mcyukkuri.family.KinStand.*;
import static org.junit.jupiter.api.Assertions.*;

class KinStandTest {
    private static Inputs in(double bold, double closeness, boolean expecting, double grown, double fear) {
        return new Inputs(bold, .6, closeness, expecting, .1, grown, 1, fear, 0, 0, 0);
    }

    private static Inputs ownerIn(double bold, double closeness, double fear, double ownerTie) {
        return new Inputs(bold, .6, closeness, false, .1, 1, 1, fear, 0, ownerTie, 0);
    }

    @Test void theBoldRamTheAttachedStepBetweenTheTimidBegOrRun() {
        assertEquals(Choice.RAM, decide(in(.95, .65, false, 1, .1)));
        assertTrue(decide(in(.55, .65, false, 1, .1)).defies());
        assertEquals(Choice.SHIELD, decide(in(.45, .9, false, 1, .1)));
        assertEquals(Choice.PLEAD, decide(in(.10, .8, false, 1, .1)));
        assertEquals(Choice.FLEE, decide(in(.10, .3, false, 1, .1)));
        assertEquals(Choice.FLEE, decide(in(.50, .05, false, 1, .2)));
    }

    /** One that carries young is worth more: whoever wavered stands. */
    @Test void anExpectingMotherIsStoodUpForSooner() {
        assertTrue(decide(in(.35, .5, true, 1, .1)).stands());
        assertTrue(in(.5, .6, true, 1, 0).worth() > in(.5, .6, false, 1, 0).worth() + .2);
        int plain = 0, expecting = 0;
        for (double bold = 0; bold <= 1; bold += .1) for (double close = 0; close <= 1; close += .1) {
            if (decide(in(bold, close, false, 1, .2)).stands()) plain++;
            if (decide(in(bold, close, true, 1, .2)).stands()) expecting++;
        }
        assertTrue(expecting > plain + 5, expecting + " against " + plain);
    }

    /** Each blow it sees teaches it more fear, and a half-grown one has less to stand with. */
    @Test void fearAndYouthTakeTheNerve() {
        assertTrue(in(.8, .6, false, 1, .7).nerve() < in(.8, .6, false, 1, 0).nerve());
        assertNotEquals(Choice.RAM, decide(in(.7, .6, false, .6, .1)));
        assertEquals(Choice.FLEE, decide(in(.3, .35, false, .6, .7)));
    }

    /** Who ran comes back once the person is off: the dearer and the longer, the nearer they may still be. */
    @Test void whoRanDaresToReturnSoonerTheDearerTheOneItLeft() {
        assertTrue(dares(.9, .3, 0) < dares(.3, .3, 0));
        assertTrue(dares(.9, .3, 1) < dares(.9, .3, 0));
        assertTrue(dares(1, 1, 1) >= 2.5 && dares(0, 0, 0) <= 9);
        assertTrue(returnWant(.8, true) > returnWant(.8, false));
    }

    /** Own owner bond weighs strongly toward pleading and suppresses ramming; only an almost-unbonded bold pet still rams. */
    @Test void ownerBondWeighsTowardPleadingAndSeldomRams() {
        assertEquals(Choice.RAM, decide(in(.9, .8, false, 1, .1)));
        assertEquals(Choice.PLEAD, decide(ownerIn(.6, .9, .2, .7)));
        assertNotEquals(Choice.RAM, decide(ownerIn(.95, .9, .1, .6)));
        assertEquals(Choice.RAM, decide(ownerIn(.95, .8, 0, .05)));
        assertEquals(Choice.PLEAD, decide(ownerIn(.2, .8, .5, .7)));
    }

    /** An unperceived person may have walked on: the distance loosens with age while a perceived one stays exact. */
    @Test void anUnperceivedPersonLoosensDaresWithAge() {
        double attached = dares(.8, .4, 0), cool = dares(.2, .2, 0);
        assertEquals(2.0, effectiveDistance(2.0, true, 600), 1e-9);
        assertEquals(2.0, effectiveDistance(2.0, false, 0), 1e-9);
        assertEquals(2.0 + 300 * UNSEEN_DRIFT_PER_TICK, effectiveDistance(2.0, false, 300), 1e-9);
        assertEquals(2.0, effectiveDistance(2.0, false, -50), 1e-9);
        assertTrue(effectiveDistance(1.5, false, 400) > attached);
        assertTrue(effectiveDistance(1.5, false, 400) < cool);
        assertTrue(effectiveDistance(1.5, false, 500) > cool);
    }
}
