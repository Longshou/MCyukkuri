package io.github.longshou.mcyukkuri.status;

import org.junit.jupiter.api.Test;
import static io.github.longshou.mcyukkuri.status.ThreatHide.*;
import static org.junit.jupiter.api.Assertions.*;

class ThreatHideTest {
    @Test void aPeerBlowFadesLongBeforeTheAlarmWindow() {
        assertEquals(300, attackedMemory(false));
        assertEquals(600, attackedMemory(true));
        assertTrue(attackedMemory(true) < 3600);
    }

    @Test void anEndedPeerScuffleEndsTheHideAfterAWaryBeat() {
        assertEquals(Release.NONE, release(PEER_WARY - 1, true, true, false, 0));
        assertEquals(Release.PEER_SCUFFLE, release(PEER_WARY, true, true, false, 0));
        assertEquals(Release.PEER_SCUFFLE, release(PEER_WARY, true, false, false, 0));
        // A peer still coming at the body is no ended scuffle: the cornered cap judges it instead.
        assertEquals(Release.NONE, release(PEER_WARY, false, true, false, 40));
    }

    @Test void aCorneredBodyNeverCowersForever() {
        // The threat lingers in sight but stopped hitting: the cap frees the body with a cooldown.
        assertEquals(Release.NONE, release(CORNERED_CAP - 1, false, true, false, FRESH_HIT));
        assertEquals(Release.CORNERED_CAP, release(CORNERED_CAP, false, true, false, FRESH_HIT));
        // Still being hit: hold on.
        assertEquals(Release.NONE, release(CORNERED_CAP + 100, false, true, false, FRESH_HIT - 1));
        // An urgent need frees it sooner than the cap.
        assertEquals(Release.NONE, release(URGENT_RELEASE - 1, false, true, true, 0));
        assertEquals(Release.URGENT, release(URGENT_RELEASE, false, true, true, 0));
        // A body with a way out is not cut short by the cornered rules; its ordinary hide timeout runs.
        assertEquals(Release.NONE, release(3000, false, false, true, 1000));
    }

    @Test void peerHandoffKeepsActiveDefensePanicOrBrokenMind() {
        assertTrue(shouldOverwritePeer(false, false, false));
        assertFalse(shouldOverwritePeer(true, false, false));
        assertFalse(shouldOverwritePeer(false, true, false));
        assertFalse(shouldOverwritePeer(false, false, true));
    }

    @Test void onlyLiveAdultUnheldPredatorsMenacePrey() {
        assertTrue(menacingBody(true, false, false, true, false));
        assertFalse(menacingBody(false, false, false, true, false));
        assertFalse(menacingBody(true, true, false, true, false));
        assertFalse(menacingBody(true, false, true, true, false));
        assertFalse(menacingBody(true, false, false, false, false));
        assertFalse(menacingBody(true, false, false, true, true));
    }
}
