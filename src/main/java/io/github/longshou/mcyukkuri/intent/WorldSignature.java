package io.github.longshou.mcyukkuri.intent;

import java.util.Set;
import net.minecraft.world.phys.Vec3;

/** The world facts a method choice is keyed on: target and host quantised in half blocks, and the blocking entity ids. A method excluded
 *  under one signature returns once one of these physical facts changes, never because time passed. */
public record WorldSignature(long targetX, long targetY, long targetZ, long hostX, long hostY, long hostZ, Set<Integer> blockers) {
    /** Encoded coordinate of an absent position; no real half-block lands here. */
    private static final long ABSENT = Long.MIN_VALUE;
    /** No facts at all: a method that failed under it stays out for the rest of its intent. */
    public static final WorldSignature NONE = new WorldSignature(ABSENT, ABSENT, ABSENT, ABSENT, ABSENT, ABSENT, Set.of());

    public WorldSignature {
        blockers = blockers == null ? Set.of() : Set.copyOf(blockers);
    }

    /** {@code target} and {@code hostPos} may be null (none). */
    public static WorldSignature of(Vec3 target, Vec3 hostPos, Set<Integer> blockerIds) {
        return new WorldSignature(half(target, 0), half(target, 1), half(target, 2), half(hostPos, 0), half(hostPos, 1), half(hostPos, 2),
                blockerIds);
    }

    /** Pure coordinate overload (no Minecraft types) for direct testing of half-block quantisation. */
    public static WorldSignature of(double tx, double ty, double tz, double hx, double hy, double hz, Set<Integer> blockerIds) {
        return new WorldSignature(half(tx), half(ty), half(tz), half(hx), half(hy), half(hz), blockerIds);
    }

    /** The quantised coordinate in half blocks, or {@link #ABSENT} for a null position. */
    private static long half(Vec3 p, int axis) {
        if (p == null) return ABSENT;
        double v = axis == 0 ? p.x : axis == 1 ? p.y : p.z;
        return half(v);
    }

    private static long half(double v) { return Math.round(v * 2); }
}
