package io.github.longshou.mcyukkuri.plant;

import io.github.longshou.mcyukkuri.entity.SceneHold;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceTier;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The driver of a loading arm. The trolley runs along the overhead rail cells that touch this block (a polyline through their centres, see
 * {@link RailPath}); the claw hangs under it on a rope, one rider at a time. What it does is data, set by whoever builds the line:
 * <pre>Jobs:[{Kind:"LOAD", PickMin:[I;x,y,z], PickMax:[I;x,y,z], Stop:[I;x,y,z], Next:[I;x,y,z], Admit:1b, Gates:[..]},
 *        {Kind:"UNLOAD", Stop:[I;x,y,z], Drop:[D;x,y,z], Sink:[I;x,y,z], Gates:[..]}]</pre>
 * LOAD lifts a body from the pick box onto the empty cart resting at Stop and sends the cart toward Next; UNLOAD lifts the rider off the cart
 * at Stop and sets it down at Drop (into the machine at Sink, which must accept it first). A gate is
 * {Kind:"STOP_FREE", At:[I;..]} (no cart there), {Kind:"SINK_FREE", At:[I;..]} (the machine there has room) or
 * {Kind:"BELOW", At:[I;..], Max:[I;..], Count:n} (fewer than n bodies in the box); all must hold.
 * Every wait reads the real world each time: a stop's cart, the bodies in a box, the machine's own state.
 */
public final class LoadingArmBlockEntity extends PlantBlockEntity {
    enum Phase { IDLE, APPROACH, DESCEND, TRIAL, CARRY, SET, RELEASE }

    record Gate(String kind, BlockPos at, BlockPos max, int count) {}
    record Job(boolean load, BlockPos pickMin, BlockPos pickMax, BlockPos stop, BlockPos next, Vec3 drop, BlockPos sink, boolean admit, List<Gate> gates) {}

    // Speeds (blocks per tick) are a range around these, shifted by up to 10% by this arm's position so two arms differ; slow enough to read as machines.
    static final double HORIZONTAL = .17, DOWN = .12, UP = .10;
    /** The claw seat must be within SEAT_GAP of where the body will sit; the jaws close only within CLOSE_H across and CLOSE_V up. */
    static final double SEAT_GAP = .25, CLOSE_H = .30, CLOSE_V = .25, ALIGN = .03;
    /** The lift of the trial hold, and the clearance kept over everything on the way (blocks). */
    static final double TRIAL_LIFT = 1.0, MARGIN = .30;
    static final int TRIAL_TICKS = 20, MISS_WAIT = 40, MAX_MISSES = 3, GIVE_UP = 1200, CHECK = 10, RELEASE_TICKS = 10, CLAW_WAIT = 40, PATH_REFRESH = 100;
    /** How far under the rail an idle claw hangs (its seat), and the rope never gets shorter than this. */
    private static final double IDLE_DEPTH = 2.6, MIN_ROPE = .2, PULLEY = 3 / 16.0;

    private List<Job> jobs = List.of();
    private RailPath path;
    private long pathAt = Long.MIN_VALUE, loadedAt = Long.MIN_VALUE, idleUntil;
    private ArmClaw claw;
    private UUID clawId, target, missed;
    private Vec3 missedAt;
    private Phase phase = Phase.IDLE;
    private int job = -1, timer, misses;
    private double seatY0;
    private boolean toFloor;
    // This tick's claw position, written back once at the end of the tick.
    private double curS, curY;

    public LoadingArmBlockEntity(BlockPos pos, BlockState state) { super(PlantWorld.LOADING_ARM_ENTITY.get(), pos, state); }

    private double scale() { return 1 + ((getBlockPos().asLong() % 21 + 21) % 21 - 10) / 100.0; }

    // ---------------------------------------------------------------- claw ownership

    boolean owns(ArmClaw candidate) {
        if (claw == candidate) return true;
        if (claw != null && !claw.isRemoved()) return false;
        claw = candidate;
        clawId = candidate.getUUID();
        setChanged();
        return true;
    }

