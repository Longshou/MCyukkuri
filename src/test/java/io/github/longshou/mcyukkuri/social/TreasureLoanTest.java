package io.github.longshou.mcyukkuri.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class TreasureLoanTest {
    private final UUID owner = UUID.randomUUID(), display = UUID.randomUUID();

    private TreasureLoan<String> lent() {
        var loan = new TreasureLoan<String>();
        loan.lend(owner, display, "floor");
        return loan;
    }

    @Test void aRefusedFloorKeepsItTheOwnersAndAForcedDropIsTheOwnersLoss() {
        var loan = lent();
        assertNull(loan.letGo(false, false));
        assertEquals(owner, loan.owner());
        var lost = loan.letGo(false, true);
        assertEquals(new TreasureLoan.Lent<>(owner, display, "floor"), lost);
        assertNull(loan.owner());
        var back = lent();
        assertNull(back.letGo(true, true));
        assertNull(back.owner());
    }

    @Test void takenFromTheCarrierItIsTheTrueOwnerWhoLosesItOnce() {
        var loan = lent();
        assertEquals(owner, loan.lose().owner());
        assertNull(loan.lose());
    }
}
