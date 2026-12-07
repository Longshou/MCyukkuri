package io.github.longshou.mcyukkuri.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import org.junit.jupiter.api.Test;

class YukkuriActionTest {
    @Test void everyActionIsAClipTheDataAuthors() {
        for (var action : YukkuriAction.values()) assertTrue(ClipMarkers.authored(action.id()), action.id() + " has no clip in the data");
    }

    @Test void lengthAndLoopComeFromTheClipData() {
        for (var action : YukkuriAction.values()) {
            var clip = ClipMarkers.of(action.id());
            assertEquals(clip.seconds(), action.duration(), 0, action.id());
            assertEquals(clip.loop(), action.loops(), action.id());
            assertTrue(action.durationTicks() >= clip.length() - 1 && action.durationTicks() <= clip.length() + 1, action.id());
        }
    }

    @Test void theWholeTickCountDoesNotGainOneFromFloatError() {
        // 2.8 s, 1.6 s and 2.4 s are not exact floats: the count is still 56, 32 and 48 ticks.
        assertEquals(56, YukkuriAction.PUFF.durationTicks());
        assertEquals(32, YukkuriAction.DRINK.durationTicks());
        assertEquals(48, YukkuriAction.SULK.durationTicks());
    }

    @Test void theFixedClipsKeepTheirAuthoredShape() {
        assertEquals(240, YukkuriAction.LABOR.durationTicks(), "labor is the 12 s clip, not the old 7 s literal");
        assertEquals(46, YukkuriAction.BOAT_TOILET.durationTicks(), "the drawn toilet-contact clip, not the replaced 1.4 s correction loop");
        assertFalse(YukkuriAction.BOAT_TOILET.loops());
        assertFalse(YukkuriAction.SUNBATHE.loops());
        assertEquals(120, YukkuriAction.SHELL_RETRACT.durationTicks(), "authored only in the tsumuri model");
        assertTrue(YukkuriAction.SHELL_RETRACT.loops());
    }
}
