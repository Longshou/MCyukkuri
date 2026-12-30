package io.github.longshou.mcyukkuri.house;

import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.life.EcologyRoutine;
import io.github.longshou.mcyukkuri.life.EcologyRoutines;
import io.github.longshou.mcyukkuri.life.FoodTaste;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Sneeze;
import io.github.longshou.mcyukkuri.status.SneezeRules;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.motor.MouthReach.Take;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.registry.ModItems;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import io.github.longshou.mcyukkuri.intent.Attempts;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.DriveWeights;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.intent.WorldSignature;
import io.github.longshou.mcyukkuri.motor.Reason;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.EventHooks;
import java.util.Locale;
import net.minecraft.world.entity.Entity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * Loaded-time life of one house yukkuri. Residents shelter in a nest of lint by day, come out when no person is near,
 * and by night (or when rested and unobserved) gather the traces people leave on the floor: lint to line the nest and
 * crumbs to stock it. A newcomer without a nest first carries lint to its hidden corner and founds the nest there.
 * Further jobs are eating, tending eggs, moving a clutch out of a spoiled nest, hiding from people and patrolling
 * walls when no debris is in sight. Everything carried is a real stack on the entity; every step is a visible phase.
 */
public final class HouseLife implements EcologyRoutine {
    public static final int MAX_SOURCE_PATH_CHECKS = 6;
    /** A resident that carries something for this long without delivering it puts it down. */
    private static final int CARRY_LIMIT = 2400;
    /** People closer than this (a crouching person counts as farther) send a resident indoors; farther than QUIET lets it roam by day. */
    private static final double SHY = 3.5, QUIET = 8;
    private static final int LOCATE_RADIUS = 8, SCOUT_RADIUS = 14;
    private enum Phase { NONE, APPROACH, ENTER, REST, LEAVE, PEEK, TEND, LISTEN, LIFT, RETURN, RETURN_EXIT, STARTLED, SEARCH, SCOUT, SNIFF, HIDE, SHAPE }
    private enum HandoffResult { DONE, WAIT, ROLLBACK }
    private enum Stat { PICKED, DELIVERED, FOUNDED, BUILT, STASHED, ATE, TENDED, MOVED, HIDDEN, SCOUTED }

    private final YukkuriEntity entity;
    private final HouseNavigation movement, exitMovement;
    private GlobalPos nest;
    private UUID nestIdentity;
    private HouseholdEcology.Den den;
    private SupplyPileBlockEntity supplyTarget;
    private final ItemContact.Stand itemStand = new ItemContact.Stand();
    /** A real food item lying on the floor that a hungry resident walks to and nibbles (one item per bite). */
    private ItemEntity foodTarget;
    private int wait, ticks, careWait, sleepTicks, startledTicks, lostTicks;
    private Phase planned;
    private int planTtl;
    private boolean settling;
    private final List<BooleanSupplier> deferred = new ArrayList<>();
    private static final int PLAN_TTL = 40;
    private static final String DOMAIN = "house";
    private boolean failed, active, tending, rested, careContact, feeding, lifting, hurry, denRest;
    private Phase phase = Phase.NONE;
    private int interaction, interactionTicks;
    private int sourceCursor;
    private Vec3 contactTarget, restPosition;
    private BlockPos refuge, scoutTarget;
    private boolean crossedEntrance, exiting;
    /** The way out it last found blocked, kept until the body, the entrance or the bodies in it change. */
    private BlockedExit exitBlocked;
    private record BlockedExit(BlockPos from, net.minecraft.world.level.block.state.BlockState entrance, long crowd) {}
    private int carryAge, restCheckAt, hideUntil, peekAt, denCheckAt;
    /** Failed scout facts, cleared when a scout finds a source or on load; retries only when the signature changes. */
    private Attempts scoutAttempts = new Attempts(1);
    private double humanDistance = 99;
    private boolean lastDeliveredLint;
    private final int[] stats = new int[Stat.values().length];

    public HouseLife(YukkuriEntity entity) {
        this.entity = entity; movement = new HouseNavigation(entity); exitMovement = new HouseNavigation(entity);
    }

    // ------------------------------------------------------------------------------------------------ home
    public ItemStack carrying() { return mouth().stack(Purpose.HOUSE); }
    private MouthOccupancy mouth() { return entity.component(YukkuriComponents.MOUTH); }
    private void store(ItemStack stack) { mouth().set(Purpose.HOUSE, stack); }
    public BlockPos nestPosition() { return nest != null && nest.dimension().equals(entity.level().dimension()) ? nest.pos() : null; }
    public HouseNestBlockEntity nest() {
        BlockPos pos = nestPosition();
        if (pos == null || !entity.level().hasChunkAt(pos)
                || !(entity.level().getBlockEntity(pos) instanceof HouseNestBlockEntity value)) return null;
        return nestIdentity == null || nestIdentity.equals(value.identity()) ? value : null;
    }
    /** Compare the persisted home claim without requiring the claimed nest's chunk to be loaded. */
    boolean claims(GlobalPos position, UUID identity) {
        return position != null && identity != null && nest != null && nest.equals(position)
                && (nestIdentity == null || nestIdentity.equals(identity));
    }
    boolean claims(HouseNestBlockEntity value) {
        return value != null && value.getLevel() != null && claims(GlobalPos.of(value.getLevel().dimension(), value.getBlockPos()), value.identity());
    }
    boolean hasHomeClaim() { return nest != null; }
    public boolean choose(HouseNestBlockEntity value) {
        if (!EcologyRoutines.house(entity) || !value.usable(entity) || !entity.life().reachable(value.entrance(), false)
                || entity.level() instanceof ServerLevel level && HouseholdProtection.protectedAt(level,value.getBlockPos())) return false;
        var previous=nest;
        nest = GlobalPos.of(entity.level().dimension(), value.getBlockPos()); nestIdentity = value.identity(); den = null;
        if(!nest.equals(previous))GameplayLog.event(entity,"house","home chosen old={} home={} identity={}",previous,nest,nestIdentity);
        lostTicks = 0; refuge = null; entity.setPersistenceRequired(); return true;
    }
    /** A newcomer knows the hidden corner it came to, but has no nest until it brings its first lint. */
    public void foundAt(HouseholdEcology.Den corner) {
        nest = null; nestIdentity = null; den = corner; lostTicks = 0; entity.setPersistenceRequired(); stop();
    }
    public HouseholdEcology.Den den() { return den; }
    /** Neither a nest nor a corner to settle in (for example outdoors): the ordinary idle wandering applies. */
    public boolean homeless() { return nest == null && den == null; }
    private BlockPos entranceCell() {
        var value = nest();
        if (value != null) return value.entrance();
        return den != null ? den.site().relative(den.entrance()) : null;
    }
    private boolean founding() { return nest() == null && den != null; }
    /** Where this resident rests: its nest entrance, or the entrance of the corner it has settled in. */
    public BlockPos homeStand() {
        var value = nest();
        if (value != null) return value.usable(entity) ? value.entrance() : null;
        return den != null ? den.site().relative(den.entrance()) : null;
    }
    public boolean active() { return active; }
    public boolean sleeping() { return active && sleepTicks >= 20 && (phase == Phase.REST && physicallyInside() || phase == Phase.HIDE && denRest); }
    /** Settling into a rest inside the nest or corner before eyes close (sleep ticks 1..19). */
    public boolean enteringSleep() { return active && sleepTicks > 0 && sleepTicks < 20 && (phase == Phase.REST && physicallyInside() || phase == Phase.HIDE && denRest); }
    public boolean wantsCrawl() {
        return active && interaction == 0 && (phase == Phase.ENTER || phase == Phase.LEAVE || phase == Phase.LIFT || phase == Phase.RETURN || phase == Phase.RETURN_EXIT
                || phase == Phase.APPROACH && nest() != null
                && entity.distanceToSqr(Vec3.atBottomCenterOf(nest().entrance())) < 2.25
                || carrying().isEmpty() && sourceAvailable() && entity.distanceToSqr(sourcePosition()) < .36);
    }
    private boolean physicallyInside() {
        var value = nest();
        if (value == null) return false;
        var local = value.toLocal(entity.position());
        return entity.onGround() && entity.blockPosition().equals(value.getBlockPos())
                && local.y >= 0 && local.y < .3 && Math.abs(local.x - .5) < .3 && local.z > .02 && local.z < .82;
    }
    public boolean mustExit() {
        if (!entity.isAlive() || entity.inert() || entity.isPassenger()
                || entity.isCommandPlaying() || entity.operations().active()) return false;
        var value = nest(); if (value == null) return false;
        if (exitBlocked != null && exitBlocked.equals(blockedExit(value))) return false;
        if (exiting) return entity.distanceToSqr(Vec3.atBottomCenterOf(value.entrance())) >= .04;
        return entity.blockPosition().equals(value.getBlockPos())
                && (entity.isPanicking() || entity.isOnFire() || entity.isInWaterOrBubble()
                || !active && startledTicks == 0 && !entity.life().isSleeping() && entity.life().mealTicks() == 0);
    }
    public void tickExit() {
        var value = nest(); if (value == null) return;
        if (!exiting) { movement.stop(); exiting = true; exitBlocked = null; }
        var exit = value.toLocal(entity.position()).z > .16
                ? value.localPosition(.5, 0, .12) : Vec3.atBottomCenterOf(value.entrance());
        if (!exitMovement.moveTo(exit, 1.15)) {
            // The way out is blocked: it stays in until something real changes (it is moved, the entrance or the bodies in it change).
            exitBlocked = blockedExit(value);
            GameplayLog.event(entity, "house", "exit_failed nest exit blocked home={} exit={}", nest, exit);
            stopExit();
        }
    }
    private BlockedExit blockedExit(HouseNestBlockEntity value) {
        var entrance = value.entrance();
        long crowd = 0;
        for (var other : entity.level().getEntitiesOfClass(YukkuriEntity.class, new AABB(entrance).inflate(.5), o -> o != entity && o.isAlive()))
            crowd += other.getId() * 31L + 1;
        return new BlockedExit(entity.blockPosition(), entity.level().getBlockState(entrance), crowd);
    }
    public void stopExit() { exitMovement.stop(); exiting = false; }

