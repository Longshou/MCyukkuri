package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.SpeciesTraits;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.life.HungryBeg;
import io.github.longshou.mcyukkuri.social.PersonMath.Answer;
import io.github.longshou.mcyukkuri.social.PersonMath.Attitude;
import io.github.longshou.mcyukkuri.social.PersonMath.Reading;
import io.github.longshou.mcyukkuri.status.StruckStance;
import java.util.EnumMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static io.github.longshou.mcyukkuri.social.PersonMath.*;
import static org.junit.jupiter.api.Assertions.*;

class PersonMathTest {
    private static Attitude judge(double wary, double quiet, double familiar, double bold, double care, double insolence,
                                  double begCourage, boolean harmed, boolean owned, boolean stray) {
        return attitude(new Reading(wary, quiet, familiar, bold, bold, care, 5, insolence, begCourage, harmed, owned, stray), null);
    }

    @Test void theSamePersonIsMetByWhatEachBodyIs() {
        assertEquals(Attitude.KEEP_OFF, judge(.85, 0, 0, .1, 0, 0, -1, false, false, false));
        assertEquals(Attitude.KEEP_OFF, judge(.72, 0, 0, .5, 0, 0, -1, false, false, false));
        assertEquals(Attitude.WARY, judge(.35, 0, 0, .85, 0, 0, -1, false, false, false));
        assertEquals(Attitude.EASY, judge(.1, 0, 1, .5, 0, 0, -1, false, false, false));
        assertEquals(Attitude.EASY, judge(.2, 0, 0, .5, 0, 0, -1, false, true, false));
        assertEquals(Attitude.GUARD, judge(.6, 0, 0, .7, .9, 0, -1, false, false, false));
        assertEquals(Attitude.KEEP_OFF, judge(.9, 0, 0, .1, .4, 0, -1, false, false, false));
        assertEquals(Attitude.INSOLENT, judge(.55, 0, 0, .9, 0, .9, -1, false, false, false));
        assertNotEquals(Attitude.INSOLENT, judge(.55, 0, 0, .9, 0, .9, -1, true, false, false));
        assertNotEquals(Attitude.INSOLENT, judge(.2, 0, 0, .9, 0, .9, -1, false, true, false));
    }

    @Test void aPersonWhoDoesNothingIsGrownUsedTo() {
        assertTrue(room(.85, 1) < room(.85, 0) / 2 + 1);
        assertTrue(alert(.85, 1, 3) < alert(.85, 0, 3));
        assertNotEquals(Attitude.KEEP_OFF, judge(.7, 1, 0, .7, 0, 0, -1, false, false, false));
        assertTrue(settling(.1) > settling(.9));
    }

    @Test void quietOnlyGrowsWhilePerceivedAwakeAndCoolsWhenAway() {
        int settle = settling(.5);
        long grown = advanceQuiet(0, 300, true, settle);
        assertEquals(300, grown);
        assertEquals(settle, advanceQuiet(settle - 10, 50, true, settle));
        assertTrue(advanceQuiet(grown, 120, false, settle) < grown);
        assertEquals(0, advanceQuiet(grown, 500, false, settle));
        assertEquals(grown, advanceQuiet(grown, 0, false, settle));
    }

    @Test void itFadesWithDistanceAndLeavesTheTrustedAlone() {
        assertEquals(0, room(.2, 0));
        assertTrue(alert(.8, 0, 2) > alert(.8, 0, 8));
        assertEquals(0, alert(.8, 0, 30));
        assertEquals(1, ease(0, .9));
        assertTrue(ease(.9, .8) < .4);
    }

    @Test void anAttitudeDoesNotFlicker() {
        Attitude held = null;
        int turns = 0;
        for (int i = 0; i < 40; i++) {
            var next = attitude(new Reading(.62 + (i % 2) * .02, 0, 0, .45, .45, 0, 5), held);
            if (held != null && next != held) turns++;
            held = next;
        }
        assertTrue(turns <= 1);
    }

    @Test void fearOfAPersonBlocksPlayUntilUsedToThemOrCalm() {
        assertTrue(afraid(Attitude.KEEP_OFF, .8, 0, .2));
        assertTrue(afraid(Attitude.WARY, .6, 0, 0));
        assertTrue(afraid(Attitude.WARY, .4, 0, .1));
        assertFalse(afraid(Attitude.WARY, .35, 0, 0));
        assertFalse(afraid(Attitude.WARY, .6, 1, 0));
        assertFalse(afraid(Attitude.EASY, .8, 0, 0));
        assertFalse(afraid(Attitude.GUARD, .7, 0, 0));
    }

