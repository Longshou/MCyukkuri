package io.github.longshou.mcyukkuri.social;

/**
 * What a person near by is to one body, as plain numbers: the attitude it takes, how much room it wants and how far the person is on its
 * mind. Every input is an existing value of the body (its wariness of this very person, its boldness, its bond) or something it perceives.
 */
public final class PersonMath {
    /** {@code EASY}: a familiar one, or nobody to mind. */
    public enum Attitude { EASY, CURIOUS, WARY, KEEP_OFF, GUARD, INGRATIATE }

    /** Stepwise stages of one person-near matter (distinct from growth stage). */
    public enum Stage {
        NOTICED, LOOKED, WARY, DRAW_BACK;
        public String id() { return name().toLowerCase(java.util.Locale.ROOT); }
    }

    /**
     * @param wary      its wariness of this person now ({@link SocialDisposition#humanWariness}), 0-1
     * @param quiet     how used it has grown to a person that does nothing, 0-1
     * @param familiar  the bond to this person, 0-1
     * @param care      how much it has to look after near the person (its own young, its home), 0-1, weighed with its attachment
     * @param offered   food in the person's hand, weighed with its hunger, 0-1
     * @param timid     how timid this body is, 0-1
     * @param insolence how strongly it looks down on the person, 0-1
     * @param harmed    true while this body remembers harm from this person
     * @param owned     true for an owned/companion body (polite, does not beg strangers empty-handed)
     */
    public record Reading(double wary, double quiet, double familiar, double bold, double curious, double care, double offered,
                          double distance, double timid, double insolence, boolean harmed, boolean owned) {
        public Reading(double wary, double quiet, double familiar, double bold, double curious, double care, double offered, double distance) {
            this(wary, quiet, familiar, bold, curious, care, offered, distance, 1 - bold, 0, false, false);
        }
        double felt() { return wary * (1 - .55 * quiet); }
    }

    /** The attitude it already takes gives way only to one this much stronger, so a value on the edge does not flicker. */
    private static final double HOLD = .07;
    /** Minimum ticks between calm upward stage steps so a peaceful arrival reads as noticed -> looked -> wary -> draw_back. */
    public static final long STAGE_BEAT = 10;
    /** The least felt wariness or mindedness at which a body is treated as afraid of a person. */
    public static final double FEARED = .45;
    /** The room (blocks) the most wary body wants round itself. */
    private static final double ROOM = 7;
    /** Past its room a person fades from the mind over this distance (blocks). */
    private static final double FADES = 9;

    /** A person this near (blocks) is met: about the distance one talks at. */
    public static final double NEAR = 7;
    /** Somebody this close behind (blocks), both on the move the same way, may be following. */
    private static final double TRAIL_NEAR = 5;
    /** The least pace (blocks a second) that counts as going somewhere. */
    private static final double TRAIL_PACE = .4;

    /** What it does about a person it has turned to look at. */
    public enum Answer { GREET, CURIOUS, BEG, SHOW_OFF, WARY, SLIP }

    /**
     * Who it is decides it, and there is always an answer, never a warning.
     *
     * @param offered food in the person's hand that it would ask for
     * @param cocky   bold enough and looking down on them
     */
    public static Answer answer(Attitude attitude, boolean offered, boolean cocky) {
        if (attitude == Attitude.KEEP_OFF) return Answer.SLIP;
        if (offered || attitude == Attitude.INGRATIATE) return Answer.BEG;
        if (cocky) return Answer.SHOW_OFF;
        if (attitude == Attitude.CURIOUS) return Answer.CURIOUS;
        return attitude == Attitude.EASY ? Answer.GREET : Answer.WARY;
    }

    /**
     * This moment it is being followed: the person is close, the body is going away from them and they are coming after it.
     * {@code away} and {@code after} are the two paces (blocks a second) along the line from the person to the body.
     */
    public static boolean trails(double distance, double away, double after) {
        return distance < TRAIL_NEAR && away > TRAIL_PACE && after > TRAIL_PACE;
    }

    /** How long (ticks) it must be followed before it says so: ten seconds for a timid one, twenty for a bold one. */
    public static int followPatience(double bold) { return 200 + (int) Math.round(200 * bold); }

    /** Severity rank of harm reasons so a stranger blow never downgrades an already-remembered self/kin/friend blow by the same person. */
    public static int harmRank(String kind) {
        return switch (kind == null ? "" : kind) {
            case "struck_me" -> 5;
            case "struck_kin" -> 4;
            case "struck_friend" -> 3;
            case "struck_known" -> 2;
            case "struck_peer" -> 1;
            default -> 0;
        };
    }

    private PersonMath() {}

    public static Attitude attitude(Reading r, Attitude held) {
        Attitude best = held;
        double most = held == null ? Double.NEGATIVE_INFINITY : want(held, r) + HOLD;
        for (var a : Attitude.values()) {
            double want = want(a, r);
            if (want > most) { best = a; most = want; }
        }
        return best;
    }

