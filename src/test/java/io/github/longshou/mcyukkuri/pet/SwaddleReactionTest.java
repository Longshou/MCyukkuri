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
        // Wary of owner pushes a borderline grown pet into ashamed.
        var borderline = new Temperament(65, 55, 50, 50, 55);
        assertEquals(Feeling.WARM, SwaddleReaction.choose(true, "knit", borderline, false, false));
        assertEquals(Feeling.ASHAMED, SwaddleReaction.choose(true, "knit", borderline, false, true));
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

        assertTrue(SwaddleReaction.wantsShow(true, Feeling.PROUD, true));
        assertFalse(SwaddleReaction.wantsShow(true, Feeling.PROUD, false));
        assertFalse(SwaddleReaction.wantsShow(true, Feeling.ASHAMED, true));
        assertFalse(SwaddleReaction.wantsShow(false, Feeling.PROUD, true));
    }
}
