package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.IntPredicate;
import org.joml.Vector3f;

/**
 * The skin of a pregnant body as it is drawn: the rings and columns the belly was modelled with ({@link Belly}), lying on the body's own
 * surface. The ordinary model has one flat pane across the whole front, which cannot be round. A corner is posed as the place of the
 * model's skin it lies on is, then goes to its place on the belly, so an ordinary body and one with no belly yet look the same.
 */
public final class BellySkin {
    /** From this much of the belly on the skin has the soft light of the belly; less of it keeps part of the model's own. */
    private static final float SOFT=.3f;
    /** A pane bent by more than this folds along the edge where it is fuller. */
    private static final float BENT=.02f;
    /** Where a corner of the skin lies: the first vertex of a model triangle, the shares of its corners, and the place on the unposed body. */
    private record Corner(int first,float a,float b,float c,Vector3f rest) {}
    /** The part of a triangle that lies on one model triangle: that one's first vertex, and a polygon by its corners' shares of the triangle. */
    private record Piece(int first,List<float[]> shape) {}
    /** Moves a posed point with the belly: where the unposed body has it, and the model triangle it lies on. */
    @FunctionalInterface public interface Move { void swell(Vector3f point,Vector3f rest,int first); }
    /** A triangle of the skin as drawn: its corners, the light there and the texture (u and v each); all are read at once. */
    @FunctionalInterface public interface Sheet { void draw(Vector3f[] points,Vector3f[] normals,float[] uv); }
    /** Where something drawn on the skin lies on it: for each of its pieces the triangle of the skin, and the shares of that one's corners and
     *  of its own at the piece's three corners. */
    public record Laid(int[] on,float[] skin,float[] own) {}
    /** How far the paint lies over the skin; the face lies further ({@link BellySurface}). */
    private static final float PAINT_OVER=.02f;

    private final float[] mesh;
    private final Belly wholeBelly;
    private final int[] firsts;
    private final Corner[] corners;
    private final Vector3f[] points,straight,light,even;
    /** Three corners a triangle; what it lies on; where its corners lie on the model triangle under its middle; the paint under them, or null. */
    private final int[][] triangles;
    private final Piece[][] pieces;
    /** The panes and caps, whose light the corners share. */
    private final int[][] faces;
    private final Corner[][] on;
    private final float[][] paint;
    private final int[][] beside;
    private final float[] ordinary;
    private float soft;
    /** The front in small triangles, as nine shares of the corners each; made when a press first bends it. */
    private float[][][] fine;
    private SoftSkin press;
    private Skin.Deform own;
    private final Vector3f p=new Vector3f(),q=new Vector3f(),n=new Vector3f();
    private final Vector3f[] tri=three(),lit=three(),cut=three(),cutLit=three(),upright=three(),cutUpright=three();
    /** The skin of every form is one flat colour, so a single place of its texture serves everywhere. */
    private final float[] uv=new float[6],bentUv=new float[6];

