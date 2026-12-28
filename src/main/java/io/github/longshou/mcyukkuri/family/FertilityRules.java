package io.github.longshou.mcyukkuri.family;

/** Pure sterilization and birth-way rules: stalk root ends STEM, birth opening ends belly births (LIVE or EGG). */
public final class FertilityRules {
    public enum Way { STEM, LIVE, EGG }

    public static final int CUT_STALK = 1;
    public static final int CUT_BELLY = 2;
    public static final int STIMULATED = 4;

    private FertilityRules() {}

    /** Whether a species with {@code forced} birth kind ({@code null} = ordinary) ever bears from a stalk. */
    public static boolean hasStalkWay(Way forced) {
        return forced == null || forced == Way.STEM;
    }

    /** Whether a species with {@code forced} birth kind ever bears from the belly/birth opening (live or egg). */
    public static boolean hasBellyWay(Way forced) {
        return forced == null || forced == Way.LIVE || forced == Way.EGG;
    }

    public static boolean canBear(Way way, Way forced, boolean stalkCut, boolean bellyCut,
                                  boolean deficient, boolean identityCanConceive) {
        if (deficient || !identityCanConceive || way == null) return false;
        if (forced != null) {
            if (forced != way) return false;
        } else if (way == Way.EGG) {
            return false;
        }
        return way == Way.STEM ? !stalkCut : !bellyCut;
    }

    /** True when no birth way remains open for this species (or it is congenitally infertile). */
    public static boolean sterile(Way forced, boolean stalkCut, boolean bellyCut, boolean deficient) {
        if (deficient) return true;
        boolean stalkOpen = hasStalkWay(forced) && !stalkCut;
        boolean bellyOpen = hasBellyWay(forced) && !bellyCut;
        return !stalkOpen && !bellyOpen;
    }

    /** Pick the natural birth way among the ways still open, or {@code null} when none remain. */
    public static Way pickNatural(Way forced, boolean hasAttachedStalks, boolean stalkCut, boolean bellyCut,
                                  boolean deficient, boolean drawLive) {
        if (hasAttachedStalks) return canBear(Way.STEM, forced, stalkCut, bellyCut, deficient, true) ? Way.STEM : null;
        if (forced != null) return canBear(forced, forced, stalkCut, bellyCut, deficient, true) ? forced : null;
        boolean stemOk = !deficient && !stalkCut;
        boolean liveOk = !deficient && !bellyCut;
        if (!stemOk && !liveOk) return null;
        if (stemOk && !liveOk) return Way.STEM;
        if (liveOk && !stemOk) return Way.LIVE;
        return drawLive ? Way.LIVE : Way.STEM;
    }

    /** Pick which house partner lays eggs ({@code 0}, {@code 1}), or {@code -1} when neither can. */
    public static int pickEggMother(boolean firstCan, boolean secondCan) {
        if (firstCan) return 0;
        return secondCan ? 1 : -1;
    }

    public static int pack(boolean stalkCut, boolean bellyCut, boolean stimulated) {
        return (stalkCut ? CUT_STALK : 0) | (bellyCut ? CUT_BELLY : 0) | (stimulated ? STIMULATED : 0);
    }

    /** Translation suffix for {@code notebook.mcyukkuri.fertility.*}. */
    public static String notebookKey(Way forced, boolean stalkCut, boolean bellyCut, boolean deficient) {
        if (deficient) return "deficient";
        if (forced == Way.EGG) return bellyCut ? "egg_cut" : "egg_open";
        if (forced == Way.LIVE) return bellyCut ? "live_cut" : "live_open";
        if (stalkCut && bellyCut) return "both_cut";
        if (stalkCut) return "stalk_cut";
        if (bellyCut) return "belly_cut";
        return "intact";
    }
}
