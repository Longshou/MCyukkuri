package io.github.longshou.mcyukkuri.social;

import java.util.Locale;

import static io.github.longshou.mcyukkuri.social.Temperament.ramp;

/**
 * One pure reckoning of how a body meets a person, peer or thing: how guarded it is (0-1) and how it looks at the other
 * (-1 welcoming to +1 looking down), plus the single settled tone handed to both performance row selection and dialogue.
 * All inputs come from existing traits, identity, species leans, age, prior history and relationship state; no new stat.
 */
public final class Disposition {
    public enum Target { PERSON, PEER, THING, PREDATOR }

    public enum Group { WILD, STRAY, OWNED, SLAVE, OTHER }

    public enum Tone {
        WELCOMING, POLITE, TIMID, PROUD, INSOLENT, CAREFUL;

        public String id() { return name().toLowerCase(Locale.ROOT); }
    }

    /** Small species lean derived from existing SpeciesTraits coefficients; never a hard rule. */
    public record SpeciesLean(double guard, double stance) {
        public static final SpeciesLean NEUTRAL = new SpeciesLean(0, 0);

        public static SpeciesLean of(float provoke, float bullied, float affection, float might, float chore) {
            return new SpeciesLean(
                    Math.clamp(.06 * (bullied - 1) - .04 * (might - 1) - .03 * (affection - 1), -.08, .08),
                    Math.clamp(.08 * (provoke - 1) - .05 * (affection - 1) - .05 * (bullied - 1) - .03 * (chore - 1), -.10, .10));
        }
    }

    public record Inputs(Temperament temperament, Group group, SpeciesLean species, double grown,
                         int closeness, int fear, boolean harmedSelf, boolean harmedKin,
                         double esteem, double unease, double healthRatio,
                         double ownerTie, double ownerDread, Target target, boolean tool) {}

    /** Two answers: {@code guard} in [0, 1] (more wary/guarded) and {@code stance} in [-1, 1] (welcoming to looking down). */
    public record Answer(double guard, double stance) {
        /** How much insolence pushes against yielding or staying quiet (0..1). */
        public double insolence() { return Math.clamp(stance, 0, 1); }
    }

    /** Closeness span needed to settle stranger wariness: wild bodies warm up slowly. */
    public static double settleCloseness(Group group) { return group == Group.WILD ? 16 : 8; }

    /** How slowly a wild/stray/owned body grows used to a calm person staying around (multiplier on settling ticks). */
    public static double settlingFactor(Group group) {
        return switch (group) {
            case WILD -> 1.6;
            case OWNED -> 0.65;
            case SLAVE -> 1.2;
            case STRAY, OTHER -> 1.0;
        };
    }

    public static double strangerGuard(Inputs i) {
        var t = i.temperament();
        double timid = t.timid();
        if (i.target() == Target.PREDATOR) return Math.clamp(.75 + .20 * timid, 0, 1);
        double base = switch (i.target()) {
            case PEER -> switch (i.group()) {
                case WILD -> .14 + .16 * timid;
                case STRAY -> .08 + .12 * timid;
                case OWNED -> .02 + .10 * timid;
                case SLAVE -> .16 + .16 * timid;
                case OTHER -> .06 + .10 * timid;
            };
            case PERSON, THING, PREDATOR -> switch (i.group()) {
                case WILD -> .50 + .35 * timid;
                case STRAY -> .26 + .30 * timid;
                case OWNED -> .06 + .24 * timid;
                case SLAVE -> .42 + .35 * timid;
                case OTHER -> .12 + .30 * timid;
            };
        };
        double closeSettled = ramp(i.closeness(), 0, settleCloseness(i.group()));
        double ownerFactor = 1 - .8 * Math.clamp(i.ownerTie(), 0, 1);
        double cleverGuard = (i.target() == Target.PEER ? .05 : .12) * t.clever() * (1 - closeSettled) * ownerFactor;
        double ageGuard = (i.target() == Target.PEER ? .04 : .08) * (1 - Math.clamp(i.grown(), 0, 1)) * (1 - closeSettled) * ownerFactor;
        double friendly = ramp(t.friendliness(), 20, 80);
        double fearFactor = i.ownerTie() > 0 ? i.ownerDread() : PuffAnswer.fearWariness(i.fear());
        double warmDrop = (i.target() == Target.PEER ? .06 : .14) * friendly * t.curious()
                * (1 - fearFactor) * (i.group() == Group.WILD ? .4 : 1.0);
        double dislikeGuard = .25 * ramp(-i.closeness(), 0, 20);
        double speciesGuard = i.species().guard() * (1 - .5 * closeSettled);
        return Math.clamp(base * ownerFactor * (1 - closeSettled) + cleverGuard + ageGuard + speciesGuard - warmDrop + dislikeGuard, 0, 1);
    }

