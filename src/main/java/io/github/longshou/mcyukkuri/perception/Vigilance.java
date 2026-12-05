package io.github.longshou.mcyukkuri.perception;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;

/**
 * Looking around widens what a wild body perceives for a while after (project design, user 2026-12-05 张望=警戒): the existing
 * {@code look_around} clip, played by any wild goal ({@link io.github.longshou.mcyukkuri.entity.WildLookAroundGoal} or any other,
 * see FEATURES), is the visible cause; this is the shared effect read by {@link Sight} and {@link Senses}. Transient like
 * {@link CompanionMemory}: not saved, no window before the first clip play after load.
 */
public final class Vigilance {
    private static final String CLIP = "look_around";
    private final YukkuriEntity body;
    /** The clip play last observed (its start tick), so the same play is not picked up twice. */
    private long observedStart = Long.MIN_VALUE / 2;
    private long rangeUntil = Long.MIN_VALUE / 2, coneUntil = Long.MIN_VALUE / 2;

    public Vigilance(YukkuriEntity body) { this.body = body; }

    /** Called every {@code PerceptionScan} tick (status.StatusLife): notices wherever the look_around clip plays and opens or
     * renews the window; resets at once off sleep, death, panic or leaving the wild (no stale vigilance from before). */
    public void observeClip() {
        if (!eligible()) { rangeUntil = Long.MIN_VALUE / 2; coneUntil = Long.MIN_VALUE / 2; return; }
        if (!CLIP.equals(body.getAnimationId())) return;
        long start = body.getAnimationStartTick();
        if (start == observedStart) return;
        observedStart = start;
        var personality = body.life().personality();
        int length = ClipMarkers.of(CLIP).length();
        rangeUntil = start + length + VigilanceMath.tailTicks(personality.boldness(), personality.intelligence());
        coneUntil = start + length + VigilanceMath.coneHoldTicks(personality.boldness());
    }

    private boolean eligible() {
        return body.status().identity().wild() && Senses.awake(body) && !body.isPanicking();
    }

    /** The range bonus is active now (the clip is playing or just finished, plus its longer tail). */
    public boolean active() { return body.level().getGameTime() < rangeUntil; }
    /** The cone is widened now (the clip is playing, plus its short hold; narrower than {@link #active}). Panic keeps
     *  the ordinary narrowed cone even in the few ticks before {@link #observeClip()} resets the window. */
    public boolean coneWide() { return body.level().getGameTime() < coneUntil && !body.isPanicking(); }
}
