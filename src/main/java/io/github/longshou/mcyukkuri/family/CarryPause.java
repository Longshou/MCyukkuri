package io.github.longshou.mcyukkuri.family;

/**
 * Pure policy for remembering why a parent just set a child down during ordinary carrying, so re-lift suppression weighs
 * the lasting reason against elapsed time and what the parent perceives at the child instead of using a permanent lock
 * or a flat cooldown. Fleeing never consults this class. No {@code net.minecraft.*} imports.
 */
public final class CarryPause {
    /** Distance (blocks) a child or parent must move from the set-down spot before a place-bound reason stops holding. */
    static final double MOVED_AWAY = 1.5;
    /** Distance (blocks) past which separation pulls the parent back toward the child (matches {@code ParentCarry.fallsBehind}). */
    static final double FAR_FROM_CARRIER = 4.0;
    /** Additional span over which a lasting reason linearly fades to zero after {@code settleUntil}. */
    static final int FADE_TICKS = 400;
    /** Distance (blocks) within which a child set down beside a sleeping parent remains with her. */
    static final double SLEEP_SIDE = 8.0;

    /** Pure admission gate for auto-starting {@code Task.CARRY}: never restart carry while a set-down is requested or blocked or the carrier cannot run it. */
    static boolean shouldBeginCarry(boolean hasOurs, boolean migrateOrErrand, boolean panicking, boolean predator,
                                    boolean givingUp, boolean urgentNeed, boolean sleeping, boolean commandPlaying,
                                    boolean eating, boolean setDownBlocked) {
        return hasOurs && !migrateOrErrand && !panicking && !predator && !givingUp
                && !urgentNeed && !sleeping && !commandPlaying && !eating && !setDownBlocked;
    }

    /**
     * The retry of one failed set-down, read by the passive clock and by the goal alike: the world is compared at most once per
     * {@code recheckTicks}, and once the retry has opened it stays open until the next failure, so the reader that asks first
     * never uses it up (goals run on every other tick, the clock on every one).
     */
    public static final class Retry {
        private final long recheckTicks, retryAfterTicks;
        private long failedAt, checkedAt;
        private boolean open;

        public Retry(long recheckTicks, long retryAfterTicks) {
            this.recheckTicks = recheckTicks;
            this.retryAfterTicks = retryAfterTicks;
        }

        public void failed(long now) {
            failedAt = checkedAt = now;
            open = false;
        }

        public boolean open(long now, java.util.function.BooleanSupplier worldChanged, boolean allowUnchangedRetry) {
            if (open || now - checkedAt < recheckTicks) return open;
            checkedAt = now;
            open = shouldRetryRelease(true, true, recheckTicks, now - failedAt, worldChanged.getAsBoolean(), recheckTicks,
                    allowUnchangedRetry, retryAfterTicks);
            return open;
        }
    }

    /**
     * Pure retry gate for a failed {@link io.github.longshou.mcyukkuri.motor.action.Release}: never relies on tick-count parity.
     * Reopens immediately on a new target, after {@code recheckTicks} when the world changed, or after {@code retryAfterTicks}
     * when {@code allowUnchangedRetry} permits retrying so setting down never ends for good.
     */
    public static boolean shouldRetryRelease(boolean hasOutcome, boolean sameTarget, long sinceCheckTicks, long elapsedTicks,
                                             boolean worldChanged, long recheckTicks, boolean allowUnchangedRetry, long retryAfterTicks) {
        if (!hasOutcome || !sameTarget) return true;
        if (sinceCheckTicks < recheckTicks) return false;
        if (worldChanged) return true;
        return allowUnchangedRetry && elapsedTicks >= retryAfterTicks;
    }

    /**
     * Pure carrier-need rule for ending a carry with {@code carrier_need}: a carrier hungry at lifting still yields once
     * starving (nutrition below {@code starvingThreshold}, long before damage), and even a tired-only march stops at starvation.
     */
    static boolean carrierNeedDue(boolean rescueCold, boolean liftedHungry, float nutrition, float energy,
                                  double exposureShare, boolean otherUrgent, boolean marchTiredOnly,
                                  float urgentThreshold, float starvingThreshold) {
        if (rescueCold) return exposureShare >= 0.90 || nutrition < starvingThreshold || energy < 10f;
        if (marchTiredOnly) return nutrition < starvingThreshold;
        if (liftedHungry) return otherUrgent || nutrition < starvingThreshold;
        return otherUrgent || nutrition < urgentThreshold;
    }

    /**
     * Pure admission rule for the last-resort "ground beside me" set-down fallback. Never drops into hazards (water,
     * pit, hunter), open snow cold, occupied bodies, the carrier's own body, or through a wall.
     */
    public static boolean allowsBesideFallback(boolean atHome, boolean walkingChild,
                                               boolean hazardAtSpot, boolean snowColdAtSpot, boolean warmForBaby,
                                               boolean occupied, boolean overlapsCarrier, boolean wallBetween) {
        if (hazardAtSpot || snowColdAtSpot || occupied || overlapsCarrier || wallBetween) return false;
        return atHome && walkingChild || warmForBaby;
    }

