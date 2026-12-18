package io.github.longshou.mcyukkuri.family;

import java.util.List;
import java.util.stream.DoubleStream;

/** Coordinates along an exterior edge and across it, measured from the centre of the 2x2 canopy aerie. */
record CanopyMeeting(double parent, double child, double side) {
    static final int APPROACH_TICKS = 600;
    /** Half-width of the 2x2 predator aerie footprint (one block from its shared centre to each rim). */
    static final double PAD_HALF = 1.0;
    static double spacing(double parentWidth, double childWidth, double routeClearance) {
        // Leave the navigation sweep its clearance, including at the endpoint.
        return (parentWidth+childWidth)*.5 + routeClearance + .001;
    }
    static boolean withinReach(double distance, double spacing, double arrival, double parentDot, double childDot) {
        double facing=Math.cos(Math.toRadians(2));
        return distance<=spacing+arrival && parentDot>=facing && childDot>=facing;
    }
    static List<CanopyMeeting> candidates(double parentWidth, double parentSole, double childSole,
            double mouthSpacing, double arrival, double parentSide, double childSide) {
        double parent = PAD_HALF + parentWidth / 2 + .01;
        double child = Math.min(parent - mouthSpacing, PAD_HALF - childSole);
        double margin = PAD_HALF - Math.max(parentSole, childSole) - arrival;
        if (margin < 0 || child < -PAD_HALF + childSole) return List.of();
        // Include -0.5 and +0.5 (the exact centres of the two bordering outer cells along each 2-block edge)
        // so a single-cell branch beside one quarter of the 2x2 aerie still yields a fully supported stand.
        return DoubleStream.of(parentSide, childSide, -.5, .5, 0, -margin, margin)
                .map(side -> Math.clamp(side, -margin, margin)).distinct()
                .mapToObj(side -> new CanopyMeeting(parent, child, side)).toList();
    }
}
