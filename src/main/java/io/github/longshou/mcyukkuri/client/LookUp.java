package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;

/**
 * A body has no neck: to look up at somebody taller close by it leans its whole face back, on its hind edge. The lean follows the look the
 * server has already given it (the pitch of its head), comes and goes softly and leaves room for a clip that tips the body itself.
 */
final class LookUp {
    /**
     * The farthest it leans back. More than the 12 degrees an authored clip may tip a body: from a standing person's eyes a body at its feet shows
     * nothing but hair below that, and what its face says is lost (the hand sketch the user was pleased with leans up to 28).
     */
    static final float MOST = 26;
    /** Degrees of upward look at which the lean begins and at which it is full (about five and two blocks from a grown person's eyes). */
    private static final float FROM = 13, FULL = 30;
    /** The share of what is left it makes in one tick. */
    private static final float EASE = .28f;

    private static final class Lean {
        double time;
        float degrees;
    }
    private static final Map<YukkuriEntity, Lean> LEANS = new WeakHashMap<>();

    private LookUp() {}

    /** The farthest a hand tips what it holds toward the eyes above it. */
    private static final float HELD = 55;

    /** Hands tip a held body until its face is square to the eyes of the one who holds it; on its way down it comes upright again. */
    private static float toHolder(YukkuriEntity body, float partial) {
        if (body.lowered() || !(body.level().getEntity(body.contactOperator()) instanceof LivingEntity holder)) return 0;
        var to = holder.getEyePosition(partial).subtract(body.getPosition(partial).add(0, body.getBbHeight() * .5, 0));
        return Mth.clamp((float) Math.toDegrees(Math.atan2(to.y, to.horizontalDistance())), 0, HELD);
    }

    /** Current rendered backward lean angle (degrees) for this body, or 0 when upright. */
    static float currentLean(YukkuriEntity body) {
        var lean = LEANS.get(body);
        return lean == null ? 0f : lean.degrees;
    }

    /** Degrees this body leans back now, capped by its geometry and visible worn things ({@code maxLean}). */
    static float lean(YukkuriEntity body, boolean held, float maxLean, float partial) {
        float goal = 0;
        if (held) goal = toHolder(body, partial);
        else if (body.onGround() && !body.isPassenger()) {
            float up = Mth.clamp((-Mth.lerp(partial, body.xRotO, body.getXRot()) - FROM) / (FULL - FROM), 0, 1);
            goal = Math.min(maxLean, MOST * room(body.getAnimationId()) * up * up * (3 - 2 * up));
        }
        var lean = LEANS.get(body);
        double now = body.level().getGameTime() + partial;
        if (lean == null) {
            if (goal == 0) return 0;
            LEANS.put(body, lean = new Lean());
            lean.time = now;
        }
        double ticks = Math.clamp(now - lean.time, 0, 40);
        lean.time = now;
        lean.degrees += (goal - lean.degrees) * (1 - (float) Math.pow(1 - EASE, ticks));
        if (goal == 0 && lean.degrees < .05f) {
            LEANS.remove(body);
            return 0;
        }
        return held ? lean.degrees : Math.min(lean.degrees, maxLean);
    }

    /** The share of the lean a clip leaves room for: none once the body does anything but stand and look. */
    private static float room(String clip) {
        if (clip.equals(YukkuriAction.IDLE.id())) return 1;
        // Wondering and nodding tip the body by a few degrees only: what it asks or answers is said to the face above it.
        if (clip.equals(YukkuriAction.THINK.id())) return .9f;
        if (clip.equals(YukkuriAction.BIN_SNIFF.id()) || clip.equals(YukkuriAction.NOD.id())) return .8f;
        return clip.equals(YukkuriAction.LOOK_AROUND.id()) ? .7f : 0;
    }
}
