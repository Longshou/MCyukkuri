package io.github.longshou.mcyukkuri.entity.presentation;

import com.google.gson.JsonObject;
import java.util.Set;
import net.minecraft.world.entity.Entity;

/**
 * What the body knows about the moment of a performance, in the selector's fixed vocabulary: capability tags, growth stage,
 * body state, stat band, whether the event was witnessed, and the relation to the one it answers. The line is a dialogue event,
 * separate from the performance id, and the listener is who it is addressed to.
 */
public record Facts(String line, Entity listener, String stage, String state, String band, Boolean witnessed, String relation,
                    Set<String> capabilities) {
    public static Facts of(String line) {
        return new Facts(line, null, "", "", "", null, "", Set.of());
    }
    public Facts to(Entity listener) {
        return new Facts(line, listener, stage, state, band, witnessed, relation, capabilities);
    }
    public Facts stage(String stage) {
        return new Facts(line, listener, stage, state, band, witnessed, relation, capabilities);
    }
    public Facts state(String state) {
        return new Facts(line, listener, stage, state, band, witnessed, relation, capabilities);
    }
    public Facts band(String band) {
        return new Facts(line, listener, stage, state, band, witnessed, relation, capabilities);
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
