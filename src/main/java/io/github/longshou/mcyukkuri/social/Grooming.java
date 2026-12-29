package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.JunkContact;
import io.github.longshou.mcyukkuri.pet.WashProgression;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * Keeping clean by the body's own means: a soiled one licks itself over, and licks its mate or its young that is soiled, at its
 * side. A want like any other, so it waits for hunger, danger and sleep; the dirtier the coat, the more it asks. Grooming another
 * also draws the two closer.
 */
public final class Grooming extends DriveGoal implements MotorOwner {
    private static final double REACH = 6;
    /** Closeness gained per companion grooming round. */
    private static final int CLOSER = 2;
    private static final int APPROACH_LIMIT = 200;

    private final YukkuriEntity entity;
    private YukkuriEntity peer;
    private BlockPos rinseWater, rinseStand;
    private JunkContact lick;
    private boolean licked;
    private int ticks;
    private long nextGroomAt = Long.MIN_VALUE / 2;

    public Grooming(YukkuriEntity entity) {
        super(entity);
        this.entity = entity;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean free(YukkuriEntity body) {
        return body.isAlive() && !body.life().isSleeping() && !body.isInWaterOrBubble() && !body.isOnFire() && !body.isPanicking()
                && !body.childhood().isNewborn() && !body.coldStiff() && !body.body().dying() && !body.mind().nonYukkuri()
                && (body.onGround() || body.getVehicle() instanceof PlacedHatEntity);
    }

    private boolean handsOff(YukkuriEntity body) {
        long now = body.level().getGameTime();
        long ownerAt = body.lastOwnerAction();
        return !body.operations().active() && !body.operations().cooling()
                && now - body.life().lastWashAt() > WashProgression.SESSION_WINDOW
                && (ownerAt < 0 || now - ownerAt > GroomingRound.OWNER_PAUSE);
    }

    private boolean canContinue() {
        var p = entity.life().personality();
        return free(entity) && handsOff(entity) && entity.level().getGameTime() >= nextGroomAt
                && !entity.life().groggyScoldPending()
                && !entity.life().hasUrgentNeed() && entity.life().mealTicks() == 0 && !Participation.distressed(entity)
                && entity.mind().unease() < LeisureMath.leisureUneaseEnd(p.boldness(), p.selfControl())
                && !entity.family().active() && !entity.pet().busy() && !entity.dailyLife().active() && !entity.groupInteraction().active()
                && !entity.isCommandPlaying() && !entity.family().carry().carrying()
                && entity.component(YukkuriComponents.MOUTH).freeForExternalWork();
    }

    @Override protected boolean eligible() {
        return keepRunningOr(() -> GroomingRound.mayRun(canContinue(), entity.hasReaction(), true));
    }

    private static boolean soiled(YukkuriEntity body, float under) { return body.life().hygiene() < under; }

    /** Its mate or its own young within reach whose coat asks for a lick, the dirtiest first. */
    private YukkuriEntity soiledCompanion() {
        YukkuriEntity found = null;
        for (var other : entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(REACH, 2, REACH),
                y -> y != entity && soiled(y, GroomingRound.PEER_MINDS))) {
            if (!free(other) || !handsOff(other) || other.getVehicle() != null || !(Bonds.eitherMate(entity, other) || entity.family().caresFor(other))
                    || !entity.life().canRecognize(other) || !entity.hasLineOfSight(other)) continue;
            if (found == null || other.life().hygiene() < found.life().hygiene()) found = other;
        }
        return found;
    }

    @Override protected List<Desire> wants() {
        float own = entity.life().hygiene();
        float unease = entity.mind().unease();
        var other = entity.getVehicle() == null ? soiledCompanion() : null;
        var p = entity.life().personality();
        double self = GroomingRound.selfWant(own, unease, p.boldness(), p.selfControl());
        if (own < 60 && entity.getVehicle() == null && entity.family().washUrgency(false) > 0) {
            boolean waterNear = entity.life().nearestRinseWater(8) != null;
            self += entity.family().washUrgency(waterNear);
        }
        double theirs = other == null ? 0 : GroomingRound.peerWant(other.life().hygiene(), unease,
                p.boldness(), p.selfControl(), p.temperament().caring(),
                YukkuriWorldData.get((ServerLevel) entity.level()).affinity(entity.getUUID(), other.getUUID()));
        if (self <= 0 && theirs <= 0) return List.of();
        var target = theirs > self ? other : null;
        UUID id = target == null ? null : target.getUUID();
        return List.of(Desire.offer("daily", "groom", id, Math.max(self, theirs),
                target == null ? 0 : entity.distanceTo(target), Tier.ORDINARY,
                () -> List.of((int) (entity.life().hygiene() / 10), target == null ? -1 : (int) (target.life().hygiene() / 10), entity.blockPosition()),
                () -> target == null ? "own_coat" : "companion=" + target.getUUID()));
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var id = offer.desire().target();
        peer = id != null && ((ServerLevel) entity.level()).getEntity((UUID) id) instanceof YukkuriEntity y ? y : null;
        if (id != null && peer == null) return false;
        lick = null;
        licked = false;
        ticks = 0;
        rinseWater = rinseStand = null;
        if (peer == null && entity.getVehicle() == null && entity.life().hygiene() < 60 && entity.family().washUrgency(false) > 0) {
            var water = entity.life().nearestRinseWater(8);
            var stand = entity.life().waterBankStand(water);
            if (water != null && stand != null) { rinseWater = water; rinseStand = stand; }
        }
        return true;
    }

