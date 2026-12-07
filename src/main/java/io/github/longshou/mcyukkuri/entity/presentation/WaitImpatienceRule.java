package io.github.longshou.mcyukkuri.entity.presentation;

import io.github.longshou.mcyukkuri.social.Temperament;

/**
 * Pure stat-driven rule for the single mid-wait impatience beat shared by playground waiting ({@code PlayLife}) and forced
 * lane waiting ({@code Encounter}). No Minecraft or entity types: unit-tested directly.
 */
public final class WaitImpatienceRule {
    /** Earliest and latest share of the individual's wait budget at which the impatience beat fires (0.50..0.75, ~0.625 average). */
    public static final double EARLY_SHARE = 0.50;
    public static final double SHARE_SPAN = 0.25;

    private WaitImpatienceRule() {}

    /** Tick within {@code waitBudget} at which the impatience beat fires: earlier for an impatient body, later for a patient one. */
    public static int triggerTick(double patient, int waitBudget) {
        double share = EARLY_SHARE + SHARE_SPAN * Math.clamp(patient, 0.0, 1.0);
        return Math.max(1, (int) Math.round(Math.max(1, waitBudget) * share));
    }

    /** The band of the impatience beat, scaled in sharpness by {@code patient} (0..1): the row owns its face and clip. */
    public static String band(double patient) {
        if (patient < Temperament.LOW35) return "impatient";
        if (patient < Temperament.TOP35) return "restless";
        return "patient";
    }
}
