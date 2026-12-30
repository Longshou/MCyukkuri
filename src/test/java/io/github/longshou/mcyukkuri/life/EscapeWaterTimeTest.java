package io.github.longshou.mcyukkuri.life;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EscapeWaterTimeTest {
    @Test
    void closerBankBeatsSlowHatBeckonWhenBreathDrains() {
        // Reproduces pond 1553958081 actor 54f9ebc1 at t=13339: own_hat 3.1m (with beckon), bank 1.1m, swim 0.029, air 298/300.
        double beckonDuty = 20.0 / 32.0;
        double bankTicks = WaterEscapeTime.bankTicks(0.5, 0.6, 0.029, 31);
        double beckonTicks = WaterEscapeTime.hatTicks(3.1, 0.029, true, false, beckonDuty, 31, 40, 60);
        double swimHatTicks = WaterEscapeTime.hatTicks(3.1, 0.029, false, false, beckonDuty, 31, 40, 60);
        assertTrue(bankTicks < swimHatTicks);
        assertTrue(swimHatTicks < beckonTicks);
        assertTrue(WaterEscapeTime.preferFaster(bankTicks, beckonTicks, 298, 300));
        assertTrue(WaterEscapeTime.preferFaster(swimHatTicks, beckonTicks, 298, 300));
        // Full air before breath drains keeps the own-hat preference.
        assertFalse(WaterEscapeTime.preferFaster(bankTicks, beckonTicks, 300, 300));
        // At half air or below, the faster bank wins even over a direct swim.
        assertTrue(WaterEscapeTime.preferFaster(bankTicks, swimHatTicks, 150, 300));
        // A nearer hat still beats a farther bank even when low on air.
        double nearHat = WaterEscapeTime.hatTicks(0.9, 0.029, false, false, beckonDuty, 31, 40, 60);
        double farBank = WaterEscapeTime.bankTicks(2.5, 0.6, 0.029, 31);
        assertFalse(WaterEscapeTime.preferFaster(farBank, nearHat, 120, 300));
    }

    @Test
    void skippingBeckonForAirComparesBankAgainstDirectHatSwim() {
        // Reproduces shore_capsized_far-2 at t=10223: capsized hat at 0.89m, bank at 6.4m, swim 0.045, air 213/300.
        double beckonDuty = 20.0 / 32.0;
        double beckonHat = WaterEscapeTime.hatTicks(0.89, 0.045, true, true, beckonDuty, 31, 32, 60);
        double swimHat = WaterEscapeTime.hatTicks(0.89, 0.045, false, true, beckonDuty, 31, 32, 60);
        double bank = WaterEscapeTime.bankTicks(5.4, 1.0, 0.045, 31);
        assertTrue(WaterEscapeTime.preferFaster(swimHat, beckonHat, 213, 300));
        // Comparing against the skipped beckon would wrongly send the swimmer back to the farther bank.
        assertTrue(WaterEscapeTime.preferFaster(bank, beckonHat, 213, 300));
        assertFalse(WaterEscapeTime.preferFaster(bank, swimHat, 213, 300));
    }
}
