package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.interaction.HandArmMath;
import io.github.longshou.mcyukkuri.network.BodyEffectPayload;
import io.github.longshou.mcyukkuri.pose.ArmStain;
import io.github.longshou.mcyukkuri.pose.Gush;
import java.util.ArrayList;
import java.util.HashMap;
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
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderArmEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Vector3f;

/**
 * Filling on the arms of a player who holds a body it comes out of. Where it touches follows from the shed filling the server told
 * of and from how such a body is held, not from the view, so every onlooker sees the same stains; they stay on the arm when the
 * body is put down, dry, crumble away, and wash off in water.
 */
final class HandStains {
    private static final int MAX_ON_ARM = 14, DRY_TICKS = 1200, LIFE = 4800, CELLS = 8;
    /** The spread of a lump on the skin against its radius. */
    private static final float SPREAD = 1.8f;
    /** Lengths of the player model in blocks: where the middle of the arm is beside its joint. */
    private static final float ASIDE = 1f / 16, ASIDE_SLIM = .5f / 16;

    private static final class Stain {
        ArmStain mark;
        final String asset;
        final ResourceLocation picture;
        final int seed;
        long from;
        float washed;
        Stain(ArmStain mark, String asset, int seed, long from) {
            this.mark = mark; this.asset = asset; this.seed = seed; this.from = from;
            picture = HairWoundAssets.filling(asset, (seed & 1) == 0 ? "hand_a" : "hand_b");
        }
        float gone(long now) { return washed + Math.max(0, now - from - LIFE / 2f) / (LIFE / 2f); }
    }

    /** By player and arm, the last on top. */
    private static final Map<Integer, List<Stain>> ARMS = new HashMap<>();
    private static int key(int player, boolean right) { return player * 2 + (right ? 1 : 0); }

    private HandStains() {}

    static void hook(IEventBus modBus) {
        modBus.addListener(EventPriority.NORMAL, false, EntityRenderersEvent.AddLayers.class, event -> {
            for (var skin : event.getSkins()) if (event.getSkin(skin) instanceof PlayerRenderer renderer) renderer.addLayer(new Layer(renderer));
        });
        NeoForge.EVENT_BUS.addListener(RenderArmEvent.class, HandStains::firstPerson);
    }

    static void clear() { ARMS.clear(); }

    // ---- where it touches

    static void gush(ClientLevel level, BodyEffectPayload payload, String asset, List<Gush.Lump> lumps) {
        var hold = hold(level, payload);
        if (hold == null) return;
        // The mouth of the body as it is held, whatever way it was seen moving when the filling came.
        var body = (YukkuriEntity) level.getEntity(payload.sourceId());
        var mouth = MouthPlacement.anchor(asset);
        float scale = body.growthScale() * body.getScale() / 16;
        hold.outlet.set(hold.middle).add(0, mouth.y * scale - YukkuriModel.get(asset).bodyCenterY() * scale * 16, -mouth.z * scale);
        for (var lump : lumps) hold.fall(asset, new Vector3f(lump.side(), 0, lump.push()), lump, lump.born() + Gush.LIP_TICKS);
    }

    static void drop(ClientLevel level, BodyEffectPayload payload, String asset, Gush.Lump lump) {
        var hold = hold(level, payload);
        if (hold != null) hold.fall(asset, hold.turned(new Vec3(payload.directionX(), payload.directionY(), payload.directionZ())).mul(lump.push()), lump, 0);
    }

    /** A body as this player holds it, seen level from the player's eyes: its arms and where the filling comes out. */
    private record Hold(int player, ArmStain.Box box, List<ArmStain.Placed> arms, Vector3f middle, Vector3f outlet, float yaw, long tick) {
        /** From the world into this view: the front of the held body looks at the holder. */
        Vector3f turned(Vec3 way) {
            double s = Math.sin(yaw), c = Math.cos(yaw);
            return new Vector3f((float) (way.x * c + way.z * s), (float) way.y, (float) (-way.x * s + way.z * c));
        }
        void fall(String asset, Vector3f velocity, Gush.Lump lump, float born) {
            var touch = ArmStain.fall(box, arms, outlet, velocity, lump.radius());
            if (touch == null) return;
            var mark = ArmStain.at(box, touch.at(), lump.radius() * SPREAD);
            add(key(player, touch.right()), box, new Stain(mark, asset, Long.hashCode(lump.shape()), tick + Math.round(born) + touch.after()));
        }
    }

