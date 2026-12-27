package io.github.longshou.mcyukkuri.intent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** Pure JUnit tests for {@link ExecutorGate}: winner-only admission, zero commit by a loser, release and handoff on switch. */
class ExecutorGateTest {
    private static final class Stub implements ExecutorGate.Body<Stub> {
        final String name;
        final List<String> log = new ArrayList<>();
        List<Desire> offers = List.of();
        Commitment commitment = Commitment.NONE;
        boolean valid = true;
        boolean busy = false;
        boolean canCommit = true;
        boolean acceptBegin = true;
        boolean refusesWhenDeclined = false;
        boolean active = false;
        ExecutorGate.Step nextStep = ExecutorGate.Step.RUNNING;
        ExecutorGate<Stub> gate;

        Stub(String name) { this.name = name; }

        void attach(ExecutorGate.Port<Stub> port) { gate = new ExecutorGate<>(this, () -> port, this); }

        @Override public boolean canCommit() { return canCommit; }

        @Override public boolean refusesWhenDeclined() { return refusesWhenDeclined; }

        @Override public boolean begin(Chooser.Offer<Stub> offer) {
            log.add("begin:" + offer.key());
            if (!acceptBegin) return false;
            active = true;
            return true;
        }

        @Override public ExecutorGate.Step advance() {
            log.add("tick");
            return nextStep;
        }

        @Override public void end(String reason) {
            log.add("end:" + reason);
            active = false;
        }

        @Override public boolean busy() { return busy; }
    }

    private static Desire offer(String domain, String id, Object target, double desire, Tier tier, Supplier<Object> world) {
        return Desire.offer(domain, id, target, desire, 0, tier, world, () -> id);
    }

    private static ExecutorGate.Port<Stub> port(Chooser<Stub> chooser, AtomicLong clock, AtomicBoolean busy) {
        return new ExecutorGate.Port<>() {
            @Override public boolean selected(Stub e) { return chooser.selected(e, now(), 0); }
            @Override public boolean continues(Stub e) { return chooser.continues(e, now(), 0, motorBusy()); }
            @Override public String shouldRelease(Stub e) { return chooser.shouldRelease(e, now(), 0, motorBusy()); }
            @Override public String releaseReason(Stub e) { return chooser.releaseReason(e); }
            @Override public Chooser.Offer<Stub> nextToStart(Stub e) { return chooser.nextToStart(e, now(), 0); }
            @Override public void commit(Stub e, Chooser.Offer<Stub> offer) { chooser.commit(e, offer); }
            @Override public void released(Stub e) { chooser.released(e); }
            @Override public void failed(Stub e) { chooser.failed(e, now()); }
            @Override public void refuse(Chooser.Offer<Stub> offer) { chooser.refuse(offer); }
            @Override public void urgent() { chooser.urgent(); }
            @Override public boolean motorBusy() { return busy.get(); }
            @Override public long now() { return clock.get(); }
            @Override public Chooser.Offer<Stub> held() { return chooser.held(); }
        };
    }

    private static Chooser<Stub> wire(AtomicLong clock, AtomicBoolean motorBusy, Stub... stubs) {
        var chooser = new Chooser<Stub>(s -> s.offers, d -> 1.0, s -> s.commitment, s -> s.valid, s -> s.busy, null);
        chooser.bind(List.of(stubs));
        var port = port(chooser, clock, motorBusy);
        for (var s : stubs) s.attach(port);
        return chooser;
    }

    @Test
    void onlyChooserWinnerAdmitsAndHeldBlocksOtherExecutors() {
        var clock = new AtomicLong(100);
        var motorBusy = new AtomicBoolean(false);
        var high = new Stub("high");
        var low = new Stub("low");
        var chooser = wire(clock, motorBusy, high, low);

        high.offers = List.of(offer("daily", "sing", null, 30, Tier.ORDINARY, () -> "w"));
        low.offers = List.of(offer("social", "reconcile", "peer1", 60, Tier.ORDINARY, () -> "w"));

        // Only the chooser's winner asks vanilla for flags, even though high is registered first.
        assertFalse(high.gate.canUse(true));
        assertTrue(low.gate.canUse(true));
        assertNull(chooser.held(), "admission must commit nothing");
        assertTrue(low.log.isEmpty());

        low.gate.start();
        assertNull(chooser.held(), "start must commit nothing");
        assertFalse(low.gate.committed());
        assertTrue(low.log.isEmpty());

        // First surviving tick commits and takes its first step.
        low.gate.tick(true);
        assertTrue(low.gate.committed());
        assertNotNull(chooser.held());
        assertEquals(List.of("begin:social:reconcile@peer1", "tick"), low.log);

        // While low holds committed work, high cannot admit even if high now outscores low (before sustain).
        high.offers = List.of(offer("daily", "nuzzle", "peer2", 90, Tier.ORDINARY, () -> "w"));
        clock.set(110);
        assertTrue(low.gate.canContinueToUse(true));
        assertFalse(high.gate.canUse(true), "held choice must block non-holding executor admission");
    }

