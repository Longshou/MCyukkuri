package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.dialogue.SpeechAddress;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.headwear.Recognition;
import io.github.longshou.mcyukkuri.interaction.OperationLife;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.RamPerson;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.PunishmentReaction;
import io.github.longshou.mcyukkuri.status.Reactions;
import java.util.List;
import java.util.EnumSet;
import java.util.Locale;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import static io.github.longshou.mcyukkuri.social.SocialDisposition.ramp;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * A parent that sees (or hears) something done to its young by a person (F 6.2.4 亲油面前用力抓孩子). The one shared entry is
 * {@link #seen}: every act against a young is published there and read by the parents that perceive it ({@link Senses#perceivedHarm}).
 * A young gripped hard: the parent's own pet pleads at its owner's feet (the clinging one nuzzles them in tears, the fearful one kowtows
 * trembling from a step away; it never turns on its owner), a parent not its own charges and shoves the person by its nerve or begs in
 * fright; each further scold, flick or ornament taken while the grip lasts raises the plea a stage. Let go, the parent goes to lick it
 * (the shared {@link io.github.longshou.mcyukkuri.social.WoundComfort} session), then both carry a fright home and huddle pressed
 * together at the nest a while ({@link io.github.longshou.mcyukkuri.mind.EmotionCourse#aftershock}). A gentle lift instead: a trusting
 * parent smiles at it, a fearful one watches tense. Walking uses the ordinary approach; the shove is the motor's {@link RamPerson}.
 * A parent that has its lost young back takes the same walk home with it ({@link #takeHome}), with nobody to fear and no huddle to sit out.
 */
public final class KinWitness extends DriveGoal implements MotorOwner {
    /** What a person does to a young, as its parent learns of it. */
    public enum Act { LIFT, GRIP, SCOLD, FLICK, TAKE_ACCESSORY, RELEASE }
    private enum Reaction { NUZZLE_PLEA, KOWTOW, CHARGE, CRY_PLEA }
    private enum Phase { PLEAD, REUNION, HUDDLE }

    /** Parents are looked for this far round the young; whether they perceive it is the senses' answer. */
    private static final double RANGE = 12;
    /** The longest plea (a grip lasts 5 s; the hand may also hold on through a reload of the scene). */
    private static final int PLEA_TICKS = 400;
    /** Time for the let-go young to land out of the hand before the parent gives up the lick and only takes it home. */
    private static final int REUNION_TICKS = 200;
    /** The walk home; past it they huddle where they are. */
    private static final int HOME_TICKS = 400;
    /** The walk home with a young found again, at its pace: time for the farthest a parent goes to look for it. */
    private static final int REUNITED_TICKS = 1200;
    /** How long a parent on the way home waits for a young that has fallen behind before it goes back to it. */
    private static final int COMES_ON = 100;
    /** The huddle lasts while the parent's fright is at its peak, within half a minute to a minute (F 「好一阵」). */
    private static final int HUDDLE_MIN = 600, HUDDLE_MAX = 1200;
    /** A plea beat repeats after its clip and a short breath; the huddle trembles every three seconds. */
    private static final int BEAT_GAP = 16, TREMBLE_EVERY = 60;
    /** Words in the huddle are occasional: each of the pair speaks again ten to twenty-five seconds after the last (its own hash picks the spot),
     *  so a 30–60 s huddle holds a few lines from each, not a running exchange. */
    private static final int HUDDLE_WORDS_MIN = 200, HUDDLE_WORDS_SPREAD = 300;
    /** Kowtowing and begging in fright keep this far from the person; the clinging plea and the charge come to its feet. */
    private static final double KOWTOW_DISTANCE = 2.4, CRY_DISTANCE = 3.0;
    /** Only the boldest wild parent shoves a second time (user ruling Q9: a shove, no damage, a bolder one repeats once). */
    private static final int SECOND_SHOVE_BOLDNESS = 80;

    private final YukkuriEntity body;
    private Phase phase;
    private YukkuriEntity kin;
    private LivingEntity actor;
    private Reaction reaction;
    private int stage, shoves;
    /** When the step began; when the walk home began (0: still waiting for the lick to end); when the huddle ends (0: not settled). */
    private long since, homeFrom, nextBeat, until, nextWords;
    private boolean leader, settled;
    /** Leading its young home it has stopped for it to catch up; it goes back for it, has done so once, and stays with it when it will not come on. */
    private boolean waits, calledHome, fetching, wentBack, stays;
    private long waitsSince;
    private final GoTo.Travel fetch = new GoTo.Travel();
    /** How the reunion went, for the huddle log ("licked", or why there was no lick). */
    private String reunited;
    private RamPerson shove;
    /** The parent whose huddle this young was last seen to be called into, looked for again every half second. */
    private YukkuriEntity calling;
    private long callingAt;
    /** The stand beside a moving person or body, looked for again every half second. */
    private Vec3 aim;
    private long aimAt;

    public KinWitness(YukkuriEntity body) {
        super(body);
        this.body = body;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    // ---- the shared entry -------------------------------------------------------------------------------------------------------

    /** Something {@code actor} did to {@code young} (or a grip it let go): each parent near it that perceives it answers. */
    public static void seen(YukkuriEntity young, LivingEntity actor, Act act) {
        if (young.level().isClientSide) return;
        for (var parent : young.level().getEntitiesOfClass(YukkuriEntity.class, young.getBoundingBox().inflate(RANGE),
                p -> p != young && p != actor && Bonds.parentOf(p, young))) {
            var witness = parent.kinWitness();
            if (witness.pleadingFor(young, actor)) {
                // Pleading, it is watching that hand: the release, and each further thing done to its young there.
                // A kowtowing parent may not see the hand open, but the young sobs as it drops.
                if (act == Act.RELEASE) {
                    String via = Senses.sees(parent, young) ? "saw"
                            : Senses.perceives(parent, young.getEyePosition(), null, Cue.RELEASED_CRY) != null ? "heard" : null;
                    if (via != null) witness.released(via);
                }
                else if (act != Act.LIFT && act != Act.GRIP) witness.escalate(young, actor, act);
                continue;
            }
            // Anyone else learns of a release by meeting the young later. A young it cannot tell for its own (hatless, to a parent that
            // cannot see past the hat and did not see it come off) is no young of its; a plant-stock parent answers through KinProtection, one paying penance to this
            // person through the penance itself.
            if (act == Act.RELEASE || !parent.life().canRecognize(young) || PunishmentReaction.decidesAsPlantParent(parent, young, actor)
                    || parent.pet().conscience().payingTo(actor) || !perceives(parent, young, actor, act)) continue;
            switch (act) {
                case LIFT -> witness.lifted(young, actor);
                case GRIP -> witness.gripped(young, actor);
                // A scold or flick shows it a young held in that hand it had not seen gripped.
                default -> {
                    if (young.operations().pose() == OperationLife.Pose.GRIP && actor.getUUID().equals(young.operations().operator()))
                        witness.gripped(young, actor);
                }
            }
        }
    }

    /** The act seen, or its blow heard; a young gripped also wails, and a parent that was looking elsewhere hears it. */
    private static boolean perceives(YukkuriEntity parent, YukkuriEntity young, LivingEntity actor, Act act) {
        return Senses.perceivedHarm(parent, young, actor)
                || act == Act.GRIP && Senses.perceives(parent, young.getEyePosition(), null, Cue.HELD_CRY) != null;
    }

    /** This parent's plea for {@code young} owns its answer to what {@code actor} does to it (no separate witness flinch or flight). */
    public boolean pleadingFor(YukkuriEntity young, LivingEntity actor) {
        // The grip itself may just have ended (the release being witnessed), so only the plea's own clock marks it stale.
        return phase == Phase.PLEAD && kin == young && this.actor == actor && body.level().getGameTime() - since < PLEA_TICKS;
    }

    private void lifted(YukkuriEntity young, LivingEntity person) {
        var p = body.life().personality();
        boolean owned = body.pet().ownedBy(person.getUUID());
        double dread = SocialDisposition.ownerDread(body, person.getUUID());
        // Carried gently by an owner it trusts, the young is safe: a parent fond of its owner and not afraid of it smiles.
        boolean calm = owned && ramp(p.attachment(), 40, 85) * (1 - dread) > .45;
        body.getLookControl().setLookAt(young, 30, 30);
        if (calm) Performances.play(body, "joy.kin_lift_calm", Facts.of("kin_lift_calm"));
        else Performances.play(body, "task.child_lift_tense", Facts.of("kin_lift_tense"));
        GameplayLog.event(body, "kin", "witness parent={} child={} act=lift reaction={} owned={} attachment={} dread={} by={}", body.getId(),
                young.getUUID(), calm ? "calm_smile" : "tense_watch", owned, p.attachment(), round(dread), person.getUUID());
    }

    private void gripped(YukkuriEntity young, LivingEntity person) {
        if (pleadingFor(young, person)) return;
        var p = body.life().personality();
        boolean owned = body.pet().ownedBy(person.getUUID());
        double dread = SocialDisposition.ownerDread(body, person.getUUID());
        double nerve = ramp(p.boldness(), 35, 75) * (1 - .6 * ramp(p.fear(person.getUUID()), 20, 70));
        // Its own owner: the clinging one comes to the feet, one that dreads the owner more than it clings kowtows from a step away.
        // Anyone else: a bold one charges, the rest beg in fright.
        Reaction chosen = owned ? (ramp(p.attachment(), 40, 85) * (1 - .5 * dread) > dread ? Reaction.NUZZLE_PLEA : Reaction.KOWTOW)
                : nerve > .5 ? Reaction.CHARGE : Reaction.CRY_PLEA;
        boolean mobile = mobile();
        GameplayLog.event(body, "kin", "witness parent={} child={} act=grip reaction={} stage=1 owned={} attachment={} boldness={} dread={} nerve={} mobile={} by={}",
                body.getId(), young.getUUID(), id(chosen), owned, p.attachment(), p.boldness(), round(dread), round(nerve), mobile, person.getUUID());
        body.getLookControl().setLookAt(young, 30, 30);
        body.forceReaction(face(chosen, 1), line(chosen, 1), FaceRules.Tier.MEDIUM);
        if (!mobile) return;
        stopMoving();
        phase = Phase.PLEAD; kin = young; actor = person; reaction = chosen; stage = 1; shoves = 0;
        since = body.level().getGameTime(); nextBeat = since;
    }

    private void escalate(YukkuriEntity young, LivingEntity person, Act act) {
        // Its hat pulled off: a parent that saw or heard it come off still knows the bare young (the recognition rule's memory); one
        // that missed it and cannot see past the hat finds a stranger in the hand, and the plea dies into a blank stare.
        var known = Recognition.via(body, young);
        if (act == Act.TAKE_ACCESSORY)
            GameplayLog.event(body, "kin", "recognize parent={} young={} via={} intelligence={}", body.getId(), young.getUUID(),
                    known == null ? "none" : known, body.life().personality().intelligence());
        if (known == null) {
            GameplayLog.event(body, "kin", "witness parent={} child={} act={} reaction=unrecognized stage={} intelligence={} by={}", body.getId(),
                    young.getUUID(), act.name().toLowerCase(Locale.ROOT), stage, body.life().personality().intelligence(), person.getUUID());
            Performances.play(body, "fear.kin_unrecognized", Facts.of(""));
            stopMoving();
            end();
            return;
        }
        stage = Math.min(3, stage + 1);
        nextBeat = body.level().getGameTime();
        GameplayLog.event(body, "kin", "witness parent={} child={} act={} reaction={} stage={} by={}", body.getId(), young.getUUID(),
                act.name().toLowerCase(Locale.ROOT), id(reaction), stage, person.getUUID());
        body.forceReaction(face(reaction, stage), line(reaction, stage), FaceRules.Tier.MEDIUM);
    }

    private void released(String via) {
        stopMoving();
        phase = Phase.REUNION;
        reunited = null;
        since = nextBeat = body.level().getGameTime();
        GameplayLog.event(body, "kin", "release parent={} child={} stage={} reaction={} via={} by={}", body.getId(), kin.getUUID(), stage, id(reaction), via, actor.getUUID());
    }

    // ---- the goal -----------------------------------------------------------------------------------------------------------------

    @Override public String ownerId() { return Behaviors.KIN_PLEA; }
    @Override public boolean active() { return phase != null && wanted(); }

    // The lick itself is the shared comfort session's (its own goal); the huddle waits for it to finish. A step no longer wanted
    // (the grip over, the time gone, the young gone) is forgotten; a body not free to move just now (a flinch, a flight, a need) or a
    // higher goal only pauses it.
    @Override protected boolean eligible() {
        return (active() || huddlingParent() != null) && mobile() && !body.woundComfort().active();
    }

    /** This parent leads the huddle home with {@code young} (the young answers it through its own offer, see {@link #begin}). */
    private boolean leadsHuddleFor(YukkuriEntity young) { return active() && phase == Phase.HUDDLE && leader && kin == young; }

    /** The parent that is taking this young home to huddle, if it is near: read by the young's own offer, never written onto it. */
    private YukkuriEntity huddlingParent() {
        if (active() || body.family().adult()) return null;
        long now = body.level().getGameTime();
        if (now - callingAt >= 10 || calling != null && !calling.isAlive()) {
            callingAt = now;
            calling = body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(RANGE),
                    p -> p != body && p.isAlive() && Bonds.parentOf(p, body) && p.kinWitness().leadsHuddleFor(body)).stream().findFirst().orElse(null);
        }
        return calling != null && calling.kinWitness().leadsHuddleFor(body) ? calling : null;
    }

    /** One standing response to a witnessed act on the young, whatever its step (plea, lick, huddle home): an urgent offer of this body's Drive. */
    @Override protected List<Desire> wants() {
        var held = body.drive().held();
        if (held != null && held.executor() == this) return List.of(held.desire());
        var young = active() ? kin : huddlingParent();
        if (young == null) return List.of();
        return List.of(Desire.offer("kin", "witness", young.getUUID(), 85, body.distanceTo(young), Tier.URGENT,
                () -> List.of(body.blockPosition(), young.blockPosition()), () -> phase + " young=" + young.getUUID()));
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        if (!active()) {
            // A step that went stale while paused is overwritten here. The young answers its parent's call to the nest: it takes the huddle itself, trailing the parent.
            var parent = huddlingParent();
            if (parent == null) return false;
            var lead = parent.kinWitness();
            phase = Phase.HUDDLE; kin = parent; actor = lead.actor; leader = false; settled = false; until = homeFrom = 0;
            since = nextBeat = body.level().getGameTime(); stage = lead.stage;
        }
        return true;
    }
    @Override public ExecutorGate.Step advance() {
        step();
        return ExecutorGate.Step.RUNNING;
    }
    @Override public void end(String reason) {
        stopMoving();
        // A step no longer wanted is forgotten when its executor lets go; an offer read never writes.
        if (phase != null && !wanted()) end();
    }

    private boolean wanted() {
        long now = body.level().getGameTime();
        if (!kin.isAlive() || kin.level() != body.level() || !body.isAlive()) return false;
        return switch (phase) {
            // Judged seen when it began; a parent kowtowing to the hand does not un-see the young held in it.
            case PLEAD -> now - since < PLEA_TICKS && actor.isAlive() && kin.operations().pose() == OperationLife.Pose.GRIP
                    && body.distanceToSqr(kin) <= RANGE * RANGE;
            // A lick begun is seen through to the huddle (its own session bounds it) whenever the body is free again.
            case REUNION -> now - since < REUNION_TICKS + HOME_TICKS || reunited != null;
            case HUDDLE -> (huddleEnd() != 0 ? now < huddleEnd() : homeFrom != 0 ? now - homeFrom < homeTicks() + 40 : now - since < PLEA_TICKS + homeTicks())
                    && (leader || kin.kinWitness().leadsHuddleFor(body));
        };
    }

    /** When the huddle ends (0: the parent has not settled yet); the young ends with the parent's hold. */
    private long huddleEnd() { return leader ? until : kin.kinWitness().until; }

    private boolean mobile() {
        return Reactions.free(body) && !body.isLeashed() && !body.isPanicking() && !body.body().weak()
                && !body.life().isSleeping() && !body.life().hasUrgentNeed();
    }

    private void step() {
        // An act published between two selector passes can end the step (a hat gone, an aftershock handed to the young), and the lick
        // begun by the reunion owns the body from the same tick: the selector only stops this goal on its next (even) pass, so the
        // tick in between waits for both.
        if (phase == null || body.woundComfort().active()) return;
        switch (phase) {
            case PLEAD -> plead();
            case REUNION -> reunion();
            case HUDDLE -> huddle();
        }
    }

    private void plead() {
        long now = body.level().getGameTime();
        if (shove != null) {
            if (body.motor().current() == shove) return;
            shove = null;
            nextBeat = now;
        }
        if (reaction == Reaction.CHARGE && shoves < (stage >= 2 && body.life().personality().boldness() >= SECOND_SHOVE_BOLDNESS ? 2 : 1)) {
            var stroke = RamPerson.shove(actor);
            if (stroke.check(body).ok()) {
                if (body.motor().run(this, stroke)) { shove = stroke; shoves++; return; }
                shoves = 2;
            } else if (SurfaceApproach.walkResult(body, RamPerson.approach(body, actor), actor, 1.25) == SurfaceApproach.Result.BLOCKED) {
                GameplayLog.event(body, "kin", "charge blocked parent={} child={}", body.getId(), kin.getUUID());
                shoves = 2;
            }
            return;
        }
        double reach = switch (reaction) {
            case NUZZLE_PLEA, CHARGE -> (actor.getBbWidth() + body.getBbWidth()) / 2 + .15;
            case KOWTOW -> KOWTOW_DISTANCE;
            case CRY_PLEA -> CRY_DISTANCE;
        };
        double flat = body.position().subtract(actor.position()).horizontalDistance();
        // No way to its feet: it pleads from where it is.
        if (flat > reach + .5 && walkBeside(actor, reach, 1.15) != SurfaceApproach.Result.BLOCKED) return;
        SurfaceApproach.halt(body);
        SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), actor.position()));
        if (now < nextBeat) return;
        var clip = clip(reaction, stage);
        // One face per stage, held through the repeated plea (a looping action keeps its face).
        PetScenes.act(body, clip, face(reaction, stage), "", clip.durationTicks(), actor);
        nextBeat = now + clip.durationTicks() + BEAT_GAP;
    }

    private void reunion() {
        long now = body.level().getGameTime();
        var comfort = body.woundComfort();
        // A lick broken off before it touched (the parent's own fright took its body, the young bolted from something else) is still
        // wanted: it begins again while the young is in sight and still hurt, within the reunion's own time; touched, ended otherwise
        // or out of time, the parent takes it home.
        boolean resume = reunited != null;
        if (resume && (comfort.lastContact() > 0 || comfort.interruption() == null || now - since >= REUNION_TICKS + HOME_TICKS)) {
            home("licked");
            return;
        }
        // Straight to it once it is down out of the hand: the lick (which waits, watching, for a young still shaking or bolting to settle)
        // or the reason there is none, then home together.
        // Begun again at most every second, and only with the young in sight and in the session's reach.
        if (resume && now < nextBeat) return;
        // Let the young finish its own release-after-grip reaction (and any bolt away) before comfort begins;
        // the parent follows beside it meanwhile instead of cutting the reaction off.
        if (!kin.onGround() || kin.operations().active() || (!resume && kin.pet().recoveringFromGrip())
                || resume && (!Senses.sees(body, kin) || body.distanceToSqr(kin) > RANGE * RANGE)) {
            if (resume || now - since < REUNION_TICKS) {
                walkBeside(kin, (kin.getBbWidth() + body.getBbWidth()) / 2 + .2, 1.15);
                return;
            }
            home("child_unsettled");
            return;
        }
        String cause = comfort.interruption();
        String refused = comfort.reunite(kin, resume);
        if (resume) {
            nextBeat = now + 20;
            if (refused != null) {
                SurfaceApproach.halt(body);
                body.getLookControl().setLookAt(kin, 30, 30);
                return;
            }
            GameplayLog.event(body, "kin", "comfort resumed after {}; parent={} child={} since_release={}",
                    "own_fright".equals(cause) ? "own fright" : "interruption", body.getId(), kin.getUUID(), now - since);
            return;
        }
        GameplayLog.event(body, "kin", "comfort_lick parent={} child={} started={} reason={}", body.getId(), kin.getUUID(), refused == null,
                refused == null ? "none" : refused);
        // Started: the comfort session's goal takes the body now; this one waits for it to end (and begins it again if it is broken off
        // before it touches), then takes the body back for the huddle.
        if (refused == null) {
            reunited = "licked";
            body.speak("kin_reunion");
        } else home(refused);
    }

    /** The two have found each other again and pressed together (WoundComfort): the parent goes home now, its young at its side (one that
     *  cannot keep up on its own is carried, which is the family's own care). Not from a trip with its party, nor while another young of
     *  its own is still missing. */
    public void takeHome(YukkuriEntity young) {
        if (active() || ParentCarry.needsCarry(young) || body.expedition().active() || body.family().missesYoung()) return;
        kin = young;
        actor = null;
        home("reunited");
    }

    /** After the lick (or without one) mother and young go home together; the young trails its mother. */
    private void home(String after) {
        stopMoving();
        reunited = after;
        phase = Phase.HUDDLE; leader = true; settled = waits = calledHome = fetching = wentBack = stays = false; until = homeFrom = 0;
        since = body.level().getGameTime(); nextBeat = since;
    }

    /**
     * The fright both carry home starts once the lick is over (a fright's own goal would take the body before the comfort session's):
     * the more the parent clings and the more was done to the young before its eyes, the stronger.
     */
    private void shaken() {
        var p = body.life().personality();
        float parentPower = (float) (.3 + .3 * ramp(p.attachment(), 30, 85) + .1 * (stage - 1));
        float youngPower = .5f + .1f * stage;
        var parentFeeling = body.mind().feeling().aftershock(actor, parentPower);
        var youngFeeling = kin.mind().feeling().aftershock(actor, youngPower);
        // A lick that began but never reached the young (it ran, or the way was lost) is reported as such, from the session's outcome.
        String reunion = "licked".equals(reunited) && body.woundComfort().lastContact() == 0 ? "lick_no_contact" : reunited;
        GameplayLog.event(body, "kin", "aftershock parent={} child={} parent_course={} child_course={} reunion={}", body.getId(), kin.getUUID(),
                name(parentFeeling), name(youngFeeling), reunion);
    }

    private void huddle() {
        long now = body.level().getGameTime();
        if (homeFrom == 0) {
            homeFrom = now;
            if (leader && actor != null) shaken();
        }
        if (!settled) {
            boolean there = leader ? walkHome(now) : besideLeader(now);
            if (!there) return;
            settled = true;
            nextWords = now + huddleGap(now);
            if (actor == null) {
                GameplayLog.event(body, "kin", "{} body={} kin={} leader={} after={}", now - homeFrom < homeTicks() ? "home together" : "walk home given up",
                        body.getId(), kin.getUUID(), leader, now - homeFrom);
                until = now;
                return;
            }
            if (leader) {
                int hold = Mth.clamp(body.mind().feeling().untilEased(), HUDDLE_MIN, HUDDLE_MAX);
                until = now + hold;
                GameplayLog.event(body, "kin", "nest_huddle parent={} child={} nest={} hold={} after={} course={}", body.getId(), kin.getUUID(),
                        body.life().homeStand() == null ? "none" : body.life().homeStand().toShortString(), hold, now - homeFrom,
                        body.mind().feeling().describe());
            } else GameplayLog.event(body, "kin", "huddle joined child={} parent={} after={}", body.getId(), kin.getUUID(), now - homeFrom);
        }
        SurfaceApproach.halt(body);
        // Pressed together: each turns to the other and shakes, wearing whatever face its fright has reached.
        if (kin.kinWitness().settled) SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), kin.position()));
        if (now >= nextBeat) {
            var face = body.mind().feeling().moodFace();
            PetScenes.act(body, YukkuriAction.TREMBLE, face == null ? "teary" : face, "", YukkuriAction.TREMBLE.durationTicks(), kin);
            nextBeat = now + TREMBLE_EVERY;
            if (now >= nextWords) {
                body.speak("kin_huddle");
                nextWords = now + huddleGap(now);
            }
        }
    }

    private long huddleGap(long now) { return HUDDLE_WORDS_MIN + Math.floorMod(body.getUUID().hashCode() ^ (int) now, HUDDLE_WORDS_SPREAD); }

    /** The parent to its nest's rest place; with no nest, or none in reach in time, it huddles where it stands. */
    private boolean walkHome(long now) {
        var bed = body.life().homeStand();
        var rest = bed == null ? null : FamilyNest.restPosition(body, bed);
        if (rest == null || now - homeFrom >= homeTicks()) return true;
        if (trails(now)) return false;
        if (stays) return true;
        // Found again: she calls it home on the way, as soon as the words of the embrace are out.
        if (actor == null && !calledHome && !body.hasDelayedLine() && body.nextSpeech(2) <= now) {
            calledHome = true;
            body.speak("reunion_home");
        }
        if (body.distanceToSqr(rest) < .16) return true;
        if (SurfaceApproach.walkResult(body, rest, null, Math.min(.9, body.life().youngsPace())) == SurfaceApproach.Result.BLOCKED) {
            GameplayLog.event(body, "kin", "huddle home unreachable parent={} nest={}", body.getId(), bed.toShortString());
            return true;
        }
        return false;
    }

    /**
     * Its young has fallen behind or out of its sight: it stops, turns back to it and calls it on until it has come up. One that does not
     * come it goes back to: it takes it up when it can, else it tries the way once more, and then stays with it.
     */
    private boolean trails(long now) {
        if (stays) return false;
        if (fetching) { goBackFor(); return !stays; }
        double gap = body.distanceTo(kin);
        boolean behind = waits ? gap > ShoreCare.LAG / 2 || !Senses.sees(body, kin)
                : gap > ShoreCare.LAG || !body.family().headcount().assess(kin.getUUID()).settled();
        if (behind && !waits) {
            body.speak(SpeechAddress.kin(SpeechAddress.Kin.CHILD));
            GameplayLog.limited(body, "kin", "waits_for_young", 200, "parent waits for its young parent={} child={} distance={}", body.getId(), kin.getUUID(), round(gap));
            waitsSince = now;
        }
        waits = behind;
        if (!behind) return false;
        fetching = now - waitsSince > COMES_ON;
        SurfaceApproach.halt(body);
        SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), kin.position()));
        body.getLookControl().setLookAt(kin, 30, 30);
        return true;
    }

    /** Back to a young that does not come on. */
    private void goBackFor() {
        var carry = body.family().carry();
        if (carry.lifting() || carry.pickupWanted(kin)) {
            stays = carry.tickPickup(kin, fetch) == ParentCarry.Step.FAILED || carry.carrying();
        } else {
            var walk = walkBeside(kin, (kin.getBbWidth() + body.getBbWidth()) / 2 + .2, 1);
            if (walk == SurfaceApproach.Result.MOVING || walk == SurfaceApproach.Result.WAITING) return;
            stays = wentBack;
            wentBack = true;
            fetching = waits = false;
        }
        if (stays) GameplayLog.event(body, "kin", "stays with its young parent={} child={} carried={}", body.getId(), kin.getUUID(), carry.carrying());
    }

    /** Its young does not come on, and this parent has gone back for it: it may be carried home, though it counts as company. */
    boolean fetches(YukkuriEntity child) { return fetching && child == kin; }

    private int homeTicks() { return actor == null ? REUNITED_TICKS : HOME_TICKS; }

    /** The young follows its parent's own way there and walks up against it once the parent is home. */
    private boolean besideLeader(long now) {
        var parent = kin;
        double touch = (parent.getBbWidth() + body.getBbWidth()) / 2;
        if (parent.kinWitness().settled && body.position().subtract(parent.position()).horizontalDistance() < touch + .3) return true;
        if (now - homeFrom >= homeTicks() + 40) return true;
        if (!parent.kinWitness().settled) {
            // Straight after it: a place at the side of a body that walks is another one at every look.
            if (body.distanceTo(parent) > touch + .3) SurfaceApproach.walkResult(body, parent.position(), null, body.family().followPace(parent));
            else SurfaceApproach.halt(body);
            return false;
        }
        return walkBeside(parent, touch + .05, body.family().followPace(parent)) == SurfaceApproach.Result.BLOCKED && parent.kinWitness().settled;
    }

    private SurfaceApproach.Result walkBeside(LivingEntity other, double distance, double speed) {
        long now = body.level().getGameTime();
        if (aim == null || now >= aimAt) { aim = SurfaceApproach.beside(body, other, distance, 1.0); aimAt = now + 10; }
        return aim == null ? SurfaceApproach.Result.BLOCKED : SurfaceApproach.walkResult(body, aim, other, speed);
    }

    private void end() {
        if (phase == Phase.PLEAD)
            GameplayLog.event(body, "kin", "plea ended parent={} child={} stage={} gripped={}", body.getId(), kin.getUUID(), stage,
                    kin.operations().pose() == OperationLife.Pose.GRIP);
        if (phase == Phase.HUDDLE && leader)
            GameplayLog.event(body, "kin", "huddle ended parent={} child={} settled={} course={}", body.getId(), kin.getUUID(), settled,
                    body.mind().feeling().describe());
        phase = null; kin = null; actor = null; reaction = null; shove = null; reunited = null;
        stage = shoves = 0; until = homeFrom = 0; settled = leader = waits = calledHome = fetching = wentBack = stays = false;
    }

    private void stopMoving() {
        body.motor().cancel(this, "kin_witness_ended");
        shove = null;
        aim = null;
        fetch.stop();
        SurfaceApproach.stopWalking(body);
    }

    // ---- faces and clips --------------------------------------------------------------------------------------------------------

    private static String face(Reaction r, int stage) {
        int i = Math.clamp(stage, 1, 3) - 1;
        return switch (r) {
            case NUZZLE_PLEA -> new String[]{"teary", "cry", "open_cry"}[i];
            case KOWTOW -> new String[]{"teary_frown", "cry", "horrified"}[i];
            case CHARGE -> new String[]{"angry", "angry_stare", "angry_stare"}[i];
            case CRY_PLEA -> new String[]{"horrified", "cry", "open_cry"}[i];
        };
    }

    private static YukkuriAction clip(Reaction r, int stage) {
        return switch (r) {
            case NUZZLE_PLEA -> stage < 3 ? YukkuriAction.NUZZLE : YukkuriAction.BEG;
            case KOWTOW -> stage < 3 ? YukkuriAction.BOW : YukkuriAction.COWER;
            case CHARGE -> YukkuriAction.BRACE;
            case CRY_PLEA -> stage < 3 ? YukkuriAction.BEG : YukkuriAction.COWER;
        };
    }

    /** The reaction's own words; the first beat has the plain plea, each further stage the heavier one (every id spelled out for the cue check). */
    private static String line(Reaction r, int stage) {
        boolean more = stage > 1;
        return switch (r) {
            case NUZZLE_PLEA -> more ? "kin_plea_nuzzle_more" : "kin_plea_nuzzle";
            case KOWTOW -> more ? "kin_plea_kowtow_more" : "kin_plea_kowtow";
            case CHARGE -> more ? "kin_charge_more" : "kin_charge";
            case CRY_PLEA -> more ? "kin_plea_cry_more" : "kin_plea_cry";
        };
    }

    private static String id(Reaction r) { return r.name().toLowerCase(Locale.ROOT); }
    private static String name(Enum<?> kind) { return kind == null ? "none" : kind.name().toLowerCase(Locale.ROOT); }
    private static double round(double v) { return Math.round(v * 100) / 100.0; }
}
