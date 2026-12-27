package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.intent.Tier;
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
        return assess(observed, age, distanceSq, current, vacant, grace, retention, convoy, intentional, edgeCall, false);
    }

    static Assessment assess(Observation observed, long age, double distanceSq, boolean current, boolean vacant,
                             int grace, long retention, boolean convoy, boolean intentional, boolean edgeCall,
                             boolean leftInDanger) {
        boolean contact = current && observed.mode() == Mode.CONTACT;
        boolean glass = current && observed.mode() == Mode.GLASS;
        boolean visual = observed.mode() != Mode.HEARD;
        // An empty place says that it is not on that spot. That it is lost it says only of one that could not have walked off: of any
        // other the sighting just grows old.
        boolean gone = vacant && !observed.couldWalkOff();
        boolean lately = visual && !gone && age <= grace, known = !gone && age < retention;
        boolean recent = lately && !vacant, trusted = known && !vacant;
        boolean side = contact || distanceSq <= observed.side() * observed.side() && (current || recent);
        boolean company = contact || (current || edgeCall) && distanceSq <= 64 || intentional || convoy
                || known && (observed.attended() || observed.landing() != null || !leftInDanger && observed.lying())
                // A child she saw in its own home stays there until she sees it elsewhere: the nest's own walls hiding it from her
                // (past the retention time, or when she looks at the spot it has since moved off inside the nest) are no news.
                || observed.home()
                // One she left lying is where she left it: no time makes it lost, only a cry (heard) or danger during the parting.
                // Once she found the place empty, one that hopped on from there is ashore somewhere near for as long as she trusts the sighting.
                || !leftInDanger && !vacant && observed.lying()
                || recent && observed.riding();
        boolean remembered = lately && distanceSq <= 64;
        boolean counted = current || side || convoy || recent && age <= 12;
        return new Assessment(glass ? Sight.Line.GLASS : current ? Sight.Line.CLEAR : Sight.Line.HIDDEN,
                contact, side, company, remembered, counted, trusted, current && observed.shore());
    }

    /** Weighted desire for looking for a missing dependent (or staying calm inside the parent's own home ground). */
    public record SearchPull(boolean warrants, double desire, Tier tier, String why) {
        public static final SearchPull CALM = new SearchPull(false, 0, Tier.ORDINARY, "home_grace");
    }

    /** How long a parent inside its own home ground waits calmly for an unseen child (30..90 s, shifted by attachment and self-control). */
    public static int homeGraceTicks(int attachment, int selfControl) {
        int att = Math.clamp(attachment, 0, 100);
        int sc = Math.clamp(selfControl, 0, 100);
        return 600 + 6 * (100 - att) + 6 * sc;
    }

    /**
     * Weighs a land child search instead of a flat high score. Inside known home ground without danger, carry need or gathering,
     * the parent stays calm through {@link #homeGraceTicks}. With known danger, acute fear holds the parent back until fading
     * fear is outweighed by bond and courage; desire then grows as fear fades, capped at 70 so a child in sight under attack
     * (kin:protect/kin:witness 95) always wins.
     */
    public static SearchPull urgency(boolean needsCarry, double maturity, long outOfSightTicks, boolean dangerKnown,
                                     int attachment, int boldness, int selfControl, float fear, boolean onOwnGround,
                                     boolean visiblePickupOrReunion, boolean bedtimeOrMigration) {
        double att = Math.clamp(attachment, 0, 100) / 100.0;
        double bold = Math.clamp(boldness, 0, 100) / 100.0;
        double sc = Math.clamp(selfControl, 0, 100) / 100.0;
        double f = Math.clamp(fear, 0f, 1f);
        double mat = Math.clamp(maturity, 0, 1);
        double ageFactor = 1.0 - 0.55 * mat;
        int grace = homeGraceTicks(attachment, selfControl);
        boolean calmHome = onOwnGround && !dangerKnown && !needsCarry && !visiblePickupOrReunion && !bedtimeOrMigration;
        if (calmHome && outOfSightTicks < grace) return SearchPull.CALM;
        double elapsed = Math.clamp(outOfSightTicks / 1200.0, 0, 1);
        if (dangerKnown) {
            double resolve = 0.55 * att + 0.45 * bold - 0.85 * f;
            if (!bedtimeOrMigration && f > 0.05 && resolve < 0.0) return SearchPull.CALM;
            double desire = Math.clamp(56 + 8 * ageFactor + 4 * att + 4 * bold + 4 * elapsed - 16 * f, 36, 70);
            return new SearchPull(true, desire, f > 0.35 ? Tier.ORDINARY : Tier.URGENT, "danger");
        }
        if (calmHome) {
            double desire = Math.clamp(22 + 12 * ageFactor + 12 * elapsed + 8 * att - 4 * sc, 22, 52);
            return new SearchPull(true, desire, Tier.ORDINARY, "home_check");
        }
        double desire = Math.clamp(42 + 20 * (needsCarry ? 1 : ageFactor) + 14 * elapsed + 10 * att - 4 * sc, 36, 79);
        return new SearchPull(true, desire, Tier.ORDINARY, visiblePickupOrReunion ? "pickup" : bedtimeOrMigration ? "gather" : "search");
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
