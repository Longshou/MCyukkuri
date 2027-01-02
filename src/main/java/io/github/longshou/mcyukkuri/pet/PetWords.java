package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.life.NeedWarnings;
import io.github.longshou.mcyukkuri.social.OwnerFear;
import java.util.Locale;

/**
 * The words an owner reads instead of numbers, as translation keys: the wheel's line of state and the pet window say the same thing for the
 * same value. Bands only; nothing here is read by the simulation.
 */
public final class PetWords {
    private static final String KEY = "pet.mcyukkuri.word.";

    private PetWords() {}

    /** How close the pet feels to its owner, by the relation's closeness (-100..100). */
    public static String closeness(int closeness) {
        return KEY + "closeness." + (closeness <= -10 ? "distant" : closeness < 10 ? "plain" : closeness < 30 ? "close" : "attached");
    }

    /** How much it dreads its owner (0..1, {@link OwnerFear#dread}). */
    public static String dread(double dread) {
        return KEY + "fear." + (dread < OwnerFear.SHRINK_DREAD ? "none" : dread < OwnerFear.REFUGE_DREAD ? "uneasy"
                : dread < OwnerFear.PLEAD_DREAD ? "afraid" : "terrified");
    }

    public static String intelligence(int intelligence) {
        return KEY + "intelligence." + (intelligence <= 25 ? "dull" : intelligence < 45 ? "slow" : intelligence < 65 ? "plain"
                : intelligence < 85 ? "bright" : "brilliant");
    }

    public static String stress(int stress) {
        return KEY + "stress." + (stress < 30 ? "low" : stress < 60 ? "middle" : "high");
    }

    public static String neglect(int neglect) {
        return KEY + "neglect." + (neglect <= 0 ? "none" : neglect < 30 ? "some" : "marked");
    }

    public static String health(float health, float max) {
        return KEY + "health." + (health >= max ? "whole" : health >= max / 2 ? "hurt" : "grave");
    }

    /** A need by name. */
    public static String need(NeedWarnings.Need need) {
        return KEY + "need." + need.name().toLowerCase(Locale.ROOT);
    }

    /** The most pressing need with how much: a little within the first warning band, badly beyond it. */
    public static String need(NeedWarnings.Need need, double severity) {
        return need(need) + (severity < 1 ? ".slight" : ".strong");
    }
}
