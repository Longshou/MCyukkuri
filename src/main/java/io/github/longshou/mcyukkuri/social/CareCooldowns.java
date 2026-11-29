package io.github.longshou.mcyukkuri.social;

/**
 * The owner-care cooldowns of one individual, one timer per kind of care so a stroke never blocks a scold and a question
 * never blocks either. A cooldown only gates the lasting stat change (closeness, fear, obedience, mood); the action itself is
 * always answered on screen. Pure data, saved with the personality.
 */
public final class CareCooldowns {
    /** WARM: stroke, praise, greeting. SCOLD: scold, cold treatment. ASK: "ask how it is". */
    public enum Bucket { WARM, SCOLD, ASK }

    public static final int MAX = 300;
    private final int[] waits = new int[Bucket.values().length];

    public boolean ready(Bucket bucket) { return waits[bucket.ordinal()] == 0; }
    public void start(Bucket bucket, int ticks) { waits[bucket.ordinal()] = Math.clamp(ticks, 0, MAX); }
    public int remaining(Bucket bucket) { return waits[bucket.ordinal()]; }

    /** Starts the cooldown when it is free; returns whether the stat change of this click applies. */
    public boolean take(Bucket bucket, int ticks) {
        if (!ready(bucket)) return false;
        start(bucket, ticks);
        return true;
    }

    public void tick() {
        for (int i = 0; i < waits.length; i++) if (waits[i] > 0) waits[i]--;
    }

    public int[] save() { return waits.clone(); }

    public void load(int[] saved) {
        for (int i = 0; i < waits.length; i++) waits[i] = i < saved.length ? Math.clamp(saved[i], 0, MAX) : 0;
    }
}
