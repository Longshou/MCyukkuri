package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.body.DetachedItems;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.life.CareBlock;
import io.github.longshou.mcyukkuri.life.CareBlockEntity;
import io.github.longshou.mcyukkuri.life.PoopBlockEntity;
import io.github.longshou.mcyukkuri.life.Poops;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.ExecutorGate;
import io.github.longshou.mcyukkuri.intent.Tier;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.EventHooks;
import java.util.ArrayList;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;

/** Low-priority, interruptible duties. The mouth holds the actual waste load until it is set down. */
public final class SettlementDuties {
    private enum Task { NONE, RETREAT, PICKUP, SCOOP, TOILET, DUMP }
    private final YukkuriEntity entity;
    private Task task = Task.NONE;
    private ItemEntity item;
    private BlockPos destination, toilet, workCenter, heap;
    /** The key of the duty taken up (what the chooser holds). */
    private Object held;
    private Task heldTask = Task.NONE;
    /** The slave's life in the waste pit (its goal runs whenever no assigned work is pending). */
    private final PitSlave pit;
    private long pendingCheckAt;
    private boolean pending;
    private static final long DUTY_TICKS = 400;
    private record Budget(Task task, Object target, long deadline) {}
    private Budget budget;
    private long deadline;
    private int wait;
    private final GoTo.Travel walk = new GoTo.Travel();
    public SettlementDuties(YukkuriEntity entity) { this.entity = entity; pit = new PitSlave(entity); }
    public PitSlave pit() { return pit; }
    private ServerLevel level() { return (ServerLevel)entity.level(); }
    public ItemStack carrying() { return mouth().stack(Purpose.DUTY); }
    private MouthOccupancy mouth() { return entity.component(YukkuriComponents.MOUTH); }
    private void store(ItemStack stack) { mouth().set(Purpose.DUTY, stack); }
    public boolean active() { return task != Task.NONE; }
    public String activity() { return task == Task.RETREAT ? Behaviors.SETTLEMENT_WITHDRAW : Behaviors.SETTLEMENT_CLEAN; }
    public void clock() {
        if (wait > 0) wait--;
        if (entity.tickCount % 100 == 0 && !carrying().isEmpty() && assigner() == null) dropCarrying();
        if (!active() && wait == 0 && ready()) {
            long now = level().getGameTime();
            if (now >= memoUntil) { memo = plan(); memoUntil = now + 40; }
        }
    }

    private boolean ready() {
        var brood = entity.family().brood();
        return entity.isAlive() && entity.status().identity().wild() && !entity.inert() && !entity.isPanicking() && !entity.isCommandPlaying()
                && !entity.operations().active() && !entity.isPassenger()
                && !entity.isInWaterOrBubble() && !entity.isOnFire()
                && !(active() ? entity.life().nutrition() < 15 || entity.life().energy() < 15 : entity.life().hasUrgentNeed())
                && entity.life().nutrition() >= (active() ? 15 : 40) && entity.life().energy() >= (active() ? 15 : 35)
                && !entity.life().isSleeping() && entity.life().mealTicks() == 0 && !entity.family().active()
                && (brood == null || brood.cancelled || brood.complete()) && !entity.dailyLife().active()
                && !entity.groupInteraction().active() && !entity.playLife().active()
                && !entity.independence().householdOuting() && !entity.wintering().active()
                && !SettlementEvents.reserved(entity) && entity.onGround();
    }
    private YukkuriEntity assigner() {
        if (!entity.status().identity().wild()) return null;
        if (!entity.family().adult() && !entity.family().readyForOwnNest()) return null;
        if (entity.settlement().society().role() != SettlementData.Role.UNUN_SLAVE) return null;
        var record = entity.settlement().society().record();
        if (record == null || record.assignedBy == null || record.assignedUntil <= level().getGameTime()) return null;
        var candidate = level().getEntity(record.assignedBy);
        return candidate instanceof YukkuriEntity member && member.isAlive() && !member.inert()
                && SettlementSociety.sameGroup(entity, member) && SettlementSociety.accepted(member)
                && entity.distanceToSqr(member) <= 32 * 32 ? member : null;
    }
    private boolean local(BlockPos pos) {
        var group = entity.settlement().group();
        return group != null && level().hasChunkAt(pos) && pos.distSqr(group.center) <= 32 * 32;
    }
    private boolean workArea(BlockPos pos) { return workArea(workCenter, pos); }
    private boolean workArea(BlockPos center, BlockPos pos) {
        return center != null && local(pos) && pos.distSqr(center) <= 6 * 6;
    }
    /** Land households work around their assigner's real shelter. */
    private BlockPos workCenter(YukkuriEntity assigner) {
        return assigner == null ? null : assigner.life().homeStand();
    }