    @Test
    void samePassDisplacedLoserCommitsNothingAndStopIsIgnored() {
        var clock = new AtomicLong(100);
        var motorBusy = new AtomicBoolean(false);
        var daily = new Stub("daily");
        var chooser = wire(clock, motorBusy, daily);

        daily.offers = List.of(offer("daily", "sing", null, 50, Tier.ORDINARY, () -> "w"));
        assertTrue(daily.gate.canUse(true));
        daily.gate.start();
        assertTrue(daily.gate.isInterruptable(false), "uncommitted entrant must always be interruptible");

        // Another vanilla Goal (e.g. a higher-priority reflex) displaces daily in the same admission pass before tick().
        daily.gate.stop();
        assertFalse(daily.gate.committed());
        assertNull(chooser.held());
        assertTrue(daily.log.isEmpty(), "displaced same-pass loser must spend nothing and ignore stop");
    }

    @Test
    void vanishedWinnerBetweenAdmissionAndFirstTickCommitsNothing() {
        var clock = new AtomicLong(100);
        var motorBusy = new AtomicBoolean(false);
        var daily = new Stub("daily");
        var chooser = wire(clock, motorBusy, daily);

        daily.offers = List.of(offer("daily", "sing", null, 50, Tier.ORDINARY, () -> "w"));
        assertTrue(daily.gate.canUse(true));
        daily.gate.start();

        // Condition vanished before tick() ran: nextToStart revalidation rejects it cleanly.
        daily.offers = List.of();
        daily.gate.tick(true);
        assertFalse(daily.gate.committed());
        assertNull(chooser.held());
        assertTrue(daily.log.isEmpty());

        // Next full pass releases vanilla flags with no side effects.
        clock.set(102);
        assertFalse(daily.gate.canContinueToUse(true));
        daily.gate.stop();
        assertTrue(daily.log.isEmpty());
    }

    @Test
    void deferredDailyStartWaitsForFullPassAndThenYieldsToVanillaOrder() {
        var clock = new AtomicLong(100);
        var daily = new Stub("daily");
        var chooser = wire(clock, new AtomicBoolean(false), daily);
        daily.offers = List.of(offer("daily", "sing", null, 30, Tier.ORDINARY, () -> "w"));
        daily.canCommit = false;
        assertTrue(daily.gate.canUse(true));
        daily.gate.start();
        daily.gate.tick(true);
        daily.canCommit = true;
        clock.incrementAndGet();
        daily.gate.tick(true);
        assertTrue(daily.log.isEmpty(), "an update-only tick cannot acquire a new choice");
        clock.incrementAndGet();
        assertTrue(daily.gate.canContinueToUse(true));
        daily.gate.tick(true);
        assertTrue(daily.gate.committed());
        assertTrue(daily.gate.isInterruptable(true), "ordinary leisure yields its flags to an accepted order");
        daily.gate.stop();
        assertNull(chooser.held());
        assertEquals(List.of("begin:daily:sing", "tick", "end:goal_stop"), daily.log);
    }

