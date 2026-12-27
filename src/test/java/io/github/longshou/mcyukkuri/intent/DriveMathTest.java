package io.github.longshou.mcyukkuri.intent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Pure chooser, scoring, tiering, cadence, keyed target and refusal tests; no Minecraft type is touched here. */
class DriveMathTest {
    private static class StubExecutor {
        List<Desire> offers = List.of();
        Commitment commitment = Commitment.NONE;
        boolean valid = true;
        boolean busy = false;
        int polls;

        List<Desire> poll() {
            polls++;
            return offers;
        }
    }

    private static Chooser<StubExecutor> chooser(StubExecutor... executors) {
        var c = new Chooser<StubExecutor>(StubExecutor::poll, d -> 1.0, e -> e.commitment, e -> e.valid, e -> e.busy, null);
        c.bind(List.of(executors));
        return c;
    }

    private static Desire offer(String domain, String id, Object target, double desire, Tier tier, Object world) {
        return offer(domain, id, target, desire, tier, () -> world);
    }

    private static Desire offer(String domain, String id, Object target, double desire, Tier tier, Supplier<Object> worldReader) {
        return Desire.offer(domain, id, target, desire, 0, tier, worldReader, () -> id + ":" + desire);
    }

    @Test
    void scoreClampsDesireAndFloorsWeightAndCost() {
        assertEquals(190, DriveMath.score(150, 2, 10), 1E-9);
        assertEquals(0, DriveMath.score(-5, 1, 0), 1E-9);
        assertEquals(0, DriveMath.score(50, 0, 0), 1E-9);
        assertEquals(40, DriveMath.score(50, 1, 10), 1E-9);
        assertEquals(0, DriveMath.score(Double.NaN, 1, 0), 1E-9);
    }

    @Test
    void ordinaryVerdictsPreserveCommitmentMargins() {
        assertEquals(DriveMath.Verdict.SUSTAIN, DriveMath.verdict(Tier.ORDINARY, 120, 1, Tier.ORDINARY, 100, Commitment.NONE));
        assertEquals(DriveMath.Verdict.HOLD, DriveMath.verdict(Tier.ORDINARY, 119.9, 1, Tier.ORDINARY, 100, Commitment.NONE));
        assertEquals(DriveMath.Verdict.SUSTAIN, DriveMath.verdict(Tier.ORDINARY, 5, 1, Tier.ORDINARY, 0, Commitment.NONE));
        assertEquals(DriveMath.Verdict.HOLD, DriveMath.verdict(Tier.ORDINARY, 4.9, 1, Tier.ORDINARY, 0, Commitment.NONE));
        assertEquals(DriveMath.Verdict.SUSTAIN, DriveMath.verdict(Tier.ORDINARY, 205, 1, Tier.ORDINARY, 100, Commitment.SOFT));
        assertEquals(DriveMath.Verdict.HOLD, DriveMath.verdict(Tier.ORDINARY, 204.9, 1, Tier.ORDINARY, 100, Commitment.SOFT));
        assertEquals(DriveMath.Verdict.HOLD, DriveMath.verdict(Tier.ORDINARY, 1_000, 1, Tier.ORDINARY, 100, Commitment.HARD));
    }

    @Test
    void aThingAtAKnownPlaceIsHeldOffOnlyByACommitmentAndByHowFarAsideItLies() {
        for (double aside : new double[] {0, .5, .99}) {
            assertEquals(DriveMath.Verdict.SWITCH, DriveMath.verdict(Tier.ORDINARY, 60.1, aside, Tier.ORDINARY, 60, Commitment.NONE));
            assertEquals(DriveMath.Verdict.HOLD, DriveMath.verdict(Tier.ORDINARY, 60, aside, Tier.ORDINARY, 60, Commitment.NONE));
            assertEquals(DriveMath.Verdict.HOLD, DriveMath.verdict(Tier.ORDINARY, 100, aside, Tier.ORDINARY, 1, Commitment.HARD));
            assertEquals(DriveMath.Verdict.HOLD, DriveMath.verdict(Tier.ORDINARY, 100, aside, Tier.URGENT, 1, Commitment.NONE));
        }
        assertEquals(DriveMath.Verdict.SWITCH, DriveMath.verdict(Tier.ORDINARY, 60, .25, Tier.ORDINARY, 40, Commitment.SOFT));
        assertEquals(DriveMath.Verdict.HOLD, DriveMath.verdict(Tier.ORDINARY, 60, .5, Tier.ORDINARY, 40, Commitment.SOFT));
    }

