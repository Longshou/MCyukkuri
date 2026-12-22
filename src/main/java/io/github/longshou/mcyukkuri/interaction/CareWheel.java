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
     * press, scold, flick, let go); both end with {@link #FULL_WHEEL}, the way back to the full wheel until the verdict changes. GRIPPED: held
     * hard in the player's hand (one ring: let go on top, scold, flick, take an ornament off). BOUND: fixed, hung or boxed (the same
     * four, the release first). PINNED: held by a pin (the same four, "pull out pin" first, even when also on a table). CARRIED: lifted gently (put down, rub, praise, scold). DISTANT: an own pet beyond arm's
     * reach but in earshot (one ring of what can be said aloud, and its profile window to read). YARD: no pet aimed at (one ring: the four commands to every own pet in
     * earshot; its hub is the roll call). ROLLCALL: one sector per own pet in earshot (name and bearing), each opens that pet's own wheel.
     */
    public enum Mode {
        PET(true), FREE(true), OTHER(true), PENANCE(false), SUSPECTED(false), GRIPPED(false), BOUND(false), PINNED(false), CARRIED(false), DISTANT(false), YARD(false), ROLLCALL(false);

        /** Two rings: the inner ring only opens a category, the outer ring holds the actions. Otherwise one ring of direct actions. */
        public final boolean categories;
        Mode(boolean categories) { this.categories = categories; }
    }

    /** The wheel entry that swaps a situation wheel (penance, denial) for the full own-pet wheel; a navigation key like the profile, never a care action. */
    public static final String FULL_WHEEL = "full_wheel";

    /** Whether this key is a toggle (the command it gives is also the one it lifts). */
    public static boolean toggles(String key) { return key.equals("cmd_follow") || key.equals("cmd_stay"); }

    /**
     * The action a click on this wheel key runs now, for the items whose action follows the pet's state: 跟着我 / 待在原地 on a pet under that
     * very command lift it ({@code cmd_free}, 可以动了); the design's one 滚动·放倒 item lays a standing pet down and rolls one this player
     * already holds on its back. Every other key runs its own action. The key and its icon stay; the label names what the click does.
     *
     * @param command   the command key the pet is under ({@code cmd_follow}, ...), null when none
     * @param onItsBack the pet lies on its back in this player's hold (laid down, or lying on command)
     */
    public static String actsAs(String key, String command, boolean onItsBack) {
        if (toggles(key) && key.equals(command)) return "cmd_free";
        if (key.equals("lay_down") && onItsBack) return "roll";
        return key;
    }

    public record Group(String key, List<String> actions) {}

    /** The pet's own state, never the world: these refusals leave the button clickable and the pet answers on screen. */
    private static final Set<String> PET_STATE = Set.of("fear", "panic", "occupied", "leisure", "throttle", "unheard");

    private static final List<Group> PET = List.of(
            new Group("warm", List.of("rub", "praise", "lift")),
            new Group("talk", List.of("ask", "ask_good", "question", "decline_event")),
            new Group("discipline", List.of("cold", "flick", "strike", "dislike", "grip", "lay_down")),
            new Group("command", List.of("cmd_come", "cmd_follow", "cmd_stay", "cmd_nest")),
            new Group("play", List.of("sing", "exercise", "lie_command", "show_rump")),
            new Group("care", List.of("remove_badge", "take_accessory", "unwrap", "release", "abandon")));
    private static final List<Group> FREE = List.of(
            new Group("gentle", List.of("rub", "lift", "sing")),
            new Group("rough", List.of("cold", "decline_event", "flick", "strike", "grip", "lay_down")),
            new Group("adopt", List.of("adopt")),
            new Group("ornament", List.of("take_accessory", "remove_badge", "release")));
    private static final List<Group> OTHER = List.of(new Group("contact", List.of("rub", "release")));
    private static final List<Group> PENANCE = single("rub", "cold", "flick", "cmd_nest", FULL_WHEEL);
    private static final List<Group> SUSPECTED = single("question", "cold", "flick", "rub", FULL_WHEEL);
    private static final List<Group> GRIPPED = single("release", "cold", "flick", "take_accessory");
    private static final List<Group> CARRIED = single("release", "rub", "praise", "cold");
    private static final List<Group> DISTANT = single("cmd_come", "cmd_follow", "cmd_nest", "cold", "cmd_stay", "question", WheelService.PROFILE);
    private static final List<Group> YARD = single("cmd_come", "cmd_follow", "cmd_nest", "cmd_stay");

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
            case GRIPPED, BOUND, PINNED -> GRIPPED;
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
        if (mode == Mode.YARD) return key + ".all";
        if (mode == Mode.PENANCE && key.equals("cmd_nest")) return "cmd_nest.penance";
        if (mode == Mode.GRIPPED && key.equals("release")) return "release.grip";
        if (mode == Mode.PINNED && key.equals("release")) return "release.pin";
        if (mode == Mode.CARRIED && key.equals("release")) return "release.carried";
        return key;
    }
}
