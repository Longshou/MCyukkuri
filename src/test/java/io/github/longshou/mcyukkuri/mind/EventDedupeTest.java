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
        float impulse(long at, Channel ch, float mag, UUID actor, boolean byActor, String act, String eventId, int tau) {
            advance(at);
            var felt = math.impulse(ch, at, mag, actor, byActor, act, eventId, tau, TTL);
            unease = Math.min(100, unease + felt.felt());
            return felt.felt();
        }
    }

    /** n questions every {@code gap} ticks from unease {@code u0}, each of magnitude {@code mag}; the unease after the last. */
    private static float questions(float u0, float mag, int n, long gap) {
        var body = new Body(u0);
        for (int i = 0; i < n; i++) body.impulse(i * gap, Channel.HUMILIATION, mag, OWNER, true, "question", null, 500);
        return body.unease;
    }

    // ---- the shared bucket --------------------------------------------------------------------------------------------------------------

    @Test void aConstantMagnitudeHabituatesGraduallyByItsChannelCurve() {
        var math = new Sweetness();
        assertEquals(4, math.shock(0, 4, OWNER, "wounded", 300).felt(), 1e-5f);
        float h = Sweetness.STANDARD.step() * (float) Math.exp(-100 / 300.0);
        float f = Sweetness.FATIGUE_STEP * (float) Math.exp(-100 / (double) Sweetness.FATIGUE_TAU);
        var second = math.shock(100, 4, OWNER, "wounded", 300);
        assertEquals(4 * Sweetness.STANDARD.factor(h, f), second.felt(), 1e-4f);
        assertEquals(h, second.h(), 1e-5f);
        assertTrue(second.felt() >= .65f * 4 && second.felt() <= .75f * 4, "second hit keeps ~71%: " + second.felt());
    }

    @Test void aStepUpInTheSameBucketLandsFreshAndAStepDownLandsAtTheFloor() {
        var up = new Sweetness();
        up.impulse(Channel.DREAD, 0, 4, OWNER, true, "question", null, 500, TTL);
        float stepped = up.impulse(Channel.HUMILIATION, 0, 10, OWNER, true, "question", null, 500, TTL).felt();
        float hUp = Sweetness.QUESTION.step() * 4f / 10f;
        assertEquals(10 * Sweetness.QUESTION.factor(hUp, Sweetness.FATIGUE_STEP), stepped, 1e-4f, "step-up lands mostly fresh: " + stepped);
        var down = new Sweetness();
        down.impulse(Channel.HUMILIATION, 0, 10, OWNER, true, "question", null, 500, TTL);
        assertEquals(4 * Sweetness.QUESTION.floor(), down.impulse(Channel.DREAD, 0, 4, OWNER, true, "question", null, 500, TTL).felt(), 1e-4f,
                "a softer act right after a hard one is pinned to the floor");
    }

    @Test void oneHandsActHabituatesApartFromAnotherAndASharedActAsAWhole() {
        var math = new Sweetness();
        math.impulse(Channel.PAIN, 0, 4, OWNER, true, "wounded", null, 300, TTL);
        assertEquals(4, math.impulse(Channel.PAIN, 0, 4, OTHER, true, "wounded", null, 300, TTL).felt(), 1e-5f, "another hand's blow is a fresh bucket");
        math.impulse(Channel.TERROR, 0, 4, OWNER, false, "afraid", null, 300, TTL);
        float sharedSecond = math.impulse(Channel.TERROR, 0, 4, OTHER, false, "afraid", null, 300, TTL).felt();
        assertTrue(sharedSecond < 3f, "a shared act is one bucket whoever did it: " + sharedSecond);
        assertEquals(0, math.since(0, OWNER, "wounded"));
        assertEquals(Long.MAX_VALUE, math.since(0, OWNER, "afraid"), "an act without a hand is not keyed by it");
        assertEquals(250, math.since(250, null, "afraid"));
    }

    @Test void aShockedPetHopeIsUsedByTheHandWhateverTheKey() {
        var math = new Sweetness();
        math.relief(0, 20, OWNER, 0, 0, 0);
        float hope = math.hope(0);
        var felt = math.impulse(Channel.LOSS, 0, 4, OWNER, false, "lost_accessory", null, 300, TTL);
        assertEquals(4 * (1 + hope), felt.felt(), 1e-3f, "a shared act still carries the hand's contrast");
    }

    @Test void careDampingCountsOneClickWeakensGraduallyAndFadesBack() {
        var math = new Sweetness();
        var first = math.careDamping(0, OWNER, "warm", 200);
        assertEquals(1, first.factor(), 1e-6f);
        assertEquals(0, first.hBefore(), 0);
        var second = math.careDamping(60, OWNER, "warm", 200);
        float h = Sweetness.CARE.step() * (float) Math.exp(-60 / 200.0);
        assertEquals(h, second.hBefore(), 1e-5f);
        assertTrue(second.factor() >= .60f && second.factor() <= .75f, "a second click within 3 s keeps 60-75%: " + second.factor());
        float total6 = first.factor() + second.factor();
        for (int i = 2; i < 6; i++) total6 += math.careDamping(i * 60L, OWNER, "warm", 200).factor();
        assertTrue(total6 >= 3.0f && total6 <= 4.0f, "6 quick clicks total 3-4x the first: " + total6);
        var after30s = math.careDamping(300 + 600, OWNER, "warm", 200);
        assertTrue(after30s.factor() >= .45f && after30s.factor() <= .65f, "after 30 s the group recovers halfway: " + after30s.factor());
        var after120s = math.careDamping(300 + 600 + 2400, OWNER, "warm", 200);
        assertTrue(after120s.factor() > .75f, "after two minutes the group is mostly fresh: " + after120s.factor());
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
        math.impulse(Channel.LOSS, 0, 27, null, false, "family_died", "kin_loss:a", 300, TTL);
        math.clearTransient();
        assertEquals(Long.MAX_VALUE, math.since(0, null, "family_died"));
        assertEquals(27, math.impulse(Channel.LOSS, 0, 27, null, false, "family_died", "kin_loss:a", 300, TTL).felt(), 1e-5f);
        assertTrue(math.hope(0) > 0);
    }

    // ---- the event high-water mark ------------------------------------------------------------------------------------------------------

    @Test void aSecondReportOfTheSameEventIsFeltAsNothing() {
        var math = new Sweetness();
        assertEquals(5, math.impulse(Channel.HUMILIATION, 0, 5, OWNER, true, "insulted", "owner_act:x:0", 300, TTL).felt(), 1e-5f);
        assertEquals(0, math.impulse(Channel.TERROR, 0, 3, OWNER, true, "afraid", "owner_act:x:0", 300, TTL).felt(), 0, "a smaller report is already credited");
        assertEquals(0, math.impulse(Channel.HUMILIATION, 0, 5, OWNER, true, "insulted", "owner_act:x:0", 300, TTL).felt(), 0, "so is an equal one");
    }

    @Test void aLaterLargerStageIsFeltForItsExcessOnly() {
        var math = new Sweetness();
        float dying = math.impulse(Channel.LOSS, 0, 6.75f, null, false, "kin_dying", "kin_loss:a", 300, TTL).felt();
        assertEquals(6.75f, dying, 1e-5f);
        float death = math.impulse(Channel.LOSS, 10, 27, null, false, "family_died", "kin_loss:a", 300, TTL).felt();
        assertEquals(27 - 6.75f, death, 1e-4f, "the death adds what the dying had not: no habituation against its own earlier stage");
        assertEquals(0, math.impulse(Channel.LOSS, 20, 27, null, false, "family_died", "kin_loss:a", 300, TTL).felt(), 0);
    }

    @Test void theMarkIsForgottenAfterItsLifetime() {
        var math = new Sweetness();
        math.impulse(Channel.LOSS, 0, 27, null, false, "family_died", "kin_loss:a", 300, TTL);
        assertEquals(0, math.impulse(Channel.LOSS, TTL, 27, null, false, "family_died", "kin_loss:a", 300, TTL).felt(), 0, "still inside it at the last tick");
        assertTrue(math.impulse(Channel.LOSS, TTL + 2, 27, null, false, "family_died", "kin_loss:a", 300, TTL).felt() > 20, "a report after it is a new feeling of the loss");
    }

    @Test void aMarkThatKeepsGrowingStaysForItsLastStage() {
        var math = new Sweetness();
        math.impulse(Channel.PAIN, 0, 5, null, false, "a", "e", 300, TTL);
        math.impulse(Channel.PAIN, TTL - 1, 8, null, false, "a", "e", 300, TTL);
        assertEquals(0, math.impulse(Channel.PAIN, 2 * TTL - 2, 8, null, false, "a", "e", 300, TTL).felt(), 0, "the lifetime counts from the last credit");
    }

    @Test void differentEventsAreCreditedApart() {
        var math = new Sweetness();
        math.impulse(Channel.HUMILIATION, 0, 5, OWNER, true, "insulted", "owner_act:x:0", 300, TTL);
        assertTrue(math.impulse(Channel.HUMILIATION, 100, 5, OWNER, true, "insulted", "owner_act:x:100", 300, TTL).felt() > 0);
    }

    @Test void markCapDropsTheOldestEvent() {
        var math = new Sweetness();
        for (int i = 0; i < 40; i++) math.impulse(Channel.PAIN, i, 5, null, false, "a" + i, "e" + i, 300, TTL);
        assertTrue(math.impulse(Channel.PAIN, 41, 5, null, false, "a0", "e0", 300, TTL).felt() > 0, "the oldest of 40 marks was dropped (cap 32)");
        assertEquals(0, math.impulse(Channel.PAIN, 42, 5, null, false, "a39", "e39", 300, TTL).felt(), 0, "the newest is kept");
    }

    // ---- the multi-death storm (grave losses damp mildly across distinct deaths; same death still counts once) -------------------------

    @Test void fourDistinctDeathsFiveSecondsApartBarelyDampEachOther() {
        var body = new Body(0);
        float total = 0;
        float[] felt = new float[4];
        for (int i = 0; i < 4; i++) { felt[i] = body.impulse(i * 100L, Channel.LOSS, 27, null, false, "family_died", "kin_loss:" + i, 300); total += felt[i]; }
        assertEquals(27, felt[0], 1e-4f);
        assertTrue(felt[1] > .80f * felt[0] && felt[1] < felt[0], "second death keeps most of its weight: " + felt[1]);
        assertTrue(felt[2] > .70f * felt[0] && felt[2] < felt[1], "third death stays heavy: " + felt[2]);
        assertTrue(felt[3] > .60f * felt[0] && felt[3] < felt[2], "fourth death stays above 60% floor: " + felt[3]);
        assertEquals(87.1f, body.unease, 1.5f, "four close-kin deaths climb to the high band (~85+): " + body.unease);
        assertTrue(total > 80 && total < 95, "mildly damped below undamped 108: " + total);
    }

    @Test void theSameFourDeathsInOneBucketPerDeadWouldHaveStackedToHundred() {
        var body = new Body(0);
        for (int i = 0; i < 4; i++) body.impulse(i * 100L, Channel.LOSS, 27, new UUID(0, i), true, "family_died", "kin_loss:" + i, 300);
        assertEquals(100, body.unease, 1e-3f, "keyed by the dead, each death is fresh and hits 100");
    }

    // ---- the repeated question (the numbers the call sites will tune against) ------------------------------------------------------------

    @Test void twelveQuestionsInAMinuteFromAnUneasyPetStayBelowDistressForAMiddlingOne() {
        float middling = questions(37, 10.2f, 12, 100);
        float timid = questions(37, 12.5f, 12, 100);
        float bold = questions(37, 8.1f, 12, 100);
        assertTrue(bold < middling && middling < timid, bold + " " + middling + " " + timid);
        assertTrue(middling < Sweetness.DISTRESS, "middling " + middling);
        assertTrue(timid <= Sweetness.DISTRESS + 1.5f, "timid " + timid);
        assertEquals(55.3f, middling, 1.0f, "retuned question curve: " + middling);
        assertEquals(59.8f, timid, 1.0f, "retuned question curve: " + timid);
        assertEquals(51.2f, bold, 1.0f, "retuned question curve: " + bold);
    }

    @Test void relentlessQuestioningStillBreaksAPet() {
        float breakpoint = Sweetness.breakpoint(50);
        var body = new Body(0);
        int broke = -1;
        for (int i = 0; i < 80 && broke < 0; i++) { body.impulse(i * 600L, Channel.HUMILIATION, 10.2f, OWNER, true, "question", null, 500); if (body.unease >= breakpoint) broke = i + 1; }
        assertEquals(30, broke, 2, "a question every 30 s breaks a middling pet in about fifteen minutes: " + broke);
        var spam = new Body(37);
        int spammed = -1;
        for (int i = 0; i < 300 && spammed < 0; i++) { spam.impulse(i * 100L, Channel.HUMILIATION, 10.2f, OWNER, true, "question", null, 500); if (spam.unease >= breakpoint) spammed = i + 1; }
        assertEquals(170, spammed, 10, "every 5 s from 37 it still breaks, after about fourteen minutes: " + spammed);
    }

    @Test void aQuestionThenAnAskGoodDoesNotBeatTheQuestionsAlone() {
        var alone = questions(0, 10.2f, 12, 100);
        var mixed = new Body(0);
        for (int i = 0; i < 12; i++)
            mixed.impulse(i * 100L, i % 2 == 0 ? Channel.HUMILIATION : Channel.DREAD, i % 2 == 0 ? 10.2f : 4, OWNER, true, "question", null, 500);
        assertTrue(mixed.unease <= alone + 1e-3f, mixed.unease + " vs " + alone);
    }

    // ---- the event table ----------------------------------------------------------------------------------------------------------------

    @Test void exactlyTheCourseOriginsAreMarkers() {
        for (var e : EmotionEvent.values()) {
            boolean marker = e == EmotionEvent.KIN_DYING || e == EmotionEvent.KIN_LOST || e == EmotionEvent.TREASURE_STOLEN
                    || e == EmotionEvent.DISCIPLINED || e == EmotionEvent.CAPSIZED;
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
