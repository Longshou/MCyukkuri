package io.github.longshou.mcyukkuri.event;

import static io.github.longshou.mcyukkuri.event.TerritoryResponse.Response.*;
import static io.github.longshou.mcyukkuri.event.TerritoryResponse.respond;
import static io.github.longshou.mcyukkuri.event.TerritoryResponse.yields;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class TerritoryResponseTest {
    private static final double PERSON = Double.NaN;

    @Test void aBoldAdultStandsAgainstAStrangerYukkuriAndChasesIt() {
        assertFalse(yields(true, false, false, .60, .20));
        assertEquals(CHASE, respond(true, false, false, false));
    }

    @Test void aBoldAdultBumpsAPersonWhoIsNotItsOwner() {
        assertFalse(yields(true, false, false, .50, PERSON));
        assertEquals(RAM, respond(true, false, false, true));
    }

    @Test void aTimidFrailOrNursingKeeperBacksAwayInsteadOfStandingAtTheHeap() {
        assertTrue(yields(true, false, false, .20, PERSON), "too little nerve for a person");
        assertTrue(yields(true, false, false, .20, .10), "too little nerve for a peer");
        assertTrue(yields(true, true, false, .90, .10), "weak or moldy");
        assertTrue(yields(true, false, true, .90, .10), "carrying young");
        assertTrue(yields(false, false, false, .90, .10), "a child");
        assertEquals(YIELD, respond(true, false, true, false));
        assertEquals(YIELD, respond(true, false, true, true));
    }

    @Test void aClearlyBolderPeerMakesTheKeeperGiveWay() {
        assertTrue(yields(true, false, false, .40, .55));
        assertFalse(yields(true, false, false, .40, .45), "inside the .10 margin the keeper still stands");
    }

    @Test void aFriendWhoTookFoodGetsOneComplaintEvenFromATimidKeeper() {
        assertEquals(COMPLAIN, respond(true, true, false, false));
        assertEquals(COMPLAIN, respond(true, true, true, false));
        assertEquals(CHASE, respond(false, true, false, false), "outside a pile offence a familiar visitor is not special-cased here");
    }
}
