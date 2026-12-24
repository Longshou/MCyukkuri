package io.github.longshou.mcyukkuri.family;

/**
 * How far the worry over a missing child has gone (pure): she asks after it, then shouts, and after a long vain search her voice breaks.
 * It grows with the time she has been calling, sooner for one who clings to her young and later for a composed or a bold one.
 */
public enum SearchWorry {
    ASKING("child_call_ask", ""), SHOUTING("child_call_loud", "loud"), TEARFUL("child_call_tears", "tearful");

    /** What she calls, and the band her faces are chosen by (presentation/state_overrides.json {@code search.*}). */
    final String line, band;
    /** An ordinary temper raises its voice after 15 s and is near tears after 50 s. */
    private static final int SHOUTS = 300, BREAKS = 1000;

    SearchWorry(String line, String band) { this.line = line; this.band = band; }

    static SearchWorry at(long calling, int attachment, int selfControl, int boldness) {
        double felt = calling * (1 + (.6 * (attachment - 50) - .4 * (selfControl - 50) - .2 * (boldness - 50)) / 100);
        return felt >= BREAKS ? TEARFUL : felt >= SHOUTS ? SHOUTING : ASKING;
    }

    /** Rests between two call rounds: a warm parent calls again sooner, and each does as its worry grows. */
    int interval(int friendliness) { return (200 + 3 * (100 - friendliness)) * (4 - ordinal()) / 4; }
}