    /** One body walking on a line towards what it holds; the others stay where they lie. Reach 16, one evaluation per block walked. */
    private static List<String> walked(StubExecutor body, List<Desire> things, double[] at, int steps) {
        var c = chooser(body);
        var taken = new java.util.ArrayList<String>();
        double here = 0;
        for (int step = 0; step < steps; step++) {
            var offers = new java.util.ArrayList<Desire>();
            for (int i = 0; i < at.length; i++) offers.add(things.get(i).aside(Math.min(1, Math.abs(at[i] - here) / 16)));
            body.offers = offers;
            long now = step * 10L;
            if (c.held() != null && c.shouldRelease(body, now, 0, false) != null) c.released(body);
            if (c.held() == null && c.selected(body, now, 0)) {
                c.commit(body, c.nextToStart(body, now, 0));
                taken.add(c.held().key().intentId());
            }
            for (int i = 0; i < at.length; i++) if (things.get(i).key().equals(c.held().key())) here += Math.clamp(at[i] - here, -1, 1);
        }
        return taken;
    }

    @Test
    void twoThingsAboutAsFarAndAsStrongDoNotPullABodyToAndFro() {
        for (var commitment : new Commitment[] {Commitment.NONE, Commitment.SOFT}) {
            var body = new StubExecutor();
            body.commitment = commitment;
            var alike = List.of(offer("life", "left", null, 70, Tier.ORDINARY, "w"), offer("life", "right", null, 70, Tier.ORDINARY, "w"));
            assertEquals(1, walked(body, alike, new double[] {-5, 5}, 20).size(), "alike under " + commitment);
            var nearly = List.of(offer("life", "left", null, 70, Tier.ORDINARY, "w"), offer("life", "right", null, 71, Tier.ORDINARY, "w"));
            assertEquals(List.of("right"), walked(body, nearly, new double[] {-5, 5.5}, 20), "nearly alike under " + commitment);
        }
    }

    @Test
    void aBodyTurnsOnceForTheStrongerThingInSightAndStaysWithIt() {
        var body = new StubExecutor();
        body.commitment = Commitment.SOFT;
        var c = chooser(body);
        var bin = offer("life", "garbage", null, 60, Tier.ORDINARY, "w");
        body.offers = List.of(bin.aside(.5));
        assertTrue(c.selected(body, 0, 0));
        c.commit(body, c.nextToStart(body, 0, 0));
        var apple = offer("life", "meal", null, 85, Tier.ORDINARY, "w");
        body.offers = List.of(bin, apple.aside(0));
        assertEquals("drive_switch:life:meal", c.shouldRelease(body, 10, 0, false));
        c.released(body);
        assertTrue(c.selected(body, 10, 0));
        c.commit(body, c.nextToStart(body, 10, 0));
        for (int i = 2; i < 40; i++) {
            body.offers = List.of(bin.aside(0), apple);
            assertNull(c.shouldRelease(body, i * 10L, 0, false), "evaluation " + i);
        }
    }

    @Test
    void tieredUrgentAndControlPreemptImmediatelyWithoutSustain() {
        assertEquals(DriveMath.Verdict.SWITCH, DriveMath.verdict(Tier.URGENT, 1, 1, Tier.ORDINARY, 100, Commitment.HARD));
        assertEquals(DriveMath.Verdict.SWITCH, DriveMath.verdict(Tier.URGENT, 1, 1, Tier.ORDINARY, 100, Commitment.SOFT));
        assertEquals(DriveMath.Verdict.SWITCH, DriveMath.verdict(Tier.CONTROL, 1, 1, Tier.URGENT, 100, Commitment.HARD));
        assertEquals(DriveMath.Verdict.HOLD, DriveMath.verdict(Tier.ORDINARY, 100, 1, Tier.URGENT, 1, Commitment.NONE));
        assertEquals(DriveMath.Verdict.SWITCH, DriveMath.verdict(Tier.URGENT, 95, 1, Tier.URGENT, 70, Commitment.HARD));
        assertEquals(DriveMath.Verdict.HOLD, DriveMath.verdict(Tier.URGENT, 95, 1, Tier.URGENT, 95, Commitment.NONE));
    }

