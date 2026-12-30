package io.github.longshou.mcyukkuri.predator;

import io.github.longshou.mcyukkuri.social.Temperament;

/**
 * Which playful move a predator's next stoop takes, from its personality and the move's physical feasibility.
 */
public final class PredatorPlayMove {
    public enum Move { NIP, SWAT, PIN, LIFT_DROP }

    /** Each predator kind's own taste in play (project design after the two source characters): Flandre's innocent
     *  chasing games, the nip and the lift-and-drop, and Remilia's haughty blows, the swat and the pin. A favoured move
     *  weighs {@link #FAVOURED} times more: a tilt between two individuals of the same personality, never the decision
     *  (each personality corner still owns its move, PredatorPlayMoveTest). */
    public enum Flavour {
        INNOCENT(Move.NIP, Move.LIFT_DROP), HAUGHTY(Move.SWAT, Move.PIN);

        private final Move first, second;
        Flavour(Move first, Move second) { this.first = first; this.second = second; }
        boolean favours(Move move) { return move == first || move == second; }
    }

    static final double FAVOURED = 1.25;

    private PredatorPlayMove() {}

    /** Weight kept only when no alternative move is feasible (strict anti-repetition otherwise). */
    private static final double FLOOR = .2, SIGNATURE = 8;
    /** Boredom let-go starts above this satiety margin inside the play band. */
    static final double BORED_SATIETY = .72;

    /** Whether a move is physically feasible under the current ground/space checks. */
    private static boolean feasible(Move move, boolean swatFeasible, boolean pinFeasible, boolean liftFeasible) {
        return switch (move) {
            case NIP -> true;
            case SWAT -> swatFeasible;
            case PIN -> pinFeasible;
            case LIFT_DROP -> liftFeasible;
        };
    }

    /** Play-span multiplier by predator age: young practice longer, elders lose patience sooner. */
    public static double agePlaySpan(boolean adult, boolean elder) { return !adult ? 1.25 : elder ? .65 : 1.0; }

    /** Play-budget multiplier by predator age: young fumble briefly, elders finish sooner. */
    public static double ageBudgetScale(boolean adult, boolean elder) { return !adult ? .85 : elder ? .75 : 1.0; }

    /** Extra clumsy whiff chance for non-adult predators practising play; adults land cleanly. */
    public static double youngClumsyWhiff(boolean adult) { return adult ? 0 : .25; }

    /** Slight move preference tilt by age: young favour lighter chasing, elders favour decisive holds. */
    static double ageMoveBias(Move move, boolean adult, boolean elder) {
        if (!adult) return switch (move) {
            case NIP -> 1.2;
            case SWAT -> 1.1;
            case PIN, LIFT_DROP -> .85;
        };
        if (elder) return switch (move) {
            case PIN -> 1.2;
            case SWAT -> 1.1;
            case NIP -> .8;
            case LIFT_DROP -> .85;
        };
        return 1.0;
    }

    /** Whether a hunter finishing its play budget gets bored and lets the prey go alive instead of killing it. */
    public static boolean boredLetsGo(double satiety, int boldness, int friendliness, double roll) {
        if (satiety < BORED_SATIETY) return false;
        double margin = Temperament.ramp(satiety, BORED_SATIETY, 1.0);
        double warm = Temperament.ramp(friendliness, 20, 90);
        double calm = 1 - .35 * Temperament.ramp(boldness, 40, 95);
        double chance = Math.clamp((.25 + .45 * margin + .25 * warm) * calm, 0, .85);
        return roll < chance;
    }

    /**
     * Base weight of one move; an infeasible SWAT/PIN/LIFT_DROP weighs zero. {@code satiety} is the play band
     * margin, 0 at the floor and 1 at the hunt line. Each move owns one clean corner of the (boldness,
     * self-control) plane so that, staged at its own signature, it dominates the others (lead review 12-07: "one
     * scene per move" must not show a mixed bag again) — the four corner products below sum to exactly 1, so no
     * two moves share the same personality lever the way the old SWAT/PIN (both boldness) or PIN/LIFT (both
     * self-control) formulas did:
     * <pre>
     * move  | personality signature          | corner (bold, self-control)
     * NIP   | the least bold a hunter can be and still hunt at all, impulsive, warmed by friendliness and by how
     *       | close to its own floor it is (CombatCourage.willing/Temperament.Gate.TIMID refuses to hunt at or
     *       | below boldness 35, so "low" here means just clear of that line, not clinically timid)  | low, low
     * SWAT  | bold and impulsive: a reflexive, showy blow, a little less so when warm              | high, low
     * PIN   | bold and self-controlled: holds its nerve and its grip                                | high, high
     * LIFT  | the least bold a hunter can be and still hunt, but curious: patient enough to carry it up and watch,
     *       | with no nerve to swat or pin it down                                                   | low, high
     * </pre>
     */
    public static double weight(Move move, boolean swatFeasible, boolean pinFeasible, boolean liftFeasible,
                                int boldness, int friendliness, int selfControl, double satiety) {
        // The boldness floor starts just above Temperament.Gate.TIMID's cutoff (boldness<=35 refuses to hunt at
        // all, CombatCourage.willing): NIP and LIFT's "low boldness" corner must stay a hunter that still hunts.
        double bold = Temperament.ramp(boldness, 36, 90), control = Temperament.ramp(selfControl, 25, 90),
                warmth = Temperament.ramp(friendliness, 30, 90);
        return switch (move) {
            case NIP -> FLOOR + (SIGNATURE + 2 * (1 - satiety) + 1.5 * warmth) * (1 - bold) * (1 - control);
            case SWAT -> !swatFeasible ? 0 : FLOOR + SIGNATURE * bold * (1 - control) * (1 - .3 * warmth);
            case PIN -> !pinFeasible ? 0 : FLOOR + SIGNATURE * bold * control;
            case LIFT_DROP -> !liftFeasible ? 0 : FLOOR + SIGNATURE * (1 - bold) * control;
        };
    }

