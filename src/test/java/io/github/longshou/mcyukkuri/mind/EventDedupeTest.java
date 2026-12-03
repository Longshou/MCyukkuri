package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.mind.Sweetness.Channel;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Shared bucket damping and the event-identity high-water mark of {@link Sweetness}, and the table of {@link EmotionEvent} that feeds them. */
class EventDedupeTest {
    private static final UUID OWNER = new UUID(1, 1), OTHER = new UUID(2, 2);
    private static final long TTL = 24000;

    /** A body as MindLife drives it: unease written by what the math returns, the home's ease -2 a minute, the sampler every 100 ticks. */
    private static final class Body {
        final Sweetness math = new Sweetness();
        float unease;
        long clock;

        Body(float unease) { this.unease = unease; }

        void advance(long to) {
            for (; clock + 100 <= to; clock += 100) {
                unease = Math.clamp(unease - 2f * 100 / 1200, 0, 100);
                math.sample(clock + 100, unease < MindLife.UNEASY);
            }
        }
        float impulse(long at, float mag, UUID actor, boolean byActor, String act, String eventId, int tau) {
            advance(at);
            var felt = math.impulse(at, mag, actor, byActor, act, eventId, tau, TTL);
            unease = Math.min(100, unease + felt.felt());
            return felt.felt();
        }
    }

    /** n questions every {@code gap} ticks from unease {@code u0}, each of magnitude {@code mag}; the unease after the last. */
    private static float questions(float u0, float mag, int n, long gap) {
        var body = new Body(u0);
        for (int i = 0; i < n; i++) body.impulse(i * gap, mag, OWNER, true, "question", null, 500);
        return body.unease;
    }

    // ---- the shared bucket --------------------------------------------------------------------------------------------------------------

    @Test void aConstantMagnitudeHabituatesLikeTheOldBucket() {
        var math = new Sweetness();
        assertEquals(4, math.shock(0, 4, OWNER, "wounded", 300).felt(), 1e-5f);
        // The old bucket: h = exp(-dt/tau) after an act, fatigue 0.15 stepped and faded.
        float h = (float) Math.exp(-100 / 300.0), f = .15f * (float) Math.exp(-100 / 2000.0);
        var second = math.shock(100, 4, OWNER, "wounded", 300);
        assertEquals(4 * (1 - h) * (1 - Sweetness.FATIGUE * f), second.felt(), 1e-4f);
        assertEquals(h, second.h(), 1e-5f);
    }

    @Test void aStepUpInTheSameBucketLandsFreshAndAStepDownLandsAtNothing() {
        var up = new Sweetness();
        up.impulse(0, 4, OWNER, true, "question", null, 500, TTL);
        float stepped = up.impulse(0, 10, OWNER, true, "question", null, 500, TTL).felt();
        assertEquals(10 * (1 - 4f / 10) * (1 - Sweetness.FATIGUE * Sweetness.FATIGUE_STEP), stepped, 1e-4f, "only the part above the level is new: " + stepped);
        var down = new Sweetness();
        down.impulse(0, 10, OWNER, true, "question", null, 500, TTL);
        assertEquals(0, down.impulse(0, 4, OWNER, true, "question", null, 500, TTL).felt(), 0, "a softer act right after a hard one adds nothing");
    }

    @Test void oneHandsActHabituatesApartFromAnotherAndASharedActAsAWhole() {
        var math = new Sweetness();
        math.impulse(0, 4, OWNER, true, "wounded", null, 300, TTL);
        assertEquals(4, math.impulse(0, 4, OTHER, true, "wounded", null, 300, TTL).felt(), 1e-5f, "another hand's blow is a fresh bucket");
        math.impulse(0, 4, OWNER, false, "afraid", null, 300, TTL);
        assertTrue(math.impulse(0, 4, OTHER, false, "afraid", null, 300, TTL).felt() < 1, "a shared act is one bucket whoever did it");
        assertEquals(0, math.since(0, OWNER, "wounded"));
        assertEquals(Long.MAX_VALUE, math.since(0, OWNER, "afraid"), "an act without a hand is not keyed by it");
        assertEquals(250, math.since(250, null, "afraid"));
    }

