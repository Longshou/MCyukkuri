package io.github.longshou.mcyukkuri.body;

/**
 * Pure rule for {@code malnutrition}: chronic load built by prolonged hunger, poor food (capped just past the onset
 * line), stem depletion, or live birth, and healed slowly over days of sustained feeding and rest. Never deals HP damage.
 */
public final class MalnutritionRule implements ConditionRule {
    public static final String ID = "malnutrition";
    /** Developmental stunting causes kept on the active condition until good feeding clears it. */
    public static final String CAUSE_EARLY_FALL = "early_fall", CAUSE_CROWDED_STALK = "crowded_stalk";
    /** Acute spike when a forced aftermath stem attaches (puts the bearer past {@code begins=20} immediately). */
    public static final float AFTERMATH_SPIKE = 24f;
    /** Acute spike when a child survives an early fall or its mother's death at 80%+ own growth. */
    public static final float EARLY_FALL_SPIKE = 30f;
    /** Duration (loaded ticks = 5 real minutes) that a {@code FINE} or {@code TREAT} meal boosts recovery. */
    public static final int CARE_BOOST_TICKS = 6000;
    /** Extra load above {@code begins} that poor food alone may reach (just past the line, never spiraling deeper). */
    public static final float POOR_FOOD_MARGIN = 5f;

    @Override public String id() { return ID; }

    @Override public float deltaPerMinute(Inputs in) {
        if (in.nutrition() >= 50f) {
            float recover = in.nutrition() >= 75f ? -1.0f : -0.5f;
            if (in.sleeping()) recover *= 1.4f;
            if (in.fineCareBoost()) recover *= 1.5f;
            if (in.deficient()) recover *= 0.7f;
            return recover;
        }
        float gain;
        if (in.predator()) {
            gain = in.nutrition() < 10f ? 1.0f : in.nutrition() < 25f ? 0.45f : 0f;
        } else {
            gain = in.nutrition() < 10f ? 2.0f : in.nutrition() < 25f ? 0.9f : in.nutrition() < 35f ? 0.3f : 0f;
        }
        return in.sleeping() ? gain * 0.5f : gain;
    }

    @Override public float foodDelta(float currentLoad, FoodEvent food, Inputs in, ConditionData.Spec spec) {
        if (in.predator()) return 0f;
        float add = food.waste() ? 2.0f : food.scrap() ? 0.8f : food.grassLike() ? 0.35f : 0f;
        if (add <= 0f) return 0f;
        float cap = spec.begins() + POOR_FOOD_MARGIN;
        return currentLoad >= cap ? 0f : Math.min(add, cap - currentLoad);
    }

    /** Acute strain from completing a live birth: larger litters and hungry mothers take a deeper draw. */
    public static float liveBirthSpike(int children, float nutritionAfter) {
        float hungryBonus = 10f * Math.clamp((45f - nutritionAfter) / 45f, 0f, 1f);
        return 18f + 5f * Math.max(1, children) + hungryBonus;
    }

    /** Strain from one stem draw cycle: spending below 50 nutrition drains gradually; any unpaid deficit hits hard. */
    public static float stemDrawSpike(float spent, float deficit, float nutritionAfter) {
        return (nutritionAfter < 50f ? Math.max(0f, spent) * 0.4f : 0f) + Math.max(0f, deficit);
    }

    /** Acute load for a child born from a crowded stalk or multi-stalk mother (always crosses onset, heals with good food). */
    public static float crowdedStalkSpike(int stalkCount, int motherTotal) {
        return Math.min(40f, 24f + 2f * Math.max(0, Math.max(stalkCount - 4, motherTotal - 5)));
    }

    /** Whether {@code cause} is a developmental stunting cause that routine hunger/poor-food ticks must not overwrite. */
    public static boolean persistentCause(String cause) {
        return CAUSE_EARLY_FALL.equals(cause) || CAUSE_CROWDED_STALK.equals(cause);
    }
}
