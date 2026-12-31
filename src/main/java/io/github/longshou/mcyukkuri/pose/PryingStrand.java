package io.github.longshou.mcyukkuri.pose;

import java.util.List;
import java.util.function.ToDoubleFunction;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A single strong strand against a hand that lies in its reach (BRAID.md, 单辫：扒开抓着的手): it does what somebody does who is held by the throat. Between the
 * strikes it clings to the back of the hand, its end over the far edge. A strike throws the end up and slaps it back on, it hooks round the edge and tugs while
 * the body twists away from that hand; every second one tugs again without letting go, and then it slips. Every piece is laid on the outside of the arm, never
 * into it, and off the headwear that hangs over it, so where the two leave no room to rise it lashes out past the rim.
 */
final class PryingStrand {
    /** How far the end is thrown up from hanging, how far it hooks in under the edge, and how far a tug lifts the middle and closes the end, how far
     * down the wrist it lands to claw its way back to the hand, and how far the end flies off when it slips, in degrees. */
    private static final float THROWN = 100, HOOKED = 42, TUG = 40, CLOSED = 22, REACHED = 48, FLUNG = 55;
    /** How steeply it lies onto the back of the hand on its way across, in degrees. */
    private static final float ACROSS = 16;
    /** How far before its root it comes down on the arm, which is lower there, and the most the joints that turn onto it bend, in degrees. */
    private static final float AHEAD = 1.6f, FOLD = 47;
    /** How far from the one above it a piece aims at most, in degrees: farther round it could as well go the other way. */
    private static final float TURNED = 110;
    /** Steps in which it feels for the cloth, in degrees, and how many ways to lie it weighs under it. */
    private static final float RAISED = 8;
    private static final int WAYS = 17, LEANS = 8;
    /** Over which distance it slows as it comes as near to the cloth as it may. */
    private static final float CLOSE = .4f;
    /** How far a strike lifts the place its root points to. */
    private static final float LIFT = 1.4f;
    /** How long (seconds at the pace of a grown one) a hold lasts after its last tug before it slips, the slipping, and in which one
     * tug passes into the next. */
    private static final float HOLD = .52f, SLIP = .26f, PASSED = .2f;
    /** Over how much of its inner edge a strand slides off the arm; how far a slap lifts the end off it, in degrees, the seconds until it hits, and how late the small one comes, how far along the arm it lies, and how far the end springs off again. */
    private static final float EDGE = .8f, SLAP = 135, HIT = .22f, OFFBEAT = .14f, SPREAD = 14, BOUNCE = .8f;
    /** How far past the end of the hand it still lies as if on it; how many times its half thickness it stays off the arm, and lying and thrown off the headwear, which the corners of its blocks would cut. */
    private static final float TIPS = 1.5f, OFF = 1, CLOTH = 1.06f, THROW = 1.2f, PRESSED = .98f, CHEEK = 1.2f, ROOTED = 1, BRIM = .6f;

    private final StruggleLimbs.Limb limb;
    private final Vector3f root;
    private final Vector3f[] piece;
    /** How far each piece stands off the line through its joints on the side toward the head, which comes to lie on the arm, and at its farthest corner. */
    private final float[] thick, wide;
    private final ToDoubleFunction<Vector3f> skin;
    private final Vector3f at = new Vector3f(), end = new Vector3f(), way = new Vector3f(), drawn = new Vector3f(), out = new Vector3f(), up = new Vector3f(), along = new Vector3f(),
            spare = new Vector3f(), entry = new Vector3f(), base = new Vector3f();
    private final Matrix4f home = new Matrix4f(), carried = new Matrix4f();
    private final Quaternionf turn = new Quaternionf();
    private float halfOut, halfUp, reach, firm = 1, past;
    private Quaternionf[] swung;
    private float[] on;
    /** The body in this frame, and how far the squeeze moves what is fastened to its head as a whole. */
    private Matrix4f head;
    private SqueezeDeform.State squeeze;
    private SqueezeDeform.Frame frame;
    private final Vector3f shifted = new Vector3f();
    /** What hangs over the strand in this frame, or null. */
    private HangingCloth.Near over;

