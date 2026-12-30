package io.github.longshou.mcyukkuri.interaction;

/**
 * Pure stat-driven rules for a body pinned by {@code pin_tool}: periodic in-place struggling while pinned,
 * and the immediate pain/wary/relief reaction when a player takes the pin out.
 */
public final class PinBehavior {
    public enum Kind { PAIN, WARY, RELIEF }

    public record Stats(float healthRatio, float unease, float fear, float trust,
                        int boldness, int selfControl, boolean weak, int pinElapsed) {}

    public record Outcome(Kind kind, String face, String line, String clip, float relief) {}

    private static final float MIN_STRUGGLE_ENERGY = 15f;

    private PinBehavior() {}

    /**
     * Whether a pinned body visibly struggles in place at {@code elapsed} ticks.
     * Bolder, less self-controlled individuals thrash more often and slightly longer; weak or exhausted ones droop in place.
     */
    public static boolean struggling(int elapsed, int boldness, int selfControl, float energy, boolean weak) {
        if (elapsed < 0 || weak || energy < MIN_STRUGGLE_ENERGY) return false;
        int cycle = Math.clamp(Math.round(130 - boldness * 0.45f + selfControl * 0.35f), 60, 180);
        int burst = Math.clamp(Math.round(22 + boldness * 0.18f - selfControl * 0.08f), 20, 40);
        return (elapsed % cycle) < burst;
    }

    /**
     * Immediate reaction when the pin is taken out: driven by injury, fear/trust of the puller, unease and temperament.
     * Every face id is in the shared selectable face set; silence is used for relief rather than a mismatched "healed" line.
     */
    public static Outcome extract(Stats stats) {
        float health = Math.clamp(stats.healthRatio(), 0f, 1f);
        float painPressure = (1f - health) * 100f + (50 - stats.boldness()) * 0.35f + (50 - stats.selfControl()) * 0.25f;
        if (health < 0.55f || painPressure >= 48f) {
            String face = stats.selfControl() >= 65 ? "teary_pant" : "cry";
            String clip = stats.weak() ? "droop" : "startle";
            return new Outcome(Kind.PAIN, face, "wounded_pin", clip, 0f);
        }
        float dreadScore = stats.fear() + (stats.unease() - 50f) * 0.35f - stats.trust() * 0.25f;
        if (stats.fear() >= 35f || dreadScore >= 40f) {
            boolean highDread = dreadScore >= 65f;
            String face = highDread ? "teary_frown" : "teary";
            String line = stats.fear() >= 35f ? "afraid_human" : "";
            String clip = highDread ? "tremble" : "droop";
            float relief = stats.fear() < 50f ? 2f : 0f;
            return new Outcome(Kind.WARY, face, line, clip, relief);
        }
        String face = stats.trust() >= 15f && stats.fear() < 25f ? "teary_smile"
                : stats.unease() >= 55f ? "teary_pant" : "side_teary";
        float relief = Math.clamp(4f + stats.trust() / 25f, 4f, 8f);
        return new Outcome(Kind.RELIEF, face, "", "droop", relief);
    }
}
