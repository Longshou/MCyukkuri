package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.interaction.HandArmMath;
import io.github.longshou.mcyukkuri.item.AccessoryItem;
import io.github.longshou.mcyukkuri.item.WashClothItem;
import io.github.longshou.mcyukkuri.life.Consumables;
import io.github.longshou.mcyukkuri.life.FoodTable;
import io.github.longshou.mcyukkuri.network.HandPayload;
import io.github.longshou.mcyukkuri.pose.HandTouch;
import io.github.longshou.mcyukkuri.pose.HandTouch.Kind;
import io.github.longshou.mcyukkuri.pose.HandTouch.Place;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix3f;
import org.joml.Vector3f;

/**
 * The hands that touch a body right now ({@link HandTouch}): a stroke, a wipe, a bite held out, a flick, a hat taken or set. The body's own drawing lays the
 * hand on what it has just drawn ({@link #meet}), the player's drawing takes the arm from there, and the body gives to it ({@link #lean}). For this player
 * the arm sets out on the click; what needs the hand at the body (food, cloth, finger, hat) is asked of the server once it is there.
 */
final class PetTouchClient {
    /** Farther than this (feet to feet) the hand does not get to a body, as for food and the cloth on the server. */
    private static final double REACH = 3;
    /** The arm rests this much off the skin; a cloth or a bite between them takes more. */
    private static final float SKIN = .002f, CLOTH = .03f, BITE = .17f;
    /** The share of its way down to the skin the hand makes per tick; up it goes at once, so that it never sinks in. */
    private static final float SETTLE = .35f;

    /** One hand on its way to, on or back from a body. Places are camera-relative at the frame they were drawn. */
    static final class Touch {
        final int body;
        final Kind kind;
        final boolean right;
        final ItemStack item;
        private double since;
        private float welcome;
        private Runnable act;
        /** Set out on this player's click, and the server has not said yet how the body takes it. */
        private boolean shown;
        private Place place;
        private HandTouch.From from;
        private float rise = Float.NaN, bend;
        private double metAt = Double.NaN;
        private Vector3f shoulder, tip, out;
        private Matrix3f turn;
        private Vec3 camera = Vec3.ZERO;

        private Touch(int body, Kind kind, boolean right, ItemStack item, double since, float welcome) {
            this.body = body;
            this.kind = kind;
            this.right = right;
            this.item = item;
            this.since = since;
            this.welcome = welcome;
        }

        float at(double now) { return (float) (now - since); }
        /** Whether the body has been drawn with the hand on it, this frame or the one before. */
        boolean met(double now) { return tip != null && now - metAt < 2; }
        float share(double now) { return HandTouch.share(kind, at(now)); }
        Vector3f shoulder() { return new Vector3f(shoulder); }
        /** The middle of the arm's end; on the way it swings a little wide of the body. */
        Vector3f tip(double now) {
            float share = share(now);
            return new Vector3f(tip).fma(.5f * (1 - share) * share, out);
        }
        Vector3f out() { return new Vector3f(out); }
        Matrix3f turn() { return new Matrix3f(turn); }
        float bend() { return bend; }
        Vec3 world(double now) {
            var at = tip(now);
            return camera.add(at.x, at.y, at.z);
        }
        /** The bite is in the hand until the body has taken it at the lips; one it does not want goes back with the hand. */
        ItemStack held(double now) {
            boolean given = at(now) >= kind.reach && (kind == Kind.DRESS || kind == Kind.FEED && !shown && welcome > 0);
            return given ? ItemStack.EMPTY : item;
        }
    }

    private static final Map<Integer, Touch> TOUCHES = new HashMap<>();

    private PetTouchClient() {}

