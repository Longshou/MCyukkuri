package io.github.longshou.mcyukkuri.dialogue;

import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Ordered dialogue variant preferences derived from temperament, identity, emotion and species. */
public final class DialogueStyle {
    /**
     * Situational and cognitive variants that must only be picked when the matching condition holds
     * (never admitted as an arbitrary fallback once unconditional lines have been spoken).
     */
    public static final Set<String> STATE_VARIANTS = Set.of(
            "hurt_bad", "with_young", "again", "deibu",
            "to_human", "to_peer", "to_predator", "to_kin", "to_mother", "to_father", "to_mate",
            "clever", "simple");

    /** Tempers and owner names that colour a line without changing what it says. */
    private static final Set<String> TEMPERS = Set.of(
            "warm", "polite", "timid", "cocky", "proud", "welcoming", "fond", "clever", "simple", "pet", "wild", "stray",
            "owner_bro", "owner_sis", "owner_master");

    private static final Set<String> STANCES = Set.of("insolent", "careful", "wary", "hostile");

    /** Whether the chain holds a settled stance against the listener: such a speaker never slips into the plain friendly lines early. */
    static boolean takesStance(List<String> order) { return order.stream().anyMatch(STANCES::contains); }

    /**
     * Whether few lines of {@code style} may be joined by the next styles of the chain; what is happening right now
     * ({@code hurt_bad}, {@code again}, whom it speaks to) keeps to its own lines.
     */
    static boolean sharesTurn(String style) {
        int cut = style.startsWith("pet_") || style.startsWith("wild_") || style.startsWith("stray_") ? style.indexOf('_') + 1 : 0;
        return TEMPERS.contains(style.substring(cut));
    }

    public static List<String> preferences(Temperament t, Identity identity, boolean subdued, boolean joy, boolean angry,
                                           float unease, String species) {
        boolean isTimid = !angry && (subdued || unease >= 55f || t.is(Gate.TIMID));
        boolean isCocky = (!subdued || angry) && unease < 65f && (t.cocky() >= 0.60 || (t.is(Gate.HARSH) && t.is(Gate.BOLDISH)));
        boolean isPolite = !subdued && !angry && !isCocky
                && ((identity.companion() && (t.is(Gate.CLEVER) || t.is(Gate.PATIENT) || "patchouli".equals(species)))
                || ("patchouli".equals(species) && t.is(Gate.CLEVER) && !t.is(Gate.HARSH)));
        boolean isWarm = !subdued && !angry && !isCocky && t.is(Gate.WARM) && !t.is(Gate.HARSH);
        boolean isProud = joy || (!isTimid && (angry || (t.is(Gate.BOLD) && unease < 40f)));
        String idTag = identityTag(identity);

        Set<String> order = new LinkedHashSet<>();
        if (isTimid) {
            addTagged(order, idTag, "timid");
            if (isPolite) order.add("polite");
        } else if (isCocky) {
            addTagged(order, idTag, "cocky");
            addTagged(order, idTag, "proud");
        } else if (isPolite) {
            addTagged(order, idTag, "polite");
            if (isWarm) order.add("warm");
            if (joy) order.add("proud");
        } else if (isWarm) {
            addTagged(order, idTag, "warm");
            if (joy) order.add("proud");
        } else if (isProud) {
            addTagged(order, idTag, "proud");
        }
        if (idTag != null) order.add(idTag);
        order.add("plain");
        return List.copyOf(new ArrayList<>(order));
    }

    /**
     * Preference chain built from an already-settled {@link io.github.longshou.mcyukkuri.social.Disposition.Tone} id so dialogue
     * follows the exact same tone that selected the presentation row instead of re-deriving one independently.
     */
    public static List<String> forTone(String tone, Identity identity) {
        String idTag = identityTag(identity);
        Set<String> order = new LinkedHashSet<>();
        switch (tone) {
            case "welcoming" -> {
                addTagged(order, idTag, "welcoming");
                addTagged(order, idTag, "warm");
                order.add("polite");
            }
            case "polite" -> {
                addTagged(order, idTag, "polite");
                order.add("warm");
            }
            case "timid" -> addTagged(order, idTag, "timid");
            case "proud" -> addTagged(order, idTag, "proud");
            case "insolent" -> {
                addTagged(order, idTag, "insolent");
                addTagged(order, idTag, "cocky");
                addTagged(order, idTag, "proud");
            }
            case "careful" -> {
                addTagged(order, idTag, "careful");
                order.add("wary");
                addTagged(order, idTag, "timid");
            }
            default -> addTagged(order, idTag, tone);
        }
        if (idTag != null) order.add(idTag);
        order.add("plain");
        return List.copyOf(new ArrayList<>(order));
    }

    /** Legacy 3-style helper preserved for movement/claim callers. */
    public static String legacy(boolean subdued, boolean joy, Temperament t, float unease) {
        if (subdued) return "timid";
        if (joy) return "proud";
        if (unease >= 55f || t.is(Gate.TIMID)) return "timid";
        if (t.is(Gate.BOLD) && unease < 40f) return "proud";
        return "plain";
    }

