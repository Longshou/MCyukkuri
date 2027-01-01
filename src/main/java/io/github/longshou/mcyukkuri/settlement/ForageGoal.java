package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.world.SearchBudget.Purpose;
import javax.annotation.Nullable;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.DriveMath;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.FoodNoticeGoal;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.life.NeedDesire;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.life.WinterPolicy;
import io.github.longshou.mcyukkuri.life.YukkuriConfig;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.pet.social.BadgeArcs;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.LearnedFear;
import io.github.longshou.mcyukkuri.status.RainShelter;
import io.github.longshou.mcyukkuri.status.Sky;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import io.github.longshou.mcyukkuri.status.WeatherReaction;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Path;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.HungerFace;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import io.github.longshou.mcyukkuri.rare.MyonLife;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.perception.VigilanceMath;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.VanillaGameEvent;

/**
 * Finite wild food: one reachable plant becomes one real meal, subject to mob griefing. Searches are staggered per
 * animal, share the server-wide {@link SearchBudget}, test a hunger-driven number of paths, and skip tufts in
 * the remembered threat zone ({@link ForageThreat}); nothing is reserved: the first body at a plant eats it and the others rescan.
 */
public final class ForageGoal extends DriveGoal {
    private final YukkuriEntity entity;
    private BlockPos target;
    /** The dry cell the body takes {@link #target} from: the plant itself on land, the bank above a water plant. */
    private BlockPos stand;
    private BlockPos searchSpot;
    /** A place it remembers good things at and is going to, and the nearest it has come to it. */
    private BlockPos known;
    private double knownNearest;
    private Vec3 walkStart;
    private boolean running, finished;
    /** Ticks elapsed in this search with no food perceived yet, and ticks spent neither moving, eating nor waiting on anything named. */
    private int elapsed, idleWaitTicks;
    private Vec3 progressAnchor;
    private long scanAfter, bitePauseUntil;
    /** Ticks spent waiting at a food holder's hand that cannot be asked (counted in the 10-tick attend steps). */
    private int parked;
    /** Until this game time a stray that gave up waiting at a hand ignores hands (and the pull toward them). */
    private long giveUpUntil;
    /** The last scan of this run found no food it could walk to (cleared when the run stops). */
    private boolean scanMissed;
    /** The remembered empty search passed grass over: once hunger presses for it, the ground is searched again. */
    private boolean missedWithoutGrass;
    private int emptyReportedAt;
    /** Currently walking to or waiting at a visible player holding edible food during this search. */
    private boolean attendingHolder;
    /** A search that came up empty here: trust drops as hunger deepens until the body retries, moves off or finds a way. */
    private final HungerDrive.FruitlessSearch fruitless = new HungerDrive.FruitlessSearch();
    private int sweepRetry;
    private record Unreachable(long at, double distance, double fromX, double fromY, double fromZ, boolean canSpring, boolean swims) {}
    /** Plants that failed pathing recently, rotated out so starving scans work through later candidates and fading as hunger, position or means change. */
    private static final int UNREACHABLE_MAX = 64;
    private final java.util.LinkedHashMap<BlockPos, Unreachable> unreachablePlants = new java.util.LinkedHashMap<>();
    private final HungerFace.Hold faceHold = new HungerFace.Hold();
    private final GoTo.Travel targetWalk = new GoTo.Travel(), holderWalk = new GoTo.Travel();
    private boolean holderWalking;
    public ForageGoal(YukkuriEntity entity) {
        super(entity);
        this.entity = entity; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        // Scan budgeting must not delay ownership of the hunger-driven search.
    }
    /** A proposed target can precede start; running ownership is checked outside this pure query. */
    @Nullable public String activity() {
        if (entity.life().mealTicks() > 0) return entity.life().activity();
        return running ? Behaviors.FORAGE_SEEK : null;
    }
    /** True while this search actually perceives a specific food target (claimed plant or visible food holder). */
    public boolean perceivedFood() { return running && (target != null || attendingHolder); }
    /** World stand of the currently claimed plant target, or null when no plant target is held. */
    @Nullable public Vec3 perceivedFoodSpot() { return running && target != null ? Vec3.atBottomCenterOf(stand != null ? stand : target) : null; }
    /** Horizontal/3D distance to the currently targeted plant, or Infinity when no plant target is held. */
    public double targetDistance() { return running && target != null ? Math.sqrt(entity.blockPosition().distSqr(stand != null ? stand : target)) : Double.POSITIVE_INFINITY; }
    /** Distance from the currently targeted plant back to known warmth (for finishing food two steps away). */
    public double targetDistBack() { return running && target != null ? entity.life().temperature().distBackToWarmth(stand != null ? stand : target) : Double.POSITIVE_INFINITY; }
    /** Ticks elapsed in this search with no food perceived yet. */
    public int searchTicks() { return running && target == null && !attendingHolder ? elapsed : 0; }
    /** Pure read of whether this body remembers an empty search on its current ground. */
    public boolean fruitlessSearch() { return fruitless.held(); }
    private boolean unreachableExpired(Unreachable entry, long now, double pace, float nutrition, boolean canSpring, boolean swims) {
        if (entry.canSpring() != canSpring || entry.swims() != swims) return true;
        if (Math.hypot(entity.getX() - entry.fromX(), entity.getZ() - entry.fromZ()) > HungerDrive.REJECT_MOVED
                || Math.abs(entity.getY() - entry.fromY()) >= 2.0) return true;
        return now - entry.at() >= HungerDrive.unreachableTtl(entry.distance(), pace, nutrition);
    }
    /** Pure read of whether a recent food scan already failed to route to {@code pos}. */
    public boolean isUnreachable(BlockPos pos) {
        var entry = unreachablePlants.get(pos);
        if (entry == null) return false;
        return !unreachableExpired(entry, entity.level().getGameTime(),
                BodyAbility.expectedTravelPace(entity, searchSpeed()),
                entity.life().nutrition(), !BodyAbility.cannotSpring(entity), BodyAbility.swims(entity));
    }
    /** True once a wild search came up empty (until food is found or nutrition recovers above seek threshold). */
    public boolean desperateForWaste() { return fruitless.everEmpty(); }
    /** Forget an empty-search memory once the body itself altered the ground around it. */
    public void forgetFruitless() { fruitless.forget(); sweepRetry = 0; unreachablePlants.clear(); entity.forageTrip().pilfer().forgetBare(); missedWithoutGrass = false; }
    private void markUnreachable(BlockPos pos, long now) {
        var key = pos.immutable();
        double dist = Math.sqrt(entity.blockPosition().distSqr(key));
        var entry = new Unreachable(now, dist, entity.getX(), entity.getY(), entity.getZ(),
                !BodyAbility.cannotSpring(entity), BodyAbility.swims(entity));
        unreachablePlants.remove(key);
        unreachablePlants.put(key, entry);
        while (unreachablePlants.size() > UNREACHABLE_MAX) {
            var it = unreachablePlants.keySet().iterator();
            it.next();
            it.remove();
        }
    }
    /** Held staged face for the active food search (at least {@link HungerFace#MIN_HOLD} ticks per gradual stage). */
    public String heldFace(HungerFace.State state, long tick) { return faceHold.update(state, tick); }

