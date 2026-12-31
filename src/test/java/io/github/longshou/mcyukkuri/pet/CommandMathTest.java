package io.github.longshou.mcyukkuri.pet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.pet.CommandMath.Arrival;
import org.junit.jupiter.api.Test;

final class CommandMathTest {
    @Test void aCallCarriesRoughlySixteenBlocksAndTheEarShiftsIt() {
        assertEquals(16, CommandMath.VOICE);
        assertTrue(CommandMath.heard(14, 100, false, false, 0), "a bold ear hears 14 blocks");
        assertFalse(CommandMath.heard(15, 100, false, false, 0), "a bold ear (0.9 of the carry) does not hear 15");
        assertTrue(CommandMath.heard(18, 0, false, false, 0), "a timid ear (1.15 of the carry) hears 18");
        assertFalse(CommandMath.heard(19, 0, false, false, 0));
        assertTrue(CommandMath.hearRadius(0, false, false, 0) > CommandMath.hearRadius(100, false, false, 0));
    }

    @Test void aWallHalvesTheCallAndAThickWallStopsAtThree() {
        double open = CommandMath.hearRadius(50, false, false, 0);
        assertEquals(open / 2, CommandMath.hearRadius(50, false, false, 1), 1e-9);
        assertEquals(open / 8, CommandMath.hearRadius(50, false, false, 3), 1e-9);
        assertEquals(open / 8, CommandMath.hearRadius(50, false, false, 9), 1e-9, "a thicker wall is no worse than three layers");
        assertFalse(CommandMath.heard(10, 50, false, false, 1), "a pet 10 blocks off behind one wall does not hear");
        assertTrue(CommandMath.heard(6, 50, false, false, 1));
    }

    @Test void aSleeperNeverHearsAndAPanickingBodyHearsLess() {
        for (double distance : new double[] {0, 1, 5}) assertFalse(CommandMath.heard(distance, 50, true, false, 0), "asleep at " + distance);
        assertTrue(CommandMath.hearRadius(50, false, true, 0) < CommandMath.hearRadius(50, false, false, 0));
    }

    @Test void aLoudScoldReachesASleeperAndAWallShutsItOut() {
        double carry = io.github.longshou.mcyukkuri.perception.Hearing.radius(io.github.longshou.mcyukkuri.perception.Cue.OWNER_SCOLD.loudness, 50, false, true, false, 0);
        assertTrue(carry > 9 && carry < 14, "a sleeper hears a scold from about 10 to 13 blocks, got " + carry);
        assertTrue(io.github.longshou.mcyukkuri.perception.Hearing.radius(io.github.longshou.mcyukkuri.perception.Cue.OWNER_SCOLD.loudness, 50, false, true, false, 3) < 2,
                "a thick wall leaves it a block or two");
    }

    @Test void theLightTimidAndFearfulWakeStartledAndTheBoldGrumble() {
        assertTrue(CommandMath.wakesStartled(15, 0, false), "timid");
        assertTrue(CommandMath.wakesStartled(60, .8, false), "dreads its owner");
        assertTrue(CommandMath.wakesStartled(60, 0, true), "young");
        assertFalse(CommandMath.wakesStartled(95, 0, false), "bold, grown, unafraid");
        assertFalse(CommandMath.wakesStartled(55, .1, false));
    }

    @Test void aTimidDeepSleeperWakesGroggyBeforeTheScoldAndABoldLightSleeperSnapsAwake() {
        var timid = CommandMath.wakeGroggy(30f, 150, 300, 15, 45, false);
        var bold = CommandMath.wakeGroggy(40f, 200, 600, 95, 70, false);
        assertFalse(timid.snapped());
        assertTrue(timid.ticks() >= 16 && timid.speedScale() < 0.9, "timid deep sleeper waits and slows: " + timid);
        assertTrue(bold.snapped());
        assertEquals(0, bold.ticks());
        assertEquals(1.0, bold.speedScale(), 1e-9);
    }

    @Test void aLureOnlyLeadsAstrayAPetThatIsBothLooseAndUnruly() {
        assertEquals(0, CommandMath.distraction(100, 100));
        assertEquals(0, CommandMath.distraction(100, 0), "full obedience is never led off however loose");
        assertEquals(0, CommandMath.distraction(0, 100), "full self control is never led off however unruly");
        assertEquals(1, CommandMath.distraction(0, 0));
        assertEquals(.25, CommandMath.distraction(50, 50), 1e-9);
        assertTrue(CommandMath.distraction(90, 90) < CommandMath.distraction(60, 60));
        assertTrue(CommandMath.distraction(30, 60) > CommandMath.distraction(60, 60), "less obedience, more distraction");
        assertTrue(CommandMath.distraction(60, 30) > CommandMath.distraction(60, 60), "less self control, more distraction");
    }

    @Test void aPetBroughtBackIsNotLedOffAtOnce() {
        assertTrue(CommandMath.LURE_GRACE > 2 * CommandMath.LURE_ROLL, "several rolls pass before the same lure can take it again");
    }

    @Test void aDistractedPetDwellsLongerTheLessSelfControlItHas() {
        assertEquals(60, CommandMath.dwellTicks(100));
        assertEquals(180, CommandMath.dwellTicks(0));
        assertTrue(CommandMath.dwellTicks(20) > CommandMath.dwellTicks(80));
    }

