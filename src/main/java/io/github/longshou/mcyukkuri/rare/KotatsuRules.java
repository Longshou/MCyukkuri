package io.github.longshou.mcyukkuri.rare;

/**
 * The weighing of a kotatsu Marisa's table and of those who want its stew, pure arithmetic over the body's own numbers.
 * Temper axes are 0..1 ({@code Temperament}), nutrition 0..100.
 */
public final class KotatsuRules {
    /** Seconds of well-fed cooking for one stew, and the nutrition it takes out of her: more than the stew gives back. */
    public static final int GROW_SECONDS = 120;
    public static final float STEW_COST = 40;
    /** Nutrition a second the heater burns per unit of felt temperature it has to make up. */
    public static final float BURN_PER_DEFICIT = .06f;
    /** A body whose table is broken feels this much colder and chills this many times faster. */
    public static final double BROKEN_CHILL = .35, BROKEN_EXPOSURE = 2;

    private KotatsuRules() {}

    /** Hungry, the heater goes out: a patient body keeps burning lower. It catches again only some way above that. */
    public static boolean fuelled(boolean was, float nutrition, double patient) {
        double out = 32 - 14 * patient;
        return was ? nutrition > out : nutrition > out + 8;
    }

    /** One second of heat: none while it is out or the body is not cold, more in greater cold. */
    public static float burn(boolean fuelled, double deficit, float demand) {
        return fuelled && deficit > 0 ? (float) (BURN_PER_DEFICIT * deficit) * demand : 0;
    }

    /** A stew starts on a well-fed table (a stingy body wants to be fuller first) and goes on while the body is still fed. */
    public static boolean cooks(boolean begun, float nutrition, double selfish) {
        return nutrition >= (begun ? 55 : 72 + 10 * selfish);
    }

    /** She eats her own stew once hungry enough; a patient one saves it longer. */
    public static boolean eatsOwn(float nutrition, double patient) {
        return nutrition < 55 - 20 * patient;
    }

    /** How hungry a body has to be before another's stew draws it; a selfish one is drawn sooner. */
    public static boolean wants(float nutrition, double selfish) {
        return nutrition < 60 + 20 * selfish;
    }

    /** It takes the stew without asking: selfishness, pushed by hunger, outweighs timidity. A fierce body does so fed. */
    public static boolean snatches(float nutrition, double selfish, double timid) {
        return selfish + Math.max(0, 40 - nutrition) / 80.0 - .5 * timid > .6;
    }

    /** Asked for it: a caring one gives, more readily to family and to a visibly hungry asker, less when hungry herself. */
    public static boolean gives(double caring, boolean family, float own, boolean askerLooksHungry) {
        return caring + (family ? .45 : 0) + (askerLooksHungry ? .15 : 0) + (own - 60) / 100.0 >= .65;
    }
}
