package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.perception.Sight;

/**
 * Pure sleep-depth, waking-daze, approach-disturbance and arousal-weighed sleep drive math (no Minecraft types).
 * Shared by {@link YukkuriLife}, {@link NeedDesire}, {@code CommandMath} and {@code StruckResponse}.
 */
public final class SleepWakeMath {
    private SleepWakeMath() {}

    /** Why a sleeper woke up (or reacted to a disturbance). */
    public enum WakeCause { DAMAGE, ALARM, APPROACH, SCOLD, PEER, DANGER, ENVIRONMENT }

    /** How a sleeper responds to someone coming near while it sleeps. */
    public enum ApproachOutcome { SLEEP_ON, TWITCH, HALF_AWAKE, START_UP }

    /** Duration and speed multiplier of waking grogginess/daze (ticks == 0 means snapped straight awake). */
    public record Daze(int ticks, double speedScale, double depth) {
        public boolean snapped() { return ticks <= 0; }
    }

    /** Result of evaluating an approaching person against a sleeper's depth, temper, habituation and guard. */
    public record ApproachResult(ApproachOutcome outcome, String reason, double score,
                                 double depth, double habituation, double guard) {}

    /** Below this weighed desire score, an aroused or threatened body stays awake instead of offering sleep. */
    public static final double SLEEP_ENTRY_FLOOR = 20.0;

    /** Minimum ticks of a gentle half-awake glance or a startled wake from a non-harm approach. */
    public static final int HALF_AWAKE_TICKS = 22;

    /**
     * Current sleep depth in [0, 1]. Drugged sleep is 1.0; falling asleep ramps up gently;
     * stretched night sleep oscillates smoothly in moderate-deep sleep instead of collapsing to 0.
     */
    public static double depth(int sleptTicks, int sleepLength, float energyBefore, boolean drugged, boolean stillRestTime) {
        if (drugged) return 1.0;
        if (sleptTicks <= 0) return 0.0;
        if (sleptTicks < 20) return Math.clamp(sleptTicks / 20.0 * 0.25, 0.0, 0.25);
        double fatigue = 1.0 - Math.clamp(energyBefore / 100.0, 0.0, 1.0);
        if (sleepLength <= 0) return Math.clamp(0.5 + 0.12 * fatigue, 0.0, 1.0);
        double r = sleptTicks / (double) sleepLength;
        double base;
        if (r < 0.25) {
            base = 0.25 + (r / 0.25) * 0.45;
        } else if (r <= 0.75) {
            base = 0.70 + 0.22 * Math.sin(((r - 0.25) / 0.50) * Math.PI);
        } else if (r <= 1.0) {
            double end = stillRestTime ? 0.58 : 0.40;
            base = 0.70 - ((r - 0.75) / 0.25) * (0.70 - end);
        } else if (stillRestTime) {
            base = 0.62 + 0.16 * Math.sin((sleptTicks - sleepLength) * Math.PI / 600.0);
        } else {
            base = 0.40;
        }
        return Math.clamp(base + 0.12 * fatigue, 0.0, 1.0);
    }

    /**
     * Owner-scold grogginess preserving exact legacy curve so bold or shallow sleepers snap awake immediately
     * while tired, deep-sleeping, timid or young sleepers remain slowed before the scold lands.
     */
    public static Daze scoldDaze(float energyBefore, int sleptTicks, int sleepLength,
                                 int boldness, int intelligence, boolean young) {
        double fatigue = 1.0 - Math.clamp(energyBefore / 100.0, 0.0, 1.0);
        double ratio = sleepLength <= 0 ? 0.5 : Math.clamp(sleptTicks / (double) sleepLength, 0.0, 1.0);
        double deepWeight = ratio < 0.20 ? ratio / 0.20 * 0.4
                : ratio > 0.85 ? (1.0 - ratio) / 0.15 * 0.5
                : 0.7 + 0.3 * Math.sin(ratio * Math.PI);
        double boldEase = Sight.ramp(boldness, 40, 90);
        double smartEase = Sight.ramp(intelligence, 40, 85);
        double youngAdd = young ? 0.18 : 0.0;
        double raw = 0.35 * fatigue + 0.40 * deepWeight + youngAdd - 0.62 * boldEase - 0.18 * smartEase;
        if (raw < 0.20) return new Daze(0, 1.0, ratio);
        double grog = Math.clamp(raw, 0.0, 1.0);
        int ticks = Math.clamp((int) Math.round(16 + grog * 44), 16, 60);
        double speed = Math.clamp(1.0 - 0.52 * grog, 0.45, 0.88);
        return new Daze(ticks, speed, ratio);
    }

