package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.client.capture.DrawEvidence;
import io.github.longshou.mcyukkuri.client.capture.PoseTap;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.family.LiveBirthGeometry;
import io.github.longshou.mcyukkuri.motor.geom.BodyShape;
import io.github.longshou.mcyukkuri.pose.Belly;
import io.github.longshou.mcyukkuri.pose.BellySurface;
import io.github.longshou.mcyukkuri.pose.BirthClock;
import io.github.longshou.mcyukkuri.pose.BirthCourse;
import io.github.longshou.mcyukkuri.pose.BirthOpening;
import io.github.longshou.mcyukkuri.pose.BirthWay;
import io.github.longshou.mcyukkuri.pose.IndividualLook;
import io.github.longshou.mcyukkuri.pose.SoftSkin;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Client-only view of the saved litter. Clipping and emergence never create an entity. */
final class LiveBirthRenderer {
    private static final Map<YukkuriModel,Map<BirthWay,BirthOpening.Unborn>> CHILDREN=new WeakHashMap<>();
    /** The course of the last child a mother here was seen to bear: her skin still swings on from it when it is out. */
    private static final Map<YukkuriView,BirthCourse> LAST=new WeakHashMap<>();
    private static final ResourceLocation MARK=MCYukkuri.id("textures/entity/birth.png");
    private static boolean unborn(YukkuriView mother){return mother.liveDeliveryTicks()>=0&&Integer.bitCount(mother.liveBornMask())<mother.liveChildCount();}
    static float contraction(YukkuriView mother,float partial){
        if(!unborn(mother)||!mother.visibleWounds().isEmpty())return 0;
        // A paused server phase also pauses the contraction; interpolation cannot advance a birth.
        return LiveBirthGeometry.contraction(mother.liveDeliveryTicks(partial));
    }
    static Delivery prepare(YukkuriView mother,YukkuriModel model,float partial){
        String clip=mother.getAnimationId();boolean unborn=unborn(mother);
        // After the last birth the clip still says which way it was: what is left of the labour, then the rest.
        if(!unborn&&(!BirthWay.labour(clip)&&!BirthWay.resting(clip)||mother.livePregnancyProgress()<=.001f))return null;
        if(!mother.visibleWounds().isEmpty()||!mother.contactPose().equals("NONE"))return null;
        var way=unborn?mother.liveChildrenSync().way():BirthWay.ofClip(clip);
        if(!unborn&&way==BirthWay.PARTED&&LiveBirthGeometry.closing(mother.livePregnancyProgress())<=0)return null;
        return new Delivery(mother,way,clip,unborn,partial);
    }
    static void renderDose(YukkuriView entity,PoseStack pose,MultiBufferSource buffers,int light){
        // Single-use applicator at the rear; the extruded piping bag has its nozzle at y=0, so point it inward.
        pose.pushPose();pose.translate(0,.10,.64);pose.mulPose(Axis.XP.rotationDegrees(90));
        pose.scale(.75f,.75f,.75f);pose.translate(0,-PropModels.height("reproductive_filling"),0);
        PropModels.render("reproductive_filling",1,pose,buffers,light,OverlayTexture.NO_OVERLAY);pose.popPose();
    }
    static final class Delivery {
        private final YukkuriView mother;
        private final Belly body;
        private final BirthWay way;
        private final BirthOpening.Child child;
        private final SoftSkin.Press press;
        private final String childId;
        private final int[] childCoat;
        /** The frame of her labour clip, or on from a birth, and how far the closed mark is out of the skin. */
        private final float frame,shown;
        private BirthOpening birth;
        private Delivery(YukkuriView mother,BirthWay way,String clip,boolean unborn,float partial){
            this.mother=mother;this.way=way;body=Belly.of(mother.assetId());
            // The saved server clock owns both pushes and the breath between them. Never advance
            // this with render time: a blocked outlet must hold the child and the mother's effort.
            int next=Integer.bitCount(mother.liveBornMask());float ticks=unborn?Math.min(mother.liveDeliveryTicks(partial),LiveBirthGeometry.birthTick(next)-.01f):0;
            int index=unborn?LiveBirthGeometry.cycleIndex(ticks):-1;
            float since=mother.level().getGameTime()-mother.getAnimationStartTick()+partial;
            frame=unborn?LiveBirthGeometry.frame(ticks):BirthWay.labour(clip)?Math.max(BirthWay.BORN,since):BirthWay.BORN+Math.min(since,BirthClock.REST-.01f);
            shown=unborn?LiveBirthGeometry.smooth(ticks/5):way==BirthWay.PARTED?LiveBirthGeometry.closing(mother.livePregnancyProgress()):frame>100?0:1;
            if(way==BirthWay.SQUEEZED){
                BirthCourse course;
                if(index>=0)LAST.put(mother,course=LiveBirthGeometry.course(mother,BirthWay.labour(clip)?clip:way.clip("labor"),index));
                else course=unborn?null:LAST.get(mother);
                press=course!=null&&frame<100?course.press(frame):BirthCourse.press(way,frame);
            }else press=null;
            boolean coming=index==next&&frame>BirthClock.STRAIN;
            childId=coming?mother.liveChildAssetId(next):"";
            childCoat = coming ? YukkuriModel.get(childId).birthTints(
                    IndividualLook.inLitter(childId, mother.liveChildrenSync().types().value(), next)) : null;
            // One newborn size: this body is the entity that will spawn — its own birth size times its form scale
            // (GrowthSize.physicalBirth, which is what its growth scale comes to). Her growth scale only turns that
            // size into her model units, so a small or large mother never draws the child at another size.
            child=!coming?null:new BirthOpening.Child(CHILDREN.computeIfAbsent(YukkuriModel.get(childId),key->new IdentityHashMap<>()).computeIfAbsent(way,key->YukkuriModel.get(childId).unborn(key)),
                    (float)BodyShape.of(childId).height(),mother.birthChildScale(next)/Math.max(.001f,mother.growthScale()),
                    (float)LiveBirthGeometry.visibleExitHeight(mother,next)*16/mother.growthScale(),-(float)LiveBirthGeometry.visibleExitFront(mother,next)*16/mother.growthScale(),
                    (float)LiveBirthGeometry.FLOOR*16/mother.growthScale(),press==null?null:LAST.get(mother));
        }
        /** What her soft body does this frame on this pose of her root bone, or null. */
        SoftSkin softSkin(Matrix4f root){return press==null?null:new SoftSkin(body,press).on(root);}
        /** Her skin is posed: the mark lies on it and the child comes through it. */
        void open(BellySurface skin,Matrix4f root,float belly,float contraction){birth=new BirthOpening(way,body,skin,root,belly,contraction,frame,press,child,shown);}
        boolean drawMotherTriangle(PoseStack pose,VertexConsumer buffer,int light,int overlay,Vector3f[] posed,Vector3f[] normals,float[] uv){
            return drawMotherTriangle(pose,buffer,light,overlay,posed,normals,uv,255,255,255,1,1,1);
        }
        boolean drawMotherTriangle(PoseStack pose,VertexConsumer buffer,int light,int overlay,Vector3f[] posed,Vector3f[] normals,float[] uv,
                                   int red,int green,int blue,float alphaA,float alphaB,float alphaC){
            return birth.cut(posed,normals,uv,alphaA,alphaB,alphaC,piece->polygon(pose,buffer,light,overlay,piece,red,green,blue));
        }
        /** The same for the paint of the belly, in its tint. */
        boolean drawPaint(PoseStack pose,VertexConsumer buffer,int light,int overlay,Vector3f[] posed,Vector3f[] normals,float[] uv,int tint){
            return birth.cutPaint(posed,normals,uv,(tint>>>24)/255f,piece->polygon(pose,buffer,light,overlay,piece,tint>>16&255,tint>>8&255,tint&255));
        }
        void render(PoseStack pose,MultiBufferSource buffers,int light,Matrix4f start,float partial){
            if(birth==null)return;
            var evidence=PoseTap.active()?new DrawEvidence(pose.last().pose()):null;
            if(child!=null){
                var raw=buffers.getBuffer(RenderType.entityCutoutNoCull(MCYukkuri.id("textures/entity/"+childId+"/sleep.png")));
                var buffer=evidence==null?raw:evidence.buffer("prop",raw);
                var last=pose.last();
                birth.child((first,points,normals,uv)->{
                    int color = childCoat[first/3];
                    if (color == IndividualLook.OMIT) return;
                    for(int k=0;k<4;k++){int corner=Math.min(k,2);var point=points[corner];buffer.addVertex(last.pose(),point.x/16,point.y/16,point.z/16).setColor(0xff000000 | color).setUv(uv[corner*2],uv[corner*2+1])
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(last,normals[corner].x,normals[corner].y,normals[corner].z);}
                });
            }
            var raw=buffers.getBuffer(RenderType.entityCutoutNoCull(MARK));
            var ink=evidence==null?raw:evidence.buffer("body",raw);
            birth.mark(piece->polygon(pose,ink,light,OverlayTexture.NO_OVERLAY,piece,255,255,255));
            if(evidence!=null)PoseTap.surfaces(mother,start,pose.last().pose(),partial,evidence.meshes);
        }
    }
    private static void polygon(PoseStack stack,VertexConsumer buffer,int light,int overlay,List<BirthOpening.Vertex> polygon,int r,int g,int b){
        for(int i=1;i+1<polygon.size();i++){
            BirthOpening.Vertex[] tri={polygon.getFirst(),polygon.get(i),polygon.get(i+1)};
            var normal=new Vector3f(tri[1].point()).sub(tri[0].point()).cross(new Vector3f(tri[2].point()).sub(tri[0].point()));if(normal.lengthSquared()<1e-12)continue;normal.normalize();
            for(int k=0;k<4;k++){var v=tri[Math.min(k,2)];var lit=v.light()==null?normal:v.light();buffer.addVertex(stack.last().pose(),v.point().x/16,v.point().y/16,v.point().z/16).setColor(r,g,b,
                    Math.round(Math.clamp(v.alpha(),0,1)*255)).setUv(v.u(),v.v()).setOverlay(overlay).setLight(light).setNormal(stack.last(),lit.x,lit.y,lit.z);}
        }
    }
    private LiveBirthRenderer(){}
}
