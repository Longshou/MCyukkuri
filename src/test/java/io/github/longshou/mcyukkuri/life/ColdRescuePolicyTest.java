package io.github.longshou.mcyukkuri.life;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class ColdRescuePolicyTest {
    @Test
    void parentAndKinStronglyRescueWhileStrangersDependOnKindness() {
        double parent = ColdRescuePolicy.weigh(0.9, 0.5, false, 0.2, 60f, 0, 8.0);
        double coldParent = ColdRescuePolicy.weigh(0.9, 0.1, false, 0.75, 60f, 0, 6.0);
        double kindStranger = ColdRescuePolicy.weigh(0.0, 0.9, false, 0.1, 60f, 0, 6.0);
        double coldStranger = ColdRescuePolicy.weigh(0.0, 0.1, false, 0.1, 60f, 0, 6.0);
        double friend = ColdRescuePolicy.weigh(0.3, 0.5, false, 0.1, 60f, 0, 6.0);

        assertTrue(parent > friend && friend > kindStranger && kindStranger > 0.0);
        assertTrue(coldParent > 0.0);
        assertTrue(coldStranger < 0.0);
        assertTrue(ColdRescuePolicy.desire(parent) > ColdRescuePolicy.desire(kindStranger));
        assertEquals(0.0, ColdRescuePolicy.desire(coldStranger), 1e-9);
    }

    @Test
    void ownColdHungerFearAndDistanceStopStrangersBeforeParents() {
        // Kind stranger rescues when warm and near, but refuses when chilled, starving, scared, or far.
        assertTrue(ColdRescuePolicy.willing(new ColdRescuePolicy.Input(0.0, 0.9, false, 0.2, 60f, 0, 6.0)));
        assertFalse(ColdRescuePolicy.willing(new ColdRescuePolicy.Input(0.0, 0.9, false, 0.70, 60f, 0, 6.0)));
        assertFalse(ColdRescuePolicy.willing(new ColdRescuePolicy.Input(0.0, 0.9, false, 0.1, 20f, 0, 6.0)));
        assertFalse(ColdRescuePolicy.willing(new ColdRescuePolicy.Input(0.0, 0.9, false, 0.1, 60f, 60, 6.0)));
        assertFalse(ColdRescuePolicy.willing(new ColdRescuePolicy.Input(0.0, 0.9, false, 0.1, 60f, 0, 22.0)));

        // Active call nudges a borderline stranger over the threshold, but never makes a cold stranger rescue.
        var uncalled = new ColdRescuePolicy.Input(0.0, 0.45, false, 0.1, 60f, 0, 6.0);
        var called = new ColdRescuePolicy.Input(0.0, 0.45, true, 0.1, 60f, 0, 6.0);
        assertFalse(ColdRescuePolicy.willing(uncalled));
        assertTrue(ColdRescuePolicy.willing(called));
        assertFalse(ColdRescuePolicy.willing(new ColdRescuePolicy.Input(0.0, 0.05, true, 0.1, 60f, 0, 3.0)));
    }

    @Test
    void safetyCeilingsBlockTooColdAndStarvingHelpersAndCallers() {
        assertFalse(ColdRescuePolicy.willing(new ColdRescuePolicy.Input(1.0, 1.0, true, 0.90, 100f, 0, 1.0)));
        assertFalse(ColdRescuePolicy.willing(new ColdRescuePolicy.Input(1.0, 1.0, true, 0.0, 9.0f, 0, 1.0)));
        assertTrue(ColdRescuePolicy.wantsToCall(new ColdRescuePolicy.Input(0.5, 0.5, false, 0.70, 60f, 0, 4.0)));
        assertFalse(ColdRescuePolicy.wantsToCall(new ColdRescuePolicy.Input(0.5, 0.5, false, 0.85, 60f, 0, 4.0)));
        assertTrue(ColdRescuePolicy.callerTooCold(0.85));
        assertFalse(ColdRescuePolicy.callerTooCold(0.84));
    }

    @Test
    void callableRefusalsGroupFamiliarityAndOwnerPriority() {
        assertTrue(ColdRescuePolicy.callableRefusal("stage"));
        assertTrue(ColdRescuePolicy.callableRefusal("too_big"));
        assertTrue(ColdRescuePolicy.callableRefusal("mouth_full"));
        assertTrue(ColdRescuePolicy.callableRefusal("pregnant"));
        assertTrue(ColdRescuePolicy.callableRefusal("occupied"));
        assertFalse(ColdRescuePolicy.callableRefusal(null));
        assertFalse(ColdRescuePolicy.callableRefusal("dead"));
        assertFalse(ColdRescuePolicy.callableRefusal("self"));
        assertFalse(ColdRescuePolicy.callableRefusal("level"));

        assertEquals(0.25, ColdRescuePolicy.bondScore(0.0, true), 1e-9);
        assertEquals(0.8, ColdRescuePolicy.bondScore(0.8, true), 1e-9);
        assertEquals(0.0, ColdRescuePolicy.bondScore(0.0, false), 1e-9);

        assertTrue(ColdRescuePolicy.helperRank(true, 20.0) < ColdRescuePolicy.helperRank(false, 2.0));
        assertTrue(ColdRescuePolicy.helperRank(false, 4.0) < ColdRescuePolicy.helperRank(false, 9.0));
    }
}
