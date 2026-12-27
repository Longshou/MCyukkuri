package io.github.longshou.mcyukkuri.entity;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Who keeps a crowd's distance: only then does a neighbour press the hair of a body, towards that body's own head. */
class CrowdSpacingTest {
    @Test void bodiesThatStandAboutKeepIt() {
        assertTrue(Behaviors.standsAbout(Behaviors.IDLE, "idle", true));
        assertTrue(Behaviors.standsAbout(Behaviors.ROAM, "waddle", false));
        assertTrue(Behaviors.standsAbout(Behaviors.SUMO_PUSH, "idle", true));
        assertFalse(Behaviors.standsAbout(Behaviors.SUMO_PUSH, "sumo_ready", true));
    }

    /** User 12-26: in the third shove Reimu's side lock sank into her head, because the two counted as idle neighbours by then. */
    @Test void bodiesThatLieAgainstEachOtherDoNotWhateverTheyAreAbout() {
        for (String clip : new String[]{"sumo_shove", "snuggle_left", "snuggle_right_still", "kin_hug_left"}) {
            assertFalse(Behaviors.standsAbout(Behaviors.IDLE, clip, true), clip);
            assertFalse(Behaviors.standsAbout(Behaviors.ROAM, clip, false), clip);
        }
    }
}
