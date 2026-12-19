package io.github.longshou.mcyukkuri.life;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FoodOrderTest {
    private static final UUID LOW = new UUID(0, 1), HIGH = new UUID(0, 2);

    @Test void theBodyThatLooksHungrierGoesFirstWhateverTheIds() {
        assertTrue(FoodOrder.yieldsTo(false, LOW, true, HIGH));
        assertFalse(FoodOrder.yieldsTo(true, HIGH, false, LOW));
        assertTrue(FoodOrder.yieldsTo(false, HIGH, true, LOW));
        assertFalse(FoodOrder.yieldsTo(true, LOW, false, HIGH));
    }

    @Test void equalLooksSplitByIdAndExactlyOneYields() {
        for (boolean hungry : new boolean[]{false, true}) {
            assertNotEquals(FoodOrder.yieldsTo(hungry, LOW, hungry, HIGH), FoodOrder.yieldsTo(hungry, HIGH, hungry, LOW));
        }
    }

    @Test void orderIsAntisymmetricAcrossEveryLook() {
        for (boolean x : new boolean[]{false, true}) for (boolean y : new boolean[]{false, true})
            assertNotEquals(FoodOrder.yieldsTo(x, LOW, y, HIGH), FoodOrder.yieldsTo(y, HIGH, x, LOW), x + "/" + y);
    }

    @Test void inspectPauseSpansEightToEightyTicks() {
        assertEquals(80, FoodOrder.inspectTicks(1, 0));
        assertEquals(8, FoodOrder.inspectTicks(0, 1));
        assertEquals(20, FoodOrder.inspectTicks(0, 0));
        assertTrue(FoodOrder.inspectTicks(.9, .1) > FoodOrder.inspectTicks(.1, .9));
    }
}
