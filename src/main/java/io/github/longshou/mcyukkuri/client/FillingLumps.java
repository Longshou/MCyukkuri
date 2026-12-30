package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.network.BodyEffectPayload;
import io.github.longshou.mcyukkuri.pose.Gush;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Filling pressed out of a mouth ({@link Gush}): soft lumps that come through the drawn lips of the body, fall, slide off the hand
 * under it, flop on the ground and sink into the splat each leaves. The body asks here how it lurches and how full its mouth still is.
 */
final class FillingLumps {
    private static final int MAX_LUMPS = 160;
    private static final float GRAVITY = .04f, DRAG = .98f;
    /** The speed (blocks a tick) at which a lump slides over a hand. */
    private static final double SLIDE = .02;

    /** Where the drawn mouth is and which way it faces; from the body effect until the body has been drawn. */
    private record Mouth(Vec3 at, Vec3 ahead, Vec3 across, double width) {}

    private static final class Course {
        final int source;
        final long start;
        final String asset;
        final float scale;
        Mouth mouth;
        Course(int source, long start, String asset, float scale, Mouth mouth) {
            this.source = source; this.start = start; this.asset = asset; this.scale = scale; this.mouth = mouth;
        }
        float age(double now) { return (float) (now - start); }
    }

    private static final class Body {
        final Course course;
        final Gush.Lump lump;
        final Vector3f[] shape;
        final boolean crumb;
        final Quaternionf turn = new Quaternionf(), turnBefore = new Quaternionf();
        Vec3 at, before, velocity;
        long landed = -1;
        Body(Course course, Gush.Lump lump, boolean crumb) {
            this.course = course; this.lump = lump; this.crumb = crumb;
            shape = Gush.shape(lump.shape());
            turn.rotationXYZ((lump.shape() & 7) * .8f, (lump.shape() >> 3 & 7) * .8f, 0);
            turnBefore.set(turn);
        }
    }

    private static final Map<Integer, Course> COURSES = new HashMap<>();
    private static final List<Body> LUMPS = new ArrayList<>();
    private static long lastTick;

    private FillingLumps() {}

    static void clear() { COURSES.clear(); LUMPS.clear(); lastTick = 0; }
    static boolean isEmpty() { return LUMPS.isEmpty(); }

    static void start(ClientLevel level, BodyEffectPayload payload, String asset) {
        var ahead = new Vec3(payload.directionX(), 0, payload.directionZ());
        ahead = ahead.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : ahead.normalize();
        var mouth = new Mouth(new Vec3(payload.x(), payload.y(), payload.z()), ahead, new Vec3(-ahead.z, 0, ahead.x), payload.scale() * .11);
        var course = new Course(payload.sourceId(), level.getGameTime(), asset, payload.scale(), mouth);
        COURSES.put(payload.sourceId(), course);
        float full = level.getEntity(payload.sourceId()) instanceof LivingEntity body ? body.getMaxHealth() : payload.amount() / .09f;
        for (var lump : Gush.lumps(31L * payload.sourceId() + payload.startTick(), payload.amount() / full, payload.scale()))
            if (LUMPS.size() < MAX_LUMPS) LUMPS.add(new Body(course, lump, false));
    }

    private static Course course(YukkuriView entity) {
        return COURSES.isEmpty() ? null : COURSES.get(entity.getId());
    }
    private static double now(YukkuriView entity, float partial) { return entity.level().getGameTime() + (double) partial; }

    /** How hard this body lurches right now, 0 when nothing comes out of it. */
    static float heave(YukkuriView entity, float partial) {
        var course = course(entity);
        return course == null ? 0 : Gush.heave(course.age(now(entity, partial)));
    }
    /** What is left in its cheeks of the mouthful that is coming out. */
    static float cheeks(YukkuriView entity, float partial) {
        var course = course(entity);
        return course == null ? 0 : Gush.cheeks(course.age(now(entity, partial)));
    }
    static float pool(YukkuriView entity, float partial) {
        var course = course(entity);
        return course == null ? 0 : Gush.pool(course.age(now(entity, partial)));
    }
    /** Its mouth is being forced open. */
    static boolean gushing(YukkuriView entity) {
        var course = course(entity);
        return course != null && course.age(entity.level().getGameTime()) < Gush.OPEN_TICKS;
    }

