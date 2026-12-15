package io.github.longshou.mcyukkuri.intent;

import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An accepted ask whose run ended without saving the subject is offered again while the incident is open; success and refusal never are. */
class AskLedgerTest {
    private static Ask ask(UUID requester, UUID helper, String incident) {
        return new Ask(requester, helper, body -> null, incident);
    }

    @Test
    void exhaustedRunIsRetryableUntilResumed() {
        var ledger = new AskLedger();
        var owner = UUID.randomUUID();
        var helper = UUID.randomUUID();
        String id = ledger.open("water#1", owner, "water", 0);
        assertFalse(ledger.retryable(id, helper));
        assertTrue(ledger.decide(ask(owner, helper, id), 1, () -> 0.5).accepted());
        assertTrue(ledger.helping(id, helper));
        assertFalse(ledger.retryable(id, helper));
        ledger.ended(id, helper, "EXHAUSTED");
        assertFalse(ledger.helping(id, helper));
        assertTrue(ledger.retryable(id, helper));
        ledger.resumed(id, helper);
        assertTrue(ledger.helping(id, helper));
        assertFalse(ledger.retryable(id, helper));
        ledger.ended(id, helper, "rescued");
        assertFalse(ledger.retryable(id, helper));
    }

    @Test
    void refusedAndSettledAreNeverRetryable() {
        var ledger = new AskLedger();
        var owner = UUID.randomUUID();
        var helper = UUID.randomUUID();
        String id = ledger.open("water#2", owner, "water", 0);
        assertFalse(ledger.decide(ask(owner, helper, id), 0, () -> 0.5).accepted());
        ledger.ended(id, helper, "EXHAUSTED");
        assertFalse(ledger.retryable(id, helper));
        var second = UUID.randomUUID();
        String other = ledger.open("water#3", owner, "water", 0);
        ledger.decide(ask(owner, second, other), 1, () -> 0.5);
        ledger.ended(other, second, "LOST");
        assertTrue(ledger.retryable(other, second));
        ledger.settle(other, "safe");
        assertFalse(ledger.retryable(other, second));
        ledger.resumed(other, second);
        assertTrue(ledger.outcome(second).endsWith("/LOST"));
    }
}
