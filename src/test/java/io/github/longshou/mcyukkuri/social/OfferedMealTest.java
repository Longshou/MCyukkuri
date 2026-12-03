package io.github.longshou.mcyukkuri.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Whether a child can eat the body its parent gave it: the instinct for life guarantees that nobody starves beside the gift. */
class OfferedMealTest {
    private static double score(float nutrition, float health, double patient, double selfish, double attached, double timid, int affinity) {
        return CannibalDrive.acceptScore(CannibalDrive.needUrgency(nutrition, health), CannibalDrive.instinctFloor(health),
                patient, selfish, attached, timid, affinity);
    }

    @Test
    void theInstinctFloorRisesAsHealthFallsUnder35Percent() {
        assertEquals(0, CannibalDrive.instinctFloor(.5f), 1e-4);
        assertEquals(0, CannibalDrive.instinctFloor(.35f), 1e-4);
        assertEquals(22.5, CannibalDrive.instinctFloor(.225f), 1e-4);
        assertEquals(45, CannibalDrive.instinctFloor(.1f), 1e-4);
        assertEquals(45, CannibalDrive.instinctFloor(0), 1e-4);
    }

    @Test
    void aClingingTimidChildRefusesWhileItIsNotYetDesperate() {
        assertTrue(score(2, .5f, .1, 0, 1, 1, 100) < CannibalDrive.ACCEPT_AT);
        assertTrue(score(0, .35f, .1, 0, 1, 1, 100) < CannibalDrive.ACCEPT_AT);
    }

    @Test
    void theMostClingingChildEatsBeforeItStarves() {
        // Worst case: attachment and timidity at their ceiling, no composure, no selfishness, full fondness for the giver.
        assertTrue(score(0, .15f, 0, 0, 1, 1, 100) >= CannibalDrive.ACCEPT_AT);
        assertTrue(score(0, .1f, 0, 0, 1, 1, 100) >= CannibalDrive.ACCEPT_AT);
    }

    @Test
    void aSelfishOrComposedHungryChildEatsAtOnce() {
        assertTrue(score(1, .5f, 0, 1, 0, 0, 0) >= CannibalDrive.ACCEPT_AT + 20);
        assertTrue(score(1, .5f, 1, 0, .3, .2, 50) >= CannibalDrive.ACCEPT_AT);
    }

    @Test
    void theBitePauseAndTheRefusalHoldAreContinuousAndBounded() {
        assertEquals(5, CannibalDrive.biteHesitation(120));
        assertEquals(40, CannibalDrive.biteHesitation(20));
        assertEquals(20, CannibalDrive.biteHesitation(50));
        assertEquals(240, CannibalDrive.refuseHold(1, 0));
        assertEquals(140, CannibalDrive.refuseHold(1, 1));
        assertEquals(140, CannibalDrive.refuseHold(0, 0));
    }

    @Test
    void parentAskPacingAndBorderlineWaverAreReachableInsideSelfOfferGate() {
        var resolute = new Temperament(50, 95, 85, 90, 50);
        assertTrue(resolute.is(Temperament.Gate.SELF_OFFER));
        assertEquals(60, CannibalDrive.offerAskTicks(resolute));
        assertEquals(0.0, CannibalDrive.offerWaverChance(resolute), 1e-6);

        var moderate = new Temperament(50, 95, 60, 90, 50);
        assertTrue(moderate.is(Temperament.Gate.SELF_OFFER));
        assertEquals(77, CannibalDrive.offerAskTicks(moderate));
        assertEquals(0.0833, CannibalDrive.offerWaverChance(moderate), 1e-3);

        var edge = new Temperament(50, 65, 36, 54, 50);
        assertTrue(edge.is(Temperament.Gate.SELF_OFFER));
        assertEquals(97, CannibalDrive.offerAskTicks(edge));
        assertTrue(CannibalDrive.offerWaverChance(edge) > 0.22 && CannibalDrive.offerWaverChance(edge) < 0.24);
    }
}
