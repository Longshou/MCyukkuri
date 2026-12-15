package io.github.longshou.mcyukkuri.family;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FamilySearchPolicyTest {
    @Test
    void childBrieflyOutOfSightIsNotSearched() {
        // a child that just stepped behind a pillar or wall, within the remembered-sighting grace, is still accounted for
        assertTrue(FamilySearchPolicy.accountedFor(false, false, true));
        // and a child in the parent's current company of course is too
        assertTrue(FamilySearchPolicy.accountedFor(false, true, false));
        // once the sighting grace is spent and the child is not with her, she goes looking
        assertFalse(FamilySearchPolicy.accountedFor(false, false, false));
    }

    @Test
    void glassSightIsPartOfTheCurrentCompany() {
        // the glass-reunion gate (FamilySeparation.glassReunionDue) needs a child she sees behind glass, and that sight is part
        // of the current company: what pulls her to the pane is always a child she knows the place of, never a lost one
        assertTrue(FamilySearchPolicy.accountedFor(false, true, false));
        assertTrue(FamilySearchPolicy.accountedFor(true, true, false));
    }

    @Test
    void heldWatchIsReplacedBySearchForAMissingChild() {
        // a parent holding a home watch does not wait out the grace: a child out of her current company starts the search
        assertFalse(FamilySearchPolicy.accountedFor(true, false, false));
        assertFalse(FamilySearchPolicy.accountedFor(true, false, true));
        // while the child is still in her current company the watch holds
        assertTrue(FamilySearchPolicy.accountedFor(true, true, false));
        assertTrue(FamilySearchPolicy.accountedFor(true, true, true));
    }
}
