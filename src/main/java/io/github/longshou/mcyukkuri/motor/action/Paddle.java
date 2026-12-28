package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Braid;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Held;
import io.github.longshou.mcyukkuri.motor.HeldMove;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.MotionPose;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.motor.geom.Effort;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.motor.surface.Floor;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Locale;
import java.util.function.DoublePredicate;
import java.util.function.Supplier;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Drive the ridden host continuously with a stick or bare braid, facing its bow and paying energy each tick. A stick in her mouth
 *  or lying in the hull is first taken into her free braid ({@link Stow}); while the braid holds a young she rows with it in her mouth. */
public final class Paddle implements Action {
    public static final String ID = "paddle";
    /** The stroke clips: with a stick, and with the bare braid dipping into the water itself. */
    public static final String CLIP = YukkuriAction.BOAT_PADDLE.id(), BRAID_CLIP = YukkuriAction.BOAT_PADDLE_BRAID.id();
    /** Energy per tick, preserving the original one point per 80 ticks; a bare braid costs twice as much. */
    private static final float COST = 1f / 80, BRAID_COST = 1f / 40;
    /** A bare braid drives the hull at this share of a stick's pace (项目设计). */
    public static final double BRAID_PACE = .35;
    /** The widest angle (degrees) between the rower and her hull's bow at which a stroke reaches the water: the stick goes over the
     *  beam, as lore/recipe.json paddle_shared.captain_yaw gates the paddle clips against every hull form. 项目设计 */
    public static final double FACING = ClipMarkers.of(CLIP).parameters().get("captain_yaw");
    /** A facing correction she finishes within the stroke's lead-in (its loop start to power_start) stays in the stroke clip;
     *  only a longer turn shows her drifting, for the whole turn (the drift's held grip is the stroke's loop start). */
    private static final int TURN_IN_STROKE = ClipMarkers.of(CLIP).ticks("power_start", 0);

    private final Supplier<Vec3> target;
    private DoublePredicate arrived;
    /** The arrival radius of a paddle to a point, else 0. */
    private final double radius;
    private SurfaceHost host;
    private double pace, turnRate, from, distance, bestDistance, facing, advanced;
    private Vec3 startPos, previous;
    private int t, turnTicks, skipped, staleStrokes;
    private long startTick;
    private boolean turning, drifting, stick, begun;
    private final StowStep take = new StowStep();

    public Paddle(Vec3 target, double arrive) {
        this.target = () -> target;
        this.radius = arrive;
    }

    /** A moving destination, or null when its target is gone; reached at the caller's actual contact condition. */
    public Paddle(Supplier<Vec3> target, DoublePredicate arrived) {
        this.target = target;
        this.arrived = arrived;
        this.radius = 0;
    }

    @Override public String id() { return ID; }

    @Override public Feasibility check(YukkuriEntity body) {
        if (target.get() == null) return Feasibility.of(Reason.TARGET_GONE, 0, "target_gone");
        if (!(Attach.of(body) instanceof AttachState.OnHost on)) return Feasibility.of(Reason.NO_SUPPORT, 0, "not_on_host");
        host = on.host();
        stick = hasStick(body, host);
        return toolCheck(body, host);
    }

    /** She rows with a real stick: in her mouth or kept by the hull she rides; her own lying in the hull only once her free braid can
     *  take it up. */
    private static boolean hasStick(YukkuriEntity body, SurfaceHost host) {
        if (body.life().mouth().is(Items.STICK)) return true;
        if (!host.holds(Items.STICK)) return false;
        return !body.hatKit().is(Items.STICK) || body.life().custody().kitPlace() != Held.Place.HAT || !Braid.gripping(body);
    }

    /** Whether {@code body} has a usable rowing tool (or free braid) and enough energy to start a stroke on {@code host}. */
    public static Feasibility canRow(YukkuriEntity body, SurfaceHost host) { return toolCheck(body, host); }
    static Feasibility toolCheck(YukkuriEntity body, SurfaceHost host) {
        // Without a stick her braid rows; one that never grew it or lost it rocks the hull along with her body alone.
        if (!hasStick(body, host) && ParentCarry.braidBusy(body))
            return Feasibility.of(Reason.NO_TOOL, 0, "no_free_braid");
        float cost = cost(body, host);
        return body.life().energy() < cost ? Feasibility.of(Reason.EXHAUSTED, 0, "energy=" + body.life().energy()) : Feasibility.pass();
    }
    public static float cost(YukkuriEntity body, SurfaceHost host) {
        return hasStick(body, host) ? COST : BRAID_COST;
    }
    /** Horizontal blocks travelled per tick of active rowing with this body's current tool on {@code host}. */
    public static double pace(YukkuriEntity body, SurfaceHost host) {
        return BodyAbility.of(body).swimSpeed() * (hasStick(body, host) ? 1 : BRAID_PACE);
    }

    @Override public MotionPose pose() {
        if (!begun) return MotionPose.NONE;
        return new MotionPose(drifting ? YukkuriAction.BOAT_DRIFT.id() : stick ? CLIP : BRAID_CLIP, startTick, true);
    }

    @Override public HeldMove heldMove() { return take.move(); }

    /** The stroke clip for her tool: the stick's when she has one, else the bare braid's. */
    public static String strokeClip(YukkuriEntity body, SurfaceHost host) {
        return hasStick(body, host) ? CLIP : BRAID_CLIP;
    }

    /** Hull travel per clip second, relative to a stick stroke: the bare braid's clip keeps the stick's beat at its slower pace. */
    public static double clipPace(String clip) { return clip.equals(BRAID_CLIP) ? BRAID_PACE : 1; }

