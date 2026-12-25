package io.github.longshou.mcyukkuri.motor;

import java.util.function.BooleanSupplier;

/** What a mouth is down at, and for how long: the one count of every take from the ground. Nobody resets it. A body that no longer asks
 *  (turned away, pushed off, its task over) has its head up again. */
public final class MouthReach {
    /** Moves a body may skip between two asks: some goals run every other tick. */
    private static final int ASKED_WITHIN = 2;
    /** Things this near each other (blocks) are taken without coming up in between. */
    private static final double SAME_PLACE = .3;

    private double x, y, z;
    private long since, asked = Long.MIN_VALUE / 2;

    /** Goes down, or stays down, to this point; true once the mouth has been there for {@code wait} ticks. */
    boolean at(double x, double y, double z, long now, int wait) {
        double dx = x - this.x, dy = y - this.y, dz = z - this.z;
        if (!down(now) || dx * dx + dy * dy + dz * dz > SAME_PLACE * SAME_PLACE) since = now;
        this.x = x;
        this.y = y;
        this.z = z;
        asked = now;
        return now - since >= wait;
    }

    boolean down(long now) { return now - asked <= ASKED_WITHIN; }

    double y() { return y; }

    /** How one tick of a take went. {@code GONE}: nothing there any more, out of the mouth's reach, or refused by the receiver. */
    public enum Take {
        WAITING, TAKEN, GONE;

        /** One tick of a take: the receiver has the thing in the same step in which it leaves the place where it lay. */
        public static Take of(BooleanSupplier there, BooleanSupplier down, BooleanSupplier received, Runnable leaves) {
            if (!there.getAsBoolean()) return GONE;
            if (!down.getAsBoolean()) return WAITING;
            if (!received.getAsBoolean()) return GONE;
            leaves.run();
            return TAKEN;
        }
    }
}