    /** The world facts read right now for deciding whether the remembered set-down reason still holds. */
    record Facts(
            long now,
            double childX, double childY, double childZ,
            double carrierX, double carrierY, double carrierZ,
            boolean hasHome, int homeX, int homeY, int homeZ,
            float childNutrition,
            boolean feedingPossible,
            boolean carrierNeedActive,
            boolean carrierEating,
            boolean carrierSleeping,
            boolean carrierBroken,
            boolean dangerPresent,
            boolean marching,
            boolean hasErrand,
            boolean childWet,
            boolean childCold,
            boolean childCrying,
            boolean night
    ) {
        double childDistance() {
            double dx = childX - carrierX, dy = childY - carrierY, dz = childZ - carrierZ;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
    }

    private final long settleUntil;
    private final long maxUntil;
    private final String reason;
    private final String needCause;
    private final double childX, childY, childZ;
    private final double carrierX, carrierY, carrierZ;
    private final boolean hasHome;
    private final int homeX, homeY, homeZ;

    CarryPause(long settleUntil, String reason, String needCause,
               double childX, double childY, double childZ,
               double carrierX, double carrierY, double carrierZ,
               boolean hasHome, int homeX, int homeY, int homeZ) {
        this.settleUntil = settleUntil;
        this.maxUntil = settleUntil + FADE_TICKS;
        this.reason = reason == null ? "" : reason;
        this.needCause = needCause == null ? "" : needCause;
        this.childX = childX;
        this.childY = childY;
        this.childZ = childZ;
        this.carrierX = carrierX;
        this.carrierY = carrierY;
        this.carrierZ = carrierZ;
        this.hasHome = hasHome;
        this.homeX = homeX;
        this.homeY = homeY;
        this.homeZ = homeZ;
    }

    String reason() { return reason; }
    String needCause() { return needCause; }
    long settleUntil() { return settleUntil; }
    long maxUntil() { return maxUntil; }

    /**
     * Remaining hold weight ({@code > 0} means still suppressed for ordinary carrying). Decays linearly after {@code settleUntil}
     * to zero at {@code maxUntil}, and is reduced by perceived danger, march, child distress (wet, cold, crying), night, and distance.
     */
    double holdWeight(Facts f) {
        if ("carrier_sleeping".equals(reason)) return sleepHolds(f) ? 1.0 : 0.0;
        if (f.now() >= maxUntil) return 0.0;
        double base = reasonHolds(f) ? 1.0 : 0.0;
        if (base <= 0.0) return 0.0;
        double timeWeight = f.now() <= settleUntil ? 1.0
                : Math.clamp((double) (maxUntil - f.now()) / FADE_TICKS, 0.0, 1.0);
        return Math.max(0.0, base * timeWeight - reopenPull(f));
    }

    /** Whether the reason this child was just set down here still outweighs time and perceived child need. */
    boolean stillHolds(Facts f) {
        return holdWeight(f) > 0.0;
    }

    private boolean sleepHolds(Facts f) {
        return f.carrierSleeping() && f.childDistance() <= SLEEP_SIDE
                && !f.dangerPresent() && !f.childWet() && !f.childCold() && !f.childCrying();
    }

    private boolean reasonHolds(Facts f) {
        return switch (reason) {
            case "feeding" -> f.childNutrition() < 40 && f.feedingPossible() && childNear(f);
            case "arrived_home" -> sameHome(f) && childNear(f) && carrierNear(f);
            case "reached_nest", "reached_cover" -> childNear(f) && carrierNear(f);
            case "carrier_need" -> f.carrierNeedActive();
            case "carrier_eating" -> f.carrierEating();
            case "carrier_sleeping" -> sleepHolds(f);
            case "carrier_broken" -> f.carrierBroken();
            case "no_home" -> !f.hasHome();
            case "errand_ended" -> !f.hasErrand() && childNear(f) && carrierNear(f);
            case "migration_ended" -> !f.marching() && childNear(f) && carrierNear(f);
            case "seat_blocked", "timeout", "release", "predator_set_down" ->
                    (f.now() < settleUntil) || (childNear(f) && carrierNear(f) && (!hasHome || sameHome(f)));
            default -> f.now() < settleUntil;
        };
    }

    private double reopenPull(Facts f) {
        double pull = 0.0;
        if (f.dangerPresent()) pull += 1.0;
        if (f.marching() && !"carrier_broken".equals(reason)) pull += 1.0;
        if (f.childWet()) pull += 0.6;
        if (f.childCold()) pull += 0.6;
        // A hungry one set down to be fed cries, by night too: the meal in front of it answers that, not another lift.
        boolean meal = "feeding".equals(reason);
        if (f.childCrying() && !meal) pull += 0.7;
        double dist = f.childDistance();
        if (dist > FAR_FROM_CARRIER) pull += Math.min(1.0, (dist - FAR_FROM_CARRIER) / 4.0);
        if (f.night() && !meal) pull += 0.35;
        return pull;
    }

    private boolean childNear(Facts f) {
        return near(f.childX(), f.childY(), f.childZ(), childX, childY, childZ);
    }

    private boolean carrierNear(Facts f) {
        return near(f.carrierX(), f.carrierY(), f.carrierZ(), carrierX, carrierY, carrierZ);
    }

    private boolean sameHome(Facts f) {
        return hasHome && f.hasHome() && f.homeX() == homeX && f.homeY() == homeY && f.homeZ() == homeZ;
    }

    private static boolean near(double ax, double ay, double az, double bx, double by, double bz) {
        double dx = ax - bx, dy = ay - by, dz = az - bz;
        return dx * dx + dy * dy + dz * dz < MOVED_AWAY * MOVED_AWAY;
    }
}
