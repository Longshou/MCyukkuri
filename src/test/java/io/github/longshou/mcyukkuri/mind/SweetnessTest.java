package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.mind.Sweetness.Channel;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The math behind the sweetening of the filling: the distress gain, the comfort fall, the breaking point, and the shocks that only move unease. */
class SweetnessTest {
    private static final UUID PLAYER = new UUID(1, 1), OTHER = new UUID(2, 2);
    private static final float JUVENILE = Sweetness.size(3), BABY = Sweetness.size(1), ADULT = Sweetness.size(6);

    /** A body as MindLife drives the shock math: the same unease writes, the same sampler step. */
    private static final class Body {
        final Sweetness math = new Sweetness();
        float unease;
        long reliefUntil;
        final java.util.List<float[]> felts = new java.util.ArrayList<>();

        Body(float unease) { this.unease = unease; }

        void shock(long now, float magnitude, UUID actor, String bucket) {
            var felt = math.shock(now, magnitude, actor, bucket, 300);
            unease = Math.min(100, unease + felt.felt());
            felts.add(new float[] {now, felt.felt()});
        }

        /** The rub: a relief that a cooldown of 200 ticks meters, and that raises hope. */
        void relief(long now, float r, UUID actor) {
            if (now < reliefUntil) return;
            reliefUntil = now + 200;
            unease = Math.max(0, unease - r);
            math.relief(now, r, actor, 0, .5f, 0);
        }

        /** The sampler: base ease -1/min. */
        void sample(long now) {
            unease = Math.clamp(unease - 100 / 1200f, 0, 100);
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
        assertEquals(1f, ADULT, 1e-6f);
        assertEquals(.92f, Sweetness.size(8.4f), .02f);
        assertEquals(.8f, Sweetness.size(60), 1e-6f);
    }

    // ---- the one way up ---------------------------------------------------------------------------------------------------------------------

    @Test void distressSweetensFromOneToEightTimesSize() {
        float b = Sweetness.breakpoint(70);
        assertEquals(1 * ADULT, Sweetness.gainPerMinute(60, b, ADULT), 1e-6f, "just inside distress: 1 a minute for the adult");
        assertEquals(8 * ADULT, Sweetness.gainPerMinute(b, b, ADULT), 1e-5f, "at its breaking point: 8");
        assertEquals(8 * ADULT, Sweetness.gainPerMinute(100, b, ADULT), 1e-5f, "past it (sedated at the top) no faster");
        assertEquals(8 * JUVENILE, Sweetness.gainPerMinute(b, b, JUVENILE), 1e-5f, "a juvenile 8 x its size");
        float half = Sweetness.gainPerMinute(60 + (b - 60) / 2, b, ADULT);
        assertEquals(1 + 7 * (float) Math.pow(.5, 1.5), half, 1e-5f, "halfway the t^1.5 curve gives about 3.5: " + half);
    }

    @Test void theBabyIsCappedAtTen() {
        float b = Sweetness.breakpoint(50);
        assertEquals(Sweetness.GAIN_CAP, Sweetness.gainPerMinute(b, b, BABY), 0, "8 x 1.56 is held at 10");
        assertEquals(1 * BABY, Sweetness.gainPerMinute(60, b, BABY), 1e-6f, "the baby's start is not capped");
    }

    @Test void nothingSweetensBelowDistress() {
        float b = Sweetness.breakpoint(50);
        for (float u : new float[] {0, 35, 59.99f}) assertEquals(0, Sweetness.gainPerMinute(u, b, BABY), 0, "unease " + u);
        assertEquals(0, Sweetness.gainPerMinute(b, b, 0), 0, "a predator (size 0) never sweetens");
    }

    @Test void theBreakingPointRisesWithSelfControl() {
        assertEquals(88, Sweetness.breakpoint(0), 1e-6f);
        assertEquals(96, Sweetness.breakpoint(100), 1e-6f);
        float last = 0;
        for (int sc = 0; sc <= 100; sc += 10) {
            float b = Sweetness.breakpoint(sc);
            assertTrue(b >= 88 && b <= 96 && b > last, "self-control " + sc + ": " + b);
            last = b;
        }
    }

    // ---- the one way down ---------------------------------------------------------------------------------------------------------------------

    @Test void theFallIsKPerPointOfRelief() {
        assertEquals(Sweetness.FALL, Sweetness.fall(1), 0);
        assertEquals(20 * Sweetness.FALL, Sweetness.fall(20), 1e-5f, "a returned accessory (-20) takes 7");
        assertEquals(0, Sweetness.fall(0), 0);
        assertTrue(Sweetness.FALL >= .3f && Sweetness.FALL <= .4f, "K stays inside the design's 0.3-0.4");
    }

    // ---- shocks move unease only ---------------------------------------------------------------------------------------------------------

