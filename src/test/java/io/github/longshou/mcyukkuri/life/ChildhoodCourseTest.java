package io.github.longshou.mcyukkuri.life;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.family.FamilyLife.Stage;
import io.github.longshou.mcyukkuri.family.GrowthTiming;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * The course of a childhood, one metabolic cycle at a time: two parents of any character and four young live on the real daily needs, and
 * a meal comes as often as it did in game days of such families on ordinary grass (measured 2026-12-24).
 */
class ChildhoodCourseTest {
    private static final int CYCLE = 240, DAY = 100, DUSK = 54, DAWN = 97, STARVES_AFTER = 5;
    private static final float GRASS = 20, SERVING = 30;
    /** Chance per waking cycle that a parent with food to spare, near its young, brings a portion to one it is willing to feed. */
    private static final double BRINGS = .3;
    /** Chances per cycle that a parent goes out of its young's reach (its own food, a rest apart, a young left behind) and comes back. */
    private static final double LEAVES = .02, RETURNS = .04;

    private static final class Body {
        final boolean deficient, parent;
        final double friendliness, wakes;
        float nutrition = 60, health = 10;
        int empty, nourished, diedAt = -1;
        boolean away;

        Body(boolean deficient, boolean parent, double friendliness, Random random) {
            this.deficient = deficient; this.parent = parent; this.friendliness = friendliness;
            wakes = HungerDrive.wakeLevel(random.nextInt(101));
        }

        boolean alive() { return diedAt < 0; }
        boolean feedsItself(int age) { return parent || age >= GrowthTiming.ADULT_START / 4 && nourished >= GrowthTiming.ADULT_START * 3 / 16; }
        boolean asleep(int age) {
            int hour = age / CYCLE % DAY;
            return hour >= DUSK && hour < DAWN && !(feedsItself(age) && nutrition < wakes);
        }
        void eats(float portion) { if (nutrition <= 75) nutrition = Math.min(100, nutrition + portion); }

        void lives(int age, Random random) {
            var stage = parent ? Stage.ADULT : age < GrowthTiming.BABY_END ? Stage.BABY : Stage.JUVENILE;
            nutrition = Math.max(0, nutrition - HungerDrive.burn(asleep(age), HungerDrive.demand(stage, age >= GrowthTiming.SUBADULT_START, deficient)));
            if (nutrition >= 45 && health >= 6) nourished += CYCLE;
            if (nutrition > 50 && health < 10 && random.nextInt(5) < 2) { nutrition -= 4; health++; }
            empty = nutrition > 0 ? 0 : empty + 1;
            if (empty == STARVES_AFTER) { empty = 0; if (--health <= 0) diedAt = age; }
        }

        /** How often a body that eats by itself finds a tuft, by its hunger. */
        double finds() { return nutrition < 30 ? .45 : nutrition < 45 ? .2 : nutrition < 60 ? .1 : nutrition <= 75 ? .2 : 0; }
    }

    /** The four young of one wild family at the end of their childhood, the deficient one first. */
    private static List<Body> litter(double friendliness, Random random) {
        var parents = List.of(new Body(false, true, drawn(friendliness, random), random), new Body(false, true, drawn(friendliness, random), random));
        var young = new ArrayList<Body>();
        for (int i = 0; i < 4; i++) young.add(new Body(i == 0, false, 0, random));
        for (int tick = 0; tick < GrowthTiming.ADULT_START; tick += CYCLE) {
            int age = tick;
            for (var body : parents) { body.lives(age, random); if (!body.asleep(age) && random.nextDouble() < body.finds()) body.eats(GRASS); }
            for (var body : young) if (body.alive()) {
                body.lives(age, random);
                if (body.feedsItself(age) && !body.asleep(age) && random.nextDouble() < body.finds()) body.eats(GRASS);
            }
            for (var body : parents) if (random.nextDouble() < (body.away ? RETURNS : LEAVES)) body.away = !body.away;
            for (var body : parents) if (!body.away && !body.asleep(age) && body.nutrition >= 40)
                young.stream().filter(child -> child.alive() && !child.asleep(age) && child.nutrition < body.nutrition - 12)
                        .min(Comparator.comparingDouble(child -> child.nutrition)).ifPresent(child -> {
                            double willing = .2 + .008 * body.friendliness + (child.nutrition < 30 ? .1 : 0);
                            if (random.nextDouble() < BRINGS * willing) child.eats(GRASS);
                        });
        }
        return young;
    }

    /** A parent's own friendliness around the middle of its kind: the spread of the wild draw (TraitDraw). */
    private static double drawn(double middle, Random random) { return Math.clamp(middle + 15 * random.nextGaussian(), 10, 90); }

    /** Share of the young {@code from} to {@code to} (exclusive) of each litter that do not live to be adults. */
    private static double lost(double friendliness, int from, int to) {
        var random = new Random(1224);
        int lost = 0, families = 400;
        for (int i = 0; i < families; i++)
            for (var young : litter(friendliness, random).subList(from, to))
                if (!young.alive()) lost++;
        return lost / (double) (families * (to - from));
    }

    @Test void aDeficientYoungAlmostAlwaysDiesInAnOrdinaryFamilyThatRaisesItsOtherYoung() {
        double weak = lost(50, 0, 1), siblings = lost(50, 1, 4);
        assertTrue(weak > .8 && weak < 1, "deficient " + weak);
        assertTrue(siblings < .05, "its brothers and sisters " + siblings);
    }

    @Test void devotedParentsGetMoreOfThemThrough() {
        double devoted = lost(80, 0, 1), cool = lost(30, 0, 1);
        assertTrue(devoted < cool, devoted + " against " + cool);
    }

    /** The way round: a keeper who serves it at even spaces through its waking hours, the last one before it lies down. */
    @Test void aKeeperRaisesOneWithRegularServings() {
        for (int servings : new int[] {8, 9, 11}) {
            var random = new Random(servings);
            var pet = new Body(true, false, 0, random);
            for (int age = 0; age < GrowthTiming.ADULT_START && pet.alive(); age += CYCLE) {
                pet.lives(age, random);
                int hour = (age / CYCLE + DAY - DAWN) % DAY;
                if (!pet.asleep(age) && (hour + 1) % ((DAY - DAWN + DUSK) / servings) == 0) pet.eats(SERVING);
            }
            assertTrue(pet.alive(), servings + " servings a day");
            assertEquals(10, pet.health, servings + " servings a day");
        }
    }
}
