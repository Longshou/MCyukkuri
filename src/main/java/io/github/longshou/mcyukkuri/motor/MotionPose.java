package io.github.longshou.mcyukkuri.motor;

/**
 * The clip an action plays, when it started (clip phase), whether it loops for the action's whole life, and whether the
 * clip's own authored face spans should paint over the body's presentation face (false for body-only reuses like a playful nudge).
 */
public record MotionPose(String clip, long startTick, boolean loop, boolean clipFace) {
    /** For an action that animates nothing. */
    public static final MotionPose NONE = new MotionPose("", 0L, false, true);

    public MotionPose(String clip, long startTick, boolean loop) {
        this(clip, startTick, loop, true);
    }

    public MotionPose {
        clip = clip == null ? "" : clip;
    }
}
