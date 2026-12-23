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
 * round those who are in it now, or asks one who only stands in the way to step aside, and gives the walk up when neither helps. It stays
 * given up while the body stands where it stood and the others are as they were, and until the place is free with a way to it.
 */
final class SeatWalk {
    /** A sleeper's ordinary bed and ground checks run at this cadence too. */
    private static final int RECHECK = 20;
    private static final double SAME_SQ = .0625, TOUCH = .35;

    private record Peer(Vec3 at, boolean asleep) {}
    private record GivenUp(BlockPos bed, Vec3 place, Vec3 from, Map<Integer, Peer> peers) {}

    private final YukkuriEntity body;
    private final StepWatch watch = new StepWatch();
    private GivenUp givenUp;
    private long recheckAt, triedAt = -StepWatch.TICKS;
    private boolean open, helped;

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
        if (FamilyNest.reseat(body, bed)) {
            GameplayLog.event(body, "home", "bed place changed reason=held bed={} from={} to={} at={}", bed, GameplayLog.at(place),
                    GameplayLog.at(FamilyNest.restPosition(body, bed)), GameplayLog.at(body.position()));
            return true;
        }
        var way = place.subtract(body.position()).multiply(1, 0, 1);
        YukkuriEntity inWay = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (var other : near(TOUCH)) {
            var to = other.position().subtract(body.position()).multiply(1, 0, 1);
            if (other.life().isSleeping() || to.dot(way) <= 0 || to.lengthSqr() >= nearest) continue;
            nearest = to.lengthSqr();
            inWay = other;
        }
        if (inWay == null) return false;
        // One that will not move now is waited for: it is up and about, and the caller's own patience ends the walk.
        if (inWay.getNavigation().isDone()) Encounter.makeRoom(inWay, body, place, inWay.position().subtract(body.position()), at -> true);
        return true;
    }

    /** {@code place} is null when the bed has no place for it now. */
    void giveUp(BlockPos bed, Vec3 place, String reason) {
        givenUp = new GivenUp(bed, place, body.position(), peers());
        open = false;
        recheckAt = body.level().getGameTime() + RECHECK;
        GameplayLog.event(body, "home", "bed walk given up reason={} bed={} place={} at={}", reason, bed,
                place == null ? "none" : GameplayLog.at(place), GameplayLog.at(body.position()));
    }

    /** Whether the last walk given up was to this bed. */
    boolean gaveUp(BlockPos bed) { return givenUp != null && givenUp.bed.equals(bed); }

    /** Whether the walk to this place stays given up. */
    boolean refused(BlockPos bed, Vec3 place) {
        if (!gaveUp(bed)) return false;
        if (place == null) return true;
        if (givenUp.place != null && place.distanceToSqr(givenUp.place) <= SAME_SQ
                && body.position().distanceToSqr(givenUp.from) < body.getBbWidth() * body.getBbWidth() && samePeers(givenUp.peers)) return true;
        long now = body.level().getGameTime();
        if (now >= recheckAt) {
            recheckAt = now + RECHECK;
            open = open(place);
        }
        return !open;
    }

    /** The place is free, nobody lies across the way straight to it, and there is a way. */
    private boolean open(Vec3 place) {
        if (Encounter.occupied(body, place)) return false;
        var here = body.getBoundingBox();
        var way = place.subtract(body.position());
        int steps = (int) Math.ceil(way.length() * 4);
        for (int i = 1; i < steps; i++)
            if (!body.level().getEntitiesOfClass(YukkuriEntity.class, here.move(way.scale((double) i / steps)),
                    o -> o != body && o.life().isSleeping() && !o.getBoundingBox().intersects(here)).isEmpty()) return false;
        return SurfaceApproach.canApproach(body, place);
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
