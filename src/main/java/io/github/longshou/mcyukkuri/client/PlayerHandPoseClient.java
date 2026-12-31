package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.interaction.HandArmMath;
import io.github.longshou.mcyukkuri.network.HandPayload;
import io.github.longshou.mcyukkuri.pose.ClothDrape;
import io.github.longshou.mcyukkuri.pose.HandTouch;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Client-side tracking and rendering of vanilla player arms (no fingers) while holding, squeezing or pointing at a yukkuri, in both first
 * and third person. First person hooks {@link RenderHandEvent} (no mixin, vanilla flushes the batch and draws any unposed hand); third
 * person uses the single {@code PlayerModelHandMixin} tail inject because {@code setupAnim} runs after {@code RenderPlayerEvent.Pre}.
 * No arm jumps: it swings from where vanilla holds it into its pose, from one pose into the next and back again.
 */
public final class PlayerHandPoseClient {
    public record Pose(HandArmMath.Mode mode, int bodyId, float worldScale, float halfWidth, float halfHeight) {
        public static final Pose NONE = new Pose(HandArmMath.Mode.NONE, -1, 1f, 0f, 0f);
    }

    /** True while drawing first-person hands through {@link PlayerRenderer} so the third-person model mixin leaves arm angles zeroed. */
    public static boolean renderingFirstPerson;
    /** True while a first-person arm that holds a body is drawn where it is in the world. */
    static boolean holdsInWorld;

    private static final Set<Integer> TRACKED_YUKKURI = new HashSet<>();
    private static final Map<Integer, Pose> HELD = new HashMap<>();
    private static final Map<Integer, Integer> POINTING = new HashMap<>();
    /** The game time until which a player's arm waves. */
    private static final Map<Integer, Long> WAVING = new HashMap<>();
    /** The share of the way to its pose an arm has made after one tick (it closes in on it, quick first and slow at the end). */
    private static final float SWING = .5f;
    /** Ticks in which the hands get from the player's side to a body they take up. */
    private static final float TAKE_HOLD = 4;
    /** A body this far (blocks) from where it is held is reached for with the whole arm: it is only coming up, or going down. */
    private static final float COMING = .5f;
    /** How far back the free arm goes to the knee, as a share of the bend. */
    private static final float KNEE = .7f;

    /** One arm of the first person on its way: where its shoulder end is and how it is turned, in camera space. */
    private static final class Swinging {
        private final Vector3f pivot = new Vector3f();
        private final Quaternionf turn = new Quaternionf();
        /** How much longer than itself the arm is drawn: the body the hand touches stands farther off than the drawn arm is long. */
        private float stretch = 1;
        private boolean away;

        /** Turns the arm about its shoulder until its hand is there, as long as it has to be for that. */
        private void to(Vector3f tip) {
            var along = tip.sub(pivot, new Vector3f());
            stretch = along.length() / HandArmMath.ARM_TIP_BLOCKS;
            turn.premul(new Quaternionf().rotationTo(turn.transform(new Vector3f(0, 1, 0)), along.normalize()));
        }
    }
    private static final Swinging[] ARMS = {new Swinging(), new Swinging()};
    private static HandArmMath.Mode firstMode = HandArmMath.Mode.NONE;
    /** Since when the arms have this mode, when they were drawn last and how many ticks went by since. */
    private static float firstSince, drawnAt, step;
    /** Ticks a body has to come up; then the hand goes under it, even if something keeps the body short of its place (a fence between). */
    private static final float COMES_UP = 10, GOES_UNDER = 5;
    /** How far the hand is under a body it took from beside. */
    private static float under;

    /** How far another player's arms have come into the pose they were last given. */
    private static final class Raised {
        private HandArmMath.ThirdPerson pose = HandArmMath.ThirdPerson.NONE;
        private float share, at;
    }
    private static final Map<Integer, Raised> RAISED = new HashMap<>();
    private static float lastWorldFov = 70f, lastHandFov = 70f;

    private PlayerHandPoseClient() {}