    PryingStrand(StruggleLimbs.Limb limb, Rig.Bone[] bones, float[] thick, float[] wide, ToDoubleFunction<Vector3f> skin) {
        this.skin = skin;
        this.limb = limb; this.thick = thick; this.wide = wide;
        int n = limb.bones.length;
        root = new Vector3f(bones[limb.bones[0]].x, bones[limb.bones[0]].y, bones[limb.bones[0]].z);
        piece = new Vector3f[n];
        for (int k = 0; k < n; k++) piece[k] = new Vector3f(limb.end[k]).sub(bones[limb.bones[k]].x, bones[limb.bones[k]].y, bones[limb.bones[k]].z);
    }

    /** The arm this strand can lay itself over: it lies on this side and passes under the root. One that comes up from below has no back to claw at,
     * and one as wide as the strand is long nothing it could get hold of. */
    StruggleLimbs.ArmBox hand(List<StruggleLimbs.ArmBox> arms, Matrix4f head, SqueezeDeform.State squeeze, SqueezeDeform.Frame frame) {
        for (var arm : arms) {
            var b = arm.basis();
            if (Math.abs(b.m11) > .8f || arm.hand() * limb.side <= 0) continue;
            axes(arm);
            squeeze.warp(frame, head.transformPosition(root, drawn)).sub(arm.origin());
            float over = drawn.dot(up) - halfUp, length = 0;
            for (float l : limb.length) length += l;
            if (over > 0 && over < .75f * length && halfOut < .45f * length) return arm;
        }
        return null;
    }
    /** The way up off the back of the arm, outward across it and along it to the hand, in the drawn body's space. */
    private void axes(StruggleLimbs.ArmBox arm) {
        var b = arm.basis();
        boolean flat = Math.abs(b.m01) > Math.abs(b.m21);
        up.set(flat ? b.m00 : b.m20, flat ? b.m01 : b.m21, flat ? b.m02 : b.m22);
        if (up.y < 0) up.negate();
        out.set(flat ? b.m20 : b.m00, flat ? b.m21 : b.m01, flat ? b.m22 : b.m02);
        if (out.x * limb.side < 0) out.negate();
        along.set(b.m10, b.m11, b.m12);
        halfUp = flat ? arm.hx() : arm.hz();
        halfOut = flat ? arm.hz() : arm.hx();
        reach = arm.hyMax();
    }

    /**
     * Whether what hangs over the hand leaves the strand room on the back of it, somewhere it can get to; {@code had} is whether it had until now, so that it does not
     * change its mind with every breath.
     */
    boolean fits(StruggleLimbs.ArmBox arm, Matrix4f head, SqueezeDeform.State squeeze, SqueezeDeform.Frame frame, HangingCloth.Near cloth, boolean had) {
        axes(arm);
        head.invert(home);
        squeeze.warp(frame, head.transformPosition(root, base));
        spare.set(base).sub(arm.origin());
        float over = Math.min(spare.dot(along), reach - thick[1]), across = Math.clamp(spare.dot(out), -halfOut, 0), least = Float.MAX_VALUE;
        // The way it goes: down the wrist from where the root lets it come down, and on from there.
        for (int ahead = 2; ahead <= 5; ahead++) {
            drawn.set(arm.origin()).fma(over - ahead, along).fma(across + thick[1], out).fma(halfUp + thick[1], up);
            unwarp(squeeze, frame);
            least = Math.min(least, cloth.distance(home.transformPosition(drawn, end)));
        }
        return least > (had ? .72f : .92f) * thick[1];
    }

    /** One slap: quickly up, and quicker down. */
    private static float slap(float x) { return line(x, 0, 0, .09f, 1, .13f, .92f, HIT, 0); }
    /** How hard (0..1) the end of a strand that beats on the arm has just hit it. */
    static float hit(SqueezeStruggle.Rhythm r, float[] slaps) {
        var b = r.burst();
        float hard = 0;
        for (int i = 0; i < slaps.length; i++) hard = Math.max(hard, slaps[i] * b.size()[i] * line((r.clock() - b.at()[i]) / b.pace() - (slaps[i] < 1 ? OFFBEAT : 0) - HIT + .02f, 0, 0, .03f, 1, .16f, 0));
        return hard * StruggleLimbs.force(r);
    }

    /** Whether strike {@code i} of a burst goes on with the hold of the one before it. */
    static boolean keeps(int i) { return (i & 1) == 1; }

