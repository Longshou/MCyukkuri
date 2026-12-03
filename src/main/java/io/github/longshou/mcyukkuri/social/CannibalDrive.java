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

    /** What the tie to the dead adds to the will to guard its body: mate 28, own young 30, other kin 18; grieving adds 12, 10, 8, scaled by {@code closeness} (0-1). */
    static double bondBonus(boolean mate, boolean child, boolean mourning, float closeness) {
        double base = mate ? (mourning ? 40 : 28) : child ? (mourning ? 40 : 30) : (mourning ? 26 : 18);
        return base * Math.clamp(closeness, 0f, 1f);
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

    /** Below this score a child cannot bring itself to eat the body its parent gave it (it weeps beside it instead). */
    static final double ACCEPT_AT = 50;

    /** How badly it needs the meal: half from the missing nutrition (full at 0, none from 2 up), half from the health lost (full at 0, none from half up). */
    static double needUrgency(float nutrition, float healthRatio) {
        return .5 * Temperament.ramp(2 - nutrition, 0, 2) + .5 * Temperament.ramp(.5 - healthRatio, 0, .5);
    }

    /** The instinct to live: nothing above 35% health, 45 at 10% or less, so nobody starves beside the gift it was given. */
    static double instinctFloor(float healthRatio) {
        return 45 * Temperament.ramp(.35 - healthRatio, 0, .25);
    }

    /**
     * Whether a child can eat the body its parent offered: the need and the instinct for life for it, a composed (patient) or selfish
     * nature for it, clinging attachment and timidity against it, and little fondness for the giver lets it eat more easily.
     * {@code affinity} is the closeness to the dead (0-100).
     */
    static double acceptScore(double needUrgency, double instinctFloor, double patient, double selfish, double attached, double timid, int affinity) {
        return 45 + 30 * needUrgency + instinctFloor + 20 * patient + 20 * selfish - 35 * attached - 15 * timid
                + 10 * (1 - Math.clamp(affinity, 0, 100) / 100.0);
    }

    /** Ticks before the first bite of an accepted gift: 5 for the one that bites at once, up to 40 for the one that pauses tearfully. */
    static int biteHesitation(double acceptScore) {
        return (int) Math.round(Math.clamp(70 - acceptScore, 5, 40));
    }

    /** Ticks a refusing child stays weeping beside the body before it weighs the meal again: 140, up to 240 for the clinging one that is not yet desperate. */
    static int refuseHold(double attached, double needUrgency) {
        return (int) Math.round(140 + 100 * attached * (1 - needUrgency));
    }

    /** Continuous ASK duration (60–97 ticks inside Gate.SELF_OFFER): timider parents hold longer before insisting. */
    static int offerAskTicks(Temperament t) {
        return 60 + (int) Math.round(50.0 * t.timid());
    }

    /** Continuous borderline waver probability rolled once mid-INSIST (~0.23 at gate edge, ~0.08 at boldness 60, 0 at boldness >= 80). */
    static double offerWaverChance(Temperament t) {
        return 0.5 * t.timid() * (1.0 - 0.5 * t.caring());
    }

    boolean willing() { return score >= threshold; }
}
