package io.github.longshou.mcyukkuri.dialogue;

import io.github.longshou.mcyukkuri.pet.PetWalkMath;
import io.github.longshou.mcyukkuri.social.DollTaste;
import io.github.longshou.mcyukkuri.social.Temperament;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Pure unit tests covering wp-gaps-b-1230 reachability, thresholds, and owner-term routing. */
class GapsBReachabilityTest {
    @Test void idleIsQuietChatterAndPredatorScreechIsBeat() {
        assertEquals(0, NativeDialogue.priority("idle"));
        assertEquals(2, NativeDialogue.priority("predator_screech"));
    }

    @Test void dollsOpenToAllSpeciesByTasteAndMood() {
        // Attached or timid body likes dolls unless enraged.
        assertTrue(DollTaste.likesDoll(55, 50, 0.2, 50, 0, 50, 20f, false));
        assertTrue(DollTaste.likesDoll(10, 40, Temperament.TOP35, 20, 0, 50, 40f, false));
        assertFalse(DollTaste.likesDoll(55, 50, 0.2, 50, 0, 50, 20f, true));

        // Unattached non-timid body only likes dolls when lonely, warm, calm, and not bold.
        assertTrue(DollTaste.likesDoll(10, 60, 0.1, 40, 60, 50, 10f, false));
        assertFalse(DollTaste.likesDoll(10, 60, 0.1, 40, 20, 50, 10f, false));
        assertFalse(DollTaste.likesDoll(10, 30, 0.1, 40, 60, 50, 10f, false));
        assertFalse(DollTaste.likesDoll(10, 60, 0.1, 80, 60, 50, 10f, false));
        assertFalse(DollTaste.likesDoll(10, 60, 0.1, 40, 60, 50, 65f, false));
    }

    @Test void walkEnjoyDistanceScalesWithMoodAndIsWellBelow192Blocks() {
        double happy = PetWalkMath.enjoyDistance(true, 0f, 0f, 0.8, 80);
        double neutral = PetWalkMath.enjoyDistance(false, 10f, 10f, 0.3, 50);
        double uneasy = PetWalkMath.enjoyDistance(false, 50f, 40f, 0.0, 40);
        assertTrue(happy >= 24.0 && happy < 40.0, "happy stroll=" + happy);
        assertTrue(happy < neutral && neutral < uneasy, happy + " < " + neutral + " < " + uneasy);
        assertTrue(uneasy <= 96.0 && uneasy < 192.0, "uneasy stroll=" + uneasy);
        assertEquals(Double.POSITIVE_INFINITY, PetWalkMath.enjoyDistance(false, 70f, 10f, 0.5, 60));
        assertEquals(Double.POSITIVE_INFINITY, PetWalkMath.enjoyDistance(true, 10f, 65f, 0.5, 60));
    }

    @Test void ownerTermVariantsUnlockOnlyForNonHostileOwner() {
        UUID pet = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID owner = UUID.fromString("00000000-0000-0000-0000-000000000002");
        var term = SpeechAddress.ownerTerm(pet, owner);
        assertNotNull(term);

        for (var t : new SpeechAddress.OwnerTerm[]{
                SpeechAddress.OwnerTerm.BROTHER, SpeechAddress.OwnerTerm.SISTER, SpeechAddress.OwnerTerm.MASTER}) {
            var fond = DialogueStyle.forRelation(List.of("pet", "plain"), SpeechAddress.HumanRelation.OWNER_FOND, t);
            var wary = DialogueStyle.forRelation(List.of("pet", "plain"), SpeechAddress.HumanRelation.OWNER_WARY, t);
            var hostile = DialogueStyle.forRelation(List.of("pet", "plain"), SpeechAddress.HumanRelation.OWNER_HOSTILE, t);
            var stranger = DialogueStyle.forRelation(List.of("pet", "owner_bro", "plain"), SpeechAddress.HumanRelation.STRANGER, t);
            assertEquals(t.variant(), fond.getFirst());
            assertEquals(t.variant(), wary.getFirst());
            assertFalse(hostile.contains(t.variant()));
            assertFalse(stranger.contains("owner_bro"));
            assertFalse(stranger.contains("pet"));
        }
    }
}
