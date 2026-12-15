package io.github.longshou.mcyukkuri.entity.presentation;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.OwnerFear;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The whole-block overrides a body state paints over its ordinary presentation: each state names the face it shows
 * (aquatic bodies read {@code aquatic_face}), the clip it owns, its precedence and whether the face bypasses
 * {@link FaceRules}. The data is {@code presentation/state_overrides.json}; the arbiter carries no face literal of
 * these states. Also the fallback face of a clip whose data carries no span for a beat.
 */
public final class StateOverrides {
    private static final JsonObject ROOT = read();
    private static final JsonObject STATES = ROOT.getAsJsonObject("states");
    private static final JsonObject CLIP_FACES = ROOT.getAsJsonObject("clip_faces");
    private static final JsonObject ACTIVITIES = ROOT.getAsJsonObject("activities");

    private StateOverrides() {}

    /** The face a state paints; aquatic bodies show its {@code aquatic_face} when it names one. */
    public static String face(String state) { return face(state, false); }

    public static String face(String state, boolean aquatic) {
        var row = state(state);
        if (aquatic && row.has("aquatic_face")) return row.get("aquatic_face").getAsString();
        return row.get("face").getAsString();
    }

    /**
     * The face of what the body is doing (an activity id such as {@code hunt.stare}), picked by the body's own stat band: the first row
     * whose {@code when.band} is {@code band}, the last row (no {@code when}) otherwise. The activity table is the only place these faces are written.
     */
    public static String activity(String id, String band) {
        var node = ACTIVITIES.getAsJsonObject(id);
        if (node == null) throw new IllegalStateException("No presentation activity " + id);
        var facts = Facts.of("").band(band);
        for (var row : node.getAsJsonArray("rows")) {
            var object = row.getAsJsonObject();
            if (!object.has("when") || facts.matches(object.getAsJsonObject("when"))) return object.get("face").getAsString();
        }
        throw new IllegalStateException("Presentation activity " + id + " has no closing row");
    }

    public static String activity(String id) { return activity(id, ""); }

    /** The clip a state plays, or "" when the state keeps whatever clip the body is already in. */
    public static String clip(String state) {
        var row = state(state);
        return row.has("clip") ? row.get("clip").getAsString() : "";
    }

    /** Whether the state's face passes {@link FaceRules} untouched; a source that is not a state (a goal, an ordinary layer) does not. */
    public static boolean bypass(String source) {
        return STATES.has(source) && STATES.getAsJsonObject(source).get("bypass").getAsBoolean();
    }

    /** The fallback face of a clip that carries no span for the sampled beat; a clip without one is a coding error here. */
    public static String clipFace(String clip) {
        var face = CLIP_FACES.get(clip);
        if (face == null) throw new IllegalStateException("No presentation clip face for " + clip);
        return face.getAsString();
    }

    /** The state of an operation pose that paints its own face; a body under a lift or a rump holds its carried or hurt face instead. */
    public static String operationState(String pose) {
        return switch (pose) {
            case "HAT_REMOVE" -> "operation.hat_remove";
            case "HAT_RETURN", "RUB" -> "operation.hat_return";
            case "FIXED" -> "operation.fixed";
            case "WRAPPED", "HOOK" -> "operation.wrapped";
            case "VIBRATE", "BOX" -> "operation.vibrate";
            case "GRIP" -> "operation.grip";
            case "SLIDE" -> "operation.slide";
            case "ROLL" -> "operation.roll";
            case "ASSIST" -> "operation.assist";
            default -> "operation.other";
        };
    }

    /** A startled swimmer shares the struggle and recovery faces of other victims. Keep its own impact and exhausted pant. */
    public static String waterFace(boolean aquatic, String phase, boolean startled) {
        boolean distressed = startled && (phase.equals("STRUGGLE") || phase.equals("RECOVER"));
        return face(waterState(phase), aquatic && !distressed);
    }

    /** The water state of a distress phase; a phase without one shows the same face as idling in it always did. */
    public static String waterState(String phase) {
        return switch (phase) {
            case "IMPACT" -> "water.impact";
            case "STRUGGLE" -> "water.struggle";
            case "EXHAUSTED" -> "water.exhausted";
            case "RECOVER" -> "water.recover";
            default -> "water.other";
        };
    }

    /** The state of a body pinned under a predator: the closed-eye impact bridges the first half second, then one pin cry holds the struggle; "" when free. */
    public static String pinnedState(float heldTicks) {
        return heldTicks < 0 ? "" : heldTicks < 10 ? "pinned.struck" : "pinned.held";
    }

    /** The state of a body held in the hand with no answer showing: crying or pleading from a pet that dreads its owner, uneasy from a
     *  wary one, content from a trusting one that is calm, plain otherwise; a hand that is not its owner's is the strange hand it always was. */
    public static String carriedState(boolean owned, double dread, float unease, double tie) {
        if (!owned) return "carried.stranger";
        if (dread >= OwnerFear.PLEAD_DREAD) return "carried.plead";
        if (dread >= OwnerFear.SHRINK_DREAD || unease >= BondLevels.UNEASE_CARE_LIMIT) return "carried.wary";
        return tie >= .5 && unease < BondLevels.UNEASE_LOW_LIMIT ? "carried.calm" : "carried.plain";
    }

    /** Every state id in precedence order, top of the arbiter's chain first (the loader refuses a table out of this order). */
    public static List<String> order() {
        var ids = new ArrayList<String>();
        for (var entry : STATES.entrySet()) ids.add(entry.getKey());
        ids.sort(Comparator.comparingInt(id -> STATES.getAsJsonObject(id).get("priority").getAsInt()));
        return List.copyOf(ids);
    }

    private static JsonObject state(String id) {
        var row = STATES.getAsJsonObject(id);
        if (row == null) throw new IllegalStateException("No presentation state " + id);
        return row;
    }

    private static JsonObject read() {
        var stream = StateOverrides.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/state_overrides.json");
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            var root = JsonParser.parseReader(reader).getAsJsonObject();
            int last = 0;
            for (var entry : root.getAsJsonObject("states").entrySet()) {
                int priority = entry.getValue().getAsJsonObject().get("priority").getAsInt();
                if (priority <= last) throw new IllegalStateException("Presentation states out of precedence at " + entry.getKey());
                last = priority;
            }
            return root;
        } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
    }
}
