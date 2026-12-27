package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.life.LargeNestBlock;
import io.github.longshou.mcyukkuri.headwear.HeadTop;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Small shelter footprints never excavate, replace solid blocks or force-load chunks. */
public final class ShelterPlacement {
    public record Plan(BlockPos center,ShelterBlock.Kind kind,Direction facing) {
        public BlockPos entrance(ServerLevel level) {
            if(kind==ShelterBlock.Kind.BURROW){var site=NaturalShelter.survey(level,center,facing);if(site!=null)return site.entrance();}
            return center.relative(facing);
        }
        public List<BlockPos> beds(ServerLevel level) {
            if(kind.found())return List.of(center);
            var site=NaturalShelter.survey(level,center,facing);return site==null?List.of():site.sleeping();
        }
    }
    public record Placed(ShelterBlockEntity shelter,Map<BlockPos,BlockState> before) {
        public void rollback(ServerLevel level) { shelter.rollback();before.forEach((pos,state)->level.setBlock(pos,state,3)); }
    }
    public static List<BlockPos> positions(BlockPos center,ShelterBlock.Kind kind,Direction facing) {
        var result=new ArrayList<BlockPos>();
        for(int y=0;y<kind.height;y++)for(int z=-kind.radius;z<=kind.radius;z++)for(int x=-kind.radius;x<=kind.radius;x++) {
            var offset=new BlockPos(x,y,z);
            if(kind!=ShelterBlock.Kind.CARDBOARD||ShelterBlock.cartonPart(offset,facing))result.add(center.offset(offset));
        }
        return result;
    }
    public static boolean canPlace(ServerLevel level,Plan plan) {
        SearchBudget.probe(level);
        // Granary hollows, plazas, nurseries and the waste pit of a planned site are never a home, however well they survey.
        if(plan.kind==ShelterBlock.Kind.BURROW&&SettlementData.get(level).reserved(plan.center))return false;
        // A home is a recognised area: a roofed cavity with a way in and room enough for a nest and a store.
        var entry=plan.center.relative(plan.facing);
        if(plan.kind==ShelterBlock.Kind.BURROW) {
            var site=NaturalShelter.survey(level,plan.center,plan.facing);
            if(site==null||site.beds().size()<Burrowing.MIN_CELLS)return false;
            entry=site.entrance();
        }
        var footprint=positions(plan.center,plan.kind,plan.facing);
        for(var pos:footprint) {
            if(!level.hasChunkAt(pos)||!level.getFluidState(pos).isEmpty()||level.getBlockEntity(pos)!=null)return false;
            var state=level.getBlockState(pos);
            if(!state.isAir()&&!state.is(Blocks.SHORT_GRASS)&&!state.is(Blocks.FERN)
                    &&!state.is(Blocks.DEAD_BUSH)&&!state.is(Blocks.SNOW))return false;
            if(pos.getY()==plan.center.getY() && (!level.getFluidState(pos.below()).isEmpty()
                    ||!level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),Direction.UP)))return false;
        }
        if(!level.hasChunkAt(entry)||!level.getFluidState(entry).isEmpty()||!level.getBlockState(entry).getCollisionShape(level,entry).isEmpty()
                ||!level.getBlockState(entry.below()).isFaceSturdy(level,entry.below(),Direction.UP))return false;
        if (!ShelterClearance.preserves(level, footprint, pos -> plan.kind == ShelterBlock.Kind.BURROW ? Shapes.empty() : shell(plan, pos)))
            return false;
        var bounds=plan.kind==ShelterBlock.Kind.CARDBOARD ? ShelterBlock.cartonBounds(plan.center,plan.facing).inflate(1)
                : new AABB(plan.center).inflate(plan.kind.radius,0,plan.kind.radius).expandTowards(0,plan.kind.height-1,0);
        for(var occupant:level.getEntitiesOfClass(LivingEntity.class,bounds,entity->entity.isAlive()&&!entity.isSpectator())) {
            var body=Shapes.create(plan.kind==ShelterBlock.Kind.CARDBOARD&&occupant instanceof YukkuriEntity y
                    ? FoundShelter.turnBounds(y.position(),HeadTop.reach(y),HeadTop.height(y)) : occupant.getBoundingBox());
            for(var pos:footprint) {
                if(Shapes.joinIsNotEmpty(shell(plan, pos).move(pos.getX(),pos.getY(),pos.getZ()),body,BooleanOp.AND))return false;
            }
        }
        return true;
    }
    private static VoxelShape shell(Plan plan, BlockPos pos) {
        var offset = pos.subtract(plan.center);
        return ShelterGeometry.shape(plan.kind, plan.facing, ShelterBlock.part(offset.getX(), offset.getY(), offset.getZ()));
    }
    public static Placed place(ServerLevel level,Plan plan) {
        SearchBudget.probe(level);
        if(!canPlace(level,plan))return null;
        var before=new LinkedHashMap<BlockPos,BlockState>();
        var block=switch(plan.kind) {
            case BURROW -> ModBlocks.FOREST_BURROW.get();
            case CARDBOARD -> ModBlocks.CARDBOARD_SHELTER.get();
        };
        for(var pos:positions(plan.center,plan.kind,plan.facing))before.put(pos,level.getBlockState(pos));
        for(var pos:before.keySet()) {
            var delta=pos.subtract(plan.center);
            if(!level.setBlock(pos,block.defaultBlockState().setValue(ShelterBlock.PART,ShelterBlock.part(delta.getX(),delta.getY(),delta.getZ()))
                    .setValue(ShelterBlock.FACING,plan.facing),3)) {
                var core=ShelterBlock.shelter(level,plan.center);if(core!=null)core.rollback();
                before.forEach((at,state)->level.setBlock(at,state,3));return null;
            }
        }
        var core=ShelterBlock.shelter(level,plan.center);
        if(core==null){before.forEach((at,state)->level.setBlock(at,state,3));return null;}
        if(plan.kind==ShelterBlock.Kind.BURROW)core.setNaturalSite(NaturalShelter.survey(level,plan.center,plan.facing));
        Homes.registerLoaded(level,core);
        return new Placed(core,before);
    }
    /** A dry, level patch with standing room at the low southern entrance. */
    static boolean surfaceGround(ServerLevel level, BlockPos origin) {
        for (var cell : BlockPos.betweenClosed(origin, origin.offset(1, 0, 2))) {
            if (!NaturalShelter.stand(level, cell) || !level.getBlockState(cell).isAir() || !level.getBlockState(cell.above()).isAir()
                    || SettlementData.get(level).reserved(cell)) return false;
        }
        return true;
    }

    static boolean surfacePreservesHomes(ServerLevel level, BlockPos origin) {
        var state = ModBlocks.LARGE_WILD_NEST.get().defaultBlockState();
        var footprint = List.of(origin, origin.east(), origin.south(), origin.south().east());
        return ShelterClearance.preserves(level, footprint, pos -> {
            int part = pos.getX() - origin.getX() + 2 * (pos.getZ() - origin.getZ());
            return state.setValue(LargeNestBlock.PART, part).getCollisionShape(level, pos);
        });
    }

    static boolean surfaceFootprint(ServerLevel level, BlockPos origin) {
        return surfaceGround(level, origin) && surfacePreservesHomes(level, origin);
    }

    /** Something solid or leafy overhead of every cell of the 2x2 bed (a canopy, an overhang), as the rest check reads cover. */
    static boolean surfaceCovered(ServerLevel level, BlockPos origin) {
        return surfaceRoof(level, origin) != HomesteadScore.Roof.NONE;
    }

    /** Classifies the overhead cover of a 2x2 surface bed: solid blocks over every cell beat a leaf canopy, and any open cell is NONE. */
    static HomesteadScore.Roof surfaceRoof(ServerLevel level, BlockPos origin) {
        boolean allSolid = true;
        for (var cell : BlockPos.betweenClosed(origin, origin.offset(1, 0, 1))) {
            if (!level.hasChunkAt(cell)) return HomesteadScore.Roof.NONE;
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, cell.getX(), cell.getZ());
            if (top <= cell.getY()) return HomesteadScore.Roof.NONE;
            boolean cellSolid = false;
            for (int y = cell.getY() + 1; y <= Math.min(top, cell.getY() + 12); y++) {
                var state = level.getBlockState(cell.atY(y));
                if (!state.isAir() && !state.is(BlockTags.LEAVES) && state.blocksMotion()) {
                    cellSolid = true;
                    break;
                }
            }
            if (!cellSolid) allSolid = false;
        }
        return allSolid ? HomesteadScore.Roof.SOLID : HomesteadScore.Roof.LEAVES;
    }

    static boolean surfaceClear(ServerLevel level, BlockPos origin) {
        return surfaceFootprint(level, origin) && level.getEntitiesOfClass(LivingEntity.class,
                new AABB(origin).expandTowards(1, 0, 1), entity -> entity.isAlive() && !entity.isSpectator()).isEmpty();
    }

    static boolean placeSurfaceNest(ServerLevel level, BlockPos origin) {
        if (!surfaceClear(level, origin)) return false;
        var state = ModBlocks.LARGE_WILD_NEST.get().defaultBlockState();
        for (int part = 0; part < 4; part++) {
            if (!level.setBlock(origin.offset(part & 1, 0, part >> 1), state.setValue(LargeNestBlock.PART, part),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)) {
                removeSurfaceNest(level, origin);
                return false;
            }
        }
        return true;
    }

    static void removeSurfaceNest(ServerLevel level, BlockPos origin) {
        for (var cell : BlockPos.betweenClosed(origin, origin.offset(1, 0, 1)))
            if (level.getBlockState(cell).is(ModBlocks.LARGE_WILD_NEST.get())) level.removeBlock(cell, false);
    }
    private ShelterPlacement() {}
}
