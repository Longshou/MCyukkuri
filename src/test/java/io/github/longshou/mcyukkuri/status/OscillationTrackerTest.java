package io.github.longshou.mcyukkuri.status;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class OscillationTrackerTest {
    @Test
    void detectsFourTickHeadPitchNodAndIgnoresSmoothTurn() {
        OscillationTracker tracker = new OscillationTracker();
        List<OscillationTracker.Hit> hits = new ArrayList<>();
        // Smooth upward tilt should never trigger.
        for (int t = 0; t < 25; t++) {
            assertTrue(tracker.sample(t, 0, -t * 1.2, 0, 0, 0, 64, 0).isEmpty());
        }
        // Nod back and forth every 4 ticks (peak every 4t -> 4+ reversals in 20t).
        tracker.reset();
        for (int t = 25; t < 65; t++) {
            double pitch = ((t / 2) % 2 == 0) ? -10.0 : -22.0;
            hits.addAll(tracker.sample(t, 0, pitch, 0, 0, 0, 64, 0));
        }
        assertFalse(hits.isEmpty());
        assertEquals("rx", hits.get(0).axis());
        assertTrue(hits.get(0).reversals() >= OscillationTracker.MIN_REVERSALS);
        assertEquals(12.0, hits.get(0).span(), 0.01);
    }

    @Test
    void wrapsAnglesAcrossMinus180WithoutFalseSpan() {
        OscillationTracker tracker = new OscillationTracker();
        List<OscillationTracker.Hit> hits = new ArrayList<>();
        for (int t = 0; t < 30; t++) {
            double yaw = (t % 2 == 0) ? 179.0 : -179.0; // true swing = 2.0 deg
            hits.addAll(tracker.sample(t, yaw, 0, 0, 0, 0, 64, 0));
        }
        assertFalse(hits.isEmpty());
        assertEquals("hy", hits.get(0).axis());
        assertEquals(2.0, hits.get(0).span(), 0.01);
    }

    @Test
    void ignoresTinySubThresholdNoise() {
        OscillationTracker tracker = new OscillationTracker();
        for (int t = 0; t < 40; t++) {
            double jitter = (t % 2 == 0) ? 0.5 : -0.5;
            assertTrue(tracker.sample(t, jitter, jitter, jitter, jitter, jitter * 0.01, 64, 0).isEmpty());
        }
    }
}