    private static Hold hold(ClientLevel level, BodyEffectPayload payload) {
        if (!(level.getEntity(payload.sourceId()) instanceof YukkuriEntity body) || !(level.getEntity(body.contactOperator()) instanceof AbstractClientPlayer player)) return null;
        String contact = body.contactPose();
        boolean squeezed = contact.equals("GRIP");
        if (!squeezed && !contact.equals("LIFT")) return null;
        boolean slim = player.getSkin().model() == PlayerSkin.Model.SLIM, leftMain = player.getMainArm() == HumanoidArm.LEFT;
        var model = YukkuriModel.get(body.assetId());
        float scale = body.growthScale() * body.getScale(), wide = model.bodyHalfWidth() * scale, high = model.bodyHalfHeight() * scale;
        var at = HandArmMath.heldBodyOffset(wide, high, 0, scale, leftMain, false);
        var middle = new HandArmMath.Vec(at.x(), at.y(), -at.z());
        var box = new ArmStain.Box(slim ? HandArmMath.ARM_HALF_SLIM : HandArmMath.ARM_HALF, HandArmMath.ARM_HALF, HandArmMath.ARM_TIP_BLOCKS);
        var arms = new ArrayList<ArmStain.Placed>();
        for (var arm : HandArmMath.firstPersonInFrame(squeezed ? HandArmMath.Mode.SQUEEZE : HandArmMath.Mode.HOLD, scale, leftMain, middle,
                new HandArmMath.Vec(1, 0, 0), new HandArmMath.Vec(0, 1, 0), new HandArmMath.Vec(0, 0, -1), wide, high, model.bodyHalfDepth() * scale,
                squeezed ? 1 : 0, box.halfX(), box.halfZ()))
            arms.add(new ArmStain.Placed(arm.right(), new Vector3f(arm.pivotX(), arm.pivotY(), arm.pivotZ()), vector(arm.basis().x()), vector(arm.basis().y()), vector(arm.basis().z())));
        var hold = new Hold(player.getId(), box, arms, vector(middle), new Vector3f(), (float) Math.toRadians(body.yBodyRot), level.getGameTime());
        var outlet = hold.turned(new Vec3(payload.x(), payload.y(), payload.z()).subtract(body.position().add(0, model.bodyCenterY() * scale, 0)));
        hold.outlet.set(outlet).add(hold.middle);
        return hold;
    }
    private static Vector3f vector(HandArmMath.Vec v) { return new Vector3f(v.x(), v.y(), v.z()); }

    private static void add(int arm, ArmStain.Box box, Stain stain) {
        var on = ARMS.computeIfAbsent(arm, key -> new ArrayList<>());
        for (var old : on) if (old.picture.getPath().startsWith(folder(stain)) && old.washed < .3f && old.mark.meets(box, stain.mark)) {
            old.mark = old.mark.with(stain.mark);
            old.washed = 0;
            if (old.from <= stain.from - LIFE / 2) old.from = stain.from;
            return;
        }
        if (on.size() >= MAX_ON_ARM) on.removeFirst();
        on.add(stain);
    }
    private static String folder(Stain stain) { return stain.picture.getPath().substring(0, stain.picture.getPath().lastIndexOf('/') + 1); }

    // ---- drying and washing

    static void tick(ClientLevel level, long now) {
        if (ARMS.isEmpty()) return;
        for (var entry : ARMS.entrySet()) {
            if (!(level.getEntity(entry.getKey() >> 1) instanceof AbstractClientPlayer player)) continue;
            // The hands hang about three quarters of a block over the feet.
            var hand = player.position().add(0, player.isCrouching() ? .5 : .7, 0);
            float wash = BodyEffectsRenderer.washing(level, hand);
            if (wash > 0) for (var stain : entry.getValue()) stain.washed += wash * .45f;
            if (wash > .01f && now % 8 == 0 && !entry.getValue().isEmpty()) {
                double side = (entry.getKey() & 1) == 0 ? .3 : -.3, yaw = Math.toRadians(player.yBodyRot);
                BodyEffectsRenderer.puff(level, hand.add(Math.cos(yaw) * side - Math.sin(yaw) * .3, -.05, Math.sin(yaw) * side + Math.cos(yaw) * .3), .12f, entry.getValue().getLast().asset);
            }
            entry.getValue().removeIf(stain -> stain.gone(now) >= 1);
        }
        ARMS.values().removeIf(List::isEmpty);
    }