    /** The arm block was taken away: a rider falls straight down (the stated consequence of losing the arm) and the claw goes. */
    void armRemoved() {
        if (claw == null) return;
        var rider = claw.rider();
        if (rider != null) {
            Motor.dismount(rider, rider.position(), Vec3.ZERO, "arm_lost");
            GameplayLog.event(rider, PlantKeys.LOG, "release cause=arm_removed");
        }
        claw.discard();
        claw = null;
    }

    // ---------------------------------------------------------------- tick

    @Override public void serverTick(ServerLevel level) {
        long now = level.getGameTime();
        if (loadedAt == Long.MIN_VALUE) loadedAt = now;
        if (jobs.isEmpty()) return;
        if (path == null || now - pathAt >= PATH_REFRESH) { path = trace(level); pathAt = now; }
        if (!ensureClaw(level, now)) return;
        curS = path.project(claw.getX(), claw.getZ())[0];
        curY = claw.getY();
        switch (phase) {
            case IDLE -> idle(level, now);
            case APPROACH -> approach(level, now);
            case DESCEND -> descend(level, now);
            case TRIAL -> trial(level);
            case CARRY -> carry(level);
            case SET -> set(level);
            case RELEASE -> release();
        }
        double[] at = path.at(curS);
        claw.driveTo(new Vec3(at[0], curY, at[1]));
        claw.setHeading((float) path.heading(curS));
        boolean working = phase != Phase.IDLE;
        var state = getBlockState();
        if (state.getValue(LoadingArmBlock.WORKING) != working) level.setBlock(getBlockPos(), state.setValue(LoadingArmBlock.WORKING, working), 3);
    }

    private boolean ensureClaw(ServerLevel level, long now) {
        if (claw != null && !claw.isRemoved()) return true;
        claw = null;
        if (clawId != null) {
            if (level.getEntity(clawId) instanceof ArmClaw found) { claw = found; return true; }
            // Just after a load the claw entity may not be in the level yet; give it a moment before making another.
            if (now - loadedAt < CLAW_WAIT) return false;
        }
        endRun();
        var home = path.at(0);
        var fresh = PlantWorld.CLAW.get().create(level);
        fresh.setArm(getBlockPos(), getBlockPos().getY());
        fresh.driveTo(new Vec3(home[0], getBlockPos().getY() - IDLE_DEPTH, home[1]));
        level.addFreshEntity(fresh);
        claw = fresh;
        clawId = fresh.getUUID();
        setChanged();
        GameplayLog.world(level, PlantKeys.LOG, "claw_spawn arm={}", getBlockPos().toShortString());
        return true;
    }

    private void endRun() { phase = Phase.IDLE; target = null; job = -1; timer = 0; toFloor = false; setChanged(); }

    // ---------------------------------------------------------------- path and motion

    private RailPath trace(ServerLevel level) {
        var xs = new ArrayList<Double>();
        var zs = new ArrayList<Double>();
        Set<BlockPos> seen = new HashSet<>();
        var cell = getBlockPos();
        Direction heading = null;
        xs.add(cell.getX() + .5);
        zs.add(cell.getZ() + .5);
        seen.add(cell);
        while (xs.size() < 64) {
            BlockPos next = null;
            Direction ahead = null;
            var order = new ArrayList<Direction>();
            if (heading != null) order.add(heading);
            for (var d : Direction.Plane.HORIZONTAL) if (d != heading) order.add(d);
            for (var d : order) {
                var n = cell.relative(d);
                if (!seen.contains(n) && level.getBlockState(n).is(PlantWorld.LOADING_ARM_RAIL.get())) { next = n; ahead = d; break; }
            }
            if (next == null) break;
            seen.add(next);
            cell = next;
            heading = ahead;
            xs.add(cell.getX() + .5);
            zs.add(cell.getZ() + .5);
        }
        return new RailPath(xs.stream().mapToDouble(Double::doubleValue).toArray(), zs.stream().mapToDouble(Double::doubleValue).toArray());
    }

    /** Moves along the rail toward {@code s}; true once there. */
    private boolean stepS(double s) {
        double d = s - curS, step = Math.min(Math.abs(d), HORIZONTAL * scale());
        curS += Math.signum(d) * step;
        return Math.abs(s - curS) <= ALIGN;
    }

    private boolean stepUp(double y) {
        if (curY >= y - 1e-6) return true;
        curY = Math.min(y, curY + UP * scale());
        return curY >= y - 1e-6;
    }

