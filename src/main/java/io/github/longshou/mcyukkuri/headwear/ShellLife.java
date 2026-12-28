package io.github.longshou.mcyukkuri.headwear;

/**
 * Pure life, break-grade, mending, sound and reaction numbers for the Shell Marisa's shell.
 * Separate from cloth headwear wear ({@link HeadwearWear}) and separate from the body's health:
 * grades 0 (whole), 1 (chipped), 2 (broken) and 3 (critical) match {@code accessory_marisa_tsumuri_broken_1..3},
 * and reaching zero shatters the shell permanently with no shards or reassembly.
 * Zero Minecraft imports so unit tests run offline.
 */
public final class ShellLife {
    /** Highest visible broken grade before shattering at zero. */
    public static final int CRITICAL = 3;
    /** Sentinel returned by {@link #grade(float, float)} when shell life reaches zero. */
    public static final int SHATTERED = -1;
    /** Adult standard shell life (scale 1, ageFactor 1): four bare-hand blows per grade. */
    public static final float BASE_ADULT_MAX = 16f;
    public static final float MIN_MAX = 6f;
    /** Calm, average-fed ticks per grade (~0.75 game day); well-fed speeds it up, starving pauses it. */
    public static final float GRADE_MEND_TICKS = 18000f;
    /** Fraction boundaries between grades 0/1/2/3. */
    public static final float GRADE_1_AT = 0.75f, GRADE_2_AT = 0.50f, GRADE_3_AT = 0.25f;
    /** Particle palette matching {@code components/marisa-tsumuri/broken.py} (SKIN, CHALK, NACRE). */
    public static final int COLOR_SKIN = 0x808C64;
    public static final int COLOR_CHALK = 0xECE5CE;
    public static final int COLOR_NACRE = 0xCEBEAC;
    public static final int[] CHIP_COLORS = { COLOR_SKIN, COLOR_CHALK, COLOR_NACRE };

    public record HitResult(float life, int beforeGrade, int afterGrade, boolean shattered) {}
    public record MendResult(float life, float progress, int beforeGrade, int afterGrade, boolean mended) {}
    public enum BlowKind { PROJECTILE, EXPLOSION, MELEE, IMPACT, CONTACT, OTHER }
    public enum RayOrigin { PROJECTILE, SOURCE_POSITION, ATTACKER_EYE, FALLBACK }
    public enum SanctionStep { SHELL_PUSH, BODY_BITE, FALLBACK_PUSH }

    private ShellLife() {}

    /** Hit cooldown window (ticks) on the shell so every-tick hazards cannot shred it in under a second. */
    public static final long HIT_COOLDOWN_TICKS = 10L;

    /** Whether a blow candidate should be ray-tested against the worn shell instead of going straight to the body. */
    public static boolean shellTakesBlow(boolean hasShell, boolean waterborne, boolean bodyStrike, boolean directional) {
        return hasShell && !waterborne && !bodyStrike && directional;
    }

    /** Whether the shell hit window has elapsed since {@code lastHitTick}. */
    public static boolean hitReady(long lastHitTick, long now) {
        return now < lastHitTick || now - lastHitTick >= HIT_COOLDOWN_TICKS;
    }

    /**
     * Boolean return for vanilla {@code Entity#hurt}: arrows caught by the shell return {@code false} so vanilla
     * restores fire ticks, skips tipped-arrow/enchantment post effects, and deflects the arrow off the shell.
     */
    public static boolean hurtReturnForVanilla(boolean accepted, boolean onShell, boolean isArrow) {
        if (onShell && isArrow) return false;
        return accepted;
    }

    /** Only directional physical blows can meet the shell; directionless contact hazards (cactus, bush, stalagmite) hurt the body. */
    public static boolean isDirectionalBlow(BlowKind kind) {
        return kind == BlowKind.PROJECTILE || kind == BlowKind.EXPLOSION
                || kind == BlowKind.MELEE || kind == BlowKind.IMPACT;
    }

    /** Choose the origin of a wound/shell ray so explosions radiate from the blast center even with a living causer. */
    public static RayOrigin pickRayOrigin(boolean projectile, boolean explosion, boolean hasSourcePos, boolean hasLivingAttacker) {
        if (projectile) return RayOrigin.PROJECTILE;
        if (explosion && hasSourcePos) return RayOrigin.SOURCE_POSITION;
        if (hasLivingAttacker) return RayOrigin.ATTACKER_EYE;
        return RayOrigin.FALLBACK;
    }

