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
        }else{
            float marker=GraveBlock.markerScale(scale);
            pose.pushPose();pose.scale(scale,scale,scale);PropModels.render("burial_mound",8,pose,buffers,light,overlay);pose.popPose();
            pose.translate(GraveBlock.markerOffset(scale)/16,0,0);pose.scale(marker,marker,marker);
            PropModels.render("grave_marker",8,pose,buffers,light,overlay);
        }
        pose.popPose();
        if(state.getValue(GraveBlock.LEAF)&&state.getValue(GraveBlock.STICK)){
            // The very place the placing clip left it: its foot, the way its placer faced, leaning away from them.
            pose.pushPose();
            pose.translate(.5+grave.stickX(),grave.stickY(),.5+grave.stickZ());
            pose.mulPose(Axis.YP.rotationDegrees(180-grave.stickYaw()));
            pose.mulPose(Axis.XP.rotationDegrees(-grave.stickLean()));
            float size=grave.stickScale();
            pose.scale(size,size,size);
            PropModels.render("leaf_grave_stick",0,pose,buffers,light,overlay);
            pose.popPose();
        }
    }
}
