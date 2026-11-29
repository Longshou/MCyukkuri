package io.github.longshou.mcyukkuri.pet.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class GuiltStateTest {
    private static Guilt secret() {
        var guilt = new Guilt();
        guilt.breach();
        return guilt;
    }

    @Test void aPetWithNothingOnRecordHoldsNoEvidenceAndCannotDeny() {
        var guilt = new Guilt();
        assertEquals(GuiltState.NONE, guilt.state(0));
        assertFalse(guilt.perceived(OwnerEvidence.HEARD_ACT, 0), "an innocent pet cannot be held to anything the owner heard");
        guilt.suspect(true, 0);
        assertEquals(GuiltState.NONE, guilt.state(0), "only a secret can be denied");
        assertFalse(guilt.hasEvidence());
    }

    @Test void theOwnersEvidenceNeverMovesThePetsOwnBelief() {
        var guilt = secret();
        assertTrue(guilt.perceived(OwnerEvidence.HEARD_ACT, 10));
        assertTrue(guilt.perceived(OwnerEvidence.SAW_SECRET_ACT, 10));
        assertFalse(guilt.perceived(OwnerEvidence.HEARD_ACT, 11), "the same kind is recorded once");
        assertEquals(GuiltState.SECRET, guilt.state(12), "what the owner heard behind its back is still a secret to the pet");
        assertTrue(guilt.hasEvidence());
    }

    @Test void aDenialLapsesBackToASecretIfNobodyPressesIt() {
        var guilt = secret();
        guilt.suspect(true, 100);
        assertEquals(GuiltState.SUSPECTED, guilt.state(100 + Guilt.SUSPICION_TICKS - 1));
        assertTrue(guilt.lied());
        assertEquals(GuiltState.SECRET, guilt.state(100 + Guilt.SUSPICION_TICKS), "the denial window is over");
        assertFalse(guilt.lied());
    }

    @Test void pressingADenialKeepsTheEvidenceAndExposureEndsIt() {
        var guilt = secret();
        guilt.perceived(OwnerEvidence.HEARD_ACT, 0);
        guilt.suspect(false, 5);
        assertTrue(guilt.perceived(OwnerEvidence.HEARD_MUTTER, 6), "a suspected pet can still be overheard");
        assertTrue(guilt.hasEvidence());
        guilt.expose();
        assertEquals(GuiltState.EXPOSED, guilt.state(7));
        assertFalse(guilt.perceived(OwnerEvidence.SAW_AFTERMATH, 8), "an exposed pet has no secret left to be held to");
        guilt.suspect(true, 9);
        assertEquals(GuiltState.EXPOSED, guilt.state(9), "an exposed pet cannot deny");
    }

    @Test void lettingGoLeavesTheSecretAndTheEvidence() {
        var guilt = secret();
        guilt.perceived(OwnerEvidence.SAW_AFTERMATH, 0);
        guilt.suspect(false, 1);
        guilt.letGo(2);
        assertEquals(GuiltState.SECRET, guilt.state(2));
        assertTrue(guilt.hasEvidence());
        guilt.letGo(3);
        assertEquals(GuiltState.SECRET, guilt.state(3), "letting go of a matter that is not open changes nothing");
    }

    @Test void aNewBreachStartsAgainWithNothingHeld() {
        var guilt = secret();
        guilt.perceived(OwnerEvidence.HEARD_ACT, 0);
        guilt.expose();
        guilt.breach();
        assertEquals(GuiltState.SECRET, guilt.state(1));
        assertFalse(guilt.hasEvidence());
    }

    @Test void onlySecretAndExposedAreSavedAndEvidenceSurvives() {
        var guilt = secret();
        guilt.perceived(OwnerEvidence.HEARD_ACT, 0);
        guilt.perceived(OwnerEvidence.HEARD_MUTTER, 0);
        guilt.suspect(true, 1);
        assertEquals(GuiltState.SECRET, guilt.saved(), "a denial is runtime-only");
        var loaded = new Guilt();
        loaded.restore(guilt.saved(), guilt.mask());
        assertEquals(GuiltState.SECRET, loaded.state(5000));
        assertEquals(guilt.mask(), loaded.mask());
        guilt.expose();
        assertEquals(GuiltState.EXPOSED, guilt.saved());
    }
}
