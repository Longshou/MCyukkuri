package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.interaction.WheelWaitMath.AfterQuestion;
import io.github.longshou.mcyukkuri.interaction.WheelWaitMath.Beat;
import io.github.longshou.mcyukkuri.interaction.WheelWaitMath.Closing;
import io.github.longshou.mcyukkuri.interaction.WheelWaitMath.Role;
import io.github.longshou.mcyukkuri.interaction.WheelWaitMath.Subject;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.status.CoverSearch;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Runtime-only waiting behaviour while a player holds the care wheel open on this yukkuri.
 * Carried by the dedicated priority-1 {@code WheelWaitGoal}, never saved to NBT.
 *
 * <p>Lifecycle: {@link Phase#ATTENDING} (stops non-urgent activity, faces and looks up at player; fearful non-owners keep
 * comfort distance) -> {@link Phase#QUESTIONED} (tilted-head {@code THINK} clip, '?' face, short existing line) -> either
 * {@link Phase#KEEPING} (bounded extra wait) or {@link Phase#LEAVING} (hesitation beat, then a real walk to a stand of its
 * own). A normal end ({@link Phase#CLOSING}) holds the body for a visible closing beat first. Truly urgent things end the
 * wait with their own logged reason, and that behaviour is what the player sees. The wait state may be active before the
 * goal can claim the body (a meal, a session, a carry): the body is then claimed the first tick it is free.
 */
public final class WheelWait {
    private enum Phase { NONE, ATTENDING, QUESTIONED, KEEPING, LEAVING, CLOSING }

    /** Non-owner wheel open reach (matches {@code WheelService.REACH}). */
    private static final double NON_OWNER_REACH = 5.0;
    private static final int RETREAT_REPLAN_TICKS = 20;
    /** Ticks a committed walk-off may take after its hesitation before it gives up (the body must never stay held). */
    private static final int DEPARTURE_BUDGET = 220;
    private static final double DEPARTURE_SPEED = 0.9;

    private final YukkuriEntity body;
    private Phase phase = Phase.NONE;
    private UUID playerId;
    private Subject subject;
    private long beganAt, hardDeadline;
    private long unseenSince = -1;
    private int waited, questionAt, decideAt, extraEnd;
    private Vec3 retreatStand, departureStand;
    private long nextRetreatPick, leavingAt, leavingDeadline;
    private long closingEndTicks;
    private String closingEnd = "";
    private boolean attended, departureStarted, releaseLogged;
    private String deferred = "";

    public WheelWait(YukkuriEntity body) { this.body = body; }

    /** True while this yukkuri is waiting for, or walking away from, a player's open care wheel. */
    public boolean running() {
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
     * Called when {@code player} opens the care wheel on this body. Re-opening on the same player while already waiting
     * (e.g. switching to the full wheel) keeps the ongoing wait. Never refuses: a body that cannot stop just yet is
     * claimed the first tick it is free, and the deferral is logged.
     */
    public boolean begin(Player player) {
        if (player == null || body.level().isClientSide) return false;
        if (phase != Phase.NONE && player.getUUID().equals(playerId)) {
            expireCheck();
            if (phase != Phase.NONE) return true;
        }
        if (phase != Phase.NONE) end("replaced");

        long now = body.level().getGameTime();
        subject = snapshot(player);
        phase = Phase.ATTENDING;
        playerId = player.getUUID();
        beganAt = now;
        hardDeadline = now + WheelWaitMath.MAX_TOTAL_TICKS;
        unseenSince = -1;
        waited = 0;
        attended = false;
        departureStarted = false;
        releaseLogged = false;
        questionAt = WheelWaitMath.questionTicks(subject);
        decideAt = questionAt + WheelWaitMath.followTicks(subject);
        extraEnd = Math.min(WheelWaitMath.MAX_TOTAL_TICKS, decideAt + WheelWaitMath.extraWaitTicks(subject));
        retreatStand = null;
        departureStand = null;
        nextRetreatPick = 0;
        deferred = deferral(player);

        GameplayLog.event(body, "interaction",
                "wheel_wait started role={} badge={} questionAt={} decideAt={} comfort={} deferred={} player={}",
                subject.role(), subject.badgeGrade(), questionAt, decideAt,
                Math.round(WheelWaitMath.comfortDistance(subject) * 10) / 10.0, deferred.isEmpty() ? "none" : deferred,
                playerId);
        return true;
    }

    /** True when the goal may claim the body now: the wait is still attending, the player is there and nothing urgent blocks it. */
    public boolean claimable() {
        if (phase != Phase.ATTENDING || attended) return false;
        var p = player();
        return p != null && canAttend(p);
    }

    /** Ends the wait if it belongs to {@code id}; a normal close sets the closing beat instead of cutting it. */
    public void endFor(UUID id, String reason) {
        if (phase == Phase.NONE || id == null || !id.equals(playerId)) return;
        if (phase == Phase.LEAVING) {
            // The pet committed to leaving: the key release must not cut its walk.
            if (!releaseLogged) {
                releaseLogged = true;
                GameplayLog.limited(body, "interaction", "wheel_wait.leave_release", 1,
                        "wheel_wait release_ignored reason={} player={}", reason, playerId);
            }
            return;
        }
        if (phase == Phase.CLOSING) return;
        if (("closed".equals(reason) || "profile".equals(reason) || "yard".equals(reason)) && attended) {
            beginClosing(reason);
            return;
        }
        end(reason);
    }

    /** Ends the wait regardless of player (penance, rule catch, owner change, etc.). */
    public void cancel(String reason) {
        if (phase != Phase.NONE) end(reason);
    }

    /** Urgent needs end the wait rather than hold the body: the reason names the visible behaviour that takes over. */
    public void yieldTo(String why) {
        if (phase == Phase.NONE) return;
        // Starvation or urgent bodily needs give the player a visible sign why the pet broke off waiting (danger/pain show their own panic).
        if ("need".equals(why) && attended) {
            var p = player();
            body.showReaction("teary", "", FaceRules.Tier.SHORT, p);
        }
        end("yielded_" + why);
    }

    /**
     * Passive per-tick validity and timeout check (called from {@code PetLife.tick()}).
     * Never moves the body, writes velocity/facing or calls {@code motor().run}.
     */
    public void expireCheck() {
        if (phase == Phase.NONE || phase == Phase.LEAVING || phase == Phase.CLOSING) return;
        var p = player();
        if (p == null) { end("player_gone"); return; }
        long now = body.level().getGameTime();
        if (now >= hardDeadline) {
            if (attended) beginClosing("timeout");
            else end("timeout");
            return;
        }
        boolean own = isOwnPet(p);
        if (!withinReach(p, own)) {
            if (attended) beginClosing("player_left");
            else end("player_left");
            return;
        }
        if (perceivedWhileWaiting(p, own)) {
            unseenSince = -1;
        } else {
            if (unseenSince < 0) unseenSince = now;
            if (now - unseenSince >= WheelWaitMath.OCCLUSION_GRACE) {
                if (attended) beginClosing("out_of_sight");
                else end("out_of_sight");
            }
        }
    }

    /** The state that must take the body back, or null while waiting is fine (checked before the goal updates). */
    public String yieldReason(boolean rescueDue) {
        if (phase == Phase.NONE) return null;
        String block = hardBlock();
        if (block != null) return block;
        var control = BehaviorContinuity.control(body);
        if (control != null) return control.name().toLowerCase(java.util.Locale.ROOT);
        if (rescueDue) return "rescue";
        return null;
    }

    /** Called by {@code WheelWaitGoal.start()}: the body is now held; leisure activities and command poses stop so it can look up. */
    public void goalStarted() {
        if (phase != Phase.ATTENDING || attended) return;
        attended = true;
        long now = body.level().getGameTime();
        if (body.dailyLife().active()) {
            String activity = body.dailyLife().activity();
            body.dailyLife().stop();
            GameplayLog.event(body, "interaction", "wheel_wait interrupted activity={} player={}", activity, playerId);
        }
        if (body.isCommandPlaying()) body.playAction("idle");
        String face = AnswerBeat.closedIfMouthFull(WheelWaitMath.openingFace(subject), WheelAnswers.mouthOccupied(body));
        if (!face.isEmpty()) body.showReaction(face, "", FaceRules.Tier.SHORT);
        GameplayLog.event(body, "interaction", "wheel_wait attending after={} deferred={} player={}",
                now - beganAt, deferred.isEmpty() ? "none" : deferred, playerId);
    }

    /** Called each tick by {@code WheelWaitGoal.tick()} while the body is held. */
    public void tickGoal() {
        if (phase == Phase.NONE) return;
        long now = body.level().getGameTime();
        if (phase == Phase.CLOSING) {
            var p = player();
            if (p != null) body.getLookControl().setLookAt(p.getX(), p.getEyeY(), p.getZ(), 30, 30);
            if (now >= closingEndTicks) end(closingEnd);
            return;
        }
        if (phase == Phase.LEAVING) {
            tickLeaving(now);
            return;
        }
        expireCheck();
        if (phase == Phase.NONE) return;
        var p = player();
        if (p == null) { end("player_gone"); return; }

        keepComfortDistance(now, p);
        // Look up at the player's eyes.
        body.getLookControl().setLookAt(p.getX(), p.getEyeY(), p.getZ(), 30, 30);

        waited++;
        if (phase == Phase.ATTENDING && waited >= questionAt) {
            phase = Phase.QUESTIONED;
            var beat = WheelWaitMath.questionBeat(subject);
            boolean shown = body.showReaction(beat.clip(), beat.face(), beat.line(),
                    beat.clip().durationTicks(), FaceRules.Tier.SHORT, p);
            GameplayLog.event(body, "interaction",
                    "wheel_wait phase=question role={} waited={} face={} clip={} line={} shown={} player={}",
                    subject.role(), waited, beat.face(), beat.clip().id(), beat.line(), shown, playerId);
        } else if (phase == Phase.QUESTIONED && waited >= decideAt) {
            decide(now, p);
        } else if (phase == Phase.KEEPING && waited >= extraEnd) {
            beginClosing("timeout");
        }
    }

    /** Called by {@code WheelWaitGoal.stop()}; a wait still active here was taken by something outside its own checks. */
    public void goalStopped() {
        retreatStand = null;
        if (phase != Phase.NONE) end("preempted");
    }

    private void decide(long now, Player p) {
        subject = snapshot(p);
        double score = WheelWaitMath.stayScore(subject);
        if (WheelWaitMath.afterQuestion(subject) == AfterQuestion.WANDER_OFF) {
            var beat = WheelWaitMath.leaveBeat(subject);
            int hesitate = Math.max(30, beat.clip().durationTicks());
            boolean shown = body.showReaction(beat.clip(), beat.face(), beat.line(), hesitate, FaceRules.Tier.SHORT, p);
            int ask = WheelWaitMath.departureDistance(subject);
            departureStand = null;
            for (int d = ask; d >= 2 && departureStand == null; d--)
                departureStand = CoverSearch.escapeStand(body, p, d, Set.<BlockPos>of());
            phase = Phase.LEAVING;
            leavingAt = now + hesitate;
            leavingDeadline = leavingAt + DEPARTURE_BUDGET;
            departureStarted = false;
            GameplayLog.event(body, "interaction",
                    "wheel_wait decision=wander_off role={} waited={} score={} face={} clip={} line={} shown={} hesitate={} stand={} player={}",
                    subject.role(), waited, Math.round(score * 100) / 100.0,
                    beat.face().isEmpty() ? "rest" : beat.face(), beat.clip().id(),
                    beat.line().isEmpty() ? "none" : beat.line(), shown, hesitate,
                    departureStand == null ? "none" : GameplayLog.at(departureStand), playerId);
            return;
        }
        phase = Phase.KEEPING;
        GameplayLog.event(body, "interaction",
                "wheel_wait decision=keep_waiting role={} waited={} score={} until={} player={}",
                subject.role(), waited, Math.round(score * 100) / 100.0, extraEnd, playerId);
    }

    private void tickLeaving(long now) {
        var p = player();
        if (now < leavingAt) {
            // The hesitation: still on the spot, still looking at the player.
            if (p != null) {
                SurfaceApproach.halt(body);
                body.getLookControl().setLookAt(p.getX(), p.getEyeY(), p.getZ(), 30, 30);
            }
            return;
        }
        if (departureStand == null) {
            // Nowhere clear to walk off to: finish with the visible closing beat instead of cutting silently.
            phase = Phase.QUESTIONED;
            beginClosing("wandered_off");
            return;
        }
        if (!departureStarted) {
            departureStarted = true;
            var beat = WheelWaitMath.leaveBeat(subject);
            boolean shown = body.showReaction(YukkuriAction.WALK_LOOK_BACK, beat.face(), "",
                    Math.max(40, beat.clip().durationTicks()), FaceRules.Tier.SHORT, p);
            GameplayLog.event(body, "interaction", "wheel_wait leaving stand={} face={} shown={} player={}",
                    GameplayLog.at(departureStand), beat.face().isEmpty() ? "rest" : beat.face(), shown, playerId);
        }
        var result = SurfaceApproach.retreatResult(body, departureStand, p, DEPARTURE_SPEED);
        if (result == SurfaceApproach.Result.ARRIVED) {
            SurfaceApproach.halt(body);
            GameplayLog.event(body, "interaction", "wheel_wait left reason=arrived ticks={} player={}",
                    (int) (now - leavingAt), playerId);
            end("wandered_off");
            return;
        }
        if (result == SurfaceApproach.Result.BLOCKED || now >= leavingDeadline) {
            SurfaceApproach.halt(body);
            GameplayLog.event(body, "interaction", "wheel_wait left reason={} ticks={} player={}",
                    result == SurfaceApproach.Result.BLOCKED ? "blocked" : "timeout",
                    (int) (now - leavingAt), playerId);
            end("wandered_off");
        }
    }

    private void beginClosing(String reason) {
        if (phase != Phase.ATTENDING && phase != Phase.QUESTIONED && phase != Phase.KEEPING) return;
        var when = phase == Phase.QUESTIONED ? Closing.QUESTIONED : phase == Phase.KEEPING ? Closing.KEPT : Closing.ATTENDED;
        var beat = WheelWaitMath.closingBeat(subject, when);
        int ticks = Math.max(30, beat.clip().durationTicks());
        var p = player();
        boolean shown = body.showReaction(beat.clip(), beat.face(), beat.line(), ticks, FaceRules.Tier.SHORT, p);
        GameplayLog.event(body, "interaction",
                "wheel_wait closing kind={} face={} clip={} ticks={} shown={} reason={} waited={} player={}",
                when, beat.face().isEmpty() ? "rest" : beat.face(), beat.clip().id(), ticks, shown, reason, waited, playerId);
        closingEnd = reason;
        closingEndTicks = body.level().getGameTime() + ticks;
        phase = Phase.CLOSING;
    }

    private void keepComfortDistance(long now, Player p) {
        double comfort = WheelWaitMath.comfortDistance(subject);
        if (comfort > 0 && body.distanceTo(p) < comfort - 0.35) {
            if (retreatStand == null || now >= nextRetreatPick) {
                retreatStand = CoverSearch.escapeStand(body, p, (int) Math.ceil(comfort), Set.<BlockPos>of());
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
    }

    /** The first commitment that keeps the body from stopping and looking (null when it can attend right now). */
    private String hardBlock() {
        if (!body.isAlive() || body.isRemoved() || body.inert() || body.coldStiff()) return "inert";
        if (body.operations().active()) return "held";
        if (body.isPassenger()) return "riding";
        if (body.hurtTime != 0) return "pain";
        if (body.life().isSleeping()) return "sleep";
        if (body.life().mealTicks() > 0) return "meal";
        if (body.life().waitingForServing()) return "serving";
        if (body.pet().busy()) return "session";
        if (body.pet().care().walk().towed()) return "towed";
        if (BehaviorContinuity.danger(body)) return "danger";
        var control = BehaviorContinuity.control(body);
        if (control != null) return control.name().toLowerCase(java.util.Locale.ROOT);
        if (body.life().hasUrgentNeed()) return "need";
        return null;
    }

    private boolean canAttend(Player p) {
        if (hardBlock() != null) return false;
        return withinReach(p, isOwnPet(p)) && perceivedWhileWaiting(p, isOwnPet(p));
    }

    /** Everything that was keeping the body from attending at the instant the wheel opened, for the started line. */
    private String deferral(Player p) {
        List<String> why = new ArrayList<>();
        if (body.isCommandPlaying()) why.add("command");
        String block = hardBlock();
        if (block != null) why.add(block);
        if (!withinReach(p, isOwnPet(p))) why.add("reach");
        if (!perceivedWhileWaiting(p, isOwnPet(p))) why.add("unseen");
        return String.join(",", why);
    }

    private boolean isOwnPet(Player player) {
        return body.status().identity() == Identity.PET && body.pet().owned(player);
    }

    private boolean withinReach(Player player, boolean own) {
        double max = (own ? WheelService.VOICE : NON_OWNER_REACH) + WheelWaitMath.REACH_SLACK;
        return body.distanceToSqr(player) <= max * max;
    }

    private boolean perceivedWhileWaiting(Player player, boolean own) {
        if (Senses.sees(body, player)) return true;
        var cue = own ? Cue.OWNER_CALL : Cue.OWNER_ATTENDS;
        return Senses.perceives(body, player.getEyePosition(), null, cue) != null;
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
        GameplayLog.event(body, "interaction",
                "wheel_wait ended reason={} phase={} waited={} attended={} deferred={} player={}",
                reason, phase, waited, attended, deferred.isEmpty() ? "none" : deferred, playerId);
        phase = Phase.NONE;
        playerId = null;
        subject = null;
        retreatStand = null;
        departureStand = null;
        unseenSince = -1;
        attended = false;
        departureStarted = false;
        releaseLogged = false;
        deferred = "";
    }
}
