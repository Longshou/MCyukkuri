package io.github.longshou.mcyukkuri.pose.cli;

import io.github.longshou.mcyukkuri.pose.Clips;
import io.github.longshou.mcyukkuri.pose.Compose;
import io.github.longshou.mcyukkuri.pose.HairSim;
import io.github.longshou.mcyukkuri.pose.Rig;
import io.github.longshou.mcyukkuri.pose.Skin;
import org.joml.Matrix4f;

/**
 * The game's hair simulation behind a preview frame: the clip (and an optional world-motion preset) is played at the game's
 * 60 frames a second from a settled start up to the requested time, and the solved chains turn the frame's chain bones. Mode
 * "game" is what the game draws; "light"/"heavy" run {@link HairSim} with that feel (Marisa's braid included, on the clip's
 * intent); "current" runs the solver main shipped before it ({@link LegacyHairSim}, preview only).
 * <p>
 * Without a clock every frame replays from the clip start (a loop from whole periods, at least two seconds, earlier). With a
 * clock (seconds since the video started) consecutive frames continue one run, so world motion and loops carry their history.
 */
final class HairReplay {
    static final float FRAME = 1/60f;
    private final HairSim sim;
    private final HairSim.State state;
    private final LegacyHairSim legacy;
    private final LegacyHairSim.State legacyState;
    private final float[][] defaults, pose;
    private final Compose composer;
    private final Matrix4f[] world, moved;
    private final Matrix4f frame = new Matrix4f(), inverse = new Matrix4f();
    private Object runKey;
    private int runFrame;

    private HairReplay(HairSim sim, LegacyHairSim legacy, Rig.Bone[] bones, float[][] defaults) {
        this.sim = sim; this.legacy = legacy; this.defaults = defaults;
        state = sim == null ? null : sim.state();
        legacyState = legacy == null ? null : legacy.state();
        pose = Rig.values(bones.length);
        composer = new Compose(bones);
        world = Rig.matrices(bones.length);
        moved = Rig.matrices(bones.length);
    }

    /** The replay for a mode, or null when the form has no chain in that mode (or the mode is "off"). */
    static HairReplay of(String mode, String id, Rig.Bone[] bones, float[][] defaults, float[] rest, Skin.Binding[] bindings,
            String[] names, int[] starts, int[] counts) {
        return switch (mode) {
            case "off" -> null;
            case "game" -> {
                var sim = HairSim.of(id, bones, rest, bindings, names, starts, counts);
                yield sim == null ? null : new HairReplay(sim, null, bones, defaults);
            }
            case "current" -> {
                var legacy = LegacyHairSim.of(id, bones, rest, bindings, names, starts, counts);
                yield legacy == null ? null : new HairReplay(null, legacy, bones, defaults);
            }
            case "light", "heavy" -> {
                var sim = HairSim.of(id, mode.equals("light") ? HairSim.Feel.LIGHT : HairSim.Feel.HEAVY, true, bones, rest, bindings, names, starts, counts);
                yield sim == null ? null : new HairReplay(sim, null, bones, defaults);
            }
            default -> throw new IllegalArgumentException("Unknown hair mode: " + mode);
        };
    }

    /** The clip pose the simulation drives toward: for a braid, its intent (the baked follow-through dropped). */
    void intent(float[][] target) { if (sim != null) sim.intent(target, defaults); }

    /** Advance to clip time t (no clock) or to the clock's frame, with world motion (null: in place). */
    void advance(Clips.Clip clip, float t, Float clock, PreviewMotion motion) {
        if (clock == null) {
            float span = clip.loop ? clip.duration * (float) Math.ceil(2 / clip.duration) : Math.clamp(t, 0, clip.duration);
            int frames = Math.round(span / FRAME);
            reset();
            for (int i = 0; i <= frames; i++) step(clip, t - span + i * FRAME, null, 0, i == 0);
            runKey = null;
            return;
        }
        int target = Math.round(clock / FRAME);
        var key = java.util.List.of(clip, motion == null ? "" : motion.kind());
        if (!key.equals(runKey) || target < runFrame) {
            // A loop warms up for whole periods (at least two seconds) before the video starts; a one-shot starts at 0.
            int warm = clip.loop ? Math.round(clip.duration * (float) Math.ceil(2 / clip.duration) / FRAME) : 0;
            reset();
            runKey = key; runFrame = -warm;
            step(clip, runFrame * FRAME, motion, runFrame * FRAME, true);
        }
        while (runFrame < target) { runFrame++; step(clip, runFrame * FRAME, motion, runFrame * FRAME, false); }
    }

    private void reset() {
        if (state != null) state.reset();
        if (legacyState != null) legacyState.reset();
    }

    private void step(Clips.Clip clip, float elapsed, PreviewMotion motion, float clock, boolean first) {
        float time = clip.loop ? ((elapsed % clip.duration) + clip.duration) % clip.duration : Math.clamp(elapsed, 0, clip.duration);
        for (int b = 0; b < pose.length; b++) System.arraycopy(defaults[b], 0, pose[b], 0, 9);
        clip.sample(time, pose);
        intent(pose);
        composer.world(pose, world, -1, 1, null, null);
        move(world, motion, clock);
        if (sim != null) sim.step(state, moved, first ? 0 : FRAME, null);
        else legacy.step(legacyState, moved, first ? 0 : FRAME, null);
    }

    /** The world-motion frame applied to every bone (sim space = world space of the preset). */
    private void move(Matrix4f[] from, PreviewMotion motion, float clock) {
        if (motion == null) frame.identity(); else motion.frame(clock, frame);
        for (int b = 0; b < from.length; b++) moved[b].set(frame).mul(from[b]);
    }

    /** Turn the chain bones of a drawn pose (model space) onto the simulated chains. */
    void apply(Matrix4f[] drawn, PreviewMotion motion, float clock) {
        move(drawn, motion, clock);
        if (sim != null) sim.apply(state, moved); else legacy.apply(legacyState, moved);
        inverse.set(frame).invert();
        for (int b = 0; b < drawn.length; b++) drawn[b].set(inverse).mul(moved[b]);
    }
}
