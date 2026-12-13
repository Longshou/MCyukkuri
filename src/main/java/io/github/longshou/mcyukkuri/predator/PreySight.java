package io.github.longshou.mcyukkuri.predator;

/**
 * What a hunting predator makes out of prey standing in grass: open prey is seen across the whole hunt range, covered prey
 * only within a range that grows with the predator's HUNTING grade, shrinks with the prey's WILD_SURVIVAL grade, and
 * grows when the prey moves. How well the vegetation hides a body is its height over the body's own height
 * ({@link #concealment}), so a baby disappears in short grass an adult barely crouches behind; a body that sinks deeper
 * than full cover ({@link #margin}) is made out from ever nearer, so a baby in a fern is found only at a step's distance
 * while an adult in the same fern is found from afar; the same cover also gives a struck prey a chance to slip the blow. The two grades are each body's own, set once from its traits and age.
 * Pure; {@link PreyEyes} reads the bodies.
 */
public final class PreySight {
    /** Blocks within which a hunter makes out still prey in cover at HUNTING grade 0, and the gain per grade (grades run 0..3: 4..16 blocks). */
    static final double BASE_DETECT = 4, DETECT_PER_GRADE = 4;
    /** Prey that moves in cover shows itself: its detect range is this much longer. */
    static final double MOVING_FACTOR = 1.5;
    /** Each WILD_SURVIVAL grade shortens the range at which a hunter sees the prey by this share (grade 3: 45%). */
    static final double HIDING_PER_GRADE = .15;
    /** Blocks per tick above which the prey counts as moving. */
    static final double MOVING_SPEED = .05;
    /** Cover at or below half the body's height hides nothing; at one and a half times its height it hides the body fully. */
    static final double COVER_EXPOSED = .5, COVER_FULL = 1.5;
    /** Past full cover a body that sits lower still is harder to make out: the covered range divides by how many times the cover's
     *  height exceeds the height that already hides the body fully, up to this many times. */
    static final double MAX_MARGIN = 8;
    /** A struck prey's own share of slipping the blow in full cover, still and moving (moving prey is seen and followed). */
    static final double STILL_AVOID = .55, MOVING_AVOID = .25;
    /** Each grade of WILD_SURVIVAL over HUNTING adds this share of avoidance at full cover, and the floor a strike in any
     *  cover keeps leaves that share of the concealment alone. */
    static final double AVOID_PER_GRADE = .07, AVOID_FLOOR = .05;
    /** No strike is ever slipped more often than this. */
    static final double AVOID_CEILING = .75;

    private PreySight() {}

    /** The 0..3 grade of a 0..1 score: quarters. */
    static int gradeOf(double score) { return Math.clamp((int) (score * 4), 0, 3); }

    /** A hunter's own score: boldness and intelligence, and the years of an adult. */
    static double huntScore(int boldness, int intelligence, boolean adult) {
        return .5 * boldness / 100 + .3 * intelligence / 100 + (adult ? .2 : 0);
    }

    /** A prey's own score: self-control and intelligence, and the years of an adult. */
    static double hidingScore(int selfControl, int intelligence, boolean adult) {
        return .5 * selfControl / 100 + .3 * intelligence / 100 + (adult ? .2 : 0);
    }

    /** The farthest distance (blocks) at which this hunter makes out this covered prey. */
    static double detectRange(int hunting, int survival, boolean moving) {
        return (BASE_DETECT + DETECT_PER_GRADE * hunting) * (moving ? MOVING_FACTOR : 1) * (1 - HIDING_PER_GRADE * survival);
    }

    /** How fully the vegetation hides a body of this height, 0 (open) to 1 (fully hidden): cover below half the body's
     *  height leaves it exposed, and from half to one and a half body heights the cover deepens continuously. */
    static double concealment(double coverHeight, double preyHeight) {
        if (coverHeight <= 0 || preyHeight <= 0) return 0;
        double ratio = coverHeight / preyHeight;
        return Math.clamp((ratio - COVER_EXPOSED) / (COVER_FULL - COVER_EXPOSED), 0, 1);
    }

    /** How many times deeper than full cover this body sits, 1 (exactly fully hidden, or hidden less) up to {@link #MAX_MARGIN}:
     *  a baby (.10) in a fern (.85) sits 5.7 times deeper, an adult (.53) in the same fern 1.1 times. */
    static double margin(double coverHeight, double preyHeight) {
        if (coverHeight <= 0 || preyHeight <= 0) return 1;
        return Math.clamp(coverHeight / preyHeight / COVER_FULL, 1, MAX_MARGIN);
    }

    /** The farthest distance (blocks) at which this hunter makes out prey under this cover: open prey is unbounded (the
     *  caller bounds it by the hunt range), lighter cover lengthens the range continuously, full cover is the plain
     *  formula, and a body sunk {@code margin} times deeper than full cover shortens it by that factor. */
    static double detectRange(int hunting, int survival, boolean moving, double concealment, double margin) {
        if (concealment <= 0) return Double.POSITIVE_INFINITY;
        // Half cover doubles the full-cover range, a quarter cover quadruples it; below a quarter the shrunken body already
        // stands out of the vegetation, so the range stops growing.
        return detectRange(hunting, survival, moving) / Math.max(.25, concealment) / margin;
    }

    /** Whether prey at {@code distance} is made out: open prey always (the caller bounds it by the hunt range), covered prey within its detect range. */
    static boolean seen(double distance, boolean covered, boolean moving, int hunting, int survival) {
        return !covered || distance <= detectRange(hunting, survival, moving);
    }

    /** Whether prey under this cover at {@code distance} is made out. */
    static boolean seen(double distance, double concealment, double margin, boolean moving, int hunting, int survival) {
        return concealment <= 0 || distance <= detectRange(hunting, survival, moving, concealment, margin);
    }

    /** The chance that prey under this cover slips an incoming strike: deeper cover, still prey and a prey's own
     *  WILD_SURVIVAL over the hunter's HUNTING all raise it; at least a sliver of the concealment always remains, and it
     *  never grows past three quarters. Zero in the open. */
    static double coverAvoidChance(double concealment, boolean moving, int hunting, int survival) {
        if (concealment <= 0) return 0;
        double base = (moving ? MOVING_AVOID : STILL_AVOID) + AVOID_PER_GRADE * (survival - hunting);
        return Math.clamp(base * concealment, AVOID_FLOOR * concealment, AVOID_CEILING);
    }
}