    @Test
    void tiesKeepIncumbentAndUseStableKeyOrderForEqualNewChoices() {
        var e1 = new StubExecutor();
        var e2 = new StubExecutor();
        var c = chooser(e1, e2);
        // Registration order puts e1 ("z_task") before e2 ("a_task"), yet stable key order selects "a_task".
        e1.offers = List.of(offer("land", "z_task", null, 60, Tier.ORDINARY, "w"));
        e2.offers = List.of(offer("land", "a_task", null, 60, Tier.ORDINARY, "w"));
        assertTrue(c.selected(e2, 100, 0));
        assertFalse(c.selected(e1, 100, 0));

        // Once e1 holds "z_task", an exact tie with "a_task" keeps the incumbent.
        e2.offers = List.of();
        c.urgent();
        assertTrue(c.selected(e1, 101, 0));
        var heldOffer = c.nextToStart(e1, 101, 0);
        assertNotNull(heldOffer);
        c.commit(e1, heldOffer);
        e2.offers = List.of(offer("land", "a_task", null, 60, Tier.ORDINARY, "w"));
        assertTrue(c.continues(e1, 110, 0, false));
        assertNull(c.shouldRelease(e1, 110, 0, false));
        assertEquals(heldOffer.key(), c.ranked().getFirst().key());
    }

    @Test
    void sameIdDifferentTargetsAreDistinctForRefusalAndShareOneSustain() {
        var e = new StubExecutor();
        var c = chooser(e);
        e.offers = List.of(
                offer("aquatic", "forage", "itemA", 50, Tier.ORDINARY, "r1"),
                offer("aquatic", "forage", "itemB", 45, Tier.ORDINARY, "r1"));
        var first = c.nextToStart(e, 100, 0);
        assertNotNull(first);
        assertEquals("itemA", first.key().target());
        c.commit(e, first);

        // Failing forage@itemA refuses only itemA; forage@itemB immediately competes and wins.
        c.failed(e, 102);
        assertTrue(c.refusals().refused(new DriveMath.Key("aquatic", "forage", "itemA"), "r1"));
        assertFalse(c.refusals().refused(new DriveMath.Key("aquatic", "forage", "itemB"), "r1"));
        var second = c.nextToStart(e, 102, 0);
        assertNotNull(second);
        assertEquals("itemB", second.key().target());
        c.commit(e, second);

        // Two stronger wants taking turns still wear the weak held one down: the count is the held choice's, not a challenger's.
        for (int i = 1; i <= DriveMath.SUSTAIN_EVALUATIONS; i++) {
            e.offers = List.of(
                    offer("aquatic", "forage", "itemB", 20, Tier.ORDINARY, "r1"),
                    offer("aquatic", "forage", i % 2 == 0 ? "itemD" : "itemC", 80, Tier.ORDINARY, "r1"));
            String release = c.shouldRelease(e, 100 + i * 10L, 0, false);
            if (i < DriveMath.SUSTAIN_EVALUATIONS) assertNull(release);
            else assertTrue(release.contains("itemD"), release);
        }
    }

    @Test
    void anEvaluationThatDoesNotBeatTheHeldChoiceEnoughStartsTheCountOver() {
        var e = new StubExecutor();
        var c = chooser(e);
        e.offers = List.of(offer("daily", "stroll", null, 30, Tier.ORDINARY, "w"));
        c.commit(e, c.nextToStart(e, 100, 0));
        var beaten = List.of(offer("daily", "stroll", null, 30, Tier.ORDINARY, "w"), offer("daily", "meal", null, 70, Tier.ORDINARY, "w"));
        var level = List.of(offer("daily", "stroll", null, 30, Tier.ORDINARY, "w"), offer("daily", "meal", null, 35, Tier.ORDINARY, "w"));
        e.offers = beaten;
        for (int i = 1; i < DriveMath.SUSTAIN_EVALUATIONS; i++) assertNull(c.shouldRelease(e, 100 + i * 10L, 0, false));
        e.offers = level;
        assertNull(c.shouldRelease(e, 200, 0, false));
        e.offers = beaten;
        for (int i = 1; i < DriveMath.SUSTAIN_EVALUATIONS; i++) assertNull(c.shouldRelease(e, 200 + i * 10L, 0, false));
        assertNotNull(c.shouldRelease(e, 300, 0, false));
    }

