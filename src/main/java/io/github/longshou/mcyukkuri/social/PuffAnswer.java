package io.github.longshou.mcyukkuri.social;

import static io.github.longshou.mcyukkuri.social.Temperament.ramp;

/**
 * What a body does when a directed puff reaches it ({@link Provocation}): every answer is a visible one. A puff is a threat or a
 * challenge to a yukkuri, so only a clever, unworried body may meet it with a composed glance; the rest flinch, cry, back away,
 * puff back or hit back by their own temper, esteem, size and standing worry.
 */
public final class PuffAnswer {
    public enum Answer {
        /** Mid-emergency (panic, fire, water, birth, protecting): the emergency is its visible answer. */
        DANGER_FIRST,
        /** Too busy (hungry, eating, family duty): a short glance, no change of plan. */
        BUSY,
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
     * {@code danger}: panicking, burning, in water or an importance of 100; {@code importance} the busy rank (70 and up is busy);
     * {@code weak}: at or under the fight-or-flee health line; {@code size} the width ratio minus one, clamped to -1..1;
     * {@code pet}: owned (only a clever pet may stay calm; a wild body is always affected); {@code confidence} 0..1 from self-esteem; {@code wariness} 0..1; {@code mayAttack}: insistent, strong enough and fit to fight.
     */
    public record Inputs(boolean danger, int importance, boolean weak, double wariness, double confidence, double size,
                         int intelligence, int boldness, boolean baby, boolean pet, boolean mayAttack) {}

    private PuffAnswer() {}

    /** 0..1: how composed the body stays, rising over intelligence 60-90 and falling with its worry. Not a threshold: the answer reads it as an interval. */
    public static double calm(int intelligence, double wariness) {
        return ramp(intelligence, 60, 90) * (1 - wariness);
    }

    /** The calm at which the glance replaces every reaction: a high-intelligence body that is also at ease. */
    public static final double CALM_AT = .5;

    /** 0..1: the will to answer a challenge in kind (boldness, esteem and a size edge, less the worry). */
    public static double defiance(int boldness, double confidence, double size, double wariness) {
        return Math.clamp(.45 * boldness / 100. + .35 * confidence + .30 * Math.max(0, size) - .35 * wariness, 0, 1);
    }

    /** The defiance at which a body puffs back rather than flinches. */
    public static final double DEFIANT_AT = .35;

    public static Answer decide(Inputs i) {
        if (i.danger) return Answer.DANGER_FIRST;
        if (i.weak || i.wariness >= .62 || i.confidence + .55 * i.size < -.20) return Answer.FLEE;
        if (i.baby) return Answer.CRY;
        if (i.pet && calm(i.intelligence, i.wariness) >= CALM_AT) return Answer.CALM;
        if (i.importance >= 70) return Answer.BUSY;
        if (i.mayAttack) return Answer.ATTACK;
        return defiance(i.boldness, i.confidence, i.size, i.wariness) >= DEFIANT_AT ? Answer.PUFF_BACK : Answer.FLINCH;
    }
}
