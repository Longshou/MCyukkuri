package io.github.longshou.mcyukkuri.pose;


import org.joml.Vector3f;

/**
 * Filling smeared on a player's arm: the skin of the arm, the plain box of the player model, as one sheet of texels that a lump
 * colours where it lies ({@link #smear}). Arm space: blocks from the middle of the shoulder end, {@code +y} toward the hand. A lump
 * that touches the arm sticks to it and creeps down over it and round its edges ({@link Crawl}). No Minecraft imports.
 */
public final class ArmStain {
    /** Texels to a block, four to each pixel of the player's skin each way. */
    public static final int FINE = 64;
    /** The sheet: the four sides beside each other, the shoulder end at the top; under them the end of the arm. */
    public static final int WIDE = 64, HIGH = 64;

    /** The box of an arm: half its two widths and how far its end is from the shoulder. */
    public record Box(float halfX, float halfZ, float end) {
        private float half(int axis) { return axis == 0 ? halfX : halfZ; }
        int across(int side) { return Math.round(2 * FINE * (side % 2 == 0 ? halfX : halfZ)); }
        int left(int side) { int x = 0; for (int i = 0; i < side; i++) x += across(i); return x; }
        int rows() { return Math.round(FINE * end); }
    }

    /** One face of the arm on the sheet: its corners, the texels they lie on, the way it looks. */
    @FunctionalInterface
    public interface Face { void lay(Vector3f[] corners, int u0, int v0, int u1, int v1, Vector3f normal); }

    public final Box box;
    private final Vector3f[] places = new Vector3f[WIDE * HIGH];
    /** How much filling has gone over a texel, 0 none; when last; how far the washing had come then. */
    private final float[] thick = new float[WIDE * HIGH], fresh = new float[WIDE * HIGH];
    private final long[] since = new long[WIDE * HIGH];
    private float washed;

    public ArmStain(Box box) {
        this.box = box;
        faces(box, (corners, u0, v0, u1, v1, normal) -> {
            for (int v = v0; v < v1; v++) for (int u = u0; u < u1; u++) {
                float a = (u - u0 + .5f) / (u1 - u0), b = (v - v0 + .5f) / (v1 - v0);
                places[v * WIDE + u] = new Vector3f(corners[0]).lerp(corners[1], a).add(new Vector3f(corners[3]).sub(corners[0]).mul(b));
            }
        });
    }

    /** The five faces: corners in the order left top, right top, right bottom, left bottom of their part of the sheet. */
    public static void faces(Box box, Face out) {
        float x = box.halfX, z = box.halfZ, y = box.end;
        float[][] round = {{-x, -z}, {x, -z}, {x, z}, {-x, z}};
        for (int side = 0; side < 4; side++) {
            float[] a = round[side], b = round[(side + 1) % 4];
            var normal = new Vector3f(side == 1 ? 1 : side == 3 ? -1 : 0, 0, side == 0 ? -1 : side == 2 ? 1 : 0);
            out.lay(new Vector3f[]{new Vector3f(a[0], 0, a[1]), new Vector3f(b[0], 0, b[1]), new Vector3f(b[0], y, b[1]), new Vector3f(a[0], y, a[1])},
                    box.left(side), 0, box.left(side) + box.across(side), box.rows(), normal);
        }
        out.lay(new Vector3f[]{new Vector3f(-x, y, -z), new Vector3f(x, y, -z), new Vector3f(x, y, z), new Vector3f(-x, y, z)},
                0, box.rows(), box.across(0), box.rows() + box.across(1), new Vector3f(0, 1, 0));
    }

    /** Filling lies on the arm at {@code at}, spread out to {@code radius}: more of it the longer it stays. */
    public void smear(Vector3f at, float radius, long now) {
        for (int i = 0; i < places.length; i++) {
            if (places[i] == null) continue;
            float far = places[i].distance(at) / radius;
            // The rim is ragged, the same way each time it goes over a texel.
            if (far > .82f + .4f * hash(i)) continue;
            if (!stained(i, now)) thick[i] = 0;
            thick[i] = Math.min(1, thick[i] + .12f + .3f * Math.max(0, .75f - far));
            since[i] = now;
            fresh[i] = washed;
        }
    }

    /** Water has carried off this further share of what is on the arm. */
    public void wash(float share) { washed += share; }

    private static final int LIFE = 4800, DRY = 1200;
    private boolean stained(int i, long now) {
        if (thick[i] <= 0) return false;
        // It comes off in small flakes, not in single texels.
        float holds = .04f + .96f * hash((i / WIDE / 2) * WIDE + i % WIDE / 2 + 7919);
        return washed - fresh[i] + Math.max(0, now - since[i] - LIFE / 2f) / (LIFE / 2f) < holds;
    }
    public boolean clean(long now) {
        for (int i = 0; i < thick.length; i++) if (stained(i, now)) return false;
        return true;
    }
    /** What is seen at a texel of the sheet: 0 the bare skin, 1 the dark rim, 2 a thin smear, 3 thick paste. */
    public int tone(int u, int v, long now) {
        int i = v * WIDE + u;
        if (places[i] == null || !stained(i, now)) return 0;
        int bare = 0;
        for (int[] step : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int x = u + step[0], y = v + step[1];
            if (x >= 0 && x < WIDE && y >= 0 && y < HIGH && places[y * WIDE + x] != null && !stained(y * WIDE + x, now)) bare++;
        }
        // Paste that has dried is dull all over.
        return bare > 0 && hash(i + 31) < .75f ? 1 : thick[i] > .3f + .3f * hash(i + 97) && now - since[i] < DRY ? 3 : 2;
    }
    /** The same for the texel under a place on the arm. */
    public int tone(Vector3f at, long now) {
        int best = -1;
        for (int i = 0; i < places.length; i++) if (places[i] != null && (best < 0 || places[i].distanceSquared(at) < places[best].distanceSquared(at))) best = i;
        return tone(best % WIDE, best / WIDE, now);
    }

