package io.github.longshou.mcyukkuri.social;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;

final class OrphanBalanceTest {
    private static Temperament temp(int intel, int friend, int bold, int attach, int ctrl) {
        return new Temperament(intel, friend, bold, attach, ctrl);
    }

    @Test void adultAnswersByNeedsAndCharacter() {
        var kind = temp(60, 95, 65, 80, 70);
        // caring = ramp(7*58 + 3*55, 270, 730) = 0.654; willingToGive = ramp(0.654, 0.45, 0.85) = 0.511 (middle).
        var middle = temp(50, 58, 50, 55, 50);
        // caring = ramp(7*35 + 3*20, 270, 730) = 0.076 (willingToGive=0); selfish = ramp(7*65 + 3*25, 270, 730) = 0.565 (< TOP16).
        var cold = temp(50, 35, 55, 20, 75);
        var selfish = temp(50, 10, 60, 20, 20);

        assertEquals(OrphanBalance.AdultAnswer.GO_STRAIGHT,
                OrphanBalance.weighAdult(new OrphanBalance.AdultInputs(kind, 85, 0, 10, false, false, true, true)));
        assertEquals(OrphanBalance.AdultAnswer.WEIGH,
                OrphanBalance.weighAdult(new OrphanBalance.AdultInputs(middle, 60, 2, 15, false, false, true, true)));
        assertEquals(OrphanBalance.AdultAnswer.REFUSE_MILD,
                OrphanBalance.weighAdult(new OrphanBalance.AdultInputs(cold, 80, 0, 10, false, false, true, true)));
        assertEquals(OrphanBalance.AdultAnswer.REFUSE_HARD,
                OrphanBalance.weighAdult(new OrphanBalance.AdultInputs(selfish, 80, 0, 10, false, false, true, true)));
        // Predator kind never puffs (E10): hard edge becomes mild refusal.
        assertEquals(OrphanBalance.AdultAnswer.REFUSE_MILD,
                OrphanBalance.weighAdult(new OrphanBalance.AdultInputs(selfish, 25, 2, 80, false, true, false, true)));
        // Hungry parent with own children hard-refuses an outsider.
        assertEquals(OrphanBalance.AdultAnswer.REFUSE_HARD,
                OrphanBalance.weighAdult(new OrphanBalance.AdultInputs(kind, 32, 2, 10, false, false, false, true)));
    }

    @Test void weighAfterLookResolvesDecisively() {
        var kind = temp(60, 92, 60, 80, 70);
        var cold = temp(50, 20, 40, 25, 45);
        assertEquals(OrphanBalance.AdultAnswer.GO_STRAIGHT,
                OrphanBalance.weighAfterLook(new OrphanBalance.AdultInputs(kind, 80, 1, 10, false, false, true, true), 0.1));
        var coldRes = OrphanBalance.weighAfterLook(new OrphanBalance.AdultInputs(cold, 35, 2, 60, false, false, false, true), 0.9);
        assertNotEquals(OrphanBalance.AdultAnswer.WEIGH, coldRes);
    }

    @Test void childrenOnLeftMatchesYawFrame() {
        // Yaw 0 faces +Z, so +X is the body's left.
        assertTrue(OrphanBalance.childrenOnLeft(0, 1, 0));
        assertFalse(OrphanBalance.childrenOnLeft(0, -1, 0));
        // Yaw 90 faces -X, so +Z is the body's left.
        assertTrue(OrphanBalance.childrenOnLeft(90, 0, 1));
        assertFalse(OrphanBalance.childrenOnLeft(90, 0, -1));
    }

    @Test void quietSobRuleRespectsRoundAndQuietWindow() {
        assertTrue(OrphanBalance.allowSoftSob(0, false, -1, 1000, OrphanBalance.SOB_QUIET_WINDOW));
        assertFalse(OrphanBalance.allowSoftSob(1, false, -1, 1000, OrphanBalance.SOB_QUIET_WINDOW));
        assertTrue(OrphanBalance.allowSoftSob(2, false, 100, 1000, OrphanBalance.SOB_QUIET_WINDOW));
        assertFalse(OrphanBalance.allowSoftSob(2, false, 700, 1000, OrphanBalance.SOB_QUIET_WINDOW));
        assertFalse(OrphanBalance.allowSoftSob(1, true, 900, 1000, OrphanBalance.SOB_QUIET_WINDOW));
        assertTrue(OrphanBalance.allowSoftSob(1, true, 100, 1000, OrphanBalance.SOB_QUIET_WINDOW));
    }

