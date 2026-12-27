package io.github.longshou.mcyukkuri.shop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShopUnsoldTest {
    @Test
    void removesOnlyUnreservedUnwatchedAdults() {
        assertTrue(ShopUnsold.mayRemoveNow(true, false, false, false, false, false));
        assertFalse(ShopUnsold.mayRemoveNow(false, false, false, false, false, false));
        assertFalse(ShopUnsold.mayRemoveNow(true, true, false, false, false, false));
        assertFalse(ShopUnsold.mayRemoveNow(true, false, true, false, false, false));
        assertFalse(ShopUnsold.mayRemoveNow(true, false, false, true, false, false));
        assertFalse(ShopUnsold.mayRemoveNow(true, false, false, false, true, false));
        assertFalse(ShopUnsold.mayRemoveNow(true, false, false, false, false, true));
    }

    @Test
    void watchesOnlyWithinArmsLengthAndInView() {
        assertTrue(ShopUnsold.watchedAtArmsLength(true, 25.0, 0.5, true));
        assertFalse(ShopUnsold.watchedAtArmsLength(true, 25.01, 0.9, true));
        assertFalse(ShopUnsold.watchedAtArmsLength(true, 9.0, 0.49, true));
        assertFalse(ShopUnsold.watchedAtArmsLength(true, 9.0, 0.9, false));
        assertFalse(ShopUnsold.watchedAtArmsLength(false, 9.0, 0.9, true));
    }
}
