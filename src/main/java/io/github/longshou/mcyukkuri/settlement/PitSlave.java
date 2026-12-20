package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.life.PoopBlockEntity;
import io.github.longshou.mcyukkuri.life.Poops;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
 * Eating droppings is poor food: {@code LifeMeal.PIT_MEAL_NUTRITION} nutrition, hygiene lost, no healing.
 */
public final class PitSlave {
    private enum Phase { NONE, RETURN, EAT, STAY }
    /** Nutrition at or below which it takes a portion. */
    public static final float HUNGRY_AT = 50;
    private static final float BEG_BELOW = 30;
    /** The existing distance to a heap. A stand can lean across the pit's one-block lip. */
    private static final double MEAL_REACH = .6;
    private static final int REFRESH_TICKS = 100, STAY_MOVE_TICKS = 160, RETRY_TICKS = 200, BEG_TICKS = 600;
    private final YukkuriEntity entity;
    private Phase phase = Phase.NONE;
    private List<BlockPos> cells = List.of();
    private long cellsAt = Long.MIN_VALUE, retryAt, begAt, begUntil;
    private BlockPos destination;
    private Vec3 mealStand;
    private BlockPos rejectedFrom;
    private final Set<BlockPos> rejectedHeaps = new HashSet<>();
    private int ticks;
    private final GoTo.Travel walk = new GoTo.Travel(), stayWalk = new GoTo.Travel();
    private BlockPos stayCell;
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
    /** A slave eats the droppings it is given or finds in its pit. */
    public boolean eatsWaste() { return slave(); }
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
    /** Its post: stay in the pit unless it has cleaning to do for the one who assigned it (that is read, not claimed). */
    public List<Desire> offers() {
        if (!penned() || level().getGameTime() < retryAt || !ready() || entity.settlement().duties().workPending()) return List.of();
        return List.of(Desire.offer("pit", "stay", null, 70, 0, Tier.ORDINARY,
                () -> List.of(entity.blockPosition(), cells.size()), () -> "phase=" + phase));
    }
    public boolean stillValid() { return !offers().isEmpty(); }
    public ExecutorGate.Step advance() { tick(); return ExecutorGate.Step.RUNNING; }

    public void tick() {
        ticks++;
        if (!inPit(entity.blockPosition())) {
            inside = false;
            // Out on the ground after a heap the members left near the pit: finish the meal, then go back.
            if (phase == Phase.EAT && entity.life().nutrition() <= HUNGRY_AT && entity.life().canEat() && eat()) return;
            returnToPit();
            return;
        }
        if (!inside) {
            // A real arrival, whether the walk was still under way or an interruption had already put it down in the pit.
            inside = true; phase = Phase.NONE; destination = null; walk.stop();
            GameplayLog.event(entity, "settlement", "pit slave back in pit at={} cells={}", entity.blockPosition(), cells.size());
        }
        if (entity.life().nutrition() <= HUNGRY_AT && entity.life().canEat() && eat()) return;
        if (phase == Phase.EAT) SurfaceApproach.halt(entity);
        stay();
    }

    private void returnToPit() {
        if (phase != Phase.RETURN) {
            if (phase == Phase.EAT) SurfaceApproach.stopWalking(entity);
            phase = Phase.RETURN; ticks = 0;
            var nearest = nearestCell();
            GameplayLog.limited(entity, "settlement", "pit_return", 600, "pit slave return start pit={} distance={} cause=outside_pit nutrition={}", () -> new Object[]{
                        nearest, String.format("%.1f", Math.sqrt(nearest.distSqr(entity.blockPosition()))), entity.life().nutrition()});
            destination = nearest;
        } else if (destination == null || ticks % 100 == 0) destination = nearestCell();
        var stand = Vec3.atBottomCenterOf(destination);
        var result = walk.tick("pit_return", entity, stand, 1.0, level().getGameTime() + 600, () -> entity.distanceToSqr(stand) < 1);
        if (result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST) {
            retryAt = level().getGameTime() + RETRY_TICKS;
            GameplayLog.limited(entity, "settlement", "pit_return_failed", 600, "pit slave return failed reason=no_path pit={} distance={}", () -> new Object[]{
                        destination, String.format("%.1f", Math.sqrt(destination.distSqr(entity.blockPosition())))});
        }
    }
    private BlockPos nearestCell() {
        var here = entity.blockPosition();
        return cells.stream().min(Comparator.comparingDouble(c -> c.distSqr(here))).orElseThrow();
    }

