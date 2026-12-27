package io.github.longshou.mcyukkuri.motor;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;

/** One body execution. Only {@link Motor} writes a body, and only {@link BodyDriver} starts an action. */
public interface Action {
    /** Lower-case with underscores; used by logs, the sync slot and Behaviors. */
    String id();

    /** Pure: may this body do it now? No side effects, no movement. */
    Feasibility check(YukkuriEntity body);

    void start(YukkuriEntity body);

    /** Physical host crossed by this action, including an arrival or departure in flight. */
    default SurfaceHost host() { return null; }

    /** The current execution holds the body in flight, including a composed hop aboard a host. */
    default boolean airborne() { return false; }

    /** Called from {@link BodyDriver#tickTravel}; every tick until it returns an {@link Outcome}. */
    Progress tick(YukkuriEntity body);

    /** Whether another request may end it now; most actions can be let go of at any tick. */
    default boolean interruptible() { return true; }

    /** Ticks until the body stands level again; 0 while it does. A body tipped out of its upright stance is all this action's: nothing else
     *  may begin, no word is said and no other face shows until then; only what hits it and a fresh {@link #blow} break in. */
    default int tipped() { return 0; }

    /** The face it wears while it is {@link #tipped}, "" for the clip's own. */
    default String look() { return ""; }

    /** The body does not do this but has it done to it: it also takes a body that is still tipped by the blow before. */
    default boolean blow() { return false; }

    /** A brief self-ending physical beat (a small hop, pose gesture, leap): another owner waits for it instead of counting a refusal as failure. */
    default boolean brief() { return false; }

    /** Keep the physical state ({@link BodyDriver} then settles it); never roll back, re-seat or teleport. */
    default void abort(YukkuriEntity body, String why) {}

    /** The driver's final outcome, including watchdog stops and interruptions, for this execution only. */
    default void finished(YukkuriEntity body, Outcome outcome) {}

    /** The clip it plays; nothing for an action that animates nothing. */
    default MotionPose pose() { return MotionPose.NONE; }

    /** The beat this execution is running to move her held stack out of a part it needs (or back), or null. */
    default HeldMove heldMove() { return null; }

    /** Entity whose displacement paces the clip; 0 uses the body or its vehicle. Display only. */
    default int motionSource() { return 0; }

    /** Extra fields for the {@code [action] start} line; empty when the action has none to add. */
    default String startDetail() { return ""; }

    /** Extra fields for the {@code [action] end} line; empty when the action has none to add. */
    default String endDetail(Outcome outcome) { return ""; }

    /** Watchdog window in ticks: {@code metric} must drop by {@link #progressEpsilon()} within this many ticks. */
    default int progressWindow() { return 40; }

    default double progressEpsilon() { return 0.05; }
}
