package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.headwear.HullBounds;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.headwear.PlacedHatBehavior;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.surface.HostFrame;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.motor.action.Climb;
import io.github.longshou.mcyukkuri.motor.action.Right;
import io.github.longshou.mcyukkuri.motor.surface.Floor;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pose.BirthWay;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.StatusEvents;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.TreeMap;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Authored waterline travel and rocking. Passenger positions and food never change flotation; shared rider load warns and capsizes. */
public final class HullAfloat implements PlacedHatBehavior {
    private static final double DRAG = HullPresentation.number("drag"), CONTACT_STEP = .25;
    private final PlacedHatEntity hat;
    private final HullLarder larder = new HullLarder();
    /** Observed play events only; no decisions read these counters and they are not saved. */
    private final Map<String, Integer> playCounts = new TreeMap<>(Map.of(Behaviors.KID_BRIM_SPLASH, 0,
            Behaviors.KID_MIMIC_PADDLE, 0, Behaviors.KID_HIDE_BEHIND, 0, "fall_ins", 0));
    void playEvent(String kind) { playCounts.merge(kind, 1, Integer::sum); }
    boolean brimFall() { return HullPresentation.brimFall(phase.name()); }
    private enum Phase { UPRIGHT, ROCKING, FLIPPING, INVERTED }
    private Phase phase;
    /** The inverted pose the hit rocking swings around, taken when the hull comes down or a righting stops. */
    private float invertedBase;
    private final HullTriggers triggers = new HullTriggers();
    private int phaseTicks, shakes, capsizes, thrown;
    private long shakeTick;
    private final Map<Entity, Vec3> contactPositions = new HashMap<>();
    private String cause = "none";
    private double triggerValue;
    private boolean falling;
    private float flipFrom;
    private double impact;
    private boolean driftNoticed;
    private Vec3 drive = Vec3.ZERO;
    private Vec3 blockPush = Vec3.ZERO;
    private float turnBy;
    private double rightProgress = -1;
    private YukkuriEntity righter;
    private float rightStartRoll, rightStartPitch;

    private HullAfloat(PlacedHatEntity hat) {
        this.hat = hat;
        phase = hat.upsideDown() ? Phase.INVERTED : Phase.UPRIGHT;
        invertedBase = hat.roll();
    }
    HullLarder larder() { return larder; }

    /** How often {@code hat}'s hull has capsized so far: a change of the hull itself that voids a refusal read before it. */
    static int capsizeCount(PlacedHatEntity hat) { return hat.behavior() instanceof HullAfloat hull ? hull.capsizes : 0; }

    static double brimToward(PlacedHatEntity hat, Vec3 at) {
        var d = local(hat, at.x - hat.getX(), at.z - hat.getZ());
        return hat.profile().reach(Math.atan2(d[1], d[0])) * hat.unit();
    }
    private static double scale(PlacedHatEntity hat) { return hat.hullScale() / HullBounds.SCALE; }

    public static void register() {
        PlacedHatBehavior.register(new Provider() {
            @Override public String id() { return "afloat"; }
            @Override public boolean applies(PlacedHatEntity hat, PlacedHatBehavior current) {
                if (!hat.profile().seated()) return false;
                double water = surface(hat.level(), hat.getX(), hat.getY() - 2, hat.getZ());
                double brim = hat.position().y;
                // Water carries it; a hull it already carried keeps this behaviour where the water ends, so that it comes down on the
                // floor and becomes its owner's item instead of becoming a land hat with its crew still aboard.
                if (Double.isFinite(water) && water >= brim + HullBounds.KEEL * scale(hat)) return true;
                return current instanceof HullAfloat;
            }
            @Override public PlacedHatBehavior create(PlacedHatEntity hat) { return new HullAfloat(hat); }
        });
        PlacedHatBehavior.carrier(HullAfloat::floats);
    }

    /** Actual water lookup; no fluid is a legitimate boundary at the shore. */
    public static double surface(Level level, double x, double from, double z) {
        var pos = BlockPos.containing(x, from, z).mutable();
        double top = Double.NaN;
        for (int i = 0; i < 4 && level.hasChunkAt(pos); i++, pos.move(0, 1, 0)) {
            var fluid = level.getFluidState(pos);
            if (fluid.is(FluidTags.WATER)) top = pos.getY() + fluid.getHeight(level, pos);
            else if (!Double.isNaN(top)) break;
        }
        return top;
    }
    private double water() { return surface(hat.level(), hat.getX(), hat.getY() - 2, hat.getZ()); }

