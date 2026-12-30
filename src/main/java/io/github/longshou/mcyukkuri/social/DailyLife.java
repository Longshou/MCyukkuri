package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.family.PairingWish;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath.Choice;

import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.social.PairContact.Pose;

import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.DomainHooks;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveMath;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.mind.MindLife;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.GreetingStance;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.MouthGates;
import io.github.longshou.mcyukkuri.motor.SideContact;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.geom.ContactStandSearch;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.play.PlayWant;
import io.github.longshou.mcyukkuri.settlement.SettlementSeasons;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import io.github.longshou.mcyukkuri.life.PlacedDollEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.entity.presentation.PresentationFit;

/** Loaded-time emotional needs and interruptible leisure. A pair shares one contact clock. */
public final class DailyLife {
    public static final String DOMAIN = "daily";
    public enum Kind { NUZZLE, SING, EXERCISE, DANCE }
    private static final class Session {
        final YukkuriEntity leader;
        Entity companion;
        final Kind kind;
        final boolean welcome, playerInvited, comforting;
        int elapsed, contact, greetHold, approachBudget;
        boolean ended, greeted, preemptedSumo;
        String greeting;
        /** The house rule this leisure breaks and the owner it was broken against, until the breach is on record. */
        HouseRule rule;
        UUID ruleOwner;
        /** The dance's audience, the rule it breaks, its loosening and its reward (DANCE only). */
        RumpShow show;
        PeerRub rub;
        PairContact pair;
        /** The dance: how long it shakes, the way the leader faced when it began, the ticks spent on the current turn, and whether
         *  its rump is turned to its audience now (the clip plays only then); a body that could not turn round dances as it stands. */
        int danceTicks, turnWait;
        float faceYaw;
        boolean presenting, turnFailed;
        Session(YukkuriEntity leader, Entity companion, Kind kind, boolean welcome, boolean playerInvited, boolean comforting) {
            this.leader = leader; this.companion = companion; this.kind = kind;
            this.welcome = welcome; this.playerInvited = playerInvited; this.comforting = comforting;
            if (kind == Kind.DANCE) { danceTicks = RumpDance.sessionTicks(RumpDancer.eagerness(leader)); faceYaw = leader.yBodyRot; }
            if (kind == Kind.NUZZLE)
                approachBudget = approachBudget(leader, leader.distanceTo(companion), nuzzleReach(leader, companion));
            if (kind == Kind.NUZZLE && companion instanceof YukkuriEntity peer)
                greeting = welcome ? "welcome" : leader.social().greetingDue(peer);
        }
        boolean awaitingAnswer() {
            return companion instanceof YukkuriEntity peer && peer.dailyLife().session != this;
        }
        boolean nearby() {
            return companion.isAlive() && !companion.isRemoved() && companion.level() == leader.level()
                    && (kind == Kind.SING || !(companion instanceof YukkuriEntity peer) || !peer.isPassenger())
                    && leader.distanceToSqr(companion) <= (kind == Kind.NUZZLE ? NUZZLE_SIGHT * NUZZLE_SIGHT : 36)
                    && (leader.distanceToSqr(companion) <= 4 || leader.hasLineOfSight(companion));
        }
        /** Wait long enough for a listener finishing a stroll to clear Drive's sustain window while still nearby. */
        boolean invitationOpen() {
            int window = Math.max(ClipMarkers.of("greet").length(),
                    DriveMath.SUSTAIN_EVALUATIONS * DriveMath.EVALUATE_EVERY + 20);
            return elapsed < window && nearby();
        }
        /** The leader keeps its original leisure choice and rule decision. No listener role was committed. */
        void unanswered() {
            if (kind == Kind.NUZZLE) {
                leader.dailyLife().stop();
                return;
            }
            leader.life().personality().releaseRelation(companion.getUUID());
            companion = null;
            elapsed = 0;
        }
        int contactTicks() { return pair == null ? contact : pair.ticks(); }
        boolean hasTime() {
            if (kind == Kind.DANCE) return elapsed < Math.max(320, danceTicks + 2 * RumpDance.TURN_WAIT + 40);
            if (kind != Kind.NUZZLE) return elapsed < 320;
            var phase = pair != null || contact > 0 ? ContactPhase.NUZZLE
                    : greetHold > 0 ? ContactPhase.GREETING : ContactPhase.APPROACH;
            return phase.canTick(elapsed, approachBudget);
        }
    }
    private record PeerRub(PeerNuzzle mode, YukkuriEntity mover, YukkuriEntity anchor, Vec3 anchorAt,
                           SurfaceApproach.ContactRoute route) {
        private PeerRub(PeerNuzzle mode, YukkuriEntity mover, YukkuriEntity anchor, SurfaceApproach.ContactRoute route) {
            this(mode, mover, anchor, anchor.position(), route);
        }
        private double effort() {
            return PeerNuzzle.effort(route.length(), BodyAbility.of(mover).walkSpeed(), mover.dailyLife().affection);
        }
    }
    private final YukkuriEntity entity;
    private Session session;
    /** The session's own turn request: the greeting beats turn both bodies to face each other, before the side press. */
    private final MotorOwner body = new MotorOwner() {
        @Override public String ownerId() { return "daily_nuzzle"; }
        @Override public boolean active() { return DailyLife.this.active(); }
    };
    /** A lonely individual walks to a trusted friend it can see this far off and asks for a nuzzle. */
    private static final int NUZZLE_SIGHT = 16;
    /** A nuzzle broken off before any contact (the one who asked was called away by its own need) is asked for again soon. */
    private static final int INTERRUPTED_COOLDOWN = 200;
    /** The closeness one finished nuzzle adds each way. */
    private static final int NUZZLE_CLOSER = 1;
    private static final double LEAN = 1.1;
    private static final double PLAYER_LEAN_STEP = .35;
    private static final double NUZZLE_WALK_SPEED = .8;
    // As with owner greetings, allow turning and route settling on top of the body's predicted walk.
    private static final int APPROACH_SLACK = 200;
    private int affection = 20, boredom = 20, clock, cooldown;
    private long newbornCheckUntil = -100;
    private boolean newbornNear;
    private int nuzzles, songs, exercises;
    /** Diagnostic only. An interruption does not reserve the friend or imply an answer. */
    private record DollInterruption(UUID friend, int contact, long at) {}
    private DollInterruption interruptedDoll;
    private final Map<UUID, Integer> invitations = new HashMap<>();
    /** Seated where only its domain can dance (DomainHooks.seatedLeisure): an owner's show-rump asking for the dance until it is
     *  answered or lapses. Not saved: a reload asks again. */
    private UUID seatedAsk;
    private int seatedAskTicks;
    /** How long an owner's show-rump to a seated body waits for its domain to start the dance. */
    private static final int SEATED_ASK_TICKS = 100;

    public DailyLife(YukkuriEntity entity) { this.entity = entity; }
    public int affectionNeed() { return affection; }
    public int boredom() { return boredom; }
    public int nuzzles() { return nuzzles; }
    public int songs() { return songs; }
    public int exercises() { return exercises; }
    public boolean active() { return session != null && !session.ended; }
    public boolean inContact() { return observedContactTicks() > 0; }
    /** True only during the short bound side-rub contact. */
    public boolean inPairContact() { return active() && session.pair != null && !session.pair.complete(); }
    public Commitment commitment() {
        return inPairContact() || observedGreetingWait() > 0 ? Commitment.HARD : active() ? Commitment.SOFT : Commitment.NONE;
    }
    public boolean allowInterrupt() {
        if (observedGreetingWait() > 0) return BehaviorContinuity.emergency(entity);
        return !inPairContact() || BehaviorContinuity.emergency(entity)
                || entity.pet().conscience().catchPending() || entity.pet().conscience().broodResponseUrgent();
    }
    /** Actual shared contact clock; observation does not evaluate session validity. */
    public int observedContactTicks() { return active() ? session.contactTicks() : 0; }
    /** Remaining time of the greeting and reply from the shared greeting stance. */
    public int observedGreetingWait() { return active() ? session.greetHold : 0; }
    private static boolean aligned(YukkuriEntity body, float yaw, double tolerance) {
        return Math.abs(Mth.wrapDegrees(yaw - body.yBodyRot)) <= tolerance;
    }
    public String detail() {
        return !active() ? "idle" : "kind=" + session.kind
                + " contact=" + session.contactTicks() + " elapsed=" + session.elapsed;
    }
    public int nuzzlePartnerId() {
        if (!active() || session.kind != Kind.NUZZLE) return -1;
        Entity peer = session.leader == entity ? session.companion : session.leader;
        return peer == null ? -1 : peer.getId();
    }
    /** True while nuzzling with someone other than {@code asker}. */
    public boolean nuzzlingWithOther(YukkuriEntity asker) {
        int id = nuzzlePartnerId();
        return id >= 0 && (asker == null || id != asker.getId());
    }
    public String activity() {
        if (!active()) return Behaviors.IDLE;
        return switch (session.kind) {
            case NUZZLE -> session.contact > 0 ? Behaviors.NUZZLE : Behaviors.SEEK_AFFECTION;
            case SING -> session.leader == entity ? Behaviors.SING : joinsIn() ? Behaviors.LISTEN_DANCE : Behaviors.LISTEN_SONG;
            case EXERCISE -> !entity.family().adult() ? Behaviors.UNUN_EXERCISE : session.leader != entity && joinsIn() ? Behaviors.LISTEN_DANCE : Behaviors.EXERCISE_WATCH;
            case DANCE -> session.leader == entity ? session.presenting ? Behaviors.RUMP_DANCE : Behaviors.IDLE : joinsIn() ? Behaviors.LISTEN_DANCE : Behaviors.LISTEN_SONG;
        };
    }
    /** A listener keen enough dances along where the rest sway: adults sing, the young dance (from traits and body, so the choice rarely changes mid-session). */
    private boolean joinsIn() { return RumpDance.joins(RumpDancer.eagerness(entity)) && !RumpDancer.facts(entity).never(); }
    private ServerLevel level() { return (ServerLevel) entity.level(); }
    public void comfort(int amount) { affection = Math.max(0, affection - Math.max(0, amount)); }
    public void entertained(int amount) { boredom = Math.max(0, boredom - Math.max(0, amount)); }
    public void clock() {
        if (entity.level().isClientSide || entity.inert() || !entity.isAlive()) return;
        if (cooldown > 0) cooldown--;
        invitations.replaceAll((id, ticks) -> ticks - 1);
        if (seatedAsk != null && --seatedAskTicks <= 0) seatedAsk = null;
        invitations.values().removeIf(ticks -> ticks <= 0);
        if (++clock >= 200) {
            clock = 0;
            if (!entity.life().isSleeping()) {
                affection = Math.min(100, affection + (entity.life().personality().temperament().is(Gate.CLINGY) ? 2 : 1)
                        + (entity.getRandom().nextFloat() < entity.species().traits().affection() - 1 ? 1 : 0));
                boredom = Math.min(100, boredom + 1);
            }
        }
        if (active() && session.playerInvited && !valid()) stop();
    }

