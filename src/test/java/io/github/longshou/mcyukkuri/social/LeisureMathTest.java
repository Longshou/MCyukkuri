package io.github.longshou.mcyukkuri.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LeisureMathTest {
    @Test void leisureStartsAtThirtyAndWeighsWorryAndNight() {
        assertEquals(0, LeisureMath.leisureWant(29, 0, 50, 50, false), 1e-9);
        double dayCalm = LeisureMath.leisureWant(45, 0, 50, 50, false);
        assertTrue(dayCalm > LeisureMath.leisureWant(30, 0, 50, 50, false));
        assertTrue(LeisureMath.leisureWant(80, 0, 50, 50, false) > dayCalm);
        double worried = LeisureMath.leisureWant(45, 35, 50, 50, false);
        double night = LeisureMath.leisureWant(45, 0, 50, 50, true);
        assertTrue(worried > 0 && worried < dayCalm);
        assertTrue(night > 0 && night < dayCalm);
    }

    @Test void worryFadesOutBetweenThirtyFiveAndFiftyFiveShiftedByBoldnessAndControl() {
        assertEquals(35.0, LeisureMath.leisureUneaseEnd(0, 0), 1e-9);
        assertEquals(45.0, LeisureMath.leisureUneaseEnd(50, 50), 1e-9);
        assertEquals(55.0, LeisureMath.leisureUneaseEnd(100, 100), 1e-9);
        assertEquals(0.0, LeisureMath.leisureWant(100, 35, 0, 0, false), 1e-9);
        assertTrue(LeisureMath.leisureWant(100, 40, 50, 50, false) > 0);
        assertEquals(0.0, LeisureMath.leisureWant(100, 45, 50, 50, false), 1e-9);
        assertTrue(LeisureMath.leisureWant(100, 50, 100, 100, false) > 0);
        assertEquals(0.0, LeisureMath.leisureWant(100, 55, 100, 100, false), 1e-9);
    }

    @Test void lonelyNuzzleWeighsAffectionTrustAndWorryFade() {
        double base = LeisureMath.nuzzleWant(40, 10, 0, 50, 50);
        assertTrue(LeisureMath.nuzzleWant(70, 10, 0, 50, 50) > base);
        assertTrue(LeisureMath.nuzzleWant(40, 40, 0, 50, 50) > base);
        double worried = LeisureMath.nuzzleWant(40, 10, 35, 50, 50);
        assertTrue(worried > 0 && worried < base);
        assertEquals(0.0, LeisureMath.nuzzleWant(80, 50, 45, 50, 50), 1e-9);
    }

    @Test void joiningFallsDuringCooldownAndIgnoresCooldownForWelcome() {
        double ready = LeisureMath.joinWant(50, 0, false);
        double mid = LeisureMath.joinWant(50, 300, false);
        double fresh = LeisureMath.joinWant(50, 600, false);
        assertTrue(fresh > 0 && fresh < mid && mid < ready);
        assertEquals(ready, LeisureMath.joinWant(50, 600, true), 1e-9);
    }
}
