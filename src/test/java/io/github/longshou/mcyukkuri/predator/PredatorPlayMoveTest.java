package io.github.longshou.mcyukkuri.predator;

import static io.github.longshou.mcyukkuri.predator.PredatorPlayMove.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.predator.PredatorPlayMove.Flavour;
import io.github.longshou.mcyukkuri.predator.PredatorPlayMove.Move;
import org.junit.jupiter.api.Test;

class PredatorPlayMoveTest {
    private static final Move LAST = null;

    @Test void anInfeasibleMoveNeverWeighsAndIsNeverChosen() {
        assertEquals(0, weight(Move.SWAT, false, true, true, 100, 0, 100, 1));
        assertEquals(0, weight(Move.PIN, true, false, true, 100, 0, 100, 1));
        assertEquals(0, weight(Move.LIFT_DROP, true, true, false, 100, 0, 100, 1));
        for (int i = 0; i < 100; i++)
            for (Flavour flavour : Flavour.values())
                assertEquals(Move.NIP, choose(flavour, LAST, false, false, false, 100, 0, 100, 1, i / 100.0));
    }

    @Test void aBoldBodySwatsAndPinsMoreAndNipsLess() {
        assertTrue(weight(Move.SWAT, true, true, true, 90, 20, 50, .5) > weight(Move.SWAT, true, true, true, 20, 20, 50, .5));
        assertTrue(weight(Move.PIN, true, true, true, 90, 20, 50, .5) > weight(Move.PIN, true, true, true, 20, 20, 50, .5));
        assertTrue(weight(Move.NIP, true, true, true, 90, 20, 50, .5) < weight(Move.NIP, true, true, true, 20, 20, 50, .5));
    }

    @Test void aPatientBodyPinsMoreAndAWarmBodySwatsLess() {
        assertTrue(weight(Move.PIN, true, true, true, 50, 20, 85, .5) > weight(Move.PIN, true, true, true, 50, 20, 25, .5));
        assertTrue(weight(Move.SWAT, true, true, true, 50, 90, 50, .5) < weight(Move.SWAT, true, true, true, 50, 30, 50, .5));
    }

    /** LIFT is "timid but curious" (lead review 12-07): patient still lifts more, but bold now lifts LESS, the
     *  opposite of SWAT/PIN, so no two moves share the same boldness lean. */
    @Test void aPatientBodyLiftsMoreAndABoldBodyLiftsLess() {
        assertTrue(weight(Move.LIFT_DROP, true, true, true, 50, 20, 85, .5) > weight(Move.LIFT_DROP, true, true, true, 50, 20, 25, .5));
        assertTrue(weight(Move.LIFT_DROP, true, true, true, 90, 20, 50, .5) < weight(Move.LIFT_DROP, true, true, true, 20, 20, 50, .5));
    }

    /** Each move owns one corner of the (boldness, self-control) plane (lead review 12-07: one scene per move must
     *  show its own move first, not a mixed bag): staged squarely in its own corner, a move's share of the total
     *  weight is high enough that it wins at least 4 of 5 independent draws (binomial P(X>=4,n=5)>=0.9 at the
     *  probabilities asserted below). */
    @Test void eachMoveDominatesItsOwnPersonalityCorner() {
        // Every move scene stages one Flandre and one Remilia in the same corner, so the corner must win for both kinds,
        // including the kind whose taste favours the other moves.
        for (Flavour flavour : Flavour.values()) {
            // NIP's own corner: the least bold a hunter can be and still hunt (boldness 38, just clear of
            // Temperament.Gate.TIMID's 35 cutoff), impulsive, warm, close to its own floor. Pass 1 has no last move
            // (strict no-repeat excludes NIP once it was just played).
            assertDominant(Move.NIP, choiceWeights(flavour, null, true, true, true, 38, 90, 20, .3), .88);
            // SWAT's own corner: bold, impulsive (low self-control); not the last move, so no halving.
            assertDominant(Move.SWAT, choiceWeights(flavour, null, true, true, true, 90, 20, 20, .6), .9);
            // PIN's own corner: bold and self-controlled.
            assertDominant(Move.PIN, choiceWeights(flavour, null, true, true, true, 90, 50, 90, .6), .9);
            // LIFT's own corner: as low a boldness as a hunter can still hunt at, but curious (high self-control).
            assertDominant(Move.LIFT_DROP, choiceWeights(flavour, null, true, true, true, 38, 20, 90, .6), .85);
        }
    }

    /** The nip scene's exact staging (boldness 36, friendliness 90, self-control 20, satiety about .15 at midday: floor
     *  16.7 under hunt line 38.3, nutrition 20) opens on the nip for either kind with the move's shared floor as the only
     *  leak (first pass, so no repeat penalty): the scene's "first hit is a nip" check fails only about 6% of lanes. */
    @Test void theNipSceneStagingOpensOnTheNipForBothKinds() {
        for (Flavour flavour : Flavour.values())
            assertDominant(Move.NIP, choiceWeights(flavour, null, true, true, true, 36, 90, 20, .15), .93);
    }

