package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.IntPredicate;
import org.joml.Intersectionf;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The hooded oilcloth raincoat: a hood over the back hair and crown whose opening stands just behind the sidelocks, its cape edge falling
 * over a flared skirt that reaches almost to the ground and closes under the mouth with a wooden peg. Pure geometry with no Minecraft
 * imports, shared by the client and the offline previews and checks.
 *
 * <p>The coat is wrapped anew round every posed frame, in the body's own root frame so that it leans, turns and squashes with it: the
 * posed skin and the hair behind the opening give one supporting plane per direction, and every point of the cloth lies on the planes'
 * common surface, {@link #PAD} outside all of them. Nothing under the coat can therefore come through it. What does not belong under it
 * stays outside: bangs, headbands and ears stand in the opening, hats sit on the hood, sidelocks and braids hang over the skirt
 * ({@link #clear}), a ribbon on the back of the head is carried out onto the hood, tails and wings reach through.</p>
 *
 * <p>All lengths are model units (16 per block) of the standard round body; other bodies scale them by their width.</p>
 */
public final class RaincoatShell {
    /** One mesh part of the model: its vertices, whether it is worn headwear, and whether it is an anatomy part. */
    public record Part(String name, int start, int count, boolean accessory, boolean anatomy) {}

    /** Floats per triangle in {@link #vertices()}: 3 corners of (x, y, z, u, v, nx, ny, nz). */
    public static final int TRIANGLE = 24;
    /** Width and height of the texture sheet the coordinates address (textures/misc/raincoat_wear.png). */
    public static final int SHEET = 64;

    /** Clearance of the cloth from everything under it, and from the crown under a hat, which sits on the hood. */
    static final float PAD = .5f, PAD_UNDER_HAT = .18f;
    /** The opening's plane from the body's middle towards the front, as a share of the half depth: just behind the sidelocks. */
    private static final float OPENING = .56f;
    /** Hair that reaches less than this share of the half depth behind the opening, or lies in good part before it, hangs outside over the coat. */
    private static final float FRONT_HAIR = .17f;
    private static final float STANDARD_HALF_WIDTH = 6.4f;
    /** Front edge under the middle of the mouth card, and the cape edge above the front edge. */
    private static final float CHIN = .72f, CAPE = 3.0f;
    private static final float HEM = .34f, HEM_BAND = .55f;
    private static final float CAPE_DROP = .95f, CAPE_OUT = .42f, CAPE_TRIM = .32f;
    private static final float BAND_WIDTH = .85f, BAND_THICK = .26f;
    /** How far the skirt stands out at the hem at the front and round the sides and back, and the depth of its folds there. */
    private static final float FLARE_FRONT = .3f, FLARE = 1.05f, FOLD = .17f;
    /** Height of the hood's point behind the crown (no hat on it). */
    private static final float PEAK = 1.5f;

    private static final int AZIMUTHS = 24, ELEVATIONS = 6, NORMALS = AZIMUTHS * ELEVATIONS + 1;
    private static final float[] NX = new float[NORMALS], NY = new float[NORMALS], NZ = new float[NORMALS];
    static {
        for (int e = 0, k = 0; e < ELEVATIONS; e++) for (int a = 0; a < AZIMUTHS; a++, k++) {
            double up = Math.toRadians(e * 15), round = 2 * Math.PI * a / AZIMUTHS;
            NX[k] = (float) (Math.cos(up) * Math.sin(round)); NY[k] = (float) Math.sin(up); NZ[k] = (float) (-Math.cos(up) * Math.cos(round));
        }
        NY[NORMALS - 1] = 1;
    }

    /** Hood grid: arches from the right side over the crown to the left, rows from the opening to the middle and on round the back. */
    private static final int ARCH = 24, SLICES = 4, ROUND = 12, ROWS = SLICES + ROUND + 1;
    /** Skirt columns: across the front between the ends of the opening (shares of its angle), then round the back. */
    private static final float[] FRONT = {-1, -.94f, -.88f, -.81f, -.72f, -.5f, -.25f, 0, .25f, .5f, .72f, .81f, .88f, .94f, 1};
    private static final int BACK = 32, COLUMNS = FRONT.length + BACK - 1, FALLS = 6;
    /** Heights at which a sidelock's way out over the cloth is found, up to where it leaves its root, how deep it may lie in the cloth (at least, and as a share of its thickness), and the way it goes (x, z; right side). */
    private static final int LIFTS = 16;
    private static final float LIFT_TOP = 3.6f, LOCK_SINK = .4f, LOCK_HALF = .55f, OUT_X = .89f, OUT_Z = -.45f;

    // texture sheet rectangles in texels {x, y, w, h}
    private static final float[] HOOD_UV = {0, 0, 36, 32}, SKIRT_UV = {0, 32, 64, 16}, BAND_UV = {40, 0, 24, 4}, INSIDE_UV = {40, 8, 8, 8},
            PEG_UV = {48, 8, 8, 8}, LOOP_UV = {56, 8, 8, 8}, HEM_UV = {0, 48, 64, 4};

    /** A wrapped point: a vertex, or the place where an edge between two of them crosses the opening's plane. */
    private record Point(int a, int b, float share) {}
    /** A covered part: its points behind the opening's plane, and those the pose may carry back behind it. */
    private record Wrapped(int part, Point[] points, Point[] ahead) {}

    private final List<Part> parts;
    private final List<Wrapped> wrapped = new ArrayList<>();
    private final int[] bodyPoints, mouthPoints;
    /** Per vertex: 1 and 2 the sidelocks and braids hanging over the coat on the right and left, 3 an ornament carried out onto the hood, 0 left alone. */
    private final byte[] over;
    private final int[] ornamentParts;
    private final int[][] ornamentPoints;
    /** Headwear that rests on the crown, by part. */
    private final boolean crownWorn;
    /** The sidelocks' points nearest the body, and the underside of a wide brim. */
    private final int[] lockPoints, hatPoints;

    // the current frame, in the root frame
    private final float[] plane = new float[NORMALS], bare = new float[NORMALS], flesh = new float[NORMALS], ahead = new float[NORMALS];
    private final Matrix4f toWorld = new Matrix4f(), toRoot = new Matrix4f();
    private float unit, floor, axisX, axisZ, bottom, opening, cape, chin, hem, openingAngle, shift, ceiling;
    private boolean built;
    private final float[][] lift = new float[2][LIFTS + 1], shallow = new float[2][LIFTS + 1];
    private final Vector3f[][] hood = grid(ROWS, ARCH + 1), hoodNormal = grid(ROWS, ARCH + 1);
    private final Vector3f[][] skirt = grid(FALLS, COLUMNS), skirtNormal = grid(FALLS, COLUMNS);
    private final float[] angles = new float[COLUMNS], tops = new float[COLUMNS];
    private float[] mesh = new float[2400 * TRIANGLE];
    private int length, cloth;
    private final Vector3f p = new Vector3f(), q = new Vector3f(), n = new Vector3f(), e1 = new Vector3f(), e2 = new Vector3f();

    private static Vector3f[][] grid(int rows, int columns) {
        var out = new Vector3f[rows][columns];
        for (var row : out) for (int i = 0; i < columns; i++) row[i] = new Vector3f();
        return out;
    }

    /** Chooses once, on the rest mesh ({@code stride} floats per vertex), which vertices can touch the cloth and which hang over it. */
    public RaincoatShell(float[] rest, int stride, List<Part> parts) {
        this.parts = List.copyOf(parts);
        over = new byte[rest.length / stride];
        float[] box = {Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE};
        for (var part : parts) if (LeashRing.bodySurface(part.name)) grow(box, rest, stride, part);
        float middle = (box[4] + box[5]) / 2, half = (box[5] - box[4]) / 2, plane = middle - OPENING * half;
        float low = box[2] + (box[3] - box[2]) * .45f;
        var body = new ArrayList<Integer>();
        var locks = new ArrayList<Integer>();
        var mouth = new ArrayList<Integer>();
        var ornaments = new ArrayList<Integer>();
        var ornamentVertices = new ArrayList<int[]>();
        float[] crown = {Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE};
        for (int index = 0; index < parts.size(); index++) {
            var part = parts.get(index);
            if (part.name.equals("face_mouth")) for (int i = part.start; i < part.start + part.count; i++) mouth.add(i);
            if (part.anatomy || part.name.startsWith("face_") || part.name.contains("puff")) continue;
            if (LeashRing.bodySurface(part.name) || Belly.rearMark(part.name) || part.name.contains("rump")) {
                int[] points = corners(rest, stride, part, Float.MAX_VALUE);
                wrapped.add(new Wrapped(index, Arrays.stream(points).mapToObj(i -> new Point(i, i, 0)).toArray(Point[]::new), new Point[0]));
                if (LeashRing.bodySurface(part.name)) for (int i : points) body.add(i);
            } else if (part.accessory) {
                grow(crown, rest, stride, part);
                ornaments.add(index);
                float far = 0;
                for (int i = part.start; i < part.start + part.count; i++) far += rest[i * stride + 2] / part.count;
                if (far > plane) ornamentVertices.add(corners(rest, stride, part, .1f)); else ornamentVertices.add(new int[0]);
            } else if (!limb(part.name)) {
                float[] own = {Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE};
                grow(own, rest, stride, part);
                int before = 0;
                for (int i = part.start; i < part.start + part.count; i++) if (rest[i * stride + 2] < plane) before++;
                if (own[5] < plane + FRONT_HAIR * half || own[5] < plane + .4f * half && before * 3 > part.count) {
                    if (own[2] > low && !part.name.contains("lock")) continue; // bangs
                    Arrays.fill(over, part.start, part.start + part.count, (byte) (own[0] + own[1] > 0 ? 1 : 2));
                    for (int i : corners(rest, stride, part, Float.MAX_VALUE)) locks.add(i);
                } else wrapped.add(new Wrapped(index, extremes(rest, stride, part, plane, true), extremes(rest, stride, part, plane, false)));
            }
        }
        // Headwear over the middle of the head is a hat; a ribbon at the back or a band at the front leaves the crown bare.
        crownWorn = crown[0] < 0 && crown[1] > 0 && crown[4] < middle && crown[5] > middle && crown[3] > box[3];
        if (!crownWorn) for (int i = 0; i < ornaments.size(); i++) if (ornamentVertices.get(i).length > 0) {
            var part = parts.get(ornaments.get(i));
            Arrays.fill(over, part.start, part.start + part.count, (byte) 3);
        }
        // where a brim wider than the hood begins (a cap simply sits on the hood)
        float under = Float.MAX_VALUE;
        var lowest = new ArrayList<Integer>();
        if (crownWorn) for (var part : parts) if (part.accessory) {
            float[] own = {Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE};
            grow(own, rest, stride, part);
            if (own[0] >= 0 || own[1] <= 0 || own[4] >= middle || own[5] <= middle || own[1] < 1.3f * box[1] || own[2] >= under) continue;
            under = own[2]; lowest.clear();
            for (int i : corners(rest, stride, part, Float.MAX_VALUE)) if (rest[i * stride + 1] < under + .05f) lowest.add(i);
        }
        hatPoints = lowest.stream().mapToInt(Integer::intValue).toArray();
        lockPoints = locks.stream().mapToInt(Integer::intValue).toArray();
        ornamentParts = crownWorn ? new int[0] : ornaments.stream().mapToInt(Integer::intValue).toArray();
        ornamentPoints = ornamentVertices.toArray(int[][]::new);
        bodyPoints = body.stream().distinct().mapToInt(Integer::intValue).toArray();
        mouthPoints = mouth.stream().mapToInt(Integer::intValue).toArray();
    }

    /** Ears, tails and wings reach out of the coat. */
    static boolean limb(String name) {
        return !name.contains("lock") && (name.contains("_ear") || name.contains("_tail") || name.contains("wing") || name.contains("membrane") || name.contains("crystal"));
    }

    private static void grow(float[] box, float[] rest, int stride, Part part) {
        for (int i = part.start; i < part.start + part.count; i++) for (int c = 0; c < 3; c++) {
            float v = rest[i * stride + c];
            box[c * 2] = Math.min(box[c * 2], v); box[c * 2 + 1] = Math.max(box[c * 2 + 1], v);
        }
    }

    /** The part's farthest points behind the plane in every direction, with its cut along the plane among them; or those before it. */
    private static Point[] extremes(float[] rest, int stride, Part part, float plane, boolean behind) {
        var points = new ArrayList<Point>();
        var seen = new HashSet<Long>();
        for (int first = part.start; first < part.start + part.count; first += 3) for (int c = 0; c < 3; c++) {
            int a = first + c, b = first + (c + 1) % 3;
            float za = rest[a * stride + 2], zb = rest[b * stride + 2];
            if (za >= plane == behind && seen.add(place(rest, stride, a))) points.add(new Point(a, a, 0));
            if (behind && za < plane != zb < plane) points.add(new Point(a, b, (plane - za) / (zb - za)));
        }
        var kept = new ArrayList<Point>();
        for (int k = 0; k < NORMALS; k++) {
            Point best = null; float far = -Float.MAX_VALUE;
            for (var point : points) {
                float along = 0;
                for (int c = 0; c < 3; c++) {
                    float va = rest[point.a * stride + c], vb = rest[point.b * stride + c], v = va + (vb - va) * point.share;
                    along += v * (c == 0 ? NX[k] : c == 1 ? NY[k] : NZ[k]);
                }
                if (along > far) { far = along; best = point; }
            }
            if (best != null && !kept.contains(best)) kept.add(best);
        }
        return kept.toArray(Point[]::new);
    }

    /** Vertices at one place share a key. */
    private static long place(float[] rest, int stride, int vertex) {
        return (Math.round(rest[vertex * stride] * 50) * 100003L + Math.round(rest[vertex * stride + 1] * 50)) * 100003L + Math.round(rest[vertex * stride + 2] * 50);
    }

    /** The part's distinct corners within {@code depth} of its foremost one. */
    private static int[] corners(float[] rest, int stride, Part part, float depth) {
        float front = Float.MAX_VALUE;
        for (int i = part.start; i < part.start + part.count; i++) front = Math.min(front, rest[i * stride + 2]);
        var out = new ArrayList<Integer>();
        var seen = new HashSet<Long>();
        for (int i = part.start; i < part.start + part.count; i++) if (rest[i * stride + 2] - front < depth && seen.add(place(rest, stride, i))) out.add(i);
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    // ---- one frame -------------------------------------------------------------------------------------------------------

    /**
     * Wraps the coat round the posed body. {@code skin} gives posed vertices in model units, {@code root} the body's root bone, {@code
     * shown} which parts (by index) are drawn, {@code prop} that a separate hat model sits on the head. False when there is no body.
     */
    public boolean build(LeashRing.Skin skin, Matrix4f root, IntPredicate shown, boolean prop) {
        built = false; length = 0;
        toWorld.set(root); toRoot.set(root).invert();
        float x0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, z0 = x0, z1 = x1, y0 = x0, y1 = x1;
        floor = Float.MAX_VALUE;
        for (int i : bodyPoints) {
            skin.position(i, p); floor = Math.min(floor, p.y); toRoot.transformPosition(p);
            x0 = Math.min(x0, p.x); x1 = Math.max(x1, p.x); y0 = Math.min(y0, p.y); y1 = Math.max(y1, p.y); z0 = Math.min(z0, p.z); z1 = Math.max(z1, p.z);
        }
        if (bodyPoints.length < 3 || x1 - x0 < .01f || !Float.isFinite(x1 - x0)) return false;
        unit = (x1 - x0) / 2 / STANDARD_HALF_WIDTH; axisX = (x0 + x1) / 2; axisZ = (z0 + z1) / 2; bottom = y0;
        opening = axisZ - OPENING * (z1 - z0) / 2;

        boolean hat = prop;
        if (crownWorn) for (int i = 0; i < parts.size() && !hat; i++) hat = parts.get(i).accessory && shown.test(i);
        Arrays.fill(bare, -Float.MAX_VALUE); Arrays.fill(flesh, -Float.MAX_VALUE); Arrays.fill(ahead, -Float.MAX_VALUE);
        for (var part : wrapped) if (shown.test(part.part)) for (var point : part.points) {
            skin.position(point.a, p);
            if (point.b != point.a) { skin.position(point.b, q); p.lerp(q, point.share); }
            toRoot.transformPosition(p);
            cover(bare);
            boolean body = LeashRing.bodySurface(parts.get(part.part).name);
            if (body) cover(flesh);
            // side hair that a sway of the hips brings round to the front comes under the front cloth there
            if (body || p.z < opening + .5f * unit && p.y < y0 + .5f * (y1 - y0)) cover(ahead);
        }
        for (var part : wrapped) if (shown.test(part.part)) for (var point : part.ahead) {
            skin.position(point.a, p);
            if (toRoot.transformPosition(p).z >= opening - .8f * unit) cover(bare);
            if (p.y < y0 + .45f * (y1 - y0)) cover(ahead);
        }
        float top = hat ? PAD_UNDER_HAT : PAD;
        for (int k = 0; k < NORMALS; k++) plane[k] = bare[k] + (PAD + (top - PAD) * NY[k] * NY[k]) * unit;

        float mouth = 0;
        for (int i : mouthPoints) { skin.position(i, p); mouth += toRoot.transformPosition(p).y / mouthPoints.length; }
        hem = y0 + HEM * unit;
        chin = Math.max(hem + .8f * unit, mouth - CHIN * unit); cape = chin + CAPE * unit;
        float side = across(plane, 0, opening);
        openingAngle = (float) Math.atan2(side, axisZ - opening);
        ceiling = Float.MAX_VALUE;
        if (hat && !prop && hatPoints.length > 0) {
            for (int i : hatPoints) { skin.position(i, p); ceiling = Math.min(ceiling, toRoot.transformPosition(p).y + .05f * unit); }
        }
        buildHood(hat);
        buildSkirt();
        ornaments(skin, shown);
        locks(skin);
        built = true;
        emit();
        return true;
    }

    /** Moves the planes out over the point {@code p}. */
    private void cover(float[] planes) { for (int k = 0; k < NORMALS; k++) planes[k] = Math.max(planes[k], NX[k] * p.x + NY[k] * p.y + NZ[k] * p.z); }
    /** Distance from the point to the cloth along a direction. */
    private static float reach(float[] planes, float px, float py, float pz, float dx, float dy, float dz) {
        float best = Float.MAX_VALUE;
        for (int k = 0; k < NORMALS; k++) {
            float toward = NX[k] * dx + NY[k] * dy + NZ[k] * dz;
            if (toward > .02f) best = Math.min(best, (planes[k] - NX[k] * px - NY[k] * py - NZ[k] * pz) / toward);
        }
        return Math.max(0, best);
    }
    /** Half width of the cloth at the cape's height on the cross plane at z, on the right (angle 0) or round the arch. */
    private float across(float[] planes, float angle, float z) {
        return reach(planes, axisX, cape, z, (float) Math.cos(angle), (float) Math.sin(angle), 0);
    }
    /** Horizontal radius of the wrap at a height and an angle from the front (positive towards +x). */
    private float radius(float[] planes, float angle, float y) {
        return reach(planes, axisX, y, axisZ, (float) Math.sin(angle), 0, (float) -Math.cos(angle));
    }

    /** Horizontal radius of the skirt's cloth before its flare: close to the cheeks at the front, over the hair from the opening's ends on. */
    private float skirtRadius(float angle, float y) {
        float share = Math.abs(angle) / openingAngle;
        if (share >= 1) return radius(plane, angle, y);
        float near = radius(ahead, angle, y) + PAD * unit, t = Math.clamp((share - .88f) / .12f, 0f, 1f);
        return t <= 0 ? near : Math.max(near, near + (radius(plane, angle, y) - near) * t * t * (3 - 2 * t));
    }

    /** Height of the front edge at an angle from the front: flat under the mouth, climbing beside the cheeks to the opening's ends. */
    private float edge(float angle) {
        float t = Math.clamp((Math.abs(angle) / openingAngle - .74f) / .26f, 0f, 1f);
        return chin + (cape - chin) * t * t * (3 - 2 * t);
    }
    private float flare(float angle, float y) {
        float top = edge(angle), t = Math.clamp((top - y) / (top - hem), 0f, 1f), away = Math.abs(angle) - openingAngle;
        // close at the cheeks, where the sidelocks hang, wide and in folds round the sides and the back
        float wide = Math.clamp((away + .1f) / .8f, 0f, 1f), folds = away < 0 ? 0 : FOLD * (float) Math.cos(away / (Math.PI - openingAngle) * Math.PI * 9);
        return (FLARE_FRONT + (FLARE - FLARE_FRONT) * wide * wide * (3 - 2 * wide) + folds) * (float) Math.pow(t, 1.4) * unit;
    }

    private void buildHood(boolean hat) {
        float middle = axisZ + .2f * (axisZ - opening);
        for (int r = 0; r < ROWS; r++) for (int i = 0; i <= ARCH; i++) {
            float angle = (float) Math.PI * i / ARCH, c = (float) Math.cos(angle), s = (float) Math.sin(angle);
            var out = hood[r][i];
            if (r <= SLICES) {
                float z = opening + (middle - opening) * r / SLICES, d = across(plane, angle, z);
                out.set(axisX + c * d, cape + s * d, z);
            } else {
                float turn = (float) Math.PI / 2 * (r - SLICES) / ROUND, a = (float) Math.cos(turn), b = (float) Math.sin(turn);
                float d = reach(plane, axisX, cape, middle, c * a, s * a, b);
                out.set(axisX + c * a * d, cape + s * a * d, middle + b * d);
            }
        }
        // under a hat the hood tucks in beneath its brim instead of coming up through it
        for (var row : hood) for (var v : row) v.y = Math.min(v.y, Math.max(ceiling, cape));
        if (!hat) {
            float crown = cape + across(plane, (float) Math.PI / 2, axisZ), at = axisZ + 1.6f * unit;
            for (var row : hood) for (var v : row) {
                float dx = (v.x - axisX) / (2.6f * unit), dy = (v.y - crown) / (3.2f * unit), dz = (v.z - at) / (2.8f * unit);
                float w = (float) Math.exp(-(dx * dx + dy * dy + dz * dz));
                v.y += PEAK * unit * w; v.z += .55f * PEAK * unit * w;
            }
        }
        normals(hood, hoodNormal);
    }

    private void buildSkirt() {
        int front = FRONT.length;
        for (int i = 0; i < COLUMNS; i++)
            angles[i] = i < front ? FRONT[i] * openingAngle : openingAngle + (float) (2 * Math.PI - 2 * openingAngle) * (i - front + 1) / BACK;
        for (int i = 0; i < COLUMNS; i++) {
            float a = angles[i] > Math.PI ? angles[i] - (float) (2 * Math.PI) : angles[i];
            tops[i] = edge(a);
            for (int k = 0; k < FALLS; k++) point(a, tops[i] + (hem - tops[i]) * k / (FALLS - 1), 0, skirt[k][i]);
        }
        normals(skirt, skirtNormal);
    }
    /** A point of the skirt's cloth, standing {@code lift} off it. */
    private Vector3f point(float angle, float y, float lift, Vector3f out) {
        float r = skirtRadius(angle, y) + flare(angle, y) + lift;
        return out.set(axisX + (float) Math.sin(angle) * r, y, axisZ - (float) Math.cos(angle) * r);
    }

    private void normals(Vector3f[][] grid, Vector3f[][] out) {
        int rows = grid.length, columns = grid[0].length;
        for (int r = 0; r < rows; r++) for (int c = 0; c < columns; c++) {
            e1.set(grid[Math.min(rows - 1, r + 1)][c]).sub(grid[Math.max(0, r - 1)][c]);
            e2.set(grid[r][Math.min(columns - 1, c + 1)]).sub(grid[r][Math.max(0, c - 1)]);
            var normal = e1.cross(e2, out[r][c]);
            n.set(grid[r][c]).sub(axisX, cape - 2 * unit, axisZ);
            if (normal.lengthSquared() < 1e-9f) normal.set(n);
            normal.normalize();
            if (normal.dot(n) < 0) normal.negate();
        }
    }

    // ---- what stays outside ----------------------------------------------------------------------------------------------

    /** A ribbon on the back of the head moves back as one piece until it lies on the hood. */
    private void ornaments(LeashRing.Skin skin, IntPredicate shown) {
        shift = 0;
        for (int i = 0; i < ornamentParts.length; i++) if (shown.test(ornamentParts[i])) for (int vertex : ornamentPoints[i]) {
            skin.position(vertex, p); toRoot.transformPosition(p);
            float exit = Float.MAX_VALUE;
            for (int k = 0; k < NORMALS; k++) {
                float inside = plane[k] - NX[k] * p.x - NY[k] * p.y - NZ[k] * p.z;
                if (inside < 0) { exit = 0; break; }
                if (NZ[k] > .3f) exit = Math.min(exit, inside / NZ[k]);
            }
            // with room for the badge pinned to its inner side
            if (exit > 0 && exit < 3 * unit) shift = Math.max(shift, exit + .4f * unit);
        }
    }

    /** How far each sidelock has to go out, height by height, for its innermost hair to lie on the cloth. */
    private void locks(LeashRing.Skin skin) {
        for (var side : lift) Arrays.fill(side, 0);
        for (var side : shallow) Arrays.fill(side, Float.MAX_VALUE);
        float step = (cape + LIFT_TOP * unit - bottom) / LIFTS;
        for (int vertex : lockPoints) {
            skin.position(vertex, p); toRoot.transformPosition(p);
            float angle = (float) Math.atan2(p.x - axisX, axisZ - p.z);
            if (p.y > cape + .6f * unit || p.z < opening - .5f * unit && p.y > edge(angle) + .2f * unit) continue;
            float x = p.x - axisX, z = p.z - axisZ, r = (float) Math.sqrt(x * x + z * z), y = Math.max(p.y, hem);
            float need = skirtRadius(angle, y) + flare(angle, y) + (BAND_THICK + (y > cape - CAPE_DROP * unit && p.z > opening ? CAPE_OUT : 0)) * unit - r;
            int side = over[vertex] - 1, at = Math.clamp((int) ((p.y - bottom) / step), 0, LIFTS - 1);
            if (r < 1e-4f) continue;
            need /= Math.max(.5f, (x * (side == 0 ? OUT_X : -OUT_X) + z * OUT_Z) / r);
            lift[side][at] = Math.max(lift[side][at], need); shallow[side][at] = Math.min(shallow[side][at], need);
        }
        // its inner half lies in the cloth, the outer half on it
        for (int side = 0; side < 2; side++) for (int k = 0; k < LIFTS; k++) if (lift[side][k] > 0)
            lift[side][k] = Math.clamp(lift[side][k] - Math.max(LOCK_SINK * unit, LOCK_HALF * (lift[side][k] - shallow[side][k])), 0, 2.5f * unit);
        // a lock slants out evenly from its root and never in again below: it hangs
        for (var side : lift) {
            float steepest = 0;
            for (int k = LIFTS - 1; k >= 0; k--) steepest = Math.max(steepest, Math.min(side[k] / (LIFTS - k), side[k] / (LIFTS * .55f)));
            for (int k = LIFTS - 1; k >= 0; k--) side[k] = Math.max(Math.max(side[k], side[k + 1]), Math.min(steepest * (LIFTS - k), side[0]));
        }
    }

    /** Whether {@link #clear} may move this vertex. */
    public boolean over(int vertex) { return vertex >= 0 && vertex < over.length && over[vertex] != 0; }

    /**
     * Moves a posed vertex (model units) of what hangs over the coat out onto the cloth: a sidelock or braid keeps its shape and bends
     * out from its root, a ribbon goes as one piece.
     */
    public void clear(int vertex, Vector3f posed) {
        if (!built || !over(vertex)) return;
        toRoot.transformPosition(posed);
        if (over[vertex] == 3) posed.z += shift;
        else {
            float at = (posed.y - bottom) / (cape + LIFT_TOP * unit - bottom) * LIFTS;
            if (at < LIFTS) {
                int side = over[vertex] - 1, k = Math.max(0, (int) at);
                float share = Math.clamp(at - k, 0f, 1f), out = lift[side][k] + (lift[side][k + 1] - lift[side][k]) * share;
                posed.x += (side == 0 ? OUT_X : -OUT_X) * out; posed.z += OUT_Z * out;
            }
        }
        toWorld.transformPosition(posed);
    }

    // ---- the mesh --------------------------------------------------------------------------------------------------------

    /** Triangles of the last {@link #build}, in model units; the first {@link #length()} floats are valid. */
    public float[] vertices() { return mesh; }
    public int length() { return length; }

    private void emit() {
        for (int r = 0; r + 1 < ROWS; r++) for (int i = 0; i < ARCH; i++)
            quad(HOOD_UV, hood[r][i], hoodNormal[r][i], i / (float) ARCH, r / (ROWS - 1f), hood[r][i + 1], hoodNormal[r][i + 1], (i + 1f) / ARCH, r / (ROWS - 1f),
                    hood[r + 1][i + 1], hoodNormal[r + 1][i + 1], (i + 1f) / ARCH, (r + 1f) / (ROWS - 1), hood[r + 1][i], hoodNormal[r + 1][i], i / (float) ARCH, (r + 1f) / (ROWS - 1));
        for (int i = 0; i < COLUMNS; i++) {
            int j = (i + 1) % COLUMNS;
            float u0 = share(i), u1 = share(j) > u0 ? share(j) : 1;
            for (int k = 0; k + 1 < FALLS; k++)
                quad(SKIRT_UV, skirt[k][i], skirtNormal[k][i], u0, k / (FALLS - 1f), skirt[k][j], skirtNormal[k][j], u1, k / (FALLS - 1f),
                        skirt[k + 1][j], skirtNormal[k + 1][j], u1, (k + 1f) / (FALLS - 1), skirt[k + 1][i], skirtNormal[k + 1][i], u0, (k + 1f) / (FALLS - 1));
        }
        cloth = length;
        for (int i = 0; i < COLUMNS; i++) {
            int j = (i + 1) % COLUMNS;
            hemBand(i, j, share(i), share(j) > share(i) ? share(j) : 1);
        }
        capeEdge();
        band();
        peg();
    }
    /** Share of the way round from the middle of the front. */
    private float share(int column) { return (float) (angles[column] / (2 * Math.PI) + 1) % 1; }

    private final Vector3f a = new Vector3f(), b = new Vector3f(), c = new Vector3f(), d = new Vector3f(), na = new Vector3f(), nb = new Vector3f();

    /** The hood's lower edge, falling over the skirt from the opening's right end round the back to its left end, with a lighter border. */
    private void capeEdge() {
        int count = 2 * ROWS - 1;
        for (int i = 0; i + 1 < count; i++) {
            var from = capePoint(i); var to = capePoint(i + 1);
            outward(from, na); outward(to, nb);
            float trim = CAPE_DROP - CAPE_TRIM, u0 = i / (count - 1f), u1 = (i + 1) / (count - 1f);
            lower(from, na, 0, a); lower(to, nb, 0, b); lower(to, nb, trim, c); lower(from, na, trim, d);
            quad(SKIRT_UV, a, na, .25f + u0 / 2, 0, b, nb, .25f + u1 / 2, 0, c, nb, .25f + u1 / 2, .3f, d, na, .25f + u0 / 2, .3f);
            lower(from, na, CAPE_DROP, a); lower(to, nb, CAPE_DROP, b);
            quad(BAND_UV, d, na, u0, 0, c, nb, u1, 0, b, nb, u1, 1, a, na, u0, 1);
            // its underside, back to the skirt
            float inner = .3f * unit;
            c.set(b).fma(-CAPE_OUT * unit, nb).add(0, inner, 0); d.set(a).fma(-CAPE_OUT * unit, na).add(0, inner, 0);
            quad(INSIDE_UV, a, na, 0, 0, b, nb, 1, 0, c, nb, 1, 1, d, na, 0, 1);
        }
    }
    private Vector3f capePoint(int i) { return i < ROWS ? hood[i][0] : hood[2 * ROWS - 2 - i][ARCH]; }
    private void outward(Vector3f from, Vector3f out) {
        out.set(from.x - axisX, 0, from.z - axisZ);
        if (out.lengthSquared() < 1e-8f) out.set(0, 0, 1);
        out.normalize();
    }
    /** A point of the cape's edge: it follows the skirt down, a layer of cloth and a little air outside it. */
    private void lower(Vector3f from, Vector3f out, float drop, Vector3f into) {
        float t = drop / CAPE_DROP, angle = (float) Math.atan2(from.x - axisX, axisZ - from.z), y = from.y - drop * unit;
        if (drop == 0) { into.set(from); return; }
        point(angle, y, CAPE_OUT * t * unit, into);
    }

    private void hemBand(int i, int j, float u0, float u1) {
        float up = hem + HEM_BAND * unit, thick = .1f * unit;
        float ai = wrap(angles[i]), aj = wrap(angles[j]);
        point(ai, Math.min(up, tops[i]), thick, a); point(aj, Math.min(up, tops[j]), thick, b); point(aj, hem, thick, c); point(ai, hem, thick, d);
        quad(HEM_UV, a, skirtNormal[FALLS - 1][i], u0, 0, b, skirtNormal[FALLS - 1][j], u1, 0, c, skirtNormal[FALLS - 1][j], u1, 1, d, skirtNormal[FALLS - 1][i], u0, 1);
        // the inside of the hem, seen when the body leaves the ground
        n.set(0, -1, 0);
        point(ai, hem + .35f * unit, -.5f * unit, a); point(aj, hem + .35f * unit, -.5f * unit, b);
        quad(INSIDE_UV, d, n, 0, 0, c, n, 1, 0, b, n, 1, 1, a, n, 0, 1);
    }
    private static float wrap(float angle) { return angle > Math.PI ? angle - (float) (2 * Math.PI) : angle; }

    /**
     * The turned-back border of the opening: along the arch of the hood, then down both cheeks and under the mouth, closing the gap between
     * the cloth and what is under it.
     */
    private void band() {
        float wide = BAND_WIDTH * unit, thick = BAND_THICK * unit, in = (PAD + .3f) * unit;
        for (int i = 0; i < ARCH; i++) {
            var p0 = hood[0][i]; var p1 = hood[0][i + 1];
            na.set(p0.x - axisX, p0.y - cape, 0).normalize(); nb.set(p1.x - axisX, p1.y - cape, 0).normalize();
            float u0 = i / (float) ARCH, u1 = (i + 1f) / ARCH;
            c.set(p1).fma(thick, nb).add(0, 0, -.1f * unit); d.set(p0).fma(thick, na).add(0, 0, -.1f * unit);
            a.set(p0).fma(thick, na).add(0, 0, wide); b.set(p1).fma(thick, nb).add(0, 0, wide);
            quad(BAND_UV, a, na, u0, 0, b, nb, u1, 0, c, nb, u1, 1, d, na, u0, 1);
            n.set(0, 0, 1); e1.set(a).fma(-2 * thick, na); e2.set(b).fma(-2 * thick, nb);
            quad(INSIDE_UV, a, n, 0, 0, b, n, 1, 0, e2, n, 1, 1, e1, n, 0, 1);
            n.set(0, 0, -1); a.set(p0).fma(-in, na).add(0, 0, .05f * unit); b.set(p1).fma(-in, nb).add(0, 0, .05f * unit);
            quad(BAND_UV, d, n, u0, .25f, c, n, u1, .25f, b, n, u1, 1, a, n, u0, 1);
        }
        for (int i = 0; i + 1 < FRONT.length; i++) {
            float a0 = angles[i], a1 = angles[i + 1], u0 = (FRONT[i] + 1) / 2, u1 = (FRONT[i + 1] + 1) / 2;
            float deep = Math.min(wide, (Math.min(tops[i], tops[i + 1]) - hem) * .36f);
            na.set((float) Math.sin(a0), 0, (float) -Math.cos(a0)); nb.set((float) Math.sin(a1), 0, (float) -Math.cos(a1));
            point(a0, tops[i], thick, a); point(a1, tops[i + 1], thick, b); point(a1, tops[i + 1] - deep, thick, c); point(a0, tops[i] - deep, thick, d);
            quad(BAND_UV, a, na, u0, .25f, b, nb, u1, .25f, c, nb, u1, 1, d, na, u0, 1);
            n.set(0, -1, 0); point(a0, tops[i] - deep, -.02f * unit, e1); point(a1, tops[i + 1] - deep, -.02f * unit, e2);
            quad(INSIDE_UV, d, n, 0, 0, c, n, 1, 0, e2, n, 1, 1, e1, n, 0, 1);
            n.set(0, 1, 0); skin(a1, tops[i + 1], c); skin(a0, tops[i], d);
            // the border's width, then the cloth that tucks in against the cheeks
            float rim = 1.2f * thick; point(a0, tops[i], thick - rim, e1); point(a1, tops[i + 1], thick - rim, e2);
            quad(BAND_UV, a, n, u0, 0, b, n, u1, 0, e2, n, u1, .4f, e1, n, u0, .4f);
            quad(SKIRT_UV, e1, n, .05f + u0 / 10, .4f, e2, n, .05f + u1 / 10, .4f, c, n, .05f + u1 / 10, .9f, d, n, .05f + u0 / 10, .9f);
        }
    }

    /** The place on the bare skin just under the front edge, where the border tucks in. */
    private void skin(float angle, float y, Vector3f out) {
        y -= .1f * unit;
        float r = radius(flesh, angle, y) - 1.3f * unit; // the body narrows towards its sole
        out.set(axisX + (float) Math.sin(angle) * r, y, axisZ - (float) Math.cos(angle) * r);
    }

    /** The wooden peg that closes the front, held by a loop of cord on either side. */
    private void peg() {
        float y = (chin + hem) / 2 + .02f * unit, high = .32f * unit, half = .8f * unit;
        for (int side = -1; side <= 1; side += 2) {
            float from = side * .45f * unit, to = side * 1.8f * unit, r = skirtRadius(0, y);
            n.set(0, 0, -1);
            point(from / r, y + .12f * unit, .5f * unit, a); point(to / r, y + .12f * unit, .3f * unit, b);
            point(to / r, y - .12f * unit, .3f * unit, c); point(from / r, y - .12f * unit, .5f * unit, d);
            quad(LOOP_UV, a, n, 0, 0, b, n, 1, 0, c, n, 1, 1, d, n, 0, 1);
        }
        point(0, y, .28f * unit, p);
        float back = p.z, front = back - .5f * unit, x = axisX;
        box(x - half, x + half, y - high, y + high, front, back);
    }
    private void box(float x0, float x1, float y0, float y1, float z0, float z1) {
        n.set(0, 0, -1); quad(PEG_UV, a.set(x0, y1, z0), n, 0, 0, b.set(x1, y1, z0), n, 1, 0, c.set(x1, y0, z0), n, 1, 1, d.set(x0, y0, z0), n, 0, 1);
        n.set(0, 1, 0); quad(PEG_UV, a.set(x0, y1, z1), n, 0, 0, b.set(x1, y1, z1), n, 1, 0, c.set(x1, y1, z0), n, 1, .3f, d.set(x0, y1, z0), n, 0, .3f);
        n.set(0, -1, 0); quad(PEG_UV, a.set(x0, y0, z0), n, 0, .7f, b.set(x1, y0, z0), n, 1, .7f, c.set(x1, y0, z1), n, 1, 1, d.set(x0, y0, z1), n, 0, 1);
        n.set(-1, 0, 0); quad(PEG_UV, a.set(x0, y1, z1), n, 0, 0, b.set(x0, y1, z0), n, .2f, 0, c.set(x0, y0, z0), n, .2f, 1, d.set(x0, y0, z1), n, 0, 1);
        n.set(1, 0, 0); quad(PEG_UV, a.set(x1, y1, z0), n, .8f, 0, b.set(x1, y1, z1), n, 1, 0, c.set(x1, y0, z1), n, 1, 1, d.set(x1, y0, z0), n, .8f, 1);
    }

    private void quad(float[] uv, Vector3f p0, Vector3f n0, float u0, float v0, Vector3f p1, Vector3f n1, float u1, float v1,
                      Vector3f p2, Vector3f n2, float u2, float v2, Vector3f p3, Vector3f n3, float u3, float v3) {
        if (length + 2 * TRIANGLE > mesh.length) mesh = Arrays.copyOf(mesh, mesh.length * 2);
        vertex(uv, p0, n0, u0, v0); vertex(uv, p1, n1, u1, v1); vertex(uv, p2, n2, u2, v2);
        vertex(uv, p0, n0, u0, v0); vertex(uv, p2, n2, u2, v2); vertex(uv, p3, n3, u3, v3);
    }
    private final Vector3f outPoint = new Vector3f(), outNormal = new Vector3f();
    private void vertex(float[] uv, Vector3f at, Vector3f normal, float u, float v) {
        toWorld.transformPosition(outPoint.set(at)); toWorld.transformDirection(outNormal.set(normal)).normalize();
        mesh[length++] = outPoint.x;
        // cloth that would sink below the body's sole lies on the ground instead
        mesh[length++] = Math.max(outPoint.y, floor + .05f * unit); mesh[length++] = outPoint.z;
        // half a texel inside each rectangle, so neighbouring rectangles never bleed in
        mesh[length++] = (uv[0] + .5f + Math.clamp(u, 0f, 1f) * (uv[2] - 1)) / SHEET; mesh[length++] = (uv[1] + .5f + Math.clamp(v, 0f, 1f) * (uv[3] - 1)) / SHEET;
        mesh[length++] = outNormal.x; mesh[length++] = outNormal.y; mesh[length++] = outNormal.z;
    }

    // ---- check -----------------------------------------------------------------------------------------------------------

    /** The outermost vertices of the skin and hair that belong under the coat, as part index and vertex. */
    public void covered(IntPredicate shown, BiConsumer<Integer, Integer> out) {
        for (var part : wrapped) if (shown.test(part.part)) {
            for (var point : part.points) if (point.a == point.b) out.accept(part.part, point.a);
            for (var point : part.ahead) out.accept(part.part, point.a);
        }
    }
    /** Whether a posed point lies on or outside the bare skin and hair under the coat, below the cape, where only cloth can hide it. */
    public boolean offSkin(Vector3f posed) {
        var point = toRoot.transformPosition(new Vector3f(posed));
        float x = point.x - axisX, z = point.z - axisZ, angle = (float) Math.atan2(x, -z);
        return point.y < edge(angle) && point.y > hem && Math.sqrt(x * x + z * z) >= radius(bare, angle, point.y);
    }
    /** Whether this vertex hangs over the coat. */
    public boolean hanging(int vertex) { return over[vertex] == 1 || over[vertex] == 2; }

    /**
     * How far a posed point (model units) stands out of the drawn cloth of the last {@link #build}, negative under it, in units of the
     * standard body; NaN where no cloth covers it (the opening, below the hem, under a brim) or the ground presses the cloth against it.
     */
    public float outside(Vector3f posed) {
        if (posed.y < floor + (PAD + CAPE_OUT) * unit) return Float.NaN;
        var point = toRoot.transformPosition(new Vector3f(posed));
        float centre = Math.min(point.y, cape + 2 * unit);
        var from = new Vector3f(axisX, centre, axisZ);
        var ray = new Vector3f(point).sub(from);
        float far = ray.length(), best = Float.NaN;
        if (far < 1e-4f || point.z < opening && point.y > edge((float) Math.atan2(point.x - axisX, axisZ - point.z))) return Float.NaN;
        ray.div(far);
        toWorld.transformPosition(from); toWorld.transformDirection(ray);
        float scale = ray.length(); ray.div(scale);
        for (int i = 0; i < cloth; i += TRIANGLE) {
            if (point.y > ceiling - .3f * unit) return Float.NaN; // under the hat
            float hit = Intersectionf.intersectRayTriangle(from.x, from.y, from.z, ray.x, ray.y, ray.z, mesh[i], mesh[i + 1], mesh[i + 2],
                    mesh[i + 8], mesh[i + 9], mesh[i + 10], mesh[i + 16], mesh[i + 17], mesh[i + 18], 1e-7f) / scale;
            if (hit > 0 && !(hit <= best)) best = hit;
        }
        return (far - best) / unit;
    }
}
