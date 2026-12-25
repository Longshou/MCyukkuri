package io.github.longshou.mcyukkuri.family;

/** How a worn hat rides a pregnant head; shared by the drawn model and the offline preview. */
public final class PregnancyAttachments {
    private PregnancyAttachments() {}
    /** How far the worn hat still rides the head as this clip has posed it: 1 at its rest mount, 0 once it is moved away. */
    public static float hatShare(float[] v) {
        return v==null?1:Math.max(0,1-(float)Math.sqrt(v[0]*v[0]+v[1]*v[1]+v[2]*v[2])/3-Math.max(Math.abs(v[3]),Math.max(Math.abs(v[4]),Math.abs(v[5])))/30);
    }
}