    @Test
    void multipleGoalsInOnePassShareOneEvaluationAndOneSustainSample() {
        var e1 = new StubExecutor();
        var e2 = new StubExecutor();
        var e3 = new StubExecutor();
        var c = chooser(e1, e2, e3);
        e1.offers = List.of(offer("daily", "song", null, 30, Tier.ORDINARY, "w"));
        var first = c.nextToStart(e1, 100, 0);
        c.commit(e1, first);
        e1.polls = e2.polls = e3.polls = 0;

        e2.offers = List.of(offer("aquatic", "cruise", null, 80, Tier.ORDINARY, "w"));
        // Nine fresh evaluations; each tick calls continues(e1), selected(e2), selected(e3), shouldRelease(e1).
        for (int i = 1; i < DriveMath.SUSTAIN_EVALUATIONS; i++) {
            long t = 100 + i * 10L;
            assertTrue(c.continues(e1, t, 0, false));
            assertFalse(c.selected(e2, t, 0), "held choice must block vanilla priority admission of e2");
            assertFalse(c.selected(e3, t, 0));
            assertNull(c.shouldRelease(e1, t, 0, false));
        }
        // Exactly 9 evaluations, NOT 36.
        assertEquals(9, e1.polls);
        assertEquals(9, e2.polls);

        // 10th evaluation triggers cross-executor release in cleanup, then e2 is admitted on the SAME tick after cleanup.
        long handoff = 200;
        assertFalse(c.continues(e1, handoff, 0, false));
        assertTrue(c.releaseReason(e1).startsWith("drive_switch:"));
        c.released(e1);
        assertTrue(c.selected(e2, handoff, 0));
        var next = c.nextToStart(e2, handoff, 0);
        assertNotNull(next);
        assertSame(e2, next.executor());
    }

    @Test
    void urgentHandoffBreaksHardCommitmentAndBusyDefersUntilFree() {
        var e1 = new StubExecutor();
        var e2 = new StubExecutor();
        var c = chooser(e1, e2);
        e1.offers = List.of(offer("aquatic", "set_out", null, 80, Tier.ORDINARY, "w"));
        e1.commitment = Commitment.HARD;
        c.commit(e1, c.nextToStart(e1, 100, 0));

        // Urgent rescue appears while e1 is mid-hop (busy): deferred, no release while busy.
        e2.offers = List.of(offer("aquatic", "rescue", "inc-1", 95, Tier.URGENT, "r1"));
        assertTrue(c.continues(e1, 110, 0, true));
        assertNull(c.shouldRelease(e1, 110, 0, true));
        assertEquals("motor_busy", c.snapshot(110).blocked());

        // First free tick (111, before next 10-tick cadence 120): immediate handoff!
        c.urgent();
        assertFalse(c.continues(e1, 111, 0, false));
        c.released(e1);
        assertTrue(c.selected(e2, 111, 0));
    }

    @Test
    void invalidationReleasesBeforeHysteresisAndNeverRefuses() {
        var e = new StubExecutor();
        var c = chooser(e);
        e.offers = List.of(offer("aquatic", "set_out", null, 80, Tier.ORDINARY, "w"));
        e.commitment = Commitment.HARD;
        c.commit(e, c.nextToStart(e, 100, 0));

        e.valid = false;
        e.offers = List.of();
        assertFalse(c.continues(e, 103, 0, false));
        assertTrue(c.releaseReason(e).startsWith("drive_invalid:"));
        c.released(e);
        assertFalse(c.refusals().refused("set_out"));
    }

    @Test
    void refusalUsesFailureTickFactsAndReopensOnlyWhenFactsChange() {
        var world = new String[]{"regionA"};
        var dynamic = new StubExecutor() {
            @Override List<Desire> poll() {
                polls++;
                return List.of(offer("aquatic", "come_ashore", null, 70, Tier.ORDINARY, () -> world[0]));
            }
        };
        var chooser = chooser(dynamic);

        var chosen = chooser.nextToStart(dynamic, 100, 0);
        chooser.commit(dynamic, chosen);
        // Body travelled from regionA to regionB before failing: refusal must capture regionB, not regionA.
        world[0] = "regionB";
        chooser.failed(dynamic, 120);
        assertFalse(chooser.selected(dynamic, 130, 0), "unchanged failure facts must stay excluded");
        assertFalse(chooser.selected(dynamic, 120 + DriveMath.LAPSE_TICKS - 20, 0), "a fresh refusal holds on unchanged facts");

        // Facts change to regionC -> immediately reopened.
        world[0] = "regionC";
        assertTrue(chooser.selected(dynamic, 120 + DriveMath.LAPSE_TICKS - 10, 0));

        // Pure snapshot never triggers an extra poll.
        int beforeSnapshot = dynamic.polls;
        var snap = chooser.snapshot(120 + DriveMath.LAPSE_TICKS - 5);
        assertNotNull(snap);
        assertEquals(5, snap.age());
        assertEquals(beforeSnapshot, dynamic.polls);
    }

