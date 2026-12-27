package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.life.NeedDesire;
import io.github.longshou.mcyukkuri.mind.Loneliness;
import io.github.longshou.mcyukkuri.social.Temperament;

/**
 * The water as a home, as pure numbers (project design; user 12-28: she wants to be on it of her own accord, not because unease
 * drives her there). The wish to go back is the shared homeward pull of anyone beyond its nest ({@link NeedDesire#homeward}), there
 * from the first moment ashore and growing with the time away, dusk, tiredness and rain; an errand of need outweighs it where the
 * goal weighs both. Only a body that has had no way back for many days loses its mind over it, far more slowly than a child alone.
 */
final class WaterHome {
    /** What the time away, dusk, tiredness and rain add to the homeward pull at their most (the chooser's 0-100 scale). */
    private static final double TIME = 30, DUSK = 10, TIRED = 15, RAIN = 10;
    /** The time ashore (ticks) at which the wish has grown its whole time share: sooner for the more attached. */
    private static final int SETTLED_ATTACHED = 4000, SETTLED_DETACHED = 8000;

    /** How many times as long as for a child alone ({@link Loneliness}) everything about it takes. */
    private static final int SEVERAL = 4;
    /** Loaded ticks away from the water before being away presses on the mind at all. */
    static final int GRACE = SEVERAL * Loneliness.GRACE;
    /** Ticks away before a pet tells its owner that it misses the water. */
    static final int TELLS = 12000;
    /** The steady ease takes this much unease a minute off any pressure, so only what is above it is felt. */
    private static final float EASE = 1;
    /** The least felt climb a minute, for one so easy about company that a child of its temper would never have broken. */
    private static final float LEAST = .05f;

    private WaterHome() {}

    static double wish(int attachment, long ticksAway, boolean dusk, double energy, boolean rain) {
        double settle = SETTLED_DETACHED - (SETTLED_DETACHED - SETTLED_ATTACHED) * Math.clamp(attachment / 100.0, 0, 1);
        return Math.min(100, NeedDesire.homeward(attachment)
                + TIME * Math.clamp(ticksAway / settle, 0, 1)
                + (dusk ? DUSK : 0)
                + TIRED * Math.clamp((60 - energy) / 60, 0, 1)
                + (rain ? RAIN : 0));
    }

    /** Unease per minute after {@code ticksAway}: none inside the grace; one making do beside open water feels half of it. */
    static float longing(long ticksAway, Temperament temperament, boolean besideWater) {
        if (ticksAway <= GRACE) return 0;
        float climb = Math.max(LEAST, (Loneliness.ratePerMinute(temperament) - EASE) / SEVERAL);
        return EASE + (besideWater ? climb / 2 : climb);
    }
}
