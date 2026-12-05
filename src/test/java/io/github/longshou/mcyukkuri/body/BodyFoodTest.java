package io.github.longshou.mcyukkuri.body;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The eaten remains' sweetness carried on the bite (wp-pred-relish): never read by nutrition, only by MindLife#ate at swallow time. */
class BodyFoodTest {
    @Test void aFoulBiteIsNeverTastedSweet() {
        assertEquals(0, BodyFood.tastedSweetness(true, 95));
        assertEquals(0, BodyFood.tastedSweetness(true, 0));
    }

    @Test void aFreshBiteTastesTheDeadBodysOwnSweetnessRounded() {
        assertEquals(65, BodyFood.tastedSweetness(false, 64.6f));
        assertEquals(0, BodyFood.tastedSweetness(false, 0));
    }

    @Test void tastedSweetnessIsClampedToTheValidRange() {
        assertEquals(0, BodyFood.tastedSweetness(false, -40));
        assertEquals(100, BodyFood.tastedSweetness(false, 500));
    }

    /** Sweetness travels on its own field: two bites that differ only in it carry the exact same nutrition (never fed back, #137). */
    @Test void sweetnessNeverChangesNutrition() {
        var plain = new BodyFood.Bite(1, 50, 30, "fresh", 0);
        var sweet = new BodyFood.Bite(1, 50, 30, "fresh", 65);
        assertEquals(plain.nutrition(), sweet.nutrition());
        assertEquals(plain.portions(), sweet.portions());
        assertEquals(0, plain.sweetness());
        assertEquals(65, sweet.sweetness());
    }

    @Test void aBiteRemembersItsSweetnessAcrossFrom() {
        var bite = new BodyFood.Bite(1, 50, 30, "fresh", 42);
        var moved = bite.from(java.util.UUID.randomUUID(), null);
        assertEquals(42, moved.sweetness(), "from() keeps the tasted sweetness when remembering the remains it came out of");
    }
}
