package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.perception.Sight;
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
    void searchCandidateAndActiveSearchRequireTheSameGlassPull() {
        var dues = FamilySearchPolicy.admission(Sight.Line.GLASS, false, false, false,
                () -> GlassReunionMath.urgency(9, 0, 0, 60, 70, 70), () -> false);
        assertTrue(dues.warrantsSearch());
        assertTrue(dues.startsVigil());

        var calm = FamilySearchPolicy.admission(Sight.Line.GLASS, false, false, false,
                () -> GlassReunionMath.urgency(5.15, 0, 0, 80, 70, 70), () -> fail("calm child should not need a route check"));
        assertFalse(calm.warrantsSearch());
        assertFalse(calm.startsVigil());

        var reachable = FamilySearchPolicy.admission(Sight.Line.GLASS, true, false, false, () -> 1, () -> true);
        assertFalse(reachable.warrantsSearch());
        assertFalse(reachable.startsVigil());
    }

    @Test
    void anUnseenChildCanBeSearchedForButCannotStartAVigil() {
        var remembered = FamilySearchPolicy.admission(Sight.Line.HIDDEN, false, false, true,
                () -> fail("no live distress from memory"), () -> fail("no route to an unseen child"));
        assertFalse(remembered.warrantsSearch());
        assertFalse(remembered.startsVigil());

        var missing = FamilySearchPolicy.admission(Sight.Line.HIDDEN, false, false, false,
                () -> fail("no live distress for a missing child"), () -> fail("no route to an unseen child"));
        assertTrue(missing.warrantsSearch());
        assertFalse(missing.startsVigil());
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
