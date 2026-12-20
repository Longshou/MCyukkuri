package io.github.longshou.mcyukkuri.pet.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.event.WildEventData.Scene;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.pet.social.BadgeArcPlan.Action;
import io.github.longshou.mcyukkuri.pet.social.BadgeArcPlan.Step;
import io.github.longshou.mcyukkuri.pet.social.BadgeArcPlan.Target;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * The body's own {@link DriveGoal} executor for a badge arc beat.
 * Competes in the body's chooser as ordinary wants (never above urgent danger, commands, leads, life needs, or migration).
 * Pursuit runs through {@link GoTo.Travel}; retreat picks a dry stand through {@code FlightPlanner} and ends on the body's
 * own clearance/sight/blocked facts rather than a timer.
 */
public final class BadgeArcGoal extends DriveGoal {
    private static final int APPROACH_LEG_TICKS = 200, RETREAT_LEG_TICKS = 260;

    private final YukkuriEntity entity;
    private final GoTo.Travel travel = new GoTo.Travel();
    private Step currentStep;
    private UUID retreatScene;
    private int retreatBeat = -1;
    private Vec3 retreatStand;

    public BadgeArcGoal(YukkuriEntity entity) {
        super(entity);
        this.entity = entity;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private Scene activeScene() {
        if (!(entity.level() instanceof ServerLevel level)) return null;
        return BadgeArcs.activeScene(level, entity);
    }

    @Override protected boolean eligible() {
        if (!BadgeArcs.running(entity) || !BadgeArcs.canMove(entity) || entity.life().mealTicks() != 0) return false;
        if (entity.life().hasUrgentNeed() && !BadgeArcs.handlesFoodHunger(entity)) return false;
        if (entity.outing().onEscortLead() && BadgeArcs.optional(entity)) return false;
        var scene = activeScene();
        return scene != null && BadgeArcs.plan(entity, scene) != null;
    }

    @Override protected List<Desire> wants() {
        var scene = activeScene();
        if (scene == null) return List.of();
        var step = BadgeArcs.plan(entity, scene);
        if (step == null) return List.of();
        var level = (ServerLevel) entity.level();
        Object targetKey = targetKey(level, scene, step);
        double dist = targetDistance(level, scene, step);
        int beat = scene.responses;
        UUID sid = scene.id;
        BlockPos pos = entity.blockPosition();
        return List.of(Desire.offer("badge", step.intentId(), targetKey, step.score(), dist, Tier.ORDINARY,
                () -> List.of(sid, beat, pos, targetKey),
                () -> "arc=" + scene.card + " beat=" + beat));
    }

    @Override public boolean refusesWhenDeclined() { return true; }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var scene = activeScene();
        if (scene == null) return false;
        currentStep = BadgeArcs.plan(entity, scene);
        return currentStep != null;
    }

    @Override public boolean stillValid() {
        var scene = activeScene();
        return scene != null && BadgeArcs.plan(entity, scene) != null;
    }

    @Override public Commitment commitment() {
        return currentStep != null && currentStep.boundBeat() ? Commitment.HARD : Commitment.SOFT;
    }

    @Override public ExecutorGate.Step advance() {
        var scene = activeScene();
        if (scene == null || !(entity.level() instanceof ServerLevel level)) return ExecutorGate.Step.DONE;
        var step = BadgeArcs.plan(entity, scene);
        if (step == null) return ExecutorGate.Step.DONE;
        currentStep = step;
        var observer = BadgeArcs.member(level, scene, 0);
        var subject = BadgeArcs.member(level, scene, 1);
        if (observer == null || subject == null) return ExecutorGate.Step.DONE;

        return switch (step.action()) {
            case BEG_MOVE -> {
                travel.stop();
                if (scene.begging != null) scene.begging.move(level, entity, observer, subject);
                yield ExecutorGate.Step.RUNNING;
            }
            case HOLD -> {
                travel.stop();
                entity.getNavigation().stop();
                lookAt(resolveTarget(level, scene, step.target(), observer, subject));
                yield ExecutorGate.Step.RUNNING;
            }
            case APPROACH_ENTITY -> {
                var target = resolveTarget(level, scene, step.target(), observer, subject);
                if (target == null) {
                    travel.stop();
                    entity.getNavigation().stop();
                    yield ExecutorGate.Step.RUNNING;
                }
                lookAt(target);
                double stopSqr = step.stopDistSqr();
                if (entity.distanceToSqr(target) <= stopSqr) {
                    travel.stop();
                    entity.getNavigation().stop();
                    yield ExecutorGate.Step.RUNNING;
                }
                var stand = Vec3.atBottomCenterOf(target.blockPosition());
                if (travel.admits(entity, stand)) {
                    travel.tick(step.intentId(), entity, stand, step.speed(),
                            level.getGameTime() + APPROACH_LEG_TICKS,
                            () -> !target.isAlive() || entity.distanceToSqr(target) <= stopSqr);
                } else {
                    travel.stop();
                }
                yield ExecutorGate.Step.RUNNING;
            }
            case APPROACH_HOME -> {
                var home = subject.life().home();
                if (home == null) {
                    travel.stop();
                    entity.getNavigation().stop();
                    yield ExecutorGate.Step.RUNNING;
                }
                double stopSqr = step.stopDistSqr();
                if (entity.blockPosition().distSqr(home.pos()) <= stopSqr) {
                    travel.stop();
                    entity.getNavigation().stop();
                    yield ExecutorGate.Step.RUNNING;
                }
                var stand = Vec3.atBottomCenterOf(home.pos());
                if (travel.admits(entity, stand)) {
                    travel.tick(step.intentId(), entity, stand, step.speed(),
                            level.getGameTime() + APPROACH_LEG_TICKS,
                            () -> entity.blockPosition().distSqr(home.pos()) <= stopSqr);
                } else {
                    travel.stop();
                }
                yield ExecutorGate.Step.RUNNING;
            }
            case RETREAT -> runRetreat(level, scene, step, observer, subject);
        };
    }