    /** True while a portion is being approached or taken. */
    private boolean eat() {
        if (!entity.onGround()) return true;
        if (!entity.blockPosition().equals(rejectedFrom)) {
            rejectedFrom = entity.blockPosition();
            rejectedHeaps.clear();
        }
        var heap = phase == Phase.EAT && destination != null
                && level().getBlockEntity(destination) instanceof PoopBlockEntity current
                && current.count() > 0 ? current : chooseMeal();
        if (heap == null) return false;
        var cell = heap.getBlockPos();
        var heapCentre = Vec3.atBottomCenterOf(cell);
        if (!canReachHeap(entity.position(), heapCentre)) {
            var move = SurfaceApproach.walkResult(entity, mealStand, null, 1.0);
            if (move == SurfaceApproach.Result.MOVING || move == SurfaceApproach.Result.WAITING) return true;
            refuseHeap(cell);
            SurfaceApproach.halt(entity);
            phase = Phase.NONE;
            return false;
        }
        SurfaceApproach.halt(entity);
        double before = heap.count();
        if (!heap.eat(bite -> entity.life().beginMeal(bite, null, false))) {
            GameplayLog.limited(entity, "settlement", "pit_eat_refused", 600, "pit slave meal refused reason=mouth_unavailable heap={} nutrition={}",
                    cell, entity.life().nutrition());
            return false;
        }
        GameplayLog.event(entity, "settlement", "pit slave eats droppings heap={} volume={} -> {} nutrition={} in_pit={}",
                cell, before, heap.count(), entity.life().nutrition(), inPit(cell));
        phase = Phase.NONE;
        return true;
    }

    private PoopBlockEntity chooseMeal() {
        var here = entity.position();
        var pool = cells;
        var richest = Poops.richest(level(), pool, here);
        boolean ground = false;
        if (richest == null && entity.life().nutrition() < BEG_BELOW) {
            // Starving with the pit empty, it takes what its members left on the ground near the pit (they soil it when
            // the bank is too far or they cannot hold on); the pit stays its post, it goes back after the meal.
            pool = groundHeaps();
            richest = Poops.richest(level(), pool, here);
            ground = richest != null;
        }
        if (richest == null) {
            beg();
            GameplayLog.limited(entity, "settlement", "pit_hungry", 600, "pit slave hungry reason=no_droppings cells={} nutrition={}",
                    cells.size(), entity.life().nutrition());
            return null;
        }
        for (var heap = richest; heap != null; heap = Poops.richest(level(),
                pool.stream().filter(cell -> !rejectedHeaps.contains(cell)).toList(), here)) {
            var cell = heap.getBlockPos();
            var centre = Vec3.atBottomCenterOf(cell);
            var stand = canReachHeap(here, centre) ? here : null;
            if (stand == null && rejectedHeaps.contains(cell)) continue;
            if (stand == null) {
                stand = SurfaceApproach.floor(entity, centre);
                boolean onGround = ground;
                if (stand == null || !mealStandFits(stand, centre, onGround) || !SurfaceApproach.canApproach(entity, stand))
                    stand = SurfaceApproach.contactStands(entity, centre.add(0, .5, 0), MEAL_REACH - SurfaceApproach.ARRIVAL, null,
                                    at -> mealStandFits(at, centre, onGround)).stream()
                            .filter(at -> SurfaceApproach.canApproach(entity, at)).findFirst().orElse(null);
            }
            if (stand != null) {
                phase = Phase.EAT;
                destination = cell;
                mealStand = stand;
                return heap;
            }
            refuseHeap(cell);
        }
        return null;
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

    private void refuseHeap(BlockPos cell) {
        if (rejectedHeaps.add(cell)) {
            Performances.play(entity, "sad.pit_heap_unreachable", Facts.of(""));
            GameplayLog.limited(entity, "settlement", "pit_heap_unreachable", 200,
                    "pit slave contact blocked reason=no_reachable_stand heap={} nutrition={}", cell, entity.life().nutrition());
        }
    }

    /** Starving with nothing to eat, it pleads with a member standing at the bank (the outcome is unchanged). */
    private void beg() {
        long now = level().getGameTime();
        if (entity.life().nutrition() >= BEG_BELOW || now < begAt) return;
        begAt = now + 40;
        var box = entity.getBoundingBox().inflate(6);
        var member = LoadedGroupMembers.minimum(level(), box, LoadedGroupMembers.query(level(), entity.settlement().group().id, box,
                peer -> peer != entity && SettlementSociety.accepted(peer) && peer.hasLineOfSight(entity)), entity::distanceToSqr);
        if (member == null) return;
        begAt = now + BEG_TICKS;
        entity.getLookControl().setLookAt(member, 30, 30);
        begUntil = now + 60;
        GameplayLog.event(entity, "settlement", "pit slave begs member={} nutrition={}", member.getUUID(), entity.life().nutrition());
    }

    private void stay() {
        phase = Phase.STAY;
        if (stayCell != null) {
            var stand = Vec3.atBottomCenterOf(stayCell);
            if (entity.dailyLife().active() || stayWalk.tick("pit_stay", entity, stand, .7, level().getGameTime() + 200, () -> entity.distanceToSqr(stand) < 1) != IntentRunner.Result.RUNNING) {
                stayWalk.stop(); stayCell = null;
            }
        } else if (ticks % STAY_MOVE_TICKS == 0 && cells.size() > 1 && entity.getNavigation().isDone() && !entity.dailyLife().active()) {
            var next = cells.get(entity.getRandom().nextInt(cells.size()));
            if (!next.equals(entity.blockPosition()) && stayWalk.admits(entity, Vec3.atBottomCenterOf(next))) stayCell = next;
        }
    }

    public void stop() {
        phase = Phase.NONE; destination = null; ticks = 0; walk.stop(); stayWalk.stop(); stayCell = null;
        SurfaceApproach.stopWalking(entity);
    }
}
