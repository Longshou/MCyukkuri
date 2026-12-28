package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.longshou.mcyukkuri.family.DetachedStemBlockEntity;
import io.github.longshou.mcyukkuri.family.DetachedStemGeometry;
import io.github.longshou.mcyukkuri.family.FamilyGeometry;
import io.github.longshou.mcyukkuri.family.StemDrop;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;

public final class DetachedStemRenderer implements BlockEntityRenderer<DetachedStemBlockEntity> {
    public DetachedStemRenderer(BlockEntityRendererProvider.Context context){}
    @Override public void render(DetachedStemBlockEntity stem,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        pose.pushPose();pose.translate(.5,0,.5);
        if(stem.bottled())PropModels.render("brood_bottle",1,pose,buffers,light,OverlayTexture.NO_OVERLAY);
        if(stem.count()>0){
            float progress=stem.progress(partial);
            // Rebase the existing stem at its real attachment point, preserving its branch/child layout.
            var offset=DetachedStemGeometry.offset(stem.count(),stem.variation(),stem.source(),stem.bottled());
            {
                var bottom=stem.bottled()?DetachedStemGeometry.BOTTLE_ROOT:DetachedStemGeometry.GROUND_ROOT;
                // Cutting needs a grown stalk, so the cut end always joins the full stalk's root.
                var arc=FamilyGeometry.arc(stem.count(),1,stem.variation(),stem.source());
                Vec3 mouth=arc.getFirst().add(offset),onward=arc.get(1).subtract(arc.getFirst()).normalize();
                double radius=FamilyGeometry.radii(stem.count(),1,stem.variation())[1];
                // Rise straight from the cut end, then turn smoothly into the stalk's own first direction (no crease at the join).
                double bend=mouth.subtract(bottom).length()*.45;
                FamilyRenderer.cutEnd(FamilyRenderer.bezier(bottom,bottom.add(0,bend,0),mouth.subtract(onward.scale(bend)),mouth,8),radius,
                        !stem.bottled()&&stem.born()==(1<<stem.count())-1,pose,buffers,light);
            }
            pose.translate(offset.x,offset.y,offset.z);
            // A planted or bottled stem stands still; only the children stir on it.
            FamilyRenderer.renderStem(stem.count(),progress,1,stem.variation(),stem.source(),stem.born(),stem.types(),
                    stem.born()==(1<<stem.count())-1,(stem.getLevel()==null?0:stem.getLevel().getGameTime()%72000)+partial,StemDrop.HEAVY,null,stem.getBlockPos().hashCode(),Float.NEGATIVE_INFINITY,stem::birthChildScale,pose,buffers,light);
        }
        pose.popPose();
    }
    @Override public boolean shouldRenderOffScreen(DetachedStemBlockEntity stem){return true;}
}
