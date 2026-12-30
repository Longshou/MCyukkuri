package io.github.longshou.mcyukkuri.dialogue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SpeechTimingTest {
    @Test void everyLineLeavesAGapThatGrowsWithItsLength() {
        var timing = new SpeechTiming();
        assertTrue(timing.admit(0, 100, 4, false));
        assertFalse(timing.admit(101, 40, 4, false), "next line right after the end waits");
        assertFalse(timing.admit(100 + 79, 40, 4, false));
        assertTrue(timing.admit(100 + 80, 40, 4, false), "gap = 30 + length / 2");
    }

    @Test void aFlooredPriorityDoesNotSkipTheGapOrCutALine() {
        var timing = new SpeechTiming();
        assertTrue(timing.admit(0, 127, 2, false));
        assertFalse(timing.admit(50, 40, 4, false), "a priority floor of 4 does not cut a line that is running");
        assertFalse(timing.admit(127 + 20, 40, 4, false), "nor enter the gap after it");
        assertTrue(timing.admit(127 + 94, 40, 4, false));
    }

    @Test void aPerformanceCueDoesNotTakeOverALineOfTheSamePriority() {
        var timing = new SpeechTiming();
        assertTrue(timing.admit(0, 100, 2, false));
        assertFalse(timing.admit(50, 40, 2, false));
    }

    @Test void synchronizedBreathsShareTheClipButNeverCutAnUrgentCry() {
        var timing = new SpeechTiming();
        for (int tick : new int[] {0, 30, 52, 70}) {
            assertTrue(SpeechMode.SYNCHRONIZED.canSpeak(timing, tick, 2, false));
            timing.begin(tick, 45, 2, false);
        }
        assertFalse(SpeechMode.NORMAL.canSpeak(timing, 100, 2, false));
        assertFalse(SpeechMode.DEFERRED.canSpeak(timing, 115, 2, false));
        assertTrue(SpeechMode.SYNCHRONIZED.canSpeak(timing, 115, 2, false));
        assertTrue(timing.admit(120, 45, 3, true));
        assertFalse(SpeechMode.SYNCHRONIZED.canSpeak(timing, 120, 2, false));
        assertFalse(SpeechMode.SYNCHRONIZED.canSpeak(timing, 164, 2, false));
        assertEquals(165, timing.end());
    }

    @Test void anUrgentLineOfAHigherPriorityBreaksIn() {
        var running = new SpeechTiming();
        assertTrue(running.admit(0, 100, 2, false));
        assertTrue(running.admit(50, 40, 3, true), "a wound cuts the line");
        var gap = new SpeechTiming();
        assertTrue(gap.admit(0, 100, 2, false));
        assertTrue(gap.admit(101, 40, 3, true), "and enters the gap");
        assertFalse(gap.admit(101 + 10, 40, 3, true), "an urgent line of the same priority does not cut an urgent one");
    }

    @Test void whatIsSaidAfterTheOwnCryFollowsAfterABreath() {
        var timing = new SpeechTiming();
        assertTrue(timing.admit(0, 46, 3, true));
        assertEquals(56, timing.nextStart(12, 2));
        assertFalse(timing.admit(55, 40, 2, false));
        assertEquals(46 + 53, timing.nextStart(12, 3), "a second cry keeps the whole gap");
        assertTrue(timing.admit(56, 40, 2, false));
        assertEquals(56 + 40 + 50, timing.nextStart(60, 2), "and so does the line after that one");
    }

    @Test void chatterKeepsItsLongerQuietAgainstOrdinaryLines() {
        var timing = new SpeechTiming();
        assertTrue(timing.admit(0, 100, 0, false));
        assertFalse(timing.admit(100 + 199, 40, 1, false));
        assertTrue(timing.admit(100 + 200, 40, 1, false));
        var cue = new SpeechTiming();
        assertTrue(cue.admit(0, 100, 0, false));
        assertFalse(cue.admit(100 + 30, 40, 2, false), "a cue waits out the line's own gap too");
        assertTrue(cue.admit(100 + 80, 40, 2, false), "and is not held by the chatter quiet");
    }

    @Test void aReplyToTheOwnerCutsARunningLineAfterItsDwellAndIgnoresTheGap() {
        var timing = new SpeechTiming();
        timing.begin(100, 84, 2, false);
        assertEquals(100 + 20, timing.ownerStart(105, 20), "a click inside the dwell waits for it instead of being dropped");
        assertEquals(130, timing.ownerStart(130, 20), "after the dwell the running line is cut");
        assertEquals(190, timing.ownerStart(190, 20), "inside the gap after the line the reply goes at once");
        var chatter = new SpeechTiming();
        chatter.begin(0, 10, 0, false);
        assertEquals(500, chatter.ownerStart(500, 30), "an idle speaker answers now, whatever quiet chatter left");
        var shortLine = new SpeechTiming();
        shortLine.begin(0, 12, 1, false);
        assertEquals(12, shortLine.ownerStart(4, 30), "a line shorter than the dwell is waited out only to its end");
    }

    @Test void aReplyToTheOwnerWaitsOutAnUrgentCry() {
        var timing = new SpeechTiming();
        timing.begin(0, 90, 3, false);
        assertEquals(90, timing.ownerStart(40, 15), "a rank 3 cry is not cut by a reply, which follows it at its end");
        assertEquals(90, timing.ownerStart(0, 15));
    }

    @Test void idleIsTheEndOfTheGap() {
        var timing = new SpeechTiming();
        timing.begin(0, 100, 2, false);
        assertFalse(timing.idle(100));
        assertFalse(timing.idle(179));
        assertTrue(timing.idle(180));
    }

    @Test void aDistinctUrgentCryEntersTheGapWithoutCuttingAnEqualOrHigherCry() {
        var timing = new SpeechTiming();
        assertTrue(timing.admit(0, 45, 3, true, "boat_rock_startle"));
        assertFalse(timing.admit(20, 45, 3, true, "self_rescue_hat_seek"), "an equal cry never cuts a running cry");
        assertEquals(45, timing.nextStart(20, 3, true, "self_rescue_hat_seek"), "it follows as soon as the running cry ends");
        assertTrue(timing.admit(45, 45, 3, true, "self_rescue_hat_seek"), "a new urgent event enters the post-line gap at once");

        var afterHigher = new SpeechTiming();
        assertTrue(afterHigher.admit(0, 69, 4, true, "braid_rescue_offer"));
        assertFalse(afterHigher.admit(50, 63, 3, true, "braid_rescue_grip"));
        assertEquals(69, afterHigher.nextStart(50, 3, true, "braid_rescue_grip"));
        assertTrue(afterHigher.admit(81, 63, 3, true, "braid_rescue_grip"), "a rank-3 rescue cry enters the gap after a finished rank-4 cry");

        var cutByHigher = new SpeechTiming();
        assertTrue(cutByHigher.admit(0, 67, 3, true, "self_rescue_hat_seek"));
        assertEquals(30, cutByHigher.nextStart(30, 4, true, "braid_rescue_offer"));
        assertTrue(cutByHigher.admit(30, 69, 4, true, "braid_rescue_offer"), "a higher urgent priority still breaks in immediately");
    }

    @Test void repeatingTheSameUrgentCryKeepsTheFullGap() {
        var timing = new SpeechTiming();
        assertTrue(timing.admit(0, 46, 3, true, "water_help"));
        assertFalse(timing.admit(55, 46, 3, true, "water_help"), "periodic repeat of the same cry does not spam inside the gap");
        assertEquals(46 + 53, timing.nextStart(55, 3, true, "water_help"));
        assertTrue(timing.admit(46 + 53, 46, 3, true, "water_help"));
    }

    @Test void aFreshRescueCallEntersTheGapWithoutCuttingARunningCall() {
        var timing = new SpeechTiming();
        assertTrue(timing.admit(0, 69, 4, true, "braid_rescue_offer", true));
        assertFalse(timing.admit(40, 69, 4, true, "braid_rescue_offer", true), "an equal-priority running call is not cut");
        assertEquals(69, timing.nextStart(40, 4, true, "braid_rescue_offer", true), "it follows immediately when the running call ends");
        assertFalse(timing.admit(75, 69, 4, true, "braid_rescue_offer", false), "without freshCall the post-line gap still blocks repeats");
        assertTrue(timing.canSpeak(75, 4, true, "braid_rescue_offer", true));
        assertTrue(timing.admit(75, 69, 4, true, "braid_rescue_offer", true), "a second rescue call enters the post-line gap at once");
    }

    @Test void startedAtMarksOnlyTheOpeningTickOfALine() {
        var timing = new SpeechTiming();
        assertFalse(timing.startedAt(0));
        timing.begin(10, 45, 3, false, "sole_burned");
        assertTrue(timing.startedAt(10));
        assertFalse(timing.startedAt(11));
        assertFalse(timing.distinct("sole_burned"));
        assertTrue(timing.distinct("wounded"));
        timing.interrupt();
        assertFalse(timing.startedAt(10));
    }

    @Test void openMattersSpeakOnceUnlessWorseOrCleared() {
        var timing = new SpeechTiming();
        assertTrue(timing.allowsMatter("cold", 1));
        assertTrue(timing.admitMatter("cold", 1));
        assertFalse(timing.allowsMatter("cold", 1), "same severity is suppressed");
        assertFalse(timing.admitMatter("cold", 1));
        timing.interrupt();
        assertTrue(timing.matterOpened("cold", 1), "interrupting a line does not resolve the matter");
        assertTrue(timing.allowsMatter("cold", 2), "worsening severity speaks again");
        assertTrue(timing.admitMatter("cold", 2));
        assertFalse(timing.allowsMatter("cold", 2));
        timing.clearMatter("cold");
        assertTrue(timing.allowsMatter("cold", 1), "resolved matter may reopen later");
        assertTrue(timing.admitMatter("human_retreat:p1", 1));
        assertTrue(timing.admitMatter("human_watch:p2", 1));
        timing.clearMatchingMatters(k -> k.startsWith("human_retreat:"));
        assertFalse(timing.matterOpened("human_retreat:p1", 1));
        assertTrue(timing.matterOpened("human_watch:p2", 1));
    }

    @Test void aShownMatterIsNotOpenedAgainButItsWaitingLineIsStillSaid() {
        var timing = new SpeechTiming();
        assertFalse(timing.matterOpened("cold", 1));
        timing.openMatter("cold", 1);
        assertTrue(timing.matterOpened("cold", 1), "a restarted act does not show the reaction again");
        assertTrue(timing.allowsMatter("cold", 1), "the line that waits for its turn is not refused");
        assertTrue(timing.admitMatter("cold", 1));
        assertFalse(timing.allowsMatter("cold", 1));
        timing.openMatter("cold", 1);
        assertFalse(timing.allowsMatter("cold", 1), "showing again never unsays the line");
    }

    @Test void aWorseOrEndedMatterOpensAgain() {
        var timing = new SpeechTiming();
        timing.openMatter("cold", 1);
        assertFalse(timing.matterOpened("cold", 2), "a worse degree is a new opening");
        timing.openMatter("cold", 2);
        assertTrue(timing.matterOpened("cold", 1), "a lesser degree is part of the same matter");
        timing.openMatter("cold", 1);
        assertTrue(timing.matterOpened("cold", 2), "a lesser showing does not lower it");
        timing.clearMatter("cold");
        assertFalse(timing.matterOpened("cold", 1));
    }

    @Test void openingsAreFoundByPrefixAndRank() {
        var timing = new SpeechTiming();
        timing.openMatter("human:p1:stranger_near", 2);
        assertFalse(timing.openedUnder("human:p1:", 3), "no retreat from this person yet");
        timing.openMatter("human:p1:came_running", 3);
        assertTrue(timing.openedUnder("human:p1:", 3));
        assertFalse(timing.openedUnder("human:p2:", 1));
    }

    @Test void humanMattersKeyByPersonAndReasonAndReSpeakAcrossPhases() {
        var timing = new SpeechTiming();
        var stranger = SpeechTiming.matterFor("fear.human_watch", "stranger", "p1", "stranger_near", "noticed", 1, 1);
        assertEquals("human:p1:stranger_near", stranger.key());
        assertEquals(1, stranger.severity());
        assertTrue(timing.admitMatter(stranger.key(), stranger.severity()));
        assertFalse(timing.allowsMatter("human:p1:stranger_near", 1), "same reason and phase suppressed");

        var running = SpeechTiming.matterFor("fear.human_retreat", "flee", "p1", "came_running", "draw_back", 1, 1);
        assertEquals("human:p1:came_running", running.key());
        assertEquals(3, running.severity());
        assertTrue(timing.allowsMatter(running.key(), running.severity()), "came_running is not silenced by stranger_near");
        assertTrue(timing.admitMatter(running.key(), running.severity()));

        var ended = SpeechTiming.matterFor("joy.mood_turn", "shaken_over", "p1", "came_running", "ended", 1, 1);
        assertEquals(4, ended.severity());
        assertTrue(timing.allowsMatter(ended.key(), ended.severity()), "new phase (ended) speaks again");
        assertTrue(timing.admitMatter(ended.key(), ended.severity()));
        assertFalse(timing.allowsMatter(ended.key(), ended.severity()));

        var otherPerson = SpeechTiming.matterFor("fear.human_watch", "stranger", "p2", "stranger_near", "noticed", 1, 1);
        assertTrue(timing.allowsMatter(otherPerson.key(), otherPerson.severity()), "different person is independent");

        timing.clearMatchingMatters(k -> k.startsWith("human:") && !k.startsWith("human:p2:"));
        assertFalse(timing.matterOpened("human:p1:stranger_near", 1));
        assertFalse(timing.matterOpened("human:p1:came_running", 1));
    }

    @Test void nonPerformanceEventsShareMatterGate() {
        var timing = new SpeechTiming();
        var taunt = SpeechTiming.matterFor("", "protect_taunt", "a1", "", "", 1, 1);
        assertEquals("protect:a1", taunt.key());
        assertTrue(timing.admitMatter(taunt.key(), taunt.severity()));
        assertFalse(timing.allowsMatter("protect:a1", 2));
        assertTrue(timing.allowsMatter("protect:a1", SpeechTiming.matterFor("", "kin_stand", "a1", "", "", 1, 1).severity()));

        var shaken = SpeechTiming.matterFor("", "shaken_after", null, "", "", 1, 1);
        assertTrue(timing.admitMatter(shaken.key(), shaken.severity()));
        assertFalse(timing.allowsMatter("shaken_after", 1));

        var lost = SpeechTiming.matterFor("", "lost_parent", null, "", "", 1, 1);
        assertTrue(timing.admitMatter(lost.key(), lost.severity()));
        assertFalse(timing.allowsMatter("lost_parent", 1));

        var spotted = SpeechTiming.matterFor("", "child_spotted", "c1", "", "", 1, 1);
        assertTrue(timing.admitMatter(spotted.key(), spotted.severity()));
        assertFalse(timing.allowsMatter(SpeechTiming.matterFor("", "child_sees_parent", "c1", "", "", 1, 1).key(), 1));

        var relief = SpeechTiming.matterFor("", "reunion_relief", "c1", "", "", 1, 1);
        var scold = SpeechTiming.matterFor("", "reunion_scold", "c1", "", "", 1, 1);
        assertTrue(timing.admitMatter(relief.key(), relief.severity()));
        assertFalse(timing.allowsMatter(relief.key(), relief.severity()));
        assertTrue(timing.allowsMatter(scold.key(), scold.severity()), "distinct reunion stage may speak once");

        // Non-cold / non-human / periodic warnings must not collide with unrelated matters.
        assertEquals(null, SpeechTiming.matterFor("anger.request_voice", "cold", "owner1", true, "", "", 2, 1));
        assertEquals(null, SpeechTiming.matterFor("fear.cower", "flee", "predator1", false, "", "", 1, 1));
        assertEquals(null, SpeechTiming.matterFor("anger.territory_warn", "puff", "p1", true, "", "", 1, 1));
        assertEquals(null, SpeechTiming.matterFor("sad.owner_abandoned", "lost_parent", null, false, "", "", 1, 1));
    }

    @Test void heldKinLinesUseChorusKeyWithoutLastingBlockSoLaterStepsAndSecondSqueezeSpeak() {
        var timing = new SpeechTiming();
        for (String ev : new String[] {"kin_lift_attack", "kin_held_creep", "kin_held_follow", "kin_held_scold",
                "kin_held_ram", "kin_plea_cry", "kin_charge", "kin_charge_more", "kin_held_weep"}) {
            assertEquals(null, SpeechTiming.matterFor("", ev, "p1", "", "", 1, 1), ev + " must not leave a lasting matter block");
            assertEquals("held_kin:p1", SpeechTiming.chorusKey(ev, "p1"), ev + " must still share the chorus key");
        }
        assertEquals("", SpeechTiming.chorusKey("idle_chatter", "p1"));
        assertTrue(timing.admit(0, 60, 3, true, "kin_charge"));
        assertTrue(timing.admit(1200, 60, 3, true, "kin_charge"), "second squeeze after a quiet minute is voiced");
        assertTrue(timing.admit(1320, 40, 2, false, "kin_held_scold"), "later step after a squeeze plea is voiced");
        assertTrue(timing.admit(1420, 60, 4, true, "kin_charge_more"), "stage 3 escalation after stage 2 is voiced");
    }

    @Test void spottingTheChildBreaksOffTearfulCallingAndOwnerLostIsDistinct() {
        assertTrue(NativeDialogue.breaksRunning("child_call_tears", "child_spotted"));
        assertFalse(NativeDialogue.breaksRunning("child_call_tears", "child_call_tears"));
        assertFalse(NativeDialogue.breaksRunning("wounded", "child_spotted"));

        var timing = new SpeechTiming();
        assertTrue(timing.admit(0, 120, 3, true, "child_call_tears", true));
        assertEquals("child_call_tears", timing.event());
        assertFalse(timing.admit(20, 45, 3, true, "child_spotted", true, false));
        assertTrue(NativeDialogue.breaksRunning(timing.event(), "child_spotted"));
        assertEquals(20, timing.nextStart(20, 3, true, "child_spotted", true, true));
        assertTrue(timing.admit(20, 45, 3, true, "child_spotted", true, true));
        assertEquals("child_spotted", timing.event());

        var ownerLost = SpeechTiming.matterFor("", "owner_lost", null, "", "", 1, 1);
        var lostParent = SpeechTiming.matterFor("", "lost_parent", null, "", "", 1, 1);
        assertEquals("owner_lost", ownerLost.key());
        assertEquals("lost_parent", lostParent.key());
        assertTrue(timing.admitMatter(lostParent.key(), lostParent.severity()));
        assertTrue(timing.allowsMatter(ownerLost.key(), ownerLost.severity()));
        assertEquals(NativeDialogue.priority("lost_parent"), NativeDialogue.priority("owner_lost"));
    }

    @Test void secondRoundHelpersAndSplitEventFamiliesStayConsistent() {
        // Morning rested wake uses awake_morning in MC morning (23000..23999, 0..5999) and awake otherwise.
        assertEquals("awake_morning", SpeechTiming.awakeEvent(0L));
        assertEquals("awake_morning", SpeechTiming.awakeEvent(5999L));
        assertEquals("awake_morning", SpeechTiming.awakeEvent(23000L));
        assertEquals("awake_morning", SpeechTiming.awakeEvent(24000L + 100L));
        assertEquals("awake", SpeechTiming.awakeEvent(6000L));
        assertEquals("awake", SpeechTiming.awakeEvent(13000L));
        assertEquals("awake", SpeechTiming.awakeEvent(22999L));

        assertTrue(NativeDialogue.isToiletDone("toilet_done"));
        assertTrue(NativeDialogue.isToiletDone("toilet_done_boat"));
        assertFalse(NativeDialogue.isToiletDone("toilet_accident"));

        assertTrue(NativeDialogue.isWaitFamily("wait_family"));
        assertTrue(NativeDialogue.isWaitFamily("wait_family_regroup"));
        assertTrue(NativeDialogue.isWaitFamily("wait_family_see_off"));
        assertTrue(NativeDialogue.isWaitFamily("wait_family_wait_child"));
        assertFalse(NativeDialogue.isWaitFamily("wait_turn_food"));

        assertTrue(NativeDialogue.isColdEvent("cold"));
        assertTrue(NativeDialogue.isColdEvent("cold_ask_warm"));
        assertFalse(NativeDialogue.isColdEvent("cold_stiff"));

        for (String ev : new String[]{"hungry", "hungry_child_mash", "hungry_stem", "hungry_stranded",
                "hungry_quarrel", "hungry_pet_refuse", "hungry_empty_nest", "hungry_pet_cmd_cancel"}) {
            assertTrue(NativeDialogue.isHungryEvent(ev), ev);
            var m = SpeechTiming.matterFor("", ev, null, "", "", 1, 2);
            assertTrue(m != null, ev);
            assertEquals("hungry", m.key(), ev);
            assertEquals(2, m.severity(), ev);
        }
        assertEquals("hungry", SpeechTiming.matterFor("sad.infant_starvation", "hungry_stranded", null, "", "", 1, 3).key());
        assertEquals("hungry", SpeechTiming.matterFor("sad.child_hungry", "hungry_child_mash", null, "", "", 1, 1).key());
        assertEquals("hungry", SpeechTiming.matterFor("sad.house_hungry", "hungry_empty_nest", null, "", "", 1, 1).key());
        assertEquals("hungry", SpeechTiming.matterFor("sad.quarrel_child_hungry", "hungry_quarrel", null, "", "", 1, 1).key());
        assertEquals(null, SpeechTiming.matterFor("anger.request_voice", "cold_ask_warm", "owner1", true, "", "", 2, 1));
        assertEquals("cold", SpeechTiming.matterFor("", "cold_ask_warm", null, "", "", 2, 1).key());
        assertEquals("lost_parent", SpeechTiming.matterFor("", "lost_parent_moved_on", null, "", "", 1, 1).key());
        assertEquals("protect:p1", SpeechTiming.matterFor("", "protect_taunt_predator", "p1", "", "", 1, 1).key());
        assertEquals("protect:p1", SpeechTiming.matterFor("", "protect_taunt_peer", "p1", "", "", 1, 1).key());

        assertTrue(NativeDialogue.everyday("hello_shop"));
        assertTrue(NativeDialogue.everyday("hello_newborn"));
        assertTrue(NativeDialogue.everyday("peer_badge_greet"));
        assertEquals(NativeDialogue.priority("afraid"), NativeDialogue.priority("afraid_flood"));
        assertEquals(NativeDialogue.priority("wounded"), NativeDialogue.priority("wounded_coat_crush"));
        assertEquals(NativeDialogue.priority("sleep"), NativeDialogue.priority("sleep_carrier"));
        assertEquals(NativeDialogue.priority("awake"), NativeDialogue.priority("awake_morning"));
        assertEquals(NativeDialogue.priority("give_up_search"), NativeDialogue.priority("give_up_search_abandon"));
        assertEquals(NativeDialogue.priority("protect_taunt"), NativeDialogue.priority("protect_taunt_predator"));
        assertEquals(NativeDialogue.priority("kin_lift_tense"), NativeDialogue.priority("kin_lift_tense_down"));
        assertEquals(NativeDialogue.priority("kin_comfort_come"), NativeDialogue.priority("kin_comfort_come_cowed"));
        assertEquals(NativeDialogue.priority("call_aboard"), NativeDialogue.priority("care_ashore"));
    }
}
