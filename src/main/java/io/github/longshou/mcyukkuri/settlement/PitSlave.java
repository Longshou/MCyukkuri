package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveMath;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.PoopBlockEntity;
import io.github.longshou.mcyukkuri.life.Poops;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * An 嗯嗯奴隶 kept in its group's waste pit (project design; 嗯嗯奴隶 is also the word for a victim made to eat droppings, see
 * wiki/hakkei-reference/world/personality-social.md). While it has nothing to do for the one who assigned it, this
 * goal keeps it in the pit: it walks back when it is out, stands among the cells, and when hungry (nutrition 50 or less)
 * takes one real portion from the fullest heap in the pit and eats it. With the pit empty and the slave starving
 * (nutrition under {@code BEG_BELOW}) it walks to a heap its members left on the ground within the pit's near range and
 * eats that, then returns. No heap, no meal: nothing is conjured, it goes hungry like anybody else. Ordinary food, a bed and the common ration are not part of its life (see YukkuriLife.plan).
 * Eating droppings is poor food: the food table's droppings value, hygiene lost, no healing.
 * The same meal is the last resort of any other body: starved to its limit, with nothing else to eat known, seen or in reach,
 * it takes a portion from a heap it can get to, crying and complaining aloud. It is never its choice while other food is there.
 */
public final class PitSlave {
    private enum Phase { NONE, RETURN, EAT, STAY }
    /** Nutrition at or below which it takes a portion. */
    public static final float HUNGRY_AT = 50;
    private static final float BEG_BELOW = 30;
    /** The existing distance to a heap. A stand can lean across the pit's one-block lip. */
    private static final double MEAL_REACH = .6;
    private static final double RETURN_DESIRE = 78, STAY_DESIRE = 70;
    private static final int REFRESH_TICKS = 100, STAY_MOVE_TICKS = 160, BEG_TICKS = 600;
    private final YukkuriEntity entity;
    private Phase phase = Phase.NONE;
    private List<BlockPos> cells = List.of();
    private long cellsAt = Long.MIN_VALUE, begAt, begUntil;
    private BlockPos destination;
    private Vec3 mealStand;
    private int ticks;
    private final GoTo.Travel walk = new GoTo.Travel(), stayWalk = new GoTo.Travel(), mealWalk = new GoTo.Travel();
    private BlockPos stayCell;
    private String mode = "";
    /** The meal under way, or being taken now, is a free body's last resort. */
    private boolean desperate, tasting;
    /** Result of looking for any food other than droppings: unknown until a budgeted check completes. */
    public enum OtherFood { FOUND, NONE, UNKNOWN }
    /** Pure cache of whether a starving non-slave knows other food: offers only read it; the running clock updates it. */
    public static final class LastResortFood {
        static final int REFRESH_TICKS = OTHER_FOOD_EVERY;
        static final int EXPIRY_TICKS = OTHER_FOOD_EVERY * 2;
        static final int RETRY_TICKS = 5;
        private OtherFood state = OtherFood.UNKNOWN;
        private long checkedAt = Long.MIN_VALUE;
        private long nextCheckAt = Long.MIN_VALUE;
        private long validUntil = Long.MIN_VALUE;

