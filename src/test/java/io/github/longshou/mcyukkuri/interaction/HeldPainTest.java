package io.github.longshou.mcyukkuri.interaction;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.dialogue.SpeechAddress.HumanRelation;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationFit;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.pet.OwnerHandReaction;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A crushing hand changes two things about the faces a body would show, and no other (body.md): no anger, and in the end an open mouth. */
class HeldPainTest {
    private static String family(String face) { return PresentationFit.RULES.faces().get(face).family(); }

    @Test void onlyAnAngryAnswerGivesWayToThePainAlreadyShown() {
        for (var face : PresentationFit.RULES.faces().keySet()) {
            String shown = HeldPain.faceAtMercy(face, "squeezed_frown");
            if (family(face).equals("anger") && !face.equals("impact")) assertEquals("squeezed_frown", shown, face);
            else assertEquals(face, shown, face + " is hers and stays");
        }
        assertEquals("", HeldPain.faceAtMercy("", "squeezed_frown"), "no answer: the hold has its own face");
    }

    @Test void whatGoesOnIsPainAndNeverACheekfulOrAnotherAnger() {
        for (var shown : List.of("squeezed_sob", "pressed_cry", "teary_frown", "teary_pant", "afraid", "horrified")) assertEquals(shown, HeldPain.faceAtMercy("angry", shown));
        for (var shown : List.of("mouth_full_worried", "angry", "closed_smile", "neutral")) assertEquals("", HeldPain.faceAtMercy("angry", shown), shown);
    }

    /** Every face the original showed in a crushing hand (scripts/hand_timeline.py --record) is still what its source gives, but for the anger. */
    @Test void theRecordedOriginalStands() throws Exception {
        var seen = new TreeSet<String>();
        try (var in = new InputStreamReader(new GZIPInputStream(Files.newInputStream(Path.of("scripts/fixtures/hand-timeline.json.gz"))), StandardCharsets.UTF_8)) {
            for (var scene : JsonParser.parseReader(in).getAsJsonObject().asMap().values()) for (var run : scene.getAsJsonArray())
                for (var hold : run.getAsJsonObject().asMap().values()) for (var raw : hold.getAsJsonObject().getAsJsonArray("phases")) {
                    var phase = raw.getAsJsonObject();
                    if (!phase.get("phase").getAsString().matches("(squeeze|eased) .*")) continue;
                    for (var row : phase.getAsJsonArray("face")) {
                        String face = row.getAsJsonArray().get(2).getAsString(), source = row.getAsJsonArray().get(3).getAsString();
                        if (source.startsWith("state:")) assertEquals(face, StateOverrides.face(source.substring(6)), source);
                        else if (!HeldPain.defiant(face)) assertEquals(face, HeldPain.faceAtMercy(face, "pressed_cry"), source);
                        seen.add(face);
                    }
                }
        }
        assertTrue(seen.containsAll(List.of("mouth_full_worried", "pressed_cry", "squeezed_frown", "squeezed_sob", "teary_frown", "cry")), seen::toString);
    }

    @Test void theHardSqueezeOpensTheMouthOfAnApprovedFace() throws Exception {
        assertEquals("squeezed_sob", HeldPain.struggling(false, 90, 0), "a timid one cries out at once");
        int bold = HeldPain.bitten(50);
        assertTrue(HeldPain.bitten(90) > bold && bold >= 10, "long enough to be read: " + bold);
        assertEquals("squeezed_frown", HeldPain.struggling(true, 50, bold - 1));
        assertEquals("squeezed_sob", HeldPain.struggling(true, 50, bold));
        var faces = JsonParser.parseString(Files.readString(Path.of("standards/yukkuri-library/expressions/registry.json"))).getAsJsonObject().getAsJsonObject("faces");
        for (var face : List.of("squeezed_frown", "squeezed_sob")) assertTrue(faces.getAsJsonObject(face).has("approved"), face);
        assertTrue(faces.getAsJsonObject("squeezed_sob").get("open_mouth").getAsBoolean());
    }

    @Test void outOfTheHandItGetsAwayOrCrumplesAndNeverAnswersBack() {
        for (var relation : HumanRelation.values()) for (int boldness = 0; boldness <= 100; boldness += 10) for (double dread : new double[]{0, .2, .5, .9})
            for (long seed = 0; seed < 5; seed++) {
                var beat = OwnerHandReaction.gripReleased(new OwnerHandReaction.Subject(relation, dread, 50, 50, boldness, 50, 50, 20, false, true, seed));
                assertTrue(List.of("sad", "fear").contains(family(beat.face())), relation + " boldness " + boldness + ": " + beat);
                assertNotEquals("hostile", beat.variant());
            }
    }
}
