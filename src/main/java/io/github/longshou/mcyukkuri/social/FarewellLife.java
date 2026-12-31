package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.body.DeathStains;
import io.github.longshou.mcyukkuri.body.GraveBlock;
import io.github.longshou.mcyukkuri.body.GraveBlockEntity;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.motor.action.DragRemains;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.settlement.Migration;
import io.github.longshou.mcyukkuri.settlement.PlantBedding;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Self-driven farewell to a dead relative after the first grief (user 2026-12-30): either sadly clear the body and its ground
 * trace away, or cover it with real leaves or grass, stand a real stick, hold a brief vigil, look back once, and hand the household
 * to the shared migration weighing.
 *
 * <p>No fixed list of steps: what to do is read from the world (body, stain, unfinished heap, what is in the mouth), so any act can be
 * broken off by hunger, cold, danger or night and taken up again. The clock looks around and remembers what it found; reading the
 * offers changes nothing.
 */
public final class FarewellLife extends DriveGoal implements MotorOwner {
    public static final String DOMAIN = "farewell";
    private static final double SCAN_RANGE = 16.0;
    private static final int SCAN_PERIOD = 20;
    private static final double OFFER_WEIGHT = 62.0;
    private static final int MAX_REMEMBERED = 16;

    private enum Mode { NONE, CLEAR_CORPSE, CLEAR_STAIN, BURY_BUILD, BURY_VIGIL, LAST_LOOK, PASSING_PAUSE, ORPHAN_LEAVE, ORPHAN_WAIT }
    private enum Sub { IDLE, APPROACH, DOCK, ACT }

    /** What the last look around found: the want, and whose body it is about. */
    private record Found(String intent, Object target, double weight, UUID dead) {}

    private final YukkuriEntity body;
    private final PlantBedding plants;
    /** The walk away from the place for a young one left with nobody. */
    private final Departure departure;
    /** The dead whose place she has left, and when a walk that found no way out may be tried again. */
    private final Set<UUID> leftBehind = new LinkedHashSet<>();
    private long leaveFailedUntil;
    private final GoTo.Travel travel = new GoTo.Travel();
    /** Dropped leaves and sticks this task found no way to. */
    private final Set<UUID> outOfReach = new HashSet<>();

    private Found found;
    private Found held;
    private Mode mode = Mode.NONE;
    private Sub sub = Sub.IDLE;
    private String activity;
    private int actTicks, dockTicks, scanCooldown;
    private boolean landed, spokeLine;
    private boolean lick1Done, lick2Done;
    private long gatherRetryAt, dragFailedUntil;
    private double draggedFrom;

    private UUID targetDead;
    private UUID targetCorpse;
    private BlockPos targetGrave;
    private int targetStain = -1;
    private ItemEntity targetPickup;
    private float lastBond;
    private Vec3 stand;
    private float standYaw;
    private boolean tossing;
    /** A stick already out of her lips' hold: where the clip leaves it, waiting for the clip to let it stand. */
    private Vec3 stickFoot;
    private float stickYaw, stickLean;
    private Vec3 leaveTo;

    private final Set<UUID> clearedCorpses = new LinkedHashSet<>();
    /** Heaps she worked on, heaps she has stood her vigil at or paused by, and heaps her own leaf is on. */
    private final Set<Long> worked = new LinkedHashSet<>(), mourned = new LinkedHashSet<>(), offered = new LinkedHashSet<>();

    public FarewellLife(YukkuriEntity body) {
        super(body);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        this.body = body;
        this.plants = new PlantBedding(body);
        this.departure = new Departure(body);
    }

    @Override public String ownerId() { return DOMAIN; }
    @Override public boolean active() { return mode != Mode.NONE; }
    /** Placing herself for a clip or playing it: the clip counts on her staying where she is, so she is not idle for a passer-by. */
    public boolean acting() { return active() && (sub == Sub.DOCK || sub == Sub.ACT); }
    public String activity() { return active() ? activity : null; }
    @Override public Commitment commitment() { return mode == Mode.LAST_LOOK ? Commitment.SOFT : Commitment.NONE; }

    /** Whether she is about this dead one's farewell, or has made up her mind to be: its smell does not drive her off (body/RemainsRot). */
    public boolean tends(UUID dead) {
        if (dead == null) return false;
        return active() ? dead.equals(targetDead) : found != null && dead.equals(found.dead());
    }

    public void clock() {
        if (!(body.level() instanceof ServerLevel level) || --scanCooldown > 0) return;
        scanCooldown = SCAN_PERIOD;
        found = !active() && present() ? look(level) : null;
    }

    /** A young one staying by its dead: it has nowhere else to be, hungry, hurt or not. */
    public boolean staying() { return active() ? mode == Mode.ORPHAN_WAIT : found != null && found.intent().equals("orphan_wait"); }

    /** Too little to do anything about it. ({@code isBaby()} is true of every child, which can bring its leaf.) */
    private boolean newborn() { return body.lifeStage() == FamilyLife.Stage.BABY.ordinal(); }

    @Override public boolean stillValid() { return active() && eligible(); }

    @Override
    protected boolean eligible() { return present() && (staying() || fitToAct()); }

    /** Whether her mind is her own to attend to the dead at all. */
    private boolean present() {
        if (body.level().isClientSide || !body.isAlive() || body.inert() || body.body().dying()
                || body.isPassenger() || body.isInWaterOrBubble() || body.isOnFire()
                || body.life().isSleeping() || body.isPanicking() || body.profile().houseBody()
                || body.profile().dangerToYukkuri() || body.profile().aquatic()
                || body.pet().isPet() || body.pet().owner() != null) {
            return false;
        }
        return true;
    }

    /** Whether she is up to working or walking for it now: eating, rest, safety and daylight come first. */
    private boolean fitToAct() {
        var life = body.life();
        return FarewellBalance.canActNow(
                life.nutrition(), life.energy(), body.danger().homeDanger(),
                body.level().isNight(), life.temperature().freezing(),
                body.body().weak(), newborn());
    }

    @Override
    protected List<Desire> wants() {
        var want = active() ? held : found;
        if (want == null || !active() && !stillThere(want)) return List.of();
        Object key = want.target();
        String intent = want.intent();
        Supplier<Object> facts = () -> List.of(body.blockPosition(), (int) (body.life().nutrition() / 10f),
                (int) (body.life().energy() / 10f), body.level().isNight(), String.valueOf(key));
        return List.of(Desire.offer(DOMAIN, intent, key, want.weight(), 0, Tier.ORDINARY, facts, () -> intent));
    }

