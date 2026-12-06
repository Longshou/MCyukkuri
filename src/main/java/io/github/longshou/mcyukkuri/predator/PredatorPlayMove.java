package io.github.longshou.mcyukkuri.predator;

import io.github.longshou.mcyukkuri.social.Temperament;

/**
 * Which playful move a predator's next stoop takes, from its personality and the move's physical feasibility.
 */
public final class PredatorPlayMove {
    public enum Move { NIP, SWAT, PIN, LIFT_DROP }

    private PredatorPlayMove() {}

    /** Shared floor every move keeps even deep in another move's own corner (never truly zero while feasible, "区间
     *  而非阈值"), and how far a move's own signature corner can raise it above that floor. */
    private static final double FLOOR = .2, SIGNATURE = 8;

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
     * The move this stoop takes: the last move is half-weighted; after two identical moves in a row a third is forbidden
     * while another move is feasible; {@code roll} in [0,1) picks from the rest. NIP is the universal fallback.
     */
    public static Move choose(Move last, int same, boolean swatFeasible, boolean pinFeasible, boolean liftFeasible,
                              int boldness, int friendliness, int selfControl, double satiety, double roll) {
        double total = 0;
        double[] weights = new double[Move.values().length];
        for (Move move : Move.values()) {
            double weight = weight(move, swatFeasible, pinFeasible, liftFeasible, boldness, friendliness, selfControl, satiety);
            if (weight <= 0) continue;
            if (same >= 2 && move == last && anotherFeasible(move, swatFeasible, pinFeasible, liftFeasible)) continue;
            if (move == last) weight *= .5;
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

    private static boolean anotherFeasible(Move move, boolean swatFeasible, boolean pinFeasible, boolean liftFeasible) {
        return move != Move.NIP || swatFeasible || pinFeasible || liftFeasible;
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
}
