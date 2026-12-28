package io.github.longshou.mcyukkuri.family;

/**
 * Pure self-driven decision math for a grown yukkuri that hears a newborn from a cut stalk call it "mother".
 * Weighs caring, own dependents, hunger, kinship of kind, character traits and distress; zero Minecraft imports.
 */
public final class StemImprintMath {
    public static final int MAX_DEPENDENTS = 3;
    public static final double ACCEPT_THRESHOLD = 0.50;

    public record Input(
            boolean awake,
            int dependents,
            boolean aquaticMatch,
            boolean speciesGroupMatch,
            boolean wildRoomOk,
            boolean recognizes,
            boolean sameSpecies,
            boolean samePool,
            double caring,
            double selfish,
            double patient,
            double attached,
            double nutrition,
            double unease,
            boolean pet) {}

    public record Decision(boolean accepted, double score, String reason) {}

    public static Decision evaluate(Input in) {
        if (!in.awake()) return new Decision(false, -1, "sleeping");
        if (!in.aquaticMatch()) return new Decision(false, -1, "aquatic_mismatch");
        if (!in.speciesGroupMatch()) return new Decision(false, -1, "kind_mismatch");
        if (in.dependents() >= MAX_DEPENDENTS) return new Decision(false, -1, "max_dependents");
        if (!in.wildRoomOk()) return new Decision(false, -1, "no_room");
        if (!in.recognizes()) return new Decision(false, -1, "no_recognition");

        double kinBonus = in.sameSpecies() ? 0.18 : (in.samePool() ? 0.06 : -0.05);
        double childPenalty = Math.max(0, in.dependents()) * 0.12;
        double foodTerm = in.nutrition() >= 50.0
                ? 0.05
                : -0.35 * ramp(50.0 - in.nutrition(), 0.0, 40.0);
        double uneaseTerm = 0.18 * ramp(in.unease(), 20.0, 80.0);
        double petBonus = in.pet() ? 0.04 : 0.0;

        double score = 0.14
                + 0.45 * clamp01(in.caring())
                - 0.25 * clamp01(in.selfish())
                + 0.10 * clamp01(in.patient())
                + 0.08 * clamp01(in.attached())
                + kinBonus
                - childPenalty
                + foodTerm
                - uneaseTerm
                + petBonus;

        if (score >= ACCEPT_THRESHOLD) return new Decision(true, score, "accept");
        return new Decision(false, score, primaryRefusal(in, foodTerm, childPenalty, uneaseTerm, kinBonus));
    }

    private static String primaryRefusal(Input in, double foodTerm, double childPenalty, double uneaseTerm, double kinBonus) {
        double coldDrag = Math.max(0.0, 0.45 * (0.5 - clamp01(in.caring())) + 0.25 * (clamp01(in.selfish()) - 0.5));
        double hungerDrag = Math.max(0.0, -foodTerm);
        double kinDrag = Math.max(0.0, 0.18 - kinBonus);
        String reason = "cold";
        double worst = coldDrag;
        if (hungerDrag > worst) { worst = hungerDrag; reason = "hungry"; }
        if (childPenalty > worst) { worst = childPenalty; reason = "busy_children"; }
        if (uneaseTerm > worst) { worst = uneaseTerm; reason = "distressed"; }
        if (kinDrag > worst && !in.sameSpecies()) reason = "kinship";
        return reason;
    }

    private static double ramp(double value, double low, double high) {
        return Math.clamp((value - low) / (high - low), 0.0, 1.0);
    }

    private static double clamp01(double value) {
        return Math.clamp(value, 0.0, 1.0);
    }

    private StemImprintMath() {}
}