    /** The floating frame at this water cell and tick, before any load or shake. */
    static HostFrame frame(Level level, Vec3 at, float hullScale, float yaw) {
        long now = level.getGameTime();
        return frame(level, at, hullScale, yaw, HullPresentation.roll(now), HullPresentation.pitch(now), 0, now);
    }
    private static HostFrame frame(Level level, Vec3 at, float hullScale, float yaw, float roll, float pitch, double sink, long now) {
        double scale = hullScale / HullBounds.SCALE;
        double y = surface(level, at.x, at.y - 2, at.z) - HullPresentation.waterHeight(scale, roll, pitch)
                + HullPresentation.bob(now) * scale - sink;
        return new HostFrame(new Vec3(at.x, y, at.z), hullScale / 16.0, (float) Math.toRadians(180 - yaw), roll, pitch);
    }

    private float uprightRoll(long now, double loadRatio) {
        return HullPresentation.roll(now) + rocking(now) + HullPresentation.loadRock(now, loadRatio) + danceRock(now)[0];
    }

    private float uprightPitch(long now) { return HullPresentation.pitch(now) + danceRock(now)[1]; }

    private static final float[] NO_ROCK = {0, 0};

    /** A rider shaking its rump aboard (BoatDance's clip, or a seated joy's dance) rocks the hull in step with it, from side to side
     *  of the dancer herself: {roll, pitch} of the rock about her own fore-aft axis in the hull's level frame (she may have turned in
     *  the hollow; facing the bow it is all roll). Only the drawn tilt, never a shake toward capsize (no shake count, no phase
     *  change), so no rider is thrown and the hull never goes over by it, whatever the angle. */
    private float[] danceRock(long now) {
        for (var passenger : hat.getPassengers()) if (passenger instanceof YukkuriEntity y) {
            var current = y.motor().current();
            float rock;
            if (current != null && Behaviors.BOAT_RUMP_DANCE.equals(current.pose().clip()))
                rock = HullPresentation.danceRock(now - current.pose().startTick(), true);
            else if (y.reactionAction() == YukkuriAction.RUMP_DANCE) rock = HullPresentation.danceRock(now, false);
            else continue;
            // Her facing in the hull's level frame (the yaw part of HostFrame.toLocal; the bow is -Z).
            var facing = Vec3.directionFromRotation(0, y.yBodyRot);
            double yaw = Math.toRadians(180 - hat.getYRot());
            double fx = facing.x * Math.cos(yaw) - facing.z * Math.sin(yaw), fz = facing.x * Math.sin(yaw) + facing.z * Math.cos(yaw);
            return new float[]{(float) (-fz * rock), (float) (-fx * rock)};
        }
        return NO_ROCK;
    }

    /** How hard the hull still rocks from the player's shakes and hits: the same decay for both. */
    private float rocking(long now) {
        return HullPresentation.rock(now, shakes * Math.max(0, 1 - (now - shakeTick) / (double) HullTriggers.WINDOW));
    }

    private static Vec3 drift(Vec3 velocity, Vec3 drive) {
        return Motor.limitHorizontal(velocity.scale(DRAG).add(drive.scale(1 - DRAG)).multiply(1, 0, 1));
    }

    private record Forecast(long tick, HostFrame origin, Vec3 velocity, double load, Map<Integer, HostFrame> frames) {}
    private Forecast forecast;

    @Override public HostFrame frameAfter(PlacedHatEntity hat, int ticks) {
        long now = hat.level().getGameTime();
        var origin = hat.frame();
        var velocity = hat.getDeltaMovement();
        double load = hat.loadRatio();
        if (forecast == null || forecast.tick() != now || !forecast.origin().equals(origin)
                || !forecast.velocity().equals(velocity) || forecast.load() != load)
            forecast = new Forecast(now, origin, velocity, load, new HashMap<>());
        return forecast.frames().computeIfAbsent(ticks, ahead -> forecastFrame(hat, ahead));
    }

    private HostFrame forecastFrame(PlacedHatEntity hat, int ticks) {
        var at = hat.position();
        var velocity = hat.getDeltaMovement();
        for (int i = 0; i < ticks; i++) {
            velocity = drift(velocity, Vec3.ZERO);
            at = at.add(velocity);
        }
        long then = hat.level().getGameTime() + ticks;
        double load = hat.loadRatio();
        return frame(hat.level(), at, hat.hullScale(), hat.getYRot(), uprightRoll(then, load),
                uprightPitch(then), HullPresentation.loadSink(load) * scale(hat), then);
    }

    /** How deep (blocks) the water under the hull must be for it to float: shallower, its box rests on the floor. */
    static double draft(double scale) { return (HullBounds.WATERLINE - HullBounds.KEEL) * scale; }

