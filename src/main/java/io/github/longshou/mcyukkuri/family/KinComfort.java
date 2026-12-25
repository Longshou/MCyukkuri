package io.github.longshou.mcyukkuri.family;

import java.util.function.BooleanSupplier;

/**
 * The numbers of a young coming to comfort its own parent after the owner's discipline (F 6.2.10 受罚后的亲子相依安慰), pure. The
 * walk, the mouth contact and the session are {@link io.github.longshou.mcyukkuri.social.WoundComfort}'s; this decides how soon the young
 * comes over (never, for one that does not cling) and how much faster the held parent gets over it.
 */
public final class KinComfort {
    private KinComfort() {}

    /** Ticks a young that has seen its parent cowed hesitates before it comes, from the most eager (2 s) to the barely willing (30 s). */
    static final int NEAR = 40, FAR = 600;
    /** The share of its wait a parent's dread of its owner takes off: she draws the young in sooner (at most this much). */
    static final float DREAD_PULL = .5f;
    /** The extra course ticks per tick of contact: the lick's own triple speed (EmotionCourse.tick) at the pair's loosest, this more at the closest. */
    static final int WARM_EXTRA = 2;

    /**
     * How much this young would run to its cowed parent, 0-1: how it clings (attachment 30-85; the smaller it is the more it clings, down
     * to .7 of that at full growth) times its nerve (boldness 15-60 lifts it from .35 to 1), so a timid one is slower and a loose one never.
     */
    public static float eagerness(int attachment, int boldness, float growth) {
        float cling = ramp(attachment, 30, 85) * (1 - .3f * Math.clamp(growth, 0f, 1f));
        float nerve = .35f + .65f * ramp(boldness, 15, 60);
        return cling * nerve;
    }

    /**
     * Ticks the young waits after it first sees its parent cowed (-1: it does not come). The more eager, the sooner; a parent that
     * dreads the owner (0-1) and a harder discipline (strength 0-1) both draw it in sooner.
     */
    public static int hesitation(float eagerness, double dread, float strength) {
        if (eagerness <= 0) return -1;
        float wait = FAR + (NEAR - FAR) * Math.clamp(eagerness, 0f, 1f);
        float pull = 1 - DREAD_PULL * (float) Math.clamp(dread, 0, 1);
        float distress = 1.3f - .6f * ramp(strength, .2f, .8f);
        return Math.round(wait * pull * distress);
    }

    /**
     * Whether the young still holds back after seeing its parent cowed for {@code waited} ticks: it never comes, its hesitation runs, or
     * the way it tried was shut and nothing about it has changed since. A wait once served is not served again.
     */
    public static boolean holdsBack(int delay, long waited, boolean shut, BooleanSupplier reopened) {
        return delay < 0 || waited < delay || shut && !reopened.getAsBoolean();
    }

    /** How close the pair is, 0-1, from the two attachments (mean 30-90). */
    public static float warmth(int youngAttachment, int parentAttachment) { return ramp((youngAttachment + parentAttachment) / 2f, 30, 90); }

    /** Course ticks a tick of contact is worth to the held parent: three (the lick), up to {@link #WARM_EXTRA} more by the warmth. */
    public static int rate(float warmth) { return 3 + Math.round(WARM_EXTRA * Math.clamp(warmth, 0f, 1f)); }

    private static float ramp(float x, float a, float b) { return Math.clamp((x - a) / (b - a), 0f, 1f); }
}
