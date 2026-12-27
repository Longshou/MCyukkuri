package io.github.longshou.mcyukkuri.motor.geom;

import com.google.gson.JsonArray;
import io.github.longshou.mcyukkuri.pose.Belly;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.joml.Vector3f;

/**
 * How far one body reaches toward one of its sides, per cell of its height and depth (model units, the depth front -Z to back
 * +Z), over a whole clip it plays side by side with another (yukkuri_presentation/side_profile.json). Two such reaches added
 * cell by cell give the centre distance at which the two meet and nothing of the one passes through the other.
 */
public final class SideProfile {
    /** One body's reach to its right and to its left. */
    public record Sides(SideProfile right, SideProfile left) {}
    public static final GeometryJson JSON = GeometryJson.read("yukkuri_presentation/side_profile.json");
    /** One of two that press together: its model, its blocks per model unit and how pregnant it is (0..1). */
    public record Body(String model, double scale, float belly) {}
    /** Every kind's reach in one of these clips, in which a body is turned so far (degrees) to the side it presses on. */
    public static final class Table {
        private final Map<String, Sides> models;
        private final double turn;
        private final Map<String, Sides> pregnant = new ConcurrentHashMap<>();

        private Table(Map<String, Sides> models, double turn) { this.models = models; this.turn = turn; }

        /** This body's reach, or null when its kind was not measured. A belly counts in sixteenths. */
        public Sides of(Body body) {
            var sides = models.get(body.model());
            int part = Math.round(body.belly() * 16);
            if (sides == null || part <= 0) return sides;
            return pregnant.computeIfAbsent(body.model() + part, key -> {
                var belly = Belly.of(body.model());
                return new Sides(sides.right().on(belly, part / 16f, 1, turn), sides.left().on(belly, part / 16f, -1, turn));
            });
        }
    }
    private static final Table NUZZLE = table("snuggle", JSON.number("snuggle.height_band"), 45);
    /** Reach toward the front while two push each other, its cells lying across: {@code right} from the body's left to its right, {@code left} mirrored. */
    private static final Table PRESS = table("press", JSON.number("press.height_band"), 0);
    /** Cells a pregnant body may reach beyond the ordinary one, in front and behind. */
    private static final int ROOM = 6;

    private final double heightBand, depthBand, z0;
    private final double[][] reach;

    /** {@code reach[height][depth]}: the farthest point toward the side in the cell at height {@code height * band} and depth
     *  {@code z0 + depth * band}; 0 where the body has nothing. */
    public SideProfile(double band, double z0, double[][] reach) {
        this(band, band, z0, reach);
    }

    public SideProfile(double heightBand, double depthBand, double z0, double[][] reach) {
        if (!(heightBand > 0 && depthBand > 0)) throw new IllegalArgumentException("band");
        this.heightBand = heightBand; this.depthBand = depthBand; this.z0 = z0; this.reach = reach;
    }

    /** Where the second body stands beside the first, both facing the same way: the centre distance across and how far behind
     *  the first it stands (blocks; negative: in front). */
    public record Stand(double across, double behind) {}

    /** The shared height and depth of the limiting cells, in blocks relative to the first body's feet. */
    public record Contact(double across, double height, double depth) {
        public boolean within(double separation) {
            return Math.abs(separation - across) <= 1e-8;
        }
    }

    /** Every kind's reach in one section of the fitted table ("": the rain huddle's), whose clip turns a body {@code turn} degrees to that side. */
    public static Table table(String section, double heightBand, double turn) {
        String at = section.isEmpty() ? "" : section + ".";
        double depthBand = JSON.number("band"), z0 = JSON.number(at + "z0");
        var out = new HashMap<String, Sides>();
        for (var entry : JSON.field(at + "models").getAsJsonObject().entrySet()) {
            var sides = entry.getValue().getAsJsonObject();
            out.put(entry.getKey(), new Sides(new SideProfile(heightBand, depthBand, z0, rows(sides.getAsJsonArray("right"))),
                    new SideProfile(heightBand, depthBand, z0, rows(sides.getAsJsonArray("left")))));
        }
        return new Table(Map.copyOf(out), turn);
    }

    /** This reach toward {@code side} (1 right, -1 left) with every cell of the surface where the belly has it. */
    private SideProfile on(Belly belly, float amount, int side, double turn) {
        int rows = (int) Math.ceil(belly.height(amount) / heightBand) + ROOM, columns = 0;
        for (var row : reach) columns = Math.max(columns, row.length + 2 * ROOM);
        var out = new double[Math.max(rows, reach.length + ROOM)][columns];
        float yaw = (float) Math.toRadians(-side * turn);
        var p = new Vector3f();
        for (int y = 0; y < reach.length; y++) for (int z = 0; z < reach[y].length; z++) {
            if (reach[y][z] <= 0) continue;
            double low = Double.MAX_VALUE, high = 0, front = Double.MAX_VALUE, back = -Double.MAX_VALUE, far = 0;
            for (int corner = 0; corner < 4; corner++) {
                p.set((float) (side * reach[y][z]), (float) ((y + (corner & 1)) * heightBand), (float) (z0 + (z + (corner >> 1)) * depthBand)).rotateY(-yaw);
                belly.swell(p, amount, 0, Belly.Layer.SKIN);
                p.rotateY(yaw);
                low = Math.min(low, p.y); high = Math.max(high, p.y); front = Math.min(front, p.z); back = Math.max(back, p.z); far = Math.max(far, side * p.x);
            }
            int y0 = Math.max(0, (int) Math.floor(low / heightBand + 1e-3)), y1 = Math.min(out.length, (int) Math.ceil(high / heightBand - 1e-3));
            int d0 = Math.max(0, (int) Math.floor((front - z0) / depthBand + 1e-3) + ROOM), d1 = Math.min(columns, (int) Math.ceil((back - z0) / depthBand - 1e-3) + ROOM);
            for (int h = y0; h < y1; h++) for (int d = d0; d < d1; d++) out[h][d] = Math.max(out[h][d], far);
        }
        return new SideProfile(heightBand, depthBand, z0 - ROOM * depthBand, out);
    }

