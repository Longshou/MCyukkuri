package io.github.longshou.mcyukkuri.entity;

import io.github.longshou.mcyukkuri.entity.EncounterOverlap.Step;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EncounterOverlapTest {
    private static final int STUCK = 20;

    @Test void firstFullRunReseatsOnceAndASecondRunEndsStuck() {
        var overlap = new EncounterOverlap();
        for (int i = 0; i < STUCK - 1; i++) assertEquals(Step.NONE, overlap.tick(true, STUCK));
        assertEquals(Step.RESEAT, overlap.tick(true, STUCK), "the body is reseated once after a full run");
        assertFalse(overlap.overlapped());
        for (int i = 0; i < STUCK - 1; i++) assertEquals(Step.NONE, overlap.tick(true, STUCK));
        assertEquals(Step.STUCK, overlap.tick(true, STUCK), "a second overlap after the reseat is stuck");
        assertTrue(overlap.overlapped());
    }

    @Test void aTickApartResetsTheRun() {
        var overlap = new EncounterOverlap();
        for (int i = 0; i < STUCK - 1; i++) assertEquals(Step.NONE, overlap.tick(true, STUCK));
        assertEquals(Step.NONE, overlap.tick(false, STUCK));
        for (int i = 0; i < STUCK - 1; i++) assertEquals(Step.NONE, overlap.tick(true, STUCK));
        assertEquals(Step.RESEAT, overlap.tick(true, STUCK), "an interrupted run is not a full run");
        assertFalse(overlap.overlapped());
    }

    @Test void noOverlapNeverReseatsOrEndsStuck() {
        var overlap = new EncounterOverlap();
        for (int i = 0; i < 200; i++) assertEquals(Step.NONE, overlap.tick(false, STUCK));
        assertFalse(overlap.overlapped());
    }
}
