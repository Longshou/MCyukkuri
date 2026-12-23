package io.github.longshou.mcyukkuri.life;

public final class Duty {
    /** Real obligations that hold a body's lifetime and release with a cooldown (no ordinal ranking). */
    public enum Kind { RULES, WATCH, SEARCH, SEAL }
    public enum End { DONE, FAILED, DEADLINE, EMERGENCY, YIELDED, REPLACED }

    /** Five seconds for danger at the edge of sight to settle before reclaiming. */
    static final int EMERGENCY_SETTLE = 100;

    private Duty() {}

    /** {@code ownNeed}: a need of its own keeps the body from this duty; held on, the duty would keep it from that need as well. */
    static End lapse(long now, long deadline, boolean emergency, boolean ownNeed) {
        return emergency ? End.EMERGENCY : ownNeed ? End.YIELDED : now >= deadline ? End.DEADLINE : null;
    }

    static long coolUntil(End end, long now, int failCooldown) {
        return switch (end) {
            case FAILED, DEADLINE -> now + failCooldown;
            case EMERGENCY -> now + EMERGENCY_SETTLE;
            default -> now;
        };
    }
}
