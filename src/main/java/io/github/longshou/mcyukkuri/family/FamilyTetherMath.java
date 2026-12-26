package io.github.longshou.mcyukkuri.family;

/**
 * Pure, smooth range curves for a dependent young's family closeness: comfort band, anchor take/keep reach, and
 * on-foot follow reach grow steadily with age, body size, mobility/vitality and temperament, with no stage switch.
 */
public final class FamilyTetherMath {
    /** Adult-like anchor take/keep distances (blocks). */
    public static final double TAKE_MAX = 12, KEEP_MAX = 24;
    /** Minimum and maximum comfort-band outer edge (blocks; capped below the 8-block lost gate). */
    public static final double BAND_MIN = 1.2, BAND_MAX = 8.0;
    /** Minimum comfort-band inner edge (blocks) and fraction of the outer edge. */
    public static final double INNER_MIN = 0.6, INNER_SHARE = 0.45;
    /** Maturity fraction where anchor and follow ranges smoothly reach their full values. */
    public static final double FULL_MATURITY = 0.45;
    /** Base comfort radius span from birth (maturity 0) to adulthood (maturity 1). */
    private static final double BASE_BIRTH = 1.5, BASE_SPAN = 6.5;
    /** Default adult scale fallback when dividing current scale. */
    private static final double MIN_ADULT_SCALE = 0.1;

    private FamilyTetherMath() {}

    /** Comfort band in blocks around the family anchor. */
    public record Band(double near, double far) {
        public int nearBlocks() { return Math.max(1, (int) Math.round(near)); }
        public int farBlocks() { return Math.max(1, (int) Math.round(far)); }
    }

    /** Normalized developmental maturity in [0, 1] from loaded age and relative body scale (continuous, no stage switch). */
    public static double maturity(long age, double scale, double adultScale) {
        double ageFrac = Math.clamp(age / (double) GrowthTiming.ADULT_START, 0.0, 1.0);
        double bodyFrac = Math.clamp(scale / Math.max(MIN_ADULT_SCALE, adultScale), 0.0, 1.0);
        return Math.clamp(0.55 * ageFrac + 0.45 * bodyFrac, 0.0, 1.0);
    }

    /** Temperament multiplier shared by comfort band and trail reach (inputs in [0, 1]). */
    public static double temperShift(double curious, double timid, double attached) {
        return 1.0 + 0.25 * curious - 0.20 * timid - 0.15 * attached;
    }

    /** Body factor from mobility and vitality (energy and health ratio in [0, 1]). */
    public static double bodyFactor(double energy, double healthRatio, boolean crawler) {
        double vitality = Math.clamp(energy / 100.0, 0.0, 1.0) * Math.clamp(healthRatio, 0.0, 1.0);
        return (crawler ? 0.65 : 1.0) * (0.7 + 0.3 * vitality);
    }

    /** Comfort band around the family anchor for a young with these traits and condition. */
    public static Band band(double maturity, double curious, double timid, double attached,
                            double energy, double healthRatio, boolean crawler) {
        double base = BASE_BIRTH + BASE_SPAN * Math.clamp(maturity, 0.0, 1.0);
        double far = Math.clamp(base * temperShift(curious, timid, attached) * bodyFactor(energy, healthRatio, crawler),
                BAND_MIN, BAND_MAX);
        return new Band(Math.max(INNER_MIN, far * INNER_SHARE), far);
    }

    /** Quadratic ramp from 0 at birth to 1 at {@link #FULL_MATURITY}. */
    public static double ramp(double maturity) {
        double t = Math.clamp(maturity / FULL_MATURITY, 0.0, 1.0);
        return t * t;
    }

    /** Distance (blocks) within which a walking caregiver becomes this young's anchor. */
    public static double takeRange(double maturity, double far) {
        double w = ramp(maturity);
        return Math.max(far, far + (TAKE_MAX - far) * w);
    }

    /** Distance (blocks) within which an already-chosen caregiver remains this young's anchor. */
    public static double keepRange(double maturity, double far) {
        double take = takeRange(maturity, far);
        double w = ramp(maturity);
        return Math.max(far + 1.0, take + (KEEP_MAX - TAKE_MAX) * w);
    }

    /**
     * Maximum distance (blocks) a young will trail behind a caregiver on foot during ordinary {@code follow_parent}.
     * At birth this stays below the follow radius so newborns stay near their anchor instead of chasing adults across
     * the field; it rises steadily with maturity to {@link #TAKE_MAX}. Temperament and body condition move how soon it
     * gets there, not whether: a grown young of any temper follows from as far as its parent can be found.
     */
    public static double trailReach(double maturity, double far, double curious, double timid, double attached,
                                    double energy, double healthRatio, boolean crawler) {
        double w = ramp(maturity);
        double floor = Math.min(far * 0.5, 1.2);
        double pace = Math.clamp(temperShift(curious, timid, attached), 0.7, 1.3) * bodyFactor(energy, healthRatio, crawler);
        return floor + (TAKE_MAX - floor) * Math.pow(w, 1.0 / Math.max(0.3, pace));
    }
}
