package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.perception.ThreatEvidence;
import io.github.longshou.mcyukkuri.body.BodyHit;
import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.component.Interrupt;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.RamPerson;
import io.github.longshou.mcyukkuri.motor.geom.LeadPace;
import io.github.longshou.mcyukkuri.settlement.DenSeal;
import io.github.longshou.mcyukkuri.settlement.ShelterBlockEntity;
import io.github.longshou.mcyukkuri.social.EcologyPresentation;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import java.util.List;

/** The victim's response window. ThreatGoal steers a held stance and FleeGoal owns flight. */
final class StruckResponse implements MotorOwner {
    private final YukkuriEntity body;
    private LivingEntity actor;
    private StruckStance stance;
    private long start, until;
    private double initialDistance;
    private RamPerson bump;
    private Vec3 mouth;
    private long nextTaunt, tauntPauseUntil;
    /** The danger of a struck flight in progress, its start tick, and until when the body remembers that the lead held it back. */
    private LivingEntity fleeing;
    private long fleeStart, tetherUntil;
    private static final int FLIGHT_TICKS = 110, TETHER_MEMORY = 400;
    /** Struck by its own owner with its own nest this near, a fleeing pet walks home (LearnedFear.RetreatGoal) instead of the panic bolt; the request waits this long for the body to be free. */
    static final double HOME_REACH = 16;
    private static final int HOME_REQUEST_TICKS = 60;
    private LivingEntity homeFrom;
    private long homeAt;

    StruckResponse(YukkuriEntity body) { this.body = body; }
    @Override public String ownerId() { return Behaviors.STRUCK; }
    @Override public boolean active() {
        return stance != null && body.level().getGameTime() < until && actor.isAlive() && actor.level() == body.level();
    }

    boolean fighting() { return active() && stance == StruckStance.PUFF_FIGHT; }
    boolean leadingFrom(LivingEntity danger) { return stance == StruckStance.LEAD_AWAY && actor == danger && active(); }

    /**
     * Why the body sees no way out of {@code danger}, or null when it sees one. It judges from what it perceives (its footing, the
     * routes it can plan) and from what it has learned by trying, never from knowing it is tied: a lead is found out by being pulled up
     * short in a flight ({@link #heldBack}), and remembered for {@link #TETHER_MEMORY} ticks while it is still on.
     */
    private String exitBlock(LivingEntity danger) {
        if (!Reactions.freeToReact(body)) return "not_free";
        if (tetherHolds()) return "lead_held_it";
        if (body.grief().protecting()) return "protecting";
        if (body.shellRetraction().available()) return "shell";
        var fix = contact(danger);
        return (body.status().reactions().threat().airEscape(danger)
                ? body.predator().hasAirExit() : fix == null || body.status().reactions().threat().flight().hasExit(fix)) ? null : "no_route";
    }

    private ThreatEvidence.Fix contact(LivingEntity danger) {
        return body.status().reactions().threat().contact(danger);
    }

    private boolean exitOpen(LivingEntity danger) { return exitBlock(danger) == null; }

    /** The lead stopped its last flight and is still on: it is not tried again until the memory runs out (the retry is the stance of a body that knows it is held). */
    private boolean tetherHolds() { return body.isLeashed() && body.level().getGameTime() < tetherUntil; }

    /**
     * Each tick of a struck flight: a lead pulls the runner up short at vanilla's elastic distance, the one place the body feels it. It
     * then remembers that this flight failed and judges again with no way out, so the second attempt is a different one (a bold body
     * strains and fights, a timid one freezes or pleads) and the same flight is not run again until the memory fades or the lead is off.
     */
    boolean heldBack() {
        var danger = fleeing;
        long now = body.level().getGameTime();
        var holder = body.getLeashHolder();
        if (danger == null || holder == null || now - fleeStart > FLIGHT_TICKS || !danger.isAlive()
                || body.distanceTo(holder) < LeadPace.ELASTIC - .2) return false;
        tetherUntil = now + TETHER_MEMORY;
        fleeing = null;
        body.setPanicTicks(0);
        SurfaceApproach.halt(body);
        GameplayLog.event(body, "threat", "flight held back by lead holder={} distance={} fled={} attacker={} remembered_for={}",
                holder.getUUID(), body.distanceTo(holder), now - fleeStart, danger.getUUID(), TETHER_MEMORY);
        decide(danger, 0);
        return true;
    }

