package io.github.longshou.mcyukkuri.pet.social;

import io.github.longshou.mcyukkuri.pet.social.BadgeArcPolicy.Arc;

/**
 * Pure per-participant beat plan for a badge arc (no Minecraft types).
 * Decides what one participant offers its chooser on the current beat: approach via shared {@code GoTo},
 * retreat via shared {@code FlightPlanner} (ending on the body's own spatial/sight/blocked facts, never a timer),
 * hold during a short bound exchange, or delegate to the begging mouth-transfer beat machine.
 */
public final class BadgeArcPlan {
    public enum Role { OBSERVER, SUBJECT, EXTRA }
    public enum Action { HOLD, APPROACH_ENTITY, APPROACH_HOME, RETREAT, BEG_MOVE }
    public enum Target { NONE, OBSERVER, SUBJECT, EXTRA, OWNER, PLAYER }

    /**
     * @param intentId    offer intent id inside domain {@code "badge"}
     * @param action      movement / execution mode for this beat
     * @param target      entity target for approach, retreat source, or gaze
     * @param stopDist    arrival distance in blocks for {@link Action#APPROACH_ENTITY} / {@link Action#APPROACH_HOME}
     * @param speed       walk speed multiplier
     * @param clearance   desired retreat clearance in blocks for {@link Action#RETREAT}
     * @param score       ordinary offer score (kept below urgent danger/command/lead/migration)
     * @param boundBeat   true only for a short irreversible/spoken exchange beat with a natural exit
     */
    public record Step(String intentId, Action action, Target target, double stopDist, double speed,
                       double clearance, double score, boolean boundBeat) {
        public double stopDistSqr() { return stopDist * stopDist; }
    }

    /** Ordinary offer scores: above roaming/casual idle, below outing (80), commands/leads (urgent), and urgent life needs. */
    public static final double HOLD_SCORE = 62, APPROACH_SCORE = 64, RETREAT_SCORE = 68, BEG_PET_SCORE = 66;
    public static final double DEFAULT_SPEED = .85, RETREAT_SPEED = .9;
    /** Minimum distance before a blocked line of sight alone counts as escaping a retreat (prevents fence-post false exits). */
    public static final double MIN_HIDDEN_RETREAT = 6.0;

    private BadgeArcPlan() {}

    /** Score for a hungry beggar chasing a shareable bite (62..82, ordinary tier so urgent danger/orders still preempt). */
    public static double begScore(float nutrition) {
        double clamped = Math.max(12, Math.min(50, nutrition));
        return HOLD_SCORE + (50 - clamped) * 0.5;
    }

    /**
     * Whether a retreating body has satisfied its own escape facts: reached {@code clearance} blocks away,
     * or lost line of sight once at least {@link #MIN_HIDDEN_RETREAT} blocks clear (capped at {@code clearance}).
     */
    public static boolean retreatSatisfied(double distance, boolean sightBlocked, double clearance) {
        return distance >= clearance || (sightBlocked && distance >= Math.min(clearance, MIN_HIDDEN_RETREAT));
    }

    /** What {@code role} offers on beat {@code beat} of {@code arc}. Returns null when no action is needed (e.g. non-participant). */
    public static Step plan(Arc arc, Role role, int beat, String result,
                            boolean hasExtra, boolean hasOwner, boolean hasPlayer, boolean hasHome, float nutrition) {
        if (arc == null || role == null) return null;
        String res = result == null ? "" : result;
        return switch (arc) {
            case GLANCE -> glance(role, beat, hasExtra);
            case ENVY -> hold("badge_envy", role == Role.OBSERVER ? Target.SUBJECT : Target.OBSERVER, beat <= 1);
            case BOAST -> role == Role.OBSERVER && beat == 0
                    ? approach("badge_boast_approach", Target.SUBJECT, 4.0)
                    : hold("badge_boast", role == Role.OBSERVER ? Target.SUBJECT : Target.OBSERVER, beat >= 1);
            case BEG_BITE -> new Step("badge_beg", Action.BEG_MOVE,
                    role == Role.OBSERVER ? Target.SUBJECT : Target.OBSERVER, 0, DEFAULT_SPEED, 0,
                    role == Role.OBSERVER ? begScore(nutrition) : BEG_PET_SCORE, false);
            case PROVOKE -> provoke(role, beat, res, hasOwner);
            case PLEA -> plea(role, beat, hasPlayer);
            case PITY -> role == Role.OBSERVER && beat == 0
                    ? approach("badge_pity_approach", Target.SUBJECT, 2.0)
                    : hold("badge_pity", role == Role.OBSERVER ? Target.SUBJECT : Target.OBSERVER, beat >= 1);
            case ELDER_WARN -> elder(role, beat, res, hasExtra);
            case HOME_CLAIM -> homeClaim(role, beat, res, hasOwner, hasHome);
            case SNATCH -> snatch(role, beat);
        };
    }

