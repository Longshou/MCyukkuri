package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.mind.Sweetness.Channel;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The math of the sweetening of the filling and the acceptance numbers of the sweetness design (P1a rows C1-C9). */
class SweetnessTest {
    private static final UUID PLAYER = new UUID(1, 1), OTHER = new UUID(2, 2);
    private static final float JUVENILE = Sweetness.size(3), BABY = Sweetness.size(1);

    /** A body as MindLife drives the math: the same unease writes, the same sampler step. */
    private static final class Body {
        final Sweetness math = new Sweetness();
        float unease, sweetness;
        final float size;
        long reliefUntil;
        final java.util.List<float[]> felts = new java.util.ArrayList<>();

        Body(float unease, float size) { this.unease = unease; this.size = size; }

        float shock(long now, float magnitude, UUID actor, String bucket) {
            var felt = math.shock(now, magnitude, actor, bucket, 300);
            float before = unease;
            unease = Math.min(100, unease + felt.felt());
            float gain = math.gain(now, unease - before, unease, size);
            sweetness = Math.min(100, sweetness + gain);
            felts.add(new float[] {now, felt.felt()});
            return gain;
        }

        /** The rub: a relief that a cooldown of 200 ticks meters, and that raises hope. */
        void relief(long now, float r, UUID actor) {
            if (now < reliefUntil) return;
            reliefUntil = now + 200;
            unease = Math.max(0, unease - r);
            math.relief(now, r, actor, 0, .5f, 0);
        }

        /** The sampler: base ease -1/min, chronic sweetening from 50, the slow fade below 35. */
        void sample(long now) {
            unease = Math.clamp(unease - 100 / 1200f, 0, 100);
            if (unease >= 50) sweetness += math.note(now, (unease - 40) / 20f * 100 / 1200f * size);
            else if (unease < 35) sweetness = Math.max(0, sweetness - .2f * 100 / 1200f);
            math.sample(now, unease < 35);
        }

        float feltBetween(long from, long to) {
            float sum = 0;
            for (var f : felts) if (f[0] >= from && f[0] < to) sum += f[1];
            return sum;
        }
    }

    @Test void sizeIsTheDesignsYardstick() {
        assertEquals(1.56f, BABY, .02f);
        assertEquals(1.19f, JUVENILE, .02f);
        assertEquals(1f, Sweetness.size(6), 1e-6f);
        assertEquals(.92f, Sweetness.size(8.4f), .02f);
        assertEquals(.8f, Sweetness.size(60), 1e-6f);
    }

    /** C3. */
    @Test void aCalmBodyGainsNothingFromAShock() {
        var body = new Body(0, JUVENILE);
        assertEquals(0, body.shock(0, 8, PLAYER, "wounded"), 0);
        assertEquals(8, body.unease, 1e-4);
        var edge = new Body(Sweetness.CALM - 8, JUVENILE);
        assertEquals(0, edge.shock(0, 8, PLAYER, "wounded"), 1e-4, "unease exactly 35 after the shock still gains nothing");
        var uneasy = new Body(Sweetness.CALM, JUVENILE);
        assertTrue(uneasy.shock(0, 8, PLAYER, "wounded") > 0, "a shock that lifts it above 35 deposits");
    }

    /** C2: one act spammed every 3 s, 3 minutes. */
    @Test void aSpammedActFallsUnderTodaysRate() {
        var body = new Body(0, JUVENILE);
        for (long t = 0; t < 3600; t += 60) body.shock(t, 4, PLAYER, "wounded");
        assertEquals(4, body.felts.get(0)[1], 1e-4, "the first blow is felt in full");
        assertTrue(body.felts.get(20)[1] <= .15f * 4, "within a minute one blow is felt at 15 % or less: " + body.felts.get(20)[1]);
        for (long from = 1200; from < 3600; from += 600)
            assertTrue(body.feltBetween(from, from + 600) <= 4, "sustained felt per 30 s stays within one magnitude: " + body.feltBetween(from, from + 600));
    }

    @Test void alternatingActsBarelyTireTheMind() {
        var body = new Body(0, JUVENILE);
        String[] acts = {"wounded", "insulted", "afraid"};
        int n = 0;
        for (long t = 0; t < 3600; t += 240, n++) body.shock(t, 4, PLAYER, acts[n % 3]);
        float last = body.felts.get(body.felts.size() - 1)[1];
        assertTrue(last >= 2.4f, "after 3 minutes of varied acts a blow still lands at 60 %: " + last);
    }

