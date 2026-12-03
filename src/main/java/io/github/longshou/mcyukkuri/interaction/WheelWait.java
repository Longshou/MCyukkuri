package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
import io.github.longshou.mcyukkuri.interaction.WheelWaitMath.AfterQuestion;
import io.github.longshou.mcyukkuri.interaction.WheelWaitMath.Role;
import io.github.longshou.mcyukkuri.interaction.WheelWaitMath.Subject;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.status.Reactions;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Runtime-only waiting behaviour while a player holds the care wheel open on this yukkuri.
 * Carried by {@code ConscienceGoal} (no separate Goal), never saved to NBT.
 *
 * <p>Lifecycle: {@link Phase#ATTENDING} (stops non-urgent activity, faces and looks up at player; fearful non-owners keep
 * comfort distance) -> {@link Phase#QUESTIONED} (tilted-head {@code THINK} clip, '?' face, short existing line) -> either
 * {@link Phase#KEEPING} (bounded extra wait) or wandering off on its own. Ends immediately on wheel close, wheel action,
 * player leaving/out-of-sight, preemption by urgent needs/danger/operations, or timeout.
 */
public final class WheelWait {
    private enum Phase { NONE, ATTENDING, QUESTIONED, KEEPING }

    /** Non-owner wheel open reach (matches {@code WheelService.REACH}). */
    private static final double NON_OWNER_REACH = 5.0;
    private static final int RETREAT_REPLAN_TICKS = 20;

    private final YukkuriEntity body;
    private Phase phase = Phase.NONE;
    private UUID playerId;
    private Subject subject;
    private long hardDeadline;
    private long unseenSince = -1;
    private int waited, questionAt, decideAt, extraEnd;
    private Vec3 retreatStand;
    private long nextRetreatPick;

    public WheelWait(YukkuriEntity body) { this.body = body; }

    /** True while this yukkuri is actively waiting for a player's open care wheel. */
    public boolean active() {
        if (phase == Phase.NONE) return false;
        expireCheck();
        return phase != Phase.NONE;
    }

    /** The player currently holding the wheel open on this yukkuri, or null when inactive/absent. */
    public Player player() {
        if (playerId == null) return null;
        var found = body.level().getPlayerByUUID(playerId);
        return found != null && found.isAlive() && !found.isRemoved() && !found.isSpectator()
                && found.level() == body.level() ? found : null;
    }

    /**
     * Called when {@code player} opens the care wheel on this body.
     * Re-opening on the same player while already waiting (e.g. switching to the full wheel) keeps the ongoing wait.
     */
    public boolean begin(Player player) {
        if (player == null || body.level().isClientSide) return false;
        if (phase != Phase.NONE && player.getUUID().equals(playerId)) {
            expireCheck();
            if (phase != Phase.NONE) return true;
        }
        if (phase != Phase.NONE) end("replaced");
        if (!canHoldBody() || !withinReach(player, isOwnPet(player)) || !perceivedOnOpen(player)) return false;

        long now = body.level().getGameTime();
        subject = snapshot(player);
        phase = Phase.ATTENDING;
        playerId = player.getUUID();
        hardDeadline = now + WheelWaitMath.MAX_TOTAL_TICKS;
        unseenSince = -1;
        waited = 0;
        questionAt = WheelWaitMath.questionTicks(subject);
        decideAt = questionAt + WheelWaitMath.followTicks(subject);
        extraEnd = Math.min(WheelWaitMath.MAX_TOTAL_TICKS, decideAt + WheelWaitMath.extraWaitTicks(subject));
        retreatStand = null;
        nextRetreatPick = 0;

        double comfort = WheelWaitMath.comfortDistance(subject);
        GameplayLog.event(body, "interaction",
                "wheel_wait started role={} badge={} questionAt={} decideAt={} comfort={} player={}",
                subject.role(), subject.badgeGrade(), questionAt, decideAt,
                Math.round(comfort * 10) / 10.0, playerId);
        return true;
    }

    /** Ends the wait immediately if it belongs to {@code id}. */
    public void endFor(UUID id, String reason) {
        if (phase != Phase.NONE && id != null && id.equals(playerId)) end(reason);
    }

    /** Ends the wait regardless of player (penance, rule catch, owner change, etc.). */
    public void cancel(String reason) {
        if (phase != Phase.NONE) end(reason);
    }

    /**
     * Passive per-tick validity and timeout check (called from {@code PetLife.tick()}).
     * Never moves the body, writes velocity/facing or calls {@code motor().run}.
     */
    public void expireCheck() {
        if (phase == Phase.NONE) return;
        String why = lapseReason();
        if (why != null) end(why);
    }

    /** Called by {@code ConscienceGoal.start()} when the goal picks up the active wheel wait. */
    public void goalStarted() {
        if (phase == Phase.NONE || subject == null || waited > 0) return;
        String face = WheelWaitMath.openingFace(subject);
        if (!face.isEmpty()) body.showReaction(face, "", FaceTier.Tier.SHORT);
    }

    /** Called each tick by {@code ConscienceGoal.tick()} while waiting for the care wheel. */
    public void tickGoal() {
        expireCheck();
        if (phase == Phase.NONE) return;
        var p = player();
        if (p == null) { end("player_gone"); return; }

        long now = body.level().getGameTime();
        double comfort = WheelWaitMath.comfortDistance(subject);
        if (comfort > 0 && body.distanceTo(p) < comfort - 0.35) {
            if (retreatStand == null || now >= nextRetreatPick) {
                retreatStand = Reactions.escapeStand(body, p, (int) Math.ceil(comfort), Set.<BlockPos>of());
                nextRetreatPick = now + RETREAT_REPLAN_TICKS;
            }
            if (retreatStand != null) {
                var result = SurfaceApproach.retreatResult(body, retreatStand, p, 0.75);
                if (result == SurfaceApproach.Result.ARRIVED || result == SurfaceApproach.Result.BLOCKED) {
                    retreatStand = null;
                    SurfaceApproach.halt(body);
                    SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), p.position()));
                }
            } else {
                SurfaceApproach.halt(body);
                SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), p.position()));
            }
        } else {
            retreatStand = null;
            SurfaceApproach.halt(body);
            SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), p.position()));
        }
        // Look up at the player's eyes.
        body.getLookControl().setLookAt(p.getX(), p.getEyeY(), p.getZ(), 30, 30);

        waited++;
        if (phase == Phase.ATTENDING && waited >= questionAt) {
            phase = Phase.QUESTIONED;
            var beat = WheelWaitMath.questionBeat(subject);
            boolean shown = body.showReaction(beat.clip(), beat.face(), beat.line(),
                    beat.clip().durationTicks(), FaceTier.Tier.SHORT, p);
            GameplayLog.event(body, "interaction",
                    "wheel_wait phase=question role={} waited={} face={} clip={} line={} shown={} player={}",
                    subject.role(), waited, beat.face(), beat.clip().id(), beat.line(), shown, playerId);
        } else if (phase == Phase.QUESTIONED && waited >= decideAt) {
            subject = snapshot(p);
            double score = WheelWaitMath.stayScore(subject);
            if (WheelWaitMath.afterQuestion(subject) == AfterQuestion.WANDER_OFF) {
                var beat = WheelWaitMath.leaveBeat(subject);
                int clipTicks = Math.min(30, beat.clip().durationTicks());
                body.showReaction(beat.clip(), beat.face(), beat.line(), clipTicks, FaceTier.Tier.SHORT, p);
                GameplayLog.event(body, "interaction",
                        "wheel_wait decision=wander_off role={} waited={} score={} face={} clip={} line={} player={}",
                        subject.role(), waited, Math.round(score * 100) / 100.0,
                        beat.face(), beat.clip().id(), beat.line().isEmpty() ? "none" : beat.line(), playerId);
                end("wandered_off");
                return;
            }
            phase = Phase.KEEPING;
            GameplayLog.event(body, "interaction",
                    "wheel_wait decision=keep_waiting role={} waited={} score={} until={} player={}",
                    subject.role(), waited, Math.round(score * 100) / 100.0, extraEnd, playerId);
        } else if (phase == Phase.KEEPING && waited >= extraEnd) {
            end("timeout");
        }
    }

    /** Called by {@code ConscienceGoal.stop()}; preemption by a higher goal cancels the wait so it cannot resume stale. */
    public void goalStopped(boolean preempted) {
        retreatStand = null;
        if (preempted && phase != Phase.NONE) end("preempted");
    }

    private String lapseReason() {
        var p = player();
        if (p == null) return "player_gone";
        long now = body.level().getGameTime();
        if (now >= hardDeadline) return "timeout";
        if (!canHoldBody()) return "interrupted";
        boolean own = isOwnPet(p);
        if (!withinReach(p, own)) return "player_left";
        if (perceivedWhileWaiting(p, own)) {
            unseenSince = -1;
        } else {
            if (unseenSince < 0) unseenSince = now;
            if (now - unseenSince >= WheelWaitMath.OCCLUSION_GRACE) return "out_of_sight";
        }
        return null;
    }

    /** Urgent activities, danger, operations (carried/gripped/pinned), sleep, meals and birth always win over waiting. */
    private boolean canHoldBody() {
        var life = body.life();
        var conscience = body.pet().conscience();
        return body.isAlive() && !body.isRemoved() && !body.inert() && !body.coldStiff()
                && !BehaviorContinuity.danger(body)
                && !body.operations().active()
                && !body.isPassenger()
                && body.hurtTime == 0
                && !body.pet().busy()
                && !life.isSleeping() && !life.hasUrgentNeed() && life.mealTicks() == 0
                && !body.family().laboring() && !body.family().prioritizesBirth()
                && !body.family().carry().carrying()
                && !body.mind().active()
                && !body.predator().active()
                && !body.fighting() && !body.agitation().active()
                && !body.grief().protecting()
                && !body.status().reactions().threat().responding()
                && !body.shellRetraction().controlsMovement()
                && !body.isCommandPlaying()
                && !body.pet().care().walk().towed()
                && !conscience.inPenance() && !conscience.catchPending();
    }

    private boolean isOwnPet(Player player) {
        return body.status().identity() == Identity.PET && body.pet().owned(player);
    }

    private boolean withinReach(Player player, boolean own) {
        double max = (own ? WheelService.VOICE : NON_OWNER_REACH) + WheelWaitMath.REACH_SLACK;
        return body.distanceToSqr(player) <= max * max;
    }

    private boolean perceivedOnOpen(Player player) {
        var cue = isOwnPet(player) ? Cue.OWNER_CALL : Cue.OWNER_ATTENDS;
        return Senses.perceives(body, player.getEyePosition(), null, cue) != null;
    }

    private boolean perceivedWhileWaiting(Player player, boolean own) {
        if (Senses.sees(body, player)) return true;
        return own && Senses.perceives(body, player.getEyePosition(), null, Cue.OWNER_CALL) != null;
    }

    private Subject snapshot(Player player) {
        var identity = body.status().identity();
        Role role = identity == Identity.PET && body.pet().owned(player) ? Role.OWN_PET
                : identity == Identity.PET ? Role.OTHER_PET : Role.STRAY;
        var personality = body.life().personality();
        var relation = personality.relation(player.getUUID());
        double dread = role == Role.OWN_PET ? SocialDisposition.ownerDread(body, player.getUUID()) : 0.0;
        double wariness = SocialDisposition.humanWariness(body, player, relation);
        var id = body.getUUID();
        long seed = id.getMostSignificantBits() ^ id.getLeastSignificantBits();
        return new Subject(
                role,
                body.pet().effectiveGrade().id(),
                personality.selfControl(),
                personality.boldness(),
                body.pet().obedience(),
                relation.closeness(),
                relation.fear(),
                dread,
                wariness,
                seed);
    }

    private void end(String reason) {
        GameplayLog.event(body, "interaction", "wheel_wait ended reason={} phase={} waited={} player={}",
                reason, phase, waited, playerId);
        phase = Phase.NONE;
        playerId = null;
        subject = null;
        retreatStand = null;
        unseenSince = -1;
    }
}