    private ExecutorGate.Step runRetreat(ServerLevel level, Scene scene, Step step,
                                         YukkuriEntity observer, YukkuriEntity subject) {
        var from = resolveTarget(level, scene, step.target(), observer, subject);
        if (from == null) {
            BadgeArcs.noteRetreatEnded(scene.id, entity.getUUID());
            clearRetreat();
            return ExecutorGate.Step.DONE;
        }
        if (BadgeArcs.retreatDone(scene, entity, from, step.clearance())) {
            BadgeArcs.noteRetreatEnded(scene.id, entity.getUUID());
            clearRetreat();
            return ExecutorGate.Step.DONE;
        }
        if (!scene.id.equals(retreatScene) || scene.responses != retreatBeat) {
            retreatScene = scene.id;
            retreatBeat = scene.responses;
            retreatStand = entity.status().reactions().threat().flight().destination(from.position(), step.clearance());
        }
        if (retreatStand == null) {
            // Boxed in / no dry exit: record the real fact so the retreat ends instead of looping.
            BadgeArcs.noteRetreatEnded(scene.id, entity.getUUID());
            clearRetreat();
            return ExecutorGate.Step.DONE;
        }
        var result = travel.tick(step.intentId(), entity, retreatStand, step.speed(),
                level.getGameTime() + RETREAT_LEG_TICKS,
                () -> BadgeArcs.retreatDone(scene, entity, from, step.clearance()));
        if (result == IntentRunner.Result.DONE || result == IntentRunner.Result.EXHAUSTED) {
            BadgeArcs.noteRetreatEnded(scene.id, entity.getUUID());
            clearRetreat();
            return ExecutorGate.Step.DONE;
        }
        return ExecutorGate.Step.RUNNING;
    }

    private void clearRetreat() {
        travel.stop();
        entity.getNavigation().stop();
        retreatScene = null;
        retreatBeat = -1;
        retreatStand = null;
    }

    @Override public void end(String reason) {
        clearRetreat();
        currentStep = null;
    }

    private void lookAt(Entity target) {
        if (target != null) entity.getLookControl().setLookAt(target, 30, 30);
    }

    private Entity resolveTarget(ServerLevel level, Scene scene, Target target,
                                 YukkuriEntity observer, YukkuriEntity subject) {
        return switch (target) {
            case NONE -> null;
            case OBSERVER -> observer;
            case SUBJECT -> subject;
            case EXTRA -> BadgeArcs.member(level, scene, 2);
            case OWNER -> BadgeSocial.ownerWithin(level, subject, 24);
            case PLAYER -> scene.player == null ? null : level.getPlayerByUUID(scene.player);
        };
    }

    private Object targetKey(ServerLevel level, Scene scene, Step step) {
        if (step.action() == Action.APPROACH_HOME) {
            var subject = BadgeArcs.member(level, scene, 1);
            var home = subject == null ? null : subject.life().home();
            return home == null ? scene.id : home.pos();
        }
        var observer = BadgeArcs.member(level, scene, 0);
        var subject = BadgeArcs.member(level, scene, 1);
        var resolved = resolveTarget(level, scene, step.target(), observer, subject);
        return resolved == null ? scene.id : resolved.getUUID();
    }

    private double targetDistance(ServerLevel level, Scene scene, Step step) {
        if (step.action() != Action.APPROACH_ENTITY) return 0;
        var observer = BadgeArcs.member(level, scene, 0);
        var subject = BadgeArcs.member(level, scene, 1);
        var resolved = resolveTarget(level, scene, step.target(), observer, subject);
        return resolved == null ? 0 : entity.distanceTo(resolved);
    }
}
