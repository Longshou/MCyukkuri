package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import org.joml.Matrix3f;
import io.github.longshou.mcyukkuri.body.CorpseFood;
import io.github.longshou.mcyukkuri.body.HalfFood;
import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.family.FamilyGeometry;
import io.github.longshou.mcyukkuri.family.RemainsStem;
import io.github.longshou.mcyukkuri.pose.SqueezeDeform;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import java.util.Map;
import java.util.WeakHashMap;

public final class RemainsRenderer extends EntityRenderer<RemainsEntity>{
    public RemainsRenderer(EntityRendererProvider.Context context){super(context);shadowRadius=.25f;}
    /** Everything a frame derives from one synced snapshot; the synced stack is replaced on every change, so its identity is the change signal. */
    private record Cached(ItemStack source,CompoundTag data,RemainsAssets.Look look,YukkuriModel.RemainsInputs inputs,java.util.List<RemainsStem> stems){}
    private static final Map<RemainsEntity,Cached> CACHE=new WeakHashMap<>();
    static void reload(){CACHE.clear();RemainsBake.reload();SplitHalfMesh.reload();}
    static void dissolve(RemainsEntity entity){
        if(entity.level() instanceof ClientLevel level)
            BodyEffectsRenderer.queueDissolve(level,entity.position(),entity.getBbWidth(),entity.getBbHeight(),asset(entity.data()),entity.isInWater());
    }
    private static Cached cached(RemainsEntity entity){
        var source=entity.syncedRemains();var hit=CACHE.get(entity);
        if(hit!=null&&hit.source()==source)return hit;
        var data=entity.data();
        hit=new Cached(source,data,RemainsAssets.resolve(asset(data),data),YukkuriModel.get(asset(data)).remainsInputs(data),RemainsStem.visibleAll(data));
        CACHE.put(entity,hit);return hit;
    }
    static String asset(CompoundTag data){String id=data.getString("Model");if(id.isEmpty())id=data.getString("Variant");return id.isEmpty()?"reimu":id;}
    static float renderScale(CompoundTag data){return RemainsEntity.dimension(data,"RenderScale",asset(data).startsWith("house_")?
            RemainsEntity.dimension(data,"SourceScale",.32f)/.32f:RemainsEntity.dimension(data,"SourceScale",1));}
    @Override public ResourceLocation getTextureLocation(RemainsEntity entity){return cached(entity).look().texture();}
    @Override public void render(RemainsEntity entity,float yaw,float partial,PoseStack pose,MultiBufferSource buffers,int light){
        shadowRadius=entity.getBbWidth()*.4f;
        pose.pushPose();pose.mulPose(Axis.YP.rotationDegrees(180-yaw));
        var cached=cached(entity);
        drawPose(entity,cached.data(),cached.look(),cached.inputs(),cached.stems(),renderScale(cached.data()),true,pose,buffers,light,OverlayTexture.NO_OVERLAY);
        pose.popPose();
        super.render(entity,yaw,partial,pose,buffers,light);
    }
    private static void drawPose(Object key,CompoundTag data,RemainsAssets.Look look,YukkuriModel.RemainsInputs inputs,
                                 java.util.List<RemainsStem> stems,float scale,boolean world,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        // Offered bodies lie cleaved in two independent halves with per-half shrink, scoop and empty peel (F14).
        var split=CorpseFood.split(data)?RemainsAssets.split():null;
        if(split!=null){
            drawSplitPose(data,look,inputs,stems,split,scale,world,pose,buffers,light,overlay);
            return;
        }
        // The death cause and the water stage choose the form: face, squash, tilt, skin overlay and ground decal (RemainsAssets).
        int rot=inputs.rotStage();
        // A corpse keeps its original capacity, so eating it changes its silhouette without ever regenerating it.
        float fullness=inputs.fullness();
        float fullnessHeight=fullness>2f/3f?1:fullness>1f/3f?.9f:fullness>0?.78f:.65f;
        float fullnessSpread=fullness>2f/3f?1:fullness>1f/3f?1.04f:fullness>0?1.08f:1.12f;
        // Rotting remains slump as an independent, cumulative change: stale a little, rotten flat and spread out.
        float rotSlump=rot==2?.72f:rot==1?.88f:1,rotSpread=rot==2?1.14f:rot==1?1.05f:1;
        if(world&&look.decal()!=null)decal(pose,buffers.getBuffer(RenderType.entityCutoutNoCull(look.decal())),look.decalRadius()*scale*fullnessSpread*rotSpread,light);
        pose.pushPose();
        // The tilt pivots on the ground contact; the source budget keeps it within the body's 12-degree limit.
        if(look.roll()!=0)pose.mulPose(Axis.ZP.rotationDegrees(look.roll()));
        boolean squeezed=inputs.hasSqueezeShape();
        float spread=scale*fullnessSpread*rotSpread;
        float sx=squeezed?spread:spread*look.sx();
        float sy=scale*Math.max(.15f,(squeezed?1f:look.sy())*fullnessHeight*rotSlump);
        float sz=squeezed?spread:spread*look.sz();
        pose.scale(sx,sy,sz);
        draw(key,data,look,inputs,new Matrix3f().scaling(sx/scale,sy/scale,sz/scale),pose,buffers,light,overlay);
        pose.popPose();
        if(!stems.isEmpty()){
            float heldScale=world?1:scale/renderScale(data);
            pose.pushPose();pose.scale(heldScale,heldScale,heldScale);
            for(var stem:stems){
                var root=FamilyGeometry.root(stem.mother()).add(stem.seat().right(),0,0);
                Vec3 anchor=new Vec3(root.x*sx,root.y*sy,root.z*sz).zRot((float)-Math.toRadians(look.roll()));
                // The root follows the squashed body. The hanging geometry keeps the death snapshot's proportions.
                FamilyRenderer.renderRemains(stem,anchor.scale(1/heldScale),look.roll(),world&&data.getBoolean(RemainsStem.FOLDED),rot,pose,buffers,light);
            }
            pose.popPose();
        }
    }
    /** Two-half offered remains: each half rolls around its outer ground contact and shrinks continuously per portion. */
    private static void drawSplitPose(CompoundTag data,RemainsAssets.Look look,YukkuriModel.RemainsInputs inputs,
                                      java.util.List<RemainsStem> stems,RemainsAssets.SplitLook split,float scale,boolean world,
                                      PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        int rot=inputs.rotStage();
        float rotSlump=rot==2?.72f:rot==1?.88f:1,rotSpread=rot==2?1.14f:rot==1?1.05f:1;
        float halfCap=CorpseFood.capacity(data)*.5f;
        float rLeft=halfCap<=0?0:Math.clamp(CorpseFood.half(data,HalfFood.Side.LEFT)/halfCap,0f,1f);
        float rRight=halfCap<=0?0:Math.clamp(CorpseFood.half(data,HalfFood.Side.RIGHT)/halfCap,0f,1f);
        float sxL=split.scaleXz(rLeft)*rotSpread*look.sx(),syL=Math.max(.15f,split.scaleY(rLeft)*rotSlump*look.sy()),szL=split.scaleXz(rLeft)*rotSpread*look.sz();
        float sxR=split.scaleXz(rRight)*rotSpread*look.sx(),syR=Math.max(.15f,split.scaleY(rRight)*rotSlump*look.sy()),szR=split.scaleXz(rRight)*rotSpread*look.sz();
        float drawScale=world?scale:scale/split.widthScale();
        if(world&&look.decal()!=null)decal(pose,buffers.getBuffer(RenderType.entityCutoutNoCull(look.decal())),
                look.decalRadius()*drawScale*split.widthScale()*rotSpread,light);
        var mesh=SplitHalfMesh.get(asset(data),look,inputs.shape());
        pose.pushPose();
        pose.scale(drawScale,drawScale,drawScale);
        mesh.renderHalves(split,1f,rLeft,sxL,syL,szL,rRight,sxR,syR,szR,rot,pose,buffers,light,overlay);
        pose.popPose();
        if(!stems.isEmpty()){
            float heldScale=world?1:drawScale/renderScale(data);
            pose.pushPose();pose.scale(heldScale,heldScale,heldScale);
            for(var stem:stems){
                var root=FamilyGeometry.root(stem.mother()).add(stem.seat().right(),0,0);
                boolean stemLeft=root.x<0;
                float sx=stemLeft?sxL:sxR,sy=stemLeft?syL:syR,sz=stemLeft?szL:szR;
                Vec3 anchor=mesh.transformHostAnchor(root,split,stemLeft,1f,sx,sy,sz).scale(drawScale);
                float hostRoll=(stemLeft?1f:-1f)*split.halfRollDeg();
                FamilyRenderer.renderRemains(stem,anchor.scale(1/heldScale),hostRoll,world&&data.getBoolean(RemainsStem.FOLDED),rot,pose,buffers,light);
            }
            pose.popPose();
        }
    }
    /** A flat square of filling or residue on the ground beneath the body. */
    private static void decal(PoseStack pose,VertexConsumer buffer,float radius,int light){
        var last=pose.last();float y=.02f;
        float[][] corners={{-radius,-radius,0,0},{-radius,radius,0,1},{radius,radius,1,1},{radius,-radius,1,0}};
        for(var c:corners)buffer.addVertex(last.pose(),c[0],y,c[1]).setColor(255,255,255,255).setUv(c[2],c[3])
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(last,0,1,0);
    }
    static void drawItem(Object key,CompoundTag data,float scale,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        var look=RemainsAssets.resolve(asset(data),data);
        drawPose(key,data,look,YukkuriModel.get(asset(data)).remainsInputs(data),RemainsStem.visibleAll(data),scale,false,pose,buffers,light,overlay);
    }
    /** {@code stretch} is how the remains are squashed about their size: a shell or table among them keeps its shape. */
    private static void draw(Object key,CompoundTag data,RemainsAssets.Look look,YukkuriModel.RemainsInputs inputs,Matrix3f stretch,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        // A corpse never changes pose: skin it once in model space per look (RemainsBake) and replay it under the remains pose.
        // Squeezed remains keep their individual killing shape, cracks and filling, so they render directly without altering RemainsBake.
        var model=YukkuriModel.get(asset(data));
        if(inputs.hasSqueezeShape()){
            var sqState=new SqueezeDeform.State(inputs.keptClamp()>=inputs.keptGrip()?SqueezeDeform.Mode.CLAMP:SqueezeDeform.Mode.GRIP,0f,inputs.keptGrip(),inputs.keptClamp());
            boolean hasCracks=inputs.wounds().stream().anyMatch(io.github.longshou.mcyukkuri.body.BodyWound::squeezeCrack);
            model.setSqueeze(sqState);
            model.setSqueezeCollapsed(hasCracks, true);
            try{
                model.setStretch(stretch);
                model.renderRemains(key,inputs,look,pose,buffers.getBuffer(RenderType.entityCutoutNoCull(look.texture())),buffers,light,overlay);
            }finally{
                model.clearSqueeze();
            }
            return;
        }
        var shape=inputs.shape();
        var held=model.hasHardParts()?stretch:null;
        RemainsBake.get(new BakeKey(asset(data),look,shape,held),recorder->{
            var origin=new PoseStack();
            model.setStretch(held);
            model.renderRemains(shape,shape,look,origin,recorder.getBuffer(RenderType.entityCutoutNoCull(look.texture())),recorder,
                    RemainsBake.LIGHT,RemainsBake.OVERLAY);
        }).replay(pose,buffers,light,overlay);
    }
    /** Everything that shapes a baked corpse mesh; fullness, size and tilt are applied by the pose at replay. */
    private record BakeKey(String asset,RemainsAssets.Look look,YukkuriModel.RemainsInputs shape,Matrix3f stretch){}
}
