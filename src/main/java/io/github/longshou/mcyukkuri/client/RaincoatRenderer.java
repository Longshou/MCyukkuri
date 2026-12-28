package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.pose.RaincoatShell;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

/** Draws the hooded raincoat that {@link RaincoatShell} wrapped round the posed body. Client only. */
final class RaincoatRenderer {
    private static final ResourceLocation TEXTURE = MCYukkuri.id("textures/misc/raincoat_wear.png");

    private RaincoatRenderer() {}

    static void render(RaincoatShell coat, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (coat == null || coat.length() == 0) return;
        float[] mesh = coat.vertices();
        var consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
        var last = pose.last();
        for (int i = 0; i < coat.length(); i += RaincoatShell.TRIANGLE) for (int corner = 0; corner < 4; corner++) {
            int k = i + Math.min(corner, 2) * 8;
            consumer.addVertex(last.pose(), mesh[k] / 16, mesh[k + 1] / 16, mesh[k + 2] / 16).setColor(255, 255, 255, 255)
                    .setUv(mesh[k + 3], mesh[k + 4]).setOverlay(overlay).setLight(light).setNormal(last, mesh[k + 5], mesh[k + 6], mesh[k + 7]);
        }
    }
}
