package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.network.BodyEffectPayload;
import io.github.longshou.mcyukkuri.pose.ArmStain;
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
 * Filling pressed out of a mouth ({@link Gush}) or a split: soft lumps that come through the drawn lips of the body hanging on each
 * other, fall, slide off the arm under it, run into one low heap on the ground and sink into their splat; water carries them off.
 * The body asks here how it lurches and how full its mouth still is.
 */
final class FillingLumps {
    private static final int MAX_LUMPS = 160;
    /** How long the paste holds on to what it hangs on: its pull is gone by then. */
    private static final float HOLD_TICKS = 13;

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
        final Quaternionf turn = new Quaternionf(), turnBefore = new Quaternionf();
        /** What it still hangs on: the lump born after it, or the lips while there is none. */
        Body behind;
        boolean parted;
        Vec3 at, before, velocity;
        /** Where its splat is, once it lies. */
        Vec3 spot;
        float radius, held, lain, soaked;
        /** The arm it sticks to or hangs from, where on it, and where it was there a tick ago; {@code hook}: the place it hangs from. */
        HandStains.Arm arm;
        ArmStain.Crawl on;
        final Vector3f was = new Vector3f();
        Vector3f hook;
        /** Ticks until it can stick to an arm again; it is gone, run into another. */
        int free;
        boolean gone;
        Body(Course course, Gush.Lump lump) {
            this.course = course; this.lump = lump; radius = lump.radius();
            shape = Gush.shape(lump.shape());
            turn.rotationXYZ((lump.shape() & 7) * .8f, (lump.shape() >> 3 & 7) * .8f, 0);
            turnBefore.set(turn);
        }
        float left() { return radius * (1 - .7f * soaked); }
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
        var lumps = Gush.lumps(31L * payload.sourceId() + payload.startTick(), payload.amount() / full, payload.scale());
        Body before = null;
        for (var lump : lumps) if (LUMPS.size() < MAX_LUMPS) {
            var body = new Body(course, lump);
            if (before != null) before.behind = body;
            LUMPS.add(before = body);
        }
    }

    /** One drop of {@code radius} drawn out of a split in the skin of a held body. */
    static void drop(ClientLevel level, BodyEffectPayload payload, String asset, float radius) {
        var from = new Vec3(payload.x(), payload.y(), payload.z());
        var ahead = new Vec3(payload.directionX(), payload.directionY(), payload.directionZ()).normalize();
        var course = new Course(payload.sourceId(), level.getGameTime(), asset, payload.scale(), new Mouth(from, ahead, new Vec3(-ahead.z, 0, ahead.x), 0));
        long shape = 31L * payload.sourceId() + payload.startTick();
        var lump = new Gush.Lump(0, radius, 0, .012f, 0, new Vector3f(-.1f, .05f, .08f), shape);
        if (LUMPS.size() < MAX_LUMPS) LUMPS.add(new Body(course, lump));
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
        for (var body : List.copyOf(LUMPS)) {
            body.turnBefore.set(body.turn);
            if (body.gone) continue;
            if (body.velocity == null) {
                if (body.course.age(now) >= body.lump.born() + Gush.LIP_TICKS) release(mc.level, body);
                continue;
            }
            float wash = BodyEffectsRenderer.washing(mc.level, body.at);
            if (wash > 0) {
                if (wash > .01f && now % 7 == (body.lump.shape() & 3)) BodyEffectsRenderer.puff(mc.level, body.at, body.radius * 2, body.course.asset);
                body.soaked = Math.min(1, body.soaked + wash);
            }
            if (body.on != null) crawl(mc.level, body, now);
            else if (body.spot == null) fall(mc, body, now, wash > .01f);
            else {
                body.lain++;
                body.before = body.at;
                body.at = body.at.lerp(body.spot, .2);
            }
        }
        LUMPS.removeIf(body -> body.gone || body.soaked >= 1 || body.lain > Gush.HEAP_TICKS
                || body.at != null && body.at.y < body.course.mouth.at.y - 24);
    }

    /** Where a lump is that has not left the lips yet, {@code q} of its way through them. */
    private static Vec3 lip(Body body, float q) {
        var mouth = body.course.mouth;
        double r = body.radius;
        return mouth.at.add(mouth.across.scale(body.lump.across() * Math.max(0, mouth.width - r * .5)))
                .add(mouth.ahead.scale(r * (q - .35))).add(0, -.35 * r * q * q, 0);
    }

    private static void release(ClientLevel level, Body body) {
        var mouth = body.course.mouth;
        body.at = body.before = lip(body, 1);
        body.velocity = mouth.ahead.scale(body.lump.push()).add(mouth.across.scale(body.lump.side()));
        // Out of a split under the hand it wells up against the hand.
        if (mouth.width == 0) for (var arm : HandStains.armsOn(level, body.course.source)) {
            var crawl = ArmStain.Crawl.nearest(arm.box, arm.local(body.at), body.radius / arm.scale);
            if (arm.world(crawl.at).distanceTo(body.at) < body.radius + .05) { stick(body, arm, crawl); return; }
        }
    }

    private static void stick(Body body, HandStains.Arm arm, ArmStain.Crawl on) {
        body.arm = arm;
        body.on = on.drifting(((body.lump.shape() >> 9 & 15) / 7.5f - 1) * .55f);
        body.was.set(on.at);
        body.hook = null;
        body.velocity = Vec3.ZERO;
        body.at = body.before = lying(body, on.at);
    }
    /** The middle of a lump that lies on its arm at {@code place}. */
    private static Vec3 lying(Body body, Vector3f place) {
        return body.arm.world(new Vector3f(place).fma(body.radius * (.8f - .45f * body.on.flat()) / body.arm.scale, body.on.normal));
    }

    /** It sticks to the arm: it creeps on slower and slower, leaves some of itself on the way, runs into its neighbours and drops off late, on a neck. */
    private static void crawl(ClientLevel level, Body body, long now) {
        var arm = body.arm;
        if (!arm.there(now)) {
            body.on = null;
            body.parted = true;
            return;
        }
        body.was.set(body.on.at);
        body.on.creep(arm.box, arm.localWay(new Vector3f(0, -1, 0)), arm.localWay(body.course.mouth.ahead.toVector3f()));
        body.radius = body.on.left() * arm.scale;
        float wide = body.on.left() * (.9f + .5f * body.on.flat());
        int steps = 1 + (int) (body.was.distance(body.on.at) / (wide * .5f));
        for (int i = 1; i <= steps; i++) HandStains.smear(arm, body.course.asset, new Vector3f(body.was).lerp(body.on.at, i / (float) steps), wide, now);
        body.before = body.at;
        body.at = lying(body, body.on.at);
        if (!body.parted) {
            var holder = holder(body, now);
            if (holder != null && holder.gone || Gush.neck(body.radius, hookRadius(body, holder), (float) hook(body, holder, now, 1).distanceTo(body.at)) <= 0) body.parted = true;
        }
        for (var other : LUMPS) if (other != body && other.on != null && !other.gone && other.arm == arm && other.on.at.distance(body.on.at) < 1.2f * (body.on.left() + other.on.left())) {
            other.on = other.on.with(Gush.together(body.on.left(), other.on.left()));
            body.gone = true;
            return;
        }
        if (!body.on.lets()) return;
        body.hook = new Vector3f(body.on.at);
        body.velocity = new Vec3(arm.worldWay(body.on.normal)).scale(.008);
        body.on = null;
        body.behind = null;
        body.parted = false;
        body.held = 0;
        body.free = 12;
    }

    /** What a lump hangs on: the arm it has just let go of, the lump behind it or the lips. */
    private static Vec3 hook(Body body, Body holder, double now, float partial) {
        return body.hook != null ? body.arm.world(body.hook) : holder == null ? body.course.mouth.at : place(holder, now, partial);
    }
    private static float hookRadius(Body body, Body holder) {
        return holder == null ? body.radius * .8f : holder.radius;
    }

    /** The lump this one hangs on, null while it is the lips. */
    private static Body holder(Body body, double now) {
        return body.behind != null && body.course.age(now) > body.behind.lump.born() ? body.behind : null;
    }

    private static void fall(Minecraft mc, Body body, long now, boolean swims) {
        body.before = body.at;
        double r = body.radius;
        if (!body.parted) {
            var holder = holder(body, now);
            float other = hookRadius(body, holder);
            var way = hook(body, holder, now, 1).subtract(body.at);
            float apart = (float) way.length();
            if (Gush.neck(body.radius, other, apart) <= 0 || holder != null && holder.gone) body.parted = true;
            else if (apart > 1e-4) {
                if (holder != null && holder.velocity != null && holder.spot == null && holder.on == null && apart < .62f * (body.radius + holder.radius)) {
                    // Pressed together again they are one lump.
                    into(holder, body);
                    return;
                }
                float hold = Math.max(0, 1 - body.held++ / HOLD_TICKS);
                var pull = way.scale(Gush.pull(body.radius, other, apart) * hold / apart);
                body.velocity = body.velocity.add(pull);
                if (holder != null && holder.velocity != null && holder.spot == null) {
                    holder.velocity = holder.velocity.subtract(pull);
                    var even = holder.velocity.subtract(body.velocity).scale(.12 * hold);
                    body.velocity = body.velocity.add(even);
                    holder.velocity = holder.velocity.subtract(even);
                }
            }
        }
        body.velocity = body.velocity.add(0, swims ? -Gush.GRAVITY * .15 : -Gush.GRAVITY, 0).scale(swims ? .8 : Gush.DRAG);
        var next = body.at.add(body.velocity);
        if (body.free > 0) body.free--;
        else for (var arm : HandStains.armsOn(mc.level, body.course.source)) {
            var crawl = ArmStain.Crawl.meet(arm.box, arm.local(body.at), arm.local(next), body.radius / arm.scale);
            if (crawl != null) { stick(body, arm, crawl); return; }
        }
        var spin = body.lump.spin();
        body.turn.premul(new Quaternionf().rotationXYZ(spin.x, spin.y, spin.z));
        var step = next.subtract(body.at);
        HitResult hit = mc.level.clip(new ClipContext(body.at, next.add(step.normalize().scale(r * .5)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() == HitResult.Type.MISS) { body.at = next; return; }
        if (((BlockHitResult) hit).getDirection() != Direction.UP) {        // against a wall: it drops down along it
            body.velocity = new Vec3(0, Math.min(0, body.velocity.y), 0);
            return;
        }
        land(body, hit.getLocation(), now);
    }

    private static void into(Body lump, Body taken) {
        float all = Gush.together(taken.radius, lump.radius), part = taken.radius / all;
        lump.at = lump.at.lerp(taken.at, part * part * part);
        lump.radius = all;
        taken.gone = true;
    }

    /** It flops on the ground, or into the heap it falls on or beside: that takes it in, widens and shifts a little toward it. */
    private static void land(Body body, Vec3 ground, long now) {
        var look = HairWoundAssets.lumpLook(body.course.asset);
        for (var heap : LUMPS) if (heap.spot != null && !heap.gone && Math.abs(heap.spot.y - ground.y) < .1
                && HairWoundAssets.lumpLook(heap.course.asset).equals(look)
                && Math.hypot(heap.spot.x - ground.x, heap.spot.z - ground.z) < 1.6 * (heap.radius + body.radius)) {
            BodyEffectsRenderer.splat(body.course.asset, heap.spot, Math.min(body.radius, heap.radius) * SPLAT, now);
            float all = Gush.together(heap.radius, body.radius), part = body.radius / all;
            heap.spot = heap.spot.lerp(ground, .8 * part * part * part);
            heap.radius = all;
            heap.lain = Math.min(heap.lain, 24);
            body.gone = true;
            return;
        }
        body.at = body.before = body.spot = ground;
        BodyEffectsRenderer.splat(body.course.asset, ground, body.radius * SPLAT, now);
    }
    /** The width of the splat of a lump against its radius. */
    private static final float SPLAT = 5.2f;

    private static float through(Body body, double now) { return Math.clamp((body.course.age(now) - body.lump.born()) / Gush.LIP_TICKS, 0, 1); }

    private static Vec3 place(Body body, double now, float partial) {
        return body.velocity == null ? lip(body, through(body, now)) : body.on != null ? lying(body, new Vector3f(body.was).lerp(body.on.at, partial)) : body.before.lerp(body.at, partial);
    }

    static void render(ClientLevel level, PoseStack stack, Vec3 camera, float partial, MultiBufferSource buffers) {
        double now = level.getGameTime() + (double) partial;
        var turn = new Quaternionf();
        var size = new Vector3f();
        for (var body : LUMPS) {
            float ground = Float.NEGATIVE_INFINITY, r = body.left();
            if (body.velocity == null && body.course.age(now) <= body.lump.born()) continue;
            var at = place(body, now, partial);
            if (body.velocity == null) {
                float grown = .25f + .75f * through(body, now);
                size.set(1.05f, .72f + .28f * grown, 1.1f).mul(r *= grown);
            } else if (body.on != null) {
                float flat = body.on.flat();
                size.set(1 + .4f * flat, 1 - .5f * flat, 1 + .4f * flat).mul(r);
            } else if (body.spot == null) size.set(.96f, 1.06f, .96f).mul(r);
            else {
                Gush.heap(body.lain + partial, size).mul(r);
                ground = .002f;
            }
            body.turnBefore.slerp(body.turn, partial, turn);
            stack.pushPose();
            stack.translate(at.x - camera.x, at.y - camera.y, at.z - camera.z);
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(at.x, at.y + .05, at.z));
            draw(body.course.asset, body.shape, turn, size, body.on == null ? UPRIGHT : new Quaternionf().rotationTo(new Vector3f(0, 1, 0), body.arm.worldWay(body.on.normal)), ground, stack.last(), light, buffers);
            if (body.velocity != null && !body.parted) {
                var holder = holder(body, now);
                var on = hook(body, holder, now, partial);
                float other = holder == null ? body.radius * .8f : holder.velocity == null ? holder.radius * (.25f + .75f * through(holder, now)) : holder.left();
                var way = on.subtract(at).toVector3f();
                if (body.spot != null) way.y -= size.y * .5f;
                float thin = Gush.neck(r, other, way.length());
                if (thin > 0) neck(body.course.asset, way, r, other, thin, body.spot == null ? 0 : size.y * .5f, stack.last(), light, buffers);
            }
            stack.popPose();
        }
    }

    private static final int NECK_SIDES = 10, NECK_RINGS = 7;

    /** The paste between two lumps {@code way} apart: thick where it comes out of either, {@code thin} in the middle. */
    private static void neck(String asset, Vector3f way, float from, float to, float thin, float lift, PoseStack.Pose pose, int light, MultiBufferSource buffers) {
        var out = buffer(asset, buffers);
        var along = new Vector3f(way).normalize();
        var side = new Vector3f(Math.abs(along.y) < .9f ? 0 : 1, Math.abs(along.y) < .9f ? 1 : 0, 0).cross(along).normalize();
        var other = new Vector3f(along).cross(side);
        for (int ring = 0; ring < NECK_RINGS - 1; ring++) for (int i = 0; i < NECK_SIDES; i++) for (int corner = 0; corner < 4; corner++) {
            float t = (ring + (corner == 0 || corner == 3 ? 0 : 1)) / (NECK_RINGS - 1f), away = (2 * t - 1) * (2 * t - 1);
            float r = Math.min(thin, .9f * Math.min(from, to)) * (1 - away) + .9f * (from + (to - from) * t) * away;
            double angle = (i + (corner < 2 ? 0 : 1)) * 2 * Math.PI / NECK_SIDES;
            var round = new Vector3f(side).mul((float) Math.cos(angle)).fma((float) Math.sin(angle), other);
            out.addVertex(pose.pose(), way.x * t + round.x * r, way.y * t + round.y * r + lift, way.z * t + round.z * r).setColor(255, 255, 255, 255)
                    .setUv(tone(round), .5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
        }
    }

    /** One small bit of the filling of {@code asset} in the air, {@code radius} in blocks; {@code seed} keeps its shape. */
    static void bit(String asset, int seed, float radius, PoseStack.Pose pose, int light, MultiBufferSource buffers) {
        draw(asset, BITS[seed & BITS.length - 1], new Quaternionf().rotationXYZ(seed, seed * .7f, 0), new Vector3f(.94f, 1.1f, .94f).mul(radius), UPRIGHT,
                Float.NEGATIVE_INFINITY, pose, light, buffers);
    }
    private static final Vector3f[][] BITS = {Gush.shape(1), Gush.shape(2), Gush.shape(3), Gush.shape(4)};

    private static VertexConsumer buffer(String asset, MultiBufferSource buffers) {
        return buffers.getBuffer(RenderType.entityCutoutNoCull(MCYukkuri.id("textures/props/" + HairWoundAssets.lumpLook(asset) + ".png")));
    }

    /**
     * The tone of filling that looks this way, lit from above as every prop is painted: the ramp from deep to wet in the right half of
     * textures/props/core_filling_<palette>.png. It carries all of the shading and follows the round of the paste: soft, not a cut stone.
     * One small wet glint sits on the side of the light.
     */
    private static float tone(Vector3f normal) {
        float glint = -.42f * normal.x + .85f * normal.y + .32f * normal.z;
        return .5f + .499f * Math.clamp(.38f + .27f * normal.y + 9 * Math.max(0, glint - .955f), 0, 1);
    }

    private static final Quaternionf UPRIGHT = new Quaternionf();

    /** {@code size} is measured from the skin or the ground it lies on, which looks the way {@code tilt} turns up. */
    private static void draw(String asset, Vector3f[] shape, Quaternionf turn, Vector3f size, Quaternionf tilt, float ground, PoseStack.Pose pose, int light,
                             MultiBufferSource buffers) {
        var buffer = buffer(asset, buffers);
        var points = new Vector3f[shape.length];
        var round = new Vector3f[shape.length];
        for (int i = 0; i < points.length; i++) {
            points[i] = tilt.transform(turn.transform(new Vector3f(shape[i])).mul(size));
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
        for (var n : round) if (n.lengthSquared() > 1e-20f) n.normalize();
        for (int f = 0; f < facets.length; f += 3) for (int corner = 0; corner < 4; corner++) {
            int i = facets[f + Math.min(corner, 2)];
            var p = points[i];
            buffer.addVertex(pose.pose(), p.x, p.y, p.z).setColor(255, 255, 255, 255).setUv(tone(round[i]), .5f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
        }
    }
}