    /** Turns every joint ({@link StruggleLimbs.Limb#turned}); {@code head} carries the root, {@code cloth} is what it wears, or null, {@code hung} whether that hangs beside the strand. {@code slaps}
     * is null for a strand that pries; else it only beats on the arm from above, and this is how much of every strike it takes. */
    void lay(SqueezeStruggle.Rhythm r, StruggleLimbs.ArmBox arm, Matrix4f head, SqueezeDeform.State squeeze, SqueezeDeform.Frame frame, HangingCloth.Near cloth, boolean hung, float[] slaps) {
        axes(arm);
        head.invert(home);
        this.over = hung ? cloth : null;
        this.head = head; this.squeeze = squeeze; this.frame = frame;
        if (cloth != null && cloth.fastened != null) squeeze.warp(frame, shifted.set(head.transformPosition(cloth.fastened, spare))).sub(spare);
        var b = r.burst();
        int n = piece.length;
        float pace = b.pace(), clock = r.clock(), hard = StruggleLimbs.force(r);
        float gather = StruggleLimbs.gathered(r, clock) * (.5f + .5f * r.strength()), shiver = r.timid() ? 5 * (float) Math.sin(r.seconds() * Math.PI * 2 * 8) * Math.max(gather, StruggleLimbs.raised(b, clock, 1)) : 0;
        // It crosses the back of the hand as near under its root as the hand is, clear of the end of the arm.
        squeeze.warp(frame, head.transformPosition(root, base));
        spare.set(base).sub(arm.origin());
        past = StruggleLimbs.smooth((spare.dot(along) - reach) / thick[n / 2]);
        float over = Math.min(spare.dot(along) - AHEAD, reach - .5f * thick[n / 2]);
        entry.set(arm.origin()).fma(over, along).fma(Math.clamp(spare.dot(out), -halfOut, 0) + (hung ? .2f : .5f) * thick[0], out).fma(halfUp + thick[1], up);
        at.set(root);
        for (int k = 0; k < n; k++) {
            float q = limb.along[k], late = StruggleLimbs.WAVE * (1 - q), end = StruggleLimbs.smooth((q - .28f) / .5f), tip = StruggleLimbs.smooth((q - .6f) / .3f);
            // Weight alone: across the back of the hand, and straight down over its far edge. While it gathers itself it presses closer.
            squeeze.warp(frame, head.transformPosition(at, drawn));
            float edge = StruggleLimbs.smooth((spare.set(drawn).sub(arm.origin()).dot(out) - halfOut + .4f * thick[k]) / thick[k]);
            float down = StruggleLimbs.mix(ACROSS, 90, edge) + 14 * gather * tip + shiver * tip, aside = 0, thrown = 0;
            thrown += tip * StruggleLimbs.TWITCH * 2 * b.force() * StruggleLimbs.twitch((clock - b.jerk()) / pace);
            // One of a pair lies farther down the arm, the other nearer to the hand.
            if (slaps != null) aside += limb.side * (r.chance(b.number(), 140) < .5f ? -SPREAD : SPREAD) * end;
            for (int i = 0; i < b.at().length; i++) {
                float since = (clock - b.at()[i]) / pace, size = b.size()[i], force = hard * (.6f + .4f * size);
                if (since <= 0) break;
                if (slaps != null) {
                    // Up off the arm and down on it, and as often as not once more with the end alone; never twice on the same place.
                    float again = i == 0 || r.chance(b.number(), 100 + i) < .65f ? .65f + .3f * r.chance(b.number(), 110 + i) : 0;
                    // In the other one's strike it beats a smaller one off the beat.
                    if (slaps[i] < 1) since -= OFFBEAT;
                    thrown += SLAP * force * slaps[i] * (StruggleLimbs.smooth((q - .4f) / .43f) * slap(since - 1.25f * late) + StruggleLimbs.smooth((q - .55f) / .3f) * (again * slap(since - .27f - .12f * r.chance(b.number(), 150 + i) - late) + BOUNCE * line(since - late, HIT, 0, HIT + .05f, 1, HIT + .12f, 0)));
                    aside += (r.chance(b.number(), 120 + i) - .6f) * 44 * slaps[i] * StruggleLimbs.smooth(since / .12f) * (1 - StruggleLimbs.smooth((since - .7f) / .3f));
                    continue;
                }
                boolean more = keeps(i), last = i + 1 == b.at().length || !keeps(i + 1);
                float next = i + 1 < b.at().length ? (b.at()[i + 1] - b.at()[i]) / pace : 9;
                if (!more) thrown += THROWN * (hung ? .95f : 1) * force * end * (hung ? line(since - late, 0, 0, .12f, 1, .15f, .95f, .35f, 0) : line(since - late, 0, 0, .09f, 1, .14f, .95f, .29f, 0));
                // The hook closes from the tip as it slaps on, and opens when it slips or is thrown again.
                float from = more ? 0 : .25f, open = last ? StruggleLimbs.smooth((since - HOLD) / SLIP) : StruggleLimbs.smooth((since - next) / PASSED);
                float hook = StruggleLimbs.smooth((since - from) / (more ? PASSED : .08f)) * (1 - open);
                float tug = StruggleLimbs.line(since - SqueezeStruggle.Rhythm.ANSWER - .4f * late, -.06f, 0, .10f, 1, .20f, .45f, .30f, 0) * force * (r.timid() ? .75f : 1);
                down += tip * edge * (HOOKED * hook + CLOSED * tug) - TUG * tug * end * (1 - tip);
                // It lands down the wrist and claws back toward the hand, pull by pull; what the first pull left the second one takes.
                float land = more ? .7f : 1, pulled = StruggleLimbs.smooth((since - SqueezeStruggle.Rhythm.ANSWER - .4f * late + .06f) / .3f);
                float reached = REACHED * (.7f + .5f * r.chance(b.number(), 90 + i / 2)) * force;
                if (more || since > .05f) aside -= reached * (more ? StruggleLimbs.smooth(since / PASSED) * (1 - open) : StruggleLimbs.smooth((since - (hung ? .13f : .05f)) / (hung ? .2f : .16f)) * (1 - open)) * (land - (more ? 1.15f : .8f) * pulled) * end;
                if (last) thrown += FLUNG * force * end * line(since - HOLD - .3f * late, 0, 0, .14f, 1, .36f, 0);
            }
            down = Math.clamp(down, 0, 165);
            if (k == 0) {
                // The strike comes to the root last and lifts it a little.
                float lift = 0;
                for (int i = 0; i < b.at().length; i++) lift += b.size()[i] * hard * (keeps(i) ? .5f : 1) * line((clock - b.at()[i]) / pace - StruggleLimbs.WAVE - .03f, 0, 0, .09f, 1, .3f, 0);
                way.set(entry).sub(drawn);
                if (!hung) way.fma(LIFT * lift, up).fma(LIFT * lift, out);
                else leans(cloth);
            } else {
                if (hung) aside = beside(k, down, aside, cloth);
                float lies = down - (cloth == null ? Math.min(thrown, down + 75) : rises(k, down, Math.min(thrown, down + (slaps == null ? 60 : 75)), aside, cloth, hung)), straight = straight(k);
                point(Math.clamp(lies, straight - TURNED, straight + TURNED), aside);
            }
            if (swung != null) way.normalize().lerp(head.transformDirection(swung[k].transform(piece[k], spare)).normalize(), 1 - on[k]);
            step(k, arm, head, squeeze, frame);
        }
    }
    /** The beats {@code slaps} on the arm; how far each piece has come onto them ({@code on}) out of the swing {@code swung} that brings it there, and how firm (0..1) the arm is to it. */
    void beat(SqueezeStruggle.Rhythm r, StruggleLimbs.ArmBox arm, Matrix4f head, SqueezeDeform.State squeeze, SqueezeDeform.Frame frame, HangingCloth.Near cloth, boolean hung, float[] slaps,
            Quaternionf[] swung, float[] on, float firm) {
        this.swung = swung; this.on = on; this.firm = firm;
        lay(r, arm, head, squeeze, frame, cloth, hung, slaps);
        this.swung = null;
        this.firm = 1;
    }
    /** Turns the first piece ({@link #way}) from where it hangs toward where it is to go only as far as the cloth beside it stays as far off as it was, or far enough. */
    private void leans(HangingCloth.Near cloth) {
        float length = piece[0].length(), need = 0, before = 0;
        home.transformDirection(way).normalize(length);
        bound(0, length);
        // Never all the way: its blocks stand off to every side.
        base.set(way).lerp(piece[0], cloth.fastened == null ? .6f : .2f);
        for (int i = 0; i <= LEANS; i++) {
            float near = cloth.distance(end.set(root).add(way.set(piece[0]).lerp(base, i / (float) LEANS).normalize(length)));
            if (i == 0) need = Math.min(PRESSED * wide[0], near);
            else if (near < need) {
                way.set(piece[0]).lerp(base, (i - (need - near) / (before - near)) / LEANS).normalize(length);
                break;
            }
            before = near;
        }
        home.invert(carried).transformDirection(way);
    }