    private ServerLevel level() { return (ServerLevel)entity.level(); }
    /** True while this stray has given up on a hand: no hand, held serving or pull toward one draws it back. */
    public boolean givenUp() { return entity.level().getGameTime() < giveUpUntil; }
    /** Stay at mouth contact for an edible serving while the donor presents it. */
    public void pauseForBite(ItemStack serving) {
        if (running && entity.life().acceptsFood(serving) && !entity.status().reactions().threat().responding()) {
            bitePauseUntil = entity.level().getGameTime() + 2;
            targetWalk.stop();
            SurfaceApproach.halt(entity);
        }
    }

    private Diet diet() { return entity.profile().diet(); }
    /** Somebody may have come into sight on the way: one that would only take unseen lets the field be. */
    private boolean mayTake(BlockPos plant) {
        if (entity.forageTrip().pilfer().mannerAt(plant).takes()) return true;
        entity.forageTrip().pilfer().leave(plant);
        return false;
    }
    private boolean edible(BlockPos pos) {
        return level().hasChunkAt(pos) && diet().grows(level(), pos) && seeksPlants();
    }
    /** Whether it would eat the plant its diet picks (the meadow grass, or an aquatic Marisa's water plants). */
    private boolean seeksPlants() {
        return entity.life().seeksFood(diet().sample()) || diet() == Diet.ORDINARY && entity.life().seeksFood(new ItemStack(Items.SWEET_BERRIES));
    }
    private boolean grazes() { return diet().picks(); }
    /** A parent not yet hungry herself leaves the plants to the meal she owes her hungry child (below 40 her own hunger wins). */
    private boolean feedsChildFirst() { return entity.life().nutrition() >= 40 && entity.family().hasChildAwaitingFeed(); }
    /** A plant out in the cold is worth walking to only while out + eat + back + margin fits before stiffening (or starvation kills sooner). */
    private boolean tooColdToGraze(BlockPos plant) { return tooColdToGraze(entity, plant); }
    static boolean tooColdToGraze(YukkuriEntity entity, BlockPos plant) {
        var temp = entity.life().temperature();
        double feltAtPlant = temp.sample(plant).felt();
        if (!temp.coldAt(plant)) return false;
        var home = entity.habitat().shelter();
        boolean hasStoreFood = home != null && home.usable(entity) && home.hasFoodFor(entity);
        double distOut = Math.sqrt(entity.blockPosition().distSqr(plant));
        double distBack = temp.distBackToWarmth(plant);
        return !WinterPolicy.worthColdTrip(io.github.longshou.mcyukkuri.rare.RareForms.winterActive(entity), true,
                temp.weakestColdTicksLeft(feltAtPlant), entity.life().nutrition(), hasStoreFood,
                temp.exposureShare() * temp.stiffensAt(), distOut, distBack, temp.coldMargin(),
                entity.life().starveTicksLeft());
    }
    /** Rain risk cost for heading to {@code at}: 0 when dry, finite when hungry/bold enough for the hop, Infinity otherwise. */
    static double rainCost(YukkuriEntity entity, BlockPos at) {
        if (!(entity.level() instanceof ServerLevel level) || !Sky.open(level, at).wet() || !Sky.wetsStand(entity, at)) return 0.0;
        if (entity.status().reactions().weather().running()) return Double.POSITIVE_INFINITY;
        float n = entity.life().nutrition(), hp = entity.body().healthRatio();
        boolean storm = level.isThundering();
        int dash = RainShelter.dashMaxRange(n, hp, storm);
        if (dash <= 0 || entity.life().wetness() >= RainShelter.dashWetLimit(n, hp, storm)) return Double.POSITIVE_INFINITY;
        double dist = Math.sqrt(entity.blockPosition().distSqr(at));
        return RainShelter.forageRainCost(n, entity.life().wetness(), hp, entity.life().personality().boldness(), storm, dist,
                entity.life().rainWetGain());
    }
    /** A remembered food place passes the same danger, cold, rain-cost and young-range checks as a seen one. */
    private boolean allowedKnown(BlockPos spot) {
        if (!level().hasChunkAt(spot)) return false;
        var at = diet().stand(entity, spot);
        if (at == null) at = spot;
        if (!level().isPositionEntityTicking(at)) return false;
        var foot = Vec3.atBottomCenterOf(at);
        return !ForageThreat.threatZone(entity, spot)
                && !ForageThreat.threatZone(entity, at)
                && !tooColdToGraze(at)
                && !entity.status().reactions().weather().avoidsFloodWater(at)
                && WeatherReaction.allowsStep(entity, at)
                && TravelRange.babyDestination(entity, at)
                && entity.family().allowsForageWalk(foot)
                && (entity.life().nutrition() < HungerDrive.URGENT || entity.family().allowsIdleWalk(foot))
                && Double.isFinite(rainCost(entity, at));
    }
    private boolean dangerAt(BlockPos spot) {
        if (ForageThreat.threatZone(entity, spot)) return true;
        var at = level().hasChunkAt(spot) ? diet().stand(entity, spot) : null;
        return at != null && ForageThreat.threatZone(entity, at);
    }
    private boolean yieldsToMarch() {
        return entity.life().nutrition() >= 30 && entity.settlement().familyMarching();
    }
    private boolean yieldsToBadgeBeg() {
        return BadgeArcs.running(entity) && BadgeArcs.handlesFoodHunger(entity);
    }
    private boolean baseEligible() {
        float nutrition = entity.life().nutrition();
        return !entity.pet().care().walk().towed()
                && (committed() || !entity.duty().claimed())
                && !entity.isPassenger() && !entity.profile().houseBody() && !entity.family().awaitingLanding()
                && !entity.mind().nonYukkuri()
                && entity.life().mealTicks() == 0 && !entity.life().isSleeping() && !entity.inHostileWater()
                && !entity.groupInteraction().active() && entity.life().raidDen() == null
                && !entity.settlement().duties().pit().penned() && EventHooks.canEntityGrief(level(), entity)
                && grazes() && entity.life().canEat()
                && (nutrition < HungerDrive.URGENT || seeksPlants() && !entity.family().keepsToParent())
                && !SettlementSeasons.forageBlocked(entity) && !feedsChildFirst() && !yieldsToMarch()
                && !yieldsToBadgeBeg() && !entity.forageTrip().provisioningFirst()
                && !entity.mind().feeling().holdsBereavement();
    }