    @Test
    void refusalSamplesLiveFactsEvenWhenOfferDisappearsAtFailure() {
        // Mirrors FirstVoyage: starts at A, moves to B, cooldown hides the offer BEFORE failed() runs, reappears next morning at B.
        var world = new String[]{"A"};
        var eligible = new boolean[]{true};
        var reads = new AtomicInteger();
        Supplier<Object> liveReader = () -> { reads.incrementAndGet(); return world[0]; };
        var dynamic = new StubExecutor() {
            @Override List<Desire> poll() {
                polls++;
                return eligible[0] ? List.of(offer("aquatic", "first_voyage", null, 60, Tier.ORDINARY, liveReader)) : List.of();
            }
        };
        var c = chooser(dynamic);

        assertTrue(c.selected(dynamic, 100, 0));
        var chosen = c.nextToStart(dynamic, 100, 0);
        assertNotNull(chosen);
        assertEquals("A", chosen.desire().world());
        c.commit(dynamic, chosen);

        // Moves to B and cooldown immediately hides the offer before failed() runs.
        world[0] = "B";
        eligible[0] = false;
        int readsBeforeFail = reads.get();
        c.failed(dynamic, 150);
        assertEquals(readsBeforeFail + 1, reads.get(), "failed() must sample the live fact reader exactly once");

        // Next morning cooldown lifts while body is still at B: MUST remain refused (never reopened on unchanged failure facts B).
        eligible[0] = true;
        assertFalse(c.selected(dynamic, 3_000, 0), "reappearing at failure facts B must stay refused");

        // Moving back to admission facts A differs from failure facts B -> reopens cleanly.
        world[0] = "A";
        assertTrue(c.selected(dynamic, 24_010, 0), "moving away from failure facts B must reopen");
    }

    @Test
    void refusalsNeverEvictUnrelatedChoiceAfterSixtyFourFailures() {
        var refusals = new DriveMath.Refusals();
        for (int i = 0; i < 70; i++) {
            refusals.refuse(new DriveMath.Key("aquatic", "forage", "item-" + i), "region-" + i);
        }
        var oldest = new DriveMath.Key("aquatic", "forage", "item-0");
        assertTrue(refusals.refused(oldest, "region-0"), "65th+ refusal must never evict an unrelated earlier refusal");
        assertFalse(refusals.admits(oldest, "region-0"));
        assertTrue(refusals.admits(oldest, "region-changed"), "changed facts lift only that choice");
    }

    @Test
    void aRefusalAlsoLapsesWhenTheWantHasGrownOrItIsOld() {
        var refusals = new DriveMath.Refusals();
        var key = new DriveMath.Key("predator", "hunt", "prey");
        refusals.refuse(key, "branch", 50, 1000);
        assertFalse(refusals.admits(key, "branch", 50 + DriveMath.LAPSE_RISE - 1, 1000 + DriveMath.LAPSE_TICKS - 1));
        assertTrue(refusals.admits(key, "branch", 50 + DriveMath.LAPSE_RISE, 1100), "a hungrier body tries again");
        refusals.refuse(key, "branch", 65, 1100);
        assertFalse(refusals.admits(key, "branch", 70, 1200), "the next failure records the stronger want");
        assertTrue(refusals.admits(key, "branch", 65, 1100 + DriveMath.LAPSE_TICKS), "old news lapses");
    }

