package io.github.longshou.mcyukkuri.mind;

import java.util.UUID;

/**
 * Pure unease magnitudes and stable event identities for kin loss and self-offering (docs/features/behavior-and-mind.md 情绪链).
 * No Minecraft types: callers supply live personality stats and {@code social/Bonds#closeness}, then feed the result into
 * {@link MindLife#impulse} / {@link MindLife#felt} on {@link Sweetness.Channel#LOSS}.
 *
 * <p>Grave losses are high by common sense: one close-kin death (parent, mate, own child; closeness 0.85–1.0) lands in the high band
 * (~52–60 for a middling body, higher for attached/timid, lower for detached/stoic), while distant kin and acquaintances scale down sharply
 * via {@code closeness^1.35}. Every door of the same death (offering ASK/INSIST/GIVE, dying words, death, found remains) shares one
 * {@link #kinLossId} so it is credited once at its high-water mark; distinct deaths damp mildly on {@link Sweetness#GRAVE_LOSS}.
 */
public final class GriefMath {
    /** Bucket fade time constant (ticks, 15 s) for LOSS-class events (matches {@link EmotionEvent#FAMILY_DEATH}). */
    public static final int LOSS_TAU = 300;
    /** Close-kin death base for a middling body (50/50/50) at closeness 1.0, shifted by attachment, self-control and boldness (44–76). */
    private static final float CLOSE_MID = 60f, ATT_SPAN = 16f, SC_SPAN = 12f, BOLD_SPAN = 4f;
    /** Closeness exponent so close kin (0.85–1.0) stay high while distant kin and acquaintances (0.25–0.45) stay much lower. */
    private static final double CLOSENESS_POWER = 1.35;
    /** Strictly ascending fractions of {@link #deathMag} for offering and dying stages under one {@link #kinLossId}. */
    private static final float ASK_FRACTION = .25f, INSIST_FRACTION = .40f, DYING_RECIPIENT_FRACTION = .50f, DYING_KIN_FRACTION = .25f;
    /** Additional grief of taking the first bite of a parent's offered body (0–6, shifted by attachment and self-control). */
    private static final float OFFER_BITE_MAX = 6f;

    private GriefMath() {}

    /**
     * Unease magnitude of one kin death before recency damping. At closeness 1.0, ranges from 44 (detached/stoic/bold: att<=20, sc>=80,
     * bold>=80) through 60 (middling: 50/50/50) to 76 (clinging/impulsive/timid: att>=80, sc<=20, bold<=20); scaled by
     * {@code clamp(closeness, 0, 1)^1.35}.
     */
    public static float deathMag(int attachment, int selfControl, int boldness, float closeness) {
        float c = Math.clamp(closeness, 0f, 1f);
        if (c <= 0) return 0;
        float rAtt = Sweetness.ramp(attachment, 20, 80);
        float rSc = Sweetness.ramp(selfControl, 20, 80);
        float rBold = Sweetness.ramp(boldness, 20, 80);
        float close = CLOSE_MID + ATT_SPAN * (rAtt - .5f) - SC_SPAN * (rSc - .5f) - BOLD_SPAN * (rBold - .5f);
        return close * (float) Math.pow(c, CLOSENESS_POWER);
    }

    /** Pre-death offering dread at {@code ASK}: 25% of the parent's full {@link #deathMag} under the same {@link #kinLossId}. */
    public static float offerAskMag(float deathMag) { return Math.max(0, deathMag * ASK_FRACTION); }

    /** Pre-death offering dread at {@code INSIST}: 40% of the parent's full {@link #deathMag} under the same {@link #kinLossId}. */
    public static float offerInsistMag(float deathMag) { return Math.max(0, deathMag * INSIST_FRACTION); }

    /** Dying-stage grief when witnessing kin begin dying: 50% of {@link #deathMag} for the offering recipient, 25% for other kin. */
    public static float dyingMag(float deathMag, boolean recipient) {
        return Math.max(0, deathMag * (recipient ? DYING_RECIPIENT_FRACTION : DYING_KIN_FRACTION));
    }

    /** Extra grief of biting a parent's offered body (0–6): stoic/aloof 0, middling 2.25, clinging/impulsive 6. */
    public static float offerBite(int attachment, int selfControl) {
        return OFFER_BITE_MAX * Sweetness.ramp(attachment, 20, 80) * (1 - .5f * Sweetness.ramp(selfControl, 20, 80));
    }

    public static String kinLossId(UUID lost) { return "kin_loss:" + lost; }
    public static String stemLossId(UUID broodId) { return "stem_loss:" + broodId; }
    public static String offerBiteId(UUID parent) { return "offer_bite:" + parent; }
}
