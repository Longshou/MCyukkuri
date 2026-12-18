package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;

/** Shared braid clip markers and reach query for the physical lift. */
public final class BraidFetch {
    public static final String REACH = "braid_rescue_reach", HOLD = "braid_rescue_hold", SETTLE = "braid_rescue_settle";
    private BraidFetch() {}
    public static int marker(String clip, String marker) { return Math.round(ClipMarkers.of(clip).markers().get(marker) * 20); }
    /** Can the braid reach the child's envelope after turning on this support? */
    public static boolean withinReach(YukkuriEntity carrier, YukkuriEntity child) {
        return ContactGeometry.braidGrip(carrier, child).ready();
    }
}
