package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.mind.ExcitedLeak;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * The drawn leak alone, laid over whatever face the body has (body.md: a layer on the skin that changes no face). It lies on the card below the mouth:
 * that card's vertices are taken down as the body draws them, so the leak is bent, squeezed and torn exactly as the skin of this frame is.
 */
final class LeakLayer implements VertexConsumer {
    static final String CARD = "face_effect_mouth";
    private static final String FOLDER = "textures/props/leak";
    /** The layers there are: none for a form whose leak starts below the card (house and bean bodies), which shows the wet edge alone. */
    private static final Set<ResourceLocation> DRAWN = new HashSet<>();
    private static final int STRIDE = 12;

    private final ResourceLocation texture;
    private final int alpha;
    private VertexConsumer to;
    private float[] taken = new float[STRIDE * 96];
    private int at = -STRIDE;

    private LeakLayer(ResourceLocation texture, int alpha) { this.texture = texture; this.alpha = alpha; }

    static void reload(ResourceManager manager) {
        DRAWN.clear();
        DRAWN.addAll(manager.listResources(FOLDER, path -> path.getNamespace().equals(MCYukkuri.MOD_ID)).keySet());
    }

    /** What of a leak lies on the skin of this body now, the first spurt or the stream; null for nothing. */
    static LeakLayer of(YukkuriView entity, String id) {
        long over = entity.leakTraceAt();
        if (over < 0) return null;
        long now = entity.level().getGameTime();
        int alpha = ExcitedLeak.streamOpacity(now - over);
        if (alpha == 0) return null;
        var texture = MCYukkuri.id(FOLDER + "/" + id + (now < entity.leakFlowAt() ? "_spurt.png" : "_stream.png"));
        return DRAWN.contains(texture) ? new LeakLayer(texture, alpha) : null;
    }

    /** Draws on into {@code buffer} and takes down what is drawn. */
    VertexConsumer over(VertexConsumer buffer) { to = buffer; return this; }

    void draw(MultiBufferSource buffers) {
        var out = buffers.getBuffer(RenderType.entityTranslucent(texture));
        for (int i = 0; i <= at; i += STRIDE)
            out.addVertex(taken[i], taken[i + 1], taken[i + 2]).setColor(255, 255, 255, alpha).setUv(taken[i + 3], taken[i + 4])
                    .setUv1((int) taken[i + 5], (int) taken[i + 6]).setUv2((int) taken[i + 7], (int) taken[i + 8])
                    .setNormal(taken[i + 9], taken[i + 10], taken[i + 11]);
    }

    private VertexConsumer put(int offset, float... values) {
        System.arraycopy(values, 0, taken, at + offset, values.length);
        return this;
    }
    @Override public VertexConsumer addVertex(float x, float y, float z) {
        to.addVertex(x, y, z);
        at += STRIDE;
        if (at == taken.length) taken = Arrays.copyOf(taken, 2 * at);
        return put(0, x, y, z);
    }
    @Override public VertexConsumer setColor(int r, int g, int b, int a) { to.setColor(r, g, b, a); return this; }
    @Override public VertexConsumer setUv(float u, float v) { to.setUv(u, v); return put(3, u, v); }
    @Override public VertexConsumer setUv1(int u, int v) { to.setUv1(u, v); return put(5, u, v); }
    @Override public VertexConsumer setUv2(int u, int v) { to.setUv2(u, v); return put(7, u, v); }
    @Override public VertexConsumer setNormal(float x, float y, float z) { to.setNormal(x, y, z); return put(9, x, y, z); }
}
