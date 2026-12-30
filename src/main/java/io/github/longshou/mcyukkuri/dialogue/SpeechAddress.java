package io.github.longshou.mcyukkuri.dialogue;

import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.OwnerFear;
import java.util.Set;
import java.util.UUID;

/**
 * Forms of address (komicolle 40720 floor 11518764): the term depends on the relation and on whether the other
 * party is well liked ("人类先生 / 饲主先生" versus a wary warning or, from an insolent non-owner, "粪人类"); every
 * human is 人类, whatever their age or sex, except that an owned pet may call its own owner "大哥哥 / 大姐姐 / 主人"
 * as a fixed per-pet-and-owner choice alongside "饲主" (user 12-27, 20:30). Family terms are a project design (the
 * lecture does not list them). Also owns the shared pet-to-owner relationship classification and owner-addressed event routing.
 */
public final class SpeechAddress {
    public enum HumanRelation {
        OWNER_FOND, OWNER_WARY, OWNER_HOSTILE, FRIEND, STRANGER, HOSTILE;

        /** Whether this relation addresses the speaker's own owner. */
        public boolean owner() {
            return this == OWNER_FOND || this == OWNER_WARY || this == OWNER_HOSTILE;
        }

        /** Whether this relation permits hostile address (non-owner hostile or sustained ill-treatment owner). */
        public boolean hostile() {
            return this == OWNER_HOSTILE || this == HOSTILE;
        }
    }

    public enum OwnerTerm {
        OWNER(null),
        MASTER("owner_master"),
        BROTHER("owner_bro"),
        SISTER("owner_sis");

        private final String variant;

        OwnerTerm(String variant) {
            this.variant = variant;
        }

        /** Dialogue variant unlocked only when addressing this pet's own owner with this chosen form, or {@code null} for default 饲主 lines. */
        public String variant() {
            return variant;
        }
    }

    public enum Kin { MOTHER, FATHER, PARTNER, CHILD, ELDER_SIBLING, YOUNGER_SIBLING, LEADER, BAND_BOSS }

    /** Variants gated to a specific relation or identity (never picked by arbitrary fallthrough). */
    public static final Set<String> ADDRESS_VARIANTS = Set.of(
            "hostile", "wary", "fond", "wild", "pet", "stray",
            "owner_bro", "owner_sis", "owner_master");

    /**
     * Picks the single owner-address form this pet keeps for {@code ownerId} so pets differ without mixing
     * 大哥哥 and 大姐姐 in one body (and without adding save-format state). Returns {@link OwnerTerm#OWNER} if either id is null.
     */
    public static OwnerTerm ownerTerm(UUID petId, UUID ownerId) {
        if (petId == null || ownerId == null) return OwnerTerm.OWNER;
        long z = petId.getMostSignificantBits() ^ Long.rotateLeft(petId.getLeastSignificantBits(), 11)
                ^ Long.rotateLeft(ownerId.getMostSignificantBits(), 23)
                ^ Long.rotateLeft(ownerId.getLeastSignificantBits(), 37);
        z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
        z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
        z = z ^ (z >>> 31);
        return switch ((int) (z & 3L)) {
            case 1 -> OwnerTerm.BROTHER;
            case 2 -> OwnerTerm.SISTER;
            case 3 -> OwnerTerm.MASTER;
            default -> OwnerTerm.OWNER;
        };
    }

    /**
     * Classifies a yukkuri's relation to a human from existing bond and owner-fear numbers.
     * For an owned pet, {@link HumanRelation#OWNER_HOSTILE} requires sustained ill treatment (both
     * {@code fear >= BondLevels.AFFECTION_FEAR_LIMIT} and {@code closeness < BondLevels.TRUST_AT_MINUS_5});
     * a pet that dreads its owner ({@code dread >= OwnerFear.SHRINK_DREAD}) without broken closeness is
     * {@link HumanRelation#OWNER_WARY} and never uses hostile address terms.
     */
    public static HumanRelation relation(boolean owned, int fear, int closeness, double dread, boolean cruelNpc) {
        if (owned) {
            if (fear >= BondLevels.AFFECTION_FEAR_LIMIT && closeness < BondLevels.TRUST_AT_MINUS_5) {
                return HumanRelation.OWNER_HOSTILE;
            }
            return dread >= OwnerFear.SHRINK_DREAD ? HumanRelation.OWNER_WARY : HumanRelation.OWNER_FOND;
        }
        if (fear >= BondLevels.AFFECTION_FEAR_LIMIT || closeness < BondLevels.TRUST_AT_MINUS_5) return HumanRelation.HOSTILE;
        if (closeness >= BondLevels.TRUST_FAMILIAR) return HumanRelation.FRIEND;
        return cruelNpc ? HumanRelation.HOSTILE : HumanRelation.STRANGER;
    }

    /** Convenience pure relation helper for a pet's own owner from attachment, obedience, fear and closeness. */
    public static HumanRelation ownerRelation(int attachment, int obedience, int fear, int closeness) {
        return relation(true, fear, closeness, OwnerFear.dread(fear, OwnerFear.tie(attachment, obedience)), false);
    }

    /** {@code insolent}: the speaker's own tone toward this human is insolent. Its owner is hailed by the pet's own name for it; insults to an owner live in the lines of rude or crossed tempers. */
    public static String human(HumanRelation relation, boolean insolent) {
        return switch (relation) {
            case OWNER_FOND, OWNER_WARY -> "addr_human_owner";
            case FRIEND, STRANGER -> "addr_human_kind";
            // A hostile human gets an insult or a wary warning, never the cheerful stranger welcome.
            case HOSTILE -> insolent ? "addr_human_hostile_rude" : "addr_human_hostile_wary";
            case OWNER_HOSTILE -> "addr_human_hostile_wary";
        };
    }

