package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.longshou.mcyukkuri.client.capture.DrawEvidence;
import io.github.longshou.mcyukkuri.client.capture.PoseTap;
import com.mojang.math.Axis;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.family.LiveBirthGeometry;
import io.github.longshou.mcyukkuri.motor.geom.BodyShape;
import io.github.longshou.mcyukkuri.pose.Belly;
import io.github.longshou.mcyukkuri.pose.BellySurface;
import io.github.longshou.mcyukkuri.pose.BirthOpening;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Client-only view of the saved litter. Clipping and emergence never create an entity. */
final class LiveBirthRenderer {
    private static final Map<YukkuriModel,float[]> CHILDREN=new WeakHashMap<>(),MAMU=new WeakHashMap<>(),MARKS=new WeakHashMap<>();
    static float contraction(YukkuriView mother,float partial){
        if(mother.liveDeliveryTicks()<0||Integer.bitCount(mother.liveBornMask())>=mother.liveChildCount()||!mother.visibleWounds().isEmpty())return 0;
        // A paused server phase also pauses the contraction; interpolation cannot advance a birth.
        return LiveBirthGeometry.contraction(mother.liveDeliveryTicks());
    }
    static Delivery prepare(YukkuriView mother,YukkuriModel model,float partial){
        boolean recovering=mother.getAnimationId().equals("postpartum")&&LiveBirthGeometry.closing(mother.livePregnancyProgress())>0;
        boolean unborn=mother.liveDeliveryTicks()>=0&&Integer.bitCount(mother.liveBornMask())<mother.liveChildCount();
        if(!unborn&&!recovering)return null;
        if(!mother.visibleWounds().isEmpty()||!mother.contactPose().equals("NONE"))return null;
        if(MAMU.computeIfAbsent(model,key->key.deliveryMamuVertices(false)).length==0)return null;
        return new Delivery(mother,model,contraction(mother,partial));
    }
    static void renderDose(YukkuriView entity,PoseStack pose,MultiBufferSource buffers,int light){
        // Single-use applicator at the rear; the extruded piping bag has its nozzle at y=0, so point it inward.
        pose.pushPose();pose.translate(0,.10,.64);pose.mulPose(Axis.XP.rotationDegrees(90));
        pose.scale(.75f,.75f,.75f);pose.translate(0,-PropModels.height("reproductive_filling"),0);
        PropModels.render("reproductive_filling",1,pose,buffers,light,OverlayTexture.NO_OVERLAY);pose.popPose();
    }
    static final class Delivery {
        private final YukkuriView mother;
        private final BirthOpening birth;
        private final String childId;
        private final boolean visible;
        void follow(Matrix4f pose){birth.follow(pose);}
        Delivery(YukkuriView mother,YukkuriModel model,float contraction){
            this.mother=mother;
            float belly=LiveBirthGeometry.drawnBelly(mother);
            int next=0;while(next<mother.liveChildCount()&&(mother.liveBornMask()&(1<<next))!=0)next++;
            boolean unborn=next<mother.liveChildCount()&&mother.liveDeliveryTicks()>=0;
            childId=unborn?mother.liveChildAssetId(next):mother.assetId();
            visible=unborn&&mother.liveDeliveryTicks()>LiveBirthGeometry.emergenceStart(next);
            // One newborn size: this body is the entity that will spawn — its own birth size times its form scale
            // (GrowthSize.physicalBirth, which is what its growth scale comes to). Her growth scale only turns that
            // size into her model units, so a small or large mother never draws the child at another size.
            // The saved server clock owns both pushes and the breath between them. Never advance
            // this with render time: a blocked outlet must hold the child and the mother's effort.
            var child=!unborn?null:new BirthOpening.Child(CHILDREN.computeIfAbsent(YukkuriModel.get(childId),key->key.deliveryVertices()),
                    (float)BodyShape.of(childId).height(),mother.birthChildScale(next)/Math.max(.001f,mother.growthScale()),
                    LiveBirthGeometry.emergenceProgress(mother.liveDeliveryTicks(),next),visible,
                    (float)LiveBirthGeometry.visibleExitHeight(mother,next)*16/mother.growthScale(),-(float)LiveBirthGeometry.visibleExitFront(mother,next)*16/mother.growthScale(),
                    (float)LiveBirthGeometry.FLOOR*16/mother.growthScale());
            float extension=unborn?LiveBirthGeometry.smooth(mother.liveDeliveryTicks()/5f)
                    :LiveBirthGeometry.closing(belly);
            // The selected mamu_base + mamu_mark, in its authored extended pose. The model's
            // ordinary anatomy pass remains hidden to avoid drawing it twice.
            var own=BodyShape.of(mother.assetId()).outlet();
            birth=new BirthOpening(Belly.of(mother.assetId()),model.bellyVertices(),MAMU.computeIfAbsent(model,key->key.deliveryMamuVertices(false)),
                    MARKS.computeIfAbsent(model,key->key.deliveryMamuVertices(true)),new Vector3f((float)own.x(),(float)own.y(),(float)own.z()),belly,contraction,child,extension);
        }
        boolean drawMotherTriangle(PoseStack pose,VertexConsumer buffer,int light,int overlay,Vector3f[] posed,Vector3f[] normals,float[] uv){
            return drawMotherTriangle(pose,buffer,light,overlay,posed,normals,uv,255,255,255,1,1,1);
        }
        boolean drawMotherTriangle(PoseStack pose,VertexConsumer buffer,int light,int overlay,Vector3f[] posed,Vector3f[] normals,float[] uv,
                                   int red,int green,int blue,float alphaA,float alphaB,float alphaC){
            return birth.cut(posed,normals,uv,alphaA,alphaB,alphaC,piece->polygon(pose,buffer,light,overlay,piece,red,green,blue));
        }
        void render(BellySurface surface,PoseStack pose,MultiBufferSource buffers,int light,Matrix4f start,float partial){
            var evidence=PoseTap.active()?new DrawEvidence(pose.last().pose()):null;
            if(visible){
                var raw=buffers.getBuffer(RenderType.entityCutoutNoCull(MCYukkuri.id("textures/entity/"+childId+"/sleep.png")));
                var buffer=evidence==null?raw:evidence.buffer("prop",raw);
                birth.child(piece->polygon(pose,buffer,light,OverlayTexture.NO_OVERLAY,piece,255,255,255));
            }
            var raw=buffers.getBuffer(RenderType.entityCutoutNoCull(MCYukkuri.id("textures/entity/"+mother.assetId()+"/neutral.png")));
            var ink=evidence==null?raw:evidence.buffer("body",raw);
            birth.opening(surface,piece->polygon(pose,ink,light,OverlayTexture.NO_OVERLAY,piece,255,255,255));
            if(evidence!=null)PoseTap.surfaces(mother,start,pose.last().pose(),partial,evidence.meshes);
        }
    }
    private static void polygon(PoseStack stack,VertexConsumer buffer,int light,int overlay,List<BirthOpening.Vertex> polygon,int r,int g,int b){
        for(int i=1;i+1<polygon.size();i++){
            BirthOpening.Vertex[] tri={polygon.getFirst(),polygon.get(i),polygon.get(i+1)};
            var normal=new Vector3f(tri[1].point()).sub(tri[0].point()).cross(new Vector3f(tri[2].point()).sub(tri[0].point()));if(normal.lengthSquared()<1e-12)continue;normal.normalize();
            for(int k=0;k<4;k++){var v=tri[Math.min(k,2)];var lit=v.light()==null?normal:v.light();buffer.addVertex(stack.last().pose(),v.point().x/16,v.point().y/16,v.point().z/16).setColor(Math.round(r*v.tone()),Math.round(g*v.tone()),Math.round(b*v.tone()),
                    Math.round(Math.clamp(v.alpha(),0,1)*255)).setUv(v.u(),v.v()).setOverlay(overlay).setLight(light).setNormal(stack.last(),lit.x,lit.y,lit.z);}
        }
    }
    private LiveBirthRenderer(){}
}
