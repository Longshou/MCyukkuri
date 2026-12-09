package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.mind.Sweetness.Channel;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Graded wound magnitudes, flick-to-strike escalation, same-tick blow dedupe and relentless-beating break (wp-wound-damping). */
class WoundDampingTest {
    private static final UUID OWNER = new UUID(20, 1), MOB = new UUID(20, 2);
    private static final long TTL = 24000;

    @Test void woundMagnitudeGradesFlickPinStrikeAndHeavyBlows() {
        assertEquals(3f, EmotionEvent.woundMagnitude(0f), 1e-6f);
        assertEquals(3f, EmotionEvent.woundMagnitude(.5f), 1e-6f, "flick (0.5) -> 3");
        assertEquals(4f, EmotionEvent.woundMagnitude(1.0f), 1e-6f, "pin (1.0) -> 4");
        assertEquals(5f, EmotionEvent.woundMagnitude(1.5f), 1e-6f, "strike (1.5) -> 5");
        assertEquals(7f, EmotionEvent.woundMagnitude(2.5f), 1e-6f, "heavy blow (2.5) -> 7");
        assertEquals(7f, EmotionEvent.woundMagnitude(6.0f), 1e-6f, "clamped at 7");
    }

    @Test void woundEventIdSeparatesHumanNonHumanAndNullAttackers() {
        assertEquals("owner_act:" + OWNER + ":100", EmotionEvent.woundEventId(true, OWNER, 100));
        assertEquals("hit:" + MOB + ":100", EmotionEvent.woundEventId(false, MOB, 100));
        assertNull(EmotionEvent.woundEventId(false, null, 100));
        assertNull(EmotionEvent.woundEventId(true, null, 100));
    }

    @Test void flickToStrikeToHeavyEscalatesCleanlyWhileRepeatsDiminish() {
        // Immediate flick -> strike escalation in the same "wounded" bucket.
        var esc = new Sweetness();
        float f0 = esc.impulse(Channel.PAIN, 0, EmotionEvent.woundMagnitude(.5f), OWNER, true, "wounded",
                EmotionEvent.woundEventId(true, OWNER, 0), 300, TTL).felt();
        assertEquals(3f, f0, 1e-5f);
        var strikeAfterFlick = esc.impulse(Channel.PAIN, 60, EmotionEvent.woundMagnitude(1.5f), OWNER, true, "wounded",
                EmotionEvent.woundEventId(true, OWNER, 60), 300, TTL);
        // Compare against a second flick at the same dt=60.
        var repeatFlick = new Sweetness();
        repeatFlick.impulse(Channel.PAIN, 0, EmotionEvent.woundMagnitude(.5f), OWNER, true, "wounded",
                EmotionEvent.woundEventId(true, OWNER, 0), 300, TTL);
        var secondFlick = repeatFlick.impulse(Channel.PAIN, 60, EmotionEvent.woundMagnitude(.5f), OWNER, true, "wounded",
                EmotionEvent.woundEventId(true, OWNER, 60), 300, TTL);
        assertTrue(strikeAfterFlick.h() < secondFlick.h(), "step-up sees lower h: " + strikeAfterFlick.h() + " vs " + secondFlick.h());
        assertTrue(strikeAfterFlick.felt() > 3.6f && strikeAfterFlick.felt() > secondFlick.felt() * 1.7f,
                "strike after flick lands much fresher: " + strikeAfterFlick.felt() + " vs " + secondFlick.felt());
        float heavyAfterFlickStrike = esc.impulse(Channel.PAIN, 120, EmotionEvent.woundMagnitude(2.5f), OWNER, true, "wounded",
                EmotionEvent.woundEventId(true, OWNER, 120), 300, TTL).felt();
        assertTrue(heavyAfterFlickStrike > strikeAfterFlick.felt(),
                "flick -> strike -> heavy escalates on each step: " + f0 + " -> " + strikeAfterFlick.felt() + " -> " + heavyAfterFlickStrike);

        // Six flicks 3 s apart weaken gradually, then a strike steps up above the sixth flick, then a heavy blow beats the strike floor.
        var seq = new Sweetness();
        float[] flicks = new float[6];
        float sum = 0;
        for (int i = 0; i < 6; i++) {
            long t = i * 60L;
            flicks[i] = seq.impulse(Channel.PAIN, t, EmotionEvent.woundMagnitude(.5f), OWNER, true, "wounded",
                    EmotionEvent.woundEventId(true, OWNER, t), 300, TTL).felt();
            sum += flicks[i];
        }
        assertEquals(3f, flicks[0], 1e-5f);
        assertTrue(flicks[1] >= .60f * flicks[0] && flicks[1] <= .75f * flicks[0], "2nd flick keeps 60-75%: " + flicks[1]);
        for (int i = 1; i < 6; i++) assertTrue(flicks[i] < flicks[i - 1], "flick " + i + " must diminish");
        assertTrue(sum >= 3f * flicks[0] && sum <= 4f * flicks[0], "6 flicks total 3-4x: " + sum);

        float strikeAfterSix = seq.impulse(Channel.PAIN, 360, EmotionEvent.woundMagnitude(1.5f), OWNER, true, "wounded",
                EmotionEvent.woundEventId(true, OWNER, 360), 300, TTL).felt();
        assertTrue(strikeAfterSix > flicks[5] * 1.8f, "strike after 6 flicks steps up sharply: " + strikeAfterSix + " vs " + flicks[5]);

        float heavyAfterStrike = seq.impulse(Channel.PAIN, 420, EmotionEvent.woundMagnitude(2.5f), OWNER, true, "wounded",
                EmotionEvent.woundEventId(true, OWNER, 420), 300, TTL).felt();
        assertTrue(heavyAfterStrike > strikeAfterSix && heavyAfterStrike >= 7f * Sweetness.STANDARD.floor() - 1e-4f,
                "heavy blow after fatigued strike still climbs above strike and hits its own 7*floor: " + heavyAfterStrike + " vs " + strikeAfterSix);
    }

