package io.github.longshou.mcyukkuri.settlement;

/**
 * Pure aversion weighing for visible mould encounters. Zero Minecraft imports so unit tests stay deterministic.
 * Light spots (tier 1) stay tolerable; from visible spots (tier 2, stages 3-5) up, strangers, weak bonds and detached
 * kin shrink back or drive the sick one out, while attached kin suffer and stay longer.
 */
public final class MoldAversion {
    static final int UNAWARE_RELIEF = 12;

    private MoldAversion() {}

    static double score(int moldTier, double closeness, int friendliness, int boldness,
                        int attachment, int bond, boolean careOrMate, boolean knowsMoldLore) {
        int visibleSeverity = switch (moldTier) {
            case 1 -> 2;
            case 2 -> 5;
            case 3 -> 7;
            case 4 -> 8;
            default -> 0;
        };
        double ties = careOrMate ? .55 * attachment : 0;
        return 10 * visibleSeverity + 12 * Math.max(0, closeness) + .18 * (100 - friendliness)
                + .12 * (100 - boldness) - 38 - .30 * bond - ties
                - (knowsMoldLore ? 0 : UNAWARE_RELIEF);
    }
}
