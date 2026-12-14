package io.github.longshou.mcyukkuri.life;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RaidCrewTest {
    @Test
    void aStalledCarrierCannotHoldTheWaitingCrewPastTheRaidDeadline() {
        // A scout whose raid still reads live but stopped ticking no longer keeps the crew waiting once the 600-tick deadline passes.
        assertFalse(RaidCrew.watchOver(true, 599, 600));
        assertTrue(RaidCrew.watchOver(true, 600, 600));
        assertTrue(RaidCrew.watchOver(true, 900, 600));
        // A scout whose raid really ended releases the crew at once.
        assertTrue(RaidCrew.watchOver(false, 10, 600));
    }

    @Test
    void theDefenderCountIsBoundedByWhatTheRaiderCanCount() {
        // A raider that counts to two cannot distinguish three defenders from its two allies (itself and one crewmate).
        assertFalse(RaidCrew.outmatched(false, 3, 1, 2));
        assertFalse(RaidCrew.outmatched(false, 4, 1, 2));
        // The same raider does yield when two defenders face it alone, or three face it plus one crewmate with a count of three.
        assertTrue(RaidCrew.outmatched(false, 2, 0, 2));
        assertTrue(RaidCrew.outmatched(false, 3, 1, 3));
        // A raider that counts only to one cannot tell two defenders from one ally.
        assertFalse(RaidCrew.outmatched(false, 2, 0, 1));
        // A clearly bigger keeper puff still wins regardless of counting.
        assertTrue(RaidCrew.outmatched(true, 0, 3, 1));
    }
}
