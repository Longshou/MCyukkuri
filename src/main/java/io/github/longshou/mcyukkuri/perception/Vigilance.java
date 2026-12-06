package io.github.longshou.mcyukkuri.perception;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;

/**
 * Looking around lengthens how far a wild body sees straight ahead for a while after (project design, user 2026-12-05 张望=警戒;
 * 2026-12-07: ahead only, never all round): the existing
 * {@code look_around} clip, played by any wild goal ({@link io.github.longshou.mcyukkuri.entity.WildLookAroundGoal} or any other,
 * see FEATURES), is the visible cause; this is the shared effect read by {@link Sight} and {@link Senses}. Transient like
 * {@link CompanionMemory}: not saved, no window before the first clip play after load.
 */
public final class Vigilance {
    private static final String CLIP = "look_around";
    private final YukkuriEntity body;
    /** The clip play last observed (its start tick), so the same play is not picked up twice. */
    private long observedStart = Long.MIN_VALUE / 2;
    private long rangeUntil = Long.MIN_VALUE / 2;

    public Vigilance(YukkuriEntity body) { this.body = body; }

    /** Called every {@code PerceptionScan} tick (status.StatusLife): notices wherever the look_around clip plays and opens or
     * renews the window; resets at once off sleep, death, panic or leaving the wild (no stale vigilance from before). */
    public void observeClip() {
        if (!eligible()) { rangeUntil = Long.MIN_VALUE / 2; return; }
        if (!CLIP.equals(body.getAnimationId())) return;
        long start = body.getAnimationStartTick();
        if (start == observedStart) return;
        observedStart = start;
        var personality = body.life().personality();
        int length = ClipMarkers.of(CLIP).length();
        rangeUntil = start + length + VigilanceMath.tailTicks(personality.boldness(), personality.intelligence());
    }

    private boolean eligible() {
        return body.status().identity().wild() && Senses.awake(body) && !body.isPanicking();
    }

    /** The range bonus is active now (the clip is playing or just finished, plus its tail): it lengthens sight only inside
     *  the forward watch triangle ({@link Sight#watching}); the cone itself is never widened. */
    public boolean active() { return body.level().getGameTime() < rangeUntil; }
}