    /**
     * Unified waking daze calculation across causes.
     * For {@link WakeCause#DAMAGE}, a first blow always produces a readable daze range lengthened by depth, fatigue,
     * youth and timidity, and shortened by pain (a hard blow) or a second blow; a real wound from a predator or
     * cannibal ({@code mortalBlow}) is only a start of a moment before flight.
     */
    public static Daze daze(WakeCause cause, double depth, float energyBefore, int boldness,
                            int intelligence, boolean young, double painFraction, boolean secondBlow) {
        return daze(cause, depth, energyBefore, boldness, intelligence, young, painFraction, secondBlow, false);
    }

    public static Daze daze(WakeCause cause, double depth, float energyBefore, int boldness,
                            int intelligence, boolean young, double painFraction, boolean secondBlow, boolean mortalBlow) {
        double d = Math.clamp(depth, 0.0, 1.0);
        if (cause == WakeCause.ENVIRONMENT || cause == WakeCause.PEER) return new Daze(0, 1.0, d);
        double fatigue = 1.0 - Math.clamp(energyBefore / 100.0, 0.0, 1.0);
        double boldEase = Sight.ramp(boldness, 40, 90);
        double smartEase = Sight.ramp(intelligence, 40, 85);
        double youngAdd = young ? 0.18 : 0.0;
        double pain = Math.clamp(painFraction, 0.0, 1.0);
        if (cause == WakeCause.DAMAGE) {
            double raw = 0.28 + 0.38 * d + 0.18 * fatigue + youngAdd - 0.30 * boldEase - 0.12 * smartEase - 0.32 * pain;
            double grog = Math.clamp(raw, 0.0, 1.0);
            int baseTicks = Math.clamp((int) Math.round(14 + grog * 48), 14, 62);
            double baseSpeed = Math.clamp(1.0 - 0.55 * Math.max(grog, 0.15), 0.42, 0.85);
            if (secondBlow) {
                if (mortalBlow || pain >= 0.25) return new Daze(0, 1.0, d);
                return new Daze(Math.clamp((int) Math.round(baseTicks * 0.30), 4, 10), Math.max(baseSpeed, 0.82), d);
            }
            if (mortalBlow && pain > 0) {
                return new Daze(Math.clamp((int) Math.round(6 + grog * 6), 6, 12), Math.max(baseSpeed, 0.85), d);
            }
            return new Daze(baseTicks, baseSpeed, d);
        }
        double raw = 0.20 + 0.35 * d + 0.22 * fatigue + youngAdd - 0.45 * boldEase - 0.15 * smartEase;
        if (raw < 0.22) return new Daze(0, 1.0, d);
        double grog = Math.clamp(raw, 0.0, 1.0);
        int ticks = Math.clamp((int) Math.round(12 + grog * 32), 12, 44);
        double speed = Math.clamp(1.0 - 0.48 * grog, 0.50, 0.88);
        return new Daze(ticks, speed, d);
    }

    /** Shortens remaining daze ticks when struck again while still dazed (a hard second blow clears it outright). */
    public static int shortenDaze(int remainingTicks, double painFraction) {
        if (remainingTicks <= 0 || Math.clamp(painFraction, 0.0, 1.0) >= 0.25) return 0;
        return Math.min(remainingTicks, Math.max(0, (int) Math.round(remainingTicks * 0.30)));
    }

    /** Brief vulnerability window (ticks) after a snapped disturbed wake during which the first blow still finds a dazed body. */
    public static int justWokeWindow(double depth) {
        return (int) Math.round(20 + 20 * Math.clamp(depth, 0.0, 1.0));
    }

