package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.dialogue.SpeechAddress;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.social.EcologyPresentation;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Gesture;
import io.github.longshou.mcyukkuri.motor.action.GlassPress;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * A parent who has lost sight of her dependent child calls for it, and the child that hears answers (project design, user
 * 2026-11-07 life presentation). The search walk itself is {@link FamilyLife}'s, its time limit {@link FamilySeparation}'s.
 *
 * <p>Parent: while she searches and the child is out of sight, she stops, turns toward her last sighting,
 * calls ({@code call_child}) and listens ({@code look_around}). An answer sends her on at
 * once; silence makes her droop ({@code droop}) before she walks on. Warm parents call more rounds and sooner again, cold ones fewer and
 * later. Every pause lasts its clip.</p>
 *
 * <p>Child: a dependent child that hears its own parent's call within {@link #EARSHOT} and cannot see her turns to her, answers
 * ({@code boat_answer_call}), hops if it can, and sets out for where the call came from. It answers each call once; a baby kept to
 * its nest stays home instead. Transient: a reload starts with no call under way.</p>
 */
final class ChildCall {
    enum Phase { NONE, CALL, LISTEN, DROOP, ANSWER }
    /** How far a call carries, over open ground and through glass (blocks; project design). */
    static final double EARSHOT = 24;
    private final FamilyLife o;
    private Phase phase = Phase.NONE;
    private boolean beckon;
    private int ticks, rounds;
    /** Parent: the child her rounds count for, the tick her current call began and the earliest tick of the next one. */
    private UUID called;
    private long callStart = -1, nextCall;
    /** Parent: whether the current glass call line has started and when its speech ends. */
    private boolean callLineStarted;
    private long callLineEnd;
    /** Child: whether the glass answer line resolved and whether it was actually spoken. */
    private boolean answerLineResolved, answerLineSpoken;
    private long answeredDenial = -1, denialAttempt = -1;
    private int denialWaits;
    /** Child: the latest call answered for each parent, where the current answer came from, and whether its hop was asked for. */
    private final Map<UUID,Long> answeredCalls = new HashMap<>(2);
    private Vec3 heardFrom;
    private boolean hopped;
    private YukkuriEntity glassParent;
    private Walk glassApproach;
    /** Its glass approach just arrived: the next answer tick presses its face on the pane once. */
    private boolean atStand;
    /** The turn and the answering hop belong to the call while a phase runs. */
    private final MotorOwner body = new MotorOwner() {
        @Override public String ownerId() { return "family_call"; }
        @Override public boolean active() { return phase != Phase.NONE; }
        @Override public void finished(Action action, Outcome outcome) {
            if (action==glassApproach && outcome instanceof Outcome.Done) {
                atStand=true;
                GameplayLog.event(o.entity(),"family","glass child at stand parent={}",glassParent.getUUID());
            }
            // The answering hop ends the answer on the tick it lands: the answer clip must not restart for the leftover tick.
            if (action instanceof Gesture && outcome instanceof Outcome.Done && phase == Phase.ANSWER && glassParent == null) {
                phase = Phase.NONE;
                beckon = false;
            }
        }
    };

    ChildCall(FamilyLife owner) { o = owner; }

    YukkuriEntity denyingMother() {
        if (o.mother() == null || !o.expectsCare(o.mother()) || !(o.level().getEntity(o.mother()) instanceof YukkuriEntity mother)
                || !mother.isAlive() || !o.entity().life().canRecognize(mother)) return null;
        return mother.pet().discovery().denialHeard(mother, o.entity()) > answeredDenial ? mother : null;
    }

    boolean addressMother(YukkuriEntity mother) {
        var child = o.entity();
        if (child.distanceToSqr(mother) > 4) return false;
        long heard = mother.pet().discovery().denialHeard(mother, child);
        if (heard <= answeredDenial) return true;
        if (heard != denialAttempt) { denialAttempt = heard; denialWaits = 0; }
        // Mother's denial line holds the nearby speech turn briefly: wait to call "mama!" instead of swallowing it.
        if (child.nextSpeech(2) > child.level().getGameTime()) return false;
        if (PetScenes.say(child, YukkuriAction.JOY_JUMP, "happy", SpeechAddress.kin(SpeechAddress.Kin.MOTHER), mother)) {
            answeredDenial = heard;
            mother.pet().discovery().addressed(mother, child);
            return true;
        }
        if (++denialWaits >= 80) {
            answeredDenial = heard;
            return true;
        }
        return false;
    }

