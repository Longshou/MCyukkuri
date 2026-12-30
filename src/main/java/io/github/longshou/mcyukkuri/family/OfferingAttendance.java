package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.intent.Conductor;
import io.github.longshou.mcyukkuri.mind.GriefMath;
import io.github.longshou.mcyukkuri.mind.Sweetness;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.world.phys.Vec3;

/**
 * The recipient and witnessing kin (awake, free babies, older siblings and non-starving mate) who perceive
 * {@link Cue#OFFERING_CALL} gather round a parent performing 「请吃了我」 via {@link FamilyTableau}: the recipient holds
 * the front slot, devoted kin stand closest ({@code pull >= 0.7}) drooping or trembling and up to two cry
 * {@code offer_witness_plea} during INSIST by closeness, mild kin stand farther back in silent {@code teary_frown}, and
 * cold kin stay away. Asleep, carried, mouth/hat-held or carrier-awaited babies stay where they are. The front
 * parent–recipient corridor and the ±0.9 lateral split clearance stay open for the cleave.
 */
final class OfferingAttendance implements TableauAttendee {
    private static final int LIMIT = 1200;
    private static final double DRIFT = 1.0, RECIPIENT_DRIFT = 0.6;
    private static final double FRONT_GAP = 0.45, RING_GAP = 0.7;

    /** Pure attendance, candidate-pick, plea-timing and split-corridor rules (no Minecraft types; unit-tested directly). */
    static final class Rules {
        static final double MATE_TIE = 1.0, CHILD_TIE = 0.85, DEVOTED_PULL = 0.7;
        static final double CORRIDOR_RADIUS = 0.8, SPLIT_CLEAR_X = 0.9, SPLIT_CLEAR_Z = 0.8;

        private Rules() {}

        static boolean canBegin(boolean sleeping, boolean ordinaryLandFree, boolean bracingForPickup, boolean busy) {
            return !sleeping && ordinaryLandFree && !bracingForPickup && !busy;
        }

        static boolean canHold(boolean sleeping, boolean ordinaryLandFree, boolean bracingForPickup, boolean dying) {
            return !sleeping && ordinaryLandFree && !bracingForPickup && !dying;
        }

        static boolean eligibleOffer(boolean gaveUp, boolean isRecipient, boolean awaitsCarrier) {
            return !gaveUp && (isRecipient || !awaitsCarrier);
        }

        static double kinTie(boolean mate, boolean childOfParent) {
            return mate ? MATE_TIE : childOfParent ? CHILD_TIE : 0.0;
        }

        static boolean inRange(boolean comes, double distance, double reach) {
            return comes && distance <= reach;
        }

        static boolean prefers(boolean candidateRecipient, double candidatePull, double candidateDistSqr,
                               boolean bestRecipient, double bestPull, double bestDistSqr) {
            return candidateRecipient && !bestRecipient
                    || candidateRecipient == bestRecipient && (candidatePull > bestPull
                    || candidatePull == bestPull && candidateDistSqr < bestDistSqr);
        }

        static boolean devoted(double pull) {
            return pull >= DEVOTED_PULL;
        }

        static int pleaDelay(double distance) {
            return 15 + Math.min(20, (int) Math.round(distance * 5));
        }

        static boolean clearForSplit(double dx, double dz, double fwdX, double fwdZ,
                                     double rightX, double rightZ, double corrLen) {
            double zLoc = dx * fwdX + dz * fwdZ;
            double xLoc = dx * rightX + dz * rightZ;
            if (zLoc > -0.2 && zLoc < corrLen && Math.abs(xLoc) < CORRIDOR_RADIUS) return false;
            return !(Math.abs(xLoc) <= SPLIT_CLEAR_X && Math.abs(zLoc) <= SPLIT_CLEAR_Z);
        }
    }

    private final FamilyLife o;
    private UUID parent, offerId, gaveUpOfferId;
    private final FamilyTableau.Attendance meeting = new FamilyTableau.Attendance();
    private boolean recipient, pleaded, askSeen, insistSeen, crackSeen;
    private long begun;
    private double pull, ring;