    /** Whether the water under {@code at} has room for a hull of {@code hullScale}: its top at least a draft above the floor
     *  (the lowest flooded block's own collision top, so water lying half over a slab is no deeper than it looks). */
    public static boolean floats(Level level, Vec3 at, float hullScale) {
        double water = surface(level, at.x, at.y - 2, at.z);
        if (!Double.isFinite(water)) return false;
        var bottom = BlockPos.containing(at.x, water - .01, at.z);
        for (var below = bottom.below(); level.getFluidState(below).is(FluidTags.WATER); below = below.below()) bottom = below;
        var floor = level.getBlockState(bottom).getCollisionShape(level, bottom);
        double bed = bottom.getY() + (floor.isEmpty() ? 0 : floor.max(Direction.Axis.Y));
        return water - bed >= draft(hullScale / HullBounds.SCALE);
    }

    /** The water under her has no room for the hull: it rests on the floor and becomes its owner's one accessory item at once,
     *  its riders stepping off into the shallow water and its stores and stick falling out where they lie. */
    private void ground() {
        for (var p : List.copyOf(hat.getPassengers())) if (p instanceof YukkuriEntity y)
            Motor.dismount(y, y.position(), Vec3.ZERO, "grounded");
        larder.spill(hat, "grounded");
        hat.dropKit(hat.position(), Vec3.ZERO, "grounded");
        hat.dropAsItem("grounded");
    }

    @Override public void waterEntered(PlacedHatEntity hat, double speed) {
        if (speed >= HullPresentation.number("drop_speed")) trigger("impact", speed, false);
    }

    @Override public void loadChanged(PlacedHatEntity hat, YukkuriEntity body, String event) {
        if (phase != Phase.UPRIGHT || rightProgress >= 0) return;
        // The captain's body is excluded; only her carried young can add load when she boards.
        if (body.getUUID().equals(hat.ownerYukkuri()) && (event.equals("growth") || body.getPassengers().isEmpty())) return;
        double ratio = hat.loadRatio(), capacity = HullBounds.capacity(scale(hat));
        double chance = HullTriggers.overloadChance(ratio);
        double roll = hat.getRandom().nextDouble();
        boolean capsize = roll < chance;
        GameplayLog.event(hat, "aquatic", "load changed event={} body={} load={} capacity={} chance={} roll={} result={}",
                event, body.getUUID(), ratio * capacity, capacity, chance, roll, capsize ? "capsize" : "afloat");
        if (capsize) trigger("too_heavy", ratio, false);
        else if (chance > 0) AquaticLife.nearMiss(hat, ratio);
    }

    @Override public void tick(PlacedHatEntity hat) {
        double water = water();
        // Out of the water in the air (a fall carried it off the column it rode): it falls as any hat lying there does, and the water
        // below or the floor it lands on decides what it is.
        if (!Double.isFinite(water) && !hat.onGround()) { PlacedHatBehavior.LAND.tick(hat); return; }
        if (!floats(hat.level(), hat.position(), hat.hullScale())) { ground(); return; }
        long now = hat.level().getGameTime();
        impact = 0;
        wakeOnSplash();
        double loadRatio = hat.loadRatio();
        var sample = turbulence(water);
        if (triggers.water(sample)) trigger("turbulence", sample.angle(), sample.falling());
        if (phase == Phase.ROCKING && phaseTicks++ >= HullPresentation.number("rock_ticks")) {
            phase = Phase.FLIPPING; phaseTicks = 0; flipFrom = hat.roll();
            capsize();
        } else if (phase == Phase.FLIPPING && phaseTicks++ >= HullPresentation.number("flip_ticks")) {
            phase = Phase.INVERTED; phaseTicks = 0;
            Motor.hostPose(hat, hat.getYRot(), 180, 0);
            invertedBase = 180;
        }
        if (hat.isRemoved()) return;
        double warning = phase == Phase.UPRIGHT ? HullPresentation.loadWarning(loadRatio) : 0;
        double sink = phase == Phase.UPRIGHT ? HullPresentation.loadSink(loadRatio) * scale(hat) : 0;
        if (warning > 0) GameplayLog.limited(hat, "hat", "load_warning", 1200,
                "load warning ratio={} strength={} sink={}", loadRatio, warning, sink);
        hat.inverted(phase == Phase.INVERTED || phase == Phase.FLIPPING);
        float roll = switch (phase) {
            case UPRIGHT -> uprightRoll(now, loadRatio);
            case ROCKING -> HullPresentation.rock(now, HullTriggers.SHAKES + 1);
            case FLIPPING -> HullPresentation.turn(flipFrom, 180, phaseTicks / HullPresentation.number("flip_ticks"));
            case INVERTED -> rightProgress >= 0 ? hat.roll() : invertedBase + rocking(now);
        };
        float pitch = phase == Phase.INVERTED ? hat.pitch() : phase == Phase.UPRIGHT ? uprightPitch(now) : 0;
        // Pressed against a block, the hull does not turn a rider into it.
        if (turnBy != 0 && turnTraps(roll, pitch, sink, now)) turnBy = 0;
        var frame = frame(hat.level(), hat.position(), hat.hullScale(), hat.getYRot() + turnBy, roll, pitch, sink, now);
        Motor.hostPose(hat, hat.getYRot() + turnBy, frame.rollDeg(), frame.pitchDeg());
        var motion = drift(hat.getDeltaMovement(), drive.add(blockPush)).add(0, frame.origin().y - hat.getY(), 0);
        var travel = new Contact(motion, motion);
        double reach = HullBounds.RADIUS * scale(hat) + 1;
        var nearby = hat.level().getEntities(hat, hat.getBoundingBox().inflate(reach),
                e -> e instanceof LivingEntity || e instanceof Boat || e instanceof PlacedHatEntity);
        contactPositions.keySet().retainAll(nearby);
        for (var other : nearby) travel = contact(other, travel);
        var pushed = travel;
        clearLilyPads(hat, travel.move);
        travel = ridersStop(travel);
        Motor.velocity(hat, travel.velocity, "hull_drift");
        var actual = Motor.move(hat, travel.move, "hull_drift");
        noticeDrift(actual);
        var blocked = pushed.move.subtract(actual).multiply(1, 0, 1);
        if (blocked.lengthSqr() > 0) impact = Math.max(impact, pushed.velocity.dot(blocked.normalize()));
        if (StatusEvents.trace()) GameplayLog.event(hat, "hat",
                "travel at={} delta={} velocity={} drive={} impact={} riders={}", hat.position(), actual,
                hat.getDeltaMovement(), drive, impact, hat.getPassengers().size());
        drive = Vec3.ZERO; blockPush = Vec3.ZERO; turnBy = 0;
        if (triggers.impact(impact)) trigger("impact", impact, false);
    }