    /**
     * Enriches an existing preference chain with situational context (injury, repeat, young nearby,
     * listener kind) and cognitive temper tags ({@code clever} / {@code simple}).
     * Situational tags precede {@code base} so listeners hear what matters right now first;
     * {@code clever}/{@code simple} sit after the temper tags and before identity/{@code plain}.
     */
    public static List<String> withContext(List<String> base, Temperament t, boolean badlyHurt, boolean again,
                                           boolean withYoung, String other) {
        Set<String> out = new LinkedHashSet<>();
        if (badlyHurt) out.add("hurt_bad");
        if (withYoung) out.add("with_young");
        if (again) out.add("again");
        if (other != null && STATE_VARIANTS.contains(other)) {
            out.add(other);
            if ("to_mother".equals(other) || "to_father".equals(other)) out.add("to_kin");
        }
        String cog = t == null ? null : t.is(Gate.CLEVER) ? "clever" : t.intelligence() <= 35 ? "simple" : null;
        boolean inserted = false;
        for (String s : base) {
            if (!inserted && cog != null && ("wild".equals(s) || "pet".equals(s) || "stray".equals(s) || "plain".equals(s))) {
                out.add(cog);
                inserted = true;
            }
            out.add(s);
        }
        if (!inserted && cog != null) out.add(cog);
        return List.copyOf(new ArrayList<>(out));
    }

    /**
     * Prepends the owner-relation variant to an existing preference chain when addressing the owner:
     * {@code OWNER_HOSTILE} unlocks {@code "hostile"} (the only path to harsh owner-address lines);
     * {@code OWNER_WARY} prefers {@code "wary"}; {@code OWNER_FOND} prefers {@code "fond"}.
     * When not addressing the owner, {@code pet} / {@code pet_*} tags are stripped so owner-address lines never leak to peers or strangers.
     */
    public static List<String> forRelation(List<String> base, SpeechAddress.HumanRelation relation) {
        return forRelation(base, relation, null, false);
    }

    /**
     * Same as {@link #forRelation(List, SpeechAddress.HumanRelation)}, also unlocking this pet's single chosen
     * {@link SpeechAddress.OwnerTerm} variant ({@code owner_bro} / {@code owner_sis} / {@code owner_master})
     * when addressing its owner as {@code OWNER_FOND} or {@code OWNER_WARY}. Non-owner and hostile paths never unlock it.
     */
    public static List<String> forRelation(List<String> base, SpeechAddress.HumanRelation relation,
                                           SpeechAddress.OwnerTerm ownerTerm) {
        return forRelation(base, relation, ownerTerm, false);
    }

    /**
     * Relation- and owner-term-aware variant preference chain.
     * When {@code beatSpecific} is true (the caller picked an explicit face/action beat like {@code glad} or {@code stiff}),
     * only the compound {@code <beat>_<termTag>} variant is placed ahead of {@code <beat>} so the face and spoken line
     * never disagree; for general events, {@code <termTag>} is placed ahead of {@code fond}/{@code wary} so pets with
     * a chosen owner form actually use it.
     */
    public static List<String> forRelation(List<String> base, SpeechAddress.HumanRelation relation,
                                           SpeechAddress.OwnerTerm ownerTerm, boolean beatSpecific) {
        if (relation == null || !relation.owner()) {
            boolean hasGated = false;
            for (String style : base) {
                if ("pet".equals(style) || style.startsWith("pet_") || SpeechAddress.isOwnerTermVariant(style)) {
                    hasGated = true;
                    break;
                }
            }
            if (!hasGated) return base;
            List<String> out = new ArrayList<>(base.size());
            for (String style : base) {
                if (!"pet".equals(style) && !style.startsWith("pet_") && !SpeechAddress.isOwnerTermVariant(style)) out.add(style);
            }
            return List.copyOf(out);
        }
        String tag = switch (relation) {
            case OWNER_HOSTILE -> "hostile";
            case OWNER_WARY -> "wary";
            case OWNER_FOND -> "fond";
            default -> null;
        };
        if (tag == null) return base;
        String termTag = relation != SpeechAddress.HumanRelation.OWNER_HOSTILE && ownerTerm != null
                ? ownerTerm.variant() : null;
        List<String> out = new ArrayList<>(base.size() + (termTag == null ? 1 : 2));
        if (beatSpecific && !base.isEmpty()) {
            String beat = base.getFirst();
            if ("plain".equals(beat)) {
                if (termTag != null) out.add(termTag);
                out.add(tag);
            } else if (relation == SpeechAddress.HumanRelation.OWNER_HOSTILE) {
                out.add(tag);
                if (!tag.equals(beat) && !SpeechAddress.isOwnerTermVariant(beat)) out.add(beat);
            } else {
                if (termTag != null && !SpeechAddress.isOwnerTermVariant(beat)) out.add(beat + "_" + termTag);
                if (!tag.equals(beat) && !SpeechAddress.isOwnerTermVariant(beat)) out.add(beat);
                out.add(tag);
            }
        } else {
            if (termTag != null && !termTag.equals(tag)) out.add(termTag);
            out.add(tag);
        }
        for (String style : base) {
            if (!out.contains(style) && !SpeechAddress.isOwnerTermVariant(style)) out.add(style);
        }
        return List.copyOf(out);
    }

    private static String identityTag(Identity identity) {
        if (identity == null) return null;
        if (identity.companion() || identity == Identity.OWNED) return "pet";
        if (identity == Identity.STRAY) return "stray";
        if (identity.wild()) return "wild";
        return null;
    }

    private static void addTagged(Set<String> order, String idTag, String style) {
        if (idTag != null) order.add(idTag + "_" + style);
        order.add(style);
    }

    private DialogueStyle() {}
}
