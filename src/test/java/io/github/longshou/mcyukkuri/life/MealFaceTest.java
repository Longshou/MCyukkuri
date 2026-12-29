package io.github.longshou.mcyukkuri.life;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MealFaceTest {
    private static MealFace.SwallowInputs base() {
        return new MealFace.SwallowInputs(false, false, false, false, false, false, false, null,
                false, true, false, false, false, false, false, false, false, false, false, 56f);
    }

    @Test void chewModeSeparatesBadSpicyAndNormal() {
        assertEquals(MealFace.ChewMode.NORMAL, MealFace.chewMode(false, false, false, false, false, Taste.Verdict.SAVOUR, 0));
        assertEquals(MealFace.ChewMode.NORMAL, MealFace.chewMode(false, false, false, false, false, Taste.Verdict.PLAIN, 0));
        assertEquals(MealFace.ChewMode.GRUDGE, MealFace.chewMode(false, false, false, false, false, Taste.Verdict.GRUMBLE, 0));
        assertEquals(MealFace.ChewMode.GRUDGE, MealFace.chewMode(false, false, false, false, true, Taste.Verdict.PLAIN, 0));
        assertEquals(MealFace.ChewMode.RELUCTANT, MealFace.chewMode(true, false, false, false, false, Taste.Verdict.PLAIN, 0));
        assertEquals(MealFace.ChewMode.RELUCTANT, MealFace.chewMode(false, true, false, false, false, Taste.Verdict.PLAIN, 0));
        assertEquals(MealFace.ChewMode.RELUCTANT, MealFace.chewMode(false, false, false, true, false, Taste.Verdict.PLAIN, 0));
        assertEquals(MealFace.ChewMode.RELUCTANT, MealFace.chewMode(false, false, false, false, false, Taste.Verdict.PLAIN, 10));
    }

    @Test void receiptCueSkipsBadSpicyGrassAndGuarded() {
        assertTrue(MealFace.sendsReceiptCue(false, false, false, false, false, Taste.Verdict.SAVOUR, false));
        assertTrue(MealFace.sendsReceiptCue(false, false, false, false, false, Taste.Verdict.PLAIN, false));
        assertFalse(MealFace.sendsReceiptCue(true, false, false, false, false, Taste.Verdict.PLAIN, false));
        assertFalse(MealFace.sendsReceiptCue(false, true, false, false, false, Taste.Verdict.PLAIN, false));
        assertFalse(MealFace.sendsReceiptCue(false, false, false, false, true, Taste.Verdict.PLAIN, false));
        assertFalse(MealFace.sendsReceiptCue(false, false, false, false, false, Taste.Verdict.SAVOUR, true));
        assertFalse(MealFace.sendsReceiptCue(false, false, false, false, false, Taste.Verdict.GRUMBLE, false));
    }

    @Test void swallowFaceFollowsTasteGiverAndHunger() {
        assertEquals("neutral", MealFace.swallow(base()));
        assertTrue(MealFace.skipsFinishHop(base()));

        var hungryPlain = new MealFace.SwallowInputs(false, false, false, false, false, false, false, null,
                false, true, false, false, false, false, false, false, false, false, false, 30f);
        assertEquals("quiet_content", MealFace.swallow(hungryPlain));
        assertFalse(MealFace.skipsFinishHop(hungryPlain));

        var sweetLiked = new MealFace.SwallowInputs(false, false, false, false, false, false, false, null,
                false, true, false, false, true, false, false, false, false, true, false, 56f);
        assertEquals("sparkle", MealFace.swallow(sweetLiked));
        assertFalse(MealFace.skipsFinishHop(sweetLiked));

        var sweetPlain = new MealFace.SwallowInputs(false, false, false, false, false, false, false, null,
                false, true, false, false, false, false, false, false, false, true, false, 56f);
        assertEquals("open_smile", MealFace.swallow(sweetPlain));
        assertFalse(MealFace.skipsFinishHop(sweetPlain));

        var spicy = new MealFace.SwallowInputs(false, true, false, false, false, false, false, null,
                false, false, false, false, false, false, false, false, false, false, false, 56f);
        assertEquals("teary_tongue", MealFace.swallow(spicy));
        assertTrue(MealFace.skipsFinishHop(spicy));

        var toxic = new MealFace.SwallowInputs(false, false, true, false, false, false, false, null,
                false, false, false, false, false, false, false, false, false, false, false, 56f);
        assertEquals("squeezed_cry_tears", MealFace.swallow(toxic));
        assertTrue(MealFace.skipsFinishHop(toxic));

        var grudging = new MealFace.SwallowInputs(false, false, false, false, false, false, true, null,
                false, true, false, false, false, false, false, false, false, false, false, 50f);
        assertEquals("bad_taste_small", MealFace.swallow(grudging));

        var guarded = new MealFace.SwallowInputs(false, false, false, false, false, false, false, null,
                false, true, true, false, false, false, false, false, false, false, false, 50f);
        assertEquals("wary_squint", MealFace.swallow(guarded));
        assertTrue(MealFace.skipsFinishHop(guarded));

        var grateful = new MealFace.SwallowInputs(false, false, false, false, false, false, false, null,
                false, true, false, false, false, false, false, false, false, false, true, 56f);
        assertEquals("closed_smile", MealFace.swallow(grateful));
        assertFalse(MealFace.skipsFinishHop(grateful));
    }

    @Test void swallowHoldMeetsReadableFloor() {
        assertTrue(LifeMeal.SWALLOW_TICKS >= 10, "swallow face must stay at least 10 ticks (0.5s): " + LifeMeal.SWALLOW_TICKS);
    }

    @Test void swallowPerformanceCadenceThrottlesRoutineGrassAndAlwaysShowsTreats() {
        var grass = new MealFace.SwallowInputs(false, false, false, false, false, false, false, null,
                false, false, false, true, false, false, false, false, false, false, false, 56f);
        assertTrue(MealFace.isRoutineGraze(grass, false, false, false));
        assertFalse(MealFace.isRoutineGraze(grass, true, false, false), "fed grass is not routine grazing");
        int played = 0;
        for (int i = 0; i < 8; i++) if (MealFace.shouldPlaySwallow(true, 1, i)) played++;
        assertEquals(2, played, "routine grass plays once per 4 bites");
        assertEquals("sad.bitter_swallow", MealFace.swallowPerformance(grass, false, false));

        var sweet = new MealFace.SwallowInputs(false, false, false, false, false, false, false, null,
                false, true, false, false, true, false, false, false, false, true, false, 56f);
        assertFalse(MealFace.isRoutineGraze(sweet, false, false, false));
        for (int i = 0; i < 4; i++) assertTrue(MealFace.shouldPlaySwallow(false, 1, i), "treats always play");
        assertEquals("joy.meal_swallow", MealFace.swallowPerformance(sweet, false, false));
        assertEquals("joy.meal_tasty", MealFace.swallowPerformance(sweet, true, false));
        assertEquals("sad.bitter_swallow", MealFace.swallowPerformance(sweet, false, true));
    }
}