    static double want(Attitude a, Reading r) {
        double felt = r.felt();
        return switch (a) {
            case EASY -> .22 + .75 * r.familiar - .45 * felt + .12 * r.quiet - (r.harmed ? .25 : 0);
            case CURIOUS -> .18 + .42 * r.curious - .55 * felt - .18 * r.quiet - (r.harmed ? .30 : 0);
            case WARY -> .12 + .50 * felt * (1 - .4 * r.familiar) + (r.harmed ? .15 : 0);
            // Only the badly frightened give a person up at once; one that was harmed by them needs less.
            case KEEP_OFF -> .95 * felt - .22 * r.bold - .20 - .18 * r.insolence + (r.harmed ? .12 : 0);
            case GUARD -> r.care <= 0 ? -1 : r.care * (.25 + .60 * r.bold) + .15 * felt * r.care - .35 * r.familiar;
            case INGRATIATE -> r.offered > 0 ? .15 + .75 * r.offered - .30 * felt
                    : !r.owned && !r.harmed && r.timid >= .65 && felt >= .18 && felt < .68 ? .26 + .35 * r.timid * (1 - .3 * felt) : -1;
        };
    }

    /** Target stage implied by the attitude and pressure right now. */
    public static Stage targetStage(Attitude attitude, double press) {
        if (attitude == Attitude.KEEP_OFF || press > 0) return Stage.DRAW_BACK;
        if (attitude == Attitude.WARY || attitude == Attitude.GUARD) return Stage.WARY;
        if (attitude == Attitude.CURIOUS || attitude == Attitude.INGRATIATE) return Stage.LOOKED;
        return Stage.NOTICED;
    }

    /** Advances the matter stage stepwise unless an urgent escalation (rush, strike, sent off) skips ahead. */
    public static Stage advanceStage(Stage current, Attitude rawAttitude, double press, boolean urgent, long ticksInStage) {
        Stage target = targetStage(rawAttitude, press);
        if (current == null) return urgent ? target : Stage.NOTICED;
        if (urgent) return target.ordinal() > current.ordinal() ? target : current;
        if (target.ordinal() > current.ordinal()) {
            return ticksInStage >= STAGE_BEAT ? Stage.values()[current.ordinal() + 1] : current;
        }
        if (target.ordinal() < current.ordinal()) {
            return ticksInStage >= STAGE_BEAT * 2 ? Stage.values()[current.ordinal() - 1] : current;
        }
        return current;
    }

    /** Caps a raw attitude to match a stepwise stage so EASY does not snap straight to KEEP_OFF without first turning wary. */
    public static Attitude stagedAttitude(Attitude raw, Stage stage) {
        if (raw == Attitude.KEEP_OFF && stage.ordinal() < Stage.DRAW_BACK.ordinal())
            return Attitude.WARY;
        return raw;
    }

    /** How near (blocks) the person may come before it wants more room: nothing for a trusted one, most for the frightened. */
    public static double room(double wary, double quiet) {
        return ROOM * Temperament.ramp(wary, .35, .9) * (1 - .55 * quiet);
    }

    public static double room(double wary, double quiet, double marginScale) {
        return room(wary, quiet) * Math.max(1, marginScale);
    }

    /**
     * How much the person holds its attention, 0-1: all of its wariness inside its room, less with distance and with quiet, and a person
     * it has lost from sight and cannot place stays on its mind.
     */
    public static double alert(double wary, double quiet, double distance) {
        double room = room(wary, quiet);
        return Math.clamp(wary * (1 - .55 * quiet) * (1 - Temperament.ramp(distance, room + 1, room + 1 + FADES)), 0, 1);
    }

    /** What is left of a want while a person is on its mind: {@code openness} says how safe the body has to feel for that act. */
    public static double ease(double openness, double alert) { return 1 - Math.clamp(openness, 0, 1) * alert; }

    /** How strongly it wants its room back; pressed hard, that comes before its errands ({@link #URGENT_PRESS}). */
    public static double keepOffWant(double press) { return 48 + 44 * press; }
    public static final double URGENT_PRESS = .5;

    /** Ticks a still person needs until the body is used to it: half a minute for a bold one, two and a half for a timid one. */
    public static int settling(double bold) { return (int) Math.round(3000 - 2400 * bold); }

    /** Identity-scaled settling ticks: wild bodies warm up slowly, owned bodies sooner. */
    public static int settling(double bold, Disposition.Group group) {
        return (int) Math.round(settling(bold) * Disposition.settlingFactor(group));
    }

    /** Advances habituation ticks only while the same person is perceived awake; absence or sleep cools it back toward zero. */
    public static long advanceQuiet(long quietTicks, long elapsed, boolean perceivedAwake, int settling) {
        if (elapsed <= 0) return Math.clamp(quietTicks, 0, settling);
        long next = perceivedAwake ? quietTicks + elapsed : quietTicks - elapsed;
        return Math.clamp(next, 0, settling);
    }

    /** How long it stands and looks at a person it has just noticed (ticks). */
    public static int look(double wary) { return 20 + (int) Math.round(50 * wary); }

    /** True while a known harmer has not yet settled into calm presence. */
    public static boolean activeHarm(boolean knowsHarmer, double quiet) { return knowsHarmer && quiet < 1; }

    /** Whether a body's current attitude and felt wariness toward a person amount to fear (blocks play and contests). */
    public static boolean afraid(Attitude attitude, double wary, double quiet, double press) {
        return attitude == Attitude.KEEP_OFF
                || attitude == Attitude.WARY && (wary * (1 - .55 * quiet) >= FEARED || press > 0);
    }
}
