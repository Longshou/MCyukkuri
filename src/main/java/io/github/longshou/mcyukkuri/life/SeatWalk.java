package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * The walk to a body's own sleeping place, and the one memory of having given it up. Held up there, the body takes another place in the bed
 * that leaves every nest-mate its own, waits for one who is up and in the way (and asks one who only stands there to step aside), and squeezes
 * in anywhere it can when only sleepers are left in the way. It gives the walk up when none of these helps, and walks again once it stands
 * elsewhere or the others lie differently.
 */
final class SeatWalk {
    /** Ticks between two looks for a way back to a bed given up. */
    private static final int RECHECK = 20;
    private static final double SAME_SQ = .0625, TOUCH = .35;

    private record Peer(Vec3 at, boolean asleep) {}
    private record GivenUp(BlockPos bed, Vec3 place, Vec3 from, Map<Integer, Peer> peers) {}

    private final YukkuriEntity body;
    private final StepWatch watch = new StepWatch();
    private GivenUp givenUp;
    private long triedAt = -StepWatch.TICKS, recheckAt;
    private boolean helped, open;

    SeatWalk(YukkuriEntity body) { this.body = body; }

    /** Call every tick the walk is issued; true once the body is held on it and nothing it can do helps, which gives it up. */
    boolean held(BlockPos bed, Vec3 place) {
        if (gaveUp(bed) && givenUp.place != null && place.distanceToSqr(givenUp.place) <= SAME_SQ) givenUp = null; // it walks there again
        if (!watch.stalled(body) || !gaveUpOn(bed, place, "held")) return false;
        watch.restart();
        return true;
    }

    /** The walk found its way shut: true when nothing the body can do helps, which gives it up. */
    boolean gaveUpOn(BlockPos bed, Vec3 place, String reason) {
        long now = body.level().getGameTime();
        if (now - triedAt >= StepWatch.TICKS) {
            triedAt = now;
            helped = otherwise(bed, place);
        }
        if (helped) return false;
        giveUp(bed, place, reason);
        return true;
    }

    /** What a body held up at its bed does before it gives up. */
    private boolean otherwise(BlockPos bed, Vec3 place) {
        if (reseat(bed, place, false)) return true;
        var inWay = inWay(place);
        if (inWay == null || inWay.life().isSleeping()) return reseat(bed, place, true);
        // One that is up is waited for: it will lie down or walk on, and the caller's own patience ends the walk.
        if (inWay.getNavigation().isDone()) Encounter.makeRoom(inWay, body, place, inWay.position().subtract(body.position()), at -> true);
        return true;
    }

    private boolean reseat(BlockPos bed, Vec3 place, boolean squeeze) {
        if (!FamilyNest.reseat(body, bed, squeeze)) return false;
        GameplayLog.event(body, "home", "bed place changed reason=held bed={} squeeze={} from={} to={} at={}", bed, squeeze, GameplayLog.at(place),
                GameplayLog.at(FamilyNest.restPosition(body, bed)), GameplayLog.at(body.position()));
        return true;
    }

    /** The first body on the straight way to the place, one it already touches there included; a sleeper before one that is up. */
    private YukkuriEntity inWay(Vec3 place) {
        var way = place.subtract(body.position()).multiply(1, 0, 1);
        var box = body.getBoundingBox();
        YukkuriEntity first = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (var other : near(TOUCH + way.length())) {
            if (other.position().subtract(body.position()).dot(way) <= 0) continue;
            var there = other.getBoundingBox();
            double at = there.inflate(TOUCH, 0, TOUCH).intersects(box) ? 0 : Double.POSITIVE_INFINITY;
            for (int i = 1, steps = (int) Math.ceil(way.length() * 8); at > i && i <= steps; i++)
                if (there.intersects(box.move(way.scale((double) i / steps)))) at = i;
            if (at < nearest || at == nearest && at < Double.POSITIVE_INFINITY && other.life().isSleeping()) {
                nearest = at;
                first = other;
            }
        }
        return first;
    }

    /** {@code place} is null when the bed has no place for it now. */
    void giveUp(BlockPos bed, Vec3 place, String reason) {
        givenUp = new GivenUp(bed, place, body.position(), peers());
        open = false;
        recheckAt = 0;
        GameplayLog.event(body, "home", "bed walk given up reason={} bed={} place={} at={}", reason, bed,
                place == null ? "none" : GameplayLog.at(place), GameplayLog.at(body.position()));
    }

    /** Whether the last walk given up was to this bed. */
    boolean gaveUp(BlockPos bed) { return givenUp != null && givenUp.bed.equals(bed); }

    /** Whether the walk to this place stays given up. */
    boolean refused(BlockPos bed, Vec3 place) {
        if (!gaveUp(bed)) return false;
        if (place == null || givenUp.place != null && place.distanceToSqr(givenUp.place) <= SAME_SQ
                && body.position().distanceToSqr(givenUp.from) < body.getBbWidth() * body.getBbWidth() && samePeers(givenUp.peers)) return true;
        long now = body.level().getGameTime();
        if (now >= recheckAt) {
            recheckAt = now + RECHECK;
            open = SurfaceApproach.canApproach(body, place);
        }
        return !open;
    }

    private boolean samePeers(Map<Integer, Peer> was) {
        var now = peers();
        return now.keySet().equals(was.keySet()) && now.entrySet().stream().allMatch(e -> {
            var before = was.get(e.getKey());
            return before.asleep == e.getValue().asleep && before.at.distanceToSqr(e.getValue().at) <= SAME_SQ;
        });
    }

    private Map<Integer, Peer> peers() {
        var peers = new HashMap<Integer, Peer>();
        for (var other : near(1.5)) peers.put(other.getId(), new Peer(other.position(), other.life().isSleeping()));
        return peers;
    }

    private List<YukkuriEntity> near(double reach) {
        return body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(reach), o -> o != body && o.isAlive());
    }
}
