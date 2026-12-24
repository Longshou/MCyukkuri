package io.github.longshou.mcyukkuri.motor;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.body.HairParts;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.motor.geom.BodyShape;
import io.github.longshou.mcyukkuri.motor.geom.BraidGrip;
import io.github.longshou.mcyukkuri.motor.surface.Floor;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.motor.geom.CarryGeometry;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** The one place that answers "can this body reach that": the mouth and the braid tip a Grab holds with, the brim, and the grip test every water action uses ({@link #canGrip}). */
public final class ContactGeometry {
    /** The mouth's reach beyond the two body envelopes (blocks). */
    public static final double GRAB_MARGIN = .35;
    /** The height window of the grab rule, in blocks of difference between the two bodies. */
    public static final double GRAB_HEIGHT = 1.2;
    /** How far (blocks) a hold may have slipped between the swim that closed on a rim or edge ({@link #canGrip}, the first tick the
     *  mouth holds it) and the climb that starts from there: the body still turns and drifts a hair in the water, so a climb
     *  reads the grip with this much give (observed slips 0 to 0.1) and the pull itself starts from where the body is. */
    public static final double GRIP_SETTLE = .1;

    /** The two ways one body holds another: in the mouth, or at a Marisa's braid tip. */
    public enum Reach { MOUTH, BRAID }

    /** The mouth tip in world coordinates: the point the mouth pose hangs a held body from. */
    public static Vec3 mouth(YukkuriEntity body) {
        return MouthPlacement.position(body);
    }

    /** The grab gap: the horizontal distance left between the two bodies' envelopes, so 0 means they touch; the full rule is {@link #inMouthReach}. */
    public static double mouthGap(YukkuriEntity body, Entity target) {
        if (body == null || target == null) return Double.POSITIVE_INFINITY;
        double dx = target.getX() - body.getX(), dz = target.getZ() - body.getZ();
        return Math.max(0, Math.hypot(dx, dz) - (body.getBbWidth() + target.getBbWidth()) / 2);
    }

    /** Whether the mouth can reach the target now. */
    public static boolean inMouthReach(YukkuriEntity body, Entity target) {
        return body != null && target != null && inMouthReach(body, body.position(), target);
    }

    /** The same mouth contact and eye ray from a proposed approach stand. */
    public static boolean inMouthReach(YukkuriEntity body, Vec3 at, Entity target) {
        double gap = Math.hypot(target.getX() - at.x, target.getZ() - at.z) - (body.getBbWidth() + target.getBbWidth()) / 2;
        return gap <= GRAB_MARGIN && Math.abs(target.getY() - at.y) < GRAB_HEIGHT
                && sight(body, at.add(0, body.getEyeHeight(), 0), target.getEyePosition());
    }

    /** The brim sample of {@code host} nearest the mouth tip, already tilted into world coordinates. */
    public static Optional<Vec3> nearestRim(YukkuriEntity body, SurfaceHost host) {
        if (body == null || host == null) return Optional.empty();
        return nearestRim(mouth(body), host);
    }

    private static Optional<Vec3> nearestRim(Vec3 mouth, SurfaceHost host) {
        Vec3 nearest = null;
        double best = Double.MAX_VALUE;
        for (Vec3 point : host.rim()) {
            double distance = point.distanceToSqr(mouth);
            if (distance < best) { best = distance; nearest = point; }
        }
        return Optional.ofNullable(nearest);
    }

    /** A Marisa's braid in model units (braid_rescue.json): its root, where its tip rests, and its root in the low lean. */
    private static final Vec3[] BRAID = new Vec3[3];
    static {
        try (var in = new InputStreamReader(ContactGeometry.class.getResourceAsStream("/assets/mcyukkuri/yukkuri_presentation/braid_rescue.json"),
                StandardCharsets.UTF_8)) {
            var data = JsonParser.parseReader(in).getAsJsonObject();
            String[] keys = {"braid_root", "braid_tip", "reach_lean_root"};
            for (int i = 0; i < 3; i++) {
                var p = data.getAsJsonArray(keys[i]);
                BRAID[i] = new Vec3(p.get(0).getAsDouble(), p.get(1).getAsDouble(), p.get(2).getAsDouble());
            }
        } catch (Exception broken) { throw new IllegalStateException("braid_rescue.json unreadable", broken); }
    }

    /** The one question about a lock to reach with, asked of every body alike: whether one hangs on that side of its own model, and it has
     *  not been cut or torn away. What a lock does right now is {@link Braid}'s answer. */
    public static boolean hasLock(YukkuriView body, boolean right) {
        var shape = BodyShape.of(body.assetId());
        return (right ? shape.rightLock() : shape.leftLock()) && (body.visibleHairLoss() & HairParts.lossMask("lock", right ? 1 : -1, true)) == 0;
    }

    /** A Marisa's right lock is her braid, the one that grips; one born without it or shorn of it holds with her mouth. */
    public static boolean braided(YukkuriView body) { return body != null && body.getVariant() == YukkuriVariant.MARISA && hasLock(body, true); }

    /** Where the braid tip rests, in world coordinates. */
    public static Vec3 braidTip(YukkuriEntity body) { return braid(body, BRAID[1]); }

    /** The braid tip at rest in model units (x the braid side, -z the face): where a braid-held body hangs. */
    public static Vec3 braidTipModel() { return BRAID[1]; }

    /** The braid root in model units, upright or in the low lean. */
    public static Vec3 braidRootModel(boolean lean) { return BRAID[lean ? 2 : 0]; }

    /** The braid's length in model units (root to the rest tip; its two sections never stretch). */
    public static double braidLength() { return BRAID[1].distanceTo(BRAID[0]); }

    /** How much farther {@code target} lies than the braid holds (blocks, 0 or less in reach): the braid swung about its root or the low lean's ({@code lean}) within its length. */
    public static double braidGap(YukkuriEntity body, Entity target, boolean lean) {
        return body == null || target == null ? Double.POSITIVE_INFINITY : braidGap(body, body.position(), target, lean, true);
    }

    /** The same with the body turned to {@code yaw}: its real braid root there, not one swung onto the target's bearing. */
    public static double braidGap(YukkuriEntity body, float yaw, Entity target, boolean lean) {
        return body == null || target == null || !braided(body) ? Double.POSITIVE_INFINITY
                : gap(body, braid(body, body.position(), yaw, braidRootModel(lean)), target, true);
    }

    public static double braidGap(YukkuriEntity body, Vec3 at, Entity target, boolean lean) {
        return braidGap(body, at, target, lean, true);
    }

    private static double braidGap(YukkuriEntity body, Vec3 at, Entity target, boolean lean, boolean sighted) {
        if (!braided(body)) return Double.POSITIVE_INFINITY;
        return gap(body, braid(body, at, braidYaw(at, target.position()), braidRootModel(lean)), target, sighted);
    }

    /** The grip admission shared by the approach and the lift itself. */
    public static BraidGrip braidGrip(YukkuriEntity body, Entity target) {
        if (!(body.getVehicle() instanceof SurfaceHost host)) return braidGrip(body, body.position(), target);
        var spot = host.riders().spot(body.getUUID());
        return braidGrip(body, host, spot.local(), spot.yaw(), target);
    }

    /** The same check at a prospective rider spot and arrival yaw. */
    public static BraidGrip braidGrip(YukkuriEntity body, SurfaceHost host, Vec3 local, float localYaw, Entity target) {
        var frame = host.frame();
        float yaw = braidYaw(frame.toWorld(local), target.position()) - host.entity().getYRot();
        var height = Floor.turnHeight(host, body, local, localYaw, yaw, true);
        if (height.isEmpty()) return new BraidGrip(false, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY);
        return braidGrip(body, frame.toWorld(new Vec3(local.x, height.getAsDouble(), local.z)), target);
    }

    private static BraidGrip braidGrip(YukkuriEntity body, Vec3 stand, Entity target) {
        if (!braided(body)) {  // her mouth takes hold instead
            double far = Math.hypot(target.getX() - stand.x, target.getZ() - stand.z) - (body.getBbWidth() + target.getBbWidth()) / 2 - GRAB_MARGIN;
            double gap = inMouthReach(body, stand, target) ? 0 : far > 0 ? far : Double.POSITIVE_INFINITY;
            return new BraidGrip(true, gap, gap);
        }
        return new BraidGrip(true, braidGap(body, stand, target, false), braidGap(body, stand, target, true));
    }

    private static double gap(YukkuriEntity body, Vec3 root, Entity target, boolean sighted) {
        var box = target.getBoundingBox();
        Vec3 near = new Vec3(Mth.clamp(root.x, box.minX, box.maxX), Mth.clamp(root.y, box.minY, box.maxY), Mth.clamp(root.z, box.minZ, box.maxZ));
        return !sighted || sight(body, root, near) ? CarryGeometry.reachGap(new Vec(root.x, root.y, root.z),
                new Vec(box.minX, box.minY, box.minZ), new Vec(box.maxX, box.maxY, box.maxZ), braidLength(body)) : Double.POSITIVE_INFINITY;
    }

    /** How much farther {@code point} (a water surface, a brim) lies than the braid holds from where the body stands, upright or
     *  in the low lean ({@code lean}), sight free (blocks, 0 or less in reach). */
    public static double braidGap(YukkuriEntity body, Vec3 point, boolean lean) {
        return braidGap(body, body.position(), point, lean);
    }

    /** The same reach from a planned stand, without moving the body. */
    public static double braidGap(YukkuriEntity body, Vec3 at, Vec3 point, boolean lean) {
        if (!braided(body) || point == null) return Double.POSITIVE_INFINITY;
        Vec3 root = root(body, at, point, lean);
        return sight(body, root, point) ? root.distanceTo(point) - braidLength(body) : Double.POSITIVE_INFINITY;
    }

    /** Planned stand to a fixed contact point; the approach checks terrain, this checks the real braid length. */
    public static double braidGapFrom(YukkuriEntity body, Vec3 at, Vec3 point, boolean lean) {
        return root(body, at, point, lean).distanceTo(point) - braidLength(body);
    }

    /** The braid's root swung toward {@code toward} for a body standing at {@code at}, upright or in the low lean. */
    private static Vec3 root(YukkuriEntity body, Vec3 at, Vec3 toward, boolean lean) {
        Vec3 model = BRAID[lean ? 2 : 0];
        double s = body.growthScale() * body.getScale() / 16, dx = toward.x - at.x, dz = toward.z - at.z;
        double d = Math.max(1E-6, Math.hypot(dx, dz)), r = Math.hypot(model.x, model.z) * s;
        return at.add(dx / d * r, model.y * s, dz / d * r);
    }

    private static double braidLength(YukkuriEntity body) { return braidLength() * body.growthScale() * body.getScale() / 16; }

    /** The braid gap from a planned body position to the target's actual envelope, upright or in the low lean. */
    public static double braidGap(YukkuriEntity body, Vec3 at, Entity target) {
        return Math.min(braidGap(body, at, target, false, true), braidGap(body, at, target, true, true));
    }

    /** Whether the mouth or the braid would reach {@code target} from a planned stand {@code at} (the grab checks sight itself). */
    public static boolean reachesFrom(YukkuriEntity body, Vec3 at, Entity target) {
        return reachesFrom(body, at, target, false);
    }

    public static boolean reachesFrom(YukkuriEntity body, Vec3 at, Entity target, boolean sighted) {
        double gap = Math.hypot(target.getX() - at.x, target.getZ() - at.z) - (body.getBbWidth() + target.getBbWidth()) / 2;
        return gap <= GRAB_MARGIN && Math.abs(target.getY() - at.y) < GRAB_HEIGHT
                && (!sighted || sight(body, at.add(0, body.getEyeHeight(), 0), target.getEyePosition()))
                || braidGap(body, at, target, false, sighted) <= 0 || braidGap(body, at, target, true, sighted) <= 0;
    }

    /** The yaw that turns the braid side to {@code target}: the bearing to it less the braid root's own angle off the face. */
    public static float braidYaw(YukkuriEntity body, Entity target) { return braidYaw(body, target.position()); }
    /** The same for a point. */
    public static float braidYaw(YukkuriEntity body, Vec3 target) {
        return braidYaw(body.position(), target);
    }

    private static float braidYaw(Vec3 stand, Vec3 target) {
        return (float) (Math.toDegrees(Math.atan2(target.z - stand.z, target.x - stand.x)) - 90
                - Math.toDegrees(Math.atan2(BRAID[0].x, -BRAID[0].z)));
    }

    /** Whether the body holds {@code point} (a brim or a bank edge): the only reach rule of the water actions. */
    public static boolean canGrip(YukkuriEntity body, Vec3 point) { return gripGap(body, point) <= 0; }

    /** How much farther {@code point} lies than mouth or braid holds (blocks, 0 or less in grip): the mouth within {@link #GRAB_MARGIN} or the braid within its length, sight free. */
    public static double gripGap(YukkuriEntity body, Vec3 point) { return gripGap(body, point, true); }

    /** The same gap with {@code sighted} false for a read cheap enough for every tick: distances only, no sight ray. */
    public static double gripGap(YukkuriEntity body, Vec3 point, boolean sighted) {
        if (body == null || point == null) return Double.POSITIVE_INFINITY;
        return gripGap(body, body.position(), body.yBodyRot, point, sighted);
    }

    private static Vec3 mouth(YukkuriEntity body, Vec3 at, float yaw) {
        return at.add(mouth(body).subtract(body.position()).yRot((float) Math.toRadians(body.yBodyRot - yaw)));
    }

    /** Contact with a small prop at a real point, from this stance and facing. */
    public static boolean mouthReachesPoint(YukkuriEntity body, Vec3 at, float yaw, Vec3 point) {
        var tip=mouth(body,at,yaw);
        return tip.distanceToSqr(point)<=GRAB_MARGIN*GRAB_MARGIN && sight(body,tip,point);
    }

    private static double gripGap(YukkuriEntity body, Vec3 at, float yaw, Vec3 point, boolean sighted) {
        Vec3 mouth = mouth(body, at, yaw), root = braided(body) ? braid(body, at, yaw, BRAID[0]) : null;
        double gap = !sighted || sight(body, mouth, point) ? mouth.distanceTo(point) - GRAB_MARGIN : Double.POSITIVE_INFINITY;
        return root != null && (!sighted || sight(body, root, point)) ? Math.min(gap, root.distanceTo(point) - braidLength(body)) : gap;
    }

    /** Whether the body holds {@code hull} by mouth or braid, on the hull's own envelope and on its brim ring where it has one
     *  ({@code brim}): the one contact rule the water actions and their per-tick waits share. {@code sighted} asks the full rule an
     *  action starts with; a wait asks the cheap geometry only and leaves the last word to that check. */
    public static boolean reachesHull(YukkuriEntity body, Entity hull, boolean brim, boolean sighted) {
        if (body == null || hull == null) return false;
        return reachesHullFrom(body, body.position(), body.yBodyRot, hull, brim, sighted);
    }

    /** The same hull contact from a proposed stand and facing, without moving either body. */
    public static boolean reachesHullFrom(YukkuriEntity body, Vec3 at, float yaw, Entity hull, boolean brim, boolean sighted) {
        if (brim && hull instanceof SurfaceHost host) {
            var rim = nearestRim(mouth(body, at, yaw), host).orElse(null);
            if (rim != null && gripGap(body, at, yaw, rim, sighted) <= 0) return true;
        }
        return reachesFrom(body, at, hull, sighted);
    }

    private static boolean sight(YukkuriEntity body, Vec3 from, Vec3 to) {
        var hit = body.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, body));
        return hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceToSqr(to) < 1E-2;
    }

    private static Vec3 braid(YukkuriEntity body, Vec3 model) {
        return braid(body, body.position(), body.yBodyRot, model);
    }

    private static Vec3 braid(YukkuriEntity body, Vec3 at, float yaw, Vec3 model) {
        return at.add(model.scale(body.growthScale() * body.getScale() / 16).yRot((float) Math.toRadians(180 - yaw)));
    }

    private ContactGeometry() {}
}
