package io.github.longshou.mcyukkuri.family;

import static java.lang.Math.clamp;

/**
 * How a long hold wears on one body, the held one or one of its family watching (docs/features/behavior-and-mind.md, 被拿着不放).
 * Plain numbers: {@code worry} grows with what reaches it (the hand, a squeeze, cries, the way from home) and falls when the held one is
 * stroked or set down; {@code strength} is spent by what it does and comes back with rest. Nothing runs on a clock: what it does next is
 * the highest of a few scores of those two and its own nature, so the same hold takes different bodies along different ways.
 */
public final class HeldCourse {
    /** What one of the family does, mildest first: it never climbs down while the hand holds on unless it is calmed or spent. */
    public enum Step { WATCH, CREEP, FOLLOW, PLEAD, SCOLD, RAM, WEEP }
    /** What the held one does. */
    public enum Own { ASK, RESIST, CALL, SPENT }

    /**
     * @param courage its boldness, 0-1
     * @param care    how much this touches it, 0-1: a watcher's closeness to the held one, a held one's distrust of the hand
     * @param temper  how ready it is to talk back, 0-1
     * @param dread   its fear of the one who holds, 0-1
     * @param steady  its self-control, 0-1
     */
    public record Nature(double courage, double care, double temper, double dread, double steady) {}

    /** @param squeezed the hand is closed hard; {@code cried} the held one is crying out; {@code far} how far from home, 0-1 */
    public record Sight(boolean squeezed, boolean cried, double far) {}

    /**
     * What pulls a watcher to stay where it is instead of going after the person:
     * @param homeNeed how much own unheld young or eggs left behind need it at home, 0-1
     * @param pursuing how many other members of the family are already going after the person
     * @param fromHome how far the watcher itself already is from home, 0-1
     */
    public record Pull(double homeNeed, int pursuing, double fromHome) {
        public static final Pull NONE = new Pull(0, 0, 0);
    }

    private static final double RISE = .0016, SQUEEZE = .005, CRY = .0014, FAR = .0018;
    /** Spent per tick by each step; asking, watching and weeping cost next to nothing. */
    private static final double[] EFFORT = {0, .0004, .0006, .0007, .0008, .001, 0};
    private static final double[] OWN_EFFORT = {.0002, .0012, .0008, 0};
    /** A held step is kept until another is clearly ahead of it. */
    private static final double HOLDS = .1;
    /** Ticks in which what is left of a worry falls to about a third, and in which a spent body has all its strength again. */
    private static final double FORGETS = 1200, RECOVERS = 2400;
    private static final double SHOVE = .08;

    private double worry, strength = 1;
    private boolean soothed;

    public double worry() { return worry; }
    public double strength() { return strength; }

    /** A hold begins: how it feels already and what it has in it. */
    public void seed(double worry, double strength) {
        this.worry = clamp(worry, 0, 1);
        this.strength = clamp(strength, 0, 1);
        soothed = false;
    }

    /** The hand has let go and {@code ticks} have passed: it calms and gets its breath back. */
    public void rest(long ticks) {
        worry *= Math.exp(-Math.max(0, ticks) / FORGETS);
        strength = Math.min(1, strength + Math.max(0, ticks) / RECOVERS);
    }

    public void advance(int ticks, Nature n, Sight s) {
        double sense = .3 + .7 * n.care();
        double rate = n.care() <= 0 ? 0 : sense * (RISE + (s.squeezed() ? SQUEEZE : 0) + (s.cried() ? CRY : 0) + FAR * s.far());
        worry += (1 - worry) * (1 - Math.exp(-rate * ticks));
    }

    /** Something worse was done to the held one before its eyes. */
    public void alarm(double by) { worry = clamp(worry + by, 0, 1); soothed = false; }

    /** A stroke: the more it trusts the hand the more it is calmed. */
    public void soothe(double trust) { worry *= 1 - .25 - .45 * clamp(trust, 0, 1); soothed = true; }

    public void shoved() { strength = Math.max(0, strength - SHOVE); }

    public void spend(int ticks, Step doing) { strength = Math.max(0, strength - EFFORT[doing.ordinal()] * ticks); }
    public void spend(int ticks, Own doing, double care) {
        if (care <= 0) return;
        strength = Math.max(0, strength - OWN_EFFORT[doing.ordinal()] * ticks);
    }

    /** Hearing needs a sound really made right now; a silent lift needs sight. */
    public static boolean perceivesHeld(boolean saw, boolean isLift, boolean isGrip, boolean cryingNow, boolean heardCry, boolean heardSound) {
        if (saw) return true;
        if (isLift) return false;
        return isGrip ? cryingNow && heardCry : heardSound;
    }

    /** Only a gentle lift with low worry ends calmly; a frightened, pleading, scolding, charging or spent watcher is relieved, not merry. */
    public static boolean calmRelease(boolean liftAlarm, double worry, Step doing) {
        return liftAlarm && worry < .25 && (doing == null || doing == Step.WATCH || doing == Step.FOLLOW);
    }

    /** Siblings share a non-severed parent, and never match a direct parent/child or driven-out tie. */
    public static boolean isSibling(boolean sameId, boolean sharesParent, boolean directParentOrChild, boolean sharedParentSevered, boolean drivenOut) {
        return !sameId && !drivenOut && !directParentOrChild && sharesParent && !sharedParentSevered;
    }

