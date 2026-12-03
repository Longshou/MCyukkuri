package io.github.longshou.mcyukkuri.body;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.body.HalfFood.Side;
import org.junit.jupiter.api.Test;

/** The two-half food of an offered body: every bite and give-back keeps total = left + right, and no bite crosses to the far half. */
class HalfFoodTest {
    private static final float EPS = 1e-5f;

    @Test
    void unsidedTakeDrawsFromTheFullerHalf() {
        var took = HalfFood.take(6, 2, 6, 1, null);
        assertEquals(Side.RIGHT, took.side());
        assertEquals(1, took.portions(), EPS);
        assertEquals(5, took.after().total(), EPS);
        assertEquals(2, took.after().left(), EPS);
        assertEquals(3, took.after().right(), EPS);
        assertEquals(Side.LEFT, HalfFood.take(6, 3, 6, 1, null).side(), "a tie takes the left");
    }

    @Test
    void sidedTakeDrawsOnlyFromItsHalfAndNeverSpillsFromTheFarOne() {
        var took = HalfFood.take(3.4f, .4f, 6, 1, Side.LEFT);
        assertEquals(.4f, took.portions(), EPS, "capped at the half's remainder, not topped up from the right half");
        assertEquals(0, took.after().left(), EPS);
        assertEquals(3, took.after().right(), EPS);
        assertEquals(3, took.after().total(), EPS);
    }

    @Test
    void anEmptyHalfGivesNothingAndChangesNothing() {
        var took = HalfFood.take(3, 0, 6, 1, Side.LEFT);
        assertEquals(0, took.portions(), EPS);
        assertNull(took.side());
        assertEquals(3, took.after().total(), EPS);
        assertEquals(0, took.after().left(), EPS);
    }

    @Test
    void eachPortionIsTakenOnceAndTheTotalIsConserved() {
        float total = 3, left = 1.5f, eaten = 0;
        for (int i = 0; i < 10; i++) {
            var took = HalfFood.take(total, left, 6, 1, i % 3 == 0 ? Side.LEFT : null);
            eaten += took.portions();
            assertEquals(total - took.portions(), took.after().total(), EPS);
            assertEquals(took.after().total(), took.after().left() + took.after().right(), EPS);
            total = took.after().total();
            left = took.after().left();
        }
        assertEquals(3, eaten, EPS, "everything was eaten exactly once");
        assertEquals(0, total, EPS);
        assertEquals(0, left, EPS);
    }

    @Test
    void aBiteGoesBackToTheHalfItCameFrom() {
        var took = HalfFood.take(6, 3, 6, 1, Side.RIGHT);
        var back = HalfFood.give(took.after().total(), took.after().left(), 6, took.portions(), took.side());
        assertEquals(6, back.total(), EPS);
        assertEquals(3, back.left(), EPS);
        assertEquals(3, back.right(), EPS);
    }

    @Test
    void anUnsidedBiteGoesBackToTheLessFullHalf() {
        var back = HalfFood.give(4, 3, 6, 1, null);
        assertEquals(5, back.total(), EPS);
        assertEquals(3, back.left(), EPS);
        assertEquals(2, back.right(), EPS);
    }

    @Test
    void giveGrowsTheCapacityOnlyWhenTheTotalExceedsIt() {
        assertEquals(6, HalfFood.give(3, 1, 6, 1, Side.LEFT).capacity(), EPS);
        assertEquals(7, HalfFood.give(6, 3, 6, 1, Side.LEFT).capacity(), EPS);
    }

    @Test
    void soakEmptiesBothHalvesAndKeepsTheCapacity() {
        var soaked = HalfFood.soak(6);
        assertEquals(0, soaked.total(), EPS);
        assertEquals(0, soaked.left(), EPS);
        assertEquals(0, soaked.right(), EPS);
        assertEquals(6, soaked.capacity(), EPS);
        assertEquals(0, HalfFood.take(soaked.total(), soaked.left(), 6, 1, null).portions(), EPS);
    }

    @Test
    void roundingNeverMakesANegativeHalf() {
        var took = HalfFood.take(1, 1.0000001f, 6, 1, Side.RIGHT);
        assertTrue(took.after().right() >= 0 && took.after().left() >= 0);
        assertEquals(0, took.portions(), EPS);
    }
}
