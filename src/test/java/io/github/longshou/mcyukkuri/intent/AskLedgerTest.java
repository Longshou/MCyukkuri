package io.github.longshou.mcyukkuri.intent;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An accepted ask whose run ran out of ways is offered again, bounded, only for facts no failed run had; success, refusal and cut-off runs never are. */
class AskLedgerTest {
    @SuppressWarnings("rawtypes")
    private static final Function NO_INTENT = body -> null;

    @SuppressWarnings("unchecked")
    private static Ask ask(UUID requester, UUID helper, String incident) {
        return new Ask(requester, helper, NO_INTENT, incident);
    }

    private static final Object HERE = List.of("here"), THERE = List.of("there"), FAR = List.of("far");

    @Test
    void exhaustedRunReopensOnlyForNewFacts() {
        var ledger = new AskLedger();
        var owner = UUID.randomUUID();
        var helper = UUID.randomUUID();
        String id = ledger.open("water#1", owner, "water", 0);
        assertEquals(0L, ledger.openedAt(id));
        assertEquals(Long.MAX_VALUE, ledger.openedAt("missing"));
        assertFalse(ledger.retryable(id, helper, HERE));
        assertTrue(ledger.decide(ask(owner, helper, id), 1, () -> 0.5).accepted());
        ledger.resumed(id, helper);
        assertTrue(ledger.helping(id, helper));
        assertFalse(ledger.retryable(id, helper, THERE));
        ledger.ended(id, helper, "EXHAUSTED");
        ledger.failedAt(id, helper, HERE);
        assertFalse(ledger.helping(id, helper));
        assertFalse(ledger.retryable(id, helper, HERE));
        assertTrue(ledger.retryable(id, helper, THERE));
        ledger.resumed(id, helper);
        ledger.ended(id, helper, "EXHAUSTED");
        ledger.failedAt(id, helper, THERE);
        // crossing back to the first facts is no change
        assertFalse(ledger.retryable(id, helper, HERE));
        assertTrue(ledger.retryable(id, helper, FAR));
        // the third run is the last
        ledger.resumed(id, helper);
        ledger.ended(id, helper, "LOST");
        ledger.failedAt(id, helper, FAR);
        assertFalse(ledger.retryable(id, helper, List.of("new")));
    }

    @Test
    void cutOffRefusedAndSettledAreNeverRetryable() {
        var ledger = new AskLedger();
        var owner = UUID.randomUUID();
        var helper = UUID.randomUUID();
        String id = ledger.open("water#2", owner, "water", 0);
        assertFalse(ledger.decide(ask(owner, helper, id), 0, () -> 0.5).accepted());
        ledger.ended(id, helper, "EXHAUSTED");
        assertFalse(ledger.retryable(id, helper, HERE));
        var second = UUID.randomUUID();
        String other = ledger.open("water#3", owner, "water", 0);
        ledger.decide(ask(owner, second, other), 1, () -> 0.5);
        ledger.ended(other, second, "INTERRUPTED");
        assertFalse(ledger.retryable(other, second, HERE));
        var third = UUID.randomUUID();
        ledger.decide(ask(owner, third, other), 1, () -> 0.5);
        ledger.ended(other, third, "rescued");
        assertFalse(ledger.retryable(other, third, HERE));
        var fourth = UUID.randomUUID();
        ledger.decide(ask(owner, fourth, other), 1, () -> 0.5);
        ledger.ended(other, fourth, "LOST");
        assertTrue(ledger.retryable(other, fourth, HERE));
        ledger.settle(other, "safe");
        assertFalse(ledger.retryable(other, fourth, HERE));
        ledger.resumed(other, fourth);
        assertTrue(ledger.outcome(fourth).endsWith("/LOST"));
    }
}
