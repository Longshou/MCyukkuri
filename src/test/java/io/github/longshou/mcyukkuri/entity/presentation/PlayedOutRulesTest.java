package io.github.longshou.mcyukkuri.entity.presentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Ask;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Gate;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules.Takeover;
import io.github.longshou.mcyukkuri.mind.MindMood;
import org.junit.jupiter.api.Test;

/** Pure weighing tests for wp-played-out-1229: preemption seams, admission, min hold across beats, settling, and addressing. */
class PlayedOutRulesTest {
    private static MindMood calm() {
        var m = new MindMood();
        m.restore(.2f, .3f, null);
        return m;
    }

    @Test void preemptionWeighsPhysicalUrgentAndOrdinary() {
        assertEquals(Takeover.IMMEDIATE, FaceRules.preempts(true, false, true, false, 20));
        assertEquals(Takeover.IMMEDIATE, FaceRules.preempts(false, false, false, false, 20));
        assertEquals(Takeover.IMMEDIATE, FaceRules.preempts(false, false, true, true, 20));
        assertEquals(Takeover.AT_SEAM, FaceRules.preempts(false, true, true, false, 20));
        assertEquals(Takeover.WAIT, FaceRules.preempts(false, false, true, false, 1));
        assertEquals(Takeover.WAIT, FaceRules.preempts(false, false, true, false, FaceRules.WAIT_FINISH_MAX));
        assertEquals(Takeover.IMMEDIATE, FaceRules.preempts(false, false, true, false, FaceRules.WAIT_FINISH_MAX + 1));
        assertEquals(Takeover.IMMEDIATE, FaceRules.preempts(false, false, true, false, 0));
    }

    @Test void seamReadyStopsAtClipBoundaryEndingOrCap() {
        assertTrue(FaceRules.seamReady(5, 40, 10, 0), "last 10 ticks");
        assertTrue(FaceRules.seamReady(15, 40, 30, FaceRules.SEAM_MAX_WAIT), "cap reached");
        assertTrue(FaceRules.seamReady(40, 40, 40, 0), "clip boundary");
        assertTrue(FaceRules.seamReady(42, 40, 38, 2), "within 2t of seam");
        assertFalse(FaceRules.seamReady(20, 40, 20, 5), "mid-clip before cap");
        assertFalse(FaceRules.seamReady(1, 10, 30, 1), "before min hold even if clip ticks small");
    }

    @Test void leaveFaceIsShortBridgeOrWorry() {
        assertEquals(FaceRules.BRIDGE, FaceRules.leaveFace("open_smile"));
        assertEquals(FaceRules.BRIDGE, FaceRules.leaveFace("neutral"));
        assertEquals("confused_small", FaceRules.leaveFace("teary"));
        assertEquals("confused_small", FaceRules.leaveFace("angry"));
        assertEquals("confused_small", FaceRules.leaveFace("afraid"));
    }

    @Test void rowThatCannotBeShownOrSpokenIsNotBegun() {
        assertTrue(FaceRules.canBeginRow(true, false, false, true, true, true, true, true, true, true, true), "forced");
        assertFalse(FaceRules.canBeginRow(false, false, false, true, false, false, false, false, false, false, false), "locked");
        assertFalse(FaceRules.canBeginRow(false, false, false, false, true, false, false, false, false, false, false), "sleeping");
        assertFalse(FaceRules.canBeginRow(false, false, false, false, false, true, false, false, false, false, false), "eating");
        assertTrue(FaceRules.canBeginRow(false, true, false, false, true, true, true, true, true, true, false), "urgent breaks through");
        assertFalse(FaceRules.canBeginRow(false, false, false, false, false, false, true, true, false, false, false), "mouth obstructed");
        assertFalse(FaceRules.canBeginRow(false, false, false, false, false, false, false, true, true, false, false), "mid-sentence");
        assertTrue(FaceRules.canBeginRow(false, false, true, false, false, false, false, true, true, false, false), "owner reply");
        assertFalse(FaceRules.canBeginRow(false, false, false, false, false, false, false, true, false, true, false), "queue blocked");
        assertFalse(FaceRules.canBeginRow(false, false, false, false, false, false, false, true, false, false, true), "muted");
        assertTrue(FaceRules.canBeginRow(false, false, false, false, false, false, true, false, true, true, true), "silent face row");
    }

