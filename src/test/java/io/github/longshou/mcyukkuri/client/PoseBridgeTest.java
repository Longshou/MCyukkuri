package io.github.longshou.mcyukkuri.client;

import static io.github.longshou.mcyukkuri.client.PoseBridge.Mode.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.pose.ClipBlend;
import io.github.longshou.mcyukkuri.pose.Rig;
import io.github.longshou.mcyukkuri.pose.Skin;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class PoseBridgeTest {
    private final float[][] rig = {new float[9]};
    private final ClipBlend fit = new ClipBlend(new Rig.Bone[]{new Rig.Bone("root", -1, 0, 0, 0)},
            new Skin.Binding[0], new JsonArray());
    private final PoseBridge.State state = new PoseBridge.State(null, rig);

    private void draw(String clip, boolean loop, double now, float position) {
        rig[0][0] = position;
        state.sample(BLEND, clip, loop, 0, 1, 1, now, 0, fit, false);
    }

    private void window(String from, boolean fromLoop, String to, boolean toLoop, int ticks) {
        draw(from, fromLoop, 0, 0);
        assertEquals(1, state.weight);
        draw(to, toLoop, 20.25, 8);
        assertEquals(0, rig[0][0]);
        draw(to, toLoop, 20.25 + ticks * .25, 8);
        assertEquals(.15625f, state.weight);
        assertEquals(1.25f, rig[0][0]);
        draw(to, toLoop, 20.25 + ticks, 8);
        assertEquals(1, state.weight);
        assertEquals(8, rig[0][0]);
    }

    @Test void reactionStartsInThreeTicks() { window("idle", true, "bow", false, 3); }
    @Test void twoLoopsSettleInSixTicks() { window("idle", true, "waddle", true, 6); }
    @Test void actionReleasesToLoopInEightTicks() { window("bow", false, "idle", true, 8); }

    @Test void authoritativeContactCapsRemainingTimeAtTheDrawnTempo() {
        draw("idle", true, 0, 0);
        // boat_paddle first touches at clip tick 4. Joined at tick 2 at double tempo, it has one game tick left.
        state.sample(BLEND, "boat_paddle", true, 2, 2, 1, 10, 0, fit, false);
        state.sample(BLEND, "boat_paddle", true, 3, 2, 1, 10.5, 0, fit, false);
        assertEquals(.5f, state.weight);
        state.sample(BLEND, "boat_paddle", true, 4, 2, 1, 11, 0, fit, false);
        assertEquals(1, state.weight);
        state.sample(BLEND, "mouth_bite_hold", true, 0, 1, 1, 12, 0, fit, false);
        assertEquals(1, state.weight);
    }

    @Test void interruptedBridgeStartsFromTheLastBlendedClipLayer() {
        draw("idle", true, 0, 0);
        rig[0][3] = 170;
        state.sample(BLEND, "idle", true, 0, 1, 1, 0, 1, fit, false);
        for (double now : new double[]{1, 4, 4}) {
            rig[0][3] = -170;
            state.sample(BLEND, "waddle", true, 0, 1, 1, now, 0, fit, false);
        }
        assertEquals(180, rig[0][3]);
        assertEquals(.5f, state.puff);
        rig[0][3] = 10; // An overlay writes this after recording.
        state.sample(BLEND, "bow", false, 0, 1, 1, 5, 1, fit, false);
        assertEquals("waddle", state.fromClip);
        assertEquals(180, rig[0][3]);
        assertEquals(.5f, state.puff);
    }

    @Test void mirroredPressIsAlreadyInContactOnTheFirstDraw() {
        for (String side : new String[]{"snuggle_left", "snuggle_right"}) {
            draw("greet", false, 0, 1);
            rig[0][0] = 4;
            state.sample(BLEND, side, true, 2.68f, 1, 1, 1, 0, fit, false);
            assertEquals(1, state.weight);
            assertEquals(4, rig[0][0]);
            draw("idle", true, 2, 9);
            assertEquals(0, state.weight);
            assertEquals(4, rig[0][0]);
        }
    }

    @Test void mirroredPressHandsBackToTheLiveRub() {
        for (String side : new String[]{"snuggle_left", "snuggle_right"}) {
            draw(side, true, 0, 4);
            draw("nuzzle", true, 4, 9);
            assertEquals(1, state.weight);
            assertEquals(9, rig[0][0]);
        }
    }

    @Test void constrainedPoseCutsABridgeAndRemainsTheReleaseSource() {
        draw("idle", true, 0, 2);
        draw("waddle", true, 1, 8);
        rig[0][0] = 5;
        state.sample(RECORD, "waddle", true, 1, 1, 1, 2, 0, fit, false);
        assertEquals(1, state.weight);
        draw("bow", false, 3, 9);
        assertEquals(5, rig[0][0]);
    }

    @Test void aFittedChainCannotResumeAnOldPositionIfThePeerDrawsLater() {
        var parts = JsonParser.parseString("""
                [{"name":"hat_brim","start":0,"count":1}]""").getAsJsonArray();
        var hat = new ClipBlend(new Rig.Bone[]{new Rig.Bone("root", -1, 0, 0, 0)},
                new Skin.Binding[]{new Skin.Binding(0, 0, 0)}, parts);
        draw("run", true, 0, 4);
        rig[0][0] = 1;
        state.sample(BLEND, "waddle", true, 0, 1, 1, 1, 0, hat, false);
        assertEquals(4, rig[0][0]);
        state.takeContactFrame(hat);
        assertEquals(1, state.weight);
        assertEquals(1, rig[0][0]);
        state.sample(BLEND, "waddle", true, 1, 1, 1, 2, 0, hat, false);
        assertEquals(1, rig[0][0]);
        state.sample(BLEND, "idle", true, 0, 1, 1, 5, 0, hat, false);
        rig[0][0] = 5;
        state.sample(BLEND, "idle", true, 1, 1, 1, 8, 0, hat, false);
        assertEquals(3, rig[0][0]);
    }

    @Test void lateJoinsCutAndAClockRestartDoesNotCreateAChange() {
        draw("idle", true, 0, 0);
        state.sample(BLEND, "waddle", true, 3, 1, 1, 2, 0, fit, false);
        assertEquals(0, state.weight);
        state.sample(BLEND, "bow", false, 3.01f, 1, 1, 3, 0, fit, false);
        assertEquals(1, state.weight);
        state.sample(BLEND, "bow", false, 0, 1, 1, 4, 0, fit, false);
        assertEquals(1, state.weight);
        assertEquals("waddle", state.fromClip);
    }

    @Test void previewConstraintsAndRealInterruptionsOwnTheirFirstFrame() {
        assertEquals(OFF, PoseBridge.mode(true, true, 1, 0, "IDLE", Behaviors.IDLE));
        assertEquals(BLEND, PoseBridge.mode(false, false, 0, 0, "IDLE", Behaviors.IDLE));
        assertEquals(RECORD, PoseBridge.mode(false, true, 0, 0, "IDLE", Behaviors.IDLE));
        assertEquals(RECORD, PoseBridge.mode(false, false, 1, 0, "IDLE", Behaviors.IDLE));
        assertEquals(RECORD, PoseBridge.mode(false, false, 0, 1, "IDLE", Behaviors.IDLE));
        assertEquals(RECORD, PoseBridge.mode(false, false, 0, 0, "STRUGGLE", Behaviors.IDLE));
        for (String row : new String[]{Behaviors.FLEE, Behaviors.BOAT_ALARM_WAIT, Behaviors.THREAT_HIDE, Behaviors.STRUCK,
                Behaviors.SHELL_RETRACT, Behaviors.ESCAPE_WATER, Behaviors.HAT_SLIPPING}) {
            assertEquals(RECORD, PoseBridge.mode(false, false, 0, 0, "IDLE", row));
        }
    }

    @Test void cutOffRumpDanceBlendsAllChannelsBackToSittingEvenWhenExternal() {
        var bones = new Rig.Bone[]{new Rig.Bone("body_motion", -1, 0, 0, 0), new Rig.Bone("soft_head_slice_0_bend", 0, 0, 1, 0)};
        var parts = JsonParser.parseString("""
                [{"name":"rounded_body_surface","start":0,"count":1},{"name":"hat_brim","start":1,"count":1}]""").getAsJsonArray();
        var fitted = new ClipBlend(bones, new Skin.Binding[]{new Skin.Binding(1, 0, 0), new Skin.Binding(0, 0, 0)}, parts);
        float[][] two = {new float[9], new float[9]};
        var bridge = new PoseBridge.State(null, two);

        for (String[] pair : new String[][]{{"boat_rump_dance", "hat_cradle"}, {"rump_dance_aq", "idle"}, {"rump_dance", "idle"}}) {
            boolean fromLoop = !"boat_rump_dance".equals(pair[0]);
            two[0][3] = -37; two[0][6] = 1.06f; two[0][7] = 0.92f; two[0][8] = 1.08f;
            two[1][4] = 14;
            bridge.sample(BLEND, pair[0], fromLoop, 40, 1, 1, 100, 0, fitted, true);
            assertEquals(1, bridge.weight);

            // Child climbs on mid-dance: external is true (passenger/vehicle) and even a late rest sample still releases over 8 ticks.
            two[0][3] = 0; two[0][6] = 1; two[0][7] = 1; two[0][8] = 1;
            two[1][4] = 0;
            bridge.sample(BLEND, pair[1], true, 5, 1, 1, 101, 0, fitted, true);
            assertEquals(0, bridge.weight);
            assertTrue(bridge.releaseAll);
            assertFalse(bridge.contactFit);
            assertEquals(-37, two[0][3], 1e-4f);
            assertEquals(14, two[1][4], 1e-4f);

            // Halfway (4 of 8 ticks): smoothstep(0.5) == 0.5 on both rigid body_motion (pitch + scale) and slice yaw.
            two[0][3] = 0; two[0][6] = 1; two[0][7] = 1; two[0][8] = 1;
            two[1][4] = 0;
            bridge.sample(BLEND, pair[1], true, 9, 1, 1, 105, 0, fitted, true);
            assertEquals(0.5f, bridge.weight, 1e-4f);
            assertEquals(-18.5f, two[0][3], 1e-4f);
            assertEquals(1.03f, two[0][6], 1e-4f);
            assertEquals(7f, two[1][4], 1e-4f);

            // Complete at 8 ticks: back at upright rest and releaseAll cleared.
            two[0][3] = 0; two[0][6] = 1; two[0][7] = 1; two[0][8] = 1;
            two[1][4] = 0;
            bridge.sample(BLEND, pair[1], true, 13, 1, 1, 109, 0, fitted, true);
            assertEquals(1, bridge.weight);
            assertFalse(bridge.releaseAll);
            assertEquals(0, two[0][3], 1e-4f);
            assertEquals(0, two[1][4], 1e-4f);
        }

        // Urgent RECORD mode still cancels a sit-back blend immediately.
        two[0][3] = -37;
        bridge.sample(BLEND, "boat_rump_dance", false, 40, 1, 1, 200, 0, fitted, true);
        two[0][3] = 0;
        bridge.sample(BLEND, "hat_cradle", true, 0, 1, 1, 201, 0, fitted, true);
        assertTrue(bridge.releaseAll);
        two[0][3] = 0;
        bridge.sample(RECORD, "hat_cradle", true, 1, 1, 1, 202, 0, fitted, true);
        assertEquals(1, bridge.weight);
        assertFalse(bridge.releaseAll);
        assertEquals(0, two[0][3], 1e-4f);
    }

    @Test void theSameClipPlayedBiggerEasesFromTheDrawnPoseWhereverItsClockStands() {
        rig[0][6] = 1.1f;
        state.sample(BLEND, "puff", true, 40, 1, 1, 0, 0, fit, false);
        rig[0][6] = 1.3f;
        state.sample(BLEND, "puff", true, 60, 1, 1.5f, 1, 0, fit, false);
        assertEquals(0, state.weight);
        assertEquals(1.1f, rig[0][6], 1e-6f);
        rig[0][6] = 1.3f;
        state.sample(BLEND, "puff", true, 64, 1, 1.5f, 5, 0, fit, false);
        assertEquals(.5f, state.weight, 1e-6f);
        assertEquals(1.2f, rig[0][6], 1e-6f);
        rig[0][6] = 1.3f;
        state.sample(BLEND, "puff", true, 68, 1, 1.5f, 9, 0, fit, false);
        assertEquals(1, state.weight);
        assertEquals(1.3f, rig[0][6], 1e-6f);
        // The same size played on is no change, wherever its clock goes.
        state.sample(BLEND, "puff", true, 0, 1, 1.5f, 10, 0, fit, false);
        assertEquals(1, state.weight);
    }

    @Test void aWholeBodySwellEasesOnTheFittedAssemblyFrameWhileTheFittedPartsTakeTheIncomingPose() {
        // A root frame above a body surface and a loose lock: the root is the rigid frame of the whole fitted assembly.
        var bones = new Rig.Bone[]{new Rig.Bone("root", -1, 0, 0, 0), new Rig.Bone("body_stretch", 0, 0, 1, 0),
                new Rig.Bone("hair", 0, 0, 2, 0)};
        var parts = JsonParser.parseString("""
                [{"name":"rounded_body_surface","start":0,"count":1},{"name":"back_hair","start":1,"count":1}]""").getAsJsonArray();
        var fitted = new ClipBlend(bones, new Skin.Binding[]{new Skin.Binding(1, 0, 0), new Skin.Binding(2, 0, 0)}, parts);
        float[][] three = {new float[9], new float[9], new float[9]};
        var bridge = new PoseBridge.State(null, three);
        for (float[] bone : three) java.util.Arrays.fill(bone, 6, 9, 1);
        three[0][6] = 1.3f; three[0][7] = 1.2f; three[0][8] = 1.3f; three[1][3] = 10;
        bridge.sample(BLEND, "puff", true, 40, 1, 1, 0, 0, fitted, false);
        three[0][6] = 1; three[0][7] = 1; three[0][8] = 1; three[1][3] = 0;
        bridge.sample(BLEND, "startle", false, 0, 1, 1, 1, 0, fitted, false);
        three[0][6] = 1; three[0][7] = 1; three[0][8] = 1; three[1][3] = 0;
        bridge.sample(BLEND, "startle", false, 1, 1, 1, 2.5, 0, fitted, false);
        assertEquals(.5f, bridge.weight, 1e-6f);
        assertEquals(1.15f, three[0][6], 1e-6f);
        assertEquals(1.1f, three[0][7], 1e-6f);
        // The fitted body part takes its incoming pose at once, so the loose lock never passes through it mid-blend.
        assertEquals(0, three[1][3], 1e-6f);
    }

    @Test void puffDeflationAndResizeEaseRigidScaleAndPuffMorphEvenWhenExternalWithLooseParts() {
        var bones = new Rig.Bone[]{new Rig.Bone("root", -1, 0, 0, 0), new Rig.Bone("body_stretch", 0, 0, 1, 0),
                new Rig.Bone("hair", 0, 0, 2, 0)};
        var parts = JsonParser.parseString("""
                [{"name":"rounded_body_surface","start":0,"count":1},{"name":"back_hair","start":1,"count":1}]""").getAsJsonArray();
        var fitted = new ClipBlend(bones, new Skin.Binding[]{new Skin.Binding(1, 0, 0), new Skin.Binding(2, 0, 0)}, parts);
        float[][] three = {new float[9], new float[9], new float[9]};
        var bridge = new PoseBridge.State(null, three);
        for (float[] bone : three) java.util.Arrays.fill(bone, 6, 9, 1);

        // Inside a burrow / near a peer (external=true) with loose parts: looping puff -> loop stand_ground eases over 8 ticks.
        three[0][6] = 1.35f; three[0][7] = 1.25f; three[0][8] = 1.35f; three[1][3] = 8;
        bridge.sample(BLEND, "puff", true, 40, 0.35f, 2.2f, 100, 1.0f, fitted, true);
        assertEquals(1, bridge.weight);
        assertEquals(1.0f, bridge.puff, 1e-6f);

        // Even a late-joining packet (sampleTicks=5) still deflates smoothly over 8 ticks.
        three[0][6] = 1; three[0][7] = 1; three[0][8] = 1; three[1][3] = 0;
        bridge.sample(BLEND, "stand_ground", true, 5, 1, 1, 101, 0.0f, fitted, true);
        assertEquals(0, bridge.weight);
        assertTrue(bridge.puffEase);
        assertFalse(bridge.contactFit);
        assertEquals(1.35f, three[0][6], 1e-6f);
        assertEquals(1.0f, bridge.puff, 1e-6f);
        assertEquals(0, three[1][3], 1e-6f);

        // Halfway (4 of 8 ticks): both root swell and puff morph are halfway deflated while internal bones remain pinned.
        three[0][6] = 1; three[0][7] = 1; three[0][8] = 1; three[1][3] = 0;
        bridge.sample(BLEND, "stand_ground", true, 9, 1, 1, 105, 0.0f, fitted, true);
        assertEquals(0.5f, bridge.weight, 1e-6f);
        assertEquals(1.175f, three[0][6], 1e-6f);
        assertEquals(1.125f, three[0][7], 1e-6f);
        assertEquals(0.5f, bridge.puff, 1e-6f);
        assertEquals(0, three[1][3], 1e-6f);

        // Contact fallback immediately clears puffEase and restores the incoming puff morph on the same frame.
        bridge.takeContactFrame(fitted);
        assertTrue(bridge.contactFit);
        assertFalse(bridge.puffEase);
        assertEquals(1, bridge.weight);
        assertEquals(1.0f, three[0][6], 1e-6f);
        assertEquals(0.0f, bridge.puff, 1e-6f);

        // Full completion at 8 ticks when no contact fallback interrupts.
        three[0][6] = 1.35f; three[0][7] = 1.25f; three[0][8] = 1.35f;
        bridge.sample(BLEND, "puff", true, 40, 0.35f, 2.2f, 150, 1.0f, fitted, true);
        three[0][6] = 1; three[0][7] = 1; three[0][8] = 1;
        bridge.sample(BLEND, "stand_ground", true, 5, 1, 1, 151, 0.0f, fitted, true);
        three[0][6] = 1; three[0][7] = 1; three[0][8] = 1;
        bridge.sample(BLEND, "stand_ground", true, 13, 1, 1, 159, 0.0f, fitted, true);
        assertEquals(1, bridge.weight);
        assertFalse(bridge.puffEase);
        assertEquals(1.0f, three[0][6], 1e-6f);
        assertEquals(0.0f, bridge.puff, 1e-6f);

        // Resizing an active puff inside a burrow (external=true) also eases smoothly over 8 ticks.
        three[0][6] = 1.35f; three[0][7] = 1.25f; three[0][8] = 1.35f;
        bridge.sample(BLEND, "puff", false, 40, 0.35f, 2.2f, 200, 1.0f, fitted, true);
        three[0][6] = 1.15f; three[0][7] = 1.11f; three[0][8] = 1.15f;
        bridge.sample(BLEND, "puff", false, 44, 0.35f, 0.45f, 204, 0.4f, fitted, true);
        three[0][6] = 1.15f; three[0][7] = 1.11f; three[0][8] = 1.15f;
        bridge.sample(BLEND, "puff", false, 48, 0.35f, 0.45f, 208, 0.4f, fitted, true);
        assertEquals(0.5f, bridge.weight, 1e-6f);
        assertEquals(1.25f, three[0][6], 1e-6f);
        assertEquals(0.7f, bridge.puff, 1e-6f);

        // Urgent RECORD takeover still cuts a puff ease immediately.
        three[0][6] = 1; three[0][7] = 1; three[0][8] = 1;
        bridge.sample(RECORD, "startle", false, 0, 1, 1, 209, 0.0f, fitted, true);
        assertEquals(1, bridge.weight);
        assertFalse(bridge.puffEase);
        assertEquals(1.0f, three[0][6], 1e-6f);
        assertEquals(0.0f, bridge.puff, 1e-6f);
    }
}