    /** How many degrees down from outward piece {@code k} points while its joint does not bend. */
    private float straight(int k) {
        home.invert(carried).transformDirection(limb.turned[k - 1].transform(piece[k], spare));
        float down = (float) Math.toDegrees(Math.atan2(-spare.dot(up), spare.dot(out)));
        return down < -135 ? down + 360 : down;
    }
    /** {@link #way} at so many degrees down from outward, and to the side along the arm. */
    private void point(float down, float aside) {
        float lie = (float) Math.toRadians(down), lean = (float) Math.toRadians(aside);
        way.zero().fma((float) Math.cos(lie) * (float) Math.cos(lean), out).fma(-(float) Math.sin(lie), up).fma((float) Math.cos(lie) * (float) Math.sin(lean), along);
    }
    /**
     * How far along the hand piece {@code k} lies beside a hem or a rim: near to where it wants to, but where there is room under the cloth. Every way is weighed
     * against every other, so that it glides from one to the next and never jumps.
     */
    private float beside(int k, float down, float aside, HangingCloth.Near cloth) {
        float need = CLOTH * wide[k], sum = 0, all = 0, least = Float.MAX_VALUE;
        var cost = new float[WAYS];
        for (int i = 0; i < WAYS; i++) {
            float way = aside + (i - WAYS / 2) * RAISED * 1.5f, off = (way - aside) / 70, close = Math.max(0, 1 - near(k, down, way, cloth) / need);
            cost[i] = Math.abs(way) > 100 ? Float.MAX_VALUE : off * off + 9 * close * close;
            least = Math.min(least, cost[i]);
        }
        for (int i = 0; i < WAYS; i++) {
            float weight = (float) Math.exp((least - cost[i]) / .08f);
            sum += weight * (aside + (i - WAYS / 2) * RAISED * 1.5f);
            all += weight;
        }
        return sum / all;
    }
    /** How near the cloth piece {@code k} comes lying so. */
    private float near(int k, float down, float aside, HangingCloth.Near cloth) {
        point(down, aside);
        home.transformDirection(way).normalize(piece[k].length());
        return Math.min(cloth.distance(end.set(at).fma(.5f, way)), cloth.distance(end.set(at).add(way)));
    }
    /** The same from where hard headwear is drawn: that keeps its shape while the hair bulges with her. */
    private float stiff(HangingCloth.Near cloth) { return Math.min(drawn(cloth, end.set(at).fma(.5f, way)), drawn(cloth, end.set(at).add(way))); }
    private float drawn(HangingCloth.Near cloth, Vector3f p) { return cloth.distance(home.transformPosition(squeeze.warp(frame, head.transformPosition(p)).sub(shifted))); }
    /** How much of the throw the headwear over it leaves piece {@code k}: raised from where it lies until it comes to the cloth, so that it never gets to the other side. */
    private float rises(int k, float down, float thrown, float aside, HangingCloth.Near cloth, boolean hung) {
        float need = (!hung ? BRIM : cloth.fastened == null ? 1.15f * THROW : THROW) * wide[k], before = near(k, down, aside, cloth), rises = 0, free = 1;
        if (hung && cloth.fastened != null) before = Math.min(before, stiff(cloth) + .07f * wide[k]);
        for (float up = 0; up < thrown && free > .01f; up += RAISED) {
            float step = Math.min(RAISED, thrown - up), near = near(k, down - up - step, aside, cloth);
            if (hung && cloth.fastened != null) near = Math.min(near, stiff(cloth) + .07f * wide[k]);
            // Once it comes as near as it may, and nearer still, it goes no further that way; along the cloth or off it it may. It slows into it, so that it never jumps.
            free *= 1 - Math.clamp((need - near) / CLOSE, 0, 1) * Math.clamp((before - near) / (.12f * step / RAISED), 0, 1);
            rises += free * step;
            before = near;
        }
        return rises;
    }
    private static float line(float x, float... keys) { return StruggleLimbs.line(x, keys); }