    private boolean stepDown(double y) {
        if (curY <= y + 1e-6) return true;
        curY = Math.max(y, curY - DOWN * scale());
        return curY <= y + 1e-6;
    }

    /** Highest seat the claw can take with the rope still showing: the ring (a block over the jaws) must stay under the pulley. */
    private double ceiling(float height, float width) {
        return getBlockPos().getY() + PULLEY - MIN_ROPE - (height - .05) - ArmClawScale.of(width);
    }

    /**
     * The seat height that clears everything on the way from {@code from} to {@code to} along the rail: the highest collision top or cart (with
     * its rider) in the corridor, plus {@link #MARGIN}. Returns the current height when the way is clear of anything.
     */
    private double travelY(ServerLevel level, double from, double to) {
        double lo = Math.min(from, to), hi = Math.max(from, to), top = Double.NEGATIVE_INFINITY;
        int railY = getBlockPos().getY();
        for (double s = lo; ; s = Math.min(hi, s + .5)) {
            double[] p = path.at(s);
            for (int x = (int) Math.floor(p[0] - .6); x <= (int) Math.floor(p[0] + .6); x++)
                for (int z = (int) Math.floor(p[1] - .6); z <= (int) Math.floor(p[1] + .6); z++)
                    for (int y = railY - 8; y < railY; y++) {
                        var at = new BlockPos(x, y, z);
                        var shape = level.getBlockState(at).getCollisionShape(level, at);
                        if (!shape.isEmpty()) top = Math.max(top, y + shape.max(Direction.Axis.Y));
                    }
            for (Minecart cart : level.getEntitiesOfClass(Minecart.class, new AABB(p[0] - .7, railY - 8, p[1] - .7, p[0] + .7, railY, p[1] + .7))) {
                top = Math.max(top, cart.getBoundingBox().maxY);
                for (var rider : cart.getPassengers()) top = Math.max(top, rider.getBoundingBox().maxY);
            }
            if (s >= hi) break;
        }
        return top == Double.NEGATIVE_INFINITY ? curY : top + MARGIN;
    }

    // ---------------------------------------------------------------- jobs

    private boolean gatesHold(ServerLevel level, Job j) {
        for (var gate : j.gates) {
            switch (gate.kind) {
                case "STOP_FREE" -> { if (CartStop.occupied(level, gate.at)) return false; }
                case "SINK_FREE" -> { if (!(level.getBlockEntity(gate.at) instanceof PlantSink sink && sink.free())) return false; }
                case "BELOW" -> {
                    var box = new AABB(gate.at.getX(), gate.at.getY(), gate.at.getZ(), gate.max.getX() + 1, gate.max.getY() + 1, gate.max.getZ() + 1);
                    if (level.getEntitiesOfClass(YukkuriEntity.class, box, YukkuriEntity::isAlive).size() >= gate.count) return false;
                }
                default -> throw new IllegalStateException("unknown plant gate " + gate.kind);
            }
        }
        return true;
    }

    private YukkuriEntity pickCandidate(ServerLevel level, Job j) {
        var box = new AABB(j.pickMin.getX(), j.pickMin.getY(), j.pickMin.getZ(), j.pickMax.getX() + 1, j.pickMax.getY() + 3, j.pickMax.getZ() + 1);
        return level.getEntitiesOfClass(YukkuriEntity.class, box, b -> b.isAlive() && !b.isPassenger() && b.getBbWidth() <= .90
                        && !SceneHold.held(b) && !b.life().isSleeping() && (!j.admit || ManjuAdmission.ok(b))
                        && path.project(b.getX(), b.getZ())[1] <= CLOSE_H
                        && !(b.getUUID().equals(missed) && missedAt != null && b.position().distanceToSqr(missedAt) < .25))
                .stream().min(Comparator.comparingDouble(b -> Math.abs(path.project(b.getX(), b.getZ())[0] - curS))).orElse(null);
    }

