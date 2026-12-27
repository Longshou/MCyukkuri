package io.github.longshou.mcyukkuri.pet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.pet.SwaddleReaction.Feeling;
import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

final class SwaddleReactionTest {
    private static final Temperament CLEVER_STOIC_WARY = new Temperament(85, 60, 25, 50, 85);
    private static final Temperament BOLD_VAIN = new Temperament(45, 25, 85, 40, 25);
    private static final Temperament AVERAGE = new Temperament(50, 50, 50, 50, 50);
    private static final Temperament SIMPLE = new Temperament(20, 60, 50, 60, 50);

    @Test void youngColdAndSimplePetsStayWarm() {
        assertEquals(Feeling.WARM, SwaddleReaction.choose(false, "frill", CLEVER_STOIC_WARY, false, true));
        assertEquals(Feeling.WARM, SwaddleReaction.choose(false, "tiger", BOLD_VAIN, false, false));
        assertEquals(Feeling.WARM, SwaddleReaction.choose(true, "frill", CLEVER_STOIC_WARY, true, false));
        assertEquals(Feeling.WARM, SwaddleReaction.choose(true, "tiger", BOLD_VAIN, true, false));
        assertEquals(Feeling.WARM, SwaddleReaction.choose(true, "frill", SIMPLE, false, false));
    }

    @Test void cleverSelfControlledOrFrillPetsFeelAshamed() {
        assertEquals(Feeling.ASHAMED, SwaddleReaction.choose(true, "knit", CLEVER_STOIC_WARY, false, false));
        assertEquals(Feeling.WARM, SwaddleReaction.choose(true, "knit", AVERAGE, false, false));
        assertEquals(Feeling.ASHAMED, SwaddleReaction.choose(true, "frill", AVERAGE, false, false));
        // Wary of owner pushes an average grown pet into ashamed.
        assertEquals(Feeling.WARM, SwaddleReaction.choose(true, "knit", AVERAGE, false, false));
        assertEquals(Feeling.ASHAMED, SwaddleReaction.choose(true, "knit", AVERAGE, false, true));
    }

    @Test void boldVainPetsFeelProud() {
        assertEquals(Feeling.PROUD, SwaddleReaction.choose(true, "knit", BOLD_VAIN, false, false));
        assertEquals(Feeling.PROUD, SwaddleReaction.choose(true, "tiger", BOLD_VAIN, false, false));
        // Bold but clever & self-controlled still feels ashamed.
        var cleverBold = new Temperament(85, 85, 85, 50, 85);
        assertEquals(Feeling.ASHAMED, SwaddleReaction.choose(true, "knit", cleverBold, false, false));
    }

    @Test void laterReactionsMatchFeelingAndLimits() {
        assertTrue(SwaddleReaction.wantsShrink(true, Feeling.ASHAMED, true, 0));
        assertFalse(SwaddleReaction.wantsShrink(true, Feeling.ASHAMED, true, 1));
        assertFalse(SwaddleReaction.wantsShrink(true, Feeling.ASHAMED, false, 0));
        assertFalse(SwaddleReaction.wantsShrink(true, Feeling.PROUD, true, 0));
        assertFalse(SwaddleReaction.wantsShrink(false, Feeling.ASHAMED, true, 0));

        assertTrue(SwaddleReaction.wantsShow(true, Feeling.PROUD, true, false));
        assertFalse(SwaddleReaction.wantsShow(true, Feeling.PROUD, true, true));
        assertFalse(SwaddleReaction.wantsShow(true, Feeling.PROUD, false, false));
        assertFalse(SwaddleReaction.wantsShow(true, Feeling.ASHAMED, true, false));
        assertFalse(SwaddleReaction.wantsShow(false, Feeling.PROUD, true, false));
    }

    @Test void chainStopsWhenStateOrShownRowChanges() {
        var ready = new SwaddleReaction.BeatState(true, true, true, true, true, false, false, false, false);
        assertTrue(ready.canPerform());
        assertTrue(SwaddleReaction.canContinue(ready, 1, 1, "shy_swaddled_look", "shy_swaddled_look"));
        // Unwrapped, re-wrapped, hurt, dying, sleeping, not calm, busy, birthing, carried, or another row replaced it.
        assertFalse(SwaddleReaction.canContinue(new SwaddleReaction.BeatState(true, false, true, true, true, false, false, false, false), 1, 1, "shy_swaddled_look", "shy_swaddled_look"));
        assertFalse(SwaddleReaction.canContinue(ready, 1, 2, "shy_swaddled_look", "shy_swaddled_look"));
        assertFalse(SwaddleReaction.canContinue(new SwaddleReaction.BeatState(true, true, true, true, true, true, false, false, false), 1, 1, "shy_swaddled_look", "shy_swaddled_look"));
        assertFalse(SwaddleReaction.canContinue(new SwaddleReaction.BeatState(true, true, true, true, true, false, true, false, false), 1, 1, "shy_swaddled_look", "shy_swaddled_look"));
        assertFalse(SwaddleReaction.canContinue(new SwaddleReaction.BeatState(true, true, false, true, true, false, false, false, false), 1, 1, "shy_swaddled_look", "shy_swaddled_look"));
        assertFalse(SwaddleReaction.canContinue(new SwaddleReaction.BeatState(true, true, true, false, true, false, false, false, false), 1, 1, "shy_swaddled_look", "shy_swaddled_look"));
        assertFalse(SwaddleReaction.canContinue(new SwaddleReaction.BeatState(true, true, true, true, false, false, false, false, false), 1, 1, "shy_swaddled_look", "shy_swaddled_look"));
        assertFalse(SwaddleReaction.canContinue(new SwaddleReaction.BeatState(true, true, true, true, true, false, false, true, false), 1, 1, "shy_swaddled_look", "shy_swaddled_look"));
        assertFalse(SwaddleReaction.canContinue(new SwaddleReaction.BeatState(true, true, true, true, true, false, false, false, true), 1, 1, "shy_swaddled_look", "shy_swaddled_look"));
        assertFalse(SwaddleReaction.canContinue(ready, 1, 1, "shy_swaddled_look", ""));
        assertFalse(SwaddleReaction.canContinue(ready, 1, 1, "shy_swaddled_look", "joy_swaddled_puff"));
    }
}