    @Test void aShockedPetHopeIsUsedByTheHandWhateverTheKey() {
        var math = new Sweetness();
        math.relief(0, 20, OWNER, 0, 0, 0);
        float hope = math.hope(0);
        var felt = math.impulse(0, 4, OWNER, false, "lost_accessory", null, 300, TTL);
        assertEquals(4 * (1 + hope), felt.felt(), 1e-3f, "a shared act still carries the hand's contrast");
    }

    @Test void careDampingCountsOneClickAndFadesBack() {
        var math = new Sweetness();
        var first = math.careDamping(0, OWNER, "warm", 200);
        assertEquals(1, first.factor(), 1e-6f);
        assertEquals(0, first.hBefore(), 0);
        var second = math.careDamping(60, OWNER, "warm", 200);
        float h = (float) Math.exp(-60 / 200.0);
        assertEquals(h, second.hBefore(), 1e-5f);
        assertTrue(second.factor() < .35f, "a second click within 3 s is worth a third or less: " + second.factor());
        var later = math.careDamping(60 + 6000, OWNER, "warm", 200);
        assertTrue(later.factor() > .75f, "after five minutes the group is nearly fresh: " + later.factor());
        assertEquals(first.factor(), new Sweetness().careDamping(0, OWNER, "warm", 200).factor(), 0);
    }

    @Test void careClicksNeverNumbTheMind() {
        var math = new Sweetness();
        for (int i = 0; i < 40; i++) math.careDamping(i * 20L, OWNER, "warm", 200);
        assertEquals(0, math.recentFelt(800), 0, "a click is no shock");
    }

    @Test void aLoadForgetsTheBucketsAndTheMarksButNotTheHope() {
        var math = new Sweetness();
        math.relief(0, 20, OWNER, 20, 0, 0);
        math.impulse(0, 27, null, false, "family_died", "kin_loss:a", 300, TTL);
        math.clearTransient();
        assertEquals(Long.MAX_VALUE, math.since(0, null, "family_died"));
        assertEquals(27, math.impulse(0, 27, null, false, "family_died", "kin_loss:a", 300, TTL).felt(), 1e-5f);
        assertTrue(math.hope(0) > 0);
    }

    // ---- the event high-water mark ------------------------------------------------------------------------------------------------------

    @Test void aSecondReportOfTheSameEventIsFeltAsNothing() {
        var math = new Sweetness();
        assertEquals(5, math.impulse(0, 5, OWNER, true, "insulted", "owner_act:x:0", 300, TTL).felt(), 1e-5f);
        assertEquals(0, math.impulse(0, 3, OWNER, true, "afraid", "owner_act:x:0", 300, TTL).felt(), 0, "a smaller report is already credited");
        assertEquals(0, math.impulse(0, 5, OWNER, true, "insulted", "owner_act:x:0", 300, TTL).felt(), 0, "so is an equal one");
    }

    @Test void aLaterLargerStageIsFeltForItsExcessOnly() {
        var math = new Sweetness();
        float dying = math.impulse(0, 6.75f, null, false, "kin_dying", "kin_loss:a", 300, TTL).felt();
        assertEquals(6.75f, dying, 1e-5f);
        float death = math.impulse(10, 27, null, false, "family_died", "kin_loss:a", 300, TTL).felt();
        assertEquals(27 - 6.75f, death, 1e-4f, "the death adds what the dying had not: no habituation against its own earlier stage");
        assertEquals(0, math.impulse(20, 27, null, false, "family_died", "kin_loss:a", 300, TTL).felt(), 0);
    }

    @Test void theMarkIsForgottenAfterItsLifetime() {
        var math = new Sweetness();
        math.impulse(0, 27, null, false, "family_died", "kin_loss:a", 300, TTL);
        assertEquals(0, math.impulse(TTL, 27, null, false, "family_died", "kin_loss:a", 300, TTL).felt(), 0, "still inside it at the last tick");
        assertTrue(math.impulse(TTL + 2, 27, null, false, "family_died", "kin_loss:a", 300, TTL).felt() > 20, "a report after it is a new feeling of the loss");
    }

