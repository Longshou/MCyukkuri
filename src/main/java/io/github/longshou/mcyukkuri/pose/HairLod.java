package io.github.longshou.mcyukkuri.pose;

/**
 * How much hair simulation a drawn entity gets, by camera distance and by how many entities are nearer: full detail within
 * {@link #FULL} blocks, {@link HairSim#COARSE_STEP} substeps out to {@link #RANGE}, the posed lock beyond it, and at most
 * {@link #CAP} simulated entities at once (the nearest ones). The cap line is the previous frame's: the distance of its
 * {@link #CAP}-th nearest drawn entity, so the answer does not depend on the order entities are drawn in.
 */
public final class HairLod {
    public static final float FULL = 16, RANGE = 32;
    public static final int CAP = 24;

    public enum Level { FULL, COARSE, POSED }

    /** The nearest squared distances drawn in the current frame, ascending. */
    private final float[] nearest = new float[CAP];
    private int count;
    private float limit = RANGE * RANGE;
    private double frame = Double.NaN;

    /** The level of an entity drawn at this squared camera distance (blocks) in the frame with this time stamp. */
    public Level level(double frameTime, float distanceSquared) {
        if (frameTime != frame) {
            limit = count < CAP ? RANGE * RANGE : nearest[CAP - 1];
            count = 0;
            frame = frameTime;
        }
        if (distanceSquared > RANGE * RANGE) return Level.POSED;
        int at = Math.min(count, CAP);
        while (at > 0 && nearest[at - 1] > distanceSquared) at--;
        if (at < CAP) {
            System.arraycopy(nearest, at, nearest, at + 1, Math.min(count, CAP - 1) - at);
            nearest[at] = distanceSquared;
        }
        count++;
        if (distanceSquared > limit) return Level.POSED;
        return distanceSquared <= FULL * FULL ? Level.FULL : Level.COARSE;
    }
}