    @Test
    void crossExecutorSwitchReleasesInCleanupAndAdmitsWinnerSamePass() {
        var clock = new AtomicLong(100);
        var motorBusy = new AtomicBoolean(false);
        var daily = new Stub("daily");
        var kindness = new Stub("kindness");
        var chooser = wire(clock, motorBusy, daily, kindness);

        daily.offers = List.of(offer("daily", "sing", null, 30, Tier.ORDINARY, () -> "w"));
        assertTrue(daily.gate.canUse(true));
        daily.gate.start();
        daily.gate.tick(true);
        assertTrue(daily.gate.committed());

        // Urgent offer on kindness preempts daily immediately on the next full pass cleanup.
        kindness.offers = List.of(offer("kindness", "bite", "orphan", 90, Tier.URGENT, () -> "w"));
        clock.set(110);
        assertFalse(daily.gate.canContinueToUse(true), "cross-executor switch must fail continuation to free vanilla flags");
        daily.gate.stop();
        assertFalse(daily.gate.committed());
        assertNull(chooser.held());
        assertTrue(daily.log.getLast().startsWith("end:drive_switch:kindness:bite@orphan"));

        // Same full pass: kindness admits, starts, and commits on its surviving tick.
        assertTrue(kindness.gate.canUse(true));
        kindness.gate.start();
        kindness.gate.tick(true);
        assertTrue(kindness.gate.committed());
        assertEquals(List.of("begin:kindness:bite@orphan", "tick"), kindness.log);
    }

    @Test
    void sameExecutorSwitchHandsOffInTickWithoutDroppingFlags() {
        var clock = new AtomicLong(100);
        var motorBusy = new AtomicBoolean(false);
        var daily = new Stub("daily");
        var chooser = wire(clock, motorBusy, daily);

        daily.offers = List.of(offer("daily", "sing", null, 30, Tier.ORDINARY, () -> "w"));
        assertTrue(daily.gate.canUse(true));
        daily.gate.start();
        daily.gate.tick(true);

        // Urgent player-invited dance on the SAME executor switches without dropping vanilla flags.
        daily.offers = List.of(
                offer("daily", "sing", null, 30, Tier.ORDINARY, () -> "w"),
                offer("daily", "dance", "owner", 90, Tier.URGENT, () -> "w"));
        clock.set(110);
        assertTrue(daily.gate.canContinueToUse(true), "same-executor switch keeps vanilla flags");
        daily.gate.tick(true);
        assertTrue(daily.gate.committed());
        assertEquals("daily:dance@owner", chooser.held().key().toString());
        assertEquals(List.of("begin:daily:sing", "tick", "end:drive_switch:daily:dance@owner", "begin:daily:dance@owner", "tick"), daily.log);
    }

    @Test
    void failureCleansUpBeforeChooserRefusalAndReopensOnChangedFacts() {
        var clock = new AtomicLong(100);
        var motorBusy = new AtomicBoolean(false);
        var world = new String[]{"spotA"};
        var kind = new Stub("kindness");

        // Offer reader checks !kind.active (simulating real executors that check idle state during offers).
        var cleanReRank = new AtomicBoolean(false);
        var chooser = new Chooser<Stub>(s -> {
            if (s == kind && !s.active) cleanReRank.set(true);
            return s.active ? List.of() : List.of(offer("kindness", "company", "weak", 55, Tier.ORDINARY, () -> world[0]));
        }, d -> 1.0, s -> s.commitment, s -> s.valid, s -> s.busy, null);
        chooser.bind(List.of(kind));
        kind.attach(port(chooser, clock, motorBusy));

        assertTrue(kind.gate.canUse(true));
        kind.gate.start();
        kind.gate.tick(true);
        assertTrue(kind.active);

        // Body moved to spotB and step fails: end() must run BEFORE failed() triggers re-evaluation.
        world[0] = "spotB";
        kind.nextStep = ExecutorGate.Step.FAILED;
        cleanReRank.set(false);
        clock.set(105);
        kind.gate.tick(true);
        assertFalse(kind.gate.committed());
        assertFalse(kind.active);
        assertTrue(cleanReRank.get(), "body.end() must clear active state before chooser.failed() re-evaluates");
        assertTrue(chooser.refusals().refused(new DriveMath.Key("kindness", "company", "weak"), "spotB"));

        // Unchanged facts keep it refused; changed facts reopen immediately.
        clock.set(120);
        assertFalse(kind.gate.canContinueToUse(true));
        world[0] = "spotC";
        clock.set(130);
        assertTrue(kind.gate.canUse(true));
    }

