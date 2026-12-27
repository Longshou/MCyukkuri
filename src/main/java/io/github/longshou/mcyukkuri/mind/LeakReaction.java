package io.github.longshou.mcyukkuri.mind;

/**
 * Pure personality-and-age decision rules for reactions to a leak or urine puddle
 * (the leaker, bystanders by relation, and intentional taunt-peeing by scoundrel offspring).
 * Zero Minecraft imports so unit tests stay deterministic.
 */
public final class LeakReaction {
    public static final float MIN_TAUNT_URINE = 10f;
    public static final float TAUNT_MAX_AMOUNT = 18f;

    public enum SelfStyle { HAPPY_GIGGLE, TAUNT, CRY, ASHAMED, UNBOTHERED }
    public enum BystanderRole { MOTHER, SIBLING, FRIEND, STRANGER }
    public enum BystanderAction { NONE, COMFORT, CLEAN, ADMONISH, LAUGH, SHRINK, DISGUST }

    private LeakReaction() {}

    /** How the one who leaked feels and looks afterward, by age and character. */
    public static SelfStyle self(float growth, int selfControl, int attachment, int boldness, int friendliness,
                                 boolean joy, boolean deliberate) {
        if (deliberate) return SelfStyle.TAUNT;
        if (joy) return SelfStyle.HAPPY_GIGGLE;
        double age = Math.clamp(growth, 0f, 1f);
        double ctrl = Math.clamp(selfControl / 100.0, 0.0, 1.0);
        double attach = Math.clamp(attachment / 100.0, 0.0, 1.0);
        double brave = Math.clamp(boldness / 100.0, 0.0, 1.0);
        double friendly = Math.clamp(friendliness / 100.0, 0.0, 1.0);

        double cryScore = (1.0 - age) * 0.65 + (1.0 - brave) * 0.35 + 0.15 * attach - 0.25 * ctrl;
        double shameScore = 0.50 * ctrl + 0.30 * attach + 0.15 * friendly + 0.05 * age - 0.15 * brave;
        double shrugScore = (1.0 - ctrl) * 0.50 + brave * 0.35 + (1.0 - attach) * 0.20 - 0.15 * friendly;

        if (cryScore >= shameScore && cryScore >= shrugScore) return SelfStyle.CRY;
        if (shrugScore > shameScore) return SelfStyle.UNBOTHERED;
        return SelfStyle.ASHAMED;
    }

    /** How a witness who saw the leak or puddle responds, by role and character. */
    public static BystanderAction bystander(BystanderRole role, int friendliness, int boldness,
                                            int selfControl, int attachment,
                                            boolean deliberate, boolean isBaby) {
        double friendly = Math.clamp(friendliness / 100.0, 0.0, 1.0);
        double brave = Math.clamp(boldness / 100.0, 0.0, 1.0);
        double ctrl = Math.clamp(selfControl / 100.0, 0.0, 1.0);
        double attach = Math.clamp(attachment / 100.0, 0.0, 1.0);
        double caring = 0.7 * friendly + 0.3 * attach;

        if (deliberate) {
            return switch (role) {
                case MOTHER -> ctrl >= 0.35 || friendly >= 0.45 ? BystanderAction.ADMONISH : BystanderAction.LAUGH;
                case SIBLING -> 0.5 * (1.0 - friendly) + 0.5 * brave >= 0.48 ? BystanderAction.LAUGH : BystanderAction.SHRINK;
                case FRIEND, STRANGER -> BystanderAction.DISGUST;
            };
        }
        return switch (role) {
            case MOTHER -> {
                if (caring >= 0.35) yield (isBaby || friendly >= 0.60 && ctrl >= 0.40) ? BystanderAction.CLEAN : BystanderAction.COMFORT;
                yield ctrl >= 0.55 ? BystanderAction.ADMONISH : BystanderAction.DISGUST;
            }
            case SIBLING -> {
                double laugh = 0.45 * (1.0 - friendly) + 0.35 * brave + 0.20 * (1.0 - ctrl);
                double shrink = 0.40 * (1.0 - brave) + 0.35 * friendly + 0.25 * ctrl;
                yield laugh >= shrink ? BystanderAction.LAUGH : BystanderAction.SHRINK;
            }
            case FRIEND -> friendly >= 0.65 && attach >= 0.55 ? BystanderAction.COMFORT : BystanderAction.DISGUST;
            case STRANGER -> BystanderAction.DISGUST;
        };
    }

    /** True when a parent's innate numbers mark them as a harsh/unrestrained scoundrel. */
    public static boolean isScoundrelParent(int friendliness, int selfControl) {
        return friendliness <= 35 && selfControl <= 40;
    }

    /**
     * Chance that an individual taunting a rival or person pees at them on purpose.
     * Driven by own meanness/impulsiveness/boldness, parent scoundrel trait, age (highest for children),
     * and bladder fullness (0 below {@link #MIN_TAUNT_URINE}).
     */
    public static float tauntPeeChance(float growth, float urine, int friendliness, int selfControl,
                                       int boldness, boolean parentScoundrel) {
        if (urine < MIN_TAUNT_URINE) return 0f;
        float mean = Math.clamp((45f - friendliness) / 35f, 0f, 1f);
        float imp = Math.clamp((45f - selfControl) / 35f, 0f, 1f);
        float bold = Math.clamp((boldness - 35f) / 45f, 0f, 1f);
        float attitude = mean * imp * (0.4f + 0.6f * bold);
        if (attitude <= 0.01f && !parentScoundrel) return 0f;

        float young = 1f - Math.clamp(growth, 0f, 1f);
        float fill = Math.clamp((urine - MIN_TAUNT_URINE) / 60f, 0f, 1f);
        float base = 0.58f * attitude + (parentScoundrel ? 0.22f : 0f);
        return Math.clamp(base * (0.15f + 0.85f * young) * (0.35f + 0.65f * fill), 0f, 0.78f);
    }

    public static float tauntPeeAmount(float urine) {
        return urine < MIN_TAUNT_URINE ? 0f : Math.min(urine, TAUNT_MAX_AMOUNT);
    }
}
