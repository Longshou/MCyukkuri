package io.github.longshou.mcyukkuri.motor;
import io.github.longshou.mcyukkuri.motor.geom.NestFooting;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.SceneHold;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.life.LargeNestBlock;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Grab;
import io.github.longshou.mcyukkuri.motor.action.Launch;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.motor.geom.ArcSolver;
import io.github.longshou.mcyukkuri.motor.geom.Ballistic;
import io.github.longshou.mcyukkuri.motor.geom.Effort;
import io.github.longshou.mcyukkuri.motor.geom.Gait;
import io.github.longshou.mcyukkuri.motor.geom.SeparationStep;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityMountEvent;

/** Writes and records a body's velocity, position, facing and riding; a straight step follows the caller's target and speed. */
public final class Motor {
    /** No nudge may move a body further than this in one call (blocks). */
    public static final double NUDGE_MAX = 0.25;
    /** Invariant I4: a dismount may not move the body further than this on either side of the vehicle relation (blocks). */
    public static final double DISMOUNT_MAX = 0.25;
    /** Covers the farewell line and the initial walking strides out of either contact stand. */
    private static final int CONTACT_RELEASE_TICKS = 60;

    /** True only while {@link #dismount} runs: a host's {@code getDismountLocationForPassenger} then returns the passenger's own position, so vanilla cannot move it to the vehicle. */
    public static final ThreadLocal<Boolean> DISMOUNTING = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private Motor() {}

    /** Preserve gravity and step-up. Only the horizontal travel of the gait is bounded. */
    public static Vec3 limitHorizontal(Vec3 motion) {
        double distance = motion.horizontalDistance();
        if (distance <= Gait.HUMAN_WALK) return motion;
        double scale = Gait.HUMAN_WALK / distance;
        return motion.multiply(scale, 1, scale);
    }

    public static void waitOnFoot(Mob body) {
        body.getMoveControl().setWantedPosition(body.getX(), body.getY(), body.getZ(), 0);
        body.setSpeed(0);
        if (body instanceof YukkuriEntity y) y.motor().waitingOnFootAt = y.tickCount;
        velocity(body, body.getDeltaMovement().multiply(0, 1, 0), "passage_wait");
    }

