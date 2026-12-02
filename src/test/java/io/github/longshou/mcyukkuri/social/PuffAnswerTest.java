package io.github.longshou.mcyukkuri.social;

import static io.github.longshou.mcyukkuri.social.PuffAnswer.Answer.*;
import static io.github.longshou.mcyukkuri.social.Temperament.ramp;
import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.social.PuffAnswer.Answer;
import io.github.longshou.mcyukkuri.social.PuffAnswer.Inputs;
import org.junit.jupiter.api.Test;

class PuffAnswerTest {
    private static Inputs puffed(int intelligence, int boldness, double confidence, double wariness) {
        return new Inputs(false, false, wariness, confidence, 0, intelligence, boldness, false, true, false, 0);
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
        var wild = new Inputs(false, false, 0, .5, 0, 95, 50, false, false, false, 0);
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
        assertEquals(CRY, PuffAnswer.decide(new Inputs(false, false, 0, .5, 0, 40, 50, true, true, false, 0)));
        assertEquals(FLEE, PuffAnswer.decide(new Inputs(false, true, 0, .5, 0, 95, 50, false, true, false, 0)), "hurt is never calm");
        assertEquals(DANGER_FIRST, PuffAnswer.decide(new Inputs(true, false, 0, .5, 0, 95, 50, false, true, true, 0)));
        assertEquals(ATTACK, PuffAnswer.decide(new Inputs(false, false, 0, .5, 0, 40, 50, false, true, true, 0)));
    }

    /** The inputs one wild receiver reads when {@code fear} is its fear of the puffer: wariness and confidence as PeerDefense derives them. */
    private static Inputs reading(int fear, int boldness, double esteem, double size, double hunger) {
        double wariness = PuffAnswer.fearWariness(fear);
        double confidence = ramp(esteem, 44, 56) * (1 - wariness);
        return new Inputs(false, false, wariness, confidence, size, 50, boldness, false, false, false, hunger);
    }

    @Test void aStarvingEaterIsWornDownPuffByPuffFromPuffingBackToRunning() {
        // carrion's Reimu: boldness 50, nutrition 2, same size, esteem 55.2; each puff adds 14 fear before she answers.
        double hunger = PuffAnswer.hungerDesperation(2);
        assertEquals(.13, PuffAnswer.HUNGER_DEFIANCE * hunger, .005);
        Answer[] expected = {PUFF_BACK, PUFF_BACK, FLINCH, FLEE};
        double[] wariness = {0, .29, .60, .91};
        double[] defiance = {.68, .49, .28, .07};
        int fear = 0;
        for (int puff = 0; puff < 4; puff++) {
            fear += PuffAnswer.arrivalFear(50, 0, false);
            var in = reading(fear, 50, 55.2, 0, hunger);
            assertEquals(14 * (puff + 1), fear);
            assertEquals(wariness[puff], in.wariness(), .01, "wariness at puff " + (puff + 1));
            assertEquals(defiance[puff], PuffAnswer.defiance(in.boldness(), in.confidence(), in.size(), in.wariness(), hunger), .01, "defiance at puff " + (puff + 1));
            assertEquals(expected[puff], PuffAnswer.decide(in), "answer at puff " + (puff + 1));
        }
    }

    @Test void hungerTipsTheBorderlineFlinchIntoAPuffBack() {
        assertEquals(FLINCH, PuffAnswer.decide(reading(30, 50, 55.2, 0, 0)));
        assertEquals(PUFF_BACK, PuffAnswer.decide(reading(30, 50, 55.2, 0, PuffAnswer.hungerDesperation(2))));
        assertEquals(0, PuffAnswer.hungerDesperation(15), 1e-9);
        assertEquals(0, PuffAnswer.hungerDesperation(60), 1e-9);
        assertEquals(1, PuffAnswer.hungerDesperation(0), 1e-9);
    }

    @Test void aPuffFrightensTheBoldLessAndALargerReceiverHalfAsMuch() {
        assertEquals(14, PuffAnswer.arrivalFear(50, 0, false));
        assertEquals(20, PuffAnswer.arrivalFear(10, 0, false));
        assertEquals(22, PuffAnswer.arrivalFear(0, 0, false));
        assertEquals(5, PuffAnswer.arrivalFear(100, 0, false));
        assertEquals(7, PuffAnswer.arrivalFear(50, .3, false), "clearly larger than the puffer");
        assertEquals(14, PuffAnswer.arrivalFear(50, .25, false), "not clearly larger");
        assertEquals(14, PuffAnswer.arrivalFear(50, -.4, false), "a larger puffer frightens fully");
    }

    @Test void aPuffFromFamilyLeavesNoLastingFear() {
        for (int boldness = 0; boldness <= 100; boldness += 25)
            for (double size : new double[]{-.4, 0, .3}) {
                assertEquals(0, PuffAnswer.arrivalFear(boldness, size, true), "boldness " + boldness + " size " + size);
                assertTrue(PuffAnswer.arrivalFear(boldness, size, false) > 0, "a stranger's puff still frightens");
            }
    }

    @Test void aTimidBodyHoldsGroundAgainstTwoPuffBacksAndYieldsToThree() {
        // Chen (boldness 10) guarding: each puff-back leaves 20 fear; two stay under the flee line (.62), three pass it.
        assertNotEquals(FLEE, PuffAnswer.decide(reading(2 * PuffAnswer.arrivalFear(10, 0, false), 10, 55.2, 0, 0)));
        assertEquals(FLEE, PuffAnswer.decide(reading(3 * PuffAnswer.arrivalFear(10, 0, false), 10, 55.2, 0, 0)));
    }

    @Test void aStarvingOrEatingBodyIsNotTooBusyToAnswerAPuff() {
        // The old busy rank glanced and carried on at nutrition under 10 or while eating: now the stats decide, and only an emergency comes first.
        for (double hunger : new double[]{0, PuffAnswer.hungerDesperation(2)}) {
            var answer = PuffAnswer.decide(reading(0, 50, 55.2, 0, hunger));
            assertTrue(answer == PUFF_BACK || answer == FLINCH || answer == FLEE, "got " + answer);
        }
        assertEquals(DANGER_FIRST, PuffAnswer.decide(new Inputs(true, false, 0, .5, 0, 50, 50, false, false, false, 0)));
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
