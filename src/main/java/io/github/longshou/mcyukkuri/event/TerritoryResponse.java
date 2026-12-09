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

    private TerritoryResponse() {}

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
