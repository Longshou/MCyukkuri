package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.social.Temperament;

/**
 * What wearing a wrap (leaf or cloth swaddle) too long does to a body (docs/features/care-and-life.md, 裹久了便秘). Pure, no Minecraft
 * types. The strain grows while the body is wrapped with something to hold in, faster the fuller it is; at 1 (about a day, shifted by
 * constitution) the stool is stuck until it can leave the unwrapped body. It never harms: it only tops out. Unwrapped, it runs back down.
 */
public final class WrapStrain {
    /** Wrapped ticks of a middling body at half fullness before it is stuck: one day. */
    static final float DAY = 24000;
    /** How many times faster the strain (and the swelling) goes back down than it built up. */
    static final float RECOVERY = 12;
    /** A bowel under this holds nothing that could get stuck (the smallest load a helper can bring out). */
    static final float EMPTY = 10;
    private float strain;
    private boolean stuck;

    public boolean stuck() { return stuck; }
    public float strain() { return strain; }
    /** The rounding-out past the point of being stuck, over about another day; it stays bounded (nothing bursts). */
    public float swelling() { return Math.clamp(strain - 1, 0, 1); }

    public void wrapped(float bowel, double constitution, int ticks) {
        if (bowel < EMPTY) return;
        strain = Math.min(2, strain + ticks * (.5f + bowel / 100) / (DAY * (float) Math.clamp(constitution, .7, 1.4)));
        if (strain >= 1) stuck = true;
    }

    public void open(int ticks) { strain = Math.max(0, strain - ticks * RECOVERY / DAY); }

    /** The held stool has left the body (or there is none left to hold). */
    public void released() { stuck = false; }

    public void load(float savedStrain, boolean savedStuck) { strain = Math.clamp(savedStrain, 0, 2); stuck = savedStuck; }

    /** The fill (0..100, stool or urine) at which a wrapped body speaks up: the loud early, the timid late. */
    public static float askAt(Temperament traits) {
        return (float) (40 + 30 * traits.timid() + 15 * (1 - Math.clamp(NeedWarnings.insistence(traits), 0, 1)));
    }

    /** Ticks between two asks: the insistent call again and again, the shy seldom. */
    public static int askEvery(Temperament traits) {
        return 160 + (int) Math.round(440 * (1 - Math.clamp(NeedWarnings.insistence(traits), 0, 1)));
    }
}
