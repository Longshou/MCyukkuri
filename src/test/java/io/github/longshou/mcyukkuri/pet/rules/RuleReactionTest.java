package io.github.longshou.mcyukkuri.pet.rules;

import static io.github.longshou.mcyukkuri.pet.rules.RuleReaction.bystander;
import static io.github.longshou.mcyukkuri.pet.rules.RuleReaction.choose;
import static io.github.longshou.mcyukkuri.pet.rules.RuleReaction.hold;
import static io.github.longshou.mcyukkuri.pet.rules.RuleReaction.witness;
import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.social.Temperament;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RuleReactionTest {
    // intelligence, friendliness, boldness, attachment, selfControl
    private static final Temperament BOLD = new Temperament(55, 70, 90, 40, 40);
    private static final Temperament TIMID = new Temperament(40, 70, 10, 40, 70);
    private static final Temperament SHARP_CLINGING = new Temperament(85, 70, 30, 85, 60);
    private static final String GLAD = "permit_glad";
    /** Blank or uncanny faces banned from the redesigned house-rule performances. */
    private static final Set<String> BANNED_FACES = Set.of("look_down", "pursed", "endure");

    private static List<String> names(List<RuleReaction.Beat> beats) { return beats.stream().map(RuleReaction.Beat::name).toList(); }

    @Test void loosenedBoldPressingJumpsForJoyGlancesAtPartnerThenBowsInThanks() {
        var beats = choose(true, .9, 17, 0, BOLD, GLAD);
        assertEquals(List.of("loosen_joy", "loosen_thanks"), names(beats));
        assertEquals(YukkuriAction.JOY_JUMP, beats.get(0).action());
        assertEquals("happy", beats.get(0).face());
        assertEquals(GLAD, beats.get(0).event());
        assertTrue(beats.get(0).toward());
        assertEquals("rule_grateful", beats.get(1).event());
        assertEquals("open_smile", beats.get(1).face());
        assertEquals(YukkuriAction.BOW, beats.get(1).action());
    }

    @Test void loosenedTimidOrMidDriveBlushesAndFearfulAddsRelievedBow() {
        var pressing = choose(true, .7, 92, 0, TIMID, GLAD);
        assertEquals(List.of("loosen_shy"), names(pressing));
        assertEquals("flushed_smile", pressing.get(0).face());
        assertEquals("shy_peek", choose(true, .45, 17, 0, BOLD, GLAD).get(0).face());
        var fearful = choose(true, .7, 92, 40, TIMID, GLAD);
        assertEquals(List.of("loosen_shy", "loosen_thanks"), names(fearful));
        assertEquals("teary_smile", fearful.get(1).face());
    }

    @Test void loosenedWithNoUrgeUsesCalmRuleLoosenLine() {
        var beats = choose(true, .05, 17, 0, BOLD, GLAD);
        assertEquals(List.of("loosen_nod"), names(beats));
        assertEquals("rule_loosen", beats.get(0).event());
        assertFalse(beats.get(0).toward());
    }

    @Test void tightenedPressingDisobedientPuffsProtestsThenYieldsAshamed() {
        var beats = choose(false, .9, 17, 0, BOLD, GLAD);
        assertEquals(List.of("tighten_puff", "tighten_yield"), names(beats));
        assertEquals(YukkuriAction.SULK, beats.get(0).action(), "a sulk at its owner's rule is no puff (M1)");
        assertEquals("cheek_puff", beats.get(0).face());
        assertEquals("rule_sulk", beats.get(0).event());
        assertEquals(YukkuriAction.DROOP, beats.get(1).action());
        assertEquals("ashamed", beats.get(1).face());
        assertEquals("rule_yield", beats.get(1).event());
    }

    @Test void tightenedObedientWithUrgeDroopsSadlyWithDedicatedLine() {
        var beat = choose(false, .7, 92, 0, TIMID, GLAD).get(0);
        assertEquals("tighten_droop", beat.name());
        assertEquals(YukkuriAction.DROOP, beat.action());
        assertEquals("down_angry", beat.face(), "a rule is no loss: no tears (E1)");
        assertEquals("rule_tighten_sad", beat.event());
    }

    @Test void tightenedFearOfTheOwnerCowersWhateverTheUrge() {
        assertEquals(YukkuriAction.THUNDER_COWER, choose(false, .9, 17, 30, BOLD, GLAD).get(0).action());
        assertEquals(YukkuriAction.THUNDER_COWER, choose(false, 0, 92, 60, TIMID, GLAD).get(0).action());
        assertNotEquals(YukkuriAction.THUNDER_COWER, choose(false, .9, 17, 29, BOLD, GLAD).get(0).action());
        assertEquals("rule_cower", choose(false, 0, 92, 60, TIMID, GLAD).get(0).event());
    }

    @Test void tightenedSharpAttachedAcceptsAshamed() {
        var beat = choose(false, .6, 75, 0, SHARP_CLINGING, GLAD).get(0);
        assertEquals("tighten_accept", beat.name());
        assertEquals(YukkuriAction.BOW, beat.action());
        assertEquals("ashamed", beat.face());
        assertEquals("rule_tighten", beat.event());
    }

    @Test void witnessPetsReactToHousemateChangesWithoutIndifferentSpam() {
        var enviousBold = witness(true, true, .8, 30, 0, BOLD);
        assertEquals(List.of("witness_envy"), names(enviousBold));
        assertEquals("envy", enviousBold.get(0).face());
        assertEquals(YukkuriAction.SULK, enviousBold.get(0).action());
        assertEquals("rule_witness_envy", enviousBold.get(0).event());

        var enviousTimid = witness(true, true, .8, 80, 0, TIMID);
        assertEquals(List.of("witness_envy"), names(enviousTimid));
        assertEquals("hmph", enviousTimid.get(0).face(), "envy does not cry (E1)");

        assertTrue(witness(true, false, .8, 30, 0, BOLD).isEmpty());
        assertTrue(witness(true, true, .1, 30, 0, BOLD).isEmpty());

        // Another's tightened rule is no loss of its own (G3, P1): at most uneasy, never the housemate's own fright or tremble.
        var wary = witness(false, true, .2, 80, 35, TIMID);
        assertEquals(List.of("witness_wary"), names(wary));
        assertEquals("confused_small", wary.get(0).face());
        assertEquals(YukkuriAction.SHY, wary.get(0).action());
        assertEquals(List.of("witness_wary"), names(witness(false, true, .8, 80, 0, TIMID)), "a timid one with a stake is uneasy");
        assertTrue(witness(false, false, .8, 80, 0, TIMID).isEmpty(), "a timid one with no stake and no fear only glances");
        assertTrue(witness(false, true, .8, 30, 0, BOLD).isEmpty(), "a bold, detached one with a stake shrugs it off");

        var sympathy = witness(false, true, .8, 30, 0, SHARP_CLINGING);
        assertEquals(List.of("witness_sympathy"), names(sympathy));
        assertEquals("confused_small", sympathy.get(0).face());
        assertTrue(sympathy.get(0).toward());
    }

    @Test void everyRuleBeatWitnessBeatAndHoldBeatUsesExpressiveFacesAndValidLength() {
        for (boolean loosened : new boolean[] {true, false})
            for (double urge : new double[] {0, .3, .5, .9})
                for (int obedience : new int[] {10, 40, 60, 90})
                    for (int fear : new int[] {0, 29, 30, 80})
                        for (var temper : new Temperament[] {BOLD, TIMID, SHARP_CLINGING}) {
                            var beats = choose(loosened, urge, obedience, fear, temper, GLAD);
                            assertFalse(beats.isEmpty());
                            for (var beat : beats) {
                                assertFalse(beat.event().isEmpty(), beat.name());
                                assertFalse(BANNED_FACES.contains(beat.face()), beat.name() + ":" + beat.face());
                                assertTrue(beat.ticks() >= 50, beat.name());
                            }
                            for (boolean hasRule : new boolean[] {true, false}) {
                                for (var w : witness(loosened, hasRule, urge, obedience, fear, temper)) {
                                    assertFalse(w.event().isEmpty(), w.name());
                                    assertFalse(BANNED_FACES.contains(w.face()), w.name() + ":" + w.face());
                                    assertTrue(w.ticks() >= 50, w.name());
                                }
                            }
                        }
        for (var rule : HouseRule.values())
            for (double pressure : new double[] {.1, .5, .85})
                for (int obedience : new int[] {20, 75})
                    for (int fear : new int[] {0, 35})
                        for (var temper : new Temperament[] {BOLD, TIMID, SHARP_CLINGING}) {
                            var beat = hold(rule, pressure, obedience, fear, temper);
                            assertFalse(beat.event().isEmpty(), beat.name());
                            assertFalse(BANNED_FACES.contains(beat.face()), beat.name() + ":" + beat.face());
                            assertTrue(beat.ticks() >= 45, beat.name());
                        }
    }

    @Test void bystanderBeatsSplitByStatsAndNeverUseBannedFaces() {
        var boldCaught = bystander(false, false, 30, 0, BOLD);
        assertEquals("bystander_gulp", boldCaught.name());
        assertEquals(YukkuriAction.NERVOUS, boldCaught.action());
        assertEquals("surprise", boldCaught.face());
        assertEquals("rule_bystander_gulp", boldCaught.event());
        assertTrue(boldCaught.toward());

        var timidBlow = bystander(true, true, 70, 30, TIMID);
        assertEquals("bystander_cower", timidBlow.name());
        assertEquals(YukkuriAction.THUNDER_COWER, timidBlow.action());
        assertEquals("horrified", timidBlow.face());
        assertEquals("rule_bystander_fear", timidBlow.event());

        var steadyAttached = new Temperament(60, 70, 55, 80, 60);
        var attachedPunished = bystander(true, false, 75, 0, steadyAttached);
        assertEquals("bystander_vow", attachedPunished.name());
        assertEquals("ashamed", attachedPunished.face(), "below the punished housemate's own tears (P1)");
        assertEquals("rule_bystander_good", attachedPunished.event());

        var wary = bystander(false, false, 40, 0, new Temperament(50, 50, 45, 40, 50));
        assertEquals("bystander_wary", wary.name());
        assertEquals("confused_small", wary.face());
        assertEquals("rule_bystander_good", wary.event());

        for (boolean punished : new boolean[] {false, true})
            for (boolean blow : new boolean[] {false, true})
                for (int obedience : new int[] {15, 45, 75})
                    for (int fear : new int[] {0, 25, 40})
                        for (var temper : new Temperament[] {BOLD, TIMID, SHARP_CLINGING}) {
                            var beat = bystander(punished, blow, obedience, fear, temper);
                            assertFalse(beat.event().isEmpty(), beat.name());
                            assertFalse(BANNED_FACES.contains(beat.face()), beat.name() + ":" + beat.face());
                            assertTrue(beat.ticks() >= 55, beat.name());
                            assertTrue(beat.toward(), beat.name());
                        }
    }

    @Test void twoPetsWithDifferentNumbersAnswerDifferentlyAndDeterministically() {
        assertNotEquals(names(choose(true, .9, 17, 0, BOLD, GLAD)), names(choose(true, .7, 92, 0, TIMID, GLAD)));
        assertNotEquals(names(choose(false, .9, 17, 0, BOLD, GLAD)), names(choose(false, .7, 92, 0, TIMID, GLAD)));
        assertEquals(choose(false, .9, 17, 0, BOLD, GLAD), choose(false, .9, 17, 0, BOLD, GLAD));
    }
}
