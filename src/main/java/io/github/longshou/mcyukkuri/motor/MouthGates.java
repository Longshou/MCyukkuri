package io.github.longshou.mcyukkuri.motor;

import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;

/**
 * Pure mouth-occupancy admission gates shared across life, social, family, interaction and aquatic code.
 * No Minecraft types: callers pass the authoritative mouth state from {@link MouthOccupancy}.
 */
public final class MouthGates {
    private MouthGates() {}

    /** Portions an adult or subadult mouth holds before cheek pouches. */
    public static final int BASE_CAPACITY = 4;
    /** Portions at which both cheeks are visibly puffed and the lips can no longer speak. */
    public static final int FULL_AT = 2;

    /** Portions the mouth holds: a house body or a frail one (weak, exhausted, starving) holds one; the others the base plus cheek pouches. */
    public static int capacity(boolean houseBody, boolean frail, int cheekExtra) {
        return houseBody || frail ? 1 : BASE_CAPACITY + cheekExtra;
    }

    /** Whether this many stashed portions are inside the cheeks (a single portion is carried between the lips instead). */
    public static boolean stashedFull(int portions) {
        return portions >= FULL_AT;
    }

    /** Whether the mouth state muffles speech: stuffed cheeks or an item gripped between the lips. Chatter is silent, other lines muffled. */
    public static boolean mufflesSpeech(boolean stashedFull, boolean gripsItem) {
        return stashedFull || gripsItem;
    }

    /** Whether a body with this thirst and mouth state needs to drink. */
    public static boolean needsDrink(boolean thirsty, boolean mouthFree) {
        return thirsty && mouthFree;
    }

    /** Whether a body with this mouth state may drink (waterer or open water) or street-rinse. */
    public static boolean allowsDrink(boolean mouthFree) {
        return mouthFree;
    }

    /**
     * Whether the current mouth cargo allows planning or starting a new meal at {@code nutrition}.
     * Only an empty mouth, droppable work purposes ({@code CARE}, {@code DUTY}, {@code SWADDLE}), or
     * urgent-yielding field cargo ({@code HABITAT}, {@code FORAGE}) or stash ({@code STASH}) admit a new meal; every other purpose refuses.
     */
    public static boolean cargoAllowsMeal(Purpose purpose, float nutrition) {
        return purpose == null
                || purpose == Purpose.CARE || purpose == Purpose.DUTY || purpose == Purpose.SWADDLE
                || purpose.yieldsToMeal(nutrition);
    }

    /** Whether a body with this mouth state may join or continue daily leisure (sing, nuzzle, dance, exercise). */
    public static boolean allowsDailyLife(boolean mouthFree) {
        return mouthFree;
    }

    /**
     * Wound-comfort mouth gate: only the licker needs a free mouth. A hurt body whose own mouth is full may still be licked,
     * because the victim is never gated on its mouth state.
     */
    public static boolean allowsLick(boolean mouthFree) {
        return mouthFree;
    }

    /** Whether a parent with this mouth state is available to perform the assisted first-toilet lick. */
    public static boolean allowsFirstToiletParent(boolean mouthFree) {
        return mouthFree;
    }

    /** Whether a body with this mouth state may talk to or nuzzle a keepsake doll. */
    public static boolean allowsKeepsakeComfort(boolean mouthFree) {
        return mouthFree;
    }

    /** Whether a care-wheel face falls back to {@code closed_smile} because the mouth holds an item, bite, kit or young. */
    public static boolean wheelMouthOccupied(Purpose purpose, boolean kitInMouth,
            boolean hasMouthItem, boolean hasMouthBodyFood, boolean hasCarriedItem, boolean mouthCarrying) {
        return purpose != null || kitInMouth || hasMouthItem || hasMouthBodyFood || hasCarriedItem || mouthCarrying;
    }

    /** Whether an aquatic parent aboard a hull may take a head-rider feed portion from the larder into her mouth. */
    public static boolean allowsAshoreHeadFeed(boolean mouthFree) {
        return mouthFree;
    }
}