    /** A baby's cold complaint is addressed to its nearest recognized caregiver in earshot. */
    YukkuriEntity coldParent() {
        var child = o.entity();
        if (o.stage() != FamilyLife.Stage.BABY) return null;
        YukkuriEntity closest = null;
        double distance = EARSHOT * EARSHOT;
        for (var id : new UUID[]{o.mother(), o.father(), o.fosterParent()}) {
            if (id == null || !(o.level().getEntity(id) instanceof YukkuriEntity parent) || !parent.isAlive()
                    || !parent.family().caresFor(child) || !child.life().canRecognize(parent)) continue;
            double toParent = child.distanceToSqr(parent);
            if (toParent < distance) { closest = parent; distance = toParent; }
        }
        return closest;
    }

    boolean hearsColdCry(YukkuriEntity child) {
        if (child.speechEnd() <= o.level().getGameTime() || !child.life().temperature().cold()
                || child.family().call().coldParent() != o.entity()) return false;
        var line = NativeDialogue.byKey(child.getDialogueKey());
        return line != null && line.events().contains("cold");
    }

    String describe() {
        return phase + " ticks=" + ticks + " rounds=" + rounds + "/" + rounds(o.entity()) + " nextCall=" + nextCall
                + (heardFrom == null ? "" : " heardFrom=" + GameplayLog.at(heardFrom));
    }

    /** The behaviour shown while a phase holds the body, else null. */
    String activity() {
        return switch (phase) {
            case CALL -> beckon ? Behaviors.BECKON_CHILD : Behaviors.CALL_CHILD;
            case LISTEN -> o.glass().active() ? o.glass().activity() : Behaviors.CALL_LISTEN;
            case DROOP -> Behaviors.CALL_UNANSWERED;
            case ANSWER -> beckon ? Behaviors.ANSWER_BECKON
                    : waitingAtGlass() && ticks>length(Behaviors.ANSWER_CALL) ? glassParent.family().glass().watch() : Behaviors.ANSWER_CALL;
            case NONE -> null;
        };
    }

    private static int length(String behavior) { return EcologyPresentation.duration(behavior); }

    /** Call rounds a parent makes for one missing child: one when cold, up to four when warm (project design). */
    private static int rounds(YukkuriEntity parent) { return 1 + Math.round(3 * parent.life().personality().friendliness() / 100f); }

    /** Ticks from the end of one call round to the next: 10 s when warm, 30 s when cold (project design). */
    private static int interval(YukkuriEntity parent) { return 200 + 4 * (100 - parent.life().personality().friendliness()); }

    private void turnToward(Vec3 at) {
        var e = o.entity();
        float yaw = SurfaceApproach.yaw(e.position(), at);
        if (Math.abs(Mth.wrapDegrees(yaw - e.yBodyRot)) > Face.FACE_ARRIVED) e.motor().run(body, new Face(yaw));
    }

    private void beginCall(UUID relative, Vec3 toward, String line) {
        called = relative;
        phase = Phase.CALL;
        beckon = false;
        ticks = 0;
        callStart = o.level().getGameTime();
        SurfaceApproach.halt(o.entity());
        turnToward(toward);
        o.entity().speak(line);
    }

    void beginAbsence(UUID relative, Vec3 toward) {
        // "Where are my parents?" is a young one's cry; a grown one calling for a missing mate or kin says its waiting call.
        beginCall(relative, toward, o.entity().family().adult() ? "wait_family" : "lost_parent");
        GameplayLog.event(o.entity(), "family", "missing kin call kin={} at={} toward={}",
                relative, o.entity().blockPosition(), GameplayLog.at(toward));
    }

    boolean tickAbsence() {
        return tickSilence();
    }

    void beginBeckon(YukkuriEntity child) {
        called = child.getUUID();
        beckon = true;
        rounds = 0;
        nextCall = 0;
    }

    boolean tickBeckon(YukkuriEntity child) {
        var e = o.entity();
        long now = o.level().getGameTime();
        if (phase == Phase.NONE) {
            if (now < nextCall || rounds >= rounds(e)) return false;
            rounds++;
            phase = Phase.CALL;
            beckon = true;
            ticks = 0;
            callStart = now;
            boolean spoken = e.speak("addr_child");
            GameplayLog.event(e, "family", "beckon call child={} round={}/{} spoken={}",
                    child.getUUID(), rounds, rounds(e), spoken);
        } else if (++ticks >= length(phase == Phase.CALL ? Behaviors.BECKON_CHILD : Behaviors.CALL_LISTEN)) {
            if (phase == Phase.CALL) {
                phase = Phase.LISTEN;
                ticks = 0;
            } else {
                phase = Phase.NONE;
                nextCall = now + interval(e);
            }
        }
        return beckoning();
    }

    int beckonRounds() { return rounds; }
    boolean beckoning() { return audible() && beckon; }
    boolean answeringBeckon() { return phase == Phase.ANSWER && beckon; }
    long callStart() { return callStart; }

    void endBeckon() {
        stop();
        beckon = false;
        called = null;
        rounds = 0;
        nextCall = 0;
    }

