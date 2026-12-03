package io.github.longshou.mcyukkuri.pet.rules;

import static io.github.longshou.mcyukkuri.social.Temperament.ramp;

import io.github.longshou.mcyukkuri.social.OwnerFear;

/**
 * How a pet answers its owner's questions about its behaviour, from its own numbers and what the owner really perceived. Pure: the
 * caller reads the entity, rolls once and plays the outcome. An innocent pet never owns up to what it did not do; a guilty one breaks, slips,
 * bluffs or lies by obedience, attachment, fear of the owner, boldness, intelligence and self-control, and a question that follows a
 * denial hits only when the owner holds real evidence (otherwise it is a bluff the pet may see through).
 *
 * <p>The three questions are a ladder: each one adds unease ({@link #gain} scaled by {@link #sensitivity}, written by the caller through
 * {@code MindLife.impulse} on the owner's {@code question} bucket with {@link #QUESTION_TAU}),
 * and the unease the pet carries into the next one is its tension ({@link #tension}), which wears down the nerve it holds the next
 * answer with. A bold, clever pet barely feels it; a nervy one cracks a step sooner. An innocent pet is hurt by the same tension:
 * puzzled at the first stern question, wronged and crying once it is wound up.
 */
public final class Interrogation {
    /** ASK: how it is. ASK_GOOD: "have you been good?" (a probe). QUESTION: the stern questioning (also the follow-up press after a denial). */
    public enum Kind { ASK, ASK_GOOD, QUESTION }

    public enum Outcome {
        /** Nothing to do with a secret: the ordinary answer of the plain question. */
        PLAIN,
        /** Nothing to hide: it brags, is puzzled, is wronged and cries (asked again), or is afraid of the asking (a timid one, or one already punished). */
        INNOCENT_PROUD, INNOCENT_CONFUSED, INNOCENT_SAD, INNOCENT_SCARED,
        /** Guilty and unnerved by the probe, but it keeps the secret. */
        SWEAT,
        /** Asked how it is: a nervy guilty pet stammers and trembles, a bold clever one changes the subject. Neither gives the secret away. */
        STAMMER, DEFLECT,
        /** Guilty, bold and clever: it pats its chest and bluffs. */
        BLUFF,
        /** The mouth runs ahead of a dim, weak-willed pet: it blurts the secret. */
        SLIP_UP,
        CONFESS_UNDER_PRESSURE,
        /** Stubborn denial. */
        DENY,
        /** A made-up reason. */
        LIE,
        /** The owner holds real evidence of a denied secret: the lie is broken. */
        EXPOSED_LIE
    }

    /** The pet's own numbers (0-100 stats and the 0-1 dread of the owner, {@link OwnerFear#dread}). */
    public record Subject(int obedience, int attachment, int boldness, int intelligence, int selfControl, double dread) {}

    /** What stands between this pet and the owner: its record, whether the owner holds real evidence, and the tension it carries (0-1, see {@link #tension}). */
    public record Standing(GuiltState state, boolean lied, boolean evidence, double tension) {}

    /** What a pet does when the owner lets a suspected matter go. */
    public enum Mercy { GUILT_CONFESS, RELIEF }

    /** Unease at which the pet is wound as tight as questions can wind it (tension 1). Ordinary calm life sits well below it. */
    public static final float TENSION_FULL = 19;
    /** Fade time constant (ticks, 25 s) of the owner's {@code question} habituation bucket. */
    public static final int QUESTION_TAU = 500;
    /** An innocent pet this tense (about six unease: more than a friendly probe leaves, less than one stern question) is wronged instead of puzzled, and cries. */
    private static final double WRONGED_TENSION = .3;

    private Interrogation() {}

    /** How yielding the pet is to its owner, 0-1. */
    static double submission(Subject s) {
        return .4 * ramp(s.obedience, 20, 90) + .3 * s.dread + .3 * ramp(s.attachment, 20, 80);
    }

    /** How well it holds its ground, 0-1. */
    static double nerve(Subject s) {
        return .5 * ramp(s.boldness, 30, 90) + .3 * ramp(s.selfControl, 20, 80) + .2 * ramp(s.intelligence, 30, 80);
    }

    /** How cunning it is, 0-1: whether it makes up a reason instead of only denying. */
    static double cunning(Subject s) { return ramp(s.intelligence, 35, 80); }

    /** How likely its mouth runs ahead of it, 0-1: a dim, weak-willed pet. */
    static double slip(Subject s) { return (1 - ramp(s.intelligence, 25, 55)) * (1 - ramp(s.selfControl, 20, 70)); }

    /** The tension a pet carries into the next question: its mainline unease against {@link #TENSION_FULL}. */
    public static double tension(float unease) { return Math.clamp(unease / TENSION_FULL, 0, 1); }

    /** The base unease one question carries before {@link #sensitivity} and recency damping: heavier for the sterner step and for a guilty pet; a friendly how-are-you costs an innocent pet nothing. */
    public static float gain(Kind kind, boolean guilty) {
        return switch (kind) {
            case ASK -> guilty ? 6 : 0;
            case ASK_GOOD -> guilty ? 14 : 4;
            case QUESTION -> guilty ? 16 : 10;
        };
    }

