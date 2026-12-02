package io.github.longshou.mcyukkuri.body;

import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.function.Predicate;

/**
 * Decay of remains and the smell of the dead (komicolle 11518847: the dead give off a stench only yukkuri can smell; stale filling
 * "陳餡" reeks). User ruling 2026-10-18: the corpse of a kind stinks to every yukkuri, hat or no hat, fresh or not; decay only makes it
 * stronger. Project niche rule: ordinary kinds smell every body, predators only predator bodies ({@link #reeks}). A body that was offered ("please eat me", social/SelfOffering) is the one exception while still fresh. The three stages and every number
 * are project design; the lecture gives none. Remains never vanish by themselves
 * (user decision), they only change: fresh, then stale, then rotten. Time counts only while the remains lie in the world, so a carried or
 * buried body, or one in a freezer, keeps its stage. Server logic only; the client reads the stage from the synced {@code RotStage}.
 */
public final class RemainsRot {
    public static final int FRESH = 0, STALE = 1, ROTTEN = 2;
    private RemainsRot() {}

    public static int stageFor(long rotTicks) {
        if (rotTicks >= YukkuriConfig.REMAINS_ROTTEN_TICKS.get()) return ROTTEN;
        return rotTicks >= YukkuriConfig.REMAINS_STALE_TICKS.get() ? STALE : FRESH;
    }
    public static int stage(CompoundTag remains) { return Math.clamp(remains.getInt("RotStage"), FRESH, ROTTEN); }
    public static String id(int stage) { return stage == STALE ? "stale" : stage == ROTTEN ? "rotten" : "fresh"; }
    /** How far the smell carries (blocks): fresh remains already reek nearby, decay carries it farther. */
    public static double radius(int stage) { return stage == ROTTEN ? 14 : stage == STALE ? 9 : 5; }
    /** Unease per minute for an individual standing inside the smell (see mind/MindLife surroundings). */
    public static float pressure(int stage) { return stage == ROTTEN ? 5f : stage == STALE ? 3f : 1.5f; }
    /** Remains a parent gave to its child to eat (still fresh): not repulsive to anyone, the stench stays out of it. */
    public static boolean offered(CompoundTag remains) { return remains.getBoolean("Offered") && stage(remains) == FRESH; }

    /** Remains of a predator kind (the dead one's variant when it died). */
    public static boolean predator(CompoundTag remains) { return remains.getBoolean("Predator"); }
    /**
     * Whether {@code observer} smells and sees these remains as a corpse: not a fresh offering, and either the observer is an
     * ordinary kind (it smells every body) or the body is a predator's (a predator smells only its own dead, not its prey).
     */
    public static boolean reeks(YukkuriEntity observer, CompoundTag remains) {
        return !offered(remains) && (!observer.getVariant().isPredator() || predator(remains));
    }

    /** The strongest smelling remains {@code observer} smells at {@code at}, or null. */
    public static RemainsEntity source(YukkuriEntity observer, Vec3 at) {
        return source(observer, at, remains -> true);
    }
    /** Filter before ranking: an ignored body cannot mask another body's odor. */
    public static RemainsEntity source(YukkuriEntity observer, Vec3 at, Predicate<RemainsEntity> eligible) {
        RemainsEntity best = null; float bestPressure = 0;
        for (var remains : observer.level().getEntitiesOfClass(RemainsEntity.class, new AABB(at, at).inflate(radius(ROTTEN)))) {
            int stage = remains.stage();
            if (!reeks(observer, remains.data()) || !eligible.test(remains) || remains.distanceToSqr(at) > radius(stage) * radius(stage)) continue;
            float p = pressure(stage) - (float) remains.position().distanceTo(at) * .05f;
            if (p > bestPressure) { best = remains; bestPressure = p; }
        }
        return best;
    }
    public static float pressureFor(YukkuriEntity observer, Vec3 at) {
        var source = source(observer, at);
        return source == null ? 0 : pressure(source.stage());
    }
}
