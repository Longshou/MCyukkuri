package io.github.longshou.mcyukkuri.perception;

/** Pure math for {@link CompanionMemory}: how long a remembered child or mate is still trusted near its last known position. */
public final class CompanionMath {
    private CompanionMath() {}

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
