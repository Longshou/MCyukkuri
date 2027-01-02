package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.math.Axis;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.HatScale;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.util.Mth;

/** An individual's live model in a box: drawn as is by the shop and the viewer, and turned by hand in the pet window. */
final class ModelPreview {
    static final float INITIAL_YAW = 18, INITIAL_PITCH = 12;
    private static final long DOUBLE_CLICK_MS = 300;
    private float yaw = INITIAL_YAW, pitch = INITIAL_PITCH, zoom = 1;
    private long clicked;
    private boolean dragging;

    void draw(GuiGraphics g, YukkuriEntity entity, int x, int y, int w, int h) {
        drawModel(g, entity, x, y, w, h, yaw, pitch, zoom);
    }

    /** A press on the model: holding turns it, a second press straight after puts the view back. */
    void press() {
        long now = Util.getMillis();
        if (now - clicked < DOUBLE_CLICK_MS) {
            yaw = INITIAL_YAW;
            pitch = INITIAL_PITCH;
            zoom = 1;
        }
        clicked = now;
        dragging = true;
    }

    boolean release() {
        boolean handled = dragging;
        dragging = false;
        return handled;
    }

    boolean drag(double dx, double dy) {
        if (!dragging) return false;
        yaw = Mth.wrapDegrees(yaw + (float) dx * 2);
        pitch = Mth.wrapDegrees(pitch + (float) dy * 2);
        return true;
    }

    void zoom(double wheel) {
        zoom = Mth.clamp((float) (zoom * Math.pow(1.12, wheel)), .5f, 2.5f);
    }

    /** The real individual's live model fitted into a box (also the shop's live-row portraits). */
    static void drawModel(GuiGraphics g, YukkuriEntity entity, int x, int y, int w, int h,
                                  float yaw, float pitch, float zoom) {
        drawModel(g, entity, x, y, w, h, yaw, pitch, zoom,
                Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
    }

    /** The same box on a caller's own partial tick, so the menu can scrub and slow its preview. */
    static void drawModel(GuiGraphics g, YukkuriEntity entity, int x, int y, int w, int h,
                                  float yaw, float pitch, float zoom, float partial) {
        var mc = Minecraft.getInstance();
        var renderer = (YukkuriRenderer) mc.getEntityRenderDispatcher().getRenderer(entity);
        float bodyYaw = Mth.rotLerp(partial, entity.previousBodyYaw(), entity.bodyYaw());
        float bodyHeight = entity.getBbHeight();
        // Collision size describes the body. Leave room for Marisa's crown and the wider aquatic brim.
        float hatRoom = HatScale.wearingHat(entity) ? HatScale.HAT_WIDTH_ROOM * HatScale.factor(entity.subspeciesFlags()) : 1;
        float visualHeight = bodyHeight * Math.max(entity.broodCount() > 0 ? 2.8f : 1.8f, 1.8f * hatRoom);
        float scale = zoom * Math.min(h / visualHeight, w / (entity.getBbWidth() * 1.6f * hatRoom));
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x + w / 2f, y + h * .5f, 50);
        pose.scale(scale, scale, -scale);
        pose.mulPose(Axis.ZP.rotationDegrees(180));
        pose.mulPose(Axis.XP.rotationDegrees(pitch));
        pose.mulPose(Axis.YP.rotationDegrees(yaw + bodyYaw - 180));
        pose.translate(0, -visualHeight * .38f, 0);
        Lighting.setupForEntityInInventory();
        try {
            renderer.renderPreview(entity, partial, pose, g.bufferSource(), LightTexture.FULL_BRIGHT);
            g.flush();
        } finally {
            Lighting.setupFor3DItems();
            pose.popPose();
        }
    }
}
