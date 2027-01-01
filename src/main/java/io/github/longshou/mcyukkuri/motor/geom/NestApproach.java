package io.github.longshou.mcyukkuri.motor.geom;

import java.util.ArrayList;
import java.util.List;

/** The last way to a resting spot in a nest: over the low lip, inside the rim, among the bodies already lying there. */
public final class NestApproach {
    /** How near the walk's goal must be to the walker's assigned resting spot for the walk to be its final approach (blocks). */
    public static final double SPOT_REACH = .15;

    private NestApproach() {}

    /**
     * What a body stepping through a nest keeps off beside the bodies in it ({@link Detour}): the back and the two sides of its rim, and the
     * shoulders beside the low lip. In the nest's frame from its centre ({@code facingX, facingZ}: toward the entrance): {@code half} the level
     * floor's half width, {@code inner} where it ends toward the entrance, {@code outer} the shell's reach there, {@code opening} the lip's half width.
     */
    public static List<Detour.Box> rim(double x, double z, int facingX, int facingZ, double half, double inner, double outer, double opening, double corner) {
        double far = outer + 2, side = (far + half) / 2, across = (far - half) / 2, shoulder = (far + opening) / 2, wide = (far - opening) / 2;
        var out = new ArrayList<Detour.Box>(9);
        out.add(wall(-1, x, z, facingX, facingZ, 0, -side, far, across));
        out.add(wall(-2, x, z, facingX, facingZ, -side, (inner - far) / 2, across, (inner + far) / 2));
        out.add(wall(-3, x, z, facingX, facingZ, side, (inner - far) / 2, across, (inner + far) / 2));
        out.add(wall(-4, x, z, facingX, facingZ, -shoulder, (inner + outer) / 2, wide, (outer - inner) / 2));
        out.add(wall(-5, x, z, facingX, facingZ, shoulder, (inner + outer) / 2, wide, (outer - inner) / 2));
        if (corner > 0) {
            double p = half - corner + corner / Math.sqrt(2);
            double mid = (far + p) / 2, span = (far - p) / 2;
            out.add(wall(-6, x, z, facingX, facingZ, -mid, -mid, span, span));
            out.add(wall(-7, x, z, facingX, facingZ, mid, -mid, span, span));
            out.add(wall(-8, x, z, facingX, facingZ, -mid, mid, span, span));
            out.add(wall(-9, x, z, facingX, facingZ, mid, mid, span, span));
        }
        return out;
    }

    /** The edge of a hollow without a rim or an opening of its own (bedding on a burrow's floor), {@code half} from its middle on every side. */
    public static List<Detour.Box> edge(double x, double z, double half) {
        return List.of(wall(-1, x, z, 0, 1, 0, -half - 1, half + 2, 1), wall(-2, x, z, 0, 1, 0, half + 1, half + 2, 1),
                wall(-3, x, z, 0, 1, -half - 1, 0, 1, half), wall(-4, x, z, 0, 1, half + 1, 0, 1, half));
    }

    private static Detour.Box wall(long id, double x, double z, int facingX, int facingZ, double lateral, double depth, double a, double b) {
        return new Detour.Box(id, x - lateral * facingZ + depth * facingX, z + lateral * facingX + depth * facingZ, a, b, -facingZ, facingX);
    }

    /** A sleeping same-nest peer is soft only while the walker stands on the bed floor (with its rim ring) and heads for its own spot: it goes
     *  round it there, and neither plans another way in nor asks it to move. */
    public static boolean passesSleepingMate(boolean sameNest, boolean sleeping, FloorShape bed, double walkerX, double walkerZ,
                                             double goalToSpot) {
        return sameNest && sleeping && bed != null && goalToSpot <= SPOT_REACH
                && bed.containsGrown(walkerX, walkerZ, OccupancyMath.RIM_RING);
    }

    /**
     * Pure doorstep check for {@code NestDoorway.doorstep}: true only while the body still overlaps the doorway lip
     * ({@code 0 < depth < lipEnd}) inside the opening width. Once the body clears the outer shell and route exclusion
     * box ({@code depth >= lipEnd}, strictly inside the exit stand's arrival radius), doorway exit releases it so
     * {@code exitBed} never recaptures or re-centres an exited body.
     */
    public static boolean onDoorstep(double lateral, double depth, double opening, double outer, double reach,
                                     double passFoot, double halfWidth, double arrival) {
        double lipEnd = Math.min(Math.max(outer, reach) + halfWidth, outer + halfWidth + .05 - arrival);
        return Math.abs(lateral) + passFoot <= opening + arrival && depth > 0 && depth < lipEnd;
    }

    /**
     * Whether a step from the overlap of a square exclusion (offsets from its centre) leads out of it: an axis on
     * which the body is farthest out grows. At a corner both axes are farthest; feet may stand {@code slack} off on each of them, so a route
     * measured from the cell centre and a step measured from the feet beside it agree.
     */
    public static boolean outwardFromRim(double x, double z, double stepX, double stepZ, double slack) {
        return Math.abs(x) >= Math.abs(z) - 2 * slack && stepX * x > 0
                || Math.abs(z) >= Math.abs(x) - 2 * slack && stepZ * z > 0;
    }
}