    static void hook(IEventBus modBus) {
        HandPayload.Pointing.installClientReceiver(PlayerHandPoseClient::receivePointing);
        PetTouchClient.hook();
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, PlayerHandPoseClient::join);
        NeoForge.EVENT_BUS.addListener(EntityLeaveLevelEvent.class, PlayerHandPoseClient::leave);
        NeoForge.EVENT_BUS.addListener(LevelEvent.Unload.class, PlayerHandPoseClient::unload);
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, PlayerHandPoseClient::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, ViewportEvent.ComputeFov.class, PlayerHandPoseClient::captureFov);
        NeoForge.EVENT_BUS.addListener(RenderHandEvent.class, PlayerHandPoseClient::renderFirstPersonHand);
        NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, PlayerHandPoseClient::renderHeldArmsInWorld);
        NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, PlayerHandPoseClient::renderCloths);
    }

    private static void captureFov(ViewportEvent.ComputeFov event) {
        if (event.usedConfiguredFov()) lastWorldFov = (float) event.getFOV();
        else lastHandFov = (float) event.getFOV();
    }

    private static void receivePointing(HandPayload.Pointing payload) {
        switch (payload.gesture()) {
            case POINT -> POINTING.put(payload.playerId(), payload.petId());
            case NONE -> POINTING.remove(payload.playerId());
            case BECKON -> {
                var level = Minecraft.getInstance().level;
                if (level != null) WAVING.put(payload.playerId(), level.getGameTime() + HandArmMath.WAVE_TICKS);
            }
        }
    }

    private static void join(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide && event.getEntity() instanceof YukkuriEntity y) TRACKED_YUKKURI.add(y.getId());
    }

    private static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide) return;
        int id = event.getEntity().getId();
        TRACKED_YUKKURI.remove(id);
        POINTING.remove(id);
        WAVING.remove(id);
        RAISED.remove(id);
        POINTING.values().removeIf(petId -> petId == id);
        HELD.values().removeIf(pose -> pose.bodyId == id);
    }

    private static void unload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        TRACKED_YUKKURI.clear();
        HELD.clear();
        POINTING.clear();
        WAVING.clear();
        RAISED.clear();
        HeldHands.clear();
    }

    private static void tick(ClientTickEvent.Post event) {
        var level = Minecraft.getInstance().level;
        HELD.clear();
        if (level == null) {
            TRACKED_YUKKURI.clear();
            POINTING.clear();
            WAVING.clear();
            RAISED.clear();
            return;
        }
        WAVING.values().removeIf(until -> until <= level.getGameTime());
        var it = TRACKED_YUKKURI.iterator();
        while (it.hasNext()) {
            int id = it.next();
            if (!(level.getEntity(id) instanceof YukkuriEntity y) || !y.isAlive()) {
                it.remove();
                continue;
            }
            int op = y.contactOperator();
            if (op < 0) continue;
            String contact = y.contactPose();
            var mode = contact.equals("GRIP") ? HandArmMath.Mode.SQUEEZE : contact.equals("LIFT") ? HandArmMath.Mode.HOLD : HandArmMath.Mode.NONE;
            if (mode == HandArmMath.Mode.NONE) continue;
            float kg = y.keptGrip(), kc = y.keptClamp();
            float kx = Math.max(SqueezeDeform.axisScaleX(kg, kc), SqueezeDeform.axisScaleZ(kg, kc));
            float ky = SqueezeDeform.axisScaleY(kg, kc);
            HELD.put(op, new Pose(mode, id, y.growthScale() * y.getScale(),
                    y.getBbWidth() * 0.5f / Math.max(0.25f, kx),
                    y.getBbHeight() * 0.5f / Math.max(0.25f, ky)));
        }
    }

    public static Pose poseOf(Player player) {
        var held = HELD.get(player.getId());
        if (held != null) return held;
        if (WAVING.containsKey(player.getId())) return new Pose(HandArmMath.Mode.BECKON, -1, 1f, 0f, 0f);
        var pointPet = POINTING.get(player.getId());
        if (pointPet != null) return new Pose(HandArmMath.Mode.POINT, pointPet, 1f, 0f, 0f);
        return Pose.NONE;
    }

    public static void applyThirdPerson(Player player, HumanoidModel<?> model, ModelPart rightSleeve, ModelPart leftSleeve,
            float netHeadYawDeg, float headPitchDeg, float ageInTicks) {
        // The one model draws every player: what a reaching one did to it ends here.
        model.rightArm.yScale = model.leftArm.yScale = rightSleeve.yScale = leftSleeve.yScale = 1;
        model.head.z = model.hat.z = model.body.z = 0;
        if (renderingFirstPerson) return;
        if (player.isSwimming() || player.isVisuallyCrawling() || player.isFallFlying() || player.isSleeping() || player.isAutoSpinAttack()) return;
        applyHold(player, model, rightSleeve, leftSleeve, netHeadYawDeg, headPitchDeg, ageInTicks);
        applyTouch(player, model, rightSleeve, leftSleeve, ageInTicks);
    }

    private static void applyHold(Player player, HumanoidModel<?> model, ModelPart rightSleeve, ModelPart leftSleeve,
            float netHeadYawDeg, float headPitchDeg, float ageInTicks) {
        var pose = poseOf(player);
        // Seen from outside the arms go down with the body only as far as they hold it.
        if (pose.bodyId >= 0 && player.level().getEntity(pose.bodyId) instanceof YukkuriEntity set && set.lowered()) pose = Pose.NONE;
        var raised = RAISED.get(player.getId());
        if (pose.mode == HandArmMath.Mode.NONE && raised == null) return;
        if (raised == null) {
            RAISED.put(player.getId(), raised = new Raised());
            raised.at = ageInTicks;
        }
        if (pose.mode != HandArmMath.Mode.NONE) {
            float partial = ageInTicks - (float) Math.floor(ageInTicks);
            float squeeze = 0f;
            if ((pose.mode == HandArmMath.Mode.HOLD || pose.mode == HandArmMath.Mode.SQUEEZE)
                    && player.level().getEntity(pose.bodyId) instanceof YukkuriEntity body) {
                var st = SqueezeClient.state(body, partial);
                squeeze = st.mode() == SqueezeDeform.Mode.GRIP ? st.gripTotal() : st.clampTotal();
            }
            raised.pose = HandArmMath.thirdPerson(pose.mode, pose.worldScale, pose.halfWidth, pose.halfHeight,
                    player.getMainArm() == HumanoidArm.LEFT, player.isCrouching(),
                    netHeadYawDeg * Mth.DEG_TO_RAD, headPitchDeg * Mth.DEG_TO_RAD, ageInTicks, squeeze);
        }
        if (pose.mode == HandArmMath.Mode.HOLD || pose.mode == HandArmMath.Mode.SQUEEZE) {
            var right = held(player, true, ageInTicks);
            var left = held(player, false, ageInTicks);
            if (right != null || left != null) {
                raised.pose = new HandArmMath.ThirdPerson(right == null ? HandArmMath.ArmAngles.OFF : HandArmMath.reaching(right), left == null ? HandArmMath.ArmAngles.OFF : HandArmMath.reaching(left));
                if (right != null) model.rightArm.yScale = Mth.lerp(raised.share, 1, HandArmMath.stretch(right));
                if (left != null) model.leftArm.yScale = Mth.lerp(raised.share, 1, HandArmMath.stretch(left));
            }
        }
        raised.share += ((pose.mode == HandArmMath.Mode.NONE ? 0 : 1) - raised.share) * closed(ageInTicks - raised.at);
        raised.at = ageInTicks;
        if (pose.mode == HandArmMath.Mode.NONE && raised.share < .02f) {
            RAISED.remove(player.getId());
            return;
        }
        turn(model.rightArm, rightSleeve, raised.pose.right(), raised.share);
        turn(model.leftArm, leftSleeve, raised.pose.left(), raised.share);
    }

    /** Where the hand that holds a body lies on it, from the shoulder of that arm (right, up, ahead of the trunk); null while nothing is laid. */
    private static HandArmMath.Vec held(Player player, boolean right, float ageInTicks) {
        float partial = ageInTicks - (float) Math.floor(ageInTicks);
        var hand = HeldHands.world(player, right, partial);
        if (hand == null) return null;
        var at = hand.subtract(player.getEyePosition(partial));
        float yaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot) * Mth.DEG_TO_RAD;
        return new HandArmMath.Vec((float) (-at.x * Mth.cos(yaw) - at.z * Mth.sin(yaw)) - (right ? HandArmMath.SHOULDER_X : -HandArmMath.SHOULDER_X),
                (float) at.y - HandArmMath.shoulderOffsetY(player.isCrouching()), (float) (-at.x * Mth.sin(yaw) + at.z * Mth.cos(yaw)));
    }

    /** The arm that touches a body reaches to where the hand lies on it; one who stands bends from the hips to get there. */
    private static void applyTouch(Player player, HumanoidModel<?> model, ModelPart rightSleeve, ModelPart leftSleeve, float ageInTicks) {
        var touch = PetTouchClient.of(player);
        float partial = ageInTicks - (float) Math.floor(ageInTicks);
        double now = PetTouchClient.now(partial);
        if (touch == null || !touch.met(now)) return;
        float share = touch.share(now), yaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot) * Mth.DEG_TO_RAD;
        boolean holds = poseOf(player).bodyId >= 0;
        float bend = holds ? 0 : touch.bend() * share;
        if (bend > 0) {
            float ahead = -12 * Mth.sin(bend), down = 12 - 12 * Mth.cos(bend);
            model.body.xRot = bend;
            model.body.z = ahead;
            model.body.y = model.head.y = down;
            model.head.z = ahead;
            for (var arm : new ModelPart[]{model.rightArm, model.leftArm}) {
                arm.y = 12 - 10 * Mth.cos(bend);
                arm.z = -10 * Mth.sin(bend);
            }
            model.hat.copyFrom(model.head);
            if (model instanceof PlayerModel<?> dressed) dressed.jacket.copyFrom(model.body);
        }
        var at = touch.world(now).subtract(player.getPosition(partial));
        var shoulder = HandArmMath.bentShoulder(bend, touch.right);
        var to = new HandArmMath.Vec((float) (-at.x * Mth.cos(yaw) - at.z * Mth.sin(yaw)) - shoulder.x(), (float) at.y - shoulder.y(),
                (float) (-at.x * Mth.sin(yaw) + at.z * Mth.cos(yaw)) - shoulder.z());
        var arm = touch.right ? model.rightArm : model.leftArm;
        arm.yScale = Mth.lerp(share, 1, HandArmMath.stretch(to));
        turn(arm, touch.right ? rightSleeve : leftSleeve, HandArmMath.reaching(to), share);
        if (bend > 0) {
            // The other hand goes to the knee, as when one bends down to something small.
            var other = touch.right ? model.leftArm : model.rightArm;
            other.xRot = Mth.lerp(share, other.xRot, KNEE * bend);
            (touch.right ? leftSleeve : rightSleeve).copyFrom(other);
        }
    }

    private static void turn(ModelPart arm, ModelPart sleeve, HandArmMath.ArmAngles to, float share) {
        if (!to.active()) return;
        arm.xRot = Mth.lerp(share, arm.xRot, to.xRot());
        arm.yRot = Mth.lerp(share, arm.yRot, to.yRot());
        arm.zRot = Mth.lerp(share, arm.zRot, to.zRot());
        sleeve.copyFrom(arm);
    }

    /** The share of what is left of its way an arm makes in this many ticks. */
    private static float closed(float ticks) { return ticks <= 0 ? 0 : 1 - (float) Math.pow(1 - SWING, ticks); }

    private static void renderFirstPersonHand(RenderHandEvent event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.level == null) return;
        var pose = poseOf(player);
        boolean heldInWorld = pose.mode == HandArmMath.Mode.HOLD || pose.mode == HandArmMath.Mode.SQUEEZE;
        boolean leftMain = player.getMainArm() == HumanoidArm.LEFT;
        boolean main = event.getHand() == InteractionHand.MAIN_HAND, right = main != leftMain;
        var arm = ARMS[right ? 1 : 0];
        float partialTick = event.getPartialTick(), time = mc.level.getGameTime() % 1_000_000 + partialTick;
        if (heldInWorld && mc.options.getCameraType().isFirstPerson() && !player.isSpectator()) {
            // Held/squeezed first-person arms draw in AFTER_ENTITIES so they share world FOV and real depth occlusion with the body.
            // The clock runs on meanwhile, so that they swing back from there once they let go.
            if (main) drawnAt = time;
            if (main && pose.mode != firstMode) {
                boolean bothInHand = firstMode == HandArmMath.Mode.HOLD || firstMode == HandArmMath.Mode.SQUEEZE;
                firstMode = pose.mode;
                if (!bothInHand) firstSince = time;
            }
            event.setCanceled(true);
            return;
        }
        if (main) {
            // The main hand is drawn first: it tells both how long the frame before is gone.
            step = time < drawnAt || time - drawnAt > 40 ? 40 : time - drawnAt;
            drawnAt = time;
            if (pose.mode != firstMode) {
                boolean bothInHand = (firstMode == HandArmMath.Mode.HOLD || firstMode == HandArmMath.Mode.SQUEEZE)
                        && (pose.mode == HandArmMath.Mode.HOLD || pose.mode == HandArmMath.Mode.SQUEEZE);
                firstMode = pose.mode;
                if (!bothInHand) firstSince = time;
            }
        }
        var touch = PetTouchClient.of(player);
        if (touch != null && touch.right == right && touch.met(mc.level.getGameTime() + (double) partialTick) && touch.share(mc.level.getGameTime() + (double) partialTick) > 0
                && mc.options.getCameraType().isFirstPerson()) {
            // The arm on a body is drawn in the world, where it meets what is drawn of the body.
            arm.away = true;
            event.setCanceled(true);
            return;
        }
        HandArmMath.FirstPersonArm goal = null;
        if (pose.mode != HandArmMath.Mode.NONE) {
            for (var each : HandArmMath.firstPerson(pose.mode, pose.worldScale, leftMain, handsAt(mc, pose, partialTick),
                    pose.halfWidth, pose.halfHeight, time, 0f)) if (each.right() == right) goal = each;
        }
        if (goal == null && !arm.away) return;
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        var stack = event.getItemStack();
        var rest = rest(right, main && stack.isEmpty(), event.getEquipProgress());
        if (!arm.away) {
            arm.pivot.set(rest.pivot);
            arm.turn.set(rest.turn);
            arm.away = true;
        }
        var pivot = goal == null ? rest.pivot : new Vector3f(goal.pivotX(), goal.pivotY(), goal.pivotZ());
        var turn = goal == null ? rest.turn : new Quaternionf().rotationTo(new Vector3f(0, 1, 0), new Vector3f(goal.dirX(), goal.dirY(), goal.dirZ()));
        float share = closed(step);
        arm.stretch += (1 - arm.stretch) * share;
        arm.pivot.lerp(pivot, share);
        arm.turn.slerp(turn, share);
        if (goal == null && arm.pivot.distance(pivot) < .015f) {
            arm.away = false;
            return;
        }
        event.setCanceled(true);
        boolean slim = player.getSkin().model() == PlayerSkin.Model.SLIM;
        var poseStack = event.getPoseStack();
        var buffer = event.getMultiBufferSource();
        int light = event.getPackedLight();
        drawArm(player, renderer, poseStack, buffer, light, right, slim, arm, stack);
    }

    /** Draws held/squeezed first-person arms in world space with real depth buffer and world FOV so hand and deformed body meet exactly. */
    private static void renderHeldArmsInWorld(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.level == null || player.isSpectator() || !mc.options.getCameraType().isFirstPerson()) return;
        var pose = poseOf(player);
        if (pose.mode != HandArmMath.Mode.HOLD && pose.mode != HandArmMath.Mode.SQUEEZE) {
            renderTouch(event, player, null);
            return;
        }
        if (!(mc.level.getEntity(pose.bodyId) instanceof YukkuriEntity body) || !body.isAlive()) return;
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var st = SqueezeClient.state(body, partialTick);
        float squeeze = st.mode() == SqueezeDeform.Mode.GRIP ? st.gripTotal() : st.clampTotal();
        boolean leftMain = player.getMainArm() == HumanoidArm.LEFT;
        boolean slim = player.getSkin().model() == PlayerSkin.Model.SLIM;
        float armHalfX = slim ? HandArmMath.ARM_HALF_SLIM : HandArmMath.ARM_HALF;
        float armHalfZ = HandArmMath.ARM_HALF;

        var camera = event.getCamera();
        var camPos = camera.getPosition();
        var camRot = camera.rotation();
        var invCam = new Quaternionf(camRot).conjugate();
        // Match YukkuriRenderer's exact drawn rest bounds, pivot, body yaw and LookUp.lean tilt so the arm meets the drawn skin.
        var model = YukkuriModel.get(body.assetId());
        float renderScale = body.growthScale() * body.getScale();
        float modelCenterY = model.bodyCenterY() * renderScale;
        float modelHalfW = model.bodyHalfWidth() * renderScale;
        float modelHalfH = model.bodyHalfHeight() * renderScale;
        float modelHalfD = model.bodyHalfDepth() * renderScale;
        var bodyCenterWorld = body.getPosition(partialTick).add(0.0, modelCenterY, 0.0).subtract(camPos);
        var centerCam = invCam.transform(new Vector3f((float) bodyCenterWorld.x, (float) bodyCenterWorld.y, (float) bodyCenterWorld.z));
        float bodyYaw = Mth.lerp(partialTick, body.yBodyRotO, body.yBodyRot);
        float leanDeg = LookUp.currentLean(body);
        var modelRot = new Quaternionf().rotationY((float) Math.toRadians(180f - bodyYaw)).rotateX((float) Math.toRadians(leanDeg));
        var rightCam = invCam.transform(modelRot.transform(new Vector3f(1f, 0f, 0f)));
        var upCam = invCam.transform(modelRot.transform(new Vector3f(0f, 1f, 0f)));
        var backCam = invCam.transform(modelRot.transform(new Vector3f(0f, 0f, 1f)));
        // When the held body faces the camera, model +X points camera-left: align rightCam to camera +X so arms never cross.
        if (rightCam.x < 0f) rightCam.negate();
        // Keep backCam pointing away from camera (-Z) so the hand always tucks under/behind the front chin.
        if (backCam.z > 0f) backCam.negate();

        var goals = HandArmMath.firstPersonInFrame(pose.mode, renderScale, leftMain,
                new HandArmMath.Vec(centerCam.x, centerCam.y, centerCam.z),
                new HandArmMath.Vec(rightCam.x, rightCam.y, rightCam.z),
                new HandArmMath.Vec(upCam.x, upCam.y, upCam.z),
                new HandArmMath.Vec(backCam.x, backCam.y, backCam.z),
                modelHalfW, modelHalfH, modelHalfD, squeeze, armHalfX, armHalfZ);
        if (goals.isEmpty()) return;

        var off = HandArmMath.heldBodyOffset(pose.halfWidth, pose.halfHeight, player.getViewXRot(partialTick) * Mth.DEG_TO_RAD, renderScale, leftMain, player.isCrouching());
        float yaw = player.getViewYRot(partialTick) * Mth.DEG_TO_RAD;
        var place = new Vector3f(-Mth.cos(yaw) * off.x() - Mth.sin(yaw) * off.z(), off.y(), -Mth.sin(yaw) * off.x() + Mth.cos(yaw) * off.z())
                .add(player.getEyePosition(partialTick).subtract(camPos).toVector3f());
        float away = Mth.clamp(place.distance((float) bodyCenterWorld.x, (float) bodyCenterWorld.y, (float) bodyCenterWorld.z) / COMING, 0, 1);
        // The hand event of the first frame comes after this one: until it has seen the hold, the hands are still at the player's side.
        boolean known = firstMode == HandArmMath.Mode.HOLD || firstMode == HandArmMath.Mode.SQUEEZE;
        float time = mc.level.getGameTime() % 1_000_000 + partialTick, holds = known ? time - firstSince : 0;
        float took = Mth.clamp(holds / TAKE_HOLD, 0, 1);
        under = holds <= 0 ? 0 : Mth.clamp(under + Mth.clamp(time - drawnAt, 0, GOES_UNDER) / GOES_UNDER * (holds > COMES_UP && !body.lowered() ? 1 : -1), 0, 1);
        away = away * away * (3 - 2 * away);
        took = took * took * (3 - 2 * took);
        float beside = away * (1 - under * under * (3 - 2 * under));

        var buffers = mc.renderBuffers().bufferSource();
        int light = mc.getEntityRenderDispatcher().getPackedLightCoords(player, partialTick);
        var poseStack = event.getPoseStack();
        poseStack.pushPose();
        poseStack.mulPose(camRot);
        var touch = PetTouchClient.of(player);
        boolean strokes = touch != null && touch.met(PetTouchClient.now(partialTick)) && touch.share(PetTouchClient.now(partialTick)) > 0;
        for (var goal : goals) {
            boolean right = goal.right();
            var arm = ARMS[right ? 1 : 0];
            arm.stretch = 1;
            arm.pivot.set(goal.pivotX(), goal.pivotY(), goal.pivotZ());
            if (goal.basis() != null) {
                var b = goal.basis();
                arm.turn.setFromNormalized(new Matrix3f(
                        b.x().x(), b.x().y(), b.x().z(),
                        b.y().x(), b.y().y(), b.y().z(),
                        b.z().x(), b.z().y(), b.z().z()));
            } else {
                arm.turn.rotationTo(new Vector3f(0f, 1f, 0f), new Vector3f(goal.dirX(), goal.dirY(), goal.dirZ()));
            }
            // On what is drawn of the body and of what it wears.
            var laid = HeldHands.laid(player, right, partialTick);
            if (laid != null) {
                invCam.mul(new Quaternionf().setFromNormalized(laid.turn()), arm.turn);
                arm.pivot.set(invCam.transform(laid.tip())).sub(arm.turn.transform(new Vector3f(0, HandArmMath.ARM_TIP_BLOCKS, 0)));
            }
            if (away > 0 || took < 1) {
                var tip = arm.turn.transform(new Vector3f(0, HandArmMath.ARM_TIP_BLOCKS, 0)).add(arm.pivot);
                // One hand takes a body from beside it, over the ground, and is under it only once it is up: so the little one stays to be seen.
                if (goals.size() == 1) {
                    var aside = invCam.transform(new Vector3f(-Mth.cos(yaw), 0, -Mth.sin(yaw))).mul(right ? 1 : -1);
                    tip.fma(beside * (modelHalfW + HandArmMath.ARM_HALF), aside).fma(beside * 2 * HandArmMath.ARM_HALF, invCam.transform(new Vector3f(0, 1, 0)));
                }
                arm.pivot.lerp(new Vector3f((right ? 1 : -1) * .45f, -.55f, -.1f), away);
                var side = rest(right, right != leftMain && player.getMainHandItem().isEmpty(), 0);
                var sideTip = side.turn.transform(new Vector3f(0, HandArmMath.ARM_TIP_BLOCKS, 0)).add(side.pivot);
                arm.pivot.lerp(side.pivot, 1 - took);
                arm.to(tip.lerp(sideTip, 1 - took));
            }
            arm.away = true;
            // Of two hands that hold it one goes to stroke it from where it held.
            if (strokes && touch.right == right) continue;
            boolean main = right != leftMain;
            holdsInWorld = true;
            try {
                drawArm(player, renderer, poseStack, buffers, light, right, slim, arm, main ? player.getMainHandItem() : player.getOffhandItem());
            } finally { holdsInWorld = false; }
        }
        poseStack.popPose();
        var skin = player.getSkin().texture();
        buffers.endBatch(RenderType.entitySolid(skin));
        buffers.endBatch(RenderType.entityTranslucent(skin));
        HandStains.flush(player, buffers);
        if (strokes) {
            Swinging from = null;
            for (var goal : goals) if (goal.right() == touch.right) from = ARMS[touch.right ? 1 : 0];
            renderTouch(event, player, from);
        }
    }

    /** The arm whose hand is on a body, on its way there and back from {@code from} (null: from where vanilla has it). */
    private static void renderTouch(RenderLevelStageEvent event, AbstractClientPlayer player, Swinging from) {
        var mc = Minecraft.getInstance();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        double now = PetTouchClient.now(partial);
        var touch = PetTouchClient.of(player);
        if (touch == null || !touch.met(now)) return;
        float share = touch.share(now);
        if (share <= 0 || !(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        var camRot = event.getCamera().rotation();
        var toCam = new Quaternionf(camRot).conjugate();
        var shoulder = toCam.transform(touch.shoulder());
        var tip = toCam.transform(touch.tip(now));
        var turn = toCam.mul(new Quaternionf().setFromNormalized(touch.turn()), new Quaternionf());
        boolean mainHand = touch.right == (player.getMainArm() == HumanoidArm.RIGHT);
        var startPivot = new Vector3f();
        var startTurn = new Quaternionf();
        if (from == null) {
            var rest = rest(touch.right, mainHand && player.getMainHandItem().isEmpty(), 0);
            startPivot.set(rest.pivot);
            startTurn.set(rest.turn);
        } else {
            startPivot.set(from.pivot);
            startTurn.set(from.turn);
        }
        var startTip = startTurn.transform(new Vector3f(0, HandArmMath.ARM_TIP_BLOCKS, 0)).add(startPivot);
        // The two arms' flat sides may face opposite ways: turning the short way round keeps the arm from rolling over.
        if (startTurn.dot(turn) < 0) turn.mul(-1);
        var arm = ARMS[touch.right ? 1 : 0];
        var drawn = new Swinging();
        drawn.pivot.set(startPivot).lerp(shoulder, share);
        startTip.lerp(tip, share);
        var along = new Vector3f(startTip).sub(drawn.pivot);
        along.normalize();
        drawn.turn.set(startTurn).slerp(turn, share);
        drawn.to(startTip);
        if (from == null) {
            arm.pivot.set(drawn.pivot);
            arm.turn.set(drawn.turn);
            arm.stretch = drawn.stretch;
            arm.away = true;
        }
        var buffers = mc.renderBuffers().bufferSource();
        int light = mc.getEntityRenderDispatcher().getPackedLightCoords(player, partial);
        var poseStack = event.getPoseStack();
        poseStack.pushPose();
        poseStack.mulPose(camRot);
        drawArm(player, renderer, poseStack, buffers, light, touch.right, player.getSkin().model() == PlayerSkin.Model.SLIM, drawn, ItemStack.EMPTY);
        var item = touch.held(now);
        if (touch.cloth() != null) carried = new Vector3f[]{camRot.transform(new Vector3f(startTip)), camRot.transform(new Vector3f(along))};
        else if (!item.isEmpty()) drawBite(player, item, poseStack, buffers, light, startTip, along);
        poseStack.popPose();
        buffers.endBatch();
    }

    /** The bite held out before the hand, its face to the eyes. */
    private static void drawBite(Player player, ItemStack item, PoseStack stack, MultiBufferSource buffers, int light, Vector3f tip, Vector3f along) {
        var faces = new Vector3f(0, 0, 1);
        var up = new Vector3f(along).fma(-along.dot(faces), faces).normalize();
        var at = new Vector3f(tip).fma(.085f, along);
        stack.pushPose();
        stack.translate(at.x, at.y, at.z);
        stack.mulPose(new Quaternionf().setFromNormalized(new Matrix3f(up.cross(faces, new Vector3f()), up, faces)));
        stack.scale(.3f, .3f, .3f);
        Minecraft.getInstance().getItemRenderer().renderStatic(player, item, ItemDisplayContext.NONE, false, stack, buffers, player.level(), light, OverlayTexture.NO_OVERLAY, 0);
        stack.popPose();
    }

    private static final ResourceLocation WHITE = MCYukkuri.id("textures/props/body_cavity_white.png");
    private static final HandTouch.Surface NOTHING = new HandTouch.Surface(new float[0], 0);
    /** The colours of the wash cloth's own picture: its weave, the light threads and the hem. */
    private static final int WEAVE = 0xA6CDE8, THREAD = 0xC3E0F3, HEM = 0x78A8CC;
    /** Where this player's own hand has just been drawn on its way with the cloth, and which way its arm points (relative to the camera, unturned). */
    private static Vector3f[] carried;

    /** The cloths that lie on bodies, for whoever wipes with them, in the first person and seen from outside. */
    private static void renderCloths(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        double now = PetTouchClient.now(partial);
        var buffers = mc.renderBuffers().bufferSource();
        for (var each : PetTouchClient.cloths(now)) {
            var player = each.getKey();
            var touch = each.getValue();
            float share = touch.share(now);
            if (share <= 0) continue;
            if (!touch.laid(now)) {
                // In the hand on its way it is only a crumpled handful.
                boolean own = player == mc.player && mc.options.getCameraType().isFirstPerson();
                var tip = touch.tip(now);
                var along = touch.turn().getColumn(1, new Vector3f());
                if (own) {
                    if (carried == null) continue;
                    tip = carried[0];
                    along = carried[1];
                } else {
                    float yaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot) * Mth.DEG_TO_RAD, side = touch.right ? .36f : -.36f;
                    var hip = player.getPosition(partial).subtract(event.getCamera().getPosition()).toVector3f().add(-Mth.cos(yaw) * side, .72f, -Mth.sin(yaw) * side);
                    tip = hip.lerp(tip, share);
                }
                touch.cloth().lay(NOTHING, new Vector3f(tip).fma(-HandArmMath.ARM_HALF, touch.out()), touch.out(), along, new Vector3f(), .55f * (1 - share));
            }
            drawCloth(touch.cloth(), event.getPoseStack().last(), buffers.getBuffer(RenderType.entityCutoutNoCull(WHITE)), mc.getEntityRenderDispatcher().getPackedLightCoords(player, partial));
        }
        carried = null;
        buffers.endBatch(RenderType.entityCutoutNoCull(WHITE));
    }

    private static void drawCloth(ClothDrape cloth, PoseStack.Pose pose, VertexConsumer buffer, int light) {
        int n = ClothDrape.CORNERS;
        var normal = new Vector3f();
        for (int y = 0; y + 1 < n; y++) for (int x = 0; x + 1 < n; x++) {
            Vector3f a = cloth.points[y * n + x], b = cloth.points[y * n + x + 1], c = cloth.points[(y + 1) * n + x + 1], d = cloth.points[(y + 1) * n + x];
            new Vector3f(b).sub(a).cross(new Vector3f(d).sub(a), normal);
            if (normal.lengthSquared() > 1e-12f) normal.normalize(); else normal.set(0, 1, 0);
            if (normal.y < 0) normal.negate();
            boolean hem = x == 0 || y == 0 || x == n - 2 || y == n - 2;
            int colour = 0xFF000000 | (hem ? HEM : (x + y) % 2 == 0 ? THREAD : WEAVE);
            for (var corner : new Vector3f[]{a, b, c, d})
                buffer.addVertex(pose, corner.x, corner.y, corner.z).setColor(colour).setUv(.5f, .5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, normal.x, normal.y, normal.z);
        }
    }

    /** Whether what this player holds is drawn on a body and not in its hand (seen from outside). */
    public static boolean clothAway(Player player) { return PetTouchClient.clothAway(player); }

    private static void drawArm(Player player, PlayerRenderer renderer, PoseStack poseStack,
                                MultiBufferSource buffer, int light,
                                boolean right, boolean slim, Swinging arm, ItemStack stack) {
        var mc = Minecraft.getInstance();
        float armXShift = (slim ? 5.5f : 6f) / 16f;
        float armYShift = (slim ? -2.5f : -2f) / 16f;
        renderingFirstPerson = true;
        try {
            poseStack.pushPose();
            poseStack.translate(arm.pivot.x, arm.pivot.y, arm.pivot.z);
            poseStack.mulPose(arm.turn);
            poseStack.pushPose();
            poseStack.scale(1, arm.stretch, 1);
            // Center the vanilla PlayerModel arm cube (wide: -3..1, offset -5,2; slim: -2..1, offset -5,2.5) on local (0, y, 0).
            poseStack.translate(right ? armXShift : -armXShift, armYShift, 0f);
            if (right) renderer.renderRightHand(poseStack, buffer, light, (AbstractClientPlayer) player);
            else renderer.renderLeftHand(poseStack, buffer, light, (AbstractClientPlayer) player);
            poseStack.popPose();
            if (!stack.isEmpty()) {
                var ctx = right ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
                poseStack.translate(0f, HandArmMath.ARM_TIP_BLOCKS, 0f);
                poseStack.mulPose(Axis.XP.rotationDegrees(-90f));
                poseStack.scale(0.55f, 0.55f, 0.55f);
                mc.getItemRenderer().renderStatic(player, stack, ctx, !right, poseStack, buffer, mc.level, light,
                        OverlayTexture.NO_OVERLAY, player.getId() + ctx.ordinal());
            }
            poseStack.popPose();
        } finally {
            renderingFirstPerson = false;
        }
    }

    /** What the hands are at, in camera space: the middle of the held body, or the place the finger is on. */
    private static HandArmMath.Vec handsAt(Minecraft mc, Pose pose, float partialTick) {
        Vec3 at;
        if (pose.mode == HandArmMath.Mode.POINT) at = PointingClient.finger(partialTick);
        else at = mc.level.getEntity(pose.bodyId) instanceof YukkuriEntity y ? y.getPosition(partialTick).add(0, y.getBbHeight() * 0.5, 0) : null;
        if (at == null) return pose.mode == HandArmMath.Mode.POINT ? new HandArmMath.Vec(0f, 0f, -8f) : new HandArmMath.Vec(0f, -0.45f, -0.55f);
        var camera = mc.gameRenderer.getMainCamera();
        var world = at.subtract(camera.getPosition());
        var local = new Quaternionf(camera.rotation()).conjugate().transform(new Vector3f((float) world.x, (float) world.y, (float) world.z));
        return HandArmMath.projectToHandFov(new HandArmMath.Vec(local.x, local.y, local.z), lastWorldFov, lastHandFov);
    }

    private record Rest(Vector3f pivot, Quaternionf turn) {}

    /** How vanilla holds this arm when it does nothing: the empty main hand low in the corner, any other out of sight below. */
    private static Rest rest(boolean right, boolean seen, float equip) {
        float side = right ? 1 : -1;
        var stack = new PoseStack();
        // The same moves as ItemInHandRenderer.renderPlayerArm without a swing.
        stack.translate(side * .64000005f, -.6f - equip * .6f - (seen ? 0 : .7f), -.71999997f);
        stack.mulPose(Axis.YP.rotationDegrees(side * 45));
        stack.translate(-side, 3.6f, 3.5f);
        stack.mulPose(Axis.ZP.rotationDegrees(side * 120));
        stack.mulPose(Axis.XP.rotationDegrees(200));
        stack.mulPose(Axis.YP.rotationDegrees(side * -135));
        stack.translate(side * 5.6f, 0, 0);
        var matrix = stack.last().pose();
        return new Rest(matrix.transformPosition(new Vector3f(side * -5f / 16f, 2f / 16f, 0)), matrix.getNormalizedRotation(new Quaternionf()));
    }
}