    /**
     * Maps a shared event to its owner-addressed counterpart when the listener or cause is the pet's owner.
     * Non-owner relations and unmapped events return {@code event} unchanged.
     */
    public static String toward(String event, HumanRelation relation) {
        if (event == null || event.isEmpty() || relation == null || !relation.owner()) return event;
        return ownerEvent(event);
    }

    /** Owner-addressed event id for a mapped shared event, or {@code event} unchanged if unmapped. */
    public static String ownerEvent(String event) {
        if (event == null) return null;
        return switch (event) {
            case "afraid", "afraid_human" -> "afraid_owner";
            case "plea_spare" -> "plea_spare_owner";
            case "tool_appease" -> "tool_appease_owner";
            case "treated" -> "treated_owner";
            case "wounded" -> "wounded_owner";
            case "pet_report_owner" -> "pet_report_calm_owner";
            case "pet_report_hurt" -> "pet_report_hurt_owner";
            case "badge_show_kind" -> "badge_show_kind_owner";
            default -> event;
        };
    }

    /** Whether {@code event} is one of the owner-addressed routed events. */
    public static boolean isOwnerEvent(String event) {
        if (event == null) return false;
        return switch (event) {
            case "afraid_owner", "plea_spare_owner", "tool_appease_owner", "treated_owner",
                 "wounded_owner", "pet_report_calm_owner", "pet_report_hurt_owner", "badge_show_kind_owner",
                 "owner_picked_up", "owner_put_down", "owner_grip_release", "owner_abandoned",
                 "owner_welcome_torn", "owner_welcome_leap", "owner_welcome_calm", "owner_welcome_hang_back",
                 "owner_welcome_aloof", "gentle_owner_torn", "gentle_owner_flinch", "owner_slight",
                 "exam_answer_owner" -> true;
            default -> false;
        };
    }

    /** Whether {@code variant} is one of the pet-to-owner optional address tags ({@code owner_bro}, {@code owner_sis}, {@code owner_master}, or {@code <beat>_owner_<term>}). */
    public static boolean isOwnerTermVariant(String variant) {
        if (variant == null) return false;
        return variant.equals("owner_bro") || variant.equals("owner_sis") || variant.equals("owner_master")
                || variant.endsWith("_owner_bro") || variant.endsWith("_owner_sis") || variant.endsWith("_owner_master");
    }

    /** Whether {@code variant} is gated to a specific listener relation or speaker identity. */
    public static boolean isAddressVariant(String variant) {
        if (variant == null) return false;
        return ADDRESS_VARIANTS.contains(variant) || variant.startsWith("pet_") || variant.startsWith("stray_")
                || isOwnerTermVariant(variant);
    }

    /** Whether a Chinese dialogue text contains harsh or non-owner generic human address terms. */
    public static boolean hasHarshAddress(String text) {
        return text != null && (text.contains("家伙") || text.contains("人类") || text.contains("你这"));
    }

    public static String kin(Kin kin) {
        return switch (kin) {
            case MOTHER -> "addr_mother";
            case FATHER -> "addr_father";
            case PARTNER -> "addr_partner";
            case CHILD -> "addr_child";
            case ELDER_SIBLING -> "addr_sibling_elder";
            case YOUNGER_SIBLING -> "addr_sibling_younger";
            case LEADER -> "addr_leader";
            case BAND_BOSS -> "addr_band_boss";
        };
    }

    /** Listener variant when a child addresses a known parent directly, or {@code null} when unknown or not a parent. */
    public static String listenerKinVariant(UUID listenerId, UUID motherId, UUID fatherId, boolean knowsMother, boolean knowsFather) {
        if (listenerId == null) return null;
        if (knowsMother && listenerId.equals(motherId)) return "to_mother";
        if (knowsFather && listenerId.equals(fatherId)) return "to_father";
        return null;
    }

    /** Listener variant when a child calls out for a parent without a direct listener entity; only set when unambiguous. */
    public static String parentVariant(boolean knowsMother, boolean knowsFather) {
        if (knowsMother && !knowsFather) return "to_mother";
        if (knowsFather && !knowsMother) return "to_father";
        return null;
    }

    /**
     * Severance lines that speak of the child being driven out. Each exists per relation of that child to the speaker, as
     * {@code <base>_elder} (older than the speaker, called big sister) and {@code <base>_younger}; see {@link #sibling}.
     */
    public static final String SIBLING_SEVER_CRY = "sibling_sever_cry", SIBLING_SEVER_PROTEST = "sibling_sever_protest",
            SIBLING_STEPIN_PLEA = "sibling_stepin_plea", PARENT_STEPIN_SOOTHE = "parent_stepin_soothe";

    /** The routed event of a line about a sibling, by whether that sibling is the speaker's elder or younger sister. */
    public static String sibling(String base, Kin kin) {
        return switch (kin) {
            case ELDER_SIBLING -> base + "_elder";
            case YOUNGER_SIBLING -> base + "_younger";
            default -> throw new IllegalArgumentException("not a sibling relation: " + kin);
        };
    }

    /** Address for a predator species name ({@code remilia} / {@code flandre}); {@code null} for anything else. */
    public static String predator(String species) {
        return switch (species) {
            case "remilia" -> "addr_predator_remilia";
            case "flandre" -> "addr_predator_flandre";
            default -> null;
        };
    }

    private SpeechAddress() {}
}
