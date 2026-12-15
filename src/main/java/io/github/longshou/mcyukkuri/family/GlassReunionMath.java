package io.github.longshou.mcyukkuri.family;

import static io.github.longshou.mcyukkuri.social.Temperament.ramp;

/**
 * The pure numbers of a parent's pull towards a child she sees across glass and cannot walk to. Every term is a ramp moved by the
 * parent's own temperament (an interval, not a switch); the child's distress is read from what she sees of it (its cries, its
 * panic, its hunger). A calm child close to a composed parent stays below {@link #START} and is left alone; a far or crying one,
 * or one kept apart for minutes, pulls an attached parent to the pane.
 */
public final class GlassReunionMath {
    /** The urgency at which she goes to the pane: 0.40 of a pull that tops out at 1. Closed for a calm child within a few blocks
     *  of an average mother, open once the child is 7 blocks off, crying, or kept apart for minutes. */
    public static final double START = .40;

    private GlassReunionMath() {}

    /** How distressed the child looks: the strongest of its unease (15..70), its panic and its hunger (nutrition 35..10), 0..1. */
    public static double distress(double unease, boolean panicking, double nutrition) {
        return Math.max(Math.max(ramp(unease, 15, 70), panicking ? 1 : 0), ramp(35 - nutrition, 0, 25));
    }

    /** The pull, 0..1: distance (3.5..7.5 blocks), distress and time apart (2 minutes) weighed by how much the child means to her,
     *  less the ease of a composed parent whose child is near and calm. */
    public static double urgency(double distance, double distress, int apartTicks, int attachment, int friendliness, int selfControl) {
        double far = ramp(distance, 3.5, 7.5);
        double time = ramp(apartTicks, 0, 2400);
        double need = Math.clamp(.65 * far + .70 * distress + .45 * time, 0, 1);
        double care = .55 + .45 * (.6 * ramp(attachment, 20, 80) + .4 * ramp(friendliness, 20, 80));
        double calm = (1 - distress) * (1 - far) * .25 * ramp(selfControl, 20, 80);
        return Math.clamp(need * care - calm, 0, 1);
    }

    public static boolean due(double urgency) { return urgency >= START; }
}
