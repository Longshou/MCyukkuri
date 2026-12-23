package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.Tags;
import java.util.function.Predicate;

/** A glass wall one block thick lets bodies see each other across it, including along seams between tiles. */
public final class GlassSight {
    /** The first glass tile hit by a ray through one layer, or null when clear or occluded. */
    public static BlockHitResult glassBetween(Entity observer, Vec3 eye, Entity target) {
        var end = target.getEyePosition();
        var hit = observer.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, observer));
        return glassHit(observer, eye, end, hit);
    }

    /** Return {@code hit} when it strikes glass with nothing solid beyond that one layer along {@code eye}..{@code end}. */
    public static BlockHitResult glassHit(Entity observer, Vec3 eye, Vec3 end, BlockHitResult hit) {
        if (!glass(observer.level(), hit)) return null;
        return beyond(observer, eye, end, ClipContext.Block.COLLIDER, hit, true).getType() == HitResult.Type.MISS ? hit : null;
    }

    public static BlockHitResult outlineThroughGlass(Entity observer, Vec3 eye, Vec3 end) {
        var hit = observer.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, observer));
        return glass(observer.level(), hit) ? beyond(observer, eye, end, ClipContext.Block.OUTLINE, hit, false) : hit;
    }

    private static boolean glass(BlockGetter level, BlockHitResult hit) {
        if (hit.getType() != HitResult.Type.BLOCK) return false;
        return glass(level.getBlockState(hit.getBlockPos()));
    }

    private static boolean glass(BlockState state) { return state.is(Tags.Blocks.GLASS_BLOCKS) || state.is(Tags.Blocks.GLASS_PANES); }

    private static BlockHitResult beyond(Entity observer, Vec3 eye, Vec3 end, ClipContext.Block shape, BlockHitResult hit, boolean layer) {
        var across = hit.getDirection().getAxis();
        int plane = hit.getBlockPos().get(across);
        return observer.level().clip(new ClipContext(eye, end, shape, ClipContext.Fluid.NONE, observer) {
            @Override public VoxelShape getBlockShape(BlockState block, BlockGetter world, BlockPos pos) {
                return pos.equals(hit.getBlockPos()) || layer && pos.get(across) == plane && glass(block)
                        ? Shapes.empty() : super.getBlockShape(block, world, pos);
            }
        });
    }

    /** In plain sight, or behind one glass wall. */
    public static boolean sees(LivingEntity observer, Entity target) {
        return observer.hasLineOfSight(target) || glassBetween(observer, observer.getEyePosition(), target) != null;
    }

    /** The same one-layer glass exception for a proposed eye position. */
    public static boolean clearTo(LivingEntity observer, Vec3 end) {
        return clearTo(observer, end, (BlockPos) null);
    }

    /** As {@link #clearTo(LivingEntity, Vec3)}, and a ray that ends on {@code target}'s own shape (a fixture, a water cell) is clear too. */
    public static boolean clearTo(LivingEntity observer, Vec3 end, BlockPos target) {
        return clearTo(observer, end, target == null ? pos -> false : target::equals);
    }

    /** As {@link #clearTo(LivingEntity, Vec3, BlockPos)}, accepting any cell of a multi-block fixture matched by {@code accept}. */
    public static boolean clearTo(LivingEntity observer, Vec3 end, Predicate<BlockPos> accept) {
        var eye = observer.getEyePosition();
        var hit = observer.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, observer));
        if (hit.getType() == HitResult.Type.MISS || accept.test(hit.getBlockPos())) return true;
        if (!glass(observer.level(), hit)) return false;
        var past = beyond(observer, eye, end, ClipContext.Block.COLLIDER, hit, true);
        return past.getType() == HitResult.Type.MISS || accept.test(past.getBlockPos());
    }

    /** Whether nothing but the cells matched by {@code gaps} stands between the observer's eye and {@code end}. */
    public static boolean clearPast(LivingEntity observer, Vec3 end, Predicate<BlockPos> gaps) {
        return observer.level().clip(new ClipContext(observer.getEyePosition(), end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, observer) {
            @Override public VoxelShape getBlockShape(BlockState block, BlockGetter world, BlockPos pos) {
                return gaps.test(pos) ? Shapes.empty() : super.getBlockShape(block, world, pos);
            }
        }).getType() == HitResult.Type.MISS;
    }

    /** As {@link #clearTo(LivingEntity, Vec3, BlockPos)}, but a ray that ends on {@code site} counts only within {@code slack} blocks of {@code end}
     *  (a solid box seen at the rim where it is touched, not through its body). */
    public static boolean clearTo(LivingEntity observer, Vec3 end, BlockPos site, double slack) {
        var hit = observer.level().clip(new ClipContext(observer.getEyePosition(), end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, observer));
        return hit.getType() == HitResult.Type.MISS || site.equals(hit.getBlockPos()) && hit.getLocation().distanceToSqr(end) < slack * slack;
    }

    /** The nearest supported floor point on the body's side of {@code glass}, reachable by the body, from which {@code other}
     *  is still seen through that same glass cell; null when there is none. */
    public static Vec3 stand(YukkuriEntity body, Entity other, BlockPos glass) {
        var centre = Vec3.atBottomCenterOf(glass);
        var state = body.level().getBlockState(glass);
        var shape = state.getCollisionShape(body.level(), glass);
        if (!glass(state) || shape.isEmpty()) return null;
        var bounds = shape.bounds();
        Vec3 closest = null;
        double best = Double.POSITIVE_INFINITY;
        for (var normal : Direction.Plane.HORIZONTAL) {
            var out = Vec3.atLowerCornerOf(normal.getNormal());
            if (other.position().subtract(centre).dot(out) >= 0) continue;
            double width = normal.getAxis() == Direction.Axis.X ? bounds.getXsize() : bounds.getZsize();
            var stand = SurfaceApproach.restingFloor(body, centre.add(out.scale((width + body.getBbWidth()) / 2 + Walk.STAND_ARRIVED)));
            if (stand == null || body.distanceToSqr(stand) >= best) continue;
            var hit = glassBetween(body, stand.add(0, body.getEyeY() - body.getY(), 0), other);
            if (hit != null && glass.equals(hit.getBlockPos()) && SurfaceApproach.canApproach(body, stand)) {
                closest = stand; best = body.distanceToSqr(stand);
            }
        }
        return closest;
    }

    /** Whether a body on {@code stand} has the pane at its face height: the level line {@link GlassPress} probes through the body's
     *  middle meets the pane's own cell, so a press can land; a sill above that leaves only a look. */
    public static boolean faceHeight(YukkuriEntity body, BlockPos glass, Vec3 stand) {
        double middle = stand.y + body.getBbHeight() / 2;
        return middle >= glass.getY() && middle < glass.getY() + 1;
    }

    /** The nearest supported point two to four blocks out from the pane, on the body's side, from which {@code other} is still seen
     *  through that same pane with one clear glass layer, and which {@code open} accepts; null when the geometry gives none (a
     *  sill the body's low eye cannot see over has no such point). */
    public static Vec3 lookStand(YukkuriEntity body, Entity other, BlockPos glass, Predicate<Vec3> open) {
        var centre = Vec3.atBottomCenterOf(glass);
        var bounds = body.level().getBlockState(glass).getCollisionShape(body.level(), glass).bounds();
        Vec3 closest = null;
        double best = Double.POSITIVE_INFINITY;
        for (var normal : Direction.Plane.HORIZONTAL) {
            var out = Vec3.atLowerCornerOf(normal.getNormal());
            if (other.position().subtract(centre).dot(out) >= 0) continue;
            double width = normal.getAxis() == Direction.Axis.X ? bounds.getXsize() : bounds.getZsize();
            for (int step = 2; step <= 4; step++) for (int below = 0; below <= 2; below++) {
                // The floor is the pane's base height or up to two blocks under it: a sill sits above the ground outside.
                var stand = SurfaceApproach.restingFloor(body, centre.add(out.scale(width / 2 + step)).subtract(0, below, 0));
                if (stand == null || body.distanceToSqr(stand) >= best || !open.test(stand)) continue;
                var hit = glassBetween(body, stand.add(0, body.getEyeY() - body.getY(), 0), other);
                if (hit != null && glass.equals(hit.getBlockPos()) && SurfaceApproach.canApproach(body, stand)) {
                    closest = stand; best = body.distanceToSqr(stand);
                }
            }
        }
        return closest;
    }

    private GlassSight() {}
}
