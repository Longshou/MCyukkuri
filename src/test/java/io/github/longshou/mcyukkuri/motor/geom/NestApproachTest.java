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
}