    private void idle(ServerLevel level, long now) {
        // An idle claw hangs high, clear of everything it served.
        double home = getBlockPos().getY() - IDLE_DEPTH;
        if (curY < home) { stepUp(home); return; }
        if (now < idleUntil || now % CHECK != 0) return;
        for (int i = 0; i < jobs.size(); i++) {
            var j = jobs.get(i);
            var cart = CartStop.cartAt(level, j.stop);
            if (cart == null || !CartStop.resting(cart) || !gatesHold(level, j)) continue;
            YukkuriEntity who;
            if (j.load) {
                if (CartStop.hasRider(cart)) continue;
                who = pickCandidate(level, j);
            } else {
                who = cart.getFirstPassenger() instanceof YukkuriEntity r ? r : null;
                if (who != null && j.sink != null && !(level.getBlockEntity(j.sink) instanceof PlantSink sink && sink.accepts(who))) who = null;
            }
            if (who == null) continue;
            job = i;
            target = who.getUUID();
            phase = Phase.APPROACH;
            timer = 0;
            toFloor = false;
            setChanged();
            GameplayLog.event(who, PlantKeys.LOG, "arm_start kind={} arm={}", j.load ? "LOAD" : "UNLOAD", getBlockPos().toShortString());
            return;
        }
    }

    private YukkuriEntity targetBody(ServerLevel level) {
        return target != null && level.getEntity(target) instanceof YukkuriEntity b && b.isAlive() ? b : null;
    }

    private void miss(ServerLevel level, long now, YukkuriEntity body, String cause) {
        claw.setClosed(false);
        misses++;
        missed = target;
        missedAt = body == null ? null : body.position();
        GameplayLog.world(level, PlantKeys.LOG, "arm_miss cause={} misses={}", cause, misses);
        idleUntil = now + (misses >= MAX_MISSES ? GIVE_UP : MISS_WAIT);
        if (misses >= MAX_MISSES) misses = 0;
        endRun();
    }

    private void approach(ServerLevel level, long now) {
        var j = jobs.get(job);
        var body = targetBody(level);
        if (body == null || j.load && body.isPassenger() || claw.rider() != null) { endRun(); return; }
        double[] goal = path.project(body.getX(), body.getZ());
        claw.setGrip(body.getBbHeight(), body.getBbWidth());
        double travel = Math.max(travelY(level, curS, goal[0]), curY);
        if (travel > ceiling(body.getBbHeight(), body.getBbWidth())) {
            GameplayLog.world(level, PlantKeys.LOG, "plant_travel_blocked need={}", travel);
            idleUntil = now + GIVE_UP;
            endRun();
            return;
        }
        if (Math.abs(goal[0] - curS) <= ALIGN) { phase = Phase.DESCEND; return; }
        if (stepUp(travel)) stepS(goal[0]);
    }

    private void descend(ServerLevel level, long now) {
        var body = targetBody(level);
        if (body == null || jobs.get(job).load && body.isPassenger()) { endRun(); return; }
        double[] goal = path.project(body.getX(), body.getZ());
        if (Math.abs(goal[0] - curS) > ALIGN) stepS(goal[0]);
        if (!stepDown(body.getY())) return;
        double[] at = path.at(curS);
        double across = Math.hypot(at[0] - body.getX(), at[1] - body.getZ());
        if (across > CLOSE_H || Math.abs(curY - body.getY()) > CLOSE_V) { miss(level, now, body, "too_far"); return; }
        claw.setClosed(true);
        // The claw's position is normally written at the end of the tick; the body is gripped where the claw will stand.
        var seat = new Vec3(at[0], curY, at[1]);
        double gap = seat.distanceTo(body.position());
        claw.driveTo(seat);
        if (!Motor.mount(body, claw, "arm_grab")) {
            GameplayLog.event(body, PlantKeys.LOG, "arm_grab_refused");
            miss(level, now, body, "refused");
            return;
        }
        GameplayLog.event(body, PlantKeys.LOG, "arm_grab gap={}", String.format(Locale.ROOT, "%.2f", gap));
        misses = 0;
        seatY0 = curY;
        timer = 0;
        phase = Phase.TRIAL;
        Performances.play(body, "fear.grabbed", Facts.of("afraid"));
        setChanged();
    }

    private void trial(ServerLevel level) {
        var body = claw.rider();
        if (body == null) { claw.setClosed(false); endRun(); return; }
        if (!stepUp(seatY0 + TRIAL_LIFT)) return;
        if (timer == 0) GameplayLog.event(body, PlantKeys.LOG, "arm_trial");
        if (timer % 20 == 0) Performances.play(body, "fear.grabbed", Facts.of("afraid"));
        if (++timer >= TRIAL_TICKS) { phase = Phase.CARRY; timer = 0; }
    }