    /**
     * Weighs a nearby moving/looming person against the sleeper's depth, temper, familiarity, habituation and guard.
     * {@code proximity} is in [0, 1] (1 = touching, 0 = outer edge of sleeper earshot).
     */
    public static ApproachResult approach(double depth, double proximity, boolean sneaking, boolean sprinting,
                                          int boldness, boolean familiar, double habituation, double guard, boolean young) {
        double loudness = sprinting ? 1.45 : sneaking ? 0.35 : 1.0;
        var res = disturb(depth, proximity, loudness, boldness, familiar, habituation, guard, young);
        if (sprinting && res.outcome().ordinal() >= ApproachOutcome.HALF_AWAKE.ordinal() && "loud".equals(res.reason()))
            return new ApproachResult(res.outcome(), "sprinting", res.score(), res.depth(), res.habituation(), res.guard());
        if (sneaking && res.outcome() == ApproachOutcome.SLEEP_ON && "quiet".equals(res.reason()))
            return new ApproachResult(res.outcome(), "sneaking", res.score(), res.depth(), res.habituation(), res.guard());
        return res;
    }

    /**
     * Single shared disturbance weighing for any sound/presence near a sleeper: person footsteps, predator proximity
     * (lower {@code loudness} when airborne/silent), nearby blows, lifted young, or cries.
     */
    public static ApproachResult disturb(double depth, double proximity, double loudness,
                                         int boldness, boolean familiar, double habituation, double guard, boolean young) {
        double d = Math.clamp(depth, 0.0, 1.0);
        double p = Math.clamp(proximity, 0.0, 1.0);
        double hab = Math.clamp(habituation, 0.0, 1.0);
        double g = Math.clamp(guard, 0.0, 1.0);
        double loud = p * Math.max(0.0, loudness);
        double temper = 0.28 * (1.0 - Sight.ramp(boldness, 20, 80)) + (young ? 0.12 : 0.0);
        double famEase = familiar ? 0.22 : 0.0;
        double habEase = 0.42 * hab;
        double guardBoost = 0.45 * g;
        double score = loud + temper + guardBoost - 0.62 * d - famEase - habEase;
        ApproachOutcome outcome;
        if (score < 0.08) outcome = ApproachOutcome.SLEEP_ON;
        else if (score < 0.32) outcome = ApproachOutcome.TWITCH;
        else if (score < 0.62) outcome = ApproachOutcome.HALF_AWAKE;
        else outcome = ApproachOutcome.START_UP;
        String reason;
        if (g >= 0.25 && guardBoost >= 0.12 && outcome.ordinal() >= ApproachOutcome.HALF_AWAKE.ordinal()) reason = "guarded";
        else if (hab >= 0.35 && outcome.ordinal() <= ApproachOutcome.TWITCH.ordinal()) reason = "habituated";
        else if (d >= 0.65 && outcome.ordinal() <= ApproachOutcome.TWITCH.ordinal()) reason = "deep";
        else if (loudness >= 1.25 && outcome.ordinal() >= ApproachOutcome.HALF_AWAKE.ordinal()) reason = "loud";
        else if (loudness <= 0.40 && outcome == ApproachOutcome.SLEEP_ON) reason = "quiet";
        else if (p >= 0.70) reason = "near";
        else reason = "temper";
        return new ApproachResult(outcome, reason, score, d, hab, g);
    }

    /** Initial post-wake alertness in [0, 1] feeding the continuous rest drive penalty. */
    public static double wakeAlert(WakeCause cause, double painFraction, int boldness, boolean young) {
        double timid = 1.0 - Sight.ramp(boldness, 20, 80);
        double y = young ? 0.10 : 0.0;
        double pain = Math.clamp(painFraction, 0.0, 1.0);
        double base = switch (cause) {
            case DAMAGE -> 0.85 + 0.15 * pain;
            case ALARM, DANGER -> 0.65 + 0.20 * timid + y;
            case APPROACH -> 0.45 + 0.20 * timid;
            case SCOLD -> 0.35 + 0.15 * timid;
            case ENVIRONMENT -> 0.30;
            case PEER -> 0.25;
        };
        return Math.clamp(base, 0.0, 1.0);
    }

    /**
     * Smooth alertness decay per tick: ~35s for a bold unwounded body, ~75s for a timid or wounded one,
     * slowed sharply while a dangerous actor is still known near.
     */
    public static float alertDecayPerTick(int boldness, boolean wounded, boolean dangerousKnown) {
        double timid = 1.0 - Sight.ramp(boldness, 20, 80);
        double ticks = 700.0 + 450.0 * timid + (wounded ? 350.0 : 0.0);
        double rate = 1.0 / ticks;
        return (float) (dangerousKnown ? rate * 0.2 : rate);
    }

