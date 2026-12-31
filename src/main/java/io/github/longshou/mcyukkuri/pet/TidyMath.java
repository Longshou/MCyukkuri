package io.github.longshou.mcyukkuri.pet;

/**
 * The numbers behind tidying up for the owner (docs/features/pets-and-shop.md): how many boxes a pet keeps in mind, how surely it finds the
 * right one, how much it takes at once and how often it feels like it. Every value is an interval moved by the pet's own stats. Pure.
 */
public final class TidyMath {
    /** A thing has lain about for this long before a pet takes it for forgotten: what someone has just put down or thrown is still theirs. */
    public static final int FORGOTTEN = 400;
    /** How far round its nest, or round a box it was shown, a pet minds the floor (the yard of the house rules). */
    public static final double YARD = 8;

    private TidyMath() {}

    /** How many boxes a pet keeps in mind: one for the dullest, five for the brightest; a new one pushes out the one shown longest ago. */
    public static int boxes(int intelligence) { return 1 + Math.clamp(intelligence, 0, 100) / 25; }

    /** The chance that a pet looks for the box a thing belongs in, instead of using the nearest one. */
    public static double sorts(int intelligence, int grade) {
        return Math.clamp((intelligence - 15) / 50.0, 0, 1) * (.4 + .2 * Math.clamp(grade, 0, 3));
    }

    /** How well a thing goes with one that lies in a box already: the same thing before all, else by the kinds they share. */
    public static int kinship(boolean same, int sharedKinds) { return same ? Integer.MAX_VALUE : sharedKinds; }

    /** How many of a lying stack one mouthful takes: a quarter of a full stack, so bulky things go one by one. */
    public static int mouthful(int fullStack) { return Math.max(1, fullStack / 4); }

    /** How much a pet wants to tidy up by itself: an errand for a quiet moment, more for an obedient one that is fond of its owner. */
    public static double want(int obedience, double attached, boolean carrying) {
        return 32 + 8 * Math.clamp(obedience / 100.0, 0, 1) + 6 * Math.clamp(attached, 0, 1) + (carrying ? 18 : 0);
    }

    /** Ticks until a pet minds the floor again after a thing is dealt with: a practised, patient one goes straight on, a flighty one dawdles. */
    public static int rest(double patient, int grade, double roll) {
        return 40 + (int) ((1 - Math.clamp(patient, 0, 1)) * 400 * roll) + 100 * (3 - Math.clamp(grade, 0, 3));
    }
}