    /** C4. */
    @Test void betrayalIsFeltUpToDoubleAndUsesTheHopeUp() {
        var body = new Body(0, JUVENILE);
        body.relief(0, 20, PLAYER);
        float hope = body.math.hope(0);
        assertEquals(.8f, hope, .01f, "a relief of 20 from a hand it has no closeness to lifts hope by 2 x 0.4: " + hope);
        body.shock(0, 4, PLAYER, "wounded");
        assertEquals(4 * (1 + hope), body.felts.get(0)[1], 1e-3, "the last reliever's blow is felt with contrast");
        assertEquals(0, body.math.hope(0), 0, "the hope is used up");
        body.shock(100, 4, PLAYER, "insulted");
        assertEquals(4, body.felts.get(1)[1], 1e-3, "no contrast twice");
    }

    @Test void anotherActorGetsNoContrastAndKeepsTheHope() {
        var body = new Body(0, JUVENILE);
        body.relief(0, 20, PLAYER);
        body.shock(0, 4, OTHER, "wounded");
        assertEquals(4, body.felts.get(0)[1], 1e-4);
        assertTrue(body.math.hope(0) > 0, "a stranger's blow is not the betrayal");
    }

    @Test void contrastNeverExceedsDouble() {
        var body = new Body(0, JUVENILE);
        for (int i = 0; i < 6; i++) body.relief(i * 200L, 20, PLAYER);
        body.shock(1200, 4, PLAYER, "wounded");
        assertTrue(body.felts.get(0)[1] <= 8.0001f);
    }

    @Test void hopeFadesAndAJoyStartRaisesIt() {
        var math = new Sweetness();
        math.joy(0, 1, PLAYER);
        assertEquals(.5f, math.hope(0), 1e-6f);
        assertEquals(.5f * (float) Math.exp(-1), math.hope(1200), 1e-4f);
        math.joy(1200, .25f, null);
        assertNull(math.reliever());
        assertEquals(.5f * (float) Math.exp(-1), math.hope(1200), 1e-4f, "a smaller joy does not lower it");
    }

    @Test void aCleverBodyHopesLessFromAFearedHand() {
        var naive = new Sweetness(); var clever = new Sweetness();
        naive.relief(0, 10, PLAYER, 20, 0, 40);
        clever.relief(0, 10, PLAYER, 20, 1, 40);
        assertEquals(1, naive.hope(0), 1e-6f);
        assertEquals(.4f, clever.hope(0), 1e-6f);
    }

    /** C5: the take-and-return loop, every 10 s for 3 minutes, on a body already at 50. */
    @Test void theHatLoopIsNoFarmForSweetness() {
        for (float start : new float[] {35, 50, 55}) {
            var body = new Body(start, JUVENILE);
            int shocks = 0;
            for (long t = 0; t < 3600; t++) {
                if (t % 200 == 0) { body.shock(t, 15, PLAYER, "lost_accessory"); shocks++; }
                if (t % 200 == 100) body.relief(t, 20, PLAYER);
                if (t % 100 == 0) body.sample(t);
                assertTrue(body.sweetness < 55, "no 浓甜 inside 3 minutes (start " + start + ", t " + t + "): " + body.sweetness);
            }
            assertEquals(18, shocks);
        }
    }

    /** SW-01: the same blow, spammed or alternated with a rub and a taunt, on two juveniles that start uneasy. */
    @Test void varyingTheActsSweetensMoreThanSpammingOne() {
        var spam = new Body(30, JUVENILE);
        var vary = new Body(30, JUVENILE);
        String[] acts = {"rub", "wounded", "insulted"};
        int n = 0;
        for (long t = 0; t <= 3600; t++) {
            if (t % 60 == 0) spam.shock(t, 8, PLAYER, "wounded");
            if (t % 200 == 0) {
                switch (acts[n++ % 3]) {
                    case "rub" -> vary.relief(t, 3, PLAYER);
                    case "wounded" -> vary.shock(t, 8, PLAYER, "wounded");
                    default -> vary.shock(t, 5, PLAYER, "insulted");
                }
            }
            if (t % 100 == 0) { spam.sample(t); vary.sample(t); }
        }
        assertTrue(vary.sweetness >= 20, "the varied operator reaches 甜化: " + vary.sweetness);
        assertTrue(spam.sweetness < 20, "the spam does not: " + spam.sweetness);
        assertTrue(vary.unease < 80 && spam.unease < 80, "and neither is near the edge: " + vary.unease + " " + spam.unease);
    }

