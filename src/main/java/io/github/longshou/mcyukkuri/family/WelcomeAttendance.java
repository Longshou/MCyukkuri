package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.intent.Conductor;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;

/**
 * Kin who perceive an explorer home (a stored treasure, or the walk's end) gather round her (FamilyTableau) before greeting her: each walks to
 * its own slot on the ring by its tie and character, faces her, and once there shows the welcome its own temperament gives (a
 * worried parent checks her over, a bold curious young flutters, the rest give the happy kin_return). Asleep, carrying, labouring
 * or unaware kin stay away. Server-side and transient like the other tableau attendees.
 */
final class WelcomeAttendance implements TableauAttendee {
    /** How long after the return the homecoming still draws kin (ticks). */
    private static final int WINDOW = 300;
    /** Longest one welcome attendance lasts (ticks), even if the returner lingers. */
    private static final int LIMIT = 500;
    /** The gap between the returner's edge and an onlooker's (blocks). */
    private static final double GAP = .7;
    private static final double DRIFT = 1;

    private final FamilyLife o;
    private UUID centre, answeredCentre;
    private long centreAt = -1, answeredAt = -1;
    private final FamilyTableau.Attendance meeting = new FamilyTableau.Attendance();
    private boolean played;
    private long begun, playedAt;
    private double pull, ring;

    WelcomeAttendance(FamilyLife owner) { o = owner; }

    @Override public Vec3 standingAt() { return o.task() == FamilyLife.Task.ATTEND ? meeting.stand() : null; }

    private YukkuriEntity me() { return o.entity(); }

    private static double tie(YukkuriEntity e, YukkuriEntity c) {
        if (Bonds.eitherMate(e, c)) return 1;
        return Bonds.parentOf(e, c) || Bonds.parentOf(c, e) ? .85 : .8;
    }

    @Override public YukkuriEntity pick() {
        var e = me();
        var own = o.brood();
        if (e.level().isClientSide || o.stage() == FamilyLife.Stage.BABY || o.laboring()
                || own != null && !own.cancelled && !own.complete()
                || Conductor.roleOf(e) != null || !Participation.physicallyPresent(e) || e.grieving()
                || e.offering().active() || !FamilyLife.ordinaryLandFree(e) || o.carry().carrying()) return null;
        YukkuriEntity best = null;
        double bestPull = 0;
        long now = e.level().getGameTime();
        for (var c : e.level().getEntitiesOfClass(YukkuriEntity.class, e.getBoundingBox().inflate(FamilyTableau.reach(1)),
                c -> c != e && c.isAlive())) {
            long at = c.expedition().returnedAt();
            if (at < 0 || now - at > WINDOW) continue;
            if (c.getUUID().equals(answeredCentre) && at == answeredAt) continue;
            if (e.component(YukkuriComponents.COMPANION_MEMORY).together(c)) continue;
            if (!Bonds.careOrMate(e, c) || !e.life().canRecognize(c)) continue;
            var via = Senses.perceives(e, c.getEyePosition(), null, Cue.COMPANION_CALL);
            if (via == null || !c.expedition().returnedSpoken() && via != Senses.Via.SAW) continue;
            double p = FamilyTableau.pull(e, tie(e, c), c.getUUID());
            if (!FamilyTableau.comes(p) || e.distanceTo(c) > FamilyTableau.reach(p)) continue;
            if (best == null || p > bestPull || p == bestPull && e.distanceToSqr(c) < e.distanceToSqr(best)) { best = c; bestPull = p; }
        }
        return best;
    }

    @Override public void begin(YukkuriEntity c) {
        var e = me();
        centre = c.getUUID();
        centreAt = c.expedition().returnedAt();
        meeting.clear();
        played = false;
        begun = e.level().getGameTime();
        pull = FamilyTableau.pull(e, tie(e, c), centre);
        ring = FamilyTableau.ring(e, c, pull, GAP);
        GameplayLog.event(e, "explore", "welcome gather begun captain={} member={} pull={} ring={} distance={}", centre, e.getUUID(),
                Math.round(pull * 100) / 100.0, Math.round(ring * 100) / 100.0, Math.round(e.distanceTo(c) * 10) / 10.0);
    }

    private YukkuriEntity centre() {
        return centre != null && o.level().getEntity(centre) instanceof YukkuriEntity c && c.isAlive() ? c : null;
    }

    @Override public boolean canContinue() {
        var c = centre();
        var e = me();
        long now = e.level().getGameTime();
        if (c == null || !Participation.physicallyPresent(e) || e.offering().active()
                || !FamilyLife.ordinaryLandFree(e)
                || e.distanceToSqr(c) > 24 * 24 || now - begun >= LIMIT) return false;
        // The window only decides who is still drawn: one already on her way finishes the welcome, however long she had to make way.
        return !played || e.hasReaction() || now - playedAt < 15;
    }

    @Override public void tick() {
        var e = me();
        var c = centre();
        var result = meeting.tick(e, c, () -> FamilyTableau.slot(e, c.position(), c, ring, meeting::available),
                DRIFT, begun + LIMIT);
        e.getLookControl().setLookAt(c, 20, 20);
        switch (result) {
            case NO_SLOT -> { giveUp(c, "no_slot"); return; }
            case BLOCKED -> { giveUp(c, "slots_blocked"); return; }
            case MOVING -> { return; }
            case ARRIVED -> { }
            case STAYING -> { }
        }
        o.face(SurfaceApproach.yaw(e.position(), c.position()));
        if (!played) {
            played = true;
            playedAt = e.level().getGameTime();
            welcome(c);
        }
    }

    /** The welcome this body's own character and tie give the returner; the semantic names the stat split, no new row is written. */
    private void welcome(YukkuriEntity c) {
        answeredCentre = centre;
        answeredAt = centreAt;
        var e = me();
        var t = e.life().personality().temperament();
        String beat, band = "", line = "";
        boolean parent = !Bonds.eitherMate(e, c) && (Bonds.parentOf(e, c) || Bonds.parentOf(c, e));
        if (parent && (t.is(Gate.WARM) || t.is(Gate.ATTACHED)) && (t.is(Gate.TIMID) || t.is(Gate.WARY))) {
            beat = "fear.explore_family_watch";
            band = t.is(Gate.TIMID) ? "timid" : "";
        } else if (!e.family().adult() && t.is(Gate.BOLDISH) && t.is(Gate.EXPLORER)) {
            beat = "joy.family_together";
        } else {
            beat = "joy.kin_return";
            line = "kin_welcome_back";
        }
        var via = Senses.perceives(e, c.getEyePosition(), null, Cue.COMPANION_CALL);
        GameplayLog.event(e, "explore", "welcome captain={} member={} via={} beat={} band={}", c.getUUID(), e.getUUID(),
                via == null ? Senses.Via.SAW : via, beat, band);
        Performances.play(e, beat, Facts.of(line).band(band).to(c));
    }

    private void giveUp(YukkuriEntity c, String why) {
        answeredCentre = centre;
        answeredAt = centreAt;
        GameplayLog.event(me(), "explore", "welcome gather gave up captain={} member={} reason={} tried={}", centre, me().getUUID(), why,
                meeting.tried());
        o.stop();
    }

    @Override public void stop() {
        centre = null;
        meeting.clear();
        played = false;
    }
}
