package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.perception.CompanionMath.Mode;
import io.github.longshou.mcyukkuri.perception.CompanionMath.Observation;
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

    /** Distinct questions about the same point. A heard source can direct a search without proving safety. */
    public record Assessment(Sight.Line sight, boolean contact, boolean near, boolean company, boolean remembered,
                             boolean counted, boolean protectedNear, boolean ashore) {
        public boolean visible() { return sight != Sight.Line.HIDDEN; }
        boolean settled() { return sight == Sight.Line.GLASS || company || remembered; }
        Admission admit(boolean watch, DoubleSupplier urgency, BooleanSupplier reachable) {
            return admission(sight, watch, company, remembered, urgency, reachable);
        }
    }

    static Assessment assess(Observation observed, long age, double distanceSq, boolean current, boolean vacant,
                             int grace, long retention, boolean convoy, boolean intentional, boolean edgeCall) {
        boolean contact = current && observed.mode() == Mode.CONTACT;
        boolean glass = current && observed.mode() == Mode.GLASS;
        boolean visual = observed.mode() != Mode.HEARD;
        boolean recent = visual && !vacant && age <= grace;
        boolean trusted = !vacant && age < retention;
        boolean side = contact || distanceSq <= observed.side() * observed.side() && (current || recent);
        boolean company = contact || (current || edgeCall) && distanceSq <= 64 || intentional || convoy
                || trusted && (observed.attended() || observed.landing() != null)
                // A child she saw in its own home stays there until she sees it elsewhere: the nest's own walls hiding it from her
                // (past the retention time, or when she looks at the spot it has since moved off inside the nest) are no news.
                || observed.home()
                // One she left lying is where she left it: no time makes it lost, only a cry (heard) or the empty place (vacant).
                || !vacant && observed.lying()
                || recent && observed.riding();
        boolean remembered = recent && distanceSq <= 64;
        boolean counted = current || side || convoy || recent && age <= 12;
        return new Assessment(glass ? Sight.Line.GLASS : current ? Sight.Line.CLEAR : Sight.Line.HIDDEN,
                contact, side, company, remembered, counted, trusted, current && observed.shore());
    }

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