        OtherFood state(long now) {
            if (checkedAt == Long.MIN_VALUE || now < checkedAt || now >= validUntil) return OtherFood.UNKNOWN;
            return state;
        }
        boolean allowsLastResort(long now) { return state(now) == OtherFood.NONE; }
        boolean due(long now) { return checkedAt == Long.MIN_VALUE || now < checkedAt || now >= nextCheckAt; }
        void record(OtherFood result, long now) {
            if (checkedAt != Long.MIN_VALUE && now < checkedAt) reset();
            switch (result) {
                case FOUND -> {
                    state = OtherFood.FOUND;
                    checkedAt = now;
                    nextCheckAt = now + REFRESH_TICKS;
                    validUntil = now + EXPIRY_TICKS;
                }
                case NONE -> {
                    state = OtherFood.NONE;
                    checkedAt = now;
                    nextCheckAt = now + REFRESH_TICKS;
                    validUntil = now + EXPIRY_TICKS;
                }
                case UNKNOWN -> {
                    // A refused budget is "not known yet", never "yes".
                    if (state == OtherFood.FOUND || checkedAt == Long.MIN_VALUE || now >= validUntil) {
                        state = OtherFood.UNKNOWN;
                        validUntil = now;
                    }
                    checkedAt = now;
                    nextCheckAt = now + RETRY_TICKS;
                }
            }
        }
        public static OtherFood combine(OtherFood first, OtherFood second) {
            if (first == OtherFood.FOUND || second == OtherFood.FOUND) return OtherFood.FOUND;
            if (first == OtherFood.UNKNOWN || second == OtherFood.UNKNOWN) return OtherFood.UNKNOWN;
            return OtherFood.NONE;
        }
        void reset() {
            state = OtherFood.UNKNOWN;
            checkedAt = Long.MIN_VALUE;
            nextCheckAt = Long.MIN_VALUE;
            validUntil = Long.MIN_VALUE;
        }
    }
    private final LastResortFood otherFood = new LastResortFood();
    private static final int SMELL = 12, OTHER_FOOD_EVERY = 40;
    private record MealChoice(BlockPos cell, Vec3 stand, boolean ground) {}
    /** Whether the last look found it inside the pit: the arrival is a real fact, not a phase of the walk. */
    private boolean inside;

    public PitSlave(YukkuriEntity entity) { this.entity = entity; }
    /** Executed duty phase, without refreshing pit cells or evaluating eligibility. */
    public String observedPhase() { return phase.name(); }
    private ServerLevel level() { return (ServerLevel)entity.level(); }

    /** A grown member of a group whose standing is 嗯嗯奴隶. */
    public boolean slave() {
        return entity.settlement().group() != null && entity.settlement().society().slave() && entity.family().adult();
    }
    /** A slave eats the droppings it is given or finds in its pit; another body only the last resort it is taking or chewing. */
    public boolean eatsWaste() { return slave() || tasting || entity.life().mouth().is(ModItems.WASTE.get()); }
    /** A slave whose group has a waste pit: it lives there. */
    public boolean penned() {
        if (!slave()) return false;
        long now = level().getGameTime();
        if (cellsAt == Long.MIN_VALUE || now - cellsAt >= REFRESH_TICKS || now < cellsAt) {
            cellsAt = now;
            cells = GroupPits.cells(level(), entity.settlement().group());
        }
        return !cells.isEmpty();
    }
    public String activity() {
        return phase == Phase.RETURN ? Behaviors.SETTLEMENT_RETURN : level().getGameTime() < begUntil ? Behaviors.BEG_FOOD : null;
    }

    private boolean inPit(BlockPos pos) { return GroupPits.inCells(cells, pos); }
    private boolean ready() {
        // A slave's post is the pit: its own family errands (a child search, comfort) give way to it, while a birth it is
        // carrying still holds it. Without this the search for a child elsewhere kept it from ever eating again.
        return entity.isAlive() && !entity.inert() && !entity.isPanicking() && !entity.isCommandPlaying() && !entity.operations().active()
                && !entity.isPassenger() && !entity.isInWaterOrBubble() && !entity.isOnFire() && !entity.life().isSleeping()
                && !entity.settlement().underway() && !entity.family().laboring() && !entity.family().birthDuty() && !entity.body().dying();
    }
    /** Hunger pull from {@link #HUNGRY_AT} (80) up to empty (100), crossing held {@code stay} (70 * 1.15 + 5 = 85.5) before starvation. */
    static double mealDesire(float nutrition) {
        return 80 + 20 * Math.clamp((HUNGRY_AT - nutrition) / HUNGRY_AT, 0, 1);
    }

