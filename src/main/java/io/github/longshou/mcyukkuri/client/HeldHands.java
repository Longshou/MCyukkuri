package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.interaction.HandArmMath;
import io.github.longshou.mcyukkuri.pose.HandTouch;
import io.github.longshou.mcyukkuri.pose.HoldFit;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import io.github.longshou.mcyukkuri.pose.StruggleLimbs;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * The hands that hold a body right now, laid on what is drawn of it and of what it wears ({@link HoldFit}): the body's own drawing calls {@link #meet}, the
 * player's drawing takes its arms from there in the first and the third person, and the body's strands hang over the same arms.
 */
final class HeldHands {
    /** The share of its way a hand makes per tick to a place that has changed, or down to a surface that sank away; up it goes at once. */
    private static final float SETTLE = .35f;
    /** An arm of the player model only turns, it does not roll its flat side to the skin: seen from outside it takes this much more room. */
    private static final float ROLLS = 1.2f;

    /** One hand on the body. Places are relative to the camera at the frame they were drawn. */
    private static final class Hand {
        private HoldFit.Place place, goal;
        private float rise = Float.NaN;
        private Vector3f tip;
        private Matrix3f turn;
        private StruggleLimbs.ArmBox box;
    }
    private static final class Hold {
        final int body;
        final Hand[] hands = {new Hand(), new Hand()};
        boolean two;
        int drawn;
        double metAt = Double.NaN;
        Vec3 camera = Vec3.ZERO;
        Hold(int body) { this.body = body; }
    }
    /** An arm as it is laid: the middle of its end relative to the camera, and its frame (+Y runs to the hand). */
    record Laid(Vector3f tip, Matrix3f turn) {}

    private static final Map<Integer, Hold> HOLDS = new HashMap<>();

    private HeldHands() {}

    static void clear() { HOLDS.clear(); }

    private static AbstractClientPlayer holder(YukkuriView body) {
        String contact = body.contactPose();
        return (contact.equals("LIFT") || contact.equals("GRIP")) && body.level().getEntity(body.contactOperator()) instanceof AbstractClientPlayer player ? player : null;
    }
    static boolean holds(YukkuriView body) { return holder(body) != null; }

    private static double now(float partial) { return Minecraft.getInstance().level.getGameTime() + (double) partial; }
    private static Hold fresh(int player, double now) {
        var hold = HOLDS.get(player);
        return hold != null && Math.abs(now - hold.metAt) < 2 ? hold : null;
    }

    /** The arm of this side as laid in this frame or the one before, or null. */
    static Laid laid(Player player, boolean right, float partial) {
        var hold = fresh(player.getId(), now(partial));
        if (hold == null) return null;
        var hand = hold.hands[right ? 1 : 0];
        if (hand.tip == null || !hold.two && right != (player.getMainArm() == HumanoidArm.RIGHT)) return null;
        return new Laid(new Vector3f(hand.tip), new Matrix3f(hand.turn));
    }
    /** The same end of the arm in the world. */
    static Vec3 world(Player player, boolean right, float partial) {
        var laid = laid(player, right, partial);
        return laid == null ? null : HOLDS.get(player.getId()).camera.add(laid.tip.x, laid.tip.y, laid.tip.z);
    }

    /** The arms as last laid, in the body's drawn model units. */
    static List<StruggleLimbs.ArmBox> arms(YukkuriView body) {
        var hold = fresh(body.contactOperator(), now(0));
        if (hold == null || hold.body != body.getId()) return List.of();
        var out = new ArrayList<StruggleLimbs.ArmBox>(2);
        for (var hand : hold.hands) if (hand.box != null) out.add(hand.box);
        return out;
    }