    /** Whether a struck-beat visual should mark a wound (never when caught by the shell or from a forehead flick). */
    public static boolean marksWound(boolean onShell, float loss, boolean flick) {
        return !onShell && loss > 0f && !flick;
    }

    /** Retraction hold ticks in ThreatReaction: preserve character-shifted shell knock duration when struck on the shell. */
    public static int shellStruckHold(boolean knockedThisTick, int knockTicks, int defaultTicks, int currentPanic) {
        int hold = knockedThisTick ? Math.max(1, knockTicks) : defaultTicks;
        return Math.max(currentPanic, hold);
    }

    /** Map a sanction bite outcome to a single non-doubled step so shell hits record damage and frighten without biting twice. */
    public static SanctionStep sanctionStep(boolean accepted, boolean onShell, float healthLoss) {
        if (onShell) return SanctionStep.SHELL_PUSH;
        if (accepted && healthLoss > 0f) return SanctionStep.BODY_BITE;
        return SanctionStep.FALLBACK_PUSH;
    }

    /** A friendly sumo tap only turns into a quarrel when the loser's body actually lost health. */
    public static boolean sumoTriggersQuarrel(boolean accepted, boolean onShell, float healthLoss) {
        return accepted && !onShell && healthLoss > 0f;
    }

    /** Maximum shell life from growth scale (relative to adult) and age factor (0 baby, 0.5 juvenile, 1 adult). */
    public static float maxLife(float growthScale, float ageFactor) {
        float scale = Math.clamp(Float.isFinite(growthScale) ? growthScale : 1f, 0.25f, 2.0f);
        float age = Math.clamp(Float.isFinite(ageFactor) ? ageFactor : 1f, 0f, 1f);
        float raw = BASE_ADULT_MAX * (0.45f + 0.55f * scale) * (0.70f + 0.30f * age);
        return Math.max(MIN_MAX, Math.round(raw));
    }

    /** Break grade from remaining life: 0 whole, 1 chipped, 2 broken, 3 critical, or {@link #SHATTERED} at zero. */
    public static int grade(float life, float maxLife) {
        if (!Float.isFinite(life) || life <= 0f) return SHATTERED;
        float max = Math.max(MIN_MAX, Float.isFinite(maxLife) ? maxLife : BASE_ADULT_MAX);
        float ratio = Math.clamp(life / max, 0f, 1f);
        if (ratio > GRADE_1_AT) return 0;
        if (ratio > GRADE_2_AT) return 1;
        if (ratio > GRADE_3_AT) return 2;
        return CRITICAL;
    }

    /** Representative life at the top of a visible grade (0..{@link #CRITICAL}); anything else yields 0. */
    public static float lifeForGrade(int grade, float maxLife) {
        float max = Math.max(MIN_MAX, Float.isFinite(maxLife) ? maxLife : BASE_ADULT_MAX);
        return switch (grade) {
            case 0 -> max;
            case 1 -> max * GRADE_1_AT;
            case 2 -> max * GRADE_2_AT;
            case CRITICAL -> max * GRADE_3_AT;
            default -> 0f;
        };
    }

    /** Preserve remaining fraction when a shell moves between bodies of different size/age or its wearer grows. */
    public static float rescale(float life, float oldMax, float newMax) {
        float target = Math.max(MIN_MAX, Float.isFinite(newMax) ? newMax : BASE_ADULT_MAX);
        if (!Float.isFinite(oldMax) || oldMax <= 0f) return target;
        if (!Float.isFinite(life) || life <= 0f) return 0f;
        return Math.clamp(life / oldMax, 0f, 1f) * target;
    }

    /** Apply a blow of {@code amount} to shell life. Non-positive or non-finite blows leave it untouched. */
    public static HitResult hit(float life, float maxLife, float amount) {
        float max = Math.max(MIN_MAX, Float.isFinite(maxLife) ? maxLife : BASE_ADULT_MAX);
        float before = Math.clamp(Float.isFinite(life) ? life : max, 0f, max);
        int beforeGrade = Math.max(0, grade(before, max));
        if (!Float.isFinite(amount) || amount <= 0f) return new HitResult(before, beforeGrade, beforeGrade, false);
        float after = Math.max(0f, before - amount);
        int afterGrade = grade(after, max);
        return new HitResult(after, beforeGrade, afterGrade, afterGrade == SHATTERED);
    }

