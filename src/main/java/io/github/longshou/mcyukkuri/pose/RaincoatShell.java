package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.TreeSet;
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
 * <p>The coat lives with the body: it is cut on the straight body and bent with the very rings the skin rides ({@link ClothBend}). There
 * the posed skin and the hair behind the opening give one supporting plane per direction, and every point of the cloth lies on the planes'
 * common surface, {@link #PAD} outside all of them: nothing under the coat can come through it. The cloth itself keeps its length. Where
 * the body presses together the cloth to spare gathers in folds, where it stretches they smooth out and the hem rises a little; the hem
 * follows a little later than the body ({@link Swing}).</p>
 *
 * <p>What does not belong under it stays outside: bangs, headbands and ears stand in the opening, hats sit on the hood, sidelocks and braids
 * hang over the skirt ({@link #clear}), a ribbon on the back of the head is carried out onto the hood, tails and wings come out through
 * openings cut to them ({@link RaincoatTailor}).</p>
 *
 * <p>All lengths are model units (16 per block) of the standard round body; other bodies scale them by their width.</p>
 */
public final class RaincoatShell {
    /** One mesh part of the model: its vertices, whether it is worn headwear, and whether it is an anatomy part. */
    public record Part(String name, int start, int count, boolean accessory, boolean anatomy) {}

    /** Floats per triangle in {@link #vertices()}: 3 corners of (x, y, z, u, v, nx, ny, nz). */
    public static final int TRIANGLE = 24;
    /** Floats per quad in {@link Snapshot#quads}: 4 corners of (x, y, z, u, v, nx, ny, nz). */
    public static final int QUAD = 32;
    /** Model units per world block. */
    public static final float MODEL_UNITS_PER_BLOCK = 16f;
    /** Width and height of the texture sheet the coordinates address (textures/misc/raincoat_wear.png). */
    public static final int SHEET = 256;
    /**
     * Distance (blocks for scale 1) beyond which non-rigid cloth drift relative to the root bone drops below a pixel: at 1080p and 70 deg
     * vertical FOV, 1 model unit = 48.2 / d px, so at 16 blocks a 0.25-unit cloth shift is ~0.75 px (matching {@link HairLod#FULL}). Beyond
     * this distance the last wrapped shape rides the live root bone and re-wraps at {@link #FAR_REFRESH_SECONDS}.
     */
    public static final float FAR_DISTANCE = 16f;
    /** Seconds between internal cloth re-wraps beyond {@link #FAR_DISTANCE} (5 Hz, staggered per entity). */
    public static final double FAR_REFRESH_SECONDS = 0.2;

    /**
     * Cached model-space coat quads and lock/ornament clearance parameters for one wrapped pose. Reused across frames when the pose is
     * unchanged (zero rebuild, {@link #carry} null), or carried rigidly by the live root bone when far away ({@link #carry} non-null).
     */
    public static final class Snapshot {
        public float[] quads = new float[1200 * QUAD];
        /** How light each vertex of {@link #quads} is, 1 for plain cloth: the valleys of the folds lie in shade. */
        public float[] shades = new float[960 * 4];
        public int quadLength;
        public final Matrix4f toWorld = new Matrix4f(), toRoot = new Matrix4f();
        /** Non-null only on far-LOD bone-carried reuse: transforms cached model-space vertices into the live root frame. */
        public Matrix4f carry;
        /** The straight body's place in the pose at the height of the cape: what hangs or stands outside is moved in it. */
        final Matrix4f straight = new Matrix4f(), clearToWorld = new Matrix4f(), clearToRoot = new Matrix4f();
        /** By {@link RaincoatTailor#slot}: how far an organ's vertex moves to stay out of the coat. */
        float[] offsets = new float[0];
        float shift, bottom, cape, unit;
        final float[] lift0 = new float[LIFTS + 1], lift1 = new float[LIFTS + 1];
        boolean built;

        void ensureQuads(int needed) {
            if (needed > quads.length) {
                quads = Arrays.copyOf(quads, Math.max(needed, quads.length * 2));
            }
            if (shades.length < quads.length / 8) {
                int had = shades.length;
                shades = Arrays.copyOf(shades, quads.length / 8);
                Arrays.fill(shades, had, shades.length, 1);
            }
        }

        /** Uses this snapshot at the exact pose it was built for. */
        public void clearExact() {
            carry = null;
            clearToWorld.set(straight);
            clearToRoot.set(straight).invert();
        }

        /** Carries this cached shape and its hair/ribbon offsets rigidly with {@code currentRoot}. */
        public void bindCarry(Matrix4f currentRoot, Matrix4f carryOut) {
            carry = carryOut.set(currentRoot).mul(toRoot);
            clearToWorld.set(carry).mul(straight);
            clearToRoot.set(clearToWorld).invert();
        }
    }

    /** Clearance of the cloth from everything under it, and from the crown under a hat, which sits on the hood. */
    static final float PAD = .5f, PAD_UNDER_HAT = .18f;
    /** The opening's plane from the body's middle towards the front, as a share of the half depth: just behind the sidelocks. */
    private static final float OPENING = .56f;
    /** Hair that reaches less than this share of the half depth behind the opening, or lies in good part before it, hangs outside over the coat. */
    private static final float FRONT_HAIR = .17f;
    private static final float STANDARD_HALF_WIDTH = 6.4f;
    /** Front edge under the middle of the mouth card, and the cape edge above the front edge. */
    private static final float CHIN = .72f, CAPE = 3.0f;
    private static final float HEM = .34f;
    private static final float CAPE_DROP = .95f, CAPE_OUT = .42f;
    private static final float BAND_WIDTH = .7f, BAND_THICK = .22f;
    /** How far the skirt stands out at the hem at the front and round the sides and back. */
    private static final float FLARE_FRONT = .3f, FLARE = 1.05f;
    /** The hanging folds round the hem: how many, how deep on the resting body, and at most. */
    private static final int FOLDS = 8;
    private static final float FOLD = .2f, FOLD_MOST = .5f;
    /** The folds that lie across, where the body presses together: their length and depth at most on the skirt, and of the one over the cape's edge. */
    private static final float CREASE = 1.7f, CREASE_MOST = .3f, GATHER = 3f, GATHER_MOST = .42f;
    /** How far the hem rises at most when the body stretches out of the coat. */
    private static final float RISE = .25f;
    /** Height of the hood's point behind the crown (no hat on it). */
    private static final float PEAK = 1.5f;

    private static final int AZIMUTHS = 24, ELEVATIONS = 6, SIDE_NORMALS = AZIMUTHS * ELEVATIONS, NORMALS = SIDE_NORMALS + 1;
    private static final float[] NX = new float[NORMALS], NY = new float[NORMALS], NZ = new float[NORMALS];
    private static final float[] AZ_SIN = new float[AZIMUTHS], AZ_COS = new float[AZIMUTHS];
    private static final float[] EL_COS = new float[ELEVATIONS], EL_SIN = new float[ELEVATIONS];
    private static final float[] EL_INV_COS = new float[ELEVATIONS], EL_TAN = new float[ELEVATIONS];

    /** Hood grid: arches from the right side over the crown to the left, rows from the opening to the middle and on round the back. */
    static final int ARCH = 24, ROWS = 17;
    private static final int ARCH1 = ARCH + 1, SLICES = 4, ROUND = ROWS - SLICES - 1, HOOD_VERTS = ROWS * ARCH1;
    /** Skirt columns: across the front between the ends of the opening (shares of its angle), then round the back. */
    static final float[] FRONT = {-1, -.94f, -.88f, -.81f, -.72f, -.5f, -.25f, 0, .25f, .5f, .72f, .81f, .88f, .94f, 1};
    private static final int BACK = 32;
    static final int COLUMNS = FRONT.length + BACK - 1, FALLS = 8;
    private static final int SKIRT_VERTS = FALLS * COLUMNS;
    /** Heights at which a sidelock's way out over the cloth is found, up to where it leaves its root, how deep it may lie in the cloth (at least, and as a share of its thickness), and the way it goes (x, z; right side). */
    private static final int LIFTS = 16;
    private static final float LIFT_TOP = 3.6f, LOCK_SINK = .4f, LOCK_HALF = .55f, OUT_X = .89f, OUT_Z = -.45f;

    // Precomputed hood ray directions and active supporting plane lists (exact match to reach() with toward > .02f).
    private static final float[] HOOD_DX = new float[HOOD_VERTS], HOOD_DY = new float[HOOD_VERTS], HOOD_DZ = new float[HOOD_VERTS];
    private static final int[] HOOD_RAY_START = new int[HOOD_VERTS + 1];
    private static final byte[] HOOD_RAY_PLANE;
    private static final float[] HOOD_RAY_TOWARD;

    // Precomputed arch unit vectors for band().
    private static final float[] ARCH_COS = new float[ARCH1], ARCH_SIN = new float[ARCH1];

    static {
        for (int a = 0; a < AZIMUTHS; a++) {
            double round = 2 * Math.PI * a / AZIMUTHS;
            AZ_SIN[a] = (float) Math.sin(round);
            AZ_COS[a] = (float) Math.cos(round);
        }
        for (int e = 0; e < ELEVATIONS; e++) {
            double up = Math.toRadians(e * 15);
            EL_COS[e] = (float) Math.cos(up);
            EL_SIN[e] = (float) Math.sin(up);
            EL_INV_COS[e] = 1f / EL_COS[e];
            EL_TAN[e] = EL_SIN[e] / EL_COS[e];
            for (int a = 0; a < AZIMUTHS; a++) {
                int k = e * AZIMUTHS + a;
                NX[k] = EL_COS[e] * AZ_SIN[a];
                NY[k] = EL_SIN[e];
                NZ[k] = -EL_COS[e] * AZ_COS[a];
            }
        }
        NY[SIDE_NORMALS] = 1f;
        for (int i = 0; i <= ARCH; i++) {
            float angle = (float) Math.PI * i / ARCH;
            ARCH_COS[i] = (float) Math.cos(angle);
            ARCH_SIN[i] = (float) Math.sin(angle);
        }
        int totalActive = 0;
        byte[] tmpPlane = new byte[HOOD_VERTS * NORMALS];
        float[] tmpInv = new float[HOOD_VERTS * NORMALS];
        for (int r = 0; r < ROWS; r++) {
            float a = r <= SLICES ? 1f : (float) Math.cos((float) Math.PI / 2 * (r - SLICES) / ROUND);
            float b = r <= SLICES ? 0f : (float) Math.sin((float) Math.PI / 2 * (r - SLICES) / ROUND);
            for (int i = 0; i < ARCH1; i++) {
                int idx = r * ARCH1 + i;
                float dx = ARCH_COS[i] * a, dy = ARCH_SIN[i] * a, dz = b;
                HOOD_DX[idx] = dx;
                HOOD_DY[idx] = dy;
                HOOD_DZ[idx] = dz;
                HOOD_RAY_START[idx] = totalActive;
                int rayCount = 0;
                for (int k = 0; k < NORMALS; k++) {
                    float toward = NX[k] * dx + NY[k] * dy + NZ[k] * dz;
                    if (toward > .02f) {
                        tmpPlane[totalActive + rayCount] = (byte) k;
                        tmpInv[totalActive + rayCount] = toward;
                        rayCount++;
                    }
                }
                // Sort descending by toward so the first plane immediately tightens the bound in reachShifted.
                for (int a1 = 1; a1 < rayCount; a1++) {
                    byte kp = tmpPlane[totalActive + a1];
                    float kt = tmpInv[totalActive + a1];
                    int b1 = a1 - 1;
                    while (b1 >= 0 && tmpInv[totalActive + b1] < kt) {
                        tmpPlane[totalActive + b1 + 1] = tmpPlane[totalActive + b1];
                        tmpInv[totalActive + b1 + 1] = tmpInv[totalActive + b1];
                        b1--;
                    }
                    tmpPlane[totalActive + b1 + 1] = kp;
                    tmpInv[totalActive + b1 + 1] = kt;
                }
                totalActive += rayCount;
            }
        }
        HOOD_RAY_START[HOOD_VERTS] = totalActive;
        HOOD_RAY_PLANE = Arrays.copyOf(tmpPlane, totalActive);
        HOOD_RAY_TOWARD = Arrays.copyOf(tmpInv, totalActive);
    }

    /** A wrapped point: a vertex, or the place where an edge between two of them crosses the opening's plane. */
    private record Point(int a, int b, float share) {}

    private final List<Part> parts;
    private final boolean[] partAccessory;
    private final int[] wrappedPart, wrappedStart, wrappedCount, wrappedAheadStart, wrappedAheadCount;
    private final boolean[] wrappedIsBody;
    private final int[] ptA, ptB, aheadV;
    private final float[] ptShare;
    private final int[] bodyPoints, mouthPoints;
    /** Per vertex: 1 and 2 the sidelocks and braids hanging over the coat on the right and left, 3 an ornament carried out onto the hood, 0 left alone. */
    private final byte[] over;
    private final int[] ornamentPart, ornamentStart, ornamentCount, ornamentV;
    /** Headwear that rests on the crown, by part. */
    private final boolean crownWorn;
    /** The sidelocks' points nearest the body, and the underside of a wide brim. */
    private final int[] lockPoints, hatPoints;
    /** Distinct sorted model vertex indices read by {@link #build} / {@link #buildInto}. */
    private final int[] sampledVertices;

    private static final int[] AZ_OFF = {0, -1, 1, -2, 2, -3, 3, -4, 4, -5, 5, -6, 6};
    // per-frame scratch arrays (flat primitives, zero boxing)
    private final float[] plane = new float[NORMALS], bare = new float[NORMALS], flesh = new float[NORMALS], ahead = new float[NORMALS];
    // Azimuth-major (a * ELEVATIONS + e) pre-shifted horizontal planes for cache-friendly radius queries.
    private final float[] hPlane = new float[SIDE_NORMALS], hFlesh = new float[SIDE_NORMALS], hAhead = new float[SIDE_NORMALS];
    private float[] covBareX = new float[1024], covBareY = new float[1024], covBareZ = new float[1024];
    private float[] covFleshX = new float[256], covFleshY = new float[256], covFleshZ = new float[256];
    private float[] covAheadX = new float[512], covAheadY = new float[512], covAheadZ = new float[512];
    private final float[] shifted = new float[NORMALS];
    private final int[] activeAz = new int[13], activeMaxE = new int[13];
    private final float[] activeDot = new float[13];
    private static final float AZ_SCALE = (float) (AZIMUTHS / (2.0 * Math.PI));
    private static final float GUARD = 1.000002f;
    private static final float T0 = EL_TAN[0], T1 = EL_TAN[1], T2 = EL_TAN[2], T3 = EL_TAN[3], T4 = EL_TAN[4], T5 = EL_TAN[5];
    final float[] hoodX = new float[HOOD_VERTS], hoodY = new float[HOOD_VERTS], hoodZ = new float[HOOD_VERTS];
    private final float[] hoodWX = new float[HOOD_VERTS], hoodWY = new float[HOOD_VERTS], hoodWZ = new float[HOOD_VERTS];
    private final float[] hoodWNX = new float[HOOD_VERTS], hoodWNY = new float[HOOD_VERTS], hoodWNZ = new float[HOOD_VERTS];
    final float[] skirtX = new float[SKIRT_VERTS], skirtY = new float[SKIRT_VERTS], skirtZ = new float[SKIRT_VERTS];
    private final float[] skirtWX = new float[SKIRT_VERTS], skirtWY = new float[SKIRT_VERTS], skirtWZ = new float[SKIRT_VERTS];
    private final float[] skirtWNX = new float[SKIRT_VERTS], skirtWNY = new float[SKIRT_VERTS], skirtWNZ = new float[SKIRT_VERTS];
    private final float[] angles = new float[COLUMNS], wrappedAngles = new float[COLUMNS], tops = new float[COLUMNS];
    private final float[] widths = new float[COLUMNS], folds = new float[COLUMNS], creases = new float[COLUMNS], frees = new float[COLUMNS];
    private final float[] swayX = new float[COLUMNS], swayY = new float[COLUMNS], swayZ = new float[COLUMNS];
    private final float[] hoodTone = new float[HOOD_VERTS], skirtTone = new float[SKIRT_VERTS];
    /** How dark the bottom of a fold is for each unit it is deep, and at most. */
    private static final float SHADE = .55f, SHADE_MOST = .34f;
    private final float[] gathers = new float[SECTORS], gatherFree = new float[SECTORS];
    private final float[] colSin = new float[COLUMNS], colCos = new float[COLUMNS];
    private final float[][] shallow = new float[2][LIFTS + 1];
    private final Snapshot own = new Snapshot();
    private float[] mesh = new float[2400 * TRIANGLE];
    private int length, cloth;
    private float[] clothBounds;
    private boolean clothBoundsReady;
    private float floor, minFloorY, chin;
    float hem, widest;
    float axisX, axisZ, opening, cape, openingAngle, ceiling, unit;
    /** The belly under the coat: its form, how far it has grown and how it presses. */
    private Belly belly;
    private float grown, contraction;
    /** The body's own points at rest, their straightened pose for this frame (when pregnant), and for each corner of the belly the nearest of them. */
    private final float[] bodyRest, bodyStraight, restHeight;
    private float[] bellyOut = new float[0], bellyMoved = new float[0], bellyXs = new float[0], bellyYs = new float[0], bellyZs = new float[0];
    private int[] bellyNearest;
    /** How this frame's body bends what lies on it, and the bones that say so (null: at rest). */
    private final ClothBend bend;
    private Matrix4f[] bones;
    private Swing swing;
    private Matrix4f swingDelta;
    private float swingTime, swingScale = 1f;
    /** Null only for a model without a body. */
    private final RaincoatTailor tailor;
    private Snapshot sewn;
    private boolean triangles;
    private final Vector3f p = new Vector3f(), q = new Vector3f(), outPoint = new Vector3f(), outNormal = new Vector3f();

    /** Chooses once, on the rest mesh ({@code stride} floats per vertex), which vertices can touch the cloth and which hang over it. */
    public RaincoatShell(float[] rest, int stride, List<Part> parts, Skin.Binding[] bindings) {
        this.parts = List.copyOf(parts);
        int partCount = this.parts.size();
        partAccessory = new boolean[partCount];
        for (int i = 0; i < partCount; i++) partAccessory[i] = this.parts.get(i).accessory;
        over = new byte[rest.length / stride];
        restHeight = new float[over.length];
        for (int i = 0; i < over.length; i++) restHeight[i] = rest[i * stride + 1];
        float[] box = {Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE};
        for (var part : this.parts) if (LeashRing.bodySurface(part.name)) grow(box, rest, stride, part);
        float middle = (box[4] + box[5]) / 2, half = (box[5] - box[4]) / 2, openPlane = middle - OPENING * half;
        float low = box[2] + (box[3] - box[2]) * .45f;
        var body = new ArrayList<Integer>();
        var locks = new ArrayList<Integer>();
        var mouth = new ArrayList<Integer>();
        var ornaments = new ArrayList<Integer>();
        var ornamentVertices = new ArrayList<int[]>();
        var wParts = new ArrayList<Integer>();
        var wBody = new ArrayList<Boolean>();
        var wStart = new ArrayList<Integer>();
        var wCount = new ArrayList<Integer>();
        var wAStart = new ArrayList<Integer>();
        var wACount = new ArrayList<Integer>();
        var allPts = new ArrayList<Point>();
        var allAhead = new ArrayList<Integer>();
        float[] crown = {Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE};
        for (int index = 0; index < partCount; index++) {
            var part = this.parts.get(index);
            if (part.name.equals("face_mouth")) for (int i = part.start; i < part.start + part.count; i++) mouth.add(i);
            if (part.anatomy || part.name.startsWith("face_") || part.name.contains("puff")) continue;
            if (LeashRing.bodySurface(part.name) || Belly.rearMark(part.name) || part.name.contains("rump")) {
                int[] points = corners(rest, stride, part, Float.MAX_VALUE);
                wParts.add(index);
                wBody.add(LeashRing.bodySurface(part.name));
                wStart.add(allPts.size());
                for (int i : points) allPts.add(new Point(i, i, 0));
                wCount.add(points.length);
                wAStart.add(allAhead.size());
                wACount.add(0);
                if (LeashRing.bodySurface(part.name)) for (int i : points) body.add(i);
            } else if (part.accessory) {
                grow(crown, rest, stride, part);
                ornaments.add(index);
                float far = 0;
                for (int i = part.start; i < part.start + part.count; i++) far += rest[i * stride + 2] / part.count;
                if (far > openPlane) ornamentVertices.add(corners(rest, stride, part, .1f)); else ornamentVertices.add(new int[0]);
            } else if (!limb(part.name)) {
                float[] ownBox = {Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE};
                grow(ownBox, rest, stride, part);
                int before = 0;
                for (int i = part.start; i < part.start + part.count; i++) if (rest[i * stride + 2] < openPlane) before++;
                if (ownBox[5] < openPlane + FRONT_HAIR * half || ownBox[5] < openPlane + .4f * half && before * 3 > part.count) {
                    if (ownBox[2] > low && !part.name.contains("lock")) continue; // bangs
                    Arrays.fill(over, part.start, part.start + part.count, (byte) (ownBox[0] + ownBox[1] > 0 ? 1 : 2));
                    for (int i : corners(rest, stride, part, Float.MAX_VALUE)) locks.add(i);
                } else {
                    Point[] behindPts = extremes(rest, stride, part, openPlane, true);
                    Point[] aheadPts = extremes(rest, stride, part, openPlane, false);
                    wParts.add(index);
                    wBody.add(false);
                    wStart.add(allPts.size());
                    for (var pt : behindPts) allPts.add(pt);
                    wCount.add(behindPts.length);
                    wAStart.add(allAhead.size());
                    for (var pt : aheadPts) allAhead.add(pt.a);
                    wACount.add(aheadPts.length);
                }
            }
        }
        // Flatten wrapped parts
        int wc = wParts.size();
        wrappedPart = new int[wc];
        wrappedIsBody = new boolean[wc];
        wrappedStart = new int[wc];
        wrappedCount = new int[wc];
        wrappedAheadStart = new int[wc];
        wrappedAheadCount = new int[wc];
        for (int i = 0; i < wc; i++) {
            wrappedPart[i] = wParts.get(i);
            wrappedIsBody[i] = wBody.get(i);
            wrappedStart[i] = wStart.get(i);
            wrappedCount[i] = wCount.get(i);
            wrappedAheadStart[i] = wAStart.get(i);
            wrappedAheadCount[i] = wACount.get(i);
        }
        ptA = new int[allPts.size()];
        ptB = new int[allPts.size()];
        ptShare = new float[allPts.size()];
        for (int i = 0; i < allPts.size(); i++) {
            var pt = allPts.get(i);
            ptA[i] = pt.a;
            ptB[i] = pt.b;
            ptShare[i] = pt.share;
        }
        aheadV = new int[allAhead.size()];
        for (int i = 0; i < allAhead.size(); i++) aheadV[i] = allAhead.get(i);

        // Headwear over the middle of the head is a hat; a ribbon at the back or a band at the front leaves the crown bare.
        crownWorn = crown[0] < 0 && crown[1] > 0 && crown[4] < middle && crown[5] > middle && crown[3] > box[3];
        if (!crownWorn) for (int i = 0; i < ornaments.size(); i++) if (ornamentVertices.get(i).length > 0) {
            var part = this.parts.get(ornaments.get(i));
            Arrays.fill(over, part.start, part.start + part.count, (byte) 3);
        }
        // where a brim wider than the hood begins (a cap simply sits on the hood)
        float under = Float.MAX_VALUE;
        var lowest = new ArrayList<Integer>();
        if (crownWorn) for (var part : this.parts) if (part.accessory) {
            float[] ownBox = {Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE};
            grow(ownBox, rest, stride, part);
            if (ownBox[0] >= 0 || ownBox[1] <= 0 || ownBox[4] >= middle || ownBox[5] <= middle || ownBox[1] < 1.3f * box[1] || ownBox[2] >= under) continue;
            under = ownBox[2]; lowest.clear();
            for (int i : corners(rest, stride, part, Float.MAX_VALUE)) if (rest[i * stride + 1] < under + .05f) lowest.add(i);
        }
        hatPoints = toIntArray(lowest);
        lockPoints = toIntArray(locks);
        if (crownWorn) {
            ornamentPart = new int[0];
            ornamentStart = new int[0];
            ornamentCount = new int[0];
            ornamentV = new int[0];
        } else {
            int oc = ornaments.size();
            ornamentPart = new int[oc];
            ornamentStart = new int[oc];
            ornamentCount = new int[oc];
            int total = 0;
            for (int i = 0; i < oc; i++) total += ornamentVertices.get(i).length;
            ornamentV = new int[total];
            int at = 0;
            for (int i = 0; i < oc; i++) {
                ornamentPart[i] = ornaments.get(i);
                int[] ov = ornamentVertices.get(i);
                ornamentStart[i] = at;
                ornamentCount[i] = ov.length;
                System.arraycopy(ov, 0, ornamentV, at, ov.length);
                at += ov.length;
            }
        }
        bodyPoints = body.stream().distinct().mapToInt(Integer::intValue).toArray();
        mouthPoints = toIntArray(mouth);
        bodyRest = new float[bodyPoints.length * 3];
        bodyStraight = new float[bodyPoints.length * 3];
        for (int i = 0; i < bodyPoints.length; i++) System.arraycopy(rest, bodyPoints[i] * stride, bodyRest, i * 3, 3);

        var sampled = new TreeSet<Integer>();
        for (int v : bodyPoints) sampled.add(v);
        for (int v : mouthPoints) sampled.add(v);
        for (int v : hatPoints) sampled.add(v);
        for (int v : lockPoints) sampled.add(v);
        for (int v : ornamentV) sampled.add(v);
        for (int i = 0; i < ptA.length; i++) { sampled.add(ptA[i]); sampled.add(ptB[i]); }
        for (int v : aheadV) sampled.add(v);

        var knots = new ArrayList<Part>();
        if (!crownWorn) for (int i = 0; i < ornaments.size(); i++) {
            var part = this.parts.get(ornaments.get(i));
            if (ornamentVertices.get(i).length > 0 && part.name.endsWith("knot")) knots.add(part);
        }
        if (bodyPoints.length > 0) {
            bend = new ClothBend(rest, stride, bodyPoints, bindings);
            shape((v, out) -> out.set(rest[v * stride], rest[v * stride + 1], rest[v * stride + 2]), new Matrix4f(), i -> true, false, own);
            tailor = new RaincoatTailor(this, rest, stride, this.parts, knots);
        } else {
            bend = null;
            tailor = null;
        }
        own.built = false;
        if (tailor != null) for (int v : tailor.followed()) sampled.add(v);
        sampledVertices = sampled.stream().mapToInt(Integer::intValue).toArray();
    }

    /** The bones of the pose of the next wraps. */
    public void bones(Matrix4f[] world) { bones = world; }

    /**
     * The next wrap's hem goes on from {@code swing}: {@code dt} seconds later, {@code delta} from the last frame's model space to this one's
     * in model units (null: it stood still). {@code hangs}: the body is off the ground, and the skirt no longer spread over it falls in against
     * the body. {@code drawScale}: entity render scale so small bodies swing proportionally less.
     */
    public void swing(Swing swing, Matrix4f delta, float dt, boolean hangs, float drawScale) {
        float goal = hangs ? 1 : 0;
        swing.tuck = !swing.ready || dt < 0 || dt > SWING_GAP ? goal : goal + (swing.tuck - goal) * (float) Math.exp(-TUCK_RATE * dt);
        swing.goal = goal;
        tuck = swing.tuck;
        this.swing = swing;
        swingDelta = delta;
        swingTime = dt;
        swingScale = Math.max(.05f, drawScale);
    }

    /** The belly under the coat of the next wraps ({@code grown} 0..1, none at 0): the mesh of the ordinary body has one flat pane where it rounds. */
    public void pregnant(Belly belly, float grown, float contraction) {
        this.belly = belly;
        this.grown = grown;
        this.contraction = contraction;
    }

    private static int[] toIntArray(List<Integer> list) {
        int[] out = new int[list.size()];
        for (int i = 0; i < out.length; i++) out[i] = list.get(i);
        return out;
    }

    /** Sorted distinct vertex indices read by {@link #build} / {@link #buildInto}. */
    public int[] sampledVertices() { return sampledVertices; }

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
    static long place(float[] rest, int stride, int vertex) {
        return (Math.round(rest[vertex * stride] * 50) * 100003L + Math.round(rest[vertex * stride + 1] * 50)) * 100003L + Math.round(rest[vertex * stride + 2] * 50);
    }

    /** The part's distinct corners within {@code depth} of its foremost one. */
    private static int[] corners(float[] rest, int stride, Part part, float depth) {
        float front = Float.MAX_VALUE;
        for (int i = part.start; i < part.start + part.count; i++) front = Math.min(front, rest[i * stride + 2]);
        var out = new ArrayList<Integer>();
        var seen = new HashSet<Long>();
        for (int i = part.start; i < part.start + part.count; i++) if (rest[i * stride + 2] - front < depth && seen.add(place(rest, stride, i))) out.add(i);
        return toIntArray(out);
    }

    // ---- one frame -------------------------------------------------------------------------------------------------------

    /**
     * Wraps the coat round the posed body into this shell's internal triangle and quad buffers (used by offline previews and checks).
     * {@code skin} gives posed vertices in model units, {@code root} the body's root bone, {@code shown} which parts (by index) are drawn,
     * {@code prop} that a separate hat model sits on the head. False when there is no body.
     */
    public boolean build(LeashRing.Skin skin, Matrix4f root, IntPredicate shown, boolean prop) {
        return wrap(skin, root, shown, prop, own, true);
    }

    /**
     * Wraps the coat round the posed body into {@code target}'s compact quad buffer (no duplicate triangle vertices).
     * False when there is no body.
     */
    public boolean buildInto(LeashRing.Skin skin, Matrix4f root, IntPredicate shown, boolean prop, Snapshot target) {
        return wrap(skin, root, shown, prop, target, false);
    }

    private boolean wrap(LeashRing.Skin skin, Matrix4f root, IntPredicate shown, boolean prop, Snapshot target, boolean writeTriangles) {
        if (writeTriangles) { length = 0; clothBoundsReady = false; }
        if (!shape(skin, root, shown, prop, target)) { swing = null; tuck = 0; return false; }
        emit(target, writeTriangles, skin, shown);
        swing = null;
        tuck = 0;
        return true;
    }

    /** Fits the cloth's surfaces round the posed body. */
    private boolean shape(LeashRing.Skin skin, Matrix4f root, IntPredicate shown, boolean prop, Snapshot target) {
        target.built = false;
        target.quadLength = 0;
        target.carry = null;
        sewn = target;
        if (bodyPoints.length < 3) return false;
        target.toWorld.set(root);
        target.toRoot.set(root).invert();
        bend.pose(bones);
        float x0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, z0 = x0, z1 = x1, y0 = x0, y1 = x1;
        floor = Float.MAX_VALUE;
        for (int k = 0; k < bodyPoints.length; k++) {
            skin.position(bodyPoints[k], p);
            if (p.y < floor) floor = p.y;
            bend.straighten(p);
            if (grown > 0) {
                int at = k * 3;
                bodyStraight[at] = p.x; bodyStraight[at + 1] = p.y; bodyStraight[at + 2] = p.z;
            }
            if (p.x < x0) x0 = p.x; if (p.x > x1) x1 = p.x;
            if (p.y < y0) y0 = p.y; if (p.y > y1) y1 = p.y;
            if (p.z < z0) z0 = p.z; if (p.z > z1) z1 = p.z;
        }
        if (x1 - x0 < .01f || !Float.isFinite(x1 - x0)) return false;
        unit = (x1 - x0) / 2 / STANDARD_HALF_WIDTH;
        axisX = (x0 + x1) / 2;
        axisZ = (z0 + z1) / 2;
        float bottom = y0;
        opening = axisZ - OPENING * (z1 - z0) / 2;
        minFloorY = floor + .05f * unit;

        boolean hat = prop;
        if (crownWorn && !hat) for (int i = 0; i < partAccessory.length; i++) if (partAccessory[i] && shown.test(i)) { hat = true; break; }
        Arrays.fill(bare, -Float.MAX_VALUE);
        Arrays.fill(flesh, -Float.MAX_VALUE);
        Arrays.fill(ahead, -Float.MAX_VALUE);
        float frontZ = opening + .5f * unit, lowY = y0 + .5f * (y1 - y0), aheadZ = opening - .8f * unit, aheadLowY = y0 + .45f * (y1 - y0);
        int nBare = 0, nFlesh = 0, nAhead = 0;
        for (int w = 0; w < wrappedPart.length; w++) {
            if (!shown.test(wrappedPart[w])) continue;
            boolean isBody = wrappedIsBody[w];
            int end = wrappedStart[w] + wrappedCount[w];
            if (nBare + wrappedCount[w] + wrappedAheadCount[w] > covBareX.length) {
                int cap = Math.max(covBareX.length * 2, nBare + wrappedCount[w] + wrappedAheadCount[w]);
                covBareX = Arrays.copyOf(covBareX, cap); covBareY = Arrays.copyOf(covBareY, cap); covBareZ = Arrays.copyOf(covBareZ, cap);
            }
            if (isBody && nFlesh + wrappedCount[w] > covFleshX.length) {
                int cap = Math.max(covFleshX.length * 2, nFlesh + wrappedCount[w]);
                covFleshX = Arrays.copyOf(covFleshX, cap); covFleshY = Arrays.copyOf(covFleshY, cap); covFleshZ = Arrays.copyOf(covFleshZ, cap);
            }
            if (nAhead + wrappedCount[w] + wrappedAheadCount[w] > covAheadX.length) {
                int cap = Math.max(covAheadX.length * 2, nAhead + wrappedCount[w] + wrappedAheadCount[w]);
                covAheadX = Arrays.copyOf(covAheadX, cap); covAheadY = Arrays.copyOf(covAheadY, cap); covAheadZ = Arrays.copyOf(covAheadZ, cap);
            }
            for (int idx = wrappedStart[w]; idx < end; idx++) {
                int aIdx = ptA[idx], bIdx = ptB[idx];
                skin.position(aIdx, p);
                if (bIdx != aIdx) { skin.position(bIdx, q); p.lerp(q, ptShare[idx]); }
                bend.straighten(p, restHeight[aIdx]);
                float px = p.x, py = p.y, pz = p.z;
                covBareX[nBare] = px; covBareY[nBare] = py; covBareZ[nBare] = pz; nBare++;
                if (isBody) {
                    covFleshX[nFlesh] = px; covFleshY[nFlesh] = py; covFleshZ[nFlesh] = pz; nFlesh++;
                    covAheadX[nAhead] = px; covAheadY[nAhead] = py; covAheadZ[nAhead] = pz; nAhead++;
                } else if (pz < frontZ && py < lowY) {
                    covAheadX[nAhead] = px; covAheadY[nAhead] = py; covAheadZ[nAhead] = pz; nAhead++;
                }
            }
            int aEnd = wrappedAheadStart[w] + wrappedAheadCount[w];
            for (int idx = wrappedAheadStart[w]; idx < aEnd; idx++) {
                skin.position(aheadV[idx], p);
                bend.straighten(p, restHeight[aheadV[idx]]);
                float px = p.x, py = p.y, pz = p.z;
                if (pz >= aheadZ) { covBareX[nBare] = px; covBareY[nBare] = py; covBareZ[nBare] = pz; nBare++; }
                if (py < aheadLowY) { covAheadX[nAhead] = px; covAheadY[nAhead] = py; covAheadZ[nAhead] = pz; nAhead++; }
            }
        }
        if (grown > 0) {
            int count = bellySkin();
            coverBatch(bare, bellyXs, bellyYs, bellyZs, count);
            coverBatch(flesh, bellyXs, bellyYs, bellyZs, count);
            coverBatch(ahead, bellyXs, bellyYs, bellyZs, count);
        }
        coverBatch(bare, covBareX, covBareY, covBareZ, nBare);
        coverBatch(flesh, covFleshX, covFleshY, covFleshZ, nFlesh);
        coverBatch(ahead, covAheadX, covAheadY, covAheadZ, nAhead);
        float topPad = hat ? PAD_UNDER_HAT : PAD;
        float padDiff = topPad - PAD;
        for (int k = 0; k < NORMALS; k++) {
            float ny = NY[k];
            plane[k] = bare[k] + (PAD + padDiff * ny * ny) * unit;
        }
        for (int e = 0; e < ELEVATIONS; e++) {
            float invC = EL_INV_COS[e];
            int row = e * AZIMUTHS;
            for (int a = 0; a < AZIMUTHS; a++) {
                int k = row + a;
                int dst = a * ELEVATIONS + e;
                float shiftX = NX[k] * axisX, shiftZ = NZ[k] * axisZ;
                hPlane[dst] = (plane[k] - shiftX - shiftZ) * invC;
                hAhead[dst] = (ahead[k] - shiftX - shiftZ) * invC;
                hFlesh[dst] = (flesh[k] - shiftX - shiftZ) * invC;
            }
        }

        float mouth = 0;
        for (int i : mouthPoints) { skin.position(i, p); bend.straighten(p); mouth += p.y / mouthPoints.length; }
        hem = y0 + HEM * unit;
        hem += rise(y0, y1);
        chin = Math.max(hem + .8f * unit, mouth - CHIN * unit);
        cape = chin + CAPE * unit;
        float side = reachOrigin(plane, axisX, cape, opening, 1, 0, 0);
        openingAngle = (float) Math.atan2(side, axisZ - opening);
        ceiling = Float.MAX_VALUE;
        if (hat && !prop && hatPoints.length > 0) {
            float ceilPad = .05f * unit;
            for (int i : hatPoints) {
                skin.position(i, p);
                bend.straighten(p);
                float cy = p.y + ceilPad;
                if (cy < ceiling) ceiling = cy;
            }
        }
        buildHood(hat);
        buildSkirt();
        widest = 0;
        for (int i = 0; i < SKIRT_VERTS; i++) widest = Math.max(widest, (skirtX[i] - axisX) * (skirtX[i] - axisX) + (skirtZ[i] - axisZ) * (skirtZ[i] - axisZ));
        for (int i = 0; i < HOOD_VERTS; i++) widest = Math.max(widest, (hoodX[i] - axisX) * (hoodX[i] - axisX) + (hoodZ[i] - axisZ) * (hoodZ[i] - axisZ));
        widest = (float) Math.sqrt(widest) + CAPE_OUT * unit;
        target.shift = ornaments(skin, shown);
        locks(skin, bottom, target.lift0, target.lift1);
        if (tailor != null) {
            if (target.offsets.length < tailor.slots()) target.offsets = new float[tailor.slots()];
            tailor.follow(skin, shown, target.offsets);
        }
        bend.at(cape, target.straight);
        target.bottom = bottom;
        target.cape = cape;
        target.unit = unit;
        target.clearExact();
        target.built = true;
        return true;
    }

    /** Fills {@link #bellyXs}/{@link #bellyYs}/{@link #bellyZs} with the corners of the grown belly in the coat's frame, using the straightened body points already computed in {@link #shape}. */
    private int bellySkin() {
        int size = belly.surfaceSize();
        int count = size / 3;
        if (bellyOut.length < size) bellyOut = new float[size];
        if (bellyMoved.length < bodyRest.length) bellyMoved = new float[bodyRest.length];
        if (bellyXs.length < count) {
            bellyXs = new float[count];
            bellyYs = new float[count];
            bellyZs = new float[count];
        }
        if (bellyNearest == null || bellyNearest.length != count) {
            belly.surfaceInto(0, 0, bellyOut, p, q);
            bellyNearest = new int[count];
            for (int i = 0; i < count; i++) {
                float best = Float.MAX_VALUE;
                for (int k = 0; k < bodyPoints.length; k++) {
                    float x = bodyRest[k * 3] - bellyOut[i * 3], y = bodyRest[k * 3 + 1] - bellyOut[i * 3 + 1], z = bodyRest[k * 3 + 2] - bellyOut[i * 3 + 2], far = x * x + y * y + z * z;
                    if (far < best) { best = far; bellyNearest[i] = k; }
                }
            }
        }
        belly.surfaceInto(grown, contraction, bellyOut, p, q);
        for (int k = 0; k < bodyPoints.length; k++) {
            int at = k * 3;
            belly.swell(q.set(bodyRest[at], bodyRest[at + 1], bodyRest[at + 2]), grown, contraction, Belly.Layer.SKIN, p);
            bellyMoved[at] = bodyStraight[at] - q.x;
            bellyMoved[at + 1] = bodyStraight[at + 1] - q.y;
            bellyMoved[at + 2] = bodyStraight[at + 2] - q.z;
        }
        for (int i = 0; i < count; i++) {
            int at = i * 3, near = bellyNearest[i] * 3;
            bellyXs[i] = bellyOut[at] + bellyMoved[near];
            bellyYs[i] = bellyOut[at + 1] + bellyMoved[near + 1];
            bellyZs[i] = bellyOut[at + 2] + bellyMoved[near + 2];
        }
        return count;
    }

    /** Updates {@code planes[0..NORMALS-1]} over {@code count} root-space points with register-hoisted, contiguous loops. */
    private static void coverBatch(float[] planes, float[] xs, float[] ys, float[] zs, int count) {
        if (count == 0) return;
        float[] nxs = NX, nys = NY, nzs = NZ;
        for (int k = 0; k < NORMALS; k++) {
            float nx = nxs[k], ny = nys[k], nz = nzs[k];
            float best = planes[k];
            for (int i = 0; i < count; i++) {
                best = Math.max(best, nx * xs[i] + ny * ys[i] + nz * zs[i]);
            }
            planes[k] = best;
        }
    }

    /** Distance from an arbitrary root-space point to the planes along a direction. */
    private static float reachOrigin(float[] planes, float px, float py, float pz, float dx, float dy, float dz) {
        float best = Float.MAX_VALUE;
        for (int k = 0; k < NORMALS; k++) {
            float toward = NX[k] * dx + NY[k] * dy + NZ[k] * dz;
            if (toward > .02f) {
                float d = (planes[k] - NX[k] * px - NY[k] * py - NZ[k] * pz) / toward;
                if (d < best) best = d;
            }
        }
        return best > 0 ? best : 0;
    }

    /** Prepares the contiguous 13-azimuth window centered on {@code angle}, ordered from highest dot product outward. */
    private int prepareAzimuths(float angle, float dx, float dz) {
        int mid = (int) Math.floor(angle * AZ_SCALE + 0.5f) + AZIMUTHS;
        int count = 0;
        for (int off : AZ_OFF) {
            int a = (mid + off) % AZIMUTHS;
            if (a < 0) a += AZIMUTHS;
            float dot = AZ_SIN[a] * dx - AZ_COS[a] * dz;
            if (dot <= .02f) continue;
            // EL_COS is strictly decreasing; maxE is 1..6.
            int maxE = dot > .07728f ? 6 : dot > .04f ? 5 : dot > .02829f ? 4 : dot > .02310f ? 3 : dot > .02071f ? 2 : 1;
            activeAz[count] = a * ELEVATIONS;
            activeMaxE[count] = maxE;
            activeDot[count] = dot;
            count++;
        }
        return count;
    }

    /** Horizontal distance from (axisX, y, axisZ) along the prepared azimuths against azimuth-major {@code hPlanes}. */
    private float radiusPrepared(float[] hPlanes, int azCount, float y) {
        float best = Float.MAX_VALUE;
        float limit = Float.MAX_VALUE;
        for (int i = 0; i < azCount; i++) {
            int base = activeAz[i], maxE = activeMaxE[i];
            float azBest = hPlanes[base];
            if (maxE >= 6) {
                float d = hPlanes[base + 1] - T1 * y; if (d < azBest) azBest = d;
                d = hPlanes[base + 2] - T2 * y; if (d < azBest) azBest = d;
                d = hPlanes[base + 3] - T3 * y; if (d < azBest) azBest = d;
                d = hPlanes[base + 4] - T4 * y; if (d < azBest) azBest = d;
                d = hPlanes[base + 5] - T5 * y; if (d < azBest) azBest = d;
            } else {
                for (int e = 1; e < maxE; e++) {
                    float d = hPlanes[base + e] - EL_TAN[e] * y;
                    if (d < azBest) azBest = d;
                }
            }
            float dot = activeDot[i];
            if (azBest < limit * dot) {
                float dist = azBest / dot;
                if (dist < best) { best = dist; limit = best * GUARD; }
            }
        }
        return best > 0 ? best : 0;
    }

    /** Horizontal distance from (axisX, y, axisZ) along {@code (sin, 0, -cos)} against azimuth-major {@code hPlanes}. */
    private float radius(float[] hPlanes, float angle, float sin, float cos, float y) {
        return radiusPrepared(hPlanes, prepareAzimuths(angle, sin, -cos), y);
    }

    /** Horizontal radius of the skirt's cloth before its flare using the currently prepared azimuths. */
    private float skirtRadiusPrepared(float absAngle, int azCount, float y) {
        float share = absAngle / openingAngle;
        if (share >= 1) return radiusPrepared(hPlane, azCount, y);
        float near = radiusPrepared(hAhead, azCount, y) + PAD * unit, t = Math.clamp((share - .88f) / .12f, 0f, 1f);
        if (t <= 0) return near;
        float full = radiusPrepared(hPlane, azCount, y);
        return Math.max(near, near + (full - near) * t * t * (3 - 2 * t));
    }

    private float skirtRadius(float angle, float sin, float cos, float y) {
        return skirtRadiusPrepared(Math.abs(angle), prepareAzimuths(angle, sin, -cos), y);
    }

    /** Height of the front edge at an angle from the front: flat under the mouth, climbing beside the cheeks to the opening's ends. */
    private float edge(float angle) {
        float t = Math.clamp((Math.abs(angle) / openingAngle - .74f) / .26f, 0f, 1f);
        return chin + (cape - chin) * t * t * (3 - 2 * t);
    }

    private float flare(float absAngle, float top, float y) {
        float t = Math.clamp((top - y) / (top - hem), 0f, 1f);
        if (t <= 0f) return 0f;
        float away = absAngle - openingAngle;
        // close at the cheeks, where the sidelocks hang, wide and in folds round the sides and the back
        float wide = Math.clamp((away + .1f) / .8f, 0f, 1f);
        float pow = t >= 1f ? 1f : (float) Math.pow(t, 1.4);
        return (FLARE_FRONT + (FLARE - FLARE_FRONT) * wide * wide * (3 - 2 * wide)) * (1 - (1 - TUCKED) * tuck) * pow * unit;
    }

    private void shiftPlane(float oz) {
        for (int k = 0; k < NORMALS; k++) shifted[k] = plane[k] - NX[k] * axisX - NY[k] * cape - NZ[k] * oz;
    }

    private float reachShifted(int idx) {
        float best = Float.MAX_VALUE, limit = Float.MAX_VALUE;
        int start = HOOD_RAY_START[idx], end = HOOD_RAY_START[idx + 1];
        float[] sh = shifted, tw = HOOD_RAY_TOWARD;
        byte[] pl = HOOD_RAY_PLANE;
        for (int j = start; j < end; j++) {
            float toward = tw[j];
            float val = sh[pl[j] & 255];
            if (val < limit * toward) {
                float d = val / toward;
                if (d < best) { best = d; limit = best * GUARD; }
            }
        }
        return best > 0 ? best : 0;
    }

    private void buildHood(boolean hat) {
        float middle = axisZ + .2f * (axisZ - opening);
        for (int r = 0; r <= SLICES; r++) {
            float z = opening + (middle - opening) * r / SLICES;
            shiftPlane(z);
            int row = r * ARCH1;
            for (int i = 0; i < ARCH1; i++) {
                int idx = row + i;
                float d = reachShifted(idx);
                hoodX[idx] = axisX + HOOD_DX[idx] * d;
                hoodY[idx] = cape + HOOD_DY[idx] * d;
                hoodZ[idx] = z;
            }
        }
        shiftPlane(middle);
        for (int r = SLICES + 1; r < ROWS; r++) {
            int row = r * ARCH1;
            for (int i = 0; i < ARCH1; i++) {
                int idx = row + i;
                float d = reachShifted(idx);
                hoodX[idx] = axisX + HOOD_DX[idx] * d;
                hoodY[idx] = cape + HOOD_DY[idx] * d;
                hoodZ[idx] = middle + HOOD_DZ[idx] * d;
            }
        }
        // under a hat the hood tucks in beneath its brim instead of coming up through it
        float maxY = Math.max(ceiling, cape);
        for (int idx = 0; idx < HOOD_VERTS; idx++) if (hoodY[idx] > maxY) hoodY[idx] = maxY;
        if (!hat) {
            shiftPlane(axisZ);
            float best = Float.MAX_VALUE;
            for (int k = 0; k < NORMALS; k++) {
                float toward = NY[k];
                if (toward > .02f) {
                    float d = shifted[k] / toward;
                    if (d < best) best = d;
                }
            }
            float crown = cape + (best > 0 ? best : 0);
            float at = axisZ + 1.6f * unit;
            float invX = 1f / (2.6f * unit), invY = 1f / (3.2f * unit), invZ = 1f / (2.8f * unit);
            float peakY = PEAK * unit, peakZ = .55f * peakY;
            for (int idx = 0; idx < HOOD_VERTS; idx++) {
                float dx = (hoodX[idx] - axisX) * invX, dy = (hoodY[idx] - crown) * invY, dz = (hoodZ[idx] - at) * invZ;
                float w = (float) Math.exp(-(dx * dx + dy * dy + dz * dz));
                hoodY[idx] += peakY * w;
                hoodZ[idx] += peakZ * w;
            }
        }
    }

    private void buildSkirt() {
        int front = FRONT.length;
        float span = (float) (2 * Math.PI - 2 * openingAngle) / BACK;
        for (int i = 0; i < COLUMNS; i++) {
            float raw = i < front ? FRONT[i] * openingAngle : openingAngle + (i - front + 1) * span;
            angles[i] = raw;
            float a = wrap(raw);
            wrappedAngles[i] = a;
            float sin = (float) Math.sin(a), cos = (float) Math.cos(a);
            colSin[i] = sin;
            colCos[i] = cos;
            float top = edge(a);
            tops[i] = top;
            float absA = Math.abs(a);
            int azCount = prepareAzimuths(a, sin, -cos);
            float dy = (hem - top) / (FALLS - 1);
            for (int k = 0; k < FALLS; k++) {
                float y = top + dy * k;
                float r = skirtRadiusPrepared(absA, azCount, y) + flare(absA, top, y);
                int idx = k * COLUMNS + i;
                skirtX[idx] = axisX + sin * r;
                skirtY[idx] = y;
                skirtZ[idx] = axisZ - cos * r;
            }
        }
    }

    /** A point of the skirt's cloth, standing {@code lift} off it. */
    private void point(float angle, float sin, float cos, float y, float lift, Vector3f out) {
        float absA = Math.abs(angle);
        float r = skirtRadius(angle, sin, cos, y) + flare(absA, edge(angle), y) + lift;
        out.set(axisX + sin * r, y, axisZ - cos * r);
    }

    private void point(float angle, float y, float lift, Vector3f out) {
        point(angle, (float) Math.sin(angle), (float) Math.cos(angle), y, lift, out);
    }

    /** A point {@code lift} outside the outermost cloth at a height: the hood, below its edge the cape, then the skirt. */
    void wall(float angle, float y, float lift, Vector3f out) {
        angle = wrap(angle);
        float sin = (float) Math.sin(angle), cos = (float) Math.cos(angle);
        if (y < cape) { point(angle, sin, cos, y, cloak((cape - y) / unit) * unit + lift, out); return; }
        float r = radius(hPlane, angle, sin, cos, y) + lift;
        out.set(axisX + sin * r, y, axisZ - cos * r);
    }

    /** How far the outermost cloth stands off the skirt this much under the hood's edge: the cape, then the skirt again. */
    private static float cloak(float under) {
        // what is sewn on there bridges the step down from the cape's edge
        float bridge = .14f * Math.max(0, 1 - Math.abs(under - CAPE_DROP) / .45f);
        return bridge + CAPE_OUT * (under <= CAPE_DROP ? under / CAPE_DROP : Math.max(0, 1 - (under - CAPE_DROP) / .7f));
    }

    /** Before the first cut: how much a point of the hood faces up. */
    float hoodUp(int idx) {
        int r = idx / ARCH1, i = idx % ARCH1, r0 = Math.max(0, r - 1), r1 = Math.min(ROWS - 1, r + 1), i0 = Math.max(0, i - 1), i1 = Math.min(ARCH, i + 1);
        int p = r1 * ARCH1 + i, q = r0 * ARCH1 + i, u = r * ARCH1 + i1, v = r * ARCH1 + i0;
        e1.set(hoodX[p] - hoodX[q], hoodY[p] - hoodY[q], hoodZ[p] - hoodZ[q]).cross(e2.set(hoodX[u] - hoodX[v], hoodY[u] - hoodY[v], hoodZ[u] - hoodZ[v]));
        return e1.lengthSquared() < 1e-9f ? 0 : Math.abs(e1.normalize().y);
    }

    /** A point {@code lift} outside the skirt. */
    void skirtAt(float angle, float y, float lift, Vector3f out) { point(angle, y, lift, out); }

    /** How far the skirt stands before the body's middle at a height. */
    float front(float y) { return skirtRadius(0, 0, 1, y); }

    /** A posed point's place on the straight body of the last wrap; also of a vertex, whose height there is about known. */
    void straighten(Vector3f posed) { bend.straighten(posed); }
    void straighten(int vertex, Vector3f posed) { bend.straighten(posed, restHeight[vertex]); }

    // ---- what stays outside ----------------------------------------------------------------------------------------------

    /** A ribbon on the back of the head moves back as one piece until it lies on the hood. */
    private float ornaments(LeashRing.Skin skin, IntPredicate shown) {
        float shift = 0;
        for (int i = 0; i < ornamentPart.length; i++) {
            if (!shown.test(ornamentPart[i])) continue;
            int end = ornamentStart[i] + ornamentCount[i];
            for (int j = ornamentStart[i]; j < end; j++) {
                skin.position(ornamentV[j], p);
                bend.straighten(p);
                float px = p.x, py = p.y, pz = p.z;
                // Quick exit test against the back-facing planes (a = 11, 12, 13, where NZ is largest).
                if (plane[12] - pz < 0 || plane[36] - NY[36] * py - NZ[36] * pz < 0 || plane[60] - NY[60] * py - NZ[60] * pz < 0
                        || plane[11] - NX[11] * px - NZ[11] * pz < 0 || plane[13] - NX[13] * px - NZ[13] * pz < 0
                        || plane[35] - NX[35] * px - NY[35] * py - NZ[35] * pz < 0
                        || plane[37] - NX[37] * px - NY[37] * py - NZ[37] * pz < 0) continue;
                float exit = Float.MAX_VALUE;
                boolean outside = false;
                for (int k = 0; k < NORMALS; k++) {
                    float inside = plane[k] - NX[k] * px - NY[k] * py - NZ[k] * pz;
                    if (inside < 0) { outside = true; break; }
                    if (NZ[k] > .3f) {
                        float d = inside / NZ[k];
                        if (d < exit) exit = d;
                    }
                }
                // with room for the badge pinned to its inner side
                if (!outside && exit > 0 && exit < 3 * unit) shift = Math.max(shift, exit + .4f * unit);
            }
        }
        return shift;
    }

    /** How far each sidelock has to go out, height by height, for its innermost hair to lie on the cloth. */
    private void locks(LeashRing.Skin skin, float bottom, float[] lift0, float[] lift1) {
        Arrays.fill(lift0, 0);
        Arrays.fill(lift1, 0);
        Arrays.fill(shallow[0], Float.MAX_VALUE);
        Arrays.fill(shallow[1], Float.MAX_VALUE);
        float step = (cape + LIFT_TOP * unit - bottom) / LIFTS;
        float invStep = 1f / step;
        float maxLiftY = cape + .6f * unit, aheadCutZ = opening - .5f * unit, capeLowY = cape - CAPE_DROP * unit;
        for (int vertex : lockPoints) {
            skin.position(vertex, p);
            bend.straighten(p, restHeight[vertex]);
            float x = p.x - axisX, z = p.z - axisZ;
            float angle = (float) Math.atan2(x, -z);
            float top = edge(angle);
            if (p.y > maxLiftY || p.z < aheadCutZ && p.y > top + .2f * unit) continue;
            float r = (float) Math.sqrt(x * x + z * z);
            if (r < 1e-4f) continue;
            float y = Math.max(p.y, hem);
            float sin = x / r, cos = -z / r;
            float need = skirtRadius(angle, sin, cos, y) + flare(Math.abs(angle), top, y)
                    + (BAND_THICK + (y > capeLowY && p.z > opening ? CAPE_OUT : 0)) * unit - r;
            int side = over[vertex] - 1, at = Math.clamp((int) ((p.y - bottom) * invStep), 0, LIFTS - 1);
            need /= Math.max(.5f, (x * (side == 0 ? OUT_X : -OUT_X) + z * OUT_Z) / r);
            float[] dst = side == 0 ? lift0 : lift1;
            if (need > dst[at]) dst[at] = need;
            if (need < shallow[side][at]) shallow[side][at] = need;
        }
        // its inner half lies in the cloth, the outer half on it
        float sinkMin = LOCK_SINK * unit, maxOut = 2.5f * unit;
        for (int side = 0; side < 2; side++) {
            float[] dst = side == 0 ? lift0 : lift1;
            float[] sh = shallow[side];
            for (int k = 0; k < LIFTS; k++) if (dst[k] > 0)
                dst[k] = Math.clamp(dst[k] - Math.max(sinkMin, LOCK_HALF * (dst[k] - sh[k])), 0, maxOut);
            // a lock slants out evenly from its root and never in again below: it hangs
            float steepest = 0;
            for (int k = LIFTS - 1; k >= 0; k--) steepest = Math.max(steepest, Math.min(dst[k] / (LIFTS - k), dst[k] / (LIFTS * .55f)));
            for (int k = LIFTS - 1; k >= 0; k--) dst[k] = Math.max(Math.max(dst[k], dst[k + 1]), Math.min(steepest * (LIFTS - k), dst[0]));
        }
    }

    /** Whether {@link #clear} may move this vertex. */
    public boolean over(int vertex) { return vertex >= 0 && vertex < over.length && (over[vertex] != 0 || tailor != null && tailor.slot(vertex) >= 0); }

    /** Moves a posed vertex (model units) of what hangs over the coat out onto the cloth of the last {@link #build}. */
    public void clear(int vertex, Vector3f posed) { clear(own, vertex, posed); }

    /** Moves a posed vertex (model units) of what hangs over the coat out onto the cloth of {@code snap}. */
    public void clear(Snapshot snap, int vertex, Vector3f posed) {
        if (!snap.built || !over(vertex)) return;
        byte kind = over[vertex];
        if (kind == 0) {
            int at = tailor.slot(vertex) * 3;
            float x = snap.offsets[at], z = snap.offsets[at + 2];
            if (x != 0 || z != 0) posed.add(snap.clearToWorld.m00() * x + snap.clearToWorld.m20() * z, snap.clearToWorld.m01() * x + snap.clearToWorld.m21() * z,
                    snap.clearToWorld.m02() * x + snap.clearToWorld.m22() * z);
            return;
        }
        snap.clearToRoot.transformPosition(posed);
        if (kind == 3) posed.z += snap.shift;
        else {
            float at = (posed.y - snap.bottom) / (snap.cape + LIFT_TOP * snap.unit - snap.bottom) * LIFTS;
            if (at < LIFTS) {
                float[] dst = kind == 1 ? snap.lift0 : snap.lift1;
                int k = Math.max(0, (int) at);
                float share = Math.clamp(at - k, 0f, 1f), out = dst[k] + (dst[k + 1] - dst[k]) * share;
                posed.x += (kind == 1 ? OUT_X : -OUT_X) * out;
                posed.z += OUT_Z * out;
            }
        }
        snap.clearToWorld.transformPosition(posed);
    }

    // ---- the mesh --------------------------------------------------------------------------------------------------------

    /** Triangles of the last {@link #build}, in model units; the first {@link #length()} floats are valid. */
    public float[] vertices() { return mesh; }
    public int length() { return length; }
    /** Compact quads of the last {@link #build}, in model units. */
    public Snapshot snapshot() { return own; }

    /** Bends a grid of the straight cloth with the body. */
    private void bendGrid(int count, float[] sx, float[] sy, float[] sz, float[] wx, float[] wy, float[] wz) {
        for (int i = 0; i < count; i++) {
            bend.bend(outPoint.set(sx[i], sy[i], sz[i]));
            wx[i] = outPoint.x; wy[i] = outPoint.y; wz[i] = outPoint.z;
        }
    }

    private void emit(Snapshot target, boolean writeTriangles, LeashRing.Skin skin, IntPredicate shown) {
        triangles = writeTriangles;
        target.ensureQuads(1200 * QUAD);
        Arrays.fill(target.shades, 1);
        bendGrid(HOOD_VERTS, hoodX, hoodY, hoodZ, hoodWX, hoodWY, hoodWZ);
        bendGrid(SKIRT_VERTS, skirtX, skirtY, skirtZ, skirtWX, skirtWY, skirtWZ);
        sway();
        gather();
        normals(ROWS, ARCH1, hoodWX, hoodWY, hoodWZ, hoodWNX, hoodWNY, hoodWNZ);
        normals(FALLS, COLUMNS, skirtWX, skirtWY, skirtWZ, skirtWNX, skirtWNY, skirtWNZ);
        for (int r = 0; r + 1 < ROWS; r++) {
            int row0 = r * ARCH1, row1 = (r + 1) * ARCH1;
            for (int i = 0; i < ARCH; i++) {
                emitGridQuad(target, writeTriangles, tailor.hood, (r * ARCH + i) * 8,
                        hoodWX, hoodWY, hoodWZ, hoodWNX, hoodWNY, hoodWNZ, row0 + i, row0 + i + 1, row1 + i + 1, row1 + i);
            }
        }
        for (int i = 0; i < COLUMNS; i++) {
            int j = (i + 1) % COLUMNS;
            boolean front = i < FRONT.length - 1;
            for (int k = 0; k + 1 < FALLS; k++) {
                int k0 = k * COLUMNS, k1 = (k + 1) * COLUMNS;
                tailor.skirt(i, front, (skirtY[k0 + i] - hem) / unit, corners, 0);
                tailor.skirt(j, front, (skirtY[k0 + j] - hem) / unit, corners, 2);
                tailor.skirt(j, front, (skirtY[k1 + j] - hem) / unit, corners, 4);
                tailor.skirt(i, front, (skirtY[k1 + i] - hem) / unit, corners, 6);
                emitGridQuad(target, writeTriangles, corners, 0,
                        skirtWX, skirtWY, skirtWZ, skirtWNX, skirtWNY, skirtWNZ, k0 + i, k0 + j, k1 + j, k1 + i);
            }
        }
        if (writeTriangles) cloth = length;
        hemInside(target, writeTriangles);
        capeEdge(target, writeTriangles);
        band(target, writeTriangles);
        tailor.sew(skin, shown, target.shift);
        peg(target, writeTriangles);
    }

    // ---- how the cloth moves -----------------------------------------------------------------------------------------------

    /** How far the body pressed out of its rest height lifts the hem: the coat does not grow with it. */
    private float rise(float low, float high) {
        float straight = 0, posed = 0, half = STANDARD_HALF_WIDTH * unit * .8f;
        for (int side = 0; side < 4; side++) {
            float x = axisX + half * (side == 0 ? 1 : side == 1 ? -1 : 0), z = axisZ + half * (side == 2 ? 1 : side == 3 ? -1 : 0);
            for (int k = 0; k <= 4; k++) {
                float y = low + (high - low) * k / 4;
                bend.bend(outPoint.set(x, y, z));
                if (k > 0) { posed += outPoint.distance(e1); straight += (high - low) / 4; }
                e1.set(outPoint);
            }
        }
        return Math.clamp((posed / straight - 1.02f) * (high - low) * .5f, 0, RISE * unit);
    }

    /**
     * The hem's lag behind the body: at {@link #SECTORS} places round it a point with some inertia is drawn back to where the body holds
     * the hem, damped so that it comes to rest without a bounce. Kept by the caller for each body that is drawn.
     */
    public static final class Swing {
        private final float[] away = new float[SECTORS * 3], speed = new float[SECTORS * 3], last = new float[SECTORS * 3], pull = new float[SECTORS * 3];
        private boolean ready;
        /** How far the skirt has fallen in, and where to. */
        private float tuck, goal;
        public void reset() { ready = false; }
        /** Whether the hem hangs still. */
        public boolean still() {
            if (!ready) return true;
            if (Math.abs(tuck - goal) > .01f) return false;
            for (int i = 0; i < away.length; i++) if (Math.abs(away[i]) > .015f || Math.abs(speed[i]) > .12f) return false;
            return true;
        }
    }
    /**
     * Whether a camera-relative block-space model transform moved (blocks) or turned since the previous frame,
     * subtracting camera coordinates in double before narrowing to float so large world positions stay stable.
     */
    public static boolean hasMoved(Matrix4f prevLocal, double prevCamX, double prevCamY, double prevCamZ,
                                   Matrix4f nowLocal, double nowCamX, double nowCamY, double nowCamZ) {
        float dx = nowLocal.m30() - prevLocal.m30() + (float) (nowCamX - prevCamX);
        float dy = nowLocal.m31() - prevLocal.m31() + (float) (nowCamY - prevCamY);
        float dz = nowLocal.m32() - prevLocal.m32() + (float) (nowCamZ - prevCamZ);
        return Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > .002f
                || Math.abs(nowLocal.m00() - prevLocal.m00()) + Math.abs(nowLocal.m02() - prevLocal.m02()) + Math.abs(nowLocal.m11() - prevLocal.m11()) > .0004f;
    }

    /**
     * Transform from the previous frame's model space to the current frame's model space, in model units (16 per block).
     * Camera positions are subtracted in double before narrowing to float.
     */
    public static void worldDelta(Matrix4f prevLocal, double prevCamX, double prevCamY, double prevCamZ,
                                  Matrix4f nowLocal, double nowCamX, double nowCamY, double nowCamZ,
                                  Matrix4f out, Matrix4f scratch) {
        scratch.set(prevLocal);
        scratch.m30(scratch.m30() + (float) (prevCamX - nowCamX));
        scratch.m31(scratch.m31() + (float) (prevCamY - nowCamY));
        scratch.m32(scratch.m32() + (float) (prevCamZ - nowCamZ));
        out.set(nowLocal).invert().mul(scratch);
        out.m30(out.m30() * MODEL_UNITS_PER_BLOCK);
        out.m31(out.m31() * MODEL_UNITS_PER_BLOCK);
        out.m32(out.m32() * MODEL_UNITS_PER_BLOCK);
    }

    private static final int SECTORS = 12;
    /** Heavy oiled cloth: moderate natural frequency (rad/s), lightly underdamped so it swings out and settles in 1-2 beats, share of motion felt, max lag (in body units), and reset gap. */
    private static final float SWING = 12, SWING_DAMP = .50f, SWING_FELT = .20f, SWING_MOST = .75f, SWING_GAP = .3f;
    private static final float SWING_SIZE_MIN = .35f, SWING_SIZE_MAX = 1.2f;
    /** How fast a skirt in the air falls in and one set down spreads again, and how much of its width it then has left. */
    private static final float TUCK_RATE = 7, TUCKED = .2f;
    private float tuck;

    private static int sector(int k) { return Math.round(k * (float) COLUMNS / SECTORS) % COLUMNS; }

    private void sway() {
        Arrays.fill(swayX, 0); Arrays.fill(swayY, 0); Arrays.fill(swayZ, 0);
        if (swing == null) return;
        var s = swing;
        if (!s.ready || swingTime < 0 || swingTime > SWING_GAP) {
            Arrays.fill(s.away, 0); Arrays.fill(s.speed, 0); Arrays.fill(s.pull, 0);
            for (int k = 0; k < SECTORS; k++) hemAt(sector(k), s.last, k * 3);
            s.ready = true;
            return;
        }
        float size = Math.clamp(unit * swingScale, SWING_SIZE_MIN, SWING_SIZE_MAX);
        float capD = 60f * unit;
        if (swingTime > 0) for (int k = 0; k < SECTORS; k++) {
            int at = k * 3;
            p.set(s.last[at], s.last[at + 1], s.last[at + 2]);
            a.set(s.away[at], s.away[at + 1], s.away[at + 2]);
            b.set(s.speed[at], s.speed[at + 1], s.speed[at + 2]);
            c.set(s.pull[at], s.pull[at + 1], s.pull[at + 2]);
            if (swingDelta != null) {
                swingDelta.transformPosition(p); swingDelta.transformDirection(a); swingDelta.transformDirection(b); swingDelta.transformDirection(c);
            }
            hemAt(sector(k), s.last, at);
            // the hem keeps its own speed while the body changes its; scaled by body size so small bodies swing less
            d.set(s.last[at], s.last[at + 1], s.last[at + 2]).sub(p).mul(SWING_FELT * size / swingTime);
            if (d.length() > capD) d.normalize(capD);
            b.sub(d).add(c);
            int steps = Math.max(1, (int) Math.ceil(swingTime * 120));
            float dt = swingTime / steps;
            for (int i = 0; i < steps; i++) {
                b.fma(-SWING * SWING * dt, a).mul(Math.max(0, 1 - 2 * SWING_DAMP * SWING * dt));
                a.fma(dt, b);
            }
            if (a.length() > SWING_MOST * unit) a.normalize(SWING_MOST * unit);
            s.away[at] = a.x; s.away[at + 1] = a.y; s.away[at + 2] = a.z;
            s.speed[at] = b.x; s.speed[at + 1] = b.y; s.speed[at + 2] = b.z;
            s.pull[at] = d.x; s.pull[at + 1] = d.y; s.pull[at + 2] = d.z;
        }
        for (int k = 0; k < SECTORS; k++) {
            int from = Math.round(k * (float) COLUMNS / SECTORS), to = Math.round((k + 1) * (float) COLUMNS / SECTORS), i0 = k * 3, i1 = (k + 1) % SECTORS * 3;
            for (int i = from; i < to; i++) {
                float t = (i - from) / (float) (to - from);
                swayX[i] = s.away[i0] + (s.away[i1] - s.away[i0]) * t;
                swayY[i] = s.away[i0 + 1] + (s.away[i1 + 1] - s.away[i0 + 1]) * t;
                swayZ[i] = s.away[i0 + 2] + (s.away[i1 + 2] - s.away[i0 + 2]) * t;
            }
        }
    }

    private void hemAt(int column, float[] out, int at) {
        int i = (FALLS - 1) * COLUMNS + column;
        out[at] = skirtWX[i]; out[at + 1] = skirtWY[i]; out[at + 2] = skirtWZ[i];
    }

    /** Depth of a wave of this length in cloth that has {@code spare} of its length more than there is room for. */
    private static float depth(float wave, float spare) { return spare <= 0 ? 0 : wave / (float) Math.PI * (float) Math.sqrt(spare); }

    /**
     * Lays the cloth to spare in folds. Each column of the skirt is as long as on the straight body: pressed together it creases across,
     * and where the body narrows round it the hanging folds deepen; stretched they smooth out. The hood gathers over the cape's edge.
     */
    private void gather() {
        // each column's own spare length, and that of the cloth round it
        for (int i = 0; i < COLUMNS; i++) {
            float straight = 0, posed = 0;
            for (int k = 0; k + 1 < FALLS; k++) {
                int p0 = k * COLUMNS + i, p1 = p0 + COLUMNS;
                straight += dist(skirtX, skirtY, skirtZ, p0, p1);
                posed += dist(skirtWX, skirtWY, skirtWZ, p0, p1);
            }
            creases[i] = straight / Math.max(.1f, posed) - 1;
            int m = FALLS / 2 * COLUMNS, j = (i + 1) % COLUMNS;
            folds[i] = dist(skirtX, skirtY, skirtZ, m + i, m + j) / Math.max(.01f, dist(skirtWX, skirtWY, skirtWZ, m + i, m + j)) - 1;
            frees[i] = tailor.free(wrappedAngles[i]);
            float away = Math.abs(wrappedAngles[i]) - openingAngle;
            float wide = Math.clamp((away + .1f) / .8f, 0f, 1f);
            widths[i] = wide * wide * (3 - 2 * wide);
        }
        smooth(creases); smooth(folds); smooth(folds);
        float base = (float) Math.PI * FOLD / HANG;
        base *= base;
        for (int i = 0; i < COLUMNS; i++) {
            float a0 = wrappedAngles[i], free = frees[i], wide = widths[i];
            float deep = Math.min(FOLD_MOST, depth(HANG, base + folds[i])) * wide * free, across = Math.min(CREASE_MOST, depth(CREASE, creases[i] - .01f)) * (.35f + .65f * wide) * free;
            float phase = (Math.abs(a0) - openingAngle) / ((float) Math.PI - openingAngle) * (float) Math.PI * FOLDS;
            float hang = (float) Math.cos(phase) * deep + Math.max(0, deep - FOLD), slant = .9f * (float) Math.sin(a0 * 3);
            float top = tops[i], out = (FLARE_FRONT + (FLARE - FLARE_FRONT) * wide) * (1 - (1 - TUCKED) * tuck);
            for (int k = 1; k < FALLS; k++) {
                int idx = k * COLUMNS + i;
                float y = skirtY[idx], t = Math.clamp((top - y) / (top - hem), 0f, 1f), late = t * (float) Math.sqrt(t);
                float under = Math.min(cape - CAPE_DROP * unit, top - BAND_WIDTH * unit) - y, fade = Math.clamp(under / (.7f * unit), 0f, 1f);
                float crease = (1 - (float) Math.cos(2 * Math.PI * (y - hem) / (CREASE * unit) + slant)) / 2;
                float off = hang * late + 2 * across * fade * crease;
                float valley = deep * late * (1 - (float) Math.cos(phase)) + 2 * across * fade * (1 - crease);
                skirtTone[idx] = 1 - Math.min(SHADE_MOST, SHADE * valley);
                bend.turn(y, e1.set(colSin[i], 0, -colCos[i]));
                // the hem swings in only as far as it stands out
                float in = swayX[i] * e1.x + swayY[i] * e1.y + swayZ[i] * e1.z, back = Math.max(0, -.6f * out * unit - in);
                // and bells out as the body drops away under it
                off = off * unit + (back + Math.max(0, swayY[i]) * .5f) * late;
                skirtWX[idx] += swayX[i] * late + e1.x * off;
                skirtWY[idx] = Math.max(minFloorY, skirtWY[idx] + swayY[i] * .6f * late + e1.y * off);
                skirtWZ[idx] += swayZ[i] * late + e1.z * off;
            }
            skirtTone[i] = 1;
            for (int idx = i; idx < COLUMNS; idx += COLUMNS) skirtWY[idx] = Math.max(minFloorY, skirtWY[idx]);
        }
        boolean any = false;
        for (int s = 0; s < SECTORS; s++) {
            float angle = (float) (2 * Math.PI * s / SECTORS), straight = 0, posed = 0;
            for (int k = 0; k <= 3; k++) {
                wall(angle, cape + GATHER * unit * k / 3, 0, a);
                if (k > 0) straight += a.distance(b);
                b.set(a);
                bend.bend(a);
                if (k > 0) posed += a.distance(c);
                c.set(a);
            }
            gathers[s] = Math.min(GATHER_MOST, depth(GATHER, straight / Math.max(.1f, posed) - 1.015f)) * tailor.free(wrap(angle));
            any |= gathers[s] > .004f;
        }
        for (int idx = 0; idx < HOOD_VERTS; idx++) {
            float y = hoodY[idx], over = (y - cape) / (GATHER * unit);
            hoodTone[idx] = 1;
            if (any && over > .02f && over < .98f) {
                float x = hoodX[idx] - axisX, z = hoodZ[idx] - axisZ, r = (float) Math.sqrt(x * x + z * z);
                if (r > unit) {
                    float at = (float) (Math.atan2(x, -z) / (2 * Math.PI) + 1) * SECTORS;
                    int s0 = (int) at % SECTORS;
                    float share = at - (int) at, wave = (float) Math.sin(Math.PI * over), rim = Math.clamp((hoodZ[idx] - opening) / (1.5f * unit), 0f, 1f);
                    float off = 2 * (gathers[s0] + (gathers[(s0 + 1) % SECTORS] - gathers[s0]) * share) * wave * wave * rim * unit;
                    hoodTone[idx] = 1 - Math.min(SHADE_MOST, SHADE * 1.4f * (gathers[s0] + (gathers[(s0 + 1) % SECTORS] - gathers[s0]) * share) * rim * (1 - wave) * (over < .5f ? 1 : .5f));
                    bend.turn(y, e1.set(x / r, 0, z / r));
                    hoodWX[idx] += e1.x * off; hoodWY[idx] += e1.y * off; hoodWZ[idx] += e1.z * off;
                }
            }
            hoodWY[idx] = Math.max(minFloorY, hoodWY[idx]);
        }
    }
    /** Length of one hanging fold round the hem. */
    private static final float HANG = 36f / FOLDS;

    private static float dist(float[] x, float[] y, float[] z, int i, int j) {
        float dx = x[i] - x[j], dy = y[i] - y[j], dz = z[i] - z[j];
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Evens out what each column says with its neighbours round the coat. */
    private static void smooth(float[] v) {
        int n = v.length;
        float first = v[0], before = v[n - 1];
        for (int i = 0; i < n; i++) {
            float now = v[i], next = i + 1 < n ? v[i + 1] : first;
            v[i] = (before + 2 * now + next) / 4;
            before = now;
        }
    }

    private void normals(int rows, int columns, float[] gx, float[] gy, float[] gz, float[] ox, float[] oy, float[] oz) {
        bend.bend(outPoint.set(axisX, cape - 2 * unit, axisZ));
        float midX = outPoint.x, midY = outPoint.y, midZ = outPoint.z;
        for (int r = 0; r < rows; r++) {
            int r0 = r > 0 ? r - 1 : 0, r1 = r + 1 < rows ? r + 1 : rows - 1;
            int row = r * columns, row0 = r0 * columns, row1 = r1 * columns;
            for (int c = 0; c < columns; c++) {
                int c0 = c > 0 ? c - 1 : 0, c1 = c + 1 < columns ? c + 1 : columns - 1;
                int idx = row + c;
                int iA = row1 + c, iB = row0 + c, iC = row + c1, iD = row + c0;
                float e1x = gx[iA] - gx[iB], e1y = gy[iA] - gy[iB], e1z = gz[iA] - gz[iB];
                float e2x = gx[iC] - gx[iD], e2y = gy[iC] - gy[iD], e2z = gz[iC] - gz[iD];
                float nx = e1y * e2z - e1z * e2y;
                float ny = e1z * e2x - e1x * e2z;
                float nz = e1x * e2y - e1y * e2x;
                float refX = gx[idx] - midX, ryv = gy[idx] - midY, refZ = gz[idx] - midZ;
                float lenSq = nx * nx + ny * ny + nz * nz;
                if (lenSq < 1e-9f) {
                    nx = refX; ny = ryv; nz = refZ;
                    lenSq = Math.max(1e-9f, nx * nx + ny * ny + nz * nz);
                }
                float inv = 1f / (float) Math.sqrt(lenSq);
                nx *= inv; ny *= inv; nz *= inv;
                if (nx * refX + ny * ryv + nz * refZ < 0) { nx = -nx; ny = -ny; nz = -nz; }
                ox[idx] = nx; oy[idx] = ny; oz[idx] = nz;
            }
        }
    }
    private final float[] corners = new float[8];

    /** A flat piece of the fittings in the coat's frame: from its upper corner towards greater angles, then down. */
    void face(float[] uv, Vector3f p0, Vector3f p1, Vector3f p2, Vector3f p3, float u0, float v0, float u1, float v1) {
        e1.set(p2).sub(p0).cross(e2.set(p3).sub(p1));
        if (e1.lengthSquared() < 1e-10f) e1.set(0, 1, 0); else e1.normalize();
        quad(sewn, triangles, uv, p0, e1, u0, v0, p1, e1, u1, v0, p2, e1, u1, v1, p3, e1, u0, v1);
    }

    private final Vector3f a = new Vector3f(), b = new Vector3f(), c = new Vector3f(), d = new Vector3f(),
            na = new Vector3f(), nb = new Vector3f(), n = new Vector3f(), e1 = new Vector3f(), e2 = new Vector3f();

    /** The hood's lower edge, falling over the skirt from the opening's right end round the back to its left end. */
    private void capeEdge(Snapshot target, boolean writeTriangles) {
        int count = 2 * ROWS - 1;
        for (int i = 0; i + 1 < count; i++) {
            int i0 = capeIndex(i), i1 = capeIndex(i + 1);
            float fx0 = hoodX[i0], fy0 = hoodY[i0], fz0 = hoodZ[i0];
            float fx1 = hoodX[i1], fy1 = hoodY[i1], fz1 = hoodZ[i1];
            outward(fx0, fz0, na);
            outward(fx1, fz1, nb);
            a.set(fx0, fy0, fz0);
            b.set(fx1, fy1, fz1);
            lower(fx1, fy1, fz1, CAPE_DROP, c);
            lower(fx0, fy0, fz0, CAPE_DROP, d);
            tailor.cape(i, 0, corners, 0);
            tailor.cape(i + 1, 0, corners, 2);
            tailor.cape(i + 1, CAPE_DROP, corners, 4);
            tailor.cape(i, CAPE_DROP, corners, 6);
            quad(target, writeTriangles, corners, a, na, b, nb, c, nb, d, na);
            // its underside, back to the skirt
            a.set(c).fma(-CAPE_OUT * unit, nb).add(0, .3f * unit, 0);
            b.set(d).fma(-CAPE_OUT * unit, na).add(0, .3f * unit, 0);
            quad(target, writeTriangles, RaincoatTailor.INSIDE, d, na, 0, 0, c, nb, 1, 0, a, nb, 1, 1, b, na, 0, 1);
        }
    }

    static int capeIndex(int i) { return i < ROWS ? i * ARCH1 : (2 * ROWS - 2 - i) * ARCH1 + ARCH; }

    private void outward(float x, float z, Vector3f out) {
        out.set(x - axisX, 0, z - axisZ);
        if (out.lengthSquared() < 1e-8f) out.set(0, 0, 1);
        out.normalize();
    }

    /** A point of the cape's edge: it follows the skirt down, a layer of cloth and a little air outside it. */
    private void lower(float fx, float fy, float fz, float drop, Vector3f into) {
        float t = drop / CAPE_DROP, angle = (float) Math.atan2(fx - axisX, axisZ - fz), y = fy - drop * unit;
        point(angle, y, CAPE_OUT * t * unit, into);
    }

    static float wrap(float angle) { return angle > Math.PI ? angle - (float) (2 * Math.PI) : angle; }

    /** The inside of the hem, seen when the body leaves the ground. */
    private void hemInside(Snapshot target, boolean writeTriangles) {
        int row = (FALLS - 1) * COLUMNS;
        float[] uv = RaincoatTailor.INSIDE;
        float under = (.6f + .9f * tuck) * unit;
        for (int i = 0; i < COLUMNS; i++) {
            int j = (i + 1) % COLUMNS, qBase = target.quadLength;
            target.ensureQuads(qBase + QUAD);
            for (int k = 0; k < 4; k++) {
                int at = k == 0 || k == 3 ? i : j;
                float x = skirtWX[row + at], y = skirtWY[row + at], z = skirtWZ[row + at];
                if (k > 1) {
                    bend.turn(hem, e1.set(colSin[at], 0, -colCos[at]));
                    x -= under * e1.x; y = Math.max(minFloorY, y - under * e1.y + .35f * unit); z -= under * e1.z;
                }
                write(target.quads, qBase + k * 8, x, y, z, 0, -1, 0, inU(uv, k == 0 || k == 3 ? 0 : 1), inV(uv, k < 2 ? 0 : 1));
            }
            target.quadLength = qBase + QUAD;
            if (writeTriangles) copyQuadToMesh(target.quads, qBase);
        }
    }

    /**
     * The turned-back edge of the opening: along the arch of the hood, then down both cheeks and under the mouth, closing the gap between
     * the cloth and what is under it.
     */
    private void band(Snapshot target, boolean writeTriangles) {
        float wide = BAND_WIDTH * unit, thick = BAND_THICK * unit, in = (PAD + .3f) * unit;
        for (int i = 0; i < ARCH; i++) {
            na.set(hoodX[i] - axisX, hoodY[i] - cape, 0).normalize();
            nb.set(hoodX[i + 1] - axisX, hoodY[i + 1] - cape, 0).normalize();
            float u0 = tailor.border[i] / tailor.border[ARCH], u1 = tailor.border[i + 1] / tailor.border[ARCH];
            c.set(hoodX[i + 1], hoodY[i + 1], hoodZ[i + 1]).fma(thick, nb).add(0, 0, -.1f * unit);
            d.set(hoodX[i], hoodY[i], hoodZ[i]).fma(thick, na).add(0, 0, -.1f * unit);
            a.set(hoodX[i], hoodY[i], hoodZ[i]).fma(thick, na).add(0, 0, wide);
            b.set(hoodX[i + 1], hoodY[i + 1], hoodZ[i + 1]).fma(thick, nb).add(0, 0, wide);
            quad(target, writeTriangles, RaincoatTailor.BAND, a, na, u0, 0, b, nb, u1, 0, c, nb, u1, 1, d, na, u0, 1);
            n.set(0, 0, 1);
            e1.set(a).fma(-2 * thick, na);
            e2.set(b).fma(-2 * thick, nb);
            quad(target, writeTriangles, RaincoatTailor.EDGING, a, n, u0, 0, b, n, u1, 0, e2, n, u1, 1, e1, n, u0, 1);
            n.set(0, 0, -1);
            a.set(hoodX[i], hoodY[i], hoodZ[i]).fma(-in, na).add(0, 0, .05f * unit);
            b.set(hoodX[i + 1], hoodY[i + 1], hoodZ[i + 1]).fma(-in, nb).add(0, 0, .05f * unit);
            quad(target, writeTriangles, RaincoatTailor.EDGING, d, n, u0, 0, c, n, u1, 0, b, n, u1, 1, a, n, u0, 1);
        }
        for (int i = 0; i + 1 < FRONT.length; i++) {
            float a0 = angles[i], a1 = angles[i + 1], s0 = colSin[i], c0 = colCos[i], s1 = colSin[i + 1], c1 = colCos[i + 1];
            float u0 = (FRONT[i] + 1) / 4, u1 = (FRONT[i + 1] + 1) / 4;
            float deep = Math.min(wide, (Math.min(tops[i], tops[i + 1]) - hem) * .36f);
            na.set(s0, 0, -c0);
            nb.set(s1, 0, -c1);
            point(a0, s0, c0, tops[i], thick, a);
            point(a1, s1, c1, tops[i + 1], thick, b);
            point(a1, s1, c1, tops[i + 1] - deep, thick, c);
            point(a0, s0, c0, tops[i] - deep, thick, d);
            quad(target, writeTriangles, RaincoatTailor.BAND, a, na, u0, 1, b, nb, u1, 1, c, nb, u1, 0, d, na, u0, 0);
            n.set(0, -1, 0);
            point(a0, s0, c0, tops[i] - deep, -.02f * unit, e1);
            point(a1, s1, c1, tops[i + 1] - deep, -.02f * unit, e2);
            quad(target, writeTriangles, RaincoatTailor.EDGING, d, n, u0, 0, c, n, u1, 0, e2, n, u1, 1, e1, n, u0, 1);
            n.set(0, 1, 0);
            skinPoint(a1, s1, c1, tops[i + 1], c);
            skinPoint(a0, s0, c0, tops[i], d);
            // the cloth that tucks in against the cheeks
            quad(target, writeTriangles, RaincoatTailor.PLAIN, a, n, u0, 0, b, n, u1, 0, c, n, u1, 1, d, n, u0, 1);
        }
    }

    /** The place on the bare skin just under the front edge, where the border tucks in. */
    private void skinPoint(float angle, float sin, float cos, float y, Vector3f out) {
        y -= .1f * unit;
        float r = radius(hFlesh, angle, sin, cos, y) - 1.3f * unit; // the body narrows towards its sole
        out.set(axisX + sin * r, y, axisZ - cos * r);
    }

    /** The wooden peg that closes the front, held by a loop of cord on either side. */
    private void peg(Snapshot target, boolean writeTriangles) {
        float y = (chin + hem) / 2 + .02f * unit, high = .28f * unit, half = .7f * unit;
        float rMid = skirtRadius(0, 0, 1, y);
        for (int side = -1; side <= 1; side += 2) {
            float from = side * .45f * unit, to = side * 1.6f * unit;
            n.set(0, 0, -1);
            point(from / rMid, y + .1f * unit, .5f * unit, a);
            point(to / rMid, y + .1f * unit, .3f * unit, b);
            point(to / rMid, y - .1f * unit, .3f * unit, c);
            point(from / rMid, y - .1f * unit, .5f * unit, d);
            quad(target, writeTriangles, RaincoatTailor.LOOP, a, n, 0, 0, b, n, 1, 0, c, n, 1, 1, d, n, 0, 1);
        }
        point(0, 0, 1, y, .28f * unit, p);
        box(target, writeTriangles, axisX - half, axisX + half, y - high, y + high, p.z - .45f * unit, p.z);
    }

    private void box(Snapshot target, boolean writeTriangles, float x0, float x1, float y0, float y1, float z0, float z1) {
        float[] uv = RaincoatTailor.PEG;
        n.set(0, 0, -1); quad(target, writeTriangles, uv, a.set(x0, y1, z0), n, 0, 0, b.set(x1, y1, z0), n, 1, 0, c.set(x1, y0, z0), n, 1, 1, d.set(x0, y0, z0), n, 0, 1);
        n.set(0, 1, 0); quad(target, writeTriangles, uv, a.set(x0, y1, z1), n, 0, 0, b.set(x1, y1, z1), n, 1, 0, c.set(x1, y1, z0), n, 1, .3f, d.set(x0, y1, z0), n, 0, .3f);
        n.set(0, -1, 0); quad(target, writeTriangles, uv, a.set(x0, y0, z0), n, 0, .7f, b.set(x1, y0, z0), n, 1, .7f, c.set(x1, y0, z1), n, 1, 1, d.set(x0, y0, z1), n, 0, 1);
        n.set(-1, 0, 0); quad(target, writeTriangles, uv, a.set(x0, y1, z1), n, 0, 0, b.set(x0, y1, z0), n, .2f, 0, c.set(x0, y0, z0), n, .2f, 1, d.set(x0, y0, z1), n, 0, 1);
        n.set(1, 0, 0); quad(target, writeTriangles, uv, a.set(x1, y1, z0), n, .8f, 0, b.set(x1, y1, z1), n, 1, 0, c.set(x1, y0, z1), n, 1, 1, d.set(x1, y0, z0), n, .8f, 1);
    }

    private void emitGridQuad(Snapshot target, boolean writeTriangles, float[] at, int from,
                              float[] wx, float[] wy, float[] wz, float[] wnx, float[] wny, float[] wnz, int i0, int i1, int i2, int i3) {
        int qBase = target.quadLength;
        target.ensureQuads(qBase + QUAD);
        float[] qbuf = target.quads;
        write(qbuf, qBase, wx[i0], wy[i0], wz[i0], wnx[i0], wny[i0], wnz[i0], at[from], at[from + 1]);
        write(qbuf, qBase + 8, wx[i1], wy[i1], wz[i1], wnx[i1], wny[i1], wnz[i1], at[from + 2], at[from + 3]);
        write(qbuf, qBase + 16, wx[i2], wy[i2], wz[i2], wnx[i2], wny[i2], wnz[i2], at[from + 4], at[from + 5]);
        write(qbuf, qBase + 24, wx[i3], wy[i3], wz[i3], wnx[i3], wny[i3], wnz[i3], at[from + 6], at[from + 7]);
        float[] tone = wx == hoodWX ? hoodTone : skirtTone;
        int v = qBase / 8;
        target.shades[v] = tone[i0]; target.shades[v + 1] = tone[i1]; target.shades[v + 2] = tone[i2]; target.shades[v + 3] = tone[i3];
        target.quadLength = qBase + QUAD;
        if (writeTriangles) { copyQuadToMesh(qbuf, qBase); toneMesh(target.shades, v); }
    }

    /** A quad whose corners lie at these places of the sheet. */
    private void quad(Snapshot target, boolean writeTriangles, float[] at,
                      Vector3f p0, Vector3f n0, Vector3f p1, Vector3f n1, Vector3f p2, Vector3f n2, Vector3f p3, Vector3f n3) {
        int qBase = target.quadLength;
        target.ensureQuads(qBase + QUAD);
        float[] qbuf = target.quads;
        writeTransformed(qbuf, qBase, p0, n0, at[0], at[1]);
        writeTransformed(qbuf, qBase + 8, p1, n1, at[2], at[3]);
        writeTransformed(qbuf, qBase + 16, p2, n2, at[4], at[5]);
        writeTransformed(qbuf, qBase + 24, p3, n3, at[6], at[7]);
        target.quadLength = qBase + QUAD;
        if (writeTriangles) copyQuadToMesh(qbuf, qBase);
    }

    private void quad(Snapshot target, boolean writeTriangles, float[] uv,
                      Vector3f p0, Vector3f n0, float u0, float v0, Vector3f p1, Vector3f n1, float u1, float v1,
                      Vector3f p2, Vector3f n2, float u2, float v2, Vector3f p3, Vector3f n3, float u3, float v3) {
        int qBase = target.quadLength;
        target.ensureQuads(qBase + QUAD);
        float[] qbuf = target.quads;
        writeTransformed(qbuf, qBase, p0, n0, inU(uv, u0), inV(uv, v0));
        writeTransformed(qbuf, qBase + 8, p1, n1, inU(uv, u1), inV(uv, v1));
        writeTransformed(qbuf, qBase + 16, p2, n2, inU(uv, u2), inV(uv, v2));
        writeTransformed(qbuf, qBase + 24, p3, n3, inU(uv, u3), inV(uv, v3));
        target.quadLength = qBase + QUAD;
        if (writeTriangles) copyQuadToMesh(qbuf, qBase);
    }

    private void copyQuadToMesh(float[] qbuf, int qBase) {
        if (length + 2 * TRIANGLE > mesh.length) mesh = Arrays.copyOf(mesh, mesh.length * 2);
        System.arraycopy(qbuf, qBase, mesh, length, 24);
        length += 24;
        System.arraycopy(qbuf, qBase, mesh, length, 8);
        System.arraycopy(qbuf, qBase + 16, mesh, length + 8, 16);
        length += 24;
    }

    /** The triangles of previews and checks carry the shade as the length of their normals. */
    private void toneMesh(float[] shades, int v) {
        int at = length - 2 * TRIANGLE;
        for (int corner = 0; corner < 6; corner++) {
            float shade = shades[v + (corner < 3 ? corner : corner == 3 ? 0 : corner - 2)];
            for (int c = 5; c < 8; c++) mesh[at + corner * 8 + c] *= shade;
        }
    }

    /** A share of a rectangle of the sheet, half a texel inside it, so neighbouring rectangles never bleed in. */
    private static float inU(float[] uv, float u) { return (uv[0] + .5f + Math.clamp(u, 0f, 1f) * (uv[2] - 1)) / SHEET; }
    private static float inV(float[] uv, float v) { return (uv[1] + .5f + Math.clamp(v, 0f, 1f) * (uv[3] - 1)) / SHEET; }

    private static void write(float[] dst, int at, float x, float y, float z, float nx, float ny, float nz, float u, float v) {
        dst[at] = x;
        dst[at + 1] = y;
        dst[at + 2] = z;
        dst[at + 3] = u;
        dst[at + 4] = v;
        dst[at + 5] = nx;
        dst[at + 6] = ny;
        dst[at + 7] = nz;
    }

    private void writeTransformed(float[] dst, int at, Vector3f pos, Vector3f normal, float u, float v) {
        bend.bend(outPoint.set(pos), outNormal.set(normal));
        // cloth that would sink below the body's sole lies on the ground instead
        write(dst, at, outPoint.x, Math.max(outPoint.y, minFloorY), outPoint.z, outNormal.x, outNormal.y, outNormal.z, u, v);
    }

    // ---- check -----------------------------------------------------------------------------------------------------------

    /** The outermost vertices of the skin and hair that belong under the coat, as part index and vertex. */
    public void covered(IntPredicate shown, BiConsumer<Integer, Integer> out) {
        for (int w = 0; w < wrappedPart.length; w++) {
            int part = wrappedPart[w];
            if (!shown.test(part)) continue;
            int end = wrappedStart[w] + wrappedCount[w];
            for (int idx = wrappedStart[w]; idx < end; idx++) if (ptA[idx] == ptB[idx]) out.accept(part, ptA[idx]);
            int aEnd = wrappedAheadStart[w] + wrappedAheadCount[w];
            for (int idx = wrappedAheadStart[w]; idx < aEnd; idx++) out.accept(part, aheadV[idx]);
        }
    }

    /** Whether a posed point lies on or outside the bare skin and hair under the coat, below the cape, where only cloth can hide it. */
    public boolean offSkin(Vector3f posed) {
        var point = new Vector3f(posed);
        bend.straighten(point);
        float x = point.x - axisX, z = point.z - axisZ, angle = (float) Math.atan2(x, -z);
        return point.y < edge(angle) && point.y > hem && Math.sqrt(x * x + z * z) >= reachOrigin(bare, axisX, point.y, axisZ, (float) Math.sin(angle), 0, (float) -Math.cos(angle));
    }

    /** How far wings and tails reach past the edges of their openings in the pose of the last {@link #build}, in standard units; not positive when all pass through. */
    public float strays(LeashRing.Skin skin, IntPredicate shown) {
        return tailor.strays((v, out) -> { skin.position(v, out); clear(v, out); }, shown, parts);
    }

    /** How many slits this body's coat has, and how many ear pockets. */
    public int openings() { return tailor.openings(); }
    public int pockets() { return tailor.pockets(); }

    /** Whether this vertex hangs over the coat. */
    public boolean hanging(int vertex) { return over[vertex] == 1 || over[vertex] == 2; }

    /**
     * How far a posed point (model units) stands out of the drawn cloth of the last {@link #build}, negative under it, in units of the
     * standard body; NaN where no cloth covers it (the opening, below the hem, under a brim) or the ground presses the cloth against it.
     */
    public float outside(Vector3f posed) {
        if (posed.y < floor + (PAD + CAPE_OUT) * unit) return Float.NaN;
        var point = new Vector3f(posed);
        bend.straighten(point);
        if (point.y > ceiling - .3f * unit) return Float.NaN; // under the hat
        float centre = Math.min(point.y, cape + 2 * unit);
        var from = new Vector3f(axisX, centre, axisZ);
        if (point.z < opening && point.y > edge((float) Math.atan2(point.x - axisX, axisZ - point.z))) return Float.NaN;
        bend.bend(from);
        var ray = new Vector3f(posed).sub(from);
        float far = ray.length(), best = Float.NaN;
        if (far < 1e-4f) return Float.NaN;
        ray.div(far);
        int tris = cloth / TRIANGLE;
        if (!clothBoundsReady) {
            if (clothBounds == null || clothBounds.length < tris * 6) clothBounds = new float[tris * 6];
            for (int t = 0, i = 0, b = 0; t < tris; t++, i += TRIANGLE, b += 6) {
                float x0 = mesh[i], y0 = mesh[i + 1], z0 = mesh[i + 2];
                float x1 = mesh[i + 8], y1 = mesh[i + 9], z1 = mesh[i + 10];
                float x2 = mesh[i + 16], y2 = mesh[i + 17], z2 = mesh[i + 18];
                float eps = 1e-4f;
                clothBounds[b] = Math.min(x0, Math.min(x1, x2)) - eps;
                clothBounds[b + 1] = Math.max(x0, Math.max(x1, x2)) + eps;
                clothBounds[b + 2] = Math.min(y0, Math.min(y1, y2)) - eps;
                clothBounds[b + 3] = Math.max(y0, Math.max(y1, y2)) + eps;
                clothBounds[b + 4] = Math.min(z0, Math.min(z1, z2)) - eps;
                clothBounds[b + 5] = Math.max(z0, Math.max(z1, z2)) + eps;
            }
            clothBoundsReady = true;
        }
        float invX = Math.abs(ray.x) > 1e-8f ? 1f / ray.x : Float.POSITIVE_INFINITY;
        float invY = Math.abs(ray.y) > 1e-8f ? 1f / ray.y : Float.POSITIVE_INFINITY;
        float invZ = Math.abs(ray.z) > 1e-8f ? 1f / ray.z : Float.POSITIVE_INFINITY;
        float fx = from.x, fy = from.y, fz = from.z, rx = ray.x, ry = ray.y, rz = ray.z;
        for (int t = 0, i = 0, b = 0; t < tris; t++, i += TRIANGLE, b += 6) {
            float minX = clothBounds[b], maxX = clothBounds[b + 1];
            float minY = clothBounds[b + 2], maxY = clothBounds[b + 3];
            float minZ = clothBounds[b + 4], maxZ = clothBounds[b + 5];
            float tmin, tmax;
            if (invX == Float.POSITIVE_INFINITY) {
                if (fx < minX || fx > maxX) continue;
                tmin = 0; tmax = Float.POSITIVE_INFINITY;
            } else {
                float tx1 = (minX - fx) * invX, tx2 = (maxX - fx) * invX;
                tmin = Math.min(tx1, tx2); tmax = Math.max(tx1, tx2);
            }
            if (invY == Float.POSITIVE_INFINITY) {
                if (fy < minY || fy > maxY) continue;
            } else {
                float ty1 = (minY - fy) * invY, ty2 = (maxY - fy) * invY;
                tmin = Math.max(tmin, Math.min(ty1, ty2)); tmax = Math.min(tmax, Math.max(ty1, ty2));
            }
            if (invZ == Float.POSITIVE_INFINITY) {
                if (fz < minZ || fz > maxZ) continue;
            } else {
                float tz1 = (minZ - fz) * invZ, tz2 = (maxZ - fz) * invZ;
                tmin = Math.max(tmin, Math.min(tz1, tz2)); tmax = Math.min(tmax, Math.max(tz1, tz2));
            }
            if (tmax < tmin || tmax <= 0 || tmax <= best) continue;
            float hit = Intersectionf.intersectRayTriangle(fx, fy, fz, rx, ry, rz, mesh[i], mesh[i + 1], mesh[i + 2],
                    mesh[i + 8], mesh[i + 9], mesh[i + 10], mesh[i + 16], mesh[i + 17], mesh[i + 18], 1e-7f);
            if (hit > 0 && !(hit <= best)) best = hit;
        }
        return (far - best) / unit;
    }
}
