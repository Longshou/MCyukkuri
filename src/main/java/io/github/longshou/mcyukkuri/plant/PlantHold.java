package io.github.longshou.mcyukkuri.plant;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.status.GameplayLog;

/** The one writer of the factory hold on a body: a station claims the body it keeps and releases it when it lets go. */
public final class PlantHold {
    private PlantHold() {}

    public static void claim(YukkuriEntity body, String cause) {
        if (body.addTag(PlantKeys.HOLD)) GameplayLog.event(body, PlantKeys.LOG, "hold cause={}", cause);
    }

    public static void release(YukkuriEntity body, String cause) {
        if (body.removeTag(PlantKeys.HOLD)) GameplayLog.event(body, PlantKeys.LOG, "release cause={}", cause);
    }
}