    @Test void loneSobPauseLengthensAsDaysPassAndGriefFades() {
        int fresh = OrphanBalance.loneSobPauseTicks(0, 1.0, 0.9);
        int day2 = OrphanBalance.loneSobPauseTicks(48_000, 0.5, 0.9);
        int day5 = OrphanBalance.loneSobPauseTicks(120_000, 0.1, 0.3);
        assertTrue(fresh >= OrphanBalance.SOB_PAUSE_MIN);
        assertTrue(day2 > fresh);
        assertTrue(day5 > day2);
    }

    @Test void trailStopAndNuzzleReadinessFollowTemperament() {
        var bold = temp(50, 50, 90, 50, 50);
        var timid = temp(50, 50, 15, 45, 50);
        var attached = temp(50, 60, 40, 90, 50);
        assertFalse(OrphanBalance.shouldTrailStop(bold, 0.0));
        assertTrue(OrphanBalance.shouldTrailStop(timid, 0.5));
        assertFalse(OrphanBalance.nuzzleReady(0, attached));
        assertTrue(OrphanBalance.nuzzleReady(1, attached));
        assertFalse(OrphanBalance.nuzzleReady(1, timid));
        assertTrue(OrphanBalance.nuzzleReady(2, timid));
    }

    @Test void siblingRepliesDifferByTemperamentAndHunger() {
        assertEquals(OrphanBalance.SiblingReply.PUSH, OrphanBalance.weighSibling(temp(50, 10, 50, 30, 20), 80));
        assertEquals(OrphanBalance.SiblingReply.PUSH, OrphanBalance.weighSibling(temp(50, 90, 50, 90, 70), 25));
        assertEquals(OrphanBalance.SiblingReply.HIDE, OrphanBalance.weighSibling(temp(50, 60, 10, 50, 50), 80));
        assertEquals(OrphanBalance.SiblingReply.ACCEPT, OrphanBalance.weighSibling(temp(50, 90, 60, 80, 70), 80));
        assertEquals(OrphanBalance.SiblingReply.WATCH, OrphanBalance.weighSibling(temp(50, 50, 50, 30, 50), 80));
    }

    @Test void disappointmentLongerForTimidAndAttached() {
        int steady = OrphanBalance.disappointmentTicks(temp(50, 50, 85, 15, 70));
        int tender = OrphanBalance.disappointmentTicks(temp(50, 50, 15, 90, 40));
        assertTrue(steady >= OrphanBalance.REFUSED_MIN);
        assertTrue(tender > steady && tender <= OrphanBalance.REFUSED_MAX);
    }

    @Test void stageSpeechAllowsAtMostOneLinePerStageAndPeer() {
        var ledger = new OrphanBalance.StageSpeech();
        var peer = UUID.randomUUID();
        assertTrue(ledger.claim("hope_falls", peer, 100, -1));
        assertFalse(ledger.claim("hope_falls", peer, 5000, -1));
        assertTrue(ledger.claim("hope_falls", UUID.randomUUID(), 200, -1));
        ledger.clearStage("hope_falls", peer);
        assertTrue(ledger.claim("hope_falls", peer, 600, -1));
    }

    @Test void weightsStayBelowUrgentAndParentalCare() {
        var kind = temp(60, 100, 70, 90, 80);
        assertTrue(OrphanBalance.adultOfferWeight(kind, 100, 0, 0, 0) <= OrphanBalance.MAX_ADULT_OFFER_WEIGHT);
        assertTrue(OrphanBalance.orphanSeekWeight(1f, 0f, 0f, 1f, false) <= OrphanBalance.MAX_ORPHAN_ACT_WEIGHT);
        assertTrue(OrphanBalance.loneSobWeight(1f, 1.0, 100f) <= OrphanBalance.MAX_LONE_SOB_WEIGHT);
        assertTrue(OrphanBalance.orphanSeekWeight(0.8f, 50f, 0.1f, 0.6f, true)
                < OrphanBalance.orphanSeekWeight(0.8f, 50f, 0.1f, 0.6f, false));
    }
}
