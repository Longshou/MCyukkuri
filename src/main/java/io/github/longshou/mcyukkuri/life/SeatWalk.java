package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * The walk to a body's own sleeping place, and the one memory of having given it up. Before its last steps a body in its way is the
 * navigation's to pass ({@link YukkuriGroundNavigation#passing}). Held up there, or stuck, the body takes another place in the bed
 * that leaves every nest-mate its own, waits for one who is up and in the way (and asks one who only stands there to step aside), and squeezes
 * in anywhere it can when only sleepers are left in the way. Each of the two places is taken once from where it stands. It gives the walk up
 * when none of these helps, and walks again once it stands elsewhere or the others lie differently.
 */
final class SeatWalk {
    /** Ticks between two looks for a way back to a bed given up. */
    private static final int RECHECK = 20;
    private static final double SAME_SQ = .0625, TOUCH = .02;
    /** Across a large hollow from outside its edge. */
    private static final double AT_SEAT_SQ = 4;

    private record Peer(Vec3 at, boolean asleep) {}
    /** Where the body stood on the way to a bed, and how the others round it were. */
    private record Stand(BlockPos bed, Vec3 at, Map<Integer, Peer> peers) {}
    private record GivenUp(Vec3 place, Stand from) {}

    private final YukkuriEntity body;
    private final StepWatch watch = new StepWatch();
    private final Map<NestLayout.Fit, Stand> reseated = new EnumMap<>(NestLayout.Fit.class);
    private GivenUp givenUp;
    private long triedAt = -StepWatch.TICKS, recheckAt;
    private boolean helped, open;

    SeatWalk(YukkuriEntity body) { this.body = body; }

    boolean atSeat(Vec3 place) { return body.distanceToSqr(place) <= AT_SEAT_SQ; }

    /** Call every tick the walk is issued; true once the body is held on it and nothing it can do helps, which gives it up. */
    boolean held(BlockPos bed, Vec3 place) {
        if (gaveUp(bed) && givenUp.place != null && place.distanceToSqr(givenUp.place) <= SAME_SQ) givenUp = null; // it walks there again
        if (!atSeat(place) && !(body.getNavigation() instanceof YukkuriGroundNavigation nav && nav.stuckBehind())) {
            watch.restart();
            return false;
        }
        if (!watch.stalled(body, place) || !gaveUpOn(bed, place, null)) return false;
        watch.restart();
        return true;
    }

    /** The walk is held up, or has no route for {@code noRoute}: true when nothing the body can do helps, which gives it up. */
    boolean gaveUpOn(BlockPos bed, Vec3 place, String noRoute) {
        long now = body.level().getGameTime();
        if (now - triedAt >= StepWatch.TICKS) {
            triedAt = now;
            helped = otherwise(bed, place, noRoute != null);
        }
        if (helped) return false;
        giveUp(bed, place, noRoute != null ? noRoute : "held");
        return true;
    }

    /** What a body held up at its bed does before it gives up. */
    private boolean otherwise(BlockPos bed, Vec3 place, boolean noRoute) {
        var inWay = inWay(place);
        // Nobody lies or stands on its way: it walks on.
        if (inWay == null && !noRoute || reseat(bed, place, NestLayout.Fit.CONSIDERATE)) return true;
        if (inWay == null || inWay.life().isSleeping()) return reseat(bed, place, NestLayout.Fit.SQUEEZE);
        // One that is up is waited for: it will lie down or walk on, and the caller's own patience ends the walk.
        if (inWay.getNavigation().isDone()) Encounter.makeRoom(inWay, body, place, inWay.position().subtract(body.position()), at -> true);
        return true;
    }

    /** From the same stand, with the others as they were, the answer is the same: it is asked once. */
    private boolean reseat(BlockPos bed, Vec3 place, NestLayout.Fit fit) {
        if (unchanged(bed, reseated.get(fit))) return false;
        reseated.put(fit, new Stand(bed, body.position(), peers()));
        if (!FamilyNest.reseat(body, bed, fit)) return false;
        GameplayLog.event(body, "home", "bed place changed reason=held bed={} fit={} from={} to={} at={}", bed, fit, GameplayLog.at(place),
                GameplayLog.at(FamilyNest.restPosition(body, bed)), GameplayLog.at(body.position()));
        return true;
    }

    /** The first body on the straight way to the place and on the place itself; a sleeper before one that is up. */
    private YukkuriEntity inWay(Vec3 place) {
        var way = place.subtract(body.position()).multiply(1, 0, 1);
        var box = body.getBoundingBox().inflate(TOUCH, 0, TOUCH);
        int steps = Math.max(1, (int) Math.ceil(way.length() * 8));
        YukkuriEntity first = null;
        int nearest = steps + 1;
        for (var other : near(TOUCH + way.length())) {
            if (other.position().subtract(body.position()).dot(way) <= 0) continue;
            int at = 1;
            while (at <= steps && !other.getBoundingBox().intersects(box.move(way.scale((double) at / steps)))) at++;
            if (at < nearest || at == nearest && first != null && other.life().isSleeping()) {
                nearest = at;
                first = other;
            }
        }
        return first;
    }

    /** {@code place} is null when the bed has no place for it now. */
    void giveUp(BlockPos bed, Vec3 place, String reason) {
        givenUp = new GivenUp(place, new Stand(bed, body.position(), peers()));
        open = false;
        recheckAt = 0;
        GameplayLog.event(body, "home", "bed walk given up reason={} bed={} place={} at={}", reason, bed,
                place == null ? "none" : GameplayLog.at(place), GameplayLog.at(body.position()));
    }

    /** Whether the last walk given up was to this bed. */
    boolean gaveUp(BlockPos bed) { return givenUp != null && givenUp.from.bed.equals(bed); }

    /** Whether the walk to this place stays given up. */
    boolean refused(BlockPos bed, Vec3 place) {
        if (!gaveUp(bed)) return false;
        if (place == null || givenUp.place != null && place.distanceToSqr(givenUp.place) <= SAME_SQ && unchanged(bed, givenUp.from)) return true;
        long now = body.level().getGameTime();
        if (now >= recheckAt) {
            recheckAt = now + RECHECK;
            open = SurfaceApproach.canApproach(body, place);
        }
        return !open;
    }

    private boolean unchanged(BlockPos bed, Stand was) {
        return was != null && was.bed.equals(bed) && body.position().distanceToSqr(was.at) < body.getBbWidth() * body.getBbWidth() && samePeers(was.peers);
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
