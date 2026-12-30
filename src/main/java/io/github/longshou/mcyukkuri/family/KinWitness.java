package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.dialogue.SpeechAddress;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.headwear.Recognition;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.interaction.OperationLife;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.RamPerson;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.ThreatEvidence.Fix;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.status.PunishmentReaction;
import io.github.longshou.mcyukkuri.status.Reactions;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import static io.github.longshou.mcyukkuri.social.SocialDisposition.ramp;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * A body that sees (or hears) something done to its kin by a person. Two entries: {@link #struck} for a blow, answered by a mate, a parent
 * and a grown or half-grown child alike by the one weighing of {@link KinStand} (shove, step between, puff, plead, or run off and come
 * back for the hurt one once the person is out of its way), and {@link #seen} for what a hand does to one it holds (F 6.2.4
 * 亲油面前用力抓孩子), read by the parents, mate and siblings that perceive it ({@link Senses#perceivedHarm}). While the hand goes on
 * holding, each moves on from its first answer by its own {@link HeldCourse}.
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
    public enum Act { LIFT, GRIP, SCOLD, FLICK, TAKE_ACCESSORY, STROKE, RELEASE }
    private enum Reaction { NUZZLE_PLEA, KOWTOW, CHARGE, CRY_PLEA, SHIELD, PUFF, FOLLOW, DARE_NOT, CREEP, WEEP }
    /** {@code AWAY}: it ran off and has the one it left on its mind: it watches from where it is, and goes back when it dares. */
    private enum Phase { PLEAD, REUNION, HUDDLE, AWAY }

    /** Parents are looked for this far round the young; whether they perceive it is the senses' answer. */
    private static final double RANGE = 12;
    /** Distance within which unheld young or eggs are right beside this parent (or tended by another grown kin there). */
    private static final double ALONE_RANGE = 6;
    /** How often a watcher of a held one weighs it again, and how much longer a spent one rests between its sobs. */
    private static final int WEIGH_EVERY = 20, SPENT_GAP = 40;
    /** Kin this near (blocks) are asked whether they perceived a blow; their senses decide. */
    private static final double SCAN = 24;
    /** How long a plea stays fresh without its body having looked at the hand again; while the hand holds the young it goes on. */
    private static final int PLEA_TICKS = 400;
    /** Time for the let-go young to land out of the hand before the parent gives up the lick and only takes it home. */
    private static final int REUNION_TICKS = 200;
    /** The walk home; past it they huddle where they are. */
    private static final int HOME_TICKS = 400;
    /** The walk home with a young found again, at its pace: time for the farthest a parent goes to look for it. */
    private static final int REUNITED_TICKS = 1200;
    /** How long a parent on the way home waits for a young that has fallen behind before it goes back to it. */
    private static final int COMES_ON = 100;
    /** The huddle lasts while the parent's fright is at its peak, within 10 to 20 seconds (matching the player-patience trembling span). */
    private static final int HUDDLE_MIN = 200, HUDDLE_MAX = 400;
    /** A plea beat repeats after its clip and a short breath; the huddle trembles every three seconds. */
    private static final int BEAT_GAP = 16, TREMBLE_EVERY = 60;
    /** Words in the huddle are occasional: each of the pair speaks again ten to twenty-five seconds after the last (its own hash picks the spot),
     *  so a 30–60 s huddle holds a few lines from each, not a running exchange. */
    private static final int HUDDLE_WORDS_MIN = 200, HUDDLE_WORDS_SPREAD = 300;
    /** Kowtowing and begging in fright keep this far from the person; the clinging plea and the charge come to its feet. */
    private static final double KOWTOW_DISTANCE = 2.4, CRY_DISTANCE = 3.0, FOLLOW_DISTANCE = 2.8, DARE_NOT_DISTANCE = 4.6;
    /** After a blow it stands between them this long, and no longer once the person has moved off this far (blocks) or out of its sight. */
    private static final int STAND_TICKS = 300;
    private static final double MOVED_OFF = 7;
    /** The one it left stays on its mind this long; it takes this long to dare the most. */
    private static final int AWAY_TICKS = 6000, PATIENCE = 3600;
    /** Going back it stops and looks about: this long of every so many ticks. */
    private static final int GO = 70, PEEK = 24;
    /** Only the boldest wild parent shoves a second time (user ruling Q9: a shove, no damage, a bolder one repeats once). */
    private static final int SECOND_SHOVE_BOLDNESS = 80;

    private final YukkuriEntity body;
    private Phase phase;
    private YukkuriEntity kin;
    private LivingEntity actor;
    private Reaction reaction;
    private int stage, shoves;
    /** How the hold on {@code courseKin} wears on it, what it does about it, and when it last weighed it. Kept past the hold: it calms slowly. */
    private final HeldCourse course = new HeldCourse();
    private HeldCourse.Step doing;
    private final EnumSet<HeldCourse.Step> said = EnumSet.noneOf(HeldCourse.Step.class);
    private UUID courseKin;
    private long courseAt;
    /** When the step began; when the walk home began (0: still waiting for the lick to end); when the huddle ends (0: not settled). */
    private long since, homeFrom, nextBeat, until, nextWords;
    /** When the pleading body last had its young in that hand before it. */
    private long heldAt;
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
    /** This answer is to a blow, or a lift alarm (not a hard grip); whether a tense pet parent is quietly watching its owner's gentle lift until worry climbs; whether this watcher is staying for others (home young/eggs, crowd, distance); whether a seated body chose to stand up so it paddles ashore without waiting; whether the shield taunt has been spoken. */
    private boolean blow, liftAlarm, quietWatch, heldBack, stood, callingAtKept, shieldSpoken;
    private long answeredAt = Long.MIN_VALUE;
    private YukkuriEntity answeredFor;
    /** Where the one it left was when it last knew, what it is worth to it and what it dares. */
    private Vec3 keptAt;
    private double worth, nerve;
    /** Where a blow it only heard came from, held until it sees the attacker or the sound fades. */
    private Vec3 heardAt;
    private long heardUntil;
    /** A sleeping or dazed kin waits until its head clears before running KinStand. */
    private YukkuriEntity pendingVictim;
    private LivingEntity pendingActor;
    private Vec3 returnTo;
    private long returnAt, blowAt = Long.MIN_VALUE;
    private int returnFails;
    private final GoTo.Travel back = new GoTo.Travel();

    public KinWitness(YukkuriEntity body) {
        super(body);
        this.body = body;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    // ---- the shared entry -------------------------------------------------------------------------------------------------------

    /** {@code actor} struck {@code victim}: each of its kin near it that perceives the blow or its cry makes up its own mind. */
    public static void struck(YukkuriEntity victim, LivingEntity actor) {
        if (victim.level().isClientSide || !victim.isAlive() || victim.body().dying()) return;
        for (var kin : victim.level().getEntitiesOfClass(YukkuriEntity.class, victim.getBoundingBox().inflate(SCAN),
                k -> k != victim && k != actor && (k.family().adult() || k.family().subadult()) && Bonds.careOrMate(k, victim))) {
            // The shop's stock, slaves, broken minds, penance-paying parents, plant-stock parents and active diversions keep their own answer.
            if (kin.status().identity() == Identity.STOCK || kin.settlement().society().slave() || kin.inert()
                    || kin.operations().active() || kin.mind().nonYukkuri()
                    || kin.pet().conscience().payingTo(actor) && io.github.longshou.mcyukkuri.social.ProtectivePuff.parentOf(victim, kin)
                    || kin.grief().protecting() || kin.grief().drew(actor.getUUID())
                    || PunishmentReaction.decidesAsPlantParent(kin, victim, actor)
                    || !kin.life().canRecognize(victim) || !Senses.perceivedHarm(kin, victim, actor)
                    && (kin.grieving() || Senses.perceives(kin, victim.getEyePosition(), null, Cue.THREAT_ALARM) == null)) continue;
            if (kin.life().isSleeping() && !kin.life().wakeForAlarm(actor, "kin_alarm")) continue;
            if (kin.life().dazed()) { kin.kinWitness().defer(victim, actor); continue; }
            kin.kinWitness().answer(victim, actor);
        }
    }

    private void defer(YukkuriEntity victim, LivingEntity person) {
        long now = body.level().getGameTime();
        pendingVictim = victim;
        pendingActor = person;
        answeredAt = now;
        answeredFor = victim;
    }

    /** Finishes a kin-witness decision once a sleeping kin's waking daze clears, and tracks a tense pet parent's quiet watch over its owner's gentle lift. */
    public void tickPending() {
        if (quietWatch) {
            if (!wanted()) { end(); return; }
            if (!mobile()) return;
            long now = body.level().getGameTime();
            heldAt = now;
            weigh(now);
            return;
        }
        if (pendingVictim == null || body.life().dazed()) return;
        var v = pendingVictim;
        var a = pendingActor;
        pendingVictim = null;
        pendingActor = null;
        if (!body.isAlive() || body.body().dying() || !v.isAlive() || v.body().dying()
                || v.level() != body.level() || !a.isAlive() || a.level() != body.level()) return;
        if (body.life().isSleeping() || body.inert() || body.operations().active() || body.mind().nonYukkuri()
                || body.grief().protecting() || body.grief().drew(a.getUUID())) return;
        answer(v, a);
    }

    /** What {@link KinStand} weighs, read from the two bodies and what this one knows of the attacker. */
    private KinStand.Inputs weighs(YukkuriEntity victim, LivingEntity attacker) {
        var p = body.life().personality();
        boolean owned = body.pet().ownedBy(attacker.getUUID());
        double fear = owned ? SocialDisposition.ownerDread(body, attacker.getUUID()) : p.fear(attacker.getUUID()) / 100.0;
        double tie = owned ? SocialDisposition.ownerTie(body) : 0;
        double hurt = Math.max(victim.body().weak() ? .7 : 0, 1 - victim.body().healthRatio());
        return new KinStand.Inputs(p.boldness() / 100.0, p.selfControl() / 100.0, Bonds.closeness(body, victim.getUUID(), victim.family().partner()),
                victim.family().pregnant() || victim.family().laboring(), hurt, body.family().adult() ? 1 : .6,
                body.body().healthRatio(), fear, body.mind().unease() / 100.0, tie, 2 * body.getRandom().nextDouble() - 1);
    }

    private void answer(YukkuriEntity victim, LivingEntity person) {
        long now = body.level().getGameTime();
        pendingVictim = null;
        pendingActor = null;
        // A plea for a young in that very hand goes on; the hand's own acts raise it.
        if (phase == Phase.PLEAD && !blow && !liftAlarm && kin == victim) return;
        var in = weighs(victim, person);
        var choice = KinStand.decide(in);
        boolean mobile = mobile(), again = blow && kin == victim && actor == person
                && (phase == Phase.PLEAD || now - blowAt < 2L * STAND_TICKS);
        boolean saw = Senses.sawHarm(body, victim, person);
        boolean human = PunishmentReaction.isHuman(person);
        boolean owned = body.pet().ownedBy(person.getUUID());
        blowAt = now;
        worth = in.worth();
        nerve = in.nerve();
        GameplayLog.event(body, "kin", "stands kin={} victim={} choice={} worth={} nerve={} closeness={} expecting={} fear={} again={} mobile={} saw={} by={}", body.getId(),
                victim.getUUID(), choice, round(worth), round(nerve), round(in.closeness()), in.expecting(), round(in.fear()), again, mobile, saw, person.getUUID());
        if (phase != null) end();
        kin = victim; actor = person; blow = true;
        since = now;
        keptAt = victim.position();
        answeredAt = now;
        answeredFor = victim;
        if (saw) {
            heardAt = null;
            heardUntil = 0;
            if (human && !owned) body.person().harmed(person, victim);
            else if (!human) body.status().reactions().threat().rememberFix(Fix.of(person, now, person instanceof HumanNpc, isPredator(person)));
        } else {
            heardAt = victim.position();
            heardUntil = now + ThreatReaction.HEARD;
        }
        if (!choice.stands()) {
            phase = Phase.AWAY;
            if (saw && !human && mobile) body.fleeFrom(person);
            else body.mind().feeling().fledFrom(person);
            body.drive().urgent();
            return;
        }
        boolean defies = choice.defies() && body.mind().feeling().fightBack(person.getUUID(), EmotionCourse.FIRM_FRIGHT);
        reaction = !defies ? Reaction.CRY_PLEA : switch (choice) {
            case RAM -> Reaction.CHARGE;
            case SHIELD -> Reaction.SHIELD;
            case PUFF -> Reaction.PUFF;
            default -> Reaction.CRY_PLEA;
        };
        stage = again ? 2 : 1;
        if (again) body.clearSpeechMatter("protect:" + person.getUUID());
        shieldSpoken = false;
        // What it feels goes with what it does.
        if (!defies && (choice == KinStand.Choice.PLEAD || choice.defies())) body.mind().feeling().fledFrom(person);
        body.getLookControl().setLookAt(person, 30, 30);
        body.interruptSpeech();
        if (!mobile) {
            body.forceReaction(clip(reaction, stage), face(reaction, stage), defies ? victim.family().adult() ? "kin_stand" : "protect_taunt" : "kin_beg", person);
            phase = Phase.AWAY; stood = defies && Reactions.freeInHat(body); return;
        }
        // A mobile shield runs to the spot between kin and attacker first, then stands and puffs (never puffs mid-travel).
        var stand = reaction == Reaction.SHIELD ? KinProtection.shieldStand(body, victim, person.position()) : null;
        if (reaction == Reaction.SHIELD && stand != null && !SurfaceApproach.arrived(body, stand)) {
            aim = stand;
            aimAt = now + 10;
            nextBeat = now;
        } else {
            aim = null;
            shieldSpoken = true;
            nextBeat = now + clip(reaction, stage).durationTicks();
            body.forceReaction(clip(reaction, stage), face(reaction, stage), defies ? victim.family().adult() ? "kin_stand" : "protect_taunt" : "kin_beg", person);
        }
        phase = Phase.PLEAD;
        body.drive().urgent();
    }

    /** Whether this body has its own answer to what {@code actor} does to {@code victim}: no flinch, no flight and no warning over it. */
    public boolean answers(YukkuriEntity victim, LivingEntity actor) {
        return pleadingFor(victim, actor) || answeredFor == victim && answeredAt == body.level().getGameTime();
    }

    /** The attacker this body is defying right now (charge, shield or puff, ashore or from a seat); null when pleading, fleeing or idle. */
    public UUID fightingOpponent() {
        boolean defiant = active() && blow && actor != null && actor.isAlive()
                && (reaction == Reaction.CHARGE || reaction == Reaction.SHIELD || reaction == Reaction.PUFF);
        if (!defiant) return null;
        return phase == Phase.PLEAD || phase == Phase.AWAY && !stoodLongEnough(body.level().getGameTime())
                ? actor.getUUID() : null;
    }

    /** It is taken up with its kin (and able to act on it); one that only has the one it left on its mind, or is only watching quietly, is not. */
    public boolean engaged() { return phase != Phase.AWAY && !quietWatch && active() && mobile(); }

    /** Whether it wants to go back to the hurt kin (even before it dares to set out). */
    public boolean seekingKin() { return phase == Phase.AWAY && wanted(); }
    /** Where it wants to go back to for the one it left, once it dares, and how much; null while it stays away. */
    public Vec3 goesBackTo() { return phase == Phase.AWAY && wanted() && dares() ? keptAt : null; }
    /** The hurt kin it wants to go back to, once it dares; null while staying away. */
    public YukkuriEntity awayKin() { return phase == Phase.AWAY && wanted() && dares() ? kin : null; }
    public double returnWant() { return KinStand.returnWant(worth, true); }

    /** What it shows between its reactions: calling where it last saw kin, or hidden from a danger it still has in mind. */
    public String activity() {
        if (callingAtKept) {
            var call = body.family().callActivity();
            return call != null ? call : Behaviors.CALL_LISTEN;
        }
        return phase == Phase.AWAY && !back.active() && !body.isPassenger()
                && (dangerFix() != null || heardAt != null && body.level().getGameTime() < heardUntil) ? Behaviors.THREAT_HIDE : null;
    }

    private static boolean isPredator(LivingEntity e) { return e instanceof YukkuriEntity y && y.profile().dangerToYukkuri(); }

    /** The attacker as this body knows it now: PersonAwareness for non-owner humans, ThreatReaction for predators/peers, sight for own owner. */
    private Fix dangerFix() {
        var p = body.person().fix();
        if (p != null && (actor == null || p.id().equals(actor.getUUID()))) return p;
        var t = body.status().reactions().threat().remembered();
        if (t != null && (actor == null || t.id().equals(actor.getUUID()))) return t;
        if (actor != null && actor.isAlive() && body.pet().ownedBy(actor.getUUID()) && Senses.sees(body, actor))
            return Fix.of(actor, body.level().getGameTime(), actor instanceof HumanNpc, false);
        return null;
    }

    /** Something {@code actor} did to {@code young} (or a grip it let go): each of its parents, its mate and its siblings near it that perceives it answers. */
    public static void seen(YukkuriEntity young, LivingEntity actor, Act act) {
        if (young.level().isClientSide) return;
        var watchers = young.level().getEntitiesOfClass(YukkuriEntity.class, young.getBoundingBox().inflate(RANGE),
                p -> p != young && p != actor && watches(p, young));
        // Parents speak first in the chorus, then mate, then siblings.
        watchers.sort(Comparator.comparingInt(p -> watchRank(p, young)));
        for (var parent : watchers) {
            var witness = parent.kinWitness();
            if (act == Act.STROKE) {
                if (witness.pleadingFor(young, actor) && Senses.sees(parent, young)) witness.soothed(actor);
                continue;
            }
            if (witness.pleadingFor(young, actor)) {
                // Pleading, it is watching that hand: the release, and each further thing done to its young there.
                // A kowtowing parent may not see the hand open, but the young sobs as it drops.
                if (act == Act.RELEASE) {
                    boolean sobbed = young.level().getGameTime() < young.speechEnd()
                            && ("kin_released_sob".equals(young.spokenEvent()) || "owner_grip_release".equals(young.spokenEvent()));
                    String via = Senses.sees(parent, young) ? "saw"
                            : sobbed && Senses.perceives(parent, young.getEyePosition(), null, Cue.RELEASED_CRY) != null ? "heard" : null;
                    if (via != null) witness.released(via);
                }
                // The hand that only held its young now squeezes it: that is another matter than the lift.
                else if (act == Act.GRIP && witness.liftAlarm) witness.gripped(young, actor);
                else if (act != Act.LIFT && act != Act.GRIP) witness.escalate(young, actor, act);
                continue;
            }
            // Anyone else learns of a release by meeting the young later. A young it cannot tell for its own (hatless, to a parent that
            // cannot see past the hat and did not see it come off) is no young of its; a plant-stock parent answers through KinProtection, one paying penance to this
            // person through the penance itself.
            if (parent.life().isSleeping()) {
                if (act == Act.GRIP && young.operations().cryingOut()
                        && parent.life().feelDisturbance(actor, 1.25, 8.0, io.github.longshou.mcyukkuri.life.SleepWakeMath.WakeCause.ALARM))
                    witness.gripped(young, actor);
                continue;
            }
            if (act == Act.RELEASE || !parent.life().canRecognize(young) || PunishmentReaction.decidesAsPlantParent(parent, young, actor)
                    || parent.pet().conscience().payingTo(actor) || !perceives(parent, young, actor, act)) continue;
            if ((act == Act.LIFT || !Bonds.parentOf(parent, young)) && (parent.status().identity() == Identity.STOCK || parent.settlement().society().slave()
                    || parent.inert() || parent.operations().active() || parent.mind().nonYukkuri())) continue;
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

    /** Only a grown or half-grown body throws itself at a person. */
    private boolean grown() { return body.family().adult() || body.family().subadult(); }

    /** The one definition of who watches a held one: a parent, a mate or a sibling (never a driven-out or severed tie, nor a child of a held parent). */
    public static boolean watches(YukkuriEntity p, YukkuriEntity held) {
        return HeldCourse.watches(Bonds.parentOf(p, held), Bonds.eitherMate(p, held), Bonds.sibling(p, held));
    }

    private static int watchRank(YukkuriEntity p, YukkuriEntity held) {
        return HeldCourse.watchRank(Bonds.parentOf(p, held), Bonds.eitherMate(p, held));
    }

    /** A silent lift needs sight; a grip hears only a cry really made right now; scold, flick and accessory loss accept their own real sounds. */
    private static boolean perceives(YukkuriEntity parent, YukkuriEntity young, LivingEntity actor, Act act) {
        boolean saw = Senses.sawHarm(parent, young, actor);
        boolean cryingNow = act == Act.GRIP && young.operations().cryingOut();
        boolean heardCry = cryingNow && Senses.perceives(parent, young.getEyePosition(), null, Cue.HELD_CRY) != null;
        boolean heardSound = switch (act) {
            case TAKE_ACCESSORY -> young.level().getGameTime() < young.speechEnd()
                    && Senses.perceives(parent, young.getEyePosition(), null, Cue.ACCESSORY_CRY) != null;
            case SCOLD, FLICK -> Senses.perceives(parent, young.getEyePosition(), null, Cue.BLOW) != null;
            default -> false;
        };
        return HeldCourse.perceivesHeld(saw, act == Act.LIFT, act == Act.GRIP, cryingNow, heardCry, heardSound);
    }

    /** True while actively holding a defensive stand (puff, shield or charge) for kin; sulking must not cut in. */
    public boolean holdingStand() {
        return active() && phase == Phase.PLEAD && (reaction == Reaction.SHIELD || reaction == Reaction.PUFF || reaction == Reaction.CHARGE);
    }

    /** This parent's plea for {@code young} owns its answer to what {@code actor} does to it (no separate witness flinch or flight). */
    public boolean pleadingFor(YukkuriEntity young, LivingEntity actor) {
        // The grip itself may just have ended (the release being witnessed), so only the plea's own clock marks it stale.
        return phase == Phase.PLEAD && kin == young && this.actor == actor && body.level().getGameTime() - Math.max(since, heldAt) < PLEA_TICKS;
    }

    private void lifted(YukkuriEntity young, LivingEntity person) {
        var p = body.life().personality();
        boolean owned = body.pet().ownedBy(person.getUUID());
        double dread = SocialDisposition.ownerDread(body, person.getUUID());
        var answer = SocialDisposition.disposition(body, person);
        String tone = SocialDisposition.tone(body, person);
        var in = weighs(young, person);
        // Carried gently by an owner it trusts, the young is safe: a parent fond of its owner and not afraid of it smiles.
        if (owned) {
            boolean calm = SocialDisposition.ramp(p.attachment(), 40, 85) * (1 - dread) > .45;
            body.getLookControl().setLookAt(young, 30, 30);
            var facts = Facts.of(calm ? "kin_lift_calm" : "kin_lift_tense").to(person)
                    .reason("young_lifted").phase(calm ? "held" : "wary").tone(tone);
            if (calm) Performances.play(body, "joy.kin_lift_calm", facts);
            else Performances.play(body, "task.child_lift_tense", facts);
            GameplayLog.event(body, "kin", "witness parent={} child={} act=lift reaction={} owned=true attachment={} dread={} tone={} by={}",
                    body.getId(), young.getUUID(), calm ? "calm_smile" : "tense_watch", p.attachment(), round(dread), tone, person.getUUID());
            // A loving owner's hand is no drama; one that is not sure of the owner gives the agreed tense look, and worry climbs only if the hold lasts.
            if (!calm && mobile()) watchQuietly(young, person);
            return;
        }
        // Non-owner lifts react by closeness to the young, trust in the holder, attitude and courage; trusted holders are only watched.
        double closeness = in.closeness(), nerve = in.nerve();
        boolean trustsHolder = p.relation(person.getUUID()).closeness() >= BondLevels.TRUST_AT_20;
        Reaction chosen;
        String label;
        if (closeness < .20) {
            chosen = Reaction.DARE_NOT; label = "dare_not";
        } else if (trustsHolder) {
            chosen = answer.guard() < .45 ? Reaction.FOLLOW : Reaction.DARE_NOT; label = chosen == Reaction.FOLLOW ? "follow" : "dare_not";
        } else if (nerve >= .65 && closeness >= .50 && answer.guard() < .80) {
            chosen = Reaction.CHARGE; label = "attack";
        } else if (nerve >= .42 && closeness >= .40) {
            chosen = Reaction.PUFF; label = "protest";
        } else if (answer.guard() >= .72 || nerve < .20) {
            chosen = Reaction.DARE_NOT; label = "dare_not";
        } else if (closeness >= .65 && p.boldness() < 45) {
            chosen = Reaction.CRY_PLEA; label = "plead";
        } else {
            chosen = Reaction.FOLLOW; label = "follow";
        }
        boolean holds = !Bonds.parentOf(body, young) && HeldCourse.holdsBack(nature(in, person), pull(young, person));
        if (holds) {
            chosen = Reaction.DARE_NOT; label = "dare_not";
        }
        boolean mobile = mobile();
        GameplayLog.event(body, "kin", "witness parent={} child={} act=lift reaction={} owned=false closeness={} guard={} nerve={} tone={} mobile={} by={}",
                body.getId(), young.getUUID(), label, round(closeness), round(answer.guard()), round(nerve), tone, mobile, person.getUUID());
        body.getLookControl().setLookAt(young, 30, 30);
        if (chosen == Reaction.DARE_NOT) {
            Performances.play(body, "task.child_lift_tense", Facts.of(Bonds.parentOf(body, young) ? "kin_lift_dare_not" : "kin_held_fear").to(person)
                    .reason("young_lifted").phase("wary").tone(tone));
        } else {
            body.forceReaction(clip(chosen, 1), face(chosen, 1), Bonds.parentOf(body, young) ? liftLine(chosen) : words(chosen, 1, young), person, tone);
        }
        if (!mobile) {
            // One that never began to watch holds no block for later lifts.
            body.clearSpeechMatter("human:" + person.getUUID() + ":young_lifted");
            return;
        }
        watch(chosen, young, person, holds);
    }

    /** Takes up watching the hand that lifted {@code young}, beginning with {@code first}. */
    private void watch(Reaction first, YukkuriEntity young, LivingEntity person, boolean holdsBack) {
        stopMoving();
        phase = Phase.PLEAD; kin = young; actor = person; reaction = first; stage = 1; shoves = 0; blow = false; liftAlarm = true; quietWatch = false; heldBack = holdsBack;
        since = body.level().getGameTime(); nextBeat = since + clip(first, 1).durationTicks();
        wears(first);
        body.drive().urgent();
    }

    /** Keeps the owner's tense gentle lift at the single tense look until worry actually climbs past watching. */
    private void watchQuietly(YukkuriEntity young, LivingEntity person) {
        long now = body.level().getGameTime();
        phase = Phase.PLEAD; kin = young; actor = person; reaction = Reaction.DARE_NOT; stage = 1; shoves = 0; blow = false; liftAlarm = true; quietWatch = true; heldBack = false;
        since = heldAt = now; nextBeat = now + clip(Reaction.DARE_NOT, 1).durationTicks();
        double strength = .4 + .6 * body.life().energy() / 100 * body.body().healthRatio();
        double worry = 0;
        if (young.getUUID().equals(courseKin)) {
            course.rest(now - courseAt);
            worry = course.worry();
            strength = Math.min(strength, course.strength());
        }
        course.seed(worry, strength);
        courseKin = young.getUUID();
        courseAt = now;
        doing = HeldCourse.Step.WATCH;
        said.clear();
        said.add(doing);
    }

    private HeldCourse.Nature nature(KinStand.Inputs in, LivingEntity person) {
        var p = body.life().personality();
        double temper = Math.clamp(SocialDisposition.disposition(body, person).insolence() + .5 * (1 - p.selfControl() / 100.0), 0, 1);
        return new HeldCourse.Nature(in.nerve(), in.closeness(), temper, in.fear(), p.selfControl() / 100.0);
    }

    /** Home pull for this watcher: own unheld young or eggs truly left alone away from here, family already pursuing {@code person}, and distance from home. */
    private HeldCourse.Pull pull(YukkuriEntity held, LivingEntity person) {
        var home = body.life().homeStand();
        double fromHome = home == null ? 0 : ramp(Math.sqrt(home.distToCenterSqr(body.position())), 4, 24);
        return new HeldCourse.Pull(homeNeed(held, person), pursuingCount(body, held, person), fromHome);
    }

    /** Family members already going after {@code person} for {@code held} (not merely watching from where they are). */
    private static int pursuingCount(YukkuriEntity self, YukkuriEntity held, LivingEntity person) {
        int count = 0;
        for (var other : held.level().getEntitiesOfClass(YukkuriEntity.class, held.getBoundingBox().inflate(SCAN),
                k -> k != self && k != held && k.isAlive() && watches(k, held))) {
            var w = other.kinWitness();
            if (w.pleadingFor(held, person) && w.doing != null && w.doing != HeldCourse.Step.WATCH) count++;
        }
        return count;
    }

    /** Whether no other adult parent or grown kin is staying at {@code spot} with the dependent young or eggs (not chasing {@code person}). */
    private static boolean leftAloneAt(YukkuriEntity self, YukkuriEntity held, YukkuriEntity dependent, LivingEntity person, Vec3 spot, ServerLevel level) {
        for (var other : level.getEntitiesOfClass(YukkuriEntity.class, new AABB(spot, spot).inflate(ALONE_RANGE),
                k -> k != self && k != held && k != dependent && k.isAlive() && !inHand(k) && k.family().adult()
                        && (dependent != null && (Bonds.parentOf(k, dependent) || Bonds.careOrMate(k, dependent))
                            || Bonds.careOrMate(k, self) || Bonds.careOrMate(k, held)))) {
            var w = other.kinWitness();
            if (!w.pleadingFor(held, person) || w.heldBack) return false;
        }
        return true;
    }

    /** How strongly own unheld young or eggs that would truly be alone away from here pull this body home, 0-1. */
    private double homeNeed(YukkuriEntity held, LivingEntity person) {
        if (!(body.level() instanceof ServerLevel level)) return 0;
        var data = FamilyData.get(level);
        double need = 0;
        for (var eggPos : data.activeEggPositions(level, body.getUUID())) {
            boolean leftBehind = body.blockPosition().distSqr(eggPos) > ALONE_RANGE * ALONE_RANGE;
            if (leftBehind) need = Math.max(need, HeldCourse.eggNeed(true, leftAloneAt(body, held, null, person, Vec3.atCenterOf(eggPos), level)));
        }
        var home = body.life().homeStand();
        for (var id : data.children(body.getUUID())) {
            if (id.equals(held.getUUID())) continue;
            if (!(level.getEntity(id) instanceof YukkuriEntity child) || !child.isAlive()
                    || !Bonds.parentOf(body, child) || inHand(child) || child.family().adult()) continue;
            boolean leftBehind = child.distanceToSqr(body) > ALONE_RANGE * ALONE_RANGE;
            if (!leftBehind) continue;
            boolean knownAway = home != null && home.equals(child.life().homeStand()) || body.family().headcount().memory().entry(id) != null;
            if (!knownAway) continue;
            boolean alone = leftAloneAt(body, held, child, person, child.position(), level);
            var stage = child.family().stage();
            need = Math.max(need, HeldCourse.youngNeed(stage == FamilyLife.Stage.BABY, stage == FamilyLife.Stage.JUVENILE,
                    true, alone, child.life().nutrition(), child.body().weak(), child.mind().unease()));
        }
        return Math.clamp(need, 0, 1);
    }

    /** Its course starts where its first answer stands; a hand that took the same one a while ago finds it not yet calm. */
    private void wears(Reaction first) {
        long now = body.level().getGameTime();
        double worry = switch (first) {
            case DARE_NOT, CREEP -> .1;
            case FOLLOW -> .2;
            case CHARGE -> .65;
            default -> .45;
        };
        double strength = .4 + .6 * body.life().energy() / 100 * body.body().healthRatio();
        if (kin.getUUID().equals(courseKin)) {
            course.rest(now - courseAt);
            worry = Math.max(worry, course.worry());
            strength = Math.min(strength, course.strength());
        }
        course.seed(worry, strength);
        courseKin = kin.getUUID();
        courseAt = now;
        doing = switch (first) {
            case DARE_NOT -> HeldCourse.Step.WATCH;
            case CREEP -> HeldCourse.Step.CREEP;
            case FOLLOW -> HeldCourse.Step.FOLLOW;
            case PUFF -> HeldCourse.Step.SCOLD;
            case CHARGE -> HeldCourse.Step.RAM;
            case WEEP -> HeldCourse.Step.WEEP;
            default -> HeldCourse.Step.PLEAD;
        };
        said.clear();
        said.add(doing);
    }

    /** What the hold does to it since it last looked, and the next thing it does about it: only from what it sees or hears, and not mid-shove. */
    private void weigh(long now) {
        if (now - courseAt < WEIGH_EVERY) return;
        int ticks = (int) Math.min(now - courseAt, 2 * WEIGH_EVERY);
        courseAt = now;
        boolean crying = kin.operations().cryingOut();
        if (!Senses.sees(body, kin) && !(crying && Senses.perceives(body, kin.getEyePosition(), null, Cue.HELD_CRY) != null)) return;
        var in = weighs(kin, actor);
        var p = body.life().personality();
        var nature = nature(in, actor);
        var pull = pull(kin, actor);
        var home = body.life().homeStand();
        double far = home == null ? 0 : ramp(Math.sqrt(home.distToCenterSqr(kin.position())), 8, 40);
        course.advance(ticks, nature, new HeldCourse.Sight(kin.operations().pose() == OperationLife.Pose.GRIP, crying, far));
        course.spend(ticks, doing);
        if (shove != null) return;
        boolean owned = body.pet().ownedBy(actor.getUUID());
        // Its owner and a person it trusts are never turned on; only a grown or half-grown body rams.
        var ceiling = owned || p.relation(actor.getUUID()).closeness() >= BondLevels.TRUST_AT_20 ? HeldCourse.Step.PLEAD
                : grown() ? HeldCourse.Step.RAM : HeldCourse.Step.SCOLD;
        var next = course.choose(doing, nature, ceiling, pull);
        if (next == doing) {
            if (doing == HeldCourse.Step.WATCH && !quietWatch) heldBack = HeldCourse.holdsBack(nature, pull);
            return;
        }
        boolean wasQuiet = quietWatch;
        quietWatch = false;
        heldBack = next == HeldCourse.Step.WATCH && HeldCourse.holdsBack(nature, pull);
        doing = next;
        reaction = switch (next) {
            case WATCH -> Reaction.DARE_NOT;
            case CREEP -> Reaction.CREEP;
            case FOLLOW -> Reaction.FOLLOW;
            case PLEAD -> !owned ? Reaction.CRY_PLEA
                    : ramp(p.attachment(), 40, 85) * (1 - .5 * in.fear()) > in.fear() ? Reaction.NUZZLE_PLEA : Reaction.KOWTOW;
            case SCOLD -> Reaction.PUFF;
            case RAM -> Reaction.CHARGE;
            case WEEP -> Reaction.WEEP;
        };
        aim = null;
        nextBeat = now + clip(reaction, stage).durationTicks();
        GameplayLog.event(body, "kin", "held step parent={} child={} step={} reaction={} worry={} strength={} by={}", body.getId(), kin.getUUID(),
                name(next), id(reaction), round(course.worry()), round(course.strength()), actor.getUUID());
        // One line for a step it has not taken yet in this hold; climbing back to one is silent.
        body.forceReaction(clip(reaction, stage), face(reaction, stage), said.add(next) ? words(reaction, stage, kin) : "", actor);
        if (wasQuiet) body.drive().urgent();
    }

    /** A stroke given where it can see: the more it trusts the hand the calmer it gets. */
    private void soothed(LivingEntity person) {
        double trust = body.pet().ownedBy(person.getUUID()) ? 1 - SocialDisposition.ownerDread(body, person.getUUID())
                : body.life().personality().relation(person.getUUID()).closeness() >= BondLevels.TRUST_AT_20 ? .6 : .1;
        course.soothe(trust);
    }

    private void gripped(YukkuriEntity young, LivingEntity person) {
        if (pleadingFor(young, person) && !liftAlarm) return;
        var p = body.life().personality();
        boolean owned = body.pet().ownedBy(person.getUUID());
        double dread = SocialDisposition.ownerDread(body, person.getUUID());
        var in = weighs(young, person);
        // Its own owner: the clinging one comes to the feet, one that dreads the owner more than it clings kowtows from a step away.
        // Anyone else: a bold one charges, the rest beg in fright.
        Reaction chosen = owned ? (ramp(p.attachment(), 40, 85) * (1 - .5 * dread) > dread ? Reaction.NUZZLE_PLEA : Reaction.KOWTOW)
                : grown() && KinStand.charges(in) ? Reaction.CHARGE : Reaction.CRY_PLEA;
        boolean mobile = mobile();
        GameplayLog.event(body, "kin", "witness parent={} child={} act=grip reaction={} stage=1 owned={} attachment={} boldness={} dread={} nerve={} mobile={} by={}",
                body.getId(), young.getUUID(), id(chosen), owned, p.attachment(), p.boldness(), round(dread), round(in.nerve()), mobile, person.getUUID());
        body.getLookControl().setLookAt(young, 30, 30);
        body.forceReaction(face(chosen, 1), words(chosen, 1, young), FaceRules.Tier.MEDIUM, person);
        if (!mobile) {
            if (Reactions.freeInHat(body)) {
                if (phase != null) end();
                phase = Phase.AWAY; kin = young; actor = person; blow = true;
                since = body.level().getGameTime(); keptAt = young.position();
                worth = in.worth(); nerve = in.nerve();
                stood = !owned && KinStand.charges(in);
            }
            return;
        }
        stopMoving();
        phase = Phase.PLEAD; kin = young; actor = person; reaction = chosen; stage = 1; shoves = 0; blow = false; liftAlarm = false; quietWatch = false; heldBack = false;
        since = body.level().getGameTime(); nextBeat = since;
        wears(chosen);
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
        course.alarm(.15);
        nextBeat = body.level().getGameTime();
        GameplayLog.event(body, "kin", "witness parent={} child={} act={} reaction={} stage={} by={}", body.getId(), young.getUUID(),
                act.name().toLowerCase(Locale.ROOT), id(reaction), stage, person.getUUID());
        body.forceReaction(face(reaction, stage), words(reaction, stage, young), FaceRules.Tier.MEDIUM, person);
    }

    private void released(String via) {
        stopMoving();
        courseAt = body.level().getGameTime();
        // Only a parent goes on to lick the young and lead it home; for a mate or a sibling the hand opening is the end of it.
        if (quietWatch) {
            GameplayLog.event(body, "kin", "lift ended parent={} child={} reaction={} via={} tone={} by={}",
                    body.getId(), kin.getUUID(), id(reaction), via, SocialDisposition.tone(body, actor), actor.getUUID());
            end();
            return;
        }
        if (liftAlarm || !Bonds.parentOf(body, kin)) {
            boolean parent = Bonds.parentOf(body, kin);
            boolean calm = HeldCourse.calmRelease(liftAlarm, course.worry(), doing);
            String tone = SocialDisposition.tone(body, actor);
            GameplayLog.event(body, "kin", "lift ended parent={} child={} reaction={} via={} tone={} by={}",
                    body.getId(), kin.getUUID(), id(reaction), via, tone, actor.getUUID());
            Performances.play(body, calm ? "joy.kin_lift_calm" : "task.child_lift_tense",
                    Facts.of(!parent ? (calm ? "kin_lift_peer_calm" : "kin_lift_peer_tense") : calm ? "kin_lift_calm" : "kin_lift_tense_down")
                            .to(actor).reason("put_down").phase("ended").tone(tone));
            end();
            return;
        }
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
        return (active() || huddlingParent() != null) && !quietWatch && mobile() && !body.woundComfort().active()
                && !(phase == Phase.AWAY && body.status().reactions().threat().responding());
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

    @Override public Commitment commitment() { return phase != null && phase != Phase.AWAY ? Commitment.SOFT : Commitment.NONE; }

    /** One standing response to a witnessed act on the young, whatever its step (plea, lick, huddle home): an urgent offer of this body's Drive. */
    @Override protected List<Desire> wants() {
        if (phase == Phase.AWAY && active()) {
            if (!dares()) return List.of();
            return List.of(Desire.offer("kin", "go_back", kin.getUUID(), KinStand.returnWant(worth, true), 0, Tier.ORDINARY,
                    () -> List.of(body.blockPosition(), BlockPos.containing(keptAt)), () -> "left=" + kin.getUUID() + " " + body.person().describe()));
        }
        var held = body.drive().held();
        if (held != null && held.executor() == this && !held.desire().intentId().equals("go_back")) return List.of(held.desire());
        var young = active() ? kin : huddlingParent();
        if (young == null) return List.of();
        return List.of(Desire.offer("kin", "witness", young.getUUID(), 95, body.distanceTo(young), Tier.URGENT,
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
        return phase == null || phase == Phase.AWAY && !dares() ? ExecutorGate.Step.DONE : ExecutorGate.Step.RUNNING;
    }
    @Override public void end(String reason) {
        stopMoving();
        // A step no longer wanted is forgotten when its executor lets go; an offer read never writes.
        if (phase != null && !wanted()) end();
    }

    private boolean wanted() {
        long now = body.level().getGameTime();
        // It does not know that the one it left has died: it finds out where it left it.
        if (phase == Phase.AWAY) return body.isAlive() && now - since < AWAY_TICKS && kin.level() == body.level()
                && body.mind().feeling().griefStageFor(kin.getUUID()) == EmotionCourse.Stage.NONE;
        if (!kin.isAlive() || kin.level() != body.level() || !body.isAlive()) return false;
        if (phase == Phase.PLEAD && blow) return now - since < 2 * STAND_TICKS;
        return switch (phase) {
            // Judged seen when it began; a parent kowtowing to the hand does not un-see the young held in it.
            // Carried off, it is followed for as long as it can still be seen.
            case PLEAD -> actor.isAlive() && inHand(kin)
                    && HeldCourse.keepsFollowing(body.distanceTo(kin), RANGE, SCAN, Senses.sees(body, kin), heldBack, quietWatch);
            // A lick begun is seen through to the huddle (its own session bounds it) whenever the body is free again.
            case REUNION -> now - since < REUNION_TICKS + HOME_TICKS || reunited != null;
            case HUDDLE -> (huddleEnd() != 0 ? now < huddleEnd() : homeFrom != 0 ? now - homeFrom < homeTicks() + 40 : now - since < PLEA_TICKS + homeTicks())
                    && (leader || kin.kinWitness().leadsHuddleFor(body));
            case AWAY -> true;
        };
    }

    /** When the huddle ends (0: the parent has not settled yet); the young ends with the parent's hold. */
    private long huddleEnd() { return leader ? until : kin.kinWitness().until; }

    private boolean mobile() {
        return Reactions.free(body) && Participation.snapshot(body).physicalBase(false, false, false)
                && !body.isLeashed() && !body.body().weak() && !body.life().hasUrgentNeed();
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
            case AWAY -> away();
        }
    }

    /** Whether the danger as this body knows it is far enough from the one it left: the more that one is worth and the longer it has waited, the less far. */
    private boolean dares() {
        if (stood) return true;
        long now = body.level().getGameTime();
        var fix = dangerFix();
        double patience = ramp(now - since, 0, PATIENCE);
        if (fix != null) return KinStand.effectiveDistance(fix.at().distanceTo(keptAt), fix.perceived(), fix.age(now))
                > KinStand.dares(worth, nerve, patience);
        return heardAt == null || now >= heardUntil || heardAt.distanceTo(keptAt) > KinStand.dares(worth, nerve, patience);
    }

    /** It ran off: it keeps hidden and watches, then goes back a stretch at a time, looking about, to where it left the hurt one. */
    private void away() {
        if (stood) {
            var fix = body.person().fix();
            boolean near = kin.isAlive() && body.distanceToSqr(kin) <= RANGE * RANGE
                    && fix != null && fix.at().distanceTo(kin.position()) <= MOVED_OFF;
            if (near && !body.pet().ownedBy(actor.getUUID())) {
                answer(kin, actor);
                return;
            }
            stood = false;
        }
        long now = body.level().getGameTime();
        boolean sees = kin.isAlive() && Senses.sees(body, kin);
        if (sees) keptAt = kin.position();
        if (!dares()) {
            stopCalling();
            if (back.active()) {
                GameplayLog.event(body, "kin", "turns back body={} kin={} {}", body.getId(), kin.getUUID(), body.person().describe());
                back.stop();
                SurfaceApproach.halt(body);
            }
            body.getLookControl().setLookAt(keptAt.x, keptAt.y + .5, keptAt.z);
            return;
        }
        double flat = body.position().subtract(keptAt).horizontalDistance(), touch = (body.getBbWidth() + kin.getBbWidth()) / 2 + .3;
        if (sees && flat < touch + .4) {
            stopCalling();
            GameplayLog.event(body, "kin", "came back body={} kin={} after={} health={}", body.getId(), kin.getUUID(), now - since, kin.getHealth());
            back.stop();
            phase = Phase.REUNION;
            reunited = null;
            since = nextBeat = now;
            SurfaceApproach.halt(body);
            return;
        }
        if (callingAtKept) {
            if (sees) {
                stopCalling();
                returnTo = null;
            } else {
                body.getLookControl().setLookAt(keptAt.x, keptAt.y + .5, keptAt.z);
                if (body.family().call().tickAbsence()) return;
                callingAtKept = false;
                GameplayLog.event(body, "kin", "found nobody where it left it body={} kin={} walk=CALLED after={}", body.getId(), kin.getUUID(), now - since);
                end();
                return;
            }
        }
        // The less it dares, the oftener it stops on the way; near the hurt one it runs the last steps.
        if (flat > 3 && Math.floorMod(now - since, GO + PEEK) >= GO + (int) (PEEK * nerve)) {
            back.stop();
            SurfaceApproach.halt(body);
            body.getLookControl().setLookAt(keptAt.x, keptAt.y + .5, keptAt.z);
            return;
        }
        boolean setsOut = !back.active();
        if (returnTo == null || !back.active() || now - returnAt >= 15 || keptAt.distanceToSqr(returnTo) > 4 && sees) {
            var stand = sees ? SurfaceApproach.beside(body, kin, touch, 1.0) : SurfaceApproach.lookStand(body, keptAt);
            returnTo = stand == null ? keptAt : stand;
            returnAt = now;
        }
        var to = returnTo;
        var walk = back.tick("kin_return", body, to, flat > 3 ? .8 : 1.1, () -> SurfaceApproach.arrived(body, to));
        if (setsOut && walk == IntentRunner.Result.RUNNING) GameplayLog.event(body, "kin", "goes back body={} kin={} distance={} after={} worth={} {}",
                body.getId(), kin.getUUID(), round(flat), now - since, round(worth), body.person().describe());
        if (walk == IntentRunner.Result.RUNNING || walk == IntentRunner.Result.INTERRUPTED) return;
        if (walk != IntentRunner.Result.DONE && ++returnFails < 3) {
            returnTo = null;
            return;
        }
        if (sees) {
            if (++returnFails < 3) { returnTo = null; return; }
            GameplayLog.event(body, "kin", "found nobody where it left it body={} kin={} walk={} after={}", body.getId(), kin.getUUID(), walk, now - since);
            end();
            return;
        }
        back.stop();
        callingAtKept = true;
        body.family().call().beginAbsence(kin.getUUID(), keptAt);
    }

    /** The attacker has gone from the struck one, or has let it be for a while. */
    private boolean stoodLongEnough(long now) {
        var fix = dangerFix();
        if (fix == null && heardAt != null && now < heardUntil) return false;
        return !actor.isAlive() || now - since > STAND_TICKS || now - since > 40 && (fix == null || fix.age(now) > 60 || fix.at().distanceTo(kin.position()) > MOVED_OFF);
    }

    /** In a person's hand, whether it only holds the young or squeezes it. */
    private static boolean inHand(YukkuriEntity young) {
        var pose = young.operations().pose();
        return pose == OperationLife.Pose.LIFT || pose == OperationLife.Pose.GRIP;
    }

    private void plead() {
        long now = body.level().getGameTime();
        if (!blow) {
            heldAt = now;
            weigh(now);
        }
        if (blow && shove == null && stoodLongEnough(now)) {
            stopMoving();
            GameplayLog.event(body, "kin", "stood by kin body={} victim={} reaction={} after={}", body.getId(), kin.getUUID(), id(reaction), now - since);
            phase = Phase.REUNION;
            reunited = null;
            since = nextBeat = now;
            return;
        }
        if (shove != null) {
            if (body.motor().current() == shove) return;
            shove = null;
            nextBeat = now;
        }
        if (reaction == Reaction.CHARGE && shoves < (stage >= 2 && body.life().personality().boldness() >= SECOND_SHOVE_BOLDNESS ? 2 : 1)) {
            // Every charge at a person (lift, grip, or blow) follows the single person-attack rule (PersonAttack.DAMAGE = 0.5 health, ~3 s cooldown).
            var stroke = new RamPerson(actor);
            if (stroke.check(body).ok()) {
                if (body.motor().run(this, stroke)) { shove = stroke; shoves++; course.shoved(); return; }
                shoves = 2;
            } else if (SurfaceApproach.walkResult(body, RamPerson.approach(body, actor), actor, 1.25) == SurfaceApproach.Result.BLOCKED) {
                GameplayLog.event(body, "kin", "charge blocked parent={} child={}", body.getId(), kin.getUUID());
                shoves = 2;
            }
            return;
        }
        if (reaction == Reaction.SHIELD) {
            // Finish a running puff beat before chasing a moving victim again, so standing and travelling do not toggle every few ticks.
            if (aim == null && now < nextBeat) {
                SurfaceApproach.halt(body);
                SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), actor.position()));
                return;
            }
            if (aim == null || now >= aimAt) {
                var next = KinProtection.shieldStand(body, kin, actor.position());
                aim = next != null && SurfaceApproach.arrived(body, next) ? null : next;
                aimAt = now + 10;
            }
            if (aim != null && !SurfaceApproach.arrived(body, aim)) {
                var walk = SurfaceApproach.walkResult(body, aim, kin, 1.2);
                if (walk == SurfaceApproach.Result.MOVING || walk == SurfaceApproach.Result.WAITING) {
                    if (body.reactionAction() == YukkuriAction.PUFF) body.cancelReaction();
                    return;
                }
            }
            aim = null;
        }
        double reach = switch (reaction) {
            case SHIELD -> Double.MAX_VALUE;
            // Scolding a hand that walks off with its own, it goes after it; after a blow it puffs from where it is.
            case PUFF -> blow ? Double.MAX_VALUE : CRY_DISTANCE + .5;
            case NUZZLE_PLEA, CHARGE, WEEP -> (actor.getBbWidth() + body.getBbWidth()) / 2 + .15;
            // Not daring, it comes nearer by as much as the worry has grown.
            case CREEP -> Mth.lerp(ramp(course.worry(), .1, .7), DARE_NOT_DISTANCE, 1.6);
            case KOWTOW -> KOWTOW_DISTANCE;
            case CRY_PLEA -> CRY_DISTANCE;
            case FOLLOW -> FOLLOW_DISTANCE;
            case DARE_NOT -> DARE_NOT_DISTANCE;
        };
        double flat = body.position().subtract(actor.position()).horizontalDistance();
        // No way to its feet: it pleads from where it is.
        double pace = reaction == Reaction.CREEP || reaction == Reaction.WEEP ? .6 : 1.15;
        if (!(heldBack && reaction == Reaction.DARE_NOT) && flat > reach + (reaction == Reaction.CREEP ? .25 : .5)
                && walkBeside(actor, reach, pace) != SurfaceApproach.Result.BLOCKED) return;
        SurfaceApproach.halt(body);
        SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), actor.position()));
        if (now < nextBeat) return;
        var clip = clip(reaction, stage);
        String say = reaction == Reaction.SHIELD && !shieldSpoken ? (kin.family().adult() ? "kin_stand" : "protect_taunt") : "";
        if (reaction == Reaction.SHIELD) shieldSpoken = true;
        // One face per stage, held through the repeated plea (a looping action keeps its face).
        PetScenes.act(body, clip, face(reaction, stage), say, clip.durationTicks(), actor);
        nextBeat = now + clip.durationTicks() + (reaction == Reaction.SHIELD || reaction == Reaction.PUFF ? 0
                : reaction == Reaction.WEEP ? SPENT_GAP : BEAT_GAP);
    }

    private void reunion() {
        long now = body.level().getGameTime();
        var comfort = body.woundComfort();
        // A lick broken off before it touched (the parent's own fright took its body, the young bolted from something else) is still
        // wanted: it begins again while the young is in sight and still hurt, within the reunion's own time; touched, ended otherwise
        // or out of time, the parent takes it home.
        boolean resume = reunited != null;
        double side = (kin.getBbWidth() + body.getBbWidth()) / 2 + .2;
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
                walkBeside(kin, side, 1.2);
                return;
            }
            home("child_unsettled");
            return;
        }
        // Whether it is let lick it or not, one that stood up for its kin runs to its side.
        if (blow && !resume && now - since < REUNION_TICKS && !besideKin(side)) {
            if (walkBeside(kin, side, 1.2) == SurfaceApproach.Result.BLOCKED) body.getLookControl().setLookAt(kin, 30, 30);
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
            body.speak(blow ? "kin_beside" : "kin_reunion");
        } else home(refused);
    }

    /** The two have found each other again and pressed together (WoundComfort): the parent goes home now, its young at its side (one that
     *  cannot keep up on its own is carried, which is the family's own care). Not from a trip with its party, nor while another young of
     *  its own is still missing. */
    public void takeHome(YukkuriEntity young) {
        if (engaged() || ParentCarry.needsCarry(young) || body.expedition().active() || body.family().missesYoung()) return;
        end();
        kin = young;
        home("reunited");
    }

    /** After the lick (or without one) mother and young go home together; the young trails its mother. */
    private void home(String after) {
        stopMoving();
        // After a blow each stays where it is with the other: the walk home and the huddle follow a grip or a search.
        if (blow) {
            GameplayLog.event(body, "kin", "stays by kin body={} victim={} comfort={}", body.getId(), kin.getUUID(), after);
            if (!"licked".equals(after) && Senses.sees(body, kin) && besideKin((kin.getBbWidth() + body.getBbWidth()) / 2 + .2))
                PetScenes.act(body, YukkuriAction.NUZZLE, "teary", "kin_beside", YukkuriAction.NUZZLE.durationTicks(), kin);
            end();
            return;
        }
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

    private boolean besideKin(double side) { return body.position().subtract(kin.position()).horizontalDistance() <= side + .5; }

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
        if (!blow && actor != null) body.clearSpeechMatter("human:" + actor.getUUID() + ":young_lifted");
        stopCalling();
        back.stop();
        returnTo = null; returnAt = 0; returnFails = 0;
        phase = null; kin = null; actor = null; reaction = null; shove = null; reunited = null; blow = false; liftAlarm = false; quietWatch = false; heldBack = false; stood = false; shieldSpoken = false; keptAt = null; heardAt = null; heardUntil = 0;
        stage = shoves = 0; until = homeFrom = 0; settled = leader = waits = calledHome = fetching = wentBack = stays = false;
    }

    private void stopCalling() {
        if (!callingAtKept) return;
        callingAtKept = false;
        body.family().call().stop();
    }

    private void stopMoving() {
        stopCalling();
        body.motor().cancel(this, "kin_witness_ended");
        back.stop();
        returnTo = null; returnAt = 0;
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
            case CHARGE -> new String[]{"angry", "guard_roar", "guard_roar"}[i];
            case CRY_PLEA -> new String[]{"horrified", "cry", "open_cry"}[i];
            case SHIELD -> new String[]{"guard_tremble", "puff_open", "puff_open"}[i];
            case PUFF -> "puff_open";
            case FOLLOW -> "concerned";
            case DARE_NOT, CREEP -> "teary";
            case WEEP -> new String[]{"cry", "cry", "open_cry"}[i];
        };
    }

    private static YukkuriAction clip(Reaction r, int stage) {
        return switch (r) {
            case NUZZLE_PLEA -> stage < 3 ? YukkuriAction.NUZZLE : YukkuriAction.BEG;
            case KOWTOW -> stage < 3 ? YukkuriAction.BOW : YukkuriAction.COWER;
            case CHARGE -> YukkuriAction.BRACE;
            // It first only stands between them in tears; with the hand still there it puffs up.
            case SHIELD -> stage < 2 ? YukkuriAction.STAND_GROUND : YukkuriAction.PUFF;
            case PUFF -> YukkuriAction.PUFF;
            case CRY_PLEA -> stage < 3 ? YukkuriAction.BEG : YukkuriAction.COWER;
            case FOLLOW -> YukkuriAction.LOOK_AROUND;
            case DARE_NOT, CREEP -> YukkuriAction.TREMBLE;
            case WEEP -> YukkuriAction.COWER;
        };
    }

    /**
     * The reaction's own words (every id spelled out for the cue check): a parent's speak of its little one, the first beat the plain plea
     * and each further stage the heavier one; a mate's or a sibling's name no relation, and nor do the creeping and the spent ones.
     */
    private String words(Reaction r, int stage, YukkuriEntity held) {
        if (r == Reaction.CREEP) return "kin_held_creep";
        if (r == Reaction.WEEP) return "kin_held_weep";
        if (!Bonds.parentOf(body, held)) return switch (r) {
            case CHARGE -> "kin_held_ram";
            case SHIELD, PUFF -> "kin_held_scold";
            case FOLLOW -> "kin_held_follow";
            case DARE_NOT -> "kin_held_fear";
            default -> "kin_held_plead";
        };
        boolean more = stage > 1;
        return switch (r) {
            case NUZZLE_PLEA -> more ? "kin_plea_nuzzle_more" : "kin_plea_nuzzle";
            case KOWTOW -> more ? "kin_plea_kowtow_more" : "kin_plea_kowtow";
            case CHARGE -> more ? "kin_charge_more" : "kin_charge";
            case SHIELD, PUFF -> "protect_taunt";
            case CRY_PLEA -> more ? "kin_plea_cry_more" : "kin_plea_cry";
            case FOLLOW -> "kin_lift_follow";
            case DARE_NOT -> "kin_lift_dare_not";
            case CREEP, WEEP -> throw new IllegalStateException();
        };
    }

    private static String liftLine(Reaction r) {
        return switch (r) {
            case CHARGE -> "kin_lift_attack";
            case PUFF -> "kin_lift_protest";
            case CRY_PLEA -> "kin_lift_plead";
            case FOLLOW -> "kin_lift_follow";
            case DARE_NOT -> "kin_lift_dare_not";
            default -> "kin_lift_tense";
        };
    }

    private static String id(Reaction r) { return r.name().toLowerCase(Locale.ROOT); }
    private static String name(Enum<?> kind) { return kind == null ? "none" : kind.name().toLowerCase(Locale.ROOT); }
    private static double round(double v) { return Math.round(v * 100) / 100.0; }
}
