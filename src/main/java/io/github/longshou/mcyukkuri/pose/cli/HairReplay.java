package io.github.longshou.mcyukkuri.pose.cli;

import io.github.longshou.mcyukkuri.pose.Belly;
import io.github.longshou.mcyukkuri.pose.BellyHold;
import io.github.longshou.mcyukkuri.pose.Clips;
import io.github.longshou.mcyukkuri.pose.Compose;
import io.github.longshou.mcyukkuri.pose.HairSim;
import io.github.longshou.mcyukkuri.pose.Rig;
import io.github.longshou.mcyukkuri.pose.Skin;
import org.joml.Matrix4f;

/**
 * The game's hair simulation behind a preview frame: the clip (and an optional world-motion preset) is played at the game's
 * 60 frames a second from a settled start up to the requested time, and the solved chains turn the frame's chain bones.
 * <p>
 * Without a clock every frame replays from the clip start (a loop from whole periods, at least two seconds, earlier). With a
 * clock (seconds since the video started) consecutive frames continue one run, so world motion and loops carry their history,
 * and the next clip of a sequence takes the hair over as it swings.
 */
final class HairReplay {
    static final float FRAME = 1/60f;
    private final HairSim sim;
    private final HairSim.State state;
    private final float[][] defaults, pose;
    private final Compose composer;
    private final Matrix4f[] world, moved;
    private final Matrix4f frame = new Matrix4f(), inverse = new Matrix4f();
    private Clips.Clip runClip;
    private String runMotion;
    private int runFrame;

    private HairReplay(HairSim sim, Rig.Bone[] bones, float[][] defaults) {
        this.sim = sim; this.defaults = defaults;
        state = sim.state();
        pose = Rig.values(bones.length);
        composer = new Compose(bones);
        world = Rig.matrices(bones.length);
        moved = Rig.matrices(bones.length);
    }

    /** The replay of a form's hair simulation, or null when the form has none. */
    static HairReplay of(String id, Rig.Bone[] bones, float[][] defaults, float[] rest, Skin.Binding[] bindings,
            String[] names, int[] starts, int[] counts) {
        var sim = HairSim.of(id, bones, rest, bindings, names, starts, counts);
        return sim == null ? null : new HairReplay(sim, bones, defaults);
    }

    private BellyHold hold;
    private float belly, contraction;
    /** The belly of the body drawn next, and how its locks lie on it (null: they hang). */
    void belly(Belly shape, BellyHold hold, float belly, float contraction) {
        this.hold = hold; this.belly = belly; this.contraction = contraction;
        sim.belly(state, shape, belly, contraction);
    }

    /** Advance to clip time t (no clock) or to the clock's frame, with world motion (null: in place). */
    void advance(Clips.Clip clip, float t, Float clock, PreviewMotion motion) {
        if (clock == null) {
            float span = clip.loop ? clip.duration * (float) Math.ceil(2 / clip.duration) : Math.clamp(t, 0, clip.duration);
            int frames = Math.round(span / FRAME);
            state.reset();
            for (int i = 0; i <= frames; i++) step(clip, t - span + i * FRAME, null, 0, i == 0);
            runMotion = null;
            return;
        }
        int target = Math.round(clock / FRAME), begun = target - Math.round(t / FRAME);
        String kind = motion == null ? "" : motion.kind();
        if (!kind.equals(runMotion) || target < runFrame || clip != runClip && begun <= runFrame) {
            // A loop warms up for whole periods (at least two seconds) before the video starts; a one-shot starts at 0.
            int warm = clip.loop ? Math.round(clip.duration * (float) Math.ceil(2 / clip.duration) / FRAME) : 0;
            state.reset();
            runMotion = kind; runFrame = begun - warm;
            step(clip, -warm * FRAME, motion, runFrame * FRAME, true);
        }
        runClip = clip;
        while (runFrame < target) { runFrame++; step(clip, (runFrame - begun) * FRAME, motion, runFrame * FRAME, false); }
    }

    private void step(Clips.Clip clip, float elapsed, PreviewMotion motion, float clock, boolean first) {
        float time = clip.loop ? ((elapsed % clip.duration) + clip.duration) % clip.duration : Math.clamp(elapsed, 0, clip.duration);
        for (int b = 0; b < pose.length; b++) System.arraycopy(defaults[b], 0, pose[b], 0, 9);
        clip.sample(time, pose);
        composer.world(pose, world, -1, 1, null);
        if (hold != null) hold.pose(world, pose, belly, contraction, 0);
        move(world, motion, clock);
        sim.step(state, moved, first ? 0 : FRAME, null);
    }

    /** The world-motion frame applied to every bone (sim space = world space of the preset). */
    private void move(Matrix4f[] from, PreviewMotion motion, float clock) {
        if (motion == null) frame.identity(); else motion.frame(clock, frame);
        for (int b = 0; b < from.length; b++) moved[b].set(frame).mul(from[b]);
    }

    /** Turn the chain bones of a drawn pose (model space) onto the simulated chains. */
    void apply(Matrix4f[] drawn, PreviewMotion motion, float clock) {
        move(drawn, motion, clock);
        sim.apply(state, moved);
        inverse.set(frame).invert();
        for (int b = 0; b < drawn.length; b++) drawn[b].set(inverse).mul(moved[b]);
    }
}