    /** Check the actual turn and inertia after steering, including a direct step with no path. */
    public static Vec3 groundTravel(YukkuriEntity body, Vec3 motion, boolean driving) {
        if (body.family().freeFalling() || body.motor().current() instanceof Launch) return motion;
        Vec3 limited = driving ? limitHorizontal(motion) : motion;
        limited = nestStep(body, limited);
        if (!body.level().isClientSide && limited.horizontalDistanceSqr() > 0
                && body.getNavigation() instanceof YukkuriGroundNavigation ground && !body.isInLiquid()
                && (ground.retreating() || body.isPanicking() || body.status().reactions().threat().stage() == ThreatReaction.Stage.RETREAT)
                && (body.onGround() || motion.y <= 0) && (body.hurtTicks() == 0 || body.onGround() && motion.y <= 0)) {
            var from = body.position();
            var to = from.add(limited.x, 0, limited.z);
            if (!SurfaceApproach.canSteerOver(body, to)) {
                // Keep any safe motion along the brink while MoveControl turns back onto its route.
                if (limited.z != 0 && SurfaceApproach.canSteerOver(body, from.add(0, 0, limited.z)))
                    limited = limited.multiply(0, 1, 1);
                else if (limited.x != 0 && SurfaceApproach.canSteerOver(body, from.add(limited.x, 0, 0)))
                    limited = limited.multiply(1, 1, 0);
                else limited = limited.multiply(0, 1, 0);
                int suppressed = GameplayLog.admit(body, "move", "unsafe_drop", 100);
                if (suppressed >= 0) GameplayLog.limitedEvent(body, "move", suppressed, "avoided unsafe landing toward={} step={}",
                        GameplayLog.at(to), GameplayLog.at(limited));
            }
        }
        // A body perched on a rim (part of its sole over the water) that is still turning toward its route walks forward along its
        // facing: the arc of a half turn can carry it round the outside corner of the bank and off it. While its step points more than
        // 60 degrees away from where it is going, a step that would put more of it over the water than it already is waits and the
        // body turns on the spot; once the facing is within that, the step goes as planned. The dry rule is the planner's own
        // (SurfaceApproach.dryStep), applied to the step actually taken. It covers a body with no action and one running a Walk (both are
        // steered by the move control); other actions place the body themselves.
        var control = body.getMoveControl();
        // (Vanilla's move control has already consumed its order by now - hasWanted() is false while the body is being driven - so the
        // driven step itself says it walks, and the order's coordinates are what it walks toward.)
        if (!body.level().isClientSide && driving && !body.crawlShoved() && limited.horizontalDistanceSqr() > 1.0E-10 && body.onGround()
                && !body.isInLiquid() && !body.isPassenger() && (body.motor().current() == null || body.motor().current() instanceof Walk) && BodyAbility.of(body).turnRate() > 0
                && SurfaceApproach.overWater(body)) {
            var from = body.position();
            var want = new Vec3(control.getWantedX() - from.x, 0, control.getWantedZ() - from.z);
            boolean turning = want.lengthSqr() > 1.0E-6
                    && limited.x * want.x + limited.z * want.z < .5 * Math.sqrt(limited.horizontalDistanceSqr() * want.lengthSqr());
            if (turning && !SurfaceApproach.dryStep(body, from, from.add(limited.x, 0, limited.z))) {
                limited = limited.multiply(0, 1, 0);
                int suppressed = GameplayLog.admit(body, "move", "rim_step", 100);
                if (suppressed >= 0) GameplayLog.limitedEvent(body, "move", suppressed, "rim step toward water waits for the turn at={}", GameplayLog.at(from));
            }
        }
        if (!body.level().isClientSide && driving && limited.horizontalDistanceSqr() > 1.0E-10 && body.onGround() && !body.isInLiquid()
                && !body.isPassenger() && (body.motor().current() == null || body.motor().current() instanceof Walk)) {
            var from = body.position();
            var to = from.add(limited.x, 0, limited.z);
            if (SurfaceApproach.stopsAtEdge(body, from, to)) {
                limited = limited.multiply(0, 1, 0);
                int suppressed = GameplayLog.admit(body, "move", "edge", 100);
                if (suppressed >= 0) GameplayLog.limitedEvent(body, "move", suppressed, "stops at an edge at={} toward={}",
                        GameplayLog.at(from), GameplayLog.at(to));
            }
        }
        var beforeDeparture = limited;
        if (!body.level().isClientSide) limited = body.motor().departureStep(limited);
        if (limited != motion) body.setDeltaMovement(limited);
        if (!body.level().isClientSide) {
            var step = body.motor().contact.groundStep(limited, limited != beforeDeparture, driving);
            if (step != limited) {
                // A separating footstep does not leave shove momentum for vanilla to integrate on the next tick.
                body.setDeltaMovement(new Vec3(0, limited.y, 0));
                return step;
            }
            return body.motor().contact.tip(limited);
        }
        return limited;
    }

    public static void separateAfterContact(YukkuriEntity first, YukkuriEntity second) {
        long until = first.level().getGameTime() + CONTACT_RELEASE_TICKS;
        first.motor().separatingFrom(second, until);
        second.motor().separatingFrom(first, until);
    }

    static Vec3 departureStep(YukkuriEntity body, YukkuriEntity partner, Vec3 motion) {
        var own = body.getBoundingBox();
        var other = partner.getBoundingBox();
        if (own.minY + Math.min(0, motion.y) >= other.maxY || own.maxY + Math.max(0, motion.y) <= other.minY)
            return motion;
        // The walking pose can extend past the collision box, as when each partner turns after a side press.
        double clearance = GreetingStance.visualDistance(body, partner);
        var wanted = new Vec(motion.x, motion.y, motion.z);
        var step = SeparationStep.away(body.getX() - partner.getX(), body.getZ() - partner.getZ(), clearance, wanted,
                candidate -> safeContactStep(body, new Vec3(candidate.x(), 0, candidate.z())));
        return step == wanted ? motion : new Vec3(step.x(), motion.y, step.z());
    }

    static boolean safeContactStep(YukkuriEntity body, Vec3 delta) {
        if (!nestStep(body, delta).equals(delta)) return false;
        var at = body.position().add(delta);
        return SurfaceApproach.canSteerOver(body, at) && (body.onGround() ? SurfaceApproach.stepsAside(body, at)
                : SurfaceApproach.dryStep(body, body.position(), at));
    }

    public static void brakeFledglingFall(YukkuriEntity body) {
        var v = body.getDeltaMovement();
        if (v.y < 0 && body.fallDistance > 0 && body.childhood().nestling() && !body.family().awaitingLanding()
                && body.childhood().wingPractice() > 0)
            velocity(body, new Vec3(v.x, body.childhood().fallingHeight((float)v.y), v.z), "fledge_flap");
    }

