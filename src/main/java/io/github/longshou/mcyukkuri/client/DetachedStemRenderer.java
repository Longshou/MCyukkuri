package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.family.DetachedCulture;
import io.github.longshou.mcyukkuri.family.DetachedStemBlockEntity;
import io.github.longshou.mcyukkuri.family.DetachedStemGeometry;
import io.github.longshou.mcyukkuri.family.FamilyGeometry;
import io.github.longshou.mcyukkuri.family.StemDrop;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

public final class DetachedStemRenderer implements BlockEntityRenderer<DetachedStemBlockEntity> {
    private static final ResourceLocation BOTTLE_TEXTURE = MCYukkuri.id("textures/props/brood_bottle.png");
    private static final RenderType BOTTLE_LIQUID_CULL = RenderType.entityTranslucentCull(BOTTLE_TEXTURE);
    // Glass draws without writing depth so degenerate outer triangles never punch depth holes into inner liquid.
    private static final RenderType BOTTLE_GLASS_OVERLAY = BottleLayers.glassOverlay(BOTTLE_TEXTURE);
    private static final float WHITE_U = 14.5f / 16f, GLASS_U = 11.5f / 16f, PALETTE_V = 0.5f;
    private static final int LIQUID_SIDES = 12;
    private static final float LIQUID_RADIUS = 2.27f / 16f;
    private static final float LIQUID_BOTTOM = DetachedCulture.LIQUID_BOTTOM_UNITS / 16f;
    private static final float INNER_FLOOR_Y = 0.15f / 16f;