    /** Competing read-only offers: known pit/ground food, pleading when empty, returning when out, or staying inside. */
    public List<Desire> offers() {
        if (!penned()) return lastResort();
        if (!ready() || entity.settlement().duties().workPending()) return List.of();
        var out = new ArrayList<Desire>(4);
        boolean inPit = inPit(entity.blockPosition());
        float nutrition = entity.life().nutrition();
        boolean hungry = nutrition <= HUNGRY_AT && entity.life().canEat();
        boolean starving = nutrition < BEG_BELOW;
        if (hungry) {
            double eatScore = mealDesire(nutrition);
            Tier eatTier = starving ? Tier.URGENT : Tier.ORDINARY;
            if (!entity.onGround() && phase == Phase.EAT && destination != null
                    && ("eat_pit".equals(mode) || "eat_ground".equals(mode))
                    && level().getBlockEntity(destination) instanceof PoopBlockEntity current && current.count() > 0) {
                BlockPos mealCell = destination;
                boolean ground = "eat_ground".equals(mode);
                out.add(Desire.offer("pit", mode, mealCell, ground ? eatScore - 2 : eatScore, 0,
                        ground ? Tier.URGENT : eatTier, () -> List.of(entity.blockPosition(), mealCell),
                        () -> (ground ? "ground=" : "heap=") + mealCell));
            } else if (entity.onGround()) {
                var pitMeal = findMeal(cells, false);
                if (pitMeal != null) out.add(Desire.offer("pit", "eat_pit", pitMeal.cell(), eatScore, 0, eatTier,
                        () -> List.of(entity.blockPosition(), pitMeal.cell()), () -> "heap=" + pitMeal.cell()));
                if (starving) {
                    var groundMeal = findMeal(groundHeaps(), true);
                    if (groundMeal != null) out.add(Desire.offer("pit", "eat_ground", groundMeal.cell(), eatScore - 2, 0, Tier.URGENT,
                            () -> List.of(entity.blockPosition(), groundMeal.cell()), () -> "ground=" + groundMeal.cell()));
                    else if (pitMeal == null) {
                        var peer = findBegTarget();
                        if (peer != null) out.add(Desire.offer("pit", "beg", peer.getUUID(), eatScore - 6, 0, Tier.URGENT,
                                () -> List.of(entity.blockPosition(), peer.getUUID()), () -> "beg=" + peer.getUUID()));
                    }
                }
            }
        }
        if (!inPit) {
            var target = phase == Phase.RETURN && cells.contains(destination) ? destination : returnCell();
            // Out here it stands where it is until the way opens, or it is hungrier than when the walk failed.
            out.add(Desire.offer("pit", "return", target, RETURN_DESIRE, 0, Tier.ORDINARY, () -> List.of(entity.blockPosition(), target,
                    walk.admits(entity, Vec3.atBottomCenterOf(target)), YukkuriLife.band(entity.life().nutrition())), () -> "return=" + target));
        } else {
            out.add(Desire.offer("pit", "stay", null, STAY_DESIRE, 0, Tier.ORDINARY,
                    () -> List.of(entity.blockPosition(), cells.size()), () -> "phase=" + phase));
        }
        return out;
    }

    /** A body no slave: the one offer of a heap, only while it is starved to its limit and nothing else is to be had. */
    private List<Desire> lastResort() {
        if (!starvedOfAll() || !entity.onGround() && phase != Phase.EAT) return List.of();
        var meal = findMeal(smelledHeaps(), true);
        if (meal == null) return List.of();
        return List.of(Desire.offer("pit", "eat_ground", meal.cell(), mealDesire(entity.life().nutrition()), 0, Tier.URGENT,
                () -> List.of(entity.blockPosition(), meal.cell()), () -> "last_resort=" + meal.cell()));
    }
    /** Updates the starving non-slave's cached knowledge of other food on the server tick; offers only read it. */
    public void clock() {
        if (penned() || !ready() || entity.profile().houseBody() || entity.profile().dangerToYukkuri()
                || !entity.life().faintForFood() || !entity.life().canEat()) {
            otherFood.reset();
            return;
        }
        long now = level().getGameTime();
        if (!otherFood.due(now)) return;
        OtherFood before = otherFood.state(now);
        OtherFood result = entity.life().checkOtherFood();
        otherFood.record(result, now);
        OtherFood after = otherFood.state(now);
        if (before != after) GameplayLog.limited(entity, "forage", "last_resort_cache", 200,
                "last resort cache {} -> {} result={} nutrition={}", before, after, result, entity.life().nutrition());
    }
    private boolean starvedOfAll() {
        if (!ready() || entity.profile().houseBody() || entity.profile().dangerToYukkuri() || !entity.life().faintForFood()
                || !entity.life().canEat() || entity.life().hasImmediateOtherFood()) return false;
        return otherFood.allowsLastResort(level().getGameTime());
    }
    private List<BlockPos> smelledHeaps() {
        return Poops.near(level(), entity.blockPosition(), SMELL, 3).stream()
                .filter(heap -> heap.count() > 0).map(PoopBlockEntity::getBlockPos).toList();
    }