    /** There must be a real cleanup source near the working centre before a duty is taken up. */
    private boolean workAvailable(BlockPos center) {
        if (center == null || !local(center)) return false;
        if (!carrying().isEmpty()) return true;
        for (var waste : level().getEntitiesOfClass(ItemEntity.class, new AABB(center).inflate(6, 2, 6), candidate -> candidate.isAlive()
                && candidate.getItem().is(ModItems.WASTE.get()) && !candidate.hasPickUpDelay()
                && candidate.getPersistentData().getLong("YukkuriClearedUntil") <= level().getGameTime()))
            if (waste.blockPosition().distSqr(center) <= 6 * 6) return true;
        for (var pos : BlockPos.betweenClosed(center.offset(-6, -2, -6), center.offset(6, 2, 6)))
            if (local(pos) && pos.distSqr(center) <= 6 * 6 && level().getBlockEntity(pos) instanceof CareBlockEntity care
                    && care.kind() == CareBlock.Kind.TOILET && care.waste() > 0) return true;
        var group = entity.settlement().group();
        for (var poop : Poops.near(level(), center, 6, 3))
            if (poop.count() > 0 && local(poop.getBlockPos()) && poop.getBlockPos().distSqr(center) <= 6 * 6
                    && !GroupPits.inPit(level(), group, poop.getBlockPos())) return true;
        return false;
    }

    /**
     * Whether a slave has real cleaning to do right now (its assigner stands behind it, there is something to carry and it is fit
     * to work): then its pit goal gives way to the duty. Re-read every 40 ticks.
     */
    public boolean workPending() {
        if (active()) return true;
        long now = level().getGameTime();
        if (now < pendingCheckAt) return pending;
        pendingCheckAt = now + 40;
        var assigner = assigner();
        var center = workCenter(assigner);
        pending = (!carrying().isEmpty() || assigner != null && center != null && local(center) && workAvailable(center))
                && assigner != null && canUseMouth() && entity.life().nutrition() >= 40 && entity.life().energy() >= 35 && !entity.life().hasUrgentNeed()
                && EventHooks.canEntityGrief(level(), entity);
        return pending;
    }

    /** What a duty would be about, read from the world without touching any state. */
    private record Plan(Task task, ItemEntity item, BlockPos heap, BlockPos toilet, BlockPos destination, BlockPos workCenter,
                        YukkuriEntity other) {
        Object target() {
            return switch (task) {
                case PICKUP -> item.getUUID();
                case SCOOP -> heap;
                case TOILET -> toilet;
                case RETREAT -> other.getUUID();
                default -> destination;
            };
        }
    }
    private Plan memo;
    private long memoUntil;

