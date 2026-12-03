package io.github.longshou.mcyukkuri.mind;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** One-click-one-fatigue-step invariants and scaled impulse/dedupe behavior for care damping (wp-care-damping). */
class CareDampingTest {
    private static final UUID OWNER = new UUID(10, 1);
    private static final long TTL = 24000;

    @Test void oneClickAdvancesBucketFatigueExactlyOnce() {
        var math = new Sweetness();
        // Click 1 (DISLIKE): slighted() reads careDamping("scold"), then OperationLife passes factor to impulseWithFactor(mag=5).
        var d1 = math.careDamping(0, OWNER, "scold", 240);
        assertEquals(1f, d1.factor(), 1e-6f);
        var f1 = math.impulseWithFactor(0, 5, d1.factor(), OWNER, "owner_act:o:0", TTL);
        assertEquals(5f, f1.felt(), 1e-5f);
        // Click 2 (60 ticks later): fatigue must be one step (0.15 decayed), and level must still be 1.0 (not overwritten by mag=5).
        var d2 = math.careDamping(60, OWNER, "scold", 240);
        float expectedH = (float) Math.exp(-60 / 240.0);
        float expectedF = Sweetness.FATIGUE_STEP * (float) Math.exp(-60 / (double) Sweetness.FATIGUE_TAU);
        assertEquals(expectedH, d2.hBefore(), 1e-5f, "shock magnitude must not overwrite unit level in care bucket");
        assertEquals(expectedF, d2.fBefore(), 1e-5f, "one click must advance bucket fatigue exactly once, not twice");
        assertEquals((1 - expectedH) * (1 - Sweetness.FATIGUE * expectedF), d2.factor(), 1e-5f);
    }

    @Test void impulseWithFactorDeduplicatesSameEventAndUpgradesLargerStageWithoutTouchingCareBucket() {
        var math = new Sweetness();
        var d1 = math.careDamping(0, OWNER, "scold", 210);
        // COLD_TREATMENT (mag 2) on tick 0
        assertEquals(2f, math.impulseWithFactor(0, 2, d1.factor(), OWNER, "owner_act:o:0", TTL).felt(), 1e-5f);
        // Same-tick PetCare.reprimand (mag 2) on shock bucket "cold" is completely deduped.
        assertEquals(0f, math.impulse(0, 2, OWNER, true, "cold", "owner_act:o:0", 300, TTL).felt(), 0f);
        // Same-tick PetLessons.reprimand (mag 4) on shock bucket "cold" credits only the excess (4 - 2 = 2).
        assertEquals(2f, math.impulse(0, 4, OWNER, true, "cold", "owner_act:o:0", 300, TTL).felt(), 1e-5f);
        // Next scold still sees clean unit level and one fatigue step in "scold".
        var d2 = math.careDamping(60, OWNER, "scold", 210);
        assertEquals((float) Math.exp(-60 / 210.0), d2.hBefore(), 1e-5f);
        assertEquals(Sweetness.FATIGUE_STEP * (float) Math.exp(-60 / (double) Sweetness.FATIGUE_TAU), d2.fBefore(), 1e-5f);
    }

    @Test void impulseWithFactorAppliesBetrayalContrastAndNumbnessAndZeroFactorKeepsHope() {
        var math = new Sweetness();
        math.relief(0, 20, OWNER, 20, 0, 0);
        float hope = math.hope(0);
        assertTrue(hope >= .5f);
        // A zero-factor echo must not consume betrayal hope.
        var zero = math.impulseWithFactor(0, 5, 0f, OWNER, null, TTL);
        assertEquals(0f, zero.felt(), 0f);
        assertEquals(0f, zero.hope(), 0f);
        assertEquals(hope, math.hope(0), 1e-6f);
        // A real scaled shock consumes hope and applies contrast.
        var hit = math.impulseWithFactor(0, 5, .5f, OWNER, "owner_act:o:0", TTL);
        assertEquals(5 * (1 + hope) * .5f, hit.felt(), 1e-4f);
        assertEquals(hope, hit.hope(), 1e-6f);
        assertEquals(0f, math.hope(0), 1e-6f);
        assertEquals(hit.felt(), math.recentFelt(0), 1e-4f);
    }

