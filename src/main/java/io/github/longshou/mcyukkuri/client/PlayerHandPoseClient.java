package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.interaction.HandArmMath;
import io.github.longshou.mcyukkuri.network.HandPayload;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Client-side tracking and rendering of vanilla player arms (no fingers) while holding, squeezing or pointing at a yukkuri, in both first
 * and third person. First person hooks {@link RenderHandEvent} (no mixin, vanilla flushes the batch and draws any unposed hand); third
 * person uses the single {@code PlayerModelHandMixin} tail inject because {@code setupAnim} runs after {@code RenderPlayerEvent.Pre}.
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
    }

    private static void captureFov(ViewportEvent.ComputeFov event) {
        if (event.usedConfiguredFov()) lastWorldFov = (float) event.getFOV();
        else lastHandFov = (float) event.getFOV();
    }

    private static void receivePointing(HandPayload.Pointing payload) {
        if (payload.active()) POINTING.put(payload.playerId(), payload.petId());
        else POINTING.remove(payload.playerId());
    }

    private static void join(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide && event.getEntity() instanceof YukkuriEntity y) TRACKED_YUKKURI.add(y.getId());
    }

    private static void leave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide) return;
        int id = event.getEntity().getId();
        TRACKED_YUKKURI.remove(id);
        POINTING.remove(id);
        POINTING.values().removeIf(petId -> petId == id);
        HELD.values().removeIf(pose -> pose.bodyId == id);
    }

    private static void unload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        TRACKED_YUKKURI.clear();
        HELD.clear();
        POINTING.clear();
    }

    private static void tick(ClientTickEvent.Post event) {
        var level = Minecraft.getInstance().level;
        HELD.clear();
        if (level == null) {
            TRACKED_YUKKURI.clear();
            POINTING.clear();
            return;
        }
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
            HELD.put(op, new Pose(mode, id, y.growthScale() * y.getScale(), y.getBbWidth() * 0.5f, y.getBbHeight() * 0.5f));
        }
    }

    public static Pose poseOf(Player player) {
        var held = HELD.get(player.getId());
        if (held != null) return held;
        var pointPet = POINTING.get(player.getId());
        if (pointPet != null) return new Pose(HandArmMath.Mode.POINT, pointPet, 1f, 0f, 0f);
        return Pose.NONE;
    }

    public static void applyThirdPerson(Player player, HumanoidModel<?> model, ModelPart rightSleeve, ModelPart leftSleeve,
            float netHeadYawDeg, float headPitchDeg, float ageInTicks) {
        if (renderingFirstPerson) return;
        if (player.isSwimming() || player.isVisuallyCrawling() || player.isFallFlying() || player.isSleeping() || player.isAutoSpinAttack()) return;
        var pose = poseOf(player);
        if (pose.mode == HandArmMath.Mode.NONE) return;
        var tp = HandArmMath.thirdPerson(pose.mode, pose.worldScale, pose.halfWidth, pose.halfHeight,
                player.getMainArm() == HumanoidArm.LEFT, player.isCrouching(),
                netHeadYawDeg * Mth.DEG_TO_RAD, headPitchDeg * Mth.DEG_TO_RAD, ageInTicks);
        if (tp.right().active()) {
            model.rightArm.xRot = tp.right().xRot();
            model.rightArm.yRot = tp.right().yRot();
            model.rightArm.zRot = tp.right().zRot();
            rightSleeve.copyFrom(model.rightArm);
        }
        if (tp.left().active()) {
            model.leftArm.xRot = tp.left().xRot();
            model.leftArm.yRot = tp.left().yRot();
            model.leftArm.zRot = tp.left().zRot();
            leftSleeve.copyFrom(model.leftArm);
        }
    }

    private static void renderFirstPersonHand(RenderHandEvent event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.level == null) return;
        var pose = poseOf(player);
        if (pose.mode == HandArmMath.Mode.NONE) return;
        boolean leftMain = player.getMainArm() == HumanoidArm.LEFT;
        boolean two = HandArmMath.twoHands(pose.mode, pose.worldScale);
        if (!two && event.getHand() == InteractionHand.OFF_HAND) return;
        boolean wantRight = (event.getHand() == InteractionHand.MAIN_HAND) != leftMain;
        float partialTick = event.getPartialTick();
        var camera = mc.gameRenderer.getMainCamera();
        var heldCenter = new HandArmMath.Vec(0f, -0.45f, -0.55f);
        if (pose.mode != HandArmMath.Mode.POINT && mc.level.getEntity(pose.bodyId) instanceof YukkuriEntity y) {
            var world = y.getPosition(partialTick).add(0, y.getBbHeight() * 0.5, 0).subtract(camera.getPosition());
            var local = new Quaternionf(camera.rotation()).conjugate().transform(new Vector3f((float) world.x, (float) world.y, (float) world.z));
            heldCenter = HandArmMath.projectToHandFov(new HandArmMath.Vec(local.x, local.y, local.z), lastWorldFov, lastHandFov);
        }
        var arms = HandArmMath.firstPerson(pose.mode, pose.worldScale, leftMain, heldCenter,
                pose.halfWidth, pose.halfHeight, player.tickCount + partialTick);
        HandArmMath.FirstPersonArm chosen = null;
        for (var arm : arms) {
            if (arm.right() == wantRight) { chosen = arm; break; }
        }
        if (chosen == null) return;
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        event.setCanceled(true);
        var poseStack = event.getPoseStack();
        var buffer = event.getMultiBufferSource();
        int light = event.getPackedLight();
        var up = new Vector3f(0f, 1f, 0f);
        renderingFirstPerson = true;
        try {
            poseStack.pushPose();
            poseStack.translate(chosen.pivotX(), chosen.pivotY(), chosen.pivotZ());
            poseStack.mulPose(new Quaternionf().rotationTo(up, new Vector3f(chosen.dirX(), chosen.dirY(), chosen.dirZ())));
            poseStack.pushPose();
            // Shift the vanilla arm pivot (right: -5/16, +2/16, 0; left: +5/16, +2/16, 0) onto the origin.
            poseStack.translate(chosen.right() ? 5f / 16f : -5f / 16f, -2f / 16f, 0f);
            if (chosen.right()) renderer.renderRightHand(poseStack, buffer, light, player);
            else renderer.renderLeftHand(poseStack, buffer, light, player);
            poseStack.popPose();
            var stack = event.getItemStack();
            if (!stack.isEmpty()) {
                var ctx = chosen.right() ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
                poseStack.translate(0f, HandArmMath.ARM_TIP_BLOCKS, 0f);
                poseStack.mulPose(Axis.XP.rotationDegrees(-90f));
                poseStack.scale(0.55f, 0.55f, 0.55f);
                mc.getItemRenderer().renderStatic(player, stack, ctx, !chosen.right(), poseStack, buffer, mc.level, light,
                        OverlayTexture.NO_OVERLAY, player.getId() + ctx.ordinal());
            }
            poseStack.popPose();
        } finally {
            renderingFirstPerson = false;
        }
    }
}