    /** A captain asleep aboard hears her young splash into the water (the cry and the splash are heard, a sleeper does not look): she
     *  wakes, and her ordinary rescue decision takes it from there. */
    private void wakeOnSplash() {
        if (!hat.isVehicle()) return;
        var captain = hat.owner();
        if (captain == null || !captain.life().isSleeping() || !AquaticLife.aboard(captain, hat)) return;
        for (var young : AquaticLife.splashing(captain)) {
            GameplayLog.event(captain, "aquatic", "night_rest heard splash young={} hat={}", young.getUUID(), hat.getUUID());
            captain.life().wakeForDanger("young_in_water");
            return;
        }
    }

    /**
     * A hull breaks the lily pads it or a rider runs into, like a vanilla boat, dropping each item and freeing the cell. A pad lies
     * over the hull's own box and meets a rider's first, which would stop the hull short of it: looked for over both, before the riders.
     */
    private static void clearLilyPads(PlacedHatEntity hat, Vec3 move) {
        var level = hat.level();
        if (level.isClientSide) return;
        int y = BlockPos.containing(hat.getX(), hat.getY() - .2, hat.getZ()).getY() + 1;
        var area = hat.getBoundingBox();
        for (var body : hat.getIndirectPassengers()) area = area.minmax(body.getBoundingBox());
        area = area.expandTowards(move.x, 0, move.z).inflate(HullBounds.EPSILON);
        for (var pad : BlockPos.betweenClosed(Mth.floor(area.minX), y, Mth.floor(area.minZ), Mth.floor(area.maxX), y, Mth.floor(area.maxZ))) {
            if (!level.hasChunkAt(pad) || !level.getBlockState(pad).is(Blocks.LILY_PAD)) continue;
            var leaf = level.getBlockState(pad).getShape(level, pad).bounds().move(pad);
            if (leaf.maxX <= area.minX || leaf.minX >= area.maxX || leaf.maxZ <= area.minZ || leaf.minZ >= area.maxZ) continue;
            level.destroyBlock(pad, true);
            GameplayLog.limited(hat, "hat", "lily_pad_break", 200, "broke lily pad at={}", pad.toShortString());
        }
    }

    /** The owner notices a real outward drift of the unattended hull once while it is afloat. */
    private void noticeDrift(Vec3 actual) {
        if (driftNoticed || hat.isVehicle() || drive.horizontalDistanceSqr() != 0 || actual.horizontalDistanceSqr() == 0) return;
        var owner = hat.owner();
        if (owner == null || !owner.isAlive() || owner.distanceToSqr(hat) > 16 * 16 || !Senses.sees(owner, hat)) return;
        var fromOwner = hat.position().subtract(owner.position());
        if (fromOwner.horizontalDistanceSqr() <= fromOwner.subtract(actual).horizontalDistanceSqr()) return;
        driftNoticed = true;
        owner.speakCue("hat_drifting");
    }

