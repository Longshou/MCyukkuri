package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.plant.ArmClaw;
import io.github.longshou.mcyukkuri.plant.ArmClawScale;
import io.github.longshou.mcyukkuri.plant.PlantWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;

/**
 * Draws a loading arm's moving parts: the trolley on the rail over the claw, the straight rope from the trolley's pulley down to the claw's
 * ring, and the claw, scaled to the body it holds. The entity's own position is the rider's feet; everything else hangs from it.
 */
public final class ArmClawRenderer extends EntityRenderer<ArmClaw> {
    private static final ResourceLocation OPEN = MCYukkuri.id("block/arm_claw_open"), CLOSED = MCYukkuri.id("block/arm_claw_closed");
    private static final ResourceLocation TROLLEY = MCYukkuri.id("block/loading_arm_trolley");
    private static final ModelResourceLocation OPEN_MODEL = ModelResourceLocation.standalone(OPEN);
    private static final ModelResourceLocation CLOSED_MODEL = ModelResourceLocation.standalone(CLOSED);
    private static final ModelResourceLocation TROLLEY_MODEL = ModelResourceLocation.standalone(TROLLEY);
    private static final ResourceLocation ROPE = MCYukkuri.id("block/loading_arm_rope");
    /** The rope strip is four texture columns (u 6..10 of 16) wide on a cell; it is drawn this wide in blocks. */
    private static final float ROPE_HALF = .045f;
    private static final double PULLEY = 3 / 16.0;

    public ArmClawRenderer(EntityRendererProvider.Context context) { super(context); }

    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(PlantWorld.CLAW.get(), ArmClawRenderer::new);
    }

    public static void models(ModelEvent.RegisterAdditional event) {
        event.register(OPEN_MODEL);
        event.register(CLOSED_MODEL);
        event.register(TROLLEY_MODEL);
    }

    @Override public ResourceLocation getTextureLocation(ArmClaw entity) { return TextureAtlas.LOCATION_BLOCKS; }

    @Override public boolean shouldRender(ArmClaw claw, net.minecraft.client.renderer.culling.Frustum frustum, double x, double y, double z) { return true; }

    @Override public void render(ArmClaw claw, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        var minecraft = Minecraft.getInstance();
        var models = minecraft.getModelManager();
        var renderer = minecraft.getBlockRenderer().getModelRenderer();
        float scale = ArmClawScale.of(claw.gripWidth());
        // Where the jaws sit: closed tips on the rider's head top.
        double jaws = claw.gripHeight() - .05;
        double ring = jaws + scale;
        double railTop = claw.railY() - claw.getY();
        var cutout = buffers.getBuffer(RenderType.cutout());
        int lit = LightTexture.pack(15, 15);

        pose.pushPose();
        pose.translate(0, jaws, 0);
        pose.scale(scale, scale, scale);
        pose.translate(-.5, 0, -.5);
        renderer.renderModel(pose.last(), cutout, null, models.getModel(claw.closed() ? CLOSED_MODEL : OPEN_MODEL), 1, 1, 1, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();

        pose.pushPose();
        pose.translate(0, railTop, 0);
        pose.mulPose(Axis.YP.rotationDegrees(-claw.heading()));
        pose.translate(-.5, 0, -.5);
        renderer.renderModel(pose.last(), cutout, null, models.getModel(TROLLEY_MODEL), 1, 1, 1, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();

        rope(pose, cutout, ring, railTop + PULLEY, light);
    }

    /** Two thin crossed strips from the claw ring up to the pulley, cut into one-block lengths because the atlas strip cannot be repeated. */
    private static void rope(PoseStack pose, VertexConsumer out, double from, double to, int light) {
        var sprite = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(ROPE);
        float u0 = sprite.getU(6 / 16f), u1 = sprite.getU(10 / 16f);
        var last = pose.last();
        for (double y = from; y < to - 1e-4; y += 1) {
            float y0 = (float) y, y1 = (float) Math.min(to, y + 1);
            float v0 = sprite.getV((float) (1 - (y1 - y0))), v1 = sprite.getV(1f);
            for (int axis = 0; axis < 2; axis++) {
                float ax = axis == 0 ? ROPE_HALF : 0, az = axis == 0 ? 0 : ROPE_HALF;
                quad(out, last, -ax, y0, -az, ax, y0, az, ax, y1, az, -ax, y1, -az, u0, u1, v0, v1, light);
                quad(out, last, ax, y0, az, -ax, y0, -az, -ax, y1, -az, ax, y1, az, u0, u1, v0, v1, light);
            }
        }
    }

    private static void quad(VertexConsumer out, PoseStack.Pose pose, float x0, float y0, float z0, float x1, float y1, float z1,
                             float x2, float y2, float z2, float x3, float y3, float z3, float u0, float u1, float v0, float v1, int light) {
        vertex(out, pose, x0, y0, z0, u0, v1, light);
        vertex(out, pose, x1, y1, z1, u1, v1, light);
        vertex(out, pose, x2, y2, z2, u1, v0, light);
        vertex(out, pose, x3, y3, z3, u0, v0, light);
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, float u, float v, int light) {
        out.addVertex(pose, x, y, z).setColor(255, 255, 255, 255).setUv(u, v).setLight(light).setNormal(pose, 0, 1, 0);
    }
}