    // ---- drawn on the arm

    /** Whatever draws a first person arm: vanilla's own at rest, or one that holds a body ({@link PlayerHandPoseClient}). */
    private static void firstPerson(RenderArmEvent event) {
        var player = event.getPlayer();
        boolean right = event.getArm() == HumanoidArm.RIGHT;
        if (!ARMS.containsKey(key(player.getId(), right))
                || !(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        var model = renderer.getModel();
        // As PlayerRenderer.renderHand poses the arm it is about to draw.
        model.attackTime = 0;
        model.crouching = false;
        model.swimAmount = 0;
        model.setupAnim(player, 0, 0, 0, 0, 0);
        (right ? model.rightArm : model.leftArm).xRot = 0;
        draw(player, model, right, event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight());
    }

    private static final class Layer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        Layer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) { super(parent); }
        @Override public void render(PoseStack stack, MultiBufferSource buffers, int light, AbstractClientPlayer player, float swing, float amount,
                                     float partial, float age, float yaw, float pitch) {
            if (ARMS.isEmpty() || player.isInvisible()) return;
            draw(player, getParentModel(), true, stack, buffers, light);
            draw(player, getParentModel(), false, stack, buffers, light);
        }
    }

    private static void draw(AbstractClientPlayer player, PlayerModel<AbstractClientPlayer> model, boolean right, PoseStack stack, MultiBufferSource buffers, int light) {
        var on = ARMS.get(key(player.getId(), right));
        if (on == null) return;
        boolean slim = player.getSkin().model() == PlayerSkin.Model.SLIM;
        var box = new ArmStain.Box(slim ? HandArmMath.ARM_HALF_SLIM : HandArmMath.ARM_HALF, HandArmMath.ARM_HALF, HandArmMath.ARM_TIP_BLOCKS);
        long now = player.level().getGameTime();
        stack.pushPose();
        (right ? model.rightArm : model.leftArm).translateAndRotate(stack);
        stack.translate((right ? -1 : 1) * (slim ? ASIDE_SLIM : ASIDE), 0, 0);
        int rank = 0;
        for (var stain : on) if (now >= stain.from) lay(stain, box, now, rank++, stack.last(), buffers, light);
        stack.popPose();
    }

    /** Draws what is laid on this player's arms so far. */
    static void flush(int player, MultiBufferSource.BufferSource buffers) {
        for (boolean right : new boolean[]{true, false}) for (var stain : ARMS.getOrDefault(key(player, right), List.of()))
            buffers.endBatch(RenderType.entityCutoutNoCull(stain.picture));
    }

    /**
     * It lies on the bare skin. It is only drawn a little nearer to the eye along the line of sight, over the sleeve of the skin's second
     * layer, so it is seen exactly where it lies. As it goes it loosens: bit after bit comes off and slips down the hand.
     */
    private static void lay(Stain stain, ArmStain.Box box, long now, int rank, PoseStack.Pose pose, MultiBufferSource buffers, int light) {
        var out = buffers.getBuffer(RenderType.entityCutoutNoCull(stain.picture));
        float gone = stain.gone(now), nearer = .021f + rank * .0004f;
        int shade = Math.round(255 - 70 * Math.clamp((now - stain.from) / (float) DRY_TICKS, 0, 1));
        ArmStain.Piece piece = (corners, u, v, normal) -> {
            for (var corner : corners) pose.pose().transformPosition(corner);
            if (pose.pose().transformDirection(new Vector3f(normal)).dot(corners[0]) >= 0) return;
            for (int i = 0; i < 4; i++) {
                var p = corners[i];
                p.mul(1 - nearer / Math.max(.05f, p.length()));
                out.addVertex(p.x, p.y, p.z).setColor(shade, shade, shade, 255).setUv(u[i], v[i]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                        .setNormal(pose, normal.x, normal.y, normal.z);
            }
        };
        if (gone <= 0) { stain.mark.lay(box, 0, 1, 0, 1, 0, piece); return; }
        for (int cell = 0; cell < CELLS * CELLS; cell++) {
            float holds = BodyEffectsRenderer.holds(stain.seed, cell);
            if (holds < gone) continue;
            float u = cell % CELLS / (float) CELLS, v = cell / CELLS / (float) CELLS, step = 1f / CELLS;
            stain.mark.lay(box, u, u + step, v, v + step, holds < gone + .12f ? .02f : 0, piece);
        }
    }
}