    private static boolean falling(FluidState fluid) {
        return fluid.is(FluidTags.WATER) && fluid.hasProperty(FlowingFluid.FALLING) && fluid.getValue(FlowingFluid.FALLING);
    }
    private HullTriggers.Water turbulence(double water) {
        var cell = BlockPos.containing(hat.getX(), water - .01, hat.getZ());
        var flows = new ArrayList<HullTriggers.Flow>();
        for (var neighbour : List.of(cell.north(), cell.south(), cell.east(), cell.west())) {
            var fluid = hat.level().getFluidState(neighbour);
            if (!fluid.is(FluidTags.WATER)) continue;
            var flow = fluid.getFlow(hat.level(), neighbour);
            flows.add(new HullTriggers.Flow(flow.x, flow.z, falling(fluid)));
        }
        return HullTriggers.classify(falling(hat.level().getFluidState(cell)), flows);
    }
    private void trigger(String kind, double value, boolean falling) {
        if (phase != Phase.UPRIGHT || rightProgress >= 0) return;
        cause = kind; triggerValue = value; this.falling = falling;
        phase = Phase.ROCKING; phaseTicks = 0; shakes = 0;
        startle();
    }

    /** Everyone aboard feels the hull go over: a young one is frightened, an adult merely startled, for as long as the
     *  hard rock and the roll take. Nobody is told what the hull does next. */
    private void startle() {
        int ticks = (int) (HullPresentation.number("rock_ticks") + HullPresentation.number("flip_ticks"));
        for (var passenger : hat.getPassengers()) if (passenger instanceof YukkuriEntity y) {
            // a sleeper is thrown awake by the rocking before it is startled
            y.life().wakeForDanger("hull_rocked");
            boolean adult = y.family().adult();
            if (!adult) y.mind().felt(EmotionEvent.FRIGHTENED);
            Performances.play(y, "fear.hull_rocked", Facts.of(Behaviors.BOAT_ROCK_STARTLE).stage(adult ? "adult" : "young"));
            GameplayLog.event(y, "aquatic", "rocked hat={} cause={} phase={} adult={} line={} ticks={}",
                    hat.getUUID(), cause, phase, adult, Behaviors.BOAT_ROCK_STARTLE, ticks);
        }
    }
    @Override public boolean shake(PlacedHatEntity hat, Player by) {
        if (hat.level().isClientSide) return true;
        interruptRighting(hat, by, "player_shake");
        if (phase != Phase.UPRIGHT) return !hat.getPassengers().isEmpty();
        // An empty hull is no longer shaken into an item: it takes hits (hit), which rock it the same way.
        if (hat.getPassengers().isEmpty()) return false;
        shakeTick = hat.level().getGameTime();
        shakes = triggers.shake(shakeTick);
        GameplayLog.event(hat, "hat", "shake player={} count={} window={}", by.getUUID(), shakes, HullTriggers.WINDOW);
        if (shakes == HullTriggers.SHAKES) trigger("shake", shakes, false);
        return true;
    }
    /** An empty floating hull a player hit: each hit rocks it, and the existing shake threshold turns it once into its hat
     *  item, its stores and stick falling out where it lies. Occupied hulls leave every hit to the body aboard. */
    @Override public boolean hit(PlacedHatEntity hat, Player by) {
        if (hat.level().isClientSide || !hat.getPassengers().isEmpty()) return false;
        if (phase != Phase.UPRIGHT && phase != Phase.INVERTED) return false;
        interruptRighting(hat, by, "player_hit");
        shakeTick = hat.level().getGameTime();
        shakes = triggers.shake(shakeTick);
        GameplayLog.event(hat, "hat", "hit player={} count={} phase={} inverted={} window={}", by.getUUID(), shakes, phase,
                hat.upsideDown(), HullTriggers.WINDOW);
        if (shakes == HullTriggers.SHAKES) hat.dropAsItem("hit_empty");
        return true;
    }
    /** A player's hand on a hull one of its own is turning back over stops that action where it is. */
    private void interruptRighting(PlacedHatEntity hat, Player by, String cause) {
        if (righter == null) return;
        double progress = rightProgress;
        righter.motor().interrupt(cause);
        GameplayLog.event(hat, "hat", "righting interrupted player={} progress={}", by.getUUID(), progress);
    }
    private Vec3 thrownVelocity(Vec3 at) {
        double a = Math.atan2(at.z - hat.getZ(), at.x - hat.getX());
        double speed = HullPresentation.number("throw_horizontal");
        return hat.getDeltaMovement().add(Math.cos(a) * speed, HullPresentation.number("throw_vertical"), Math.sin(a) * speed);
    }
    private void capsize() {
        thrown = hat.getPassengers().size();
        for (var p : List.copyOf(hat.getPassengers())) if (p instanceof YukkuriEntity y) {
            // The young on a rider's head go over with her, thrown the same way, and are rescued like the rest.
            ParentCarry.shedHead(y, thrownVelocity(y.position()), "thrown");
            y.motor().interrupt("capsized");
            Motor.dismount(y, y.position(), thrownVelocity(y.position()), "thrown");
            y.waterDistress().plunge(YukkuriAction.BOAT_THROWN);
            // Water is no fright to a body made for it, but being thrown out of its own hull is: the course a land body gets on
            // climbing out (WaterDistress.shaken) starts here for the aquatic one, stronger for the timid and the uncontrolled.
            if (y.profile().aquatic()) {
                var self = y.life().personality();
                y.mind().feeling().capsized(.25f + .3f * (1 - self.boldness() / 100f) + .15f * (1 - self.selfControl() / 100f));
            }
        }
        larder.spill(hat, cause);
        hat.dropKit(hat.position(), hat.getDeltaMovement(), "capsized");
        capsizes++;
        GameplayLog.event(hat, "hat",
                "capsized cause={} value={} falling={} shake_window={} turbulent_ticks={} angle_limit={} impact_limit={} drop_limit={} count={} form={} thrown={} owner={}",
                cause, triggerValue, falling, HullTriggers.WINDOW, HullTriggers.WET_TICKS, HullTriggers.ANGLE,
                HullTriggers.IMPACT, HullPresentation.number("drop_speed"), capsizes, hat.formId(), thrown, hat.ownerYukkuri());
        if (cause.equals("too_heavy")) AquaticLife.overloadCapsized(hat, triggerValue);
    }