    // ------------------------------------------------------------------------------------------------ observable state
    public String activity() {
        if (interaction > 0) return interaction == 1 ? Behaviors.HOUSE_PICKUP : Behaviors.HOUSE_DEPOSIT;
        return switch (phase) {
            case APPROACH -> tending ? Behaviors.HOUSE_TEND : lifting ? Behaviors.HOUSE_CARRY : Behaviors.HOUSE_HIDE;
            case ENTER -> Behaviors.HOUSE_ENTER;
            case REST -> sleeping() ? Behaviors.HOUSE_SLEEP : Behaviors.HOUSE_HIDE;
            case LEAVE -> Behaviors.HOUSE_EXIT;
            case PEEK -> Behaviors.HOUSE_PEEK;
            case TEND, LIFT -> Behaviors.HOUSE_TEND;
            case RETURN, RETURN_EXIT -> Behaviors.HOUSE_CARRY;
            case LISTEN -> Behaviors.HOUSE_LISTEN;
            case STARTLED -> Behaviors.HOUSE_STARTLED;
            case SEARCH -> Behaviors.HOUSE_SEARCH_HOME;
            case SCOUT -> Behaviors.HOUSE_SCAVENGE;
            case SNIFF -> Behaviors.HOUSE_SNIFF;
            case HIDE -> Behaviors.HOUSE_HIDE;
            case SHAPE -> Behaviors.HOUSE_SHAPE;
            default -> carrying().isEmpty() ? Behaviors.HOUSE_SCAVENGE : Behaviors.HOUSE_CARRY;
        };
    }
    /** Short machine-readable stage, for the operator tools and the saved entity data. */
    public String stage() {
        var relocation = relocation();
        if (!active) return relocation == null ? sleeping() ? "sleep" : "idle" : "clutch_" + relocation.phase().name().toLowerCase(Locale.ROOT);
        if (interaction > 0) return switch (interaction) { case 1 -> "pickup"; case 2 -> founding() ? "found_nest" : "deposit"; case 7 -> "nibble"; case 4 -> "place_egg"; case 6 -> "return_egg"; default -> "contact"; };
        if (relocation != null) {
            if (relocation.handoff()) return "clutch_handoff";
            if (relocation.rollbackHandoff()) return "clutch_return_handoff";
            if (relocation.rollback()) return carrying().isEmpty() ? "recover_clutch" : "return_egg";
            return carrying().isEmpty() ? "to_clutch" : "carry_egg";
        }
        return switch (phase) {
            case NONE -> feeding ? "feed" : !carrying().isEmpty() ? "carry" : sourceAvailable() ? "to_source" : foodAvailable() ? "to_food" : "outing";
            case APPROACH -> hurry ? "hide_home" : "to_nest";
            case HIDE -> denRest ? "den_rest" : "hide";
            default -> phase.name().toLowerCase(Locale.ROOT);
        };
    }
    public String describe() {
        return "stage=" + stage() + " nest=" + (nest == null ? "-" : nest.pos().toShortString()) + " den=" + (den == null ? "-" : den.site().toShortString())
                + " carry=" + (carrying().isEmpty() ? "-" : carrying().getHoverName().getString()) + " human=" + Math.round(humanDistance * 10) / 10.0
                + " relocation=" + (relocation() == null ? "-" : relocation().status()) + " stats=" + statsText();
    }
    private String statsText() {
        var text = new StringBuilder();
        for (var stat : Stat.values()) if (stats[stat.ordinal()] > 0) text.append(stat.name().toLowerCase(Locale.ROOT)).append('=').append(stats[stat.ordinal()]).append(',');
        return text.isEmpty() ? "-" : text.substring(0, text.length() - 1);
    }
    private void count(Stat stat) { stats[stat.ordinal()]++; }