    private static float hash(int i) {
        int h = i * 0x9E3779B9;
        h ^= h >>> 15; h *= 0x85EBCA6B; h ^= h >>> 13;
        return (h & 0xFFFF) / 65536f;
    }

    /** A lump stuck to an arm: where it touches the skin and which face that is on. */
    public static final class Crawl {
        /** How long it can hold on. */
        private static final int HOLDS = 38;
        public final Vector3f at, normal;
        private final float first;
        /** How far aside of straight down it goes, so that no two go the same way. */
        private float drift;
        private int age;
        private boolean lets;

        private Crawl(Vector3f at, Vector3f normal, float radius) { this.at = at; this.normal = normal; first = radius; }

        /** Where a lump of {@code radius} that goes from {@code was} to {@code next} meets the arm; null when it does not. */
        public static Crawl meet(Box box, Vector3f was, Vector3f next, float radius) {
            float near = radius * .75f, dx = Math.abs(next.x) - box.halfX, dz = Math.abs(next.z) - box.halfZ, dy = next.y - box.end;
            if (dx >= near || dz >= near || dy >= near || next.y <= 0) return null;
            // The face it came in by.
            float x = Math.abs(was.x) - box.halfX, z = Math.abs(was.z) - box.halfZ, y = was.y - box.end;
            var normal = y >= x && y >= z ? new Vector3f(0, 1, 0) : x >= z ? new Vector3f(Math.signum(was.x), 0, 0) : new Vector3f(0, 0, Math.signum(was.z));
            return on(box, next, normal, radius);
        }
        /** A lump put on the nearest place of the arm. */
        public static Crawl nearest(Box box, Vector3f point, float radius) {
            float x = Math.abs(point.x) - box.halfX, z = Math.abs(point.z) - box.halfZ, y = point.y - box.end;
            return on(box, point, y >= x && y >= z ? new Vector3f(0, 1, 0) : x >= z ? new Vector3f(Math.signum(point.x), 0, 0) : new Vector3f(0, 0, Math.signum(point.z)), radius);
        }
        private static Crawl on(Box box, Vector3f point, Vector3f normal, float radius) {
            var at = new Vector3f(Math.clamp(point.x, -box.halfX, box.halfX), Math.clamp(point.y, 0, box.end), Math.clamp(point.z, -box.halfZ, box.halfZ));
            if (normal.y != 0) at.y = box.end; else if (normal.x != 0) at.x = normal.x * box.halfX; else at.z = normal.z * box.halfZ;
            return new Crawl(at, normal, radius);
        }

        /**
         * One tick further over the skin: quick for a moment, then slower and slower, down along it and, where that is no steep way, on in
         * the direction {@code ahead} it came with; round an edge onto the next face, but not onto one that looks down. {@code down}: straight down in arm space.
         */
        public void creep(Box box, Vector3f down, Vector3f ahead) {
            age++;
            var way = new Vector3f(down).fma(-down.dot(normal), normal);
            float steep = way.length();
            if (steep < .7f) way.add(new Vector3f(ahead).fma(-ahead.dot(normal), normal).mul(1.5f));
            if (way.lengthSquared() < 1e-6f) { lets = true; return; }
            way.normalize();
            way.fma(drift, new Vector3f(normal).cross(way)).normalize();
            float left = (.0035f + .011f * (float) Math.exp(-age / 5f)) * (.6f + .7f * Math.max(.35f, steep)) * (.5f + first / .035f * .5f);
            for (int turns = 0; turns < 3 && left > 0; turns++) {
                // How far it is to the edge it creeps to.
                float edge = Float.POSITIVE_INFINITY;
                int axis = -1;
                for (int i = 0; i < 3; i++) {
                    if (normal.get(i) != 0 || Math.abs(way.get(i)) < 1e-4f) continue;
                    float bound = i == 1 ? way.y > 0 ? box.end : 0 : Math.signum(way.get(i)) * box.half(i);
                    float far = (bound - at.get(i)) / way.get(i);
                    if (far < edge) { edge = far; axis = i; }
                }
                if (edge > left) { at.fma(left, way); return; }
                at.fma(Math.max(0, edge), way);
                left -= edge;
                var next = new Vector3f().setComponent(axis, Math.signum(way.get(axis)));
                if (axis == 1 && way.y < 0 || next.dot(down) > .55f) { lets = true; return; }
                normal.set(next);
                way.set(down).fma(-down.dot(normal), normal);
                if (way.length() < .1f) return;
                way.normalize();
            }
        }
        public Crawl drifting(float aside) { drift = aside; return this; }
        /** It loses its hold: too little is left of it, or it hangs under the arm. */
        public boolean lets() { return lets || age >= HOLDS; }
        /** What the smear has not taken of it yet. */
        public float left() { return first * (float) Math.cbrt(1 - .6f * Math.min(1, age / (float) HOLDS)); }
        /** How flat it has settled, 0..1. */
        public float flat() { return Gush.ease(age / 5f); }
        /** More has run into it: it holds on a little longer. */
        public Crawl with(float radius) {
            var out = new Crawl(at, normal, radius);
            out.age = Math.min(age, 8);
            out.drift = drift;
            return out;
        }
    }
}
