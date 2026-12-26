package io.github.longshou.mcyukkuri.play;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.social.Temperament;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure opening and passage fit checks for every playground facility, measured from the authored collision JSON
 * (and {@link JuiceTub#tooBig} for the tub's seats). Keeps zero {@code net.minecraft.*} imports so it is unit-testable.
 */
public final class PlayFit {
    /** How long a body avoids retrying a facility it just found itself too wide or tall for (4-6 min, shifted by timidness). */
    public static final int COOLDOWN_BASE_TICKS = 4800, COOLDOWN_TIMID_TICKS = 2400;

    /** Personality reaction chosen at the opening once a body finds it does not fit. */
    public enum Reaction { BOLD, VAIN, TIMID, PARENT_PROUD }

    /** One height slice of a passage corridor in blocks above its floor: {@code [y0, y1)} has horizontal clear width {@code width}. */
    private record Slice(double y0, double y1, double width) {}

    /** Authored passage envelope of a facility: floor height, ceiling height, and horizontal width slices above the floor. */
    public record Envelope(double floor, double clearHeight, double minWidth, double mouthZ, List<Slice> slices) {
        public boolean fits(double width, double height) {
            if (height > clearHeight + 1e-6) return false;
            if (!slices.isEmpty()) {
                for (var s : slices) {
                    if (s.y1() > 1e-6 && s.y0() < height - 1e-6 && width > s.width() + 1e-6) return false;
                }
                return true;
            }
            return width <= minWidth + 1e-6;
        }

        /** Narrowest clear horizontal width encountered by a body of {@code height} (blocks). */
        public double clearWidthFor(double height) {
            if (slices.isEmpty()) return minWidth;
            double best = Double.POSITIVE_INFINITY;
            for (var s : slices) {
                if (s.y1() > 1e-6 && s.y0() < height - 1e-6) best = Math.min(best, s.width());
            }
            return Double.isFinite(best) ? best : minWidth;
        }
    }

    private static final Map<String, Envelope> CACHE = new HashMap<>();

    private PlayFit() {}

    /** Returns the authored passage envelope for {@code kindId} ({@code ceramic_tunnel}, {@code yukkuri_slide}, {@code yukkuri_trampoline}, {@code yukkuri_pool}). */
    public static synchronized Envelope envelope(String kindId) {
        return CACHE.computeIfAbsent(kindId, PlayFit::load);
    }

    /** Whether a body of {@code (width, height)} fits through the facility's opening or into its seats. */
    public static boolean fits(String kindId, double width, double height) {
        if ("yukkuri_pool".equals(kindId)) return !JuiceTub.tooBig(width);
        return envelope(kindId).fits(width, height);
    }

    /** Local Z coordinate (blocks) of the outer face of the approach mouth for the side matching {@code entryZ}. */
    public static double mouthZ(String kindId, double entryZ) {
        double z = envelope(kindId).mouthZ();
        if ("ceramic_tunnel".equals(kindId)) return entryZ >= 0 ? z : -z;
        return -z;
    }

    /** Ticks to stay off a facility after discovering it does not fit: longer for a timid body. */
    public static int cooldownTicks(double timid) {
        return COOLDOWN_BASE_TICKS + (int) Math.round(COOLDOWN_TIMID_TICKS * Math.clamp(timid, 0, 1));
    }

    /**
     * Reaction once a body hits an opening it cannot pass: a kindly parent with a fitting young nearby watches it go
     * through and is proud; a vain (cocky/harsh non-wary) body insists the toy is too small; a bold body blames it and
     * tries once more; everyone else backs off.
     */
    public static Reaction reaction(boolean hasFittingYoung, Temperament t) {
        if (hasFittingYoung && t.is(Temperament.Gate.KINDLY)) return Reaction.PARENT_PROUD;
        if (t.cocky() >= .50 || t.is(Temperament.Gate.HARSH) && !t.is(Temperament.Gate.WARY)) return Reaction.VAIN;
        if (t.is(Temperament.Gate.BOLDISH)) return Reaction.BOLD;
        return Reaction.TIMID;
    }

    private static Envelope load(String kindId) {
        if ("yukkuri_pool".equals(kindId)) {
            double stoolZ = Math.abs(JuiceTub.layout().stoolFrontZ()) / 16.0;
            return new Envelope(0, Double.POSITIVE_INFINITY, JuiceTub.ALONE_MAX_WIDTH, stoolZ, List.of());
        }
        try (var reader = new InputStreamReader(
                PlayFit.class.getResourceAsStream("/data/mcyukkuri/playgrounds/" + kindId + ".json"),
                StandardCharsets.UTF_8)) {
            var boxes = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("collision");
            return switch (kindId) {
                case "ceramic_tunnel" -> measureTunnel(boxes);
                case "yukkuri_slide" -> measureSideWalls(boxes, 0, -2.3125);
                case "yukkuri_trampoline" -> measureRim(boxes, 8.0 / 16.0, 19.0 / 16.0);
                default -> throw new IllegalArgumentException("Unknown playground kind: " + kindId);
            };
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    /**
     * Measures a symmetrical arched tunnel along the z axis: finds the floor top across x=0, the lowest ceiling over
     * x=0, and the clear horizontal gap between left (x1 <= 0) and right (x0 >= 0) walls at every unit height band.
     */
    private static Envelope measureTunnel(JsonArray boxes) {
        double floor = 0, ceiling = Double.POSITIVE_INFINITY, maxAbsZ = 0;
        var rects = new ArrayList<double[]>();
        for (var raw : boxes) {
            var b = raw.getAsJsonArray();
            double[] r = {b.get(0).getAsDouble(), b.get(1).getAsDouble(), b.get(2).getAsDouble(),
                    b.get(3).getAsDouble(), b.get(4).getAsDouble(), b.get(5).getAsDouble()};
            rects.add(r);
            maxAbsZ = Math.max(maxAbsZ, Math.max(Math.abs(r[2]), Math.abs(r[5])));
            if (r[0] < 0 && r[3] > 0) {
                if (r[4] <= 6) floor = Math.max(floor, r[4]);
                else ceiling = Math.min(ceiling, r[1]);
            }
        }
        int yStart = (int) Math.floor(floor);
        int yEnd = Double.isFinite(ceiling) ? (int) Math.ceil(ceiling) : yStart + 32;
        var slices = new ArrayList<Slice>();
        double minW = Double.POSITIVE_INFINITY;
        for (int y = yStart; y < yEnd; y++) {
            double left = Double.NEGATIVE_INFINITY, right = Double.POSITIVE_INFINITY;
            for (var r : rects) {
                if (r[1] < y + 1 - 1e-6 && r[4] > y + 1e-6) {
                    if (r[3] <= 0) left = Math.max(left, r[3]);
                    if (r[0] >= 0) right = Math.min(right, r[0]);
                }
            }
            if (Double.isFinite(left) && Double.isFinite(right)) {
                double w = (right - left) / 16.0;
                slices.add(new Slice((y - floor) / 16.0, (y + 1 - floor) / 16.0, w));
                minW = Math.min(minW, w);
            }
        }
        double clearH = Double.isFinite(ceiling) ? (ceiling - floor) / 16.0 : Double.POSITIVE_INFINITY;
        return new Envelope(floor / 16.0, clearH, Double.isFinite(minW) ? minW : Double.POSITIVE_INFINITY, maxAbsZ / 16.0,
                List.copyOf(slices));
    }

    /** Measures the narrowest clear gap between left and right side rails over a sloped/stepped open corridor (no roof). */
    private static Envelope measureSideWalls(JsonArray boxes, double floor, double frontZ) {
        double left = Double.NEGATIVE_INFINITY, right = Double.POSITIVE_INFINITY;
        for (var raw : boxes) {
            var b = raw.getAsJsonArray();
            double x0 = b.get(0).getAsDouble(), x1 = b.get(3).getAsDouble();
            if (x0 < 0 && x1 > 0) continue;
            if (x1 <= 0) left = Math.max(left, x1);
            if (x0 >= 0) right = Math.min(right, x0);
        }
        double minW = Double.isFinite(left) && Double.isFinite(right) ? (right - left) / 16.0 : Double.POSITIVE_INFINITY;
        return new Envelope(floor, Double.POSITIVE_INFINITY, minW, Math.abs(frontZ), List.of());
    }

    /** Measures the clear horizontal opening across the centre (z=0) inside the rim band of a trampoline. */
    private static Envelope measureRim(JsonArray boxes, double bedHeight, double outerZ) {
        double yBand = bedHeight * 16.0;
        double left = Double.NEGATIVE_INFINITY, right = Double.POSITIVE_INFINITY;
        for (var raw : boxes) {
            var b = raw.getAsJsonArray();
            double x0 = b.get(0).getAsDouble(), y0 = b.get(1).getAsDouble(), z0 = b.get(2).getAsDouble();
            double x1 = b.get(3).getAsDouble(), y1 = b.get(4).getAsDouble(), z1 = b.get(5).getAsDouble();
            if (y0 <= yBand && y1 > yBand && z0 <= 0 && z1 >= 0) {
                if (x1 <= 0) left = Math.max(left, x1);
                if (x0 >= 0) right = Math.min(right, x0);
            }
        }
        double minW = Double.isFinite(left) && Double.isFinite(right) ? (right - left) / 16.0 : Double.POSITIVE_INFINITY;
        return new Envelope(bedHeight, Double.POSITIVE_INFINITY, minW, outerZ, List.of());
    }
}
