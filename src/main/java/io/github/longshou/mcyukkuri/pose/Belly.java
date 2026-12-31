package io.github.longshou.mcyukkuri.pose;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.longshou.mcyukkuri.motor.geom.BodyShape;
import io.github.longshou.mcyukkuri.motor.geom.GeometryJson;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The pregnant body as it was modelled (yukkuri_presentation/pregnancy.json, written from the models by
 * standards/yukkuri-library/pregnancy.py, its offline twin): a big head carried a little higher and looking up a little, whose face
 * runs into one egg-shaped belly. The head with everything on it moves as one piece; the skin below goes over into the belly, every
 * point straight from its ordinary to its full-term place. Whoever asks where a point of a pregnant body has gone asks here. A form
 * is only another shape ({@link BodyShape}): the way of a point is stretched to that body as the body is. Model units in the frame of
 * the root bone, the feet at zero, the face toward -z; {@code belly} 0..1 is the full-term amount, {@code contraction} 0..1 bearing down.
 */
public final class Belly {
    /** What a point belongs to: the body surface itself, a face card, what is worn over the skin (hair, locks, headgear), or the mark on the rear, a plate over the skin. */
    public enum Layer {SKIN,FACE,WORN,MARK}
    private static final JsonObject TABLE=GeometryJson.read("yukkuri_presentation/pregnancy.json").data();
    private static final BodyShape STANDARD=BodyShape.of("reimu");
    private static final Map<String,Belly> ALL=new ConcurrentHashMap<>();
    /** How many rings the skin was modelled with. */
    static final int RINGS=TABLE.getAsJsonArray("rings").size();
    /** From this ring up the skin is the head. */
    private static final int HEAD=7;
    /** Bearing down presses the head this share of its lift into the belly and rounds the belly out by {@link #ROUND}. */
    private static final float PRESS=.12f,ROUND=.035f;
    /** The mark on the rear stands off the belly by this and widens with it. */
    private static final float MARK_OFF=.03f,MARK_GROW=.1f;
    /** The models whose locks just hang. */
    static final Set<String> HANGING=new HashSet<>();
    /** The poses of the locks on the belly by their amount of it, a turn a joint. */
    private static final Map<String,TreeMap<Float,Vector3f[]>> HOLDS=new TreeMap<>();
    static{
        for(var model:TABLE.getAsJsonArray("hanging"))HANGING.add(model.getAsString());
        for(var lock:TABLE.getAsJsonObject("holds").entrySet()){
            var poses=new TreeMap<Float,Vector3f[]>();HOLDS.put(lock.getKey(),poses);
            for(var pose:lock.getValue().getAsJsonObject().entrySet()){
                var joints=pose.getValue().getAsJsonArray();var turns=new Vector3f[joints.size()];
                for(int i=0;i<turns.length;i++)turns[i]=new Vector3f(Rig.floats(joints.get(i).getAsJsonArray()));
                poses.put(Float.parseFloat(pose.getKey()),turns);
            }
        }
    }

    /** The rings from the floor up, each one side from the middle of the front round to the middle of the back: at rest and at full term. */
    final Vector3f[][] rest,full;
    private final Vector3f[][] move;
    private final Vector3f[] inner;
    private final float[] share;
    private final Matrix4f head=new Matrix4f();
    private final float lift,reach,height,grownHeight,farFront,grownFront;
    private final float wide,tall,front,back;
    private final Vector3f outlet,navel;
    /** Of the birth opening, how far its upper edge lies over its middle: it stays there under the mouth and the opening widens downwards. */
    private static final float EDGE=.3f;

    /** The pregnant body of this model. */
    public static Belly of(String model){return ALL.computeIfAbsent(model,key->new Belly(BodyShape.of(key)));}

