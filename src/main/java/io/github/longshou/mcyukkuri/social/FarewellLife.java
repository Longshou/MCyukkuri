package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.body.DeathStains;
import io.github.longshou.mcyukkuri.body.GraveBlockEntity;
import io.github.longshou.mcyukkuri.body.RemainsRot;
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
 * Self-driven farewell to a dead relative after the first grief (user 2026-12-30, 2027-01-01): clearing away, burying and leaving,
 * leaving without burying, drawing near in grief for a while, or taking up life again are all natural ends driven by the weights of
 * the moment and physical ability. Nothing is forced and no mode holds the young: the dead body pulls by weight and competes freely
 * with eating, drinking, sleeping, shelter, loneliness, play and wandering.
 */
public final class FarewellLife extends DriveGoal implements MotorOwner {
    public static final String DOMAIN = "farewell";
    private static final double SCAN_RANGE = 16.0;
    private static final int SCAN_PERIOD = 20;
    private static final int MAX_REMEMBERED = 16;
    private static final int[] LEAVE_ANGLES = {0, 45, -45, 90, -90, 135, -135, 180};

    private enum Mode { NONE, CLEAR_CORPSE, CLEAR_STAIN, BURY_BUILD, BURY_VIGIL, LAST_LOOK, DRAW_NEAR, LEAVE_PLACE }
    private enum Sub { IDLE, APPROACH, DOCK, ACT }

    /** What the last look around found: the want, its chooser weight, and whose body it is about. */
    private record Found(String intent, Object target, double weight, UUID dead) {}

    private final YukkuriEntity body;
    private final PlantBedding plants;
    private final GoTo.Travel travel = new GoTo.Travel();
    /** Dropped leaves and sticks this task found no way to. */
    private final Set<UUID> outOfReach = new HashSet<>();
    /** The dead whose place she has left, and cooldowns for repeated failed tries or between quiet visits. */
    private final Set<UUID> leftBehind = new LinkedHashSet<>();
    private long leaveFailedUntil, drawAgainAt;