    @Test void habituationEndsKnownHarmUntilStirredAgain() {
        int settle = settling(.5);
        assertTrue(activeHarm(true, 0));
        long partial = advanceQuiet(0, settle - 1, true, settle);
        assertTrue(activeHarm(true, (double) partial / settle));
        long full = advanceQuiet(partial, 1, true, settle);
        assertEquals(settle, full);
        assertFalse(activeHarm(true, (double) full / settle));
        assertFalse(activeHarm(false, 0));
        long cooled = advanceQuiet(full, 10, false, settle);
        assertTrue(activeHarm(true, (double) cooled / settle));
        assertTrue(activeHarm(true, 0));
    }

    @Test void stagesAdvanceStepwiseUnlessUrgentAndSettlingScalesByIdentity() {
        assertEquals(Stage.NOTICED, advanceStage(null, Attitude.KEEP_OFF, .5, false, 0));
        assertEquals(Attitude.WARY, stagedAttitude(Attitude.KEEP_OFF, Stage.NOTICED));
        assertEquals(Stage.NOTICED, advanceStage(Stage.NOTICED, Attitude.KEEP_OFF, .5, false, 4));
        assertEquals(Stage.LOOKED, advanceStage(Stage.NOTICED, Attitude.KEEP_OFF, .5, false, STAGE_BEAT));
        assertEquals(Attitude.WARY, stagedAttitude(Attitude.KEEP_OFF, Stage.LOOKED));
        assertEquals(Stage.WARY, advanceStage(Stage.LOOKED, Attitude.KEEP_OFF, .5, false, STAGE_BEAT));
        assertEquals(Attitude.WARY, stagedAttitude(Attitude.KEEP_OFF, Stage.WARY));
        assertEquals(Stage.DRAW_BACK, advanceStage(Stage.WARY, Attitude.KEEP_OFF, .5, false, STAGE_BEAT));
        assertEquals(Attitude.KEEP_OFF, stagedAttitude(Attitude.KEEP_OFF, Stage.DRAW_BACK));
        assertEquals(Stage.DRAW_BACK, advanceStage(Stage.NOTICED, Attitude.KEEP_OFF, .5, true, 0));

        assertTrue(settling(.5, Disposition.Group.WILD) > settling(.5, Disposition.Group.STRAY));
        assertTrue(settling(.5, Disposition.Group.STRAY) > settling(.5, Disposition.Group.OWNED));

        // Timid and shy share one avoiding response; no separate ingratiate/fawn branch remains.
        assertEquals(Attitude.KEEP_OFF, judge(.55, 0, 0, .15, 0, 0, -1, false, false, false));
        assertEquals(Answer.AVOID, answer(Attitude.KEEP_OFF, -1, false));
        assertEquals(Answer.BEG, answer(Attitude.WARY, .25, false));
        assertEquals(Answer.AVOID, answer(Attitude.KEEP_OFF, .25, true));
        assertEquals(Answer.INSULT, answer(Attitude.INSOLENT, -1, false));
        assertEquals(Answer.WATCH, answer(Attitude.WARY, -1, false));
        assertEquals(Answer.GREET, answer(Attitude.EASY, -1, false));

        assertTrue(harmRank("struck_me") > harmRank("struck_kin"));
        assertTrue(harmRank("struck_kin") > harmRank("struck_friend"));
        assertTrue(harmRank("struck_friend") > harmRank("struck_known"));
        assertTrue(harmRank("struck_known") > harmRank("struck_peer"));
        assertTrue(harmRank("struck_peer") > harmRank("stranger_near"));
    }

    @Test void continuousCurvesDifferWithoutStepJumps() {
        assertTrue(retreatPace(.9, .9) > retreatPace(.5, .5));
        assertTrue(cryChance(.9, .8) > cryChance(.4, .2));
        assertTrue(lookBackChance(.4, .9) > lookBackChance(.9, .2));
        assertTrue(startleBeat(.2) > startleBeat(.9));
        assertTrue(Double.isNaN(watchCloserStop(.5, .5, .7, false, false)));
        assertTrue(Double.isNaN(watchCloserStop(.95, .95, .3, true, false)));
        assertTrue(Double.isFinite(watchCloserStop(.92, .90, .48, false, false)));
    }