    @Test void everyCommandHasAFiniteEndWhateverTheStats() {
        for (int obedience : new int[] {0, 50, 100})
            for (int control : new int[] {0, 50, 100}) {
                assertTrue(CommandMath.followTicks(obedience, control) <= 12000, "a follow lasts at most ten minutes");
                for (int grade = 0; grade <= 4; grade++) {
                    int stay = CommandMath.stayTicks(obedience, control, grade);
                    assertTrue(stay >= 600 && stay <= 6000, "stay " + stay);
                    assertTrue(CommandMath.fidgetAt(stay, control) < stay, "the fidget comes before the end");
                }
                assertTrue(CommandMath.nestHold(true, 1, control) <= 1200 && CommandMath.nestHold(false, 0, control) <= 400);
            }
        assertTrue(CommandMath.PENDING <= 600 && CommandMath.WALK <= 1200);
    }

    @Test void onlyAPetWithoutSelfControlCannotKeepStill() {
        assertEquals(0, CommandMath.restlessness(100));
        assertEquals(1, CommandMath.restlessness(0));
        assertTrue(CommandMath.restlessness(20) > CommandMath.restlessness(70));
    }

    @Test void aWellTaughtPetStaysLongerAndAFidgetyOneStartsPeekingSooner() {
        assertTrue(CommandMath.stayTicks(90, 90, 2) > CommandMath.stayTicks(30, 30, 0));
        assertTrue(CommandMath.stayTicks(60, 60, 3) > CommandMath.stayTicks(60, 60, 0), "a learnt wait lasts longer");
        assertEquals(6000, CommandMath.stayTicks(100, 100, 20), "capped");
        assertTrue(CommandMath.fidgetAt(2000, 10) < CommandMath.fidgetAt(2000, 90));
    }

    @Test void theWayAPetComesFollowsItsDreadThenItsTie() {
        assertEquals(Arrival.AFRAID, CommandMath.arrival(.7, .9));
        assertEquals(Arrival.WARY, CommandMath.arrival(.3, .9), "a tied pet that still dreads its owner creeps");
        assertEquals(Arrival.EAGER, CommandMath.arrival(0, .6));
        assertEquals(Arrival.PLAIN, CommandMath.arrival(0, .2));
        assertTrue(Arrival.EAGER.speed >= 1.15 && Arrival.PLAIN.speed < 1.15, "only the eager one runs");
        assertTrue(Arrival.WARY.speed < Arrival.PLAIN.speed && Arrival.AFRAID.speed < Arrival.WARY.speed);
    }

    @Test void onlyAGuiltyPetHesitatesAndTheLessSelfControlTheLonger() {
        assertEquals(0, CommandMath.hesitation(false, 0, 1));
        assertEquals(10, CommandMath.hesitation(true, 100, 1));
        assertEquals(60, CommandMath.hesitation(true, 0, 1));
        assertTrue(CommandMath.hesitation(true, 20, .8) > CommandMath.hesitation(true, 80, .8));
        assertTrue(CommandMath.hesitation(true, 40, 0) == 10 && CommandMath.hesitation(true, 40, .5) > 10);
    }

    @Test void aFollowerTrailsInsideAnOuterBandPastItsStopDistance() {
        for (int boldness : new int[] {0, 50, 100})
            for (int attachment : new int[] {0, 50, 100}) {
                double inner = CommandMath.followInner(boldness, attachment), outer = CommandMath.followOuter(boldness, attachment);
                assertTrue(inner >= 2.5 && inner <= 4.5, "inner " + inner);
                assertEquals(2.5, outer - inner, 1e-9);
                assertTrue(outer < CommandMath.LOSE_OWNER);
            }
        assertTrue(CommandMath.followInner(90, 10) > CommandMath.followInner(10, 90), "a bold loose pet trails farther than a clinging one");
    }

    @Test void aScoldedPetSulksLongerAndWalksSlower() {
        assertTrue(CommandMath.nestHold(true, 0, 100) > CommandMath.nestHold(false, 1, 0), "the shortest time-out beats the longest ordinary rest");
        assertTrue(CommandMath.nestHold(true, .9, 50) > CommandMath.nestHold(true, 0, 50), "a pet that dreads its owner stays in longer");
        assertTrue(CommandMath.nestHold(false, 0, 10) > CommandMath.nestHold(false, 0, 90), "a restless pet rests longer, a steady one less");
        assertTrue(CommandMath.nestSpeed(true) < CommandMath.nestSpeed(false));
    }

    @Test
    void onlyAnUnrulyBoldAndUnafraidPetIgnoresACall() {
        assertEquals(0, CommandMath.defiance(100, 100, 0, 0));
        assertEquals(0, CommandMath.defiance(0, 100, 1, 0), "one in dread comes");
        assertTrue(CommandMath.defiance(50, 50, 0, .5) < .2, "an ordinary pet nearly always comes");
        assertTrue(CommandMath.defiance(10, 90, 0, .1) > .6);
    }

    @Test
    void waitingLessonsKeepAPetWhereItWasTold() {
        assertEquals(.5, CommandMath.straying(50, 50, 0), 1e-9);
        for (int grade = 1; grade <= 3; grade++)
            assertTrue(CommandMath.straying(20, 20, grade) < CommandMath.straying(20, 20, grade - 1));
        assertEquals(0, CommandMath.straying(0, 0, 3));
        assertTrue(CommandMath.strayAfter(0, 0) >= 40 && CommandMath.strayAfter(100, 1) <= 160);
    }
}
