package io.github.longshou.mcyukkuri.settlement;

import static io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose.FORAGE;

import io.github.longshou.mcyukkuri.human.TownAware;
import io.github.longshou.mcyukkuri.interaction.ItemContact;


import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;

import io.github.longshou.mcyukkuri.world.SearchBudget.Purpose;
import javax.annotation.Nullable;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.family.FamilyProvision;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.intent.TravelRetry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.world.entity.LivingEntity;
import io.github.longshou.mcyukkuri.life.WinterPolicy;
import io.github.longshou.mcyukkuri.rare.RareForms;
import io.github.longshou.mcyukkuri.status.Sky;
import io.github.longshou.mcyukkuri.status.WeatherReaction;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.AABB;
import io.github.longshou.mcyukkuri.life.FoodTaste;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import java.util.Set;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * Foraging trips of a household with young (project design; the wiki names no hunting prey for ordinary yukkuri, only
 * catching insects as a lesson, so the trip is plain gathering of grass the family eats).
 * <ul>
 * <li>The available caregiver selected by {@link FamilyProvision} gathers real portions of what it likes outdoors
 *     ({@link WildFood}, weighed by {@link Pilfer}; grass only when nothing better is within reach) and what lies about,
 *     and carries them to the forage pile. The household's shortage and the forager's hunger and boldness determine its
 *     range.</li>
 * <li>Children (anyone not adult) and babies never go. Night, rain, need for food or sleep, and any other duty end or
 *     postpone a trip; the animal then walks home, and a load still in its mouth is delivered at the next chance.</li>
 * <li>In a led community the forager first carries the levy ({@link Levy}, a fifth of a family load, a third of a
 *     hunter's) to the common store and then the rest home; a household short of food pays nothing. Each finished
 *     outing is reported to the community ({@link Commons#outing}) for the leader's food check.</li>
 * </ul>
 * Competes in the body's Drive chooser. Perception, weather and
 * attacks decide in the status module; it may call {@link #recall} to send a forager home and reads {@link #outing()},
 * {@link #role()}, {@link #away()} and {@link #debug()}.
 */
public final class ForageTrip extends DriveGoal {
    /** CHIEF and HUNTER: the leader and members of a communal hunt ({@link CommonHunt}), delivering to the common store. */
    public enum Role { NONE, FAMILY, CHIEF, HUNTER }
    /** MUSTER: a hunter waiting at the gathering point for the party to leave. */
    public enum Phase { NONE, MUSTER, OUT, GATHER, BACK }
    private static final int GATHER_REACH = 12, GLANCE = 10;
    private static final double FLEE_PACE = 1.45;
    private static final int BASE_RADIUS = 20, MAX_RADIUS = 192, MAX_TRIP_TICKS = 7200, LAPSE_TICKS = 2400;
    /** In an empty house the round trip can repeat sooner than a routine stock-up. */
    private static final int EMPTY_INTERVAL = 800, STOCK_INTERVAL = 4000;
    private static final int OWN_MEAL_NUTRITION = 55;

    private final YukkuriEntity entity;
    private final PlantBedding plants;
    private final Pilfer pilfer;
    private final PileContact contact;
    private final GoTo.Travel pileTravel = new GoTo.Travel(), travelWalk = new GoTo.Travel();
    private Phase phase = Phase.NONE;
    private Role role = Role.NONE;
    private BlockPos home, dest;
    private int radius;
    private long startedAt = -1L, deadline, lastTrip = Long.MIN_VALUE / 2;
    private int scanAfter, ticks, failures, barren, far, doorWait;
    private long failedAt;
    private double pace;
    private String reason = "";
    private int trips, delivered;
    /** This trip is part of a communal hunt: {@link #home} is then the muster point and the load goes to the common store. */
    private boolean hunting;
    /** Where a returning forager is heading to pay the levy (the common store pile). */
    private BlockPos storeAim;
    /** Portions of the load still owed to the common store; -1 until assessed on the way back. */
    private int levy = -1;
    /** Portions gathered into the load on this trip (eaten ones excluded). */
    private int gathered;
    /** Once clear of the home doorway during OUT, stays true so she never paces back across the threshold. */
    private boolean leftHome;
    private long noMeadowAt = Long.MIN_VALUE / 2;
    private ItemEntity lying;
    /** Portions currently held in FORAGE that came from owned ground (unsaved, matching Pilfer). */
    private final List<ItemStack> ownedLoad = new ArrayList<>();

    public ForageTrip(YukkuriEntity entity) {
        super(entity);
        this.entity = entity; this.plants = new PlantBedding(entity); this.pilfer = new Pilfer(entity); this.contact = new PileContact(entity);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        scanAfter = 100 + entity.getRandom().nextInt(200);
    }
    private ServerLevel level() { return (ServerLevel) entity.level(); }

    // ---- observation (read by the status module and the museum) ----
    /** A trip a migration suspended is no outing: nothing of it can go on, and it must not keep the parent from the young the march lifts. */
    public boolean outing() { return phase != Phase.NONE && migrationAllowsForage(); }
    /** The trip survives interruption: the arbiter must also require the actual running Goal. */
    @Nullable public String activity() {
        if (phase == Phase.NONE) return null;
        if (entity.life().mealTicks() > 0) return entity.life().activity();
        return switch (phase) {
            case MUSTER -> Behaviors.FORAGE_MUSTER;
            case OUT -> Behaviors.FORAGE_OUT;
            case GATHER -> plants.harvesting() ? Behaviors.FORAGE_HARVEST
                    : plants.active() ? Behaviors.FORAGE_GATHER : Behaviors.FORAGE_SEARCH;
            // Being near a pile does not establish a reservation or a completed deposit.
            case BACK -> storeAim != null ? Behaviors.FORAGE_LEVY : Behaviors.FORAGE_RETURN;
            default -> null;
        };
    }

    public Phase phase() { return phase; }
    public Role role() { return role; }
    /** Ticks since this trip started; 0 when at home. */
    public long away() { return outing() ? level().getGameTime() - startedAt : 0; }
    public int radius() { return radius; }
    private MouthOccupancy mouth() { return entity.component(YukkuriComponents.MOUTH); }
    /** The first kind in the load; {@link #carried} counts all of it. */
    public ItemStack load() { return mouth().stack(FORAGE); }
    public int carried() { return mouth().items(FORAGE).stream().mapToInt(ItemStack::getCount).sum(); }
    private void add(ItemStack portion) {
        for (var stack : mouth().items(FORAGE)) if (ItemStack.isSameItemSameComponents(stack, portion)) { stack.grow(portion.getCount()); return; }
        mouth().add(FORAGE, portion);
    }
    public void saveLoad(CompoundTag tag) {
        var list = new ListTag();
        for (var stack : mouth().items(FORAGE)) list.add(stack.save(entity.registryAccess()));
        if (!list.isEmpty()) tag.put("YukkuriForageLoad", list);
    }
    public void loadCarried(CompoundTag tag) {
        var stacks = new ArrayList<ItemStack>();
        for (var raw : tag.getList("YukkuriForageLoad", Tag.TAG_COMPOUND))
            ItemStack.parse(entity.registryAccess(), raw).ifPresent(stacks::add);
        if (!stacks.isEmpty()) mouth().restoreItems(FORAGE, stacks);
    }
    /** What it does about food found outdoors; the single foraging executors and the field bite read it too. */
    public Pilfer pilfer() { return pilfer; }
    public int trips() { return trips; }
    public int delivered() { return delivered; }
    public double farthest() { return far; }
    public boolean hunting() { return hunting && phase != Phase.NONE; }
    public boolean familyOuting() { return outing() && !hunting; }
    long startedAt() { return startedAt; }
    boolean departureSealEligible() {
        return outing() && phase == Phase.OUT && role == Role.FAMILY
                && !"already_out".equals(reason) && !"leftover_load".equals(reason);
    }
    /** Body and circumstances allow a trip now (the same gate as for family trips); read by {@link CommonHunt}. */
    boolean able() { return entity.level() instanceof ServerLevel && wild() && body(); }
    public CompoundTag debug() {
        var tag = new CompoundTag();
        tag.putString("Phase", phase.name()); tag.putString("Role", role.name()); tag.putString("Reason", reason);
        tag.putInt("Radius", radius); tag.putLong("Away", away()); tag.putInt("Load", carried()); tag.putInt("Trips", trips);
        tag.putInt("Delivered", delivered); tag.putInt("Farthest", far); tag.putBoolean("Hunting", hunting);
        if (dest != null) tag.putString("Dest", dest.toShortString());
        return tag;
    }
    /** Sends the forager home now (rain, a predator, nightfall...). The load, if any, is still delivered. */
    public void recall(String why) {
        if (outing() && phase != Phase.BACK) {
            GameplayLog.event(entity,"forage","phase={} -> BACK reason={} gathered={} carried={} home={}",phase,why,gathered,carried(),home);
            if (("no_route".equals(why) || "threat_zone".equals(why)) && dest != null) pilfer.visited(dest, false);
            if ("cold".equals(why)) entity.settlement().noteColdTrip(entity.blockPosition());
            phase = Phase.BACK; reason = why; ticks = 0; failures = doorWait = 0; plants.stop(); pileTravel.stop(); travelWalk.stop();
            if (hunting && role == Role.CHIEF) CommonHunt.chiefRecall(entity, why);
        }
    }

    // ---- who is who ----
    private ShelterBlockEntity shelter() { var value = entity.habitat().shelter(); return value != null && value.usable(entity) ? value : null; }
    private boolean wild() {
        return entity.status().identity().free();
    }
    private boolean body() {
        return entity.isAlive() && !entity.inert() && !entity.isPassenger() && entity.family().adult()
                && !entity.profile().houseBody() && !entity.profile().dangerToYukkuri()
                && !entity.isPanicking() && !entity.isCommandPlaying() && !entity.operations().active()
                && !entity.family().active() && !entity.family().awaitingLanding() && entity.family().recovery() == 0
                && !entity.life().isSleeping() && !entity.isInWaterOrBubble() && !entity.isOnFire()
                && migrationAllowsForage() && !entity.wintering().active() && !entity.independence().householdOuting()
                && !entity.settlement().duties().active()
                && !SettlementEvents.homeClaimHeld(entity)
                && !entity.habitat().respondingToRaid()
                && EventHooks.canEntityGrief(level(), entity);
    }
    private boolean migrationAllowsForage() { return !Migration.underway(entity); }
    private record Household(YukkuriEntity provider, boolean covered, FamilyProvision provision) {}

    private Household household(ShelterBlockEntity home) {
        var provision = FamilyProvision.atHomeOf(entity);
        boolean covered = provision.caregivers().stream().anyMatch(peer -> peer != entity && !entity.family().kinOverdue(peer.getUUID()));
        var provider = provision.otherOutForFood(entity) ? null
                : FamilyProvision.outForFood(entity) || readyForHousehold(home, covered) ? entity : null;
        return new Household(provider, covered, provision);
    }

    private boolean readyForHousehold(ShelterBlockEntity home, boolean covered) {
        return shelter() == home && body() && familyConditions() && !entity.bereaving()
                && due(home, covered) && !someoneMovesIn(home);
    }

    /** One of this home is still on its way in after a move: the doorway is its own first, and food is fetched once all are in. */
    private boolean someoneMovesIn(ShelterBlockEntity home) {
        return home.residentIds().stream().anyMatch(id -> level().getEntity(id) instanceof YukkuriEntity peer && peer != entity && peer.habitat().movingHome());
    }

    /** A missing mate may still come home. Only immediate pressure from the young displaces that search. */
    private boolean waitsForMate(Household household) {
        return !household.covered() && entity.family().expectingMissingMate()
                && household.provision().childFoodUrgency(entity) < .70;
    }

    private boolean fitToProvision() {
        return entity.isAlive() && !entity.body().dying() && !entity.life().sedated()
                && entity.life().nutrition() >= 35 && entity.life().energy() >= 40
                && entity.getHealth() >= entity.getMaxHealth() * .6f;
    }

    // ---- need ----
    /** 0 = the store is fine, 1 = below target, 2 = short, 3 = empty. */
    private int shortage(ShelterBlockEntity home) {
        int food = home.food(), people = Math.max(1, home.occupants());
        if (food == 0) return 3;
        if (food < people * 2) return 2;
        return food < HouseholdStores.target(home) ? 1 : 0;
    }
    private boolean fair() {
        var level = level();
        long time = level.getDayTime() % 24000;
        boolean wet = Sky.open(level, entity.blockPosition()).wet();
        return time < 11500 && !wet && !level.isThundering();
    }
    private boolean recoveringNeeds;
    private boolean urgent() {
        return entity.life().nutrition() < 15 || entity.life().energy() < 15 || entity.isOnFire()
                || entity.isInWaterOrBubble() || entity.life().wetness() > 40
                || entity.life().temperature().shouldHeadHomeForWarmth();
    }

    private boolean shortStore(ShelterBlockEntity home, boolean covered) {
        int target = HouseholdStores.target(home);
        if (covered) return home.food() < target;
        // A sole provider needs a little more on the shelf while eating, resting or caring for the young.
        float boldness = entity.life().personality().boldness() / 100f;
        return home.food() < Math.min(home.foodCapacity(), target * (1.1f + .3f * boldness));
    }

    private boolean due(ShelterBlockEntity home, boolean covered) {
        if (!shortStore(home, covered)) return false;
        double need = shortage(home) / 3.0;
        double interval = STOCK_INTERVAL + (EMPTY_INTERVAL - STOCK_INTERVAL) * need;
        return level().getGameTime() - lastTrip >= interval * entity.species().traits().forage();
    }

    private boolean familyConditions() {
        var temp = entity.life().temperature();
        var home = shelter();
        boolean hasStoreFood = home != null && home.hasFoodFor(entity);
        boolean activeOut = (phase == Phase.OUT || phase == Phase.GATHER) && dest != null;
        BlockPos probe = activeOut ? dest : home != null ? outside(home) : entity.blockPosition();
        boolean coldTrip = temp.coldAt(probe) || temp.cold();
        double feltOnWay = temp.coldAt(probe) ? temp.sample(probe).felt() : temp.feltReading();
        double distOut = activeOut ? Math.sqrt(entity.blockPosition().distSqr(dest)) : 6.0;
        double distBack = activeOut ? temp.distBackToWarmth(dest) : 6.0;
        boolean coldOk = WinterPolicy.worthColdTrip(RareForms.winterActive(entity), coldTrip,
                temp.weakestColdTicksLeft(feltOnWay), entity.life().nutrition(), hasStoreFood,
                temp.exposureShare() * temp.stiffensAt(), distOut, distBack, temp.coldMargin(), entity.life().starveTicksLeft());
        return fitToProvision() && fair() && coldOk && !SettlementSeasons.confined(entity) && !urgent() && canCarryForage();
    }

    private boolean canCarryForage() {
        return entity.life().mealTicks() == 0 && mouth().canHold(FORAGE);
    }

    /** The available provider puts the short store ahead of empty-handed work and moderate personal hunger. */
    public boolean provisioningFirst() {
        if (!(entity.level() instanceof ServerLevel) || hunting || entity.life().nutrition() < OWN_MEAL_NUTRITION
                || !outing() && entity.tickCount < scanAfter || entity.bereaving() || !body() || !familyConditions()) return false;
        var home = shelter();
        if (home == null || (outing() ? !shortStore(home, false) : !due(home, false))) return false;
        var household = household(home);
        return household.provider() == entity && (outing() ? shortStore(home, household.covered())
                : due(home, household.covered()) && !waitsForMate(household));
    }

    private int radiusFor(int shortage) {
        float hunger = Math.clamp((70 - entity.life().nutrition()) / 70f, 0f, 1f);
        float want = Math.clamp(shortage / 3f * .75f + hunger * .5f, 0f, 1f);
        int base = Math.min(MAX_RADIUS, Math.round((BASE_RADIUS + (MAX_RADIUS - BASE_RADIUS) * want)
                * entity.life().personality().exploreMultiplier()));
        var temp = entity.life().temperature();
        var home = shelter();
        BlockPos probe = home != null ? outside(home) : entity.blockPosition();
        boolean coldOutside = temp.coldAt(probe) || temp.cold();
        double feltOutside = temp.coldAt(probe) ? temp.sample(probe).felt() : temp.feltReading();
        return WinterPolicy.coldForageRadius(base, coldOutside, temp.weakestColdTicksLeft(feltOutside), temp.coldMargin());
    }

    /** A gathering ground: where to stand, and how well it likes the best it saw there (0 for grass only). */
    private record Patch(BlockPos spot, double liking) {}
    /** A store this short (or a child this hungry) presses for grass as the body's own hunger does; hunting is for the winter store. */
    private double storeNeed(@Nullable ShelterBlockEntity home) {
        if (hunting || home == null) return .5;
        return Math.max(shortage(home) / 4.0, FamilyProvision.atHomeOf(entity).childFoodUrgency(entity));
    }
    private static boolean grass(BlockState state) { return WildFood.kind(state) == WildFood.Kind.GRASS; }
    /** How well it likes the find at {@code pos}; 0 for grass, and for what it would not take. Shares field checks per search. */
    private double liked(BlockPos pos, Map<BlockPos, Boolean> seenFields, Map<BlockPos, LivingEntity> people) {
        var state = level().getBlockState(pos);
        var kind = WildFood.kind(state);
        if (kind == null || kind == WildFood.Kind.GRASS) return 0;
        var serving = WildFood.serving(state);
        if (!entity.life().seeksFood(serving) || !pilfer.mannerAt(pos, kind, seenFields, people).takes()) return 0;
        return WildFood.liking(entity, kind, serving);
    }

    /** The plants near home, looked over only when a budgeted trip is about to begin: the best liked find there, else a grass patch. */
    @Nullable private Patch nearbyMeadow(ShelterBlockEntity home) {
        BlockPos exit = outside(home);
        var threat = ForageThreat.threat(entity);
        double hunger = ForageChoice.hunger(entity.life().nutrition());
        int plants = 0;
        BlockPos nearest = null, likedStand = null;
        double likedWorth = -Double.MAX_VALUE, likedLiking = 0;
        var found = new ArrayList<BlockPos>();
        var seenFields = new HashMap<BlockPos, Boolean>();
        var people = new HashMap<BlockPos, LivingEntity>();
        for (int dx = -12; dx <= 12; dx++) for (int dz = -12; dz <= 12; dz++) {
            int distance = dx * dx + dz * dz;
            if (distance < 36 || distance > 12 * 12 || dx * home.facing().getStepX() + dz * home.facing().getStepZ() < 0) continue;
            var column = exit.offset(dx, 0, dz);
            if (!level().hasChunkAt(column)) continue;
            int y = level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ());
            if (Math.abs(y - exit.getY()) > 6) continue;
            found.clear();
            WildFood.column(level(), column.getX(), column.getZ(), exit.getY(), found::add);
            if (found.isEmpty()) continue;
            var stand = new BlockPos(column.getX(), y, column.getZ());
            if (!level().isPositionEntityTicking(stand) || TownAware.inTown(level(), stand) || !level().getFluidState(stand).isEmpty() || !level().getFluidState(stand.below()).isEmpty()
                    || threat.excludes(entity, stand) || ForageGoal.tooColdToGraze(entity, stand)) continue;
            for (var pos : found) {
                if (grass(level().getBlockState(pos))) {
                    if (dx % 3 != 0 || dz % 3 != 0) continue;
                    plants++;
                    if (nearest == null || stand.distSqr(exit) < nearest.distSqr(exit)) nearest = stand;
                    continue;
                }
                double liking = liked(pos, seenFields, people);
                double worth = ForageChoice.worth(liking, Math.sqrt(distance), hunger, pilfer.risk());
                if (liking > 0 && worth > likedWorth) { likedWorth = worth; likedLiking = liking; likedStand = pos; }
            }
        }
        if (likedStand != null && entity.life().dryRouteFrom(exit, Set.of(likedStand))) return new Patch(likedStand, likedLiking);
        return plants >= 8 && entity.life().dryRouteFrom(exit, Set.of(nearest)) ? new Patch(nearest, 0) : null;
    }

    /**
     * A gathering ground on dry land and not in a village: ring by ring outwards up to {@code radius}, the first that holds
     * something liked, else the nearest one of grass. Only loaded chunks are considered; the trip itself walks there in legs.
     */
    @Nullable private Patch chooseDestination(ShelterBlockEntity home, int r) {
        var threat = ForageThreat.threat(entity);
        Patch meadow = null;
        for (int ring = Math.min(24, r); ; ring = Math.min(ring + 16, r)) {
            var patch = destinationFrom(home.getBlockPos(), ring, threat);
            if (patch != null && patch.liking() > 0) return patch;
            if (meadow == null) meadow = patch;
            if (ring == r) return meadow;
        }
    }
    /** A meadow {@code 0.5..1.0 x r} blocks from {@code origin}; used by the leader to pick the hunting ground. */
    BlockPos destinationFrom(BlockPos origin, int r) {
        var patch = destinationFrom(origin, r, ForageThreat.Threat.NONE);
        return patch == null ? null : patch.spot();
    }
    private Patch destinationFrom(BlockPos origin, int r, ForageThreat.Threat threat) {
        var level = level(); BlockPos meadow = null, liked = null; int bestCount = 3; double bestLiked = 0, bestLiking = 0;
        var found = new ArrayList<BlockPos>();
        var seenFields = new HashMap<BlockPos, Boolean>();
        var people = new HashMap<BlockPos, LivingEntity>();
        for (int attempt = 0; attempt < 6; attempt++) {
            double angle = entity.getRandom().nextDouble() * Math.PI * 2, dist = r * (.5 + entity.getRandom().nextDouble() * .5);
            int x = origin.getX() + (int) Math.round(Math.cos(angle) * dist), z = origin.getZ() + (int) Math.round(Math.sin(angle) * dist);
            if (!level.hasChunkAt(x, z)) continue;
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            var spot = new BlockPos(x, y, z);
            if (!level.isPositionEntityTicking(spot) || Math.abs(y - origin.getY()) > 12 || TownAware.inTown(level, spot)
                    || !level.getFluidState(spot.below()).isEmpty() || !level.getFluidState(spot).isEmpty()) continue;
            if (threat.excludes(entity, spot) || ForageGoal.tooColdToGraze(entity, spot)) continue;
            int count = 0;
            double sum = 0, best = 0;
            for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++) {
                if (!level.hasChunkAt(x + dx, z + dz)) continue;
                found.clear();
                WildFood.column(level, x + dx, z + dz, y, found::add);
                for (var pos : found) {
                    if (threat.excludes(entity, pos)) continue;
                    if (grass(level.getBlockState(pos))) { if ((dx & 1) == 0 && (dz & 1) == 0) count++; continue; }
                    double liking = liked(pos, seenFields, people);
                    sum += liking;
                    best = Math.max(best, liking);
                }
            }
            if (sum > bestLiked) { bestLiked = sum; bestLiking = best; liked = spot; }
            if (count > bestCount) { bestCount = count; meadow = spot; }
        }
        return liked != null ? new Patch(liked, bestLiking) : meadow != null ? new Patch(meadow, 0) : null;
    }

    /**
     * Where a trip from home goes: what it likes close by, else a good place it remembers, else one found further out that is worth
     * the way; a grass meadow only when nothing better was found and the store or hunger presses.
     */
    @Nullable private Patch gatheringGround(ShelterBlockEntity home, int shortage, boolean pressing) {
        var near = nearbyMeadow(home);
        if (near != null && near.liking() > 0) return near;
        var known = pilfer.recall(radiusFor(shortage), pos -> level().hasChunkAt(pos) && level().isPositionEntityTicking(pos)
                && !ForageThreat.threatZone(entity, pos)
                && !ForageGoal.tooColdToGraze(entity, pos)
                && WeatherReaction.allowsStep(entity, pos)
                && Double.isFinite(ForageGoal.rainCost(entity, pos))
                && entity.family().allowsForageWalk(Vec3.atBottomCenterOf(pos)));
        if (known != null) return new Patch(known, 1);
        var far = chooseDestination(home, near == null ? radiusFor(shortage) : 24);
        double hunger = Math.max(ForageChoice.hunger(entity.life().nutrition()), storeNeed(home));
        if (far != null && far.liking() > 0 && (!pressing || near == null
                || ForageChoice.goes(far.liking(), Math.sqrt(home.getBlockPos().distSqr(far.spot())), hunger, pilfer.risk()))) return far;
        return !pressing ? null : near != null ? near : far;
    }

    private boolean canOffer() {
        if (!(entity.level() instanceof ServerLevel) || entity.pet().care().walk().towed()) return false;
        if (entity.drive().activeGoal() != this && entity.duty().claimed()) return false;
        if (!body() || entity.bereaving() || recoveringNeeds && ((carried() == 0 && entity.life().nutrition() < 30) || entity.life().energy() < 30))
            return false;
        if (urgent() || !canCarryForage()) return false;
        if (entity.independence().seeOffDue()) return false;
        if (carried() == 0 && entity.mind().feeling().prefersPartingGaze()) return false;
        var own = shelter();
        // Yield before starting or resuming a trip while sealing before departure or opening the own sealed door on return.
        if (own != null && entity.status().reactions().threat().seal().blocksForage(own)) return false;
        if (phase != Phase.NONE) return true;
        if (wild() && CommonHunt.drafted(entity) != null) return true;
        if (entity.tickCount < scanAfter) return false;
        var home = own;
        // Shut in behind the twigs it opens the mouth first (DenSeal).
        if (home == null || doorHeld(home) || home.holds(entity) && DenBarrier.sealed(home)) return false;
        if (carried() > 0) return true;
        if (!familyConditions()) return false;
        var household = household(home);
        return household.provider() == entity && !waitsForMate(household);
    }

    @Override protected boolean eligible() { return canOffer(); }

    static double tripWant(boolean activeOrLoad, int shortage, double caring, double attached) {
        return (activeOrLoad ? 54 : 46) + 4 * Math.clamp(shortage, 0, 3)
                + 8 * Math.clamp(caring, 0, 1) + 6 * Math.clamp(attached, 0, 1);
    }

    @Override protected List<Desire> wants() {
        if (!canOffer()) return List.of();
        boolean activeOrLoad = phase != Phase.NONE || carried() > 0 || wild() && CommonHunt.drafted(entity) != null;
        var home = shelter();
        int shortLevel = home == null ? 0 : shortage(home);
        var t = entity.life().personality().temperament();
        double want = tripWant(activeOrLoad, shortLevel, t.caring(), t.attached());
        return List.of(Desire.offer("forage", "trip", null, want, 0, Tier.ORDINARY,
                () -> List.of(entity.blockPosition(), phase, carried()), () -> "phase=" + phase));
    }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        if (!prepare()) return false;
        beginPrepared();
        return true;
    }

    // ---- selector ----
    private boolean prepare() {
        if (!(entity.level() instanceof ServerLevel)) return false;
        if (phase != Phase.NONE && level().getGameTime() > deadline + 3600) { giveUp("lapsed"); return false; }
        if (Migration.underway(entity)) {
            if (entity.life().nutrition() < 30)
                GameplayLog.limited(entity, "forage", "migration.hungry", 1200,
                        "forage refused reason=migration_unsettled group={} nutrition={} phase={} carried={}",
                        entity.settlement().groupId(), entity.life().nutrition(), phase, carried());
            return false;
        }
        if (!body() || entity.bereaving()) return false;
        if (recoveringNeeds) {
            if ((carried() == 0 && entity.life().nutrition() < 30) || entity.life().energy() < 30) return false;
            recoveringNeeds = false;
        }
        // A suspended trip must yield to the same needs that stopped it, including emergency grazing.
        if (urgent() || !canCarryForage()) return false;
        if (phase != Phase.NONE) {
            if (hunting) return true; // a hunt trip ends through its own phases (tick)
            var inside = shelter();
            if (inside == null || !inside.getBlockPos().equals(home)) {
                var raw = entity.habitat().shelter();
                if (raw != null && raw.getBlockPos().equals(this.home) && entity.habitat().displacedAtHome(raw)) return true;
                giveUp("home_lost"); return false;
            }
            // Sent home (rain, dusk) and already indoors with nothing to deliver: the trip is over; it must not hold the next one back.
            if (phase == Phase.BACK && carried() == 0 && inside.holds(entity)) { finish(false); return false; }
            return true;
        }
        var hunt = wild() ? CommonHunt.drafted(entity) : null;
        if (hunt != null) { beginHunt(hunt); return true; }
        if (entity.tickCount < scanAfter) return false;
        scanAfter = entity.tickCount + 80 + entity.getRandom().nextInt(60);
        var home = shelter();
        if (home == null) { if (carried() > 0) dropLoad(); return false; }
        // At a refused door nothing is retried, a carried leftover load included: it goes in after the blocker moved.
        if (doorHeld(home)) return false;
        if (carried() > 0) { // a load left over from an interrupted trip (or a way home that failed): bring it home first, after the pause
            begin(Role.FAMILY, entity.blockPosition(), 0, "leftover_load"); phase = Phase.BACK; return true;
        }
        if (!familyConditions()) return false;
        var household = household(home);
        if (household.provider() != entity || waitsForMate(household)) return false;
        int shortage = shortage(home);
        String departure = household.covered() ? "shared_home" : "sole_caregiver";
        if (!SearchBudget.take(level(),entity,Purpose.FORAGE_TRIP)) {
            scanAfter = entity.tickCount + 5 + entity.getRandom().nextInt(10);
            return false;
        }
        boolean pressing = pilfer.makeshift(storeNeed(home));
        var ground = gatheringGround(home, shortage, pressing);
        BlockPos target = ground == null ? null : ground.spot();
        int r = target == null ? radiusFor(shortage) : Math.max(12, (int) Math.ceil(Math.sqrt(home.getBlockPos().distSqr(target))));
        if (target == null && !pressing) {
            scanAfter = entity.tickCount + 600;
            GameplayLog.limited(entity, "forage", "nothing_better", 1200, "start refused reason=nothing_worth_the_way food={} home={}",
                    home.food(), home.getBlockPos());
            return false;
        }
        if (target == null) {
            scanAfter = entity.tickCount + 600;
            GameplayLog.limited(entity,"forage","no_meadow",1200,"start refused reason=no_meadow radius={} home={}",r,home.getBlockPos());
            // Nothing left to graze within reach: a failed outing for the leader's check, at most once per quarter day.
            var group = entity.settlement().group();
            long now = level().getGameTime();
            if (now - noMeadowAt >= 6000) {
                noMeadowAt = now;
                if (group != null) group.commons.outing(false);
                entity.settlement().noteEmptyForage(true);
            }
            return false;
        }
        GameplayLog.event(entity,"forage","household provider={} covered={} food={} target={} urgency={}",
                entity.getUUID(),household.covered(),home.food(),HouseholdStores.target(home),household.provision().childFoodUrgency(entity));
        begin(Role.FAMILY, target, r, departure);
        return true;
    }
    /**
     * The walk to {@code goal} (home) is refused because it was given up for a body standing in the way (asleep, busy): wait as long as the own
     * patience lasts, then set the load down outside rather than carry it round in circles. The walk stays refused until that body moves,
     * leaves or dies, so nothing is retried before. True while held (the route failure is not counted).
     */
    private boolean heldAtDoor(BlockPos goal) {
        if (!(entity.getNavigation() instanceof YukkuriGroundNavigation ground) || !ground.refuses(Vec3.atBottomCenterOf(goal))) return false;
        waitForOther();
        return true;
    }
    /** One tick of the wait for the body in the way. An empty mouth has nothing to wait to deliver: its trip ends at once. */
    private void waitForOther() {
        if (carried() == 0 || ++doorWait >= 3 * entity.life().personality().waitingTicks()) giveUp("door_held");
    }
    /** The way to the own door or pile was given up for a body that has not moved since: a new trip would only end at the same door. */
    private boolean doorHeld(ShelterBlockEntity home) {
        if (!(entity.getNavigation() instanceof YukkuriGroundNavigation ground)) return false;
        var pile = home.pile();
        return ground.refuses(Vec3.atBottomCenterOf(outside(home))) || pile != null && ground.refuses(Vec3.atBottomCenterOf(pile.standCell()));
    }
    private void begin(Role who, BlockPos target, int r, String why) {
        var home = shelter();
        this.role = who; this.dest = target; this.radius = r; this.home = home == null ? entity.blockPosition() : home.getBlockPos();
        this.phase = Phase.OUT; this.reason = why; this.startedAt = level().getGameTime();
        this.deadline = startedAt + MAX_TRIP_TICKS;
        this.ticks = failures = barren = far = doorWait = 0; trips++;
        this.levy = -1; this.gathered = 0; this.storeAim = null; this.leftHome = false;
        GameplayLog.event(entity,"forage","begin role={} phase={} reason={} home={} destination={} radius={} deadline={}",role,phase,reason,this.home,dest,radius,deadline);
    }
    /** Stage a household outing for an adult already standing at the meadow. The selector runs it normally. */
    public boolean startAtMeadow() {
        var home = shelter();
        var meadow = entity.blockPosition();
        if (outing() || home == null || leavingHome(home) || !entity.family().adult()
                || !entity.isAlive() || !entity.life().dryStand(meadow)) return false;
        begin(Role.FAMILY, meadow, (int) Math.ceil(Math.sqrt(home.getBlockPos().distSqr(meadow))), "already_out");
        return true;
    }
    /** Joins the communal hunt: walk to the gathering point, then out behind the leader. */
    private void beginHunt(Commons.Hunt hunt) {
        boolean chief = entity.getUUID().equals(hunt.chief);
        this.role = chief ? Role.CHIEF : Role.HUNTER; this.dest = hunt.dest; this.radius = hunt.radius; this.home = hunt.muster;
        this.hunting = true; this.reason = chief ? "hunt_chief" : "hunt_member";
        this.phase = hunt.phase == Commons.HuntPhase.MUSTER ? Phase.MUSTER : Phase.OUT;
        this.startedAt = level().getGameTime();
        this.deadline = Math.max(hunt.deadline, startedAt + CommonHunt.HUNT_TICKS);
        this.ticks = failures = barren = far = doorWait = 0; trips++;
        this.levy = -1; this.gathered = 0; this.storeAim = null; this.leftHome = false;
        GameplayLog.event(entity,"forage","begin role={} phase={} reason={} muster={} destination={} deadline={}",role,phase,reason,this.home,dest,deadline);
    }
    @Override public boolean stillValid() {
        if (phase == Phase.NONE || !body() || entity.bereaving()) return false;
        if (urgent()) { recoveringNeeds = true; return false; }
        var own = shelter();
        if (own != null && entity.status().reactions().threat().seal().blocksForage(own)) return false;
        if (!canCarryForage()) return false; // the state survives; the goal resumes when the mouth is available
        return true;
    }
    private void beginPrepared() {
        ticks = 0;
        // Up to 45% faster for a hungry child, in the same range as the ordinary emergency pace.
        pace = hunting ? 1 : 1 + .45 * FamilyProvision.atHomeOf(entity).childFoodUrgency(entity);
        GameplayLog.limited(entity,"forage","active",200,"goal active phase={} reason={} carried={} elapsed={} pace={}", () -> new Object[]{phase,reason,carried(),away(),pace});
    }
    @Override public void end(String stopReason) {
        SearchBudget.cancel(level(),entity,Purpose.FORAGE_TRIP,0);
        plants.stop(); contact.reset(); pileTravel.stop(); travelWalk.stop(); entity.getNavigation().stop();
        leftHome = false;
        if (hunting) { var hunt = CommonHunt.of(entity); if (hunt != null) hunt.mustered.remove(entity.getUUID()); } // a paused hunter is no longer at the muster point
        // A trip is not cancelled by an interruption; it lapses only through its own deadline (see tick).
        if (phase != Phase.NONE && level().getGameTime() > deadline + LAPSE_TICKS) giveUp("lapsed");
        else if(phase!=Phase.NONE)GameplayLog.limited(entity,"forage","paused",200,
                "goal paused phase={} reason={} carried={} nutrition={} energy={} mealTicks={} panic={}",
                phase,reason,carried(),entity.life().nutrition(),entity.life().energy(),entity.life().mealTicks(),entity.isPanicking());
    }

    private void finish(boolean ok) {
        GameplayLog.event(entity,"forage","end ok={} phase={} reason={} role={} gathered={} carried={} elapsed={} farthest={}",
                ok,phase,reason,role,gathered,carried(),away(),far);
        if (hunting) { CommonHunt.done(entity, reason); hunting = false; }
        // A family trip reports to the community: food brought back, or an empty return from a barren or unreachable meadow.
        else if (role == Role.FAMILY) {
            var group = entity.settlement().group();
            if (group != null && (gathered > 0 || FAILED.contains(reason))) group.commons.outing(gathered > 0);
            if (gathered > 0) entity.settlement().noteFoundFood(dest != null ? dest : entity.blockPosition(), gathered >= 3 ? 6 : 3, far);
            else if (FAILED.contains(reason)) {
                boolean barrenTrip = "barren".equals(reason);
                if (barrenTrip) pilfer.noteBare(dest != null ? dest : entity.blockPosition(), level().getGameTime());
                entity.settlement().noteEmptyForage(barrenTrip);
            }
        }
        gathered = 0; levy = -1;
        storeAim = null;
        if (carried() == 0) ownedLoad.clear();
        if (ok) lastTrip = level().getGameTime();
        else { lastTrip = level().getGameTime() - STOCK_INTERVAL / 2; scanAfter = entity.tickCount + 200; }
        plants.stop(); contact.reset(); pileTravel.stop(); travelWalk.stop();
        phase = Phase.NONE; ticks = 0; dest = null; leftHome = false;
    }
    private static final Set<String> FAILED = Set.of("barren", "late", "no_route", "no_route_home", "lapsed");
    /** A way home that fails keeps the family's load in the mouth (it is brought on after the pause); the other endings drop it. */
    private void giveUp(String why) { reason = why; if (!"no_route_home".equals(why)) dropLoad(); finish(false); }
    public void abortOnDanger(String why) {
        if (!outing() && carried() == 0) return;
        // Running with what it took: the fright of being caught does not open its mouth.
        if ("fright".equals(why) && pilfer.holdsOn()) return;
        reason = why;
        dropLoad();
        if (outing()) finish(false);
    }
    /** Sets the whole load down where it stands (to free the mouth for a moment); what could not go down stays held. */
    List<ItemEntity> putDownLoad() {
        var drops = new ArrayList<ItemEntity>();
        while (carried() > 0) {
            var drop = ItemContact.releaseSupported(entity, load(), 0);
            if (drop == null) break;
            drops.add(drop);
            GameplayLog.event(entity, "forage", "set down item={} count={} drop={}", load().getItem(), load().getCount(), drop.getUUID());
            mouth().takeFirst(FORAGE);
        }
        return drops;
    }

    void recoverLoad(List<ItemEntity> drops) {
        for (var drop : drops) {
            if (!drop.isAlive() || !canCarryForage() || !entity.getBoundingBox().inflate(.15).intersects(drop.getBoundingBox())) continue;
            int count = drop.getItem().getCount();
            add(drop.getItem().copy());
            entity.take(drop, count);
            drop.discard();
            GameplayLog.event(entity, "forage", "recovered item={} count={} drop={}", drop.getItem().getItem(), count, drop.getUUID());
        }
    }

    private void recordOwned(ItemStack portion) {
        for (var stack : ownedLoad) {
            if (ItemStack.isSameItemSameComponents(stack, portion)) { stack.grow(portion.getCount()); return; }
        }
        ownedLoad.add(portion.copy());
    }
    private int ownedCount(ItemStack sample) {
        int total = 0;
        for (var stack : ownedLoad) if (ItemStack.isSameItemSameComponents(stack, sample)) total += stack.getCount();
        return total;
    }
    private void consumeOwned(ItemStack sample, int count) {
        int left = count;
        for (var it = ownedLoad.iterator(); it.hasNext() && left > 0;) {
            var stack = it.next();
            if (!ItemStack.isSameItemSameComponents(stack, sample)) continue;
            int take = Math.min(left, stack.getCount());
            stack.shrink(take);
            left -= take;
            if (stack.isEmpty()) it.remove();
        }
    }
    /** Apologising drops only the portions taken from owned ground, leaving unowned finds in the mouth. */
    private void dropOwnedLoad() {
        if (ownedLoad.isEmpty()) return;
        var keeping = new ArrayList<ItemStack>();
        while (carried() > 0) {
            var stack = mouth().takeFirst(FORAGE);
            int dropCount = Math.min(stack.getCount(), ownedCount(stack));
            if (dropCount > 0) {
                var dropping = stack.copyWithCount(dropCount);
                var drop = ItemContact.releaseSupported(entity, dropping, 100);
                if (drop != null) {
                    GameplayLog.event(entity, "forage", "drop item={} count={} reason={} drop={}",
                            dropping.getItem(), dropCount, reason, drop.getUUID());
                    consumeOwned(stack, dropCount);
                    stack.shrink(dropCount);
                } else {
                    GameplayLog.limited(entity, "forage", "drop_refused", 200, "drop refused count={} reason={}", dropCount, reason);
                }
            }
            if (!stack.isEmpty()) keeping.add(stack);
        }
        keeping.forEach(this::add);
        if (carried() == 0) ownedLoad.clear();
    }

    private void dropLoad() {
        while (carried() > 0) {
            var drop = ItemContact.releaseSupported(entity, load(), 100);
            if (drop == null) {
                GameplayLog.limited(entity,"forage","drop_refused",200,"drop refused count={} reason={}",carried(),reason);
                return;
            }
            GameplayLog.event(entity,"forage","drop item={} count={} reason={} drop={}",load().getItem(),load().getCount(),reason,drop.getUUID());
            var taken = mouth().takeFirst(FORAGE);
            consumeOwned(taken, taken.getCount());
        }
        ownedLoad.clear();
    }

    // ---- the trip itself ----
    @Override public Step advance() {
        stepBody();
        return phase != Phase.NONE && stillValid() ? Step.RUNNING : Step.DONE;
    }
    private void stepBody() {
        if (phase == Phase.NONE) return;
        ticks++;
        var level = level(); long now = level.getGameTime();
        var home = shelter();
        ShelterBlockEntity displaced = null;
        if (!hunting && (home == null || !home.getBlockPos().equals(this.home))) {
            var raw = entity.habitat().shelter();
            if (raw != null && raw.getBlockPos().equals(this.home) && entity.habitat().displacedAtHome(raw)) {
                displaced = raw;
                if (DenTakeover.perceivesIntruder(entity, displaced)) {
                    if (!load().isEmpty() && !entity.habitat().absorbForageLoad()) putDownLoad();
                    entity.habitat().noteTakeoverDiscovered(displaced.getBlockPos());
                    reason = "home_taken";
                    finish(false);
                    return;
                }
                if (DenTakeover.perceivesOnlyOwnFamily(entity, displaced) && entity.habitat().choose(displaced)) {
                    if (!load().isEmpty() && !entity.habitat().absorbForageLoad()) putDownLoad();
                    entity.habitat().clearDiscoveredTakeover();
                    GameplayLog.event(entity, "habitat", "den reclaimed own_family den={}", displaced.getBlockPos().toShortString());
                    reason = "own_family";
                    finish(false);
                    return;
                }
            } else {
                giveUp("home_lost");
                return;
            }
        }
        var activeDen = home != null ? home : displaced;
        far = (int) Math.max(far, Math.sqrt(entity.blockPosition().distSqr(this.home)));
        if (hunting) {
            var hunt = CommonHunt.of(entity);
            if (hunt == null || hunt.phase == Commons.HuntPhase.IDLE || !hunt.party.contains(entity.getUUID())) {
                if (phase == Phase.MUSTER || carried() == 0) { finish(false); return; }
                if (phase != Phase.BACK) recall("hunt_over");
            } else if (hunt.phase == Commons.HuntPhase.RETURN && phase != Phase.BACK) recall("chief_recall");
            if (phase == Phase.MUSTER) { muster(hunt); return; }
        }
        if (phase != Phase.BACK) {
            var temp = entity.life().temperature();
            long dayTime = level.getDayTime() % 24000L;
            boolean wet = Sky.open(level, entity.blockPosition()).wet();
            boolean coldRecall = WinterPolicy.shouldRecallForCold(temp.freezing(), temp.shouldHeadHomeForWarmth(), dayTime);
            String why = now >= deadline ? "late" : dayTime >= 12000 ? "dusk" : wet ? "rain"
                    : coldRecall ? "cold" : entity.life().nutrition() < 30 ? "hungry" : null;
            if (why != null) { recall(why); }
        }
        if (phase == Phase.GATHER || phase == Phase.BACK) mindTheOwner();
        if (ticks % 40 == 0 && phase != Phase.MUSTER) glance();
        switch (phase) {
            case OUT -> {
                if (!hunting && ForageThreat.threatZone(entity, dest)) { recall("threat_zone"); return; }
                // From inside the burrow the straight line to the meadow runs through the hill: walk out of the mouth first.
                // Once out, latch leftHome so turning toward the meadow never paces back and forth across the doorway.
                if (!hunting && activeDen != null) {
                    if (!leftHome) {
                        if (ForageExit.needsExitWalk(hunting, leftHome, leavingHome(activeDen))) {
                            travel(outside(activeDen), () -> !leavingHome(activeDen));
                            leftHome = ForageExit.leftHome(leftHome, activeDen.holds(entity), leavingHome(activeDen));
                            return;
                        }
                        leftHome = true;
                    }
                }
                if (horizontal(dest) < 6) {
                    travelWalk.stop();
                    phase = Phase.GATHER; ticks = 0; barren = 0; plants.stop();
                    GameplayLog.event(entity,"forage","phase=OUT -> GATHER destination={} elapsed={}",dest,away());return;
                }
                // A hunter keeps behind its leader on the way out.
                var chief = role == Role.HUNTER ? CommonHunt.chief(entity) : null;
                if (chief != null && chief.forageTrip() != null && chief.forageTrip().phase() == Phase.OUT && entity.distanceToSqr(chief) > 7 * 7) { travel(chief.blockPosition()); return; }
                var aim = dest; // the walk is still asked how far it got while the trip is being ended and dest is gone
                travel(aim, () -> horizontal(aim) < 6);
            }
            case GATHER -> gather(activeDen);
            case BACK -> {
                if (hunting) backToStore();
                else if (displaced != null) backDisplaced(displaced);
                else back(home);
            }
            default -> { }
        }
    }
    /** On the way it takes in what grows about it, within the search budget, and remembers safe good places it actually sees. */
    private void glance() {
        if (!SearchBudget.take(level(), entity, Purpose.FORAGE_TRIP)) return;
        var found = new ArrayList<BlockPos>();
        var centre = entity.blockPosition();
        var level = level();
        for (int dx = -GLANCE; dx <= GLANCE; dx++) for (int dz = -GLANCE; dz <= GLANCE; dz++)
            if (level.hasChunkAt(centre.getX() + dx, centre.getZ() + dz))
                WildFood.column(level, centre.getX() + dx, centre.getZ() + dz, centre.getY(), pos -> {
                    var kind = WildFood.kind(level.getBlockState(pos));
                    if (kind != null && kind != WildFood.Kind.GRASS && Senses.sees(entity, pos, Cue.Need.FOOD)) found.add(pos);
                });
        if (found.isEmpty()) return;
        var safe = ForageThreat.plantSites(entity, found).toList();
        if (!safe.isEmpty()) pilfer.note(pilfer.rank(safe, GLANCE, false).finds());
    }
    private double horizontal(BlockPos pos) { return Math.sqrt(Math.max(0, entity.distanceToSqr(Vec3.atBottomCenterOf(pos)) - Math.pow(entity.getY() - pos.getY(), 2))); }
    /** Stepwise travel through the shared dry-leg walker, with failure handling kept at the boundary. */
    private void travel(BlockPos goal) {
        travel(goal, () -> horizontal(goal) <= 2.5);
    }
    private void travel(BlockPos goal, BooleanSupplier reached) {
        pileTravel.stop();
        var stand = Vec3.atBottomCenterOf(goal);
        IntentRunner.Result move = null;
        if (travelWalk.admits(entity, stand)) {
            move = travelWalk.tick("forage_trip", entity, stand, pace, reached);
            if (move == IntentRunner.Result.RUNNING || move == IntentRunner.Result.DONE) {
                if (move == IntentRunner.Result.DONE) failures = doorWait = 0;
                return;
            }
        }
        travelWalk.stop();
        if (phase == Phase.BACK && storeAim == null && heldAtDoor(goal)) return;
        if (routeLost(move)) { if (phase == Phase.OUT) recall("no_route"); else if (storeAim != null) skipLevy("levy_no_route"); else giveUp("no_route_home"); }
    }
    /** One more failed way; true at the fourth. While the retry gate stays closed ({@code walked} null) only each recheck counts,
     *  or a moment's jostle in the doorway would use up all four in four ticks. */
    private boolean routeLost(@Nullable IntentRunner.Result walked) {
        long now = level().getGameTime();
        if (walked == null && now - failedAt < TravelRetry.ROUTE_RECHECK_TICKS) return false;
        failedAt = now;
        if (++failures < 4) return false;
        failures = 0;
        return true;
    }
    private void gather(ShelterBlockEntity home) {
        if (!canCarryForage()) return;
        if (!hunting && ForageThreat.threatZone(entity, dest)) { recall("threat_zone"); return; }
        if (!hunting && plants.active() && ForageThreat.threatZone(entity, plants.source())) {
            plants.stop();
            entity.getNavigation().stop();
        }
        // Cheek pouches (Reimu only) carry two extra portions per extra cheek slot.
        int portions = role == Role.FAMILY ? 4 + Math.round(entity.life().personality().boldness() / 50f) : 6;
        int cap = portions + MouthOccupancy.cheekExtra(entity);
        if (carried() >= cap) { recall("full"); return; }
        if (!plants.harvesting() && pickUp()) return;
        if (!plants.active()) {
            if (ticks % 5 != 0) return;
            boolean grass = pilfer.makeshift(storeNeed(home));
            var ranked = new Pilfer.Ranked[1];
            boolean found = plants.findFood(dest, GATHER_REACH, pos -> WildFood.kind(level().getBlockState(pos)) != null,
                    finds -> {
                        ranked[0] = pilfer.rank(finds, 2 * GATHER_REACH, grass);
                        return ranked[0].finds();
                    }, Math.min(2, cap - carried()));
            if (ranked[0] != null) {
                pilfer.note(ranked[0].finds());
                if (ranked[0].left() != null) pilfer.leave(ranked[0].left());
                pilfer.ask(ranked[0].ask());
                if (ranked[0].finds().isEmpty()) pilfer.visited(dest, true);
            }
            if (!found) {
                if (!plants.refused() && ++barren >= 4) recall(carried() == 0 ? "barren" : "enough");
                else if (ticks > 40 && !plants.refused() && horizontal(dest) > 5) travel(dest);
                return;
            }
            barren = 0;
        }
        var source = plants.source();
        var portion = plants.tick();
        if (portion.isEmpty()) return;
        var kind = plants.picked();
        boolean owned = pilfer.took(source, kind, portion);
        keep(portion, owned);
    }
    /** Eats on the spot when hungry; the rest goes into the load (tracking portions taken from owned ground). */
    private void keep(ItemStack portion, boolean owned) {
        if (carried() == 0 && portion.getCount() == 1 && entity.life().nutrition() < OWN_MEAL_NUTRITION
                && entity.life().beginMeal(portion, null, false)) return;
        gathered += portion.getCount();
        add(portion);
        if (owned) recordOwned(portion);
    }
    /** Food lying about near the gathering ground: one portion of it into the load. False when there is none to go to. */
    private boolean pickUp() {
        if (lying == null || !lying.isAlive()) {
            if (ticks % 20 != 1) return false;
            lying = level().getEntitiesOfClass(ItemEntity.class, new AABB(dest).inflate(GATHER_REACH, 3, GATHER_REACH),
                    item -> item.isAlive() && !item.hasPickUpDelay() && entity.life().seeksFood(item.getItem())
                            && !FoodTaste.grass(item.getItem()) && Senses.sees(entity, item, Cue.Need.FOOD) && !pilfer.leavesPicnic(item)
                            && travelWalk.admits(entity, item.position())).stream()
                    .min(Comparator.comparingDouble(entity::distanceToSqr)).orElse(null);
            pilfer.ask(pilfer.picnicToAsk(GATHER_REACH));
            if (lying == null) return false;
            plants.stop();
        }
        var item = lying;
        if (!ItemContact.reaches(entity, item)) {
            var move = travelWalk.tick("forage_pickup", entity, item.position(), pace, () -> ItemContact.reaches(entity, item));
            if (move != IntentRunner.Result.RUNNING && move != IntentRunner.Result.DONE) { travelWalk.stop(); lying = null; }
            return lying != null;
        }
        travelWalk.stop();
        var portion = item.getItem().copyWithCount(1);
        boolean owned = pilfer.tookPicnic(item, portion);
        var rest = item.getItem().copy();
        rest.shrink(1);
        entity.take(item, 1);
        if (rest.isEmpty()) item.discard();
        else item.setItem(rest);
        GameplayLog.event(entity, "forage", "picked up item={} count=1 drop={}", portion.getItem(), item.getUUID());
        lying = null;
        keep(portion, owned);
        return true;
    }
    /** Sees or hears somebody coming for what it took from their field: it runs with it, puts it down, or talks back. */
    private void mindTheOwner() {
        if (ticks % 10 != 0) return;
        var how = pilfer.caught();
        if (how == null || !how.flees()) return;
        if (!how.keepsFood()) { reason = "caught_sorry"; dropOwnedLoad(); }
        recall("caught");
        pace = FLEE_PACE;
    }
    /** Walk back toward a displaced home without touching someone else's pile until the takeover is actually perceived. */
    private void backDisplaced(ShelterBlockEntity displaced) {
        if (carried() > 0 && levy < 0) levy = Levy.portions(carried(), Levy.rate(entity, false));
        if (levy > 0 && carried() > 0 && payLevy(null)) return;
        if (!displaced.holds(entity) && horizontal(outside(displaced)) > 2.5) {
            travel(outside(displaced));
            return;
        }
        travel(displaced.getBlockPos());
    }
    private void back(ShelterBlockEntity home) {
        if (carried() > 0 && levy < 0) levy = Levy.portions(carried(), Levy.rate(entity, false));
        if (levy > 0 && carried() > 0 && payLevy(home)) return;
        var pile = carried() == 0 ? home.pile() : home.ensurePile();
        if (carried() == 0 || pile == null) {
            BlockPos door = home.entrance();
            if (horizontal(door) < 3 || horizontal(this.home) < 3) {
                if (carried() == 0) finish(false);
                else giveUp("no_pile");
                return;
            }
            travel(door); return;
        }
        // Back from the meadow: to the mouth first (the store is inside the hill), then in to the pile. The way in may lead
        // away from the mouth again: once begun it is walked to its end.
        if (!pileTravel.active()) {
            if (!home.holds(entity) && horizontal(outside(home)) > 2.5) { travel(outside(home)); return; }
            if (horizontal(pile.standCell()) > 6) { travel(pile.standCell()); return; }
        }
        if (!contact.near(pile)) {
            travelWalk.stop();
            contact.reset();
            var stand = Vec3.atBottomCenterOf(pile.standCell());
            IntentRunner.Result result = null;
            if (pileTravel.admits(entity, stand)) {
                result = pileTravel.tickPassing("forage_pile", entity, stand, pace, () -> contact.near(pile));
                if (result != IntentRunner.Result.EXHAUSTED && result != IntentRunner.Result.LOST) {
                    doorWait = 0;
                    if (result == IntentRunner.Result.DONE) failures = 0;
                    return;
                }
            }
            pileTravel.stop();
            if (heldAtDoor(pile.standCell())) return;
            if (routeLost(result)) giveUp("no_route_home");
            return;
        }
        travelWalk.stop();
        switch (contact.tick(pile, pileTravel)) {
            case MOVING -> { return; }
            case WAITING -> { waitForOther(); return; }
            case BLOCKED -> { if (routeLost(null)) giveUp("no_route_home"); return; }
            case ARRIVED -> {}
        }
        int before = carried();
        var keeping = new ArrayList<ItemStack>();
        while (carried() > 0) {
            var taken = mouth().takeFirst(FORAGE);
            var rest = home.returnFood(taken.copy());
            int movedHere = taken.getCount() - rest.getCount();
            if (movedHere > 0) consumeOwned(taken, movedHere);
            if (!rest.isEmpty()) keeping.add(rest);
        }
        keeping.forEach(this::add);
        if (carried() == 0) ownedLoad.clear();
        int moved = before - carried();
        if (moved == 0) { giveUp("store_full"); return; }
        Levy.kept(entity, moved);
        GameplayLog.event(entity,"forage","deposit home={} moved={} carried={} stock={}",home.getBlockPos(),moved,carried(),home.food());
        entity.species().countStock(home.food());
        arrived();
    }

    /**
     * On the way back: carry {@link #levy} portions into the common store first. True while still walking or at the
     * pile; false once paid or skipped (store full or the own pile, unreachable, too late), the rest then goes home.
     */
    private boolean payLevy(ShelterBlockEntity own) {
        var level = level();
        var group = entity.settlement().group();
        var pile = group == null ? null : CommonStore.nearest(level, group, entity.blockPosition(),
                p -> mouth().items(FORAGE).stream().anyMatch(held -> p.foodSpace(held) > 0));
        var ownPile = own == null ? null : own.pile();
        if (pile == null || ownPile != null && ownPile.getBlockPos().equals(pile.getBlockPos())) { levy = 0; storeAim = null; return false; }
        if (level.getGameTime() >= deadline + 1200) { skipLevy("levy_late"); return false; }
        storeAim = pile.standCell();
        if (!pileTravel.active() && horizontal(pile.standCell()) > 14) { travel(pile.standCell()); return true; }
        if (!contact.near(pile)) {
            travelWalk.stop();
            contact.reset();
            var stand = Vec3.atBottomCenterOf(pile.standCell());
            if (!pileTravel.admits(entity, stand)) { skipLevy("levy_no_route"); return false; }
            var result = pileTravel.tickPassing("forage_levy", entity, stand, pace, () -> contact.near(pile));
            if (result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST) { skipLevy("levy_no_route"); return false; }
            return true;
        }
        travelWalk.stop();
        pileTravel.stop();
        if (!contact.tick(pile)) return true;
        int owed = Math.min(levy, carried()), paid = 0;
        var keeping = new ArrayList<ItemStack>();
        while (carried() > 0) {
            var stack = mouth().takeFirst(FORAGE);
            int give = Math.min(owed - paid, stack.getCount());
            if (give > 0) {
                int accepted = give - pile.returnFood(stack.copyWithCount(give)).getCount();
                paid += accepted;
                if (accepted > 0) consumeOwned(stack, accepted);
                stack.shrink(accepted);
            }
            if (!stack.isEmpty()) keeping.add(stack);
        }
        keeping.forEach(this::add);
        if (carried() == 0) ownedLoad.clear();
        if (hunting) CommonHunt.delivered(entity, paid);
        Levy.paid(entity, paid, hunting);
        GameplayLog.event(entity,"forage","levy store={} requested={} paid={} carried={} hunting={}",pile.getBlockPos(),owed,paid,carried(),hunting);
        levy = 0; storeAim = null; contact.reset();
        return false;
    }
    private void skipLevy(String why) {
        GameplayLog.event(entity,"forage","levy skipped reason={} owed={} store={} carried={}",why,levy,storeAim,carried());
        levy = 0; storeAim = null; contact.reset(); pileTravel.stop();
        if (hunting) { var own = shelter(); if (own != null) toHome(own, why); else giveUp(why); }
    }
    /** A hunter that has paid its levy takes the rest of the load home like a family forager. */
    private void toHome(ShelterBlockEntity own, String why) {
        CommonHunt.kept(entity, carried());
        CommonHunt.done(entity, why);
        hunting = false; this.home = own.getBlockPos(); reason = why; storeAim = null; levy = 0;
        GameplayLog.event(entity,"forage","hunt handoff home={} reason={} carried={}",home,why,carried());
        contact.reset(); pileTravel.stop();
    }
    /** At the gathering point until the leader sets off. */
    private void muster(Commons.Hunt hunt) {
        if (hunt != null && hunt.phase == Commons.HuntPhase.OUT) {
            phase = Phase.OUT; ticks = 0; deadline = Math.max(deadline, hunt.deadline);
            GameplayLog.event(entity,"forage","phase=MUSTER -> OUT destination={} deadline={}",dest,deadline);return;
        }
        if (horizontal(this.home) > 4) { failures = 0; if (hunt != null) hunt.mustered.remove(entity.getUUID()); travel(this.home); } // waiting never counts as a failed route
        else {
            if (hunt != null) hunt.mustered.add(entity.getUUID());
            if (!entity.getNavigation().isDone()) entity.getNavigation().stop();
        }
    }
    /**
     * A hunter's way back: the levy into the common store (a granary pile of the site, or the leader's store), then the
     * rest home. A hunter without a home of its own gives everything to the commons.
     */
    private void backToStore() {
        if (carried() == 0) { arrivedHunt(); return; }
        var own = shelter();
        if (levy < 0) levy = own == null ? carried() : Levy.portions(carried(), Levy.rate(entity, true));
        if (levy > 0) {
            if (payLevy(own)) return;
            if (!hunting) return; // the levy could not be paid and the hunter was sent home
        }
        if (carried() == 0) { arrivedHunt(); return; }
        if (own == null) { dropLoad(); arrivedHunt(); return; }
        toHome(own, "levy_paid");
    }
    private void arrivedHunt() {
        delivered++;
        if (carried() > 0) dropLoad();
        if (role != Role.CHIEF) entity.mind().felt(EmotionEvent.COMFORTED); Performances.play(entity, "joy.hunt_harvest", Facts.of(role == Role.CHIEF ? "hunt_back" : ""));
        finish(true);
    }
    /** A standing point two cells out from the mouth, on the open side. */
    private static BlockPos outside(ShelterBlockEntity home) { return home.entrance().relative(home.facing(), 2); }
    private boolean leavingHome(ShelterBlockEntity home) {
        BlockPos at = entity.blockPosition();
        BlockPos entrance = home.entrance();
        return home.holds(entity) || at.equals(entrance) || at.equals(entrance.relative(home.facing()));
    }
    private void arrived() {
        delivered++;
        if (carried() > 0) dropLoad(); // the store is full: whatever is left stays on the floor at the burrow mouth
        entity.mind().felt(EmotionEvent.COMFORTED); Performances.play(entity, "joy.forage_smooth", Facts.of(""));
        finish(true);
    }
}
