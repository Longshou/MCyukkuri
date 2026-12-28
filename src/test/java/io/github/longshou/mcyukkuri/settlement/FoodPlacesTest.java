package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FoodPlacesTest {
    @Test void bareLocalGroundWidensSweepOnlyWhenHungry() {
        assertEquals(1.0, FoodPlaces.hungrySweepMultiplier(false, 10f), 1e-6);
        assertEquals(1.0, FoodPlaces.hungrySweepMultiplier(true, 60f), 1e-6);
        double mild = FoodPlaces.hungrySweepMultiplier(true, 40f);
        double hungry = FoodPlaces.hungrySweepMultiplier(true, 25f);
        assertTrue(mild > 1.0 && mild < hungry);
        assertEquals(1.75, hungry, 1e-6);
        assertEquals(1.75, FoodPlaces.hungrySweepMultiplier(true, 0f), 1e-6);
    }
}