    static Vec3 nestStep(YukkuriEntity body, Vec3 delta) {
        if (body.level().isClientSide || !NestFooting.confines(body.childhood().nestling(), body.isPassenger(),
                body.family().awaitingLanding(), body.childhood().hopping(), body.predatorFlying())) return delta;
        var footing = body.childhood().footingUnderfoot(true);
        if (footing == null) return delta;
        double radius = SurfaceApproach.supportRadius(body);
        // A predator aerie's footing is normalised to its 2x2 origin (ChildhoodLife.footingUnderfoot): confine to the
        // whole footprint, not just the one cell under that origin, or a nestling could never cross to its other half.
        int span = body.level().getBlockState(footing).getBlock() instanceof LargeNestBlock ? 2 : 1;
        return new Vec3(NestFooting.step(body.getX(), delta.x, footing.getX(), span, radius), delta.y,
                NestFooting.step(body.getZ(), delta.z, footing.getZ(), span, radius));
    }

    /** Path-node steering uses the same three-dimensional pace as a direct flight command. */
    public static void fly(YukkuriEntity body, Vec3 input, Vec3 controlled) {
        double drag = Ballistic.AIR_DRAG;
        if (controlled == null) {
            controlled = body.getDeltaMovement();
            if (input.lengthSqr() > 1e-8) {
                var control = body.getMoveControl();
                var toward = new Vec3(control.getWantedX(), control.getWantedY(), control.getWantedZ()).subtract(body.position());
                double pace = BodyAbility.flightPace(body, control.getSpeedModifier());
                double thrust = pace * (1 - drag);
                var drive = toward.normalize().scale(thrust);
                double ordinary = Gait.ordinaryStroke(pace);
                if (toward.lengthSqr() >= ordinary * ordinary)
                    body.motor().propulsion(drive.x, drive.y, drive.z, thrust);
                controlled = controlled.add(drive);
            }
        }
        Vec3 wanted = controlled;
        double distance = controlled.length();
        double ceiling = BodyAbility.flightCeiling(body);
        if (distance > ceiling) controlled = controlled.scale(ceiling / distance);
        if (!body.level().isClientSide) controlled = body.predator().clearTerritoryFlightStep(controlled);
        velocity(body, controlled, "predator_flight");
        Vec3 moved = move(body, controlled, "predator_flight");
        body.motor().stride.resolved(body.tickCount, wanted.x, wanted.y, wanted.z, moved.x, moved.y, moved.z);
        velocity(body, body.getDeltaMovement().scale(drag), "predator_drag");
    }

    /** A supported body's own action follows its changing underside without moving across the host. */
    public static void supportHeight(SurfaceHost host, YukkuriEntity body, double height, String cause) {
        var place = host.riders().spot(body.getUUID());
        spot(host, body, new Vec3(place.local().x, height, place.local().z), place.yaw(), cause);
    }

    /** Vanilla's old passenger snapshot may still visit a child just grabbed from the carrier's host.
     *  Keep the live grip; explicit motor releases and either body's death still dismount normally. */
    public static void mounting(EntityMountEvent event) {
        if (event.getLevel().isClientSide || DISMOUNTING.get()) return;
        // Vanilla minecarts take any pushable mob that touches them: on a plant vehicle only Motor.mount may seat a mob.
        if (event.isMounting()) {
            if (event.getEntityMounting() instanceof net.minecraft.world.entity.Mob mob && SceneHold.plantVehicle(event.getEntityBeingMounted())) {
                event.setCanceled(true);
                GameplayLog.limited(mob, "plant", "guard", 100, "guard_refused_boarding vehicle={}", event.getEntityBeingMounted().getUUID());
            }
            return;
        }
        // A rider leaving a plant vehicle by anything but the motor (the cart killed, the claw discarded) is a recorded release.
        if (event.getEntityMounting() instanceof YukkuriEntity rider && SceneHold.plantVehicle(event.getEntityBeingMounted()))
            GameplayLog.event(rider, "plant", "release cause={}_gone", event.getEntityBeingMounted().getTags().contains("plant_cart") ? "cart" : "claw");
        if (event.getEntityMounting() instanceof YukkuriEntity child && child.isAlive()
                && event.getEntityBeingMounted() instanceof YukkuriEntity carrier && carrier.isAlive()
                && carrier.motor().current() instanceof Grab grab && grab.target() == child) {
            event.setCanceled(true);
            GameplayLog.limited(carrier, "body", "grip.dismount", 100, "kept active grip child={}", child.getUUID());
        }
    }

    /** A last shuffle onto an exact point (a take-off, the middle of a cell) without turning: how far is still left, 0 once there. */
    public static double shuffle(YukkuriEntity body, Vec3 to, String cause) {
        var delta = to.subtract(body.position()).multiply(1, 0, 1);
        double left = delta.length();
        // There, she stops dead: what was left of the shuffle would carry her on past the point.
        var v = left <= .05 ? Vec3.ZERO : delta.scale(Math.min(BodyAbility.of(body).walkSpeed(), left) / left);
        velocity(body, new Vec3(v.x, body.getDeltaMovement().y, v.z), cause);
        return left <= .05 ? 0 : left;
    }