    private ServerLevel level() { return (ServerLevel) body.level(); }

    private boolean stillThere(Found want) {
        if (want.target() instanceof BlockPos pos) return level().getBlockEntity(pos) instanceof GraveBlockEntity;
        if (want.target() instanceof UUID id) return level().getEntity(id) instanceof RemainsEntity r && r.isAlive();
        return want.target() instanceof Integer id && DeathStains.byId(level(), id) != null;
    }

    // ==== looking around ====

    private Found look(ServerLevel level) {
        var lost = alone(level) ? orphaned(level) : null;
        if (lost != null) return lost;
        if (!fitToAct()) return null;
        boolean adult = body.family().adult();
        // All of the work is done with the mouth: with something else in it she sees to that first.
        boolean mouthFree = body.component(YukkuriComponents.MOUTH).canHold(Purpose.GRAVE);
        var grave = mouthFree ? nearestGrave(level, this::hasWorkAt) : null;
        if (grave != null) return new Found("bury_build", grave.getBlockPos(), OFFER_WEIGHT, grave.identity());

        if (adult && mouthFree) {
            var corpse = level.getGameTime() >= dragFailedUntil
                    ? findKinCorpse(level) : null;
            var stain = DeathStains.findForKin(level, body, SCAN_RANGE);
            if (stain != null && firstGriefPassed(stain.deadId) && !bodyLiesOn(level, stain)) {
                return new Found("clear_stain", stain.id, OFFER_WEIGHT - 1.0, stain.deadId);
            }
            if (corpse != null && firstGriefPassed(corpse.identity())) {
                var choice = weighFor(level, corpse).choice();
                if (choice == FarewellBalance.Choice.BURY_AND_LEAVE) {
                    return new Found("bury_build", corpse.getUUID(), OFFER_WEIGHT, corpse.identity());
                }
                if (choice == FarewellBalance.Choice.CLEAR) {
                    return new Found("clear_corpse", corpse.getUUID(), OFFER_WEIGHT - 0.5, corpse.identity());
                }
            }
        }

        // A finished grave of kin noticed while passing near: once, and nobody walks back to it.
        var passed = nearestGrave(level, g -> complete(g) && !mourned.contains(g.getBlockPos().asLong())
                && body.distanceToSqr(Vec3.atCenterOf(g.getBlockPos())) <= 8.0 * 8.0
                && Senses.sees(body, Vec3.atCenterOf(g.getBlockPos()),
                        p -> p.equals(g.getBlockPos()) || p.equals(g.getBlockPos().below()), null));
        return passed == null ? null : new Found("passing_pause", passed.getBlockPos(), 46.0, null);
    }