    private record Contact(Vec3 move, Vec3 velocity) {}

    /** Its riders are bodies too: the drift stops where the first rider (or a young it carries) would come within the brim's
     *  {@link HullBounds#EPSILON} of a block, as the hull's own box stops at the bank, so a hull pushed against the bank never
     *  presses a rider into it and a rider by the bank still has room to take off. One already that close still keeps the room
     *  its eyes need (the box vanilla smothers). The stopped part of the velocity is gone, as the hull's own. */
    private Contact ridersStop(Contact travel) {
        var flat = travel.move.multiply(1, 0, 1);
        if (flat.lengthSqr() == 0) return travel;
        var allowed = flat;
        for (var body : hat.getIndirectPassengers()) {
            var box = body.getBoundingBox();
            double eyes = body.getBbWidth() * (.5 - HullBounds.EYE_BOX);
            allowed = Entity.collideBoundingBox(body, allowed, box.inflate(HullBounds.EPSILON, 0, HullBounds.EPSILON), hat.level(), List.of());
            allowed = Entity.collideBoundingBox(body, allowed, box.deflate(eyes, 0, eyes), hat.level(), List.of());
        }
        if (allowed.equals(flat)) return travel;
        var v = travel.velocity;
        return new Contact(new Vec3(allowed.x, travel.move.y, allowed.z),
                new Vec3(allowed.x == flat.x ? v.x : 0, v.y, allowed.z == flat.z ? v.z : 0));
    }

    /** Whether turning by {@code turnBy} now would carry a rider (or a young it carries) into a block it is clear of. */
    private boolean turnTraps(float roll, float pitch, double sink, long now) {
        var level = hat.level();
        var still = frame(level, hat.position(), hat.hullScale(), hat.getYRot(), roll, pitch, sink, now);
        var turned = frame(level, hat.position(), hat.hullScale(), hat.getYRot() + turnBy, roll, pitch, sink, now);
        for (var rider : hat.getPassengers()) {
            var local = hat.riders().local(rider.getUUID());
            var shift = turned.toWorld(local).subtract(still.toWorld(local));
            for (var body : rider.getSelfAndPassengers().toList()) {
                var box = body.getBoundingBox();
                double eyes = body.getBbWidth() * (.5 - HullBounds.EYE_BOX);
                if (enters(body, box, shift) || enters(body, box.deflate(eyes, 0, eyes), shift)) return true;
            }
        }
        return false;
    }

    private static boolean enters(Entity body, AABB box, Vec3 shift) {
        return !body.level().getBlockCollisions(body, box).iterator().hasNext()
                && body.level().getBlockCollisions(body, box.move(shift)).iterator().hasNext();
    }

