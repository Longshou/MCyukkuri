package io.github.longshou.mcyukkuri.pose;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class BellyPressTest {
    @Test void theSwellingNeverWidensHerPastAOneBlockOpening() {
        assertEquals(Belly.OPENING_WIDTH, Belly.pressed(.8f, 1.13f, Belly.OPENING_WIDTH));
        assertEquals(.88f, Belly.pressed(.8f, .88f, Belly.OPENING_WIDTH));
        assertEquals(.64f, Belly.pressed(.5f, .64f, Belly.OPENING_WIDTH));
    }

    @Test void aBodyAlreadyLargerKeepsItsOwnSize() {
        assertEquals(.96f, Belly.pressed(.96f, 1.36f, Belly.OPENING_WIDTH));
        assertEquals(1.44f, Belly.pressed(1.44f, 1.9f, Belly.OPENING_WIDTH));
    }
}
