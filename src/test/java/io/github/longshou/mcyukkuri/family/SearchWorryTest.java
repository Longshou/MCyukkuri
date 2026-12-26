package io.github.longshou.mcyukkuri.family;

import static io.github.longshou.mcyukkuri.family.SearchWorry.*;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class SearchWorryTest {
    @Test void anOrdinaryMotherAsksThenShoutsThenBreaksDown() {
        assertEquals(ASKING, at(0, 50, 50, 50));
        assertEquals(SHOUTING, at(260, 50, 50, 50));
        assertEquals(TEARFUL, at(720, 50, 50, 50));
    }

    @Test void oneWhoClingsToHerYoungBreaksDownSoonerThanAComposedOne() {
        assertEquals(TEARFUL, at(600, 90, 40, 50));
        assertEquals(SHOUTING, at(600, 30, 85, 60));
    }

    @Test void sheCallsMoreOftenAsHerWorryGrows() {
        assertTrue(ASKING.interval(60) > SHOUTING.interval(60) && SHOUTING.interval(60) > TEARFUL.interval(60));
        assertTrue(ASKING.interval(20) > ASKING.interval(90), "a warm one calls again sooner");
    }

    @Test void duskDangerAndSmallerChildRaiseWorryAndReplyEbbsIt() {
        double calm = SearchWorry.felt(200, 50, 50, 50, false, false, false, .5, -1);
        double dusk = SearchWorry.felt(200, 50, 50, 50, true, false, false, .5, -1);
        double danger = SearchWorry.felt(200, 50, 50, 50, false, true, false, .5, -1);
        double baby = SearchWorry.felt(200, 50, 50, 50, false, false, true, .25, -1);
        double subadult = SearchWorry.felt(200, 50, 50, 50, false, false, false, .9, -1);
        double justHeard = SearchWorry.felt(200, 50, 50, 50, false, false, false, .5, 10);
        double longAfterHeard = SearchWorry.felt(200, 50, 50, 50, false, false, false, .5, SearchWorry.HEARD_EBB);

        assertTrue(dusk > calm);
        assertTrue(danger > calm);
        assertTrue(baby > calm);
        assertTrue(subadult < calm);
        assertTrue(justHeard < calm);
        assertEquals(calm, longAfterHeard, 1e-6);

        // At 180 ticks calm daylight is still ASKING, while danger or dusk tips it to SHOUTING.
        assertEquals(ASKING, at(180, 50, 50, 50, false, false, false, 0, -1));
        assertEquals(SHOUTING, at(180, 50, 50, 50, true, false, false, 0, -1));
        assertEquals(SHOUTING, at(180, 50, 50, 50, false, true, false, 0, -1));
        // Hearing a reply eases a borderline shouting parent back to asking.
        assertEquals(SHOUTING, at(240, 50, 50, 50, false, false, false, 0, -1));
        assertEquals(ASKING, at(240, 50, 50, 50, false, false, false, 0, 0));
    }

    @Test void searchSpeedAndLamentFollowWorryAndTemper() {
        assertTrue(ASKING.speed() < SHOUTING.speed());
        assertTrue(SHOUTING.speed() < TEARFUL.speed());
        assertEquals("child_search_blame", SearchWorry.lamentLine(80, 30, 80));
        assertEquals("child_search_grumble", SearchWorry.lamentLine(20, 80, 20));
    }
}
