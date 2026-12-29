package io.github.longshou.mcyukkuri.family;

/**
 * One reunion beat for a young (pure): a caregiver the child itself perceives as present (within 16 blocks, in sight) counts as
 * nearby for "is it lost" exactly as one within the near band does, so a child that sees its caregiver neither cries lost nor gets
 * the kin_return greeting that a lost child's own family_reunion replaces. One that only just stepped behind a post, a rim or
 * another body is still there: the same short grace in which a parent does not go looking for her child.
 */
public final class KinReunion {
    private KinReunion() {}

    /** "My caregiver is with me": near (8 blocks in sight or sharing its home), present (16 blocks in sight, or heard in labour) or
     *  remembered (seen within 8 blocks a moment ago, {@link FamilySearchPolicy.Assessment#remembered}). */
    public static boolean nearby(boolean near, boolean present, boolean remembered) { return near || present || remembered; }

    /** Lost only when it expects a caregiver away, no caregiver is nearby, it is not at home, tethered, practising flight, or calmly out with its party. */
    public static boolean lost(boolean expectsParent, boolean nearby, boolean atHome, boolean tethered, boolean practisingFirstFlight,
                               boolean expeditionActive, boolean expeditionSeparated) {
        return expectsParent && !nearby && !atHome && !tethered && !practisingFirstFlight
                && (!expeditionActive || expeditionSeparated);
    }

    /**
     * Whether a parent that has its young back scolds it for the fright (else it comforts it): the brusque, the bold and the impulsive do,
     * while a young that shakes with terror is comforted by nearly any.
     */
    public static boolean scolds(int friendliness, int boldness, int selfControl, float youngUnease) {
        return .4 * (100 - friendliness) + .35 * boldness + .25 * (100 - selfControl) - .3 * Math.max(0, youngUnease - 50) > 48;
    }

    /** Relief strength from which a reunion breaks into tears rather than a plain glad look. */
    public static final float TEARY_REUNION = .45f;
    /** Minimum separation (ticks and blocks) before reunion words/joy play (never for short steps aside in a brawl). */
    public static final long REAL_ABSENCE_TICKS = 400L;
    public static final double REAL_ABSENCE_DIST = 10.0;
    public static final long DANGER_ABSENCE_TICKS = 300L;
    public static final double DANGER_ABSENCE_DIST = 8.0;
    public static final long REUNION_COOLDOWN = 1200L;

    /** True only after a real separation (time + distance), never for brief steps aside and never while hiding. */
    public static boolean isRealReunion(long apartTicks, double maxDistance, boolean danger, boolean hiding) {
        if (hiding) return false;
        if (danger) return apartTicks >= DANGER_ABSENCE_TICKS && maxDistance >= DANGER_ABSENCE_DIST;
        return apartTicks >= REAL_ABSENCE_TICKS && maxDistance >= REAL_ABSENCE_DIST;
    }
    /** Loaded-tick grace before a young that lost sight of its parent cries lost (2–5 s, shifted by character). */
    public static int childLostGrace(int attachment, int boldness, int selfControl) {
        double calm = .4 * (1 - Math.clamp(attachment, 0, 100) / 100.0)
                + .35 * Math.clamp(boldness, 0, 100) / 100.0
                + .25 * Math.clamp(selfControl, 0, 100) / 100.0;
        return 40 + (int) Math.round(60 * Math.clamp(calm, 0, 1));
    }
    /** Continuous reunion relief (0..1) growing with time apart, farthest gap, danger and attachment. */
    public static float reunionRelief(long apartTicks, double distanceBlocks, boolean danger, int attachment) {
        double time = Math.clamp((apartTicks - 160.0) / 1200.0, 0, 1);
        double dist = Math.clamp((distanceBlocks - 4.0) / 20.0, 0, 1);
        double hazard = danger ? .35 * Math.clamp(apartTicks / 240.0, 0, 1) : 0;
        double pull = Math.clamp(.65 * time + .25 * dist + hazard, 0, 1);
        double bond = .55 + .70 * Math.clamp(attachment, 0, 100) / 100.0;
        return (float) Math.clamp(pull * bond, 0, 1);
    }
    /** How a separated child is taking it: still playing within grace, pausing to notice and look around, crying, or bravely heading home. */
    public enum ChildLostStage { PLAY, NOTICE, CRY, BRAVE_HOME }

    /** Continuous lost-child stage progression from grace and temperament; babies never set out bravely alone. */
    public static ChildLostStage childLostStage(int lostTicks, int grace, int attachment, int boldness, int selfControl, boolean baby) {
        int noticeAt = Math.max(20, grace / 2);
        if (lostTicks < noticeAt) return ChildLostStage.PLAY;
        if (lostTicks < grace) return ChildLostStage.NOTICE;
        if (baby) return ChildLostStage.CRY;
        double brave = .55 * Math.clamp(boldness, 0, 100)
                + .30 * Math.clamp(selfControl, 0, 100)
                - .25 * Math.clamp(attachment, 0, 100);
        return brave >= 28 ? ChildLostStage.BRAVE_HOME : ChildLostStage.CRY;
    }

    /** Whether a reunion relief is strong enough for tears ("missed" band); otherwise a plain glad look. */
    public static boolean tearyReunion(float relief) {
        return relief >= TEARY_REUNION;
    }

    /** Chooses the parent's reunion line so a short greeting yields when either side warrants tears. */
    public static String reunionEvent(boolean parentTeary, boolean childTeary) {
        return parentTeary || childTeary ? "reunion_relief" : "reunion_brief";
    }

    /** A body greets a returning kin with joy.kin_return unless grieving, or a dependent child that was lost on the previous tick of its own state (its lost->found tick plays joy.family_reunion instead). */
    public static boolean greetsReturn(boolean grieving, boolean adult, boolean subadult, boolean selfLostLastTick) {
        return !grieving && (adult || subadult || !selfLostLastTick);
    }

    /** Main's lost-parent unease ceiling: 60 (bold=100) to 100 (bold=0), always reaching the distress line (60). */
    public static float lostParentCeiling(int boldness) {
        return Math.max(60f, 100f - .4f * Math.clamp(boldness, 0, 100));
    }

    /** Main's separate-nest unease ceiling for a baby sleeping/resting apart from its parent: 20..70. */
    public static float separateNestCeiling(int selfControl) {
        return Math.max(0f, 70f - .5f * Math.clamp(selfControl, 0, 100));
    }

    /** Sleep pauses separation tracking: a sleeping eligible child keeps its lost state and timers unchanged. */
    public enum LostAction { CLEAR, PAUSE, EVALUATE }

    public static LostAction lostAction(boolean eligible, boolean awake) {
        if (!eligible) return LostAction.CLEAR;
        return awake ? LostAction.EVALUATE : LostAction.PAUSE;
    }

    /** Real absence ticks keep advancing while an already-lost child sleeps, without changing {@code lost} or adding pressure. */
    public static int advanceLostWhileAsleep(boolean lost, int lostTicks) {
        return lost ? Math.min(lostTicks + 20, 1_000_000) : lostTicks;
    }
}