    private Belly(BodyShape body){
        wide=(float)(body.halfWidth()/STANDARD.halfWidth());tall=(float)(body.height()/STANDARD.height());
        front=(float)(body.front()/STANDARD.front());back=(float)(body.back()/STANDARD.back());height=(float)body.height();
        var h=TABLE.getAsJsonObject("head");var pivot=h.getAsJsonArray("pivot");
        float px=pivot.get(0).getAsFloat()*tall,pz=pivot.get(1).getAsFloat()*back;
        lift=h.get("lift").getAsFloat()*tall;
        head.translation(0,lift,0).scale(h.get("grow").getAsFloat()).translate(0,px,pz)
                .rotateX(h.get("tilt").getAsFloat()*Compose.DEGREES).translate(0,-px,-pz);
        var rings=TABLE.getAsJsonArray("rings");int n=rings.size();
        rest=new Vector3f[n][];full=new Vector3f[n][];move=new Vector3f[n][];inner=new Vector3f[n];share=new float[n];
        float far=0,neck=0;
        for(int r=n-1;r>=0;r--){
            var ring=rings.get(r).getAsJsonObject();rest[r]=row(ring.getAsJsonArray("rest"));full[r]=row(ring.getAsJsonArray("full"));
            int m=rest[r].length;move[r]=new Vector3f[m];inner[r]=new Vector3f();float high=0;
            for(int c=0;c<m;c++){
                if(r>=HEAD)head.transformPosition(rest[r][c],full[r][c]);
                move[r][c]=new Vector3f(full[r][c]).sub(rest[r][c]);high+=full[r][c].y/m;
                if(c>0&&c<m-1)inner[r].add(0,move[r][c].y/(m-2),move[r][c].z/(m-2));
                far=Math.max(far,Math.max(full[r][c].x,-full[r][c].z));
            }
            if(r==HEAD)neck=high;
            share[r]=r>=HEAD?1:Math.min(1,high/neck);
        }
        navel=at(Rig.floats(TABLE.getAsJsonArray("navel")));var own=body.outlet();outlet=new Vector3f((float)own.x(),(float)own.y(),(float)own.z());
        float before=0,after=0;for(int r=0;r<n;r++){before=Math.max(before,-rest[r][0].z);after=Math.max(after,-full[r][0].z);}
        farFront=before;grownFront=after;reach=far-(float)body.halfWidth();grownHeight=head.transformPosition(new Vector3f(0,height,0)).y;
    }
    private Vector3f[] row(JsonArray side){
        var out=new Vector3f[side.size()+2];
        for(int c=0;c<side.size();c++)out[c+1]=at(Rig.floats(side.get(c).getAsJsonArray()));
        out[0]=new Vector3f(0,out[1].y,out[1].z);var last=out[side.size()];out[out.length-1]=new Vector3f(0,last.y,last.z);return out;
    }
    private Vector3f at(float[] p){return new Vector3f(p[0]*wide,p[1]*tall,p[2]*(p[2]<0?front:back));}

    /** The mark on the rear of the body, by its part name. */
    public static boolean rearMark(String part){return part.endsWith("_rump_mark")||part.endsWith("_rear_mark");}
    /** Where the belly carries what the head wears: rest place to drawn place. */
    public Matrix4f crown(float belly,float contraction,Matrix4f out){
        out.identity().lerp(head,Math.clamp(belly,0,1));out.m31(out.m31()-press(belly,contraction));return out;
    }
    private float press(float belly,float contraction){return PRESS*lift*Math.clamp(belly,0,1)*contraction;}
    /** What a one-block opening lets through (blocks). The swelling is soft: it presses through rather than widen or heighten the
     *  collision box past this, so a belly that grows inside a den never seals her in. A body already larger keeps its size. */
    public static final float OPENING_WIDTH=.9f,OPENING_HEIGHT=.95f;
    /** The collision box along one axis: the swelling adds to her own size only as far as {@code opening}. */
    public static float pressed(float own,float swollen,float opening){return Math.min(swollen,Math.max(own,opening));}
    /** How far this belly reaches past half the ordinary width at its farthest. */
    public float reach(float belly){return reach*Math.clamp(belly,0,1);}
    /** This body's width, height and reach forward against the standard one's. */
    float wide(){return wide;}
    float tall(){return tall;}
    float ahead(){return front;}
    /** How far forward the skin stands in the middle of her front at this height (z in the frame of the root bone). */
    float profile(float y,float belly,float contraction){
        var under=new Vector3f(rest[0][0]);swell(under,belly,contraction,Layer.SKIN);
        for(int r=1;r<rest.length;r++){
            var over=new Vector3f(rest[r][0]);swell(over,belly,contraction,Layer.SKIN);
            if(y<=over.y||r==rest.length-1)return under.z+(over.z-under.z)*Math.clamp((y-under.y)/(over.y-under.y),0,1);
            under=over;
        }
        throw new IllegalStateException();
    }
    /** Number of floats written by {@link #surfaceInto}. */
    int surfaceSize(){return HEAD*rest[0].length*6;}
    /** Writes the corners of the grown belly's skin, both sides, in the frame of the root bone (x, y, z each) into {@code out}. */
    void surfaceInto(float belly,float contraction,float[] out,Vector3f p,Vector3f way){
        int at=0;
        for(int r=0;r<HEAD;r++)for(var corner:rest[r]){
            swell(p.set(corner),belly,contraction,Layer.SKIN,way);
            for(int side=1;side>=-1;side-=2){out[at++]=side*p.x;out[at++]=p.y;out[at++]=p.z;}
        }
    }
    /** How high the crown of the head stands. */
    public float height(float belly){return height+(grownHeight-height)*Math.clamp(belly,0,1);}
    /** How far ahead its front lies, and the front edge of its foot. */
    float front(float belly){return farFront+(grownFront-farFront)*Math.clamp(belly,0,1);}
    float foot(float belly){return -rest[0][0].z-move[0][0].z*Math.clamp(belly,0,1);}
    /** How much the head has grown. */
    public static float grown(float belly){return 1+(TABLE.getAsJsonObject("head").get("grow").getAsFloat()-1)*Math.clamp(belly,0,1);}
    /** Where the birth opening is on this belly: the navel. */
    public Vector3f opening(float belly,float contraction){var p=new Vector3f(navel);swell(p,belly,contraction,Layer.SKIN);return p;}
    /** The height of its upper edge, under which everything that is born comes out. */
    public float edge(float belly,float contraction){return opening(belly,contraction).y+EDGE*tall;}
    /** Where the low front outlet of the ordinary body has gone on this belly. */
    public Vector3f outlet(float belly,float contraction){var p=new Vector3f(outlet);swell(p,belly,contraction,Layer.SKIN);return p;}

