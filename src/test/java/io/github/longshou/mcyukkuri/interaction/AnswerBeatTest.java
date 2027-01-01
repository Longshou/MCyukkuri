package io.github.longshou.mcyukkuri.interaction;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.mind.Sweetness;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AnswerBeatTest {
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000042");

    private static AnswerBeat.Stats stats(double dread, int obedience, int selfControl, int boldness, int attachment, boolean drowsy, boolean needy) {
        return new AnswerBeat.Stats(dread, obedience, selfControl, boldness, attachment, drowsy, needy);
    }

    private static AnswerBeat.Stats stats(double dread, int obedience, int selfControl, int boldness, int attachment, int friendliness, long seed) {
        return new AnswerBeat.Stats(dread, obedience, selfControl, boldness, attachment, friendliness, seed, false, false);
    }

    @Test void theAcknowledgementIsSplitByDreadDrowsinessAndBoldness() {
        assertEquals("stiffen", AnswerBeat.ack(stats(.5, 50, 50, 90, 90, true, false), false, false).variant());
        assertEquals("half_wake", AnswerBeat.ack(stats(0, 50, 50, 90, 90, true, false), false, false).variant());
        assertEquals("perk_up", AnswerBeat.ack(stats(0, 50, 50, 70, 20, false, false), false, false).variant());
        assertEquals("look_up", AnswerBeat.ack(stats(0, 50, 50, 70, 20, false, false), true, false).variant());
        assertEquals("attend", AnswerBeat.ack(stats(0, 50, 50, 30, 30, false, false), false, false).variant());
    }

    @Test void aRepeatedClickShowsAnotherFaceButNeverAHigherTierThanTheAnswerThatFollows() {
        for (var s : new AnswerBeat.Stats[] {stats(.5, 50, 50, 50, 50, false, false), stats(0, 50, 50, 70, 20, false, false), stats(0, 50, 50, 20, 20, true, false)}) {
            var first = AnswerBeat.ack(s, false, false);
            var again = AnswerBeat.ack(s, false, true);
            assertNotEquals(first.face(), again.face());
            assertEquals(FaceRules.Tier.SHORT, again.tier());
        }
    }

    @Test void anInviteIsRefusedByReasonAndByTheNumbers() {
        assertEquals("tremble_apology", AnswerBeat.refusal("fear", true, stats(.1, 80, 50, 30, 50, false, false), false).variant());
        assertEquals("defiant", AnswerBeat.refusal("fear", true, stats(0, 20, 50, 80, 50, false, false), false).variant());
        assertEquals("slow_turn", AnswerBeat.refusal("leisure", true, stats(0, 20, 50, 80, 50, true, false), false).variant());
        assertEquals("polite_decline", AnswerBeat.refusal("leisure", true, stats(0, 70, 50, 50, 50, false, false), false).variant());
        assertEquals("pushback", AnswerBeat.refusal("leisure", true, stats(0, 20, 20, 50, 50, false, false), false).variant());
        assertEquals("cool_decline", AnswerBeat.refusal("leisure", true, stats(0, 20, 80, 50, 50, false, false), false).variant());
        assertEquals("invite_refuse", AnswerBeat.refusal("occupied", true, stats(0, 20, 80, 50, 50, false, false), false).event());
    }

    @Test void aPlainRefusalKeepsItsExistingEventAndEscalatesToAMediumFace() {
        assertEquals("afraid", AnswerBeat.refusal("fear", false, stats(0, 20, 50, 20, 50, false, false), false).event());
        assertEquals("busy", AnswerBeat.refusal("occupied", false, stats(0, 20, 50, 20, 50, false, false), false).event());
        assertEquals(FaceRules.Tier.SHORT, AnswerBeat.refusal("occupied", false, stats(0, 20, 50, 20, 50, false, false), false).tier());
        assertEquals(FaceRules.Tier.MEDIUM, AnswerBeat.refusal("occupied", false, stats(0, 20, 50, 20, 50, false, false), true).tier());
    }

    @Test void anAskInPanicStartlesAndNeverDefies() {
        var bold = AnswerBeat.refusal("panic", false, stats(0, 20, 50, 80, 50, false, false), false);
        assertEquals("flinch", bold.variant());
        assertEquals("afraid", bold.event());
        assertEquals("tremble_apology", AnswerBeat.refusal("panic", false, stats(.9, 20, 50, 20, 50, true, true), false).variant());
    }

    @Test void praiseIsPetPraisedWithAFaceAndClipByTheNumbers() {
        var relieved = AnswerBeat.praised(stats(.4, 50, 50, 50, 50, false, false));
        assertEquals("relieved", relieved.variant());
        assertEquals("teary_smile", relieved.face());
        assertEquals(YukkuriAction.BOW, relieved.clip());

        var proud = AnswerBeat.praised(stats(0, 50, 50, 80, 20, false, false));
        assertEquals("proud", proud.variant());
        assertEquals("smug", proud.face());
        assertEquals(YukkuriAction.PROUD, proud.clip());

        var aloof = AnswerBeat.praised(stats(0, 50, 80, 80, 20, false, false));
        assertEquals("aloof", aloof.variant(), "standoffish and self-controlled: pleased, but it will not own to it");
        assertEquals("pleased_aside", aloof.face());
        assertEquals("flushed_smile", AnswerBeat.praised(stats(0, 50, 80, 80, 20, false, false), .4f, false).face(), "praise upon praise gets the better of it");

        var glad = AnswerBeat.praised(stats(0, 50, 50, 80, 70, false, false));
        assertEquals("glad", glad.variant());
        assertEquals("happy", glad.face());
        assertEquals(YukkuriAction.JOY_HOP, glad.clip());

        var shy = AnswerBeat.praised(stats(0, 50, 50, 30, 30, false, false));
        assertEquals("shy", shy.variant());
        assertEquals("closed_smile", shy.face());
        assertEquals(YukkuriAction.SHY, shy.clip());
        assertEquals("pet_praised", shy.event());
    }

    @Test void shiftedCutStaysWithinIntervalIsMonotonicInPersonalityAndVariesByIndividual() {
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        for (long seed = 0; seed < 200; seed++) {
            double lowAux = AnswerBeat.shiftedCut(48, 60, seed, 104, -1.0);
            double midAux = AnswerBeat.shiftedCut(48, 60, seed, 104, 0.0);
            double highAux = AnswerBeat.shiftedCut(48, 60, seed, 104, 1.0);
            assertTrue(lowAux >= 48.0 && lowAux <= 60.0);
            assertTrue(midAux >= 48.0 && midAux <= 60.0);
            assertTrue(highAux >= 48.0 && highAux <= 60.0);
            assertTrue(lowAux <= midAux && midAux <= highAux);
            assertEquals(midAux, AnswerBeat.shiftedCut(48, 60, seed, 104, 0.0), 0.0);
            min = Math.min(min, midAux);
            max = Math.max(max, midAux);
        }
        assertTrue(max - min > 4.0, "individual seeds must spread across the band, got span " + (max - min));
    }

    @Test void praiseSplitsUseOverlappingRangesShiftedByPersonalityNotHardCuts() {
        // Below dread lo: never relieved; at/above dread hi: always relieved.
        for (long seed = 0; seed < 50; seed++) {
            assertNotEquals("relieved", AnswerBeat.praised(stats(0.09, 50, 10, 10, 30, 50, seed), 0f, false).variant());
            assertEquals("relieved", AnswerBeat.praised(stats(0.16, 50, 100, 100, 90, 50, seed), 0f, false).variant());
        }
        // Inside dread [0.10, 0.16] at center 0.13: timid/low-control is relieved while bold/high-control is not.
        boolean sawRelieved = false, sawCalm = false;
        for (long seed = 0; seed < 40; seed++) {
            if ("relieved".equals(AnswerBeat.praised(stats(0.13, 50, 10, 10, 30, 50, seed), 0f, false).variant())) sawRelieved = true;
            if (!"relieved".equals(AnswerBeat.praised(stats(0.13, 50, 95, 95, 30, 50, seed), 0f, false).variant())) sawCalm = true;
        }
        assertTrue(sawRelieved && sawCalm, "dread midpoint must split smoothly by boldness/selfControl + seed");

        // Inside attachment [44, 56] at center 50: friendly pet tips to glad while unfriendly stays shy.
        int friendlyGlad = 0, unfriendlyShy = 0;
        for (long seed = 0; seed < 40; seed++) {
            if ("glad".equals(AnswerBeat.praised(stats(0, 50, 50, 30, 50, 95, seed), 0f, false).variant())) friendlyGlad++;
            if ("shy".equals(AnswerBeat.praised(stats(0, 50, 50, 30, 50, 5, seed), 0f, false).variant())) unfriendlyShy++;
        }
        assertTrue(friendlyGlad > 25 && unfriendlyShy > 25, "friendliness must shift attachment band");
    }

    @Test void repeatedPraiseDeepensEachBranchUsingWarmFatigueAndRespectsMouthFull() {
        var mind = new Sweetness();
        float f1 = mind.careDamping(0, OWNER, "warm", 240).factor();
        mind.careDamping(60, OWNER, "warm", 240);
        mind.careDamping(120, OWNER, "warm", 240);
        var fourth = mind.careDamping(180, OWNER, "warm", 240);
        assertTrue(fourth.factor() < f1, "F7 warm damping must weaken repeated praise");
        assertTrue(fourth.fBefore() >= AnswerBeat.PRAISE_DEEP_HI, "4th quick praise crosses deepening range, got " + fourth.fBefore());

        var relieved1 = AnswerBeat.praised(stats(.35, 50, 50, 50, 50, 50, 1L), 0f, false);
        var relieved4 = AnswerBeat.praised(stats(.35, 50, 50, 50, 50, 50, 1L), fourth.fBefore(), false);
        assertEquals("relieved", relieved4.variant());
        assertEquals("teary_smile", relieved4.face());
        assertEquals(YukkuriAction.BOW, relieved4.clip());
        assertTrue(relieved4.clipTicks() > relieved1.clipTicks());

        var proud1 = AnswerBeat.praised(stats(0, 50, 50, 80, 20, 50, 1L), 0f, false);
        var proud4 = AnswerBeat.praised(stats(0, 50, 50, 80, 20, 50, 1L), fourth.fBefore(), false);
        assertEquals("smug", proud1.face());
        assertEquals("sparkle", proud4.face());
        assertEquals(YukkuriAction.PROUD, proud4.clip());

        var glad1 = AnswerBeat.praised(stats(0, 50, 50, 50, 75, 50, 1L), 0f, false);
        var glad4 = AnswerBeat.praised(stats(0, 50, 50, 50, 75, 50, 1L), fourth.fBefore(), false);
        assertEquals("happy", glad1.face());
        assertEquals("sparkle", glad4.face());
        assertEquals(YukkuriAction.JOY_HOP, glad4.clip());

        var shy1 = AnswerBeat.praised(stats(0, 50, 50, 30, 30, 50, 1L), 0f, false);
        var shy4 = AnswerBeat.praised(stats(0, 50, 50, 30, 30, 50, 1L), fourth.fBefore(), false);
        var shy4Mouth = AnswerBeat.praised(stats(0, 50, 50, 30, 30, 50, 1L), fourth.fBefore(), true);
        assertEquals("closed_smile", shy1.face());
        assertEquals("flushed_smile", shy4.face());
        assertEquals("closed_smile", shy4Mouth.face());
        assertEquals(YukkuriAction.SHY, shy4.clip());
    }

    @Test void trustingRubWarmsUpOverRepeatedRubsAndMeltsFlatWithHatVariantAndGuards() {
        var pet = stats(0, 60, 50, 50, 75, 70, 7L);
        var mind = new Sweetness();
        var d1 = mind.careDamping(0, OWNER, "warm", 210);
        var b1 = AnswerBeat.rub(pet, new AnswerBeat.RubContext(d1.fBefore(), false, true, false, false));
        assertEquals("trust_nuzzle", b1.branch());
        assertEquals(YukkuriAction.NUZZLE, b1.clip());
        assertEquals("flushed_smile", b1.face());
        assertFalse(b1.hasWarning());
        assertFalse(b1.melted());

        // Mouth-full rub falls back to closed_smile.
        assertEquals("closed_smile", AnswerBeat.rub(pet, new AnswerBeat.RubContext(d1.fBefore(), false, true, false, true)).face());

        var d2 = mind.careDamping(60, OWNER, "warm", 210);
        var d3 = mind.careDamping(120, OWNER, "warm", 210);
        assertTrue(d3.factor() < d2.factor() && d2.factor() < d1.factor(), "F7 damping weakens across rubs");
        var b3 = AnswerBeat.rub(pet, new AnswerBeat.RubContext(d3.fBefore(), false, true, false, false));
        assertEquals("trust_warm", b3.branch());
        assertTrue(b3.hasWarning());
        assertEquals(YukkuriAction.SHY, b3.warnClip());
        assertEquals(YukkuriAction.MEAL_CONTENT, b3.clip());
        assertEquals("flushed_smile", b3.face());
        assertTrue(b3.warmLift());
        assertFalse(b3.melted());

        var d4 = mind.careDamping(180, OWNER, "warm", 210);
        var d5 = mind.careDamping(240, OWNER, "warm", 210);
        var bMelt = AnswerBeat.rub(pet, new AnswerBeat.RubContext(d5.fBefore(), false, true, false, false));
        assertEquals("trust_melt", bMelt.branch());
        assertEquals(YukkuriAction.SUNBATHE, bMelt.clip());
        assertEquals("satisfied", bMelt.face());
        assertTrue(bMelt.melted());
        assertTrue(bMelt.warmLift());
        assertTrue(bMelt.clipTicks() > 0 && bMelt.clipTicks() <= 80, "melt clip must be bounded");

        var bHat = AnswerBeat.rub(pet, new AnswerBeat.RubContext(d5.fBefore(), false, true, true, false));
        assertEquals("trust_melt_hat", bHat.branch());
        assertEquals("smug", bHat.face());
        assertTrue(bHat.melted());

        // Melt guard: sleeping/weak/hurt/hungry/water/carried (canMelt=false) never enters melt.
        var bBlocked = AnswerBeat.rub(pet, new AnswerBeat.RubContext(d5.fBefore(), false, false, false, false));
        assertEquals("trust_warm", bBlocked.branch());
        assertFalse(bBlocked.melted());

        // After fatigue decays, a fresh rub returns to the first-rub nuzzle.
        var dCooled = mind.careDamping(240 + 6000, OWNER, "warm", 210);
        assertEquals("trust_nuzzle", AnswerBeat.rub(pet, new AnswerBeat.RubContext(dCooled.fBefore(), false, true, false, false)).branch());
        assertTrue(d4.fBefore() > d3.fBefore());
    }

    @Test void coldBoldPetSmilesPolitelyThenFrownsAndShyHmphsOnRepeats() {
        var coldBold = stats(0, 40, 50, 80, 20, 30, 11L);
        var mind = new Sweetness();
        var d1 = mind.careDamping(0, OWNER, "warm", 210);
        var b1 = AnswerBeat.rub(coldBold, new AnswerBeat.RubContext(d1.fBefore(), false, true, false, false));
        assertEquals("cold_polite", b1.branch());
        assertEquals(YukkuriAction.BOW, b1.clip());
        assertEquals("closed_smile", b1.face());
        assertFalse(b1.hasWarning());

        mind.careDamping(60, OWNER, "warm", 210);
        mind.careDamping(120, OWNER, "warm", 210);
        var d4 = mind.careDamping(180, OWNER, "warm", 210);
        var b4 = AnswerBeat.rub(coldBold, new AnswerBeat.RubContext(d4.fBefore(), false, true, false, false));
        assertEquals("cold_enough", b4.branch());
        assertTrue(b4.hasWarning());
        assertEquals("pursed", b4.warnFace());
        assertEquals(YukkuriAction.SHY, b4.clip());
        assertEquals("hmph", b4.face());
        assertEquals("rub_enough", b4.line());
        assertFalse(b4.grantsJoy());
        assertFalse(b4.melted());
    }

    @Test void rubAnswersRespondToSleepinessMoodObedienceAndLongAbsence() {
        var trusting = stats(0, 60, 50, 50, 75, 70, 7L);
        var drowsy = new AnswerBeat.Stats(0, 60, 50, 50, 75, 70, 7L, true, false);
        var sleepy = AnswerBeat.rub(drowsy, new AnswerBeat.RubContext(0f, false, true, false, false));
        assertEquals("sleepy_ease", sleepy.branch());
        assertEquals("sleepy", sleepy.face());
        assertEquals(YukkuriAction.SWAY, sleepy.clip());
        assertTrue(sleepy.welcome() > 0);
        assertFalse(sleepy.melted());

        // A sleepy trusting pet warmed by repeat strokes still smiles gently with eyes shut.
        var sleepyWarm = AnswerBeat.rub(drowsy, new AnswerBeat.RubContext(0.30f, false, true, false, false));
        assertEquals("sleepy_ease", sleepyWarm.branch());
        assertEquals("closed_smile", sleepyWarm.face());
        assertTrue(sleepyWarm.warmLift());

        // After a long absence, a trusting pet leans straight into the warm stroke instead of the plain first nuzzle.
        var reunion = AnswerBeat.rub(trusting, new AnswerBeat.RubContext(0f, false, true, false, false, 0f, true));
        assertEquals("trust_warm", reunion.branch());
        assertTrue(reunion.warmLift());

        // High unease monotonically shifts the borderline dread cutoff downward so stressed pets tip wary sooner.
        boolean sawTip = false;
        for (long seed = 0; seed < 40; seed++) {
            var borderline = stats(0.13, 50, 50, 50, 75, 60, seed);
            var calm = AnswerBeat.rub(borderline, new AnswerBeat.RubContext(0f, false, true, false, false, 0f, false));
            var stressed = AnswerBeat.rub(borderline, new AnswerBeat.RubContext(0f, false, true, false, false, 90f, false));
            assertFalse(calm.welcome() < 0 && stressed.welcome() > 0, "stress must never make a wary pet trusting");
            if (calm.welcome() > 0 && stressed.welcome() < 0) sawTip = true;
        }
        assertTrue(sawTip, "stress should tip at least one borderline-dread individual wary");

        // Higher obedience keeps a detached bold pet polite longer under repeated stroking; stress tips it sooner.
        boolean sawPoliteVsEnough = false;
        for (long seed = 0; seed < 40; seed++) {
            var obedientDetached = stats(0, 95, 50, 75, 20, 30, seed);
            var defiantDetached = stats(0, 5, 50, 75, 20, 30, seed);
            var polite = AnswerBeat.rub(obedientDetached, new AnswerBeat.RubContext(0.33f, false, true, false, false, 0f, false)).branch();
            var stressed = AnswerBeat.rub(defiantDetached, new AnswerBeat.RubContext(0.33f, false, true, false, false, 80f, false)).branch();
            assertFalse("cold_enough".equals(polite) && "cold_polite".equals(stressed), "obedience/calmness must not trigger cold_enough sooner");
            if ("cold_polite".equals(polite) && "cold_enough".equals(stressed)) sawPoliteVsEnough = true;
        }
        assertTrue(sawPoliteVsEnough, "obedient calm detached pet must stay polite longer than defiant stressed one");
        // Even a sleepy detached bold pet pushed past its patience still hmphs.
        var sleepyDetached = new AnswerBeat.Stats(0, 20, 50, 80, 20, 30, 11L, true, false);
        assertEquals("cold_enough", AnswerBeat.rub(sleepyDetached, new AnswerBeat.RubContext(0.45f, false, true, false, false)).branch());
    }

    @Test void fearfulAndExtremeFearPetFlinchesRelaxesSlowlyAndNeverMelts() {
        var fearful = stats(.28, 50, 50, 40, 80, 70, 19L);
        var bStand = AnswerBeat.rub(fearful, new AnswerBeat.RubContext(0f, false, true, false, false));
        assertEquals("fear_flinch", bStand.branch());
        assertTrue(bStand.hasWarning());
        assertEquals(YukkuriAction.STARTLE, bStand.warnClip());
        assertEquals("surprise", bStand.warnFace());
        assertEquals("teary_frown", bStand.face());
        assertEquals("gentle_owner_flinch", bStand.line());

        var bCrouch = AnswerBeat.rub(fearful, new AnswerBeat.RubContext(0f, true, true, false, false));
        assertEquals("fear_crouch_peek", bCrouch.branch());
        assertTrue(bCrouch.hasWarning());
        assertEquals("shy_peek", bCrouch.face());
        assertEquals("soothe_teary_smile", bCrouch.line());

        // Shifted warm band (0.26..0.36): still flinching at 0.20 (where trusting would already warm up), relaxes by 0.40, never melts.
        assertEquals("fear_crouch_peek", AnswerBeat.rub(fearful, new AnswerBeat.RubContext(0.20f, true, true, false, false)).branch());
        var bWarm = AnswerBeat.rub(fearful, new AnswerBeat.RubContext(0.40f, true, true, false, false));
        assertEquals("fear_warm", bWarm.branch());
        assertEquals(YukkuriAction.BOW, bWarm.clip());
        assertEquals("teary_smile", bWarm.face());
        assertFalse(bWarm.melted());
        assertFalse(AnswerBeat.rub(fearful, new AnswerBeat.RubContext(0.90f, true, true, false, false)).melted());

        var extreme = stats(.75, 50, 50, 30, 80, 50, 19L);
        var bExtreme1 = AnswerBeat.rub(extreme, new AnswerBeat.RubContext(0f, true, true, false, false));
        assertEquals("fear_extreme_stiff", bExtreme1.branch());
        assertEquals(YukkuriAction.TREMBLE, bExtreme1.clip());
        assertEquals("teary_frown", bExtreme1.face());
        assertEquals("afraid", bExtreme1.line());

        var bExtremeWarm = AnswerBeat.rub(extreme, new AnswerBeat.RubContext(0.45f, true, true, false, false));
        assertEquals("fear_extreme_ease", bExtremeWarm.branch());
        assertEquals(YukkuriAction.SHY, bExtremeWarm.clip());
        assertEquals("shy_peek", bExtremeWarm.face());
        assertFalse(bExtremeWarm.melted());
    }

    @Test void everyRubAndPraiseFaceAndLineExistsInAssetCatalogs() throws Exception {
        Set<String> faces = new HashSet<>();
        Set<String> events = new HashSet<>();
        List<AnswerBeat.Stats> subjects = List.of(
                stats(0, 50, 50, 50, 80, 80, 1L),
                stats(0, 50, 50, 80, 20, 20, 2L),
                stats(0, 50, 50, 30, 30, 50, 3L),
                stats(.25, 50, 50, 40, 60, 50, 4L),
                stats(.75, 50, 50, 20, 60, 50, 5L),
                new AnswerBeat.Stats(0, 50, 50, 50, 80, 80, 6L, true, false));
        float[] fatigues = {0f, 0.25f, 0.50f};
        for (var s : subjects) {
            for (float f : fatigues) {
                for (boolean mouth : new boolean[] {false, true}) {
                    var p = AnswerBeat.praised(s, f, mouth);
                    faces.add(p.face());
                    if (!p.event().isEmpty()) events.add(p.event());
                    if (!p.interim().isEmpty()) events.add(p.interim());
                    assertNotNull(p.clip());
                    assertTrue(p.clipTicks() > 0 && p.clipTicks() <= 80);
                    for (boolean crouch : new boolean[] {false, true}) {
                        for (boolean melt : new boolean[] {false, true}) {
                            for (boolean hat : new boolean[] {false, true}) {
                                var r = AnswerBeat.rub(s, new AnswerBeat.RubContext(f, crouch, melt, hat, mouth));
                                faces.add(r.face());
                                if (r.hasWarning()) {
                                    faces.add(r.warnFace());
                                    assertTrue(r.warnTicks() > 0 && r.warnTicks() < 30);
                                }
                                if (!r.line().isEmpty()) events.add(r.line());
                                assertNotNull(r.clip());
                                assertTrue(r.clipTicks() > 0 && r.clipTicks() <= 80);
                            }
                        }
                    }
                }
            }
        }

        try (var in = AnswerBeatTest.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/face_library.json")) {
            assertNotNull(in, "face_library.json missing");
            var models = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("models");
            for (var entry : models.entrySet()) {
                var selectable = new HashSet<String>();
                for (var el : entry.getValue().getAsJsonObject().getAsJsonArray("selectable")) selectable.add(el.getAsString());
                for (String face : faces) assertTrue(selectable.contains(face), "face " + face + " missing on " + entry.getKey());
            }
        }
        try (var in = AnswerBeatTest.class.getResourceAsStream("/assets/mcyukkuri/dialogue/catalog.json")) {
            assertNotNull(in, "catalog.json missing");
            var catalogEvents = new HashSet<String>();
            for (var el : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray()) {
                for (var ev : el.getAsJsonObject().getAsJsonArray("events")) catalogEvents.add(ev.getAsString());
            }
            for (String ev : events) assertTrue(catalogEvents.contains(ev), "dialogue event missing in catalog.json: " + ev);
        }
    }

    @Test void aRunIsClicksCloseTogether() {
        assertTrue(AnswerBeat.continuesRun(5));
        assertFalse(AnswerBeat.continuesRun(AnswerBeat.RUN_WINDOW + 1));
        assertFalse(AnswerBeat.continuesRun(Long.MAX_VALUE / 2));
    }

    /** Every answer to a stroke says how the body takes the hand itself, and the two never disagree. */
    @Test void everyRubBranchSaysHowItTakesTheHand() {
        for (double dread : new double[]{0, .2, .4, .8}) for (int attachment : new int[]{20, 42, 60, 90}) for (int boldness : new int[]{20, 80})
            for (float before : new float[]{0, .25f, .35f, .6f}) for (boolean crouch : new boolean[]{false, true}) for (boolean melt : new boolean[]{false, true}) {
                var beat = AnswerBeat.rub(new AnswerBeat.Stats(dread, 50, 50, boldness, attachment, 50, 7L, false, false),
                        new AnswerBeat.RubContext(before, crouch, melt, crouch, false));
                float welcome = beat.welcome();
                assertTrue(welcome >= -1 && welcome <= 1 && welcome != 0, beat.branch());
                if (beat.branch().startsWith("trust") || beat.branch().startsWith("mild")) assertTrue(welcome > 0, beat.branch());
                if (beat.hasWarning() && beat.warnFace().equals("surprise")) assertTrue(welcome < 0, beat.branch());
            }
    }
}