    /** Initial post-wake alertness after a gentle half-awake approach wake: stays above habit sleep until it cools. */
    public static double halfAwakeAlert(int boldness) {
        return 0.42 + 0.12 * (1.0 - Sight.ramp(boldness, 20, 80));
    }

    /** Brief post-wake calm window (ticks) so even tired bodies woken by harm, alarm or approach do not lie back down immediately. */
    public static int calmWait(WakeCause cause, int boldness, boolean startled) {
        int timid = 100 - Math.clamp(boldness, 0, 100);
        return switch (cause) {
            case DAMAGE -> 200 + 2 * timid;
            case ALARM, DANGER -> 140 + 2 * timid;
            case APPROACH -> (startled ? 120 : 80) + timid;
            default -> 0;
        };
    }

    /**
     * Weighed sleep desire on the chooser's 0-100 scale. Calm and safe bodies match the legacy
     * {@code NeedDesire.rest(energy, restTime)} values exactly; any known danger suppresses sleep
     * outright (even exhaustion yields until danger is out of mind), and arousal suppresses habit sleep
     * ({@code restTime}) sharply while a very tired safe body gives in sooner.
     */
    public static double restDesire(float energy, boolean restTime, double arousal, boolean knownDanger) {
        if (knownDanger) return 0.0;
        double a = Math.clamp(arousal, 0.0, 1.0);
        double exhaustion = Math.clamp((35.0 - energy) / 35.0, 0.0, 1.0);
        double tired = 25.0 + 65.0 * Math.clamp((60.0 - energy) / 60.0, 0.0, 1.0);
        double habit = restTime ? 48.0 * Math.max(0.0, 1.0 - 1.5 * a) : 0.0;
        double adjustedTired = tired - 40.0 * a * (1.0 - 0.60 * exhaustion);
        return Math.max(0.0, Math.max(habit, adjustedTired));
    }

    /** The energy at or under which a body away from where it rests at ease still gives in to sleep: only when spent, a bold one sooner. */
    public static float dozeEnergy(int boldness) {
        return 8 + .1f * Math.clamp(boldness, 0, 100);
    }

    /** Energy recovered during a spent carrier rest in rain before waking to make for cover or shore. */
    public static final double RAIN_ESCAPE_ENERGY = 15.0;

    /** Whether a body resting on a carrier may enter or keep sleeping while rain falls on it. */
    public static boolean carrierRainSleepAllowed(boolean carrier, boolean fatigueActive, float energy) {
        return carrier && (energy <= 0 || fatigueActive && energy < RAIN_ESCAPE_ENERGY);
    }

    /** Whether a body resting on a carrier may enter or keep sleeping in a storm: only when spent, waking once able to paddle. */
    public static boolean carrierStormSleepAllowed(boolean carrier, boolean fatigueActive, float energy) {
        return carrier && (energy <= 0 || fatigueActive && energy < RAIN_ESCAPE_ENERGY);
    }

    /** Whether a body resting on a carrier may sleep through mild thermal discomfort (never severe/freezing) to recover escape energy. */
    public static boolean carrierTempSleepAllowed(boolean carrier, boolean fatigueActive, float energy, boolean severe) {
        return carrier && !severe && (energy <= 0 || fatigueActive && energy < RAIN_ESCAPE_ENERGY);
    }

    /** Whether an environmental wake should grant legacy minimum wake energy (never for a carrier sleeper). */
    public static boolean grantsWakeEnergy(WakeCause cause, boolean carrierRest) {
        return cause == WakeCause.ENVIRONMENT && !carrierRest;
    }

    /**
     * Whether a perceived thunderclap (already attenuated by walls inside {@code Senses.witnesses})
     * wakes a sleeper given its depth, distance in blocks, boldness and age.
     */
    public static boolean thunderWakes(double depth, double distance, int boldness, boolean young) {
        double proximity = Math.clamp(1.0 - Math.max(0.0, distance) / 44.0, 0.0, 1.0);
        double loud = 0.25 + 1.05 * proximity;
        double temper = 0.25 * (1.0 - Sight.ramp(boldness, 20, 80)) + (young ? 0.14 : 0.0);
        return loud + temper - 0.55 * Math.clamp(depth, 0.0, 1.0) >= 0.42;
    }
}
