package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.longshou.mcyukkuri.body.PaperCeiling;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.headwear.HatScale;
import io.github.longshou.mcyukkuri.headwear.Headwear;
import io.github.longshou.mcyukkuri.human.GarbageBinBlock;
import io.github.longshou.mcyukkuri.pose.BrimTip;
import io.github.longshou.mcyukkuri.pose.WallYield;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockCollisions;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** The block collision faces beside a body, measured each frame: its loose parts are drawn on their free side ({@link WallYield}),
 *  its rigid headwear and a limb held out end at a wall ({@link WallCut}), and a hat in an embrace is pushed off the other's head and hat ({@link BrimTip}), while the
 *  body keeps its own collision box. */
final class WallClearance {
    private double[] boxes = new double[48];
    private int boxCount;
    private AABB sweep;
    private BlockPos reachedBin;
    private final Shapes.DoubleLineConsumer collectBox = this::collectBox;
    private final BiFunction<BlockPos.MutableBlockPos, VoxelShape, Boolean> collectShape = this::collectShape;
    private final List<WallYield.Face> faces = new ArrayList<>();
    private double paperCeiling;
    private float originX, originY, originZ;
    private float low, high;
    private final Tuck tuck = new Tuck();
    private final WallCut walls = new WallCut();
    private final Cut cut = new Cut();
    private BrimTip brim;
    private BrimTip.Push push;
    private boolean free;
    private final List<Beside> besides = new ArrayList<>();
    private int besideCount;
    private double now;
    private final Matrix4f hatFrame = new Matrix4f(), toHat = new Matrix4f(), headFrame = new Matrix4f();
    private final Vector3f pressed = new Vector3f();

    /** One neighbour the brim can meet: its crown shapes, where its head and hat were drawn, and the face that presses its hair. */
    private static final class Beside {
        final float[][] crowns = new float[3][];
        final Matrix4f[] frames = {new Matrix4f(), new Matrix4f(), new Matrix4f()};
        PartnerProjection at;
        WallYield.Face face;
        float x, y, z;
    }

    static WallYield.Bounds bounds(YukkuriView entity, YukkuriModel model) {
        double scale = entity.getScale() * entity.growthScale();
        // Rest bounds plus room for the animated swing, lean and bounce.
        double motion = scale / 4;
        int headwear = entity.visibleHeadwear();
        var junk = Headwear.visualJunk(headwear);
        double wornScale = junk == null ? HatScale.factor(entity.subspeciesFlags()) : 1;
        // Skinned headwear, including the house forms, is among the live model's loose parts.
        var loose = model.restLooseBounds();
        double reach = scale * Math.max(1, wornScale) * loose[0] / 16, top = scale * Math.max(1, wornScale) * loose[1] / 16;
        String prop = junk == null ? entity.subspeciesKind().hatProp() : "junk_" + junk.id();
        if (prop != null && (junk != null || entity.hasVisibleAccessory() || Headwear.visualLevel(headwear) == 3)) {
            // A hat drawn as a prop is not part of the live model.
            var bounds = PropModels.bounds(prop, 8);
            var low = new Vector3f((float)bounds.minX, (float)bounds.minY, (float)bounds.minZ);
            var high = new Vector3f((float)bounds.maxX, (float)bounds.maxY, (float)bounds.maxZ);
            if (junk != null) PropModels.anchor(prop, entity.assetId()).matrix().transformAab(low, high, low, high);
            reach = Math.max(reach, scale * wornScale * Math.hypot(Math.max(-low.x, high.x), Math.max(-low.z, high.z)));
            top = Math.max(top, scale * Math.max(high.y, high.y * wornScale));
        }
        return new WallYield.Bounds(reach + motion, -motion, top + motion);
    }