    @Test void drawnWildPopulationMostlyAvoidsAndBegsOnlyWhenStarving() {
        YukkuriVariant[] species = {
            YukkuriVariant.REIMU, YukkuriVariant.MARISA, YukkuriVariant.ALICE, YukkuriVariant.CHEN,
            YukkuriVariant.PATCHOULI, YukkuriVariant.MYON, YukkuriVariant.REMILIA, YukkuriVariant.FLANDRE
        };
        var fed = countPopulation(species, Disposition.Group.WILD, 90f, false, false, 0, 0, 0);
        var fedStill5m = countPopulation(species, Disposition.Group.WILD, 90f, false, false, 0, 0, 6000);
        var fedFood = countPopulation(species, Disposition.Group.WILD, 90f, true, false, 0, 0, 0);
        var hungry = countPopulation(species, Disposition.Group.WILD, 20f, false, false, 0, 0, 0);
        var starving = countPopulation(species, Disposition.Group.WILD, 10f, false, false, 0, 0, 0);
        var starvingFood = countPopulation(species, Disposition.Group.WILD, 10f, true, false, 0, 0, 0);
        var trusted = countPopulation(species, Disposition.Group.WILD, 90f, false, false, 20, 0, 0);
        var stray = countPopulation(species, Disposition.Group.STRAY, 90f, false, false, 0, 0, 0);
        var strayLonely = countPopulation(species, Disposition.Group.STRAY, 90f, false, false, 0, .5, 0);
        System.out.println("POP200 fed=" + fed + " still5m=" + fedStill5m + " fedFood=" + fedFood
                + " hungry20=" + hungry + " starving10=" + starving + " starving10Food=" + starvingFood
                + " trusted20=" + trusted + " stray=" + stray + " strayLonely=" + strayLonely);

        assertTrue(fed.getOrDefault(Answer.AVOID, 0) >= 160, "at least 4/5 of fed wild bodies avoid: " + fed);
        assertEquals(0, fed.getOrDefault(Answer.BEG, 0), "fed wild never begs");
        assertEquals(0, fedFood.getOrDefault(Answer.BEG, 0), "fed wild never begs even for held food");
        assertEquals(0, fed.getOrDefault(Answer.GREET, 0), "ordinary wild never greets");
        assertEquals(0, fedStill5m.getOrDefault(Answer.GREET, 0), "wild never greets merely because a person stood still 5 min: " + fedStill5m);
        assertTrue(fedStill5m.getOrDefault(Answer.AVOID, 0) < fed.getOrDefault(Answer.AVOID, 0),
                "habituation softens wild avoidance slowly over 5 min: " + fedStill5m);
        assertTrue(fed.getOrDefault(Answer.INSULT, 0) >= 1 && fed.getOrDefault(Answer.INSULT, 0) <= 25,
                "insolent wild is exceptional: " + fed);
        assertTrue(starving.getOrDefault(Answer.BEG, 0) >= 50, "starving bold enough beg: " + starving);
        assertTrue(starvingFood.getOrDefault(Answer.BEG, 0) > starving.getOrDefault(Answer.BEG, 0),
                "held food draws more starving bodies to beg");
        assertTrue(trusted.getOrDefault(Answer.GREET, 0) >= 180, "built trust changes wild for good: " + trusted);

        int strayWantsOrComes = stray.getOrDefault(Answer.GREET, 0)
                + stray.getOrDefault(Answer.HESITATE, 0)
                + stray.getOrDefault(Answer.WATCH, 0);
        assertTrue(strayWantsOrComes >= 140, "most strays come or want to: " + stray);
        assertTrue(strayLonely.getOrDefault(Answer.AVOID, 0) <= stray.getOrDefault(Answer.AVOID, 0),
                "loneliness pushes strays further toward contact: " + strayLonely);
    }