    /** Where the carried body will sit: on the empty cart at the stop (LOAD), or at the drop point (UNLOAD); null when the cart is not there. */
    private Vec3 seat(ServerLevel level, Job j, YukkuriEntity body) {
        if (!j.load) return j.drop;
        var cart = CartStop.cartAt(level, j.stop);
        if (cart == null || CartStop.hasRider(cart)) return null;
        // The cart waits for the load: the body hanging over it may push it, so the arm holds it still (a vehicle write).
        CartStop.hold(cart);
        return cart.getPassengerRidingPosition(body).subtract(body.getVehicleAttachmentPoint(cart));
    }

    private void carry(ServerLevel level) {
        var j = jobs.get(job);
        var body = claw.rider();
        if (body == null) { claw.setClosed(false); endRun(); return; }
        Vec3 seat = seat(level, j, body);
        if (seat == null && !toFloor) {
            toFloor = true;
            GameplayLog.event(body, PlantKeys.LOG, "arm_cart_missing");
        }
        if (toFloor) { phase = Phase.SET; return; }
        double[] dest = path.project(seat.x, seat.z);
        double travel = Math.max(travelY(level, curS, dest[0]), curY);
        if (travel > ceiling(claw.gripHeight(), claw.gripWidth())) {
            GameplayLog.world(level, PlantKeys.LOG, "plant_travel_blocked need={}", travel);
            toFloor = true;
            phase = Phase.SET;
            return;
        }
        if (stepUp(travel) && stepS(dest[0])) phase = Phase.SET;
    }

    /** The highest solid top under the claw, where a body set down from here stands. */
    private double floorBelow(ServerLevel level) {
        double[] at = path.at(curS);
        for (int y = (int) Math.floor(curY); y > level.getMinBuildHeight(); y--) {
            var pos = new BlockPos((int) Math.floor(at[0]), y, (int) Math.floor(at[1]));
            var shape = level.getBlockState(pos).getCollisionShape(level, pos);
            if (!shape.isEmpty()) return y + shape.max(Direction.Axis.Y);
        }
        return level.getMinBuildHeight();
    }

    private void set(ServerLevel level) {
        var j = jobs.get(job);
        var body = claw.rider();
        if (body == null) { claw.setClosed(false); endRun(); return; }
        Vec3 seat = toFloor ? null : seat(level, j, body);
        if (!toFloor && seat == null) toFloor = true;
        double goalY = toFloor ? floorBelow(level) + .05 : seat.y + (j.load ? 0 : .05);
        if (!toFloor) {
            double[] dest = path.project(seat.x, seat.z);
            if (Math.abs(dest[0] - curS) > ALIGN) stepS(dest[0]);
        }
        // A body boarding the cart is lowered to its real seat height, so the mount's settle is under 0.05 block, not a visible drop;
        // the floor and the drop point keep their small hang (the dismount lets it fall the last bit).
        double reach = !toFloor && j.load ? goalY : goalY + SEAT_GAP - .05;
        boolean lowering = curY > reach + 1e-6;
        if (!stepDown(reach)) return;
        // The carried body trails the claw by the tick's step: boarding waits the one tick it takes to catch up with the seat.
        if (lowering && !toFloor && j.load) return;
        double[] at = path.at(curS);
        var here = new Vec3(at[0], curY, at[1]);
        claw.driveTo(here);
        if (toFloor) {
            Motor.dismount(body, body.position(), Vec3.ZERO, "arm_return");
            GameplayLog.event(body, PlantKeys.LOG, "arm_place floor");
        } else if (j.load) {
            var cart = CartStop.cartAt(level, j.stop);
            double gap = here.distanceTo(seat);
            if (cart == null || !Motor.mount(body, cart, "arm_load")) {
                toFloor = true;
                GameplayLog.event(body, PlantKeys.LOG, "arm_load_refused");
                return;
            }
            GameplayLog.event(body, PlantKeys.LOG, "arm_load gap={} stop={}", String.format(Locale.ROOT, "%.2f", gap), j.stop.toShortString());
            if (j.next != null) CartStop.launch(cart, j.stop, j.next);
        } else {
            var cart = CartStop.cartAt(level, j.stop);
            Motor.dismount(body, body.position(), Vec3.ZERO, "arm_place");
            if (cart != null) CartStop.doneTags(cart).forEach(cart::removeTag);
            GameplayLog.event(body, PlantKeys.LOG, "arm_place drop={}", j.drop);
        }
        claw.setClosed(false);
        phase = Phase.RELEASE;
        timer = 0;
        toFloor = false;
    }