    /** The mouth as just drawn: {@code lips} in the block units of the model, {@code drawn} the matrix it was drawn with, relative to the camera. */
    static void drawn(YukkuriView entity, Matrix4f lips, float fit, Matrix4f drawn) {
        var course = course(entity);
        if (course == null) return;
        var frame = new Matrix4f(drawn).mul(lips);
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        // The open lower half of the lips, a little under the middle of the mouth.
        var at = frame.transformPosition(new Vector3f(0, -.026f, .012f));
        var ahead = frame.transformDirection(new Vector3f(0, 0, -1)).normalize();
        var across = frame.transformDirection(new Vector3f(1, 0, 0));
        double size = across.length();
        across.normalize();
        course.mouth = new Mouth(camera.add(at.x, at.y, at.z), new Vec3(ahead), new Vec3(across), size * .055 * Math.min(1, fit));
    }

    static void tick(Minecraft mc, long now) {
        if (LUMPS.isEmpty() && COURSES.isEmpty() || now <= lastTick) return;
        lastTick = now;
        COURSES.values().removeIf(course -> course.age(now) > Gush.OPEN_TICKS + Gush.SLACK_TICKS);
        var crumbs = new ArrayList<Body>();
        for (var body : LUMPS) {
            body.turnBefore.set(body.turn);
            if (body.velocity == null) {
                if (body.course.age(now) >= body.lump.born() + Gush.LIP_TICKS) release(body, crumbs);
            } else if (body.landed < 0) fall(mc, body, now, crumbs);
        }
        for (var crumb : crumbs) if (LUMPS.size() < MAX_LUMPS) LUMPS.add(crumb);
        LUMPS.removeIf(body -> body.landed >= 0 && now - body.landed > (body.crumb ? 30 : Gush.HEAP_TICKS)
                || body.at != null && body.at.y < body.course.mouth.at.y - 24);
    }

    /** Where a lump is that has not left the lips yet, {@code q} of its way through them. */
    private static Vec3 lip(Body body, float q) {
        var mouth = body.course.mouth;
        double r = body.lump.radius();
        return mouth.at.add(mouth.across.scale(body.lump.across() * Math.max(0, mouth.width - r * .5)))
                .add(mouth.ahead.scale(r * (q - .35))).add(0, -.35 * r * q * q, 0);
    }

    private static void release(Body body, List<Body> crumbs) {
        var mouth = body.course.mouth;
        body.at = body.before = lip(body, 1);
        body.velocity = mouth.ahead.scale(body.lump.push()).add(mouth.across.scale(body.lump.side())).add(0, .006, 0);
        for (int i = 0; i < 3; i++) crumbs.add(crumb(body, i, body.velocity.scale(.4 + .3 * i)));
    }

    private static Body crumb(Body from, int index, Vec3 velocity) {
        long seed = from.lump.shape() * 31 + index;
        var lump = new Gush.Lump(0, from.lump.radius() * (.16f + .05f * (seed >> 5 & 3)), 0, 0, 0, new Vector3f(from.lump.spin()).mul(2), seed);
        var out = new Body(from.course, lump, true);
        out.at = out.before = from.at;
        double spread = .006 + from.lump.radius() * .12;
        out.velocity = velocity.add(((seed >> 7 & 15) / 7.5 - 1) * spread, (seed >> 11 & 15) / 15.0 * spread, ((seed >> 15 & 15) / 7.5 - 1) * spread);
        return out;
    }