    @Test
    void declinedBeginIsRefusedAndReopensOnChangedFacts() {
        var clock = new AtomicLong(100);
        var motorBusy = new AtomicBoolean(false);
        var world = new String[]{"spotA"};
        var life = new Stub("life");
        life.refusesWhenDeclined = true;
        life.acceptBegin = false;
        var chooser = new Chooser<Stub>(s -> List.of(offer("life", "drink", null, 50, Tier.ORDINARY, () -> world[0])),
                d -> 1.0, s -> s.commitment, s -> s.valid, s -> s.busy, null);
        chooser.bind(List.of(life));
        life.attach(port(chooser, clock, motorBusy));

        assertTrue(life.gate.canUse(true));
        life.gate.start();
        life.gate.tick(true);
        // begin returned false: nothing committed, and the want is refused on the facts it was declined on.
        assertFalse(life.gate.committed());
        assertNull(chooser.held());
        assertTrue(chooser.refusals().refused(new DriveMath.Key("life", "drink", null), "spotA"));

        // Unchanged facts keep it refused; changed facts reopen it for the next evaluation.
        clock.set(120);
        assertFalse(life.gate.canUse(true));
        world[0] = "spotB";
        clock.set(130);
        assertTrue(life.gate.canUse(true));
    }

    @Test
    void busyPhysicalStretchDefersReleaseUntilFree() {
        var clock = new AtomicLong(100);
        var motorBusy = new AtomicBoolean(false);
        var leave = new Stub("leave");
        var other = new Stub("other");
        var chooser = wire(clock, motorBusy, leave, other);

        leave.offers = List.of(offer("host", "leave_host", "hat1", 90, Tier.URGENT, () -> "w"));
        assertTrue(leave.gate.canUse(true));
        leave.gate.start();
        leave.gate.tick(true);

        // Mid-hop: motor is busy and eligibility turns false (e.g. airborne). Gate must keep running and be uninterruptible.
        motorBusy.set(true);
        leave.valid = false;
        clock.set(102);
        assertTrue(leave.gate.canContinueToUse(false));
        assertFalse(leave.gate.isInterruptable(true));
        leave.gate.tick(false);
        assertTrue(leave.gate.committed());

        // Hop lands: releases cleanly on the next pass.
        motorBusy.set(false);
        clock.set(104);
        assertFalse(leave.gate.canContinueToUse(false));
        leave.gate.stop();
        assertFalse(leave.gate.committed());
        assertNull(chooser.held());
    }

    @Test
    void sameExecutorUrgentOfferPreemptsSoftWorkOnSameTick() {
        var clock = new AtomicLong(100);
        var motorBusy = new AtomicBoolean(false);
        var aquatic = new Stub("aquatic");
        var chooser = wire(clock, motorBusy, aquatic);

        var setOut = offer("aquatic", "set_out", null, 60, Tier.ORDINARY, () -> "shore");
        var labour = offer("aquatic", "come_ashore", null, 75, Tier.URGENT, () -> "labour");
        aquatic.commitment = Commitment.SOFT;
        aquatic.offers = List.of(setOut);

        assertTrue(aquatic.gate.canUse(true));
        aquatic.gate.start();
        aquatic.gate.tick(true);
        assertEquals(setOut.key(), chooser.held().key());

        // Labour falls due as an urgent offer on the same executor: it must end set_out and begin come_ashore on the same tick.
        aquatic.offers = List.of(setOut, labour);
        chooser.urgent();
        clock.set(101);
        assertTrue(aquatic.gate.canContinueToUse(true));
        aquatic.log.clear();
        aquatic.gate.tick(true);
        assertEquals(List.of("end:drive_switch:aquatic:come_ashore", "begin:aquatic:come_ashore", "tick"), aquatic.log);
        assertEquals(labour.key(), chooser.held().key());
    }

    @Test
    void keepRunningOrUsesStillValidWhenCommittedAndCanStartWhenIdle() {
        var stillValidCalls = new AtomicLong();
        var canStartCalls = new AtomicLong();
        assertTrue(ExecutorGate.keepRunningOr(true,
                () -> { stillValidCalls.incrementAndGet(); return true; },
                () -> { canStartCalls.incrementAndGet(); return false; }));
        assertEquals(1, stillValidCalls.get());
        assertEquals(0, canStartCalls.get());

        assertFalse(ExecutorGate.keepRunningOr(true,
                () -> { stillValidCalls.incrementAndGet(); return false; },
                () -> { canStartCalls.incrementAndGet(); return true; }));
        assertEquals(2, stillValidCalls.get());
        assertEquals(0, canStartCalls.get());

        assertTrue(ExecutorGate.keepRunningOr(false,
                () -> { stillValidCalls.incrementAndGet(); return false; },
                () -> { canStartCalls.incrementAndGet(); return true; }));
        assertEquals(2, stillValidCalls.get());
        assertEquals(1, canStartCalls.get());

        assertFalse(ExecutorGate.keepRunningOr(false,
                () -> { stillValidCalls.incrementAndGet(); return true; },
                () -> { canStartCalls.incrementAndGet(); return false; }));
        assertEquals(2, stillValidCalls.get());
        assertEquals(2, canStartCalls.get());
    }

