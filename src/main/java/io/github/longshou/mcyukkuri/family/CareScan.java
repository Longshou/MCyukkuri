package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Cache only the candidates of a neighbourhood scan. Chooser revalidation still reads live needs and proximity. */
public final class CareScan {
    private int remaining;
    private List<Integer> candidates = List.of();

    public int remaining() { return remaining; }
    public void tick() { if (remaining > 0) remaining--; }
    public void defer(int ticks) {
        remaining = ticks;
        candidates = List.of();
    }

    public List<YukkuriEntity> nearby(YukkuriEntity body, double range, int interval, Predicate<YukkuriEntity> eligible) {
        var area = body.getBoundingBox().inflate(range);
        if (remaining == 0) {
            var found = body.level().getEntitiesOfClass(YukkuriEntity.class, area, eligible);
            candidates = found.stream().map(YukkuriEntity::getId).toList();
            remaining = interval;
            return found;
        }
        if (candidates.isEmpty()) return List.of();
        var current = new ArrayList<YukkuriEntity>();
        for (int id : candidates) {
            if (body.level().getEntity(id) instanceof YukkuriEntity other && area.intersects(other.getBoundingBox())
                    && eligible.test(other)) current.add(other);
        }
        return current;
    }
}
