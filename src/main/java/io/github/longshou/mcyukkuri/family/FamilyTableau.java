package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Rendezvous;
import java.util.ArrayList;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * The shared rule of a family tableau (a mother in labour, a body of kin): who comes to stand round a centre, how far, and how close.
 * Everything comes from the individual's own tie to the one at the centre and its character, so the same event draws a ring of
 * different people at different distances, or nobody. The ring is open ground: stands keep apart from bodies and from each other's
 * chosen stands, and a caller keeps whatever the event itself needs clear (an outlet, a catcher, a hat) through {@code allowed}.
 */
public final class FamilyTableau {
    /** Below this pull the individual stays where it is (cold kin, a distant sibling): project design, the lowest pull a tie of 1 gives a character with no warmth. */
    public static final double COMES = .35;
    /** The farthest a tableau pulls a body from (blocks): a full pull walks this far, a pull at COMES walks {@link #NEAREST}. */
    private static final double FARTHEST = 16, NEAREST = 6;
    /** A slot is kept this far from every other body's chosen slot (blocks), a little over a body's width. */
    private static final double APART = 1.1;

    private FamilyTableau() {}

    /**
     * How strongly the tie to {@code other} pulls this body: {@code tie} (1 for a mate or child, less for kin and strangers; the
     * caller's own measure) scaled between a cold and a devoted character, nudged by how fond the two are.
     */
    public static double pull(YukkuriEntity me, double tie, UUID other) {
        int fondness = YukkuriWorldData.get((ServerLevel) me.level()).affinity(me.getUUID(), other);
        double fond = .8 + .2 * Temperament.ramp(fondness, 0, 60);
        return Math.clamp(tie * fond * care(me), 0, 1);
    }

    /** A place with no body to know (a stem set down, a spot where kin was lost): no fondness record, so character alone draws it, at the full tie of what it lost. */
    public static double pullForPlace(YukkuriEntity me) { return Math.clamp(care(me), 0, 1); }

    private static double care(YukkuriEntity me) {
        var t = me.life().personality().temperament();
        return .35 + .65 * (.5 * t.attached() + .3 * t.caring() + .2 * t.curious());
    }

    public static boolean comes(double pull) { return pull >= COMES; }

    /** How far away it still comes from (blocks). */
    public static double reach(double pull) { return NEAREST + (FARTHEST - NEAREST) * Temperament.ramp(pull, COMES, 1); }

    /** Where on the ring it stands (blocks, centre to centre): a devoted body {@code gap} from the centre's edge, a lukewarm one up to 1.4 further back. */
    public static double ring(YukkuriEntity me, Entity centre, double pull, double gap) {
        return centre.getBbWidth() / 2 + me.getBbWidth() / 2 + gap + (1 - pull) * 1.4;
    }

    /** The centre keeps its own role. Each attendee owns only its route to a free place. */
    static final class Attendance {
        enum Result { MOVING, ARRIVED, STAYING, BLOCKED, NO_SLOT }
        private final ArrayList<Vec3> rejected = new ArrayList<>();
        private Vec3 stand, anchor;
        private IntentRunner runner;

        Vec3 stand() { return stand; }
        boolean arrived() { return stand != null && runner == null; }
        int tried() { return rejected.size(); }
        boolean available(Vec3 at) { return !rejected.contains(at); }

        Result tick(YukkuriEntity self, YukkuriEntity centre, Supplier<Vec3> choose, double drift, long deadline) {
            return tick(self, centre, choose, at -> Rendezvous.attend(self, centre, at, deadline), drift);
        }

        /** As above, with the intent that walks to a chosen stand given by {@code route} (a stand a shared meeting site already fixes). */
        Result tick(YukkuriEntity self, YukkuriEntity centre, Supplier<Vec3> choose, Function<Vec3, Intent> route, double drift) {
            if (stand != null && anchor.distanceTo(centre.position()) > 1.5) clear();
            if (arrived() && self.position().subtract(stand).horizontalDistance() <= drift) return Result.STAYING;
            if (runner == null) {
                if (stand == null) stand = choose.get();
                if (stand == null) return Result.NO_SLOT;
                anchor = centre.position();
                runner = new IntentRunner(self, route.apply(stand), "attendance");
                runner.start();
            }
            runner.tick();
            if (runner.active()) return Result.MOVING;
            var result = runner.result();
            runner = null;
            if (result == IntentRunner.Result.DONE) return Result.ARRIVED;
            rejected.add(stand);
            stand = null;
            return result == IntentRunner.Result.EXHAUSTED && tried() < 3 ? Result.MOVING : Result.BLOCKED;
        }

        void clear() {
            if (runner != null) runner.stop("left_ring");
            runner = null;
            stand = anchor = null;
            rejected.clear();
        }
    }

    /** A slot that keeps clear of the bodies on it, those standing about and the slots others walk to, or null when the ring has none this body can reach. */
    public static Vec3 slot(YukkuriEntity me, Vec3 point, Entity centre, double ring, Predicate<Vec3> allowed) {
        var claimed = new ArrayList<Vec3>();
        for (var other : me.level().getEntitiesOfClass(YukkuriEntity.class, centre.getBoundingBox().inflate(ring + 6), o -> o != me && o.isAlive())) {
            var at = other.family().attendingAt();
            if (at == null) at = other.mind().feeling().tableauStand();
            // A body that is only standing there (not walking to a slot) holds its own spot too.
            if (at == null) at = other.position();
            if (at != null) claimed.add(at);
        }
        Predicate<Vec3> open = at -> SurfaceApproach.roomAt(me, at, centre) && claimed.stream().allMatch(c -> c.distanceTo(at) >= APART) && allowed.test(at);
        // A body already standing at its own ring distance (give or take a step) holds that spot: it need not walk to a chosen slot.
        var here = SurfaceApproach.floor(me, me.position());
        if (here != null && Math.abs(here.subtract(point).horizontalDistance() - ring) <= 1 && open.test(here)) return here;
        return SurfaceApproach.beside(me, point, ring, centre, open);
    }
}
