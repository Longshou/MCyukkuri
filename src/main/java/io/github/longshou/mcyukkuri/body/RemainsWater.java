package io.github.longshou.mcyukkuri.body;

import net.minecraft.nbt.CompoundTag;

/**
 * Remains left in water soften, dissolve and then break up into the water (user ruling 2026-12-26: about two minutes in water
 * until gone, only what was worn on the head stays). The clock counts only ticks the remains actually spend in water; carried,
 * buried or dry remains keep it, and a stage never reverses when they dry out. Thresholds scale by body size (clamped to
 * {@link #MIN_SIZE}-{@link #MAX_SIZE}): a small body goes faster than a big one. Softened remains are still the same edible
 * body; dissolving remains have lost their filling to the water (no food, no centre filling) and no longer float; once gone,
 * the filling breaks up in particles and only worn headwear (plus anything carried) stays.
 */
public final class RemainsWater {
    public static final int DRY = 0, SOFTENED = 1, DISSOLVING = 2, GONE = 3;
    public static final String SOAK = "Soak", STAGE = "WaterStage";
    /** At size 1: softened after 30 s, dissolving after 80 s, gone after 120 s (20 ticks/s). */
    public static final long SOFTENED_TICKS = 600, DISSOLVING_TICKS = 1600, GONE_TICKS = 2400;
    public static final float MIN_SIZE = .5f, MAX_SIZE = 1.5f;
    private RemainsWater() {}

    public static float sizeFactor(float sourceScale) {
        return Float.isFinite(sourceScale) && sourceScale > 0 ? Math.clamp(sourceScale, MIN_SIZE, MAX_SIZE) : 1f;
    }
    public static long threshold(long baseTicks, float sourceScale) {
        return Math.max(1L, Math.round(baseTicks * sizeFactor(sourceScale)));
    }
    public static int stageFor(long soakTicks) { return stageFor(soakTicks, 1f); }
    public static int stageFor(long soakTicks, float sourceScale) {
        if (soakTicks >= threshold(GONE_TICKS, sourceScale)) return GONE;
        if (soakTicks >= threshold(DISSOLVING_TICKS, sourceScale)) return DISSOLVING;
        if (soakTicks >= threshold(SOFTENED_TICKS, sourceScale)) return SOFTENED;
        return DRY;
    }
    public static int stage(CompoundTag remains) { return Math.clamp(remains.getInt(STAGE), DRY, DISSOLVING); }
    public static String id(int stage) {
        return switch (stage) {
            case GONE -> "gone";
            case DISSOLVING -> "dissolving";
            case SOFTENED -> "softened";
            default -> "dry";
        };
    }
}
