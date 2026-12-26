package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MotionPose;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.motor.geom.BodyShape;
import io.github.longshou.mcyukkuri.motor.geom.SideProfile;
import java.util.Locale;
import net.minecraft.world.phys.Vec3;

/**
 * One body's part in a shove two bodies give each other, both on one clock: it sinks back, darts to where the two faces meet halfway,
 * strains there while the pair slides the way the stronger presses, and stands again. The clip's own beats (launch, impact, give,
 * settled) are the clock; the distance is where the two fronts really meet in this clip, hair and hats and all ({@link
 * SideProfile#press}). What the shove does to the one that gives is its {@link Stagger}.
 */
public final class Clash implements Action {
    public static final String ID = "clash";
    public static final ClipMarkers.Clip CLIP = ClipMarkers.of(YukkuriAction.SUMO_SHOVE.id());
    public static final int IMPACT = CLIP.ticks("impact"), GIVE = CLIP.ticks("give");
    private static final int LAUNCH = CLIP.ticks("launch"), SETTLED = CLIP.ticks("settled");

    private final YukkuriEntity peer;
    private final long started;
    private final Vec3 middle, slide;
    /** How far from the middle this body presses. */
    private double reach;

    /** @param middle halfway between the two; @param slide how far (blocks) the pair is pressed along until one gives */
    public Clash(YukkuriEntity peer, long started, Vec3 middle, Vec3 slide) {
        this.peer = peer;
        this.started = started;
        this.middle = middle;
        this.slide = slide;
    }

    private static double scale(YukkuriEntity body) { return body.growthScale() * body.getScale() / 16; }

    private static SideProfile.Body side(YukkuriEntity body) { return new SideProfile.Body(body.assetId(), scale(body), 0); }

    /** The distance of two bodies pressed face to face. */
    public static double touch(YukkuriEntity a, YukkuriEntity b) { return SideProfile.press(side(a), side(b), b.getY() - a.getY()); }

    @Override public String id() { return ID; }

    @Override public Feasibility check(YukkuriEntity body) {
        return body.onGround() && !body.isPassenger() && !body.isInWaterOrBubble() ? Feasibility.pass()
                : Feasibility.of(Reason.NO_SUPPORT, 0, "clash_requires_ground");
    }

    @Override public void start(YukkuriEntity body) {
        SurfaceApproach.halt(body);
        double own = BodyShape.of(body.assetId()).front() * scale(body), other = BodyShape.of(peer.assetId()).front() * scale(peer);
        reach = touch(body, peer) * own / (own + other);
    }

    @Override public Progress tick(YukkuriEntity body) {
        if (!peer.isAlive()) return Outcome.of(Reason.TARGET_GONE, 0, "peer_gone");
        int t = (int) (body.level().getGameTime() - started);
        if (t >= SETTLED) return new Outcome.Done("settled");
        SurfaceApproach.haltInput(body);
        Motor.face(body, SurfaceApproach.yaw(body.position(), peer.position()));
        if (t >= LAUNCH && t < GIVE) {
            Vec3 back = body.position().subtract(peer.position()).multiply(1, 0, 1).normalize();
            Vec3 to = middle.add(back.scale(reach)).add(slide.scale(Math.clamp((t - IMPACT) / (double) (GIVE - IMPACT), 0, 1)));
            Vec3 step = to.subtract(body.position()).multiply(1, 0, 1).scale(1.0 / Math.max(1, IMPACT - t));
            if (SurfaceApproach.canSteerOver(body, body.position().add(step)) && SurfaceApproach.dryStep(body, body.position(), body.position().add(step)))
                Motor.velocity(body, step.add(0, body.getDeltaMovement().y, 0), ID);
        }
        return new Running(SETTLED - t, TravelMode.PASS);
    }

    @Override public MotionPose pose() { return new MotionPose(YukkuriAction.SUMO_SHOVE.id(), started, false); }

    @Override public String startDetail() { return String.format(Locale.ROOT, "peer=%s slide=%.2f", peer.getUUID(), slide.horizontalDistance()); }
}
