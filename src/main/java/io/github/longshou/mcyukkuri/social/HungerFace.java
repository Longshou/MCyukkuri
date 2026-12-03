package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.life.NeedWarnings;

/**
 * Staged face choice for hunger and food search (F9). Pure: no entity or world types.
 *
 * <p>Open-eyed drool ({@code open_drool}) is returned only when a specific food is actually perceived; the closed-eye
 * smiling {@code drool} is never used for hunger. Without perceived food, the body begins with a searching look chosen
 * by its intelligence and temperament ({@code thinking}, {@code neutral}, {@code look_down}), and worsens through
 * {@code confused_small} -> {@code teary_frown} -> {@code teary} as hunger, fruitless search time and unease grow, with
 * band boundaries shifted by composure (self-control, boldness, insistence). Low energy shows {@code sleepy}.
 *
 * <p>Every open-eyed transition in this progression has zero or tiny eye-anchor shift ({@code <= 0.08} model units,
 * height change 0), and {@link Hold} keeps gradual stage transitions for at least {@link #MIN_HOLD} ticks (FACE-MOTION).
 */
public final class HungerFace {
    /** Low-energy threshold matching {@code BodyAbility.TIRED_ENERGY} and {@code EcologyPresentation}. */
    public static final float LOW_ENERGY = 25f;
    /** Distress threshold matching {@code MindLife.DISTRESS}. */
    public static final float DISTRESS_UNEASE = 60f;
    /** Unease threshold where worry starts adding strain, matching {@code MindLife.UNEASY}. */
    public static final float UNEASY_UNEASE = 35f;
    /** Minimum ticks a gradual stage face holds before switching (FACE-MOTION rule 1: >= 0.5 s). */
    public static final int MIN_HOLD = 10;
    /** Search ticks over which empty-search strain saturates (24 s of fruitless searching). */
    public static final int SEARCH_HORIZON = 480;
    /** Baseline search-strain credit when a search already came up empty ({@code FruitlessSearch}). */
    private static final double FRUITLESS_FLOOR = 0.55;
    private static final double SEARCH_WEIGHT = 0.45, WORRY_WEIGHT = 0.35;
    /** Band midpoints and personality shift span (composure in [0, 1] shifts each band by +-0.11). */
    private static final double CONFUSED_MID = 0.48, FROWN_MID = 0.68, TEARY_MID = 0.87, SHIFT_SPAN = 0.22;

    private HungerFace() {}

    /** Snapshot of the real state that drives the hunger / food-search face. */
    public record State(float nutrition, float energy, float unease, boolean perceivedFood,
                        int searchTicks, boolean fruitless, Temperament traits) {}

    /**
     * Composure in [0, 1]: high self-control and boldness hold a calm search look deeper into hunger;
     * timid, impulsive or insistent tempers show confusion and tears sooner.
     */
    public static double composure(Temperament traits) {
        double calm = 0.5 * traits.patient() + 0.5 * (1.0 - traits.timid());
        double demand = NeedWarnings.insistence(traits);
        return Math.clamp(0.8 * calm + 0.2 * (1.0 - demand), 0.0, 1.0);
    }

    /** Continuous search strain from hunger below urgent, fruitless search duration and unease. */
    public static double strain(State s) {
        double hunger = Math.clamp((HungerDrive.URGENT - s.nutrition()) / HungerDrive.URGENT, 0.0, 1.0);
        double search = Math.clamp(Math.max(0, s.searchTicks()) / (double) SEARCH_HORIZON, 0.0, 1.0);
        if (s.fruitless()) search = Math.max(FRUITLESS_FLOOR, search);
        double worry = Math.clamp((s.unease() - UNEASY_UNEASE) / (DISTRESS_UNEASE - UNEASY_UNEASE), 0.0, 1.0);
        return hunger + SEARCH_WEIGHT * search + WORRY_WEIGHT * worry;
    }

    /** Searching look before strain sets in: clever thinks, bold-steady stays plain, others scan the ground. */
    public static String searchLook(Temperament traits) {
        if (traits.clever() >= Temperament.TOP35) return "thinking";
        if (traits.timid() <= Temperament.LOW35 && traits.patient() >= Temperament.LOW35) return "neutral";
        return "look_down";
    }

    /** Resolves the hunger / food-search face for the given state. Never returns {@code "drool"}. */
    public static String resolve(State s) {
        if (s.energy() < LOW_ENERGY) return "sleepy";
        if (s.perceivedFood()) return "open_drool";
        if (s.unease() >= DISTRESS_UNEASE) return "teary";
        double shift = (composure(s.traits()) - 0.5) * SHIFT_SPAN;
        double load = strain(s);
        if (load >= TEARY_MID + shift) return "teary";
        if (load >= FROWN_MID + shift) return "teary_frown";
        if (load >= CONFUSED_MID + shift) return "confused_small";
        return searchLook(s.traits());
    }

    /**
     * Per-body hold guard for gradual stage changes during a continuous food search: keeps each stage face for at least
     * {@link #MIN_HOLD} ticks (FACE-MOTION), while switching immediately when food perception flips (a real event / new beat).
     */
    public static final class Hold {
        private String face = "";
        private long since;
        private boolean lastPerceived;

        public String update(State s, long tick) {
            String want = resolve(s);
            if (face.isEmpty() || s.perceivedFood() != lastPerceived || tick < since || tick - since >= MIN_HOLD) {
                if (!want.equals(face)) {
                    face = want;
                    since = tick;
                }
                lastPerceived = s.perceivedFood();
            }
            return face;
        }

        public void reset() {
            face = "";
            since = 0;
            lastPerceived = false;
        }
    }
}
