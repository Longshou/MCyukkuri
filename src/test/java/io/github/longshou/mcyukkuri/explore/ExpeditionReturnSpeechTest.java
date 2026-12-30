package io.github.longshou.mcyukkuri.explore;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ExpeditionReturnSpeechTest {
    @Test void nonTreasureReturnAlwaysSpeaks() {
        assertTrue(ExpeditionRecruit.shouldSpeakReturn(false, false, false));
        assertTrue(ExpeditionRecruit.shouldSpeakReturn(false, true, false));
        assertTrue(ExpeditionRecruit.shouldSpeakReturn(false, false, true));
    }

    @Test void treasureReturnSpeaksOnlyIfNotAlreadyToldOrWaiting() {
        assertTrue(ExpeditionRecruit.shouldSpeakReturn(true, false, false));
        assertFalse(ExpeditionRecruit.shouldSpeakReturn(true, true, false));
        assertFalse(ExpeditionRecruit.shouldSpeakReturn(true, false, true));
        assertFalse(ExpeditionRecruit.shouldSpeakReturn(true, true, true));
    }
}