    @Test
    void defaultRefusesWhenDeclinedIsFalse() {
        var plain = new ExecutorGate.Body<Stub>() {
            @Override public boolean begin(Chooser.Offer<Stub> offer) { return false; }
            @Override public ExecutorGate.Step advance() { return ExecutorGate.Step.DONE; }
            @Override public void end(String reason) {}
        };
        assertFalse(plain.refusesWhenDeclined(), "critical wants with transient begin() failures must retry by default");
    }

    @Test
    void crossExecutorSwitchEndsIncumbentBeforeChallengerBegins() {
        var clock = new AtomicLong(100);
        var motorBusy = new AtomicBoolean(false);
        var a = new Stub("a");
        var b = new Stub("b");
        var chooser = wire(clock, motorBusy, a, b);

        a.offers = List.of(offer("family", "follow", null, 50, Tier.ORDINARY, () -> "w"));
        assertTrue(a.gate.canUse(true));
        a.gate.start();
        a.gate.tick(true);
        assertEquals("family:follow", chooser.held().key().toString());
        a.log.clear();

        // Urgent challenger triggers cross-executor release without pre-starting b before a ends (no two active goals, no pending bridge).
        b.offers = List.of(offer("kin", "protect", "c1", 95, Tier.URGENT, () -> "w"));
        chooser.urgent();
        clock.set(110);
        assertFalse(a.gate.canContinueToUse(true));
        assertFalse(b.active, "challenger must never begin while incumbent is still running");
        assertTrue(b.log.isEmpty());
        a.gate.stop();
        assertEquals(List.of("end:drive_switch:kin:protect@c1"), a.log);
        assertFalse(a.active);

        // Next admission admits b cleanly and commits on its surviving tick.
        assertTrue(b.gate.canUse(true));
        assertFalse(b.active, "admission must commit nothing");
        b.gate.start();
        b.gate.tick(true);
        assertEquals("kin:protect@c1", chooser.held().key().toString());
        assertEquals(List.of("begin:kin:protect@c1", "tick"), b.log);
    }

    @Test
    void optInRefusesDeclinedOfferUntilFactsChangeWhileDefaultRetries() {
        var clock = new AtomicLong(100);
        var motorBusy = new AtomicBoolean(false);
        var optIn = new Stub("optIn");
        optIn.refusesWhenDeclined = true;
        optIn.acceptBegin = false;
        String[] world = {"spot1"};
        var chooser = wire(clock, motorBusy, optIn);

        optIn.offers = List.of(offer("life", "rest", null, 80, Tier.ORDINARY, () -> world[0]));
        assertTrue(optIn.gate.canUse(true));
        optIn.gate.start();
        optIn.gate.tick(true);
        assertTrue(chooser.refusals().refused(new DriveMath.Key("life", "rest", null), "spot1"));
        clock.set(110);
        assertFalse(optIn.gate.canUse(true), "opt-in declined offer stays excluded while facts are unchanged");

        world[0] = "spot2";
        optIn.offers = List.of(offer("life", "rest", null, 80, Tier.ORDINARY, () -> world[0]));
        optIn.acceptBegin = true;
        clock.set(120);
        assertTrue(optIn.gate.canUse(true), "changed facts reopen the opt-in offer");

        // Default (refusesWhenDeclined == false) does not refuse a transient decline on unchanged facts.
        var clock2 = new AtomicLong(200);
        var critical = new Stub("critical");
        critical.acceptBegin = false;
        var chooser2 = wire(clock2, motorBusy, critical);
        critical.offers = List.of(offer("pet", "command", "owner", 70, Tier.URGENT, () -> "same"));
        assertTrue(critical.gate.canUse(true));
        critical.gate.start();
        critical.gate.tick(true);
        assertFalse(chooser2.refusals().refused(new DriveMath.Key("pet", "command", "owner"), "same"));
        critical.acceptBegin = true;
        clock2.set(201);
        assertTrue(critical.gate.canUse(true));
        critical.gate.start();
        critical.gate.tick(true);
        assertEquals("pet:command@owner", chooser2.held().key().toString());
    }
}
