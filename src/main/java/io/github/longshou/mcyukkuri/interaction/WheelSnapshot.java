package io.github.longshou.mcyukkuri.interaction;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * What the server tells one player's client about one wheel: the mode and, in layout order, every action that applies with the
 * reason it is greyed (empty when it can be clicked). Actions that do not apply are not in it. Pure data.
 */
public record WheelSnapshot(CareWheel.Mode mode, List<Entry> entries) {
    /**
     * An empty reason means clickable; {@code label} is the server's own text for a roll-call sector (a bearing mark) or, on an item whose action
     * follows the pet's state, the action key a click runs now ({@link CareWheel#actsAs}), empty for every other entry; {@code running} marks
     * the command the pet is under (choosing it again calls it again; the use button on the pet ends it, {@link HandHold}).
     */
    public record Entry(String key, String reason, String label, boolean running) {
        public Entry(String key, String reason, String label) { this(key, reason, label, false); }
        public Entry(String key, String reason) { this(key, reason, ""); }
        public boolean enabled() { return reason.isEmpty(); }
    }

    /** One category as the client draws it: the entries of a layout group that apply. */
    public record View(String key, List<Entry> entries) {}

    /**
     * @param applies  false hides the action (it does not apply to this individual now)
     * @param refusal  the dispatch's refusal, null when nothing stops it; the pet's own state never greys
     */
    public static WheelSnapshot build(CareWheel.Mode mode, Predicate<String> applies, Function<String, String> refusal) {
        return build(mode, applies, refusal, key -> "", key -> false);
    }

    /**
     * @param variant the action key a click on the entry runs now when it is not the entry's own ({@link CareWheel#actsAs}), empty otherwise
     * @param running whether the pet is under this very command
     */
    public static WheelSnapshot build(CareWheel.Mode mode, Predicate<String> applies, Function<String, String> refusal, Function<String, String> variant,
            Predicate<String> running) {
        var entries = new ArrayList<Entry>();
        for (var group : CareWheel.groups(mode)) {
            for (String key : group.actions()) {
                if (!applies.test(key)) continue;
                String reason = refusal.apply(key);
                entries.add(new Entry(key, reason == null || CareWheel.petState(reason) ? "" : reason, variant.apply(key), running.test(key)));
            }
        }
        return new WheelSnapshot(mode, List.copyOf(entries));
    }

    /** The layout filled with this snapshot, categories with nothing left dropped. */
    public List<View> views() {
        var views = new ArrayList<View>();
        if (mode == CareWheel.Mode.ROLLCALL) {
            for (var entry : entries) views.add(new View(entry.key(), List.of(entry)));
            return views;
        }
        for (var group : CareWheel.groups(mode)) {
            var present = entries.stream().filter(entry -> group.actions().contains(entry.key())).toList();
            if (!present.isEmpty()) views.add(new View(group.key(), present));
        }
        return views;
    }
}
