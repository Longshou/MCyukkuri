package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.family.FamilyCall.Kind;
import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.dialogue.SpeechAddress;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.social.Bonds;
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
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * A parent who has lost sight of her dependent child calls for it, and the child that hears answers (project design, user
 * 2026-11-07 life presentation). The search walk itself is {@link FamilyLife}'s, its time limit {@link FamilySeparation}'s.
 *
 * <p>Parent: while she searches and the child is out of sight, she stops, turns toward her last sighting,
 * calls ({@code call_child}) and listens ({@code look_around}). An answer sends her on at
 * once; silence sends her on looking, or makes one near tears droop first ({@code droop}). At each place she looks she calls once more. What she calls, how soon again and with which
 * face follows her {@link SearchWorry}: first a question, then shouts, then a breaking voice, each stage with rounds of its own (more for a
 * warm parent). Every pause lasts its clip. The missing one coming into view is a beat: she starts, shouts and runs to it.</p>
 *
 * <p>Child: a dependent child that hears its own parent's call within {@link #EARSHOT} turns to her, answers
 * ({@code boat_answer_call}; crying when it was lost), hops if it can, and sets out for where the call came from, or straight to her when
 * it sees her. It answers each call once; a baby kept to its nest stays home instead. Transient: a reload starts with no call under way.</p>
 */
