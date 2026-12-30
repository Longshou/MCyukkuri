package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.social.Temperament;

/**
 * Pure character-driven responses to every human feeding way (hold out, throw, lay down, bowl, hand-feed young/weak, tease).
 * Zero Minecraft runtime dependencies so unit tests cover every temperament branch cleanly.
 */
public final class FeedingResponse {
    /** How a body reacts to a person holding out food from a few blocks away. */
    public enum Approach { COME, CAUTIOUS, SHY_BACK }

    /** How a body behaves on receiving a serving offered, thrown, or laid down by a person. */
    public enum Answer { GRAB, BOW, SNIFF, TAKE_HOME, BEG_MORE }

    /** What a watching parent feels when a person feeds its young in sight. */
    public enum ParentMood { GLAD, WARY, ANGRY }

    public record Context(
            boolean own,
            boolean hungryYoungNear,
            boolean starving,
            boolean weak,
            boolean treat,
            boolean harmful,
            int closeness,
            double wariness,
            float nutrition
    ) {}

    /** Trust + hunger + boldness determine whether a body approaches a held serving directly, cautiously, or hangs back. */
    public static Approach approach(boolean own, boolean starving, int closeness, double wariness, Temperament traits) {
        if (own || starving) return Approach.COME;
        double nerve = 0.45 * traits.boldness() / 100.0 + 0.35 * clamp01((closeness + 10) / 35.0) - 0.55 * clamp01(wariness);
        if (nerve >= 0.42) return Approach.COME;
        if (nerve >= 0.12) return Approach.CAUTIOUS;
        return Approach.SHY_BACK;
    }

    /** Chosen visible answer for a serving handed, thrown, or laid before this individual. */
    public static Answer answer(Context ctx, Temperament traits) {
        if (ctx.hungryYoungNear() && !ctx.harmful() && givesToChild(ctx.nutrition(), 25f, traits)) {
            return Answer.TAKE_HOME;
        }
        if (ctx.harmful()) return Answer.SNIFF;
        if (!ctx.own() && !ctx.starving() && ctx.wariness() >= 0.35 && ctx.closeness() < 10) {
            return Answer.SNIFF;
        }
        if (ctx.starving() || (!ctx.weak() && traits.is(Temperament.Gate.BOLDISH) && (traits.selfish() >= 0.58 || traits.patient() <= 0.38))) {
            return Answer.GRAB;
        }
        if (ctx.treat() && ctx.nutrition() <= 80f && traits.selfish() >= 0.55 && traits.patient() <= 0.50) {
            return Answer.BEG_MORE;
        }
        if (ctx.own() || ctx.closeness() >= 8 || traits.friendliness() >= 55 && traits.patient() >= 0.45) {
            return Answer.BOW;
        }
        return traits.timid() >= 0.55 ? Answer.SNIFF : Answer.GRAB;
    }

    /**
     * Continuous parent decision on handing a received serving to a hungry child beside it:
     * weighs parent reserve, child hunger, care, and greed (self-centeredness).
     */
    public static boolean givesToChild(float parentNutrition, float childNutrition, Temperament traits) {
        if (parentNutrition < 28f || childNutrition >= 75f) return false;
        double reserve = clamp01((parentNutrition - 28.0) / 42.0);
        double childNeed = 1.0 - clamp01((childNutrition - 10.0) / 60.0);
        double score = 0.55 * traits.caring() + 0.35 * reserve + 0.30 * childNeed - 0.55 * traits.selfish();
        return score >= 0.38;
    }

    /** Reaction of a parent watching a person feed its young. */
    public static ParentMood parentSawFeed(boolean harmful, boolean own, int closeness, double wariness) {
        if (harmful) return ParentMood.ANGRY;
        if (own || (closeness >= 0 && wariness < 0.45)) return ParentMood.GLAD;
        return ParentMood.WARY;
    }

    /** After watching a friendly human feed her young, a parent thanks or stays wary by ownership and temper. */
    public static ParentMood parentFollowUp(boolean own, double wariness, Temperament traits) {
        if (own) return ParentMood.GLAD;
        if (traits.is(Temperament.Gate.TIMID) || traits.is(Temperament.Gate.WARY) && wariness >= 0.25)
            return ParentMood.WARY;
        return ParentMood.GLAD;
    }

    private static double clamp01(double value) { return Math.max(0.0, Math.min(1.0, value)); }

    private FeedingResponse() {}
}
