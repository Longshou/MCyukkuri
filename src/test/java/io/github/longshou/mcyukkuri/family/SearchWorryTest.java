package io.github.longshou.mcyukkuri.family;

import static io.github.longshou.mcyukkuri.family.SearchWorry.*;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class SearchWorryTest {
    @Test void anOrdinaryMotherAsksThenShoutsThenBreaksDown() {
        assertEquals(ASKING, at(0, 50, 50, 50));
        assertEquals(SHOUTING, at(400, 50, 50, 50));
        assertEquals(TEARFUL, at(1100, 50, 50, 50));
    }

    @Test void oneWhoClingsToHerYoungBreaksDownSoonerThanAComposedOne() {
        assertEquals(TEARFUL, at(850, 90, 40, 50));
        assertEquals(SHOUTING, at(850, 30, 85, 60));
    }

    @Test void sheCallsMoreOftenAsHerWorryGrows() {
        assertTrue(ASKING.interval(60) > SHOUTING.interval(60) && SHOUTING.interval(60) > TEARFUL.interval(60));
        assertTrue(ASKING.interval(20) > ASKING.interval(90), "a warm one calls again sooner");
    }
}