    WallClearance nearby(YukkuriEntity source, YukkuriModel model, String action, float partial, Matrix4f origin, boolean paper) {
        YukkuriView entity = source;
        var projection = PoseNeighbors.projection(entity);
        var bounds = projection == null ? bounds(entity, model) : projection.bounds(entity);
        double reach = bounds.reach();
        double feetX = Mth.lerp(partial, source.xOld, source.getX());
        double feetY = Mth.lerp(partial, source.yOld, source.getY());
        double feetZ = Mth.lerp(partial, source.zOld, source.getZ());
        paperCeiling = paper ? PaperCeiling.height(source, new Vec3(feetX, feetY, feetZ)) : Double.POSITIVE_INFINITY;
        sweep = new AABB(feetX - reach, feetY, feetZ - reach, feetX + reach, feetY + bounds.high(), feetZ + reach);
        double bodyTop = feetY + source.getBbHeight();
        boxCount = 0;
        // The bin's solid collision box spans its open mouth. A reaching tuft keeps the authored pose there.
        var bin = Behaviors.BRAID_EAT_BIN.equals(action) ? entity.braidMealBin() : null;
        if (bin != null) {
            var state = entity.level().getBlockState(bin);
            if (!(state.getBlock() instanceof GarbageBinBlock) || !state.getValue(GarbageBinBlock.TIPPED)) bin = null;
        }
        reachedBin = bin;
        var collisions = new BlockCollisions<>(entity.level(), source, sweep, false, collectShape);
        while (collisions.hasNext()) collisions.next();
        faces.clear();
        walls.clear();
        low = Float.POSITIVE_INFINITY;
        high = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < boxCount; i += 6) {
            double minX = boxes[i], minY = boxes[i + 1], minZ = boxes[i + 2];
            double maxX = boxes[i + 3], maxY = boxes[i + 4], maxZ = boxes[i + 5];
            double px = Mth.clamp(feetX, minX, maxX), pz = Mth.clamp(feetZ, minZ, maxZ);
            // A shape over the body axis is a floor or ceiling, and an overhead box (carton roof, burrow ceiling,
            // tabletop) only forms a side face where a wall below it actually blocks the body. Side faces use the nearest
            // point on the shape, giving a continuous separating plane around the outside of a corner.
            if (feetX == px && feetZ == pz) continue;
            double x = px - feetX, z = pz - feetZ;
            double distance = Math.hypot(x, z);
            if (distance >= reach || minY >= bodyTop && !wallBelow(px, pz, bodyTop)) continue;
            add(new WallYield.Face((float)(x / distance), (float)(z / distance), (float)Math.max(0, distance - 1.0 / 1024),
                    (float)(minY - feetY), (float)(maxY - feetY)));
            walls.add((float)(minX - feetX), (float)(minY - feetY), (float)(minZ - feetZ),
                    (float)(maxX - feetX), (float)(maxY - feetY), (float)(maxZ - feetZ));
        }
        besideCount = 0;
        brim = null;
        push = null;
        if (projection != null) {
            free = givesWay(entity);
            PoseNeighbors.beside(source, partial, bounds, this, free);
            now = entity.level().getGameTime() + (double)partial;
            if (besideCount > 0 || !projection.push.settled()) {
                brim = model.brim();
                push = projection.push;
            } else {
                // A level hat keeps its clock running, so it follows softly when a neighbour turns up.
                projection.push.rest(free, now);
            }
        }
        originX = origin.m30();
        originY = origin.m31();
        originZ = origin.m32();
        return faces.isEmpty() && !Double.isFinite(paperCeiling) && brim == null ? null : this;
    }

    /** Whether the body lies against another in its own wide hat, not one drawn as a prop or a piece of junk, with no young on the brim. */
    private static boolean givesWay(YukkuriView entity) {
        return entity.embracing() && entity.hasVisibleAccessory() && entity.subspeciesKind().hatProp() == null
                && Headwear.visualJunk(entity.visibleHeadwear()) == null && YukkuriModel.get(entity.assetId()).brim() != null
                && (!entity.isVehicle() || ParentCarry.riders(entity, ParentCarry.Hold.BRIM).isEmpty());
    }

    private static double hatSize(YukkuriView entity) {
        return entity.growthScale() * entity.getScale() * HatScale.factor(entity.subspeciesFlags());
    }

    private Boolean collectShape(BlockPos pos, VoxelShape shape) {
        if (!pos.equals(reachedBin)) shape.forAllBoxes(collectBox);
        return Boolean.TRUE;
    }

    private void collectBox(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (maxX <= sweep.minX || minX >= sweep.maxX || maxY <= sweep.minY || minY >= sweep.maxY
                || maxZ <= sweep.minZ || minZ >= sweep.maxZ) return;
        if (boxCount + 6 > boxes.length) boxes = Arrays.copyOf(boxes, boxes.length * 2);
        boxes[boxCount++] = minX; boxes[boxCount++] = minY; boxes[boxCount++] = minZ;
        boxes[boxCount++] = maxX; boxes[boxCount++] = maxY; boxes[boxCount++] = maxZ;
    }

    private void add(WallYield.Face face) {
        faces.add(face);
        low = Math.min(low, face.low());
        high = Math.max(high, face.high());
    }

    WallYield.Face passingFace(YukkuriView entity, YukkuriView peer, float partial, WallYield.Bounds ownBounds,
                     WallYield.Bounds peerBounds, Vec3 delta) {
        var toward = delta.multiply(1, 0, 1).normalize();
        double own = bodyReach(entity, partial, toward.x, toward.z) * (entity.growthScale() * entity.getScale());
        double theirs = bodyReach(peer, partial, -toward.x, -toward.z) * (peer.growthScale() * peer.getScale());
        var face = WallYield.passingFace(delta.x, delta.y, delta.z, own, theirs, ownBounds, peerBounds);
        if (face != null) add(face);
        return face;
    }

    /** A neighbour drawn beside a worn brim. Of two hats that can be pushed only the one that lies over the other gives way to the
     *  other's hat; any hat that was not free to be pushed as last drawn is given way to. */
    void brimBeside(YukkuriView entity, YukkuriView peer, Vec3 delta, WallYield.Face face) {
        var at = PoseNeighbors.projection(peer);
        if (!at.posed) return;
        if (besideCount == besides.size()) besides.add(new Beside());
        var beside = besides.get(besideCount++);
        var model = YukkuriModel.get(peer.assetId());
        boolean worn = peer.hasVisibleAccessory() && peer.subspeciesKind().hatProp() == null;
        beside.crowns[0] = model.crown(YukkuriModel.Crown.HAIR);
        beside.crowns[1] = worn ? model.crown(YukkuriModel.Crown.ORNAMENT) : null;
        beside.crowns[2] = worn && (!at.push.free() || BrimTip.over(hatSize(entity), entity.getId(), hatSize(peer), peer.getId()))
                ? model.crown(YukkuriModel.Crown.HAT) : null;
        beside.at = at;
        beside.face = face;
        beside.x = (float)delta.x;
        beside.y = (float)delta.y;
        beside.z = (float)delta.z;
    }

    private static double bodyReach(YukkuriView entity, float partial, double x, double z) {
        var projection = PoseNeighbors.projection(entity);
        long frame = PoseNeighbors.frame;
        if (projection.matches(frame, partial, x, z)) return projection.reach();
        double now = entity.level().getGameTime() + (double)partial;
        double reach = YukkuriModel.get(entity.assetId()).bodyReach(entity, now, partial, x, z);
        return projection.store(frame, partial, x, z, reach);
    }

    private boolean wallBelow(double x, double z, double bodyTop) {
        for (int i = 0; i < boxCount; i += 6)
            if (WallYield.supportsSide(x, z, bodyTop, boxes[i], boxes[i + 1], boxes[i + 2],
                    boxes[i + 3], boxes[i + 4], boxes[i + 5])) return true;
        return false;
    }

    List<WallYield.Face> faces() { return faces; }
    double paperCeiling() { return paperCeiling; }
    /** Posed model units under {@code pose} to the faces' frame: blocks from the body axis, above the feet. */
    Matrix4f frame(Matrix4f pose, Matrix4f target) { return target.translation(-originX, -originY, -originZ).mul(pose).scale(1 / 16f); }

    /** A loose part on the free side of the faces; by the share {@code whole} it keeps its shape instead and ends at a block wall. */
    VertexConsumer tuck(VertexConsumer source, float whole) {
        if (faces.isEmpty()) return source;
        if (whole > 0) source = cutAtWalls(source);
        if (whole == 1) return source;
        tuck.source = source;
        tuck.whole = whole;
        return tuck;
    }

    /** What keeps its shape ends at a block wall, and never gives way to the body of another yukkuri. */
    VertexConsumer cutAtWalls(VertexConsumer source) {
        if (walls.isEmpty()) return source;
        cut.source = source;
        return cut;
    }

    /** Whether anything presses this body's loose parts; a pushed hat alone leaves the body's own pose free. */
    boolean presses() { return !faces.isEmpty() || Double.isFinite(paperCeiling); }

    /**
     * Push the worn hat off the neighbours, as this frame poses both. {@code pose} draws the body, {@code crown} is where a pregnant belly carries its hat,
     * and {@code worn} are the bones on {@code hat}.
     */
    void pushHat(Matrix4f pose, Matrix4f[] world, int head, int hat, int[] worn, Matrix4f crown) {
        if (brim == null) return;
        hatFrame.translation(-originX, -originY, -originZ).mul(pose).scale(1 / 16f)
                .mul(crown).mul(world[hat]);
        float share = brim.free(world[head], world[hat], hatFrame.transformDirection(pressed.set(0, 1, 0)).normalize().y);
        push.begin(free && share == 1);
        if (share > 0) {
            hatFrame.invert(toHat);
            for (int i = 0; i < besideCount; i++) {
                var beside = besides.get(i);
                headFrame.set(toHat).translate(beside.x, beside.y, beside.z);
                headFrame.mul(beside.at.head, beside.frames[0]);
                beside.frames[1].set(beside.frames[0]);
                headFrame.mul(beside.at.hat, beside.frames[2]);
                if (beside.face != null) {
                    // The face stands beside the drawn body; take it at the height of the brim.
                    float height = brim.seat(hatFrame, pressed).y;
                    toHat.transformPosition(pressed.set(beside.face.x() * beside.face.distance(), height,
                            beside.face.z() * beside.face.distance()));
                }
                brim.meet(beside.crowns, beside.frames, beside.face == null ? null : pressed, push);
            }
        }
        push.follow(now);
        brim.apply(world, hat, worn, share, push);
    }

    /** The buffer below any of this class's own wrappers. */
    static VertexConsumer source(VertexConsumer buffer) {
        if (buffer instanceof Tuck tuck) buffer = tuck.source;
        return buffer instanceof Cut cut ? cut.source : buffer;
    }

    void finishDraw() { tuck.source = null; cut.source = null; }

    private final class Tuck implements VertexConsumer {
        private VertexConsumer source;
        private float whole;

        @Override public VertexConsumer addVertex(float x, float y, float z) {
            float side = x - originX, front = z - originZ, height = y - originY;
            float fraction = height < low || height > high ? 1 : WallYield.press(faces, side, height, front);
            fraction += (1 - fraction) * whole;
            source.addVertex(originX + side * fraction, y, originZ + front * fraction);
            return this;
        }

        @Override public VertexConsumer setColor(int r, int g, int b, int a) { source.setColor(r, g, b, a); return this; }
        @Override public VertexConsumer setUv(float u, float v) { source.setUv(u, v); return this; }
        @Override public VertexConsumer setUv1(int u, int v) { source.setUv1(u, v); return this; }
        @Override public VertexConsumer setUv2(int u, int v) { source.setUv2(u, v); return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { source.setNormal(x, y, z); return this; }
    }

    /** Collects each quad (its normal comes last) and passes on what the walls leave of it. */
    private final class Cut implements VertexConsumer {
        private final float[] quad = new float[4 * WallCut.STRIDE];
        private final WallCut.Sink sink = this::emit;
        private VertexConsumer source;
        private int corner, r, g, b, a, overlayU, overlayV, lightU, lightV;

        @Override public VertexConsumer addVertex(float x, float y, float z) {
            int k = corner * WallCut.STRIDE;
            quad[k] = x - originX;
            quad[k + 1] = y - originY;
            quad[k + 2] = z - originZ;
            return this;
        }

        @Override public VertexConsumer setColor(int r, int g, int b, int a) { this.r = r; this.g = g; this.b = b; this.a = a; return this; }
        @Override public VertexConsumer setUv(float u, float v) {
            quad[corner * WallCut.STRIDE + 3] = u;
            quad[corner * WallCut.STRIDE + 4] = v;
            return this;
        }
        @Override public VertexConsumer setUv1(int u, int v) { overlayU = u; overlayV = v; return this; }
        @Override public VertexConsumer setUv2(int u, int v) { lightU = u; lightV = v; return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) {
            int k = corner * WallCut.STRIDE;
            quad[k + 5] = x;
            quad[k + 6] = y;
            quad[k + 7] = z;
            if (++corner == 4) {
                corner = 0;
                walls.cut(quad, 4, sink);
            }
            return this;
        }

        /** A convex polygon as quads; the last one repeats a corner where the count is odd. */
        private void emit(float[] vertices, int count) {
            for (int first = 1; first + 1 < count; first += 2) {
                corner(vertices, 0);
                corner(vertices, first);
                corner(vertices, first + 1);
                corner(vertices, Math.min(first + 2, count - 1));
            }
        }
        private void corner(float[] v, int index) {
            int k = index * WallCut.STRIDE;
            source.addVertex(originX + v[k], originY + v[k + 1], originZ + v[k + 2]).setColor(r, g, b, a).setUv(v[k + 3], v[k + 4])
                    .setUv1(overlayU, overlayV).setUv2(lightU, lightV).setNormal(v[k + 5], v[k + 6], v[k + 7]);
        }
    }
}