    private void release() {
        if (++timer >= RELEASE_TICKS) endRun();
    }

    // ---------------------------------------------------------------- save and load

    private static BlockPos block(CompoundTag tag, String key) {
        int[] at = tag.getIntArray(key);
        return new BlockPos(at[0], at[1], at[2]);
    }

    private static void put(CompoundTag tag, String key, BlockPos at) { tag.putIntArray(key, new int[] {at.getX(), at.getY(), at.getZ()}); }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("Jobs")) {
            var parsed = new ArrayList<Job>();
            for (Tag raw : tag.getList("Jobs", Tag.TAG_COMPOUND)) {
                var t = (CompoundTag) raw;
                boolean load = t.getString("Kind").equals("LOAD");
                var gates = new ArrayList<Gate>();
                for (Tag g : t.getList("Gates", Tag.TAG_COMPOUND)) {
                    var gt = (CompoundTag) g;
                    gates.add(new Gate(gt.getString("Kind"), block(gt, "At"), gt.contains("Max") ? block(gt, "Max") : null, gt.getInt("Count")));
                }
                var drop = t.getList("Drop", Tag.TAG_DOUBLE);
                parsed.add(new Job(load, load ? block(t, "PickMin") : null, load ? block(t, "PickMax") : null, block(t, "Stop"),
                        t.contains("Next") ? block(t, "Next") : null, load ? null : new Vec3(drop.getDouble(0), drop.getDouble(1), drop.getDouble(2)),
                        t.contains("Sink") ? block(t, "Sink") : null, t.getBoolean("Admit"), List.copyOf(gates)));
            }
            jobs = List.copyOf(parsed);
        }
        clawId = tag.hasUUID("Claw") ? tag.getUUID("Claw") : null;
        target = tag.hasUUID("Target") ? tag.getUUID("Target") : null;
        phase = tag.contains("Phase") ? Phase.valueOf(tag.getString("Phase")) : Phase.IDLE;
        job = tag.contains("Job") ? tag.getInt("Job") : -1;
        misses = tag.getInt("Misses");
        seatY0 = tag.getDouble("SeatY0");
        if (phase != Phase.IDLE && (job < 0 || job >= jobs.size())) endRun();
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        var list = new ListTag();
        for (var j : jobs) {
            var t = new CompoundTag();
            t.putString("Kind", j.load ? "LOAD" : "UNLOAD");
            if (j.load) { put(t, "PickMin", j.pickMin); put(t, "PickMax", j.pickMax); }
            put(t, "Stop", j.stop);
            if (j.next != null) put(t, "Next", j.next);
            if (j.drop != null) {
                var d = new ListTag();
                d.add(DoubleTag.valueOf(j.drop.x));
                d.add(DoubleTag.valueOf(j.drop.y));
                d.add(DoubleTag.valueOf(j.drop.z));
                t.put("Drop", d);
            }
            if (j.sink != null) put(t, "Sink", j.sink);
            t.putBoolean("Admit", j.admit);
            var gates = new ListTag();
            for (var g : j.gates) {
                var gt = new CompoundTag();
                gt.putString("Kind", g.kind);
                put(gt, "At", g.at);
                if (g.max != null) put(gt, "Max", g.max);
                gt.putInt("Count", g.count);
                gates.add(gt);
            }
            t.put("Gates", gates);
            list.add(t);
        }
        tag.put("Jobs", list);
        if (clawId != null) tag.putUUID("Claw", clawId);
        if (target != null) tag.putUUID("Target", target);
        tag.putString("Phase", phase.name());
        tag.putInt("Job", job);
        tag.putInt("Misses", misses);
        tag.putDouble("SeatY0", seatY0);
    }
}
