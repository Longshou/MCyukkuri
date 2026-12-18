package io.github.longshou.mcyukkuri.intent;

import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Reason;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The switch budget counts one failure once, excludes parent methods without double-charging, and keys retries on physical facts. */
class AttemptsTest {
    private static Method method(String id) {
        return new Method() {
            @Override public String id() { return id; }
            @Override public Feasibility applicable() { return Feasibility.pass(); }
            @Override public Set<Reason> reduces() { return Set.of(); }
            @Override public Step next() { return null; }
        };
    }

    @Test
    void oneFailureCountsOnceUnderItsSignature() {
        Attempts attempts = new Attempts();
        Method walk = method("walk_closer");
        attempts.fail(walk, Reason.TOO_FAR, 0.4, WorldSignature.NONE);
        assertEquals(1, attempts.used());
        assertEquals(5, attempts.remaining());
        assertTrue(attempts.excluded(walk, WorldSignature.NONE));
        assertFalse(attempts.excluded(method("hop_from_here"), WorldSignature.NONE));
    }

    @Test
    void childExhaustionExcludesParentMethodWithoutChargingTwice() {
        Attempts child = new Attempts(2);
        Attempts parent = new Attempts(2);
        WorldSignature sig = WorldSignature.of(1, 64, 1, 2, 64, 1, Set.of(42));
        Method childStep = method("walk_to_brim");
        Method parentViaChild = method("sub_fetch");
        Method parentAlt = method("carry_other_way");

        child.fail(childStep, Reason.NO_ROOM, 0.25, sig);
        assertEquals(1, child.used());

        // Parent propagates the child's terminal failure: excluded under sig, zero charge to parent budget, alternate still allowed.
        Attempts.Failure terminal = child.last();
        parent.exclude(parentViaChild, terminal.reason(), terminal.shortfall(), sig);
        assertEquals(0, parent.used(), "child failure must not be charged a second time on the parent");
        assertEquals(2, parent.remaining());
        assertTrue(parent.excluded(parentViaChild, sig));
        assertFalse(parent.excluded(parentAlt, sig));
        assertEquals("[NO_ROOM:0.25]", parent.describe());
    }

    @Test
    void lastReturnsActualFinalFailureNotDeduplicatedSummaryEnd() {
        Attempts attempts = new Attempts();
        attempts.fail(method("a"), Reason.NO_ROOM, 0.5, WorldSignature.NONE);
        attempts.fail(method("b"), Reason.TOO_FAR, 0.4, WorldSignature.NONE);
        attempts.fail(method("c"), Reason.NO_ROOM, 0.1, WorldSignature.NONE);
        // Deduplicated reasons() keeps NO_ROOM first and TOO_FAR last, while last() preserves the actual final failure.
        assertEquals(Reason.TOO_FAR, attempts.reasons().getLast().reason());
        assertEquals(Reason.NO_ROOM, attempts.last().reason());
        assertEquals(0.1, attempts.last().shortfall(), 1E-9);
    }

    @Test
    void signatureChangesOnPhysicalFactsAndNeverOnTime() {
        Attempts attempts = new Attempts(2);
        Method walk = method("walk_closer");
        WorldSignature here = WorldSignature.of(1.0, 64.0, 2.0, 3.0, 64.0, 2.0, Set.of(7));
        WorldSignature same = WorldSignature.of(1.1, 64.0, 2.0, 3.0, 64.0, 2.0, Set.of(7));
        WorldSignature targetMoved = WorldSignature.of(1.6, 64.0, 2.0, 3.0, 64.0, 2.0, Set.of(7));
        WorldSignature hostMoved = WorldSignature.of(1.0, 64.0, 2.0, 3.6, 64.0, 2.0, Set.of(7));
        WorldSignature blockerCleared = WorldSignature.of(1.0, 64.0, 2.0, 3.0, 64.0, 2.0, Set.of());

        attempts.fail(walk, Reason.NO_PATH, 0, here);
        assertEquals(here, same);
        assertTrue(attempts.excluded(walk, same));
        assertNotEquals(here, targetMoved);
        assertFalse(attempts.excluded(walk, targetMoved));
        assertFalse(attempts.excluded(walk, hostMoved));
        assertFalse(attempts.excluded(walk, blockerCleared));
    }

    @Test
    void incapableStaysExcludedAndSpendsOneSwitch() {
        Attempts attempts = new Attempts(2);
        Method climb = method("climb");
        attempts.incapable(climb, Reason.TOO_HEAVY);
        assertEquals(1, attempts.used());
        assertTrue(attempts.excluded(climb, WorldSignature.NONE));
        assertTrue(attempts.excluded(climb, WorldSignature.of(9, 64, 9, 0, 0, 0, Set.of())));
    }

    @Test
    void budgetRunsOutAtMaxSwitches() {
        Attempts attempts = new Attempts(2);
        attempts.fail(method("a"), Reason.NO_PATH, 0, WorldSignature.NONE);
        attempts.fail(method("b"), Reason.NO_PATH, 0, WorldSignature.NONE);
        assertTrue(attempts.exhausted());
        assertEquals(0, attempts.remaining());
    }

    @Test
    void reasonsAreOneLinePerReasonWithTheLargestShortfall() {
        Attempts attempts = new Attempts();
        attempts.fail(method("a"), Reason.NO_ROOM, 0.1, WorldSignature.NONE);
        attempts.fail(method("b"), Reason.NO_ROOM, 0.35, WorldSignature.NONE);
        attempts.fail(method("c"), Reason.NO_CONTACT, 0.3, WorldSignature.NONE);
        List<Attempts.Failure> reasons = attempts.reasons();
        assertEquals(2, reasons.size());
        assertEquals("[NO_ROOM:0.35, NO_CONTACT:0.3]", attempts.describe());
    }
}
