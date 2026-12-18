package io.github.longshou.mcyukkuri.family;

/** Consecutive game ticks in which a pair actually touches. A pause breaks the interval. */
final class ContactInterval {
    private long last;
    private int ticks;

    int observe(long now, boolean touching) {
        if (!touching) ticks = 0;
        else if (ticks == 0 || now != last) ticks = now == last + 1 ? ticks + 1 : 1;
        last = now;
        return ticks;
    }

    int ticks() { return ticks; }
    void clear() { ticks = 0; }
}