    private boolean tickSilence() {
        SurfaceApproach.halt(o.entity());
        ticks++;
        if (phase == Phase.CALL && ticks >= length(Behaviors.CALL_CHILD)) {
            phase = Phase.LISTEN;
            ticks = 0;
        } else if (phase == Phase.LISTEN && ticks >= length(Behaviors.CALL_LISTEN)) {
            phase = Phase.DROOP;
            ticks = 0;
        } else if (phase == Phase.DROOP && ticks >= length(Behaviors.CALL_UNANSWERED)) {
            phase = Phase.NONE;
            nextCall = o.level().getGameTime() + interval(o.entity());
        }
        return phase != Phase.NONE;
    }

    // ------------------------------------------------------------------------------------------------ the parent

    /** The child it searches for was seen again or reunited: the next loss starts with a fresh set of rounds. */
    void found(UUID child) {
        if (!beckon && child != null && child.equals(called) && phase == Phase.NONE) { called = null; rounds = 0; nextCall = 0; }
    }

    /**
     * The parent's own pauses in her search for {@code child}: true while one holds her still (her walk waits). A call starts only on
     * the ground, out of the child's sight, between her reactions and within her rounds; her search walks on between calls.
     */
    boolean tickParent(YukkuriEntity child, Vec3 toward, boolean visible) {
        var e = o.entity();
        long now = o.level().getGameTime();
        if (phase == Phase.NONE) {
            if (!child.getUUID().equals(called)) { called = child.getUUID(); rounds = 0; nextCall = 0; }
            if (visible || now < nextCall || rounds >= rounds(e) || !e.onGround() || e.hasReaction()) return false;
            rounds++;
            beginCall(child.getUUID(), toward, "wait_family");
            GameplayLog.event(e, "family", "child call started child={} round={}/{} lastKnown={} friendliness={}",
                    child.getUUID(), rounds, rounds(e), GameplayLog.at(toward), e.life().personality().friendliness());
            return true;
        }
        if (phase == Phase.ANSWER) return false;
        boolean answered = child.family().call().answered(e.getUUID(), callStart);
        if (visible) { walkOn(now, "in_sight", child); return false; }
        if (phase != Phase.CALL && answered) {
            Performances.play(e, "fear.call_answered", Facts.of("")); walkOn(now, "answered", child); return false;
        }
        var before = phase;
        boolean calling = tickSilence();
        if (before == Phase.LISTEN && phase == Phase.DROOP)
            GameplayLog.event(e, "family", "child call unanswered child={} round={}/{}", child.getUUID(), rounds, rounds(e));
        return calling;
    }

    /** Once at the barrier, the same call channel keeps the pair in earshot between rounds. */
    void beginGlass(YukkuriEntity child) {
        nextCall=0;
        tickGlass(child);
    }

    void tickGlass(YukkuriEntity child) {
        var e=o.entity();long now=o.level().getGameTime();
        if (phase==Phase.CALL && ++ticks>=length(Behaviors.CALL_CHILD)) phase=Phase.LISTEN;
        if (now<nextCall) return;
        var target=child.getUUID();
        called=target;callStart=now;nextCall=now+interval(e);
        callLineStarted=false;callLineEnd=0;
        phase=Phase.CALL;ticks=0;
        turnToward(child.position());
        final long scheduled=now;
        e.speakResolved("glass_wait", spoken -> {
            if (callStart != scheduled) return;
            if (spoken) { callLineStarted=true; callLineEnd=e.speechEnd(); }
            GameplayLog.event(e,"family","glass call child={} spoken={}",target,spoken);
        });
    }

    /** The current glass call line has been spoken and its speech has ended, so the child's answer will not talk over it. */
    private boolean callLineDone(long now) { return callLineStarted && now >= callLineEnd; }

    private void walkOn(long now, String why, YukkuriEntity child) {
        var e = o.entity();
        GameplayLog.event(e, "family", "child call ended why={} child={} round={}/{} phase={}",
                why, child.getUUID(), rounds, rounds(e), phase);
        phase = Phase.NONE; nextCall = now + interval(e);
    }

    /** The calling phase other bodies can hear: the call itself, and the listening after it. */
    private boolean audible() { return phase == Phase.CALL || phase == Phase.LISTEN; }

    // ------------------------------------------------------------------------------------------------ the child

    /** This child answered the call {@code parent} began at {@code start}. */
    boolean answered(UUID parent, long start) { return start >= 0 && start == answeredCalls.getOrDefault(parent, -1L); }

    /** This answer is stale (a past, unrelated call): told to wait afresh, it must not let an old answered-flag from an earlier
     *  call stand in for a real one now (PD-29, a told child boarding an unattended moored hull on its own). */
    void forgetAnswered(UUID parent) { answeredCalls.remove(parent); }

