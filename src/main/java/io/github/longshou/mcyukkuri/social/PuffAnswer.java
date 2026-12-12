package io.github.longshou.mcyukkuri.social;

import static io.github.longshou.mcyukkuri.social.Temperament.ramp;

/**
 * What a body does when a directed puff reaches it ({@link Provocation}): every answer is a visible one. A puff is the top threat
 * display a yukkuri knows, so nothing short of a true emergency outranks it: only a clever, unworried pet may meet it with a composed
 * glance; the rest flinch, cry, back away, puff back or hit back by their own temper, esteem, size and the worry that each puff
 * adds ({@link #arrivalFear}).
 */
public final class PuffAnswer {
    public enum Answer {
        /** Mid-emergency (panic, fire, water, birth, protecting, hot floor, hunting): the emergency is its visible answer. */
        DANGER_FIRST,
        /** Clever and unworried: a composed beat, not a lapse of attention. */
        CALM,
        FLEE,
        /** A baby cannot meet a threat: it cries. */
        CRY,
        ATTACK,
        PUFF_BACK,
        /** Startles and shrinks from it, without running or answering. */
        FLINCH;

        public String id() { return name().toLowerCase(java.util.Locale.ROOT); }
    }

    /**
     * {@code danger}: panicking, burning, in water, giving birth, protecting a child, on a hot floor or hunting;
     * {@code weak}: at or under the fight-or-flee health line; {@code size} the width ratio minus one, clamped to -1..1;
     * {@code pet}: owned (only a clever pet may stay calm; a wild body is always affected); {@code confidence} 0..1 from self-esteem; {@code wariness} 0..1;
     * {@code mayAttack}: insistent, strong enough and fit to fight; {@code hungerDesperation} 0..1 ({@link #hungerDesperation}), only while contesting food, else 0.
     */
    public record Inputs(boolean danger, boolean weak, double wariness, double confidence, double size,
                         int intelligence, int boldness, boolean baby, boolean pet, boolean mayAttack, double hungerDesperation) {}

    private PuffAnswer() {}

    /** 0..1: how composed the body stays, rising over intelligence 60-90 and falling with its worry. Not a threshold: the answer reads it as an interval. */
    public static double calm(int intelligence, double wariness) {
        return ramp(intelligence, 60, 90) * (1 - wariness);
    }

    /** The calm at which the glance replaces every reaction: a high-intelligence body that is also at ease. */
    public static final double CALM_AT = .5;

    /** The worry a relation's fear alone gives: none under 15, full at 60 ({@link SocialDisposition#wariness} adds unease and health on top). */
    public static double fearWariness(int fear) { return ramp(fear, 15, 60); }

    /** 0..1: how starved the body is (0 at nutrition 15 and up, 1 at empty); a starving body defends its food harder. */
    public static double hungerDesperation(double nutrition) { return 1 - ramp(nutrition, 0, 15); }

    /** The weight of {@link #hungerDesperation} in {@link #defiance}. */
    public static final double HUNGER_DEFIANCE = .15;

    /**
     * The fear each puff leaves in its receiver about the puffer, added before the receiver answers: 22 for a body with no boldness down to
     * 5 for a fully bold one (14 at boldness 50, so a few repeated puffs wear such a body down from puffing back to flinching to running),
     * halved when the receiver is clearly the larger ({@code size} above .25: its width over the puffer's, minus one). A puff from family
     * or a housemate leaves none: a squabble at home must not teach a body to keep away from its own.
     */
    public static int arrivalFear(int boldness, double size, boolean family) {
        if (family) return 0;
        return (int) Math.round(22 * Temperament.fearWeight(boldness) * (size > .25 ? .5 : 1));
    }

    /** 0..1: the will to answer a challenge in kind (boldness, esteem and a size edge, less the worry, plus a starving body's stake in its food). */
    public static double defiance(int boldness, double confidence, double size, double wariness, double hungerDesperation) {
        return Math.clamp(.45 * boldness / 100. + .35 * confidence + .30 * Math.max(0, size) - .35 * wariness
                + HUNGER_DEFIANCE * hungerDesperation, 0, 1);
    }

    /** The defiance at which a body puffs back rather than flinches. */
    public static final double DEFIANT_AT = .35;

    public static Answer decide(Inputs i) {
        if (i.danger) return Answer.DANGER_FIRST;
        if (i.weak || i.wariness >= .62 || i.confidence + .55 * i.size < -.20) return Answer.FLEE;
        if (i.baby) return Answer.CRY;
        if (i.pet && calm(i.intelligence, i.wariness) >= CALM_AT) return Answer.CALM;
        if (i.mayAttack) return Answer.ATTACK;
        return defiance(i.boldness, i.confidence, i.size, i.wariness, i.hungerDesperation) >= DEFIANT_AT ? Answer.PUFF_BACK : Answer.FLINCH;
    }
}
