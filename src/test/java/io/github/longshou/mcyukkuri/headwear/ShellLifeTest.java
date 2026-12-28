package io.github.longshou.mcyukkuri.headwear;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class ShellLifeTest {
    @Test
    void maxLifeScalesWithSizeAndAge() {
        float baby = ShellLife.maxLife(0.35f, 0f);
        float juv = ShellLife.maxLife(0.70f, 0.5f);
        float adult = ShellLife.maxLife(1.0f, 1.0f);
        assertTrue(baby >= ShellLife.MIN_MAX);
        assertTrue(baby < juv && juv < adult, "expected baby < juv < adult: " + baby + ", " + juv + ", " + adult);
        assertEquals(ShellLife.BASE_ADULT_MAX, adult);
    }

    @Test
    void gradesAndShatteringFollowRemainingLife() {
        float max = ShellLife.BASE_ADULT_MAX; // 16
        assertEquals(0, ShellLife.grade(16f, max));
        assertEquals(0, ShellLife.grade(12.1f, max));
        assertEquals(1, ShellLife.grade(12f, max));
        assertEquals(1, ShellLife.grade(8.1f, max));
        assertEquals(2, ShellLife.grade(8f, max));
        assertEquals(2, ShellLife.grade(4.1f, max));
        assertEquals(3, ShellLife.grade(4f, max));
        assertEquals(3, ShellLife.grade(0.1f, max));
        assertEquals(ShellLife.SHATTERED, ShellLife.grade(0f, max));
        assertEquals(ShellLife.SHATTERED, ShellLife.grade(-2f, max));

        // Walk 0 -> 1 -> 2 -> 3 -> shattered with 4-damage blows.
        var h1 = ShellLife.hit(max, max, 4f);
        assertEquals(12f, h1.life());
        assertEquals(0, h1.beforeGrade());
        assertEquals(1, h1.afterGrade());
        assertFalse(h1.shattered());

        var h2 = ShellLife.hit(h1.life(), max, 4f);
        assertEquals(8f, h2.life());
        assertEquals(2, h2.afterGrade());
        assertFalse(h2.shattered());

        var h3 = ShellLife.hit(h2.life(), max, 4f);
        assertEquals(4f, h3.life());
        assertEquals(3, h3.afterGrade());
        assertFalse(h3.shattered());

        var h4 = ShellLife.hit(h3.life(), max, 4f);
        assertEquals(0f, h4.life());
        assertEquals(ShellLife.SHATTERED, h4.afterGrade());
        assertTrue(h4.shattered());

        // Non-positive or non-finite blows leave shell untouched.
        assertEquals(h3.life(), ShellLife.hit(h3.life(), max, 0f).life());
        assertEquals(h3.life(), ShellLife.hit(h3.life(), max, -5f).life());
        assertEquals(h3.life(), ShellLife.hit(h3.life(), max, Float.NaN).life());

        // Rescaling preserves grade across body sizes.
        float babyMax = ShellLife.maxLife(0.35f, 0f);
        float rescaled = ShellLife.rescale(h2.life(), max, babyMax);
        assertEquals(2, ShellLife.grade(rescaled, babyMax));
    }

    @Test
    void mendingStepsGradeByGradeAndSpeedsUpWhenWellFed() {
        float max = ShellLife.BASE_ADULT_MAX;
        assertEquals(0f, ShellLife.mendRate(10f, 2, false), "starving pauses mending");
        assertEquals(0f, ShellLife.mendRate(90f, 2, true), "broken mind pauses mending");
        float poorlyFed = ShellLife.mendRate(25f, 2, false);
        float wellFed = ShellLife.mendRate(100f, 2, false);
        float uneasy = ShellLife.mendRate(100f, 1, false);
        assertTrue(wellFed > poorlyFed * 2f, "well-fed should mend much faster than poorly fed");
        assertTrue(wellFed > uneasy, "calm should mend faster than uneasy");

        // Run mending from critical grade 3 through 2 -> 1 -> 0 strictly in order.
        float life = ShellLife.lifeForGrade(3, max);
        float progress = 0f;
        int[] expected = { 2, 1, 0 };
        int idx = 0;
        int totalTicks = 0;
        for (int t = 0; t < 100_000 && life < max; t++) {
            var r = ShellLife.tickMend(life, max, progress, wellFed);
            life = r.life();
            progress = r.progress();
            totalTicks++;
            if (r.mended()) {
                assertTrue(idx < expected.length, "unexpected extra mend step");
                assertEquals(expected[idx++], r.afterGrade());
            }
        }
        assertEquals(3, idx);
        assertEquals(max, life);
        assertTrue(totalTicks > 24_000 && totalTicks < 72_000, "full mend should take over a day: " + totalTicks);

        // Well-fed reaches grade 2 sooner than poorly fed.
        int wellTicks = ticksToNextGrade(ShellLife.lifeForGrade(3, max), max, wellFed);
        int poorTicks = ticksToNextGrade(ShellLife.lifeForGrade(3, max), max, poorlyFed);
        assertTrue(wellTicks < poorTicks, "well-fed ticks=" + wellTicks + " should be < poor=" + poorTicks);
    }

    @Test
    void soundVolumeChipsAndReactionShiftByCharacterAndForce() {
        assertTrue(ShellLife.hitVolume(6f) > ShellLife.hitVolume(1f));
        assertTrue(ShellLife.chipCount(6f) > ShellLife.chipCount(1f));
        assertTrue(ShellLife.shatterCount(1.0f) > ShellLife.shatterCount(0.4f));

        int bold = ShellLife.retractTicks(85f, 80f, 1f, 0);
        int timid = ShellLife.retractTicks(15f, 20f, 1f, 0);
        int cracked = ShellLife.retractTicks(15f, 20f, 1f, 3);
        assertTrue(timid > bold, "timid should hide longer than bold");
        assertTrue(cracked > timid, "cracked shell should keep her hidden longer");

        assertTrue(ShellLife.shakeTicks(15f, 20f, 3f) > ShellLife.shakeTicks(85f, 80f, 1f));
        assertTrue(ShellLife.shoveDamage(0.55) > ShellLife.shoveDamage(0.20));
    }

    @Test
    void shellPipelinePreservesCharacterHoldAndSuppressesWoundFace() {
        // Point 2: shell hit keeps character-shifted retract hold (never forced down to 112), never shortens a longer panic,
        // and never marks the struck beat as a wound.
        int bold = ShellLife.retractTicks(85f, 80f, 1f, 0);
        int timid = ShellLife.retractTicks(15f, 20f, 1f, 0);
        assertEquals(bold, ShellLife.shellStruckHold(true, bold, 112, 0));
        assertEquals(timid, ShellLife.shellStruckHold(true, timid, 112, 0));
        assertEquals(112, ShellLife.shellStruckHold(false, bold, 112, 0));
        assertEquals(200, ShellLife.shellStruckHold(true, bold, 112, 200));

        assertFalse(ShellLife.marksWound(true, 4f, false));
        assertFalse(ShellLife.marksWound(false, 0.5f, true));
        assertFalse(ShellLife.marksWound(false, 0f, false));
        assertTrue(ShellLife.marksWound(false, 2f, false));
    }

    @Test
    void waterborneAndForeheadFlickBypassShell() {
        // Points 4 & 6: water/floating-hat wearers and forehead flicks always bypass the shell.
        assertTrue(ShellLife.shellTakesBlow(true, false, false, true));
        assertFalse(ShellLife.shellTakesBlow(false, false, false, true));
        assertFalse(ShellLife.shellTakesBlow(true, true, false, true));
        assertFalse(ShellLife.shellTakesBlow(true, false, true, true));
        assertFalse(ShellLife.shellTakesBlow(true, false, false, false));
    }

    @Test
    void sanctionAndSumoSeparateShellHitFromBodyBiteOrRefusal() {
        // Point 5: a shell hit becomes one SHELL_PUSH (no second shove, no bite); sumo stays friendly on shell hit.
        assertEquals(ShellLife.SanctionStep.SHELL_PUSH, ShellLife.sanctionStep(true, true, 0f));
        assertEquals(ShellLife.SanctionStep.BODY_BITE, ShellLife.sanctionStep(true, false, 1f));
        assertEquals(ShellLife.SanctionStep.FALLBACK_PUSH, ShellLife.sanctionStep(false, false, 0f));
        assertEquals(ShellLife.SanctionStep.FALLBACK_PUSH, ShellLife.sanctionStep(true, false, 0f));

        assertFalse(ShellLife.sumoTriggersQuarrel(true, true, 0f));
        assertFalse(ShellLife.sumoTriggersQuarrel(true, false, 0f));
        assertFalse(ShellLife.sumoTriggersQuarrel(false, false, 1f));
        assertTrue(ShellLife.sumoTriggersQuarrel(true, false, 1f));
    }

    @Test
    void contactHazardsStayOnBodyAndExplosionsUseBlastOrigin() {
        // Point 7: directionless contact hazards do not meet the shell; explosions cast from sourcePosition even with a living causer.
        assertTrue(ShellLife.isDirectionalBlow(ShellLife.BlowKind.PROJECTILE));
        assertTrue(ShellLife.isDirectionalBlow(ShellLife.BlowKind.EXPLOSION));
        assertTrue(ShellLife.isDirectionalBlow(ShellLife.BlowKind.MELEE));
        assertTrue(ShellLife.isDirectionalBlow(ShellLife.BlowKind.IMPACT));
        assertFalse(ShellLife.isDirectionalBlow(ShellLife.BlowKind.CONTACT));
        assertFalse(ShellLife.isDirectionalBlow(ShellLife.BlowKind.OTHER));

        assertEquals(ShellLife.RayOrigin.PROJECTILE, ShellLife.pickRayOrigin(true, false, true, true));
        assertEquals(ShellLife.RayOrigin.SOURCE_POSITION, ShellLife.pickRayOrigin(false, true, true, true));
        assertEquals(ShellLife.RayOrigin.ATTACKER_EYE, ShellLife.pickRayOrigin(false, true, false, true));
        assertEquals(ShellLife.RayOrigin.ATTACKER_EYE, ShellLife.pickRayOrigin(false, false, false, true));
        assertEquals(ShellLife.RayOrigin.FALLBACK, ShellLife.pickRayOrigin(false, false, false, false));
    }

    @Test
    void arrowShellCatchReturnsFalseAndHitWindowEnforcesTenTicks() {
        // Point 2: arrows caught by the shell return false to vanilla (no fire, no tipped-arrow effects, deflect); melee stays accepted.
        assertFalse(ShellLife.hurtReturnForVanilla(true, true, true));
        assertTrue(ShellLife.hurtReturnForVanilla(true, true, false));
        assertTrue(ShellLife.hurtReturnForVanilla(true, false, true));
        assertFalse(ShellLife.hurtReturnForVanilla(false, false, true));

        // Point 3: 10-tick hit window on shell hits.
        assertTrue(ShellLife.hitReady(Long.MIN_VALUE / 2, 0L));
        assertTrue(ShellLife.hitReady(100L, 110L));
        assertFalse(ShellLife.hitReady(100L, 100L));
        assertFalse(ShellLife.hitReady(100L, 109L));
        assertTrue(ShellLife.hitReady(120L, 50L));
    }

    private static int ticksToNextGrade(float startLife, float max, float rate) {
        float progress = 0f;
        for (int t = 1; t <= 200_000; t++) {
            var r = ShellLife.tickMend(startLife, max, progress, rate);
            progress = r.progress();
            if (r.mended()) return t;
        }
        return Integer.MAX_VALUE;
    }
}
