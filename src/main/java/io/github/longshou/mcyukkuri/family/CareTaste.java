package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.perception.Sight;

/** What a parent of these numbers likes of the ways of caring for its young ({@link CareAct}); pure numbers. */
final class CareTaste {
    /** From this share of the parent's size on a young grows too heavy to be lifted on a mouth, and here it is. */
    private static final double LIFT_FROM = .2, LIFT_TO = .4;

    private CareTaste() {}

    /** How much each way of licking is to a parent of these numbers: slow and gentle, lifted by a bold one, the braid of a clever one. */
    static double[] licks(int selfControl, int friendliness, int boldness, int intelligence, double size, boolean braid) {
        return new double[]{.25 + .7 * Sight.ramp(selfControl, 20, 80) + .4 * Sight.ramp(friendliness, 30, 85),
                (.15 + 1.1 * Sight.ramp(boldness, 30, 85)) * (1 - Sight.ramp(size, LIFT_FROM, LIFT_TO)),
                braid ? .4 + 1.1 * Sight.ramp(intelligence, 30, 85) : 0};
    }

    /** The same for feeding: an attached one stays on its mouth, a lively one pecks, a caring one with a braid strokes its back afterwards. */
    static double[] meals(int attachment, int friendliness, int boldness, int selfControl, boolean braid) {
        return new double[]{.25 + .9 * Sight.ramp(attachment, 25, 85), .25 + .5 * Sight.ramp(boldness, 30, 85) + .4 * (1 - Sight.ramp(selfControl, 20, 75)),
                braid ? .4 + 1.0 * Sight.ramp(friendliness, 30, 85) : 0};
    }
}
