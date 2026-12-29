package io.github.longshou.mcyukkuri.headwear;

/**
 * Pure impact-wear rules for worn native and junk headwear.
 * A deliberate forehead flick never wears, breaks, or knocks off headwear; real strikes, predator bites,
 * fire, explosions, crushes and falls keep their established wear rules. No Minecraft types so unit tests run offline.
 */
public final class HeadwearWear {
    /** 0 intact, 1 frayed, 2 torn. One more level shatters the accessory. */
    public static final int TORN = 2;

    /** Blow category resolved from the damage source and any active care operation. */
    public enum Blow { FLICK, STRIKE, PREDATOR, FIRE, EXPLOSION, CRUSH, FALL, OTHER }

    /** Outcome of one wear evaluation: levels applied (0 = none), log cause, and whether fire destroys permanently. */
    public record Wear(int levels, String cause, boolean burn) {
        public static final Wear NONE = new Wear(0, "", false);
    }

    private HeadwearWear() {}

    /** Whether an impact knocks loose worn junk headwear. */
    public static boolean knocksJunk(Blow blow, float amount, boolean hitTop) {
        if (amount <= 0) return false;
        return switch (blow) {
            case EXPLOSION, CRUSH -> true;
            case STRIKE, PREDATOR -> hitTop || amount >= 3;
            case FLICK, FIRE, FALL, OTHER -> false;
        };
    }

    /** Percent chance (0-100) that a blow deals wear to a worn native accessory. */
    public static int wearChance(Blow blow, float amount, boolean hitTop) {
        if (amount <= 0) return 0;
        return switch (blow) {
            case FLICK, FALL, OTHER -> 0;
            case FIRE -> 35;
            case EXPLOSION, CRUSH -> 100;
            case PREDATOR -> hitTop ? 70 : 45;
            case STRIKE -> hitTop ? 70 : amount >= 3 ? 15 : 0;
        };
    }

    /** Evaluate one blow against a uniform 0-99 {@code roll}. */
    public static Wear assess(Blow blow, float amount, boolean hitTop, int roll) {
        int chance = wearChance(blow, amount, hitTop);
        if (chance <= 0 || roll >= chance) return Wear.NONE;
        return switch (blow) {
            case FIRE -> new Wear(1, "fire", true);
            case EXPLOSION -> new Wear(amount >= 6 ? 3 : 2, "explosion", false);
            case CRUSH -> new Wear(2, "crushed", false);
            case PREDATOR -> new Wear(amount >= 5 ? 2 : 1, "bitten", false);
            case STRIKE -> new Wear(amount >= 5 ? 2 : 1, "struck", false);
            case FLICK, FALL, OTHER -> Wear.NONE;
        };
    }

    /** Resulting damage level (0..{@link #TORN}), or -1 when wear exceeds {@link #TORN} and shatters the accessory. */
    public static int nextDamage(int currentDamage, int levels) {
        if (levels <= 0) return currentDamage;
        int next = currentDamage + levels;
        return next > TORN ? -1 : next;
    }

    /** Ordinary pull to fetch a dropped headwear shard; sharply reduced while bleeding out or critically weak. */
    public static double shardDesire(double base, boolean leaking, boolean weak) {
        double drop = (leaking ? 35.0 : 0.0) + (weak ? 20.0 : 0.0);
        return Math.max(5.0, base - drop);
    }
}