    @Test void sixFlicksThreeSecondsApartDiminishFearToDesignTable() {
        var math = new Sweetness();
        // Middling resistance 50: base 12 * (1.25 - 0.5 * ramp(50, 35, 70)) = 12.4286.
        double raw = 12 * (1.25 - .5 * ((50 - 35.0) / (70 - 35.0)));
        int[] gains = new int[6];
        int total = 0;
        for (int i = 0; i < 6; i++) {
            float factor = math.careDamping(i * 60L, OWNER, "blow", 300).factor();
            gains[i] = (int) Math.round(raw * factor);
            total += gains[i];
        }
        assertArrayEquals(new int[] {12, 2, 2, 1, 1, 1}, gains);
        assertEquals(19, total);
        // Separate bucket: "scold" is still fresh right after 6 flicks.
        assertEquals(1f, math.careDamping(300, OWNER, "scold", 210).factor(), 1e-6f);
    }

    @Test void sixScoldsThreeSecondsApartDiminishFearAndUneaseSmoothly() {
        var math = new Sweetness();
        int[] fears = new int[6];
        float[] felts = new float[6];
        for (int i = 0; i < 6; i++) {
            long t = i * 60L;
            float factor = math.careDamping(t, OWNER, "scold", 210).factor();
            fears[i] = Math.round(8 * factor);
            felts[i] = math.impulseWithFactor(t, 2, factor, OWNER, "owner_act:o:" + t, TTL).felt();
        }
        assertEquals(8, fears[0]);
        assertTrue(fears[0] > fears[1] && fears[5] <= fears[1]);
        assertEquals(2f, felts[0], 1e-5f);
        for (int i = 1; i < 6; i++) assertTrue(felts[i] < felts[i - 1], "scold " + i + " must diminish: " + felts[i]);
        assertTrue(felts[5] > 0 && felts[5] < .3f, "sixth scold felt=" + felts[5]);
        // recentlyScolded window: within 240 ticks of last scold (t=300).
        assertTrue(math.since(500, OWNER, "scold") < 240);
        assertFalse(math.since(540, OWNER, "scold") < 240);
    }

    @Test void warmBucketSharedAcrossRubAndPraiseAndRecoversOverTime() {
        var math = new Sweetness();
        int closeness = 0;
        float relief = 0;
        for (int i = 0; i < 6; i++) {
            float factor = math.careDamping(i * 100L, OWNER, "warm", 240).factor();
            closeness += Math.round(3 * factor);
            relief += 3 * factor;
        }
        assertTrue(closeness >= 6 && closeness <= 8, "6 rubs closeness=" + closeness);
        assertTrue(relief >= 5.5f && relief <= 7.0f, "6 rubs unease relief=" + relief);
        // Praise right after rub shares the same "warm" bucket.
        assertTrue(math.careDamping(540, OWNER, "warm", 240).factor() < .2f);
        // After 5 minutes quiet, the warm group is nearly fresh again.
        assertTrue(math.careDamping(540 + 6000, OWNER, "warm", 240).factor() > .8f);
    }

    @Test void sameTickOwnerBlowDeduplicatesFrightenedAndReprimands() {
        var math = new Sweetness();
        math.relief(0, 20, OWNER, 20, 0, 0);
        float hope = math.hope(0);
        // Reactions.struck: FRIGHTENED (mag 3, byActor=false, actor=OWNER) keeps betrayal contrast.
        var fright = math.impulse(0, 3, OWNER, false, "afraid", "owner_act:o:0", 300, TTL);
        assertEquals(3 * (1 + hope), fright.felt(), 1e-3f);
        assertEquals(hope, fright.hope(), 1e-6f);
        // Same-tick PetCare.reprimand (mag 4) credits excess 1 only; PetLessons.reprimand (mag 10) credits excess 6 only.
        assertEquals(1f, math.impulse(0, 4, OWNER, true, "wounded", "owner_act:o:0", 300, TTL).felt(), 1e-4f);
        assertEquals(6f, math.impulse(0, 10, OWNER, true, "wounded", "owner_act:o:0", 300, TTL).felt(), 1e-4f);
        assertEquals(0f, math.impulse(0, 4, OWNER, true, "wounded", "owner_act:o:0", 300, TTL).felt(), 0f);
    }
}
