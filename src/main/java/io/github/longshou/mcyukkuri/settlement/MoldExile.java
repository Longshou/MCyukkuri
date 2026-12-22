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
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.body.BodySigns;
import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.entity.Behaviors;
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
import java.util.Objects;
import java.util.UUID;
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
 */
public final class MoldExile extends DriveGoal implements MotorOwner {
    private static final int SIGHT = 6;
    private static final int UNAWARE_RELIEF = 12; // Spots alone lack the fear of catching it.
    private static final int REACTION = 60;
    /** Witness beats: the start at the sight, then the warning, then (harsh ones) the scorn and the push. */
    private static final int NOTICE = 30, SCORN_AFTER = 50, WARN_HOLD = 80, SCORN_HOLD = 150;
    /** Blocks it keeps walking beyond the home range after the departure is settled, out of sight of the home. */
    private static final int TRUDGE = 6;
    // The visit walk limit leaves time to try another dry stand and cover the colony return radius at a crawl.
    private static final int WALK_LIMIT = 900;
    /** Rings (blocks) round the home centre searched for a stand when the centre itself is held. */
    private static final int HOME_STAND_RINGS = 3;

    private record Home(GlobalPos range, UUID group, BlockPos den, boolean colony) {
        Vec3 centre() { return Vec3.atBottomCenterOf(range.pos()); }
        int radius() { return colony ? SettlementLife.COLONY_HOME_RANGE : SettlementLife.FAMILY_HOME_RANGE; }
        boolean includes(Vec3 at) { return at.subtract(centre()).horizontalDistanceSqr() <= radius() * radius(); }
        /** Blocks {@code at} still lies inside this range; zero or less once it is out. */
        double leftToLeave(Vec3 at) { return radius() - at.subtract(centre()).horizontalDistance(); }
    }

    private enum Appeal {
        NONE, RETURNING, AWAITING_REPLY, WITHDRAWING, WITHDREW;

        static Appeal load(CompoundTag memory) {
            if (memory.contains("Appeal")) return valueOf(memory.getString("Appeal"));
            if (memory.getBoolean("Withdrawing")) return WITHDRAWING;
            return memory.getBoolean("Appealed") ? WITHDREW : NONE;
        }
    }
    /** Memory of the former address and its one return appeal. */
    private static final class Exile {
        final Home home;
        Appeal appeal;
        UUID refusedBy;
        int replyTicks;

        Exile(Home home, Appeal appeal) {
            this.home = home;
            this.appeal = appeal;
        }
    }
    private enum Task { HEED, WITNESS, LEAVE, APPEAL, VISIT }
    /** A first departure cut short by a higher need (comfort, a fright): the one who drove it. */
    private record Interrupted(Home home, UUID driver, long until) {}
    /** How long an interrupted departure stays owed: the same span a keeping parent remembers a sight. */
    private static final int RESUME_WINDOW = 2400;

    /** An exile's plea heard without seeing who made it: where it came from and the home it was made at. */
    private record Heard(UUID pleader, Vec3 at, Home home, long until) {}

    private final YukkuriEntity entity;
    private Heard heard;
    private Exile exile;
    private Interrupted interrupted;
    private Task task;
    private YukkuriEntity peer;
    private Home home;
    private final Departure departure;
    private Vec3 destination;
    private int ticks;
    private boolean driving, pushed;
    private long nextScan, nextWitness;
    private UUID lastWitnessed;
    private record Kept(int tier, long until) {}
    private final Map<UUID, Kept> keptChildren = new HashMap<>();
    private BlockPos failedFrom;
    private UUID failedWitness;
    private int failedStage;
    // The beats of this confrontation, decided at its start. Transient.
    private int noticeEnd;
    private boolean fond, harsh, trudging;
    private Verdict childVerdict;
    private long turnExpiresAt;

