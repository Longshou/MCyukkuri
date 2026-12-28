package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.Senses;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * One body's own memory of the things it keeps (treasure displays, keepsake dolls) and where each lay when it last looked. A kept
 * thing that is gone from a place the body now looks at, and was not in view when it vanished, is a loss the body discovers by
 * inspecting the place; one that vanished before its eyes was answered by the witness paths already. Never saved, like the glance.
 */
final class KeptLook {
    private record Seen(Vec3 at, boolean inView) {}

    private final Map<UUID, Seen> kept = new HashMap<>();

    /** Looks over {@code beside} (the kept things now at hand, by id and place); the places of remembered ones found gone from the world. */
    List<Vec3> lookOver(YukkuriEntity body, Map<UUID, Vec3> beside) {
        if (!Senses.awake(body)) {
            kept.replaceAll((id, seen) -> seen.inView() ? new Seen(seen.at(), false) : seen);
            return List.of();
        }
        var level = (ServerLevel) body.level();
        for (var entry : beside.entrySet())
            kept.put(entry.getKey(), new Seen(entry.getValue(), Senses.sees(body, entry.getValue(), (BlockPos) null, null)));
        var found = new ArrayList<Vec3>();
        var gone = kept.entrySet().iterator();
        while (gone.hasNext()) {
            var entry = gone.next();
            if (level.getEntity(entry.getKey()) instanceof Entity thing && thing.isAlive()) continue;
            var seen = entry.getValue();
            if (seen.inView()) gone.remove();
            else if (Senses.inspects(body, seen.at())) {
                gone.remove();
                found.add(seen.at());
            }
        }
        return found;
    }

    /** A loss the body witnessed has been answered: what is no longer present is not left to be discovered again. */
    void answered(ServerLevel level) {
        kept.keySet().removeIf(id -> !(level.getEntity(id) instanceof Entity thing && thing.isAlive()));
    }

    void forget(UUID id) { kept.remove(id); }

    /** A thing lost while out of its place: the next look at {@code at} finds it gone. */
    void lost(UUID id, Vec3 at) { kept.put(id, new Seen(at, false)); }

    void clear() { kept.clear(); }
}