    /** A short straight ground step; vanilla still resolves collision, step-up and gravity, as for StepIn. */
    public static boolean step(YukkuriEntity body, Vec3 to, double speed) {
        return step(body, to, speed, true);
    }

    /** The same step where a wall leaves no room for a curve: the body shuffles straight over while it turns, as slowly as it is turned away. */
    public static boolean sidle(YukkuriEntity body, Vec3 to, double speed) {
        double error = SurfaceApproach.yaw(body.position(), to) - body.getYRot(), share = Gait.facingShare(error, Double.POSITIVE_INFINITY);
        swing(body, SurfaceApproach.yaw(body.position(), to), false);
        return step(body, to, speed * share * share, false);
    }

    /** The same step can keep facing a contact partner when making room: the move control is then given no destination of its
     *  own, since it turns the body toward whatever it is told to walk to (a step back would swing the body away every tick). */
    public static boolean step(YukkuriEntity body, Vec3 to, double speed, boolean faceStep) {
        var delta=to.subtract(body.position()).multiply(1,0,1);double distance=delta.length();
        body.markDriven();
        var wanted=faceStep?to:body.position();
        body.getMoveControl().setWantedPosition(wanted.x,wanted.y,wanted.z,0);body.setSpeed(0);
        double pace=BodyAbility.of(body).walkSpeed()*BodyAbility.carrying(body)*speed*body.species().stride(speed);
        if(faceStep&&distance>Walk.STAND_ARRIVED)swing(body,SurfaceApproach.yaw(body.position(),to),false);
        var v=limitHorizontal(faceStep ? ahead(body, delta, pace) : distance > pace ? delta.scale(pace / distance) : delta);
        body.motor().propulsion(v.x, 0, v.z, Math.min(pace, Gait.HUMAN_WALK));
        velocity(body,new Vec3(v.x,body.getDeltaMovement().y,v.z),"straight_step");
        return SurfaceApproach.at(body,to);
    }

    /** The ground a body covers this tick on its way over {@code delta} at {@code pace}: along its own facing, never sideways ({@link Gait#facingShare}).
     *  The last few centimetres are a shuffle straight onto the point, however it faces; afloat or in the air it is carried straight there. */
    public static Vec3 ahead(YukkuriEntity body, Vec3 delta, double pace) {
        double left = delta.horizontalDistance(), length = Math.min(pace, left);
        if (left < 1E-6) return Vec3.ZERO;
        if (left <= Walk.STAND_ARRIVED || !body.onGround() || body.isInWaterOrBubble()) return delta.multiply(1, 0, 1).scale(length / left);
        double error = Mth.wrapDegrees(SurfaceApproach.yaw(Vec3.ZERO, delta) - body.getYRot());
        double rate = BodyAbility.of(body).turnRate();
        // Pivot in place when the target lies inside the turning circle so Motor.step does not orbit it.
        if (Gait.mustPivot(left, pace, rate, error, false)) return Vec3.ZERO;
        double share = Gait.facingShare(error, left);
        return Vec3.directionFromRotation(0, body.getYRot()).scale(length * share * share);
    }

    /** Keep the target's vertical motion from before damage applied vanilla knockback. */
    public static double shove(YukkuriEntity from, YukkuriEntity target, Vec3 heading, double beforeY, String cause) {
        Vec3 step = shoveStep(from, target, heading);
        velocity(target, step.add(0, beforeY, 0), cause);
        return step.horizontalDistance();
    }

    private static Vec3 shoveStep(YukkuriEntity from, YukkuriEntity target, Vec3 heading) {
        Vec3 flat = heading.multiply(1, 0, 1);
        flat = flat.lengthSqr() < 1e-6 ? target.position().subtract(from.position()).multiply(1, 0, 1) : flat;
        flat = flat.lengthSqr() < 1e-6 ? from.getLookAngle().multiply(1, 0, 1) : flat;
        return flat.normalize().scale(BodyAbility.shoveSpeed(from, target));
    }

    /** The same horizontal step with an upward launch. Vanilla gravity and collision then fly and land it. */
    static Vec3 toss(YukkuriEntity from, YukkuriEntity target, Vec3 heading, String cause) {
        Vec3 launch = shoveStep(from, target, heading).add(0, BodyAbility.tossLift(from, target), 0);
        takeoff(target, launch, cause);
        return launch;
    }