    @Test void numbnessNeedsAHeavySessionAndWearsOffCalm() {
        var light = new Body(0, 1);
        for (long t = 0; t < 12000; t += 200) { light.shock(t, 4, PLAYER, "wounded"); light.sample(t); }
        assertEquals(0, light.math.numbness(), 1e-6f, "a blow every 10 s never numbs");
        var heavy = new Body(0, 1);
        String[] acts = {"a", "b", "c", "d", "e", "f"};
        for (long t = 0; t < 12000; t += 100) { heavy.shock(t, 10, PLAYER, acts[(int) (t / 100) % 6]); heavy.sample(t); }
        float numb = heavy.math.numbness();
        assertTrue(numb > .3f, "twenty felt per minute and more numbs: " + numb);
        float felt = heavy.felts.get(heavy.felts.size() - 1)[1];
        assertTrue(felt < 10 * (1 - .6f * numb) + 1e-3, "numbness cuts what is felt");
        heavy.unease = 0;
        for (long t = 12000; t < 12000 + 24000; t += 100) heavy.sample(t);
        assertEquals(numb - .1f, heavy.math.numbness(), .02f, "a calm game day takes 0.1 off");
    }

    /** C6. */
    @Test void mealsDiluteByTheNutritionTheyGrant() {
        float adult = 60;
        int meals = 0;
        while (adult > 30) { adult = Sweetness.diluted(adult, 20, 6); meals++; }
        assertTrue(meals >= 4 && meals <= 6, "an adult halves in 4-6 apples: " + meals);
        float baby = 60;
        int babyMeals = 0;
        while (baby > 30) { baby = Sweetness.diluted(baby, 20, 1); babyMeals++; }
        assertTrue(babyMeals >= 2 && babyMeals <= 3, "a baby in 2-3 meals: " + babyMeals);
        assertEquals(60, Sweetness.diluted(60, 0, 6), 0, "no nutrition, no dilution");
        float candy = Sweetness.diluted(100, 6, 6), pudding = Sweetness.diluted(100, 15, 6);
        assertTrue(candy > 94 && candy < 97 && pudding > 88 && pudding < 92, "a sweet dilutes a little: candy " + candy + " pudding " + pudding);
        assertEquals(60 * .6f, Sweetness.diluted(60, 1000, 1), 1e-4f, "never more than 40 % per meal");
    }

    /** C9. */
    @Test void hopeAndNumbnessSurviveASaveButNotTheRest() {
        var math = new Sweetness();
        math.relief(0, 20, PLAYER, 20, 0, 0);
        math.shock(0, 4, OTHER, "wounded", 300);
        var saved = math.saved(0);
        var loaded = new Sweetness();
        loaded.restore(saved);
        assertEquals(saved.hope(), loaded.hope(500), 1e-6f, "a loaded body hopes from the moment it is asked");
        assertEquals(PLAYER, loaded.reliever());
        var fresh = loaded.shock(500, 4, OTHER, "wounded", 300);
        assertEquals(4, fresh.felt(), 1e-4, "habituation and fatigue are not saved: the bucket is fresh");
        assertEquals(0, loaded.recentGain(500), 0, "and the income window starts empty");
    }

    /** C7's math side: a pulse is metered by its own bucket; the channels that need an awake perceiver are the word and sight ones. */
    @Test void onlyWordsAndSightsNeedAnAwakePerceiver() {
        assertFalse(Channel.PAIN.needsAwake());
        assertFalse(Channel.TERROR.needsAwake());
        assertFalse(Channel.LOSS.needsAwake());
        assertTrue(Channel.HUMILIATION.needsAwake());
        assertTrue(Channel.WITNESS.needsAwake());
        assertTrue(Channel.DREAD.needsAwake());
    }

    @Test void incomeCapsAnyFarmInAMinute() {
        var body = new Body(80, BABY);
        String[] buckets = {"a", "b", "c", "d", "e", "f", "g", "h"};
        for (long t = 0; t < 1200; t += 20) body.shock(t, 12, PLAYER, buckets[(int) (t / 20) % 8]);
        assertTrue(body.sweetness <= Sweetness.INCOME_LIMIT + 1e-3f, "the minute's income stops the deposits: " + body.sweetness);
        assertTrue(body.sweetness > Sweetness.INCOME_LIMIT - 1, "and a hard farm does reach it: " + body.sweetness);
    }

    @Test void aShockAfterTheBucketRecoversIsFeltAgain() {
        var math = new Sweetness();
        math.shock(0, 4, PLAYER, "wounded", 300);
        var later = math.shock(6000, 4, PLAYER, "wounded", 300);
        assertEquals(4, later.felt(), .1f);
    }
}
