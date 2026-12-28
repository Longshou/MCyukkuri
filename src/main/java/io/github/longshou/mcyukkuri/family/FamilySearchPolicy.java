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

    /** How long an active run toward a seen child keeps its stand after a brief occlusion (60..160 ticks by intelligence). */
    public static int reunionGraceTicks(int intelligence) {
        return HeadcountMath.grace(intelligence);
    }

    /** Keep walking to the child's last visible stand while it is briefly hidden by a corner or neighbour. */
    public static boolean keepReunion(boolean hasStand, boolean vacant, boolean arrived, long sinceSeenTicks, int intelligence) {
        return hasStand && !vacant && !arrived && sinceSeenTicks <= reunionGraceTicks(intelligence);
    }

    /** Wrapped angle difference in [-180, 180] degrees (pure Java, no Minecraft dependency). */
    public static double wrapDegrees(double angle) {
        double value = angle % 360.0;
        if (value >= 180.0) value -= 360.0;
        if (value < -180.0) value += 360.0;
        return value;
    }

    /** Only start a new Face action when not already turning within tolerance toward it and no other motor action owns the body. */
    public static boolean shouldTurn(double bodyYaw, double desiredYaw, Double activeTargetYaw,
                                     boolean otherMotorActive, double arrivedDeg) {
        if (Math.abs(wrapDegrees(desiredYaw - bodyYaw)) <= arrivedDeg || otherMotorActive) return false;
        return activeTargetYaw == null || Math.abs(wrapDegrees(desiredYaw - activeTargetYaw)) > arrivedDeg;
    }

    /**
     * Bedtime gather only pulls a parent back for a child that cannot walk (lying) or has been out of view past the brief
     * sighting grace; a walking child that slipped behind her back seconds ago is not treated as lost.
     */
    public static boolean bedtimeGatherDue(boolean drowsy, boolean visible, boolean lying, boolean protectedNear,
                                           boolean remembered, boolean atHome, boolean exploring) {
        return drowsy && !visible && !atHome && !exploring && (lying || protectedNear && !remembered);
    }

    /** Weighs a bedtime child search against sleep desire so the stronger wins with hysteresis instead of ping-ponging. */
    public static boolean beatsRest(SearchPull pull, double restScore, boolean alreadyResting, double switchSlack) {
        return pull.warrants() && (pull.tier() != Tier.ORDINARY || pull.desire() > restScore + (alreadyResting ? switchSlack : 0));
    }

    /** Only a waking adult caregiver that recognizes the child wakes when she hears its LOST_CRY (once per cry). */
    public static boolean wakesForChildCry(boolean adult, boolean caresFor, boolean recognizes, boolean wakeable) {
        return adult && caresFor && recognizes && wakeable;
    }

    /** True when a heard LOST_CRY is still fresh and no newer sighting replaced it ({@code cry == lastTick} right when heard). */
    public static boolean freshCry(long cry, long lastTick, long now) {
        return cry >= 0 && cry >= lastTick && now - cry < 900;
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
