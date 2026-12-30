package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.*;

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

    @Test void theRhythmComesInUnevenBurstsAndFadesWithoutAJump() {
        var bold = new SqueezeStruggle.Motion(1f, false, true);
        var rhythm = new SqueezeStruggle.Rhythm(5);
        double now = 0;
        for (; now < 5; now += 1 / 60.0) rhythm.step(now, bold);
        int strokes = 0, pauses = 0;
        float least = 1, most = 0;
        for (long beat = 0; beat < 60; beat++) {
            float size = rhythm.size(beat, 0);
            if (size < 0.1f) pauses++; else { strokes++; least = Math.min(least, size); most = Math.max(most, size); }
        }
        assertTrue(strokes > pauses && pauses >= 8, "bursts with pauses: " + strokes + " strokes, " + pauses + " pauses");
        assertTrue(most - least > 0.2f, "strokes of uneven size");
        rhythm.step(now, bold);
        float before = rhythm.strength();
        while (rhythm.step(now += 1 / 60.0, SqueezeStruggle.Motion.NONE)) {
            assertTrue(before - rhythm.strength() < 0.13f, "strength jumps");
            before = rhythm.strength();
        }
        assertEquals(0, rhythm.strength());
        assertTrue(now < 6.5, "it comes to rest");
    }

    @Test void theWeakAndTheTimidBeatSmaller() {
        var sizes = new float[3];
        var motions = new SqueezeStruggle.Motion[]{new SqueezeStruggle.Motion(1f, false, true), new SqueezeStruggle.Motion(0.8f, true, false), new SqueezeStruggle.Motion(0.25f, false, true)};
        for (int i = 0; i < 3; i++) {
            var rhythm = new SqueezeStruggle.Rhythm(9);
            for (int t = 0; t < 200; t++) rhythm.step(t / 20.0, motions[i]);
            for (long beat = 0; beat < 120; beat++) sizes[i] += rhythm.size(beat, 0);
        }
        assertTrue(sizes[0] > 1.4f * sizes[1] && sizes[0] > 2 * sizes[2], sizes[0] + " " + sizes[1] + " " + sizes[2]);
    }
}
