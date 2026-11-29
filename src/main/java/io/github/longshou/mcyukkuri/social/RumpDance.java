package io.github.longshou.mcyukkuri.social;

/**
 * The rump-shake dance (摇臀舞): who wants to do it, for how long, and who never can. Pure numbers and flags, no entity types;
 * {@link DailyLife} reads the body into {@link Facts} and the traits into {@link #eagerness}.
 *
 * <p>Eagerness is the cheerful, friendly, self-controlless, bold individual's inclination, 0-1. It is the same scale as the dance's
 * wish to break a house rule (the urge {@code NO_DANCING} withholds) and sets how often it dances, how long, and whether it joins
 * another's song.
 */
public final class RumpDance {
    private RumpDance() {}

    /** Below this eagerness an individual keeps to its sway and its song (composed, clever, shy: Patchouli's usual place). */
    public static final double WILLING_FROM = .30;
    /** From this eagerness a ramp weight is full. */
    public static final double KEEN_FROM = .75;
    /** From this eagerness a listener at someone's song or exercise joins in with the dance instead of swaying. */
    public static final double JOINS_FROM = .60;
    /** A strong joy lifts the threshold of the course's own dance down by this much for a fully eager body (praise .25 and play .2 reach the eager only). */
    private static final double JOY_BASE = .5, JOY_REACH = .4;
    /** The longest and shortest solo or shared session, in ticks (6-14 s at the extremes of eagerness). */
    private static final int SESSION_MIN = 120, SESSION_SPAN = 160;
    /** A dancer gets its bowels checked this often while it dances. */
    public static final int LOOSEN_INTERVAL = 20;
    /** Below this bowel load nobody loosens; from 90 the body is already hunting for a toilet and does not start a dance. */
    public static final double LOOSEN_FROM = 30, LOOSEN_FULL = 90;
    /** A self-control at or above this never loosens (the usual range of a composed body); below, the chance grows linearly to 0 self-control. */
    public static final double LOOSEN_CONTROL = 50;
    /** The most likely loosening per check: one in four at the lowest self-control and a full bowel. */
    private static final double LOOSEN_PEAK = .25;

    /**
     * The inclination to dance: friendliness (also the joy lean) and bold spirit raise it, self-control lowers it.
     *
     * @param friendliness trait 0-100
     * @param selfControl  trait 0-100
     * @param boldness     trait 0-100
     */
    public static double eagerness(int friendliness, int selfControl, int boldness) {
        return .5 * friendliness / 100.0 + .3 * (1 - selfControl / 100.0) + .2 * boldness / 100.0;
    }

    private static double ramp(double value, double from, double to) {
        return Math.clamp((value - from) / (to - from), 0, 1);
    }

    /** The share of leisure choices the dance takes: 0 below the willing line, up to the species' song coefficient (Reimu 1.5) when keen. */
    public static double weight(double eagerness, double songCoefficient) {
        return ramp(eagerness, WILLING_FROM, KEEN_FROM) * songCoefficient;
    }

    /** The chance the dance is picked among the leisure kinds: its weight against the baseline of 1.5 for the song and the exercise together. */
    public static double pickChance(double weight) { return weight / (weight + 1.5); }

    /** A session's length in ticks: 6 s for the barely willing, 14 s for the keenest. */
    public static int sessionTicks(double eagerness) { return SESSION_MIN + (int) Math.round(SESSION_SPAN * Math.clamp(eagerness, 0, 1)); }

    /** Whether an individual of this eagerness lets a joy of this strength (0-1) move it to dance: the eager dance for even a small joy. */
    public static boolean joyDances(double eagerness, float strength) {
        return eagerness >= WILLING_FROM && strength >= JOY_BASE - JOY_REACH * eagerness;
    }

    /** Whether a listener of this eagerness joins another's song or exercise with the dance. */
    public static boolean joins(double eagerness) { return eagerness >= JOINS_FROM; }

    /** The body and mind the dance reads, one flag per setting fact that keeps it out of the dance. */
    public record Facts(boolean hatless, boolean bald, boolean hurt, boolean weakOrFrail, boolean footBurned, boolean subdued,
                        boolean unclean, boolean mouthBusy, boolean carrying, boolean notYetExercising, boolean tired) {
        /** Any fact that keeps it from dancing at all (not even a joy course swaps its sway for the dance). */
        public boolean never() {
            return hatless || bald || hurt || weakOrFrail || footBurned || subdued || unclean || mouthBusy || carrying
                    || notYetExercising || tired;
        }
    }

    /** Whether an individual of this eagerness and these facts dances at all. */
    public static boolean may(double eagerness, Facts facts) { return eagerness >= WILLING_FROM && !facts.never(); }

    /**
     * The chance, per {@link #LOOSEN_INTERVAL} ticks of dancing, that a body without self-control lets its stool go: none until the
     * bowel is under real pressure or when self-control holds it, growing with both and full from {@link #LOOSEN_FULL} (a body that
     * full does not start to dance, but one that filled up while dancing can no longer hold it).
     */
    public static double loosenChance(int selfControl, double bowel) {
        double weak = ramp(LOOSEN_CONTROL - selfControl, 0, LOOSEN_CONTROL);
        double pressure = ramp(bowel, LOOSEN_FROM, LOOSEN_FULL);
        return LOOSEN_PEAK * weak * pressure;
    }
}
