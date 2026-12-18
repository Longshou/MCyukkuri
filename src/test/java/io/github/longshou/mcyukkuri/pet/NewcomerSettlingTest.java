package io.github.longshou.mcyukkuri.pet;

import static org.junit.jupiter.api.Assertions.*;
import io.github.longshou.mcyukkuri.pet.NewcomerSettling.Stage;
import io.github.longshou.mcyukkuri.pet.NewcomerSettling.Subject;
import org.junit.jupiter.api.Test;

class NewcomerSettlingTest {
    @Test void timidNewcomerWalksAllFourStagesAcrossSpacedGentleContacts() {
        assertEquals(Stage.FORCED_SMILE, NewcomerSettling.assess(new Subject(3, 0.0, 15, 40, 50, 11L)).stage());
        assertEquals(Stage.PEEK, NewcomerSettling.assess(new Subject(7, 0.0, 15, 40, 50, 11L)).stage());
        assertEquals(Stage.TEARY_SMILE, NewcomerSettling.assess(new Subject(11, 0.0, 15, 40, 50, 11L)).stage());
        assertEquals(Stage.SLEEP_OK, NewcomerSettling.assess(new Subject(18, 0.0, 15, 40, 50, 11L)).stage());
    }

    @Test void boldNewcomerSkipsForcedSmileAndStartsAtPeek() {
        var bold = NewcomerSettling.assess(new Subject(0, 0.0, 85, 50, 60, 29L));
        assertEquals(Stage.PEEK, bold.stage());
    }

    @Test void roughContactDreadRegressesSettlingStageNaturally() {
        var before = NewcomerSettling.assess(new Subject(11, 0.0, 20, 40, 50, 7L));
        var afterFlick = NewcomerSettling.assess(new Subject(11, 0.35, 20, 40, 50, 7L));
        assertEquals(Stage.TEARY_SMILE, before.stage());
        assertTrue(afterFlick.stage().ordinal() < before.stage().ordinal(), "dread gain must regress settling stage");
    }

    @Test void attachmentGainScalesWithFriendliness() {
        assertTrue(NewcomerSettling.attachmentGain(85) > NewcomerSettling.attachmentGain(50));
        assertTrue(NewcomerSettling.attachmentGain(50) > NewcomerSettling.attachmentGain(15));
    }
}
