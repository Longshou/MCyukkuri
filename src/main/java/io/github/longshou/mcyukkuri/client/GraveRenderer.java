package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.longshou.mcyukkuri.body.GraveBlock;
import io.github.longshou.mcyukkuri.body.GraveBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

/**
 * Renders either a shovel-buried earth mound with a stone marker ({@code LEAF=false}), or a leaf-and-grass grave
 * in 1–4 units ({@code leaf_grave}) with its optional data-bound leaning stick ({@code leaf_grave_stick}).
 */
public final class GraveRenderer implements BlockEntityRenderer<GraveBlockEntity>{
    /** Stick mesh authored length in model units (yukkuri_props/leaf_grave_stick.json bounds Y 0..13). */
    private static final float STICK_HEIGHT = 13f;
    /** Body height in model units used by grave_stick parameters (standards/yukkuri-library/motions/variants/lore/grave_acts.py). */
    private static final float REF_HEIGHT = 9.6f;
    /** Heap edge offset behind the stick hole in model units (wp-grave-look-1230 report). */
    private static final float HEAP_EDGE_BEHIND = 2.4f;

    public GraveRenderer(BlockEntityRendererProvider.Context context){}
    @Override public void render(GraveBlockEntity grave,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        var state=grave.getBlockState();
        float scale=grave.sourceScale();
        pose.pushPose();
        pose.translate(.5,0,.5);
        pose.mulPose(Axis.YP.rotationDegrees(GraveBlock.headYaw(state)));
        if(state.getValue(GraveBlock.LEAF)){
            int units=Math.clamp(state.getValue(GraveBlock.LOADS),1,4);
            pose.pushPose();
            pose.scale(scale,scale,scale);
            PropModels.render("leaf_grave",units,pose,buffers,light,overlay);
            pose.popPose();
            if(state.getValue(GraveBlock.STICK)){
                float stickHeight=PropModels.has("leaf_grave_stick")?PropModels.height("leaf_grave_stick")*16f:STICK_HEIGHT;
                float sunk=grave.stickSunk()*REF_HEIGHT/16f*scale;
                float holeX=(Math.max(grave.stickHole()*REF_HEIGHT*.5f,6f)+HEAP_EDGE_BEHIND)/16f*scale;
                float sideZ=grave.stickSide()*REF_HEIGHT*.5f/16f*scale;
                pose.pushPose();
                pose.translate(holeX,-sunk,sideZ);
                pose.mulPose(Axis.ZP.rotationDegrees(grave.stickLean()));
                float s=Math.max(.5f,scale);
                pose.scale(s,s,s);
                PropModels.render("leaf_grave_stick",0,pose,buffers,light,overlay);
                pose.popPose();
            }
        }else{
            float marker=GraveBlock.markerScale(scale);
            pose.pushPose();pose.scale(scale,scale,scale);PropModels.render("burial_mound",8,pose,buffers,light,overlay);pose.popPose();
            pose.translate(GraveBlock.markerOffset(scale)/16,0,0);pose.scale(marker,marker,marker);
            PropModels.render("grave_marker",8,pose,buffers,light,overlay);
        }
        pose.popPose();
    }
}