    private static double[][] rows(JsonArray json) {
        var reach = new double[json.size()][];
        for (int y = 0; y < reach.length; y++) {
            var row = json.get(y).getAsJsonArray();
            reach[y] = new double[row.size()];
            for (int z = 0; z < row.size(); z++) reach[y][z] = row.get(z).getAsDouble();
        }
        return reach;
    }

    /** Where the bare cheeks of two turned to each other in a nuzzle just meet at its closest moment, one distance for the whole of it:
     *  {@code still} has the {@code mover}, its feet {@code dy} blocks higher, at its left. Null when their cheeks share no height. */
    public static Contact nuzzle(Body still, Body mover, double dy) {
        return contact(NUZZLE.of(still).left(), still.scale(), NUZZLE.of(mover).right(), mover.scale(), dy, 0);
    }

    /** The centre distance (blocks) at which two that push each other face to face just meet with the foremost of their skin, hair and hats,
     *  {@code b}'s feet {@code dy} blocks above {@code a}'s. */
    public static double press(Body a, Body b, double dy) {
        return touching(PRESS.of(a).right(), a.scale(), PRESS.of(b).left(), b.scale(), dy, 0);
    }

    /** The closest stand among the offsets {@code behind} (blocks): a little in front or behind lets bows and hair pass each
     *  other; on a tie the smaller offset. Scales are blocks per model unit; {@code dy}: the second's feet above the first's. */
    public static Stand closest(SideProfile a, double scaleA, SideProfile b, double scaleB, double dy, double[] behind) {
        Stand best = null;
        for (double offset : behind) {
            double across = touching(a, scaleA, b, scaleB, dy, offset);
            if (across == 0) continue;
            if (best == null || across < best.across() - 1e-9
                    || Math.abs(across - best.across()) <= 1e-9 && Math.abs(offset) < Math.abs(best.behind())) best = new Stand(across, offset);
        }
        return best;
    }

    /** Centre distance (blocks) at which {@code b}, its feet {@code dy} above {@code a}'s and {@code behind} blocks behind it, just
     *  meets {@code a}; 0 when no cell of one shares a height and depth with the other. */
    public static double touching(SideProfile a, double scaleA, SideProfile b, double scaleB, double dy, double behind) {
        var contact = contact(a, scaleA, b, scaleB, dy, behind);
        return contact == null ? 0 : contact.across();
    }

    public static Contact contact(SideProfile a, double scaleA, SideProfile b, double scaleB, double dy, double behind) {
        double out = 0;
        double height = 0, depth = 0;
        for (int y = 0; y < a.reach.length; y++) {
            double h0 = y * a.heightBand * scaleA, h1 = h0 + a.heightBand * scaleA;
            for (int z = 0; z < a.reach[y].length; z++) {
                double ra = a.reach[y][z];
                if (ra <= 0) continue;
                double d0 = (a.z0 + z * a.depthBand) * scaleA, d1 = d0 + a.depthBand * scaleA;
                int by0 = Math.max(0, (int) Math.floor((h0 - dy) / (b.heightBand * scaleB)));
                int by1 = Math.min(b.reach.length - 1, (int) Math.ceil((h1 - dy) / (b.heightBand * scaleB)) - 1);
                int bz0 = Math.max(0, (int) Math.floor(((d0 - behind) / scaleB - b.z0) / b.depthBand));
                for (int by = by0; by <= by1; by++) {
                    int bz1 = Math.min(b.reach[by].length - 1, (int) Math.ceil(((d1 - behind) / scaleB - b.z0) / b.depthBand) - 1);
                    for (int bz = bz0; bz <= bz1; bz++) {
                        double rb = b.reach[by][bz], across = ra * scaleA + rb * scaleB;
                        if (rb <= 0 || across <= out) continue;
                        double bh = by * b.heightBand * scaleB + dy;
                        double bd = (b.z0 + bz * b.depthBand) * scaleB + behind;
                        height = (Math.max(h0, bh) + Math.min(h1, bh + b.heightBand * scaleB)) * .5;
                        depth = (Math.max(d0, bd) + Math.min(d1, bd + b.depthBand * scaleB)) * .5;
                        out = across;
                    }
                }
            }
        }
        return out == 0 ? null : new Contact(out, height, depth);
    }
}
