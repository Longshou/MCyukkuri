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
     * PET: the player's own pet (two rings, categories). FREE: wild, stray or house individuals (one ring, picking up on top, the gentle
     * ones clockwise from it and the rough ones the other way). OTHER: another owner's pet (one ring).
     * PENANCE: an own pet lying prone awaiting judgement (one ring). SUSPECTED: an own pet that answered a question with a denial (one ring:
     * press, scold, flick, let go); SERVING: an own pet waiting at food under the no-eating-unasked rule (allow_eat straight up). All three end with
     * {@link #FULL_WHEEL}, the way back to the full wheel until the situation changes. BOUND: fixed,
     * hung or boxed by a tool (one ring, the release first). PINNED: held by a pin (the same four, "pull out pin" first, even when also on a
     * table). CARRIED: in the player's hand (one ring; it is set down, stroked and squeezed with the mouse, {@link HandHold}, never from here).
     * DISTANT: an own pet beyond arm's
     * reach but in earshot (one ring of what can be said aloud, and its profile window to read). YARD: no pet aimed at (one ring: the greeting hail, plus the four commands when own pets are in
     * earshot; its hub is the roll call). ROLLCALL: one sector per own pet in earshot (name and bearing), each opens that pet's own wheel.
     */
    public enum Mode {
        PET(true), FREE(false), OTHER(false), PENANCE(false), SUSPECTED(false), SERVING(false), BOUND(false), PINNED(false), CARRIED(false), DISTANT(false), YARD(false), ROLLCALL(false);

        /** Two rings: the inner ring only opens a category, the outer ring holds the actions. Otherwise one ring of direct actions. */
        public final boolean categories;
        Mode(boolean categories) { this.categories = categories; }
    }

    /** The wheel entry that swaps a situation wheel (penance, denial) for the full own-pet wheel; a navigation key like the profile, never a care action. */
    public static final String FULL_WHEEL = "full_wheel";

    /**
     * The action a click on this wheel key runs now: the design's one 滚动·放倒 item lays a standing pet down and rolls one this player
     * already holds on its back. Every other key runs its own action. The key and its icon stay; the label names what the click does.
     *
     * @param onItsBack the pet lies on its back in this player's hold (laid down, or lying on command)
     */
    public static String actsAs(String key, boolean onItsBack) {
        return key.equals("lay_down") && onItsBack ? "roll" : key;
    }

    public record Group(String key, List<String> actions) {}

    /** The pet's own state, never the world: these refusals leave the button clickable and the pet answers on screen. */
    private static final Set<String> PET_STATE = Set.of("fear", "panic", "occupied", "leisure", "throttle", "unheard");

    private static final List<Group> PET = List.of(
            new Group("warm", List.of("rub", "lift", "praise")),
            new Group("talk", List.of("ask", "ask_good", "question", "decline_event")),
            new Group("command", List.of("cmd_come", "cmd_follow", "cmd_stay", "cmd_point", "cmd_nest", "allow_eat")),
            new Group("wear", List.of("unwrap", "remove_raincoat", "take_accessory", "remove_badge")),
            new Group("discipline", List.of("cold", "flick", "dislike", "lay_down")),
            new Group("play", List.of("sing", "exercise", "lie_command", "show_rump")));
    private static final List<Group> FREE = single("lift", "rub", "sing", "adopt", "decline_event", WheelService.PROFILE,
            "unwrap", "take_accessory", "remove_badge", "lay_down", "flick", "cold");
    private static final List<Group> OTHER = single("rub", WheelService.PROFILE);
    private static final List<Group> PENANCE = single("rub", "cold", "flick", "cmd_nest", "remove_badge", FULL_WHEEL);
    private static final List<Group> SUSPECTED = single("question", "cold", "flick", "rub", FULL_WHEEL);
    private static final List<Group> SERVING = single("allow_eat", "cold", "flick", FULL_WHEEL);
    private static final List<Group> BOUND = single("release", "cold", "flick", "take_accessory");
    private static final List<Group> CARRIED = single("praise", WheelService.PROFILE, "unwrap", "remove_raincoat", "take_accessory", "flick", "cold");
    private static final List<Group> DISTANT = single("cmd_come", "cmd_follow", "cmd_nest", "cold", "cmd_stay", "question", WheelService.PROFILE);
    private static final List<Group> YARD = single(WheelService.HAIL, "cmd_come", "cmd_follow", "cmd_nest", "cmd_stay");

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
            case SERVING -> SERVING;
            case BOUND, PINNED -> BOUND;
            case CARRIED -> CARRIED;
            case DISTANT -> DISTANT;
            case YARD -> YARD;
            case ROLLCALL -> List.of(); // one sector per pet in earshot, made by the server (WheelService.rollCall)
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
        if (mode == Mode.YARD && !key.equals(WheelService.HAIL)) return key + ".all";
        if (mode == Mode.PENANCE && key.equals("cmd_nest")) return "cmd_nest.penance";
        if (mode == Mode.PENANCE && key.equals("remove_badge")) return "remove_badge.penance";
        if (mode == Mode.PINNED && key.equals("release")) return "release.pin";
        return key;
    }
}