    /** A young one with nobody to look to: its parents gone as far as it knows, not taken in, and no grown relative near. */
    private boolean alone(ServerLevel level) {
        var family = body.family();
        if (family.adult() || !family.orphaned() || family.caregiverIds().length > 2) return false;
        var families = FamilyData.get(level);
        return level.getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(SCAN_RANGE, 4, SCAN_RANGE),
                y -> y != body && y.isAlive() && y.family().adult() && families.socialKin(body.getUUID(), y.getUUID())).isEmpty();
    }

    /**
     * Left alone beside its dead it can neither bury nor drag them away: it leaves the place if it is able to, and if not
     * it stays by them (user 2027-01-01). Nothing is given to it; only the usual taking-in by a grown one changes that.
     */
    private Found orphaned(ServerLevel level) {
        var corpse = findKinCorpse(level);
        var grave = corpse == null ? nearestGrave(level, g -> true) : null;
        UUID dead = corpse != null ? corpse.identity() : grave != null ? grave.identity() : null;
        if (dead == null || leftBehind.contains(dead) || !firstGriefPassed(dead)) return null;
        Object place = corpse != null ? corpse.getUUID() : grave.getBlockPos();
        boolean leaves = fitToAct() && level.getGameTime() >= leaveFailedUntil && canLeaveAlone();
        return new Found(leaves ? "orphan_leave" : "orphan_wait", place, OFFER_WEIGHT, dead);
    }

    private boolean canLeaveAlone() {
        var life = body.life();
        return FarewellBalance.canLeaveAlone(scale(), life.nutrition(), life.energy(), life.personality().boldness(),
                body.getHealth() / body.getMaxHealth(), body.body().weak());
    }

    private boolean grownAtWork(UUID dead, BlockPos at) {
        return !level().getEntitiesOfClass(YukkuriEntity.class, new AABB(at).inflate(14, 4, 14), y -> y != body && y.isAlive()
                && y.family().adult() && y.component(YukkuriComponents.FAREWELL).tends(dead)).isEmpty();
    }

    /** Whether there is something left for her to do at this heap. */
    private boolean hasWorkAt(GraveBlockEntity grave) {
        if (!firstGriefPassed(grave.identity())) return false;
        long at = grave.getBlockPos().asLong();
        boolean adult = body.family().adult();
        // A child brings its one leaf whenever it gets there before the grown ones are through.
        if (!adult && !complete(grave)) {
            return !offered.contains(at) && FarewellBalance.childCanHelp(true, newborn(),
                    grownAtWork(grave.identity(), grave.getBlockPos()), body.body().weak(), body.life().nutrition(), body.life().energy(), body.danger().homeDanger());
        }
        if (!grave.finished()) return true;
        if (!complete(grave)) return adult && leads(level(), grave.identity(), grave.partner(), Vec3.atCenterOf(grave.getBlockPos()));
        return worked.contains(at) && !mourned.contains(at);
    }

    private boolean complete(GraveBlockEntity grave) {
        return grave.finished() && grave.smoothed() && (grave.hasStick() || grave.noStick() || !knowsStick());
    }

    private boolean knowsStick() { return ClipMarkers.authored(body.subspecies().assetId(), "grave_stick"); }

    /** The nearest leaf grave of her kin that passes {@code wanted}; read from the loaded block entities around her. */
    private GraveBlockEntity nearestGrave(ServerLevel level, java.util.function.Predicate<GraveBlockEntity> wanted) {
        GraveBlockEntity best = null;
        double bestSq = SCAN_RANGE * SCAN_RANGE;
        var around = body.blockPosition();
        int range = (int) SCAN_RANGE;
        for (int x = (around.getX() - range) >> 4; x <= (around.getX() + range) >> 4; x++) {
            for (int z = (around.getZ() - range) >> 4; z <= (around.getZ() + range) >> 4; z++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                for (var entity : chunk.getBlockEntities().values()) {
                    if (!(entity instanceof GraveBlockEntity grave) || !grave.isLeafGrave()) continue;
                    double sq = body.distanceToSqr(Vec3.atCenterOf(grave.getBlockPos()));
                    if (sq >= bestSq || !grave.matchesKin(body) || !wanted.test(grave)) continue;
                    best = grave;
                    bestSq = sq;
                }
            }
        }
        return best;
    }

    private boolean firstGriefPassed(UUID dead) {
        if (dead == null) return false;
        var stage = body.mind().feeling().griefStageFor(dead);
        return stage != EmotionCourse.Stage.ONSET && stage != EmotionCourse.Stage.PEAK;
    }

    /** The dead one still lies on the spot: it cannot be licked clean until the body is off it. */
    private boolean bodyLiesOn(ServerLevel level, DeathStains.Stain stain) {
        return !level.getEntitiesOfClass(RemainsEntity.class, new AABB(stain.position, stain.position).inflate(1.0),
                r -> r.isAlive() && stain.deadId.equals(r.identity())).isEmpty();
    }

    private RemainsEntity findKinCorpse(ServerLevel level) {
        var box = body.getBoundingBox().inflate(SCAN_RANGE, 4, SCAN_RANGE);
        return level.getEntitiesOfClass(RemainsEntity.class, box, r -> {
            if (!r.isAlive() || r.isInWaterOrBubble() || clearedCorpses.contains(r.getUUID())) return false;
            var data = r.data();
            if (!data.hasUUID("Identity")) return false;
            if (!Bonds.corpseKin(body, r.identity(), partnerOf(r))) return false;
            if (r.position().subtract(r.deathSpot()).horizontalDistance() >= FarewellBalance.CLEAR_DISTANCE - 0.5) return false;
            return body.distanceToSqr(r) <= SCAN_RANGE * SCAN_RANGE && Senses.sees(body, r);
        }).stream().min(Comparator.comparingDouble(body::distanceToSqr)).orElse(null);
    }

    private static UUID partnerOf(RemainsEntity corpse) {
        return corpse.data().hasUUID("Partner") ? corpse.data().getUUID("Partner") : null;
    }

    private FarewellBalance.Decision weighFor(ServerLevel level, RemainsEntity corpse) {
        float bond = Bonds.corpseCloseness(body, corpse.identity(), partnerOf(corpse));
        var p = body.life().personality();
        var shelter = body.habitat().shelter();
        float homeQuality = 0.25f;
        int livingChildren = 0;
        boolean hasNewborn = false;
        if (shelter != null && shelter.sound() && !shelter.flooded()) {
            homeQuality = 0.5f;
            if (shelter.insulated()) homeQuality += 0.2f;
            var pile = shelter.pile();
            if (pile != null && pile.food() >= 4) homeQuality += 0.2f;
            if (shelter.moisture() < 60) homeQuality += 0.1f;
        }
        for (var childId : FamilyData.get(level).children(body.getUUID())) {
            if (level.getEntity(childId) instanceof YukkuriEntity child && child.isAlive()) {
                livingChildren++;
                if (child.family().stage() == FamilyLife.Stage.BABY && child.family().age() < 6000) hasNewborn = true;
            }
        }
        boolean leaves = corpse.leafCoverable()
                && (hasMaterialInMouth(false) || findNearbyPickup(level, false) != null || hasReachablePlant(level));
        boolean stick = hasMaterialInMouth(true) || findNearbyPickup(level, true) != null;
        boolean canLeave = body.status().identity().free();
        return FarewellBalance.weigh(new FarewellBalance.Inputs(
                bond, body.life().energy(), body.life().nutrition(),
                body.family().adult(), newborn(), body.body().weak(),
                p.selfControl(), p.attachment(), p.boldness(),
                homeQuality, livingChildren, body.danger().homeDanger(),
                hasNewborn, body.life().temperature().freezing(),
                leaves, stick, canLeave));
    }

    /** One of those about this farewell leads: partner, leader, parent, then the closest and most composed. */
    private boolean leads(ServerLevel level, UUID dead, UUID partner, Vec3 around) {
        double mine = leadScore(body, dead, partner);
        var box = new AABB(around, around).inflate(14, 4, 14);
        for (var other : level.getEntitiesOfClass(YukkuriEntity.class, box, y -> y != body && y.isAlive() && y.family().adult()
                && y.component(YukkuriComponents.FAREWELL).tends(dead))) {
            if (!FarewellBalance.leadsOver(mine, body.getUUID(), leadScore(other, dead, partner), other.getUUID())) return false;
        }
        return true;
    }

    private static double leadScore(YukkuriEntity y, UUID dead, UUID partner) {
        var p = y.life().personality();
        var group = y.settlement().group();
        boolean parent = y.level() instanceof ServerLevel level && FamilyData.get(level).children(y.getUUID()).contains(dead);
        return FarewellBalance.leadScore(Bonds.corpseCloseness(y, dead, partner), p.selfControl(), p.boldness(),
                group != null && y.getUUID().equals(group.leader), Bonds.corpseMate(y, dead, partner), parent);
    }

    // ==== the work ====

    @Override
    public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var want = offer.desire();
        resetSub();
        spokeLine = false;
        switch (want.intentId()) {
            case "clear_corpse" -> {
                if (!(want.target() instanceof UUID id) || !(level().getEntity(id) instanceof RemainsEntity corpse)) return false;
                mode = Mode.CLEAR_CORPSE;
                targetCorpse = id;
                targetDead = corpse.identity();
            }
            case "clear_stain" -> {
                if (!(want.target() instanceof Integer id)) return false;
                var stain = DeathStains.byId(level(), id);
                if (stain == null) return false;
                mode = Mode.CLEAR_STAIN;
                targetStain = id;
                targetDead = stain.deadId;
            }
            case "bury_build" -> {
                if (want.target() instanceof BlockPos pos && level().getBlockEntity(pos) instanceof GraveBlockEntity grave) {
                    targetGrave = pos;
                    targetDead = grave.identity();
                    lastBond = Bonds.corpseCloseness(body, targetDead, grave.partner());
                } else if (want.target() instanceof UUID id && level().getEntity(id) instanceof RemainsEntity corpse) {
                    targetCorpse = id;
                    targetDead = corpse.identity();
                    lastBond = Bonds.corpseCloseness(body, targetDead, partnerOf(corpse));
                } else {
                    return false;
                }
                mode = Mode.BURY_BUILD;
            }
            case "passing_pause" -> {
                if (!(want.target() instanceof BlockPos pos)) return false;
                mode = Mode.PASSING_PAUSE;
                targetGrave = pos;
                remember(mourned, pos.asLong());
            }
            case "orphan_leave", "orphan_wait" -> {
                if (want.target() instanceof UUID id && level().getEntity(id) instanceof RemainsEntity corpse) {
                    targetCorpse = id;
                    targetDead = corpse.identity();
                } else if (want.target() instanceof BlockPos pos && level().getBlockEntity(pos) instanceof GraveBlockEntity grave) {
                    targetGrave = pos;
                    targetDead = grave.identity();
                } else {
                    return false;
                }
                mode = Mode.ORPHAN_WAIT;
                if (want.intentId().equals("orphan_leave")) {
                    mode = Mode.ORPHAN_LEAVE;
                    // The home there is given up with the place.
                    body.habitat().release();
                    body.life().releaseHome();
                    departure.begin(new Departure.Terms(DOMAIN, "orphan leave", sorrowSpot(), FarewellBalance.LEAVE_DISTANCE,
                            null, targetDead, 0f, true, false, false, false, null, answer -> {}));
                }
            }
            default -> { return false; }
        }
        held = new Found(want.intentId(), want.target(), want.desire(), targetDead);
        found = null;
        GameplayLog.event(body, DOMAIN, "begin {} dead={} target={}", want.intentId(), targetDead, want.target());
        return true;
    }

    @Override
    public Step advance() {
        var level = level();
        return switch (mode) {
            case CLEAR_CORPSE -> tickClearCorpse(level);
            case CLEAR_STAIN -> tickClearStain(level);
            case BURY_BUILD -> tickBuryBuild(level);
            case BURY_VIGIL -> tickVigil(level);
            case LAST_LOOK -> tickLastLook();
            case PASSING_PAUSE -> tickPassingPause();
            case ORPHAN_LEAVE -> tickLeave(level);
            case ORPHAN_WAIT -> tickStay(level);
            case NONE -> Step.DONE;
        };
    }

    private Step fail(String why) {
        GameplayLog.limited(body, DOMAIN, "failed_" + why, 100, "cannot go on mode={} why={}", mode, why);
        return Step.FAILED;
    }

    /** Walks toward {@code to} until {@code within} blocks of it. RUNNING while on the way, DONE when there, FAILED with no way. */
    private Step walk(String id, Vec3 to, double speed, double within) {
        if (body.position().subtract(to).horizontalDistance() <= within) {
            travel.stop();
            return Step.DONE;
        }
        var result = travel.tick(id, body, to, speed, () -> body.position().subtract(to).horizontalDistance() <= within);
        if (result == IntentRunner.Result.RUNNING) {
            activity = Behaviors.RETURN_HOME;
            return Step.RUNNING;
        }
        travel.stop();
        if (result == IntentRunner.Result.DONE) return Step.DONE;
        GameplayLog.limited(body, DOMAIN, "no_way", 200, "no way intent={} from={} to={}", id,
                GameplayLog.at(body.position()), GameplayLog.at(to));
        return Step.FAILED;
    }

    /** Walks to a stand {@code distance} from {@code goal}, chosen once: on the side she comes from, else any she can reach. */
    private Step walkBeside(String id, Vec3 goal, double distance, double speed) {
        if (sub != Sub.APPROACH) {
            double now = body.position().subtract(goal).horizontalDistance();
            stand = Math.abs(now - distance) <= 0.2 ? body.position()
                    : SurfaceApproach.beside(body, goal, distance, at -> travel.admits(body, at));
            if (stand == null) {
                GameplayLog.limited(body, DOMAIN, "no_stand", 200, "no stand intent={} from={} goal={} distance={}", id,
                        GameplayLog.at(body.position()), GameplayLog.at(goal), String.format(Locale.ROOT, "%.2f", distance));
                return Step.FAILED;
            }
            sub = Sub.APPROACH;
        }
        var step = walk(id, stand, speed, 0.2);
        if (step == Step.FAILED) sub = Sub.IDLE;
        return step;
    }

    /** A point {@code distance} from {@code goal} on the side she stands. */
    private Vec3 beside(Vec3 goal, double distance) {
        Vec3 away = body.position().subtract(goal).multiply(1, 0, 1);
        return goal.add((away.lengthSqr() > 1e-4 ? away.normalize() : new Vec3(0, 0, 1)).scale(distance));
    }

    private void face(Vec3 at) { SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), at)); }

    private double scale() { return body.getScale() * body.growthScale(); }

    /** One height of her own body in blocks: the measure the clips place things by. */
    private double height() { return FarewellBalance.BODY_HEIGHT * scale(); }

    /** Where its dead one lies, as a body or under leaves. */
    private Vec3 sorrowSpot() {
        if (targetCorpse != null) {
            return level().getEntity(targetCorpse) instanceof RemainsEntity r && r.isAlive() ? r.position() : null;
        }
        return targetGrave != null && level().getBlockEntity(targetGrave) instanceof GraveBlockEntity
                ? Vec3.atBottomCenterOf(targetGrave) : null;
    }

    private Step tickLeave(ServerLevel level) {
        var status = departure.tick();
        activity = Behaviors.MOLD_LEAVE;
        if (status == Departure.Status.RUNNING) return Step.RUNNING;
        if (status == Departure.Status.FAILED) {
            leaveFailedUntil = level.getGameTime() + 1200;
            return fail("no_way_out");
        }
        remember(leftBehind, targetDead);
        GameplayLog.event(body, DOMAIN, "orphan left dead={} at={}", targetDead, GameplayLog.at(body.position()));
        return Step.DONE;
    }

    /** Huddled against its dead, quiet, for as long as nothing changes. */
    private Step tickStay(ServerLevel level) {
        Vec3 spot = sorrowSpot();
        if (spot == null) return Step.DONE;
        if (body.tickCount % 40 == 0 && (!alone(level)
                || fitToAct() && level.getGameTime() >= leaveFailedUntil && canLeaveAlone())) {
            return Step.DONE;
        }
        // Cheek against the body, or against the leaves.
        double reach = body.getBbWidth() * 0.5 + (targetCorpse != null ? level.getEntity(targetCorpse).getBbWidth() * 0.5 : 0.5);
        if (sub == Sub.IDLE || sub == Sub.APPROACH) {
            var step = walkBeside("farewell_stay", spot, reach + 0.05, 0.6);
            if (step == Step.RUNNING) return step;
            // With no way closer it stays where it is.
            stand = step == Step.DONE ? beside(spot, reach) : body.position();
            sub = Sub.DOCK;
            dockTicks = 0;
        }
        if (sub == Sub.DOCK) {
            double off = body.position().subtract(stand).horizontalDistance();
            if (off > 0.06 && ++dockTicks < 40 && SurfaceApproach.tryStraightStep(body, stand, 0.4)) return Step.RUNNING;
            SurfaceApproach.halt(body);
            sub = Sub.ACT;
            GameplayLog.event(body, DOMAIN, "orphan stays dead={} size={} off={}", targetDead,
                    String.format(Locale.ROOT, "%.2f", scale()),
                    String.format(Locale.ROOT, "%.2f", body.position().subtract(spot).horizontalDistance()));
        }
        face(spot);
        activity = Behaviors.MOURN_LISTLESS;
        return Step.RUNNING;
    }

    private Step tickClearCorpse(ServerLevel level) {
        if (!(level.getEntity(targetCorpse) instanceof RemainsEntity corpse) || !corpse.isAlive()) return Step.DONE;
        double gone = corpse.position().subtract(corpse.deathSpot()).horizontalDistance();
        if (sub == Sub.ACT) {
            if (body.motor().current() instanceof DragRemains) {
                activity = Behaviors.GRAVE_DRAG;
                return Step.RUNNING;
            }
            if (gone < FarewellBalance.CLEAR_DISTANCE - 0.5) {
                // The way behind ran out with some of it covered: she takes hold again from another side.
                if (gone - draggedFrom > 0.4) {
                    sub = Sub.IDLE;
                    return Step.RUNNING;
                }
                dragFailedUntil = level.getGameTime() + 1200;
                return fail("drag_short");
            }
            remember(clearedCorpses, corpse.getUUID());
            speakOnce("grave_clear");
            GameplayLog.event(body, DOMAIN, "corpse cleared dead={} at={}", targetDead, GameplayLog.at(corpse.position()));
            return Step.DONE;
        }
        if (sub != Sub.APPROACH) {
            stand = dragStand(corpse);
            if (stand == null) {
                dragFailedUntil = level.getGameTime() + 1200;
                return fail("no_drag_stand");
            }
            sub = Sub.APPROACH;
        }
        var step = walk("farewell_corpse", stand, 0.85, 0.2);
        if (step == Step.FAILED) sub = Sub.IDLE;
        if (step != Step.DONE) return step;
        draggedFrom = gone;
        travel.stop();
        SurfaceApproach.halt(body);
        face(corpse.position());
        if (!body.motor().run(this, new DragRemains(corpse, FarewellBalance.CLEAR_DISTANCE))) {
            dragFailedUntil = level.getGameTime() + 1200;
            return fail("drag_refused");
        }
        sub = Sub.ACT;
        activity = Behaviors.GRAVE_DRAG;
        return Step.RUNNING;
    }

    /**
     * Where to take hold: a side with a clear way to back off along, leading on from the death spot and, to begin with, away
     * from home. The side she is already on wins a tie; with no long way anywhere the longest serves.
     */
    private Vec3 dragStand(RemainsEntity corpse) {
        Vec3 spot = corpse.position(), gone = spot.subtract(corpse.deathSpot()).multiply(1, 0, 1);
        double want = Math.min(2.0, FarewellBalance.CLEAR_DISTANCE - gone.horizontalDistance());
        var home = body.habitat().shelter();
        Vec3 first = home == null ? body.position().subtract(spot) : spot.subtract(Vec3.atBottomCenterOf(home.getBlockPos()));
        double from = Math.atan2(first.z, first.x), spacing = (body.getBbWidth() + corpse.getBbWidth()) * 0.5 + 0.05;
        boolean touching = ContactGeometry.mouthGap(body, corpse) <= ContactGeometry.GRAB_MARGIN + 0.3;
        Vec3 best = null;
        double longest = 0.5;
        for (int turn : new int[]{0, 1, -1, 2, -2, 3, -3, 4}) {
            double angle = from + turn * Math.PI / 4;
            Vec3 way = new Vec3(Math.cos(angle), 0, Math.sin(angle));
            if (gone.horizontalDistance() > 0.5 && way.dot(gone.normalize()) < -0.2) continue;
            Vec3 at = spot.add(way.scale(spacing));
            Vec3 current = body.position().subtract(spot).multiply(1, 0, 1).normalize();
            if (touching && current.dot(way) > 0.92) at = body.position();
            else if (!SurfaceApproach.stands(body, at) || !travel.admits(body, at) || !SurfaceApproach.canApproach(body, at)) continue;
            double clear = DragRemains.lane(body, corpse, at, way, want);
            if (clear >= want) return at;
            if (clear > longest) {
                longest = clear;
                best = at;
            }
        }
        return best;
    }

    private Step tickClearStain(ServerLevel level) {
        var stain = DeathStains.byId(level, targetStain);
        if (sub != Sub.ACT) {
            if (stain == null || stain.wipeStage >= 3) return Step.DONE;
            var step = walkBeside("farewell_stain", stain.position, FarewellBalance.WIPE_AHEAD * height(), 0.8);
            if (step != Step.DONE) return step;
            SurfaceApproach.halt(body);
            sub = Sub.ACT;
            actTicks = 0;
            activity = Behaviors.GRAVE_WIPE;
        }
        var clip = ClipMarkers.of(body.subspecies().assetId(), "wipe_ground");
        if (stain != null) face(stain.position);
        int t = ++actTicks;
        if (stain != null) {
            if (!lick1Done && t >= clip.ticks("lick", 11)) {
                lick1Done = true;
                DeathStains.wipe(level, stain.id, 1);
            }
            if (!lick2Done && t >= clip.ticks("lick_again", 29)) {
                lick2Done = true;
                DeathStains.wipe(level, stain.id, 2);
            }
            if (t >= clip.ticks("clean", 84)) {
                DeathStains.wipe(level, stain.id, 3);
                speakOnce("grave_clear");
            }
        }
        return t >= clip.length() ? Step.DONE : Step.RUNNING;
    }

    private Step tickBuryBuild(ServerLevel level) {
        GraveBlockEntity grave = targetGrave != null && level.getBlockEntity(targetGrave) instanceof GraveBlockEntity g
                && g.isLeafGrave() ? g : null;
        RemainsEntity corpse = grave == null && targetCorpse != null && level.getEntity(targetCorpse) instanceof RemainsEntity r
                && r.isAlive() ? r : null;
        if (grave == null && corpse == null) return Step.DONE;
        if (grave != null) remember(worked, targetGrave.asLong());
        boolean adult = body.family().adult();
        // A load on its way is seen through to the end of its throw.
        if (sub == Sub.ACT && (activity == Behaviors.GRAVE_LAY || activity == Behaviors.GRAVE_LAY_SMALL)) {
            return lay(level, corpse, grave, adult);
        }
        if (adult ? corpse != null || !grave.finished() : !offered.contains(targetGrave.asLong())) {
            return hasMaterialInMouth(false) ? lay(level, corpse, grave, adult) : gather(level, false);
        }
        if (!adult || !leads(level, targetDead, grave.partner(), Vec3.atCenterOf(targetGrave))) return standBy();
        if (!grave.smoothed() || sub == Sub.ACT && activity == Behaviors.GRAVE_SMOOTH) return smooth(grave);
        if (sub == Sub.ACT && stickClip()) return placeStick(level, grave);
        if (grave.hasStick() || grave.noStick() || !knowsStick()) return standBy();
        if (hasMaterialInMouth(true)) return placeStick(level, grave);
        if (targetPickup == null && findNearbyPickup(level, true) == null) {
            // No stick to be had: the grave does without.
            grave.markNoStick();
            return Step.RUNNING;
        }
        return gather(level, true);
    }

    private boolean stickClip() {
        return activity == Behaviors.GRAVE_STICK || activity == Behaviors.GRAVE_STICK_PLANT;
    }

    private Step standBy() {
        mode = Mode.BURY_VIGIL;
        resetSub();
        return Step.RUNNING;
    }

    private Step gather(ServerLevel level, boolean stick) {
        var mouth = body.component(YukkuriComponents.MOUTH);
        if (!mouth.canHold(Purpose.GRAVE)) return fail("mouth_taken");
        // A dropped one close by serves for leaves and sticks alike.
        if (targetPickup == null || !targetPickup.isAlive() || !matchesItem(targetPickup.getItem(), stick)) {
            targetPickup = plants.active() ? null : findNearbyPickup(level, stick);
            sub = Sub.IDLE;
        }
        if (targetPickup != null) {
            if (body.position().subtract(targetPickup.position()).horizontalDistance() > 1.0) {
                var step = walkBeside("farewell_pickup", targetPickup.position(), 0.6, 0.9);
                if (step == Step.RUNNING) {
                    activity = Behaviors.FORAGE_SEEK;
                    return step;
                }
                if (step == Step.FAILED) {
                    outOfReach.add(targetPickup.getUUID());
                    targetPickup = null;
                    sub = Sub.IDLE;
                    return Step.RUNNING;
                }
            }
            travel.stop();
            sub = Sub.IDLE;
            ItemStack one = targetPickup.getItem().split(1);
            if (targetPickup.getItem().isEmpty()) targetPickup.discard();
            mouth.set(Purpose.GRAVE, one);
            targetPickup = null;
            return Step.RUNNING;
        }
        if (stick) return fail("no_stick");
        if (!plants.active()) {
            if (level.getGameTime() < gatherRetryAt) return Step.RUNNING;
            if (!plants.find(body.blockPosition(), 14, pos -> isLeafy(level.getBlockState(pos)))) {
                if (plants.refused()) return Step.RUNNING;
                gatherRetryAt = level.getGameTime() + 120;
                return fail("no_leaves");
            }
        }
        activity = Behaviors.FORAGE_HARVEST;
        ItemStack got = plants.tick();
        if (!got.isEmpty()) {
            mouth.set(Purpose.GRAVE, got.copyWithCount(1));
            if (got.getCount() > 1) ItemContact.releaseSupported(body, got.copyWithCount(got.getCount() - 1), 20);
        }
        return Step.RUNNING;
    }

    /** One load: thrown up from where the clip reaches the heap's middle; it joins the heap when it lands. */
    private Step lay(ServerLevel level, RemainsEntity corpse, GraveBlockEntity grave, boolean adult) {
        Vec3 goal = corpse != null ? corpse.position() : Vec3.atBottomCenterOf(targetGrave);
        if (sub != Sub.ACT) {
            double ahead = (adult ? FarewellBalance.LAY_AHEAD : FarewellBalance.SMALL_LAY_AHEAD) * height();
            // A little one's throw would have it standing on the grave: it stands at its side and the leaf lands on the near edge.
            if (grave != null) ahead = Math.max(ahead, 0.5 + body.getBbWidth() * 0.5 + 0.05);
            var step = walkBeside("farewell_lay", goal, ahead, 0.85);
            if (step != Step.DONE) return step;
            SurfaceApproach.halt(body);
            sub = Sub.ACT;
            actTicks = 0;
            landed = false;
            activity = adult ? Behaviors.GRAVE_LAY : Behaviors.GRAVE_LAY_SMALL;
        }
        var clip = ClipMarkers.of(body.subspecies().assetId(), adult ? "grave_lay" : "grave_lay_small");
        face(goal);
        int t = ++actTicks;
        if (t == clip.ticks("release", adult ? 17 : 20)) scatter(level, goal, 3);
        if (!landed && t >= clip.ticks("land", adult ? 24 : 25)) {
            landed = true;
            if (hasMaterialInMouth(false)) {
                ItemStack leaf = body.component(YukkuriComponents.MOUTH).takeOne(Purpose.GRAVE);
                scatter(level, goal, 8);
                boolean placed;
                if (corpse != null) {
                    BlockPos at = BlockPos.containing(corpse.getX(), corpse.getY() + .05, corpse.getZ());
                    placed = corpse.coverWithLeaves(body.getName().getString(), body.getDirection(), leaf);
                    if (placed) {
                        targetGrave = at;
                        targetCorpse = null;
                        remember(worked, at.asLong());
                    }
                } else if (adult) {
                    placed = grave.addLeafLoad(leaf);
                } else {
                    placed = grave.addOffering(leaf);
                    if (placed) remember(offered, targetGrave.asLong());
                }
                if (!placed) {
                    // The heap filled meanwhile, or the ground takes none: the leaf is set down, not lost.
                    ItemContact.releaseSupported(body, leaf, 20);
                    if (corpse != null) return fail("no_cover");
                }
            }
        }
        if (t >= clip.length()) {
            sub = Sub.IDLE;
        }
        return Step.RUNNING;
    }

    private static void scatter(ServerLevel level, Vec3 at, int count) {
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.OAK_LEAVES.defaultBlockState()),
                at.x, at.y + .35, at.z, count, .15, .1, .15, .01);
    }

    private Step smooth(GraveBlockEntity grave) {
        Vec3 goal = Vec3.atBottomCenterOf(targetGrave);
        if (sub != Sub.ACT) {
            // Close enough that the cheek is on the leaves.
            double reach = grave.sourceScale() * 7.5 / 16 + body.getBbWidth() * 0.5 + 0.05;
            var step = walkBeside("farewell_smooth", goal, reach, 0.75);
            if (step != Step.DONE) return step;
            SurfaceApproach.halt(body);
            sub = Sub.ACT;
            actTicks = 0;
            activity = Behaviors.GRAVE_SMOOTH;
        }
        face(goal);
        if (++actTicks >= ClipMarkers.of(body.subspecies().assetId(), "grave_smooth").length() * 2) {
            grave.markSmoothed();
            sub = Sub.IDLE;
        }
        return Step.RUNNING;
    }

    /**
     * The stick: tossed up onto the heap or planted beside it, by her temper and body. She stands exactly where the chosen clip
     * brings the stick to the heap, and the grave takes it where that clip leaves it.
     */
    private Step placeStick(ServerLevel level, GraveBlockEntity grave) {
        Vec3 goal = Vec3.atBottomCenterOf(targetGrave);
        if (sub == Sub.IDLE) {
            var p = body.life().personality();
            tossing = FarewellBalance.tossFits(grave.sourceScale(), scale()) && FarewellBalance.tossesStick(
                    p.temperament().patient(), body.life().energy(), p.boldness(), p.intelligence(), scale(),
                    body.getRandom().nextDouble());
        }
        String clipId = tossing ? "grave_stick" : "grave_stick_plant";
        var clip = ClipMarkers.of(body.subspecies().assetId(), clipId);
        double side = clip.parameters().getOrDefault("side", 0f), height = height();
        if (sub == Sub.IDLE) {
            if (!chooseStickStand(goal, side, height)) return Step.FAILED;
            sub = Sub.APPROACH;
        }
        if (sub == Sub.APPROACH) {
            var step = walk("farewell_stick", stand, 0.75, 0.3);
            if (step == Step.FAILED) sub = Sub.IDLE;
            if (step != Step.DONE) return step;
            sub = Sub.DOCK;
            dockTicks = 0;
        }
        if (sub == Sub.DOCK) {
            double off = body.position().subtract(stand).horizontalDistance();
            if (off > 0.06 && ++dockTicks < 40 && SurfaceApproach.tryStraightStep(body, stand, 0.4)) return Step.RUNNING;
            SurfaceApproach.halt(body);
            SurfaceApproach.face(body, standYaw);
            if (Math.abs(Mth.wrapDegrees(body.yBodyRot - standYaw)) > 4 && ++dockTicks < 80) return Step.RUNNING;
            sub = Sub.ACT;
            actTicks = 0;
            stickFoot = null;
            activity = tossing ? Behaviors.GRAVE_STICK : Behaviors.GRAVE_STICK_PLANT;
            GameplayLog.event(body, DOMAIN, "grave stick way={} grave={} patient={} energy={} off={}", tossing ? "toss" : "plant",
                    targetGrave.toShortString(), String.format(Locale.ROOT, "%.2f", body.life().personality().temperament().patient()),
                    Math.round(body.life().energy()), String.format(Locale.ROOT, "%.2f", off));
        }
        SurfaceApproach.face(body, standYaw);
        int t = ++actTicks;
        int release = clip.ticks("release", tossing ? 23 : 188), free = clip.ticks("free", tossing ? 54 : 188);
        if (t == release) {
            double ahead = clip.parameters().getOrDefault("hole", 1f), sunk = clip.parameters().getOrDefault("sunk", 0f);
            double[] foot = FarewellBalance.clipOffset(side, ahead, body.yBodyRot);
            stickFoot = body.position().add(foot[0] * height, -sunk * height, foot[1] * height);
            stickYaw = body.yBodyRot;
            stickLean = clip.parameters().getOrDefault("lean", 6f);
        }
        if (tossing && t == clip.ticks("land", 40) && stickFoot != null) {
            scatter(level, new Vec3(stickFoot.x, goal.y + .2, stickFoot.z), 6);
        }
        if (t >= free) standStick(grave);
        if (t >= clip.length()) {
            sub = Sub.IDLE;
        }
        return Step.RUNNING;
    }

    /** The clip's stand, turning about the heap from the side she comes from until one can be reached. */
    private boolean chooseStickStand(Vec3 goal, double side, double height) {
        float from = SurfaceApproach.yaw(body.position(), goal);
        for (float turn : new float[]{0, 45, -45, 90, -90, 135, -135, 180}) {
            float yaw = from + turn;
            double[] heap = FarewellBalance.clipOffset(side, FarewellBalance.STICK_AHEAD, yaw);
            Vec3 at = goal.subtract(heap[0] * height, 0, heap[1] * height);
            if (body.position().subtract(at).horizontalDistance() > 0.3
                    && !(SurfaceApproach.stands(body, at) && travel.admits(body, at) && SurfaceApproach.canApproach(body, at)))
                continue;
            stand = at;
            standYaw = yaw;
            return true;
        }
        GameplayLog.limited(body, DOMAIN, "no_stand", 200, "no stand intent=farewell_stick from={} goal={}",
                GameplayLog.at(body.position()), GameplayLog.at(goal));
        return false;
    }

    /** The stick leaves her for the grave where the clip brought it (at {@code free}, or at once if she is cut off with it in the air). */
    private void standStick(GraveBlockEntity grave) {
        if (stickFoot == null || !hasMaterialInMouth(true)) return;
        ItemStack stick = body.component(YukkuriComponents.MOUTH).takeOne(Purpose.GRAVE);
        if (grave.addStick(stick, stickFoot.subtract(Vec3.atBottomCenterOf(grave.getBlockPos())), stickYaw, stickLean,
                (float) scale())) {
            speakOnce("grave_bury");
        } else {
            ItemContact.releaseSupported(body, stick, 20);
        }
        stickFoot = null;
    }

    private Step tickVigil(ServerLevel level) {
        if (targetGrave == null || !(level.getBlockEntity(targetGrave) instanceof GraveBlockEntity grave)) return Step.DONE;
        Vec3 goal = Vec3.atBottomCenterOf(targetGrave);
        if (sub != Sub.ACT) {
            double near = grave.sourceScale() * 7.5 / 16 + body.getBbWidth() * 0.5 + 0.5;
            // With no way closer she stands where she is.
            var step = walkBeside("farewell_vigil", goal, near, 0.7);
            if (step == Step.RUNNING) return step;
            SurfaceApproach.halt(body);
            sub = Sub.ACT;
            actTicks = 0;
        }
        face(goal);
        activity = Behaviors.GRAVE_VIGIL;
        if (++actTicks < ClipMarkers.of(body.subspecies().assetId(), "grave_vigil").length()) return Step.RUNNING;
        // Waiting on an unfinished heap is not the farewell: she stands there again when it is done.
        if (!complete(grave)) return Step.DONE;
        remember(mourned, targetGrave.asLong());
        if (!body.family().adult() || !leads(level, targetDead, grave.partner(), goal)) return Step.DONE;
        Migration.recordBurial(level, body, targetGrave, lastBond);
        leaveTo = beside(goal, body.position().subtract(goal).horizontalDistance() + 2.5);
        mode = Mode.LAST_LOOK;
        resetSub();
        return Step.RUNNING;
    }

    /** A few steps off, her back to the grave, and one look back over the shoulder. */
    private Step tickLastLook() {
        Vec3 goal = Vec3.atBottomCenterOf(targetGrave);
        if (sub != Sub.ACT) {
            var step = walk("farewell_leave", leaveTo, 0.7, 0.4);
            if (step == Step.RUNNING) return step;
            SurfaceApproach.halt(body);
            sub = Sub.ACT;
            actTicks = 0;
        }
        SurfaceApproach.face(body, SurfaceApproach.yaw(goal, body.position()));
        activity = Behaviors.GRAVE_LAST_LOOK;
        if (++actTicks < ClipMarkers.of(body.subspecies().assetId(), "grave_last_look").length()) return Step.RUNNING;
        GameplayLog.event(body, DOMAIN, "farewell finished grave={} dead={}", targetGrave.toShortString(), targetDead);
        return Step.DONE;
    }

    private Step tickPassingPause() {
        SurfaceApproach.halt(body);
        face(Vec3.atBottomCenterOf(targetGrave));
        activity = Behaviors.GRAVE_VIGIL;
        int length = ClipMarkers.of(body.subspecies().assetId(), "grave_vigil").length();
        return ++actTicks >= Math.max(40, length / 2) ? Step.DONE : Step.RUNNING;
    }

    private boolean hasMaterialInMouth(boolean stick) {
        var mouth = body.component(YukkuriComponents.MOUTH);
        return mouth.purpose() == Purpose.GRAVE && matchesItem(mouth.stack(Purpose.GRAVE), stick);
    }

    private static boolean matchesItem(ItemStack stack, boolean stick) {
        if (stack.isEmpty()) return false;
        return stick ? stack.is(Items.STICK)
                : stack.is(ItemTags.LEAVES) || stack.is(Items.SHORT_GRASS) || stack.is(Items.FERN);
    }

    private static boolean isLeafy(BlockState state) {
        return state.is(BlockTags.LEAVES) || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.FERN);
    }

    private ItemEntity findNearbyPickup(ServerLevel level, boolean stick) {
        var box = body.getBoundingBox().inflate(SCAN_RANGE, 3, SCAN_RANGE);
        return level.getEntitiesOfClass(ItemEntity.class, box,
                e -> e.isAlive() && !e.isInWaterOrBubble() && !outOfReach.contains(e.getUUID())
                        && matchesItem(e.getItem(), stick))
                .stream().min(Comparator.comparingDouble(body::distanceToSqr)).orElse(null);
    }

    private boolean hasReachablePlant(ServerLevel level) {
        BlockPos c = body.blockPosition();
        for (var p : BlockPos.betweenClosed(c.offset(-8, -1, -8), c.offset(8, 2, 8))) {
            if (level.hasChunkAt(p) && !level.getBlockState(p).is(ModBlocks.GRAVE.get()) && isLeafy(level.getBlockState(p))) return true;
        }
        return false;
    }

    private void speakOnce(String event) {
        if (spokeLine) return;
        spokeLine = true;
        Performances.play(body, "sad." + event, Facts.of(event));
    }

    private static <T> void remember(Set<T> set, T value) {
        set.add(value);
        if (set.size() > MAX_REMEMBERED) set.remove(set.iterator().next());
    }

    private void resetSub() {
        travel.stop();
        plants.stop();
        sub = Sub.IDLE;
        actTicks = 0;
        targetPickup = null;
        lick1Done = lick2Done = landed = false;
        stickFoot = null;
        activity = null;
    }

    /** Breaking off leaves nothing in her mouth (she must be able to eat): a stick already thrown is the grave's, the rest is set down. */
    @Override
    public void end(String reason) {
        if (stickFoot != null && targetGrave != null && body.level().getBlockEntity(targetGrave) instanceof GraveBlockEntity grave) {
            standStick(grave);
        }
        body.component(YukkuriComponents.MOUTH).releaseItems(Purpose.GRAVE, 20);
        mode = Mode.NONE;
        held = null;
        resetSub();
        departure.stop();
        targetDead = null;
        targetCorpse = null;
        targetGrave = null;
        targetStain = -1;
        outOfReach.clear();
        // One act done, the next is wanted at once: without this she would stop bearing the smell until the next look around.
        if (reason.equals("done") && body.level() instanceof ServerLevel level) {
            found = present() ? look(level) : null;
            scanCooldown = SCAN_PERIOD;
        }
    }

    /** Fright, pain, a command, death: whatever she was doing about it is broken off. */
    public void interrupt(String reason) {
        if (active()) end(reason);
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putLongArray("Worked", worked.stream().mapToLong(Long::longValue).toArray());
        tag.putLongArray("Mourned", mourned.stream().mapToLong(Long::longValue).toArray());
        tag.putLongArray("Offered", offered.stream().mapToLong(Long::longValue).toArray());
        return tag;
    }

    public void load(CompoundTag tag) {
        load(worked, tag, "Worked");
        load(mourned, tag, "Mourned");
        load(offered, tag, "Offered");
    }

    private static void load(Set<Long> set, CompoundTag tag, String key) {
        set.clear();
        for (long packed : tag.getLongArray(key)) set.add(packed);
    }
}
