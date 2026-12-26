package io.github.longshou.mcyukkuri.motor;

/** The behaviour that requested the current action (a Goal wrapper switches {@link #active()} in start/stop); it lives in {@code motor/} because {@link BodyDriver} needs it. */
public interface MotorOwner {
    String ownerId();

    boolean active();

    /** A cosmetic act: it runs while active, and any other owner that asks for the body replaces it. */
    default boolean yields() { return false; }

    /** Still active by its own word, but nobody has driven it for a while: whoever ran the errand went on with something else without
     *  ending it. A walk it left behind must not steer the feet against the one the body is on now. */
    default boolean dropped() { return false; }

    /** Observe the real result, even if the goal stopped during a short uninterruptible action. Never starts another action. */
    default void finished(Action action, Outcome outcome) {}
}
