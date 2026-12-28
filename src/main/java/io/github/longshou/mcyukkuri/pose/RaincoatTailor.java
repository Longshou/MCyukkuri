package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.function.IntPredicate;
import org.joml.Vector3f;

/**
 * What a tailor adds to the plain cloth of {@link RaincoatShell}: where its stitches lie, and the openings this body needs. Everything is
 * found on the body itself, so an opening is only where something comes out.
 *
 * <p>An opening is cut to the outline of what passes through it, each frame anew: a narrow turned edge, a row of stitches round it and no
 * room to spare. What has once come out lies on the coat and never goes back through it. Ears wear a sleeve of their own shape, open to
 * the front.</p>
 *
 * <p>The stitches (textures/misc/raincoat_wear.png, drawn by drafts/care-props/wear.py) are laid out on the cloth of the resting body at
 * {@link #DENSITY} texels a unit and stay with the cloth's own points.</p>
 */
final class RaincoatTailor {
    /** Texels a standard unit of cloth. */
    static final float DENSITY = 6;
    /** Charts of the cloth {x, y, w, h}: the hood's walls and the skirt's sides and back unrolled from the middle of the back, the crown from above, the skirt's front. */
    private static final int[] WALL = {0, 0, 216, 48}, SKIRT = {0, 48, 244, 24}, CROWN = {0, 72, 88, 60}, FRONT = {88, 72, 92, 28};
    /** Rows of the wall chart below the hood's edge: the cape that falls over the skirt. */
    private static final int CAPE_ROWS = 6;
    /** Air between an organ and the edge of its opening, the width of the turned edge and of the stitched cloth beside it, and how far the edge stands up. */
    private static final float AIR = .07f, EDGE = .15f, SEAM = .3f, RAISED = .15f;
    /** The shade in an opening lies just under its edge, over the cloth it is cut from. */
    private static final float SHADE_LIFT = .125f;
    /** Corners of an opening. */
    private static final int SIDES = 14;
    /** An organ outside the coat keeps this much off it, less near its root. */
    private static final float KEEP = .4f, KEEP_SHARE = .5f;
    /** How far from the cloth of the resting body the part of an organ may be that passes through it, and the sleeve of an ear from the ear. */
    private static final float NEAR = 1.6f, SLEEVE = .16f;
    /** Length of the row of stitches in the sheet, in units. */
    private static final float ROW = 32;

    static final float[] PLAIN = {90, 74, 84, 20}, BAND = {0, 134, 192, 6}, EDGING = {0, 142, 192, 2}, SEWN = {0, 146, 192, 4}, INSIDE = {200, 74, 16, 16},
            PEG = {200, 92, 8, 8}, LOOP = {212, 92, 8, 8}, SLIT = {224, 74, 16, 16};

    /** Something that passes through the coat: its distinct vertices, those of the resting body's distance from the cloth, and the triangles that may cross it. */
    private static final class Organ {
        int[] parts, vertices, triangles;
        float[] distance;
        /** Middle of its opening on the resting body: angle from the front; and the outline there, as the reach in each direction from it. */
        float angle;
        final float[] rest = new float[SIDES], reach = new float[SIDES];
        /** Scratch: where its vertices are on the straight body, and how far off the cloth. */
        float[] place, off;
        /** Its place in the snapshot's offsets. */
        int base;
    }
    /** An ear's sleeve: its vertices and their directions outward on the resting ear, its panes of four corners, and the edges at its open front. */
    private record Sleeve(int part, int[] vertices, Vector3f[] out, int[][] panes, int[][] rim) {}

    private final RaincoatShell coat;
    /** Texture coordinates of the hood's quads, four corners each, and of the points of the cape's edge. */
    final float[] hood, edge;
    /** Where each column of the skirt lies in its chart, and the length of the hood's border up to each point of the arch. */
    final float[] column, border;
    private final List<Organ> organs = new ArrayList<>();
    private final List<int[]> knots = new ArrayList<>();
    private final List<Sleeve> sleeves = new ArrayList<>();
    /** For each vertex its place in {@link RaincoatShell.Snapshot#offsets}, or -1. */
    private final int[] slot;
    private final int slots;

