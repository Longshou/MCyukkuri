package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.mind.Sweetness.Channel;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Magnitude table, single-death multi-stage dedupe, BD-20 offering progression and 4-death storm behaviour for {@link GriefMath}. */
class GriefMathTest {
    private static final long TTL = 24000;

    private record Profile(String name, int att, int sc, int bold) {
        float breakpoint() { return Sweetness.breakpoint(sc); }
        float death(float bond) { return GriefMath.deathMag(att, sc, bold, bond); }
        float bite() { return GriefMath.offerBite(att, sc); }
    }

    private static final Profile STOIC = new Profile("stoic/aloof", 20, 80, 70);
    private static final Profile MIDDLING = new Profile("middling", 50, 50, 50);
    private static final Profile REIMU_AVG = new Profile("reimu_avg", 57, 50, 50);
    private static final Profile CLINGING = new Profile("attached/timid", 85, 25, 25);
    private static final Profile EXTREME = new Profile("extreme_fragile", 90, 10, 10);

    private static final class Body {
        final Sweetness math = new Sweetness();
        final float ratePerMin;
        float unease, lossLoad;
        long clock;

        Body(float unease, float ratePerMin) { this.unease = unease; this.ratePerMin = ratePerMin; }

        void advance(long to) {
            for (; clock + 100 <= to; clock += 100) {
                unease = Math.clamp(unease + ratePerMin * 100f / 1200f, 0, 100);
                math.sample(clock + 100, unease < MindLife.UNEASY);
            }
        }

        float loss(long at, float mag, String act, String eventId) {
            advance(at);
            if (mag <= 0) return 0;
            var felt = math.impulse(Channel.LOSS, at, mag, null, false, act, eventId, GriefMath.LOSS_TAU, TTL);
            lossLoad = Math.min(UneaseLevels.MAX_LOSS_LOAD, lossLoad + felt.felt());
            float delta = UneaseLevels.push(felt.felt() * UneaseLevels.LOSS_SHOCK_SHARE, unease,
                    Math.max(UneaseLevels.LOSS_SHOCK_FLOOR, lossLoad * 1.08f));
            unease = Math.min(100, unease + delta);
            return felt.felt();
        }
    }

    @Test void singleCloseKinDeathScalesByPersonalityAndBond() {
        float stoicClose = STOIC.death(1f);
        float midClose = MIDDLING.death(1f);
        float midParent = MIDDLING.death(.9f);
        float clingClose = CLINGING.death(1f);
        float extremeClose = EXTREME.death(1f);
        assertTrue(stoicClose < midClose && midClose < clingClose && clingClose <= extremeClose,
                stoicClose + " < " + midClose + " < " + clingClose + " <= " + extremeClose);
        assertTrue(midClose >= 60 && midClose <= 85, "middling close-kin death is clearly high: " + midClose);
        assertTrue(midParent >= 50 && midParent < midClose, "parent (.9) scales below mate (1.0): " + midParent);

        float midDistant = MIDDLING.death(.35f);
        float stoicDistant = STOIC.death(.35f);
        float clingDistant = CLINGING.death(.35f);
        assertTrue(midDistant < midParent / 2f, "distant kin stays much lower: " + midDistant);
        assertTrue(stoicDistant < midDistant && midDistant < clingDistant);
        assertEquals(0, MIDDLING.death(0), 0);
    }

    @Test void sameDeathThroughDyingDeathAndRemainsCountsOnce() {
        UUID dead = new UUID(10, 1);
        String id = GriefMath.kinLossId(dead);
        float full = MIDDLING.death(1f);
        var body = new Body(0, 0);
        float dying = body.loss(0, GriefMath.dyingMag(full, false), "kin_dying", id);
        float death = body.loss(80, full, "family_died", id);
        float foundRemains = body.loss(400, full, "family_died", id);
        assertEquals(full * .25f, dying, 1e-4f);
        assertEquals(full * .75f, death, 1e-4f);
        assertEquals(0, foundRemains, 0, "later remains discovery of the same dead kin adds nothing");
        assertEquals(full, body.lossLoad, 1e-3f);
    }

    @Test void bd20OfferingStagesAscendWithoutDoubleCountingAndBiteScalesByTraits() {
        UUID parent = new UUID(20, 1);
        String lossId = GriefMath.kinLossId(parent);
        String biteId = GriefMath.offerBiteId(parent);
        for (var profile : new Profile[]{STOIC, MIDDLING, REIMU_AVG, CLINGING, EXTREME}) {
            var body = new Body(0, 0f);
            float dm = profile.death(1f);
            float ob = profile.bite();
            float uAsk = body.loss(700, GriefMath.offerAskMag(dm), "offering", lossId);
            float uInsist = body.loss(770, GriefMath.offerInsistMag(dm), "offering", lossId);
            float uGive = body.loss(840, GriefMath.dyingMag(dm, true), "kin_dying", lossId);
            float uDead = body.loss(920, dm, "family_died", lossId);
            assertTrue(uAsk > 0 && uInsist > 0 && uGive > 0 && uDead > 0, profile.name + " stages ascend cleanly");
            assertTrue(body.lossLoad > .95f * dm && body.lossLoad <= dm + 1e-2f,
                    profile.name + " single death sums to deathMag (tiny numbness allowed): " + body.lossLoad + "/" + dm);
            body.loss(1000, ob, "cannibal_guilt", biteId);
            assertEquals(0, body.loss(1200, ob, "cannibal_guilt", biteId), 0);
        }
        assertEquals(0, STOIC.bite(), 1e-6f);
        assertEquals(2.25f, MIDDLING.bite(), 1e-4f);
        assertEquals(6f, EXTREME.bite(), 1e-4f);
    }

    @Test void fourCloseKinDeathsPushAboveBreakpointWhileDistantDeathsStayLower() {
        for (var profile : new Profile[]{MIDDLING, CLINGING, EXTREME}) {
            var body = new Body(0, -2f);
            float dm = profile.death(.9f);
            float[] felt = new float[4];
            for (int i = 0; i < 4; i++)
                felt[i] = body.loss(i * 100L, dm, "family_died", GriefMath.kinLossId(new UUID(30, i)));
            assertTrue(felt[1] > .80f * felt[0] && felt[1] < felt[0], profile.name + " 2nd death keeps >80%: " + felt[1] + "/" + felt[0]);
            assertTrue(body.lossLoad >= profile.breakpoint(), profile.name + " 4 close deaths push lossLoad past breakpoint: " + body.lossLoad);
            assertTrue(body.unease >= profile.breakpoint(), profile.name + " 4 close deaths push unease past breakpoint: " + body.unease);
        }
        var distant = new Body(0, -2f);
        float distMag = MIDDLING.death(.35f);
        for (int i = 0; i < 4; i++)
            distant.loss(i * 100L, distMag, "family_died", GriefMath.kinLossId(new UUID(31, i)));
        assertTrue(distant.unease < MIDDLING.breakpoint(), "4 distant-kin deaths stay below breakpoint: " + distant.unease);
    }

    @Test void lateSiblingEatingOfferedBodyWithoutPriorMourningCreditsDeathPlusBiteOnce() {
        UUID parent = new UUID(40, 1);
        String lossId = GriefMath.kinLossId(parent);
        float dm = MIDDLING.death(1f), ob = MIDDLING.bite();
        var unseen = new Body(0, 0);
        unseen.loss(0, dm + ob, "offering", lossId);
        assertEquals(dm + ob, unseen.lossLoad, 1e-3f);
        assertEquals(0, unseen.loss(100, dm, "family_died", lossId), 0, "finding the body later does not double-count");
    }
}