    /** Resolve entity contact before the single collision-aware move; only the approaching normal is removed. */
    private Contact contact(Entity other, Contact travel) {
        var previous = contactPositions.remove(other);
        if (other.isSpectator() || other.noPhysics || other.isPassenger() || other.isPassengerOfSameVehicle(hat)) return travel;
        // A body in the air by its own action (a hop's flight, a thrown body, a climb's hop up) is no obstacle: contact would only
        // drag the hull out from under a landing the flight planned from where the hull was at take-off.
        if (other instanceof YukkuriEntity y && (Attach.of(y) instanceof AttachState.Airborne || y.family().freeFalling() || !Floor.standing(y)
                || y.motor().current() instanceof Climb climb && climb.host() == hat
                || y.motor().current() instanceof Right right && right.host() == hat)) return travel;
        var hull = hat.getBoundingBox();
        var box = other.getBoundingBox();
        if (box.minY >= hull.maxY || box.maxY <= hull.minY) return travel;
        // Only consecutive physical contact samples measure impact; a completed flight is not a fresh collision impulse.
        contactPositions.put(other, other.position());
        double dx = other.getX() - hat.getX(), dz = other.getZ() - hat.getZ(), distance = Math.hypot(dx, dz);
        if (distance < 1e-4) { dx = hat.getId() < other.getId() ? 1 : -1; dz = 0; distance = 1; }
        double gap = distance - (hull.getXsize() + Math.max(box.getXsize(), box.getZsize())) / 2;
        var normal = new Vec3(dx / distance, 0, dz / distance);
        var observed = previous == null ? Vec3.ZERO : other.position().subtract(previous).multiply(1, 0, 1);
        double approach = travel.velocity.subtract(observed).dot(normal);
        double normalMove = travel.move.dot(normal);
        // Vanilla boats start their soft push at this margin; observe the same contact instead of letting it hide a slow approach.
        double margin = other instanceof Boat ? .2 : 0;
        if (gap > margin + Math.max(0, normalMove) + 1e-7) return travel;
        double correction = Math.min(CONTACT_STEP, Math.max(0, normalMove - gap)), lost = Math.max(0, approach);
        if (previous != null) impact = Math.max(impact, lost);
        return new Contact(travel.move.subtract(normal.scale(correction)), travel.velocity.subtract(normal.scale(lost)));
    }

