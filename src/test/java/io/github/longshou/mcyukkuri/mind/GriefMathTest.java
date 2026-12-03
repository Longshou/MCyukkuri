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
        float edge() { return breakpoint() - MindLife.EDGE; }
        float death(float closeness) { return GriefMath.deathMag(att, sc, bold, closeness); }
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
        float unease;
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
            unease = Math.min(100, unease + felt.felt());
            return felt.felt();
        }
    }

    @Test void singleCloseKinDeathScalesByPersonalityAndCloseness() {
        float stoicClose = STOIC.death(1f);
        float midClose = MIDDLING.death(1f);
        float midParent = MIDDLING.death(.9f);
        float clingClose = CLINGING.death(1f);
        float extremeClose = EXTREME.death(1f);
        assertEquals(44.67f, stoicClose, .1f);
        assertEquals(60f, midClose, .01f);
        assertEquals(52.04f, midParent, .1f);
        assertEquals(74.67f, clingClose, .1f);
        assertEquals(76f, extremeClose, .01f);
        assertTrue(midClose >= 50 && midClose <= 75, "middling close-kin death is clearly high (50-75): " + midClose);
        assertTrue(midParent >= 50 && midParent <= 75, "middling parent death is in 50-75: " + midParent);
        assertTrue(stoicClose < midClose && midClose < clingClose && clingClose <= extremeClose);
        assertTrue(extremeClose < EXTREME.edge(), "a single death alone stays below the break band: " + extremeClose);

        float midDistant = MIDDLING.death(.35f);
        float stoicDistant = STOIC.death(.35f);
        float clingDistant = CLINGING.death(.35f);
        assertTrue(midDistant > 10 && midDistant < 20, "distant kin stays much lower: " + midDistant);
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
        assertEquals(full, body.unease, 1e-3f);
    }

    @Test void bd20OfferingChildLandsHighBelowBreakBandWithoutOnset() {
        UUID parent = new UUID(20, 1);
        String lossId = GriefMath.kinLossId(parent);
        String biteId = GriefMath.offerBiteId(parent);
        for (var profile : new Profile[]{STOIC, MIDDLING, REIMU_AVG, CLINGING, EXTREME}) {
            // 35 s starving (+3) + low health (+1.5) - base ease (-1) = +3.5/min before ASK.
            var body = new Body(0, 3.5f);
            float dm = profile.death(1f);
            float ob = profile.bite();
            body.advance(700);
            float uAsk = body.loss(700, GriefMath.offerAskMag(dm), "offering", lossId);
            float uInsist = body.loss(770, GriefMath.offerInsistMag(dm), "offering", lossId);
            float uGive = body.loss(840, GriefMath.dyingMag(dm, true), "kin_dying", lossId);
            float uDead = body.loss(920, dm, "family_died", lossId);
            assertTrue(uAsk > 0 && uInsist > 0 && uGive > 0 && uDead > 0, profile.name + " stages ascend cleanly");
            float afterDeath = body.unease;
            body.loss(1000, ob, "offering", biteId);
            float afterEat = body.unease;
            // Re-biting the same offered body later adds nothing.
            assertEquals(0, body.loss(1200, ob, "offering", biteId), 0);
            assertTrue(afterEat < profile.breakpoint(),
                    profile.name + " peak " + afterEat + " must stay below breakpoint " + profile.breakpoint());
            assertTrue(afterEat < 88f, profile.name + " peak must never hit 100 or minimum breakpoint: " + afterEat);
            if (profile == MIDDLING || profile == REIMU_AVG) {
                assertTrue(afterDeath >= 55 && afterDeath <= 75, profile.name + " post-death high in range: " + afterDeath);
                assertTrue(afterEat < profile.edge(), profile.name + " stays below edge band " + profile.edge() + ": " + afterEat);
            }
        }
        assertEquals(0, STOIC.bite(), 1e-6f);
        assertEquals(2.25f, MIDDLING.bite(), 1e-4f);
        assertEquals(6f, EXTREME.bite(), 1e-4f);
    }

    @Test void fourCloseKinDeathsInARowPushMiddlingHighAndCanBreakFragile() {
        for (var profile : new Profile[]{STOIC, MIDDLING, CLINGING, EXTREME}) {
            var body = new Body(0, -2f);
            float dm = profile.death(.9f);
            float[] felt = new float[4];
            for (int i = 0; i < 4; i++)
                felt[i] = body.loss(i * 100L, dm, "family_died", GriefMath.kinLossId(new UUID(30, i)));
            assertTrue(felt[1] > .80f * felt[0] && felt[1] < felt[0], profile.name + " 2nd death keeps >80%: " + felt[1] + "/" + felt[0]);
            assertTrue(body.unease >= 95f, profile.name + " 4 close deaths climb into the very high band (~85+): " + body.unease);
            // Sustaining 60 s at home (-2/min) after 4 close-kin deaths still leaves fragile/middling above breakpoint (real consequence).
            body.advance(300 + MindLife.ONSET_TICKS);
            if (profile == CLINGING || profile == EXTREME || profile == MIDDLING)
                assertTrue(body.unease >= profile.breakpoint(), profile.name + " breaks after 4 close-kin deaths: " + body.unease);
        }
        // Four distant-kin deaths in a row stay well below the break band for a middling body.
        var distant = new Body(0, -2f);
        float distMag = MIDDLING.death(.35f);
        for (int i = 0; i < 4; i++)
            distant.loss(i * 100L, distMag, "family_died", GriefMath.kinLossId(new UUID(31, i)));
        assertTrue(distant.unease < Sweetness.DISTRESS, "4 distant-kin deaths stay below distress: " + distant.unease);
    }

    @Test void lateSiblingEatingOfferedBodyWithoutPriorMourningCreditsDeathPlusBiteOnce() {
        UUID parent = new UUID(40, 1);
        String lossId = GriefMath.kinLossId(parent);
        float dm = MIDDLING.death(1f), ob = MIDDLING.bite();
        // Sibling that missed the death gets deathMag + offerBite once.
        var unseen = new Body(0, 0);
        unseen.loss(0, dm + ob, "offering", lossId);
        assertEquals(dm + ob, unseen.unease, 1e-3f);
        assertEquals(0, unseen.loss(100, dm, "family_died", lossId), 0, "finding the body later does not double-count");

        // Sibling that already witnessed the death (eventId credited at dm) only gets the offerBite excess if mourning course ended.
        var witnessed = new Body(0, 0);
        witnessed.loss(0, dm, "family_died", lossId);
        float biteExcess = witnessed.loss(100, dm + ob, "offering", lossId);
        assertEquals(ob, biteExcess, .1f, "only offerBite excess lands when death was already credited");
    }
}