    @Test
    void nextToStartRevalidatesFreshAndConfirmsExactKey() {
        var version = new AtomicInteger(1);
        var e = new StubExecutor() {
            List<Desire> current = List.of();
            @Override List<Desire> poll() {
                polls++;
                return current;
            }
        };
        var c = chooser(e);

        // 1. Offer vanishes between selected() and nextToStart() (before 10-tick cadence): must not return stale cached offer.
        e.current = List.of(Desire.offer("aquatic", "rescue", "inc-1", 95, 0, Tier.URGENT, () -> "w1", () -> "v" + version.get()));
        assertTrue(c.selected(e, 100, 0));
        e.current = List.of();
        assertNull(c.nextToStart(e, 102, 0), "vanished offer must return null without using cached offer");

        // 2. Winning key changes between selected() and nextToStart(): must reject mismatching key before factory side effects.
        e.current = List.of(Desire.offer("aquatic", "rescue", "inc-1", 95, 0, Tier.URGENT, () -> "w1", () -> "v1"));
        c.urgent();
        assertTrue(c.selected(e, 104, 0));
        e.current = List.of(Desire.offer("aquatic", "cruise", null, 30, 0, Tier.ORDINARY, () -> "w1", () -> "v1"));
        assertNull(c.nextToStart(e, 106, 0), "changed key must not silently start an unconfirmed offer");
        assertTrue(c.selected(e, 108, 0));
        var cruise = c.nextToStart(e, 108, 0);
        assertNotNull(cruise);
        assertEquals("cruise", cruise.key().intentId());

        // 3. Same key still wins after delay: returns the FRESH revalidated offer, not the cached one from selection.
        version.set(1);
        e.current = List.of(Desire.offer("aquatic", "rescue", "inc-2", 95, 0, Tier.URGENT, () -> "w2", () -> "v" + version.get()));
        c.urgent();
        assertTrue(c.selected(e, 120, 0));
        version.set(2);
        e.current = List.of(Desire.offer("aquatic", "rescue", "inc-2", 95, 0, Tier.URGENT, () -> "w2", () -> "v" + version.get()));
        var fresh = c.nextToStart(e, 122, 0);
        assertNotNull(fresh);
        assertEquals("v2", fresh.desire().why());

        // 4. Same-executor switch revalidates against the existing ranking (no pending bridge): succeeds when intact, rejects if cleanup invalidated it.
        c.commit(e, fresh);
        e.current = List.of(
                Desire.offer("aquatic", "rescue", "inc-2", 50, 0, Tier.URGENT, () -> "w2", () -> "v2"),
                Desire.offer("aquatic", "come_ashore", null, 90, 0, Tier.URGENT, () -> "w2", () -> "storm1"));
        c.urgent();
        assertTrue(c.continues(e, 124, 0, false));
        assertNotNull(c.shouldRelease(e, 124, 0, false));
        c.released(e);
        // Cleanup changes winner away from come_ashore: rejected before starting an unconfirmed key.
        e.current = List.of(Desire.offer("aquatic", "cruise", null, 30, 0, Tier.ORDINARY, () -> "w2", () -> "c1"));
        assertNull(c.nextToStart(e, 124, 0));
        // When the same switched key still wins after release, fresh offer is returned.
        e.current = List.of(Desire.offer("aquatic", "come_ashore", null, 90, 0, Tier.URGENT, () -> "w2", () -> "storm2"));
        c.urgent();
        assertTrue(c.selected(e, 126, 0));
        var switched = c.nextToStart(e, 126, 0);
        assertNotNull(switched);
        assertEquals("come_ashore", switched.key().intentId());
        assertEquals("storm2", switched.desire().why());
    }

    @Test
    void evaluationIsStaggeredAndStaysDueAfterAMissedPoll() {
        assertTrue(DriveMath.due(0, Long.MIN_VALUE, 0));
        assertTrue(DriveMath.due(100, Long.MIN_VALUE, 7));
        for (int id = 0; id < DriveMath.EVALUATE_EVERY; id++) {
            long deadline = id == 0 ? 110 : 100 + id;
            assertFalse(DriveMath.due(deadline - 1, 100, id));
            assertTrue(DriveMath.due(deadline, 100, id));
            assertTrue(DriveMath.due(deadline + 1, 100, id));
            assertTrue(DriveMath.due(deadline + 100, 100, id));
            assertFalse(DriveMath.due(deadline, deadline, id));
        }
        assertFalse(DriveMath.due(-6, -10, 5));
        assertTrue(DriveMath.due(-5, -10, 5));
    }

    @ParameterizedTest
    @ValueSource(longs = {100, 101})
    void idleGoalPollingEveryOtherTickCannotStarveEvaluation(long firstTick) {
        for (int id : new int[] {5, 6}) {
            long evaluatedAt = firstTick;
            int evaluations = 0;
            for (int tickCount = 2; tickCount <= 1001; tickCount++) {
                long now = firstTick + tickCount - 1;
                if ((tickCount + id) % 2 == 0 && DriveMath.due(now, evaluatedAt, id)) {
                    evaluatedAt = now;
                    evaluations++;
                }
            }
            assertEquals(100, evaluations, "firstTick=" + firstTick + " entityId=" + id);
        }
    }