    /** A call of its own parent it hears now (within earshot, out of sight) and has not answered yet, else null. */
    YukkuriEntity heard() {
        var e = o.entity();
        if (o.adult() || phase != Phase.NONE && (!waitingAtGlass() || ticks<=length(Behaviors.ANSWER_CALL))
                || e.isPassenger() || e.life().isSleeping() || e.isPanicking()) return null;
        for (UUID id : o.caregiverIds()) {
            if (id == null || !(o.level().getEntity(id) instanceof YukkuriEntity parent) || !parent.isAlive()) continue;
            var call = parent.family().call();
            if (call.audible() && e.getUUID().equals(call.called) && !answered(id, call.callStart) && e.distanceToSqr(parent) <= EARSHOT * EARSHOT
                    && (!parent.family().glass().callingTo(e) || e.speechEnd()<=o.level().getGameTime() && call.callLineDone(o.level().getGameTime()))
                    && (call.beckoning() || !FamilySeparation.near(e, parent) && !e.hasLineOfSight(parent))) return parent;
        }
        return null;
    }

    /** It answers {@code parent}'s call: turns to her and calls back; {@link #tickAnswer} then hops, and its search walks on. */
    Vec3 answer(YukkuriEntity parent) {
        var e = o.entity();
        var parentCall = parent.family().call();
        answeredCalls.put(parent.getUUID(), parentCall.callStart);
        beckon = parentCall.beckoning();
        heardFrom = parent.position();
        var glass=parent.family().glass();
        var previous=glassParent;
        glassParent=glass.callingTo(e)?parent:null;
        if (glassParent!=previous && glassParent!=null) {
            var stand=glass.childStand(e);
            glassApproach=stand==null?null:Walk.stand(stand,1);
            atStand=false;
        }
        phase = Phase.ANSWER; ticks = 0;
        if (glassParent==null || glassParent!=previous) hopped=false;
        if (glassApproach==null || e.motor().current()!=glassApproach) {
            SurfaceApproach.halt(e);
            turnToward(heardFrom);
        }
        if (glassParent==null) {
            e.speak(beckon?"caregiver":"lost_parent");
            GameplayLog.event(e, "family", "child heard parent call parent={} distance={} heardFrom={} beckon={}",
                    parent.getUUID(), Math.round(e.distanceTo(parent) * 10) / 10.0, GameplayLog.at(heardFrom), beckon);
            return heardFrom;
        }
        var parentId=parent.getUUID();
        answerLineResolved=false; answerLineSpoken=false;
        GameplayLog.event(e, "family", "child heard parent call parent={} distance={} heardFrom={} beckon={}",
                parentId, Math.round(e.distanceTo(parent) * 10) / 10.0, GameplayLog.at(heardFrom), beckon);
        e.speakResolved("glass_child_answer", spoken -> {
            answerLineResolved=true; answerLineSpoken=spoken;
            GameplayLog.event(e,"family","glass answer parent={} spoken={}",parentId,spoken);
        });
        return e.position();
    }

    boolean waitingAtGlass() { return glassParent!=null && glassParent.family().glass().callingTo(o.entity()); }

    /** True while the answer holds the child: turning and calling back for the clip, then its hop toward her while in the air. */
    boolean tickAnswer() {
        if (phase != Phase.ANSWER) return false;
        var e = o.entity();
        if (++ticks <= length(beckon ? Behaviors.ANSWER_BECKON : Behaviors.ANSWER_CALL)) return true;
        if (glassParent!=null) {
            if (!waitingAtGlass()) { stop(); return false; }
            if (!answerLineResolved) return true;
            if (!answerLineSpoken) { stop(); return false; }
            if (!hopped) {
                hopped=true;
                if (glassApproach!=null) e.motor().run(body,glassApproach);
            } else if (atStand) {
                // At its side of the pane with the parent just beyond: it squashes its face on the glass once.
                atStand=false;
                var press=GlassPress.toward(e,glassParent);
                if (press!=null) e.motor().run(body,press);
            }
            return true;
        }
        if (!hopped) {
            hopped = true;
            if (e.motor().run(body, new Gesture(Gesture.Kind.HOP_SMALL))) return true;
        }
        if (e.motor().current() instanceof Gesture && e.motor().owner() == body) return true;
        phase = Phase.NONE;
        beckon = false;
        return false;
    }

    /** The family task ended: a call or an answer under way stops here (its body actions end with it). */
    void stop() {
        if (phase == Phase.NONE) return;
        GameplayLog.limited(o.entity(), "family", "call.stop", 200, "child call interrupted phase={} ticks={}", phase, ticks);
        if (phase != Phase.ANSWER) nextCall = o.level().getGameTime() + interval(o.entity());
        o.entity().motor().cancel(body,"family_call_ended");
        glassParent=null;glassApproach=null;atStand=false;
        phase = Phase.NONE;
        beckon = false;
    }
}
