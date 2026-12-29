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
        assertTrue(SqueezeStruggle.bodyPitchDeg(0.1f, bold) > 0f, "bold pushes back against thumb");
        assertTrue(SqueezeStruggle.bodyPitchDeg(0.1f, timid) < 0f, "timid curls inward");
        float boldPeak = 0f, timidPeak = 0f;
        for (int i = 0; i <= 40; i++) {
            float sec = i * 0.025f;
            boldPeak = Math.max(boldPeak, Math.abs(SqueezeStruggle.appendageWaveDeg(sec, bold, 1, 2, 20f)));
            timidPeak = Math.max(timidPeak, Math.abs(SqueezeStruggle.appendageWaveDeg(sec, timid, 1, 2, 20f)));
        }
        assertTrue(boldPeak > timidPeak, "bold peak " + boldPeak + " must exceed timid peak " + timidPeak);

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
}
