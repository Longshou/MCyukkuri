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
