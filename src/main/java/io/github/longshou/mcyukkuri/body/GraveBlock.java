package io.github.longshou.mcyukkuri.body;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A burial mound sized to the buried body: either a shovel-dug earth mound with a small stone marker ({@code LEAF=false}),
 * or a yukkuri-built leaf-and-grass grave in 1–4 loads with an optional stick marker ({@code LEAF=true}). Right-clicking
 * reads the buried record like a sign. Breaking a leaf grave returns the real leaves/grass and stick without minting a body.
 */
public final class GraveBlock extends Block implements EntityBlock {
    public static final DirectionProperty FACING=HorizontalDirectionalBlock.FACING;
    public static final BooleanProperty LEAF=BooleanProperty.create("leaf");
    public static final IntegerProperty LOADS=IntegerProperty.create("loads",0,4);
    public static final BooleanProperty STICK=BooleanProperty.create("stick");
    public GraveBlock(Properties properties){
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING,Direction.SOUTH).setValue(LEAF,false).setValue(LOADS,0).setValue(STICK,false));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(FACING,LEAF,LOADS,STICK);}
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new GraveBlockEntity(pos,state);}
    /** Nobody steps or jumps on a grave: routes go round it. */
    @Override public PathType getBlockPathType(BlockState state,BlockGetter level,BlockPos pos,Mob mob){return PathType.BLOCKED;}

    /** The head end of the mound, where the marker stands: away from the burier. */
    public static Direction head(BlockState state){return state.getValue(FACING).getOpposite();}
    /** Degrees about +Y that turn the mound and marker model (head toward +X) to {@link #head}. */
    public static float headYaw(BlockState state){return 270-head(state).toYRot();}
    /** Distance of the marker from the mound centre along the head axis, 1/16 block: just past the mound's end. */
    public static float markerOffset(float scale){return 6.8f*scale+.1f;}
    /** A smaller marker for a small body's grave. */
    public static float markerScale(float scale){return Math.clamp(scale,.5f,1f);}

    private static float scale(BlockGetter level,BlockPos pos){return level.getBlockEntity(pos) instanceof GraveBlockEntity grave?grave.sourceScale():1;}
    /** A box centred {@code along} 1/16 block from the block centre toward {@code head}. */
    private static VoxelShape around(Direction head,double along,double halfAlong,double halfAcross,double height){
        boolean x=head.getAxis()==Direction.Axis.X;double cx=8+head.getStepX()*along,cz=8+head.getStepZ()*along;
        double hx=x?halfAlong:halfAcross,hz=x?halfAcross:halfAlong;
        return box(cx-hx,0,cz-hz,cx+hx,height,cz+hz);
    }
    private static VoxelShape mound(BlockState state,float scale){return around(head(state),0,6.8*scale,5.032*scale,2.5*scale);}
    private static VoxelShape leafHeap(BlockState state,float scale){
        int loads=Math.max(1,state.getValue(LOADS));
        double h=(3.0+1.5*loads)*scale;
        return around(head(state),0,Math.min(8,7.5*scale),Math.min(8,6.5*scale),Math.min(16,h));
    }
    @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context){
        float scale=scale(level,pos);
        if(state.getValue(LEAF))return leafHeap(state,scale);
        float marker=markerScale(scale);
        return Shapes.or(mound(state,scale),around(head(state),markerOffset(scale),marker,2*marker,6.5*marker));
    }
    @Override protected VoxelShape getCollisionShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context){
        float scale=scale(level,pos);
        return state.getValue(LEAF)?around(head(state),0,Math.min(7,6.5*scale),Math.min(7,5.5*scale),Math.min(6,2.5*scale)):mound(state,scale);
    }
    @Override protected void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moved){
        if(!state.is(next.getBlock())&&!level.isClientSide&&level instanceof ServerLevel server
                &&level.getBlockEntity(pos) instanceof GraveBlockEntity grave){
            grave.dropMaterials(server,pos);
        }
        super.onRemove(state,level,pos,next,moved);
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit){
        if(!level.isClientSide&&level.getBlockEntity(pos) instanceof GraveBlockEntity grave)grave.read(player);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