    /** Flandre's innocent games and Remilia's haughty blows tilt two otherwise identical individuals apart (project
     *  design: the two kinds no longer play exactly alike), and the tilt is the same quarter for every favoured move. */
    @Test void eachKindLeansTowardItsOwnTasteBetweenEqualPersonalities() {
        int bold = 63, friendly = 55, control = 57;   // the middle of the plane: no corner owns the pick
        double[] innocent = choiceWeights(Flavour.INNOCENT, null, true, true, true, bold, friendly, control, .5);
        double[] haughty = choiceWeights(Flavour.HAUGHTY, null, true, true, true, bold, friendly, control, .5);
        assertTrue(share(Move.NIP, innocent) + share(Move.LIFT_DROP, innocent) > share(Move.NIP, haughty) + share(Move.LIFT_DROP, haughty));
        assertTrue(share(Move.SWAT, haughty) + share(Move.PIN, haughty) > share(Move.SWAT, innocent) + share(Move.PIN, innocent));
        for (Move move : Move.values()) {
            double base = weight(move, true, true, true, bold, friendly, control, .5);
            assertEquals(base * (Flavour.INNOCENT.favours(move) ? FAVOURED : 1), innocent[move.ordinal()], 1e-12);
            assertEquals(base * (Flavour.HAUGHTY.favours(move) ? FAVOURED : 1), haughty[move.ordinal()], 1e-12);
        }
    }

    private static double[] choiceWeights(Flavour flavour, Move last, boolean swatFeasible, boolean pinFeasible, boolean liftFeasible,
                                          int boldness, int friendliness, int selfControl, double satiety) {
        double[] weights = new double[Move.values().length];
        boolean hasAlternative = false;
        for (Move move : Move.values())
            if (move != last && (move == Move.NIP || move == Move.SWAT && swatFeasible || move == Move.PIN && pinFeasible || move == Move.LIFT_DROP && liftFeasible)) {
                hasAlternative = true;
                break;
            }
        for (Move move : Move.values()) {
            if (hasAlternative && move == last) continue;
            double w = weight(move, swatFeasible, pinFeasible, liftFeasible, boldness, friendliness, selfControl, satiety);
            if (flavour.favours(move)) w *= FAVOURED;
            weights[move.ordinal()] = w;
        }
        return weights;
    }

    private static double share(Move move, double[] weights) {
        double total = 0;
        for (double w : weights) total += w;
        return weights[move.ordinal()] / total;
    }

    private static void assertDominant(Move move, double[] weights, double minShare) {
        double total = 0;
        for (double w : weights) total += w;
        double share = weights[move.ordinal()] / total;
        assertTrue(share >= minShare, move + " only holds " + share + " of the total, below " + minShare);
    }

    @Test void aHunterNeverRepeatsWhenAnotherMoveIsFeasible() {
        for (Move last : Move.values())
            for (Flavour flavour : Flavour.values())
                for (int i = 0; i < 100; i++)
                    assertNotEquals(last, choose(flavour, last, true, true, true, 90, 20, 20, .6, i / 100.0));
    }

    @Test void aRepeatOfTheLastMoveOnlyHappensAsTheSoleFallback() {
        for (int i = 0; i < 100; i++)
            assertEquals(Move.NIP, choose(Flavour.HAUGHTY, Move.SWAT, true, false, false, 90, 14, 0, .5, i / 100.0));
        // With only the nip feasible the repeat check never blocks the fallback.
        assertEquals(Move.NIP, choose(Flavour.HAUGHTY, Move.NIP, false, false, false, 50, 40, 50, .5, .5));
    }

    @Test void ageAndBoredomShapePlayAndRelease() {
        assertTrue(agePlaySpan(false, false) > agePlaySpan(true, false));
        assertTrue(agePlaySpan(true, false) > agePlaySpan(true, true));
        assertTrue(ageBudgetScale(true, false) > ageBudgetScale(true, true));
        assertEquals(0, youngClumsyWhiff(true), 1e-9);
        assertTrue(youngClumsyWhiff(false) > 0);
        assertTrue(ageMoveBias(Move.NIP, false, false) > ageMoveBias(Move.NIP, true, true));
        assertTrue(ageMoveBias(Move.PIN, true, true) > ageMoveBias(Move.PIN, false, false));
        assertFalse(boredLetsGo(.5, 40, 90, 0));
        assertTrue(boredLetsGo(.95, 40, 90, .05));
    }

