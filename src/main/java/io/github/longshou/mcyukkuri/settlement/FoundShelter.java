package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.body.WoundPlacement;
import io.github.longshou.mcyukkuri.body.WoundSurface;
import io.github.longshou.mcyukkuri.body.PaperCeiling;
import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.headwear.HeadTop;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.human.NewspaperStackBlock;
import io.github.longshou.mcyukkuri.human.WoodenBenchBlock;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.life.BlockPull;
import io.github.longshou.mcyukkuri.life.PaperSheets;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MotionPose;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Pick;
import io.github.longshou.mcyukkuri.motor.action.PlaceMouthItem;
import io.github.longshou.mcyukkuri.pose.PaperTent;
import io.github.longshou.mcyukkuri.pose.LipGrip;
import io.github.longshou.mcyukkuri.rare.RareForms;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.CoverSearch;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.life.Sighting;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import io.github.longshou.mcyukkuri.world.SearchBudget;
import io.github.longshou.mcyukkuri.world.SearchBudget.Purpose;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.family.Beckoning;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.BehaviorContinuity;
import io.github.longshou.mcyukkuri.social.Kindness.ShelterReply;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * Temporary cover competes in the life plan. Only the shelter core records occupants.
 *
 * <p>MAP (sections in file order; list them with {@code grep -n '// ==== '}):
 * <pre>
 * state                - constants, Phase/Step and the shelter fields, the motor owner
 * shelter queries      - leads, readyToSleep, inside/opening, canTakeFoundShelter, paper checks, fits
 * planning             - planInside, findUsableShelter, carton acceptance and sight, approach, better cover, invitations
 * street roofs         - plan, seekingStreetRoof, plain gaps, street cover claims, roof kind
 * street gaps and paper - planStreet, gap endpoints, paper needs/discovery, stacks, plain gaps, baby preference
 * cold babies          - eligible baby, cold baby in the gap, flank stand, laying beside
 * paper fetch          - loose paper, fetch advance/begin, enter gap, place paper, abort
 * tick                 - the step machine, sniff, beckon, inspect
 * rest and bench       - rest point, turns, bench stand/hop, settle, street checks, leaving after sleep
 * leave and activity   - leave/yield/removed/stop, activity, opening, carton lane, walk, contest
 * paper actions        - PaperSite, CoverPaperAction, debitPaper, DrapeChildAction
 * lay beside baby      - LayBesideBabyAction
 * </pre>
 */
public final class FoundShelter implements MotorOwner {
    // ==== state ====
    private static final int RADIUS = 8, CONTEST_REST = 1200, BLOCKED_REST = 2400, WALK_BASE = 320;
    private static final int UPGRADE_SCAN_TICKS = 40;
    private static final float LEAVE_HUNGRY = 25, SEEK_HUNGRY = 30, EXHAUSTED_PAPER_SLEEP_ENERGY = 15;
    private static final double SNIFF_REACH = .4;
    // The mouth and brim can meet inside a much smaller interval than an ordinary walking step.
    private static final double PAPER_CONTACT_STEP = SurfaceApproach.ARRIVAL / 10;
    private static final String BROUGHT_PAPER = "mcyukkuri_brought_paper";
    public static final String DOMAIN = "found_shelter";
    private enum Phase { REPLY, DECLINED, APPROACH, SNIFF, BECKON, WAIT, PULL_PAPER, ENTER, PLACE_PAPER, DRAPE_CHILD, REST, SLEEP, EXIT, STEP_DOWN }
    public enum Step { ACTIVE, RESTING, ENDED }

    private final YukkuriEntity body;
    private final LinkedHashMap<BlockPos, Long> refused = new LinkedHashMap<>();
    private ShelterBlockEntity shelter;
    private UUID inviter;
    private BlockPos gap;
    public enum StreetSpot { BENCH, BARREL, AWNING }
    private StreetSpot streetSpot;
    private Vec3 benchLaunch;
    private Hop benchHop;
    private boolean benchStepBlocked;
    private long streetAfter;
    private record StackFace(BlockPos block, Direction side) {}
    private final Set<StackFace> triedPaperFaces = new HashSet<>();
    private final Set<UUID> triedGroundPaper = new HashSet<>();
    private final Set<UUID> triedChildDrape = new HashSet<>();
    private long nextPaperScan;
    private BlockPull.Stand paperStand;
    private ItemEntity loosePaper;
    private PlaceMouthItem placeAction;
    private CoverPaperAction coverAction;
    private Action pullAction;
    private UUID drapeChild;
    private boolean drapeLayFallback;
    private Action drapeAction;
    private boolean decidedSelfFirst;
    private int babyWaitTicks;
    private final Beckoning beckon;
    private final GoTo.Travel travel = new GoTo.Travel();
    private Vec3 aim;
    private Phase phase;
    private long nextScan, deadline, began;
    /** Ticks the present walk may take from {@link #began}: a base plus what its distance needs, so a far roof is not given up on the way. */
    private int walkBudget = WALK_BASE;
    private int failures;
    private boolean failed;
    private UUID yieldingRival;
    private long warnUntil;