final class ChildCall {
    enum Phase { NONE, CALL, LISTEN, DROOP, ANSWER }
    /** How far a call carries, over open ground and through glass (blocks; project design). */
    static final double EARSHOT = Cue.FAMILY_CALL.loudness;
    /** Directed calls and replies take dialogue turns, like the exchange through glass. */
    private static final int TURN = 2;
    private final FamilyLife o;
    private Phase phase = Phase.NONE;
    private boolean beckon;
    private int ticks, rounds;
    /** Parent: the child her rounds count for, the tick her current call began and the earliest tick of the next one. */
    private UUID called;
    private long callStart = -1, nextCall, retryAt;
    /** Parent: when she began to look for that child (-1: she does not), the stage her rounds were called in, when she last saw it, and when she last heard it answer. */
    private long since = -1, sighted = UNSEEN, spotted = UNSEEN, lastHeardAt = UNSEEN;
    private long nextPeerAsk, nextLament;
    private int peerPause;
    private boolean missingBeckon;
    private final Set<UUID> askedPeers = new HashSet<>();
    private SearchWorry voiced = SearchWorry.ASKING;
    private static final long UNSEEN = Long.MIN_VALUE / 2;
    /** Cooldown between peer questions and between self-blame/grumble laments (ticks). */
    private static final int PEER_ASK_GAP = 400, LAMENT_GAP = 500, PEER_PAUSE_TICKS = 20;
    /** Out of sight this long (ticks), the child coming into view again is news to her. */
    private static final int LOST_AGAIN = 200;
    /** A call this recent (ticks) still counts for the place she comes to. */
    private static final int JUST_NOW = 100;
    /** A child runs to the parent whose searching call it heard this recently (ticks). */
    private static final int CALLED_FOR = 400;
    record HeardHelp(UUID caller, Vec3 heardAt, long until) {}
    /** How long a heard trapped-kin help call stays worth walking toward (ticks). */
    private static final int HELP_MEMORY_TICKS = 600;
    private FamilyCall emitted, reply;
    private final Map<UUID, FamilyCall> heard = new HashMap<>(2);
    private final Map<UUID, Vec3> heardFrom = new HashMap<>(2);
    private final Map<UUID, FamilyCall> answered = new HashMap<>(2);
    private final Map<UUID, HeardHelp> heardHelp = new HashMap<>(2);
    /** Child: whether the glass answer line resolved and whether it was actually spoken. */
    private boolean answerLineResolved, answerLineSpoken;
    private long answeredDenial = -1;
    private boolean hopped;
    private YukkuriEntity glassParent;
    private Walk glassApproach;
    /** The standalone turn played while no call phase is running (for instance spotting the missing child). */
    private Face turn;
    /** It reached its side of the pane, and it has pressed its face on it since its last answer. */
    private boolean atStand, pressed;
    /** The turn and the answering hop belong to the call while a phase runs or its own turn is current. */
    private final MotorOwner body = new MotorOwner() {
        @Override public String ownerId() { return "family_call"; }
        @Override public boolean active() { return phase != Phase.NONE || turn != null && o.entity().motor().current() == turn; }
        @Override public void finished(Action action, Outcome outcome) {
            if (action == turn) turn = null;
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

    /** It jumps at her at once; "mama!" comes in its turn, and only then do her judges hear it. */
    boolean addressMother(YukkuriEntity mother) {
        var child = o.entity();
        if (child.distanceToSqr(mother) > 4) return false;
        long heard = mother.pet().discovery().denialHeard(mother, child);
        if (heard <= answeredDenial) return true;
        child.getLookControl().setLookAt(mother, 30, 30);
        if (child.hasDelayedLine()
                || !child.showReaction(YukkuriAction.JOY_JUMP, "happy", "", YukkuriAction.JOY_JUMP.durationTicks(), FaceRules.Tier.MEDIUM)) return false;
        child.speakCueThen(SpeechAddress.kin(SpeechAddress.Kin.MOTHER), null, 2, () -> {
            answeredDenial = heard;
            mother.pet().discovery().addressed(mother, child);
        });
        return answeredDenial == heard;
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

    boolean hearsColdCry(UUID child) {
        var entry = o.headcount().memory().entry(child);
        return entry != null && entry.coldUntil() > o.level().getGameTime();
    }

    String describe() {
        return phase + " ticks=" + ticks + " rounds=" + rounds + "/" + rounds(o.entity()) + " nextCall=" + nextCall;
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
        // On the very spot she calls the way she came.
        if (e.position().subtract(at).horizontalDistanceSqr() < .25) return;
        // Another owner (e.g. an active walk) already owns body yaw: glance with head look control instead of colliding.
        if (e.motor().heldByOther(body.ownerId())) {
            e.getLookControl().setLookAt(at.x, e.getEyeY(), at.z);
            return;
        }
        float yaw = SurfaceApproach.yaw(e.position(), at);
        var current = e.motor().current();
        boolean ownTurn = current != null && current == turn;
        boolean otherMotor = current != null && current != turn;
        if (!FamilySearchPolicy.shouldTurn(e.yBodyRot, yaw, ownTurn ? (double) turn.target() : null, otherMotor, Face.FACE_ARRIVED)) {
            if (otherMotor) e.getLookControl().setLookAt(at.x, e.getEyeY(), at.z, 20, 20);
            return;
        }
        var face = new Face(yaw);
        if (e.motor().run(body, face)) turn = face;
    }

    private void beginCall(UUID relative, Vec3 toward, String line) {
        called = relative;
        phase = Phase.CALL;
        beckon = false;
        ticks = 0;
        callStart = o.level().getGameTime();
        SurfaceApproach.halt(o.entity());
        turnToward(toward);
        if (o.adult() && o.headcount().searchingAllowed(relative)) speak(relative, line, Kind.SEARCH);
        else o.entity().speak(line);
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

    void beginBeckon(UUID child) {
        emitted = reply = null;
        if (!child.equals(called)) {
            since = -1;
            voiced = SearchWorry.ASKING;
            lastHeardAt = UNSEEN;
            askedPeers.clear();
            nextPeerAsk = nextLament = 0;
        }
        called = child;
        beckon = true;
        missingBeckon = o.headcount().unresolved(child);
        if (missingBeckon && since < 0) since = o.level().getGameTime();
        rounds = 0;
        nextCall = retryAt = 0;
    }

    long beckonReady() { return nextSpeech("addr_child"); }

    boolean tickBeckon(UUID child) {
        var e = o.entity();
        long now = o.level().getGameTime();
        boolean unresolved = missingBeckon && o.headcount().unresolved(child);
        if (unresolved && since < 0) since = now;
        if (phase == Phase.NONE) {
            if (now < retryAt) return true;
            var worry = unresolved ? worry(child) : SearchWorry.ASKING;
            String line = !unresolved || rounds == 0 && worry == SearchWorry.ASKING ? "addr_child" : worry.line;
            if (now < nextCall || rounds >= rounds(e) && (!unresolved || worry == voiced)) return false;
            if (nextSpeech(line) > now) return true;
            if (unresolved && worry != voiced) rounds = 0;
            voiced = worry;
            rounds++;
            phase = Phase.CALL;
            beckon = true;
            ticks = 0;
            callStart = now;
            speak(child, line, Kind.BECKON);
        } else if (++ticks >= length(phase == Phase.CALL ? Behaviors.BECKON_CHILD : Behaviors.CALL_LISTEN)) {
            if (phase == Phase.CALL) {
                phase = Phase.LISTEN;
                ticks = 0;
            } else {
                phase = Phase.NONE;
                nextCall = now + (unresolved ? voiced.interval(e.life().personality().friendliness()) : interval(e));
                // The same vain round from a hat as on foot.
                if (unresolved && !received(child) && lastHeardAt < callStart) lament(child);
            }
        }
        return beckoning() || now < retryAt;
    }

    int beckonRounds() { return rounds; }
    boolean beckoning() { return (phase == Phase.CALL || phase == Phase.LISTEN) && beckon; }
    boolean beckonSpeaking() { return emitted != null && emitted.kind() == Kind.BECKON && o.level().getGameTime() <= emitted.speechEnd(); }
    boolean beckoningMissing() { return beckoning() && missingBeckon && since >= 0; }
    boolean answeringBeckon() { return phase == Phase.ANSWER && beckon; }
    boolean received(UUID child) { return reply != null && reply.equals(emitted) && child.equals(reply.child()); }

    void endBeckon() {
        stop();
        beckon = false;
        missingBeckon = false;
        called = null;
        emitted = reply = null;
        rounds = 0;
        nextCall = retryAt = 0;
        since = -1;
        voiced = SearchWorry.ASKING;
        lastHeardAt = UNSEEN;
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
        if (beckon || child == null || !child.equals(called)) return;
        if (phase != Phase.ANSWER) stop();
        called = null;
        rounds = 0;
        nextCall = retryAt = 0;
        since = -1;
        voiced = SearchWorry.ASKING;
        sighted = spotted = lastHeardAt = UNSEEN;
        askedPeers.clear();
        nextPeerAsk = nextLament = 0;
        peerPause = 0;
    }

    private boolean duskOrNight() {
        long time = Math.floorMod(o.level().getDayTime(), 24000L);
        return time >= 12000L && time < 23000L;
    }

    private boolean dangerNow() {
        var e = o.entity();
        return e.isPanicking() || e.mind().feeling().terrified() || e.hurtTime > 0
                || e.body().condition().hasSkinOrBurnDamage() || o.level().isRainingAt(e.blockPosition());
    }

    private long sinceHeard() {
        return lastHeardAt == UNSEEN ? -1 : Math.max(0, o.level().getGameTime() - lastHeardAt);
    }

    /** How far her worry over the child she looks for has gone. */
    SearchWorry worry() {
        return worry(called);
    }

    SearchWorry worry(UUID child) {
        if (since < 0) return SearchWorry.ASKING;
        var p = o.entity().life().personality();
        var entry = child == null ? null : o.headcount().memory().entry(child);
        boolean baby = entry != null && entry.observation().needsCarry();
        double childSize = entry == null ? 0 : entry.observation().size();
        return SearchWorry.at(o.level().getGameTime() - since, p.attachment(), p.selfControl(), p.boldness(),
                duskOrNight(), dangerNow(), baby, childSize, sinceHeard());
    }

    private void heardReply(UUID child) {
        // Only the voice of the one she is looking for eases her; a sibling answering at her side does not.
        if (!child.equals(called)) return;
        var before = worry(child);
        lastHeardAt = o.level().getGameTime();
        var after = worry(child);
        if (after != before)
            GameplayLog.event(o.entity(), "family", "child reply eased worry child={} from={} to={}", child, before, after);
    }

    /** While searching on foot, pauses briefly to ask an awake recognized peer she meets whether it saw the missing child. */
    boolean askPeerNearby(UUID child) {
        if (peerPause > 0) {
            peerPause--;
            SurfaceApproach.halt(o.entity());
            return true;
        }
        var e = o.entity();
        long now = o.level().getGameTime();
        if (phase != Phase.NONE || now < nextPeerAsk || !e.onGround() || e.hasReaction() || nextSpeech("child_search_ask_peer") > now)
            return false;
        YukkuriEntity peer = null;
        double best = 25;
        for (var candidate : o.level().getEntitiesOfClass(YukkuriEntity.class, e.getBoundingBox().inflate(5, 2, 5),
                other -> other != e && other.isAlive() && !other.getUUID().equals(child) && !askedPeers.contains(other.getUUID())
                        && other.profile().dangerToYukkuri() == e.profile().dangerToYukkuri() && e.life().personality().fear(other.getUUID()) < 60
                        && Senses.awake(other) && e.life().canRecognize(other) && other.life().canRecognize(e) && Senses.sees(e, other))) {
            double d = e.distanceToSqr(candidate);
            if (d < best) { best = d; peer = candidate; }
        }
        if (peer == null) return false;
        askedPeers.add(peer.getUUID());
        nextPeerAsk = now + PEER_ASK_GAP;
        peerPause = PEER_PAUSE_TICKS;
        SurfaceApproach.halt(e);
        turnToward(peer.position());
        e.getLookControl().setLookAt(peer, 30, 30);
        e.showReaction("confused_small", "", FaceRules.Tier.MEDIUM);
        e.speakResolved("child_search_ask_peer", TURN, spoken -> {});
        GameplayLog.event(e, "family", "child search ask peer child={} peer={} worry={}", child, peer.getUUID(), worry(child));
        return true;
    }

    /** She has called for {@code child} and not had it back since: finding it is a reunion, not the gathering of a stray. */
    boolean missed(UUID child) { return child.equals(called) && since >= 0 && rounds + voiced.ordinal() > 0; }

    /** How many loaded ticks she has been calling for {@code child} (0 if not). */
    long callingTicks(UUID child) { return child != null && child.equals(called) && since >= 0 ? Math.max(0, o.level().getGameTime() - since) : 0; }

    /** She has come to a place where it may be: she calls from there too, however often she has called already, unless she did just now. */
    void callsHere() {
        long now = o.level().getGameTime();
        if (now - callStart < JUST_NOW) return;
        rounds = Math.min(rounds, rounds(o.entity()) - 1);
        nextCall = now;
    }

    /** She has called since {@code tick}. */
    boolean calledSince(long tick) { return callStart >= tick; }

    /** She has seen the child she called for and runs to it. */
    boolean running(UUID child) { return missed(child) && spotted != UNSEEN; }

    /**
     * The child she called for comes into view: she starts, shouts that she has found it (it hears that as a call) and then runs to it.
     * True while the start holds her.
     */
    boolean spots(YukkuriEntity child) {
        var e = o.entity();
        long now = o.level().getGameTime();
        boolean news = missed(child.getUUID()) && now - sighted > LOST_AGAIN;
        sighted = now;
        if (news) {
            stop();
            callStart = now;
            int number = rounds;
            spotted = now;
            if (Performances.play(e, "fear.child_spotted", Facts.of("child_spotted").to(child)
                    .whenSpoken(spoken -> carries(child.getUUID(), Kind.SEARCH, now, number, spoken))))
                spotted = now + Moments.ticks(e.reactionMoment());
            GameplayLog.event(e, "family", "missing child spotted child={} distance={} calling={} worry={}", child.getUUID(),
                    Math.round(e.distanceTo(child) * 10) / 10.0, now - since, worry());
        }
        if (now >= spotted) return false;
        SurfaceApproach.halt(e);
        turnToward(child.position());
        e.getLookControl().setLookAt(child, 30, 30);
        return true;
    }

    /**
     * The parent's own pauses in her search for {@code child}: true while one holds her still (her walk waits). A call starts only on
     * the ground, out of the child's sight, between her reactions and within her rounds; her search walks on between calls.
     */
    boolean tickParent(UUID child, Vec3 toward, boolean visible) {
        var e = o.entity();
        long now = o.level().getGameTime();
        if (phase == Phase.NONE) {
            if (!child.equals(called)) { called = child; rounds = 0; nextCall = 0; since = -1; voiced = SearchWorry.ASKING; sighted = spotted = lastHeardAt = UNSEEN; askedPeers.clear(); nextPeerAsk = nextLament = 0; peerPause = 0; }
            if (visible) return false;
            if (since < 0) since = now;
            var worry = worry(child);
            if (now < nextCall || rounds >= rounds(e) && worry == voiced || !e.onGround() || e.hasReaction() || nextSpeech(worry.line) > now) return false;
            if (worry != voiced) rounds = 0;
            voiced = worry;
            rounds++;
            beginCall(child, toward, worry.line);
            GameplayLog.event(e, "family", "child call started child={} round={}/{} worry={} calling={} dusk={} danger={} sinceHeard={} lastKnown={} friendliness={}",
                    child, rounds, rounds(e), worry, now - since, duskOrNight(), dangerNow(), sinceHeard(), GameplayLog.at(toward), e.life().personality().friendliness());
            return true;
        }
        if (phase == Phase.ANSWER) return false;
        boolean answered = received(child);
        if (visible) { walkOn(now, "in_sight", child); return false; }
        if (phase != Phase.CALL && answered) {
            Performances.play(e, "fear.call_answered", Facts.of("")); walkOn(now, "answered", child); return false;
        }
        var before = phase;
        boolean calling = tickSilence();
        if (before == Phase.LISTEN && phase == Phase.DROOP) {
            GameplayLog.event(e, "family", "child call unanswered child={} round={}/{} worry={}", child, rounds, rounds(e), voiced);
            lament(child);
            // Only one near tears stands there drooping; the others look on at once.
            if (voiced != SearchWorry.TEARFUL) { phase = Phase.NONE; calling = false; }
            nextCall = now + voiced.interval(e.life().personality().friendliness());
        }
        return calling;
    }

    /** After a vain round in a raised worry she blames herself or grumbles, by temper, now and then. */
    private void lament(UUID child) {
        var e = o.entity();
        long now = o.level().getGameTime();
        if (voiced == SearchWorry.ASKING || now < nextLament) return;
        var p = e.life().personality();
        String line = SearchWorry.lamentLine(p.friendliness(), p.boldness(), p.selfControl());
        if (nextSpeech(line) > now) return;
        nextLament = now + LAMENT_GAP;
        e.speakResolved(line, TURN, spoken -> {});
        GameplayLog.event(e, "family", "child search lament child={} line={} worry={}", child, line, voiced);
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
        phase=Phase.CALL;ticks=0;
        turnToward(child.position());
        speak(target, "glass_wait", Kind.GLASS);
    }

    private void speak(UUID child, String line, Kind kind) {
        var parent = o.entity();
        long round = callStart;
        int number = rounds;
        emitted = reply = null;
        // Glass calls use the line's own queued turn. The other calls already waited for nextSpeech.
        parent.speakResolved(line, kind == Kind.GLASS ? 0 : TURN, spoken -> carries(child, kind, round, number, spoken));
    }

    /** Records a fleeing parent's follow-me call directly so an uncarried child hears it and runs along. */
    void heardFlightCall(YukkuriEntity parent) {
        if (o.adult() || !hears(o.entity(), parent)) return;
        long now = o.level().getGameTime();
        var call = new FamilyCall(parent.getUUID(), o.entity().getUUID(), now, now + 40, now + 200, Kind.BECKON);
        heard.put(parent.getUUID(), call);
        heardFrom.put(parent.getUUID(), parent.position());
        o.entity().family().absence().sighted(parent);
        o.entity().drive().urgent();
    }

    private static boolean isHelpKin(YukkuriEntity listener, YukkuriEntity caller) {
        return listener.family().caresFor(caller) || Bonds.careOrMate(listener, caller)
                || Bonds.directParentChild(listener, caller) || Bonds.sibling(listener, caller);
    }

    /** Records a hungry trapped relative's help call without disturbing KinAbsence search memory, so kin weigh coming to help. */
    public void heardHelpCall(YukkuriEntity caller) {
        var listener = o.entity();
        if (caller == listener || !caller.isAlive() || !Senses.awake(listener) || listener.isPanicking()) return;
        if (!isHelpKin(listener, caller)) return;
        Vec3 at = caller.position();
        heardHelp.put(caller.getUUID(), new HeardHelp(caller.getUUID(), at, o.level().getGameTime() + HELP_MEMORY_TICKS));
        listener.getLookControl().setLookAt(at.x, at.y + 0.3, at.z, 30, 30);
        listener.drive().urgent();
        GameplayLog.limited(listener, "family", "help_call_heard", 200,
                "heard help call from={} distance={}", caller.getUUID(), Math.round(listener.distanceTo(caller)));
    }

    /** Pure peek of the best heard help call this body wants to walk to right now (weighed against own need and danger). */
    HeardHelp bestHelp(double[] outDesire) {
        if (heardHelp.isEmpty()) return null;
        var listener = o.entity();
        long now = o.level().getGameTime();
        boolean endangered = listener.isPanicking() || listener.status().reactions().threat().responding()
                || listener.danger().alert() >= 0.55;
        HeardHelp best = null;
        double bestScore = 0;
        var it = heardHelp.entrySet().iterator();
        while (it.hasNext()) {
            var h = it.next().getValue();
            if (now >= h.until()) { it.remove(); continue; }
            if (!(o.level().getEntity(h.caller()) instanceof YukkuriEntity caller) || !caller.isAlive()) {
                it.remove();
                continue;
            }
            if (!isHelpKin(listener, caller)) { it.remove(); continue; }
            boolean caregiverOrMate = o.caresFor(caller) || Bonds.eitherMate(listener, caller) || Bonds.parentOf(caller, listener);
            boolean canMove = (o.adult() || o.subadult() || Bonds.parentOf(caller, listener))
                    && !listener.crawler() && !listener.isPassenger() && !ParentCarry.awaitsCarrier(listener);
            double dist = listener.position().distanceTo(h.heardAt());
            double score = FamilyDutyMath.helpCallDesire(listener.life().nutrition(), listener.life().energy(),
                    endangered, caregiverOrMate, canMove, dist);
            if (score > bestScore) { bestScore = score; best = h; }
        }
        if (best != null && outDesire != null && outDesire.length > 0) outDesire[0] = bestScore;
        return best;
    }

    boolean hasActiveHelp() {
        return bestHelp(null) != null;
    }

    void clearHelp(UUID caller) {
        if (caller != null) heardHelp.remove(caller);
    }

    /** The call of {@code round} was said (or not): every young of hers in earshot hears it, and the one it is for knows it is meant. */
    private void carries(UUID child, Kind kind, long round, int number, boolean spoken) {
        var parent = o.entity();
        if (kind == Kind.BECKON) GameplayLog.event(parent, "family", "beckon call child={} round={}/{} spoken={}",
                child, number, rounds(parent), spoken);
        if (kind == Kind.GLASS) GameplayLog.event(parent, "family", "glass call child={} spoken={}", child, spoken);
        if (!spoken) {
            if (kind == Kind.BECKON && round == callStart && child.equals(called) && phase == Phase.CALL) {
                phase = Phase.NONE;
                rounds = Math.max(0, rounds - 1);
                retryAt = o.level().getGameTime() + 20;
            }
            return;
        }
        long now = o.level().getGameTime();
        var call = new FamilyCall(parent.getUUID(), child, now, parent.speechEnd(), now + interval(parent), kind);
        if (round == callStart && child.equals(called)) emitted = call;
        for (var listener : Senses.withinReach(o.level(), parent.getEyePosition(), Cue.FAMILY_CALL, parent)) {
            if (!parent.family().caresFor(listener)) continue;
            boolean addressed = child.equals(listener.getUUID());
            if (!hears(listener, parent)) {
                if (addressed) GameplayLog.event(listener, "family", "call unheard parent={} kind={} spoken={} distance={}",
                        parent.getUUID(), kind, now, listener.distanceTo(parent));
                continue;
            }
            listener.family().absence().sighted(parent);
            if (addressed) {
                listener.family().call().heard.put(parent.getUUID(), call);
                listener.family().call().heardFrom.put(parent.getUUID(), parent.position());
                GameplayLog.event(listener, "family", "call received parent={} kind={} spoken={} until={}",
                        parent.getUUID(), kind, now, call.end());
            }
        }
    }

    static boolean hears(YukkuriEntity listener, YukkuriEntity speaker) {
        return listener.level() == speaker.level() && listener.life().canRecognize(speaker)
                && Senses.hears(listener, speaker.getEyePosition(), null, Cue.FAMILY_CALL);
    }

    void deliverReply(FamilyCall call, Cue cue) {
        var child = o.entity();
        for (var listener : Senses.withinReach(o.level(), child.getEyePosition(), Cue.FAMILY_CALL, child)) {
            if (!listener.family().adult() || !listener.family().caresFor(child) || !hears(listener, child)) continue;
            listener.family().headcount().memory().heard(child, cue, null);
            var local = listener.family().call();
            local.heardReply(child.getUUID());
            if (call != null && local.emitted != null && local.emitted.accepts(call, o.level().getGameTime()))
                local.reply = call;
        }
    }

    private void walkOn(long now, String why, UUID child) {
        var e = o.entity();
        GameplayLog.event(e, "family", "child call ended why={} child={} round={}/{} phase={}",
                why, child, rounds, rounds(e), phase);
        phase = Phase.NONE; nextCall = now + interval(e);
    }

    // ------------------------------------------------------------------------------------------------ the child

    boolean beckoned(UUID parent, long after) {
        var call = heard.get(parent);
        return call != null && call.beckonsAfter(after, o.level().getGameTime());
    }

    void waitHere(UUID parent) {
        heard.remove(parent);
        heardFrom.remove(parent);
        answered.remove(parent);
    }

    /** It has set out on a trip of its own: a call it let pass before that no longer fetches it back. */
    void letPass() {
        heard.clear();
        heardFrom.clear();
    }

    private String answerLine(YukkuriEntity parent, Kind kind) {
        return switch (kind) {
            case GLASS -> "glass_child_answer";
            case BECKON -> "caregiver";
            case SEARCH -> Senses.sees(o.entity(), parent)
                    && !o.entity().status().reactions().threat().hiding()
                    && o.entity().status().reactions().threat().stage() == io.github.longshou.mcyukkuri.status.ThreatReaction.Stage.NONE
                    ? "child_sees_parent" : o.forlorn() ? "child_answer_cry" : "child_answer_here";
        };
    }

    boolean answeredLast(UUID parent) {
        var call = heard.get(parent);
        return call != null && call.equals(answered.get(parent));
    }

    /** It heard this parent searching for it a moment ago and has not come to her since. */
    boolean calledFor(UUID parent) {
        var call = heard.get(parent);
        return call != null && call.kind() == Kind.SEARCH && o.level().getGameTime() - call.spoken() <= CALLED_FOR;
    }

    /** Reaching the end of a clip is earlier than the next available speaking turn. */
    private long nextSpeech(String line) {
        return o.entity().nextSpeech(Math.max(TURN, NativeDialogue.priority(line)));
    }

    YukkuriEntity heard() { return caller(true); }

    /** Listen through a beckon before accepting a new leisure invitation, even while the parent is speaking. */
    boolean listeningToBeckon() { return caller(false) != null; }

    private YukkuriEntity caller(boolean readyNow) {
        var e = o.entity();
        if (heard.isEmpty() || o.adult() || phase != Phase.NONE && (!waitingAtGlass() || ticks <= length(Behaviors.ANSWER_CALL))
                || e.isPassenger() || e.life().isSleeping() || e.isPanicking()) return null;
        long now = o.level().getGameTime();
        for (var id : o.caregiverIds()) {
            var call = heard.get(id);
            if (call == null || !call.live(now) || call.equals(answered.get(id))
                    || !(o.level().getEntity(id) instanceof YukkuriEntity parent) || !parent.isAlive()) continue;
            if (!readyNow && call.kind() != Kind.BECKON) continue;
            long turn = nextSpeech(answerLine(parent, call.kind()));
            if (!(readyNow ? call.canAnswer(now, turn) : call.canStillAnswer(now, turn))) continue;
            if (call.kind() == Kind.SEARCH && o.withinFollowDistance(parent)) continue;
            return parent;
        }
        return null;
    }

    Vec3 answer(YukkuriEntity parent) {
        var e = o.entity();
        var id = parent.getUUID();
        var call = heard.get(id);
        answered.put(id, call);
        beckon = call.kind() == Kind.BECKON;
        var at = o.absence().point(id);
        if (at == null) at = heardFrom.get(id);
        var previous = glassParent;
        glassParent = call.kind() == Kind.GLASS ? parent : null;
        if (glassParent != previous && glassParent != null) {
            var stand = parent.family().glass().childStand(e);
            glassApproach = stand == null ? null : Walk.stand(stand, 1);
            atStand = false;
        }
        phase = Phase.ANSWER;
        ticks = 0;
        pressed = false;
        if (glassParent == null || glassParent != previous) hopped = false;
        if (glassApproach == null || e.motor().current() != glassApproach) {
            SurfaceApproach.halt(e);
            turnToward(at);
        }
        GameplayLog.event(e, "family", "child heard parent call parent={} distance={} heardFrom={} beckon={}",
                id, Math.round(e.position().distanceTo(at) * 10) / 10.0, GameplayLog.at(at), beckon);
        answerLineResolved = answerLineSpoken = false;
        e.speakResolvedTo(answerLine(parent, call.kind()), TURN, parent, spoken -> {
            if (spoken) deliverReply(call, Cue.FAMILY_CALL);
            if (call.kind() == Kind.GLASS && call.equals(answered.get(id))) {
                answerLineResolved = true;
                answerLineSpoken = spoken;
                GameplayLog.event(e, "family", "glass answer parent={} spoken={}", id, spoken);
            }
        });
        return glassParent == null ? at : e.position();
    }

    /** A lost child's cry is the line that answers a searching parent. Said while her call is still open, it is that answer: she
     *  hears it from where the child stands, and the child does not say the same line to her a second time. */
    void cried() {
        long now = o.level().getGameTime();
        for (var id : o.caregiverIds()) {
            var call = heard.get(id);
            if (call == null || call.kind() != Kind.SEARCH || !call.live(now) || call.equals(answered.get(id))) continue;
            answered.put(id, call);
            var from = heardFrom.get(id);
            GameplayLog.event(o.entity(), "family", "child heard parent call parent={} distance={} heardFrom={} beckon=false cry=true",
                    id, Math.round(o.entity().position().distanceTo(from) * 10) / 10.0, GameplayLog.at(from));
            deliverReply(call, Cue.FAMILY_CALL);
        }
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
            } else if (atStand && !pressed) {
                // At its side of the pane with the parent just beyond: after each answer it squashes its face on the glass once.
                pressed=true;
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
