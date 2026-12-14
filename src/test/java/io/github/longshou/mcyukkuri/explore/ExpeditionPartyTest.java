package io.github.longshou.mcyukkuri.explore;

import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExpeditionPartyTest {
    @Test
    void aLeaderFromAnEarlierExcursionIsNotAPartyMateOnALaterReturn() {
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        var party = new ExpeditionDrive.Party();
        assertFalse(party.with(first), "no party before setting out");
        party.joined(first);
        assertTrue(party.with(first));
        assertFalse(party.with(second), "another leader on the same excursion is not this party's leader");
        party.ended();
        assertFalse(party.with(first), "ending the excursion clears its party leader");
        party.joined(second);
        assertTrue(party.with(second), "the next excursion keeps its own leader");
        assertFalse(party.with(first), "an earlier leader stays forgotten");
    }
}
