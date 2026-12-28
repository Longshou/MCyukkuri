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
    /** Starving or parched cornered bodies get up sooner still. */
    static final int URGENT_MIN_RELEASE = 100;
    /** Danger approaching this much closer cancels a released cornered cooldown. */
    static final double RE_ENGAGE_APPROACH = 2.0;
    static final double RE_ENGAGE_CLOSE = 3.5;
    /** Covers the rest of the attack memory, so the same blow is not answered twice. */
    static final int PEER_COOLDOWN = 200;
    /** Open-rain wetness where hiding yields to seeking cover once the danger is safely clear or no longer hitting. */
    static final float RAIN_SOAK_WET = 50f, RAIN_SEVERE_WET = 75f;
    static final int RAIN_HIDE_WAIT = 60, RAIN_SEVERE_WAIT = 20;
    /** Safe clearance past re-engage bounds (matches the 12..16 flee/hide band for non-peers, 3..6 for peers). */
    static final double RAIN_NON_PEER_SAFE_DIST = 16.0, RAIN_PEER_GAP = 3.0;
    /** Short exit cooldown when there is no tracked source so new dangers are never ignored for 30 s. */
    static final int SHORT_COOLDOWN = 20;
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
        return release(ticks, peerScuffle, cornered, urgent, 0f, sinceHit);
    }

    static float needPressure(float nutrition, float dryness, float thirstThreshold) {
        float hunger = (float) Math.clamp((35.0 - nutrition) / 35.0, 0.0, 1.0);
        float thirstStart = thirstThreshold * 0.5f;
        float thirstSpan = Math.max(1f, 100f - thirstStart);
        float thirst = thirstThreshold <= 0f ? 0f : (float) Math.clamp((dryness - thirstStart) / thirstSpan, 0.0, 1.0);
        return Math.max(hunger, thirst);
    }

    static boolean staysReleased(long elapsedTicks, long maxCooldown, double currentDist, double releasedDist, boolean freshHit) {
        if (freshHit || elapsedTicks >= maxCooldown) return false;
        if (Double.isFinite(releasedDist) && Double.isFinite(currentDist)) {
            if (currentDist <= releasedDist - RE_ENGAGE_APPROACH) return false;
            if (currentDist <= RE_ENGAGE_CLOSE && currentDist <= releasedDist - 1.0) return false;
        }
        return true;
    }

    static Release release(int ticks, boolean peerScuffle, boolean cornered, boolean urgent, float needPressure, long sinceHit) {
        if (peerScuffle && ticks >= PEER_WARY) return Release.PEER_SCUFFLE;
        if (!cornered) return Release.NONE;
        float p = Math.clamp(needPressure, 0f, 1f);
        int urgentWait = Math.round(URGENT_RELEASE - (URGENT_RELEASE - URGENT_MIN_RELEASE) * p);
        if (urgent && ticks >= urgentWait) return Release.URGENT;
        int capWait = Math.round(CORNERED_CAP - (CORNERED_CAP - 140) * p);
        if (ticks >= capWait && sinceHit >= FRESH_HIT) return Release.CORNERED_CAP;
        return Release.NONE;
    }

    /** True when the danger is still close enough that open-rain hiding must not release (prevents edge flip). */
    static boolean closeForRain(boolean peer, boolean perceived, double dist, double peerClose, boolean pursuing) {
        if (peer) return pursuing || perceived && dist <= peerClose + RAIN_PEER_GAP;
        return perceived && dist <= RAIN_NON_PEER_SAFE_DIST;
    }

    /** True when a body hiding in open rain should get up to seek a roof rather than soak to death. */
    static boolean releaseForRain(int ticks, float wetness, boolean rainExposed, boolean closeOrPursuing, long sinceHit) {
        if (!rainExposed || closeOrPursuing || sinceHit < FRESH_HIT) return false;
        return wetness >= RAIN_SEVERE_WET && ticks >= RAIN_SEVERE_WAIT
                || wetness >= RAIN_SOAK_WET && ticks >= RAIN_HIDE_WAIT;
    }

    /** Full cornered cooldown only when pinned to a real danger; null-source releases use the short exit cooldown. */
    static int releaseCooldown(boolean hasSource) {
        return hasSource ? CORNERED_COOLDOWN : SHORT_COOLDOWN;
    }

    /** Keeps a rain-released non-pursuing peer off so running toward a roof near it does not drive the body back into rain. */
    static boolean staysReleasedForRainPeer(long elapsedTicks, long maxCooldown, double currentDist, double peerClose, boolean freshHit) {
        if (freshHit || elapsedTicks >= maxCooldown) return false;
        return !(Double.isFinite(currentDist) && currentDist <= peerClose);
    }
}