    /**
     * Lays the holder's hands on the body just drawn: {@code skin} is the first part of {@code all}, the skin with what is worn; both and {@code frame} are
     * relative to the camera, {@code model} takes model units there; {@code covered} is where a strand comes out from under what it wears
     * ({@link StruggleLimbs#covered}), or null.
     */
    static void meet(YukkuriView body, HandTouch.Surface skin, HandTouch.Surface all, HandTouch.Frame frame, Matrix4f model, Vector4f covered, float partial) {
        var player = holder(body);
        if (skin.count() == 0) return;
        var mc = Minecraft.getInstance();
        double now = now(partial);
        var hold = fresh(player.getId(), now);
        if (hold == null || hold.body != body.getId()) HOLDS.put(player.getId(), hold = new Hold(body.getId()));
        float scale = body.growthScale() * body.getScale();
        boolean mainRight = player.getMainArm() == HumanoidArm.RIGHT, own = player == mc.player && mc.options.getCameraType().isFirstPerson();
        hold.two = HandArmMath.twoHands(HandArmMath.Mode.HOLD, scale);
        var camera = mc.gameRenderer.getMainCamera();
        var eye = player.getEyePosition(partial).subtract(camera.getPosition()).toVector3f();
        float yaw = (own ? player.getViewYRot(partial) : Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot)) * Mth.DEG_TO_RAD;
        var right = new Vector3f(-Mth.cos(yaw), 0, -Mth.sin(yaw));
        var up = own ? camera.getUpVector() : new Vector3f(0, 1, 0);
        var ahead = own ? camera.getLookVector() : new Vector3f(-Mth.sin(yaw), 0, Mth.cos(yaw));
        // Its back is away from the one who holds it.
        var toBody = new Vector3f(frame.middle()).sub(eye);
        if (frame.back().dot(toBody) < 0) frame = new HandTouch.Frame(frame.middle(), frame.across(), frame.up(), new Vector3f(frame.back()).negate(), frame.halfWidth(), frame.halfHeight(), frame.halfDepth());
        boolean slim = player.getSkin().model() == PlayerSkin.Model.SLIM;
        float size = own ? 1 : HandArmMath.PLAYER_SCALE * ROLLS, thin = (slim ? HandArmMath.ARM_HALF_SLIM : HandArmMath.ARM_HALF) * size, thick = HandArmMath.ARM_HALF * size;
        // Between two hands the side of the arm lies on the skin, on one hand the inside of it.
        var limb = hold.two ? new HoldFit.Limb(thick, thin, HandArmMath.ARM_TIP_BLOCKS + .125f) : new HoldFit.Limb(thin, thick, HandArmMath.ARM_TIP_BLOCKS + .125f);
        var squeeze = SqueezeClient.state(body, partial);
        float low = HoldFit.low(squeeze.mode() == SqueezeDeform.Mode.GRIP ? squeeze.gripTotal() : squeeze.clampTotal());
        double ticks = Double.isNaN(hold.metAt) ? 40 : Math.clamp(now - hold.metAt, 0, 40);
        float share = 1 - (float) Math.pow(1 - SETTLE, ticks);
        var root = covered == null ? null : model.transformPosition(new Vector3f(covered.x, covered.y, covered.z));
        float room = covered == null ? 0 : covered.w * model.transformDirection(new Vector3f(0, 1, 0)).length();
        boolean changed = hold.drawn != all.count();
        hold.drawn = all.count();
        for (int i = 0; i < 2; i++) {
            var hand = hold.hands[i];
            boolean isRight = i == 1;
            if (!hold.two && isRight != mainRight) { hand.tip = null; hand.box = null; continue; }
            float arm = isRight ? 1 : -1, side = arm * right.dot(frame.across()) < 0 ? -1 : 1;
            var shoulder = new Vector3f(eye);
            if (!own) shoulder.fma(arm * HandArmMath.SHOULDER_X, right).add(0, HandArmMath.shoulderOffsetY(player.isCrouching()), 0);
            else if (hold.two) shoulder.fma(arm * .48f, right).fma(-.42f, up).fma(.08f, ahead);
            else {
                // It rises steeply from below, so that the face stays to be seen.
                var under = new Vector3f(frame.middle()).fma(-frame.halfHeight(), frame.up());
                shoulder.set(under).fma(arm * .3f - new Vector3f(under).sub(eye).dot(right), right).fma(-.54f, up);
            }
            if (hand.goal == null || changed) hand.goal = hold.two ? HoldFit.place(skin, all, frame, side, shoulder, limb, root, room) : HoldFit.Place.UNDER;
            hand.place = hand.place == null ? hand.goal : hand.place.toward(hand.goal, share);
            var rest = HoldFit.lay(all, frame, hand.place, low, side, shoulder, limb);
            float rise = Float.isNaN(hand.rise) || rest.rise() > hand.rise ? rest.rise() : hand.rise + (rest.rise() - hand.rise) * share;
            hand.rise = rise;
            hand.tip = rest.tip().fma(rise - rest.rise(), HoldFit.out(frame, hand.place, side));
            // The same face of the arm looks up as when it is not laid on anything: turned about itself, never rolling over on the way.
            var t = rest.turn();
            var x = t.getColumn(0, new Vector3f());
            var y = t.getColumn(1, new Vector3f());
            var z = t.getColumn(2, new Vector3f());
            if (hold.two) { x = z.mul(arm, new Vector3f()); x.cross(y, z); }
            else { x.negate(); z.negate(); }
            hand.turn = new Matrix3f(x, y, z);
            hand.box = box(hand, model, thin, thick);
        }
        hold.metAt = now;
        hold.camera = camera.getPosition();
    }

    private static StruggleLimbs.ArmBox box(Hand hand, Matrix4f model, float thin, float thick) {
        var home = model.invert(new Matrix4f());
        float units = home.transformDirection(new Vector3f(0, 1, 0)).length();
        var axes = new Vector3f[3];
        for (int i = 0; i < 3; i++) axes[i] = home.transformDirection(hand.turn.getColumn(i, new Vector3f())).normalize();
        var origin = home.transformPosition(new Vector3f(hand.tip).fma(-HandArmMath.ARM_TIP_BLOCKS, hand.turn.getColumn(1, new Vector3f())));
        return new StruggleLimbs.ArmBox(origin, new Matrix3f(axes[0], axes[1], axes[2]), thin * units, HandArmMath.ARM_TIP_BLOCKS * units, thick * units);
    }
}