    /** The one duty on offer (a shunned outcast's withdrawal, or cleaning for its assigner): pure, so the chooser may read it freely. */
    public List<Desire> offers() {
        if (active()) return canContinue() ? List.of(offer(heldTask, held)) : List.of();
        if (wait > 0 || !ready()) return List.of();
        return memo == null ? List.of() : List.of(offer(memo.task(), memo.target()));
    }
    private Desire offer(Task kind, Object target) {
        return Desire.offer("duty", kind.name().toLowerCase(Locale.ROOT), target, kind == Task.RETREAT ? 62 : 50, 0, Tier.ORDINARY,
                () -> List.of(entity.blockPosition(), target), () -> "task=" + kind);
    }
    private Plan plan() {
        var record = entity.settlement().society().record();
        if (record == null) return null;
        if (record.role == SettlementData.Role.OUTCAST) {
            var source = record.observer == null ? null : level().getEntity(record.observer);
            if (!(source instanceof YukkuriEntity observer) || !observer.isAlive() || !SettlementSociety.rejects(observer, entity)
                    || !observer.hasLineOfSight(entity) || entity.distanceToSqr(observer) > 36) return null;
            return new Plan(Task.RETREAT, null, null, null, null, null, observer);
        }
        var assigner = assigner();
        if (assigner == null || !canUseMouth() || !EventHooks.canEntityGrief(level(), entity)) return null;
        var center = workCenter(assigner);
        if (center == null || !local(center)) return null;
        var dump = dumpSite(center);
        if (dump == null) return null;
        if (!carrying().isEmpty()) return new Plan(Task.DUMP, null, null, null, dump, center, assigner);
        var wasteItem = level().getEntitiesOfClass(ItemEntity.class, entity.getBoundingBox().inflate(8), waste -> waste.isAlive()
                && waste.getItem().is(ModItems.WASTE.get()) && !waste.hasPickUpDelay() && workArea(center, waste.blockPosition())
                && !GroupPits.inPit(level(), entity.settlement().group(), waste.blockPosition())
                && waste.getPersistentData().getLong("YukkuriClearedUntil") <= level().getGameTime() && entity.hasLineOfSight(waste))
                .stream().sorted(Comparator.comparingDouble(entity::distanceToSqr))
                .filter(waste -> entity.life().dryStand(waste.blockPosition()) && entity.life().reachable(waste.blockPosition(), false))
                .findFirst().orElse(null);
        if (wasteItem != null) return new Plan(Task.PICKUP, wasteItem, null, null, dump, center, assigner);
        var poopHeap = Poops.near(level(), center, 6, 3).stream().filter(poop -> poop.count() > 0).map(poop -> poop.getBlockPos())
                .filter(pos -> workArea(center, pos) && entity.distanceToSqr(Vec3.atCenterOf(pos)) <= 12 * 12 && !GroupPits.inPit(level(), entity.settlement().group(), pos))
                .sorted(Comparator.comparingDouble(pos -> pos.distSqr(entity.blockPosition()))).limit(3)
                .filter(pos -> entity.life().dryStand(pos) && entity.life().reachable(pos, false)).findFirst().orElse(null);
        if (poopHeap != null) return new Plan(Task.SCOOP, null, poopHeap, null, dump, center, assigner);
        for (var pos : BlockPos.betweenClosed(center.offset(-6,-2,-6), center.offset(6,2,6))) {
            if (!workArea(center, pos) || entity.distanceToSqr(Vec3.atCenterOf(pos)) > 12 * 12) continue;
            if (level().getBlockEntity(pos) instanceof CareBlockEntity care && care.kind() == CareBlock.Kind.TOILET && care.waste() > 0
                    && standBeside(pos) != null) return new Plan(Task.TOILET, null, null, pos.immutable(), dump, center, assigner);
        }
        return null;
    }