    /** Move a point of the unposed body to its place on this belly. */
    public void swell(Vector3f point,float belly,float contraction,Layer layer){swell(point,point,belly,contraction,layer,new Vector3f());}
    /** Scratch-reusing variant of {@link #swell(Vector3f, float, float, Layer)}. */
    void swell(Vector3f point,float belly,float contraction,Layer layer,Vector3f way){swell(point,point,belly,contraction,layer,way);}
    /** The same for a point the pose has moved within the root frame; {@code rest} is where the unposed body has it (may be the point itself). */
    public void swell(Vector3f point,Vector3f rest,float belly,float contraction,Layer layer){swell(point,rest,belly,contraction,layer,new Vector3f());}
    private void swell(Vector3f point,Vector3f rest,float belly,float contraction,Layer layer,Vector3f way){
        if(belly<=0)return;
        float t=Math.min(belly,1);
        if(layer==Layer.WORN||layer==Layer.FACE){worn(point,t,contraction);return;}
        float x=point.x,y=point.y,z=point.z,dx=x-rest.x,dy=y-rest.y,dz=z-rest.z;
        if(layer==Layer.MARK)way.set(0,rest.y,rest.z);else way.set(rest);
        float with=way(way);
        if(layer==Layer.MARK){point.set(x*(1+MARK_GROW*t),y+t*way.y-press(t,contraction)*with,z+t*(way.z+MARK_OFF));return;}
        // What the pose adds goes along with the head as much as the skin there does.
        float a=t*with;
        x+=t*way.x+a*(head.m00()-1)*dx;y+=t*way.y+a*((head.m11()-1)*dy+head.m21()*dz)-press(t,contraction)*with;
        z+=t*way.z+a*(head.m12()*dy+(head.m22()-1)*dz);
        float round=1+ROUND*contraction*t*(1-with);
        point.set(x*round,y,z*round);
    }
    private void worn(Vector3f p,float t,float contraction){
        float x=p.x,y=p.y,z=p.z;
        p.set(x+t*(head.m00()-1)*x,y+t*((head.m11()-1)*y+head.m21()*z+head.m31())-press(t,contraction),z+t*(head.m12()*y+(head.m22()-1)*z+head.m32()));
    }
    /** Replace a rest point by its way to full term; returns how much it goes with the head. */
    private float way(Vector3f p){
        if(p.y>=rest[HEAD][0].y){float x=p.x,y=p.y,z=p.z;head.transformPosition(p).sub(x,y,z);return 1;}
        int r=0;while(r<HEAD-1&&p.y>=rest[r+1][0].y)r++;
        float low=rest[r][0].y,s=Math.clamp((p.y-low)/(rest[r+1][0].y-low),0,1),x=Math.abs(p.x),z=p.z;
        var a=rest[r];var b=rest[r+1];
        float ax=a[0].x+(b[0].x-a[0].x)*s,az=a[0].z+(b[0].z-a[0].z)*s;
        for(int c=1;;c++){
            float bx=a[c].x+(b[c].x-a[c].x)*s,bz=a[c].z+(b[c].z-a[c].z)*s;
            if(x*bz-z*bx<0&&c<a.length-1){ax=bx;az=bz;continue;}
            // The ray from the axis through the point leaves the skin between these two columns, at far times the point.
            float ex=bx-ax,ez=bz-az,cross=x*ez-z*ex,far=Math.abs(cross)>1e-9f?(ax*ez-az*ex)/cross:Float.POSITIVE_INFINITY;
            float q=!Float.isFinite(far)?0:Math.clamp(Math.abs(ex)>Math.abs(ez)?(x*far-ax)/ex:(z*far-az)/ez,0,1),depth=far>0?Math.min(1,1/far):1;
            Vector3f a0=move[r][c-1],a1=move[r][c],b0=move[r+1][c-1],b1=move[r+1][c],i0=inner[r],i1=inner[r+1];
            float side=p.x<0?-1:1,mx=mix(a0.x,a1.x,b0.x,b1.x,q,s),my=mix(a0.y,a1.y,b0.y,b1.y,q,s),mz=mix(a0.z,a1.z,b0.z,b1.z,q,s);
            float iy=i0.y+(i1.y-i0.y)*s,iz=i0.z+(i1.z-i0.z)*s;
            p.set(side*mx*depth,iy+(my-iy)*depth,iz+(mz-iz)*depth);
            return share[r]+(share[r+1]-share[r])*s;
        }
    }
    private static float mix(float a0,float a1,float b0,float b1,float q,float s){float a=a0+(a1-a0)*q,b=b0+(b1-b0)*q;return a+(b-a)*s;}

