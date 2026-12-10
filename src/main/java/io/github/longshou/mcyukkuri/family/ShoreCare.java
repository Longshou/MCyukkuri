package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.motor.geom.OutingPace;

/**
 * How a parent that has just brought its young ashore treats them, and the walk it gives them to its errand (PD-08, user
 * 2026-12-11: 「速度太快……现在的演出怎么放着孩子不管，应该根据数值有演出吧，一般都会照顾孩子吧」). A parent attached enough, or
 * friendly enough, and not starving turns to the young it landed and calls them along; a cold, selfish or starving one only
 * glances and hurries on. The walk is then paced with the slowest young beside it, so nobody is left behind.
 */
public final class ShoreCare {
    public enum Disposition { TEND, HURRY }

    /** A parent below both this attachment and this friendliness is cold; hunger below {@link #STARVING} overrules care. */
    public static final int ATTACHMENT_MIN = 35, FRIENDLINESS_MIN = 50;
    /** The life's own starvation line: a body below it takes its food over anything else. */
    public static final float STARVING = 10;
    /** The errand's own hurry request (the food approach's; at or above {@code Gait.FAST_REQUEST} it runs). */
    public static final double HURRY_REQUEST = 1.15;
    /** A young this far behind (blocks) is trailing the walk: the parent eases to its lag pace. */
    public static final double LAG = 4;

    /** A disposition with the stat that decided it, for the log. */
    public record Decision(Disposition disposition, String reason) {}

    /** What the parent's own numbers make of the young it landed. */
    public static Decision decide(int attachment, int friendliness, float nutrition) {
        if (nutrition < STARVING) return new Decision(Disposition.HURRY, "starving");
        if (attachment < ATTACHMENT_MIN && friendliness < FRIENDLINESS_MIN)
            return new Decision(Disposition.HURRY, "detached");
        return new Decision(Disposition.TEND, attachment >= ATTACHMENT_MIN ? "attached" : "friendly");
    }

    /** The walk request to the errand: a tending parent matches the slowest young's walk, easing to the lag floor while one
     *  trails; a hurrying one takes the errand's own request. */
    public static double request(Decision decision, double slowestWalk, boolean lagging) {
        if (decision.disposition() == Disposition.HURRY) return HURRY_REQUEST;
        double cruise = OutingPace.cruiseRequest(OutingPace.BASE_CARING, slowestWalk);
        return lagging ? OutingPace.lagFloor(cruise, slowestWalk) : cruise;
    }

    private ShoreCare() {}
}