    private static Step glance(Role role, int beat, boolean hasExtra) {
        if (role == Role.OBSERVER && beat == 1) return approach("badge_glance_approach", Target.SUBJECT, 3.0);
        if (role == Role.EXTRA && beat == 4) return approach("badge_pull_back", Target.OBSERVER, 2.0);
        if (beat >= 5 && role == Role.EXTRA) return retreat("badge_retreat", Target.SUBJECT, 10.0);
        if (beat >= 5 && role == Role.OBSERVER) return approach("badge_follow_parent", hasExtra ? Target.EXTRA : Target.SUBJECT, 2.0);
        Target look = role == Role.OBSERVER ? Target.SUBJECT : Target.OBSERVER;
        return hold("badge_glance", look, beat == 0 || beat == 2 || beat == 3);
    }

    private static Step provoke(Role role, int beat, String result, boolean hasOwner) {
        if (role == Role.OBSERVER && beat == 0) return approach("badge_provoke_approach", Target.SUBJECT, 2.5);
        if (role == Role.SUBJECT && beat == 2 && "flee".equals(result) && hasOwner)
            return approach("badge_report_owner", Target.OWNER, 2.5);
        if (role == Role.SUBJECT && beat >= 4 && hasOwner)
            return approach("badge_report_owner", Target.OWNER, 2.5);
        return hold("badge_provoke", role == Role.OBSERVER ? Target.SUBJECT : Target.OBSERVER, beat >= 1 && beat <= 3);
    }

    private static Step plea(Role role, int beat, boolean hasPlayer) {
        if (role == Role.OBSERVER && beat == 0 && hasPlayer) return approach("badge_plea_approach", Target.PLAYER, 3.0);
        if (role == Role.OBSERVER && hasPlayer) return hold("badge_plea_wait", Target.PLAYER, false);
        return hold("badge_plea_watch", role == Role.SUBJECT ? Target.OBSERVER : Target.SUBJECT, false);
    }

    private static Step elder(Role role, int beat, String result, boolean hasExtra) {
        boolean kind = "kind".equals(result);
        if (role == Role.OBSERVER && beat >= 2 && !kind) return retreat("badge_elder_retreat", Target.SUBJECT, 10.0);
        if (role == Role.EXTRA && beat >= 1) return approach("badge_elder_follow", Target.OBSERVER, 2.0);
        return hold("badge_elder", role == Role.EXTRA ? Target.OBSERVER : Target.SUBJECT, beat <= 1);
    }

    private static Step homeClaim(Role role, int beat, String result, boolean hasOwner, boolean hasHome) {
        if (!hasHome) return hold("badge_home_hold", role == Role.OBSERVER ? Target.SUBJECT : Target.OBSERVER, false);
        if (role == Role.OBSERVER && beat == 0) return new Step("badge_home_approach", Action.APPROACH_HOME, Target.NONE, 2.0, DEFAULT_SPEED, 0, APPROACH_SCORE, false);
        if (role == Role.SUBJECT && beat == 2 && "guard".equals(result)) return approach("badge_home_guard", Target.OBSERVER, 2.5);
        if (role == Role.SUBJECT && beat >= 4 && hasOwner) return approach("badge_report_owner", Target.OWNER, 2.5);
        return hold("badge_home_claim", role == Role.OBSERVER ? Target.SUBJECT : Target.OBSERVER, beat == 1 || beat == 3);
    }

    private static Step snatch(Role role, int beat) {
        if (role == Role.OBSERVER && beat == 0) return approach("badge_snatch_approach", Target.SUBJECT, 1.5);
        if (role == Role.OBSERVER && beat >= 2) return retreat("badge_snatch_retreat", Target.SUBJECT, 12.0);
        return hold("badge_snatch", role == Role.OBSERVER ? Target.SUBJECT : Target.OBSERVER, beat == 1);
    }

    private static Step approach(String intentId, Target target, double stopDist) {
        return new Step(intentId, Action.APPROACH_ENTITY, target, stopDist, DEFAULT_SPEED, 0, APPROACH_SCORE, false);
    }

    private static Step retreat(String intentId, Target from, double clearance) {
        return new Step(intentId, Action.RETREAT, from, 0, RETREAT_SPEED, clearance, RETREAT_SCORE, false);
    }

    private static Step hold(String intentId, Target look, boolean boundBeat) {
        return new Step(intentId, Action.HOLD, look, 0, 0, 0, HOLD_SCORE, boundBeat);
    }
}