    OfferingAttendance(FamilyLife owner) { o = owner; }

    @Override @Nullable public Vec3 standingAt() { return o.task() == FamilyLife.Task.ATTEND ? meeting.stand() : null; }
    /** True while this body is actively attending an offering as its designated recipient (urgent hunger must not stop it). */
    boolean isRecipient() { return recipient; }
    /** Read-only peek: whether an awake, free offering call currently names this body as its recipient. */
    boolean hasRecipientCall() {
        var e = me();
        if (e.level().isClientSide || o.laboring() || Conductor.roleOf(e) != null || o.carry().carrying()
                || e.offering().active() || e.body().dying() || e.life().isSleeping()
                || !FamilyLife.ordinaryLandFree(e)) return false;
        return !e.level().getEntitiesOfClass(YukkuriEntity.class, e.getBoundingBox().inflate(FamilyTableau.reach(1)),
                p -> p != e && p.isAlive() && p.offering().gathering() && e.getUUID().equals(p.offering().recipient())
                        && (p.offering().offerId() == null || !p.offering().offerId().equals(gaveUpOfferId))
                        && e.life().canRecognize(p)
                        && Senses.perceives(e, p.getEyePosition(), null, Cue.OFFERING_CALL) != null).isEmpty();
    }

    private YukkuriEntity me() { return o.entity(); }

    @Override @Nullable public YukkuriEntity pick() {
        var e = me();
        var own = o.brood();
        boolean baseBusy = o.laboring() || Conductor.roleOf(e) != null || o.carry().carrying()
                || e.offering().active() || e.body().dying();
        boolean pregnantBusy = own != null && !own.cancelled && !own.complete();
        if (e.level().isClientSide || !Rules.canBegin(e.life().isSleeping(), FamilyLife.ordinaryLandFree(e),
                ParentCarry.bracingForPickup(e), baseBusy)) return null;
        boolean awaitsCarrier = ParentCarry.awaitsCarrier(e);
        YukkuriEntity best = null;
        boolean bestRecipient = false;
        double bestPull = 0;
        double bestDistSqr = Double.POSITIVE_INFINITY;
        for (var p : e.level().getEntitiesOfClass(YukkuriEntity.class, e.getBoundingBox().inflate(FamilyTableau.reach(1)),
                p -> p != e && p.isAlive() && p.offering().gathering())) {
            UUID id = p.offering().offerId();
            boolean isRecipient = e.getUUID().equals(p.offering().recipient());
            if (!isRecipient && pregnantBusy) continue;
            if (!Rules.eligibleOffer(id != null && id.equals(gaveUpOfferId), isRecipient, awaitsCarrier)) continue;
            double tie = isRecipient ? Rules.MATE_TIE : Rules.kinTie(Bonds.eitherMate(p, e), Bonds.parentOf(p, e));
            if (tie == 0) continue;
            double candidatePull = isRecipient ? 1.0 : FamilyTableau.pull(e, tie, p.getUUID());
            double distSqr = e.distanceToSqr(p);
            if (!isRecipient && !Rules.inRange(FamilyTableau.comes(candidatePull), Math.sqrt(distSqr), FamilyTableau.reach(candidatePull))) continue;
            if (!e.life().canRecognize(p) || Senses.perceives(e, p.getEyePosition(), null, Cue.OFFERING_CALL) == null) continue;
            if (best == null || Rules.prefers(isRecipient, candidatePull, distSqr, bestRecipient, bestPull, bestDistSqr)) {
                best = p;
                bestRecipient = isRecipient;
                bestPull = candidatePull;
                bestDistSqr = distSqr;
            }
        }
        return best;
    }

