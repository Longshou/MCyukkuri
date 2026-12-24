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

    /** A body greets a returning kin with joy.kin_return unless grieving, or a dependent child that was lost on the previous tick of its own state (its lost->found tick plays joy.family_reunion instead). */
    public static boolean greetsReturn(boolean grieving, boolean adult, boolean subadult, boolean selfLostLastTick) {
        return !grieving && (adult || subadult || !selfLostLastTick);
    }
}