    /**
     * The move the next pass takes: never repeats {@code last} when at least one other move is feasible (so the
     * predator never runs the same antic twice in a row); its kind's favoured moves weigh a quarter more, tilted
     * gently by age; {@code roll} in [0,1) picks. NIP is the universal fallback.
     */
    public static Move choose(Flavour flavour, Move last, boolean swatFeasible, boolean pinFeasible, boolean liftFeasible,
                              int boldness, int friendliness, int selfControl, double satiety, double roll) {
        return choose(flavour, last, swatFeasible, pinFeasible, liftFeasible, boldness, friendliness, selfControl,
                satiety, true, false, roll);
    }

    public static Move choose(Flavour flavour, Move last, boolean swatFeasible, boolean pinFeasible, boolean liftFeasible,
                              int boldness, int friendliness, int selfControl, double satiety,
                              boolean adult, boolean elder, double roll) {
        boolean hasAlternative = false;
        for (Move move : Move.values())
            if (move != last && feasible(move, swatFeasible, pinFeasible, liftFeasible)) { hasAlternative = true; break; }
        double total = 0;
        double[] weights = new double[Move.values().length];
        for (Move move : Move.values()) {
            if (hasAlternative && move == last) continue;
            double weight = weight(move, swatFeasible, pinFeasible, liftFeasible, boldness, friendliness, selfControl, satiety);
            if (weight <= 0) continue;
            if (flavour.favours(move)) weight *= FAVOURED;
            weight *= ageMoveBias(move, adult, elder);
            weights[move.ordinal()] = weight;
            total += weight;
        }
        if (total <= 0) return Move.NIP;
        double pick = Math.clamp(roll, 0, .999999) * total;
        for (Move move : Move.values()) {
            if (weights[move.ordinal()] <= 0) continue;
            pick -= weights[move.ordinal()];
            if (pick < 0) return move;
        }
        return Move.NIP;
    }

    /** Wing-mantle hold in ticks, 50..80: patient and bold predators hold longer. */
    public static int pinTicks(int selfControl, int boldness) {
        return 50 + (int) Math.round(30 * (.5 * Temperament.ramp(selfControl, 25, 85)
                + .5 * Temperament.ramp(boldness, 20, 90)));
    }

    /** Ticks between the pinned prey's own struggle shoves, 30..50: bolder and stronger prey struggle sooner. */
    public static int struggleInterval(int boldness, double might) {
        return 50 - (int) Math.round(20 * Math.clamp(.5 * Temperament.ramp(boldness, 20, 90)
                + .5 * Temperament.ramp(might, 1.0, 1.5), 0, 1));
    }

    /** How high the prey is held above its own ground, 3.2..4.2 blocks: a bolder hunter lifts it higher. Always
     *  above vanilla's 3-block safe-fall line, so the drop (never the lift or the hold itself) is a real fall the
     *  prey can be hurt by (user 12-07: "摔下去也应该有摔伤吧我也没看到"). */
    public static double liftHeight(int boldness) { return 3.2 + 1.0 * Temperament.ramp(boldness, 25, 90); }

    /** Taunting hover before the drop, 10..18 ticks: a patient hunter lets it dangle longer. */
    public static int hoverTicks(int selfControl) { return 10 + (int) Math.round(8 * Temperament.ramp(selfControl, 25, 85)); }

    /** How much longer than the nip clip's own 1.6 s sway a hunter hangs back watching the prey it has just nipped run
     *  off, 0..34 ticks, so the whole watch spans 1.6..3.3 s (project design: 1.4..3.3 s, floored at the clip): a patient
     *  one lets it get well away before it goes after it again, a warm one enjoys the watching a little longer, an
     *  impulsive one cannot hold back past the sway. */
    public static int nipWatchExtra(int selfControl, int friendliness) {
        return (int) Math.round(24 * Temperament.ramp(selfControl, 20, 85) + 10 * Temperament.ramp(friendliness, 20, 85));
    }

    /** How far ahead of the predicted nip spot the low swoop opens {@code predator_tease_nip} so the peck lands in
     *  motion without stalling face-to-face in front of the prey (clamped to a real glide-in window, WT-27). */
    public static double nipLeadDistance(double flightPace, int nipTicks) {
        return Math.clamp(flightPace * nipTicks * .95 + .35, 1.0, 2.2);
    }

    /** The low escort height a nip comes in at over the prey's own ground, 1.5..2.2 blocks (project design: low and
     *  close, never the hunting stoop's climb): a bolder hunter skims lower. */
    public static double nipHeight(int boldness) { return 2.2 - .7 * Temperament.ramp(boldness, 36, 90); }

    /** Natural play-budget and wounded-finish ends keep the teasing touch count and smile for finishing stoops; interrupts/stops/boredom clear it. */
    public static boolean resetsPlayNips(String reason) {
        return !"budget".equals(reason) && !"wounded_finish".equals(reason);
    }

    /** Interrupting a playful pursuit (or post-budget finishing stoop) ends the pursuit instead of turning it into a lethal hunt. */
    public static boolean stopsOnInterrupt(boolean pursuit, boolean playing, boolean teasing, boolean touchedPrey) {
        return pursuit && (playing || teasing || touchedPrey);
    }
}
