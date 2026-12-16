package io.github.longshou.mcyukkuri.entity.presentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Ask;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Gate;
import io.github.longshou.mcyukkuri.mind.MindMood;
import java.io.InputStreamReader;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The four cases the P1 review found broken (.local/refactor/reports/rv-wp-emotion-p1.md), held by the admission before a beat starts
 * (presentation/README.md 过渡规则): the crossing is carried by the admitted row itself, never parked behind it.
 */
class AdmissionTest {
    private static final JsonObject RUNTIME = read("moments.json");

    private static JsonObject read(String file) {
        try (var in = AdmissionTest.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/" + file)) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
    }

    private static JsonArray rows(String semantic) {
        return RUNTIME.getAsJsonObject("performances").getAsJsonObject(semantic).getAsJsonArray("rows");
    }

    private static MindMood mood(float comfort, float activation, String low) {
        var mood = new MindMood();
        mood.restore(comfort, activation, low);
        return mood;
    }

    private static Gate after(String face) {
        var gate = new Gate();
        gate.show(face, new Ask(false, false, true, false, ""), 0, mood(.6f, 1, null));
        return gate;
    }

    /** The variant of {@code row} for {@code lead} keeps the row exactly: one lead step, then the row's own steps and every flag. */
    private static void assertCarriesTheRow(String row, String lead) {
        var authored = Moments.row(row);
        var variant = Moments.row(row + "~" + lead);
        assertEquals(1, Moments.lead(row + "~" + lead));
        var steps = variant.getAsJsonArray("steps");
        assertEquals(authored.getAsJsonArray("steps").size() + 1, steps.size());
        for (int i = 0; i < authored.getAsJsonArray("steps").size(); i++)
            assertEquals(authored.getAsJsonArray("steps").get(i), steps.get(i + 1), "the row plays as authored after its lead");
        for (var key : new String[] {"hold", "loop", "lean", "bound", "force", "cue", "delay", "after", "decorative"})
            assertEquals(authored.get(key), variant.get(key), key);
        assertEquals(Moments.clip(row), Moments.clip(row + "~" + lead), "the row's own clip, started with the line");
        int leadTicks = 0;
        for (var step : FaceRules.leadFaces(lead)) leadTicks += step.ticks();
        assertEquals(leadTicks, Moments.leadTicks(row + "~" + lead));
        assertEquals(FaceRules.leadFaces(lead).getFirst().face(), Moments.face(row + "~" + lead, 0, "x"), "it opens on the lead");
        assertEquals(Moments.face(row, 0, "x"), Moments.face(row + "~" + lead, leadTicks / 20f, "x"), "then on its own face");
    }

    @Test void dyingLastWordsStillPlay() {
        // P1: dying was set before the last words were asked for; the lead-in's empty event replaced the kin row and was then dropped.
        var spec = rows("sad.dying_last_words");
        String authored = spec.get(spec.size() - 1).getAsJsonObject().get("row").getAsString();
        String opening = Moments.face(authored, 0, "x");
        assertEquals("", FaceRules.lead(opening, after("happy"), mood(.6f, 1, null), 40, true),
                "a dying body says its last words on the authored row at once");
        // A body not yet dying crosses through the row's own lead-in: the same row, the same line, nothing waits behind it.
        String lead = FaceRules.lead(opening, after("happy"), mood(.6f, 1, null), 40, false);
        assertFalse(lead.isEmpty());
        boolean selectable = false;
        for (var row : spec) {
            var when = row.getAsJsonObject().getAsJsonObject("when");
            selectable |= when != null && when.has("lead") && when.get("lead").getAsString().equals(lead)
                    && row.getAsJsonObject().get("row").getAsString().equals(authored + "~" + lead);
        }
        assertTrue(selectable, "the entry selects the row's own variant by the derived fact");
        assertCarriesTheRow(authored, lead);
    }

    @Test void speechNeverStartsOnASubstituteFace() {
        // P1: a joy row's line started while publication substituted a bridge or held the face before for its floor. The admitted row's
        // first face is the face published on the tick its line starts, whatever was shown just before.
        var beat = new Ask(false, false, true, false, "");
        int variants = 0;
        for (var entry : RUNTIME.getAsJsonObject("performances").entrySet())
            for (var spec : entry.getValue().getAsJsonObject().getAsJsonArray("rows")) {
                String row = spec.getAsJsonObject().get("row").getAsString();
                String first = Moments.face(row, 0, Moments.familyFace(Moments.performanceFamily(entry.getKey())));
                for (var before : new String[] {"happy", "cry", "cold", "neutral"}) {
                    var gate = after(before);
                    assertEquals(first, gate.show(first, beat, 3, mood(-.9f, 0, "sad")).face(), row + " after " + before);
                }
                if (Moments.lead(row) > 0) {
                    variants++;
                    String lead = row.substring(row.indexOf('~') + 1);
                    assertCarriesTheRow(row.substring(0, row.indexOf('~')), lead);
                }
            }
        assertTrue(variants > 100, "the generated lead-ins are selectable: " + variants);
    }

    @Test void anAuthoredTimelinePlaysExactly() {
        // P1: the crossing put blank_confused into the offering's split beat and neutral into the home claim's sneer.
        for (var row : new String[] {"behavior_self_offer_give", "behavior_self_offer_give_cry"}) {
            var gate = after("teary_smile");
            var beat = new Ask(true, false, true, false, "");
            for (int tick = 0; tick <= Moments.ticks(row); tick++) {
                String authored = Moments.face(row, tick / 20f, "x");
                assertEquals(authored, gate.show(authored, beat, 40 + tick, mood(-.9f, 3, "sad")).face(), row + " at " + tick);
            }
            assertEquals("dying_closed", Moments.face(row, 2.2f, "x"), "the split closes the eyes at its authored beat");
        }
        var spans = read("motion_corrections.json").getAsJsonObject("models").getAsJsonObject("reimu").getAsJsonObject("clips")
                .getAsJsonObject("home_declare").getAsJsonArray("expression_spans");
        var gate = after("neutral");
        var mood = mood(.3f, 1, null);
        String timeline = "clip:home_declare:100";
        for (int tick = 0; tick < 6 * 20; tick++) {
            String authored = "";
            for (var span : spans)
                if (tick / 20f >= span.getAsJsonArray().get(0).getAsFloat()) authored = span.getAsJsonArray().get(2).getAsString();
            assertEquals(authored, gate.show(authored, new Ask(false, false, false, false, timeline), 100 + tick, mood).face(),
                    "the authored home claim at " + tick);
        }
    }

    @Test void clipSpansBeginOnTheRenderedStepAfterTheLead() {
        String row = "joy_home_declare_smug_medium~teary_smile+closed_smile";
        int lead = Moments.leadTicks(row);
        for (int tick = 0; tick < lead; tick++)
            assertEquals(Moments.face(row, tick / 20f, ""), Moments.clipFace(row, "reimu", tick, ""), "lead at " + tick);
        for (int tick = 0; tick < 128; tick++)
            assertEquals(ExpressionClips.authored("reimu", "home_declare", tick / 20f),
                    Moments.clipFace(row, "reimu", lead + tick, "neutral"), "declaration at " + tick);
    }

    private static final Pattern WAITING = Pattern.compile("(?i)pending|destination|queue|deferred|callback|runnable|waiting|step|parked");

    @Test void noPendingDestinationRunnableOrCallbackIsKept() {
        // P1: a destination row, runnable, listener and callback were parked behind a temporary reaction and forced after 60 ticks.
        // The admission keeps only what was shown (Gate) and the two mood numbers (MindMood): nothing requested, nothing waiting.
        for (var type : new Class<?>[] {Gate.class, MindMood.class, Moments.class}) {
            for (var field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) && Modifier.isFinal(field.getModifiers())) continue;
                assertFalse(WAITING.matcher(field.getName()).find(), type.getSimpleName() + "." + field.getName());
                var kind = field.getType();
                assertFalse(Runnable.class.isAssignableFrom(kind) || java.util.function.Consumer.class.isAssignableFrom(kind)
                        || java.util.function.Supplier.class.isAssignableFrom(kind) || java.util.function.Function.class.isAssignableFrom(kind)
                        || Collection.class.isAssignableFrom(kind) || Map.class.isAssignableFrom(kind),
                        type.getSimpleName() + "." + field.getName() + " holds " + kind.getSimpleName());
            }
        }
        // The crossing lives in the row: every lead-in variant is a row of the runtime table, chosen by its derived fact like any other.
        for (var entry : RUNTIME.getAsJsonObject("performances").entrySet())
            for (var spec : entry.getValue().getAsJsonObject().getAsJsonArray("rows")) {
                var when = spec.getAsJsonObject().getAsJsonObject("when");
                if (when == null || !when.has("lead")) continue;
                String row = spec.getAsJsonObject().get("row").getAsString();
                assertTrue(row.endsWith("~" + when.get("lead").getAsString()) && Moments.lead(row) == 1, entry.getKey() + " " + row);
            }
    }
}
