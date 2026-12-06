package io.github.longshou.mcyukkuri.motor.geom;

/** Ground contact behind a peer: a lateral step can preserve contact without matching one exact rear point. */
public final class PinContact {
    private PinContact() {}

    public static boolean touches(Vec offset, Vec forward, double width, double peerWidth) {
        double half = (width + peerWidth) * .5;
        double x = Math.abs(offset.x()), z = Math.abs(offset.z());
        // Collision-box tangency is the geometry limit; tolerance only allows a small visible contact gap.
        double touch = Math.min(width, peerWidth) * .25;
        // The peer can turn in place during the hop that lands behind it; its own body is the same width as the
        // tangency slack already granted below, so a landing that is behind by that much of a turn still counts
        // (review 12-07: a pounce that landed exactly on its aimed point still missed because the fleeing child
        // had turned, not moved).
        return offset.x() * forward.x() + offset.z() * forward.z() <= touch
                && (x >= half - .001 || z >= half - .001) // collision sweep rounding, not visible overlap
                && Math.hypot(Math.max(0, x - half), Math.max(0, z - half)) <= touch
                && Math.abs(offset.y()) <= .05; // shared Hop ground-contact tolerance
    }
}