    private static final class BottleLayers extends RenderType {
        private BottleLayers(String name, VertexFormat format, VertexFormat.Mode mode, int bufferSize,
                             boolean affectsCrumbling, boolean sortOnUpload, Runnable setup, Runnable clear) {
            super(name, format, mode, bufferSize, affectsCrumbling, sortOnUpload, setup, clear);
        }
        static RenderType glassOverlay(ResourceLocation texture) {
            return create("mcyukkuri_bottle_glass", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 1536, true, true,
                    CompositeState.builder()
                            .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_CULL_SHADER)
                            .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                            .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                            .setCullState(CULL)
                            .setLightmapState(LIGHTMAP)
                            .setOverlayState(OVERLAY)
                            .setWriteMaskState(COLOR_WRITE)
                            .createCompositeState(false));
        }
    }

    public DetachedStemRenderer(BlockEntityRendererProvider.Context context){}
    @Override public void render(DetachedStemBlockEntity stem,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        pose.pushPose();pose.translate(.5,0,.5);
        // 1. Opaque hoops first (entityCutoutNoCull), flushed before the translucent pass.
        if(stem.bottled()){
            PropModels.renderPart("brood_bottle","part_0",null,pose,buffers,light,OverlayTexture.NO_OVERLAY);
            PropModels.renderPart("brood_bottle","part_1",null,pose,buffers,light,OverlayTexture.NO_OVERLAY);
        }
        // 2. Opaque cut stalk and unborn children so the submerged stalk writes depth before liquid and glass blend over it.
        if(stem.count()>0){
            pose.pushPose();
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
            pose.popPose();
        }
        // 3. Translucent inner liquid (depth-writing), then outer glass (color-only so glass never depth-culls liquid).
        if(stem.bottled()){
            var liquid=stem.liquidLevel();
            if(liquid.kind()!=DetachedCulture.LiquidKind.EMPTY)
                drawLiquid(buffers.getBuffer(BOTTLE_LIQUID_CULL),liquid.kind(),liquid.topUnits()/16f,pose.last(),light);
            else
                drawDisc(buffers.getBuffer(BOTTLE_GLASS_OVERLAY),pose.last(),INNER_FLOOR_Y,true,GLASS_U,255,255,255,255,light);
            PropModels.renderPart("brood_bottle","part_2",BOTTLE_GLASS_OVERLAY,pose,buffers,light,OverlayTexture.NO_OVERLAY);
            PropModels.renderPart("brood_bottle","part_3",BOTTLE_GLASS_OVERLAY,pose,buffers,light,OverlayTexture.NO_OVERLAY);
        }
        pose.popPose();
    }
    private static void drawLiquid(VertexConsumer out,DetachedCulture.LiquidKind kind,float top,PoseStack.Pose mat,int light){
        int baseR,baseG,baseB,sideA,topR,topG,topB,topA,shadeStep;
        switch(kind){
            case WATER -> {baseR=142;baseG=206;baseB=240;sideA=68;topR=192;topG=232;topB=252;topA=86;shadeStep=-10;}
            case SUGAR_WATER -> {baseR=222;baseG=228;baseB=166;sideA=84;topR=244;topG=246;topB=204;topA=100;shadeStep=-10;}
            case ORANGE_JUICE -> {baseR=255;baseG=142;baseB=26;sideA=160;topR=255;topG=186;topB=56;topA=168;shadeStep=-14;}
            default -> {return;}
        }
        var pose=mat.pose();
        for(int i=0;i<LIQUID_SIDES;i++){
            double a0=i*2*Math.PI/LIQUID_SIDES,a1=(i+1)*2*Math.PI/LIQUID_SIDES;
            float x0=(float)Math.cos(a0)*LIQUID_RADIUS,z0=(float)Math.sin(a0)*LIQUID_RADIUS;
            float x1=(float)Math.cos(a1)*LIQUID_RADIUS,z1=(float)Math.sin(a1)*LIQUID_RADIUS;
            float nx=(float)Math.cos((a0+a1)*.5),nz=(float)Math.sin((a0+a1)*.5);
            int shade=(i&1)==0?0:shadeStep;
            int r=baseR+shade,g=baseG+shade,b=baseB+shade/2;
            // Outward CCW winding so entityTranslucentCull renders only the near face over the opaque stalk.
            out.addVertex(pose,x0,LIQUID_BOTTOM,z0).setColor(r,g,b,sideA).setUv(WHITE_U,PALETTE_V).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,nx,0,nz);
            out.addVertex(pose,x0,top,z0).setColor(r,g,b,sideA).setUv(WHITE_U,PALETTE_V).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,nx,0,nz);
            out.addVertex(pose,x1,top,z1).setColor(r,g,b,sideA).setUv(WHITE_U,PALETTE_V).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,nx,0,nz);
            out.addVertex(pose,x1,LIQUID_BOTTOM,z1).setColor(r,g,b,sideA).setUv(WHITE_U,PALETTE_V).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,nx,0,nz);
        }
        drawDisc(out,mat,top,true,WHITE_U,topR,topG,topB,topA,light);
        drawDisc(out,mat,LIQUID_BOTTOM,false,WHITE_U,baseR,baseG,baseB,sideA,light);
    }
    private static void drawDisc(VertexConsumer out,PoseStack.Pose mat,float y,boolean up,float u,int r,int g,int b,int a,int light){
        var pose=mat.pose();float ny=up?1f:-1f;
        for(int i=0;i<LIQUID_SIDES;i++){
            double a0=i*2*Math.PI/LIQUID_SIDES,a1=(i+1)*2*Math.PI/LIQUID_SIDES;
            float x0=(float)Math.cos(a0)*LIQUID_RADIUS,z0=(float)Math.sin(a0)*LIQUID_RADIUS;
            float x1=(float)Math.cos(a1)*LIQUID_RADIUS,z1=(float)Math.sin(a1)*LIQUID_RADIUS;
            float fx=up?x1:x0,fz=up?z1:z0,sx=up?x0:x1,sz=up?z0:z1;
            out.addVertex(pose,0,y,0).setColor(r,g,b,a).setUv(u,PALETTE_V).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,0,ny,0);
            out.addVertex(pose,fx,y,fz).setColor(r,g,b,a).setUv(u,PALETTE_V).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,0,ny,0);
            out.addVertex(pose,sx,y,sz).setColor(r,g,b,a).setUv(u,PALETTE_V).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,0,ny,0);
            out.addVertex(pose,0,y,0).setColor(r,g,b,a).setUv(u,PALETTE_V).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,0,ny,0);
        }
    }
    @Override public boolean shouldRenderOffScreen(DetachedStemBlockEntity stem){return true;}
}
