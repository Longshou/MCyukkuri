package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.social.Temperament;

/**
 * Pure stat-scaled rules for wearing a raincoat: who may wear it, when a pregnant pet asks its owner
 * to take it off before a live birth, and how hard an unremoved coat crushes a newborn (no Minecraft imports).
 */
public final class RaincoatRules {
    /** Earliest and latest pre-birth leads (ticks before term) at which a wearing mother asks for help. */
    public static final int ASK_LEAD_MIN = 900, ASK_LEAD_SPAN = 900;
    /** Action taken by an urgent pre-birth coat-removal plea against the pet's currently open request. */
    public enum UncoatAction { SKIP, REPEAT_VOICE, OPEN, PREEMPT }

    /** Shortest and longest intervals (ticks) between repeated pre-birth pleas. */
    public static final int ASK_EVERY_MIN = 160, ASK_EVERY_SPAN = 200;
    /** Minimum crush damage dealt when a live child is born under a raincoat, before clamping to leave 1 HP. */
    public static final float CRUSH_MIN_DAMAGE = 2f;
    /** Fraction of max health crushed when a live child is born under a raincoat. */
    public static final float CRUSH_HEALTH_FRACTION = 0.5f;

    private RaincoatRules() {}

    /** Whether a pair (or single subject when {@code partnerRaincoated} is false) may mate or conceive while wearing a raincoat. */
    public static boolean canMate(boolean selfRaincoated, boolean partnerRaincoated) {
        return !selfRaincoated && !partnerRaincoated;
    }

    /** Refusal key for putting a raincoat on, or null when it may be worn. */
    public static String canWear(boolean grown, boolean swaddled, boolean raincoated, boolean notCalm) {
        if (raincoated) return "already";
        if (swaddled) return "swaddled";
        if (!grown) return "too_young";
        if (notCalm) return "not_calm";
        return null;
    }

    /** Ticks before term when a mother wearing a raincoat starts looking for her owner to take it off. */
    public static int askLead(Temperament t) {
        double urgency = 0.5 * t.clever() + 0.3 * t.timid() + 0.2 * t.attached();
        return ASK_LEAD_MIN + (int) Math.round(ASK_LEAD_SPAN * Math.clamp(urgency, 0.0, 1.0));
    }

    /** Ticks between repeated pre-birth pleas while the raincoat is still on. */
    public static int askEvery(Temperament t) {
        double wait = 0.6 * t.patient() + 0.4 * (1.0 - t.attached());
        return ASK_EVERY_MIN + (int) Math.round(ASK_EVERY_SPAN * Math.clamp(wait, 0.0, 1.0));
    }

    /** Next game tick at which the mother may repeat or reopen her pre-birth coat-removal plea. */
    public static long nextUncoatAt(long now, Temperament t) {
        return now + askEvery(t);
    }

    /**
     * Decides how an urgent pre-birth plea interacts with an open request: it opens when idle,
     * preempts a casual request, repeats its voice without resetting lifetime when already open,
     * and leaves another urgent request intact.
     */
    public static UncoatAction uncoatAction(boolean hasPending, boolean pendingUncoat, boolean pendingCasual) {
        if (!hasPending) return UncoatAction.OPEN;
        if (pendingUncoat) return UncoatAction.REPEAT_VOICE;
        return pendingCasual ? UncoatAction.PREEMPT : UncoatAction.SKIP;
    }

    /** Whether a mother wearing a raincoat with an active live brood should ask her owner to remove it now. */
    public static boolean shouldAskBirthHelp(boolean raincoated, boolean liveBrood, int ticksLeft, Temperament t) {
        return raincoated && liveBrood && ticksLeft <= askLead(t);
    }

    /**
     * Whether a raincoated body still feels driven to flee from rain: only while already wet past its own
     * rain tolerance (e.g. soaked before putting the coat on or from bathing/water), fading away as it dries.
     */
    public static boolean fleesRain(boolean raincoated, float wetness, float tolerance, boolean darkeningEarly) {
        if (raincoated) return wetness >= tolerance;
        return wetness >= tolerance || darkeningEarly;
    }

    /**
     * Survivable crush damage when a live child is born under an unremoved raincoat; leaves at least 1 HP.
     */
    public static float crushDamage(float currentHealth, float maxHealth) {
        if (currentHealth <= 1f) return 0f;
        float desired = Math.max(CRUSH_MIN_DAMAGE, maxHealth * CRUSH_HEALTH_FRACTION);
        return Math.min(desired, currentHealth - 1f);
    }
}
