package io.github.longshou.mcyukkuri.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class DrawnLogTest {
    private static final String UUID_A = "00000000-0000-0000-0000-000000000001";

    private static DrawnLog.BodySample sample(
            long tick, double x, double y, double z,
            String clip, float phase, float dur, boolean loop,
            String face, String sFace, String sClip, String beh) {
        return new DrawnLog.BodySample(
                tick, 0f, tick * 50L, tick,
                UUID_A, 7, "reimu",
                x, y, z, 0f,
                clip, phase, dur, loop,
                face, sFace, sClip, beh,
                false, "NONE", true, false, false, true,
                null, 0, false);
    }

    @Test
    void ringTrimsTo30SecondsAndRespects10HzThrottle() {
        var log = new DrawnLog();
        assertTrue(log.shouldSampleBody(UUID_A, 0L));
        log.recordBody(sample(100, 0, 64, 0, "idle", 0f, 1f, true, "neutral", "neutral", "idle", "idle"), 0L);
        assertFalse(log.shouldSampleBody(UUID_A, 50_000_000L)); // 50 ms < 100 ms
        assertTrue(log.shouldSampleBody(UUID_A, 100_000_000L)); // 100 ms = 10 Hz

        log.recordBody(sample(800, 1, 64, 0, "idle", 0.2f, 1f, true, "neutral", "neutral", "idle", "idle"), 500_000_000L);
        var snap = log.snapshot("20261227-150000", 800);
        // Header + only t=800 row (t=100 is older than 600 ticks).
        assertEquals(2, snap.lines().size());
        var head = JsonParser.parseString(snap.lines().get(0)).getAsJsonObject();
        assertEquals("head", head.get("k").getAsString());
        assertEquals("20261227-150000", head.get("markId").getAsString());
        var dr = JsonParser.parseString(snap.lines().get(1)).getAsJsonObject();
        assertEquals(800, dr.get("t").getAsLong());
        assertEquals("reimu", dr.get("sp").getAsString());
    }

    @Test
    void detectsSlideWithoutMovingClipAndRateLimitsPerBodyAndKind() {
        var log = new DrawnLog();
        long ns = 0L;
        int emitted = 0;
        for (int i = 0; i <= 30; i++) {
            long tick = 100 + i * 2L;
            double x = i * 0.12; // 0.06 blocks/tick while playing idle
            var faults = log.recordBody(sample(tick, x, 64, 0, "idle", i * 0.1f, 1f, true, "neutral", "neutral", "idle", "walk"), ns);
            ns += DrawnLog.MIN_SAMPLE_NS;
            for (String f : faults) {
                if (f.startsWith("[drawn] slide reimu #7")) emitted++;
            }
        }
        assertEquals(1, emitted, "slide should fire once inside the 100-tick cooldown window");
    }

    @Test
    void detectsStuckWalkInPlaceAndFrozenLoopingClip() {
        var log = new DrawnLog();
        long ns = 0L;
        boolean sawWalkInPlace = false;
        boolean sawPhaseFrozen = false;
        for (int i = 0; i <= 20; i++) {
            long tick = 100 + i * 2L;
            var faults = log.recordBody(sample(tick, 0, 64, 0, "waddle", 0.25f, 0.8f, true, "neutral", "neutral", "waddle", "walk"), ns);
            ns += DrawnLog.MIN_SAMPLE_NS;
            for (String f : faults) {
                if (f.contains("[drawn] stuck_clip") && f.contains("walk_in_place")) sawWalkInPlace = true;
                if (f.contains("[drawn] stuck_clip") && f.contains("phase_frozen")) sawPhaseFrozen = true;
            }
        }
        assertTrue(sawWalkInPlace || sawPhaseFrozen, "expected stuck_clip to fire for waddle at zero speed & frozen phase");

        // Test frozen phase independently on a moving/non-walking looping clip.
        var log2 = new DrawnLog();
        ns = 0L;
        boolean sawFrozen = false;
        for (int i = 0; i <= 15; i++) {
            long tick = 200 + i * 2L;
            var faults = log2.recordBody(sample(tick, 0, 64, 0, "idle", 0.5f, 1.0f, true, "neutral", "neutral", "idle", "idle"), ns);
            ns += DrawnLog.MIN_SAMPLE_NS;
            for (String f : faults) {
                if (f.contains("[drawn] stuck_clip") && f.contains("phase_frozen")) sawFrozen = true;
            }
        }
        assertTrue(sawFrozen, "expected stuck_clip phase_frozen on looping idle with unchanged phase");
    }

    @Test
    void stuckWalkUsesPerGaitSpeedFloor() {
        var frailOk = new DrawnLog();
        long ns = 0L;
        boolean sawFrailOk = false;
        for (int i = 0; i <= 25; i++) {
            long tick = 100 + i * 2L;
            double x = i * 0.01; // 0.005 b/t: valid frail_walk (>= 0.004), below waddle floor (0.008)
            var faults = frailOk.recordBody(sample(tick, x, 64, 0, "frail_walk", i * 0.1f, 1.0f, true, "neutral", "neutral", "frail_walk", "walk"), ns);
            ns += DrawnLog.MIN_SAMPLE_NS;
            for (String f : faults) if (f.contains("[drawn] stuck_clip") && f.contains("walk_in_place")) sawFrailOk = true;
        }
        assertFalse(sawFrailOk, "frail_walk at 0.005 b/t should not flag walk_in_place");

        var waddleSlow = new DrawnLog();
        ns = 0L;
        boolean sawWaddleSlow = false;
        for (int i = 0; i <= 25; i++) {
            long tick = 200 + i * 2L;
            double x = i * 0.01; // 0.005 b/t: below waddle floor (0.008)
            var faults = waddleSlow.recordBody(sample(tick, x, 64, 0, "waddle", i * 0.1f, 1.0f, true, "neutral", "neutral", "waddle", "walk"), ns);
            ns += DrawnLog.MIN_SAMPLE_NS;
            for (String f : faults) if (f.contains("[drawn] stuck_clip") && f.contains("walk_in_place")) sawWaddleSlow = true;
        }
        assertTrue(sawWaddleSlow, "waddle at 0.005 b/t should flag walk_in_place");
    }

    @Test
    void detectsFaceAndClipDiffersAfterOneSecond() {
        var log = new DrawnLog();
        long ns = 0L;
        boolean sawFace = false, sawClip = false;
        for (int i = 0; i <= 12; i++) {
            long tick = 300 + i * 2L;
            var faults = log.recordBody(sample(tick, 0, 64, 0, "idle", i * 0.1f, 1.0f, true, "neutral", "happy", "waddle", "walk"), ns);
            ns += DrawnLog.MIN_SAMPLE_NS;
            for (String f : faults) {
                if (f.startsWith("[drawn] face_differs ")) sawFace = true;
                if (f.startsWith("[drawn] clip_differs ")) sawClip = true;
            }
        }
        assertTrue(sawFace, "expected face_differs after 1 second");
        assertTrue(sawClip, "expected clip_differs after 1 second");
    }

    @Test
    void detectsJumpAndBubbleCut() {
        var log = new DrawnLog();
        log.recordBody(sample(100, 0, 64, 0, "idle", 0f, 1f, true, "neutral", "neutral", "idle", "idle"), 0L);
        var faults = log.recordBody(sample(102, 4.0, 64, 0, "idle", 0.1f, 1f, true, "neutral", "neutral", "idle", "idle"), DrawnLog.MIN_SAMPLE_NS);
        assertEquals(1, faults.size());
        assertTrue(faults.get(0).startsWith("[drawn] jump reimu #7 uuid=" + UUID_A));

        assertNull(log.checkBubbleCut(UUID_A, 7, "reimu", 105, 4, 64, 0, "idle", "line.ok", 4));
        String cut = log.checkBubbleCut(UUID_A, 7, "reimu", 105, 4, 64, 0, "idle", "line.long", 6);
        assertNotNull(cut);
        assertTrue(cut.startsWith("[drawn] bubble_cut reimu #7 uuid=" + UUID_A));
        assertTrue(cut.contains("lines=6/4"));
        assertNull(log.checkBubbleCut(UUID_A, 7, "reimu", 110, 4, 64, 0, "idle", "line.long", 6));
    }

    @Test
    void pausedFramesDoNotAccumulateFaults() {
        var log = new DrawnLog();
        long ns = 0L;
        for (int i = 0; i < 30; i++) {
            var faults = log.recordBody(sample(500, 0, 64, 0, "waddle", 0.1f, 1f, true, "neutral", "happy", "run", "walk"), ns);
            ns += DrawnLog.MIN_SAMPLE_NS;
            assertTrue(faults.isEmpty(), "paused game tick must never emit faults");
        }
    }
}
