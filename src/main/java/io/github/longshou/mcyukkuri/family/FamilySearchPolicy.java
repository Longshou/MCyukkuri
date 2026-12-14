package io.github.longshou.mcyukkuri.family;

/** The land-search start gate: what counts as a dependant already accounted for when a parent decides to go looking. */
public final class FamilySearchPolicy {
    private FamilySearchPolicy() {}

    /**
     * A dependant in her current company is accounted for. One only remembered near her last sighting within the
     * headcount grace is accounted for for a fresh search (no search just because it stepped behind a pillar), while a
     * parent already holding a home watch replaces it with the search as soon as the child leaves her current company.
     */
    public static boolean accountedFor(boolean holdsWatch, boolean inCurrentCompany, boolean rememberedNear) {
        return inCurrentCompany || rememberedNear && !holdsWatch;
    }
}
