package io.github.longshou.mcyukkuri.shop;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShopDateClockTest {
    @Test void theDatePetArrivesAGameDayAfterPaymentAndNotBefore() {
        assertFalse(ShopDateClock.arrives(1000, 1000 + ShopStock.DAY - 1));
        assertTrue(ShopDateClock.arrives(1000, 1000 + ShopStock.DAY));
    }

    @Test void anUnservedRequestLapsesAfterTheGracePeriodOnly() {
        assertFalse(ShopDateClock.lapsed(0, ShopStock.DAY + ShopDateClock.GRACE - 1));
        assertTrue(ShopDateClock.lapsed(0, ShopStock.DAY + ShopDateClock.GRACE));
    }

    @Test void theDateEndsAfterItsCourtingWindow() {
        assertFalse(ShopDateClock.over(500, 500 + ShopDateClock.DATE - 1));
        assertTrue(ShopDateClock.over(500, 500 + ShopDateClock.DATE));
    }
}
