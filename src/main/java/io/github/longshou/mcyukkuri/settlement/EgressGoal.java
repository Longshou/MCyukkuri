package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.DomainHooks;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.WaysOver;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.motor.action.WadeAcross;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.world.SearchBudget.Purpose;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

/**
 * General self-help when a hungry body is cut off from open-sky ground (cavern, ravine, pit, walled ledge, or blocked passage):
 * walk out a reachable cave mouth or slope first, otherwise scrape one soft earth block toward nearly-level open ground
 * (using the same {@link Burrowing#soft} and scrape timing as shelter digging), drop safely down a short dry ledge (2-3 blocks),
 * where none of those is open, spring the charged jump or set a step of carried earth ({@link WaysOver} weighs the two),
 * wait for energy to recover when a soft wall is diggable, or call for help so kin and caring residents in earshot can come.
 * A way another domain carries ({@link DomainHooks#wayOut}: a hull set on the water) is one of these ways: while it is open nothing
 * here moves the body, and being shut in adds to what that way is worth ({@link #shutInWant}). Young beside a parent follow it down
 * a drop, are taken up and carried, or are weighed against its hunger.
 * On open ground with a reachable open-sky probe nobody is treated as shut in. Never digs stone and never teleports.
 */
public final class EgressGoal extends DriveGoal implements MotorOwner {
    private static final int PROBE_INTERVAL = 100;
    private static final int CALL_WAIT_TICKS = 40;
    private static final int EXIT_TIMEOUT_TICKS = 400;
    private static final int MAX_PROBE_TESTS = 8;
    private static final int MAX_TESTS_PER_RADIUS = 2;
    private static final int[] PROBE_RADII = { 6, 12, 20, 28 };
    private static final Direction[] HORIZONTAL = { Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST };

    private final YukkuriEntity entity;
    private BlockPos anchor;
    private float anchorNutrition;
    private int stuckTicks;
    private int probeRound;
    private long nextProbeAt;
    private long nextCallAt;
    private long lastCallAt;
    private long lastProgressAt;
    private float lastWaitEnergy = 100f;
    private boolean waitingForEnergy;
    private int callsAtAnchor;
    private boolean probeFoundBlocked;
    private final Set<UUID> seenKinAtLastCall = new HashSet<>();
    private final Set<BlockPos> triedDigs = new HashSet<>();
    private final Set<StepAttempt> triedSteps = new HashSet<>();
    private final Set<BlockPos> triedJumps = new HashSet<>();
    private final Set<BlockPos> triedWades = new HashSet<>();
    /** The water she has crossed and where it put her: she goes on from there, not back over it (see {@link #wadeSkip}). */
    private final Set<BlockPos> wadedWater = new HashSet<>();
    private BlockPos wadedTo;
    /** Landings and earth cells a charged jump or a step of earth failed on. */
    private final Set<BlockPos> triedOver = new HashSet<>();
    /** Stands a walk to a charged jump or earth step failed on: only that stand is ruled out here. */
    private final Set<BlockPos> triedOverStands = new HashSet<>();
    /** Digs completed at this anchor without climbing higher or leaving it. */
    private int fruitlessDigs;
    /** Cells this body scraped away here: the only level ground worth walking on toward a blocked aim. */
    private final Set<BlockPos> opened = new HashSet<>();
    /** Young a lift failed on here: not tried again from this place. */
    private final Set<UUID> untaken = new HashSet<>();
    private record StepAttempt(BlockPos from, BlockPos to) {}
    private record WadePlan(BlockPos edge, List<BlockPos> shallowSteps, BlockPos farBank, BlockPos startBank) {}

    @Nullable private BlockPos persistentAim;
    private final Set<BlockPos> impossibleAims = new HashSet<>();
    @Nullable private BlockPos impossibleAimsAt;
    @Nullable private BlockPos cachedAim;
    @Nullable private BlockPos cachedExit;
    @Nullable private BlockPos cachedDig;
    @Nullable private BlockPos cachedJump;
    @Nullable private WadePlan cachedWade;
    @Nullable private WaysOver.Way cachedOver;
    private boolean cachedExitIsStep;

    private EgressPolicy.StepKind activeKind = EgressPolicy.StepKind.NONE;
    @Nullable private BlockPos digCell;
    @Nullable private BlockPos exitCell;
    @Nullable private BlockPos exitFrom;
    private boolean exitIsStep;
    private double bestExitDistSq = Double.POSITIVE_INFINITY;
    private int exitStallTicks;
    @Nullable private BlockPos jumpCell;
    @Nullable private WadePlan activeWadePlan;
    @Nullable private BlockPos aimCell;
    @Nullable private Hop activeHop;
    @Nullable private WadeAcross activeWade;
    @Nullable private Action activeLift;
    @Nullable private WaysOver.Way activeOver;
    /** The walk to the stand of a way over, then its one action. */
    @Nullable private Action overAction;
    private long nextMealLook;
    private boolean mealBeside;
    @Nullable private UUID lifting;
    @Nullable private UUID walkedTo;
    private final List<YukkuriEntity> takenUp = new ArrayList<>();
    private boolean wadeWalkingToBank;
    private int workTicks;
    private boolean finished;

    public EgressGoal(YukkuriEntity entity) {
        super(entity);
        this.entity = entity;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override public String ownerId() { return "egress"; }
    @Override public boolean active() {
        return activeKind == EgressPolicy.StepKind.JUMP && (activeHop != null || activeLift != null)
                || activeKind == EgressPolicy.StepKind.WADE && activeWade != null
                || over(activeKind) && overAction != null;
    }

    private static boolean over(EgressPolicy.StepKind kind) {
        return kind == EgressPolicy.StepKind.LEAP || kind == EgressPolicy.StepKind.EARTH;
    }

    /** How hard being shut in on foot presses on this body to leave by any way (0 when it is not, or while this goal already has
     *  it on a way of its own): added to the worth of a way another goal carries. */
    public double shutInWant() {
        if (committed() || !baseCanRun()) return 0;
        float nutrition = entity.life().nutrition();
        if (!EgressPolicy.shouldAttemptEgress(entity.forage().fruitlessSearch(), stuckTicks, nutrition, probeFoundBlocked)) return 0;
        return EgressPolicy.desire(nutrition, stuckTicks, EgressPolicy.StepKind.EXIT);
    }

    private ServerLevel level() { return (ServerLevel) entity.level(); }

    private void updateStuckTracker() {
        var here = entity.blockPosition();
        float n = entity.life().nutrition();
        long now = level().getGameTime();
        if (n > anchorNutrition + 2f || wadedTo != null && horizontalDistSqr(here, wadedTo) >= 81) wadedWater.clear();
        if (anchor == null || horizontalDistSqr(here, anchor) >= 9 || n > anchorNutrition + 2f) {
            anchor = here;
            anchorNutrition = n;
            stuckTicks = 0;
            callsAtAnchor = 0;
            lastCallAt = 0;
            lastProgressAt = now;
            lastWaitEnergy = entity.life().energy();
            waitingForEnergy = false;
            seenKinAtLastCall.clear();
            probeFoundBlocked = false;
            triedDigs.clear();
            triedSteps.clear();
            triedJumps.clear();
            triedWades.clear();
            triedOver.clear();
            triedOverStands.clear();
            fruitlessDigs = 0;
            opened.clear();
            untaken.clear();
            impossibleAims.clear();
            impossibleAimsAt = null;
            persistentAim = null;
            cachedAim = null;
            cachedExit = null;
            cachedExitIsStep = false;
            cachedDig = null;
            cachedJump = null;
            cachedWade = null;
            cachedOver = null;
            return;
        }
        if (impossibleAimsAt != null && !here.equals(impossibleAimsAt)) {
            impossibleAims.clear();
            impossibleAimsAt = null;
            triedDigs.clear();
            persistentAim = null;
            nextProbeAt = Math.min(nextProbeAt, now);
        }
        anchorNutrition = Math.min(anchorNutrition, n);
        stuckTicks++;
    }

    private void reopenIfStalled(boolean noAction) {
        if (!noAction) {
            waitingForEnergy = false;
            return;
        }
        float n = entity.life().nutrition();
        float energy = entity.life().energy();
        float minDig = EgressPolicy.minDigEnergy(n);
        long now = level().getGameTime();
        if (energy < minDig) {
            waitingForEnergy = true;
            lastWaitEnergy = Math.min(lastWaitEnergy, energy);
            return;
        }
        boolean recovered = waitingForEnergy && energy >= lastWaitEnergy + 15f;
        if (!EgressPolicy.shouldReopenAttempts(n, energy, minDig, true, now - lastProgressAt, recovered)) return;
        wadedWater.clear();
        impossibleAims.clear();
        impossibleAimsAt = null;
        triedDigs.clear();
        triedSteps.clear();
        triedJumps.clear();
        triedWades.clear();
        triedOver.clear();
        triedOverStands.clear();
        fruitlessDigs = 0;
        persistentAim = null;
        cachedExit = null;
        cachedExitIsStep = false;
        cachedDig = null;
        cachedJump = null;
        cachedWade = null;
        cachedOver = null;
        probeRound++;
        nextProbeAt = now;
        lastProgressAt = now;
        lastWaitEnergy = energy;
        waitingForEnergy = false;
        GameplayLog.limited(entity, "egress", "reopen", 400,
                "reopened attempts reason={} energy={} nutrition={} round={} stuckTicks={}",
                recovered ? "energy_recovered" : "stalled", Math.round(energy), Math.round(n), probeRound, stuckTicks);
    }

    private boolean heardSomeoneNew() {
        if (entity.family().hearsLivingKinCall()) return true;
        double range = Cue.HELP_CALL.loudness;
        for (var y : level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(range, 6, range),
                other -> other != entity && other.isAlive() && entity.life().canRecognize(other))) {
            if (!seenKinAtLastCall.contains(y.getUUID()) && (Senses.sees(entity, y) || Senses.hears(entity, y.getEyePosition(), null, Cue.HELP_CALL)))
                return true;
        }
        return false;
    }

