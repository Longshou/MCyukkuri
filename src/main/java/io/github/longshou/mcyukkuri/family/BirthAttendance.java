package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Conductor;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Comparator;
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
    /** The gap between the mother's edge and a devoted onlooker's: a hop room, never touching the one in labour (blocks). */
    private static final double GAP = .8;
    /** How soon (ticks) the beat of the wait at the ring is tried again after it was refused or ran out. */
    private static final int RETRY = 20;

    private final FamilyLife o;
    private UUID mother, greeted, gaveUp;
    private final FamilyTableau.Attendance meeting = new FamilyTableau.Attendance();
    private long begun, waitedAt;
    private double pull, ring;
    /** How this body waits for the newborn, set once per labour from its own values and tie ({@link Rules#waiting}). */
    private String waitBand = "";

    BirthAttendance(FamilyLife owner) { o = owner; }

    /** Where this body is standing or walking to while it attends; read by the other bodies choosing their slots. */
    @Override public Vec3 standingAt() { return o.task() == FamilyLife.Task.ATTEND ? meeting.stand() : null; }
    boolean inPlace() { return meeting.arrived(); }

    private YukkuriEntity me() { return o.entity(); }

    /** A labouring mother whose mate or child this body is, that it perceived and that pulls it close enough; null when none does. */
    @Override public YukkuriEntity pick() {
        var e = me();
        var own = o.brood();
        if (e.level().isClientSide || o.stage() == FamilyLife.Stage.BABY || o.laboring() || own != null && !own.cancelled && !own.complete()
                || Conductor.roleOf(e) != null || !Participation.physicallyPresent(e)
                || e.offering().active() || !FamilyLife.ordinaryLandFree(e) || o.carry().carrying()) return null;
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
        meeting.clear();
        greeted = null;
        begun = e.level().getGameTime();
        pull = FamilyTableau.pull(e, Bonds.eitherMate(m, e) ? 1 : .85, m.getUUID());
        ring = FamilyTableau.ring(e, m, pull, GAP);
        waitedAt = 0;
        waitBand = Rules.waiting(e.life().personality().temperament(), Bonds.eitherMate(m, e), !o.adult(), pull);
        GameplayLog.event(e, "family", "birth attendance begun mother={} mate={} pull={} ring={} distance={} waits={}", mother, Bonds.eitherMate(m, e),
                Math.round(pull * 100) / 100.0, Math.round(ring * 100) / 100.0, Math.round(e.distanceTo(m) * 10) / 10.0, waitBand);
    }

    /** The pure rule of the wait. */
    static final class Rules {
        private Rules() {}

        /**
         * How a relative waits at the ring, from its own character and tie (no fixed assignment): the more it cares (the pull) the more the
         * wait works on it, as fretting for the impatient and as worry for the timid and tender (a mate more than a child), while a bold,
         * friendly and patient body, and a young one, looks forward to the newborn. The strongest of the three shows; ties go to worry.
         * {@code eager} is the star-eyed look forward, {@code concerned} the worried one, {@code anxious} the fretting wait.
         */
        static String waiting(Temperament t, boolean mate, boolean young, double pull) {
            double hope = (.4 * (1 - t.timid()) + .3 * Temperament.ramp(t.friendliness(), 20, 80) + .3 * t.patient()) * (1 - .5 * pull) + (young ? .1 : 0);
            double fret = pull * (1 - t.patient());
            double worry = pull * (.5 * t.timid() + .5 * t.caring()) * (mate ? 1 : .75);
            if (hope > fret && hope > worry) return "eager";
            return fret > worry ? "anxious" : "concerned";
        }

        /** How a parent looks forward to a child about to drop from the stalk: moved, proud, on edge, or simply eager. */
        static String forward(Temperament t) {
            double moved = .5 * t.caring() + .5 * t.attached(), proud = .75 * (1 - t.timid()) + .4 * t.cocky(), edge = .6 * t.timid() + .4 * (1 - t.patient()), eager = .62;
            double most = Math.max(Math.max(moved, proud), Math.max(edge, eager));
            return most == eager ? "eager" : most == moved ? "moved" : most == proud ? "proud" : "anxious";
        }
    }

    private YukkuriEntity mother() {
        return mother != null && o.level().getEntity(mother) instanceof YukkuriEntity m && m.isAlive() ? m : null;
    }

    @Override public boolean canContinue() {
        var m = mother();
        var e = me();
        if (m == null || !Participation.physicallyPresent(e) || e.offering().active()
                || !FamilyLife.ordinaryLandFree(e)
                || e.distanceToSqr(m) > 24 * 24 || e.level().getGameTime() - begun >= LIMIT) return false;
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
        var birth = m.family().liveBirth();
        var hello = birth.welcome(now);
        YukkuriEntity newborn = hello != null && o.level().getEntity(hello.baby()) instanceof YukkuriEntity b && b.isAlive() ? b : null;
        if (newborn != null && now - hello.tick() >= GREET_AFTER && !hello.baby().equals(greeted)) {
            greeted = hello.baby();
            endWaiting(e);
            greet(m, newborn);
        }
        var result = meeting.tick(e, m, () -> FamilyTableau.slot(e, m.position(), m, ring, at -> birth.clearForOnlooker(at) && meeting.available(at)),
                DRIFT, begun + LIMIT);
        switch (result) {
            case NO_SLOT -> { giveUp(m, "no_slot"); return; }
            case BLOCKED -> { giveUp(m, "slots_blocked"); return; }
            case MOVING -> { return; }
            case ARRIVED -> {
                markAtBirth(m);
                GameplayLog.event(e, "family", "birth attendance in place mother={} ring={}", mother, Math.round(e.distanceTo(m) * 10) / 10.0);
            }
            case STAYING -> { }
        }
        // Only at its place: on the way a look at the mother every tick would undo the walk's own turns.
        e.getLookControl().setLookAt(newborn != null ? newborn : m, 20, 20);
        if (newborn == null) {
            o.face(SurfaceApproach.yaw(e.position(), m.position()));
            showWait(e, now);
        }
    }

    /** The face of the wait at the ring: one beat of the individual's own feeling, played again each time it runs out for as long as the labour lasts. */
    private void showWait(YukkuriEntity e, long now) {
        if (e.hasReaction() || now - waitedAt < RETRY) return;
        waitedAt = now;
        var facts = Facts.of("").band(waitBand);
        if (Performances.play(e, "fear.birth_wait", facts))
            GameplayLog.limited(e, "family", "birth_wait", 200, "birth attendance waits feeling={} face={}", waitBand, Performances.face("fear.birth_wait", facts));
    }

    /**
     * A parent's own looking forward, by what happens on the stalk: under ripe fruit it holds its breath, when they are about to let go its own
     * feeling breaks out, and it is moved to tears only once the first child comes down. {@code before}: the beat it was in; returns the one it is in.
     */
    static String lookForward(YukkuriEntity e, String before, boolean soon, boolean falling) {
        var own = Rules.forward(e.life().personality().temperament());
        String beat = own.equals("moved") ? falling ? "moved" : "wet" : own.equals("anxious") ? falling ? "breath" : "anxious" : soon ? own : "breath";
        if (!beat.equals(before) && "joy.birth_await".equals(e.reactionEntry())) e.cancelReaction();
        if (!e.hasReaction()) Performances.play(e, "joy.birth_await", Facts.of("").band(beat));
        return beat;
    }

    /** The wait ends with the labour or the arrival of the newborn: its beat must not hold the face the greeting needs. */
    private void endWaiting(YukkuriEntity e) {
        if ("fear.birth_wait".equals(e.reactionEntry())) e.cancelReaction();
    }

    /** One try per labour: a body that found no way to its place stays where it is and goes on with its day. */
    private void giveUp(YukkuriEntity m, String why) {
        gaveUp = m.family().liveBirth().broodId();
        GameplayLog.event(me(), "family", "birth attendance gave up mother={} reason={} tried={}", mother, why, meeting.tried());
        o.stop();
    }

    private void markAtBirth(YukkuriEntity m) {
        var b = m.family().liveBirth() == null ? null : m.family().liveBirth().brood();
        if (b != null && me().getUUID().equals(b.father)) FamilyData.get(o.level()).markFatherAtBirth(b);
    }

    /**
     * The newborn greeted by this body's own character (no fixed script): a warm one is glad, a curious one stares in surprise, a
     * clinging older sibling who is neither warm nor patient pouts, the rest only look.
     */
    private void greet(YukkuriEntity m, YukkuriEntity newborn) {
        markAtBirth(m);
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
        else if (feeling.equals("curious")) Performances.play(e, "neutral.newborn_curious", Facts.of(""));
        GameplayLog.event(e, "family", "birth attendance greets newborn={} feeling={} mate={}", newborn.getUUID(), feeling, mate);
    }

    @Override public void stop() {
        if (mother != null) {
            var e = me();
            endWaiting(e);
            GameplayLog.event(e, "family", "birth attendance ended mother={} ticks={} in_place={}", mother, e.level().getGameTime() - begun, meeting.arrived());
        }
        mother = null;
        meeting.clear();
    }
}
