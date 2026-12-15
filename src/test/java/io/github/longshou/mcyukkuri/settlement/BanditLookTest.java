package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

class BanditLookTest {
    // (intelligence, friendliness, boldness, attachment, selfControl)
    private static final Temperament BRUISER = new Temperament(50, 55, 34, 50, 20);
    private static final Temperament LOOKOUT = new Temperament(50, 55, 30, 50, 50);
    private static final Temperament COCKY_FOLLOWER = new Temperament(50, 20, 80, 50, 25);
    private static final Temperament PLAIN_STRAY = new Temperament(50, 70, 55, 60, 70);

    @Test
    void theBossSneersOnPointAndRestsSmugWhateverItsOwnNumbers() {
        assertEquals("band_smug", BanditLook.faceCondition(PLAIN_STRAY, true, true));
        assertEquals("band_smug", BanditLook.faceCondition(BRUISER, true, true));
        assertEquals("band_calm_smug", BanditLook.faceCondition(PLAIN_STRAY, true, false));
    }

    @Test
    void aBoldHarshFollowerSnarlsOnTheMarchAndRelaxesSafe() {
        assertEquals("band_scowl", BanditLook.faceCondition(COCKY_FOLLOWER, false, true));
        assertEquals("band_calm_smug", BanditLook.faceCondition(COCKY_FOLLOWER, false, false));
    }

    @Test
    void aTimidHarshFollowerNeverSnarlsAndRelaxesBored() {
        assertEquals("band_thinking", BanditLook.faceCondition(BRUISER, false, true));
        assertEquals("band_calm_bored", BanditLook.faceCondition(BRUISER, false, false));
        assertEquals("band_thinking", BanditLook.faceCondition(LOOKOUT, false, true));
        assertEquals("band_calm_bored", BanditLook.faceCondition(LOOKOUT, false, false));
    }

    @Test
    void anOrdinaryStrayIsNotBoldAndWearsBracedBravadoOnPoint() {
        assertEquals("band_thinking", BanditLook.faceCondition(PLAIN_STRAY, false, true));
    }
}
