package io.github.longshou.mcyukkuri.life;

/** Pure water-exit time comparisons used by {@code EscapeWater} and {@code Beckon} without Minecraft imports. */
public final class WaterEscapeTime {
    /** The braid's share of swim speed when beckoning a floating hull in. */
    public static final double BECKON_PACE_SHARE = 0.35;

    private WaterEscapeTime() {}

    /** Estimated ticks to exit water onto a hat (swim or braid beckon, optional righting and settle, then climb). */
    public static double hatTicks(double distToHat, double swimSpeed, boolean beckon, boolean capsized,
                                  double beckonDuty, int climbTicks, int rightTicks, int settleTicks) {
        double rate = Math.max(1e-4, swimSpeed * (beckon ? BECKON_PACE_SHARE * beckonDuty : 1.0));
        return Math.max(0.0, distToHat) / rate + (capsized ? rightTicks + settleTicks : 0) + climbTicks;
    }

    /** Estimated ticks to exit water onto a bank edge (swim to front, swim to edge, then climb). */
    public static double bankTicks(double distToFront, double distFrontToEdge, double swimSpeed, int climbTicks) {
        return (Math.max(0.0, distToFront) + Math.max(0.0, distFrontToEdge)) / Math.max(1e-4, swimSpeed) + climbTicks;
    }

    /** True when the faster way wins while breath is draining (air below full and slower way would not beat remaining air, or air <= half). */
    public static boolean preferFaster(double fasterTicks, double slowerTicks, int airSupply, int maxAirSupply) {
        return fasterTicks < slowerTicks && airSupply < maxAirSupply
                && (slowerTicks >= airSupply || airSupply <= maxAirSupply / 2);
    }
}
