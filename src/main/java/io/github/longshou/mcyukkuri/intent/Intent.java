package io.github.longshou.mcyukkuri.intent;

import java.util.List;
import net.minecraft.world.phys.Vec3;

/** The result a behaviour wants to be true. Read-only in every method: satisfaction is a physical fact, a deadline is absolute, and the method order may come from data. */
public interface Intent {
    /** Lower-case with underscores, e.g. {@code fetch}, {@code get_onto}. */
    String id();

    /** Pure: reads the facts (Attach, Occupancy, position) and never moves anything. */
    boolean satisfied();

    /** Absolute game tick by which the result is worth nothing any more; {@link Long#MAX_VALUE} for one that only its own actions end,
     *  as a walk ends by arriving or by coming no nearer. */
    default long deadline() { return Long.MAX_VALUE; }

    /** Ordered; the first applicable, not-excluded method is tried. */
    List<Method> methods();

    default Commitment commitment() { return Commitment.NONE; }

    /** Pure completion ratio in {@code [0, 1]} feeding {@link DriveMath.Hold} so nearly-finished work resists ordinary interruptions. */
    default double progress() { return 0; }

    /** Live eligibility, pure: false once its own domain rules the result unwanted on the present facts (a departure while labour is
     *  due ashore). The owner then ends it at the next interruptible boundary, as an interruption and never a failure. */
    default boolean valid() { return true; }

    /** Pure: the world facts (target stand, host, blocking bodies) a failed method of this intent is keyed on; null falls back to the
     *  runner's outer target or this body's own position, vehicle and nearby bodies. */
    default IntentRunner.Target worldFacts() { return null; }

    /** Whether this intent, rather than the general water-escape goal, currently owns the body's movement in water. */
    default boolean ownsBodyInWater() { return false; }

    /** Called once by the {@link IntentRunner} when this intent ends, whatever the result: the one place a domain rule can leave the world consistent again, e.g. a held carry. */
    default void ended(IntentRunner.Result result) {}
}
