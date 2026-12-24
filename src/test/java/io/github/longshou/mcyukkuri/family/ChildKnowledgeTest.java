package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.perception.Belief;
import io.github.longshou.mcyukkuri.perception.CompanionMath.Mode;
import io.github.longshou.mcyukkuri.perception.CompanionMath.Landing;
import io.github.longshou.mcyukkuri.perception.CompanionMath.Observation;
import io.github.longshou.mcyukkuri.perception.Sight;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ChildKnowledgeTest {
    private static final Observation BANK = new Observation(Mode.CLEAR, 3.5, true, new Landing(0, 64, 0), false, false, false, true, false, .2f);

    @Test void walkingDoesNotMoveTheLandingPoint() {
        var bank = BANK.landing();
        for (int x = 1; x <= 8; ++x) bank = bank.near(x, 64, 0);
        assertSame(BANK.landing(), bank);
        assertNull(bank.near(9, 64, 0));
    }

    @Test void hearingPreservesBodyKnowledgeAndDropsVisualContext() {
        var heard = BANK.heard();
        assertEquals(Mode.HEARD, heard.mode());
        assertTrue(heard.needsCarry());
        assertEquals(BANK.size(), heard.size());
        assertEquals(BANK.side(), heard.side());
        assertFalse(heard.shore());
        assertNull(heard.landing());
        assertFalse(assess(heard, 0, 2, false).settled());
    }

    private static FamilySearchPolicy.Assessment assess(Observation point, long age, double distance, boolean visible) {
        return FamilySearchPolicy.assess(point, age, distance * distance, visible, false, 100, 400, false, false, false);
    }

    @Test void observerMovementChangesDistanceButHiddenChildMovementAndQueryOrderDoNot() {
        var point = new Observation(Mode.CLEAR, 3.5, true, null, false, false, false, false, false, .3f);
        var before = assess(point, 20, 3, false);
        assertTrue(before.counted());
        assertTrue(before.settled());
        assertTrue(before.protectedNear());
        var after = assess(point, 20, 3, false);
        assertTrue(after.protectedNear());
        assertTrue(after.settled());
        assertTrue(after.counted());
        assertEquals(before, after);
        assertFalse(assess(point, 20, 9, false).settled());
        assertFalse(FamilySearchPolicy.assess(point, 20, 9, false, true, 100, 400, false, false, false).counted());
    }

    @Test void captainWitnessesLandingWhileRidingButCannotGreetFromAcrossTheWater() {
        var landed = assess(BANK, 0, 10, true);
        assertTrue(landed.ashore());
        assertTrue(landed.settled());
        assertFalse(landed.contact());
        assertFalse(HeadcountMath.reunited(true, landed.contact(), true, true, true));
        assertTrue(assess(BANK, 120, 10, false).settled());
    }

    @Test void aYoungLeftLyingIsNotLostUntilItCriesOrItsPlaceIsFoundEmpty() {
        var left = assess(BANK, 4000, 20, false);
        assertTrue(left.settled());
        assertFalse(left.counted(), "a departure still fetches it");
        assertFalse(assess(BANK.heard(), 0, 20, false).settled());
        assertFalse(FamilySearchPolicy.assess(BANK, 4000, 400, false, true, 100, 400, false, false, false).settled());

        // One that walks on its own, or was carried or afloat when last seen, may be anywhere by now.
        assertFalse(assess(new Observation(Mode.CLEAR, 3.5, true, null, false, false, false, false, false, .3f), 400, 20, false).settled());
        assertFalse(assess(new Observation(Mode.CONTACT, 3.5, false, null, false, false, true, true, false, .2f), 400, 20, false).settled());
    }

    @Test void anEmptyPlaceIsNewsOnlyAboutOneThatCouldNotHaveWalkedOff() {
        // Watched coming ashore awake, it walked on from there: no loss while she remembers the landing, one afterwards.
        assertTrue(emptied(BANK, 399).settled());
        assertFalse(emptied(BANK, 400).settled());
        var baby = new Observation(Mode.CLEAR, 3.5, true, null, false, false, false, true, false, .2f);
        assertTrue(FamilySearchPolicy.assess(baby, 11, 110, false, true, 100, 400, false, false, false).settled(), "seen a moment ago, ten blocks off");
        assertFalse(emptied(baby, 400).settled());
        var walker = new Observation(Mode.CLEAR, 3.5, true, null, false, false, false, false, false, .3f);
        assertTrue(emptied(walker, 100).settled());
        assertFalse(emptied(walker, 100).near(), "but it is not at her side");
        assertFalse(emptied(walker, 101).settled());
        // One that slept there, or sat on something, is gone the moment she finds the place empty.
        assertFalse(emptied(new Observation(Mode.CLEAR, 3.5, true, new Landing(0, 64, 0), false, false, false, true, true, .2f), 1).settled());
        assertFalse(emptied(new Observation(Mode.CLEAR, 3.5, false, null, false, false, true, true, false, .2f), 1).settled());
    }

    private static FamilySearchPolicy.Assessment emptied(Observation point, long age) {
        return FamilySearchPolicy.assess(point, age, 9, false, true, 100, 400, false, false, false);
    }

    @Test void cryBeforeFirstCountCanRedirectWithoutRenewingVisualDetails() {
        var sound = Observation.sound();
        assertFalse(sound.replaces(5, BANK, 5));
        assertTrue(sound.replaces(6, BANK, 5));
        assertTrue(HeadcountMath.cryDue(8, 6, -1));
        assertFalse(HeadcountMath.cryDue(9, 6, 8));
        var heard = assess(sound, 2, 13, false);
        assertFalse(heard.counted());
        assertFalse(heard.settled());
        assertFalse(heard.ashore());
    }

    @Test void onlyHeardReplyToThisSpokenRoundCounts() {
        var parent = UUID.randomUUID();
        var child = UUID.randomUUID();
        var call = new FamilyCall(parent, child, 100, 125, 250, FamilyCall.Kind.BECKON);
        assertFalse(call.accepts(null, 101));
        assertTrue(call.accepts(call, 220));
        assertFalse(call.accepts(call, 251));
        assertFalse(call.accepts(new FamilyCall(parent, child, 95, 125, 250, FamilyCall.Kind.BECKON), 220));
        assertFalse(call.accepts(new FamilyCall(UUID.randomUUID(), child, 100, 125, 250, FamilyCall.Kind.BECKON), 220));
    }

    @Test void hearingTheTetherCallNearbyInvitesAWatchWithoutStartingALostChildSearch() {
        var edge = FamilySearchPolicy.assess(Observation.sound(), 0, 25, false, false, 100, 400, false, false, true);
        assertTrue(edge.settled());
        assertFalse(edge.counted());
        assertFalse(edge.visible());
        assertFalse(assess(Observation.sound(), 0, 5, false).settled());
    }

    @Test void anEdgeCallOutlastsAnExerciseButDoesNotRestartWithEachSighting() {
        assertTrue(HeadcountMath.edgeCallDue(388, 100, 0, 400));
        assertTrue(FamilySearchPolicy.assess(Observation.sound(), 288, 25, false, false, 100, 400,
                false, false, HeadcountMath.edgeCallDue(388, 100, -1, 400)).settled());
        assertFalse(HeadcountMath.edgeCallDue(400, 100, 380, 400));
        assertFalse(HeadcountMath.edgeCallDue(501, 100, 0, 400));
        assertFalse(HeadcountMath.edgeCallDue(10, -1, -1, 400));
    }

    @Test void aBeckonOutsideTheLocalTurnRadiusStillLetsTheCallerFinish() {
        var call = new FamilyCall(UUID.randomUUID(), UUID.randomUUID(), 100, 151, 320, FamilyCall.Kind.BECKON);
        assertFalse(call.canAnswer(130, 130));
        assertFalse(call.canAnswer(151, 161));
        assertTrue(call.canAnswer(161, 161));
        assertFalse(call.canAnswer(321, 321));
    }

    @Test void aYoungOneListensBeforeItsReplyTurnOnlyIfItCanStillRespond() {
        var call = new FamilyCall(UUID.randomUUID(), UUID.randomUUID(), 100, 151, 320, FamilyCall.Kind.BECKON);
        assertFalse(call.canStillAnswer(99, 151));
        assertTrue(call.canStillAnswer(130, 130));
        assertFalse(call.canAnswer(130, 130));
        assertTrue(call.canStillAnswer(151, 170));
        assertTrue(call.canStillAnswer(170, 170));
        assertFalse(call.canStillAnswer(170, 321));
        assertFalse(call.canStillAnswer(321, 170));
    }

    @Test void onlyANewInvitationCanReopenACompletedRide() {
        var call = new FamilyCall(UUID.randomUUID(), UUID.randomUUID(), 140, 180, 340, FamilyCall.Kind.BECKON);
        assertTrue(call.beckonsAfter(130, 150));
        assertFalse(call.beckonsAfter(140, 150));
        assertFalse(call.beckonsAfter(160, 200));
        assertFalse(call.beckonsAfter(130, 341));
        var search = new FamilyCall(call.parent(), call.child(), 140, 180, 340, FamilyCall.Kind.SEARCH);
        assertFalse(search.beckonsAfter(130, 150));
    }

    @Test void glassAnswerWaitsForBothTheCallAndTheChildsOwnSpeechGap() {
        var call = new FamilyCall(UUID.randomUUID(), UUID.randomUUID(), 100, 145, 400, FamilyCall.Kind.GLASS);
        assertFalse(call.canAnswer(122, 120));
        assertFalse(call.canAnswer(190, 217));
        assertTrue(call.canAnswer(217, 217));
        assertFalse(call.canAnswer(401, 401));
    }

    @Test void witnessedCareCanExplainAbsenceThroughOcclusionWithoutFillingASeat() {
        var cared = new Observation(Mode.CLEAR, 3.5, false, null, false, true, false, true, false, .2f);
        var behindWall = assess(cared, 80, 14, false);
        assertEquals(Sight.Line.HIDDEN, behindWall.sight());
        assertTrue(behindWall.settled());
        assertFalse(behindWall.counted());
        assertFalse(assess(cared, 401, 14, false).settled());
    }

    @Test void reloadRestoresTheAbsenceButNeverCurrentContact() {
        var held = new Observation(Mode.CONTACT, 3.5, false, null, false, false, true, true, false, .2f);
        var saved = assess(held, 1, 1, false);
        assertFalse(saved.contact());
        assertFalse(HeadcountMath.reunited(true, saved.contact(), saved.visible(), saved.near(), false));
        assertTrue(HeadcountMath.reunited(true, true, false, false, true));
        assertFalse(HeadcountMath.reunited(false, true, true, true, true));
    }

    @Test void countCanDetectAnUnnamedGap() {
        assertEquals(HeadcountMath.Gap.UNNAMED, HeadcountMath.gap(2, 4, 2));
        assertEquals(HeadcountMath.Gap.NONE, HeadcountMath.gap(3, 4, 2));
        assertEquals(HeadcountMath.Gap.NAMED, HeadcountMath.gap(1, 2, 2));
    }

    @Test void hiddenFixtureReplacementDoesNotAlterTheLastLook() {
        var last = new Belief.Entry(10, true);
        assertEquals(Belief.State.FULL, Belief.state(last, 100, Belief.decay(0)));
        var inspected = new Belief.Entry(101, false);
        assertEquals(Belief.State.EMPTY, Belief.state(inspected, 101, Belief.decay(0)));
    }
}
