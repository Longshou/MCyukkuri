package io.github.longshou.mcyukkuri.family;

/**
 * How far the worry over a missing child has gone (pure): she asks after it, then shouts, and after a long vain search her voice breaks.
 * It grows with the time she has been calling, sooner for one who clings to her young, at dusk/night, in danger, or for a smaller child,
 * later for a composed or a bold one, and ebbs briefly when she hears the child answer.
 */
public enum SearchWorry {
    ASKING("child_call_ask", "", 1.0), SHOUTING("child_call_loud", "loud", 1.18), TEARFUL("child_call_tears", "tearful", 1.35);

    /** What she calls, and the band her faces are chosen by (presentation/state_overrides.json {@code search.*}). */
    final String line, band;
    /** Walk pace multiplier while searching at this worry stage. */
    final double speed;
    /** An ordinary temper in calm daylight raises its voice after 11 s and is near tears after 35 s. */
    static final int SHOUTS = 220, BREAKS = 700, HEARD_EBB = 240;

    SearchWorry(String line, String band, double speed) { this.line = line; this.band = band; this.speed = speed; }

    static double felt(long calling, int attachment, int selfControl, int boldness,
                       boolean duskOrNight, boolean danger, boolean baby, double childSize, long sinceHeard) {
        double charScale = Math.max(.4, 1 + (.6 * (attachment - 50) - .4 * (selfControl - 50) - .2 * (boldness - 50)) / 100.0);
        double timeScale = duskOrNight ? 1.35 : 1.0;
        double dangerScale = danger ? 1.5 : 1.0;
        double sizeScale = baby ? 1.35 : childSize > 0 ? Math.clamp(1.25 - .55 * childSize, .75, 1.25) : 1.0;
        double ebb = sinceHeard >= 0 && sinceHeard < HEARD_EBB ? .55 + .45 * (sinceHeard / (double) HEARD_EBB) : 1.0;
        return Math.max(0, calling) * charScale * timeScale * dangerScale * sizeScale * ebb;
    }

    static SearchWorry at(double felt) {
        return felt >= BREAKS ? TEARFUL : felt >= SHOUTS ? SHOUTING : ASKING;
    }

    static SearchWorry at(long calling, int attachment, int selfControl, int boldness) {
        return at(felt(calling, attachment, selfControl, boldness, false, false, false, 0, -1));
    }

    static SearchWorry at(long calling, int attachment, int selfControl, int boldness,
                          boolean duskOrNight, boolean danger, boolean baby, double childSize, long sinceHeard) {
        return at(felt(calling, attachment, selfControl, boldness, duskOrNight, danger, baby, childSize, sinceHeard));
    }

    /** After an unanswered call in heightened worry, a sharp or bold parent grumbles; a gentler or self-controlled one blames herself. */
    static String lamentLine(int friendliness, int boldness, int selfControl) {
        double sharp = .4 * (100 - Math.clamp(friendliness, 0, 100))
                + .35 * Math.clamp(boldness, 0, 100)
                + .25 * (100 - Math.clamp(selfControl, 0, 100));
        return sharp >= 55 ? "child_search_grumble" : "child_search_blame";
    }

    /** Walk speed factor during the search (stacks gently over the base walk; running home when spotted still uses {@code RUN}). */
    double speed() { return speed; }

    /** Rests between two call rounds: a warm parent calls again sooner, and each does as its worry grows. */
    int interval(int friendliness) { return (200 + 3 * (100 - friendliness)) * (4 - ordinal()) / 4; }
}
