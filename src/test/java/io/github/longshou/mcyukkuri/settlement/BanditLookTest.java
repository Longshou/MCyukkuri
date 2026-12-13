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
    void theBossAlwaysLooksSmugWhateverItsOwnNumbers() {
        assertEquals("band_smug", BanditLook.faceCondition(PLAIN_STRAY, true));
        assertEquals("band_smug", BanditLook.faceCondition(BRUISER, true));
    }

    @Test
    void aCockyFollowerLooksSmugTooEvenWithoutBeingTheBoss() {
        assertEquals("band_smug", BanditLook.faceCondition(COCKY_FOLLOWER, false));
    }

    @Test
    void aHarshNonCockyFollowerScowlsAndAWaryOneLooksThoughtful() {
        assertEquals("band_scowl", BanditLook.faceCondition(BRUISER, false));
        assertEquals("band_thinking", BanditLook.faceCondition(LOOKOUT, false));
    }

    @Test
    void anOrdinaryStrayIsNotCockyAndKeepsTheSetMouthFallback() {
        assertEquals("band_pursed", BanditLook.faceCondition(PLAIN_STRAY, false));
    }
}