    @Test
    void everyTickPollingKeepsTenBodiesOnDistinctPhases() {
        var phases = new HashSet<Long>();
        for (int id = 0; id < 10; id++) {
            long evaluatedAt = 100;
            int evaluations = 0;
            for (long now = 101; now <= 130; now++) {
                if (!DriveMath.due(now, evaluatedAt, id)) continue;
                if (evaluations == 0) assertTrue(phases.add(now % 10), "duplicate phase for entityId=" + id);
                else assertEquals(10, now - evaluatedAt, "period for entityId=" + id);
                evaluatedAt = now;
                evaluations++;
            }
            assertEquals(3, evaluations, "entityId=" + id);
        }
        assertEquals(10, phases.size());
    }

    @Test
    void whyReasonIsCapturedAtEvaluationTime() {
        var counter = new AtomicInteger(1);
        var d = Desire.offer("aquatic", "cruise", null, 30, 0, Tier.ORDINARY, () -> "w", () -> "n=" + counter.getAndIncrement());
        assertEquals("n=1", d.why());
        assertEquals("n=1", d.why());
        assertEquals(2, counter.get());
    }

    @Test
    void urgentTierFormatPreservesScoreAndReasonSyntax() {
        var ashore = Desire.offer("aquatic", "come_ashore", null, 70, 0, Tier.URGENT, () -> "w", () -> "weather=70 rain=true");
        var cruise = Desire.offer("aquatic", "cruise", null, 30, 0, Tier.ORDINARY, () -> "w", () -> "energy=100");
        var emptyUrgent = Desire.offer("aquatic", "rescue", "inc#1", 95, 0, Tier.URGENT, () -> "w", null);
        var o1 = new Chooser.Offer<>("aq", ashore, 70);
        var o2 = new Chooser.Offer<>("aq", cruise, 30);
        var o3 = new Chooser.Offer<>("aq", emptyUrgent, 95);
        assertEquals("aquatic:come_ashore:70(tier=urgent weather=70 rain=true)", Chooser.formatOffer(o1));
        assertEquals("aquatic:cruise:30(energy=100)", Chooser.formatOffer(o2));
        assertEquals("aquatic:rescue@inc#1:95(tier=urgent)", Chooser.formatOffer(o3));
        assertEquals("[come_ashore:70!urgent, cruise:30, rescue@inc#1:95!urgent]", Chooser.formatTop(List.of(o1, o2, o3)));
    }

    @Test
    void weightLookupSeesOfferTier() {
        var exec = new StubExecutor();
        exec.offers = List.of(
                offer("forage", "grab", "a", 50, Tier.ORDINARY, "w"),
                offer("forage", "grab", "b", 50, Tier.URGENT, "w"));
        var c = new Chooser<StubExecutor>(StubExecutor::poll,
                d -> d.tier() == Tier.ORDINARY ? 0.2 : 1.0, e -> e.commitment, e -> e.valid, e -> e.busy, null);
        c.bind(List.of(exec));
        assertTrue(c.selected(exec, 100, 1));
        var snap = c.snapshot(100);
        var ordinary = snap.offers().stream().filter(o -> o.tier() == Tier.ORDINARY).findFirst().orElseThrow();
        var urgent = snap.offers().stream().filter(o -> o.tier() == Tier.URGENT).findFirst().orElseThrow();
        assertEquals(10.0, ordinary.score(), 1e-9);
        assertEquals(50.0, urgent.score(), 1e-9);
    }