    private final Vector3f a = new Vector3f(), b = new Vector3f(), c = new Vector3f(), d = new Vector3f(), e = new Vector3f(), n = new Vector3f();
    private final Vector3f[][] ring = new Vector3f[5][SIDES];
    private final float[] knotReach = new float[SIDES];
    private static final float[] COS = new float[SIDES], SIN = new float[SIDES];
    private static final float CROSS = (float) Math.sin(2 * Math.PI / SIDES);
    static {
        for (int k = 0; k < SIDES; k++) { COS[k] = (float) Math.cos(2 * Math.PI * k / SIDES); SIN[k] = (float) Math.sin(2 * Math.PI * k / SIDES); }
    }

    /** Cuts the coat on the resting body, round which {@code coat} has just been wrapped. */
    RaincoatTailor(RaincoatShell coat, float[] rest, int stride, List<RaincoatShell.Part> parts, List<RaincoatShell.Part> tied) {
        this.coat = coat;
        for (var row : ring) for (int i = 0; i < SIDES; i++) row[i] = new Vector3f();
        int arch = RaincoatShell.ARCH, rows = RaincoatShell.ROWS;
        float unit = coat.unit, cape = coat.cape;
        float[] round = perimeter();
        hood = new float[(rows - 1) * arch * 8];
        for (int r = 0, at = 0; r + 1 < rows; r++) for (int i = 0; i < arch; i++, at += 8) {
            int i0 = r * (arch + 1) + i;
            int[] corner = {i0, i0 + 1, i0 + arch + 2, i0 + arch + 1};
            float up = 0;
            for (int k : corner) up += coat.hoodUp(k) / 4;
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
        border = new float[arch + 1];
        for (int i = 1; i <= arch; i++) border[i] = border[i - 1] + (float) Math.hypot(coat.hoodX[i] - coat.hoodX[i - 1], coat.hoodY[i] - coat.hoodY[i - 1]) / unit;

        slot = new int[rest.length / stride];
        java.util.Arrays.fill(slot, -1);
        slots = findOrgans(rest, stride, parts);
        for (var knot : tied) knots.add(distinct(rest, stride, knot, null).stream().mapToInt(Integer::intValue).toArray());
        for (int i = 0; i < parts.size(); i++) if (parts.get(i).name().contains("_ear_") && !parts.get(i).accessory()) sleeves.add(sleeve(rest, stride, parts.get(i), i));
    }

    /** Texel coordinates in a chart, kept inside it, as places in the sheet. */
    private static void place(int[] chart, float u, float v, float[] out, int at) {
        out[at] = (chart[0] + Math.clamp(u, .5f, chart[2] - .5f)) / RaincoatShell.SHEET;
        out[at + 1] = (chart[1] + Math.clamp(v, .5f, chart[3] - .5f)) / RaincoatShell.SHEET;
    }

    // ---- the stitches ----------------------------------------------------------------------------------------------------

    private static final int STEPS = 180;

    /** Length of the hood's wall from the middle of the back, by the angle from there. */
    private float[] perimeter() {
        var out = new float[STEPS + 1];
        float y = coat.cape + 2 * coat.unit;
        for (int i = 0; i <= STEPS; i++) {
            coat.wall((float) Math.PI * (1 - i / (float) STEPS), y, 0, a);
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

    // ---- finding what comes out ------------------------------------------------------------------------------------------

    private static List<Integer> distinct(float[] rest, int stride, RaincoatShell.Part part, HashMap<Long, Integer> seen) {
        var out = new ArrayList<Integer>();
        var places = seen == null ? new HashMap<Long, Integer>() : seen;
        for (int v = part.start(); v < part.start() + part.count(); v++) if (places.putIfAbsent(RaincoatShell.place(rest, stride, v), v) == null) out.add(v);
        return out;
    }

    private int findOrgans(float[] rest, int stride, List<RaincoatShell.Part> parts) {
        // right and left wing, and the tails together
        var groups = List.of(new ArrayList<Integer>(), new ArrayList<Integer>(), new ArrayList<Integer>());
        for (int i = 0; i < parts.size(); i++) {
            var part = parts.get(i);
            if (part.accessory() || !RaincoatShell.limb(part.name()) || part.name().contains("_ear")) continue;
            float x = 0;
            for (int v = part.start(); v < part.start() + part.count(); v++) x += rest[v * stride] / part.count();
            groups.get(part.name().contains("_tail") ? 2 : x > coat.axisX ? 0 : 1).add(i);
        }
        int total = 0;
        for (var group : groups) if (!group.isEmpty()) {
            var organ = new Organ();
            organ.base = total;
            organ.parts = group.stream().mapToInt(Integer::intValue).toArray();
            var places = new HashMap<Long, Integer>();
            var vertices = new ArrayList<Integer>();
            var number = new HashMap<Integer, Integer>();
            for (int p : group) for (int v : distinct(rest, stride, parts.get(p), places)) { number.put(v, vertices.size()); vertices.add(v); }
            int count = vertices.size();
            organ.vertices = vertices.stream().mapToInt(Integer::intValue).toArray();
            organ.distance = new float[count]; organ.place = new float[count * 3]; organ.off = new float[count];
            for (int i = 0; i < count; i++) {
                int v = organ.vertices[i];
                organ.distance[i] = off(a.set(rest[v * stride], rest[v * stride + 1], rest[v * stride + 2])) / coat.unit;
                organ.place[i * 3] = a.x; organ.place[i * 3 + 1] = a.y; organ.place[i * 3 + 2] = a.z;
                organ.off[i] = organ.distance[i];
            }
            var triangles = new ArrayList<Integer>();
            for (int p : group) for (int v = parts.get(p).start(); v < parts.get(p).start() + parts.get(p).count(); v += 3) {
                int[] t = new int[3];
                boolean near = false, under = false;
                for (int k = 0; k < 3; k++) {
                    t[k] = number.get(places.get(RaincoatShell.place(rest, stride, v + k)));
                    slot[v + k] = total + t[k];
                    near |= Math.abs(organ.distance[t[k]]) < NEAR;
                    under |= organ.distance[t[k]] < KEEP;
                }
                if (near && under) for (int k : t) triangles.add(k);
            }
            organ.triangles = triangles.stream().mapToInt(Integer::intValue).toArray();
            total += count;
            // the middle of where it passes the cloth
            double sin = 0, cos = 0;
            outline(organ, 0, null);
            for (int i = 0; i < crossed; i += 2) { sin += Math.sin(cross[i]); cos += Math.cos(cross[i]); }
            if (crossed == 0) continue;
            organ.angle = (float) Math.atan2(sin, cos);
            outline(organ, organ.angle, organ.rest);
            organs.add(organ);
        }
        return total;
    }

    /** How far a point of the straight body lies outside the cloth; below the hem there is none. */
    private float off(Vector3f p) {
        if (p.y < coat.hem) return KEEP * 2 * coat.unit;
        float x = p.x - coat.axisX, z = p.z - coat.axisZ, r = (float) Math.sqrt(x * x + z * z);
        if (r > coat.widest) return r - coat.widest + KEEP * coat.unit;
        coat.wall((float) Math.atan2(x, -z), p.y, 0, e);
        return r - (float) Math.hypot(e.x - coat.axisX, e.z - coat.axisZ);
    }

    private float[] cross = new float[256];
    private int crossed;

    /**
     * Where the organ, as {@code place} and {@code off} have it, passes the cloth: pairs of angle and height in {@link #cross}, and as the
     * reach in each direction from the point of the cape's edge at {@code angle}, in units.
     */
    private boolean outline(Organ o, float angle, float[] reach) {
        crossed = 0;
        for (int t = 0; t < o.triangles.length; t += 3) for (int k = 0; k < 3; k++) {
            int i = o.triangles[t + k], j = o.triangles[t + (k + 1) % 3];
            // each edge belongs to two triangles; once is enough
            if (i > j || o.off[i] < 0 == o.off[j] < 0) continue;
            float s = o.off[i] / (o.off[i] - o.off[j]);
            float x = o.place[i * 3] + (o.place[j * 3] - o.place[i * 3]) * s - coat.axisX, y = o.place[i * 3 + 1] + (o.place[j * 3 + 1] - o.place[i * 3 + 1]) * s,
                    z = o.place[i * 3 + 2] + (o.place[j * 3 + 2] - o.place[i * 3 + 2]) * s - coat.axisZ;
            if (y < coat.hem) continue;
            if (crossed + 2 > cross.length) cross = java.util.Arrays.copyOf(cross, cross.length * 2);
            cross[crossed++] = (float) Math.atan2(x, -z);
            cross[crossed++] = y;
        }
        if (reach == null || crossed == 0) return crossed > 0;
        float around = around(angle);
        java.util.Arrays.fill(reach, -Float.MAX_VALUE);
        for (int i = 0; i < crossed; i += 2) reach(reach, turn(cross[i] - angle) * around, (cross[i + 1] - coat.cape) / coat.unit);
        return true;
    }

    private static void reach(float[] reach, float x, float y) { for (int k = 0; k < SIDES; k++) reach[k] = Math.max(reach[k], x * COS[k] + y * SIN[k]); }

    /** Units of cloth a radian at an opening. */
    private float around(float angle) {
        coat.wall(angle, coat.cape + coat.unit, 0, e);
        return Math.max(.1f, (float) Math.hypot(e.x - coat.axisX, e.z - coat.axisZ) / coat.unit);
    }

    /** A difference of angles as the shorter way round. */
    private static float turn(float angle) { return RaincoatShell.wrap((float) ((angle + 4 * Math.PI) % (2 * Math.PI))); }

    /** The back and sides of an ear, a little larger, with the edges where they end at its front. */
    private static Sleeve sleeve(float[] rest, int stride, RaincoatShell.Part ear, int index) {
        var number = new HashMap<Long, Integer>();
        var vertices = new ArrayList<Integer>();
        var out = new ArrayList<Vector3f>();
        var panes = new ArrayList<int[]>();
        var edges = new HashMap<Long, int[]>();
        float middle = 0, low = Float.MAX_VALUE, high = -low;
        for (int v = ear.start(); v < ear.start() + ear.count(); v++) {
            middle += rest[v * stride + 2] / ear.count();
            low = Math.min(low, rest[v * stride + 1]); high = Math.max(high, rest[v * stride + 1]);
        }
        // its foot stands in the hair before the hood
        float foot = low + .45f * (high - low);
        low += .2f * (high - low);
        var p = new Vector3f[]{new Vector3f(), new Vector3f(), new Vector3f()};
        for (int first = ear.start(); first < ear.start() + ear.count(); first += 3) {
            for (int k = 0; k < 3; k++) p[k].set(rest[(first + k) * stride], rest[(first + k) * stride + 1], rest[(first + k) * stride + 2]);
            var normal = new Vector3f(rest[first * stride + 5], rest[first * stride + 6], rest[first * stride + 7]);
            float y = (p[0].y + p[1].y + p[2].y) / 3, z = (p[0].z + p[1].z + p[2].z) / 3;
            if (normal.z < -.3f || z < middle - (y < foot ? 0 : .9f) || normal.y < -.6f || y < low) continue;
            int[] t = new int[3];
            for (int k = 0; k < 3; k++) {
                int v = first + k;
                t[k] = number.computeIfAbsent(RaincoatShell.place(rest, stride, v), key -> { vertices.add(v); out.add(new Vector3f()); return vertices.size() - 1; });
                out.get(t[k]).add(normal);
            }
            if (t[0] == t[1] || t[1] == t[2] || t[2] == t[0]) continue;
            for (int k = 0; k < 3; k++) {
                int i = t[k], j = t[(k + 1) % 3];
                long key = (long) Math.min(i, j) << 32 | Math.max(i, j);
                edges.merge(key, new int[]{i, j}, (one, other) -> new int[0]);
            }
            // two triangles of one pane share its diagonal
            int[] before = panes.isEmpty() ? null : panes.getLast();
            if (before != null && before[3] == before[2] && before[0] == t[0] && before[2] == t[1]) before[3] = t[2];
            else panes.add(new int[]{t[0], t[1], t[2], t[2]});
        }
        for (var o : out) if (o.lengthSquared() > 1e-6f) o.normalize();
        return new Sleeve(index, vertices.stream().mapToInt(Integer::intValue).toArray(), out.toArray(Vector3f[]::new), panes.toArray(int[][]::new),
                edges.values().stream().filter(x -> x.length > 0).toArray(int[][]::new));
    }

    /** The vertices beyond the cloth's own that the openings follow. */
    int[] followed() {
        var out = java.util.stream.IntStream.builder();
        for (var o : organs) for (int v : o.vertices) out.add(v);
        for (var s : sleeves) for (int v : s.vertices) out.add(v);
        return out.build().toArray();
    }

    int openings() { return organs.size() + knots.size(); }
    int pockets() { return sleeves.size(); }
    int slots() { return slots * 3; }
    int slot(int vertex) { return slot[vertex]; }

    private boolean shown(Organ o, IntPredicate shown) {
        for (int p : o.parts) if (shown.test(p)) return true;
        return false;
    }

    // ---- each frame ------------------------------------------------------------------------------------------------------

    /** Finds this frame's openings, and how far each vertex of an organ has to move to stay out of the coat (on the straight body). */
    void follow(LeashRing.Skin skin, IntPredicate shown, float[] offsets) {
        float unit = coat.unit;
        for (var o : organs) {
            boolean drawn = shown(o, shown);
            for (int i = 0; drawn && i < o.vertices.length; i++) {
                skin.position(o.vertices[i], a);
                coat.straighten(o.vertices[i], a);
                float off = off(a), keep = Math.min(KEEP, o.distance[i] * KEEP_SHARE) * unit, out = 0;
                if (o.distance[i] > .03f && off < keep) {
                    out = keep - off;
                    off = keep;
                } else if (o.distance[i] < -.03f && off > keep) {
                    // the root stays in
                    out = keep - off;
                    off = keep;
                }
                int at = (o.base + i) * 3;
                float x = a.x - coat.axisX, z = a.z - coat.axisZ, r = Math.max(1e-3f, (float) Math.sqrt(x * x + z * z));
                offsets[at] = x / r * out; offsets[at + 1] = 0; offsets[at + 2] = z / r * out;
                o.place[i * 3] = a.x + offsets[at]; o.place[i * 3 + 1] = a.y; o.place[i * 3 + 2] = a.z + offsets[at + 2];
                o.off[i] = off;
            }
            if (!drawn || !outline(o, o.angle, o.reach)) {
                // nothing comes out: the slit lies closed
                for (int k = 0; k < SIDES; k++) {
                    float middleX = (o.rest[0] - o.rest[SIDES / 2]) / 2;
                    o.reach[k] = middleX * COS[k] + (o.rest[k] - middleX * COS[k]) * Math.abs(SIN[k]);
                }
            }
        }
    }

    /** How much the cloth may move of itself at an angle: beside an opening the organ holds it. */
    float free(float angle) {
        float free = 1;
        for (var o : organs) {
            float middle = (o.reach[0] - o.reach[SIDES / 2]) / 2, half = (o.reach[0] + o.reach[SIDES / 2]) / 2, around = 7;
            float far = Math.abs(turn(angle - o.angle) * around - middle) - half - EDGE - SEAM;
            free = Math.min(free, Math.clamp(far / 1.6f, 0f, 1f));
        }
        return free;
    }

    /** Sews round the openings of the cloth just wrapped; {@code shift} is how far a ribbon was moved out onto the hood. */
    void sew(LeashRing.Skin skin, IntPredicate shown, float shift) {
        for (var o : organs) bind(o.angle, o.reach);
        for (var knot : knots) {
            float[] reach = knotReach;
            java.util.Arrays.fill(reach, -Float.MAX_VALUE);
            float angle = (float) Math.PI, around = around(angle);
            for (int v : knot) {
                skin.position(v, a);
                coat.straighten(a);
                a.z += shift;
                reach(reach, turn((float) Math.atan2(a.x - coat.axisX, coat.axisZ - a.z) - angle) * around, (a.y - coat.cape) / coat.unit);
            }
            bind(angle, reach);
        }
        for (var s : sleeves) if (shown.test(s.part)) cover(s, skin);
    }

    /** The outline as corners, {@code wider} than the organ, {@code lift} off the cloth. */
    private void corners(float angle, float around, float[] reach, float wider, float lift, Vector3f[] out) {
        for (int k = 0; k < SIDES; k++) {
            int next = (k + 1) % SIDES;
            float h0 = reach[k] + wider, h1 = reach[next] + wider;
            float x = (h0 * SIN[next] - h1 * SIN[k]) / CROSS, y = (h1 * COS[k] - h0 * COS[next]) / CROSS;
            coat.wall(angle + x / around, coat.cape + y * coat.unit, lift * coat.unit, out[k]);
        }
    }

    private void bind(float angle, float[] reach) {
        float around = around(angle);
        corners(angle, around, reach, AIR, -.12f, ring[0]);
        corners(angle, around, reach, AIR, RAISED, ring[1]);
        corners(angle, around, reach, AIR + EDGE, RAISED, ring[2]);
        corners(angle, around, reach, AIR + EDGE + SEAM, .03f, ring[3]);
        float at = 0;
        for (int k = 0; k < SIDES; k++) {
            int next = (k + 1) % SIDES;
            float to = at + ring[3][k].distance(ring[3][next]) / coat.unit, u0 = at / ROW, u1 = to / ROW;
            coat.face(EDGING, ring[1][next], ring[1][k], ring[0][k], ring[0][next], u1, 1, u0, 1);
            coat.face(EDGING, ring[2][next], ring[2][k], ring[1][k], ring[1][next], u1, 0, u0, 1);
            coat.face(SEWN, ring[3][next], ring[3][k], ring[2][k], ring[2][next], u1, 1, u0, 0);
            at = to;
        }
        // the shade between the organ and the edge
        corners(angle, around, reach, AIR + .02f, SHADE_LIFT, ring[4]);
        for (int k = 0; k < SIDES / 2 - 1; k++) {
            var p0 = ring[4][k]; var p1 = ring[4][SIDES - 1 - k]; var q0 = ring[4][k + 1]; var q1 = ring[4][SIDES - 2 - k];
            onCloth(a.set(p0).lerp(p1, .5f), SHADE_LIFT);
            onCloth(b.set(q0).lerp(q1, .5f), SHADE_LIFT);
            coat.face(SLIT, q0, p0, a, b, 0, 0, 1, .5f);
            coat.face(SLIT, b, a, p1, q1, 0, .5f, 1, 1);
        }
    }

    private void onCloth(Vector3f p, float lift) { coat.wall((float) Math.atan2(p.x - coat.axisX, coat.axisZ - p.z), p.y, lift * coat.unit, p); }

    private Vector3f[] ear = new Vector3f[0], cloth = new Vector3f[0];

    private void cover(Sleeve s, LeashRing.Skin skin) {
        int count = s.vertices.length;
        if (ear.length < count) {
            ear = new Vector3f[count]; cloth = new Vector3f[count];
            for (int i = 0; i < count; i++) { ear[i] = new Vector3f(); cloth[i] = new Vector3f(); }
        }
        for (int i = 0; i < count; i++) {
            skin.position(s.vertices[i], ear[i]);
            coat.straighten(s.vertices[i], ear[i]);
            cloth[i].set(ear[i]).fma(SLEEVE * coat.unit, s.out[i]);
        }
        for (var p : s.panes) coat.face(PLAIN, cloth[p[0]], cloth[p[1]], cloth[p[2]], cloth[p[3]], .1f, .1f, .3f, .3f);
        for (var r : s.rim) coat.face(EDGING, cloth[r[1]], cloth[r[0]], ear[r[0]], ear[r[1]], 0, 0, .05f, 1);
    }

    // ---- check -----------------------------------------------------------------------------------------------------------

    /**
     * How far organs, as they are drawn beside the last coat, reach past the inner edge of their openings in the cloth, in units; not
     * positive when all pass through them. Every triangle is asked, not only those the openings are cut by.
     */
    float strays(LeashRing.Skin drawn, IntPredicate shown, List<RaincoatShell.Part> parts) {
        float worst = -Float.MAX_VALUE;
        for (var o : organs) for (int p : o.parts) if (shown.test(p)) for (int v = parts.get(p).start(); v < parts.get(p).start() + parts.get(p).count(); v += 3) for (int k = 0; k < 3; k++) {
            drawn.position(v + k, a);
            drawn.position(v + (k + 1) % 3, b);
            coat.straighten(a);
            coat.straighten(b);
            float from = off(a), to = off(b);
            if (from < 0 == to < 0 || Math.abs(from - to) < .02f) continue;
            a.lerp(b, from / (from - to));
            if (a.y < coat.hem) continue;
            float x = turn((float) Math.atan2(a.x - coat.axisX, coat.axisZ - a.z) - o.angle) * around(o.angle), y = (a.y - coat.cape) / coat.unit;
            for (int i = 0; i < SIDES; i++) worst = Math.max(worst, x * COS[i] + y * SIN[i] - o.reach[i] - AIR);
        }
        return worst;
    }
}
