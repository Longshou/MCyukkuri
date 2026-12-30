package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * What each form struggles with (the table 挣扎用自己的器官 of standards/yukkuri-library/BRAID.md). A form that is not in the table has no organ
 * for it and struggles with its body alone. Hair is hair: the bones {@code hand_left} and {@code hand_right} carry a braid or a lock only where
 * the table says so, on every other form they are loose side hair that follows the head.
 */
public final class StruggleOrgans {
    public enum Kind {
        /** Marisa's one plait. */
        BRAID,
        /** Reimu's lock with the paper cuff, which she uses as a hand. */
        SIDEBURN,
        /** Patchouli's long heavy cheek lock. */
        CHEEK_LOCK,
        /** One of Chen's two tails. */
        TAIL,
        /** One of Chen's ears: pressed flat, it only quivers. */
        EAR,
        /** A predator's wing, one stiff piece on its joint. */
        WING;
        /** A strand hangs from the head by its own weight. */
        public boolean strand() { return this == BRAID || this == SIDEBURN || this == CHEEK_LOCK; }
    }
    /** One organ: its bone at the body. */
    public record Organ(Kind kind, String root) {}

    private static final List<Organ> BRAID = List.of(new Organ(Kind.BRAID, "hand_right"));
    private static final List<Organ> SIDEBURNS = pair(Kind.SIDEBURN, "hand_");
    private static final List<Organ> TAILS = new ArrayList<>(pair(Kind.TAIL, "chen_tail_"));
    static { TAILS.addAll(pair(Kind.EAR, "chen_ear_")); }
    private static final List<Organ> WINGS = pair(Kind.WING, "predator_wing_");
    private static final Map<String, List<Organ>> FORMS = Map.ofEntries(
            Map.entry("marisa", BRAID), Map.entry("marisa_face", BRAID), Map.entry("marisa_tsumuri", BRAID),
            Map.entry("marisa_kotatsu", BRAID), Map.entry("marisa_bean", BRAID), Map.entry("house_marisa", BRAID),
            Map.entry("reimu", SIDEBURNS), Map.entry("reimu_face", SIDEBURNS), Map.entry("reimu_deibu", SIDEBURNS),
            Map.entry("patchouli", pair(Kind.CHEEK_LOCK, "hand_")),
            Map.entry("chen", TAILS), Map.entry("chen_longtail", TAILS), Map.entry("chen_roundtail", TAILS),
            Map.entry("remilia", WINGS), Map.entry("flandre", WINGS));

    private StruggleOrgans() {}
    private static List<Organ> pair(Kind kind, String root) { return List.of(new Organ(kind, root + "left"), new Organ(kind, root + "right")); }

    public static List<Organ> of(String form) { return FORMS.getOrDefault(form, List.of()); }
}