    @Test void wishAndGuardCompeteAcrossArchetypes() {
        var kindBold = new Temperament(75, 88, 85, 70, 60);
        var kindTimid = new Temperament(50, 88, 18, 78, 60);
        var coldTimid = new Temperament(50, 18, 18, 20, 50);
        assertEquals(Attitude.WARY, archetype(kindBold, Disposition.Group.WILD, 0, 0));
        assertEquals(Attitude.KEEP_OFF, archetype(kindTimid, Disposition.Group.WILD, 0, 0));
        assertEquals(Attitude.HESITATE, archetype(kindTimid, Disposition.Group.WILD, 0, .4), "kind & timid wild hesitates once the stranger stays calm");
        assertEquals(Attitude.KEEP_OFF, archetype(coldTimid, Disposition.Group.WILD, 0, 0));
        assertEquals(Attitude.EASY, archetype(kindBold, Disposition.Group.STRAY, .3, 0));
        assertEquals(Attitude.HESITATE, archetype(kindTimid, Disposition.Group.STRAY, .3, 0));
        assertEquals(Attitude.KEEP_OFF, archetype(coldTimid, Disposition.Group.STRAY, 0, 0));
        assertEquals(Answer.HESITATE, answer(Attitude.HESITATE, -1, false));
        assertEquals(Answer.AVOID, answer(Attitude.KEEP_OFF, -1, false));
        assertTrue(afraid(Attitude.HESITATE, .65, 0, 0));
        assertTrue(afraid(Attitude.HESITATE, .35, 0, .5));

        // 1. High/rushed wariness still drives a kind timid body to KEEP_OFF (wish never disables wariness).
        assertEquals(Attitude.KEEP_OFF, attitude(new Reading(1.0, 0, 0, .18, .50, 0, 5, 0, -1, false, false, false, .72), null));
        assertEquals(Attitude.KEEP_OFF, attitude(new Reading(.85, 0, 0, .18, .50, 0, 5, 0, -1, false, false, false, .79), null));
        assertEquals(Attitude.HESITATE, attitude(new Reading(.62, 0, 0, .18, .50, 0, 5, 0, -1, false, false, false, .80), null));

        // 2. Young beside a parent outweigh wish for contact (never HESITATE or EASY).
        var kindTimidParent = attitude(new Reading(.70, 0, 0, .18, .50, .86, 5, 0, -1, false, false, false, .80), null);
        assertTrue(kindTimidParent == Attitude.KEEP_OFF || kindTimidParent == Attitude.GUARD, "parent guards or retreats: " + kindTimidParent);
        assertEquals(Attitude.KEEP_OFF, attitude(new Reading(.73, 0, 0, .48, .48, .804, 5, 0, -1, false, false, false, .44), null));
        assertEquals(Attitude.GUARD, attitude(new Reading(.64, 0, 0, .64, .44, .748, 5, 0, -1, false, false, false, .41), null));

        // 5. Wild stranger after quiet=1 still watches/keeps off, never turns EASY.
        assertNotEquals(Attitude.EASY, attitude(new Reading(.75, 1.0, 0, .50, .50, 0, 5, 0, -1, false, false, false, .47), null));
    }

    private static Attitude archetype(Temperament t, Disposition.Group group, double loneliness, double quiet) {
        var in = new Disposition.Inputs(t, group, Disposition.SpeciesLean.NEUTRAL, 1.0, 0, 0, false, false,
                50, 0, 1.0, 0, 0, Disposition.Target.PERSON, false);
        var disp = Disposition.reckon(in);
        double wish = Disposition.contactWish(in, loneliness, 0, 0);
        return attitude(new Reading(disp.guard(), quiet, 0, t.boldness() / 100.0, t.curious(), 0, 5,
                disp.insolence(), -1, false, group == Disposition.Group.OWNED, group == Disposition.Group.STRAY, wish), null);
    }

    private static EnumMap<Answer, Integer> countPopulation(YukkuriVariant[] species, Disposition.Group group, float nutrition,
                                                            boolean holdingFood, boolean hasFoodNearby, int closeness, double loneliness,
                                                            long stillTicks) {
        var counts = new EnumMap<Answer, Integer>(Answer.class);
        for (int i = 0; i < 200; i++) {
            var variant = species[i % species.length];
            var id = new UUID(0x1227_0000_0000_0000L + i, 0xCAFE_0000L + i * 31L);
            var bp = YukkuriPersonality.BirthProfile.wild(id, variant, false, io.github.longshou.mcyukkuri.subspecies.SubspeciesLife.Kind.NORMAL);
            var t = new Temperament(bp.intelligence(), bp.friendliness(), bp.boldness(), bp.attachment(), bp.selfControl());
            var st = SpeciesTraits.of(variant);
            var lean = Disposition.SpeciesLean.of(st.provoke(), st.bullied(), st.affection(), st.might(), st.chore());
            double esteem = Math.clamp(48 + .28 * (bp.boldness() - 50) - .18 * (bp.friendliness() - 50), 32, 72);
            var in = new Disposition.Inputs(t, group, lean, 1.0, closeness, 0, false, false,
                    esteem, 0, 1.0, 0, 0, Disposition.Target.PERSON, false);
            var disp = Disposition.reckon(in);
            int settle = settling(bp.boldness() / 100.0, group);
            double quiet = stillTicks <= 0 ? 0 : (double) advanceQuiet(0, stillTicks, true, settle) / settle;
            double wish = Disposition.contactWish(in, loneliness, 0, 0);
            double beg = HungryBeg.weigh(nutrition, disp.guard() * (1 - .55 * quiet), bp.boldness(), holdingFood, hasFoodNearby, false);
            var reading = new Reading(disp.guard(), quiet, Temperament.ramp(closeness, 0, Disposition.settleCloseness(group)),
                    bp.boldness() / 100.0, t.curious(), 0, 5, disp.insolence(), beg, false,
                    group == Disposition.Group.OWNED, group == Disposition.Group.STRAY, wish);
            var ans = answer(attitude(reading, null), beg, false);
            counts.merge(ans, 1, Integer::sum);
        }
        return counts;
    }

