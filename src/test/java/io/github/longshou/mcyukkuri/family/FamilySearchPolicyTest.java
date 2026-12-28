package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.perception.CompanionMath.Mode;
import io.github.longshou.mcyukkuri.perception.CompanionMath.Observation;
import io.github.longshou.mcyukkuri.perception.Sight;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FamilySearchPolicyTest {
    @Test
    void childBrieflyOutOfSightIsNotSearched() {
        // a child that just stepped behind a pillar or wall, within the remembered-sighting grace, is still accounted for
        assertTrue(FamilySearchPolicy.accountedFor(false, false, true));
        // and a child in the parent's current company of course is too
        assertTrue(FamilySearchPolicy.accountedFor(false, true, false));
        // once the sighting grace is spent and the child is not with her, she goes looking
        assertFalse(FamilySearchPolicy.accountedFor(false, false, false));
    }

    @Test
    void searchCandidateAndActiveSearchRequireTheSameGlassPull() {
        var dues = FamilySearchPolicy.admission(Sight.Line.GLASS, false, false, false,
                () -> GlassReunionMath.urgency(9, 0, 0, 60, 70, 70), () -> false);
        assertTrue(dues.warrantsSearch());
        assertTrue(dues.startsVigil());

        var calm = FamilySearchPolicy.admission(Sight.Line.GLASS, false, false, false,
                () -> GlassReunionMath.urgency(5.15, 0, 0, 80, 70, 70), () -> fail("calm child should not need a route check"));
        assertFalse(calm.warrantsSearch());
        assertFalse(calm.startsVigil());

        var reachable = FamilySearchPolicy.admission(Sight.Line.GLASS, true, false, false, () -> 1, () -> true);
        assertFalse(reachable.warrantsSearch());
        assertFalse(reachable.startsVigil());
    }

    @Test
    void anUnseenChildCanBeSearchedForButCannotStartAVigil() {
        var remembered = FamilySearchPolicy.admission(Sight.Line.HIDDEN, false, false, true,
                () -> fail("no live distress from memory"), () -> fail("no route to an unseen child"));
        assertFalse(remembered.warrantsSearch());
        assertFalse(remembered.startsVigil());

        var missing = FamilySearchPolicy.admission(Sight.Line.HIDDEN, false, false, false,
                () -> fail("no live distress for a missing child"), () -> fail("no route to an unseen child"));
        assertTrue(missing.warrantsSearch());
        assertFalse(missing.startsVigil());
    }

    @Test
    void heldWatchIsReplacedBySearchForAMissingChild() {
        // a parent holding a home watch does not wait out the grace: a child out of her current company starts the search
        assertFalse(FamilySearchPolicy.accountedFor(true, false, false));
        assertFalse(FamilySearchPolicy.accountedFor(true, false, true));
        // while the child is still in her current company the watch holds
        assertTrue(FamilySearchPolicy.accountedFor(true, true, false));
        assertTrue(FamilySearchPolicy.accountedFor(true, true, true));
    }

    @Test
    void homeRangeGraceAndUrgencyWeighAgeDangerAndTraits() {
        int attachedGrace = FamilySearchPolicy.homeGraceTicks(90, 20);
        int relaxedGrace = FamilySearchPolicy.homeGraceTicks(20, 90);
        assertTrue(attachedGrace >= 600 && attachedGrace < relaxedGrace && relaxedGrace <= 1800);

        // Inside own ground with no danger, carry need or gathering, stay calm until homeGrace elapses.
        var calm = FamilySearchPolicy.urgency(false, 0.3, attachedGrace - 1, false, 90, 50, 20, 0f, true, false, false);
        assertFalse(calm.warrants());
        var homeCheck = FamilySearchPolicy.urgency(false, 0.3, attachedGrace, false, 90, 50, 20, 0f, true, false, false);
        assertTrue(homeCheck.warrants());
        assertEquals(Tier.ORDINARY, homeCheck.tier());
        assertTrue(homeCheck.desire() < 55);

        // Outside own ground, a younger child pulls harder than an older one; neither reaches urgent without danger.
        var babyOutside = FamilySearchPolicy.urgency(false, 0.0, 200, false, 60, 50, 50, 0f, false, false, false);
        var olderOutside = FamilySearchPolicy.urgency(false, 0.8, 200, false, 60, 50, 50, 0f, false, false, false);
        assertTrue(babyOutside.warrants() && babyOutside.tier() == Tier.ORDINARY);
        assertTrue(babyOutside.desire() > olderOutside.desire());

        // Known danger escalates to URGENT, capped at 70 so kin:protect / kin:witness (95) always wins.
        var danger = FamilySearchPolicy.urgency(true, 0.0, 2400, true, 100, 50, 0, 0f, true, false, false);
        assertTrue(danger.warrants());
        assertEquals(Tier.URGENT, danger.tier());
        assertTrue(danger.desire() <= 70);
    }

    @Test
    void leftBehindBabyInDangerBecomesChooserSearchWishAsFearFades() {
        var baby = new Observation(Mode.CLEAR, 3.5, true, null, false, false, false, true, false, 0.2f);
        var calmlyLeft = FamilySearchPolicy.assess(baby, 40, 100.0, false, false, 100, 400, false, false, false, false);
        assertFalse(calmlyLeft.admit(false, () -> 0, () -> false).warrantsSearch(),
                "a baby calmly left on dry ground stays accounted for");

        var leftInDanger = FamilySearchPolicy.assess(baby, 40, 100.0, false, false, 100, 400, false, false, false, true);
        assertTrue(leftInDanger.admit(false, () -> 0, () -> false).warrantsSearch(),
                "a baby left behind in flight must enter search rather than stay parked forever");

        UUID childId = UUID.randomUUID();
        var offers = new ArrayList<Desire>();
        var chooser = new Chooser<String>(e -> "family".equals(e) ? offers
                : List.of(Desire.offer("daily", "roam", null, 40, 0, Tier.ORDINARY, () -> "w", () -> "roam")),
                d -> 1.0, e -> Commitment.NONE, e -> true, e -> false, null);
        chooser.bind(List.of("family", "daily"));

        // At peak acute fear, an ordinary parent waits rather than running straight back into the attacker.
        var peak = FamilySearchPolicy.urgency(true, 0.0, 40, true, 60, 50, 50, 0.95f, false, false, false);
        assertFalse(peak.warrants());
        offers.clear();
        assertTrue(chooser.selected("daily", 100, 0));
        assertEquals("daily", chooser.nextToStart("daily", 100, 0).executor());

        // As fear fades, the ordinary self-driven wish turns on, wins the Chooser, and rises monotonically.
        var mid = FamilySearchPolicy.urgency(true, 0.0, 200, true, 60, 50, 50, 0.50f, false, false, false);
        var low = FamilySearchPolicy.urgency(true, 0.0, 200, true, 60, 50, 50, 0.20f, false, false, false);
        var calm = FamilySearchPolicy.urgency(true, 0.0, 200, true, 60, 50, 50, 0.0f, false, false, false);
        assertTrue(mid.warrants() && low.warrants() && calm.warrants());
        assertTrue(mid.desire() < low.desire() && low.desire() < calm.desire());
        assertEquals(Tier.ORDINARY, mid.tier());
        assertEquals(Tier.URGENT, low.tier());
        assertTrue(calm.desire() <= 70);

        offers.add(Desire.offer("family", "land_search", childId, mid.desire(), 0, mid.tier(), () -> "w", mid::why));
        chooser.urgent();
        assertTrue(chooser.selected("family", 120, 0));
        assertEquals("family", chooser.nextToStart("family", 120, 0).executor());

        // Bond and courage shift both when she turns back and how strongly she wants to go.
        var timidCold = FamilySearchPolicy.urgency(true, 0.0, 200, true, 25, 20, 50, 0.45f, false, false, false);
        var boldFond = FamilySearchPolicy.urgency(true, 0.0, 200, true, 85, 85, 50, 0.45f, false, false, false);
        assertFalse(timidCold.warrants());
        assertTrue(boldFond.warrants() && boldFond.desire() > mid.desire());
    }

    @Test
    void reunionGraceAndTurnHoldPreventFlicker() {
        int cleverGrace = FamilySearchPolicy.reunionGraceTicks(90);
        int simpleGrace = FamilySearchPolicy.reunionGraceTicks(10);
        assertTrue(cleverGrace >= 60 && cleverGrace < simpleGrace && simpleGrace <= 160);

        // Brief occlusion keeps walking to the child's visible stand until grace expires, arrival, or empty-spot check.
        assertTrue(FamilySearchPolicy.keepReunion(true, false, false, 1, 90));
        assertTrue(FamilySearchPolicy.keepReunion(true, false, false, cleverGrace, 90));
        assertFalse(FamilySearchPolicy.keepReunion(true, false, false, cleverGrace + 1, 90));
        assertFalse(FamilySearchPolicy.keepReunion(true, true, false, 1, 90));
        assertFalse(FamilySearchPolicy.keepReunion(true, false, true, 1, 90));
        assertFalse(FamilySearchPolicy.keepReunion(false, false, false, 1, 90));

        // Active Face to the same heading is not replaced every tick, and an active Walk is left alone.
        assertTrue(FamilySearchPolicy.shouldTurn(0, 90, null, false, 3));
        assertFalse(FamilySearchPolicy.shouldTurn(20, 90, 90.0, false, 3));
        assertFalse(FamilySearchPolicy.shouldTurn(20, 92, 90.0, false, 3));
        assertTrue(FamilySearchPolicy.shouldTurn(20, 100, 90.0, false, 3));
        assertFalse(FamilySearchPolicy.shouldTurn(0, 90, null, true, 3));
        assertFalse(FamilySearchPolicy.shouldTurn(179, -179, null, false, 3));
    }

    @Test
    void bedtimeGatherAndRestWeighingAvoidPingPong() {
        // A walking child that slipped behind her back moments ago (still remembered) does not yank her back from bed.
        assertFalse(FamilySearchPolicy.bedtimeGatherDue(true, false, false, true, true, false, false));
        // Past the brief sighting grace, or unable to walk (lying), it does warrant gathering.
        assertTrue(FamilySearchPolicy.bedtimeGatherDue(true, false, false, true, false, false, false));
        assertTrue(FamilySearchPolicy.bedtimeGatherDue(true, false, true, true, true, false, false));
        assertFalse(FamilySearchPolicy.bedtimeGatherDue(true, true, true, true, false, false, false));
        assertFalse(FamilySearchPolicy.bedtimeGatherDue(true, false, true, true, false, true, false));
        assertFalse(FamilySearchPolicy.bedtimeGatherDue(true, false, true, true, false, false, true));

        // Stronger wins with hysteresis while already heading to rest.
        var ordinarySearch = FamilySearchPolicy.urgency(false, 0.0, 200, false, 60, 50, 50, 0f, false, false, true);
        assertFalse(FamilySearchPolicy.beatsRest(ordinarySearch, ordinarySearch.desire() - 2, true, 5));
        assertTrue(FamilySearchPolicy.beatsRest(ordinarySearch, ordinarySearch.desire() - 2, false, 5));
        assertTrue(FamilySearchPolicy.beatsRest(ordinarySearch, ordinarySearch.desire() - 6, true, 5));
        assertFalse(FamilySearchPolicy.beatsRest(ordinarySearch, ordinarySearch.desire() + 4, false, 5));
        var urgentSearch = FamilySearchPolicy.urgency(true, 0.0, 200, true, 80, 70, 50, 0f, false, false, false);
        assertTrue(FamilySearchPolicy.beatsRest(urgentSearch, 90, true, 5));
    }

    @Test
    void lostCryWakesRecognizedWakeableCaregiverAndTreatsSameTickAsFresh() {
        assertTrue(FamilySearchPolicy.wakesForChildCry(true, true, true, true));
        assertFalse(FamilySearchPolicy.wakesForChildCry(false, true, true, true));
        assertFalse(FamilySearchPolicy.wakesForChildCry(true, false, true, true));
        assertFalse(FamilySearchPolicy.wakesForChildCry(true, true, false, true));
        assertFalse(FamilySearchPolicy.wakesForChildCry(true, true, true, false));

        // CompanionMemory.heard sets cry == lastTick == now; sample resets cry to -1.
        assertTrue(FamilySearchPolicy.freshCry(1000, 1000, 1000));
        assertTrue(FamilySearchPolicy.freshCry(1000, 1000, 1899));
        assertFalse(FamilySearchPolicy.freshCry(1000, 1000, 1900));
        assertFalse(FamilySearchPolicy.freshCry(1000, 1001, 1001));
        assertFalse(FamilySearchPolicy.freshCry(-1, 1000, 1000));
    }
}
