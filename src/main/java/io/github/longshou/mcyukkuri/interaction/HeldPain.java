package io.github.longshou.mcyukkuri.interaction;

import java.util.Set;

/**
 * What a hand that crushes a body leaves on its face (body.md: no anger while it hurts). Pain is the strongest of its feelings: while the hand presses, its
 * face is one of the states below whatever is said, done or happens to it. No Minecraft imports.
 */
public final class HeldPain {
    /** Ticks it pants after the hand has eased, before it takes in what else there is. */
    public static final int PANT_TICKS = 40;
    /** The feelings one at the mercy of a hand that has hurt it can show (families of the face registry). */
    private static final Set<String> AT_MERCY = Set.of("sad", "fear", "shy");

    private HeldPain() {}

    /** How long (ticks) a bold body keeps its mouth shut against the pain before the hard squeeze opens it: the more self-control, the longer. */
    public static int bitten(boolean gritsTeeth, int selfControl) {
        return gritsTeeth ? 30 + Math.round(.7f * Math.clamp(selfControl, 0, 100)) : 0;
    }

    /** The state (StateOverrides) of a body squeezed for {@code ticks}; one that is all but dead ({@code failing}) only stares through its tears. */
    public static String squeezed(int ticks, int bitten, boolean failing) {
        return failing ? "operation.grip_failing" : ticks < bitten ? "operation.grip_bitten" : "operation.grip";
    }

    /** The state of a body still in the hand {@code ticks} after it eased; "" once the pain has ebbed. */
    public static String eased(int ticks) { return ticks < PANT_TICKS ? "operation.grip_spent" : ""; }

    /** Whether a body at the mercy of a hand that has hurt it can show a face of this family. */
    public static boolean canShow(String family) { return AT_MERCY.contains(family); }
}
