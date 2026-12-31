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
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.motor.action.DragRemains;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.settlement.Migration;
import io.github.longshou.mcyukkuri.settlement.PlantBedding;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Self-driven farewell to a dead relative after the first grief (user 2026-12-30):
 * either sadly clear the body and its ground trace away, or cover it with real leaves/grass,
 * stand a real stick, hold a brief vigil, look back once, and trigger the shared migration weighing.
 *
 * <p>No fixed list of steps: every tick reads the real world state (corpse, stain, partial grave,
 * carried leaf/stick) and any act can be broken off by hunger, warmth, danger, or night and resumed later.
 */
public final class FarewellLife extends DriveGoal implements MotorOwner {
    public static final String DOMAIN = "farewell";
    private static final double SCAN_RANGE = 16.0;
    private static final int SCAN_PERIOD = 20;
    private static final double OFFER_WEIGHT = 62.0;
    private static final int MAX_VISITED = 16;

    private enum Mode { NONE, CLEAR_CORPSE, CLEAR_STAIN, BURY_BUILD, BURY_VIGIL, LAST_LOOK, PASSING_PAUSE }
    private enum Sub { IDLE, APPROACH, GATHER, ACT }

    private final YukkuriEntity body;
    private final PlantBedding plants;
    private final GoTo.Travel travel = new GoTo.Travel();

    private Mode mode = Mode.NONE;
    private Sub sub = Sub.IDLE;
    private String activity;
    private boolean running;
    private int actTicks, scanCooldown;
    private boolean releasedAtMark, landedAtMark;
    private boolean lick1Done, lick2Done;
    private boolean spokeLine;
    private int noStickTries;
    private long gatherRetryAt;
    private long dragFailedUntil;

    private UUID targetDead;
    private UUID targetCorpseEntity;
    private BlockPos targetGrave;
    private int targetStainId = -1;
    private ItemEntity targetPickup;
    private float lastBond;
    private Vec3 lastLookAway;

    private final Set<UUID> clearedCorpses = new HashSet<>();
    private final Set<Long> visitedGraves = new HashSet<>();
    private final Set<Long> finishedVigilGraves = new HashSet<>();

    public FarewellLife(YukkuriEntity body) {
        super(body);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        this.body = body;
        this.plants = new PlantBedding(body);
    }

    @Override public String ownerId() { return DOMAIN; }
    @Override public boolean active() { return running && mode != Mode.NONE; }
    public String activity() { return active() ? activity : null; }
    @Override public Commitment commitment() { return mode == Mode.LAST_LOOK ? Commitment.SOFT : Commitment.NONE; }

    public void clock() {
        if (body.level().isClientSide) return;
        if (scanCooldown > 0) scanCooldown--;
    }

    @Override
    protected boolean eligible() {
        if (body.level().isClientSide || !body.isAlive() || body.inert() || body.body().dying()
                || body.isPassenger() || body.isInWaterOrBubble() || body.isOnFire()
                || body.life().isSleeping() || body.isPanicking() || body.profile().houseBody()
                || body.profile().dangerToYukkuri() || body.profile().aquatic()
                || body.pet().isPet() || body.pet().owner() != null) {
            return false;
        }
        var life = body.life();
        return FarewellBalance.canActNow(
                life.nutrition(), life.energy(), body.danger().homeDanger(),
                body.level().isNight(), life.temperature().freezing(),
                body.body().weak(), body.isBaby());
    }

    @Override
    protected List<Desire> wants() {
        if (running && mode != Mode.NONE && stillValid()) {
            String intent = mode.name().toLowerCase(Locale.ROOT);
            Object key = targetKey();
            return List.of(Desire.offer(DOMAIN, intent, key, OFFER_WEIGHT, 0, Tier.ORDINARY, () -> offerFacts(key), () -> intent));
        }
        if (scanCooldown > 0) return List.of();
        scanCooldown = SCAN_PERIOD;
        var offer = findBestOffer();
        return offer == null ? List.of() : List.of(offer);
    }

    private Object offerFacts(Object key) {
        return List.of(body.blockPosition(), (int) (body.life().nutrition() / 10f), (int) (body.life().energy() / 10f),
                body.level().isNight(), String.valueOf(key));
    }

    private Object targetKey() {
        return targetGrave != null ? targetGrave : targetCorpseEntity != null ? targetCorpseEntity : targetStainId >= 0 ? targetStainId : targetDead;
    }

    private ServerLevel level() { return (ServerLevel) body.level(); }

