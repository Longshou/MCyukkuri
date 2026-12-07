package io.github.longshou.mcyukkuri.entity.presentation;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Shared presentation data. Selection observes behavior; rows never drive gameplay. */
public final class Moments {
    private static final JsonObject DATA = read();
    public record Frame(JsonObject step, int index, float seconds, float start) {
        public String clip() { return step.get("clip").getAsString(); }
        public float intensity() { return step.get("intensity").getAsFloat(); }
        public float tempo() { return step.get("tempo").getAsFloat(); }
        public String optional(String key) { return step.has(key) ? step.get(key).getAsString() : ""; }
        public String face(String fallback) {
            for (var value : step.getAsJsonArray("faces")) {
                var pair = value.getAsJsonArray();
                if (seconds >= pair.get(0).getAsFloat()) fallback = pair.get(1).getAsString();
            }
            return fallback;
        }
    }
    private static JsonObject read() {
        var stream = Moments.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/moments.json");
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
    }
    public static String select(String table, String key, String fallback) {
        var value = DATA.getAsJsonObject(table).get(key);
        return value == null ? fallback : value.getAsString();
    }
    public static String predatorFace(String expression) {
        var value = DATA.getAsJsonObject("predator_faces").get(expression);
        return value == null ? expression : value.getAsString();
    }
    public static JsonObject row(String id) { return DATA.getAsJsonObject("moments").getAsJsonObject(id); }
    public static String clip(String id) { return row(id).getAsJsonArray("steps").get(0).getAsJsonObject().get("clip").getAsString(); }
    /** The family of a semantic performance id. */
    public static String performanceFamily(String semantic) {
        return DATA.getAsJsonObject("performances").getAsJsonObject(semantic).get("family").getAsString();
    }
    /** The row a semantic id and the body's facts select: the first row whose {@code when} it matches, else the unconditional one. */
    public static String performanceRow(String semantic, Facts facts) {
        for (var value : DATA.getAsJsonObject("performances").getAsJsonObject(semantic).getAsJsonArray("rows")) {
            var spec = value.getAsJsonObject();
            if (!spec.has("when") || facts.matches(spec.getAsJsonObject("when"))) return spec.get("row").getAsString();
        }
        throw new IllegalStateException("No row for performance " + semantic);
    }
    /** The row an entry selects when no fact chooses another (its last row, which has no {@code when}). */
    public static String performanceDefault(String semantic) {
        var rows = DATA.getAsJsonObject("performances").getAsJsonObject(semantic).getAsJsonArray("rows");
        return rows.get(rows.size() - 1).getAsJsonObject().get("row").getAsString();
    }
    /** The hold tier a row writes; the entity turns it into the individual's stay. */
    public static String hold(String id) { return row(id).get("hold").getAsString(); }
    /** How far a row's lean takes its hold range for this individual; the face's mood formula when the row writes none. */
    public static float lean(String id, String face, int attachment, int selfControl, int boldness, int friendliness) {
        var lean = row(id).getAsJsonObject("lean");
        return lean == null
                ? FaceTier.lean(FaceMood.of(face), attachment, selfControl, boldness, friendliness)
                : FaceTier.lean(lean, attachment, selfControl, boldness, friendliness);
    }
    /** Whether a row plays a clip that loops: it then stays for the hold instead of its clip length. */
    public static boolean loop(String id) { return row(id).get("loop").getAsBoolean(); }
    /** Whether the row's beat replaces or keeps what is shown meanwhile. */
    public static boolean bound(String id) { var value = row(id).get("bound"); return value != null && value.getAsBoolean(); }
    /** Whether the row plays even over a running bound or higher reaction (the old forced pain, danger or farewell beat). */
    public static boolean force(String id) { var value = row(id).get("force"); return value != null && value.getAsBoolean(); }
    /** The clip the row plays after its own run, or "" when it names none. */
    public static String after(String id) {
        var value = row(id).get("after");
        return value == null ? "" : value.getAsString();
    }
    /** The face a family shows when a row paints none. */
    public static String familyFace(String family) {
        return DATA.getAsJsonObject("families").getAsJsonObject(family).get("face").getAsString();
    }
    /** The row a family descends to when a row's clip cannot play on the form. */
    public static String familyDefault(String family) {
        return DATA.getAsJsonObject("families").getAsJsonObject(family).get("default").getAsString();
    }
    /** The shared base action of a clip, or "" when it names none. */
    public static String clipBase(String clip) {
        var value = DATA.getAsJsonObject("clip_bases").get(clip);
        return value == null ? "" : value.getAsString();
    }
    public static int ticks(String id) { return Math.max(1, (int)Math.ceil(duration(id)*20)); }
    /** The run a row writes for itself, else {@code fallback}. */
    public static int ticks(String id, int fallback) { var value = row(id).get("ticks"); return value == null ? fallback : value.getAsInt(); }
    /** Whether the row is a decorative flourish: it never repaints an activity face and never lingers. */
    public static boolean decorative(String id) { var value = row(id).get("decorative"); return value != null && value.getAsBoolean(); }
    /** Whether the row's line is spoken at its clip's start rather than as the reaction's own line. */
    public static boolean cue(String id) { var value = row(id).get("cue"); return value != null && value.getAsBoolean(); }
    /** The row's speech delay in ticks (0 when the line is spoken at once). */
    public static int delay(String id) { var value = row(id).get("delay"); return value == null ? 0 : value.getAsInt(); }
    public static float duration(String id) {
        float duration = 0;
        for (var step : row(id).getAsJsonArray("steps")) duration += duration(step.getAsJsonObject());
        return duration;
    }
    private static float duration(JsonObject step) {
        return ClipMarkers.of(step.get("clip").getAsString()).seconds() / step.get("tempo").getAsFloat();
    }
    public static Frame frame(String id, float elapsed) {
        var row = row(id);
        float total = duration(id);
        float start = row.get("loop").getAsBoolean() ? (float)Math.floor(Math.max(0, elapsed)/total)*total : 0;
        float time = row.get("loop").getAsBoolean() ? Math.max(0, elapsed)-start : Math.clamp(elapsed, 0, total);
        var steps = row.getAsJsonArray("steps");
        for (int i = 0; i < steps.size(); i++) {
            var step = steps.get(i).getAsJsonObject();
            float length = duration(step);
            if (time < length || i == steps.size()-1) return new Frame(step, i, time, start);
            time -= length;
            start += length;
        }
        throw new IllegalStateException("Empty moment " + id);
    }
    public static String face(String id, float elapsed, String fallback) {
        return frame(id, elapsed).face(fallback);
    }
    private Moments() {}
}
