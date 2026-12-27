package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.longshou.mcyukkuri.client.YukkuriModel.Part;
import io.github.longshou.mcyukkuri.headwear.Headwear;
import io.github.longshou.mcyukkuri.headwear.HatDamageGeometry;
import io.github.longshou.mcyukkuri.headwear.HatSeat;
import java.util.ArrayList;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Vector3f;

/** Per-model headwear masks, face cells and drawing buffers; triangle scratch belongs to the model. */
final class HatDamageDraw {
    private final YukkuriModel o;
    HatDamageDraw(YukkuriModel owner){o=owner;}
    int level(){return hatDamage;}
    float fit(){return hatFit;}
    Vector3f seat(){return hatSeat;}
    void visual(int headwear){hatDamage=Headwear.visualLevel(headwear);hatFit=HatSeat.fit(o.id(),Headwear.visualFit(headwear));}
    void sampler(HatDamageFaces.Sampler sampler){
        hatSampler=sampler;
        for(int lvl=0;lvl<hatFacesByLevel.length;lvl++)hatFacesByLevel[lvl]=null;
    }
    void deferCaps(){hatCaps.clear();deferHatCaps=true;}
    void drawCaps(MultiBufferSource buffers){hatCaps.draw(buffers);}
    void reset(){hatDamage=0;hatFit=1;deferHatCaps=false;hatCaps.clear();}

    /** Accessory damage drawn this frame (0 whole, 1 frayed, 2 torn, 3 pieced back together) and its size relative to
     *  the body (headwear.Headwear.visual).  Damage keeps the whole mesh: square face cells are omitted and filled
     *  with a local-colour inner cap (client/HatDamageFaces). */
    private int hatDamage;
    private float hatFit=1;
    private int hatMaskGeneration=-1;
    private float[] hatBounds;
    private int[] hatSeatVertices;
    private final HatDamageFaces.Face[][][] hatFacesByLevel=new HatDamageFaces.Face[4][][];
    private HatDamageFaces.Sampler hatSampler;
    /** Living caps wait until the body and wounds finish; other render paths retain the body-buffer fallback. */
    private final HatCapQueue hatCaps=new HatCapQueue();
    private boolean deferHatCaps;
    private final Vector3f hatSeat=new Vector3f(),seatPoint=new Vector3f();
    private final Vector3f[] faceCorners={new Vector3f(),new Vector3f(),new Vector3f(),new Vector3f()};
    private final Vector3f[] cellCorners={new Vector3f(),new Vector3f(),new Vector3f(),new Vector3f()};
    private final Vector3f faceNormal=new Vector3f(),cellTemp=new Vector3f();
    private final float[] faceUv=new float[8];
    private final float[] cellUv=new float[8];
    private void refreshHatMasks(){
        var parts=o.parts();var restVertices=o.restVertices();
        if(hatMaskGeneration==HatDamageMask.generation()&&hatBounds!=null)return;
        hatMaskGeneration=HatDamageMask.generation();
        for(int lvl=0;lvl<hatFacesByLevel.length;lvl++)hatFacesByLevel[lvl]=null;
        var ranges=new ArrayList<Integer>();
        for(var p:parts)if(o.accessoryPart(p)){ranges.add(p.start());ranges.add(p.count());}
        int[] r=ranges.stream().mapToInt(Integer::intValue).toArray();
        hatBounds=HatDamageMask.bounds(restVertices,r);
        // The seat: the lowest accessory (or registered seat part) vertices, about which a small (not yet regrown) hat is drawn.
        var seatParts=HatSeat.parts(o.id());
        var seatRanges=new ArrayList<Integer>();
        for(var p:parts)if(o.accessoryPart(p)&&seatParts.contains(p.name())){seatRanges.add(p.start());seatRanges.add(p.count());}
        hatSeatVertices=HatSeat.lowest(restVertices,r,seatRanges.stream().mapToInt(Integer::intValue).toArray());
    }
    HatDamageFaces.Face[] hatFaces(int partIndex){
        var parts=o.parts();var restVertices=o.restVertices();
        refreshHatMasks();
        var byPart=hatFacesByLevel[hatDamage];
        if(byPart==null){byPart=new HatDamageFaces.Face[parts.size()][];hatFacesByLevel[hatDamage]=byPart;}
        var cached=byPart[partIndex];
        if(cached!=null)return cached;
        var p=parts.get(partIndex);
        cached=HatDamageFaces.build(restVertices,p.start(),p.count(),p.name(),hatBounds,hatDamage,hatSampler);
        byPart[partIndex]=cached;
        return cached;
    }
    void poseHatSeat(){
        refreshHatMasks();hatSeat.zero();if(hatSeatVertices.length==0)return;
        for(int v:hatSeatVertices){o.skin(v,seatPoint);hatSeat.add(seatPoint);}
        hatSeat.div(hatSeatVertices.length);
    }

