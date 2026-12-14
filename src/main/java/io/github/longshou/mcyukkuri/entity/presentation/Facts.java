package io.github.longshou.mcyukkuri.entity.presentation;

import com.google.gson.JsonObject;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.world.entity.Entity;

/**
 * What the body knows about the moment of a performance, in the selector's fixed vocabulary: capability tags, growth stage,
 * body state, stat band, whether the event was witnessed, and the relation to the one it answers. The line is a dialogue event,
 * separate from the performance id, and the listener is who it is addressed to. {@code onSpoken} is an optional outcome of that
 * line, called when the presentation's own speech actually resolves. {@code priority} is the speech priority floor of that line
 * (an address to a parent keeps its turn ahead of ambient chatter).
 */
public record Facts(String line, Entity listener, String stage, String state, String band, Boolean witnessed, String relation,
                    Set<String> capabilities, Consumer<Boolean> onSpoken, int priority) {
    public static Facts of(String line) {
        return new Facts(line, null, "", "", "", null, "", Set.of(), null, 0);
    }
    public Facts to(Entity listener) {
        return new Facts(line, listener, stage, state, band, witnessed, relation, capabilities, onSpoken, priority);
    }
    public Facts stage(String stage) {
        return new Facts(line, listener, stage, state, band, witnessed, relation, capabilities, onSpoken, priority);
    }
    public Facts state(String state) {
        return new Facts(line, listener, stage, state, band, witnessed, relation, capabilities, onSpoken, priority);
    }
    public Facts band(String band) {
        return new Facts(line, listener, stage, state, band, witnessed, relation, capabilities, onSpoken, priority);
    }
    /** How the body stands to the one the event happened to ({@link Performances#relation}): a witness row scales by it (G3, P1). */
    public Facts relation(String relation) {
        return new Facts(line, listener, stage, state, band, witnessed, relation, capabilities, onSpoken, priority);
    }
    /** Be told whether the performance's line was spoken when it resolves; a line the body never gets to say reports false. */
    public Facts whenSpoken(Consumer<Boolean> onSpoken) {
        return new Facts(line, listener, stage, state, band, witnessed, relation, capabilities, onSpoken, priority);
    }
    /** The speech priority floor of the performance's line (0 when not given). */
    public Facts priority(int priority) {
        return new Facts(line, listener, stage, state, band, witnessed, relation, capabilities, onSpoken, priority);
    }
    /** Whether {@code when} of a row selects this body: every condition it names must be one of the facts above. */
    public boolean matches(JsonObject when) {
        for (var condition : when.entrySet()) {
            String want = condition.getValue().getAsString();
            boolean match = switch (condition.getKey()) {
                case "stage" -> stage.equals(want);
                case "state" -> state.equals(want);
                case "band" -> band.equals(want);
                case "witnessed" -> witnessed != null && witnessed == Boolean.parseBoolean(want);
                case "relation" -> relation.equals(want);
                case "capability" -> capabilities.contains(want);
                default -> throw new IllegalArgumentException("Unknown fact " + condition.getKey());
            };
            if (!match) return false;
        }
        return true;
    }
}
