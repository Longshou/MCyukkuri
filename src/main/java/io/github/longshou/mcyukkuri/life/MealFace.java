package io.github.longshou.mcyukkuri.life;

/**
 * Pure taste-, giver-, and hunger-driven face and chew choices for meals (zero Minecraft imports).
 * Only references existing approved face ids from {@code expressions/registry.json}.
 */
public final class MealFace {
    public enum ChewMode { NORMAL, GRUDGE, RELUCTANT }

    public record SwallowInputs(
            boolean guilty,
            boolean spicy,
            boolean toxic,
            boolean spoilt,
            boolean waste,
            boolean reluctant,
            boolean grudging,
            String chastenedFace,
            boolean weakHand,
            boolean pleasant,
            boolean guarded,
            boolean grass,
            boolean liked,
            boolean dullPlain,
            boolean defiant,
            boolean banditMeal,
            boolean begMore,
            boolean sweet,
            boolean grateful,
            float nutritionBefore
    ) {}

    /** Hunger threshold below which an ordinary plain meal brings visible relief instead of a neutral face. */
    public static final float HUNGRY_RELIEF = 40f;

    /** Shared chewing rhythm selector: harmful, spicy, waste, or reluctant bites chew slowly in distaste. */
    public static ChewMode chewMode(boolean spicy, boolean toxic, boolean spoilt, boolean waste,
                                    boolean grass, Taste.Verdict verdict, int chewExtra) {
        if (spicy || toxic || spoilt || waste || verdict == Taste.Verdict.RELUCTANT || chewExtra > 0)
            return ChewMode.RELUCTANT;
        if (verdict == Taste.Verdict.GRUMBLE || grass && verdict != Taste.Verdict.SAVOUR)
            return ChewMode.GRUDGE;
        return ChewMode.NORMAL;
    }

    /** True only when receiving the serving warrants a glad take-food cue (never for spicy, bad, unliked grass, or a distrusted giver). */
    public static boolean sendsReceiptCue(boolean spicy, boolean toxic, boolean spoilt, boolean waste,
                                          boolean grass, Taste.Verdict verdict, boolean guarded) {
        return !spicy && !toxic && !spoilt && !waste && !guarded
                && (verdict == Taste.Verdict.SAVOUR || verdict == Taste.Verdict.PLAIN && !grass);
    }

    /** The swallow face matching taste, giver attitude, and hunger; never falls back to a broad laugh on plain food. */
    public static String swallow(SwallowInputs in) {
        if (in.guilty()) return "ashamed";
        if (in.spicy()) return "teary_tongue";
        if (in.toxic() || in.spoilt()) return "squeezed_cry_tears";
        if (in.waste()) return "teary";
        if (in.reluctant()) return "squeezed_cry_tears";
        if (in.grudging()) return "bad_taste_small";
        if (in.chastenedFace() != null) return in.chastenedFace();
        if (in.weakHand() && in.pleasant()) return "teary_smile";
        if (in.guarded()) return "wary_squint";
        if (in.grass() && !in.liked()) return "bad_taste_small";
        if (in.dullPlain()) return "bad_taste_small";
        if (in.defiant() || in.banditMeal()) return "smug";
        if (in.begMore()) return "open_drool";
        if (in.sweet()) return in.liked() ? "sparkle" : "open_smile";
        if (in.grateful()) return "closed_smile";
        if (in.liked()) return "sparkle";
        return in.nutritionBefore() < HUNGRY_RELIEF ? "quiet_content" : "neutral";
    }

    /** Skip the post-swallow {@code joy_hop} for spicy, harmful, waste, guarded, dull, or unmoved plain swallows. */
    public static boolean skipsFinishHop(SwallowInputs in) {
        if (in.guilty() || in.spicy() || in.toxic() || in.spoilt() || in.waste()) return true;
        if (in.guarded() || in.grass() && !in.liked() || in.dullPlain()) return true;
        if (in.chastenedFace() != null || in.weakHand() && in.pleasant()) return false;
        if (in.reluctant() || in.grudging() || in.defiant() || in.banditMeal()) return false;
        return !in.sweet() && !in.grateful() && !in.liked() && in.nutritionBefore() >= HUNGRY_RELIEF;
    }

    /** Grazing cadence: routine unliked wild grass plays a swallow performance once every this many bites (shifted per body). */
    public static final int GRAZE_SWALLOW_CADENCE = 4;

    /** True when this swallow is plain, unshared, un-given, unliked grass grazing (not a treat, liked food, bad bite, or care meal). */
    public static boolean isRoutineGraze(SwallowInputs in, boolean hasFeeder, boolean preparedMeal, boolean sharedMeal) {
        return in.grass() && !in.liked() && !in.sweet() && !in.spicy() && !in.toxic() && !in.spoilt() && !in.waste()
                && !in.guilty() && !in.guarded() && !in.defiant() && !in.banditMeal()
                && in.chastenedFace() == null && !in.weakHand() && !hasFeeder && !preparedMeal && !sharedMeal;
    }

    /** Whether a swallow emits a {@code Performances.play} row: every non-routine meal always, routine grass once every 4 bites per body. */
    public static boolean shouldPlaySwallow(boolean routineGraze, int entityOffset, int grazeCount) {
        return !routineGraze || Math.floorMod(entityOffset + grazeCount, GRAZE_SWALLOW_CADENCE) == 0;
    }

    /** Semantic performance id for a swallow chosen by taste, mood, hunger, and flesh/predator state. */
    public static String swallowPerformance(SwallowInputs in, boolean tastyPredator, boolean flesh) {
        if (tastyPredator) return "joy.meal_tasty";
        if (flesh || in.guilty() || in.spicy() || in.toxic() || in.spoilt() || in.waste()
                || in.reluctant() || in.grudging() || in.guarded() || in.grass() && !in.liked() || in.dullPlain())
            return "sad.bitter_swallow";
        return "joy.meal_swallow";
    }

    private MealFace() {}
}
