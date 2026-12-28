package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * What a tailor adds to the plain cloth of {@link RaincoatShell}: where the print lies on it, and the openings and fittings this body
 * needs. One coat for all, cut to each: everything is found on the body itself, so an opening is only where something comes out.
 *
 * <ul>
 * <li>a bound slit, closed by a buttoned tab where the limb leaves it free, for each wing, and one under a flap for the tails;</li>
 * <li>the same slit for the knot of a ribbon tied through the hood, and a notch in the hood's border for a headband;</li>
 * <li>pockets on the hood for ears, open to the front;</li>
 * <li>a turned-down collar under a wide brim, which leads its water off;</li>
 * <li>a pleated gusset at the front that opens as a belly grows, its toggle on a longer cord.</li>
 * </ul>
 *
 * <p>The print is laid out on the cloth of the resting body at {@link #DENSITY} texels a unit and stays with the cloth's own points, so it
 * neither stretches nor swims as the coat moves. The sheet (textures/misc/raincoat_wear.png, drawn by drafts/care-props/wear.py) holds one
 * cell for each kind, all with the same layout.</p>
 */
final class RaincoatTailor {
    /** The kinds in the order of their cells, by a word of the model's name. */
    static final String[] KINDS = {"reimu", "marisa", "alice", "chen", "patchouli", "myon", "remilia", "flandre"};
    static final int CELL_WIDTH = 128, CELL_HEIGHT = 64;
    /** Texels of the print a standard unit of cloth: as fine as the faces. */
    static final float DENSITY = 3;
    /** Charts of the cloth in a cell {x, y, w, h}: the hood's walls and the skirt's sides and back unrolled from the middle of the back, the crown from above, the skirt's front. */
    private static final int[] WALL = {0, 0, 108, 24}, SKIRT = {0, 24, 120, 10}, CROWN = {0, 34, 42, 28}, FRONT = {42, 34, 44, 14};
    /** Rows of the wall chart below the hood's edge: the cape that falls over the skirt. */
    private static final int CAPE_ROWS = 3;
    /** The room round a limb in its opening, how far it swings before the cloth gives, and the width of the leather round it. */
    private static final float ROOM = .45f, SLACK = .25f, BOUND = .36f, RAISED = .24f;
    private static final int SIDES = 8, COLLAR = 16, TRACED = 6;
    /** The collar's height, how far its lower edge stands off, and its bound edge. */
    private static final float COLLAR_HIGH = 1.15f, COLLAR_OUT = .55f, COLLAR_EDGE = .3f;
    /** Half the width of the gusset over a full-term belly. */
    static final float GUSSET = 2.3f;

    /** Rectangles of the small parts, in the sheet. */
    final float[] plain, band, hem, inside, peg, loop, gusset, stud, slit, bound, pocket, tab, collar;

    /** An opening in the cloth: its middle (angle from the front, height over the cape edge) and half its size, in standard units; whether its tab closes the upper or the lower end, a wide one being a flap; and what passes through it. */
    private static final class Opening {
        final float half, high;
        final int tab;
        final boolean flap;
        final List<int[]> limbs;
        /** Vertices of the limb just under and just over the cloth, and where the line between their middles passed it on the resting body. */
        int[] under = {}, over = {};
        final float[] rest = new float[2];
        final float restAngle, restY;
        float angle, y;

        Opening(float angle, float y, float half, float high, int tab, boolean flap, List<int[]> limbs) {
            this.angle = restAngle = angle; this.y = restY = y;
            this.half = half; this.high = high; this.tab = tab; this.flap = flap; this.limbs = limbs;
        }
    }
    /** A pocket: its rows of four corners, front to front round the back of the ear, on the resting body, and four points of the ear that carry it. */
    private record Pocket(int part, int[] carriers, Matrix4f rest, Vector3f[][] rows) {}

    private final RaincoatShell coat;
    private final int x0, y0;
    /** Texture coordinates of the hood's quads, four corners each, and of the points of the cape's edge. */
    final float[] hood, edge;
    /** Where each column of the skirt lies in its chart. */
    final float[] column;
    private final List<Opening> openings = new ArrayList<>();
    private final List<Pocket> pockets = new ArrayList<>();
    /** Height of the collar's upper edge over the cape edge; none without a wide brim. */
    private final float collarTop;

    private final Vector3f a = new Vector3f(), b = new Vector3f(), c = new Vector3f(), d = new Vector3f(), n = new Vector3f(), e = new Vector3f();
    private final Vector3f[] ring = new Vector3f[SIDES * 3];
    private final Matrix4f carry = new Matrix4f();

    /** Cuts the coat on the resting body, round which {@code coat} has just been wrapped. */
    RaincoatTailor(RaincoatShell coat, String model, float[] rest, int stride, List<RaincoatShell.Part> parts, List<RaincoatShell.Part> knots, float brim) {
        this.coat = coat;
        for (int i = 0; i < ring.length; i++) ring[i] = new Vector3f();
        int kind = 0;
        for (int i = 0; i < KINDS.length; i++) if (model.contains(KINDS[i])) kind = i;
        x0 = kind % 2 * CELL_WIDTH;
        y0 = kind / 2 * CELL_HEIGHT;
        plain = rect(44, 36, 40, 10);
        band = rect(42, 48, 44, 4);
        hem = rect(42, 52, 44, 4);
        collar = rect(42, 56, 44, 4);
        bound = rect(42, 60, 44, 4);
        gusset = rect(86, 34, 20, 16);
        inside = rect(106, 34, 8, 8);
        peg = rect(114, 34, 8, 8);
        loop = rect(122, 34, 6, 8);
        stud = rect(106, 42, 8, 8);
        slit = rect(114, 42, 8, 8);
        pocket = rect(86, 50, 24, 12);
        tab = rect(110, 50, 16, 8);

        int arch = RaincoatShell.ARCH, rows = RaincoatShell.ROWS;
        float unit = coat.unit, cape = coat.cape;
        float[] round = perimeter();
        hood = new float[(rows - 1) * arch * 8];
        for (int r = 0, at = 0; r + 1 < rows; r++) for (int i = 0; i < arch; i++, at += 8) {
            int i0 = r * (arch + 1) + i;
            int[] corner = {i0, i0 + 1, i0 + arch + 2, i0 + arch + 1};
            float up = 0;
            for (int k : corner) up += coat.hoodNY[k] / 4;
            for (int k = 0; k < 4; k++) {
                float x = coat.hoodX[corner[k]], y = coat.hoodY[corner[k]], z = coat.hoodZ[corner[k]];
                if (up > .72f) place(CROWN, CROWN[2] / 2f + (x - coat.axisX) / unit * DENSITY, (z - coat.opening) / unit * DENSITY, hood, at + k * 2);
                else place(WALL, WALL[2] / 2f + along(round, x, z) / unit * DENSITY, WALL[3] - CAPE_ROWS - (y - cape) / unit * DENSITY, hood, at + k * 2);
            }
        }
        edge = new float[2 * rows - 1];
        for (int i = 0; i < edge.length; i++) {
            int k = RaincoatShell.capeIndex(i);
            edge[i] = WALL[2] / 2f + along(round, coat.hoodX[k], coat.hoodZ[k]) / unit * DENSITY;
        }
        column = columns();

        collarTop = brim < Float.MAX_VALUE ? (brim - cape) / unit : Float.NaN;
        cutOpenings(rest, stride, parts, knots);
        for (int i = 0; i < parts.size(); i++) if (parts.get(i).name().contains("_ear_") && !parts.get(i).accessory()) pockets.add(pocketOf(rest, stride, parts.get(i), i));
    }

    private float[] rect(int x, int y, int w, int h) { return new float[]{x0 + x, y0 + y, w, h}; }

    /** Texel coordinates in a chart, kept inside it, as places in the sheet. */
    private void place(int[] chart, float u, float v, float[] out, int at) {
        out[at] = (x0 + chart[0] + Math.clamp(u, .5f, chart[2] - .5f)) / RaincoatShell.SHEET;
        out[at + 1] = (y0 + chart[1] + Math.clamp(v, .5f, chart[3] - .5f)) / RaincoatShell.SHEET;
    }

    // ---- the print -------------------------------------------------------------------------------------------------------

    private static final int STEPS = 180;

    /** Length of the hood's wall from the middle of the back, by the angle from there. */
    private float[] perimeter() {
        var out = new float[STEPS + 1];
        float y = coat.cape + 2 * coat.unit;
        for (int i = 0; i <= STEPS; i++) {
            float angle = (float) Math.PI * (1 - i / (float) STEPS);
            coat.wall(angle, y, 0, a);
            if (i > 0) out[i] = out[i - 1] + a.distance(b);
            b.set(a);
        }
        return out;
    }

    private float along(float[] round, float x, float z) {
        double back = Math.atan2(x - coat.axisX, z - coat.axisZ);
        float at = (float) (Math.abs(back) / Math.PI * STEPS);
        int k = Math.min(STEPS - 1, (int) at);
        return (float) Math.signum(back) * (round[k] + (round[k + 1] - round[k]) * (at - k));
    }

    /** The skirt's columns: those of the front from the middle of the front, the others from the middle of the back, in texels. */
    private float[] columns() {
        int count = RaincoatShell.COLUMNS, front = RaincoatShell.FRONT.length, row = RaincoatShell.FALLS / 2 * count;
        var out = new float[count];
        var sum = new float[count + 1];
        for (int i = 0; i < count; i++) {
            int p = row + i, q = row + (i + 1) % count;
            sum[i + 1] = sum[i] + (float) Math.hypot(coat.skirtX[q] - coat.skirtX[p], coat.skirtZ[q] - coat.skirtZ[p]);
        }
        float middle = sum[front - 1] / 2, back = (sum[front - 1] + sum[count]) / 2;
        for (int i = 0; i < count; i++) out[i] = (i < front - 1 ? sum[i] - middle : back - sum[i]) / coat.unit * DENSITY;
        return out;
    }

    /** The place of a point of the skirt in the sheet: column {@code i}, the first of a chart also as its last, {@code over} units above the hem. */
    void skirt(int i, boolean front, float over, float[] out, int at) {
        int last = RaincoatShell.FRONT.length - 1;
        if (front) place(FRONT, FRONT[2] / 2f + (i == last ? -column[0] : column[i]), FRONT[3] - over * DENSITY, out, at);
        else place(SKIRT, SKIRT[2] / 2f + (i == 0 ? -column[last] : column[i]), SKIRT[3] - over * DENSITY, out, at);
    }

    /** The place of a point of the cape's edge, {@code drop} units under it. */
    void cape(int i, float drop, float[] out, int at) { place(WALL, edge[i], WALL[3] - CAPE_ROWS + drop * DENSITY, out, at); }

    // ---- cutting ---------------------------------------------------------------------------------------------------------

    private void cutOpenings(float[] rest, int stride, List<RaincoatShell.Part> parts, List<RaincoatShell.Part> knots) {
        var right = new ArrayList<int[]>();
        var left = new ArrayList<int[]>();
        var tail = new ArrayList<int[]>();
        for (int i = 0; i < parts.size(); i++) {
            var part = parts.get(i);
            if (part.accessory() || !RaincoatShell.limb(part.name()) || part.name().contains("_ear")) continue;
            float x = 0;
            for (int v = part.start(); v < part.start() + part.count(); v++) x += rest[v * stride] / part.count();
            (part.name().contains("_tail") ? tail : x > coat.axisX ? right : left).add(new int[]{i, part.start(), part.count()});
        }
        LeashRing.Skin skin = (v, out) -> out.set(rest[v * stride], rest[v * stride + 1], rest[v * stride + 2]);
        for (var limbs : List.of(right, left)) cut(crossing(limbs, skin, i -> true), limbs, skin, -1, false);
        cut(crossing(tail, skin, i -> true), tail, skin, 1, true);
        for (var knot : knots) {
            float x1 = 0, low = Float.MAX_VALUE, high = -Float.MAX_VALUE;
            for (int v = knot.start(); v < knot.start() + knot.count(); v++) {
                x1 = Math.max(x1, rest[v * stride] - coat.axisX);
                low = Math.min(low, rest[v * stride + 1]);
                high = Math.max(high, rest[v * stride + 1]);
            }
            // the ribbon hides all but the end of the slit under its knot
            cut(new float[]{(float) Math.PI, -x1 * .6f / coat.unit, x1 * .6f / coat.unit, (low - coat.cape) / coat.unit - .6f, (high - coat.cape) / coat.unit - .8f}, List.of(), skin, -1, false);
        }
    }

    private void cut(float[] at, List<int[]> limbs, LeashRing.Skin skin, int tab, boolean flap) {
        if (at == null) return;
        float half = (at[2] - at[1]) / 2 + ROOM, high = (at[4] - at[3]) / 2 + ROOM, y = (at[3] + at[4]) / 2;
        // the tab's end is longer by the tab
        high += .45f;
        y += .45f * tab;
        var opening = new Opening(at[0] + (at[1] + at[2]) / 2 / reach(at[0], y), y, half, high, tab, flap, limbs);
        openings.add(opening);
        if (limbs.isEmpty()) return;
        opening.under = near(limbs, skin, -1);
        opening.over = near(limbs, skin, 1);
        pass(opening, skin, opening.rest);
    }

    /** Up to {@link #TRACED} vertices of the limbs nearest the cloth on one side of it. */
    private int[] near(List<int[]> limbs, LeashRing.Skin skin, int side) {
        var found = new java.util.TreeMap<Float, Integer>();
        for (var limb : limbs) for (int v = limb[1]; v < limb[1] + limb[2]; v++) {
            skin.position(v, a);
            float off = side * off(a);
            if (off > 0) found.putIfAbsent(off, v);
        }
        return found.values().stream().limit(TRACED).mapToInt(Integer::intValue).toArray();
    }

    /** Where the limb's own line passes the cloth in this pose: angle from the front and height over the cape edge. */
    private void pass(Opening o, LeashRing.Skin skin, float[] out) {
        middle(o.under, skin, a);
        middle(o.over, skin, b);
        float from = off(a), to = off(b), share = Math.abs(to - from) < 1e-4f ? .5f : Math.clamp(-from / (to - from), -1f, 2f);
        a.lerp(b, share);
        out[0] = (float) Math.atan2(a.x - coat.axisX, coat.axisZ - a.z);
        out[1] = (a.y - coat.cape) / coat.unit;
    }

    private void middle(int[] vertices, LeashRing.Skin skin, Vector3f out) {
        out.zero();
        for (int v : vertices) { skin.position(v, c); out.add(c); }
        coat.toFrame(out.div(vertices.length));
    }

    /** The cloth gives where a limb swings farther than its opening has room: the opening goes along by the rest of the way. */
    private void give(Opening o, LeashRing.Skin skin) {
        o.angle = o.restAngle;
        o.y = o.restY;
        if (o.under.length == 0 || o.over.length == 0) return;
        pass(o, skin, now);
        float around = reach(o.restAngle, o.restY);
        o.angle += slack(turn(now[0] - o.rest[0]) * around) / around;
        o.y += slack(now[1] - o.rest[1]);
    }
    private final float[] now = new float[2];

    private static float slack(float way) { return Math.signum(way) * Math.max(0, Math.abs(way) - SLACK); }
    /** A difference of angles as the shorter way round. */
    private static float turn(float angle) { return RaincoatShell.wrap((float) ((angle + 4 * Math.PI) % (2 * Math.PI))); }

    private float reach(float angle, float y) {
        coat.wall(angle, coat.cape + y * coat.unit, 0, e);
        return Math.max(.1f, (float) Math.hypot(e.x - coat.axisX, e.z - coat.axisZ) / coat.unit);
    }

    /** Where these limbs pass the cloth: the angle of the middle, then the least and most breadth from it and height over the cape edge, in standard units; null when none does. */
    private float[] crossing(List<int[]> limbs, LeashRing.Skin skin, IntPredicate shown) {
        var points = new ArrayList<float[]>();
        for (var limb : limbs) if (shown.test(limb[0])) for (int first = limb[1]; first < limb[1] + limb[2]; first += 3) for (int k = 0; k < 3; k++) {
            skin.position(first + k, a);
            skin.position(first + (k + 1) % 3, b);
            coat.toFrame(a);
            coat.toFrame(b);
            float from = off(a), to = off(b);
            if (from < 0 == to < 0) continue;
            a.lerp(b, from / (from - to));
            points.add(new float[]{(float) Math.atan2(a.x - coat.axisX, coat.axisZ - a.z), (a.y - coat.cape) / coat.unit, (float) Math.hypot(a.x - coat.axisX, a.z - coat.axisZ) / coat.unit});
        }
        if (points.isEmpty()) return null;
        double sin = 0, cos = 0;
        for (var p : points) { sin += Math.sin(p[0]); cos += Math.cos(p[0]); }
        float middle = (float) Math.atan2(sin, cos);
        float[] out = {middle, Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE};
        for (var p : points) {
            float breadth = turn(p[0] - middle) * p[2];
            out[1] = Math.min(out[1], breadth); out[2] = Math.max(out[2], breadth);
            out[3] = Math.min(out[3], p[1]); out[4] = Math.max(out[4], p[1]);
        }
        return out;
    }

    /** How far a point in the coat's frame lies outside the cloth. */
    private float off(Vector3f p) {
        float angle = (float) Math.atan2(p.x - coat.axisX, coat.axisZ - p.z);
        coat.wall(angle, p.y, 0, e);
        return (float) (Math.hypot(p.x - coat.axisX, p.z - coat.axisZ) - Math.hypot(e.x - coat.axisX, e.z - coat.axisZ));
    }

    /** How far the limbs reach past the edges of their openings in the pose of the last wrap, in standard units; not positive when all pass through them. */
    float strays(LeashRing.Skin skin, IntPredicate shown) {
        float worst = -Float.MAX_VALUE;
        for (var opening : openings) {
            var at = crossing(opening.limbs, skin, shown);
            if (at == null) continue;
            float turn = turn(at[0] - opening.angle) * reach(opening.angle, opening.y);
            worst = Math.max(worst, Math.max(Math.max(turn + at[2] - opening.half, -turn - at[1] - opening.half),
                    Math.max(at[4] - opening.y - opening.high, opening.y - opening.high - at[3])) - BOUND);
        }
        return worst;
    }

    /** Four points of the ear far from each other carry its pocket: a sleeve round the back half, from the hood's border to over the tip. */
    private Pocket pocketOf(float[] rest, int stride, RaincoatShell.Part ear, int index) {
        int start = ear.start(), count = ear.count();
        var at = new Vector3f[count];
        float low = Float.MAX_VALUE, high = -low;
        for (int i = 0; i < count; i++) {
            at[i] = new Vector3f(rest[(start + i) * stride], rest[(start + i) * stride + 1], rest[(start + i) * stride + 2]);
            low = Math.min(low, at[i].y); high = Math.max(high, at[i].y);
        }
        int[] carriers = new int[4];
        for (int k = 0; k < 4; k++) {
            float best = -1;
            for (int i = 0; i < count; i++) {
                float far = k == 0 ? at[i].y : k == 1 ? at[i].distance(at[carriers[0]])
                        : k == 2 ? e.set(at[carriers[1]]).sub(at[carriers[0]]).cross(n.set(at[i]).sub(at[carriers[0]])).length()
                        : Math.abs(e.set(at[carriers[1]]).sub(at[carriers[0]]).cross(n.set(at[carriers[2]]).sub(at[carriers[0]])).dot(a.set(at[i]).sub(at[carriers[0]])));
                if (far > best) { best = far; carriers[k] = i; }
            }
        }
        var frame = frame(at[carriers[0]], at[carriers[1]], at[carriers[2]], at[carriers[3]], new Matrix4f()).invert();
        int levels = 5;
        var rows = new Vector3f[levels + 1][4];
        float pad = .28f * coat.unit, step = (high - low) / levels;
        for (int r = 0; r <= levels; r++) {
            float y = low + step * r, inner = Float.MAX_VALUE, outer = -inner, back = outer, front = inner;
            // the ear's own breadth about this height
            for (int first = 0; first < count; first += 3) for (int k = 0; k < 3; k++) {
                var p = at[first + k]; var q = at[first + (k + 1) % 3];
                float py = Math.clamp(r == levels ? y - .25f * step : y, low + .02f, high - .02f);
                if (p.y < py == q.y < py) continue;
                e.set(p).lerp(q, (py - p.y) / (q.y - p.y));
                float x = Math.abs(e.x - coat.axisX);
                inner = Math.min(inner, x); outer = Math.max(outer, x);
                back = Math.max(back, e.z); front = Math.min(front, e.z);
            }
            float side = Math.signum(at[carriers[0]].x - coat.axisX), over = r == levels ? y + pad : y, deep = (front + back) / 2;
            rows[r][0] = new Vector3f(coat.axisX + side * (inner - pad), over, deep);
            rows[r][1] = new Vector3f(coat.axisX + side * (inner - pad * .4f), over, back + pad);
            rows[r][2] = new Vector3f(coat.axisX + side * (outer + pad * .4f), over, back + pad);
            rows[r][3] = new Vector3f(coat.axisX + side * (outer + pad), over, deep);
        }
        for (int k = 0; k < 4; k++) carriers[k] += start;
        return new Pocket(index, carriers, frame, rows);
    }

    private static Matrix4f frame(Vector3f o, Vector3f x, Vector3f y, Vector3f z, Matrix4f out) {
        return out.set(x.x - o.x, x.y - o.y, x.z - o.z, 0, y.x - o.x, y.y - o.y, y.z - o.z, 0, z.x - o.x, z.y - o.y, z.z - o.z, 0, o.x, o.y, o.z, 1);
    }

    /** The vertices beyond the cloth's own that the fittings follow. */
    int[] followed() {
        var out = java.util.stream.IntStream.builder();
        for (var p : pockets) for (int v : p.carriers) out.add(v);
        for (var o : openings) { for (int v : o.under) out.add(v); for (int v : o.over) out.add(v); }
        return out.build().toArray();
    }

    /** The openings limbs and ribbons pass through, and the pockets for ears. */
    int openings() { return openings.size(); }
    int pockets() { return pockets.size(); }

    // ---- sewing ----------------------------------------------------------------------------------------------------------

    /** Adds the fittings of this body to the cloth just wrapped. */
    void sew(LeashRing.Skin skin, IntPredicate shown) {
        for (var opening : openings) { give(opening, skin); bind(opening); }
        for (var p : pockets) if (shown.test(p.part)) cover(p, skin);
        if (!Float.isNaN(collarTop)) turnDown();
    }

    /** A point of the cloth about an opening's middle, in standard units across and up. */
    private void at(Opening o, float around, float across, float up, float lift, Vector3f out) {
        coat.wall(o.angle + across / around, coat.cape + (o.y + up) * coat.unit, lift * coat.unit, out);
    }

    private void bind(Opening o) {
        float around = reach(o.angle, o.y);
        for (int k = 0; k < SIDES; k++) {
            double turn = 2 * Math.PI * (k + .5) / SIDES;
            float x = (float) Math.cos(turn) * 1.08f, y = (float) Math.sin(turn) * 1.08f;
            at(o, around, x * o.half, y * o.high, RAISED, ring[k]);
            at(o, around, x * (o.half + BOUND), y * (o.high + BOUND), RAISED, ring[SIDES + k]);
            at(o, around, x * (o.half + BOUND), y * (o.high + BOUND), -.1f, ring[2 * SIDES + k]);
        }
        for (int k = 0; k < SIDES; k++) {
            int next = (k + 1) % SIDES;
            float u0 = k / (float) SIDES, u1 = (k + 1f) / SIDES;
            coat.face(bound, ring[SIDES + next], ring[SIDES + k], ring[k], ring[next], u1, 0, u0, .62f);
            coat.face(bound, ring[2 * SIDES + next], ring[2 * SIDES + k], ring[SIDES + k], ring[SIDES + next], u1, .7f, u0, 1);
        }
        // the dark of the opening, bent round the body in four strips
        for (int k = 0; k < SIDES / 2 - 1; k++) {
            double over = 2 * Math.PI * (k + .5) / SIDES - Math.PI / 2, under = 2 * Math.PI * (k + 1.5) / SIDES - Math.PI / 2;
            float x0 = (float) Math.cos(over) * 1.1f * o.half, x1 = (float) Math.cos(under) * 1.1f * o.half;
            float y0 = (float) Math.sin(over) * 1.1f * o.high, y1 = (float) Math.sin(under) * 1.1f * o.high;
            for (int strip = 0; strip < 4; strip++) {
                float from = strip / 2f - 1, to = from + .5f;
                at(o, around, x1 * from, y1, .13f, a);
                at(o, around, x1 * to, y1, .13f, b);
                at(o, around, x0 * to, y0, .13f, c);
                at(o, around, x0 * from, y0, .13f, d);
                coat.face(slit, a, b, c, d, strip / 4f, 0, (strip + 1) / 4f, 1);
            }
        }

        float wide = o.half + BOUND + (o.flap ? .35f : .3f), top, bottom;
        if (o.flap) { top = o.high + BOUND + .35f; bottom = o.high - .95f; }
        else { top = -o.high + 1.0f; bottom = -o.high + .15f; }
        float[] across = {-wide, -wide * .55f, wide * .55f, wide};
        for (int k = 0; k < 3; k++) {
            float l0 = k == 0 ? .1f : .42f, l1 = k == 2 ? .1f : .42f, stand = o.flap ? .25f : 0;
            at(o, around, across[k], top, o.flap ? .12f : l0, a);
            at(o, around, across[k + 1], top, o.flap ? .12f : l1, b);
            at(o, around, across[k + 1], bottom, l1 + stand, c);
            at(o, around, across[k], bottom, l0 + stand, d);
            coat.face(tab, a, b, c, d, k / 3f, 0, (k + 1) / 3f, 1);
        }
        float y = o.flap ? bottom + .5f : (top + bottom) / 2;
        for (int side = o.flap ? -1 : 1; side <= 1; side += 2) button(o.angle + side * wide * (o.flap ? .62f : .72f) / around, coat.cape + (o.y + y) * coat.unit, o.flap ? .5f : .34f, .36f);
    }

    /** A round-cornered button standing on the cloth. */
    private void button(float angle, float y, float lift, float half) {
        float unit = coat.unit;
        coat.wall(angle, y, lift * unit, e);
        n.set(e.x - coat.axisX, 0, e.z - coat.axisZ).normalize();
        stud(half * unit, .22f * unit);
    }

    /** A button at {@link #e} facing {@link #n}. */
    private void stud(float half, float thick) {
        float sx = -n.z, sz = n.x, x = e.x, y = e.y, z = e.z, fx = n.x * thick, fz = n.z * thick;
        a.set(x + fx - sx * half, y + half, z + fz - sz * half);
        b.set(x + fx + sx * half, y + half, z + fz + sz * half);
        c.set(x + fx + sx * half, y - half, z + fz + sz * half);
        d.set(x + fx - sx * half, y - half, z + fz - sz * half);
        coat.face(stud, a, b, c, d, 0, 0, .625f, .625f);
        var front = new Vector3f[]{new Vector3f(a), new Vector3f(b), new Vector3f(c), new Vector3f(d)};
        for (int k = 0; k < 4; k++) {
            var p = front[k]; var q = front[(k + 1) % 4];
            a.set(p).sub(fx * 1.6f, 0, fz * 1.6f);
            b.set(q).sub(fx * 1.6f, 0, fz * 1.6f);
            coat.face(stud, a, b, q, p, 0, .875f, .625f, 1);
        }
    }

    private void cover(Pocket p, LeashRing.Skin skin) {
        var v = new Vector3f[4];
        for (int k = 0; k < 4; k++) { v[k] = new Vector3f(); skin.position(p.carriers[k], v[k]); coat.toFrame(v[k]); }
        frame(v[0], v[1], v[2], v[3], carry).mul(p.rest);
        int levels = p.rows.length - 1;
        var row = new Vector3f[2][4];
        for (int r = 0; r <= levels; r++) {
            var now = row[r & 1]; var under = row[r + 1 & 1];
            for (int k = 0; k < 4; k++) carry.transformPosition(p.rows[r][k], now[k] == null ? now[k] = new Vector3f() : now[k]);
            boolean mirrored = p.rows[0][0].x > coat.axisX;
            if (r > 0) {
                float v0 = 1 - r / (float) levels, v1 = 1 - (r - 1f) / levels;
                for (int k = 0; k < 3; k++) {
                    float u0 = .15f + .7f * k / 3, u1 = .15f + .7f * (k + 1) / 3;
                    if (mirrored) coat.face(pocket, now[k + 1], now[k], under[k], under[k + 1], u1, v0, u0, v1);
                    else coat.face(pocket, now[k], now[k + 1], under[k + 1], under[k], u0, v0, u1, v1);
                }
                // the bound front edges
                for (int side = 0; side < 4; side += 3) {
                    a.set(now[side]).add(0, 0, -.3f * coat.unit);
                    b.set(under[side]).add(0, 0, -.3f * coat.unit);
                    if (side == 0 != mirrored) coat.face(bound, a, now[side], under[side], b, 0, 0, .1f, 1);
                    else coat.face(bound, now[side], a, b, under[side], 0, 0, .1f, 1);
                }
            }
            if (r == levels) {
                a.set(now[0]).add(0, 0, -.3f * coat.unit);
                b.set(now[3]).add(0, 0, -.3f * coat.unit);
                if (mirrored) coat.face(bound, now[2], now[1], a, b, 0, 0, .4f, 1);
                else coat.face(bound, now[1], now[2], b, a, 0, 0, .4f, 1);
            }
        }
    }

    /** The collar under a wide brim, turned down over the hood. */
    private void turnDown() {
        float unit = coat.unit, top = Math.min(coat.cape + collarTop * unit, coat.ceiling) - .08f * unit, from = coat.openingAngle + .02f, step = (float) (2 * Math.PI - 2 * from) / COLLAR;
        for (int i = 0; i < COLLAR; i++) {
            float g0 = from + step * i, g1 = g0 + step, u0 = i / (float) COLLAR, u1 = (i + 1f) / COLLAR;
            float low = top - (COLLAR_HIGH - COLLAR_EDGE) * unit, end = top - COLLAR_HIGH * unit;
            coat.wall(g0, top, .1f * unit, a);
            coat.wall(g1, top, .1f * unit, b);
            coat.wall(g1, low, (COLLAR_OUT - .1f) * unit, c);
            coat.wall(g0, low, (COLLAR_OUT - .1f) * unit, d);
            coat.face(collar, a, b, c, d, u0, 0, u1, 1);
            coat.wall(g1, end, COLLAR_OUT * unit, a);
            coat.wall(g0, end, COLLAR_OUT * unit, b);
            coat.face(bound, d, c, a, b, u0, 0, u1, .7f);
            coat.wall(g1, end + .2f * unit, .02f * unit, c);
            coat.wall(g0, end + .2f * unit, .02f * unit, d);
            coat.face(inside, b, a, c, d, 0, 0, 1, 1);
        }
    }

    /**
     * The front between the edge under the mouth and the hem: closed by a toggle in the middle; over a belly the two sides stand apart by
     * {@code open} (half, in units) with a pleated gusset between them, held by the toggle's cord and a second one.
     */
    void close(float y, float open, float top, float bottom) {
        float unit = coat.unit, around = Math.max(.1f, coat.front(y) / unit);
        if (open > .05f) {
            int across = 6, down = 4;
            for (int r = 0; r < down; r++) for (int i = 0; i < across; i++) {
                float s0 = -open + 2 * open * i / across, s1 = -open + 2 * open * (i + 1) / across, y0 = top + (bottom - top) * r / down, y1 = top + (bottom - top) * (r + 1) / down;
                float p0 = i % 2 == 0 ? .16f : .3f, p1 = i % 2 == 0 ? .3f : .16f;
                coat.skirtAt(s0 / around, y0, p0 * unit, a);
                coat.skirtAt(s1 / around, y0, p1 * unit, b);
                coat.skirtAt(s1 / around, y1, p1 * unit, c);
                coat.skirtAt(s0 / around, y1, p0 * unit, d);
                coat.face(gusset, a, b, c, d, i / (float) across, r / (float) down, (i + 1f) / across, (r + 1f) / down);
            }
            for (int side = -1; side <= 1; side += 2) for (int r = 0; r < down; r++) {
                float y0 = top + (bottom - top) * r / down, y1 = top + (bottom - top) * (r + 1) / down, s0 = side * open - .2f, s1 = side * open + .2f;
                coat.skirtAt(s0 / around, y0, .34f * unit, a);
                coat.skirtAt(s1 / around, y0, .34f * unit, b);
                coat.skirtAt(s1 / around, y1, .34f * unit, c);
                coat.skirtAt(s0 / around, y1, .34f * unit, d);
                coat.face(bound, a, b, c, d, 0, 0, .1f, .7f);
            }
            float second = y + (bottom - top) * .3f;
            cord(second, -open, open, around);
            for (int side = -1; side <= 1; side += 2) {
                coat.skirtAt(side * open / around, second, .34f * unit, e);
                n.set(e.x - coat.axisX, 0, e.z - coat.axisZ).normalize();
                stud(.36f * unit, .22f * unit);
            }
        }
        for (int side = -1; side <= 1; side += 2) cord(y, side < 0 ? -open - 1.8f : -open + .45f, side < 0 ? -open - .45f : open + (open > .05f ? .6f : 1.8f), around);
    }

    private void cord(float y, float from, float to, float around) {
        int pieces = to - from > 2 ? 4 : 1;
        for (int i = 0; i < pieces; i++) {
            float s0 = from + (to - from) * i / pieces, s1 = from + (to - from) * (i + 1) / pieces;
            coat.skirtAt(s0 / around, y + .12f * coat.unit, .42f * coat.unit, a);
            coat.skirtAt(s1 / around, y + .12f * coat.unit, .42f * coat.unit, b);
            coat.skirtAt(s1 / around, y - .12f * coat.unit, .42f * coat.unit, c);
            coat.skirtAt(s0 / around, y - .12f * coat.unit, .42f * coat.unit, d);
            coat.face(loop, a, b, c, d, 0, 0, 1, 1);
        }
    }
}