    private Found found;
    private Found held;
    private Mode mode = Mode.NONE;
    private Sub sub = Sub.IDLE;
    private String activity;
    private int actTicks, dockTicks, scanCooldown, visitTicks;
    private boolean landed, spokeLine, lick1Done, lick2Done;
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
    }

    @Override public String ownerId() { return DOMAIN; }
    @Override public boolean active() { return mode != Mode.NONE; }
    /** Placing herself for a clip or playing it: the clip counts on her staying where she is, so she is not idle for a passer-by. */
    public boolean acting() { return active() && (sub == Sub.DOCK || sub == Sub.ACT) && mode != Mode.DRAW_NEAR; }
    public String activity() { return active() ? activity : null; }
    @Override public Commitment commitment() { return mode == Mode.LAST_LOOK ? Commitment.SOFT : Commitment.NONE; }

    /** Whether she is actively working on this dead one's clearing or burial (holds breath against fresh corpse smell while working). */
    public boolean tends(UUID dead) {
        if (dead == null) return false;
        return switch (mode) {
            case CLEAR_CORPSE, CLEAR_STAIN, BURY_BUILD -> dead.equals(targetDead);
            case NONE -> found != null && dead.equals(found.dead()) && isWorkIntent(found.intent());
            default -> false;
        };
    }

    private static boolean isWorkIntent(String intent) {
        return "clear_corpse".equals(intent) || "clear_stain".equals(intent) || "bury_build".equals(intent);
    }

    public void clock() {
        if (!(body.level() instanceof ServerLevel level) || --scanCooldown > 0) return;
        scanCooldown = SCAN_PERIOD;
        found = !active() && present() ? look(level) : null;
    }

    @Override public boolean stillValid() { return active() && eligible(); }

    @Override
    protected boolean eligible() { return present() && fitToAct(); }

    /** Whether her mind is her own to attend to the dead at all. */
    private boolean present() {
        return !body.level().isClientSide && body.isAlive() && !body.inert() && !body.body().dying()
                && !body.isPassenger() && !body.isInWaterOrBubble() && !body.isOnFire()
                && !body.life().isSleeping() && !body.isPanicking() && !body.profile().houseBody()
                && !body.profile().dangerToYukkuri() && !body.profile().aquatic()
                && !body.pet().isPet() && body.pet().owner() == null;
    }

    /** Whether she is up to working or walking for it now: eating, rest, safety and daylight come first. */
    private boolean fitToAct() {
        var life = body.life();
        return FarewellBalance.canActNow(
                life.nutrition(), life.energy(), body.danger().homeDanger(),
                body.level().isNight(), life.temperature().freezing(),
                body.body().weak());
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
        if (!fitToAct()) return null;
        double myScale = scale();
        boolean mouthFree = body.component(YukkuriComponents.MOUTH).canHold(Purpose.GRAVE);
        boolean alone = hasNoLivingAdultKin(level);

        // 1. Existing leaf grave of kin: continue work if able, lay one small leaf if unable to cover, or stand vigil if finished.
        var grave = mouthFree ? nearestGrave(level, this::hasWorkAt) : null;
        if (grave != null) {
            double weight = FarewellBalance.workWeight(0.85);
            return new Found("bury_build", grave.getBlockPos(), weight, grave.identity());
        }

        // 2. Unburied kin corpse: every natural end competes by the weights of the moment and physical ability.
        var corpse = findKinCorpse(level);
        if (corpse != null && firstGriefPassed(corpse.identity())) {
            var decision = weighFor(level, corpse, alone);
            boolean canDrag = mouthFree && level.getGameTime() >= dragFailedUntil
                    && FarewellBalance.canDrag(myScale, corpseScale(corpse), body.life().energy(), healthRatio(), body.body().weak());
            boolean canCover = mouthFree && corpse.leafCoverable()
                    && FarewellBalance.canCover(myScale, corpseScale(corpse));

            Found best = switch (decision.choice()) {
                case BURY_AND_LEAVE -> canCover ? new Found("bury_build", corpse.getUUID(),
                        FarewellBalance.workWeight(decision.buryScore()), corpse.identity()) : null;
                case CLEAR -> canDrag ? new Found("clear_corpse", corpse.getUUID(),
                        FarewellBalance.workWeight(decision.clearScore()), corpse.identity()) : null;
                case LEAVE -> body.status().identity().free() && !leftBehind.contains(corpse.identity())
                        && level.getGameTime() >= leaveFailedUntil
                        ? new Found("leave_place", corpse.getUUID(),
                                FarewellBalance.leaveWeight(decision.leaveScore()), corpse.identity()) : null;
                case DRAW_NEAR -> level.getGameTime() >= drawAgainAt
                        ? new Found("draw_near", corpse.getUUID(),
                                FarewellBalance.drawNearWeight(decision.drawNearScore()), corpse.identity()) : null;
                case NONE -> null;
            };
            if (best == null && decision.choice() == FarewellBalance.Choice.NONE) {
                if (body.family().adult()) {
                    GameplayLog.limited(body, DOMAIN, "passed_on:" + corpse.identity(), 2400,
                            "passed on dead={} clear={} bury={} leave={} draw={}", corpse.identity(),
                            fmt(decision.clearScore()), fmt(decision.buryScore()),
                            fmt(decision.leaveScore()), fmt(decision.drawNearScore()));
                }
            }
            if (best != null) return best;
        }

        // 3. Remaining ground stain of kin (never her own — DeathStains.findForKin excludes self).
        if (mouthFree) {
            var stain = DeathStains.findForKin(level, body, SCAN_RANGE);
            if (stain != null && firstGriefPassed(stain.deadId) && !bodyLiesOn(level, stain)) {
                double score = stainScore(level, stain);
                if (score >= FarewellBalance.MIN_CHOICE_SCORE) {
                    return new Found("clear_stain", stain.id, FarewellBalance.workWeight(score), stain.deadId);
                }
            }
        }

        // 4. Finished grave of kin: leave or draw near if alone, else pause once while passing near.
        var anyGrave = nearestGrave(level, g -> true);
        if (anyGrave != null && firstGriefPassed(anyGrave.identity()) && !leftBehind.contains(anyGrave.identity())) {
            if (alone && body.status().identity().free()) {
                var d = weighForGrave(level, anyGrave, true);
                if (d.choice() == FarewellBalance.Choice.LEAVE && level.getGameTime() >= leaveFailedUntil) {
                    return new Found("leave_place", anyGrave.getBlockPos(),
                            FarewellBalance.leaveWeight(d.leaveScore()), anyGrave.identity());
                }
                if (d.drawNearScore() >= FarewellBalance.MIN_DRAW_SCORE && level.getGameTime() >= drawAgainAt) {
                    return new Found("draw_near", anyGrave.getBlockPos(),
                            FarewellBalance.drawNearWeight(d.drawNearScore()), anyGrave.identity());
                }
            }
            if (complete(anyGrave) && !mourned.contains(anyGrave.getBlockPos().asLong())
                    && body.distanceToSqr(Vec3.atCenterOf(anyGrave.getBlockPos())) <= 8.0 * 8.0
                    && Senses.sees(body, Vec3.atCenterOf(anyGrave.getBlockPos()),
                            p -> p.equals(anyGrave.getBlockPos()) || p.equals(anyGrave.getBlockPos().below()), null)) {
                return new Found("draw_near", anyGrave.getBlockPos(), 36.0, null);
            }
        }
        return null;
    }

    /** True when a young body has no living adult relative near enough to look to. */
    private boolean hasNoLivingAdultKin(ServerLevel level) {
        if (body.family().adult()) return false;
        var family = body.family();
        if (!family.orphaned() || family.caregiverIds().length > 2) return false;
        var families = FamilyData.get(level);
        return level.getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(SCAN_RANGE, 4, SCAN_RANGE),
                y -> y != body && y.isAlive() && y.family().adult() && families.socialKin(body.getUUID(), y.getUUID())).isEmpty();
    }

    private boolean grownAtWork(UUID dead, BlockPos at) {
        return !level().getEntitiesOfClass(YukkuriEntity.class, new AABB(at).inflate(14, 4, 14), y -> y != body && y.isAlive()
                && y.family().adult() && y.component(YukkuriComponents.FAREWELL).tends(dead)).isEmpty();
    }

    /** Whether there is something left for her to do at this heap (by physical ability, not age). */
    private boolean hasWorkAt(GraveBlockEntity grave) {
        if (!firstGriefPassed(grave.identity())) return false;
        long at = grave.getBlockPos().asLong();
        boolean able = FarewellBalance.canCover(scale(), grave.sourceScale());
        if (!able && !complete(grave)) {
            return !offered.contains(at) && !body.body().weak() && grownAtWork(grave.identity(), grave.getBlockPos());
        }
        if (!grave.finished()) return able;
        if (!complete(grave)) return able && leads(level(), grave.identity(), grave.partner(), Vec3.atCenterOf(grave.getBlockPos()));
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

    private double griefLevel(UUID dead) {
        if (dead == null) return 0.08;
        return switch (body.mind().feeling().griefStageFor(dead)) {
            case ONSET, PEAK -> 1.0;
            case EASING -> 0.65;
            case FADING -> 0.30;
            case NONE -> 0.08;
        };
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

    private static double corpseScale(RemainsEntity corpse) {
        if (corpse == null) return 1.0;
        var d = corpse.data();
        return d.contains("SourceScale") ? Math.max(0.1, d.getFloat("SourceScale")) : 1.0;
    }

    private double stainScore(ServerLevel level, DeathStains.Stain stain) {
        float bond = Bonds.corpseCloseness(body, stain.deadId, stain.partnerId);
        var p = body.life().personality();
        double ctrl = p.selfControl() / 100.0;
        double home = homeQuality();
        return 0.25 + 0.30 * ctrl + 0.25 * home + 0.15 * bond - 0.20 * body.danger().homeDanger();
    }

    private float homeQuality() {
        var shelter = body.habitat().shelter();
        if (shelter == null || !shelter.sound() || shelter.flooded()) return 0.25f;
        float q = 0.5f;
        if (shelter.insulated()) q += 0.2f;
        var pile = shelter.pile();
        if (pile != null && pile.food() >= 4) q += 0.2f;
        if (shelter.moisture() < 60) q += 0.1f;
        return q;
    }

    private FarewellBalance.Decision weighFor(ServerLevel level, RemainsEntity corpse, boolean alone) {
        boolean leaves = corpse.leafCoverable()
                && (hasMaterialInMouth(false) || findNearbyPickup(level, false) != null || hasReachablePlant(level));
        boolean stick = hasMaterialInMouth(true) || findNearbyPickup(level, true) != null;
        return weighTarget(level, corpse.identity(), partnerOf(corpse), corpseScale(corpse), alone, leaves, stick);
    }

    private FarewellBalance.Decision weighForGrave(ServerLevel level, GraveBlockEntity grave, boolean alone) {
        return weighTarget(level, grave.identity(), grave.partner(), grave.sourceScale(), alone, false, false);
    }

    private FarewellBalance.Decision weighTarget(ServerLevel level, UUID dead, UUID partner, double targetScale,
                                                 boolean alone, boolean leaves, boolean stick) {
        float bond = Bonds.corpseCloseness(body, dead, partner);
        var p = body.life().personality();
        int livingChildren = 0;
        boolean hasNewborn = false;
        for (var childId : FamilyData.get(level).children(body.getUUID())) {
            if (level.getEntity(childId) instanceof YukkuriEntity child && child.isAlive()) {
                livingChildren++;
                if (child.family().stage() == FamilyLife.Stage.BABY && child.family().age() < 6000) hasNewborn = true;
            }
        }
        return FarewellBalance.weigh(new FarewellBalance.Inputs(
                bond, body.life().energy(), body.life().nutrition(),
                scale(), targetScale, healthRatio(), body.body().weak(),
                p.selfControl(), p.attachment(), p.boldness(),
                homeQuality(), livingChildren, body.danger().homeDanger(),
                RemainsRot.feltPressure(body, body.position()), griefLevel(dead),
                body.mind().aloneness(), alone,
                hasNewborn, body.life().temperature().freezing(),
                leaves, stick, body.status().identity().free()));
    }

    /** One of those able to work this farewell leads: partner, leader, parent, then the closest and most composed. */
    private boolean leads(ServerLevel level, UUID dead, UUID partner, Vec3 around) {
        double mine = leadScore(body, dead, partner);
        var box = new AABB(around, around).inflate(14, 4, 14);
        for (var other : level.getEntitiesOfClass(YukkuriEntity.class, box, y -> y != body && y.isAlive()
                && FarewellBalance.canCover(y.getScale() * y.growthScale(), 1.0)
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
            case "draw_near" -> {
                if (want.target() instanceof UUID id && level().getEntity(id) instanceof RemainsEntity corpse) {
                    targetCorpse = id;
                    targetDead = corpse.identity();
                    visitTicks = FarewellBalance.drawVisitTicks(body.life().personality().attachment(), griefLevel(targetDead));
                } else if (want.target() instanceof BlockPos pos && level().getBlockEntity(pos) instanceof GraveBlockEntity grave) {
                    targetGrave = pos;
                    targetDead = null; // passing pause on a finished grave unless orphaned
                    if (hasNoLivingAdultKin(level())) {
                        targetDead = grave.identity();
                        visitTicks = FarewellBalance.drawVisitTicks(body.life().personality().attachment(), griefLevel(targetDead));
                    } else {
                        remember(mourned, pos.asLong());
                        visitTicks = Math.max(40, ClipMarkers.of(body.subspecies().assetId(), "grave_vigil").length() / 2);
                    }
                } else {
                    return false;
                }
                mode = Mode.DRAW_NEAR;
            }
            case "leave_place" -> {
                if (want.target() instanceof UUID id && level().getEntity(id) instanceof RemainsEntity corpse) {
                    targetCorpse = id;
                    targetDead = corpse.identity();
                } else if (want.target() instanceof BlockPos pos && level().getBlockEntity(pos) instanceof GraveBlockEntity grave) {
                    targetGrave = pos;
                    targetDead = grave.identity();
                } else {
                    return false;
                }
                Vec3 spot = sorrowSpot();
                leaveTo = spot == null ? null : chooseLeaveTarget(spot);
                if (leaveTo == null) {
                    leaveFailedUntil = level().getGameTime() + 600;
                    return false;
                }
                mode = Mode.LEAVE_PLACE;
            }
            default -> { return false; }
        }
        held = new Found(want.intentId(), want.target(), want.desire(), targetDead);
        found = null;
        GameplayLog.event(body, DOMAIN, "begin {} dead={} target={} w={}",
                want.intentId(), targetDead, want.target(), fmt(want.desire()));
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
            case DRAW_NEAR -> tickDrawNear(level);
            case LEAVE_PLACE -> tickLeavePlace(level);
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
                        GameplayLog.at(body.position()), GameplayLog.at(goal), fmt(distance));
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
    private double healthRatio() { return Math.clamp(body.getHealth() / Math.max(1f, body.getMaxHealth()), 0.0, 1.0); }
    private double height() { return FarewellBalance.BODY_HEIGHT * scale(); }
    private static String fmt(double v) { return String.format(Locale.ROOT, "%.2f", v); }

    /** Where its dead one lies, as a body or under leaves. */
    private Vec3 sorrowSpot() {
        if (targetCorpse != null) {
            return level().getEntity(targetCorpse) instanceof RemainsEntity r && r.isAlive() ? r.position() : null;
        }
        return targetGrave != null && level().getBlockEntity(targetGrave) instanceof GraveBlockEntity
                ? Vec3.atBottomCenterOf(targetGrave) : null;
    }

    /** Picks a dry walkable point beyond {@link FarewellBalance#LEAVE_DISTANCE} blocks away from {@code spot}. */
    private Vec3 chooseLeaveTarget(Vec3 spot) {
        Vec3 away = body.position().subtract(spot).multiply(1, 0, 1);
        Vec3 dir = away.lengthSqr() > 1e-4 ? away.normalize() : Vec3.directionFromRotation(0, body.getRandom().nextFloat() * 360f);
        int range = FarewellBalance.LEAVE_DISTANCE + 2;
        for (int angle : LEAVE_ANGLES) {
            Vec3 aim = spot.add(dir.yRot((float) Math.toRadians(angle)).scale(range));
            if (!body.level().hasChunkAt(BlockPos.containing(aim))) continue;
            Vec3 floor = SurfaceApproach.floor(body, aim);
            if (floor == null || floor.subtract(spot).horizontalDistance() < FarewellBalance.LEAVE_DISTANCE) continue;
            if (!SurfaceApproach.hasDryBankBuffer(body, floor, body.getMaxFallDistance())) continue;
            if (travel.admits(body, floor)) return floor;
        }
        return null;
    }

    /** Walking away from the sorrow spot: interruptible at any tick by hunger, danger, rest or a stronger pull back. */
    private Step tickLeavePlace(ServerLevel level) {
        Vec3 spot = sorrowSpot();
        if (spot == null) return Step.DONE;
        if (body.position().subtract(spot).horizontalDistance() >= FarewellBalance.LEAVE_DISTANCE) {
            travel.stop();
            remember(leftBehind, targetDead);
            body.habitat().release();
            body.life().releaseHome();
            GameplayLog.event(body, DOMAIN, "left without burying dead={} at={} alone={}",
                    targetDead, GameplayLog.at(body.position()), hasNoLivingAdultKin(level));
            return Step.DONE;
        }
        double speed = 0.75 + 0.15 * Math.clamp((body.life().energy() - 20f) / 60f, 0f, 1f);
        var step = walk("farewell_leave", leaveTo, speed, 1.0);
        if (step == Step.FAILED) {
            leaveFailedUntil = level.getGameTime() + 600;
            return fail("no_way_out");
        }
        if (step == Step.DONE && body.position().subtract(spot).horizontalDistance() < FarewellBalance.LEAVE_DISTANCE) {
            Vec3 next = chooseLeaveTarget(spot);
            if (next == null) {
                leaveFailedUntil = level.getGameTime() + 600;
                return fail("no_way_out");
            }
            leaveTo = next;
        }
        return Step.RUNNING;
    }

    /** Quiet visit beside the dead body or grave (never locked; ends naturally after a short beat so she can eat, rest or wander). */
    private Step tickDrawNear(ServerLevel level) {
        Vec3 spot = sorrowSpot();
        if (spot == null) return Step.DONE;
        boolean passingPause = targetDead == null;
        if (sub != Sub.ACT && !passingPause) {
            double reach = body.getBbWidth() * 0.5 + (targetCorpse != null ? level.getEntity(targetCorpse).getBbWidth() * 0.5 : 0.5) + 0.1;
            var step = walkBeside("farewell_draw_near", spot, reach, 0.7);
            if (step == Step.RUNNING) return step;
            SurfaceApproach.halt(body);
            sub = Sub.ACT;
            actTicks = 0;
        } else if (sub != Sub.ACT) {
            SurfaceApproach.halt(body);
            sub = Sub.ACT;
            actTicks = 0;
        }
        face(spot);
        activity = passingPause ? Behaviors.GRAVE_VIGIL : Behaviors.MOURN_LISTLESS;
        if (++actTicks < visitTicks) return Step.RUNNING;
        if (!passingPause) {
            double smell = RemainsRot.feltPressure(body, body.position());
            drawAgainAt = level.getGameTime() + FarewellBalance.drawCooldownTicks(
                    body.life().personality().attachment(), griefLevel(targetDead), smell);
            GameplayLog.event(body, DOMAIN, "drew near dead={} for={} dist={}",
                    targetDead, actTicks, fmt(body.position().subtract(spot).horizontalDistance()));
        }
        return Step.DONE;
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
                if (gone - draggedFrom > 0.4) {
                    sub = Sub.IDLE;
                    return Step.RUNNING;
                }
                dragFailedUntil = level.getGameTime() + 1200;
                return fail("drag_short");
            }
            remember(clearedCorpses, corpse.getUUID());
            if (!spokeLine) {
                spokeLine = true;
                Performances.play(body, "sad.grave_clear", Facts.of("grave_clear"));
            }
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
                if (!spokeLine) {
                    spokeLine = true;
                    Performances.play(body, "sad.grave_clear", Facts.of("grave_clear"));
                }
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
        double bodyScale = grave != null ? grave.sourceScale() : corpseScale(corpse);
        boolean able = FarewellBalance.canCover(scale(), bodyScale);
        // A load on its way is seen through to the end of its throw.
        if (sub == Sub.ACT && (activity == Behaviors.GRAVE_LAY || activity == Behaviors.GRAVE_LAY_SMALL)) {
            return lay(level, corpse, grave, able);
        }
        if (able ? corpse != null || !grave.finished() : grave != null && !offered.contains(targetGrave.asLong())) {
            return hasMaterialInMouth(false) ? lay(level, corpse, grave, able) : gather(level, false);
        }
        if (grave == null || !able || !leads(level, targetDead, grave.partner(), Vec3.atCenterOf(targetGrave))) {
            return grave == null ? Step.DONE : standBy();
        }
        if (!grave.smoothed() || sub == Sub.ACT && activity == Behaviors.GRAVE_SMOOTH) return smooth(grave);
        if (sub == Sub.ACT && stickClip()) return placeStick(level, grave);
        if (grave.hasStick() || grave.noStick() || !knowsStick()) return standBy();
        if (hasMaterialInMouth(true)) return placeStick(level, grave);
        if (targetPickup == null && findNearbyPickup(level, true) == null) {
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
    private Step lay(ServerLevel level, RemainsEntity corpse, GraveBlockEntity grave, boolean able) {
        Vec3 goal = corpse != null ? corpse.position() : Vec3.atBottomCenterOf(targetGrave);
        if (sub != Sub.ACT) {
            double ahead = (able ? FarewellBalance.LAY_AHEAD : FarewellBalance.SMALL_LAY_AHEAD) * height();
            if (grave != null) ahead = Math.max(ahead, 0.5 + body.getBbWidth() * 0.5 + 0.05);
            var step = walkBeside("farewell_lay", goal, ahead, 0.85);
            if (step != Step.DONE) return step;
            SurfaceApproach.halt(body);
            sub = Sub.ACT;
            actTicks = 0;
            landed = false;
            activity = able ? Behaviors.GRAVE_LAY : Behaviors.GRAVE_LAY_SMALL;
        }
        var clip = ClipMarkers.of(body.subspecies().assetId(), able ? "grave_lay" : "grave_lay_small");
        face(goal);
        int t = ++actTicks;
        if (t == clip.ticks("release", able ? 17 : 20)) scatter(level, goal, 3);
        if (!landed && t >= clip.ticks("land", able ? 24 : 25)) {
            landed = true;
            if (hasMaterialInMouth(false)) {
                ItemStack leaf = body.component(YukkuriComponents.MOUTH).takeOne(Purpose.GRAVE);
                scatter(level, goal, 8);
                boolean placed;
                if (corpse != null && able) {
                    BlockPos at = BlockPos.containing(corpse.getX(), corpse.getY() + .05, corpse.getZ());
                    placed = corpse.coverWithLeaves(body.getName().getString(), body.getDirection(), leaf);
                    if (placed) {
                        targetGrave = at;
                        targetCorpse = null;
                        remember(worked, at.asLong());
                    }
                } else if (grave != null && able) {
                    placed = grave.addLeafLoad(leaf);
                } else if (grave != null) {
                    placed = grave.addOffering(leaf);
                    if (placed) remember(offered, targetGrave.asLong());
                } else {
                    placed = false;
                }
                if (!placed) {
                    ItemContact.releaseSupported(body, leaf, 20);
                    if (corpse != null) return fail("no_cover");
                }
            }
        }
        if (t >= clip.length()) sub = Sub.IDLE;
        return Step.RUNNING;
    }

    private static void scatter(ServerLevel level, Vec3 at, int count) {
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.OAK_LEAVES.defaultBlockState()),
                at.x, at.y + .35, at.z, count, .15, .1, .15, .01);
    }

    private Step smooth(GraveBlockEntity grave) {
        Vec3 goal = Vec3.atBottomCenterOf(targetGrave);
        if (sub != Sub.ACT) {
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
                    targetGrave.toShortString(), fmt(body.life().personality().temperament().patient()),
                    Math.round(body.life().energy()), fmt(off));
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
        if (t >= clip.length()) sub = Sub.IDLE;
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
            if (!spokeLine) {
                spokeLine = true;
                Performances.play(body, "sad.grave_bury", Facts.of("grave_bury"));
            }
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
            var step = walkBeside("farewell_vigil", goal, near, 0.7);
            if (step == Step.RUNNING) return step;
            SurfaceApproach.halt(body);
            sub = Sub.ACT;
            actTicks = 0;
        }
        face(goal);
        activity = Behaviors.GRAVE_VIGIL;
        if (++actTicks < ClipMarkers.of(body.subspecies().assetId(), "grave_vigil").length()) return Step.RUNNING;
        if (!complete(grave)) return Step.DONE;
        remember(mourned, targetGrave.asLong());
        if (!FarewellBalance.canCover(scale(), grave.sourceScale())
                || !leads(level, targetDead, grave.partner(), goal)) return Step.DONE;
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
        targetDead = null;
        targetCorpse = null;
        targetGrave = null;
        targetStain = -1;
        outOfReach.clear();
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