    /** Draw the square face cells and close-colour inner caps of one accessory part. */
    void renderHatFaces(VertexConsumer buffer,PoseStack.Pose transform,Part part,HatDamageFaces.Face[] faces,int light,int overlay,int tint){
        // These aliases are the owner's exact renderPosed scratch buffers, never copies.
        var triangle=o.triangle();var normal=o.normal();var edge=o.edge();var vertices=o.vertices();
        for(var face:faces){
            if(face.original()){
                for(int first=face.originalStart();first<face.originalStart()+face.originalCount();first+=3){
                    for(int corner=0;corner<3;corner++)o.skin(first+corner,triangle[corner]);
                    if(hatFit<.999f)for(int corner=0;corner<3;corner++)triangle[corner].sub(hatSeat).mul(hatFit).add(hatSeat);
                    normal.set(triangle[1]).sub(triangle[0]);edge.set(triangle[2]).sub(triangle[0]);normal.cross(edge);
                    if(normal.lengthSquared()<1.0e-16f)continue;
                    normal.normalize();
                    for(int corner=0;corner<4;corner++){
                        int index=Math.min(corner,2),uv=(first+index)*8+3;
                        buffer.addVertex(transform.pose(),triangle[index].x/16,triangle[index].y/16,triangle[index].z/16)
                                .setColor(tint>>16&255,tint>>8&255,tint&255,255).setUv(vertices[uv],vertices[uv+1])
                                .setOverlay(overlay).setLight(light).setNormal(transform,normal.x,normal.y,normal.z);
                    }
                }
                continue;
            }
            int[] corners=face.corners();
            for(int k=0;k<4;k++){
                o.skin(corners[k],faceCorners[k]);
                if(hatFit<.999f)faceCorners[k].sub(hatSeat).mul(hatFit).add(hatSeat);
                faceUv[k*2]=vertices[corners[k]*8+3];faceUv[k*2+1]=vertices[corners[k]*8+4];
            }
            int n=face.n(),m=face.m();
            for(int i=0;i<n;i++)for(int j=0;j<m;j++){
                int cell=i*m+j;byte code=face.codes()[cell];
                float u0=i/(float)n,u1=(i+1f)/n,v0=j/(float)m,v1=(j+1f)/m;
                if(!HatDamageGeometry.cell(faceCorners,n,m,i,j,code,face.flip(),cellCorners,faceNormal,cellTemp))continue;
                cellUv[0]=bilerp(faceUv[0],faceUv[2],faceUv[4],faceUv[6],u0,v0);
                cellUv[1]=bilerp(faceUv[1],faceUv[3],faceUv[5],faceUv[7],u0,v0);
                cellUv[2]=bilerp(faceUv[0],faceUv[2],faceUv[4],faceUv[6],u1,v0);
                cellUv[3]=bilerp(faceUv[1],faceUv[3],faceUv[5],faceUv[7],u1,v0);
                cellUv[4]=bilerp(faceUv[0],faceUv[2],faceUv[4],faceUv[6],u1,v1);
                cellUv[5]=bilerp(faceUv[1],faceUv[3],faceUv[5],faceUv[7],u1,v1);
                cellUv[6]=bilerp(faceUv[0],faceUv[2],faceUv[4],faceUv[6],u0,v1);
                cellUv[7]=bilerp(faceUv[1],faceUv[3],faceUv[5],faceUv[7],u0,v1);
                if(code==HatDamageMask.HIDDEN){
                    emitCap(buffer,transform,cellCorners,multiply(face.cap()[cell],tint),light,overlay,faceNormal);
                }else if(code==HatDamageMask.EDGE){
                    emitCap(buffer,transform,cellCorners,multiply(face.rim()[cell],tint),light,overlay,faceNormal);
                }else{
                    emitCell(buffer,transform,cellCorners,cellUv,tint,light,overlay,faceNormal);
                }
            }
        }
    }
    private static int multiply(int color,int tint){
        return (((color>>16&255)*(tint>>16&255)/255)<<16)|(((color>>8&255)*(tint>>8&255)/255)<<8)|((color&255)*(tint&255)/255);
    }
    private static final float[] WHITE_UV={.5f,.5f,.5f,.5f,.5f,.5f,.5f,.5f};

    private static float bilerp(float a,float b,float c,float d,float u,float v){
        return a+(b-a)*u+(d-a)*v+(a-b+c-d)*u*v;
    }

    private void emitCap(VertexConsumer buffer,PoseStack.Pose transform,Vector3f[] points,int color,int light,int overlay,Vector3f normal){
        if(deferHatCaps)hatCaps.add(transform,points,color,light,overlay,normal);
        else emitCell(buffer,transform,points,WHITE_UV,color,light,overlay,normal);
    }

    private void emitCell(VertexConsumer buffer,PoseStack.Pose transform,Vector3f[] points,float[] uv,int color,int light,int overlay,Vector3f normal){
        emitTriangle(buffer,transform,points[0],points[1],points[2],uv,0,1,2,color,light,overlay,normal);
        emitTriangle(buffer,transform,points[0],points[2],points[3],uv,0,2,3,color,light,overlay,normal);
    }

    private void emitTriangle(VertexConsumer buffer,PoseStack.Pose transform,Vector3f a,Vector3f b,Vector3f c,float[] uv,
                              int ia,int ib,int ic,int color,int light,int overlay,Vector3f normal){
        int r=color>>16&255,g=color>>8&255,bl=color&255;
        emitVertex(buffer,transform,a,uv,ia*2,r,g,bl,light,overlay,normal);
        emitVertex(buffer,transform,b,uv,ib*2,r,g,bl,light,overlay,normal);
        emitVertex(buffer,transform,c,uv,ic*2,r,g,bl,light,overlay,normal);
        emitVertex(buffer,transform,c,uv,ic*2,r,g,bl,light,overlay,normal);
    }

    private static void emitVertex(VertexConsumer buffer,PoseStack.Pose transform,Vector3f point,float[] uv,int u,
                                   int r,int g,int bl,int light,int overlay,Vector3f normal){
        buffer.addVertex(transform.pose(),point.x/16,point.y/16,point.z/16).setColor(r,g,bl,255)
                .setUv(uv[u],uv[u+1]).setOverlay(overlay).setLight(light)
                .setNormal(transform,normal.x,normal.y,normal.z);
    }
}
