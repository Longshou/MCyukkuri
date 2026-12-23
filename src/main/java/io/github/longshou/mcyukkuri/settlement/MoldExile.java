package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.dialogue.SpeechTurn;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.body.BodySigns;
import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.event.WildEvents;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.mind.Ousting;
import io.github.longshou.mcyukkuri.mind.Ousting.Answer;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.action.Push;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Departure;
import io.github.longshou.mcyukkuri.social.SeveranceVerdict;
import io.github.longshou.mcyukkuri.social.SeveranceVerdict.Verdict;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Residents answer visible mould. The affected individual owns its walk, and leaves only on reaching safe ground outside.
 * <p>The confrontation in beats (docs/FEATURES.md 油霉驱逐), each chosen by the values on both sides: a resident notices the mould
 * with a start ("Mr. Mold...!"); a fond kin sobs an apology, a driver puffs up and warns it off, and a {@link Gate#HARSH} driver
 * shouts and pushes a stranger or detached kin. The sick one first stares, then pleads or protests ({@link Gate#PROTESTS_EXILE}), and
 * walks off with looks back the more attached it is, saying goodbye at the last; a young it leaves behind cries after it. Once
 * outside, the exile grieves its lost home (mind/EmotionCourse) before it comes back to ask again.
 * <p>Both sides keep it in mind: a resident has one {@link Case} per sick housemate, the sick one has its {@link Exile}. A task only acts
 * on them, so whatever cuts it short (hunger, a fright, the baby), the same beat goes on afterwards.
 */
public final class MoldExile extends DriveGoal implements MotorOwner {
    private static final int SIGHT = 6;
    private static final int UNAWARE_RELIEF = 12; // Spots alone lack the fear of catching it.
    private static final int REACTION = 60;
    /** Long enough to hear out the line being said and one asked for before its own. */
    private static final int TURN_WAIT = 2 * SpeechTurn.MAX_WAIT;
    /** Pauses after a resident's beats: the start at the sight, the warning before the scorn, the look after an answer. */
    private static final int NOTICE = 30, SCORN_AFTER = 50, WATCH_HOLD = 80;
    /** An answered sight rests this long before the resident looks at it again: one it lets stay, one it warned off that is still about. */
    private static final int KEPT_REST = 2400, WARNED_REST = 600;
    /** Blocks it keeps walking beyond the home range after the departure is settled, out of sight of the home. */
    private static final int TRUDGE = 6;
    /** How long a harsh driver keeps after one that does not go (ticks). */
    private static final int DRIVE_TICKS = 900;
    /** The gap at which a driver steps aside for the one it sent off. */
    private static final double ASIDE_GAP = 1;
    /** The pace at which a harsh driver goes after one that already walks out: an adult's own is slower than an angry child's. */
    private static final double CHASE = 1.5;
    /** Rings (blocks) round the home centre searched for a stand when the centre itself is held. */
    private static final int HOME_STAND_RINGS = 3;

    private record Home(GlobalPos range, UUID group, BlockPos den, boolean colony) {
        Vec3 centre() { return Vec3.atBottomCenterOf(range.pos()); }
        int radius() { return colony ? SettlementLife.COLONY_HOME_RANGE : SettlementLife.FAMILY_HOME_RANGE; }
        boolean includes(Vec3 at) { return at.subtract(centre()).horizontalDistanceSqr() <= radius() * radius(); }
        /** The same address, whichever of a colony's dens its member sleeps in. */
        boolean sameAs(Home other) { return other != null && colony == other.colony && (colony ? group.equals(other.group) : den.equals(other.den)); }
        /** The way out of a family den leads through its doorway, the range's centre. */
        private boolean indoors(YukkuriEntity subject) {
            var shelter = colony ? null : ShelterBlock.shelter(subject.level(), den);
            return shelter != null && shelter.holds(subject);
        }
        /** The direction out of this home from where {@code subject} is. */
        Vec3 outward(YukkuriEntity subject) {
            var out = subject.position().subtract(centre()).multiply(1, 0, 1);
            return indoors(subject) ? out.scale(-1) : out;
        }
        /** Blocks {@code subject} still has to go to be out; zero or less once it is. */
        double leftToLeave(YukkuriEntity subject) {
            double out = subject.position().subtract(centre()).horizontalDistance();
            return indoors(subject) ? radius() + out : radius() - out;
        }
    }

    /** From the first order to the last appeal: told to go (still at home), away, back to ask, waiting for the answer, going for good, gone. */
    private enum Stage { TOLD, AWAY, RETURNING, AWAITING_REPLY, WITHDRAWING, WITHDREW }

    /** The sick one's memory of being sent away from one address. */
    private static final class Exile {
        final Home home;
        Stage stage;
        /** The resident that told it to go, or turned its appeal away. */
        UUID driver;
        int replyTicks;
        /** Its present walk out has begun: cut short, it goes on where it stopped. */
        boolean walking;
        /** No way was found from here: tried again once it stands somewhere else. */
        BlockPos stuckAt;

        Exile(Home home, Stage stage) {
            this.home = home;
            this.stage = stage;
        }
    }

    /** A resident's beats, in order. {@code WATCH} ends the answer of one that drives nobody off, {@code DRIVE} that of a driver. */
    private enum Beat { SIGHT, ANSWER, WATCH, SCORN, DRIVE, GONE }

    /** One sick housemate as this resident knows it: where it last was, what it decided about it, and the beat it has come to. */
    private static final class Case {
        final UUID subject;
        final Home home;
        /** Where it was last seen or heard. */
        Vec3 at;
        Beat beat = Beat.SIGHT;
        /** Nothing more to do until it is seen (or heard) again: it was not where it last was, or it has been answered. */
        boolean waiting;
        long restUntil;
        /** The stance this round, taken at the sight of it, and the visible tier it was taken at. */
        boolean decided, driving, fond, harsh;
        int tier;
        Verdict verdict;

        Case(UUID subject, Home home, Vec3 at) {
            this.subject = subject;
            this.home = home;
            this.at = at;
        }
    }

    private enum Task { WITNESS, LEAVE, APPEAL, VISIT }

    private final YukkuriEntity entity;
    private final Map<UUID, Case> cases = new HashMap<>();
    private Exile exile;
    private Task task;
    /** The case a WITNESS task acts on. */
    private Case current;
    /** The driver a LEAVE task goes from. */
    private YukkuriEntity peer;
    private Home home;
    private final Departure departure;
    private Vec3 destination;
    private final GoTo.Travel travel = new GoTo.Travel();
    /** Where the case was when the walk after it was aimed; where its last shove ended. */
    private Vec3 aimedAt, shovedAt;
    private int ticks, hold, searched;
    private boolean shoving, trudging, soughtOut;
    private long nextScan, turnExpiresAt;

    public MoldExile(YukkuriEntity entity) {
        super(entity);
        this.entity = entity;
        departure = new Departure(entity);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    public String activity() {
        if (task == null) return null;
        return switch (task) {
            case WITNESS -> destination != null || !current.decided ? null : switch (current.beat) {
                case SIGHT -> Behaviors.MOLD_NOTICE;
                case ANSWER -> hold > 0 ? Behaviors.MOLD_NOTICE : witnessing();
                default -> witnessing();
            };
            case LEAVE -> departure.activity();
            case APPEAL -> exile != null && exile.stage == Stage.AWAITING_REPLY ? Behaviors.MOLD_PLEAD : null;
            case VISIT -> null;
        };
    }

    private String witnessing() {
        return current.fond || current.verdict == Verdict.DRIVE_TEARFUL ? Behaviors.MOLD_SORROW
                : !current.driving ? null : current.harsh && current.beat == Beat.DRIVE ? Behaviors.MOLD_SCORN : Behaviors.MOLD_WARN;
    }

    @Override public String ownerId() { return "mold_exile"; }
    @Override public boolean active() { return task != null; }
    private ServerLevel level() { return (ServerLevel)entity.level(); }

    private Home currentHome() {
        var group = entity.settlement().group();
        var den = entity.habitat().shelter();
        if (group != null && group.kind == SettlementData.Kind.FOREST)
            return new Home(GlobalPos.of(level().dimension(), group.center), group.id, den == null ? null : den.getBlockPos(), true);
        if (den != null && den.owns(entity.getUUID()) && (group == null || group.kind == SettlementData.Kind.FAMILY))
            return new Home(GlobalPos.of(level().dimension(), den.entrance()), group == null ? null : group.id, den.getBlockPos(), false);
        return null;
    }

    private boolean local(Home address) { return address.range().dimension().equals(entity.level().dimension()); }

    private static boolean resident(YukkuriEntity observer, Home address) {
        if (address.colony()) return address.group().equals(observer.settlement().groupId()) && SettlementSociety.accepted(observer);
        var den = observer.habitat().shelter();
        return den != null && address.den().equals(den.getBlockPos()) && den.owns(observer.getUUID());
    }

    private static Home encounterHome(YukkuriEntity subject) {
        var goal = subject.moldExile();
        return goal.task == Task.APPEAL ? goal.home : goal.currentHome();
    }

    private static boolean sees(YukkuriEntity observer, YukkuriEntity subject) {
        return observer.distanceToSqr(subject) <= SIGHT * SIGHT && Senses.sees(observer, subject);
    }

    /** Stage and proximity increase revulsion. Familiarity and the individual's attachment to kin oppose it. */
    private static double aversion(YukkuriEntity observer, YukkuriEntity subject) {
        var personality = observer.life().personality();
        int bond = YukkuriWorldData.get((ServerLevel)observer.level()).affinity(observer.getUUID(), subject.getUUID());
        double closeness = Math.max(0, 1 - observer.distanceTo(subject) / SIGHT);
        int visibleSeverity = switch (BodySigns.moldTier(subject.body().mold())) {
            case 1 -> 2;
            case 2 -> 5;
            case 3 -> 7;
            case 4 -> 8;
            default -> 0;
        };
        double ties = Bonds.careOrMate(observer, subject) ? 12 + .55 * personality.attachment() : 0;
        return 9 * visibleSeverity + 12 * closeness + .18 * (100 - personality.friendliness())
                + .12 * (100 - personality.boldness()) - 38 - .30 * bond - ties
                - (observer.skills().knows(Ability.MOLD_LORE) ? 0 : UNAWARE_RELIEF);
    }

    public static boolean avoids(YukkuriEntity observer, YukkuriEntity subject) {
        if (observer == subject || observer.level().isClientSide || subject.body().mold() == 0 || !sees(observer, subject)) return false;
        var address = encounterHome(subject);
        if (address == null || !resident(observer, address)) return false;
        if (guardian(observer, subject, address)) return SeveranceVerdict.decide(verdictInputs(observer, subject, address)) != Verdict.KEEP;
        return aversion(observer, subject) > 0;
    }

    /** It has left the home it was told to leave. */
    private boolean away() { return exile != null && exile.stage != Stage.TOLD; }

    public boolean exiledFrom(YukkuriEntity resident) {
        return away() && entity.body().mold() > 0 && local(exile.home) && resident(resident, exile.home);
    }

    public boolean allowsAddress(BlockPos pos) {
        return !away() || entity.body().mold() == 0 || !local(exile.home)
                || !pos.equals(exile.home.den()) && !exile.home.includes(Vec3.atBottomCenterOf(pos));
    }

    public boolean eligibleForWelcome(YukkuriEntity resident) {
        return away() && exile.home.colony() && entity.body().mold() == 0 && local(exile.home)
                && !entity.settlement().settlementMember() && resident(resident, exile.home);
    }

    public void welcomed(YukkuriEntity resident) {
        if (away() && exile.home.colony()) readmitted(resident.getUUID());
    }

    public YukkuriEntity reunionPeer() {
        if (!away() || !exile.home.colony() || entity.body().mold() > 0 || !local(exile.home)) return null;
        return nearby().stream().filter(y -> sees(entity, y) && y.settlement().society().canWelcome(entity))
                .min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
    }

    void homeAccepted(ShelterBlockEntity den) {
        if (!away() || exile.home.colony() || !local(exile.home) || !den.getBlockPos().equals(exile.home.den())) return;
        var group = SettlementData.get(level()).group(exile.home.group());
        if (group != null && den.residentIds().stream().anyMatch(id -> !id.equals(entity.getUUID()) && group.role(id) != SettlementData.Role.FREE))
            entity.settlement().join(group);
        readmitted(den.getBlockPos());
    }

    private void readmitted(Object by) {
        GameplayLog.event(entity, "settlement", "mold exile readmitted group={} den={} by={}", exile.home.group(), exile.home.den(), by);
        exile = null;
    }

    private boolean available() {
        return entity.isAlive() && entity.habitat().wildLiver() && !entity.inert() && !entity.body().dying() && !entity.isPassenger()
                && !entity.isPanicking() && !entity.isInWaterOrBubble() && !entity.isOnFire() && !entity.life().isSleeping()
                && !entity.life().hasUrgentNeed() && entity.life().mealTicks() == 0 && !entity.isCommandPlaying()
                && !entity.operations().active() && !entity.family().prioritizesBirth() && !entity.settlement().underway()
                && !WildEvents.reserved(entity);
    }

    private YukkuriEntity healthyParent(YukkuriEntity child, Home address, YukkuriEntity driver) {
        var id = entity.getUUID().equals(child.family().mother()) ? child.family().father() : child.family().mother();
        if (id != null && level().getEntity(id) instanceof YukkuriEntity other && other.isAlive() && !other.body().dying()
                && other.body().mold() == 0 && resident(other, address) && Bonds.parentOf(other, child)
                && child.distanceToSqr(other) <= 12 * 12 && (other == driver || Senses.sees(entity, other)) && (child.getVehicle() == other || !child.isPassenger())) return other;
        return null;
    }

    private List<YukkuriEntity> dependants() {
        return level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(24),
                child -> child.isAlive() && child.childhood().shouldStayWithParents() && Bonds.parentOf(entity, child));
    }

    private static boolean guardian(YukkuriEntity parent, YukkuriEntity child, Home address) {
        return !child.family().adult() && parent.isAlive() && !parent.body().dying() && parent.body().mold() == 0
                && Bonds.parentOf(parent, child) && resident(parent, address) && parent.distanceToSqr(child) <= 12 * 12 && (child.getVehicle() == parent || Senses.sees(parent, child));
    }

    private List<YukkuriEntity> guardians(Home address) {
        if (entity.family().adult()) return List.of();
        return level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(12), y -> guardian(y, entity, address));
    }

    /** Parents to sever when a driven child exits home: those who know of its mould, or see it leave. */
    private List<YukkuriEntity> partedParents(Home address) {
        if (entity.family().adult()) return List.of();
        var parents = new ArrayList<YukkuriEntity>(2);
        for (var id : new UUID[] { entity.family().mother(), entity.family().father() }) {
            if (id == null || !(level().getEntity(id) instanceof YukkuriEntity parent) || parents.contains(parent)) continue;
            boolean knew = parent == peer || parent.moldExile().cases.containsKey(entity.getUUID()) || guardian(parent, entity, address);
            if (knew && parent.isAlive() && !parent.body().dying() && parent.body().mold() == 0
                    && Bonds.parentOf(parent, entity) && resident(parent, address))
                parents.add(parent);
        }
        return parents;
    }

    private static List<YukkuriEntity> siblings(YukkuriEntity child, Home address) {
        return child.level().getEntitiesOfClass(YukkuriEntity.class, child.getBoundingBox().inflate(12), other ->
                other.isAlive() && !other.body().dying() && other.body().mold() == 0 && resident(other, address) && WildEvents.siblings(child, other));
    }

    private static SeveranceVerdict.Inputs verdictInputs(YukkuriEntity parent, YukkuriEntity child, Home address) {
        int bond = YukkuriWorldData.get((ServerLevel)parent.level()).affinity(parent.getUUID(), child.getUUID());
        return new SeveranceVerdict.Inputs(parent.life().personality().temperament(),
                SeveranceVerdict.mold(BodySigns.moldTier(child.body().mold()), parent.skills().knows(Ability.MOLD_LORE)), bond,
                !siblings(child, address).isEmpty(), SeveranceVerdict.Cause.MOLD);
    }

    /** Why {@code by} cannot send this one off now, or null when it can. */
    private String objection(Home address, YukkuriEntity by) {
        if (entity.isVehicle() || dependants().stream().anyMatch(child -> healthyParent(child, address, by) == null)) return "dependent_or_carry";
        var parents = guardians(address);
        // Its parents are to say, not a stranger; the word of a parent that sent it off holds when that parent no longer watches it go.
        if (!parents.isEmpty() && !Bonds.parentOf(by, entity)) return "not_guardian";
        return parents.stream().anyMatch(parent -> SeveranceVerdict.decide(verdictInputs(parent, entity, address)) == Verdict.KEEP)
                ? "parent_keeps" : null;
    }

    private boolean canLeave(Home address, YukkuriEntity by) {
        String reason = objection(address, by);
        if (reason == null) return true;
        GameplayLog.limited(entity, "settlement", "mold_exile." + reason, 200,
                "mold exile deferred reason={} witness={} den={}", reason, by.getUUID(), address.den());
        return false;
    }

    /** A driving guardian leaves ordinary care to the others. A sick parent does the same when a healthy parent stays. */
    public boolean leavesCareToResident(YukkuriEntity child) {
        if (entity.body().mold() == 0) {
            var known = cases.get(child.getUUID());
            var ordered = child.moldExile().exile;
            return known != null && known.driving && known.verdict != null && ordered != null && ordered.stage == Stage.TOLD;
        }
        return exile != null && local(exile.home) && child.childhood().shouldStayWithParents() && healthyParent(child, exile.home, driver()) != null;
    }

    /** Pure admission check: never mutates the task, a case or the exile. */
    @Override protected boolean eligible() {
        if (!available() || !entity.onGround()) return false;
        return task != null || level().getGameTime() >= nextScan && peekOffer() != null;
    }

    private Desire peekOffer() {
        if (owesLeaving())
            return Desire.offer("settlement", "mold_leave", exile.driver, 95, 0, Tier.URGENT,
                    () -> List.of(entity.blockPosition()), () -> "leave");
        var owed = owedAnswer();
        if (owed != null) {
            boolean urgent = urgent(owed);
            return Desire.offer("settlement", "mold_witness", owed.subject, urgent ? 93 : 60, 0, urgent ? Tier.URGENT : Tier.ORDINARY,
                    () -> List.of(entity.blockPosition()), () -> "witness " + owed.beat);
        }
        return peekExileTask();
    }

    private YukkuriEntity driver() {
        return exile != null && exile.driver != null && level().getEntity(exile.driver) instanceof YukkuriEntity y && y.isAlive() ? y : null;
    }

    /** Told to go and not out yet, with nobody holding it back: it owes the walk until then. */
    private boolean owesLeaving() {
        if (exile == null || exile.stage != Stage.TOLD || entity.body().mold() == 0 || stuck() || !exile.home.sameAs(currentHome())) return false;
        var by = driver();
        return by != null && canLeave(exile.home, by);
    }

    /** The sick housemate this resident has to answer next: one it sees for the first time, or one it already knows of. */
    private Case owedAnswer() {
        if (entity.body().mold() != 0 || !entity.family().adult() || currentHome() == null) return null;
        var owed = new ArrayList<Case>();
        for (var known : cases.values()) if (due(known)) owed.add(known);
        for (var y : nearby()) if (!cases.containsKey(y.getUUID()) && canNotice(y)) owed.add(new Case(y.getUUID(), encounterHome(y), y.position()));
        return owed.stream().max(Comparator.comparing(this::urgent).thenComparing(c -> -entity.position().distanceToSqr(c.at))).orElse(null);
    }

    private YukkuriEntity subject(Case known) {
        return level().getEntity(known.subject) instanceof YukkuriEntity y && y.isAlive() ? y : null;
    }

    private boolean due(Case known) {
        if (!resident(entity, known.home)) return false;
        var subject = subject(known);
        if (subject == null || !Senses.sees(entity, subject)) return !known.waiting && known.beat != Beat.GONE;
        return subject.body().mold() > 0 && known.home.sameAs(encounterHome(subject)) && known.home.includes(subject.position())
                && (level().getGameTime() >= known.restUntil || BodySigns.moldTier(subject.body().mold()) > known.tier);
    }

    /** What it has seen or what concerns its own kin comes before its work; a stranger only heard of does if it is loathed. */
    private boolean urgent(Case known) {
        return known.decided || !(level().getEntity(known.subject) instanceof YukkuriEntity y)
                || Bonds.careOrMate(entity, y) || aversion(entity, y) > 0;
    }

    /** Here no way was found: the same try waits until it stands somewhere else. */
    private boolean stuck() { return exile.stuckAt != null && exile.stuckAt.distSqr(entity.blockPosition()) < 4; }

    private Desire peekExileTask() {
        if (!away() || !local(exile.home) || stuck()) return null;
        var address = exile.home;
        boolean sick = entity.body().mold() > 0;
        if (sick) {
            if (exile.stage == Stage.WITHDREW || exile.stage == Stage.AWAY && entity.mind().feeling().stricken()) return null;
            if (exile.stage == Stage.AWAITING_REPLY || exile.stage == Stage.WITHDRAWING)
                return Desire.offer("settlement", exile.stage == Stage.AWAITING_REPLY ? "mold_appeal" : "mold_leave",
                        address.den(), exile.stage == Stage.WITHDRAWING ? 95 : 55, 0,
                        exile.stage == Stage.WITHDRAWING ? Tier.URGENT : Tier.ORDINARY,
                        () -> List.of(entity.blockPosition()), () -> exile.stage.name());
        }
        if (!level().hasChunkAt(address.range().pos())) return null;
        if (!sick && (address.colony() ? reunionPeer() != null : !denStillPresent(address))) return null;
        if (entity.distanceToSqr(address.centre()) > 32 * 32) return null;
        return Desire.offer("settlement", sick ? "mold_appeal" : "mold_visit", address.den(), 55, 0, Tier.ORDINARY,
                () -> List.of(entity.blockPosition()), () -> sick ? "appeal" : "visit");
    }

    @Override protected List<Desire> wants() {
        var held = entity.drive().held();
        if (held != null && held.executor() == this && task != null) return List.of(held.desire());
        long now = level().getGameTime();
        if (!available() || !entity.onGround()) return List.of();
        var offer = peekOffer();
        return offer == null ? List.of() : List.of(offer);
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        long now = level().getGameTime();
        if (now < nextScan) return false;
        nextScan = now + 12;
        if (owesLeaving()) {
            peer = driver();
            return beginTask(Task.LEAVE, exile.home);
        }
        cases.values().removeIf(known -> !resident(entity, known.home) || known.waiting && subject(known) == null);
        var owed = owedAnswer();
        if (owed != null) {
            cases.put(owed.subject, owed);
            current = owed;
            if (owed.beat == Beat.GONE) again(owed, 0); // It came back: a second answer, without the first start.
            owed.waiting = false;
            return beginTask(Task.WITNESS, owed.home);
        }
        return beginExileTask();
    }

    @Override public boolean stillValid() { return continues(); }

    @Override public ExecutorGate.Step advance() {
        stepTask();
        return ExecutorGate.Step.RUNNING;
    }

    @Override public void end(String reason) { haltTask(); }

    private boolean unoccupied(Vec3 stand) {
        return level().getEntitiesOfClass(YukkuriEntity.class, new AABB(stand, stand).inflate(1, 1, 1), y -> y != entity && y.isAlive()).isEmpty();
    }

    private List<YukkuriEntity> nearby() {
        return level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(SIGHT),
                y -> y != entity && y.isAlive() && !y.body().dying());
    }

    private boolean canNotice(YukkuriEntity subject) {
        if (subject.body().mold() == 0 || !sees(entity, subject)) return false;
        var address = encounterHome(subject);
        if (address == null || !resident(entity, address) || !address.includes(subject.position())) return false;
        return guardian(entity, subject, address) || aversion(entity, subject) > 0
                || BodySigns.moldTier(subject.body().mold()) >= 2 && Bonds.careOrMate(entity, subject);
    }

    /** The sick one's own cry about its mould, heard at its home. */
    public void cried() {
        var address = encounterHome(entity);
        if (address != null) spread(entity, address);
    }

    /** What is said aloud about the mould counts like seeing it: a resident that hears it knows from then on where the sick one is. */
    private void spread(YukkuriEntity subject, Home address) {
        for (var listener : inEarshot(address)) if (listener != subject && !sees(listener, subject)) listener.moldExile().heard(subject, address);
    }

    /** The residents of {@code address} who would hear a cry from here. */
    private List<YukkuriEntity> inEarshot(Home address) {
        return Senses.witnesses(level(), entity.getEyePosition(), null, Cue.MOLD_CRY, entity).stream().map(Senses.Witness::body)
                .filter(y -> answersFor(y, address)).toList();
    }

    /** Whether this body has a say in who stays at {@code address}. */
    private static boolean answersFor(YukkuriEntity body, Home address) {
        return body.family().adult() && body.body().mold() == 0 && resident(body, address);
    }

    private void heard(YukkuriEntity subject, Home address) {
        var known = cases.computeIfAbsent(subject.getUUID(), id -> new Case(id, address, subject.position()));
        if (level().getGameTime() < known.restUntil) return;
        if (known.beat == Beat.GONE) again(known, 0);
        known.at = subject.position();
        known.waiting = false;
        GameplayLog.event(entity, "settlement", "mold heard of subject={} at={}", known.subject, GameplayLog.at(known.at));
    }

    /** Whether this body is on its way to answer {@code pleader}: going to look, or taking in the sight. */
    private boolean answering(YukkuriEntity pleader) {
        return task == Task.WITNESS && current.subject.equals(pleader.getUUID()) && current.beat.ordinal() <= Beat.ANSWER.ordinal();
    }

    private boolean beginExileTask() {
        if (!away() || !local(exile.home) || stuck()) return false;
        var address = exile.home;
        boolean sick = entity.body().mold() > 0;
        if (sick) {
            if (exile.stage == Stage.WITHDREW || exile.stage == Stage.AWAY && entity.mind().feeling().stricken()) return false;
            if (exile.stage == Stage.AWAITING_REPLY) return beginTask(Task.APPEAL, address);
            if (exile.stage == Stage.WITHDRAWING) {
                peer = driver();
                return beginTask(Task.LEAVE, address);
            }
        }
        if (!level().hasChunkAt(address.range().pos())) return false;
        if (!sick && (address.colony() ? reunionPeer() != null : !denStillPresent(address))) return false;
        if (entity.distanceToSqr(address.centre()) > 32 * 32) return false;
        beginTask(sick ? Task.APPEAL : Task.VISIT, address);
        destination = homeStand();
        soughtOut = false;
        return true;
    }

    private boolean denStillPresent(Home address) {
        return ShelterBlock.shelter(level(), address.den()) != null;
    }

    private boolean beginTask(Task next, Home address) {
        task = next;
        home = address;
        ticks = hold = searched = 0;
        turnExpiresAt = 0;
        shoving = false;
        destination = aimedAt = shovedAt = null;
        if (task == Task.LEAVE) setOut();
        return true;
    }

    private void setOut() {
        if (exile.walking) {
            // The plea and the answer are already given; a turned-away one only walks on (turnAway does not repeat).
            departure.resume(terms());
            GameplayLog.event(entity, "settlement", "mold exile resumed turned={} witness={} den={}", departure.turned(), exile.driver, home.den());
            return;
        }
        exile.walking = true;
        departure.begin(terms());
        if (peer != null) GameplayLog.event(entity, "settlement", "mold exile {} witness={} stage={} group={} den={} answer={} lookBacks={}",
                exile.stage == Stage.TOLD ? "protest" : "refused return", peer.getUUID(), entity.body().mold(), home.group(), home.den(),
                departure.resists() ? "resist" : departure.pleads() ? "plead" : "silent", departure.lookBacks());
    }

    /** What this leave-taking is from: the home's range, the one who drove it, and what its young see of it. */
    private Departure.Terms terms() {
        boolean repeat = exile.stage != Stage.TOLD;
        return new Departure.Terms("settlement", "mold exile", home.centre(), home.radius(), peer, exile.driver,
                repeat ? .6f : 1f, repeat, !repeat && guardian(peer, entity, home), false, false, "mold_resist", this::youngCry);
    }

    /**
     * Where it walks to ask: the home's centre, or else the nearest dry floor round it that no one stands on and it can route to.
     * The centre itself is a point on a map, not a stand: a resident, a nest or the weather can hold it for the moment.
     */
    private Vec3 homeStand() {
        var centre = home.centre();
        for (int ring = 0; ring <= HOME_STAND_RINGS; ring++) {
            for (int step = 0; step < (ring == 0 ? 1 : 8); step++) {
                double angle = step * Math.PI / 4;
                var stand = SurfaceApproach.restingFloor(entity, centre.add(Math.cos(angle) * ring, 0, Math.sin(angle) * ring));
                if (stand != null && unoccupied(stand) && SurfaceApproach.canApproach(entity, stand)) return stand;
            }
        }
        return null;
    }

    private boolean continues() {
        if (task == null || !available()) return false;
        return switch (task) {
            case WITNESS -> entity.body().mold() == 0 && resident(entity, home);
            case LEAVE -> entity.body().mold() > 0 && exile != null && (exile.stage != Stage.TOLD || home.sameAs(currentHome()));
            case APPEAL -> exile != null && entity.body().mold() > 0;
            case VISIT -> exile != null && entity.body().mold() == 0;
        };
    }

    private void stepTask() {
        // A terminal tick can end this task before the selector clears its running wrapper.
        if (!continues()) return;
        ticks++;
        switch (task) {
            case WITNESS -> witness();
            case LEAVE -> leave();
            case APPEAL -> appeal();
            case VISIT -> visit();
        }
    }

    // ==== the resident's side ====
    private void witness() {
        var subject = subject(current);
        boolean seen = subject != null && Senses.sees(entity, subject);
        if (!seen || !current.decided && !sees(entity, subject)) {
            goAfter(seen ? subject : null);
            return;
        }
        if (destination != null) {
            travel.stop();
            SurfaceApproach.stopWalking(entity);
            destination = null;
        }
        current.at = subject.position();
        entity.getLookControl().setLookAt(subject, 30, 30);
        if (subject.body().mold() == 0) { // Well again.
            cases.remove(current.subject);
            end();
            return;
        }
        if (!home.includes(subject.position())) {
            current.beat = Beat.GONE;
            end();
            return;
        }
        int tier = BodySigns.moldTier(subject.body().mold());
        if (!current.decided || tier != current.tier) decide(subject, tier);
        if (hold > 0) hold--;
        if (current.driving && current.beat.ordinal() > Beat.ANSWER.ordinal()) {
            String objection = subject.moldExile().objection(home, entity);
            if (objection == null) subject.moldExile().told(entity, home);
            else if (!objection.equals("dependent_or_carry")) again(current, KEPT_REST); // Another parent lets it stay, or the parents are to say.
        }
        if (current.driving && subject.moldExile().walksOut()) letPass(subject);
        if (current.waiting) end();
        else if (current.beat == Beat.DRIVE) drive(subject);
        else if (hold == 0) switch (current.beat) {
            case SIGHT -> act(this::startle, Beat.ANSWER, NOTICE);
            case ANSWER -> act(() -> answer(subject), !current.driving ? Beat.WATCH : current.harsh && current.verdict != Verdict.DRIVE_TEARFUL
                    ? Beat.SCORN : Beat.DRIVE, current.harsh ? SCORN_AFTER : WATCH_HOLD);
            case SCORN -> {
                if (current.verdict == null) act(this::scorn, Beat.DRIVE, 0);
                // A cold parent says nothing more: it waits for its own warning to end, not for a turn to speak.
                else if (level().getGameTime() >= entity.speechEnd()) {
                    scorn();
                    current.beat = Beat.DRIVE;
                }
            }
            default -> { again(current, KEPT_REST); end(); }
        }
    }

    /** It has been answered: once {@code rest} is over and it is seen about, the resident judges and answers it anew. */
    private void again(Case known, int rest) {
        known.beat = Beat.ANSWER;
        known.decided = false;
        known.waiting = true;
        known.restUntil = level().getGameTime() + rest;
    }

    /** It is not in view, or only heard of: the resident goes to where it last was, and lets it be when it is not there. */
    private void goAfter(YukkuriEntity seen) {
        if (seen != null) current.at = seen.position();
        entity.getLookControl().setLookAt(current.at.x, current.at.y + entity.getBbHeight() * .5, current.at.z, 30, 30);
        if (entity.motor().current() instanceof Push) return;
        if (aimedAt == null || aimedAt.distanceToSqr(current.at) > .25) {
            aimedAt = current.at;
            destination = SurfaceApproach.beside(entity, current.at, entity.getBbWidth() + .1, at -> true);
        }
        var outcome = walk();
        if (outcome == SurfaceApproach.Result.MOVING || outcome == SurfaceApproach.Result.ARRIVED && ++searched <= NOTICE) return;
        current.waiting = true;
        GameplayLog.event(entity, "settlement", "mold lost sight of subject={} at={} reason={}", current.subject, GameplayLog.at(current.at),
                outcome == SurfaceApproach.Result.BLOCKED ? "unreachable" : "not_there");
        end();
    }

    /** The walk to {@code destination}; one that is only interrupted goes on. */
    private SurfaceApproach.Result walk() {
        var stand = destination;
        return stand == null ? SurfaceApproach.Result.BLOCKED
                : switch (travel.tick("mold_walk", entity, stand, 1, () -> SurfaceApproach.arrived(entity, stand))) {
                    case DONE -> SurfaceApproach.Result.ARRIVED;
                    case RUNNING, INTERRUPTED -> SurfaceApproach.Result.MOVING;
                    default -> SurfaceApproach.Result.BLOCKED;
                };
    }

    /** The stance it takes at the sight, held until the sick one is out, or until it has been answered and is looked at again. */
    private void decide(YukkuriEntity subject, int tier) {
        var t = entity.life().personality().temperament();
        if (tier > current.tier) current.beat = Beat.SIGHT;
        current.tier = tier;
        current.decided = true;
        entity.body().discoverMold("mold_sight");
        current.driving = aversion(entity, subject) > 0;
        current.fond = Bonds.careOrMate(entity, subject) && t.is(Gate.ATTACHED);
        // A harsh witness can drive off a stranger or kin it feels detached from.
        current.harsh = current.driving && t.is(Gate.HARSH) && !(Bonds.careOrMate(entity, subject) && !t.is(Gate.DETACHED));
        current.verdict = null;
        if (guardian(entity, subject, home)) {
            var inputs = verdictInputs(entity, subject, home);
            current.verdict = SeveranceVerdict.decide(inputs);
            GameplayLog.event(entity, "settlement", "mold child verdict child={} verdict={} resolve={} tier={} knows={} bond={} siblings={}",
                    subject.getUUID(), current.verdict, SeveranceVerdict.resolve(inputs), tier, entity.skills().knows(Ability.MOLD_LORE), inputs.bond(), inputs.siblings());
            current.fond = current.verdict == Verdict.KEEP;
            current.driving = current.harsh = !current.fond;
        }
        GameplayLog.event(entity, "settlement", "mold witnessed subject={} stage={} distance={} aversion={} response={} fond={} harsh={}",
                subject.getUUID(), subject.body().mold(), entity.distanceTo(subject), Math.round(aversion(entity, subject)),
                current.driving ? "drive" : "stay", current.fond, current.harsh);
        // A fond kin feels the loss while it still watches: a light grief of its own.
        if (current.fond && current.verdict == null && current.beat == Beat.SIGHT && !subject.moldExile().away())
            entity.mind().feeling().begin(EmotionCourse.Kind.GRIEF, .3f, subject.getUUID(), subject.blockPosition());
    }

    /** One spoken beat: it waits for its turn, and is done once played; one refused for the whole wait is let go. */
    private void act(BooleanSupplier play, Beat next, int pause) {
        if (!inTurn(play)) return;
        current.beat = next;
        hold = pause;
    }

    /** Plays a spoken beat once nobody else is talking; true when it is played, or was refused for the whole wait. */
    private boolean inTurn(BooleanSupplier play) {
        // Its wait for the others starts once its own last line is over.
        if (!entity.quiet()) return false;
        long now = level().getGameTime();
        if (turnExpiresAt == 0) turnExpiresAt = now + TURN_WAIT;
        boolean late = now >= turnExpiresAt;
        if (!late && !entity.speechTurn(Long.MAX_VALUE).speakNow() || !play.getAsBoolean() && !late) return false;
        turnExpiresAt = 0;
        return true;
    }

    /** The start at the sight. What it carried drops out of its mouth. */
    private boolean startle() {
        entity.component(YukkuriComponents.MOUTH).spitForAlarm("mold_sight");
        return Performances.play(entity, "fear.mold_notice", Facts.of(entity.skills().knows(Ability.MOLD_LORE) ? "mold_notice" : "mold_notice_unaware"));
    }

    /** The witness's answer to what it saw: a fond kin's sobbed apology, a driver's warning, or a wary watch. */
    private boolean answer(YukkuriEntity subject) {
        entity.component(YukkuriComponents.MOUTH).spitForAlarm("mold_answer");
        boolean knows = entity.skills().knows(Ability.MOLD_LORE);
        String line = "";
        boolean played;
        if (current.verdict == Verdict.KEEP || current.verdict == Verdict.DRIVE_TEARFUL || current.fond && knows) {
            played = Performances.play(entity, "sad.exile_watch_fond", Facts.of(""));
            line = current.verdict == Verdict.KEEP ? "keep_child" : current.verdict == Verdict.DRIVE_TEARFUL ? "drive_child_tearful"
                    : ReactionSpeech.moldSorrow(Bonds.eitherMate(entity, subject) && !Bonds.directParentChild(entity, subject), youngToProtect(subject));
        } else if (current.fond) played = Performances.play(entity, "sad.exile_watch_droop", Facts.of(""));
        else if (current.driving) {
            played = Performances.play(entity, "anger.mold_drive_puff", Facts.of(""));
            line = knows ? "mold_warn" : "mold_shun_unaware";
        } else played = Performances.play(entity, "sad.exile_watch_plain", Facts.of(""));
        if (!played) return false;
        if (current.verdict == Verdict.KEEP) subject.moldExile().kept();
        var address = home;
        if (!line.isEmpty()) entity.speakResolved(line, spoken -> { if (spoken) spread(subject, address); });
        return true;
    }

    /** "Mouldy thing, get out" is for strangers: a cold parent driving its own child only glares and keeps the warning. */
    private boolean scorn() {
        if (!Performances.play(entity, "anger.mold_scorn", Facts.of(""))) return false;
        if (current.verdict == null && entity.skills().knows(Ability.MOLD_LORE)) entity.speakCue("mold_scorn");
        return true;
    }

    /** Whether a healthy young one of its own care stands near: only then is "the little one would get sick too" its reason. */
    private boolean youngToProtect(YukkuriEntity subject) {
        return !level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(2 * SIGHT),
                y -> y != entity && y != subject && y.isAlive() && y.body().mold() == 0 && y.childhood().shouldStayWithParents()
                        && Bonds.careKin(entity, y)).isEmpty();
    }

    /** One push action follows the sick one and shoves it until it is out of the home range. One that ended short is not repeated on the
     *  same spot: the sick one has to have moved on first. */
    private void drive(YukkuriEntity subject) {
        if (entity.motor().current() instanceof Push) {
            shoving = true;
            return;
        }
        if (shoving) {
            shoving = false;
            shovedAt = subject.position();
        }
        if (current.harsh && hold > 0) return;
        if (canPush(subject)) {
            travel.stop();
            SurfaceApproach.stopWalking(entity);
            var address = home;
            if (entity.motor().run(this, new Push(subject, () -> address.leftToLeave(subject)))) {
                if (current.verdict == Verdict.DRIVE_TEARFUL) Performances.play(entity, "sad.exile_push_child_cry", Facts.of(""));
                GameplayLog.event(entity, "settlement", "mold exile push subject={} harsh={}", subject.getUUID(), current.harsh);
            }
            return;
        }
        if (hold > 0) return;
        if (!current.harsh || ticks >= DRIVE_TICKS) {
            again(current, WARNED_REST);
            end();
            return;
        }
        // A harsh one, having shouted, goes right up to shove it out; the others push only one already within reach.
        // It comes up on the home side of the sick one, so its shove points out of the home.
        double spacing = (entity.getBbWidth() + subject.getBbWidth()) * .5 + .1;
        var stand = SurfaceApproach.beside(entity, subject, spacing, ContactGeometry.GRAB_HEIGHT, Double.POSITIVE_INFINITY,
                at -> ContactGeometry.inMouthReach(entity, at, subject) && dryOutwardStep(subject, at) && SurfaceApproach.roomAt(entity, at, subject));
        if (stand != null && travel.admits(entity, stand))
            travel.tick("mold_drive", entity, stand, subject.moldExile().walksOut() ? CHASE : 1, () -> SurfaceApproach.arrived(entity, stand), subject);
    }

    /** It has told the sick one to go and stands on its way out, in the doorway for one: it steps aside, and shoves it on once it has come by. */
    private void letPass(YukkuriEntity subject) {
        Vec3 out = home.outward(subject).normalize(), from = subject.position();
        double along = entity.position().subtract(from).dot(out), width = (entity.getBbWidth() + subject.getBbWidth()) * .5;
        Predicate<Vec3> aside = at -> at.subtract(from).multiply(1, 0, 1).cross(out).length() >= width;
        if (along > 0 && along < width + ASIDE_GAP && !aside.test(entity.position()))
            Encounter.makeRoom(entity, subject, entity.position(), out, aside);
    }

    private boolean canPush(YukkuriEntity subject) {
        return subject.moldExile().objection(home, entity) == null
                && (shovedAt == null || subject.position().distanceToSqr(shovedAt) >= 1) && subject.onGround()
                && !subject.isPassenger() && !subject.isVehicle() && !subject.operations().active()
                && ContactGeometry.inMouthReach(entity, subject) && dryOutwardStep(subject, entity.position());
    }

    private boolean dryOutwardStep(YukkuriEntity subject, Vec3 from) {
        Vec3 away = subject.position().subtract(from).multiply(1, 0, 1).normalize();
        Vec3 at = subject.position().add(away.scale(subject.getBbWidth()));
        return away.lengthSqr() > 0 && away.dot(home.outward(subject)) >= 0 && SurfaceApproach.stands(subject, at)
                && SurfaceApproach.dryStep(subject, subject.position(), at);
    }

    // ==== the sick one's side ====
    /** A resident drives it off to its face. From then on it owes the leaving, whatever comes between, until it is out, kept or well. */
    private void told(YukkuriEntity by, Home address) {
        if (!Senses.awake(entity)) return;
        if (exile == null || exile.stage == Stage.TOLD && !exile.home.sameAs(address)) {
            if (address.sameAs(currentHome())) exile = new Exile(address, Stage.TOLD);
            else return;
        }
        if (exile.stage == Stage.TOLD) {
            var before = driver();
            if (before == null || before != by && objection(address, before) != null && objection(address, by) == null) exile.driver = by.getUUID();
        } else if (task == Task.APPEAL) exile.driver = by.getUUID();
    }

    /** It has turned to go and walks out. */
    private boolean walksOut() { return task == Task.LEAVE && departure.turned(); }

    /** It is well again, or a parent lets it stay after all: the order to go is void. */
    public void kept() {
        if (exile != null && exile.stage == Stage.TOLD) exile = null;
    }

    private void leave() {
        switch (departure.tick()) {
            case RUNNING -> {}
            case FAILED -> fail(departure.failure());
            case OUT -> {
                if (trudging || exile.stage == Stage.TOLD && !canLeave(home, peer)) end();
                else completeLeave();
            }
        }
    }

    /** It turns to go, and any young it must leave behind cry after it. */
    private void youngCry(Answer answer) {
        if (exile.stage != Stage.TOLD) return;
        for (var child : entity.family().adult() ? dependants() : siblings(entity, home)) {
            String missed = child.distanceToSqr(entity) > 12 * 12 ? "out_of_range"
                    : !child.hasLineOfSight(entity) ? "out_of_sight" : null;
            if (missed != null) {
                GameplayLog.event(child, "family", "mold exile child missed departure parent={} reason={}", entity.getUUID(), missed);
                continue;
            }
            Performances.play(child, "sad.exile_child_cry", Facts.of("mold_child_cry"));
            child.mind().feeling().begin(EmotionCourse.Kind.PARTING, .5f, entity.getUUID(), entity.blockPosition());
            GameplayLog.event(child, "family", "mold exile child cries parent={}", entity.getUUID());
        }
    }

    private void completeLeave() {
        boolean first = exile.stage == Stage.TOLD;
        UUID witness = exile.driver;
        exile.walking = false;
        if (first) {
            for (var child : dependants()) {
                var parent = healthyParent(child, home, peer);
                GameplayLog.event(entity, "family", "mold exile child stays child={} healthy_parent={} child_home={}",
                        child.getUUID(), parent.getUUID(), child.life().homeStand());
            }
            // Only one that begged on the spot comes back to ask again.
            exile.stage = departure.answer() == Answer.CURSE || !departure.pleads() ? Stage.WITHDREW : Stage.AWAY;
            exile.driver = null;
            for (var parent : partedParents(home))
                Departure.parted(parent, entity, SeveranceVerdict.decide(verdictInputs(parent, entity, home)), "child_exiled");
            entity.habitat().release();
            entity.life().releaseHome();
            entity.settlement().exile();
            GameplayLog.event(entity, "settlement", "mold exile departed scope={} group={} den={} at={} witness={} stage={}",
                    home.colony() ? "colony" : "family", home.group(), home.den(), entity.blockPosition(), witness, entity.body().mold());
            // The departure is settled; it walks on out of the home's sight before it feels the loss (end).
            trudging = true;
            departure.extend(TRUDGE);
            return;
        }
        exile.stage = Stage.WITHDREW;
        departure.feltLoss();
        GameplayLog.event(entity, "settlement", "mold exile withdrew {} witness={} stage={}",
                witness == null ? "without answer" : "after refusal", witness, entity.body().mold());
        headHome();
        end();
    }

    /** Outside, out of the home's sight, it feels the loss and looks for a home at once. */
    private void headHome() {
        if (trudging) {
            trudging = false;
            departure.feltLoss();
        }
        entity.habitat().seekHomeNow();
    }

    private boolean arrivedAtHome() {
        var outcome = walk();
        if (outcome == SurfaceApproach.Result.BLOCKED) fail("visit_blocked");
        return outcome == SurfaceApproach.Result.ARRIVED;
    }

    private void visit() {
        if (home.colony() && reunionPeer() != null) {
            end();
            return;
        }
        if (!arrivedAtHome()) return;
        var den = home.colony() ? null : ShelterBlock.shelter(level(), home.den());
        if (den != null && entity.habitat().choose(den)) end();
        else fail("no_admission");
    }

    /** Ask once at the first driver or the entrance. At an empty entrance, leave time for a resident to answer. */
    private void appeal() {
        if (exile.stage == Stage.AWAY) {
            exile.stage = Stage.RETURNING;
            Performances.play(entity, "sad.exile_appeal", Facts.of(""));
            GameplayLog.event(entity, "settlement", "mold exile appeals group={} den={} stage={}", home.group(), home.den(), entity.body().mold());
        }
        if (exile.stage == Stage.RETURNING) {
            if (exile.driver == null && (!arrivedAtHome() || goesOnToResident()) || !inTurn(this::pleadToReturn)) return;
            exile.stage = Stage.AWAITING_REPLY;
            exile.replyTicks = REACTION;
        }
        if (exile.driver == null && exile.replyTicks > 0) {
            // It waits for as long as someone who heard it is still coming to look.
            if (level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(Cue.MOLD_CRY.loudness * 2),
                    y -> y != entity && y.isAlive() && y.moldExile().answering(entity)).isEmpty()) exile.replyTicks--;
            return;
        }
        // Going is offered anew, as urgent as the first time: as part of the plea a housemate's nuzzle would come before it.
        exile.stage = Stage.WITHDRAWING;
        end();
    }

    /** With nobody in earshot where the home is, it goes on, once, to a resident it sees about the home from there. */
    private boolean goesOnToResident() {
        if (soughtOut) return false;
        soughtOut = true;
        if (!inEarshot(home).isEmpty()) return false;
        var seen = level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(home.radius()),
                        y -> y != entity && answersFor(y, home) && !y.life().isSleeping() && home.includes(y.position()) && Senses.sees(entity, y))
                .stream().min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
        var stand = seen == null ? null : SurfaceApproach.beside(entity, seen.position(), entity.getBbWidth() + 1, at -> true);
        if (stand == null) return false;
        destination = stand;
        GameplayLog.event(entity, "settlement", "mold exile goes on to resident={} at={}", seen.getUUID(), GameplayLog.at(seen.position()));
        return true;
    }

    private boolean pleadToReturn() {
        if (!Performances.play(entity, "sad.exile_return_plea", Facts.of(""))) return false;
        var address = home;
        entity.speakResolved("mold_plea", spoken -> {
            GameplayLog.event(entity, "settlement", "mold exile return plea spoken={}", spoken);
            if (spoken) spread(entity, address);
        });
        return true;
    }

    private void fail(String reason) {
        exile.stuckAt = entity.blockPosition();
        GameplayLog.limited(entity, "settlement", "mold_exile." + reason, 200,
                "mold exile interrupted task={} reason={} group={} den={}", task, reason, home.group(), home.den());
        end();
    }

    private void haltTask() {
        if (task == Task.LEAVE || task == Task.APPEAL || task == Task.VISIT)
            GameplayLog.limited(entity, "settlement", "mold_exile.preempted", 200,
                    "mold exile interrupted task={} reason=preempted group={} den={}", task, home.group(), home.den());
        end();
    }

    private void end() {
        if (task == null) return;
        if (trudging) headHome();
        departure.stop();
        entity.motor().cancel(this, "mold_exile_end");
        travel.stop();
        SurfaceApproach.stopWalking(entity);
        task = null;
        current = null;
        peer = null;
        home = null;
        destination = null;
    }

    void save(CompoundTag tag) {
        if (exile == null) return;
        var memory = new CompoundTag();
        var address = exile.home;
        FamilyData.putPosition(memory, "Range", address.range());
        if (address.group() != null) memory.putUUID("Group", address.group());
        if (address.den() != null) memory.putLong("Den", address.den().asLong());
        memory.putBoolean("Colony", address.colony());
        memory.putString("Stage", exile.stage.name());
        if (exile.stage == Stage.AWAITING_REPLY) memory.putInt("ReplyTicks", exile.replyTicks);
        if (exile.driver != null) memory.putUUID("Driver", exile.driver);
        tag.put("MoldExile", memory);
    }

    void load(CompoundTag tag) {
        exile = null;
        if (!tag.contains("MoldExile")) return;
        var memory = tag.getCompound("MoldExile");
        exile = new Exile(new Home(FamilyData.position(memory, "Range"), memory.hasUUID("Group") ? memory.getUUID("Group") : null,
                memory.contains("Den") ? BlockPos.of(memory.getLong("Den")) : null, memory.getBoolean("Colony")), Stage.valueOf(memory.getString("Stage")));
        if (memory.hasUUID("Driver")) exile.driver = memory.getUUID("Driver");
        exile.replyTicks = memory.getInt("ReplyTicks");
    }
}