    /** Sets an entity's velocity and marks the impulse: body propulsion, host drift or a released item. */
    public static void velocity(Entity body, Vec3 v, String cause) {
        if (body == null || v == null) return;
        body.setDeltaMovement(v);
        body.hasImpulse = true;
    }

    /** Begin an airborne impulse before vanilla chooses this tick's friction; collision still determines actual contact. */
    public static void takeoff(YukkuriEntity body, Vec3 v, String cause) {
        Takeoff.apply(body::setOnGround, () -> velocity(body, v, cause));
    }

    /** The body's own hop straight up, as high as its ability reaches; a no-op unless it stands on the ground. */
    public static boolean hopInPlace(YukkuriEntity body, String cause) {
        BodyAbility ability = BodyAbility.of(body);
        if (!ability.canJump() || !body.onGround()) return false;
        takeoff(body, new Vec3(body.getDeltaMovement().x, ArcSolver.vyFor(ability.hopHeight()), body.getDeltaMovement().z), cause);
        return true;
    }

    /** A full hop from the ground that lands at {@code to}, over whatever bodies lie between; the blocks along the arc are checked.
     *  False, with nothing done, when this body cannot make it. */
    public static boolean hopOver(YukkuriEntity body, Vec3 to, String cause) {
        BodyAbility ability = BodyAbility.of(body);
        if (!ability.canJump() || BodyAbility.cannotSpring(body) || !body.onGround()) return false;
        Vec3 delta = to.subtract(body.position());
        double height = ability.hopHeight(), across = delta.horizontalDistance();
        if (delta.y > height || across < 1.0E-4 || across > ability.hopReach() + ArcSolver.REACH_SLACK) return false;
        double ticks = ArcSolver.flightTicks(height, delta.y), speed = Ballistic.speedFor(across, ticks);
        if (speed > ability.leapSpeed()) return false;
        var v = new Vec3(delta.x / across * speed, ArcSolver.vyFor(height), delta.z / across * speed);
        for (Vec p : Ballistic.samples(new Vec(v.x, v.y, v.z), ticks))
            if (!body.level().noCollision(body, body.getBoundingBox().move(p.x(), p.y(), p.z()).deflate(.05))) return false;
        takeoff(body, v, cause);
        return true;
    }

    /** The take-off write order, independent of Minecraft: clear ground contact before applying the airborne impulse. */
    public static final class Takeoff {
        private Takeoff() {}
        public static void apply(Consumer<Boolean> ground, Runnable impulse) {
            ground.accept(false);
            impulse.run();
        }
    }

    /** A collision-resolved move (MoverType.SELF); returns the movement that actually happened. */
    public static Vec3 move(Entity body, Vec3 delta, String cause) {
        if (body == null || delta == null) return Vec3.ZERO;
        Vec3 from = body.position();
        if (body instanceof YukkuriEntity animal) animal.moveByMotor(nestStep(animal, delta));
        else body.move(MoverType.SELF, delta);
        return body.position().subtract(from);
    }

    /** All own-facing writers share the tick's starting body yaw, so multiple requests cannot multiply the turn rate. */
    public static float turnYaw(YukkuriEntity body, float yaw) {
        return body.yBodyRotO + (float) Effort.turn(body.yBodyRotO, yaw, BodyAbility.of(body).turnRate());
    }

    /** The same turn made softly ({@link Effort#swing}): every turn the body makes by itself, walking or standing. */
    public static float swingYaw(YukkuriEntity body, float yaw) {
        return body.yBodyRotO + (float) Effort.swing(body.yBodyRotO, yaw, BodyAbility.of(body).turnRate(), body.motor().spin);
    }

    /** Turns the whole body within its ability, for an action that plans its own turn and ends it itself: no swing of it carries the body
     *  on past the mark. Host-derived rider facing is applied separately. */
    public static void face(YukkuriEntity body, float yaw) {
        if (body == null) return;
        applyFacing(body, turnYaw(body, yaw));
        body.motor().planned = true;
    }

    /** Turns the whole body softly toward {@code yaw}: a free body that looks somewhere (yields to a non-yielding Face, cancels a yielding one). */
    public static void swing(YukkuriEntity body, float yaw) {
        swing(body, yaw, true);
    }

    private static void swing(YukkuriEntity body, float yaw, boolean clearLook) {
        var motor = body.motor();
        // Do not overwrite an explicit planned turn (Motor.face) already applied this tick.
        if (motor.facedThisTick()) return;
        if (motor.current() instanceof Face && motor.owner() != null) {
            if (!motor.owner().yields()) return;
            motor.cancel(motor.owner(), "goal_turn");
        }
        if (clearLook) motor.goalTurnedAt = body.tickCount;
        applyFacing(body, swingYaw(body, yaw), clearLook);
    }

