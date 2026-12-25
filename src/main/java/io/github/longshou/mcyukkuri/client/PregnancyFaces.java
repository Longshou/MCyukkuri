package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.longshou.mcyukkuri.pose.BellySurface;
import org.joml.Vector3f;

/** Draws the expression cards laid on the posed belly ({@link BellySurface#lay}). */
final class PregnancyFaces {
    static void render(Vector3f[] points,float[] uv,LiveBirthRenderer.Delivery delivery,
                       PoseStack stack,VertexConsumer buffer,int light,int overlay,BellySurface surface,float layerLift){
        render(points,uv,delivery,stack,buffer,light,overlay,surface,layerLift,255,255,255,1,1,1);
    }
    /** layerLift keeps the face slot's own depth layer (Skin.faceLayerLift) after the panel is fitted to the belly. */
    static void render(Vector3f[] points,float[] uv,LiveBirthRenderer.Delivery delivery,
                       PoseStack stack,VertexConsumer buffer,int light,int overlay,BellySurface surface,float layerLift,
                       int red,int green,int blue,float alphaA,float alphaB,float alphaC){
        float[] at=new float[6],alpha=new float[3];
        surface.lay(points,layerLift,(pane,normals,shares)->{
            for(int i=0;i<3;i++){
                float a=shares[i*3],b=shares[i*3+1],c=shares[i*3+2];
                at[i*2]=a*uv[0]+b*uv[2]+c*uv[4];at[i*2+1]=a*uv[1]+b*uv[3]+c*uv[5];alpha[i]=a*alphaA+b*alphaB+c*alphaC;
            }
            if(delivery!=null&&delivery.drawMotherTriangle(stack,buffer,light,overlay,pane,normals,at,red,green,blue,alpha[0],alpha[1],alpha[2]))return;
            for(int i=0;i<4;i++){
                int corner=Math.min(i,2);Vector3f point=pane[corner],normal=normals[corner];
                buffer.addVertex(stack.last().pose(),point.x/16,point.y/16,point.z/16).setColor(red,green,blue,Math.round(Math.clamp(alpha[corner],0,1)*255))
                        .setUv(at[corner*2],at[corner*2+1]).setOverlay(overlay).setLight(light)
                        .setNormal(stack.last(),normal.x,normal.y,normal.z);
            }
        });
    }

    private PregnancyFaces(){}
}