    /** C2: one act spammed every 3 s, 3 minutes: weakens gradually (~68% on act 2, 3-4x over 6 acts) and settles at the 18% floor. */
    @Test void aSpammedActFallsUnderTodaysRate() {
        var body = new Body(0);
        for (long t = 0; t < 3600; t += 60) body.shock(t, 4, PLAYER, "wounded");
        assertEquals(4, body.felts.get(0)[1], 1e-4, "the first blow is felt in full");
        float second = body.felts.get(1)[1];
        assertTrue(second >= .60f * 4 && second <= .75f * 4, "second quick blow keeps 60-75%: " + second);
        float firstSix = 0;
        for (int i = 0; i < 6; i++) firstSix += body.felts.get(i)[1];
        assertTrue(firstSix >= 3 * 4 && firstSix <= 4 * 4, "6 quick blows total 3-4x the first: " + firstSix);
        assertTrue(body.felts.get(20)[1] <= .20f * 4, "within a minute one blow slides to the ~18% floor: " + body.felts.get(20)[1]);
        for (long from = 1200; from < 3600; from += 600)
            assertTrue(body.feltBetween(from, from + 600) <= 2 * 4, "sustained felt per 30 s stays within two magnitudes (10 hits at 18% floor): " + body.feltBetween(from, from + 600));
    }

    @Test void alternatingActsBarelyTireTheMind() {
        var body = new Body(0);
        String[] acts = {"wounded", "insulted", "afraid"};
        int n = 0;
        for (long t = 0; t < 3600; t += 240, n++) body.shock(t, 4, PLAYER, acts[n % 3]);
        float last = body.felts.get(body.felts.size() - 1)[1];
        assertTrue(last >= 2.4f, "after 3 minutes of varied acts a blow still lands at 60 %: " + last);
    }

    /** C4. */
    @Test void betrayalIsFeltUpToDoubleAndUsesTheHopeUp() {
        var body = new Body(0);
        body.relief(0, 20, PLAYER);
        float hope = body.math.hope(0);
        assertEquals(.8f, hope, .01f, "a relief of 20 from a hand it has no closeness to lifts hope by 2 x 0.4: " + hope);
        var felt = body.math.shock(0, 4, PLAYER, "wounded", 300);
        assertEquals(4 * (1 + hope), felt.felt(), 1e-3, "the last reliever's blow is felt with contrast");
        assertEquals(hope, felt.hope(), 1e-6f, "and reports the hope it used (the betrayal cue reads it)");
        assertEquals(0, body.math.hope(0), 0, "the hope is used up");
        body.shock(100, 4, PLAYER, "insulted");
        assertEquals(4, body.felts.get(0)[1], 1e-3, "no contrast twice");
    }

    @Test void anotherActorGetsNoContrastAndKeepsTheHope() {
        var body = new Body(0);
        body.relief(0, 20, PLAYER);
        body.shock(0, 4, OTHER, "wounded");
        assertEquals(4, body.felts.get(0)[1], 1e-4);
        assertTrue(body.math.hope(0) > 0, "a stranger's blow is not the betrayal");
    }

    @Test void contrastNeverExceedsDouble() {
        var body = new Body(0);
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

    @Test void numbnessNeedsAHeavySessionAndWearsOffCalm() {
        var light = new Body(0);
        for (long t = 0; t < 12000; t += 200) { light.shock(t, 4, PLAYER, "wounded"); light.sample(t); }
        assertEquals(0, light.math.numbness(), 1e-6f, "a blow every 10 s never numbs");
        var heavy = new Body(0);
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

    @Test void aShockAfterTheBucketRecoversIsFeltAgain() {
        var math = new Sweetness();
        math.shock(0, 4, PLAYER, "wounded", 300);
        var later = math.shock(6000, 4, PLAYER, "wounded", 300);
        assertEquals(4, later.felt(), .1f);
    }

    // ---- predator meal relish (wp-pred-relish, user ruling 12-02: 甜的更喜欢吃, never more nutrition) -----------------------------------------

    @Test void relishRisesFromPlainToPeakSweetAndNeverBelowOrAboveIt() {
        assertEquals(Sweetness.RELISH_BASE, Sweetness.relish(0), 1e-6f, "an unteased bite is the plain relief");
        assertEquals(Sweetness.RELISH_BASE, Sweetness.relish(-40), 1e-6f, "never less than plain however the input is clamped");
        assertEquals(Sweetness.RELISH_BASE + Sweetness.RELISH_RISE, Sweetness.relish(55), 1e-6f, "peak-sweet is the full rise");
        assertEquals(Sweetness.RELISH_BASE + Sweetness.RELISH_RISE, Sweetness.relish(100), 1e-6f, "never more than peak-sweet past the span");
        float mid = Sweetness.relish(Sweetness.RELISH_SPAN / 2);
        assertTrue(mid > Sweetness.RELISH_BASE && mid < Sweetness.RELISH_BASE + Sweetness.RELISH_RISE, "a middling sweetness sits strictly between plain and peak");
    }

    @Test void relishIsMonotoneInSweetness() {
        float low = Sweetness.relish(10), high = Sweetness.relish(40);
        assertTrue(high > low, "a sweeter bite is never a smaller relief");
    }

    @Test void moodRelishMatchesFineToTreatBand() {
        assertEquals(.2f, Sweetness.moodRelish(0), 1e-6f);
        assertEquals(.2f, Sweetness.moodRelish(-10), 1e-6f);
        assertEquals(.4f, Sweetness.moodRelish(Sweetness.RELISH_SPAN), 1e-6f);
        assertEquals(.4f, Sweetness.moodRelish(100), 1e-6f);
        float mid = Sweetness.moodRelish(Sweetness.RELISH_SPAN / 2);
        assertTrue(mid > .2f && mid < .4f, "mid moodRelish " + mid);
    }
}
