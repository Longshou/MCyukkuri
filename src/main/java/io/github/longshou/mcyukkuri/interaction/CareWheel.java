package io.github.longshou.mcyukkuri.interaction;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * The care wheel's layout: which actions the wheel offers whom and under which category. Pure data over action keys
 * ({@link CareAction#key()}), shared by the server (what to offer) and the client (how to lay it out), so adding a category or an
 * action later is one line here.
 *
 * <p>Three tiers decide what the player sees (docs/features/pets-and-shop.md): an action that does not apply to this individual is
 * hidden; one that is physically out of reach or impossible is shown greyed with its reason; one that only the pet's own state
 * (cooldown, fear, sleep, sulking) holds back is always clickable and the pet answers visibly.
 */
public final class CareWheel {
    /**
     * PET: the player's own pet (two rings, categories). FREE: wild, stray or house individuals. OTHER: another owner's pet.
     * PENANCE: an own pet lying prone awaiting judgement (one ring). SUSPECTED: an own pet that answered a question with a denial (one ring:
     * press, scold, flick, let go). BOUND: held, hung, boxed, carried or gripped (one ring, the release).
     */
    public enum Mode {
        PET(true), FREE(true), OTHER(true), PENANCE(false), SUSPECTED(false), BOUND(false);

        /** Two rings: the inner ring only opens a category, the outer ring holds the actions. Otherwise one ring of direct actions. */
        public final boolean categories;
        Mode(boolean categories) { this.categories = categories; }
    }

    public record Group(String key, List<String> actions) {}

    /** The pet's own state, never the world: these refusals leave the button clickable and the pet answers on screen. */
    private static final Set<String> PET_STATE = Set.of("fear", "occupied", "leisure", "throttle");

    private static final List<Group> PET = List.of(
            new Group("warm", List.of("rub", "praise", "lift")),
            new Group("talk", List.of("ask", "ask_good", "question", "decline_event")),
            new Group("discipline", List.of("cold", "flick", "strike", "dislike", "grip", "roll", "lay_down")),
            new Group("play", List.of("sing", "exercise", "lie_command", "show_rump")),
            new Group("care", List.of("remove_badge", "take_accessory", "unwrap", "release", "abandon")));
    private static final List<Group> FREE = List.of(
            new Group("gentle", List.of("rub", "lift", "sing")),
            new Group("rough", List.of("cold", "decline_event", "flick", "strike", "grip", "roll", "lay_down")),
            new Group("adopt", List.of("adopt")),
            new Group("ornament", List.of("take_accessory", "remove_badge", "release")));
    private static final List<Group> OTHER = List.of(new Group("contact", List.of("rub", "release")));
    private static final List<Group> PENANCE = single("rub", "cold", "flick");
    private static final List<Group> SUSPECTED = single("question", "cold", "flick", "rub");
    private static final List<Group> BOUND = single("release");

    private CareWheel() {}

    private static List<Group> single(String... keys) {
        return Arrays.stream(keys).map(key -> new Group(key, List.of(key))).toList();
    }

    public static List<Group> groups(Mode mode) {
        return switch (mode) {
            case PET -> PET;
            case FREE -> FREE;
            case OTHER -> OTHER;
            case PENANCE -> PENANCE;
            case SUSPECTED -> SUSPECTED;
            case BOUND -> BOUND;
        };
    }

    /** Whether the wheel offers this action key to this kind of individual (PET, FREE or OTHER); the server rechecks every click. */
    public static boolean offers(Mode role, String key) {
        for (var group : groups(role)) if (group.actions().contains(key)) return true;
        return false;
    }

    /** Whether a refusal comes from the pet's own state (always clickable, the pet answers) rather than from the world (greyed with its reason). */
    public static boolean petState(String reason) { return PET_STATE.contains(reason); }

    /** The label of an action in a wheel: most are the action's own name; a few read differently for whom they are meant. */
    public static String labelKey(Mode mode, String key) {
        if (mode == Mode.PENANCE && key.equals("rub")) return "rub.forgive";
        if (mode == Mode.SUSPECTED && key.equals("rub")) return "rub.letgo";
        if (mode == Mode.SUSPECTED && key.equals("question")) return "question.press";
        if (mode == Mode.FREE && key.equals("cold")) return "cold.free";
        return key;
    }
}