    public static Answer reckon(Inputs i) {
        var t = i.temperament();
        double stranger = strangerGuard(i);
        double fearGuard = i.ownerTie() > 0 ? Math.clamp(i.ownerDread(), 0, 1) : PuffAnswer.fearWariness(i.fear());
        double stateGuard = Math.max(.70 * ramp(i.unease(), 35, 80), .45 * (1 - ramp(i.healthRatio(), .30, .65)));
        double harmFloor = i.ownerTie() > 0 ? 0 : i.harmedSelf() ? .68 : i.harmedKin() ? .56 : 0;
        double toolGuard = i.target() == Target.THING && i.tool() ? .25 + .20 * t.timid() : 0;
        double guard = Math.clamp(Math.max(Math.max(stranger, fearGuard), Math.max(stateGuard, Math.max(harmFloor, toolGuard))), 0, 1);

        double friendly = ramp(t.friendliness(), 20, 80);
        double bold = ramp(t.boldness(), 20, 80);
        double patient = t.patient();
        double idStance = switch (i.group()) {
            case WILD -> .10;
            case STRAY -> .02;
            case OWNED -> -.20;
            case SLAVE -> -.35;
            case OTHER -> 0;
        };
        double esteemShift = (Math.clamp(i.esteem(), 0, 100) - 50) / 100.0;
        double warmPull = .45 * t.caring() + .20 * friendly * t.curious() + .18 * patient + .25 * ramp(i.closeness(), 0, 20);
        double arrogantPush = .55 * t.cocky() + .22 * bold * (1 - patient) + .25 * esteemShift + .18 * ramp(-i.closeness(), 0, 20);
        double ageScale = .55 + .45 * Math.clamp(i.grown(), 0, 1);
        double raw = idStance + arrogantPush * ageScale - warmPull + i.species().stance() - .25 * Math.clamp(i.ownerTie(), 0, 1);
        double fearDamp = 1 - .4 * Math.max(0, (i.ownerTie() > 0 ? i.ownerDread() : i.fear() / 100.0) - .3);
        if (raw > 0) raw *= Math.max(0, (1 - .6 * Math.clamp(i.ownerDread(), 0, 1)) * fearDamp);
        double stance = i.group() == Group.SLAVE ? Math.clamp(raw, -1, -.05) : Math.clamp(raw, -1, 1);
        return new Answer(guard, stance);
    }

    /**
     * Wish for contact with a person (0..1), separate from wariness ({@link #strangerGuard} / {@link Answer#guard}).
     * Drawn from kindness, curiosity, attachment, how people have treated this body and its kin (personal closeness,
     * harm history, and community rumours), and loneliness for a stray. Returns 0 for non-person targets.
     */
    public static double contactWish(Inputs i, double loneliness, double kinKind, double kinWary) {
        if (i.target() != Target.PERSON) return 0;
        var t = i.temperament();
        double friendly = ramp(t.friendliness(), 20, 80);
        double close = ramp(i.closeness(), 0, settleCloseness(i.group()));
        double dislike = ramp(-i.closeness(), 0, 20);
        double strayLonely = i.group() == Group.STRAY ? Math.clamp(loneliness, 0, 1) : 0;
        double base = switch (i.group()) {
            case WILD -> -.02;
            case STRAY -> .20 + .20 * strayLonely;
            case OWNED -> .22;
            case SLAVE -> -.15;
            case OTHER -> .08;
        };
        double pull = .44 * friendly + .18 * t.curious() + .14 * t.attached()
                + .28 * close + .16 * Math.clamp(kinKind, 0, 1)
                + .18 * Math.clamp(i.ownerTie(), 0, 1);
        double harmPenalty = i.ownerTie() > 0 ? 0 : i.harmedSelf() ? .55 : i.harmedKin() ? .40 : 0;
        double fear = i.ownerTie() > 0 ? Math.clamp(i.ownerDread(), 0, 1) : PuffAnswer.fearWariness(i.fear());
        double push = .30 * dislike + .32 * Math.clamp(kinWary, 0, 1) + harmPenalty + .30 * fear;
        return Math.clamp(base + pull - push, 0, 1);
    }

