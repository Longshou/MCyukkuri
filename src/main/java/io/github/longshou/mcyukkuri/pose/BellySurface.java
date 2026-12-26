package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The front of a swollen body as it is drawn: face cards are cut along the edges of its triangles and each piece lies flat on its own.
 * All of it happens in the frame of the root bone, where the front looks along -z however the body is turned, and on the skin as it is
 * before the body bows down over its belly: a face stays on its own skin and does not fall on the belly that then lies before it.
 */
public final class BellySurface {
    /** How far the face lies over the skin. */
    private static final float COVER=.035f;
    /** A triangle cut by three edges has at most six corners. */
    private static final int CORNERS=6,FLOATS=5;
    private final ArrayList<Triangle> triangles=new ArrayList<>();
    private final Matrix4f root=new Matrix4f(),back=new Matrix4f();
    private final Vector3f p=new Vector3f(),q=new Vector3f(),r=new Vector3f();
    private final Vector3f[] straight={new Vector3f(),new Vector3f(),new Vector3f()},placed={new Vector3f(),new Vector3f(),new Vector3f()};
    private final Vector3f[] pane={new Vector3f(),new Vector3f(),new Vector3f()},light={new Vector3f(),new Vector3f(),new Vector3f()};
    private final float[] shares=new float[9];
    private float[] piece=new float[CORNERS*FLOATS],other=new float[CORNERS*FLOATS];
    private int count;

    /** Start over for this pose of the root bone, reusing what is there. */
    public BellySurface begin(Matrix4f pose){root.set(pose);root.invert(back);count=0;return this;}

    /** A posed triangle of the skin with the normals it is lit by, on a body that does not bow. */
    public void add(Vector3f[] posed,Vector3f[] normals){for(int i=0;i<3;i++)back.transformPosition(posed[i],straight[i]);add(posed,straight,normals);}
    /** The same of one that may, with its corners before that in the frame of the root bone. */
    public void add(Vector3f[] posed,Vector3f[] straight,Vector3f[] normals){
        Vector3f a=straight[0],b=straight[1],c=straight[2];
        float det=(b.x-a.x)*(c.y-a.y)-(b.y-a.y)*(c.x-a.x);
        if(det>=-.00001f)return;
        if(count==triangles.size())triangles.add(new Triangle());
        for(int i=0;i<3;i++)back.transformPosition(posed[i],placed[i]);
        triangles.get(count++).set(straight,placed,det,normals);
    }

    /** A piece of the face: three corners on the skin, the skin's normals there, and for each its shares of the three corners of the card's triangle. */
    @FunctionalInterface public interface Pane { void draw(Vector3f[] points,Vector3f[] normals,float[] shares); }

    /** Bring a posed point that sits on the face out to where the face is drawn. */
    public Vector3f fit(Vector3f point){
        back.transformPosition(point,p);
        for(int i=0;i<count;i++){
            var on=triangles.get(i);float a=on.share(0,p.x,p.y),b=on.share(1,p.x,p.y),c=1-a-b;
            if(a>=0&&b>=0&&c>=0)return root.transformPosition(on.at(a,b,c,point).sub(0,0,COVER));
        }
        return point;
    }

    /** The light of the skin behind or before a posed point, or null beside it. */
    public Vector3f light(Vector3f point){
        back.transformPosition(point,p);
        for(int i=0;i<count;i++){
            var on=triangles.get(i);float a=on.share(0,p.x,p.y),b=on.share(1,p.x,p.y),c=1-a-b;
            if(a>=0&&b>=0&&c>=0)return new Vector3f(on.normals[0]).mul(a).fma(b,on.normals[1]).fma(c,on.normals[2]).normalize();
        }
        return null;
    }

    /** How far ahead (z in the frame of the root bone) the skin is drawn at this place of its front, or {@code otherwise} beside it. */
    float front(float x,float y,float otherwise){
        float best=Float.MAX_VALUE;
        for(int i=0;i<count;i++){
            Vector3f a=triangles.get(i).posed[0],b=triangles.get(i).posed[1],c=triangles.get(i).posed[2];
            float det=(b.x-a.x)*(c.y-a.y)-(b.y-a.y)*(c.x-a.x),u=((x-a.x)*(c.y-a.y)-(y-a.y)*(c.x-a.x))/det,v=((b.x-a.x)*(y-a.y)-(b.y-a.y)*(x-a.x))/det;
            if(u>=-1e-4f&&v>=-1e-4f&&u+v<=1.0001f)best=Math.min(best,a.z+(b.z-a.z)*u+(c.z-a.z)*v);
        }
        return best==Float.MAX_VALUE?otherwise:best;
    }

