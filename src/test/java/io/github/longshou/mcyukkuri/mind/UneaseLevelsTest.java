package io.github.longshou.mcyukkuri.mind;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.entity.SpeciesProfile;
import io.github.longshou.mcyukkuri.life.ActivityClock;
import io.github.longshou.mcyukkuri.mind.Sweetness.Channel;
import io.github.longshou.mcyukkuri.mind.UneaseLevels.LossContext;
import io.github.longshou.mcyukkuri.mind.UneaseLevels.Traits;
import io.github.longshou.mcyukkuri.social.Bonds.Closeness;
import io.github.longshou.mcyukkuri.mind.GriefVow.Lost;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Pure simulation tests for the unified unease rule (user 12-30, {@link UneaseLevels}):
 * every cause pushes by {@code push x (1 - unease/level)}, non-emotional causes never break a body,
 * emotional blows and helplessness multiply and linger over days, and every required scenario outcome holds.
 */
class UneaseLevelsTest {
    private static final int SAMPLE = 100;
    private static final float PER_SAMPLE = SAMPLE / 1200f;
    private static final int DAY = ActivityClock.DAY_TICKS;
    private static final long TTL = 24_000L;

    private record Wild(int att, int sc, int bold, int friend, int intel) {
        Traits traits(boolean baby, boolean juv) { return new Traits(sc, bold, att, baby, juv, !baby && !juv); }
        float bp() { return Sweetness.breakpoint(sc); }
    }

    private static int drawStat(Random rng) {
        return Math.clamp((int) Math.round(50 + 15 * rng.nextGaussian()), 10, 90);
    }

    private static Wild wild(Random rng) {
        return new Wild(drawStat(rng), drawStat(rng), drawStat(rng), drawStat(rng), drawStat(rng));
    }

    private record Cause(String name, float rate) {}
    private record Blow(int tick, float bond, float livingBy, float torture, boolean carerGone) {}
    private record Shock(int tick, String act, float mag) {}

    private record Outcome(boolean ill, float peak) {}

    private static Outcome simulate(Wild w, int days, boolean baby, boolean juv, boolean atHome,
                                    boolean lonely, boolean lostParent, boolean hasKinLeft, boolean hasYoung,
                                    boolean hasNewCarer, int carerAtTick, float extraEase,
                                    List<Cause> causes, List<Blow> blows, List<Shock> shocks) {
        var traits = w.traits(baby, juv);
        var math = new Sweetness();
        float u = 0f, lossLoad = 0f, bp = w.bp(), peak = 0f;
        int breaking = 0, aloneTicks = 0, bi = 0, si = 0;
        boolean carer = hasNewCarer;
        int grace = Loneliness.graceTicks(new io.github.longshou.mcyukkuri.social.Temperament(w.intel, w.friend, w.bold, w.att, w.sc));
        float ageWeight = baby || juv ? 1f : 0f;
        for (int tick = 0; tick < days * DAY; tick += SAMPLE) {
            if (carerAtTick >= 0 && tick >= carerAtTick) carer = true;
            while (bi < blows.size() && blows.get(bi).tick <= tick) {
                var b = blows.get(bi++);
                float h = UneaseLevels.helplessness(baby, false, false, false, b.carerGone && !carer);
                float mag = UneaseLevels.emotionalBlow(b.bond, w.att, w.sc, w.bold, b.livingBy, h, b.torture);
                var felt = math.impulse(Channel.LOSS, tick, mag, null, false, "family_died", "loss:" + bi, GriefMath.LOSS_TAU, TTL);
                lossLoad = Math.min(UneaseLevels.MAX_LOSS_LOAD, lossLoad + felt.felt());
                float shockLvl = Math.max(UneaseLevels.LOSS_SHOCK_FLOOR, lossLoad * 1.08f);
                u = Math.clamp(u + UneaseLevels.push(felt.felt() * UneaseLevels.LOSS_SHOCK_SHARE, u, shockLvl), 0f, 100f);
            }
            while (si < shocks.size() && shocks.get(si).tick <= tick) {
                var s = shocks.get(si++);
                float lvl = UneaseLevels.level(s.act, traits);
                u = Math.clamp(u + UneaseLevels.push(s.mag, u, lvl), 0f, 100f);
            }
            int tod = tick % DAY;
            boolean sleeping = ActivityClock.restTime(SpeciesProfile.Ecology.WILD, tod >= ActivityClock.PET_SLEEP_START, tod, 0.0);
            float hNow = UneaseLevels.helplessness(baby, false, false, false, !carer && (baby && bi > 0));
            var ctx = new LossContext(hNow, hasKinLeft || hasYoung, hasYoung, carer, carer && extraEase > 0f);
            lossLoad = UneaseLevels.decayLossLoad(lossLoad, SAMPLE, ctx);
            float net = 0f;
            for (var c : causes) net += UneaseLevels.push(c.rate, u, UneaseLevels.level(c.name, traits));
            if (lostParent && !sleeping) net += UneaseLevels.push(4.2f, u, UneaseLevels.level("lost_parent", traits));
            if (lonely && !carer && !sleeping) {
                aloneTicks += SAMPLE;
                if (aloneTicks > grace) {
                    net += UneaseLevels.push(UneaseLevels.lonelyRate(traits, aloneTicks, grace, ageWeight), u, UneaseLevels.lonelyLevel(traits));
                }
            }
            if (lossLoad > 0.5f) {
                float eff = UneaseLevels.lossLevel(lossLoad, ctx);
                net += UneaseLevels.push(UneaseLevels.lossRate(eff), u, eff);
            }
            boolean lonelyHold = lonely && !carer && aloneTicks > grace && sleeping;
            net -= 1f;
            if (sleeping && !lonelyHold) net -= 1f;
            if (lonelyHold) net += 1f;
            if (atHome && !lonely && !lonelyHold) net -= 1f;
            net -= extraEase;
            u = Math.clamp(u + net * PER_SAMPLE, 0f, 100f);
            peak = Math.max(peak, u);
            boolean eased = sleeping || carer || extraEase > 0f;
            for (int k = 0; k < SAMPLE; k++) {
                breaking = NonYukkuriCourse.stepBreakingTicks(breaking, false, u, bp, eased, net);
                if (breaking >= MindLife.ONSET_TICKS) return new Outcome(true, peak);
            }
        }
        return new Outcome(false, peak);
    }

