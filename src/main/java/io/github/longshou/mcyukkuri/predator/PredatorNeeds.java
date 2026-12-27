package io.github.longshou.mcyukkuri.predator;

import io.github.longshou.mcyukkuri.life.NeedDesire;

/**
 * How strongly each thing a predator could do pulls on it, on the shared 0-100 scale of the body's one chooser. Hunger is {@code 100 -
 * nutrition} (the scale {@link FoundingFrame} already uses for nest-building pressure), so a hungry hunter and a homeless founder compare
 * by the same numbers. Duties that already own the body (a fallen young, a held prey, an intruder) outrank every want.
 */
final class PredatorNeeds {
    /** The duties of a parent, strongest first: warning a trespasser, going to a fallen young, lifting or guarding it, searching for a missed one. */
    static final double TERRITORY = 85, VISIT = 75, CARE = 70, YOUNG_SEARCH = 65, BROOD = 80, DELIVER = 90, FOLLOW_THROUGH = 50;
    /** A nestling's own errands: back to the aerie after a fall, and its wing practice. */
    static final double FLEDGLING_HOME = 90, PRACTICE = 60;
    /** Fetching a kill for the young is work for them, not for the body's own hunger. */
    static final double PROVISION = 70;
    /** Tidying the nest floor, and idle walks, are always weaker than a real need. */
    static final double NEST_CHORE = 45, SURVEY = 40, LEAVE_SEARCH = 25, PERCH = 20, PATROL = 18, PROWL = 15;

    private PredatorNeeds() {}

    static double hunger(double nutrition) { return clamp(100 - nutrition); }

    /** A flight to look for new hunting ground: the hunger behind it, always weaker than prey or a carcass actually in sight. */
    static double ranging(double nutrition) { return clamp(hunger(nutrition) - 20); }

    /** Remains already at hand are a meal that costs no chase, so they weigh a little more than the same hunger; a starving body weighs them most. */
    static double carrion(double nutrition, boolean starving) { return clamp(hunger(nutrition) + (starving ? 25 : 15)); }

    /** Live prey close by comes before carrion unless the body is too starved to chase; far prey is the fallback. */
    static double nearPrey(double nutrition) { return clamp(hunger(nutrition) + 10); }
    static double farPrey(double nutrition) { return hunger(nutrition); }

    /** Energy under which a hunter is tired: it hunts no more by choice and wants its nest. */
    static final double TIRED = 35;

    /** The pull of a home or roost, 0 when nothing draws her there: an order is absolute, night or rain and tiredness each add to it, and away
     *  from her range she is drawn back by {@code stray}. {@code arrival} is the energy she would come home with, so from afar she leaves sooner.
     *  Where she cannot sleep for the cold or heat and home {@code comforts} her, it is worth more than any other shelter from it. */
    static double homePull(boolean ordered, boolean dark, boolean comforts, double arrival, double stray) {
        if (ordered) return 100;
        double tired = 2 * Math.max(0, TIRED - arrival);
        double shelter = comforts ? NeedDesire.warmth(true) + 5 : 0;
        return clamp(Math.max(Math.max(stray, shelter), dark || tired > 0 ? 40 + (dark ? 30 : 0) + tired : 0));
    }

    /** A perch and a patrol are the two idle flights of a calm body: the one it did not just do is the slightly stronger. */
    static double perch(boolean justPatrolled) { return PERCH + (justPatrolled ? 10 : 0); }
    static double patrol(boolean justPerched) { return PATROL + (justPerched ? 10 : 0); }

    private static double clamp(double v) { return Math.max(0, Math.min(100, v)); }
}
