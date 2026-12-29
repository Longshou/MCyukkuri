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
    /** Minimum urine fullness a parent's licking care (or a voluntary trip) can relieve. */
    static final float URINE_ASSIST = 40;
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

    /** The held stool has left the body (or there is none left to hold): the body is well again. */
    public void released() { strain = 0; stuck = false; }

    /** A fresh wrap starts with nothing held over from an earlier one. */
    public void beginWrap() { strain = 0; stuck = false; }

    public void load(float savedStrain, boolean savedStuck) {
        if (!Float.isFinite(savedStrain)) { strain = 0; stuck = false; return; }
        strain = Math.clamp(savedStrain, 0, 2);
        stuck = savedStuck;
    }

    /** Single owner check for spontaneous release: waits while wrapped, dry-constipated, tended by kin, or unable to release here. */
    public static boolean mayLetGo(boolean wrapped, boolean stuck, boolean dryConstipated, boolean caregiverActive, boolean canReleaseHere) {
        return !wrapped && stuck && !dryConstipated && !caregiverActive && canReleaseHere;
    }

    /** Whether a parent licking an unwrapped child can relieve either bowel or bladder right now. */
    public static boolean canAssist(float bowel, float urine, boolean dryConstipated) {
        return bowel >= EMPTY && !dryConstipated || urine >= URINE_ASSIST;
    }

    /** Whether rewrapping left a care reason behind (so the caregiver waits before trying again instead of looping). */
    public static boolean coolAfterRewrap(double soil, boolean wrapAsking) {
        return soil > 0 || wrapAsking;
    }

    /** The fill (0..100, stool or urine) at which a wrapped body speaks up: the loud early, the timid late. */
    public static float askAt(Temperament traits) {
        return (float) (40 + 30 * traits.timid() + 15 * (1 - Math.clamp(NeedWarnings.insistence(traits), 0, 1)));
    }

    /** Ticks between two calls: the insistent call again and again, the shy seldom; faster once constipated. */
    public static int askEvery(Temperament traits) { return askEvery(traits, false); }

    public static int askEvery(Temperament traits, boolean stuck) {
        double rest = 1 - Math.clamp(NeedWarnings.insistence(traits), 0, 1);
        return stuck ? 100 + (int) Math.round(240 * rest) : 160 + (int) Math.round(440 * rest);
    }

    /** Stretches the repeat delay smoothly when calls go completely unheard, preventing infinite rapid shouting while alone. */
    public static int askEvery(Temperament traits, boolean stuck, int unanswered) {
        int base = askEvery(traits, stuck);
        int factor = 1 + Math.clamp(unanswered, 0, 6);
        return Math.min(stuck ? 2400 : 3600, base * factor);
    }

    /** Ticks from the start of a pet's TOILET request (lifetime 1200) before it may ask again: more pressing once stuck, never every second. */
    public static int petToiletRepeatDelay(Temperament traits, boolean stuck) {
        double rest = 1 - Math.clamp(NeedWarnings.insistence(traits), 0, 1);
        return 1200 + (stuck ? 240 + (int) Math.round(760 * rest) : 600 + (int) Math.round(1800 * rest));
    }

    /** Hearing scale for a wild wrapped body's plea: timid whispers quieter, loud shouts farther, stuck louder (bounded to 1). */
    public static double callVolume(Temperament traits, boolean stuck) {
        return Math.clamp(0.55 + 0.35 * Math.clamp(NeedWarnings.insistence(traits), 0, 1) + (stuck ? 0.15 : 0), 0.5, 1.0);
    }
}