    /** The turn left (degrees past FACING, at her turn rate) outlasts the stroke's lead-in, so she drifts while she turns. */
    private boolean longTurn(double off) {
        return turnRate == 0 || Math.ceil((Math.abs(off) - FACING) / turnRate) > TURN_IN_STROKE;
    }

    @Override public void start(YukkuriEntity body) {
        begin(body);
        // A stick in her mouth or lying in the hull goes into her free braid first; the stroke starts after it.
        if (stick && take.start(body, Stow.regrip(body, "paddle"))) begun = false;
    }

    private void begin(YukkuriEntity body) {
        begun = true;
        startTick = body.level().getGameTime();
        startPos = previous = host.entity().position();
        from = distance = bestDistance = target.get().subtract(previous).horizontalDistance();
        staleStrokes = 0;
        var ability = BodyAbility.of(body);
        pace = ability.swimSpeed() * (stick ? 1 : BRAID_PACE);
        turnRate = ability.turnRate();
        facing = bowOff(body);
        turning = Math.abs(facing) > FACING;
        drifting = turning && longTurn(facing);
    }

    @Override public Progress tick(YukkuriEntity body) {
        if (!(Attach.of(body) instanceof AttachState.OnHost on) || on.host() != host) return Outcome.of(Reason.NO_SUPPORT, 0, "left_host");
        if (!begun) {
            var taken = take.tick(body);
            if (taken instanceof Running running) return new Running(running.metric(), TravelMode.CONSUMED);
            if (taken instanceof Outcome outcome && outcome.reason() != null) return outcome;
            begin(body);
        }
        Vec3 at = target.get(), here = host.entity().position();
        if (at == null) return Outcome.of(Reason.TARGET_GONE, 0, "target_gone");
        Vec3 to = at.subtract(here).multiply(1, 0, 1);
        distance = to.length();
        if (radius > 0) {
            double moved = here.subtract(startPos).horizontalDistance();
            boolean crossed = Effort.crossed(startPos.x, startPos.z, here.x, here.z, at.x, at.z);
            if (Effort.waypointArrived(from, radius, distance, moved, crossed, t, staleStrokes))
                return new Outcome.Done("arrived ticks=" + t);
        } else {
            if (arrived.test(distance)) return new Outcome.Done("arrived ticks=" + t);
            if (distance < .05) return Outcome.of(Reason.NO_CONTACT, 0, "destination_reached_without_contact");
        }
        advanced += Effort.approach(previous.x, previous.z, here.x, here.z, at.x, at.z);
        previous = here;
        // She keeps facing the bow at her turn rate, so the stroke reaches the water over the beam; turned away, no stroke lands.
        double off = bowOff(body);
        if (Math.abs(off) > FACING) {
            if (!turning) drifting = longTurn(off);
            turning = true;
            skipped++;
            GameplayLog.limited(body, "action", "paddle.turning", 200, "paddle turning bow_off={} turn_rate={} stroke_tick={} pose={}", off, turnRate, t,
                    drifting ? "drift" : "stroke");
            if (turnRate == 0 || ++turnTicks >= Math.min(progressWindow() - 1, Math.ceil(180 / turnRate))) {
                return Outcome.of(Reason.NO_PROGRESS, 0, "facing_stalled bow_off=" + off);
            }
        }
        if (Math.abs(off) > Face.FACE_ARRIVED) Floor.turn(host, body, (float) Math.copySign(Math.min(Math.abs(off), turnRate), off));
        if (Math.abs(off) > FACING) return new Running(-advanced + Math.abs(off) / FACING, TravelMode.CONSUMED);
        if (turning) {
            turning = false;
            startTick = body.level().getGameTime() - t;
            GameplayLog.limited(body, "action", "paddle.facing_ready", 200,
                    "paddle facing ready bow_off={} turn_ticks={} stroke_tick={} pose={}", () -> new Object[]{bowOff(body), turnTicks, t, drifting ? "drift" : "stroke"});
            turnTicks = 0;
            drifting = false;
        }
        float cost = stick ? COST : BRAID_COST;
        if (body.life().energy() < cost) return Outcome.of(Reason.EXHAUSTED, 0, "energy=" + body.life().energy());
        pace = BodyAbility.of(body).swimSpeed() * (stick ? 1 : BRAID_PACE);
        double turn = distance < 1e-4 ? 0 : Effort.turn(host.entity().getYRot(), Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG - 90, turnRate);
        Vec3 drive = distance < 1e-4 ? Vec3.ZERO : to.scale(Math.min(pace, distance) / distance);
        if (!host.thrust(body, drive, (float) turn)) return Outcome.of(Reason.NO_SUPPORT, 0, "not_afloat");
        body.life().spendEnergy(cost);
        t++;
        if (distance < bestDistance - .01) {
            bestDistance = distance;
            staleStrokes = 0;
        } else {
            staleStrokes++;
        }
        return new Running(-advanced, TravelMode.CONSUMED);
    }

    /** Degrees from the rower's facing to her hull's bow (its yaw: the hull travels toward its -Z). */
    private double bowOff(YukkuriEntity body) { return Mth.wrapDegrees(host.entity().getYRot() - body.getYRot()); }

    @Override public String startDetail() {
        var at = target.get();
        return String.format(Locale.ROOT, "to=(%.1f,%.1f) pace=%.3f turn=%.1f bow_off=%.0f tool=%s", at.x, at.z, pace, turnRate, facing, stick ? "stick" : "braid");
    }

    @Override public String endDetail(Outcome outcome) {
        return String.format(Locale.ROOT, "distance_before=%.3f distance_after=%.3f advanced=%.3f paid=%.3f skipped_ticks=%d", from, distance, advanced, t * (stick ? COST : BRAID_COST), skipped);
    }
}
