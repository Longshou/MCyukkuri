package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.ToDoubleFunction;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The mother's front while a child is born: the mark of her opening on her skin, held apart by whatever comes through it, the hole
 * there, and the child as far as it is out. There is one such drawing; how the mark looks and how the child comes is the way drawn for
 * this birth ({@link BirthWay}). Built on the skin as it is drawn ({@link BellySurface}) in the frame of her root bone, so the game and
 * the offline preview draw the same birth.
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
    /** An unborn child's own mesh ({@link #unborn}): eight floats a vertex, and for each of them the place it shares with others ({@code places}, three floats each). */
    public record Unborn(float[] vertices,int[] place,float[] places,int[] sourceFirst){}
    @FunctionalInterface
    public interface ChildSheet {
        void draw(int sourceFirst, Vector3f[] points, Vector3f[] light, float[] uv);
    }
    /**
     * The child under way: its mesh and height, and its size in her model units. Where the opening just parts, also where its middle
     * and its feet are when it is born ({@code endZ}, {@code endY}) and the floor under it; where she is soft, its course.
     */
    public record Child(Unborn mesh,float height,float scale,float endY,float endZ,float floor,BirthCourse course){}

    /** What a child has on its head lies pressed on it while it comes through: all of it is this much taller than its body at the most. */
    public static final float CROWN=1.4f;
    /** Up to this share of its way the child comes through; on the rest of it, it slides free. */
    private static final float THROUGH=.8f;
    /** Half a box round the navel painted on a belly. */
    private static final float NAVEL=.45f;
    /** The columns of textures/entity/birth.png. */
    private static final float COLOURS=8;
    private final BirthWay way;
    private final SkinFront front;
    private final List<Vertex[]> child=new ArrayList<>(),mark=new ArrayList<>();
    private final int[] childSources;
    private final List<Vector3f> hole,navel;
    /** The plane a child comes through where the opening parts, along her skin from the upper edge of the opening down. */
    private float plane,middle,lean;
    private final Matrix4f root,rest;

    /**
     * {@code skin} is her front as it is drawn this frame, {@code pose} her root bone, {@code frame} that of her labour clip (or on from the birth), {@code press} what
     * her soft skin does. {@code child} null: only the mark. {@code shown} 0..1 brings the closed mark out of the skin.
     */
    public BirthOpening(BirthWay way,Belly body,BellySurface skin,Matrix4f pose,float belly,float contraction,float frame,SoftSkin.Press press,Child child,float shown){
        this.way=way;root=new Matrix4f(pose);rest=new Matrix4f(pose).invert();
        childSources = child == null ? null : child.mesh.sourceFirst;
        var outlet=body.opening(belly,contraction);front=new SkinFront(body,skin,outlet.z);
        float centre=press==null?outlet.y:press.y()*body.tall();
        // What holds the opening apart: the closed line itself, and whatever of the child passes through it.
        var apart=new ArrayList<Vector3f>();float still=1,open=0;
        if(child!=null&&frame>BirthClock.STRAIN){
            if(way.soft!=null)squeeze(child,frame,centre,apart);
            else{
                part(child,BirthClock.progress(frame),body.edge(belly,contraction),outlet);
                float left=0,right=0,low=Float.MAX_VALUE,high=-Float.MAX_VALUE;
                for(var p:apart(this::ahead)){apart.add(p);left=Math.min(left,p.x);right=Math.max(right,p.x);low=Math.min(low,p.y);high=Math.max(high,p.y);}
                open=frame>way.closeFrom?1-Clips.smooth((frame-way.closeFrom)/way.closeTicks):0;
                // The two ends of the line draw in to the child as it widens the opening, and come out again when the opening closes behind it.
                if(apart.size()>2){still=Math.max(0,1-(right-left)/(way.closeWide-.1f));open=1-still;centre=(low+high)/2;}
                else if(open>0)for(int n=0;n<16;n++)apart.add(new Vector3f(way.closeWide*open*(float)Math.cos(n*Math.PI/8),outlet.y+way.lineHigh*(float)Math.sin(n*Math.PI/8),0));
            }
        }
        if(way.soft!=null){
            float shut=shown>0?BirthWay.at(way.soft.skin.get("shut"),frame)*shown:0,ends=Math.max(0,shut*way.soft.pixel/2-way.bands[0].wide());
            if(shut>.5f){apart.add(new Vector3f(-ends,centre,0));apart.add(new Vector3f(ends,centre,0));}
        }else if(shown>.02f)for(int side:new int[]{-1,1})apart.add(new Vector3f(0,centre+(outlet.y+side*way.lineHigh*shown-centre)*still,0));
        hole=ring(apart,shown,Math.min(1,open*2));
        navel=way.soft==null?List.of():List.of(new Vector3f(outlet.x-NAVEL,outlet.y-NAVEL,0),new Vector3f(outlet.x+NAVEL,outlet.y-NAVEL,0),
                new Vector3f(outlet.x+NAVEL,outlet.y+NAVEL,0),new Vector3f(outlet.x-NAVEL,outlet.y+NAVEL,0));
    }
    /** Where the edges of the child cross from inside to outside. */
    private List<Vector3f> apart(ToDoubleFunction<Vector3f> behind){
        var out=new ArrayList<Vector3f>();
        for(var tri:child)for(int k=0;k<3;k++){
            Vector3f a=tri[k].point,b=tri[(k+1)%3].point;float before=(float)behind.applyAsDouble(a),after=(float)behind.applyAsDouble(b);
            if(before<=0!=after<=0)out.add(new Vector3f(a).lerp(b,before/(before-after)));
        }
        return out;
    }
    /** The bands of the mark round these points, drawn tight like skin; returns the hole they leave. The rim round the line comes out as the mark opens. */
    private List<Vector3f> ring(List<Vector3f> apart,float shown,float rim){
        if(apart.isEmpty())return List.of();
        var outlines=new ArrayList<List<Vector3f>>();outlines.add(hull(apart));
        float wide=0,tall=0;
        for(var band:way.bands){
            float out=outlines.size()==1?1:rim;wide+=(band.wide()*shown-wide)*out;tall+=(band.high()*shown-tall)*out;
            var wider=new ArrayList<Vector3f>();
            for(var p:apart)for(int x:new int[]{-1,1})for(int y:new int[]{-1,1})wider.add(new Vector3f(p.x+x*wide,p.y+y*tall,0));
            outlines.add(hull(wider));
        }
        float left=Float.MAX_VALUE,right=-Float.MAX_VALUE,low=Float.MAX_VALUE,high=-Float.MAX_VALUE;
        for(var p:apart){left=Math.min(left,p.x);right=Math.max(right,p.x);low=Math.min(low,p.y);high=Math.max(high,p.y);}
        var centre=new Vector3f((left+right)/2,(low+high)/2,0);
        var turns=new ArrayList<Double>();for(int k=0;k<48;k++)turns.add(k*Math.PI/24-Math.PI);
        for(var outline:outlines)for(var p:outline)turns.add(Math.atan2(p.y-centre.y,p.x-centre.x));
        turns.sort(null);
        int n=turns.size(),rows=outlines.size();var rays=new Vector3f[n][rows];
        for(int k=0;k<n;k++){float x=(float)Math.cos(turns.get(k)),y=(float)Math.sin(turns.get(k));
            for(int r=0;r<rows;r++){float far=reach(outlines.get(r),centre,x,y);rays[k][r]=new Vector3f(centre.x+x*far,centre.y+y*far,y);}}
        boolean open=(right-left)>.01f&&(high-low)>.01f;
        for(int k=0;k<n;k++){
            var a=rays[k];var b=rays[(k+1)%n];
            for(int r=1;r<rows;r++){var band=way.bands[r-1];int colour=a[r].z+b[r].z<0?band.below():band.above();mark.add(quad(colour,over(b[r-1]),over(b[r]),over(a[r]),over(a[r-1])));}
            if(!open)continue;
            // The wall of the hole goes in from its edge to a floor of the same colour, so nothing shows round the child.
            Vector3f nearA=over(a[0]),nearB=over(b[0]),farA=under(a[0]),farB=under(b[0]);
            mark.add(quad(way.inside,nearA,farA,farB,nearB));mark.add(quad(way.inside,under(centre),farB,farA,farA));
        }
        return open?outlines.getFirst():List.of();
    }
    private Vector3f over(Vector3f p){return new Vector3f(p.x,p.y,front.z(p.x,p.y)-.05f);}
    private Vector3f under(Vector3f p){return new Vector3f(p.x,p.y,front.z(p.x,p.y)+.16f);}
    private Vertex[] quad(int colour,Vector3f... corners){
        var out=new Vertex[4];var turned=new Matrix4f(rest).transpose();
        for(int i=0;i<4;i++)out[i]=new Vertex(root.transformPosition(new Vector3f(corners[i])),(colour+.5f)/COLOURS,.5f,1,turned.transformDirection(front.normal(corners[i].x,corners[i].y)).normalize());
        return out;
    }
    /**
     * Put the child where it is on its way: it comes through the plane front first, what is out of it always under the upper edge of the
     * opening, so it goes down as more of it is out; then it slides free to where it is born.
     */
    private void part(Child child,float progress,float edge,Vector3f outlet){
        float[] mesh=child.mesh.vertices;float scale=child.scale,height=child.height,half=height/2,top=0,near=Float.MAX_VALUE,far=-Float.MAX_VALUE,x=outlet.x;
        float low=Math.max(edge-height*scale*CROWN,child.floor);
        plane=front.z(outlet.x,outlet.y)-.015f;middle=outlet.y;lean=Math.max(0,(front.z(x,edge)-front.z(x,low))/(edge-low));
        for(int i=1;i<mesh.length;i+=8)top=Math.max(top,mesh[i]);
        float free=Clips.smooth((progress-THROUGH)/(1-THROUGH)),crush=top>height*CROWN?1-(1-free)*(1-(CROWN-1)*height/(top-height)):1;
        for(int i=0;i<mesh.length;i+=8){float depth=(mesh[i+2]-lean*pressed(mesh[i+1],height,crush))*scale;near=Math.min(near,depth);far=Math.max(far,depth);}
        float out=Math.min(1,progress/THROUGH)*(far-near+.03f),squeeze=Clips.smooth(progress/.12f)*(1-Clips.smooth((progress-.78f)/.22f));
        // First as if its feet stood at the middle of the opening: z is how far each point still is behind the plane.
        float highest=-Float.MAX_VALUE;
        for(int i=0;i<mesh.length;i+=24){
            var tri=triangle(mesh,i);
            for(var v:tri){
                float px=v.point.x,py=pressed(v.point.y,height,crush),behind=(v.point.z-lean*py)*scale-near-out;
                float pressure=squeeze*(float)Math.exp(-Math.pow(behind/.60,2)),nx=Math.min(1,Math.abs(px/6)),ny=Math.min(1,Math.abs((py-half)/half));
                float sx=(1-.24f*pressure)*(float)Math.sqrt(1-.32f*ny*ny*pressure),sy=(1-.18f*pressure)*(float)Math.sqrt(1-.32f*nx*nx*pressure);
                v.point.set(x+px*scale*sx,((py-half)*sy+half)*scale,behind);
            }
            for(int k=0;k<3;k++){
                Vector3f a=tri[k].point,b=tri[(k+1)%3].point;
                if(a.z<=0)highest=Math.max(highest,a.y);
                if(a.z<=0!=b.z<=0)highest=Math.max(highest,a.y+(b.y-a.y)*a.z/(a.z-b.z));
            }
            this.child.add(tri);
        }
        float feet=Math.max(child.floor,edge-(highest>-Float.MAX_VALUE?highest:height*scale));
        for(int i=0;i<mesh.length;i+=8){
            var p=this.child.get(i/24)[i/8%3].point;p.y+=feet;p.z+=planeAt(p.y);
            if(free>0)p.lerp(new Vector3f(x+mesh[i]*scale,child.endY+mesh[i+1]*scale,child.endZ+mesh[i+2]*scale),free);
        }
    }
    /** The height of a point of the child with what it has on its head pressed down on it. */
    private static float pressed(float y,float height,float crush){return y<=height?y:height+(y-height)*crush;}
    private float planeAt(float y){return plane+lean*(y-middle);}
    /** How far behind the plane a point is; what is ahead of it is out. */
    private float ahead(Vector3f p){return p.z-planeAt(p.y);}

    /**
     * The child on its way through soft skin: drawn out along its way, and no wider at her skin than the opening lets it; what is out swells up again, and its
     * way bends down. Every point passes her skin where it stands, so what is still inside never shows through it. The vertices come out placed.
     */
    private void squeeze(Child child,float frame,float y,List<Vector3f> apart){
        var c=child.course;var soft=c.soft;float scale=child.scale,centre=.635f*child.height*scale,crown=1.031f*child.height*scale,swing=soft.shape*soft.wobble(frame);
        float base=front.z(0,y),far=c.middle(frame)+.035f*c.child("shiver",frame)*(float)Math.sin(2*Math.PI*8*frame/20),out=base-(far-root.m12()*y-root.m32())/root.m22();
        float free=c.child("free",frame),lengthened=c.child("long",frame)*(1-.5f*swing),roll=(float)Math.toRadians(c.child("roll",frame)),cos=(float)Math.cos(roll),sin=(float)Math.sin(roll);
        float sx=c.child("sx",frame),sy=c.child("sy",frame),broad=c.child("broad",frame)*(1+swing),high=c.child("high",frame)*(1-swing),swell=soft.swell*c.share;
        float turns=(float)Math.toRadians(c.child("bend",frame)),bent=soft.bent*c.share;var middle=new Vector3f(0,y,base-out);var held=root.transformPosition(new Vector3f(middle));
        float[] at=child.mesh.places;var way=new Vector3f();moved=child.mesh;drawn=new float[at.length];behind=new float[at.length/3];straight=new float[at.length];
        for(int i=0;i<behind.length;i++){
            float px=at[i*3]*scale,py=at[i*3+1]*scale,pz=at[i*3+2]*scale*lengthened;
            // What it has on its head lies pressed on it until it is free.
            if(py>crown)py=crown+(py-crown)*(.35f+.65f*free);
            py-=centre;float x=px*cos-py*sin,over=px*sin+py*cos,d=out-pz,q=Clips.smooth(d/swell),h=.35f*Clips.smooth(-d/(1.6f*c.share));
            float wide=d>0?sx+(broad-sx)*q:sx+(1-sx)*h,tall=d>0?sy+(high-sy)*q:sy+(1-sy)*h,t=turns*Math.clamp(d/bent,0,1),up=over*tall,turned=(float)Math.sin(t),onward=(float)Math.cos(t),past=Math.max(0,d-bent);
            float sunk=d<=0||turns==0?0:-(1-onward)*bent/turns-past*turned,before=d<=0?d-.08f*Math.min(1,-d/.04f):turns==0?d:turned*bent/turns+past*onward;
            x*=wide;float here=y+sunk+up*onward,skin=front.z(x,here),z=skin+(base-skin)*Clips.smooth(d/(1.5f*c.share))-before-up*turned;
            straight[i*3]=x;straight[i*3+1]=here;straight[i*3+2]=z;behind[i]=z-skin;
            // Free of her it hangs upright again, whatever her own tilt is.
            root.transformPosition(way.set(x,here,z));
            drawn[i*3]=way.x+(x-middle.x+held.x-way.x)*free;drawn[i*3+1]=way.y+(here-middle.y+held.y-way.y)*free;drawn[i*3+2]=way.z+(z-middle.z+held.z-way.z)*free;
        }
        int[] place=moved.place;
        for(int i=0;i<place.length;i+=3)for(int k=0;k<3;k++){
            int a=place[i+k],b=place[i+(k+1)%3];if(behind[a]*behind[b]>=0)continue;
            float q=behind[a]/(behind[a]-behind[b]);apart.add(new Vector3f(straight[a*3]+(straight[b*3]-straight[a*3])*q,straight[a*3+1]+(straight[b*3+1]-straight[a*3+1])*q,0));
        }
    }
    /** The child squeezed out this frame: its mesh, where each of its places is drawn and where that is before her turn, and how far behind her skin. */
    private Unborn moved;
    private float[] drawn,straight,behind;
    /** So far behind her skin nothing of the child shows. */
    private static final float HIDDEN=.3f;

    /** How long an edge of a child may be that is squeezed (units of its own model): what bends has to bend alike in all its layers. */
    private static final float FINE=1.73f;
    /**
     * An unborn child of {@code skin} (start and count pairs) of its body and the {@code others}. For the soft way in small triangles, without the skin under
     * its hair, which always covers it, but not when both are pressed so small.
     */
    public static Unborn unborn(BirthWay way,float[] rest,int[] skin,int[] others,float height){
        // Keep each piece tied to the original triangle, including when the part ranges are
        // reordered or subdivided. A single mesh can then serve children of different coats.
        int[] ranges=Arrays.copyOf(skin,skin.length+others.length);
        System.arraycopy(others,0,ranges,skin.length,others.length);
        var source=java.util.stream.IntStream.builder();
        if(way.soft==null){
            int count=0;
            for(int i=1;i<ranges.length;i+=2)count+=ranges[i];
            var out=new float[count*8];
            for(int i=0,at=0;i<ranges.length;i+=2){
                int first=ranges[i],size=ranges[i+1];
                System.arraycopy(rest,first*8,out,at,size*8);
                at+=size*8;
                for(int j=first;j<first+size;j+=3)source.add(j);
            }
            return new Unborn(out,null,null,source.build().toArray());
        }
        var all=new ArrayList<float[]>();
        for(int p=0;p<ranges.length;p+=2)for(int first=ranges[p];first<ranges[p]+ranges[p+1];first+=3){
            int i=first*8;
            if(p<skin.length&&(rest[i+1]+rest[i+9]+rest[i+17])/3>=.8f*height)continue;
            int start=all.size();
            Fine.split(Arrays.copyOfRange(rest,i,i+24),FINE,all);
            for(int j=start;j<all.size();j++)source.add(first);
        }
        var out=new float[all.size()*24];for(int i=0;i<all.size();i++)System.arraycopy(all.get(i),0,out,i*24,24);
        int[] sourceFirst=source.build().toArray();
        var place=new int[out.length/8];var known=new HashMap<List<Integer>,Integer>();var places=new float[place.length*3];
        for(int i=0;i<place.length;i++){
            int next=known.size();var key=List.of(Math.round(out[i*8]*4096),Math.round(out[i*8+1]*4096),Math.round(out[i*8+2]*4096));
            place[i]=known.computeIfAbsent(key,k->next);if(place[i]==next)System.arraycopy(out,i*8,places,next*3,3);
        }
        return new Unborn(out,place,Arrays.copyOf(places,known.size()*3),sourceFirst);
    }
    private List<Vertex> placed(List<Vertex> polygon){
        var out=new ArrayList<Vertex>(polygon.size());for(var v:polygon)out.add(new Vertex(root.transformPosition(new Vector3f(v.point)),v.u,v.v,v.alpha,v.light));return out;
    }
    /**
     * Cut a posed triangle of her skin or face where the child comes through: false leaves it whole, otherwise {@code draw} takes the
     * convex pieces around the hole. {@code light} gives the normals of its corners, null for its own plane.
     */
    public boolean cut(Vector3f[] posed,Vector3f[] light,float[] uv,float alphaA,float alphaB,float alphaC,Consumer<List<Vertex>> draw){
        return cut(hole,posed,light,uv,alphaA,alphaB,alphaC,draw);
    }
    /** The same for the paint of the belly: its navel gives way to a mark that is not one. */
    public boolean cutPaint(Vector3f[] posed,Vector3f[] light,float[] uv,float alpha,Consumer<List<Vertex>> draw){
        if(navel.isEmpty())return cut(posed,light,uv,alpha,alpha,alpha,draw);
        boolean touched=cut(navel,posed,light,uv,alpha,alpha,alpha,piece->{
            for(int i=1;i+1<piece.size();i++){
                Vertex a=piece.getFirst(),b=piece.get(i),c=piece.get(i+1);Vector3f[] corners={a.point,b.point,c.point},lit=light==null?null:new Vector3f[]{a.light,b.light,c.light};
                if(!cut(hole,corners,lit,new float[]{a.u,a.v,b.u,b.v,c.u,c.v},a.alpha,b.alpha,c.alpha,draw))draw.accept(List.of(a,b,c));
            }
        });
        return touched||cut(posed,light,uv,alpha,alpha,alpha,draw);
    }
    private boolean cut(List<Vector3f> hole,Vector3f[] posed,Vector3f[] light,float[] uv,float alphaA,float alphaB,float alphaC,Consumer<List<Vertex>> draw){
        if(hole.size()<3)return false;
        // The hole is cut in the frame of the root bone; the posed skin is brought back there and the pieces placed again.
        Vector3f[] points={rest.transformPosition(new Vector3f(posed[0])),rest.transformPosition(new Vector3f(posed[1])),rest.transformPosition(new Vector3f(posed[2]))};
        if(points[0].z+points[1].z+points[2].z>0)return false;
        float left=Float.MAX_VALUE,right=-Float.MAX_VALUE,bottom=Float.MAX_VALUE,top=-Float.MAX_VALUE;
        for(var p:hole){left=Math.min(left,p.x);right=Math.max(right,p.x);bottom=Math.min(bottom,p.y);top=Math.max(top,p.y);}
        if(Math.min(points[0].x,Math.min(points[1].x,points[2].x))>right||Math.max(points[0].x,Math.max(points[1].x,points[2].x))<left
                ||Math.min(points[0].y,Math.min(points[1].y,points[2].y))>top||Math.max(points[0].y,Math.max(points[1].y,points[2].y))<bottom)return false;
        List<Vertex> remaining=new ArrayList<>();for(int i=0;i<3;i++)remaining.add(new Vertex(points[i],uv[i*2],uv[i*2+1],i==0?alphaA:i==1?alphaB:alphaC,light==null?null:new Vector3f(light[i])));
        // Subtract the convex hole, keeping every exterior strip of the textured triangle.
        for(int edge=0;edge<hole.size()&&!remaining.isEmpty();edge++){
            Vector3f a=hole.get(edge),b=hole.get((edge+1)%hole.size());var strip=clip(remaining,a,b,false);
            if(strip.size()>2)draw.accept(placed(strip));
            remaining=clip(remaining,a,b,true);
        }
        return true;
    }
    /** The part of the child that is out, in its own texture; the corners, their light and their texture are read at once. */
    public void child(BellySkin.Sheet draw){
        child((first,points,light,uv) -> draw.draw(points,light,uv));
    }
    public void child(ChildSheet draw){
        var points=new Vector3f[]{new Vector3f(),new Vector3f(),new Vector3f()};var light=new Vector3f();var lit=new Vector3f[]{light,light,light};var uv=new float[6];
        for(int t=0;t<child.size();t++){
            var tri=child.get(t);
            var piece=front(List.of(tri));
            for(int i=1;i+1<piece.size();i++){
                Vertex[] three={piece.getFirst(),piece.get(i),piece.get(i+1)};
                for(int k=0;k<3;k++){root.transformPosition(three[k].point,points[k]);uv[k*2]=three[k].u;uv[k*2+1]=three[k].v;}
                if(flat(points,light))draw.draw(childSources[t],points,lit,uv);
            }
        }
        if(moved==null)return;
        for(int i=0;i<moved.place.length;i+=3){
            int[] place=moved.place;if(behind[place[i]]>HIDDEN&&behind[place[i+1]]>HIDDEN&&behind[place[i+2]]>HIDDEN)continue;
            for(int k=0;k<3;k++){int at=place[i+k]*3;points[k].set(drawn[at],drawn[at+1],drawn[at+2]);uv[k*2]=moved.vertices[(i+k)*8+3];uv[k*2+1]=moved.vertices[(i+k)*8+4];}
            if(flat(points,light))draw.draw(childSources[i/3],points,lit,uv);
        }
    }
    /** The way a triangle looks; false: it has no face. */
    private static boolean flat(Vector3f[] p,Vector3f out){
        float ax=p[1].x-p[0].x,ay=p[1].y-p[0].y,az=p[1].z-p[0].z,bx=p[2].x-p[0].x,by=p[2].y-p[0].y,bz=p[2].z-p[0].z;
        out.set(ay*bz-az*by,az*bx-ax*bz,ax*by-ay*bx);if(out.lengthSquared()<1e-14f)return false;out.normalize();return true;
    }
    /** The mark of her opening, in textures/entity/birth.png. */
    public void mark(Consumer<List<Vertex>> draw){for(var piece:mark)draw.accept(List.of(piece));}
    private static Vertex[] triangle(float[] data,int start){
        Vertex[] result=new Vertex[3];for(int i=0;i<3;i++){int p=start+i*8;result[i]=new Vertex(new Vector3f(data[p],data[p+1],data[p+2]),data[p+3],data[p+4]);}return result;
    }
    private static float side(Vector3f a,Vector3f b,Vector3f p){return (b.x-a.x)*(p.y-a.y)-(b.y-a.y)*(p.x-a.x);}
    private static List<Vertex> clip(List<Vertex> input,Vector3f a,Vector3f b,boolean inside){
        return clip(input,p->side(a,b,p)*(inside?1:-1));
    }
    private List<Vertex> front(List<Vertex> input){return clip(input,p->-ahead(p));}
    private static List<Vertex> clip(List<Vertex> input,ToDoubleFunction<Vector3f> kept){
        var output=new ArrayList<Vertex>();if(input.isEmpty())return output;
        var previous=input.getLast();float before=(float)kept.applyAsDouble(previous.point);
        for(var current:input){
            float here=(float)kept.applyAsDouble(current.point);if(before>=0!=here>=0)output.add(previous.mix(current,before/(before-here)));
            if(here>=0)output.add(current);previous=current;before=here;
        }
        return output;
    }
    /** How far this outline is from a point inside it, in the direction (x, y). */
    private static float reach(List<Vector3f> outline,Vector3f from,float x,float y){
        float far=0;
        for(int k=0;k<outline.size();k++){
            Vector3f p=outline.get(k),q=outline.get((k+1)%outline.size());float ex=q.x-p.x,ey=q.y-p.y,det=x*ey-y*ex;if(Math.abs(det)<1e-9f)continue;
            float t=((p.x-from.x)*ey-(p.y-from.y)*ex)/det,u=((p.x-from.x)*y-(p.y-from.y)*x)/det;if(u>=-1e-4f&&u<=1+1e-4f)far=Math.max(far,t);
        }
        return far;
    }
    private static List<Vector3f> hull(List<Vector3f> points){
        points=new ArrayList<>(points);points.sort(Comparator.<Vector3f>comparingDouble(p->p.x).thenComparingDouble(p->p.y));
        var result=new ArrayList<Vector3f>();for(var p:points){while(result.size()>=2&&side(result.get(result.size()-2),result.getLast(),p)<=1e-7f)result.removeLast();result.add(new Vector3f(p.x,p.y,0));}
        int lower=result.size();for(int i=points.size()-2;i>=0;i--){var p=points.get(i);while(result.size()>lower&&side(result.get(result.size()-2),
                result.getLast(),p)<=1e-7f)result.removeLast();result.add(new Vector3f(p.x,p.y,0));}
        if(result.size()>1)result.removeLast();return result;
    }
}