    @Override public boolean stillValid() {
        return !licked && GroomingRound.mayRun(canContinue(), entity.hasReaction(), lick == null)
                && (peer == null || free(peer) && handsOff(peer) && peer.getVehicle() == null
                && entity.distanceToSqr(peer) <= (REACH + 2) * (REACH + 2));
    }

    @Override public Commitment commitment() { return Commitment.SOFT; }

    @Override public double progress() { return lick == null ? 0 : .5; }

    @Override public ExecutorGate.Step advance() {
        if (licked) return ExecutorGate.Step.DONE;
        if (lick != null) return entity.motor().current() == lick ? ExecutorGate.Step.RUNNING : ExecutorGate.Step.FAILED;
        if (peer != null) {
            double gap = (entity.getBbWidth() + peer.getBbWidth()) * .5 + .1;
            if (entity.distanceToSqr(peer) > (gap + .15) * (gap + .15)) {
                Vec3 stand = SurfaceApproach.beside(entity, peer.position(), gap, peer, at -> true);
                if (stand == null || ++ticks > APPROACH_LIMIT) return ExecutorGate.Step.FAILED;
                return SurfaceApproach.walkResult(entity, stand, peer, 1) == SurfaceApproach.Result.BLOCKED
                        ? ExecutorGate.Step.FAILED : ExecutorGate.Step.RUNNING;
            }
            SurfaceApproach.stopWalking(entity);
            Motor.face(entity, SurfaceApproach.yaw(entity.position(), peer.position()));
        } else if (rinseWater != null && rinseStand != null) {
            var standPos = Vec3.atBottomCenterOf(rinseStand);
            if (entity.distanceToSqr(standPos) > 1.25 * 1.25) {
                if (++ticks > APPROACH_LIMIT || SurfaceApproach.walkResult(entity, standPos, null, 1) == SurfaceApproach.Result.BLOCKED) {
                    rinseWater = rinseStand = null;
                } else return ExecutorGate.Step.RUNNING;
            } else {
                SurfaceApproach.stopWalking(entity);
                Motor.face(entity, SurfaceApproach.yaw(entity.position(), Vec3.atCenterOf(rinseWater)));
                float before = entity.life().hygiene();
                entity.life().poolRinse();
                licked = true;
                nextGroomAt = GroomingRound.nextAt(entity.level().getGameTime());
                GameplayLog.event(entity, "social", "groomed subject=water_rinse water={} hygiene={} -> {}",
                        rinseWater.toShortString(), Math.round(before), Math.round(entity.life().hygiene()));
                return ExecutorGate.Step.DONE;
            }
        }
        var subject = peer == null ? entity : peer;
        lick = new JunkContact(YukkuriAction.COMFORT_LICK, "relieved", null, () -> groom(subject), this::free);
        return entity.motor().run(this, lick) ? ExecutorGate.Step.RUNNING : ExecutorGate.Step.FAILED;
    }

    private boolean groom(YukkuriEntity subject) {
        if (!GroomingRound.mayRun(canContinue(), entity.hasReaction(), false)
                || (subject != entity && (!free(subject) || !handsOff(subject)))) return false;
        float before = subject.life().hygiene();
        subject.life().changeHygiene(GroomingRound.ROUND);
        if (subject != entity) {
            var relations = YukkuriWorldData.get((ServerLevel) entity.level());
            relations.relate(entity.getUUID(), subject.getUUID(), CLOSER);
            relations.relate(subject.getUUID(), entity.getUUID(), CLOSER);
        }
        licked = true;
        nextGroomAt = GroomingRound.nextAt(entity.level().getGameTime());
        GameplayLog.event(entity, "social", "groomed subject={} hygiene={} -> {}", subject == entity ? "self" : subject.getUUID(),
                Math.round(before), Math.round(subject.life().hygiene()));
        return true;
    }

    @Override public void end(String reason) {
        entity.motor().cancel(this, "groom_ended");
        SurfaceApproach.halt(entity);
        peer = null;
        rinseWater = rinseStand = null;
        lick = null;
    }

    @Override public String ownerId() { return "groom"; }
    @Override public boolean active() { return lick != null && entity.motor().current() == lick; }
}
