package io.github.longshou.mcyukkuri.event;

/** The keeper's choice at a home-territory offence, as plain numbers so the table can be pinned by a test. */
public final class TerritoryResponse {
    /** What the keeper does once it has looked at the offender. */
    public enum Response {
        /** Back away from the offender (a pile keeper never walks toward the heap or the thief to hide). */
        YIELD,
        /** One mild complaint and nothing more: a familiar friend took food. */
        COMPLAIN,
        /** Warn, puff and drive a yukkuri off. */
        CHASE,
        /** Warn, puff and bump a person who is not the keeper's owner. */
        RAM
    }

    /** Courage floors: a person needs more nerve to be warned off than a peer does. */
    static final double PERSON_NERVE = .30, PEER_NERVE = .25, PEER_MARGIN = .10;

    public static final double STAND_ENTER = 0.05;
    public static final double STAND_STAY = -0.08;
    public static final double STAND_REENTER = 0.18;
    public static final double STAND_DISTANCE_SHIFT = 2.5;

    public record HomeStand(boolean atHome, boolean adult, boolean frail, boolean carryingYoung,
                            int boldness, int attachment, boolean kinBehind,
                            double ownStrength, double enemyStrength,
                            float harmIntensity, long sinceHarmTicks, double distance, int fear) {}

    /** Prior stand/flee choice for one actor so small steps around the threshold do not flip every tick. */
    public record StandState(boolean standing, double distance, boolean kinBehind, int blows) {}

    private TerritoryResponse() {}

    private static boolean eligibleForStand(HomeStand in) {
        return in.atHome() && in.adult() && !in.frail() && !in.carryingYoung() && in.ownStrength() > 0.35;
    }

    /** Shared continuous weighing for standing ground at home against a remembered harmer versus fleeing. */
    public static double homeStandScore(HomeStand in) {
        if (!eligibleForStand(in)) return -1.0;
        double bold = Math.clamp(in.boldness(), 0, 100) / 100.0;
        double bond = in.kinBehind() ? Math.clamp(in.attachment(), 0, 100) / 100.0 : 0.0;
        double ratio = Math.clamp(in.ownStrength() / Math.max(0.25, in.enemyStrength()), 0.25, 1.5);
        double harm = Math.clamp(in.harmIntensity(), 0f, 1f);
        double recency = in.harmIntensity() <= 0f ? 0.0
                : 1.0 - Math.clamp((Math.max(0L, in.sinceHarmTicks()) - 100.0) / 2300.0, 0.0, 1.0);
        double close = 1.0 - Math.clamp((in.distance() - 2.0) / 10.0, 0.0, 1.0);
        double fear = Math.clamp(in.fear(), 0, 100) / 100.0;
        double courage = 0.58 * bold + 0.28 * bond + 0.22 * ratio;
        double threat = 0.32 * fear + 0.36 * harm + 0.22 * recency + 0.16 * close;
        return courage - threat;
    }

    public static boolean standsAtHome(HomeStand in) {
        return eligibleForStand(in) && homeStandScore(in) >= STAND_ENTER;
    }

    /** Hysteresis around {@link #STAND_ENTER}: keeps the prior choice until struck again, kin change, or distance shifts. */
    public static boolean standsAtHome(HomeStand in, StandState previous, int blows) {
        if (!eligibleForStand(in)) return false;
        double score = homeStandScore(in);
        if (previous == null) return score >= STAND_ENTER;
        boolean changed = blows > previous.blows()
                || in.kinBehind() != previous.kinBehind()
                || Math.abs(in.distance() - previous.distance()) >= STAND_DISTANCE_SHIFT;
        if (changed) return score >= STAND_ENTER;
        return previous.standing() ? score >= STAND_STAY : score >= STAND_REENTER;
    }

    /** Shared flight-hold decision used by both threat reaction and territory defence. */
    public static boolean shouldHoldFlight(boolean territoryCanStand, boolean partnerStandingWithYoung,
                                           HomeStand in, StandState previous, int blows) {
        return territoryCanStand && !partnerStandingWithYoung && standsAtHome(in, previous, blows);
    }

    /**
     * True when the keeper backs away instead of standing. {@code peerCourage} is the offender's own resolve when it is a yukkuri
     * (NaN for a person): a keeper that is clearly less bold than the offender gives way.
     */
    public static boolean yields(boolean adult, boolean frail, boolean carryingYoung, double courage, double peerCourage) {
        boolean person = Double.isNaN(peerCourage);
        return !adult || frail || carryingYoung || courage < (person ? PERSON_NERVE : PEER_NERVE)
                || !person && courage + PEER_MARGIN < peerCourage;
    }

    /** {@code pile}: the offence is a taking from an owned food pile; {@code familiar}: the offender is a friend of the keeper. */
    public static Response respond(boolean pile, boolean familiar, boolean yields, boolean person) {
        if (pile && familiar) return Response.COMPLAIN;
        if (yields) return Response.YIELD;
        return person ? Response.RAM : Response.CHASE;
    }
}
