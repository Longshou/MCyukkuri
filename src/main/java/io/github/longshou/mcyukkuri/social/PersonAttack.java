package io.github.longshou.mcyukkuri.social;

/** One place for every yukkuri attack on a person (damage and temper-shifted cooldown). */
public final class PersonAttack {
    /** A quarter heart per landed attack on a person (0.5 health). */
    public static final float DAMAGE = 0.5f;
    /** Base interval between one attacker's strikes on a person (3 seconds). */
    public static final int BASE_COOLDOWN_TICKS = 60;

    /** Cooldown shifted a little by temper: impulsive/bold slightly sooner (~49t), patient/timid slightly later (~71t). */
    public static int cooldownTicks(Temperament t) {
        return (int) Math.round(BASE_COOLDOWN_TICKS + 12 * (t.patient() - .5) - 10 * (t.boldness() / 100.0 - .5));
    }

    private PersonAttack() {}
}