    private Desire findBestOffer() {
        if (!(body.level() instanceof ServerLevel level)) return null;
        if (body.isBaby()) return null;

        // 1. Existing unfinished leaf grave of a kin (resume interrupted work, or collaborate!)
        var partial = findLeafGrave(level, false);
        if (partial != null) {
            UUID deadId = partial.identity();
            if (deadId != null && firstGriefPassed(deadId)) {
                boolean adult = body.family().adult();
                if (adult || (!partial.finished() && FarewellBalance.childCanHelp(
                        !body.family().adult() && !body.isBaby(), body.isBaby(), body.body().weak(),
                        body.life().nutrition(), body.life().energy(), body.danger().homeDanger()))) {
                    BlockPos gpos = partial.getBlockPos();
                    return Desire.offer(DOMAIN, "bury_build", gpos, OFFER_WEIGHT, 0, Tier.ORDINARY, () -> offerFacts(gpos), () -> "bury_build");
                }
            }
        }

        // 2. Existing unwiped death stain of a kin (if adult)
        if (body.family().adult()) {
            var stain = DeathStains.findForKin(level, body, SCAN_RANGE);
            if (stain != null && firstGriefPassed(stain.deadId)) {
                var nearbyCorpse = findKinCorpse(level);
                if (nearbyCorpse == null || clearedCorpses.contains(nearbyCorpse.getUUID())
                        || nearbyCorpse.position().subtract(nearbyCorpse.deathSpot()).horizontalDistance() >= FarewellBalance.CLEAR_DISTANCE - 1.0) {
                    int sid = stain.id;
                    return Desire.offer(DOMAIN, "clear_stain", sid, OFFER_WEIGHT - 1.0, 0, Tier.ORDINARY, () -> offerFacts(sid), () -> "clear_stain");
                }
            }
        }

        // 3. Exposed kin corpse (after first grief)
        if (body.family().adult() && level.getGameTime() >= dragFailedUntil) {
            var corpse = findKinCorpse(level);
            if (corpse != null) {
                var data = corpse.data();
                UUID deadId = data.getUUID("Identity");
                if (firstGriefPassed(deadId)) {
                    var decision = weighFor(level, corpse);
                    UUID cid = corpse.getUUID();
                    if (decision.choice() == FarewellBalance.Choice.BURY_AND_LEAVE) {
                        return Desire.offer(DOMAIN, "bury_build", cid, OFFER_WEIGHT, 0, Tier.ORDINARY, () -> offerFacts(cid), () -> "bury_build");
                    } else if (decision.choice() == FarewellBalance.Choice.CLEAR) {
                        return Desire.offer(DOMAIN, "clear_corpse", cid, OFFER_WEIGHT - 0.5, 0, Tier.ORDINARY, () -> offerFacts(cid), () -> "clear_corpse");
                    }
                }
            }
        }

        // 4. Finished grave of a kin noticed while passing nearby (once per grave, never walks back to sweep!)
        var grave = findLeafGrave(level, true);
        if (grave != null && !visitedGraves.contains(grave.getBlockPos().asLong())
                && body.distanceToSqr(Vec3.atCenterOf(grave.getBlockPos())) <= 8.0 * 8.0
                && Senses.sees(body, Vec3.atCenterOf(grave.getBlockPos()),
                        p -> p.equals(grave.getBlockPos()) || p.equals(grave.getBlockPos().below()), null)) {
            BlockPos gpos = grave.getBlockPos();
            return Desire.offer(DOMAIN, "passing_pause", gpos, 46.0, 0, Tier.ORDINARY, () -> offerFacts(gpos), () -> "passing_pause");
        }
        return null;
    }

    private boolean firstGriefPassed(UUID deadId) {
        if (deadId == null) return true;
        var stage = body.mind().feeling().griefStageFor(deadId);
        return stage != EmotionCourse.Stage.ONSET && stage != EmotionCourse.Stage.PEAK;
    }

    private RemainsEntity findKinCorpse(ServerLevel level) {
        var box = body.getBoundingBox().inflate(SCAN_RANGE, 4, SCAN_RANGE);
        return level.getEntitiesOfClass(RemainsEntity.class, box, r -> {
            if (!r.isAlive() || r.isInWaterOrBubble() || clearedCorpses.contains(r.getUUID())) return false;
            var d = r.data();
            if (!d.hasUUID("Identity")) return false;
            UUID deadId = d.getUUID("Identity");
            UUID partnerId = d.hasUUID("Partner") ? d.getUUID("Partner") : null;
            if (!Bonds.corpseKin(body, deadId, partnerId)) return false;
            if (r.position().subtract(r.deathSpot()).horizontalDistance() >= FarewellBalance.CLEAR_DISTANCE) return false;
            return body.distanceToSqr(r) <= SCAN_RANGE * SCAN_RANGE && Senses.sees(body, r);
        }).stream().min(Comparator.comparingDouble(body::distanceToSqr)).orElse(null);
    }

