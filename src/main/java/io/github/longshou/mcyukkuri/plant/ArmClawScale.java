package io.github.longshou.mcyukkuri.plant;

/** How large the claw is drawn for a body of this width: the jaws close on the head, so a baby gets a small claw and a wide body a larger one. */
public final class ArmClawScale {
    private ArmClawScale() {}

    public static float of(float bodyWidth) { return Math.clamp(bodyWidth / .5f, .6f, 1.2f); }
}
