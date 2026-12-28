package io.github.longshou.mcyukkuri.settlement;

/** Pure acceptance verdicts and search shift steps for {@link SiteAccess}. */
public final class SiteAccessPolicy {
    /** Pure verdict of one home's reachability facts (both body sizes). Returns null when acceptable, else the first missing link. */
    static String homeMissing(String label, boolean surveyed, int beds, int minBeds,
                              boolean bedsRoundTrip, boolean doorToPlaza, boolean foodRoundTrip) {
        if (!surveyed) return label + " fails the burrow survey";
        if (beds < minBeds) return label + " has only " + beds + " beds";
        if (!bedsRoundTrip) return label + " has a bed without a round-trip path through its door";
        if (!doorToPlaza) return label + " door cannot walk to the plaza and back";
        if (!foodRoundTrip) return label + " cannot reach outdoor food and return";
        return null;
    }

    /** Pure verdict of the shared site facilities (clearing, dwellings, store, pit). Returns null when acceptable. */
    static String siteMissing(boolean hasPlaza, String firstHomeError, boolean hasStore, boolean storeRoundTrip,
                              boolean hasPit, boolean pitRoundTrip) {
        if (!hasPlaza) return "no plaza";
        if (firstHomeError != null) return firstHomeError;
        if (hasStore && !storeRoundTrip) return "the granary cannot be reached from the plaza and back";
        if (hasPit && !pitRoundTrip) return "the waste pit cannot be reached from the plaza and back";
        return null;
    }

    /** Search shifts tried in order before giving up on a site location. */
    static int[] candidateShifts(int maxShift) {
        if (maxShift <= 0) return new int[]{0};
        return maxShift <= 8 ? new int[]{0, maxShift} : new int[]{0, 8, maxShift};
    }

    /** True only when edible ground sits under open air (no nearby solid roof and no cavern ceiling above it). */
    static boolean outdoorFood(boolean stand, boolean lowRoof, int foodY, int skyHeightY) {
        return stand && !lowRoof && foodY >= skyHeightY;
    }

    private SiteAccessPolicy() {}
}
