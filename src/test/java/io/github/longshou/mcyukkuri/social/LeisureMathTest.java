package io.github.longshou.mcyukkuri.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LeisureMathTest {
    @Test void leisureStartsAtThirtyAndWeighsWorryAndNight() {
        assertEquals(0, LeisureMath.leisureWant(29, 0, false), 1e-9);
        double dayCalm = LeisureMath.leisureWant(45, 0, false);
        assertTrue(dayCalm > LeisureMath.leisureWant(30, 0, false));
        assertTrue(LeisureMath.leisureWant(80, 0, false) > dayCalm);
        double worried = LeisureMath.leisureWant(45, 35, false);
        double night = LeisureMath.leisureWant(45, 0, true);
        assertTrue(worried > 0 && worried < dayCalm);
        assertTrue(night > 0 && night < dayCalm);
    }

    @Test void lonelyNuzzleWeighsAffectionTrustAndWorry() {
        double base = LeisureMath.nuzzleWant(40, 10, 0);
        assertTrue(LeisureMath.nuzzleWant(70, 10, 0) > base);
        assertTrue(LeisureMath.nuzzleWant(40, 40, 0) > base);
        double worried = LeisureMath.nuzzleWant(40, 10, 35);
        assertTrue(worried > 0 && worried < base);
    }
}