    // ------------------------------------------------------------------------------------------------ passive tick
    public void tick() { EcologyRoutines.tick(this); }
    @Override public boolean supportsPassiveTick() {
        return !entity.level().isClientSide && EcologyRoutines.house(entity);
    }
    @Override public void passiveTick() {
        if (entity.inert()) return;
        if (wait > 0) wait--;
        if (careWait > 0) careWait--;
        if (startledTicks > 0) startledTicks--;
        if (lostTicks > 0) lostTicks--;
        carryAge = carrying().isEmpty() ? 0 : carryAge + 1;
        // An abandoned carry (interrupted trips, nest lost or full) ends on the floor, never in limbo inside the mouth.
        if (carryAge > CARRY_LIMIT && !active && entity.isAlive()) { carryAge = 0; dropCarrying(); }
        if (entity.isPanicking() || entity.isOnFire() || entity.isInWaterOrBubble()) { stop(); return; }
        if (entity.tickCount % 10 == 0) senseHumans();
        look();
        if (entity.tickCount % 100 != 0) return;
        // Unloaded and other-dimension homes are memories, not evidence of destruction.
        if (nest != null && (!nest.dimension().equals(entity.level().dimension()) || !entity.level().hasChunkAt(nest.pos()))) return;
        var value = nest();
        if (value != null) {
            if (nestIdentity == null) nestIdentity = value.identity(); // Upgrade old coordinate-only saves.
            // A blocked entrance is not a destroyed home. Keep its identity and retry later.
            if (entity.life().covered(value.entrance())) return;
            // A roofless home still owns its inventory, but residents may find another shelter.
            lostTicks = Math.max(lostTicks, 200);
        }
        if (nest != null && value == null) disturb(true);
        if (den != null && !denValid()) den = null;
        if (nest == null) {
            HouseNestBlockEntity best = null; double score = Double.MAX_VALUE;
            for (BlockPos pos : BlockPos.betweenClosed(entity.blockPosition().offset(-8, -1, -8), entity.blockPosition().offset(8, 1, 8))) {
                if (!entity.level().hasChunkAt(pos) || !(entity.level().getBlockEntity(pos) instanceof HouseNestBlockEntity candidate)
                        || !candidate.usable(entity) || candidate.disturbedTicks() > 0
                        || HouseholdProtection.protectedAt((ServerLevel)entity.level(),pos)) continue;
                double candidateScore = entity.distanceToSqr(Vec3.atBottomCenterOf(candidate.entrance())) - (candidate.built() ? 4 : 0);
                if (candidateScore < score && entity.life().reachable(candidate.entrance(), false)) { best = candidate; score = candidateScore; }
            }
            if (best != null && choose(best)) { stop(); wait = 0; Performances.play(entity, "fear.house_arrival", Facts.of("house_arrival")); }
            else if (den == null && available()) seekDen();
        }
    }
    /** A homeless resident picks a hidden corner of its own room (walls on at least two sides) as the place to found a nest. */
    private void seekDen() {
        if (!(entity.level() instanceof ServerLevel level) || entity.tickCount < denCheckAt) return;
        denCheckAt = entity.tickCount + 400;
        for (var candidate : HouseholdEcology.dens(level, entity.blockPosition(), 10))
            if (entity.life().reachable(candidate.site().relative(candidate.entrance()), false)) {
                den = candidate; GameplayLog.event(entity,"house","corner chosen site={}",candidate.site());
                return;
            }
    }
    private boolean denValid() {
        return den != null && entity.level().hasChunkAt(den.site()) && entity.level().isEmptyBlock(den.site())
                && SupplyPiles.supported(entity.level(), den.site());
    }
    /** People: nearest player or villager that can see this resident (a crouching person counts as farther away). */
    private void senseHumans() {
        double best = 99;
        for (var player : entity.level().players()) {
            if (player.isSpectator() || player instanceof FakePlayer) continue;
            double distance = Math.sqrt(entity.distanceToSqr(player));
            if (distance > 12) continue;
            if (distance > 1.5 && !seenBy(player)) distance += 6;
            if (player.isCrouching()) distance *= 1.9;
            best = Math.min(best, distance);
        }
        for (var villager : entity.level().getEntitiesOfClass(Villager.class, entity.getBoundingBox().inflate(8), Villager::isAlive)) {
            double distance = Math.sqrt(entity.distanceToSqr(villager));
            if (distance > 1.5 && !seenBy(villager)) distance += 6;
            best = Math.min(best, distance);
        }
        humanDistance = best;
    }
    /** A tiny resident sees (and is seen by) a person if any of feet, waist or eyes is in the clear from its own height. */
    private boolean seenBy(Entity human) {
        var from = entity.position().add(0, .12, 0);
        for (double height : new double[]{.2, .9, human.getEyeHeight()}) {
            var to = human.position().add(0, height, 0);
            if (entity.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity)).getType() == HitResult.Type.MISS) return true;
        }
        return false;
    }
    public double humanDistance() { return humanDistance; }
    private boolean humanTooClose() { return humanDistance < SHY; }

    private boolean available() {
        return EcologyRoutines.house(entity) && entity.isAlive() && !entity.inert() && !entity.isPassenger()
                && !entity.isPanicking() && !entity.isCommandPlaying() && !entity.operations().active()
                && !entity.isInWaterOrBubble() && !entity.isOnFire() && entity.life().mealTicks() == 0
                && entity.life().drugSleep() == 0 && entity.life().sprayDelay() == 0
                && entity.life().wetness() <= 40 && !entity.family().awaitingLanding()
                && (entity.family().adult() || entity.tickCount >= 40);
    }
    private boolean mayTransfer() { return EventHooks.canEntityGrief((ServerLevel) entity.level(), entity); }
    /** A parent without an in-flight egg yields the migration route to urgent eating; its persisted itinerary remains intact. */
    private boolean urgentMeal() { return carrying().isEmpty() && entity.life().nutrition() < 30 && entity.life().canEat(); }
    private boolean daytime() { return !entity.level().isNight(); }
    /**
     * Working hours: all night, and by day only for a rested adult when nobody is around. A person close by always keeps
     * a resident indoors, so they appear when people do not notice them.
     */
    private boolean outingAllowed() {
        if (!entity.family().adult() || humanDistance < SHY + .5) return false;
        // Hunger sends a resident out whatever the hour, as long as it has the strength.
        if (entity.life().nutrition() < 45 && entity.life().energy() >= 25) return true;
        return entity.life().energy() >= 35 && (!daytime() || entity.life().energy() >= 70 && humanDistance >= QUIET);
    }
    private boolean needsTending(HouseNestBlockEntity value) {
        return entity.family().adult() && value.built() && careWait == 0 && (value.eggs() > 0 && value.careTicks() < 120 && broods(value) || value.dirt() >= 3 && value.canClean())
                && entity.life().nutrition() >= 40 && entity.life().energy() >= 25;
    }
    /** Eggs only warm while a parent sits with them: one parent broods (the one with the lowest id that is fit), the other forages. */
    private boolean broods(HouseNestBlockEntity value) {
        if (!entity.family().adult() || value.food() <= 0 || value.dirt() >= 6 || value.disturbedTicks() > 0) return false;
        for (var other : entity.level().getEntitiesOfClass(YukkuriEntity.class, new AABB(value.getBlockPos()).inflate(6),
                e -> e != entity && e.isAlive() && EcologyRoutines.house(e) && e.family().adult() && value.getBlockPos().equals(e.house().nestPosition())
                        && e.life().nutrition() >= 40 && e.life().energy() >= 25))
            if (other.getUUID().compareTo(entity.getUUID()) < 0) return false;
        return true;
    }
    /** The brooding parent stays with the eggs while the clutch is fed and clean and it is itself fed and rested. */
    private boolean keepsBrooding(HouseNestBlockEntity value) {
        return value.eggs() > 0 && broods(value) && entity.life().nutrition() >= 40 && entity.life().energy() >= 25;
    }
    /** The nest still wants lint or crumbs (the founder's missing nest wants lint first). */
    private boolean wantsMaterials(HouseNestBlockEntity value) {
        return value == null ? den != null : !value.built() || value.food() < HouseNestBlockEntity.FOOD_GOAL;
    }
    /** Adult scouting is allowed until it fails on the current origin and hunger reach. */
    private boolean scoutAllowed() { return entity.family().adult() && !scoutAttempts.excluded("scout", scoutFact()); }
    private BlockPos scoutOrigin() {
        return nestPosition() != null ? nestPosition() : den != null ? den.site() : entity.blockPosition();
    }
    private WorldSignature scoutFact() {
        return WorldSignature.of(Vec3.atBottomCenterOf(scoutOrigin()), new Vec3(hungerReach(SCOUT_RADIUS), hungry() ? 1 : 0, 0), Set.of());
    }
    private void scoutFail(Reason reason, String detail) {
        scoutAttempts.fail("scout", reason, 0, scoutFact());
        GameplayLog.limited(entity, "house", "scout_failed", 200, "scout failed reason={} detail={} origin={} reach={}",
                reason, detail, scoutOrigin(), hungerReach(SCOUT_RADIUS));
        stop();
        failed = true;
        wait = 60;
    }
    private boolean hungry() { return entity.life().nutrition() < HungerDrive.URGENT && entity.life().canEat(); }
    private int hungerReach(int radius) { return (int)Math.round(radius * HungerDrive.reachScale(entity.life().nutrition())); }

    // ------------------------------------------------------------------------------------------------ planning
    /** The routine is running or has a step planned: the ordinary life leaves the errands of the day to it. Reads only. */
    public boolean routineDue() {
        return available() && !entity.family().active() && offered();
    }
    private boolean plan() {
        if (!available()) return false;
        deferred.clear(); settling = false;
        wait = 20;
        if (startledTicks > 0) return propose(Phase.STARTLED);
        var value = nest();
        boolean grief = mayTransfer();
        // Hunger overrides the schedule, including before a stray has found its first nest.
        if (entity.life().nutrition() < 30 && entity.life().canEat() && grief && entity.life().seeksFood(SupplyPiles.crumbUnit())) {
            var relocation = value == null ? null : value.relocation();
            // A real egg already in this parent's mouth reaches its booked destination before eating; all other
            // migration work waits for the urgent meal without discarding its source-owned itinerary.
            if (relocation != null && relocation.carrying() && relocation.ownedBy(entity.getUUID())
                    && HouseEggs.ticket((ServerLevel)entity.level(),held(),relocation.carryingRef())) return propose(Phase.NONE);
            if (!held().isEmpty() && !SupplyPiles.crumb(held())) settle();
            if (held().isEmpty() && value != null && value.usable(entity) && value.food() > 0) return propose(Phase.NONE);
            feeding = true;
            if (SupplyPiles.crumb(held())) return propose(Phase.NONE);
            // Real food on the floor first (a person dropped it); the leftovers in the piles second.
            findFood();
            if (foodAvailable()) return propose(Phase.NONE);
            findSource(value);
            if (sourceAvailable()) return propose(Phase.NONE);
            feeding = false;
            // No food in the nest and none in reach: a hungry resident goes out and looks farther rather than lying in its nest.
            // A resident with no nest of its own keeps its own plan without one (a den's corner, or nothing to fetch).
            if (value != null && value.usable(entity) && outingAllowed() && scoutAllowed()) {
                later(() -> Performances.play(entity, "sad.house_hungry", Facts.of("hungry_empty_nest")));
                clearSource();
                if (physicallyInside()) return propose(Phase.LEAVE);
                scoutTarget = null; return propose(Phase.SCOUT);
            }
        }
        if (value == null) return planWithoutNest(grief);
        // A recorded transfer remains recoverable while its source has a temporary roof or entrance problem.
        if (grief && value.relocation() != null && relocationPlan(value)) return propose(Phase.NONE);
        if (!value.usable(entity)) return planWithoutNest(grief);
        if (value.disturbedTicks() > 0) return propose(physicallyInside() ? Phase.LEAVE : Phase.SEARCH);
        // A source nest owns its full-clutch itinerary.  Resume it only after urgent hunger and immediate refuge work.
        if (grief && relocationPlan(value)) return propose(Phase.NONE);
        if (held().is(ModItems.HOUSE_EGG.get())) settle(this::returnEgg);
        if (!held().isEmpty() && grief) {
            if (wantedResource(value, held())) return propose(Phase.NONE);
            settle(); // Retry only when planning again; a full store must not prevent rest.
        }
        if (entity.life().canEat() && entity.life().nutrition() < 65 && value.food() > 0 && grief) return propose(Phase.NONE);
        if (entity.life().nutrition() < 30) return false;
        tending = needsTending(value);
        if (tending) return enterHome();
        // Somebody is right there: go in and keep still.
        if (!physicallyInside() && humanTooClose()) { later(() -> count(Stat.HIDDEN)); hideUntil = entity.tickCount + 120; hurry = true; return enterHome(); }
        // Young ones look out for a moment now and then.
        if (physicallyInside() && !entity.family().adult() && entity.life().energy() >= 60 && humanDistance >= QUIET && entity.tickCount >= peekAt) {
            later(() -> peekAt = entity.tickCount + 1200);
            return propose(Phase.LEAVE);
        }
        if (outingAllowed()) {
            if (held().isEmpty() && grief) {
                findSource(value);
                if (sourceAvailable() || wantsMaterials(value) && scoutAllowed()) {
                    // Everything starts at the door: leave the nest first, then look about.
                    if (physicallyInside()) { clearSource(); return propose(Phase.LEAVE); }
                    if (sourceAvailable()) return propose(Phase.NONE);
                    scoutTarget = null; return propose(Phase.SCOUT);
                }
            }
            if (!physicallyInside() && entity.distanceToSqr(Vec3.atBottomCenterOf(value.entrance())) > 4) return enterHome();
        }
        return enterHome();
    }
    /** A resident without a usable nest: found one at its corner, or wait where it rests. */
    private boolean planWithoutNest(boolean grief) {
        if (den != null && denValid()) {
            if (outingAllowed() && grief) {
                if (!held().isEmpty()) {
                    if (SupplyPiles.lint(held())) return propose(Phase.NONE);
                    settle();
                }
                findSource(null);
                if (sourceAvailable()) return propose(Phase.NONE);
                if (scoutAllowed()) { scoutTarget = null; return propose(Phase.SCOUT); }
            }
            return holdAtDen(); // nothing to fetch: sleep in its corner until the next round
        }
        if (lostTicks > 0 && entity.life().nutrition() >= 30 && entity.life().energy() >= 25) return propose(Phase.SEARCH);
        // A carried item must remain real even when no reachable replacement home exists.
        if (nest == null && !held().isEmpty()) settle();
        return false;
    }
    /** A newcomer that has nothing to do rests in its corner, where it will found its nest. */
    private boolean holdAtDen() {
        denRest = true; hideUntil = 0; hurry = false; sleepTicks = 0;
        return propose(Phase.HIDE);
    }
    private boolean wantedResource(HouseNestBlockEntity value, ItemStack item) {
        if (feeding) return SupplyPiles.crumb(item);
        if (item.is(ModItems.HOUSE_EGG.get())) return value != null && value.relocation() != null;
        if (SupplyPiles.crumb(item)) return value != null && value.food() < HouseNestBlockEntity.FOOD_GOAL;
        if (SupplyPiles.lint(item)) return value == null ? den != null : !value.built();
        return false;
    }
    private boolean wantedResource(HouseNestBlockEntity value, SupplyPileBlockEntity pile) {
        if (feeding) return pile.crumb();
        if (pile.crumb()) return value != null && value.food() < HouseNestBlockEntity.FOOD_GOAL;
        if (pile.lint()) return value == null ? den != null : !value.built();
        return false;
    }
    private record Source(SupplyPileBlockEntity pile, BlockPos pos, double distance) {}
    private void findSource(HouseNestBlockEntity value) { locate(value, hungerReach(LOCATE_RADIUS)); }
    private void locate(HouseNestBlockEntity value, int radius) {
        radius = TravelRange.search(entity, radius);
        clearSource(); var candidates = new ArrayList<Source>();
        // Inspect real pile entries only in loaded chunks within the travel radius.
        for (var pile : new SupplyPileView((ServerLevel)entity.level()).nearby(entity.blockPosition(), radius, 1))
            if (wantedResource(value, pile))
                candidates.add(new Source(pile, pile.getBlockPos(), entity.distanceToSqr(pile.pickupPosition())));
        candidates.sort(Comparator.comparingDouble(Source::distance).thenComparingLong(source -> source.pos().asLong()));
        if (candidates.isEmpty()) { sourceCursor = 0; return; }
        int start = Math.floorMod(sourceCursor, candidates.size()), attempts = Math.min(MAX_SOURCE_PATH_CHECKS, candidates.size());
        for (int i = 0; i < attempts; i++) {
            var candidate = candidates.get((start + i) % candidates.size());
            if (!entity.life().reachable(candidate.pos(), false)) continue;
            supplyTarget = candidate.pile(); sourceCursor = 0; return;
        }
        // Unreachable nearer piles cannot hide later candidates forever, or trigger unlimited path searches.
        sourceCursor = (start + attempts) % candidates.size();
    }
    private boolean sourceAvailable() {
        // Keep the actual block entity reference: removal or replacement must cancel an in-flight pickup.
        return supplyTarget != null && !supplyTarget.isRemoved() && entity.level().hasChunkAt(supplyTarget.getBlockPos())
                && entity.level().getBlockEntity(supplyTarget.getBlockPos()) == supplyTarget && supplyTarget.count() > 0;
    }
    private ItemStack sourceContents() { return supplyTarget.contents(); }
    private boolean wantedSource(HouseNestBlockEntity value) { return wantedResource(value, supplyTarget); }
    private Vec3 sourcePosition() { return supplyTarget.pickupPosition(); }
    private boolean canSeeSource() {
        var hit = entity.level().clip(new ClipContext(entity.getEyePosition(), sourcePosition(),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(supplyTarget.getBlockPos());
    }
    private ItemStack takeSource() { return supplyTarget.takeOne(); }
    private void clearSource() { supplyTarget = null; foodTarget = null; itemStand.clear(); }
    /** The best real food portion within the hunger-driven reach: plain food only (no grass or droppings), taste first, then nearness. */
    private void findFood() {
        clearSource();
        int radius = TravelRange.search(entity, hungerReach(LOCATE_RADIUS));
        var items = entity.level().getEntitiesOfClass(ItemEntity.class, entity.getBoundingBox().inflate(radius), item ->
                item.isAlive() && !item.hasPickUpDelay() && FoodTaste.rank(item.getItem()) == 0 && entity.life().seeksFood(item.getItem()));
        items.sort(Comparator.comparingDouble(entity::distanceToSqr));
        int checks = 0;
        for (var item : items) {
            if (checks++ >= MAX_SOURCE_PATH_CHECKS) break;
            if (!(entity.level() instanceof ServerLevel level) || HouseholdProtection.protectedAt(level, item.blockPosition())) continue;
            if (entity.life().reachable(item.blockPosition(), false)) { foodTarget = item; return; }
        }
    }
    private boolean foodAvailable() {
        return foodTarget != null && foodTarget.isAlive() && !foodTarget.isRemoved() && !foodTarget.getItem().isEmpty()
                && foodTarget.level() == entity.level();
    }
    private boolean enterHome() {
        // A resident already asleep inside keeps its sleep: only a step that leaves the bed resets it.
        if (tending || !physicallyInside()) { restPosition = null; sleepTicks = 0; rested = false; }
        return propose(physicallyInside() ? tending ? Phase.TEND : Phase.REST : Phase.APPROACH);
    }
    private boolean propose(Phase next) { planned = next; return true; }
    /** What the plan sees the mouth hold: nothing once a drop or egg return is booked for the start. */
    private ItemStack held() { return settling ? ItemStack.EMPTY : carrying(); }
    /** Books the plan's own work on the mouth (set down, return the egg) for the start, and plans on as if it were done. */
    private void settle() { settle(this::dropCarrying); }
    private void settle(Runnable work) { settling = true; later(work); }
    /** Work booked while planning waits for the start; a running routine's own steps do it at once. */
    private void later(Runnable work) { book(() -> { work.run(); return true; }); }
    /** Work that can be refused when it is done (the nest's booking): while planning it is only kept, so the start answers for it. */
    private boolean book(BooleanSupplier work) {
        if (active) return work.getAsBoolean();
        deferred.add(work);
        return true;
    }
    /** The clock's look: plans the routine's next step from what the body can see (a read of the world, no work on the mouth or the eggs). */
    private void look() {
        if (planned != null && (--planTtl <= 0 || !available())) forgetPlan();
        if (active || planned != null || wait > 0) return;
        if (plan()) planTtl = PLAN_TTL; else forgetPlan();
    }
    private void forgetPlan() {
        planned = null; deferred.clear(); settling = false;
        clearSource(); tending = feeding = hurry = denRest = false; scoutTarget = null;
    }
    /** Whether the routine has a step to offer: running, or planned by the clock. Reads only. */
    public boolean offered() { return active || planned != null; }
    /** Whether the routine's body may be chosen to work at all right now. */
    public boolean eligible() { return available(); }
    /** The routine is hunting food or an urgent meal: it is offered harder than the rest of the day's rounds. */
    public boolean urgent() { return feeding || startledTicks > 0; }
    /** The routine's one offer while it has a step planned or running. */
    public List<Desire> offers() {
        if (!offered()) return List.of();
        var step = active ? phase : planned;
        Object world = step == Phase.SCOUT || step == Phase.SNIFF ? scoutFact() : List.of(step, entity.blockPosition());
        return List.of(Desire.offer(DOMAIN, "routine", null, DriveWeights.of(DOMAIN, urgent() ? "routine_urgent" : "routine", urgent() ? 72 : 60), 0,
                Tier.ORDINARY, () -> world, () -> "house phase=" + step));
    }
    /** One tick of the running routine. */
    public ExecutorGate.Step stepGoal() {
        tickGoal();
        return active ? ExecutorGate.Step.RUNNING : failed ? ExecutorGate.Step.FAILED : ExecutorGate.Step.DONE;
    }
    /** The chosen plan starts: its booked work on the mouth and the eggs is done now. */
    public boolean begin() {
        if (active) return true;
        if (planned == null || !available()) return false;
        var step = planned; var work = List.copyOf(deferred);
        forgetPlanKeepingTargets();
        for (var booked : work) if (!booked.getAsBoolean()) { forgetPlan(); wait = Math.max(wait, 40); return false; }
        active = true; failed = false; phase(step);
        return true;
    }
    private void forgetPlanKeepingTargets() { planned = null; deferred.clear(); settling = false; }
    private void phase(Phase next) { movement.stop(); phase = next; ticks = 0; crossedEntrance = false; if (next == Phase.TEND) careContact = false; }
    public boolean canContinue() {
        if (!active || !available()) return false;
        if (phase == Phase.STARTLED || phase == Phase.SEARCH) return ticks < 160;
        if (phase == Phase.SCOUT) return entranceCell() != null;
        if (phase == Phase.SNIFF || phase == Phase.SHAPE) return ticks < 80;
        if (phase == Phase.HIDE) return ticks < (denRest ? 900 : 600);
        if (feeding) return ticks < travelLimit() && (sourceAvailable() || foodAvailable() || SupplyPiles.crumb(carrying()));
        if (relocation() != null && !urgentMeal()) return ticks < travelLimit();
        if (homeStand() == null) return false;
        if (phase == Phase.REST) return true;
        return ticks < travelLimit();
    }
    private int travelLimit() { return Math.max(400, (int)Math.ceil(1200 / Math.max(.25, entity.getScale() * entity.growthScale()))); }

    // ------------------------------------------------------------------------------------------------ the goal
    public void tickGoal() {
        if (!canContinue()) { stop(); return; }
        ticks++; var value = nest();
        if (phase == Phase.STARTLED) {
            entity.getNavigation().stop();
            if (startledTicks == 0) phase(value != null && physicallyInside() ? Phase.LEAVE : Phase.SEARCH);
            return;
        }
        if (phase == Phase.SEARCH) { seekRefuge(); return; }
        if (value == null && phase != Phase.NONE && phase != Phase.SCOUT && phase != Phase.SNIFF && phase != Phase.HIDE && phase != Phase.SHAPE) { stop(); return; }
        // Outside the nest, a person walking up sends the resident home at once.
        if (entity.tickCount % 5 == 0 && interaction == 0 && humanTooClose()
                && (phase == Phase.NONE || phase == Phase.SCOUT || phase == Phase.SNIFF || phase == Phase.PEEK || phase == Phase.SHAPE)) {
            hide(value); return;
        }
        // Reaching urgent hunger before picking up an egg gives the ordinary food route this tick; an actual ticket never changes hands here.
        if (value != null && value.relocation() != null && urgentMeal() && interaction == 0 && phase != Phase.NONE) phase(Phase.NONE);
        if (interaction > 0) { tickInteraction(value); return; }
        if (ticks % 20 == 10 && !carrying().isEmpty() && SupplyPiles.lint(carrying()))
            Sneeze.consider(entity, SneezeRules.Trigger.DUST, 0.45);
        if (phase != Phase.NONE) { tickPhase(value); return; }
        tickOuting(value);
    }
    private void hide(HouseNestBlockEntity value) {
        count(Stat.HIDDEN); movement.stop(); entity.getNavigation().stop();
        hideUntil = entity.tickCount + 120; hurry = true; scoutTarget = null; clearSource();
        Performances.play(entity, "fear.house_hide", Facts.of("")); // a person walking up makes no noise: face only (house_startled is the cleaning noise)
        if (value != null && value.usable(entity)) { tending = false; restPosition = null; sleepTicks = 0; phase(Phase.APPROACH); }
        else { denRest = false; phase(Phase.HIDE); }
    }
    private void tickOuting(HouseNestBlockEntity value) {
        if (value != null && value.relocation() != null && !urgentMeal()) { tickRelocate(value); return; }
        if (feeding && SupplyPiles.crumb(carrying())) {
            if (entity.life().beginCarriedMeal(Purpose.HOUSE)) count(Stat.ATE);
            stop(); return;
        }
        // Every outing crosses the remembered entrance before choosing an external path.
        if (value != null && entity.blockPosition().equals(value.getBlockPos())) {
            phase(Phase.LEAVE); tickPhase(value); return;
        }
        var entrance = entranceCell();
        if (!feeding && !carrying().isEmpty() && entrance != null && wantedResource(value, carrying())) {
            Vec3 spot = Vec3.atBottomCenterOf(entrance);
            if (inReach(spot) && canSeeContact(spot)) beginInteraction(2, spot);
            else approach(spot);
        } else if (value != null && entity.life().canEat() && entity.life().nutrition() < 65 && value.food() > 0 && mayTransfer()
                && entity.life().seeksFood(SupplyPiles.crumbUnit())) {
            Vec3 spot = Vec3.atBottomCenterOf(value.entrance());
            if (inReach(spot) && canSeeContact(spot)) {
                ItemStack food = value.takeFood();
                if (!food.isEmpty() && !entity.life().beginMeal(food, null, false)) value.deposit(food);
                else if (!food.isEmpty()) count(Stat.ATE);
                stop();
            } else approach(spot);
        } else if (sourceAvailable()) {
            if (!wantedSource(value) || !mayTransfer()) { stop(); return; }
            if (inSourceStand(sourcePosition()) && canSeeSource()) beginInteraction(1, sourcePosition());
            else approachSource(sourcePosition());
        } else if (foodAvailable()) {
            if (!feeding || !mayTransfer() || !entity.life().seeksFood(foodTarget.getItem())) { stop(); return; }
            var spot = foodTarget.position();
            if (inSourceStand(spot) && canSeeContact(spot)) beginInteraction(7, spot);
            else approachSource(spot);
        } else stop();
    }
    private Vec3 restingPlace(HouseNestBlockEntity value) {
        if (restPosition == null) {
            var residents = entity.level().getEntitiesOfClass(YukkuriEntity.class, new AABB(value.getBlockPos()).inflate(2),
                    other -> other != entity && other.isAlive() && other.house().nest() == value);
            // Reserve the back bed first so a sleeper at the entrance cannot block the next arrival.
            // Keep maximum-size (.324 wide) adults clear of both each other and the egg bed.
            Vec3 back = value.localPosition(.32, .025, .69);
            boolean backReserved = residents.stream().anyMatch(other -> other.house().restPosition != null
                    && other.house().restPosition.distanceToSqr(back) < .01);
            restPosition = backReserved ? value.localPosition(.32, .025, .31) : back;
        }
        return restPosition;
    }
    private void tickPhase(HouseNestBlockEntity value) {
        Vec3 outside = value == null ? null : Vec3.atBottomCenterOf(value.entrance());
        switch (phase) {
            case APPROACH -> {
                double distance = entity.distanceToSqr(outside);
                // Reach the accessible side of the corner before moving diagonally to the bedding.
                if (distance < .03 && entity.onGround()) phase(Phase.ENTER);
                else route(outside, hurry ? 1.25 : .8);
            }
            case ENTER -> {
                Vec3 threshold = value.localPosition(.5, 0, .12);
                if (!crossedEntrance) {
                    if (entity.distanceToSqr(threshold) < .0025) { crossedEntrance = true; movement.stop(); }
                    else { route(threshold, hurry ? .9 : .65); return; }
                }
                Vec3 inside = restingPlace(value);
                if (entity.distanceToSqr(inside) < .0025 && entity.onGround()) {
                    entity.getNavigation().stop(); hurry = false; phase(tending ? Phase.TEND : lifting ? Phase.LIFT : Phase.REST);
                } else route(inside, hurry ? .9 : .65);
            }
            case REST -> {
                entity.getNavigation().stop();
                if (!physicallyInside() || value.disturbedTicks() > 0) { finishRest(); phase(Phase.LEAVE); return; }
                if (needsTending(value)) { finishRest(); tending = true; phase(Phase.TEND); return; }
                if (sleepTicks >= entity.life().sleepDuration() && entity.tickCount >= restCheckAt) {
                    restCheckAt = entity.tickCount + 100;
                    // The same plan the clock makes: a resident rested and settled in its bed stays; any other step ends the sleep.
                    if (entity.tickCount >= hideUntil && plan() && planned != Phase.REST) {
                        var next = planned; forgetPlanKeepingTargets();
                        finishRest(); phase(next); return;
                    }
                    forgetPlanKeepingTargets();
                }
                if (sleepTicks >= 20 || entity.life().mayLieDown()) sleepTicks++;
                else sleepTicks = 0;
                if (sleepTicks == 20) {
                    entity.speak("sleep");
                    GameplayLog.event(entity,"sleep","begin source=house home={} energy={} nutrition={}",nest,entity.life().energy(),entity.life().nutrition());
                }
                if (sleepTicks >= 20) entity.life().restInHouse();
                if (sleepTicks >= entity.life().sleepDuration()) {
                    rested = true;
                    if(entity.life().energy() >= 95) { stop(); wait=120; return; }
                }
            }
            case TEND, LISTEN -> {
                if (!physicallyInside() || value.eggs() == 0 && value.dirt() == 0 && !careContact || value.disturbedTicks() > 0) {
                    careWait = 100; tending = false; phase(Phase.LEAVE); return;
                }
                entity.getNavigation().stop(); contactTarget = value.eggPosition(0); faceContact();
                if (phase == Phase.TEND && ticks == 26) {
                    careContact = value.tend(entity); careWait = careContact ? 120 : 100;
                    if (careContact) count(Stat.TENDED);
                }
                if (phase == Phase.TEND && ticks >= 40) {
                    if (careContact && value.eggs() > 0) { phase(Phase.LISTEN); if (value.progress() >= .75f) Performances.play(entity, "joy.listen_house", Facts.of("house_listen")); }
                    else { tending = false; phase(daytime() || !outingAllowed() ? Phase.REST : Phase.LEAVE); }
                } else if (phase == Phase.LISTEN && ticks >= 80) {
                    if (keepsBrooding(value)) { phase(Phase.TEND); return; } // stays with the eggs, tending again
                    tending = false; phase(daytime() || !outingAllowed() ? Phase.REST : Phase.LEAVE);
                }
            }
            case LIFT -> {
                // Lifts one egg out of a spoiled nest in the mouth; then carries it out.
                entity.getNavigation().stop(); contactTarget = value.eggPosition(0); faceContact();
                if (ticks == 26) {
                    if (!carrying().isEmpty() || !mouth().canHold(Purpose.HOUSE)) { stop(); return; }
                    var egg = value.liftRelocationForward(entity);
                    if (egg.isEmpty()) { lifting = false; careWait = 200; phase(Phase.LEAVE); return; }
                    store(egg); Performances.play(entity, "neutral.egg_pickup", Facts.of(ReactionSpeech.housePickup(true, false)));
                    GameplayLog.event(entity,"house","egg lifted source={} destination={} count={}",value.getBlockPos(),
                            value.relocation()==null?null:value.relocation().target(),egg.getCount());
                }
                if (ticks >= 40) { lifting = false; phase(Phase.LEAVE); }
            }
            case RETURN -> tickRollbackEntry(value);
            case RETURN_EXIT -> tickRollbackExit(value);
            case LEAVE -> {
                finishRest();
                Vec3 threshold = value.localPosition(.5, 0, .12);
                if (!crossedEntrance) {
                    if (value.toLocal(entity.position()).z <= .16 || entity.distanceToSqr(threshold) < .0025) { crossedEntrance = true; movement.stop(); }
                    else { route(threshold, .65); return; }
                }
                if (entity.distanceToSqr(outside) < .04) {
                    if (!carrying().isEmpty() || value.relocation() != null) phase(Phase.NONE);
                    else { phase(Phase.PEEK); Performances.play(entity, "neutral.nest_peek", Facts.of("house_peek")); }
                } else route(outside, .65);
            }
            case PEEK -> {
                if (entity.distanceToSqr(outside) > .09) { route(outside, .8); return; }
                movement.stop();
                entity.getNavigation().stop();
                double side = Math.sin(ticks * .06) * 1.4;
                var look = value.localPosition(.5 + side, .1, -2.5);
                entity.getLookControl().setLookAt(look.x, look.y, look.z, 20, 20);
                if (ticks >= 60) { stop(); wait = 20; }
            }
            case SCOUT -> tickScout(value);
            case SNIFF -> tickSniff(value);
            case HIDE -> tickHide();
            case SHAPE -> {
                // Presses the new lint into the bedding with its body.
                movement.stop(); entity.getNavigation().stop();
                contactTarget = nestCentre(); faceContact();
                if (ticks >= 36) { stop(); wait = 20; }
            }
            default -> { }
        }
    }
    private Vec3 nestCentre() {
        var value = nest();
        return value != null ? Vec3.atBottomCenterOf(value.getBlockPos()) : den != null ? Vec3.atBottomCenterOf(den.site()) : entity.position().add(0, 0, 1);
    }
    private boolean outingWork(HouseNestBlockEntity value) {
        if (!carrying().isEmpty()) return true;
        if (value.usable(entity) && entity.life().canEat() && entity.life().nutrition() < 65 && value.food() > 0) return true;
        if (!wantsMaterials(value)) return false;
        findSource(value); boolean found = sourceAvailable(); clearSource();
        return found || scoutAllowed();
    }

    // ------------------------------------------------------------------------------------------------ patrol and hiding
    private void tickScout(HouseNestBlockEntity value) {
        if (scoutTarget == null) {
            scoutTarget = pickScoutCell();
            if (scoutTarget == null) { scoutFail(Reason.NO_PATH, "no_cell"); return; }
        }
        Vec3 point = Vec3.atBottomCenterOf(scoutTarget);
        if (entity.distanceToSqr(point) < .09) { movement.stop(); phase(Phase.SNIFF); return; }
        if (!movement.moveTo(point, .7)) scoutFail(Reason.NO_PROGRESS, "move_failed");
    }
    private BlockPos pickScoutCell() {
        var origin = scoutOrigin();
        if (!(entity.level() instanceof ServerLevel level)) return null;
        int tries = 0;
        for (var cell : HouseholdEcology.patrolCells(level, origin, hungerReach(SCOUT_RADIUS))) {
            if (tries++ >= 4) break;
            if (entity.life().reachable(cell, false)) return cell;
        }
        return null;
    }
    private void tickSniff(HouseNestBlockEntity value) {
        movement.stop(); entity.getNavigation().stop();
        double heading = Math.toRadians(entity.getYRot()) + Math.sin(ticks * .12) * .9;
        entity.getLookControl().setLookAt(entity.getX() - Math.sin(heading) * 2, entity.getEyeY() - .05, entity.getZ() + Math.cos(heading) * 2, 25, 25);
        if (ticks == 24 && mayTransfer()) {
            locate(value, hungerReach(LOCATE_RADIUS));
            if (sourceAvailable()) {
                scoutAttempts = new Attempts(1); count(Stat.SCOUTED);
                double dust = entity.level() instanceof ServerLevel level ? HouseholdEcology.dustIntensity(level, entity.blockPosition()) : 0;
                if (dust <= 0 || !Sneeze.consider(entity, SneezeRules.Trigger.DUST, dust))
                    Performances.play(entity, "joy.houseware_pickup", Facts.of(ReactionSpeech.housePickup(false, supplyTarget != null && supplyTarget.lint())));
                phase(Phase.NONE); return;
            }
            if (entity.level() instanceof ServerLevel level) {
                double dust = HouseholdEcology.dustIntensity(level, entity.blockPosition());
                if (dust > 0) Sneeze.consider(entity, SneezeRules.Trigger.DUST, dust);
            }
        }
        if (ticks >= 50) {
            count(Stat.SCOUTED);
            scoutFail(Reason.TARGET_GONE, "empty_sniff");
        }
    }
    /** Without a nest to run to, a startled resident freezes in its corner. */
    private void tickHide() {
        var spot = entranceCell();
        if (spot != null && entity.distanceToSqr(Vec3.atBottomCenterOf(spot)) > .09) { route(Vec3.atBottomCenterOf(spot), 1.25); return; }
        movement.stop(); entity.getNavigation().stop(); hurry = false;
        if (denRest) {
            if (sleepTicks >= 20 || entity.life().mayLieDown()) sleepTicks++;
            else sleepTicks = 0;
            if (sleepTicks == 20) {
                entity.speak("sleep_corner");
                GameplayLog.event(entity,"sleep","begin source=corner site={} energy={} nutrition={}",den==null?null:den.site(),entity.life().energy(),entity.life().nutrition());
            }
            if (sleepTicks >= 20) entity.life().restInHouse();
            if (sleepTicks >= entity.life().sleepDuration()) { stop(); wait = 60; }
            return;
        }
        if (entity.tickCount >= hideUntil && humanDistance >= SHY + 1) { stop(); wait = 60; }
    }

    // ------------------------------------------------------------------------------------------------ moving a clutch
    private HouseEggRelocation relocation() {
        var source = nest();
        return source == null ? null : source.relocation();
    }
    private HouseNestBlockEntity eggNest(HouseNestBlockEntity source) {
        var relocation = source == null ? null : source.relocation();
        if (relocation == null || !relocation.target().dimension().equals(entity.level().dimension()) || !entity.level().hasChunkAt(relocation.target().pos())
                || !(entity.level().getBlockEntity(relocation.target().pos()) instanceof HouseNestBlockEntity other)
                || !relocation.targets(other)) return null;
        return other;
    }
    /** An unloaded target is a wait condition; a loaded replacement or destroyed nest is an irreversible loss boundary. */
    private boolean relocationTargetGone(HouseNestBlockEntity source) {
        var relocation = source == null ? null : source.relocation();
        if (relocation == null || !relocation.target().dimension().equals(entity.level().dimension())) return true;
        if (!entity.level().hasChunkAt(relocation.target().pos())) return false;
        return !(entity.level().getBlockEntity(relocation.target().pos()) instanceof HouseNestBlockEntity target)
                || !relocation.targets(target) || target.destroyed();
    }
    private boolean relocationPlan(HouseNestBlockEntity source) {
        var underway = source.relocation();
        if (underway != null) {
            if (underway.carrying()) return !held().isEmpty() && underway.ownedBy(entity.getUUID())
                    && HouseEggs.ticket((ServerLevel)entity.level(), held(), underway.carryingRef());
            return held().isEmpty() && underway.readyFor(entity.getUUID());
        }
        if (!held().isEmpty() || !entity.family().adult() || source.eggs() == 0 || !source.unfit() || source.hasIncomingEggRelocation()
                || entity.life().nutrition() < 40 || entity.life().energy() < 25 || !(entity.level() instanceof ServerLevel level)) return false;
        HouseNestBlockEntity best = null; double score = Double.MAX_VALUE;
        for (var other : new SupplyPileView(level).nearbyNests(source.getBlockPos(), 16)) {
            if (other == source || other.isRemoved() || other.relocation() != null || other.hasIncomingEggRelocation()
                    || other.eggRoom() < source.eggs() || other.unfit() || !other.usable(entity)
                    || !entity.life().reachable(other.entrance(), false)) continue;
            double distance = other.getBlockPos().distSqr(source.getBlockPos());
            if (distance < score) { best = other; score = distance; }
        }
        if (best == null) return false;
        // The nest's booking is the start's work, not the look's: the chosen destination is only remembered until the routine is chosen.
        var destination = best;
        return book(() -> {
            if (!source.beginEggRelocation(destination)) return false;
            GameplayLog.event(entity,"house","egg relocation begin source={} destination={} eggs={}",source.getBlockPos(),destination.getBlockPos(),source.eggs());
            lifting = true;
            return true;
        });
    }
    private void tickRelocate(HouseNestBlockEntity source) {
        var relocation = source.relocation();
        if (relocation == null) { if (carrying().is(ModItems.HOUSE_EGG.get())) returnEgg(); stop(); return; }
        var target = eggNest(source);
        if (target == null || target.destroyed()) {
            if (relocationTargetGone(source)) {
                GameplayLog.event(entity,"house","egg relocation abandoned source={} destination={} carried={} reason=destination_gone",
                        source.getBlockPos(),relocation.target(),carrying().getCount());
                if (carrying().isEmpty()) {
                    // The source tick waits for terminal child entries and returns already-handoff parents before releasing the itinerary.
                    if (relocation.handoff() || relocation.rollback() || relocation.rollbackHandoff()) source.beginEggRelocationRollback();
                    else source.abandonEggRelocation(target);
                    stop(); return;
                }
                source.beginEggRelocationRollback();
                Vec3 spot = Vec3.atBottomCenterOf(source.entrance());
                if (inReach(spot) && canSeeContact(spot)) beginInteraction(6, spot);
                else approach(spot);
                return;
            }
            stop(); return;
        }
        // Reservation release is source-tick-owned so a carrier cannot bypass either persistent parent list.
        if (relocation.readyToClose()) { stop(); return; }
        if (relocation.forward() && (target.unfit() || !target.usable(entity))) {
            GameplayLog.event(entity,"house","egg relocation rollback source={} destination={} reason=destination_unfit moved={}",
                    source.getBlockPos(),target.getBlockPos(),relocation.movedCount());
            source.beginEggRelocationRollback(target);
            phase(Phase.NONE); return;
        }
        if (relocation.handoff()) {
            var handoff = handoffFamily(source,target);
            if (handoff == HandoffResult.DONE) {
                GameplayLog.event(entity,"house","egg relocation handoff source={} destination={} eggs={}",source.getBlockPos(),target.getBlockPos(),relocation.movedCount());
                stop(); return;
            }
            if (handoff == HandoffResult.WAIT) { stop(); return; }
            source.beginEggRelocationRollback(target);
            GameplayLog.event(entity,"house","egg relocation rollback source={} destination={} reason=family_handoff_unavailable",source.getBlockPos(),target.getBlockPos());
            phase(Phase.NONE); return;
        }
        if (relocation.rollbackHandoff()) { stop(); return; }
        if (relocation.rollback()) {
            if (carrying().isEmpty()) { phase(Phase.RETURN); return; }
            Vec3 spot = Vec3.atBottomCenterOf(source.entrance());
            if (inReach(spot) && canSeeContact(spot)) beginInteraction(6, spot);
            else approach(spot);
            return;
        }
        if (carrying().isEmpty()) {
            lifting = true; restPosition = null;
            phase(physicallyInside() ? Phase.LIFT : Phase.APPROACH); return;
        }
        Vec3 spot = Vec3.atBottomCenterOf(target.entrance());
        if (inReach(spot) && canSeeContact(spot)) beginInteraction(4, spot);
        else approach(spot);
    }
    private void returnEgg() {
        if (carrying().isEmpty()) return;
        var home = nest();
        var target = eggNest(home);
        if (home != null && home.ownsRelocationCarry(entity, carrying())) {
            if (!mouth().releaseItems(Purpose.HOUSE, 10)) return;
            home.abandonRelocationCarry(target);
            GameplayLog.event(entity,"house","egg left on floor source={} destination={} reason=carrier_interrupted",home.getBlockPos(),target==null?null:target.getBlockPos());
            return;
        }
        if (home != null && home.insertEgg(carrying())) {
            GameplayLog.event(entity,"house","egg returned home={} count={}",home.getBlockPos(),carrying().getCount());
            store(ItemStack.EMPTY); return;
        }
        // The ledger still holds the egg: leave the real item where it can be found.
        mouth().releaseItems(Purpose.HOUSE, 10);
    }
    private HandoffResult handoffFamily(HouseNestBlockEntity source,HouseNestBlockEntity target) {
        var relocation = source.relocation();
        if (relocation == null) return HandoffResult.DONE;
        if (!relocation.handoff() || target.unfit() || !(entity.level() instanceof ServerLevel)) return HandoffResult.ROLLBACK;
        // The persisted parent roster is advanced by the source tick.  Preserve the old nearby-household move only
        // for residents that are actually loaded and able to reach the target; an absent resident never blocks care.
        for (var resident : entity.level().getEntitiesOfClass(YukkuriEntity.class, new AABB(source.getBlockPos()).inflate(8),
                other -> other.isAlive() && EcologyRoutines.house(other) && other.house().nest() == source)) {
            if (target.usable(resident) && resident.life().reachable(target.entrance(), false)) resident.house().choose(target);
        }
        return source.advanceEggRelocationHandoff(target) ? HandoffResult.DONE : HandoffResult.WAIT;
    }
    /** Enter the target only to lift a ticket that the source itinerary has already recorded as transferred. */
    private void tickRollbackEntry(HouseNestBlockEntity source) {
        var target = eggNest(source);
        if (target == null || target.destroyed()) {
            if (relocationTargetGone(source)) { if (!carrying().isEmpty()) returnEgg(); source.abandonEggRelocation(target); }
            stop(); return;
        }
        Vec3 outside = Vec3.atBottomCenterOf(target.entrance());
        if (!crossedEntrance) {
            if (entity.distanceToSqr(outside) < .03 && entity.onGround()) { crossedEntrance = true; movement.stop(); }
            else { route(outside,.8); return; }
        }
        Vec3 eggs = target.eggPosition(0);
        if (entity.distanceToSqr(eggs) >= .04 || !entity.onGround()) { route(eggs,.65); return; }
        if (!carrying().isEmpty() || !mouth().canHold(Purpose.HOUSE)) { stop(); return; }
        var egg = source.liftRelocationRollback(entity,target);
        if (egg.isEmpty()) { wait = Math.max(wait,100); stop(); return; }
        store(egg); Performances.play(entity, "neutral.egg_pickup", Facts.of(ReactionSpeech.housePickup(true, false))); phase(Phase.RETURN_EXIT);
    }
    /** A recovered egg walks back out of the target before returning to its original source nest. */
    private void tickRollbackExit(HouseNestBlockEntity source) {
        var target = eggNest(source);
        if (target == null || target.destroyed()) {
            if (relocationTargetGone(source)) { phase(Phase.NONE); return; }
            stop(); return;
        }
        Vec3 threshold = target.localPosition(.5,0,.12), outside = Vec3.atBottomCenterOf(target.entrance());
        if (!crossedEntrance) {
            if (target.toLocal(entity.position()).z <= .16 || entity.distanceToSqr(threshold) < .0025) { crossedEntrance = true; movement.stop(); }
            else { route(threshold,.65); return; }
        }
        if (entity.distanceToSqr(outside) < .04) phase(Phase.NONE); else route(outside,.65);
    }

    // ------------------------------------------------------------------------------------------------ refuge, disturbance
    private void finishRest() {
        if(sleepTicks>=20)GameplayLog.event(entity,"sleep","end source={} home={} corner={} ticks={} energy={} nutrition={} rested={}",
                denRest?"corner":"house",nest,den==null?null:den.site(),sleepTicks,entity.life().energy(),entity.life().nutrition(),rested);
        if (rested) { rested = false; entity.family().woke(); }
        sleepTicks = 0;
    }
    private void seekRefuge() {
        if (refuge == null) {
            double best = Double.MAX_VALUE;
            for (var pos : BlockPos.betweenClosed(entity.blockPosition().offset(-3, 0, -3), entity.blockPosition().offset(3, 0, 3))) {
                double distance = entity.distanceToSqr(Vec3.atBottomCenterOf(pos));
                if (distance < .36 || distance >= best || !entity.life().dryStand(pos) || !entity.life().covered(pos)
                        || !entity.life().reachable(pos, false)) continue;
                var value = nest();
                if (value != null && pos.distSqr(value.getBlockPos()) < 2) continue;
                refuge = pos.immutable(); best = distance;
            }
        }
        if (refuge != null && entity.distanceToSqr(Vec3.atBottomCenterOf(refuge)) > .16) {
            route(Vec3.atBottomCenterOf(refuge), .85);
        } else {
            entity.getNavigation().stop();
            if (ticks % 30 == 1) entity.getLookControl().setLookAt(entity.getX() + Math.sin(ticks * .1), entity.getEyeY(), entity.getZ() - 1, 20, 20);
        }
        if (ticks >= 100) { stop(); wait = 100; }
    }
    /** Cleaning surprises the real residents. Demolition forgets only the home, never the family. */
    public void disturb(boolean destroyed) {
        if (entity.level().isClientSide || !EcologyRoutines.house(entity)) return;
        GameplayLog.event(entity,"house","disturbed home={} destroyed={} phase={} carried={}",nest,destroyed,phase,carrying().getCount());
        stopExit();
        stop(); entity.life().interrupt(); entity.family().stop(); entity.dailyLife().stop(); entity.social().stop();
        if (destroyed) { dropCarrying(); nest = null; nestIdentity = null; lostTicks = 1200; }
        refuge = null; startledTicks = 24; wait = 0;
        Performances.play(entity, "fear.house_disturbed", Facts.of(destroyed ? "house_search_home" : "house_startled"));
    }
    private void route(Vec3 point, double speed) {
        if (!movement.moveTo(point, speed)) {
            GameplayLog.limited(entity,"house","route_failed",200,"route failed target={} phase={} carrying={}",point,phase,carrying().getCount());
            stop(); wait = 100; failed = true;
        }
    }
    private void approach(Vec3 point) {
        var delta = point.subtract(entity.position()).multiply(1, 0, 1);
        if (delta.lengthSqr() < .0001) delta = new Vec3(0, 0, 1);
        // Keep the exact contact offset local. Far away, route to the source's actual block.
        route(entity.distanceToSqr(point) < 2.25 ? point.subtract(delta.normalize().scale(reach())) : point, .8);
    }
    private boolean canSeeContact(Vec3 point) {
        return entity.level().clip(new ClipContext(entity.getEyePosition(), point.add(0, .04, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity)).getType() == HitResult.Type.MISS;
    }
    private double reach() { return .28 * entity.getScale() * entity.growthScale(); }
    private boolean inReach(Vec3 point) {
        var delta = point.subtract(entity.position());
        return Math.abs(delta.y) < .12 && Math.abs(delta.horizontalDistance() - reach()) < .045;
    }
    private double mouthOffset() { return MouthPlacement.position(entity).subtract(entity.position()).horizontalDistance(); }
    /** The body is at the stand point from which its mouth (not its centre) can meet the item. */
    private boolean inSourceStand(Vec3 point) {
        var delta = point.subtract(entity.position());
        return Math.abs(delta.y) < .12 && Math.abs(delta.horizontalDistance() - mouthOffset()) < .05;
    }
    private void approachSource(Vec3 point) {
        // Far away route to the actual block; close in, aim the mouth at the item with the shared contact rule.
        if (entity.distanceToSqr(point) >= 2.25) { route(point, .8); return; }
        var stand = itemStand.by(entity, point);
        route(stand != null ? stand : ItemContact.approach(entity, point), .8);
    }
    /** Pickup requires physical mouth contact, evaluated after the resident has turned towards the pile. */
    private boolean mouthTouchesSource() { return ItemContact.reaches(entity, sourcePosition().add(0, .05, 0), .10); }
    private void beginInteraction(int kind, Vec3 point) { movement.stop(); interaction = kind; interactionTicks = 0; contactTarget = point; entity.getNavigation().stop(); faceContact(); }
    private void faceContact() {
        if (contactTarget == null) return;
        var delta = contactTarget.subtract(entity.position()); float yaw = (float) (Math.atan2(-delta.x, delta.z) * 180 / Math.PI);
        Motor.face(entity, yaw);
        entity.getLookControl().setLookAt(contactTarget.x, entity.getEyeY(), contactTarget.z, 180, 180);
    }
    private void tickInteraction(HouseNestBlockEntity value) {
        entity.getNavigation().stop(); Motor.velocity(entity, new Vec3(0, entity.getDeltaMovement().y, 0), "house_contact"); faceContact(); interactionTicks++;
        if (interactionTicks == 13) {
            if (!mayTransfer()) { stop(); return; }
            if (interaction == 1) {
                if (!carrying().isEmpty() || !mouth().canHold(Purpose.HOUSE) || !sourceAvailable() || !mouthTouchesSource() || !canSeeSource()
                        || !wantedSource(value)) { stop(); return; }
                if (feeding && (!entity.life().canEat() || !entity.life().acceptsFood(sourceContents()))) { stop(); return; }
                var at = sourcePosition(); boolean lint = supplyTarget.lint();
                var taken = takeSource(); clearSource();
                if (taken.isEmpty()) { stop(); return; }
                GameplayLog.event(entity,"house","pickup source={} item={} count={} feeding={}",at,taken.getItem(),taken.getCount(),feeding);
                count(Stat.PICKED);
                if (entity.level() instanceof ServerLevel level) HouseholdEcology.puff(level, BlockPos.containing(at), lint);
                if (!lint || !Sneeze.consider(entity, SneezeRules.Trigger.DUST, 1.0))
                    Performances.play(entity, "joy.houseware_pickup", Facts.of(ReactionSpeech.housePickup(false, lint)));
                if (feeding) {
                    // All beginMeal preconditions were checked before this synchronous one-item debit.
                    if (entity.life().beginMeal(taken, null, false)) count(Stat.ATE);
                    else store(taken);
                    stop(); return;
                }
                store(taken);
            } else if (interaction == 7) {
                // One bite of real food: the item loses one portion only once the meal has begun, so nothing is eaten twice or lost.
                if (!carrying().isEmpty() || !feeding || !foodAvailable() || !entity.life().canEat()) { stop(); return; }
                var food = foodTarget; var item = food.getItem().getItem();
                var took = ItemContact.take(entity, food, one -> entity.life().beginMeal(one, null, false));
                if (took == Take.WAITING) { interactionTicks--; return; }
                if (took == Take.GONE) { stop(); return; }
                GameplayLog.event(entity,"house","nibble item={} remaining={} source={}",item,food.getItem().getCount(),food.getUUID());
                count(Stat.ATE);
                Performances.play(entity, "joy.houseware_pickup", Facts.of(ReactionSpeech.housePickup(false, false)));
                stop(); return;
            } else if (interaction == 2 && !carrying().isEmpty()) {
                var entrance = entranceCell();
                if (entrance == null || !inReach(Vec3.atBottomCenterOf(entrance)) || !canSeeContact(Vec3.atBottomCenterOf(entrance))) { stop(); return; }
                var target = value != null ? value : foundNest();
                if (target == null || !deliver(target)) { dropCarrying(); stop(); return; }
            } else if (interaction == 4 && !carrying().isEmpty()) {
                var source = value;
                var target = eggNest(source);
                var result = source == null || target == null ? HouseNestBlockEntity.RelocationTransfer.REJECTED
                        : source.depositRelocation(entity,target,carrying());
                if (result == HouseNestBlockEntity.RelocationTransfer.MOVED || result == HouseNestBlockEntity.RelocationTransfer.HANDOFF) {
                    store(ItemStack.EMPTY); count(Stat.MOVED); lifting = false;
                    Performances.play(entity, "joy.egg_moved", Facts.of(ReactionSpeech.houseDeposit(true, false)));
                    GameplayLog.event(entity,"house","egg deposited source={} home={} relocation={}",source.getBlockPos(),target.getBlockPos(),source.eggRelocationStatus());
                    interaction = interactionTicks = 0; contactTarget = null;
                    phase(Phase.NONE); return;
                }
                if (source != null && target != null) source.beginEggRelocationRollback(target);
                lifting = false; interaction = interactionTicks = 0; contactTarget = null; phase(Phase.NONE); return;
            } else if (interaction == 6 && !carrying().isEmpty()) {
                var source = value;
                var target = eggNest(source);
                // A destroyed target is deliberately null here: depositRelocation then writes this real in-flight
                // ticket back at the source contact before clearing the stale itinerary.
                var result = source == null ? HouseNestBlockEntity.RelocationTransfer.REJECTED
                        : source.depositRelocation(entity,target,carrying());
                if (result == HouseNestBlockEntity.RelocationTransfer.MOVED || result == HouseNestBlockEntity.RelocationTransfer.ROLLED_BACK) {
                    store(ItemStack.EMPTY);
                    GameplayLog.event(entity,"house","egg rollback deposited source={} destination={} relocation={}",source.getBlockPos(),target==null?null:target.getBlockPos(),source.eggRelocationStatus());
                    if (result == HouseNestBlockEntity.RelocationTransfer.ROLLED_BACK) stop();
                    else { interaction = interactionTicks = 0; contactTarget = null; phase(Phase.NONE); }
                    return;
                }
                returnEgg(); interaction = interactionTicks = 0; contactTarget = null; phase(Phase.NONE); return;
            }
        }
        if (interactionTicks >= 26) {
            if (interaction == 2) {
                interaction = interactionTicks = 0;
                if (lastDeliveredLint && nest() != null) { lastDeliveredLint = false; phase(Phase.SHAPE); contactTarget = nestCentre(); }
                else stop();
                return;
            }
            if (interaction == 4) { stop(); return; }
            interaction = interactionTicks = 0; contactTarget = null; ticks = 0;
        }
    }
    /** Hands the carried unit over: founding the nest first when this is a newcomer's first lint. */
    private boolean deliver(HouseNestBlockEntity target) {
        boolean lint = SupplyPiles.lint(carrying()), builtBefore = target.built();
        if (!target.deposit(carrying())) return false;
        GameplayLog.event(entity,"house","deposit home={} item={} count={} food={} lint={}",
                target.getBlockPos(),carrying().getItem(),carrying().getCount(),target.food(),target.materials());
        store(ItemStack.EMPTY); count(Stat.DELIVERED);
        if (!lint) count(Stat.STASHED);
        lastDeliveredLint = lint;
        if (entity.level() instanceof ServerLevel level) HouseholdEcology.puff(level, target.getBlockPos(), lint);
        if (!lint || !Sneeze.consider(entity, SneezeRules.Trigger.DUST, 1.0))
            Performances.play(entity, "joy.food_stored", Facts.of(ReactionSpeech.houseDeposit(false, lint)));
        if (!builtBefore && target.built()) {
            count(Stat.BUILT);
            GameplayLog.event(entity,"house","nest built home={} lint={}",target.getBlockPos(),target.materials());
        }
        return true;
    }
    /** The newcomer's first delivery: the nest appears at its corner and becomes this resident's home. */
    private HouseNestBlockEntity foundNest() {
        if (den == null || !(entity.level() instanceof ServerLevel level)) return null;
        var made = HouseholdEcology.found(level, den, entity.getVariant().assetId().endsWith("reimu"));
        if (made == null) {
            GameplayLog.limited(entity,"house","found_failed",200,"nest founding failed site={}",den.site());
            den = null; return null;
        }
        nest = GlobalPos.of(level.dimension(), made.getBlockPos()); nestIdentity = made.identity(); den = null;
        count(Stat.FOUNDED);
        GameplayLog.event(entity,"house","nest founded home={} identity={}",nest,nestIdentity);
        return made;
    }

    public void stop() {
        movement.stop();
        finishRest(); active = false; clearSource(); contactTarget = restPosition = null;
        interaction = interactionTicks = ticks = 0; phase = Phase.NONE; tending = careContact = feeding = lifting = hurry = denRest = false; scoutTarget = null;
        wait = Math.max(wait, 40);
    }
    /**
     * Puts the carried unit back on the floor. Lint and crumbs only exist as ground debris, so whatever cannot be set down is
     * simply scattered; an egg is a real item and is returned to the nest or left on the floor with its ledger entry intact.
     */
    public void dropCarrying() {
        if (carrying().isEmpty()) return;
        if (carrying().is(ModItems.HOUSE_EGG.get())) { returnEgg(); return; }
        if (entity.level() instanceof ServerLevel level && entity.isAlive())
            carrying().shrink(HouseholdEcology.residual(level, entity.blockPosition(), carrying()));
        if (!carrying().isEmpty()) mouth().releaseItems(Purpose.HOUSE, 10);
        else store(ItemStack.EMPTY);
    }

    // ------------------------------------------------------------------------------------------------ persistence
    public CompoundTag save() {
        var tag = new CompoundTag(); tag.putInt("Version", 3); FamilyData.putPosition(tag, "Nest", nest);
        if (nestIdentity != null) tag.putUUID("NestIdentity", nestIdentity);
        if (den != null) { tag.putLong("Den", den.site().asLong()); tag.putString("DenEntrance", den.entrance().getName()); }
        tag.putInt("CareWait", careWait); tag.putInt("LostTicks", lostTicks); tag.putInt("StartledTicks", startledTicks);
        // Read-only observation for operators and automated checks; never loaded back.
        tag.putString("Stage", stage()); tag.putString("Stats", statsText());
        tag.putInt("HumanDistanceTenths", (int)Math.round(Math.min(99, humanDistance) * 10));
        var counts = new CompoundTag();
        for (var stat : Stat.values()) counts.putInt(stat.name().toLowerCase(Locale.ROOT), stats[stat.ordinal()]);
        tag.put("Counts", counts);
        return tag;
    }
    public void load(CompoundTag tag) {
        stopExit();
        stop(); scoutAttempts = new Attempts(1); nest = FamilyData.position(tag, "Nest"); nestIdentity = tag.hasUUID("NestIdentity") ? tag.getUUID("NestIdentity") : null;
        den = null;
        if (tag.contains("Den")) {
            var direction = Direction.byName(tag.getString("DenEntrance"));
            if (direction != null && direction.getAxis().isHorizontal()) den = new HouseholdEcology.Den(BlockPos.of(tag.getLong("Den")), direction);
        }
        careWait = Math.clamp(tag.getInt("CareWait"), 0, 120); lostTicks = Math.clamp(tag.getInt("LostTicks"), 0, 1200);
        startledTicks = Math.clamp(tag.getInt("StartledTicks"), 0, 24); refuge = null;
        var counts = tag.getCompound("Counts");
        for (var stat : Stat.values()) stats[stat.ordinal()] = Math.max(0, counts.getInt(stat.name().toLowerCase(Locale.ROOT)));
    }
}
