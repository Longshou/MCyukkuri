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
    /** {@code light} is the posed normal of the skin there, null for a piece lit by its own plane; {@code tone} how bright it is, 1 as its texture says. */
    public record Vertex(Vector3f point,float u,float v,float alpha,Vector3f light,float tone){
        public Vertex(Vector3f point,float u,float v,float alpha,Vector3f light){this(point,u,v,alpha,light,1);}
        public Vertex(Vector3f point,float u,float v){this(point,u,v,1,null);}
        Vertex mix(Vertex other,float q){
            return new Vertex(new Vector3f(point).lerp(other.point,q),u+(other.u-u)*q,v+(other.v-v)*q,alpha+(other.alpha-alpha)*q,
                    light==null?null:new Vector3f(light).lerp(other.light,q).normalize(),tone);
        }
    }
    /**
     * The child under way: its rest mesh and height, its size in her model units, how far it is ({@code progress} 0..1, shown once it
     * moves), where its middle and its feet are when it is born ({@code endZ}, {@code endY}) and the floor under it.
     */
    public record Child(float[] vertices,float height,float scale,float progress,boolean visible,float endY,float endZ,float floor){}

    /** What a child has on its head lies pressed on it while it comes through: all of it is this much taller than its body at the most. */
    public static final float CROWN=1.4f;
    /** How far round her opening the skin matters for it (model units at rest). */
    private static final float NEAR=4;
    /** Up to this share of its way the child comes through; on the rest of it, it slides free. */
    private static final float THROUGH=.8f;
    private final List<Vertex[]> skin=new ArrayList<>(),child=new ArrayList<>(),mamu=new ArrayList<>();
    /** The hole through her skin, and its edge in short pieces where the skin round it is not flat. */
    private final List<Vector3f> hole,rim;
    private final Vector3f center;
    /** The plane the child comes through, along her skin from the upper edge of the opening down: its z at {@code middle}, and how much that rises with y. */
    private final float plane,middle,lean,markU,markV,skinU,skinV;
    /** How her skin stands out round the opening just now; null when it stays flat. */
    private final BirthShow.Mould mould;
    private final float stretch;
    /** Root pose of the mother's current motion; the patch is built in rest space and placed with it. */
    private final Matrix4f root=new Matrix4f(),rest=new Matrix4f();

    /**
     * {@code body} is her rest body surface in small triangles ({@link BellySkin#ordinary}), {@code base} and {@code ink} the skin and the mark of her selected anatomy in its authored extended pose,
     * all as eight floats a vertex; {@code site} is where that anatomy sits on the rest surface; on a belly it is at {@link Belly#opening}. {@code child} null: only the opening,
     * settling after a birth. {@code extension} 0..1 brings the opening out of the skin.
     */
    public BirthOpening(Belly shape,float[] body,float[] base,float[] ink,Vector3f site,float belly,float contraction,Child child,float extension){
        this(shape,body,base,ink,site,belly,contraction,child,extension,null,0);
    }
    /** The same in this way to show a birth, at this frame of it. */
    public BirthOpening(Belly shape,float[] body,float[] base,float[] ink,Vector3f site,float belly,float contraction,Child child,float extension,BirthShow show,float frame){
        // The opening rides the belly as it is, and leans with the skin there: every point keeps its depth over the skin.
        var outlet=shape.opening(belly,contraction);var ride=new Vector3f(outlet).sub(site);float edge=shape.edge(belly,contraction);
        var ordinary=new ArrayList<Vertex[]>();
        for(int i=0;i<body.length;i+=24){
            if(body[i+2]>0||Math.abs(body[i]-site.x)>NEAR||Math.abs(body[i+1]-site.y)>NEAR)continue;
            ordinary.add(triangle(body,i));
            var tri=triangle(body,i);for(var v:tri)shape.swell(v.point,belly,contraction,Belly.Layer.SKIN);skin.add(tri);
        }
        float inkU=0,inkV=0;for(int i=0;i<ink.length;i+=8){inkU+=ink[i+3];inkV+=ink[i+4];}
        markU=inkU/(ink.length/8);markV=inkV/(ink.length/8);skinU=body[3];skinV=body[4];
        float tall=(edge-outlet.y)/Belly.EDGE;var shaped=show==null?null:show.mould(frame,outlet,tall);
        mould=shaped==null||shaped.still()?null:shaped;stretch=show==null?0:show.stretch(frame);float gape=shaped==null?0:shaped.gape()*tall;
        // Its skin is hers, whatever its own texture says.
        var parts=new ArrayList<Vertex[]>();
        for(int i=0;i<base.length;i+=24){var tri=triangle(base,i);for(int k=0;k<3;k++)tri[k]=new Vertex(tri[k].point,body[3],body[4]);parts.add(tri);}
        for(int i=0;i<ink.length;i+=24)parts.add(triangle(ink,i));
        for(var tri:parts){
            for(var vertex:tri){
                var p=vertex.point;float under=frontSurface(ordinary,p.x,p.y,site.z);
                p.x+=ride.x;p.y+=ride.y;p.z+=frontSurface(skin,p.x,p.y,outlet.z)-under;
            }
            mamu.add(tri);
        }
        // Use the actual curved component's front at its own site, not a second outlet.
        plane=frontSurface(mamu,outlet.x,outlet.y,outlet.z)-.015f;middle=outlet.y;
        float tallest=child==null?1.7f*gape:child.height*child.scale*CROWN,low=child==null?edge-tallest:Math.max(edge-tallest,child.floor);
        lean=child==null&&gape<=0?0:Math.max(0,(frontSurface(skin,outlet.x,edge,plane)-frontSurface(skin,outlet.x,low,plane))/(edge-low));
        boolean visible=child!=null&&child.visible;
        if(child!=null)emerge(child,outlet.x,edge);
        var section=new ArrayList<Vector3f>();
        if(visible)for(var tri:this.child)for(int k=0;k<3;k++){
            Vector3f a=tri[k].point,b=tri[(k+1)%3].point;float before=ahead(a),after=ahead(b);
            if(before<=0!=after<=0)section.add(new Vector3f(a).lerp(b,before/(before-after)));
        }
        // A sleeve is as wide as the widest of what it goes round.
        if(visible&&shaped!=null&&shaped.sleeve()>0)for(var tri:this.child)for(var v:tri){
            float before=ahead(v.point);if(before<=0&&before>-shaped.sleeve())section.add(new Vector3f(v.point));
        }
        // It gapes a little while on its own, before it draws together again.
        if(gape>.02f)for(int i=0;i<18;i++){
            double turn=i*Math.PI/9;float x=outlet.x+gape*(float)Math.cos(turn),y=edge-gape*.85f+gape*.85f*(float)Math.sin(turn);section.add(new Vector3f(x,y,planeAt(y)));
        }
        var sectionHull=hull(section);hole=sectionHull.size()>2?sectionHull:List.of();center=new Vector3f(outlet.x,outlet.y,plane);
        if(hole.size()>2){
            center.x=0;center.y=0;for(var p:hole){center.x+=p.x/hole.size();center.y+=p.y/hole.size();}center.z=planeAt(center.y);
            for(var p:hole){var radial=new Vector3f(p).sub(center);radial.z=0;if(radial.lengthSquared()>1e-10)p.fma(.018f,radial.normalize());p.z=planeAt(p.y);}
        }
        if(mould!=null)mould.open(hole,center);
        rim=mould==null?hole:rounded(hole);
        float halfWidth=0,halfHeight=0,holeWidth=0,holeDepth=0;
        for(var tri:mamu)for(var vertex:tri){halfWidth=Math.max(halfWidth,Math.abs(vertex.point.x-outlet.x));halfHeight=Math.max(halfHeight,Math.abs(vertex.point.y-outlet.y));}
        for(var p:hole){holeWidth=Math.max(holeWidth,Math.abs(p.x-outlet.x));holeDepth=Math.max(holeDepth,outlet.y-p.y);}
        float progress=visible?child.progress:0,swell=Clips.smooth(progress/.2f)*(1-Clips.smooth((progress-THROUGH)/.2f));
        // It stretches to the sides and downwards; the upper edge stays under her mouth.
        float width=Math.max(1+.35f*swell,(holeWidth+.10f)/Math.max(.01f,halfWidth));
        float depth=Math.max(1+.65f*swell,(holeDepth+.10f)/Math.max(.01f,halfHeight));
        for(var tri:mamu)for(var vertex:tri){
            var p=vertex.point;
            // Elastic stretch dies away at the attachment edge. A rigid rectangular
            // patch must never rotate down or peel off the body like a hinged door.
            if(width!=1||depth!=1){
                float over=p.z-surfaceZ(p.x,p.y);
                float dx=p.x-outlet.x,dy=p.y-outlet.y;
                float radius=(float)Math.sqrt(Math.pow(dx/Math.max(.01f,halfWidth),2)+Math.pow(dy/Math.max(.01f,halfHeight),2));
                float flex=1-Clips.smooth((radius-.35f)/.65f);
                p.x=outlet.x+dx*(1+(width-1)*flex);if(dy<0)p.y=outlet.y+dy*(1+(depth-1)*flex);
                p.z=surfaceZ(p.x,p.y)+over;
            }
            p.z+=.6f*(1-extension);
        }
    }
    /**
     * Put the child where it is on its way: it comes through the plane front first, what is out of it always under the upper edge of the
     * opening, so it goes down as more of it is out; then it slides free to where it is born.
     */
    private void emerge(Child child,float x,float edge){
        float[] mesh=child.vertices;float scale=child.scale,height=child.height,half=height/2,top=0,near=Float.MAX_VALUE,far=-Float.MAX_VALUE;
        for(int i=1;i<mesh.length;i+=8)top=Math.max(top,mesh[i]);
        float free=Clips.smooth((child.progress-THROUGH)/(1-THROUGH)),crush=top>height*CROWN?1-(1-free)*(1-(CROWN-1)*height/(top-height)):1;
        float longer=1+stretch*(1-free),thinner=1-.3f*stretch*(1-free);
        for(int i=0;i<mesh.length;i+=8){float depth=(mesh[i+2]*longer-lean*pressed(mesh[i+1],height,crush))*scale;near=Math.min(near,depth);far=Math.max(far,depth);}
        float out=Math.min(1,child.progress/THROUGH)*(far-near+.03f),squeeze=child.visible?Clips.smooth(child.progress/.12f)*(1-Clips.smooth((child.progress-.78f)/.22f)):0;
        // First as if its feet stood at the middle of the opening: z is how far each point still is behind the plane.
        float highest=-Float.MAX_VALUE;
        for(int i=0;i<mesh.length;i+=24){
            var tri=triangle(mesh,i);
            for(var v:tri){
                float px=v.point.x,py=pressed(v.point.y,height,crush),behind=(v.point.z*longer-lean*py)*scale-near-out;
                float pressure=squeeze*(float)Math.exp(-Math.pow(behind/.60,2)),nx=Math.min(1,Math.abs(px/6)),ny=Math.min(1,Math.abs((py-half)/half));
                float sx=thinner*(1-.24f*pressure)*(float)Math.sqrt(1-.32f*ny*ny*pressure),sy=thinner*(1-.18f*pressure)*(float)Math.sqrt(1-.32f*nx*nx*pressure);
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
        var out=new ArrayList<Vertex>(polygon.size());for(var v:polygon)out.add(new Vertex(at(v.point),v.u,v.v,v.alpha,v.light,v.tone));return out;
    }
    /**
     * Cut a posed triangle of her skin or face where the child comes through: false leaves it whole, otherwise {@code draw} takes the
     * convex pieces around the hole. {@code light} gives the normals of its corners, null for its own plane.
     */
    public boolean cut(Vector3f[] posed,Vector3f[] light,float[] uv,float alphaA,float alphaB,float alphaC,Consumer<List<Vertex>> draw){
        if(hole.size()<3&&mould==null)return false;
        // The hole is cut in rest space; the posed skin is brought back there and the pieces placed again.
        Vector3f[] points={rest.transformPosition(new Vector3f(posed[0])),rest.transformPosition(new Vector3f(posed[1])),rest.transformPosition(new Vector3f(posed[2]))};
        float depth=(points[0].z+points[1].z+points[2].z)/3;
        if(depth>planeAt((points[0].y+points[1].y+points[2].y)/3)+1.6f&&(mould==null||depth>0))return false;
        List<Vertex> remaining=new ArrayList<>();for(int i=0;i<3;i++)remaining.add(new Vertex(points[i],uv[i*2],uv[i*2+1],i==0?alphaA:i==1?alphaB:alphaC,light==null?null:new Vector3f(light[i])));
        if(!moulded(remaining)&&!open(remaining))return false;
        pieces(remaining,draw);return true;
    }
    private boolean moulded(List<Vertex> polygon){
        if(mould==null)return false;
        float left=Float.MAX_VALUE,right=-Float.MAX_VALUE,bottom=Float.MAX_VALUE,top=-Float.MAX_VALUE;
        for(var v:polygon){left=Math.min(left,v.point.x);right=Math.max(right,v.point.x);bottom=Math.min(bottom,v.point.y);top=Math.max(top,v.point.y);}
        return mould.covers(left,right,bottom,top);
    }
    /** Whether the hole may reach into this polygon. */
    private boolean open(List<Vertex> polygon){
        if(hole.size()<3)return false;
        float left=Float.MAX_VALUE,right=-Float.MAX_VALUE,bottom=Float.MAX_VALUE,top=-Float.MAX_VALUE,west=Float.MAX_VALUE,east=-Float.MAX_VALUE,low=Float.MAX_VALUE,high=-Float.MAX_VALUE;
        for(var p:hole){left=Math.min(left,p.x);right=Math.max(right,p.x);bottom=Math.min(bottom,p.y);top=Math.max(top,p.y);}
        for(var v:polygon){west=Math.min(west,v.point.x);east=Math.max(east,v.point.x);low=Math.min(low,v.point.y);high=Math.max(high,v.point.y);}
        return west<=right&&east>=left&&low<=top&&high>=bottom;
    }
    /** What is left of a polygon of her front round the hole, standing out as the skin does there, posed. */
    private void pieces(List<Vertex> polygon,Consumer<List<Vertex>> draw){
        if(!moulded(polygon)){around(polygon,draw);return;}
        cells(polygon,BirthShow.Mould.GRID*BirthShow.Mould.WIDE,draw);
    }
    /** Cut a polygon along the lines of a grid, the same for every triangle, so no gap opens between two; into small cells where the skin is moulded finely. */
    private void cells(List<Vertex> polygon,float grid,Consumer<List<Vertex>> draw){
        boolean large=grid>BirthShow.Mould.GRID;
        float left=Float.MAX_VALUE,right=-Float.MAX_VALUE,bottom=Float.MAX_VALUE,top=-Float.MAX_VALUE;
        for(var v:polygon){left=Math.min(left,v.point.x);right=Math.max(right,v.point.x);bottom=Math.min(bottom,v.point.y);top=Math.max(top,v.point.y);}
        for(int i=(int)Math.floor(left/grid);i<=Math.floor(right/grid);i++){
            var column=band(band(polygon,0,i*grid,true),0,(i+1)*grid,false);if(column.size()<3)continue;
            for(int j=(int)Math.floor(bottom/grid);j<=Math.floor(top/grid);j++){
                var cell=band(band(column,1,j*grid,true),1,(j+1)*grid,false);if(cell.size()<3)continue;
                if(large&&mould.fine(i*grid,j*grid,grid)){cells(cell,BirthShow.Mould.GRID,draw);continue;}
                if(large)cell=dense(cell);
                float tone=large?1:mould.tone((i+.5f)*grid,(j+.5f)*grid);
                Consumer<List<Vertex>> stand=piece->{
                    var out=new ArrayList<Vertex>(piece.size());
                    for(var v:piece){
                        var p=v.point;Vector3f lit=null;
                        if(v.light!=null)lit=root.transformDirection(mould.light(rest.transformDirection(new Vector3f(v.light)).normalize(),p.x,p.y)).normalize();
                        out.add(new Vertex(at(new Vector3f(p.x,p.y,p.z-mould.out(p.x,p.y))),v.u,v.v,v.alpha,lit,tone));
                    }
                    draw.accept(out);
                };
                if(open(cell))cutOut(cell,stand);else stand.accept(cell);
            }
        }
    }
    /** A large cell gets the corners of the small ones beside it on its edge, so the two meet. */
    private static List<Vertex> dense(List<Vertex> cell){
        var out=new ArrayList<Vertex>();
        for(int i=0;i<cell.size();i++){
            Vertex a=cell.get(i),b=cell.get((i+1)%cell.size());out.add(a);
            int axis=Math.abs(a.point.x-b.point.x)<1e-5f?1:Math.abs(a.point.y-b.point.y)<1e-5f?0:-1;if(axis<0)continue;
            float grid=BirthShow.Mould.GRID,from=a.point.get(axis),to=b.point.get(axis);
            for(int k=1;k<BirthShow.Mould.WIDE;k++){
                float line=(from<to?(float)Math.floor(from/grid+1e-3f)+k:(float)Math.ceil(from/grid-1e-3f)-k)*grid,q=(line-from)/(to-from);
                if(q>1e-3f&&q<.999f)out.add(a.mix(b,q));
            }
        }
        return out;
    }
    private static List<Vector3f> rounded(List<Vector3f> hole){
        var out=new ArrayList<Vector3f>();
        for(int i=0;i<hole.size();i++){
            Vector3f a=hole.get(i),b=hole.get((i+1)%hole.size());int pieces=Math.max(1,(int)Math.ceil(a.distance(b)/BirthShow.Mould.GRID));
            for(int k=0;k<pieces;k++)out.add(new Vector3f(a).lerp(b,k/(float)pieces));
        }
        return out;
    }
    /** What of a polygon lies above (or not above) a line across x (axis 0) or y (axis 1). */
    private static List<Vertex> band(List<Vertex> input,int axis,float line,boolean above){
        var output=new ArrayList<Vertex>(input.size()+1);if(input.isEmpty())return output;
        var previous=input.getLast();float pd=(previous.point.get(axis)-line)*(above?1:-1);
        for(var current:input){
            float cd=(current.point.get(axis)-line)*(above?1:-1);
            if(pd>0&&cd<0||pd<0&&cd>0)output.add(previous.mix(current,pd/(pd-cd)));
            if(cd>=0)output.add(current);previous=current;pd=cd;
        }
        return output;
    }
    private void around(List<Vertex> polygon,Consumer<List<Vertex>> draw){
        if(hole.size()<3)draw.accept(placed(polygon));else cutOut(polygon,piece->draw.accept(placed(piece)));
    }
    /** Subtract the convex hole, keeping every exterior strip of the textured polygon. */
    private void cutOut(List<Vertex> remaining,Consumer<List<Vertex>> draw){
        for(int edge=0;edge<hole.size()&&!remaining.isEmpty();edge++){
            Vector3f a=hole.get(edge),b=hole.get((edge+1)%hole.size());
            var piece=clip(remaining,a,b,false);if(piece.size()>2)draw.accept(piece);
            remaining=clip(remaining,a,b,true);
        }
    }
    /** The part of the child that is out, in its own texture. */
    public void child(Consumer<List<Vertex>> draw){for(var tri:child)draw.accept(placed(front(List.of(tri))));}
    /** Her opening in her own texture: the authored component, only cut and stretched, in the light of the {@code belly} it lies on. */
    public void opening(BellySurface belly,Consumer<List<Vertex>> draw){
        Consumer<List<Vertex>> lying=piece->{
            var out=new ArrayList<Vertex>(piece.size());for(var v:piece)out.add(new Vertex(v.point,v.u,v.v,v.alpha,belly.light(v.point)));draw.accept(out);
        };
        for(var tri:mamu){
            if(mould==null){around(List.of(tri),lying);continue;}
            // A little further over the skin, whose cells are flat between their corners.
            var lit=new ArrayList<Vertex>(3);for(var v:tri)lit.add(new Vertex(new Vector3f(v.point).sub(0,0,.025f),v.u,v.v,v.alpha,belly.light(at(v.point))));
            if(lit.stream().anyMatch(v->v.light==null))lit.replaceAll(v->new Vertex(v.point,v.u,v.v,v.alpha,null));
            pieces(lit,draw);
        }
        for(int i=0;i<rim.size();i++){
            Vector3f a=rim.get(i),b=rim.get((i+1)%rim.size());
            // The inner wall joins the curved authored mamu, or her skin as it is drawn beyond it, to the clipping
            // plane, so there is no independent oval painted over it and no gap around the emerging child.
            float skinA=belly.front(a.x,a.y,a.z),skinB=belly.front(b.x,b.y,b.z);
            var lipA=new Vector3f(a.x,a.y,Math.min(frontSurface(mamu,a.x,a.y,a.z),skinA));var lipB=new Vector3f(b.x,b.y,Math.min(frontSurface(mamu,b.x,b.y,b.z),skinB));
            var backA=behind(a,skinA);var backB=behind(b,skinB);
            if(mould!=null){
                // Where the skin stands out it has a thick soft edge before it is dark inside.
                float outA=mould.out(a.x,a.y),outB=mould.out(b.x,b.y),thick=Math.min(.3f,.12f+.35f*Math.max(outA,outB));
                lipA.z-=outA;lipB.z-=outB;var innerA=new Vector3f(lipA.x,lipA.y,Math.min(lipA.z+thick,backA.z));var innerB=new Vector3f(lipB.x,lipB.y,Math.min(lipB.z+thick,backB.z));
                draw.accept(placed(List.of(flesh(lipB),flesh(lipA),flesh(innerA),flesh(innerB))));lipA=innerA;lipB=innerB;
            }
            draw.accept(placed(List.of(ink(lipB),ink(lipA),ink(backA),ink(backB))));
            draw.accept(placed(List.of(ink(behind(center,center.z)),ink(backB),ink(backA))));
        }
    }
    /** The place in the dark behind an edge of the hole: behind the plane and her skin there, whichever lies deeper. */
    private static Vector3f behind(Vector3f p,float skin){return new Vector3f(p.x,p.y,Math.max(p.z,skin)+.16f);}
    private Vertex ink(Vector3f point){return new Vertex(point,markU,markV);}
    private Vertex flesh(Vector3f point){return new Vertex(point,skinU,skinV,1,null,.8f);}
    private float surfaceZ(float x,float y){
        return frontSurface(skin,x,y,planeAt(y)+.025f)-.005f;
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
    private List<Vertex> front(List<Vertex> input){
        var output=new ArrayList<Vertex>();var previous=input.getLast();float pd=-ahead(previous.point);
        for(var current:input){float cd=-ahead(current.point);if((pd>=0)!=(cd>=0))output.add(previous.mix(current,pd/(pd-cd)));if(cd>=0)output.add(current);previous=current;pd=cd;}return output;
    }
    private static List<Vector3f> hull(List<Vector3f> points){
        if(points.size()<3)return List.of();points.sort(Comparator.<Vector3f>comparingDouble(p->p.x).thenComparingDouble(p->p.y));
        var result=new ArrayList<Vector3f>();for(var p:points){while(result.size()>=2&&side(result.get(result.size()-2),result.getLast(),p)<=0)result.removeLast();result.add(new Vector3f(p));}
        int lower=result.size();for(int i=points.size()-2;i>=0;i--){var p=points.get(i);while(result.size()>lower&&side(result.get(result.size()-2),
                result.getLast(),p)<=0)result.removeLast();result.add(new Vector3f(p));}
        if(!result.isEmpty())result.removeLast();return result;
    }
}
