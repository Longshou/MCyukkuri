package io.github.longshou.mcyukkuri.motor;

import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.motor.action.Release;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The one shared safety check asked before any deliberate entry into water (step_in, hop, wade_across, swimApproach,
 * AmphibiousWater enter, hat reclaim): a body carrying a non-amphibious passenger (on her head, in her braid, mouth or tail)
 * or a water-sensitive dissolving load must put it down safely first, choose another way, or enter only where depth keeps it dry.
 */
public final class WaterEntry {
    /** Maximum water depth (blocks) below which a braid-, mouth-, or tail-carried non-amphibious passenger or dissolving load stays clear. */
    public static final double LOW_DRY_DEPTH = 0.25;
    /** Maximum step-off drop (blocks) from carrier feet to the water floor before a head rider risks airborne shedding ({@code carrier_fell_in}). */
    public static final double MAX_HEAD_STEP = 0.5;
    private static final int MAX_PROBE = 4;

    private WaterEntry() {}

    /** Measured water column at an entry cell: fluid depth (blocks) and the floor height beneath it. */
    public record Depth(double waterDepth, double floorY) {}

    /** The admission rule on its own, free of game classes so that it is unit tested. */
    static final class Rule {
        /**
         * Pure admission decision: returns a short refusal reason when entering water of {@code waterDepth} (with floor
         * {@code dropFromFeet} below the carrier's current feet) would wet, submerge, or shed a non-amphibious passenger
         * or dissolve a sensitive mouth load; {@code null} when safe.
         */
        public static String refusal(ParentCarry.Hold hold, boolean passengerAmphibious, boolean hasDissolvingLoad,
                                     double waterDepth, double dropFromFeet, double maxHeadDryDepth) {
            if (waterDepth <= 0) return null;
            if (hold != null && !passengerAmphibious) {
                if (hold == ParentCarry.Hold.HEAD) {
                    if (waterDepth > maxHeadDryDepth || dropFromFeet > MAX_HEAD_STEP) return "head_passenger";
                } else if (waterDepth > LOW_DRY_DEPTH || dropFromFeet > LOW_DRY_DEPTH) {
                    return hold.key() + "_passenger";
                }
            }
            if (hasDissolvingLoad && waterDepth > LOW_DRY_DEPTH) return "dissolving_load";
            return null;
        }
    }

    /** Measures the water column beneath {@code at}; returns zero depth when dry. */
    public static Depth depth(Level level, Vec3 at) {
        var pos = BlockPos.containing(at);
        if (!level.hasChunkAt(pos) || !level.getFluidState(pos).is(FluidTags.WATER)) return new Depth(0, at.y);
        double surfaceY = pos.getY() + level.getFluidState(pos).getHeight(level, pos);
        for (int dy = 0; dy < MAX_PROBE; dy++) {
            var p = pos.below(dy);
            if (!level.hasChunkAt(p)) break;
            var fluid = level.getFluidState(p);
            if (!fluid.is(FluidTags.WATER)) {
                var shape = level.getBlockState(p).getCollisionShape(level, p);
                double floorY = shape.isEmpty() ? p.getY() : p.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
                return new Depth(Math.max(0, surfaceY - floorY), floorY);
            }
            var shape = level.getBlockState(p).getCollisionShape(level, p);
            if (!shape.isEmpty()) {
                double floorY = p.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
                return new Depth(Math.max(0, surfaceY - floorY), floorY);
            }
        }
        return new Depth(MAX_PROBE, surfaceY - MAX_PROBE);
    }

    /** True when the body's mouth holds a water-sensitive load (paper or dissolving remains bite). */
    public static boolean hasDissolvingLoad(YukkuriEntity body) {
        var mouth = body.component(YukkuriComponents.MOUTH);
        return mouth.purpose() == MouthOccupancy.Purpose.PAPER || !mouth.bite().isEmpty();
    }

    /** Checks whether {@code body} may deliberately enter the water at {@code water}. */
    public static Feasibility check(YukkuriEntity body, Vec3 water) {
        var d = depth(body.level(), water);
        if (d.waterDepth() <= 0) return Feasibility.pass();
        var endangered = endangered(body, d);
        if (endangered != null)
            return Feasibility.of(Reason.NO_ROOM, 0, ParentCarry.hold(body, endangered).key() + "_passenger");
        var why = Rule.refusal(null, true, hasDissolvingLoad(body), d.waterDepth(), 0, 0);
        return why == null ? Feasibility.pass() : Feasibility.of(Reason.NO_ROOM, 0, why);
    }

    /** The first living passenger that {@link #check} refuses to carry into {@code water}, or null. */
    public static YukkuriEntity passengerToSetDown(YukkuriEntity body, Vec3 water) {
        var d = depth(body.level(), water);
        return d.waterDepth() <= 0 ? null : endangered(body, d);
    }

    /**
     * What comes before an entry her passenger cannot share: put it down on dry ground, to come back for it afterwards. A hungry
     * carrier may put it down right at the water's edge, so that a narrow bank does not keep her from her food for good. Null when
     * nothing she carries is endangered.
     */
    public static Release setDown(YukkuriEntity body, Vec3 water) {
        var held = passengerToSetDown(body, water);
        if (held == null) return null;
        var release = new Release(held).withBesideFallback();
        return body.life().nutrition() < HungerDrive.URGENT ? release.atWaterEdge() : release;
    }

    private static YukkuriEntity endangered(YukkuriEntity body, Depth d) {
        double drop = Math.max(0, body.getY() - d.floorY());
        double maxHeadDry = Math.min(0.45, body.getEyeHeight() * 0.65);
        for (var p : body.getPassengers()) {
            if (!(p instanceof YukkuriEntity y) || !y.isAlive()) continue;
            if (Rule.refusal(ParentCarry.hold(body, y), y.profile().amphibious(), false, d.waterDepth(), drop, maxHeadDry) != null) return y;
        }
        return null;
    }
}