    /** The ground control steps this body somewhere this tick: until it is there its feet lead the body, not its look. */
    public static void stepped(YukkuriEntity body) {
        body.motor().steppedAt = body.tickCount;
        body.motor().waitingOnFootAt = -1;
    }

    /** Aim a human's held tool from its eyes at the point of contact. */
    public static void face(LivingEntity actor, Vec3 contact) {
        actor.lookAt(EntityAnchorArgument.Anchor.EYES, contact);
    }

    /** Sets the initial pose for a system placement, including before a destination is tested at that pose. */
    public static void placementFacing(YukkuriEntity body, float yaw) {
        applyFacing(body, yaw);
        body.setYHeadRot(yaw);
        body.yRotO = body.getYRot();
        body.yBodyRotO = body.yBodyRot;
        body.yHeadRotO = body.getYHeadRot();
    }

    private static void applyFacing(YukkuriEntity body, float yaw) {
        applyFacing(body, yaw, true);
    }

    private static void applyFacing(YukkuriEntity body, float yaw, boolean clearLook) {
        body.motor().facedAt = body.tickCount;
        if (clearLook && body.getLookControl() instanceof io.github.longshou.mcyukkuri.entity.YukkuriLookControl look) look.clearStaleLook();
        if (Attach.of(body) instanceof AttachState.OnHost on) {
            spot(on.host(), body, on.local(), Mth.wrapDegrees(yaw - on.host().entity().getYRot()), "face");
        } else {
            body.setYRot(yaw);
            body.setYBodyRot(yaw);
            body.setYHeadRot(Mth.rotateIfNecessary(body.getYHeadRot(), body.bodyYaw(), (float) body.getMaxHeadYRot()));
        }
    }

    /**
     * The one place that settles where a body faces, once a tick: where its own step goes, else as its action turned it, else where it looks.
     * Being pushed turns nobody. Only the body yaw is rate-limited, the head and facing stay with their owners.
     */
    public static void bodyTurn(YukkuriEntity body) {
        if (!body.isPassenger()) {
            double dx = body.getX() - body.xo, dz = body.getZ() - body.zo;
            if (body.motor().steppedAt == body.tickCount || !body.onGround() && dx * dx + dz * dz > MoveControl.MIN_SPEED_SQR) {
                body.setYBodyRot(turnYaw(body, body.getYRot()));
                body.setYHeadRot(Mth.rotateIfNecessary(body.getYHeadRot(), body.bodyYaw(), (float) body.getMaxHeadYRot()));
            } else if (body.motor().facedAt != body.tickCount && !body.motor().steppedRecently() && !(body.motor().current() instanceof Face)
                    && (!(body.getLookControl() instanceof io.github.longshou.mcyukkuri.entity.YukkuriLookControl look) || look.hasActiveLook())) {
                body.setYBodyRot(swingYaw(body, body.getYHeadRot()));
            }
        }
        settleSpin(body);
    }

    /** The swing this tick's turn leaves in the body. */
    private static void settleSpin(YukkuriEntity body) {
        var motor = body.motor();
        motor.spin = motor.planned ? 0 : Mth.wrapDegrees(body.bodyYaw() - body.yBodyRotO);
        motor.planned = false;
    }

    /** Hold a flying body's yaw on {@code yaw} during this tick's step (backing off, hovering or circling while watching). */
    public static void flyFacing(YukkuriEntity body, float yaw) {
        if (body != null && body.getMoveControl() instanceof FlightMoveControl flight) flight.holdFacing(yaw);
    }

    /** Turns a flying body to its watched target when {@link #flyFacing} is active, else to where it flies; false for one its flight control does
     *  not steer. */
    public static boolean flightBodyTurn(YukkuriEntity body) {
        if (body.isPassenger() || !(body.getMoveControl() instanceof FlightMoveControl flight)) return false;
        float heading = flight.holdingFacing() ? flight.heldFacing() : body.getYRot();
        body.setYBodyRot(body.yBodyRotO + (float) Effort.turn(body.yBodyRotO, heading, FlightMoveControl.TURN_RATE));
        body.setYHeadRot(Mth.rotateIfNecessary(body.getYHeadRot(), body.bodyYaw(), (float) body.getMaxHeadYRot()));
        settleSpin(body);
        return true;
    }

    /** Apply the host-derived facing on both sides; it is never a second rider authority. */
    public static void riderFacing(Entity body, float yaw) {
        body.setYRot(yaw);
        if (body instanceof LivingEntity living) {
            living.setYBodyRot(yaw);
            living.setYHeadRot(yaw);
        }
    }

