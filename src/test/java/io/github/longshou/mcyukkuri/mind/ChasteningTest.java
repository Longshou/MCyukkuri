package io.github.longshou.mcyukkuri.mind;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.entity.presentation.FaceGate;
import io.github.longshou.mcyukkuri.entity.presentation.FaceMood;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ChasteningTest {
    private static final List<String> LADDER = CourseFaces.LADDER;
    private static final int TOP = LADDER.size() - 1;

    @Test void theLadderIsCryToHappyInRisingValence() {
        assertEquals(List.of("cry", "side_teary", "teary_smile", "closed_smile", "open_smile", "happy"), LADDER);
        for (int i = 1; i < LADDER.size(); i++)
            assertTrue(FaceMood.valence(LADDER.get(i)) > FaceMood.valence(LADDER.get(i - 1)), LADDER.get(i));
    }

    @Test void aStepNeverSkipsNorReversesNorPassesTheTop() {
        for (int rung = 0; rung <= TOP; rung++)
            for (long held = 0; held < 400; held += 7)
                for (int min : new int[] {0, 29, 60, 142}) {
                    int next = Chastening.step(rung, held, min);
                    assertTrue(next == rung || next == rung + 1, rung + " -> " + next);
                    assertTrue(next <= TOP);
                    if (held < min) assertEquals(rung, next, "a rung holds its minimum");
                }
    }

    @Test void anyRunOfKindnessesWalksTheLadderOneRungAtATime() {
        var random = new Random(7);
        for (int run = 0; run < 200; run++) {
            int rung = random.nextInt(2), min = Chastening.hold(.49f + random.nextFloat() * 1.88f);
            long now = 0, since = 0;
            var shown = new ArrayList<String>(List.of(LADDER.get(rung)));
            while (rung < TOP && now < 100_000) {
                now += 1 + random.nextInt(200);
                int next = Chastening.step(rung, now - since, min);
                if (next != rung) { rung = next; since = now; shown.add(LADDER.get(rung)); }
            }
            for (int i = 1; i < shown.size(); i++) {
                assertEquals(LADDER.indexOf(shown.get(i - 1)) + 1, LADDER.indexOf(shown.get(i)), "walk " + shown);
                assertFalse(shown.get(i - 1).equals("cry") && shown.get(i).equals("happy"));
            }
        }
    }

    @Test void theHoldOfARungFollowsTheRecoveryAndIsAlwaysReadable() {
        int fastest = Chastening.hold(FaceGate.recovery(0, 100, 0)), usual = Chastening.hold(1), slowest = Chastening.hold(FaceGate.recovery(100, 0, 100));
        assertTrue(fastest >= 10, "at least the half second a face needs: " + fastest);
        assertTrue(fastest < usual && usual < slowest, fastest + " " + usual + " " + slowest);
        assertEquals(Chastening.HOLD, usual);
        assertTrue(slowest <= 150, "a kindness every 7.5 s still climbs: " + slowest);
    }

    @Test void theBoldEnduresTheTimidOrDreadingShrinks() {
        assertFalse(Chastening.shrinks(95, 0));
        assertTrue(Chastening.shrinks(5, 0));
        assertFalse(Chastening.shrinks(50, 0));
        assertTrue(Chastening.shrinks(50, .6));
        assertTrue(Chastening.shrink(50, .3) > Chastening.shrink(50, 0), "dread pushes towards shrinking");
    }

    @Test void consecutiveScoldsDeepenWithoutReplayingTheFirstBeat() {
        assertEquals("endure", CourseFaces.scolded(1, false));
        assertEquals("teary_frown", CourseFaces.scolded(1, true));
        assertEquals("open_cry", CourseFaces.scolded(2, false));
        assertEquals("open_cry", CourseFaces.scolded(2, true));
        for (int beat = 3; beat < 6; beat++) assertEquals("squeezed_cry_tears", CourseFaces.scolded(beat, beat % 2 == 0));
        float strength = .35f;
        for (int beat = 2; beat <= 6; beat++) {
            float next = Chastening.escalate(strength, .35f);
            assertTrue(next >= strength && next <= 1);
            strength = next;
        }
        assertEquals(1f, Chastening.escalate(.95f, .35f));
    }

    @Test void theLadderStartsWhereTheBeatLeavesIt() {
        assertEquals(1, Chastening.entry(1, false, false, 1), "an enduring pet does not wail at its first scold");
        assertEquals(1, Chastening.entry(1, false, true, .5f));
        assertEquals(0, Chastening.entry(1, false, true, .8f), "a clinging, shrinking one cries at once");
        assertEquals(0, Chastening.entry(2, false, false, 0));
        assertEquals(0, Chastening.entry(1, true, false, 0), "a blow is the wail");
    }

    @Test void theAftermathLengthComesFromStrengthAndCharacter() {
        float clinging = FaceGate.recovery(95, 10, 0), bold = FaceGate.recovery(20, 70, 0), timid = FaceGate.recovery(40, 50, 0);
        for (float power : new float[] {.3f, .35f, .5f, .8f, 1}) {
            assertTrue(Chastening.length(power, clinging) >= 1.5f * 1.1f / .9f * Chastening.length(power, bold),
                    "the clinging, impulsive pet stays low at least half again as long, past the +-10% of each course");
            assertTrue(Chastening.length(power, clinging) > Chastening.length(power, timid));
        }
        assertTrue(Chastening.length(.8f, 1) > Chastening.length(.35f, 1));
        assertTrue(Chastening.length(0, FaceGate.recovery(0, 100, 0)) >= 290, "within the course clamp: " + Chastening.length(0, .49f));
        assertTrue(Chastening.length(1, FaceGate.recovery(100, 0, 100)) <= 24000 / 1.1f);
        assertTrue(Chastening.tail(.8, 1) > Chastening.tail(.1, 1), "the more it dreads its owner, the longer the cautious tail");
    }

    @Test void aSmartPetUnderstandsTheContrastAndTheRestStareBlankly() {
        assertEquals("ashamed", CourseFaces.contrast(Chastening.understands(80)));
        assertEquals("confused_small", CourseFaces.contrast(Chastening.understands(30)));
    }

    @Test void blowsWeighByTheirHurt() {
        assertEquals(.5f, EmotionCourse.Discipline.blow(.5f), 1e-6);
        assertEquals(.8f, EmotionCourse.Discipline.blow(1.5f), 1e-6);
        assertEquals(.8f, EmotionCourse.Discipline.blow(6), 1e-6);
    }

    @Test void everyFaceOfTheAftermathIsAnExistingFaceOfEveryModel() throws Exception {
        var faces = new HashSet<>(LADDER);
        faces.addAll(List.of(CourseFaces.scolded(1, false), CourseFaces.scolded(1, true), CourseFaces.scolded(2, false), CourseFaces.scolded(3, false),
                CourseFaces.CRY_OUT, CourseFaces.DAZED, CourseFaces.contrast(true), CourseFaces.contrast(false)));
        try (var in = ChasteningTest.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/face_library.json")) {
            var root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var model : root.getAsJsonObject("models").entrySet()) {
                var selectable = new HashSet<String>();
                for (var id : model.getValue().getAsJsonObject().getAsJsonArray("selectable")) selectable.add(id.getAsString());
                for (var face : faces) assertTrue(selectable.contains(face), model.getKey() + " lacks " + face);
            }
        }
    }
}
