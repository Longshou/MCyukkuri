package io.github.longshou.mcyukkuri.motor.geom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Body push shares, turn, and body lift. */
class EffortTest {
    @Test void paneResistanceNeedsFiniteStrokesAndStrengthHelps() {
        assertEquals(0, Effort.bash(.1, -1));
        assertEquals(0, Effort.bash(0, .3));
        assertEquals(1, Effort.bash(.1, 0));
        assertTrue(Effort.bash(.15, .3) > Effort.bash(.08, .3));
        double progress=0;
        int strokes=0;
        while (progress<1 && strokes<100) { progress+=Effort.bash(.08,.3); strokes++; }
        assertEquals(4,strokes);
        assertEquals(0,Effort.bashChance(0,.1,.3));
        assertEquals(0,Effort.bashChance(50,.1,.3));
        assertEquals(1,Effort.bashChance(100,.1,.3));
        assertTrue(Effort.bashChance(75,.1,.3) > Effort.bashChance(75,.02,.3));
    }
    @Test void theLighterOneMovesMore() {
        assertEquals(.75, Effort.share(.3, .1), 1e-12);
        assertEquals(.25, Effort.share(.1, .3), 1e-12);
        assertEquals(0, Effort.share(0, 0), 1e-12);
    }

    @Test void turnsTheShortWayAndNoFasterThanTheRate() {
        assertEquals(10, Effort.turn(0, 10, 12), 1e-9);
        assertEquals(12, Effort.turn(0, 90, 12), 1e-9);
        assertEquals(-12, Effort.turn(0, -90, 12), 1e-9);
        assertEquals(-10, Effort.turn(175, 165, 12), 1e-9);
        assertEquals(10, Effort.turn(175, -175, 12), 1e-9, "across ±180 the short way");
        assertEquals(0, Effort.turn(30, 30, 12), 1e-9);
    }

    /** The tick-by-tick steps of a body turning from 0 to {@code heading}. */
    private static double[] swung(double heading, int ticks) {
        double[] steps = new double[ticks];
        double yaw = 0, spin = 0;
        for (int i = 0; i < ticks; i++) yaw += steps[i] = spin = Effort.swing(yaw, heading, 12, spin);
        return steps;
    }

    @Test void aTurnGathersSwingAndLosesItInTimeToEndOnTheHeading() {
        for (double heading : new double[]{1, 5, 30, 90, 179, -45}) {
            double yaw = 0, last = 0;
            for (double step : swung(heading, 25)) {
                assertTrue(Math.abs(step - last) <= 3 + 1e-9, "no jerk toward " + heading);
                yaw += step;
                assertTrue(Math.abs(yaw) <= Math.abs(heading) + .5, "past " + heading + ": " + yaw);
                last = step;
            }
            assertEquals(heading, yaw, 1e-6);
        }
        assertEquals(12, java.util.Arrays.stream(swung(120, 25)).max().getAsDouble(), 1e-9, "the full rate in between");
        assertEquals(0, Effort.swing(0, 90, 0, 0), 1e-9, "a body that cannot turn");
    }


    /** Why a turn an action planned leaves no swing (Motor.face): one it left would carry the body past the mark it was turned to. */
    @Test void onlyLeftoverSwingCarriesABodyOffItsHeading() {
        assertEquals(0, Effort.swing(180, 180, 12, 0), 1e-9);
        assertTrue(Effort.swing(180, 180, 12, 9) > 3, "past the mark by more than counts as facing it");
    }

    @Test void aTurnUnderWayGoesOnRoundWhenTheTargetSlipsPastBehind() {
        double yaw = 0, spin = 0;
        for (int tick = 0; tick < 40; tick++) {
            yaw += spin = Effort.swing(yaw, tick < 5 ? 175 : -175, 12, spin);
            assertTrue(spin > -1, "turned back at " + yaw);
        }
        assertEquals(185, yaw, 1e-6);
    }

    @Test void aBodyFloatsNeutralNearHalfUnder() {
        assertEquals(.005, Buoyancy.bodyLift(.56, 0), 1e-12, "balances vanilla water gravity (0.08 / 16)");
        assertTrue(Buoyancy.bodyLift(.9, 0) > .005);
        assertTrue(Buoyancy.bodyLift(.2, 0) < .005);
        assertEquals(.032, Buoyancy.bodyLift(1, -1), 1e-12);
    }

    @Test void aMovingFallerDoesNotHideTheHullsApproach() {
        double advanced = 0;
        for (int tick = 1; tick <= 40; tick++)
            advanced += Effort.approach((tick - 1) * .015, 0, tick * .015, 0, 3 + tick * .015, 0);
        assertEquals(.6, advanced, 1e-9, "equal swimming speeds preserve separation while the hull advances");
    }

    @Test void aPinnedHullEarnsNothingFromTargetMovement() {
        for (int tick = 1; tick <= 40; tick++)
            assertEquals(0, Effort.approach(0, 0, 0, 0, 3 - tick * .015, 1), 1e-9);
        assertTrue(Effort.approach(0, 0, -.1, 0, 3, 0) < 0, "drifting away loses progress");
        assertEquals(0, Effort.approach(0, 1, 0, -1, 3, 0), 1e-9, "sideways travel alone is not approach");
    }
}
