package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.DriveMath;
import io.github.longshou.mcyukkuri.intent.Tier;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NeedDesireTest {
    @Test
    void everyDesireStaysOnTheChoosersScale() {
        for (float meter = -10; meter <= 110; meter += 5) {
            for (double value : new double[] {NeedDesire.meal(meter), NeedDesire.drink(meter, true), NeedDesire.drink(meter, false),
                    NeedDesire.relief(meter), NeedDesire.rest(meter, true), NeedDesire.rest(meter, false), NeedDesire.nap(meter),
                    NeedDesire.errand(meter)}) {
                assertTrue(value >= 0 && value <= 100, "desire " + value + " at " + meter);
            }
        }
    }

    @Test
    void hungerGrowsAsNutritionFalls() {
        assertTrue(NeedDesire.meal(10) > NeedDesire.meal(30));
        assertTrue(NeedDesire.meal(30) > NeedDesire.meal(70));
        assertEquals(100, NeedDesire.meal(0), 1e-9);
    }

    @Test
    void aStarvingBodyOutweighsAMildThirstAndAFullBowelOutweighsASnack() {
        assertTrue(NeedDesire.meal(5) > NeedDesire.drink(45, true));
        assertTrue(NeedDesire.relief(95) > NeedDesire.meal(70));
        assertTrue(NeedDesire.relief(50) < NeedDesire.meal(30));
    }

    @Test
    void aBodyThatCannotSleepAsItIsWarmsBeforeItIsOnlyUncomfortable() {
        assertTrue(NeedDesire.warmth(true) > NeedDesire.warmth(false));
    }

    @Test
    void restComesFromTirednessOrFromItsOwnTime() {
        assertTrue(NeedDesire.rest(10, false) > NeedDesire.rest(35, false));
        assertEquals(48, NeedDesire.rest(90, true), 1e-9);
        assertEquals(25, NeedDesire.rest(90, false), 1e-9);
    }

    /** No errand for food is ever stronger than the food it sees, so a body on its way to the food does not go back to the errand. */
    @Test
    void foodInSightOutweighsEveryErrandForFood() {
        for (float n = 0; n <= 60; n += 1)
            for (double errand : new double[] {NeedDesire.garbageErrand(n, 0), NeedDesire.stallErrand(n, 1, 0), NeedDesire.raidErrand(n, 1, 1),
                    NeedDesire.cropErrand(n, 1), NeedDesire.begErrand(n, 1, 1), NeedDesire.graze(n, true, true)})
                assertTrue(NeedDesire.meal(n) > errand, "nutrition " + n);
    }

    /** Which held wants an apple in sight ends, by hunger and by the way aside in blocks (reach 16). */
    private static boolean leavesFor(float nutrition, double blocks, double held, Commitment commitment) {
        return DriveMath.verdict(Tier.ORDINARY, NeedDesire.meal(nutrition), blocks / 16, Tier.ORDINARY, held, commitment) == DriveMath.Verdict.SWITCH;
    }

    @Test
    void hungerDecidesHowFarABodyLeavesItsWayForFoodInSight() {
        // A young walking home (42, soft): a little hungry it finishes the walk unless the food lies beside its way.
        assertTrue(leavesFor(65, 2, 42, Commitment.SOFT));
        assertFalse(leavesFor(65, 6, 42, Commitment.SOFT));
        assertTrue(leavesFor(45, 8, 42, Commitment.SOFT));
        assertTrue(leavesFor(20, 15, 42, Commitment.SOFT));
        // A greeting under way between two (72 and more, by friendliness): the mildly hungry one finishes it, the starving one does not.
        assertFalse(leavesFor(50, 2, 80, Commitment.NONE));
        assertTrue(leavesFor(20, 2, 80, Commitment.NONE));
        // An idle walk or a greeting nobody has answered yet holds no hungry body.
        assertTrue(leavesFor(70, 10, 18, Commitment.NONE));
        // A child in danger or a birth (95 and more) holds even a starving one.
        assertFalse(leavesFor(5, 2, 95, Commitment.SOFT));
    }

    @Test
    void aBodyNearItsLimitDoesNotLeaveTheWayToTheToiletForAnApple() {
        for (float pressure = 90; pressure <= 100; pressure++) {
            double walk = NeedDesire.relief(pressure);
            for (float n = 15; n < LifeMeal.FULL; n++) assertFalse(leavesFor(n, 1, walk, Commitment.SOFT), "pressure " + pressure + " nutrition " + n);
            // A starving one takes only what lies beside its way.
            assertFalse(leavesFor(0, 3, walk, Commitment.SOFT), "pressure " + pressure);
        }
        // An urge that can wait lets the food come first.
        assertTrue(leavesFor(30, 6, NeedDesire.relief(45), Commitment.SOFT));
    }

    /** What a body turns to on its way between its bed (at 0) and a full bowl: a block per evaluation, a portion gives 10, hunger and tiredness grow. */
    private static List<String> evening(float nutrition, float energy, double here, double bowl) {
        var offers = new ArrayList<Desire>();
        var chooser = new Chooser<List<Desire>>(body -> List.copyOf(body), d -> 1, body -> Commitment.SOFT, body -> true, body -> false, null);
        chooser.bind(List.of(offers));
        var turns = new ArrayList<String>();
        for (int step = 0; step < 200; step++) {
            offers.clear();
            offers.add(Desire.offer("life", "rest", null, NeedDesire.rest(energy, true), 0, Tier.ORDINARY, () -> "", () -> ""));
            if (nutrition < LifeMeal.FULL) offers.add(Desire.offer("life", "meal", null, NeedDesire.meal(nutrition), 0, Tier.ORDINARY, () -> "", () -> "")
                    .aside(Math.min(1, Math.abs(bowl - here) / 16)));
            long now = step * 10L;
            if (chooser.held() != null && chooser.shouldRelease(offers, now, 0, false) != null) chooser.released(offers);
            if (chooser.held() == null && chooser.selected(offers, now, 0)) chooser.commit(offers, chooser.nextToStart(offers, now, 0));
            var doing = chooser.held().key().intentId();
            if (turns.isEmpty() || !turns.getLast().equals(doing)) turns.add(doing);
            double to = doing.equals("meal") ? bowl : 0;
            here += Math.clamp(to - here, -1, 1);
            nutrition -= .1f;
            energy -= .1f;
            if (here != to) continue;
            if (doing.equals("rest")) return turns;
            nutrition += 10;
            chooser.released(offers);
        }
        return turns;
    }

    @Test
    void aTiredBodyDoesNotWanderBetweenBedAndBowl() {
        for (float nutrition = 5; nutrition < 100; nutrition += 5)
            for (float energy = 0; energy <= 80; energy += 5)
                for (double bowl : new double[] {2, 6, 12})
                    for (double start : new double[] {0.5, .5 * bowl, bowl}) {
                        var turns = evening(nutrition, energy, start, bowl);
                        assertEquals("rest", turns.getLast(), turns + " nutrition " + nutrition + " energy " + energy);
                        assertTrue(turns.stream().filter("meal"::equals).count() <= 1, turns + " nutrition " + nutrition + " energy " + energy);
                    }
    }

    @Test
    void foodErrandsAndLeisureScaleByStateAndTraits() {
        assertTrue(NeedDesire.stallErrand(15, 1, 0) > NeedDesire.stallErrand(15, 0, 1));
        assertTrue(NeedDesire.raidErrand(15, 1, 1) > NeedDesire.raidErrand(15, 0, 0));
        assertTrue(NeedDesire.garbageErrand(5, 0) > NeedDesire.garbageErrand(25, 100));
        assertTrue(NeedDesire.begErrand(15, 1, 1) > NeedDesire.begErrand(15, 0, 0));
        assertTrue(NeedDesire.cropErrand(15, 1) > NeedDesire.cropErrand(15, 0));
        assertTrue(NeedDesire.graze(15, true, false) > NeedDesire.graze(15, false, false));
        assertTrue(NeedDesire.graze(15, false, false) > NeedDesire.graze(60, false, false));
        assertTrue(NeedDesire.graze(38, false, false, 48) > NeedDesire.graze(38, false, false, 32));
        assertTrue(NeedDesire.graze(29.5f, false, false, 60) > NeedDesire.graze(30, false, false, 60),
                "searching desire must not drop when crossing URGENT");
        assertTrue(NeedDesire.graze(0, false, false, 60) < 56, "blind grass search must stay below starving carrion");
        for (float n = 0; n < HungerDrive.URGENT; n += 5) {
            assertTrue(NeedDesire.meal(n) > NeedDesire.graze(n, true, true), "meal must beat graze at n=" + n);
            assertTrue(NeedDesire.garbageErrand(n, 50) >= NeedDesire.graze(n, true, true, 65) * 1.15 + 5, "bin must beat graze at n=" + n);
            assertTrue(NeedDesire.stallErrand(n, 0.5, 0.5) >= NeedDesire.graze(n, true, true, 65) * 1.15 + 5, "stall must beat graze at n=" + n);
        }
        assertTrue(NeedDesire.bedClaim(20, true) > NeedDesire.bedClaim(90, false));
        assertTrue(NeedDesire.homeOccupy(80, 95, false, false) > NeedDesire.bedClaim(95, false) * 1.15 + 5);
        assertTrue(NeedDesire.homeOccupy(38, 95, false, false) < 41);
        assertTrue(NeedDesire.homeOccupy(60, 20, true, false) > NeedDesire.homeOccupy(60, 95, false, true));
        assertTrue(NeedDesire.seeOff(0.85, 0.5, 0.85) > 80);
        assertTrue(NeedDesire.seeOff(0.85, 0.5, 0.85) > NeedDesire.seeOff(0.2, 0.3, 0.2));
        assertTrue(NeedDesire.outingRest(20) > NeedDesire.outingRest(80));
        assertTrue(NeedDesire.sweetTempt(0, 100) > NeedDesire.sweetTempt(1, 0));
        for (double v : new double[] {
                NeedDesire.stallErrand(0, 1, 0), NeedDesire.raidErrand(0, 1, 1),
                NeedDesire.garbageErrand(0, 0), NeedDesire.begErrand(0, 1, 1),
                NeedDesire.cropErrand(0, 1), NeedDesire.graze(0, true, true),
                NeedDesire.bedClaim(0, true), NeedDesire.outingRest(0),
                NeedDesire.sweetTempt(0, 100)
        }) {
            assertTrue(v >= 0 && v <= 100, "desire out of range: " + v);
        }
    }

    @Test
    void coupleWantingYoungLinesBareNestAboveCourtship() {
        assertEquals(26.0, NeedDesire.nestLineWant(26.0, false, 80f, 0), 1e-6);
        assertEquals(26.0, NeedDesire.nestLineWant(26.0, true, 80f, 2), 1e-6);
        double lowPentUp = NeedDesire.nestLineWant(26.0, true, 40f, 0);
        double highPentUp = NeedDesire.nestLineWant(26.0, true, 90f, 1);
        assertTrue(lowPentUp > 45.0 && lowPentUp < highPentUp && highPentUp <= 68.0);
    }

    @Test
    void rainExposureWetnessAndMoldWeighAgainstRepeatedStoreTrips() {
        double dry = NeedDesire.homeMealWant(26.0, 20f, false, 80f, 2);
        double wet = NeedDesire.homeMealWant(26.0, 20f, true, 80f, 0);
        double moldy = NeedDesire.homeMealWant(26.0, 20f, true, 80f, 3);
        double starving = NeedDesire.homeMealWant(26.0, 4f, true, 100f, 4);
        assertTrue(dry > wet && wet > moldy);
        assertTrue(starving >= 55.0, "starving keeps a one-trip dash floor in rain");
    }
}