    @Override public void begin(YukkuriEntity p) {
        var e = me();
        parent = p.getUUID();
        offerId = p.offering().offerId();
        recipient = e.getUUID().equals(p.offering().recipient());
        meeting.clear();
        pleaded = askSeen = insistSeen = crackSeen = false;
        begun = e.level().getGameTime();
        if (recipient) {
            pull = 1.0;
            ring = p.getBbWidth() / 2.0 + e.getBbWidth() / 2.0 + FRONT_GAP;
        } else {
            double tie = Rules.kinTie(Bonds.eitherMate(p, e), true);
            pull = FamilyTableau.pull(e, tie, p.getUUID());
            ring = FamilyTableau.ring(e, p, pull, RING_GAP);
        }
        GameplayLog.event(e, "family", "offering attendance begun parent={} role={} pull={} ring={} distance={}",
                parent, recipient ? "recipient" : Rules.devoted(pull) ? "devoted" : "mild",
                Math.round(pull * 100) / 100.0, Math.round(ring * 100) / 100.0, Math.round(e.distanceTo(p) * 10) / 10.0);
    }

    @Nullable private YukkuriEntity parent() {
        return parent != null && o.level().getEntity(parent) instanceof YukkuriEntity p && p.isAlive() ? p : null;
    }

    @Override public boolean canContinue() {
        var p = parent();
        var e = me();
        if (p == null || !Rules.canHold(e.life().isSleeping(), FamilyLife.ordinaryLandFree(e),
                ParentCarry.bracingForPickup(e), e.body().dying())
                || e.distanceToSqr(p) > 24 * 24 || e.level().getGameTime() - begun >= LIMIT) return false;
        return p.offering().gathering() && (offerId == null || offerId.equals(p.offering().offerId()));
    }

    @Override public void tick() {
        var e = me();
        var p = parent();
        if (p == null) return;
        double drift = recipient ? RECIPIENT_DRIFT : DRIFT;
        if (recipient) tickRecipient(e, p);
        var result = meeting.tick(e, p, () -> chooseSlot(e, p), drift, begun + LIMIT);
        switch (result) {
            case NO_SLOT -> { giveUp(p, "no_slot"); return; }
            case BLOCKED -> { giveUp(p, "slots_blocked"); return; }
            case MOVING -> { return; }
            case ARRIVED -> GameplayLog.event(e, "family", "offering attendance in place parent={} role={} ring={}",
                        parent, recipient ? "recipient" : Rules.devoted(pull) ? "devoted" : "mild",
                        Math.round(e.distanceTo(p) * 10) / 10.0);
            case STAYING -> { }
        }
        // Only at its place: on the way a look at the parent every tick would undo the walk's own turns.
        e.getLookControl().setLookAt(p, 20, 20);
        o.face(SurfaceApproach.yaw(e.position(), p.position()));
        if (!recipient) tickOnlooker(e, p);
    }

    /** The recipient's own response to what it hears and sees of the offering: it cries refusal or asks, and the loss it feels is its own. */
    private void tickRecipient(YukkuriEntity e, YukkuriEntity p) {
        var offer = p.offering();
        boolean weeps = !e.life().personality().temperament().is(Gate.SELFISH);
        if (offer.asking() && !askSeen) {
            askSeen = true;
            e.life().interrupt();
            Performances.play(e, weeps ? "sad.offering_child_refused" : "sad.offering_child_asks", Facts.of(weeps ? "offer_refuse" : ""));
            e.beat("self_offer_child_ask", weeps ? "offer_refuse" : "");
            loss(e, p, GriefMath.offerAskMag(1f));
        }
        if (offer.insisting() && !insistSeen) {
            insistSeen = true;
            Performances.play(e, weeps ? "sad.offering_child_insist" : "sad.offering_child_asks", Facts.of(weeps ? "offer_refuse" : ""));
            e.beat("self_offer_child_insist", weeps ? "offer_refuse" : "");
            loss(e, p, GriefMath.offerInsistMag(1f));
        }
        if (offer.cracked() && !crackSeen) {
            crackSeen = true;
            if (!e.body().dying() && e.distanceToSqr(p) <= 144) {
                Performances.play(e, "sad.offering_child_crack", Facts.of(""));
                e.beat("self_offer_child_crack", "");
            }
        }
    }