    private static void fall(Minecraft mc, Body body, long now, List<Body> crumbs) {
        body.before = body.at;
        double r = body.lump.radius();
        body.velocity = body.velocity.add(0, -GRAVITY, 0).scale(DRAG);
        var next = body.at.add(body.velocity);
        var hand = PlayerHandPoseClient.activeGripArm(body.course.source);
        if (hand != null) next = offHand(hand, body, next, r);
        var spin = body.lump.spin();
        body.turn.premul(new Quaternionf().rotationXYZ(spin.x, spin.y, spin.z));
        var step = next.subtract(body.at);
        HitResult hit = mc.level.clip(new ClipContext(body.at, next.add(step.normalize().scale(r * .5)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() == HitResult.Type.MISS) { body.at = next; return; }
        if (((BlockHitResult) hit).getDirection() != Direction.UP) {        // against a wall: it drops down along it
            body.velocity = new Vec3(0, Math.min(0, body.velocity.y), 0);
            return;
        }
        body.at = hit.getLocation();
        body.landed = now;
        if (body.crumb) return;
        BodyEffectsRenderer.splat(body.course.asset, body.at, body.lump.radius() * 6.4f, now);
        for (int i = 0; i < 4; i++) {
            var crumb = crumb(body, 8 + i, new Vec3(0, .03, 0));
            crumb.at = crumb.before = body.at.add(0, r * .4, 0);
            crumbs.add(crumb);
        }
    }

    /**
     * A lump never goes through the arm under the body: on a face it can lie on it creeps to the lower (else the nearer) edge and
     * falls beside it; a steep face only holds it out.
     */
    private static Vec3 offHand(PlayerHandPoseClient.GripArm hand, Body body, Vec3 next, double r) {
        var back = new Quaternionf(hand.turn).conjugate();
        var at = back.transform(next.subtract(hand.origin).toVector3f());
        float margin = (float) r * .7f;
        var reach = new Vector3f(hand.halfX + margin, hand.tipY + margin, hand.halfZ + margin);
        if (Math.abs(at.x) >= reach.x || Math.abs(at.z) >= reach.z || at.y >= reach.y || at.y <= 0) return next;
        var was = back.transform(body.at.subtract(hand.origin).toVector3f());
        // The face it came in by: 0 a side, 1 the end of the arm, 2 the front or back.
        float x = Math.abs(was.x) - reach.x, y = was.y - reach.y, z = Math.abs(was.z) - reach.z;
        int face = x >= y && x >= z ? 0 : y >= z ? 1 : 2;
        float side = face == 1 || was.get(face) >= 0 ? 1 : -1;
        var out = hand.turn.transform(new Vector3f().setComponent(face, side));
        if (out.y > .3f) {
            int along = face == 0 ? 2 : 0;
            float slope = hand.turn.transform(new Vector3f().setComponent(along, 1)).y;
            float edge = Math.abs(slope) > .1f ? -Math.signum(slope) : was.get(along) >= 0 ? 1 : -1;
            at.set(was).setComponent(along, was.get(along) + edge * (float) SLIDE);
            body.velocity = Vec3.ZERO;
        } else {
            var into = new Vec3(out);
            body.velocity = body.velocity.subtract(into.scale(Math.min(0, body.velocity.dot(into))));
        }
        at.setComponent(face, side * (reach.get(face) + .001f));
        return hand.origin.add(new Vec3(hand.turn.transform(at)));
    }

    static void render(ClientLevel level, PoseStack stack, Vec3 camera, float partial, MultiBufferSource buffers) {
        double now = level.getGameTime() + (double) partial;
        var turn = new Quaternionf();
        var size = new Vector3f();
        for (var body : LUMPS) {
            float r = body.lump.radius(), ground = Float.NEGATIVE_INFINITY;
            Vec3 at;
            if (body.velocity == null) {
                float q = (body.course.age(now) - body.lump.born()) / Gush.LIP_TICKS;
                if (q < 0) continue;
                q = Math.min(1, q);
                at = lip(body, q);
                float grown = .25f + .75f * q;
                size.set(1.05f, .72f + .28f * grown, 1.1f).mul(grown * r);
            } else if (body.landed < 0) {
                at = body.before.lerp(body.at, partial);
                size.set(.94f, 1.1f, .94f).mul(r);
            } else {
                at = body.at;
                Gush.heap((float) (now - body.landed), size).mul(r);
                ground = .002f;
                if (body.crumb) size.y = r * .5f;
            }
            body.turnBefore.slerp(body.turn, body.landed < 0 ? partial : 1, turn);
            stack.pushPose();
            stack.translate(at.x - camera.x, at.y - camera.y, at.z - camera.z);
            draw(body.course.asset, body.shape, body.lump.shape(), turn, size, ground, stack.last(), LevelRenderer.getLightColor(level, BlockPos.containing(at.x, at.y + .05, at.z)), buffers);
            stack.popPose();
        }
    }

    /** One small bit of the filling of {@code asset} in the air, {@code radius} in blocks; {@code seed} keeps its shape. */
    static void bit(String asset, int seed, float radius, PoseStack.Pose pose, int light, MultiBufferSource buffers) {
        draw(asset, BITS[seed & BITS.length - 1], seed, new Quaternionf().rotationXYZ(seed, seed * .7f, 0), new Vector3f(.94f, 1.1f, .94f).mul(radius),
                Float.NEGATIVE_INFINITY, pose, light, buffers);
    }
    private static final Vector3f[][] BITS = {Gush.shape(1), Gush.shape(2), Gush.shape(3), Gush.shape(4)};

    /**
     * In the four painted tones of the filling (textures/props/core_filling_<palette>.png), lit from above as every prop is painted. The
     * tones follow the round of the lump, not its single facets, and carry all of the shading: soft paste, not a cut stone.
     */
    private static void draw(String asset, Vector3f[] shape, long seed, Quaternionf turn, Vector3f size, float ground, PoseStack.Pose pose, int light,
                             MultiBufferSource buffers) {
        var buffer = buffers.getBuffer(RenderType.entityCutoutNoCull(MCYukkuri.id("textures/props/" + HairWoundAssets.lumpLook(asset) + ".png")));
        var points = new Vector3f[shape.length];
        var round = new Vector3f[shape.length];
        for (int i = 0; i < points.length; i++) {
            points[i] = turn.transform(new Vector3f(shape[i])).mul(size);
            if (ground >= 0) points[i].y = Math.max(points[i].y + size.y * .62f, ground);
            round[i] = new Vector3f();
        }
        var facets = Gush.facets();
        var normal = new Vector3f();
        var edge = new Vector3f();
        for (int f = 0; f < facets.length; f += 3) {
            Vector3f a = points[facets[f]], b = points[facets[f + 1]], c = points[facets[f + 2]];
            normal.set(b).sub(a).cross(edge.set(c).sub(a));
            for (int corner = 0; corner < 3; corner++) round[facets[f + corner]].add(normal);
        }
        for (int f = 0; f < facets.length; f += 3) {
            Vector3f a = points[facets[f]], b = points[facets[f + 1]], c = points[facets[f + 2]];
            normal.set(round[facets[f]]).add(round[facets[f + 1]]).add(round[facets[f + 2]]);
            if (normal.lengthSquared() < 1e-20f) continue;
            normal.normalize();
            float lit = normal.y * .85f + Math.abs(normal.x * .35f + normal.z * .4f) * .5f;
            // Bits of bean break the even tone; 0 deep, 1 lit, 2 wet, 3 base in the strip.
            boolean bean = (f * 7 + seed & 63) < 5;
            int tone = lit > .84f ? 2 : lit > 0 ? bean ? 3 : 1 : lit > -.45f ? 3 : 0;
            float u = (tone + .5f) / 16;
            for (int corner = 0; corner < 4; corner++) {
                var p = corner == 0 ? a : corner == 1 ? b : c;
                buffer.addVertex(pose.pose(), p.x, p.y, p.z).setColor(255, 255, 255, 255).setUv(u, .5f)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
            }
        }
    }
}
