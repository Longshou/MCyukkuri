package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class SqueezeStruggleTest {
    @Test void calmGentleLiftStaysStillAndSqueezeStrugglesHarder() {
        var calmLift = SqueezeStruggle.compute(new SqueezeStruggle.Inputs(
                true, false, true, false, false, false, 0.05f, 0f, 50, 50, 1f, 1f));
        assertFalse(calmLift.active(), "trusted gentle lift should not struggle");

        var scaredLift = SqueezeStruggle.compute(new SqueezeStruggle.Inputs(
                true, false, true, false, false, false, 0.65f, 0f, 50, 50, 1f, 1f));
        var squeezed = SqueezeStruggle.compute(new SqueezeStruggle.Inputs(
                true, true, true, false, false, false, 0.65f, 0.45f, 50, 50, 1f, 1f));
        assertTrue(scaredLift.active());
        assertTrue(squeezed.intensity() > scaredLift.intensity(), "squeezing must struggle harder than gentle lift");
    }

    @Test void boldThrashesAndPushesWhileTimidStiffensAndWeakensBeforeDeath() {
        var bold = SqueezeStruggle.compute(new SqueezeStruggle.Inputs(
                true, true, true, false, false, false, 0.7f, 0.5f, 80, 35, 0.9f, 0.9f));
        var timid = SqueezeStruggle.compute(new SqueezeStruggle.Inputs(
                true, true, true, false, false, false, 0.7f, 0.5f, 20, 60, 0.9f, 0.9f));
        assertTrue(bold.gritTeeth() && !bold.stiffen());
        assertTrue(timid.stiffen() && !timid.gritTeeth());
        assertTrue(bold.intensity() > timid.intensity());
        var tired = SqueezeStruggle.compute(new SqueezeStruggle.Inputs(
                true, true, true, false, false, false, 0.9f, 0.8f, 80, 35, 0.25f, 0.20f));
        var dyingSoon = SqueezeStruggle.compute(new SqueezeStruggle.Inputs(
                true, true, true, false, false, false, 0.9f, 0.8f, 80, 35, 0.09f, 0.15f));
        var dead = SqueezeStruggle.compute(new SqueezeStruggle.Inputs(
                true, true, false, false, false, false, 0.9f, 0.8f, 80, 35, 0f, 0f));
        assertTrue(tired.intensity() < bold.intensity(), "struggling must weaken as strength runs out");
        assertFalse(dyingSoon.active(), "struggling must stop before death");
        assertFalse(dead.active());
    }

    /** The bursts one body goes through in a minute. */
    private static List<SqueezeStruggle.Burst> bursts(int seed, SqueezeStruggle.Motion motion, float grown) {
        var rhythm = new SqueezeStruggle.Rhythm(seed);
        var out = new ArrayList<SqueezeStruggle.Burst>();
        for (int f = 0; f < 60 * 60; f++) {
            rhythm.step(f / 60.0, motion, grown);
            if (out.isEmpty() || out.getLast() != rhythm.burst()) out.add(rhythm.burst());
        }
        out.removeLast();
        return out;
    }
    private static final SqueezeStruggle.Motion BOLD = new SqueezeStruggle.Motion(1f, false, true), TIMID = new SqueezeStruggle.Motion(0.8f, true, false), WEAK = new SqueezeStruggle.Motion(0.3f, false, true);

    @Test void itIsStillThenStrikesAFewSeparateTimesThenHangsSpent() {
        for (int seed = 0; seed < 8; seed++) for (var b : bursts(seed, BOLD, 1)) {
            assertTrue(b.gather() >= .45f && b.gather() <= .7f, "still before the burst for " + b.gather());
            assertTrue(b.at().length >= 3 && b.at().length <= 5, b.at().length + " strikes");
            float least = 9, most = 0, small = 9, big = 0;
            for (int i = 0; i < b.at().length; i++) {
                small = Math.min(small, b.size()[i]);
                big = Math.max(big, b.size()[i]);
                if (i == 0) continue;
                float apart = b.at()[i] - b.at()[i - 1];
                least = Math.min(least, apart);
                most = Math.max(most, apart);
                assertEquals(-b.way()[i - 1], b.way()[i], "strikes go to one side and the other");
            }
            assertTrue(least >= .3f && most <= .53f, "strikes " + least + " to " + most + " apart");
            assertTrue(big == 1 && small < .9f, "strikes of one size: " + small + " to " + big);
            float rest = b.end() - b.fall() - b.settle();
            assertTrue(rest > .79f && rest <= 2.5f, "rests for " + rest);
            assertTrue(b.settle() >= .3f && b.settle() <= .5f && b.jerk() > b.fall() + b.settle() && b.jerk() + .5f * b.pace() < b.end(), "the twitch falls into the rest");
        }
    }

    @Test void theSmallAreQuickTheTimidStrikeLittleAndTheWeakRestLonger() {
        float[] strikes = new float[4], rest = new float[4], force = new float[4];
        for (int seed = 0; seed < 8; seed++) for (int k = 0; k < 4; k++) {
            var all = bursts(seed, k == 1 ? TIMID : k == 2 ? WEAK : BOLD, k == 3 ? 0 : 1);
            for (var b : all) {
                strikes[k] += b.at().length / 8f / all.size();
                rest[k] += (b.end() - b.fall() - b.settle()) / 8f / all.size();
                force[k] += b.force() / 8f / all.size();
                if (k == 3) assertTrue(b.pace() >= .5f && b.pace() <= .65f, "a baby is quick: " + b.pace());
            }
        }
        String what = java.util.Arrays.toString(strikes) + java.util.Arrays.toString(rest) + java.util.Arrays.toString(force);
        assertTrue(strikes[3] > strikes[0] + .7f && force[3] < .8f * force[0], "the small one strikes once more, smaller " + what);
        assertTrue(strikes[1] < .6f * strikes[0] && force[1] < .9f * force[0], "the timid one " + what);
        assertTrue(strikes[2] < .5f * strikes[0] && rest[2] > 1.4f * rest[0], "the weak one " + what);
        assertTrue(bursts(3, new SqueezeStruggle.Motion(.15f, false, true), 1).stream().allMatch(b -> b.at().length == 0), "with nothing left only the twitch remains");
    }

    @Test void itFadesWithoutAJump() {
        var rhythm = new SqueezeStruggle.Rhythm(5);
        double now = 0;
        for (; now < 5; now += 1 / 60.0) rhythm.step(now, BOLD, 1);
        rhythm.step(now, BOLD, 1);
        float before = rhythm.strength();
        while (rhythm.step(now += 1 / 60.0, SqueezeStruggle.Motion.NONE, 1)) {
            assertTrue(before - rhythm.strength() < 0.13f, "strength jumps");
            before = rhythm.strength();
        }
        assertEquals(0, rhythm.strength());
        assertTrue(now < 6.5, "it comes to rest");
    }
}