    public FoundShelter(YukkuriEntity body) { this.body = body; beckon = new Beckoning(body); }
    private ServerLevel level() { return (ServerLevel)body.level(); }
    private long now() { return level().getGameTime(); }
    @Override public boolean active() { return shelter != null || gap != null || phase == Phase.REPLY || phase == Phase.DECLINED; }
    @Override public String ownerId() { return Behaviors.SEEK_WARMTH; }
    public boolean targeting(BlockPos at) { return shelter != null && shelter.getBlockPos().equals(at); }
    public boolean sleeping() { return phase == Phase.SLEEP; }
    // ==== DriveGoal executor ====
    public boolean eligible() {
        var life = body.life();
        if (body.level().isClientSide || !life.eligibleBase()) return false;
        return active() || !life.isSleeping();
    }
    public boolean stillValid() { return active(); }
    public Commitment commitment() { return phase == Phase.SLEEP ? Commitment.HARD : Commitment.SOFT; }
    public boolean interruptible() {
        return phase != Phase.SLEEP || BehaviorContinuity.emergency(body) || body.family().carry().setDownDue();
    }
    private record ResumeFacts(Phase phase, BlockPos target) {}
    private record CoverFacts(BlockPos at, BlockPos site, Object paper, int nutritionBand, boolean streetRoof, boolean urgent) {}
    private static Object paperKey(Paper paper) {
        return paper == null ? null : paper.item() != null ? paper.item().getUUID() : new StackFace(paper.stack().block(), paper.stack().side());
    }
    public List<Desire> offers() {
        if (!eligible()) return List.of();
        if (active()) {
            var held = body.drive().held();
            boolean mine = held != null && DOMAIN.equals(held.key().domain());
            return List.of(Desire.offer(DOMAIN, mine ? held.key().intentId() : "resume", mine ? held.key().target() : target(), 100, 0,
                    Tier.ORDINARY, () -> new ResumeFacts(phase, target()), () -> "found_shelter phase=" + phase));
        }
        var life = body.life();
        if (life.planWaitTicks() == 0 && body.family().hearsColdCry()) return List.of();
        if (!body.isPassenger() && now() >= nextScan && !body.isOnFire() && !body.operations().active()) {
            var inside = standsIn();
            if (inside != null)
                return List.of(Desire.offer(DOMAIN, "inside", inside.getBlockPos(), 90, 0, Tier.ORDINARY,
                        () -> List.of(body.blockPosition(), ParentCarry.awaitsCarrier(body), inside.getBlockPos()),
                        () -> "inside_shelter"));
        }
        var invitation = body.kindness().liveShelterOffer();
        if (invitation != null && life.freeToAnswerShelter())
            return List.of(Desire.offer(DOMAIN, "reply", invitation.carton().getBlockPos(), 88, 0, Tier.ORDINARY,
                    () -> List.of(body.blockPosition(), invitation), () -> "invited"));
        if (life.planWaitTicks() == 0 && !life.isPenned() && !body.family().followsShelterLead()
                && !ParentCarry.awaitsCarrier(body) && wantsNow()) {
            var spot = seen.get(now());
            var site = spot.carton() != null ? spot.carton().getBlockPos() : spot.street() != null ? spot.street().pos() : spot.gap();
            var paperKey = paperKey(spot.paper());
            return List.of(Desire.offer(DOMAIN, "cover", site, seekingStreetRoof() ? 66 : 36, 0, Tier.ORDINARY,
                    () -> new CoverFacts(body.blockPosition(), site, paperKey, Math.round(life.nutrition() / 5), seekingStreetRoof(), life.hasUrgentNeed()),
                    () -> "cover"));
        }
        return List.of();
    }
    public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        failed = false;
        return switch (offer.desire().intentId()) {
            case "resume" -> active();
            case "inside" -> {
                var inside = standsIn();
                yield inside != null && !body.isPassenger() && planInside(inside, !ParentCarry.awaitsCarrier(body));
            }
            case "reply" -> {
                var invitation = body.kindness().liveShelterOffer();
                if (invitation == null || !body.life().freeToAnswerShelter()) yield false;
                phase = Phase.REPLY;
                began = now();
                yield true;
            }
            case "cover" -> plan();
            default -> active();
        };
    }
    public ExecutorGate.Step advance() {
        var step = tick();
        if (step == Step.ENDED) {
            boolean wasFailed = failed;
            failed = false;
            return wasFailed ? ExecutorGate.Step.FAILED : ExecutorGate.Step.DONE;
        }
        return ExecutorGate.Step.RUNNING;
    }
    // ==== shelter queries ====
    public boolean leads(YukkuriEntity child) {
        return shelter != null && (phase == Phase.APPROACH || phase == Phase.SNIFF || phase == Phase.BECKON)
                && !shelter.contains(child.blockPosition()) && body.family().caresFor(child) && body.life().canRecognize(child);
    }
    public boolean exiting() { return phase == Phase.EXIT || phase == Phase.STEP_DOWN; }
    public boolean carryingPaper() { return shelter == null && streetSpot == null && gap != null; }
    public boolean resting() { return phase == Phase.REST || phase == Phase.SLEEP; }
    public boolean restingInPlainGap() { return shelter == null && streetSpot == null && gap != null && resting(); }
    public boolean approachingPlainGap() { return shelter == null && streetSpot == null && phase == Phase.ENTER && !holdingPaper(); }
    public boolean restingInPlainGapAt(BlockPos pos) { return restingInPlainGap() && gap.equals(pos); }
    public boolean readyToSleep() {
        if (phase != Phase.REST || now() < deadline || !facingOut() || coverAction != null) return false;
        if (!body.life().temperature().unsafeSleep()) return true;
        if (restingInPlainGapAt(body.blockPosition()) && body.life().hasPaperCover()
                && !body.life().temperature().hot() && body.life().energy() <= EXHAUSTED_PAPER_SLEEP_ENERGY) {
            GameplayLog.event(body, "habitat", "cold paper exhausted sleep at={} energy={} coldExposure={}",
                    gap, body.life().energy(), body.life().temperature().coldExposure());
            return true;
        }
        return false;
    }
    /** Lying in a box it faces out of the opening, the way a stray peeks out; the shelter's room is measured for that pose too. */
    private float outward() { return shelter.facing().toYRot(); }
    private boolean facingOut() { return shelter == null || Math.abs(Mth.wrapDegrees(body.bodyYaw() - outward())) < 2; }
    public boolean restingAtBench() { return streetSpot == StreetSpot.BENCH && resting(); }
    public boolean ownsStreetCover(BlockPos pos) { return streetSpot != null && resting() && pos.equals(gap); }
    public ShelterBlockEntity inside() {
        if (!(body.level() instanceof ServerLevel)) return null;
        var core = standsIn();
        return core != null && core.owns(body.getUUID()) ? core : null;
    }
    /** The found shelter round this body. A carton's cells reach past its walls: a body pressed against the outside is not in it. */
    private ShelterBlockEntity standsIn() {
        var home = ShelterBlock.foundInterior(level(), body.blockPosition());
        return home != null && home.interior().contains(body.position()) ? home : null;
    }

    public static ShelterBlockEntity atOpening(YukkuriEntity y) {
        if (!(y.level() instanceof ServerLevel level)) return null;
        var at = y.blockPosition();
        return LoadedShelters.within(level, at.offset(-2, 0, -2), at.offset(2, 0, 2)).stream()
                .filter(home -> home.kind().found() && home.owns(y.getUUID()) && at.equals(home.entrance()))
                .findFirst().orElse(null);
    }

    /** A temporary refuge must never compete with a valid bed or with another domain's custody. */
    public static boolean canTakeFoundShelter(YukkuriEntity y) {
        var identity = y.status().identity();
        if (!y.isAlive() || !identity.free()
                || y.profile().houseBody() || y.profile().dangerToYukkuri() || y.isPassenger() || y.isInWaterOrBubble()
                || y.settlement().underway() || SettlementEvents.shelterBarred(y)) return false;
        if (y.habitat().roaming()) return !y.profile().aquatic() && (y.level().isRaining() || y.level().isNight());
        if (identity == Identity.WILD_SETTLEMENT || y.settlement().settlementMember()) return false;
        var home = y.habitat().shelter();
        if (home != null) {
            if (home.kind().found()) return true;
            if (home.usable(y)) return false;
        }
        return y.life().homeStand() == null;
    }

    public static boolean streetUser(YukkuriEntity y) {
        return y.status().identity() == Identity.STRAY && y.isAlive() && (y.family().adult() || y.family().subadult())
                && !y.isPassenger() && !y.isVehicle() && !y.isLeashed() && !y.isInWaterOrBubble()
                && !y.profile().aquatic() && !y.profile().dangerToYukkuri() && !y.profile().houseBody()
                && !y.settlement().settlementMember() && !y.settlement().society().slave()
                && !y.operations().active() && !y.body().sick() && y.body().mold() == 0
                && y.body().wounds().isEmpty() && !y.body().footBurned() && !y.body().dying()
                && y.family().brood() == null && !y.family().birthDuty();
    }

    private static boolean canPullPaperBody(YukkuriEntity y) {
        return y.level() instanceof ServerLevel level
                && y.profile().landSettler() && y.family().stage() != FamilyLife.Stage.BABY
                && !y.isPassenger() && !y.isInWaterOrBubble() && !y.isOnFire()
                && !y.operations().active() && !y.body().dying()
                && EventHooks.canEntityGrief(level, y);
    }

    private static boolean canPullPaper(YukkuriEntity y) {
        return canPullPaperBody(y)
                && y.component(YukkuriComponents.MOUTH).freeForExternalWork()
                && y.independence().carrying().isEmpty();
    }

    /** Winged, tailed, shelled, aquatic, house, kotatsu-table and swaddled/carrying forms skip the rear-arched paper tent. */
    public static boolean canWearPaperCover(YukkuriEntity y) {
        return y.profile().landSettler()
                && y.getVariant() != YukkuriVariant.CHEN
                && y.subspecies().kind() != SubspeciesLife.Kind.SHELL_MARISA
                && !RareForms.kotatsu(y)
                && !y.isVehicle() && !y.isPassenger()
                && !y.pet().care().swaddled() && !y.leafSwaddle().worn();
    }

    public static boolean canWearPaperCoverNow(YukkuriEntity y) {
        if (!(y.level() instanceof ServerLevel level) || !canWearPaperCover(y)) return false;
        BlockPos pos = y.blockPosition();
        return y.life().wetness() < 50 && !level.isRainingAt(pos) && y.life().paperCoverFits();
    }

    private boolean canWearPaperCoverNow() {
        return canWearPaperCover(body)
                && body.life().wetness() < 50
                && !level().isRainingAt(body.blockPosition())
                && !level().isRainingAt(gap) && paperCoverFits();
    }

    public boolean paperCoverFits() {
        Vec3 feet = gap != null && gap.equals(body.blockPosition()) ? body.position()
                : gap != null ? Vec3.atBottomCenterOf(gap) : body.position();
        return PaperTent.fitsBelow(body.getBbHeight(), HeadTop.height(body), PaperCeiling.height(body, feet));
    }

    /** The body with what it wears (and anything riding it) clears the shelter's real interior from its lying spot, at any heading. */
    static boolean fits(YukkuriEntity y) {
        double height = HeadTop.height(y);
        for (var rider : y.getPassengers()) height = Math.max(height, rider.getBoundingBox().maxY - y.getY());
        double reach = HeadTop.reach(y) + SurfaceApproach.ARRIVAL;
        return height < ShelterBlock.Kind.CARDBOARD.innerHeight && reach < ShelterBlock.Kind.CARDBOARD.innerReach;
    }

    private boolean wantsCover() {
        if (body.habitat().roaming()) return level().isRaining() || level().isNight();
        return body.life().drowsy() || body.life().temperature().cold() || body.life().wetness() >= 25;
    }

    // ==== planning ====
    /** An occupant goes to a rest spot or uses the opening, including when it has no saved claim. */
    public boolean planInside(ShelterBlockEntity home, boolean freeToRest) {
        if (now() < nextScan || body.isOnFire() || body.operations().active()) return false;
        nextScan = now() + 80;
        // The rest it joins ends below LEAVE_HUNGRY (tick), so an occupant is not sent out at a hunger it may rest at.
        if (freeToRest && wantsCover() && body.life().nutrition() >= LEAVE_HUNGRY && canTakeFoundShelter(body)
                && !refusing(home.getBlockPos()) && home.foundUsable(body)
                && home.residentIds().stream().allMatch(id -> home.related(body.getUUID(), id))) {
            shelter = home;
            aim = restPoint(home.foundBed(body), null);
            if (aim != null) {
                travel.stop();
                phase = Phase.ENTER;
                startWalk();
                failures = 0;
                GameplayLog.event(body, "habitat", "found shift to spot shelter={} spot={}", home.getBlockPos(), GameplayLog.at(aim));
                return true;
            }
            shelter = null;
        }
        shelter = home;
        // The exit phase tries the guarded opening step before falling back to the route planner.
        leave("no_rest_claim");
        return true;
    }

    private ShelterBlockEntity findUsableShelter(BlockPos here, boolean upgrading) {
        if (body.habitat().roaming()) return null;
        var nearby = LoadedShelters.within(level(), here.offset(-RADIUS, -2, -RADIUS), here.offset(RADIUS, 2, RADIUS));
        return nearby.stream().filter(s -> s.kind().found() && s.foundUsable(body)
                        && !refusing(s.getBlockPos()))
                .sorted(Comparator.comparingDouble(s -> body.distanceToSqr(Vec3.atBottomCenterOf(s.entrance()))))
                .filter(s -> acceptsCarton(s, upgrading)).findFirst().orElse(null);
    }

    private boolean acceptsCarton(ShelterBlockEntity carton, boolean upgrading) {
        var core = carton.getBlockPos();
        boolean ordinarySearch = !upgrading && TravelRange.babyDestination(body, core);
        var residents = carton.residentIds();
        if (!residents.isEmpty()) return ordinarySearch
                && (canContest(body) || residents.stream().allMatch(id -> carton.related(body.getUUID(), id)));
        if (!ordinarySearch && (!TravelRange.babyDestination(body, core, RADIUS) || !seesCarton(core))) return false;

        var opening = Vec3.atBottomCenterOf(carton.entrance());
        double wariness = warinessAt(opening);
        if (ordinarySearch && wariness == 0) return true;
        var life = body.life();
        double need = ShelterPreference.need(life.energy(), life.isSleeping(), life.temperature().coldDeficit(), life.wetness());
        boolean underCover = upgrading && life.covered(body.blockPosition());
        double route = ordinarySearch ? body.position().distanceTo(opening) : SurfaceApproach.routeLength(body, opening, null);
        return ShelterPreference.worthMoving(need, life.energy(), underCover, route, wariness);
    }

    private boolean seesCarton(BlockPos core) {
        for (var pos : BlockPos.betweenClosed(body.blockPosition(), core)) if (!level().hasChunkAt(pos)) return false;
        var hit = level().clip(new ClipContext(body.getEyePosition(), Vec3.atCenterOf(core),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, body));
        if (hit.getType() == HitResult.Type.MISS) return true;
        var state = level().getBlockState(hit.getBlockPos());
        return state.getBlock() instanceof ShelterBlock && ShelterBlock.root(hit.getBlockPos(), state).equals(core);
    }

    private double warinessAt(Vec3 opening) {
        double wary = 0;
        // The same three-block vicinity as a person standing beside a paper stack.
        for (var person : level().getEntitiesOfClass(LivingEntity.class, AABB.ofSize(opening, 6, 6, 6), p ->
                (p instanceof HumanNpc || p instanceof Player || p instanceof Villager) && p.isAlive() && !p.isSpectator())) {
            double distance = person.position().distanceTo(opening);
            if (distance >= 3 || !body.hasLineOfSight(person)) continue;
            double presence = 1 - ramp(distance, 1, 3);
            var relation = body.life().personality().relation(person.getUUID());
            wary = Math.max(wary, presence * SocialDisposition.humanWariness(body, person, relation));
        }
        return wary;
    }

    private void approachCarton(ShelterBlockEntity carton) {
        travel.stop();
        shelter = carton;
        aim = Vec3.atBottomCenterOf(carton.entrance());
        phase = Phase.APPROACH;
        startWalk();
        GameplayLog.event(body, "habitat", "found approach shelter={} kind={}", carton.getBlockPos(), carton.kind());
    }

    /** An awake search or a light rest on the ground can give way to a better refuge in view. */
    public boolean tryBetterCover() {
        // Keep a chosen carton through approach and rest, including one chosen in reply to an invitation.
        if (shelter != null || now() < nextScan || !body.onGround() || !canTakeFoundShelter(body) || body.isOnFire()
                || body.isPanicking() || body.isCommandPlaying()
                || body.operations().active() || body.life().nutrition() < SEEK_HUNGRY
                || body.family().stemFoodUrgent() || body.family().followsShelterLead() || ParentCarry.awaitsCarrier(body)
                || familyDutyPreempts(false)
                || !wantsCover() && !body.life().isSleeping()) return false;
        if (active() && (!resting() && phase != Phase.ENTER
                || streetSpot != null && streetSpot != StreetSpot.AWNING || holdingPaper()
                || body.life().hasPaperCover())) return false;
        nextScan = now() + UPGRADE_SCAN_TICKS;
        // A fatigue nap can interrupt the cover goal while the carton still owns its occupant.
        if (inside() != null || active() && paperAt(gap)) return false;
        var carton = findUsableShelter(body.blockPosition(), true);
        if (carton == null) return false;
        GameplayLog.event(body, "habitat", "found upgrading from={} shelter={}", target(), carton.getBlockPos());
        if (phase == Phase.SLEEP) body.life().endCoverSleepLogged("better_shelter");
        stop();
        approachCarton(carton);
        return true;
    }

    public static boolean invitationTraveler(YukkuriEntity animal) {
        return streetUser(animal) && animal.childhood().canLiveIndependently() && !animal.family().hasDependentYoung()
                && !animal.family().carryingOrLifting() && !animal.status().reactions().threat().responding();
    }

    public static ShelterBlockEntity visibleVacantCarton(YukkuriEntity local, YukkuriEntity guest,
                                                        Predicate<ShelterBlockEntity> fresh) {
        var level = (ServerLevel) local.level();
        var here = local.blockPosition();
        return LoadedShelters.within(level, here.offset(-RADIUS, -2, -RADIUS), here.offset(RADIUS, 2, RADIUS)).stream()
                .filter(home -> home.kind().found() && fresh.test(home) && visibleVacancy(local, guest, home))
                .filter(home -> {
                    if (fits(guest)) return true;
                    GameplayLog.event(guest, "habitat", "carton too small for offer shelter={} local={}", home.getBlockPos(), local.getUUID());
                    return false;
                })
                .min(Comparator.comparingDouble(home -> local.distanceToSqr(invitationOpening(home)))).orElse(null);
    }

    public static boolean visibleInvitation(YukkuriEntity local, YukkuriEntity guest, ShelterBlockEntity home) {
        return visibleVacancy(local, guest, home) && fits(guest);
    }

    private static boolean visibleVacancy(YukkuriEntity local, YukkuriEntity guest, ShelterBlockEntity home) {
        var level = (ServerLevel) local.level();
        return !home.isRemoved() && level.hasChunkAt(home.getBlockPos()) && home.foundHabitable(guest)
                && home.vacantForInvitation(guest) && level.clip(new ClipContext(local.getEyePosition(), invitationOpening(home),
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, local)).getType() == HitResult.Type.MISS;
    }

    public static Vec3 invitationOpening(ShelterBlockEntity home) {
        return insideOpening(home).add(0, ShelterBlock.Kind.CARDBOARD.innerHeight / 2, 0);
    }

    public boolean planInvited(ShelterBlockEntity home, UUID local) {
        var opening = Vec3.atBottomCenterOf(home.entrance());
        String refusal = !canTakeFoundShelter(body) || body.habitat().roaming() ? "ineligible"
                : refusing(home.getBlockPos()) || !invitationAvailable(home) ? "unavailable"
                : !SurfaceApproach.canApproach(body, opening) ? "opening_blocked"
                : restPoint(home, home.foundBed(body), null) == null ? "no_rest_space" : null;
        if (refusal != null) {
            GameplayLog.event(body, "habitat", "invited cover refused shelter={} local={} reason={}", home.getBlockPos(), local, refusal);
            return false;
        }
        inviter = local;
        approachCarton(home);
        GameplayLog.event(body, "habitat", "invited cover approach shelter={} local={}", target(), inviter);
        return true;
    }

    private boolean invitationAvailable(ShelterBlockEntity home) {
        return !home.isRemoved() && level().hasChunkAt(home.getBlockPos())
                && home.foundUsable(body) && home.vacantForInvitation(body);
    }

    // ==== street roofs ====
    /** It wants a roof or a gap to rest in and could look for one now. Reads only. */
    private boolean looking() {
        return canTakeFoundShelter(body) && body.life().nutrition() >= SEEK_HUNGRY
                && !body.isOnFire() && !body.operations().active() && (wantsCover() || seekingStreetRoof());
    }

    /** What a look found: a carton to go to, a street spot, or a wind gap (one of them). */
    private record Spot(ShelterBlockEntity carton, Street street, BlockPos gap, Paper paper) {}
    private record Street(BlockPos pos, StreetSpot kind, Vec3 stand, Vec3 launch) {}
    private final Sighting<Spot> seen = new Sighting<>();

    /** The passive clock's look (YukkuriLife.tick): remember a roof or gap it can walk to, so the errand is only offered once one is known. */
    public void look() {
        if (phase == null && shelter == null && gap == null && now() >= nextScan && looking()
                && standsIn() == null) {
            seen.look(now(), 80, 100, this::survey);
        }
    }

    private Spot survey() {
        var here = body.blockPosition();
        var found = findUsableShelter(here, false);
        if (found != null) return new Spot(found, null, null, null);
        if (now() >= streetAfter && streetUser(body)) {
            var street = findStreet(here);
            if (street != null) return new Spot(null, street, null, null);
        }
        var cell = findGap(here);
        if (cell == null) return null;
        // The paper is looked for here, with the gap (a gap with paper in it needs none): read-only, no search budget spent.
        return new Spot(null, null, cell, paperAt(cell) ? null : scanPaper(here, cell));
    }

    private boolean paperLive(Paper paper) {
        if (!canPullPaper(body) || body.life().holdingPaperCover()) return false;
        if (paper.item() != null) return loosePaperAvailable(paper.item());
        var stack = paper.stack();
        return stack != null && !refusing(stack.block()) && canPullFromStack(body, stack.block())
                && !triedPaperFaces.contains(new StackFace(stack.block(), stack.side()));
    }

    private boolean live(Spot spot) {
        if (spot.carton() != null) return !spot.carton().isRemoved() && spot.carton().foundUsable(body) && !refusing(spot.carton().getBlockPos());
        if (spot.street() != null) return streetUser(body) && kindAt(spot.street().pos()) == spot.street().kind() && !streetOccupied(body, spot.street().pos());
        return !refusing(spot.gap()) && gapAt(spot.gap()) && (spot.paper() == null || paperLive(spot.paper()));
    }

    /** A roof or gap it saw is still there and it still wants one. Reads only. */
    public boolean wantsNow() {
        var spot = seen.get(now());
        return spot != null && live(spot) && looking();
    }

    public boolean plan() {
        if (!wantsNow()) return false;
        var spot = seen.take(now());
        nextScan = now() + 80;
        var here = body.blockPosition();
        if (spot.carton() != null) {
            approachCarton(spot.carton());
            return true;
        }
        if (spot.street() != null) {
            beginStreet(spot.street());
            return true;
        }
        gap = spot.gap();
        triedPaperFaces.clear();
        triedGroundPaper.clear();
        triedChildDrape.clear();
        nextPaperScan = 0;
        paperStand = null;
        loosePaper = null;
        pullAction = null;
        placeAction = null;
        coverAction = null;
        drapeChild = null;
        drapeLayFallback = false;
        drapeAction = null;
        decidedSelfFirst = false;
        babyWaitTicks = 0;
        if (spot.paper() != null && paperLive(spot.paper()) && SearchBudget.take(level(), body, Purpose.BEDDING)) {
            beginPaperFetch(spot.paper(), false);
            return true;
        }
        enterGap();
        GameplayLog.event(body, "habitat", "wind cover approach at={}", gap);
        return true;
    }

    public boolean seekingStreetRoof() {
        return now() >= streetAfter && streetUser(body) && level().isRainingAt(body.blockPosition());
    }

    private List<BlockPos> ownChildPlainGaps() {
        if (!body.family().adult()) return List.of();
        return level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(TravelRange.NURSE_RADIUS),
                        c -> c != body && c.isAlive() && !c.family().adult() && body.family().caresFor(c)
                                && body.life().canRecognize(c) && plainGapAt(c.blockPosition()))
                .stream().map(YukkuriEntity::blockPosition).toList();
    }

    private BlockPos findGap(BlockPos here) {
        if (body.habitat().roaming()) return CoverSearch.findCover(body, null, 0, pos -> !refusing(pos));
        var options = new ArrayList<BlockPos>();
        int reach = TravelRange.search(body, RADIUS);
        for (var pos : BlockPos.betweenClosed(here.offset(-reach, -1, -reach), here.offset(reach, 1, reach)))
            if (!refusing(pos) && TravelRange.babyDestination(body, pos) && gapAt(pos) && roofKind(level(), pos) == null)
                options.add(pos.immutable());
        var childGaps = ownChildPlainGaps();
        return options.stream().sorted(Comparator
                        .<BlockPos>comparingInt(p -> childGaps.stream().anyMatch(cg -> samePlainGap(p, cg)) ? 0 : 1)
                        .thenComparingInt(p -> paperAt(p) ? 0 : 1)
                        .thenComparingDouble(here::distSqr)).limit(5)
                .filter(pos -> availableStand(Vec3.atBottomCenterOf(pos))
                        && SurfaceApproach.canApproach(body, Vec3.atBottomCenterOf(pos))).findFirst().orElse(null);
    }

    /** A roofed public stand has no saved residents: whoever rests there owns it. Ordinary cover stays open to every body. */
    public static boolean streetCoverFree(YukkuriEntity body, BlockPos pos) {
        if (roofKind((ServerLevel)body.level(), pos) == null) return true;
        return !streetOccupied(body, pos);
    }

    private static boolean streetOccupied(YukkuriEntity body, BlockPos pos) { return streetClaimed(body.level(), pos, body); }

    /** A yukkuri other than {@code except} stands on, or has claimed, this public rest cell. */
    public static boolean streetClaimed(Level level, BlockPos pos, YukkuriEntity except) {
        return !level.getEntitiesOfClass(YukkuriEntity.class, new AABB(pos).inflate(1),
                other -> other != except && other.isAlive()
                        && (other.blockPosition().equals(pos) || other.life().ownsStreetCover(pos))).isEmpty();
    }

    public static StreetSpot roofKind(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return null;
        var overhead = level.getBlockState(pos.above());
        if (overhead.getBlock() instanceof BarrelBlock && level.getBlockEntity(pos.above()) instanceof BarrelBlockEntity barrel
                && barrel.getPersistentData().getBoolean("StreetShelter"))
            return StreetSpot.BARREL;
        for (int height = 1; height <= 3; height++) {
            var roof = pos.above(height);
            if (!level.getBlockState(roof).is(BlockTags.WOOL)) continue;
            for (var side : Direction.Plane.HORIZONTAL) {
                var neighbor = roof.relative(side);
                if (level.hasChunkAt(neighbor) && level.getBlockState(neighbor).is(BlockTags.WOOL)) return StreetSpot.AWNING;
            }
        }
        return null;
    }

    private StreetSpot kindAt(BlockPos pos) {
        return benchFacing(pos) == null ? roofKind(level(), pos) : StreetSpot.BENCH;
    }

    private Direction benchFacing(BlockPos pos) { return WoodenBenchBlock.seatFront(level(), pos); }

    // ==== street gaps and paper ====
    private Street findStreet(BlockPos here) {
        var options = new ArrayList<BlockPos>();
        for (var pos : BlockPos.betweenClosed(here.offset(-RADIUS, -1, -RADIUS), here.offset(RADIUS, 1, RADIUS))) {
            if (!level().hasChunkAt(pos) || refusing(pos) || !body.life().dryStand(pos) && benchFacing(pos) == null
                    || kindAt(pos) == null) continue;
            options.add(pos.immutable());
        }
        boolean rain = level().isRaining();
        options.sort(Comparator.<BlockPos>comparingInt(p -> rain && kindAt(p) == StreetSpot.BENCH ? 1 : 0)
                .thenComparingDouble(here::distSqr));
        for (var pos : options.stream().limit(8).toList()) {
            var kind = kindAt(pos);
            if (kind == StreetSpot.BENCH ? !body.life().drowsy() || body.life().wetness() >= 25
                    || rain && !body.life().covered(pos.above()) : !rain && !body.life().temperature().cold()) continue;
            if (streetOccupied(body, pos)) continue;
            Vec3 stand = kind == StreetSpot.BENCH
                    ? SurfaceApproach.floor(body, Vec3.atBottomCenterOf(pos).add(0, .5, 0)) : Vec3.atBottomCenterOf(pos);
            Vec3 launch = null;
            if (kind == StreetSpot.BENCH) {
                if (stand == null || !availableStand(stand)) stand = benchSide(pos, null, true);
                else if (!SurfaceApproach.at(body, stand)) {
                    launch = benchSide(pos, stand, true);
                    if (launch == null) stand = benchSide(pos, null, true);
                }
                if (stand == null) continue;
            } else if (!availableStand(stand) || !SurfaceApproach.canApproach(body, stand)) continue;
            return new Street(pos, kind, stand, launch);
        }
        return null;
    }

    private void beginStreet(Street street) {
        travel.stop();
        gap = street.pos();
        streetSpot = street.kind();
        benchLaunch = street.launch();
        aim = street.stand();
        phase = Phase.ENTER;
        startWalk();
        GameplayLog.event(body, "habitat", "street approach spot={} at={}", streetSpot, gap.toShortString());
    }

    private boolean gapAt(BlockPos pos) {
        if (body.habitat().roaming()) return body.life().dryStand(pos) && body.life().covered(pos)
                && ShelterBlock.shelter(level(), pos) == null;
        if (!level().hasChunkAt(pos) || !level().hasChunkAt(pos.above()) || !body.life().dryStand(pos)
                || level().getBlockState(pos).getBlock() instanceof ShelterBlock
                || level().getBlockState(pos.above()).getCollisionShape(level(), pos.above()).isEmpty()) return false;
        for (var side : Direction.Plane.HORIZONTAL) {
            var wall = pos.relative(side);
            if (level().hasChunkAt(wall) && level().getBlockState(wall).isFaceSturdy(level(), wall, side.getOpposite())) return true;
        }
        return false;
    }

    private boolean paperAt(BlockPos pos) {
        return !level().getEntitiesOfClass(ItemEntity.class, new AABB(pos), item -> item.isAlive() && item.getItem().is(Items.PAPER)).isEmpty();
    }

    private boolean holdingPaper() {
        var mouth = body.component(YukkuriComponents.MOUTH);
        return mouth.purpose() == MouthOccupancy.Purpose.PAPER && !mouth.items(MouthOccupancy.Purpose.PAPER).isEmpty();
    }

    private boolean needsSelfCover() {
        return body.life().temperature().cold() && !body.life().holdingPaperCover() && canWearPaperCoverNow();
    }

    private void discoverPaperCover() {
        var skills = body.skills();
        if (skills.assessed(Ability.PAPER_COVER) || skills.knows(Ability.PAPER_COVER)
                || !needsSelfCover() || !holdingPaper() && (now() < nextPaperScan || coverPaperAt(gap).isEmpty())
                || !canPullPaperBody(body)) return;
        var personality = body.life().personality();
        int intelligence = personality.intelligence(), selfControl = personality.selfControl();
        skills.discover(Ability.PAPER_COVER, intelligence >= 75 - .20 * selfControl,
                "cold_gap intelligence=" + intelligence + " self_control=" + selfControl);
    }

    private boolean wantsSelfCover() {
        return body.skills().knows(Ability.PAPER_COVER) && needsSelfCover();
    }

    private boolean wantsPaperBedding(BlockPos cell) {
        return body.life().temperature().cold() && !paperAt(cell);
    }

    private List<ItemEntity> coverPaperAt(BlockPos pos) {
        return level().getEntitiesOfClass(ItemEntity.class, new AABB(pos),
                item -> item.isAlive() && item.blockPosition().equals(pos) && item.getItem().is(Items.PAPER)
                        && (item.getPersistentData().getBoolean(BROUGHT_PAPER) || !item.hasPickUpDelay())
                        && groundPaperInReach(body, item.position(), item.getBoundingBox()));
    }

    private boolean enoughPaper(List<ItemEntity> pile) {
        return pile.stream().mapToInt(item -> item.getItem().getCount()).sum() >= body.life().paperCoverSheets();
    }

    private static boolean groundPaperInReach(YukkuriEntity wearer, Vec3 at, AABB item) {
        return item.intersects(wearer.getBoundingBox().inflate(.55, .3, .55))
                && ItemContact.clear(wearer, MouthPlacement.position(wearer), at.add(0, .06, 0));
    }

    private boolean humanNearStack(YukkuriEntity actor, BlockPos stackPos) {
        var lvl = (ServerLevel) actor.level();
        var center = Vec3.atCenterOf(stackPos);
        var box = new AABB(stackPos).inflate(3);
        return !lvl.getEntitiesOfClass(Player.class, box,
                        p -> p.isAlive() && !p.isSpectator() && p.distanceToSqr(center) <= 9 && actor.hasLineOfSight(p)).isEmpty()
                || !lvl.getEntitiesOfClass(HumanNpc.class, box,
                        p -> p.isAlive() && p.distanceToSqr(center) <= 9 && actor.hasLineOfSight(p)).isEmpty()
                || !lvl.getEntitiesOfClass(Villager.class, box,
                        p -> p.isAlive() && p.distanceToSqr(center) <= 9 && actor.hasLineOfSight(p)).isEmpty();
    }

    private boolean canPullFromStack(YukkuriEntity actor, BlockPos pos) {
        if (!canPullPaperBody(actor)) return false;
        var lvl = (ServerLevel) actor.level();
        return lvl.hasChunkAt(pos)
                && NewspaperStackBlock.sheets(lvl.getBlockState(pos)) > 0
                && !lvl.isRainingAt(pos.above())
                && !lvl.isRainingAt(actor.blockPosition())
                && !(actor.life().personality().temperament().is(Gate.WARY) && humanNearStack(actor, pos));
    }

    private Set<Direction> triedSidesAt(BlockPos pos) {
        var sides = EnumSet.noneOf(Direction.class);
        for (var tried : triedPaperFaces) if (tried.block().equals(pos)) sides.add(tried.side());
        return sides;
    }

    private boolean plainGapAt(BlockPos pos) {
        return gapAt(pos) && roofKind(level(), pos) == null;
    }

    private boolean samePlainGap(BlockPos a, BlockPos b) {
        if (a == null || b == null || !plainGapAt(a) || !plainGapAt(b) || Math.abs(a.getY() - b.getY()) > 1
                || a.distManhattan(b) > 6) return false;
        if (a.equals(b)) return true;
        var seen = new HashSet<BlockPos>();
        var queue = new ArrayDeque<BlockPos>();
        seen.add(a);
        queue.add(a);
        while (!queue.isEmpty() && seen.size() < 24) {
            BlockPos cur = queue.poll();
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                for (int dy : new int[]{0, -1, 1}) {
                    BlockPos next = cur.relative(dir).above(dy);
                    if (Math.abs(next.getY() - a.getY()) > 1 || next.distManhattan(a) > 6) continue;
                    if (!plainGapAt(next) || !seen.add(next)) continue;
                    if (next.equals(b)) return true;
                    queue.add(next);
                }
            }
        }
        return false;
    }

    private BlockPos freeCellInSameGap(BlockPos origin) {
        if (origin != null && plainGapAt(origin) && availableStand(Vec3.atBottomCenterOf(origin))) return origin;
        if (origin == null) return null;
        BlockPos best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-4, -1, -4), origin.offset(4, 1, 4))) {
            if (!samePlainGap(origin, pos)) continue;
            Vec3 stand = Vec3.atBottomCenterOf(pos);
            if (!availableStand(stand) || !SurfaceApproach.canApproach(body, stand)) continue;
            double dist = body.distanceToSqr(stand);
            if (dist < bestDist) {
                bestDist = dist;
                best = pos.immutable();
            }
        }
        return best;
    }

    private boolean familyDutyPreempts(boolean periodicScan) {
        if (body.family().active() || body.family().carryingOrLifting() || body.woundComfort().active()) return true;
        if (!periodicScan || body.life().hasUrgentNeed()) return false;
        return !body.woundComfort().offers().isEmpty() || body.family().hasExecutableChildCare()
                && body.component(YukkuriComponents.MOUTH).releaseItems(MouthOccupancy.Purpose.PAPER, 20);
    }

    private static double ramp(double value, double low, double high) {
        return Math.clamp((value - low) / (high - low), 0.0, 1.0);
    }

    /** Continuous stat range: attachment and friendliness weigh baby-first against the parent's own chill. */
    private boolean prefersBabyCover() {
        var p = body.life().personality();
        double devotion = 0.55 * ramp(p.attachment(), 15, 85) + 0.45 * ramp(p.friendliness(), 15, 85);
        double coldSpan = Math.max(0.0, YukkuriConfig.COLD_THRESHOLD.get() - body.life().temperature().sample(body.blockPosition()).felt());
        double selfCold = body.life().temperature().cold() && !body.life().holdingPaperCover()
                ? 0.35 + 0.35 * ramp(coldSpan, 0.0, 1.2) : 0.0;
        return devotion >= selfCold;
    }

    // ==== cold babies ====
    private boolean eligibleOwnColdBaby(YukkuriEntity child) {
        return body.skills().knows(Ability.PAPER_COVER)
                && child != body && child.isAlive() && child.family().stage() == FamilyLife.Stage.BABY
                && body.family().adult() && body.family().caresFor(child) && body.life().canRecognize(child)
                && !triedChildDrape.contains(child.getUUID())
                && child.life().temperature().cold() && !child.life().holdingPaperCover()
                && canWearPaperCoverNow(child)
                && body.distanceToSqr(child) <= TravelRange.NURSE_RADIUS * TravelRange.NURSE_RADIUS;
    }

    private YukkuriEntity coldUncoveredBabyInSameGap() {
        if (gap == null || !body.family().adult() || familyDutyPreempts(false) || triedChildDrape.size() >= 8) return null;
        return level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(TravelRange.NURSE_RADIUS),
                        c -> eligibleOwnColdBaby(c) && c.life().restingInPlainGapAt(c.blockPosition())
                                && samePlainGap(gap, c.blockPosition()))
                .stream().min(Comparator.comparingDouble(body::distanceToSqr)).orElse(null);
    }

    private YukkuriEntity coldUncoveredBabyEnteringSameGap() { return coldUncoveredBabyEntering(gap); }

    private YukkuriEntity coldUncoveredBabyEntering(BlockPos gap) {
        if (gap == null || !body.family().adult() || familyDutyPreempts(false)) return null;
        return level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(TravelRange.NURSE_RADIUS),
                        c -> eligibleOwnColdBaby(c) && samePlainGap(gap, c.blockPosition())
                                || eligibleOwnColdBaby(c) && c.distanceToSqr(Vec3.atBottomCenterOf(gap)) <= 16)
                .stream().min(Comparator.comparingDouble(body::distanceToSqr)).orElse(null);
    }

    private boolean headwearClearsOverhead(Vec3 stand, float yaw, String clip, int marker) {
        return HeadTop.clearsOverhead(body, stand, yaw, WoundSurface.get(body.assetId()).rootAt(clip, marker / 20f));
    }

    private double flankSpacing(YukkuriEntity baby) {
        // Clearance for the hair and brim overhanging the infant's collision box at the drape frame.
        return (body.getBbWidth() + baby.getBbWidth()) * .5 + .068 * body.growthScale() * body.getScale();
    }

    private Vec3 flankStandForBaby(YukkuriEntity baby) {
        BlockPos babyCell = baby.blockPosition();
        Direction wallSide = null;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos wall = babyCell.relative(side);
            if (level().hasChunkAt(wall) && level().getBlockState(wall).isFaceSturdy(level(), wall, side.getOpposite())) {
                wallSide = side;
                break;
            }
        }
        Direction[] flanks = wallSide != null
                ? new Direction[]{wallSide.getClockWise(), wallSide.getCounterClockWise(), wallSide.getOpposite()}
                : new Direction[]{Direction.EAST, Direction.WEST, Direction.SOUTH, Direction.NORTH};
        double spacing = flankSpacing(baby) + 2 * PAPER_CONTACT_STEP;
        double mouthOffsetY = Math.max(0.05, MouthPlacement.position(body).y - body.getY());
        Vec3 babyBack = baby.position().add(0, baby.getBbHeight() * 0.7, 0);
        Vec3 best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        for (Direction dir : flanks) {
            Vec3 probe = baby.position().add(dir.getStepX() * spacing, 0, dir.getStepZ() * spacing);
            Vec3 stand = SurfaceApproach.floor(body, probe);
            if (stand == null || Math.abs(stand.y - baby.getY()) > 0.18) continue;
            if (!samePlainGap(gap, BlockPos.containing(stand)) || !availableStand(stand)) continue;
            if (!headwearClearsOverhead(stand, SurfaceApproach.yaw(stand, baby.position()),
                    DrapeChildAction.CLIP, DrapeChildAction.DRAPE_TICK)) continue;
            Vec3 mouthAtStand = stand.add(0, mouthOffsetY, 0);
            if (level().clip(new ClipContext(mouthAtStand, babyBack,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, body)).getType() != HitResult.Type.MISS)
                continue;
            if (!SurfaceApproach.at(body, stand) && !SurfaceApproach.canApproach(body, stand)) continue;
            double dist = body.position().distanceToSqr(stand);
            if (dist < bestDist) {
                bestDist = dist;
                best = stand;
            }
        }
        return best;
    }

    private Vec3 layBesideBabyStand(YukkuriEntity baby) {
        Vec3 center = Vec3.atBottomCenterOf(baby.blockPosition());
        double insideEdge = .5 - 2 * SurfaceApproach.ARRIVAL;
        Vec3 best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            Vec3 edge = center.add(side.getStepX() * insideEdge, 0, side.getStepZ() * insideEdge);
            float yaw = SurfaceApproach.yaw(edge, center);
            Vec3 mouth = layLipOffset(yaw);
            Vec3 stand = SurfaceApproach.floor(body, edge.subtract(mouth.x, 0, mouth.z));
            if (stand == null || !availableStand(stand)
                    || !headwearClearsOverhead(stand, yaw, LayBesideBabyAction.CLIP, LayBesideBabyAction.RELEASE_TICK)
                    || !canLayForBaby(baby, stand.add(mouth))) continue;
            if (!SurfaceApproach.at(body, stand) && !SurfaceApproach.canApproach(body, stand)) continue;
            double dist = body.position().distanceToSqr(stand);
            if (dist < bestDist) {
                bestDist = dist;
                best = stand;
            }
        }
        return best;
    }

    private boolean paperActionStand(YukkuriEntity baby) {
        return body.onGround() && !body.isPassenger() && !body.isInWaterOrBubble() && !body.isOnFire()
                && baby.onGround() && baby.life().canAcceptPaperCover();
    }

    private Vec3 layLipOffset(float yaw) {
        return MouthPlacement.heldOffset(body, LayBesideBabyAction.CLIP, LayBesideBabyAction.RELEASE_TICK / 20f, yaw);
    }

    private boolean canLayForBaby(YukkuriEntity baby, Vec3 lip) {
        Vec3 landing = ItemContact.releaseSurface(body, lip);
        return landing != null && baby.blockPosition().equals(BlockPos.containing(landing.add(0, .01, 0)))
                && !level().getBlockCollisions(body, EntityType.ITEM.getDimensions().makeBoundingBox(lip)).iterator().hasNext()
                && groundPaperInReach(baby, landing, EntityType.ITEM.getDimensions().makeBoundingBox(landing));
    }

    private YukkuriEntity liveBabyTarget(UUID id) {
        if (id == null || !(level().getEntity(id) instanceof YukkuriEntity baby)) return null;
        return eligibleOwnColdBaby(baby) && baby.life().restingInPlainGapAt(baby.blockPosition())
                && samePlainGap(gap, baby.blockPosition()) ? baby : null;
    }

    private Step tryBeginDrapeChild(YukkuriEntity baby) {
        Vec3 flank = flankStandForBaby(baby);
        if (flank != null) {
            drapeChild = baby.getUUID();
            drapeLayFallback = false;
            drapeAction = null;
            aim = flank;
            phase = Phase.DRAPE_CHILD;
            began = now();
            failures = 0;
            GameplayLog.event(body, "habitat", "baby paper cover approach child={} stand={} gap={}",
                    baby.getUUID(), GameplayLog.at(flank), baby.blockPosition());
            return Step.ACTIVE;
        }
        if (beginLayBesideBaby(baby)) return Step.ACTIVE;
        triedChildDrape.add(baby.getUUID());
        return null;
    }

    private boolean beginLayBesideBaby(YukkuriEntity baby) {
        Vec3 lay = layBesideBabyStand(baby);
        if (lay == null) return false;
        drapeChild = baby.getUUID();
        drapeLayFallback = true;
        drapeAction = null;
        aim = lay;
        phase = Phase.DRAPE_CHILD;
        began = now();
        failures = 0;
        GameplayLog.event(body, "habitat", "baby paper lay fallback approach child={} stand={} gap={}",
                baby.getUUID(), GameplayLog.at(lay), baby.blockPosition());
        return true;
    }

    private Step declineChildDrape() {
        var baby = liveBabyTarget(drapeChild);
        if (!drapeLayFallback && holdingPaper() && baby != null && beginLayBesideBaby(baby)) return Step.ACTIVE;
        triedChildDrape.add(drapeChild);
        return returnFromChildDrape();
    }

    private Step returnFromChildDrape() {
        drapeChild = null;
        drapeLayFallback = false;
        drapeAction = null;
        BlockPos free = freeCellInSameGap(gap);
        if (free == null) {
            leave("no_rest_space");
            return Step.ENDED;
        }
        gap = free;
        return enterGap();
    }

    // ==== paper fetch ====
    private boolean loosePaperAvailable(ItemEntity item) {
        return item.isAlive() && !item.hasPickUpDelay() && !item.isInWater()
                && item.getItem().is(Items.PAPER)
                && !level().isRainingAt(item.blockPosition()) && !level().isRainingAt(body.blockPosition())
                && !triedGroundPaper.contains(item.getUUID())
                && !item.getPersistentData().getBoolean(BROUGHT_PAPER);
    }

    /** Where paper can be fetched from: a loose item with the mouth stand beside it, or a stack face. */
    private record Paper(ItemEntity item, BlockPull.Stand stack, Vec3 stand) {}

    /** The body's own running step looks again for paper, and goes for it when it finds some. */
    private SearchBudget.Result tryAdvancePaperFetch(BlockPos origin) {
        if (now() < nextPaperScan || body.life().holdingPaperCover() || !canPullPaper(body)
                || !wantsSelfCover() && !wantsPaperBedding(gap)
                        && !(prefersBabyCover() && coldUncoveredBabyEntering(gap) != null))
            return SearchBudget.Result.NOT_FOUND;
        if (!SearchBudget.take(level(), body, Purpose.BEDDING)) return SearchBudget.Result.DEFERRED;
        var paper = scanPaper(origin, gap);
        if (paper == null) {
            // Look for newly available sources later. Rejected faces stay excluded for this rest.
            nextPaperScan = now() + 80;
            return SearchBudget.Result.NOT_FOUND;
        }
        beginPaperFetch(paper, paperAt(gap));
        return SearchBudget.Result.FOUND;
    }

    /** Read-only paper scan (no search budget spent, no cooldown written). */
    private Paper scanPaper(BlockPos origin, BlockPos cell) {
        if (body.life().holdingPaperCover() || !canPullPaper(body)
                || !wantsSelfCover() && !wantsPaperBedding(cell)
                        && !(prefersBabyCover() && coldUncoveredBabyEntering(cell) != null))
            return null;
        var options = new ArrayList<BlockPos>();
        int reach = TravelRange.search(body, RADIUS);
        var drops = level().getEntitiesOfClass(ItemEntity.class, new AABB(origin).inflate(reach, 2, reach),
                item -> loosePaperAvailable(item) && TravelRange.babyDestination(body, item.blockPosition()));
        drops.sort(Comparator.comparingDouble(body::distanceToSqr));
        Paper best = null;
        double bestDist = Double.MAX_VALUE;
        for (var item : drops.stream().limit(4).toList()) {
            double reachFromFeet = MouthPlacement.position(body).subtract(body.position()).horizontalDistance();
            Vec3 stand = ContactGeometry.inMouthReach(body, item) ? body.position()
                    : SurfaceApproach.beside(body, item.position(), reachFromFeet,
                            at -> ContactGeometry.inMouthReach(body, at, item));
            if (stand == null) continue;
            best = new Paper(item, null, stand);
            bestDist = body.distanceToSqr(item);
            break;
        }
        for (var pos : BlockPos.betweenClosed(origin.offset(-reach, -1, -reach), origin.offset(reach, 2, reach))) {
            if (refusing(pos) || !TravelRange.babyDestination(body, pos) || !canPullFromStack(body, pos)) continue;
            if (triedSidesAt(pos).size() >= 4) continue;
            options.add(pos.immutable());
        }
        options.sort(Comparator.comparingDouble(origin::distSqr));
        for (var pos : options.stream().limit(4).toList()) {
            double dist = body.distanceToSqr(Vec3.atCenterOf(pos));
            if (dist >= bestDist) continue;
            var stand = BlockPull.stand(body, pos, triedSidesAt(pos));
            if (stand != null) { best = new Paper(null, stand, stand.feet()); bestDist = dist; }
        }
        return best;
    }

    private void beginPaperFetch(Paper paper, boolean coverFetch) {
        travel.stop();
        loosePaper = paper.item();
        paperStand = paper.stack();
        GameplayLog.event(body, "habitat", coverFetch ? "paper cover fetch source={} gap={}" : "wind cover paper approach source={} gap={}",
                loosePaper != null ? loosePaper.getUUID() : paperStand.block(), gap);
        aim = paper.stand();
        phase = Phase.PULL_PAPER;
        began = now();
        failures = 0;
    }

    private Step enterGap() {
        travel.stop();
        pullAction = null;
        paperStand = null;
        loosePaper = null;
        if (!availableStand(Vec3.atBottomCenterOf(gap))) {
            BlockPos free = freeCellInSameGap(gap);
            if (free != null) gap = free;
        }
        aim = Vec3.atBottomCenterOf(gap);
        phase = Phase.ENTER;
        startWalk();
        failures = 0;
        return Step.ACTIVE;
    }

    private Step beginPlacePaper() {
        placeAction = new PlaceMouthItem(MouthOccupancy.Purpose.PAPER, new PaperSite(gap));
        if (body.motor().run(this, placeAction)) {
            phase = Phase.PLACE_PAPER;
            began = now();
            return Step.ACTIVE;
        }
        placeAction = null;
        remember(gap, BLOCKED_REST, "paper_place_refused");
        leave("paper_place_refused");
        return Step.ENDED;
    }

    private Step abortPullAttempt(String reason) {
        if (loosePaper != null) {
            triedGroundPaper.add(loosePaper.getUUID());
            GameplayLog.event(body, "habitat", "paper fetch declined drop={} reason={}", loosePaper.getUUID(), reason);
        } else {
            triedPaperFaces.add(new StackFace(paperStand.block(), paperStand.side()));
            GameplayLog.event(body, "habitat", "paper fetch declined stack={} side={} reason={}",
                    paperStand.block(), paperStand.side(), reason);
        }
        pullAction = null;
        paperStand = null;
        loosePaper = null;
        return enterGap();
    }

    private Step tickLoosePaperFetch() {
        var item = loosePaper;
        if (!loosePaperAvailable(item) || !canPullPaper(body)) return abortPullAttempt("paper_source_unavailable");
        if (ContactGeometry.inMouthReach(body, item) && body.onGround()) {
            travel.stop();
            SurfaceApproach.halt(body);
            SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), item.position()));
            pullAction = new Pick(item, one -> {
                if (!body.onGround() || !canPullPaper(body) || !loosePaperAvailable(item)) return false;
                body.component(YukkuriComponents.MOUTH).set(MouthOccupancy.Purpose.PAPER, one);
                GameplayLog.event(body, "habitat", "gathered item={} count=1 source={} left={}",
                        one.getItem(), item.getUUID(), item.getItem().getCount() - 1);
                return true;
            });
            return body.motor().run(this, pullAction) ? Step.ACTIVE : abortPullAttempt("paper_pick_refused");
        }
        var result = walk();
        return result == SurfaceApproach.Result.ARRIVED || result == SurfaceApproach.Result.BLOCKED
                ? abortPullAttempt("paper_approach_blocked") : Step.ACTIVE;
    }

    public boolean usingPaperAt(BlockPos pos) { return resting() && pos.equals(gap) && paperAt(pos); }

    // ==== tick ====
    public Step tick() {
        if (!active()) return Step.ENDED;
        if (phase == Phase.REPLY) {
            var invitation = body.kindness().liveShelterOffer();
            if (invitation == null || !body.life().freeToAnswerShelter()) { stop(); return Step.ENDED; }
            SurfaceApproach.halt(body);
            if (!invitation.ready()) {
                var opening = invitationOpening(invitation.carton());
                body.getLookControl().setLookAt(opening.x, opening.y, opening.z);
                return Step.ACTIVE;
            }
            var answer = body.kindness().answerShelter(invitation);
            if (answer == ShelterReply.STAY) { phase = Phase.DECLINED; return Step.ACTIVE; }
            if (answer == ShelterReply.FOLLOW && planInvited(invitation.carton(), invitation.local().getUUID())) return Step.ACTIVE;
            stop();
            return Step.ENDED;
        }
        if (phase == Phase.DECLINED) {
            if (body.life().hasUrgentNeed() || body.reactionAction() != YukkuriAction.DROOP) { stop(); return Step.ENDED; }
            SurfaceApproach.halt(body);
            return Step.ACTIVE;
        }
        if (phase == Phase.SLEEP) {
            if (body.life().drugSleep() == 0 && body.life().temperature().unsafeSleep() && body.life().handToRealWarmth()) {
                stop();
                return Step.ENDED;
            }
            if (!checkRest(restingAtBench() && body.life().wakeDue())) {
                body.life().endCoverSleep();
                return exiting() ? Step.ACTIVE : Step.ENDED;
            }
            if (tryBetterCover()) return Step.ACTIVE;
            if (!body.life().tickCoverSleep(this)) {
                if (!leaveAfterSleep()) {
                    stop();
                    return Step.ENDED;
                }
            }
            return Step.ACTIVE;
        }
        if (phase == Phase.STEP_DOWN) {
            if (now() < deadline) {
                var result = benchStepBlocked ? hopToBenchAim() : walk();
                if (result == SurfaceApproach.Result.MOVING || result == SurfaceApproach.Result.WAITING) return Step.ACTIVE;
                if (result == SurfaceApproach.Result.BLOCKED && !benchStepBlocked) {
                    benchStepBlocked = true;
                    return Step.ACTIVE;
                }
                if (result == SurfaceApproach.Result.ARRIVED)
                    GameplayLog.event(body, "habitat", "street bench exited to={}", body.blockPosition().toShortString());
            }
            stop();
            return Step.ENDED;
        }
        if (phase == Phase.REST) {
            if (restingInPlainGap() && body.life().drugSleep() == 0
                    && body.life().temperature().unsafeSleep() && body.life().handToRealWarmth()) {
                stop();
                return Step.ENDED;
            }
            if (coverAction != null) {
                if (!checkRest(false)) return exiting() ? Step.ACTIVE : Step.ENDED;
                if (body.motor().current() == coverAction) return Step.RESTING;
                coverAction = null;
                deadline = Math.max(deadline, now() + 20);
            }
            if (shelter != null && !facingOut()) SurfaceApproach.face(body, outward());
            if (!checkRest(false)) return exiting() ? Step.ACTIVE : Step.ENDED;
            if (tryBetterCover()) return Step.ACTIVE;
            if (restingInPlainGap() && !body.life().isSleeping()) {
                discoverPaperCover();
                if (holdingPaper()) {
                    var baby = coldUncoveredBabyInSameGap();
                    if (baby != null) {
                        if (prefersBabyCover()) {
                            Step childStep = tryBeginDrapeChild(baby);
                            if (childStep != null) return childStep;
                        } else if (!decidedSelfFirst) {
                            decidedSelfFirst = true;
                            GameplayLog.event(body, "habitat", "paper cover kept for self child={} at={}", baby.getUUID(), gap);
                        }
                    } else if (babyWaitTicks < 160 && coldUncoveredBabyEnteringSameGap() != null) {
                        babyWaitTicks++;
                        return Step.ACTIVE;
                    }
                    return beginPlacePaper();
                }
                if (now() >= deadline) {
                    if (canPullPaperBody(body) && wantsSelfCover() && enoughPaper(coverPaperAt(gap))) {
                        coverAction = new CoverPaperAction(gap);
                        if (body.motor().run(this, coverAction)) return Step.RESTING;
                        coverAction = null;
                        deadline = now() + 20;
                    } else if (tryAdvancePaperFetch(gap) == SearchBudget.Result.FOUND) {
                        return Step.ACTIVE;
                    }
                }
            }
            if (body.life().drowsy() && !body.family().stemFoodUrgent() && readyToSleep()) {
                body.life().beginCoverSleep();
                phase = Phase.SLEEP;
                return Step.ACTIVE;
            }
            return Step.RESTING;
        }
        if (exiting()) {
            if (!shelter.cartonTouches(body)) {
                GameplayLog.event(body, "habitat", "found exited shelter={}", target());
                stop();
                return Step.ENDED;
            }
            if (now() < warnUntil) return Step.ACTIVE;
            if (now() >= deadline || walk() == SurfaceApproach.Result.BLOCKED) {
                GameplayLog.limited(body, "habitat", "exit_blocked", 200,
                        "found exit blocked shelter={} opening={}", () -> new Object[]{target(), shelter.entrance()});
                nextScan = now() + 80;
                failed = true;
                stop();
                return Step.ENDED;
            }
            return Step.ACTIVE;
        }
        if (inviter != null) {
            boolean available = invitationAvailable(shelter);
            if (!available || !body.pet().waitingAfterAbandonment() || !invitationTraveler(body)
                    || body.life().nutrition() < SEEK_HUNGRY) {
                GameplayLog.event(body, "habitat", "invited cover interrupted shelter={} local={} available={}", target(), inviter, available);
                inviter = null;
                if (!available) remember(target(), CONTEST_REST, "invitation_unavailable");
                if (!shelter.isRemoved() && shelter.cartonTouches(body)) {
                    leave("invitation_interrupted");
                    return Step.ACTIVE;
                }
                stop();
                return Step.ENDED;
            }
        }
        if (!canTakeFoundShelter(body) || body.life().nutrition() < LEAVE_HUNGRY
                || shelter != null && body.family().followsShelterLead()
                || approachingPlainGap() && body.family().hearsColdCry()
                || (shelter != null ? shelter.isRemoved() || !shelter.foundUsable(body)
                : streetSpot != null ? !streetSpotValid() : !gapAt(gap))) {
            stop(); return Step.ENDED;
        }
        if (phase == Phase.ENTER && tryBetterCover()) return Step.ACTIVE;
        if (phase == Phase.PULL_PAPER) {
            if (pullAction != null) {
                if (body.motor().current() == pullAction) return Step.ACTIVE;
                if (holdingPaper()) {
                    triedPaperFaces.clear();
                    return enterGap();
                }
                return abortPullAttempt("paper_tug_failed");
            }
            if (now() - began > 240)
                return abortPullAttempt("paper_approach_timeout");
            if (loosePaper != null) return tickLoosePaperFetch();
            if (!canPullFromStack(body, paperStand.block()))
                return abortPullAttempt("paper_source_unavailable");
            if ((now() - began) % 20 == 19 && !BlockPull.reaches(body, paperStand)
                    && !level().getEntitiesOfClass(YukkuriEntity.class,
                            body.getBoundingBox().move(paperStand.feet().subtract(body.position())).inflate(0.25, 0.1, 0.25),
                            y -> y != body && y.isAlive()).isEmpty()) {
                var skip = triedSidesAt(paperStand.block());
                skip.add(paperStand.side());
                var alt = BlockPull.stand(body, paperStand.block(), skip);
                if (alt != null) {
                    triedPaperFaces.add(new StackFace(paperStand.block(), paperStand.side()));
                    paperStand = alt;
                    aim = alt.feet();
                    began = now();
                }
            }
            var pullStep = walk();
            if (pullStep == SurfaceApproach.Result.BLOCKED)
                return abortPullAttempt("paper_approach_blocked");
            if (pullStep == SurfaceApproach.Result.ARRIVED && body.onGround() || BlockPull.reaches(body, paperStand)) {
                travel.stop();
                SurfaceApproach.halt(body);
                pullAction = BlockPull.action(paperStand, MouthOccupancy.Purpose.PAPER,
                        this::canPullFromStack, NewspaperStackBlock::takeSheet,
                        stack -> GameplayLog.event(body, "habitat", "gathered item={} count={} source={} left={}",
                                stack.getItem(), stack.getCount(), paperStand.block(),
                                NewspaperStackBlock.sheets(level().getBlockState(paperStand.block()))));
                if (!body.motor().run(this, pullAction))
                    return abortPullAttempt("paper_pull_refused");
            }
            return Step.ACTIVE;
        }
        if (phase == Phase.PLACE_PAPER) {
            if (placeAction != null && body.motor().current() == placeAction) return Step.ACTIVE;
            boolean ok = placeAction != null && placeAction.released() != null;
            placeAction = null;
            if (!ok) {
                remember(gap, BLOCKED_REST, "paper_place_refused");
                leave("paper_place_refused");
                return Step.ENDED;
            }
            aim = Vec3.atBottomCenterOf(gap);
            settle();
            return Step.RESTING;
        }
        if (phase == Phase.DRAPE_CHILD) {
            boolean contactDue = drapeAction instanceof DrapeChildAction drape && drape.ticks == DrapeChildAction.DRAPE_TICK
                    || drapeAction instanceof LayBesideBabyAction lay && lay.ticks == LayBesideBabyAction.RELEASE_TICK;
            if (familyDutyPreempts(contactDue || body.tickCount % 20 == 0)) {
                leave("family_duty");
                return Step.ENDED;
            }
            if (drapeAction != null) {
                if (body.motor().current() == drapeAction) return Step.ACTIVE;
                boolean ok = drapeAction instanceof DrapeChildAction dc ? dc.draped
                        : drapeAction instanceof LayBesideBabyAction lb && lb.placed;
                if (!ok) return declineChildDrape();
                triedChildDrape.add(drapeChild);
                return returnFromChildDrape();
            }
            YukkuriEntity baby = liveBabyTarget(drapeChild);
            if (baby == null || !holdingPaper()) {
                triedChildDrape.add(drapeChild);
                return returnFromChildDrape();
            }
            var approach = SurfaceApproach.walkToContact(body, aim, baby, 1);
            if (approach == SurfaceApproach.Result.BLOCKED || now() - began > 200) return declineChildDrape();
            if (approach != SurfaceApproach.Result.ARRIVED || !body.onGround()) return Step.ACTIVE;
            if (!SurfaceApproach.at(body, aim)) return declineChildDrape();
            if (!drapeLayFallback && body.position().subtract(aim).horizontalDistanceSqr() > PAPER_CONTACT_STEP * PAPER_CONTACT_STEP)
                return SurfaceApproach.tryStraightStep(body, aim, 1) ? Step.ACTIVE : declineChildDrape();
            SurfaceApproach.halt(body);
            drapeAction = drapeLayFallback
                    ? new LayBesideBabyAction(drapeChild)
                    : new DrapeChildAction(drapeChild);
            if (!body.motor().run(this, drapeAction)) {
                return declineChildDrape();
            }
            return Step.ACTIVE;
        }
        if (phase == Phase.WAIT) {
            boolean rivalInside = level().getEntity(yieldingRival) instanceof YukkuriEntity resident
                    && resident.isAlive() && shelter.contains(resident.blockPosition());
            if (!shelter.owns(yieldingRival) && !rivalInside) return inspect();
            if (now() <= deadline) return Step.ACTIVE;
            remember(target(), CONTEST_REST, "yield_exit_blocked");
            stop(); return Step.ENDED;
        }
        if (phase == Phase.SNIFF) {
            if (now() < deadline) return Step.ACTIVE;
            return beckonOrInspect();
        }
        if (phase == Phase.BECKON) return tickBeckon();
        if (phase == Phase.APPROACH && body.distanceToSqr(aim) <= SNIFF_REACH * SNIFF_REACH
                && SurfaceApproach.stands(body, body.position())) return sniff();
        var result = streetSpot != null && !streetStandValid() ? SurfaceApproach.Result.BLOCKED
                : benchLaunch == null ? walk() : climbBench();
        if (result == SurfaceApproach.Result.BLOCKED && approachingPlainGap() && restsWhereItStands())
            result = SurfaceApproach.Result.ARRIVED;
        boolean late = now() > walkDeadline();
        if (streetSpot == StreetSpot.BENCH && atBenchSeat()
                && (result == SurfaceApproach.Result.BLOCKED || late) && fallBackToBenchFoot())
            return Step.ACTIVE;
        if (result == SurfaceApproach.Result.BLOCKED || late
                || result == SurfaceApproach.Result.ARRIVED && phase == Phase.ENTER && shelter != null
                        && !shelter.contains(body.blockPosition())) {
            if (++failures >= 2 || shelter == null) {
                remember(target(), BLOCKED_REST, "entry_blocked"); stop(); return Step.ENDED;
            }
            if (phase == Phase.ENTER) aim = restPoint(shelter.foundBed(body), aim);
            else {
                var lateral = shelter.facing().getClockWise().getNormal();
                aim = aim.add(lateral.getX() * .32, 0, lateral.getZ() * .32);
            }
            if (aim == null) { remember(target(), BLOCKED_REST, "no_rest_space"); stop(); return Step.ENDED; }
            travel.stop();
            startWalk();
            return Step.ACTIVE;
        }
        if (result != SurfaceApproach.Result.ARRIVED) return Step.ACTIVE;
        if (streetSpot == StreetSpot.BENCH && !body.onGround()) return Step.ACTIVE;
        if (streetSpot == StreetSpot.BENCH && !SurfaceApproach.at(body, aim)) {
            remember(gap, BLOCKED_REST, "bench_stand_unreached"); stop(); return Step.ENDED;
        }
        if (streetSpot != null && now() - began < 20) {
            SurfaceApproach.halt(body);
            return Step.ACTIVE;
        }
        if (phase == Phase.APPROACH) return sniff();
        if (shelter != null) {
            if (!clearRestTurn(body.position(), HeadTop.reach(body), HeadTop.height(body))) {
                remember(target(), BLOCKED_REST, "no_rest_space");
                leave("no_rest_space");
                return Step.ACTIVE;
            }
            if (!shelter.claim(body)) {
                remember(target(), CONTEST_REST, "occupied");
                leave("occupied");
                return Step.ACTIVE;
            }
        }
        settle();
        return holdingPaper() ? Step.ACTIVE : Step.RESTING;
    }

    // ==== rest and bench ====
    private Step sniff() {
        SurfaceApproach.halt(body);
        SurfaceApproach.face(body, SurfaceApproach.yaw(body.position(), Vec3.atBottomCenterOf(shelter.getBlockPos())));
        phase = Phase.SNIFF;
        deadline = now() + Math.max(1, ClipMarkers.of(Behaviors.HOUSE_SNIFF).length());
        GameplayLog.event(body, "habitat", "found sniff shelter={}", target());
        return Step.ACTIVE;
    }

    private boolean settled(YukkuriEntity young) { return shelter.owns(young.getUUID()); }

    private Step beckonOrInspect() {
        if (shelter == null || !beckon.begin(this::settled)) {
            GameplayLog.event(body, "habitat", "found no beckon shelter={}", target());
            return inspect();
        }
        phase = Phase.BECKON;
        GameplayLog.event(body, "habitat", "found beckon child={} distance={} patience={}",
                beckon.child().getUUID(), body.distanceTo(beckon.child()), body.family().beckonPatience());
        return Step.ACTIVE;
    }

    private Step tickBeckon() {
        var child = beckon.child();
        var state = beckon.tick(this::settled, shelter::cartonTouches);
        if (state == Beckoning.State.CALLING) return Step.ACTIVE;
        if (state == Beckoning.State.ANSWERED)
            GameplayLog.event(body, "habitat", "found beckon answered child={} after={}", child.getUUID(), now() - beckon.began());
        else if (state == Beckoning.State.UNANSWERED)
            GameplayLog.event(body, "habitat", "found beckon unanswered child={} calls={}", child.getUUID(), beckon.rounds());
        beckon.end();
        return inspect();
    }

    private Step inspect() {
        UUID rival = shelter.residentIds().stream().filter(id -> !shelter.related(body.getUUID(), id)).findFirst().orElse(null);
        if (rival != null) {
            if (yieldingRival == null && canContest(body) && level().getEntity(rival) instanceof YukkuriEntity resident
                    && canContest(resident) && !resident.life().isSleeping()) {
                if (shelter.occupants() == 1 && resolve(body) > resolve(resident)) {
                    long exitDeadline = resident.life().yieldFoundShelter(target());
                    if (exitDeadline > now()) {
                        yieldingRival = rival;
                        Performances.play(body, "anger.shelter_puff", Facts.of(""));
                        phase = Phase.WAIT; deadline = exitDeadline;
                        GameplayLog.event(body, "habitat", "found contest shelter={} outcome=wait rival={}", target(), rival);
                        return Step.ACTIVE;
                    }
                }
                Performances.play(resident, "anger.shelter_puff", Facts.of(""));
            }
            remember(target(), CONTEST_REST, "yield");
            stop(); return Step.ENDED;
        }
        travel.stop();
        aim = restPoint(shelter.foundBed(body), null);
        if (aim == null) {
            remember(target(), BLOCKED_REST, "no_rest_space"); stop(); return Step.ENDED;
        }
        phase = Phase.ENTER; startWalk(); failures = 0;
        return Step.ACTIVE;
    }

    private Vec3 restPoint(BlockPos pos, Vec3 failed) {
        return restPoint(shelter, pos, failed);
    }

    private Vec3 restPoint(ShelterBlockEntity home, BlockPos pos, Vec3 failed) {
        double reach = HeadTop.reach(body);
        double height = HeadTop.height(body);
        // Use the actual body's remaining width beside the wall. Leave room for the final walking tolerance.
        double across = 15/16. - reach - 2 * SurfaceApproach.ARRIVAL;
        var stand = SurfaceApproach.stand(body, home.cartonRestSpot(pos, across));
        if (stand == null || stand.equals(failed) || !home.contains(BlockPos.containing(stand)) || !availableStand(stand)) return null;
        double paddedReach = reach + SurfaceApproach.ARRIVAL;
        return clearRestTurn(stand, paddedReach, height) && home.clearsResidents(body, stand, paddedReach) ? stand : null;
    }

    private boolean clearRestTurn(Vec3 feet, double reach, double height) {
        // The body can turn at the actual stand, including an offset or a stand moved clear of a placed hat.
        return !level().getBlockCollisions(body, turnBounds(feet, reach, height)).iterator().hasNext();
    }

    static AABB turnBounds(Vec3 feet, double reach, double height) {
        return new AABB(feet.x - reach, feet.y, feet.z - reach, feet.x + reach, feet.y + height, feet.z + reach);
    }

    private boolean availableStand(Vec3 at) {
        var box = body.getBoundingBox().move(at.subtract(body.position()));
        return SurfaceApproach.stands(body, at) && level().noCollision(body, box)
                && level().getEntitiesOfClass(YukkuriEntity.class, box, y -> y != body && y.isAlive()).isEmpty();
    }

    private Vec3 benchSide(BlockPos seat, Vec3 top, boolean climbing) {
        var facing = benchFacing(seat);
        if (facing == null) return null;
        Vec3 best = null;
        for (var side : new Direction[]{facing, facing.getOpposite()}) {
            var stand = SurfaceApproach.floor(body, Vec3.atBottomCenterOf(seat.relative(side)));
            if (stand == null || stand.y > seat.getY() || !availableStand(stand) || level().isRainingAt(BlockPos.containing(stand))
                    || best != null && body.distanceToSqr(stand) >= body.distanceToSqr(best))
                continue;
            if (climbing ? SurfaceApproach.canApproach(body, stand) && (top == null || Hop.reaches(body, stand, top))
                    : SurfaceApproach.canApproach(body, stand) || Hop.reaches(body, body.position(), stand)) best = stand;
        }
        return best;
    }

    private boolean fallBackToBenchFoot() {
        body.motor().cancel(this, "bench_seat_unavailable");
        travel.stop();
        var foot = benchSide(gap, null, true);
        if (foot == null) return false;
        aim = foot;
        benchLaunch = null;
        benchHop = null;
        startWalk();
        return true;
    }

    private boolean atBenchSeat() { return gap.equals(BlockPos.containing(aim)); }

    private SurfaceApproach.Result climbBench() {
        if (benchHop != null) return hopToBenchAim();
        var approach = switch (travel.tick("found_cover_bench", body, benchLaunch, 1, Math.max(now() + 40, walkDeadline() + 10),
                () -> SurfaceApproach.arrived(body, benchLaunch))) {
            case DONE -> SurfaceApproach.Result.ARRIVED;
            case RUNNING -> SurfaceApproach.Result.MOVING;
            default -> SurfaceApproach.Result.BLOCKED;
        };
        return approach == SurfaceApproach.Result.ARRIVED ? hopToBenchAim() : approach;
    }

    private SurfaceApproach.Result hopToBenchAim() {
        if (benchHop == null) {
            benchHop = new Hop(aim);
            return body.motor().run(this, benchHop) ? SurfaceApproach.Result.MOVING : SurfaceApproach.Result.BLOCKED;
        }
        if (body.motor().current() == benchHop) return SurfaceApproach.Result.MOVING;
        return body.onGround() && SurfaceApproach.at(body, aim) ? SurfaceApproach.Result.ARRIVED : SurfaceApproach.Result.BLOCKED;
    }

    private void settle() {
        SurfaceApproach.halt(body);
        phase = Phase.REST;
        deadline = now() + 20; // Let the shared temperature sampler observe the reached cover before sleep.
        body.resumeTrip();
        if (!body.life().temperature().cold()) Performances.play(body, "joy.shelter_found", Facts.of(""));
        if (shelter != null) GameplayLog.event(body, "habitat", "found settled shelter={} kind={} occupants={}",
                target(), shelter.kind(), shelter.occupants());
        else if (streetSpot != null) {
            streetAfter = now() + BLOCKED_REST;
            GameplayLog.event(body, "habitat", "street rest spot={} at={} stand={} energy={}", streetSpot, gap.toShortString(),
                    streetSpot == StreetSpot.BENCH ? atBenchSeat() ? "seat" : "foot" : "cover", body.life().energy());
        } else GameplayLog.event(body, "habitat", "wind cover settled at={} paper={}", gap, paperAt(gap));
        if (inviter != null) {
            body.pet().settledAfterInvitation(target(), inviter);
            inviter = null;
        }
    }

    private boolean streetSpotValid() {
        return streetUser(body) && kindAt(gap) == streetSpot && !streetOccupied(body, gap);
    }

    private boolean streetStandValid() {
        return SurfaceApproach.stands(body, aim)
                && (streetSpot != StreetSpot.BENCH || !level().isRainingAt(BlockPos.containing(aim)));
    }

    public boolean checkRest(boolean waking) {
        if (!resting()) return false;
        var here = body.blockPosition();
        boolean displaced = shelter == null ? !BlockPos.containing(aim).equals(here) && !restsWhereItStands() : !shelter.contains(here);
        String reason = body.life().nutrition() < LEAVE_HUNGRY ? "hungry"
                : !canTakeFoundShelter(body) ? "ineligible"
                : displaced ? "displaced"
                : shelter != null && (shelter.rainStage() > 0 || !shelter.sound()) ? "soaked_or_unsafe"
                : streetSpot != null && (!streetSpotValid() || !streetStandValid()) ? "street_spot_gone"
                : streetSpot == null && gap != null && !gapAt(gap) ? "cover_gone"
                : body.tickCount % 20 == 0 && !level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(5),
                        y -> y.isAlive() && y.profile().dangerToYukkuri() && Senses.sees(body, y)).isEmpty() ? "predator"
                : restingInPlainGap() && familyDutyPreempts(body.tickCount % 20 == 0) ? "family_duty" : null;
        if (reason == null && (waking || body.life().isSleeping() || wantsCover() || streetSpot != null && level().isRaining())) return true;
        leave(reason == null ? "rested" : reason);
        return false;
    }

    public boolean humanNearBench() {
        return restingAtBench() && (level().isDay() && !level().getEntitiesOfClass(Player.class, body.getBoundingBox().inflate(3),
                person -> person.isAlive() && !person.isSpectator() && body.distanceToSqr(person) <= 9).isEmpty()
                || !level().getEntitiesOfClass(HumanNpc.class, body.getBoundingBox().inflate(3),
                person -> person.isAlive() && body.distanceToSqr(person) <= 9).isEmpty()
                || !level().getEntitiesOfClass(Villager.class, body.getBoundingBox().inflate(3),
                person -> person.isAlive() && body.distanceToSqr(person) <= 9).isEmpty());
    }

    public boolean leaveAfterSleep() {
        if (shelter != null && resting()) {
            leave("rested");
            return true;
        }
        if (!restingAtBench()) return false;
        var seat = gap;
        if (!atBenchSeat()) {
            GameplayLog.event(body, "habitat", "street bench foot released at={}", seat.toShortString());
            return false;
        }
        var stand = benchSide(seat, null, false);
        if (stand == null) return false;
        travel.stop();
        phase = Phase.STEP_DOWN;
        aim = stand;
        benchHop = null;
        deadline = now() + 100;
        GameplayLog.event(body, "habitat", "street bench exit at={} to={}", seat.toShortString(), BlockPos.containing(stand).toShortString());
        return true;
    }

    // ==== leave and activity ====
    private void leave(String reason) {
        GameplayLog.event(body, "habitat", "found leaving target={} reason={}", target(), reason);
        nextScan = now() + 100;
        travel.stop();
        if (shelter == null) { stop(); return; }
        phase = Phase.EXIT; deadline = now() + 140;
        aim = cartonLane(body.position());
        if (reason.equals("soaked_or_unsafe")) {
            warnUntil = now() + Math.max(1, ClipMarkers.of(Behaviors.WARM_UP).length());
            deadline += warnUntil - now();
        }
    }

    /** Deadline for the physical exit, or zero if this resident cannot yield now. */
    public long yield(BlockPos pos) {
        if (!targeting(pos) || phase != Phase.REST || body.life().isSleeping()) return 0;
        remember(pos, CONTEST_REST, "yield"); leave("yield");
        return deadline;
    }

    public void removed(BlockPos pos, boolean wet) {
        if (wet) body.life().applyEnvironment(12, 0, 0);
        Performances.play(body, "fear.shelter_removed", Facts.of(""));
        if (targeting(pos)) stop();
    }

    public void stop() {
        if (!active()) return;
        boolean wasSleeping = phase == Phase.SLEEP;
        beckon.reset();
        travel.stop();
        body.motor().cancel(this, "found_cover_ended");
        body.life().releasePaperCover("left_cover");
        if (shelter != null && !shelter.isRemoved() && (exiting() || !shelter.contains(body.blockPosition())))
            shelter.release(body.getUUID());
        paperStand = null; loosePaper = null; pullAction = null; placeAction = null; coverAction = null;
        drapeChild = null; drapeLayFallback = false; drapeAction = null; decidedSelfFirst = false; babyWaitTicks = 0;
        triedPaperFaces.clear(); triedGroundPaper.clear(); triedChildDrape.clear();
        shelter = null; inviter = null; gap = null; aim = null; phase = null; streetSpot = null; yieldingRival = null; failures = 0; warnUntil = 0;
        benchLaunch = null; benchHop = null; benchStepBlocked = false;
        if (wasSleeping) body.life().endCoverSleep();
        body.component(YukkuriComponents.MOUTH).releaseItems(MouthOccupancy.Purpose.PAPER, 20);
        SurfaceApproach.stopWalking(body);
    }

    public String activity() {
        if (phase == Phase.REPLY || phase == Phase.DECLINED) return Behaviors.IDLE;
        if (phase == Phase.SLEEP) return body.life().sleepActivity();
        if (pullAction instanceof Pick && body.motor().current() == pullAction) return Behaviors.PAPER_PICKUP;
        if (pullAction != null && body.motor().current() == pullAction) return Behaviors.PAPER_PULL;
        if (phase == Phase.PLACE_PAPER || placeAction != null && body.motor().current() == placeAction
                || drapeAction instanceof LayBesideBabyAction && body.motor().current() == drapeAction)
            return Behaviors.PAPER_PLACE;
        if (drapeAction instanceof DrapeChildAction && body.motor().current() == drapeAction)
            return Behaviors.PAPER_COVER_CHILD;
        if (coverAction != null && body.motor().current() == coverAction) return Behaviors.PAPER_COVER;
        if (phase == Phase.SNIFF) return Behaviors.HOUSE_SNIFF;
        if (phase == Phase.BECKON) {
            var call = body.family().callActivity();
            return call != null ? call : Behaviors.WAIT_CHILD;
        }
        if (phase == Phase.REST && restingInPlainGap() && body.life().temperature().cold()
                && !(body.family().stage() == FamilyLife.Stage.BABY && body.life().hasPaperCover()))
            return Behaviors.COLD_SHIVER;
        if (!body.life().temperature().cold())
            return phase == Phase.REST || phase == Phase.WAIT ? Behaviors.IDLE : Behaviors.ROAM;
        return phase == Phase.REST || warnUntil > body.level().getGameTime() ? Behaviors.WARM_UP
                : phase == Phase.WAIT ? Behaviors.IDLE : Behaviors.SEEK_WARMTH;
    }

    private BlockPos target() { return shelter == null ? gap : shelter.getBlockPos(); }
    private static Vec3 insideOpening(ShelterBlockEntity home) {
        return Vec3.atBottomCenterOf(home.entrance().relative(home.facing().getOpposite()));
    }

    private Vec3 cartonLane(Vec3 at) {
        var side = Vec3.atLowerCornerOf(shelter.facing().getClockWise().getNormal());
        var forward = Vec3.atLowerCornerOf(shelter.facing().getNormal());
        double clearance = phase == Phase.EXIT ? Math.max(shelter.kind().innerReach, HeadTop.reach(body)) : shelter.kind().innerReach;
        return Vec3.atBottomCenterOf(shelter.entrance()).add(side.scale(shelter.cartonAcross(at)))
                .add(forward.scale(clearance - .5 + SurfaceApproach.ARRIVAL));
    }

    /** Starts the clock of a walk to {@code aim}. */
    private void startWalk() {
        began = now();
        walkBudget = WALK_BASE + BodyAbility.walkTicks(body, body.position().distanceTo(aim), 1);
    }
    private long walkDeadline() { return began + walkBudget; }

    /** The open-ground leg to {@code aim} (carton, street spot, gap or paper stand) is one route; only the lip and the lane inside a carton are stepped. */
    private SurfaceApproach.Result route() {
        return switch (travel.tick("found_cover", body, aim, 1, Math.max(now() + 40, walkDeadline() + 10), () -> SurfaceApproach.arrived(body, aim))) {
            case DONE -> SurfaceApproach.Result.ARRIVED;
            case RUNNING -> SurfaceApproach.Result.MOVING;
            default -> SurfaceApproach.Result.BLOCKED;
        };
    }

    /** A body on the move takes any free dry stand under the roof it chose: kept from its spot or shoved off it, it rests where it stands. */
    private boolean restsWhereItStands() {
        if (shelter != null || streetSpot != null || !body.habitat().roaming() || !availableStand(body.position())
                || !samePlainGap(gap, body.blockPosition())) return false;
        gap = body.blockPosition();
        aim = body.position();
        return true;
    }

    private SurfaceApproach.Result walk() {
        if (!body.onGround() && !body.isInWaterOrBubble()) return SurfaceApproach.Result.WAITING;
        // If a companion took the chosen spot, a free dry stand already reached under that roof is enough.
        if (approachingPlainGap() && !availableStand(aim) && restsWhereItStands()) return SurfaceApproach.Result.ARRIVED;
        if (shelter != null && phase == Phase.ENTER
                && !shelter.contains(body.blockPosition())) {
            var lane = cartonLane(aim);
            var forward = Vec3.atLowerCornerOf(shelter.facing().getNormal());
            // Align on the pavement, then cross the lip in the same lane as the checked rest stand.
            if (body.position().subtract(lane).dot(forward) >= -SurfaceApproach.ARRIVAL && !SurfaceApproach.at(body, lane)) {
                var approach = SurfaceApproach.walkResult(body, lane, null, 1);
                return approach == SurfaceApproach.Result.ARRIVED ? SurfaceApproach.Result.MOVING : approach;
            }
            if (SurfaceApproach.tryStraightStep(body, aim, 1)) return SurfaceApproach.Result.MOVING;
        }
        if (shelter == null || !shelter.contains(body.blockPosition())) return route();
        // A newly placed or lifted body has not landed yet. Its short step can be checked once its feet are down.
        if (!body.onGround()) return SurfaceApproach.Result.WAITING;
        if (SurfaceApproach.at(body, aim)) {
            SurfaceApproach.halt(body);
            return SurfaceApproach.Result.ARRIVED;
        }
        if (SurfaceApproach.tryStraightStep(body, aim, 1)) return SurfaceApproach.Result.MOVING;
        if (shelter.overlapsCartonShell(body.getBoundingBox().deflate(.005))
                && SurfaceApproach.tryStepOutOfOverlap(body, aim, 1)) return SurfaceApproach.Result.MOVING;
        if (phase == Phase.EXIT) {
            var step = insideOpening(shelter);
            if (!SurfaceApproach.at(body, step) && SurfaceApproach.tryStraightStep(body, step, 1)) return SurfaceApproach.Result.MOVING;
        }
        return SurfaceApproach.walkResult(body, aim, null, 1);
    }
    private boolean refusing(BlockPos pos) { return refused.getOrDefault(pos, 0L) > now(); }
    private void remember(BlockPos pos, int duration, String reason) {
        if (refused.size() >= 16) refused.pollFirstEntry();
        refused.put(pos, now() + duration);
        failed = true;
        GameplayLog.event(body, "habitat", "found declined target={} reason={} cooldown={}", pos, reason, duration);
    }
    private static boolean canContest(YukkuriEntity y) {
        var brood = y.family().brood();
        return y.family().adult() && !y.body().sick() && y.body().mold() == 0 && y.body().wound() == 0
                && y.getHealth() >= y.getMaxHealth() && (brood == null || brood.cancelled || brood.complete());
    }
    private static double resolve(YukkuriEntity y) {
        return y.life().personality().boldness() + 40 * y.getBbWidth() + 20 * y.body().healthRatio();
    }

    // ==== paper actions ====
    /** The bedded gap the paper goes into: she stands in it once the gap still exists, and the mouth must be over it. */
    private final class PaperSite implements PlaceMouthItem.Site {
        private final BlockPos targetGap;

        PaperSite(BlockPos targetGap) { this.targetGap = targetGap; }

        @Override public Vec3 at() { return Vec3.atBottomCenterOf(targetGap); }

        @Override public Feasibility admission(YukkuriEntity actor) {
            return gapAt(targetGap) && targetGap.equals(actor.blockPosition()) ? Feasibility.pass()
                    : Feasibility.of(Reason.NO_SUPPORT, 0, "gap_contact_required");
        }

        @Override public Feasibility mouthAt(YukkuriEntity actor, Vec3 mouth) {
            return BlockPos.containing(mouth.x, actor.getY(), mouth.z).equals(targetGap) ? Feasibility.pass()
                    : Feasibility.of(Reason.NO_CONTACT, 0, "mouth_outside_gap");
        }

        @Override public Entity release(YukkuriEntity actor, ItemStack one) {
            var drop = ItemContact.releaseSupported(actor, one, 20);
            if (drop == null) return null;
            drop.getPersistentData().putBoolean(BROUGHT_PAPER, true);
            // Keep the laid sheet in place and separate from nearby ordinary drops until someone uses or collects it.
            drop.setUnlimitedLifetime();
            GameplayLog.event(actor, "habitat", "paper bedding placed; drop item={} count=1 at={} drop={}",
                    drop.getItem().getItem(), targetGap, drop.getUUID());
            return drop;
        }

        @Override public String detail() { return "gap=" + targetGap; }
    }

    private final class CoverPaperAction implements Action {
        private static final String CLIP = YukkuriAction.PAPER_COVER_UNDER.id();
        private final BlockPos targetGap;
        private final ClipMarkers.Clip marks = ClipMarkers.of(CLIP);
        private final int length = Math.max(1, marks.length());
        private final int drapeTick = marks.ticks("drape", Math.max(1, length / 2));
        private long startTick;
        private int ticks;
        private boolean draped;

        CoverPaperAction(BlockPos targetGap) { this.targetGap = targetGap; }

        @Override public String id() { return CLIP; }

        private boolean inGapContact(YukkuriEntity actor) {
            return actor.onGround() && !actor.isPassenger() && !actor.isInWaterOrBubble() && !actor.isOnFire()
                    && gapAt(targetGap) && targetGap.equals(actor.blockPosition()) && canWearPaperCoverNow();
        }

        @Override public Feasibility check(YukkuriEntity actor) {
            if (!inGapContact(actor) || !actor.life().canAcceptPaperCover())
                return Feasibility.of(Reason.NO_CONTACT, 0, "cover_unavailable");
            if (!enoughPaper(coverPaperAt(targetGap)))
                return Feasibility.of(Reason.NO_CONTACT, 0, "no_paper");
            return Feasibility.pass();
        }

        @Override public void start(YukkuriEntity actor) {
            actor.getNavigation().stop();
            startTick = actor.level().getGameTime();
            ticks = 0;
            draped = false;
        }

        @Override public Progress tick(YukkuriEntity actor) {
            if (!inGapContact(actor))
                return Outcome.of(Reason.NO_CONTACT, 0, "cover_unavailable");
            Motor.velocity(actor, new Vec3(0, actor.getDeltaMovement().y, 0), CLIP);
            if (!draped && ticks >= drapeTick) {
                var pile = coverPaperAt(targetGap);
                if (!enoughPaper(pile)) return Outcome.of(Reason.NO_CONTACT, 0, "paper_gone");
                int needed = actor.life().paperCoverSheets();
                var portions = PaperSheets.select(pile, needed, sheet -> sheet.getItem().getCount());
                var cover = portions.stream().map(part -> part.source().getItem().copyWithCount(part.count())).toList();
                if (!actor.life().acceptPaperCover(cover))
                    return Outcome.of(Reason.NO_CONTACT, 0, "cover_unavailable");
                var used = new ArrayList<UUID>();
                for (var portion : portions) {
                    debitPaper(portion.source(), portion.count());
                    used.add(portion.source().getUUID());
                }
                GameplayLog.event(actor, "habitat", "paper cover draped source=bedding item={} count={} at={} from={}",
                        Items.PAPER, needed, targetGap, used);
                draped = true;
            }
            if (++ticks >= length) return new Outcome.Done("gap=" + targetGap);
            return new Running(length - ticks, TravelMode.PASS);
        }

        @Override public MotionPose pose() { return new MotionPose(CLIP, startTick, false); }
        @Override public String startDetail() { return "gap=" + targetGap + " clipTicks=" + length; }
    }

    private static void debitPaper(ItemEntity source, int count) {
        var left = source.getItem().copy();
        left.shrink(count);
        if (left.isEmpty()) source.discard(); else source.setItem(left);
    }

    private final class DrapeChildAction implements Action {
        private static final String CLIP = YukkuriAction.PAPER_COVER_CHILD.id();
        private static final ClipMarkers.Clip MARKS = ClipMarkers.of(CLIP);
        private static final int LENGTH = MARKS.length();
        private static final int DRAPE_TICK = MARKS.ticks("drape", Math.max(1, LENGTH / 2));
        private final UUID childId;
        private long startTick;
        private int ticks;
        private boolean draped;

        DrapeChildAction(UUID childId) { this.childId = childId; }

        @Override public String id() { return CLIP; }

        @Override public Feasibility check(YukkuriEntity actor) {
            YukkuriEntity baby = liveBabyTarget(childId);
            if (baby == null || !paperActionStand(baby))
                return Feasibility.of(Reason.NO_CONTACT, 0, "child_contact_required");
            if (!holdingPaper())
                return Feasibility.of(Reason.NO_CONTACT, 0, "mouth_empty");
            return Feasibility.pass();
        }

        @Override public void start(YukkuriEntity actor) {
            actor.getNavigation().stop();
            startTick = actor.level().getGameTime();
            ticks = 0;
            draped = false;
        }

        @Override public Progress tick(YukkuriEntity actor) {
            Motor.velocity(actor, new Vec3(0, actor.getDeltaMovement().y, 0), CLIP);
            if (!draped) {
                YukkuriEntity baby = liveBabyTarget(childId);
                if (baby == null || !paperActionStand(baby)) return Outcome.of(Reason.NO_CONTACT, 0, "child_unavailable");
                Motor.face(actor, SurfaceApproach.yaw(actor.position(), baby.position()));
                if (ticks >= DRAPE_TICK) {
                    if (!availableStand(actor.position()) || actor.position().subtract(baby.position()).horizontalDistance() < flankSpacing(baby)
                            || !headwearClearsOverhead(actor.position(), actor.bodyYaw(), CLIP, DRAPE_TICK))
                        return Outcome.of(Reason.NO_ROOM, 0, "live_drape_clearance");
                    Vec3 lip = actor.position().add(MouthPlacement.heldOffset(actor, CLIP, DRAPE_TICK / 20f, actor.bodyYaw()));
                    double scale = actor.growthScale() * actor.getScale();
                    Vec3 skin = WoundPlacement.skinBetween(baby, lip, baby.getBoundingBox().getCenter());
                    Vec3 contact = skin != null && LipGrip.reaches(lip.distanceTo(skin), scale)
                            ? skin : HeadTop.nearestWornPoint(baby, lip);
                    if (contact == null || !LipGrip.reaches(lip.distanceTo(contact), scale) || !ItemContact.clear(actor, lip, contact))
                        return Outcome.of(Reason.NO_CONTACT, 0, "child_contact_lost lip=" + GameplayLog.at(lip)
                                + (contact == null ? " contact=none" : " lip_gap=" + lip.distanceTo(contact)));
                    var mouth = actor.component(YukkuriComponents.MOUTH);
                    BlockPos babyGap = baby.blockPosition();
                    if (!mouth.handOne(MouthOccupancy.Purpose.PAPER, one -> {
                        if (!baby.life().acceptPaperCover(List.of(one))) return false;
                        GameplayLog.event(actor, "habitat", "paper cover draped on child={} item={} count=1 at={} lip={} contact={} lip_gap={}",
                                baby.getUUID(), one.getItem(), babyGap, GameplayLog.at(lip), GameplayLog.at(contact), lip.distanceTo(contact));
                        return true;
                    })) return Outcome.of(Reason.NO_CONTACT, 0, "drape_rejected");
                    draped = true;
                }
            }
            if (++ticks >= LENGTH) return new Outcome.Done("child=" + childId);
            return new Running(LENGTH - ticks, TravelMode.PASS);
        }

        @Override public MotionPose pose() { return new MotionPose(CLIP, startTick, false); }
        @Override public String startDetail() { return "child=" + childId + " clipTicks=" + LENGTH; }
    }

    // ==== lay beside baby ====
    private final class LayBesideBabyAction implements Action {
        private static final String CLIP = YukkuriAction.MOUTH_ITEM_PLACE.id();
        private static final ClipMarkers.Clip MARKS = ClipMarkers.of(CLIP);
        private static final int LENGTH = MARKS.length();
        private static final int RELEASE_TICK = MARKS.ticks("release", Math.max(1, LENGTH / 2));
        private final UUID childId;
        private long startTick;
        private int ticks;
        private boolean placed;

        LayBesideBabyAction(UUID childId) { this.childId = childId; }

        @Override public String id() { return CLIP; }

        @Override public Feasibility check(YukkuriEntity actor) {
            var baby = liveBabyTarget(childId);
            if (baby == null || !paperActionStand(baby))
                return Feasibility.of(Reason.NO_CONTACT, 0, "baby_gap_unreachable");
            if (!holdingPaper())
                return Feasibility.of(Reason.NO_CONTACT, 0, "mouth_empty");
            return Feasibility.pass();
        }

        @Override public void start(YukkuriEntity actor) {
            actor.getNavigation().stop();
            startTick = actor.level().getGameTime();
            ticks = 0;
            placed = false;
        }

        @Override public Progress tick(YukkuriEntity actor) {
            Motor.velocity(actor, new Vec3(0, actor.getDeltaMovement().y, 0), CLIP);
            if (!placed) {
                var baby = liveBabyTarget(childId);
                if (baby == null || !paperActionStand(baby))
                    return Outcome.of(Reason.NO_CONTACT, 0, "baby_gap_lost");
                Vec3 center = Vec3.atBottomCenterOf(baby.blockPosition());
                Motor.face(actor, SurfaceApproach.yaw(actor.position(), center));
                if (ticks >= RELEASE_TICK) {
                    Vec3 lip = actor.position().add(layLipOffset(actor.bodyYaw()));
                    if (!headwearClearsOverhead(actor.position(), actor.bodyYaw(), CLIP, RELEASE_TICK) || !canLayForBaby(baby, lip))
                        return Outcome.of(Reason.NO_CONTACT, 0, "baby_cannot_reach_drop");
                    var mouth = actor.component(YukkuriComponents.MOUTH);
                    if (!mouth.handOne(MouthOccupancy.Purpose.PAPER, one -> {
                        var drop = ItemContact.release(actor, one, lip, Vec3.ZERO);
                        if (drop == null) return false;
                        drop.setPickUpDelay(20);
                        GameplayLog.event(actor, "habitat", "paper laid beside baby; drop item={} count=1 child={} at={} drop={}",
                                one.getItem(), childId, GameplayLog.at(lip), drop.getUUID());
                        return true;
                    })) return Outcome.of(Reason.NO_ROOM, 0, "drop_refused");
                    placed = true;
                }
            }
            if (++ticks >= LENGTH) return new Outcome.Done("child=" + childId);
            return new Running(LENGTH - ticks, TravelMode.PASS);
        }

        @Override public MotionPose pose() { return new MotionPose(CLIP, startTick, false); }
        @Override public String startDetail() { return "child=" + childId + " clipTicks=" + LENGTH; }
    }
}
