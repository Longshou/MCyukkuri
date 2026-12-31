package io.github.longshou.mcyukkuri.interaction;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.dialogue.SpeechAddress.HumanRelation;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationFit;
import io.github.longshou.mcyukkuri.entity.presentation.StateOverrides;
import io.github.longshou.mcyukkuri.pet.OwnerHandReaction;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** In a hand that crushes it a body shows its pain and nothing else (body.md: no anger while it hurts). */
class HeldPainTest {
    private static Set<String> statesUnderPressure() {
        var states = new LinkedHashSet<>(List.of("operation.cheeks_full", "operation.gushing", "operation.gushed", "operation.grip_spent"));
        for (boolean grits : new boolean[]{false, true}) for (int control = 0; control <= 100; control += 25)
            for (int ticks = 0; ticks < 400; ticks++) for (boolean failing : new boolean[]{false, true})
                states.add(HeldPain.squeezed(ticks, HeldPain.bitten(grits, control), failing));
        for (int ticks = 0; ticks < HeldPain.PANT_TICKS; ticks++) states.add(HeldPain.eased(ticks));
        return states;
    }

    @Test void nothingButPainShowsInACrushingHand() {
        for (var state : statesUnderPressure()) {
            assertEquals("sad", PresentationFit.RULES.faces().get(StateOverrides.face(state)).family(), state);
            assertTrue(StateOverrides.bypass(state), state + " is not held back by a mood");
        }
        assertEquals("", HeldPain.eased(HeldPain.PANT_TICKS));
    }

    @Test void theHardSqueezeOpensTheMouthOfAnApprovedFace() throws Exception {
        assertEquals("operation.grip", HeldPain.squeezed(0, HeldPain.bitten(false, 90), false), "a timid one cries out at once");
        int bold = HeldPain.bitten(true, 50);
        assertTrue(HeldPain.bitten(true, 90) > bold && bold >= 10, "long enough to be read: " + bold);
        assertEquals("squeezed_frown", StateOverrides.face(HeldPain.squeezed(bold - 1, bold, false)));
        assertEquals("squeezed_sob", StateOverrides.face(HeldPain.squeezed(bold, bold, false)));
        var faces = JsonParser.parseString(Files.readString(Path.of("standards/yukkuri-library/expressions/registry.json"))).getAsJsonObject().getAsJsonObject("faces");
        for (var face : List.of("squeezed_frown", "squeezed_sob")) assertTrue(faces.getAsJsonObject(face).has("approved"), face);
        assertTrue(faces.getAsJsonObject("squeezed_sob").get("open_mouth").getAsBoolean());
    }

    @Test void atTheMercyOfAHandNoOneIsAngryOrBored() {
        for (var family : List.of("anger", "neutral", "joy", "disgust")) assertFalse(HeldPain.canShow(family), family);
        for (var family : List.of("sad", "fear", "shy")) assertTrue(HeldPain.canShow(family), family);
    }

    @Test void outOfTheHandItGetsAwayOrCrumplesAndNeverAnswersBack() {
        for (var relation : HumanRelation.values()) for (int boldness = 0; boldness <= 100; boldness += 10) for (double dread : new double[]{0, .2, .5, .9})
            for (long seed = 0; seed < 5; seed++) {
                var beat = OwnerHandReaction.gripReleased(new OwnerHandReaction.Subject(relation, dread, 50, 50, boldness, 50, 50, 20, false, true, seed));
                assertTrue(HeldPain.canShow(PresentationFit.RULES.faces().get(beat.face()).family()), relation + " boldness " + boldness + ": " + beat);
                assertNotEquals("hostile", beat.variant());
            }
    }
}
