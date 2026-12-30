package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.interaction.HandArmMath;
import io.github.longshou.mcyukkuri.pose.ArmStain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderArmEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The arms of players that hold a body, as they are drawn, and the filling on them. A lump that lies on an arm ({@link FillingLumps})
 * colours the very texels under it, in the first person and on another player alike; the smear stays on the arm when the body is
 * put down, dries, flakes off, and washes off in water.
 */
final class HandStains {
    /** Lengths of the player model in blocks: where the middle of the arm is beside its joint. */
    private static final float ASIDE = 1f / 16, ASIDE_SLIM = .5f / 16;

    /** An arm as last drawn: where its shoulder end is and how it is turned in the world. */
    static final class Arm {
        final int player;
        final boolean right;
        ArmStain.Box box;
        Vec3 origin = Vec3.ZERO;
        final Quaternionf turn = new Quaternionf();
        float scale = 1;
        private long drawn;
        private Arm(int player, boolean right) { this.player = player; this.right = right; }
        boolean there(long now) { return now - drawn <= 2; }
        Vector3f local(Vec3 point) { return new Quaternionf(turn).conjugate().transform(point.subtract(origin).toVector3f()).div(scale); }
        Vector3f localWay(Vector3f way) { return new Quaternionf(turn).conjugate().transform(new Vector3f(way)); }
        Vec3 world(Vector3f local) { return origin.add(new Vec3(turn.transform(new Vector3f(local).mul(scale)))); }
        Vector3f worldWay(Vector3f way) { return turn.transform(new Vector3f(way)); }
    }
    private static final Map<Integer, Arm> ARMS = new HashMap<>();

    /** The filling of one kind on one arm and the picture it is shown with. */
    private static final class Coat {
        final ArmStain skin;
        final String asset;
        final ResourceLocation id;
        final DynamicTexture picture = new DynamicTexture(new NativeImage(ArmStain.WIDE, ArmStain.HIGH, true));
        boolean changed = true;
        Coat(Key key, ArmStain.Box box, String asset) {
            skin = new ArmStain(box);
            this.asset = asset;
            id = MCYukkuri.id("hand_stain/" + key.player + (key.right ? "_right_" : "_left_") + key.look);
            Minecraft.getInstance().getTextureManager().register(id, picture);
        }
        void show(long now) {
            if (!changed) return;
            changed = false;
            var tones = HairWoundAssets.fillingTones(asset);
            var image = picture.getPixels();
            for (int v = 0; v < ArmStain.HIGH; v++) for (int u = 0; u < ArmStain.WIDE; u++) {
                int tone = skin.tone(u, v, now);
                var c = tone == 0 ? null : tones[tone - 1];
                image.setPixelRGBA(u, v, c == null ? 0 : 0xFF000000 | (int) c.z << 16 | (int) c.y << 8 | (int) c.x);
            }
            picture.upload();
        }
        void drop() { Minecraft.getInstance().getTextureManager().release(id); }
    }
    private record Key(int player, boolean right, String look) {}
    private static final Map<Key, Coat> COATS = new LinkedHashMap<>();

    private HandStains() {}

    static void hook(IEventBus modBus) {
        modBus.addListener(EventPriority.NORMAL, false, EntityRenderersEvent.AddLayers.class, event -> {
            for (var skin : event.getSkins()) if (event.getSkin(skin) instanceof PlayerRenderer renderer) renderer.addLayer(new Layer(renderer));
        });
        NeoForge.EVENT_BUS.addListener(RenderArmEvent.class, HandStains::firstPerson);
    }

    static void clear() {
        COATS.values().forEach(Coat::drop);
        COATS.clear();
        ARMS.clear();
    }

    /** The arms that hold this body, where they were drawn last. */
    static List<Arm> armsOn(ClientLevel level, int bodyId) {
        if (ARMS.isEmpty() || !(level.getEntity(bodyId) instanceof YukkuriEntity body)) return List.of();
        int operator = body.contactOperator();
        long now = level.getGameTime();
        var out = new ArrayList<Arm>(2);
        for (boolean right : new boolean[]{true, false}) {
            var arm = ARMS.get(operator * 2 + (right ? 1 : 0));
            if (operator >= 0 && arm != null && arm.there(now)) out.add(arm);
        }
        return out;
    }

    /** Filling of {@code asset} lies on this arm at {@code at} (arm space), {@code radius} wide. */
    static void smear(Arm arm, String asset, Vector3f at, float radius, long now) {
        var key = new Key(arm.player, arm.right, HairWoundAssets.lumpLook(asset));
        var coat = COATS.get(key);
        if (coat == null) COATS.put(key, coat = new Coat(key, arm.box, asset));
        coat.skin.smear(at, radius, now);
        coat.changed = true;
    }