    private static float rate(int n, java.util.function.Function<Wild, Outcome> fn) {
        var rng = new Random(42L);
        int ill = 0;
        for (int i = 0; i < n; i++) if (fn.apply(wild(rng)).ill) ill++;
        return ill / (float) n;
    }

    @Test void pushRuleDiminishesAndStopsAtLevelAndHealthyAdultsAreNeverUnable() {
        assertEquals(10f, UneaseLevels.push(10f, 0f, 50f), 1e-5f);
        assertEquals(5f, UneaseLevels.push(10f, 25f, 50f), 1e-5f);
        assertEquals(0f, UneaseLevels.push(10f, 50f, 50f), 1e-5f);
        assertEquals(0f, UneaseLevels.push(10f, 70f, 50f), 1e-5f);
        // Healthy grown one is never unable even with carer gone.
        assertEquals(1f, UneaseLevels.helplessness(false, false, false, false, true), 1e-6f);
        // Baby, crippled, blind, held-fast multiply only when carer is gone.
        assertEquals(1f, UneaseLevels.helplessness(true, true, true, true, false), 1e-6f);
        assertTrue(UneaseLevels.helplessness(true, false, false, false, true) > 1.3f);
        assertTrue(UneaseLevels.helplessness(false, true, false, false, true) > 1.25f);
        assertTrue(UneaseLevels.helplessness(false, false, true, false, true) > 1.2f);
        assertTrue(UneaseLevels.helplessness(false, false, false, true, true) > 1.25f);
        assertTrue(UneaseLevels.helplessness(true, true, true, true, true) <= UneaseLevels.MAX_HELPLESSNESS);
    }

    @Test void nonEmotionalCausesNeverBreakAndLandInExpectedBands() {
        int n = 400;
        assertEquals(0f, rate(n, w -> simulate(w, 5, false, false, false, false, false, false, false, false, -1, 0f,
                List.of(new Cause("starving", 8f)), List.of(), List.of())), "hungry healthy adult never ill");
        assertEquals(0f, rate(n, w -> simulate(w, 5, false, false, false, false, false, false, false, false, -1, 0f,
                List.of(new Cause("starving", 8f), new Cause("injury", 5f), new Cause("health_loss", 2.5f),
                        new Cause("sickness", 1.5f), new Cause("cold", 1.5f), new Cause("rain", 2.5f),
                        new Cause("stench", 5f), new Cause("waste", .8f), new Cause("homeless", .5f)),
                List.of(), List.of())), "combined discomforts never break");
        assertEquals(0f, rate(n, w -> simulate(w, 5, false, false, false, false, false, false, false, false, -1, 0f,
                List.of(), List.of(), List.of())), "lone adult never ill");
        assertEquals(0f, rate(n, w -> simulate(w, 5, false, false, false, false, false, false, false, false, -1, 0f,
                List.of(new Cause("stench", 5.5f), new Cause("corpse", 1.5f), new Cause("waste", .8f)),
                List.of(), List.of())), "stench never breaks");
        assertEquals(0f, rate(n, w -> simulate(w, 6, false, true, false, true, false, false, false, false, -1, 0f,
                List.of(), List.of(), List.of())), "juvenile alone never breaks");
        assertEquals(0f, rate(n, w -> simulate(w, 1, true, false, false, true, true, false, false, false, -1, 0f,
                List.of(), List.of(), List.of())), "baby parents out for a day never breaks");

        var blows = new java.util.ArrayList<Shock>();
        for (int i = 0; i < 100; i++) blows.add(new Shock(i * 100, "wounded", 5f));
        assertEquals(0f, rate(n, w -> simulate(w, 1, false, false, false, false, false, false, false, false, -1, 0f,
                List.of(), List.of(), blows)), "blows alone anguish, never illness");

        var namings = new java.util.ArrayList<Shock>();
        for (int i = 0; i < 12; i++) namings.add(new Shock(i * 100, "renamed", 25f));
        assertEquals(0f, rate(n, w -> simulate(w, 1, true, false, false, false, false, false, false, false, -1, 0f,
                List.of(), List.of(), namings)), "repeated naming never breaks");

        // Rough level bands for a middling body.
        var mid = new Wild(50, 50, 50, 50, 50);
        float hungryPeak = simulate(mid, 2, false, false, false, false, false, false, false, false, -1, 0f,
                List.of(new Cause("starving", 8f)), List.of(), List.of()).peak;
        float stenchPeak = simulate(mid, 2, false, false, false, false, false, false, false, false, -1, 0f,
                List.of(new Cause("stench", 5.5f)), List.of(), List.of()).peak;
        float juvPeak = simulate(mid, 4, false, true, false, true, false, false, false, false, -1, 0f,
                List.of(), List.of(), List.of()).peak;
        assertTrue(stenchPeak >= 30f && stenchPeak <= 50f, "stenchPeak=" + stenchPeak);
        assertTrue(hungryPeak >= 60f && hungryPeak <= 80f, "hungryPeak=" + hungryPeak);
        assertTrue(juvPeak >= 50f && juvPeak <= 65f, "juvPeak=" + juvPeak);
    }

