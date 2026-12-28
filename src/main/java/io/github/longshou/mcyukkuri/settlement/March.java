package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import static io.github.longshou.mcyukkuri.world.SearchBudget.generation;

import io.github.longshou.mcyukkuri.world.SearchBudget.Purpose;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/**
 * One body's walk with its moving community. It surveys a dry route to the new ground and walks it place by place. Where it finds no
 * way it does not ask the same question again but tries something else ({@link Means}), and starts afresh once it stands elsewhere.
 */
final class March {
    /** What a body tries, in this order: the new ground, its other side, the last place it had a way from, a companion's track, the old centre. */
    private enum Means { DIRECT, OTHER_SIDE, BACK, COMPANION, CENTRE }
    /** Path nodes between two places of a trail. */
    private static final int PLACE_GAP = 8;
    private static final double AT_PLACE = 1.5, PAST = 8, COMPANION_SIGHT = 16;

    private final YukkuriEntity entity;
    private final long generation = generation();
    private final GoTo.Travel travel = new GoTo.Travel();
    private final Deque<BlockPos> trail = new ArrayDeque<>();
    private BlockPos destination;
    private Means means;
    private boolean skipped;
    /** The last place of a trail it stood on. */
    private BlockPos reached;
    /** Where it found no way on, what it has tried since, and why the last of it failed. */
    private BlockPos stuckAt;
    private final Set<Means> tried = EnumSet.noneOf(Means.class);
    private String refusal;

    March(YukkuriEntity entity) { this.entity = entity; }

    boolean underway() { return !trail.isEmpty(); }
    String refusal() { return refusal; }

    /** Whether something is left to try from here; reads only. */
    boolean possible() {
        return Migration.readyToPlan(entity) && (tried.size() < Means.values().length || !entity.blockPosition().equals(stuckAt));
    }

    /** Surveys the next means that applies here and sets out; false when it finds no way, which is remembered. */
    boolean begin(SettlementData.Group group, BlockPos to) {
        if (!(entity.level() instanceof ServerLevel level) || !possible()) return false;
        if (!to.equals(destination)) { forget(); reached = null; }
        destination = to;
        if (tried.size() == Means.values().length) forget();
        var lease = SearchBudget.request(level, entity, Purpose.NAVIGATE, generation, SearchBudget.NAVIGATE);
        if (lease == null) return false;
        means = null;
        try (lease; var scope = lease.bind(entity)) {
            for (var next : Means.values()) {
                if (tried.contains(next)) continue;
                var companion = next == Means.COMPANION ? companion(group) : null;
                var goals = goals(next, group, companion);
                if (goals.isEmpty()) { tried.add(next); continue; }
                means = next;
                SearchBudget.path(entity);
                var route = entity.life().dryTravelPath(goals);
                if (route == null) break;
                lay(route);
                if (companion != null) companion.followOn(trail);
                skipped = false;
                if (means != Means.DIRECT) GameplayLog.event(entity, "settlement", "march tries another way group={} destination={} means={} places={} stuck={} reason={}",
                        group.id, destination, means, trail.size(), stuckAt, refusal);
                return true;
            }
        }
        blocked(group, "no_dry_route");
        return false;
    }

    private Set<BlockPos> goals(Means next, SettlementData.Group group, March companion) {
        return switch (next) {
            case DIRECT -> Migration.approaches(entity, destination, false);
            case OTHER_SIDE -> Migration.approaches(entity, destination, true);
            case BACK -> reached == null || at(reached, PAST / 2) ? Set.of() : Set.of(reached);
            case COMPANION -> companion == null ? Set.of() : new LinkedHashSet<>(companion.trail);
            case CENTRE -> group.center.equals(destination) || at(group.center, PAST) ? Set.of() : Migration.approaches(entity, group.center, false);
        };
    }

