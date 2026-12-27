package io.github.longshou.mcyukkuri.interaction;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class HandHoldTest {
    @Test void endingCommandOrHoldAlwaysPrecedesShoutOrGreeting() {
        assertEquals(HandClickRules.EmptyUse.END, HandClickRules.emptyUse(false, true, true, true, true, true));
        assertEquals(HandClickRules.EmptyUse.END, HandClickRules.emptyUse(true, false, true, true, true, true));
        assertEquals(HandClickRules.EmptyUse.END, HandClickRules.emptyUse(false, true, true, true, false, false));
    }

    @Test void shoutRequiresBothHandsEmptyMainHandMissAndPickedTarget() {
        assertEquals(HandClickRules.EmptyUse.SHOUT, HandClickRules.emptyUse(false, false, true, true, true, true));
        assertEquals(HandClickRules.EmptyUse.NONE, HandClickRules.emptyUse(false, false, false, true, true, true));
        assertEquals(HandClickRules.EmptyUse.NONE, HandClickRules.emptyUse(false, false, true, false, true, true));
        assertEquals(HandClickRules.EmptyUse.NONE, HandClickRules.emptyUse(false, false, true, true, false, true));
        assertEquals(HandClickRules.EmptyUse.NONE, HandClickRules.emptyUse(false, false, true, true, true, false));
    }
}
