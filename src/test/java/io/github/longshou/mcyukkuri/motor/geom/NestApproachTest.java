package io.github.longshou.mcyukkuri.motor.geom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The narrow sleeper exemption: only a same-nest sleeper, inside the bed, on the final approach to the walker's own spot. */
class NestApproachTest {
    /** A large pet nest's level floor (2x2, half 14.6/16, corner 5.5/16 + 2.5/16 press). */
    private static final FloorShape BED = new FloorShape.RoundedRect(14.6 / 16, 5.5 / 16 + 2.5 / 16);

    @Test void ownSpotApproachInsideTheBedIgnoresASleepingNestMate() {
        assertTrue(NestApproach.passesSleepingMate(true, true, BED, .6, .5, 0));
        assertTrue(NestApproach.passesSleepingMate(true, true, BED, 1.0, 0, NestApproach.SPOT_REACH));
    }

    @Test void anotherWalkByANestMemberKeepsTheSleeperSolid() {
        assertFalse(NestApproach.passesSleepingMate(true, true, BED, .6, .5, NestApproach.SPOT_REACH + .01));
        assertFalse(NestApproach.passesSleepingMate(false, true, BED, .6, .5, 0));
        assertFalse(NestApproach.passesSleepingMate(true, false, BED, .6, .5, 0));
    }

    @Test void anApproachFromOutsideTheNestFootprintKeepsTheSleeperSolid() {
        assertFalse(NestApproach.passesSleepingMate(true, true, BED, 1.3, 0, 0));
        assertFalse(NestApproach.passesSleepingMate(true, true, null, 0, 0, 0));
    }

    @Test void doorstepHoldsOnTheLowLipAndReleasesOnceClearOfTheShell() {
        double opening = .70, outer = 1.0, reach = 1.0, halfWidth = .40, passFoot = .40, arrival = .02;
        double standDepth = outer + halfWidth + .05; // 1.45
        double room = opening - passFoot - arrival;  // 0.28

        assertTrue(NestApproach.onDoorstep(0.0, 0.90, opening, outer, reach, passFoot, halfWidth, arrival));
        assertTrue(NestApproach.onDoorstep(room, 1.39, opening, outer, reach, passFoot, halfWidth, arrival));

        assertFalse(NestApproach.onDoorstep(0.0, 1.40, opening, outer, reach, passFoot, halfWidth, arrival));
        assertFalse(NestApproach.onDoorstep(room + .025, 1.425, opening, outer, reach, passFoot, halfWidth, arrival));
        assertFalse(NestApproach.onDoorstep(room + .025, standDepth, opening, outer, reach, passFoot, halfWidth, arrival));
        assertFalse(NestApproach.onDoorstep(0.0, standDepth + .015, opening, outer, reach, passFoot, halfWidth, arrival));
    }

    @Test void doorstepNeverOverlapsStandArrivalZoneEvenWhenReachExceedsOuter() {
        double opening = .60, outer = .50, reach = .65, halfWidth = .35, passFoot = .35, arrival = .02;
        double standDepth = outer + halfWidth + .05; // 0.90
        assertTrue(NestApproach.onDoorstep(0.0, standDepth - arrival - .001, opening, outer, reach, passFoot, halfWidth, arrival));
        assertFalse(NestApproach.onDoorstep(0.0, standDepth - arrival, opening, outer, reach, passFoot, halfWidth, arrival));
        assertFalse(NestApproach.onDoorstep(0.0, standDepth, opening, outer, reach, passFoot, halfWidth, arrival));
    }

    @Test void doorstepRejectsPositionsOutsideOpeningWidthOrBehindCentre() {
        double opening = .70, outer = 1.0, reach = 1.0, halfWidth = .40, passFoot = .40, arrival = .02;
        assertFalse(NestApproach.onDoorstep(0.0, 0.0, opening, outer, reach, passFoot, halfWidth, arrival));
        assertFalse(NestApproach.onDoorstep(0.0, -0.2, opening, outer, reach, passFoot, halfWidth, arrival));
        assertFalse(NestApproach.onDoorstep(0.35, 1.1, opening, outer, reach, passFoot, halfWidth, arrival));
    }
}