    /** For these parts (start and count pairs) of a rest mesh of eight floats a vertex. */
    public BellySkin(float[] mesh,int[] parts,Belly belly){
        this.mesh=mesh;wholeBelly=belly;var all=new ArrayList<Integer>();float top=0;
        for(int i=0;i<parts.length;i+=2)for(int first=parts[i];first<parts[i]+parts[i+1];first+=3){all.add(first);for(int k=0;k<3;k++)top=Math.max(top,mesh[(first+k)*8+1]);}
        firsts=all.stream().mapToInt(Integer::intValue).toArray();
        // The modelled rings, and on a body with a rounder head its own rings there.
        var heights=new ArrayList<Float>();int rings=belly.rest.length;
        for(var ring:belly.rest)heights.add(ring[0].y);
        float head=belly.rest[rings-1][0].y*2/3;
        for(int first:firsts)for(int k=0;k<3;k++){float y=mesh[(first+k)*8+1];if(y>head&&heights.stream().noneMatch(h->Math.abs(h-y)<.02f))heights.add(y);}
        heights.sort(null);
        int sides=belly.rest[0].length-2,round=sides*2,rows=heights.size();
        corners=new Corner[rows*round+2];
        for(int r=0;r<rows;r++){
            float y=heights.get(r);int low=0;while(low<rings-2&&y>=belly.rest[low+1][0].y)low++;
            var a=belly.rest[low];var b=belly.rest[low+1];float s=Math.clamp((y-a[0].y)/(b[0].y-a[0].y),0,1);
            for(int c=0;c<round;c++){
                int column=c<sides?c+1:round-c;float side=c<sides?1:-1;
                corners[r*round+c]=horizontal(side*(a[column].x+(b[column].x-a[column].x)*s),a[column].z+(b[column].z-a[column].z)*s,y,top);
            }
        }
        corners[rows*round]=vertical(-1);corners[rows*round+1]=vertical(1);
        var grown=new Vector3f[corners.length];
        for(int i=0;i<grown.length;i++)belly.swell(grown[i]=new Vector3f(corners[i].rest),1,0,Belly.Layer.SKIN);
        var whole=new ArrayList<int[]>();var list=new ArrayList<int[]>();var colours=new ArrayList<float[]>();
        for(int c=0;c<round;c++){int d=(c+1)%round;list.add(new int[]{rows*round,c,d});colours.add(null);list.add(new int[]{rows*round+1,(rows-1)*round+d,(rows-1)*round+c});colours.add(null);}
        whole.addAll(list);
        for(int r=0;r+1<rows;r++)for(int c=0;c<round;c++){
            int d=(c+1)%round;int[] pane={r*round+c,r*round+d,(r+1)*round+d,(r+1)*round+c};whole.add(new int[]{pane[0],pane[3],pane[2],pane[1]});
            var out=new Vector3f(grown[pane[2]]).sub(grown[pane[0]]).cross(new Vector3f(grown[pane[1]]).sub(grown[pane[3]]));
            if(out.dot(new Vector3f(corners[pane[0]].rest).add(corners[pane[2]].rest).mul(1,0,1))<0)out.negate();
            float one=out.dot(new Vector3f(grown[pane[0]]).add(grown[pane[2]])),other=out.dot(new Vector3f(grown[pane[1]]).add(grown[pane[3]]));
            int[][] halves=one+BENT*out.length()>=other?new int[][]{{0,2,1},{0,3,2}}:new int[][]{{1,3,2},{1,0,3}};
            // The paint belongs to the modelled rings of the front.
            float[][] at=new float[4][];for(int k=0;k<4;k++)at[k]=paint(belly,heights.get(r+(k>>1)),pane[k]%round,sides);
            for(int[] half:halves){
                list.add(new int[]{pane[half[0]],pane[half[1]],pane[half[2]]});
                colours.add(at[half[0]]==null||at[half[1]]==null||at[half[2]]==null?null
                        :new float[]{at[half[0]][0],at[half[0]][1],at[half[1]][0],at[half[1]][1],at[half[2]][0],at[half[2]][1]});
            }
        }
        triangles=list.toArray(int[][]::new);faces=whole.toArray(int[][]::new);paint=colours.toArray(float[][]::new);pieces=new Piece[triangles.length][];on=new Corner[triangles.length][];
        for(int t=0;t<triangles.length;t++){
            var k=triangles[t];Vector3f a=corners[k[0]].rest,b=corners[k[1]].rest,c=corners[k[2]].rest;
            var middle=new Vector3f(a).add(b).add(c).div(3);var normal=new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a)).normalize();
            int home=nearest(middle,normal);
            var lies=new ArrayList<Piece>();
            for(int first:firsts){var shape=cover(first,a,b,c,normal);if(shape.size()>2)lies.add(new Piece(first,shape));}
            pieces[t]=lies.toArray(Piece[]::new);
            on[t]=new Corner[]{shares(home,a),shares(home,b),shares(home,c)};
        }
        var near=new ArrayList<HashSet<Integer>>();for(int i=0;i<corners.length;i++)near.add(new HashSet<>());
        for(var k:faces)for(int i=0;i<k.length;i++){int next=k[(i+1)%k.length];near.get(k[i]).add(next);near.get(next).add(k[i]);}
        beside=near.stream().map(set->set.stream().mapToInt(Integer::intValue).toArray()).toArray(int[][]::new);
        for(int i=0;i<6;i++)for(int k=0;k<3;k++)uv[i]+=mesh[(firsts[0]+k)*8+3+i%2]/3;
        points=vectors();straight=vectors();light=vectors();even=vectors();
        ordinary=new float[triangles.length*24];
        for(int t=0,at=0;t<triangles.length;t++)for(int i=0;i<3;i++,at+=8){
            var rest=corners[triangles[t][i]].rest;ordinary[at]=rest.x;ordinary[at+1]=rest.y;ordinary[at+2]=rest.z;
            ordinary[at+3]=uv[0];ordinary[at+4]=uv[1];
        }
    }
    private Vector3f[] vectors(){var out=new Vector3f[corners.length];for(int i=0;i<out.length;i++)out[i]=new Vector3f();return out;}
    private static Vector3f[] three(){return new Vector3f[]{new Vector3f(),new Vector3f(),new Vector3f()};}
    /** What of the triangle a, b, c the model triangle covers, seen along the triangle's normal, as shares of a, b and c. */
    private List<float[]> cover(int first,Vector3f a,Vector3f b,Vector3f c,Vector3f normal){
        return cover(vertex(first),vertex(first+1),vertex(first+2),a,b,c,normal);
    }
    private static List<float[]> cover(Vector3f x,Vector3f y,Vector3f z,Vector3f a,Vector3f b,Vector3f c,Vector3f normal){
        var over=new Vector3f(y).sub(x).cross(new Vector3f(z).sub(x));
        if(over.dot(normal)<=1e-5f||Math.abs(new Vector3f(x).add(y).add(z).div(3).sub(a).dot(normal))>3)return List.of();
        List<float[]> shape=List.of(new float[]{1,0,0},new float[]{0,1,0},new float[]{0,0,1});
        Vector3f[] edge={x,y,z};
        for(int i=0;i<3&&shape.size()>2;i++){
            var from=edge[i];var inward=new Vector3f(normal).cross(new Vector3f(edge[(i+1)%3]).sub(from)).normalize();
            var kept=new ArrayList<float[]>();
            for(int k=0;k<shape.size();k++){
                float[] s=shape.get(k),t=shape.get((k+1)%shape.size());
                float in=side(s,a,b,c,from,inward),next=side(t,a,b,c,from,inward);
                if(in>=0)kept.add(s);
                if(in>0&&next<0||in<0&&next>0){float q=in/(in-next);kept.add(new float[]{s[0]+(t[0]-s[0])*q,s[1]+(t[1]-s[1])*q,s[2]+(t[2]-s[2])*q});}
            }
            shape=kept;
        }
        return shape;
    }
    private static float side(float[] s,Vector3f a,Vector3f b,Vector3f c,Vector3f from,Vector3f inward){
        float far=new Vector3f(a).mul(s[0]).fma(s[1],b).fma(s[2],c).sub(from).dot(inward);return Math.abs(far)<1e-4f?0:far;
    }
    private static float[] paint(Belly belly,float y,int c,int sides){
        int column=c<sides?c:2*sides-1-c;if(column>3)return null;
        for(int r=0;r<belly.rest.length;r++)if(Math.abs(belly.rest[r][0].y-y)<1e-4f){
            var at=Belly.paint(r,column);if(at==null)return null;
            return c<sides?at:new float[]{1-at[0],at[1]};
        }
        return null;
    }
    private Vector3f vertex(int i){return new Vector3f(mesh[i*8],mesh[i*8+1],mesh[i*8+2]);}
    /** The place of the skin that the body shows at this height in this direction from its axis. */
    private Corner horizontal(float x,float z,float y,float top){
        float at=Math.clamp(y,top*1e-4f,top*(1-1e-4f)),length=(float)Math.sqrt(x*x+z*z),best=-1;Vector3f to=new Vector3f(x/length,0,z/length),from=new Vector3f(0,at,0);int home=-1;
        for(int first:firsts){float far=hit(first,from,to);if(far>best){best=far;home=first;}}
        if(home<0)throw new IllegalArgumentException("The skin has no place at height "+y);
        return shares(home,new Vector3f(to.x*best,y,to.z*best));
    }
    private Corner vertical(float up){
        var to=new Vector3f(0,up,0);var from=new Vector3f(1e-3f,1,.3f);float best=-1;int home=-1;
        for(int first:firsts){float far=hit(first,from,to);if(far>best){best=far;home=first;}}
        return shares(home,from.fma(best,to));
    }
    private float hit(int first,Vector3f from,Vector3f to){
        Vector3f a=vertex(first),e=vertex(first+1).sub(a),f=vertex(first+2).sub(a),h=new Vector3f(to).cross(f);float det=e.dot(h);
        if(Math.abs(det)<1e-9f)return -1;
        var s=new Vector3f(from).sub(a);float u=s.dot(h)/det;var k=s.cross(e);float v=to.dot(k)/det;
        return u<-1e-4f||v<-1e-4f||u+v>1.0002f?-1:f.dot(k)/det;
    }
    /** A point near this model triangle by the shares of its corners. */
    private Corner shares(int first,Vector3f point){
        Vector3f a=vertex(first),e=vertex(first+1).sub(a),f=vertex(first+2).sub(a),n=new Vector3f(e).cross(f),d=new Vector3f(point).sub(a);
        float area=n.lengthSquared(),u=new Vector3f(d).cross(f).dot(n)/area,v=new Vector3f(e).cross(d).dot(n)/area;
        return new Corner(first,1-u-v,u,v,point);
    }
    private int nearest(Vector3f point,Vector3f normal){
        float best=Float.MAX_VALUE;int home=firsts[0];
        for(int first:firsts){
            Vector3f a=vertex(first),e=vertex(first+1).sub(a),f=vertex(first+2).sub(a),n=new Vector3f(e).cross(f);if(n.normalize().dot(normal)<.5f)continue;
            var c=shares(first,point);float out=Math.max(0,-Math.min(c.a,Math.min(c.b,c.c))),off=Math.abs(new Vector3f(point).sub(a).dot(n))+out*4;
            if(off<best){best=off;home=first;}
        }
        return home;
    }

    /** This frame's skin at this amount of belly: {@code posed} gives a model vertex on the ordinary body, {@code lit} its light there; {@code straight}
     *  moves a posed point to its place on the belly in the frame of the root bone, before the body bows. */
    public void pose(float belly,Skin.Deform posed,Move swell,Move straight,Skin.Deform lit){
        for(int i=0;i<corners.length;i++){
            place(corners[i],posed,points[i]);straight.swell(this.straight[i].set(points[i]),corners[i].rest,corners[i].first);
            swell.swell(points[i],corners[i].rest,corners[i].first);
        }
        for(var l:light)l.zero();
        for(var k:faces)for(int i=0;i<k.length;i++){
            var at=points[k[i]];p.set(points[k[(i+1)%k.length]]).sub(at);q.set(points[k[(i+k.length-1)%k.length]]).sub(at);
            float angle=p.angle(q);p.cross(q,n);if(n.lengthSquared()>1e-12f&&Float.isFinite(angle))light[k[i]].fma(angle,n.normalize());
        }
        for(var l:light)l.normalize();
        for(int i=0;i<light.length;i++){n.zero();for(int k:beside[i])n.add(light[k]);even[i].set(light[i]).fma(1f/beside[i].length,n).normalize();}
        for(int i=0;i<light.length;i++)light[i].set(even[i]);
        soft=Clips.smooth(belly/SOFT);own=lit;
    }
    /** What her soft skin does this frame, on her root bone as it was posed for; null: nothing. */
    public void press(SoftSkin press){this.press=press;if(press!=null&&fine==null)fine=fine();}
    private float[][][] fine(){
        var out=new float[triangles.length][][];
        var full=new Vector3f[corners.length];for(int i=0;i<full.length;i++)wholeBelly.swell(full[i]=new Vector3f(corners[i].rest),1,0,Belly.Layer.SKIN);
        for(int t=0;t<out.length;t++){
            var whole=new float[18];boolean soft=false;
            for(int i=0;i<3;i++){var at=full[triangles[t][i]];whole[i*6]=at.x;whole[i*6+1]=at.y;whole[i*6+2]=at.z;whole[i*6+3+i]=1;soft|=at.z<-2.5f*wholeBelly.ahead()&&at.y<9.5f*wholeBelly.tall();}
            var parts=new ArrayList<float[]>();if(soft)Fine.split(whole,.6f*wholeBelly.tall(),parts);else parts.add(whole);
            out[t]=parts.stream().map(part->new float[]{part[3],part[4],part[5],part[9],part[10],part[11],part[15],part[16],part[17]}).toArray(float[][]::new);
        }
        return out;
    }
    /** The picked triangle in small pieces, each corner moved as the press moves it. */
    private void bent(int t,float over,float[] uv,Sheet out){
        for(var part:fine[t]){
            for(int i=0;i<3;i++){
                float a=part[i*3],b=part[i*3+1],c=part[i*3+2];
                cut[i].set(tri[0]).mul(a).fma(b,tri[1]).fma(c,tri[2]);cutUpright[i].set(upright[0]).mul(a).fma(b,upright[1]).fma(c,upright[2]);cutLit[i].set(lit[0]).mul(a).fma(b,lit[1]).fma(c,lit[2]).normalize();
                bentUv[i*2]=a*uv[0]+b*uv[2]+c*uv[4];bentUv[i*2+1]=a*uv[1]+b*uv[3]+c*uv[5];
            }
            bend();if(over>0)for(int i=0;i<3;i++)cut[i].fma(over,cutLit[i]);
            out.draw(cut,cutLit,bentUv);
        }
    }
    private void bend(){for(int i=0;i<3;i++){press.posed(cut[i],cutLit[i]);press.straight(cutUpright[i]);}}
    private void place(Corner at,Skin.Deform from,Vector3f out){
        from.deform(at.first,p);from.deform(at.first+1,q);from.deform(at.first+2,n);
        out.set(p).mul(at.a).fma(at.b,q).fma(at.c,n);
    }
    /** The whole skin, without what lies on the model triangles (by first vertex) that something else draws. */
    public void draw(IntPredicate gone,Sheet out){
        for(int t=0;t<triangles.length;t++){
            pick(t);boolean whole=true;
            for(var piece:pieces[t])whole&=!gone.test(piece.first);
            if(whole&&press!=null){bent(t,0,uv,out);continue;}
            if(whole){out.draw(tri,lit,uv);continue;}
            for(var piece:pieces[t])if(!gone.test(piece.first))for(int i=1;i+1<piece.shape.size();i++){
                share(piece.shape.getFirst(),0);share(piece.shape.get(i),1);share(piece.shape.get(i+1),2);if(press!=null)bend();out.draw(cut,cutLit,uv);
            }
        }
    }
    /** The whole skin for the face to lie on, without what lies on the model triangles that something else draws. */
    public void lie(IntPredicate gone,BellySurface surface){
        draw(gone,(points,normals,at)->surface.add(points,points==tri?upright:cutUpright,normals));
    }
    /** The belly's own paint over the skin, in its own texture; none where something else draws the skin. */
    public void paint(IntPredicate gone,Sheet out){
        for(int t=0;t<triangles.length;t++)if(paint[t]!=null){
            boolean whole=true;for(var piece:pieces[t])whole&=!gone.test(piece.first);if(!whole)continue;
            pick(t);if(press!=null){bent(t,PAINT_OVER,paint[t],out);continue;}
            for(int i=0;i<3;i++)tri[i].fma(PAINT_OVER,lit[i]);
            out.draw(tri,lit,paint[t]);
        }
    }
    /** Lay a triangle given by its corners' shares of the model triangle at {@code first} on the skin it covers. */
    public Laid lay(int first,float[] a,float[] b,float[] c){
        Vector3f x=on(first,a),y=on(first,b),z=on(first,c),e=new Vector3f(y).sub(x),f=new Vector3f(z).sub(x);
        var on=new ArrayList<Integer>();var skin=new ArrayList<float[]>();var own=new ArrayList<float[]>();
        for(int t=0;t<triangles.length;t++){
            Vector3f p=corners[triangles[t][0]].rest,q=corners[triangles[t][1]].rest,r=corners[triangles[t][2]].rest;
            var normal=new Vector3f(q).sub(p).cross(new Vector3f(r).sub(p)).normalize();
            var shape=cover(x,y,z,p,q,r,normal);
            float area=new Vector3f(e).cross(f).dot(normal);
            for(int i=1;i+1<shape.size();i++){
                on.add(t);
                for(var s:List.of(shape.getFirst(),shape.get(i),shape.get(i+1))){
                    var d=new Vector3f(p).mul(s[0]).fma(s[1],q).fma(s[2],r).sub(x);
                    float v=new Vector3f(d).cross(f).dot(normal)/area,w=new Vector3f(e).cross(d).dot(normal)/area;
                    skin.add(s);own.add(new float[]{1-v-w,v,w});
                }
            }
        }
        return new Laid(on.stream().mapToInt(Integer::intValue).toArray(),flat(skin),flat(own));
    }
    /** The place on the unposed body with these shares of the model triangle at {@code first}. */
    public Vector3f on(int first,float... s){return vertex(first).mul(s[0]).fma(s[1],vertex(first+1)).fma(s[2],vertex(first+2));}
    private static float[] flat(List<float[]> shares){
        var out=new float[shares.size()*3];for(int i=0;i<shares.size();i++)System.arraycopy(shares.get(i),0,out,i*3,3);return out;
    }
    /** The place of the skin over this place of the unposed body, as one piece whose corners all lie there. */
    public Laid lay(Vector3f rest){
        float best=Float.MAX_VALUE;int home=0;var shares=new float[]{1,0,0};
        for(int t=0;t<triangles.length;t++){
            Vector3f p=corners[triangles[t][0]].rest,e=new Vector3f(corners[triangles[t][1]].rest).sub(p),f=new Vector3f(corners[triangles[t][2]].rest).sub(p),
                    normal=new Vector3f(e).cross(f),d=new Vector3f(rest).sub(p);
            float area=normal.lengthSquared(),b=new Vector3f(d).cross(f).dot(normal)/area,c=new Vector3f(e).cross(d).dot(normal)/area;
            float over=Math.max(0,-Math.min(1-b-c,Math.min(b,c))),far=Math.abs(d.dot(normal))/(float)Math.sqrt(area)+4*over;
            if(far<best){best=far;home=t;shares=new float[]{1-b-c,b,c};}
        }
        return new Laid(new int[]{home},flat(List.of(shares,shares,shares)),new float[9]);
    }
    /** The corners of one piece of it this frame, and the light there. */
    public void piece(Laid laid,int piece,Vector3f[] out,Vector3f[] normals){piece(laid,piece,out,normals,cutUpright);}
    /** The same with its corners before the body bows, in the frame of the root bone. */
    public void piece(Laid laid,int piece,Vector3f[] out,Vector3f[] normals,Vector3f[] before){
        pick(laid.on[piece]);
        for(int i=0;i<3;i++){
            int at=(piece*3+i)*3;float a=laid.skin[at],b=laid.skin[at+1],c=laid.skin[at+2];
            out[i].set(tri[0]).mul(a).fma(b,tri[1]).fma(c,tri[2]);before[i].set(upright[0]).mul(a).fma(b,upright[1]).fma(c,upright[2]);normals[i].set(lit[0]).mul(a).fma(b,lit[1]).fma(c,lit[2]).normalize();
        }
    }
    /** Where a vertex of {@link #ordinary} is this frame. */
    public void vertex(int index,Vector3f out){out.set(points[triangles[index/3][index%3]]);if(press!=null)press.posed(out);}
    /** Number of posed corners on the drawn belly surface. */
    public int cornerCount(){return points.length;}
    /** One posed corner of the drawn belly surface in model units. */
    public void corner(int index,Vector3f out){out.set(points[index]);if(press!=null)press.posed(out);}
    private void pick(int t){
        for(int i=0;i<3;i++){
            int k=triangles[t][i];tri[i].set(points[k]);upright[i].set(straight[k]);
            if(soft>=1)lit[i].set(light[k]);else{place(on[t][i],own,lit[i]);lit[i].lerp(light[k],soft).normalize();}
        }
    }
    private void share(float[] s,int i){
        cut[i].set(tri[0]).mul(s[0]).fma(s[1],tri[1]).fma(s[2],tri[2]);cutUpright[i].set(upright[0]).mul(s[0]).fma(s[1],upright[1]).fma(s[2],upright[2]);cutLit[i].set(lit[0]).mul(s[0]).fma(s[1],lit[1]).fma(s[2],lit[2]).normalize();
    }
    /** The unposed ordinary body in these triangles, vertices of eight floats. */
    public float[] ordinary(){return ordinary;}
}
