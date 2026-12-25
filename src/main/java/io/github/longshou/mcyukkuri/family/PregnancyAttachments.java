package io.github.longshou.mcyukkuri.family;

/** How a worn hat rides a pregnant head; shared by the drawn model and the offline preview. */
public final class PregnancyAttachments {
    private PregnancyAttachments() {}
    /** How far a hat moved from its mount still sits on the head, and from where on it is off (model units): clips tip it by up to 3 and carry it off by 16 and more. */
    private static final float WORN=4,OFF=12;
    /** How far the worn hat still rides the head as this clip has posed it: 1 while it sits there, tipped or not, 0 once it is taken off. */
    public static float hatShare(float[] v) {
        return v==null?1:1-Math.clamp(((float)Math.sqrt(v[0]*v[0]+v[1]*v[1]+v[2]*v[2])-WORN)/(OFF-WORN),0,1);
    }
}
