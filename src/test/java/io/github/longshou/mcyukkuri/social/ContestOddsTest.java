package io.github.longshou.mcyukkuri.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.social.ContestOdds.Level;
import io.github.longshou.mcyukkuri.social.ContestOdds.Side;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ContestOddsTest {
    private static Side side(double might, int boldness) { return new Side(might, boldness, 70, 0, 5); }

    @Test
    void mightKeepsATiredBodyAContestant() {
        assertEquals(ContestOdds.might(1, 1, 1, 0), .15, 1e-9);
        assertTrue(ContestOdds.might(1, 1, 1, 100) > ContestOdds.might(1, 1, 1, 40));
        assertTrue(ContestOdds.might(1, 1, .5, 100) < ContestOdds.might(1, 1, 1, 100));
    }

    @Test
    void identicalBodiesAreAnEvenDraw() {
        double gap = ContestOdds.gap(side(1, 85), side(1, 85));
        assertEquals(0, gap, 1e-9);
        assertEquals(.5, ContestOdds.winChance(gap), 1e-9);
        assertTrue(ContestOdds.firstWins(gap, .49));
        assertFalse(ContestOdds.firstWins(gap, .51));
    }

    @Test
    void aBoldBodyAgainstAShyOneIsLopsidedAndCertain() {
        double gap = ContestOdds.gap(side(1, 95), side(1, 12));
        assertTrue(ContestOdds.firstWins(gap, .999));
        assertFalse(ContestOdds.firstWins(-gap, 0));
    }

    @Test
    void theGapIsAntisymmetricAndTheDrawSplitsIt() {
        var a = side(1.2, 60);
        var b = side(.8, 70);
        assertEquals(ContestOdds.gap(a, b), -ContestOdds.gap(b, a), 1e-9);
        double gap = ContestOdds.gap(a, b);
        assertTrue(Math.abs(gap) < ContestOdds.LOPSIDED_GAP);
        assertTrue(ContestOdds.firstWins(gap, ContestOdds.winChance(gap) - .01));
        assertFalse(ContestOdds.firstWins(gap, ContestOdds.winChance(gap) + .01));
    }

    @Test
    void aBoldSmallBodyCanBeatATimidBigOne() {
        var small = new Side(.6, 90, 40, 0, 40);
        var big = new Side(1.0, 20, 80, 30, 5);
        assertTrue(ContestOdds.gap(small, big) > 0);
    }

    @Test
    void needAndFearShiftTheScore() {
        var calm = new Side(1, 50, 50, 0, 0);
        assertTrue(ContestOdds.will(new Side(1, 50, 50, 0, 80)) > ContestOdds.will(calm));
        assertTrue(ContestOdds.will(new Side(1, 50, 50, 60, 0)) < ContestOdds.will(calm));
        assertTrue(ContestOdds.will(new Side(1, 50, 90, 0, 0)) < ContestOdds.will(calm));
    }

    @Test
    void sumoPushedFaceCoversAllFourFacesAndNeverRepeatsPrevious() {
        Set<String> expected = Set.of("confused", "surprise", "blank_confused", "impact");
        for (int boldness : new int[]{10, 50, 95}) {
            for (int selfControl : new int[]{15, 85}) {
                Set<String> seen = new HashSet<>();
                for (int i = 0; i < 100; i++) {
                    String face = ContestOdds.sumoPushedFace(boldness, selfControl, "", i / 100.0);
                    assertTrue(expected.contains(face), "unexpected face " + face);
                    seen.add(face);
                }
                assertEquals(expected, seen, "all four faces must stay reachable for boldness=" + boldness + " selfControl=" + selfControl);
            }
        }
        for (String previous : expected) {
            for (int i = 0; i < 50; i++) {
                String next = ContestOdds.sumoPushedFace(60, 50, previous, i / 50.0);
                assertFalse(previous.equals(next), "repeated previous face " + previous);
            }
        }
    }

    @Test
    void sumoPushedFaceLeansGritForBoldAndPuzzledForTimid() {
        int boldGrit = 0, timidGrit = 0, timidPuzzled = 0, boldPuzzled = 0;
        for (int i = 0; i < 200; i++) {
            double roll = i / 200.0;
            String boldFace = ContestOdds.sumoPushedFace(95, 20, "", roll);
            String timidFace = ContestOdds.sumoPushedFace(10, 85, "", roll);
            if ("impact".equals(boldFace)) boldGrit++;
            if ("impact".equals(timidFace)) timidGrit++;
            if ("confused".equals(timidFace)) timidPuzzled++;
            if ("confused".equals(boldFace)) boldPuzzled++;
        }
        assertTrue(boldGrit > timidGrit);
        assertTrue(timidPuzzled > boldPuzzled);
    }

    @Test
    void sumoShoveFaceExcludesTearfulAndAshamedAndRepeats() {
        Set<String> expected = Set.of("angry", "surprise", "pursed", "down_angry");
        for (int boldness : new int[]{10, 50, 95}) {
            for (int selfControl : new int[]{15, 85}) {
                Set<String> seen = new HashSet<>();
                for (int i = 0; i < 100; i++) {
                    String face = ContestOdds.sumoShoveFace(boldness, selfControl, "", i / 100.0);
                    assertTrue(expected.contains(face), "unexpected shove face " + face);
                    seen.add(face);
                }
                assertEquals(expected, seen, "all four shove faces reachable for b=" + boldness + " c=" + selfControl);
            }
        }
        for (String previous : expected) {
            for (int i = 0; i < 50; i++) {
                String next = ContestOdds.sumoShoveFace(60, 50, previous, i / 50.0);
                assertFalse(previous.equals(next), "repeated previous shove face " + previous);
            }
        }
    }

    @Test
    void temperRunsFromMildToFierce() {
        assertEquals(0, ContestOdds.temper(0, 100, 100), 1e-9);
        assertEquals(100, ContestOdds.temper(100, 0, 0), 1e-9);
        assertTrue(ContestOdds.temper(80, 20, 30) > ContestOdds.temper(40, 60, 60));
    }

    @Test
    void bondBrakeCoolsByAffinityOwnerAndKin() {
        assertEquals(0, ContestOdds.bondBrake(0, 0, false, false), 1e-9);
        assertEquals(25, ContestOdds.bondBrake(100, 100, false, false), 1e-9);
        assertEquals(-15, ContestOdds.bondBrake(-100, -100, false, false), 1e-9);
        assertTrue(ContestOdds.bondBrake(40, 40, true, false) > ContestOdds.bondBrake(40, 40, false, false));
        assertTrue(ContestOdds.bondBrake(40, 40, false, true) > ContestOdds.bondBrake(40, 40, false, false));
    }

    @Test
    void pairImportanceWeighsTheNeedierSideMore() {
        assertEquals(60, ContestOdds.pairImportance(100, 0));
        assertEquals(50, ContestOdds.pairImportance(50, 50));
        assertEquals(ContestOdds.pairImportance(20, 90), ContestOdds.pairImportance(90, 20));
    }

    @Test
    void aScarceWildFoodBoutRunsHotterThanAFriendlyToyBout() {
        // The food_contest pair: two unowned hungry strays over the only apple, need 62/56, an ordinary apple, temper 52.
        int foodA = ContestOdds.foodImportance(62, 4, true, true);
        int foodB = ContestOdds.foodImportance(56, 4, true, true);
        double foodHeat = ContestOdds.heat(ContestOdds.pairImportance(foodA, foodB), 52, 0, -4);
        // The toy_contest pair: two bored Marisa, importance 45 each (15 + 30 over the last 80 boredom), temper 52.
        double toyHeat = ContestOdds.heat(ContestOdds.pairImportance(45, 45), 52, 0, -2);
        assertTrue(foodHeat > toyHeat);
        assertEquals(Level.PUFF_DECIDE, ContestOdds.level(3, foodHeat, true, true, false));
        assertEquals(Level.SUMO_DECIDE, ContestOdds.level(3, toyHeat, true, true, false));
        // Scarcity is what turns it fierce: the same hungry pair over food that is not the only portion still sumo.
        int plainA = ContestOdds.foodImportance(62, 4, false, false);
        int plainB = ContestOdds.foodImportance(56, 4, false, false);
        assertEquals(Level.SUMO_DECIDE,
                ContestOdds.level(3, ContestOdds.heat(ContestOdds.pairImportance(plainA, plainB), 52, 0, -4), true, true, false));
    }

    @Test
    void aSumoStandoffIsFocusedAndNeverSmug() {
        assertEquals("pursed", ContestOdds.standoffFace(Level.SUMO_DECIDE, 95, 10));
        assertEquals("pursed", ContestOdds.standoffFace(Level.SUMO_DECIDE, 10, 90));
    }

    @Test
    void aFierceStandoffIsAGlareShapedByBoldnessAndControl() {
        for (int boldness : new int[]{10, 55, 95}) {
            for (int selfControl : new int[]{15, 85}) {
                String face = ContestOdds.standoffFace(Level.PUFF_DECIDE, boldness, selfControl);
                assertNotEquals("smug", face);
                assertTrue(Set.of("angry", "angry_stare", "pursed").contains(face), "unexpected standoff face " + face);
            }
        }
        // A timid puffer never shows a lowered, sulky brow before its first puff; a timid attacker keeps its lowered glare.
        assertEquals("pursed", ContestOdds.standoffFace(Level.PUFF_DECIDE, 10, 90));
        assertEquals("down_angry", ContestOdds.standoffFace(Level.ATTACK_DECIDE, 10, 90));
        assertEquals("angry_stare", ContestOdds.standoffFace(Level.PUFF_DECIDE, 95, 20));
        assertEquals("angry", ContestOdds.standoffFace(Level.PUFF_DECIDE, 95, 80));
    }

    @Test
    void heatStaysInRangeAndRisesWithTemperAndPrize() {
        assertEquals(0, ContestOdds.heat(0, 0, 25, -5), 1e-9);
        assertEquals(95, ContestOdds.heat(100, 100, 0, 5), 1e-9);
        assertTrue(ContestOdds.heat(90, 70, 0, 0) > ContestOdds.heat(20, 70, 0, 0));
        assertTrue(ContestOdds.heat(90, 70, 25, 0) < ContestOdds.heat(90, 70, 0, 0));
        assertEquals(ContestOdds.yieldGap(10), 47.5, 1e-9);
    }

    @Test
    void jitterIsStablePerPairAndSmall() {
        UUID a = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID b = UUID.fromString("00000000-0000-0000-0000-000000000002");
        int jitter = ContestOdds.jitter(a, b);
        assertEquals(jitter, ContestOdds.jitter(a, b));
        assertEquals(jitter, ContestOdds.jitter(b, a));
        for (int i = 0; i < 200; i++) {
            UUID other = new UUID(0, i);
            int value = ContestOdds.jitter(a, other);
            assertTrue(value >= -5 && value <= 5, "jitter out of range " + value);
        }
    }

    @Test
    void evenPairsNeedWarmthAndACloseGap() {
        assertTrue(ContestOdds.even(10, 40));
        assertFalse(ContestOdds.even(10, 10));
        assertFalse(ContestOdds.even(80, 40));
        assertFalse(ContestOdds.even(80, 100));
        assertTrue(ContestOdds.even(-10, 60));
    }

    @Test
    void levelFollowsGapHeatRuleAndFitness() {
        assertEquals(Level.POLITE_YIELD, ContestOdds.level(80, 40, true, true, true));
        assertEquals(Level.COMPLAIN_YIELD, ContestOdds.level(80, 40, true, true, false));
        assertEquals(Level.POLITE_YIELD, ContestOdds.level(10, 10, true, true, true));
        assertEquals(Level.SUMO_DECIDE, ContestOdds.level(10, 40, true, true, false));
        assertEquals(Level.PUFF_DECIDE, ContestOdds.level(10, 70, true, true, false));
        assertEquals(Level.PUFF_DECIDE, ContestOdds.level(10, 90, true, false, false));
        assertEquals(Level.ATTACK_DECIDE, ContestOdds.level(10, 90, true, true, false));
        assertEquals(Level.PUFF_DECIDE, ContestOdds.level(10, 70, false, true, false));
        assertEquals(Level.COMPLAIN_YIELD, ContestOdds.level(10, 40, false, true, false));
    }

    @Test
    void aBodyPuffsAsBigAsItsRealBodyAndItsWillAllow() {
        // Healthy Reimu (width .75, might 1, energy 95): a bold needy one gives it all, a frightened one holds half back.
        double sound = ContestOdds.might(.75, 1, 1, 95);
        assertEquals(3, ContestOdds.puffCap(sound, 100));
        assertEquals(2, ContestOdds.puffCap(sound, 0));
        // A strong Marisa that wants it badly reaches the biggest puff; a worn-out body cannot swell whatever it wants.
        assertEquals(4, ContestOdds.puffCap(ContestOdds.might(.75, 1.1, 1, 95), 126));
        assertEquals(1, ContestOdds.puffCap(ContestOdds.might(.75, 1.1, 1, 16), 126));
        for (double might = 0; might <= 2; might += .1)
            for (double will = -50; will <= 150; will += 10) {
                int cap = ContestOdds.puffCap(might, will);
                assertTrue(cap >= 1 && cap <= ContestOdds.PUFF_SIZES);
            }
    }

    @Test
    void theWinnerAlwaysPuffsVisiblyBigger() {
        for (int w = 1; w <= ContestOdds.PUFF_SIZES; w++)
            for (int l = 1; l <= ContestOdds.PUFF_SIZES; l++) {
                int[] caps = ContestOdds.puffCaps(w, l);
                assertTrue(caps[0] > caps[1], w + "/" + l);
                assertTrue(caps[0] <= ContestOdds.PUFF_SIZES && caps[1] >= 1);
                if (w > l) assertEquals(w, caps[0]);
            }
    }

    @Test
    void theOutPuffedHoldsOnLongerWhenBoldAndNeedyAndAlwaysWithinTheBout() {
        assertTrue(ContestOdds.nerve(30) < ContestOdds.nerve(90));
        for (double will = -60; will <= 160; will += 5) {
            int nerve = ContestOdds.nerve(will);
            assertTrue(nerve >= ContestOdds.NERVE_MIN && nerve <= ContestOdds.NERVE_MAX, "will " + will + " nerve " + nerve);
        }
        assertEquals(ContestOdds.NERVE_MIN, ContestOdds.nerve(0));
        assertEquals(ContestOdds.NERVE_MAX, ContestOdds.nerve(200));
    }

    @Test
    void aTimidOrAfraidFaltererGivesMoreGroundThanABoldOne() {
        assertTrue(ContestOdds.falterStep(20, 0) > ContestOdds.falterStep(90, 0));
        assertTrue(ContestOdds.falterStep(90, 50) > ContestOdds.falterStep(90, 0));
        for (int b = 0; b <= 100; b += 10)
            for (int f = 0; f <= 100; f += 10) {
                double step = ContestOdds.falterStep(b, f);
                assertTrue(step >= .12 && step <= .30, b + "/" + f + " " + step);
            }
    }

    @Test
    void twoSwollenBodiesStandApartByTheirOwnWidthsAndBiggestPuffs() {
        double small = ContestOdds.puffStand(.6, 1, .6, 1), big = ContestOdds.puffStand(.6, 4, .6, 4);
        assertTrue(big > small);
        // Each body swollen to its cap (surface to surface) leaves the room clear.
        assertEquals(ContestOdds.PUFF_ROOM, big - (.6 * ContestOdds.puffScale(4) * 2) / 2, 1e-9);
        assertTrue(ContestOdds.puffScale(4) > ContestOdds.puffScale(3));
        assertEquals(1.504, ContestOdds.puffScale(4), 1e-9);
    }

    @Test
    void puffStandIsStrictlyBiggerForEveryBiggerCap() {
        // Contest.fitCaps shrinks caps until a pair fits, and treats a distance tighter than even the smallest (1/1) pair as no
        // pair fitting at all: that only makes sense because every bigger cap on either side needs strictly more room, never less.
        double width = .80;
        for (int lower = 1; lower < ContestOdds.PUFF_SIZES; lower++) {
            assertTrue(ContestOdds.puffStand(width, lower + 1, width, 1) > ContestOdds.puffStand(width, lower, width, 1));
            assertTrue(ContestOdds.puffStand(width, 1, width, lower + 1) > ContestOdds.puffStand(width, 1, width, lower));
        }
    }

    @Test
    void puffCapsAlwaysReturnsAStrictlyUnequalPair() {
        // A tied pair never shows a real winner (S2/M10): puffCaps must always separate a tie, even at the ceiling.
        for (int a = 1; a <= ContestOdds.PUFF_SIZES; a++)
            for (int b = 1; b <= ContestOdds.PUFF_SIZES; b++) {
                int[] caps = ContestOdds.puffCaps(a, b);
                assertNotEquals(caps[0], caps[1], "puffCaps(" + a + "," + b + ") tied at " + caps[0]);
            }
    }

    @Test
    void onlySoundBodiesFight() {
        assertTrue(ContestOdds.fitToFight(20, 20, 100));
        assertTrue(ContestOdds.fitToFight(10, 20, 20));
        assertFalse(ContestOdds.fitToFight(9, 20, 100));
        assertFalse(ContestOdds.fitToFight(20, 20, 19));
        assertFalse(ContestOdds.fitToFight(3, 20, 100));
    }

    @Test
    void visibleCrewBackingIsSmallAndCapped() {
        var alone = new Side(1, 50, 50, 0, 0);
        assertEquals(0, ContestOdds.crewBacking(-2), 1e-9);
        assertEquals(ContestOdds.CREW_WILL, ContestOdds.will(new Side(1, 50, 50, 0, 0, 1)) - ContestOdds.will(alone), 1e-9);
        assertEquals(ContestOdds.CREW_WILL * ContestOdds.CREW_CAP,
                ContestOdds.will(new Side(1, 50, 50, 0, 0, ContestOdds.CREW_CAP + 5)) - ContestOdds.will(alone), 1e-9);
        assertTrue(ContestOdds.will(alone) < ContestOdds.will(new Side(1, 50, 50, 0, 0, 2)));
    }

    @Test
    void aBoldHealthyBossBackedByItsCrewOutPuffsAnAverageKeeper() {
        // The stand-off scene: a keeper that stands and puffs (bold 60, friendly 45, tired from waking, energy 50) against a
        // healthy bold boss (bold 76, unfriendly 20, hungry need 60) that sees two crewmates backing it.
        var keeper = new Side(.375, 60, 45, 0, 55);
        var boss = new Side(.75, 76, 20, 0, 60, 2);
        double gap = ContestOdds.gap(keeper, boss);
        assertTrue(gap <= -ContestOdds.LOPSIDED_GAP, "gap=" + gap);
        assertFalse(ContestOdds.firstWins(gap, 0.0));
        int keeperCap = ContestOdds.puffCap(keeper.might(), ContestOdds.will(keeper));
        int bossCap = ContestOdds.puffCap(boss.might(), ContestOdds.will(boss));
        int[] caps = ContestOdds.puffCaps(bossCap, keeperCap);
        assertTrue(caps[0] > caps[1], "boss " + caps[0] + " keeper " + caps[1]);
    }

    @Test
    void aClearlyBiggerBolderKeeperOutPuffsTheBossAndItsCrew() {
        // Reverse case: a bigger body (Myon might 1.05) with boldness 100 and an unfriendly line over the same larder
        // beats the boss even with two crewmates backing it.
        var keeper = new Side(1.05, 100, 20, 0, 55);
        var boss = new Side(.75, 76, 20, 0, 60, 2);
        double gap = ContestOdds.gap(keeper, boss);
        assertTrue(gap > 0, "gap=" + gap);
        assertTrue(ContestOdds.firstWins(gap, .5));
        assertTrue(ContestOdds.winChance(gap) > .8);
        int keeperCap = ContestOdds.puffCap(keeper.might(), ContestOdds.will(keeper));
        int bossCap = ContestOdds.puffCap(boss.might(), ContestOdds.will(boss));
        int[] caps = ContestOdds.puffCaps(keeperCap, bossCap);
        assertTrue(caps[0] > caps[1], "keeper " + caps[0] + " boss " + caps[1]);
    }

    @Test
    void contestLoserFaceSplitsByPersonalityAndNeverPuffs() {
        assertEquals("ashamed", ContestOdds.contestLoserFace(12, 80, 70));
        assertEquals("disappointed", ContestOdds.contestLoserFace(12, 80, 30));
        assertEquals("annoyed", ContestOdds.contestLoserFace(85, 30, 70));
        assertEquals("down_angry", ContestOdds.contestLoserFace(85, 30, 30));
        assertEquals("hmph", ContestOdds.contestLoserFace(85, 70, 70));
        for (int b = 0; b <= 100; b += 10) {
            for (int c = 0; c <= 100; c += 25) {
                for (int f = 0; f <= 100; f += 25) {
                    assertFalse("puff_open".equals(ContestOdds.contestLoserFace(b, c, f)));
                }
            }
        }
    }

    @Test
    void onlyABoldWinnerThatCaresLittleForOthersGloats() {
        assertEquals("gloating", ContestOdds.contestWinnerFace(85, 30));
        assertEquals("smug", ContestOdds.contestWinnerFace(85, 70));
        assertEquals("smug", ContestOdds.contestWinnerFace(12, 30));
    }

    @Test
    void aPlayedSumoIsLostWithoutTearsOrRage() {
        assertEquals("good_loser", ContestOdds.sumoLoserFace(85, 30, 70));
        assertEquals("hmph", ContestOdds.sumoLoserFace(85, 30, 30));
        assertEquals("ashamed", ContestOdds.sumoLoserFace(12, 30, 70));
        assertEquals("disappointed", ContestOdds.sumoLoserFace(12, 80, 30));
    }

    @Test
    void nursingPregnantOrRecoveringParentsCannotStartOrContinueLeisureSumo() {
        for (boolean inBout : new boolean[]{false, true}) {
            assertTrue(ContestOdds.sumoEligible(true, false, false, false, false, inBout));
            assertFalse(ContestOdds.sumoEligible(false, false, false, false, false, inBout));
            assertFalse(ContestOdds.sumoEligible(true, false, true, false, false, inBout));
            assertFalse(ContestOdds.sumoEligible(true, false, false, true, false, inBout));
            assertFalse(ContestOdds.sumoEligible(true, false, false, false, true, inBout));
        }
    }

    @Test
    void falteringBlocksEntryButDoesNotEndSumoAfterAShove() {
        assertFalse(ContestOdds.sumoEligible(true, true, false, false, false, false));
        assertTrue(ContestOdds.sumoEligible(true, true, false, false, false, true));
    }

    @Test
    void playSumoAllowsNonBabyYoungAndParentsWithSafeYoung() {
        for (boolean inBout : new boolean[]{false, true}) {
            assertTrue(ContestOdds.playSumoEligible(true, false, false, false, false, inBout));
            assertFalse(ContestOdds.playSumoEligible(false, false, false, false, false, inBout));
            assertFalse(ContestOdds.playSumoEligible(true, false, true, false, false, inBout));
            assertFalse(ContestOdds.playSumoEligible(true, false, false, true, false, inBout));
            assertFalse(ContestOdds.playSumoEligible(true, false, false, false, true, inBout));
        }
        assertFalse(ContestOdds.playSumoEligible(true, true, false, false, false, false));
        assertTrue(ContestOdds.playSumoEligible(true, true, false, false, false, true));
    }

    @Test
    void sumoWantStaysInOldRangeAndYieldsToHungerRestWeatherFearAndWorry() {
        double marisaPeak = ContestOdds.sumoWant(2.0f, 100, 100, 100, 100, 100, 0, 100, 0, 30, 0, false, false, false, false);
        assertEquals(54.0, marisaPeak, 1e-9);
        double marisa = ContestOdds.sumoWant(2.0f, 40, 95, 90, 70, 50, 0, 90, 0, 0, 0, false, false, false, false);
        double myon = ContestOdds.sumoWant(1.8f, 40, 95, 90, 70, 50, 0, 90, 0, 0, 0, false, false, false, false);
        double reimu = ContestOdds.sumoWant(1.0f, 40, 95, 90, 70, 50, 0, 90, 0, 0, 0, false, false, false, false);
        double patchouli = ContestOdds.sumoWant(0.5f, 40, 95, 90, 70, 50, 0, 90, 0, 0, 0, false, false, false, false);
        assertTrue(marisa > myon && myon > reimu && reimu > patchouli);
        // Ordinary meal (45 at full, 52.3 at nutrition 65), rest time (48) and rain cover floor (24) beat sumo.
        assertTrue(ContestOdds.sumoWant(2.0f, 100, 100, 65, 100, 100, 0, 100, 0, 30, 0, false, false, false, false) < 52.3);
        assertTrue(ContestOdds.sumoWant(2.0f, 100, 100, 100, 100, 100, 0, 100, 0, 30, 0, true, false, false, false) < 48.0);
        assertTrue(ContestOdds.sumoWant(2.0f, 100, 100, 100, 100, 100, 0, 100, 0, 30, 0, false, true, false, false) < 24.0);
        assertTrue(ContestOdds.sumoWant(2.0f, 100, 100, 100, 100, 100, 0, 100, 0, 30, 0, false, false, true, false) < marisaPeak);
        assertTrue(ContestOdds.sumoWant(2.0f, 100, 100, 100, 100, 100, 0, 100, 0, 30, 0, false, false, false, true) < marisaPeak);
        // Dirt, mild worry, hostility and fear lower the wish; high worry fades to 0 by 35..55.
        double worried = ContestOdds.sumoWant(2.0f, 40, 95, 90, 70, 50, 35, 90, 0, 0, 0, false, false, false, false);
        double dirty = ContestOdds.sumoWant(2.0f, 40, 95, 90, 70, 50, 0, 20, 3, 0, 0, false, false, false, false);
        double hostile = ContestOdds.sumoWant(2.0f, 40, 95, 90, 70, 50, 0, 90, 0, -25, 0, false, false, false, false);
        double friendly = ContestOdds.sumoWant(2.0f, 40, 95, 90, 70, 50, 0, 90, 0, 25, 0, false, false, false, false);
        double fearful = ContestOdds.sumoWant(2.0f, 40, 95, 90, 70, 50, 0, 90, 0, 0, 20, false, false, false, false);
        assertTrue(worried > 0 && worried < marisa);
        assertEquals(0.0, ContestOdds.sumoWant(2.0f, 100, 100, 100, 50, 50, 45, 100, 0, 30, 0, false, false, false, false), 1e-9);
        assertEquals(0.0, ContestOdds.sumoWant(2.0f, 100, 100, 100, 100, 100, 55, 100, 0, 30, 0, false, false, false, false), 1e-9);
        assertTrue(dirty > 0 && dirty < marisa);
        assertTrue(hostile < marisa);
        assertTrue(friendly > marisa);
        assertTrue(fearful < marisa);
        assertEquals(0.0, ContestOdds.sumoWant(2.0f, 40, 95, 90, 70, 50, 0, 90, 0, 0, 40, false, false, false, false), 1e-9);
        // Age band, size match, bully/quarrel and fear decline gates.
        assertTrue(ContestOdds.sumoPeersMatch(false, false, 0.45, 0.50));
        assertFalse(ContestOdds.sumoPeersMatch(false, true, 0.50, 0.55));
        assertFalse(ContestOdds.sumoPeersMatch(true, true, 0.80, 0.55));
        assertFalse(ContestOdds.sumoAllowedPair(true, 0));
        assertFalse(ContestOdds.sumoAllowedPair(false, ContestOdds.SUMO_FEAR_DECLINE));
        assertTrue(ContestOdds.sumoAllowedPair(false, ContestOdds.SUMO_FEAR_DECLINE - 1));
    }

    /** The fear one blow leaves of the one that struck it (YukkuriPersonality.attacked). */
    private static final int BLOW_FEAR = 25;

    /** The blows of a stick (1.5 of the hunter's 10 health) after which a hunter gives up against an unhurt Myon, or 7 when it never does. */
    private static int blowsTaken(int boldness, double nutrition, double energy) {
        for (int blows = 1; blows < 7; blows++) {
            double own = ContestOdds.might(.8, 1, 1 - .15 * blows, energy), myon = ContestOdds.might(.75, 1.4, 1, 100);
            if (!ContestOdds.standsUp(1 - .15 * blows, ContestOdds.combatScore(boldness, 100 - nutrition, Math.min(100, blows * BLOW_FEAR), own, myon))) return blows;
        }
        return 7;
    }

    @Test
    void anOrdinaryHungryHunterIsDrivenOffWithHealthLeft() {
        assertEquals(3, blowsTaken(55, 10, 100));
        for (int boldness = 0; boldness <= 100; boldness += 5) assertTrue(blowsTaken(boldness, 0, 100) <= 4, "boldness " + boldness);
    }

    @Test
    void courageHungerAndStrengthEachKeepItAtItLonger() {
        assertTrue(blowsTaken(80, 10, 100) > blowsTaken(40, 10, 100));
        assertTrue(blowsTaken(55, 5, 100) > blowsTaken(55, 70, 100));
        double fresh = ContestOdds.combatScore(55, 90, 25, ContestOdds.might(.8, 1, .85, 100), 1);
        assertTrue(fresh > ContestOdds.combatScore(55, 90, 25, ContestOdds.might(.8, 1, .85, 30), 1), "tired");
        assertTrue(fresh > ContestOdds.combatScore(55, 90, 25, ContestOdds.might(.8, 1, .4, 100), 1), "hurt");
    }

    @Test
    void theOneThatBeatItIsLeftAloneUntilTheFearFades() {
        double own = ContestOdds.might(.8, 1, 1, 100), myon = ContestOdds.might(.75, 1.4, 1, 100);
        assertTrue(ContestOdds.combatScore(55, 90, 0, own, myon) >= ContestOdds.STAND);
        assertTrue(ContestOdds.combatScore(55, 60, 75, own, myon) < ContestOdds.STAND);
    }

    @Test
    void aPeerThatHasNothingToGainAnswersAsItsCourageAllows() {
        assertTrue(ContestOdds.combatScore(70, 0, BLOW_FEAR, 1, 1) >= ContestOdds.STAND);
        assertTrue(ContestOdds.combatScore(50, 0, BLOW_FEAR, 1, 1) < ContestOdds.STAND);
    }
}
