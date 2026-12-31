package io.github.longshou.mcyukkuri.body;

import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.social.Bonds;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.List;

/**
 * Decay of remains and the smell of the dead (komicolle 11518847: the dead give off a stench only yukkuri can smell; stale filling
 * "陳餡" reeks). User ruling 2026-10-18: the corpse of a kind stinks to every yukkuri, hat or no hat, fresh or not; decay only makes it
 * stronger. Project niche rule: ordinary kinds smell every body, predators only predator bodies ({@link #reeks}). A body that was offered ("please eat me", social/SelfOffering) is the one exception while still fresh. The three stages and every number
 * are project design; the lecture gives none. Remains never vanish by themselves
 * (user decision), they only change: fresh, then stale, then rotten. Time counts only while the remains lie in the world, so a carried or
 * buried body, or one in a freezer, keeps its stage. Server logic only; the client reads the stage from the synced {@code RotStage}.
 *
 * <p>The stench is a gradient (user ruling 2026-12-03): its {@link #intensity} falls smoothly from the body to the edge of its
 * {@link #radius}, both growing with {@link #progress decay}. What one feels is the part of it above its own {@link #tolerance}
 * (self-control and boldness, lifted for the dead one's kin by closeness and, while grieving or guarding it, by the grief). The wish to
 * move away is that excess ({@link #desire}); it ends where the intensity has fallen to the tolerance ({@link #retreatDistance}).
 */
public final class RemainsRot {
    public static final int FRESH = 0, STALE = 1, ROTTEN = 2;
    /** Default world-lying decay thresholds (ticks, 20 ticks/s): 3 real minutes to stale, 9 real minutes total (+6 min stale) to rotten. */
    public static final int DEFAULT_STALE_TICKS = 3600, DEFAULT_ROTTEN_TICKS = 10800;
    /** Smell reach in blocks at progress 0 (fresh), 1 (stale) and 2 (rotten); the gradient is interpolated between them. */
    private static final double[] RADIUS = {6, 10, 15};
    /** Intensity at the body itself at the same three progress points, in the per-minute unease unit of mind/MindLife. */
    private static final double[] PEAK = {2.0, 3.5, 5.5};
    /** How sharply the smell falls off: 1 is linear, above 1 it drops faster near the body and trails off at the edge. */
    private static final double FALLOFF = 1.3;
    /** Excess that makes the wish to leave full: one unit above it is as bad as it gets for a body that cannot bear it. */
    private static final double FULL_EXCESS = 1.5;
    private RemainsRot() {}

    public static int stageFor(long rotTicks) {
        return stageFor(rotTicks, YukkuriConfig.REMAINS_STALE_TICKS.get(), YukkuriConfig.REMAINS_ROTTEN_TICKS.get());
    }
    /** Pure stage boundary check: fresh below {@code staleTicks}, stale up to {@code rottenTicks}, rotten at and beyond it. */
    public static int stageFor(long rotTicks, long staleTicks, long rottenTicks) {
        if (rotTicks >= rottenTicks) return ROTTEN;
        return rotTicks >= staleTicks ? STALE : FRESH;
    }
    public static int stage(CompoundTag remains) { return Math.clamp(remains.getInt("RotStage"), FRESH, ROTTEN); }
    public static String id(int stage) { return stage == STALE ? "stale" : stage == ROTTEN ? "rotten" : "fresh"; }
    /** Remains a parent gave to its child to eat (still fresh): not repulsive to anyone, the stench stays out of it. */
    public static boolean offered(CompoundTag remains) { return remains.getBoolean("Offered") && stage(remains) == FRESH; }

    // ---- pure math (unit-tested, no Minecraft) ----------------------------------------------------------------------------------
    /** Continuous decay, 0 (just dead) to 1 (stale line) to 2 (rotten line and beyond). */
    public static double progress(long rot, long staleTicks, long rottenTicks) {
        if (rot <= 0) return 0;
        if (rot < staleTicks) return (double) rot / staleTicks;
        if (rot >= rottenTicks) return 2;
        return 1 + (double) (rot - staleTicks) / (rottenTicks - staleTicks);
    }
    /** How far the smell carries (blocks). */
    public static double radius(double progress) { return along(RADIUS, progress); }
    /** The smell at the body itself. */
    public static double peak(double progress) { return along(PEAK, progress); }
    /** The smell at {@code distance} blocks from the body: the peak at the body, zero at and beyond the radius. */
    public static double intensity(double distance, double progress) {
        double reach = radius(progress);
        return distance >= reach ? 0 : peak(progress) * Math.pow(1 - Math.max(0, distance) / reach, FALLOFF);
    }
    /** The distance at which the smell has fallen to {@code tolerance} (0 for one who bears even the peak, the radius for one who bears nothing). */
    public static double retreatDistance(double tolerance, double progress) {
        double share = Math.clamp(tolerance / peak(progress), 0, 1);
        return radius(progress) * (1 - Math.pow(share, 1 / FALLOFF));
    }
    /** What a stranger bears: 0.15 for the nervous and impulsive up to 0.45 for the stoic and bold, so nobody stays within 3 blocks of a fresh body. */
    public static double baseTolerance(int selfControl, int boldness) {
        return .15 + .22 * ramp(selfControl, 20, 85) + .08 * ramp(boldness, 20, 85);
    }
    /**
     * Total tolerance: the base, a small standing allowance for the dead one's kin ({@code closeness} 0-1) and the grief allowance that
     * lets a mourner stay beside the body ({@code griefFactor} 0-1 by stage, deepened by attachment 0-100).
     */
    public static double tolerance(double base, double closeness, double griefFactor, double attachment) {
        return base + .9 * closeness + 1.8 * closeness * griefFactor * (.7 + .3 * attachment / 100);
    }
    /** The part of the smell it cannot bear. */
    public static double excess(double intensity, double tolerance) { return Math.max(0, intensity - tolerance); }
    /** The wish to get away, 0-1: proportional to the excess. */
    public static double desire(double excess) { return Math.clamp(excess / FULL_EXCESS, 0, 1); }
    /** How far it walks to get clear (blocks from the body): past where the smell reaches its tolerance, further the more it suffers. */
    public static double leaveDistance(double tolerance, double progress, double desire) {
        return Math.clamp(retreatDistance(tolerance, progress) + .5 + desire, 3, radius(progress) + 1.5);
    }
    /** Walking pace of leaving (movement speed multiplier). */
    public static double leaveSpeed(double desire) { return .85 + .35 * desire; }
    /** Ticks it waits before leaving again after it has walked out: the more it suffers, the sooner. */
    public static int leaveWait(double desire) { return (int) Math.round(800 - 500 * desire); }

