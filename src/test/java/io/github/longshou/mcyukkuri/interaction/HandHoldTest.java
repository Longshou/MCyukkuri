package io.github.longshou.mcyukkuri.interaction;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class HandHoldTest {
    private static final double REACH = 3.0;
    private static final double VOICE = 16.0;
    private static final double INF = Double.POSITIVE_INFINITY;

    @Test void endingCommandOrHoldAlwaysPrecedesShoutOrGreeting() {
        assertEquals(HandClickRules.EmptyUse.END, HandClickRules.emptyUse(false, true, true, true, false, 6.0, INF, REACH, VOICE));
        assertEquals(HandClickRules.EmptyUse.END, HandClickRules.emptyUse(true, false, true, true, true, 2.0, 1.0, REACH, VOICE));
        assertEquals(HandClickRules.EmptyUse.END, HandClickRules.emptyUse(false, true, true, true, false, INF, INF, REACH, VOICE));
    }

    @Test void emptyHandCoversAllDistancesWithoutGapAndRespectsWallsAndUsableBlocks() {
        // Distances 2, 3.5, 4.4, 6, 15, 17 with ground behind or open air.
        assertEquals(HandClickRules.EmptyUse.GREET, HandClickRules.emptyUse(false, false, true, true, false, 2.0, 4.0, REACH, VOICE));
        assertEquals(HandClickRules.EmptyUse.SHOUT, HandClickRules.emptyUse(false, false, true, true, false, 3.5, 4.2, REACH, VOICE));
        assertEquals(HandClickRules.EmptyUse.SHOUT, HandClickRules.emptyUse(false, false, true, true, false, 4.4, 4.5, REACH, VOICE));
        assertEquals(HandClickRules.EmptyUse.SHOUT, HandClickRules.emptyUse(false, false, true, true, false, 6.0, INF, REACH, VOICE));
        assertEquals(HandClickRules.EmptyUse.SHOUT, HandClickRules.emptyUse(false, false, true, true, false, 15.0, INF, REACH, VOICE));
        assertEquals(HandClickRules.EmptyUse.NONE, HandClickRules.emptyUse(false, false, true, true, false, 17.0, INF, REACH, VOICE));
        // Solid wall before the body blocks both greet and shout; ground behind does not.
        assertEquals(HandClickRules.EmptyUse.NONE, HandClickRules.emptyUse(false, false, true, true, false, 6.0, 4.0, REACH, VOICE));
        assertEquals(HandClickRules.EmptyUse.SHOUT, HandClickRules.emptyUse(false, false, true, true, false, 3.5, 4.0, REACH, VOICE));
        // Usable block clicked directly stays the block's; a body strictly in front of a usable block still greets.
        assertEquals(HandClickRules.EmptyUse.NONE, HandClickRules.emptyUse(false, false, true, true, true, 2.5, 2.0, REACH, VOICE));
        assertEquals(HandClickRules.EmptyUse.NONE, HandClickRules.emptyUse(false, false, true, true, true, 3.5, 3.5, REACH, VOICE));
        assertEquals(HandClickRules.EmptyUse.GREET, HandClickRules.emptyUse(false, false, true, true, true, 2.0, 3.0, REACH, VOICE));
        // Off-hand or non-empty hands do not shout/greet through this rule.
        assertEquals(HandClickRules.EmptyUse.NONE, HandClickRules.emptyUse(false, false, false, true, false, 6.0, INF, REACH, VOICE));
        assertEquals(HandClickRules.EmptyUse.NONE, HandClickRules.emptyUse(false, false, true, false, false, 6.0, INF, REACH, VOICE));
    }
}
