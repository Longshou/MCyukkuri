package io.github.longshou.mcyukkuri.pet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.pet.PointingManner.Glance;
import io.github.longshou.mcyukkuri.pet.PointingManner.Puzzle;
import io.github.longshou.mcyukkuri.pet.PointingManner.Reader;
import org.junit.jupiter.api.Test;

final class PointingMannerTest {
    private static Reader pet(int wit, int nerve, double dread, boolean young, int grade) { return new Reader(wit, nerve, 60, dread, young, grade); }

    private static double share(Reader r, Puzzle wanted) {
        int hits = 0;
        for (int i = 0; i < 1000; i++) if (PointingManner.puzzle(r, (i + .5) / 1000) == wanted) hits++;
        return hits / 1000.0;
    }

    @Test void theSimpleSniffsTheCleverGuessesTheRestAsk() {
        assertTrue(share(pet(20, 60, 0, false, 0), Puzzle.SNIFF) > .6);
        assertTrue(share(pet(95, 60, 0, false, 0), Puzzle.GUESS) > .7);
        var plain = pet(52, 45, .1, false, 0);
        assertTrue(share(plain, Puzzle.ASK) > share(plain, Puzzle.SNIFF) && share(plain, Puzzle.ASK) > share(plain, Puzzle.GUESS));
    }

    @Test void smallOnesSniffMoreAndDreadKeepsThemFromTheHand() {
        assertTrue(share(pet(55, 55, 0, true, 0), Puzzle.SNIFF) > share(pet(55, 55, 0, false, 0), Puzzle.SNIFF));
        assertTrue(share(pet(20, 60, .9, false, 0), Puzzle.SNIFF) < .1);
    }

    @Test void nobodyIsBoundToOneAnswer() {
        for (var puzzle : Puzzle.values()) assertTrue(share(pet(55, 60, .1, false, 0), puzzle) > .02, puzzle.name());
    }

    @Test void theEyesComeBackToTheHandAndFollowTheArmMoreWhenTaught() {
        assertEquals(Glance.HAND, PointingManner.next(Glance.FACE, pet(50, 50, 0, false, 1), .1));
        assertEquals(Glance.HAND, PointingManner.next(Glance.ALONG, pet(50, 50, 0, false, 1), .9));
        int novice = 0, master = 0;
        for (int i = 0; i < 100; i++) {
            if (PointingManner.next(Glance.HAND, pet(50, 50, 0, false, 0), i / 100.0) == Glance.ALONG) novice++;
            if (PointingManner.next(Glance.HAND, pet(50, 50, 0, false, 3), i / 100.0) == Glance.ALONG) master++;
        }
        assertTrue(master > novice && novice > 0 && master < 100);
    }

    @Test void aMasterUnderstandsSoonerDreadSlowsEveryone() {
        assertTrue(PointingManner.readTicks(pet(60, 50, 0, false, 3)) < PointingManner.readTicks(pet(60, 50, 0, false, 1)));
        assertTrue(PointingManner.readTicks(pet(60, 50, .8, false, 2)) > PointingManner.readTicks(pet(60, 50, 0, false, 2)));
        for (int grade = 0; grade <= 3; grade++) {
            assertTrue(PointingManner.readTicks(pet(60, 50, 0, false, grade)) >= 5);
            assertTrue(PointingManner.turnTicks(pet(60, 50, 0, false, grade)) >= 5);
        }
    }

    /** A face has to be read: no glance is shorter than half a second (FACE-MOTION rule 1). */
    @Test void everyGlanceCanBeRead() {
        for (var glance : Glance.values())
            for (boolean young : new boolean[]{false, true})
                assertTrue(PointingManner.glanceTicks(glance, new Reader(0, 50, 0, 1, young, 0), 0) >= 10);
    }
}
