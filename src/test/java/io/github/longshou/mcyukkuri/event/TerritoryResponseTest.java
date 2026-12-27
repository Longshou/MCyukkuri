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

    @Test void boldResidentStandsAtHomeAgainstRememberedHarmerWhileTimidOrBeatenFlees() {
        assertTrue(TerritoryResponse.standsAtHome(new TerritoryResponse.HomeStand(
                true, true, false, false, 85, 80, true, 1.0, 1.25, 0.45f, 2000L, 6.0, 25)));
        assertTrue(TerritoryResponse.standsAtHome(new TerritoryResponse.HomeStand(
                true, true, false, false, 80, 40, false, 1.0, 1.25, 0.45f, 2400L, 7.0, 30)));
        assertFalse(TerritoryResponse.standsAtHome(new TerritoryResponse.HomeStand(
                true, true, false, false, 25, 50, false, 1.0, 1.25, 0.45f, 2400L, 8.0, 30)));
        assertFalse(TerritoryResponse.standsAtHome(new TerritoryResponse.HomeStand(
                true, true, false, false, 75, 40, false, 0.6, 1.25, 0.95f, 40L, 3.0, 70)));
        assertFalse(TerritoryResponse.standsAtHome(new TerritoryResponse.HomeStand(
                true, true, false, false, 50, 60, true, 0.85, 1.25, 0.85f, 100L, 4.0, 50)));
        assertFalse(TerritoryResponse.standsAtHome(new TerritoryResponse.HomeStand(
                true, false, false, false, 90, 90, true, 1.0, 1.25, 0.25f, 3000L, 8.0, 0)));
        assertFalse(TerritoryResponse.standsAtHome(new TerritoryResponse.HomeStand(
                true, true, false, true, 90, 90, true, 1.0, 1.25, 0.25f, 3000L, 8.0, 0)));
        assertFalse(TerritoryResponse.standsAtHome(new TerritoryResponse.HomeStand(
                false, true, false, false, 90, 90, true, 1.0, 1.25, 0.25f, 3000L, 8.0, 0)));
    }
}
