package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.HeadTop;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.settlement.ShelterBlock;
import java.util.function.BiPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

/** What actually falls on one block position or body right now (one shared exposure check for shelter, wetness, mind and life). */
public enum Sky {
    CLEAR, RAIN, STORM, SNOW;

    /** True when a non-empty bottom-anchored partial block sits at or below the body's sole ({@link SkyGeometry#isFloorShape}). */
    public static boolean isFloorShape(double minY, double maxY, double blockY, double soleY) {
        return SkyGeometry.isFloorShape(minY, maxY, blockY, soleY);
    }

    /** True when any sample across the horizontal footprint is hit by rain ({@link SkyGeometry#rainOnColumns}). */
    public static boolean rainOnColumns(double minX, double minZ, double maxX, double maxZ, BiPredicate<Double, Double> hits) {
        return SkyGeometry.rainOnColumns(minX, minZ, maxX, maxZ, hits);
    }

    /** Adjusts a block position upward past any bottom-anchored partial floor block so standing on dirt_path/slab never reads as covered. */
    private static BlockPos aboveFloor(Level level, BlockPos pos) {
        var shape = level.getBlockState(pos).getCollisionShape(level, pos);
        if (!shape.isEmpty()) {
            double minY = shape.min(Direction.Axis.Y), maxY = shape.max(Direction.Axis.Y);
            if (minY < 0.01 && maxY > 0.0 && maxY < 1.0) return pos.above();
        }
        return pos;
    }

