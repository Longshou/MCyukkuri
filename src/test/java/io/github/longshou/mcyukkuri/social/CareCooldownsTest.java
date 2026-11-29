package io.github.longshou.mcyukkuri.social;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.social.CareCooldowns.Bucket;
import org.junit.jupiter.api.Test;

final class CareCooldownsTest {
    @Test void aFreshIndividualIsReadyInEveryBucket() {
        var waits = new CareCooldowns();
        for (var bucket : Bucket.values()) assertTrue(waits.ready(bucket), bucket.name());
    }

    @Test void aStrokeNeverBlocksAScoldOrAQuestion() {
        var waits = new CareCooldowns();
        assertTrue(waits.take(Bucket.WARM, 200));
        assertFalse(waits.ready(Bucket.WARM));
        assertTrue(waits.ready(Bucket.SCOLD));
        assertTrue(waits.ready(Bucket.ASK));
        assertTrue(waits.take(Bucket.SCOLD, 240));
        assertTrue(waits.take(Bucket.ASK, 100));
    }

    @Test void aSecondClickInsideTheCooldownIsAnEchoThatChangesNothing() {
        var waits = new CareCooldowns();
        assertTrue(waits.take(Bucket.SCOLD, 240));
        assertFalse(waits.take(Bucket.SCOLD, 240), "an echo applies no stat change");
        assertEquals(240, waits.remaining(Bucket.SCOLD), "and does not extend the wait");
    }

    @Test void theCooldownRunsOutOneBucketAtATime() {
        var waits = new CareCooldowns();
        waits.start(Bucket.WARM, 2);
        waits.start(Bucket.ASK, 3);
        waits.tick();
        assertEquals(1, waits.remaining(Bucket.WARM));
        waits.tick();
        assertTrue(waits.ready(Bucket.WARM));
        assertFalse(waits.ready(Bucket.ASK));
        waits.tick();
        assertTrue(waits.ready(Bucket.ASK));
        waits.tick();
        assertEquals(0, waits.remaining(Bucket.ASK), "never negative");
    }

    @Test void savedStateRoundTripsAndIsBounded() {
        var waits = new CareCooldowns();
        waits.start(Bucket.WARM, 120);
        waits.start(Bucket.ASK, 5);
        var copy = new CareCooldowns();
        copy.load(waits.save());
        assertArrayEquals(waits.save(), copy.save());
        copy.load(new int[] {9999, -4});
        assertEquals(CareCooldowns.MAX, copy.remaining(Bucket.WARM));
        assertEquals(0, copy.remaining(Bucket.SCOLD));
        assertEquals(0, copy.remaining(Bucket.ASK), "a short saved array leaves the rest ready");
    }
}
