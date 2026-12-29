package io.github.longshou.mcyukkuri.social;

/**
 * What a person near by is to one body, as plain numbers: the attitude it takes, how much room it wants and how far the person is on its
 * mind. Every input is an existing value of the body (its wariness of this very person, its boldness, its bond) or something it perceives.
 */
public final class PersonMath {
    /**
     * What a body settles on from one continuous weighing of wish for contact against felt wariness:
     * {@code EASY} (trusted / well-treated owned / rare kind & bold), {@code WARY} (watches from a distance; bold & curious edges nearer),
     * {@code HESITATE} (high wish yet high wariness & timid: wants to come closer and dares not),
     * {@code KEEP_OFF} (avoids — the normal wild case), {@code GUARD} (stays by young or den), {@code INSOLENT} (bold & low manners).
     */
    public enum Attitude { EASY, WARY, HESITATE, KEEP_OFF, GUARD, INSOLENT }

    /** Stepwise stages of one person-near matter (distinct from growth stage). */
    public enum Stage {
        NOTICED, LOOKED, WARY, DRAW_BACK;
        public String id() { return name().toLowerCase(java.util.Locale.ROOT); }
    }

    /**
     * @param wary       its wariness of this person now ({@link SocialDisposition#humanWariness}), 0-1
     * @param quiet      how used it has grown to a person that does nothing, 0-1
     * @param familiar   the bond to this person, 0-1
     * @param care       how much it has to look after near the person (its own young, its home), 0-1, weighed with its attachment
     * @param begCourage hunger overcoming fear of this person ({@code HungryBeg.weigh}); > 0 only when very hungry with no food found itself
     * @param insolence  how strongly it looks down on the person, 0-1
     * @param harmed     true while this body remembers harm from this person
     * @param owned      true for an owned/companion body
     * @param stray      true for a stray living among people
     * @param wish       its wish for contact with this person ({@link Disposition#contactWish}), 0-1
     */
    public record Reading(double wary, double quiet, double familiar, double bold, double curious, double care,
                          double distance, double insolence, double begCourage, boolean harmed, boolean owned, boolean stray,
                          double wish) {
        public Reading(double wary, double quiet, double familiar, double bold, double curious, double care, double distance) {
            this(wary, quiet, familiar, bold, curious, care, distance, 0, -1, false, false, false, 0);
        }
        public Reading(double wary, double quiet, double familiar, double bold, double curious, double care,
                       double distance, double insolence, double begCourage, boolean harmed, boolean owned, boolean stray) {
            this(wary, quiet, familiar, bold, curious, care, distance, insolence, begCourage, harmed, owned, stray, 0);
        }
        public double felt() { return wary * (1 - .55 * quiet); }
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
    public enum Answer { GREET, WATCH, HESITATE, INSULT, BEG, AVOID }

    /**
     * One answer from the weighing: begging only when hunger overcomes fear ({@code begCourage > 0});
     * otherwise the settled attitude directly.
     */
    public static Answer answer(Attitude attitude, double begCourage, boolean harmed) {
        if (!harmed && begCourage > 0) return Answer.BEG;
        return switch (attitude) {
            case EASY -> Answer.GREET;
            case WARY, GUARD -> Answer.WATCH;
            case HESITATE -> Answer.HESITATE;
            case INSOLENT -> Answer.INSULT;
            case KEEP_OFF -> Answer.AVOID;
        };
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
        double begPull = !r.harmed && r.begCourage > 0 ? Temperament.ramp(r.begCourage, 0, .5) : 0;
        return switch (a) {
            // Wish for contact competes directly with felt wariness in one weighing:
            // wild strangers do not greet (or become at ease merely by standing still); kind & bold wild ones watch calmly;
            // kind & timid hesitates (wants to, dares not) only while calm and unburdened by young; cold & timid avoids.
            case EASY -> !r.owned && !r.stray && r.familiar <= 0
                    ? .20 - .60 * felt + .10 * r.quiet - (r.harmed ? .40 : 0)
                    : .10 + .95 * r.familiar + (r.owned || r.stray ? 1.00 : .60) * r.wish - .72 * felt + .10 * r.quiet
                            + (r.owned ? .75 : 0) - (r.harmed ? .40 : 0) - (r.owned ? 0 : .55 * r.care);
            case WARY -> .12 + .48 * r.curious + .28 * r.bold - .75 * felt + .15 * r.quiet
                    - (r.harmed ? .35 : 0) + (r.stray ? .14 : 0) + .22 * begPull;
            case HESITATE -> r.owned || r.harmed ? -1
                    : -.22 + 1.48 * r.wish + .50 * felt - .90 * r.bold - .35 * r.familiar
                            - 1.35 * Temperament.ramp(felt, .68, .92) - 1.10 * r.care;
            // Avoiding humans is the normal wild case; trust, boldness, high wish and hunger-driven begging pull against it.
            case KEEP_OFF -> .05 + .95 * felt - .25 * r.bold - .30 * r.familiar
                    - .30 * (r.stray || r.familiar > 0 ? Temperament.ramp(r.wish, .40, 1.0) : .45 * Temperament.ramp(r.wish, .45, 1.0))
                    + (r.harmed ? .25 : 0) - .70 * begPull;
            case GUARD -> r.care <= 0 ? -1 : r.care * (.30 + .55 * r.bold) + .18 * felt * r.care - .35 * r.familiar;
            case INSOLENT -> r.owned || r.harmed ? -1 : -.05 + 1.15 * r.insolence + .45 * r.bold - .55 * felt - .35 * r.familiar;
        };
    }

    /** Target stage implied by the attitude and pressure right now. */
    public static Stage targetStage(Attitude attitude, double press) {
        if (attitude == Attitude.KEEP_OFF || press > 0) return Stage.DRAW_BACK;
        if (attitude == Attitude.WARY || attitude == Attitude.HESITATE || attitude == Attitude.GUARD || attitude == Attitude.INSOLENT) return Stage.WARY;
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

    /** How near (blocks) the person may come before it wants more room: nothing for a trusted one, moderate for strays, most for wild/frightened. */
    public static double room(double wary, double quiet) {
        return ROOM * Temperament.ramp(wary, .28, .9) * (1 - .55 * quiet);
    }

    public static double room(double wary, double quiet, double marginScale) {
        return room(wary, quiet) * Math.max(1, marginScale);
    }

    /** How fast (speed multiplier) an avoiding body moves away: timid or badly frightened ones really run. */
    public static double retreatPace(double felt, double timid) {
        return .75 + .65 * Math.clamp(.7 * felt + .3 * timid, 0, 1);
    }

    /** Probability of letting out a short startled cry before avoiding: follows fear continuously. */
    public static double cryChance(double felt, double timid) {
        return Math.clamp(.15 + .70 * Temperament.ramp(.65 * felt + .35 * timid, .45, .95), 0, .9);
    }

    /** Probability of glancing back after retreating: curious and less-panicked bodies look back more often. */
    public static double lookBackChance(double felt, double curious) {
        return Math.clamp(.25 + .55 * curious - .25 * Temperament.ramp(felt, .65, 1.0), .1, .85);
    }

    /** Distance (blocks) at which an exceptionally bold and curious watcher may stop if it edges nearer, or NaN if it stays put. */
    public static double watchCloserStop(double bold, double curious, double wary, boolean harmed, boolean stray) {
        if (harmed || stray) return Double.NaN;
        double pull = .55 * curious + .45 * bold - .70 * wary;
        return pull >= .30 ? 2.8 + 2.2 * Math.clamp(wary, 0, 1) : Double.NaN;
    }

    /** Beat (ticks) an avoiding body faces the human before slipping away: shorter when panicked. */
    public static int startleBeat(double felt) {
        return 8 + (int) Math.round(22 * (1 - Math.clamp(felt, 0, 1)));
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

    /** Advances a neighbor's peaceful home-ground familiarity while seen, cooling first across any gap since last sighting. */
    public static long advanceNeighborQuiet(long quietTicks, long lastAt, long now, long lookStep, int settling) {
        if (lastAt < 0 || quietTicks <= 0) return advanceQuiet(0, lookStep, true, settling);
        long gap = Math.max(0L, now - lastAt);
        if (gap > lookStep * 2) {
            long cooled = advanceQuiet(quietTicks, gap - lookStep, false, settling);
            return advanceQuiet(cooled, lookStep, true, settling);
        }
        return advanceQuiet(quietTicks, Math.clamp(gap, 1L, lookStep), true, settling);
    }

    /** An unharmed passer-by already watched calmly past habituation stops sounding a fresh intruder alarm in the home. */
    public static boolean homeIntruderAlarm(double quiet, boolean knowsHarm) {
        return knowsHarm || quiet < 0.6;
    }

    /** Continuous protective weight for a cared-for young near the person: full within {@code inner}, fading smoothly to 0 at {@code outer}. */
    public static double wardKeep(double distance, double inner, double outer) {
        if (!Double.isFinite(distance) || distance >= outer) return 0;
        if (distance <= inner) return 1;
        return 1 - Temperament.ramp(distance, inner, outer);
    }

    /** Whether a body's current attitude and felt wariness toward a person amount to fear (blocks play and contests). */
    public static boolean afraid(Attitude attitude, double wary, double quiet, double press) {
        return attitude == Attitude.KEEP_OFF
                || (attitude == Attitude.WARY || attitude == Attitude.HESITATE) && (wary * (1 - .55 * quiet) >= FEARED || press > 0);
    }
}