    @Test void babyLostManyDaysAndEmotionalBlowOutcomesMatchTargets() {
        int n = 1000;
        float bondParent = Closeness.bondStrength(Lost.MOTHER, false, 25);
        float bondMate = Closeness.bondStrength(Lost.PARTNER, false, 25);
        float bondChild = Closeness.bondStrength(Lost.CHILD, false, 25);

        float babyLost = rate(n, w -> simulate(w, 10, true, false, false, true, true, false, false, false, -1, 0f,
                List.of(), List.of(), List.of()));
        assertTrue(babyLost >= 0.02f && babyLost <= 0.10f, "babyLost 10d=" + babyLost);

        float babyOrphanAlone = rate(n, w -> simulate(w, 5, true, false, false, true, false, false, false, false, -1, 0f,
                List.of(), List.of(new Blow(100, bondParent, 1.15f, 1f, false), new Blow(200, bondParent, 1.15f, 1f, true)), List.of()));
        float babyOrphanTakenIn = rate(n, w -> simulate(w, 5, true, false, false, false, false, true, false, true, 1000, 1.6f,
                List.of(), List.of(new Blow(100, bondParent, 1.15f, 1f, false), new Blow(200, bondParent, 1.15f, 1f, true)), List.of()));
        assertTrue(babyOrphanAlone >= 0.45f, "orphan baby alone often ill: " + babyOrphanAlone);
        assertTrue(babyOrphanTakenIn < 0.20f && babyOrphanTakenIn < babyOrphanAlone, "taken-in orphan mostly recovers: " + babyOrphanTakenIn);

        float adultMateAlone = rate(n, w -> simulate(w, 5, false, false, true, false, false, false, false, false, -1, 0f,
                List.of(), List.of(new Blow(100, bondMate, 1.15f, 1f, false)), List.of()));
        float adultMateWithYoung = rate(n, w -> simulate(w, 5, false, false, true, false, false, true, true, false, -1, 0f,
                List.of(), List.of(new Blow(100, bondMate, 1.15f, 1f, false)), List.of()));
        assertTrue(adultMateAlone > 0.02f && adultMateAlone < 0.45f, "some adults break losing mate: " + adultMateAlone);
        assertTrue(adultMateWithYoung < 0.08f && adultMateWithYoung < adultMateAlone, "with young left rarely breaks: " + adultMateWithYoung);

        float wholeFamily = rate(n, w -> simulate(w, 5, false, false, true, false, false, false, false, false, -1, 0f,
                List.of(), List.of(
                        new Blow(100, bondMate, 1.15f, 1f, false),
                        new Blow(1200, bondChild, 1.0f, 1f, false),
                        new Blow(2400, bondChild, 1.0f, 1f, false)), List.of()));
        assertTrue(wholeFamily >= 0.70f, "whole family lost likely breaks: " + wholeFamily);

        var rng = new Random(42L);
        int mothers = 0, illMothers = 0;
        for (int i = 0; i < 4000; i++) {
            var w = wild(rng);
            if (w.att < 65 || w.friend < 55) continue;
            mothers++;
            if (simulate(w, 5, false, false, true, false, false, false, false, false, -1, 0f,
                    List.of(), List.of(new Blow(100, bondChild, 1.0f, 1.45f, false)), List.of()).ill) illMothers++;
        }
        float lovingRate = illMothers / (float) mothers;
        assertTrue(lovingRate >= 0.65f, "loving mother seeing child tortured to death likely breaks: " + lovingRate);
    }
}
