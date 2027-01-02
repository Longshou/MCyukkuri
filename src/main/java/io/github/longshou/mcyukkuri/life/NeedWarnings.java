package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.social.Temperament;

/**
 * One warning-band width is one unit of severity. Declaration order breaks physical ties. {@code leading} is the need the body has still to
 * tell of; {@code strongest} is the most pressing one of all, relieving included, with its {@code severity}, for its owner's readouts.
 */
public record NeedWarnings(int mask, Need leading, Need strongest, double severity) {
    public enum Need {
        URINE, STOOL, THIRST, SLEEP, HUNGER, COLD, OVERHEATING, BREEDING;

        public int bit() { return 1 << ordinal(); }
    }

    private static final Need[] ORDER = Need.values();

    public static NeedWarnings sample(float urine, float bowel, float dryness, float energy, float nutrition,
                                      double felt, double cold, double hot, boolean breeding, int alreadyTold) {
        // Start warning in the last tenth of the configured comfort span on either side.
        double margin = (hot - cold) * .1;
        int mask = 0;
        Need leading = null, strongest = null;
        double told = -1, pressing = -1;
        for (var need : ORDER) {
            double severity = switch (need) {
                case URINE -> (urine - 30) / 10.0;
                case STOOL -> (bowel - 30) / 10.0;
                case THIRST -> (dryness - 30) / 10.0;
                case SLEEP -> (40 - energy) / 15.0;
                case HUNGER -> (50 - nutrition) / 20.0;
                case COLD -> (cold + margin - felt) / margin;
                case OVERHEATING -> (felt - (hot - margin)) / margin;
                case BREEDING -> breeding ? 0 : -1;
            };
            if (severity < 0) continue;
            mask |= need.bit();
            if (need == Need.BREEDING) continue;
            if (severity > pressing) {
                strongest = need;
                pressing = severity;
            }
            if (need != Need.URINE && need != Need.STOOL && (alreadyTold & need.bit()) == 0 && severity > told) {
                leading = need;
                told = severity;
            }
        }
        return new NeedWarnings(mask, leading, strongest, Math.max(0, pressing));
    }

    public static double insistence(Temperament traits) {
        return (2 + traits.selfish() + traits.cocky() - traits.patient() - traits.timid()) / 4;
    }
}
