package io.github.longshou.mcyukkuri.entity.presentation;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Shared presentation data. Selection observes behavior; rows never drive gameplay. */
public final class Moments {
    private static final JsonObject DATA = read();
    private static final Map<String, JsonObject> MOMENTS = indexObjects(DATA.getAsJsonObject("moments"));
    private static final Map<String, JsonObject> PERFORMANCES = indexObjects(DATA.getAsJsonObject("performances"));
    private static final Map<String, JsonObject> FAMILIES = indexObjects(DATA.getAsJsonObject("families"));
    private static final Map<String, String> PREDATOR_FACES = indexStrings(DATA.getAsJsonObject("predator_faces"));
    private static final Map<String, String> CLIP_BASES = indexStrings(DATA.getAsJsonObject("clip_bases"));
    private static final Map<String, Map<String, String>> TABLES = indexTables(DATA);
    private static Map<String, JsonObject> indexObjects(JsonObject object) {
        var out = new HashMap<String, JsonObject>(object.size() * 2);
        for (var entry : object.entrySet()) out.put(entry.getKey(), entry.getValue().getAsJsonObject());
        return out;
    }
    private static Map<String, String> indexStrings(JsonObject object) {
        var out = new HashMap<String, String>(object.size() * 2);
        for (var entry : object.entrySet()) out.put(entry.getKey(), entry.getValue().getAsString());
        return out;
    }
    private static Map<String, Map<String, String>> indexTables(JsonObject root) {
        var out = new HashMap<String, Map<String, String>>(root.size() * 2);
        for (var entry : root.entrySet()) {
            if (!entry.getValue().isJsonObject()) continue;
            var obj = entry.getValue().getAsJsonObject();
            var map = new HashMap<String, String>(obj.size() * 2);
            boolean allStrings = true;
            for (var inner : obj.entrySet()) {
                var val = inner.getValue();
                if (val.isJsonPrimitive() && val.getAsJsonPrimitive().isString()) map.put(inner.getKey(), val.getAsString());
                else { allStrings = false; break; }
            }
            if (allStrings) out.put(entry.getKey(), map);
        }
        return out;
    }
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
        var map = TABLES.get(table);
        if (map != null) return map.getOrDefault(key, fallback);
        var value = DATA.getAsJsonObject(table).get(key);
        return value == null ? fallback : value.getAsString();
    }
    public static String predatorFace(String expression) {
        return PREDATOR_FACES.getOrDefault(expression, expression);
    }
    public static JsonObject row(String id) { return MOMENTS.get(id); }
    /** The clip the row plays: its own first step's, after any lead-in. */
    public static String clip(String id) { return row(id).getAsJsonArray("steps").get(lead(id)).getAsJsonObject().get("clip").getAsString(); }
    /**
     * The one-shot steps a row opens with before its own (the export-generated crossing lead-in of a performance row, FaceRules#lead;
     * presentation/README.md 过渡规则): 0 for an authored row. The lead runs once on the row's own clock, then the row plays as authored.
     */
    public static int lead(String id) { var value = row(id).get("lead"); return value == null ? 0 : value.getAsInt(); }
    /** Ticks the row's lead-in stands before the row itself (0: none). */
    public static int leadTicks(String id) {
        var steps = row(id).getAsJsonArray("steps");
        float seconds = 0;
        for (int i = 0; i < lead(id); i++) seconds += duration(steps.get(i).getAsJsonObject());
        return Math.round(seconds * 20);
    }
    /** The family of a semantic performance id. */
    public static String performanceFamily(String semantic) {
        return PERFORMANCES.get(semantic).get("family").getAsString();
    }
    /** The tag of a performance entry: the kind of event it answers. */
    public static String performanceTag(String semantic) {
        return PERFORMANCES.get(semantic).get("tag").getAsString();
    }
    /** The row a semantic id and the body's facts select: the first row whose {@code when} it matches, else the unconditional one. */
    public static String performanceRow(String semantic, Facts facts) {
        for (var value : PERFORMANCES.get(semantic).getAsJsonArray("rows")) {
            var spec = value.getAsJsonObject();
            if (!spec.has("when") || facts.matches(spec.getAsJsonObject("when"))) return spec.get("row").getAsString();
        }
        throw new IllegalStateException("No row for performance " + semantic);
    }
    /** The hold tier a row writes; the entity turns it into the individual's stay. */
    public static String hold(String id) { return row(id).get("hold").getAsString(); }
    /** How far a row's lean takes its hold range for this individual; the face's mood formula when the row writes none. */
    public static float lean(String id, String face, int attachment, int selfControl, int boldness, int friendliness) {
        var lean = row(id).getAsJsonObject("lean");
        return lean == null
                ? FaceRules.lean(FaceRules.Mood.of(face), attachment, selfControl, boldness, friendliness)
                : FaceRules.lean(lean, attachment, selfControl, boldness, friendliness);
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
        return FAMILIES.get(family).get("face").getAsString();
    }
    /** The row a family descends to when a row's clip cannot play on the form. */
    public static String familyDefault(String family) {
        return FAMILIES.get(family).get("default").getAsString();
    }
    /** The shared base action of a clip, or "" when it names none. */
    public static String clipBase(String clip) {
        return CLIP_BASES.getOrDefault(clip, "");
    }
    public static int ticks(String id) { return Math.max(1, (int)Math.ceil(duration(id)*20)); }
    /** The run a row writes for itself, else {@code fallback}. */
    public static int ticks(String id, int fallback) { var value = row(id).get("ticks"); return value == null ? fallback : value.getAsInt(); }
    private static final java.util.Set<String> MILESTONES = java.util.Set.of(
            "joy.child_grown", "joy.lesson_learned", "joy.skill_shine",
            "joy.meal_joy", "joy.meal_tasty",
            "joy.birth_done", "joy.egg_laid", "joy.egg_hatched", "joy.home_egg_hatched",
            "joy.home_match", "joy.match_intro", "joy.expecting_mother", "joy.expecting_father",
            "joy.greet_newborn", "joy.late_birth_overjoyed", "joy.declare_home", "joy.explore_spark", "joy.explore_rally",
            "joy.explore_depart", "joy.explore_return", "joy.good_thing_found", "joy.kin_return",
            // Calm event beats meant to be seen instead of dropped behind an idle/ambient face or 10t reading floor.
            "joy.meet_kin", "sad.stray_snubbed", "joy.settlement_hello", "sad.nest_yield",
            "joy.pee_leak_joy", "joy.street_joy");

    /** Whether the semantic id is a life milestone that retries briefly if the body is momentarily busy instead of dropping. */
    public static boolean milestone(String semantic) { return MILESTONES.contains(semantic); }

    /** Pure body & caller guard facts for whether a deferred milestone may still play or keep waiting. */
    public record MilestoneState(
            boolean alive, boolean removed, boolean dying, boolean coldStiff, boolean mindActive,
            boolean sleeping, boolean panicking, boolean grieving, boolean mourning,
            boolean hurting, boolean weak, boolean inWater, boolean inCustody, boolean carried,
            boolean fighting, boolean hunting, boolean inDanger, boolean threatHeld, boolean stillTrue) {}

    /** True when a deferred milestone still has a valid reason and a safe, calm body to show it on. */
    public static boolean allowDeferredMilestone(MilestoneState s) {
        return s.alive() && !s.removed() && !s.dying() && !s.coldStiff() && !s.mindActive()
                && !s.sleeping() && !s.panicking() && !s.grieving() && !s.mourning()
                && !s.hurting() && !s.weak() && !s.inWater() && !s.inCustody() && !s.carried()
                && !s.fighting() && !s.hunting() && !s.inDanger() && !s.threatHeld() && s.stillTrue();
    }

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
        var steps = row.getAsJsonArray("steps");
        int lead = lead(id);
        float opening = 0;
        for (int i = 0; i < lead; i++) opening += duration(steps.get(i).getAsJsonObject());
        if (elapsed < opening) return frame(steps, 0, Math.max(0, elapsed), 0);
        float total = duration(id) - opening;
        float start = row.get("loop").getAsBoolean() ? (float)Math.floor((elapsed - opening)/total)*total : 0;
        float time = row.get("loop").getAsBoolean() ? elapsed - opening - start : Math.clamp(elapsed - opening, 0, total);
        return frame(steps, lead, time, opening + start);
    }
    /** The step of {@code steps} from {@code first} on that {@code time} falls in, the frame starting at {@code start}. */
    private static Frame frame(com.google.gson.JsonArray steps, int first, float time, float start) {
        for (int i = first; i < steps.size(); i++) {
            var step = steps.get(i).getAsJsonObject();
            float length = duration(step);
            if (time < length || i == steps.size()-1) return new Frame(step, i, time, start);
            time -= length;
            start += length;
        }
        throw new IllegalStateException("Empty moment");
    }
    public static String face(String id, float elapsed, String fallback) {
        return frame(id, elapsed).face(fallback);
    }
    /** A clip with its own expression spans (e.g. the home declaration) starts on the same step as the rendered motion. */
    static String clipFace(String id, String asset, long tick, String fallback) {
        var current = frame(id, tick / 20f);
        // Subtract whole lead ticks before converting to seconds so e.g. 2.8 - 2.0 hits the 0.8 s span on time.
        return current.index() < lead(id) ? current.face(fallback)
                : ExpressionClips.sample(asset, current.clip(), (tick - Math.round(current.start() * 20)) / 20f * current.tempo(), fallback);
    }
    private Moments() {}
}