    @Test void aMarkThatKeepsGrowingStaysForItsLastStage() {
        var math = new Sweetness();
        math.impulse(0, 5, null, false, "a", "e", 300, TTL);
        math.impulse(TTL - 1, 8, null, false, "a", "e", 300, TTL);
        assertEquals(0, math.impulse(2 * TTL - 2, 8, null, false, "a", "e", 300, TTL).felt(), 0, "the lifetime counts from the last credit");
    }

    @Test void differentEventsAreCreditedApart() {
        var math = new Sweetness();
        math.impulse(0, 5, OWNER, true, "insulted", "owner_act:x:0", 300, TTL);
        assertTrue(math.impulse(100, 5, OWNER, true, "insulted", "owner_act:x:100", 300, TTL).felt() > 0);
    }

    @Test void markCapDropsTheOldestEvent() {
        var math = new Sweetness();
        for (int i = 0; i < 40; i++) math.impulse(i, 5, null, false, "a" + i, "e" + i, 300, TTL);
        assertTrue(math.impulse(41, 5, null, false, "a0", "e0", 300, TTL).felt() > 0, "the oldest of 40 marks was dropped (cap 32)");
        assertEquals(0, math.impulse(42, 5, null, false, "a39", "e39", 300, TTL).felt(), 0, "the newest is kept");
    }

    // ---- the multi-death storm ----------------------------------------------------------------------------------------------------------

    @Test void fourDeathsFiveSecondsApartShareOneBucketAndDoNotStackToHundred() {
        var body = new Body(0);
        float total = 0;
        float[] felt = new float[4];
        for (int i = 0; i < 4; i++) { felt[i] = body.impulse(i * 100L, 27, null, false, "family_died", "kin_loss:" + i, 300); total += felt[i]; }
        assertEquals(27, felt[0], 1e-4f);
        assertTrue(felt[1] < felt[0] / 3 && felt[2] < felt[1] + 1 && felt[3] < felt[1] + 1, "later deaths are felt less: " + java.util.Arrays.toString(felt));
        assertEquals(44, body.unease, 1.5f, "the design's 27 / 33.6 / 39.3 / 44.1 climb");
        assertTrue(body.unease < 60, "four deaths in twenty seconds stay below distress: " + body.unease);
        assertTrue(total < 50, "total " + total);
    }

    @Test void theSameFourDeathsInOneBucketPerDeadWouldHaveStackedToHundred() {
        var body = new Body(0);
        for (int i = 0; i < 4; i++) body.impulse(i * 100L, 27, new UUID(0, i), true, "family_died", "kin_loss:" + i, 300);
        assertEquals(100, body.unease, 1e-3f, "keyed by the dead, each death is fresh: the storm the shared key prevents");
    }

    // ---- the repeated question (the numbers the call sites will tune against) ------------------------------------------------------------

    @Test void twelveQuestionsInAMinuteFromAnUneasyPetStayBelowDistressForAMiddlingOne() {
        float middling = questions(37, 10.2f, 12, 100);
        float timid = questions(37, 12.5f, 12, 100);
        float bold = questions(37, 8.1f, 12, 100);
        assertTrue(bold < middling && middling < timid, bold + " " + middling + " " + timid);
        assertTrue(middling < Sweetness.DISTRESS, "middling " + middling);
        assertTrue(timid <= Sweetness.DISTRESS + 1.5f, "timid " + timid);
        assertEquals(54.6f, middling, 1.5f, "the design's table: " + middling);
        assertEquals(59.0f, timid, 1.5f, "the design's table: " + timid);
        assertEquals(50.8f, bold, 1.5f, "the design's table: " + bold);
    }

    @Test void relentlessQuestioningStillBreaksAPet() {
        float breakpoint = Sweetness.breakpoint(50);
        var body = new Body(0);
        int broke = -1;
        for (int i = 0; i < 80 && broke < 0; i++) { body.impulse(i * 600L, 10.2f, OWNER, true, "question", null, 500); if (body.unease >= breakpoint) broke = i + 1; }
        assertEquals(22, broke, 2, "a question every 30 s breaks a middling pet in about ten minutes (design 22 Q): " + broke);
        var spam = new Body(37);
        int spammed = -1;
        for (int i = 0; i < 300 && spammed < 0; i++) { spam.impulse(i * 100L, 10.2f, OWNER, true, "question", null, 500); if (spam.unease >= breakpoint) spammed = i + 1; }
        assertEquals(151, spammed, 10, "every 5 s from 37 it still breaks, after about 12 minutes (design 151 Q): " + spammed);
    }