    @Test void crossFamilyBeatWaitsForTenTickFloorAtAdmissionWhileGateKeepsAdmittedBeatsExact() {
        var gate = new Gate();
        var beat = new Ask(false, false, true, false, "");
        var bg = new Ask(false, false, false, false, "");
        var override = new Ask(true, true, false, false, "");
        var mood = calm();
        assertEquals("thinking", gate.show("thinking", bg, 100, mood).face());
        // Admission holds a cross-family non-urgent beat back until the 10t reading floor passes (never substituting a face behind its line).
        assertFalse(gate.beatFloorServed("closed_smile", 105));
        assertTrue(gate.beatFloorServed("closed_smile", 110));
        assertTrue(FaceRules.beatFloorServed(true, "thinking", "closed_smile", 5), "urgent beat cuts at once");
        assertTrue(FaceRules.beatFloorServed(false, "closed_smile", "satisfied", 5), "same-family beat steps smoothly");
        // Once admitted, Gate.show publishes the beat as authored without replacing its opening face.
        assertEquals("closed_smile", gate.show("closed_smile", beat, 110, mood).face());
        assertEquals("satisfied", gate.show("satisfied", beat, 115, mood).face());
        assertEquals("impact_teary", gate.show("impact_teary", override, 116, mood).face());
    }

    @Test void beatFloorMeasuresContinuousFamilyRunAcrossFastSameFamilyCycles() {
        var gate = new Gate();
        var timeline = new Ask(false, false, false, false, "moment:behavior_chew:200");
        var mood = calm();
        // An authored timeline (e.g. chewing <-> mouth_full every 4 ticks) bypasses T3 hold, yet keeps the same family clock.
        assertEquals("chewing", gate.show("chewing", timeline, 200, mood).face());
        assertFalse(gate.beatFloorServed("happy", 205), "family has only held 5 ticks");
        assertEquals("mouth_full", gate.show("mouth_full", timeline, 204, mood).face());
        assertEquals("chewing", gate.show("chewing", timeline, 208, mood).face());
        assertEquals("mouth_full", gate.show("mouth_full", timeline, 212, mood).face());
        assertTrue(gate.beatFloorServed("happy", 214), "same-family run has held 14 ticks");
        assertTrue(gate.beatFloorServed("closed_smile", 214), "same-family run has held 14 ticks");
        // Switching to a different family resets the 10-tick reading floor.
        assertEquals("teary", gate.show("teary", new Ask(true, true, false, false, ""), 215, mood).face());
        assertFalse(gate.beatFloorServed("closed_smile", 220), "new family has only held 5 ticks");
        assertTrue(gate.beatFloorServed("closed_smile", 225), "new family has held 10 ticks");
    }

    @Test void twoDifferingBackgroundSourcesSettleInsteadOfPingPonging() {
        var gate = new Gate();
        var bg = new Ask(false, false, false, false, "");
        var mood = calm();
        assertEquals("thinking", gate.show("thinking", bg, 100, mood).face());
        assertEquals("pursed", gate.show("pursed", bg, 120, mood).face());
        // Trying to flip straight back to thinking before SETTLE_TICKS (20t) settles on pursed.
        var bounced = gate.show("thinking", bg, 130, mood);
        assertEquals("pursed", bounced.face());
        assertEquals("hold", bounced.rule());
        assertEquals("thinking", gate.show("thinking", bg, 140, mood).face(), "allowed once settled");
    }

    @Test void addressingSkipsFlightHoldsSulkAndSidePress() {
        assertFalse(FaceRules.shouldFaceAddressee(true, false, false, false, true, false, true, false));
        assertFalse(FaceRules.shouldFaceAddressee(false, true, false, false, true, false, true, false));
        assertFalse(FaceRules.shouldFaceAddressee(false, false, true, false, true, false, true, false));
        assertFalse(FaceRules.shouldFaceAddressee(false, false, false, true, true, false, true, false));
        assertTrue(FaceRules.shouldFaceAddressee(false, false, false, false, true, true, false, false), "look holds while moving");
        assertFalse(FaceRules.shouldFaceAddressee(false, false, false, false, true, true, true, true), "no body turn while moving");
        assertFalse(FaceRules.shouldFaceAddressee(false, false, false, false, true, false, false, true), "no body turn while motor busy");
        assertTrue(FaceRules.shouldFaceAddressee(false, false, false, false, true, false, true, true), "free standing turns body");
    }

    @Test void calmEventBeatsReuseMilestoneDeferral() {
        for (String sem : new String[]{"joy.meet_kin", "sad.stray_snubbed", "joy.settlement_hello",
                "sad.nest_yield", "joy.pee_leak_joy", "joy.street_joy"}) {
            assertTrue(Moments.milestone(sem), sem + " should defer behind held faces/lines");
        }
        assertTrue(FaceRules.milestoneDisplaces(false, true, false, false), "event beat replaces idle decorative face");
        assertFalse(FaceRules.milestoneDisplaces(false, false, true, false), "waits behind sounding line");
        assertFalse(FaceRules.milestoneDisplaces(false, false, false, true), "waits behind bound beat");
    }
}
