package io.github.longshou.mcyukkuri.predator;

import io.github.longshou.mcyukkuri.social.Temperament;

/**
 * Which playful move a predator's next stoop takes, from its personality and the move's physical feasibility.
 */
public final class PredatorPlayMove {
    public enum Move { NIP, SWAT, PIN, LIFT_DROP }

    private PredatorPlayMove() {}

    /** Base weight of one move; an infeasible SWAT/PIN/LIFT_DROP weighs zero. {@code satiety} is the play band margin, 0 at the floor and 1 at the hunt line. */
    public static double weight(Move move, boolean swatFeasible, boolean pinFeasible, boolean liftFeasible,
                                int boldness, int friendliness, int selfControl, double satiety) {
        return switch (move) {
            // A hungry hunter close to its floor, a warm or timid one: the quick landed nip.
            case NIP -> 1 + 2 * (1 - satiety) + Temperament.ramp(friendliness, 30, 85)
                    + (1 - Temperament.ramp(boldness, 20, 80));
            // A bold, harsh one swats; friendliness takes some of the edge off.
            case SWAT -> !swatFeasible ? 0
                    : .8 + 2.6 * Temperament.ramp(boldness, 20, 90) * (1 - .6 * Temperament.ramp(friendliness, 30, 90));
            // A bold, patient one pins and holds.
            case PIN -> !pinFeasible ? 0
                    : .8 + 2.4 * Temperament.ramp(boldness, 25, 90) + 1.2 * Temperament.ramp(selfControl, 25, 85);
            // A patient, bold one lifts the small prey and lets it dangle; warmth takes the urge to toy with it away.
            case LIFT_DROP -> !liftFeasible ? 0
                    : .8 + 2.0 * Temperament.ramp(selfControl, 25, 85) + .6 * Temperament.ramp(boldness, 25, 90)
                    - .4 * Temperament.ramp(friendliness, 30, 90);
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

    /** How high the prey is held above its own ground, 2.0..2.8 blocks: a bolder hunter lifts it higher. */
    public static double liftHeight(int boldness) { return 2.0 + .8 * Temperament.ramp(boldness, 25, 90); }

    /** Taunting hover before the drop, 10..18 ticks: a patient hunter lets it dangle longer. */
    public static int hoverTicks(int selfControl) { return 10 + (int) Math.round(8 * Temperament.ramp(selfControl, 25, 85)); }
}
