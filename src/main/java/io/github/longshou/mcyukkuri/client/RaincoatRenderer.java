package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.pose.RaincoatShell;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/** Draws the hooded raincoat that {@link RaincoatShell} wrapped round the posed body. Client only. */
final class RaincoatRenderer {
    private static final ResourceLocation TEXTURE = MCYukkuri.id("textures/misc/raincoat_wear.png");
    private static final float INV16 = 1f / 16f;
    private static final Matrix4f CARRY = new Matrix4f();
    private static final Matrix3f CARRY_NORMAL = new Matrix3f();

    private RaincoatRenderer() {}

    static void render(RaincoatShell.Snapshot coat, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (coat == null || coat.quadLength == 0) return;
        float[] q = coat.quads;
        var consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
        boolean carried = coat.carry != null;
        if (carried) {
            pose.pushPose();
            CARRY.set(coat.carry);
            CARRY.m30(CARRY.m30() * INV16);
            CARRY.m31(CARRY.m31() * INV16);
            CARRY.m32(CARRY.m32() * INV16);
            var last = pose.last();
            last.pose().mul(CARRY);
            CARRY.normal(CARRY_NORMAL);
            last.normal().mul(CARRY_NORMAL);
        }
        var last = pose.last();
        var mat = last.pose();
        for (int i = 0; i < coat.quadLength; i += RaincoatShell.QUAD) {
            for (int corner = 0; corner < 4; corner++) {
                int k = i + corner * 8, tone = Math.round(255 * coat.shades[k / 8]);
                consumer.addVertex(mat, q[k] * INV16, q[k + 1] * INV16, q[k + 2] * INV16)
                        .setColor(tone, tone, tone, 255)
                        .setUv(q[k + 3], q[k + 4])
                        .setOverlay(overlay)
                        .setLight(light)
                        .setNormal(last, q[k + 5], q[k + 6], q[k + 7]);
            }
        }
        if (carried) pose.popPose();
    }
}
