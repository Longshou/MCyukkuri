package io.github.longshou.mcyukkuri.social;

import static io.github.longshou.mcyukkuri.social.PuffAnswer.Answer.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.social.PuffAnswer.Answer;
import io.github.longshou.mcyukkuri.social.PuffAnswer.Inputs;
import org.junit.jupiter.api.Test;

class PuffAnswerTest {
    private static Inputs puffed(int intelligence, int boldness, double confidence, double wariness) {
        return new Inputs(false, 10, false, wariness, confidence, 0, intelligence, boldness, false, true, false);
    }

    @Test void calmIsAnIntervalOnIntelligenceAndWorry() {
        assertEquals(0, PuffAnswer.calm(60, 0), 1e-9);
        assertEquals(1, PuffAnswer.calm(90, 0), 1e-9);
        assertTrue(PuffAnswer.calm(80, 0) > PuffAnswer.calm(70, 0));
        assertTrue(PuffAnswer.calm(90, .5) < PuffAnswer.calm(90, 0));
    }

    @Test void onlyAClevelyUnworriedBodyStaysComposed() {
        assertEquals(CALM, PuffAnswer.decide(puffed(95, 50, .5, 0)));
        assertNotEquals(CALM, PuffAnswer.decide(puffed(55, 50, .5, 0)), "an ordinary mind is not calm");
        assertNotEquals(CALM, PuffAnswer.decide(puffed(95, 50, .5, .55)), "a worried clever body is not calm");
        assertNotEquals(CALM, PuffAnswer.decide(puffed(70, 50, .5, 0)));
    }

    @Test void aWildBodyIsNeverCalmHoweverClever() {
        var wild = new Inputs(false, 10, false, 0, .5, 0, 95, 50, false, false, false);
        assertNotEquals(CALM, PuffAnswer.decide(wild));
        assertTrue(PuffAnswer.decide(wild) == PUFF_BACK || PuffAnswer.decide(wild) == FLINCH);
    }

    @Test void everyOrdinaryBodyShowsSomething() {
        for (int boldness = 0; boldness <= 100; boldness += 10)
            for (int intelligence : new int[]{20, 50, 59}) {
                var answer = PuffAnswer.decide(puffed(intelligence, boldness, boldness / 100., 0));
                assertTrue(answer == PUFF_BACK || answer == FLINCH || answer == FLEE, "got " + answer);
            }
    }

    @Test void boldPuffsBackShyFlinchesAndWaryRuns() {
        assertEquals(PUFF_BACK, PuffAnswer.decide(puffed(40, 70, .75, 0)));
        assertEquals(FLINCH, PuffAnswer.decide(puffed(40, 25, .3, .1)));
        assertEquals(FLEE, PuffAnswer.decide(puffed(40, 25, .3, .7)));
    }

    @Test void youngCriesHurtRunsAndEmergencyComesFirst() {
        assertEquals(CRY, PuffAnswer.decide(new Inputs(false, 10, false, 0, .5, 0, 40, 50, true, true, false)));
        assertEquals(FLEE, PuffAnswer.decide(new Inputs(false, 10, true, 0, .5, 0, 95, 50, false, true, false)), "hurt is never calm");
        assertEquals(DANGER_FIRST, PuffAnswer.decide(new Inputs(true, 100, false, 0, .5, 0, 95, 50, false, true, true)));
        assertEquals(BUSY, PuffAnswer.decide(new Inputs(false, 75, false, 0, .5, 0, 40, 50, false, true, true)));
        assertEquals(ATTACK, PuffAnswer.decide(new Inputs(false, 10, false, 0, .5, 0, 40, 50, false, true, true)));
    }

    @Test void friendlinessAndClosenessAreNotAmongTheInputs() {
        // The old rule ignored a puff from a friend: the ladder takes neither, so a friendly body answers by temper like any other.
        for (var component : Inputs.class.getRecordComponents())
            assertFalse(component.getName().contains("friend") || component.getName().contains("closeness"), component.getName());
    }

    @Test void answersHaveStableLogIds() {
        assertEquals("puff_back", Answer.PUFF_BACK.id());
        assertEquals("danger_first", Answer.DANGER_FIRST.id());
    }
}