    @Test void sameTickHumanBlowDeduplicatesFrightenedAndReprimand() {
        // Real call order: BodyLife.onHurt (WOUND_DISTRESS) runs first, then ThreatReaction.struck (FRIGHTENED), then PetCare/PetLessons.reprimand.
        var math = new Sweetness();
        math.relief(0, 20, OWNER, 20, 0, 0);
        float hope = math.hope(0);
        assertTrue(hope >= .5f);

        String flickId = EmotionEvent.woundEventId(true, OWNER, 0);
        var wound = math.impulse(Channel.PAIN, 0, EmotionEvent.woundMagnitude(.5f), OWNER, true, "wounded", flickId, 300, TTL);
        assertEquals(3f * (1 + hope), wound.felt(), 1e-3f, "wound carries betrayal contrast once");
        assertEquals(hope, wound.hope(), 1e-6f);
        assertEquals(0f, math.hope(0), 1e-6f);

        // ThreatReaction.struck: FRIGHTENED (mag 3) on the same owner_act id is completely deduped.
        var fright = math.impulse(Channel.TERROR, 0, EmotionEvent.FRIGHTENED.delta(), OWNER, false, "afraid", flickId, 300, TTL);
        assertEquals(Sweetness.Felt.ZERO, fright, "same-tick FRIGHTENED after flick must dedupe to zero");

        // Same-tick PetCare.reprimand (mag 4) credits only the 4 - 3 = 1 excess; PetLessons.reprimand (mag 10) credits 10 - 4 = 6.
        assertEquals(1f, math.impulse(Channel.PAIN, 0, 4f, OWNER, true, "wounded", flickId, 300, TTL).felt(), 1e-4f);
        assertEquals(6f, math.impulse(Channel.PAIN, 0, 10f, OWNER, true, "wounded", flickId, 300, TTL).felt(), 1e-4f);
        assertEquals(Sweetness.Felt.ZERO, math.impulse(Channel.PAIN, 0, 4f, OWNER, true, "wounded", flickId, 300, TTL));

        // On a strike (mag 5), both FRIGHTENED (3) and PetCare.reprimand (4) dedupe completely to zero.
        var strikeMath = new Sweetness();
        String strikeId = EmotionEvent.woundEventId(true, OWNER, 100);
        assertEquals(5f, strikeMath.impulse(Channel.PAIN, 100, EmotionEvent.woundMagnitude(1.5f), OWNER, true, "wounded", strikeId, 300, TTL).felt(), 1e-5f);
        assertEquals(Sweetness.Felt.ZERO, strikeMath.impulse(Channel.TERROR, 100, EmotionEvent.FRIGHTENED.delta(), OWNER, false, "afraid", strikeId, 300, TTL));
        assertEquals(Sweetness.Felt.ZERO, strikeMath.impulse(Channel.PAIN, 100, 4f, OWNER, true, "wounded", strikeId, 300, TTL));
        assertEquals(5f, strikeMath.impulse(Channel.PAIN, 100, 10f, OWNER, true, "wounded", strikeId, 300, TTL).felt(), 1e-4f,
                "lesson reprimand (10) adds only excess 5 over strike (5)");
    }

    @Test void nonHumanHitUsesOwnEventIdAndBucketApartFromHumanOwner() {
        var math = new Sweetness();
        String humanId = EmotionEvent.woundEventId(true, OWNER, 0);
        String mobId = EmotionEvent.woundEventId(false, MOB, 0);
        assertEquals(3f, math.impulse(Channel.PAIN, 0, EmotionEvent.woundMagnitude(.5f), OWNER, true, "wounded", humanId, 300, TTL).felt(), 1e-5f);
        assertEquals(5f, math.impulse(Channel.PAIN, 0, EmotionEvent.woundMagnitude(1.5f), MOB, true, "wounded", mobId, 300, TTL).felt(), 1e-5f,
                "non-human hit on the same tick has its own bucket and hit: event id");
        assertEquals(Sweetness.Felt.ZERO, math.impulse(Channel.PAIN, 0, EmotionEvent.woundMagnitude(1.5f), MOB, true, "wounded", mobId, 300, TTL),
                "duplicate same-tick report for the same non-human attacker dedupes");
    }

    @Test void longRelentlessBeatingStillBreaksAPet() {
        float breakpoint = Sweetness.breakpoint(50);
        assertTrue(blowsToBreak(1.5f, 60, breakpoint) > 0, "sustained strikes every 3 s break a middling pet");
        int flicks = blowsToBreak(.5f, 60, breakpoint);
        int strikes = blowsToBreak(1.5f, 60, breakpoint);
        assertTrue(flicks > strikes && strikes > 20, "flicks break slower than strikes (" + flicks + " vs " + strikes + "), neither instant");
    }

    private static int blowsToBreak(float loss, long gap, float breakpoint) {
        var math = new Sweetness();
        float unease = 0;
        long clock = 0;
        float mag = EmotionEvent.woundMagnitude(loss);
        for (int i = 0; i < 400; i++) {
            long at = i * gap;
            for (; clock + 100 <= at; clock += 100) {
                unease = Math.clamp(unease - 2f * 100 / 1200, 0, 100);
                math.sample(clock + 100, unease < MindLife.UNEASY);
            }
            String id = EmotionEvent.woundEventId(true, OWNER, at);
            unease = Math.min(100, unease + math.impulse(Channel.PAIN, at, mag, OWNER, true, "wounded", id, 300, TTL).felt());
            if (unease >= breakpoint) return i + 1;
        }
        return -1;
    }
}