    /** The contact slack of a spot check (blocks): a box is deflated by it, and a turn at a contact may sink by it. */
    private static final double HAIR = .001;

    /** A host-local displacement must clear the world's blocks as well as the host's other riders. */
    public static boolean clearSpot(SurfaceHost host, YukkuriEntity body, Vec3 local) {
        var delta = host.frame().toWorld(local).subtract(body.position());
        return !body.level().getBlockCollisions(body, body.getBoundingBox().expandTowards(delta).deflate(HAIR)).iterator().hasNext();
    }

    /** Whether {@code body}'s bounding box placed at world point {@code at} clears world block collisions (within {@link #HAIR}). */
    public static boolean clearAt(YukkuriEntity body, Vec3 at) {
        return !body.level().getBlockCollisions(body, body.getBoundingBox().move(at.subtract(body.position())).deflate(HAIR)).iterator().hasNext();
    }

    /** Whether stepping a host rider to {@code local} stays swept-clear of blocks, or — only when already inside a block — moves
     *  toward freedom without penetrating deeper (within {@link #HAIR}). */
    public static boolean clearStep(SurfaceHost host, YukkuriEntity body, Vec3 local) {
        if (clearSpot(host, body, local)) return true;
        var box = body.getBoundingBox();
        double before = penetration(body, box);
        if (before <= HAIR) return false;
        var delta = host.frame().toWorld(local).subtract(body.position());
        return penetration(body, box.move(delta)) <= before + HAIR;
    }

    /** A turn in place on a host: the same clearance as {@link #clearSpot}, except that a body already touching a block (a brim
     *  stop of a hull pressed against the bank) may turn when the turn itself moves it less than a hair, so a turn is never refused
     *  for the contact it already has. */
    public static boolean clearTurnSpot(SurfaceHost host, YukkuriEntity body, Vec3 local) {
        if (clearSpot(host, body, local)) return true;
        var delta = host.frame().toWorld(local).subtract(body.position());
        if (delta.length() > .05 || !body.level().getBlockCollisions(body, body.getBoundingBox().inflate(HAIR)).iterator().hasNext()) return false;
        // only a turn that goes no deeper into any block than the body already stands, within the hair a rider's spot drifts by on a
        // hull pressed to the bank (an exact comparison refused a turn whose move and overlap matched to the millimetre there, so the
        // laden captain could neither hop off nor set a young down)
        var box = body.getBoundingBox();
        return penetration(body, box.move(delta)) <= penetration(body, box) + HAIR;
    }

    /** What {@link #clearTurnSpot} read when it refused a turn: the move, whether the body touched a block, its overlap before and after. */
    public static String turnSpotReading(SurfaceHost host, YukkuriEntity body, Vec3 local) {
        var delta = host.frame().toWorld(local).subtract(body.position());
        var box = body.getBoundingBox();
        return String.format(Locale.ROOT, "delta=(%.4f,%.4f,%.4f) touching=%s pen=%.5f->%.5f", delta.x, delta.y, delta.z,
                body.level().getBlockCollisions(body, box.inflate(HAIR)).iterator().hasNext(), penetration(body, box), penetration(body, box.move(delta)));
    }

    /** The deepest overlap (blocks) of {@code box} with a block collision shape, along the axis of least overlap. */
    private static double penetration(YukkuriEntity body, AABB box) {
        double worst = 0;
        for (var shape : body.level().getBlockCollisions(body, box)) for (var b : shape.toAabbs()) {
            double x = Math.min(box.maxX, b.maxX) - Math.max(box.minX, b.minX), y = Math.min(box.maxY, b.maxY) - Math.max(box.minY, b.minY),
                    z = Math.min(box.maxZ, b.maxZ) - Math.max(box.minZ, b.minZ);
            if (x > 0 && y > 0 && z > 0) worst = Math.max(worst, Math.min(x, Math.min(y, z)));
        }
        return worst;
    }

    public static void spot(SurfaceHost host, YukkuriEntity body, Vec3 local, float yaw, String cause) {
        host.riders().put(body.getUUID(), local, yaw);
        host.entity().positionRider(body);
    }

    /** A moving host's facing and synchronized tilt; riders follow its shared frame. */
    public static void hostPose(SurfaceHost host, float yaw, float roll, float pitch) {
        host.entity().setYRot(yaw);
        host.pose(roll, pitch);
    }

    /** Places a body the system itself moves: a delivery, a ceremony, a released captive, a new body. Never a way to finish a movement that failed. */
    public static void relocate(YukkuriEntity body, Vec3 at, float yaw, String cause) {
        if (body == null || at == null) return;
        Vec3 from = body.position();
        body.setPos(at.x, at.y, at.z);
        placementFacing(body, yaw);
        body.setDeltaMovement(Vec3.ZERO);
        body.hasImpulse = true;
        // The same previous-position snapshot vanilla's moveTo takes, so the renderer does not glide the body across the gap.
        body.setOldPosAndRot();
        GameplayLog.event(body, "body", "relocate cause={} from={} to={}", cause, GameplayLog.at(from),
                GameplayLog.at(body.position()));
    }