    private static double along(double[] table, double progress) {
        double p = Math.clamp(progress, 0, 2);
        int i = Math.min(1, (int) p);
        return table[i] + (table[i + 1] - table[i]) * (p - i);
    }
    private static double ramp(double x, double low, double high) { return Math.clamp((x - low) / (high - low), 0, 1); }

    // ---- who smells what -------------------------------------------------------------------------------------------------------
    /** Remains of a predator kind (the dead one's variant when it died). */
    public static boolean predator(CompoundTag remains) { return remains.getBoolean("Predator"); }
    /**
     * Whether {@code observer} smells and sees these remains as a corpse: not a fresh offering, and either the observer is an
     * ordinary kind (it smells every body) or the body is a predator's (a predator smells only its own dead, not its prey).
     */
    public static boolean reeks(YukkuriEntity observer, CompoundTag remains) {
        return !offered(remains) && (!observer.getVariant().isPredator() || predator(remains));
    }

    /** One reeking body as one observer smells it: its decay and what that observer bears of it. */
    public record Source(RemainsEntity remains, double progress, double tolerance) {
        public double intensity(Vec3 at) { return RemainsRot.intensity(remains.position().distanceTo(at), progress); }
        public double excess(Vec3 at) { return RemainsRot.excess(intensity(at), tolerance); }
    }

    /** The reeking bodies within {@code reach} blocks of {@code around} plus their own smell radius, with the observer's tolerance of each (computed once). */
    public static List<Source> sources(YukkuriEntity observer, Vec3 around, double reach) {
        var found = new ArrayList<Source>();
        for (var remains : observer.level().getEntitiesOfClass(RemainsEntity.class, new AABB(around, around).inflate(reach + RADIUS[2]))) {
            if (!reeks(observer, remains.data())) continue;
            double progress = progress(remains.rot(), YukkuriConfig.REMAINS_STALE_TICKS.get(), YukkuriConfig.REMAINS_ROTTEN_TICKS.get());
            found.add(new Source(remains, progress, tolerance(observer, remains)));
        }
        return found;
    }
    /** The source it suffers most from at {@code at} (largest excess above zero), or null when it bears them all. */
    public static Source worst(List<Source> sources, Vec3 at) {
        Source best = null; double most = 0;
        for (var source : sources) {
            double excess = source.excess(at);
            if (excess > most) { best = source; most = excess; }
        }
        return best;
    }
    /** The felt stench at {@code at}: the largest excess over all sources, in the per-minute unease unit of mind/MindLife. */
    public static float feltPressure(YukkuriEntity observer, Vec3 at) {
        var worst = worst(sources(observer, at, 0), at);
        return worst == null ? 0 : (float) worst.excess(at);
    }

    /** What this observer bears of this body: its own steadiness, its tie to the dead one, and its grief for or guard over the body. */
    private static double tolerance(YukkuriEntity observer, RemainsEntity remains) {
        var data = remains.data();
        var p = observer.life().personality();
        double base = baseTolerance(p.selfControl(), p.boldness());
        if (!data.hasUUID("Identity")) return base;
        var dead = data.getUUID("Identity");
        double closeness = Bonds.corpseCloseness(observer, dead, data.hasUUID("Partner") ? data.getUUID("Partner") : null);
        // Watching over it, or doing something about it (social/FarewellLife), she bears it as in the first grief.
        boolean tending = observer.component(YukkuriComponents.FAREWELL).tends(dead);
        double grief = tending || observer.cannibalism().guards(remains) ? 1 : switch (observer.mind().feeling().griefStageFor(dead)) {
            case ONSET, PEAK -> 1;
            case EASING -> .55;
            case FADING -> .20;
            case NONE -> 0;
        };
        double bears = tolerance(base, closeness, grief, p.attachment());
        // Doing the last thing for it she holds her breath: a body still fresh does not drive her off the work.
        // A young one with nowhere else to be does not leave them even when they rot.
        return tending ? Math.max(bears, peak(observer.component(YukkuriComponents.FAREWELL).staying() ? ROTTEN : STALE)) : bears;
    }
}
