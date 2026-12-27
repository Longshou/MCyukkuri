package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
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
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Client-side tracking and rendering of vanilla player arms (no fingers) while holding, squeezing or pointing at a yukkuri, in both first
 * and third person. Held/squeezed poses come from each tracked yukkuri's synced {@code contactPose} and {@code contactOperator}; pointing
 * comes from {@link HandPayload.Pointing}.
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

    private PlayerHandPoseClient() {}

    static void hook(IEventBus modBus) {
        HandPayload.Pointing.installClientReceiver(PlayerHandPoseClient::receivePointing);
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, PlayerHandPoseClient::join);
        NeoForge.EVENT_BUS.addListener(EntityLeaveLevelEvent.class, PlayerHandPoseClient::leave);
        NeoForge.EVENT_BUS.addListener(LevelEvent.Unload.class, PlayerHandPoseClient::unload);
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, PlayerHandPoseClient::tick);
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
        var pose = poseOf(player);
        if (pose.mode == HandArmMath.Mode.NONE) return;
        var tp = HandArmMath.thirdPerson(pose.mode, pose.worldScale, player.getMainArm() == HumanoidArm.LEFT,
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

    public static boolean renderFirstPerson(LocalPlayer player, float partialTick, PoseStack poseStack, MultiBufferSource buffer,
            int combinedLight, PlayerRenderer renderer) {
        var pose = poseOf(player);
        if (pose.mode == HandArmMath.Mode.NONE) return false;
        var mc = Minecraft.getInstance();
        var camera = mc.gameRenderer.getMainCamera();
        var heldCenter = new HandArmMath.Vec(0f, -0.5f, -1.05f);
        if (pose.mode != HandArmMath.Mode.POINT && mc.level != null && mc.level.getEntity(pose.bodyId) instanceof YukkuriEntity y) {
            var world = y.getPosition(partialTick).add(0, y.getBbHeight() * 0.5, 0).subtract(camera.getPosition());
            var local = new Quaternionf(camera.rotation()).conjugate().transform(new Vector3f((float) world.x, (float) world.y, (float) world.z));
            heldCenter = new HandArmMath.Vec(local.x, local.y, local.z);
        }
        float age = player.tickCount + partialTick;
        var arms = HandArmMath.firstPerson(pose.mode, pose.worldScale, player.getMainArm() == HumanoidArm.LEFT,
                heldCenter, pose.halfWidth, pose.halfHeight, age);
        var up = new Vector3f(0f, 1f, 0f);
        renderingFirstPerson = true;
        try {
            for (var arm : arms) {
                poseStack.pushPose();
                poseStack.translate(arm.pivotX(), arm.pivotY(), arm.pivotZ());
                poseStack.mulPose(new Quaternionf().rotationTo(up, new Vector3f(arm.dirX(), arm.dirY(), arm.dirZ())));
                // Shift the vanilla arm pivot (right: -5/16, +2/16, 0; left: +5/16, +2/16, 0) onto the origin.
                poseStack.translate(arm.right() ? 5f / 16f : -5f / 16f, -2f / 16f, 0f);
                if (arm.right()) renderer.renderRightHand(poseStack, buffer, combinedLight, player);
                else renderer.renderLeftHand(poseStack, buffer, combinedLight, player);
                poseStack.popPose();
            }
        } finally {
            renderingFirstPerson = false;
        }
        return true;
    }
}
