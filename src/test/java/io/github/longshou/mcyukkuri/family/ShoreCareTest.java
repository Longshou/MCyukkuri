package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.motor.geom.Gait;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** PD-08: a parent's own numbers decide whether it tends the young it landed and how it walks to its food. */
class ShoreCareTest {
    @Test void attachedOrFriendlyParentsTendAndColdOnesOnlyGlance() {
        var attached = ShoreCare.decide(60, 70, 35);
        assertEquals(ShoreCare.Disposition.TEND, attached.disposition());
        assertEquals("attached", attached.reason());

        var friendly = ShoreCare.decide(20, 55, 35);
        assertEquals(ShoreCare.Disposition.TEND, friendly.disposition());
        assertEquals("friendly", friendly.reason());

        var cold = ShoreCare.decide(20, 20, 35);
        assertEquals(ShoreCare.Disposition.HURRY, cold.disposition());
        assertEquals("detached", cold.reason());

        // The boundaries are the stated lines, not rounded feelings.
        assertEquals(ShoreCare.Disposition.TEND, ShoreCare.decide(35, 0, 35).disposition());
        assertEquals(ShoreCare.Disposition.TEND, ShoreCare.decide(0, 50, 35).disposition());
        assertEquals(ShoreCare.Disposition.HURRY, ShoreCare.decide(34, 49, 35).disposition());
    }

    @Test void hungerOverrulesEvenAWarmParent() {
        var starving = ShoreCare.decide(90, 90, ShoreCare.STARVING - 1);
        assertEquals(ShoreCare.Disposition.HURRY, starving.disposition());
        assertEquals("starving", starving.reason());
        // At the line itself the meal can still wait.
        assertEquals(ShoreCare.Disposition.TEND, ShoreCare.decide(90, 90, ShoreCare.STARVING).disposition());
    }

    @Test void tendingParentWalksAtTheChildsPaceAndHurryingOneRuns() {
        double babyWalk = .03;
        var tending = ShoreCare.decide(60, 70, 35);
        var hurrying = ShoreCare.decide(20, 20, 35);
        double tended = ShoreCare.request(tending, babyWalk, false);
        double lagged = ShoreCare.request(tending, babyWalk, true);
        double hurried = ShoreCare.request(hurrying, babyWalk, false);

        assertTrue(!Gait.isRunning(false, true, tended, false), "a tending parent must not take the running gait");
        assertTrue(lagged < tended, "a trailing child eases the walk further");
        assertTrue(lagged > 0, "the walk still goes on");
        assertEquals(ShoreCare.HURRY_REQUEST, hurried, 1e-9);
        assertTrue(ShoreCare.request(tending, .10, false) > tended, "a faster child lets the parent walk faster");
    }
}
