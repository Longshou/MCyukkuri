package io.github.longshou.mcyukkuri.social;

record CannibalDrive(double score, double threshold) {
    /** Below this a kin who saw a body being eaten only looks on (the witness reaction); at or above it guards the body. */
    static final double GUARD_WILL = 55;
    /** Fear of a perceived guard takes this much of the carrion score per point. */
    static final double GUARD_FEAR_WEIGHT = .25;

    static CannibalDrive hunt(float nutrition, Temperament traits, int fear, double powerDifference, int scorn) {
        double score = 55 + (12 - nutrition) * 3 + traits.boldness() * .25
                - traits.friendliness() * .45 - traits.selfControl() * .2 - fear * .5 + powerDifference;
        return new CannibalDrive(score, Math.max(45, scorn));
    }

    /**
     * Eating a body of its own kind (fresh = 0, stale = 1; rotten is never considered). Only below nutrition 4 does it come up,
     * and then only a body whose friendliness and self-control are both clearly low brings itself to it: at 50/50 even full
     * starvation stays under the threshold. Relatives and bodies it was fond of are harder still, and so is the fear of a
     * guard it perceives beside the body ({@code guardFear}, the worst fear among the adults it sees close to the remains).
     */
    static CannibalDrive carrion(float nutrition, int stage, int friendliness, int selfControl, boolean related, int affection, int guardFear) {
        double score = 39 + 4 * (4 - nutrition) - friendliness * .35 - selfControl * .3 - 10 * stage
                - (related ? 20 : 0) - Math.max(0, affection) * .2 - guardFear * GUARD_FEAR_WEIGHT;
        return new CannibalDrive(score, 35);
    }

    /** What the tie to the dead adds to the will to guard its body: mate 28, own young 30, other kin 18; grieving adds 12, 10, 8. */
    static double bondBonus(boolean mate, boolean child, boolean mourning) {
        if (mate) return mourning ? 40 : 28;
        if (child) return mourning ? 40 : 30;
        return mourning ? 26 : 18;
    }

    /** The will to guard a kin body against the one eating it (starvation of its own weighs against it); {@link #willing} means guard, otherwise it only witnesses. */
    static CannibalDrive guard(double bondBonus, int friendliness, int attachment, int boldness, int selfControl, int affinity, float nutrition) {
        double will = bondBonus + .45 * friendliness + .15 * attachment + .15 * boldness + .10 * selfControl
                + .25 * Math.max(0, affinity) - .8 * Math.max(0, 12 - nutrition);
        return new CannibalDrive(will, GUARD_WILL);
    }

    /** How long a timid guard keeps protesting before it gives up: 480 ticks, up to 720 for a devoted, self-controlled one (shorter than the 900 of the whole guard). */
    static int persistence(int attachment, int selfControl) {
        return (int) Math.round(480 + 240 * Temperament.ramp(attachment + selfControl, 60, 180));
    }

    /** Ticks a driven-off eater does not look for a meal again: 120, up to 480 as its fear of the one that drove it rises to 60. */
    static int hesitation(int fear) {
        return (int) Math.round(120 + 360 * Temperament.ramp(fear, 0, 60));
    }

    boolean willing() { return score >= threshold; }
}