    public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        String intent = offer.desire().intentId();
        ticks = 0;
        if (!penned()) {
            if (!starvedOfAll() || !entity.onGround()) return false;
            var choice = findMeal(smelledHeaps(), true);
            if (choice == null || !choice.cell().equals(offer.desire().target())) return false;
            mode = intent; phase = Phase.EAT; destination = choice.cell(); mealStand = choice.stand(); mealWalk.stop();
            desperate = true;
            return true;
        }
        if (!ready() || entity.settlement().duties().workPending()) return false;
        desperate = false;
        switch (intent) {
            case "eat_pit", "eat_ground" -> {
                if (entity.life().nutrition() > HUNGRY_AT || !entity.life().canEat() || !entity.onGround()) return false;
                boolean ground = "eat_ground".equals(intent);
                if (ground && entity.life().nutrition() >= BEG_BELOW) return false;
                var choice = findMeal(ground ? groundHeaps() : cells, ground);
                if (choice == null || !choice.cell().equals(offer.desire().target())) return false;
                mode = intent; phase = Phase.EAT; destination = choice.cell(); mealStand = choice.stand(); mealWalk.stop();
                return true;
            }
            case "beg" -> {
                if (entity.life().nutrition() >= BEG_BELOW || level().getGameTime() < begAt) return false;
                if (!(offer.desire().target() instanceof UUID id) || !(level().getEntity(id) instanceof YukkuriEntity peer)
                        || peer == entity || !peer.isAlive() || !SettlementSociety.accepted(peer)
                        || Senses.sight(entity, peer, null) != Sight.Line.CLEAR) return false;
                long now = level().getGameTime();
                begAt = now + BEG_TICKS;
                begUntil = now + 60;
                entity.getLookControl().setLookAt(peer, 30, 30);
                GameplayLog.event(entity, "settlement", "pit slave begs member={} nutrition={}", peer.getUUID(), entity.life().nutrition());
                mode = intent;
                return true;
            }
            case "return" -> {
                if (inPit(entity.blockPosition())) return false;
                var target = offer.desire().target() instanceof BlockPos pos && cells.contains(pos) ? pos : returnCell();
                mode = intent; phase = Phase.RETURN; destination = target; walk.stop();
                GameplayLog.limited(entity, "settlement", "pit_return", 600, "pit slave return start pit={} distance={} cause=outside_pit nutrition={}", () -> new Object[]{
                        target, String.format("%.1f", Math.sqrt(target.distSqr(entity.blockPosition()))), entity.life().nutrition()});
                return true;
            }
            case "stay" -> {
                if (!inPit(entity.blockPosition())) return false;
                mode = intent; phase = Phase.STAY; stayWalk.stop(); stayCell = null;
                return true;
            }
            default -> { return false; }
        }
    }

    public boolean stillValid() {
        if (desperate) return starvedOfAll() && destination != null
                && level().getBlockEntity(destination) instanceof PoopBlockEntity heap && heap.count() > 0;
        if (!penned() || !ready() || entity.settlement().duties().workPending()) return false;
        return switch (mode) {
            case "eat_pit", "eat_ground" -> destination != null && entity.life().nutrition() <= HUNGRY_AT && entity.life().canEat()
                    && level().getBlockEntity(destination) instanceof PoopBlockEntity current && current.count() > 0;
            case "beg" -> false;
            case "return" -> !inPit(entity.blockPosition());
            case "stay" -> inPit(entity.blockPosition());
            default -> false;
        };
    }

    public ExecutorGate.Step advance() {
        ticks++;
        boolean inPit = inPit(entity.blockPosition());
        if (inPit && !inside) {
            inside = true;
            walk.stop();
            GameplayLog.event(entity, "settlement", "pit slave back in pit at={} cells={}", entity.blockPosition(), cells.size());
        } else if (!inPit) inside = false;
        return switch (mode) {
            case "eat_pit", "eat_ground" -> stepEat();
            case "beg" -> ExecutorGate.Step.DONE;
            case "return" -> inPit ? ExecutorGate.Step.DONE : returnToPit();
            case "stay" -> {
                if (!inPit) yield ExecutorGate.Step.DONE;
                if (entity.life().nutrition() <= HUNGRY_AT && entity.life().canEat()
                        && findMeal(cells, false) == null
                        && (entity.life().nutrition() >= BEG_BELOW || findMeal(groundHeaps(), true) == null)) {
                    GameplayLog.limited(entity, "settlement", "pit_hungry", 600, "pit slave hungry reason=no_droppings cells={} nutrition={}",
                            cells.size(), entity.life().nutrition());
                }
                stay();
                yield ExecutorGate.Step.RUNNING;
            }
            default -> ExecutorGate.Step.DONE;
        };
    }

    private ExecutorGate.Step returnToPit() {
        if (destination == null) destination = returnCell();
        var stand = Vec3.atBottomCenterOf(destination);
        var result = walk.tick("pit_return", entity, stand, 1.0, () -> entity.distanceToSqr(stand) < 1);
        if (result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST) {
            GameplayLog.limited(entity, "settlement", "pit_return_failed", 600, "pit slave return failed reason=no_path pit={} distance={}", () -> new Object[]{
                    destination, String.format("%.1f", Math.sqrt(destination.distSqr(entity.blockPosition())))});
            return ExecutorGate.Step.FAILED;
        }
        return ExecutorGate.Step.RUNNING;
    }
    private BlockPos nearestCell() {
        var here = entity.blockPosition();
        return cells.stream().min(Comparator.comparingDouble(c -> c.distSqr(here))).orElseThrow();
    }
    /** The nearest pit cell it can walk to from here, else the nearest. */
    private BlockPos returnCell() {
        var here = entity.blockPosition();
        return cells.stream().sorted(Comparator.comparingDouble(c -> c.distSqr(here)))
                .filter(cell -> walk.admits(entity, Vec3.atBottomCenterOf(cell))).findFirst().orElseGet(this::nearestCell);
    }

    private ExecutorGate.Step stepEat() {
        if (!entity.onGround()) return ExecutorGate.Step.RUNNING;
        if (!(level().getBlockEntity(destination) instanceof PoopBlockEntity heap) || heap.count() <= 0)
            return ExecutorGate.Step.DONE;
        var cell = heap.getBlockPos();
        var heapCentre = Vec3.atBottomCenterOf(cell);
        if (!canReachHeap(entity.position(), heapCentre)) {
            var move = mealWalk.tick("pit_meal", entity, mealStand, 1.0, () -> canReachHeap(entity.position(), heapCentre));
            if (move == IntentRunner.Result.RUNNING || move == IntentRunner.Result.DONE) return ExecutorGate.Step.RUNNING;
            Performances.play(entity, "sad.pit_heap_unreachable", Facts.of(""));
            GameplayLog.limited(entity, "settlement", "pit_heap_unreachable", 200,
                    "pit slave contact blocked reason=no_reachable_stand heap={} nutrition={}", cell, entity.life().nutrition());
            SurfaceApproach.halt(entity);
            phase = Phase.NONE;
            return ExecutorGate.Step.FAILED;
        }
        mealWalk.stop();
        SurfaceApproach.halt(entity);
        double before = heap.count();
        tasting = desperate;
        boolean taken = heap.eat(bite -> entity.life().beginMeal(bite, null, false));
        tasting = false;
        if (!taken) {
            GameplayLog.limited(entity, "settlement", "pit_eat_refused", 600, "pit slave meal refused reason=mouth_unavailable heap={} nutrition={}",
                    cell, entity.life().nutrition());
            return ExecutorGate.Step.FAILED;
        }
        if (desperate) {
            Performances.play(entity, "sad.forage_hungry", Facts.of("hungry"));
            boolean said = entity.speakCue(entity.family().adult() ? "forage_last_resort" : "forage_last_resort_young", null, 3);
            GameplayLog.event(entity, "forage", "last resort heap={} nutrition={} said={}", cell, entity.life().nutrition(), said);
        }
        GameplayLog.event(entity, "settlement", "pit slave eats droppings heap={} volume={} -> {} nutrition={} in_pit={}",
                cell, before, heap.count(), entity.life().nutrition(), inPit(cell));
        phase = Phase.NONE;
        return ExecutorGate.Step.DONE;
    }

    /** Pure read of the richest heap in {@code pool} with a usable stand; never mutates rejections or begs. */
    private MealChoice findMeal(List<BlockPos> pool, boolean ground) {
        if (pool.isEmpty() || !entity.onGround()) return null;
        var here = entity.position();
        var skipped = new HashSet<BlockPos>();
        for (int i = 0; i < 16; i++) {
            var candidates = pool.stream().filter(cell -> !skipped.contains(cell) && !refused(cell, ground)).toList();
            if (candidates.isEmpty()) return null;
            var heap = Poops.richest(level(), candidates, here);
            if (heap == null) return null;
            var cell = heap.getBlockPos();
            var centre = Vec3.atBottomCenterOf(cell);
            var stand = canReachHeap(here, centre) ? here : null;
            if (stand == null) {
                stand = SurfaceApproach.floor(entity, centre);
                if (stand == null || !mealStandFits(stand, centre, ground) || !SurfaceApproach.canApproach(entity, stand))
                    stand = SurfaceApproach.contactStands(entity, centre.add(0, .5, 0), MEAL_REACH - SurfaceApproach.ARRIVAL, null,
                                    at -> mealStandFits(at, centre, ground)).stream()
                            .filter(at -> SurfaceApproach.canApproach(entity, at)).findFirst().orElse(null);
            }
            if (stand != null) return new MealChoice(cell, stand, ground);
            skipped.add(cell);
        }
        return null;
    }

    private YukkuriEntity findBegTarget() {
        if (level().getGameTime() < begAt) return null;
        var box = entity.getBoundingBox().inflate(6);
        return LoadedGroupMembers.minimum(level(), box, LoadedGroupMembers.query(level(), entity.settlement().group().id, box,
                peer -> peer != entity && peer.isAlive() && !peer.inert() && !peer.life().isSleeping()
                        && SettlementSociety.accepted(peer) && Senses.sight(entity, peer, null) == Sight.Line.CLEAR),
                entity::distanceToSqr);
    }

    private boolean mealStandFits(Vec3 feet, Vec3 centre, boolean ground) {
        return (ground || inPit(BlockPos.containing(feet))) && canReachHeap(feet, centre);
    }

    /** The heaps with a portion lying on the ground within the pit's near range, outside its cells. */
    private List<BlockPos> groundHeaps() {
        return Poops.near(level(), nearestCell(), GroupPits.NEAR, 3).stream()
                .filter(heap -> heap.count() > 0 && !inPit(heap.getBlockPos())).map(PoopBlockEntity::getBlockPos).toList();
    }

    private boolean canReachHeap(Vec3 feet, Vec3 centre) {
        return feet.subtract(centre).horizontalDistanceSqr() <= MEAL_REACH * MEAL_REACH
                && Math.abs(feet.y - centre.y) <= 1
                && level().clip(new ClipContext(feet.add(0, entity.getEyeHeight(), 0), centre.add(0, .01, 0),
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity)).getType() == HitResult.Type.MISS;
    }

    /** Whether it gave up the meal at this heap from the block it stands on: the next richest is looked at instead. */
    private boolean refused(BlockPos cell, boolean ground) {
        return entity.drive().refused(new DriveMath.Key("pit", ground ? "eat_ground" : "eat_pit", cell), List.of(entity.blockPosition(), cell));
    }

    private void stay() {
        phase = Phase.STAY;
        if (stayCell != null) {
            var stand = Vec3.atBottomCenterOf(stayCell);
            if (entity.dailyLife().active() || stayWalk.tick("pit_stay", entity, stand, .7, () -> entity.distanceToSqr(stand) < 1) != IntentRunner.Result.RUNNING) {
                stayWalk.stop(); stayCell = null;
            }
        } else if (ticks % STAY_MOVE_TICKS == 0 && cells.size() > 1 && entity.getNavigation().isDone() && !entity.dailyLife().active()) {
            var next = cells.get(entity.getRandom().nextInt(cells.size()));
            if (!next.equals(entity.blockPosition()) && stayWalk.admits(entity, Vec3.atBottomCenterOf(next))) stayCell = next;
        }
    }

    public void stop() {
        phase = Phase.NONE; mode = ""; destination = null; mealStand = null; ticks = 0; desperate = false;
        walk.stop(); stayWalk.stop(); mealWalk.stop(); stayCell = null;
        SurfaceApproach.stopWalking(entity);
    }
}