    static void tick(ClientLevel level, long now) {
        for (var it = COATS.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            var coat = entry.getValue();
            if (level.getEntity(entry.getKey().player) instanceof AbstractClientPlayer player) {
                // The hands hang about three quarters of a block over the feet.
                var hand = player.position().add(0, player.isCrouching() ? .5 : .7, 0);
                float wash = BodyEffectsRenderer.washing(level, hand);
                if (wash > 0) {
                    coat.skin.wash(wash * .45f);
                    coat.changed = true;
                }
                if (wash > .01f && now % 8 == 0) {
                    double side = entry.getKey().right ? -.3 : .3, yaw = Math.toRadians(player.yBodyRot);
                    BodyEffectsRenderer.puff(level, hand.add(Math.cos(yaw) * side - Math.sin(yaw) * .3, -.05, Math.sin(yaw) * side + Math.cos(yaw) * .3), .12f, coat.asset);
                }
            }
            if (now % 20 == 0) {
                coat.changed = true;
                if (coat.skin.clean(now)) { coat.drop(); it.remove(); }
            }
        }
        ARMS.values().removeIf(arm -> !arm.there(now - 20));
    }

    // ---- drawn on the arm

    /** Whatever draws a first person arm: vanilla's own at rest, or one that holds a body ({@link PlayerHandPoseClient}). */
    private static void firstPerson(RenderArmEvent event) {
        var player = event.getPlayer();
        if (COATS.isEmpty() && !PlayerHandPoseClient.holdsInWorld
                || !(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        boolean right = event.getArm() == HumanoidArm.RIGHT;
        var model = renderer.getModel();
        // As PlayerRenderer.renderHand poses the arm it is about to draw.
        model.attackTime = 0;
        model.crouching = false;
        model.swimAmount = 0;
        model.setupAnim(player, 0, 0, 0, 0, 0);
        (right ? model.rightArm : model.leftArm).xRot = 0;
        draw(player, model, right, PlayerHandPoseClient.holdsInWorld, event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight());
    }

    private static final class Layer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        Layer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) { super(parent); }
        @Override public void render(PoseStack stack, MultiBufferSource buffers, int light, AbstractClientPlayer player, float swing, float amount,
                                     float partial, float age, float yaw, float pitch) {
            boolean holds = PlayerHandPoseClient.poseOf(player).bodyId() >= 0;
            if (COATS.isEmpty() && !holds || player.isInvisible()) return;
            draw(player, getParentModel(), true, holds, stack, buffers, light);
            draw(player, getParentModel(), false, holds, stack, buffers, light);
        }
    }

    private static void draw(AbstractClientPlayer player, PlayerModel<AbstractClientPlayer> model, boolean right, boolean holds, PoseStack stack, MultiBufferSource buffers, int light) {
        boolean slim = player.getSkin().model() == PlayerSkin.Model.SLIM;
        long now = player.level().getGameTime();
        stack.pushPose();
        (right ? model.rightArm : model.leftArm).translateAndRotate(stack);
        stack.translate((right ? -1 : 1) * (slim ? ASIDE_SLIM : ASIDE), 0, 0);
        if (holds) {
            var arm = ARMS.computeIfAbsent(player.getId() * 2 + (right ? 1 : 0), key -> new Arm(player.getId(), right));
            var drawn = stack.last().pose();
            arm.box = new ArmStain.Box(slim ? HandArmMath.ARM_HALF_SLIM : HandArmMath.ARM_HALF, HandArmMath.ARM_HALF, HandArmMath.ARM_TIP_BLOCKS);
            var from = drawn.transformPosition(new Vector3f());
            arm.origin = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().add(from.x, from.y, from.z);
            arm.scale = drawn.transformDirection(new Vector3f(1, 0, 0)).length();
            drawn.getNormalizedRotation(arm.turn);
            arm.drawn = now;
        }
        int rank = 0;
        for (var entry : COATS.entrySet()) if (entry.getKey().player == player.getId() && entry.getKey().right == right) {
            entry.getValue().show(now);
            lay(entry.getValue(), rank++, stack.last(), buffers, light);
        }
        stack.popPose();
    }

    /** Draws what is laid on this player's arms so far. */
    static void flush(Player player, MultiBufferSource.BufferSource buffers) {
        for (var entry : COATS.entrySet()) if (entry.getKey().player == player.getId()) buffers.endBatch(RenderType.entityCutoutNoCull(entry.getValue().id));
    }

    /**
     * It lies on the bare skin. It is only drawn a little nearer to the eye along the line of sight, over the sleeve of the skin's second
     * layer, so it is seen exactly where it lies.
     */
    private static void lay(Coat coat, int rank, PoseStack.Pose pose, MultiBufferSource buffers, int light) {
        var out = buffers.getBuffer(RenderType.entityCutoutNoCull(coat.id));
        float nearer = .021f + rank * .0004f;
        ArmStain.faces(coat.skin.box, (corners, u0, v0, u1, v1, normal) -> {
            for (var corner : corners) pose.pose().transformPosition(corner);
            if (pose.pose().transformDirection(new Vector3f(normal)).dot(corners[0]) >= 0) return;
            for (int i = 0; i < 4; i++) {
                var p = corners[i];
                p.mul(1 - nearer / Math.max(.05f, p.length()));
                out.addVertex(p.x, p.y, p.z).setColor(255, 255, 255, 255).setUv((i == 0 || i == 3 ? u0 : u1) / (float) ArmStain.WIDE, (i < 2 ? v0 : v1) / (float) ArmStain.HIGH)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, normal.x, normal.y, normal.z);
            }
        });
    }
}
