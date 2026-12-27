package io.github.longshou.mcyukkuri.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.family.GrowthTiming;
import org.junit.jupiter.api.Test;

class TreasureUrgeTest {
    @Test void theYoungHuntAndGrownOnesDoNot() {
        assertEquals(1, TreasureUrge.youth(false, false, GrowthTiming.BABY_END, .5));
        assertEquals(0, TreasureUrge.youth(true, false, GrowthTiming.ADULT_START, 1));
        long middle = (GrowthTiming.SUBADULT_START + GrowthTiming.ADULT_START) / 2;
        double dull = TreasureUrge.youth(false, true, middle, 0);
        double keen = TreasureUrge.youth(false, true, middle, 1);
        assertTrue(dull < keen && keen < 1);
        assertTrue(TreasureUrge.youth(false, true, middle + 20_000, 1) < keen);
        assertEquals(0, TreasureUrge.findChance(0, 1, 100, 100, 0));
        assertEquals(0, TreasureUrge.playChance(0, 1, 100, 100, 0));
    }

    @Test void hungerAndFearPutItOffSmoothly() {
        double fed = TreasureUrge.findChance(1, .5, 20, 80, 0);
        double peckish = TreasureUrge.findChance(1, .5, 20, 40, 0);
        assertTrue(fed > peckish && peckish > 0);
        assertEquals(0, TreasureUrge.findChance(1, 1, 100, 20, 0));
        assertTrue(TreasureUrge.findChance(1, .5, 20, 80, 45) < fed);
        assertEquals(0, TreasureUrge.playChance(1, 1, 100, 80, 70));
    }

    @Test void boredomPushesPlayAndTimidityKeepsNearHome() {
        assertTrue(TreasureUrge.playChance(1, .5, 80, 80, 0) > 2 * TreasureUrge.playChance(1, .5, 0, 80, 0));
        assertTrue(TreasureUrge.playWant(.5, 80) > TreasureUrge.playWant(.5, 10));
        assertTrue(TreasureUrge.homeReach(.5, 1) < TreasureUrge.homeReach(.5, 0));
    }

    @Test void onlyQuarrelsomeSiblingsPuffOverAToy() {
        int toy = ContestOdds.pairImportance(65, 45);
        double hot = ContestOdds.temper(100, 0, 0);
        double friendly = ContestOdds.heat(toy, hot, ContestOdds.bondBrake(10, 10, false, true), 5);
        double quarrelsome = ContestOdds.heat(toy, hot, ContestOdds.bondBrake(-30, -30, false, true), 5);
        assertEquals(ContestOdds.Level.COMPLAIN_YIELD, ContestOdds.level(0, friendly, false, true, false));
        assertEquals(ContestOdds.Level.PUFF_DECIDE, ContestOdds.level(0, quarrelsome, false, true, false));
    }

    @Test void moreTreasuresEaseTheMoodUpToThree() {
        assertEquals(0, TreasureUrge.content(0, 1));
        assertTrue(TreasureUrge.content(1, .5) < TreasureUrge.content(2, .5));
        assertTrue(TreasureUrge.content(2, .5) < TreasureUrge.content(3, .5));
        assertEquals(TreasureUrge.content(3, .5), TreasureUrge.content(9, .5));
        assertTrue(TreasureUrge.content(3, 1) <= .25f);
    }
}
