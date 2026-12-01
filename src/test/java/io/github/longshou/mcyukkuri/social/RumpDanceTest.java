package io.github.longshou.mcyukkuri.social;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RumpDanceTest {
    private static final RumpDance.Facts FREE = new RumpDance.Facts(false, false, false, false, false, false, false, false, false, false, false);

    @Test void eagernessRisesWithFriendlinessAndBoldnessAndFallsWithSelfControl() {
        double cheerful = RumpDance.eagerness(90, 10, 80);
        double composed = RumpDance.eagerness(40, 90, 30);
        assertTrue(cheerful > .75, "cheerful " + cheerful);
        assertTrue(composed < .30, "composed " + composed);
        assertTrue(RumpDance.eagerness(70, 20, 50) > RumpDance.eagerness(70, 60, 50));
        assertEquals(0, RumpDance.eagerness(0, 100, 0), 1e-9);
        assertEquals(1, RumpDance.eagerness(100, 0, 100), 1e-9);
    }

    @Test void weightIsZeroBelowTheWillingLineAndGrowsWithTheSongCoefficient() {
        assertEquals(0, RumpDance.weight(.29, 1.5), 1e-9);
        assertEquals(0, RumpDance.weight(RumpDance.WILLING_FROM, 1.5), 1e-9);
        assertEquals(1.5, RumpDance.weight(.75, 1.5), 1e-9);
        assertEquals(1, RumpDance.weight(1, 1), 1e-9);
        assertTrue(RumpDance.weight(.5, 1.5) > RumpDance.weight(.5, 1));
        assertEquals(0, RumpDance.pickChance(0, 4), 1e-9);
        assertEquals(.6, RumpDance.pickChance(1.5, 1), 1e-9);
        assertEquals(1.5 / 5.5, RumpDance.pickChance(1.5, 4), 1e-9, "a keen Reimu weighs the dance against her song (3) and the exercise (1)");
    }

    @Test void sessionLengthIsSixToFourteenSeconds() {
        assertEquals(120, RumpDance.sessionTicks(0));
        assertEquals(280, RumpDance.sessionTicks(1));
        assertTrue(RumpDance.sessionTicks(.5) > RumpDance.sessionTicks(.3));
        assertEquals(280, RumpDance.sessionTicks(3), "clamped to the eagerness range");
    }

    @Test void theRumpIsShownByTurningRightRound() {
        assertEquals(-180, RumpDance.presentYaw(0), 1e-4);
        assertEquals(-90, RumpDance.presentYaw(90), 1e-4);
        assertEquals(90, RumpDance.presentYaw(-90), 1e-4);
        assertEquals(-10, RumpDance.presentYaw(170), 1e-4);
        assertEquals(10, RumpDance.presentYaw(-170), 1e-4);
        assertEquals(30, RumpDance.presentYaw(570), 1e-4, "an unwrapped body yaw still lands in -180..180");
        assertEquals(30, RumpDance.presentYaw(-510), 1e-4);
    }

    @Test void noOneUnderTheWillingLineDancesWhateverTheJoy() {
        assertFalse(RumpDance.may(.29, FREE));
        assertFalse(RumpDance.joyDances(.29, 1));
        assertTrue(RumpDance.may(.30, FREE));
    }

    @Test void theEagerDanceForASmallJoyAndTheMiddlingOnlyForAStrongOne() {
        assertTrue(RumpDance.joyDances(.9, .25f), "praise moves the eager");
        assertTrue(RumpDance.joyDances(.9, .2f), "play moves the eager");
        assertFalse(RumpDance.joyDances(.5, .25f), "praise does not move the middling");
        assertTrue(RumpDance.joyDances(.5, 1), "a returned ornament moves the middling");
        assertFalse(RumpDance.joyDances(.35, .3f), "a barely willing one needs a strong joy");
        assertTrue(RumpDance.joyDances(.35, .5f));
    }

    @Test void listenersJoinOnlyWhenKeen() {
        assertFalse(RumpDance.joins(.59));
        assertTrue(RumpDance.joins(.60));
    }

    @Test void everySettingFactKeepsABodyFromDancing() {
        assertTrue(RumpDance.may(1, FREE));
        // hatless, bald, hurt, weak/frail, burnt sole, subdued, unclean, mouth busy, carrying, newborn, tired
        var each = new RumpDance.Facts[] {
            new RumpDance.Facts(true, false, false, false, false, false, false, false, false, false, false),
            new RumpDance.Facts(false, true, false, false, false, false, false, false, false, false, false),
            new RumpDance.Facts(false, false, true, false, false, false, false, false, false, false, false),
            new RumpDance.Facts(false, false, false, true, false, false, false, false, false, false, false),
            new RumpDance.Facts(false, false, false, false, true, false, false, false, false, false, false),
            new RumpDance.Facts(false, false, false, false, false, true, false, false, false, false, false),
            new RumpDance.Facts(false, false, false, false, false, false, true, false, false, false, false),
            new RumpDance.Facts(false, false, false, false, false, false, false, true, false, false, false),
            new RumpDance.Facts(false, false, false, false, false, false, false, false, true, false, false),
            new RumpDance.Facts(false, false, false, false, false, false, false, false, false, true, false),
            new RumpDance.Facts(false, false, false, false, false, false, false, false, false, false, true)};
        for (int i = 0; i < each.length; i++) {
            assertTrue(each[i].never(), "fact " + i);
            assertFalse(RumpDance.may(1, each[i]), "fact " + i);
            assertFalse(FREE.equals(each[i]));
        }
    }

    @Test void aSeatedBodyDancesFromABoredomItsEagernessSets() {
        assertEquals(45, RumpDance.seatedBoredom(1), 1e-9, "the keenest at the boredom that opens any leisure");
        assertEquals(45, RumpDance.seatedBoredom(RumpDance.KEEN_FROM), 1e-9);
        assertEquals(85, RumpDance.seatedBoredom(RumpDance.WILLING_FROM), 1e-9, "the barely willing near the top");
        assertTrue(RumpDance.seatedBoredom(.5) > RumpDance.seatedBoredom(.6));
    }

    @Test void aChildOnTheBodyKeepsEveryDancerFromDancingAndIsNamedInTheLog() {
        var carrying = new RumpDance.Facts(false, false, false, false, false, false, false, false, true, false, false);
        assertFalse(RumpDance.may(1, carrying), "the keenest dancer with a child on it does not dance, ashore or aboard");
        assertEquals("carrying", carrying.reason());
        assertEquals(null, FREE.reason());
        var hatlessAndCarrying = new RumpDance.Facts(true, false, false, false, false, false, false, false, true, false, false);
        assertEquals("hatless", hatlessAndCarrying.reason(), "the first fact is the one logged");
    }

    @Test void onlyALooseBodyWithAFullBowelLetsGoWhileDancing() {
        assertEquals(0, RumpDance.loosenChance(60, 80), 1e-9, "self-control holds it");
        assertEquals(0, RumpDance.loosenChance(50, 80), 1e-9);
        assertEquals(0, RumpDance.loosenChance(0, 30), 1e-9, "no load, nothing to let go");
        assertEquals(0, RumpDance.loosenChance(0, 10), 1e-9);
        assertTrue(RumpDance.loosenChance(10, 60) > 0);
        assertTrue(RumpDance.loosenChance(0, 70) > RumpDance.loosenChance(30, 70), "weaker control, more likely");
        assertTrue(RumpDance.loosenChance(20, 65) > RumpDance.loosenChance(20, 50), "fuller bowel, more likely");
        assertEquals(.30, RumpDance.loosenChance(0, 70), 1e-9, "the most is three in ten per check, from the toilet line");
        assertEquals(.30, RumpDance.loosenChance(0, 100), 1e-9, "a body that filled up while dancing cannot hold it");
    }
}
