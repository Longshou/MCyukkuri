package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.mind.Ousting.Answer;
import org.junit.jupiter.api.Test;

import static io.github.longshou.mcyukkuri.status.StruckStance.*;
import static org.junit.jupiter.api.Assertions.*;

class ReactionSpeechTest {
    @Test void theChosenResponseDeterminesTheLine() {
        assertEquals("hurt_flee", ReactionSpeech.struck(FLEE, true, false, false));
        assertEquals("afraid_threat", ReactionSpeech.struck(FLEE, false, false, false));
        assertEquals("hurt_freeze", ReactionSpeech.struck(FREEZE, true, false, false));
        assertEquals("hurt_defy", ReactionSpeech.struck(PUFF_FIGHT, true, false, true));
        assertEquals("puff", ReactionSpeech.struck(PUFF_FIGHT, true, false, false));
        assertEquals("puff", ReactionSpeech.struck(PUFF_FIGHT, false, false, true));
        assertEquals("hurt_endure", ReactionSpeech.struck(ENDURE, true, false, false));
        assertEquals("", ReactionSpeech.struck(ENDURE, false, false, false));
        assertEquals("hurt_endure", ReactionSpeech.struck(SEAL, true, false, false));
        assertEquals("", ReactionSpeech.struck(LEAD_AWAY, true, false, false));
        assertEquals("protect_taunt", ReactionSpeech.leadTaunt(true));
        assertEquals("puff", ReactionSpeech.leadTaunt(false));
    }

    @Test void everyPleaHasItsOwnPool() {
        assertEquals("hurt_plea", ReactionSpeech.struck(PLEAD, true, false, false));
        assertEquals("plea_spare", ReactionSpeech.struck(PLEAD, false, false, false));
        assertEquals("plea_spare", ReactionSpeech.struck(PLEAD, false, true, false));
        assertEquals("basket_refuse_weary", ReactionSpeech.basketRefusal(true));
        assertEquals("basket_refuse", ReactionSpeech.basketRefusal(false));
    }

    @Test void aChildLeftAshoreAgainHearsHeavierWords() {
        assertEquals("left_ashore_warm", ReactionSpeech.leftAshore(false, false, false));
        assertEquals("left_ashore_cold", ReactionSpeech.leftAshore(true, false, false));
        assertEquals("left_ashore_again_warm", ReactionSpeech.leftAshore(false, true, false));
        assertEquals("left_ashore_again_cold", ReactionSpeech.leftAshore(true, true, false));
        assertEquals("left_ashore_last_warm", ReactionSpeech.leftAshore(false, true, true));
        assertEquals("left_ashore_last_cold", ReactionSpeech.leftAshore(true, true, true));
    }

    @Test void treatmentLinesRequireInjuryAndATrustedKeeper() {
        for (var identity : Identity.values()) {
            boolean kept = identity.companion() || identity == Identity.OWNED || identity == Identity.STOCK;
            assertEquals(kept ? "hurt_tame_plea" : "hurt_plea",
                    ReactionSpeech.struck(PLEAD, true, ReactionSpeech.trustsCareFrom(identity, true), false));
            assertEquals("hurt_plea", ReactionSpeech.struck(PLEAD, true, ReactionSpeech.trustsCareFrom(identity, false), false));
        }
    }

    @Test void badgeSpeechUsesTheActualSubjectAndVisibleRanks() {
        for (var event : new String[] {"badge_envy", "badge_envy_snark", "badge_admire", "badge_ask", "badge_glance", "badge_pull_back"}) {
            assertEquals("", ReactionSpeech.addressed(event, 0, 0, null));
            assertEquals("", ReactionSpeech.addressed(event, 0, 0, Identity.PET));
            assertEquals(event, ReactionSpeech.addressed(event, 0, 2, Identity.PET));
        }
        assertEquals("", ReactionSpeech.addressed("badge_envy", 2, 2, Identity.PET));
        assertEquals("", ReactionSpeech.addressed("badge_proud", 0, 2, Identity.PET));
        assertEquals("badge_proud", ReactionSpeech.addressed("badge_proud", 2, 0, null));
        assertEquals("badge_pity", ReactionSpeech.addressed("badge_pity", 0, 0, Identity.STRAY));
        assertEquals("", ReactionSpeech.addressed("badge_pity", 0, 2, Identity.PET));
        assertEquals("badge_retort", ReactionSpeech.addressed("badge_retort", 2, 0, Identity.STRAY));
        assertEquals("puff", ReactionSpeech.addressed("badge_retort", 2, 0, Identity.PET));
        assertEquals("home_declare", ReactionSpeech.addressed("home_declare", 0, 0, null));
    }

    @Test void rejectionLinesMatchTheBondAndOustingAnswer() {
        assertEquals("settlement_hurt", ReactionSpeech.contempt(true));
        assertEquals("scorn_hurt", ReactionSpeech.contempt(false));
        assertEquals("driven_curse", ReactionSpeech.ousted(Answer.CURSE, false));
        assertEquals("child_curse_parent", ReactionSpeech.ousted(Answer.CURSE, true));
        assertEquals("driven_farewell", ReactionSpeech.ousted(Answer.FAREWELL, false));
        assertEquals("sever_farewell", ReactionSpeech.ousted(Answer.FAREWELL, true));
        assertEquals("fume_ousted", ReactionSpeech.ousted(Answer.SHRUG, false));
        assertEquals("sever_cold_leave", ReactionSpeech.ousted(Answer.SHRUG, true));
    }
}
