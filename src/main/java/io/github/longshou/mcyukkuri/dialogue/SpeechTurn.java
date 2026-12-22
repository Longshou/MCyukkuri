package io.github.longshou.mcyukkuri.dialogue;

/**
 * Local turn-taking for performance lines: prevents nearby speakers from talking over each
 * other on the same tick while bounding wait time so dropped crowd echoes never go stale.
 */
public final class SpeechTurn {
    public static final int TURN_RADIUS = 10;
    public static final int TURN_BREATH = 10;
    public static final int MAX_WAIT = 110;
    /** An ordinary line's length, for a turn that is asked about before the words are chosen. */
    static final int LINE_TICKS = 60;

    /** What a line is to the one who asks for it, lowest first: small talk, a beat of the speaker's own performance (rank 2), an answer to a
     *  person (to the owner's own act, or a beat said to a person), a cry (rank 3 and up by the event itself, never by a caller's floor). */
    public enum Rank {
        CHATTER, BEAT, ADDRESSED, URGENT;

        public static Rank of(int priority, boolean urgent, boolean ownerAct, boolean toPerson) {
            if (urgent) return URGENT;
            return ownerAct || toPerson && priority >= 2 ? ADDRESSED : priority >= 2 ? BEAT : CHATTER;
        }

        /** A body keeps one line waiting: a cry or a line of a higher rank takes its place, any other is refused until that one has ended. */
        public boolean replaces(Rank waiting) { return this == URGENT || compareTo(waiting) > 0; }
    }

    /**
     * Whether a neighbour's waiting line comes before the one asked about at {@code now}: it was asked for first (its deadline is earlier, the
     * lower id on a tie, so two lines never wait for each other) and it is due before a line begun now would be over.
     */
    public static boolean goesFirst(long now, long theirDue, long theirDeadline, int theirId, long deadline, int id) {
        return theirDue < now + LINE_TICKS + TURN_BREATH
                && (theirDeadline < deadline || theirDeadline == deadline && theirId < id);
    }

    public enum Action { SPEAK_NOW, DEFER, DROP }

    public record Decision(Action action, long dueTick) {
        public boolean speakNow() { return action == Action.SPEAK_NOW; }
        public boolean defer() { return action == Action.DEFER; }
        public boolean drop() { return action == Action.DROP; }
    }

    /** First tick this speaker may start relative to the latest busy neighbor within turn radius. */
    public static long nextSlot(long now, long neighborBusyUntil) {
        if (neighborBusyUntil <= 0 || now >= neighborBusyUntil + TURN_BREATH) return now;
        return neighborBusyUntil + TURN_BREATH;
    }

    /** Decide whether to speak immediately, defer to {@code nextSlot}, or drop when waiting past {@code expiresAt}. */
    public static Decision evaluate(long now, long neighborBusyUntil, long expiresAt) {
        long slot = nextSlot(now, neighborBusyUntil);
        if (slot <= now) return new Decision(Action.SPEAK_NOW, now);
        if (slot <= expiresAt) return new Decision(Action.DEFER, slot);
        return new Decision(Action.DROP, -1);
    }

    private SpeechTurn() {}
}
