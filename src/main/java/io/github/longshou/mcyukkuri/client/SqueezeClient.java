package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Per-entity client squeeze spring tracker mirroring {@link DryLook} and {@link LookUp}: stays alive after {@code GRIP}
 * releases so the spring rebound and lingering dent finish smoothly even once the body is relaxed in hand or set down.
 */
final class SqueezeClient {
    private static final Map<YukkuriView, SqueezeDeform.Spring> SPRINGS = new WeakHashMap<>();

    private SqueezeClient() {}

    static float pressure(YukkuriView entity, float partialTick) {
        if (entity.level() == null) return 0f;
        float target = entity.contactPose().equals("GRIP") ? 1f : 0f;
        var spring = SPRINGS.get(entity);
        if (spring == null) {
            if (target == 0f) return 0f;
            spring = new SqueezeDeform.Spring();
            SPRINGS.put(entity, spring);
        }
        double now = entity.level().getGameTime() + (double) partialTick;
        spring.stepTo(now, target);
        if (spring.settled()) {
            SPRINGS.remove(entity);
            return 0f;
        }
        return spring.pressure();
    }

    static SqueezeDeform.Mode mode(YukkuriView entity) {
        return SqueezeDeform.modeFor(entity.growthScale() * entity.getScale());
    }

    static SqueezeDeform.State state(YukkuriView entity, float partialTick) {
        var held = new SqueezeDeform.State(mode(entity), pressure(entity, partialTick) + PetTouchClient.kneaded(entity, partialTick), entity.keptGrip(), entity.keptClamp(),
                FillingLumps.heave(entity, partialTick));
        return held.wrung(PetTouchClient.rolled(entity, partialTick)).under(PetTouchClient.press(entity, partialTick));
    }
}
