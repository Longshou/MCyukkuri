package io.github.longshou.mcyukkuri.family;

/**
 * Pure weighing for whether a fleeing parent gathers a nearby dependent young first, how long she
 * spends doing so, and which young she takes first. Replaces the old hard gate at IMMEDIATE_DANGER
 * (4 blocks) that made struck parents leave fit young 1.3-2.9 blocks away behind.
 */
public final class FlightCarryMath {
    public static final double GATHER_THRESHOLD = 12.0;
    public static final int MAX_THREAT_PATIENCE = 200;
    public static final int MAX_SHELTER_PATIENCE = 100;

    public record Inputs(int boldness, int attachment, int fear, double childDistance, double dangerDistance,
                         boolean childBehindDanger, boolean onFlightWay, float harmIntensity,
                         boolean shelterOnly, long closingTicks) {}

    public record Choice(boolean gather, double score, long patience) {}

    public enum CalmReturn { NONE, SECOND_TRIP_THREAT, SEARCH_MEMORY_SPOT }

    private FlightCarryMath() {}

    /** Once safe after fleeing, run a second threat-carry trip or check the last remembered child spot once when calm. */
    public static CalmReturn calmReturn(boolean hasMissed, boolean done, int trips, int maxTrips,
                                        boolean safeNow, boolean hasThreat, boolean hasMemoryEntry) {
        if (!hasMissed || done || trips >= maxTrips || !safeNow) return CalmReturn.NONE;
        if (hasThreat) return CalmReturn.SECOND_TRIP_THREAT;
        return hasMemoryEntry ? CalmReturn.SEARCH_MEMORY_SPOT : CalmReturn.NONE;
    }

    /** Continuous weighing: only the coldest, most terrified, or a child far behind the attacker is left. */
    public static Choice weighGather(Inputs in) {
        double bond = 0.58 * Math.clamp(in.attachment(), 0, 100) + 0.42 * Math.clamp(in.boldness(), 0, 100);
        double distCost = Math.max(0.0, in.childDistance() - 1.0) * 4.5;
        double fearCost = in.shelterOnly() ? 0.0 : 0.22 * Math.clamp(in.fear(), 0, 100);
        double nearCost = !in.shelterOnly() && in.dangerDistance() < 4.0
                ? (4.0 - Math.max(0.0, in.dangerDistance())) * 2.2 : 0.0;
        double behindCost = !in.shelterOnly() && in.childBehindDanger() ? 16.0 : 0.0;
        double wayBonus = in.onFlightWay() ? 10.0 : 0.0;
        double harmCost = in.shelterOnly() ? 0.0 : 6.0 * Math.clamp(in.harmIntensity(), 0f, 1f);
        double score = bond + wayBonus - (distCost + fearCost + nearCost + behindCost + harmCost);
        boolean gather = score >= GATHER_THRESHOLD;
        if (!gather) return new Choice(false, score, 0L);
        long cap = in.shelterOnly() ? MAX_SHELTER_PATIENCE : MAX_THREAT_PATIENCE;
        long raw = 60L + Math.round(Math.max(0.0, score) * 2.5) + Math.round(Math.max(0.0, in.childDistance()) * 20.0);
        long patience = Math.min(cap, raw);
        // Never shrink patience below a quick dash if the child is close and not behind the danger.
        long minDash = in.childDistance() <= 4.5 && !in.childBehindDanger() ? 65L : 40L;
        if (!in.shelterOnly() && in.closingTicks() < patience) {
            patience = Math.max(minDash, in.closingTicks());
        }
        return new Choice(true, score, Math.min(cap, patience));
    }

    /** True when the danger lies between parent and child (within 2.0 blocks of the segment). */
    public static boolean childBehindDanger(double px, double pz, double cx, double cz, double dx, double dz) {
        double vx = cx - px, vz = cz - pz;
        double lenSq = vx * vx + vz * vz;
        if (lenSq < 1e-4) return false;
        double t = ((dx - px) * vx + (dz - pz) * vz) / lenSq;
        if (t <= 0.1 || t >= 1.15) return false;
        double projX = px + t * vx, projZ = pz + t * vz;
        double perpSq = (dx - projX) * (dx - projX) + (dz - projZ) * (dz - projZ);
        return perpSq <= 4.0;
    }

    /** True when the child lies in the away hemisphere from the danger relative to the parent. */
    public static boolean onFlightWay(double px, double pz, double cx, double cz, double dx, double dz) {
        double ax = px - dx, az = pz - dz;
        double bx = cx - px, bz = cz - pz;
        return ax * bx + az * bz > 0.0;
    }

    /** Sort key so two parents naturally take the young nearest to each, favouring helpless babies slightly. */
    public static double candidateOrder(double distance, boolean needsCarry) {
        return distance - (needsCarry ? 1.5 : 0.0);
    }

    /** Escorted walking pace so a fleeing parent does not vanish and leave a running-along child lost. */
    public static double escortPace(double baseUrgent, double maxGap, double childWalkRatio) {
        if (maxGap <= 3.5) return baseUrgent;
        if (maxGap >= 7.0) return Math.max(0.55, Math.min(baseUrgent, childWalkRatio * 0.9));
        double t = (maxGap - 3.5) / 3.5;
        return baseUrgent + (Math.max(0.65, childWalkRatio * 1.15) - baseUrgent) * t;
    }
}