    StruckStance decide(LivingEntity danger, float loss) { return decide(danger, loss, BodyHit.Kind.ATTACK); }

    StruckStance decide(LivingEntity danger, float loss, BodyHit.Kind kind) {
        homeFrom = null;
        var seal = body.status().reactions().threat().seal();
        boolean finish = seal.holdsThroughHit();
        if ((!finish || leadingFrom(danger)) && homeTactic(danger)) {
            GameplayLog.event(body, "threat", "struck stance=LEAD_AWAY attacker={} loss={}", danger.getUUID(), loss);
            return StruckStance.LEAD_AWAY;
        }
        if (finish || !seal.active() && seal.tryCommit(danger, DenSeal.Side.INSIDE)) {
            if (finish) {
                var home = body.habitat().shelter();
                seal.commit(danger, home.contains(body.blockPosition()) ? DenSeal.Side.INSIDE : DenSeal.Side.OUTSIDE);
                startFlight(danger);
                body.struckReaction(EcologyPresentation.action(Behaviors.NEST_PRESS), "teary",
                        ReactionSpeech.struck(StruckStance.SEAL, loss > 0, false, false), 20, danger);
            } else startRetreat(danger, ReactionSpeech.struck(StruckStance.SEAL, loss > 0, false, false), loss > 0);
            GameplayLog.event(body, "threat", "struck stance=SEAL attacker={} loss={}", danger.getUUID(), loss);
            return StruckStance.SEAL;
        }
        var p = body.life().personality();
        var id = body.status().identity();
        int young = body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(6), body.family()::caresFor).size();
        String blocked = exitBlock(danger);
        boolean fromOwner = danger.getUUID().equals(body.pet().owner());
        var inputs = new StruckStance.Inputs(p.temperament(),
                body.mind().unease(), p.fear(danger.getUUID()), body.body().healthRatio(), loss, body.getMaxHealth(),
                id, body.newbornStage(), young, blocked == null, fromOwner
                && p.trust(danger.getUUID()) >= 0, !body.body().weak() && body.life().energy() >= 15,
                stance == StruckStance.FREEZE && active(),
                fromOwner ? SocialDisposition.ownerTie(body) : 0, SocialDisposition.ownerDread(body, danger.getUUID()));
        var choice = StruckStance.decide(inputs);
        clear("struck");
        body.setPanicTicks(0);
        SurfaceApproach.halt(body);
        if (choice == StruckStance.FLEE) {
            if (loss == 0) {
                body.interrupt(Interrupt.FRIGHT);
                body.life().involuntaryRelease("fright", false);
            }
            if (!fleeHome(danger, loss > 0)) flee(danger, loss > 0, kind == BodyHit.Kind.BLOW);
        }
        else {
            actor = danger;
            stance = choice;
            start = body.level().getGameTime();
            initialDistance = body.distanceToSqr(actor);
            if (choice == StruckStance.PUFF_FIGHT && inputs.exitOpen() && initialDistance < 25) bump = new RamPerson(actor);
            String line = ReactionSpeech.struck(choice, loss > 0, ReactionSpeech.trustsCareFrom(id, inputs.trustedOwner()), bump != null);
            switch (choice) {
                case FREEZE -> hold(YukkuriAction.BRACE, inputs.baby() ? "cry" : "horrified", line, inputs.freezeTicks());
                // Held by a lead it has learned of, or pinned in place, a body that fights strains against it.
                case PUFF_FIGHT -> hold(tetherHolds() || body.operations().pinned() ? YukkuriAction.STRUGGLE : YukkuriAction.PUFF, "angry", line, 50);
                case PLEAD -> hold(YukkuriAction.BEG, "cry", line, 48);
                case ENDURE -> hold(YukkuriAction.STAND_GROUND, inputs.baby() ? "cry" : "teary", line, 40);
                case FLEE, LEAD_AWAY, SEAL -> throw new IllegalStateException("Cannot hold " + choice);
            }
            if (!inputs.baby()) {
                var feeling = body.mind().feeling();
                float power = threatPower(danger);
                if (choice == StruckStance.PUFF_FIGHT) {
                    feeling.begin(EmotionCourse.Kind.RAGE, power, danger.getUUID(), body.blockPosition());
                } else {
                    body.setLastHurtByMob(danger);
                    feeling.frightened(power);
                }
            }
        }
        GameplayLog.event(body, "threat", "struck stance={} attacker={} loss={} exit={} blocked={} held={} identity={} duration={} dialogue={}",
                choice, danger.getUUID(), loss, inputs.exitOpen(), blocked, tetherHolds(), id.id(),
                choice == StruckStance.FLEE ? body.newbornStage() ? 96 : 104 : until - start, body.getDialogueKey());
        return choice;
    }

    private List<YukkuriEntity> dependants(ShelterBlockEntity home) {
        return body.level().getEntitiesOfClass(YukkuriEntity.class, home.interior(), child -> child.isAlive()
                && home.owns(child.getUUID()) && home.contains(child.blockPosition()) && body.family().caresFor(child));
    }

    boolean homeTactic(LivingEntity danger) {
        var home = body.habitat().shelter();
        if (!(body.family().adult() || body.family().subadult()) || body.body().weak() || !Reactions.freeToReact(body)
                || body.isLeashed() || home == null || !home.owns(body.getUUID()) || home.contains(body.blockPosition())) return false;
        var door = Vec3.atBottomCenterOf(home.entrance());
        boolean continuing = leadingFrom(danger);
        if (!continuing && body.distanceToSqr(door) > 256) return false;
        var p = body.life().personality();
        var t = p.temperament();
        int young = dependants(home).size();
        double score = HomeTactic.lead(t, p.fear(danger.getUUID()), body.body().healthRatio(), young);
        if (score < HomeTactic.LEAD_AT) return false;
        if (continuing) return true;
        clear("restarted");
        actor = danger;
        stance = StruckStance.LEAD_AWAY;
        mouth = door;
        body.status().reactions().threat().flight().shield(danger.getUUID(), door);
        start = body.level().getGameTime();
        until = start + HomeTactic.leadTicks(t);
        nextTaunt = start;
        tauntPauseUntil = 0;
        body.setPanicTicks(0);
        var seal = body.status().reactions().threat().seal();
        boolean first = !seal.active() && seal.tryCommit(danger, DenSeal.Side.OUTSIDE);
        GameplayLog.event(body, "threat", "home tactic stance=LEAD_AWAY score={} dependants={} sealFirst={} den={}",
                score, young, first, home.getBlockPos());
        return true;
    }

    private boolean leadTick(long now) {
        var t = body.life().personality().temperament();
        double fromDen = body.position().distanceTo(mouth);
        String end = !actor.isAlive() || actor.level() != body.level() || body.distanceToSqr(actor) > 576 ? "threat_lost"
                : fromDen >= HomeTactic.leadRange(t) && actor.distanceToSqr(mouth) >= 144 ? "led_away"
                : now >= until ? "expired" : null;
        if (end != null) {
            clear(end);
            return false;
        }
        var threat = body.status().reactions().threat();
        if (threat.seal().committedOutside() && threat.seal().drive(actor)) return true;
        int clip = YukkuriAction.PUFF_TEARY.durationTicks();
        boolean spaced = body.distanceTo(actor) > HomeTactic.tauntGap(t);
        if (now >= nextTaunt) {
            var home = body.habitat().shelter();
            var young = home == null ? List.<YukkuriEntity>of() : dependants(home);
            var line = ReactionSpeech.leadTaunt(!young.isEmpty());
            long speechAt = body.nextSpeech(NativeDialogue.priority(line));
            if (body.hasDelayedLine() || speechAt > now) {
                nextTaunt = Math.max(now + 4, speechAt);
                lead(threat);
                return true;
            }
            var target = actor;
            boolean shown = Performances.play(body, "sad.lead_taunt", Facts.of(line).whenSpoken(spoken -> {
                if (!spoken || !body.isAlive() || !target.isAlive() || target.level() != body.level()) return;
                if (target instanceof YukkuriEntity predator && predator.profile().dangerToYukkuri())
                    for (var child : young)
                        if (predator.predator().divert(body, child)) break;
                GameplayLog.limited(body, "threat", "lead_taunt", 60, "lead away taunt distance={} attacker={}", () -> new Object[]{
                        body.distanceTo(target), target.getUUID()});
            }));
            if (shown && spaced) {
                SurfaceApproach.halt(body);
                body.getLookControl().setLookAt(actor, 30, 30);
                tauntPauseUntil = now + clip;
            } else {
                // Predator is already inside tauntGap (or the taunt beat was deferred): keep drawing it away rather than halting into its jaws.
                lead(threat);
            }
            nextTaunt = shown ? now + clip * 2L : now + 10;
        } else if (now >= tauntPauseUntil) lead(threat);
        return true;
    }

    /** Draw the attacker away from where this body perceived it last; an attacker it neither sees nor remembers is not led. */
    private void lead(ThreatReaction threat) {
        var fix = threat.contact(actor);
        if (fix != null) threat.flight().lead(fix, mouth);
    }

    private void hold(YukkuriAction action, String face, String line, int duration) {
        until = start + duration;
        body.getLookControl().setLookAt(actor, 30, 30);
        body.struckReaction(action, face, line, duration, actor);
    }

    private int startFlight(LivingEntity danger) {
        clear("struck");
        body.expedition().alarm();
        int ticks = danger == null ? 90 : body.newbornStage() ? 96 : 104;
        fleeing = danger;
        fleeStart = body.level().getGameTime();
        body.setLastHurtByMob(danger);
        body.setPanicTicks(ticks);
        // Only a body actually bolting from a human records where the blow came from, for this flight alone (never a live position).
        if (danger != null && PunishmentReaction.isHuman(danger)) body.status().reactions().threat().noteBlowPoint(danger, ticks);
        // A struck baby cries through the flight, then can follow kin or settle without the older body's terror course.
        if (!body.newbornStage()) body.mind().feeling().frightened(threatPower(danger));
        return ticks;
    }

    private static float threatPower(LivingEntity danger) {
        return danger instanceof YukkuriEntity peer && peer.profile().dangerToYukkuri() ? 1 : .6f;
    }

    private String startledFace(boolean hurt) {
        return body.newbornStage() ? "cry" : body.body().weak() || hurt ? "teary" : "surprise";
    }

    private void startRetreat(LivingEntity danger, String line, boolean hurt) {
        int ticks = startFlight(danger);
        if (body.status().reactions().threat().airEscape(danger)) body.predator().withdraw(danger);
        body.struckReaction(YukkuriAction.STARTLE, startledFace(hurt), line, ticks, danger);
    }

    /** Its own owner struck it and its own nest is in reach with the way clear of the owner: it goes home rather than bolting. */
    private boolean fleeHome(LivingEntity danger, boolean hurt) {
        if (!body.pet().ownedBy(danger.getUUID()) || body.isLeashed() || body.newbornStage()) return false;
        var flight = body.status().reactions().threat().flight();
        if (flight.nestRoute(danger.position(), HOME_REACH, 0) == null) {
            GameplayLog.event(body, "threat", "struck retreat nest unavailable reason={} onGround={} holder={}",
                    flight.nestRouteBlock(danger.position(), HOME_REACH, 0), body.onGround(), danger.getUUID());
            return false;
        }
        homeFrom = danger;
        homeAt = body.level().getGameTime();
        body.setLastHurtByMob(danger);
        body.mind().feeling().frightened(threatPower(danger));
        body.struckReaction(YukkuriAction.STARTLE, startledFace(hurt), ReactionSpeech.struck(StruckStance.FLEE, hurt, false, false), 20, danger);
        return true;
    }

    /** The owner whose blow sends this body home, once (the retreat goal takes it), while the request is fresh. */
    LivingEntity peekHomeRequest() {
        var danger = homeFrom;
        return danger != null && danger.isAlive() && danger.level() == body.level()
                && body.level().getGameTime() - homeAt <= HOME_REQUEST_TICKS ? danger : null;
    }

    void clearHomeRequest() { homeFrom = null; }

    void flee(LivingEntity danger, boolean hurt) { flee(danger, hurt, false); }

    void flee(LivingEntity danger, boolean hurt, boolean blow) {
        if (blow && hurt) {
            startFlight(danger);
            if (body.status().reactions().threat().airEscape(danger)) body.predator().withdraw(danger);
            Performances.play(body, "sad.struck_plea", Facts.of("hurt_plea").to(danger));
            return;
        }
        String line = hurt && (body.newbornStage() || danger == null)
                ? "wounded" : ReactionSpeech.struck(StruckStance.FLEE, hurt, false, false);
        startRetreat(danger, line, hurt);
    }

    /** Every end of a stance goes through here; a lead away says how it ended (the one line the scene and the log read). */
    void clear(String reason) {
        if (stance == StruckStance.LEAD_AWAY)
            GameplayLog.event(body, "threat", "lead away ended reason={} fromDen={} elapsed={}", reason,
                    body.position().distanceTo(mouth), body.level().getGameTime() - start);
        if (stance != null) body.motor().cancel(this, "stance_ended");
        stance = null;
        actor = null;
        bump = null;
        tauntPauseUntil = 0;
    }

    /** Called only by the goal holding MOVE/LOOK, including its last tick. */
    boolean tick() {
        long now = body.level().getGameTime();
        if (stance == StruckStance.LEAD_AWAY) return leadTick(now);
        if (stance == null || !actor.isAlive() || actor.level() != body.level()) { clear("actor_lost"); return false; }
        double distance = body.distanceToSqr(actor);
        boolean expired = now >= until;
        if (stance == StruckStance.FREEZE && (expired && distance < 144 ||
                StruckStance.breaksFreeze((int)(now - start), distance, initialDistance, true)) && exitOpen(actor)) {
            GameplayLog.event(body, "threat", "freeze broke into flight elapsed={} attacker={}", now - start, actor.getUUID());
            body.interruptSpeech();
            flee(actor, false);
            return false;
        }
        if (expired) { clear("expired"); return false; }
        body.getLookControl().setLookAt(actor, 30, 30);
        if (bump != null && now - start >= YukkuriAction.PUFF.durationTicks() / 2) {
            if (bump.check(body).ok()) {
                body.motor().run(this, bump);
                bump = null;
            } else if (distance >= 25 || SurfaceApproach.walkResult(body, RamPerson.approach(body, actor), actor, 1.2)
                    == SurfaceApproach.Result.BLOCKED) bump = null;
        } else if (body.motor().current() == null) SurfaceApproach.halt(body);
        return true;
    }

    YukkuriAction action() {
        if (stance == StruckStance.LEAD_AWAY) {
            if (body.level().getGameTime() < tauntPauseUntil) return YukkuriAction.PUFF_TEARY;
            return body.status().reactions().threat().cornered(actor) ? YukkuriAction.TREMBLE : YukkuriAction.RUN;
        }
        return stance == StruckStance.FREEZE && body.level().getGameTime() - start >= YukkuriAction.BRACE.durationTicks()
                ? YukkuriAction.TREMBLE : body.reactionAction();
    }
}