    @Test void pinHoldStaysInItsIntervalAndGrowsWithPatience() {
        for (int selfControl = 0; selfControl <= 100; selfControl += 10)
            for (int boldness = 0; boldness <= 100; boldness += 10) {
                int ticks = pinTicks(selfControl, boldness);
                assertTrue(ticks >= 50 && ticks <= 80, "hold " + ticks + " outside 50..80");
            }
        assertTrue(pinTicks(85, 90) > pinTicks(25, 20));
    }

    @Test void struggleStaysInItsIntervalAndComesSoonerForStrongBoldPrey() {
        for (int boldness = 0; boldness <= 100; boldness += 10)
            for (double might = 1.0; might <= 1.5; might += .1) {
                int ticks = struggleInterval(boldness, might);
                assertTrue(ticks >= 30 && ticks <= 50, "interval " + ticks + " outside 30..50");
            }
        assertTrue(struggleInterval(90, 1.5) < struggleInterval(20, 1.0));
    }

    /** The lift's own hold band must clear vanilla's 3-block safe-fall line at every boldness, so the drop is
     *  always a real, visible fall injury (lead review 12-07), never a no-op below the damage threshold. */
    @Test void theLiftAndHoverStayInTheirBandsAndClearTheSafeFallLine() {
        for (int boldness = 0; boldness <= 100; boldness += 10) {
            double height = liftHeight(boldness);
            assertTrue(height >= 3.2 && height <= 4.2, "lift " + height + " outside 3.2..4.2");
            assertTrue(height > 3.0, "lift " + height + " does not clear the 3-block safe-fall line");
        }
        for (int selfControl = 0; selfControl <= 100; selfControl += 10) {
            int ticks = hoverTicks(selfControl);
            assertTrue(ticks >= 10 && ticks <= 18, "hover " + ticks + " outside 10..18");
        }
        assertTrue(liftHeight(90) > liftHeight(25));
        assertTrue(hoverTicks(85) > hoverTicks(25));
    }

    /** The watch after a nip is the nip's own signature (user 12-08: "和普通攻击差别太小"): the nip clip's 1.6 s sway
     *  (32 ticks) plus up to 34 more ticks, longer for the patient and the warm, so the whole watch stays in 1.6..3.3 s. */
    @Test void theNipWatchStaysInItsBandAndGrowsWithPatienceAndWarmth() {
        for (int selfControl = 0; selfControl <= 100; selfControl += 10)
            for (int friendliness = 0; friendliness <= 100; friendliness += 10) {
                int extra = nipWatchExtra(selfControl, friendliness);
                assertTrue(extra >= 0 && 32 + extra <= 66, "watch extra " + extra + " outside 0..34");
            }
        assertEquals(0, nipWatchExtra(20, 20));
        assertTrue(nipWatchExtra(85, 50) > nipWatchExtra(20, 50));
        assertTrue(nipWatchExtra(50, 85) > nipWatchExtra(50, 20));
    }

    /** The nip windup lead tracks flight pace and stays within the real glide-in window (WT-27, no dead-stop hover). */
    @Test void theNipLeadDistanceTracksPaceAndStaysInBounds() {
        double slow = nipLeadDistance(.15, 6);
        double fast = nipLeadDistance(.28, 6);
        assertTrue(fast > slow, "faster swoop starts windup further out");
        assertTrue(slow >= 1.0 && slow <= 2.2);
        assertTrue(fast >= 1.0 && fast <= 2.2);
        assertEquals(1.0, nipLeadDistance(.05, 6), 1e-9);
        assertEquals(2.2, nipLeadDistance(.50, 6), 1e-9);
    }

    /** The nip comes in low (1.5..2.2 blocks over the prey's ground), always under the hunting stoop's own climb. */
    @Test void theNipEscortHeightStaysLowAndABolderHunterSkimsLower() {
        for (int boldness = 0; boldness <= 100; boldness += 10) {
            double height = nipHeight(boldness);
            assertTrue(height >= 1.5 && height <= 2.2, "nip height " + height + " outside 1.5..2.2");
        }
        assertTrue(nipHeight(90) < nipHeight(38));
    }

    @Test void budgetAndWoundedFinishKeepPlayNipsAndInterruptStopsPlayPursuit() {
        assertFalse(resetsPlayNips("budget"));
        assertFalse(resetsPlayNips("wounded_finish"));
        assertTrue(resetsPlayNips("bored"));
        assertTrue(resetsPlayNips("hunger"));
        assertTrue(resetsPlayNips("interrupted"));
        assertTrue(resetsPlayNips("stopped"));
        assertTrue(resetsPlayNips("death"));
        assertTrue(stopsOnInterrupt(true, true, false, false));
        assertTrue(stopsOnInterrupt(true, false, true, false));
        assertTrue(stopsOnInterrupt(true, false, false, true));
        assertFalse(stopsOnInterrupt(true, false, false, false));
        assertFalse(stopsOnInterrupt(false, true, true, true));
    }
}
