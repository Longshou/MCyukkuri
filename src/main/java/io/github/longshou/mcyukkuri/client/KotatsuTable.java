package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.headwear.Headwear;
import io.github.longshou.mcyukkuri.rare.KotatsuRules;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.phys.Vec3;

/** What a kotatsu Marisa's table shows beside its cloth and wood: the glowing heater, the light it throws round her, and the pot of stew.
 *  Everything follows the synced table bits ({@link Headwear#visual}); it changes over some ticks, so nothing jumps or flickers. */
final class KotatsuTable {
    /** Where the pot stands on the board, in model units: its foot, near the edge over her face (KotatsuLife.POT is its middle). */
    static final float POT_Y = 12.42f, POT_Z = -3.9f;
    /** Height of the broth over the floor of the pot, which it sinks by when it is eaten (blocks), and of the open broth over the foot (units). */
    private static final float DEPTH = 1.15f / 16, BROTH = 2.1f;
    /** Blocks the light reaches, and the ticks a change of the fire or the pot takes. */
    private static final float REACH = 3.6f, FIRE_TICKS = 30, POT_TICKS = 9;
    /** Beyond this many blocks from the camera the light on the ground is not drawn. */
    private static final double SEEN = 40;
    private static final int RELIST = 20;

    private static final class Look {
        float fire, redness, shownPot, broth, clock = Float.NaN;
        int stage;
        float since;
        BlockPos at;
        long listed;
        List<Lit> round = List.of();
    }
    /** One face of a block near her, as the block model draws it. */
    private record Lit(BlockPos at, BakedQuad quad, Vec3 offset, int tint) {}
    private static final Map<YukkuriView, Look> LOOKS = new WeakHashMap<>();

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

    /** Heater and pot, in the body's own model space; {@code model} still holds the pose it was drawn in. */
    static void render(YukkuriView body, YukkuriModel model, RenderType glow, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var look = look(body, partial);
        if (look == null) return;
        int headwear = body.visibleHeadwear();
        if (look.fire > .01f) model.kotatsuGlow(pose, buffers.getBuffer(glow), overlay, headwear, look.fire, look.redness);
        if (look.shownPot <= .02f || !body.hasVisibleAccessory()) return;
        float time = body.level().getGameTime() % 24000 + partial;
        pose.pushPose();
        pose.mulPose(model.kotatsuBoard(headwear));
        pose.translate(0, POT_Y / 16, POT_Z / 16);
        // It pops up: a little too tall and thin at first, then its own shape.
        float pop = Math.clamp((time - look.since) / POT_TICKS, 0, 1), swing = Mth.sin(pop * Mth.PI) * .16f, size = look.shownPot;
        pose.scale(size * (1 - swing * .6f), size * (1 + swing), size * (1 - swing * .6f));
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
        float size = switch (stage) { case KotatsuRules.POT_NONE -> 0; case 1 -> .5f; case 2 -> .75f; default -> 1; };
        float broth = switch (stage) { case KotatsuRules.POT_NONE, KotatsuRules.POT_EMPTY -> 0; case 1 -> .35f; case 2 -> .7f; case KotatsuRules.POT_FULL -> 1;
            case 4 -> .62f; default -> .3f; };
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