    /** Takes up the offered duty on the surviving tick; the world is read again, and a changed one just defers the duty. */
    public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        var plan = plan();
        if (plan == null || plan.task() != task(offer) || !plan.target().equals(offer.desire().target())) { wait = 80; memoUntil = 0; return false; }
        held = plan.target(); heldTask = task = plan.task(); item = plan.item(); heap = plan.heap(); toilet = plan.toilet();
        workCenter = plan.workCenter();
        long now = level().getGameTime();
        if (budget != null && budget.task() == task && budget.target().equals(held)) {
            deadline = budget.deadline();
        } else {
            deadline = now + DUTY_TICKS;
            budget = new Budget(task, held, deadline);
        }
        if (task == Task.RETREAT) {
            var route = entity.status().reactions().threat().flight().retreatRoute(plan.other().position(), 10);
            if (route == null || !local(route.getTarget()) || !entity.life().dryStand(route.getTarget())) { stop(); return false; }
            destination = route.getTarget();
            return true;
        }
        destination = plan.destination();
        var assigner = plan.other();
        if (task == Task.PICKUP) GameplayLog.event(entity, "settlement", "cleanup start source=ground waste={} at={} dump={} assigner={}", item.getId(), item.blockPosition(), destination, assigner.getUUID());
        else if (task == Task.SCOOP) GameplayLog.event(entity, "settlement", "cleanup start source=heap at={} volume={} dump={} assigner={}", heap,
                Poops.portions(level(), heap), destination, assigner.getUUID());
        else if (task == Task.TOILET) GameplayLog.event(entity, "settlement", "cleanup start source=toilet at={} dump={} assigner={}", toilet, destination, assigner.getUUID());
        return true;
    }
    private static Task task(Chooser.Offer<Drive.Executor> offer) { return Task.valueOf(offer.desire().intentId().toUpperCase(Locale.ROOT)); }
    /** One tick of the taken-up duty. */
    public ExecutorGate.Step advance() {
        routeFailed = false;
        tickGoal();
        if (routeFailed) return ExecutorGate.Step.FAILED;
        return active() ? ExecutorGate.Step.RUNNING : ExecutorGate.Step.DONE;
    }
    public boolean stillValid() { return active() && canContinue(); }
    private BlockPos dumpSite(BlockPos workCenter) {
        // Outside the six-block cleaning area; bounded local dry paths only, never a teleport.
        // An independent resident may live here while currently roaming outside the work radius.
        // A community with a waste pit has everything carried there, into the dip itself.
        for (var cell : GroupPits.cells(level(), entity.settlement().group())) {
            if (!local(cell) || !entity.life().dryStand(cell)) continue;
            if (cell.distSqr(entity.blockPosition()) > GroupPits.NEAR * GroupPits.NEAR || entity.life().reachable(cell, false)) return cell;
        }
        var homes = new ArrayList<BlockPos>();
        for (var loaded : level().getAllEntities()) if (loaded instanceof YukkuriEntity resident && resident.isAlive()) {
            var home = resident.life().homeStand();
            if (home != null) homes.add(home);
        }
        for (var direction : Direction.Plane.HORIZONTAL) {
            BlockPos base = workCenter.relative(direction, 9);
            for (int rise = -2; rise <= 2; rise++) {
                var pos = base.above(rise);
                if (local(pos) && homes.stream().noneMatch(home -> home.distSqr(pos) < 36)
                        && entity.life().dryStand(pos) && entity.life().reachable(pos, false)) return pos;
            }
        }
        return null;
    }
    private BlockPos standBeside(BlockPos pos) {
        for (var direction : Direction.Plane.HORIZONTAL) {
            var stand = pos.relative(direction);
            if (local(stand) && entity.life().dryStand(stand) && entity.life().reachable(stand, false)) return stand;
        }
        return null;
    }
    private boolean canUseMouth() {
        return mouth().canHold(Purpose.DUTY);
    }

    public boolean canContinue() {
        if (!active() || !ready() || destination == null || !local(destination)) return false;
        if (task == Task.RETREAT) {
            var record = entity.settlement().society().record();
            var source = record == null || record.observer == null ? null : level().getEntity(record.observer);
            return entity.settlement().society().role() == SettlementData.Role.OUTCAST
                    && source instanceof YukkuriEntity observer && observer.isAlive() && SettlementSociety.rejects(observer, entity)
                    && observer.hasLineOfSight(entity) && entity.distanceToSqr(observer) < 12 * 12;
        }
        return assigner() != null && canUseMouth() && EventHooks.canEntityGrief(level(), entity);
    }
    /** The last {@link #advance} ended because the walk to the work ran out of ways (reported as a failure, not as done). */
    private boolean routeFailed;
    public void tickGoal() {
        if (!canContinue()) { stop(); return; }
        if (level().getGameTime() >= deadline) {
            GameplayLog.event(entity, "settlement", "duty expired task={} target={}", task, held);
            routeFailed = true; budget = null; stop();
            return;
        }
        if (task == Task.RETREAT) {
            var stand = Vec3.atBottomCenterOf(destination);
            var result = walk.tick("duty_retreat", entity, stand, 1, deadline,
                    () -> entity.distanceToSqr(stand) < .64);
            if (result != IntentRunner.Result.RUNNING) {
                if (result != IntentRunner.Result.DONE) routeFailed = true;
                budget = null;
                stop();
            }
            return;
        }
        if (task == Task.PICKUP) {
            if (item == null || !item.isAlive() || item.hasPickUpDelay() || !item.getItem().is(ModItems.WASTE.get())
                    || !workArea(item.blockPosition()) || !entity.hasLineOfSight(item)) { budget = null; stop(); return; }
            if (approach(item.blockPosition()) && entity.distanceToSqr(item) < 2.25) {
                store(item.getItem().copyWithCount(1));
                var remaining = item.getItem().copy(); remaining.shrink(1);
                if (remaining.isEmpty()) item.discard(); else item.setItem(remaining);
                item = null; task = Task.DUMP;
            }
        } else if (task == Task.SCOOP) {
            if (heap == null || !workArea(heap) || !(level().getBlockEntity(heap) instanceof PoopBlockEntity source) || source.count() == 0) { budget = null; stop(); return; }
            if (approach(heap) && entity.distanceToSqr(Vec3.atBottomCenterOf(heap)) < 2.25) {
                store(source.takeForCleanup());
                if (!carrying().isEmpty()) GameplayLog.event(entity, "settlement", "cleanup lifted source=heap at={} volume={}", heap, DetachedItems.volume(carrying()));
                heap = null;
                if (carrying().isEmpty()) { budget = null; stop(); } else task = Task.DUMP;
            }
        } else if (task == Task.TOILET) {
            if (toilet == null || !workArea(toilet) || !(level().getBlockEntity(toilet) instanceof CareBlockEntity care)
                    || care.kind() != CareBlock.Kind.TOILET || care.waste() == 0) { budget = null; stop(); return; }
            var stand = standBeside(toilet);
            if (stand == null) { budget = null; stop(); return; }
            if (approach(stand) && entity.distanceToSqr(Vec3.atCenterOf(toilet)) < 2.25 && clearContact(toilet)) {
                store(care.takeWasteForCleanup());
                if (!carrying().isEmpty()) GameplayLog.event(entity, "settlement", "cleanup lifted source=toilet at={} volume={}", toilet, DetachedItems.volume(carrying()));
                if (carrying().isEmpty()) { budget = null; stop(); } else task = Task.DUMP;
            }
        } else if (task == Task.DUMP && approach(destination)) {
            if (dropCarrying()) {
                entity.life().personality().decided("settlement_cleaned");
                GameplayLog.event(entity, "settlement", "cleanup done dumped_at={} pit={}", entity.blockPosition(),
                        GroupPits.inPit(level(), entity.settlement().group(), entity.blockPosition()));
                budget = null;
                stop();
            }
        }
    }
    private boolean clearContact(BlockPos pos) {
        var hit = level().clip(new ClipContext(entity.getEyePosition(), Vec3.atCenterOf(pos),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos);
    }
    private boolean approach(BlockPos pos) {
        if (!local(pos) || !entity.life().dryStand(pos)) { stop(); return false; }
        var stand = Vec3.atBottomCenterOf(pos);
        if (entity.distanceToSqr(stand) < .64) { walk.stop(); entity.getNavigation().stop(); return true; }
        var result = walk.tick("duty_walk", entity, stand, 1, deadline, () -> entity.distanceToSqr(stand) < .64);
        if (result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST) { routeFailed = true; budget = null; stop(); }
        return false;
    }
    public boolean dropCarrying() {
        if (carrying().isEmpty()) return true;
        if (carrying().is(ModItems.WASTE.get()) && carrying().getCount() == 1) {
            // Set down where it stands, in the pit when it has reached it (life/Poops); a spot nothing can take keeps the item as before.
            var group = entity.settlement().group();
            var cells = GroupPits.cells(level(), group);
            var placed = Poops.place(level(), entity.blockPosition(), carrying().copy(), cells.isEmpty() ? null : cell -> GroupPits.inCells(cells, cell));
            if (placed != null) {
                GameplayLog.event(entity, "settlement", "cleanup placed at={} volume={} -> {} overflow={}", placed.at(),
                        placed.before(), placed.after(), placed.overflow());
                store(ItemStack.EMPTY); return true;
            }
            double volume = DetachedItems.volume(carrying());
            if (volume > 1) {
                int whole = (int)volume;
                if (!dropLoose(new ItemStack(ModItems.WASTE.get(), whole))) return false;
                store(volume > whole ? DetachedItems.waste(volume - whole) : ItemStack.EMPTY);
                if (carrying().isEmpty()) return true;
            }
        }
        if (!dropLoose(carrying())) return false;
        store(ItemStack.EMPTY);
        return true;
    }
    public boolean putDownLoad() {
        if (!dropCarrying()) return false;
        if (active()) stop();
        return true;
    }
    private boolean dropLoose(ItemStack waste) {
        var drop = ItemContact.releaseSupported(entity, waste, 100);
        if (drop == null) return false;
        drop.getPersistentData().putLong("YukkuriClearedUntil", level().getGameTime() + 1200);
        GameplayLog.event(entity, "settlement", "cleanup dropped loose at={} volume={} waste={}",
                drop.blockPosition(), DetachedItems.volume(waste), drop.getUUID());
        return true;
    }
    public void cancelAssignment() { budget = null; if (active()) stop(); dropCarrying(); }
    public void stop() {
        task = Task.NONE; heldTask = Task.NONE; held = null; item = null; toilet = destination = workCenter = heap = null; deadline = 0; wait = 80;
        walk.stop();
        entity.getNavigation().stop();
    }
    public CompoundTag save() {
        var tag = new CompoundTag();
        return tag;
    }
    public void load(CompoundTag tag) {
        task = Task.NONE; item = null; toilet = destination = workCenter = null; budget = null; deadline = 0; wait = 80;
    }
}