    /** Rides the host; records {@code [body] mount} only after vanilla accepted it, then settles the moved body. */
    public static boolean mount(YukkuriEntity body, Entity host, String cause) {
        if (body == null || host == null || host == body) return false;
        if (host instanceof SurfaceHost surface && !surface.mountable(body)) return false;
        // Moving from one vehicle to another (a grab off the placed hat) leaves the old one where the body stands.
        Entity oldRoot = body.getRootVehicle();
        Vec3 stood = body.position();
        boolean previous = DISMOUNTING.get();
        DISMOUNTING.set(true);
        boolean mounted;
        try { mounted = body.startRiding(host, true); } finally { DISMOUNTING.set(previous); }
        if (!mounted) return false;
        // Vanilla vehicles (a minecart) put a leaving rider beside themselves; the body left where it stood, and the new seat takes it from there.
        if (oldRoot != body && body.position().distanceToSqr(stood) > 1e-6) body.setPos(stood.x, stood.y, stood.z);
        GameplayLog.event(body, "body", "mount host={} cause={}", host.getUUID(), cause);
        // The mount is the transition: the moved body's own attach slot and nudge-out run here, once (settle never mounts).
        Attach.settle(body, cause);
        Entity root = body.getRootVehicle();
        if (root != oldRoot && root instanceof SurfaceHost surface) surface.loadChanged(body, "boarded");
        return true;
    }

    /** Leaves the vehicle where the body actually stands: the position stays {@code at} (or where it is when null), the velocity becomes {@code v}. Never re-seats, never rolls back. */
    public static void dismount(YukkuriEntity body, Vec3 at, Vec3 v, String cause) {
        if (body == null) return;
        Vec3 before = body.position();
        boolean previous = DISMOUNTING.get();
        DISMOUNTING.set(true);
        try { body.stopRiding(); } finally { DISMOUNTING.set(previous); }
        if (at != null) body.setPos(at.x, at.y, at.z);
        body.setDeltaMovement(v == null ? Vec3.ZERO : v);
        body.hasImpulse = true;
        GameplayLog.event(body, "body", "dismount at={} v={} cause={} passengers={}",
                GameplayLog.at(body.position()), GameplayLog.at(body.getDeltaMovement()), cause,
                body.getPassengers().stream().map(Entity::getUUID).toList());
        double moved = body.position().distanceTo(before);
        if (moved > DISMOUNT_MAX) {
            invariant(body, "I4", String.format(Locale.ROOT,
                    "dismount moved %.3f blocks (max %.2f) cause=%s", moved, DISMOUNT_MAX, cause));
        }
        // The dismount is the transition: the moved body's own attach slot and nudge-out run here, once (settle never dismounts).
        Attach.settle(body, cause);
    }

    /** Pushes a body out of a collision by at most {@link #NUDGE_MAX}; anything longer is refused and logged. */
    public static boolean nudge(YukkuriEntity body, Vec3 delta, String cause) {
        if (body == null || delta == null) return false;
        if (delta.lengthSqr() > NUDGE_MAX * NUDGE_MAX) {
            warn(body, "nudge refused length={} max={} cause={}",
                    String.format(Locale.ROOT, "%.3f", delta.length()), NUDGE_MAX, cause);
            return false;
        }
        body.setPos(body.getX() + delta.x, body.getY() + delta.y, body.getZ() + delta.z);
        return true;
    }

    /** Records a violated invariant as a WARN; the state is never "corrected" here. */
    public static void invariant(YukkuriEntity body, String id, String detail) {
        warn(body, "invariant id={} detail={}", id, detail);
    }

    /** A {@code [body]} WARN with the usual party (variant, id, uuid, tick, dimension, position). */
    public static void warn(YukkuriEntity body, String message, Object... values) {
        if (body == null || body.level().isClientSide) return;
        Object[] args = new Object[6 + values.length];
        args[0] = body.getVariant().assetId();
        args[1] = body.getId();
        args[2] = body.getUUID();
        args[3] = body.level().getGameTime();
        args[4] = body.level().dimension().location();
        args[5] = body.blockPosition().toShortString();
        System.arraycopy(values, 0, args, 6, values.length);
        MCYukkuri.LOGGER.warn("[body] {} #{} uuid={} t={} dim={} pos={} " + message, args);
    }
}
