package io.github.longshou.mcyukkuri.settlement;

/** One-way latch for leaving a burrow mouth during {@code ForageTrip.OUT}: once out, she stays out for the trip. */
public final class ForageExit {
    private ForageExit() {}

    /** True once the body has already left or is outside the doorway now; reset when back inside the shelter itself. */
    public static boolean leftHome(boolean alreadyLeft, boolean insideShelter, boolean inDoorway) {
        return !insideShelter && (alreadyLeft || !inDoorway);
    }

    /** True only when the body still needs to walk out of its own mouth before heading to the meadow. */
    public static boolean needsExitWalk(boolean hunting, boolean alreadyLeft, boolean inDoorway) {
        return !hunting && !leftHome(alreadyLeft, false, inDoorway);
    }
}