    @Override public Commitment commitment() {
        return running && (target != null || known != null || entity.life().nutrition() < HungerDrive.URGENT) ? Commitment.SOFT : Commitment.NONE;
    }

    @Override protected boolean eligible() {
        if (running) return stillValid();
        return baseEligible() && !searchedOut() && (target != null || known != null || level().getGameTime() >= scanAfter);
    }

    /** This body's proactive forage threshold: cleverer bodies, parents with dependent young and slower bodies look before getting weak. */
    private float seekThreshold() {
        return Math.min(70f, HungerDrive.seekThreshold(entity.life().personality().intelligence(),
                entity.family().hasDependentYoung(), BodyAbility.expectedTravelPace(entity, 1.0))
                + entity.conditions().effects().hungerBonus());
    }
    @Override protected List<Desire> wants() {
        if (!eligible()) return List.of();
        float nutrition = entity.life().nutrition();
        double want = NeedDesire.graze(nutrition, target != null || known != null, running, seekThreshold());
        Tier tier = entity.life().hungryUrgent() ? Tier.URGENT : Tier.ORDINARY;
        // Urgent graze beats ordinary errands but stays below concrete food sites (38), meal (40), winter meal (42) and first_meal (45).
        if (tier == Tier.URGENT) want = Math.min(want, target != null ? 36 : 34);
        return List.of(Desire.offer("forage", "graze", null, want, 0, tier,
                () -> {
                    var at = entity.blockPosition();
                    Object where = target == null && nutrition >= seekThreshold()
                            ? (at.getX() >> 4) + "," + (at.getZ() >> 4)
                            : target == null && nutrition >= HungerDrive.URGENT
                            ? (at.getX() >> 3) + "," + (at.getZ() >> 3) : at;
                    return List.of(where, (int) (entity.life().nutrition() / 10));
                },
                () -> target == null ? "search" : "plant=" + target.toShortString()));
    }

    @Override public double progress() {
        if (!running || target == null || walkStart == null) return 0;
        var dest = Vec3.atBottomCenterOf(target);
        return DriveMath.wayCovered(walkStart.distanceTo(dest), entity.position().distanceTo(dest));
    }

