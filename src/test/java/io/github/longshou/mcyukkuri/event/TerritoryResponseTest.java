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

    @Test void standDecisionRequiresTerritoryGoalAndHoldsAcrossSmallStepsUntilRealChange() {
        var standAt55 = new TerritoryResponse.HomeStand(
                true, true, false, false, 60, 50, true, 1.0, 1.25, 0.72f, 1200L, 5.5, 35);
        var nearStep = new TerritoryResponse.HomeStand(
                true, true, false, false, 60, 50, true, 1.0, 1.25, 0.72f, 1200L, 3.8, 35);
        var muchNearer = new TerritoryResponse.HomeStand(
                true, true, false, false, 60, 50, true, 1.0, 1.25, 0.72f, 1200L, 2.9, 35);
        var farStep = new TerritoryResponse.HomeStand(
                true, true, false, false, 60, 50, true, 1.0, 1.25, 0.72f, 1200L, 6.5, 35);
        var kinGone = new TerritoryResponse.HomeStand(
                true, true, false, false, 60, 50, false, 1.0, 1.25, 0.72f, 1200L, 3.8, 35);

        // Without territory goal ready (e.g. 3-8 m out, urgent need, sleep), flight is never held back.
        assertFalse(TerritoryResponse.shouldHoldFlight(false, false, standAt55, null, 1));
        // When partner is already standing and young need moving, this body does not stand too.
        assertFalse(TerritoryResponse.shouldHoldFlight(true, true, standAt55, null, 1));

        // Fresh decision stands at 5.5 m, would flee fresh at 3.8 m, yet holds standing across that small step.
        assertTrue(TerritoryResponse.shouldHoldFlight(true, false, standAt55, null, 1));
        assertFalse(TerritoryResponse.shouldHoldFlight(true, false, nearStep, null, 1));
        var stood = new TerritoryResponse.StandState(true, 5.5, true, 1);
        assertTrue(TerritoryResponse.shouldHoldFlight(true, false, nearStep, stood, 1));

        // Real changes reopen the threshold: struck again, kin away, or attacker much nearer.
        assertFalse(TerritoryResponse.shouldHoldFlight(true, false, nearStep, stood, 2));
        assertFalse(TerritoryResponse.shouldHoldFlight(true, false, kinGone, stood, 1));
        assertFalse(TerritoryResponse.shouldHoldFlight(true, false, muchNearer, stood, 1));

        // Hard disqualifier breaks immediately even with a prior stand.
        var carrying = new TerritoryResponse.HomeStand(
                true, true, false, true, 60, 50, true, 1.0, 1.25, 0.72f, 1200L, 5.5, 35);
        assertFalse(TerritoryResponse.shouldHoldFlight(true, false, carrying, stood, 1));

        // Prior flee holds across a small step back, then reopens once distance shifts meaningfully.
        var fled = new TerritoryResponse.StandState(false, 3.8, true, 1);
        assertFalse(TerritoryResponse.shouldHoldFlight(true, false, standAt55, fled, 1));
        assertTrue(TerritoryResponse.shouldHoldFlight(true, false, farStep, fled, 1));
    }
}
