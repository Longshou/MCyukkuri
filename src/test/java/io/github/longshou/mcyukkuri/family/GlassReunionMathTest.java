package io.github.longshou.mcyukkuri.family;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GlassReunionMathTest {
    private static double calm(double distance, int apart, int attachment, int friendliness, int selfControl) {
        return GlassReunionMath.urgency(distance, GlassReunionMath.distress(0, false, 85), apart, attachment, friendliness, selfControl);
    }

    @Test
    void calmCloseChildStaysBelowTheThreshold() {
        // arc_confess mother (att 80, fri 70, sc 70), calm child 5.15 blocks off: no pull, and none at her owner's feet either
        assertEquals(.138, calm(5.15, 0, 80, 70, 70), .01);
        assertFalse(GlassReunionMath.due(calm(5.15, 0, 80, 70, 70)));
        assertEquals(0, calm(2.0, 720, 80, 70, 70), .001);
        assertFalse(GlassReunionMath.due(calm(4.5, 740, 80, 70, 70)));
        // a composed average mother leaves a calm child 2 blocks off alone for as long as she watches
        assertFalse(GlassReunionMath.due(calm(2.0, 2400, 60, 70, 70)));
        // an attached, impulsive one comes to it after about two minutes
        assertTrue(GlassReunionMath.due(calm(2.0, 2400, 80, 70, 20)));
    }

    @Test
    void farChildPullsItsMotherAtOnce() {
        // family_search_glass (att 60, fri 65, sc 20), child 8 blocks off behind a glass wall
        assertEquals(.56, calm(8.0, 0, 60, 65, 20), .01);
        assertTrue(GlassReunionMath.due(calm(8.0, 0, 60, 65, 20)));
        // family_search_pane (att 60, fri 70, sc 70), child 7 blocks off
        assertEquals(.475, calm(7.0, 0, 60, 70, 70), .01);
        assertTrue(GlassReunionMath.due(calm(7.0, 0, 60, 70, 70)));
    }

    @Test
    void urgencyGrowsWithDistanceDistressAndTime() {
        double base = calm(5.0, 0, 60, 60, 50);
        assertTrue(calm(7.0, 0, 60, 60, 50) > base);
        assertTrue(calm(5.0, 1200, 60, 60, 50) > base);
        assertTrue(GlassReunionMath.urgency(5.0, .75, 0, 60, 60, 50) > base);
        // attached and friendly parents are pulled harder, composed ones less
        assertTrue(calm(5.0, 0, 90, 90, 50) > base);
        assertTrue(calm(5.0, 0, 20, 20, 50) < base);
        assertTrue(calm(3.0, 2400, 60, 60, 90) < calm(3.0, 2400, 60, 60, 10));
    }

    @Test
    void distressIsTheStrongestOfUneasePanicAndHunger() {
        assertEquals(0, GlassReunionMath.distress(0, false, 85), 1e-9);
        assertEquals(1, GlassReunionMath.distress(0, true, 85), 1e-9);
        assertEquals(1, GlassReunionMath.distress(90, false, 85), 1e-9);
        assertEquals(1, GlassReunionMath.distress(0, false, 10), 1e-9);
        // a child 2 blocks off with unease 56 pulls an average mother immediately
        assertTrue(GlassReunionMath.due(GlassReunionMath.urgency(2.0, GlassReunionMath.distress(56, false, 85), 0, 60, 60, 50)));
    }
}