    /** Lays piece {@code k} from {@link #at} along {@link #way} (drawn space), on the arm, no joint bent like a hinge; its end is the next start. */
    private void step(int k, StruggleLimbs.ArmBox arm, Matrix4f head, SqueezeDeform.State squeeze, SqueezeDeform.Frame frame) {
        float length = piece[k].length();
        home.transformDirection(way).normalize(length);
        for (int pass = 0; pass < 4; pass++) {
            bound(k, length);
            end.set(at).add(way);
            if (k == 0) break;
            squeeze.warp(frame, head.transformPosition(end, drawn));
            if (!outside(arm, OFF * thick[k])) break;
            unwarp(squeeze, frame);
            home.transformPosition(drawn, end);
            way.set(end).sub(at).normalize(length);
        }
        // And off the cheek beside it, with its end and with its middle.
        for (int half = 2; half > (k == 0 ? 1 : 0); half--) {
            float close = (float) skin.applyAsDouble(end.set(at).fma(half / 2f, way)), deep = (k == 0 ? ROOTED : CHEEK) * thick[k] - close;
            if (deep > 0) way.fma(deep, SideStrands.off(skin, end, close, spare)).normalize(length);
        }
        if (over != null && k > 0) {
            // Where the head comes down on it the hand gives nothing and the rim neither: it is pressed flat between them, rather into the hand it lies on.
            float need = (over.fastened == null && k < 3 ? 1.15f : 1) * PRESSED * wide[k], near = over.distance(end.set(at).add(way));
            if (near < need) way.fma(near - need, home.transformDirection(up, spare).normalize()).normalize(length);
        }
        bound(k, length);
        at.add(way);
        // On from the joint above by the shortest way, so that nothing twists about its own length.
        var above = k == 0 ? turn.identity() : turn.set(limb.turned[k - 1]);
        limb.turned[k].rotationTo(above.transform(piece[k], spare).normalize(), way.normalize(end)).mul(above);
    }
    /** Keeps the root near hanging and every joint within what one bends. */
    private void bound(int k, float length) {
        var above = k == 0 ? spare.set(piece[0]) : limb.turned[k - 1].transform(piece[k], spare);
        float most = (float) Math.toRadians(k == 0 ? StruggleLimbs.ROOT : k < 3 ? FOLD : StruggleLimbs.JOINT), angle = above.angle(way);
        if (angle <= most) return;
        above.normalize();
        way.normalize();
        turn.identity().slerp(new Quaternionf().rotationTo(above, way), most / angle).transform(above, way).normalize(length);
    }
    /** Moves {@link #drawn} out to {@code off} from the surface of the arm, over its back or past its far edge; whether it had to. */
    private boolean outside(StruggleLimbs.ArmBox arm, float off) {
        spare.set(drawn).sub(arm.origin());
        float x = spare.dot(out), y = spare.dot(up), z = spare.dot(along);
        float dx = Math.max(0, x - halfOut), dy = Math.max(0, y - halfUp), dz = (1 - past) * Math.max(0, z - reach), far = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        // Past its inner side it hangs between the hand and the cheek, and slides off the edge there; under it nothing is in the way.
        // Rooted past the finger tips it is led back onto the hand and does not fall off in front of it, now so and now so.
        float on = firm * Math.clamp((x + halfOut) / EDGE, 0, 1) * (1 - past * StruggleLimbs.smooth((z - reach - TIPS) / TIPS));
        if (far >= off || on == 0 || y < -halfUp - off || z < 0) return false;
        if (far == 0) {
            float over = halfUp - y, past = halfOut - x;
            // What swings up from below it comes onto it little by little.
            if (over <= past) drawn.fma(on * StruggleLimbs.smooth((y + halfUp + off) / (halfUp + off)) * (over + off), up); else drawn.fma(past + off, out);
        } else drawn.fma(on * (off - far) * dx / far, out).fma(on * (off - far) * dy / far, up).fma(on * (off - far) * dz / far, along);
        return true;
    }
    /** Lifts a strand that is turned already ({@link StruggleLimbs.Limb#turned}) out of the arm, wherever on its way over it it is. */
    void clear(StruggleLimbs.ArmBox arm, Matrix4f head, SqueezeDeform.State squeeze, SqueezeDeform.Frame frame) {
        axes(arm);
        head.invert(home);
        at.set(root);
        for (int k = 0; k < piece.length; k++) {
            limb.turned[k].transform(piece[k], way);
            head.transformDirection(way);
            step(k, arm, head, squeeze, frame);
        }
    }
    /** The point of the body that the squeeze draws at {@link #drawn}. */
    private void unwarp(SqueezeDeform.State squeeze, SqueezeDeform.Frame frame) {
        base.set(drawn);
        for (int i = 0; i < 8; i++) { squeeze.warp(frame, spare.set(base)); base.add(drawn.x - spare.x, drawn.y - spare.y, drawn.z - spare.z); }
        drawn.set(base);
    }
}