    private static int horizontalDistSqr(BlockPos a, BlockPos b) {
        int dx = a.getX() - b.getX();
        int dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }

    private boolean baseCanRun() {
        float n = entity.life().nutrition();
        return entity.isAlive()
                && n < EgressPolicy.HUNGER_TRIGGER
                && !entity.pet().care().walk().towed()
                && !entity.isPassenger()
                && !entity.isInWaterOrBubble()
                && entity.onGround()
                && !entity.life().isSleeping()
                && !entity.isPanicking()
                && !entity.coldStiff()
                && !entity.mind().nonYukkuri()
                && !entity.body().dying()
                && !entity.status().reactions().threat().responding()
                && !entity.status().reactions().weather().running()
                && (!entity.status().reactions().weather().urgentCoverBlocksExit()
                        || !level().isThundering() && entity.life().rainWetGain() <= 0f)
                && !entity.settlement().duties().pit().penned()
                && !entity.groupInteraction().active()
                && (committed() || !entity.duty().claimed());
    }

    private boolean canDigBody() {
        return entity.family().stage() != FamilyLife.Stage.BABY && !entity.family().carry().carrying();
    }

    private boolean hasNearbyKin() {
        return !level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(12, 4, 12),
                y -> y != entity && y.isAlive() && entity.life().canRecognize(y)).isEmpty();
    }

    /** The young of hers on their own feet beside her: a way down or across must bring them or leave them. */
    private List<YukkuriEntity> youngBeside() {
        if (!entity.family().adult()) return List.of();
        return level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(6, 3, 6),
                y -> y != entity && y.isAlive() && !y.isPassenger()
                        && entity.family().caresFor(y) && y.childhood().shouldStayWithParents());
    }

    private static boolean follows(YukkuriEntity young, int drop) {
        return EgressPolicy.followsDown(ParentCarry.needsCarry(young), BodyAbility.of(young).safeDrop(false), drop);
    }

    private boolean canTake(YukkuriEntity young) {
        return !untaken.contains(young.getUUID()) && ParentCarry.capacityProblem(entity, young) == null;
    }

    private boolean goesFrom(boolean anyLeftBehind, double wayCost) {
        return EgressPolicy.goesFromYoung(anyLeftBehind, entity.life().nutrition(), entity.life().personality().attachment(), wayCost);
    }

    /** Whether she takes this leap with the young beside her: each follows, or is one she can carry, or her hunger outweighs it. */
    private boolean leaps(BlockPos land) {
        int drop = entity.blockPosition().getY() - land.getY();
        return goesFrom(youngBeside().stream().anyMatch(y -> !follows(y, drop) && !canTake(y)),
                Math.sqrt(entity.blockPosition().distSqr(land)));
    }

    /** No young springs after her; up a step of earth they come on their own feet where they can hop it. */
    private boolean bringsYoung(WaysOver.Way way) {
        boolean stair = way.kind().equals(WaysOver.EARTH);
        return goesFrom(youngBeside().stream()
                .anyMatch(y -> !stair || ParentCarry.needsCarry(y) || !BodyAbility.of(y).canJump()), way.cost());
    }

    @Nullable private WaysOver.Way findOver(BlockPos aim) {
        return WaysOver.find(entity, Vec3.atBottomCenterOf(aim), triedOver, triedOverStands).stream()
                .filter(way -> way.kind().equals(WaysOver.LEAP) || canDigBody()).findFirst().orElse(null);
    }

    private void refreshProbe() {
        long now = level().getGameTime();
        if (now < nextProbeAt) return;
        boolean fruitless = entity.forage().fruitlessSearch();
        if (!fruitless && (stuckTicks < EgressPolicy.STUCK_TRIGGER_TICKS || entity.life().nutrition() >= EgressPolicy.STARVING_FALLBACK)) return;
        if (!SearchBudget.take(level(), entity, Purpose.FORAGE)) {
            nextProbeAt = now + 20;
            return;
        }
        nextProbeAt = now + PROBE_INTERVAL;
        var here = entity.blockPosition();
        var level = level();
        boolean inside = underSolidRoof(level, here);
        int startDir = (probeRound * 2) & 7;
        boolean sawReachableOpen = false;
        boolean sawReachableFood = hasReachableFood(level, here);
        boolean hasHigherBlocked = false;
        BlockPos foundExit = null;
        if (inside) {
            var home = entity.habitat().shelter();
            if (home != null && home.contains(here) && home.entrance().distManhattan(here) >= 2
                    && !triedSteps.contains(new StepAttempt(here, home.entrance()))
                    && entity.life().reachable(home.entrance(), false)) {
                foundExit = home.entrance();
            }
        }
        // Re-check a kept aim first before rotating bearings so digging climbs steadily toward one daylight exit.
        int maxDrop = EgressPolicy.safeDropHeight(BodyAbility.of(entity).safeDrop(entity.family().adult()),
                entity.life().nutrition(), entity.life().personality().boldness());
        float nutrition = entity.life().nutrition();
        if (foundExit == null && persistentAim != null && !impossibleAims.contains(persistentAim)) {
            boolean aimLoaded = level.hasChunkAt(persistentAim);
            boolean aimReached = EgressPolicy.aimReached(here.getX(), here.getY(), here.getZ(),
                    persistentAim.getX(), persistentAim.getY(), persistentAim.getZ());
            if (aimLoaded && !aimReached) {
                BlockPos keepStep = findClimbStep(level, here, persistentAim);
                BlockPos keepDig = pickSoftBlock(level, here, persistentAim, triedDigs, false, entity.position(), EgressPolicy.stairSpan(entity.getBbWidth()));
                if (keepDig == null) keepDig = pickSoftBlock(level, here, persistentAim, triedDigs, true, entity.position(), EgressPolicy.stairSpan(entity.getBbWidth()));
                BlockPos keepJump = findJumpDown(level, here, persistentAim, maxDrop, triedJumps);
                WadePlan keepWade = findShallowWade(level, here, persistentAim, wadeSkip());
                WaysOver.Way keepOver = keepStep == null ? findOver(persistentAim) : null;
                boolean hasOption = keepStep != null || keepDig != null || keepJump != null || keepWade != null || keepOver != null;
                if (EgressPolicy.keepPersistentAim(true, true, false, hasOption)) {
                    if (!sawReachableFood) {
                        probeFoundBlocked = true;
                        cachedAim = persistentAim;
                        cachedExit = keepStep;
                        cachedExitIsStep = keepStep != null;
                        cachedDig = keepDig;
                        cachedJump = keepJump;
                        cachedWade = keepWade;
                        cachedOver = keepOver;
                        if (cachedDig != null && EventHooks.canEntityGrief(level, entity) && canDigBody()
                                && entity.life().energy() < EgressPolicy.minDigEnergy(nutrition)) {
                            GameplayLog.limited(entity, "egress", "wait_energy", 400,
                                    "waiting for energy to dig cell={} energy={} need={} nutrition={}",
                                    cachedDig, Math.round(entity.life().energy()), Math.round(EgressPolicy.minDigEnergy(nutrition)),
                                    Math.round(nutrition));
                        }
                        return;
                    }
                    probeFoundBlocked = false;
                    persistentAim = null;
                    cachedExit = null;
                    cachedExitIsStep = false;
                    cachedDig = null;
                    cachedJump = null;
                    cachedWade = null;
                    cachedOver = null;
                    cachedAim = null;
                    return;
                }
            }
            impossibleAims.add(persistentAim);
            impossibleAimsAt = here;
            persistentAim = null;
            probeRound++;
            nextProbeAt = now + 20;
        }
        List<BlockPos> blockedAims = new ArrayList<>();
        List<BlockPos> deepBlocked = new ArrayList<>();
        BlockPos bestOpenExit = null;
        int maxTests = fruitless && nutrition < EgressPolicy.STARVING_FALLBACK ? 32 : MAX_PROBE_TESTS;
        int maxPerRadius = fruitless && nutrition < EgressPolicy.STARVING_FALLBACK ? 8 : MAX_TESTS_PER_RADIUS;
        int tested = 0;
        for (int radius : PROBE_RADII) {
            if (tested >= maxTests || foundExit != null) break;
            int radiusTests = 0;
            for (int k = 0; k < 8 && radiusTests < maxPerRadius && tested < maxTests; k++) {
                double angle = (((startDir + k) & 7) * Math.PI) / 4.0;
                int x = here.getX() + (int) Math.round(Math.cos(angle) * radius);
                int z = here.getZ() + (int) Math.round(Math.sin(angle) * radius);
                if (!level.hasChunkAt(x, z)) continue;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                var cand = new BlockPos(x, y, z);
                int dy = Math.abs(cand.getY() - here.getY());
                if (dy > EgressPolicy.MAX_SURFACE_DELTA_Y || cand.distManhattan(here) < 4) continue;
                // Ignore tree-trunk tops returned by MOTION_BLOCKING_NO_LEAVES so a lone trunk on an open slope never counts as a rim.
                if (!NaturalShelter.stand(level, cand) || isRoofAboveAir(level, cand) || NaturalShelter.roof(level, cand)
                        || level.getBlockState(cand.below()).is(BlockTags.LOGS)) continue;
                if (impossibleAims.contains(cand)) continue;
                tested++;
                radiusTests++;
                if (entity.life().reachable(cand, false)) {
                    if (inside) {
                        if (bestOpenExit == null || EgressPolicy.compareExitAims(here.getX(), here.getY(), here.getZ(),
                                cand.getX(), cand.getY(), cand.getZ(),
                                bestOpenExit.getX(), bestOpenExit.getY(), bestOpenExit.getZ()) < 0) {
                            bestOpenExit = cand;
                        }
                    }
                    sawReachableOpen = true;
                } else {
                    if (cand.getY() > here.getY()) hasHigherBlocked = true;
                    if (dy <= EgressPolicy.MAX_DIG_DELTA_Y) blockedAims.add(cand);
                    else deepBlocked.add(cand);
                }
            }
        }
        if (foundExit == null && bestOpenExit != null) foundExit = bestOpenExit;
        boolean openGround = EgressPolicy.isOpenGround(inside, sawReachableFood, sawReachableOpen, hasHigherBlocked,
                fruitless, nutrition, !blockedAims.isEmpty() || !deepBlocked.isEmpty());
        if (openGround) {
            if (fruitless) {
                GameplayLog.limited(entity, "egress", "probe_open", 400,
                        "probe open while fruitless inside={} sawFood={} sawOpen={} higherBlocked={} blocked={} deep={} nutrition={}",
                        inside, sawReachableFood, sawReachableOpen, hasHigherBlocked, blockedAims.size(), !deepBlocked.isEmpty(), Math.round(nutrition));
            }
            probeFoundBlocked = false;
            persistentAim = null;
            cachedExit = null;
            cachedExitIsStep = false;
            cachedDig = null;
            cachedJump = null;
            cachedWade = null;
            cachedOver = null;
            cachedAim = null;
            return;
        }
        cachedExit = foundExit;
        cachedExitIsStep = false;
        if (foundExit != null) {
            probeFoundBlocked = true;
            persistentAim = null;
            cachedAim = foundExit;
            cachedDig = null;
            cachedJump = null;
            cachedWade = null;
            cachedOver = null;
            return;
        }
        if (blockedAims.isEmpty() && deepBlocked.isEmpty()) probeRound++;
        Comparator<BlockPos> aimOrder = (a, b) -> EgressPolicy.compareAims(here.getX(), here.getY(), here.getZ(),
                a.getX(), a.getY(), a.getZ(), b.getX(), b.getY(), b.getZ());
        blockedAims.sort(aimOrder);
        deepBlocked.sort(aimOrder);
        List<BlockPos> allAims = new ArrayList<>(blockedAims.size() + deepBlocked.size());
        allAims.addAll(blockedAims);
        allAims.addAll(deepBlocked);
        BlockPos blocked = allAims.isEmpty() ? null : allAims.getFirst();
        probeFoundBlocked = blocked != null;
        cachedAim = blocked;
        BlockPos dig = null;
        BlockPos climbStep = null;
        int span = EgressPolicy.stairSpan(entity.getBbWidth());
        var bodyPos = entity.position();
        boolean canDig = EventHooks.canEntityGrief(level, entity) && canDigBody();
        // Low rims (dy <= MAX_DIG_DELTA_Y) are tried before tall rims (dy = 4..20), which climb/dig/leap in stages toward light.
        for (var aim : allAims) {
            var step = findClimbStep(level, here, aim);
            var candidate = pickSoftBlock(level, here, aim, triedDigs, false, bodyPos, span);
            if (step != null || candidate != null) {
                climbStep = step;
                dig = candidate;
                cachedAim = aim;
                break;
            }
        }
        if (climbStep == null && dig == null) {
            for (var aim : allAims) {
                var candidate = pickSoftBlock(level, here, aim, triedDigs, true, bodyPos, span);
                if (candidate != null) { dig = candidate; cachedAim = aim; break; }
            }
        }
        if (climbStep == null) {
            for (var aim : allAims) {
                var over = findOver(aim);
                if (over != null) { cachedOver = over; cachedAim = aim; break; }
            }
        }
        if (climbStep == null && dig == null && cachedOver == null) {
            for (var aim : allAims) {
                var better = findBetterBankStand(level, here, aim, triedDigs, canDig, span);
                if (better != null) { climbStep = better; cachedAim = aim; break; }
            }
        }
        if (climbStep != null) {
            cachedExit = climbStep;
            cachedExitIsStep = true;
        }
        cachedDig = dig;
        persistentAim = cachedAim != null && (climbStep != null || dig != null || cachedOver != null) ? cachedAim : null;
        BlockPos jump = null;
        for (var aim : allAims) {
            jump = findJumpDown(level, here, aim, maxDrop, triedJumps);
            if (jump != null) { if (climbStep == null && dig == null && cachedOver == null) cachedAim = aim; break; }
        }
        if (jump == null && climbStep == null && dig == null && cachedOver == null)
            jump = findJumpDown(level, here, null, maxDrop, triedJumps);
        cachedJump = jump;
        cachedWade = findShallowWade(level, here, cachedAim, wadeSkip());
        if (climbStep == null && dig == null && jump == null && cachedWade == null && cachedOver == null) {
            probeRound++;
            GameplayLog.limited(entity, "egress", "no_means", 400,
                    "no egress means here aims={} blocked={} deep={} energy={} canDig={} triedDigs={} triedOver={} fruitlessDigs={}",
                    allAims.size(), blockedAims.size(), deepBlocked.size(), Math.round(entity.life().energy()),
                    canDig, triedDigs.size(), triedOver.size(), fruitlessDigs);
        }
        if (persistentAim == null && cachedAim != null && (cachedJump != null || cachedWade != null)) {
            persistentAim = cachedAim;
        }
        if (cachedDig != null && EventHooks.canEntityGrief(level, entity) && canDigBody()
                && entity.life().energy() < EgressPolicy.minDigEnergy(nutrition)) {
            GameplayLog.limited(entity, "egress", "wait_energy", 400,
                    "waiting for energy to dig cell={} energy={} need={} nutrition={}",
                    cachedDig, Math.round(entity.life().energy()), Math.round(EgressPolicy.minDigEnergy(nutrition)),
                    Math.round(nutrition));
        }
    }

    /** Bounded check for food this body actually sees and can walk to via the shared route search. */
    private boolean hasReachableFood(ServerLevel level, BlockPos here) {
        if (entity.forage().perceivedFood()) return true;
        var home = entity.habitat().shelter();
        if (home != null && home.hasFoodFor(entity) && home.pile() != null
                && home.pile().getBlockPos().distSqr(here) <= 256
                && entity.life().reachable(home.pile().getBlockPos(), false)) {
            return true;
        }
        for (var item : level.getEntitiesOfClass(ItemEntity.class, entity.getBoundingBox().inflate(10, 4, 10),
                it -> it.isAlive() && entity.life().seeksFood(it.getItem()))) {
            if (Senses.sees(entity, item) && entity.life().reachable(item.blockPosition(), false)) return true;
        }
        int checked = 0;
        var found = new ArrayList<BlockPos>();
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                int x = here.getX() + dx, z = here.getZ() + dz;
                if (level.hasChunkAt(x, z)) entity.profile().diet().column(level, x, z, here.getY(), found::add);
            }
        }
        for (var pos : found) {
            if (entity.forage().isUnreachable(pos)) continue;
            if (entity.life().reachable(pos, false)) return true;
            if (++checked >= 4) break;
        }
        return false;
    }

    /** True when solid terrain lies somewhere overhead (cave, ravine overhang, or tunnel), ignoring tree leaves. */
    private static boolean underSolidRoof(ServerLevel level, BlockPos pos) {
        return level.hasChunkAt(pos) && pos.getY() < level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
    }

    /** True when open air lies underneath {@code cand}'s floor (a shed roof, overhang, or canopy rather than solid ground). */
    private static boolean isRoofAboveAir(ServerLevel level, BlockPos cand) {
        for (int dy = 2; dy <= 6; dy++) {
            var below = cand.below(dy);
            if (!level.hasChunkAt(below)) return false;
            if (clear(level, below)) return true;
        }
        return false;
    }

    private static boolean clear(ServerLevel level, BlockPos pos) {
        return level.hasChunkAt(pos) && level.getFluidState(pos).isEmpty()
                && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    private static boolean drySoft(ServerLevel level, BlockPos pos) {
        if (!Burrowing.soft(level, pos) || Burrowing.protectsShelter(level, pos)) return false;
        if (!level.getFluidState(pos.above()).isEmpty()) return false;
        for (var side : HORIZONTAL) {
            var next = pos.relative(side);
            if (level.hasChunkAt(next) && !level.getFluidState(next).isEmpty()) return false;
        }
        return true;
    }

    /** Fallback for wet-edged shore banks: soft earth with dry ground overhead, touching only shallow water sideways. */
    private static boolean edgeSoft(ServerLevel level, BlockPos pos) {
        if (!Burrowing.soft(level, pos) || Burrowing.protectsShelter(level, pos) || !level.getFluidState(pos.above()).isEmpty()) return false;
        for (var side : HORIZONTAL) {
            var next = pos.relative(side);
            if (!level.hasChunkAt(next)) continue;
            var fluid = level.getFluidState(next);
            if (fluid.isEmpty()) continue;
            if (!fluid.is(FluidTags.WATER) || !level.getBlockState(next.below()).isFaceSturdy(level, next.below(), Direction.UP)) return false;
        }
        return true;
    }

    private static boolean noFallingAbove(ServerLevel level, BlockPos pos) {
        var above = pos.above();
        return !level.hasChunkAt(above) || !(level.getBlockState(above).getBlock() instanceof FallingBlock);
    }

    private static boolean diggable(ServerLevel level, BlockPos pos, boolean allowShallowEdge) {
        return (allowShallowEdge ? edgeSoft(level, pos) : drySoft(level, pos)) && noFallingAbove(level, pos);
    }

    /** Pick one adjacent soft block leading toward {@code aim}: when {@code aim} lies above {@code here}, carve upward stairs toward light instead of cutting a level tunnel. */
    @Nullable static BlockPos pickSoftBlock(ServerLevel level, BlockPos here, BlockPos aim) {
        return pickSoftBlock(level, here, aim, Set.of(), false, Vec3.atBottomCenterOf(here), 1);
    }

    @Nullable private static BlockPos pickSoftBlock(ServerLevel level, BlockPos here, BlockPos aim, Set<BlockPos> skip,
                                                    boolean allowShallowEdge, Vec3 bodyPos, int span) {
        double dx = aim.getX() - here.getX();
        double dz = aim.getZ() - here.getZ();
        boolean climbUp = EgressPolicy.wantsUpwardDig(here.getY(), aim.getY());
        var dirs = Arrays.copyOf(HORIZONTAL, HORIZONTAL.length);
        Arrays.sort(dirs, Comparator.comparingDouble(
                (Direction d) -> d.getStepX() * dx + d.getStepZ() * dz).reversed());

        if (climbUp) {
            var head = here.above();
            // Upward Pass 1: preserve sturdy ahead block as a 1-block step; open head-height cell above it, then overhead headroom, then upper cell.
            for (var d : dirs) {
                var ahead = here.relative(d);
                var aheadUp = ahead.above();
                var aheadHead = aheadUp.above();
                if (!level.getBlockState(ahead).isFaceSturdy(level, ahead, Direction.UP)) continue;
                if (!skip.contains(aheadUp) && diggable(level, aheadUp, allowShallowEdge) && clear(level, aheadHead)) {
                    return aheadUp.immutable();
                }
                if (clear(level, aheadUp) && !skip.contains(head) && diggable(level, head, allowShallowEdge)) {
                    return head.immutable();
                }
                if (clear(level, aheadUp) && !skip.contains(aheadHead) && diggable(level, aheadHead, allowShallowEdge)) {
                    return aheadHead.immutable();
                }
                // Wide bodies (width >= 1.0, e.g. pregnant adults) need a 2-wide footprint in WalkNodeEvaluator before a carved stair becomes reachable.
                if (span >= 2 && clear(level, aheadUp) && d.getStepX() * dx + d.getStepZ() * dz >= 0) {
                    var wide = pickWideStairCell(level, here, d, aheadUp, aim, bodyPos, skip, allowShallowEdge);
                    if (wide != null) return wide;
                }
            }
            // Wide body with an already-open 1-wide corridor ahead: widen flanks or upper step cells before giving up.
            if (span >= 2) {
                for (var d : dirs) {
                    if (d.getStepX() * dx + d.getStepZ() * dz < 0) continue;
                    var ahead = here.relative(d);
                    var aheadUp = ahead.above();
                    if (!clear(level, ahead) || !clear(level, aheadUp)) continue;
                    var wide = pickWideStairCell(level, here, d, aheadUp, aim, bodyPos, skip, allowShallowEdge);
                    if (wide != null) return wide;
                    var cw = d.getClockWise();
                    var ccw = d.getCounterClockWise();
                    var side = cw.getStepX() * dx + cw.getStepZ() * dz >= ccw.getStepX() * dx + ccw.getStepZ() * dz ? cw : ccw;
                    var other = side == cw ? ccw : cw;
                    for (var flank : new BlockPos[] { ahead.relative(side), ahead.relative(other), here.relative(side) }) {
                        if (bodyPos.distanceToSqr(Vec3.atCenterOf(flank)) <= 8.5
                                && !skip.contains(flank) && diggable(level, flank, allowShallowEdge)) {
                            return flank.immutable();
                        }
                    }
                }
            }
            // Upward Pass 2: any soft upper block facing the light/aim before considering foot-level cells.
            for (var d : dirs) {
                var aheadUp = here.relative(d).above();
                if (!skip.contains(aheadUp) && diggable(level, aheadUp, allowShallowEdge)) return aheadUp.immutable();
            }
            if (!skip.contains(head) && diggable(level, head, allowShallowEdge)) return head.immutable();
            // Upward Pass 3: when adjacent upper cells are already open, reach one cell further along an open corridor.
            for (var d : dirs) {
                if (d.getStepX() * dx + d.getStepZ() * dz < 0) continue;
                var ahead = here.relative(d);
                var aheadUp = ahead.above();
                if (!clear(level, ahead) || !clear(level, aheadUp)) continue;
                for (var far : new BlockPos[] { aheadUp.relative(d), aheadUp.relative(d.getClockWise()), aheadUp.relative(d.getCounterClockWise()) }) {
                    if (bodyPos.distanceToSqr(Vec3.atCenterOf(far)) <= 8.5
                            && !skip.contains(far) && diggable(level, far, allowShallowEdge)) {
                        return far.immutable();
                    }
                }
            }
            // Do not carve away sturdy foot-level steps when trying to climb upward toward daylight.
            return null;
        }

        // Pass 1: a single dig that immediately opens a passable gap or turns a 2-block wall into a 1-block climbable step.
        for (var d : dirs) {
            var ahead = here.relative(d);
            var aheadUp = ahead.above();
            if (!skip.contains(ahead) && diggable(level, ahead, allowShallowEdge) && clear(level, aheadUp)) return ahead.immutable();
            if (!skip.contains(aheadUp) && diggable(level, aheadUp, allowShallowEdge)
                    && level.getBlockState(ahead).isFaceSturdy(level, ahead, Direction.UP)
                    && clear(level, aheadUp.above())) {
                return aheadUp.immutable();
            }
        }
        // Pass 2: any soft horizontal blocker or upper ledge facing the goal.
        for (var d : dirs) {
            var ahead = here.relative(d);
            var aheadUp = ahead.above();
            if (!skip.contains(ahead) && diggable(level, ahead, allowShallowEdge)) return ahead.immutable();
            if (!skip.contains(aheadUp) && diggable(level, aheadUp, allowShallowEdge)) return aheadUp.immutable();
        }
        // Pass 3: overhead cell blocking a step up onto a sturdy adjacent ledge.
        var head = here.above();
        if (!skip.contains(head) && diggable(level, head, allowShallowEdge)) {
            for (var d : dirs) {
                var ahead = here.relative(d);
                if (level.getBlockState(ahead).isFaceSturdy(level, ahead, Direction.UP) && clear(level, ahead.above())) {
                    return head.immutable();
                }
            }
        }
        return null;
    }

    /** Picks a flank or forward upper cell within scraping reach so a wide body (e.g. pregnant adult, width >= 1.0) widens its stair to fit its footprint. */
    @Nullable private static BlockPos pickWideStairCell(ServerLevel level, BlockPos here, Direction d, BlockPos aheadUp,
                                                        BlockPos aim, Vec3 bodyPos, Set<BlockPos> skip, boolean allowShallowEdge) {
        double dx = aim.getX() - here.getX();
        double dz = aim.getZ() - here.getZ();
        var cw = d.getClockWise();
        var ccw = d.getCounterClockWise();
        var side = cw.getStepX() * dx + cw.getStepZ() * dz >= ccw.getStepX() * dx + ccw.getStepZ() * dz ? cw : ccw;
        var other = side == cw ? ccw : cw;
        BlockPos[] cells = {
                aheadUp.relative(side),
                aheadUp.relative(d),
                aheadUp.relative(d).relative(side),
                here.relative(side).above(),
                aheadUp.relative(other)
        };
        for (var cell : cells) {
            if (bodyPos.distanceToSqr(Vec3.atCenterOf(cell)) <= 8.5
                    && !skip.contains(cell) && diggable(level, cell, allowShallowEdge)) {
                return cell.immutable();
            }
        }
        return null;
    }

    /** One climbable upward step or already-dug forward step strictly closer to {@code aim}, skipping previously failed (from, to) steps. */
    @Nullable private BlockPos findClimbStep(ServerLevel level, BlockPos here, BlockPos aim) {
        if (!EgressPolicy.wantsUpwardDig(here.getY(), aim.getY())) return null;
        double dx = aim.getX() - here.getX();
        double dz = aim.getZ() - here.getZ();
        var dirs = Arrays.copyOf(HORIZONTAL, HORIZONTAL.length);
        Arrays.sort(dirs, Comparator.comparingDouble(
                (Direction d) -> d.getStepX() * dx + d.getStepZ() * dz).reversed());
        boolean wide = EgressPolicy.stairSpan(entity.getBbWidth()) >= 2;
        for (var d : dirs) {
            if (d.getStepX() * dx + d.getStepZ() * dz <= 0) continue;
            var step = here.relative(d).above();
            if (!triedSteps.contains(new StepAttempt(here, step)) && safeLanding(level, step) && entity.life().reachable(step, false))
                return step.immutable();
            if (wide) {
                var cw = d.getClockWise();
                var ccw = d.getCounterClockWise();
                var side = cw.getStepX() * dx + cw.getStepZ() * dz >= ccw.getStepX() * dx + ccw.getStepZ() * dz ? cw : ccw;
                var diag = step.relative(side);
                if (!triedSteps.contains(new StepAttempt(here, diag)) && safeLanding(level, diag) && entity.life().reachable(diag, false))
                    return diag.immutable();
            }
        }
        int hereDist = horizontalDistSqr(here, aim);
        for (var d : dirs) {
            if (d.getStepX() * dx + d.getStepZ() * dz <= 0) continue;
            var flat = here.relative(d);
            if (horizontalDistSqr(flat, aim) < hereDist && !triedSteps.contains(new StepAttempt(here, flat))
                    && openedHere(flat) && safeLanding(level, flat) && entity.life().reachable(flat, false)) {
                return flat.immutable();
            }
            if (wide) {
                var cw = d.getClockWise();
                var ccw = d.getCounterClockWise();
                var side = cw.getStepX() * dx + cw.getStepZ() * dz >= ccw.getStepX() * dx + ccw.getStepZ() * dz ? cw : ccw;
                var diag = flat.relative(side);
                if (horizontalDistSqr(diag, aim) < hereDist && !triedSteps.contains(new StepAttempt(here, diag))
                        && openedHere(diag) && safeLanding(level, diag) && entity.life().reachable(diag, false)) {
                    return diag.immutable();
                }
            }
        }
        return null;
    }

    /** Bounded walk along the bank (up to 8 blocks from {@code here}) to find a strictly higher stand or one where the next dig/climb stage works. */
    @Nullable private BlockPos findBetterBankStand(ServerLevel level, BlockPos here, BlockPos aim,
                                                     Set<BlockPos> skipDigs, boolean canDig, int span) {
        var dirs = Arrays.copyOf(HORIZONTAL, HORIZONTAL.length);
        double dx = aim.getX() - here.getX();
        double dz = aim.getZ() - here.getZ();
        Arrays.sort(dirs, Comparator.comparingDouble(
                (Direction d) -> d.getStepX() * dx + d.getStepZ() * dz).reversed());
        var queue = new ArrayDeque<BlockPos>();
        var depth = new HashMap<BlockPos, Integer>();
        var start = here.immutable();
        queue.add(start);
        depth.put(start, 0);
        BlockPos bestHigher = null, bestWork = null;
        int bestWorkDist = Integer.MAX_VALUE;
        int visited = 0;
        while (!queue.isEmpty() && visited++ < 64) {
            var cur = queue.poll();
            int dSteps = depth.get(cur);
            if (!cur.equals(start) && !triedSteps.contains(new StepAttempt(here, cur))) {
                if (cur.getY() > here.getY()) {
                    if ((bestHigher == null || cur.getY() > bestHigher.getY()
                            || cur.getY() == bestHigher.getY() && cur.distSqr(here) < bestHigher.distSqr(here))
                            && entity.life().reachable(cur, false)) {
                        bestHigher = cur;
                    }
                } else if (canDig && dSteps >= 1 && dSteps < bestWorkDist
                        && pickSoftBlock(level, cur, aim, skipDigs, true, Vec3.atBottomCenterOf(cur), span) != null
                        && entity.life().reachable(cur, false)) {
                    bestWork = cur;
                    bestWorkDist = dSteps;
                }
            }
            if (dSteps >= 8) continue;
            for (var d : dirs) {
                for (int dy : new int[] { 1, 0, -1 }) {
                    var next = cur.relative(d).above(dy).immutable();
                    if (depth.containsKey(next) || Math.abs(next.getY() - here.getY()) > 4) continue;
                    if (safeLanding(level, next)) {
                        depth.put(next, dSteps + 1);
                        queue.add(next);
                        break;
                    }
                }
            }
        }
        return bestHigher != null ? bestHigher : bestWork;
    }

    private boolean openedHere(BlockPos cell) {
        return EgressPolicy.levelStepLeads(opened.contains(cell) || opened.contains(cell.above()));
    }

    private static boolean shallowWater(ServerLevel level, BlockPos pos) {
        return level.hasChunkAt(pos) && level.getFluidState(pos).is(FluidTags.WATER)
                && clear(level, pos.above())
                && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP);
    }

    private Set<BlockPos> wadeSkip() {
        var skip = new HashSet<>(triedWades);
        skip.addAll(wadedWater);
        return skip;
    }

    /** The shallow water the crossing ran through, as far to its sides as a wade reaches: the same ditch a step along is no other way. */
    private static Set<BlockPos> crossedWater(ServerLevel level, List<BlockPos> route) {
        var water = new HashSet<BlockPos>(route);
        var open = new ArrayDeque<BlockPos>(route);
        while (!open.isEmpty() && water.size() < 48) {
            var cell = open.poll();
            for (var d : HORIZONTAL) {
                var next = cell.relative(d);
                if (shallowWater(level, next) && water.add(next)) open.add(next);
            }
        }
        return water;
    }

    /** Bounded BFS across dry ground (up to 6 blocks from {@code here}) to find the nearest shallow-water crossing (up to {@link EgressPolicy#MAX_WADE_STEPS} cells) to a different bank. */
    @Nullable private static WadePlan findShallowWade(ServerLevel level, BlockPos here, @Nullable BlockPos aim, Set<BlockPos> skip) {
        var dirs = Arrays.copyOf(HORIZONTAL, HORIZONTAL.length);
        if (aim != null) {
            double dx = aim.getX() - here.getX();
            double dz = aim.getZ() - here.getZ();
            Arrays.sort(dirs, Comparator.comparingDouble(
                    (Direction d) -> d.getStepX() * dx + d.getStepZ() * dz).reversed());
        }
        var dryQueue = new ArrayDeque<BlockPos>();
        var dryDepth = new HashMap<BlockPos, Integer>();
        var startPos = here.immutable();
        dryQueue.add(startPos);
        dryDepth.put(startPos, 0);
        int dryVisited = 0;
        while (!dryQueue.isEmpty() && dryVisited++ < 64) {
            var bankPos = dryQueue.poll();
            int dSteps = dryDepth.get(bankPos);
            var plan = findWadeFromBank(level, bankPos, aim, dirs, skip);
            if (plan != null) return plan;
            if (dSteps >= 6) continue;
            for (var d : dirs) {
                var next = bankPos.relative(d).immutable();
                if (!dryDepth.containsKey(next) && safeLanding(level, next)) {
                    dryDepth.put(next, dSteps + 1);
                    dryQueue.add(next);
                }
            }
        }
        return null;
    }

    @Nullable private static WadePlan findWadeFromBank(ServerLevel level, BlockPos startBank, @Nullable BlockPos aim,
                                                       Direction[] dirs, Set<BlockPos> skip) {
        var queue = new ArrayDeque<BlockPos>();
        var parent = new HashMap<BlockPos, BlockPos>();
        var depth = new HashMap<BlockPos, Integer>();
        for (var d : dirs) {
            for (int dy : new int[] { 0, -1 }) {
                var edge = startBank.relative(d).above(dy).immutable();
                if (skip.contains(edge) || depth.containsKey(edge) || !shallowWater(level, edge)) continue;
                if (dy == -1 && !clear(level, startBank.relative(d))) continue;
                queue.add(edge);
                parent.put(edge, null);
                depth.put(edge, 1);
            }
        }
        if (queue.isEmpty()) return null;
        boolean preferHigher = aim != null && aim.getY() > startBank.getY();
        WadePlan best = null;
        int bestSteps = Integer.MAX_VALUE;
        int visited = 0;
        while (!queue.isEmpty() && visited++ < 48) {
            var cur = queue.poll();
            int steps = depth.get(cur);
            for (var out : dirs) {
                var bank = cur.relative(out);
                for (var land : new BlockPos[] { bank, bank.above() }) {
                    if (EgressPolicy.isDifferentBank(startBank.getX(), startBank.getZ(), land.getX(), land.getZ()) && safeLanding(level, land)) {
                        var route = new ArrayList<BlockPos>();
                        for (BlockPos node = cur; node != null; node = parent.get(node)) route.add(node);
                        java.util.Collections.reverse(route);
                        var candidate = new WadePlan(route.getFirst(), List.copyOf(route), land.immutable(), startBank.immutable());
                        if (!preferHigher) return candidate;
                        boolean better = best == null
                                || land.getY() > best.farBank().getY()
                                || land.getY() == best.farBank().getY() && steps < bestSteps;
                        if (better) {
                            best = candidate;
                            bestSteps = steps;
                            if (land.getY() > startBank.getY()) return best;
                        }
                    }
                }
            }
            if (steps >= EgressPolicy.MAX_WADE_STEPS) continue;
            for (var out : dirs) {
                var next = cur.relative(out).immutable();
                if (!depth.containsKey(next) && shallowWater(level, next)) {
                    depth.put(next, steps + 1);
                    parent.put(next, cur);
                    queue.add(next);
                }
            }
        }
        return best;
    }

    private static boolean safeLanding(ServerLevel level, BlockPos pos) {
        if (!clear(level, pos) || !clear(level, pos.above())) return false;
        var below = pos.below();
        if (!level.hasChunkAt(below) || !level.getFluidState(below).isEmpty()) return false;
        var floor = level.getBlockState(below);
        if (!floor.isFaceSturdy(level, below, Direction.UP)) return false;
        var at = level.getBlockState(pos);
        return !floor.is(Blocks.MAGMA_BLOCK) && !floor.is(Blocks.CACTUS) && !floor.is(Blocks.CAMPFIRE)
                && !floor.is(Blocks.SOUL_CAMPFIRE) && !floor.is(Blocks.SWEET_BERRY_BUSH) && !floor.is(Blocks.POWDER_SNOW)
                && !at.is(Blocks.FIRE) && !at.is(Blocks.SOUL_FIRE) && !at.is(Blocks.SWEET_BERRY_BUSH)
                && !at.is(Blocks.CACTUS) && !at.is(Blocks.POWDER_SNOW);
    }

    @Nullable private static BlockPos findJumpDown(ServerLevel level, BlockPos here, @Nullable BlockPos aim,
                                                 int maxDrop, Set<BlockPos> skip) {
        if (maxDrop < 2) return null;
        var dirs = Arrays.copyOf(HORIZONTAL, HORIZONTAL.length);
        double dx = aim != null ? aim.getX() - here.getX() : 0;
        double dz = aim != null ? aim.getZ() - here.getZ() : 0;
        if (aim != null) {
            Arrays.sort(dirs, Comparator.comparingDouble(
                    (Direction d) -> d.getStepX() * dx + d.getStepZ() * dz).reversed());
        }
        for (var d : dirs) {
            if (aim != null && (d.getStepX() * dx + d.getStepZ() * dz) < 0) continue;
            var edge = here.relative(d);
            if (!clear(level, edge) || !clear(level, edge.above())) continue;
            if (level.getBlockState(edge.below()).isFaceSturdy(level, edge.below(), Direction.UP)) continue;
            for (int drop = 2; drop <= maxDrop; drop++) {
                var land = edge.below(drop);
                if (!clear(level, land)) break;
                if (safeLanding(level, land)) {
                    var imm = land.immutable();
                    if (!skip.contains(imm) && hasWayOnOrBack(level, imm, here, aim)) return imm;
                    break;
                }
            }
        }
        return null;
    }

    /** Bounded walk check from a jump landing so nobody hops into a sealed hole: accepts only a real way back to {@code here}'s height or reaching {@code aim}. */
    private static boolean hasWayOnOrBack(ServerLevel level, BlockPos land, BlockPos here, @Nullable BlockPos aim) {
        var queue = new ArrayDeque<BlockPos>();
        var visited = new HashSet<BlockPos>();
        queue.add(land);
        visited.add(land);
        int steps = 0;
        while (!queue.isEmpty() && steps < 32) {
            var cur = queue.poll();
            steps++;
            if (cur.getY() >= here.getY() && cur.distManhattan(here) <= 6) return true;
            if (aim != null && cur.distManhattan(aim) <= 2) return true;
            for (var d : HORIZONTAL) {
                for (int dy = -1; dy <= 1; dy++) {
                    var next = cur.relative(d).above(dy);
                    if (next.distManhattan(land) > 6 || visited.contains(next)) continue;
                    if (safeLanding(level, next)) {
                        visited.add(next);
                        queue.add(next);
                        break;
                    }
                }
            }
        }
        return false;
    }

    private EgressPolicy.StepKind currentStep() {
        float nutrition = entity.life().nutrition();
        if (!EgressPolicy.shouldAttemptEgress(entity.forage().fruitlessSearch(), stuckTicks, nutrition, probeFoundBlocked))
            return EgressPolicy.StepKind.NONE;
        long sinceCall = lastCallAt <= 0 ? Long.MAX_VALUE : level().getGameTime() - lastCallAt;
        boolean callsExhausted = !EgressPolicy.canCall(callsAtAnchor, nutrition, heardSomeoneNew(), sinceCall);
        boolean walkOut = cachedExit != null && !cachedExitIsStep;
        if (EgressPolicy.leaveToOtherWay(DomainHooks.wayOut(entity), walkOut)) return EgressPolicy.StepKind.NONE;
        boolean jump = cachedJump != null && leaps(cachedJump);
        // No young follows through water, and none is carried into it.
        boolean wade = cachedWade != null && WadeAcross.lasts(entity, cachedWade.shallowSteps().size())
                && goesFrom(!youngBeside().isEmpty(), cachedWade.shallowSteps().size());
        var over = cachedOver == null || !bringsYoung(cachedOver) ? EgressPolicy.StepKind.NONE
                : cachedOver.kind().equals(WaysOver.LEAP) ? EgressPolicy.StepKind.LEAP : EgressPolicy.StepKind.EARTH;
        boolean stays = cachedOver != null && over == EgressPolicy.StepKind.NONE;
        if (cachedJump != null && !jump || cachedWade != null && !wade || stays) {
            GameplayLog.limited(entity, "egress", "stay_young", 400,
                    "staying with young jump={} wade={} over={} young={} nutrition={}", cachedJump != null && !jump,
                    cachedWade != null && !wade, stays, youngBeside().size(), Math.round(nutrition));
        }
        var kind = EgressPolicy.chooseAction(EventHooks.canEntityGrief(level(), entity), canDigBody(),
                cachedExit != null, cachedDig != null, fruitlessDigs, jump, wade, over, hasNearbyKin(),
                entity.life().energy(), nutrition, entity.life().personality().boldness(), callsExhausted);
        reopenIfStalled(kind == EgressPolicy.StepKind.NONE || kind == EgressPolicy.StepKind.WAIT_ENERGY);
        if (kind == EgressPolicy.StepKind.WAIT_ENERGY) return EgressPolicy.StepKind.NONE;
        if (kind == EgressPolicy.StepKind.CALL && level().getGameTime() < nextCallAt) return EgressPolicy.StepKind.NONE;
        return kind;
    }

    /** It chews, or food lies right by it (a bowl just filled, a portion thrown down): it eats that and stays. Looked for twice a second. */
    private boolean mealBeside() {
        if (entity.life().mealTicks() > 0) return true;
        long now = level().getGameTime();
        if (now >= nextMealLook) {
            nextMealLook = now + 10;
            mealBeside = entity.life().foodAtHand();
        }
        return mealBeside;
    }

    @Override protected boolean eligible() {
        if (entity.onGround() && (overAction == null || overAction.interruptible()) && activeHop == null && mealBeside()) return false;
        if (committed()) return !finished && activeKind != EgressPolicy.StepKind.NONE && stillValid();
        updateStuckTracker();
        if (!baseCanRun()) return false;
        refreshProbe();
        return currentStep() != EgressPolicy.StepKind.NONE;
    }

    @Override protected List<Desire> wants() {
        var kind = committed() ? activeKind : currentStep();
        if (kind == EgressPolicy.StepKind.NONE) return List.of();
        double want = EgressPolicy.desire(entity.life().nutrition(), stuckTicks, kind);
        return List.of(Desire.offer("forage", "egress", null, want, 0, Tier.URGENT,
                () -> List.of(entity.blockPosition(), kind.name()),
                () -> kind.name().toLowerCase() + (cachedAim != null ? " aim=" + cachedAim.toShortString() : "")));
    }

    @Override public Commitment commitment() {
        return activeKind == EgressPolicy.StepKind.DIG || activeKind == EgressPolicy.StepKind.EXIT
                || activeKind == EgressPolicy.StepKind.JUMP || activeKind == EgressPolicy.StepKind.WADE || over(activeKind)
                ? Commitment.SOFT : Commitment.NONE;
    }

    @Override public double progress() {
        if (activeKind == EgressPolicy.StepKind.EXIT) {
            return Math.clamp((double) workTicks / EXIT_TIMEOUT_TICKS, 0.0, 1.0);
        }
        if (activeKind == EgressPolicy.StepKind.DIG && digCell != null) {
            var state = level().getBlockState(digCell);
            return Math.clamp((double) workTicks / Math.max(1, Burrowing.digTicks(state)), 0.0, 1.0);
        }
        if (activeKind == EgressPolicy.StepKind.JUMP || activeKind == EgressPolicy.StepKind.WADE || over(activeKind)) {
            return Math.clamp((double) workTicks / 60.0, 0.0, 1.0);
        }
        return activeKind == EgressPolicy.StepKind.CALL ? Math.clamp((double) workTicks / CALL_WAIT_TICKS, 0.0, 1.0) : 0;
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var kind = currentStep();
        if (kind == EgressPolicy.StepKind.NONE) return false;
        activeKind = kind;
        aimCell = cachedAim;
        exitCell = kind == EgressPolicy.StepKind.EXIT ? cachedExit : null;
        digCell = kind == EgressPolicy.StepKind.DIG ? cachedDig : null;
        jumpCell = kind == EgressPolicy.StepKind.JUMP ? cachedJump : null;
        activeWadePlan = kind == EgressPolicy.StepKind.WADE ? cachedWade : null;
        activeHop = null;
        activeWade = null;
        activeLift = null;
        walkedTo = null;
        takenUp.clear();
        if (over(activeKind)) {
            activeOver = cachedOver;
            workTicks = 0;
            finished = false;
            if (startOver(true)) return true;
            cachedOver = null;
            return false;
        }
        if (activeKind == EgressPolicy.StepKind.EXIT) {
            exitIsStep = cachedExitIsStep;
            exitFrom = entity.blockPosition().immutable();
            bestExitDistSq = exitCell == null ? Double.POSITIVE_INFINITY
                    : Math.pow(entity.getX() - (exitCell.getX() + 0.5), 2) + Math.pow(entity.getZ() - (exitCell.getZ() + 0.5), 2);
            exitStallTicks = 0;
            if (exitCell == null || !entity.life().navigate(exitCell, 1.05, false)) {
                if (exitCell != null) triedSteps.add(new StepAttempt(exitFrom, exitCell));
                cachedExit = null;
                cachedExitIsStep = false;
                exitFrom = null;
                return false;
            }
            GameplayLog.event(entity, "egress", "exiting aim={} nutrition={} stuckTicks={}",
                    exitCell, Math.round(entity.life().nutrition()), stuckTicks);
            workTicks = 0;
            finished = false;
            return true;
        }
        if (activeKind == EgressPolicy.StepKind.JUMP) {
            if (jumpCell == null || !safeLanding(level(), jumpCell)) {
                cachedJump = null;
                return false;
            }
            workTicks = 0;
            finished = false;
            return takeUpOrLeap();
        }
        if (activeKind == EgressPolicy.StepKind.WADE) {
            if (activeWadePlan == null || !shallowWater(level(), activeWadePlan.edge())) {
                cachedWade = null;
                return false;
            }
            workTicks = 0;
            finished = false;
            if (entity.blockPosition().distSqr(activeWadePlan.startBank()) > 2.25) {
                if (!entity.life().navigate(activeWadePlan.startBank(), 1.05, false)) {
                    triedWades.add(activeWadePlan.edge());
                    cachedWade = null;
                    return false;
                }
                wadeWalkingToBank = true;
                return true;
            }
            return startWadeAcross();
        }
        if (activeKind == EgressPolicy.StepKind.DIG && (digCell == null || !edgeSoft(level(), digCell))) {
            if (digCell != null) triedDigs.add(digCell);
            cachedDig = null;
            return false;
        }
        workTicks = 0;
        finished = false;
        SurfaceApproach.halt(entity);
        return true;
    }

    @Override public boolean stillValid() {
        if (finished) return false;
        if (over(activeKind)) {
            // In the air, or once sprung, it is seen through.
            return overAction != null && (entity.onGround() && overAction.interruptible() ? baseCanRun() : entity.isAlive());
        }
        if (activeKind == EgressPolicy.StepKind.JUMP) {
            return activeHop != null ? entity.isAlive() : activeLift != null && baseCanRun();
        }
        if (activeKind == EgressPolicy.StepKind.WADE) {
            return wadeWalkingToBank
                    ? baseCanRun() && activeWadePlan != null && shallowWater(level(), activeWadePlan.edge())
                    : entity.isAlive() && activeWade != null;
        }
        if (!baseCanRun()) return false;
        if (activeKind == EgressPolicy.StepKind.EXIT) {
            return exitCell != null && (exitIsStep || underSolidRoof(level(), entity.blockPosition()));
        }
        if (activeKind == EgressPolicy.StepKind.DIG) {
            return digCell != null && edgeSoft(level(), digCell)
                    && EventHooks.canEntityGrief(level(), entity)
                    && canDigBody()
                    && entity.life().energy() >= EgressPolicy.minDigEnergy(entity.life().nutrition())
                    && entity.distanceToSqr(Vec3.atCenterOf(digCell)) <= 9.0;
        }
        return activeKind == EgressPolicy.StepKind.CALL;
    }

    /** At the ledge: take up the next young that cannot come down by itself, else leap. False when neither begins. */
    private boolean takeUpOrLeap() {
        int drop = entity.blockPosition().getY() - jumpCell.getY();
        for (var young : youngBeside()) {
            if (follows(young, drop) || !canTake(young)) continue;
            var pickup = entity.family().carry().pickup(young, null);
            // One walk to its side; a lift that asks to walk again cannot be made from here.
            boolean walk = pickup instanceof Walk;
            if (walk && young.getUUID().equals(walkedTo) || !entity.motor().run(this, pickup)) {
                untaken.add(young.getUUID());
                continue;
            }
            walkedTo = walk ? young.getUUID() : null;
            lifting = young.getUUID();
            if (!walk) takenUp.add(young);
            activeLift = pickup;
            GameplayLog.event(entity, "egress", "taking up young={} drop={} nutrition={}",
                    young.getUUID(), jumpCell, Math.round(entity.life().nutrition()));
            return true;
        }
        if (!leaps(jumpCell)) {
            // More young than she can hold at once: those that found no hold are no load she can take from here.
            for (var young : youngBeside()) if (!follows(young, drop)) untaken.add(young.getUUID());
            cachedJump = null;
            return false;
        }
        var hop = new Hop(Vec3.atBottomCenterOf(jumpCell));
        if (!entity.motor().run(this, hop)) {
            triedJumps.add(jumpCell);
            cachedJump = null;
            return false;
        }
        activeHop = hop;
        GameplayLog.event(entity, "egress", "jumping drop={} carrying={} nutrition={} bold={}",
                jumpCell, entity.family().carry().riders().size(), Math.round(entity.life().nutrition()),
                entity.life().personality().boldness());
        return true;
    }

    /** The walk to the stand where {@code mayWalk} and she is not there, else the way's one action. */
    private boolean startOver(boolean mayWalk) {
        boolean walk = mayWalk && !SurfaceApproach.arrived(entity, activeOver.stand());
        var action = walk ? new Walk(activeOver.stand()) : activeOver.action().get();
        if (!entity.motor().run(this, action)) {
            triedOver.add(activeOver.target());
            return false;
        }
        overAction = action;
        if (!walk) GameplayLog.event(entity, "egress", "{} target={} aim={} nutrition={} stuckTicks={}", activeOver.kind(),
                activeOver.target(), aimCell, Math.round(entity.life().nutrition()), stuckTicks);
        return true;
    }

    private Step advanceOver() {
        workTicks++;
        if (entity.motor().current() == overAction) return Step.RUNNING;
        var last = entity.motor().last();
        boolean done = last instanceof Outcome.Done;
        if (done && overAction instanceof Walk && startOver(false)) return Step.RUNNING;
        if (done && !(overAction instanceof Walk)) {
            callsAtAnchor = 0;
            lastProgressAt = level().getGameTime();
            entity.forage().forgetFruitless();
            probeFoundBlocked = false;
            persistentAim = null;
        } else if (overAction instanceof Walk && !done) {
            // Only the failed stand is ruled out here so another stand or means gets its turn.
            var standPos = BlockPos.containing(activeOver.stand());
            triedOverStands.add(standPos);
            GameplayLog.event(entity, "egress", "over stand failed kind={} stand={} target={} result={}",
                    activeOver.kind(), standPos, activeOver.target(), last);
        } else if (!(last instanceof Outcome.Blocked blocked && blocked.reason() == Reason.SLIPPED)) {
            // A jump that fell short keeps its landing: the body itself holds that spot closed until it has rested.
            triedOver.add(activeOver.target());
            GameplayLog.event(entity, "egress", "over failed kind={} target={} result={}",
                    activeOver.kind(), activeOver.target(), last);
        }
        cachedOver = null;
        nextProbeAt = level().getGameTime() + 20;
        finished = true;
        return Step.DONE;
    }

    private boolean startWadeAcross() {
        if (activeWadePlan == null || !shallowWater(level(), activeWadePlan.edge())) {
            cachedWade = null;
            return false;
        }
        float maxWet = EgressPolicy.maxWadeWetness(entity.life().nutrition());
        var wade = new WadeAcross(activeWadePlan.shallowSteps(), activeWadePlan.farBank(), entity.blockPosition().immutable(), maxWet);
        if (!entity.motor().run(this, wade)) {
            triedWades.add(activeWadePlan.edge());
            cachedWade = null;
            return false;
        }
        activeWade = wade;
        wadeWalkingToBank = false;
        workTicks = 0;
        GameplayLog.event(entity, "egress", "wading across edge={} far={} steps={} maxWet={} nutrition={} stuckTicks={}",
                activeWadePlan.edge(), activeWadePlan.farBank(), activeWadePlan.shallowSteps().size(),
                Math.round(maxWet), Math.round(entity.life().nutrition()), stuckTicks);
        return true;
    }

    private void emitHelpCall() {
        var level = level();
        entity.speakCue("stuck_help");
        for (var witness : Senses.witnesses(level, entity.getEyePosition(), null, Cue.HELP_CALL, entity)) {
            var z = witness.body();
            if (z != entity && z.isAlive() && entity.life().canRecognize(z)) z.family().heardHelpCall(entity);
        }
        for (var npc : level.getEntitiesOfClass(HumanNpc.class, entity.getBoundingBox().inflate(Cue.HELP_CALL.loudness, 6, Cue.HELP_CALL.loudness),
                n -> n.isAlive() && n.isStreetActive() && n.attitude() == HumanNpc.Attitude.CARING
                        && Senses.perceives(n, entity, Cue.HELP_CALL) != null)) {
            npc.answerHelpCall(entity);
        }
    }

    @Override public Step advance() {
        if (over(activeKind)) return advanceOver();
        if (activeKind == EgressPolicy.StepKind.JUMP) {
            workTicks++;
            if (activeLift != null) {
                if (entity.motor().current() == activeLift) return Step.RUNNING;
                if (!(entity.motor().last() instanceof Outcome.Done)) untaken.add(lifting);
                activeLift = null;
                if (takeUpOrLeap()) return Step.RUNNING;
                nextProbeAt = level().getGameTime() + 40;
                finished = true;
                return Step.DONE;
            }
            if (activeHop != null && entity.motor().current() == activeHop) return Step.RUNNING;
            boolean ok = entity.motor().last() instanceof Outcome.Done;
            if (jumpCell != null) triedJumps.add(jumpCell);
            cachedJump = null;
            if (ok) {
                callsAtAnchor = 0;
                lastProgressAt = level().getGameTime();
                entity.forage().forgetFruitless();
                probeFoundBlocked = false;
                GameplayLog.event(entity, "egress", "jumped drop={} nutrition={} ticks={}",
                        jumpCell, Math.round(entity.life().nutrition()), workTicks);
            }
            nextProbeAt = level().getGameTime() + 40;
            finished = true;
            return Step.DONE;
        }
        if (activeKind == EgressPolicy.StepKind.WADE) {
            workTicks++;
            if (wadeWalkingToBank) {
                if (activeWadePlan == null) return Step.DONE;
                if (entity.blockPosition().distSqr(activeWadePlan.startBank()) <= 2.25) {
                    SurfaceApproach.halt(entity);
                    wadeWalkingToBank = false;
                    if (startWadeAcross()) return Step.RUNNING;
                    nextProbeAt = level().getGameTime() + 40;
                    finished = true;
                    return Step.DONE;
                }
                if (workTicks >= 160 || entity.getNavigation().isDone()) {
                    triedWades.add(activeWadePlan.edge());
                    cachedWade = null;
                    nextProbeAt = level().getGameTime() + 40;
                    finished = true;
                    return Step.DONE;
                }
                return Step.RUNNING;
            }
            if (activeWade != null && entity.motor().current() == activeWade) return Step.RUNNING;
            if (activeWadePlan != null) triedWades.add(activeWadePlan.edge());
            var plan = activeWadePlan;
            cachedWade = null;
            var last = entity.motor().last();
            if (last instanceof Outcome.Done) {
                if (plan != null) {
                    wadedWater.addAll(crossedWater(level(), plan.shallowSteps()));
                    wadedTo = entity.blockPosition().immutable();
                }
                boolean leftAnchor = anchor == null || EgressPolicy.leftWadeAnchor(
                        entity.blockPosition().getX(), entity.blockPosition().getZ(), anchor.getX(), anchor.getZ());
                if (leftAnchor) {
                    callsAtAnchor = 0;
                    lastProgressAt = level().getGameTime();
                    entity.forage().forgetFruitless();
                    probeFoundBlocked = false;
                }
                GameplayLog.event(entity, "egress", "waded across from={} to={} steps={} leftAnchor={} wetness={} nutrition={} ticks={}",
                        plan == null ? null : plan.startBank(), entity.blockPosition(),
                        plan == null ? 0 : plan.shallowSteps().size(), leftAnchor,
                        Math.round(entity.life().wetness()), Math.round(entity.life().nutrition()), workTicks);
            } else {
                GameplayLog.event(entity, "egress", "wade aborted edge={} far={} result={} wetness={}",
                        plan == null ? null : plan.edge(), plan == null ? null : plan.farBank(),
                        last, Math.round(entity.life().wetness()));
            }
            nextProbeAt = level().getGameTime() + 40;
            finished = true;
            return Step.DONE;
        }
        if (activeKind == EgressPolicy.StepKind.EXIT) {
            if (finished || !baseCanRun() || exitCell == null) return Step.DONE;
            if (exitIsStep) {
                if (EgressPolicy.stepReached(entity.onGround(), entity.getX(), entity.getY(), entity.getZ(),
                        exitCell.getX(), exitCell.getY(), exitCell.getZ())) {
                    if (anchor != null && exitCell.getY() > anchor.getY()) {
                        anchor = new BlockPos(anchor.getX(), exitCell.getY(), anchor.getZ());
                        fruitlessDigs = 0;
                        impossibleAims.clear();
                    }
                    lastProgressAt = level().getGameTime();
                    cachedExit = null;
                    cachedExitIsStep = false;
                    exitFrom = null;
                    // Still on the way: weigh the next cell now, so nothing else leads it back down between two steps.
                    nextProbeAt = level().getGameTime();
                    refreshProbe();
                    // The climb that arrives on open ground is where the food search starts over.
                    if (!probeFoundBlocked) entity.forage().forgetFruitless();
                    GameplayLog.event(entity, "egress", "stepped up cell={} aim={} nutrition={} ticks={}",
                            exitCell, persistentAim, Math.round(entity.life().nutrition()), workTicks);
                    finished = true;
                    return Step.DONE;
                }
            } else if (!underSolidRoof(level(), entity.blockPosition())) {
                callsAtAnchor = 0;
                lastProgressAt = level().getGameTime();
                entity.forage().forgetFruitless();
                cachedExit = null;
                persistentAim = null;
                exitFrom = null;
                probeFoundBlocked = false;
                GameplayLog.event(entity, "egress", "exited aim={} nutrition={} ticks={}",
                        exitCell, Math.round(entity.life().nutrition()), workTicks);
                finished = true;
                return Step.DONE;
            }
            workTicks++;
            if (exitIsStep && entity.getNavigation().isDone() && workTicks < EXIT_TIMEOUT_TICKS) {
                double dx = entity.getX() - (exitCell.getX() + 0.5), dz = entity.getZ() - (exitCell.getZ() + 0.5);
                double distSq = dx * dx + dz * dz;
                if (distSq + 0.01 < bestExitDistSq) {
                    bestExitDistSq = distSq;
                    exitStallTicks = 0;
                } else {
                    exitStallTicks++;
                }
                if (exitStallTicks < 40) {
                    entity.getMoveControl().setWantedPosition(exitCell.getX() + 0.5, exitCell.getY(), exitCell.getZ() + 0.5, 1.05);
                    return Step.RUNNING;
                }
            }
            if (workTicks >= EXIT_TIMEOUT_TICKS || entity.getNavigation().isDone()
                    || !exitIsStep && entity.distanceToSqr(Vec3.atBottomCenterOf(exitCell)) <= 4.0) {
                if (exitFrom != null) triedSteps.add(new StepAttempt(exitFrom, exitCell));
                if (!exitIsStep && exitFrom != null && entity.blockPosition().distSqr(exitFrom) <= 1) {
                    impossibleAims.add(exitCell);
                    impossibleAimsAt = entity.blockPosition();
                }
                cachedExit = null;
                cachedExitIsStep = false;
                exitFrom = null;
                // Carry egress straight into its next step instead of clearing probeFoundBlocked and yielding to graze for 20 ticks.
                nextProbeAt = level().getGameTime();
                refreshProbe();
                finished = true;
                return Step.DONE;
            }
            return Step.RUNNING;
        }
        if (finished || !stillValid()) return Step.DONE;
        if (activeKind == EgressPolicy.StepKind.CALL) {
            if (workTicks == 0) {
                long now = level().getGameTime();
                nextCallAt = now + EgressPolicy.callCooldown(entity.life().nutrition());
                lastCallAt = now;
                lastProgressAt = now;
                callsAtAnchor++;
                seenKinAtLastCall.clear();
                double range = Cue.HELP_CALL.loudness;
                for (var y : level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(range, 6, range),
                        other -> other != entity && other.isAlive() && entity.life().canRecognize(other))) {
                    seenKinAtLastCall.add(y.getUUID());
                }
                emitHelpCall();
                if (aimCell != null) SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), Vec3.atCenterOf(aimCell)));
                GameplayLog.event(entity, "egress", "called aim={} nutrition={} stuckTicks={} calls={}",
                        aimCell, Math.round(entity.life().nutrition()), stuckTicks, callsAtAnchor);
            }
            if (++workTicks >= CALL_WAIT_TICKS) {
                finished = true;
                return Step.DONE;
            }
            return Step.RUNNING;
        }
        var cell = digCell;
        var level = level();
        var state = level.getBlockState(cell);
        SurfaceApproach.halt(entity);
        SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), Vec3.atCenterOf(cell)));
        workTicks++;
        var clip = ClipMarkers.of(Behaviors.SHELTER_DIG);
        if (workTicks % Math.max(1, clip.length()) == clip.ticks("scrape", 0)) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                    cell.getX() + 0.5, cell.getY() + 0.3, cell.getZ() + 0.5, 6, 0.25, 0.15, 0.25, 0.02);
            level.playSound(null, cell, state.getSoundType().getHitSound(), SoundSource.BLOCKS, 0.6f, 0.8f);
        }
        if (workTicks < Burrowing.digTicks(state)) return Step.RUNNING;
        level.destroyBlock(cell, false, entity);
        opened.add(cell);
        if (anchor != null && entity.blockPosition().getY() <= anchor.getY()) fruitlessDigs++;
        else fruitlessDigs = 0;
        entity.life().forgetReach();
        // Digging neither spends nor resets the call count at this anchor; calls track help requests independently.
        entity.life().spendEnergy(1.2f);
        entity.life().spendNutrition(0.35f);
        lastProgressAt = level.getGameTime();
        entity.forage().forgetFruitless();
        cachedDig = null;
        probeFoundBlocked = false;
        nextProbeAt = level.getGameTime() + 20;
        GameplayLog.event(entity, "egress", "dug cell={} aim={} nutrition={} stuckTicks={}",
                cell, aimCell, Math.round(entity.life().nutrition()), stuckTicks);
        finished = true;
        return Step.DONE;
    }

    @Override public void end(String reason) {
        if (activeHop != null && entity.motor().current() == activeHop) entity.motor().cancel(this, reason);
        if (activeWade != null && entity.motor().current() == activeWade) entity.motor().cancel(this, reason);
        if (activeLift != null && entity.motor().current() == activeLift) entity.motor().cancel(this, reason);
        if (overAction != null && entity.motor().current() == overAction) entity.motor().cancel(this, reason);
        overAction = null;
        activeOver = null;
        // Whoever she took up is set down by the family carry, wherever she now stands.
        for (var young : takenUp) if (young.getVehicle() == entity) entity.family().carry().finish(young, "egress_" + reason);
        takenUp.clear();
        activeLift = null;
        lifting = null;
        if (activeKind == EgressPolicy.StepKind.EXIT && !"done".equals(reason)) {
            if (exitFrom != null && exitCell != null) triedSteps.add(new StepAttempt(exitFrom, exitCell));
            cachedExit = null;
            cachedExitIsStep = false;
            probeFoundBlocked = false;
        }
        activeHop = null;
        activeWade = null;
        activeKind = EgressPolicy.StepKind.NONE;
        digCell = null;
        exitCell = null;
        exitFrom = null;
        exitIsStep = false;
        bestExitDistSq = Double.POSITIVE_INFINITY;
        exitStallTicks = 0;
        jumpCell = null;
        activeWadePlan = null;
        wadeWalkingToBank = false;
        aimCell = null;
        workTicks = 0;
        finished = false;
    }
}