    /**
     * {@link #swell} for a posed point: the belly belongs to the body, so it turns, hops and squashes with the root bone. Soft as it
     * is, it lies flat on the floor where a leaning body, or one in this {@code bow} (or null), presses it down.
     */
    public void swell(Vector3f posed,Vector3f rest,Matrix4f root,Matrix4f rootInverse,float belly,float contraction,Layer layer,TrunkBow bow){
        if(belly<=0)return;
        float floor=Math.min(posed.y,0);
        rootInverse.transformPosition(posed);swell(posed,rest==null?new Vector3f(posed):rest,belly,contraction,layer);
        if(bow!=null&&(layer==Layer.SKIN||layer==Layer.MARK)&&bow.stay(posed))floor=0;
        root.transformPosition(posed);
        posed.y=Math.max(posed.y,floor);
    }
    /** A corner of the skin in the frame of the head that carries it: what hangs from the head meets it there. */
    void besideHead(int ring,int column,float belly,Matrix4f crownInverse,Vector3f out){
        crownInverse.transformPosition(out.set(rest[ring][column]).fma(Math.clamp(belly,0,1),move[ring][column]));
    }
    /** The locks that were posed on the belly, by the name of their bones. */
    Set<String> holds(){return HOLDS.keySet();}
    /** How far a joint of such a lock turns to lie on this belly (degrees, counted from the head down, on the side of +x): straight from pose to pose. */
    Vector3f hold(String name,int joint,float belly){
        float t=Math.clamp(belly,0,1),from=0;var before=new Vector3f();
        for(var pose:HOLDS.get(name).entrySet()){
            var turn=new Vector3f(pose.getValue()[joint]);
            if(t<=pose.getKey())return before.lerp(turn,(t-from)/(pose.getKey()-from));
            from=pose.getKey();before=turn;
        }
        return before;
    }
    /** The belly's own paint, one texture for every skin (textures/entity/belly.png): the place in it of a front corner (columns from the middle to +x), a row a ring from the floor; null above it. */
    static float[] paint(int ring,int column){
        var rows=TABLE.getAsJsonArray("paint");return ring>=rows.size()?null:Rig.floats(rows.get(ring).getAsJsonArray().get(column).getAsJsonArray());
    }
}
