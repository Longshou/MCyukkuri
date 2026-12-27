package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.Arrays;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Inner caps and rims of damaged headwear, held back until the cloth around them is drawn. They use their own texture,
 * and an immediate buffer source ends the buffer in use the moment another texture's buffer is requested: cloth and caps
 * written interleaved crash the client ("Not building!"). Cells are queued while the cloth is drawn and written afterwards.
 */
final class HatCapQueue {
    private static final int FLOATS_PER_CELL = 15; // 4 corners * xyz + normal xyz
    private static final int INTS_PER_CELL = 4;    // poseIndex, color, light, overlay
    private static final int[][] TRIANGLES = {{0, 1, 2}, {0, 2, 3}};

    private final ArrayList<Matrix4f> poses = new ArrayList<>();
    private final ArrayList<Matrix3f> normalMatrices = new ArrayList<>();
    private int poseCount;
    private float[] floats = new float[16 * FLOATS_PER_CELL];
    private int[] ints = new int[16 * INTS_PER_CELL];
    private int count;
    private final Vector3f normal = new Vector3f();

    /** Queue one quad cell: four corners in model units (sixteenths of a block), a tint and the face normal. */
    void add(PoseStack.Pose transform, Vector3f[] points, int color, int light, int overlay, Vector3f n) {
        if (poseCount == 0 || !poses.get(poseCount - 1).equals(transform.pose())
                || !normalMatrices.get(poseCount - 1).equals(transform.normal())) {
            if (poseCount == poses.size()) {
                poses.add(new Matrix4f(transform.pose()));
                normalMatrices.add(new Matrix3f(transform.normal()));
            } else {
                poses.get(poseCount).set(transform.pose());
                normalMatrices.get(poseCount).set(transform.normal());
            }
            poseCount++;
        }
        int f = count * FLOATS_PER_CELL;
        if (f + FLOATS_PER_CELL > floats.length) {
            floats = Arrays.copyOf(floats, floats.length * 2);
            ints = Arrays.copyOf(ints, ints.length * 2);
        }
        for (int k = 0; k < 4; k++) {
            floats[f + k * 3] = points[k].x;
            floats[f + k * 3 + 1] = points[k].y;
            floats[f + k * 3 + 2] = points[k].z;
        }
        floats[f + 12] = n.x;
        floats[f + 13] = n.y;
        floats[f + 14] = n.z;
        int i = count * INTS_PER_CELL;
        ints[i] = poseCount - 1;
        ints[i + 1] = color;
        ints[i + 2] = light;
        ints[i + 3] = overlay;
        count++;
    }

    void clear() {
        count = 0;
        poseCount = 0;
    }

    /** Write every queued cell into the cap texture's buffer. Call only once nothing more is written to the cloth's buffer. */
    void draw(MultiBufferSource buffers) {
        if (count == 0) return;
        try {
            VertexConsumer buffer = buffers.getBuffer(RenderType.entityCutoutNoCull(HatDamageFaces.INNER_TEXTURE));
            for (int c = 0; c < count; c++) {
                int f = c * FLOATS_PER_CELL, i = c * INTS_PER_CELL;
                Matrix4f pose = poses.get(ints[i]);
                Matrix3f normalMatrix = normalMatrices.get(ints[i]);
                int color = ints[i + 1], light = ints[i + 2], overlay = ints[i + 3];
                normalMatrix.transform(normal.set(floats[f + 12], floats[f + 13], floats[f + 14])).normalize();
                int r = color >> 16 & 255, g = color >> 8 & 255, b = color & 255;
                // Two triangles, each written as a quad with its third corner repeated, like the cloth around them.
                for (int[] triangle : TRIANGLES) {
                    for (int corner = 0; corner < 4; corner++) {
                        int k = f + triangle[Math.min(corner, 2)] * 3;
                        buffer.addVertex(pose, floats[k] / 16, floats[k + 1] / 16, floats[k + 2] / 16).setColor(r, g, b, 255)
                                .setUv(.5f, .5f).setOverlay(overlay).setLight(light).setNormal(normal.x, normal.y, normal.z);
                    }
                }
            }
        } finally {
            clear();
        }
    }
}
