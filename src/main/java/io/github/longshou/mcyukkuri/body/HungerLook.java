package io.github.longshou.mcyukkuri.body;

/**
 * How far the hunger of a body shows in its skin, whatever face it makes: 0 plump, then the skin loses its shine and the pink
 * goes out of the cheeks and they fall in, deeper with every step ({@link SurfaceMark#hunger}). Pure.
 *
 * <p>A step sets in below its band and is left only {@link #LEAVE} above it, and every body has its own place in the band, so
 * nothing flickers at a border and two that starve together do not change together.
 */
public final class HungerLook {
    public static final int STEPS = 3;
    /** Nutrition below which a step sets in, for the one that shows it soonest and the one that holds out longest. */
    private static final float[][] SETS_IN = {{36, 28}, {21, 14}, {10, 5}};
    /** So much more than that is needed to lose the step again. */
    private static final float LEAVE = 7;
    /** Ticks from one step to the next, both ways: a meal fills the cheeks out again step by step. */
    public static final int PACE = 100;
    /** Colour of the skin per step, which loses its shine, and of the cheek slot, whose pink fades into the hollow. */
    public static final int[] SKIN_TINT = {0xF5F6FA, 0xECEEF4, 0xDEE1E8}, BLUSH_TINT = {0xF3FFFF, 0xE1FFEC, 0xC8E5D2};

    /** How narrow the body has become. */
    private static final float[] WIDTH = {1, .99f, .955f, .915f};

    private HungerLook() {}

    public static float width(int step) { return WIDTH[step]; }

    /** A colour over the tint a part has already. */
    public static int tinted(int tint, int over) {
        int mixed = 0;
        for (int shift = 16; shift >= 0; shift -= 8) mixed |= (tint >> shift & 255) * (over >> shift & 255) / 255 << shift;
        return mixed;
    }

    /** The step after {@link #PACE} ticks at this nutrition, at most one up or down. {@code own} in [0, 1]: the body's own place in the bands. */
    public static int next(int step, float nutrition, float own) {
        if (step < STEPS && nutrition < setsIn(step, own)) return step + 1;
        return step > 0 && nutrition > setsIn(step - 1, own) + LEAVE ? step - 1 : step;
    }

    /** The step of a body that comes into the world, or back into it, with this nutrition. */
    public static int of(float nutrition, float own) {
        int step = 0;
        while (step < STEPS && nutrition < setsIn(step, own)) step++;
        return step;
    }

    private static float setsIn(int step, float own) { return SETS_IN[step][0] + (SETS_IN[step][1] - SETS_IN[step][0]) * own; }
}