    @Override public boolean refusesWhenDeclined() { return scanMissed; }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        if (!prepare()) return false;
        beginPrepared();
        return true;
    }

    private boolean prepare() {
        scanMissed = false;
        if (entity.isPassenger() || entity.profile().houseBody() || entity.family().awaitingLanding() || entity.life().mealTicks() > 0
                || entity.life().isSleeping() || entity.inHostileWater() || entity.groupInteraction().active()
                || entity.life().raidDen() != null || entity.settlement().duties().pit().penned()
                || !EventHooks.canEntityGrief(level(), entity) || !grazes()) return false;
        if (!entity.life().canEat()) return false;
        if (SettlementSeasons.forageBlocked(entity) || feedsChildFirst() || yieldsToMarch() || entity.forageTrip().provisioningFirst()
                || entity.mind().feeling().holdsBereavement()) return false;
        float seek = seekThreshold();
        if (entity.life().nutrition() >= seek) { fruitless.forget(); sweepRetry = 0; entity.forageTrip().pilfer().forgetBare(); missedWithoutGrass = false; }
        if (searchedOut()) return false;
        scanFood();
        // A body that is not starving still goes some way for what it likes and knows of; starving juveniles sweep instead of waiting.
        if (target == null && (entity.life().nutrition() >= HungerDrive.URGENT && entity.family().keepsToParent()
                || known == null && entity.life().nutrition() >= seek)) return false;
        elapsed = 0; searchSpot = null; parked = 0;
        return true;
    }
    private void scanFood() {
        long now = level().getGameTime();
        if (now < scanAfter) return;
        if (!SearchBudget.take(level(), entity, Purpose.FORAGE)) { scanAfter = now + 20; return; }
        scanAfter = now + Math.max(1, Math.round(40 / MyonLife.forageScale(entity)));
        float n = entity.life().nutrition();
        double scale = MyonLife.forageScale(entity) * entity.life().personality().exploreMultiplier() * HungerDrive.reachScale(n);
        // A body looking for food sees as far as it will sweep (the route cap still bounds what it can walk); beyond the fed reach the scan samples every second column.
        int near = (int)Math.round(TravelRange.search(entity, 6) * scale);
        float seek = seekThreshold();
        findFood(n < seek ? (int)Math.round(TravelRange.search(entity, 12) * scale) : near, near);
        // A non-hungry scan that found no grass waits longer before re-offering instead of churning null <-> graze every 2 s.
        if (target == null && n >= seek) scanAfter = now + 160;
    }
    /** How far the sweep sends a leg: hunger sends it farther, and bare local ground widens the search without sending fed bodies 64 blocks. */
    private int sweepReach() {
        float n = entity.life().nutrition();
        boolean localBare = missedWithoutGrass || entity.forageTrip().pilfer().isBare(entity.blockPosition(), level().getGameTime());
        double boost = FoodPlaces.hungrySweepMultiplier(localBare, n);
        return (int) Math.min(ForageChoice.FAR, Math.round(TravelRange.search(entity, 12) * HungerDrive.reachScale(n) * boost));
    }
    /** The search here already came up empty and would run unchanged: the body rests on its other drives instead of re-running it. Pure read. */
    private boolean searchedOut() {
        float n = entity.life().nutrition();
        if (n >= seekThreshold()) return false;
        if (missedWithoutGrass && entity.forageTrip().pilfer().makeshift(0)) return false;
        return fruitless.stands(entity.getX(), entity.getZ(), sweepReach(), HungerDrive.sweepAttempts(n),
                HungerDrive.retryWidening(entity.life().personality().boldness()),
                n, level().getGameTime(), entity.life().personality().boldness());
    }
    /**
     * A gate, door or trapdoor swung open, or a block broken out, where a body that searched its ground out sees or hears it: the
     * ground has changed, so its next search runs again. Only the event itself counts (no body is told about a way it did not perceive).
     */
    public static void wayOpened(VanillaGameEvent event) {
        var kind = event.getVanillaEvent();
        if (!(event.getLevel() instanceof ServerLevel level) || !kind.is(GameEvent.BLOCK_OPEN) && !kind.is(GameEvent.BLOCK_DESTROY)) return;
        var at = event.getEventPosition();
        var source = BlockPos.containing(at);
        for (var body : level.getEntitiesOfClass(YukkuriEntity.class, new AABB(at, at).inflate(Sight.range(100, true)),
                y -> y.forage().searchedOut())) {
            var via = Senses.perceives(body, at, source, Cue.WAY_OPENED);
            if (via == null) continue;
            body.forage().forgetFruitless();
            GameplayLog.event(body, "forage", "searched ground changed event={} at={} via={} nutrition={}",
                    kind.unwrapKey().map(k -> k.location().getPath()).orElse("?"), source, via, body.life().nutrition());
        }
    }
    /** An empty search is shown once, not borne in silence: a plea at a person it sees, else (starving) the hungry tear. */
    private String showHunger() {
        Player person = null;
        for (var player : level().players()) {
            if (player.isSpectator() || LearnedFear.waryOf(entity, player)
                    || !Senses.sees(entity, player)) continue;
            if (person == null || entity.distanceToSqr(player) < entity.distanceToSqr(person)) person = player;
        }
        if (person != null) {
            entity.getLookControl().setLookAt(person, 20, 20);
            Performances.play(entity, "sad.beg_human_food", Facts.of("human_food_ask"));
            return "beg";
        }
        if (entity.life().nutrition() < 20) {
            Performances.play(entity, "sad.forage_hungry", Facts.of("hungry"));
            return "teary";
        }
        return "none";
    }
    /**
     * The search is one state: a wander whose purpose is food. A player holding food in sight is walked to (the hand feeds it);
     * food lying in sight takes the body through the chooser, as a stronger want at a known place.
     */
    private void abandonHolder(Player holder, long now, float nutrition, String why) {
        int selfControl = entity.life().personality().selfControl();
        giveUpUntil = now + 600 + 4L * selfControl;
        entity.social().begs().ended(now, nutrition, FoodNoticeGoal.key(holder));
        parked = 0;
        attendingHolder = false;
        holderWalking = false;
        holderWalk.stop();
        Performances.play(entity, "sad.forage_gave_up", Facts.of("forage_gave_up"));
        GameplayLog.event(entity, "forage", "gave up at hand nutrition={} selfControl={} why={}", nutrition, selfControl, why);
        searchSpot = null;
    }
    private boolean attendFood() {
        Player holder = null;
        long now = level().getGameTime();
        float nutrition = entity.life().nutrition();
        for (Player player : level().getEntitiesOfClass(Player.class, entity.getBoundingBox().inflate(TravelRange.search(entity, 12)),
                p -> !givenUp() && p.isAlive() && !p.isSpectator() && entity.life().seeksOfferedFood(p)
                        && entity.social().begs().allows(now, nutrition, FoodNoticeGoal.key(p))
                        && Senses.sees(entity, p, Cue.Need.FOOD)
                        && !LearnedFear.waryOf(entity, p))) {
            if (holder == null || entity.distanceToSqr(player) < entity.distanceToSqr(holder)) holder = player;
        }
        if (holder == null) { parked = 0; attendingHolder = false; }
        if (holder != null) {
            attendingHolder = true;
            if (entity.social().takeFoodApproach(holder)) {
                stop();
                return true;
            }
            entity.getLookControl().setLookAt(holder, 20, 20);
            if (entity.distanceToSqr(holder) > 2.25) {
                var near = holder;
                var stand = near.position();
                // A hand with no route to it is given up like a hand that did not answer; a started walk is not surveyed again each tick.
                if (!holderWalking && !holderWalk.admits(entity, stand)) { abandonHolder(holder, now, nutrition, "no_route"); return false; }
                var walk = holderWalk.tick("forage_holder", entity, stand, 1.15, () -> entity.distanceToSqr(near) <= 2.25);
                holderWalking = walk == IntentRunner.Result.RUNNING;
                if (walk == IntentRunner.Result.EXHAUSTED || walk == IntentRunner.Result.LOST) { abandonHolder(holder, now, nutrition, "no_progress"); return false; }
            } else {
                holderWalk.stop(); holderWalking = false;
                // Below the social ask's range nothing speaks for the stray: it pleads at the hand, and gives up sooner the hungrier
                // and the less self-controlled it is (waits ~60..420 ticks), then ignores hands for a while.
                parked++;
                int selfControl = entity.life().personality().selfControl();
                if (parked >= Math.round((120 + 3 * selfControl) * (0.5 + nutrition / 60))) {
                    abandonHolder(holder, now, nutrition, "waited");
                    return false;
                }
                if (nutrition < HungerDrive.URGENT && parked % 100 == 1) Performances.play(entity, "sad.beg_human_food", Facts.of("human_food_ask"));
            }
            searchSpot = null;
            int suppressed = GameplayLog.admit(entity, "forage", "player_food", 400);
            if (suppressed >= 0) GameplayLog.limitedEvent(entity, "forage", suppressed,
                    "search met player holding food player={} distance={} nutrition={}",
                    holder.getGameProfile().getName(), Math.round(entity.distanceTo(holder) * 10) / 10.0, nutrition);
            return true;
        }
        return false;
    }
    /** On a sweep walk the head goes from side to side: food beside the way is found only by looking there. */
    private void lookAbout() {
        double yaw = entity.bodyYaw() + VigilanceMath.sweepOffset(elapsed % LOOK, entity.life().personality().boldness(), 1);
        var at = entity.getEyePosition().add(Vec3.directionFromRotation(0, (float) yaw).scale(8));
        entity.getLookControl().setLookAt(at.x, at.y, at.z);
    }
    private static final int LOOK = ClipMarkers.of("look_around").length();
    /**
     * A starving village stray's far sweep legs head for people instead of random ground: a food holder past the reach of
     * {@link #attendFood}, else the village bell while its street spell runs. Within {@value #PULL_FROM} blocks of the aim the legs
     * stay random, so a stray at the plaza still sweeps the lawns around it.
     */
    private Vec3 streetPull() {
        float n = entity.life().nutrition();
        boolean spell = VillageStrays.walksStreet(entity) && StreetDraw.daylight(level().getDayTime()) != 0;
        // A starving rooted stray leans to the village lawns at any hour; the holder and the street spell keep their day gate.
        if (n >= HungerDrive.URGENT || givenUp() || !(spell || n < 15 && VillageStrays.rooted(entity))) return null;
        var holder = spell ? VillageStrays.holder(entity, TravelRange.search(entity, 12)) : null;
        BlockPos aim = holder != null ? holder.blockPosition() : !spell || entity.roaming().onStreetSpell() ? VillageStrays.heart(entity) : null;
        return aim == null || entity.distanceToSqr(Vec3.atBottomCenterOf(aim)) <= PULL_FROM * PULL_FROM ? null : Vec3.atBottomCenterOf(aim);
    }
    private static final int PULL_FROM = 24;
    private double searchSpeed() { return entity.life().nutrition() < 20 ? 1.12 : 1; }
    private int dashRange() {
        if (!Sky.open(level(), entity.blockPosition()).wet() || entity.status().reactions().weather().running()) return 0;
        return RainShelter.dashMaxRange(entity.life().nutrition(), entity.body().healthRatio(), level().isThundering());
    }
    private boolean allowDash(int dashRange) {
        return dashRange > 0 && entity.life().wetness()
                < RainShelter.dashWetLimit(entity.life().nutrition(), entity.body().healthRatio(), level().isThundering());
    }
    private boolean crossesRain(@Nullable Path route) {
        if (route == null) return false;
        for (int i = 0; i < route.getNodeCount(); i++) {
            if (Sky.wetsStand(entity, route.getNodePos(i))) return true;
        }
        return false;
    }
    private boolean crossesFlood(@Nullable Path route, WeatherReaction weather) {
        if (route == null) return false;
        for (int i = 1; i < route.getNodeCount(); i++) {
            if (weather.avoidsFloodWater(route.getNodePos(i))) return true;
        }
        return false;
    }
    private void findFood(int reach, int nearReach) {
        var found = new ArrayList<BlockPos>();
        var centre = entity.blockPosition();
        var level = level();
        // Food within reach is a plant on that column's own ground, whatever its height: a member standing on the burrow
        // hill top sees the meadow below it (a few layers around its own feet never showed it anything down there).
        // Far off only every second column is looked at for grass; a lone bush or flower is not passed over.
        boolean grass = diet() != Diet.ORDINARY || entity.forageTrip().pilfer().makeshift(0);
        boolean[] sawGrass = {false};
        if (seeksPlants()) for (int dx = -reach; dx <= reach; dx++) for (int dz = -reach; dz <= reach; dz++) {
            int x = centre.getX() + dx, z = centre.getZ() + dz;
            if (!level.hasChunkAt(x, z)) continue;
            boolean thinned = Math.max(Math.abs(dx), Math.abs(dz)) > nearReach && ((dx ^ dz) & 1) != 0;
            diet().column(level, x, z, centre.getY(), entity.profile().amphibious(), plant -> {
                boolean isGrass = WildFood.kind(level.getBlockState(plant)) == WildFood.Kind.GRASS;
                if (isGrass) sawGrass[0] = true;
                if (!thinned || !isGrass) found.add(plant);
            });
        }
        var heading = known;
        target = null; stand = null; known = null; int tests = 0, skippedNear = 0;
        boolean raining = Sky.open(level, centre).wet();
        int dashRange = dashRange();
        boolean allowDash = allowDash(dashRange);
        var ordered = new ArrayList<BlockPos>();
        var dryCount = 0;
        // What it likes first, grass after and only when hunger presses; a field or a find it will not take is not on the list.
        var finds = ForageThreat.plantSites(entity, found).toList();
        if (diet() == Diet.ORDINARY) {
            var pilfer = entity.forageTrip().pilfer();
            var ranked = pilfer.rank(finds, reach, grass);
            finds = ranked.finds();
            pilfer.note(finds);
            if (ranked.left() != null) pilfer.leave(ranked.left());
            pilfer.ask(ranked.ask() != null ? ranked.ask() : pilfer.picnicToAsk(nearReach));
        } else if (diet() == Diet.AQUATIC && !finds.isEmpty()) {
            var pilfer = entity.forageTrip().pilfer();
            double hunger = ForageChoice.hunger(entity.life().nutrition());
            var scored = new ArrayList<BlockPos>(finds);
            scored.sort(java.util.Comparator.<BlockPos>comparingDouble(pos -> {
                var state = level.getBlockState(pos);
                var kind = WildFood.kind(state);
                var serving = diet().yield(state);
                double liking = kind != null ? WildFood.liking(entity, kind, serving)
                        : Math.clamp(io.github.longshou.mcyukkuri.life.FoodTaste.preference(serving, entity) / 110.0, 0, 1);
                return ForageChoice.worth(liking, Math.sqrt(centre.distSqr(pos)), reach, hunger);
            }).reversed());
            finds = scored;
            pilfer.note(finds);
        }
        if (raining) {
            var dry = new ArrayList<BlockPos>();
            var exposed = new ArrayList<BlockPos>();
            for (var pos : finds) {
                var at = diet().stand(entity, pos);
                if (at == null) continue;
                if (!Sky.wetsStand(entity, at)) dry.add(pos);
                else if (allowDash && centre.distSqr(at) <= dashRange * dashRange) exposed.add(pos);
            }
            dryCount = dry.size();
            ordered.addAll(dry);
            ordered.addAll(exposed);
        } else {
            ordered.addAll(finds);
        }
        // In cold weather, rank reachable food cheaply by nearness against liking; check cold margin per candidate inside the loop
        // so a warm den reading never drops candidate #0 after breaking out without trying the remaining candidates.
        if (entity.life().temperature().cold()) {
            ordered.sort(java.util.Comparator.comparingDouble(pos -> {
                double dist = Math.sqrt(centre.distSqr(pos));
                var st = level.getBlockState(pos);
                var kind = WildFood.kind(st);
                double liking = kind != null ? WildFood.liking(entity, kind, WildFood.serving(st)) : 0.2;
                return dist - (entity.life().nutrition() < 30f ? 2.0 : 8.0) * liking;
            }));
        }
        var failed = new ArrayList<BlockPos>();
        long nowTick = level.getGameTime();
        double pace = BodyAbility.expectedTravelPace(entity, searchSpeed());
        float nutrition = entity.life().nutrition();
        boolean canSpring = !BodyAbility.cannotSpring(entity), swims = BodyAbility.swims(entity);
        unreachablePlants.values().removeIf(entry -> unreachableExpired(entry, nowTick, pace, nutrition, canSpring, swims));
        int skippedCold = 0, skippedUnreachable = 0;
        BlockPos dashPos = null, dashStand = null;
        for (int idx = 0; idx < ordered.size(); idx++) {
            var pos = ordered.get(idx);
            // If we already found a reachable short dash inside a dry-roof candidate, finish checking dry candidates first.
            if (raining && idx >= dryCount && dashPos != null) break;
            if (unreachablePlants.containsKey(pos)) { skippedUnreachable++; continue; }
            var at = diet().stand(entity, pos);
            // A crop grows on farmland, which is a sixteenth short of a full block: it is ground to stand on all the same.
            if (at == null || !level.isPositionEntityTicking(at) || !WeatherReaction.allowsStep(entity,at)
                    || entity.status().reactions().weather().avoidsFloodWater(at)
                    || entity.status().reactions().weather().avoidsFloodWater(pos)
                    || !entity.life().foothold(at) && !level.getBlockState(at.below()).is(net.minecraft.world.level.block.Blocks.FARMLAND)
                    || !entity.family().allowsForageWalk(Vec3.atBottomCenterOf(at))) continue;
            if (tooColdToGraze(at)) { skippedCold++; continue; }
            var standVec = Vec3.atBottomCenterOf(at);
            if (targetWalk.refusedOrFailed(entity, standVec) || targetWalk.failedNear(entity, standVec, 5.0)) { skippedNear++; continue; }
            // A failed route rules out its neighbours, so each test samples another pocket instead of the same cliff.
            if (failed.stream().anyMatch(f -> f.distSqr(pos) < 25)) { skippedNear++; continue; }
            if (++tests > HungerDrive.sweepAttempts(entity.life().nutrition())) break;
            if (raining) {
                var route = entity.life().path(at, false);
                if (route == null) { failed.add(pos); markUnreachable(pos, nowTick); continue; }
                boolean wetWay = idx >= dryCount || crossesRain(route);
                if (wetWay) {
                    if (allowDash && centre.distSqr(at) <= dashRange * dashRange && dashPos == null) {
                        dashPos = pos;
                        dashStand = at;
                    }
                    continue;
                }
                target = pos; stand = at; break;
            }
            var weather = entity.status().reactions().weather();
            boolean routeClear;
            if (weather.hasAvoidedFloodWater()) {
                var route = entity.life().path(at, false);
                routeClear = route != null && !crossesFlood(route, weather);
            } else {
                routeClear = entity.life().reachable(at, false);
            }
            if (routeClear && targetWalk.admits(entity, standVec)) { target = pos; stand = at; break; }
            failed.add(pos);
            markUnreachable(pos, nowTick);
        }
        if (target == null && dashPos != null) { target = dashPos; stand = dashStand; }
        int testedCount = Math.min(tests, HungerDrive.sweepAttempts(entity.life().nutrition())), skipped = skippedNear, coldSkipped = skippedCold, unreachSkipped = skippedUnreachable;
        GameplayLog.limited(entity, "forage", "scan", 400, "forage scan found={} ordered={} tested={} skippedCold={} skippedNear={} skippedUnreach={} reach={}",
                () -> new Object[]{found.size(), ordered.size(), testedCount, coldSkipped, skipped, unreachSkipped, reach});
        if (diet() == Diet.ORDINARY && !entity.family().keepsToParent()) {
            var pilfer = entity.forageTrip().pilfer();
            var spot = pilfer.recall(ForageChoice.FAR, this::allowedKnown);
            if (spot != null) {
                var spotStand = diet().stand(entity, spot);
                if (spotStand == null) spotStand = spot;
                // What it remembers is weighed against the grass at its feet, without letting wet memory displace a dry meal.
                if (target == null || pilfer.betterThan(spot, target)
                        && (!raining || rainCost(entity, spotStand) <= rainCost(entity, stand))) {
                    if (spot.closerThan(entity.blockPosition(), ARRIVED)) pilfer.visited(spot, true);
                    else {
                        if (!spot.equals(heading)) knownNearest = Double.MAX_VALUE;
                        known = spot; target = null; stand = null;
                    }
                }
            }
        }
        scanMissed = target == null && known == null;
        missedWithoutGrass = scanMissed && !grass && sawGrass[0];
        if (scanMissed && !missedWithoutGrass) entity.forageTrip().pilfer().noteBare(centre, level.getGameTime());
    }
    private void beginPrepared() {
        running = true; finished = false; parked = 0; emptyReportedAt = 0; attendingHolder = false; idleWaitTicks = 0; progressAnchor = entity.position(); walkStart = entity.position(); faceHold.reset();
        GameplayLog.limited(entity,"forage","start",1200,"food search started target={} nutrition={}",target,entity.life().nutrition());
    }
    @Override public boolean stillValid() {
        if (yieldsToMarch() || yieldsToBadgeBeg() || entity.groupInteraction().active() || entity.life().raidDen() != null
                || entity.mind().feeling().holdsBereavement()) return false;
        return running && entity.life().mealTicks() == 0 && !entity.life().isSleeping() && !entity.family().awaitingLanding() && entity.life().canEat()
                && (target != null || known != null || entity.life().nutrition() < seekThreshold() && !searchedOut())
                && !SettlementSeasons.forageBlocked(entity) && !feedsChildFirst() && !entity.forageTrip().provisioningFirst()
                && !entity.inHostileWater() && EventHooks.canEntityGrief(level(), entity);
    }
    @Override public Step advance() {
        elapsed++;
        if (finished || !stillValid()) return Step.DONE;
        stepBody();
        return !finished && running && stillValid() ? Step.RUNNING : Step.DONE;
    }
    private void stepBody() {
        if (entity.level().getGameTime() < bitePauseUntil) {
            SurfaceApproach.halt(entity);
            return;
        }
        if (target != null && (!edible(target) || ForageThreat.threatZone(entity, target)
                || Sky.open(level(), entity.blockPosition()).wet() && !allowDash(dashRange()) && stand != null
                && (Sky.wetsStand(entity, stand) || crossesRain(entity.getNavigation().getPath())))) {
            target = null;
            stand = null;
            targetWalk.stop();
            entity.getNavigation().stop();
        }
        if (target == null) {
            scanFood();
            if (target != null) {
                attendingHolder = false;
                sweepRetry = 0;
                emptyReportedAt = elapsed;
                walkStart = entity.position();
                GameplayLog.event(entity,"forage","food found target={} elapsed={}",target,elapsed);
                searchSpot = null; entity.getNavigation().stop(); return;
            }
            if ((attendingHolder || elapsed % 10 == 3) && attendFood()) return;
            boolean wetHere = Sky.open(level(), entity.blockPosition()).wet();
            if (scanMissed && !missedWithoutGrass && (!wetHere || entity.life().nutrition() < RainShelter.DRY_NUTRITION) && elapsed >= emptyReportedAt + 1200) {
                emptyReportedAt = elapsed;
                entity.settlement().noteEmptyForage(true, 0.5f, 0.25f);
                String tell = wetHere && entity.life().nutrition() < 20 ? showHunger() : "none";
                GameplayLog.event(entity, "forage", "search still empty elapsed={} reach={} nutrition={} rain={} tell={}",
                        elapsed, sweepReach(), entity.life().nutrition(), wetHere, tell);
            }
            if (searchSpot != null && ForageThreat.threatZone(entity, searchSpot)) {
                searchSpot = null;
                entity.getNavigation().stop();
            }
            if (known != null) { goToKnown(); return; }
            if (searchSpot != null) lookAbout();
            // A sweep walk is walked to its end, not re-aimed every few blocks: a destination down the slope is then really
            // reached (re-aiming six blocks into every leg left a member circling a bare hill top until it starved).
            if (searchSpot == null || entity.getNavigation().isDone()) {
                if (elapsed % 10 != 1) return;
                searchSpot = null;
                // A sweep reaches as far down as sideways: the walk itself is what carries a member above its food down
                // to the meadow.
                // Hunger sends it farther and lets it try more destinations: ground beyond water or a rise is found by trying others.
                int reach = sweepReach(), attempts = HungerDrive.sweepAttempts(entity.life().nutrition());
                var refused = new int[4]; // no point, refused step, threat zone, no route
                long now = level().getGameTime();
                BlockPos migrateAim = entity.settlement().migrationForageTarget();
                Vec3 migratePull = migrateAim == null ? null : Vec3.atBottomCenterOf(migrateAim);
                double hereMigrateDist = migratePull == null ? 0.0 : Math.sqrt(entity.distanceToSqr(migratePull));
                double leanWeight = MigrationBalance.forageLeanWeight(migratePull != null, hereMigrateDist * hereMigrateDist,
                        entity.life().nutrition(), seekThreshold());
                var pull = leanWeight > 0 ? migratePull : streetPull();
                BlockPos bestWet = null, bestDry = null, bestMigrate = null;
                double bestWetCost = Double.POSITIVE_INFINITY, bestMigrateCost = Double.POSITIVE_INFINITY;
                boolean raining = Sky.open(level(), entity.blockPosition()).wet();
                boolean canDash = raining && allowDash(dashRange());
                BlockPos here = entity.blockPosition();
                BlockPos pullPos = pull == null ? null : BlockPos.containing(pull);
                var shelter = raining ? entity.habitat().shelter() : null;
                double dryCost = 0.15 + 0.55 * Math.clamp((RainShelter.DRY_NUTRITION - entity.life().nutrition()) / RainShelter.DRY_NUTRITION, 0.0, 1.0);
                for (int attempt = 0; attempt < attempts; attempt++) {
                    boolean leanAttempt = leanWeight > 0 && MigrationBalance.forageLeanAttempt(attempt, attempts, leanWeight);
                    // Every other try stays close: a body fenced in by water or a ledge it cannot climb still paces the ground it has.
                    int span = leanAttempt ? reach : attempt % 2 == 1 ? 6 : reach;
                    var point = (leanWeight > 0 ? leanAttempt : pull != null && attempt % 2 == 0) ? LandRandomPos.getPosTowards(entity,span,span,pull)
                            : LandRandomPos.getPos(entity,span,span);
                    if (point == null) { refused[0]++; continue; }
                    if (!TravelRange.babyDestination(entity,BlockPos.containing(point))
                            || !WeatherReaction.allowsStep(entity,BlockPos.containing(point))
                            || !entity.family().allowsForageWalk(point)) { refused[1]++; continue; }
                    var candidate = BlockPos.containing(point);
                    if (!level().isPositionEntityTicking(candidate)) { refused[3]++; continue; }
                    boolean bare = entity.forageTrip().pilfer().isBare(candidate, now);
                    double candidateMigrateDist = leanWeight > 0 ? Vec3.atBottomCenterOf(candidate).distanceTo(migratePull) : 0.0;
                    if (bare && (leanWeight <= 0 || candidateMigrateDist >= hereMigrateDist)) continue;
                    boolean wet = raining && Sky.wetsStand(entity, candidate);
                    double wetCost = wet ? (canDash ? RainShelter.forageRainCost(entity.life().nutrition(), entity.life().wetness(),
                            entity.body().healthRatio(), entity.life().personality().boldness(), level().isThundering(),
                            here.distSqr(candidate) > 0 ? Math.sqrt(here.distSqr(candidate)) : 0, entity.life().rainWetGain())
                            : Double.POSITIVE_INFINITY) : 0.0;
                    if (wet && !Double.isFinite(wetCost)) { refused[1]++; continue; }
                    if (ForageThreat.threatZone(entity, candidate)) { refused[2]++; continue; }
                    boolean routeOk = entity.life().reachableAndBack(candidate);
                    if (wet) {
                        if (wetCost < bestWetCost && routeOk) { bestWet = candidate; bestWetCost = wetCost; }
                        else refused[3]++;
                        continue;
                    }
                    if (raining) {
                        // In rain, pacing inside the same empty burrow brings it no nearer to food.
                        boolean nearer = pullPos != null ? candidate.distSqr(pullPos) < here.distSqr(pullPos)
                                : (shelter == null || !shelter.contains(candidate) && !shelter.interior().contains(Vec3.atBottomCenterOf(candidate)))
                                && here.distSqr(candidate) >= 16;
                        if (!nearer) { refused[1]++; continue; }
                        if (bestDry == null && routeOk) bestDry = candidate;
                        else refused[3]++;
                        continue;
                    }
                    if (leanWeight > 0) {
                        double cost = MigrationBalance.migrateSweepCost(hereMigrateDist, candidateMigrateDist, bare, leanWeight);
                        if (cost < bestMigrateCost && routeOk) {
                            bestMigrate = candidate;
                            bestMigrateCost = cost;
                        } else refused[3]++;
                        continue;
                    }
                    if (routeOk && entity.life().navigate(candidate,searchSpeed(),false)) { searchSpot = candidate; break; }
                    refused[3]++;
                }
                if (searchSpot == null && bestMigrate != null && entity.life().navigate(bestMigrate,searchSpeed(),false)) searchSpot = bestMigrate;
                if (searchSpot == null && bestWet != null && (bestDry == null || bestWetCost < dryCost)
                        && entity.life().navigate(bestWet,searchSpeed(),false)) searchSpot = bestWet;
                if (searchSpot == null && bestDry != null && entity.life().navigate(bestDry,searchSpeed(),false)) searchSpot = bestDry;
                if (searchSpot == null && scanMissed && refused[2] == 0 && !raining && leanWeight <= 0) {
                    searchSpot = unseenCompassLeg(here, reach, now);
                }
                GameplayLog.limited(entity,"forage","search_path",200,
                        "search sweep destination={} moving={} nutrition={} rain={} elapsed={} reach={} refused(noPoint,step,threat,route)={}", () -> new Object[]{searchSpot,
                        !entity.getNavigation().isDone(),entity.life().nutrition(),level().isRainingAt(entity.blockPosition()),elapsed,reach,java.util.Arrays.toString(refused)});
                // Nothing to eat in reach and nowhere to walk: remember it with hunger-fading trust so the body tries egress or waits briefly.
                // A refusal by a threat zone is no fact about the ground (the threat passes), so it is not remembered.
                if (searchSpot == null && scanMissed && refused[2] == 0 && !(level().isRaining() && refused[1] > 0)) {
                    fruitless.remember(entity.getX(), entity.getZ(), reach, attempts, entity.life().nutrition(), now);
                    sweepRetry++;
                    if (!missedWithoutGrass) entity.settlement().noteEmptyForage(true);
                    String tell = showHunger();
                    GameplayLog.event(entity, "forage", "search came up empty reach={} attempts={} nutrition={} tell={}",
                            reach, attempts, entity.life().nutrition(), tell);
                }
            }
            // A search that neither moves, eats nor waits for a holder/target/sweep ends cleanly instead of camping forever.
            if (progressAnchor == null || entity.position().distanceToSqr(progressAnchor) >= 0.25) {
                progressAnchor = entity.position();
                idleWaitTicks = 0;
            } else if (searchSpot == null && !attendingHolder && known == null && ++idleWaitTicks >= NO_PROGRESS_TICKS) {
                scanAfter = level().getGameTime() + 200;
                GameplayLog.limited(entity, "forage", "graze_no_progress", 400,
                        "graze ended reason=no_progress idle={} nutrition={} rain={}", idleWaitTicks, entity.life().nutrition(), level().isRaining());
                finished = true;
                stop();
            }
            return;
        }
        var foot = Vec3.atBottomCenterOf(stand);
        if (entity.distanceToSqr(foot) < 1) {
            // One bite picks the plant ({@link Diet#harvest}); it grows again on game time, so the meadow and the rim last.
            var plant = target;
            var serving = diet().yield(level().getBlockState(plant));
            var kind = WildFood.kind(level().getBlockState(plant));
            if (diet().reaches(entity, stand, plant) && !serving.isEmpty() && entity.life().seeksFood(serving)
                    && mayTake(plant)
                    && entity.life().beginCropMeal(serving.copy(), () -> diet().harvest(level(), plant, entity))) {
                int nearby = 0;
                for (int dx = -6; dx <= 6 && nearby < 6; dx += 2) for (int dz = -6; dz <= 6 && nearby < 6; dz += 2) {
                    var col = plant.offset(dx, 0, dz);
                    if (level().hasChunkAt(col) && edible(col)) nearby++;
                }
                entity.settlement().noteFoundFood(plant, nearby, 0);
                GameplayLog.event(entity, "forage", "gathered item={} count=1 source={} holder=mouth", serving.getItem(), plant);
                if (kind != null) entity.forageTrip().pilfer().took(plant, kind, serving);
            } else if (entity.life().canEat() && (serving.isEmpty() || entity.life().seeksFood(serving))) {
                targetWalk.fail(entity, foot);
            }
            finished = true;
            stop();
        } else {
            var move = targetWalk.tick("forage_plant", entity, foot, searchSpeed(), () -> entity.distanceToSqr(foot) < 1);
            if (move == IntentRunner.Result.EXHAUSTED || move == IntentRunner.Result.LOST) {
                GameplayLog.limited(entity, "forage", "blocked_food", 200, "food path blocked target={} stalled={}", target, move);
                markUnreachable(target, level().getGameTime());
                target = null;
                targetWalk.stop();
                scanAfter = level().getGameTime() + 20;
            }
        }
    }
    private static final int ARRIVED = 4, NO_PROGRESS_TICKS = 400;
    private static final int[] COMPASS_RADII = {12, 20, 32};
    /** When wide random sweeps all fail routing, probe a rotating ring of reachable non-bare ground so a starving body moves on. */
    @Nullable private BlockPos unseenCompassLeg(BlockPos here, int reach, long now) {
        var level = level();
        var pilfer = entity.forageTrip().pilfer();
        int start = (sweepRetry * 3) & 7;
        for (int raw : COMPASS_RADII) {
            int radius = Math.min(reach, raw);
            if (radius < 6) continue;
            for (int k = 0; k < 8; k++) {
                double angle = (((start + k) & 7) * Math.PI) / 4.0;
                int x = here.getX() + (int) Math.round(Math.cos(angle) * radius);
                int z = here.getZ() + (int) Math.round(Math.sin(angle) * radius);
                if (!level.hasChunkAt(x, z)) continue;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                var candidate = new BlockPos(x, y, z);
                if (!level.isPositionEntityTicking(candidate) || pilfer.isBare(candidate, now)) continue;
                var point = Vec3.atBottomCenterOf(candidate);
                if (!TravelRange.babyDestination(entity, candidate) || !WeatherReaction.allowsStep(entity, candidate)
                        || !entity.family().allowsForageWalk(point) || ForageThreat.threatZone(entity, candidate)) continue;
                boolean routeOk = entity.life().reachableAndBack(candidate);
                if (routeOk && entity.life().navigate(candidate, searchSpeed(), false)) return candidate;
            }
        }
        return null;
    }
    /** Walks to the remembered place; the scans on the way pick up what is there. No way nearer, and it is left for later. */
    private void goToKnown() {
        var pilfer = entity.forageTrip().pilfer();
        boolean arrived = known.closerThan(entity.blockPosition(), ARRIVED);
        if (!arrived && !allowedKnown(known)) {
            if (dangerAt(known)) pilfer.visited(known, false);
            known = null; searchSpot = null; entity.getNavigation().stop();
            return;
        }
        if (!arrived && !entity.getNavigation().isDone() && known.equals(searchSpot)) { lookAbout(); return; }
        if (!arrived && elapsed % 10 != 1) return;
        double distance = Math.sqrt(entity.blockPosition().distSqr(known));
        if (!arrived && distance < knownNearest - 1 && entity.life().navigate(known, searchSpeed(), false)) {
            knownNearest = distance;
            searchSpot = known;
            GameplayLog.limited(entity, "forage", "known_place", 200, "to remembered food source={} nutrition={}",
                    known.toShortString(), entity.life().nutrition());
            return;
        }
        pilfer.visited(known, arrived);
        known = null; searchSpot = null;
    }
    @Override public void end(String reason) {
        SearchBudget.cancel(level(),entity,Purpose.FORAGE,0);
        targetWalk.stop();
        holderWalk.stop(); holderWalking = false;
        running = false; finished = false; searchSpot = null; walkStart = null; progressAnchor = null; idleWaitTicks = 0; scanMissed = false; attendingHolder = false; faceHold.reset();
        bitePauseUntil = 0;
        target = null; stand = null; known = null; entity.getNavigation().stop();
    }
}
