package io.github.longshou.mcyukkuri.family;

/** Pure departure-wish weighing for grown young ready to leave home (no Minecraft imports). */
public final class IndependenceRules {
    private IndependenceRules() {}

    /**
     * Wish score offered against daily errands: starts at 55, grows with days since ready (+4/day up to +20),
     * crowding (+8), and recent household quarrels (+5 each up to +20), and shrinks with attachment (up to -12).
     * Clamped to [35, 82] so urgent hunger, danger, and sleep always outrank leaving home.
     */
    public static double departDesire(long readyTicks, boolean crowded, int recentQuarrels, int attachment) {
        double daysReady = Math.clamp(readyTicks / 24000.0, 0.0, 5.0);
        double quarrels = Math.clamp(recentQuarrels, 0, 4);
        double attach = Math.clamp((attachment - 20) / 70.0, 0.0, 1.0);
        return Math.clamp(55.0 + 4.0 * daysReady + (crowded ? 8.0 : 0.0) + 5.0 * quarrels - 12.0 * attach, 35.0, 82.0);
    }
}