    /** Lay a posed triangle of a face card on the skin before it, {@code layer} further over it, and draw it piece by piece. */
    public void lay(Vector3f[] card,float layer,Pane draw){
        back.transformPosition(card[0],p);back.transformPosition(card[1],q);back.transformPosition(card[2],r);
        float ax=p.x,ay=p.y,bx=q.x,by=q.y,cx=r.x,cy=r.y;
        float left=Math.min(ax,Math.min(bx,cx)),right=Math.max(ax,Math.max(bx,cx)),low=Math.min(ay,Math.min(by,cy)),high=Math.max(ay,Math.max(by,cy));
        for(int i=0;i<count;i++){
            var on=triangles.get(i);
            if(on.left>=right||on.right<=left||on.low>=high||on.high<=low)continue;
            corner(0,ax,ay,1,0,0);corner(1,bx,by,0,1,0);corner(2,cx,cy,0,0,1);
            int size=3;for(int edge=0;edge<3&&size>2;edge++)size=clip(on,edge,size);
            for(int k=1;k+1<size;k++){place(on,0,0,layer);place(on,1,k,layer);place(on,2,k+1,layer);draw.draw(pane,light,shares);}
        }
    }
    private void corner(int at,float x,float y,float a,float b,float c){int i=at*FLOATS;piece[i]=x;piece[i+1]=y;piece[i+2]=a;piece[i+3]=b;piece[i+4]=c;}

    /** Keep of the piece what lies inside this edge of the skin triangle. */
    private int clip(Triangle on,int edge,int size){
        int kept=0,last=(size-1)*FLOATS;float before=on.share(edge,piece[last],piece[last+1]);
        for(int k=0;k<size;k++){
            int at=k*FLOATS;float here=on.share(edge,piece[at],piece[at+1]);
            if(before>0&&here<0||before<0&&here>0){
                float s=before/(before-here);int to=kept++*FLOATS;
                for(int f=0;f<FLOATS;f++)other[to+f]=piece[last+f]+(piece[at+f]-piece[last+f])*s;
            }
            if(here>=0)System.arraycopy(piece,at,other,kept++*FLOATS,FLOATS);
            last=at;before=here;
        }
        var swap=piece;piece=other;other=swap;return kept;
    }
    private void place(Triangle on,int corner,int k,float layer){
        int at=k*FLOATS;float x=piece[at],y=piece[at+1],a=on.share(0,x,y),b=on.share(1,x,y),c=1-a-b;
        root.transformPosition(on.at(a,b,c,pane[corner]).sub(0,0,COVER+layer));
        light[corner].set(on.normals[0]).mul(a).fma(b,on.normals[1]).fma(c,on.normals[2]).normalize();
        System.arraycopy(piece,at+2,shares,corner*3,3);
    }

    private static final class Triangle {
        private float x,y,bx,by,cx,cy,det,left,right,low,high;
        private final Vector3f[] posed={new Vector3f(),new Vector3f(),new Vector3f()},normals={new Vector3f(),new Vector3f(),new Vector3f()};
        void set(Vector3f[] straight,Vector3f[] drawn,float det,Vector3f[] light){
            Vector3f a=straight[0],b=straight[1],c=straight[2];
            x=a.x;y=a.y;bx=b.x-x;by=b.y-y;cx=c.x-x;cy=c.y-y;this.det=det;
            left=Math.min(x,Math.min(b.x,c.x));right=Math.max(x,Math.max(b.x,c.x));low=Math.min(y,Math.min(b.y,c.y));high=Math.max(y,Math.max(b.y,c.y));
            for(int i=0;i<3;i++){posed[i].set(drawn[i]);normals[i].set(light[i]);}
        }
        /** Where this place of it is drawn. */
        Vector3f at(float a,float b,float c,Vector3f out){return out.set(posed[0]).mul(a).fma(b,posed[1]).fma(c,posed[2]);}
        /** How much of corner 0, 1 or 2 is in the point seen here from the front. */
        float share(int corner,float px,float py){
            float dx=px-x,dy=py-y,b=(dx*cy-dy*cx)/det,c=(bx*dy-by*dx)/det;
            return corner==0?1-b-c:corner==1?b:c;
        }
    }
}
