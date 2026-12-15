package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.perception.Sight;

import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;

/** The land-search start gate: what counts as a dependant already accounted for when a parent decides to go looking. */
public final class FamilySearchPolicy {
    enum Admission {
        ACCOUNTED_FOR, MISSING, GLASS_VIGIL;

        boolean warrantsSearch() { return this != ACCOUNTED_FOR; }
        boolean startsVigil() { return this == GLASS_VIGIL; }
    }

    private FamilySearchPolicy() {}

    /**
     * A dependant in her current company is accounted for. One only remembered near her last sighting within the
     * headcount grace is accounted for for a fresh search (no search just because it stepped behind a pillar), while a
     * parent already holding a home watch replaces it with the search as soon as the child leaves her current company.
     */
    public static boolean accountedFor(boolean holdsWatch, boolean inCurrentCompany, boolean rememberedNear) {
        return inCurrentCompany || rememberedNear && !holdsWatch;
    }

    /** Only a live sight through glass can supply the child's distress and a route to check. */
    static Admission admission(Sight.Line sight, boolean holdsWatch, boolean inCurrentCompany, boolean rememberedNear,
                               DoubleSupplier urgency, BooleanSupplier reachable) {
        if (sight == Sight.Line.GLASS)
            return GlassReunionMath.due(urgency.getAsDouble()) && !reachable.getAsBoolean()
                    ? Admission.GLASS_VIGIL : Admission.ACCOUNTED_FOR;
        return accountedFor(holdsWatch, inCurrentCompany, rememberedNear) ? Admission.ACCOUNTED_FOR : Admission.MISSING;
    }
}