    /** True when overhead geometry blocks open sky above a column for a body spanning [soleY, topY], ignoring weather. */
    public static boolean roofCoversColumn(Level level, double x, double z, double soleY, double topY) {
        var pos = BlockPos.containing(x, topY, z);
        if (!level.hasChunkAt(pos)) return false;
        // A body standing on a 2x2 predator aerie is always dry (species-and-body.md: rain never hits a body on the nest).
        if (level.getBlockState(BlockPos.containing(x, soleY, z)).is(ModBlocks.PREDATOR_NEST.get())) return true;
        int limit = Math.min(level.getMaxBuildHeight(), pos.getY() + 4);
        while (pos.getY() < limit && !level.getFluidState(pos).isEmpty()
                && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) {
            pos = pos.above();
        }
        var shape = level.getBlockState(pos).getCollisionShape(level, pos);
        if (!shape.isEmpty() && isFloorShape(shape.min(Direction.Axis.Y), shape.max(Direction.Axis.Y), pos.getY(), soleY)) {
            pos = pos.above();
        }
        return level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, pos).getY() > pos.getY();
    }

    /** True when every column across the footprint [minX..maxX, minZ..maxZ] is roofed overhead for [soleY, topY]. */
    public static boolean roofCoversFootprint(Level level, double minX, double minZ, double maxX, double maxZ, double soleY, double topY) {
        return !rainOnColumns(minX, minZ, maxX, maxZ, (x, z) -> !roofCoversColumn(level, x, z, soleY, topY));
    }

    /** True when this body sits under a dry, sound roof covering its whole footprint and hat height, regardless of whether it rains now. */
    public static boolean bodyCovered(YukkuriEntity y) {
        var level = y.level();
        var shelter = ShelterBlock.shelter(level, y.blockPosition());
        if (shelter != null && shelter.holds(y)) {
            if (shelter.leaking()) return false;
            if (shelter.kind() == ShelterBlock.Kind.CARDBOARD) return shelter.rainSheltered(y.blockPosition());
        }
        if (y.habitat().leaking()) return false;
        AABB bb = y.getBoundingBox();
        double soleY = bb.minY;
        double topY = Math.max(bb.maxY, soleY + HeadTop.height(y));
        return roofCoversFootprint(level, bb.minX, bb.minZ, bb.maxX, bb.maxZ, soleY, topY);
    }

    /** True when standing at {@code pos} places this body's whole footprint and hat height under a dry, sound roof, regardless of weather. */
    public static boolean standCovered(YukkuriEntity y, BlockPos pos) {
        var level = y.level();
        if (!level.hasChunkAt(pos)) return false;
        var shelter = ShelterBlock.shelter(level, pos);
        if (shelter != null) {
            if (shelter.leaking()) return false;
            if (shelter.kind() == ShelterBlock.Kind.CARDBOARD) return shelter.rainSheltered(pos);
        }
        double soleY = pos.getY();
        var shape = level.getBlockState(pos).getCollisionShape(level, pos);
        if (!shape.isEmpty() && shape.min(Direction.Axis.Y) < 0.01 && shape.max(Direction.Axis.Y) < 1.0) {
            soleY = pos.getY() + shape.max(Direction.Axis.Y);
        }
        double half = y.getBbWidth() * 0.5;
        double cx = pos.getX() + 0.5, cz = pos.getZ() + 0.5;
        double topY = soleY + HeadTop.height(y);
        return roofCoversFootprint(level, cx - half, cz - half, cx + half, cz + half, soleY, topY);
    }

    public static Sky at(Level level, BlockPos pos) {
        if (!level.isRaining() || !level.hasChunkAt(pos)) return CLEAR;
        var check = aboveFloor(level, pos);
        if (!level.hasChunkAt(check) || !level.canSeeSky(check)
                || level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, check).getY() > check.getY()) return CLEAR;
        return open(level, check);
    }

    /** Whether rain falls on any part of a footprint [minX..maxX, minZ..maxZ] spanning [soleY, topY]. */
    public static boolean rainOnFootprint(Level level, double minX, double minZ, double maxX, double maxZ, double soleY, double topY) {
        if (!level.isRaining()) return false;
        return open(level, BlockPos.containing((minX + maxX) * 0.5, topY, (minZ + maxZ) * 0.5)).wet()
                && !roofCoversFootprint(level, minX, minZ, maxX, maxZ, soleY, topY);
    }

    /** The one shared question for every body: does rain fall on this body where it stands (whole footprint, hat height, leaking shelter included)? */
    public static boolean rainOn(YukkuriEntity y) {
        if (y.isInWaterOrBubble() && y.profile().amphibious()) return false;
        if (y.habitat().leaking()) return true;
        var level = y.level();
        var shelter = ShelterBlock.shelter(level, y.blockPosition());
        if (shelter != null && shelter.holds(y) && shelter.leaking()) return true;
        return level.isRaining() && open(level, y.blockPosition()).wet() && !bodyCovered(y);
    }

    /** The same question for a hypothetical stand {@code pos} (whole body footprint and hat height, leaking shelter included). */
    public static boolean rainOnStand(YukkuriEntity y, BlockPos pos) {
        var level = y.level();
        if (!level.hasChunkAt(pos)) return false;
        var shelter = ShelterBlock.shelter(level, pos);
        if (shelter != null && shelter.leaking()) return true;
        return level.isRaining() && open(level, pos).wet() && !standCovered(y, pos);
    }

    /** True when standing at {@code pos} would actually add wetness to {@code y} (rain falls there and nothing worn sheds it). */
    public static boolean wetsStand(YukkuriEntity y, BlockPos pos) {
        return y.life().rainWetGain() > 0f && rainOnStand(y, pos);
    }

    /** What falls on this body right now, keeping snow detection consistent with {@link #at}. */
    public static Sky atBody(YukkuriEntity y) {
        if (rainOn(y)) {
            var sky = open(y.level(), y.blockPosition());
            return sky.wet() ? sky : Sky.RAIN;
        }
        var sky = at(y.level(), y.blockPosition());
        return sky == SNOW ? SNOW : CLEAR;
    }

    /** What falls around this position in the open, whether or not a roof keeps it off this very block. */
    public static Sky open(Level level, BlockPos pos) {
        if (!level.isRaining() || !level.hasChunkAt(pos)) return CLEAR;
        return switch (level.getBiome(pos).value().getPrecipitationAt(pos)) {
            case RAIN -> level.isThundering() ? STORM : RAIN;
            case SNOW -> SNOW;
            default -> CLEAR;
        };
    }

    /** Rain or a storm falls around this position but a roof keeps it off. */
    public static boolean sheltered(Level level, BlockPos pos) { return open(level, pos).wet() && at(level, pos) == CLEAR; }
    /** Rain or a storm falls around this body, and a dry sound roof keeps it off its whole body and hat. */
    public static boolean sheltered(YukkuriEntity y) { return open(y.level(), y.blockPosition()).wet() && !rainOn(y); }
    /** Rain or a storm falls around {@code pos}, and a dry sound roof keeps it off this body standing there. */
    public static boolean shelteredStand(YukkuriEntity y, BlockPos pos) { return open(y.level(), pos).wet() && !rainOnStand(y, pos); }
    public boolean wet() { return this == RAIN || this == STORM; }
}
