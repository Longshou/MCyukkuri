package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.*;
import io.github.longshou.mcyukkuri.motor.geom.ContactStand;
import org.junit.jupiter.api.Test;

class ReproductionPoseTest {
    private static final double FRONT_DEPTH = 0.302;
    private static final double REAR_DEPTH = 0.369;

    @Test void predatorPinClosesDiagonalBodySizeGapForChildPrey() {
        double adultWidth = 0.80, childScale = 0.50, childWidth = 0.75 * childScale;
        double diagonal = ContactStand.tangent(adultWidth, childWidth, Math.sqrt(0.5), Math.sqrt(0.5));
        double rest = FRONT_DEPTH + REAR_DEPTH * childScale;
        double posed = FRONT_DEPTH * 1.05 + REAR_DEPTH * childScale;

        double close = ReproductionPose.close(diagonal, rest, posed);
        double visualDistance = diagonal - 2 * close;
        assertTrue(close > 0.10, "diagonal square-box tangent leaves a large gap to close");
        assertEquals(rest + 0.8 / 16, visualDistance, 1e-6);
        assertTrue(visualDistance >= posed, "closed spacing never overlaps the posed skins");
    }

    @Test void smallerPreyClosesMoreForSameCenterDistance() {
        double centerDistance = 0.732; // recorded Remilia + child Reimu diagonal pin in pred_tease_swat
        double childRest = FRONT_DEPTH + REAR_DEPTH * 0.50;
        double babyRest = FRONT_DEPTH + REAR_DEPTH * 0.35;

        double childClose = ReproductionPose.close(centerDistance, childRest, childRest);
        double babyClose = ReproductionPose.close(centerDistance, babyRest, babyRest);
        assertTrue(babyClose > childClose, "smaller prey body depth requires a larger visual close");
        assertEquals(childRest + 0.8 / 16, centerDistance - 2 * childClose, 1e-6);
        assertEquals(babyRest + 0.8 / 16, centerDistance - 2 * babyClose, 1e-6);
    }

    @Test void posedLungeNeverClipsThroughRestClearance() {
        double rest = FRONT_DEPTH + REAR_DEPTH * 0.50;
        double lunged = rest + 0.08;
        double close = ReproductionPose.close(0.85, rest, lunged);
        assertEquals(lunged, 0.85 - 2 * close, 1e-6);
    }
}
