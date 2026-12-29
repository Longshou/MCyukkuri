package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.interaction.HandArmMath;
import io.github.longshou.mcyukkuri.network.HandPayload;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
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

    private static final Set<Integer> TRACKED_YUKKURI = new HashSet<>();
    private static final Map<Integer, Pose> HELD = new HashMap<>();
    private static final Map<Integer, Integer> POINTING = new HashMap<>();
    /** The game time until which a player's arm waves. */
    private static final Map<Integer, Long> WAVING = new HashMap<>();
    /** The share of the way to its pose an arm has made after one tick (it closes in on it, quick first and slow at the end). */
    private static final float SWING = .5f;
    /** Ticks after which hands on a body are fast to it and no longer swing after it. */
    private static final float TAKE_HOLD = 8;

    /** One arm of the first person on its way: where its shoulder end is and how it is turned, in camera space. */
    private static final class Swinging {
        private final Vector3f pivot = new Vector3f();
        private final Quaternionf turn = new Quaternionf();
        private boolean away;
    }
    private static final Swinging[] ARMS = {new Swinging(), new Swinging()};
    private static HandArmMath.Mode firstMode = HandArmMath.Mode.NONE;
    /** Since when the arms have this mode, when they were drawn last and how many ticks went by since. */
    private static float firstSince, drawnAt, step;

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
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, PlayerHandPoseClient::join);
        NeoForge.EVENT_BUS.addListener(EntityLeaveLevelEvent.class, PlayerHandPoseClient::leave);
        NeoForge.EVENT_BUS.addListener(LevelEvent.Unload.class, PlayerHandPoseClient::unload);
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, PlayerHandPoseClient::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, ViewportEvent.ComputeFov.class, PlayerHandPoseClient::captureFov);
        NeoForge.EVENT_BUS.addListener(RenderHandEvent.class, PlayerHandPoseClient::renderFirstPersonHand);
        NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, PlayerHandPoseClient::renderHeldArmsInWorld);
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
        if (renderingFirstPerson) return;
        if (player.isSwimming() || player.isVisuallyCrawling() || player.isFallFlying() || player.isSleeping() || player.isAutoSpinAttack()) return;
        var pose = poseOf(player);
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
        raised.share += ((pose.mode == HandArmMath.Mode.NONE ? 0 : 1) - raised.share) * closed(ageInTicks - raised.at);
        raised.at = ageInTicks;
        if (pose.mode == HandArmMath.Mode.NONE && raised.share < .02f) {
            RAISED.remove(player.getId());
            return;
        }
        turn(model.rightArm, rightSleeve, raised.pose.right(), raised.share);
        turn(model.leftArm, leftSleeve, raised.pose.left(), raised.share);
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
        if (pose.mode != HandArmMath.Mode.HOLD && pose.mode != HandArmMath.Mode.SQUEEZE) return;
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

        var buffers = mc.renderBuffers().bufferSource();
        int light = mc.getEntityRenderDispatcher().getPackedLightCoords(player, partialTick);
        var poseStack = event.getPoseStack();
        poseStack.pushPose();
        poseStack.mulPose(camRot);
        for (var goal : goals) {
            boolean right = goal.right();
            var arm = ARMS[right ? 1 : 0];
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
            arm.away = true;
            boolean main = right != leftMain;
            drawArm(player, renderer, poseStack, buffers, light, right, slim, arm, main ? player.getMainHandItem() : player.getOffhandItem());
            if (goals.size() == 1 && body.squeezeMouthSmear() > 0.02f) {
                drawHandSmear(poseStack, buffers, light, arm, body.assetId(), body.squeezeMouthSmear(), armHalfX, armHalfZ, goal);
            }
        }
        poseStack.popPose();
        var skin = player.getSkin().texture();
        buffers.endBatch(RenderType.entitySolid(skin));
        buffers.endBatch(RenderType.entityTranslucent(skin));
    }

    /** Small species-filling smear and drips on the upper front side of a single supporting hand after a baby gush. */
    private static void drawHandSmear(PoseStack poseStack, net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers,
                                      int light, Swinging arm, String assetId, float smear, float halfX, float halfZ, HandArmMath.FirstPersonArm goal) {
        var core = HairWoundAssets.coreColourFor(assetId);
        var deep = HairWoundAssets.deepFillingFor(assetId);
        int cr = Math.clamp(Math.round(core.x), 0, 255), cg = Math.clamp(Math.round(core.y), 0, 255), cb = Math.clamp(Math.round(core.z), 0, 255);
        int dr = Math.clamp(Math.round(deep.x), 0, 255), dg = Math.clamp(Math.round(deep.y), 0, 255), db = Math.clamp(Math.round(deep.z), 0, 255);
        var layer = RenderType.entityCutoutNoCull(io.github.longshou.mcyukkuri.MCYukkuri.id("textures/props/body_cavity_white.png"));
        var out = buffers.getBuffer(layer);
        float s = Math.clamp(0.55f + 0.45f * smear, 0.55f, 1f);
        float tipY = HandArmMath.ARM_TIP_BLOCKS;
        poseStack.pushPose();
        poseStack.translate(arm.pivot.x, arm.pivot.y, arm.pivot.z);
        poseStack.mulPose(arm.turn);
        var m = poseStack.last().pose();
        // Top cap patch beneath the baby's chin.
        float w = Math.min(halfX * 0.85f, 0.095f * s), d = Math.min(halfZ * 0.85f, 0.095f * s), yTop = tipY + 0.002f;
        out.addVertex(m, -w, yTop, -d * 0.3f).setColor(cr, cg, cb, 255).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
        out.addVertex(m, w, yTop, -d * 0.3f).setColor(cr, cg, cb, 255).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
        out.addVertex(m, w, yTop, halfZ + 0.002f).setColor(dr, dg, db, 255).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
        out.addVertex(m, -w, yTop, halfZ + 0.002f).setColor(dr, dg, db, 255).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
        // Two thin drips running down whichever wrist face points closest to the viewer (+Z in camera space).
        var b = goal.basis();
        float dotX = b != null ? b.x().z() : 0f;
        float dotZ = b != null ? b.z().z() : 1f;
        if (Math.abs(dotX) > Math.abs(dotZ)) {
            float sx = dotX >= 0f ? halfX + 0.003f : -halfX - 0.003f;
            float nx = dotX >= 0f ? 1f : -1f;
            for (float dz : new float[]{-0.036f, 0.032f}) {
                float dw = 0.022f * s, dl = (dz < 0f ? 0.14f : 0.10f) * s;
                out.addVertex(m, sx, tipY + 0.001f, dz - dw).setColor(cr, cg, cb, 255).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, 0);
                out.addVertex(m, sx, tipY + 0.001f, dz + dw).setColor(cr, cg, cb, 255).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, 0);
                out.addVertex(m, sx, tipY - dl, dz + dw * 0.65f).setColor(dr, dg, db, 255).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, 0);
                out.addVertex(m, sx, tipY - dl, dz - dw * 0.65f).setColor(dr, dg, db, 255).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, 0, 0);
            }
        } else {
            float zF = dotZ >= 0f ? halfZ + 0.003f : -halfZ - 0.003f;
            float nz = dotZ >= 0f ? 1f : -1f;
            for (float dx : new float[]{-0.036f, 0.032f}) {
                float dw = 0.022f * s, dl = (dx < 0f ? 0.14f : 0.10f) * s;
                out.addVertex(m, dx - dw, tipY + 0.001f, zF).setColor(cr, cg, cb, 255).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 0, nz);
                out.addVertex(m, dx + dw, tipY + 0.001f, zF).setColor(cr, cg, cb, 255).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 0, nz);
                out.addVertex(m, dx + dw * 0.65f, tipY - dl, zF).setColor(dr, dg, db, 255).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 0, nz);
                out.addVertex(m, dx - dw * 0.65f, tipY - dl, zF).setColor(dr, dg, db, 255).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 0, nz);
            }
        }
        poseStack.popPose();
        buffers.endBatch(layer);
    }

    private static void drawArm(Player player, PlayerRenderer renderer, PoseStack poseStack,
                                net.minecraft.client.renderer.MultiBufferSource buffer, int light,
                                boolean right, boolean slim, Swinging arm, net.minecraft.world.item.ItemStack stack) {
        var mc = Minecraft.getInstance();
        float armXShift = (slim ? 5.5f : 6f) / 16f;
        float armYShift = (slim ? -2.5f : -2f) / 16f;
        renderingFirstPerson = true;
        try {
            poseStack.pushPose();
            poseStack.translate(arm.pivot.x, arm.pivot.y, arm.pivot.z);
            poseStack.mulPose(arm.turn);
            poseStack.pushPose();
            // Center the vanilla PlayerModel arm cube (wide: -3..1, offset -5,2; slim: -2..1, offset -5,2.5) on local (0, y, 0).
            poseStack.translate(right ? armXShift : -armXShift, armYShift, 0f);
            if (right) renderer.renderRightHand(poseStack, buffer, light, (net.minecraft.client.player.AbstractClientPlayer) player);
            else renderer.renderLeftHand(poseStack, buffer, light, (net.minecraft.client.player.AbstractClientPlayer) player);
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
