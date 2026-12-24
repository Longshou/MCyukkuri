package io.github.longshou.mcyukkuri.dialogue;

/** Server-only transient admission state; deliberately never saved in entity NBT. */
public final class SpeechTiming {
    private long start, end, next, quiet;
    private int priority = -1;
    private boolean addressed;

    /**
     * No line starts while one runs, and none starts inside the gap after it, except an urgent one (wounds, fright, loss: its own
     * natural priority is 3 or more, never a floor a caller gave it) of a higher priority than the line it breaks in on. After an
     * ordinary line (priority below 2) a further quiet keeps ordinary chatter apart.
     */
    private boolean available(long now, int incomingPriority, boolean urgent) {
        if (now < opens(incomingPriority)) return urgent && incomingPriority > priority;
        return !(now < quiet && incomingPriority < 2);
    }

    /** What a body goes on to say after its own cry belongs to that cry: a beat follows it after a breath, any other line after the gap. */
    private long opens(int incomingPriority) { return incomingPriority == 2 && priority >= 3 ? end + SpeechTurn.TURN_BREATH : next; }

    /** Whether a line may start now (the body's own turn among its neighbours is checked beside this, in {@code YukkuriEntity}).
     *  Whether a refused line waits or ends is decided there too. */
    public boolean canSpeak(long now, int incomingPriority, boolean urgent) {
        return available(now, incomingPriority, urgent);
    }

    /** Whether the speaker is between lines: nothing running and the gap after the last one over. */
    public boolean idle(long now) { return now >= next; }

    /** The first tick a line of {@code incomingPriority} may start: after the last line (and, below a performance floor, after its
     *  chatter quiet); {@code now} itself when that is already past. A beat that must be heard defers to this tick. */
    public long nextStart(long now, int incomingPriority) {
        return Math.max(now, Math.max(opens(incomingPriority), incomingPriority < 2 ? quiet : 0));
    }

    /**
     * The first tick a non-urgent line that answers the owner's own act may start: it ignores the gap and the chatter quiet after the
     * running line and cuts a running line below the urgent rank once that line has been heard for {@code dwell} ticks (so click spam does
     * not stutter). A running urgent line (a cry, rank 3 or more) is cut only by an urgent line (the ordinary urgent path), so the reply
     * waits for its end. {@code now} itself when nothing runs.
     */
    public long ownerStart(long now, int dwell) {
        if (now >= end) return now;
        return priority >= 3 ? end : Math.max(now, Math.min(end, start + dwell));
    }

    /** Keeps the door shut at least until {@code until}: a nearby line still fading staggers the retry. */
    public void defer(long until) { quiet = Math.max(quiet, until); }

    public boolean admit(long now, int duration, int incomingPriority, boolean urgent) {
        if (!available(now, incomingPriority, urgent)) return false;
        begin(now, duration, incomingPriority, false);
        return true;
    }

    /** {@code toPerson}: the line is an answer to a person, which another such answer does not talk over. */
    public void begin(long now, int duration, int incomingPriority, boolean toPerson) {
        priority = incomingPriority;
        addressed = toPerson;
        start = now;
        end = now + duration;
        next = end + 30 + duration / 2;
        quiet = end + gap(duration, incomingPriority);
    }

    /** The quiet after a line before the next ordinary line: longer after chatter, the line's own length after a performance line. */
    static int gap(int duration, int priority) {
        return priority == 0 ? 200 : priority == 1 ? 120 : 30 + duration / 2;
    }
    public long end() { return end; }
    /** Whether the last line begun was an answer to a person. */
    public boolean addressed() { return addressed; }
    /** Whether an ordinary line (below the urgent rank of cries, 3) is still being said. */
    public boolean ordinaryRunning(long now) { return now < end && priority < 3; }
    public void interrupt() { start = end = next = quiet = 0; priority = -1; }
}