    public MoldExile(YukkuriEntity entity) {
        super(entity);
        this.entity = entity;
        departure = new Departure(entity);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    public String activity() {
        if (task == null) return null;
        return switch (task) {
            case HEED -> null;
            case WITNESS -> ticks < noticeEnd ? Behaviors.MOLD_NOTICE : fond || childVerdict == Verdict.DRIVE_TEARFUL ? Behaviors.MOLD_SORROW
                    : !driving ? null : harsh && ticks >= noticeEnd + SCORN_AFTER ? Behaviors.MOLD_SCORN : Behaviors.MOLD_WARN;
            case LEAVE -> departure.activity();
            case APPEAL -> exile != null && exile.appeal == Appeal.AWAITING_REPLY ? Behaviors.MOLD_PLEAD : null;
            case VISIT -> null;
        };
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
        if (goal.task == Task.APPEAL) return goal.home;
        return goal.currentHome();
    }

    private static boolean sees(YukkuriEntity observer, YukkuriEntity subject) {
        return observer.distanceToSqr(subject) <= SIGHT * SIGHT && Senses.sees(observer, subject);
    }

    /** Stage and proximity increase revulsion. Familiarity and the individual's attachment to kin oppose it. */
    private static double aversion(YukkuriEntity observer, YukkuriEntity subject) {
        var personality = observer.life().personality();
        int bond = YukkuriWorldData.get((ServerLevel)observer.level()).affinity(observer.getUUID(), subject.getUUID());
        double closeness = 1 - observer.distanceTo(subject) / SIGHT;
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

    public boolean exiledFrom(YukkuriEntity resident) {
        return exile != null && entity.body().mold() > 0 && local(exile.home) && resident(resident, exile.home);
    }

    public boolean allowsAddress(BlockPos pos) {
        return exile == null || entity.body().mold() == 0 || !local(exile.home)
                || !pos.equals(exile.home.den()) && !exile.home.includes(Vec3.atBottomCenterOf(pos));
    }

    public boolean eligibleForWelcome(YukkuriEntity resident) {
        return exile != null && exile.home.colony() && entity.body().mold() == 0 && local(exile.home)
                && !entity.settlement().settlementMember() && resident(resident, exile.home);
    }

    public void welcomed(YukkuriEntity resident) {
        if (exile != null && exile.home.colony()) readmitted(resident.getUUID());
    }

    public YukkuriEntity reunionPeer() {
        if (exile == null || !exile.home.colony() || entity.body().mold() > 0 || !local(exile.home)) return null;
        return nearby().stream().filter(y -> sees(entity, y) && y.settlement().society().canWelcome(entity))
                .min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
    }

    void homeAccepted(ShelterBlockEntity den) {
        if (exile == null || exile.home.colony() || !local(exile.home) || !den.getBlockPos().equals(exile.home.den())) return;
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

    /** Parents to sever when a driven child exits home: those who drove it, already witnessed its mould, or see it leave. */
    private List<YukkuriEntity> partedParents(Home address) {
        if (entity.family().adult()) return List.of();
        var parents = new ArrayList<YukkuriEntity>(2);
        for (var id : new UUID[] { entity.family().mother(), entity.family().father() }) {
            if (id == null || !(level().getEntity(id) instanceof YukkuriEntity parent) || parents.contains(parent)) continue;
            boolean knew = parent == peer || entity.getUUID().equals(parent.moldExile().lastWitnessed)
                    || guardian(parent, entity, address);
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

    private boolean canLeave(Home address, YukkuriEntity by) {
        String reason = null;
        if (entity.isVehicle() || dependants().stream().anyMatch(child -> healthyParent(child, address, by) == null))
            reason = "dependent_or_carry";
        else {
            var parents = guardians(address);
            if (!parents.isEmpty() && !parents.contains(by)) reason = "not_guardian";
            else if (parents.stream().anyMatch(parent -> SeveranceVerdict.decide(verdictInputs(parent, entity, address)) == Verdict.KEEP))
                reason = "parent_keeps";
        }
        if (reason == null) return true;
        GameplayLog.limited(entity, "settlement", "mold_exile." + reason, 200,
                "mold exile deferred reason={} witness={} den={}", reason, by.getUUID(), address.den());
        return false;
    }

    /** A driving guardian leaves ordinary care to the others. A sick parent does the same when a healthy parent stays. */
    public boolean leavesCareToResident(YukkuriEntity child) {
        if (entity.body().mold() == 0) {
            var departing = child.moldExile();
            return departing.task == Task.LEAVE && departing.exile == null && guardian(entity, child, departing.home)
                    && SeveranceVerdict.decide(verdictInputs(entity, child, departing.home)) != Verdict.KEEP;
        }
        var address = exile != null ? exile.home : task == Task.LEAVE ? home : null;
        return address != null && local(address) && child.childhood().shouldStayWithParents() && healthyParent(child, address, peer) != null;
    }

    /** Pure admission check: never mutates task, peer, home, or expired records. */
    @Override protected boolean eligible() {
        long now = level().getGameTime();
        if (!available() || !entity.onGround()) return false;
        if (task != null) return true;
        return now >= nextScan && peekOffer(now) != null;
    }

    private Desire peekOffer(long now) {
        if (canResumeLeave(now))
            return Desire.offer("settlement", "mold_leave", interrupted.driver(), 95, 0, Tier.URGENT,
                    () -> List.of(entity.blockPosition()), () -> "resume_leave");
        if (entity.body().mold() != 0) {
            Home address = exile == null ? currentHome() : null;
            if (address != null && driverForDeparture(address) instanceof YukkuriEntity driver)
                return Desire.offer("settlement", "mold_leave", driver.getUUID(), 95, 0, Tier.URGENT,
                        () -> List.of(entity.blockPosition()), () -> "leave");
        } else if (entity.family().adult() && currentHome() != null) {
            var observed = nearby().stream().filter(this::canNotice).max(Comparator.comparingDouble(y -> aversion(entity, y))).orElse(null);
            if (observed != null) {
                var address = encounterHome(observed);
                boolean urgent = address != null && guardian(entity, observed, address) || aversion(entity, observed) > 0;
                return Desire.offer("settlement", "mold_witness", observed.getUUID(), urgent ? 93 : 60, 0,
                        urgent ? Tier.URGENT : Tier.ORDINARY,
                        () -> List.of(entity.blockPosition()), () -> "witness");
            }
            var pleader = heardPleader();
            if (pleader != null) {
                boolean urgent = aversion(entity, pleader) > 0;
                return Desire.offer("settlement", "mold_witness", pleader.getUUID(), urgent ? 93 : 60, 0,
                        urgent ? Tier.URGENT : Tier.ORDINARY,
                        () -> List.of(entity.blockPosition()), () -> "heard_plea");
            }
        }
        return peekExileTask();
    }

    private boolean canResumeLeave(long now) {
        var cut = interrupted;
        if (cut == null) return false;
        var driver = level().getEntity(cut.driver()) instanceof YukkuriEntity y && y.isAlive() ? y : null;
        return now < cut.until() && exile == null && entity.body().mold() != 0 && cut.home().equals(currentHome())
                && driver != null && canLeave(cut.home(), driver);
    }

    private Desire peekExileTask() {
        if (exile == null || !local(exile.home) || failed(null)) return null;
        var address = exile.home;
        boolean sick = entity.body().mold() > 0;
        if (sick) {
            if (exile.appeal == Appeal.WITHDREW || exile.appeal == Appeal.NONE && entity.mind().feeling().stricken()) return null;
            if (exile.appeal == Appeal.AWAITING_REPLY || exile.appeal == Appeal.WITHDRAWING)
                return Desire.offer("settlement", exile.appeal == Appeal.AWAITING_REPLY ? "mold_appeal" : "mold_leave",
                        address.den(), exile.appeal == Appeal.WITHDRAWING ? 95 : 55, 0,
                        exile.appeal == Appeal.WITHDRAWING ? Tier.URGENT : Tier.ORDINARY,
                        () -> List.of(entity.blockPosition()), () -> exile.appeal.name());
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
        var offer = peekOffer(now);
        return offer == null ? List.of() : List.of(offer);
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        long now = level().getGameTime();
        if (now < nextScan) return false;
        nextScan = now + 12;
        if (resumeLeave(now)) { beginTask(); return true; }
        if (entity.body().mold() != 0) {
            Home address = exile == null ? currentHome() : null;
            if (address != null) {
                peer = driverForDeparture(address);
                if (peer != null) {
                    home = address;
                    task = Task.LEAVE;
                    beginTask();
                    return true;
                }
            }
        } else if (entity.family().adult() && currentHome() != null) {
            var observed = nearby().stream().filter(this::canNotice).max(Comparator.comparingDouble(y -> aversion(entity, y))).orElse(null);
            if (observed != null) {
                task = Task.WITNESS;
                peer = observed;
                home = encounterHome(observed);
                beginTask();
                return true;
            }
            var pleader = heardPleader();
            if (pleader != null) {
                task = Task.HEED;
                peer = pleader;
                home = heard.home();
                beginTask();
                return true;
            }
        }
        if (!beginExileTask()) return false;
        beginTask();
        return true;
    }

    @Override public boolean stillValid() { return continues(); }

    @Override public ExecutorGate.Step advance() {
        stepTask();
        return ExecutorGate.Step.RUNNING;
    }

    @Override public void end(String reason) { haltTask(); }

    /** The departure a higher need cut short goes on where it stopped, while it is still owed: sick, at that home, its driver at hand. */
    private boolean resumeLeave(long now) {
        var cut = interrupted;
        if (cut == null) return false;
        var driver = level().getEntity(cut.driver()) instanceof YukkuriEntity y && y.isAlive() ? y : null;
        if (now >= cut.until() || exile != null || entity.body().mold() == 0 || !cut.home().equals(currentHome()) || driver == null
                || !canLeave(cut.home(), driver)) {
            interrupted = null;
            return false;
        }
        home = cut.home();
        peer = driver;
        task = Task.LEAVE;
        return true;
    }

    private boolean unoccupied(Vec3 stand) {
        return level().getEntitiesOfClass(YukkuriEntity.class, new AABB(stand, stand).inflate(1, 1, 1), y -> y != entity && y.isAlive()).isEmpty();
    }

    private List<YukkuriEntity> nearby() {
        return level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(SIGHT),
                y -> y != entity && y.isAlive() && !y.body().dying());
    }

    private boolean canNotice(YukkuriEntity subject) {
        int mold = subject.body().mold();
        if (mold == 0 || !sees(entity, subject)) return false;
        var address = encounterHome(subject);
        if (address == null || !resident(entity, address) || !address.includes(subject.position())) return false;
        int tier = BodySigns.moldTier(mold);
        long now = level().getGameTime();
        var kept = keptChildren.get(subject.getUUID());
        if (kept != null && tier <= kept.tier() && now < kept.until()) return false;
        if (kept == null && now < nextWitness && subject.getUUID().equals(lastWitnessed)) return false;
        return guardian(entity, subject, address) || aversion(entity, subject) > 0 || tier >= 2 && Bonds.careOrMate(entity, subject);
    }

    /** A plea at a home reaches whoever hears it: a resident who cannot see the pleader remembers where it came from. */
    private void callResidents(Home address) {
        for (var witness : Senses.witnesses(level(), entity.getEyePosition(), null, Cue.MOLD_PLEA, entity)) {
            var listener = witness.body();
            if (listener.family().adult() && listener.body().mold() == 0 && resident(listener, address) && !sees(listener, entity))
                listener.moldExile().heard = new Heard(entity.getUUID(), entity.position(), address, level().getGameTime() + WALK_LIMIT);
        }
    }

    private YukkuriEntity heardPleader() {
        if (heard == null || level().getGameTime() >= heard.until() || !resident(entity, heard.home())) return null;
        return level().getEntity(heard.pleader()) instanceof YukkuriEntity y && y.isAlive() && y.body().mold() > 0 ? y : null;
    }

    /** Whether this body is on its way to answer {@code pleader}: going to look, or taking in the sight. */
    private boolean answering(YukkuriEntity pleader) {
        return peer == pleader && (task == Task.HEED || task == Task.WITNESS && ticks <= noticeEnd);
    }

    /** Goes to where the plea came from until it sees who made it, then answers the sight as any witness. */
    private void heed() {
        entity.getLookControl().setLookAt(heard.at().x, heard.at().y + peer.getBbHeight() * .5, heard.at().z, 30, 30);
        if (canNotice(peer)) {
            heard = null;
            SurfaceApproach.stopWalking(entity);
            task = Task.WITNESS;
            home = encounterHome(peer);
            beginTask();
            return;
        }
        var outcome = SurfaceApproach.walkResult(entity, destination, peer, 1);
        if (outcome == SurfaceApproach.Result.BLOCKED || outcome == SurfaceApproach.Result.ARRIVED && ticks > NOTICE) {
            heard = null;
            end();
        }
    }

    private YukkuriEntity driverForDeparture(Home address) {
        var witness = nearby().stream().filter(y -> y.moldExile().task == Task.WITNESS && y.moldExile().driving
                && y.moldExile().ticks >= y.moldExile().noticeEnd && y.moldExile().peer == entity && sees(y, entity))
                .filter(y -> canLeave(address, y))
                .max(Comparator.comparingDouble(y -> aversion(y, entity))).orElse(null);
        return witness == null || failed(witness.getUUID()) ? null : witness;
    }

    private boolean beginExileTask() {
        if (exile == null || !local(exile.home) || failed(null)) return false;
        var address = exile.home;
        boolean sick = entity.body().mold() > 0;
        if (sick) {
            if (exile.appeal == Appeal.WITHDREW || exile.appeal == Appeal.NONE && entity.mind().feeling().stricken()) return false;
            if (exile.appeal == Appeal.AWAITING_REPLY || exile.appeal == Appeal.WITHDRAWING) {
                home = address;
                task = exile.appeal == Appeal.AWAITING_REPLY ? Task.APPEAL : Task.LEAVE;
                return true;
            }
        }
        if (!level().hasChunkAt(address.range().pos())) return false;
        if (!sick && (address.colony() ? reunionPeer() != null : !denStillPresent(address))) return false;
        if (entity.distanceToSqr(address.centre()) > 32 * 32) return false;
        task = sick ? Task.APPEAL : Task.VISIT;
        home = address;
        return true;
    }

    private boolean denStillPresent(Home address) {
        return ShelterBlock.shelter(level(), address.den()) != null;
    }

    private boolean failed(UUID witness) {
        return failedFrom != null && failedFrom.distSqr(entity.blockPosition()) < 4 && Objects.equals(failedWitness, witness)
                && failedStage == entity.body().mold();
    }

    private void beginTask() {
        ticks = 0;
        pushed = false;
        turnExpiresAt = 0;
        var t = entity.life().personality().temperament();
        if (task == Task.WITNESS) {
            entity.body().discoverMold("mold_sight");
            driving = aversion(entity, peer) > 0;
            // A sight already known to it (the same sick one coming back) skips the start and goes straight to the warning.
            boolean known = peer.getUUID().equals(lastWitnessed) && (peer.moldExile().task == Task.APPEAL
                    || level().getGameTime() < nextWitness + 1200);
            lastWitnessed = peer.getUUID();
            keptChildren.values().removeIf(kept -> kept.until() <= level().getGameTime());
            keptChildren.remove(lastWitnessed);
            nextWitness = level().getGameTime() + 200;
            noticeEnd = known ? 0 : NOTICE;
            fond = Bonds.careOrMate(entity, peer) && t.is(Gate.ATTACHED);
            // A harsh witness can drive off a stranger or kin it feels detached from.
            harsh = driving && t.is(Gate.HARSH)
                    && !(Bonds.careOrMate(entity, peer) && !t.is(Gate.DETACHED));
            childVerdict = null;
            if (guardian(entity, peer, home)) {
                var inputs = verdictInputs(entity, peer, home);
                int tier = BodySigns.moldTier(peer.body().mold());
                childVerdict = SeveranceVerdict.decide(inputs);
                GameplayLog.event(entity, "settlement", "mold child verdict child={} verdict={} resolve={} tier={} knows={} bond={} siblings={}",
                        peer.getUUID(), childVerdict, SeveranceVerdict.resolve(inputs), tier, entity.skills().knows(Ability.MOLD_LORE), inputs.bond(), inputs.siblings());
                fond = childVerdict == Verdict.KEEP;
                driving = harsh = !fond;
            }
            GameplayLog.event(entity, "settlement", "mold witnessed subject={} stage={} distance={} aversion={} response={} fond={} harsh={}",
                    peer.getUUID(), peer.body().mold(), entity.distanceTo(peer), Math.round(aversion(entity, peer)), driving ? "drive" : "stay", fond, harsh);
            // A fond kin feels the loss while it still watches: a light grief of its own.
            if (fond && childVerdict == null && !known && peer.moldExile().exile == null)
                entity.mind().feeling().begin(EmotionCourse.Kind.GRIEF, .3f, peer.getUUID(), peer.blockPosition());
        } else if (task == Task.LEAVE && interrupted != null) {
            // Resumed: the plea and the answer are already given; a turned-away one only walks on (turnAway does not repeat).
            departure.resume(terms());
            interrupted = null;
            GameplayLog.event(entity, "settlement", "mold exile resumed turned={} witness={} den={}", departure.turned(), peer.getUUID(), home.den());
        } else if (task == Task.LEAVE) {
            departure.begin(terms());
            if (peer != null) GameplayLog.event(entity, "settlement", "mold exile {} witness={} stage={} group={} den={} answer={} lookBacks={}",
                    exile == null ? "protest" : "refused return", peer.getUUID(), entity.body().mold(), home.group(), home.den(),
                    departure.resists() ? "resist" : departure.pleads() ? "plead" : "silent", departure.lookBacks());
        } else if (task == Task.HEED) {
            // The pleader's own spot is taken by its body: head for a stand beside it.
            var beside = SurfaceApproach.beside(entity, peer, (entity.getBbWidth() + peer.getBbWidth()) * .5 + .1,
                    ContactGeometry.GRAB_HEIGHT, Double.POSITIVE_INFINITY);
            destination = beside == null ? heard.at() : beside;
            GameplayLog.event(entity, "settlement", "mold exile plea heard from={} at={}", peer.getUUID(), GameplayLog.at(heard.at()));
        } else if (task == Task.VISIT || exile.appeal != Appeal.AWAITING_REPLY) {
            destination = homeStand();
        }
    }

    /** What this leave-taking is from: the home's range, the one who drove it, and what its young see of it. */
    private Departure.Terms terms() {
        boolean repeat = exile != null;
        return new Departure.Terms("settlement", "mold exile", home.centre(), home.radius(), peer, repeat ? exile.refusedBy : peer.getUUID(),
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
            case HEED -> ticks < WALK_LIMIT && heard != null && peer.isAlive() && peer.body().mold() > 0;
            case WITNESS -> ticks < noticeEnd + (harsh ? SCORN_HOLD : WARN_HOLD) + (driveOffRunning() ? WALK_LIMIT : 0) && peer.isAlive()
                    && peer.body().mold() > 0 && sees(entity, peer);
            case LEAVE -> entity.body().mold() > 0 && (exile != null || home.equals(currentHome()));
            case APPEAL -> exile != null && entity.body().mold() > 0;
            case VISIT -> exile != null && entity.body().mold() == 0;
        };
    }

    /** The driven one has answered and is on its way out: the drive-off lasts until it is outside or out of reach. */
    private boolean departing() {
        return driving && peer != null && peer.moldExile().task == Task.LEAVE && peer.moldExile().exile == null;
    }

    /** Our push action is still running: the witness task must not time out under it before the driven one starts leaving. */
    private boolean driveOffRunning() {
        return departing() || (pushed && entity.motor().current() instanceof Push);
    }

    private void stepTask() {
        // A terminal tick can end this task before the selector clears its running wrapper.
        if (!continues()) return;
        ticks++;
        switch (task) {
            case HEED -> heed();
            case WITNESS -> watch();
            case LEAVE -> leave();
            case APPEAL -> appeal();
            case VISIT -> visit();
        }
    }

    private void watch() {
        entity.getLookControl().setLookAt(peer, 30, 30);
        int answerAt = Math.max(noticeEnd, 1);
        boolean scorn = harsh && childVerdict != Verdict.DRIVE_TEARFUL && ticks == noticeEnd + SCORN_AFTER;
        if (ticks == 1 && noticeEnd > 0 || ticks == answerAt || scorn) {
            long now = level().getGameTime();
            if (turnExpiresAt == 0) turnExpiresAt = now + SpeechTurn.MAX_WAIT;
            if (!entity.quiet() || entity.speechTurn(turnExpiresAt).defer()) { ticks--; return; }
            turnExpiresAt = 0;
        }
        if (ticks == 1 && noticeEnd > 0)
            Performances.play(entity, "fear.mold_notice", Facts.of(entity.skills().knows(Ability.MOLD_LORE) ? "mold_notice" : "mold_notice_unaware"));
        if (ticks == answerAt) answer();
        // "Mouldy thing, get out" is for strangers: a cold parent driving its own child only glares and keeps the warning.
        if (scorn && Performances.play(entity, "anger.mold_scorn", Facts.of("")) && childVerdict == null
                && entity.skills().knows(Ability.MOLD_LORE)) entity.speakCue("mold_scorn");
        if (!driving || fond || ticks < noticeEnd + (harsh ? SCORN_AFTER : 0)) return;
        // One decision is one continuous drive-off: one push action starts, follows the sick one and keeps its clip until it is out
        // of the home range; the witness then only watches it go.
        if (pushed) return;
        if (!canPush()) {
            // A harsh one, having shouted, goes right up to shove it out; the others push only one already within reach.
            // It comes up on the home side of the sick one, so its shove points out of the home.
            if (harsh && ticks > noticeEnd + SCORN_AFTER) {
                double spacing = (entity.getBbWidth() + peer.getBbWidth()) * .5 + .1;
                var stand = SurfaceApproach.beside(entity, peer, spacing, ContactGeometry.GRAB_HEIGHT, Double.POSITIVE_INFINITY,
                        at -> ContactGeometry.inMouthReach(entity, at, peer) && dryOutwardStep(at) && SurfaceApproach.roomAt(entity, at, peer));
                if (stand != null) SurfaceApproach.walkToContact(entity, stand, peer, 1);
            }
            return;
        }
        SurfaceApproach.stopWalking(entity);
        var driven = peer;
        var address = home;
        if (entity.motor().run(this, new Push(driven, () -> address.leftToLeave(driven.position())))) {
            pushed = true;
            if (childVerdict == Verdict.DRIVE_TEARFUL) Performances.play(entity, "sad.exile_push_child_cry", Facts.of(""));
            GameplayLog.event(entity, "settlement", "mold exile push subject={} harsh={}", driven.getUUID(), harsh);
        }
    }

    /** The witness's answer to what it saw: a fond kin's sobbed apology, a driver's warning, or a wary watch. */
    private void answer() {
        if (childVerdict == Verdict.KEEP || childVerdict == Verdict.DRIVE_TEARFUL) {
            // A kept child is settled only once the guardian has answered: one called away before that looks at it again.
            if (childVerdict == Verdict.KEEP)
                keptChildren.put(peer.getUUID(), new Kept(BodySigns.moldTier(peer.body().mold()), level().getGameTime() + 2400));
            if (Performances.play(entity, "sad.exile_watch_fond", Facts.of("")))
                entity.speakCue(childVerdict == Verdict.KEEP ? "keep_child" : "drive_child_tearful");
        } else if (fond) {
            if (entity.skills().knows(Ability.MOLD_LORE)) {
                if (Performances.play(entity, "sad.exile_watch_fond", Facts.of(""))) entity.speakCue(ReactionSpeech.moldSorrow(
                        Bonds.eitherMate(entity, peer) && !Bonds.directParentChild(entity, peer), youngToProtect()));
            } else Performances.play(entity, "sad.exile_watch_droop", Facts.of(""));
        } else if (driving) {
            if (Performances.play(entity, "anger.mold_drive_puff", Facts.of(""))) entity.speakCue(entity.skills().knows(Ability.MOLD_LORE) ? "mold_warn" : "mold_shun_unaware");
        }
        else Performances.play(entity, "sad.exile_watch_plain", Facts.of(""));
    }

    /** Whether a healthy young one of its own care stands near: only then is "the little one would get sick too" its reason. */
    private boolean youngToProtect() {
        return !level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(2 * SIGHT),
                y -> y != entity && y != peer && y.isAlive() && y.body().mold() == 0 && y.childhood().shouldStayWithParents()
                        && Bonds.careKin(entity, y)).isEmpty();
    }

    private boolean canPush() {
        if (!home.includes(peer.position())) return false;
        if (!peer.onGround() || peer.isPassenger() || peer.isVehicle() || peer.operations().active()
                || !ContactGeometry.inMouthReach(entity, peer)
                || !peer.moldExile().canLeave(home, entity)) return false;
        return dryOutwardStep(entity.position());
    }

    private boolean dryOutwardStep(Vec3 from) {
        Vec3 away = peer.position().subtract(from).multiply(1, 0, 1).normalize();
        Vec3 at = peer.position().add(away.scale(peer.getBbWidth()));
        return away.lengthSqr() > 0 && away.dot(peer.position().subtract(home.centre())) >= 0 && SurfaceApproach.stands(peer, at)
                && SurfaceApproach.dryStep(peer, peer.position(), at);
    }

    private void leave() {
        switch (departure.tick()) {
            case RUNNING -> {}
            case FAILED -> fail(departure.failure());
            case OUT -> {
                if (trudging) { end(); return; }
                if (exile == null && !canLeave(home, peer)) { end(); return; }
                completeLeave();
            }
        }
    }

    /** It turns to go, and any young it must leave behind cry after it. */
    private void youngCry(Answer answer) {
        if (exile != null) return;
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
        boolean first = exile == null;
        UUID witness = first ? peer.getUUID() : exile.refusedBy;
        if (first) {
            for (var child : dependants()) {
                var parent = healthyParent(child, home, peer);
                GameplayLog.event(entity, "family", "mold exile child stays child={} healthy_parent={} child_home={}",
                        child.getUUID(), parent.getUUID(), child.life().homeStand());
            }
            // Only one that begged on the spot comes back to ask again.
            exile = new Exile(home, departure.answer() == Answer.CURSE || !departure.pleads() ? Appeal.WITHDREW : Appeal.NONE);
            for (var parent : partedParents(home))
                Departure.parted(parent, entity, SeveranceVerdict.decide(verdictInputs(parent, entity, home)), "child_exiled");
            entity.habitat().release();
            entity.life().releaseHome();
            entity.settlement().exile();
            GameplayLog.event(entity, "settlement", "mold exile departed scope={} group={} den={} at={} witness={} stage={}",
                    home.colony() ? "colony" : "family", home.group(), home.den(), entity.blockPosition(), witness, entity.body().mold());
        } else {
            exile = new Exile(home, Appeal.WITHDREW);
            departure.feltLoss();
            GameplayLog.event(entity, "settlement", "mold exile withdrew {} witness={} stage={}",
                    witness == null ? "without answer" : "after refusal", witness, entity.body().mold());
        }
        if (first) {
            // The departure is settled; it walks on out of the home's sight before it feels the loss (end).
            trudging = true;
            departure.extend(TRUDGE);
            return;
        }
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
        if (ticks >= WALK_LIMIT || destination == null) { fail("visit_unreachable"); return false; }
        var outcome = SurfaceApproach.walkResult(entity, destination, null, 1);
        if (outcome == SurfaceApproach.Result.BLOCKED) { fail("visit_blocked"); return false; }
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
        if (exile.appeal == Appeal.NONE) {
            exile.appeal = Appeal.RETURNING;
            Performances.play(entity, "sad.exile_appeal", Facts.of(""));
            GameplayLog.event(entity, "settlement", "mold exile appeals group={} den={} stage={}", home.group(), home.den(), entity.body().mold());
        }
        peer = driverForDeparture(home);
        if (exile.appeal == Appeal.RETURNING) {
            if (peer == null && !arrivedAtHome()) return;
            exile.appeal = Appeal.AWAITING_REPLY;
            exile.replyTicks = REACTION;
            var address = home;
            if (!Performances.play(entity, "sad.exile_return_plea", Facts.of("")))
                GameplayLog.event(entity, "settlement", "mold exile return plea spoken={}", false);
            else entity.speakResolved("mold_plea", spoken -> {
                GameplayLog.event(entity, "settlement", "mold exile return plea spoken={}", spoken);
                if (spoken) callResidents(address);
            });
        }
        if (peer == null && exile.replyTicks > 0) {
            // It waits for as long as someone who heard it is still coming to look.
            if (level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(Cue.MOLD_PLEA.loudness * 2),
                    y -> y != entity && y.isAlive() && y.moldExile().answering(entity)).isEmpty()) exile.replyTicks--;
            return;
        }
        exile.appeal = Appeal.WITHDRAWING;
        if (peer != null) exile.refusedBy = peer.getUUID();
        SurfaceApproach.stopWalking(entity);
        destination = null;
        task = Task.LEAVE;
        beginTask();
    }

    private void fail(String reason) {
        failedFrom = entity.blockPosition();
        failedWitness = task == Task.LEAVE && exile == null ? peer.getUUID() : null;
        failedStage = entity.body().mold();
        GameplayLog.limited(entity, "settlement", "mold_exile." + reason, 200,
                "mold exile interrupted task={} reason={} group={} den={}", task, reason, home.group(), home.den());
        end();
    }

    private void haltTask() {
        if (task == Task.LEAVE || task == Task.APPEAL || task == Task.VISIT)
            GameplayLog.limited(entity, "settlement", "mold_exile.preempted", 200,
                    "mold exile interrupted task={} reason=preempted group={} den={}", task, home.group(), home.den());
        // A first departure (no exile yet) is still owed; the other tasks begin again from the standing exile record.
        if (task == Task.LEAVE && exile == null && peer != null)
            interrupted = new Interrupted(home, peer.getUUID(), level().getGameTime() + RESUME_WINDOW);
        end();
    }

    private void end() {
        if (task == null) return;
        if (trudging) headHome();
        departure.stop();
        entity.motor().cancel(this, "mold_exile_end");
        SurfaceApproach.stopWalking(entity);
        task = null;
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
        memory.putString("Appeal", exile.appeal.name());
        if (exile.appeal == Appeal.AWAITING_REPLY) memory.putInt("ReplyTicks", exile.replyTicks);
        if (exile.refusedBy != null) memory.putUUID("RefusedBy", exile.refusedBy);
        tag.put("MoldExile", memory);
    }

    void load(CompoundTag tag) {
        var memory = tag.getCompound("MoldExile");
        var range = FamilyData.position(memory, "Range");
        if (range == null) { exile = null; return; }
        exile = new Exile(new Home(range, memory.hasUUID("Group") ? memory.getUUID("Group") : null,
                memory.contains("Den") ? BlockPos.of(memory.getLong("Den")) : null, memory.getBoolean("Colony")), Appeal.load(memory));
        if (memory.hasUUID("RefusedBy")) exile.refusedBy = memory.getUUID("RefusedBy");
        exile.replyTicks = memory.getInt("ReplyTicks");
    }
}
