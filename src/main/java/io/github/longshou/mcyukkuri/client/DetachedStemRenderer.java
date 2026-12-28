package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.longshou.mcyukkuri.family.DetachedCulture;
import io.github.longshou.mcyukkuri.family.DetachedStemBlockEntity;
import io.github.longshou.mcyukkuri.family.DetachedStemGeometry;
import io.github.longshou.mcyukkuri.family.FamilyGeometry;
import io.github.longshou.mcyukkuri.family.StemDrop;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

public final class DetachedStemRenderer implements BlockEntityRenderer<DetachedStemBlockEntity> {
    private static final RenderType JUICE_CUTOUT = RenderType.entityCutoutNoCull(ResourceLocation.withDefaultNamespace("textures/misc/white.png"));
    private static final int JUICE_SIDES = 12;
    private static final float JUICE_RADIUS = 2.27f / 16f, JUICE_BOTTOM = 0.18f / 16f;
    public DetachedStemRenderer(BlockEntityRendererProvider.Context context){}
    @Override public void render(DetachedStemBlockEntity stem,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        pose.pushPose();pose.translate(.5,0,.5);
        if(stem.bottled()){
            if(stem.hasJuice()){
                drawOrangeJuice(DetachedCulture.juiceTopUnits(stem.juice(),stem.hasJuiceFuel())/16f,pose,buffers,light);
                PropModels.renderExcluding("brood_bottle","part_4",pose,buffers,light,OverlayTexture.NO_OVERLAY);
            }else PropModels.render("brood_bottle",1,pose,buffers,light,OverlayTexture.NO_OVERLAY);
        }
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
    private static void drawOrangeJuice(float top,PoseStack pose,MultiBufferSource buffers,int light){
        var mat=pose.last();VertexConsumer out=buffers.getBuffer(JUICE_CUTOUT);
        for(int i=0;i<JUICE_SIDES;i++){
            double a0=i*2*Math.PI/JUICE_SIDES,a1=(i+1)*2*Math.PI/JUICE_SIDES;
            float x0=(float)Math.cos(a0)*JUICE_RADIUS,z0=(float)Math.sin(a0)*JUICE_RADIUS;
            float x1=(float)Math.cos(a1)*JUICE_RADIUS,z1=(float)Math.sin(a1)*JUICE_RADIUS;
            float nx=(float)Math.cos((a0+a1)*.5),nz=(float)Math.sin((a0+a1)*.5);
            int shade=(i&1)==0?0:-12;
            int r=243+shade,g=139+shade,b=53+shade/2;
            out.addVertex(mat.pose(),x0,JUICE_BOTTOM,z0).setColor(r,g,b,255).setUv(.5f,.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,nx,0,nz);
            out.addVertex(mat.pose(),x1,JUICE_BOTTOM,z1).setColor(r,g,b,255).setUv(.5f,.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,nx,0,nz);
            out.addVertex(mat.pose(),x1,top,z1).setColor(r,g,b,255).setUv(.5f,.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,nx,0,nz);
            out.addVertex(mat.pose(),x0,top,z0).setColor(r,g,b,255).setUv(.5f,.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,nx,0,nz);
            // Bright liquid meniscus surface
            out.addVertex(mat.pose(),0,top,0).setColor(255,180,92,255).setUv(.5f,.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,0,1,0);
            out.addVertex(mat.pose(),x0,top,z0).setColor(255,180,92,255).setUv(.5f,.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,0,1,0);
            out.addVertex(mat.pose(),x1,top,z1).setColor(255,180,92,255).setUv(.5f,.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,0,1,0);
            out.addVertex(mat.pose(),0,top,0).setColor(255,180,92,255).setUv(.5f,.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,0,1,0);
        }
    }
    @Override public boolean shouldRenderOffScreen(DetachedStemBlockEntity stem){return true;}
}