    /** How heavily a question lands on this pet (0.78-1.37): bold, self-controlled pets shrug off more, timid or owner-dreading ones feel it harder. */
    public static float sensitivity(Subject s) {
        double res = .5 * ramp(s.boldness, 20, 85) + .5 * ramp(s.selfControl, 20, 85);
        return (float) (.78 + .44 * (1 - res) + .15 * s.dread);
    }

    /** How much the tension wears this pet's nerve: a bold, clever, self-possessed pet (nerve near 1) barely feels it, a nervy one feels it most. */
    static double strain(Subject s, double tension) { return tension * (.1 + 1.5 * Math.pow(1 - nerve(s), 2)); }

    public static Outcome decide(Kind kind, Subject s, Standing st, double roll) {
        // A pet already found out and punished for it flinches from being asked again; it neither brags nor owns up twice.
        if (st.state == GuiltState.EXPOSED) return kind == Kind.ASK ? Outcome.PLAIN : Outcome.INNOCENT_SCARED;
        boolean guilty = st.state == GuiltState.SECRET || st.state == GuiltState.SUSPECTED;
        if (!guilty) return innocent(kind, s, st.tension);
        return switch (kind) {
            case ASK -> chat(s, st.tension, roll);
            case ASK_GOOD -> probe(s, st.tension, roll);
            case QUESTION -> st.state == GuiltState.SUSPECTED ? press(s, st, roll) : question(s, st, roll);
        };
    }

    /** A wound-up innocent (a stern question came just before) is wronged: asked if it was good it cries, asked sternly again it is no longer puzzled. A timid one is afraid instead of wronged. */
    private static Outcome innocent(Kind kind, Subject s, double tension) {
        boolean wronged = tension >= WRONGED_TENSION;
        boolean timid = s.dread >= OwnerFear.REFUGE_DREAD || s.boldness < 35;
        return switch (kind) {
            case ASK -> Outcome.PLAIN;
            case ASK_GOOD -> s.dread >= OwnerFear.PLEAD_DREAD || wronged && timid ? Outcome.INNOCENT_SCARED
                    : wronged ? Outcome.INNOCENT_SAD : Outcome.INNOCENT_PROUD;
            case QUESTION -> timid ? Outcome.INNOCENT_SCARED : wronged ? Outcome.INNOCENT_SAD : Outcome.INNOCENT_CONFUSED;
        };
    }

    /** "How are you?": a dim one's mouth may run away, a bold clever one changes the subject, a nervy one stammers, anyone else answers plainly. */
    private static Outcome chat(Subject s, double tension, double roll) {
        if (roll < Math.clamp(.4 * slip(s) * (1 + strain(s, tension)), 0, .9)) return Outcome.SLIP_UP;
        if (cunning(s) >= .5 && nerve(s) >= .4) return Outcome.DEFLECT;
        return nerve(s) < .35 ? Outcome.STAMMER : Outcome.PLAIN;
    }

    /** "Have you been good?": a dim one blurts, a bold clever one bluffs, anyone else breaks into a sweat and keeps quiet. */
    private static Outcome probe(Subject s, double tension, double roll) {
        if (roll < Math.clamp(.8 * slip(s) * (1 + strain(s, tension)), 0, .9)) return Outcome.SLIP_UP;
        return .6 * nerve(s) + .4 * cunning(s) >= .5 ? Outcome.BLUFF : Outcome.SWEAT;
    }

    /**
     * The first stern question: a slip, a break, or a denial (a made-up reason from a cunning, nervy one). Asked cold, only a yielding
     * pet (obedience, attachment, dread) breaks; one that leans on none of them holds until the tension the earlier steps left breaks it.
     */
    private static Outcome question(Subject s, Standing st, double roll) {
        double slip = Math.clamp(slip(s) * (1 + strain(s, st.tension)), 0, .9);
        if (roll < slip) return Outcome.SLIP_UP;
        double crack = Math.clamp(.03 + .6 * submission(s) - .45 * nerve(s) + strain(s, st.tension) + (st.evidence ? .25 : 0), 0, .95);
        if ((roll - slip) / (1 - slip) < crack) return Outcome.CONFESS_UNDER_PRESSURE;
        return cunning(s) >= .5 && nerve(s) >= .4 ? Outcome.LIE : Outcome.DENY;
    }

    /** The press after a denial: real evidence breaks the lie; without it the press is a bluff the pet may see through. */
    private static Outcome press(Subject s, Standing st, double roll) {
        if (st.evidence) return Outcome.EXPOSED_LIE;
        double crack = Math.clamp(.10 + .55 * submission(s) - .50 * nerve(s) + strain(s, st.tension), 0, .9);
        return roll < crack ? Outcome.CONFESS_UNDER_PRESSURE : st.lied ? Outcome.LIE : Outcome.DENY;
    }

    /** The owner let it go: a clinging, obedient pet is struck by the trust and owns up; a selfish, bold one is quietly relieved. */
    public static Mercy mercy(Subject s, double roll) {
        double guilt = .5 * ramp(s.attachment, 40, 90) + .5 * ramp(s.obedience, 30, 80);
        return roll < guilt * (1 - .5 * nerve(s)) ? Mercy.GUILT_CONFESS : Mercy.RELIEF;
    }
}
