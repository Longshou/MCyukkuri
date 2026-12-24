package io.github.longshou.mcyukkuri.social;

import java.util.function.IntConsumer;

/** Credits one frame only after both roles have received it. */
final class PairContactClock {
    private final int length;
    private int ticks;
    private long publishedAt = Long.MIN_VALUE;

    PairContactClock(int length) { this.length = length; }

    int ticks() { return ticks; }
    boolean complete() { return ticks == length; }
    boolean finished(long now) { return complete() && now > publishedAt; }

    /** The frame cleared in the tick that published it never reached either end-of-tick draw. */
    int releasedTicks(long now) { return now == publishedAt ? ticks - 1 : ticks; }

    /** A continuous obstruction may use one passage window without taking time from the shared pose. */
    boolean waitsForClearance(long now, int allowance) {
        return now - publishedAt <= allowance;
    }

    /** The start tick at which both draws, at {@code now}, stay on the frame last published; the next one follows on from it. */
    long heldStart(long now) { return now - (ticks - 1); }

    void publish(long now, IntConsumer first, IntConsumer second) {
        if (now == publishedAt || complete()) return;
        first.accept(ticks);
        second.accept(ticks);
        publishedAt = now;
        ticks++;
    }
}
