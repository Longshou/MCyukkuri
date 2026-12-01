package io.github.longshou.mcyukkuri.pose;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Hair level of detail: distance bands and the cap on simulated entities (the nearest ones of the previous frame). */
class HairLodTest {
    @Test
    void distanceBands() {
        var lod = new HairLod();
        assertEquals(HairLod.Level.FULL, lod.level(1, 16 * 16));
        assertEquals(HairLod.Level.COARSE, lod.level(1, 16.1f * 16.1f));
        assertEquals(HairLod.Level.COARSE, lod.level(1, 32 * 32));
        assertEquals(HairLod.Level.POSED, lod.level(1, 32.1f * 32.1f));
    }

    @Test
    void onlyTheNearestSimulate() {
        // 40 entities one block apart, drawn farthest first: from the second frame on only the 24 nearest simulate.
        var lod = new HairLod();
        for (int frame = 1; frame <= 3; frame++) {
            int simulated = 0;
            for (int i = 40; i >= 1; i--) {
                var level = lod.level(frame, i * i);
                if (level != HairLod.Level.POSED) simulated++;
                if (frame > 1) assertEquals(i <= HairLod.CAP, level != HairLod.Level.POSED, "frame " + frame + " entity " + i);
            }
            assertEquals(frame == 1 ? 32 : HairLod.CAP, simulated);
        }
    }

    @Test
    void theCapFollowsTheCrowd() {
        // The crowd thins out: the next frame everyone in range simulates again.
        var lod = new HairLod();
        for (int i = 1; i <= 30; i++) lod.level(1, i);
        for (int i = 1; i <= 10; i++) lod.level(2, i);
        assertEquals(HairLod.Level.POSED, lod.level(2, 29));
        assertEquals(HairLod.Level.FULL, lod.level(3, 29));
    }
}
