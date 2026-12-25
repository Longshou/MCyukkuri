package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The mother's front while a child is born: her own opening stretched round it, the hole through her skin, and the child as far as it
 * is out. Built in rest space on the pregnant skin ({@link Belly#swell}) and placed with her root bone, so the game and the offline
 * preview draw the same birth.
 */
public final class BirthOpening {
    /** {@code light} is the posed normal of the skin there, null for a piece lit by its own plane. */
    public record Vertex(Vector3f point,float u,float v,float alpha,Vector3f light){
        public Vertex(Vector3f point,float u,float v){this(point,u,v,1,null);}
        Vertex mix(Vertex other,float q){
            return new Vertex(new Vector3f(point).lerp(other.point,q),u+(other.u-u)*q,v+(other.v-v)*q,alpha+(other.alpha-alpha)*q,
                    light==null?null:new Vector3f(light).lerp(other.light,q).normalize());
        }
    }
    /**
     * The child under way: its rest mesh and height, its size in her model units, how far it is ({@code progress} 0..1, shown once it
     * moves), where its middle stands when it is born ({@code endZ}) and the floor under it.
     */
    public record Child(float[] vertices,float height,float scale,float progress,boolean visible,float endZ,float floor){}

    /** How far round her opening the skin matters for it (model units at rest). */
    private static final float NEAR=4;
    private final List<Vertex[]> skin=new ArrayList<>(),child=new ArrayList<>(),mamu=new ArrayList<>();
    private final List<Vector3f> hole;
    private final Vector3f center;
    private final float plane,markU,markV;
    /** Root pose of the mother's current motion; the patch is built in rest space and placed with it. */
    private final Matrix4f root=new Matrix4f(),rest=new Matrix4f();

    /**
     * {@code body} is her rest body surface in small triangles ({@link BellySkin#ordinary}), {@code opening} her selected anatomy in its authored extended pose and {@code mark} its ink,
     * all as eight floats a vertex; {@code site} is where that anatomy sits on the rest surface; on a belly it moves to {@link Belly#outlet}. {@code child} null: only the opening,
     * settling after a birth. {@code extension} 0..1 brings the opening out of the skin.
     */
    public BirthOpening(Belly shape,float[] body,float[] opening,float[] mark,Vector3f site,float belly,float contraction,Child child,float extension){
        // The opening rides the belly as it is, and leans with the skin there: every point keeps its depth over the skin.
        var outlet=shape.outlet(belly,contraction);var ride=new Vector3f(outlet).sub(site);
        var ordinary=new ArrayList<Vertex[]>();
        for(int i=0;i<body.length;i+=24){
            if(body[i+2]>0||Math.abs(body[i]-site.x)>NEAR||Math.abs(body[i+1]-site.y)>NEAR)continue;
            ordinary.add(triangle(body,i));
            var tri=triangle(body,i);for(var v:tri)shape.swell(v.point,belly,contraction,Belly.Layer.SKIN);skin.add(tri);
        }
        float inkU=0,inkV=0;for(int i=0;i<mark.length;i+=8){inkU+=mark[i+3];inkV+=mark[i+4];}
        markU=mark.length>0?inkU/(mark.length/8):opening[3];markV=mark.length>0?inkV/(mark.length/8):opening[4];
        for(int i=0;i<opening.length;i+=24){
            var tri=triangle(opening,i);
            for(var vertex:tri){
                var p=vertex.point;float under=frontSurface(ordinary,p.x,p.y,site.z);
                p.x+=ride.x;p.y+=ride.y;p.z+=frontSurface(skin,p.x,p.y,outlet.z)-under;
            }
            mamu.add(tri);
        }
        // Use the actual curved component's front at its own site, not a second outlet.
        plane=frontSurface(mamu,outlet.x,outlet.y,outlet.z)-.015f;
        float[] newborn=child==null?new float[0]:child.vertices;float scale=child==null?1:child.scale,progress=child==null?1:child.progress;boolean visible=child!=null&&child.visible;
        float minZ=0,maxZ=0;for(int i=2;i<newborn.length;i+=8){minZ=Math.min(minZ,newborn[i]*scale);maxZ=Math.max(maxZ,newborn[i]*scale);}
        float endZ=child==null?plane:child.endZ;
        // Keep the child in the actual mamu through the two pushes. Only the last fifth
        // slides the fully emerged child to the collision-safe server spawn position.
        float startZ=plane-minZ,clearZ=plane-maxZ-.03f;
        float z=progress<=.8f?startZ+(clearZ-startZ)*(progress/.8f)
                :clearZ+(endZ-clearZ)*Clips.smooth((progress-.8f)/.2f);
        float bodyHeight=child==null?0:child.height,halfHeight=bodyHeight*.5f;
        float baseY=Math.max(child==null?0:child.floor,outlet.y-bodyHeight*scale*.5f);
        for(int i=0;i<newborn.length;i+=24){
            var tri=triangle(newborn,i);
            for(var v:tri){
                float px=v.point.x,py=v.point.y,pz=v.point.z*scale+z;
                float pressure=visible?Clips.smooth(progress/.12f)*(1-Clips.smooth((progress-.78f)/.22f))
                        *(float)Math.exp(-Math.pow((pz-plane)/.60,2)):0;
                float nx=Math.min(1,Math.abs(px/6)),ny=Math.min(1,Math.abs((py-halfHeight)/halfHeight));
                float sx=(1-.24f*pressure)*(float)Math.sqrt(1-.32f*ny*ny*pressure);
                float sy=(1-.18f*pressure)*(float)Math.sqrt(1-.32f*nx*nx*pressure);
                v.point.set(outlet.x+px*scale*sx,((py-halfHeight)*sy+halfHeight)*scale+baseY,pz);
            }
            this.child.add(tri);
        }
        var section=new ArrayList<Vector3f>();
        if(visible)for(var tri:this.child)for(int k=0;k<3;k++){
            Vector3f a=tri[k].point,b=tri[(k+1)%3].point;
            if((a.z<=plane&&b.z>plane)||(b.z<=plane&&a.z>plane))section.add(new Vector3f(a).lerp(b,(plane-a.z)/(b.z-a.z)));
        }
        var sectionHull=hull(section);hole=sectionHull.size()>2?sectionHull:List.of();center=new Vector3f(outlet.x,outlet.y,plane);
        if(hole.size()>2){
            center.x=0;center.y=0;for(var p:hole){center.x+=p.x/hole.size();center.y+=p.y/hole.size();}
            for(var p:hole){var radial=new Vector3f(p).sub(center);radial.z=0;if(radial.lengthSquared()>1e-10)p.fma(.018f,radial.normalize());p.z=plane;}
        }
        float halfWidth=0,halfHeightMamu=0,holeWidth=0,holeHeight=0;
        for(var tri:mamu)for(var vertex:tri){halfWidth=Math.max(halfWidth,Math.abs(vertex.point.x-outlet.x));halfHeightMamu=Math.max(halfHeightMamu,Math.abs(vertex.point.y-outlet.y));}
        for(var p:hole){holeWidth=Math.max(holeWidth,Math.abs(p.x-outlet.x));holeHeight=Math.max(holeHeight,Math.abs(p.y-outlet.y));}
        float swell=visible?Clips.smooth(progress/.2f)*(1-Clips.smooth((progress-.8f)/.2f)):0;
        float width=Math.max(1+.35f*swell,(holeWidth+.10f)/Math.max(.01f,halfWidth));
        float height=Math.max(1+.65f*swell,(holeHeight+.10f)/Math.max(.01f,halfHeightMamu));
        for(var tri:mamu)for(var vertex:tri){
            var p=vertex.point;
            // Elastic stretch dies away at the attachment edge. A rigid rectangular
            // patch must never rotate down or peel off the body like a hinged door.
            if(width!=1||height!=1){
                float depth=p.z-surfaceZ(p.x,p.y);
                float dx=p.x-outlet.x,dy=p.y-outlet.y;
                float radius=(float)Math.sqrt(Math.pow(dx/Math.max(.01f,halfWidth),2)+Math.pow(dy/Math.max(.01f,halfHeightMamu),2));
                float flex=1-Clips.smooth((radius-.35f)/.65f);
                p.x=outlet.x+dx*(1+(width-1)*flex);p.y=outlet.y+dy*(1+(height-1)*flex);
                p.z=surfaceZ(p.x,p.y)+depth;
            }
            p.z+=.6f*(1-extension);
        }
    }
    /** The vertices (eight floats each) of these parts of a rest mesh, given as start and count pairs. */
    public static float[] mesh(float[] rest,int[] parts){
        int count=0;for(int i=1;i<parts.length;i+=2)count+=parts[i];
        var out=new float[count*8];int at=0;
        for(int i=0;i<parts.length;i+=2){System.arraycopy(rest,parts[i]*8,out,at,parts[i+1]*8);at+=parts[i+1]*8;}
        return out;
    }
    /**
     * {@link #mesh} of her opening as its {@code extend} clip leaves it, by the clip's scale without its hinge rotation; body and idle
     * motion come with {@link #follow}.
     */
    public static float[] extended(Rig.Bone[] bones,Clips.Clip extend,Skin.Binding[] bindings,float[] rest,int[] parts){
        if(extend==null)return new float[0];
        var sampled=Rig.values(bones.length);for(var values:sampled)values[6]=values[7]=values[8]=1;
        for(var track:extend.tracks)if(bones[track.bone].name.startsWith("anatomy_"))track.sample(extend.duration,sampled[track.bone]);
        var transforms=new Matrix4f[bones.length];
        for(int i=0;i<bones.length;i++){
            transforms[i]=bones[i].parent<0?new Matrix4f():new Matrix4f(transforms[bones[i].parent]);
            Compose.unrotated(transforms[i],bones[i],sampled[i]);
        }
        var out=mesh(rest,parts);var point=new Vector3f();var other=new Vector3f();
        for(int i=0,at=0;i<parts.length;i+=2)for(int vertex=parts[i];vertex<parts[i]+parts[i+1];vertex++,at+=8){
            point.set(out[at],out[at+1],out[at+2]);other.set(point);
            Skin.blend(point,other,bindings[vertex],transforms);
            out[at]=point.x;out[at+1]=point.y;out[at+2]=point.z;
        }
        return out;
    }
    public void follow(Matrix4f pose){root.set(pose);rest.set(pose).invert();}
    private Vector3f at(Vector3f p){return root.transformPosition(new Vector3f(p));}
    private List<Vertex> placed(List<Vertex> polygon){
        var out=new ArrayList<Vertex>(polygon.size());for(var v:polygon)out.add(new Vertex(at(v.point),v.u,v.v,v.alpha,v.light));return out;
    }
    /**
     * Cut a posed triangle of her skin or face where the child comes through: false leaves it whole, otherwise {@code draw} takes the
     * convex pieces around the hole. {@code light} gives the normals of its corners, null for its own plane.
     */
    public boolean cut(Vector3f[] posed,Vector3f[] light,float[] uv,float alphaA,float alphaB,float alphaC,Consumer<List<Vertex>> draw){
        if(hole.size()<3)return false;
        // The hole is cut in rest space; the posed skin is brought back there and the pieces placed again.
        Vector3f[] points={rest.transformPosition(new Vector3f(posed[0])),rest.transformPosition(new Vector3f(posed[1])),rest.transformPosition(new Vector3f(posed[2]))};
        if((points[0].z+points[1].z+points[2].z)/3>plane+1.6f)return false;
        float left=Float.MAX_VALUE,right=-Float.MAX_VALUE,bottom=Float.MAX_VALUE,top=-Float.MAX_VALUE;
        for(var p:hole){left=Math.min(left,p.x);right=Math.max(right,p.x);bottom=Math.min(bottom,p.y);top=Math.max(top,p.y);}
        if(Math.min(points[0].x,Math.min(points[1].x,points[2].x))>right||Math.max(points[0].x,Math.max(points[1].x,points[2].x))<left
                ||Math.min(points[0].y,Math.min(points[1].y,points[2].y))>top||Math.max(points[0].y,Math.max(points[1].y,points[2].y))<bottom)return false;
        List<Vertex> remaining=new ArrayList<>();for(int i=0;i<3;i++)remaining.add(new Vertex(points[i],uv[i*2],uv[i*2+1],i==0?alphaA:i==1?alphaB:alphaC,light==null?null:new Vector3f(light[i])));
        around(remaining,draw);return true;
    }
    /** Subtract the convex hole, keeping every exterior strip of the textured triangle. */
    private void around(List<Vertex> remaining,Consumer<List<Vertex>> draw){
        for(int edge=0;edge<hole.size()&&!remaining.isEmpty();edge++){
            Vector3f a=hole.get(edge),b=hole.get((edge+1)%hole.size());
            draw.accept(placed(clip(remaining,a,b,false)));
            remaining=clip(remaining,a,b,true);
        }
    }
    /** The part of the child that is out, in its own texture. */
    public void child(Consumer<List<Vertex>> draw){for(var tri:child)draw.accept(placed(front(List.of(tri),plane)));}
    /** Her opening in her own texture: the authored component, only cut and stretched, so its UVs keep the approved skin and mark. */
    public void opening(Consumer<List<Vertex>> draw){
        for(var tri:mamu)if(hole.size()>2)around(new ArrayList<>(List.of(tri)),draw);else draw.accept(placed(List.of(tri)));
        for(int i=0;i<hole.size();i++){
            Vector3f a=hole.get(i),b=hole.get((i+1)%hole.size());
            var lipA=new Vector3f(a);var lipB=new Vector3f(b);
            lipA.z=frontSurface(mamu,a.x,a.y,plane);lipB.z=frontSurface(mamu,b.x,b.y,plane);
            // The inner wall joins the curved authored mamu to the clipping plane, so there
            // is no independent oval painted over it and no gap around the emerging child.
            var backA=new Vector3f(a).add(0,0,.16f);var backB=new Vector3f(b).add(0,0,.16f);
            draw.accept(placed(List.of(ink(lipA),ink(lipB),ink(backB),ink(backA))));
            draw.accept(placed(List.of(ink(new Vector3f(center).add(0,0,.16f)),ink(backB),ink(backA))));
        }
    }
    private Vertex ink(Vector3f point){return new Vertex(point,markU,markV);}
    private float surfaceZ(float x,float y){
        return frontSurface(skin,x,y,plane+.025f)-.005f;
    }
    private static float frontSurface(List<Vertex[]> mesh,float x,float y,float fallback){
        float best=Float.MAX_VALUE;
        for(var tri:mesh){var a=tri[0].point;var b=tri[1].point;var c=tri[2].point;
            float det=(b.x-a.x)*(c.y-a.y)-(b.y-a.y)*(c.x-a.x);if(Math.abs(det)<1e-8)continue;
            float u=((x-a.x)*(c.y-a.y)-(y-a.y)*(c.x-a.x))/det,v=((b.x-a.x)*(y-a.y)-(b.y-a.y)*(x-a.x))/det;
            if(u>=-.001&&v>=-.001&&u+v<=1.001)best=Math.min(best,a.z+(b.z-a.z)*u+(c.z-a.z)*v);
        }
        return best==Float.MAX_VALUE?fallback:best;
    }
    private static Vertex[] triangle(float[] data,int start){
        Vertex[] result=new Vertex[3];for(int i=0;i<3;i++){int p=start+i*8;result[i]=new Vertex(new Vector3f(data[p],data[p+1],data[p+2]),data[p+3],data[p+4]);}return result;
    }
    private static float side(Vector3f a,Vector3f b,Vector3f p){return (b.x-a.x)*(p.y-a.y)-(b.y-a.y)*(p.x-a.x);}
    private static List<Vertex> clip(List<Vertex> input,Vector3f a,Vector3f b,boolean inside){
        var output=new ArrayList<Vertex>();if(input.isEmpty())return output;
        var previous=input.getLast();float pd=side(a,b,previous.point)*(inside?1:-1);
        for(var current:input){float cd=side(a,b,current.point)*(inside?1:-1);if((pd>=0)!=(cd>=0))output.add(previous.mix(current,pd/(pd-cd)));
                if(cd>=0)output.add(current);previous=current;pd=cd;}return output;
    }
    private static List<Vertex> front(List<Vertex> input,float plane){
        var output=new ArrayList<Vertex>();var previous=input.getLast();float pd=plane-previous.point.z;
        for(var current:input){float cd=plane-current.point.z;if((pd>=0)!=(cd>=0))output.add(previous.mix(current,pd/(pd-cd)));if(cd>=0)output.add(current);previous=current;pd=cd;}return output;
    }
    private static List<Vector3f> hull(List<Vector3f> points){
        if(points.size()<3)return List.of();points.sort(Comparator.<Vector3f>comparingDouble(p->p.x).thenComparingDouble(p->p.y));
        var result=new ArrayList<Vector3f>();for(var p:points){while(result.size()>=2&&side(result.get(result.size()-2),result.getLast(),p)<=0)result.removeLast();result.add(new Vector3f(p));}
        int lower=result.size();for(int i=points.size()-2;i>=0;i--){var p=points.get(i);while(result.size()>lower&&side(result.get(result.size()-2),
                result.getLast(),p)<=0)result.removeLast();result.add(new Vector3f(p));}
        if(!result.isEmpty())result.removeLast();return result;
    }
}