    /** The nearest member it sees on its own way to the same ground. */
    private March companion(SettlementData.Group group) {
        return entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(COMPANION_SIGHT), other -> other != entity
                        && other.isAlive() && group.id.equals(other.settlement().groupId()) && other.settlement().march().leadsTo(destination)
                        && Senses.sees(entity, other)).stream()
                .min(Comparator.comparingDouble(entity::distanceToSqr)).map(other -> other.settlement().march()).orElse(null);
    }

    private boolean leadsTo(BlockPos ground) { return underway() && ground.equals(destination) && leadsOn(); }

    /** Adds what is left of this trail behind the place where {@code other} joins it. */
    private void followOn(Deque<BlockPos> other) {
        boolean joined = false;
        for (var place : trail) {
            if (joined) other.add(place);
            else joined = place.equals(other.peekLast());
        }
    }

    private void lay(Path route) {
        trail.clear();
        int last = route.getNodeCount() - 1;
        for (int i = PLACE_GAP; i < last; i += PLACE_GAP) trail.add(route.getNodePos(i));
        trail.add(route.getTarget());
    }

    /** One tick of the walk. {@code DONE} at the end of the trail: the next look sets out again from there. */
    ExecutorGate.Step advance(SettlementData.Group group) {
        while (!trail.isEmpty() && at(trail.peekFirst(), AT_PLACE)) {
            if (travel.active()) {
                var reachedPlace = trail.peekFirst();
                if (trail.size() == 1)
                    travel.tick("settlement_march", entity, Vec3.atBottomCenterOf(reachedPlace), 1.0, () -> at(reachedPlace, AT_PLACE));
                else
                    travel.tickPassing("settlement_march", entity, Vec3.atBottomCenterOf(reachedPlace), 1.0, () -> at(reachedPlace, AT_PLACE));
            }
            arrived();
        }
        if (trail.isEmpty()) return ExecutorGate.Step.DONE;
        var place = trail.peekFirst();
        var result = trail.size() == 1
                ? travel.tick("settlement_march", entity, Vec3.atBottomCenterOf(place), 1.0, () -> at(place, AT_PLACE))
                : travel.tickPassing("settlement_march", entity, Vec3.atBottomCenterOf(place), 1.0, () -> at(place, AT_PLACE));
        if (result != IntentRunner.Result.EXHAUSTED && result != IntentRunner.Result.LOST) return ExecutorGate.Step.RUNNING;
        // Someone sits on that place, or the ground there changed: the one behind it may still be open.
        if (!skipped && trail.size() > 1) {
            skipped = true;
            travel.stop();
            trail.removeFirst();
            return ExecutorGate.Step.RUNNING;
        }
        blocked(group, "no_progress");
        return ExecutorGate.Step.FAILED;
    }

    private void arrived() {
        reached = trail.removeFirst();
        skipped = false;
        if (stuckAt == null) return;
        // Well past the place where it was stuck. A way back or a companion's track opens the first question again from here.
        if (leadsOn() && !reached.closerThan(stuckAt, PAST)) forget();
        else if (!leadsOn() && trail.isEmpty()) tried.removeAll(List.of(Means.DIRECT, Means.OTHER_SIDE));
    }

    private boolean leadsOn() { return means == Means.DIRECT || means == Means.OTHER_SIDE || means == Means.COMPANION; }

    private void blocked(SettlementData.Group group, String reason) {
        stuckAt = entity.blockPosition();
        if (means != null) tried.add(means);
        refusal = reason;
        trail.clear();
        GameplayLog.limited(entity, "settlement", "march." + reason, 600, "march route blocked group={} destination={} leg={} means={} reason={} tried={}",
                () -> new Object[]{group.id, destination, group.migrateLeg, means, reason, tried});
    }

    private void forget() {
        stuckAt = null;
        tried.clear();
        refusal = null;
    }

    void stop() {
        if (entity.level() instanceof ServerLevel level) SearchBudget.cancel(level, entity, Purpose.NAVIGATE, generation);
        travel.stop();
        trail.clear();
    }

    private boolean at(BlockPos place, double reach) {
        return entity.distanceToSqr(Vec3.atBottomCenterOf(place)) <= reach * reach;
    }
}