    static void hook() {
        HandPayload.Touching.installClientReceiver(PetTouchClient::receive);
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, PetTouchClient::tick);
        // After the hand that holds, points or ends a command has taken the click it wants.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, false, InputEvent.InteractionKeyMappingTriggered.class, PetTouchClient::click);
    }

    /** This player's hand is on its way to something it will only do when it gets there. */
    static boolean onItsWay() {
        var touch = of(Minecraft.getInstance().player);
        return touch != null && touch.act != null;
    }

    static double now(float partial) { return Minecraft.getInstance().level.getGameTime() + (double) partial; }

    static Touch of(Player player) { return TOUCHES.get(player.getId()); }

    private static Touch on(YukkuriView body) {
        if (TOUCHES.isEmpty()) return null;
        for (var touch : TOUCHES.values()) if (touch.body == body.getId()) return touch;
        return null;
    }

    private static void receive(HandPayload.Touching payload) {
        var level = Minecraft.getInstance().level;
        // Struck or unhatted from farther off than an arm reaches: no hand is seen on it.
        if (level == null || !(level.getEntity(payload.playerId()) instanceof Player player) || !(level.getEntity(payload.bodyId()) instanceof YukkuriEntity body)
                || player.distanceTo(body) > REACH + .5 || payload.kind() == Kind.FEED && turnedAway(body, player)) return;
        var touch = of(player);
        if (touch != null && touch.shown && touch.body == payload.bodyId() && touch.kind == payload.kind()) {
            // The hand is there already: this is only how the body takes it.
            touch.welcome = payload.welcome();
            touch.shown = false;
            return;
        }
        touch = begin(player, payload.bodyId(), payload.kind(), payload.held());
        touch.welcome = payload.welcome();
        // What the server tells of has happened: another player's hand is seen just as it lands.
        if (payload.kind().actsOnContact()) touch.since = Math.min(touch.since, now(0) - payload.kind().reach + 3);
    }

    /** The hand goes there from where it is: one still on its way back from the last touch turns round. */
    private static Touch begin(Player player, int body, Kind kind, ItemStack item) {
        var last = of(player);
        double now = now(0), since = now;
        if (last != null && last.body == body) {
            float share = last.share(now);
            for (int t = 0; t < kind.reach && HandTouch.share(kind, t) < share; t++) since = now - t;
        }
        boolean main = !item.isEmpty() || player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty();
        // In one hand it is held by the main one: the other strokes it.
        var pose = PlayerHandPoseClient.poseOf(player);
        if (pose.bodyId() >= 0 && !HandArmMath.twoHands(pose.mode(), pose.worldScale())) main = false;
        var touch = new Touch(body, kind, main == (player.getMainArm() == HumanoidArm.RIGHT), item, since, 0);
        if (last != null && last.body == body && last.kind == kind) {
            touch.place = last.place;
            touch.from = last.from;
            touch.bend = last.bend;
            touch.rise = last.rise;
        }
        TOUCHES.put(player.getId(), touch);
        return touch;
    }

    /** This player's hand sets out to a body in reach, and asks {@code act} of the server when it is there; false when it cannot get there. */
    static boolean reach(YukkuriEntity body, Kind kind, ItemStack item, Runnable act) {
        var player = Minecraft.getInstance().player;
        if (player.distanceTo(body) > REACH || kind == Kind.FEED && turnedAway(body, player)) return false;
        var touch = begin(player, body.getId(), kind, item.copyWithCount(1));
        touch.act = act;
        touch.shown = true;
        return true;
    }

    /** Its lips are on the other side of it: a bite is not carried round it, it has to turn for it. */
    private static boolean turnedAway(YukkuriEntity body, Player player) {
        return Vec3.directionFromRotation(0, body.yBodyRot).dot(player.position().subtract(body.position()).multiply(1, 0, 1).normalize()) < .3;
    }

    private static Kind kindOf(ItemStack stack, YukkuriEntity body) {
        if (stack.getItem() instanceof WashClothItem) return WashClothItem.water(stack) > 0 ? Kind.WIPE : null;
        // Crouching it is hung up over the body, not set on it.
        if (stack.getItem() instanceof AccessoryItem) return Minecraft.getInstance().player.isSecondaryUseActive() ? null : Kind.DRESS;
        return FoodTable.feedableTo(stack, body) || Consumables.oral(stack) ? Kind.FEED : null;
    }

    private static void click(InputEvent.InteractionKeyMappingTriggered event) {
        var mc = Minecraft.getInstance();
        if (event.isCanceled() || !event.isUseItem() || event.getHand() != InteractionHand.MAIN_HAND || mc.player == null
                || !(mc.hitResult instanceof EntityHitResult hit) || !(hit.getEntity() instanceof YukkuriEntity body)) return;
        var stack = mc.player.getMainHandItem();
        var kind = stack.isEmpty() ? null : kindOf(stack, body);
        if (kind == null) return;
        var busy = of(mc.player);
        if (busy == null || busy.act == null && busy.at(now(0)) >= busy.kind.reach + busy.kind.stay) {
            var player = mc.player;
            var item = stack.getItem();
            if (!reach(body, kind, stack, () -> {
                if (player.getMainHandItem().is(item)) mc.gameMode.interact(player, body, InteractionHand.MAIN_HAND);
            })) return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    private static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) {
            TOUCHES.clear();
            return;
        }
        double now = now(0);
        TOUCHES.entrySet().removeIf(entry -> entry.getValue().at(now) > HandTouch.lasts(entry.getValue().kind)
                || !(mc.level.getEntity(entry.getKey()) instanceof Player) || !(mc.level.getEntity(entry.getValue().body) instanceof YukkuriEntity));
        for (var entry : TOUCHES.entrySet()) {
            var touch = entry.getValue();
            var player = (Player) mc.level.getEntity(entry.getKey());
            var body = (YukkuriEntity) mc.level.getEntity(touch.body);
            float leaves = touch.kind.reach + touch.kind.stay;
            // It hopped off, fled or was let go: the hand does not follow through the air.
            if (touch.at(now) < leaves && player.distanceTo(body) > REACH + 1) touch.since = now - leaves;
            if (touch.act != null && touch.at(now) >= touch.kind.reach) {
                var act = touch.act;
                touch.act = null;
                act.run();
            }
        }
    }

    /** The body gives to the hand on it; on the ground its feet stay where they are. */
    static void lean(YukkuriView body, float partial, PoseStack pose) {
        var touch = on(body);
        if (touch == null || touch.from == null) return;
        var lean = HandTouch.lean(touch.kind, touch.place, touch.from, touch.welcome, touch.at(now(partial)));
        if (!lean.still()) pose.mulPose(lean.matrix());
    }

    /** Whether this body has to say where a hand rests on it once it is drawn. */
    static boolean touched(YukkuriView body) { return on(body) != null; }

    /** Which part of the body as drawn the hand is laid on. */
    static boolean ornament(YukkuriView body) { return on(body).kind == Kind.DRESS; }

    /** Lays the hand on the body just drawn: {@code surface} and {@code frame} are camera-relative; {@code mark} are its lips, or the middle of its ornament. */
    static void meet(YukkuriView body, HandTouch.Surface surface, HandTouch.Frame frame, Vector3f mark, float partial) {
        var mc = Minecraft.getInstance();
        var touch = on(body);
        if (!(playerOf(touch) instanceof AbstractClientPlayer player) || surface.count() == 0) return;
        double now = now(partial);
        float t = touch.at(now), arm = touch.right ? 1 : -1;
        if (t > touch.kind.total()) return;
        var camera = mc.gameRenderer.getMainCamera().getPosition();
        boolean own = player == mc.player && mc.options.getCameraType().isFirstPerson();
        float yaw = (own ? player.getViewYRot(partial) : Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot)) * Mth.DEG_TO_RAD;
        var right = new Vector3f(-Mth.cos(yaw), 0, -Mth.sin(yaw));
        var ahead = new Vector3f(-Mth.sin(yaw), 0, Mth.cos(yaw));
        if (touch.place == null) {
            touch.place = switch (touch.kind) {
                case STROKE -> HandTouch.strokePlace(surface, frame, HandArmMath.ARM_HALF);
                case WIPE -> Place.CHEEK;
                case FEED -> Place.MOUTH;
                case FLICK -> Place.BROW;
                case DRESS -> Place.BRIM;
            };
        }
        var eye = player.getEyePosition(partial).subtract(camera);
        var way = new Vector3f((float) eye.x, 0, (float) eye.z).sub(frame.middle().x, 0, frame.middle().z).normalize();
        touch.from = HandTouch.From.of(arm * right.dot(frame.across()), -arm * right.dot(frame.back()), way.dot(frame.across()), -way.dot(frame.back()));
        boolean slim = player.getSkin().model() == PlayerSkin.Model.SLIM;
        float halfX = slim ? HandArmMath.ARM_HALF_SLIM : HandArmMath.ARM_HALF, halfZ = HandArmMath.ARM_HALF;
        float pad = touch.kind == Kind.WIPE ? CLOTH : touch.kind == Kind.FEED ? t < touch.kind.reach ? BITE : BITE * .5f : SKIN;
        var spot = HandTouch.spot(touch.kind, touch.place, touch.from, t, frame, mark);
        var shoulder = new Vector3f((float) eye.x, (float) eye.y, (float) eye.z);
        if (own) {
            var view = mc.gameRenderer.getMainCamera();
            var from = HandTouch.shoulder(touch.place, new Vector3f(frame.middle()).sub(shoulder).dot(view.getLookVector()));
            shoulder.fma(-arm * from.x, view.getLeftVector()).fma(from.y, view.getUpVector()).fma(from.z, view.getLookVector());
        } else {
            var stands = player.getPosition(partial).subtract(camera);
            var at = new Vector3f((float) stands.x, (float) stands.y, (float) stands.z);
            if (touch.bend == 0) touch.bend = HandArmMath.bendTo(new Vector3f(spot.at()).sub(at).dot(ahead), spot.at().y - at.y);
            var joint = HandArmMath.bentShoulder(touch.bend, touch.right);
            shoulder.set(at).fma(joint.x(), right).add(0, joint.y(), 0).fma(joint.z(), ahead);
        }
        var rest = HandTouch.rest(surface, spot, shoulder, halfX, halfZ, pad);
        double ticks = Double.isNaN(touch.metAt) ? 40 : Math.clamp(now - touch.metAt, 0, 40);
        touch.rise = Float.isNaN(touch.rise) || rest.rise() > touch.rise ? rest.rise() : touch.rise + (rest.rise() - touch.rise) * (1 - (float) Math.pow(1 - SETTLE, ticks));
        touch.shoulder = shoulder;
        touch.out = spot.out();
        touch.tip = new Vector3f(spot.at()).fma(touch.rise, spot.out());
        touch.turn = rest.turn();
        touch.camera = camera;
        touch.metAt = now;
    }

    private static Player playerOf(Touch touch) {
        for (var entry : TOUCHES.entrySet())
            if (entry.getValue() == touch) return Minecraft.getInstance().level.getEntity(entry.getKey()) instanceof Player player ? player : null;
        return null;
    }
}