    private static void loss(YukkuriEntity e, YukkuriEntity p, float scale) {
        float bond = io.github.longshou.mcyukkuri.social.Bonds.bondStrength(e, p.getUUID(), p.family().partner());
        if (bond > 0 && scale > 0)
            e.mind().emotionalBlow(bond, 1.15f, 1f, scale, false, "offering", GriefMath.kinLossId(p.getUUID()), null);
    }

    private void tickOnlooker(YukkuriEntity e, YukkuriEntity p) {
        boolean devoted = Rules.devoted(pull);
        boolean timid = devoted && e.life().personality().temperament().is(Gate.TIMID);
        String band = devoted ? timid ? "devoted_timid" : "devoted" : "mild";
        if (devoted && !pleaded && p.offering().insisting()) {
            int delay = Rules.pleaDelay(e.distanceTo(p));
            if (p.offering().phaseTicks() >= delay && p.offering().claimWitnessPlea()) {
                pleaded = true;
                boolean shown = Performances.play(e, "sad.offer_witness_plea",
                        Facts.of("offer_witness_plea").band(timid ? "devoted_timid" : "devoted"));
                e.beat("offer_witness_plea", "offer_witness_plea");
                GameplayLog.event(e, "offering", "witness plea parent={} line=offer_witness_plea shown={} pull={}",
                        parent, shown, Math.round(pull * 100) / 100.0);
                return;
            }
        }
        if (!e.hasReaction()) {
            if (pleaded) Performances.play(e, "sad.offer_witness_plea", Facts.of("").band(timid ? "devoted_timid" : "devoted"));
            else Performances.play(e, "sad.offer_onlooker", Facts.of("").band(band));
        }
    }

    @Nullable private Vec3 chooseSlot(YukkuriEntity e, YukkuriEntity p) {
        Vec3 fwd = forwardAxis(p);
        if (recipient) {
            var site = p.offering().meetingStand();
            if (site != null && meeting.available(site)) return site;
            Vec3 ideal = SurfaceApproach.floor(e, p.position().add(fwd.scale(ring)));
            if (ideal != null && meeting.available(ideal) && SurfaceApproach.roomAt(e, ideal, p)) return ideal;
            return FamilyTableau.slot(e, p.position(), p, ring, meeting::available);
        }
        Vec3 right = new Vec3(-fwd.z, 0, fwd.x);
        var rec = p.offering().recipientEntity();
        double corrLen = rec == null ? 2.0 : Math.max(1.5, rec.position().subtract(p.position()).horizontalDistance() + 0.5);
        return FamilyTableau.slot(e, p.position(), p, ring,
                at -> clearForSplit(p.position(), fwd, right, corrLen, at) && meeting.available(at));
    }

    private static Vec3 forwardAxis(YukkuriEntity p) {
        var rec = p.offering().recipientEntity();
        if (rec != null) {
            double dx = rec.getX() - p.getX(), dz = rec.getZ() - p.getZ();
            double len = Math.hypot(dx, dz);
            if (len > 1e-4) return new Vec3(dx / len, 0, dz / len);
        }
        double rad = Math.toRadians(p.yBodyRot);
        return new Vec3(-Math.sin(rad), 0, Math.cos(rad));
    }

    static boolean clearForSplit(Vec3 origin, Vec3 fwd, Vec3 right, double corrLen, Vec3 at) {
        return Rules.clearForSplit(at.x - origin.x, at.z - origin.z, fwd.x, fwd.z, right.x, right.z, corrLen);
    }

    private void giveUp(YukkuriEntity p, String why) {
        gaveUpOfferId = p.offering().offerId();
        GameplayLog.event(me(), "family", "offering attendance gave up parent={} reason={} tried={}", parent, why, meeting.tried());
        o.stop();
    }

    @Override public void stop() {
        if (parent != null) {
            var e = me();
            GameplayLog.event(e, "family", "offering attendance ended parent={} role={} ticks={} in_place={}",
                    parent, recipient ? "recipient" : Rules.devoted(pull) ? "devoted" : "mild",
                    e.level().getGameTime() - begun, meeting.arrived());
        }
        parent = null;
        offerId = null;
        meeting.clear();
        recipient = pleaded = askSeen = insistSeen = crackSeen = false;
    }
}
