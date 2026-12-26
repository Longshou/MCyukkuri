package io.github.longshou.mcyukkuri.perception;

/** What an observer can infer from the evidence of a companion. */
public final class CompanionMath {
    private CompanionMath() {}

    public enum Mode { HEARD, GLASS, CLEAR, CONTACT }

    /** A shared-home sighting survives intervening sounds and sightings elsewhere. Only a new absence can renew a welcome. */
    static final class Homecoming {
        private static final int ABSENCE = 600;
        static final int WINDOW = 600;
        private long seen = -1, arrival = -1;

        void observerLeft() { seen = -1; }

        boolean see(long now, boolean welcome) {
            boolean returned = seen >= 0 && now - seen >= ABSENCE && welcome && arrivedAt(now) < 0;
            seen = now;
            if (returned) arrival = now;
            return returned;
        }

        long arrivedAt(long now) { return arrival >= 0 && now - arrival <= WINDOW ? arrival : -1; }

        long take(long now) {
            long at = arrivedAt(now);
            arrival = -1;
            return at;
        }
    }

    /** Keep the actual landing point as the child walks. Each step must not move the bank with it. */
    public record Landing(double x, double y, double z) {
        public Landing near(double px, double py, double pz) {
            double dx = x - px, dy = y - py, dz = z - pz;
            return dx * dx + dy * dy + dz * dz <= 64 ? this : null;
        }
    }

    public record Observation(Mode mode, double side, boolean shore, Landing landing, boolean home,
                              boolean attended, boolean riding, boolean needsCarry, boolean still, float size) {
        public static Observation sound() {
            return new Observation(Mode.HEARD, 0, false, null, false, false, false, false, false, 0);
        }

        /** Seen lying on dry ground, unable to walk off: it stays there until a sound or the empty place says otherwise. */
        public boolean lying() { return (mode == Mode.CLEAR || mode == Mode.CONTACT) && shore && needsCarry; }

        /** Seen awake and on its own, so it may have walked on since; one asleep, frozen stiff or riding something could not. */
        public boolean couldWalkOff() { return !still && !riding; }

        /** A heard position says nothing about the current surroundings. Body knowledge survives. */
        public Observation heard() {
            return new Observation(Mode.HEARD, side, false, null, false, false, false, needsCarry, false, size);
        }

        public boolean replaces(long tick, Observation previous, long previousTick) {
            return tick > previousTick || tick == previousTick && (mode != Mode.HEARD || previous.mode == Mode.HEARD);
        }
    }

    /**
     * Retention in ticks: 200..440 ticks of base memory (10..22 s), shifted 0.75..1.25 by attachment
     * and ×1.25 for a remembered child.
     */
    public static long retentionTicks(int intelligence, int attachment) {
        double base = 200 + 240 * Sight.ramp(intelligence, 20, 80);
        double attachmentShift = 0.75 + 0.50 * Sight.ramp(attachment, 20, 80);
        return Math.round(base * attachmentShift * 1.25);
    }

    /** Eviction order for over-cap child memories: absent entries before present ones, oldest {@code lastTick} first. */
    public static int evictCompare(boolean aPresent, long aTick, boolean bPresent, long bTick) {
        int byPresence = Boolean.compare(aPresent, bPresent);
        return byPresence != 0 ? byPresence : Long.compare(aTick, bTick);
    }
}
