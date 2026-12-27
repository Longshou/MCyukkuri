package io.github.longshou.mcyukkuri.headwear;

import io.github.longshou.mcyukkuri.social.Temperament;

/** How a Marisa takes her hat back from dry ground: by the brim ({@code hat_on}), as most do most of the time, or tossed up and caught on
 *  the head ({@code hat_on_toss}), a flourish of the bold and the cheerful. Pure numbers of her own; the caller asks once, as she begins. */
final class HatToss {
    /** The share of tosses of one as bold or as merry as can be and well rested: a flourish, never a habit. */
    static final double MOST = .7;
    /** How high the hat goes over her at full size, with its own height (blocks; `throw` of the clip). */
    static final double RISE = 2.2;

    private HatToss() {}

    /** How likely she tosses it: boldness (0..100) or joy (0..1, how strong the joy is that she feels now) carries it, either is enough; a
     *  tired body leaves it. Never with a child in the hat, and the big hat of the water is not thrown at all. */
    static double chance(int boldness, double joy, double energy, boolean childAboard, boolean big) {
        if (childAboard || big) return 0;
        double bold = Temperament.ramp(boldness, 45, 95), merry = Temperament.ramp(joy, .3, .9);
        return MOST * (1 - (1 - bold) * (1 - merry)) * Temperament.ramp(energy, 20, 60);
    }

    /** The choice for one taking back, from a roll in [0, 1) made when she begins. */
    static boolean tosses(double chance, double roll) { return roll < chance; }
}