    @Test void aQuestionThenAnAskGoodDoesNotBeatTheQuestionsAlone() {
        var alone = questions(0, 10.2f, 12, 100);
        var mixed = new Body(0);
        for (int i = 0; i < 12; i++) mixed.impulse(i * 100L, i % 2 == 0 ? 10.2f : 4, OWNER, true, "question", null, 500);
        assertTrue(mixed.unease <= alone + 1e-3f, mixed.unease + " vs " + alone);
    }

    // ---- the event table ----------------------------------------------------------------------------------------------------------------

    @Test void exactlyTheCourseOriginsAreMarkers() {
        for (var e : EmotionEvent.values()) {
            boolean marker = e == EmotionEvent.KIN_DYING || e == EmotionEvent.TREASURE_STOLEN || e == EmotionEvent.DISCIPLINED;
            assertEquals(marker, e.marker(), e.name());
        }
    }

    @Test void everyShockHasAChannelAndATimeConstantAboveZero() {
        for (var e : EmotionEvent.values()) {
            if (e.delta() > 0) {
                assertNotNull(e.channel, e.name() + " has no channel");
                assertTrue(e.tau() > 0, e.name() + " would divide its bucket's fade by 0");
            } else if (e.delta() < 0) assertNull(e.channel, e.name() + " is a relief");
        }
    }

    @Test void theChannelsAreTheDesignsTable() {
        assertEquals(Channel.LOSS, EmotionEvent.FAMILY_DEATH.channel);
        assertEquals(Channel.LOSS, EmotionEvent.BIRTH_LOSS.channel);
        assertEquals(Channel.LOSS, EmotionEvent.ACCESSORY_LOST.channel);
        assertEquals(Channel.LOSS, EmotionEvent.OUSTED.channel);
        assertEquals(Channel.HUMILIATION, EmotionEvent.SOCIAL_HURT.channel);
        assertEquals(Channel.HUMILIATION, EmotionEvent.SUBMITTED.channel);
        assertEquals(Channel.HUMILIATION, EmotionEvent.INSULTED.channel);
        assertEquals(Channel.HUMILIATION, EmotionEvent.REJECTED.channel);
        assertEquals(Channel.HUMILIATION, EmotionEvent.COLD_TREATMENT.channel);
        assertEquals(Channel.PAIN, EmotionEvent.WOUND_DISTRESS.channel);
        assertEquals(Channel.PAIN, EmotionEvent.CHILLED.channel);
        assertEquals(Channel.PAIN, EmotionEvent.SOLE_BURN.channel);
        assertEquals(Channel.PAIN, EmotionEvent.BITTER_TASTE.channel);
        assertEquals(Channel.WITNESS, EmotionEvent.WITNESSED_WOUND.channel);
        assertEquals(Channel.TERROR, EmotionEvent.FRIGHTENED.channel);
        assertEquals(Channel.DREAD, EmotionEvent.SEPARATED.channel);
    }

    @Test void theTimeConstantsAreTheOldCooldownsHalvedAndReliefsKeepTheirs() {
        assertEquals(300, EmotionEvent.FAMILY_DEATH.tau());
        assertEquals(300, EmotionEvent.WOUND_DISTRESS.tau());
        assertEquals(150, EmotionEvent.BITTER_TASTE.tau());
        assertEquals(600, EmotionEvent.SEPARATED.tau());
        assertEquals(200, EmotionEvent.COMFORTED.tau());
        assertEquals(400, EmotionEvent.PLAYED.tau());
        assertEquals(0, EmotionEvent.ACCESSORY_RETURNED.tau(), "a returned accessory is never damped");
    }

    @Test void onlyBlowsWordsAndReliefsAreKeyedByTheirHand() {
        for (var e : EmotionEvent.values()) {
            boolean byHand = e == EmotionEvent.WOUND_DISTRESS || e == EmotionEvent.INSULTED || e.delta() < 0;
            assertEquals(byHand, e.byActor(), e.name());
        }
    }
}
