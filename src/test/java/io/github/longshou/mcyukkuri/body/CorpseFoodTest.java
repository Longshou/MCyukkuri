package io.github.longshou.mcyukkuri.body;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rot cutoff (user ruling 2026-12-03): rotten or dissolved remains are eaten by nobody; fresh and stale stay food. */
class CorpseFoodTest {
    @Test
    void freshAndStaleRemainsWithFoodLeftAreEdible() {
        assertTrue(CorpseFood.edible(1, RemainsRot.FRESH, RemainsWater.DRY));
        assertTrue(CorpseFood.edible(1, RemainsRot.STALE, RemainsWater.DRY));
        assertTrue(CorpseFood.edible(.5f, RemainsRot.STALE, RemainsWater.SOFTENED));
    }

    @Test
    void rottenOrDissolvedRemainsAreEatenByNobody() {
        assertFalse(CorpseFood.edible(6, RemainsRot.ROTTEN, RemainsWater.DRY));
        assertFalse(CorpseFood.edible(6, RemainsRot.FRESH, RemainsWater.DISSOLVING));
        assertFalse(CorpseFood.edible(6, RemainsRot.ROTTEN, RemainsWater.DISSOLVING));
    }

    @Test
    void emptyRemainsAreNotFood() {
        assertFalse(CorpseFood.edible(0, RemainsRot.FRESH, RemainsWater.DRY));
    }
}
