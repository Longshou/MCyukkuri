package io.github.longshou.mcyukkuri.dialogue;

import io.github.longshou.mcyukkuri.mind.Ousting.Answer;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.status.StruckStance;

/** The words available for an already chosen response. An empty event leaves the response silent. */
public final class ReactionSpeech {
    public static String struck(StruckStance stance, boolean hurt, boolean trustedKeeper, boolean willStrike) {
        return switch (stance) {
            case FLEE -> hurt ? "hurt_flee" : "afraid_threat";
            case FREEZE -> "hurt_freeze";
            case PUFF_FIGHT -> willStrike && hurt ? "hurt_defy" : "puff";
            case PLEAD -> !hurt ? "plea_spare" : trustedKeeper ? "hurt_tame_plea" : "hurt_plea";
            case ENDURE, SEAL -> hurt ? "hurt_endure" : "";
            case LEAD_AWAY -> "";
            case DAZED -> "wake_dazed";
        };
    }

    public static boolean trustsCareFrom(Identity identity, boolean trustedKeeper) {
        return trustedKeeper && (identity.companion() || identity == Identity.OWNED || identity == Identity.STOCK);
    }

    public static String leadTaunt(boolean dependants) { return dependants ? "protect_taunt" : "puff"; }

    /** The scorned one's hurt: it wants to belong when the scorner is its own group, plain hurt when it is a stranger. */
    public static String contempt(boolean byOwnGroup) { return byOwnGroup ? "settlement_hurt" : "scorn_hurt"; }

    /** Only a weakened animal is too tired to do more than say no to the basket. */
    public static String basketRefusal(boolean weary) { return weary ? "basket_refuse_weary" : "basket_refuse"; }

    /** Her words to the young her full hull leaves on the bank: no tie is cut, so even the cold one only tells it to stay. Left again
     *  (the second time on) she says so; at her last warning she says it may be the last time she comes back for it. */
    public static String leftAshore(boolean cold, boolean again, boolean last) {
        if (last) return cold ? "left_ashore_last_cold" : "left_ashore_last_warm";
        if (again) return cold ? "left_ashore_again_cold" : "left_ashore_again_warm";
        return cold ? "left_ashore_cold" : "left_ashore_warm";
    }

    /** The fond kin's apology over the mouldy one: only one with young to protect names a child; a mate, sibling or grown child does not. */
    public static String moldSorrow(boolean mate, boolean youngToProtect) { return !mate && youngToProtect ? "mold_sorrow" : "mold_sorrow_mate"; }

    public static String ousted(Answer answer, boolean byGuardian) {
        return switch (answer) {
            case CURSE -> byGuardian ? "child_curse_parent" : "driven_curse";
            case FAREWELL -> byGuardian ? "sever_farewell" : "driven_farewell";
            case SHRUG -> byGuardian ? "sever_cold_leave" : "fume_ousted";
        };
    }

    /** Ranks are the badges actually worn at delivery. A human or a missing addressee has no rank. */
    public static String addressed(String event, int ownRank, int otherRank, Identity otherIdentity) {
        return switch (event) {
            case "badge_envy", "badge_envy_snark" -> otherRank > ownRank ? event : "";
            case "badge_admire", "badge_glance", "badge_ask", "badge_pull_back" -> otherRank > 0 ? event : "";
            case "badge_proud", "badge_show_kind", "badge_show_kind_owner" -> ownRank > 0 ? event : "";
            case "badge_pity" -> otherIdentity != null && otherRank == 0 ? event : "";
            case "badge_retort", "badge_plaza_retort" -> otherIdentity != null && otherIdentity.free() ? event : "puff";
            case "badge_mock" -> otherIdentity != null && otherIdentity.companion() ? event : "";
            default -> event;
        };
    }

    /** Muffled interjection when the mouth is full of stored food: chatter stays silent; higher-priority speech muffles. */
    public static String mouthMuffled(int basePriority) {
        return basePriority <= 0 ? "" : "mouth_muffle";
    }

    /** Amphibious bubble speech underwater: frightened and joyful bodies sound distinct from calm ones. */
    public static String shellUnderwater(boolean frightened, boolean joyful) {
        if (frightened) return "shell_underwater_fear";
        if (joyful) return "shell_underwater_joy";
        return "shell_underwater";
    }

    /** After a settled forced encounter, a quiet timid victim stays silent; others give one brief closing line. */
    public static boolean rapemVictimSpeaksAfter(Temperament t) {
        return !(t.is(Temperament.Gate.TIMID) && t.patient() >= 0.50);
    }

    /** What a house resident picks up or finds: an egg, bedding lint, or food. */
    public static String housePickup(boolean egg, boolean lint) {
        return egg ? "house_pickup_egg" : lint ? "house_pickup_lint" : "house_pickup_food";
    }

    /** What a house resident stores in its nest: an egg, bedding lint, or food. */
    public static String houseDeposit(boolean egg, boolean lint) {
        return egg ? "house_deposit_egg" : lint ? "house_deposit_lint" : "house_deposit_food";
    }

    /** Recall arrival speech: gladly coming, coming in fear, or the plain/wary middle. */
    public static String cmdCome(boolean eager, boolean afraid) {
        return eager ? "cmd_come_eager" : afraid ? "cmd_come_afraid" : "cmd_come";
    }

    /** Wound-leak severity by remaining health ratio and leak rate per interval. */
    public static String woundLeak(float healthRatio, float totalLeak) {
        if (healthRatio <= 0.25f) return "wounded_leak_critical";
        if (healthRatio <= 0.55f || totalLeak >= 0.5f) return "wounded_leak_heavy";
        return "wounded_leak";
    }

    /** Harmful meal cause: spicy sting, toxic sickness, or generic hurt fallback. */
    public static String harmfulMeal(boolean spicy, boolean toxic) {
        if (spicy) return "hurt_spicy";
        if (toxic) return "bitter_poison";
        return "hurt";
    }

    private ReactionSpeech() {}
}
