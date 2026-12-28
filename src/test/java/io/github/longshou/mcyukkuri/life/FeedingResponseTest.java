package io.github.longshou.mcyukkuri.life;

import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

class FeedingResponseTest {
    private static final Temperament BOLD_GREEDY = new Temperament(45, 25, 85, 30, 20);
    private static final Temperament POLITE_KIND = new Temperament(60, 85, 50, 75, 75);
    private static final Temperament SHY_TIMID = new Temperament(50, 50, 10, 40, 55);

    @Test void holdOutApproachFollowsTrustAndBoldness() {
        assertEquals(FeedingResponse.Approach.COME, FeedingResponse.approach(true, false, 0, 0.8, SHY_TIMID));
        assertEquals(FeedingResponse.Approach.COME, FeedingResponse.approach(false, true, -10, 0.8, SHY_TIMID));
        assertEquals(FeedingResponse.Approach.SHY_BACK, FeedingResponse.approach(false, false, -5, 0.5, SHY_TIMID));
        assertEquals(FeedingResponse.Approach.CAUTIOUS, FeedingResponse.approach(false, false, 0, 0.35, POLITE_KIND));
        assertEquals(FeedingResponse.Approach.COME, FeedingResponse.approach(false, false, 15, 0.0, BOLD_GREEDY));
    }

    @Test void feedingAnswersDifferByCharacterAndContext() {
        var parentCtx = new FeedingResponse.Context(true, true, false, false, false, false, 20, 0.0, 65f);
        assertEquals(FeedingResponse.Answer.TAKE_HOME, FeedingResponse.answer(parentCtx, POLITE_KIND));

        var grabCtx = new FeedingResponse.Context(false, false, false, false, false, false, 5, 0.0, 50f);
        assertEquals(FeedingResponse.Answer.GRAB, FeedingResponse.answer(grabCtx, BOLD_GREEDY));

        var begCtx = new FeedingResponse.Context(true, false, false, false, true, false, 20, 0.0, 65f);
        // Greedy own pet after a treat begs for more instead of bowing politely; low boldness is not boldish so BEG_MORE wins
        var greedyPet = new Temperament(50, 20, 40, 60, 20);
        assertEquals(FeedingResponse.Answer.BEG_MORE, FeedingResponse.answer(begCtx, greedyPet));

        var bowCtx = new FeedingResponse.Context(true, false, false, false, false, false, 20, 0.0, 55f);
        assertEquals(FeedingResponse.Answer.BOW, FeedingResponse.answer(bowCtx, POLITE_KIND));

        var sniffCtx = new FeedingResponse.Context(false, false, false, false, false, false, 0, 0.6, 55f);
        assertEquals(FeedingResponse.Answer.SNIFF, FeedingResponse.answer(sniffCtx, SHY_TIMID));

        var weakCtx = new FeedingResponse.Context(true, false, false, true, false, false, 15, 0.0, 35f);
        assertEquals(FeedingResponse.Answer.BOW, FeedingResponse.answer(weakCtx, BOLD_GREEDY), "weak bold one does not lunge-grab");
    }

    @Test void givesToChildWeighsHungerCareAndGreed() {
        var ordinary = new Temperament(50, 50, 50, 50, 50);
        assertTrue(FeedingResponse.givesToChild(56f, 24f, POLITE_KIND), "caring fed parent gives to hungry child");
        assertFalse(FeedingResponse.givesToChild(25f, 24f, POLITE_KIND), "starving parent keeps food to survive");
        assertFalse(FeedingResponse.givesToChild(56f, 78f, POLITE_KIND), "full child does not need gift");
        assertFalse(FeedingResponse.givesToChild(50f, 35f, BOLD_GREEDY), "greedy uncaring parent keeps food");
        assertFalse(FeedingResponse.givesToChild(80f, 12f, BOLD_GREEDY), "maximally selfish parent still hoards");
        assertFalse(FeedingResponse.givesToChild(50f, 35f, ordinary), "ordinary hungry-ish parent eats first");
        assertTrue(FeedingResponse.givesToChild(80f, 12f, ordinary), "well-fed ordinary parent yields to starving child");
    }

    @Test void parentWatchingYoungFeedRespondsBySafetyAndTrust() {
        assertEquals(FeedingResponse.ParentMood.ANGRY, FeedingResponse.parentSawFeed(true, true, 30, 0.0));
        assertEquals(FeedingResponse.ParentMood.GLAD, FeedingResponse.parentSawFeed(false, true, 10, 0.1));
        assertEquals(FeedingResponse.ParentMood.GLAD, FeedingResponse.parentSawFeed(false, false, 5, 0.2));
        assertEquals(FeedingResponse.ParentMood.WARY, FeedingResponse.parentSawFeed(false, false, -5, 0.6));
    }
}
