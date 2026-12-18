package io.github.longshou.mcyukkuri.perception;

/** Pure math for {@link CompanionMemory}: how long a remembered child or mate is still trusted near its last known position. */
public final class CompanionMath {
    private CompanionMath() {}

    public enum Mode { HEARD, GLASS, CLEAR, CONTACT }

    /** Context observed at one point. A sound supplies none of the previous visual detail. */
    public record Observation(Mode mode, double side, boolean shore, boolean landed, boolean home,
                              boolean attended, boolean riding, boolean needsCarry, float size) {
        public static Observation sound() {
            return new Observation(Mode.HEARD, 0, false, false, false, false, false, false, 0);
        }

        public boolean replaces(long tick, Observation previous, long previousTick) {
            return tick > previousTick || tick == previousTick && (mode != Mode.HEARD || previous.mode == Mode.HEARD);
        }
    }

    /**
     * Retention in ticks: keener and more attached individuals keep a companion's last position in mind longer; a child or mate
     * counts the same. 200..440 ticks of base memory (10..22 s), shifted 0.75..1.25 by attachment and ×1.25 for a remembered
     * child or mate: about 190..690 ticks.
     */
    public static long retentionTicks(int intelligence, int attachment) {
        double base = 200 + 240 * Sight.ramp(intelligence, 20, 80);
        double attachmentShift = 0.75 + 0.50 * Sight.ramp(attachment, 20, 80);
        return Math.round(base * attachmentShift * 1.25);
    }
}
