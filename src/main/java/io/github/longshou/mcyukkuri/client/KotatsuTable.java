package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.headwear.Headwear;
import io.github.longshou.mcyukkuri.rare.KotatsuPotAim;
import io.github.longshou.mcyukkuri.rare.KotatsuRules;
import io.github.longshou.mcyukkuri.status.Identity;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** What a kotatsu Marisa's table shows beside its cloth and wood: the glowing heater, the light it throws round her, and the pot of stew.
 *  Everything follows the synced table bits ({@link Headwear#visual}); it changes over some ticks, so nothing jumps or flickers. */
final class KotatsuTable {
    /** Height of the broth over the floor of the pot, which it sinks by when it is eaten (blocks), and of the open broth over the foot (units). */
    private static final float DEPTH = KotatsuPotAim.BROTH_DEPTH / 16, BROTH = 2.1f;
    /** Blocks the light reaches, and the ticks a change of the fire or the pot takes. */
    private static final float REACH = 3.6f, FIRE_TICKS = 30, POT_TICKS = 9;
    /** Beyond this many blocks from the camera the light on the ground is not drawn. */
    private static final double SEEN = 40;
    private static final int RELIST = 20;
    private static final int HINT_MARGIN = 84;

    private static final class Look {
        float fire, redness, shownPot, broth, clock = Float.NaN;
        int stage;
        float since;
        BlockPos at;
        long listed;
        List<Lit> round = List.of();
        final Matrix4f potToEntity = new Matrix4f();
        Vec3 drawnAt = Vec3.ZERO;
        long drawnTick = -1;
        boolean hasPot;
    }
    /** One face of a block near her, as the block model draws it. */
    private record Lit(BlockPos at, BakedQuad quad, Vec3 offset, int tint) {}
    private static final Map<YukkuriView, Look> LOOKS = new WeakHashMap<>();

    static void hook(IEventBus modBus) {
        modBus.addListener(RegisterGuiLayersEvent.class,
                event -> event.registerAbove(VanillaGuiLayers.SELECTED_ITEM_NAME, MCYukkuri.id("kotatsu_stew"), KotatsuTable::renderHint));
    }

    /** The kotatsu Marisa whose drawn pot is under the player's crosshair within interaction reach, or null. */
    static YukkuriView pickPot(Minecraft mc) {
        var player = mc.player;
        var level = mc.level;
        if (level == null || player == null || player.isSpectator() || LOOKS.isEmpty()) return null;
        Vec3 from = player.getEyePosition();
        Vec3 view = player.getViewVector(1f);
        Vector3f lookDir = view.toVector3f();
        double reach = Math.max(5, player.entityInteractionRange());
        var wall = level.clip(new ClipContext(from, from.add(view.scale(reach)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        double maxDist = wall.getType() == HitResult.Type.MISS ? reach : wall.getLocation().distanceTo(from);
        var hitEntity = mc.hitResult instanceof EntityHitResult entityHit ? entityHit.getEntity() : null;
        double hitEntityDist = mc.hitResult instanceof EntityHitResult entityHit ? entityHit.getLocation().distanceTo(from) : Double.POSITIVE_INFINITY;
        long now = level.getGameTime();
        YukkuriView best = null;
        double bestDist = maxDist;
        for (var entry : LOOKS.entrySet()) {
            var look = entry.getValue();
            if (!look.hasPot || look.drawnTick < now - 2 || look.drawnTick > now) continue;
            var body = entry.getKey();
            if (!body.isAlive() || body.isRemoved() || body.level() != level
                    || body.subspeciesKind() != SubspeciesLife.Kind.KOTATSU_MARISA || !body.hasVisibleAccessory()) continue;
            if (Headwear.kotatsuPot(body.visibleHeadwear()) == KotatsuRules.POT_NONE) continue;
            if (body.distanceToSqr(player.position()) > reach * reach) continue;
            double dist = KotatsuPotAim.hitDistance(look.potToEntity, look.broth, from.subtract(look.drawnAt).toVector3f(), lookDir);
            if (dist > bestDist) continue;
            if (hitEntity != null && hitEntity != body && hitEntityDist < dist) continue;
            best = body;
            bestDist = dist;
        }
        return best;
    }

    /** Same HUD bar style as {@link ShearSiteClient}: shown when aiming empty-handed or with a bowl at a ripe pot. */
    private static void renderHint(GuiGraphics g, DeltaTracker delta) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (mc.level == null || player == null || player.isSpectator() || mc.screen != null || mc.options.hideGui || CareWheelHud.active()) return;
        if (HandHoldClient.hasEnding()) return;
        var main = player.getMainHandItem();
        boolean bothEmpty = main.isEmpty() && player.getOffhandItem().isEmpty();
        boolean hasBowl = main.is(Items.BOWL) || (main.isEmpty() && player.getOffhandItem().is(Items.BOWL));
        if (!bothEmpty && !hasBowl) return;
        var target = pickPot(mc);
        if (target == null || (target.visibleHeadwear() & Headwear.KOTATSU_STEW) == 0 || target.visibleStiff()) return;
        if (!hasBowl && !target.kotatsuPotAccessible()) return;
        if (Identity.STOCK.translationKey().equals(target.identityTranslationKey())) return;

        var where = Component.translatable("stew.mcyukkuri.pot");
        var button = mc.options.keyUse.getTranslatedKeyMessage();
        var state = Component.translatable("stew.mcyukkuri.take");
        var font = mc.font;
        int gap = 6;
        int cap = font.width(button) + 6;
        int w = font.width(where) + gap + cap + gap + font.width(state);
        int x = (g.guiWidth() - w) / 2, y = g.guiHeight() - HINT_MARGIN;
        g.fill(x - 7, y - 5, x + w + 7, y + 13, WheelPalette.FILL_DEAD);
        g.renderOutline(x - 7, y - 5, w + 14, 18, WheelPalette.FILL_HOVER);
        g.drawString(font, where, x, y, WheelPalette.TEXT, false);
        x += font.width(where) + gap;
        g.fill(x, y - 2, x + cap, y + 10, WheelPalette.FILL_HOVER);
        g.drawString(font, button, x + 3, y, WheelPalette.TEXT_HOVER, false);
        g.drawString(font, state, x + cap + gap, y, WheelPalette.TEXT, false);
    }

    /** How much heater light falls on a body here, as a block light level; several burning tables do not add up. */
    static int lit(YukkuriView body, int packed) {
        if (LOOKS.isEmpty()) return packed;
        float light = 0;
        for (var table : LOOKS.entrySet()) {
            if (table.getValue().fire <= 0 || table.getKey().level() != body.level()) continue;
            double far = Math.sqrt(table.getKey().position().distanceToSqr(body.position()));
            light = Math.max(light, table.getValue().fire * (float) (14 - 2.6 * far));
        }
        return LightTexture.pack(Math.max(LightTexture.block(packed), (int) light), LightTexture.sky(packed));
    }

    /** The light on the ground and walls round her, drawn at the entity's own place: each lit face once more, added on in the colour of the fire. */
    static void round(YukkuriView body, float partial, PoseStack pose, MultiBufferSource buffers) {
        var look = look(body, partial);
        if (look == null || look.fire <= .01f) return;
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vec3 here = body.getPosition(partial);
        if (camera.distanceToSqr(here) > SEEN * SEEN) return;
        long now = body.level().getGameTime();
        if (!body.blockPosition().equals(look.at) || now - look.listed >= RELIST) {
            look.at = body.blockPosition();
            look.listed = now;
            look.round = faces(body, look.at);
        }
        var buffer = buffers.getBuffer(RenderType.eyes(TextureAtlas.LOCATION_BLOCKS));
        var last = pose.last();
        Vec3 heater = new Vec3(0, .45 * body.growthScale() * body.getScale(), 0);
        for (var face : look.round) {
            int[] v = face.quad.getVertices();
            int stride = v.length / 4;
            var normal = face.quad.getDirection().getNormal();
            Vec3 corner = Vec3.atLowerCornerOf(face.at).add(face.offset).subtract(here);
            for (int k = 0; k < 4; k++) {
                int i = k * stride;
                double x = corner.x + Float.intBitsToFloat(v[i]), y = corner.y + Float.intBitsToFloat(v[i + 1]), z = corner.z + Float.intBitsToFloat(v[i + 2]);
                double dx = heater.x - x, dy = heater.y - y, dz = heater.z - z, far = Math.sqrt(dx * dx + dy * dy + dz * dz);
                float facing = (float) Math.max(0, (dx * normal.getX() + dy * normal.getY() + dz * normal.getZ()) / Math.max(.05, far));
                float near = Math.max(0, 1 - (float) far / REACH);
                float light = look.fire * near * near * (.35f + .65f * facing) * 1.6f;
                buffer.addVertex(last.pose(), (float) x + normal.getX() * .004f, (float) y + normal.getY() * .004f, (float) z + normal.getZ() * .004f)
                        .setColor(channel(light, face.tint >> 16, 1), channel(light, face.tint >> 8, Mth.lerp(look.redness, .66f, .42f)),
                                channel(light, face.tint, Mth.lerp(look.redness, .30f, .14f)), 255)
                        .setUv(Float.intBitsToFloat(v[i + 4]), Float.intBitsToFloat(v[i + 5]))
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(last, 0, 1, 0);
            }
        }
    }
    /** A green or blue ground still shows the fire's own colour: half of its tint is let go. */
    private static int channel(float light, int tint, float share) { return Math.clamp((int) (light * share * (.5f * (tint & 255) + 127)), 0, 255); }

    /** The open faces of the blocks round {@code middle} that look toward her. */
    private static List<Lit> faces(YukkuriView body, BlockPos middle) {
        var out = new ArrayList<Lit>();
        var level = body.level();
        var minecraft = Minecraft.getInstance();
        var random = RandomSource.create();
        int reach = Mth.ceil(REACH);
        for (var at : BlockPos.betweenClosed(middle.offset(-reach, -2, -reach), middle.offset(reach, 2, reach))) {
            var state = level.getBlockState(at);
            if (state.getRenderShape() != RenderShape.MODEL) continue;
            var pos = at.immutable();
            var model = minecraft.getBlockRenderer().getBlockModel(state);
            Vec3 offset = state.getOffset(level, pos);
            for (int d = 0; d <= Direction.values().length; d++) {
                var side = d == Direction.values().length ? null : Direction.from3DDataValue(d);
                if (side != null && !Block.shouldRenderFace(state, level, pos, side, pos.relative(side))) continue;
                random.setSeed(state.getSeed(pos));
                for (var quad : model.getQuads(state, side, random)) {
                    var normal = quad.getDirection().getNormal();
                    Vec3 toward = Vec3.atCenterOf(middle).subtract(Vec3.atCenterOf(pos));
                    if (quad.getDirection() != Direction.UP && toward.x * normal.getX() + toward.y * normal.getY() + toward.z * normal.getZ() <= 0) continue;
                    out.add(new Lit(pos, quad, offset, quad.isTinted() ? minecraft.getBlockColors().getColor(state, level, pos, quad.getTintIndex()) : -1));
                }
            }
        }
        return out;
    }

    /** Heater and pot, in the body's own model space; {@code model} still holds the pose it was drawn in. {@code start} is null for previews. */
    static void render(YukkuriView body, YukkuriModel model, RenderType glow, float partial, Matrix4f start, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var look = look(body, partial);
        if (look == null) return;
        int headwear = body.visibleHeadwear();
        if (look.fire > .01f) model.kotatsuGlow(pose, buffers.getBuffer(glow), overlay, headwear, look.fire, look.redness);
        if (look.shownPot <= .02f || !body.hasVisibleAccessory()) {
            if (start != null) look.hasPot = false;
            return;
        }
        float time = body.level().getGameTime() % 24000 + partial;
        pose.pushPose();
        pose.mulPose(model.kotatsuBoard(headwear));
        pose.translate(0, KotatsuPotAim.POT_Y / 16, KotatsuPotAim.POT_Z / 16);
        // It pops up: a little too tall and thin at first, then its own shape.
        float pop = Math.clamp((time - look.since) / POT_TICKS, 0, 1), swing = Mth.sin(pop * Mth.PI) * .16f, size = look.shownPot;
        pose.scale(size * (1 - swing * .6f), size * (1 + swing), size * (1 - swing * .6f));
        if (start != null) {
            look.potToEntity.set(start).invert().mul(pose.last().pose()).scale(1f / 16f);
            look.drawnAt = body.getPosition(partial);
            look.drawnTick = body.level().getGameTime();
            look.hasPot = true;
        }
        if (look.broth <= .02f) PropModels.render("kotatsu_stew_pot", 0, pose, buffers, light, overlay);
        else PropModels.renderShiftedPart("kotatsu_stew_pot", "stew", -DEPTH * (1 - look.broth), pose, buffers, light, overlay);
        if (look.broth > .3f && look.stage >= KotatsuRules.POT_FULL) steam(time, look.broth, pose, buffers, light);
        pose.popPose();
    }

    /** Three soft white puffs that rise off the broth and thin out, one after another. */
    private static void steam(float time, float strength, PoseStack pose, MultiBufferSource buffers, int light) {
        var buffer = buffers.getBuffer(RenderType.entityTranslucent(MCYukkuri.id("textures/props/body_cavity_white.png")));
        for (int k = 0; k < 4; k++) {
            float t = (time / 46 + k / 4f) % 1;
            float alpha = Mth.sin(t * Mth.PI) * .26f * strength, half = .22f + .42f * t;
            float x = Mth.sin(t * 4 + k * 2.1f) * .9f + (k % 2 == 0 ? .8f : -.7f), z = Mth.cos(t * 3 + k * 1.7f) * .8f, y = BROTH + 1.5f + 7.5f * t;
            pose.pushPose();
            pose.translate(x / 16, y / 16, z / 16);
            pose.mulPose(Axis.YP.rotationDegrees(40 * k + 60 * t));
            cube(buffer, pose.last(), half / 16, (int) (255 * alpha), light);
            pose.popPose();
        }
    }
    private static void cube(VertexConsumer buffer, PoseStack.Pose at, float half, int alpha, int light) {
        for (var side : Direction.values()) {
            var n = side.getNormal();
            // Two axes across the face, turned so that it looks outwards.
            float ax = n.getY(), ay = n.getZ(), az = n.getX(), bx = n.getY() * az - n.getZ() * ay, by = n.getZ() * ax - n.getX() * az, bz = n.getX() * ay - n.getY() * ax;
            for (int[] c : new int[][]{{-1, -1}, {1, -1}, {1, 1}, {-1, 1}})
                buffer.addVertex(at.pose(), (n.getX() + ax * c[0] + bx * c[1]) * half, (n.getY() + ay * c[0] + by * c[1]) * half, (n.getZ() + az * c[0] + bz * c[1]) * half)
                        .setColor(255, 252, 246, alpha).setUv(.5f, .5f).setOverlay(OverlayTexture.NO_OVERLAY)
                        .setLight(light).setNormal(at, 0, 1, 0);
        }
    }

    /** This table as it stands this frame, or null for a body that has none. */
    private static Look look(YukkuriView body, float partial) {
        if (body.subspeciesKind() != SubspeciesLife.Kind.KOTATSU_MARISA) return null;
        int table = body.visibleHeadwear();
        var look = LOOKS.computeIfAbsent(body, key -> new Look());
        float time = body.level().getGameTime() % 24000 + partial, passed = Float.isNaN(look.clock) ? 1000 : Math.max(0, time - look.clock);
        look.clock = time;
        boolean burns = (table & Headwear.KOTATSU_GLOW) != 0, high = (table & Headwear.KOTATSU_HIGH) != 0;
        look.fire = Mth.approach(look.fire, burns ? high ? 1 : .5f : 0, passed / FIRE_TICKS);
        if (burns) look.redness = Mth.approach(look.redness, high ? 0 : 1, passed / FIRE_TICKS);
        int stage = Headwear.kotatsuPot(table);
        if (stage != look.stage) {
            look.stage = stage;
            look.since = time;
        }
        float size = KotatsuPotAim.size(stage);
        float broth = KotatsuPotAim.broth(stage);
        look.shownPot = Mth.approach(look.shownPot, size, passed / POT_TICKS);
        look.broth = Mth.approach(look.broth, broth, passed / (2 * POT_TICKS));
        return look;
    }

    /** A mouthful out of such a pot: the stew that has no bowl of its own is held as a mushroom, not as a bowl. */
    static boolean mouthful(ItemStack held) {
        if (!held.is(Items.MUSHROOM_STEW)) return false;
        var food = held.getFoodProperties(null);
        return food != null && food.usingConvertsTo().isEmpty();
    }

    /** Shifts what is drawn onto the lit twin of its texture, which lies one swatch to the right (placement-fit kotatsu.py warm_paint). */
    record Kindled(VertexConsumer to) implements VertexConsumer {
        private static final float SWATCH = 1 / 16f;
        @Override public VertexConsumer addVertex(float x, float y, float z) { to.addVertex(x, y, z); return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { to.setColor(r, g, b, a); return this; }
        @Override public VertexConsumer setUv(float u, float v) { to.setUv(u + SWATCH, v); return this; }
        @Override public VertexConsumer setUv1(int u, int v) { to.setUv1(u, v); return this; }
        @Override public VertexConsumer setUv2(int u, int v) { to.setUv2(u, v); return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { to.setNormal(x, y, z); return this; }
    }

    private KotatsuTable() {}
}
