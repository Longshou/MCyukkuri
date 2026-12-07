package io.github.longshou.mcyukkuri.pose;

/** Modify sampled channels before Compose; never compose a second skeleton. */
public final class Intensity {
    /** Pitch and roll (channels 3 and 5) keep their authored values: a clip's root height lands its lowest point for exactly that
     *  lean, and the export gate (scripts/motion_gate.py) already holds every clip to the body tilt budget or its declared tilt_max. */
    public static void apply(float[][] pose, float[][] rest, float amount) {
        for (int b = 0; b < pose.length; b++) {
            for (int c = 0; c < 9; c++) {
                if (c == 3 || c == 5) continue;
                pose[b][c] = rest[b][c] + (pose[b][c]-rest[b][c])*amount;
            }
        }
    }
    private Intensity() {}
}
