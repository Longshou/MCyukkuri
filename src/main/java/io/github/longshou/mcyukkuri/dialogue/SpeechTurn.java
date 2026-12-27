package io.github.longshou.mcyukkuri.dialogue;

/**
 * Local turn-taking for performance lines: prevents nearby speakers from talking over each
 * other on the same tick while bounding wait time so dropped crowd echoes never go stale.
 */
public final class SpeechTurn {
    public static final int TURN_RADIUS = 10;
    public static final int TURN_BREATH = 10;
    public static final int MAX_WAIT = 110;
    /** Longest tail of a running cry a new urgent cry waits out so it follows at once without going stale after its moment. */
    public static final int CRY_WAIT = 40;
    /** An ordinary line's length, for a turn that is asked about before the words are chosen. */
    public static final int LINE_TICKS = 60;
    /** Shared-event chorus window and speaker caps inside {@link #TURN_RADIUS}: 1 ordinary or 2 urgent; others react with face and motion. */
    public static final int CHORUS_WINDOW = LINE_TICKS + TURN_BREATH;
    public static final int CHORUS_MAX_ORDINARY = 1, CHORUS_MAX_URGENT = 2;

    /** Pure chorus gate: allows another nearby speaker to voice the same event/matter only below the cap. */
    public static boolean mayJoinChorus(int nearbyCount, boolean urgent) {
        return nearbyCount < (urgent ? CHORUS_MAX_URGENT : CHORUS_MAX_ORDINARY);
    }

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
     * Whether a neighbour's waiting line comes before the one asked about at {@code now}: it was asked for first (its number is lower, so two
     * lines never wait for each other) and it is due before a line begun now would be over.
     */
    public static boolean goesFirst(long now, long theirDue, long theirNumber, long number) {
        return theirNumber < number && theirDue < now + LINE_TICKS + TURN_BREATH;
    }

    /**
     * Whether a reaction that begins ends the waiting line (number {@code waiting}). A line whose own beat gave up only its look
     * ({@code released}) outlives a reaction that brings no {@code words}; one that brings its own takes the place.
     */
    public static boolean endsWaiting(long waiting, long released, String words) {
        return waiting != released || words != null && !words.isEmpty();
    }

    /** First tick this speaker may start relative to the latest busy neighbor within turn radius. */
    public static long nextSlot(long now, long neighborBusyUntil) {
        if (neighborBusyUntil <= 0 || now >= neighborBusyUntil + TURN_BREATH) return now;
        return neighborBusyUntil + TURN_BREATH;
    }

    private SpeechTurn() {}
}