    /** Who watches a held one: a parent, a mate, or a sibling (never a child of a held parent). */
    public static boolean watches(boolean parentOf, boolean mate, boolean sibling) {
        return parentOf || mate || sibling;
    }

    /** Chorus speaking order for watchers of a held one: parents first (0), then mate (1), then siblings (2). */
    public static int watchRank(boolean parentOf, boolean mate) {
        return parentOf ? 0 : mate ? 1 : 2;
    }

    /** Home pull of one unheld dependent young: 0 when beside the parent or with another grown kin. */
    public static double youngNeed(boolean baby, boolean juvenile, boolean leftBehind, boolean alone, double nutrition, boolean weak, double unease) {
        if (!leftBehind || !alone || !baby && !juvenile) return 0;
        double u = Math.max(clamp((50 - nutrition) / 35.0, 0, 1), Math.max(weak ? 1 : 0, clamp((unease - 20) / 60.0, 0, 1)));
        return baby ? .85 + .15 * u : .15 + .60 * u;
    }

    /** Home pull of unhatched eggs: 0 when beside the parent or tended by another grown kin. */
    public static double eggNeed(boolean leftBehind, boolean alone) {
        return leftBehind && alone ? .85 : 0;
    }

    /** Stays in PLEAD within {@code range}; past it (up to {@code scan}) only one not held back or quietly watching keeps following in sight. */
    public static boolean keepsFollowing(double distance, double range, double scan, boolean sees, boolean heldBack, boolean quietWatch) {
        return distance <= range || !heldBack && !quietWatch && distance <= scan && sees;
    }

    /** How strongly staying put outweighs going after the person: weaker bonds yield first; young/eggs, distance and others chasing add pull. */
    public static double stayPull(Nature n, Pull pull) {
        double others = Math.log1p(Math.max(0, pull.pursuing())) * .18;
        double home = Math.max(0, pull.homeNeed()) * .65 + Math.max(0, pull.fromHome()) * .55;
        return (others + home) * (1.2 - .7 * n.care());
    }

    /** Whether a watcher stays watching from where it is instead of going after the person for its first answer. */
    public static boolean holdsBack(Nature n, Pull pull) {
        if (pull.homeNeed() <= 0 && pull.pursuing() <= 0 && pull.fromHome() <= 0) return false;
        double drive = n.care() * (.6 + .5 * n.courage());
        return stayPull(n, pull) > drive;
    }

    /** With less than this left a body gives up what it was doing: a steady one husbands itself longer. */
    private static double spentBelow(Nature n) { return .4 - .2 * n.steady(); }

    /**
     * What it does about the held one now, between what it was doing and {@code ceiling} (what this hand and its own age allow).
     */
    public Step choose(Step now, Nature n, Step ceiling, Pull pull) {
        if (strength < spentBelow(n) && worry > .25) return soothed(Step.WEEP);
        Step best = now == Step.WEEP ? Step.WATCH : now;
        double bar = score(best, n, pull) + HOLDS;
        for (var step : Step.values()) {
            if (step == Step.WEEP || step.ordinal() > ceiling.ordinal() || step == best) continue;
            // Only a calmed or a rested body climbs down; a harder hand, a longer way and more crying only push it on.
            if (step.ordinal() < best.ordinal() && !soothed) continue;
            double score = score(step, n, pull);
            if (score > bar) { best = step; bar = score; }
        }
        return soothed(best);
    }

    private <T> T soothed(T step) { soothed = false; return step; }

    double score(Step step, Nature n, Pull pull) {
        double nerve = n.courage(), drawn = worry * (.4 + .6 * n.care());
        return switch (step) {
            case WATCH -> .45 - .6 * drawn + .3 * (1 - nerve) + stayPull(n, pull);
            case CREEP -> .5 * (1 - nerve) + .25 * n.dread() + .4 * drawn;
            case FOLLOW -> .2 + .25 * nerve + .2 * drawn - .2 * n.dread();
            case PLEAD -> -.5 + 1.8 * drawn + .25 * n.care() - .35 * n.temper() - .2 * nerve;
            case SCOLD -> -.55 + .7 * nerve + .5 * n.temper() + .9 * drawn - .3 * n.dread();
            case RAM -> -1.4 + 1.2 * nerve + .3 * n.temper() + 2.2 * drawn - .4 * n.dread();
            case WEEP -> 0;
        };
    }

    /**
     * What the held one does now. It calls only when family is by to hear it; {@code defies} is false in a hand it does not dare turn on.
     */
    public Own choose(Own now, Nature n, boolean familyNear, boolean defies) {
        if (strength < spentBelow(n) && worry > .25) return soothed(Own.SPENT);
        Own best = now == Own.SPENT || now == Own.CALL && !familyNear ? Own.ASK : now;
        double bar = score(best, n) + HOLDS;
        for (var own : Own.values()) {
            if (own == Own.SPENT || own == best || own == Own.CALL && !familyNear || own == Own.RESIST && !defies) continue;
            if (own == Own.ASK && !soothed) continue;
            double score = score(own, n);
            if (score > bar) { best = own; bar = score; }
        }
        return soothed(best);
    }

    double score(Own own, Nature n) {
        return switch (own) {
            case ASK -> .4 - .4 * worry;
            case RESIST -> -.6 + .9 * n.courage() + .6 * n.temper() + .7 * worry - .5 * n.dread();
            case CALL -> -.35 + 1.0 * worry + .5 * (1 - n.courage());
            case SPENT -> 0;
        };
    }
}