    private static boolean available(YukkuriEntity e) { return available(e, false, false, false, false); }
    private static boolean available(YukkuriEntity e, boolean continuing, boolean exercise) {
        return available(e, continuing, exercise, false, false);
    }
    private static boolean available(YukkuriEntity e, boolean continuing, boolean exercise, boolean playerInvited) {
        return available(e, continuing, exercise, playerInvited, false);
    }
    private static boolean available(YukkuriEntity e, boolean continuing, boolean exercise, boolean playerInvited, boolean comfortReceiver) {
        var s = Participation.snapshot(e);
        // A longing look after someone keeps a body from play, not from the bowel's exercise nor out of a nuzzle it is pressed to.
        boolean kindOk = comfortReceiver
                ? !Participation.frightened(e) && e.mind().feeling().kind() != EmotionCourse.Kind.TERROR
                    && Participation.allowsPartner(s, Participation.Kind.COMFORT, continuing, false)
                    // Its own pressing need comes before being nuzzled; one already nuzzled bears it down to the danger line.
                    && (continuing ? Participation.hasReserve(s, true) : !s.urgentNeed())
                : Participation.can(s, Participation.Kind.PLAY, continuing)
                    || (exercise && e.life().dryConstipated() || continuing && e.dailyLife().inContact() && e.dailyLife().nuzzlePartnerId() >= 0)
                        && Participation.can(s, Participation.Kind.COMFORT, continuing);
        return kindOk
                && (continuing || exercise && e.life().dryConstipated() || !e.family().listeningToBeckon())
                && (comfortReceiver || wellAndFree(e, continuing, true))
                && dailyFree(e, continuing, playerInvited);
    }
    private static boolean dollAvailable(YukkuriEntity e, boolean continuing) {
        var s = Participation.snapshot(e);
        return !Participation.frightened(e) && e.mind().feeling().kind() != EmotionCourse.Kind.TERROR
                && Participation.allowsPartner(s, Participation.Kind.COMFORT, continuing, false)
                && Participation.hasReserve(s, continuing) && dailyFree(e, continuing, false);
    }
    private static boolean dailyFree(YukkuriEntity e, boolean continuing, boolean playerInvited) {
        // A session under way survives the step down a bank it is walking to (a friend in a hollow); a new one starts on the ground.
        return (continuing || e.onGround())
                && !e.predator().active() && !e.pet().lessons().directed()
                && e.life().activity().equals(Behaviors.IDLE)
                && !e.childhood().needsNewbornCare() && e.life().spicyTicks() == 0
                && MouthGates.allowsDailyLife(e.component(YukkuriComponents.MOUTH).freeForExternalWork())
                && (!e.groupInteraction().active() || playerInvited && e.groupInteraction().playfulSumo())
                && !e.playLife().active() && !e.pet().busy()
                && !e.family().active() && !e.house().active() && !e.habitat().active()
                && !e.independence().active() && !e.forageTrip().outing() && !e.settlement().active() && !e.settlement().duties().active()
                && !e.expedition().active() && !SettlementSeasons.confined(e);
    }
    /**
     * The one "well and free" gate for leisure: a weak or distressed body rests, and a calm mind with nothing pressing
     * (an own newborn awaiting its first meal or toilet within 12, a swaddle needing care, a comfort walk under way, a carried child,
     * a heat with its partner in sight) is what songs and exercise need. Scans run only when admitting, never while continuing.
     */
    public static boolean wellAndFree(YukkuriEntity e, boolean continuing) {
        return wellAndFree(e, continuing, false);
    }
    /** Variant letting mild unease fade out between 35 and 55 (shifted by boldness and self-control) instead of cutting off at 35; distress/weak/care/missing-child still forbid. */
    public static boolean wellAndFree(YukkuriEntity e, boolean continuing, boolean allowMildUnease) {
        if (e.body().weak() || e.body().dying() || Participation.distressed(e) || e.family().carry().carrying()
                || e.leafSwaddle().needsCare() || e.woundComfort().active()) return false;
        var p = e.life().personality();
        double uneaseLimit = allowMildUnease ? LeisureMath.leisureUneaseEnd(p.boldness(), p.selfControl()) : MindLife.UNEASY;
        if (e.mind().unease() >= uneaseLimit) return false;
        if (continuing || !e.family().adult()) return true;
        if (e.family().headcount().knowsMissingChild()) return false;
        if (e.family().inBreedingPeriod() && e.family().partner() != null
                && e.level() instanceof ServerLevel level && level.getEntity(e.family().partner()) instanceof YukkuriEntity mate
                && mate.isAlive() && mate.family().inBreedingPeriod() && e.distanceToSqr(mate) <= 256 && e.hasLineOfSight(mate)) return false;
        return !e.dailyLife().hasNewbornNear();
    }
    private boolean hasNewbornNear() {
        long now = entity.level().getGameTime();
        if (now < newbornCheckUntil) return newbornNear;
        newbornCheckUntil = now + 40;
        newbornNear = !entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(12),
                child -> child.childhood().needsNewbornCare() && entity.family().caresFor(child)).isEmpty();
        return newbornNear;
    }
    private boolean trustsPeer(YukkuriEntity peer) {
        return entity.life().canRecognize(peer) && entity.life().personality().trust(peer.getUUID()) > 0
                && entity.life().personality().fear(peer.getUUID()) < 60;
    }
    private boolean unafraidOf(YukkuriEntity peer) {
        return entity.life().canRecognize(peer) && entity.life().personality().fear(peer.getUUID()) < 60;
    }
    private boolean trusted(Player player) {
        return player.isAlive() && !player.isSpectator() && player.level() == entity.level()
                && Bonds.trustedPlayer(entity, player.getUUID());
    }
    public boolean nuzzle(Entity companion) {
        if (companion == entity || companion.level() != entity.level() || !companion.isAlive()) return false;
        if (companion instanceof PlacedDollEntity doll) {
            if (entity.distanceToSqr(doll) > 100 || doll.isInWater()
                    || !Keepsakes.fond(entity, doll.doll())
                    || !entity.life().dryStand(doll.blockPosition())
                    || !Senses.sees(entity, doll)
                    || !entity.keepsake().comfortEligible(false)) return false;
            return begin(Kind.NUZZLE, doll, false, false);
        }
        if (entity.distanceToSqr(companion) > NUZZLE_SIGHT * NUZZLE_SIGHT || !entity.hasLineOfSight(companion)) return false;
        if (companion instanceof YukkuriEntity peer) {
            if (!trustsPeer(peer)) return false;
        } else if (!(companion instanceof Player player) || !trusted(player)) return false;
        return begin(Kind.NUZZLE, companion, false, companion instanceof Player);
    }
    /** A care-menu invitation respects the same needs, trust, space and cooldown as autonomous leisure (and preempts playful sumo). */
    public boolean canInvite(Player player, Kind kind) {
        return trusted(player) && entity.hasLineOfSight(player) && canBegin(kind, player, true);
    }
    public boolean invite(Player player, Kind kind) {
        if (kind == Kind.SING && !entity.pet().owned(player)) return begin(kind, player, false, true);
        start(kind, player, false, true);
        return true;
    }
    /**
     * Seated where no session of its own can run (DomainHooks.seatedLeisure: the captain in her hull, with no song or exercise to pick
     * from), the dance answers to the same leisure, setting facts and cooldown as on the ground: its boredom asks for it from a level its
     * eagerness sets (RumpDance.seatedBoredom), or a trusted owner's show-rump asked for it (inviteSeated). A shy one dances only before
     * company it picked itself, so never alone in its seat. A setting fact that keeps it out (a child on its body, a lost hat ...) is
     * logged when it would have danced.
     */
    public boolean seatedDanceWanted() {
        if (active() || cooldown > 0) return false;
        double eager = RumpDancer.eagerness(entity);
        if (eager < RumpDance.WILLING_FROM || seatedAsk == null && (boredom < RumpDance.seatedBoredom(eager) || RumpDancer.shy(entity)))
            return false;
        String never = RumpDancer.facts(entity).reason();
        if (never == null) return RumpDancer.smileReady(entity);
        GameplayLog.limited(entity, "daily", "seated_dance." + never, 600, "seated dance withheld reason={} boredom={} asked={}",
                never, boredom, seatedAsk != null);
        return false;
    }

    /** The seated dance begins (its domain plays it): an owner's ask is obeyed as invite() is, else the house rule weighs it as a
     *  session's begin() does; null when held back. The leisure cooldown starts either way. */
    public RumpShow beginSeatedDance() {
        Player asker = seatedAsk == null ? null : level().getPlayerByUUID(seatedAsk);
        seatedAsk = null; cooldown = 600;
        Choice choice = Choice.ALLOW;
        double pressure = RumpDancer.eagerness(entity);
        if (asker == null) {
            choice = entity.pet().conscience().tempted(HouseRule.NO_DANCING, pressure, 1);
            if (choice == Choice.HOLD || choice == Choice.WAIT) {
                if (choice == Choice.HOLD) {
                    boredom = Math.min(100, boredom + 5);
                    entity.pet().conscience().showHold(HouseRule.NO_DANCING, pressure, entity.pet().presentOwner());
                }
                GameplayLog.event(entity, "daily", "seated dance held choice={} eagerness={}", choice, Math.round(pressure * 100) / 100.0);
                return null;
            }
        }
        var show = new RumpShow(entity, asker);
        if (choice == Choice.BREAK) show.breaks(HouseRule.NO_DANCING, entity.pet().owner());
        GameplayLog.event(entity, "daily", "seated dance begun asked={} choice={} eagerness={} boredom={}", asker != null, choice,
                Math.round(pressure * 100) / 100.0, boredom);
        return show;
    }

    /** A trusted owner's show-rump to a body seated where only its domain can dance: asked, as invite() asks ashore. */
    public boolean inviteSeated(Player player) {
        if (!DomainHooks.seatedLeisure(entity) || !trusted(player) || !entity.hasLineOfSight(player) || active() || cooldown > 0
                || !RumpDancer.may(entity) || RumpDancer.shy(entity)) return false;
        seatedAsk = player.getUUID();
        seatedAskTicks = SEATED_ASK_TICKS;
        GameplayLog.event(entity, "daily", "seated dance asked player={}", player.getUUID());
        return true;
    }
    public boolean begin(Kind kind) { return kind != Kind.NUZZLE && begin(kind, null, false, false); }
    private static boolean permitsPerformance(YukkuriEntity leader, Entity companion, Kind kind) {
        boolean optional = kind == Kind.SING || kind == Kind.DANCE || kind == Kind.EXERCISE && !leader.life().dryConstipated();
        return leader.outing().permitsPerformance(optional)
                && (!(companion instanceof YukkuriEntity peer) || peer.outing().permitsPerformance(optional));
    }

    private boolean canBegin(Kind kind, Entity companion) { return canBegin(kind, companion, false); }
    private boolean canBegin(Kind kind, Entity companion, boolean playerInvited) {
        if (!permitsPerformance(entity, kind == Kind.NUZZLE ? companion : null, kind)) return false;
        if ((kind == Kind.SING || kind == Kind.DANCE || kind == Kind.EXERCISE && !entity.life().dryConstipated())
                && (entity.keepsake().fetchingDoll() || entity.walkingToPlayground() || PlayWant.seesPlayable(entity, 24))) return false;
        boolean doll = kind == Kind.NUZZLE && companion instanceof PlacedDollEntity;
        if (entity.level().isClientSide || !(doll ? dollAvailable(entity, false) : available(entity, false, kind == Kind.EXERCISE, playerInvited))
                || active() || cooldown > 0) return false;
        if (kind == Kind.EXERCISE && !entity.childhood().canExercise()) return false;
        // A shy one dances only before the company it picked itself, never alone and never at the owner's show-rump command.
        if (kind == Kind.DANCE && (!RumpDancer.may(entity, playerInvited && entity.groupInteraction().playfulSumo()) || RumpDancer.shy(entity)
                && (companion == null || companion instanceof Player))) return false;
        return kind == Kind.NUZZLE || room() && TravelRange.nearHomeForLeisure(entity);
    }
    private boolean begin(Kind kind, Entity companion, boolean welcome, boolean playerInvited) {
        return begin(kind, companion, welcome, playerInvited, false);
    }
    private boolean begin(Kind kind, Entity companion, boolean welcome, boolean playerInvited, boolean comforting) {
        if (!canBegin(kind, companion, playerInvited)) return false;
        Choice choice = Choice.ALLOW;
        HouseRule rule = kind == Kind.SING ? HouseRule.NO_SINGING : kind == Kind.DANCE ? HouseRule.NO_DANCING : null;
        if (rule != null) {
            // What it wants and what it holds back is the same pressure: boredom for the song, its eagerness for the dance.
            double pressure = kind == Kind.SING ? boredom / 100.0 : RumpDancer.eagerness(entity);
            choice = entity.pet().conscience().tempted(rule, pressure, 1);
            if (choice == Choice.HOLD || choice == Choice.WAIT) {
                cooldown = 600;
                if (choice == Choice.HOLD) {
                    boredom = Math.min(100, boredom + 5);
                    entity.pet().conscience().showHold(rule, kind == Kind.SING ? boredom / 100.0 : pressure, entity.pet().presentOwner());
                }
                return false;
            }
        }
        start(kind, companion, welcome, playerInvited, comforting);
        if (choice == Choice.BREAK) { session.rule = rule; session.ruleOwner = entity.pet().owner(); }
        return true;
    }
    private void start(Kind kind, Entity companion, boolean welcome, boolean playerInvited) {
        start(kind, companion, welcome, playerInvited, false);
    }
    private void start(Kind kind, Entity companion, boolean welcome, boolean playerInvited, boolean comforting) {
        boolean preempted = playerInvited && entity.groupInteraction().playfulSumo();
        if (preempted) {
            entity.groupInteraction().stop();
            entity.cancelReaction();
        }
        session = new Session(entity, companion, kind, welcome, playerInvited, comforting); cooldown = 600;
        session.preemptedSumo = preempted;
        if (interruptedDoll != null && (kind != Kind.NUZZLE || !interruptedDoll.friend().equals(companion.getUUID())
                || level().getGameTime() - interruptedDoll.at() > ClipMarkers.of("greet").length())) interruptedDoll = null;
        if (companion != null && !(companion instanceof PlacedDollEntity)) entity.life().personality().protectRelation(companion.getUUID());
        if (companion instanceof YukkuriEntity peer) {
            invitations.put(peer.getUUID(), 600);
            peer.drive().urgent();
        }
        entity.drive().urgent();
        entity.setPersistenceRequired();
        if (kind == Kind.NUZZLE && !welcome) entity.speak("want_nuzzle");
        if (kind == Kind.NUZZLE && companion instanceof PlacedDollEntity) {
            if (!Participation.distressed(entity)) Performances.play(entity, "joy.invite_play", Facts.of(""));
            entity.keepsake().beat("ask", "want_nuzzle", "ground", "");
        }
        if (kind == Kind.NUZZLE) entity.life().personality().decided("seek_companion");
        GameplayLog.limited(entity,"daily","started."+kind,1200,
                "session reserved kind={} companion={} distance={} affectionNeed={} boredom={} homeDistance={}", () -> new Object[]{
                    kind,companion==null?null:companion.getUUID(),companion==null?0:Math.round(entity.distanceTo(companion)*10)/10.0,affection,boredom,
                    entity.life().homeStand()==null?"none":Math.round(Math.sqrt(entity.distanceToSqr(Vec3.atBottomCenterOf(entity.life().homeStand())))*10)/10.0});
    }

    /** The receiver sees or hears an actual invitation. It commits its own role only when it wins. */
    private Session invitation(YukkuriEntity leader) {
        var invite = leader.dailyLife().session;
        if (invite == null || invite.ended || invite.leader != leader || invite.companion != entity
                || !leader.isAlive() || !invite.invitationOpen() || !leader.hasLineOfSight(entity)
                || !permitsPerformance(leader, entity, invite.kind)
                || invite.kind != Kind.NUZZLE && entity.keepsake().fetchingDoll()
                || Senses.perceives(entity, leader.getEyePosition(), null, Cue.COMPANION_CALL) == null) return null;
        return invite;
    }

    private boolean answer(UUID id) {
        if (!(level().getEntity(id) instanceof YukkuriEntity leader)) return false;
        var invite = invitation(leader);
        if (invite == null) return false;
        var personality = entity.life().personality();
        boolean accept = unafraidOf(leader) && (invite.welcome || invite.comforting && trustsPeer(leader)
                || trustsPeer(leader) && entity.getRandom().nextFloat() < personality.companionshipProbability())
                && (invite.kind != Kind.EXERCISE || entity.childhood().canExercise()
                        && (!entity.family().adult() || entity.getRandom().nextFloat() < personality.helpProbability(true, false)));
        GameplayLog.event(entity, "daily", "invitation leader={} kind={} accepted={}", id, invite.kind, accept);
        var interruption = leader.dailyLife().interruptedDoll;
        if (interruption != null) {
            GameplayLog.event(leader, "daily", "doll comfort interrupted friend={} contactTicks={} affectionNeed={} handedOver={}",
                    entity.getUUID(), interruption.contact(), leader.dailyLife().affection, accept);
            leader.dailyLife().interruptedDoll = null;
        }
        if (!accept) {
            invite.unanswered();
            return false;
        }
        personality.protectRelation(id);
        session = invite;
        if (!invite.welcome) cooldown = 600;
        return true;
    }

    private boolean room() {
        return entity.life().gentleRoom(entity.blockPosition());
    }

    /** Pure observer-side check of a visible peer before inviting (never reads the peer's private cooldown, fear, trust or goal). */
    private String visiblePeerRefusal(YukkuriEntity peer) {
        return visiblePeerRefusal(peer, true);
    }
    private String visiblePeerRefusal(YukkuriEntity peer, boolean comfort) {
        var kind = comfort ? Participation.Kind.COMFORT : Participation.Kind.PLAY;
        if (!Participation.partnerHolds(entity, peer, kind, false)) return "unavailable";
        if (comfort && (Participation.frightened(peer) || peer.mind().feeling().kind() == EmotionCourse.Kind.TERROR)) return "frightened";
        if (comfort && Participation.beingTended(peer, entity)) return "being_tended";
        if (!peer.onGround()) return "airborne";
        if (invitations.containsKey(peer.getUUID())) return "recent_invitation";
        if (!Senses.sees(entity, peer) || !entity.hasLineOfSight(peer)) return "out_of_sight";
        if (!trustsPeer(peer)) return "trust_or_recognition";
        if (entity.distanceToSqr(peer) > 25 && !entity.life().reachable(peer.blockPosition(), false)) return "unreachable";
        return null;
    }

    private boolean distressedKinToComfort(YukkuriEntity peer) {
        var threat = peer.status().reactions().threat();
        return Bonds.comfortFamily(entity, peer)
                && Participation.distressed(peer)
                && peer.mind().feeling().kind() != EmotionCourse.Kind.RAGE
                && threat.stage() == ThreatReaction.Stage.NONE
                && !threat.holdingStance();
    }

    private boolean alreadyComfortedByOther(YukkuriEntity peer) {
        if (peer.dailyLife().active() && peer.dailyLife().session.kind == Kind.NUZZLE
                && peer.dailyLife().session.leader != entity) return true;
        return !level().getEntitiesOfClass(YukkuriEntity.class, peer.getBoundingBox().inflate(NUZZLE_SIGHT),
                other -> other != entity && other != peer && other.dailyLife().active()
                        && other.dailyLife().session.kind == Kind.NUZZLE
                        && other.dailyLife().session.companion == peer).isEmpty();
    }

    /** Pure offers for the body's one {@link Drive}. Never mutates state, consumes rolls, checks house rules or touches peers. */
    public List<Desire> offers() {
        if (entity.level().isClientSide || entity.agitation().hunting()) return List.of();
        if (active()) {
            if (!valid()) return List.of();
            var current = session;
            var held = entity.drive().held();
            boolean executing = held != null && DOMAIN.equals(held.key().domain());
            var target = executing ? held.key().target() : current.companion == null ? null : current.companion.getUUID();
            String id = executing ? held.key().intentId() : activeIntentId(current);
            Tier tier = current.playerInvited ? Tier.URGENT : Tier.ORDINARY;
            double score = current.playerInvited ? 90 : activeScore(current);
            return List.of(Desire.offer(DOMAIN, id, target, score, 0, tier, () -> sessionFacts(current), () -> "active=" + current.kind));
        }
        var out = new ArrayList<Desire>();
        double pairFocus = entity.family().singleWishFocus();
        for (var leader : level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(NUZZLE_SIGHT), p -> p != entity)) {
            var invite = invitation(leader);
            if (invite == null || !invite.welcome && invite.kind == Kind.NUZZLE && cooldown > 0) continue;
            // Comfort is not play: a frightened or grieving body may still accept a nuzzle from a calm peer, never a song/dance/exercise.
            boolean comfortJoin = invite.kind == Kind.NUZZLE;
            if (!available(entity, false, invite.kind == Kind.EXERCISE, false, comfortJoin)
                    || !unafraidOf(leader) || !invite.welcome && !trustsPeer(leader)
                    || invite.kind == Kind.EXERCISE && !entity.childhood().canExercise()
                    || invite.kind == Kind.SING && entity.family().headcount().knowsMissingChild()) continue;
            var id = leader.getUUID();
            double joinScore = LeisureMath.joinWant(entity.life().personality().attachment(), cooldown, invite.welcome);
            if (!invite.welcome && !comfortJoin) joinScore = PairingWish.dampDistraction(joinScore, pairFocus);
            if (joinScore <= 0) continue;
            out.add(Desire.offer(DOMAIN, "join", id, joinScore, 0,
                    Tier.ORDINARY, () -> peerFacts(id), () -> "invited=" + invite.kind));
        }
        boolean plainAvailable = available(entity, false, false);
        boolean dollReady = dollAvailable(entity, false);
        if (cooldown > 0 || !available(entity, false, entity.childhood().canExercise()) && !dollReady) return out;
        var family = entity.family();
        // 1. Observed homecoming of a comfort-family member (first-hand observer memory, no remote return stamp).
        if (plainAvailable && family.atHome() && !treasureArriving()) {
            for (var peerId : entity.component(YukkuriComponents.COMPANION_MEMORY).homecomings()) {
                var peer = welcomePeer(peerId);
                if (peer == null) continue;
                boolean young = !family.adult() && Bonds.parentOf(peer, entity);
                double score = young ? 68 : 44 + 0.16 * entity.life().personality().attachment();
                out.add(Desire.offer(DOMAIN, "welcome", peerId, score, 0, Tier.ORDINARY,
                        () -> peerFacts(peerId), () -> "welcome young=" + young));
            }
        }
        // 2. Constipated exercise (bodily discomfort).
        if (entity.life().dryConstipated() && entity.childhood().canExercise() && canBegin(Kind.EXERCISE, null)) {
            out.add(Desire.offer(DOMAIN, "constipated_exercise", null, 56, 0, Tier.ORDINARY,
                    this::selfFacts, () -> "constipated"));
        }
        // 3. Peer nuzzle (affection need, doll comfort longing, caring comfort for distressed kin, or warmth toward a suitable single peer).
        int affectionFloor = entity.life().personality().affectionThreshold();
        boolean lonely = affection >= affectionFloor;
        int suitAffectionFloor = PairingWish.nuzzleAffectionFloor(affectionFloor, pairFocus);
        boolean dollComfort = Keepsakes.wantsComfort(entity);
        boolean hasVisiblePeer = false;
        if (plainAvailable && permitsPerformance(entity, null, Kind.NUZZLE)) {
            var peers = level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(NUZZLE_SIGHT),
                    peer -> peer != entity && visiblePeerRefusal(peer) == null);
            peers.sort(Comparator.comparingInt((YukkuriEntity peer) -> entity.life().personality().trust(peer.getUUID())).reversed()
                    .thenComparingDouble(entity::distanceToSqr));
            double caring = entity.life().personality().temperament().caring();
            for (var peer : peers) {
                boolean kinComfort = distressedKinToComfort(peer) && !alreadyComfortedByOther(peer);
                boolean suitWarmth = pairFocus > 0 && affection >= suitAffectionFloor && entity.family().singleStayScore(peer) > 0;
                if (!lonely && !suitWarmth && !dollComfort && !kinComfort) continue;
                hasVisiblePeer = true;
                double trust = Math.clamp(entity.life().personality().trust(peer.getUUID()), 0, 100);
                var p = entity.life().personality();
                double score = lonely || suitWarmth || dollComfort ? LeisureMath.nuzzleWant(affection, trust, entity.mind().unease(), p.boldness(), p.selfControl()) : 0;
                if (kinComfort) score = Math.max(score, 38 + 24 * caring + 0.06 * trust);
                if (score <= 0) continue;
                UUID peerId = peer.getUUID();
                out.add(Desire.offer(DOMAIN, "nuzzle", peerId, score, 0, Tier.ORDINARY,
                        () -> peerFacts(peerId), () -> kinComfort ? "comfort_kin" : "affection=" + affection));
            }
        }
        // 4. Doll comfort fallback (also available to a grieving/shaken body; scores strictly below a real friend).
        if (dollReady && !hasVisiblePeer && dollComfort && entity.keepsake().comfortEligible(false)) {
            PlacedDollEntity doll = Keepsakes.nearestVisibleDoll(level(), entity, 10, false);
            if (doll != null && !doll.isInWater() && Keepsakes.fond(entity, doll.doll())
                    && entity.life().dryStand(doll.blockPosition()) && Senses.sees(entity, doll)) {
                UUID dollId = doll.getUUID();
                double score = 28 + 0.15 * affection;
                out.add(Desire.offer(DOMAIN, "doll_nuzzle", dollId, score, 0, Tier.ORDINARY,
                        () -> peerFacts(dollId), () -> "doll affection=" + affection));
            }
        }
        // 5. Ordinary leisure (sing / dance / exercise) when bored and calm (worry fades 35..55 by boldness/self-control, night weighs down).
        var selfTraits = entity.life().personality();
        double leisureScore = boredom < PairingWish.leisureBoredomFloor(LeisureMath.LEISURE_BOREDOM_FROM, pairFocus)
                ? 0.0
                : PairingWish.dampDistraction(
                        LeisureMath.leisureWant(boredom, entity.mind().unease(), selfTraits.boldness(), selfTraits.selfControl(), level().isNight()),
                        pairFocus);
        if (plainAvailable && leisureScore > 0 && !entity.mind().feeling().subdued() && room()
                && TravelRange.nearHomeForLeisure(entity) && anyLeisureEligible()) {
            out.add(Desire.offer(DOMAIN, "leisure", null, leisureScore, 0, Tier.ORDINARY,
                    this::selfFacts, () -> "boredom=" + boredom));
        }
        return out;
    }

    private boolean anyLeisureEligible() {
        boolean troubled = PresentationFit.troubled(PresentationFit.RULES, entity.getExpressionId());
        if (!troubled && canBegin(Kind.SING, null)) return true;
        if (!troubled && canBegin(Kind.DANCE, null)) return true;
        return entity.childhood().canExercise() && canBegin(Kind.EXERCISE, null);
    }

    private static String activeIntentId(Session s) {
        if (s.kind == Kind.NUZZLE) {
            if (s.welcome) return "welcome";
            return s.companion instanceof PlacedDollEntity ? "doll_nuzzle" : "nuzzle";
        }
        return s.kind == Kind.DANCE ? "dance" : s.kind == Kind.EXERCISE ? "exercise" : "leisure";
    }

    private double activeScore(Session s) {
        if (s.welcome) return !entity.family().adult() && s.companion instanceof YukkuriEntity p && Bonds.parentOf(p, entity) ? 68 : 50;
        if (s.kind == Kind.NUZZLE) {
            if (s.companion instanceof PlacedDollEntity) return 28 + 0.15 * affection;
            if (s.comforting) return Math.max(48, 38 + 24 * entity.life().personality().temperament().caring());
            return Math.max(48, 35 + 0.30 * affection);
        }
        if (s.kind == Kind.EXERCISE && entity.life().dryConstipated()) return 56;
        var p = entity.life().personality();
        double score = Math.max(32, LeisureMath.leisureWant(Math.max(boredom, LeisureMath.LEISURE_BOREDOM_FROM), 0, p.boldness(), p.selfControl(), level().isNight()));
        return PairingWish.dampDistraction(score, entity.family().singleWishFocus());
    }

    private Object selfFacts() { return List.of(entity.blockPosition(), boredom / 10, affection / 10); }
    private Object peerFacts(UUID peerId) {
        Entity e = level().getEntity(peerId);
        return List.of(entity.blockPosition(), e == null ? BlockPos.ZERO : e.blockPosition());
    }
    private Object sessionFacts(Session s) {
        return s.companion == null ? selfFacts() : peerFacts(s.companion.getUUID());
    }

    /** Commits the winning offer on the first surviving tick: invitations, rolls, house rules and session start happen only here. */
    public boolean beginOffer(Chooser.Offer<Drive.Executor> offer) {
        if (active()) return valid();
        if ("join".equals(offer.desire().intentId())) return answer((UUID) offer.desire().target());
        if (cooldown > 0 || entity.agitation().hunting()) return false;
        String id = offer.desire().intentId();
        return switch (id) {
            case "welcome" -> beginWelcome((UUID) offer.desire().target());
            case "nuzzle" -> beginPeerNuzzle((UUID) offer.desire().target());
            case "doll_nuzzle" -> beginDollNuzzle((UUID) offer.desire().target());
            case "constipated_exercise" -> beginConstipatedExercise();
            case "leisure" -> beginLeisure();
            default -> false;
        };
    }

    private YukkuriEntity welcomePeer(UUID peerId) {
        if (!(level().getEntity(peerId) instanceof YukkuriEntity peer) || !peer.isAlive()
                || entity.distanceToSqr(peer) > NUZZLE_SIGHT * NUZZLE_SIGHT || Senses.sight(entity, peer, null) != Sight.Line.CLEAR
                || !unafraidOf(peer) || !Bonds.comfortFamily(entity, peer) || !peer.family().atHome()
                || !entity.family().sharesHome(peer) || peer.isPassenger() || peer.holdsExclusiveMove()) return null;
        return peer;
    }

    private boolean beginWelcome(UUID peerId) {
        var peer = welcomePeer(peerId);
        if (peer == null) return false;
        long arrivedAt = entity.component(YukkuriComponents.COMPANION_MEMORY).takeHomecoming(peerId);
        if (arrivedAt < 0) return false;
        boolean young = !entity.family().adult() && Bonds.parentOf(peer, entity);
        float chance = young ? 1 : entity.life().personality().companionshipProbability();
        if (!young && entity.getRandom().nextFloat() >= chance) {
            GameplayLog.event(entity, "family", "welcome home declined member={} chance={} attachment={}", peerId, chance,
                    entity.life().personality().attachment());
            return false;
        }
        if (!begin(Kind.NUZZLE, peer, true, false)) return false;
        GameplayLog.event(entity, "family", "welcome home started member={} cameHomeAgo={} distance={} young={}", peerId,
                level().getGameTime() - arrivedAt, Math.round(entity.distanceTo(peer) * 10) / 10.0, young);
        return true;
    }

    private boolean beginPeerNuzzle(UUID peerId) {
        if (!(level().getEntity(peerId) instanceof YukkuriEntity peer) || visiblePeerRefusal(peer) != null) return false;
        boolean comforting = distressedKinToComfort(peer);
        if (comforting && alreadyComfortedByOther(peer)) return false;
        return begin(Kind.NUZZLE, peer, false, false, comforting);
    }

    private boolean beginDollNuzzle(UUID dollId) {
        if (!(level().getEntity(dollId) instanceof PlacedDollEntity doll) || !doll.isAlive()) return false;
        // Diagnostic line kept for comfort-choice traceability: zero eligible peers when turning to a doll.
        var checked = new ArrayList<String>();
        for (var peer : level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(NUZZLE_SIGHT), p -> p != entity)) {
            if (checked.size() < 8) checked.add(peer.getUUID() + ":" + visiblePeerRefusal(peer));
        }
        GameplayLog.limited(entity, "daily", "companion_choice", 200,
                "companion choice affectionNeed={} checked={} eligible={} asked={} willingnessRoll={} willingnessChance={} accepted={} nuzzleReserved={}",
                affection, checked, 0, null, null, null, false, false);
        return nuzzle(doll);
    }

    private YukkuriEntity inviteNearbyCompanion() {
        var peers = level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(6),
                peer -> peer != entity && visiblePeerRefusal(peer, false) == null);
        if (peers.isEmpty()) return null;
        peers.sort(Comparator.comparingInt((YukkuriEntity peer) -> entity.life().personality().trust(peer.getUUID())).reversed()
                .thenComparingDouble(entity::distanceToSqr));
        return peers.getFirst();
    }

    private boolean beginConstipatedExercise() {
        return begin(Kind.EXERCISE, inEarshot(inviteNearbyCompanion()), false, false);
    }

    private boolean beginLeisure() {
        float song = 2 * entity.species().traits().song();
        Kind kind = !entity.childhood().canExercise() || entity.getRandom().nextFloat() * (song + 1) >= 1 ? Kind.SING : Kind.EXERCISE;
        YukkuriEntity companion = inviteNearbyCompanion();
        if (RumpDancer.may(entity) && !(RumpDancer.shy(entity) && inEarshot(companion) == null) && entity.getRandom().nextDouble()
                < RumpDance.pickChance(RumpDance.weight(RumpDancer.eagerness(entity), entity.species().traits().song()), song + 1)) kind = Kind.DANCE;
        if (kind != Kind.EXERCISE && PresentationFit.troubled(PresentationFit.RULES, entity.getExpressionId())) {
            cooldown = 200;
            GameplayLog.limited(entity, "daily", "leisure_troubled", 200, "leisure declined kind={} face={}", kind, entity.getExpressionId());
            return false;
        }
        return begin(kind, inEarshot(companion), false, false);
    }

    /** Steps committed daily work inside {@link ExecutorGate}. */
    public ExecutorGate.Step tickStep() {
        if (active() && session.companion instanceof PlacedDollEntity && level().getGameTime() % 20 == 0) {
            var friend = eligiblePeer();
            if (friend != null) {
                var interruption = new DollInterruption(friend.getUUID(), session.contactTicks(), level().getGameTime());
                GameplayLog.event(entity, "daily", "doll comfort stopped friend={} contactTicks={} affectionNeed={}",
                        interruption.friend(), interruption.contact(), affection);
                stop();
                interruptedDoll = interruption;
                cooldown = 0;
                return ExecutorGate.Step.DONE;
            }
        }
        tickGoal();
        return active() ? ExecutorGate.Step.RUNNING : ExecutorGate.Step.DONE;
    }

    /** Ends committed daily work from this body's own DailyGoal: stops ONLY this body's navigation, never the peer's. */
    public void endFromGoal() {
        stop();
        entity.motor().cancel(body, "daily_stop");
        SurfaceApproach.halt(entity);
    }

    /** A household member this body sees or hears is bringing a find home: the family welcome gather handles that, not a nuzzle. */
    private boolean treasureArriving() {
        return !level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(16),
                y -> y != entity && y.isAlive() && Bonds.comfortFamily(entity, y)
                        && (y.expedition().treasureHomecoming() || y.treasure().carryingHome())
                        && Senses.perceives(entity, y.getEyePosition(), null, Cue.COMPANION_CALL) != null).isEmpty();
    }
    /** Songs and exercise are shared only with a companion close by; a far friend is for the nuzzle walk. */
    private YukkuriEntity inEarshot(YukkuriEntity companion) { return companion != null && entity.distanceToSqr(companion) <= 36 ? companion : null; }

    private static double nuzzleReach(YukkuriEntity actor, Entity companion) {
        double gap = companion instanceof PlacedDollEntity ? .20 : .10;
        return (actor.getBbWidth() + companion.getBbWidth()) * .5 + gap;
    }

    /** The friend to yield a doll to: most trusted, then nearest among visible trusted peers. */
    private YukkuriEntity eligiblePeer() {
        var peers = level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(NUZZLE_SIGHT),
                peer -> peer != entity && visiblePeerRefusal(peer) == null);
        peers.sort(Comparator.comparingInt((YukkuriEntity peer) -> entity.life().personality().trust(peer.getUUID())).reversed()
                .thenComparingDouble(entity::distanceToSqr));
        return peers.isEmpty() ? null : peers.getFirst();
    }

    private static int approachBudget(YukkuriEntity mover, double distance, double reach) {
        double pace = BodyAbility.of(mover).walkSpeed() * BodyAbility.carrying(mover) * NUZZLE_WALK_SPEED;
        return APPROACH_SLACK + ContactPhase.walkTicks(distance, reach, pace);
    }

    public boolean valid() {
        if (!active()) return false;
        if (session.pair != null && session.pair.complete()) return !session.pair.finished();
        boolean waiting = session.awaitingAnswer();
        if (!permitsPerformance(session.leader, waiting ? null : session.companion, session.kind)) return false;
        boolean leaderDoll = session.kind == Kind.NUZZLE && session.companion instanceof PlacedDollEntity;
        if (!(leaderDoll ? dollAvailable(session.leader, true) : available(session.leader, true, session.kind == Kind.EXERCISE, session.playerInvited))
                || !session.hasTime()) return false;
        // A lost ornament, a wound, a load in the mouth or on the back, or a dark mood ends the dance where it is.
        if (session.kind == Kind.DANCE) {
            if (RumpDancer.facts(session.leader, session.preemptedSumo).never()) return false;
            // The bout it was called away from leaves its face for a moment; once the dance's own face gets through, the usual rule holds.
            if (session.preemptedSumo && RumpDancer.faceFree(session.leader)) session.preemptedSumo = false;
        }
        // M2: singing only happens while relaxed, content or glad; a troubled feeling or fear face ends the song where it stands.
        if (session.kind == Kind.SING && (PresentationFit.troubled(PresentationFit.RULES, session.leader.presentedFace())
                || PresentationFit.troubled(PresentationFit.RULES, session.leader.getExpressionId()))) return false;
        if (session.kind != Kind.SING && session.leader.isPassenger()) return false;
        // An unanswered leisure invitation resolves on the leader's tick, including when its audience disappears.
        if (waiting) return session.leader == entity && (session.kind != Kind.NUZZLE || session.invitationOpen());
        var other = session.companion;
        if (other == null) return true;
        if (other instanceof PlacedDollEntity doll) {
            return doll.isAlive() && !doll.isRemoved() && doll.level() == entity.level() && session.kind == Kind.NUZZLE
                    && !doll.isInWater()
                    && Keepsakes.fond(session.leader, doll.doll())
                    && session.leader.keepsake().comfortEligible(true)
                    && session.leader.distanceToSqr(doll) <= 100
                    && (session.leader.distanceToSqr(doll) <= 4 || Senses.sees(session.leader, doll));
        }
        if (!session.nearby()) return false;
        if (other instanceof YukkuriEntity peer) {
            boolean comfortReceiver = session.kind == Kind.NUZZLE && entity != session.leader;
            // No crowd around one peer: if another body is already in a nuzzle session with it, the second waits or leaves.
            if (entity == session.leader && session.kind == Kind.NUZZLE && session.awaitingAnswer()
                    && peer.dailyLife().active() && peer.dailyLife().session.kind == Kind.NUZZLE) return false;
            // A partner frozen stiff, asleep or seized has no turn of its own to end this: the leader sees it and stops.
            if (entity == session.leader && !Participation.partnerHolds(entity, peer,
                    session.kind == Kind.NUZZLE ? Participation.Kind.COMFORT : Participation.Kind.PLAY, true)) return false;
            return available(entity, true, session.kind == Kind.EXERCISE, session.playerInvited, comfortReceiver)
                    && (session.pair == null || !BehaviorContinuity.emergency(session.leader) && !BehaviorContinuity.emergency(peer))
                    && entity.life().personality().fear((session.leader == entity ? peer : session.leader).getUUID()) < 60;
        }
        return other instanceof Player player && player.isAlive() && session.leader.life().personality().fear(player.getUUID()) < 60;
    }
    /**
     * One motor turn of the whole body toward {@code other}: the look control only tilts the head, so a body left facing away
     * answers with its back to the one it answers. Requested once per missing facing, at the ability's turn rate.
     */
    private boolean turnToFace(Entity other) { return turnToFace(other, Face.FACE_ARRIVED); }
    /** Wait/hold variant: re-aims only past {@code tolerance} (e.g. {@link RumpDance#REAIM}) so a passing peer does not trigger micro-turns. */
    private boolean turnToFace(Entity other, double tolerance) {
        float yaw = SurfaceApproach.yaw(entity.position(), other.position());
        if (Math.abs(Mth.wrapDegrees(yaw - entity.yBodyRot)) <= tolerance) return true;
        if (entity.motor().current() instanceof Face) return false;
        GameplayLog.limited(entity, "daily", "greet_face." + other.getUUID(), 200,
                "greet face turn to={} yaw={} bodyYaw={}", () -> new Object[]{other.getUUID(), Math.round(yaw * 10) / 10.0,
                Math.round(entity.yBodyRot * 10) / 10.0});
        entity.motor().run(body, new Face(yaw));
        return false;
    }
    /**
     * Where the dance leader stands as the dance wants (true) or is still turning (false): its back to its audience (alone, to
     * the way it faced when it began) while it dances, turned back round to them once its shakes are done. An audience that
     * drifts more than {@link RumpDance#REAIM} round it is followed with a new turn. A turn that has not arrived after
     * {@link RumpDance#TURN_WAIT} ticks is given up: the dance goes on, or ends, where the body stands.
     */
    private boolean danceFacing(Session s, Entity audience) {
        boolean done = s.contact >= s.danceTicks;
        float toward = audience != null ? SurfaceApproach.yaw(entity.position(), audience.position()) : s.faceYaw;
        float yaw = done ? toward : RumpDance.presentYaw(toward);
        double tolerance = s.presenting && !done ? RumpDance.REAIM : Face.FACE_ARRIVED;
        boolean arrived = s.turnFailed && !done || Math.abs(Mth.wrapDegrees(yaw - entity.yBodyRot)) <= tolerance;
        if (!arrived && !(entity.motor().current() instanceof Face)) {
            GameplayLog.event(entity, "daily", "dance turn {} yaw={} bodyYaw={}", done ? "back" : "round",
                    Math.round(yaw * 10) / 10.0, Math.round(entity.yBodyRot * 10) / 10.0);
            entity.motor().run(body, new Face(yaw));
        }
        if (!arrived && ++s.turnWait > RumpDance.TURN_WAIT) {
            GameplayLog.event(entity, "daily", "dance turn {} given up after {} ticks", done ? "back" : "round", RumpDance.TURN_WAIT);
            arrived = s.turnFailed = true;
        }
        if (arrived) s.turnWait = 0;
        if (!s.presenting && arrived && !done && !RumpDancer.smileReady(entity)) return false;
        s.presenting = arrived && !done;
        return arrived;
    }
    /** A stand beside the other at its own height, or (a bank over a hollow) a block above or below it. */
    private Vec3 standBeside(Entity other, double distance) {
        var stand = SurfaceApproach.beside(entity, other, distance, LEAN);
        for (double lift = 1; stand == null && lift >= -1; lift -= 2)
            stand = SurfaceApproach.beside(entity, other.position().add(0, lift, 0), distance, at -> Math.abs(at.y - other.getY()) <= LEAN);
        return stand;
    }

    private static PeerRub surveyRub(YukkuriEntity mover, YukkuriEntity anchor, PeerNuzzle mode) {
        var route = mode == PeerNuzzle.LEVEL
                ? SurfaceApproach.contactRoute(mover, anchor, anchor.getY(), yaw -> SideContact.nuzzle(mover, anchor, yaw, 0))
                : SurfaceApproach.contactRoute(mover, anchor, mover.getY(), yaw -> SideContact.nuzzle(mover, anchor, yaw, mover.getY() - anchor.getY()));
        return route == null ? null : new PeerRub(mode, mover, anchor, route);
    }

    private static PeerRub easier(PeerRub first, PeerRub second) {
        return first == null || second != null && second.effort() < first.effort() ? second : first;
    }

    private static PeerRub peerRub(YukkuriEntity leader, YukkuriEntity peer, boolean sameLevel) {
        var level = surveyRub(leader, peer, PeerNuzzle.LEVEL);
        if (level != null && sameLevel) return level;
        level = easier(level, surveyRub(peer, leader, PeerNuzzle.LEVEL));
        var rise = level == null && !sameLevel
                ? easier(surveyRub(leader, peer, PeerNuzzle.RISE), surveyRub(peer, leader, PeerNuzzle.RISE)) : null;
        return switch (PeerNuzzle.choose(level != null, rise != null)) {
            case LEVEL -> level;
            case RISE -> rise;
            case GREET -> new PeerRub(PeerNuzzle.GREET, leader, peer, null);
        };
    }

    private void greetPeer(Session current, YukkuriEntity peer, String greeting, boolean onlyGreeting) {
        if (current.leader != entity) { SurfaceApproach.halt(entity); entity.getLookControl().setLookAt(peer, 30, 30); turnToFace(peer, RumpDance.REAIM); return; }
        var arrival = GreetingStance.approach(entity, peer, NUZZLE_WALK_SPEED, LEAN);
        if (arrival == SurfaceApproach.Result.BLOCKED) {
            if (onlyGreeting) stop();
            else current.greeting = null;
            return;
        }
        if (arrival != SurfaceApproach.Result.ARRIVED || !turnToFace(peer)) return;
        current.greeted = true;
        current.greeting = null;
        entity.social().noteContact(peer);
        entity.social().startGreeting(peer, greeting);
        current.greetHold = 2 * ClipMarkers.of("greet").length() - 1;
    }

    private void greetInstead(Session current, String reason) {
        var peer = (YukkuriEntity)current.companion;
        GameplayLog.event(entity, "daily", "peer rub unavailable partner={} reason={} affectionNeed={}",
                peer.getUUID(), reason, affection);
        if (current.pair != null) stop();
        else current.rub = new PeerRub(PeerNuzzle.GREET, current.leader, peer, null);
    }

    /** Both goals read the same stand. Its mover closes the pose's gap and advances their shared contact clock. */
    private boolean peerContact(Session current, YukkuriEntity other) {
        boolean lead = current.leader == entity;
        var peer = (YukkuriEntity)current.companion;
        if (current.greetHold > 0) {
            SurfaceApproach.halt(entity);
            entity.getLookControl().setLookAt(other, 30, 30);
            turnToFace(other, RumpDance.REAIM);
            if (lead) current.greetHold--;
            else if (current.greetHold == ClipMarkers.of("greet").length()
                    && GreetingStance.inReach(entity, other, LEAN))
                entity.social().answerGreeting(other, "greet", "nuzzle");
            return false;
        }
        if (lead && current.pair == null) current.elapsed++;
        boolean grounded = entity.onGround() && other.onGround();
        boolean sameLevel = ContactStandSearch.sameLevel(entity.getY(), other.getY());
        boolean hopping = entity.motor().current() instanceof Hop || other.motor().current() instanceof Hop;
        var rub = current.rub;
        if (rub != null && rub.mode == PeerNuzzle.GREET) {
            if (current.greeted) stop();
            else if (grounded && !hopping)
                greetPeer(current, other, current.greeting == null ? "nuzzle_out_of_reach" : current.greeting, true);
            return false;
        }
        if (grounded && !hopping && current.greeting != null && (sameLevel || rub != null && rub.mode == PeerNuzzle.RISE)) {
            greetPeer(current, other, current.greeting, false);
            return false;
        }
        if (rub == null || !hopping && (!SurfaceApproach.at(rub.anchor, rub.anchorAt)
                || !ContactStandSearch.sameLevel(rub.anchor.getY(), rub.anchorAt.y))) {
            if (current.pair != null) { stop(); return false; }
            SurfaceApproach.halt(entity);
            if (!lead || !grounded) return false;
            boolean firstRoute = rub == null;
            rub = current.rub = peerRub(entity, peer, sameLevel);
            if (rub.mode == PeerNuzzle.GREET) {
                greetInstead(current, "no_contact_stand");
                return false;
            }
            if (firstRoute) current.approachBudget = Math.max(current.approachBudget,
                    current.elapsed + approachBudget(rub.mover, rub.route.length(), 0));
            GameplayLog.event(entity, "daily", "peer rub approach partner={} mover={} mode={} origin={} stand={} approachTicks={}/{}",
                    peer.getUUID(), rub.mover.getUUID(), rub.mode, rub.mover.position(), rub.route.feet(),
                    current.elapsed, current.approachBudget);
        }
        var feet = rub.route.feet();
        if (!grounded || hopping || !ContactStandSearch.sameLevel(rub.mover.getY(), feet.y)
                || current.pair == null && !SurfaceApproach.at(rub.mover, feet)) {
            if (current.pair != null) { stop(); return false; }
            if (rub.mover != entity) SurfaceApproach.halt(entity);
            else if (SurfaceApproach.moveToContact(entity, rub.route, other, NUZZLE_WALK_SPEED, body) == SurfaceApproach.Result.BLOCKED)
                greetInstead(current, "contact_route_blocked");
            return false;
        }
        SurfaceApproach.halt(entity);
        float yaw = rub.route.yaw();
        Motor.face(entity, yaw);
        if (!aligned(entity, yaw, .0001) || !aligned(other, yaw, .0001)) {
            if (current.pair != null) stop();
            return false;
        }
        if (rub.mover != entity) return false;
        double gap = entity.position().subtract(feet).horizontalDistance();
        if (gap > BodyAbility.of(entity).walkSpeed() + SurfaceApproach.ARRIVAL) {
            if (current.pair != null) stop();
            return false;
        }
        var settlement = SurfaceApproach.settleContact(entity, feet, other, current.pair != null);
        if (settlement == SurfaceApproach.Result.WAITING && current.pair != null && current.pair.waitsForClearance()) {
            current.pair.hold();
            return false;
        }
        if (settlement != SurfaceApproach.Result.ARRIVED) {
            greetInstead(current, "contact_stand_blocked");
            return false;
        }
        if (current.pair == null) {
            current.pair = new PairContact(other, entity, Pose.LEFT, ClipMarkers.of(Pose.LEFT.clip()).length());
            GameplayLog.event(current.leader, "daily", "peer rub started partner={} mode={} lift={} moverAt={} anchorAt={}",
                    peer.getUUID(), rub.mode, Math.abs(entity.getY() - other.getY()), entity.position(), other.position());
        }
        current.pair.publish();
        return true;
    }

    public void tickGoal() {
        if (!valid()) { stop(); return; }
        var current = session;
        if (current.pair != null && current.pair.complete()) return;
        if (current.awaitingAnswer()) {
            if (current.invitationOpen()) {
                current.elapsed++;
                SurfaceApproach.halt(entity);
                entity.getLookControl().setLookAt(current.companion, 30, 30);
                turnToFace(current.companion, RumpDance.REAIM);
                return;
            }
            current.unanswered();
        }
        if (current.kind == Kind.DANCE && current.companion == null && RumpDancer.shy(entity)) {
            Performances.play(entity, "joy.shy_rump", Facts.of(""));
            stop();
            return;
        }
        var other = current.leader == entity ? current.companion : current.leader;
        boolean peerNuzzle = current.kind == Kind.NUZZLE && other instanceof YukkuriEntity;
        if (peerNuzzle) {
            if (!peerContact(current, (YukkuriEntity)other)) return;
        } else if (current.kind == Kind.DANCE && current.leader == entity) {
            // The dance shows the rump: the whole body turns round first and back after, standing still while it turns.
            if (!danceFacing(current, other)) { SurfaceApproach.halt(entity); current.elapsed++; return; }
        } else if (other != null) {
            entity.getLookControl().setLookAt(other, 30, 30);
        }
        if (current.kind == Kind.NUZZLE && (other instanceof Player || other instanceof PlacedDollEntity)) {
            double reach = nuzzleReach(entity, other);
            double lift = Math.abs(entity.getY() - other.getY());
            if (lift > LEAN || entity.position().subtract(other.position()).horizontalDistance() > reach + (lift > PLAYER_LEAN_STEP ? LEAN : 0)) {
                var stand = standBeside(other, reach - .04);
                current.contact = 0;
                if (!current.hasTime() || stand == null
                        || SurfaceApproach.walkResult(entity, stand, other, NUZZLE_WALK_SPEED) == SurfaceApproach.Result.BLOCKED) stop();
                else current.elapsed++;
                return;
            }
            SurfaceApproach.halt(entity);
            if (other instanceof PlacedDollEntity) {
                if (!turnToFace(other)) { current.elapsed++; return; }
            } else {
                Motor.face(entity, SurfaceApproach.yaw(entity.position(), other.position()));
            }
        }
        if (current.kind == Kind.SING || current.kind == Kind.DANCE) SurfaceApproach.halt(entity);
        else entity.getNavigation().stop();
        if (!peerNuzzle && current.leader != entity) return;
        if (current.kind != Kind.NUZZLE) current.elapsed++;
        var leader = current.leader;
        if (!peerNuzzle) current.contact++;
        if (current.contactTicks() == 1) {
            // Breach before speaking so SILENCED_OWNER_ID is set before the song's dialogue key syncs to a walled-off owner.
            if (current.rule != null && leader.pet().ownedBy(current.ruleOwner) && !leader.pet().conscience().breach(current.rule))
                current.ruleOwner = null;
            // The dance is silent: its own faces, and the watchers' answers, carry it. Stay silent if distressed/subdued (S1).
            if (current.kind != Kind.DANCE && calmForLeisureSpeech(leader))
                leader.speak(current.kind == Kind.NUZZLE ? "nuzzle" : current.kind == Kind.SING ? "song" : "exercise");
            if (current.kind == Kind.NUZZLE && current.companion instanceof PlacedDollEntity) {
                if (!Participation.distressed(leader)) Performances.play(leader, "joy.quiet_sit", Facts.of(""));
                leader.keepsake().beat("rub", "nuzzle", "ground", "");
            }
            if (current.rule != null && (current.kind == Kind.SING || current.kind == Kind.DANCE)
                    && leader.life().personality().intelligence() >= 50
                    && !io.github.longshou.mcyukkuri.pet.rules.HumanSight.watching(leader)) {
                // She does not know where her owner is: a quick glance over either shoulder.
                double glance = Math.toRadians(leader.yBodyRot + (leader.getRandom().nextBoolean() ? 75 : -75));
                leader.getLookControl().setLookAt(leader.getX() - Math.sin(glance) * 4, leader.getEyeY(), leader.getZ() + Math.cos(glance) * 4);
                GameplayLog.event(leader, "rules", "sneak peek rule={} intel={}", current.rule.key(), leader.life().personality().intelligence());
            }
        }
        if (current.kind == Kind.SING && current.contact % 20 == 1)
            sendSongNote(current, entity.getX(), entity.getEyeY() + .2, entity.getZ(), .15, .05, .15);
        // The audience answers the singer by how well it knows it: only a calm, healthy listener smiles and emits notes.
        if (current.kind == Kind.SING && current.contact % 40 == 1 && current.companion instanceof YukkuriEntity listener
                && Participation.audience(listener, false)) {
            boolean known = YukkuriWorldData.get(level()).affinity(listener.getUUID(), entity.getUUID()) >= BondLevels.AFFINITY_ACQUAINTED;
            if(known)Performances.play(listener,"joy.meet_peer",Facts.of("audience_cheer"));
            else Performances.play(listener,"neutral.peer_answer",Facts.of("audience_cheer"));
            sendSongNote(current, listener.getX(), listener.getEyeY() + .1, listener.getZ(), .05, .05, .05);
        }
        if (current.kind == Kind.DANCE) {
            if (current.contact == 1) {
                current.show = new RumpShow(leader, current.companion);
                // Routine lane courtesy notices end as the dance begins so its happy face shows from tick 1.
                leader.releaseReaction("yield_pass");
                leader.releaseReaction("yield_way");
                leader.releasePerformance("fear.give_way_notice");
            }
            if (!current.show.shake()) { stop(); return; }
            if (current.show.loosens() && loosened(current)) return;
        }
        // The dance counts one tick past its length: the tick after its last shake turns it back round (danceFacing) first.
        int duration = current.kind == Kind.NUZZLE ? 60 : current.kind == Kind.SING ? 160
                : current.kind == Kind.DANCE ? current.danceTicks + 1 : 280;
        if (peerNuzzle ? !current.pair.complete() : current.contact < duration) return;
        boolean dollCompanion = current.kind == Kind.NUZZLE && current.companion instanceof PlacedDollEntity;
        boolean solemn = current.comforting || current.kind == Kind.NUZZLE && current.companion instanceof YukkuriEntity p && Participation.distressed(p);
        int affectionBefore = current.leader.dailyLife().affection;
        if (current.kind == Kind.DANCE) current.show.finished();
        else complete(current.leader, current.kind, dollCompanion ? 15 : 35, true, solemn);
        if (dollCompanion) {
            current.leader.keepsake().beat("done", "nuzzle_done", "ground",
                    "comfort=" + affectionBefore + "->" + current.leader.dailyLife().affection);
        }
        if (current.kind == Kind.NUZZLE && current.companion instanceof Player player)
            current.leader.pet().care().nuzzled(player);
        if (current.companion != null && !dollCompanion && current.kind == Kind.NUZZLE) {
            current.leader.life().personality().relationshipChanged(current.companion.getUUID(), 3, -2);
        }
        if (current.companion instanceof YukkuriEntity peer) {
            var starter = current.leader;
            var sessionKind = current.kind;
            boolean bonded = !dollCompanion && sessionKind == Kind.NUZZLE;
            peer.peerCues().offer(starter, self -> {
                if (bonded) self.life().personality().relationshipChanged(starter.getUUID(), 3, -2);
                complete(self, sessionKind, 35, false, solemn);
                if (sessionKind == Kind.NUZZLE) self.social().noteContact(starter);
            });
            if (sessionKind == Kind.NUZZLE) {
                starter.social().noteContact(peer);
                // Rubbing cheeks is what a couple and a household do together: each time draws them a little closer.
                var relations = YukkuriWorldData.get((ServerLevel) starter.level());
                relations.relate(starter.getUUID(), peer.getUUID(), NUZZLE_CLOSER);
                relations.relate(peer.getUUID(), starter.getUUID(), NUZZLE_CLOSER);
            }
        }
        if (!peerNuzzle) stop();
    }
    /**
     * A dancer without self-control lets its load go while it shakes (RumpShow.loosens): the real stool drops where it stands (the one
     * involuntary-release path, so the bowel and the hygiene pay for it) and the dance ends there. True when it did.
     */
    private boolean loosened(Session current) {
        var dancer = current.leader;
        int control = dancer.life().personality().selfControl();
        float bowel = dancer.life().bowel();
        double chance = current.show.loosenChance();
        if (!dancer.life().involuntaryRelease("rump_dance", true)) return false;
        GameplayLog.event(dancer, "daily", "rump dance loosened selfControl={} bowel={} -> {} chance={} contact={}", control,
                Math.round(bowel), Math.round(dancer.life().bowel()), Math.round(chance * 1000) / 1000.0, current.contact);
        stop();
        return true;
    }

    static void complete(YukkuriEntity e, Kind kind, int nuzzleComfort, boolean performed) {
        complete(e, kind, nuzzleComfort, performed, false);
    }
    static void complete(YukkuriEntity e, Kind kind, int nuzzleComfort, boolean performed, boolean solemnComfort) {
        var daily = e.dailyLife();
        int affectionBefore=daily.affection,boredomBefore=daily.boredom;
        float energyBefore=e.life().energy();
        if (kind == Kind.NUZZLE) { daily.comfort(nuzzleComfort); daily.nuzzles++; }
        else if (kind == Kind.SING) { daily.entertained(30); daily.comfort(5); daily.songs++; }
        else if (kind == Kind.DANCE) { daily.entertained(30); daily.comfort(5); if (performed) e.life().spendEnergy(2); }
        else { daily.entertained(30); daily.exercises++; e.life().finishExercise(); }
        e.mind().felt(kind == Kind.NUZZLE ? EmotionEvent.NUZZLED : EmotionEvent.LEISURE_COMPLETED);
        // Only show a happy completion smile and line when calm and not comforting a distressed kin (no beaming over grief/fright).
        if (!solemnComfort && calmForLeisureSpeech(e) && Performances.play(e, "joy.play_content", Facts.of("")))
            e.speakCue(kind == Kind.NUZZLE ? "nuzzle_done" : "leisure_done");
        GameplayLog.limited(e,"daily","completed."+kind,1200,
                "session result kind={} performed={} affectionNeed={} -> {} boredom={} -> {} energy={} -> {} exerciseReliefTicks={}",
                kind,performed,affectionBefore,daily.affection,boredomBefore,daily.boredom,energyBefore,e.life().energy(),e.life().exerciseReliefTicks());
    }

    private static boolean calmForLeisureSpeech(YukkuriEntity e) {
        if (Participation.distressed(e) || e.isPanicking() || e.body().weak()
                || e.body().condition().needsPainExpression() || e.life().spicyTicks() > 0) return false;
        if (!e.life().isSleeping() && e.life().weakness() >= YukkuriLife.WEAKNESS_WARNING) return false;
        String face = e.getExpressionId();
        return FaceRules.valence(face) >= 0 && !"pursed".equals(face);
    }
    /** Sends the normal singer/audience NOTE particle to everyone except the owner currently kept behind a wall during a forbidden song. */
    private void sendSongNote(Session current, double x, double y, double z, double ox, double oy, double oz) {
        var serverLevel = level();
        if (current.rule != HouseRule.NO_SINGING) {
            serverLevel.sendParticles(ParticleTypes.NOTE, x, y, z, 1, ox, oy, oz, 0);
            return;
        }
        var conscience = current.leader.pet().conscience();
        for (ServerPlayer player : serverLevel.players()) {
            if (conscience.hidesSongFrom(player)) continue;
            serverLevel.sendParticles(player, ParticleTypes.NOTE, false, x, y, z, 1, ox, oy, oz, 0);
        }
    }

    public void stop() { stop(true); }
    private void stop(boolean log) {
        var current = session;
        if (current == null || current.ended) return;
        current.ended = true;
        if (current.kind == Kind.SING) current.leader.setSilencedOwner(-1);
        interruptedDoll = null;
        int shown = current.pair == null ? current.contact : current.pair.release();
        if(log)GameplayLog.limited(current.leader,"daily","stopped."+current.kind,1200,
                "session stopped kind={} companion={} elapsed={} contactTicks={}",
                current.kind,current.companion==null?null:current.companion.getUUID(),current.elapsed,shown);
        if (current.companion != null && !(current.companion instanceof PlacedDollEntity)) current.leader.life().personality().releaseRelation(current.companion.getUUID());
        boolean unanswered = current.kind == Kind.NUZZLE && current.contactTicks() == 0
                && (current.rub == null || current.rub.mode != PeerNuzzle.GREET);
        current.leader.dailyLife().session = null;
        if (unanswered) current.leader.dailyLife().cooldown = INTERRUPTED_COOLDOWN;
        if (current.leader != entity) current.leader.drive().urgent();
        if (current.companion instanceof YukkuriEntity peer && peer.dailyLife().session == current) {
            peer.life().personality().releaseRelation(current.leader.getUUID());
            peer.dailyLife().session = null;
            if (unanswered) peer.dailyLife().cooldown = INTERRUPTED_COOLDOWN;
            if (peer != entity) peer.drive().urgent();
        }
    }
    public CompoundTag save() {
        var tag = new CompoundTag(); tag.putInt("Affection", affection); tag.putInt("Boredom", boredom);
        tag.putInt("Clock", clock); tag.putInt("Cooldown", cooldown);
        tag.putInt("Nuzzles", nuzzles); tag.putInt("Songs", songs); tag.putInt("Exercises", exercises);
        return tag;
    }
    public void load(CompoundTag tag) {
        stop(false); affection = tag.contains("Affection") ? Math.clamp(tag.getInt("Affection"), 0, 100) : 20;
        boredom = tag.contains("Boredom") ? Math.clamp(tag.getInt("Boredom"), 0, 100) : 20;
        clock = Math.clamp(tag.getInt("Clock"), 0, 199); cooldown = Math.clamp(tag.getInt("Cooldown"), 0, 2400);
        nuzzles = Math.max(0, tag.getInt("Nuzzles")); songs = Math.max(0, tag.getInt("Songs")); exercises = Math.max(0, tag.getInt("Exercises"));
    }
}