    /** Settles the single tone before a presentation row is picked so the face row and line share one tone. */
    public static Tone tone(Answer a, Inputs i, boolean angry, boolean joy, boolean subdued) {
        if ((subdued && !angry) || i.group() == Group.SLAVE) return Tone.TIMID;
        var t = i.temperament();
        boolean harmed = i.ownerTie() <= 0 && (i.harmedSelf() || i.harmedKin());
        if (harmed && !angry) return Tone.CAREFUL;
        if ((a.guard() < .75 || angry) && a.stance() >= .38 && (t.cocky() >= .30 || t.selfControl() < 40 && t.boldness() >= 60))
            return Tone.INSOLENT;
        if ((a.guard() < .70 || angry) && (a.stance() >= .18 || angry && t.boldness() >= 55 || joy && t.boldness() >= 70 && i.group() != Group.OWNED))
            return Tone.PROUD;
        if (a.guard() >= .42 && (t.clever() >= .65 || harmed)) return Tone.CAREFUL;
        if (a.guard() >= .52 || t.timid() >= .75 && a.guard() >= .32) return Tone.TIMID;
        if (i.group() == Group.OWNED && !angry) return Tone.POLITE;
        if (a.guard() < .35 && a.stance() <= -.10) return Tone.WELCOMING;
        if (t.patient() >= .60 && t.friendliness() >= 45) return Tone.POLITE;
        if (a.guard() >= .32) return Tone.CAREFUL;
        return a.stance() < 0 ? Tone.WELCOMING : Tone.POLITE;
    }

    /** Whether a person's closing motion (blocks/s) counts as a rush rather than a normal walk (4.3 b/s). */
    public static final double SPRINT_START = 4.65, SPRINT_FULL = 5.8, RUSH_AT = 5.0, LUNGE_JUMP = 2.2, LUNGE_MIN = SPRINT_START,
            RUSH_SIDE_CLOSING = 3.6;

    public static boolean isRush(double closingSpeed, double prevClosingSpeed) {
        return closingSpeed >= RUSH_AT || closingSpeed >= LUNGE_MIN && closingSpeed - prevClosingSpeed >= LUNGE_JUMP;
    }

    /** True for a head-on rush or a sprint (speed >= 5.0 b/s) angled toward this body (closing >= 3.6 b/s, never normal walking). */
    public static boolean isApproachRush(double closingSpeed, double prevClosingSpeed, double personSpeed) {
        return isRush(closingSpeed, prevClosingSpeed) || personSpeed >= RUSH_AT && closingSpeed >= RUSH_SIDE_CLOSING;
    }

    /** Wariness spike from a real rush or lunge toward this body; ordinary walking (4.3 b/s) produces 0. */
    public static double rushWariness(double closingSpeed, double prevClosingSpeed, double distance) {
        return rushWariness(closingSpeed, prevClosingSpeed, distance, closingSpeed);
    }

    /** Wariness spike from a head-on or angled sprint toward this body; ordinary walking (4.3 b/s) produces 0. */
    public static double rushWariness(double closingSpeed, double prevClosingSpeed, double distance, double personSpeed) {
        if (!isApproachRush(closingSpeed, prevClosingSpeed, personSpeed)) return 0;
        double pace = Math.max(.65, ramp(Math.max(closingSpeed, personSpeed), SPRINT_START, SPRINT_FULL));
        return .85 * pace * (1 - ramp(distance, 1.5, 7.0));
    }

    /** Room multiplier for clever or once-hurt bodies that keep a wider margin and a way out. */
    public static double marginScale(boolean harmed, Temperament t) {
        return 1 + (harmed ? .15 : 0) + .12 * t.clever();
    }

    private Disposition() {}
}
