package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Conductor;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * The mate and the older young of a mother in labour who hear or see it come and stand round her (FamilyTableau): near for a
 * devoted body, a little back for a lukewarm one, not at all for a distant or cold one. They keep clear of her outlet, the catcher and
 * the catch hat, wait through the labour, and when a newborn lands each shows its own feeling for it: warm, curious, jealous or
 * none. Server-side and transient; the family errand ({@link FamilyLife.Task#ATTEND}) owns the body while it lasts, so danger, hunger
 * and any other call end it like every family errand.
 */
final class BirthAttendance implements TableauAttendee {
    /** Longest one labour is attended (ticks): several newborns at about 350 ticks each plus the greeting. */
    private static final int LIMIT = 4000;
    /** The newborn is greeted this long after its landing, after the relatives' own turn and first words have begun. */
    private static final int GREET_AFTER = 12;
    /** After a push or a shove the body walks back to its slot once it is this far from it (blocks). */
    private static final double DRIFT = 1;
    /** How many slots that proved unreachable are tried before this body gives the labour up (each is a different slot). */
    private static final int SLOT_TRIES = 3;
    /** The gap between the mother's edge and a devoted onlooker's: a hop room, never touching the one in labour (blocks). */
    private static final double GAP = .8;

    private final FamilyLife o;
    private UUID mother, greeted, gaveUp;
    private Vec3 stand, anchor;
    private boolean arrived;
    private long begun;
    private double pull, ring;
    private final List<Vec3> unreachable = new ArrayList<>(SLOT_TRIES);

    BirthAttendance(FamilyLife owner) { o = owner; }

    /** Where this body is standing or walking to while it attends; read by the other bodies choosing their slots. */
    @Override public Vec3 standingAt() { return o.task() == FamilyLife.Task.ATTEND ? stand : null; }

    private YukkuriEntity me() { return o.entity(); }

    /** A labouring mother whose mate or child this body is, that it perceived and that pulls it close enough; null when none does. */
    @Override public YukkuriEntity pick() {
        var e = me();
        var own = o.brood();
        if (e.level().isClientSide || o.stage() == FamilyLife.Stage.BABY || o.laboring() || own != null && !own.cancelled && !own.complete()
                || Conductor.roleOf(e) != null || e.life().isSleeping() || !FamilyLife.ordinaryLandFree(e) || o.carry().carrying()) return null;
        YukkuriEntity best = null;
        double bestPull = 0;
        for (var m : e.level().getEntitiesOfClass(YukkuriEntity.class, e.getBoundingBox().inflate(FamilyTableau.reach(1)),
                m -> m != e && m.isAlive() && m.family().laboring() && m.family().liveBirth() != null)) {
            double tie = Bonds.eitherMate(m, e) ? 1 : Bonds.parentOf(m, e) ? .85 : 0;
            if (tie == 0 || m.family().liveBirth().broodId().equals(gaveUp) || !e.life().canRecognize(m)
                    || Senses.perceives(e, m.getEyePosition(), null, Cue.LABOUR) == null) continue;
            double p = FamilyTableau.pull(e, tie, m.getUUID());
            if (!FamilyTableau.comes(p) || e.distanceTo(m) > FamilyTableau.reach(p)) continue;
            if (best == null || p > bestPull || p == bestPull && e.distanceToSqr(m) < e.distanceToSqr(best)) { best = m; bestPull = p; }
        }
        return best;
    }

    @Override public void begin(YukkuriEntity m) {
        var e = me();
        mother = m.getUUID();
        stand = anchor = null;
        arrived = false;
        greeted = null;
        unreachable.clear();
        begun = e.level().getGameTime();
        pull = FamilyTableau.pull(e, Bonds.eitherMate(m, e) ? 1 : .85, m.getUUID());
        ring = FamilyTableau.ring(e, m, pull, GAP);
        GameplayLog.event(e, "family", "birth attendance begun mother={} mate={} pull={} ring={} distance={}", mother, Bonds.eitherMate(m, e),
                Math.round(pull * 100) / 100.0, Math.round(ring * 100) / 100.0, Math.round(e.distanceTo(m) * 10) / 10.0);
    }

    private YukkuriEntity mother() {
        return mother != null && o.level().getEntity(mother) instanceof YukkuriEntity m && m.isAlive() ? m : null;
    }

    @Override public boolean canContinue() {
        var m = mother();
        var e = me();
        if (m == null || e.distanceToSqr(m) > 24 * 24 || e.level().getGameTime() - begun >= LIMIT) return false;
        var birth = m.family().liveBirth();
        if (birth == null) return false;
        // Delivery may finish while the last newborn is still in the air: the ring waits for its landing and greeting too.
        var brood = birth.brood();
        boolean landing = brood != null && brood.children.stream().anyMatch(c -> c.born && !c.landed && !c.eggLost);
        return m.family().laboring() || landing || birth.welcome(e.level().getGameTime()) != null;
    }

    @Override public void tick() {
        var e = me();
        var m = mother();
        long now = e.level().getGameTime();
        if (Senses.perceives(e, m.getEyePosition(), null, Cue.LABOUR) != null) o.absence().sighted(m);
        var birth = m.family().liveBirth();
        var hello = birth.welcome(now);
        YukkuriEntity newborn = hello != null && o.level().getEntity(hello.baby()) instanceof YukkuriEntity b && b.isAlive() ? b : null;
        if (newborn != null && now - hello.tick() >= GREET_AFTER && !hello.baby().equals(greeted)) {
            greeted = hello.baby();
            greet(m, newborn);
        }
        if (stand != null && arrived && e.position().subtract(stand).horizontalDistance() > DRIFT) arrived = false;
        if (stand == null || anchor.distanceTo(m.position()) > 1.5) {
            stand = FamilyTableau.slot(e, m.position(), m, ring, at -> birth.clearForOnlooker(at) && !unreachable.contains(at));
            anchor = m.position();
            arrived = false;
            if (stand == null) { giveUp(m, "no_slot"); return; }
        }
        if (!arrived) {
            var result = SurfaceApproach.walkResult(e, stand, m, .9);
            if (result == SurfaceApproach.Result.ARRIVED) {
                arrived = true;
                SurfaceApproach.halt(e);
                GameplayLog.event(e, "family", "birth attendance in place mother={} ring={}", mother, Math.round(e.distanceTo(m) * 10) / 10.0);
            } else if (result == SurfaceApproach.Result.BLOCKED) {
                unreachable.add(stand);
                stand = null;
                if (unreachable.size() >= SLOT_TRIES) giveUp(m, "slots_blocked");
                return;
            } else {
                e.getLookControl().setLookAt(newborn != null ? newborn : m, 20, 20);
                return;
            }
        }
        e.getLookControl().setLookAt(newborn != null ? newborn : m, 20, 20);
        if (newborn == null) o.face(SurfaceApproach.yaw(e.position(), m.position()));
    }

    /** One try per labour: a body that found no way to its place stays where it is and goes on with its day. */
    private void giveUp(YukkuriEntity m, String why) {
        gaveUp = m.family().liveBirth().broodId();
        GameplayLog.event(me(), "family", "birth attendance gave up mother={} reason={} tried={}", mother, why, unreachable.size());
        o.stop();
    }

    /**
     * The newborn greeted by this body's own character (no fixed script): a warm one is glad, a curious one stares in surprise, a
     * clinging older sibling who is neither warm nor patient pouts, the rest only look.
     */
    private void greet(YukkuriEntity m, YukkuriEntity newborn) {
        var e = me();
        Temperament t = e.life().personality().temperament();
        boolean mate = Bonds.eitherMate(m, e);
        String feeling;
        if (!mate && t.attached() >= Temperament.TOP35 && !t.is(Gate.WARM) && t.patient() <= Temperament.LOW35) feeling = "jealous";
        else if (t.is(Gate.WARM) || mate && t.is(Gate.ATTACHED)) feeling = "warm";
        else if (t.curious() >= Temperament.TOP35) feeling = "curious";
        else feeling = "indifferent";
        if (feeling.equals("warm")) { Performances.play(e, "joy.greet_newborn", Facts.of("")); BirthStaging.affection(e); }
        else if (feeling.equals("jealous")) Performances.play(e, "anger.newborn_jealous", Facts.of(""));
        else if (feeling.equals("curious")) Performances.play(e, "fear.newborn_curious", Facts.of(""));
        GameplayLog.event(e, "family", "birth attendance greets newborn={} feeling={} mate={}", newborn.getUUID(), feeling, mate);
    }

    @Override public void stop() {
        if (mother != null) {
            var e = me();
            GameplayLog.event(e, "family", "birth attendance ended mother={} ticks={} in_place={}", mother, e.level().getGameTime() - begun, arrived);
        }
        mother = null;
        stand = anchor = null;
        arrived = false;
    }
}