    private GraveBlockEntity findLeafGrave(ServerLevel level, boolean finishedOnly) {
        BlockPos center = body.blockPosition();
        GraveBlockEntity best = null;
        double bestSq = SCAN_RANGE * SCAN_RANGE;
        int r = (int) SCAN_RANGE;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > r * r) continue;
                for (int dy = -3; dy <= 3; dy++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    if (!level.hasChunkAt(pos)) continue;
                    var state = level.getBlockState(pos);
                    if (!state.getBlock().equals(io.github.longshou.mcyukkuri.registry.ModBlocks.GRAVE.get())) continue;
                    if (!state.getValue(GraveBlock.LEAF)) continue;
                    if (!(level.getBlockEntity(pos) instanceof GraveBlockEntity grave)) continue;
                    if (!grave.matchesKin(body)) continue;
                    boolean complete = grave.finished() && (grave.hasStick() || grave.noStick() || !canPlaceStickHere());
                    if (finishedOnly != complete) continue;
                    double dSq = body.distanceToSqr(Vec3.atCenterOf(pos));
                    if (dSq < bestSq) { bestSq = dSq; best = grave; }
                }
            }
        }
        return best;
    }

    private boolean canPlaceStickHere() {
        return ClipMarkers.authored(body.subspecies().assetId(), "grave_stick");
    }

    private FarewellBalance.Decision weighFor(ServerLevel level, RemainsEntity corpse) {
        var data = corpse.data();
        UUID deadId = data.getUUID("Identity");
        UUID partnerId = data.hasUUID("Partner") ? data.getUUID("Partner") : null;
        float bond = Bonds.corpseCloseness(body, deadId, partnerId);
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
        for (var childId : io.github.longshou.mcyukkuri.family.FamilyData.get(level).children(body.getUUID())) {
            if (level.getEntity(childId) instanceof YukkuriEntity child && child.isAlive()) {
                livingChildren++;
                if (child.family().stage() == io.github.longshou.mcyukkuri.family.FamilyLife.Stage.BABY
                        && child.family().age() < 6000) hasNewborn = true;
            }
        }
        boolean hasLeaves = hasMaterialInMouth(false) || findNearbyPickup(level, false) != null || hasReachablePlant(level);
        boolean hasStick = hasMaterialInMouth(true) || findNearbyPickup(level, true) != null;
        boolean canLeave = body.status().identity().free() && !body.pet().isPet() && body.pet().owner() == null;
        return FarewellBalance.weigh(new FarewellBalance.Inputs(
                bond, body.life().energy(), body.life().nutrition(),
                body.family().adult(), body.isBaby(), body.body().weak(),
                p.selfControl(), p.attachment(), p.boldness(),
                homeQuality, livingChildren, body.danger().homeDanger(),
                hasNewborn, body.life().temperature().freezing(),
                hasLeaves, hasStick, canLeave));
    }

    private boolean isLeaderAmongKin(ServerLevel level, UUID deadId, UUID partnerId, Vec3 around) {
        double myScore = leadScoreFor(body, deadId, partnerId);
        var box = new AABB(around, around).inflate(14, 4, 14);
        for (var other : level.getEntitiesOfClass(YukkuriEntity.class, box,
                y -> y != body && y.isAlive() && y.family().adult() && !y.body().weak()
                        && y.life().nutrition() >= FarewellBalance.ACT_MIN_NUTRITION
                        && y.life().energy() >= FarewellBalance.ACT_MIN_ENERGY
                        && Bonds.corpseKin(y, deadId, partnerId))) {
            double otherScore = leadScoreFor(other, deadId, partnerId);
            if (!FarewellBalance.leadsOver(myScore, body.getUUID(), otherScore, other.getUUID())) return false;
        }
        return true;
    }

    private static double leadScoreFor(YukkuriEntity y, UUID deadId, UUID partnerId) {
        float bond = Bonds.corpseCloseness(y, deadId, partnerId);
        var p = y.life().personality();
        boolean isGroupLeader = y.settlement().group() != null && y.getUUID().equals(y.settlement().group().leader);
        boolean isPartner = Bonds.corpseMate(y, deadId, partnerId);
        boolean isParent = deadId.equals(y.family().mother()) || deadId.equals(y.family().father());
        // Wait: "isParent" of the dead means y is mother/father of dead; check FamilyData children
        boolean parentOfDead = y.level() instanceof ServerLevel sl
                && io.github.longshou.mcyukkuri.family.FamilyData.get(sl).children(y.getUUID()).contains(deadId);
        return FarewellBalance.leadScore(bond, p.selfControl(), p.boldness(), isGroupLeader, isPartner, parentOfDead || isParent);
    }

    @Override
    public boolean begin(io.github.longshou.mcyukkuri.intent.Chooser.Offer<io.github.longshou.mcyukkuri.intent.Drive.Executor> offer) {
        var desire = offer.desire();
        resetSub();
        running = true;
        spokeLine = false;
        noStickTries = 0;
        switch (desire.intentId()) {
            case "clear_corpse" -> {
                if (!(desire.target() instanceof UUID id) || !(level().getEntity(id) instanceof RemainsEntity corpse)) return false;
                mode = Mode.CLEAR_CORPSE;
                targetCorpseEntity = id;
                targetDead = corpse.identity();
                lastBond = Bonds.corpseCloseness(body, targetDead, corpse.data().hasUUID("Partner") ? corpse.data().getUUID("Partner") : null);
                GameplayLog.event(body, DOMAIN, "begin clear_corpse dead={} bond={}", targetDead, String.format(Locale.ROOT, "%.2f", lastBond));
            }
            case "clear_stain" -> {
                if (!(desire.target() instanceof Integer stainId)) return false;
                var stain = DeathStains.byId(level(), stainId);
                if (stain == null) return false;
                mode = Mode.CLEAR_STAIN;
                targetStainId = stainId;
                targetDead = stain.deadId;
                GameplayLog.event(body, DOMAIN, "begin clear_stain id={} dead={}", stainId, targetDead);
            }
            case "bury_build" -> {
                mode = Mode.BURY_BUILD;
                if (desire.target() instanceof BlockPos pos && level().getBlockEntity(pos) instanceof GraveBlockEntity grave) {
                    targetGrave = pos;
                    targetCorpseEntity = null;
                    targetDead = grave.identity();
                    lastBond = Bonds.corpseCloseness(body, targetDead, grave.partner());
                } else if (desire.target() instanceof UUID id && level().getEntity(id) instanceof RemainsEntity corpse) {
                    targetCorpseEntity = id;
                    targetGrave = null;
                    targetDead = corpse.identity();
                    lastBond = Bonds.corpseCloseness(body, targetDead, corpse.data().hasUUID("Partner") ? corpse.data().getUUID("Partner") : null);
                } else {
                    return false;
                }
                GameplayLog.event(body, DOMAIN, "begin bury_build dead={} grave={} corpse={}", targetDead, targetGrave, targetCorpseEntity);
            }
            case "passing_pause" -> {
                if (!(desire.target() instanceof BlockPos pos)) return false;
                mode = Mode.PASSING_PAUSE;
                targetGrave = pos;
                addVisited(visitedGraves, pos);
                GameplayLog.event(body, DOMAIN, "begin passing_pause grave={}", pos.toShortString());
            }
            default -> { return false; }
        }
        return true;
    }

    @Override
    public boolean stillValid() {
        return running && mode != Mode.NONE && eligible();
    }

    @Override
    public io.github.longshou.mcyukkuri.intent.ExecutorGate.Step advance() {
        if (!running || mode == Mode.NONE) return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.DONE;
        var level = level();
        return switch (mode) {
            case CLEAR_CORPSE -> tickClearCorpse(level);
            case CLEAR_STAIN -> tickClearStain(level);
            case BURY_BUILD -> tickBuryBuild(level);
            case BURY_VIGIL -> tickVigil(level);
            case LAST_LOOK -> tickLastLook(level);
            case PASSING_PAUSE -> tickPassingPause(level);
            case NONE -> io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.DONE;
        };
    }

    private io.github.longshou.mcyukkuri.intent.ExecutorGate.Step tickClearCorpse(ServerLevel level) {
        if (!(level.getEntity(targetCorpseEntity) instanceof RemainsEntity corpse) || !corpse.isAlive()) {
            return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.DONE;
        }
        if (corpse.position().subtract(corpse.deathSpot()).horizontalDistance() >= FarewellBalance.CLEAR_DISTANCE) {
            clearedCorpses.add(corpse.getUUID());
            speakOnce("grave_clear");
            GameplayLog.event(body, DOMAIN, "corpse cleared dead={} at={}", targetDead, GameplayLog.at(corpse.position()));
            return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.DONE;
        }
        var motor = body.motor();
        if (sub == Sub.ACT && motor.current() instanceof DragRemains) {
            activity = Behaviors.GRAVE_DRAG;
            return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
        }
        if (sub == Sub.ACT) {
            // DragRemains ended
            if (corpse.position().subtract(corpse.deathSpot()).horizontalDistance() >= FarewellBalance.CLEAR_DISTANCE - 0.5) {
                clearedCorpses.add(corpse.getUUID());
                speakOnce("grave_clear");
                return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.DONE;
            }
            dragFailedUntil = level.getGameTime() + 200;
            clearedCorpses.add(corpse.getUUID());
            return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.FAILED;
        }
        // Approach the corpse's back side (away from direction we'll drag).
        double spacing = (body.getBbWidth() + corpse.getBbWidth()) * 0.5 + 0.1;
        var stand = SurfaceApproach.beside(body, corpse, spacing, ContactGeometry.GRAB_HEIGHT, 6.0,
                at -> SurfaceApproach.roomAt(body, at, corpse));
        if (stand == null) stand = corpse.position();
        final Vec3 targetStand = stand;
        var res = travel.tick("farewell_corpse", body, targetStand, 0.85,
                () -> ContactGeometry.mouthGap(body, corpse) <= ContactGeometry.GRAB_MARGIN + 0.3);
        if (res == IntentRunner.Result.RUNNING) {
            activity = Behaviors.RETURN_HOME;
            return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
        }
        if (res != IntentRunner.Result.DONE) {
            dragFailedUntil = level.getGameTime() + 200;
            return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.FAILED;
        }
        travel.stop();
        corpse.recordDeathSpotIfAbsent();
        if (!motor.run(this, new DragRemains(corpse, FarewellBalance.CLEAR_DISTANCE))) {
            dragFailedUntil = level.getGameTime() + 200;
            return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.FAILED;
        }
        sub = Sub.ACT;
        activity = Behaviors.GRAVE_DRAG;
        return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
    }

    private io.github.longshou.mcyukkuri.intent.ExecutorGate.Step tickClearStain(ServerLevel level) {
        var stain = DeathStains.byId(level, targetStainId);
        if (stain == null || stain.wipeStage >= 3) return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.DONE;
        if (sub != Sub.ACT) {
            double reach = 0.45 + body.getBbWidth() * 0.45;
            Vec3 away = body.position().subtract(stain.position).multiply(1, 0, 1);
            Vec3 dir = away.lengthSqr() > 1e-4 ? away.normalize() : new Vec3(0, 0, 1);
            Vec3 stand = stain.position.add(dir.scale(reach));
            var res = travel.tick("farewell_stain", body, stand, 0.8,
                    () -> body.position().subtract(stain.position).horizontalDistance() <= reach + 0.35);
            if (res == IntentRunner.Result.RUNNING) return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
            if (res != IntentRunner.Result.DONE) return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.FAILED;
            travel.stop();
            SurfaceApproach.halt(body);
            SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), stain.position));
            sub = Sub.ACT;
            actTicks = 0;
            lick1Done = lick2Done = false;
            activity = Behaviors.GRAVE_WIPE;
        }
        var clip = ClipMarkers.of(body.subspecies().assetId(), "wipe_ground");
        SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), stain.position));
        int t = ++actTicks;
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
        if (t >= clip.length()) {
            return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.DONE;
        }
        return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
    }

    private io.github.longshou.mcyukkuri.intent.ExecutorGate.Step tickBuryBuild(ServerLevel level) {
        GraveBlockEntity grave = targetGrave != null && level.getBlockEntity(targetGrave) instanceof GraveBlockEntity g && g.isLeafGrave() ? g : null;
        RemainsEntity corpse = grave == null && targetCorpseEntity != null && level.getEntity(targetCorpseEntity) instanceof RemainsEntity r && r.isAlive() ? r : null;
        if (grave == null && corpse == null) {
            return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.DONE;
        }
        if (grave != null && targetDead == null) targetDead = grave.identity();
        if (corpse != null && targetDead == null) targetDead = corpse.identity();

        boolean needsLeaves = corpse != null || (grave != null && grave.loads() < FarewellBalance.LEAF_LOADS);
        boolean needsSmooth = grave != null && !needsLeaves && !grave.smoothed();
        boolean needsStick = grave != null && !needsLeaves && !grave.hasStick() && !grave.noStick() && canPlaceStickHere();
        boolean isLeader = grave != null && isLeaderAmongKin(level, targetDead, grave.partner(), Vec3.atCenterOf(grave.getBlockPos()));
        boolean adult = body.family().adult();

        if (!needsLeaves && (!adult || (!needsSmooth && !needsStick))) {
            // Grave is done (or another adult handles smoothing/stick): hold brief vigil.
            mode = Mode.BURY_VIGIL;
            resetSub();
            activity = Behaviors.GRAVE_VIGIL;
            return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
        }

        if (needsLeaves) {
            if (!hasMaterialInMouth(false)) {
                return gatherMaterial(level, false);
            }
            Vec3 goalPos = corpse != null ? corpse.position() : Vec3.atBottomCenterOf(grave.getBlockPos());
            return performLeafLay(level, corpse, grave, goalPos, adult);
        }

        if (needsSmooth && isLeader) {
            return performSmooth(level, grave);
        }

        if (needsStick && isLeader) {
            if (!hasMaterialInMouth(true)) {
                var res = gatherMaterial(level, true);
                if (res == io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.FAILED) {
                    if (++noStickTries >= 2) {
                        grave.markNoStick();
                        noStickTries = 0;
                        return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
                    }
                }
                return res;
            }
            return performStickPlace(level, grave);
        }

        // Helper waits quietly in vigil while the leader smooths / places stick.
        mode = Mode.BURY_VIGIL;
        resetSub();
        activity = Behaviors.GRAVE_VIGIL;
        return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
    }

    private io.github.longshou.mcyukkuri.intent.ExecutorGate.Step gatherMaterial(ServerLevel level, boolean stick) {
        var mouth = body.component(YukkuriComponents.MOUTH);
        if (!mouth.canHold(Purpose.GRAVE)) {
            return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.FAILED;
        }
        // 1. Check real dropped items nearby first (works for both sticks and leaves/grass!)
        if (targetPickup == null || !targetPickup.isAlive() || !matchesItem(targetPickup.getItem(), stick)) {
            targetPickup = findNearbyPickup(level, stick);
        }
        if (targetPickup != null) {
            final ItemEntity drop = targetPickup;
            var res = travel.tick("farewell_pickup", body, drop.position(), 0.9,
                    () -> body.distanceToSqr(drop) <= 1.2 * 1.2);
            if (res == IntentRunner.Result.RUNNING) {
                sub = Sub.GATHER;
                activity = Behaviors.FORAGE_SEEK;
                return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
            }
            if (res == IntentRunner.Result.DONE && drop.isAlive() && matchesItem(drop.getItem(), stick)) {
                ItemStack one = drop.getItem().split(1);
                if (drop.getItem().isEmpty()) drop.discard();
                mouth.set(Purpose.GRAVE, one);
                targetPickup = null;
                sub = Sub.IDLE;
                travel.stop();
                return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
            }
            targetPickup = null;
            travel.stop();
        }
        if (stick) {
            return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.FAILED;
        }
        // 2. Harvest 1 real leaf or grass block nearby via shared PlantBedding.
        if (!plants.active()) {
            if (level.getGameTime() < gatherRetryAt) return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
            if (!plants.find(body.blockPosition(), 14, pos -> {
                var s = level.getBlockState(pos);
                return s.is(net.minecraft.tags.BlockTags.LEAVES) || s.is(Blocks.SHORT_GRASS) || s.is(Blocks.FERN);
            })) {
                gatherRetryAt = level.getGameTime() + 120;
                return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.FAILED;
            }
        }
        sub = Sub.GATHER;
        activity = Behaviors.FORAGE_HARVEST;
        ItemStack got = plants.tick();
        if (!got.isEmpty()) {
            mouth.set(Purpose.GRAVE, got.copyWithCount(1));
            if (got.getCount() > 1) {
                io.github.longshou.mcyukkuri.interaction.ItemContact.releaseSupported(body, got.copyWithCount(got.getCount() - 1), 20);
            }
            plants.stop();
            sub = Sub.IDLE;
        }
        return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
    }

    private io.github.longshou.mcyukkuri.intent.ExecutorGate.Step performLeafLay(
            ServerLevel level, RemainsEntity corpse, GraveBlockEntity grave, Vec3 goalPos, boolean adult) {
        if (sub != Sub.ACT) {
            double standDist = 0.75 + body.getBbWidth() * 0.4;
            Vec3 away = body.position().subtract(goalPos).multiply(1, 0, 1);
            Vec3 dir = away.lengthSqr() > 1e-4 ? away.normalize() : new Vec3(0, 0, 1);
            Vec3 stand = goalPos.add(dir.scale(standDist));
            var res = travel.tick("farewell_lay", body, stand, 0.85,
                    () -> body.position().subtract(goalPos).horizontalDistance() <= standDist + 0.4);
            if (res == IntentRunner.Result.RUNNING) {
                activity = Behaviors.RETURN_HOME;
                return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
            }
            if (res != IntentRunner.Result.DONE) return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.FAILED;
            travel.stop();
            SurfaceApproach.halt(body);
            SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), goalPos));
            sub = Sub.ACT;
            actTicks = 0;
            releasedAtMark = landedAtMark = false;
            activity = adult ? Behaviors.GRAVE_LAY : Behaviors.GRAVE_LAY_SMALL;
        }
        String clipId = adult ? "grave_lay" : "grave_lay_small";
        var clip = ClipMarkers.of(body.subspecies().assetId(), clipId);
        SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), goalPos));
        int t = ++actTicks;
        if (!releasedAtMark && t >= clip.ticks("release", adult ? 17 : 20)) {
            releasedAtMark = true;
        }
        if (!landedAtMark && t >= clip.ticks("land", adult ? 24 : 25)) {
            landedAtMark = true;
            var mouth = body.component(YukkuriComponents.MOUTH);
            if (hasMaterialInMouth(false)) {
                ItemStack leaf = mouth.takeOne(Purpose.GRAVE);
                boolean placed = false;
                if (corpse != null && corpse.isAlive()) {
                    BlockPos pos = corpse.blockPosition();
                    placed = corpse.coverWithLeaves(body.getName().getString(), body.getDirection(), leaf);
                    if (placed) {
                        targetGrave = pos;
                        targetCorpseEntity = null;
                        // Refresh in case block sat at graveTop slightly shifted
                        if (!(level.getBlockEntity(targetGrave) instanceof GraveBlockEntity)) {
                            for (int dy = -1; dy <= 1; dy++) {
                                if (level.getBlockEntity(pos.above(dy)) instanceof GraveBlockEntity) {
                                    targetGrave = pos.above(dy);
                                    break;
                                }
                            }
                        }
                    }
                } else if (grave != null && grave.loads() < FarewellBalance.LEAF_LOADS) {
                    placed = grave.addLeafLoad(leaf);
                }
                if (!placed) {
                    // Conservation: if the heap already filled up or ground refused, lay the leaf down safely.
                    io.github.longshou.mcyukkuri.interaction.ItemContact.releaseSupported(body, leaf, 20);
                }
            }
        }
        if (t >= clip.length()) {
            sub = Sub.IDLE;
        }
        return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
    }

    private io.github.longshou.mcyukkuri.intent.ExecutorGate.Step performSmooth(ServerLevel level, GraveBlockEntity grave) {
        Vec3 goalPos = Vec3.atBottomCenterOf(grave.getBlockPos());
        if (sub != Sub.ACT) {
            double standDist = 0.7 + body.getBbWidth() * 0.4;
            Vec3 away = body.position().subtract(goalPos).multiply(1, 0, 1);
            Vec3 dir = away.lengthSqr() > 1e-4 ? away.normalize() : new Vec3(0, 0, 1);
            Vec3 stand = goalPos.add(dir.scale(standDist));
            var res = travel.tick("farewell_smooth", body, stand, 0.75,
                    () -> body.position().subtract(goalPos).horizontalDistance() <= standDist + 0.4);
            if (res == IntentRunner.Result.RUNNING) return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
            if (res != IntentRunner.Result.DONE) return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.FAILED;
            travel.stop();
            SurfaceApproach.halt(body);
            sub = Sub.ACT;
            actTicks = 0;
            activity = Behaviors.GRAVE_SMOOTH;
        }
        SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), goalPos));
        var clip = ClipMarkers.of(body.subspecies().assetId(), "grave_smooth");
        if (++actTicks >= clip.length()) {
            grave.markSmoothed();
            sub = Sub.IDLE;
        }
        return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
    }

    private io.github.longshou.mcyukkuri.intent.ExecutorGate.Step performStickPlace(ServerLevel level, GraveBlockEntity grave) {
        Vec3 goalPos = Vec3.atBottomCenterOf(grave.getBlockPos());
        var clip = ClipMarkers.of(body.subspecies().assetId(), "grave_stick");
        if (sub != Sub.ACT) {
            double standDist = 0.75 + body.getBbWidth() * 0.4;
            Vec3 away = body.position().subtract(goalPos).multiply(1, 0, 1);
            Vec3 dir = away.lengthSqr() > 1e-4 ? away.normalize() : new Vec3(0, 0, 1);
            Vec3 stand = goalPos.add(dir.scale(standDist));
            var res = travel.tick("farewell_stick", body, stand, 0.75,
                    () -> body.position().subtract(goalPos).horizontalDistance() <= standDist + 0.4);
            if (res == IntentRunner.Result.RUNNING) return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
            if (res != IntentRunner.Result.DONE) return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.FAILED;
            travel.stop();
            SurfaceApproach.halt(body);
            sub = Sub.ACT;
            actTicks = 0;
            releasedAtMark = false;
            activity = Behaviors.GRAVE_STICK;
        }
        SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), goalPos));
        int t = ++actTicks;
        if (!releasedAtMark && t >= clip.ticks("free", 188)) {
            releasedAtMark = true;
            var mouth = body.component(YukkuriComponents.MOUTH);
            if (hasMaterialInMouth(true)) {
                ItemStack stick = mouth.takeOne(Purpose.GRAVE);
                float side = clip.parameters().getOrDefault("side", -0.6f);
                float hole = clip.parameters().getOrDefault("hole", 0.9359f);
                float sunk = clip.parameters().getOrDefault("sunk", 0.5417f);
                float lean = clip.parameters().getOrDefault("lean", 6.0f);
                if (!grave.addStick(stick, side, hole, sunk, lean)) {
                    io.github.longshou.mcyukkuri.interaction.ItemContact.releaseSupported(body, stick, 20);
                } else {
                    speakOnce("grave_bury");
                }
            }
        }
        if (t >= clip.length()) {
            sub = Sub.IDLE;
        }
        return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
    }

    private io.github.longshou.mcyukkuri.intent.ExecutorGate.Step tickVigil(ServerLevel level) {
        if (targetGrave == null) return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.DONE;
        if (finishedVigilGraves.contains(targetGrave.asLong())) {
            return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.DONE;
        }
        Vec3 goalPos = Vec3.atBottomCenterOf(targetGrave);
        SurfaceApproach.halt(body);
        SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), goalPos));
        activity = Behaviors.GRAVE_VIGIL;
        var clip = ClipMarkers.of(body.subspecies().assetId(), "grave_vigil");
        if (++actTicks >= clip.length()) {
            addVisited(finishedVigilGraves, targetGrave);
            addVisited(visitedGraves, targetGrave);
            if (body.family().adult() && level.getBlockEntity(targetGrave) instanceof GraveBlockEntity grave
                    && isLeaderAmongKin(level, targetDead, grave.partner(), goalPos)) {
                Migration.recordBurial(level, body, targetGrave, lastBond);
                // Turn away from the grave for the last look.
                Vec3 away = body.position().subtract(goalPos).multiply(1, 0, 1);
                lastLookAway = away.lengthSqr() > 1e-4 ? away.normalize() : new Vec3(0, 0, 1);
                mode = Mode.LAST_LOOK;
                actTicks = 0;
                activity = Behaviors.GRAVE_LAST_LOOK;
                return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
            }
            return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.DONE;
        }
        return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
    }

    private io.github.longshou.mcyukkuri.intent.ExecutorGate.Step tickLastLook(ServerLevel level) {
        SurfaceApproach.halt(body);
        if (lastLookAway != null) {
            SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), body.position().add(lastLookAway.scale(4.0))));
        }
        activity = Behaviors.GRAVE_LAST_LOOK;
        var clip = ClipMarkers.of(body.subspecies().assetId(), "grave_last_look");
        if (++actTicks >= clip.length()) {
            GameplayLog.event(body, DOMAIN, "farewell finished grave={} dead={}", targetGrave, targetDead);
            return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.DONE;
        }
        return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
    }

    private io.github.longshou.mcyukkuri.intent.ExecutorGate.Step tickPassingPause(ServerLevel level) {
        if (targetGrave == null) return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.DONE;
        Vec3 goalPos = Vec3.atBottomCenterOf(targetGrave);
        SurfaceApproach.halt(body);
        SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), goalPos));
        activity = Behaviors.GRAVE_VIGIL;
        var clip = ClipMarkers.of(body.subspecies().assetId(), "grave_vigil");
        if (++actTicks >= Math.max(40, clip.length() / 2)) {
            return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.DONE;
        }
        return io.github.longshou.mcyukkuri.intent.ExecutorGate.Step.RUNNING;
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

    private ItemEntity findNearbyPickup(ServerLevel level, boolean stick) {
        var box = body.getBoundingBox().inflate(SCAN_RANGE, 3, SCAN_RANGE);
        return level.getEntitiesOfClass(ItemEntity.class, box,
                e -> e.isAlive() && !e.isInWaterOrBubble() && matchesItem(e.getItem(), stick))
                .stream().min(Comparator.comparingDouble(body::distanceToSqr)).orElse(null);
    }

    private boolean hasReachablePlant(ServerLevel level) {
        BlockPos c = body.blockPosition();
        for (int dx = -8; dx <= 8; dx += 2) {
            for (int dz = -8; dz <= 8; dz += 2) {
                for (int dy = -1; dy <= 2; dy++) {
                    BlockPos p = c.offset(dx, dy, dz);
                    if (!level.hasChunkAt(p)) continue;
                    var s = level.getBlockState(p);
                    if (s.is(net.minecraft.tags.BlockTags.LEAVES) || s.is(Blocks.SHORT_GRASS) || s.is(Blocks.FERN)) return true;
                }
            }
        }
        return false;
    }

    private void speakOnce(String event) {
        if (spokeLine) return;
        spokeLine = true;
        Performances.play(body, "sad." + event, Facts.of(event));
    }

    private void addVisited(Set<Long> set, BlockPos pos) {
        if (set.size() >= MAX_VISITED) set.clear();
        set.add(pos.asLong());
    }

    private void resetSub() {
        travel.stop();
        plants.stop();
        sub = Sub.IDLE;
        actTicks = 0;
        targetPickup = null;
        releasedAtMark = landedAtMark = lick1Done = lick2Done = false;
        activity = null;
    }

    @Override
    public void end(String reason) {
        running = false;
        mode = Mode.NONE;
        resetSub();
        targetDead = null;
        targetCorpseEntity = null;
        targetGrave = null;
        targetStainId = -1;
        lastLookAway = null;
    }

    public void interrupt(String reason) {
        if (!running && mode == Mode.NONE) return;
        body.component(YukkuriComponents.MOUTH).releaseItems(Purpose.GRAVE, 20);
        end(reason);
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        var visited = new ListTag();
        for (long l : visitedGraves) visited.add(LongTag.valueOf(l));
        if (!visited.isEmpty()) tag.put("Visited", visited);
        var vigils = new ListTag();
        for (long l : finishedVigilGraves) vigils.add(LongTag.valueOf(l));
        if (!vigils.isEmpty()) tag.put("Vigils", vigils);
        return tag;
    }

    public void load(CompoundTag tag) {
        visitedGraves.clear();
        for (Tag raw : tag.getList("Visited", Tag.TAG_LONG)) {
            if (raw instanceof LongTag lt) visitedGraves.add(lt.getAsLong());
        }
        finishedVigilGraves.clear();
        for (Tag raw : tag.getList("Vigils", Tag.TAG_LONG)) {
            if (raw instanceof LongTag lt) finishedVigilGraves.add(lt.getAsLong());
        }
    }
}