    @Override public boolean right(PlacedHatEntity hat, YukkuriEntity by, double progress, String cause) {
        if (phase == Phase.FLIPPING) { phase = Phase.INVERTED; phaseTicks = 0; }
        if (phase != Phase.INVERTED) return false;
        if (righter == null) { righter = by; rightStartRoll = hat.roll(); rightStartPitch = hat.pitch(); }
        if (righter != by) return false;
        rightProgress = progress;
        Motor.hostPose(hat, hat.getYRot(), HullPresentation.turn(rightStartRoll, 0, progress), HullPresentation.turn(rightStartPitch, 0, progress));
        if (progress >= 1) {
            phase = Phase.UPRIGHT; rightProgress = -1; righter = null;
            hat.inverted(false);
            GameplayLog.event(hat, "hat", "righted cause={} by={} owner={} count={}", cause, by.getUUID(), hat.ownerYukkuri(), capsizes);
        }
        return true;
    }
    @Override public void stopRight(PlacedHatEntity hat, YukkuriEntity by) {
        if (righter == by) { righter = null; rightProgress = -1; invertedBase = hat.roll(); }
    }
    @Override public boolean thrust(PlacedHatEntity hat, YukkuriEntity by, Vec3 water, float turn) {
        if (!drivable(hat)) return false;
        drive = water; turnBy = turn;
        return true;
    }
    @Override public boolean drivable(PlacedHatEntity hat) { return (phase == Phase.UPRIGHT || phase == Phase.INVERTED) && rightProgress < 0; }
    @Override public boolean easeFromBlock(PlacedHatEntity hat, Vec3 away) {
        if (!drivable(hat) || away.horizontalDistanceSqr() < 1e-8) return false;
        double maxSpeed = HullPresentation.number("impact_speed") * 0.5;
        double maxDrive = maxSpeed / (1 - DRAG);
        double step = Math.min(away.horizontalDistance() + HullBounds.EPSILON, maxSpeed);
        var combined = blockPush.add(away.multiply(1, 0, 1).normalize().scale(step / (1 - DRAG)));
        blockPush = combined.horizontalDistanceSqr() > maxDrive * maxDrive ? combined.normalize().scale(maxDrive) : combined;
        return true;
    }
    @Override public boolean afloat(PlacedHatEntity hat) { return true; }
    @Override public boolean pushable(PlacedHatEntity hat) { return true; }
    @Override public boolean holds(PlacedHatEntity hat, Item item) { return larder.has(one -> one.is(item)); }
    @Override public boolean store(PlacedHatEntity hat, ItemStack stack, Player by) { return larder.store(hat, stack, by); }
    @Override public int stock(PlacedHatEntity hat, ItemStack food, int count) { return larder.stock(hat, food, count); }
    @Override public ItemStack take(PlacedHatEntity hat, YukkuriEntity by, Predicate<ItemStack> wanted) {
        var source = larder.source(hat, by, wanted, "feed");
        if (source == null) return ItemStack.EMPTY;
        var portion = source.item();
        source.take();
        return portion;
    }
    @Override public void release(PlacedHatEntity hat, String cause) { contactPositions.clear(); larder.spill(hat, cause); }
    @Override public boolean catches(PlacedHatEntity hat) { return false; }
    @Override public HatBirth birthCabin(PlacedHatEntity hat, YukkuriEntity mother) { return new HatBirth(hat, mother); }
    @Override public double seatLift(PlacedHatEntity hat, YukkuriEntity body) {
        return body != null && !body.getUUID().equals(hat.ownerYukkuri()) ? HullBounds.SEAT_LIFT : 0;
    }
    @Override public OptionalDouble support(PlacedHatEntity hat, Vec3 local, YukkuriEntity body) {
        var cabin = body.getUUID().equals(hat.ownerYukkuri()) ? body.family().birthCabin() : null;
        if (cabin != null && body.family().cabinBirth() && (body.family().laboring() || BirthWay.resting(body.getAnimationId())))
            return OptionalDouble.of(cabin.underside());
        // Young seat a little above the cloth so a crouching clip (landed on a flat floor) no longer sinks into it.
        var seat = PlacedHatBehavior.super.support(hat, local, body);
        double lift = seatLift(hat, body);
        return seat.isPresent() && lift != 0 ? OptionalDouble.of(seat.getAsDouble() + lift) : seat;
    }
    @Override public boolean steady(PlacedHatEntity hat) { return phase == Phase.UPRIGHT && rightProgress < 0; }
    @Override public boolean keepsOff(PlacedHatEntity hat, YukkuriEntity body, Vec3 stop) { return BrimHuddle.keepsOff(hat, body, stop); }
    @Override public String captainClip(PlacedHatEntity hat, String clip) { return BrimHuddle.clip(hat, clip); }
    @Override public long captainClock(PlacedHatEntity hat, long own) { return BrimHuddle.start(hat, own); }
    /** An ordinary parent reads the hull sitting low and rocking: she takes no young aboard past its load warning. */
    @Override public double loadLimit(PlacedHatEntity hat) { return HullPresentation.number("load_warning"); }
    @Override public boolean retrievable(PlacedHatEntity hat, YukkuriEntity owner) {
        return steady(hat) && hat.getPassengers().isEmpty();
    }
    @Override public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putString("Phase", phase.name()); tag.putInt("PhaseTicks", phaseTicks); tag.putFloat("FlipFrom", flipFrom);
        tag.putInt("Capsizes", capsizes); tag.putInt("Thrown", thrown); tag.putString("Trigger", cause);
        tag.putDouble("TriggerValue", triggerValue); tag.putBoolean("Falling", falling);
        tag.put("Stores", larder.save());
        return tag;
    }
    @Override public void load(CompoundTag tag) {
        phase = Phase.valueOf(tag.getString("Phase")); phaseTicks = tag.getInt("PhaseTicks"); flipFrom = tag.getFloat("FlipFrom");
        capsizes = tag.getInt("Capsizes"); thrown = tag.getInt("Thrown"); cause = tag.getString("Trigger");
        triggerValue = tag.getDouble("TriggerValue"); falling = tag.getBoolean("Falling");
        larder.load(hat, tag.getCompound("Stores"));
    }
    @Override public boolean shelters(PlacedHatEntity hat, YukkuriEntity rider) {
        // A rising hop is above the dry cloth even after it leaves standing occupancy at the floor.
        var local = hat.frame().toLocal(rider.position());
        return (phase == Phase.UPRIGHT || phase == Phase.ROCKING) && (hat.hasPassenger(rider)
                || rider.getVehicle() instanceof YukkuriEntity carrier && hat.hasPassenger(carrier)
                || hat.profile().inOpening(local.x, local.z)
                && local.y >= hat.profile().surface(local.x, local.z) - Occupancy.MARGIN / hat.unit());
    }
    @Override public String statusMessage(PlacedHatEntity hat) {
        if (phase == Phase.INVERTED) return "帽船（倒扣）：左键敲击可收回";
        return "帽船（空，储粮 " + larder.count() + "/" + HullLarder.Counts.CAPACITY + "）：左键敲击可收回";
    }
    @Override public String detail(PlacedHatEntity hat) {
        double load = hat.loadRatio(), capacity = HullBounds.capacity(scale(hat));
        return String.format(Locale.ROOT, "afloat load=%.5f capacity=%.5f ratio=%.3f chance=%.3f warning=%.3f waterline=%.3f surface=%.2f phase=%s trigger=%s value=%.3f falling=%s capsizes=%d inverted=%s righting=%.2f %s play=%s",
                load * capacity, capacity, load, HullTriggers.overloadChance(load), HullPresentation.loadWarning(load), HullBounds.WATERLINE * scale(hat), water(), phase, cause, triggerValue, falling, capsizes,
                phase == Phase.INVERTED, rightProgress, larder.detail(), playCounts);
    }
    private static double[] local(PlacedHatEntity hat, double x, double z) {
        double yaw = hat.turn(), c = Math.cos(yaw), s = Math.sin(yaw);
        return new double[]{x * c - z * s, x * s + z * c};
    }
}
