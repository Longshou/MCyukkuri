package io.github.longshou.mcyukkuri.settlement;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MoveFoodTransferTest {
    @Test void acceptedTransferConsumesOnceWithoutRestore() {
        var mouth = new AtomicInteger(1);
        var restored = new AtomicInteger(0);
        boolean ok = MoveFoodTransfer.transfer(
                () -> true,
                mouth::getAndDecrement,
                n -> n <= 0,
                n -> true,
                n -> { mouth.addAndGet(n); restored.incrementAndGet(); });
        assertTrue(ok);
        assertEquals(0, mouth.get());
        assertEquals(0, restored.get());
    }

    @Test void refusedMealRestoresCarriedPortion() {
        var mouth = new AtomicInteger(1);
        var restored = new AtomicInteger(0);
        boolean ok = MoveFoodTransfer.transfer(
                () -> true,
                mouth::getAndDecrement,
                n -> n <= 0,
                n -> false,
                n -> { mouth.addAndGet(n); restored.incrementAndGet(); });
        assertFalse(ok);
        assertEquals(1, mouth.get());
        assertEquals(1, restored.get());
    }

    @Test void blockedOrEmptyStartNeverTakesOrLoses() {
        var mouth = new AtomicInteger(1);
        boolean blocked = MoveFoodTransfer.transfer(
                () -> false,
                mouth::getAndDecrement,
                n -> n <= 0,
                n -> true,
                mouth::addAndGet);
        assertFalse(blocked);
        assertEquals(1, mouth.get());

        var empty = new AtomicInteger(0);
        boolean none = MoveFoodTransfer.transfer(
                () -> true,
                empty::get,
                n -> n <= 0,
                n -> true,
                empty::addAndGet);
        assertFalse(none);
        assertEquals(0, empty.get());
    }
}
