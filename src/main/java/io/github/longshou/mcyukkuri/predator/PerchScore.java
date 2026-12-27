package io.github.longshou.mcyukkuri.predator;

/** Open ground sight lines and branch height contribute equally across their design ranges. */
final class PerchScore {
    static final int MIN_HEIGHT = 4, MAX_HEIGHT = 14;

    static double score(int height, int visible, boolean midday, boolean shaded) {
        return .5 * (height - MIN_HEIGHT) / (MAX_HEIGHT - MIN_HEIGHT) + .5 * visible / 8
                + (midday && shaded ? .4 : 0);
    }

    static boolean eligible(int height, int visible, long cell, Long last, Long previous) {
        return height >= MIN_HEIGHT && height <= MAX_HEIGHT && visible >= 4
                && (last == null || cell != last) && (previous == null || cell != previous);
    }

    static boolean midday(long dayTime, boolean clear) {
        long time = Math.floorMod(dayTime, 24000);
        return clear && time >= 3500 && time < 8500;
    }

    /** Ticks a hunter keeps after prey it can no longer see before the prey is lost: 160 up to 360 with boldness. */
    static int lostAfter(int boldness) {
        return 160 + 2 * Math.clamp(boldness, 0, 100);
    }

    /** How long a hunter that lost sight of living prey keeps searching where it last made it out: patient (bold) and hungrier hunters stay longer, a tiring one gives up sooner. */
    static int searchTicks(int boldness, double nutrition, double huntLine, double energy) {
        double hunger = huntLine <= 0 ? 0 : Math.clamp((huntLine - nutrition) / huntLine, 0, 1);
        double fit = Math.clamp(energy / 100, .3, 1);
        return (int) ((300 + 4 * Math.clamp(boldness, 0, 100)) * (.6 + .8 * hunger) * fit);
    }

    static double huntThreshold(int boldness, boolean midday) {
        int ordinary = 45 + boldness / 5;
        return midday ? ordinary - (18 - .12 * boldness) : ordinary;
    }

    /** Whether a shout heard from afar draws this hunter to come and look, by its hunger, courage (boldness), and hour of the day. */
    static boolean investigatesShout(double nutrition, double huntLine, int boldness, long dayTime, boolean clear) {
        long time = Math.floorMod(dayTime, 24000);
        boolean midday = midday(dayTime, clear);
        boolean night = time >= 13000 && time < 23000;
        if (nutrition >= huntLine) return false;
        if (midday && boldness < 60 && nutrition > huntLine - 10) return false;
        return night || boldness >= 35 || nutrition < huntLine - 15;
    }
}