    @Test void insolentBullyBreaksIntoPleaWhenStruck() {
        var marisa = new Temperament(45, 18, 90, 22, 18);
        var struckFirst = new StruckStance.Inputs(marisa, 8, 15, .9, 1, 10,
                io.github.longshou.mcyukkuri.status.Identity.WILD_FAMILY, false, 0, true, false, true, false, 0, 0, 0);
        assertEquals(StruckStance.PLEAD, StruckStance.decide(struckFirst));
        var struck = new StruckStance.Inputs(marisa, 20, 25, .9, 1, 10,
                io.github.longshou.mcyukkuri.status.Identity.WILD_FAMILY, false, 0, true, false, true, false, 0, 0, 0);
        assertEquals(StruckStance.PLEAD, StruckStance.decide(struck));
    }

    @Test void followingIsBeingWalkedAfterForAWhile() {
        assertTrue(trails(3, 1.5, 1.5));
        assertFalse(trails(3, 0, 4.3), "standing about while somebody comes up");
        assertFalse(trails(3, 1.5, 0), "walking off from somebody who stays");
        assertFalse(trails(9, 1.5, 1.5));
        assertEquals(200, followPatience(0));
        assertEquals(400, followPatience(1));
    }

    @Test void fewStrikeAPersonAndSoonLeaveOff() {
        assertFalse(PersonAttack.dares(55, false));
        assertTrue(PersonAttack.dares(88, false));
        assertTrue(PersonAttack.dares(30, true));
        assertEquals(1, PersonAttack.blows(70));
        assertEquals(2, PersonAttack.blows(92));
    }

    @Test void habituatedNeighborStopsTriggeringHomeIntruderAlarmUnlessHarmfulAndCoolsWhenAway() {
        assertTrue(homeIntruderAlarm(0.0, false));
        assertTrue(homeIntruderAlarm(0.59, false));
        assertFalse(homeIntruderAlarm(0.60, false));
        assertFalse(homeIntruderAlarm(1.0, false));
        assertTrue(homeIntruderAlarm(1.0, true));
        int settle = settling(.5);
        long t1 = advanceNeighborQuiet(0, -1, 100, 20, settle);
        assertEquals(20, t1);
        long t2 = advanceNeighborQuiet(200, 100, 120, 20, settle);
        assertEquals(220, t2);
        long cooled = advanceNeighborQuiet(200, 100, 260, 20, settle);
        assertTrue(cooled < 200, "long absence cools neighbor familiarity back toward zero");
        long reset = advanceNeighborQuiet(200, 100, 500, 20, settle);
        assertEquals(20, reset);
    }

    @Test void wardKeepTapersSmoothlyWithoutBoundaryCliff() {
        assertEquals(1.0, wardKeep(4.0, 8.0, 12.0), 1e-9);
        assertEquals(1.0, wardKeep(8.0, 8.0, 12.0), 1e-9);
        double justOutside = wardKeep(8.1, 8.0, 12.0);
        double mid = wardKeep(10.0, 8.0, 12.0);
        assertTrue(justOutside > 0.95 && justOutside < 1.0);
        assertEquals(0.5, mid, 1e-9);
        assertEquals(0.0, wardKeep(12.0, 8.0, 12.0), 1e-9);
        assertEquals(0.0, wardKeep(Double.POSITIVE_INFINITY, 8.0, 12.0), 1e-9);
    }
}
