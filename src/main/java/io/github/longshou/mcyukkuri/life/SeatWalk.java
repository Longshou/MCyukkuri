package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * The walk to a body's own sleeping place, and the one memory of having given it up: nest-mates lay on the place or in the way, or there
 * was no way. It stays given up while the body stands where it stood, the others lie as they lay and there is still no way; any of that
 * changing opens it again.
 */
final class SeatWalk {
    /** A sleeper's ordinary bed and ground checks run at this cadence too. */
    private static final int RECHECK = 20;
    private static final double SAME_SQ = .0625;

    private record Peer(Vec3 at, boolean asleep) {}
    private record GivenUp(BlockPos bed, Vec3 place, Vec3 from, Map<Integer, Peer> peers, boolean noWay) {}

    private final YukkuriEntity body;
    private final StepWatch watch = new StepWatch();
    private GivenUp givenUp;
    private long recheckAt;

    SeatWalk(YukkuriEntity body) { this.body = body; }

    /** Call every tick the walk is issued; true once the body has been held on it, which gives it up. */
    boolean held(BlockPos bed, Vec3 place) {
        if (!watch.stalled(body)) return false;
        giveUp(bed, place, "held");
        return true;
    }

    /** {@code place} is null when the bed has no place for it now. */
    void giveUp(BlockPos bed, Vec3 place, String reason) {
        givenUp = new GivenUp(bed, place, body.position(), peers(), place != null && !SurfaceApproach.canApproach(body, place));
        recheckAt = body.level().getGameTime() + RECHECK;
        GameplayLog.event(body, "home", "bed walk given up reason={} bed={} place={} at={}", reason, bed,
                place == null ? "none" : GameplayLog.at(place), GameplayLog.at(body.position()));
    }

    /** Whether the last walk given up was to this bed. */
    boolean gaveUp(BlockPos bed) { return givenUp != null && givenUp.bed.equals(bed); }

    /** Whether the walk to this place stays given up. */
    boolean refused(BlockPos bed, Vec3 place) {
        if (!gaveUp(bed)) return false;
        if (unchanged(givenUp, place)) return true;
        givenUp = null;
        return false;
    }

    private boolean unchanged(GivenUp was, Vec3 place) {
        if (was.place == null || place == null) return place == null;
        if (place.distanceToSqr(was.place) > SAME_SQ || body.position().distanceToSqr(was.from) >= body.getBbWidth() * body.getBbWidth()
                || !samePeers(was.peers)) return false;
        long now = body.level().getGameTime();
        if (!was.noWay || now < recheckAt) return true;
        recheckAt = now + RECHECK;
        return !SurfaceApproach.canApproach(body, place);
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
        for (var other : body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(1.5), o -> o != body && o.isAlive()))
            peers.put(other.getId(), new Peer(other.position(), other.life().isSleeping()));
        return peers;
    }
}
