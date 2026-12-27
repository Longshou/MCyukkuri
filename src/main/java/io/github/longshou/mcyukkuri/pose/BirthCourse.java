package io.github.longshou.mcyukkuri.pose;

import java.util.LinkedHashMap;
import java.util.Map;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * One child's way out of a soft body, worked out over the whole of its birth: how far the skin round the opening is pushed out, how high
 * the opening is, and where the middle of the child is. It is carried on by the skin and never goes back: where the skin lets go, it
 * stays and is that much further out. The server reads from it where the child is when it is born, the client draws it all the way.
 */
public final class BirthCourse {
    private record Key(String model,String clip,float size,float height,int born,int count){}
    private static final Map<Key,BirthCourse> KEPT=new LinkedHashMap<>(16,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<Key,BirthCourse> eldest){return size()>48;}
    };
    private static final int STEPS=4;
    final BirthWay.Soft soft;
    /** Of the child: its size in her units, and against the size its way was drawn for. */
    final float size,height,share;
    private final Belly body;
    private final String model,clip;
    private final int born,count;
    private final float rest;
    private final float[] ahead=new float[BirthWay.BORN*STEPS+2],low=new float[BirthWay.BORN*STEPS+2];
    private final float held;

    /** {@code size}: of the child in her units; {@code height}: of its unscaled body; {@code born} of {@code count} are out before it. */
    public static BirthCourse of(BirthWay way,String model,String clip,float size,float height,int born,int count){
        var key=new Key(model,clip,size,height,born,count);
        synchronized(KEPT){
            var kept=KEPT.get(key);
            if(kept==null)KEPT.put(key,kept=new BirthCourse(way.soft,model,clip,size,height,born,count));
            return kept;
        }
    }
    private BirthCourse(BirthWay.Soft soft,String model,String clip,float size,float height,int born,int count){
        this.soft=soft;this.model=model;this.clip=clip;this.size=size;this.height=height;this.born=born;this.count=count;share=size/soft.size;body=Belly.of(model);
        rest=skin(0).z;held=give(91.2f);
        float most=-99,least=99,out=soft.out*share;
        for(int i=0;i<ahead.length;i++){
            float f=i/(float)STEPS;
            if(f>=28&&f<=soft.slipFrom){
                float skin=own(f)+give(f)*on(f);out=Math.max(out,most-skin);most=skin+out;least=Math.min(least,skin(f).y);
            }
            ahead[i]=most;low[i]=least;
        }
    }
    private float key(String name,float frame){return BirthWay.at(soft.skin.get(name),frame);}
    float child(String name,float frame){return BirthWay.at(soft.child.get(name),frame);}
    private Matrix4f root(float frame){return BirthWay.root(model,clip,frame);}
    /** Where the skin at the opening is at this frame if nothing pushes from inside, in the world. */
    private Vector3f skin(float frame){
        float y=child("y",frame)*body.tall();var p=new Vector3f(0,y,body.profile(y,BirthClock.belly(born,count,frame),BirthClock.contraction(frame)));
        new SoftSkin(body,new SoftSkin.Press(key("draw",frame),key("low",frame),0,child("y",frame))).straight(p);
        return root(frame).transformPosition(p);
    }
    private float own(float frame){return rest-skin(frame).z;}
    private float on(float frame){return root(frame).m22()*body.ahead();}
    /** How far the skin round the opening gives (standard lengths). */
    private float give(float f){
        if(f>91.2f)return held*(1-Clips.smooth((f-91.2f)/1.5f))-soft.swing*soft.wobble(f);
        return Clips.smooth((f-12)/8)*Math.max(-.3f,(key("front",f)*body.ahead()-soft.swing*soft.wobble(f)-own(f))/on(f));
    }
    private static float sampled(float[] row,float f){int i=Math.clamp((int)(f*STEPS),0,row.length-2);return row[i]+(row[i+1]-row[i])*(f*STEPS-i);}
    /** How far forward the middle of the child is (z in the world, forward is less). */
    float middle(float f){
        float slip=Math.max(0,(f-soft.slipFrom)/(BirthWay.BORN-soft.slipFrom));
        return rest-sampled(ahead,f)-soft.slipFar*share*(float)Math.pow(slip,soft.slipPower);
    }
    /** The height of the opening (standard lengths). */
    private float opening(float f){
        float y=child("y",f);if(f<=28)return y;
        float g=Math.min(f,BirthWay.BORN-.25f),at=child("y",g)+(sampled(low,g)-skin(g).y)/(root(g).m11()*body.tall());
        return f<BirthWay.BORN?at:at+(y-at)*Clips.smooth((f-BirthWay.BORN)/6);
    }
    /** What her skin does at this frame while this child comes and just after it. */
    public SoftSkin.Press press(float frame){return new SoftSkin.Press(key("draw",frame),key("low",frame),give(frame),opening(frame));}
    /** What it does at this frame with no child on its way. */
    public static SoftSkin.Press press(BirthWay way,float frame){
        var s=way.soft;return new SoftSkin.Press(BirthWay.at(s.skin.get("draw"),frame),BirthWay.at(s.skin.get("low"),frame),BirthWay.at(s.skin.get("give"),frame),BirthWay.at(s.child.get("y"),frame));
    }

    /**
     * Where the child is the moment it is born, in her units before her turn: how far ahead its middle is, and how high its lowest point.
     * {@code depth}: from the middle of its unscaled body to its front.
     */
    public Vector3f release(float depth){
        final float f=BirthWay.BORN;var root=root(f);float y=opening(f);
        var press=press(f);var skin=new Vector3f(0,y*body.tall(),body.profile(y*body.tall(),BirthClock.belly(born,count,f),BirthClock.contraction(f)));new SoftSkin(body,press).straight(skin);
        float z=middle(f),out=skin.z-(z-root.m12()*skin.y-root.m32())/root.m22();
        var centre=root.transformPosition(new Vector3f(0,skin.y,skin.z-out));
        float foot=0;for(float side:new float[]{-1,0,1})foot=Math.min(foot,hang(out+side*depth*size*child("long",f),f)[0]-.635f*height*size*child("high",f)*(float)Math.cos(turn(out+side*depth*size*child("long",f),f)));
        return new Vector3f(0,centre.y+foot,centre.z);
    }
    /** How far its way has turned down so far ahead of her skin (radians). */
    private float turn(float ahead,float frame){return (float)Math.toRadians(child("bend",frame))*Math.clamp(ahead/(soft.bent*share),0,1);}
    /** How far a point of its axis this far ahead of her skin has sunk (negative), and how far it is before the skin. */
    private float[] hang(float ahead,float frame){
        float whole=(float)Math.toRadians(child("bend",frame)),bent=soft.bent*share,t=turn(ahead,frame),far=Math.max(0,ahead-bent);
        if(ahead<=0)return new float[]{0,ahead-.08f*Math.min(1,-ahead/.04f)};
        if(whole==0)return new float[]{0,ahead};
        return new float[]{-(1-(float)Math.cos(t))*bent/whole-far*(float)Math.sin(t),(float)Math.sin(t)*bent/whole+far*(float)Math.cos(t)};
    }
}