    @Test
    void holdTraitsProgressAndUrgentMarginScalePersistence() {
        var calm = new DriveMath.Hold(90, 90, 0.0, 20, true);
        var impulsive = new DriveMath.Hold(10, 10, 0.0, 20, false);
        assertTrue(DriveMath.minHoldTicks(Commitment.SOFT, calm) > DriveMath.minHoldTicks(Commitment.SOFT, impulsive));
        assertTrue(DriveMath.sustainEvaluations(calm) > DriveMath.sustainEvaluations(impulsive));
        assertEquals(DriveMath.SUSTAIN_EVALUATIONS, DriveMath.sustainEvaluations(DriveMath.Hold.NEUTRAL));

        // During minHoldTicks, non-adjacent ordinary lures hold back a SOFT commitment while aside==0 still switches.
        assertEquals(DriveMath.Verdict.HOLD, DriveMath.verdict(Tier.ORDINARY, 95, 0.5, Tier.ORDINARY, 40, Commitment.SOFT, calm));
        assertEquals(DriveMath.Verdict.SWITCH, DriveMath.verdict(Tier.ORDINARY, 95, 0, Tier.ORDINARY, 40, Commitment.SOFT, calm));

        // Progress increases hold strength on ordinary distant lures; urgent offers still preempt strictly by score (keep_off 88 < retreat 90 < kin 95).
        var fresh = new DriveMath.Hold(50, 50, 0.0, Long.MAX_VALUE, false);
        var nearlyDone = new DriveMath.Hold(50, 50, 1.0, Long.MAX_VALUE, false);
        assertEquals(DriveMath.Verdict.SWITCH, DriveMath.verdict(Tier.ORDINARY, 65, 0.5, Tier.ORDINARY, 40, Commitment.SOFT, fresh));
        assertEquals(DriveMath.Verdict.HOLD, DriveMath.verdict(Tier.ORDINARY, 65, 0.5, Tier.ORDINARY, 40, Commitment.SOFT, nearlyDone));

        // Urgent offers always interrupt weaker urgent offers (no margin cap that blocks rescue/flight/protection).
        var stubborn = new DriveMath.Hold(100, 100, 1.0, Long.MAX_VALUE, true);
        assertEquals(DriveMath.Verdict.SWITCH, DriveMath.verdict(Tier.URGENT, 95, 1, Tier.URGENT, 88, Commitment.NONE, stubborn));
        assertEquals(DriveMath.Verdict.SWITCH, DriveMath.verdict(Tier.URGENT, 90, 1, Tier.URGENT, 88, Commitment.NONE, stubborn));
        assertEquals(DriveMath.Verdict.SWITCH, DriveMath.verdict(Tier.URGENT, 95, 1, Tier.URGENT, 93, Commitment.SOFT, stubborn));
        assertEquals(DriveMath.Verdict.SWITCH, DriveMath.verdict(Tier.URGENT, 96, 1, Tier.URGENT, 93, Commitment.HARD, stubborn));
        assertEquals(DriveMath.Verdict.HOLD, DriveMath.verdict(Tier.URGENT, 93, 1, Tier.URGENT, 93, Commitment.HARD, stubborn));
        assertEquals(0.0, DriveMath.wayCovered(0.0, 5.0), 1e-9);
        assertEquals(0.0, DriveMath.wayCovered(10.0, 12.0), 1e-9);
        assertEquals(0.6, DriveMath.wayCovered(10.0, 4.0), 1e-9);
        assertEquals(1.0, DriveMath.wayCovered(10.0, 0.0), 1e-9);
    }

    @Test
    void urgentThresholdJitterDoesNotDropHeldUrgentWorkDuringMinHold() {
        var e1 = new StubExecutor();
        var e2 = new StubExecutor();
        e1.commitment = Commitment.SOFT;
        var c = new Chooser<StubExecutor>(StubExecutor::poll, d -> 1.0, e -> e.commitment, e -> e.valid, e -> e.busy, null,
                (o, heldTicks) -> new DriveMath.Hold(50, 50, 0.2, heldTicks, true));
        c.bind(List.of(e1, e2));
        e1.offers = List.of(offer("person", "keep_off", "p1", 70, Tier.URGENT, "w"));
        assertTrue(c.selected(e1, 100, 0));
        c.commit(e1, c.nextToStart(e1, 100, 0));

        // Offer briefly vanishes while executor remains valid during minHold: ordinary contender cannot steal it.
        e1.offers = List.of();
        e2.offers = List.of(offer("forage", "graze", null, 40, Tier.ORDINARY, "w"));
        assertTrue(c.continues(e1, 120, 0, false));
        assertNull(c.shouldRelease(e1, 120, 0, false));

        // A live urgent offer (even lower-scoring than the vanished one) still preempts immediately.
        e2.offers = List.of(offer("family", "first_meal", null, 45, Tier.URGENT, "w"));
        assertFalse(c.continues(e1, 130, 0, false));
        assertEquals("drive_switch:family:first_meal", c.releaseReason(e1));
    }
}
