package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * How the parts that hang off the body give way to nearby walls. Wings and side locks turn about their roots by the least
 * angle that clears the faces, up to their limits. Segmented tails curl farther. Any remaining protrusion and every other
 * soft loose part are pressed onto the free side of the face. What is held out or has hold of something keeps its shape
 * ({@link #whole}) and rigid headwear always does: the client ends both at a block wall, and another body may pass through them a little.
 * Shared by the client and the offline preview.
 */
public final class WallYield {
    /** One collision face beside the body: unit horizontal direction from the body axis to its nearest point, the distance
     *  to it, and the height span of the shape it belongs to (above the feet). */
    public record Face(float x, float z, float distance, float low, float high) {}

    /** Loose-part sweep about the feet, including the swing allowance and any worn prop. */
    public record Bounds(double reach, double low, double high) {
        public double radius() { return Math.hypot(reach, Math.max(-low, high)); }

        public boolean overlaps(Bounds peer, double dx, double dy, double dz) {
            double span = reach + peer.reach;
            return dx * dx + dz * dz < span * span && low < dy + peer.high && dy + peer.low < high;
        }
    }

    /** While the pair walks and turns, measure the face toward the partner's actual interpolated feet. */
    public static Face passingFace(double dx, double dy, double dz, double ownReach, double peerReach,
                                   Bounds own, Bounds peer) {
        double spacing = Math.hypot(dx, dz);
        if (spacing == 0 || !own.overlaps(peer, dx, dy, dz)) return null;
        return partnerFace((float)(dx / spacing), (float)(dz / spacing), spacing, ownReach, peerReach,
                (float)Math.min(own.low, dy + peer.low), (float)Math.max(own.high, dy + peer.high));
    }

    /** A posed partner contributes its near silhouette. In open space between cheeks the two loose silhouettes split the gap. */
    public static Face partnerFace(float x, float z, double separation, double ownReach, double peerReach, float low, float high) {
        double near = separation - peerReach;
        double middle = (separation + ownReach - peerReach) * .5;
        return new Face(x, z, (float)Math.max(0, Math.min(near, middle) - 1.0 / 1024), low, high);
    }

    @FunctionalInterface public interface SideSupport { boolean below(double x, double z, double bodyTop); }

    /** A face can press loose parts sideways when it is beside the body and reaches down to it, possibly across a block seam. */
    public static boolean pressesSide(double x, double z, double nearX, double nearZ, double low, double bodyTop,
                                      SideSupport support) {
        return (x != nearX || z != nearZ) && (low < bodyTop || support.below(nearX, nearZ, bodyTop));
    }

    /** Does this box reach body height at the face's nearest point? */
    public static boolean supportsSide(double x, double z, double bodyTop,
                                       double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        return minY < bodyTop && maxY >= bodyTop && x >= minX - 1e-4 && x <= maxX + 1e-4
                && z >= minZ - 1e-4 && z <= maxZ + 1e-4;
    }

    /** The posed, unyielded position of one model vertex (model units). */
    @FunctionalInterface public interface Skinner { void skin(int index, Vector3f target); }

    /**
     * One kind of limb: its hinge bones, the axis the right-hand one turns about in its parent bone's frame (y and z mirror
     * for a left-hand one), the largest turn of its tip in degrees, and its stiffness: 1 turns the whole limb at the root,
     * 0 spreads the turn evenly along its length so it curls; and how far past its least turn it keeps turning, in degrees
     * per block of clearance its turn gains (0: the least turn only). Project design numbers: a wing droops beside the back,
     * stopping before its tip reaches the floor; a side lock or braid swings in until it lies on the cheek; a tail does not
     * stop at the wall but curls up as a cat's does, fully once the wall stands a fifth of a block into it: it leans back
     * off the hair, rises splayed a little outward and lays its tip forward over the crown, so the hook reads from the side
     * and the pair from behind. {@code works} marks a limb that reaches out and takes hold of things.
     */
    private record Kind(String id, List<String> bones, float x, float y, float z, float limit, float stiffness, float curl, boolean works) {}
    private static final List<Kind> KINDS = List.of(
            new Kind("wing", List.of("predator_wing_left", "predator_wing_right"), 0, -.34f, -.94f, 95, 1, 0, false),
            new Kind("tail", List.of("chen_tail_left", "chen_tail_right"), -1, 0, -.15f, 135, .35f, 650, true),
            new Kind("lock", List.of("hand_left", "hand_right", "sideburn_left", "sideburn_right"), 0, 0, -1, 16, 1, 0, true));
    /** Candidate turns tried before refining; the residual a turn may leave for the press (blocks). */
    private static final int STEPS = 12;
    private static final float SLACK = 1 / 256f;
    /** Most turn spent per block of clearance gained (16 degrees per quarter model unit), so a grazing or rear-quarter wall
     *  unwinds smoothly instead of snapping across a non-monotonic hump when {@code rest - best} crosses {@link #SLACK}. */
    private static final float GAIN = 1024;
    /** Degrees a pose may swing a limb from the way it hangs and still have it pressed, and from where on it keeps its shape. */
    private static final float SWAY = 20, OUT = 50;

    private static final class Limb {
        Kind kind;
        int bone;
        float side;
        /** Extreme vertices of each segment, root to tip, and each segment's share of the whole turn. */
        int[][] samples;
        float[] share;
        Vector3f[][] samplePosed;
        Vector3f[] posed, joints;
        Matrix4f[] turns;
        boolean turned;
        /** The vertex farthest from the hinge and the way to it at rest; how far the limb keeps its shape this frame, 0 to 1. */
        int end;
        Vector3f hang;
        float whole;
    }

    private final Rig.Bone[] bones;
    private final List<Limb> limbs = new ArrayList<>();
    /** Limb and segment of each vertex ({@code limb << 8 | segment}), or -1. */
    private final int[] owner;
    private final Map<String, Limb> parts = new HashMap<>();
    private boolean any;
    private final Vector3f axis = new Vector3f(), point = new Vector3f(), carried = new Vector3f();
    private final float[] reached = new float[STEPS + 1];

    private WallYield(Rig.Bone[] bones, int vertices) { this.bones = bones; owner = new int[vertices]; Arrays.fill(owner, -1); }

    /** Parts drawn apart from the body surface: hair, locks, braids, wings, tails and headwear. The body, its face, its
     *  marks and its anatomy keep the body's own collision. */
    public static boolean loose(String part) {
        return !(part.isEmpty() || part.endsWith("_body_surface") || part.startsWith("soft_head_slice_") || part.startsWith("face_")
                || part.startsWith("puff_") || part.startsWith("mamu_") || part.startsWith("peni_") || part.contains("rump")
                || part.endsWith("_mark"));
    }

    /** Whether a part on this bone swings with a wing or a tail. */
    public static boolean swings(Rig.Bone[] bones, int bone) {
        for (int i = bone; i >= 0; i = bones[i].parent) for (var kind : KINDS) if (!kind.id.equals("lock") && kind.bones.contains(bones[i].name)) return true;
        return false;
    }

    /** Whether a part on this bone swings by itself: a lock, a braid, a wing or a tail. */
    public static boolean strand(Rig.Bone[] bones, int bone) {
        for (int i = bone; i >= 0; i = bones[i].parent) for (var kind : KINDS) if (kind.bones.contains(bones[i].name)) return true;
        return false;
    }

    /** The limbs of one model, or null when it has none. Parts are given as parallel name, start and count arrays. */
    public static WallYield of(String modelId, Rig.Bone[] bones, Skin.Binding[] bindings, float[] rest, String[] names, int[] starts, int[] counts) {
        var result = new WallYield(bones, bindings.length);
        for (var kind : KINDS) for (int bone = 0; bone < bones.length; bone++) {
            if (!kind.bones.contains(bones[bone].name)) continue;
            // A puff tail compresses against the wall. Turning it about the root pushes it into the back hair.
            if (kind.id.equals("tail") && modelId.equals("chen_roundtail")) continue;
            var root = new Vector3f(bones[bone].x, bones[bone].y, bones[bone].z);
            var parts = new ArrayList<Integer>();
            for (int p = 0; p < names.length; p++)
                if (counts[p] > 0 && loose(names[p]) && Rig.descends(bones, bindings[starts[p]].first(), bone)) parts.add(p);
            if (parts.isEmpty()) continue;
            var limb = new Limb();
            limb.kind = kind; limb.bone = bone; limb.side = root.x < 0 ? -1 : 1;
            limb.hang = new Vector3f();
            for (int p : parts) {
                result.parts.put(names[p], limb);
                for (int v = starts[p]; v < starts[p] + counts[p]; v++) {
                    result.point.set(rest[v * 8], rest[v * 8 + 1], rest[v * 8 + 2]).sub(root);
                    if (result.point.lengthSquared() > limb.hang.lengthSquared()) { limb.hang.set(result.point); limb.end = v; }
                }
            }
            // A curling limb is a chain of its parts ordered from the root; a stiff one is a single piece.
            List<List<Integer>> segments = new ArrayList<>();
            if (kind.stiffness >= 1) segments.add(parts);
            else {
                parts.sort(Comparator.comparingDouble(p -> centre(rest, starts[p], counts[p]).distance(root)));
                for (int p : parts) segments.add(List.of(p));
            }
            int n = segments.size();
            limb.samples = new int[n][]; limb.share = new float[n]; limb.turns = new Matrix4f[n]; limb.joints = new Vector3f[n];
            limb.posed = new Vector3f[n]; limb.samplePosed = new Vector3f[n][];
            for (int k = 0; k < n; k++) {
                var extremes = new LinkedHashSet<Integer>();
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    int best = -1; float reach = -Float.MAX_VALUE;
                    for (int p : segments.get(k)) for (int v = starts[p]; v < starts[p] + counts[p]; v++) {
                        float along = rest[v * 8] * dx + rest[v * 8 + 1] * dy + rest[v * 8 + 2] * dz;
                        if (along > reach) { reach = along; best = v; }
                    }
                    extremes.add(best);
                }
                limb.samples[k] = extremes.stream().mapToInt(Integer::intValue).toArray();
                limb.samplePosed[k] = new Vector3f[limb.samples[k].length];
                for (int i = 0; i < limb.samplePosed[k].length; i++) limb.samplePosed[k][i] = new Vector3f();
                limb.share[k] = kind.stiffness + (1 - kind.stiffness) * (k + 1) / n;
                limb.turns[k] = new Matrix4f(); limb.joints[k] = new Vector3f(); limb.posed[k] = new Vector3f();
                for (int p : segments.get(k)) Arrays.fill(result.owner, starts[p], starts[p] + counts[p], result.limbs.size() << 8 | k);
            }
            result.limbs.add(limb);
        }
        return result.limbs.isEmpty() ? null : result;
    }
    private static Vector3f centre(float[] rest, int start, int count) {
        var sum = new Vector3f();
        for (int v = start; v < start + count; v++) sum.add(rest[v * 8], rest[v * 8 + 1], rest[v * 8 + 2]);
        return sum.div(count);
    }

    /** Leave every limb as posed. */
    public void clear() {
        any = false;
        for (int i = 0; i < limbs.size(); i++) { limbs.get(i).turned = false; limbs.get(i).whole = 0; }
    }

    /**
     * Turn each limb for this frame. {@code world} holds the final bone transforms, {@code toWall} takes posed model units to
     * the faces' frame (body axis at the origin, y above the feet), and {@code busy} names the kinds that have hold of
     * something this frame and so stay as posed.
     */
    public void solve(Skinner skin, Matrix4f[] world, Matrix4f toWall, List<Face> faces, Predicate<String> busy) {
        clear();
        if (faces.isEmpty()) return;
        for (int l = 0; l < limbs.size(); l++) {
            var limb = limbs.get(l);
            if (busy.test(limb.kind.id)) { limb.whole = 1; continue; }
            if (limb.kind.works) limb.whole = out(skin, world, limb);
            int n = limb.samples.length;
            var posed = limb.samplePosed;
            for (int k = 0; k < n; k++) {
                limb.posed[k].zero();
                for (int i = 0; i < posed[k].length; i++) {
                    skin.skin(limb.samples[k][i], posed[k][i]);
                    limb.posed[k].add(posed[k][i]);
                }
                limb.posed[k].div(posed[k].length);
            }
            var hinge = bones[limb.bone];
            world[limb.bone].transformPosition(limb.joints[0].set(hinge.x, hinge.y, hinge.z));
            for (int k = 1; k < n; k++) limb.joints[k].set(limb.posed[k - 1]).add(limb.posed[k]).mul(.5f);
            axis.set(limb.kind.x, limb.kind.y * limb.side, limb.kind.z * limb.side);
            if (hinge.parent >= 0) world[hinge.parent].transformDirection(axis);
            axis.normalize();
            float degrees = 0;
            if (limb.kind.curl > 0) {
                // Each face can wind the tail independently, so a closer face cannot unwind a curl made by another face.
                for (int f = 0; f < faces.size(); f++) degrees = Math.max(degrees, angle(limb, toWall, faces, f, f + 1));
            } else degrees = angle(limb, toWall, faces, 0, faces.size());
            if (degrees == 0) continue;
            turn(limb, degrees);
            limb.turned = any = true;
        }
    }

    /** How far a limb is held out of the way it hangs on its body, 0 to 1. */
    private float out(Skinner skin, Matrix4f[] world, Limb limb) {
        var hinge = bones[limb.bone];
        world[limb.bone].transformPosition(point.set(hinge.x, hinge.y, hinge.z));
        skin.skin(limb.end, carried);
        carried.sub(point);
        axis.set(limb.hang);
        if (hinge.parent >= 0) world[hinge.parent].transformDirection(axis);
        return Clips.smooth(((float)Math.toDegrees(axis.angle(carried)) - SWAY) / (OUT - SWAY));
    }

    /** Find the least useful turn, then add the curl for the clearance gained. */
    private float angle(Limb limb, Matrix4f toWall, List<Face> faces, int from, int to) {
        float rest = reach(limb, false, toWall, faces, from, to, Float.POSITIVE_INFINITY);
        if (rest <= SLACK) return 0;
        float best = rest;
        for (int step = 1; step <= STEPS; step++) {
            turn(limb, limb.kind.limit * step / STEPS);
            best = Math.min(best, reached[step] = reach(limb, true, toWall, faces, from, to, Float.POSITIVE_INFINITY));
        }
        float allowed = Math.max(0, best) + SLACK;
        if (rest <= allowed) return 0;
        int first = 1;
        while (reached[first] > allowed) first++;
        float low = limb.kind.limit * (first - 1) / STEPS, high = limb.kind.limit * first / STEPS;
        for (int i = 0; i < 6; i++) {
            float middle = (low + high) / 2;
            turn(limb, middle);
            if (reach(limb, true, toWall, faces, from, to, allowed) > allowed) low = middle; else high = middle;
        }
        float gained = rest - Math.max(0, best) - SLACK;
        return Math.max(Math.min(high, gained * GAIN), Math.min(limb.kind.limit, gained * limb.kind.curl));
    }
    /** Segment transforms in posed model space for one turn of the tip (degrees). */
    private void turn(Limb limb, float degrees) {
        carried.set(limb.joints[0]);
        for (int k = 0; k < limb.turns.length; k++) {
            var joint = limb.joints[k];
            limb.turns[k].translation(carried).rotate((float)Math.toRadians(degrees * limb.share[k]), axis).translate(-joint.x, -joint.y, -joint.z);
            if (k + 1 < limb.turns.length) limb.turns[k].transformPosition(carried.set(limb.joints[k + 1]));
        }
    }
    /** Distance past the selected faces in blocks, at most zero when clear. */
    private float reach(Limb limb, boolean turned, Matrix4f toWall, List<Face> faces, int from, int to, float limit) {
        var posed = limb.samplePosed;
        float past = -Float.MAX_VALUE;
        for (int k = 0; k < posed.length; k++) for (var sample : posed[k]) {
            point.set(sample);
            if (turned) limb.turns[k].transformPosition(point);
            toWall.transformPosition(point);
            for (int i = from; i < to; i++) {
                var face = faces.get(i);
                if (point.y >= face.low && point.y <= face.high) {
                    past = Math.max(past, face.x * point.x + face.z * point.z - face.distance);
                    if (past > limit) return past;
                }
            }
        }
        return past;
    }

    /** How far this part keeps its shape at a face instead of being pressed onto it, 0 to 1: it is held out, or has hold of something. */
    public float whole(String part) {
        var limb = parts.get(part);
        return limb == null ? 0 : limb.whole;
    }

    /** Whether any limb turned this frame. */
    public boolean turned() { return any; }
    /** Move one posed vertex (model units) with its limb's turn. */
    public void apply(int index, Vector3f target) {
        int code = owner[index];
        if (code < 0) return;
        var limb = limbs.get(code >> 8);
        if (limb.turned) limb.turns[code & 255].transformPosition(target);
    }

    /** The share of its horizontal offset from the body axis a point keeps so that it lies on the free side of every face
     *  at its height. Triangles whose corners share the same height band stay clear between their corners as well. */
    public static float press(List<Face> faces, float side, float height, float front) {
        float fraction = 1;
        for (int i = 0; i < faces.size(); i++) {
            var face = faces.get(i);
            if (height < face.low || height > face.high) continue;
            float toward = face.x * side + face.z * front;
            if (toward > face.distance) fraction = Math.min(fraction, face.distance / toward);
        }
        return fraction;
    }
}