    /** Life at the top of the next healthier grade (3 -> 2 -> 1 -> 0). */
    public static float stepUpLife(float life, float maxLife) {
        float max = Math.max(MIN_MAX, Float.isFinite(maxLife) ? maxLife : BASE_ADULT_MAX);
        int current = grade(life, max);
        if (current <= 0) return max;
        return lifeForGrade(current - 1, max);
    }

    /** Per-tick mending rate: 0 when starving or mind-broken, faster when well fed and calm. */
    public static float mendRate(float nutrition, int feeling, boolean nonYukkuri) {
        if (nonYukkuri || !Float.isFinite(nutrition) || nutrition < 20f) return 0f;
        float fed = 0.4f + 1.4f * Math.clamp((nutrition - 20f) / 80f, 0f, 1f);
        float mood = feeling >= 2 ? 1.0f : feeling == 1 ? 0.6f : 0.25f;
        return fed * mood;
    }

    /** Advance worn shell self-mending by one tick; steps up cleanly grade by grade (3 -> 2 -> 1 -> 0). */
    public static MendResult tickMend(float life, float maxLife, float progress, float rate) {
        float max = Math.max(MIN_MAX, Float.isFinite(maxLife) ? maxLife : BASE_ADULT_MAX);
        float cur = Math.clamp(Float.isFinite(life) ? life : max, 0f, max);
        int beforeGrade = Math.max(0, grade(cur, max));
        if (cur >= max || !Float.isFinite(rate) || rate <= 0f) {
            return new MendResult(cur, cur >= max ? 0f : Math.max(0f, progress), beforeGrade, beforeGrade, false);
        }
        float next = Math.max(0f, progress) + rate;
        if (next < GRADE_MEND_TICKS) return new MendResult(cur, next, beforeGrade, beforeGrade, false);
        float healed = stepUpLife(cur, max);
        int afterGrade = Math.max(0, grade(healed, max));
        return new MendResult(healed, 0f, beforeGrade, afterGrade, true);
    }

    /** Shell damage dealt by a deliberate shove/knockback impulse. */
    public static float shoveDamage(double strength) {
        if (!Double.isFinite(strength) || strength <= 0) return 0f;
        return (float) Math.clamp(strength * 2.0, 0.5, 2.5);
    }

    /** Hollow chalky knock volume, louder with harder blows. */
    public static float hitVolume(float amount) {
        return Math.clamp(0.45f + Math.max(0f, amount) * 0.14f, 0.45f, 1.6f);
    }

    /** Knock pitch: slightly deeper for bigger shells and heavier blows, plus a small random jitter (0..1). */
    public static float hitPitch(float amount, float scale, float unitRand) {
        float base = 1.18f - 0.18f * Math.clamp(scale, 0.3f, 1.5f) - 0.04f * Math.min(4f, Math.max(0f, amount));
        return Math.clamp(base + (Math.clamp(unitRand, 0f, 1f) - 0.5f) * 0.12f, 0.7f, 1.4f);
    }

    /** Number of flying chips for a shell hit. */
    public static int chipCount(float amount) {
        return Math.clamp(Math.round(4f + Math.max(0f, amount) * 2.5f), 4, 20);
    }

    /** Number of flying chips when the shell shatters completely. */
    public static int shatterCount(float scale) {
        return Math.clamp(Math.round(28f * Math.clamp(scale, 0.4f, 1.5f)), 14, 42);
    }

    /**
     * Fright/retraction ticks caused by a blow landing on the shell (body unhurt):
     * timid, low-control owners stay tucked in longer, harder blows and cracked shells lengthen the hide.
     */
    public static int retractTicks(float boldness, float selfControl, float amount, int grade) {
        float timid = 100f - Math.clamp(boldness, 0f, 100f);
        float loose = 100f - Math.clamp(selfControl, 0f, 100f);
        float raw = 65f + timid * 0.75f + loose * 0.35f + Math.min(4f, Math.max(0f, amount)) * 8f + Math.max(0, grade) * 14f;
        return Math.clamp(Math.round(raw), 60, 220);
    }

    /** Visible shell shudder/tremble ticks when struck, scaled by character and blow force. */
    public static int shakeTicks(float boldness, float selfControl, float amount) {
        float timid = 100f - Math.clamp(boldness, 0f, 100f);
        float loose = 100f - Math.clamp(selfControl, 0f, 100f);
        return Math.clamp(Math.round(10f + timid * 0.14f + loose * 0.06f + Math.min(4f, Math.max(0f, amount)) * 2f), 8, 34);
    }
}
