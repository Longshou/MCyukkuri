package io.github.longshou.mcyukkuri.status;

/**
 * The threat response's hide bounds as pure numbers: how long a body remembers the one that just hurt it, and when a hide can
 * let go. A peer that struck once and went back to its business is a wary beat, not a three-minute cower; only a predator or a
 * peer still coming at the body keeps it down, and even a body that cannot flee must get up again.
 */
final class ThreatHide {
    /** A peer's blow is remembered for 15 s; a predator's for 30 s. Both are refreshed by real hits or pursuit, never by idling. */
    static final int ATTACKED_PEER = 300, ATTACKED_THREAT = 600;
    /** A peer scuffle that is over gets this wary beat in cover. */
    static final int PEER_WARY = 180;
    /** A hit this recent means the peer is still coming. */
    static final int FRESH_HIT = 200;
    /** A body that cannot flee (a fenced pen, a yard) gets up after this long once the hits have stopped. */
    static final int CORNERED_CAP = 300;
    /** An urgent need gets a cornered body up sooner: cowering on would starve it. */
    static final int URGENT_RELEASE = 200;
    /** Covers the rest of the attack memory, so the same blow is not answered twice. */
    static final int PEER_COOLDOWN = 200;
    /** The old hide timeout's own wait, kept for a released cornered hide. */
    static final int CORNERED_COOLDOWN = 600;

    enum Release { NONE, PEER_SCUFFLE, URGENT, CORNERED_CAP }

    /** Whether a peer punishment handoff may still pick a response face/emotion instead of leaving an existing decision intact. */
    static boolean shouldOverwritePeer(boolean nonYukkuri, boolean defenseActive, boolean panicking) {
        return !nonYukkuri && !defenseActive && !panicking;
    }

    /** Whether a predator body can menace prey (keeps sleeping adults visible so prey still steer clear). */
    static boolean menacingBody(boolean alive, boolean passenger, boolean inert, boolean adult, boolean nestling) {
        return alive && !passenger && !inert && adult && !nestling;
    }

    private ThreatHide() {}

    static int attackedMemory(boolean threat) { return threat ? ATTACKED_THREAT : ATTACKED_PEER; }

    /**
     * When the hide stage may end: an ended peer scuffle after its wary beat, or a cornered body on an urgent need or after the
     * cap with no fresh hit. {@code sinceHit} is the ticks since this body was last hurt by its danger (a huge number when never).
     */
    static Release release(int ticks, boolean peerScuffle, boolean cornered, boolean urgent, long sinceHit) {
        if (peerScuffle && ticks >= PEER_WARY) return Release.PEER_SCUFFLE;
        if (!cornered) return Release.NONE;
        if (urgent && ticks >= URGENT_RELEASE) return Release.URGENT;
        if (ticks >= CORNERED_CAP && sinceHit >= FRESH_HIT) return Release.CORNERED_CAP;
        return Release.NONE;
    }
}
