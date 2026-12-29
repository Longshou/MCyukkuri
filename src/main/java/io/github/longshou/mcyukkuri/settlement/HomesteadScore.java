package io.github.longshou.mcyukkuri.settlement;

/**
 * Pure habitat-selection rules shared by world generation, home seeking and pit placement.
 * Zero Minecraft dependencies so unit tests compile directly under {@code javac_check.sh}.
 */
public final class HomesteadScore {
    /** Prevailing wind direction (blows from west toward +X east); waste pits sit downwind and away from food. */
    public static final int WIND_X = 1, WIND_Z = 0;

    public enum Roof { NONE, LEAVES, SOLID }

    public record Site(Roof roof, boolean dryFloor, int windBanks, int waterDist, boolean drinkWaterNear,
                       int foodNear, double otherFamilyDist, double travelDist) {}

    /** True when a candidate home keeps rain off and stays dry. Open sky meadow is never accepted. */
    public static boolean acceptableHome(Site site) {
        return site.dryFloor() && site.roof() != Roof.NONE;
    }

    /** Higher is better; returns {@link Double#NEGATIVE_INFINITY} for wet or open-sky meadow sites. */
    public static double score(Site site) {
        return score(site, false);
    }

    /** Same dry-roof requirement, with {@code waterEdge} favouring homes right beside water (amphibious species). */
    public static double score(Site site, boolean waterEdge) {
        if (!acceptableHome(site)) return Double.NEGATIVE_INFINITY;
        double roofScore = site.roof() == Roof.SOLID ? 40.0 : 15.0;
        double windScore = Math.min(4, Math.max(0, site.windBanks())) * 6.0;
        double waterScore = waterEdge
                ? switch (Math.max(0, site.waterDist())) {
                    case 0, 1 -> 22.0;
                    case 2 -> 16.0;
                    case 3 -> 10.0;
                    case 4 -> 4.0;
                    default -> -12.0;
                }
                : site.waterDist() <= 1 ? -15.0 : site.waterDist() == 2 ? -6.0 : 0.0;
        if (!waterEdge && site.drinkWaterNear()) waterScore += 5.0;
        double foodScore = Math.min(16.0, Math.max(0, site.foodNear()) * 2.0);
        double spacingScore = site.otherFamilyDist() < 12.0 ? -40.0 : site.otherFamilyDist() < 18.0 ? -10.0 : 8.0;
        return roofScore + windScore + waterScore + foodScore + spacingScore - 0.4 * Math.max(0.0, site.travelDist());
    }

    /** True when the waste pit lies downwind of the reference point (granary or plaza). */
    public static boolean isDownwindOf(int pitX, int pitZ, int refX, int refZ) {
        return (pitX - refX) * WIND_X + (pitZ - refZ) * WIND_Z >= 0;
    }

    /** Higher is better for a natural settlement's waste pit: hollow, low, downwind, away from homes and food. */
    public static double pitScore(int dx, int dz, int dy, int banks, double minHomeDist, double minFoodDist, double distFromCenter) {
        if (minHomeDist < 7.0 || minFoodDist < 10.0) return Double.NEGATIVE_INFINITY;
        double downwind = (dx * WIND_X + dz * WIND_Z) * 0.25;
        double foodGap = Double.isFinite(minFoodDist) ? Math.min(6.0, (minFoodDist - 10.0) * 0.5) : 0.0;
        return Math.min(banks, 3) * 2.0 - dy * 0.5 + downwind + foodGap - Math.abs(distFromCenter - 11.0) * 0.1;
    }

    private HomesteadScore() {}
}
