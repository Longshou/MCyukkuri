package io.github.longshou.mcyukkuri.family;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class DetachedCultureTest {
    @Test void orangeJuiceSuppliesMuchMoreGrowthThanSugar() {
        int duration = 400;
        assertEquals(40, DetachedCulture.sugarFuel(duration, true));
        assertEquals(400, DetachedCulture.juiceFuel(duration, true));
        assertTrue(DetachedCulture.juiceFuel(duration, true) > DetachedCulture.sugarFuel(duration, true));
        assertEquals(200, DetachedCulture.sugarFuel(duration, false));
        assertEquals(2000, DetachedCulture.juiceFuel(duration, false));
    }

    @Test void orangeJuiceRipensFasterAndClampsAtDuration() {
        int duration = 400;
        int total = 0;
        for (int t = 0; t < 20; t++) total += DetachedCulture.juiceStep(0, duration, t);
        assertEquals(30, total);
        assertEquals(1, DetachedCulture.juiceStep(399, duration, 0));
        assertEquals(0, DetachedCulture.juiceStep(400, duration, 0));
    }

    @Test void orangeJuiceNourishmentAndLiquidHeight() {
        assertFalse(DetachedCulture.juiceNourished(0, 0));
        assertFalse(DetachedCulture.juiceNourished(10, 20));
        assertTrue(DetachedCulture.juiceNourished(20, 20));
        assertTrue(DetachedCulture.juiceNourished(100, 0));
        assertTrue(DetachedCulture.juiceTopUnits(1, false) > DetachedCulture.juiceTopUnits(0, false));
        assertTrue(DetachedCulture.juiceTopUnits(4, false) > DetachedCulture.juiceTopUnits(1, false));
        assertEquals("orange_juice", DetachedCulture.cultureName(true, 100, 10));
        assertEquals("sugar_water", DetachedCulture.cultureName(true, 0, 10));
        assertEquals("dry", DetachedCulture.cultureName(false, 100, 0));
    }
}
