package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.social.Temperament;

/** How a young that sails but still belongs to its family goes out with her: pure scores from its own stats ({@link Convoy} holds the
 *  choice for the outing and does the paddling). */
final class ConvoyChoice {
    enum Choice { CONVOY, SQUEEZE, STAY }
    /** What stopped a young from squeezing aboard the parent's hat when it last chose. */
    enum Refusal { NONE, NOT_ON_BANK, HULL_REFUSED }

    /** The least convoy score at which a young that cannot squeeze goes out on its own hat rather than stays ashore. */
    static final double CONVOY_MIN = .35;
    /** The nearest leash (blocks from the parent's hat) and how much boldness adds to it. */
    static final double LEASH_MIN = 3, LEASH_SPAN = 3;

    private ConvoyChoice() {}

    /** How much it wants its own hat alongside: bold, unattached, energetic, big for the hull. {@code size}: 0..1. */
    static double convoyScore(int boldness, int attachment, double energy, double size) {
        return .45 * Temperament.ramp(boldness, 30, 80) + .25 * (1 - Temperament.ramp(attachment, 20, 80))
                + .20 * Temperament.ramp(energy, 30, 80) + .10 * Math.clamp(size, 0, 1);
    }

    /** How much it wants mother's boat: attached, timid, tired, needy. */
    static double squeezeScore(int boldness, int attachment, double energy, boolean needy) {
        return .40 * Temperament.ramp(attachment, 20, 80) + .30 * (1 - Temperament.ramp(boldness, 20, 80))
                + .20 * (1 - Temperament.ramp(energy, 30, 80)) + (needy ? .10 : 0);
    }

    /** The larger score wins (a tie keeps {@code previous}, else the boat); a young that cannot squeeze convoys when it wants that at
     *  least {@link #CONVOY_MIN}, else stays; one that cannot convoy squeezes when it can, else stays. */
    static Choice choose(int boldness, int attachment, double energy, double size, boolean needy, boolean convoyOk, boolean squeezeOk,
            Choice previous) {
        double convoy = convoyScore(boldness, attachment, energy, size), squeeze = squeezeScore(boldness, attachment, energy, needy);
        if (!squeezeOk) return convoyOk && convoy >= CONVOY_MIN ? Choice.CONVOY : Choice.STAY;
        if (!convoyOk) return Choice.SQUEEZE;
        if (Math.abs(convoy - squeeze) < 1e-9) return previous != null ? previous : Choice.SQUEEZE;
        return convoy > squeeze ? Choice.CONVOY : Choice.SQUEEZE;
    }

    /** Whether a held choice must be reconsidered because the fact that refused squeezing changed.
     *  Only a {@link Choice#STAY} decision caused by a refusal reopens; {@link Choice#CONVOY} and {@link Choice#SQUEEZE} hold for the outing. */
    static boolean reopen(Choice held, Refusal heldRefusal, int heldRiders, Refusal currentRefusal, int currentRiders) {
        if (held != Choice.STAY) return false;
        if (heldRefusal == Refusal.NOT_ON_BANK) return currentRefusal != Refusal.NOT_ON_BANK;
        if (heldRefusal == Refusal.HULL_REFUSED) return currentRefusal != Refusal.HULL_REFUSED || currentRiders != heldRiders;
        return false;
    }

    /** How far (blocks) from her hat it keeps: 3 to 6, the bolder the further. */
    static double leash(int boldness) { return LEASH_MIN + LEASH_SPAN * Temperament.ramp(boldness, 20, 80); }

    /** Launching from the bank forbids dusk/fatigue; staying afloat beside a parent keeps a calm dry dusk moored together. */
    static boolean canStayAfloat(boolean hatBoat, boolean usableHat, boolean rain, boolean dusk, boolean alreadyAfloat,
            double energy, double nutrition, double minEnergy, double minNutrition) {
        return hatBoat && usableHat && !rain && nutrition >= minNutrition
                && (alreadyAfloat ? dusk || energy >= minEnergy : !dusk && energy >= minEnergy);
    }
}
