package io.github.longshou.mcyukkuri.social;

record CannibalDrive(double score, double threshold) {
    static CannibalDrive hunt(float nutrition, Temperament traits, int fear, double powerDifference, int scorn) {
        double score = 55 + (12 - nutrition) * 3 + traits.boldness() * .25
                - traits.friendliness() * .45 - traits.selfControl() * .2 - fear * .5 + powerDifference;
        return new CannibalDrive(score, Math.max(45, scorn));
    }

    /**
     * Eating a body of its own kind (fresh = 0, stale = 1; rotten is never considered). Only below nutrition 4 does it come up,
     * and then only a body whose friendliness and self-control are both clearly low brings itself to it: at 50/50 even full
     * starvation stays under the threshold. Relatives and bodies it was fond of are harder still.
     */
    static CannibalDrive carrion(float nutrition, int stage, int friendliness, int selfControl, boolean related, int affection) {
        double score = 39 + 4 * (4 - nutrition) - friendliness * .35 - selfControl * .3 - 10 * stage
                - (related ? 20 : 0) - Math.max(0, affection) * .2;
        return new CannibalDrive(score, 35);
    }

    boolean willing() { return score >= threshold; }
}
